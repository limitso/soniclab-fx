package com.soniclab.fx.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

internal object StereoAlternation {
    fun gains(phase: Double, depth: Float): Pair<Float, Float> {
        val pan = -cos(phase) * depth.coerceIn(0f, 1f)
        val angle = (pan + 1) * PI / 4
        fun db(gain: Double) = (20 * log10(gain.coerceAtLeast(0.03162278))).toFloat()
        return db(cos(angle)) to db(sin(angle))
    }
}
