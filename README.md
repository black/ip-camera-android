# IP Camera for Android

Turn your Android phone into a Wi‑Fi camera. Open the address shown in the app in any browser on the same network and watch live. The app also saves a photo when it sees motion, and switches cameras if one goes dark or gets covered.

No cloud, no account, nothing to install on the viewing side.

## Download

[![Download APK](https://img.shields.io/badge/Download-APK-3DDC84?logo=android&logoColor=white)](https://github.com/black/ip-camera-android/releases/latest/download/ip-camera.apk)
[![Latest release](https://img.shields.io/github/v/release/black/ip-camera-android?label=latest)](https://github.com/black/ip-camera-android/releases/latest)

- **[Latest APK](https://github.com/black/ip-camera-android/releases/latest/download/ip-camera.apk)** (Android 7.0+)
- [All releases](https://github.com/black/ip-camera-android/releases)

Open the APK on your phone and allow "install unknown apps" if Android asks.

## Features

| Feature | Detail |
|---|---|
| Live stream | MJPEG over HTTP on port `8080`, up to 20 fps at 720p. Works in any browser and in VLC |
| Web viewer | Built-in page with Snapshot and Fullscreen buttons |
| Multiple viewers | Several people can watch at once |
| Motion detection | Saves a photo when something moves. Low, Medium or High sensitivity |
| Motion gallery | Browse saved photos by day, swipe, zoom, share or delete |
| Auto camera switch | Switches to the other camera if the active one goes dark, is covered or stops working, then switches back when it recovers |
| Screen stays on | Keeps the camera running while streaming or watching for motion |

## App structure

```
app/src/main/java/com/example/ipcamera/
├── MainActivity.kt          App entry point and camera permission
├── camera/
│   ├── CameraController.kt  Opens the camera, checks it's healthy, switches cameras
│   └── LumaGrid.kt          Measures picture brightness
├── motion/
│   ├── MotionDetector.kt    Spots changes between frames
│   ├── MotionMonitor.kt     Motion settings and saving photos
│   └── MotionGallery.kt     Lists and loads saved photos
├── stream/
│   ├── JpegFrameAnalyzer.kt Turns camera frames into JPEGs
│   ├── MjpegServer.kt       Web server and viewer page
│   └── NetworkUtils.kt      Finds the phone's Wi‑Fi address
└── ui/
    ├── CameraScreen.kt      Main camera screen
    └── GalleryScreen.kt     Photo gallery
```

## Controls

| Control | What it does |
|---|---|
| Status (top left) | Shows `LIVE` or `OFF` and the number of viewers. A ⚠ means the camera has a problem |
| Auto-switch ⟳ (top right) | Turns automatic camera switching on or off |
| Motion ◉ (top right) | Turns motion detection on or off |
| Sensitivity | Low, Medium or High. Shown while motion is on |
| Address bar | The link to open in a browser. Copy it, or refresh it after changing Wi‑Fi |
| Photos 🖼 (bottom left) | Opens the motion gallery |
| Start/stop (big button) | Starts or stops streaming |
| Switch camera ⇄ (bottom right) | Switches between the back and front cameras |

## How to use

1. Open the app and allow camera access.
2. Tap the big button. The status changes to **LIVE**.
3. On another device on the **same Wi‑Fi**, open the address shown in the app, for example `http://192.168.0.106:8080`.

| Address | What you get |
|---|---|
| `/` | Viewer page |
| `/stream` | Raw video stream (for VLC or an `<img>` tag) |
| `/snapshot` | A single photo |

> Keep the app open on screen. Android stops the camera when the app is in the background.
>
> The stream has no password. Use it only on networks you trust.

## How it works

```
Camera ──▶ Frame analyzer ──┬──▶ Health check ──▶ switch camera if dark or covered
                            ├──▶ Motion check ──▶ save photo to Pictures/IPCamera
                            └──▶ JPEG ──▶ Web server :8080 ──▶ browsers
```

- The camera sends every frame to one analyzer.
- Four times a second it checks brightness. If the picture stays dark or blank for 2.5 seconds, it switches to the other camera.
- Five times a second it compares the frame with the previous one. If enough of the picture changed, it saves a photo (at most one every 3 seconds).
- Frames become JPEGs only when someone is watching or a photo needs saving, so the app does little work when idle.
- The web server sends each viewer a continuous stream of JPEGs. Viewers stay connected when the camera switches.

## Permissions

| Permission | Why |
|---|---|
| Camera | Record video |
| Internet | Run the web server |
| Network state | Find the phone's Wi‑Fi address |

No storage permission is needed. Photos are saved to `Pictures/IPCamera`.
