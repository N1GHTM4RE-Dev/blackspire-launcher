package blackspire.launcher.core;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ServerStatusTest {

    @Test
    void adressenZerlegen() {
        assertEquals(new ServerStatus.Ziel("play.example.net", -1), ServerStatus.parse("play.example.net"));
        assertEquals(new ServerStatus.Ziel("1.2.3.4", 25570), ServerStatus.parse(" 1.2.3.4:25570 "));
        assertEquals(new ServerStatus.Ziel("::1", 25565), ServerStatus.parse("[::1]:25565"));
        assertNull(ServerStatus.pruefe(""));
        assertNull(ServerStatus.pruefe("mc.example.net:25565"));
        assertNotNull(ServerStatus.pruefe("mc example"));
        assertNotNull(ServerStatus.pruefe("mc.example.net:abc"));
        assertNotNull(ServerStatus.pruefe("mc.example.net:70000"));
    }

    @Test
    void varIntHinUndZurueck() throws Exception {
        for (int v : new int[]{0, 1, 127, 128, 255, 25565, 2097151, Integer.MAX_VALUE}) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            ServerStatus.varInt(b, v);
            assertEquals(v, ServerStatus.readVarInt(new DataInputStream(new ByteArrayInputStream(b.toByteArray()))));
        }
    }

    @Test
    void antwortAuswerten() {
        ServerStatus.Status s = ServerStatus.auswerten("{\"version\":{\"name\":\"1.20.1\",\"protocol\":763},"
                + "\"players\":{\"max\":20,\"online\":2,\"sample\":[{\"name\":\"Leon\",\"id\":\"x\"}]},"
                + "\"description\":{\"text\":\"§5Blackspire \",\"extra\":[{\"text\":\"Arcane\"}]}}", 42);
        assertTrue(s.online());
        assertEquals(2, s.spieler());
        assertEquals(20, s.max());
        assertEquals("1.20.1", s.version());
        assertEquals("Blackspire Arcane", s.motd());
        assertEquals(List.of("Leon"), s.namen());
        assertEquals("einfach", ServerStatus.text(JsonParser.parseString("\"einfach\"")));
    }

    @Test
    void beitretenArgumente() {
        var neu = JsonParser.parseString("{\"arguments\":{\"game\":[{\"rules\":[{\"features\":{\"is_quick_play_multiplayer\":true}}],"
                + "\"value\":[\"--quickPlayMultiplayer\",\"${quickPlayMultiplayer}\"]}]}}").getAsJsonObject();
        var alt = JsonParser.parseString("{\"minecraftArguments\":\"--username ${auth_player_name}\"}").getAsJsonObject();
        assertEquals(List.of("--quickPlayMultiplayer", "mc.example.net:25570"), GameLauncher.joinArgs(neu, "mc.example.net:25570"));
        assertEquals(List.of("--quickPlayMultiplayer", "mc.example.net"), GameLauncher.joinArgs(neu, "mc.example.net"));
        assertEquals(List.of("--server", "mc.example.net", "--port", "25565"), GameLauncher.joinArgs(alt, "mc.example.net"));
        assertEquals(List.of(), GameLauncher.joinArgs(neu, null));
    }

    @Test
    void nichtErreichbarWirftNicht() {
        ServerStatus.Status s = ServerStatus.abfragen("127.0.0.1:1", 1500);
        assertFalse(s.online());
        assertNotNull(s.fehler());
    }
}
