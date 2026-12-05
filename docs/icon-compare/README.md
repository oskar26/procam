# ProCam — Icon-Vergleich

Gleiche Palette, gleicher REC-Punkt, gleiche Platte — nur die Bildmarke unterscheidet sich.

| | A — Cine-Objektiv | B — Gelbe Blende |
|---|---|---|
| Datei | [`cine-lens.svg`](cine-lens.svg) | [`aperture-yellow.svg`](aperture-yellow.svg) |
| Bild | Objektiv mit T-Stop-Ring, Glasscheibe, Gegenlicht | sechs Blendenflügel um eine offene Sternöffnung |
| Stil | skeuomorph, fotorealistisch | flach, grafisch |
| Status | bis Commit `aae8b82` installiert | **jetzt installiert, randlos als Kachel** |

![Vergleich](vergleich.png)

## Aufbau (wichtig für beide)

Die Platte ist **die Kachel selbst**: ihre abgerundete Kante ist die Icon-Kante, es gibt keinen
Hintergrund und keinen Rahmen mehr innerhalb des Icons. Die Blende ist größer als die Kachel und
wird von dieser Kante beschnitten — genau wie in der Vorlage.

- **Legacy-Icon** (`docs/icon.svg`, `mipmap-*`): 1024², Platte randlos, Eckenradius 174, Blende am Rand beschnitten.
- **Adaptive-Icon** (`drawable-*/ic_launcher_background.png` + `..._foreground.png`): Platte als Hintergrund-Ebene
  randlos, Blende und Lampe als Vordergrund-Ebene. Den Beschnitt macht die Launcher-Maske (Kreis, Squircle,
  Quadrat). Der REC-Punkt sitzt dafür auf der sicheren Diagonale innerhalb des 72-dp-Kreises, sonst würde ihn
  jede runde Maske abschneiden.
- **Themed-Icon** (`drawable/ic_launcher_mono.xml`): dieselbe Blende als Einfarb-Silhouette plus Lampe.

## Nutzbarkeit

| Kriterium | A — Objektiv | B — Blende |
|---|---|---|
| Lesbarkeit bei 48 px | Beschriftung verschwindet, Ring und Glas bleiben als grauer Ring | Blende und Stern bleiben scharf |
| Lesbarkeit bei 24–32 px | zerfällt zu dunklem Kreis mit hellem Rand | noch als Blende erkennbar |
| Kontrast auf dunklem Launcher | gering | hoch (gelbe Fläche, 0,44 Sättigung) |
| Kontrast auf hellem Launcher | gut | gut, die dunkle Platte trägt |
| Verwechslung mit anderen Apps | hoch — Linse ist die Standard-Marke jeder Kamera-App | gering |
| Material-You-Ebene | Ring + Glas + Blende, feine Linien | Blende mit Stern, klar |

Messwerte (gleiche Skalierung, Ø über alle Pixel):

| Größe | Helligkeit A / B | Sättigung A / B | Kantenkontrast A / B |
|---|---|---|---|
| 192 px | 0,091 / 0,147 | 0,135 / 0,429 | 0,068 / 0,043 |
| 96 px | 0,086 / 0,145 | 0,143 / 0,439 | 0,097 / 0,083 |
| 48 px | 0,082 / 0,141 | 0,147 / 0,442 | 0,122 / 0,149 |
| 32 px | 0,077 / 0,137 | 0,145 / 0,461 | 0,121 / 0,199 |

## Erkennbarkeit

- **A** erzählt „Kamera“ sehr genau, aber als Miniatur eines Objektivs: bei Homescreen-Größe bleibt ein dunkler
  Kreis mit hellem Ring — die generische Form jeder Kamera-App.
- **B** erzählt „Blende“, also Lichtmenge — genau das, was eine Pro-Kamera-App von der Standardkamera
  unterscheidet. Der offene Stern in der Mitte ist ein zweites, sofort lesbares Signal.
- Squint-Test (6 px Unschärfe): A wird zur grauen Scheibe, B bleibt eine leuchtende Blende mit klarem Loch.

## Originalität

- **A** ist handwerklich stark, motivisch aber erwartbar: Linse im Kreis, Chromring, roter Punkt.
- **B** ist motivisch eigen: eine große gelbe Blende auf fast schwarzer Platte, ohne Ring, ohne Text.
  Das eine kräftige Farbfeld im Meer aus grauen und blauen Icons ist der Wiedererkennungswert.

## Urteil

**B — Gelbe Blende** gewinnt in allen drei Punkten:

1. **Nutzbarkeit:** bis 24 px lesbar, höherer Kontrast auf jedem Hintergrund, weniger Verwechslung.
2. **Erkennbarkeit:** ein großes Symbol statt vieler kleiner Details.
3. **Originalität:** das gelbe Farbfeld ist unverwechselbar; das Objektiv ist die sichere, aber austauschbare Wahl.

A ist das schönere *Bild*, B das bessere *Icon*. Ein Launcher-Icon wird bei 48–96 px benutzt, deshalb zählt das Icon.
