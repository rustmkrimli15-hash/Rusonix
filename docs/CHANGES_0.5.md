# 0.5.0 native YouTube audio

Tap a video result in Home, Search or a channel listing to load it into the regular Rusonix player. The search-result menu offers Add to queue, Download and Watch video. The mini-player opens Now Playing. The queue, audio effects and lock-screen session are shared with local files. Each queue item keeps a stable watch URL so the media address can be resolved again after a restart.

Downloads use the existing transfer manager in Library. A combined MP4 is reduced to its compressed audio track before the file is installed in the offline library. Availability depends on the streams YouTube returns. Live streams, login-required videos and native conversion of whole YouTube playlists are outside this version.

## Android 11 emulator verification

- Installed over the 0.4.0 preview with the same debug signer.
- Searched for Streets, tapped Doja Cat's official video, opened the mini-player and observed MP4A-LATM at 44.1 kHz in Now Playing. The playhead reached 0:10 of 4:33. Opened the native queue. [Device screenshot](qa/streets-native-050.png)
- All 16 instrumentation tests passed. The Home test selected a live public KEXP recording, verified its title and additional queue entries in the playing Media3 session, turned the screen off and measured over two seconds of further playback.
- An additional live run downloaded the Blender Foundation's Big Buck Bunny (YE7VzlLtp-4), checked for a nonempty audio-only file with positive duration, exported it, and compared its SHA-256 with the cached copy.
- Seven DSP unit tests passed. Physical handset power management and regional availability were outside this run.
