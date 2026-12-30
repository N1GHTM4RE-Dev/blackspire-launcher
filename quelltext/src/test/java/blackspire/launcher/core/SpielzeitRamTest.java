package blackspire.launcher.core;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class SpielzeitRamTest {
    @Test
    void spielzeit() {
        Properties p = new Properties();
        Spielzeit.addieren(p, "pack:blackspire", 600);
        Spielzeit.addieren(p, "pack:blackspire", 3000);
        assertEquals(3600, Spielzeit.sekunden(p, "pack:blackspire"));
        assertEquals("", Spielzeit.text(30));
        assertEquals("12 Min.", Spielzeit.text(12 * 60));
        assertEquals("1 Std.", Spielzeit.text(3600));
        assertEquals("3 Std. 20 Min.", Spielzeit.text(3 * 3600 + 20 * 60));
        assertEquals("41 Std.", Spielzeit.text(41 * 3600 + 59 * 60));
        p.setProperty("spielzeit.kaputt", "abc");
        assertEquals(0, Spielzeit.sekunden(p, "kaputt"));
    }

    @Test
    void ram() {
        assertEquals(3, RamEmpfehlung.gb(6 * 1024));
        assertEquals(4, RamEmpfehlung.gb(8 * 1024 - 300));
        assertEquals(6, RamEmpfehlung.gb(16 * 1024));
        assertEquals(8, RamEmpfehlung.gb(32 * 1024));
        assertEquals(4, RamEmpfehlung.gb(0));
        assertFalse(RamEmpfehlung.hinweis(12, 16 * 1024).isEmpty());
        assertEquals("", RamEmpfehlung.hinweis(6, 16 * 1024));
        assertFalse(RamEmpfehlung.hinweis(2, 16 * 1024).isEmpty());
    }
}
