package com.panopreto.adskip

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The close chain, in order. One flow covers both cases — a close button
 * with text in the tree, and an icon-only button without it — because each
 * step falls back to the next:
 *  1. ACTION_CLICK on the node
 *  2. ACTION_CLICK on the parent
 *  3. synthesized gesture tap at the node's screen coordinates
 *     (covers ad SDKs that ignore accessibility clicks, and nodes that
 *     report success without doing anything)
 *  4. (caller-side) tap the top-right corner after the countdown
 *
 * After a click, the node is re-checked 600 ms later: if it is still on
 * screen, the chain escalates to the next step. A widget is tried at most
 * twice per close attempt.
 */
class CloseChain(private val service: AccessibilityService) {

    private val handler = Handler(Looper.getMainLooper())

    /** Tries to close via [node]. Calls [onDone] with true once the node is gone. */
    fun closeWithNode(node: AccessibilityNodeInfo, onDone: (Boolean) -> Unit) {
        attempt(node, step = 0, triesLeft = 2, onDone)
    }

    /** Gesture tap at an arbitrary screen point (corner fallback, learned rule). */
    fun tapAt(x: Float, y: Float): Boolean = dispatchTap(x, y)

    /** Top-right corner, where AppLovin / Unity / AdMob put the close control. */
    fun tapTopRightCorner(screenWidth: Int, screenHeight: Int): Boolean =
        dispatchTap(screenWidth * 0.93f, screenHeight * 0.06f)

    private fun attempt(
        node: AccessibilityNodeInfo,
        step: Int,
        triesLeft: Int,
        onDone: (Boolean) -> Unit
    ) {
        if (triesLeft <= 0) {
            onDone(false)
            return
        }
        val performed = when (step) {
            0 -> node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            1 -> node.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
            else -> {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.isEmpty) false else dispatchTap(r.centerX().toFloat(), r.centerY().toFloat())
            }
        }
        if (!performed && step < 2) {
            attempt(node, step + 1, triesLeft, onDone)
            return
        }
        // Verify 600 ms later: if the node is still there, escalate.
        handler.postDelayed({
            val gone = try {
                !node.refresh() || node.windowId == -1
            } catch (_: Exception) {
                true
            }
            if (gone) {
                onDone(true)
            } else if (step < 2) {
                attempt(node, step + 1, triesLeft - 1, onDone)
            } else {
                onDone(false)
            }
        }, 600)
    }

    private fun dispatchTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 50)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service.dispatchGesture(gesture, null, null)
    }
}
