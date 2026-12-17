package com.example.iptvplayer.ui.player

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout

/**
 * Wraps the player and watches for a two-finger pinch anywhere on it, even over
 * the on-screen controls. Pinching out calls [onPinch] with true (zoom in to
 * fill), pinching in calls it with false (show the whole picture).
 *
 * Once a pinch starts, the gesture is taken away from the player, so lifting
 * the fingers doesn't also count as a tap that shows or hides the controls.
 */
class PinchToZoomLayout(context: Context) : FrameLayout(context) {

    var onPinch: ((zoomIn: Boolean) -> Unit)? = null

    private var pinching = false

    private val detector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            private var totalScale = 1f

            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinching = true
                totalScale = 1f
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                totalScale *= detector.scaleFactor
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                // A little dead zone, so fingers that drift slightly don't flip it.
                when {
                    totalScale > 1.15f -> onPinch?.invoke(true)
                    totalScale < 0.87f -> onPinch?.invoke(false)
                }
            }
        }
    ).apply {
        // Double-tap-and-drag zooming would get in the way of ordinary taps.
        isQuickScaleEnabled = false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) pinching = false
        detector.onTouchEvent(ev)
        // Taking over cancels the gesture for the player and its controls.
        return pinching
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        detector.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP ||
            ev.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            pinching = false
        }
        return true
    }
}
