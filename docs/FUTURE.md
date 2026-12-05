# ProCam roadmap

> ProCam is not a smaller Motion Cam Pro. The thesis is different: RAW development belongs in the app, not in a folder full of sensor frames.

Motion Cam Pro proved that RAW video on Android is a real workflow, not a hobby experiment. ProCam takes the next step in a different direction: Camera2 delivers RAW frames, the GPU develops each frame, and MediaCodec writes 10-bit HEVC. The result is a finished file you can play, share and edit without a desktop RAW pipeline.

This document describes direction and limits, not a calendar. The order matters more than dates. A feature that is not stable moves to the next release; it does not ship on schedule.

## Where 0.2 leaves ProCam

`0.2.0-beta "Push"` is a performance, stability and workflow release. It is still beta.

What is now in place:

- Recording starts without paying the encoder start-up cost on the record tap. The encoder is prewarmed while framing, and in normal mode the RAW pipeline is built before the first recording frame.
- Clips no longer open with a dark first second. With the default viewfinder, recording continues from the exposure it is already using instead of resetting the AE controller.
- Long takes can continue with the screen off or the app in the background, through a foreground service and wake lock.
- Battery saver reduces preview work without silently changing the recording frame rate.
- The in-app gallery has day sections, grid/list views, newest/oldest/largest sorting, a month rail with haptics, an info panel and an Apple Log preview LUT.
- Manual exposure, white balance presets, focus distance presets, lens presets and noise-reduction levels are available next to the automatic modes.
- A disconnected camera session is reopened instead of leaving a dead viewfinder.

What is still weak:

- Monitoring is shallow: histogram, focus box, grid and level, but no peaking, zebras, false colour or waveform.
- Manual control is stepped, not continuous. There is no Kelvin/tint control and no focus assist.
- Audio is a fixed stereo AAC track with no gain, monitoring or input selection.
- There is no metadata sidecar, no general LUT import and no professional codec.
- Data safety is incomplete: no reserved storage before a take, and no crash-safe MP4 repair after a process kill.
- Device coverage is narrow, and the test matrix is small.
- The gallery is new; large libraries and 10-bit playback need more device testing.

That list is the roadmap in plain language.

## Positioning against Motion Cam Pro

Motion Cam Pro is the reference, not the enemy. It is a mature commercial app that treats RAW video as a production workflow. ProCam is a free, GPL-licensed app that treats RAW development as an in-app render path. Both are valid answers to different problems.

The comparison below is a positioning aid, not a feature-parity claim or buying advice. It reflects public descriptions and ProCam's source as of December 2026. Motion Cam Pro is actively developed; details can change.

| Area | Motion Cam Pro | ProCam 0.2.0-beta | Reading |
|---|---|---|---|
| **Licence and price** | Commercial, closed source | GPL-3.0, free | ProCam is open and free. Motion Cam funds development by selling the app. |
| **Capture model** | RAW video and RAW photo workflows built around sensor data, including RAW sequences | RAW → GPU → HEVC Main10 in one process; no RAW sequence | Motion Cam preserves more post latitude; ProCam removes the desktop step and the storage cost. |
| **Colour** | Public description lists ACES, DCP profiles and LUT workflows | 14 log profiles with their gamuts, DNG colour matrices, Apple Log preview LUT; no general LUT or DCP import | Motion Cam is deeper in colour management. ProCam ships more ready-made log looks. |
| **Monitoring** | Richer monitoring and exposure tools in the public description | Histogram, focus box, grid, level | Clear gap. Monitoring is a later phase, not a 0.2 promise. |
| **Codecs** | Broader codec set in the public description | HEVC Main10, H.264 8-bit | ProCam is deliberately narrow and hardware-friendly. |
| **Stabilization** | Gyro metadata for post-production stabilization | In-app gyro EIS with look-ahead, rolling-shutter correction and OIS compensation | Different strengths: ProCam finishes the clip in-app; Motion Cam leaves more choice for post. |
| **Workflow** | Desktop tools and a managed video workflow | Standard MP4 plus an in-app gallery; no sidecar yet | Motion Cam is more mature for post. ProCam is simpler for a finished file. |
| **UI** | Dense professional interface | Clean viewfinder, one-hand controls, readouts in a bottom bar | ProCam is more approachable; Motion Cam exposes more at once. |
| **Devices** | Broader device base and a longer track record | Snapdragon 8 Gen 2-class and newer, small beta matrix | Clear gap in coverage and maturity. |
| **Storage** | RAW sequences are large | HEVC 10-bit is compact | ProCam is easier on storage and cards. |
| **Maturity** | Years on the market | 0.2.0-beta | ProCam is still a beta. Do not mistake a roadmap for a shipped feature. |

The honest summary: Motion Cam Pro is the more mature tool for controlled RAW acquisition and post-production. ProCam is the more open and accessible route to a finished 10-bit image without a RAW sequence, a licence fee or a desktop step. The gap is not the RAW development; ProCam has that. The gap is the professional edge: monitoring, audio, metadata, codecs, device coverage and crash safety.

We use Motion Cam Pro as a reference for the problems a RAW workflow must solve, not as a feature list to clone. We do not copy its code, UI, assets, LUTs, profiles, branding or paid feature set. Where it uses a proprietary pipeline, ProCam uses open standards: MP4/HEVC now, an open JSON sidecar and `.cube` LUTs later. Similar capabilities may appear in both apps, but ProCam's implementation is independent and GPL-3.0.

## What stays free and open

These are commitments, not aspirations:

- **GPL-3.0.** The source stays open. Improvements that are distributed must remain open under the same licence.
- **No paywall.** Every core camera feature is available in the free app. There is no "pro" tier, no subscription, no feature unlock and no trial timer.
- **No ads, telemetry or account.** ProCam does not require an account, does not upload footage and does not collect analytics. Diagnostic logs are exported by the user, not sent automatically.
- **No cloud requirement.** Recordings are local. Optional backup, if it ever ships, is opt-in and not a condition for using the camera.
- **No proprietary mandatory libraries.** A GPL app must not require a closed-source library to function. Optional export paths with licensing constraints will be documented as such, not hidden in the core.
- **No closed plugins.** Extensions must be auditable and GPL-compatible.
- **Funding without exclusivity.** Donations, device donations and paid support for teams are welcome. Selling exclusive features is not.
- **Forks are allowed.** The code is GPL. Forks must use their own name and icon; the ProCam name and mark stay with the project.

The roadmap applies to the free app. There is no paid roadmap behind it.

## Non-goals

| Non-goal | Reason |
|---|---|
| Subscription, ads or data sales | Contradicts the open-source promise and the "free" claim. |
| Cloud lock-in | Footage belongs to the user. Backup is optional or absent. |
| A full non-linear editor | ProCam is a camera, not an edit suite. |
| Generative content, beauty filters, sky replacement | ProCam improves the signal; it does not invent frames. |
| Support for every SoC | MediaTek and Exynos have different RAW and GPU paths. Focus stays on Snapdragon. |
| 8K as a marketing number | 8K only when the pipeline is stable and the hardware really delivers it. |
| Closed plugins | Extensions must remain auditable and GPL-compatible. |
| CinemaDNG as the default | It would abandon the integrated-development thesis. An optional export remains possible. |
| Copying Motion Cam Pro | No cloned UI, assets, proprietary profiles or paid features. We compete on openness and workflow, not imitation. |

A narrow goal is the condition for doing one thing well.

## Near term: 0.2.x patches

The `0.2.x` line hardens Push. Under the release policy, a PATCH may not add a new option. If a fix needs a setting, it waits for 0.3.

| Area | Work | Done when |
|---|---|---|
| **Crashes and regressions** | Triage reports from 0.2, fix reproducible crashes, gallery and permission edge cases, lens enumeration failures | No open data-loss or recording-blocking issue on a supported device |
| **Background recording** | Test foreground-service behaviour across OEM battery policies; make the notification and stop path predictable | A 30-minute screen-off take survives on at least one Tier-A device per vendor family |
| **Reconnect** | If the camera dies mid-take, stop cleanly and preserve what has been written instead of leaving an unplayable file | A camera service restart does not lose the whole clip |
| **Storage safety** | Check free space before a take, stop gracefully instead of failing mid-frame, verify the final file | No data loss when storage runs out |
| **Audio sync** | Measure drift over a long take; fix start offsets and timestamp gaps | Audio stays within one frame over 60 minutes |
| **Gallery** | Large-library scans, thumbnail memory, 10-bit HEVC playback on devices with limited decoders | A large library opens and scrolls without jank or running out of memory |
| **Diagnostics** | Keep start times, frame drops, encoder queue, thermal state, battery and storage in the diagnostic log | A bug report can be triaged from the log alone |
| **Device matrix** | Collect reports, promote devices from Tier C to B/A only after a soak | Matrix reflects tested devices, not marketing data |

The 0.2.x line is not the place for new camera features. Stability first is not a slogan; it is the release rule.

## Next: 0.3.0-beta "Latitude"

Latitude is about tolerance: devices, storage, thermals and audio that behave badly, and a camera that keeps its footing anyway.

### Work

- **Device coverage.** Tier-A/B/C matrix, per-device notes, encoder fallbacks and clearer capability reporting. A device that cannot do 4K30 HEVC Main10 should say so before the take, not fail during it.
- **Encoder and format fallbacks.** HEVC Main10 → H.264 8-bit already exists as a capability fallback. Add runtime fallback when a codec advertises support but fails to configure or encode, with a clear message and a safe restart.
- **Storage-full path.** Reserve space before recording, stop cleanly when the reserve is reached, finalize the file and tell the user what happened.
- **Camera restart safety.** A camera service restart, thermal shutdown or OEM kill should end the take cleanly and leave a playable file whenever the muxer can still finalize.
- **Audio sync.** A repeatable 60-minute test, timestamp checks and drift correction. No silent lip-sync drift.
- **Settings migration.** Upgrade and downgrade paths from 0.1 and 0.2, with defaults for new keys and no reset of existing choices.
- **Gallery robustness.** 10-bit playback, large libraries, scoped storage, missing volumes and files that disappear while the gallery is open.
- **Diagnostics.** Start times, frame drops, encoder queue depth, thermal status, battery and free space in one export. No personal data.
- **Thermal behaviour.** Preview throttling, a visible warning and a clean stop before the device kills the camera. The recording frame rate is never changed silently.

### Exit criteria

- 30 minutes of 4K30, HEVC 10-bit, EIS and NR on, with no dropped recording frames on Tier A. A hard limit of 0.1 percent is acceptable only if the cause is understood and logged.
- No data loss on full storage or low battery. The file is playable or clearly reported as damaged.
- Audio drift under one frame per 60 minutes.
- Clean install and upgrade from the last public build tested on a real device.
- Crash-free sessions above 99.5 percent on Tier A (target, not a claim).
- Device matrix published with tested limits, not guessed ones.

## Longer term

| Release | Name | Theme | Main ideas |
|---|---|---|---|
| `1.0.0` | **16mm** | First stable series | Repeatable manual control (finer ISO/shutter steps, Kelvin/tint), monitoring basics (peaking, zebras), settings migration, Tier-A sign-off. 1.0 is a stability claim, not a feature dump. |
| `1.1.0` | **Tungsten** | Colour, optics, metadata | Colour presets, per-lens calibration, smoother lens transitions, an open JSON metadata sidecar (lens, exposure, WB, log profile, gyro, timecode). |
| `1.2.0` | **Fine Grain** | Image quality | Noise reduction v2 with separate luma/chroma control, motion masks, better grain, highlight recovery, 10-bit pipeline fixes, 4K60 where sensor and HAL really provide it. |
| `2.0.0` | **35mm** | Formats and pipeline | LUT management, ProRes/AV1 path where technically and legally possible, external monitoring, SSD/USB recording, Resolve-friendly metadata. |
| `3.0.0` | **65mm** | Large format and ecosystem | 8K/120 where hardware allows, multicam, optional encrypted backup, a GPL-compatible plugin SDK, computational-imaging research. |

### What the later releases mean in practice

- **LUTs.** `.cube` import, preview, intensity and a library. LUTs are preview tools, never destructive. Burn-in only on explicit request. A LUT name and hash belong in the sidecar.
- **Codecs.** ProRes is not an Android standard and is rarely hardware-accelerated. Realistic paths are an export or proxy after recording, an external recorder, or a licensed encoder. AV1 only if MediaCodec reports a hardware encoder; software AV1 at 4K30 is neither fast nor cool enough.
- **Monitoring.** Peaking, zebras, false colour and waveform on demand, not permanently on screen. The viewfinder stays clean by default.
- **Metadata.** An open JSON sidecar that other tools can read without a ProCam database. Sidecar support is more valuable than another preset.
- **SSD/USB.** Storage Access Framework, exFAT, preallocated files, write buffering and verification after stop. Bandwidth is not the hard part; power, scoped storage and reliability are.
- **Multicam.** Only where Camera2 allows concurrent streams. In practice that is often YUV, not RAW. Files need a shared start point, timecode or audio sync.
- **External monitoring.** USB-C DisplayPort, HDMI and UVC capture are OEM-dependent. A clean feed is not guaranteed on phones; the app can only expose what the platform allows.
- **8K and 120 fps.** Only where sensor and HAL deliver real frames. No interpolation as a substitute for capture. 8K is a storage, thermal and pipeline problem before it is a marketing problem.
- **Plugins.** LUT and preset packages, automation intents and a documented sidecar schema first. A signed, auditable, GPL-compatible plugin API much later. No arbitrary native plugins.

### Research bets

- **AI denoise.** A small temporal model on the NPU, offline, with a model card. The classical noise-reduction path stays available as "Clean RAW" so users can compare. No cloud and no hidden processing.
- **HDR merge.** Multiple exposures or dual-exposure RAW where the sensor allows it, with motion-aware merging and no ghosting. Not a single-frame shadow lift presented as HDR.
- **Computational RAW.** Multi-frame denoise, super-resolution, lens-shading correction and better demosaicing. A reference frame remains available so purists can keep the untreated path.
- **HDR output.** BT.2020, 10-bit, HDR10 and HLG. Dolby Vision only with a licence and a complete chain, not as a label.
- **Research process.** Benchmarks, datasets, reproducible results and negative results too. Partnerships are welcome if the results stay open.

Every research feature must be opt-in, documented and visible in the UI. "RAW" must not become a word that means everything.

## Limits and risks

| Risk | Effect | Response |
|---|---|---|
| Vendor HALs | RAW exists but not at the requested size or frame rate; lenses behave differently | Capability checks, fallbacks, device matrix, honest error messages |
| Thermals | A phone without a fan throttles after minutes | Preview throttling, warnings, clean stop; never silent recording fps changes |
| MediaMuxer crash safety | A process kill can leave an unplayable MP4 | Clean stop now; repair and reserved-space work later |
| Test devices | A broad matrix costs money and time | Community device reports, device fund, Tier-A focus |
| Maintainer capacity | Reviews and releases stall | Documented roles, two release-capable maintainers, small scope |
| Licensing | ProRes, Dolby Vision and some monitoring protocols are not free | Optional paths only; no proprietary mandatory dependency in the GPL core |
| Feature creep | The camera becomes a menu | Non-goals, progressive disclosure, roadmap review |
| AI hype | False expectations and flicker | Measurable goals, opt-in, no generative content |

The limits are thermal, HAL and time, not the idea. A camera that cannot hold 30 minutes of 4K30 does not need LUTs. A camera without repeatable controls does not need 8K. That is why the order is stability, control, ecosystem, research.

## How to help

- **Report device behaviour.** Use Settings → Support → Copy Diagnostic Log and open an issue with the phone model, Android version and what failed.
- **Test a long take.** A 30-minute 4K30 clip on a supported phone is more useful than a screenshot.
- **Donate a device.** A test device is more valuable than an advertising budget.
- **Contribute code or docs.** Small, focused pull requests with a clear test are welcome. The licence is GPL-3.0 and contributions stay under it.

## Appendix: sources and honesty

- ProCam facts come from the README and the source tree at commit `2243967`, December 5, 2026, plus the uncommitted 0.2 work described in the release notes.
- Motion Cam Pro facts are taken from its public store description and changelog as summarized in the previous roadmap (December 2026). They were not re-audited or benchmarked for this revision. Motion Cam Pro is actively developed; features and pricing can change.
- Performance statements in this document are targets and budgets, not measurements. No benchmark number is claimed unless it was measured on a named device and published with the release.
- Hardware statements are platform capabilities. Whether a specific phone delivers a format is decided by its sensor, HAL and firmware, not by the SoC datasheet.
- Product names and trademarks (Motion Cam Pro, Snapdragon, Kodak and others) belong to their respective owners. Mention is descriptive, not an endorsement.
- Legal statements are not legal advice. Licence and trademark questions are checked before a release.
