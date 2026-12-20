/* SPDX-License-Identifier: Apache-2.0 */

package com.soniclab.fx.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import com.soniclab.fx.audio.Diagnostics
import com.soniclab.fx.audio.NativeBand
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.soniclab.fx.audio.FxSettings
import com.soniclab.fx.audio.SpatialProcessor

class MainActivity : ComponentActivity() {
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // Permission result handled in viewmodel
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                FxScreen(viewModel = viewModel(), activity = this)
            }
        }
    }

    fun requestForegroundServicePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { // Android 14+
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.FOREGROUND_SERVICE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.FOREGROUND_SERVICE)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FxScreen(viewModel: FxViewModel, activity: MainActivity) {
    val settings by viewModel.settings.collectAsState()
    val status by viewModel.status.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    val effectsScroll = rememberScrollState()
    val localScroll = rememberScrollState()

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("SonicLab FX", fontWeight = FontWeight.Bold) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 },
                        text = { Text("Effets système") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 },
                        text = { Text("Fichiers audio") })
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(if (selectedTab == 0) effectsScroll else localScroll),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectedTab == 1) {
                Spacer(Modifier.height(4.dp))
                Text("Le binaural avec hauteur et profondeur se fait ici, à partir d’un fichier WAV. Pour Spotify, utilise l’onglet Effets système.", fontSize = 13.sp)
                BinauralPanel()
                return@Column
            }
            Spacer(Modifier.height(4.dp))
            Text("Spotify et autres apps", fontWeight = FontWeight.Bold)
            Text("Lance la musique dans ton app, puis active SonicLab ici. Ces effets dépendent d’Android et n’utilisent pas le binaural des fichiers audio.", fontSize = 13.sp)
            // Status & Toggle
            StatusCard(status, settings.enabled, viewModel, activity)

            val bands by Diagnostics.bands.collectAsState()
            val reportNow by Diagnostics.report.collectAsState()
            Text(if (reportNow.contains("Sessions Spotify actives : [") && !reportNow.contains("Sessions Spotify actives : []")) "Spotify détecté" else "En attente de session audio", color = MaterialTheme.colorScheme.primary)
            SectionTitle("Mouvement stéréo")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) motion@{
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Mouvement automatique", Modifier.weight(1f))
                        Switch(checked = settings.spatial8d, onCheckedChange = { viewModel.toggleOrbit() })
                    }
                    val randomStereo = settings.motionMode == FxSettings.MOTION_STEREO_RANDOM
                    val rhythmicStereo = settings.motionMode == FxSettings.MOTION_STEREO_RHYTHM
                    val stereoOnly = randomStereo || rhythmicStereo || settings.motionMode == FxSettings.MOTION_STEREO_ALTERNATE
                    Text(when {
                        rhythmicStereo -> "Le son tient sur un côté, puis passe de l’autre avec un fondu court. Pas de hauteur, de distance ni d’orbite."
                        randomStereo -> "Positions stéréo imprévisibles, avec des transitions douces et sans orbite. Pas de hauteur ni d’avant/arrière."
                        stereoOnly -> "Alterne uniquement entre l’oreille gauche et la droite, sans hauteur ni distance."
                        else -> "Rotation stéréo et indices avant/arrière expérimentaux. Pour la hauteur binaurale, utilise Fichiers audio."
                    }, fontSize = 12.sp)
                    if (rhythmicStereo) {
                        SliderSection(
                            "Temps entre deux côtés",
                            com.soniclab.fx.audio.StereoRhythm.sliderPosition(settings.rhythmInterval),
                            0f..1f,
                            String.format(java.util.Locale.FRANCE, "%.2f s", settings.rhythmInterval),
                            "Durée d’un côté à l’autre, sans synchronisation au morceau."
                        ) { viewModel.setRhythmInterval(com.soniclab.fx.audio.StereoRhythm.sliderInterval(it)) }
                    } else if (randomStereo) {
                        SliderSection("Cadence", settings.randomCadence.coerceIn(1f,6f), 1f..6f, "${settings.randomCadence.toInt()} s", "Rapide ← → Lent : varie le temps passé à chaque position.") { viewModel.setRandomCadence(it) }
                    } else {
                        SliderSection("Durée du cycle", settings.spatialRotation.coerceIn(4f,60f), 4f..60f, "${settings.spatialRotation.toInt()} s", "Rapide ← → Lent : durée d’un aller-retour complet.") { viewModel.updateSpatialRotation(it) }
                    }
                    SliderSection("Amplitude", settings.spatialPanDepth.coerceIn(0f,1f), 0f..1f, "${(settings.spatialPanDepth*100).toInt()} %", "Discret ← → Prononcé : écart de volume entre les oreilles.") { viewModel.updateSpatialPanDepth(it) }
                    if (!stereoOnly) SliderSection("Immersion", settings.orbitImmersion, 0f..1f, "${(settings.orbitImmersion*100).toInt()} %", "0 % : balance seule. 100 % : aigus atténués derrière et dans l’oreille éloignée, profondeur renforcée.") { viewModel.updateOrbitImmersion(it) }
                    Text("Trajectoire", fontWeight = FontWeight.Bold)
                    listOf("8D Classic", "Spirale", "Vague", "Immersion libre", "Variations douces", "Personnalisé", "Gauche / droite (pur)", "Aléatoire fluide (stéréo)", "Gauche / droite rythmé").forEachIndexed { index, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = settings.motionMode == index, onClick = { viewModel.setMotionMode(index) })
                            Text(name)
                        }
                    }
                    if (!stereoOnly && settings.motionMode != 0) {
                        SliderSection("Distance", settings.motionDistance, 0f..1f, "${(settings.motionDistance*100).toInt()} %", "0 : fixe. 100 : éloignement marqué.") { viewModel.setMotionDistance(it) }
                        SliderSection("Cycle de distance", settings.distancePeriod, 4f..90f, "${settings.distancePeriod.toInt()} s", "Durée du rapprochement et éloignement.") { viewModel.setDistancePeriod(it) }
                        SliderSection("Élévation", settings.motionHeight, 0f..1f, "${(settings.motionHeight*100).toInt()} %", "Simulation verticale par filtres, non binaurale.") { viewModel.setMotionHeight(it) }
                        SliderSection("Cycle vertical", settings.heightPeriod, 4f..90f, "${settings.heightPeriod.toInt()} s", "Durée de la montée et descente.") { viewModel.setHeightPeriod(it) }
                        SliderSection("Fluidité", settings.motionSmooth, 0f..1f, "${(settings.motionSmooth*100).toInt()} %", "Lissage des changements de distance et hauteur.") { viewModel.setMotionSmooth(it) }
                    }
                    if (stereoOnly) return@motion
                    Text("Test vertical Android · expérimental", fontWeight = FontWeight.Bold)
                    Text("Test isolé : rotation, balance et distance neutralisées. Le test reste temporaire.", fontSize = 12.sp)
                    listOf("Trajectoire normale", "Haut", "Centre", "Bas", "Oscillation verticale").forEachIndexed { i, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = settings.elevationTest == i, onClick = { viewModel.setElevationTest(i) })
                            Text(name)
                        }
                    }
                    Row {
                        listOf("A", "B", "C", "D").forEachIndexed { i, name ->
                            TextButton(onClick = { viewModel.setElevationProfile(i) }) { Text(if (settings.elevationProfile == i) "[$name]" else name) }
                        }
                    }
                    SliderSection("Intensité verticale", settings.elevationStrength, 0f..1f, "${(settings.elevationStrength*100).toInt()} %", "Profondeur du creux spectral, sans gain positif.") { viewModel.setElevationStrength(it) }
                    val position by com.soniclab.fx.audio.OrbitEffect.position.collectAsState()
                    val angle = position.first
                    val orbitColor = MaterialTheme.colorScheme.primary
                    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    Text("Avant", Modifier.align(Alignment.CenterHorizontally))
                    Canvas(Modifier.fillMaxWidth().height(190.dp)) {
                        val r = size.height * 0.25f
                        val a = angle * kotlin.math.PI / 180.0
                        drawOval(trackColor, topLeft = Offset(center.x-r, center.y-r*0.5f), size = androidx.compose.ui.geometry.Size(2*r,r), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                        drawLine(trackColor, Offset(center.x, center.y-size.height*0.4f), Offset(center.x, center.y+size.height*0.4f))
                        drawCircle(trackColor, r * 0.33f, center)
                        val radius = r * (1f + position.second * 0.65f)
                        val point = Offset(center.x + radius * kotlin.math.sin(a).toFloat(), center.y - radius * 0.5f * kotlin.math.cos(a).toFloat() - position.third * size.height * 0.22f)
                        drawLine(trackColor, center, point, strokeWidth = 2.dp.toPx())
                        drawCircle(orbitColor, 7.dp.toPx(), point)
                    }
                    Text("Distance ${(position.second*100).toInt()} % · Hauteur ${(position.third*100).toInt()} % · simulation", Modifier.align(Alignment.CenterHorizontally), fontSize = 12.sp)
                    TextButton(onClick = { viewModel.toggleOrbitDirection() }) { Text(if (settings.orbitReverse) "Départ vers la gauche" else "Départ vers la droite") }
                    SliderSection("Balance stéréo", settings.balance, -1f..1f, balanceLabel(settings.balance), "Gauche ← → Droite : décale le centre sonore. Teste ce réglage sans 8D.") { viewModel.updateBalance(it) }
                    TextButton(onClick = { viewModel.updateBalance(0f) }) { Text("Recentrer") }
                }
            }
            SectionTitle("Égaliseur natif")
            if (bands.isEmpty()) Text("Démarre SonicLab et lance une musique pour afficher les fréquences.")
            val mapped = bands.map { band -> (0 until FxSettings.BAND_COUNT).minByOrNull { kotlin.math.abs(kotlin.math.ln(band.hz / FxSettings.bandFrequency(it))) } ?: 0 }
            val gains = mapped.map { settings.eqBandGains[it] }
            if (bands.isNotEmpty()) {
                val color = MaterialTheme.colorScheme.primary
                val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                            val limit = maxOf(15f, bands.maxOf { maxOf(kotlin.math.abs(it.min), kotlin.math.abs(it.max)) })
                            fun point(i: Int): Offset = Offset(size.width * (i + 0.5f) / bands.size, size.height * (0.5f - gains[i].coerceIn(-limit, limit) / (2 * limit)))
                            for (i in 0..4) drawLine(gridColor, Offset(0f, size.height*i/4), Offset(size.width, size.height*i/4))
                            for (i in 1 until gains.size) drawLine(color, point(i-1), point(i), strokeWidth = 3.dp.toPx())
                            for (i in gains.indices) drawCircle(color, 4.dp.toPx(), point(i))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) { bands.forEach { Text(formatFreq(it.hz), fontSize = 10.sp) } }
                    }
                }
                bands.forEachIndexed { i, band ->
                    SliderSection(formatFreq(band.hz), gains[i].coerceIn(band.min, band.max), maxOf(-15f, band.min)..minOf(15f, band.max), "${"%.1f".format(gains[i])} dB", bandHelp(band.hz)) { viewModel.updateEqBand(mapped[i], it) }
                }
                Text("Préréglages", fontWeight = FontWeight.Bold)
                val presets = listOf("Neutre" to listOf(0f,0f,0f,0f,0f), "Graves" to listOf(5f,3f,0f,-1f,-2f), "Voix" to listOf(-4f,-2f,3f,4f,0f), "Rock" to listOf(3f,2f,-2f,3f,4f), "Immersion" to listOf(3f,1f,-1f,2f,3f), "Électro" to listOf(4f,2f,-2f,1f,3f))
                presets.chunked(2).forEach { pair -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { pair.forEach { preset -> OutlinedButton(modifier = Modifier.weight(1f), onClick = { viewModel.applyPreset(listOf(60f,230f,910f,3600f,14000f).zip(preset.second)) }) { Text(preset.first) } } } }
                Row { TextButton(onClick = { viewModel.savePreset() }) { Text("Sauver mon profil") }; TextButton(onClick = { viewModel.loadPreset() }) { Text("Rappeler") } }
                TextButton(onClick = { viewModel.resetEq() }) { Text("Réinitialiser") }
            }
            HorizontalDivider()
            var experimental by remember { mutableStateOf(false) }
            TextButton(onClick = { experimental = !experimental }) { Text(if (experimental) "Masquer les effets expérimentaux" else "Effets expérimentaux") }
            if (experimental) {
                Text("Disponibilité et effet audible à vérifier sur ton appareil.")
                SliderSection("Renfort des graves", settings.bassGainDb.coerceIn(0f,12f), 0f..12f, "${(settings.bassGainDb.coerceIn(0f,12f)/12f*100).toInt()} %", "Moins ← → Plus de puissance dans les basses.") { viewModel.updateBass(it) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Spatialisation native", Modifier.weight(1f)); Switch(checked = settings.spatial3d, onCheckedChange = { viewModel.toggleNativeSpatial(it) }) }
                if (settings.spatial3d) SliderSection("Intensité", settings.spatialWidth, 0f..1f, "${(settings.spatialWidth*100).toInt()} %", "Scène étroite ← → Large ; effet non validé.") { viewModel.updateSpatialWidth(it) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Réverbération native", Modifier.weight(1f)); Switch(checked = settings.reverbMix > 0f, onCheckedChange = { viewModel.updateReverbMix(if (it) 1f else 0f) }) }
                if (settings.reverbMix > 0f) Row { listOf("Petite" to 0.1f,"Moyenne" to 0.5f,"Grande" to 0.9f).forEach { (name,value) -> TextButton(onClick = { viewModel.updateReverbRoom(value) }) { Text(name) } } }
            }
            var showDiagnostic by remember { mutableStateOf(false) }
            TextButton(onClick = { showDiagnostic = !showDiagnostic }) { Text(if (showDiagnostic) "Masquer le diagnostic" else "Diagnostic avancé") }
            val report by com.soniclab.fx.audio.Diagnostics.report.collectAsState()
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            if (showDiagnostic) Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Diagnostic des effets système", fontWeight = FontWeight.Bold)
                    Text(report, fontSize = 12.sp)
                    var manual by remember { mutableStateOf("") }
                    OutlinedTextField(value = manual, onValueChange = { manual = it.filter { c -> c.isDigit() }.take(9) }, label = { Text("Session manuelle (vide = auto)") })
                    TextButton(onClick = {
                        activity.startService(android.content.Intent(activity, com.soniclab.fx.service.FxOverlayService::class.java).apply {
                            action = com.soniclab.fx.service.FxOverlayService.ACTION_MANUAL
                            putExtra("session", manual.toIntOrNull() ?: 0)
                        })
                    }) { Text("Appliquer la session") }
                    TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(report)) }) { Text("Copier le diagnostic") }
                    Text("8D et balance : moteur Android expérimental. Le diagnostic indique le contrôle, pas la preuve audible.", fontSize = 12.sp)
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
fun SectionTitle(title: String) {
    Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
}

@Composable
fun StatusCard(status: FxViewModel.Status, enabled: Boolean, viewModel: FxViewModel, activity: MainActivity) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (enabled) "EFFETS DEMANDÉS" else "DÉSACTIVÉ",
                        fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        color = if (enabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(status.message, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = enabled, onCheckedChange = { viewModel.toggleEnabled() })
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!status.active) {
                    Button(onClick = { viewModel.registerEffect(activity) }) { Text("Démarrer", fontSize = 12.sp) }
                } else {
                    OutlinedButton(onClick = { viewModel.unregisterEffect() }) { Text("Arrêter", fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
fun SliderSection(
    title: String, value: Float, valueRange: ClosedFloatingPointRange<Float>,
    label: String, description: String = "", onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 14.sp)
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (description.isNotEmpty()) Text(description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange, modifier = Modifier.fillMaxWidth())
    }
}

private fun formatFreq(freq: Float): String =
    if (freq >= 1000) "${"%.1f".format(freq / 1000)}kHz" else "${"%.0f".format(freq)}Hz"

private fun balanceLabel(v: Float): String = when {
    v < -0.01f -> "L ${"%.0f".format(v * -100)}%"
    v > 0.01f -> "R ${"%.0f".format(v * 100)}%"
    else -> "Centre"
}

private fun bandHelp(hz: Float): String = when {
    hz < 100 -> "Graves profonds : léger ← → basses puissantes."
    hz < 350 -> "Chaleur : sec ← → rond et épais."
    hz < 1500 -> "Médiums : creusé ← → voix et instruments présents."
    hz < 6000 -> "Clarté : doux ← → précis et incisif."
    else -> "Brillance : feutré ← → aigus détaillés."
}
