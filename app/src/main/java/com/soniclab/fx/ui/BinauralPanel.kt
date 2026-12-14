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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun BinauralPanel() {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var uri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Choisis un WAV PCM 16 bits") }
    var output by remember { mutableStateOf<File?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ if(it!=null){uri=it;status="Fichier sélectionné"} }
    DisposableEffect(Unit){onDispose{player?.release(); output?.delete()}}
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Binaural Lab · HRTF mesurées",style=MaterialTheme.typography.titleMedium)
        Text("Test local uniquement. Mets Spotify en pause et désactive le DSP SonicLab. Casque stéréo. Les 30 premières secondes sont converties en source mono puis spatialisées.")
        Button(onClick={picker.launch(arrayOf("audio/*","application/octet-stream"))},enabled=!busy){Text("Choisir un WAV")}
        listOf("Vertical : -35° à +85°","Orbite horizontale","Trajectoire 3D").forEachIndexed { i,n -> Row { RadioButton(selected=mode==i,onClick={mode=i},enabled=!busy);Text(n) } }
        Button(enabled=uri!=null&&!busy,onClick={
            val source=uri ?: return@Button; val selected=mode
            player?.release();player=null;output?.delete();output=null;busy=true;status="Calcul en cours…"
            scope.launch { try { output=withContext(Dispatchers.Default){BinauralLab.render(context,source,selected){}};status="Rendu prêt" } catch(e:Exception){status="Erreur : ${e.message}"} finally {busy=false} }
        }){Text("Calculer le rendu binaural")}
        Text(status)
        Row { Button(enabled=output!=null&&!busy,onClick={try{player?.release();player=MediaPlayer().apply{setDataSource(output!!.absolutePath);prepare();start()}}catch(e:Exception){status="Lecture : ${e.message}"}}){Text("Écouter")}; TextButton(onClick={player?.release();player=null}){Text("Arrêter")} }
        Text("HRIR : Bill Gardner et Keith Martin, MIT Media Lab, 1994 (KEMAR).")
    } }
}
