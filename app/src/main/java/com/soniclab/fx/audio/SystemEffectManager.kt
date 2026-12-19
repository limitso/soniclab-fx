/* SPDX-License-Identifier: Apache-2.0 */

package com.soniclab.fx.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.util.Log

/**
 * Manages Android system audio effects on detected audio sessions.
 * Uses typed audio effect subclasses (Equalizer, BassBoost, etc.)
 * which have public constructors unlike the base AudioEffect class.
 */
class SystemEffectManager {

    private val sessionEffects = mutableMapOf<Int, SessionEffects>()

    data class SessionEffects(
        val equalizer: Equalizer?,
        val bassBoost: BassBoost?,
        val virtualizer: Virtualizer?,
        val reverb: PresetReverb?
    ) {
        fun release() {
            equalizer?.release()
            bassBoost?.release()
            virtualizer?.release()
            reverb?.release()
        }
    }

    fun attachToSession(sessionId: Int): Boolean {
        if (sessionEffects.containsKey(sessionId)) return true

        val eq = create("Égaliseur", sessionId) { Equalizer(0, sessionId) }
        val bb = create("Graves", sessionId) { BassBoost(0, sessionId) }
        val vz = create("Spatialisation", sessionId) { Virtualizer(0, sessionId) }
        val rv = create("Réverbération", sessionId) { PresetReverb(0, sessionId) }
        if (eq == null && bb == null && vz == null && rv == null) return false
        sessionEffects[sessionId] = SessionEffects(eq, bb, vz, rv)
        return true
    }

    private val errors = linkedMapOf<String, String>()
    private fun <T : android.media.audiofx.AudioEffect> create(name: String, id: Int, factory: () -> T): T? {
        return try { factory() } catch (e: Exception) {
            errors["$id/$name"] = e.toString()
            null
        }
    }
    fun nativeBands(): List<NativeBand> = runCatching {
        val eq = (sessionEffects.entries.firstOrNull { it.key > 0 && it.value.equalizer != null }?.value?.equalizer
            ?: sessionEffects.values.firstOrNull { it.equalizer != null }?.equalizer) ?: return emptyList()
        val range = eq.bandLevelRange
        (0 until eq.numberOfBands.toInt()).map { NativeBand(eq.getCenterFreq(it.toShort()) / 1000f, range[0] / 100f, range[1] / 100f) }
    }.getOrDefault(emptyList())
    fun report(): String = buildString {
        for ((id, fx) in sessionEffects) {
            fx.equalizer?.let { eq -> appendLine(runCatching { (0 until eq.numberOfBands.toInt()).joinToString(prefix = "EQ lu : ") { b -> "${eq.getCenterFreq(b.toShort()) / 1000}Hz=${eq.getBandLevel(b.toShort()) / 100f}dB" } }.getOrDefault("Lecture EQ impossible")) }
            appendLine("Session $id" + if (id == 0) " (sortie globale expérimentale)" else "")
            for ((name, effect) in listOf("EQ" to fx.equalizer, "Graves" to fx.bassBoost, "Spatial" to fx.virtualizer, "Réverbération" to fx.reverb)) {
                appendLine("$name : " + if (effect == null) "indisponible" else runCatching { "activé=${effect.enabled}, contrôle=${effect.hasControl()}" }.getOrDefault("état inaccessible"))
            }
        }
        errors.forEach { (key, value) -> appendLine("$key : $value") }
    }

    fun detachFromSession(sessionId: Int) {
        sessionEffects.remove(sessionId)?.release()
        Log.i(TAG, "Effects detached from session $sessionId")
    }

    fun applySettings(settings: FxSettings) {
        for ((_, effects) in sessionEffects) {
            try {
                applyToSession(settings, effects)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to apply settings: ${e.message}")
            }
        }
    }

    private fun applyToSession(settings: FxSettings, effects: SessionEffects) {
        // BassBoost
        effects.bassBoost?.let { bb ->
            try {
                val strength = (settings.bassGainDb.coerceIn(0f, 12f) / 12f * 1000f).toInt()
                bb.setStrength(strength.toShort())
                bb.enabled = settings.bassGainDb > 0f
            } catch (e: Exception) {
                Log.w(TAG, "BassBoost error: ${e.message}")
            }
        }

        // Virtualizer
        effects.virtualizer?.let { vz ->
            try {
                val strength = if (settings.spatial3d && !settings.stereoAlternation) {
                    (settings.spatialWidth * 1000).toInt().coerceIn(0, 1000)
                } else 0
                vz.setStrength(strength.toShort())
                vz.enabled = strength > 0
            } catch (e: Exception) {
                Log.w(TAG, "Virtualizer error: ${e.message}")
            }
        }

        // Reverb
        effects.reverb?.let { rv ->
            try {
                if (settings.reverbMix > 0f && !settings.stereoAlternation) {
                    val preset = when {
                        settings.reverbRoomSize < 0.3f -> PresetReverb.PRESET_SMALLROOM
                        settings.reverbRoomSize < 0.6f -> PresetReverb.PRESET_MEDIUMROOM
                        else -> PresetReverb.PRESET_LARGEROOM
                    }
                    rv.preset = preset
                    rv.enabled = true
                } else {
                    rv.enabled = false
                }
            } catch (e: Exception) {
                Log.w(TAG, "Reverb error: ${e.message}")
            }
        }

        // Equalizer — use setBandLevel via reflection to bypass type issues
        effects.equalizer?.let { eq ->
            try {
                val bands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                for (b in 0 until bands) {
                    val freq = eq.getCenterFreq(b.toShort()) / 1000f
                    val nearest = settings.eqBandGains.indices.minByOrNull { kotlin.math.abs(kotlin.math.ln(freq.coerceAtLeast(1f) / FxSettings.bandFrequency(it))) } ?: 0
                    val level = (settings.eqBandGains[nearest] * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt())
                    eq.setBandLevel(b.toShort(), level.toShort())
                }
                eq.enabled = true
            } catch (e: Exception) {
                errors["EQ réglage"] = e.toString()
                Log.w(TAG, "Equalizer error: ${e.message}")
            }
        }
    }

    fun releaseAll() {
        for ((_, effects) in sessionEffects) {
            effects.release()
        }
        sessionEffects.clear()
    }

    fun getAttachedSessions(): List<Int> = sessionEffects.keys.toList()

    companion object {
        private const val TAG = "SystemEffectManager"
    }
}
