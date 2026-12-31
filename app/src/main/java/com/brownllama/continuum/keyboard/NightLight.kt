// The light the tree gives at night: a warm glow round its apples, and a pool of light on the grass and the animal near it.
package com.brownllama.continuum.keyboard

import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader

/** The paints of the cursor mode's night, which treats the tree as a lamp beside the road. */
internal class NightLight {
    /** The layer the lit grass and animal are drawn into: a touch darker and cooler than by day. */
    val layer = Paint().apply { colorFilter = LightingColorFilter(0xFFC4CCC4.toInt(), 0) }
    /** Keeps only what the lamp reaches: full near the tree, dimming slowly, none at the far end. */
    val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    /** Warm light on the grass near the tree, and only on it: in the air, it would end in a line where the layer does. */
    val tint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    /** A warm haze round the crown, in the air. */
    val halo = Paint()
    /** How far the light reaches, in px: to the far end of the keyboard. */
    var reach = 0f
        private set
    private var key = 0L

    /** Fits the lamp's light to the tree at [cx]. */
    fun fit(cx: Float, baseY: Float, crownY: Float, width: Float, hazeReach: Float) {
        val far = maxOf(cx, width - cx).coerceAtLeast(1f)
        val k = java.lang.Float.floatToIntBits(cx).toLong() * 31 + java.lang.Float.floatToIntBits(baseY) * 17L +
            java.lang.Float.floatToIntBits(crownY) * 7L + java.lang.Float.floatToIntBits(far) + java.lang.Float.floatToIntBits(hazeReach) * 13L
        if (k == key && mask.shader != null) return
        key = k
        reach = far
        // Fully lit by the tree, then a slow, slightly curved fade to nothing at the far end.
        mask.shader = RadialGradient(
            cx, baseY, far, intArrayOf(0xFF000000.toInt(), 0xF0000000.toInt(), 0x78000000, 0x30000000, 0x00000000),
            floatArrayOf(0f, 0.08f, 0.45f, 0.8f, 1f), Shader.TileMode.CLAMP,
        )
        tint.shader = RadialGradient(cx, baseY, hazeReach * 0.9f, intArrayOf(WARM_STRONG, WARM_NONE), null, Shader.TileMode.CLAMP)
        halo.shader = RadialGradient(cx, crownY, hazeReach * 0.7f, intArrayOf(WARM_SOFT, WARM_NONE), null, Shader.TileMode.CLAMP)
    }

    private companion object {
        const val WARM_STRONG = 0x5CFFD36A
        const val WARM_SOFT = 0x4CFFD36A
        const val WARM_NONE = 0x00FFD36A
    }
}
