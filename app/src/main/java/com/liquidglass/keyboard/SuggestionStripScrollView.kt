package com.liquidglass.keyboard

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.HorizontalScrollView

/**
 * A [HorizontalScrollView] whose [dispatchTouchEvent] reliably observes the
 * complete touch stream - including [MotionEvent.ACTION_DOWN] sequences that
 * are consumed by clickable child chips - and reports them through
 * [SuggestionGestureCallback].
 *
 * Android only delivers [android.view.ViewGroup.onInterceptTouchEvent] /
 * [android.view.View.onTouchEvent] to a parent after interception; when a
 * child owns the initial [MotionEvent.ACTION_DOWN] the parent's
 * [android.view.View.OnTouchListener] may never see that first event. Observing
 * at [dispatchTouchEvent] (the top of the dispatch chain for this view) avoids
 * that gap, so the gesture origin is always initialised from a real DOWN.
 */
class SuggestionStripScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : HorizontalScrollView(context, attrs, defStyleAttr) {

    interface SuggestionGestureCallback {
        fun onDown(x: Int, y: Int)
        fun onMove(dx: Int, dy: Int, dragOccurred: Boolean)
        fun onMultiTouch()
        fun onRebase(x: Int, y: Int, dragOccurred: Boolean)
        fun onUp(x: Int, y: Int, dragOccurred: Boolean)
        fun onCancel()
    }

    var gestureCallback: SuggestionGestureCallback? = null
    var slopPx: Int = SuggestionTouchPolicy.DEFAULT_TAP_SLOP_PX

    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var originX: Int = 0
    private var originY: Int = 0
    private var dragOccurred: Boolean = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val cb = gestureCallback
        if (cb != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activePointerId = ev.getPointerId(0)
                    val idx = ev.findPointerIndex(activePointerId).coerceAtLeast(0)
                    originX = ev.getX(idx).toInt()
                    originY = ev.getY(idx).toInt()
                    dragOccurred = false
                    cb.onDown(originX, originY)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Any additional pointer cancels tap eligibility for this
                    // gesture. We do not rebase the origin here; the surviving
                    // pointer is chosen on POINTER_UP.
                    cb.onMultiTouch()
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = ev.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val x = ev.getX(idx).toInt()
                        val y = ev.getY(idx).toInt()
                        val dx = x - originX
                        val dy = y - originY
                        if (!dragOccurred && SuggestionTouchPolicy.shouldSuppressClick(dx, dy, slopPx)) {
                            dragOccurred = true
                        }
                        cb.onMove(dx, dy, dragOccurred)
                    } else {
                        // Active pointer vanished unexpectedly: fail safe.
                        cb.onCancel()
                        activePointerId = MotionEvent.INVALID_POINTER_ID
                        dragOccurred = false
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    val liftedId = ev.getPointerId(ev.actionIndex)
                    if (liftedId == activePointerId) {
                        // Pick the first surviving pointer and rebase the origin
                        // to its current coordinates WITHOUT clearing an already
                        // latched drag decision.
                        var survivorIndex = -1
                        for (i in 0 until ev.pointerCount) {
                            if (i != ev.actionIndex) { survivorIndex = i; break }
                        }
                        if (survivorIndex >= 0 && survivorIndex < ev.pointerCount) {
                            activePointerId = ev.getPointerId(survivorIndex)
                            val sx = ev.getX(survivorIndex).toInt()
                            val sy = ev.getY(survivorIndex).toInt()
                            originX = sx
                            originY = sy
                            cb.onRebase(sx, sy, dragOccurred)
                        }
                    }
                    // Non-active pointer lifted: nothing to do, keep origin.
                }
                MotionEvent.ACTION_UP -> {
                    val idx = ev.findPointerIndex(activePointerId)
                    val x = if (idx >= 0) ev.getX(idx).toInt() else ev.x.toInt()
                    val y = if (idx >= 0) ev.getY(idx).toInt() else ev.y.toInt()
                    cb.onUp(x, y, dragOccurred)
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    dragOccurred = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    cb.onCancel()
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    dragOccurred = false
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}