# Aqua for Android

The Android edition uses a dark, monospaced interface with a searchable local library, touch playback controls, and a progress slider. It runs as a standalone app and reads audio through Android's system folder picker.

Open a music folder to browse its audio and subfolders. A UTF-8 sidecar such as `Song.lrc` beside `Song.flac` drives the lyric highlight. The highlight estimates progress between line timestamps. With no usable sidecar, Aqua reads MP3 ID3v2.3/v2.4 USLT or native FLAC Vorbis-comment lyrics and opens a scrollable reader. Use **Tracks** to return to the list and **Lyrics** to reopen the transcript.

The preview requires Android 8.0 or newer. Playback is tied to the activity, and this version focuses on local files and in-app controls.

## Build

With JDK 17, Gradle 8.9, and Android SDK platform 35 installed, run `gradle -p android assembleDebug` from the repository root. The result is a debug-signed APK. The Android APK GitHub workflow builds and uploads it on pushes to the `android` branch. Configure `ANTHROPIC_API_KEY` or `CLAUDE_CODE_OAUTH_TOKEN` as a repository Actions secret to enable the Claude Code build step on trusted branch runs.
