package blackspire.launcher.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Crash-Hilfe (seit 0.15.0, Doku docs/LAUNCHER.md "Crash-Hilfe").
 * Nach einem Absturz liest der Launcher den neuesten Absturzbericht (crash-reports/, hs_err_pid*.log)
 * und das Ende von logs/latest.log und uebersetzt bekannte Muster in einfache Worte.
 * Unbekanntes wird nicht geraten: dann steht nur die Beschreibung aus dem Bericht da.
 */
public final class CrashAnalyse {

    /** bericht = Datei zum Oeffnen/Kopieren (kann null sein), verdaechtig = Mod-Namen/-IDs. */
    public record Diagnose(String titel, String erklaerung, String tipp, Path bericht, List<String> verdaechtig) {
        public String alsText() {
            StringBuilder sb = new StringBuilder(titel).append("\n").append(erklaerung);
            if (!tipp.isEmpty()) sb.append("\n\nTipp: ").append(tipp);
            if (!verdaechtig.isEmpty()) sb.append("\n\nBeteiligt: ").append(String.join(", ", verdaechtig));
            return sb.toString();
        }
    }

    private static final Pattern FEHLENDE_MOD = Pattern.compile(
            "Mod ID: '([^']+)', Requested by: '([^']+)', Expected range: '([^']*)', Actual version: '([^']*)'");
    private static final Pattern MIXIN_MOD = Pattern.compile("(?:Mixin apply for mod|from mod) ([a-z0-9_\\-]+)");
    /** Eintrag unter "Suspected Mod(s):" in Forge-Berichten: "Name (modid), Version: x". */
    private static final Pattern MOD_EINTRAG = Pattern.compile("([^\\t\\n:,()]+?) \\(([a-z0-9_\\-]+)\\), Version: ");
    private static final Pattern BESCHREIBUNG = Pattern.compile("^Description: (.+)$", Pattern.MULTILINE);
    private static final Pattern KLASSENVERSION = Pattern.compile("class file version (\\d+)\\.0");
    /** Forge: "Found duplicate mods:" + "Mod ID: 'jei' from mod files: a.jar, b.jar". */
    private static final Pattern DOPPELT = Pattern.compile("Mod ID: '([^']+)' from mod files: ([^\\r\\n]+)");

    private CrashAnalyse() {}

    /** Bericht, der nach dem Spielstart entstanden ist (crash-reports/*.txt oder hs_err_pid*.log); sonst null. */
    public static Path neuesterBericht(Path gameDir, long seitMs) {
        List<Path> kandidaten = new ArrayList<>();
        sammeln(gameDir.resolve("crash-reports"), "crash-", ".txt", seitMs, kandidaten);
        sammeln(gameDir, "hs_err_pid", ".log", seitMs, kandidaten);
        return kandidaten.stream().max(Comparator.comparingLong(CrashAnalyse::zeit)).orElse(null);
    }

    /** Gab es einen Absturz? Exitcode != 0 oder neuer Absturzbericht. */
    public static boolean abgestuerzt(int exitCode, Path gameDir, long seitMs) {
        return exitCode != 0 || neuesterBericht(gameDir, seitMs) != null;
    }

    /** Liest Bericht und Protokoll und erklaert den Absturz. Wirft nie. */
    public static Diagnose analysieren(Path gameDir, long seitMs, int exitCode, int ramMb) {
        Path bericht = neuesterBericht(gameDir, seitMs);
        String text = lesen(bericht, 400_000);
        Path latest = gameDir.resolve("logs").resolve("latest.log");
        String log = zeit(latest) >= seitMs - 5000 ? ende(lesen(latest, 4_000_000), 200_000) : "";
        Diagnose d = auswerten(text + "\n" + log, bericht, exitCode, ramMb);
        if (d.bericht() == null && !log.isEmpty()) return new Diagnose(d.titel(), d.erklaerung(), d.tipp(), latest, d.verdaechtig());
        return d;
    }

    static Diagnose auswerten(String alles, Path bericht, int exitCode, int ramMb) {
        String hs = bericht != null && bericht.getFileName().toString().startsWith("hs_err") ? "ja" : "";
        List<String> mods = new ArrayList<>(verdaechtigeMods(alles));

        if (alles.contains("java.lang.OutOfMemoryError") || alles.contains("Java heap space")
                || alles.contains("GC overhead limit exceeded")) {
            return new Diagnose("Zu wenig Arbeitsspeicher",
                    "Minecraft hat mehr Arbeitsspeicher gebraucht, als ihm zugeteilt war (" + gb(ramMb) + ").",
                    "Unter Einstellungen → Arbeitsspeicher mehr zuteilen. Für Blackspire Arcane und Modpacks sind 6–8 GB gut.",
                    bericht, mods);
        }

        Matcher fm = FEHLENDE_MOD.matcher(alles);
        Set<String> fehlend = new LinkedHashSet<>();
        while (fm.find()) {
            String ist = fm.group(4);
            fehlend.add(fm.group(2) + " braucht " + fm.group(1)
                    + (fm.group(3).isEmpty() ? "" : " (" + fm.group(3) + ")")
                    + ("[MISSING]".equals(ist) || ist.isEmpty() ? " – fehlt" : " – vorhanden ist " + ist));
        }
        if (!fehlend.isEmpty()) {
            return new Diagnose("Eine Mod fehlt oder passt nicht",
                    "Forge konnte nicht starten, weil Mods andere Mods in einer bestimmten Version brauchen:\n• "
                            + String.join("\n• ", fehlend),
                    "Die fehlende Mod in der Bibliothek dazuschalten (Zusatz-Mods) bzw. über „Mods suchen“ in passender Version "
                            + "hinzufügen – oder die Mod entfernen, die sie braucht.",
                    bericht, mods);
        }

        Matcher dm = DOPPELT.matcher(alles);
        if (alles.contains("uplicate mod") && dm.find()) {
            return new Diagnose("Eine Mod ist doppelt vorhanden",
                    "Im Mods-Ordner liegt die Mod „" + dm.group(1) + "“ mehrfach: " + dm.group(2).trim() + ".",
                    "Mods-Ordner öffnen und die ältere Datei löschen.", bericht, mods);
        }

        Matcher kv = KLASSENVERSION.matcher(alles);
        if (alles.contains("UnsupportedClassVersionError") && kv.find()) {
            int java = Integer.parseInt(kv.group(1)) - 44;
            return new Diagnose("Eine Mod ist für eine neuere Minecraft-Version",
                    "Eine Mod braucht Java " + java + " – sie gehört zu einer anderen Minecraft-Version als dieses Spiel.",
                    "Die Mod in der zur Minecraft-Version passenden Ausgabe installieren oder entfernen.", bericht, mods);
        }

        String lower = alles.toLowerCase(Locale.ROOT);
        boolean treiber = lower.contains("nvoglv") || lower.contains("atio6axx") || lower.contains("atioglxx")
                || lower.matches("(?s).*ig[0-9a-z]*icd(32|64).*") || lower.contains("amdvlk");
        if (lower.contains("pixel format not accelerated") || lower.contains("glfw error 65542")
                || lower.contains("does not appear to support opengl") || (treiber && (!hs.isEmpty() || lower.contains("exception_access_violation")))) {
            return new Diagnose("Problem mit dem Grafiktreiber",
                    "Das Spiel ist im Grafiktreiber abgestürzt oder der Treiber unterstützt OpenGL nicht richtig.",
                    "Den neuesten Treiber von der Seite deines Grafikkarten-Herstellers (NVIDIA, AMD oder Intel) installieren "
                            + "und den PC neu starten. Bei Shadern: Oculus/Shader testweise abschalten.",
                    bericht, mods);
        }

        Matcher mm = MIXIN_MOD.matcher(alles);
        if ((alles.contains("MixinApplyError") || alles.contains("InvalidInjectionException") || alles.contains("Mixin apply"))
                && mm.find()) {
            String mod = mm.group(1);
            if (!mods.contains(mod)) mods.add(0, mod);
            return new Diagnose("Zwei Mods vertragen sich nicht",
                    "Die Mod „" + mod + "“ konnte sich nicht in das Spiel einklinken – meist, weil eine andere Mod an derselben Stelle ändert "
                            + "oder die Version nicht passt.",
                    "„" + mod + "“ aktualisieren oder testweise abschalten.", bericht, mods);
        }

        if (!hs.isEmpty() || lower.contains("exception_access_violation")) {
            return new Diagnose("Java ist abgestürzt",
                    "Die Java-Laufzeit selbst ist abgestürzt (kein normaler Minecraft-Fehler). Häufige Ursachen: Grafiktreiber, "
                            + "Overlays (z. B. Aufnahme- oder Chat-Programme) oder zu knapper Arbeitsspeicher.",
                    "Grafiktreiber aktualisieren und Overlay-Programme testweise schließen.", bericht, mods);
        }

        Matcher bm = BESCHREIBUNG.matcher(alles);
        String beschreibung = bm.find() ? bm.group(1).trim() : "";
        String erkl = beschreibung.isEmpty()
                ? "Minecraft wurde unerwartet beendet (Code " + exitCode + "). Eine bekannte Ursache wurde nicht gefunden."
                : "Minecraft meldet: „" + beschreibung + "“.";
        if (!mods.isEmpty()) erkl += "\nWahrscheinlich beteiligt: " + String.join(", ", mods) + ".";
        return new Diagnose("Minecraft ist abgestürzt", erkl,
                bericht != null ? "Den Absturzbericht kopieren und uns im Discord schicken – damit finden wir den Fehler."
                        : "Das Protokoll im Launcher (Seite „Protokoll“) zeigt die letzten Meldungen des Spiels.",
                bericht, mods);
    }

    /** Forge 1.20 schreibt "Suspected Mods: Name (id), Version: x" bzw. "Suspected Mod: ..."; "NONE" = keine. */
    static List<String> verdaechtigeMods(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (int i = text.indexOf("Suspected Mod"); i >= 0; i = text.indexOf("Suspected Mod", i + 13)) {
            int nl = text.indexOf("\n\n", i);
            String block = text.substring(i, Math.min(text.length(), Math.min(nl < 0 ? Integer.MAX_VALUE : nl, i + 1200)));
            Matcher m = MOD_EINTRAG.matcher(block);
            while (m.find()) out.add(m.group(1).trim() + " (" + m.group(2) + ")");
        }
        return new ArrayList<>(out);
    }

    private static void sammeln(Path dir, String prefix, String suffix, long seitMs, List<Path> out) {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith(prefix) && n.endsWith(suffix) && zeit(p) >= seitMs - 5000;
            }).forEach(out::add);
        } catch (IOException ignored) {
            // Ordner nicht lesbar: ohne Bericht weiter
        }
    }

    private static long zeit(Path p) {
        try {
            return p != null && Files.exists(p) ? Files.getLastModifiedTime(p).toMillis() : 0;
        } catch (IOException e) {
            return 0;
        }
    }

    /** Inhalt des Berichts zum Kopieren (hoechstens 1 MB, das Ende). */
    public static String berichtText(Path bericht) {
        return lesen(bericht, 1_000_000);
    }

    /** Liest hoechstens max Bytes (Ende der Datei, dort steht der Fehler). */
    static String lesen(Path p, int max) {
        if (p == null || !Files.isRegularFile(p)) return "";
        try {
            byte[] b = Files.readAllBytes(p);
            int from = Math.max(0, b.length - max);
            return new String(b, from, b.length - from, StandardCharsets.UTF_8);
        } catch (IOException | OutOfMemoryError e) {
            return "";
        }
    }

    private static String ende(String s, int max) {
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private static String gb(int mb) {
        return mb % 1024 == 0 ? (mb / 1024) + " GB" : String.format(Locale.GERMANY, "%.1f GB", mb / 1024.0);
    }
}
