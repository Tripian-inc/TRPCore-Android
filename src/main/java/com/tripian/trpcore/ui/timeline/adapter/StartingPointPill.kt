package com.tripian.trpcore.ui.timeline.adapter

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.content.ContextCompat
import com.tripian.trpcore.R

/**
 * Outlined background of the timeline Starting Point row: a pill for a single line,
 * a rounded rectangle capped at [MAX_CORNER_RADIUS_DP] when the name wraps.
 */
internal object StartingPointPill {

    const val MAX_CORNER_RADIUS_DP = 18f

    /** Corner radius in px for a container of [heightPx] on a screen of [density]. */
    fun cornerRadiusPx(heightPx: Int, density: Float): Float =
        minOf(heightPx / 2f, MAX_CORNER_RADIUS_DP * density)

    /** Applies the background to [container]; no-op until it has been laid out. */
    fun applyTo(container: View) {
        val height = container.height
        if (height <= 0) return
        val density = container.context.resources.displayMetrics.density
        container.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx(height, density)
            setStroke(density.toInt(), ContextCompat.getColor(container.context, R.color.trp_lineWeak))
            setColor(Color.TRANSPARENT)
        }
    }
}
