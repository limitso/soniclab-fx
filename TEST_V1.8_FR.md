# SonicLab FX 1.8 alpha : test sur WAV

Cette version part du commit 664077bf6121ed3678502a4c9caec52e2ae34c42.
Elle ne modifie ni Spotify ni le DSP système. Les nouveautés sont dans
**Audio local → Binaural Lab**.

1. Avec tes Sony, mets Spotify en pause et désactive les autres effets.
2. Charge le même WAV PCM 16 bits, de préférence mono, que dans le
   [Binaural HRTF Explorer](https://sanduuz.github.io/hrtf-explorer/).
   Dans le navigateur : azimut 0°, interpolation « 3-point linear ».
3. Dans SonicLab, compare **Fixe : +45°**, **Fixe : 0°**, **Fixe : −30°**
   en recalculant puis en écoutant chaque rendu. Les angles ne bougent pas.
   Garde un niveau confortable comparable sans rehausser le volume.
4. **Aléatoire 3D** tient la source à une position puis en choisit une autre,
   sans parcourir les positions intermédiaires. En 1.8.1, le fondu de 450 ms
   démarre et se termine en douceur, même à la vitesse la plus élevée.
5. **Gauche / droite** alterne les gains des canaux stéréo, sans convolution,
   délai, modulation de distance ni filtre de hauteur. La vitesse et
   l'amplitude sont réglables. À 100 %, chaque oreille est isolée à son tour.
   Sur un WAV stéréo, on conserve la séparation d'origine.

Max. 30 secondes par rendu ; format PCM 16 bits mono ou stéréo.
Les versions natives d’Android et navigateur n’ont pas été validées à l’écoute
sur le Nothing Phone (1). Le rendu du navigateur est une référence, pas une
garantie d'une sensation identique.

## Compilation

Décompresse le projet puis utilise le workflow **Android Build** existant,
ou `bash gradlew :app:assembleDebug` avec le SDK Android 36 et JDK 17.
Une APK debug signée par une autre clé ne peut pas remplacer directement une
installation existante : n’efface pas les réglages pour contourner cette erreur.

## Validation locale du moteur

`tests/BinauralSmoke.kt` est un test JVM autonome avec Kotlin 2.0.21.
Il vérifie le jeu KEMAR, les angles et canaux, la réponse à une impulsion,
la balance gauche/droite et la diversité des sauts. Il ne teste pas
l’écoute sur Android.
