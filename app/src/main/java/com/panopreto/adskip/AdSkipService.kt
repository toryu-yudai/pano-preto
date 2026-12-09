package com.panopreto.adskip

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Watches other apps for ads and skips them: black overlay + mute while
 * the ad plays, auto-close when it becomes skippable.
 *
 * Rewarded ads are never closed early — the overlay stays until the ad
 * finishes (claim/collect button) so the reward is kept.
 *
 * Safety: a session never lasts more than 90 s (120 s for rewarded) so a
 * stuck overlay is impossible, and the overlay is always removed when the
 * ad window goes away.
 */
class AdSkipService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var store: RulesStore
    private lateinit var overlay: OverlayManager
    private lateinit var muter: AudioMuter
    private lateinit var chain: CloseChain

    @Volatile private var enabled = true
    @Volatile private var monitored: Set<String>? = null // null = monitor all apps
    @Volatile private var teachingPackage: String? = null
    private val ruleCache = mutableMapOf<String, LearnedRule?>()

    private var session: AdSession? = null
    private var lastScanAt = 0L

    private data class AdSession(
        val pkg: String,
        val startedAt: Long,
        val rewarded: Boolean,
        var lastAttemptAt: Long = 0L,
        var cornerTaps: Int = 0
    )

    private val reloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scope.launch { loadConfig() }
        }
    }

    override fun onServiceConnected() {
        store = RulesStore(this)
        overlay = OverlayManager(this)
        muter = AudioMuter(this)
        chain = CloseChain(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(
                reloadReceiver,
                IntentFilter(RulesStore.ACTION_RELOAD),
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(reloadReceiver, IntentFilter(RulesStore.ACTION_RELOAD))
        }
        startForegroundService()
        scope.launch { loadConfig() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !enabled) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> handleWindow(event)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val now = SystemClock.uptimeMillis()
                if (now - lastScanAt < 300) return
                lastScanAt = now
                handleWindow(event)
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> handleTeachClick(event)
        }
    }

    override fun onInterrupt() {
        endSession(recordSkip = false)
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(reloadReceiver)
        } catch (_: Exception) {
        }
        endSession(recordSkip = false)
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun loadConfig() {
        enabled = store.isEnabled()
        monitored = if (store.hasMonitoredSet()) store.getMonitored() else null
        teachingPackage = store.getTeachingPackage()
        ruleCache.clear()
    }

    private fun isMonitored(pkg: String): Boolean {
        val set = monitored
        return set == null || set.contains(pkg)
    }

    private fun handleWindow(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (!isMonitored(pkg)) return

        // Some ad SDKs render the ad in their own window, so the ad's nodes
        // may not be in the active window's tree. Prefer a window whose root
        // looks like an ad (root-only check, so the event's class name can't
        // make every window match); fall back to the active window.
        val className = event.className
        var root: AccessibilityNodeInfo? = rootInActiveWindow
        for (window in windows) {
            val windowRoot = window.root ?: continue
            if (AdDetector.isAdWindow(windowRoot, null)) {
                root = windowRoot
                break
            }
        }
        val isAd = AdDetector.isAdWindow(root, className)
        if (!isAd) {
            if (session?.pkg == pkg) endSession(recordSkip = true)
            return
        }
        if (root == null) return

        val now = SystemClock.uptimeMillis()
        var current = session
        if (current == null) {
            current = AdSession(pkg, now, AdDetector.isRewarded(root, className))
            session = current
            overlay.show()
            muter.mute()
            // Fetch the learned rule for this app in the background; later
            // window events in this same ad session will use it.
            scope.launch { ruleCache[pkg] = store.getRule(pkg) }
        }

        val elapsedSec = (now - current.startedAt) / 1000
        val maxSec = if (current.rewarded) 120L else 90L
        if (elapsedSec > maxSec) {
            endSession(recordSkip = false)
            return
        }

        if (current.rewarded) {
            // Never close early: only tap the claim/collect button, if any.
            val claim = AdDetector.findClaimNode(root)
            if (claim != null) {
                chain.closeWithNode(claim) { ok ->
                    if (ok) endSession(recordSkip = true)
                }
            }
            return
        }

        if (now - current.lastAttemptAt < 700) return
        current.lastAttemptAt = now
        val width = resources.displayMetrics.widthPixels
        val height = resources.displayMetrics.heightPixels

        // 1. Learned rule for this app, if the user taught the button once.
        val rule = ruleCache[pkg]
        if (rule != null) {
            val node = AdDetector.findByRule(root, rule)
            if (node != null) {
                chain.closeWithNode(node) { ok -> if (ok) endSession(recordSkip = true) }
                return
            }
            if (rule.width > 0 && rule.height > 0) {
                val cx = (rule.x + rule.width / 2).toFloat()
                val cy = (rule.y + rule.height / 2).toFloat()
                chain.tapAt(cx, cy)
                return
            }
        }

        // 2. Heuristic: close/skip candidate in a corner (covers icon-only
        // buttons like Litmatch's yellow ">>").
        val candidate = AdDetector.findCloseCandidate(root, width, height)
        if (candidate != null) {
            chain.closeWithNode(candidate) { ok -> if (ok) endSession(recordSkip = true) }
            return
        }

        // 3. Nothing matched and the countdown is likely over: tap the
        // top-right corner, where AppLovin / Unity / AdMob put the close
        // control. At most 3 corner taps per ad.
        if (elapsedSec >= 6 && current.cornerTaps < 3) {
            current.cornerTaps++
            chain.tapTopRightCorner(width, height)
        }
    }

    private fun handleTeachClick(event: AccessibilityEvent) {
        val target = teachingPackage ?: return
        if (event.packageName?.toString() != target) return
        val node = event.source ?: return
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val rule = LearnedRule(
            viewId = node.viewIdResourceName,
            text = node.text?.toString(),
            contentDescription = node.contentDescription?.toString(),
            className = node.className?.toString(),
            x = bounds.left,
            y = bounds.top,
            width = bounds.width(),
            height = bounds.height()
        )
        scope.launch {
            store.saveRule(target, rule)
            store.setTeachingPackage(null)
            teachingPackage = null
            ruleCache[target] = rule
        }
        Toast.makeText(this, getString(R.string.taught_toast, target), Toast.LENGTH_SHORT).show()
    }

    private fun endSession(recordSkip: Boolean) {
        val current = session ?: return
        session = null
        overlay.hide()
        muter.unmute()
        if (recordSkip) {
            val seconds = ((SystemClock.uptimeMillis() - current.startedAt) / 1000)
                .coerceIn(1, 300)
            scope.launch { store.recordSkip(seconds) }
        }
    }

    private fun startForegroundService() {
        val channelId = "pano_preto"
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "Pano Preto",
                    NotificationManager.IMPORTANCE_LOW
                )
                manager.createNotificationChannel(channel)
            }
            val notification = Notification.Builder(this, channelId)
                .setContentTitle("Pano Preto ativo")
                .setContentText("Pulando anúncios em segundo plano")
                .setSmallIcon(R.drawable.ic_notification)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    1,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(1, notification)
            }
        } catch (_: Exception) {
            // Foreground failed (e.g. restricted start) — the accessibility
            // service itself still works; it just has no notification.
        }
    }
}
