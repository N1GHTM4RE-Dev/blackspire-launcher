package blackspire.launcher.ui;

import blackspire.launcher.core.LauncherInfo;
import blackspire.launcher.core.LauncherPaths;
import javafx.application.HostServices;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Seite "Einstellungen" (seit 0.13.0 im Hauptfenster, vorher eigenes Fenster). Schluessel in launcher.properties:
 * ramGb, spiel.breite, spiel.hoehe, spiel.vollbild (ja/nein), java.argumente, nachStart (offen/minimieren),
 * updatePruefung (ja/nein), forgeSeiteGezeigt. Gespeichert wird erst mit "Änderungen speichern".
 */
final class EinstellungenSeite {
    private static final String DOWNLOAD_SEITE = "https://github.com/" + LauncherInfo.DOWNLOAD_REPO;
    private final Properties settings;
    private final Runnable saved;
    private final LauncherPaths paths;
    private final HostServices host;

    private final Slider ram = new Slider(1, 16, 4);
    private final TextField ramField = new TextField();
    private final TextField width = new TextField();
    private final TextField height = new TextField();
    private final CheckBox fullscreen = Ui.toggle("Vollbild");
    private final TextField jvm = new TextField();
    private final TextField server = new TextField();
    private final CheckBox minimize = Ui.toggle("Launcher nach dem Spielstart minimieren");
    private final CheckBox updates = Ui.toggle("Beim Start nach neuen Launcher-Versionen suchen");
    private final CheckBox backup = Ui.toggle("Vor Updates die Welten sichern");
    private final CheckBox discord = Ui.toggle("Discord-Status anzeigen");
    private final Label error = Ui.label("", "fehler-text");
    private final Label cacheInfo = Ui.label("", "klein");
    private final Button forge = Ui.button("Forge-Hinweis wieder zeigen", "refresh", "sekundaer");
    private final VBox root;

    EinstellungenSeite(Properties settings, Runnable saved, LauncherPaths paths, HostServices host) {
        this.settings = settings;
        this.saved = saved;
        this.paths = paths;
        this.host = host;

        long totalGb = Math.max(2, totalRamMb() / 1024);
        ram.setMax(Math.max(4, Math.min(32, totalGb)));
        ram.setMajorTickUnit(1);
        ram.setMinorTickCount(0);
        ram.setSnapToTicks(true);
        ram.setBlockIncrement(1);
        ram.setAccessibleText("Arbeitsspeicher in Gigabyte");
        ram.valueProperty().addListener((o, a, b) -> ramField.setText(String.valueOf(Math.round(b.doubleValue()) * 1024)));
        ramField.setPrefColumnCount(6);
        ramField.getStyleClass().add("ram-feld");
        ramField.setAccessibleText("Arbeitsspeicher in Megabyte");
        ramField.setOnAction(e -> ramFromField());
        ramField.focusedProperty().addListener((o, a, b) -> { if (!b) ramFromField(); });
        HBox.setHgrow(ram, Priority.ALWAYS);

        width.setPromptText("Standard");
        height.setPromptText("Standard");
        width.setPrefColumnCount(6);
        height.setPrefColumnCount(6);
        fullscreen.selectedProperty().addListener((o, a, b) -> { width.setDisable(b); height.setDisable(b); });
        jvm.setPromptText("z. B. -XX:+UseG1GC");
        server.setPromptText("z. B. play.blackspire.net oder 1.2.3.4:25565");
        server.setPrefColumnCount(26);
        server.setAccessibleText("Serveradresse");
        server.setTooltip(new Tooltip("Adresse eures Minecraft-Servers. Das Dashboard zeigt dann Status und Spielerzahl, "
                + "„Beitreten“ startet Blackspire Arcane und verbindet direkt."));
        jvm.setTooltip(new Tooltip("Nur für Fortgeschrittene. Mehrere Argumente mit Leerzeichen trennen. "
                + "Arbeitsspeicher bitte oben bei „Arbeitsspeicher“ einstellen."));
        jvm.getStyleClass().add("mono");
        forge.setTooltip(new Tooltip("Beim nächsten Forge-Start erscheint der Hinweis mit der Forge-Seite noch einmal."));
        forge.setOnAction(e -> { settings.remove("forgeSeiteGezeigt"); forge.setDisable(true); forge.setText("Wird wieder gezeigt"); });
        load();

        // --- Panels
        VBox java = javaPanel();
        VBox memory = ramPanel();
        VBox jvmPanel = jvmPanel();
        VBox game = gamePanel();
        VBox system = systemPanel();
        VBox launcher = launcherPanel();
        VBox storage = storagePanel();

        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(16);
        ColumnConstraints c1 = new ColumnConstraints(), c2 = new ColumnConstraints();
        c1.setPercentWidth(50);
        c2.setPercentWidth(50);
        grid.getColumnConstraints().addAll(c1, c2);
        VBox left = new VBox(16, java, memory, jvmPanel, game);
        VBox right = new VBox(16, system, launcher, storage);
        grid.add(left, 0, 0);
        grid.add(right, 1, 0);
        // schmale Fenster: beide Spalten untereinander statt nebeneinander
        grid.setMinWidth(0);
        left.setMinWidth(0);
        right.setMinWidth(0);
        grid.widthProperty().addListener((o, a, w) -> {
            boolean one = w.doubleValue() > 0 && w.doubleValue() < 1000;
            boolean isOne = GridPane.getRowIndex(right) != null && GridPane.getRowIndex(right) == 1;
            if (one == isOne) return;
            GridPane.setConstraints(right, one ? 0 : 1, one ? 1 : 0);
            c1.setPercentWidth(one ? 100 : 50);
            c2.setPercentWidth(one ? 0 : 50);
        });

        // Reiter: "Allgemein" zeigt alles, die anderen nur ihr Paneel
        ToggleGroup tg = new ToggleGroup();
        HBox tabs = new HBox(8);
        tabs.getStyleClass().add("reiter-leiste");
        Object[][] defs = {
                {"Allgemein", "settings", List.of(java, memory, jvmPanel, game, system, launcher, storage)},
                {"Java", "terminal", List.of(java, jvmPanel)},
                {"Arbeitsspeicher", "memory", List.of(memory)},
                {"Minecraft", "cube", List.of(game)},
                {"System", "cpu", List.of(system)},
                {"Launcher", "package", List.of(launcher)},
                {"Speicher", "disk", List.of(storage)},
        };
        List<VBox> all = List.of(java, memory, jvmPanel, game, system, launcher, storage);
        for (Object[] d : defs) {
            ToggleButton t = new ToggleButton((String) d[0]);
            t.setGraphic(Ui.icon((String) d[1], 18));
            t.getStyleClass().addAll("reiter", "reiter-breit");
            t.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(t, Priority.ALWAYS);
            t.setToggleGroup(tg);
            @SuppressWarnings("unchecked") List<VBox> show = (List<VBox>) d[2];
            t.setOnAction(e -> {
                if (!t.isSelected()) { t.setSelected(true); return; }
                for (VBox p : all) Ui.setShown(p, show.contains(p));
            });
            tabs.getChildren().add(t);
        }
        ((ToggleButton) tabs.getChildren().get(0)).setSelected(true);

        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("seiten-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        // --- Fusszeile
        Label hint = Ui.label("Änderungen gelten ab dem nächsten Start von Minecraft.", "klein");
        hint.setGraphic(Ui.icon("info", 18));
        Button reset = Ui.button("Standard wiederherstellen", "refresh", "sekundaer");
        reset.setOnAction(e -> defaults());
        Button discard = Ui.button("Verwerfen", "close", "sekundaer");
        discard.setOnAction(e -> { load(); error.setText(""); });
        Button save = Ui.button("Änderungen speichern", "check", "primaer");
        save.setDefaultButton(false);
        save.setOnAction(e -> save());
        error.setWrapText(true);
        error.setMaxWidth(Double.MAX_VALUE);
        error.managedProperty().bind(error.textProperty().isNotEmpty());
        HBox.setHgrow(error, Priority.ALWAYS);
        VBox hintBox = new VBox(2, hint, error);
        HBox.setHgrow(hintBox, Priority.ALWAYS);
        HBox bottom = new HBox(12, hintBox, reset, discard, save);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.getStyleClass().add("aktionsleiste");

        root = new VBox(16, Ui.pageHead("settings", "Einstellungen",
                "Passe den Launcher, Minecraft und die Java-Konfiguration an."), tabs, scroll, bottom);
        root.getStyleClass().add("seite");
    }

    Node node() {
        return root;
    }

    /** RAM in GB (fuer den Spielstart), wie gespeichert. */
    static int ramGb(Properties s) {
        try { return Math.max(1, Integer.parseInt(s.getProperty("ramGb", "4").trim())); } catch (NumberFormatException e) { return 4; }
    }

    private void load() {
        ram.setValue(Math.min(ram.getMax(), ramGb(settings)));
        ramField.setText(String.valueOf(Math.round(ram.getValue()) * 1024));
        width.setText(settings.getProperty("spiel.breite", ""));
        height.setText(settings.getProperty("spiel.hoehe", ""));
        fullscreen.setSelected("ja".equals(settings.getProperty("spiel.vollbild")));
        width.setDisable(fullscreen.isSelected());
        height.setDisable(fullscreen.isSelected());
        jvm.setText(settings.getProperty("java.argumente", ""));
        server.setText(settings.getProperty("server.adresse", ""));
        minimize.setSelected("minimieren".equals(settings.getProperty("nachStart")));
        updates.setSelected(!"nein".equals(settings.getProperty("updatePruefung")));
        backup.setSelected(!"nein".equals(settings.getProperty("backupVorUpdate")));
        discord.setSelected(!"nein".equals(settings.getProperty("discordStatus")));
        forge.setDisable(!"ja".equals(settings.getProperty("forgeSeiteGezeigt")));
        forge.setText("Forge-Hinweis wieder zeigen");
    }

    /** Felder auf Standardwerte (gespeichert wird erst mit "Änderungen speichern"). */
    private void defaults() {
        ram.setValue(Math.min(ram.getMax(), 4));
        width.setText("");
        height.setText("");
        fullscreen.setSelected(false);
        jvm.setText("");
        server.setText("");
        minimize.setSelected(false);
        updates.setSelected(true);
        backup.setSelected(true);
        discord.setSelected(true);
        error.setText("Standardwerte eingetragen – mit „Änderungen speichern“ übernehmen.");
    }

    private void ramFromField() {
        try {
            long mb = Long.parseLong(ramField.getText().trim());
            ram.setValue(Math.max(ram.getMin(), Math.min(ram.getMax(), Math.round(mb / 1024.0))));
        } catch (NumberFormatException ignored) { }
        ramField.setText(String.valueOf(Math.round(ram.getValue()) * 1024));
    }

    private void save() {
        error.setText("");
        String w = width.getText().trim(), h = height.getText().trim();
        if (!fullscreen.isSelected() && (!w.isEmpty() || !h.isEmpty())) {
            if (!w.matches("\\d{3,4}") || !h.matches("\\d{3,4}")) {
                error.setText("Fenstergröße: Breite und Höhe als Zahlen eingeben (z. B. 1280 × 720) oder beide leer lassen.");
                return;
            }
            int wi = Integer.parseInt(w), hi = Integer.parseInt(h);
            if (wi < 320 || hi < 240 || wi > 7680 || hi > 4320) {
                error.setText("Fenstergröße: zwischen 320 × 240 und 7680 × 4320.");
                return;
            }
        }
        String args = jvm.getText().trim();
        for (String a : args.isEmpty() ? new String[0] : args.split("\\s+")) {
            String plain = a.replace("\"", "");
            if (!plain.startsWith("-")) {
                error.setText("Java-Argumente beginnen mit „-“ (z. B. -XX:+UseG1GC): " + a);
                return;
            }
            if (plain.startsWith("-Xmx") || plain.startsWith("-Xms")) {
                error.setText("Arbeitsspeicher bitte oben bei „Arbeitsspeicher“ einstellen, nicht bei den Java-Argumenten.");
                return;
            }
        }
        String srv = server.getText().trim();
        String srvFehler = blackspire.launcher.core.ServerStatus.pruefe(srv);
        if (srvFehler != null) {
            error.setText("Serveradresse: " + srvFehler);
            return;
        }
        put("server.adresse", srv);
        settings.setProperty("ramGb", String.valueOf(Math.round(ram.getValue())));
        put("spiel.breite", fullscreen.isSelected() ? "" : w);
        put("spiel.hoehe", fullscreen.isSelected() ? "" : h);
        settings.setProperty("spiel.vollbild", fullscreen.isSelected() ? "ja" : "nein");
        put("java.argumente", args);
        settings.setProperty("nachStart", minimize.isSelected() ? "minimieren" : "offen");
        settings.setProperty("updatePruefung", updates.isSelected() ? "ja" : "nein");
        settings.setProperty("backupVorUpdate", backup.isSelected() ? "ja" : "nein");
        settings.setProperty("discordStatus", discord.isSelected() ? "ja" : "nein");
        saved.run();
        error.setText("Gespeichert.");
    }

    private void put(String key, String value) {
        if (value == null || value.isEmpty()) settings.remove(key);
        else settings.setProperty(key, value);
    }

    // ---------------------------------------------------------------- Paneele

    private VBox javaPanel() {
        GridPane g = form();
        List<String> rt = runtimes();
        g.addRow(0, key("Java-Version"), value("Automatisch (Java 8, 17 oder 21 je nach Version)"));
        g.addRow(1, key("Installiert"), value(rt.isEmpty() ? "noch keine (kommen beim ersten Start)" : String.join(", ", rt)));
        Label ok = Ui.chip("Kompatibel", "chip-ok");
        ok.setGraphic(Ui.icon("check", "success", 14));
        ok.setMinWidth(Region.USE_PREF_SIZE);
        String vendor = System.getProperty("java.vendor", "").replace("Eclipse Adoptium", "Eclipse Temurin (Adoptium)");
        String arch = System.getProperty("os.arch", "");
        // FlowPane: Chips brechen in schmalen Spalten in eine zweite Zeile um, statt abgeschnitten zu werden
        javafx.scene.layout.FlowPane chips = new javafx.scene.layout.FlowPane(8, 8, infoChip("Hersteller:", vendor),
                infoChip("Version:", System.getProperty("java.version")),
                infoChip("Architektur:", arch.contains("64") ? "64-Bit (" + arch + ")" : arch), ok);
        chips.setAlignment(Pos.CENTER_LEFT);
        chips.setPrefWrapLength(400);
        return Ui.panel(Ui.panelHead("terminal", "Java-Konfiguration", "Java des Launchers und Laufzeiten für Minecraft."), g, chips);
    }

    private static Node infoChip(String key, String value) {
        Label k = Ui.label(key, "chip-schluessel");
        Label v = Ui.label(value, "chip-wert");
        HBox h = new HBox(6, k, v);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("info-chip");
        h.setMinWidth(Region.USE_PREF_SIZE);
        return h;
    }

    private VBox ramPanel() {
        HBox row = new HBox(16, ram, ramField, Ui.label("MB", "klein"));
        row.setAlignment(Pos.CENTER_LEFT);
        HBox minmax = new HBox(Ui.label("Minimum: 1024 MB", "klein"), Ui.spacer(),
                Ui.label("Maximum: " + Math.round(ram.getMax()) * 1024 + " MB (" + Math.round(ram.getMax()) + " GB)", "klein"));
        // Empfehlung passend zum PC (seit 0.15.0)
        long gesamt = totalRamMb();
        int empf = Math.min((int) Math.round(ram.getMax()), blackspire.launcher.core.RamEmpfehlung.gb(gesamt));
        Label tip = Ui.label("Empfehlung für deinen PC" + (gesamt > 0 ? " (" + Math.round(gesamt / 1024.0) + " GB Arbeitsspeicher)" : "")
                + ": " + empf + " GB." + (empf < 8 ? " Große Modpacks brauchen eher 8 GB." : ""), "hinweis-zeile");
        tip.setGraphic(Ui.icon("info", "active", 16));
        tip.setWrapText(true);
        tip.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(tip, javafx.scene.layout.Priority.ALWAYS);
        Button uebernehmen = Ui.button("Empfehlung übernehmen", "check", "sekundaer");
        uebernehmen.setOnAction(e -> ram.setValue(empf));
        uebernehmen.disableProperty().bind(ram.valueProperty().isEqualTo(empf, 0.01));
        HBox tipRow = new HBox(14, tip, uebernehmen);
        tipRow.setAlignment(Pos.CENTER_LEFT);
        Label warn = Ui.label("", "warn-text");
        warn.setWrapText(true);
        warn.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> blackspire.launcher.core.RamEmpfehlung.hinweis((int) Math.round(ram.getValue()), gesamt), ram.valueProperty()));
        warn.visibleProperty().bind(warn.textProperty().isNotEmpty());
        warn.managedProperty().bind(warn.visibleProperty());
        return Ui.panel(Ui.panelHead("memory", "Arbeitsspeicher (RAM)", "Lege fest, wie viel RAM Minecraft verwenden darf."),
                row, minmax, tipRow, warn);
    }

    private VBox jvmPanel() {
        Button clear = Ui.button("Zurücksetzen", "refresh", "sekundaer");
        clear.setOnAction(e -> jvm.setText(""));
        HBox buttons = new HBox(clear);
        return Ui.panel(Ui.panelHead("terminal", "Startoptionen (JVM-Argumente)", "Erweiterte Java-Parameter für erfahrene Nutzer."),
                jvm, buttons);
    }

    private VBox gamePanel() {
        Label wl = Ui.label("Breite", "klein"), hl = Ui.label("Höhe", "klein");
        wl.setLabelFor(width);
        hl.setLabelFor(height);
        HBox size = new HBox(8, wl, width, hl, height, Ui.label("Pixel", "klein"));
        size.setAlignment(Pos.CENTER_LEFT);
        Label sl = Ui.label("Adresse", "klein");
        sl.setLabelFor(server);
        HBox srv = new HBox(8, sl, server);
        srv.setAlignment(Pos.CENTER_LEFT);
        return Ui.panel(Ui.panelHead("cube", "Minecraft-Fenster", "Größe des Spielfensters beim Start."),
                switchRow("maximize", "Vollbild", "Minecraft im Vollbild starten.", fullscreen),
                new HBox(12, key("Fenstergröße"), size),
                new HBox(12, key("Server"), srv));
    }

    private VBox systemPanel() {
        GridPane g = form();
        String os = System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch") + ")";
        String cpu = System.getenv().getOrDefault("PROCESSOR_IDENTIFIER", "");
        int threads = Runtime.getRuntime().availableProcessors();
        long ramMb = totalRamMb();
        int r = 0;
        g.addRow(r++, keyIcon("globe", "Betriebssystem"), value(os));
        g.addRow(r++, keyIcon("cpu", "Prozessor"), value((cpu.isEmpty() ? "" : cpu + "  ·  ") + threads + " Threads"));
        g.addRow(r++, keyIcon("memory", "Arbeitsspeicher"), value(ramMb > 0 ? String.format(Locale.GERMANY, "%.0f GB", ramMb / 1024.0) : "unbekannt"));
        Node disk;
        try {
            Files.createDirectories(paths.root);
            FileStore fs = Files.getFileStore(paths.root);
            long free = fs.getUsableSpace(), total = fs.getTotalSpace();
            ProgressBar b = new ProgressBar(total > 0 ? 1 - (double) free / total : 0);
            b.setPrefWidth(160);
            b.setAccessibleText("Belegter Speicher");
            HBox hb = new HBox(14, value(gb(free) + " frei von " + gb(total)), b);
            hb.setAlignment(Pos.CENTER_LEFT);
            disk = hb;
        } catch (IOException e) {
            disk = value("unbekannt");
        }
        g.addRow(r, keyIcon("disk", "Freier Speicher"), disk);
        return Ui.panel(Ui.panelHead("cpu", "Systeminformationen", "Übersicht über dein System und die verfügbare Leistung."), g);
    }

    private VBox launcherPanel() {
        Button site = Ui.button("Download-Seite öffnen", "external", "sekundaer");
        site.setOnAction(e -> host.showDocument(DOWNLOAD_SEITE));
        return Ui.panel(Ui.panelHead("package", "Launcher-Konfiguration", "Allgemeine Einstellungen für den Blackspire Launcher."),
                switchRow("update", "Nach Updates suchen", "Beim Start prüfen, ob eine neue Launcher-Version bereitsteht.", updates),
                switchRow("minimize", "Nach dem Spielstart minimieren", "Launcher während des Spielens in die Taskleiste legen.", minimize),
                switchRow("disk", "Welten vor Updates sichern", "Vor einem neuen Paket-Stand oder Modpack-Update ein ZIP der Welten anlegen (die letzten "
                        + blackspire.launcher.core.WeltenBackup.BEHALTEN + " bleiben).", backup),
                switchRow("gamepad", "Discord-Status", blackspire.launcher.core.DiscordStatus.clientIdAusRessource().isEmpty()
                        ? "Zeigt in Discord „Spielt …“ – noch nicht eingerichtet (Discord-Anwendung fehlt)."
                        : "Zeigt in Discord „Spielt …“, solange ein Spiel läuft (nur mit geöffneter Discord-App).", discord),
                new HBox(10, site, forge),
                Ui.label("Blackspire Launcher " + LauncherInfo.VERSION + "  ·  © 2026 Blackspire Studios", "klein"),
                new Label(LauncherInfo.DISCLAIMER) {{ getStyleClass().add("klein"); setWrapText(true); }});
    }

    private VBox storagePanel() {
        Label dir = Ui.label(paths.root.toString(), "mono-klein");
        dir.setWrapText(true);
        Button openDir = Ui.button("Ordner öffnen", "folder", "sekundaer");
        openDir.setOnAction(e -> host.showDocument(paths.root.toUri().toString()));
        Button clear = Ui.button("Zwischenspeicher leeren", "trash", "sekundaer");
        clear.setTooltip(new Tooltip("Löscht heruntergeladene Zwischendateien (Ordner temp). Welten, Mods und "
                + "Einstellungen bleiben."));
        clear.setOnAction(e -> clearCache(paths.root.resolve("temp")));
        HBox row = new HBox(10, openDir, clear, cacheInfo);
        row.setAlignment(Pos.CENTER_LEFT);
        return Ui.panel(Ui.panelHead("folder", "Spielordner", "Hier liegen Versionen, Instanzen, Mods und Welten."), dir, row);
    }

    private HBox switchRow(String icon, String title, String sub, CheckBox toggle) {
        VBox text = new VBox(1, Ui.label(title, "zeilen-titel"), Ui.label(sub, "klein"));
        text.setMinWidth(0);
        HBox h = new HBox(14, Ui.icon(icon, 22), text, Ui.spacer(), toggle);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("schalter-zeile");
        h.setOnMouseClicked(e -> { if (e.getTarget() != toggle) toggle.setSelected(!toggle.isSelected()); });
        return h;
    }

    private static GridPane form() {
        GridPane g = new GridPane();
        g.setHgap(18);
        g.setVgap(10);
        ColumnConstraints a = new ColumnConstraints();
        a.setMinWidth(170);
        ColumnConstraints b = new ColumnConstraints();
        b.setHgrow(Priority.ALWAYS);
        g.getColumnConstraints().addAll(a, b);
        return g;
    }

    private static Label key(String text) {
        Label l = Ui.label(text, "schluessel");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    private static Label keyIcon(String icon, String text) {
        Label l = key(text);
        l.setGraphic(Ui.icon(icon, 18));
        l.setGraphicTextGap(10);
        return l;
    }

    private static Label value(String text) {
        Label l = Ui.label(text, "wert");
        l.setWrapText(true);
        return l;
    }

    private List<String> runtimes() {
        List<String> out = new ArrayList<>();
        Path dir = paths.runtimes();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(Files::isDirectory).map(p -> p.getFileName().toString()).sorted().forEach(out::add);
        } catch (IOException ignored) { }
        return out;
    }

    /** Gesamter Arbeitsspeicher des PCs in MB (0 = unbekannt). */
    static long totalRamMb() {
        try {
            Object os = ManagementFactory.getOperatingSystemMXBean();
            Object v = Class.forName("com.sun.management.OperatingSystemMXBean").getMethod("getTotalMemorySize").invoke(os);
            return ((Number) v).longValue() / (1024 * 1024);
        } catch (Exception | LinkageError e) {
            return 0;
        }
    }

    private static String gb(long bytes) {
        double g = bytes / (1024.0 * 1024 * 1024);
        return g >= 1000 ? String.format(Locale.GERMANY, "%.2f TB", g / 1024) : String.format(Locale.GERMANY, "%.0f GB", g);
    }

    private void clearCache(Path temp) {
        cacheInfo.setText("Lösche ...");
        Thread t = new Thread(() -> {
            long freed = 0;
            if (Files.isDirectory(temp)) {
                try (Stream<Path> s = Files.walk(temp)) {
                    for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) {
                        if (p.equals(temp)) continue;
                        try {
                            long size = Files.isRegularFile(p) ? Files.size(p) : 0;
                            Files.delete(p);
                            freed += size;
                        } catch (IOException ignored) {
                            // Datei in Benutzung (z. B. laufender Download): stehen lassen
                        }
                    }
                } catch (IOException ignored) {
                    // nichts zu tun
                }
            }
            long mb = freed / (1024 * 1024);
            Platform.runLater(() -> cacheInfo.setText(mb + " MB freigegeben."));
        }, "zwischenspeicher");
        t.setDaemon(true);
        t.start();
    }
}
