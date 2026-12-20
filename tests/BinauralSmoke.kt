package com.soniclab.fx.audio

import java.io.File
import kotlin.math.abs
import kotlin.random.Random

fun main(args: Array<String>) {
    val engine = BinauralRenderer
    val bank = engine.decode(File(args[0]).readBytes())
    check(bank.size == 710)
    val high = engine.interpolate(bank, engine.direction(0.0, 45.0))
    val low = engine.interpolate(bank, engine.direction(0.0, -30.0))
    check(!high.l.contentEquals(low.l))
    val left = engine.interpolate(bank, engine.direction(-90.0, 0.0))
    val right = engine.interpolate(bank, engine.direction(90.0, 0.0))
    fun delta(a: FloatArray,b: FloatArray) = a.zip(b).maxOf { (x,y) -> abs(x-y) }
    check(delta(left.l,right.r) < 1e-5f && delta(left.r,right.l) < 1e-5f)
    check(left.l.sumOf { (it*it).toDouble() } > left.r.sumOf { (it*it).toDouble() })
    // An impulse must reproduce the selected filter channel by channel.
    val impulse = engine.render(floatArrayOf(1f),bank,BinauralMode.HIGH,1.0)
    for (i in high.l.indices) {
        check(abs(impulse[i*2] - high.l[i]) < 1e-7f)
        check(abs(impulse[i*2+1] - high.r[i]) < 1e-7f)
    }
    val mono = FloatArray(44101) { 0.5f }
    val pan = engine.pan(mono,mono,0.5,1f)
    check(pan[0] == 0.5f && abs(pan[1]) < 1e-7f)
    check(abs(pan[44100]) < 1e-7f && pan[44101] == 0.5f)
    for (i in mono.indices step 100) {
        val l = pan[2*i]; val r = pan[2*i+1]
        check(abs(l*l+r*r-0.25f) < 1e-6f)
    }
    // A single-channel stereo file never bleeds into the other ear in PAN.
    val isolated = engine.pan(mono,FloatArray(mono.size),0.5,1f)
    check((1 until isolated.size step 2).all { isolated[it] == 0f })
    val jumps = BinauralRenderer.Jumps(Random(42))
    val seen = mutableSetOf(jumps.current)
    repeat(80) {
        val previous = jumps.current
        val next = jumps.next()
        check(previous.dot(next) < 0.5)
        seen += next
    }
    check(seen.size == 8)
    val fade = BinauralRenderer.JUMP_FADE
    check(engine.jumpMix(-1) == 0f && engine.jumpMix(0) == 0f)
    check(engine.jumpMix(fade) == 1f && engine.jumpMix(fade + 1) == 1f)
    check(abs(engine.jumpMix(fade / 2) - 0.5f) < 0.001f)
    check(engine.jumpMix(1) < 1e-7f && 1f - engine.jumpMix(fade - 1) < 1e-7f)
    var previousMix = -1f
    for (i in 0..fade) {
        val mix = engine.jumpMix(i)
        check(mix >= previousMix)
        previousMix = mix
    }
    repeat(80) { check(jumps.delayFrames(0.35) >= fade + BinauralRenderer.JUMP_MIN_HOLD) }

    val motion = engine.render(FloatArray(44100) { Random(it).nextFloat() * 0.2f },bank,BinauralMode.RANDOM,0.35,Random(42))
    check(motion.all { it.isFinite() })
    val (firstLeft, firstRight) = StereoAlternation.gains(0.0, 1f)
    val (secondLeft, secondRight) = StereoAlternation.gains(kotlin.math.PI, 1f)
    val (midLeft, midRight) = StereoAlternation.gains(kotlin.math.PI / 2, 1f)
    check(abs(firstLeft) < 0.001f && firstRight < -29.9f)
    check(secondLeft == firstRight && secondRight == firstLeft)
    check(abs(midLeft - midRight) < 0.001f)
    check((0..100).all { StereoAlternation.gains(it * 0.1, 1f).let { (l, r) -> l <= 0f && r <= 0f } })
    val randomPan = RandomStereoMotion(Random(12))
    val sameSeed = RandomStereoMotion(Random(12))
    val positions = (0 until 4000).map {
        val position = randomPan.position(0.05, 2f)
        check(position == sameSeed.position(0.05, 2f))
        position
    }
    check(positions.all { it in -1.0..1.0 })
    check(positions.min() == -1.0 && positions.max() == 1.0)
    check(positions.zipWithNext().all { (a, b) -> abs(a - b) < 0.24 }) // Android tick: no abrupt gain target jumps.
    check(positions.zipWithNext().count { (a, b) -> a == b } > 800) // Distinct held positions.
    check(positions.windowed(3).any { (a, b, c) -> a > b && b == c })
    check(positions.windowed(3).any { (a, b, c) -> a < b && b == c })
    check((0..20).all { randomPan.gains(-1.0 + it * 0.1, 1f).let { (l, r) -> l in -30.01f..0f && r in -30.01f..0f } })
    check(randomPan.gains(0.6, 0f) == (0f to 0f))
    randomPan.reset()
    check(randomPan.position(0.0, 2f) == 0.0)
    val stereoRhythm = engine.rhythm(mono, mono, 0.5, 1f)
    fun rhythmAt(seconds: Double) = stereoRhythm[(seconds * 44100).toInt() * 2] to
        stereoRhythm[(seconds * 44100).toInt() * 2 + 1]
    check(rhythmAt(0.0) == (0.5f to 0f) && rhythmAt(0.3) == (0.5f to 0f))
    val (fadeLeft, fadeRight) = rhythmAt(0.44)
    check(abs(fadeLeft - fadeRight) < 0.001f && fadeLeft in 0.34f..0.36f)
    check(abs(rhythmAt(0.5).first) < 1e-7f && rhythmAt(0.75).second == 0.5f)
    check(rhythmAt(1.0) == (0.5f to 0f))
    check((2 until stereoRhythm.size).all { abs(stereoRhythm[it] - stereoRhythm[it - 2]) < 0.0003f })
    val noCrossfeed = engine.rhythm(mono, FloatArray(mono.size), 0.5, 1f)
    check((1 until noCrossfeed.size step 2).all { noCrossfeed[it] == 0f })
    check(engine.rhythm(mono, mono, 0.5, 0f).all { it == 0.5f })
    val (dbLeft, dbRight) = StereoRhythm.gainsDb(0.0, 0.75, 1f)
    check(dbLeft == 0f && abs(dbRight + 30f) < 0.01f)
    check(StereoRhythm.gainsDb(1.0, 0.75, 1f) == (dbRight to dbLeft))
    check(StereoRhythm.gainsDb(0.94, 0.75, 0f) == (0f to 0f))
    val fastInterval = StereoRhythm.MIN_INTERVAL.toDouble()
    check(StereoRhythm.interval(0.01) == fastInterval && StereoRhythm.interval(8.0) == 2.0)
    check(StereoRhythm.sliderInterval(0f) == 0.08f && StereoRhythm.sliderInterval(1f) == 2f)
    val settings = (8..20).map { it / 100f } + (5..40).map { it / 20f }
    check(settings.all { StereoRhythm.sliderInterval(StereoRhythm.sliderPosition(it)) == it })
    val drive = (0..1000).map { StereoRhythm.sliderInterval(it / 1000f) }
    check(drive.zipWithNext().all { (a, b) -> a <= b })
    check(StereoRhythm.systemTickMs(0.08f) == 12L && StereoRhythm.systemTickMs(0.20f) == 25L)
    val fastStereo = engine.rhythm(mono, mono, fastInterval, 1f)
    fun fastAt(seconds: Double): Pair<Float, Float> {
        val i = (seconds * 44100).toInt() * 2
        return fastStereo[i] to fastStereo[i + 1]
    }
    check(fastAt(0.03) == (0.5f to 0f))
    val (fastL, fastR) = fastAt(0.056)
    check(abs(fastL - fastR) < 0.002f && fastL in 0.34f..0.36f)
    check(fastAt(0.09).first < 1e-7f && fastAt(0.09).second == 0.5f)
    check(fastAt(0.17) == (0.5f to 0f))
    check((2 until fastStereo.size).all { abs(fastStereo[it] - fastStereo[it - 2]) < 0.0006f })
    val androidFast = (0..7).map { tick ->
        val elapsed = tick * StereoRhythm.systemTickMs(fastInterval.toFloat()) / 1000.0
        StereoRhythm.gainsDb(elapsed / fastInterval, fastInterval, 1f)
    }
    check(androidFast.first() == (dbLeft to dbRight))
    check(androidFast.last() == (dbRight to dbLeft))
    check(androidFast.count { (l, r) -> l > -29f && r > -29f } >= 3)
    check(androidFast.zipWithNext().all { (a, b) -> a.first >= b.first && a.second <= b.second })
    println("OK : format KEMAR, inversion gauche/droite, hauteur distincte, ordre des canaux, panoramique sans mélange, positions aléatoires et transition progressive.")
}
