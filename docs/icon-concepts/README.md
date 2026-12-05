# ProCam — six icon directions

Six concepts for the app icon, all pure SVG (1024 px, text converted to outlines,
no font or bitmap dependency). Each folder has the master SVG, `icon-1024.png`,
`icon-512.png`, launcher PNGs for API < 26 (`mipmap-*`) and adaptive-icon
background art (`drawable-*`).

`overview.png` shows all six at 420 px, 96 px and 48 px.

| | Concept | Motif | Texture | App features on the icon |
|---|---|---|---|---|
| **A** | `a-filmklappe` · Filmklappe | Clapperboard, clap sticks snapped shut | Leather with stitching, chalk lettering | SCENE 12 / TAKE 03 / LENS 35, REC lamp, log-graded film frame, `RAW · 10-BIT` |
| **B** | `b-gegenlicht` · Gegenlicht | Operator with a shoulder rig against a sunset | Graded sky, film grain, rim light | Full HUD: REC, `4K · 24`, `LOG`, 2.39:1 guides, focus brackets, level |
| **C** | `c-tally` · Tally-Lampe | Glowing REC lamp set into a lens barrel | Machined chrome, knurling, engraved text | REC, timecode, `PROCAM` and `RAW · 10-BIT HEVC · 24 FPS` engraved on the barrel |
| **D** | `d-scope` · Scope | Waveform monitor and histogram | Dark glass panel, woven ground | Live frame, waveform, histogram, `4K · 24P · 180°`, focus box, clip warning |
| **E** | `e-filmrolle` · Filmrolle | Film reel, spool face on | Machined aluminium, warm film wound on it | 4-spoke reel, film leaving the frame, `35 MM · 10-BIT` engraved on the flange |
| **F** | `f-farbraum` · Farbraum | Colour ring of the 14 log profiles | Machined ring, woven ground | All 14 real profiles (LogC3, S-Log3, V-Log, …), gamut triangle, index mark |

## How they differ

- **Story first (A, B):** the icon shows the act of filmmaking — a clapperboard, a
  person with a camera. Warmest, most human, least "app-like".
- **Object first (C, E):** one physical piece of film equipment, calm and bold.
  C is the strongest at 48 px (a red lamp reads instantly); E is the most elegant.
- **Interface first (D, F):** the professional tools of the app itself. D is the
  most "software", F the most colourful and the only one that shows the log profiles.

All six use the app's accent yellow `#FFD60A` and the same dark plate, so they sit
together as a family — the final choice can be swapped without redoing the
launcher densities.
