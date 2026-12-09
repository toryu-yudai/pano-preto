package com.panopreto.adskip

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Pure detection logic over the accessibility tree. No Android service
 * state here, so the rules are easy to reason about and to test.
 *
 * How ads are recognized (same signals in any app, because the ad is drawn
 * by the ad SDK, not by the host app):
 *  - the foreground window/activity belongs to an ad SDK
 *    (AdActivity, AppLovinFullscreenActivity, Unity Ads, …)
 *  - a countdown ("5s", "Skip in 5", "Pular em 5") is on screen
 *  - an "Ad" / "Anúncios" label is on screen
 */
object AdDetector {

    private val AD_ACTIVITY_HINTS = listOf(
        "AdActivity",
        "AppLovinFullscreenActivity",
        "AppLovinFullScreenActivity",
        "UnityAds",
        "UnityAdsActivity",
        "InterstitialActivity",
        "RewardedActivity",
        "RewardedVideoActivity",
        "com.google.android.gms.ads",
        "com.applovin",
        "com.unity3d.ads",
        "com.ironsource",
        "com.facebook.ads",
        "com.pangle",
        "com.vungle"
    )

    private val CLOSE_WORDS = listOf(
        "skip", "skip ad", "pular", "pular anúncio", "fechar", "close",
        ">>", "››", "›", "x"
    )

    private val COUNTDOWN_REGEX =
        Regex("(?i)(\\d+)\\s*s\\b|skip in (\\d+)|pular em (\\d+)|fechar em (\\d+)")

    private val AD_LABELS = listOf(
        "anúncios", "anuncio", "anúncio", "ad", "ads",
        "patrocinado", "sponsored"
    )

    // Narrow on purpose: bare "ganhe" / "coletar" / "claim" / "resgatar"
    // appear in ordinary interstitial copy ("Ganhe prêmios!"), and a
    // misclassified ad is never closed — the overlay would sit on it until
    // the 120 s safety cap. Only standalone reward concepts count here.
    private val REWARD_WORDS = listOf(
        "reward", "rewarded", "recompensa", "recompensado", "watch to earn"
    )

    private val CLAIM_WORDS = listOf(
        "coletar", "claim", "resgatar", "continue", "continuar",
        "collect", "ok", "fechar"
    )

    /** True when the foreground window looks like an ad SDK screen. */
    fun isAdWindow(root: AccessibilityNodeInfo?, className: CharSequence?): Boolean {
        val cls = className?.toString().orEmpty()
        if (AD_ACTIVITY_HINTS.any { cls.contains(it, ignoreCase = true) }) return true
        if (root == null) return false
        if (findCountdownNode(root) != null) return true
        return hasAdLabel(root)
    }

    /** True when this ad is a rewarded video (must play to the end). */
    fun isRewarded(root: AccessibilityNodeInfo?, className: CharSequence?): Boolean {
        val cls = className?.toString().orEmpty()
        if (cls.contains("reward", ignoreCase = true)) return true
        if (root == null) return false
        var found = false
        forEachNode(root) { node ->
            val text = ((node.text?.toString().orEmpty()) + " " +
                (node.contentDescription?.toString().orEmpty())).lowercase()
            if (REWARD_WORDS.any { text.contains(it) }) found = true
        }
        return found
    }

    /** A "collect / continue" node shown when a rewarded ad is done. */
    fun findClaimNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        forEachNode(root) { node ->
            val text = (node.text?.toString().orEmpty()).trim().lowercase()
            val desc = (node.contentDescription?.toString().orEmpty()).trim().lowercase()
            if (CLAIM_WORDS.any { text == it || desc == it }) best = node
        }
        return best
    }

    fun findCountdownNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        forEachNode(root) { node ->
            val text = node.text?.toString().orEmpty()
            if (COUNTDOWN_REGEX.containsMatchIn(text)) best = node
        }
        return best
    }

    /** Seconds left in a countdown node, or null if it has no number. */
    fun countdownSeconds(node: AccessibilityNodeInfo): Int? {
        val text = node.text?.toString().orEmpty()
        val m = COUNTDOWN_REGEX.find(text) ?: return null
        return m.groupValues.firstOrNull { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()
    }

    fun hasAdLabel(root: AccessibilityNodeInfo): Boolean {
        var found = false
        forEachNode(root) { node ->
            val text = ((node.text?.toString().orEmpty()) + " " +
                (node.contentDescription?.toString().orEmpty())).trim().lowercase()
            if (AD_LABELS.any { text == it }) found = true
        }
        return found
    }

    /**
     * Finds the best close/skip candidate in the tree.
     * Scoring: text/description match > view-id match > clickable icon in a
     * corner (covers icon-only buttons like Litmatch's yellow ">>").
     * The button must be in a top corner, so a "Baixe" install CTA at the
     * bottom of the screen never matches.
     */
    fun findCloseCandidate(
        root: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0
        forEachNode(root) { node ->
            val score = scoreNode(node, screenWidth, screenHeight)
            if (score > bestScore) {
                bestScore = score
                best = node
            }
        }
        return if (bestScore >= 3) best else null
    }

    /** Finds a node by a learned rule (view id first, then text+class). */
    fun findByRule(root: AccessibilityNodeInfo, rule: LearnedRule): AccessibilityNodeInfo? {
        if (!rule.viewId.isNullOrEmpty()) {
            val byId = root.findAccessibilityNodeInfosByViewId(rule.viewId)
            if (byId.isNotEmpty()) return byId[0]
        }
        var best: AccessibilityNodeInfo? = null
        forEachNode(root) { node ->
            val textMatch = !rule.text.isNullOrEmpty() &&
                node.text?.toString() == rule.text
            val descMatch = !rule.contentDescription.isNullOrEmpty() &&
                node.contentDescription?.toString() == rule.contentDescription
            val classMatch = rule.className.isNullOrEmpty() ||
                node.className?.toString() == rule.className
            if ((textMatch || descMatch) && classMatch) best = node
        }
        return best
    }

    private fun scoreNode(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): Int {
        val text = (node.text?.toString().orEmpty()).trim().lowercase()
        val desc = (node.contentDescription?.toString().orEmpty()).trim().lowercase()
        val viewId = (node.viewIdResourceName.orEmpty()).lowercase()
        val inCorner = isInTopCorner(node, screenWidth, screenHeight)
        var score = 0
        if (CLOSE_WORDS.any { text == it || desc == it }) score += 3
        if (viewId.contains("close") || viewId.contains("skip")) score += 2
        if (inCorner) score += 2
        // Icon-only button: clickable, in a top corner, small. This is the
        // Litmatch ">>" case — no text, no description, but still the close
        // control. Scored independently of the text checks: corner (2) +
        // icon-only (1) = 3, so it reaches the candidate threshold on its
        // own. (The old code gated this on score == 0, which could never
        // fire in a corner because the corner bonus had already made the
        // score 2.) A bottom install CTA ("Baixe") is never in a top
        // corner, so it can pick up neither of these points.
        if (node.isClickable && inCorner && isSmall(node, screenWidth, screenHeight)) {
            score += 1
        }
        // A text match far from any corner is probably body copy, not a button.
        if (score >= 3 && !inCorner) score -= 2
        return score
    }

    private fun isInTopCorner(node: AccessibilityNodeInfo, w: Int, h: Int): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.top > h * 0.30) return false
        val inRight = r.left >= w * 0.70
        val inLeft = r.right <= w * 0.30
        return inRight || inLeft
    }

    private fun isSmall(node: AccessibilityNodeInfo, w: Int, h: Int): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        return r.width() <= w * 0.20 && r.height() <= h * 0.15
    }

    private inline fun forEachNode(root: AccessibilityNodeInfo, action: (AccessibilityNodeInfo) -> Unit) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            action(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
    }
}
