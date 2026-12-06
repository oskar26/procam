<p align="center"><img src="docs/icon.svg" width="128" alt="ProCam icon"></p>

<h1 align="center">ProCam</h1>

<p align="center"><b>RAW video camera for Android.</b><br>
Every frame is developed from the sensor's RAW data on the GPU and recorded as 10-bit HEVC —
with gyro stabilization, film-like noise reduction, an iPhone-style auto look and 14 pro log profiles.</p>

<p align="center"><img src="docs/screenshots/viewfinder.jpg" alt="Viewfinder"></p>

<p align="center"><b><a href="https://oskar26.github.io/procam/">Website: oskar26.github.io/procam</a></b> —
shot-by-shot walkthrough, the full feature list and requirements.<br>
<sub>The page lives in <a href="docs/">docs/</a>; how to publish it is in <a href="docs/SITE.md">docs/SITE.md</a>.</sub></p>

> **Beta. Snapdragon 8 Gen 2 or equivalent required.** The current build is `0.3.0-beta "Latitude"`.
> ProCam works only on phones with a Snapdragon chip — MediaTek and Exynos phones are not supported because
> of hardware limitations. See [Requirements](#requirements). Expect rough edges and please report them
> (see [Reporting a problem](#reporting-a-problem)).

## Why

Phone cameras run every video through heavy sharpening, smoothing and HDR processing that you can't turn off.
ProCam skips the phone's video pipeline: it reads the RAW sensor frames itself and develops them like a
cinema camera would, so the picture is soft, natural and "creamy" like film or a mirrorless camera —
or a flat log image ready for grading.

## Features

**Picture**
- RAW10 / RAW12 / RAW16 sensor frames developed on the GPU (OpenGL ES 3.2), recorded as HEVC Main10 (10-bit) or H.264 8-bit.
- **Rec.709 auto look** inspired by the iPhone: smooth auto exposure, highlight-protecting dynamic tone mapping, natural colour — without the over-sharpening.
- No artificial sharpening and no artificial smoothing. Highlight recovery keeps bright skies and lamps from clipping harshly.
- Colour from the sensor's calibration (DNG colour matrices), with fallbacks for lenses that ship weak or placeholder calibration.
- **14 log profiles** with their real gamuts: ARRI LogC3 / LogC4, Sony S-Log3, Panasonic V-Log, Fujifilm F-Log / F-Log2, Canon Log 3, Apple Log, RED Log3G10, DaVinci Intermediate, ACEScct, Nikon N-Log, DJI D-Log, HLG — plus a free gamut choice. "Show log as Rec.709" keeps the viewfinder normal while the file stays log.
- **Noise reduction and grain**: temporal + colour, motion-aware (no ghosting), with Light / Balanced / Strong denoise levels and Natural / Fine / Clean grain. Dynamic tone mapping can be switched off if you want the flatter response.

**Motion**
- **Gyro stabilization** with look-ahead, rolling-shutter correction and OIS compensation. The viewfinder stays unstabilized and responsive; the recorded file is stabilized.
- **180° shutter** for cinematic motion blur when the phone is steady, with anti-flicker for 50 / 60 Hz lights.

**Camera**
- Every RAW-capable camera the phone exposes to apps — ultra-wide, wide, telephoto, front — with its focal length in mm. On multi-camera phones, lens presets switch between the optical stops; the zoom slider snaps to them and continues into digital zoom.
- **Manual controls**: shutter speed, ISO, white balance preset and focus distance preset, next to the iPhone-style auto exposure and 180° shutter.
- **Monitoring overlays**: focus peaking with Classic, Neon and Ember styles and three sensitivity levels, zebra for overexposure, and a solid red clipping warning. All overlays are preview-only and never reach the recording.
- **Audio**: built-in / wired / USB / Bluetooth input, input gain, stereo or mono AAC, and a dual L/R meter while recording.
- iPhone-style tap to focus and expose, which resets when you move to a new scene; AE/AF lock.
- 4K / 2.7K / 1080p / 720p, 16:9 / 17:9 / 2:1 / 2.39:1 / 4:3 / 1:1, 24 / 25 / 30 fps, three bitrates. Lower resolutions are downsampled from the full sensor, so older phones can still shoot clean video.

**Gallery**
- **In-app gallery** for ProCam recordings, including clips from older VidUltra builds. Playback, share, delete and "open with" without leaving the app for a second gallery.
- **Day sections** (Today, Yesterday, then dates), **grid or list** view, and sorting by **newest, oldest or largest file**.
- **Month rail** for jumping through long libraries, with a haptic tick as you move through it.
- **Info panel** with captured date, duration, file size, format, log profile, device and folder, plus stream details — resolution, codec, frame rate, bitrate, container, colour and rotation — when the file exposes them.
- **Apple Log LUT preview**: Apple Log clips can be viewed through a Rec.709 LUT in the player. The recording itself is untouched; the LUT is preview only.

**Power and reliability**
- **Record with the screen off**: a foreground service and wake lock keep a take running when the display sleeps or you leave the app, with a notification to return to the camera or stop.
- **Battery saver**: fewer preview frames and no RAW preview stream behind the viewfinder, for long takes. Recording start is a little slower in this mode.
- Thermal-aware preview throttling: when the phone gets hot, the preview slows down instead of the recording being silently re-timed.
- **Faster record start**: the encoder is prepared while you are framing. In normal mode the RAW pipeline is also built during preview, so the first recording frame does not pay that setup cost.
- **Cleaner clip start and stop**: with the default viewfinder, recording continues from the exposure it is already using, and frames still in flight are drained before the file is finalized.
- **Reconnect resilience**: if the camera is disconnected or a transient HAL error closes the session, the app reopens it instead of leaving a dead viewfinder. This keeps the camera usable; it is not a guarantee that an in-progress clip survives a camera service restart.

**Interface**
- Clean viewfinder — only the picture, histogram, focus box, grid and level. Every readout lives in a bar below the picture: resolution, frame rate, shutter, ISO, timer and audio meter, white balance, exposure, minutes of storage left, battery.
- The focal chip shows the active lens in millimetres; tap it to reveal the zoom rail and the optical lens picker. The rail stays out of the way until you need it.
- Format changes restart only the camera, without leaving the app.

<table>
<tr><td><img src="docs/screenshots/lenses.jpg" alt="Lens picker"></td><td><img src="docs/screenshots/focus.jpg" alt="Tap to focus"></td></tr>
<tr><td align="center">Lens picker</td><td align="center">Tap to focus and expose</td></tr>
<tr><td><img src="docs/screenshots/recording.jpg" alt="Recording"></td><td><img src="docs/screenshots/settings.jpg" alt="Settings"></td></tr>
<tr><td align="center">Recording</td><td align="center">Settings</td></tr>
<tr><td><img src="docs/screenshots/log.jpg" alt="Log recording"></td><td><img src="docs/screenshots/log-profiles.jpg" alt="Log profiles"></td></tr>
<tr><td align="center">Log recording</td><td align="center">14 log profiles</td></tr>
<tr><td><img src="docs/screenshots/motion.jpg" alt="Motion settings"></td><td><img src="docs/screenshots/format.jpg" alt="Format settings"></td></tr>
<tr><td align="center">Stabilization, shutter, anti-flicker</td><td align="center">Resolution, aspect ratio, frame rate</td></tr>
</table>

## Requirements

- **Snapdragon 8 Gen 2 or equivalent (or newer).** Every frame is developed from RAW on the GPU, which needs
  flagship-class graphics; on older or mid-range chips recording drops well below the chosen frame rate.
- **Snapdragon only.** Phones with MediaTek or Exynos chips are not supported — they have hardware limitations
  and ProCam will not work on them.
- Android 13 or newer.
- A camera that offers RAW capture to apps (Camera2 `RAW` capability). Lens availability and per-lens RAW support vary by phone; ProCam lists the cameras and formats the phone actually exposes, and some ultra-wide or telephoto lenses may not be usable for RAW recording.
- A 10-bit HEVC encoder is used when the phone has one, otherwise H.264 8-bit.

The app checks all of this at start and only offers the resolutions, frame rates and codecs your phone can actually record.

## Install

Download the APK from [Releases](../../releases) and open it on your phone (allow installing from your browser or file manager when asked).

Recordings are saved to `DCIM/ProCam`. Clips from older VidUltra builds stay in `DCIM/VidUltra` and still appear in the in-app gallery.

## Reporting a problem

Open **Settings → Support → Copy Diagnostic Log** (or **Share**), and paste it into an [issue](../../issues).

<p align="center"><img src="docs/screenshots/support.jpg" width="720" alt="Support section"></p>

The log lists the phone model, Android version, the camera and encoder setup the app chose, your settings,
heat and battery state, and the app's own messages and crash reports. It **never** contains your videos,
photos, location, accounts, file names or contacts, and email addresses, phone numbers, network addresses
and serial numbers are removed before it leaves the app. You can read the whole thing before you send it.

## Build

```bash
./gradlew assembleRelease
```

Needs JDK 17+ and the Android SDK (API 35). Without signing settings, release builds are signed with the debug key.

The APK workflow is included in [`docs/ci/apk.yml`](docs/ci/apk.yml); [`docs/ci/README.md`](docs/ci/README.md)
explains how to enable it. Once active, every push and every pull request builds a fresh APK in
GitHub Actions — download it from the **Artifacts** section of the workflow run. Pushing a tag
(`v0.2.0-beta`, …) also publishes a GitHub Release with the APK and its SHA-256 checksum.

To sign with your own key instead of the debug key, add four repository secrets and the workflow
uses them automatically:

| Secret | Content |
|---|---|
| `PROCAM_KEYSTORE_BASE64` | your `.jks`, base64-encoded (`base64 -w0 procam.jks`) |
| `PROCAM_KEYSTORE_PASSWORD` | keystore password |
| `PROCAM_KEY_ALIAS` | key alias |
| `PROCAM_KEY_PASSWORD` | key password |

## Roadmap

How far ProCam can go, the planned phases and the limits: [docs/FUTURE.md](docs/FUTURE.md).

## Release names

Versioning scheme, codenames and release notes: [docs/RELEASES.md](docs/RELEASES.md).

## License

[GPL-3.0](LICENSE) © Pixelgamer4k
