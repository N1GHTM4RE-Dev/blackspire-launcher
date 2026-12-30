package blackspire.launcher.core;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NeuigkeitenTest {

    @Test
    void ausReleases() {
        var rel = JsonParser.parseString("""
                [{"tag_name":"launcher-0.15.0","published_at":"2026-12-19T10:00:00Z","html_url":"https://github.com/x/y/releases/tag/launcher-0.15.0",
                  "body":"Setup fuer Windows.\\n\\nNeu in 0.15.0: Server-Status und Crash-Hilfe.\\nWeiterhin: ..."},
                 {"tag_name":"launcher-0.14.0","published_at":"2026-12-18T10:00:00Z","body":"Setup fuer Windows."},
                 {"tag_name":"pakete-2026-12-13-2001","published_at":"2026-12-13T19:00:00Z","body":"technisch"},
                 {"tag_name":"pakete-2026-12-13-1945","published_at":"2026-12-13T18:00:00Z","body":"technisch"}]
                """).getAsJsonArray();
        var list = Neuigkeiten.ausReleases(rel);
        assertEquals(2, list.size(), "Release ohne 'Neu in' und aeltere Paket-Staende fallen weg");
        assertEquals("Launcher 0.15.0", list.get(0).titel());
        assertEquals("Server-Status und Crash-Hilfe.", list.get(0).text());
        assertTrue(list.get(0).link().startsWith("https://"));
        assertEquals("arcane", list.get(1).bereich());
        assertEquals("Neuer Paket-Stand 2026-12-13-2001", list.get(1).titel());
    }

    @Test
    void ausDatei() {
        var root = JsonParser.parseString("""
                {"eintraege":[
                  {"datum":"2026-12-18","bereich":"tech","titel":"Neue Maschine","text":"Hochofen","link":"https://example.net"},
                  {"datum":"kaputt","bereich":"unbekannt","titel":"Ohne Datum","link":"javascript:alert(1)"},
                  {"titel":""}
                ]}""").getAsJsonObject();
        var list = Neuigkeiten.ausDatei(root);
        assertEquals(2, list.size());
        assertEquals("tech", list.get(0).bereich());
        assertTrue(list.get(0).zeitMs() > 0);
        assertEquals("studios", list.get(1).bereich());
        assertNull(list.get(1).link(), "nur https-Links");
    }

    @Test
    void changelogText() {
        String t = "## Neue Klassen\n- **Vampir** mit drei Wegen\n- Feuerbändiger";
        assertEquals("Vampir mit drei Wegen", Neuigkeiten.vorschau(t));
        assertEquals("Kurz.", Neuigkeiten.vorschau("Kurz."));
        assertEquals("Nur Titel", Neuigkeiten.vorschau("## Nur Titel"));
        var root = JsonParser.parseString("""
                {"eintraege":[{"datum":"2026-12-18T21:00","bereich":"arcane","titel":"Changelog","text":"a\\nb"}]}""").getAsJsonObject();
        var e = Neuigkeiten.ausDatei(root).get(0);
        assertEquals("a\nb", e.text());
        assertTrue(e.zeitMs() > Neuigkeiten.ausDatei(JsonParser.parseString("""
                {"eintraege":[{"datum":"2026-12-18","titel":"x"}]}""").getAsJsonObject()).get(0).zeitMs());
    }

    @Test
    void modChangelogAusPaketRelease() {
        var rel = JsonParser.parseString("""
                [{"tag_name":"pakete-2026-12-20-1800","published_at":"2026-12-20T17:00:00Z","html_url":"https://github.com/x/y/releases/tag/p2",
                  "body":"Paket-Stand 2026-12-20-1800 (Haupt-Repo: abc).\\n\\n## Was ist neu\\n# Drachen-Update\\n## Begleiter\\n- **Neu:** Eisdrache"},
                 {"tag_name":"pakete-2026-12-19-1800","published_at":"2026-12-19T17:00:00Z","html_url":"https://github.com/x/y/releases/tag/p1",
                  "body":"Paket-Stand 2026-12-19-1800.\\n\\n## Was ist neu\\n- Fehler behoben"},
                 {"tag_name":"pakete-2026-12-18-1800","published_at":"2026-12-18T17:00:00Z","body":"technisch"}]
                """).getAsJsonArray();
        var list = Neuigkeiten.ausReleases(rel);
        assertEquals(2, list.size(), "beide Mod-Changelogs, Paket ohne Changelog faellt weg (nicht der neueste)");
        assertEquals("mods", list.get(0).bereich());
        assertEquals("Drachen-Update", list.get(0).titel());
        assertEquals("## Begleiter\n- **Neu:** Eisdrache", list.get(0).text());
        assertTrue(list.get(1).titel().startsWith("Mod-Update "), list.get(1).titel());
        assertEquals("- Fehler behoben", list.get(1).text());
        assertNull(Neuigkeiten.modChangelog("nur technisch", 0, null));
    }
}
