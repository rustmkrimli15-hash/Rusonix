# Rusonix 0.8.0 preview

## Changes from 0.7.0

- One Rusonix Glass appearance with light and dark variants. Profile moved to the top bar. Explore, Search, Library and Audio Studio share a floating dock. Screen content reserves the measured dock height at the end of each list.
- The mini-player supports swipe-up and horizontal track changes. Now Playing includes a heart, cover-based color, queue, quality information, lyrics and Audio Studio.
- Public Explore filters video shelves and uses playable tracks from actual new releases. Personal Explore requests signed-in Home and mix pages. The Liked Songs collection lives in Room and is immediately available to a guest.
- Search starts after a typing pause. Results offer playback, likes and downloads. Library adds album and artist groups, recently added, text filtering and multi-select playback.
- Room schema 3 tracks saved sources and like timestamps. A source check before scheduling and a second check inside the transfer lock handle repeated requests. Successful installation associates a file with its source in one transaction. Deleting a missing-file record permits a fresh transfer.
- Catalog downloads write file tags, preserve an existing picture and attempt to embed the supplied cover. Public export copies the resulting file. Container detection and Android audio-only MP4 remuxing continue to preserve the encoded audio.

## Design and implementation research

The supplied Apple Music screenshots show a compact artwork-and-transport strip above inset navigation. The YouTube Music images show dense track lists and artwork-led shelves. Rusonix uses those relationships with its own green-gray palette, groove-shaped R mark, Android insets and Material controls. The supplied captures carry Mobbin attribution. Direct Mobbin collection pages were unavailable during research. No screenshot or provider branding was used as application artwork.

SpatialFlow's release and source were inspected for search suggestions, browse/next requests, playlist queues, file handling and artwork tagging. Its source uses a file-presence check and a downloader that names output with an MP3 extension. Rusonix validates source identity, the on-disk file and the detected container independently. The Android implementation uses the existing Rusonix Media3, Room and WorkManager paths. [SpatialFlow release](https://github.com/MythicalSHUB/SpatialFlow/releases/tag/v1.8.2) · [Inspected source](https://github.com/MythicalSHUB/SpatialFlow/tree/ab6336cff795e87a0ac7afa5e3b3d60b219db62b)

## Dependencies introduced in this preview

| Component | Use | License and corresponding source |
| --- | --- | --- |
| Haze 1.5.2 | Compose backdrop rendering | Apache-2.0. [Source and license](https://github.com/chrisbanes/haze/tree/1.5.2) |
| Kyant TagLib Android 1.0.5 | Android file-descriptor bindings | Apache-2.0. [Source and build scripts](https://github.com/Kyant0/taglib/tree/1.0.5) |
| Native TagLib | Container-specific metadata and embedded pictures | Upstream offers LGPL-2.1 or MPL-1.1. The Android AAR includes native shared objects. [Exact native source](https://github.com/taglib/taglib/tree/3c917caf52b6d14bfb548d4dc27d8601815edbe2) |

The APK carries license texts under assets/licenses. Rusonix source is GPL-3.0-only. The dependency audit covers the existing audio engine, HRTF dataset, NewPipe Extractor and Android libraries. [Audit](dependency-audit.md)
