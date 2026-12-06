# ProCam website

Static GitHub Pages site for ProCam: plain HTML, CSS, and vanilla JavaScript.
No build step, no framework, and zero external requests (fonts are self-hosted
under `assets/fonts/`).

## Publish on GitHub Pages

Create `.github/workflows/pages.yml` once with this workflow:

```yaml
name: Pages

on:
  push:
    branches: ['main']
    paths:
      - 'site/**'
      - '.github/workflows/pages.yml'
  workflow_dispatch:

permissions:
  contents: read
  pages: write
  id-token: write

concurrency:
  group: pages
  cancel-in-progress: false

jobs:
  deploy:
    name: Deploy site
    runs-on: ubuntu-latest
    timeout-minutes: 10
    environment:
      name: github-pages
      url: ${{ steps.deployment.outputs.page_url }}
    steps:
      - name: Checkout
        uses: actions/checkout@v4
      - name: Set up Pages
        uses: actions/configure-pages@v5
        with:
          enablement: true
      - name: Upload site artifact
        uses: actions/upload-pages-artifact@v3
        with:
          path: site
      - name: Deploy to GitHub Pages
        id: deployment
        uses: actions/deploy-pages@v4
```

Then:

1. Merge `site/` to `main`.
2. In the repository, go to **Settings > Pages > Build and deployment > Source: GitHub Actions**.
3. The site publishes at `https://oskar26.github.io/procam/` and redeploys whenever `site/` changes on `main`.

## Preview locally

```bash
python3 -m http.server 8000 --directory site
# open http://localhost:8000
```

## Files

| File | Purpose |
|---|---|
| `index.html` | Single-page product site. All technical facts are synced to `app/src/main/java/dev/procam/proto/`. |
| `fonts.css` | `@font-face` declarations pointing to local WOFF2 files in `assets/fonts/`. |
| `styles.css` | OKLCH-calibrated darkroom charcoal palette anchored to `icon.svg`, single accent, responsive breakpoints. |
| `script.js` | Mobile `<dialog>` drawer, active nav observer, `ColorSpaces.java` transfer curve plotter, screenshot viewer with `<dialog>` lightbox, `Settings.java` bitrate/storage estimator, and clipboard copy. |
| `assets/fonts/` | Self-hosted `Instrument Sans` (variable) and `IBM Plex Mono` (400/500) WOFF2 subsets, SIL OFL 1.1. |
| `assets/screenshots/` | Web-optimised copies (1440x654 JPEG) of `docs/screenshots/`. |
| `assets/icon.svg`, `assets/apple-touch-icon.png` | App icon assets copied from `docs/`. |

## Credits and licenses

- Fonts: **Instrument Sans** and **IBM Plex Mono** (SIL Open Font License 1.1, license files included in `assets/fonts/`).
- UI icons: **Phosphor Icons** regular paths (MIT License).

## Updating version or screenshots

- Replace files in `assets/screenshots/` at 1440x654 JPEG (and keep `docs/screenshots/` in sync).
- When `versionName` or `versionCode` changes in `app/build.gradle`, update `index.html` (JSON-LD metadata, hero compatibility strip, known limitations summary, and Install panel).
- When curves change in `ColorSpaces.java` or sizing/bitrate constants change in `Settings.java` / `DeviceSetup.java`, update the matching formulas in `script.js`.
