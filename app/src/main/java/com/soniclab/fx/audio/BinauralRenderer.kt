package com.soniclab.fx.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

enum class BinauralMode(val label: String) {
    HIGH("Fixe : +45°"), LEVEL("Fixe : 0°"), LOW("Fixe : −30°"),
    VERTICAL("Balayage vertical"), ORBIT("Orbite horizontale"), SPACE("Trajectoire 3D"),
    RANDOM("Aléatoire 3D"), PAN("Gauche / droite"), RHYTHM("Gauche / droite rythmé");

    internal val stereoOnly: Boolean get() = this == PAN || this == RHYTHM
}

internal object BinauralRenderer {
    const val RATE = 44100
    private const val TAPS = 128
    private const val BLOCK = 256
    internal const val JUMP_FADE = RATE * 450 / 1000
    internal const val JUMP_MIN_HOLD = RATE * 150 / 1000
    // Ease in and out while blending only the endpoints: no sweep through intermediate angles.
    internal fun jumpMix(elapsed: Int): Float {
        val t = (elapsed.toFloat() / JUMP_FADE).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    internal data class Direction(val x: Double, val y: Double, val z: Double) {
        fun dot(d: Direction) = x * d.x + y * d.y + z * d.z
    }
    internal fun direction(az: Double, el: Double): Direction {
        val a = az * PI / 180
        val e = el * PI / 180
        // Explorer canonical axes: x right, y up, z front.
        return Direction(cos(e) * sin(a), sin(e), cos(e) * cos(a))
    }
    internal data class Hrir(val l: FloatArray, val r: FloatArray)
    internal data class Measurement(val dir: Direction, val response: Hrir)

    internal fun decode(bytes: ByteArray): List<Measurement> {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(8).also { b.get(it) }.decodeToString()
        require(magic == "HRTFRT01" && b.int == 1 && b.int == RATE && b.int == TAPS)
        val n = b.int
        require(n == 710 && b.remaining() == n * (3 + TAPS * 2) * 4)
        return List(n) {
            val x = b.float.toDouble()
            val y = b.float.toDouble()
            val z = b.float.toDouble()
            val norm = sqrt(x * x + y * y + z * z)
            require(norm.isFinite() && norm > 0)
            val left = FloatArray(TAPS) { b.float }
            val right = FloatArray(TAPS) { b.float }
            require(left.all { it.isFinite() } && right.all { it.isFinite() })
            Measurement(Direction(x / norm, y / norm, z / norm), Hrir(left, right))
        }
    }

    // Explorer default: three closest directions, inverse angular distance.
    internal fun interpolate(bank: List<Measurement>, d: Direction): Hrir {
        val nearest = IntArray(3) { -1 }
        val dots = DoubleArray(3) { -2.0 }
        for (i in bank.indices) {
            val dot = bank[i].dir.dot(d)
            if (dot >= 1.0 - 1e-12) return bank[i].response
            for (j in 0..2) if (dot > dots[j]) {
                for (k in 2 downTo j + 1) {
                    dots[k] = dots[k - 1]
                    nearest[k] = nearest[k - 1]
                }
                dots[j] = dot
                nearest[j] = i
                break
            }
        }
        val weights = DoubleArray(3) { 1.0 / acos(dots[it].coerceIn(-1.0, 1.0)) }
        val sum = weights.sum()
        val left = FloatArray(TAPS)
        val right = FloatArray(TAPS)
        for (j in 0..2) {
            val h = bank[nearest[j]].response
            val weight = (weights[j] / sum).toFloat()
            for (k in 0 until TAPS) {
                left[k] += h.l[k] * weight
                right[k] += h.r[k] * weight
            }
        }
        return Hrir(left, right)
    }

    private val positions = listOf(
        direction(0.0, 0.0), direction(180.0, 0.0),
        direction(-90.0, 0.0), direction(90.0, 0.0),
        direction(0.0, 60.0), direction(0.0, -35.0),
        direction(145.0, 35.0), direction(-150.0, -30.0)
    )
    internal class Jumps(private val random: Random) {
        var current = positions[random.nextInt(positions.size)]
            private set
        fun next(): Direction {
            current = positions.filter { it.dot(current) < 0.5 }.random(random)
            return current
        }
        fun delayFrames(seconds: Double): Int =
            (RATE * seconds.coerceIn(0.35, 5.0) * random.nextDouble(0.7, 1.35)).roundToInt().coerceAtLeast(JUMP_FADE + JUMP_MIN_HOLD)
    }

    internal fun pan(left: FloatArray, right: FloatArray, interval: Double, depth: Float): FloatArray {
        require(left.size == right.size)
        val period = 2.0 * interval.coerceIn(0.35, 5.0)
        val amount = depth.coerceIn(0f, 1f)
        val output = FloatArray(left.size * 2)
        for (i in left.indices) {
            if (i % 4096 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
            val p = -cos(2 * PI * i / (RATE * period)) * amount
            val angle = (p + 1) * PI / 4
            output[i * 2] = left[i] * cos(angle).toFloat()
            output[i * 2 + 1] = right[i] * sin(angle).toFloat()
        }
        return output
    }

    internal fun rhythm(left: FloatArray, right: FloatArray, seconds: Double, depth: Float): FloatArray {
        require(left.size == right.size)
        val interval = StereoRhythm.interval(seconds)
        val amount = depth.coerceIn(0f, 1f).toDouble()
        val output = FloatArray(left.size * 2)
        for (i in left.indices) {
            if (i % 4096 == 0 && Thread.currentThread().isInterrupted) throw InterruptedException()
            val angle = StereoRhythm.angle(i / (RATE * interval), interval)
            output[i * 2] = left[i] * StereoRhythm.linearGain(cos(angle), amount).toFloat()
            output[i * 2 + 1] = right[i] * StereoRhythm.linearGain(sin(angle), amount).toFloat()
        }
        return output
    }

    internal fun render(
        mono: FloatArray, bank: List<Measurement>, mode: BinauralMode,
        interval: Double, random: Random = Random.Default, progress: (Int) -> Unit = {}
    ): FloatArray {
        require(!mode.stereoOnly)
        val jumps = if (mode == BinauralMode.RANDOM) Jumps(random) else null
        var nextJump = jumps?.delayFrames(interval) ?: Int.MAX_VALUE
        fun continuous(t: Double): Direction = when (mode) {
            BinauralMode.HIGH -> direction(0.0, 45.0)
            BinauralMode.LEVEL -> direction(0.0, 0.0)
            BinauralMode.LOW -> direction(0.0, -30.0)
            BinauralMode.VERTICAL -> direction(0.0, 25 + 60 * sin(2 * PI * t / 8))
            BinauralMode.ORBIT -> direction(360 * t / 12, 0.0)
            BinauralMode.SPACE -> direction(360 * t / 12, 25 + 60 * sin(2 * PI * t / 9))
            else -> error("Trajectoire indépendante")
        }
        var target = interpolate(bank, jumps?.current ?: continuous(0.0))
        var previous = target
        var fadeStart = -JUMP_FADE
        val frames = mono.size + TAPS - 1
        val output = FloatArray(frames * 2)
        val moving = mode in listOf(BinauralMode.VERTICAL, BinauralMode.ORBIT, BinauralMode.SPACE)
        for (base in 0 until frames step BLOCK) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (jumps != null && base >= nextJump) {
                previous = target
                target = interpolate(bank, jumps.next())
                fadeStart = base
                nextJump = base + jumps.delayFrames(interval)
            } else if (moving) {
                previous = target
                target = interpolate(bank, continuous((base + BLOCK).toDouble() / RATE))
            }
            for (i in base until min(base + BLOCK, frames)) {
                val mix = if (moving) (i - base).toFloat() / BLOCK
                    else jumpMix(i - fadeStart)
                val dry = mix == 1f || previous === target
                var l = 0f
                var r = 0f
                for (k in max(0, i - mono.size + 1)..min(TAPS - 1, i)) {
                    val sample = mono[i - k]
                    val tl = target.l[k]
                    val tr = target.r[k]
                    l += sample * if (dry) tl else (previous.l[k] + mix * (tl - previous.l[k]))
                    r += sample * if (dry) tr else (previous.r[k] + mix * (tr - previous.r[k]))
                }
                val distance = if (mode == BinauralMode.SPACE) {
                    (1.0 / (1.5 + 0.5 * sin(2 * PI * i / (RATE * 7.0)))).toFloat()
                } else 1f
                output[i * 2] = l * distance
                output[i * 2 + 1] = r * distance
            }
            if (base % (BLOCK * 32) == 0) progress((base.toLong() * 100 / frames).toInt())
        }
        return output
    }
}
