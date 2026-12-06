# ProCam website

The English project site lives in this folder and is plain static HTML, CSS and
JavaScript. There is no build step: GitHub Pages serves `docs/` as it is.

| File | What it is |
|---|---|
| `index.html` | The landing page |
| `assets/site.css` | All styles, tokens first |
| `assets/site.js` | Scroll reveal and the light header over the closing section |
| `assets/fonts/` | Self-hosted Instrument Sans, Instrument Serif and Geist Mono (SIL OFL) |
| `assets/screens/` | Optimized copies of the screenshots (full size and a 900 px phone variant) |
| `assets/og.jpg` | Social preview card (1200 × 630) |
| `404.html` | Not-found page |
| `robots.txt`, `sitemap.xml` | Crawler hints |

The original screenshots stay in `docs/screenshots/` and are still used by the
README. The site only reads from `docs/assets/`, so the two sets can evolve
independently.

## Publish it

1. Push this branch to `main`.
2. In the repository: **Settings → Pages → Build and deployment**.
3. Set **Source** to *Deploy from a branch*, branch `main`, folder `/docs`.
4. Save. The site appears at <https://oskar26.github.io/procam/> after a minute or two.

### Optional: GitHub Actions deployment

`docs/ci/site.yml` deploys on every push that touches `docs/`. It cannot be
installed from an agent session because the token is not allowed to create
workflow files under `.github/workflows/`. To use it, copy the file to
`.github/workflows/site.yml`, push manually, then set **Source** to
*GitHub Actions*. Either route works; use one, not both.

## Editing notes

- Text is intentionally plain English and stays close to the README; keep the
  two in sync when a feature changes.
- Colours are defined once at the top of `site.css` under `:root`. The yellow is
  the app icon's `#f4c000`.
- Screenshots are centered on the app's own UI: keep the frames, the side rail
  and the bottom readout bar visible. Do not crop them to the video area.
- Font licences are in `assets/fonts/` as `OFL-*.txt`; keep them with the files.

## Local preview

```bash
python3 -m http.server --directory docs 8000
# open http://localhost:8000/
```

Opening `docs/index.html` directly with `file://` also works, but the web fonts
and the scroll effects are more reliable over HTTP.
