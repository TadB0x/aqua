# Aqua for Android

The Android edition uses a dark, monospaced interface with a searchable local library, touch playback controls, and a progress slider. It runs as a standalone app and reads audio through Android's system folder picker.

Open a music folder to browse its audio and subfolders. A UTF-8 sidecar such as `Song.lrc` beside `Song.flac` drives the lyric highlight. The highlight estimates progress between line timestamps. With no usable sidecar, Aqua reads MP3 ID3v2.3/v2.4 USLT or native FLAC Vorbis-comment lyrics and opens a scrollable reader. Use **Tracks** to return to the list and **Lyrics** to reopen the transcript.

The preview requires Android 8.0 or newer. Playback is tied to the activity, and this version focuses on local files and in-app controls.

## Telegram downloads

Start Shizuku 13 or newer, open Aqua, tap **Telegram**, and grant access when prompted. Aqua searches for audio and matching LRC files in the shared storage folders of Telegram's web and Play Store editions. Select a track to play the original file in place. Tap **Telegram** again to rescan after downloading more music, or tap **Folder** to switch back to a regular music folder.

The source covers the Telegram package folders under Android/data and Android/media, plus the legacy Telegram and Download/Telegram folders. Start Shizuku in root mode on a rooted device to include the Telegram web edition's private cache for your Android profile. Aqua reads playable local audio from that cache on demand without writing a copy. This covers recognized audio files and some extensionless audio with detectable headers. Encrypted cache entries and incomplete downloads require Telegram.

## Download

[Download the APK for Android](https://github.com/TadB0x/aqua/raw/refs/heads/android/aqua-android.apk) from the `android` branch.

## Build

With JDK 17, Gradle 8.9, and Android SDK platform 35 installed, run `gradle -p android assembleDebug` from the repository root. The result is a debug-signed APK. The Android APK GitHub workflow builds and uploads it on pushes to the `android` branch.
