package blackspire.launcher.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class WeltenBackupTest {
    private static final Progress STILL = new Progress() {
        @Override public void step(String text) { }
        @Override public void progress(long done, long total) { }
        @Override public void log(String line) { }
    };

    @Test
    void sichertWeltenOhneSessionLock(@TempDir Path tmp) throws Exception {
        LauncherPaths paths = new LauncherPaths(tmp.resolve("launcher"));
        Path game = tmp.resolve("spiel");
        Path welt = Files.createDirectories(game.resolve("saves/Meine Welt/region"));
        Files.writeString(welt.getParent().resolve("level.dat"), "nbt");
        Files.writeString(welt.getParent().resolve("session.lock"), "x");
        Files.write(welt.resolve("r.0.0.mca"), new byte[200_000]);
        Files.createDirectories(game.resolve("saves/kein-level")); // ohne level.dat: keine Welt

        assertEquals(1, WeltenBackup.welten(game).size());
        Path zip = WeltenBackup.sichern(paths, "blackspire", game, STILL);
        assertNotNull(zip);
        List<String> namen = new ArrayList<>();
        try (ZipFile z = new ZipFile(zip.toFile())) { z.stream().forEach(e -> namen.add(e.getName())); }
        assertTrue(namen.contains("saves/Meine Welt/level.dat"), namen.toString());
        assertTrue(namen.contains("saves/Meine Welt/region/r.0.0.mca"));
        assertFalse(namen.stream().anyMatch(n -> n.endsWith("session.lock")));
    }

    @Test
    void ohneWeltenKeinZip(@TempDir Path tmp) throws Exception {
        assertNull(WeltenBackup.sichern(new LauncherPaths(tmp.resolve("l")), "x", tmp.resolve("leer"), STILL));
    }

    @Test
    void behaeltNurDieNeuesten(@TempDir Path tmp) throws Exception {
        LauncherPaths paths = new LauncherPaths(tmp);
        Path dir = Files.createDirectories(WeltenBackup.ordner(paths, "inst"));
        for (int i = 10; i < 25; i++) Files.writeString(dir.resolve("inst_2026-12-" + i + "_10-00-00.zip"), "z");
        Files.writeString(dir.resolve("fremd.zip"), "bleibt");
        WeltenBackup.aufraeumen(paths, "inst");
        List<Path> rest = WeltenBackup.backups(paths, "inst");
        assertEquals(WeltenBackup.BEHALTEN, rest.size());
        assertEquals("inst_2026-12-24_10-00-00.zip", rest.get(0).getFileName().toString());
        assertTrue(Files.exists(dir.resolve("fremd.zip")), "fremde Dateien bleiben");
    }
}
