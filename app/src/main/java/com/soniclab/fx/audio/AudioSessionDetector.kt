/* SPDX-License-Identifier: Apache-2.0 */

package com.soniclab.fx.audio

import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.util.Log

/**
 * Monitors active audio playback sessions via AudioManager callback.
 * When a new session starts playing, notifies the listener so effects
 * can be attached.
 */
class AudioSessionDetector(private val audioManager: AudioManager) {

    private var listener: SessionListener? = null
    private val trackedSessions = mutableSetOf<Int>()

    private val playbackCallback =
        object : AudioManager.AudioPlaybackCallback() {

            override fun onPlaybackConfigChanged(
                configs: MutableList<AudioPlaybackConfiguration>
            ) {
                Log.d(
                    TAG,
                    "onPlaybackConfigChanged: received ${configs.size} configs"
                )

                val currentIds = mutableSetOf<Int>()

                for (config in configs) {
                    val sessionId = getSessionId(config)
                    val contentType = config.audioAttributes.contentType
                    val usage = config.audioAttributes.usage

                    Log.d(
                        TAG,
                        "Config: sessionId=$sessionId, contentType=$contentType, usage=$usage"
                    )

                    if (sessionId > 0) {
                        currentIds.add(sessionId)
                    }
                }

                val newSessions = currentIds - trackedSessions
                val removedSessions = trackedSessions - currentIds

                for (id in newSessions) {
                    Log.i(TAG, "New audio session: $id")
                    listener?.onSessionStarted(id)
                }

                for (id in removedSessions) {
                    Log.i(TAG, "Audio session ended: $id")
                    listener?.onSessionEnded(id)
                }

                trackedSessions.clear()
                trackedSessions.addAll(currentIds)
            }
        }

    fun start(listener: SessionListener) {
        this.listener = listener

        audioManager.registerAudioPlaybackCallback(
            playbackCallback,
            null
        )

        val current = audioManager.activePlaybackConfigurations

        Log.i(
            TAG,
            "Initial scan: found ${current.size} active playback configurations"
        )

        for (config in current) {
            val sessionId = getSessionId(config)
            val contentType = config.audioAttributes.contentType
            val usage = config.audioAttributes.usage

            Log.d(
                TAG,
                "Initial config: sessionId=$sessionId, contentType=$contentType, usage=$usage"
            )

            if (sessionId > 0 && !trackedSessions.contains(sessionId)) {
                trackedSessions.add(sessionId)

                Log.i(
                    TAG,
                    "Existing audio session: $sessionId"
                )

                listener.onSessionStarted(sessionId)
            }
        }
    }

    fun stop() {
        audioManager.unregisterAudioPlaybackCallback(
            playbackCallback
        )

        for (id in trackedSessions) {
            listener?.onSessionEnded(id)
        }

        trackedSessions.clear()
        listener = null
    }

    fun getActiveSessions(): List<Int> {
        return trackedSessions.toList()
    }

    private fun getSessionId(
        config: AudioPlaybackConfiguration
    ): Int {

        val methodNames = listOf(
            "getAudioSessionId",
            "getSessionId"
        )

        for (methodName in methodNames) {
            try {
                val method = config.javaClass.getMethod(methodName)
                val result = method.invoke(config) as? Int

                if (result != null && result > 0) {
                    return result
                }

            } catch (e: Exception) {
                Log.d(
                    TAG,
                    "$methodName unavailable: ${e.message}"
                )
            }
        }

        Log.w(TAG, "Unable to retrieve audio session ID")

        return 0
    }

    interface SessionListener {
        fun onSessionStarted(sessionId: Int)
        fun onSessionEnded(sessionId: Int)
    }

    companion object {
        private const val TAG = "AudioSessionDetector"
    }
}
