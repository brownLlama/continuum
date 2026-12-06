// The settings pages' look: each section's rows on one rounded card, the way current Android draws them.
package com.brownllama.continuum

import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors

/**
 * Draws the rows of a settings page as cards: the rows between two section headings (or before the
 * first) share one rounded card in a raised surface colour, a hairline gap between rows, the
 * corners round at the card's top and bottom only. Headings sit outside the cards, lined up with
 * the rows' text. Which row is which is read from [screen] the way the list lays it out: every
 * visible preference in order, a section's rows right after its heading.
 */
internal class SettingsCards(private val screen: () -> PreferenceScreen?) : RecyclerView.ItemDecoration() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)

    /** The page's rows as the list shows them. */
    private fun rows(): List<androidx.preference.Preference> {
        val out = ArrayList<androidx.preference.Preference>()
        fun walk(group: PreferenceGroup) {
            for (i in 0 until group.preferenceCount) {
                val p = group.getPreference(i)
                if (!p.isVisible) continue
                out += p
                if (p is PreferenceGroup && p !is PreferenceScreen) walk(p)
            }
        }
        screen()?.let(::walk)
        return out
    }

    /** Where row [i] is on its card: whether it starts and ends it (a heading is on none). */
    private class Place(val heading: Boolean, val first: Boolean, val last: Boolean)

    private fun place(rows: List<androidx.preference.Preference>, i: Int): Place? {
        val p = rows.getOrNull(i) ?: return null
        if (p is PreferenceCategory) return Place(heading = true, first = false, last = false)
        return Place(false, i == 0 || rows[i - 1] is PreferenceCategory, i == rows.lastIndex || rows[i + 1] is PreferenceCategory)
    }

    override fun getItemOffsets(out: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val d = view.resources.displayMetrics.density
        val place = place(rows(), parent.getChildAdapterPosition(view)) ?: return
        out.left = (MARGIN_DP * d).toInt()
        out.right = (MARGIN_DP * d).toInt()
        when {
            place.heading -> out.top = (HEADING_GAP_DP * d).toInt()
            place.first && parent.getChildAdapterPosition(view) == 0 -> out.top = (TOP_DP * d).toInt()
        }
        if (!place.heading) out.bottom = ((if (place.last) CARD_GAP_DP else ROW_GAP_DP) * d).toInt()
    }

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val rows = rows()
        val d = parent.resources.displayMetrics.density
        fill.color = MaterialColors.getColor(parent, com.google.android.material.R.attr.colorSurfaceContainer)
        for (k in 0 until parent.childCount) {
            val child = parent.getChildAt(k)
            val place = place(rows, parent.getChildAdapterPosition(child)) ?: continue
            if (place.heading) continue
            val big = BIG_DP * d
            val small = SMALL_DP * d
            val top = if (place.first) big else small
            val bottom = if (place.last) big else small
            radii.fill(top, 0, 4)
            radii.fill(bottom, 4, 8)
            rect.set(child.left.toFloat(), child.top + child.translationY, child.right.toFloat(), child.bottom + child.translationY)
            path.reset()
            path.addRoundRect(rect, radii, Path.Direction.CW)
            c.drawPath(path, fill)
            // The row's touch ripple keeps to the card's shape too.
            val shape = (child.outlineProvider as? CardOutline)
            if (shape == null || shape.top != top || shape.bottom != bottom) {
                child.outlineProvider = CardOutline(top, bottom)
                child.clipToOutline = true
            }
        }
    }

    /** A row's outline: rounded by [top] at its top corners and [bottom] at its bottom ones. */
    private class CardOutline(val top: Float, val bottom: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val p = Path()
            val r = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
            p.addRoundRect(RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()), r, Path.Direction.CW)
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                outline.setPath(p)
            } else {
                // Before Android 11 an outline must be convex: round all corners by the smaller radius.
                outline.setRoundRect(0, 0, view.width, view.height, minOf(top, bottom))
            }
        }
    }

    private companion object {
        /** Cards' distance from the screen's sides. */
        const val MARGIN_DP = 16f
        /** Corner radius at a card's ends, and between its rows. */
        const val BIG_DP = 22f
        const val SMALL_DP = 6f
        /** The hairline between two rows of a card, the space after a card, before a heading, and above the first card. */
        const val ROW_GAP_DP = 2f
        const val CARD_GAP_DP = 8f
        const val HEADING_GAP_DP = 4f
        const val TOP_DP = 8f
    }
}
