# Plan: Mein Love-Tagebuch

**Ziel:** Das ruhige, private Paar-Tagebuch auf Deutsch. Für immer kostenfrei, ohne Werbung und Tracking. Ein Zeichen kommt an, eine Erinnerung geht nicht verloren.

**Aussehen:** Das bestehende Design bleibt. Neues fügt sich in Farben, Karten und Emojis ein.

## Entscheidungen

| Thema | Entscheidung | Grund |
|---|---|---|
| Oberfläche | bestehende XML-Layouts bleiben | Das Aussehen gefällt, ein Neubau brächte nur Risiko |
| App-ID | `org.hackbert.lovetagebuch`, Datenbankschema ab Version 1 | `com.example` wird im Play Store abgelehnt; es gab noch keine echten Daten |
| Architektur | ein Modul, Bildschirm → Repository → Room; Room ist die einzige Quelle der Oberfläche | funktioniert offline und ist testbar |
| Konto | allein ohne Konto, beim Koppeln automatisch namenlos, danach mit E-Mail und Passwort sicherbar | niemand muss sich anmelden, um anzufangen; ein Handywechsel geht trotzdem |
| Autor | Kennung des Kontos statt Name | Namen sind weder eindeutig noch stabil |
| Änderungen | nur wer einen Eintrag geschrieben hat, ändert oder löscht ihn | dadurch gibt es keine Konflikte |
| Trennen | beendet die Verbindung, beide behalten ihre Kopie | kein Verlust von Erinnerungen durch einen Knopfdruck |
| Private Einträge und Fotos | bleiben auf dem Gerät | nichts wird ungefragt hochgeladen |
| Sync | eine Warteschlange in Room, Firebase-Zwischenspeicher aus, Löschungen als Marken | zwei Warteschlangen würden doppelt senden |
| Programmiersprache | Kotlin bleibt, kein Umbau auf Flutter oder eine andere Sprache | siehe unten |
| Eigener Server | keiner; Firebase nur als freiwillige Verbindung zum Partner | alles andere läuft lokal |
| Verschlüsselung | Übertragung und Speicherung durch Firebase, keine Ende-zu-Ende-Verschlüsselung | wer das Firebase-Projekt verwaltet, könnte geteilte Texte lesen; später möglich |

### Warum kein Flutter?

Geprüft im Januar 2027. Der einzige echte Gewinn wäre ein iPhone. Dagegen spricht:

- Das Aussehen soll bleiben, müsste aber Bildschirm für Bildschirm nachgebaut werden. Datenbank, Sync, Sicherung und alle Tests auch.
- Das [Widget bliebe nativer Code](https://codelabs.developers.google.com/flutter-home-screen-widgets), denn Flutter kann keine Homescreen-Widgets zeichnen.
- Eine iPhone-App zu veröffentlichen kostet [99 US-Dollar im Jahr](https://developer.apple.com/programs/whats-included/). Das passt schlecht zu „für immer kostenfrei“.

**Neu entscheiden, wenn** jemand von euch ein iPhone nutzt. Dann zuerst [Kotlin Multiplatform](https://developer.android.com/kotlin/multiplatform) ansehen: [Room läuft dort auch auf iOS](https://developer.android.com/kotlin/multiplatform/room), ein großer Teil der Logik ließe sich weiterverwenden.

## Nicht geplant

Chat, Standort, Streaks und Vergleiche („wer denkt öfter an wen“), Haustiere und Spiele, KI-Coach, Werbung, Analytics, vorerst kein iOS.

## Fertig im Code

- [x] Aktuelle Werkzeuge, Ziel Android 16, Release-Build mit Verkleinerung
- [x] Einträge schreiben, bearbeiten, löschen mit „Rückgängig“; Entwurf wird laufend gesichert
- [x] Fotos ohne Berechtigung auswählen, Originale im App-Ordner
- [x] Sicherung als ZIP (Einträge, Gedanken, Fotos) und Wiederherstellung
- [x] Einladung per Link: 24 Stunden gültig, einmal verwendbar, nicht vom Ersteller annehmbar
- [x] Gemeinsames Tagebuch mit Offline-Warteschlange, privat oder geteilt je Eintrag
- [x] Verbindung beenden ohne Datenverlust; Konto sichern, wiederherstellen, löschen
- [x] Gedanken vom Partner in der App und als Benachrichtigung (verzögert, siehe Etappe 3)
- [x] Zugriffsregeln im Repo, in der CI gegen den Firebase-Emulator geprüft
- [x] Deutsch und Englisch vollständig, Banner „Für immer kostenfrei und werbefrei“

**Noch offen, geht nur auf echten Handys:** einrichten nach `README.md`, dann zu zweit eine Woche täglich benutzen.

## Etappe 3: Das Zeichen sofort (gestrichen)

Ein Push in Sekunden braucht einen eigenen Server. Die App soll lokal laufen, deshalb gibt es ihn nicht. Android sieht im Hintergrund etwa alle 15 Minuten nach, im Energiesparmodus seltener.

## Etappe 4: Erinnerungen

- [x] Suche (Umlaute und Groß-/Kleinschreibung egal), Kalender mit allen Tagen, an denen es Einträge gibt
- [x] „An diesem Tag“ auf der Startseite: Jahrestage, im ersten Jahr auch nach 1, 3 und 6 Monaten
- [x] App-Sperre mit Fingerabdruck, Gesicht oder Geräte-PIN, Vorschau im App-Umschalter verborgen
- [ ] Fotos mit dem Partner teilen: zurückgestellt, Fotos bleiben lokal

**Fertig, wenn:** ein Jahr an Testeinträgen flüssig durchsuchbar ist und die Sperre nach Neustart und App-Wechsel greift. Im Test erfüllt (zehn Jahre in unter einer Sekunde), auf einem echten Handy noch zu prüfen.

## Etappe 5: Mehr für euch, alles auf dem Handy

- [x] Fotos direkt im Eintrag. Beim Löschen des Eintrags bleiben sie in der Galerie
- [x] Besondere Tage: „Seit 412 Tagen zusammen“, Countdown, Erinnerung am Vortag und am Tag selbst ab 9 Uhr
- [x] Widget mit Zähler und „Ich denke an dich“. Tagebuchtexte stehen dort nie
- [x] Automatische Sicherung: wöchentlich in einen selbst gewählten Ordner, die drei neuesten bleiben

**Noch offen, geht nur auf echten Handys:** Widget auf dem eigenen Startbildschirm, Uhrzeit der Erinnerungen im Energiesparmodus, Sicherung in den Ordner einer Cloud-App.

**Ideen für danach:** Zeitkapsel, Frage des Tages, Stimmung, Wunschliste, Tagebuch als PDF.

## Etappe 6: Veröffentlichen (optional)

- [ ] Konto auch im Web löschen können
- [ ] Datenschutzerklärung, Impressum, Angaben im Play Store
- [ ] Geschlossener Test mit 12 Personen über 14 Tage

**Fertig, wenn:** der Play Store den Produktionszugang erteilt hat.
