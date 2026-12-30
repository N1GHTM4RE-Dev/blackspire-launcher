package blackspire.launcher.core;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Prueft die Mojang-Vorgaben, die ohne echtes Microsoft-Konto pruefbar sind. */
class AnmeldungTest {

    @Test
    void besitzNurMitJavaEditionBerechtigung() {
        assertTrue(MicrosoftAuth.ownsJavaEdition(JsonParser.parseString(
                "{\"items\":[{\"name\":\"product_minecraft\"},{\"name\":\"game_minecraft\"}]}").getAsJsonObject()));
        assertTrue(MicrosoftAuth.ownsJavaEdition(JsonParser.parseString(
                "{\"items\":[{\"name\":\"game_minecraft\"}]}").getAsJsonObject()));
        assertFalse(MicrosoftAuth.ownsJavaEdition(JsonParser.parseString("{\"items\":[]}").getAsJsonObject()));
        assertFalse(MicrosoftAuth.ownsJavaEdition(JsonParser.parseString(
                "{\"items\":[{\"name\":\"product_minecraft_bedrock\"}]}").getAsJsonObject()));
        assertFalse(MicrosoftAuth.ownsJavaEdition(JsonParser.parseString("{}").getAsJsonObject()));
        assertFalse(MicrosoftAuth.ownsJavaEdition(null));
    }

    @Test
    void keinOfflineKontoMoeglich() {
        // Account darf nur ueber Konto (nach Besitzpruefung) entstehen: keine oeffentlichen Fabrikmethoden
        for (Method m : Account.class.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers())) {
                assertFalse(Modifier.isPublic(m.getModifiers()), "oeffentliche Fabrik: " + m.getName());
                assertFalse(m.getName().toLowerCase().contains("offline"), "Offline-Konto: " + m.getName());
            }
        }
    }

    @Test
    void kontoTextEnthaeltKeinToken() {
        Account a = Account.verified(new MicrosoftAuth.Session("Spieler", "0123", "geheimes-token-123456", "", 0));
        assertFalse(a.toString().contains("geheimes-token"));
    }

    @Test
    void spielstartOhneAnmeldungVerweigert(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        Konto k = new Konto(new LauncherPaths(dir));
        assertFalse(k.angemeldet());
        assertNull(k.aktuell());
        assertThrows(MicrosoftAuth.AuthException.class, () -> k.fuerSpielstart(s -> { }));
    }

    @Test
    void launchServiceVerweigertOhneKonto(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        LaunchService s = new LaunchService(new LauncherPaths(dir));
        // launchVanilla laedt erst Mojang-Dateien; hier nur die Schutzabfrage ueber den privaten Start pruefen
        Exception e = assertThrows(Exception.class, () -> {
            Method start = LaunchService.class.getDeclaredMethod("start", VanillaInstaller.Prepared.class, Account.class,
                    java.nio.file.Path.class, int.class, String.class, Progress.class);
            start.setAccessible(true);
            try {
                start.invoke(s, null, null, dir, 1024, "Test", Progress.CONSOLE);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw (Exception) ite.getCause();
            }
        });
        assertTrue(e.getMessage().contains("Kein angemeldetes Microsoft-Konto"));
    }

    @Test
    void tokenWirdImProtokollErsetzt() throws Exception {
        Method r = LaunchService.class.getDeclaredMethod("redacted", Progress.class, String.class);
        r.setAccessible(true);
        List<String> lines = new ArrayList<>();
        Progress sink = new Progress() {
            @Override public void step(String text) { lines.add(text); }
            @Override public void progress(long done, long total) { }
            @Override public void log(String line) { lines.add(line); }
        };
        Progress p = (Progress) r.invoke(null, sink, "eyJgeheim.token.wert");
        p.log("--accessToken eyJgeheim.token.wert --version 1.20.1");
        assertEquals("--accessToken *** --version 1.20.1", lines.get(0));
    }

    @Test
    void clientIdNurAlsGueltigeGuid() {
        String id = MicrosoftAuth.clientId();
        assertTrue(id.isEmpty() || id.matches("[0-9a-fA-F-]{36}"));
        assertEquals(!id.isEmpty(), MicrosoftAuth.configured());
    }

    @Test
    void tokenVerschluesseltGespeichert(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(KontoSpeicher.verfuegbar(), "nur Windows (DPAPI)");
        KontoSpeicher k = new KontoSpeicher(new LauncherPaths(dir));
        k.speichern("M.C123_test-refresh-token!");
        assertTrue(k.vorhanden());
        String datei = java.nio.file.Files.readString(dir.resolve("konto.dat"));
        assertFalse(datei.contains("test-refresh-token"), "Klartext in der Datei");
        assertEquals("M.C123_test-refresh-token!", k.laden());
        k.loeschen();
        assertFalse(k.vorhanden());
    }
}
