# Rusonix 0.4.0 preview

Tapping a video result starts the official player on a full-screen Rusonix page. The page keeps the video visible above other recordings from the current list. Android Back returns to the previous screen. Playlists use YouTube's playlist controls. The tapped recording starts as soon as the provider allows. Playback is foreground-only and subject to uploader and region restrictions. Background YouTube audio, YouTube downloads and private YouTube Music library sync remain unavailable.

A listener can choose a Google account through Android, continue as a guest or enter an email for a device-local profile label. The latter requires no system account chooser or password and grants no Google authorization.

The debug APK installed over the previous preview on Android 11. All 16 Android tests passed with live discovery, media download, and YouTube playback enabled. The Home test measured 0.31 to 1.75 seconds of decoded KEXP playback after a single tap. A separate check searched Streets, tapped Doja Cat's official video, observed its Pause control and 0:02 elapsed of 4:33, and returned to Search using Back. [Test device screenshot](qa/streets-040.png)
