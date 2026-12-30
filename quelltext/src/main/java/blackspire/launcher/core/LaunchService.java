package blackspire.launcher.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Ein Aufruf fuer alles: Version installieren, Java bereitstellen, Spiel starten. */
public final class LaunchService {
    private final LauncherPaths paths;

    public LaunchService(LauncherPaths paths) {
        this.paths = paths;
    }

    public LauncherPaths paths() { return paths; }

    /** Spielfenster und Java-Argumente aus den Einstellungen (maxRamMb wird je Start uebergeben). */
    private volatile GameLauncher.Options gameOptions = new GameLauncher.Options(4096);

    public void setGameOptions(int width, int height, boolean fullscreen, String extraJvm) {
        gameOptions = new GameLauncher.Options(4096, width, height, fullscreen, extraJvm == null ? "" : extraJvm, null);
    }

    /** Naechster Start verbindet direkt mit diesem Server (gilt nur fuer einen Start). */
    private volatile String joinServer;

    public void joinOnNextStart(String server) { joinServer = server; }

    /** Spielordner des letzten Starts (fuer Crash-Hilfe, Spielzeit, Screenshots). */
    private volatile Path lastGameDir;

    public Path lastGameDir() { return lastGameDir; }

    /** Startet ein Forge-Modpaket; Mods liegen in instances/<instanz>/mods. */
    public Process launchPack(Pack pack, java.util.Set<String> chosenMods, Account account, int maxRamMb, Progress progress)
            throws IOException {
        VersionList.Entry entry = VersionList.fetch().find(pack.mcVersion());
        if (entry == null) throw new IOException("Minecraft " + pack.mcVersion() + " nicht in der Mojang-Liste");
        Path gameDir = paths.instance(pack.instance());
        ModSync.sync(gameDir, pack.resolve(chosenMods), progress);
        VanillaInstaller.Prepared prep = new ForgeInstaller(paths).install(entry, pack.forgeVersion(), gameDir, progress);
        return start(prep, account, gameDir, maxRamMb, pack.title(), progress);
    }

    /** Startet ein installiertes Modrinth-Modpack (Forge, NeoForge oder Fabric). */
    public Process launchModpack(Modpacks.Modpack m, Account account, int maxRamMb, Progress progress) throws IOException {
        VersionList.Entry entry = VersionList.fetch().find(m.mc());
        if (entry == null) throw new IOException("Minecraft " + m.mc() + " nicht in der Mojang-Liste");
        Path gameDir = paths.instance(m.instance());
        VanillaInstaller.Prepared prep = switch (m.loader()) {
            case "fabric" -> new FabricInstaller(paths).install(entry, m.loaderVersion(), gameDir, progress);
            case "neoforge" -> new ForgeInstaller(paths).installNeo(entry, m.loaderVersion(), gameDir, progress);
            default -> new ForgeInstaller(paths).install(entry, m.loaderVersion(), gameDir, progress);
        };
        return start(prep, account, gameDir, maxRamMb, m.title(), progress);
    }

    public Process launchVanilla(VersionList.Entry entry, Account account, int maxRamMb, Progress progress)
            throws IOException {
        Path gameDir = paths.instance("vanilla-" + entry.id());
        VanillaInstaller.Prepared prep = new VanillaInstaller(paths).install(entry, gameDir, progress);
        return start(prep, account, gameDir, maxRamMb, "Minecraft " + entry.id(), progress);
    }

    private Process start(VanillaInstaller.Prepared prep, Account account, Path gameDir, int maxRamMb, String what,
                          Progress raw) throws IOException {
        if (account == null) throw new IOException("Kein angemeldetes Microsoft-Konto – Spielstart nicht erlaubt.");
        Progress progress = redacted(raw, account.accessToken());
        Path java = new JavaRuntimes(paths).ensure(prep.javaComponent(), progress);
        List<String> cmd = GameLauncher.buildCommand(java, prep, account, gameDir, paths,
                new GameLauncher.Options(Math.max(1024, maxRamMb), gameOptions.width(), gameOptions.height(),
                        gameOptions.fullscreen(), gameOptions.extraJvm(), takeJoin()));
        if (cmd.contains("--quickPlayMultiplayer") || cmd.contains("--server")) progress.log("Verbinde direkt mit dem Server.");
        progress.step("Starte " + what + " als " + account.name());
        progress.log("Java: " + java);
        progress.log("Spielordner: " + gameDir);
        lastGameDir = gameDir;
        return GameLauncher.start(cmd, gameDir, progress);
    }

    private String takeJoin() {
        String s = joinServer;
        joinServer = null;
        return s;
    }

    /** Leitet alles weiter, ersetzt aber das Zugangstoken in Protokollzeilen (falls das Spiel es ausgibt). */
    private static Progress redacted(Progress p, String token) {
        if (token == null || token.length() < 8) return p;
        return new Progress() {
            @Override public void step(String text) { p.step(text.replace(token, "***")); }
            @Override public void progress(long done, long total) { p.progress(done, total); }
            @Override public void log(String line) { p.log(line.replace(token, "***")); }
        };
    }
}
