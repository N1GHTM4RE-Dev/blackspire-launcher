package blackspire.launcher;

import blackspire.launcher.core.Account;
import blackspire.launcher.core.Konto;
import blackspire.launcher.core.LaunchService;
import blackspire.launcher.core.LauncherPaths;
import blackspire.launcher.core.ManifestBuilder;
import blackspire.launcher.core.Pack;
import blackspire.launcher.core.PackManifest;
import blackspire.launcher.core.Progress;
import blackspire.launcher.core.VersionList;
import blackspire.launcher.ui.LauncherApp;

import java.nio.file.Path;

/**
 * Einstieg. Ohne Argumente oeffnet sich das Fenster.
 * Konsolenmodus (zum Testen):
 *   cli list [release|snapshot|old_beta|old_alpha]
 *   cli start <version> [ramMB] [--dir <ordner>]
 *   cli blackspire [ramMB] [--dir <ordner>] [--mods jei,embeddium]   (erstes Paket der Paketliste)
 *   cli modpack <modrinth-slug> [ramMB] [--dir <ordner>]
 * Spielstarts brauchen eine gespeicherte Microsoft-Anmeldung aus dem Launcher-Fenster (Besitz von
 * Minecraft: Java Edition wird bei jedem Start online geprueft). Ohne Anmeldung startet nichts.
 *   cli manifest <quelle.json> <ausgabe.json> [--url-base <url>] [--version <stand>] [--kopieren <ordner>]   (Paketliste erzeugen)
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("cli")) {
            System.exit(cli(args));
        }
        LauncherApp.launchWindow(args);
    }

    private static int cli(String[] args) throws Exception {
        LauncherPaths paths = LauncherPaths.standard();
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals("--dir")) paths = new LauncherPaths(Path.of(args[i + 1]));
        }
        String cmd = args.length > 1 ? args[1] : "help";
        switch (cmd) {
            case "list" -> {
                VersionList list = VersionList.fetch();
                String type = args.length > 2 && !args[2].startsWith("--") ? args[2] : "release";
                System.out.println("Neueste: " + list.latestRelease + " (Snapshot " + list.latestSnapshot + ")");
                list.versions.stream().filter(v -> v.type().equals(type)).forEach(v -> System.out.println("  " + v.id()));
                return 0;
            }
            case "start" -> {
                if (args.length < 3) { System.out.println("cli start <version> [ramMB] [--dir <ordner>]"); return 2; }
                VersionList list = VersionList.fetch();
                VersionList.Entry entry = list.find(args[2]);
                if (entry == null) { System.out.println("Version nicht gefunden: " + args[2]); return 2; }
                int ram = args.length > 3 && args[3].matches("\\d+") ? Integer.parseInt(args[3]) : 4096;
                System.out.println("Launcher-Ordner: " + paths.root);
                Account account = anmelden(paths);
                if (account == null) return 3;
                Process p = new LaunchService(paths).launchVanilla(entry, account, ram, Progress.CONSOLE);
                int code = p.waitFor();
                System.out.println("== Minecraft beendet, Code " + code);
                return code;
            }
            case "blackspire" -> {
                int ram = args.length > 2 && args[2].matches("\\d+") ? Integer.parseInt(args[2]) : 6144;
                System.out.println("Launcher-Ordner: " + paths.root);
                java.util.List<Pack> packs = PackManifest.load(paths);
                Pack pack = packs == null || packs.isEmpty() ? Pack.BLACKSPIRE : packs.get(0);
                java.util.Set<String> chosen = new java.util.HashSet<>();
                for (Pack.Mod m : pack.choices()) if (m.defaultOn()) chosen.add(m.id());
                for (int i = 0; i < args.length - 1; i++) {
                    if (args[i].equals("--mods")) chosen = new java.util.HashSet<>(java.util.Arrays.asList(args[i + 1].split(",")));
                }
                System.out.println("Paket: " + pack.title() + " " + pack.version() + ", Zusatz-Mods: " + chosen);
                Account account = anmelden(paths);
                if (account == null) return 3;
                Process p = new LaunchService(paths).launchPack(pack, chosen, account, ram, Progress.CONSOLE);
                int code = p.waitFor();
                System.out.println("== Minecraft beendet, Code " + code);
                return code;
            }
            case "modpack" -> {
                if (args.length < 3) { System.out.println("cli modpack <modrinth-slug> [ramMB] [--dir <ordner>]"); return 2; }
                int ram = args.length > 3 && args[3].matches("\\d+") ? Integer.parseInt(args[3]) : 6144;
                System.out.println("Launcher-Ordner: " + paths.root);
                blackspire.launcher.core.Modpacks.Modpack m = blackspire.launcher.core.Modpacks.install(paths, args[2], Progress.CONSOLE);
                Account account = anmelden(paths);
                if (account == null) return 3;
                Process p = new LaunchService(paths).launchModpack(m, account, ram, Progress.CONSOLE);
                int code = p.waitFor();
                System.out.println("== Minecraft beendet, Code " + code);
                return code;
            }
            case "manifest" -> {
                if (args.length < 4) { System.out.println("cli manifest <quelle.json> <ausgabe.json> [--url-base <url>] [--version <stand>] [--kopieren <ordner>]"); return 2; }
                String urlBase = null, stand = null;
                Path kopieren = null;
                for (int i = 4; i + 1 < args.length; i += 2) {
                    if (args[i].equals("--url-base")) urlBase = args[i + 1];
                    else if (args[i].equals("--version")) stand = args[i + 1];
                    else if (args[i].equals("--kopieren")) kopieren = Path.of(args[i + 1]);
                }
                ManifestBuilder.build(Path.of(args[2]), Path.of(args[3]), urlBase, stand, kopieren, Progress.CONSOLE);
                return 0;
            }
            default -> {
                System.out.println("cli list [release|snapshot|old_beta|old_alpha]");
                System.out.println("cli start <version> [ramMB] [--dir <ordner>]");
                System.out.println("cli blackspire [ramMB] [--dir <ordner>] [--mods id1,id2]");
                System.out.println("cli manifest <quelle.json> <ausgabe.json> [--url-base <url>] [--version <stand>] [--kopieren <ordner>]");
                System.out.println("cli modpack <modrinth-slug> [ramMB] [--dir <ordner>]");
                System.out.println("Spielstarts brauchen eine gespeicherte Microsoft-Anmeldung aus dem Launcher-Fenster.");
                return 0;
            }
        }
    }

    /** Gespeicherte Microsoft-Anmeldung erneuern und Besitz pruefen; null = kein Start. */
    private static Account anmelden(LauncherPaths paths) {
        try {
            Account a = new Konto(paths).wiederherstellen(t -> System.out.println("== " + t));
            if (a == null) {
                System.out.println("Nicht angemeldet. Bitte zuerst im Launcher-Fenster mit Microsoft anmelden (\"Angemeldet bleiben\").");
                return null;
            }
            System.out.println("Angemeldet als " + a.name() + " (Besitz bestätigt)");
            return a;
        } catch (Exception e) {
            System.out.println("Anmeldung fehlgeschlagen: " + e.getMessage());
            return null;
        }
    }
}
