package blackspire.launcher.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CrashAnalyseTest {

    @Test
    void zuWenigSpeicher() {
        var d = CrashAnalyse.auswerten("java.lang.OutOfMemoryError: Java heap space", null, 1, 4096);
        assertEquals("Zu wenig Arbeitsspeicher", d.titel());
        assertTrue(d.erklaerung().contains("4 GB"));
    }

    @Test
    void fehlendeMod() {
        String forge = """
                Missing or unsupported mandatory dependencies:
                \tMod ID: 'geckolib', Requested by: 'untitled', Expected range: '[4.2,)', Actual version: '[MISSING]'
                \tMod ID: 'minecraft', Requested by: 'jei', Expected range: '[1.20.4,1.21)', Actual version: '1.20.1'
                """;
        var d = CrashAnalyse.auswerten(forge, null, 1, 4096);
        assertEquals("Eine Mod fehlt oder passt nicht", d.titel());
        assertTrue(d.erklaerung().contains("untitled braucht geckolib ([4.2,)) – fehlt"), d.erklaerung());
        assertTrue(d.erklaerung().contains("jei braucht minecraft ([1.20.4,1.21)) – vorhanden ist 1.20.1"), d.erklaerung());
    }

    @Test
    void doppelteMod() {
        var d = CrashAnalyse.auswerten("Found duplicate mods:\n\tMod ID: 'jei' from mod files: jei-15.2.jar, jei-15.3.jar\n", null, 1, 4096);
        assertEquals("Eine Mod ist doppelt vorhanden", d.titel());
        assertTrue(d.erklaerung().contains("jei-15.2.jar, jei-15.3.jar"));
    }

    @Test
    void grafiktreiber() {
        var d = CrashAnalyse.auswerten("# EXCEPTION_ACCESS_VIOLATION (0xc0000005)\n# C  [atio6axx.dll+0x1234]", Path.of("hs_err_pid42.log"), 1, 4096);
        assertEquals("Problem mit dem Grafiktreiber", d.titel());
        assertEquals("Problem mit dem Grafiktreiber",
                CrashAnalyse.auswerten("GLFW error 65542: WGL: The driver does not appear to support OpenGL", null, 1, 4096).titel());
    }

    @Test
    void verdaechtigeModsUndBeschreibung() {
        String bericht = """
                ---- Minecraft Crash Report ----
                Description: Ticking entity

                java.lang.NullPointerException: x
                -- Head --
                Thread: Server thread
                Suspected Mod:\s
                \tBlackspire Arcane Magic (untitled), Version: 1.4.0
                \t\tIssue tracker URL: https://example.invalid

                """;
        var d = CrashAnalyse.auswerten(bericht, Path.of("crash.txt"), -1, 4096);
        assertEquals("Minecraft ist abgestürzt", d.titel());
        assertTrue(d.erklaerung().contains("„Ticking entity“"));
        assertEquals(List.of("Blackspire Arcane Magic (untitled)"), d.verdaechtig());
        assertTrue(d.alsText().contains("Beteiligt: Blackspire Arcane Magic (untitled)"));
    }

    @Test
    void nurNeueBerichteZaehlen(@TempDir Path dir) throws Exception {
        Path cr = Files.createDirectories(dir.resolve("crash-reports"));
        Path alt = Files.writeString(cr.resolve("crash-2026-12-01_10.00.00-client.txt"), "alt");
        Files.setLastModifiedTime(alt, FileTime.fromMillis(System.currentTimeMillis() - 3_600_000));
        long start = System.currentTimeMillis();
        assertNull(CrashAnalyse.neuesterBericht(dir, start));
        assertFalse(CrashAnalyse.abgestuerzt(0, dir, start));
        Path neu = Files.writeString(cr.resolve("crash-2026-12-18_21.00.00-client.txt"), "Description: Rendering screen\n");
        assertEquals(neu, CrashAnalyse.neuesterBericht(dir, start));
        assertTrue(CrashAnalyse.abgestuerzt(0, dir, start));
        var d = CrashAnalyse.analysieren(dir, start, 0, 4096);
        assertEquals(neu, d.bericht());
        assertTrue(d.erklaerung().contains("Rendering screen"));
    }
}
