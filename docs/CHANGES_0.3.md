# Changes since 0.2.0

| Commit | Files | Rationale |
| --- | --- | --- |
| 6ef0b9e | docs/BASELINE_AUDIT.md, docs/REQUIREMENTS_STATUS.md | Record the baseline before changing the project. |
| a8a5acf | app/build.gradle.kts, settings.gradle.kts, app/src/main/AndroidManifest.xml | Version code 3, 0.3.0, capability declaration for the optional account add-on. |
| a8a5acf | app/.../Commons.kt, YouTube.kt, DownloadQueue.kt, RusonixModel.kt; library/.../AudioHttp.kt, DirectAudio.kt | Add a licensed audio catalog, pagination, source credits, HTTPS playback and transfer handling, storage checks and sanitized diagnostics. |
| a8a5acf | app/.../HomeScreen.kt, MainActivity.kt, LibraryScreens.kt, PlayerScreens.kt, Look.kt, StudioScreens.kt, Preferences.kt, YouTubePlayer.kt, AccountPanel.kt | Add Home, a native catalog search, foreground YouTube video, account states, library summary, compact rows, theme reset and selectable Light theme. |
| a8a5acf | google-login/build.gradle.kts, LICENSE, src/main/AndroidManifest.xml, src/main/java/dev/rusonix/google/ConnectActivity.kt, src/main/assets/THIRD_PARTY_NOTICES.txt | Isolate Google-specific dependencies and verify identity without a Rusonix server. |
| a8a5acf | .github/workflows/android.yml, .github/workflows/release.yml; app/src/androidTest/.../HybridPlaybackTest.kt | Build both packages, archive source, cover real catalog playback, search, Unicode playlists and transfer regressions. |
| 9b1f5ce | app/.../HomeScreen.kt, LibraryScreens.kt, MainActivity.kt, RusonixModel.kt, YouTube.kt, YouTubeExplore.kt, YouTubePlayer.kt | Add live YouTube publisher shelves, keyless music-title and performer search, foreground playlist playback and a native publisher browser. |
| 9b1f5ce | app/src/androidTest/.../HybridPlaybackTest.kt, YouTubeHomePlaybackTest.kt | Test the feed parser, live search and an actual tap from Home into a playing embedded video. |
| 41831ae | app/src/androidTest/.../YouTubeHomePlaybackTest.kt | Tap the visible Home result through its accessibility bounds and verify decoded video playback. |
| f536b6e | app/.../WelcomeScreen.kt, AccountPanel.kt, MainActivity.kt, and Android tests | Ask for a device Google account on first launch, remember guest or account selection, and remove the developer client-ID prompt from the listener UI. |

App Kotlin paths abbreviated with app/.../ refer to app/src/main/java/dev/rusonix/app/. The application ID, private audio folder and Room database schema are unchanged from version 0.2.0. Additional docs cover Google registration, providers, QA and privacy.
