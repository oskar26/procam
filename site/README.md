# ProCam website

Static site for ProCam — plain HTML, CSS and a little vanilla JS. No build step,
no framework, no dependencies beyond the Inter / IBM Plex Mono webfonts
(system-font fallbacks are in place if fonts fail to load).

## Publish on GitHub Pages

The site is deployed by a GitHub Actions workflow. Create
`.github/workflows/pages.yml` once with this content
(**Add file → Create new file** in the GitHub web UI, or commit it locally):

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
2. In the repository: **Settings → Pages → Build and deployment → Source: GitHub Actions**.
3. Done — the site goes live at `https://oskar26.github.io/procam/`.
   Every later push to `main` that touches `site/` redeploys it automatically.

## Preview locally

```bash
python3 -m http.server 8000 --directory site
# open http://localhost:8000
```

## Layout

| File | Purpose |
|---|---|
| `index.html` | The whole page. Copy is kept factual and close to the main README. |
| `styles.css` | Palette and type follow the app: charcoal plate, aperture yellow, mono readouts. |
| `script.js` | Screenshot viewer only (thumbnails, prev/next, arrow keys). Works without JS, just without switching. |
| `assets/screenshots/` | Web-optimised copies (1440px, JPEG q82) of the screenshots in `docs/screenshots/`. |
| `assets/icon.svg`, `assets/apple-touch-icon.png` | App icon, copied from `docs/`. |

## Updating screenshots or the version

- Replace a file in `assets/screenshots/` with a fresh capture of the same name,
  resized to 1440px wide, JPEG quality ~82 (keeps the page under ~1 MB).
- Keep `docs/screenshots/` (used by the README) in sync when you recapture.
- When the version changes, update the three spots that name it:
  the header pill and hero eyebrow in `index.html`, and the footer line.
  The current build is `0.3.0-beta` “Latitude” (see `app/build.gradle`).
