package blackspire.launcher.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Legt das Microsoft-Refresh-Token verschluesselt ab, damit sich der Spieler nicht bei jedem Start neu anmelden muss.
 *
 * Windows: Verschluesselung mit DPAPI (an das Windows-Benutzerkonto gebunden; andere Benutzer und andere PCs
 * koennen die Datei nicht lesen). Das Token wird ueber die Standardeingabe uebergeben, nie als Befehlszeile.
 * Andere Systeme: es wird nichts gespeichert, die Anmeldung gilt nur bis zum Schliessen des Launchers.
 * Passwoerter gibt es nicht: die Anmeldung passiert ausschliesslich auf der Microsoft-Seite.
 */
public final class KontoSpeicher {
    private final Path file;

    public KontoSpeicher(LauncherPaths paths) {
        this.file = paths.root.resolve("konto.dat");
    }

    public static boolean verfuegbar() { return Platform.OS.equals("windows"); }

    public boolean vorhanden() { return Files.isRegularFile(file); }

    public void speichern(String refreshToken) {
        if (!verfuegbar() || refreshToken == null) return;
        try {
            String blob = dpapi(true, refreshToken);
            Files.createDirectories(file.getParent());
            Files.writeString(file, blob, StandardCharsets.US_ASCII);
        } catch (IOException e) {
            // ohne Speicher bleibt nur die Anmeldung fuer diese Sitzung
        }
    }

    /** Gespeichertes Refresh-Token oder null. */
    public String laden() {
        if (!verfuegbar() || !vorhanden()) return null;
        try {
            String blob = Files.readString(file, StandardCharsets.US_ASCII).trim();
            if (blob.isEmpty()) return null;
            return dpapi(false, blob);
        } catch (IOException e) {
            return null;
        }
    }

    public void loeschen() {
        try { Files.deleteIfExists(file); } catch (IOException ignored) { }
    }

    /** schuetzen=true: Klartext -> Base64-DPAPI; false: Base64-DPAPI -> Klartext. */
    private static String dpapi(boolean schuetzen, String input) throws IOException {
        String script = "Add-Type -AssemblyName System.Security;"
                + "$i=[Console]::In.ReadToEnd().Trim();"
                + (schuetzen
                ? "$b=[Text.Encoding]::UTF8.GetBytes($i);"
                  + "$p=[Security.Cryptography.ProtectedData]::Protect($b,$null,'CurrentUser');"
                  + "[Console]::Out.Write([Convert]::ToBase64String($p))"
                : "$b=[Convert]::FromBase64String($i);"
                  + "$p=[Security.Cryptography.ProtectedData]::Unprotect($b,$null,'CurrentUser');"
                  + "[Console]::Out.Write([Text.Encoding]::UTF8.GetString($p))");
        Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                "-Command", script).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (OutputStream out = p.getOutputStream()) {
            out.write(input.getBytes(StandardCharsets.UTF_8));
        }
        String result;
        try (InputStream in = p.getInputStream()) {
            result = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
        try {
            if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IOException("DPAPI: Zeitüberschreitung"); }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("DPAPI unterbrochen", e);
        }
        if (p.exitValue() != 0 || result.isEmpty()) throw new IOException("DPAPI fehlgeschlagen");
        return result;
    }
}
