# APK-Action

`apk.yml` ist die fertige GitHub-Action, die bei jedem Push und jedem Pull Request eine APK baut
und an den Workflow-Run anhängt. Getaggte Releases (`v*`) bekommen zusätzlich ein GitHub-Release
mit APK und SHA-256-Prüfsumme.

## Aktivieren

Die Datei muss nach `.github/workflows/apk.yml`. GitHub erlaubt das Anlegen von Workflow-Dateien
nur mit einem Token, das die Berechtigung **Workflows** hat — deshalb liegt sie hier:

```bash
mkdir -p .github/workflows
cp docs/ci/apk.yml .github/workflows/apk.yml
git add .github/workflows/apk.yml
git commit -m "ci: build an APK on every push"
git push
```

## Signierung

Ohne weitere Einstellungen signiert der Build mit dem Debug-Key (installierbar, aber nicht
update-fähig mit einer Store-Version). Für einen eigenen Schlüssel vier Repository-Secrets anlegen:

| Secret | Inhalt |
|---|---|
| `PROCAM_KEYSTORE_BASE64` | `.jks`, base64-kodiert (`base64 -w0 procam.jks`) |
| `PROCAM_KEYSTORE_PASSWORD` | Keystore-Passwort |
| `PROCAM_KEY_ALIAS` | Key-Alias |
| `PROCAM_KEY_PASSWORD` | Key-Passwort |

Die Action erkennt die Secrets automatisch und signiert dann mit dem eigenen Schlüssel.
