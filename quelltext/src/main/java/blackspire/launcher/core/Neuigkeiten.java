package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Neuigkeiten auf dem Dashboard (seit 0.15.0, Doku docs/LAUNCHER.md "Neuigkeiten").
 * Quellen im oeffentlichen Download-Repo:
 *  1. neuigkeiten.json (frei vom Team gepflegt, Vorlage: packaging/neuigkeiten.vorlage.json), wenn vorhanden.
 *  2. Launcher-Releases: die Zeile "Neu in X: ..." aus der Release-Beschreibung; Paket-Releases als "Neuer Paket-Stand".
 * Ergebnis wird 30 Minuten zwischengespeichert (neuigkeiten-cache.json) und ohne Internet aus dem Speicher gezeigt.
 */
public final class Neuigkeiten {

    /** bereich: launcher, arcane, tech oder studios (bestimmt Bild und Schild). link darf null sein. */
    public record Eintrag(String bereich, String titel, String text, long zeitMs, String link) {}

    private static final String REPO = LauncherInfo.DOWNLOAD_REPO;
    private static final String DATEI = "https://raw.githubusercontent.com/" + REPO + "/main/neuigkeiten.json";
    private static final String RELEASES = "https://api.github.com/repos/" + REPO + "/releases?per_page=40";
    private static final long FRISCH_MS = 30 * 60 * 1000L;
    /** Ab dieser Zeile steht in Paket-Releases der Mod-Changelog fuer Spieler (seit 0.15.2, tools/veroeffentlichen.ps1). */
    static final Pattern WAS_IST_NEU = Pattern.compile("(?m)^##\\s*Was ist neu\\s*$");
    private static final java.time.format.DateTimeFormatter TAG = java.time.format.DateTimeFormatter.ofPattern("d. MMMM", java.util.Locale.GERMANY);
    private static final Pattern NEU_IN = Pattern.compile("(?m)^\\s*Neu in [^:]+:\\s*(.+)$");

    private Neuigkeiten() {}

    /** Laedt (oder nimmt den frischen Zwischenspeicher); bei Netzfehlern den alten Speicher, sonst leere Liste. */
    public static List<Eintrag> laden(LauncherPaths paths) {
        Path cache = paths.root.resolve("neuigkeiten-cache.json");
        try {
            if (Files.isRegularFile(cache) && System.currentTimeMillis() - Files.getLastModifiedTime(cache).toMillis() < FRISCH_MS) {
                return ausCache(Files.readString(cache, StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException ignored) {
            // kaputter Speicher: neu laden
        }
        try {
            List<Eintrag> out = new ArrayList<>();
            try {
                out.addAll(ausDatei(JsonParser.parseString(Http.getString(DATEI)).getAsJsonObject()));
            } catch (IOException | RuntimeException e) {
                // neuigkeiten.json gibt es (noch) nicht: nur Releases
            }
            out.addAll(ausReleases(Http.getJson(RELEASES).getAsJsonArray()));
            out.sort(Comparator.comparingLong(Eintrag::zeitMs).reversed());
            if (out.size() > 20) out = new ArrayList<>(out.subList(0, 20));
            Files.createDirectories(paths.root);
            Files.writeString(cache, alsJson(out), StandardCharsets.UTF_8);
            return out;
        } catch (IOException | RuntimeException e) {
            try {
                return Files.isRegularFile(cache) ? ausCache(Files.readString(cache, StandardCharsets.UTF_8)) : List.of();
            } catch (IOException | RuntimeException e2) {
                return List.of();
            }
        }
    }

    /** {"eintraege":[{"datum":"2026-12-18","bereich":"arcane","titel":"...","text":"...","link":"https://..."}]} */
    public static List<Eintrag> ausDatei(JsonObject root) {
        List<Eintrag> out = new ArrayList<>();
        if (!root.has("eintraege")) return out;
        for (JsonElement el : root.getAsJsonArray("eintraege")) {
            JsonObject o = el.getAsJsonObject();
            String titel = str(o, "titel");
            if (titel.isEmpty()) continue;
            long zeit;
            try {
                String d = str(o, "datum"); // "2026-12-18" oder mit Uhrzeit "2026-12-18T21:00"
                java.time.LocalDateTime t = d.contains("T") ? java.time.LocalDateTime.parse(d) : LocalDate.parse(d).atTime(12, 0);
                zeit = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            } catch (RuntimeException e) {
                zeit = 0;
            }
            String link = str(o, "link");
            out.add(new Eintrag(bereich(str(o, "bereich")), titel, str(o, "text"), zeit,
                    link.startsWith("https://") ? link : null));
        }
        return out;
    }

    static List<Eintrag> ausReleases(JsonArray rel) {
        List<Eintrag> out = new ArrayList<>();
        boolean paketGezeigt = false;
        for (JsonElement el : rel) {
            JsonObject r = el.getAsJsonObject();
            if (r.has("draft") && r.get("draft").getAsBoolean()) continue;
            String tag = str(r, "tag_name");
            long zeit = r.has("published_at") && !r.get("published_at").isJsonNull()
                    ? Instant.parse(r.get("published_at").getAsString()).toEpochMilli() : 0;
            String link = str(r, "html_url");
            if (tag.startsWith("launcher-")) {
                Matcher m = NEU_IN.matcher(str(r, "body"));
                if (!m.find()) continue; // alte Releases ohne Spielertext auslassen
                out.add(new Eintrag("launcher", "Launcher " + tag.substring(9), m.group(1).trim(), zeit,
                        link.startsWith("https://") ? link : null));
            } else if (tag.startsWith("pakete-")) {
                Eintrag mod = modChangelog(str(r, "body"), zeit, link);
                if (mod != null) out.add(mod); // jedes Mod-Update mit Changelog
                else if (!paketGezeigt) out.add(new Eintrag("arcane", "Neuer Paket-Stand " + tag.substring(7),
                        "Neue Mod-Dateien für Blackspire Arcane – der Launcher lädt sie beim nächsten Spielstart automatisch.", zeit, null));
                paketGezeigt = true; // ohne Changelog nur der neueste Paket-Stand
            }
        }
        return out;
    }

    /**
     * Mod-Changelog aus einem Paket-Release: alles nach "## Was ist neu". Eine erste Zeile "# Titel" wird zum Titel,
     * sonst "Mod-Update 18. Dezember". Ohne Abschnitt: null.
     */
    static Eintrag modChangelog(String body, long zeit, String link) {
        Matcher m = WAS_IST_NEU.matcher(body == null ? "" : body);
        if (!m.find()) return null;
        String text = body.substring(m.end()).strip();
        if (text.isEmpty()) return null;
        String titel = "Mod-Update" + (zeit > 0 ? " " + Instant.ofEpochMilli(zeit).atZone(ZoneId.systemDefault()).format(TAG) : "");
        String[] z = text.split("\\R", 2);
        if (z[0].startsWith("# ")) {
            titel = z[0].substring(2).trim();
            text = z.length > 1 ? z[1].strip() : "";
        }
        return new Eintrag("mods", titel, text, zeit, link != null && link.startsWith("https://") ? link : null);
    }

    /**
     * Erste Inhaltszeile als Vorschau fuer die Dashboard-Zeile (ohne "## ", "- ", "**").
     * Mehrzeilige Texte (Changelogs, seit 0.15.1) zeigt der Launcher beim Anklicken komplett.
     */
    public static String vorschau(String text) {
        if (text == null) return "";
        for (String z : text.split("\\R")) {
            String s = ohneZeichen(z);
            if (!s.isEmpty() && !z.trim().startsWith("#")) return s;
        }
        for (String z : text.split("\\R")) if (!ohneZeichen(z).isEmpty()) return ohneZeichen(z);
        return "";
    }

    /** Entfernt einfache Auszeichnung: fuehrende "#", "-", "•" und "**". */
    public static String ohneZeichen(String zeile) {
        return zeile.trim().replaceFirst("^(#+|[-•*])\\s+", "").replace("**", "").trim();
    }

    private static String bereich(String b) {
        return switch (b) {
            case "launcher", "arcane", "tech", "mods" -> b;
            default -> "studios";
        };
    }

    private static String alsJson(List<Eintrag> list) {
        JsonArray arr = new JsonArray();
        for (Eintrag e : list) {
            JsonObject o = new JsonObject();
            o.addProperty("bereich", e.bereich());
            o.addProperty("titel", e.titel());
            o.addProperty("text", e.text());
            o.addProperty("zeit", e.zeitMs());
            if (e.link() != null) o.addProperty("link", e.link());
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("eintraege", arr);
        return root.toString();
    }

    private static List<Eintrag> ausCache(String json) {
        List<Eintrag> out = new ArrayList<>();
        for (JsonElement el : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("eintraege")) {
            JsonObject o = el.getAsJsonObject();
            out.add(new Eintrag(str(o, "bereich"), str(o, "titel"), str(o, "text"), o.get("zeit").getAsLong(),
                    o.has("link") ? o.get("link").getAsString() : null));
        }
        return out;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString().trim() : "";
    }
}
