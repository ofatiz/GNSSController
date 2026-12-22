package com.gnsscontroller

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/** Vertically scrolling pages that switch on an adjacent horizontal swipe. */
internal class SwipeScreens(context: Context) : FrameLayout(context) {
    var page: Int = 0
        private set
    var onPageChanged: ((Int) -> Unit)? = null
    /** When false, pages change only through [showPage] (buttons), not by horizontal swipes. */
    var swipeEnabled = true
    private var downX = 0f
    private var downY = 0f
    private val threshold = resources.displayMetrics.density * 72f

    fun addPage(view: View) {
        require(childCount < 4)
        view.visibility = if (childCount == 0) View.VISIBLE else View.GONE
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** True while a page transition runs; touches are ignored so they can't land on the fading page. */
    private var transitioning = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (transitioning) return true
        if (!swipeEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) > threshold / 2 && abs(dx) > abs(dy) * 1.4f) return true
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (transitioning) return true
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val dx = event.x - downX
            val dy = event.y - downY
            if (abs(dx) >= threshold && abs(dx) > abs(dy) * 1.4f) {
                showPage(page + if (dx < 0) 1 else -1)
            }
        }
        return true
    }

    /**
     * Material "shared axis" transition: the new page slides in a short distance while fading in,
     * the old page slides the other way while fading out. Going back plays it in reverse.
     */
    fun showPage(target: Int) {
        if (target == page || target !in 0 until childCount) return
        val previous = getChildAt(page)
        val next = getChildAt(target)
        val direction = if (target > page) 1f else -1f
        val distance = resources.displayMetrics.density * 30f
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.animate().cancel()
            if (child !== previous && child !== next) child.visibility = View.GONE
            child.translationX = 0f
            child.alpha = 1f
        }
        transitioning = true
        next.translationX = distance * direction
        next.alpha = 0f
        next.visibility = View.VISIBLE
        next.animate().translationX(0f).alpha(1f)
            .setDuration(DURATION_MS).setInterpolator(EASING).start()
        previous.animate().translationX(-distance * direction).alpha(0f)
            .setDuration(DURATION_MS).setInterpolator(EASING).withEndAction {
                previous.visibility = View.GONE
                previous.translationX = 0f
                previous.alpha = 1f
                transitioning = false
            }.start()
        page = target
        onPageChanged?.invoke(target)
    }

    private companion object {
        const val DURATION_MS = 300L
        /** Material standard easing curve. */
        val EASING = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    }
}
