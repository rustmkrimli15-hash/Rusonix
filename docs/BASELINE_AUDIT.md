# 0.2.0 baseline

Source commit 10e4825, package dev.rusonix.app, version code 2. The earlier API 30 run installed this APK over 0.1.0, exercised local and remote playback, restored a paused queue and retained offline music. The current audit starts with the same emulator and APK.

| Area | Existing behavior and gap |
| --- | --- |
| app / Compose | Library is the landing screen. Search filters local tracks or sends a keyed public metadata request. Video links launch an external activity. Profile has local listeners and statistics only. There is no Google identity dependency, account chooser, or code to authorize a private playlist. |
| library | MediaStore, file picker, Room schema v2, saved direct streams, playlists, tags, favorites, listening history. No destructive schema migration is necessary for 0.3. |
| playback / audio | MediaSessionService and ExoPlayer share a queue for local and HTTPS audio. PCM processing includes measured KEMAR filters, EQ, bass, room effects and speed/pitch. Queue snapshots survive process death. |
| Offline | WorkManager and bounded HTTPS transfers, partial-file validation, deduplication, MediaStore export and metadata sniffing. No provider search result leads directly to a licensed stream. |
| Appearance | Sans is already the default in code. Optional serif, dynamic themes, floating navigation, album tint, two player layouts and real DSP graphs already exist. These features predate 0.3. |
| Tests | Baseline evidence includes 7 JVM DSP tests and 9 Android tests on API 30. These do not prove live keyed YouTube search or a Google sign-in. |

This session relaunched the installed 0.2 APK and used its Search and Profile tabs. The YouTube tab offered an external Music search, key entry and metadata filters. The Profile screen showed listeners and stats. Captures are in docs/qa/before-library.png, before-profile.png and before-youtube.png. These are fresh emulator captures. The original user's comparison images were not available in the two Markdown files.
