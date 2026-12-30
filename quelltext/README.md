# Blackspire Launcher – Quelltext

Java 17 + JavaFX. Bauen und prüfen (Windows, JDK 17):

```
gradlew.bat test      # Tests, auch für Anmeldung und Update
gradlew.bat fatJar    # -> build/libs/BlackSpire-Launcher.jar
```

| Frage | Datei (`src/main/java/blackspire/launcher/`) |
|---|---|
| Wie läuft die Anmeldung? Wo wird der Besitz geprüft? | `core/MicrosoftAuth.java` |
| Was wird gespeichert und wie? | `core/KontoSpeicher.java` (Windows DPAPI), `core/Konto.java` |
| Warum startet ohne Besitz kein Spiel? | `core/LaunchService.java`, `core/GameLauncher.java` |
| Woher kommen die Spieldateien? | `core/VanillaInstaller.java` (nur Server von Mojang) |
| Wie kommt ein Update? | `core/SelfUpdate.java` (Nachfrage, Prüfsumme, sichtbarer Windows Installer) |

Lizenz: `LIZENZ.md`. Kontakt: https://blackspire-studios.de/impressum/

*English: build with `gradlew.bat fatJar`, run the tests with `gradlew.bat test`. The table above maps sign-in, ownership
check, token storage, launch gate, game downloads and updates to their source files.*
