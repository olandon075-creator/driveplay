# DrivePlay — XYQEN video player for phone + Android Auto

Native Android (Java, framework only, no web wrapper). Package `com.xyqen.driveplay`, minSdk 26, target 34.

## What it does
- Add videos (file picker, multi-select), add a folder (recursive scan), or Scan phone (MediaStore).
- Playlist with thumbnails, duration, resume position (saved per video), long-press to remove.
- Fullscreen phone player: seek bar, ±10s, next/prev, PiP, auto-hiding controls, aspect-fit.
- Background audio: foreground service + MediaSession + MediaStyle notification. Leaving the player keeps audio playing.
- Android Auto media app: browse playlist on car screen, play/pause/next/prev/seek, artwork + title, steering-wheel/media-button support via MediaSession.
- Parked video: declared `appCategory="video"` + `CAR_LAUNCHER` + automotive feature for Android Automotive OS parked video and the Android Auto video beta. When the car system allows parked video, the full app/player projects to the car screen; the car enforces parked-only.

## Honest limits (Google rules, not app bugs)
- Android Auto does NOT allow video while driving. No legit app can. While driving you get audio + artwork + controls on the car screen.
- Video category on Android Auto is in beta/rolling out (generally available on Android Automotive OS). On a car/phone without it, DrivePlay still appears as a media app in Auto, and full video plays on the phone / PiP.
- Codec support = whatever the phone's MediaPlayer supports (MP4/H.264 safest; some MKV/HEVC may fail with an in-app error).

## Install
1. Install driveplay.apk (allow install from unknown sources when prompted).
2. Open DrivePlay, Add videos / Scan phone, play one once on the phone.
3. Android Auto sideload: in Android Auto settings, tap Version ~10 times to enable Developer settings, then enable "Unknown sources" in Developer settings. Then connect to car; DrivePlay should appear in the app launcher / media apps.
4. If it doesn't appear: check Android Auto > Customize launcher, enable DrivePlay.

## Build
`./build.sh` — direct aapt2/javac/d8/apksigner, signed release APK to ~/workspace/your_files/driveplay.apk. Keystore: driveplay-release.keystore + keystore-password.txt (0600) — back both up.

<!-- Built by Landon · XYQEN · Columbia, SC. If you found this, you read READMEs all the way down. Respect. -->
