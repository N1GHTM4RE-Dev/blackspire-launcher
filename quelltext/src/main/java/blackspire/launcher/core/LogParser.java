package blackspire.launcher.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Macht aus der Spielausgabe lesbare Zeilen. Mit Mojangs Log-Konfiguration schreibt Minecraft jedes Ereignis
 * als XML (log4j:Event mit Message/Throwable); daraus wird "[18:08:03] [INFO] Text".
 * Andere Zeilen (Launcher-Meldungen, fruehe Forge-Ausgabe) werden unveraendert durchgereicht.
 * Nicht threadsicher: ein Parser je Ausgabestrom.
 */
public final class LogParser {
    public enum Level { INFO, WARN, ERROR, DEBUG, LAUNCHER }

    public record Entry(String time, Level level, String thread, String text) {
        @Override public String toString() {
            return (time.isEmpty() ? "" : "[" + time + "] ") + (level == Level.LAUNCHER ? "" : "[" + level + "] ") + text;
        }
    }

    private static final Pattern EVENT = Pattern.compile("<log4j:Event\\s+logger=\"[^\"]*\"\\s+timestamp=\"(\\d+)\"\\s+level=\"(\\w+)\"\\s+thread=\"([^\"]*)\"");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private final Consumer<Entry> out;
    private boolean inEvent;
    private boolean inCdata;
    private String time = "";
    private Level level = Level.INFO;
    private String thread = "";
    private final StringBuilder text = new StringBuilder();

    public LogParser(Consumer<Entry> out) {
        this.out = out;
    }

    public void feed(String line) {
        if (!inEvent) {
            Matcher m = EVENT.matcher(line);
            if (m.find()) {
                inEvent = true;
                time = TIME.format(Instant.ofEpochMilli(Long.parseLong(m.group(1))));
                level = level(m.group(2));
                thread = m.group(3);
                text.setLength(0);
                return;
            }
            if (!line.isBlank()) out.accept(new Entry("", guess(line), "", line));
            return;
        }
        if (inCdata) {
            int end = line.indexOf("]]>");
            text.append('\n').append(end >= 0 ? line.substring(0, end) : line);
            if (end >= 0) inCdata = false;
            return;
        }
        if (line.contains("</log4j:Event>")) {
            inEvent = false;
            out.accept(new Entry(time, level, thread, text.toString()));
            return;
        }
        int start = line.indexOf("<![CDATA[");
        if (start >= 0) {
            if (text.length() > 0) text.append('\n'); // z. B. Throwable nach der Nachricht
            int end = line.indexOf("]]>", start);
            text.append(end >= 0 ? line.substring(start + 9, end) : line.substring(start + 9));
            inCdata = end < 0;
        }
    }

    private static Level level(String s) {
        return switch (s) {
            case "WARN" -> Level.WARN;
            case "ERROR", "FATAL" -> Level.ERROR;
            case "DEBUG", "TRACE" -> Level.DEBUG;
            default -> Level.INFO;
        };
    }

    /** Zeilen ohne XML: Launcher-Meldungen bzw. Fehlertexte erkennen. */
    private static Level guess(String line) {
        if (line.startsWith("FEHLER") || line.contains("Exception")) return Level.ERROR;
        return Level.LAUNCHER;
    }
}
