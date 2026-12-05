# ProCam — Blenden-Icon, Fassung 2 (Material)

Gleiche Formen wie Fassung 1, nur mit Material-Oberflächen. Die Geometrie kommt aus
**derselben Quelle** (`gen4.py`: Blendenpolygone, Scheibenmitte, Radius, Plattenkante,
Lampenposition), deshalb sind die Silhouetten pixelgleich — nur die Flächen unterscheiden sich.

![Vergleich](vergleich-v2.png)

## Was Material ist

| Element | Fassung 1 (flach) | Fassung 2 (Material) |
|---|---|---|
| Platte | einfarbiger Verlauf | **Leder**: feines Korn (Fractal-Noise), weicher Lichtschein oben links, **Sattler-Naht** entlang der Kante, metallene Fase mit Lichtkante oben und Abschattung unten |
| Blende | flaches Gelb | **gebürstetes Messing**: vertikaler Glanz, feine Bürststreifen, helle Schnittkante, weicher Schlagschatten auf dem Leder |
| REC-Punkt | flache rote Scheibe | **Glaslampe**: Rotverlauf mit dunklem Rand, Glanzpunkt oben links, weicher roter Lichtschein |
| Kanten | 5 px Fase | 5 px Metallfase + 2 px dunkle Innenkante |

## Aufbau, unverändert

- **Legacy-Kachel** (`docs/icon-compare/aperture-material.svg` → alle Größen in diesem Ordner):
  randlos, Platte = Icon-Fläche, Blende von der Kante beschnitten, Naht am Rand.
- **Adaptive-Ebenen** (`drawable-*/ic_launcher_background.png` + `..._foreground.png`):
  Leder-Hintergrund randlos, Messing-Blende und Glaslampe als Vordergrund. Den Beschnitt macht
  die Launcher-Maske. Die Naht entfällt hier bewusst — sie liegt am Rand und würde von runden
  Masken angeschnitten; das Leder trägt stattdessen über Korn und Lichtschein.
- **Mono/Themed**: unverändert aus Fassung 1 (Einfarb-Silhouette).

## Wo die Dateien liegen

```
docs/icon-compare/aperture-material.svg      Quelle (SVG, identische Pfade wie Fassung 1)
docs/icon-compare/aperture-material.png      1024 px
docs/icon-compare/aperture-material-512.png  512 px
docs/icon-compare/aperture-flat.png          Fassung 1 zum Vergleich
docs/icon-compare/sizes/material-{48,72,96,192}.png
docs/icon-compare/v2-material/mipmap-*/      Legacy-Icons, fertig für app/src/main/res/
docs/icon-compare/v2-material/drawable-*/    Adaptive-Ebenen, fertig für app/src/main/res/
```

Die Ordner `mipmap-*` und `drawable-*` unter `v2-material/` sind ein **vollständiger, isolierter
Ressourcensatz**: kopiert man sie über `app/src/main/res/`, zeigt die App Fassung 2; die aktuell
installierte Fassung 1 bleibt dabei unangetastet.

## Lesbarkeit

Bei 96/72/48 px (1:1 geprüft) bleiben Blende, Sternöffnung und Lampe klar; der Messing-Glanz
verläuft weich genug, dass er bei 48 px nicht körnig wird. Das Lederkorn ist so fein
(baseFrequency 1,35), dass es unter 48 px zu einer ruhigen Fläche verschmilzt.
