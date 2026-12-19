# SonicLab FX

Equalizer, stereo effects, and local binaural rendering for Android. System effects depend on whether Android allows SonicLab to control the active audio session.

## What it does

- **Effets système**: apply Android audio effects to compatible sessions, such as Spotify. These include pure left/right alternation and smooth, non-orbital random stereo motion. Neither mode provides binaural height or front/back.
- **Fichiers audio**: render up to 30 seconds of a local PCM 16-bit WAV with measured KEMAR binaural filters (including above/below and 3D random positions), independently of Spotify.

See [the French listening guide](TEST_V1.8_FR.md).

## Features

- 10-band parametric EQ (31 Hz – 16 kHz)
- Bass and treble tone control
- Preamp gain
- 3D / 8D spatial audio
- Stereo balance
- Reverb (room simulation)
- AI-style loudness enhancer
- Auto-normalization (targets -14 LUFS)
- Transparent peak limiter with lookahead
- Fully offline, no internet permission needed

## Requirements

- Android 8.0+
- Android 10+: needs [Shizuku](https://shizuku.rikka.app/) installed and running
- Rooted devices: works directly via `su`

## Building

```
./gradlew :app:assembleDebug
```

Debug APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

CI also builds automatically on every push to `main` via GitHub Actions.

## How it registers

The app tries these methods in order:

1. **Shizuku** — no root, just Shizuku running (recommended for Android 10+)
2. **Root** — direct shell access via `su`

On Android 9 and below, the native AudioEffect API works without either.

## License

Apache 2.0
