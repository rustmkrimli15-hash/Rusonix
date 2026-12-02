# Dependency and provider audit

## Shipped components

| Component | Decision |
| --- | --- |
| [AndroidX Compose, Material 3, Room, Activity, Lifecycle, DataStore](https://github.com/androidx/androidx) | Apache-2.0. Used for the native UI, Android lifecycle, preferences, and local database. Material You wallpaper colors use the Android 12+ API with a Rusonix fallback. |
| [AndroidX Media3 1.6.1](https://github.com/androidx/media/tree/1.6.1) | Apache-2.0. ExoPlayer and MediaSession handle playback and background controls. Media3’s PCM playback chain supplies independent speed and pitch. Transformer encodes AAC/M4A on-device. |
| [AndroidX WorkManager 2.10.1](https://developer.android.com/jetpack/androidx/releases/work) | Apache-2.0. Persists intended offline downloads and schedules retry. Foreground transfers expose progress to Android. |
| [Kotlin coroutines](https://github.com/Kotlin/kotlinx.coroutines) | Apache-2.0. Used for UI state, file I/O, and job cancellation. |
| [mp3agic 0.9.1](https://github.com/mpatric/mp3agic) | MIT. Used only to write a new MP3 copy and update ID3 frames. The project is no longer actively maintained. Rusonix limits the input to the selected local audio file and excludes legacy ID3v2.2 from tagged export. |
| [MIT KEMAR normal-pinna data](https://sound.media.mit.edu/resources/KEMAR.html) | Copyright 1994 MIT Media Laboratory. Bill Gardner and Keith Martin measured the response. Attribution is included in the app and APK. The dataset can be used with attribution under its original terms. |
| [JUnit](https://junit.org/junit4/) | EPL-1.0. Build-time test dependency only. |

Apache-2.0 and MIT dependencies are compatible with GPLv3 when distributed with their notices. License texts for distributed code and measurements are bundled in the APK’s assets.

## Reviewed upstream projects

| Project | License and decision |
| --- | --- |
| [SpatialFlow](https://github.com/MythicalSHUB/SpatialFlow) | Repository advertises Apache-2.0. It documents a native effects and playback stack and credits InnerTube logic and other upstream projects. Its dependency and reused-code provenance would require a file-level review before adoption. Rusonix uses its own UI and processing code. |
| [OuterTune](https://github.com/OuterTune/OuterTune) | GPL-3.0 repository. Useful reference for local-library design. Its YouTube path relies on InnerTube, outside the documented YouTube Data API. |
| [Metrolist](https://github.com/MetrolistGroup/Metrolist) | GPL-3.0 repository. Its README identifies its YouTube Music access as potentially outside YouTube’s terms. Rusonix uses the documented search interface and official links. |
| [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) | GPL-3.0-or-later. A standalone extractor with a JitPack integration and core library desugaring requirements for Android below 33. Its YouTube extraction is outside the selected provider interface. |
| [libmysofa](https://github.com/hoene/libmysofa) | BSD-3-Clause core code, with separately licensed SOFA datasets. Used by the optional development script to read and interpolate the original KEMAR SOFA file. Rusonix distributes the resulting attributed table and its own Kotlin convolver. |

## SpatialFlow implementation review

The review used revision `ab6336c` and the five implementation files named in the brief. `InnerTubeClient.kt` provides browse, search, and player requests. `NewPipeStreamExtractor.kt` delegates stream lookup to NewPipe. `NewPipeDownloader.kt` is a request adapter. `SongDownloader.kt` combines stream selection, transfer, tagging, and library registration and chooses an MP3 filename. `AudioFileManager.java` copies supported files through a pending MediaStore row before publishing them.

Rusonix keeps provider search, direct playback, transfer scheduling, and storage separate. YouTube discovery uses the public API. Direct audio playback and downloads share HTTPS and redirect validation. The import pipeline identifies common containers from file signatures and probes the file with Android before making it available. MediaStore copying uses a pending row. Rusonix did not import SpatialFlow code or assets. [SpatialFlow source](https://github.com/MythicalSHUB/SpatialFlow/tree/ab6336c)

## Measured spatial filters

The asset is a 44.1 kHz grid of interaural filters. Generation samples azimuth at 15° intervals and uses ten elevation rows between −40° and +90°. Each response has 192 stored taps per ear, including any SOFA delay. The playback engine interpolates neighboring responses, resamples to the stream rate, and crossfades on changes. The geometry is rendered with Compose Canvas. Moving the source changes the filter applied to the playing audio.

On a system with `libmysofa1` and Python 3, regenerate the grid from the normal-pinna SOFA file.

```bash
python3 tools/generate_hrir.py /usr/share/libmysofa/MIT_KEMAR_normal_pinna.sofa \
  playback/src/main/assets/kemar.rhri
sha256sum playback/src/main/assets/kemar.rhri
```

- Source SOFA SHA-256 `2768ac841213a7ae11d1ea7fd0f25a69b39216102dc5dd913ea6ba0f0dc57e28`
- Bundled HRIR table SHA-256 `a6ce73c861850846fce88916ccf150fbab4769cc79699c4f9d9b53797fee4929`

The binary asset is included, so building the Android app needs neither libmysofa nor Python.

## 0.3 review and distribution

| Reference revision | Inspected components | Decision |
| --- | --- | --- |
| [SpatialFlow ab6336c](https://github.com/MythicalSHUB/SpatialFlow/tree/ab6336cff795e87a0ac7afa5e3b3d60b219db62b) | InnerTubeClient, NewPipeStreamExtractor, NewPipeDownloader, SongDownloader and AudioFileManager | Design reference only. Upstream declares Apache-2.0 and its dependencies have additional terms. |
| [NewPipeExtractor 85025ee](https://github.com/TeamNewPipe/NewPipeExtractor/tree/85025eebd6d07090dd6b7da216528d5fa2943b8f) | extractor module, YoutubeStreamExtractor | GPL-3.0-or-later. No extractor code or provider media resolution included. |
| [OuterTune 1b91406](https://github.com/OuterTune/OuterTune/tree/1b91406d758a95271e53c44ddfd9ce88b50a904e) | app, prebuilt, Modules.md and local-library architecture | GPL-3.0 upstream. The project's module notes separately identify lyrics and document-file provenance. No upstream binary or app code included. |
| [Metrolist 9448bb8](https://github.com/MetrolistGroup/Metrolist/tree/9448bb85d6842bb8da5359bd46f14d858acf833e) | shared YouTube playback StreamResolver / DefaultStreamResolver, metroproto submodule c65557e | GPL-3.0 upstream. No upstream resolver or protocol implementation included. |

The core app remains GPL-3.0-only. The separately installed google-login app contains original Apache-2.0 source and uses AndroidX Credential Manager / Play-services bridge 1.5.0 (Apache-2.0) and Google's googleid 1.1.1. The latter's published POM points to the Android SDK License. Google Play services artifacts have their own terms. The add-on bundles the third-party notices supplied by its Google AAR dependencies in assets/THIRD_PARTY_NOTICES.txt. The GPL player has no binary dependency on the add-on. A signature-restricted Android activity returns the verified display name and expiration; ID tokens remain inside the add-on. Independently build the player with `:app:assembleDebug`. [Google SDK terms](https://developer.android.com/studio/terms) · [AndroidX credentials](https://developer.android.com/jetpack/androidx/releases/credentials)

The music search adapter uses Wikimedia Commons' official MediaWiki query API to request file metadata, uploader-supplied rights and original media URLs. Accepted results must carry a recognized Creative Commons license URL or explicit public-domain metadata, and an HTTPS media URL on Wikimedia's upload host. Review the recording credits for any downstream reuse. No recordings are bundled. MediaWiki may supply no artwork for an audio recording; the UI then renders Rusonix fallback art. [Image information](https://www.mediawiki.org/wiki/API:Imageinfo) · [Searching](https://www.mediawiki.org/wiki/API:Search)

An earlier 0.3 candidate searched ccMixter successfully. Three tested provider media URLs returned HTTP 403, including the one selected by the on-device player. The shipped default catalog uses Wikimedia Commons. Direct file downloads and the official visible YouTube player follow separate code paths. YouTube streams never enter the native DSP, private cache, or export path. [YouTube developer policies](https://developers.google.com/youtube/terms/developer-policies) · [Embedded-player identification](https://developers.google.com/youtube/terms/required-minimum-functionality)

### YouTube Home and keyless search

The native Home view reads the documented public Atom publication format from three music channels. Title and artist search use Wikidata recording-to-performer and recording-to-video statements (P175 and P1651), followed by public YouTube oEmbed metadata lookups. Public channel IDs are the only curated identifiers. Videos, titles and images come from live responses. No YouTube-private credentials, extractor libraries, playback URL resolution, or bundled media are used. Video playback remains in the official visible YouTube surface. [YouTube Atom feed format](https://developers.google.com/youtube/data/guides/push_notifications) · [Wikidata video identifier](https://www.wikidata.org/wiki/Property:P1651) · [YouTube embed documentation](https://developers.google.com/youtube/iframe_api_reference)

## Version 0.5.0

The previous extractor decision applied to 0.3 and 0.4. Version 0.5 uses TeamNewPipe's GPL-licensed NewPipeExtractor v0.26.1, the version pinned by SpatialFlow. Rusonix implements its own HTTP adapter. The queue stores canonical video identifiers and resolves the media for each new connection. The optional video player remains available. Downloads require rights to the recording. [Extractor source](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.26.1)

## 0.7.0 Explore

Rusonix now reads public shelves and mood and album pages from the YouTube Music web browse endpoint. This is an undocumented client interface whose response can change. The parser, Compose layouts and vector mark are original to Rusonix. The browse request carries locale information. Private account likes use Android account authorization and the documented YouTube Data API separately. Existing Media3 playback and WorkManager offline transfer code handle playable tracks from both surfaces.

## 0.8.0 additions

The player adds Haze 1.5.2 for backdrop blur and the library module adds Kyant TagLib 1.0.5 for metadata and embedded cover art. Versioned sources and native license terms are in [the 0.8.0 release notes](RELEASE_080.md).
