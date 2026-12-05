# Final Cut Camera parity plan

> **Status:** proposal for `0.3.0-beta "Latitude"` and `0.4.0`. Documentation only; no source changes.
> **ProCam baseline:** `0.2.0-beta "Push"`, source tree at `e3149b8`, 5 December 2026.
> **Baseline note:** statuses describe the committed 0.2.0-beta tree. Uncommitted working-tree WIP is listed in the addendum below; it is not counted as shipped until it is wired, tested and committed.
> **Reference:** Apple Final Cut Camera 2.4 User Guide (fetched 5 December 2026). Links in the appendix.
> **Honesty note:** no benchmark or device-support claim is made. Numeric pass conditions below are proposed engineering targets, not measurements; a target is only “met” with a named device result attached.

## 1. What parity means here

Parity means **capability parity for a standalone Android camera**: the same job can be done, with Android-native controls, without Apple-only dependencies and without cloning Apple's UI, assets, LUTs or workflow. Final Cut Camera is a reference for what a professional phone camera exposes, not a specification to copy line by line.

Three statuses are used:

| Status | Meaning |
|---|---|
| **Have** | Ships in ProCam 0.2 and is usable. It may still be less polished than Final Cut Camera. |
| **Partial** | A limited version exists: presets instead of continuous controls, one scope instead of several, one audio source instead of a picker. |
| **Missing** | Not present in the 0.2 tree. |

Priorities:

| Priority | Release | Rule |
|---|---|---|
| **P0** | `0.3.0-beta "Latitude"` | Required for the release. If a P0 feature is not stable, 0.3 ships without it; data safety and device coverage are never delayed for a control. |
| **P1** | `0.4.0` | Planned for the next minor. May be pulled into 0.3 only after the P0 set is green and the stability gates are met. |
| **P2** | Later | Useful, not required for parity. Do not start before 0.4 scope freeze. |
| **Excluded** | Not planned | Apple-only or Final Cut Pro integration; listed for completeness, see §4. |
| **—** | No work | Already ships; keep it working. |

"Portrait" in this document means **device orientation**, not a depth-of-field/bokeh portrait video mode. Final Cut Camera's portrait support is about holding the phone vertically; that is the gap ProCam has.

### Android feasibility labels

| Label | Meaning |
|---|---|
| **Yes** | Public Android API or app-side implementation. No device-support claim; the HAL still decides. |
| **Partial** | Possible, but Camera2, MediaCodec, OEM routing or a specific accessory decides whether a given phone can do it. |
| **Hardware** | Needs specific hardware (variable aperture, HDMI alt mode, USB SSD, etc.). No device claim. |
| **Have** | ProCam already ships it; no parity work. |
| **Apple-only / Excluded** | Depends on Apple hardware, codecs, protocols or Final Cut Pro. Do not schedule as Android parity. |

### Focus-area matrix (index to the detailed tables)

| Focus area | Final Cut Camera 2.4 | ProCam 0.2 (committed) | Android feasibility | Priority |
|---|---|---|---|---|
| Exposure: ISO, shutter speed, shutter angle | Continuous dials and angle/speed toggle | Stepped ISO/shutter; angle readout only | **Yes** — Camera2 `MANUAL_SENSOR` | **P0** |
| White balance | Auto, Kelvin/tint dials, presets | Presets only; no Kelvin/tint | **Yes** — RAW neutral or colour gains | **P0** |
| Focus | AF, tap/hold lock, manual dial, peaking | AF/AE lock, five focus presets, no peaking | **Yes** — `LENS_FOCUS_DISTANCE` + preview overlay | **P0** |
| Exposure monitoring | Histogram, waveform, zebra, clipping, false colour | Luma histogram + red clipping edge | **Yes** — preview-only overlays | **P0** zebra/clipping; **P1** histogram, waveform, false colour |
| Guides | Grid, roll/pitch level, crosshair, aspect guides | Grid, roll-only level | **Yes** | **P1** level and aspect guides |
| Stabilization | On/off | Gyro EIS + look-ahead + rolling shutter + OIS | **Have** | — |
| Orientation | Portrait + landscape UI, orientation lock | Landscape-locked activity; WIP portrait layout | **Yes** | **P0** |
| Clean/minimal UI, clock/battery | Two-finger hide, auto-hide, clock/battery | Clean fixed layout; WIP minimal mode + clock/battery | **Yes** | **P0** |
| Audio input | Built-in, external, USB-C, Bluetooth | Fixed stereo `CAMCORDER`; WIP routing, source row present | **Partial** | **P1** (wired/USB first; Bluetooth experimental) |
| Storage/time remaining | Max recording time from storage | Minutes remaining, timer, battery in the readout bar | **Have** | — |
| Resolution / fps / codec / colour | 720p–4K, 24–60 fps (up to 240 on some devices), HEVC/ProRes/RAW, SDR/HDR/Log/Log 2 | 720p–4K, 24/25/30, HEVC/H.264, Rec.709 + 13 log curves + HLG | **Partial** | **P1** 60 fps; ProRes/RAW **Apple-only** |
| LUT preview | Viewfinder + playback, SDR/HDR choice | Apple Log LUT in gallery only | **Yes** — 3D LUT pass | **P1** |
| Timecode | Record run, time of day, external source | Elapsed timer only | **Partial** — sidecar or `tmcd` | **P1** |
| External display | HDMI Mirror, HDMI Clean, SDI Clean | None | **Partial** for HDMI; **Apple-only** for SDI | **Excluded** for parity; P2 research |
| Multi-camera | Live Multicam with FCP for iPad, up to four devices | None | **Apple-only** for FCP; local concurrent camera **Partial** | **Excluded** for FCP; P2 research |
| External SSD | Direct SSD recording | Internal MediaStore only | **Partial** — SAF/USB, exFAT is OEM-dependent | **P2** |

The detailed tables below give the implementation notes. The priority scheme maps P0 to the `0.3.0-beta "Latitude"` scope; see §5.

### Current working-tree addendum (audit snapshot, 5 December 2026)

The committed 0.2 statuses above remain the baseline. During this audit the tree also contained uncommitted WIP. It is not shipped or device-tested; parts of it are already wired to settings:

| Area | WIP observation | Effect on this plan |
|---|---|---|
| Audio source routing | `AudioRouter.java` and `AudioRouting.java` exist; `Settings.AUDIO_SOURCE_*`, `SettingsSheet.buildAudio` and parts of `AudioEncoder` are modified. `MainActivity` uses `AudioRouter`; `AudioEncoder` uses `AudioRouting`; the source picker row is now present in the sheet. | Two overlapping implementations must be consolidated before the P1 audio row can start. Do not count this as shipped until routing is tested with wired, USB and Bluetooth inputs. |
| Portrait layout | `CameraUi.java` has portrait layout helpers, but `AndroidManifest.xml:32` still forces `MainActivity` to `landscape`. | The layout exists but is unreachable. P0 remains open until the manifest, rotation metadata and both layouts are tested. |
| Minimal chrome / clock / battery | `CameraUi.java` has an auto-hide chrome, a minimal mode, a persistent clock and a battery overlay; the mode is not yet persisted and `MainActivity` does not yet handle the callback. | The P0 UX work is partly prototyped. Finish, persist and test it; the baseline row is still “missing”. |
| Settings tabs | `SettingsSheet.java` has Camera/Tools/Audio tabs. Focus peaking, zebra, aspect guides, front mirror and headphone monitoring are still “soon” rows. | The tab refactor is partly present; the “soon” rows are labels, not implementations. Audio source is wired in WIP. |
| Tally outline | `CameraUi.java` draws a red timer pill and red shutter, not a picture outline. | P0 tally outline remains open. |

If the WIP lands, move the affected row from **Missing/Partial** to **Have/Partial** and keep the priority. The WIP does not change the P0/P1/P2 recommendation.


**Bottom line:** 0.3 closes the **control and framing gap** — continuous exposure, Kelvin/tint, manual focus and peaking, zebras/clipping, portrait, minimal chrome, clock/battery and settings tabs. 0.4 closes the **judgement and workflow gap** — LUTs, waveform/false colour, wireless audio, 60 fps, timecode/sidecar and gallery selection. Apple-only features and Final Cut Pro integration are excluded, not deferred.

## 2. Baseline in one page

What ProCam 0.2 already does well:

- RAW10/RAW12/RAW16 sensor frames developed on the GPU and recorded as HEVC Main10 or H.264 8-bit.
- 14 output profiles: 13 log curves plus HLG, with their native gamuts, plus a Rec.709 monitoring look.
- Gyro stabilization with look-ahead, rolling-shutter correction and OIS compensation.
- 180° shutter option, anti-flicker, 4K/2.7K/1080p/720p, six aspect ratios, three bitrates, 24/25/30 fps.
- Tap to focus and expose, AE/AF lock, lens presets, pinch/slider zoom.
- Luma histogram, focus box, 3x3 grid, horizon level, audio meter.
- In-app gallery with day sections, grid/list, sort, month rail, info panel and an Apple Log preview LUT.
- Background/screen-off recording, battery saver, reconnect handling, diagnostic log.

The gaps that matter for this plan:

- Manual exposure, white balance and focus are **stepped presets**, not continuous controls. There is no Kelvin/tint and no focus peaking.
- Monitoring is shallow: luma histogram only; no zebras, clipping overlay, false colour or waveform.
- No general LUT import or viewfinder LUT.
- Audio is one fixed stereo AAC track from the camcorder source; no source picker, gain or wireless input.
- The camera activity is locked to landscape; no portrait layout, no orientation lock in the UI.
- No minimal-chrome mode, no clock overlay, no tally outline.
- Settings are one long scrolling sheet, not grouped tabs.
- No 60 fps, no ProRes, no metadata sidecar, no timecode.

The working-tree addendum in §1 lists uncommitted WIP that partly addresses portrait, minimal chrome, clock/battery, settings tabs and audio source. Those are not counted in this baseline.

## 3. Feature matrix

**Status is ProCam’s implementation state, not Android feasibility.** The focus-area matrix above gives the Android feasibility label; rows marked **Excluded** in this section are Apple-only or Final Cut Pro-only, not deferred Android work.

### 3.1 Exposure, white balance and focus

| Final Cut Camera 2.4 capability | ProCam 0.2 equivalent | Status | Priority | Implementation notes |
|---|---|---|---|---|
| Automatic exposure; tap a subject to expose; EV compensation dial; AE/AF lock | Auto AE, tap focus/expose, drag up/down for EV, AE/AF lock tile; EV shown in the bottom readout | **Have** | — | Keep the current behaviour. Make sure the new manual modes do not bypass AE lock or reset exposure on record start. |
| Manual exposure with **shutter angle or shutter speed** and **ISO**; yellow indicators for manual values | Manual switch with six ISO steps (100–3200) and seven shutter steps (1/24–1/500); shutter angle is only a readout; values are preset indices | **Partial** | **P0** | Replace presets with continuous values. `DeviceSetup` should expose `SENSOR_INFO_SENSITIVITY_RANGE` and `SENSOR_INFO_EXPOSURE_TIME_RANGE`; `Engine` already writes `SENSOR_SENSITIVITY` and `SENSOR_EXPOSURE_TIME` with `AE_MODE_OFF`. Add an angle/speed toggle: angle = `ns * 360 * fps / 1e9`, speed = `1/ns`, capped at `1/fps`. Persist the actual values, not indices. |
| Aperture control, aperture priority, shutter priority (iPhone 18 Pro) | Most Android phone lenses expose a fixed aperture; no aperture control; no priority mode | **Missing** | **P2** | Do not fake an aperture. A generic **shutter-priority** mode is possible: hold `SENSOR_EXPOSURE_TIME`, let a controller adjust ISO, or hold ISO and let exposure time move. Use `AeController` for a bounded loop; label it as shutter priority, not aperture priority. |
| White balance presets with Kelvin values: Daylight 5600K, Shadow 7000K, Cloudy 6000K, Tungsten 3200K, Fluorescent 4000K, Flash 5500K | Six AWB modes: Auto, Daylight, Cloudy, Shade, Tungsten, Fluorescent. No Flash 5500K. Kelvin is read from the AWB result | **Partial** | **P0** | Add Flash 5500K. Show the nominal Kelvin under each preset. Keep `CONTROL_AWB_MODE_*` for presets so the ISP viewfinder also follows them. |
| Manual white balance with **temperature** and **tint** dials | None. The readout shows the camera's AWB CCT, but the user cannot set it | **Missing** | **P0** | Add 2000–10000 K and tint −100..+100. For the RAW path, override the neutral used by `setFrameUniforms`/`neutralOf`; for the ISP viewfinder, set `CONTROL_AWB_MODE_OFF` and `COLOR_CORRECTION_GAINS`. Compute the neutral with `ColorMath.cctTintToNeutral(cct, tint)` from the Planckian/daylight locus and the camera calibration; see §7.2. Gray-card test before release. |
| Standard, log and RAW colour spaces; Rec.709, HLG, Apple Log, Apple Log 2; Preview with LUT | 14 output profiles (13 log curves plus HLG) with native gamuts, Rec.709 monitoring look, HLG with BT.2020/HLG container metadata, Apple Log; no Apple Log 2; LUT preview only for Apple Log in the gallery | **Partial** | — | Keep the profiles. Add Apple Log 2 only if the published curve/gamut can be implemented and verified (P2). Generic LUT preview is a separate P1 row. |
| Preview with LUT for log media; LUT is preview only, not baked in | Apple Log clips can be previewed through a Rec.709 LUT in the player. Viewfinder has "Show log as Rec.709". No import, library or intensity | **Partial** | **P1** | Generalise the `.cube` loader in `LutVideoView`; add a viewfinder LUT pass and intensity mix; LUT name/hash in the sidecar. Never burn in by default. See §7.7. |

### 3.2 Focus and zoom

| Final Cut Camera 2.4 capability | ProCam 0.2 equivalent | Status | Priority | Implementation notes |
|---|---|---|---|---|
| Autofocus on the nearest subject; tap to focus/expose; touch and hold to lock AF/AE; yellow locked indicator | Tap focus/expose; long-press AE/AF lock; focus box; lock tile | **Have** | — | Keep. The focus box already fades after 5 s and stays dimmed when locked. |
| Manual focus dial with a focal-distance readout; Automatic/Manual reset | Five focus presets: Auto, ∞, 2 m, 1 m, 0.5 m | **Partial** | **P0** | `LENS_FOCUS_DISTANCE` is in dioptres (0 = infinity); `LENS_INFO_MINIMUM_FOCUS_DISTANCE` is the near limit. Replace presets with a continuous slider 0..minFocusDiopters. Display `1/d` in m or cm; show ∞ below 0.05 dioptre. Use `CONTROL_AF_MODE_OFF`; keep the last AF position when switching to MF. |
| Focus peaking overlay with sensitivity and colour settings | None | **Missing** | **P0** | Build a low-resolution edge mask from the ISP luma plane (320×180 is enough), threshold by sensitivity, draw a 2 dp coloured overlay in `CameraUi`. Do not run it on encoder frames. Default colour yellow; options red, blue, white. Three sensitivity levels. See §7.4. |
| Lens buttons, Ramp Zoom dial constrained to one lens, pinch zoom, "Allow Digital Zoom" off | Lens presets and pinch/slider zoom; zoom can cross lenses; no ramp-rate control; no digital-zoom switch; lens change is blocked while recording | **Partial** | **P1** | Add a "Allow digital zoom" switch and a ramp-zoom gesture with speed proportional to drag distance. Keep optical stops. Lens switching while recording stays disabled. |
| Front camera: switch, vertical/horizontal recording orientation, Mirror Front Camera | Front camera appears in the lens list; no mirror setting; recording orientation follows the device | **Partial** | **P1** | Add `mirrorFront` and apply it to preview and recorded output. Portrait orientation is covered by P0; front-camera vertical/horizontal is a separate setting. |

### 3.3 Monitoring and guides

| Final Cut Camera 2.4 capability | ProCam 0.2 equivalent | Status | Priority | Implementation notes |
|---|---|---|---|---|
| Histogram (luma or colour) | Luma-only 64-bin histogram, bottom-left of the picture, with a red clipping edge; on/off | **Partial** | **P1** | Add R/G/B histograms and a tap-to-expand panel with IRE marks. Keep the small default. Compute from the existing ISP YUV path; do not add a second camera stream. |
| Waveform monitor with three RGB waveforms | None | **Missing** | **P1** | 256-column RGB waveform from the ISP frame; three side-by-side displays. This is a 0.4 monitoring feature, not a 0.3 gate. |
| Zebra overexposure overlay with threshold | None | **Missing** | **P0** | Threshold in IRE against the viewfinder image (limited-range Y: `(Y-16)/219*100`). Draw 45° red stripes clipped to the mask. Presets 70/80/90/95/100 IRE. Preview only. Tap the striped area to lower exposure is optional P2. |
| Clipping overlay with threshold | Only a red edge on the histogram when the top bin dominates | **Missing** | **P0** | Solid colour (magenta or red) above the threshold. Separate toggle and threshold from zebra. Preview only. |
| False colour overlay | None | **Missing** | **P1** | Map IRE to a fixed colour ramp; show a small legend in the settings row. Preview only; never recorded. |
| 3x3 grid | 3x3 grid | **Have** | — | Keep. A 4x4 or golden-ratio grid is P2. |
| Level and crosshairs; roll and pitch; overhead crosshair | Horizon line shown with the grid; ±30°; no pitch/roll crosshair | **Partial** | **P1** | Add a vertical indicator and an overhead crosshair. Do not require the grid to be on; make Level its own toggle. |
| Aspect ratio guides: 4:3, 1:1, etc. | None; aspect ratio is the recording format, not a guide | **Missing** | **P1** | Draw an overlay rectangle inside the picture without changing the recording format. Useful for social delivery. |
| Overlay thresholds and persistence across app restarts | Overlays persist; no threshold settings | **Partial** | **P1** | Store per-overlay settings: zebra threshold, clipping threshold, peaking sensitivity/colour, histogram mode. Restore on start. |
| Tally light and red outline around the viewfinder while recording | Red timer pill and red shutter morph; no picture outline or tally light | **Partial** | **P0** | Add a 2 dp red outline around `picture()` and a red dot near the clock. Do not let the outline appear in the recorded file. |
| Timecode: Record Run, Time of Day, external source | None | **Missing** | **P1** | Add Record Run and Time of Day to the sidecar first. MP4 timecode tracks are a larger muxer change; external timecode is out of scope. |

### 3.4 Format and motion

| Final Cut Camera 2.4 capability | ProCam 0.2 equivalent | Status | Priority | Implementation notes |
|---|---|---|---|---|
| Resolution, frame rate, codec, colour space, bitrate | 4K/2.7K/1080p/720p; 24/25/30 fps; HEVC Main10/H.264 8-bit; three bitrates; six aspect ratios; HLG | **Partial** | **P1** | Core format control is there. The missing parity item is 60 fps. Keep ProRes out of scope. |
| 60 fps; up to 240 fps on certain devices | 24/25/30 only | **Missing** | **P1** for 60; **P2** for 120+ | Add 60 dynamically when `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES` and the encoder report it. Bring up 1080p60 first, then 4K60 only if the thermal and encoder budgets hold. No silent frame-rate change. |
| ProRes LT/422/HQ, ProRes RAW/HQ | HEVC/H.264 only | **Missing** | **Excluded** | Apple codec, licensing and hardware support. Not a parity goal. An optional licensed export can be considered later; it must not become a mandatory core dependency. |
| Open Gate 4224×3024 recording (ProRes RAW/HQ) | No; 4:3 is an output aspect, not a full-sensor open-gate readout | **Missing** | **Excluded** | Part of the ProRes RAW workflow. No Android codec equivalent; do not label a 4:3 crop as Open Gate. |
| Record directly to an external SSD | MediaStore internal storage only | **Missing** | **P2** | Possible on Android through SAF/exFAT, but it is a storage-reliability project, not a camera-control project. Not in 0.3 or 0.4 parity scope. |
| Stabilization on/off | Gyro EIS on/off; 1.2x crop; rolling-shutter correction; OIS compensation | **Have** | — | Keep. Add Off/Standard/Strong as P1 if the stabilizer can expose a strength parameter without changing the crop unexpectedly. |
| 180° shutter and anti-flicker 50/60 Hz | 180° shutter option; anti-flicker 50/60 Hz | **Have** | — | Keep. The manual shutter-angle control must coexist with the 180° option: 180° is the default, manual angle overrides it. |
| HDR HLG recording | HLG profile with BT.2020/HLG container tags and 10-bit HEVC | **Partial** | **P1** | Verify end to end: recorded file, Gallery playback, Android Photos, VLC and Resolve. Add an HDR badge in the gallery info. Do not claim HDR until the file and playback are tested on a Tier-A device. |

### 3.5 Audio

| Final Cut Camera 2.4 capability | ProCam 0.2 equivalent | Status | Priority | Implementation notes |
|---|---|---|---|---|
| Audio input source picker: built-in, external microphones, USB-C, Bluetooth | Fixed `MediaRecorder.AudioSource.CAMCORDER`; no picker | **Missing** | **P1** | Enumerate `AudioManager.getDevices(GET_DEVICES_INPUTS)`; show type and name; persist the selected `AudioDeviceInfo` id; call `AudioRecord.setPreferredDevice()` before `startRecording()`; verify `getRoutedDevice()` after start and fall back with a clear message. See §7.6. |
| Input gain, limiter, level meter | Stereo AAC 256 kbps; 5-bar meter; no gain or limiter | **Partial** | **P1** | Apply digital gain before the encoder, with a soft limiter and a post-gain meter. Range −24..+12 dB. Gain changes only before a take. |
| Stereo and Spatial Audio | 48 kHz stereo AAC | **Partial** | — | Stereo is present. Spatial/3D Audio is an Apple capture and playback ecosystem feature; do not claim parity. An ambisonic/`Opus` experiment is P2 at most. |
| Wireless microphone support | None | **Missing** | **P1** | USB-C lavaliers first: they appear as a normal input device and are the reliable path. Bluetooth SCO is typically mono and low quality; LE Audio may be stereo but support is uneven. Label Bluetooth experimental and do not promise broadcast quality. No proprietary receiver support. |
| Audio monitoring | None | **Missing** | **P2** | Headphone monitoring has latency and routing caveats on Android. Add only if a low-latency path is measurable; do not block 0.4. |

### 3.6 Interface, gallery and workflow

| Final Cut Camera 2.4 capability | ProCam 0.2 equivalent | Status | Priority | Implementation notes |
|---|---|---|---|---|
| Portrait and landscape camera UI; orientation lock | Camera activity locked to landscape in `AndroidManifest.xml`; gallery rotates | **Missing** | **P0** | Remove the landscape lock; use `fullSensor`. Add a portrait layout, a full-width settings bottom sheet, rotation metadata and an orientation lock. See §6.1 and §7.5. |
| Volume buttons start/stop recording | Not handled; record button only | **Missing** | **P2** | Add `KEYCODE_VOLUME_UP`/`DOWN` handling; ignore repeats and do not trigger while a settings sheet is open. |
| Minimal chrome; two-finger tap hides/shows the interface; auto-hiding controls | None; only the focus box and transient HUD fade | **Missing** | **P0** | Add `FULL`, `AUTO`, `MINIMAL` chrome states with an alpha spring; two-finger tap toggles; auto-hide only while recording. Keep record/stop, tally, clock and battery. See §6.2. |
| Customisable overlay set (2.4) | Fixed set; no user layout | **Missing** | **P2** | Let the user choose which guides/scopes are visible and persist the choice. Do not turn it into a full layout editor. |
| Time and battery visible on the camera screen | Battery percentage and icon, storage minutes and recording timer in the bottom bar; no clock | **Partial** | **P0** | Add a top-right clock and battery overlay over the picture. Apple documents recording details and remaining time at the top; the guide does not document a battery overlay, so this is a phone-camera UX choice, not strict parity. See §6.3. |
| Settings grouped by task: Preferences, Tools, Audio, etc. | One long right-side sheet with LOOK, LOG PROFILE, GAMUT, IMAGE, MANUAL, MOTION, FORMAT, VIEWFINDER, POWER, THIS PHONE, SUPPORT | **Partial** | **P0** | Refactor into six tabs: Camera, Look, Monitor, Format, Audio, System. In portrait it becomes a full-width bottom sheet. Deep-link readout chips to the relevant tab. See §6.4. |
| Gallery: playback, All Media, select, multi-select, zoom thumbnails, share, delete, LUT preview | In-app gallery: grid/list, day sections, month rail, sort, info, Apple Log LUT preview, share, delete, open with. Long-press opens a single-item sheet; no multi-select | **Partial** | **P1** | Add selection mode, batch share/delete, metadata badges, sticky day headers, filters and a polished list row. Use `MediaStore.createTrashRequest` for reversible deletion. See §6.5. |
| Playback mute/unmute | No explicit mute chip | **Missing** | **P2** | Add a mute toggle to the player; keep system volume independent. |
| Backup/transfer: Files, iCloud, external SSD, Mac | Local MediaStore files and the Android share sheet; no in-app backup, no FCP transfer | **Partial** | **P2** | Add “Export/copy to folder” via SAF; keep cloud optional. FCP transfer is Apple-only. |
| Live Multicam with Final Cut Pro for iPad; media transfer to Final Cut Pro | None | **Missing** | **Excluded** | Proprietary Apple workflow. ProCam stays standalone; standard MP4 plus share sheet, later an open JSON sidecar. |
| External display: HDMI Mirror, HDMI Clean, SDI Clean, external-monitor colour-space guidance | None | **Missing** | **P2** research; not parity | Android USB-C DisplayPort/UVC is OEM-dependent. A clean feed is a separate research project, not a 0.3/0.4 deliverable. |

## 4. Excluded: Apple-only features and Final Cut Pro integration

These are deliberately **not** parity goals. They depend on Apple hardware, Apple-licensed codecs, Apple's wireless protocols, or Final Cut Pro itself. ProCam should not imitate them or pretend an Android equivalent exists when it does not.

| Excluded feature | Why it is excluded | What ProCam does instead |
|---|---|---|
| Live Multicam with Final Cut Pro for iPad, up to four cameras | Proprietary Apple wireless session and FCP integration | Standalone capture; standard MP4; later a sidecar and timecode/audio-sync workflow for any NLE. |
| Import/transfer to Final Cut Pro (Mac/iPad) | Apple application integration | MediaStore files, Android share sheet, in-app gallery. An open JSON sidecar is the neutral path. |
| ProRes LT/422/HQ, ProRes RAW, ProRes RAW HQ | Apple codecs, licensing, storage bandwidth and hardware support | HEVC Main10 and H.264 8-bit. Optional licensed export only if it can be a non-mandatory extra. |
| Post-production white balance in ProRes RAW | Requires ProRes RAW | White balance is applied in ProCam's RAW development and recorded into the output; a sidecar can carry the value. |
| Aperture control, aperture priority, aperture-priority bokeh (iPhone 18 Pro) | Most Android phone lenses expose a fixed aperture; variable aperture is rare and device-specific | No fake aperture. Generic shutter priority is the only sensible priority mode (P2). |
| Genlock and genlock offset (iPhone 17 Pro, USB-C) | Apple hardware and timing workflow | Record Run/Time of Day timecode in a sidecar (P1); no genlock claim. |
| HDMI Clean and SDI Clean output, external monitor preview | iPhone 17 Pro hardware and Apple display pipeline | Android USB-C DP/UVC research later; not a parity feature. |
| Cinematic mode metadata, FCP focus points and depth-of-field editing | Apple camera/FCP pipeline | No. ProCam records a finished image; no fake depth metadata. |
| Front camera automatic vertical/horizontal recording orientation (iPhone 17/Air) | Apple camera hardware and software | Front camera switch, mirror setting and device-orientation portrait mode. |
| Spatial Audio (iPhone 16 and later) | Apple capture/playback ecosystem | Stereo AAC. Do not label stereo as spatial. |
| 240 fps and ProRes-to-SSD on iPhone Pro | Apple hardware and codecs | 60 fps where the Android sensor and encoder actually deliver it (P1); 120 fps only as P2 research. |
| iCloud backup and Apple Photos integration | Apple ecosystem | Local MediaStore files; user-controlled share/backup. No cloud requirement. |
| Final Cut Camera's exact UI, icons, LUT assets and preset names | Design and asset copying is not the goal; some names are trademarks | Independent UI in ProCam's own visual language. Descriptive references only. |

Apple Log 2 is not in this table: it is a published colour space, not an Apple-only workflow. It can be added later as another log profile (P2), like Apple Log 1 is already supported. Apple publishes a separate white paper; verify the curve and gamut against it before implementing. The specific "Apple Log 2 to HDR HLG" LUT pairing is not required; generic LUT preview covers the user need.

## 5. Release proposal

Release bookkeeping under the current formula: `0.3.0-beta` maps to `versionCode 600800`, and `0.4.0-beta` maps to `800800`. Confirm both in `docs/RELEASES.md` at scope freeze; this document does not change `app/build.gradle`.

### 5.1 `0.3.0-beta "Latitude"`

**Thesis:** Latitude has two meanings in this release: the camera gives the operator more **exposure latitude** (continuous ISO, shutter angle, white balance and focus), and the app shows more **tolerance** (portrait, minimal chrome, a settings structure that fits a phone, and the 0.3 stability gates). The 0.2.0 stability work is not dropped; it remains the release gate.

This is a deliberate change from the earlier roadmap, where 0.3 was stability-only. If the team wants to keep 0.3 stability-only, the P0 feature set moves to 0.4 and 0.3.1 remains a patch line. Do not do both at once and call it a patch.

**P0 scope — must ship:**

| # | Feature | Concrete tasks | Done when |
|---|---|---|---|
| 1 | **Settings schema v3 and device ranges** | Add `schema`, `isoValue`, `shutterNs`, `shutterAngle`, `wbKelvin`, `wbTint`, `focusDiopters`, overlay flags/thresholds, `chromeMode`, `clockOverlay`, `batteryOverlay`, `orientationLock`, `settingsTab`, `audioSourceId`, `audioGainDb` to `Settings.java`. Add `isoMin/isoMax`, `expMinNs/expMaxNs`, `minFocusDiopters`, `manualSensor`, `manualFocus`, `awbModes` to `DeviceSetup`. Migrate the old preset indices to actual values. | Upgrade from 0.2 keeps every existing choice; new keys get documented defaults; downgrade does not crash. |
| 2 | **Continuous manual exposure** | Add ISO and shutter/angle dials. ISO log-scaled over the reported range. Angle/speed toggle. Link angle and speed through `fps`. `Engine` writes `SENSOR_EXPOSURE_TIME` and `SENSOR_SENSITIVITY` with `AE_MODE_OFF`. Cap shutter to `1e9/fps`. Show a yellow manual indicator. | ISO covers at least 100–3200 on every Tier-A device, or the device's real range; angle 11.25°–360°; no exposure jump at record start; values survive app restart. |
| 3 | **Kelvin and tint white balance** | Add `ColorMath.cctTintToNeutral(cct, tint)`; override the RAW neutral; set `AWB_MODE_OFF` + `COLOR_CORRECTION_GAINS` for the ISP viewfinder; add Flash 5500K; show set K/tint in the readout. | Gray card at 3200 K, 5600 K and 6500 K, tint −50/0/+50: neutral within ΔE 3 in Rec.709; live update under 100 ms; recording uses the same WB as the viewfinder. |
| 4 | **Manual focus and focus peaking** | Continuous dioptre slider; distance readout; AF/MF switch that keeps the last AF position; peaking mask from ISP luma; sensitivity and colour settings; toggle in the viewfinder. | 0.5 m, 1 m, 2 m and infinity are repeatable; peaking highlights in-focus edges only; peaking never appears in the recorded file; 30 fps preview stays smooth. |
| 5 | **Zebra and clipping overlays** | IRE threshold against the viewfinder signal; red diagonal stripes; solid clipping colour; separate thresholds; Monitor tab controls; persist. | At 95 IRE only overexposed areas are striped; clipping overlay matches the histogram's top-bin warning; overlays are preview-only; no measurable frame-rate drop. |
| 6 | **Portrait mode and orientation lock** | Remove the landscape lock; `fullSensor`; portrait layout in `CameraUi`; full-width bottom-sheet settings; `Muxer.setOrientationHint`; lock orientation for the duration of a take; orientation lock control Auto/Portrait/Landscape. | Rotating before a take reflows in under 300 ms; a portrait clip plays upright in Gallery, Google Photos, VLC and Resolve; rotating during a take shows "orientation locked" and does not corrupt the clip. |
| 7 | **Minimal chrome, tally and clock/battery** | Chrome state machine (`FULL`, `AUTO`, `MINIMAL`); alpha spring; two-finger tap; auto-hide after 4 s while recording; red outline and tally dot; top-right clock and battery; low-battery and charging states. | After 4 s of recording only picture, record/stop, tally, focus and clock/battery remain; tap restores; two-finger tap toggles; clock matches system time and 12/24 h setting; no accidental focus on the restoring tap. |
| 8 | **Settings tabs** | Split `SettingsSheet.rebuild()` into six tabs; add `sliderRow`; preserve scroll per tab; persist the last tab; landscape right panel, portrait bottom sheet; readout chips open the relevant tab. | Six tabs are reachable at 360 dp width (horizontal scroll allowed); each tab scrolls independently; last tab restored; restart-level rows disabled while recording with a clear footnote; no settings are lost. |

**P1 stretch — only if P0 and stability gates are green:**

| Feature | Tasks | Done when |
|---|---|---|
| **RGB histogram and expand** | Add R/G/B arrays to `Engine.Readout`; draw three histograms; tap to expand with IRE marks; keep the small default. | The expanded view reads correctly on a colour chart and does not cost more than 1 ms per preview frame. |
| **Wired audio source and gain** | Add built-in and USB-C input selection; `AudioRecord.setPreferredDevice`; verify routing; digital gain and limiter; post-gain meter. | USB-C lav is selected and recorded; unplug falls back to built-in with a message; gain changes only before a take; 60-minute sync within one frame. |
| **Level crosshair** | Pitch/roll crosshair; overhead crosshair; independent toggle. | The level agrees with a spirit level within 0.5°; the crosshair does not require the grid. |
| **Gallery multi-select** | Long-press enters selection; checkmarks; batch share/delete; `MediaStore.createTrashRequest`; count in the header. | Select 50 clips, share and trash them without losing the scroll position; back exits selection. |

**0.3 non-goals:** no ProRes, no LUT import, no waveform/false colour, no 60 fps, no wireless audio, no external SSD, no timecode track. Those are 0.4 or later. Bundling them would turn "Latitude" into a second 0.2 and put the stability gates at risk.

**0.3 exit criteria:**

- The 0.2 stability gates still pass: 30 minutes of 4K30 HEVC 10-bit with EIS and NR, drop rate under 0.1% on Tier A; no data loss on full storage or low battery; audio drift under one frame per 60 minutes; clean install and upgrade from the last public build.
- Manual exposure, WB and focus are repeatable across app restarts and across a camera restart.
- Portrait and landscape recordings play upright in the in-app gallery and at least two external players.
- Zebra, clipping and peaking are preview-only and do not alter the encoded file.
- Settings migration from 0.2 passes on a real device; no existing choice resets.
- Crash-free sessions above 99.5% on Tier A (target, not a claim).
- Device matrix updated with tested limits, not guessed ones.

### 5.2 `0.4.0` (working title: "Reversal")

The name is a proposal. `Reversal` is already reserved in `docs/RELEASES.md`, but the release manager confirms the name at scope freeze. The theme is **monitoring, sound and workflow**: the camera now has the controls; 0.4 makes them easier to judge and finish.

**P1 scope — should ship:**

| # | Feature | Concrete tasks | Done when |
|---|---|---|---|
| 1 | **LUT import, library and preview** | General `.cube` parser (1D/3D, 17/33/65); validate and store in app files; viewfinder LUT pass; intensity; gallery LUT toggle; sidecar name/hash. | A user LUT previews in the viewfinder and gallery at 30 fps; intensity 0–100%; no burn-in unless explicitly enabled; malformed LUTs are rejected with a message; Apple LUT assets are not bundled. |
| 2 | **Waveform and false colour** | RGB parade from ISP luma/chroma; false-colour IRE map with legend; expandable scope panel; per-overlay settings. | Waveform tracks a step wedge; false colour matches the documented IRE bands; preview stays smooth; neither is recorded. |
| 3 | **Audio sources, wireless and monitoring** | Full input picker: built-in, USB-C, Bluetooth SCO/LE; gain/limiter; input meter with peak hold; optional headphone monitoring if latency is acceptable. | USB-C and Bluetooth inputs record; unplug/replug handled; Bluetooth is labelled experimental with its quality limits; 60-minute sync passes. |
| 4 | **60 fps and HDR verification** | Dynamic 60 fps capability check; 1080p60 first, 4K60 conditional; HLG end-to-end verification; HDR badge in gallery. | 1080p60 records for 30 minutes on Tier A with no silent frame-rate change; 4K60 only ships if it passes the same soak; HLG clips play correctly in Gallery and an external player. |
| 5 | **Gallery polish and selection** | Selection mode, batch share/delete/trash, sticky day headers, metadata badges (LOG, HEVC, HDR), filters (All/Log/HDR), list-row polish, empty/permission states. | A 1,000-clip library scrolls without jank; selection survives rotation; batch trash is reversible; list and grid stay in sync. |
| 6 | **Timecode and sidecar** | Record Run and Time of Day; open JSON sidecar with lens, exposure, WB, LUT, gyro, timecode, device and format; no personal data. | A sidecar validates against a documented schema; Record Run and Time of Day are correct in the file; Resolve or a simple JSON reader can consume it. |
| 7 | **Focus pull, ramp zoom, digital-zoom switch** | A→B focus pull with duration; ramp zoom with rate control; "Allow digital zoom" off; keep optical stops. | Focus pull is repeatable and does not hunt; ramp zoom is smooth; digital zoom off keeps the image at the optical stop. |
| 8 | **Aspect guides and level crosshair** | 4:3/1:1/2.39 guides; pitch/roll/overhead crosshair; independent toggles. | Guides match the selected delivery aspect; level agrees with a spirit level; no recording change. |
| 9 | **Stabilization strength** | Expose Off/Standard/Strong; keep the EIS crop constant per mode; show the crop factor; lock the mode while recording. | The modes are visually distinct; no crop jump at record start; a 30-minute soak passes in each mode. |

**P2 — later:**

- 120 fps where sensor and encoder really provide it, with a thermal budget and an honest label.
- 4K60 if 1080p60 and 4K30 both hold their soak.
- External SSD/SAF recording, after a storage-reliability project.
- Android external-display clean feed, after device research.
- Ambisonic/Opus audio experiment; never label stereo as spatial.
- Apple Log 2, if the published curve and gamut can be verified.
- Gallery `RecyclerView` migration if the 1,000-clip test shows `ListView` is the bottleneck.
- Shutter-priority mode (fixed shutter, auto ISO) if the 0.3 manual controls are stable.

**0.4 exit criteria:**

- LUT, waveform, false colour and audio routing do not reduce the 0.3 recording drop-rate budget.
- 1080p60 passes a 30-minute Tier-A soak; 4K60 is either shipped with the same evidence or explicitly not shipped.
- A 1,000-clip gallery opens, scrolls and batch-deletes without jank or data loss.
- Sidecar schema is documented and readable without ProCam.
- No regression in the 0.3 manual controls, portrait or settings migration.

### 5.3 Sequencing and risk

1. **Schema and ranges first.** Everything else depends on `Settings` v3 and `DeviceSetup` capability reporting. Do not build dials on hard-coded arrays.
2. **Exposure, then WB, then focus.** Exposure exercises the sensor path; WB exercises the colour path; focus exercises the lens path. Each has a different HAL failure mode.
3. **Monitoring after controls.** Peaking and zebras need a stable preview path and a defined IRE mapping. Do not ship them before the preview is stable in portrait.
4. **Portrait before chrome.** The portrait layout changes every hit target; minimal chrome is easier once the target layout exists.
5. **Settings tabs last in 0.3.** The tab refactor is mechanical but touches every row; do it after the feature set is frozen so rows are not built twice.
6. **0.4 starts only after 0.3.0 is tagged.** No parallel feature branch that bypasses the stability gates.

Main risks:

| Risk | Effect | Response |
|---|---|---|
| HAL ignores manual ISO/exposure | Dials move but the image does not | Check `SENSOR_INFO_*` and `CONTROL_AE_AVAILABLE_MODES`; grey out unsupported controls; log the actual result values; fall back to presets with a message. |
| WB tint calibration is wrong | Green/magenta cast | Gray-card test per lens; use the DNG matrix, not a generic sRGB assumption; offer AWB reset; document that tint is camera-referred. |
| Peaking/zebra CPU cost | Preview jank, dropped recording frames | 320×180 mask, reusable buffers, no allocation in the frame loop; measure; move to GPU only if needed. |
| Portrait rotation metadata is ignored | Clip plays sideways | Test Gallery, Photos, VLC, Resolve; fall back to portrait-dimension encode if a target player fails. |
| Audio routing is unreliable | Silent or wrong input | Verify `getRoutedDevice()` after start; fall back to built-in with a toast; USB-C first, Bluetooth experimental. |
| Settings migration | Users lose choices | `schema` version, explicit mapping from indices to values, upgrade and downgrade tests. |
| Scope creep | 0.3 slips and stability work is delayed | P0 only; P1 stretch is cut first; data-safety gates never move. |

## 6. UI recommendations

### 6.1 Portrait

The current layout is landscape-only: an 84 dp left tile bar, a 112 dp right control bar, a 42 dp bottom readout and the picture between them. In portrait that leaves roughly 164 dp of picture on a 360 dp-wide phone. It cannot be reused by shrinking margins; it needs a second layout.

**Layout rules:**

- **Picture:** full width, below the top inset, above the bottom deck. Rotate the preview 90° for portrait and fit the rotated image. Keep the picture out from under controls, as today.
- **Top overlay:** clock and battery at top-right; a compact readout strip below the top inset with `4K 30 · 1/48 · ISO 400 · 5600K`. Drop low-priority slots first: storage minutes, EV, then WB. Tap the strip to open the relevant settings tab.
- **Bottom deck:** three rows, about 176 dp total plus the navigation inset.
  - Row 1: horizontally scrollable tool rail (LIVE, AE/AF, STAB, NR, TONE, ZEBRA, PEAK). Icons with 9.5 sp labels; no side bars.
  - Row 2: lens/zoom chips (`0.6× 1× 3×`) and a thin zoom track; below it, a focus/exposure pill (`AF · 0.0 EV`) that opens the manual controls.
  - Row 3: gallery thumbnail (44 dp), record button (72 dp), settings gear (44 dp).
- **Orientation lock:** a small lock button next to the clock, or in the Camera tab. Options Auto, Portrait, Landscape. While recording, the orientation is locked to the take; rotating shows a short "Orientation locked while recording" toast and does not restart the camera.
- **Safe areas:** use `WindowInsets` for cutout, navigation and gesture bars. In portrait the bottom deck sits above the gesture inset; the settings sheet respects the navigation inset.
- **Settings:** a full-width bottom sheet, not the right-side panel. Rounded top corners 22 dp, drag handle 36×4 dp, maximum height 88% of the screen, scrim 0.35. Tabs scroll horizontally; content padding 16 dp.

Rough portrait layout:

```text
┌─────────────────────────────┐
│ 09:41                78% ▭  │  clock + battery
│  4K 30 · 1/48 · ISO 400     │  readout strip (tap = settings)
│                             │
│                             │
│          picture            │
│        (rotated 9:16)       │
│                             │
│                             │
├─────────────────────────────┤
│ LIVE AE/AF STAB NR TONE →   │  tool rail (scroll)
│  0.6×   1×   3×   [zoom]    │  lens / zoom
│  AF · 0.0 EV       [MF]     │  focus / exposure pill
│  [thumb]     (record)   [⚙] │  bottom deck
└─────────────────────────────┘
```

**Implementation notes:**

- `AndroidManifest.xml`: remove `android:screenOrientation="landscape"` from `MainActivity`; use `fullSensor` (or `fullUser` if respecting the system rotation lock is preferred). Keep `configChanges` and add `onConfigurationChanged` to re-open the camera with the new `getDisplay().getRotation()`.
- `MainActivity.openCamera` already maps display rotation to the engine (`degrees[getDisplay().getRotation()]`). Add a `previewRotation` to `Engine.fitViewport` and rotate UVs in the develop/warp shaders. Do not rotate the `SurfaceView` itself; that breaks touch mapping.
- `CameraUi`: add `boolean portrait` and branch `leftBar/rightBar/bottomBar/picture/rowLayout/tileY`. Reuse the same springs and hit-test model. The picture rect must remain the engine's preview viewport.
- `SettingsSheet`: add `openPortrait()` or pass insets; use `Gravity.BOTTOM`, width `MATCH_PARENT`, height `min(0.88 * screen, content)`. The landscape panel remains `min(440 dp, 42% width)`.
- `Muxer`: add `setOrientationHint(int degrees)` and call it before `muxer.start()` inside `addTrack`. `MediaMuxer.setOrientationHint` must be called before start; currently `Muxer` starts as soon as both tracks exist.
- Front camera: add `mirrorFront`; mirror the preview and the recorded output. A rotation hint cannot mirror; use a shader flip for the recorded path.

### 6.2 Minimal chrome

Use a three-state model. Do not make "minimal" a hidden gesture that users cannot discover.

| State | When | What is visible |
|---|---|---|
| **FULL** | Default when idle; settings open; camera switching | Everything: tool rail, lens/zoom, look pill, readout bar, gallery, settings, shutter. |
| **AUTO** | Default while recording | Full chrome fades after 4 s without touch; any tap restores it for 4 s. The record/stop button remains at 35% opacity. |
| **MINIMAL** | Explicit two-finger tap, or a persistent toggle | Picture, focus box, grid/level if enabled, zebras/peaking if enabled, tally/red outline, record/stop at 35%, clock and battery. Everything else is hidden. |

**Gestures:**

- **Two-finger tap** toggles between FULL/AUTO and MINIMAL. Detect two pointers, total movement under 12 dp and duration under 300 ms; do not fire during a pinch. This is the same idea as Final Cut Camera's two-finger tap, but it must not steal the existing pinch zoom.
- **Single tap on the picture** focuses/exposes as today. If chrome is hidden, the first tap **only restores chrome**; it does not move focus. The second tap focuses. This avoids a focus pull every time the user wakes the UI.
- **Long press** remains AE/AF lock.
- **Record/stop** remains tappable in every state; do not hide the only control that can end a take.
- **Settings open** forces FULL; closing returns to the previous state.

**Animation:** 180 ms alpha fade plus 8 dp slide toward the nearest edge. Use one `chromeAlpha` spring, not separate springs per control. Hit-test only when `chromeAlpha > 0.35`; otherwise the picture receives the touch.

**What never hides:** red tally outline, recording timer, clock, battery, focus box, grid/level if the user enabled them, zebras/peaking if enabled, and the stop control. Monitoring overlays are deliberately independent of chrome: an operator may want a clean picture with zebras on. Any touch resets the auto-hide timer; do not hide while a slider or dial is being dragged.

### 6.3 Clock and battery

Final Cut Camera documents recording details and remaining time at the top; the guide does not document a battery-percentage overlay. ProCam shows battery in the bottom bar and no clock. Add a compact status overlay over the picture as a phone-camera UX improvement, not as a strict parity claim.

**Placement:** top-right inside the picture, 12 dp from the safe-area edge; in portrait, below the cutout and above the readout strip. In landscape, top-right of the picture, clear of the right control bar.

**Content:**

- `HH:MM` in the locale's short time format, tabular figures, 13 sp semibold. Respect the system 12/24-hour setting. Use `DateFormat.getTimeFormat(context)` or `java.time.format.DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)`.
- Battery icon + percentage, 18 dp icon, 12 sp text. Low battery (≤15%, not charging) red; charging green with a bolt. Reuse `MainActivity.statusTick` (5 s).
- Optional storage minutes, only if the user enables it in Monitor; otherwise keep the overlay to two items.
- In minimal mode, clock and battery are always visible. In FULL mode, a Monitor toggle can hide them.

**Readability:** 1 dp black shadow plus a 35% black rounded scrim behind the text when the picture is bright. Do not rely on a fixed white colour over a white sky. Keep the overlay out of the recorded file.

**Refresh:** schedule the clock update at the next minute boundary, not every second. Battery stays on the 5 s status tick. Content description: "14:32, battery 78 percent, charging"; do not announce every minute.

### 6.4 Settings tabs

The current sheet is a single scroll with eleven section headers. It works in landscape but is slow to navigate and will not fit a 360 dp portrait sheet. Group by task, not by implementation.

| Tab | Sections | Why |
|---|---|---|
| **Camera** | Exposure (Auto/Manual, ISO, shutter/angle, EV), White balance (Auto, presets, K/tint), Focus (AF/MF, peaking), Lens/zoom, Stabilization | The controls used while framing. |
| **Look** | Rec.709/Log, log profile, gamut, tone mapping, noise reduction, grain, LUT preview | The image character. |
| **Monitor** | Histogram, waveform (0.4), zebra, clipping, false colour (0.4), peaking, grid, level, aspect guides, clock/battery, chrome mode | What is drawn on the viewfinder. |
| **Format** | Resolution, aspect ratio, frame rate, bitrate, codec, colour space, anti-flicker | Restart-level choices; disabled while recording. |
| **Audio** | Input source, gain, limiter, meter, stereo | 0.3 P1 / 0.4. |
| **System** | Screen-off recording, battery saver, storage, diagnostics, support, about | Power, data and support. |

**Tab strip:** horizontal, 44 dp tall, six equal-or-scrollable pills; selected pill uses the existing yellow accent, unselected uses `SECONDARY`. A thin underline or a raised pill is enough; do not add a second navigation bar. In portrait, allow horizontal scroll if six tabs do not fit; do not shrink labels below 12 sp.

**Content rules:**

- One `ScrollView` per tab, built lazily. Remember the scroll position per tab in a `SparseIntArray`; persist the last tab in `Settings`.
- Add a `sliderRow`: label, current value with units, slider, reset button, and an `A`/`M` toggle where relevant. Use it for ISO, shutter/angle, K/tint and focus.
- Keep the existing `switchRow`, `segmentRow`, `choiceList`, `actionRow` and `info` builders. They already match the iOS-style sheet.
- Restart-level rows stay visible but disabled while recording, with the existing footnote. Do not hide them; users need to know why the format cannot change.
- Deep-link the readout chips: tapping `RES`/`FPS` opens Format; tapping ISO/shutter/WB opens Camera; tapping the look pill opens Look. Long-press can keep the old cycle behaviour if users rely on it.
- Search across tabs is P2. Do not add it to 0.3.

**Portrait sheet:** `Gravity.BOTTOM`, full width, 88% max height, 22 dp top corners, drag handle, `Done` in the header. Tabs stay at the top of the sheet, content scrolls under them. Landscape keeps the right-side panel; the tab strip is vertical or horizontal depending on width, but the content and order are identical.

### 6.5 Gallery list polish

The gallery already has the right structure: day sections, grid/list, sort, month rail, info and an Apple Log preview LUT. Polish should improve scanability and batch work, not redesign it.

**List row:**

- 88–96 dp tall; 112×63 dp 16:9 thumbnail with 10 dp corner radius; duration pill at bottom-right.
- Title: one line, 14.5 sp semibold, ellipsized.
- Meta line 1: `duration · size` in 11.5 sp grey.
- Meta line 2 or badge: `4K30 · HEVC 10-bit · LOG` in 9.5 sp yellow/grey. Keep it to one badge plus one format token; do not turn the row into a spec sheet.
- Info button on the right, 32 dp, existing behaviour.
- Selected state: yellow 2 dp border, yellow check circle at top-left of the thumbnail, 8% yellow tint.

**Selection mode:**

- Long-press enters selection; the header title becomes `12 selected`; actions become Share, Delete, Select all, Done.
- Tap toggles selection; do not open the player while selecting.
- Back exits selection before leaving the gallery.
- Delete uses `MediaStore.createTrashRequest` (Android 11+) so the system can show a reversible trash confirmation. Fall back to `createDeleteRequest` on older versions.
- Preserve scroll position on rotation and after deletion; update day counts and the month rail.

**Grid:**

- 2 columns in portrait, 3–5 in landscape based on width; 16:9 cards; 10 dp gaps.
- Duration pill bottom-right; log/HDR badge top-left only if it does not collide with the info button; selection check top-left.
- Thumbnail placeholder uses the existing film icon; do not show a black rectangle while loading.

**Headers and filters:**

- Sticky day header with `Today`, `Yesterday`, full date, and clip count. Keep the current 16 sp semibold + small count.
- A filter chip row (All, Log, HDR, HEVC) is P1 for 0.4. Do not add a permanent row of three sort chips; the current compact sort menu is better.
- Empty state: "No recordings yet" with "Open camera"; permission state explains how to grant video access. No generic error text.

**Player:**

- Keep the Apple Log LUT toggle; generalise it to any LUT in 0.4.
- Add a fit/fill toggle and a loop toggle if they fit without crowding. Scrub-preview thumbnails are P2.
- Keep share, delete and open-with; add "Show in folder" only if a file manager intent is reliable.

**Performance:** the current `ListView` + thumbnail cache is adequate for 0.2. Before 0.4, run a 1,000-clip test. If scroll jank remains after fixing thumbnail cancellation, migrate to `RecyclerView`; do not migrate just for style.

## 7. Technical notes

### 7.1 Exposure math

- `shutterAngleDeg = exposureNs * 360 * fps / 1e9`.
- `exposureNs = shutterAngleDeg / 360 * 1e9 / fps`.
- Clamp exposure to `[SENSOR_INFO_EXPOSURE_TIME_RANGE.lower, min(upper, 1e9/fps)]`.
- Clamp ISO to `SENSOR_INFO_SENSITIVITY_RANGE`.
- In manual mode: `CONTROL_AE_MODE_OFF`, `SENSOR_EXPOSURE_TIME`, `SENSOR_SENSITIVITY`. Do not also set `CONTROL_AE_LOCK`; it is meaningless with AE off.
- In auto mode: keep the existing `AeController`. EV compensation uses `CONTROL_AE_EXPOSURE_COMPENSATION`; do not show an editable EV dial in full manual.
- 180° shutter is the default when `filmShutter` is on and manual angle is off. Manual angle overrides it.
- When switching 24 → 30 fps, keep the angle and recompute the speed; when the user edits speed, set the angle to `speed * fps * 360 / 1e9` for display.

### 7.2 White balance and tint

The current pipeline derives a neutral from `SENSOR_NEUTRAL_COLOR_POINT` or the inverse AWB gains (`Engine.neutralOf`) and uses it in `setFrameUniforms`. For manual WB:

1. Convert CCT and tint to a chromaticity:
   - CCT → xy on the Planckian locus (Kim et al. approximation) or the daylight locus for daylight CCTs.
   - Tint → a Duv offset perpendicular to the locus, typically ±0.03 for a ±100 UI range.
2. Convert xyY (Y = 1) to XYZ.
3. Convert XYZ to camera RGB with the inverse of the camera→XYZ matrix from the DNG `ColorMatrix`/`ForwardMatrix` used by `ColorMath`.
4. Normalise green to 1; the result is the manual neutral in the same convention as `neutralOf`.

Use the same neutral for the RAW shader and for the ISP preview. For the ISP preview, set `CONTROL_AWB_MODE_OFF`, `COLOR_CORRECTION_MODE_TRANSFORM_MATRIX` and `COLOR_CORRECTION_GAINS` to the green-normalised AWB gains that correspond to the neutral; for RAW, the shader override is enough. If the HAL ignores `COLOR_CORRECTION_GAINS`, the RAW viewfinder is still correct, but the ISP viewfinder will not follow; detect and show a note ("Preview does not reflect manual WB on this device") rather than lying.

Presets stay on `CONTROL_AWB_MODE_*` and display their nominal Kelvin. Flash 5500K is missing from the current list and should be added.

Test with a gray card under tungsten, daylight and mixed light; measure the Rec.709 RGB of the card after development; target ΔE < 3 with tint 0. Check that the recorded clip uses the same WB as the viewfinder.

### 7.3 Focus mapping

- `LENS_FOCUS_DISTANCE` is in dioptres; 0 is infinity; the maximum is `LENS_INFO_MINIMUM_FOCUS_DISTANCE`.
- Distance in metres = `1 / dioptres`. Below 0.05 dioptre, display `∞`; below 1 m, display centimetres; above 1 m, display metres with one decimal.
- Slider: linear in dioptres gives fine control at close focus, which is where it is needed. Add a fine-step mode (±0.01 dioptre) in 0.4.
- Switching AF → MF should capture the last AF position: read the latest `LENS_FOCUS_DISTANCE` from `TotalCaptureResult` and seed the slider. Do not jump to infinity.
- If `CONTROL_AF_MODE_OFF` is unavailable, grey out MF. Some fixed-focus lenses report no focus distance; show "Fixed focus" instead of a dead slider.

### 7.4 Peaking, zebra and clipping

All three are **preview-only**. The encoder path must not see them.

**Source:** the ISP YUV stream already used for the histogram (`Engine.onIspImage`/`publishReadout`). The default viewfinder is the ISP stream; the RAW "Live view" path also has an ISP stream for metadata. Use the ISP luma for monitoring in both cases so the overlays match what the user sees.

**Resolution:** downsample to 320×180 or 384×216. Compute a `byte[]` mask per overlay. Reuse the buffers; allocate nothing in the frame loop. If the CPU cost exceeds 2 ms, move the mask generation to a small GL pass or a native NEON kernel.

**Peaking:** high-pass luma with a 4-neighbour or Sobel kernel; threshold from sensitivity (low/medium/high); optionally require a minimum local contrast so noise does not sparkle. Draw the mask with a 2 dp coloured stroke in `CameraUi`. Colours: yellow (default), red, blue, white. Do not draw on the encoder surface.

**Zebra:** compute IRE from the limited-range luma: `ire = (Y - 16) / 219 * 100` for the Rec.709 preview. If the stream is full range, use `Y / 255 * 100`. For log previews, apply the same rule to the monitored image and document that the threshold is monitor-referred, not file-code-referred. Draw 45° stripes with a tiled `BitmapShader` clipped to the mask. Presets 70/80/90/95/100.

**Clipping:** solid magenta or red above the threshold, separate from zebra. A user may want zebra at 70 and clipping at 100 at the same time.

**Mapping:** the ISP crop is centred in the sensor (`Engine.ispRegX/Y/W/H`); the output picture is a different crop (`setup.cropX/Y/W/H`). Generate the mask in output-picture space, not ISP space, or the overlay will drift at different aspect ratios. `Engine` already knows both rectangles; pass a `MonitorFrame` with a `Bitmap` or an `int[]` mask plus the picture dimensions to `CameraUi`.

### 7.5 Portrait and rotation

- `SENSOR_ORIENTATION` describes how the sensor is mounted. The display rotation describes how the user holds the phone. The file needs an orientation hint derived from both and from the lens facing; a common starting point is `(sensorOrientation - displayRotation + 360) % 360`, but verify the sign convention on a device before trusting it, especially for the front camera.
- `MediaMuxer.setOrientationHint` writes the rotation into the MP4 track header; it does not rotate pixels. It must be called before `MediaMuxer.start()`. `Muxer` currently starts in `addTrack` when both tracks exist, so store the hint and apply it there.
- Test the same clip in the in-app player, Google Photos, VLC and Resolve. If any target ignores the hint, fall back to encoding portrait dimensions (for example 2160×3840) when the encoder supports it. Do not ship both paths without a capability check.
- Lock the orientation for the duration of a take. Changing sensor crop or rotation mid-clip is a data-corruption risk and makes EIS metadata inconsistent.
- Portrait preview: rotate UVs in the develop/warp shader and swap the fit dimensions in `Engine.fitViewport`; do not rotate the `SurfaceView`, because touch coordinates and overlay geometry become wrong.
- Front camera mirror: apply a horizontal flip in the preview and in the recorded path. A rotation hint cannot express a mirror.

### 7.6 Audio routing

- Enumerate `AudioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)` at record start (and on device add/remove). Build a stable list: built-in mic, wired headset, USB-C, Bluetooth SCO, BLE headset.
- Store the selected device id, not the display name. Resolve it again at record start; a disconnected device must fall back to built-in with a toast, not silence.
- `AudioRecord.setPreferredDevice(AudioDeviceInfo)` before `startRecording()`. After start, compare `getRoutedDevice()` with the requested device; log both.
- Do not call `AudioManager.setCommunicationDevice` for media capture; it changes the global communication route and needs `MODIFY_AUDIO_SETTINGS`. `setPreferredDevice` is the narrow API.
- Gain: apply a linear gain to the PCM before the AAC encoder; implement a soft limiter (look-ahead or simple tanh/soft-knee) so +12 dB does not hard-clip. Meter after gain, before encoding.
- Bluetooth: SCO is typically 8/16 kHz mono and sounds like a call; BLE Audio may be stereo but device support is uneven. Label Bluetooth "Experimental" and keep USB-C as the recommended wireless path. Do not promise broadcast-quality wireless.
- Keep the 48 kHz stereo AAC 256 kbps track unless a source is mono; MediaCodec can encode mono, but a consistent stereo track is simpler for the muxer and players.

### 7.7 LUTs

- Parse `.cube`: `LUT_3D_SIZE` 17/33/65, `LUT_1D_SIZE` 1024/4096, `DOMAIN_MIN/MAX`, comments, blank lines. Reject unsupported sizes and malformed rows with a line number.
- Store imported LUTs in app-private storage with a display name, size, hash and import date. Do not bundle Apple LUTs or any third-party LUT without a licence.
- Viewfinder: apply the LUT after the log decode and before the display transform; a 3D texture (or a 2D strip for 1D LUTs) plus an intensity mix. Keep the Rec.709 monitor look available independently.
- Gallery: `LutVideoView` already has a GL path for the Apple Log LUT; generalise it to the LUT library. Keep the toggle and intensity in the player.
- Recorded file: no LUT by default. Burn-in only with an explicit "Record LUT" switch and a persistent warning. Sidecar records the LUT name and hash, not the LUT data.
- Performance: a 33³ 3D texture is 143 KB; sampling it per pixel is cheap. Test on the oldest Tier-A GPU.

### 7.8 Settings migration

Add `schema` as the first key. For 0.3:

- `manualIso` index → the actual ISO value (100, 200, 400, 800, 1600, 3200).
- `manualShutter` index → the actual nanoseconds.
- `wb` index → the preset id; keep the same order and append Flash at the end so old indices do not shift.
- `manualFocus` index → dioptres (0, 0.5, 1, 2; Auto keeps AF).
- New booleans default off except `clockOverlay` and `batteryOverlay` (on), `chromeMode` (AUTO), `histogram` (on, as today), `peaking` (off), `zebra` (off), `clipping` (off).
- Write the new values and the schema in one `apply()`; do not read a half-migrated state on the next launch.
- Test upgrade from the last public 0.2 build, downgrade to 0.2 (unknown keys ignored), and a clean install.

Do not use `SharedPreferences` type changes on an existing key. Add a new key (`isoValue`) and leave the old key for migration only; remove it after two minor releases.

## 8. Test plan

### 8.1 Devices

At minimum:

- One Snapdragon 8 Gen 2 or newer Tier-A device with a mature RAW HAL.
- One newer Snapdragon device with a different OEM camera stack.
- One older Tier-B device that only reaches 1080p or H.264.
- One device with a USB-C audio path and one Bluetooth headset.
- A device with a display cutout in portrait and a device without.

Record the exact model, Android build, camera HAL version and encoder name in the test report. Do not promote a device to Tier A from a single short clip.

### 8.2 Scenarios

The pass conditions below are engineering targets, not measured benchmarks. A target is only claimed as met when a named device result is attached.

| Area | Test | Pass condition |
|---|---|---|
| Exposure | ISO min/mid/max; shutter 1/24, 1/48, 1/120, 1/1000; 24/30 fps; switch Auto/Manual; record/stop | Readout matches the request; no exposure jump at record start; clip matches the viewfinder within 1/6 stop. |
| WB | Gray card at 3200/5600/6500 K, tint −50/0/+50, tungsten and daylight; RAW and ISP viewfinder | Neutral within ΔE 3; no green/magenta cast; record uses the same WB. |
| Focus | 0.5/1/2 m and infinity; AF→MF; peaking low/medium/high | Chart is sharp at the marked distance; peaking highlights only in-focus edges; no hunting. |
| Zebra/clipping | White card and sky at 70/80/90/95/100 IRE; Rec.709 and log | Stripes appear only above the threshold; recorded file has no overlay; histogram agrees. |
| Portrait | Rotate idle and while recording; portrait and landscape clips; front camera mirror | UI reflows; take orientation is locked; clips play upright in four players; mirror setting is consistent. |
| Chrome | FULL/AUTO/MINIMAL; two-finger tap; tap to restore; record/stop | Stop is always reachable; restoring tap does not focus; settings force FULL. |
| Audio | Built-in, USB-C, Bluetooth; unplug mid-take; gain −24/0/+12; 60-minute take | Selected source records; fallback is audible and reported; no clipping at +12 with limiter; drift under one frame. |
| Format | 4K30, 1080p60, H.264 fallback, HLG; thermal soak | No silent frame-rate change; file plays; HLG metadata survives; device stays below the thermal stop. |
| Settings | Upgrade from 0.2; downgrade; clean install; change every tab | No reset; new defaults documented; no crash; last tab restored. |
| Gallery | 1,000 clips; selection; batch share/trash; rotation | Scrolls without jank; selection survives rotation; trash is reversible; counts update. |
| Stability | 30-minute 4K30 with EIS and NR; storage full; low battery; camera restart | No data loss; file is playable or clearly reported as damaged; drop rate under 0.1%. |

### 8.3 Release evidence

Every P0 item needs a device result, not just a code review. Attach:

- the diagnostic log,
- a sample clip for exposure/WB/focus/portrait,
- a screenshot of the overlay for zebra/peaking,
- a playback result from at least two external players for portrait/HLG,
- the upgrade test result with the old and new settings.

## 9. Open decisions

1. **Does 0.3 stay "Latitude" or split?** This proposal adds P0 controls to a release originally described as stability-only. Confirm the scope change before branching. If not, move the P0 set to 0.4 and keep 0.3 as the stability release.
2. **Portrait recording path:** rotation hint or portrait-dimension encode? Decide after testing the four target players. The hint is cheaper; the encode is more compatible.
3. **Tint units:** expose a simple −100..+100 green/magenta control or a Duv value? Recommend the simple control in the UI, Duv in the sidecar.
4. **Bluetooth audio:** mark it experimental in 0.3/0.4, or leave it out until a low-latency path is proven? USB-C should be the supported wireless path.
5. **60 fps priority:** 1080p60 first is the recommendation. 4K60 only after the 30-minute soak; do not promise it in release notes before the test.
6. **LUT scope:** `.cube` 1D/3D only, or also `.vlt`/`.3dl`? Recommend `.cube` only for 0.4; add formats when a user asks and a parser can be tested.
7. **Gallery migration:** keep `ListView` through 0.4 unless the 1,000-clip test proves it is the bottleneck. A `RecyclerView` rewrite is not a feature.
8. **Apple Log 2:** add as a P2 profile only if the published curve and gamut are stable; do not block 0.4 on it.
9. **Naming 0.4:** "Reversal" is a working title from the reserved list. Confirm at scope freeze; do not announce it early.
10. **Audio gain placement:** digital gain before the encoder is simple but cannot recover a clipped microphone. Prefer a hardware/USB gain stage where the device exposes one; document the difference.

## Appendix: sources and honesty

Final Cut Camera 2.4 User Guide, Apple Support (fetched 5 December 2026):

- Welcome: <https://support.apple.com/en-euro/guide/final-cut-camera/welcome/2.4/ios>
- What's new: <https://support.apple.com/en-euro/guide/final-cut-camera/devcdf1936e9/2.4/ios/26.6>
- At a glance: <https://support.apple.com/en-euro/guide/final-cut-camera/dev154067693/2.4/ios/26.6>
- Adjust exposure and white balance: <https://support.apple.com/en-euro/guide/final-cut-camera/deve37e999e1/2.4/ios/26.6>
- Adjust zoom and focus: <https://support.apple.com/en-euro/guide/final-cut-camera/dev35227411d/2.4/ios/26.6>
- Set timecode and genlock: <https://support.apple.com/en-euro/guide/final-cut-camera/devdbb68a124/2.4/ios/26.6>
- Set screen lock and stabilization: <https://support.apple.com/en-euro/guide/final-cut-camera/dev58164f223/2.4/ios/26.6>
- Use the front-facing camera: <https://support.apple.com/en-euro/guide/final-cut-camera/dev4462490fc/2.4/ios/26.6>
- Use onscreen camera guides: <https://support.apple.com/en-euro/guide/final-cut-camera/dev0a969eb0b/2.4/ios/26.6>
- Use video scopes and overlays: <https://support.apple.com/en-euro/guide/final-cut-camera/deva751720e2/2.4/ios/26.6>
- Change audio recording settings: <https://support.apple.com/en-euro/guide/final-cut-camera/dev3a50d49e2/2.4/ios/26.6>
- Set the video format: <https://support.apple.com/en-euro/guide/final-cut-camera/dev14d309a3f/2.4/ios/26.6>
- Record video: <https://support.apple.com/en-euro/guide/final-cut-camera/dev6b8c9521d/2.4/ios/26.6>
- Play back videos: <https://support.apple.com/en-euro/guide/final-cut-camera/dev7c08e7d1c/2.4/ios/26.6>
- Use an external display: <https://support.apple.com/en-euro/guide/final-cut-camera/dev23e411c78/2.4/ios/26.6>

The German guide entry point supplied with the request is <https://support.apple.com/de-de/guide/final-cut-camera/welcome/2.4/ios>.

ProCam facts were read from the source tree at commit `e3149b8` and the documents in `docs/`, especially `FUTURE.md`, `RELEASES.md` and `ISSUES.md`. The working-tree addendum observations are from uncommitted files at audit time and are not part of commit `e3149b8`. No device testing was performed for this document. Statuses describe the source tree, not a measured build. Performance targets are budgets, not claims.

Final Cut, Final Cut Pro, ProRes, Apple Log, iPhone and iPad are trademarks of Apple Inc. Snapdragon is a trademark of Qualcomm. Other product names belong to their respective owners. References are descriptive, not an endorsement or a claim of partnership.
