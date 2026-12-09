package com.panopreto.adskip

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

/**
 * The black full-screen overlay shown while an ad plays. It is not
 * focusable and not touchable — it only hides the ad; the ad itself keeps
 * playing underneath, so rewarded ads still grant their reward.
 */
class OverlayManager(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: View? = null

    val isShowing: Boolean get() = view != null

    fun show() {
        if (view != null) return
        if (!Settings.canDrawOverlays(appContext)) return
        val black = View(appContext).apply { setBackgroundColor(Color.BLACK) }
        val params = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        try {
            windowManager.addView(black, params)
            view = black
        } catch (_: Exception) {
            view = null
        }
    }

    fun hide() {
        view?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
            view = null
        }
    }
}
