# Android device evidence

The pictures are emulator captures. Local sample tags and artwork-free recordings belong to the QA library. The YouTube and Commons titles, bylines and artwork are live catalog results. They are not bundled recommendations.

| Capture | What to inspect |
| --- | --- |
| [0.2 Library](before-library.png), [Search](before-youtube.png), [Profile](before-profile.png) | Screens before installing the update. The old Search emphasizes external discovery. |
| [0.3 Home](home-360.png), [Search](search-360.png) | A real YouTube publisher shelf and an indexed song search inside the app. Tap a tile to enter the official player. The separate instrumentation test measures advancement of the decoded video clock inside the app. |
| [Library](library-360.png), [Now Playing](player-360.png), [Studio](studio-360.png) | Denser track rows, persistent mini-player, source label, and audio controls. |
| [First launch](first-launch.png), [Android account selection](android-account-chooser.png), [Profile](profile-360.png) | First-launch choice, Android opening Google’s add-account flow on the account-free emulator, and local account status in Profile. |
| [Appearance](appearance-360.png), [light](theme-light.png), [AMOLED](theme-amoled.png), [glass](theme-glass.png) | Theme settings and visible palette changes on the 360 dp test phone. |
| [Larger Home](home-432-font130.png), [larger Appearance](appearance-432-font130.png), [keyboard](ime-432-font130.png) | 432 dp width with Android font scale 1.3. Captures demonstrate a sample of the layout, rather than exhaustive accessibility coverage. |
| [Commons search](commons-live.png), [native playback](commons-playing.png), [external audio preview](export-independent-player.png) | A licensed recording in the app, followed by its exported Ogg file in the separate installed Android audio player. |
| [Airplane-mode playback](offline-playback.mp4), [offline player](offline-playing.png), [landscape](player-landscape.png) | The private cached recording continued advancing with Android airplane mode enabled. |
| [Embedded player](youtube-embed.png), [foreground playback controls](youtube-playback-result.png) | YouTube's official foreground player on the tested public developer video. |

The emulator’s still capture of the WebView can omit video frames. Playback evidence for the Home tile comes from the decoded video dimensions, playing state and measured media time.

Both sizes ran on the Android 11 emulator. Dynamic Material wallpaper colors and Android 12+ blur, Bluetooth devices, and a physical Galaxy were outside this run.
