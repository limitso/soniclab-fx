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
    println("OK : format KEMAR, inversion gauche/droite, hauteur distincte, ordre des canaux, panoramique sans mélange, positions aléatoires et transition progressive.")
}
