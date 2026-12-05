# ProCam — Icon-Entscheidung und Vergleich

**Installiert ist die flache gelbe Blende** (`docs/icon.svg`, `docs/icon.png`, alle `mipmap-*` und
`drawable-*`). Sie ist auch das Icon im README.

Dieser Ordner dokumentiert, wie es dazu kam: drei Kandidaten, alle aus derselben Geometrie abgeleitet,
plus die zweite, materialreiche Fassung der Blende.

| Fassung | Datei | Status |
|---|---|---|
| Gelbe Blende, flach | [`aperture-flat.svg`](aperture-flat.svg) | **installiert** |
| Gelbe Blende, Material (Leder, Messing, Glas) | [`aperture-material.svg`](aperture-material.svg) | verworfen, bleibt als Studie |
| Cine-Objektiv (skeuomorph) | [`cine-lens.svg`](cine-lens.svg) | verworfen |

![Vergleich](vergleich.png)

## Aufbau aller Fassungen

Die Platte ist **die Kachel selbst**: ihre abgerundete Kante ist die Icon-Kante, es gibt keinen
Hintergrund und keinen Rahmen innerhalb des Icons. Die Blende ist größer als die Kachel und wird
von dieser Kante beschnitten.

- **Legacy-Icon** (`mipmap-*`): 1024², Platte randlos, Eckenradius 174, Blende am Rand beschnitten.
- **Adaptive-Icon** (`drawable-*/ic_launcher_background.png` + `..._foreground.png`): Hintergrund-Ebene
  randlos, Blende und Lampe als Vordergrund-Ebene. Den Beschnitt macht die Launcher-Maske (Kreis,
  Squircle, Quadrat). Der REC-Punkt sitzt dafür auf der sicheren Diagonale innerhalb des 72-dp-Kreises.
- **Themed-Icon** (`drawable/ic_launcher_mono.xml`): Blende als Einfarb-Silhouette.

## Warum die flache Fassung

| Kriterium | Cine-Objektiv | Blende, flach | Blende, Material |
|---|---|---|---|
| Lesbarkeit bei 48 px | Beschriftung verschwindet, grauer Ring bleibt | klar | klar, aber unruhiger |
| Lesbarkeit bei 24–32 px | zerfällt zu dunklem Kreis | noch erkennbar | Korn und Glanz verschmieren |
| Sättigung (Ø) | 0,14 | **0,44** | ~0,30, durch Leder gebrochen |
| Kantenkontrast bei 32 px | 0,12 | **0,20** | ~0,18 |
| Verwechslung mit anderen Apps | hoch — Linse ist die Standard-Marke | gering | gering |
| Aufwand bei jeder Auflösung | hoch | gering | hoch (Filter, Korn) |

Die flache Fassung ist bei kleiner Größe die klarste und die einzige, die in allen Masken und
Auflösungen identisch sitzt. Details zu den Material-Studien: [`v2-material/`](v2-material/).

## Dateien

```
aperture-flat.svg / .png / -512.png        installierte Fassung
aperture-material.svg / .png / -512.png    Material-Studie
cine-lens.svg / -512.png                   Objektiv-Studie
vergleich.png                              Übersicht aller Kandidaten
flach-vs-material.png                      direkter Vergleich der beiden Blenden
sizes/                                     1:1-Größen (48/72/96/192) für alle Fassungen
v2-material/                               fertiger Ressourcensatz der Material-Fassung
```

`v2-material/mipmap-*` und `v2-material/drawable-*` sind ein vollständiger, isolierter Ressourcensatz:
über `app/src/main/res/` kopiert, zeigt die App die Material-Fassung. Die installierte flache Fassung
bleibt davon unberührt.
