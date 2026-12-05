# ProCam — Icon-Vergleich

Zwei Kandidaten, gleiche Platte, gleicher REC-Punkt, gleiche Palette — nur die Bildmarke unterscheidet sich.

| | A — Cine-Objektiv | B — Gelbe Blende |
|---|---|---|
| Datei | [`cine-lens.svg`](cine-lens.svg) | [`aperture-yellow.svg`](aperture-yellow.svg) |
| Bild | Objektiv mit T-Stop-Ring, Glasscheibe, Gegenlicht | sechs Blendenflügel um eine offene Sternöffnung |
| Stil | skeuomorph, fotorealistisch | flach, grafisch |
| Status | bisher installiert (bis Commit `aae8b82`) | **jetzt installiert** |

![Vergleich](vergleich.png)

## Nutzbarkeit

| Kriterium | A — Objektiv | B — Blende |
|---|---|---|
| Lesbarkeit bei 48 px | Die Beschriftung verschwindet, Ring und Glas bleiben als grauer Ring | Blende und Stern bleiben scharf und klar |
| Lesbarkeit bei 24–32 px | Zerfällt zu dunklem Kreis mit hellem Rand | Immer noch als Blende erkennbar |
| Kontrast gegen dunkle Launcher | Gering (dunkles Icon auf dunklem Grund) | Hoch (gelbe Fläche, ~44 % Sättigung) |
| Kontrast gegen helle Launcher | Gut | Gut (dunkle Platte trägt) |
| Verwechslung mit anderen Apps | hoch — viele Kamera-Apps zeigen eine Linse | gering — die gelbe Blende ist ungewöhnlich |
| Material-You-Ebene (mono) | Ring + Glas + Blende, feine Linien | Blende mit Stern, sehr klar |

Messwerte (1024², gleiche Skalierung):

| Größe | Ø Helligkeit A / B | Ø Sättigung A / B | Kantenkontrast A / B |
|---|---|---|---|
| 192 px | 0,091 / 0,147 | 0,135 / 0,429 | 0,068 / 0,043 |
| 96 px | 0,086 / 0,145 | 0,143 / 0,439 | 0,097 / 0,083 |
| 48 px | 0,082 / 0,141 | 0,147 / 0,442 | 0,122 / 0,149 |
| 32 px | 0,077 / 0,137 | 0,145 / 0,461 | 0,121 / 0,199 |

Bei 32 px kippt der Kantenkontrast: das Objektiv gewinnt Details durch feine Striche, die zu Rauschen werden;
die Blende gewinnt durch große, glatte Flächen.

## Erkennbarkeit

- **A** erzählt „Kamera“ sehr genau, aber als Miniatur eines Objektivs. Bei Homescreen-Größe bleibt davon ein
  dunkler Kreis mit hellem Ring — das ist die generische Form jeder Kamera-App seit 2008.
- **B** erzählt „Blende“, also Lichtmenge — genau das, was eine Pro-Kamera-App von einer normalen Kamera
  unterscheidet. Der offene Stern in der Mitte ist ein zweites, sofort lesbares Signal, das bei jeder Größe
  erhalten bleibt.
- Der Squint-Test (6 px Unschärfe) trennt die beiden eindeutig: A wird zu einer grauen Scheibe, B bleibt eine
  leuchtende Blende mit klarem Loch.

## Originalität

- **A** ist handwerklich stark, aber motivisch erwartbar: Linse im Kreis, Chromring, roter Punkt — die Bildsprache
  von Halide, ProCamera, Beastcam, FiLMiC und vielen mehr.
- **B** ist motivisch eigen: eine einzelne, große, gelbe Blende auf einer fast schwarzen Platte, ohne Ring, ohne
  Text. Dieses eine kräftige Farbfeld im Meer aus grauen und blauen Icons ist der eigentliche Wiedererkennungswert.
  Der Bezug zur Vorlage (gelbe Blende auf dunkler Platte, roter REC-Punkt) ist erhalten, aber ohne Ballast.

## Urteil

**B — Gelbe Blende** gewinnt in allen drei Punkten für diese App:

1. **Nutzbarkeit:** bleibt bis 24 px lesbar, höherer Kontrast auf jedem Hintergrund, weniger Verwechslung.
2. **Erkennbarkeit:** ein einziges, großes Symbol (Blende + Stern) statt vieler kleiner Details.
3. **Originalität:** das gelbe Farbfeld ist unverwechselbar; das Objektiv ist die sichere, aber austauschbare Wahl.

A ist das schönere *Bild*, B das bessere *Icon*. Da ein Launcher-Icon bei 48–96 px benutzt wird, zählt das Icon.
Deshalb ist B installiert (`docs/icon.svg`, `docs/icon.png`, alle `mipmap-*` und `drawable-*`).
