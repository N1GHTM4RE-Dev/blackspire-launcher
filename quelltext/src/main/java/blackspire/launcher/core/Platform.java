package blackspire.launcher.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.regex.Pattern;

/** Betriebssystem-Erkennung und Auswertung der "rules" aus den Mojang-Versionsdateien. */
public final class Platform {
    public static final String OS;          // windows | osx | linux (Mojang-Schreibweise)
    public static final boolean ARM64;
    public static final String CLASSPATH_SEPARATOR = System.getProperty("path.separator");

    static {
        String n = System.getProperty("os.name").toLowerCase();
        OS = n.contains("win") ? "windows" : (n.contains("mac") ? "osx" : "linux");
        String a = System.getProperty("os.arch").toLowerCase();
        ARM64 = a.contains("aarch64") || a.contains("arm64");
    }

    private Platform() {}

    /** Schluessel fuer Mojangs Java-Laufzeit-Liste. */
    public static String runtimeKey() {
        return switch (OS) {
            case "windows" -> ARM64 ? "windows-arm64" : "windows-x64";
            case "osx" -> ARM64 ? "mac-os-arm64" : "mac-os";
            default -> "linux";
        };
    }

    /**
     * Mojang-Regeln: ohne Regeln erlaubt; sonst gilt die letzte passende Regel.
     * Features (Demo, eigene Aufloesung, Quick Play) sind bei uns alle aus.
     */
    public static boolean rulesAllow(JsonArray rules, Map<String, Boolean> features) {
        if (rules == null || rules.isEmpty()) return true;
        boolean allowed = false;
        for (JsonElement el : rules) {
            JsonObject rule = el.getAsJsonObject();
            if (matches(rule, features)) allowed = "allow".equals(rule.get("action").getAsString());
        }
        return allowed;
    }

    private static boolean matches(JsonObject rule, Map<String, Boolean> features) {
        if (rule.has("os")) {
            JsonObject os = rule.getAsJsonObject("os");
            if (os.has("name") && !OS.equals(os.get("name").getAsString())) return false;
            if (os.has("arch")) {
                String arch = os.get("arch").getAsString();
                boolean is32 = !System.getProperty("os.arch").contains("64");
                if ("x86".equals(arch) && !is32) return false;
            }
            if (os.has("version")) {
                String v = System.getProperty("os.version");
                if (!Pattern.compile(os.get("version").getAsString()).matcher(v).find()) return false;
            }
        }
        if (rule.has("features")) {
            for (Map.Entry<String, JsonElement> f : rule.getAsJsonObject("features").entrySet()) {
                boolean have = features.getOrDefault(f.getKey(), false);
                if (have != f.getValue().getAsBoolean()) return false;
            }
        }
        return true;
    }
}
