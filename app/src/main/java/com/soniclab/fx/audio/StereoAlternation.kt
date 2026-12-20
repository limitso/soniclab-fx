package com.soniclab.fx.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.roundToInt

internal object StereoAlternation {
    fun gains(phase: Double, depth: Float): Pair<Float, Float> {
        val pan = -cos(phase) * depth.coerceIn(0f, 1f)
        val angle = (pan + 1) * PI / 4
        fun db(gain: Double) = (20 * log10(gain.coerceAtLeast(0.03162278))).toFloat()
        return db(cos(angle)) to db(sin(angle))
    }
}

/** Irregular stereo positions with a smooth arrival, a hold, then a new target. */
internal class RandomStereoMotion(private val random: kotlin.random.Random = kotlin.random.Random.Default) {
    private var from = 0.0
    private var target = 0.0
    private var elapsed = 0.0
    private var fade = 0.75
    private var hold = 0.0

    fun reset() {
        from = 0.0
        target = 0.0
        elapsed = 0.0
        fade = 0.75
        hold = 0.0
    }

    fun position(dt: Double, cadence: Float): Double {
        elapsed += dt.coerceIn(0.0, 0.2)
        if (elapsed >= fade + hold) {
            elapsed -= fade + hold
            from = target
            val choices = listOf(-1.0, -0.55, 0.0, 0.55, 1.0).filter { kotlin.math.abs(it - from) >= 0.45 }
            target = choices[random.nextInt(choices.size)]
            fade = random.nextDouble(0.65, 1.0)
            hold = cadence.coerceIn(1f, 6f) * random.nextDouble(0.35, 0.85)
        }
        val t = (elapsed / fade).coerceIn(0.0, 1.0)
        return from + (target - from) * t * t * (3 - 2 * t)
    }

    fun gains(pan: Double, depth: Float): Pair<Float, Float> {
        val amount = depth.coerceIn(0f, 1f)
        val angle = (pan.coerceIn(-1.0, 1.0) + 1) * PI / 4
        fun db(gain: Double) = (20 * log10(((1 - amount) + amount * gain).coerceAtLeast(0.03162278))).toFloat()
        return db(cos(angle)) to db(sin(angle))
    }
}

/** Each half-cycle holds one side, then smoothly crosses to the other. */
internal object StereoRhythm {
    const val DEFAULT_INTERVAL = 0.75f
    const val MIN_INTERVAL = 0.08f
    const val MAX_INTERVAL = 2f
    private const val FAST_BOUNDARY = 0.20f
    private const val FAST_SLIDER_SHARE = 0.45f
    private const val MAX_FADE_SECONDS = 0.12

    // Give the 80–200 ms settings nearly half the slider, so they are easy to select.
    fun sliderPosition(seconds: Float): Float {
        val time = seconds.coerceIn(MIN_INTERVAL, MAX_INTERVAL)
        return if (time <= FAST_BOUNDARY) {
            (time - MIN_INTERVAL) / (FAST_BOUNDARY - MIN_INTERVAL) * FAST_SLIDER_SHARE
        } else {
            FAST_SLIDER_SHARE + (time - FAST_BOUNDARY) / (MAX_INTERVAL - FAST_BOUNDARY) * (1f - FAST_SLIDER_SHARE)
        }
    }

    fun sliderInterval(position: Float): Float {
        val p = position.coerceIn(0f, 1f)
        return if (p <= FAST_SLIDER_SHARE) {
            val time = MIN_INTERVAL + (FAST_BOUNDARY - MIN_INTERVAL) * p / FAST_SLIDER_SHARE
            (time * 100).roundToInt() / 100f
        } else {
            val time = FAST_BOUNDARY + (MAX_INTERVAL - FAST_BOUNDARY) * (p - FAST_SLIDER_SHARE) / (1f - FAST_SLIDER_SHARE)
            (time * 20).roundToInt() / 20f
        }
    }

    fun systemTickMs(seconds: Float): Long = if (seconds < FAST_BOUNDARY) 12L else 25L

    fun interval(seconds: Double) = seconds.coerceIn(MIN_INTERVAL.toDouble(), MAX_INTERVAL.toDouble())

    fun angle(phase: Double, seconds: Double): Double {
        val cycle = ((phase % 2.0) + 2.0) % 2.0
        val fromLeft = cycle < 1.0
        val progress = if (fromLeft) cycle else cycle - 1.0
        val fade = (MAX_FADE_SECONDS / interval(seconds)).coerceAtMost(0.60)
        val t = ((progress - (1.0 - fade)) / fade).coerceIn(0.0, 1.0)
        val mix = t * t * (3.0 - 2.0 * t)
        return if (fromLeft) mix * PI / 2 else (1.0 - mix) * PI / 2
    }

    fun linearGain(channelGain: Double, depth: Double) =
        (1.0 - depth) + depth * channelGain.coerceIn(0.0, 1.0)

    fun gainsDb(phase: Double, interval: Double, depth: Float): Pair<Float, Float> {
        val angle = angle(phase, interval)
        val amount = depth.coerceIn(0f, 1f).toDouble()
        fun db(gain: Double) = (20 * log10(linearGain(gain, amount).coerceAtLeast(0.03162278))).toFloat()
        return db(cos(angle)) to db(sin(angle))
    }
}
