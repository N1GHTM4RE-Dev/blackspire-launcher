package blackspire.launcher.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Discord-Status "spielt Blackspire Arcane" (Rich Presence, seit 0.15.0, Doku docs/LAUNCHER.md "Discord-Status").
 * Spricht direkt mit der Discord-App auf dem PC ueber deren lokale Schnittstelle (Named Pipe \\.\pipe\discord-ipc-N):
 * Rahmen = Opcode (int32, little endian) + Laenge (int32) + JSON. Nichts geht dabei ins Internet.
 * Braucht eine eigene Discord-Anwendung (Client-ID, kein Geheimnis) in /blackspire/launcher/discord.properties;
 * leer = aus. Ohne laufendes Discord passiert einfach nichts. Alles laeuft in einem eigenen Faden.
 */
public final class DiscordStatus {
    private static final int HANDSHAKE = 0, FRAME = 1, CLOSE = 2;

    private final String clientId;
    private final ExecutorService faden = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "discord-status");
        t.setDaemon(true);
        return t;
    });
    private RandomAccessFile pipe;
    private volatile boolean aktiv = true;

    public DiscordStatus(String clientId) {
        this.clientId = clientId == null ? "" : clientId.trim();
    }

    /** Client-ID aus discord.properties (nur Ziffern), sonst "". */
    public static String clientIdAusRessource() {
        try (InputStream in = DiscordStatus.class.getResourceAsStream("/blackspire/launcher/discord.properties")) {
            if (in == null) return "";
            Properties p = new Properties();
            p.load(in);
            String id = p.getProperty("clientId", "").trim();
            return id.matches("\\d{17,20}") ? id : "";
        } catch (IOException e) {
            return "";
        }
    }

    public boolean konfiguriert() {
        return clientId.matches("\\d{17,20}");
    }

    public void setAktiv(boolean a) {
        aktiv = a;
        if (!a) loeschen();
    }

    /** Zeigt "details" (z. B. Blackspire Arcane) und "state" (z. B. Auf dem Server) mit Spielzeit seit startMs. */
    public void zeigen(String details, String state, long startMs) {
        if (!aktiv || !konfiguriert()) return;
        faden.submit(() -> {
            JsonObject activity = new JsonObject();
            activity.addProperty("details", kurz(details));
            if (state != null && !state.isBlank()) activity.addProperty("state", kurz(state));
            JsonObject ts = new JsonObject();
            ts.addProperty("start", startMs / 1000);
            activity.add("timestamps", ts);
            JsonObject assets = new JsonObject();
            assets.addProperty("large_image", "logo");          // Bild "logo" in der Discord-Anwendung hochladen
            assets.addProperty("large_text", "Blackspire Launcher");
            activity.add("assets", assets);
            senden(activity);
        });
    }

    /** Status entfernen (Spiel beendet). */
    public void loeschen() {
        if (!konfiguriert()) return;
        faden.submit(() -> senden(null));
    }

    private void senden(JsonObject activity) {
        try {
            if (pipe == null && !verbinden()) return;
            JsonObject args = new JsonObject();
            args.addProperty("pid", ProcessHandle.current().pid());
            if (activity != null) args.add("activity", activity);
            JsonObject cmd = new JsonObject();
            cmd.addProperty("cmd", "SET_ACTIVITY");
            cmd.add("args", args);
            cmd.addProperty("nonce", UUID.randomUUID().toString());
            schreiben(FRAME, cmd);
            lesen(); // Antwort abholen, damit die Leitung nicht vollaeuft
        } catch (IOException | RuntimeException e) {
            schliessen(); // Discord beendet oder neu gestartet: beim naechsten Mal neu verbinden
        }
    }

    /** Sucht discord-ipc-0..9 und meldet sich an; true bei READY. */
    boolean verbinden() {
        for (int i = 0; i < 10; i++) {
            try {
                pipe = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
            } catch (IOException e) {
                continue;
            }
            try {
                JsonObject hs = new JsonObject();
                hs.addProperty("v", 1);
                hs.addProperty("client_id", clientId);
                schreiben(HANDSHAKE, hs);
                Antwort a = lesen();
                if (a.opcode == FRAME && a.json.contains("\"READY\"")) return true;
            } catch (IOException | RuntimeException e) {
                // naechste Pipe
            }
            schliessen();
        }
        return false;
    }

    /** Ergebnis der Anmeldung als Text (fuer Tests/Protokoll), z. B. "READY" oder die Fehlermeldung von Discord. */
    public String anmeldenTest() {
        try {
            pipe = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-0", "rw");
            JsonObject hs = new JsonObject();
            hs.addProperty("v", 1);
            hs.addProperty("client_id", clientId);
            schreiben(HANDSHAKE, hs);
            Antwort a = lesen();
            JsonObject o = JsonParser.parseString(a.json).getAsJsonObject();
            return a.opcode + " " + (o.has("evt") && !o.get("evt").isJsonNull() ? o.get("evt").getAsString()
                    : o.has("message") ? o.get("message").getAsString() : a.json);
        } catch (IOException e) {
            return "keine Verbindung: " + e.getMessage();
        } finally {
            schliessen();
        }
    }

    private record Antwort(int opcode, String json) {}

    private void schreiben(int opcode, JsonObject json) throws IOException {
        byte[] data = json.toString().getBytes(StandardCharsets.UTF_8);
        ByteBuffer b = ByteBuffer.allocate(8 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(opcode).putInt(data.length).put(data);
        pipe.write(b.array());
    }

    private Antwort lesen() throws IOException {
        byte[] head = new byte[8];
        pipe.readFully(head);
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        int op = b.getInt(), len = b.getInt();
        if (len < 0 || len > 1 << 20) throw new IOException("Unerwartete Antwort von Discord");
        byte[] data = new byte[len];
        pipe.readFully(data);
        if (op == CLOSE) {
            String text = new String(data, StandardCharsets.UTF_8);
            schliessen();
            return new Antwort(op, text);
        }
        return new Antwort(op, new String(data, StandardCharsets.UTF_8));
    }

    private void schliessen() {
        try {
            if (pipe != null) pipe.close();
        } catch (IOException ignored) {
            // egal
        }
        pipe = null;
    }

    private static String kurz(String s) {
        return s.length() <= 120 ? s : s.substring(0, 117) + "...";
    }
}
