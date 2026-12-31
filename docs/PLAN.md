# Plan: Mein Love-Tagebuch

**Ziel:** Das ruhige, private Paar-Tagebuch auf Deutsch, ohne Werbung, Abo und Tracking. Ein Zeichen kommt an, eine Erinnerung geht nicht verloren.

**Leitidee der Gestaltung:** Zwei Farben, ein Buch. Jeder Mensch hat seine Farbe (Violett, Gold), Pink steht nur für das Gemeinsame.

**Arbeitsweise:** Jede Etappe endet mit einer installierbaren App auf echten Handys. Die nächste beginnt erst, wenn das Kriterium erfüllt ist.

## Entscheidungen

| Thema | Entscheidung | Grund |
|---|---|---|
| Oberfläche | Jetpack Compose, neu aufgebaut | Jeder Bildschirm wird ohnehin neu gestaltet; Views sind bei Google im Wartungsmodus |
| Architektur | ein Modul, ViewModel → Repository → Room; Room ist die einzige Quelle der Oberfläche | Funktioniert offline und ist testbar |
| App-ID | neue endgültige ID, neues Datenbankschema ab Version 1 | `com.example` wird im Play Store abgelehnt |
| Alte Daten | Export aus einer Brücken-Version, Import in die neue App | Android behandelt die neue ID als andere App; eine Room-Migration sieht die alten Daten nie |
| Konto | allein ohne Konto, zum Koppeln Google-Anmeldung | Anonyme Konten gehen bei Neuinstallation verloren |
| Autor | stabile Mitglieds-ID statt Name | Namen sind weder eindeutig noch stabil |
| Trennen | beendet nur die Verbindung, beide behalten ihre Kopie; Löschen ist ein eigener Schritt | Kein Verlust von Erinnerungen durch einen Knopfdruck |
| Private Einträge | bleiben auf dem Gerät | Nichts wird ungefragt hochgeladen |
| Sync | eine Warteschlange (Room und WorkManager), Firebase-Persistenz aus; Serverzeit entscheidet, Löschungen als Marken | Zwei Warteschlangen würden doppelt senden |

## Nicht geplant

Chat, Standort, Streaks und Vergleiche („wer denkt öfter an wen“), Haustiere und Spiele, KI-Coach, Werbung, Analytics, vorerst kein iOS.

## Etappe 0: Retten

- [x] App kompiliert wieder, CI baut jeden Pull Request
- [ ] Klären, ob auf Handys echte Einträge oder Fotos liegen; bis dahin die alte App nicht deinstallieren
- [ ] Signaturschlüssel sichern, mit dem die alte App installiert wurde (vermutlich `debug.keystore`)
- [ ] Nur bei echten Daten: Brücken-Version, die vor dem Öffnen die Datenbankdateien kopiert und dann Einträge, Gedanken, Fotos und Name exportiert

**Fertig, wenn:** die Zahl der Einträge und Fotos im Export mit der App übereinstimmt oder feststeht, dass es nichts zu retten gibt.

## Etappe 1: Mein Buch

Ohne Konto und ohne Server, aber schon schön und täglich benutzbar.

- [ ] Werkzeuge aktuell: AGP, Kotlin, KSP, Room 2.8, targetSdk 36
- [ ] Designsystem hell und dunkel, Schriften, Icons, neues App-Icon
- [ ] Bildschirme: Erster Start, Heute, Buch, Editor, Eintrag, Einstellungen
- [ ] Entwurf wird laufend gesichert; Einträge bearbeiten und löschen mit „Rückgängig“
- [ ] Fotos am Eintrag, lokal, über den Photo Picker ohne Berechtigung
- [ ] ZIP-Export und -Import (JSON und Fotos); alte Einträge kommen als privat herein
- [ ] Analytics, Protokollierung von Inhalten und überflüssige Berechtigungen entfallen
- [ ] Texte in Ressourcen, Deutsch und Englisch

**Fertig, wenn:** Neuinstallation plus Import denselben Stand ergibt (Prüfsummen), jeder genannte Bildschirm hell, dunkel, bei 200 % Schrift und mit TalkBack bedienbar ist und du die App eine Woche täglich benutzt hast.

## Etappe 2: Unser Buch

- [ ] Vorab entscheiden: Ende-zu-Ende-Verschlüsselung ja oder nein (nachträglich müsste alles neu hochgeladen werden)
- [ ] Anmeldung und Datenbankregeln, im Repo versioniert, in der CI gegen den Emulator getestet
- [ ] Kopplung über Link und QR: 24 Stunden gültig, einmal verwendbar, nicht vom Ersteller annehmbar
- [ ] Texte synchronisieren: anlegen, ändern, löschen, offline
- [ ] Verbindung beenden ohne Datenverlust

**Fertig, wenn:** ein fremder dritter Nutzer im Emulator nichts lesen oder schreiben kann, ein offline geschriebener Eintrag nach einem Neustart ankommt und ein Handywechsel gelingt.

## Etappe 3: Das Zeichen

- [ ] „Ich denke an dich“ als Push über einen kleinen Server, der Anmeldung und Zugehörigkeit prüft und die Häufigkeit begrenzt
- [ ] Neutrale Anzeige auf dem Sperrbildschirm, Ruhezeiten
- [ ] Danach: Homescreen-Widget

**Fertig, wenn:** auf zwei echten Handys 9 von 10 Zeichen innerhalb einer Minute ankommen, bei weggewischter App und ausgeschaltetem Bildschirm.

## Etappe 4: Erinnerungen

- [ ] Suche, Monatskalender, „An diesem Tag“
- [ ] App-Sperre mit Fingerabdruck oder Geräte-PIN, Vorschau im App-Umschalter verborgen
- [ ] Fotos synchronisieren, sofern die Kostenfrage geklärt ist

**Fertig, wenn:** ein Jahr an Testeinträgen flüssig durchsuchbar ist und die Sperre nach Neustart und App-Wechsel greift.

## Etappe 5: Veröffentlichen (optional)

- [ ] Konto und Daten löschen, in der App und im Web
- [ ] Datenschutzerklärung, Impressum, Angaben im Play Store
- [ ] Geschlossener Test mit 12 Personen über 14 Tage

**Fertig, wenn:** der Play Store den Produktionszugang erteilt hat.
