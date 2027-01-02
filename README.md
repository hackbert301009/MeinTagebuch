# 💕 Mein Love-Tagebuch

Ein privates Tagebuch für Paare. Für immer kostenfrei und werbefrei.

## Einmalig einrichten

Das Tagebuch allein funktioniert sofort. Für das gemeinsame Tagebuch braucht das [Firebase-Projekt](https://console.firebase.google.com) vier Dinge:

1. **App eintragen:** Projekteinstellungen → App hinzufügen → Android → Paketname `org.hackbert.lovetagebuch`. Die neue `google-services.json` ersetzt `app/google-services.json`.
2. **Anmeldung erlauben:** Authentication → Sign-in method → **Anonym** und **E-Mail-Adresse/Passwort** aktivieren.
3. **Zugriffsregeln veröffentlichen:** Realtime Database → Regeln → Inhalt von `database.rules.json` einfügen → Veröffentlichen. Oder im Terminal:
   ```
   cd firebase-tests && npm ci && npx firebase login
   npx firebase deploy --only database --config ../firebase.json --project DEINE-PROJEKT-ID
   ```
4. **Links direkt in der App öffnen:** Unter `https://app.hackbert.org/.well-known/assetlinks.json` diese Datei ablegen. Den Fingerabdruck zeigt `./gradlew signingReport` (SHA-256).
   ```json
   [{
     "relation": ["delegate_permission/common.handle_all_urls"],
     "target": {
       "namespace": "android_app",
       "package_name": "org.hackbert.lovetagebuch",
       "sha256_cert_fingerprints": ["DEIN:SHA-256"]
     }
   }]
   ```
   Bis dahin geht es auch von Hand: Partner → Einladung einlösen → Link einfügen.

## Entwickeln

Benötigt JDK 21 und für die Servertests Node 22.

| Was | Befehl |
|---|---|
| Bauen | `./gradlew assembleDebug` |
| Tests und Lint | `./gradlew testDebugUnitTest lintDebug` |
| Zugriffsregeln prüfen | `cd firebase-tests && npm ci && npm test` |
| Zwei Handys gegen den Firebase-Emulator | `cd firebase-tests && npm run e2e` |

Die Tests zeichnen jeden Bildschirm nach `app/build/screenshots`.

## Aufbau

| Ordner | Inhalt |
|---|---|
| `data` | Datenbank (Room), Einträge, Gedanken, Fotos, besondere Tage, Sicherungsdatei |
| `backup` | Wöchentliche Sicherung in einen Ordner |
| `daily` | Erinnerungen, Widget, Benachrichtigungen |
| `remote` | Zugriff auf Firebase hinter der Schnittstelle `Remote` |
| `sync` | Abgleich, Einladung und Trennen, Hintergrundarbeit |
| `ui` | Bildschirme |

Wie es weitergeht, steht in [docs/PLAN.md](docs/PLAN.md).
