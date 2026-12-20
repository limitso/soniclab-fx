# SonicLab FX 1.8 alpha : test sur WAV

La version **1.8.4 alpha** réunit deux usages dans le même APK :

- **Effets système → Mouvement stéréo** : lance Spotify sur le téléphone,
  active SonicLab et le mouvement automatique, puis sélectionne **Gauche /
  droite (pur)** ou **Aléatoire fluide (stéréo)**. Pour un premier essai,
  règle l’amplitude à 100 %. L’aléatoire choisit des positions de gauche à
  droite, les tient puis les rejoint progressivement, sans orbite. Ces deux
  modes changent seulement les gains gauche/droite, sans hauteur ni
  avant/arrière. Ils nécessitent une session stéréo contrôlable par Android.
- **Fichiers audio → Binaural Lab** : le rendu avec de la hauteur (et
  l’aléatoire 3D) se fait sur un fichier WAV PCM 16 bits, pas sur Spotify.

### 1.8.6 : Gauche / droite rythmé, cadence rapide

Choisis **Gauche / droite rythmé** dans **Fichiers audio** ou dans
**Effets système → Mouvement stéréo**. À 0,75 s par défaut, le son reste de
chaque côté, puis rejoint l’autre avec un fondu de 120 ms. Le temps d’une
oreille à l’autre est réglable de 0,20 à 2,00 s, par pas de 0,05 s.
Essaie 0,25 s pour commencer (deux allers-retours par seconde).
Ce n’est pas une détection des
temps du morceau. À 100 %, l’effet est maximal ; à 0 % le mode n’atténue
aucun des deux canaux. Le mode de balayage continu reste inchangé.
Pour une comparaison locale nette, essaie un WAV mono. Avec Spotify, lance
la lecture puis active SonicLab et **Mouvement automatique**. Sur Android,
le résultat dépend du contrôle de la session stéréo et reste à écouter sur
le téléphone.

### Tester le binaural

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
