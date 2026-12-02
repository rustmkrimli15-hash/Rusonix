# Rusonix 0.8.0 preview verification

The statuses below distinguish exercised behavior from implementation that still needs a real account, different hardware or broader input coverage. Android testing used disposable emulators and the existing preview signing identity.

## Requirements

| Spec | Status | Owning files | Verification and remaining limits |
| --- | --- | --- | --- |
| 1. Continue 0.7.0 and preserve data | PASS | library/LibraryDatabase.kt, Room schema 3 | Installed the published 0.7.0 APK, opened it, added a test playlist to its v2 database and counted five offline records. Installed 0.8.0 over it, started the app and read the same playlist and five offline records from v3. |
| 2. Visual research | PARTIAL | RELEASE_080.md, Look.kt | Reviewed the supplied Mobbin-attributed mobile screenshots. Direct Mobbin collection access was unavailable. |
| 3. SpatialFlow research | PASS | RELEASE_080.md, ExploreFeed.kt, DirectAudio.kt | Inspected the upstream commit, release, music client, Explore and download implementation. Release notes identify exact references and independent Rusonix design decisions. |
| 4. Unified appearance | PASS | Look.kt, StudioScreens.kt, RusonixModel.kt, MainActivity.kt | Reviewed settings and migration from saved appearance. The theme builder, individual style controls and theme file actions were removed from the interface. Expert Studio settings remain separate. |
| 5. Glass treatment | PARTIAL | Glass.kt, Look.kt, MainActivity.kt | API 31+ uses Haze to sample the scrolling content. Android 11 uses a toned surface. Physical GPU behavior and device power costs have not been measured. |
| 6. Typography and spacing | PARTIAL | Look.kt, LibraryScreens.kt, MainActivity.kt | Reviewed rendered Explore on a phone-sized emulator and removed the serif override. The full accessibility font and display-size matrix remains untested. |
| 7. Floating navigation | PARTIAL | MainActivity.kt, Glass.kt | Verified four labeled destinations, a separate top profile control and measured list-end padding. All landscape and accessibility configurations remain untested. |
| 8. Mini-player | PARTIAL | MainActivity.kt, PlayerScreens.kt | Artwork, title, artist, progress, transport, gestures and shared artwork endpoints are implemented. No frame-time benchmark or physical haptics test. |
| 9. Now Playing | PARTIAL | PlayerScreens.kt, Look.kt | Native controls, artwork tint, queue, heart, Studio, lyrics, quality information and gestures share the existing session. Lyrics read local files. No commercial lyrics synchronization service was added. |
| 10. Music discovery | PARTIAL | ExploreFeed.kt, HomeScreen.kt, PersonalExplore.kt | Inspected a rendered public response with real named release tracks and album art. Shelves depend on provider and locale. Private mixes require a signed-in response. |
| 11. Filter video content | PARTIAL | ExploreFeed.kt, PersonalExploreTest.kt | Classification and shelf tests cover known video identifiers and a video shelf carrying otherwise playable rows. Album and playlist rows can lack explicit classifications. Provider changes and localized unclassified shelves require further sampling. |
| 12. Remove YouTube Likes | PASS | PersonalExplore.kt, ExploreFeed.kt, HomeScreen.kt | Removed the private likes request, Data API fallback and dedicated likes UI. Checked current source and guest Explore. |
| 13. Native online integration | PARTIAL | MusicCatalog.kt, YouTube.kt, RusonixModel.kt, playback/PlaybackService.kt | Native song selection uses the Media3 session. Catalog and media availability depend on the provider. Signed-in music recommendations were not confirmed against a personal account. |
| 14. Search | PARTIAL | LibraryScreens.kt, MusicCatalog.kt, RusonixModel.kt | Debounced suggestions and results, filtered category pages, recents and generation-based stale-result suppression. No worst-case network or frame-time benchmark. |
| 15. Google | PARTIAL | PersonalExplore.kt, AccountPanel.kt, GOOGLE_SETUP.md | Guest path, chooser cancellation and response validation exercised. The project owner confirmed package/certificate registration. No private test account was supplied to verify consent, actual personalized shelves, expiry recovery or identity add-on success. |
| 16. Native Liked Songs | PARTIAL | LikedSongs.kt, LibraryDatabase.kt, PlayerScreens.kt, RusonixModel.kt | Local, profile-scoped heart collection with Room uniqueness, offline metadata, search, four sorts, shuffle and play-all. Not all entry points or sorting modes were device-tested. |
| 17. Downloads | PARTIAL | DownloadQueue.kt, DirectAudio.kt, SourceDialogs.kt | WorkManager supports progress, cancel, retry and conditional range resume. Notification visibility depends on OS settings. Tests and external inspection are listed below. |
| 18. Duplicate detection | PARTIAL | AudioHttp.kt, DirectAudio.kt, LibraryDatabase.kt, RusonixModel.kt | Stable canonical sources, unique work and serialized check-and-publish. Legacy 0.7.0 rows have no stored provider ID. A first repeat transfer for an old row can be necessary. |
| 19. Embedded metadata | PARTIAL | DownloadTags.kt, DirectAudio.kt, GlassLibraryTest.kt | A real test file is written by the native tagger. The format matrix and provider-specific artwork quality are not exhaustively verified. Missing-cover status is surfaced in Downloads. |
| 20. Correct format | PARTIAL | Tracks.kt, ExtractAudioTrack.kt, DownloadTags.kt | Original streams and supported audio-only remux are preserved. MP3 metadata export accepts MP3 input. No general encoder for conversion from other codecs to MP3 is included. |
| 21. Storage | PARTIAL | Tracks.kt, DirectAudio.kt, DownloadQueue.kt | Private offline directory, verified publication and Android 10+ MediaStore export to Music/Rusonix. Process death at every publication boundary and low storage were not fault-injected. |
| 22. Library | PARTIAL | LibraryScreens.kt, LikedSongs.kt, LibraryDatabase.kt | Tracks, album and artist groups, playlists, downloads, recently added, selection and filtering. Legacy unrelated local files cannot reliably be reconciled with a provider recording by title. |
| 23. Audio engine | PARTIAL | audio/, playback/, StudioScreens.kt | DSP math, Room-backed presets and the existing audio engine were retained. Physical headphone localization and all parameter combinations have not been requalified. |
| 24. Smoothness | PARTIAL | MainActivity.kt, PlayerScreens.kt, Look.kt | Lazy lists, thumbnail caching, shared artwork transitions and debounced search. No physical-device jank, power or long-session benchmark. |
| 25. Audit and regression fixes | PARTIAL | app/, library/, audio/ | Fixed redundant network transfers, private likes coupling, stale layouts and source identity. The exercised cases below do not establish exhaustive project correctness. |
| 26. Acceptance | PARTIAL | app/src/androidTest/, audio/src/test/ | Individual checks and uncovered cases are listed below. |
| 27. Iterative execution | PASS | release notes, Room schemas, source | Continued the existing modular project, compiled candidates and exercised an in-place upgrade before packaging. |
| 28. Deliverables | PASS | APKs, README.md, RELEASE_080.md, source archive | Both APK signatures and ZIP alignment were checked. The source ZIP is a Git archive of the release tree. Preview signing remains separate from production distribution. |
| 29. Completion report | PASS | VERIFICATION_080.md | Recorded the scope, test evidence and remaining limitations for each numbered requirement. |

## Device and file verification

The two shipped APKs report version 0.8.0, version code 9. The player package is `dev.rusonix.app`. Both passed `apksigner verify` and have SHA-1 certificate fingerprint `73:A5:99:BC:AB:48:EC:A1:52:AE:32:D8:1E:90:87:8A:93:F9:C2:9C`.

The packaged player passed **26 distinct instrumentation tests across two emulator runs**. The Android 11 run completed 22 tests before the session ended. Android 15 ran the remaining four tests successfully: local session playback and listening statistics, MP3 export, AAC trimming, and native playback from live Explore with the display asleep. An earlier candidate failed the Explore UI tap while Android System UI had an ANR dialog in front. The shipped APK passed that check on Android 15. This is split-device coverage, not a full suite on each OS. Seven DSP unit tests passed in the Gradle test cache. Android lint completed on the preceding candidate. Physical device performance remains unmeasured.

| Section 26 acceptance check | Status | Observed result and limits |
| --- | --- | --- |
| Genuine Explore music | PASS | Opened live releases, moods and album tracks. Android 15 screenshot shows the actual titles and covers returned on that run. |
| Music-only Explore | PARTIAL | Rendered public shelves showed music. A parser test rejected a video shelf containing a valid track row. Private and unclassified shelves are not exhaustively sampled. |
| Genuine online search | PASS | Live search returned ENTITY.096, distinct continuation results, and albums, artists and playlists for Queen. |
| Suggestions while typing | PASS | Typed entity.096 and saw live completions. Selecting the suggestion opened the ENTITY.096 top result with playback and download controls. |
| Typing responsiveness | PARTIAL | Search uses background requests and stale-result suppression. No instrumented latency target was measured. |
| Supported native playback | PASS | Live Explore song started in a multi-item Media3 queue. Streamed music advanced with the emulator display asleep. |
| Like from Now Playing | PASS | Tapped the heart on the downloaded Blender audio with Wi-Fi and mobile data disabled. |
| Song appears in Liked Songs | PASS | Opened the local collection and found the same downloaded title. |
| Likes persist after restart | PASS | Force-stopped and reopened the app offline. The collection still contained the song. Separate Room tests reopened the database and verified profile isolation. |
| Unlike removes the song | PASS | Removed the song from the local collection on the emulator while offline. The database toggle test also observed an empty collection. |
| No duplicate likes | PASS | Repeated saves for one profile and song produced one row. |
| Remove YouTube Likes | PASS | Checked both public and personal screen code and removed the provider-backed likes requests. |
| Authorized download | PASS | Shared Blender’s Big Buck Bunny recording into Rusonix and tapped Download. The worker published an M4A file. The direct HTTPS audio tests also passed. |
| Download progress | PARTIAL | Verified byte callbacks during transfer. Android foreground and manager progress UI use those counts. Notification behavior across vendors was not tested. |
| Completed file plays | PASS | Decoded the entire exported provider file with FFmpeg and played the saved track in Rusonix. |
| Correct codec and extension | PASS | FFprobe reported AAC in the downloaded M4A, duration 596.474195 s. The separate MP3 fixture retained MPEG audio. |
| Embedded cover | PASS | FFprobe found an attached JPEG in the provider M4A and an attached PNG in the MP3 regression fixture. |
| Title and artist | PASS | FFprobe read “Big Buck Bunny” and “Blender” from the M4A. The MP3 fixture retained its UTF-8 title “Şəfəq”, artist “Rusonix test” and album “Glass sessions”. |
| Indexed in Library | PASS | Opened Library → Offline and played the completed provider file. |
| Repeated Download | PASS | A second tap for the same provider ID returned the same saved file and source mapping. |
| Simultaneous duplicate requests | PASS | Three concurrent requests for an identical uncached source produced one transfer with received bytes and one file. Four requests for an existing source skipped the network callback. |
| Download after deletion | PASS | Deleted the saved file in the concurrent-transfer test. A new request transferred bytes and published a playable replacement. |
| Offline playback | PASS | Both emulator network transports were disabled. Tapping the stored track brought up the playing state, cover, duration and active transport. |
| Unified appearance and four destinations | PASS | Reviewed the Android 15 Explore, Library and Audio Studio screens. Profile and Settings are top actions. |
| Floating navigation polish | PARTIAL | Viewed the dock with and without album artwork behind it. Polish is subjective; phone-size coverage does not establish tablet or foldable behavior. |
| Mini-player expansion | PARTIAL | Opened Now Playing from the mini-player. Frame pacing, reverse transitions and haptics on hardware are unmeasured. |
| Glass contrast | PARTIAL | Reviewed screenshots. No quantitative contrast audit for every album color or display setting. |
| Sans-serif headings | PASS | Modern Explore, Studio and Library captures show the common sans-serif typography. |
| Removed theme builder | PASS | The shipped Settings screen exposes the unified appearance and library sorting controls. |
| Content clearance | PARTIAL | Reached track, player, library and Studio controls on phone displays. No exhaustive large-type, IME, landscape or foldable test. |
| Light/dark consistency | PARTIAL | Switched the Light control on, checked its selected state and captured Library. Captured Explore in dark mode. Contrast across display configurations still needs review. |
| Local playback | PASS | Local stereo audio advanced through the service and the test recorded listening activity. |
| Existing playlists | PASS | The v2→v3 upgrade kept the seeded playlist. An independent database-reopen test retained Unicode playlist entries. |
| Existing downloads | PASS | Five offline records survived the upgrade. Individual legacy files were not all decoded. |
| Audio effects | PARTIAL | Seven DSP tests covered filters, gain, room and binaural behavior. The device test verified playback-speed changes. Physical listening quality was not scored. |
| Spatial Studio | PARTIAL | The Studio destination renders on Android 15. HRIR rotation/interpolation and ear-specific delays have unit coverage. Physical headphone positioning is unverified. |
| Background playback | PASS | The playback position advanced for a live Explore recording after the screen was put to sleep. |
| Lock-screen controls | PARTIAL | Screen-off playback and the session were exercised. Individual lock-screen buttons and Bluetooth controls were not all exercised. |
| 0.7.0 upgrade | PASS | The same-signed preview installed in place and migrated schema version 2 to 3. The pre-upgrade test playlist and five offline records were still present. |

Private Google account consent and actual recommendations or mixes remain unverified end to end. The optional add-on and main APK were installed on Android 15. Local Liked Songs and guest playback operate independently of Google.

## Android 15 captures

[Explore](qa/glass-080-modern-explore.png) · [Suggestions](qa/glass-080-suggestions.png) · [Top result](qa/glass-080-search.png) · [Offline player](qa/glass-080-offline-player.png) · [Liked Songs](qa/glass-080-liked.png) · [Light Library](qa/glass-080-modern-light.png) · [Audio Studio](qa/glass-080-modern-studio.png)
