package blackspire.launcher.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.naming.directory.Attribute;
import javax.naming.directory.InitialDirContext;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;

/**
 * Server-Status wie in der Mehrspieler-Liste von Minecraft (seit 0.15.0, Doku docs/LAUNCHER.md "Server").
 * "Server List Ping": Handshake + Statusanfrage ueber TCP, Antwort ist JSON mit Spielerzahl, Version und Beschreibung.
 * Ohne Port wird wie im Spiel zuerst der DNS-Eintrag _minecraft._tcp.<host> gesucht, sonst Port 25565.
 * Die Adresse kommt aus den Einstellungen ("server.adresse") - sie steht bewusst nicht im Repo.
 */
public final class ServerStatus {

    /** online=false: nicht erreichbar (fehler sagt warum). namen = Beispielspieler, die der Server mitschickt. */
    public record Status(boolean online, int spieler, int max, String version, String motd, long pingMs,
                         List<String> namen, String fehler) {
        static Status offline(String fehler) { return new Status(false, 0, 0, "", "", -1, List.of(), fehler); }
    }

    /** Host und Port; port -1 = nicht angegeben. */
    public record Ziel(String host, int port) {}

    private ServerStatus() {}

    /** Zerlegt "host", "host:port" oder "[ipv6]:port". */
    public static Ziel parse(String adresse) {
        String a = adresse == null ? "" : adresse.trim();
        if (a.isEmpty()) throw new IllegalArgumentException("Keine Serveradresse eingetragen.");
        if (a.startsWith("[")) {
            int end = a.indexOf(']');
            String host = a.substring(1, end);
            int port = a.length() > end + 2 && a.charAt(end + 1) == ':' ? Integer.parseInt(a.substring(end + 2)) : -1;
            return new Ziel(host, port);
        }
        int c = a.lastIndexOf(':');
        if (c > 0 && a.indexOf(':') == c) {
            String p = a.substring(c + 1);
            if (!p.matches("\\d{1,5}")) throw new IllegalArgumentException("Port muss eine Zahl sein: " + p);
            return new Ziel(a.substring(0, c), Integer.parseInt(p));
        }
        return new Ziel(a, -1);
    }

    /** Prueft die Eingabe in den Einstellungen; null = in Ordnung (leer ist auch in Ordnung). */
    public static String pruefe(String adresse) {
        if (adresse == null || adresse.isBlank()) return null;
        if (adresse.contains(" ") || adresse.contains("/")) return "Serveradresse ohne Leerzeichen und ohne „/“ eingeben, z. B. play.example.net oder 1.2.3.4:25565.";
        try {
            Ziel z = parse(adresse);
            if (z.port() == 0 || z.port() > 65535) return "Port zwischen 1 und 65535.";
            return null;
        } catch (RuntimeException e) {
            return e.getMessage();
        }
    }

    /** Fragt den Server ab; wirft nie, sondern liefert Status.offline mit Grund. */
    public static Status abfragen(String adresse, int timeoutMs) {
        Ziel z;
        try {
            z = aufloesen(parse(adresse));
        } catch (RuntimeException e) {
            return Status.offline(e.getMessage());
        }
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(z.host(), z.port()), timeoutMs);
            s.setSoTimeout(timeoutMs);
            OutputStream out = s.getOutputStream();
            DataInputStream in = new DataInputStream(s.getInputStream());

            ByteArrayOutputStream hs = new ByteArrayOutputStream();
            hs.write(0x00);                       // Paket: Handshake
            varInt(hs, 763);                      // Protokoll (1.20.1); der Status klappt mit jeder Zahl
            string(hs, z.host());
            hs.write((z.port() >> 8) & 0xFF);
            hs.write(z.port() & 0xFF);
            varInt(hs, 1);                        // naechster Zustand: Status
            paket(out, hs.toByteArray());
            paket(out, new byte[]{0x00});         // Statusanfrage
            out.flush();

            long t0 = System.nanoTime();
            readVarInt(in);                       // Laenge
            int id = readVarInt(in);
            if (id != 0x00) return Status.offline("Unerwartete Antwort vom Server.");
            int len = readVarInt(in);
            if (len <= 0 || len > 1 << 20) return Status.offline("Unerwartete Antwort vom Server.");
            byte[] buf = new byte[len];
            in.readFully(buf);
            long ping = (System.nanoTime() - t0) / 1_000_000;
            return auswerten(new String(buf, StandardCharsets.UTF_8), ping);
        } catch (java.net.SocketTimeoutException e) {
            return Status.offline("Server antwortet nicht.");
        } catch (java.net.UnknownHostException e) {
            return Status.offline("Adresse nicht gefunden.");
        } catch (IOException e) {
            return Status.offline("Server nicht erreichbar.");
        }
    }

    static Status auswerten(String json, long ping) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        int on = 0, max = 0;
        List<String> namen = new ArrayList<>();
        if (o.has("players")) {
            JsonObject p = o.getAsJsonObject("players");
            on = p.has("online") ? p.get("online").getAsInt() : 0;
            max = p.has("max") ? p.get("max").getAsInt() : 0;
            if (p.has("sample")) for (JsonElement e : p.getAsJsonArray("sample")) {
                JsonObject s = e.getAsJsonObject();
                if (s.has("name") && namen.size() < 10) namen.add(s.get("name").getAsString().replaceAll("§.", "").trim());
            }
        }
        String version = o.has("version") && o.getAsJsonObject("version").has("name")
                ? o.getAsJsonObject("version").get("name").getAsString() : "";
        return new Status(true, on, max, version, text(o.get("description")), ping, namen, null);
    }

    /** Beschreibung kann Text oder Text-Komponente (mit "extra") sein; Farbcodes (§x) entfernen. */
    static String text(JsonElement e) {
        if (e == null || e.isJsonNull()) return "";
        StringBuilder sb = new StringBuilder();
        sammeln(e, sb);
        return sb.toString().replaceAll("§.", "").trim();
    }

    private static void sammeln(JsonElement e, StringBuilder sb) {
        if (e.isJsonPrimitive()) { sb.append(e.getAsString()); return; }
        if (e.isJsonArray()) { for (JsonElement x : e.getAsJsonArray()) sammeln(x, sb); return; }
        JsonObject o = e.getAsJsonObject();
        if (o.has("text")) sb.append(o.get("text").getAsString());
        if (o.has("extra")) sammeln(o.get("extra"), sb);
    }

    /** Ohne Port: SRV-Eintrag _minecraft._tcp.<host> wie im Spiel, sonst 25565. */
    static Ziel aufloesen(Ziel z) {
        if (z.port() > 0) return z;
        if (!z.host().matches("[0-9.]+") && z.host().contains(".")) {
            try {
                Hashtable<String, String> env = new Hashtable<>();
                env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
                env.put("com.sun.jndi.dns.timeout.initial", "1500");
                env.put("com.sun.jndi.dns.timeout.retries", "1");
                Attribute a = new InitialDirContext(env).getAttributes("_minecraft._tcp." + z.host(), new String[]{"SRV"}).get("SRV");
                if (a != null && a.size() > 0) {
                    String[] p = a.get(0).toString().trim().split("\\s+"); // prio gewicht port ziel
                    String host = p[3].endsWith(".") ? p[3].substring(0, p[3].length() - 1) : p[3];
                    return new Ziel(host, Integer.parseInt(p[2]));
                }
            } catch (Exception ignored) {
                // kein SRV-Eintrag: normaler Port
            }
        }
        return new Ziel(z.host(), 25565);
    }

    private static void paket(OutputStream out, byte[] data) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        varInt(b, data.length);
        b.write(data);
        out.write(b.toByteArray());
    }

    private static void string(ByteArrayOutputStream b, String s) {
        byte[] d = s.getBytes(StandardCharsets.UTF_8);
        varInt(b, d.length);
        b.write(d, 0, d.length);
    }

    static void varInt(ByteArrayOutputStream b, int v) {
        while ((v & ~0x7F) != 0) { b.write((v & 0x7F) | 0x80); v >>>= 7; }
        b.write(v);
    }

    static int readVarInt(DataInputStream in) throws IOException {
        int v = 0, n = 0, b;
        do {
            b = in.readUnsignedByte();
            v |= (b & 0x7F) << (7 * n++);
            if (n > 5) throw new IOException("VarInt zu lang");
        } while ((b & 0x80) != 0);
        return v;
    }
}
