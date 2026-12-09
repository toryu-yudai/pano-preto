package com.panopreto.adskip

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.panopreto.adskip.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppEntry(
    val label: String,
    val packageName: String,
    val icon: Drawable
)

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: RulesStore
    private lateinit var adapter: AppListAdapter

    private var monitored = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        store = RulesStore(this)

        adapter = AppListAdapter(
            onToggle = { pkg, checked -> onMonitorToggled(pkg, checked) },
            onTeach = { pkg, label -> onTeach(pkg, label) }
        )
        binding.recyclerApps.layoutManager = LinearLayoutManager(this)
        binding.recyclerApps.adapter = adapter

        binding.switchEnabled.setOnCheckedChangeListener { _, checked ->
            lifecycleScope.launch {
                store.setEnabled(checked)
                sendReload()
                refreshStatus()
            }
        }
        binding.btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.btnOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        lifecycleScope.launch {
            binding.switchEnabled.isChecked = store.isEnabled()
        }
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshStats()
    }

    private fun loadApps() {
        lifecycleScope.launch(Dispatchers.IO) {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }
            val apps = resolveInfos
                .mapNotNull { info ->
                    val pkg = info.activityInfo.packageName
                    if (pkg == packageName) return@mapNotNull null
                    AppEntry(
                        label = info.loadLabel(packageManager).toString(),
                        packageName = pkg,
                        icon = info.loadIcon(packageManager)
                    )
                }
                .sortedBy { it.label.lowercase() }

            val hasSet = store.hasMonitoredSet()
            val monitoredNow = if (hasSet) {
                store.getMonitored()
            } else {
                val all = apps.map { it.packageName }.toSet()
                store.setMonitored(all)
                all
            }
            withContext(Dispatchers.Main) {
                monitored = monitoredNow.toMutableSet()
                adapter.submit(apps, monitored)
            }
        }
    }

    private fun onMonitorToggled(pkg: String, checked: Boolean) {
        if (checked) monitored.add(pkg) else monitored.remove(pkg)
        lifecycleScope.launch {
            store.setMonitored(monitored.toSet())
            sendReload()
        }
    }

    private fun onTeach(pkg: String, label: String) {
        lifecycleScope.launch {
            store.setTeachingPackage(pkg)
            sendReload()
            Toast.makeText(
                this@MainActivity,
                getString(R.string.teach_toast, label),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun refreshStatus() {
        val accessibilityOn = isAccessibilityServiceOn()
        val overlayOk = Settings.canDrawOverlays(this)
        lifecycleScope.launch {
            val on = store.isEnabled()
            val status = when {
                !accessibilityOn -> getString(R.string.status_no_accessibility)
                !overlayOk -> getString(R.string.status_no_overlay)
                !on -> getString(R.string.status_disabled)
                else -> getString(R.string.status_enabled)
            }
            binding.textStatus.text = status
        }
    }

    private fun refreshStats() {
        lifecycleScope.launch {
            val (skipped, seconds) = store.stats()
            binding.textStats.text = getString(
                R.string.stats_text,
                skipped,
                seconds / 60
            )
        }
    }

    private fun isAccessibilityServiceOn(): Boolean {
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabled = manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_GENERIC
        )
        return enabled.any {
            it.resolveInfo.serviceInfo.packageName == packageName &&
                it.resolveInfo.serviceInfo.name.endsWith("AdSkipService")
        }
    }

    private fun sendReload() {
        sendBroadcast(
            Intent(RulesStore.ACTION_RELOAD).setPackage(packageName)
        )
    }
}
