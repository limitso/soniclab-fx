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
        private val _position = kotlinx.coroutines.flow.MutableStateFlow(Triple(0f, 0f, 0f))
        val position: kotlinx.coroutines.flow.StateFlow<Triple<Float, Float, Float>> = _position
        val angle: kotlinx.coroutines.flow.StateFlow<Float> = _angle
    }
    private val filterErrors = mutableMapOf<Int, String>()
    private val filterApplied = mutableMapOf<Int, Boolean>()
    private val requestedBands = mutableMapOf<Int, String>()
    private var phase = 0.0
    private var distancePhase = 0.0
    private var heightPhase = 0.0
    private var distance = 0f
    private var height = 0f
    private var last = 0L
    private var wasGainOnly = false
    private var wasRandom = false
    private var wasRhythmic = false
    private var rhythmPhase = 0.0
    private val randomMotion = RandomStereoMotion()
    fun update(ids: Set<Int>, s: FxSettings) {
        val stereoOnly = s.stereoGainOnly
        if (stereoOnly != wasGainOnly) clear() // Drop any spatial filters when switching engines.
        if (s.randomStereo != wasRandom) randomMotion.reset()
        wasGainOnly = stereoOnly
        wasRandom = s.randomStereo
        if (s.rhythmicStereo != wasRhythmic) rhythmPhase = 0.0
        wasRhythmic = s.rhythmicStereo
        val wanted = if (s.enabled && (s.spatial8d || s.elevationTest != 0 || abs(s.balance) > 0.001f)) ids.filter { it > 0 }.toSet() else emptySet()
        (effects.keys - wanted).forEach { remove(it) }
        failures.keys.retainAll(wanted)
        filterErrors.keys.retainAll(wanted)
        filterApplied.keys.retainAll(wanted)
        if (wanted.isEmpty()) { randomMotion.reset(); rhythmPhase = 0.0; last = 0; phase = 0.0; distancePhase = 0.0; heightPhase = 0.0; distance = 0f; height = 0f; _position.value = Triple(0f,0f,0f); _angle.value = 0f; return }
        val now = SystemClock.elapsedRealtime()
        val dt = if (last == 0L) 0.0 else (now-last).coerceIn(0L, 200L)/1000.0
        last = now
        if (s.spatial8d && !s.randomStereo && !s.rhythmicStereo) phase = (phase + dt * 2 * PI / s.spatialRotation.coerceIn(4f,60f) * if (s.orbitReverse) -1 else 1) % (2*PI)
        _angle.value = (((phase * 180 / PI) % 360 + 360) % 360).toFloat()
        val immersion = if (s.spatial8d && !stereoOnly) s.orbitImmersion.coerceIn(0f,1f) else 0f
        if (s.spatial8d || s.elevationTest != 0) {
            distancePhase = (distancePhase + dt * 2 * PI / s.distancePeriod.coerceIn(4f,90f)) % (2*PI)
            heightPhase = (heightPhase + dt * 2 * PI / s.heightPeriod.coerceIn(4f,90f)) % (2*PI)
        }
        val mode = if (s.spatial8d) s.motionMode else 0
        val dWave = if (mode == 4) (0.7*sin(distancePhase) + 0.3*sin(heightPhase)) else sin(distancePhase)
        val hWave = if (mode == 4) (0.7*sin(heightPhase) + 0.3*cos(distancePhase)) else sin(heightPhase)
        val targetD = if (mode in listOf(1,3,4,5)) ((1+dWave)/2).toFloat()*s.motionDistance.coerceIn(0f,1f) else 0f
        val targetH = if (mode in listOf(2,3,4,5)) hWave.toFloat()*s.motionHeight.coerceIn(0f,1f) else 0f
        val alpha = (1-exp(-dt/(0.04+0.65*s.motionSmooth.coerceIn(0f,1f)))).toFloat()
        distance += (targetD-distance)*alpha
        height += (targetH-height)*alpha
        if (!s.spatial8d || mode == 0) { distance = 0f; height = 0f }
        val testing = s.elevationTest != 0 && !stereoOnly
        if (testing) {
            distance = 0f
            height = when (s.elevationTest) { 1 -> 1f; 2 -> 0f; 3 -> -1f; else -> sin(heightPhase).toFloat() }
            _angle.value = 0f
        }
        _position.value = Triple(_angle.value, distance, height)
        val distanceLoss = 9f*distance*immersion
        val rear = if (testing) 0f else ((1 - cos(phase)) / 2).toFloat() * immersion
        val pan = if (testing) 0f else (s.balance + if (s.spatial8d) sin(phase).toFloat()*s.spatialPanDepth else 0f).coerceIn(-1f,1f)
        val left = (20 * log10(sqrt((1-pan.toDouble()).coerceIn(0.0001,1.0)))).toFloat()
        val right = (20 * log10(sqrt((1+pan.toDouble()).coerceIn(0.0001,1.0)))).toFloat()
        val interval = StereoRhythm.interval(s.rhythmInterval.toDouble())
        if (s.rhythmicStereo) rhythmPhase = (rhythmPhase + dt / interval) % 2.0
        val stereoGains = when {
            s.rhythmicStereo -> StereoRhythm.gainsDb(rhythmPhase, interval, s.spatialPanDepth)
            s.randomStereo -> randomMotion.gains(randomMotion.position(dt, s.randomCadence), s.spatialPanDepth)
            s.stereoAlternation -> StereoAlternation.gains(phase, s.spatialPanDepth)
            else -> null
        }
        val leftGain = stereoGains?.first ?: (left - 2f * rear - distanceLoss).coerceAtLeast(-30f)
        val rightGain = stereoGains?.second ?: (right - 2f * rear - distanceLoss).coerceAtLeast(-30f)
        for (id in wanted) {
            if (id in failures) continue
            var step = "initialisation"
            try {
                if (Build.VERSION.SDK_INT < 28) error("Android 9 minimum")
                val fx = effects[id] ?: run {
                    step = "creation DynamicsProcessing configuration Android par defaut"
                    val effect = if (stereoOnly) {
                        val config = DynamicsProcessing.Config.Builder(
                            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                            2, false, 0, false, 0, false, 0, false
                        ).build()
                        DynamicsProcessing(0, id, config)
                    } else DynamicsProcessing(id)
                    effect.also { effects[id] = it }
                }
                step = "verification canaux et controle"
                check(fx.channelCount == 2) { "Deux canaux requis" }
                check(fx.hasControl()) { "Contrôle refusé" }
                step = "activation"
                if (!fx.enabled) fx.enabled = true
                step = "gain gauche $leftGain dB"
                fx.setInputGainbyChannel(0, leftGain)
                step = "gain droit $rightGain dB"
                fx.setInputGainbyChannel(1, rightGain)
                // Keep the proven gain engine alive even if spectral processing fails.
                if (!stereoOnly && id !in filterErrors && (testing || immersion > 0f || filterApplied[id] == true)) {
                    try {
                        val requested = mutableListOf<String>()
                        for (ch in 0..1) {
                            val eq = fx.getPreEqByChannelIndex(ch)
                            check(eq.isInUse) { "Pre-EQ indisponible" }
                            eq.isEnabled = true
                            val far = max(0f, if (ch == 0) pan else -pan) * immersion
                            for (b in 0 until eq.bandCount) {
                                val band = eq.getBand(b)
                                val high = (ln((band.cutoffFrequency / 1000f).coerceAtLeast(1f)) / ln(8f)).coerceIn(0f,1f)
                                band.isEnabled = true
                                val hz = band.cutoffFrequency.coerceAtLeast(20f)
                                val profile = s.elevationProfile.coerceIn(0,3)
                                val center = floatArrayOf(7000f, 8500f, 10000f, 11500f)[profile]
                                val notchCenter = center * (0.72f + 0.28f * height.coerceIn(-1f,1f))
                                val oct = ln(hz/notchCenter)/ln(2f)
                                val strength = s.elevationStrength.coerceIn(0f,1f) * (if (testing) 1f else immersion)
                                val elevationLoss = 14f*abs(height)*strength*exp(-oct*oct/0.32f)
                                band.gain = (-(5f * rear + 5f * far + 6f*distance*immersion) * high - elevationLoss).coerceAtLeast(-18f)
                                requested.add("C$ch B$b ${band.cutoffFrequency}Hz=${band.gain}dB")
                                eq.setBand(b, band)
                            }
                            fx.setPreEqByChannelIndex(ch, eq)
                        }
                        requestedBands[id] = requested.joinToString("; ")
                        filterApplied[id] = testing || immersion > 0f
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
    fun clear() { randomMotion.reset(); rhythmPhase = 0.0; effects.keys.toList().forEach { remove(it) }; failures.clear(); filterErrors.clear(); filterApplied.clear(); requestedBands.clear(); last = 0; phase = 0.0; distancePhase = 0.0; heightPhase = 0.0; distance = 0f; height = 0f; _position.value = Triple(0f,0f,0f); _angle.value = 0f }
    fun report(): String = buildString {
        append(when {
            wasRhythmic -> "Gauche / droite rythmé (gain uniquement) : "
            wasRandom -> "Aléatoire stéréo (gain uniquement) : "
            wasGainOnly -> "Gauche / droite (gain uniquement) : "
            else -> "8D / balance (expérimental) : "
        })
        if (effects.isEmpty()) append("aucun moteur actif")
        effects.forEach { (id, fx) -> append(runCatching { "\nSession $id : canaux=${fx.channelCount}, actif=${fx.enabled}, contrôle=${fx.hasControl()}, G=${fx.getInputGainByChannelIndex(0)} dB, D=${fx.getInputGainByChannelIndex(1)} dB" }.getOrElse { it.toString() }) }
        append("\n3D Motion : angle=${_angle.value}, distance=$distance, elevation=$height")
        effects.forEach { (id, fx) ->
            append("\nDSP $id demandé : ${requestedBands[id] ?: "aucun"}")
            append(runCatching {
                (0..1).joinToString("\n", prefix="\nDSP relu : ") { ch ->
                    val eq = fx.getPreEqByChannelIndex(ch)
                    "C$ch actif=${eq.isEnabled}, bandes=${eq.bandCount}: " + (0 until eq.bandCount).joinToString { b ->
                        val band = eq.getBand(b)
                        "${band.cutoffFrequency}Hz=${band.gain}dB (on=${band.isEnabled})"
                    }
                }
            }.getOrElse { "\nLecture DSP impossible : $it" })
        }
        append("\nImmersion spectrale : ")
        append(filterApplied.filterValues { it }.keys.joinToString().ifEmpty { "inactive" })
        filterErrors.forEach { (id, error) -> append("\nSession $id : filtre indisponible, balance conservée : $error") }
        append("\nEffets DSP declares : ")
        append(runCatching { AudioEffect.queryEffects()?.filter { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }?.joinToString { "${it.name} / ${it.implementor} / ${it.uuid}" }?.ifEmpty { "aucun" } ?: "aucun" }.getOrElse { it.toString() })
        failures.forEach { (id, error) -> append("\nSession $id : $error") }
    }
}
