package blackspire.launcher.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Selbst-Update des Launchers (seit 0.7.0, Doku: docs/LAUNCHER.md "Selbst-Update").
 * Fragt beim Start das neueste Release "launcher-<version>" im Download-Repo ab. Ist es neuer,
 * bietet das Fenster an, die Setup-.exe zu laden und zu starten; der Launcher beendet sich dabei,
 * die Setup-.exe ersetzt die alte Version (feste Upgrade-UUID in build.gradle).
 * Nur in der installierten Fassung (jpackage setzt "jpackage.app-path"), nicht beim Entwickeln.
 * Test: Umgebungsvariable BLACKSPIRE_LAUNCHER_ALS_VERSION=0.0.1 taeuscht eine alte Version vor.
 *
 * Seit 0.16.0 offen statt versteckt: Liegt im Release zusaetzlich "BlackspireLauncher-Update.msi", startet der
 * Launcher nach dem Klick auf "Installieren" den Windows Installer mit sichtbarem Fortschritt (msiexec /passive)
 * und beendet sich. Kein Hilfsskript, kein PowerShell. Danach startet man den Launcher wieder selbst.
 * temp/update-version.txt merkt sich das Ziel; ist der Launcher beim naechsten Start noch alt, nimmt der
 * naechste Versuch die Setup-.exe.
 */
public final class SelfUpdate {
    public static final String ASSET = "BlackspireLauncher-Setup.exe";
    public static final String ASSET_MSI = "BlackspireLauncher-Update.msi";
    private static final String API = "https://api.github.com/repos/" + LauncherInfo.DOWNLOAD_REPO + "/releases/latest";

    /** sha256 kann null sein (aeltere GitHub-Antworten ohne "digest"). msi = Windows Installer statt Setup-.exe. */
    public record Update(String version, String url, long size, String sha256, boolean msi) {}

    /** Ergebnis des letzten Updates (aus temp/update-version.txt). */
    public record Ergebnis(boolean ok, String version, Path log) {}

    private static boolean msiGescheitert;

    private SelfUpdate() {}

    public static boolean installed() {
        return System.getProperty("jpackage.app-path") != null;
    }

    public static String currentVersion() {
        String test = System.getenv("BLACKSPIRE_LAUNCHER_ALS_VERSION");
        return test != null && !test.isBlank() ? test.trim() : LauncherInfo.VERSION;
    }

    /** Neuere Version oder null (auch null, wenn nicht installiert). */
    public static Update check() throws IOException {
        if (!installed()) return null;
        JsonObject rel = Http.getJson(API).getAsJsonObject();
        String tag = rel.get("tag_name").getAsString();
        if (!tag.startsWith("launcher-")) return null;
        String version = tag.substring("launcher-".length());
        if (compare(version, currentVersion()) <= 0) return null;
        Update setup = null, msi = null;
        for (JsonElement el : rel.getAsJsonArray("assets")) {
            JsonObject a = el.getAsJsonObject();
            String name = a.get("name").getAsString();
            boolean istMsi = ASSET_MSI.equals(name);
            if (!istMsi && !ASSET.equals(name)) continue;
            String digest = a.has("digest") && !a.get("digest").isJsonNull() ? a.get("digest").getAsString() : null;
            String sha256 = digest != null && digest.startsWith("sha256:") ? digest.substring(7) : null;
            Update u = new Update(version, a.get("browser_download_url").getAsString(), a.get("size").getAsLong(), sha256, istMsi);
            if (istMsi) msi = u; else setup = u;
        }
        // MSI nur unter Windows und nur, solange es beim letzten Mal nicht gescheitert ist
        boolean msiMoeglich = msi != null && !msiGescheitert && System.getProperty("os.name", "").startsWith("Windows");
        return msiMoeglich ? msi : setup;
    }

    /** Laedt Setup-.exe oder MSI nach <Launcher-Ordner>/temp und prueft Groesse und (falls bekannt) SHA-256. */
    public static Path download(Update u, LauncherPaths paths) throws IOException {
        Path target = paths.root.resolve("temp").resolve(u.msi()
                ? "BlackspireLauncher-Update-" + u.version() + ".msi" : "BlackspireLauncher-Setup-" + u.version() + ".exe");
        Http.download(u.url(), target, null, u.size());
        if (u.sha256() != null && !u.sha256().equalsIgnoreCase(sha256(target))) {
            Files.deleteIfExists(target);
            throw new IOException("Prüfsumme der Setup-Datei falsch, bitte später erneut versuchen.");
        }
        return target;
    }

    /** Startet die Setup-.exe (der Aufrufer beendet danach den Launcher). */
    public static void startSetup(Path exe) throws IOException {
        new ProcessBuilder(exe.toAbsolutePath().toString()).directory(exe.getParent().toFile()).start();
    }

    /**
     * Startet den Windows Installer mit sichtbarem Fortschrittsfenster (der Aufrufer beendet danach den Launcher).
     * Installiert wird in den Ordner, in dem der Launcher gerade liegt.
     */
    public static void startMsi(Update u, Path msi, LauncherPaths paths) throws IOException {
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath == null) throw new IOException("Das Update geht nur in der installierten Fassung.");
        Path temp = paths.root.resolve("temp");
        Files.createDirectories(temp);
        Files.writeString(temp.resolve("update-version.txt"), u.version());
        new ProcessBuilder(msiBefehl(msi.toAbsolutePath(), Path.of(appPath).toAbsolutePath().getParent(), temp.resolve("launcher-update.log")))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    /**
     * msiexec verlangt NAME="Wert mit Leerzeichen"; Java wuerde NAME="..." als Ganzes in Anfuehrungszeichen setzen.
     * Deshalb wird der Ordner an den Leerzeichen geteilt uebergeben - Java fuegt die Teile mit Leerzeichen zusammen.
     */
    static List<String> msiBefehl(Path msi, Path ordner, Path log) {
        List<String> cmd = new ArrayList<>(List.of("msiexec.exe", "/i", msi.toString(), "/passive", "/norestart", "/l*v", log.toString()));
        cmd.addAll(List.of(("INSTALLDIR=\"" + ordner + "\"").split(" ")));
        return cmd;
    }

    /** Liest und loescht den Merker des letzten Updates; null, wenn keins lief. */
    public static Ergebnis letztesErgebnis(LauncherPaths paths) {
        Path temp = paths.root.resolve("temp"), f = temp.resolve("update-version.txt");
        try {
            if (!Files.isRegularFile(f)) return null;
            String ziel = Files.readString(f).trim();
            Files.deleteIfExists(f);
            boolean ok = compare(currentVersion(), ziel) >= 0;
            if (ok) Files.deleteIfExists(temp.resolve("BlackspireLauncher-Update-" + ziel + ".msi"));
            else msiGescheitert = true;
            return new Ergebnis(ok, ziel, temp.resolve("launcher-update.log"));
        } catch (IOException e) {
            return null;
        }
    }

    /** Vergleicht Versionen wie 0.10.2 und 0.9.0 zahlenweise. */
    static int compare(String a, String b) {
        String[] x = a.split("[.\\-]"), y = b.split("[.\\-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("\\D", "")); } catch (NumberFormatException e) { return 0; }
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
