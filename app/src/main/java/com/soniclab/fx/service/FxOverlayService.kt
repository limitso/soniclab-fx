/* SPDX-License-Identifier: Apache-2.0 */

package com.soniclab.fx.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.soniclab.fx.R
import com.soniclab.fx.audio.AudioSessionDetector
import com.soniclab.fx.audio.FxSettings
import com.soniclab.fx.audio.SpatialProcessor
import com.soniclab.fx.audio.StereoRhythm
import com.soniclab.fx.audio.SystemEffectManager
import com.soniclab.fx.ui.MainActivity

class FxOverlayService : Service(), AudioSessionDetector.SessionListener {

    private lateinit var audioManager: AudioManager
    private lateinit var sessionDetector: AudioSessionDetector
    private val effectManager = SystemEffectManager()
    private var currentSettings = FxSettings()
    private var detecting = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val orbit = com.soniclab.fx.audio.OrbitEffect()
    private val orbitTick = object : Runnable {
        override fun run() {
            if (!detecting) return
            orbit.update(effectManager.getAttachedSessions().toSet(), currentSettings)
            val rhythmic = currentSettings.enabled && currentSettings.rhythmicStereo
            handler.postDelayed(this, if (rhythmic) StereoRhythm.systemTickMs(currentSettings.rhythmInterval) else 50L)
        }
    }
    private var generation = 0
    private var scanReport = "Scan en attente"
    private var manualId: Int? = null
    private var spotifyIds = emptySet<Int>()
    private fun reconcile() {
        val desired = manualId?.let { setOf(it) } ?: spotifyIds.ifEmpty { sessionDetector.getActiveSessions().toSet() }.ifEmpty { setOf(0) }
        effectManager.getAttachedSessions().filter { it !in desired }.forEach { effectManager.detachFromSession(it) }
        desired.forEach { effectManager.attachToSession(it) }
        effectManager.applySettings(currentSettings)
        orbit.update(effectManager.getAttachedSessions().toSet(), currentSettings)
        publishDiagnostics()
    }
    private fun scan() {
        val token = generation
        worker.execute {
            val result = com.soniclab.fx.audio.PrivilegedScan.scan()
            handler.post {
                if (detecting && token == generation) {
                    spotifyIds = result.ids
                    scanReport = result.report
                    reconcile()
                    updateNotification("SonicLab FX : ${effectManager.getAttachedSessions().count { it > 0 }} sessions")
                    handler.postDelayed({ if (detecting && token == generation) scan() }, 5000)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        sessionDetector = AudioSessionDetector(audioManager)
        createNotificationChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification("SonicLab FX — active"),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE_SETTINGS -> {
                val s = FxSettings(
                    enabled = intent.getBooleanExtra("enabled", false),
                    eqBandGains = intent.getFloatArrayExtra("eqGains") ?: FloatArray(FxSettings.BAND_COUNT),
                    bassGainDb = intent.getFloatExtra("bass", 0f),
                    trebleGainDb = intent.getFloatExtra("treble", 0f),
                    balance = intent.getFloatExtra("balance", 0f),
                    reverbMix = intent.getFloatExtra("reverbMix", 0f),
                    reverbRoomSize = intent.getFloatExtra("reverbRoom", 0.5f),
                    preampGainDb = intent.getFloatExtra("preamp", 0f),
                    enhanceEnabled = intent.getBooleanExtra("enhance", false),
                    autoNormalize = intent.getBooleanExtra("autoNorm", false),
                    spatialMode = intent.getIntExtra("spatialMode", SpatialProcessor.MODE_OFF),
                    spatial3d = intent.getBooleanExtra("spatial3d", false),
                    spatial8d = intent.getBooleanExtra("spatial8d", false),
                    orbitReverse = intent.getBooleanExtra("orbitReverse", false),
                    surround = intent.getBooleanExtra("surround", false),
                    spatialWidth = intent.getFloatExtra("spatialWidth", 0.6f),
                    spatialRotation = intent.getFloatExtra("spatialRotation", 8f),
                    spatialPanDepth = intent.getFloatExtra("spatialPanDepth", 0.6f),
                    orbitImmersion = intent.getFloatExtra("orbitImmersion", 0.7f),
                    motionMode = intent.getIntExtra("motionMode", 0),
                    motionDistance = intent.getFloatExtra("motionDistance", 0.65f),
                    motionHeight = intent.getFloatExtra("motionHeight", 0.6f),
                    distancePeriod = intent.getFloatExtra("distancePeriod", 19f),
                    heightPeriod = intent.getFloatExtra("heightPeriod", 27f),
                    elevationTest = intent.getIntExtra("elevationTest", 0),
                    elevationProfile = intent.getIntExtra("elevationProfile", 0),
                    elevationStrength = intent.getFloatExtra("elevationStrength", 0.75f),
                    motionSmooth = intent.getFloatExtra("motionSmooth", 0.65f),

                )
                currentSettings = s
                if (s.enabled) {
                    startDetection()
                } else {
                    stopDetection()
                }
                effectManager.applySettings(s)
                orbit.update(effectManager.getAttachedSessions().toSet(), currentSettings)
                publishDiagnostics()
                updateNotification(
                    if (s.enabled) "SonicLab FX — active (${effectManager.getAttachedSessions().size} sessions)"
                    else "SonicLab FX — bypassed"
                )
            }
            ACTION_MANUAL -> {
                manualId = intent.getIntExtra("session", 0).takeIf { it > 0 }
                if (detecting) reconcile()
            }
            ACTION_STOP -> {
                stopDetection()
                effectManager.releaseAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopDetection()
        effectManager.releaseAll()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun startDetection() {
        if (detecting) return
        detecting = true
        sessionDetector.start(this)
        if (sessionDetector.getActiveSessions().isEmpty()) effectManager.attachToSession(0)
        generation++
        scan()
        handler.post(orbitTick)
        Log.i(TAG, "Session detection started")
    }

    private fun stopDetection() {
        detecting = false
        generation++
        handler.removeCallbacksAndMessages(null)
        orbit.clear()
        spotifyIds = emptySet()
        manualId = null
        sessionDetector.stop()
        effectManager.releaseAll()
        com.soniclab.fx.audio.Diagnostics.publishBands(emptyList())
        com.soniclab.fx.audio.Diagnostics.publish("Service arrêté ou effets désactivés")
        Log.i(TAG, "Session detection stopped")
    }

    // --- SessionListener ---

    override fun onSessionStarted(sessionId: Int) {
        handler.post { if (detecting) reconcile() }
    }

    override fun onSessionEnded(sessionId: Int) {
        handler.post { if (detecting) reconcile() }
    }

    private fun publishDiagnostics() {
        com.soniclab.fx.audio.Diagnostics.publishBands(effectManager.nativeBands())
        val shizuku = runCatching { rikka.shizuku.Shizuku.pingBinder() && rikka.shizuku.Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        com.soniclab.fx.audio.Diagnostics.publish("Surveillance : $detecting\nShizuku autorisé : $shizuku (scan privilégié expérimental)\nSessions attachées hors sortie globale : ${effectManager.getAttachedSessions().count { it > 0 }}\nMode manuel : $manualId\n$scanReport\n" + effectManager.report() + "\n" + orbit.report())
    }

    // --- Notification ---

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "SonicLab FX", NotificationManager.IMPORTANCE_LOW)
            .apply { description = "System-wide audio effect active" }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SonicLab FX").setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openIntent).setOngoing(true).build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
    }

    companion object {
        const val ACTION_UPDATE_SETTINGS = "com.soniclab.fx.UPDATE_SETTINGS"
        const val ACTION_MANUAL = "com.soniclab.fx.MANUAL"
        const val ACTION_STOP = "com.soniclab.fx.STOP"
        private const val TAG = "FxOverlayService"
        private const val CHANNEL_ID = "soniclab_fx"
        private const val NOTIFICATION_ID = 1001
    }
}
