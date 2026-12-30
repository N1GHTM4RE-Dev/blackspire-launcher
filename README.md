# Blackspire Launcher

**English summary below.**

Der Blackspire Launcher ist ein **unabhängiges Programm von Blackspire Studios** für die Blackspire-Modpacks (Forge 1.20.1), Modrinth-Modpacks und Minecraft: Java Edition (Vanilla).

> **Kein offizielles Minecraft-Produkt. Nicht von Mojang oder Microsoft genehmigt oder mit ihnen verbunden.**

## Voraussetzung
Ein **Microsoft-Konto, das Minecraft: Java Edition besitzt**. Ohne Anmeldung und ohne Besitz startet der Launcher kein Spiel. Es gibt **keinen Offline- oder Namensmodus**.

## Installieren
1. **[Blackspire Launcher herunterladen](https://github.com/N1GHTM4RE-Dev/blackspire-launcher/releases/latest/download/BlackspireLauncher-Setup.exe)** (Windows, Java ist schon dabei).
2. Doppelklick auf die Datei. Windows zeigt eventuell „Der Computer wurde durch Windows geschützt“ → **Weitere Informationen** → **Trotzdem ausführen** (die Datei ist noch nicht signiert).
3. Launcher starten → **Mit Microsoft anmelden** → auf der Microsoft-Seite den angezeigten Code eingeben und dort anmelden → beim gewünschten Paket **Spielen**.

## So funktioniert die Anmeldung
1. Der Launcher fordert bei Microsoft (`login.microsoftonline.com`, Endpunkt `consumers`) einen **Gerätecode** an – mit der eigenen Azure-App-ID von Blackspire Studios.
2. Du öffnest die **offizielle Microsoft-Seite** (z. B. `microsoft.com/link`), gibst den Code ein und meldest dich **dort** an. Der Launcher sieht dein Passwort nie.
3. Der Launcher tauscht das Microsoft-Token bei Xbox Live und XSTS gegen ein Minecraft-Token (`api.minecraftservices.com`).
4. **Besitzprüfung:** `entitlements/mcstore` muss Minecraft: Java Edition enthalten **und** `minecraft/profile` muss ein Profil liefern. Sonst bricht der Launcher ab.
5. Erst dann sind die Spielen-Knöpfe aktiv. Name, UUID und Token kommen aus dem offiziellen Profil.

## Datenschutz
- **Gespeichert** (nur bei „Angemeldet bleiben“): das Microsoft-Refresh-Token, verschlüsselt mit Windows DPAPI für dein Windows-Benutzerkonto (`%APPDATA%\.blackspire-launcher\konto.dat`). Kein Passwort, keine E-Mail-Adresse.
- Das Minecraft-Token liegt nur im Arbeitsspeicher. Tokens werden **nie** ins Protokoll geschrieben.
- **Abmelden** löscht die gespeicherte Anmeldung. Den Zugriff kannst du jederzeit unter [account.live.com/consent/Manage](https://account.live.com/consent/Manage) widerrufen.
- Keine Weitergabe an Blackspire-Server oder Dritte.

## Was der Launcher nicht tut
- Keine Offline-/Fantasienamen-Profile, kein authlib-injector, keine alternativen Anmeldedienste, keine fremden App-IDs.
- Keine Umhänge (Capes) von Drittanbietern, kein Verkauf oder Verleih von Capes. Angezeigt wird höchstens, was zum eigenen offiziellen Profil gehört.
- Keine Cheats, keine Funktionen gegen Server-Regeln.
- Updates laufen offen: Der Launcher fragt vorher, prüft die Datei (SHA-256) und startet den Windows Installer mit sichtbarem Fortschritt. Keine versteckten Skripte.
- Der Launcher selbst enthält keine Minecraft-Dateien: Spiel, Bibliotheken und Assets lädt der Launcher direkt von Mojangs Servern. Forge/NeoForge/Fabric kommen von deren offiziellen Quellen, Mods und Modpacks von Modrinth.

## Was hier liegt
- `quelltext/` – der vollständige Quelltext des Launchers (Java 17, JavaFX). Bauen: `gradlew.bat fatJar`, Tests: `gradlew.bat test`. Anmeldung und Besitzprüfung stehen in `quelltext/src/main/java/blackspire/launcher/core/MicrosoftAuth.java`, die Startsperre in `Konto.java` und `LaunchService.java`.
- `pakete.json` – die Paketliste, die der Launcher beim Start liest.
- Releases `pakete-…` – die Blackspire-Mods eines Paket-Stands.
- Releases `launcher-…` – die Setup-Datei des Launchers.

## Kontakt
- Website: [blackspire-studios.de](https://blackspire-studios.de)
- E-Mail und Anschrift: [Impressum](https://blackspire-studios.de/impressum/) · [Datenschutz](https://blackspire-studios.de/datenschutz/)
- Fehler im Launcher: [Issue in diesem Repository](https://github.com/N1GHTM4RE-Dev/blackspire-launcher/issues)

---

## English summary

**Blackspire Launcher** is an **independent, third-party** Windows launcher by Blackspire Studios for the Blackspire modpacks (Forge 1.20.1), Modrinth modpacks and Minecraft: Java Edition.

> **NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

**Authentication:** Microsoft OAuth 2.0 device code flow (`login.microsoftonline.com/consumers`, scope `XboxLive.signin offline_access`) using Blackspire Studios' **own** Azure application ID → Xbox Live user token → XSTS (`rp://api.minecraftservices.com/`) → `authentication/login_with_xbox`. The user signs in **only on Microsoft's own page**; the launcher never sees passwords.

**Ownership verification:** gameplay is enabled only after `entitlements/mcstore` contains Minecraft: Java Edition **and** `minecraft/profile` returns a profile. There is **no offline mode, no local-username profile and no development/test bypass**; the command-line mode also requires a verified sign-in.

**Account data:** only the Microsoft refresh token is stored (opt-in "stay signed in"), encrypted with Windows DPAPI for the current Windows user. The Minecraft access token stays in memory. Tokens are never logged. Sign-out deletes the stored token.

**Not included:** no authlib-injector or alternative auth services, no borrowed application IDs, no third-party or custom capes, no cape sales, no cheats. Updates ask first, are verified (SHA-256) and run through the visible Windows Installer; no hidden scripts. Game files are downloaded from Mojang's official servers; the launcher itself contains no Minecraft game files.

**Source code:** the complete launcher source is in [`quelltext/`](quelltext) (Java 17, JavaFX; build with `gradlew.bat fatJar`, test with `gradlew.bat test`). Sign-in and ownership check: `core/MicrosoftAuth.java`; launch gate: `core/Konto.java` and `core/LaunchService.java`.

**Contact:** e-mail and postal address in the [legal notice](https://blackspire-studios.de/impressum/), website [blackspire-studios.de](https://blackspire-studios.de), bugs via [GitHub issues](https://github.com/N1GHTM4RE-Dev/blackspire-launcher/issues).

---
Copyright © 2026 Blackspire Studios. All Rights Reserved. The source code is published for review and transparency; see `quelltext/LIZENZ.md`.
Unauthorized redistribution, modification, commercial exploitation, or reuse of protected source code and assets is prohibited without prior written permission. Third-party content remains subject to its respective licenses.
Minecraft is a trademark of Mojang Synergies AB.
