package blackspire.launcher.core;

/** Name und Version des Launchers (werden an Minecraft als launcher_name/launcher_version uebergeben). */
public final class LauncherInfo {
    public static final String NAME = "blackspire-launcher";
    public static final String VERSION = "0.16.0";
    /** Oeffentliches Download-Repo (Setup-.exe als Release "launcher-*", Mods als Release "pakete-*"). */
    public static final String DOWNLOAD_REPO = "N1GHTM4RE-Dev/blackspire-launcher";
    /** Adresse der Paketliste (wird von tools/veroeffentlichen.ps1 im Download-Repo aktualisiert). */
    public static final String MANIFEST_URL = "https://raw.githubusercontent.com/" + DOWNLOAD_REPO + "/main/pakete.json";

    /**
     * Pflichthinweis (Mojang-Markenrichtlinien): der Launcher ist ein unabhaengiges Drittanbieter-Programm.
     * Steht auf der Anmeldeseite, in den Einstellungen ("Über") und in der Projektbeschreibung.
     */
    public static final String DISCLAIMER = "Kein offizielles Minecraft-Produkt. Nicht von Mojang oder Microsoft genehmigt "
            + "oder mit ihnen verbunden. Blackspire Launcher ist ein unabhängiges Programm von Blackspire Studios.";

    private LauncherInfo() {}
}
