#!/usr/bin/env node
/**
 * Draws the ProCam icon and exports every Android asset from it.
 *
 *   npm install @resvg/resvg-js
 *   node tools/make-icon.js
 *
 * docs/icon.svg is the master: a six-blade aperture with light coming through the
 * opening, in the app's warm film palette with a cool teal rim. From the same
 * geometry it writes docs/icon.png (512), the adaptive background art for every
 * density (ic_launcher_art.png), the legacy launcher icons with rounded corners
 * (ic_launcher.png) and the themed silhouette (drawable/ic_launcher_mono.xml).
 */
const fs = require('fs');
const path = require('path');
const { Resvg } = require('@resvg/resvg-js');

const ROOT = path.resolve(__dirname, '..');
const CX = 256, CY = 256;
const R = 132;       // outer radius of the blades
const RH = 50.5;     // radius of the hexagonal opening
const SKEW = 25;     // degrees each blade is turned; gives the iris its swirl
const DEG = Math.PI / 180;

const n = (v) => Math.round(v * 100) / 100;
const p = (r, deg) => [CX + r * Math.cos(deg * DEG), CY + r * Math.sin(deg * DEG)];
const point = (r, deg) => p(r, deg).map(n).join(',');
const hexVertex = (k) => point(RH, k * 60);

// One blade: an arc along the rim, then the two sides and the straight hexagon edge.
function blade(k) {
  return `M${point(R, k * 60 + SKEW)} ` +
    `A${R},${R} 0 0 1 ${point(R, k * 60 + 60 + SKEW)} ` +
    `L${point(RH, k * 60 + 60)} L${point(RH, k * 60)} Z`;
}

const HEX = Array.from({ length: 6 }, (_, k) => `${k ? 'L' : 'M'}${hexVertex(k)}`).join(' ') + ' Z';
const BLADES = Array.from({ length: 6 }, (_, k) =>
  `<path d="${blade(k)}" fill="url(#${k % 2 ? 'bladeB' : 'bladeA'})" stroke="#0a0706" ` +
  `stroke-opacity="0.6" stroke-width="2.6" stroke-linejoin="round"/>`).join('\n    ');

const DEFS = `<defs>
    <radialGradient id="bg" cx="42%" cy="30%" r="90%">
      <stop offset="0" stop-color="#38281c"/>
      <stop offset="0.48" stop-color="#1a1311"/>
      <stop offset="1" stop-color="#070505"/>
    </radialGradient>
    <radialGradient id="bloom" cx="50%" cy="50%" r="50%">
      <stop offset="0.5" stop-color="#f0a45a" stop-opacity="0.34"/>
      <stop offset="1" stop-color="#f0a45a" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="bladeA" x1="110" y1="100" x2="380" y2="410" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#fff5e0"/>
      <stop offset="0.35" stop-color="#f3d0a0"/>
      <stop offset="0.7" stop-color="#dda874"/>
      <stop offset="1" stop-color="#b57b58"/>
    </linearGradient>
    <linearGradient id="bladeB" x1="110" y1="100" x2="380" y2="410" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#eecfa4"/>
      <stop offset="0.35" stop-color="#d09a67"/>
      <stop offset="0.7" stop-color="#9d644a"/>
      <stop offset="1" stop-color="#5f4640"/>
    </linearGradient>
    <linearGradient id="light" x1="215" y1="300" x2="300" y2="212" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#2f7483"/>
      <stop offset="0.42" stop-color="#c98f5e"/>
      <stop offset="0.72" stop-color="#ffcf92"/>
      <stop offset="1" stop-color="#fff4dd"/>
    </linearGradient>
    <radialGradient id="core" cx="50%" cy="50%" r="50%">
      <stop offset="0" stop-color="#fff6e2" stop-opacity="0.95"/>
      <stop offset="0.5" stop-color="#ffd79c" stop-opacity="0.35"/>
      <stop offset="1" stop-color="#ffb060" stop-opacity="0"/>
    </radialGradient>
    <radialGradient id="holeShade" cx="50%" cy="50%" r="50%">
      <stop offset="0.4" stop-color="#000" stop-opacity="0"/>
      <stop offset="0.85" stop-color="#000" stop-opacity="0.35"/>
      <stop offset="1" stop-color="#000" stop-opacity="0.8"/>
    </radialGradient>
    <radialGradient id="vignette" cx="50%" cy="50%" r="50%">
      <stop offset="0.55" stop-color="#150d08" stop-opacity="0"/>
      <stop offset="0.92" stop-color="#0e0806" stop-opacity="0.35"/>
      <stop offset="1" stop-color="#070403" stop-opacity="0.75"/>
    </radialGradient>
    <linearGradient id="gloss" x1="130" y1="110" x2="330" y2="330" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#fff6e4" stop-opacity="0.28"/>
      <stop offset="0.45" stop-color="#fff6e4" stop-opacity="0.05"/>
      <stop offset="1" stop-color="#fff6e4" stop-opacity="0"/>
    </linearGradient>
    <linearGradient id="rim" x1="150" y1="150" x2="380" y2="400" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#ffe3b4" stop-opacity="0"/>
      <stop offset="0.6" stop-color="#8fd0dc" stop-opacity="0"/>
      <stop offset="0.82" stop-color="#7fc0cd" stop-opacity="0.8"/>
      <stop offset="1" stop-color="#eaf8fa" stop-opacity="0.9"/>
    </linearGradient>
  </defs>`;

const ART = `  <rect width="512" height="512" fill="url(#bg)"/>
  <circle cx="250" cy="244" r="206" fill="url(#bloom)"/>
  <g>
    <circle cx="${CX}" cy="${CY}" r="${R + 2}" fill="none" stroke="#000" stroke-opacity="0.6" stroke-width="9"/>
    ${BLADES}
    <path d="${HEX}" fill="url(#light)"/>
    <circle cx="${CX}" cy="${CY}" r="${n(RH * 0.75)}" fill="url(#core)"/>
    <path d="${HEX}" fill="url(#holeShade)"/>
    <circle cx="${CX}" cy="${CY}" r="${R}" fill="url(#vignette)"/>
    <circle cx="${CX}" cy="${CY}" r="${R}" fill="url(#gloss)"/>
    <path d="${HEX}" fill="none" stroke="#000" stroke-opacity="0.6" stroke-width="8"/>
    <circle cx="${CX}" cy="${CY}" r="${R}" fill="none" stroke="url(#rim)" stroke-width="3.5"/>
  </g>`;

const doc = (body) => `<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512" role="img" aria-label="ProCam">
  <title>ProCam</title>
  <desc>Six-blade camera aperture with warm light in the opening, on black.</desc>
  ${DEFS}
${body}
</svg>
`;

const svg = doc(ART);

// Legacy launcher icons are square PNGs with the corners rounded off by hand.
const rounded = doc(`  <defs><clipPath id="squircle"><rect width="512" height="512" rx="112" ry="112"/></clipPath></defs>
  <g clip-path="url(#squircle)">
${ART}
  </g>`);

const MONO = `<?xml version="1.0" encoding="utf-8"?>
<!-- themed (Material You) icon: the six-blade aperture as a single-colour silhouette -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="512" android:viewportHeight="512">
    <path android:fillColor="#FFFFFFFF" android:fillType="evenOdd"
        android:pathData="M${CX - R},${CY} a${R},${R} 0 1 0 ${R * 2},0 a${R},${R} 0 1 0 ${-R * 2},0 Z ${HEX}" />
</vector>
`;

function render(svgText, size, out) {
  const png = new Resvg(svgText, { fitTo: { mode: 'width', value: size } }).render().asPng();
  fs.mkdirSync(path.dirname(out), { recursive: true });
  fs.writeFileSync(out, png);
}

const DENSITIES = { mdpi: 1, hdpi: 1.5, xhdpi: 2, xxhdpi: 3, xxxhdpi: 4 };

fs.writeFileSync(path.join(ROOT, 'docs/icon.svg'), svg);
render(svg, 512, path.join(ROOT, 'docs/icon.png'));
for (const [d, scale] of Object.entries(DENSITIES)) {
  render(svg, Math.round(108 * scale), path.join(ROOT, `app/src/main/res/drawable-${d}/ic_launcher_art.png`));
  render(rounded, Math.round(48 * scale), path.join(ROOT, `app/src/main/res/mipmap-${d}/ic_launcher.png`));
}
fs.writeFileSync(path.join(ROOT, 'app/src/main/res/drawable/ic_launcher_mono.xml'), MONO);

console.log('ProCam icon: docs/icon.svg, docs/icon.png and 10 Android assets written');
