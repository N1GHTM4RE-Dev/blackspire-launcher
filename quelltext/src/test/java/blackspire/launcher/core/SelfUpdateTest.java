package blackspire.launcher.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SelfUpdateTest {
    @Test
    void vergleichtVersionenZahlenweise() {
        assertTrue(SelfUpdate.compare("0.16.0", "0.15.3") > 0);
        assertTrue(SelfUpdate.compare("0.9.0", "0.10.2") < 0);
        assertEquals(0, SelfUpdate.compare("1.0", "1.0.0"));
    }

    /** Das Update laeuft sichtbar ueber den Windows Installer, nie ueber PowerShell oder versteckt. */
    @Test
    void updateIstOffen() {
        List<String> cmd = SelfUpdate.msiBefehl(Path.of("C:\\t\\u.msi"), Path.of("C:\\Program Files\\Blackspire Launcher"), Path.of("C:\\t\\u.log"));
        assertEquals("msiexec.exe", cmd.get(0));
        assertTrue(cmd.contains("/passive"));
        assertFalse(cmd.contains("/qn"));
        assertTrue(String.join(" ", cmd).endsWith("INSTALLDIR=\"C:\\Program Files\\Blackspire Launcher\""));
        assertNull(SelfUpdate.class.getResource("/blackspire/launcher/launcher-update.ps1"));
    }

    /** Fehlende MSI-Datei: Code 1619 heisst "Paket nicht gefunden" - die Befehlszeile selbst (1639) ist also gueltig. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void msiexecVerstehtOrdnerMitLeerzeichen(@TempDir Path dir) throws Exception {
        List<String> cmd = new ArrayList<>(SelfUpdate.msiBefehl(dir.resolve("gibt es nicht.msi"), Path.of("C:\\Ordner mit  Leer\\Blackspire Launcher"), dir.resolve("u.log")));
        cmd.set(cmd.indexOf("/passive"), "/qn");      // im Test ohne Fenster
        Process p = new ProcessBuilder(cmd).start();
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        assertEquals(1619, p.exitValue());
    }

    @Test
    void merktSichObDasUpdateAnkam(@TempDir Path dir) throws Exception {
        LauncherPaths paths = new LauncherPaths(dir);
        assertNull(SelfUpdate.letztesErgebnis(paths));
        Path temp = Files.createDirectories(dir.resolve("temp"));
        Files.writeString(temp.resolve("update-version.txt"), "999.0.0");
        assertFalse(SelfUpdate.letztesErgebnis(paths).ok());
        Files.writeString(temp.resolve("update-version.txt"), LauncherInfo.VERSION);
        assertTrue(SelfUpdate.letztesErgebnis(paths).ok());
        assertNull(SelfUpdate.letztesErgebnis(paths));
    }
}
