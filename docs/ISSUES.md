# Issue closure audit — VidUltra #1–#5

Audited 2026-12-05 against the working tree (commit `2243967` plus the uncommitted zoom, gallery, manual-control and background-recording work). No app source was changed for this audit. `./gradlew assembleDebug` passes. The repository has no automated tests under `app/src` (no test source set), so every runtime claim below still needs a device check.

Upstream VidUltra was archived on 2026-10-28 and is read-only, so #1–#5 cannot be closed in place. Track closure in the ProCam repo (or a milestone) using this checklist.

## #1 — App keeps crashing upon opening

[Pixelgamer4k/VidUltra#1](https://github.com/Pixelgamer4k/VidUltra/issues/1) · OPPO Find X8 Pro, Android 16, `0.1.0-beta`

**Symptom:** the app force-closes while opening instead of reaching the viewfinder.

**Status: PARTIAL.**

- Startup is now defensive: the lens scan is guarded (`app/src/main/java/dev/procam/proto/MainActivity.java:72`), engine construction is guarded and reports a toast instead of dying (`MainActivity.java:465`), and camera setup retries before failing (`Engine.java:679`, `Engine.java:694`).
- Camera-provider restarts and disconnects are recovered instead of crashing (`Engine.java:723`, `Engine.java:734`); a camera id that vanished during a provider respawn is re-selected (`Engine.java:696`).
- Java crashes are captured for support (`DiagLog.java:63`) and included in the diagnostic report (`DiagLog.java:202`).
- No crash stack trace from the reporter exists in the repo, so the original cause is not proven fixed. The OPPO Find X8 Pro uses a MediaTek Dimensity 9400; `README.md:11` declares MediaTek unsupported. If the crash is the unsupported RAW path, this is a graceful-failure/policy question, not an app fix.

**Device test:** cold-start the current build 10 times on the OPPO Find X8 Pro (Android 16), grant camera/microphone/notifications on the first run, rotate once, and background/foreground once. Then open Settings → Support → Copy Diagnostic Log and check for `=== Last crash ===`. If it still crashes, capture `adb logcat -b crash` and `adb shell run-as dev.procam.proto cat files/diag/last_crash.txt`.

**Blocker:** reporter device unavailable; no crash trace; MediaTek is outside the stated support matrix.

## #2 — No telephoto option in app

[Pixelgamer4k/VidUltra#2](https://github.com/Pixelgamer4k/VidUltra/issues/2) · OnePlus 13R

**Symptom:** only the main and ultra-wide lenses appear; there is no telephoto entry or tele zoom.

**Status: PARTIAL.**

- Logical multi-cameras are expanded into one lens entry per physical camera (`DeviceSetup.java:124`, `DeviceSetup.java:139`), including telephoto when the HAL exposes the physical ID and it falls inside `CONTROL_ZOOM_RATIO_RANGE` (`DeviceSetup.java:151`).
- The lens picker applies the selected lens's zoom and restarts the pipeline (`MainActivity.java:578`); the zoom slider and pinch send `CONTROL_ZOOM_RATIO` live (`CameraUi.java:830`, `CameraUi.java:1067`, `Engine.java:897`).
- Zoom presets are built from the logical camera's physical lenses (`DeviceSetup.java:516`), so the UI can expose a tele stop even when the tele is not separately RAW-capable.
- Residual risk: cameras without RAW are skipped entirely (`DeviceSetup.java:97`), and a tele that is neither a listed RAW camera nor inside the logical zoom range still cannot appear. This is exactly the OnePlus 13R case that needs verification.

**Device test:** on the OnePlus 13R, open the lens picker and confirm a `Telephoto` row appears; on the viewfinder confirm the zoom slider shows the optical tele stop and that 2×/3× records a visibly tighter field of view. Check `adb logcat -s PROCAM` for `lens ... Telephoto` and `zoom ... presets`.

**Blocker:** OnePlus 13R not tested; tele availability depends on its HAL exposing RAW/physical IDs.

## #3 — Video Lag

[Pixelgamer4k/VidUltra#3](https://github.com/Pixelgamer4k/VidUltra/issues/3) · Samsung Galaxy S25 Ultra

**Symptom:** recording/preview lags after about 15 seconds, and the in-app video view only showed the last clip.

**Status: PARTIAL.**

- The "only last clip" part is addressed: the gallery button opens `GalleryActivity` (`MainActivity.java:620`) instead of resolving one newest video, and the gallery queries every external MediaStore volume and lists all finished ProCam clips (`GalleryActivity.java:1302`, `GalleryActivity.java:1333`).
- Recording-start work was moved off the record path by prewarming the encoder (`Engine.java:1287`, `Engine.java:2389`); stop now drains look-ahead frames instead of dropping the clip tail (`Engine.java:2505`, `Engine.java:2518`).
- Thermal pressure throttles preview only, never the recorded frame rate (`MainActivity.java:128`), and per-second `stats fps/encoded/dropped/queued` are logged (`Engine.java:2204`).
- Residual risk: the encoder surface is still swapped synchronously (`Engine.java:1736`); there is no explicit frame-pacing/backpressure pool. A 15-second thermal/encoder stall is therefore not proven fixed.

**Device test:** on the S25 Ultra, record three 60-second 4K30 HEVC clips. Confirm all three appear in the in-app gallery and play. During recording run `adb logcat -s PROCAM | grep stats`; expect `encoded` near 30 and `dropped=0`. Repeat with the phone warm and check for lag; attach the diagnostic log and a sample clip if it stalls.

**Blocker:** no S25 Ultra soak run or thermal trace; no before/after frame-pacing measurement.

## #4 — No Manual Controls

[Pixelgamer4k/VidUltra#4](https://github.com/Pixelgamer4k/VidUltra/issues/4)

**Symptom:** shutter speed, ISO, white balance and focus cannot be set manually.

**Status: FIXED.**

- Settings → MANUAL exposes Auto/Manual exposure, ISO, shutter, white balance and focus (`SettingsSheet.java:209`); the option sets are in `Settings.java:26`.
- Values are copied into the engine (`MainActivity.java:330`) and re-applied live on change (`MainActivity.java:425`).
- The capture request sets manual focus and AWB (`Engine.java:920`), and manual ISO/shutter with `AE_MODE_OFF` (`Engine.java:963`); RAW metering is disabled in manual exposure (`Engine.java:1365`).
- Manual shutter is capped to the frame time (`Settings.java:137`), so a slower shutter cannot exceed the selected fps.

**Device test:** S25 Ultra, 4K30: set Manual, ISO 400, 1/48, Tungsten, focus 2 m; confirm the readout changes, panning does not move exposure, and the recorded clip stays at that exposure.

**Blocker:** none in code; one device confirmation remains before closing the issue.

## #5 — Noisy video and no zoom option

[Pixelgamer4k/VidUltra#5](https://github.com/Pixelgamer4k/VidUltra/issues/5) · Samsung Galaxy S25 Ultra, dark 4K with NR on

**Symptom:** dark 4K footage remains very noisy with noise reduction enabled; there is no digital or optical zoom control.

**Status: PARTIAL.**

- Zoom is implemented: lens stops plus pinch and drag (`CameraUi.java:830`, `CameraUi.java:1067`), applied through `CONTROL_ZOOM_RATIO` (`Engine.java:897`), and lens selection sets the optical ratio (`MainActivity.java:578`).
- Denoise now has Light/Balanced/Strong (`SettingsSheet.java:205`); Strong raises temporal history to 12 frames and noise gain to 1.5 (`MainActivity.java:299`). The NR shader path does temporal averaging plus adaptive colour filtering (`NoiseReducer.java:6`).
- The zoom half is fixed in code. The dark-noise half has no measured before/after evidence, and "still very bad" is a quality judgement that code inspection cannot settle.

**Device test:** S25 Ultra, 4K30, dark indoor scene: record 30 s with NR off, Balanced and Strong using the same exposure; compare shadow and colour noise. Then record at 1× and 3× and confirm the field of view and focal length change.

**Blocker:** no dark-scene sample clip or NR comparison; if Strong is still unacceptable, this needs NR v2 work rather than an issue close.

## Release checklist

- [ ] #1: reproduce on OPPO Find X8 Pro; capture the crash trace; either fix the startup path or document MediaTek as unsupported with a clear in-app message.
- [ ] #2: verify telephoto on OnePlus 13R; if its HAL cannot expose the tele, document the limitation or add a zoom-range fallback.
- [ ] #3: complete the S25 Ultra 4K30 60-second soak; verify all clips in the in-app gallery and `dropped=0`.
- [ ] #4: device-confirm manual ISO/shutter/WB/focus and close.
- [ ] #5: attach a dark 4K NR comparison and a 3× zoom clip; close only if noise and zoom are accepted.
- [ ] Build a signed beta from this tree, publish the APK, and add the device results to `docs/RELEASES.md`.
- [ ] Close #1–#5 only after each has a linked test result; no issue closed on code inspection alone.

## Summary

| # | Status | Main evidence | Blocker |
|---|---|---|---|
| 1 | PARTIAL | startup guards/retries, crash log | no reporter trace; MediaTek unsupported |
| 2 | PARTIAL | virtual lenses, zoom presets/slider | OnePlus 13R HAL / RAW availability |
| 3 | PARTIAL | all-clip gallery, prewarmed encoder, stop drain | no 15 s lag/soak measurement |
| 4 | FIXED | manual ISO/shutter/WB/focus wired | device confirmation |
| 5 | PARTIAL | zoom control, Strong denoise | dark-noise quality unproven |
