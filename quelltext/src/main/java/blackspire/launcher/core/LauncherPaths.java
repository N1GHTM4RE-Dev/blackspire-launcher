package blackspire.launcher.core;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Ordner des Launchers. Standard: %APPDATA%\.blackspire-launcher (Windows) bzw. ~/.blackspire-launcher.
 * Libraries, Assets und Java-Laufzeiten werden von allen Versionen/Paketen gemeinsam genutzt.
 */
public final class LauncherPaths {
    public final Path root;

    public LauncherPaths(Path root) {
        this.root = root.toAbsolutePath();
    }

    /** Mit -Dblackspire.launcher.dir=<ordner> oder der Umgebungsvariable BLACKSPIRE_LAUNCHER_DIR laesst sich ein anderer Ordner nutzen (z. B. zum Testen). */
    public static LauncherPaths standard() {
        String override = System.getProperty("blackspire.launcher.dir");
        if (override == null || override.isBlank()) override = System.getenv("BLACKSPIRE_LAUNCHER_DIR"); // z. B. fuer die installierte .exe
        if (override != null && !override.isBlank()) return new LauncherPaths(Paths.get(override));
        String appData = System.getenv("APPDATA");
        Path base = (Platform.OS.equals("windows") && appData != null)
                ? Paths.get(appData) : Paths.get(System.getProperty("user.home"));
        return new LauncherPaths(base.resolve(".blackspire-launcher"));
    }

    public Path versions() { return root.resolve("versions"); }
    public Path versionDir(String id) { return versions().resolve(id); }
    public Path versionJson(String id) { return versionDir(id).resolve(id + ".json"); }
    public Path versionJar(String id) { return versionDir(id).resolve(id + ".jar"); }
    public Path natives(String id) { return versionDir(id).resolve("natives"); }
    public Path libraries() { return root.resolve("libraries"); }
    public Path assets() { return root.resolve("assets"); }
    public Path runtimes() { return root.resolve("runtime"); }
    /** Spielordner je Instanz (Welten, Optionen, spaeter Mods). Vanilla: eine Instanz pro Version. */
    public Path instance(String name) { return root.resolve("instances").resolve(name); }
}
