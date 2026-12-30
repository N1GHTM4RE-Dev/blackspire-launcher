package blackspire.launcher.core;

import java.util.Properties;

/**
 * Spielzeit je Instanz (seit 0.15.0): Summe in Sekunden in den Launcher-Einstellungen unter "spielzeit.<schluessel>"
 * (Schluessel wie bei "zuletzt.", z. B. pack:blackspire, modpack:<instanz>, vanilla:1.20.1). Gezaehlt wird vom
 * Spielstart bis zum Ende des Minecraft-Prozesses.
 */
public final class Spielzeit {
    private Spielzeit() {}

    public static void addieren(Properties settings, String key, long sekunden) {
        if (sekunden <= 0) return;
        settings.setProperty("spielzeit." + key, String.valueOf(sekunden(settings, key) + sekunden));
    }

    public static long sekunden(Properties settings, String key) {
        try {
            return Math.max(0, Long.parseLong(settings.getProperty("spielzeit." + key, "0").trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** "" (unter 1 Minute), "12 Min.", "3 Std. 20 Min.", ab 10 Stunden nur "41 Std.". */
    public static String text(long sekunden) {
        long min = sekunden / 60;
        if (min < 1) return "";
        if (min < 60) return min + " Min.";
        long std = min / 60, rest = min % 60;
        if (std >= 10 || rest == 0) return std + " Std.";
        return std + " Std. " + rest + " Min.";
    }
}
