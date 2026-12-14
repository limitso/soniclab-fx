package com.soniclab.fx.audio

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.SystemClock
import kotlin.math.*

/** Experimental stereo gain modulation, not binaural HRTF. */
class OrbitEffect {
    private val effects = mutableMapOf<Int, DynamicsProcessing>()
    private val failures = mutableMapOf<Int, String>()
    private var phase = 0.0
    private var last = 0L
    fun update(ids: Set<Int>, s: FxSettings) {
        val wanted = if (s.enabled && (s.spatial8d || abs(s.balance) > 0.001f)) ids.filter { it > 0 }.toSet() else emptySet()
        (effects.keys - wanted).forEach { remove(it) }
        failures.keys.retainAll(wanted)
        if (wanted.isEmpty()) { last = 0; phase = 0.0; return }
        val now = SystemClock.elapsedRealtime()
        val dt = if (last == 0L) 0.0 else (now-last).coerceIn(0L, 200L)/1000.0
        last = now
        if (s.spatial8d) phase = (phase + dt * 2 * PI / s.spatialRotation.coerceIn(4f,60f) * if (s.orbitReverse) -1 else 1) % (2*PI)
        val pan = (s.balance + if (s.spatial8d) sin(phase).toFloat()*s.spatialPanDepth else 0f).coerceIn(-1f,1f)
        val left = (20 * log10(sqrt((1-pan.toDouble()).coerceIn(0.0001,1.0)))).toFloat()
        val right = (20 * log10(sqrt((1+pan.toDouble()).coerceIn(0.0001,1.0)))).toFloat()
        for (id in wanted) {
            if (id in failures) continue
            var step = "initialisation"
            try {
                if (Build.VERSION.SDK_INT < 28) error("Android 9 minimum")
                val fx = effects[id] ?: run {
                    step = "creation DynamicsProcessing configuration Android par defaut"
                    DynamicsProcessing(id).also { effects[id] = it }
                }
                step = "verification canaux et controle"
                check(fx.channelCount == 2) { "Deux canaux requis" }
                check(fx.hasControl()) { "Contrôle refusé" }
                step = "activation"
                if (!fx.enabled) fx.enabled = true
                step = "gain gauche $left dB"
                fx.setInputGainbyChannel(0, left.coerceAtLeast(-30f))
                step = "gain droit $right dB"
                fx.setInputGainbyChannel(1, right.coerceAtLeast(-30f))
                step = "verification activation"
                check(fx.enabled) { "Activation refusée" }
            } catch (e: Exception) { remove(id); failures[id] = "$step : $e\n" + e.stackTrace.take(8).joinToString("\n") }
        }
    }
    private fun remove(id: Int) { effects.remove(id)?.let { fx -> runCatching { fx.enabled = false }; runCatching { fx.release() } } }
    fun clear() { effects.keys.toList().forEach { remove(it) }; failures.clear(); last = 0; phase = 0.0 }
    fun report(): String = buildString {
        append("8D / balance (expérimental) : ")
        if (effects.isEmpty()) append("aucun moteur actif")
        effects.forEach { (id, fx) -> append(runCatching { "\nSession $id : canaux=${fx.channelCount}, actif=${fx.enabled}, contrôle=${fx.hasControl()}, G=${fx.getInputGainByChannelIndex(0)} dB, D=${fx.getInputGainByChannelIndex(1)} dB" }.getOrElse { it.toString() }) }
        append("\nEffets DSP declares : ")
        append(runCatching { AudioEffect.queryEffects()?.filter { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }?.joinToString { "${it.name} / ${it.implementor} / ${it.uuid}" }?.ifEmpty { "aucun" } ?: "aucun" }.getOrElse { it.toString() })
        failures.forEach { (id, error) -> append("\nSession $id : $error") }
    }
}
