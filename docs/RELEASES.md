# Release names and versioning

ProCam follows Semantic Versioning. The codename is not a second version number and not marketing decoration. It is a memory aid for the character of a release: the number says what stays compatible, the name says what the release was about.

This document is the reference for release titles, Git tags, APK assets and release communication. The release manager sets `versionName` and `versionCode` in `app/build.gradle`; this document does not change code.

## 1. Version numbers

The number is `MAJOR.MINOR.PATCH`. A leading `v` belongs in the Git tag, not in `versionName`.

| Part | When it changes | Examples | Not enough on its own |
|---|---|---|---|
| **MAJOR** | Settings, file format or sidecar schema break; a new minimum Android version or SoC class; a new render/encoder architecture with different output; dropping a supported device class | `1.0.0`, `2.0.0` | A new lens, log profile or single feature |
| **MINOR** | Backwards-compatible features, profiles, controls, formats, performance work that changes behaviour | `1.1.0`, `1.2.0` | Pure bug fixes |
| **PATCH** | Fixes, security and stability work; no new options, no new schema | `1.0.1`, `1.1.3` | Anything that introduces a setting |

Binding rules:

- A MAJOR release without a migration path is not a release. The migration from the last published version is tested before shipping.
- A MINOR may extend settings but must not break them. Migration is automatic and does not ask the user.
- A PATCH must not introduce a new option. If a fix needs an option, it is a MINOR.

### Pre-release suffixes

| Suffix | Meaning | Feature state | Settings migration | Public |
|---|---|---|---|---|
| `-nightly.N` | Automatic CI build | any | not guaranteed | No, workflow artifact only |
| `-alpha.N` | Incomplete, internal | incomplete | not guaranteed | Test group |
| `-beta.N` | Feature-complete for the target | frozen | yes | GitHub pre-release |
| `-rc.N` | Fixes only | frozen | yes | GitHub pre-release |
| no suffix | Release | frozen | yes | GitHub release |

SemVer ordering applies:

```text
1.0.0-alpha.1 < 1.0.0-alpha.2 < 1.0.0-beta.1 < 1.0.0-rc.1 < 1.0.0
```

`beta` means feature-complete, not bug-free. `rc` means no new features. A feature merged during an RC makes it a new beta, not an RC.

### versionCode

Android needs a monotonically increasing integer. The formula reserves room for pre-releases and stays below the Android limit of 2,147,483,647 until MAJOR 99. Google Play currently accepts at most 2,100,000,000; the maximum of this formula is lower.

```text
versionCode = MAJOR * 20_000_000 + MINOR * 200_000 + PATCH * 2_000 + STAGE
```

| Stage | Range | Assignment |
|---|---|---|
| Nightly | 1–499 | `1 + CI build number` |
| Alpha | 500–799 | `500 + N` |
| Beta | 800–1,199 | `800 + N` |
| RC | 1,200–1,599 | `1,200 + N` |
| Stable | 1,600 | always `1,600` |
| Reserved | 1,601–1,999 | future channels |

`N` starts at 1. A suffix without a number, such as `-beta`, is treated as `.0`. The formula follows SemVer order, not the publication date: a patch on an older minor line is not an upgrade for users on a newer line.

| Release | Calculation | versionCode |
|---|---|---:|
| `0.1.0-beta` | `0 + 200,000 + 0 + 800` | 200,800 (historical build: 1) |
| `0.2.0-beta` | `0 + 400,000 + 0 + 800` | **400,800** |
| `0.2.0-beta.1` | `0 + 400,000 + 0 + 801` | 400,801 |
| `0.3.0-beta` | `0 + 600,000 + 0 + 800` | **600,800** |
| `0.2.0` | `0 + 400,000 + 0 + 1,600` | 401,600 |
| `1.0.0-rc.2` | `20,000,000 + 0 + 0 + 1,202` | 20,001,202 |
| `1.0.0` | `20,000,000 + 0 + 0 + 1,600` | 20,001,600 |
| `1.1.0-beta.3` | `20,000,000 + 200,000 + 0 + 803` | 20,200,803 |
| `1.1.1` | `20,000,000 + 200,000 + 2,000 + 1,600` | 20,203,600 |

Limits: `MAJOR`, `MINOR` and `PATCH` are each 0–99; `N` must stay inside its stage range. The highest possible code is 1,999,999,999.

`0.1.0-beta` shipped with `versionCode 1` before the formula existed. It is recorded retrospectively as 200,800; the historical code 1 stays as it was. The current target, `0.3.0-beta`, is **600,800**.

## 2. Codenames

ProCam develops RAW frames the way a camera works with film stock. The naming follows the film-format ladder: the larger the format, the larger the claim on the output. The metaphor is deliberately simple and says nothing about sensor size or resolution.

| Era | Versions | Metaphor | Meaning |
|---|---|---|---|
| **8mm** | 0.x | Amateur format, small, experimental | Beta and prototype. The pipeline is proven, not perfected. |
| **16mm** | 1.x | Independent format | First stable series. Manual control, reliable device base. |
| **35mm** | 2.x | Professional standard | Formats, LUTs, monitoring and ecosystem. |
| **65mm** | 3.x | Large format | Maximum quality: 8K/120, multicam, cloud and research where hardware allows. |
| **70mm** | 4.x | Distribution | Reserved. Only when ProCam grows into broad production pipelines. |

Rules:

1. One name per MINOR line. Patches inherit it.
2. `.0` carries the format name; `.y` carries a stock or lab term.
3. Pre-releases carry the target release's name.
4. Names are never reused, even after a cancelled release. A cancelled name is documented as withdrawn.
5. No trademarks, real film-stock names, or names that suggest a partnership.
6. One or two words, ASCII, pronounceable in German and English.
7. The name is fixed at scope freeze, not at branch cut.
8. The name must fit the theme. No arbitrary names because they sound good.
9. The name is not a feature promise. It describes character, not scope.

The first public build, `0.1.0-beta`, is named **Latent** retrospectively; it was published as `VidUltra 0.1.0-beta` before the rename.

| Release | Name | Era | Origin and meaning |
|---|---|---|---|
| `0.1.0-beta` | **Latent** | 8mm | The latent image: present, but not yet developed. |
| `0.2.0-beta` | **Push** | 8mm | Push processing: getting more from the material without bending it. |
| `0.3.0-beta` | **Latitude** | 8mm | Exposure latitude: reserves, tolerance, robust behaviour. |
| `1.0.0` | **16mm** | 16mm | The first serious standard. |
| `1.1.0` | **Tungsten** | 16mm | Artificial light: white balance, colour, mixed lighting. |
| `1.2.0` | **Fine Grain** | 16mm | Fine grain: noise, texture, image calm. |
| `2.0.0` | **35mm** | 35mm | Professional format: LUTs, codecs, monitoring, ecosystem. |
| `3.0.0` | **65mm** | 65mm | Large format: 8K/120, multicam, cloud, research. |

Reserved for later minor releases: `Daylight`, `Reversal`, `Negative`, `Halide`, `Emulsion`, `Silver`, `Contrast`, `Pull`, `Cross-Process`, `Bleach Bypass`, `Anamorphic`. These are generic terms, not brands.

## 3. Tags and artifacts

- **Git tag:** `v` plus SemVer, without the name. For this release: `v0.2.0-beta`.
- **Release title:** `ProCam 0.2.0-beta "Push"`. This is the only official place for the codename.
- **APK asset:** the signed APK and `SHA256SUMS.txt`. Name the release asset with version and codename, for example `ProCam-0.2.0-beta-Push.apk`; spaces in a codename become hyphens, as in `ProCam-1.2.0-Fine-Grain.apk`. CI build artifacts may carry the short commit hash instead (`ProCam-<version>-<sha>.apk`).
- **`versionName`:** SemVer only. The codename does not belong in `app/build.gradle`.
- **GitHub:** alpha, beta and RC builds get the pre-release flag. Stable releases get the APK and `SHA256SUMS.txt` as assets.
- **Build metadata:** the commit hash belongs in the build artifact name and release notes, not in `versionName`.
- **Nightly APK:** `ProCam-nightly-YYYY-MM-DD-<sha>.apk`. No codename, no release notes.

## 4. Release checklist

1. Scope freeze and codename confirmed.
2. `versionName` and `versionCode` set according to this document. For `0.2.0-beta`: `0.2.0-beta` / `400800`.
3. Settings migration from the last published version tested.
4. All Tier-A devices tested, including a 30-minute 4K30 soak.
5. Thermal, battery and frame-drop budgets met.
6. Changelog complete; known issues and upgrade notes named.
7. Signed build, APK and SHA-256 checksum produced.
8. Clean install and upgrade from the previous public build checked on a real device.
9. Tag `vX.Y.Z` (or the pre-release tag) set; GitHub release published with the pre-release flag where needed.
10. Seven days of issue watching after the release; a hotfix is a patch release.

A release that misses a data-safety check does not ship. A missing feature is not a reason to withdraw a release; a risk to users' files is.

## 5. Support window

- The current MINOR line receives patches. The previous MAJOR line receives security-relevant fixes while capacity allows. There is no LTS guarantee.
- Beta and RC builds do not receive patches. They are replaced by the next beta or the stable release.
- A release is not withdrawn because a feature is missing. It is withdrawn when it risks users' data.
- A withdrawn release stays visible as a tag and GitHub release, with a warning and a pointer to the fix. Nothing that users have installed is deleted.
- Security fixes ship as a patch first, then as an advisory.

## 6. Release notes: 0.2.0-beta "Push"

| | |
|---|---|
| Version | `0.2.0-beta` |
| Codename | **Push** |
| versionCode | `400800` |
| Era | 8mm |
| Status | Public beta, GitHub pre-release |
| Previous public build | `0.1.0-beta "Latent"` (published as VidUltra) |
| Focus | Performance, stability, battery life, background recording, gallery and camera controls |

"Push" is push processing: getting more out of the material without pretending it is something else. This release is about making the existing RAW pipeline comfortable to use for longer takes, not about adding a new image thesis.

### Highlights

**Recording start and stop**

- The encoder is configured and started while the user is framing. Pressing record normally does not wait for a fresh MediaCodec start-up.
- In normal mode, the RAW pipeline is built while the viewfinder is still running, so the first recording frame no longer stalls while shaders and textures are created. Battery saver deliberately skips the RAW preview stream and accepts the slower start.
- With the default ISP viewfinder, recording starts from the exposure and ISO the viewfinder is already using. The old code reset the AE controller at record start and made the first second of clips dark; that reset is gone.
- Frames still travelling through the camera pipeline at stop are drained before the file is finalized, so the tail of the take is not cut off. Frames held for stabilization look-ahead are flushed as well.
- Audio and video share one time base. Audio starts first so the muxer has its second track early and the first video samples are not held back.

**Background and long recordings**

- A foreground service with a wake lock keeps a take running when the display sleeps or the app is backgrounded. The notification returns to the camera or stops the take.
- When the take ends while the app is away, the app waits before releasing the camera so the muxer can finalize and publish the clip.
- Battery saver removes the RAW preview stream behind the viewfinder and draws fewer preview frames while recording. It accepts a slower recording start in exchange for lower power draw.
- Thermal status is watched while recording. The preview is throttled first; the recording frame rate is not silently changed.

**Gallery**

- Day sections with Today, Yesterday and full dates.
- Grid and list views.
- Sorting by newest, oldest or largest file. Size sorting ignores dates and hides day headers and the month rail.
- A month rail for long libraries, with a haptic tick on selection.
- An info panel with captured date, duration, file size, format, log profile, device and folder, plus stream details such as resolution, codec, frame rate, bitrate, container, colour and rotation when available.
- Apple Log clips can be previewed through a Rec.709 LUT in the player. The file is not modified and the LUT is not burned in.
- Recordings are read from every external MediaStore volume and deduplicated. Clips from older VidUltra builds are included.

**Camera controls**

- Lens presets expose the optical stops of a logical multi-camera. The zoom slider snaps to those stops and continues into digital zoom.
- Manual exposure with ISO steps from 100 to 3200 and shutter speeds from 1/24 to 1/500, subject to what the camera HAL accepts, alongside the automatic 180° shutter.
- White balance presets (Auto, Daylight, Cloudy, Shade, Tungsten, Fluorescent) and focus distance presets (Auto, infinity, 2 m, 1 m, 0.5 m).
- Noise reduction levels Light, Balanced and Strong; grain Natural, Fine and Clean; dynamic tone mapping can be switched off.

**Resilience**

- A disconnected camera or a transient HAL error now triggers a reopen instead of leaving a dead session. Camera-in-use errors retry as well.
- Lens enumeration failures no longer take down app start; the app continues with an empty lens list and reports the error in the log.
- The file is registered with MediaStore as pending and published only after the muxer finishes, so other apps do not see a half-written clip.

### Fixes

- Fixed the black/dark first frame at clip start, where the first second was underexposed because the AE controller was reset on record.
- Fixed the first-frame stall and delayed first encode caused by building the RAW pipeline on the first recording frame.
- Moved encoder start-up off the record tap by prewarming the encoder during framing.
- Fixed the lost tail at stop by draining in-flight RAW frames and the stabilization look-ahead queue.
- Fixed the first audio/video samples being held back by starting audio first on a shared time base.
- Fixed camera sessions staying dead after a disconnect or transient HAL error; the session now reopens.
- Fixed a crash when lens enumeration threw during activity start.
- Background recordings now stop the foreground service and finalize the clip cleanly when the take ends.
- The gallery queries all external MediaStore volumes and deduplicates recordings by URI.

### Known limitations

- **Beta.** Expect rough edges. The supported device class is Snapdragon 8 Gen 2 or equivalent and newer, Android 13+, with a RAW-capable camera. MediaTek and Exynos phones are not supported.
- **Lens and RAW coverage vary.** The lens list only includes camera IDs that offer RAW. A physical ultra-wide or telephoto that is not exposed through a RAW-capable logical camera will not appear, so lens availability depends on the phone's Camera2 layout.
- **No reserved storage.** Before a take, the app warns when less than a minute of recording space remains, but it does not reserve 2 GB plus 60 seconds. A full disk can still interrupt a recording.
- **No crash-safe MP4 repair.** The `moov` atom is written when recording stops. A process kill or power loss during a take can leave a file that players cannot open. Clean stops are handled; sudden death is not repaired.
- **Reconnect is not recording recovery.** Reopening the camera restores the viewfinder and lets you keep shooting. An in-progress clip may not survive a camera service restart, thermal shutdown or OEM policy kill.
- **Gallery scope.** The gallery lists ProCam and VidUltra recordings, not every video on the phone. It needs video read permission. The first scan of a very large library can take a moment.
- **Apple Log LUT preview only.** There is no general LUT import, no LUT library and no burn-in. Other log profiles are previewed as log or through the existing "show log as Rec.709" viewfinder option, not through their own conversion LUT.
- **Manual controls are stepped.** ISO, shutter, white balance and focus are presets, not continuous sliders. There is no Kelvin/tint control, no focus peaking, no focus pull and no waveform.
- **Audio has one encoded track.** 48 kHz stereo AAC-LC at 256 kbps, with a level meter and a source picker for Auto, built-in, wired, USB and Bluetooth. Bluetooth uses SCO and is voice-grade; there is no gain control or live monitoring.
- **No ProRes, AV1, RAW photo, timelapse or guaranteed 4K60.** The app records HEVC Main10 or H.264 8-bit at up to 4K30, depending on the phone. There is no metadata sidecar yet. The gallery info panel shows container and stream metadata plus device and folder; it does not show lens, ISO, shutter, white balance or gyro because those are not written to a sidecar.
- **Background recording depends on Android.** Foreground-service rules, notification settings and OEM battery policy can still end a long background take. Keep notifications enabled for ProCam; some vendor builds are more aggressive than stock Android.

### Upgrade notes

- The published build must report `versionName 0.3.0-beta` and `versionCode 600800`. For a ProCam install with the same application ID and signing key, this is higher than `0.2.0-beta` (`versionCode 400800`), so Android treats it as an upgrade.
- Upgrading over an existing ProCam install requires the same signing key. A debug-signed CI build and a release-signed build cannot update over each other; uninstall the old build first. Recordings in `DCIM/ProCam` are not removed by an uninstall.
- The `0.1.0-beta` public beta was published as VidUltra. ProCam uses a different application ID and installs alongside it. Settings are not imported. Recordings in `DCIM/VidUltra` stay where they are and appear in the new gallery.
- Coming from a ProCam build made after the rename with the same key: existing settings are kept. New options default to screen-off recording on, battery saver off, noise reduction on with Balanced denoise, and gallery sorting by newest.
- The first gallery open asks for video read access. Denying it leaves the gallery empty; the permission can be granted later in Android settings.
- For an existing ProCam install, no settings or file-format migration is required for `0.3.0-beta`. Recordings remain standard MP4 files with HEVC Main10 or H.264 video and AAC audio.

## 0.3.0-beta — Latitude

**Release focus:** portrait-friendly framing, a quieter camera UI and more audio inputs.

### Highlights

- **Portrait and minimal chrome.** The camera now works in portrait and landscape. Controls auto-hide after a few seconds; a persistent top-corner pill keeps the clock and battery visible. Minimal mode leaves only the record button and live indicator.
- **Clearer settings.** The sheet is a scrollable bottom panel with Camera / Tools / Audio tabs, grouped rows and switches on the right. The old dark visual language is retained.
- **Audio source picker.** Choose Auto, Built-in, Wired, USB or Bluetooth. The recording path prefers the selected device and routes Bluetooth SCO on supported phones.
- **Optical lens switching.** 1x selects the wide lens (23 mm equivalent) and 2.6x selects the telephoto lens (59 mm) immediately, using the hidden logical camera when the OEM exposes it.
- **Gallery polish.** The gallery adapts to landscape with three columns and keeps the day sections, single sort menu, month rail and compact list rows.
- **Stability.** Fixed a gyroscope sensor-listener leak that could exhaust Android's 128-listener limit after repeated camera retries. Camera open now re-selects a lens if the vendor camera service drops it.

### Known limitations

- **Bluetooth audio is voice-grade.** HFP/SCO microphones are typically mono and narrowband, and the link can take a few hundred milliseconds to engage. A2DP-only headsets have no microphone.
- **Accessory routing is not hardware-tested here.** Wired, USB and Bluetooth sources depend on the phone's audio policy and the accessory. USB microphones may need a powered OTG connection; the encoder remains fixed at 48 kHz stereo.
- **Runtime Bluetooth permission.** Android 12+ asks for `BLUETOOTH_CONNECT`; denying it leaves Bluetooth diagnostics and some routes unavailable.
- **Still stepped manual controls.** ISO, shutter, white balance and focus remain presets. Continuous ISO/shutter, Kelvin/tint, focus peaking, zebras and waveform are planned, not shipped (see `docs/FINAL_CAMERA_PARITY.md`).
- **Gallery list.** Compact rows are implemented; the list toggle still needs a final on-device pass after the landscape gallery change.

### Upgrade notes

- Requires the same signing key as the installed ProCam build. Settings and recordings are preserved.
- Audio source defaults to Auto. Existing recordings are unchanged.

*Product names and trademarks belong to their respective owners.*
