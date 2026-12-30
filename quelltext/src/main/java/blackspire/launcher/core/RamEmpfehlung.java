package blackspire.launcher.core;

/**
 * RAM-Empfehlung passend zum PC (seit 0.15.0): Minecraft mit Mods braucht 4-8 GB; mehr bringt nichts,
 * und Windows plus Browser/Discord brauchen den Rest. Faustregel: hoechstens die Haelfte des Arbeitsspeichers.
 */
public final class RamEmpfehlung {
    private RamEmpfehlung() {}

    /** Empfohlene GB fuer Blackspire/Modpacks bei gesamtMb Arbeitsspeicher (0 = unbekannt -> 4). */
    public static int gb(long gesamtMb) {
        if (gesamtMb <= 0) return 4;
        long g = Math.round(gesamtMb / 1024.0);
        if (g <= 6) return 3;
        if (g <= 8) return 4;
        if (g <= 12) return 5;
        if (g <= 16) return 6;
        return 8;
    }

    /** Hinweis zu einer gewaehlten Menge oder "" wenn sie passt. */
    public static String hinweis(int gewaehltGb, long gesamtMb) {
        long g = Math.round(gesamtMb / 1024.0);
        if (gesamtMb > 0 && gewaehltGb > g / 2.0 + 0.01 && gewaehltGb > 4)
            return "Mehr als die Hälfte deines Arbeitsspeichers – Windows und andere Programme könnten ruckeln.";
        if (gewaehltGb < 4) return "Unter 4 GB reicht für Blackspire Arcane und die meisten Modpacks oft nicht.";
        return "";
    }
}
