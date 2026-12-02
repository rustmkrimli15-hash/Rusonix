# Rusonix

Rusonix is a native Android music player for your own library. It runs on Android 8.0 and later. Music, listening activity, preferences, and offline downloads stay on the device. A Rusonix account and a hosted backend are unnecessary.

## Rusonix 0.8.0 preview

Install **Rusonix-0.8.0-preview.apk** to update an installation signed with the same preview certificate. The main APK supports guest playback and YouTube Music account authorization. The separate Google identity APK is optional.

Explore opens with releases, albums and mood collections from YouTube Music. Tap a release track to start its queue in Rusonix. The four destinations are Explore, Search, Library and Audio Studio. The profile button is in the header. Settings offers light and dark Rusonix Glass.

- **Liked Songs** is local to each Rusonix listener profile. Use the heart in the player, search, Explore or the queue. Open Liked Songs in Explore or Library to search, sort, shuffle or play the collection. Removing a heart updates the collection on this device.
- **For you** requests the selected Google account’s YouTube Music Home and mix shelves. Open **Explore → For you → Sign in with Google** and approve the read-only scope. Personal shelves depend on the provider acknowledging the session. The service uses an undocumented interface and may be unavailable. The public Explore screen stays available to guests. [Account setup](docs/GOOGLE_SETUP.md)
- **Search** offers suggestions, recent searches, automatic results and category tabs. The Commons source includes recording credits. On device searches the local library. Supported audio plays through Media3 with a native queue and background controls.
- **Downloads** are stored privately. Use a track’s download control to save it. The manager supports progress, pause, resume, cancellation and retry. Existing files are matched by source before fetching. New downloads preserve the audio container or remux supported MP4 audio. Catalog metadata and available cover art are written into supported files. Use the offline track menu to export a copy under Music/Rusonix on Android 10 or later. Older offline files keep their original metadata and may lack a provider ID.
- **Library** supports MediaStore scanning, file imports, playlists, album and artist browsing, search and multi-selection. **Audio Studio** includes EQ, bass, preamp, speed, pitch, room processing, presets and interactive binaural positioning using generic MIT KEMAR measurements. The player supports local lyrics, metadata edits and edited AAC/M4A export.
- The API 31+ dock uses Haze for backdrop blur. Older Android versions use a higher-opacity surface. The player shortcut opens full-screen artwork and controls. Swipe the mini-player up to expand it or sideways to change tracks.

See the [0.8.0 changelog and design notes](docs/RELEASE_080.md) and [acceptance report](docs/VERIFICATION_080.md) for the verified scope and remaining limits.

## Build on Ubuntu 24.04

Install Java 17, unzip, and the [Android command-line tools](https://developer.android.com/studio#command-line-tools-only). Extract the Google tools so that `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager` exists. Set `JAVA_HOME` to your Java 17 installation and `ANDROID_HOME` to your SDK directory.

```bash
sudo apt-get update
sudo apt-get install openjdk-17-jdk unzip
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME="$HOME/android-sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
  "platform-tools" "platforms;android-35" "build-tools;35.0.0"

./gradlew --no-daemon :audio:test :app:lintDebug :app:assembleDebug :google-login:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
# Optional Google identity add-on
adb install -r google-login/build/outputs/apk/debug/google-login-debug.apk
```

YouTube extraction uses the GPL-licensed NewPipe Extractor, resolved from JitPack. Android core library desugaring supplies its Java APIs on older devices.

The wrapper pins Gradle 8.11.1 and its distribution checksum. SDK API 35, Build Tools 35.0.0, and the Gradle dependencies are pinned. Debug APKs are signed with the build machine’s debug key.

Use a connected device or emulator to run the Android tests.

```bash
./gradlew --no-daemon :app:connectedDebugAndroidTest
```

To exercise the live download test, pass `-Pandroid.testInstrumentationRunnerArguments.sampleAudioUrl=HTTPS_URL`
with a direct audio URL you are authorized to download. The test compares the offline copy with an exported copy.

## Publish on GitHub

The CI workflow builds a debug APK and runs JVM tests, lint, and Android integration tests. To publish a release, create and back up a release keystore. Set these repository Actions secrets before pushing the matching Git tag.

| Secret | Value |
| --- | --- |
| `RUSONIX_KEYSTORE_B64` | Base64-encoded release keystore |
| `RUSONIX_STORE_PASSWORD` | Keystore password |
| `RUSONIX_KEY_ALIAS` | Signing key alias |
| `RUSONIX_KEY_PASSWORD` | Signing key password |

Set `versionName` and increment `versionCode` in both Android application modules for each release. Push a tag such as `v0.3.0` that matches `versionName`. The workflow verifies both APK signatures and attaches the player, optional identity add-on, source ZIP and SHA-256 checksums to the GitHub release. Keep using the same signing key so Android can install future releases over the existing version. A debug preview and a release signed with a different key require separate installs.

## Source layout

| Module | Responsibility |
| --- | --- |
| `app` | Compose UI, provider search, licensed music discovery, YouTube embed and account display |
| `google-login` | Independently installed identity add-on, Apache-2.0 source, with Google SDK dependencies |
| `library` | MediaStore, SAF, Room, direct downloads, playlists, and MP3 tags |
| `playback` | Media3 session service, PCM processing adapter, and AAC export |
| `audio` | JVM-testable filter, HRTF interpolation, and convolution code |

The player source is licensed under [GPL-3.0-only](LICENSE). The DSP measurements and libraries have their own terms. See the [dependency audit](docs/dependency-audit.md) and [privacy notes](docs/privacy.md).

As an alternative to tapping an Explore tile or search result, the public video link route accepts HTTPS youtu.be links or youtube.com/watch URLs. In Search, choose YouTube, paste the link in the search field and tap **Play in Rusonix**. The recording opens in the native queue.

To exercise the live YouTube Music Explore, mood and album lookup, keyless search, and native screen-off playback test, pass `-Pandroid.testInstrumentationRunnerArguments.youtubeExplore=true`. To repeat the licensed catalog test, add `-Pandroid.testInstrumentationRunnerArguments.catalogQuery=piano` to the connected-device test command. The test fetches two live pages, plays a result through Media3, seeks and checks that playback advances. For a no-cost local setup, start with the player APK alone.
