package com.brownllama.continuum.keyboard

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout

/**
 * The password manager's suggestions, side by side over the suggestion bar. Each is a window of the password app's own (the
 * keyboard can't read it) drawn above everything here, so what scrolls out of the strip has to be cut off by hand.
 */
internal class InlineStrip(context: Context) : HorizontalScrollView(context) {
    private val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val part = Rect()

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        visibility = GONE
    }

    val views: List<View> get() = (0 until row.childCount).map(row::getChildAt)

    /** Shows [views], [gap] px apart; none hides nothing by itself (the keyboard does). */
    fun show(views: List<View>, gap: Int) {
        row.removeAllViews()
        for (v in views) {
            val size = v.layoutParams
            row.addView(v, LinearLayout.LayoutParams(size?.width ?: LayoutParams.WRAP_CONTENT, size?.height ?: LayoutParams.WRAP_CONTENT).apply { setMargins(gap, 0, 0, 0) })
        }
        scrollTo(0, 0)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        cut()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        cut()
    }

    /** Leaves of each suggestion only what is inside the strip. */
    private fun cut() {
        for (v in views) {
            part.set(scrollX - v.left, 0, scrollX + width - v.left, v.height)
            if (part.intersect(0, 0, v.width, v.height)) v.clipBounds = part else v.clipBounds = Rect()
        }
    }
}
