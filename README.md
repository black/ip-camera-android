# IP Camera for Android

Turn an Android phone into a Wi‑Fi security camera. The app streams the phone's camera to any web browser on the same network, saves a photo whenever it sees motion, and switches to the other camera on its own if the active one goes dark, gets covered or stops working.

Built with Kotlin, Jetpack Compose and CameraX. There's no cloud service, no account and no extra app to install on the viewing side: open a URL in any browser and watch.

[![Download APK](https://img.shields.io/badge/Download-APK-3DDC84?logo=android&logoColor=white)](https://github.com/black/ip-camera-android/releases/latest/download/ip-camera.apk)
[![Latest release](https://img.shields.io/github/v/release/black/ip-camera-android?label=latest)](https://github.com/black/ip-camera-android/releases/latest)

**[⬇ Download the latest APK](https://github.com/black/ip-camera-android/releases/latest/download/ip-camera.apk)** · [All releases](https://github.com/black/ip-camera-android/releases)

---

## Contents

- [Features](#features)
- [Requirements](#requirements)
- [Download](#download)
- [Getting started](#getting-started)
- [Using the app](#using-the-app)
- [Watching the stream](#watching-the-stream)
- [Motion detection](#motion-detection)
- [Motion photo gallery](#motion-photo-gallery)
- [Automatic camera switching](#automatic-camera-switching)
- [How it works](#how-it-works)
- [Project structure](#project-structure)
- [Configuration and tuning](#configuration-and-tuning)
- [Permissions](#permissions)
- [Limitations](#limitations)
- [Troubleshooting](#troubleshooting)
- [Security](#security)
- [License](#license)

---

## Features

- **Live stream to any browser:** MJPEG over HTTP on port `8080`. It works in Chrome, Firefox, Safari and Edge, in VLC, and in an `<img>` tag on your own page.
- **Built-in web viewer:** a dark, mobile-friendly page with **Snapshot** and **Fullscreen** buttons.
- **Motion detection:** saves a full-quality JPEG when something moves, with Low, Medium and High sensitivity.
- **Motion photo gallery:** browse saved photos by day, swipe through them, pinch or double-tap to zoom, and share or delete them.
- **Automatic camera switching:** if the active camera goes dark, is covered, freezes or crashes, the app switches to the other camera and keeps streaming. It returns to your preferred camera once that one works again.
- **Works without viewers:** motion detection runs whether or not anyone is watching. Frames are only turned into JPEGs when a viewer or a motion photo needs them.
- **Clean camera-style interface:** a full-screen preview with icon controls, a live status label, a viewer count and short notices for events.
- **Keeps the screen on** while streaming or watching for motion, so the camera keeps running.

## Requirements

| | |
|---|---|
| Phone | Android 7.0 (API 24) or newer, with at least one camera |
| Network | The phone and the viewer on the same Wi‑Fi network, or the viewer connected to the phone's hotspot |
| Build | Android Studio (recent), JDK 17+, Android SDK 37 |

Versions used: AGP 9.5.3, Kotlin 2.2.10, Compose BOM 2026.02.01, CameraX 1.5.1.

## Download

| | |
|---|---|
| **Latest APK** | [ip-camera.apk](https://github.com/black/ip-camera-android/releases/latest/download/ip-camera.apk) |
| **All versions** | [Releases page](https://github.com/black/ip-camera-android/releases) |

To install:

1. Open the link above on your phone, or download it on a computer and copy the file to the phone.
2. Tap the downloaded `ip-camera.apk`. If Android asks, allow your browser or file manager to **install unknown apps**.
3. Open **IP Camera** and allow camera access.

> Updating: install the new APK over the old one. Your saved motion photos are kept.

<details>
<summary>For maintainers: publishing a new APK</summary>

Releases are built and published automatically by [`.github/workflows/release.yml`](.github/workflows/release.yml) when a version tag is pushed:

```bash
git tag v1.1
git push origin v1.1
```

The workflow builds a signed release APK (version name taken from the tag), creates the GitHub release, and attaches **`ip-camera.apk`** plus its SHA-256 checksum. The README links always point to the newest release.

**One-time setup:** add these repository secrets under **Settings → Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | The release keystore (`.jks`), base64-encoded |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias |
| `RELEASE_KEY_PASSWORD` | Key password |

**Signed builds on your own computer:** create a git-ignored `keystore.properties` in the project root:

```properties
storeFile=C:/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Then run `./gradlew :app:assembleRelease -PversionName=1.1 -PversionCode=101`.

Never commit or lose the keystore. Android refuses to install an update signed with a different key.
</details>

## Getting started

Just want to use the app? See [Download](#download). To build it yourself:

### Build and install from Android Studio

1. Clone the repository:
   ```bash
   git clone https://github.com/black/ip-camera-android.git
   ```
2. Open the folder in Android Studio and let Gradle sync.
3. Connect your phone with USB debugging on and press **Run**.

### Build from the command line

```bash
# Windows
gradlew.bat :app:assembleDebug

# macOS / Linux
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> **JDK note:** if Gradle reports `could not open ...\jbr\lib\jvm.cfg`, the JDK bundled with Android Studio is broken. Point `JAVA_HOME` at another JDK 17+ (for example one Gradle downloaded into `~/.gradle/jdks`), or set **Settings → Build Tools → Gradle → Gradle JDK** in Android Studio.

> **Xiaomi / MIUI / HyperOS:** to install over USB, also turn on **Install via USB** in Developer options.

## Using the app

When the app starts it asks for camera access, then shows the camera full-screen with these controls:

```
┌──────────────────────────────────────┐
│ ● LIVE 👁 2 ⚠           (⟳)  (◉)     │  status        auto-switch  motion
│                                      │
│             [ Motion ]               │  appears while movement is detected
│   Back camera went dark – switched…  │  short notices (about 4 s)
│                                      │
│                                      │
│        [ Low | Medium | High ]       │  sensitivity (only while motion is on)
│   🔗 http://192.168.0.106:8080  ⧉ ↻  │  address, copy, refresh
│                                      │
│      (🖼 3)       ( ◉ )       (⇄)      │  photos    start/stop    switch camera
└──────────────────────────────────────┘
```

| Control | What it does |
|---|---|
| **Status label** (top left) | `LIVE` or `OFF`. While live it also shows the number of connected viewers. A ⚠ icon means the active camera has a problem. |
| **Auto-switch** ⟳ (top right) | Turns automatic camera switching on or off. It lights up when on, and is on by default. |
| **Motion** ◉ (top right) | Turns motion detection on or off. |
| **Sensitivity** | Low, Medium or High. Shown only while motion detection is on. |
| **Address bar** | The URL to open in a browser. ⧉ copies it and ↻ looks up the IP address again, for example after changing Wi‑Fi. |
| **Photos** 🖼 | Opens the motion photo gallery. The badge shows how many photos were saved this session. |
| **Start/stop** (big round button) | Starts or stops the web server. It's white with a camera icon when off, and red with a stop icon while live. |
| **Switch camera** ⇄ | Switches between the back and front cameras. The one you pick becomes the preferred camera. |

## Watching the stream

1. Tap the big **start** button. The status label changes to **LIVE**.
2. On a computer, tablet or another phone on the **same network**, open the address shown in the app, for example `http://192.168.0.106:8080`.

| URL | Returns |
|---|---|
| `/` | Viewer page with the live video, **Snapshot** and **Fullscreen** |
| `/stream` (also `/video`, `/mjpeg`) | Raw MJPEG stream (`multipart/x-mixed-replace`) |
| `/snapshot` (also `/shot.jpg`) | One JPEG frame |

Examples:

```html
<!-- Embed in any web page -->
<img src="http://192.168.0.106:8080/stream">
```

```bash
# Open in VLC
vlc http://192.168.0.106:8080/stream

# Save a still image
curl -o snap.jpg http://192.168.0.106:8080/snapshot
```

Several viewers can watch at once. The stream runs at up to about **20 fps**, at about **720p** with JPEG quality 75.

## Motion detection

Turn it on with the **motion** toggle at the top right.

- **How it detects motion:** five times a second the app shrinks the frame to an 80 × 60 brightness grid and compares it with the previous one. If enough cells have changed brightness on **two checks in a row**, it counts as motion. Requiring two in a row filters out sensor noise and flicker.
- **Sensitivity:** how much of the picture has to change.

  | Level | Share of the picture that must change |
  |---|---|
  | Low | 4% |
  | Medium (default) | 1.5% |
  | High | 0.5% |

- **What gets saved:** a JPEG at quality 90, at most one every **3 seconds** while motion continues.
- **Where it's saved:**
  - Android 10 and newer: `Pictures/IPCamera` in the shared gallery, so the photos also show up in Google Photos and the Gallery app.
  - Android 9 and older: the app's own folder, `Android/data/com.example.ipcamera/files/Pictures/IPCamera`. No storage permission is needed.
- **File names:** `motion_YYYYMMDD_HHMMSS_mmm.jpg`, for example `motion_20261129_160312_045.jpg`.
- **While motion is happening:** a red **Motion** badge appears on screen.
- **First second:** the detector waits for the camera to settle after starting or switching cameras, so the start-up doesn't count as motion.

## Motion photo gallery

Tap the **photos** button at the bottom left.

- **Grid:** photos are grouped by day ("Today", "Yesterday", then dates), newest first, with the time on each thumbnail.
- **Preview:** tap a photo to open it full-screen.
  - Swipe left or right to move between photos.
  - Pinch to zoom; double-tap to zoom in or out; drag to move around while zoomed.
  - The top bar shows the date and time, the position (for example "3 of 20") and the file size.
  - **Share** sends the photo to any app. **Delete** removes it after you confirm.
- **Back** closes the preview, then the gallery.
- **Live updates:** the gallery is drawn over the camera, so streaming and motion detection keep running. New photos appear while it's open.

## Automatic camera switching

With **auto-switch** on, the app watches the active camera four times a second and acts when something goes wrong:

| Problem | How it's detected | Time before switching |
|---|---|---|
| Dark (phone face-down, lights off, lens covered in the dark) | Average brightness below 22 (out of 255) | 2.5 s |
| Covered or blocked (finger, tape, object right in front of the lens) | Almost no detail in the picture (brightness spread below 6) | 2.5 s |
| Frozen (no frames arriving) | No frames for 3 s | Right away |
| Crashed (camera taken by another app, hardware fault) | CameraX reports a critical error | Right away |

What happens next:

- **Switching:** it moves to the other camera and shows a notice, for example *"Back camera went dark – switched to front camera"*.
- **Viewers keep watching:** browsers stay connected. They see the last picture for about a second, then frames from the new camera. Most phones can't run two cameras at once, so this short pause can't be avoided.
- **Going back:** while on the backup camera it retries your preferred camera after **30 s**. If that one is still bad, it waits longer each time (1, 2, 4… up to **5 min**). Once the preferred camera has looked fine for 5 s it stays there, and shows *"Back camera OK again – switched back"*.
- **Both cameras bad** (for example a dark room): it stays where it is instead of switching back and forth, and shows *"Both cameras look blocked or dark"*.
- **App in the background:** this isn't treated as a failure, because Android closes the camera when the app isn't visible.
- **Phones with one camera:** the app reports the problem and tries to reopen the same camera.

With **auto-switch** off, problems are still shown (the ⚠ icon and a notice), but the camera doesn't change.

## How it works

```
                    ┌──────────────────────┐
  CameraX Preview ─▶│  PreviewView (UI)    │
                    └──────────────────────┘
                    ┌──────────────────────────────────────────────────────┐
  CameraX           │ JpegFrameAnalyzer (one thread)                       │
  ImageAnalysis ───▶│  • brightness stats 4×/s ──▶ CameraController        │──▶ switch camera
  (RGBA, ~720p)     │  • motion check 5×/s ─────▶ MotionMonitor            │──▶ save JPEG to MediaStore
                    │  • rotate + JPEG encode (only when needed)           │
                    └───────────────┬──────────────────────────────────────┘
                                    │ latest JPEG
                                    ▼
                    ┌──────────────────────────────────────────────────────┐
                    │ MjpegServer (ServerSocket :8080, thread per client)  │──▶ browsers
                    └──────────────────────────────────────────────────────┘
```

- **One analysis stream for everything:** CameraX `ImageAnalysis` delivers RGBA frames at about 720p and keeps only the latest frame when processing falls behind. Health checks, motion detection and JPEG encoding all read these frames.
- **Encoding only when needed:** a frame becomes a JPEG only if a browser is connected or a motion photo has to be saved. With nobody watching and motion off, the CPU cost is close to zero.
- **No server library:** `MjpegServer` is a small HTTP server written on plain Java sockets. Each viewer waits for the next new frame and receives it as one part of a `multipart/x-mixed-replace` response. Switching cameras doesn't close any connections.
- **Camera controller:** `CameraController` owns camera binding. On a switch it unbinds and binds the other camera, and ignores statistics that arrive late from the old camera.

## Project structure

```
app/src/main/java/com/example/ipcamera/
├── MainActivity.kt              Entry point, camera permission, owns the server and motion monitor
├── camera/
│   ├── CameraController.kt      Binds CameraX, checks camera health, switches cameras with back-off
│   └── LumaGrid.kt              Fast brightness grid and stats from RGBA frames
├── motion/
│   ├── MotionDetector.kt        Frame-differencing motion detector
│   ├── MotionMonitor.kt         Motion settings and state, 3 s cooldown, saving to MediaStore or files
│   └── MotionGallery.kt         Lists, loads (with thumbnail cache) and deletes saved photos
├── stream/
│   ├── JpegFrameAnalyzer.kt     CameraX analyzer: health stats, motion, rotation, JPEG encoding
│   ├── MjpegServer.kt           HTTP/MJPEG server and the built-in viewer page
│   └── NetworkUtils.kt          Finds the phone's LAN IPv4 address (prefers Wi‑Fi and hotspot)
└── ui/
    ├── CameraScreen.kt          Main camera screen (Compose): preview, icon controls, notices
    ├── GalleryScreen.kt         Photo grid and swipe/zoom preview with share and delete
    └── theme/                   Material 3 theme
```

## Configuration and tuning

There's no settings screen yet. These values are constants in the code:

| What | Where | Default |
|---|---|---|
| HTTP port | `MjpegServer.DEFAULT_PORT` | `8080` |
| Stream frame rate cap | `JpegFrameAnalyzer(maxFps)` | `20` |
| Stream and photo JPEG quality | `JpegFrameAnalyzer(jpegQuality, saveQuality)` | `75` / `90` |
| Camera resolution target | `CameraController.bind()`, `Size(1280, 720)` | 720p |
| Motion sensitivity levels | `MotionDetector.Sensitivity` | 4% / 1.5% / 0.5% |
| Per-cell brightness change that counts | `MotionDetector.PIXEL_DIFF_THRESHOLD` | `28` |
| Time between motion photos | `MotionMonitor.cooldownMs` | `3000` ms |
| "Dark" threshold | `CameraController.DARK_MEAN` | `22` |
| "Covered" threshold | `CameraController.OBSTRUCTED_STD_DEV` | `6` |
| How long a problem must last before switching | `CameraController.BAD_FOR_MS` | `2500` ms |
| Retry back-off for the preferred camera | `INITIAL_RETRY_MS` / `MAX_RETRY_MS` | 30 s / 5 min |

**Tips:**
- **False "covered" switches** (for example pointing at a plain, evenly lit wall): lower `OBSTRUCTED_STD_DEV`.
- **Too many motion photos** (trees, curtains, TV screens): use **Low** sensitivity or raise `PIXEL_DIFF_THRESHOLD`.
- **Smoother stream** on a strong phone and network: raise `maxFps` or the resolution target.

## Permissions

| Permission | Why |
|---|---|
| `CAMERA` | Capture video |
| `INTERNET` | Run the HTTP server |
| `ACCESS_NETWORK_STATE` | Network information |

No storage permission is requested: on Android 10+ the app writes to the shared gallery through MediaStore, and on older versions it uses its own folder.

## Limitations

- **The app must stay open on screen.** Streaming, motion detection and camera switching stop when the app is in the background or the phone is locked. Android closes the camera for apps that aren't visible. Running in the background would need a foreground service.
- **No audio.** MJPEG is video only.
- **Local network only.** For remote viewing, use a VPN such as Tailscale or WireGuard, or a reverse proxy. Don't forward the port straight to the internet; see [Security](#security).
- **Bandwidth:** MJPEG uses far more data than H.264: each viewer gets a full JPEG per frame, roughly 5–15 Mbit/s at 720p and 20 fps depending on the scene. That's fine on home Wi‑Fi, but heavy on a weak connection.
- **Switching cameras causes a short pause** (about a second), because most phones can't run two cameras at once.
- **Gallery after reinstalling:** after an uninstall and reinstall, Android stops letting the app see photos it saved before. They stay in the system Gallery.
- **Sharing on Android 9 and older:** the share button is hidden.
- **Settings aren't saved:** sensitivity, auto-switch and the preferred camera reset when the app restarts.

## Troubleshooting

| Problem | Fix |
|---|---|
| The browser can't connect | Make sure both devices are on the same Wi‑Fi network, not a guest network with client isolation. Tap ↻ to refresh the address. Check that the status label says **LIVE**. |
| The address shows "Connect to Wi‑Fi or hotspot" | The phone has no LAN IP. Join Wi‑Fi or turn on the hotspot, then tap ↻. |
| The stream stops when the screen turns off | Keep the app open in the foreground; it keeps the screen on while streaming. Disable battery optimisation for the app if your phone still kills it. |
| It keeps switching cameras | The view may be too dark or too plain. Turn off **auto-switch**, or adjust `DARK_MEAN` and `OBSTRUCTED_STD_DEV`. |
| Too many or too few motion photos | Change the sensitivity. Remember that lights switching on or off and auto-exposure changes also count as motion. |
| Build fails with a `jvm.cfg` error | See the JDK note in [Getting started](#getting-started). |
| `adb shell input` or install fails on Xiaomi | Turn on **USB debugging (Security settings)** and **Install via USB** in Developer options. |

## Security

The server has **no password and no encryption**. Anyone on the same network who knows the address can watch the stream and take snapshots.

- Use it only on networks you trust.
- Never forward port 8080 on your router to the internet.
- For remote access, use a VPN (Tailscale, WireGuard) or a reverse proxy with HTTPS and authentication.

## License

[MIT](LICENSE) © 2026 A B H I N A V / K R
