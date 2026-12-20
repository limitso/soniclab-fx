/* SPDX-License-Identifier: Apache-2.0 */

package com.soniclab.fx.audio

import android.content.Context

data class FxSettings(
    val enabled: Boolean = false,
    val eqBandGains: FloatArray = FloatArray(BAND_COUNT),
    val bassGainDb: Float = 0f,
    val trebleGainDb: Float = 0f,
    val balance: Float = 0f,
    val reverbMix: Float = 0f,
    val reverbRoomSize: Float = 0.5f,
    val preampGainDb: Float = 0f,
    val enhanceEnabled: Boolean = false,
    val autoNormalize: Boolean = false,
    // Spatial
    val spatialMode: Int = SpatialProcessor.MODE_OFF,
    val spatial3d: Boolean = false,
    val spatial8d: Boolean = false,
    val orbitReverse: Boolean = false,
    val surround: Boolean = false,
    val spatialWidth: Float = 0.6f,
    val spatialRotation: Float = 8f,
    val spatialPanDepth: Float = 0.6f,
    val orbitImmersion: Float = 0.7f,
    val motionMode: Int = 0,
    val motionDistance: Float = 0.65f,
    val motionHeight: Float = 0.6f,
    val distancePeriod: Float = 19f,
    val heightPeriod: Float = 27f,
    val elevationTest: Int = 0,
    val elevationProfile: Int = 0,
    val elevationStrength: Float = 0.75f,
    val motionSmooth: Float = 0.65f,
    val randomCadence: Float = 2f,
    val rhythmInterval: Float = StereoRhythm.DEFAULT_INTERVAL,

) {
    val stereoAlternation: Boolean get() = spatial8d && motionMode == MOTION_STEREO_ALTERNATE

    val randomStereo: Boolean get() = spatial8d && motionMode == MOTION_STEREO_RANDOM
    val rhythmicStereo: Boolean get() = spatial8d && motionMode == MOTION_STEREO_RHYTHM
    val stereoGainOnly: Boolean get() = stereoAlternation || randomStereo || rhythmicStereo

    companion object {
        const val MOTION_STEREO_ALTERNATE = 6
        const val MOTION_STEREO_RANDOM = 7
        const val MOTION_STEREO_RHYTHM = 8
        const val BAND_COUNT = 10
        private const val PREFS_NAME = "soniclab_fx_settings"
        private val BAND_FREQS = floatArrayOf(
            31.25f, 62.5f, 125f, 250f, 500f,
            1000f, 2000f, 4000f, 8000f, 16000f
        )

        fun load(context: Context): FxSettings {
            val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val gains = FloatArray(BAND_COUNT) { b -> p.getFloat("eq_$b", 0f) }
            return FxSettings(
                enabled = p.getBoolean("enabled", false),
                eqBandGains = gains,
                bassGainDb = p.getFloat("bass", 0f),
                trebleGainDb = p.getFloat("treble", 0f),
                balance = p.getFloat("balance", 0f),
                reverbMix = p.getFloat("reverb_mix", 0f),
                reverbRoomSize = p.getFloat("reverb_room", 0.5f),
                preampGainDb = p.getFloat("preamp", 0f),
                enhanceEnabled = p.getBoolean("enhance", false),
                autoNormalize = p.getBoolean("auto_norm", false),
                spatialMode = p.getInt("spatial_mode", SpatialProcessor.MODE_OFF),
                spatial3d = p.getBoolean("spatial_3d", false),
                spatial8d = p.getBoolean("spatial_8d", false),
                orbitReverse = p.getBoolean("orbit_reverse", false),
                surround = p.getBoolean("surround", false),
                spatialWidth = p.getFloat("spatial_width", 0.6f),
                spatialRotation = p.getFloat("spatial_rotation", 8f),
                spatialPanDepth = p.getFloat("spatial_pan_depth", 0.6f),
                orbitImmersion = p.getFloat("orbit_immersion", 0.7f),
                motionMode = p.getInt("motionMode", 0),
                motionDistance = p.getFloat("motionDistance", 0.65f),
                motionHeight = p.getFloat("motionHeight", 0.6f),
                distancePeriod = p.getFloat("distancePeriod", 19f),
                heightPeriod = p.getFloat("heightPeriod", 27f),
                elevationTest = 0,
                elevationProfile = p.getInt("elevationProfile", 0),
                elevationStrength = p.getFloat("elevationStrength", 0.75f),
                motionSmooth = p.getFloat("motionSmooth", 0.65f),
                randomCadence = p.getFloat("randomCadence", 2f),
                rhythmInterval = p.getFloat("rhythmInterval", StereoRhythm.DEFAULT_INTERVAL),

            )
        }

        fun bandFrequency(index: Int): Float = BAND_FREQS[index]
    }

    fun save(context: Context) {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        p.edit().apply {
            putBoolean("enabled", enabled)
            eqBandGains.forEachIndexed { i, g -> putFloat("eq_$i", g) }
            putFloat("bass", bassGainDb)
            putFloat("treble", trebleGainDb)
            putFloat("balance", balance)
            putFloat("reverb_mix", reverbMix)
            putFloat("reverb_room", reverbRoomSize)
            putFloat("preamp", preampGainDb)
            putBoolean("enhance", enhanceEnabled)
            putBoolean("auto_norm", autoNormalize)
            putInt("spatial_mode", spatialMode)
            putBoolean("spatial_3d", spatial3d)
            putBoolean("spatial_8d", spatial8d)
            putBoolean("orbit_reverse", orbitReverse)
            putBoolean("surround", surround)
            putFloat("spatial_width", spatialWidth)
            putFloat("spatial_rotation", spatialRotation)
            putFloat("spatial_pan_depth", spatialPanDepth)
            putFloat("orbit_immersion", orbitImmersion)
            putInt("motionMode", motionMode)
            putFloat("motionDistance", motionDistance)
            putFloat("motionHeight", motionHeight)
            putFloat("distancePeriod", distancePeriod)
            putFloat("heightPeriod", heightPeriod)
            putInt("elevationProfile", elevationProfile)
            putFloat("elevationStrength", elevationStrength)
            putFloat("motionSmooth", motionSmooth)
            putFloat("randomCadence", randomCadence)
            putFloat("rhythmInterval", rhythmInterval)

            apply()
        }
    }
}
