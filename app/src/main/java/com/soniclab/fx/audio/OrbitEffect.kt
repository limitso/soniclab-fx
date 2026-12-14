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
    companion object {
        private val _angle = kotlinx.coroutines.flow.MutableStateFlow(0f)
        val angle: kotlinx.coroutines.flow.StateFlow<Float> = _angle
    }
    private val filterErrors = mutableMapOf<Int, String>()
    private val filterApplied = mutableMapOf<Int, Boolean>()
    private var phase = 0.0
    private var last = 0L
    fun update(ids: Set<Int>, s: FxSettings) {
        val wanted = if (s.enabled && (s.spatial8d || abs(s.balance) > 0.001f)) ids.filter { it > 0 }.toSet() else emptySet()
        (effects.keys - wanted).forEach { remove(it) }
        failures.keys.retainAll(wanted)
        filterErrors.keys.retainAll(wanted)
        filterApplied.keys.retainAll(wanted)
        if (wanted.isEmpty()) { last = 0; phase = 0.0; _angle.value = 0f; return }
        val now = SystemClock.elapsedRealtime()
        val dt = if (last == 0L) 0.0 else (now-last).coerceIn(0L, 200L)/1000.0
        last = now
        if (s.spatial8d) phase = (phase + dt * 2 * PI / s.spatialRotation.coerceIn(4f,60f) * if (s.orbitReverse) -1 else 1) % (2*PI)
        _angle.value = (((phase * 180 / PI) % 360 + 360) % 360).toFloat()
        val immersion = if (s.spatial8d) s.orbitImmersion.coerceIn(0f,1f) else 0f
        val rear = ((1 - cos(phase)) / 2).toFloat() * immersion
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
                fx.setInputGainbyChannel(0, (left - 2f * rear).coerceAtLeast(-30f))
                step = "gain droit $right dB"
                fx.setInputGainbyChannel(1, (right - 2f * rear).coerceAtLeast(-30f))
                // Keep the proven gain engine alive even if spectral processing fails.
                if (id !in filterErrors && (immersion > 0f || filterApplied[id] == true)) {
                    try {
                        for (ch in 0..1) {
                            val eq = fx.getPreEqByChannelIndex(ch)
                            check(eq.isInUse) { "Pre-EQ indisponible" }
                            eq.isEnabled = true
                            val far = max(0f, if (ch == 0) pan else -pan) * immersion
                            for (b in 0 until eq.bandCount) {
                                val band = eq.getBand(b)
                                val high = (ln((band.cutoffFrequency / 1000f).coerceAtLeast(1f)) / ln(8f)).coerceIn(0f,1f)
                                band.isEnabled = true
                                band.gain = -(5f * rear + 5f * far) * high
                                eq.setBand(b, band)
                            }
                            fx.setPreEqByChannelIndex(ch, eq)
                        }
                        filterApplied[id] = immersion > 0f
                    } catch (e: Exception) {
                        filterErrors[id] = e.toString()
                        // Release partially configured DSP; next tick restores native defaults.
                        remove(id)
                        continue
                    }
                }
                step = "verification activation"
                check(fx.enabled) { "Activation refusée" }
            } catch (e: Exception) { remove(id); failures[id] = "$step : $e\n" + e.stackTrace.take(8).joinToString("\n") }
        }
    }
    private fun remove(id: Int) { effects.remove(id)?.let { fx -> runCatching { fx.enabled = false }; runCatching { fx.release() } } }
    fun clear() { effects.keys.toList().forEach { remove(it) }; failures.clear(); filterErrors.clear(); filterApplied.clear(); last = 0; phase = 0.0; _angle.value = 0f }
    fun report(): String = buildString {
        append("8D / balance (expérimental) : ")
        if (effects.isEmpty()) append("aucun moteur actif")
        effects.forEach { (id, fx) -> append(runCatching { "\nSession $id : canaux=${fx.channelCount}, actif=${fx.enabled}, contrôle=${fx.hasControl()}, G=${fx.getInputGainByChannelIndex(0)} dB, D=${fx.getInputGainByChannelIndex(1)} dB" }.getOrElse { it.toString() }) }
        append("\nImmersion spectrale : ")
        append(filterApplied.filterValues { it }.keys.joinToString().ifEmpty { "inactive" })
        filterErrors.forEach { (id, error) -> append("\nSession $id : filtre indisponible, balance conservée : $error") }
        append("\nEffets DSP declares : ")
        append(runCatching { AudioEffect.queryEffects()?.filter { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }?.joinToString { "${it.name} / ${it.implementor} / ${it.uuid}" }?.ifEmpty { "aucun" } ?: "aucun" }.getOrElse { it.toString() })
        failures.forEach { (id, error) -> append("\nSession $id : $error") }
    }
}
