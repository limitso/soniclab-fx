package com.soniclab.fx.ui

import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.soniclab.fx.audio.BinauralLab
import com.soniclab.fx.audio.BinauralMode
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun BinauralPanel() {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var uri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf(BinauralMode.HIGH) }
    var interval by remember { mutableStateOf(1.4f) }
    var rhythmInterval by remember { mutableStateOf(com.soniclab.fx.audio.StereoRhythm.DEFAULT_INTERVAL) }
    var depth by remember { mutableStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Choisis un WAV PCM 16 bits") }
    var output by remember { mutableStateOf<File?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ if(it!=null){uri=it;status="Fichier sélectionné"} }
    DisposableEffect(Unit){onDispose{player?.release(); output?.delete()}}
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Binaural Lab · HRTF mesurées",style=MaterialTheme.typography.titleMedium)
        Text("Test sur les 30 premières secondes d’un WAV. Mets Spotify en pause et coupe les autres effets SonicLab. Les modes 3D utilisent une source mono ; Gauche / droite conserve les canaux du fichier.")
        Button(onClick={picker.launch(arrayOf("audio/*","application/octet-stream"))},enabled=!busy){Text("Choisir un WAV")}
        BinauralMode.entries.forEach { choice ->
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(selected=mode==choice,onClick={mode=choice},enabled=!busy)
                Text(choice.label)
            }
        }
        if (mode == BinauralMode.RANDOM || mode == BinauralMode.PAN) {
            Text(if (mode == BinauralMode.RANDOM) "Temps moyen entre positions" else "Temps d’une oreille à l’autre")
            Text(String.format(Locale.FRANCE, "%.1f s", interval))
            Slider(value=interval,onValueChange={interval=it},valueRange=0.5f..4f,enabled=!busy)
        }
        if (mode == BinauralMode.RHYTHM) {
            Text("Temps entre deux côtés : " + String.format(Locale.FRANCE, "%.2f s", rhythmInterval))
            Slider(
                value = com.soniclab.fx.audio.StereoRhythm.sliderPosition(rhythmInterval),
                onValueChange = { rhythmInterval = com.soniclab.fx.audio.StereoRhythm.sliderInterval(it) },
                enabled = !busy
            )
        }
        if (mode.stereoOnly) {
            Text("Amplitude : ${(depth * 100).toInt()} %")
            Slider(value=depth,onValueChange={depth=it},enabled=!busy)
        }
        Button(enabled=uri!=null&&!busy,onClick={
            val source=uri ?: return@Button; val selected=mode; val timing=(if (mode == BinauralMode.RHYTHM) rhythmInterval else interval).toDouble(); val spread=depth
            player?.release();player=null;output?.delete();output=null;busy=true;status="Calcul en cours…"
            scope.launch { try { output=withContext(Dispatchers.Default){BinauralLab.render(context,source,selected,timing,spread)};status="Rendu prêt" } catch(e:CancellationException){throw e} catch(e:Exception){status="Erreur : ${e.message}"} finally {busy=false} }
        }){Text("Calculer le rendu")}
        Text(status)
        Row { Button(enabled=output!=null&&!busy,onClick={try{player?.release();player=MediaPlayer().apply{setDataSource(output!!.absolutePath);prepare();start()}}catch(e:Exception){status="Lecture : ${e.message}"}}){Text("Écouter")}; TextButton(onClick={player?.release();player=null}){Text("Arrêter")} }
        Text("Rendu 3D : MIT KEMAR (Gardner et Martin, 1994), jeu compact et interpolation inspirés de Binaural HRTF Explorer.")
    } }
}
