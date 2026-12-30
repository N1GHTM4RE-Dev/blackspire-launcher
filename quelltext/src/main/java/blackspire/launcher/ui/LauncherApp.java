package blackspire.launcher.ui;

import blackspire.launcher.core.Account;
import blackspire.launcher.core.Konto;
import blackspire.launcher.core.KontoSpeicher;
import blackspire.launcher.core.MicrosoftAuth;
import blackspire.launcher.premium.PremiumUI;
import blackspire.launcher.core.LaunchService;
import blackspire.launcher.core.LauncherInfo;
import blackspire.launcher.core.LauncherPaths;
import blackspire.launcher.core.LogParser;
import blackspire.launcher.core.ModBrowser;
import blackspire.launcher.core.Modpacks;
import blackspire.launcher.core.Pack;
import blackspire.launcher.core.PackManifest;
import blackspire.launcher.core.Progress;
import blackspire.launcher.core.CrashAnalyse;
import blackspire.launcher.core.DiscordStatus;
import blackspire.launcher.core.Neuigkeiten;
import blackspire.launcher.core.WeltenBackup;
import blackspire.launcher.core.SelfUpdate;
import blackspire.launcher.core.Spielzeit;
import blackspire.launcher.core.ServerStatus;
import blackspire.launcher.core.VersionList;
import javafx.animation.AnimationTimer;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polyline;
import javafx.stage.FileChooser;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import javafx.util.StringConverter;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Hauptfenster (V3-Oberflaeche seit 0.13.0): eigener Fensterrahmen, Kopf, linke Navigation, wechselnde Seiten
 * (Dashboard, Bibliothek, Entdecken, Downloads, Account, Einstellungen, Protokoll) und Statusleiste.
 * Die Spiel-Logik liegt unveraendert in core (LaunchService, Modpacks, ModBrowser, SelfUpdate, ...);
 * laengere Arbeit laeuft ueber die Warteschlange {@link Aufgaben}.
 */
public class LauncherApp extends Application {

    private static final String FORGE_PAGE = "https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html";
    private static final int MAX_LOG = 4000;

    private final LaunchService service = new LaunchService(LauncherPaths.standard());
    private final Properties settings = new Properties();
    private VersionList versions;
    private Stage stage;
    private Fensterrahmen rahmen;

    // Zustand
    private List<Pack> packs = new ArrayList<>();
    private String packNote;
    private List<Modpacks.Modpack> modpacks = new ArrayList<>();
    private final Map<String, List<ModBrowser.Entry>> modUpdates = new HashMap<>();
    private final Map<String, String> modpackUpdates = new HashMap<>();
    private SelfUpdate.Update update;
    // Server-Kachel (seit 0.15.0): Status wird jede Minute im Hintergrund abgefragt
    private final javafx.beans.property.StringProperty serverZeile = new javafx.beans.property.SimpleStringProperty("");
    private final BooleanProperty serverOnline = new javafx.beans.property.SimpleBooleanProperty(false);
    private final javafx.beans.property.StringProperty serverDetails = new javafx.beans.property.SimpleStringProperty("");
    private volatile boolean serverAbfrageLaeuft;
    // Neuigkeiten aus dem Download-Repo (seit 0.15.0)
    private List<Neuigkeiten.Eintrag> neuigkeiten = List.of();
    // Discord-Status (seit 0.15.0): nur waehrend ein Spiel laeuft
    private final DiscordStatus discord = new DiscordStatus(DiscordStatus.clientIdAusRessource());
    private boolean naechsterStartBeitritt;
    private final BooleanProperty gameRunning = new SimpleBooleanProperty(false);
    private final BooleanProperty online = new SimpleBooleanProperty(false);
    private final BooleanProperty onlineKnown = new SimpleBooleanProperty(false);
    /** Spielprozess laeuft (gameRunning ist schon waehrend der Vorbereitung true). */
    private final BooleanProperty processAlive = new SimpleBooleanProperty(false);
    private final IntegerProperty updateCount = new SimpleIntegerProperty(0);
    /** Name des angemeldeten Microsoft-Kontos ("" = nicht angemeldet). */
    private final StringProperty playerName = new SimpleStringProperty("");
    private final BooleanProperty loggedIn = new SimpleBooleanProperty(false);
    private Konto konto;
    private final StringProperty lastStatus = new SimpleStringProperty("Lade Versionsliste ...");
    private Aufgaben aufgaben;
    private volatile Process gameProcess;
    private volatile long gameStarted;
    private volatile boolean gameStoppedByUser;
    private BooleanBinding locked;

    // Bedienelemente, die seitenuebergreifend leben
    private final ComboBox<String> filter = new ComboBox<>(FXCollections.observableArrayList("Releases", "Snapshots", "Beta & Alpha"));
    private final ComboBox<VersionList.Entry> versionBox = new ComboBox<>();
    private final ListView<LogParser.Entry> log = new ListView<>();
    private final FilteredList<LogParser.Entry> logFiltered = new FilteredList<>(log.getItems(), e -> true);
    private final ConcurrentLinkedQueue<LogParser.Entry> pendingLog = new ConcurrentLinkedQueue<>();
    private final Label status = new Label();
    private final ProgressBar bar = new ProgressBar(0);
    private final Button updateButton = new Button();

    // Seiten
    private final StackPane content = new StackPane();
    private final Map<String, ToggleButton> nav = new LinkedHashMap<>();
    private String page = "dashboard";
    private EntdeckenSeite entdecken;
    private EinstellungenSeite einstellungen;
    private ScreenshotSeite screenshots;
    private VBox downloadsPage;
    private Runnable downloadsRefresh = () -> { };
    private VBox protokollPage;
    private StackPane loginOverlay;
    private String librarySearch = "";
    private String libraryTab = "alle";
    private boolean libraryList;
    private int heroIndex;

    public static void launchWindow(String[] args) {
        Application.launch(LauncherApp.class, args);
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        loadSettings();
        applySettings();
        konto = new Konto(service.paths());
        settings.remove("name"); // alter Offline-Name aus frueheren Versionen
        aufgaben = new Aufgaben(this::logLine);
        // fehlgeschlagene Vorgaenge melden (Dialog im Launcher-Design) und fuer die Benachrichtigungen merken
        aufgaben.history().addListener((javafx.collections.ListChangeListener<Aufgaben.Aufgabe>) c -> {
            while (c.next()) {
                for (Aufgaben.Aufgabe a : c.getAddedSubList()) {
                    if (a.zustand.get() != Aufgaben.Zustand.FEHLER) continue;
                    String t = a.title.replaceAll(" \\[[^]]*]$", "");
                    Meldung.fehler(stage, "Vorgang fehlgeschlagen", t,
                            a.message.get() + "\n\nDetails stehen im Protokoll unter „Support“. Den Vorgang kannst du danach erneut starten.",
                            "Zum Support", () -> show("protokoll"));
                }
            }
        });
        locked = gameRunning.or(aufgaben.active().greaterThan(0));
        rahmen = new Fensterrahmen(stage);

        // Vanilla-Versionsauswahl (Seite Bibliothek)
        filter.getSelectionModel().select(0);
        filter.setOnAction(e -> fillVersions());
        filter.setAccessibleText("Versionsart");
        versionBox.setConverter(new StringConverter<>() {
            @Override public String toString(VersionList.Entry v) { return v == null ? "" : v.id(); }
            @Override public VersionList.Entry fromString(String s) { return null; }
        });
        versionBox.setPromptText("Lade Versionen ...");
        versionBox.setAccessibleText("Minecraft-Version");
        versionBox.setVisibleRowCount(14);

        log.getStyleClass().add("protokoll");
        log.setItems(logFiltered);
        log.setCellFactory(v -> new LogCell());
        log.setPlaceholder(new Label("Hier erscheint, was beim Laden und im Spiel passiert."));

        status.getStyleClass().add("status-text");
        status.textProperty().bind(Bindings.createStringBinding(() -> {
            Aufgaben.Aufgabe a = aufgaben.current().get();
            return a == null ? lastStatus.get() : a.title + "  ·  " + a.step.get();
        }, aufgaben.current(), lastStatus));
        aufgaben.current().addListener((o, a, b) -> {
            bar.progressProperty().unbind();
            if (b != null) {
                bar.progressProperty().bind(b.progress);
                status.textProperty().unbind();
                status.textProperty().bind(Bindings.concat(b.title, "  ·  ", b.step));
            } else {
                status.textProperty().unbind();
                status.textProperty().bind(lastStatus);
            }
        });

        updateButton.getStyleClass().addAll("primaer", "klein-knopf");
        updateButton.setGraphic(Ui.icon("update", 16));
        Ui.setShown(updateButton, false);
        updateButton.setOnAction(e -> installUpdate());

        // Seiten, die ihren Zustand behalten
        screenshots = new ScreenshotSeite(service.paths(), this::instanzTitel, this::openFolder, stage);
        einstellungen = new EinstellungenSeite(settings, () -> { saveSettings(); applySettings(); refreshServerAsync(); refreshPage(); },
                service.paths(), getHostServices());

        BorderPane shell = new BorderPane();
        shell.setTop(header());
        shell.setLeft(sidebar());
        content.getStyleClass().add("inhalt");
        content.setMinSize(0, 0);
        javafx.scene.shape.Rectangle contentClip = new javafx.scene.shape.Rectangle();
        contentClip.widthProperty().bind(content.widthProperty());
        contentClip.heightProperty().bind(content.heightProperty());
        content.setClip(contentClip);
        shell.setCenter(content);
        shell.setBottom(footer());
        shell.getStyleClass().add("shell");

        // Kulisse: Gebirge oben rechts quer hinter Kopfzeile und Seitentitel (wie in den V3-Vorlagen)
        ImageView kulisse = new ImageView(Ui.image("assets/v3/abgeleitet/kopf-kulisse.png"));
        kulisse.setPreserveRatio(true);
        kulisse.setSmooth(true);
        kulisse.setMouseTransparent(true);
        StackPane root = new StackPane(kulisse, shell);
        kulisse.fitWidthProperty().bind(Bindings.max(1100, root.widthProperty().multiply(0.78)));
        StackPane.setAlignment(kulisse, Pos.TOP_RIGHT);
        root.getStyleClass().add("wurzel");
        // Kompaktmodus fuer kleine Fenster bzw. hohe Windows-Skalierung (z. B. 1080p bei 150 % = 1280 x 720)
        root.widthProperty().addListener((o, a, w) -> {
            boolean k = w.doubleValue() < 1500;
            if (k == root.getStyleClass().contains("kompakt")) return;
            if (k) root.getStyleClass().add("kompakt"); else root.getStyleClass().remove("kompakt");
            sidebarWidth.set(k ? 214 : 262);
        });
        if (!konto.angemeldet()) {
            loginOverlay = loginScreen(true);
            root.getChildren().add(loginOverlay);
        }

        Rectangle2D vb = Screen.getPrimary().getVisualBounds();
        double w = Math.min(1480, vb.getWidth() * 0.92), h = Math.min(880, vb.getHeight() * 0.92);
        if (Vorschau.aktiv()) { w = Vorschau.groesse()[0]; h = Vorschau.groesse()[1]; }
        Scene scene = new Scene(root, w, h);
        scene.getStylesheets().add(getClass().getResource("/blackspire/launcher/launcher.css").toExternalForm());
        PremiumUI.install(scene); // V5-Komponenten (ultimate-v5.css) nach den bisherigen Stylesheets
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F5), this::refreshAll);
        stage.initStyle(StageStyle.UNDECORATED);
        stage.setTitle("Blackspire Launcher");
        Image icon = Ui.image("assets/emblem.png");
        if (icon != null) stage.getIcons().add(icon);
        stage.setMinWidth(Math.min(1180, vb.getWidth()));
        stage.setMinHeight(Math.min(720, vb.getHeight()));
        if (Vorschau.aktiv()) { stage.setMinWidth(w); stage.setMinHeight(h); }
        stage.setScene(scene);
        rahmen.resizable(scene);
        show("dashboard");
        stage.show();

        restoreLoginAsync();
        loadVersionsAsync();
        loadPacksAsync();
        refreshModpacks();
        checkUpdateAsync();
        loadNewsAsync();
        refreshServerAsync();
        Timeline serverTakt = new Timeline(new KeyFrame(Duration.seconds(60), e -> refreshServerAsync()));
        serverTakt.setCycleCount(Timeline.INDEFINITE);
        serverTakt.play();

        // Protokoll gesammelt einmal pro Bild uebernehmen (Spielausgabe kommt sehr schnell)
        new AnimationTimer() {
            @Override public void handle(long now) {
                if (pendingLog.isEmpty()) return;
                List<LogParser.Entry> batch = new ArrayList<>();
                LogParser.Entry e;
                while (batch.size() < 1000 && (e = pendingLog.poll()) != null) batch.add(e);
                boolean atEnd = log.getItems().isEmpty() || isLastVisible();
                rawLog().addAll(batch);
                if (rawLog().size() > MAX_LOG) rawLog().remove(0, rawLog().size() - MAX_LOG);
                if (atEnd && !log.getItems().isEmpty()) log.scrollTo(log.getItems().size() - 1);
            }
        }.start();
        aufgaben.active().addListener((o, a, b) -> refreshPageSoft());
        content.widthProperty().addListener((o, a, b) -> {
            if ("bibliothek".equals(page) && Math.abs(b.doubleValue() - libraryWidth) > 24) Platform.runLater(this::refreshPage);
        });
        javafx.animation.PauseTransition ready = new javafx.animation.PauseTransition(Duration.seconds(6));
        ready.setOnFinished(e -> footerReady = true);
        ready.play();
        if (Vorschau.aktiv()) vorschau();
    }

    /** Seitenfotos und (mit -Dblackspire.vorschau.spiel=<version>) Funktionstest Start/Stop, siehe {@link Vorschau}. */
    private void vorschau() {
        List<Vorschau.Schritt> steps = new ArrayList<>();
        Runnable login = () -> {
            if (loginOverlay != null) {
                // nur das Anmeldefenster schliessen (wie "Erst umsehen") - ohne Konto startet kein Spiel
                ((StackPane) loginOverlay.getParent()).getChildren().remove(loginOverlay);
                loginOverlay = null;
            }
        };
        steps.add(new Vorschau.Schritt("login", () -> { }, () -> true, 2.5, 3));
        // Nur Foto der Code-Ansicht (Beispielcode, keine Anfrage an Microsoft); danach wieder Ausgangszustand
        steps.add(new Vorschau.Schritt("login-code", () -> {
            loginCode = new MicrosoftAuth.DeviceCode("ABCD-EFGH", "https://www.microsoft.com/link", "", 5, Long.MAX_VALUE);
            loginStep = "Warte auf die Anmeldung bei Microsoft ...";
            refreshLogin();
        }, () -> true, 1.5, 3));
        steps.add(new Vorschau.Schritt("login-zurueck", () -> { loginCode = null; loginStep = ""; refreshLogin(); }, () -> true, 0.5, 1));
        for (String n : List.of("dashboard", "bibliothek", "screenshots", "entdecken", "downloads", "updates", "einstellungen", "account", "protokoll")) {
            steps.add(new Vorschau.Schritt(n, () -> { login.run(); show(n); }, () -> true, n.equals("entdecken") ? 7 : 2.5, 10));
        }
        // Screenshot-Grossansicht (erstes Bild), danach wieder zu
        steps.add(new Vorschau.Schritt("screenshot-gross", () -> {
            login.run();
            show("screenshots");
            javafx.scene.Node k = content.lookup(".galerie-kachel");
            if (k != null) k.getOnMouseClicked().handle(null);
        }, () -> true, 2.5, 3));
        // Changelog-Fenster mit einer neuigkeiten.json (Pfad per -Dblackspire.vorschau.neuigkeiten)
        steps.add(new Vorschau.Schritt("changelog", () -> {
            login.run();
            show("dashboard");
            List<Neuigkeiten.Eintrag> list = neuigkeiten;
            String datei = System.getProperty("blackspire.vorschau.neuigkeiten");
            try {
                if (datei != null) list = Neuigkeiten.ausDatei(com.google.gson.JsonParser.parseString(
                        Files.readString(Path.of(datei), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException | RuntimeException ignored) {
                // dann die geladenen
            }
            ChangelogFenster.zeigen(stage, list.isEmpty() ? "Neuigkeiten" : list.get(0).titel(), list.isEmpty() ? list : List.of(list.get(0)),
                    u -> { });
        }, () -> true, 2.5, 3));
        steps.add(new Vorschau.Schritt("changelog-zu", () -> new ArrayList<>(Meldung.OFFEN).forEach(Stage::close), () -> true, 0.5, 1));
        // Crash-Hilfe: Beispielbericht im Testordner auswerten und das Fenster zeigen (nur Foto)
        steps.add(new Vorschau.Schritt("absturz", () -> {
            login.run();
            show("dashboard");
            try {
                Path dir = service.paths().instance("vorschau-absturz");
                Path cr = Files.createDirectories(dir.resolve("crash-reports"));
                Files.writeString(cr.resolve("crash-vorschau-client.txt"), "---- Minecraft Crash Report ----\nDescription: Ticking entity\n\n"
                        + "Missing or unsupported mandatory dependencies:\n\tMod ID: 'geckolib', Requested by: 'untitled', "
                        + "Expected range: '[4.2,)', Actual version: '[MISSING]'\n");
                showCrash("Blackspire Arcane", CrashAnalyse.analysieren(dir, 0, 1, 4096));
            } catch (IOException ex) {
                logLine("Vorschau absturz: " + ex);
            }
        }, () -> true, 1.5, 3));
        steps.add(new Vorschau.Schritt("absturz-zu", () -> new ArrayList<>(Meldung.OFFEN).forEach(Stage::close), () -> true, 0.5, 1));
        for (String art : List.of(ModBrowser.MOD, ModBrowser.SHADER)) {
            steps.add(new Vorschau.Schritt("entdecken-" + art, () -> { show("entdecken"); entdecken.zeige(art); }, () -> true, 6, 10));
        }
        if (System.getProperty("blackspire.vorschau.abbrechen") != null) {
            // Test "Abbrechen": ein laufender Vorgang (Schritte mit Pausen) und ein wartender werden abgebrochen
            Aufgaben.Arbeit slow = ui -> {
                for (int i = 0; i < 600; i++) { ui.step("Testschritt " + i); ui.progress(i, 600); Thread.sleep(100); }
            };
            steps.add(new Vorschau.Schritt("abbrechen-1-laeuft", () -> {
                aufgaben.submit("Testvorgang A", "download", slow, null);
                aufgaben.submit("Testvorgang B", "download", slow, null);
                show("downloads");
            }, () -> aufgaben.current().get() != null, 2, 10));
            steps.add(new Vorschau.Schritt("abbrechen-2-fertig", () -> {
                Aufgaben.Aufgabe b = aufgaben.queue().isEmpty() ? null : aufgaben.queue().get(0);
                if (b != null) aufgaben.cancel(b);
                aufgaben.cancel(aufgaben.current().get());
            }, () -> aufgaben.current().get() == null, 2, 20));
            steps.add(new Vorschau.Schritt("abbrechen-3-bericht", () -> {
                StringBuilder r = new StringBuilder("TEST-ABBRECHEN:");
                for (Aufgaben.Aufgabe x : aufgaben.history()) r.append(" ").append(x.title).append("=").append(x.zustand.get());
                r.append(" | Warteschlange: ").append(aufgaben.queue().size()).append(" | Fehler: ").append(aufgaben.failed().get());
                System.out.println(r);
            }, () -> true, 1, 2));
        }
        // V4: Detailansicht, Benachrichtigungen, Dialoge
        steps.add(new Vorschau.Schritt("details-modpack", () -> { show("entdecken"); entdecken.zeige(ModBrowser.MODPACK); },
                () -> true, 5, 10));
        steps.add(new Vorschau.Schritt("details-modpack-offen", () -> entdecken.zeigeErsteDetails(), () -> true, 6, 10));
        steps.add(new Vorschau.Schritt("benachrichtigungen", () -> {
            show("dashboard");
            Node bell = stage.getScene().lookup("#glocke");
            if (bell != null) showNotifications(bell);
        }, () -> true, 2, 4));
        steps.add(new Vorschau.Schritt("dialog-frage", () -> {
            if (notePopup != null) notePopup.hide();
            Platform.runLater(() -> Meldung.frage(stage, "Modpack entfernen", "Beispiel wirklich entfernen?",
                    "Der ganze Ordner des Modpacks wird gelöscht – auch Welten, Screenshots und Einstellungen darin. "
                            + "Das lässt sich nicht rückgängig machen.", "Endgültig entfernen", "Abbrechen", true));
        }, () -> true, 2, 4));
        steps.add(new Vorschau.Schritt("dialog-fehler", () -> {
            new ArrayList<>(Meldung.OFFEN).forEach(javafx.stage.Stage::close);
            Meldung.fehler(stage, "Vorgang fehlgeschlagen", "Testvorgang",
                    "Modrinth nicht erreichbar (Zeitüberschreitung).\n\nDetails stehen im Protokoll unter „Support“.", "Zum Support", () -> { });
        }, () -> true, 2, 4));
        steps.add(new Vorschau.Schritt("dialog-zu", () -> new ArrayList<>(Meldung.OFFEN).forEach(javafx.stage.Stage::close),
                () -> true, 1, 2));
        String game = System.getProperty("blackspire.vorschau.spiel");
        if (game != null) {
            steps.add(new Vorschau.Schritt("test-1-start", () -> {
                show("bibliothek");
                versionBox.getItems().stream().filter(v -> v.id().equals(game)).findFirst().ifPresent(versionBox::setValue);
                System.out.println("TEST: starte Minecraft " + versionBox.getValue().id());
                startGame(null);
            }, () -> true, 1, 2));
            steps.add(new Vorschau.Schritt("test-2-downloads", () -> show("downloads"),
                    () -> aufgaben.current().get() != null && aufgaben.current().get().total.get() > 50, 4, 120));
            steps.add(new Vorschau.Schritt("test-3-dashboard-waehrend", () -> show("dashboard"), () -> true, 1.5, 3));
            steps.add(new Vorschau.Schritt("test-4-spiel-laeuft", () -> show("protokoll"),
                    () -> gameProcess != null && gameProcess.isAlive() && gameStarted > 0
                            && System.currentTimeMillis() - gameStarted > 20_000, 5, 900));
            steps.add(new Vorschau.Schritt("test-5-gestoppt", () -> {
                System.out.println("TEST: Spiel lief, Protokollzeilen: " + rawLog().size() + ", beende Prozess");
                stopGame(false);
            }, () -> !gameRunning.get(), 2, 60));
            steps.add(new Vorschau.Schritt("test-6-downloads-danach", () -> {
                System.out.println("TEST: Status: " + lastStatus.get() + " | fertig: " + aufgaben.history().size()
                        + " | Fehler: " + aufgaben.failed().get());
                show("downloads");
            }, () -> true, 2, 3));
        }
        Vorschau.run(stage, steps);
    }

    private javafx.collections.ObservableList<LogParser.Entry> rawLog() {
        @SuppressWarnings("unchecked")
        javafx.collections.ObservableList<LogParser.Entry> src = (javafx.collections.ObservableList<LogParser.Entry>) logFiltered.getSource();
        return src;
    }

    // =====================================================================================================
    // Rahmen: Kopf, Navigation, Statusleiste
    // =====================================================================================================

    private Node header() {
        ImageView emblem = new ImageView(Ui.image("assets/emblem.png"));
        emblem.setFitHeight(62);
        emblem.setPreserveRatio(true);
        emblem.setSmooth(true);
        ImageView wordmark = new ImageView(Ui.image("assets/wordmark.png"));
        wordmark.setFitHeight(70);
        wordmark.setPreserveRatio(true);
        wordmark.setSmooth(true);
        HBox logo = new HBox(0, emblem, wordmark);
        logo.setAlignment(Pos.CENTER_LEFT);
        logo.getStyleClass().add("kopf-logo");
        logo.setMinWidth(Region.USE_PREF_SIZE);

        Label launcher = Ui.label("Launcher", "kopf-titel");
        Label ver = Ui.chip("v" + LauncherInfo.VERSION, "chip-version");
        HBox title = new HBox(12, new Region() {{ getStyleClass().add("kopf-trenner"); }}, launcher, ver);
        title.setAlignment(Pos.CENTER_LEFT);

        Label onlinePill = new Label();
        onlinePill.getStyleClass().add("online-pille");
        Circle dot = new Circle(5);
        onlinePill.setGraphic(dot);
        Runnable onl = () -> {
            onlinePill.setText(!onlineKnown.get() ? "Verbinde ..." : online.get() ? "Online" : "Offline");
            dot.setFill(Color.web(!onlineKnown.get() ? "#ffd27a" : online.get() ? "#75d6a4" : "#a8b0c2"));
            onlinePill.setTooltip(new Tooltip(online.get() ? "Mojang-Server erreichbar" : "Keine Verbindung zu Mojang – nur bereits installierte Versionen starten"));
        };
        online.addListener((o, a, b) -> onl.run());
        onlineKnown.addListener((o, a, b) -> onl.run());
        onl.run();

        Button bell = Ui.iconButton("bell", "Benachrichtigungen");
        ((ImageView) bell.getGraphic()).setFitWidth(30);
        ((ImageView) bell.getGraphic()).setFitHeight(30);
        bell.getStyleClass().add("kopf-knopf");
        bell.setId("glocke");
        Label bellBadge = Ui.badge(updateCount);
        StackPane bellBox = new StackPane(bell, bellBadge);
        StackPane.setAlignment(bellBadge, Pos.TOP_RIGHT);
        bellBadge.setTranslateX(4);
        bellBadge.setTranslateY(-2);
        bell.setOnAction(e -> showNotifications(bell));

        // Profil
        ImageView avatar = Ui.icon("user", 28);
        StackPane av = new StackPane(avatar);
        av.getStyleClass().add("avatar");
        Label nameL = Ui.label("", "profil-name");
        nameL.textProperty().bind(Bindings.createStringBinding(() -> playerName.get().isBlank() ? "Nicht angemeldet" : playerName.get(), playerName));
        Label sub = Ui.label("", "profil-unter");
        sub.textProperty().bind(Bindings.when(loggedIn).then("Microsoft-Konto").otherwise("Anmelden zum Spielen"));
        HBox profile = new HBox(12, av, new VBox(-1, nameL, sub), Ui.icon("chevron", 20));
        HBox.setMargin(profile.getChildren().get(2), new Insets(0, 0, 0, 14));
        profile.setAlignment(Pos.CENTER_LEFT);
        profile.getStyleClass().add("profil");
        profile.setFocusTraversable(true);
        profile.setAccessibleText("Profilmenü");
        ContextMenu pm = new ContextMenu(
                menu("Account", "user", () -> show("account")),
                menu("Einstellungen", "settings", () -> show("einstellungen")),
                menu("Protokoll & Support", "log", () -> show("protokoll")),
                new SeparatorMenuItem(),
                menu("Launcher-Ordner öffnen", "folder", () -> openFolder(service.paths().root)),
                new SeparatorMenuItem(),
                menu("Abmelden", "logout", () -> { if (konto.angemeldet()) logout(); else show("account"); }));
        profile.setOnMouseClicked(e -> pm.show(profile, Side.BOTTOM, 0, 6));
        profile.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) pm.show(profile, Side.BOTTOM, 0, 6); });

        HBox right = new HBox(14, updateButton, onlinePill, bellBox, profile, rahmen.buttons());
        right.setAlignment(Pos.CENTER_RIGHT);
        right.setFillHeight(false);
        HBox head = new HBox(18, logo, title, Ui.spacer(), right);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("kopf");
        rahmen.dragArea(head);
        return head;
    }

    private MenuItem menu(String text, String icon, Runnable r) {
        MenuItem m = new MenuItem(text, Ui.icon(icon, 16));
        m.setOnAction(e -> r.run());
        return m;
    }

    private javafx.stage.Popup notePopup;

    /**
     * Benachrichtigungen (seit V4): Paneel unter der Glocke mit echten Ereignissen – verfuegbare Updates
     * (Launcher, Modpacks, Zusatz-Mods) und die Vorgaenge dieser Sitzung (fertig, fehlgeschlagen, abgebrochen).
     */
    private void showNotifications(Node anchor) {
        if (notePopup != null && notePopup.isShowing()) { notePopup.hide(); return; }
        VBox list = new VBox(0);
        if (update != null) list.getChildren().add(noteRow("update", "active", "Launcher " + update.version() + " verfügbar",
                "Installiert ist " + SelfUpdate.currentVersion() + ".", "Installieren", this::installUpdate));
        for (Modpacks.Modpack mp : modpacks) {
            String v = modpackUpdates.get(mp.slug());
            if (v != null) list.getChildren().add(noteRow("layers", "active", "Update für " + mp.title(), "Version " + v
                    + " (installiert: " + mp.version() + ")", "Aktualisieren", () -> updateModpack(mp)));
        }
        for (Pack p : packs) {
            List<ModBrowser.Entry> l = modUpdates.get(p.instance());
            if (l != null && !l.isEmpty()) list.getChildren().add(noteRow("package", "active", l.size() + " Mod-Updates für " + p.title(),
                    l.stream().map(ModBrowser.Entry::title).collect(Collectors.joining(", ")), "Aktualisieren", () -> updatePackMods(p, l)));
        }
        int n = 0;
        for (Aufgaben.Aufgabe a : aufgaben.history()) {
            if (n++ >= 6) break;
            boolean ok = a.zustand.get() == Aufgaben.Zustand.FERTIG, err = a.zustand.get() == Aufgaben.Zustand.FEHLER;
            String t = a.title.replaceAll(" \\[[^]]*]$", "");
            list.getChildren().add(noteRow(ok ? "check" : err ? "error" : "close", ok ? "success" : err ? "danger" : "normal", t,
                    (ok ? "Abgeschlossen" : err ? "Fehlgeschlagen: " + a.message.get() : "Abgebrochen") + " · "
                            + java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(
                            java.time.Instant.ofEpochMilli(a.ended).atZone(java.time.ZoneId.systemDefault())),
                    err ? "Details" : null, err ? () -> show("protokoll") : null));
        }
        if (list.getChildren().isEmpty()) {
            Label none = Ui.label("Keine neuen Benachrichtigungen", "leer-hinweis");
            none.setGraphic(Ui.icon("check", "success", 20));
            list.getChildren().add(none);
        }
        ScrollPane sp = new ScrollPane(list);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("seiten-scroll");
        sp.setPrefViewportHeight(Math.min(420, Math.max(50, list.getChildren().size() * 74 + 10)));
        sp.setMinViewportHeight(40);
        Button all = Ui.button("Downloadcenter", null, "link-knopf");
        all.setOnAction(e -> { notePopup.hide(); show("downloads"); });
        VBox box = Ui.panel(Ui.panelHead("bell", "Benachrichtigungen", updateCount.get() == 0 ? "Alles aktuell"
                : updateCount.get() + (updateCount.get() == 1 ? " Update verfügbar" : " Updates verfügbar"), all), sp);
        box.getStyleClass().add("benachrichtigungen");
        box.setPrefWidth(460);
        box.getStylesheets().add(getClass().getResource("/blackspire/launcher/launcher.css").toExternalForm());
        notePopup = new javafx.stage.Popup();
        notePopup.setAutoHide(true);
        notePopup.getContent().add(box);
        javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        notePopup.show(anchor, b.getMaxX() - 440, b.getMaxY() + 8);
    }

    private HBox noteRow(String icon, String state, String title, String text, String action, Runnable run) {
        Label t = Ui.label(title, "zeilen-titel");
        Label x = Ui.label(text, "klein");
        x.setWrapText(true);
        VBox v = new VBox(1, t, x);
        v.setMinWidth(0);
        HBox.setHgrow(v, Priority.ALWAYS);
        HBox h = new HBox(14, Ui.icon(icon, state, 26), v);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("tabelle-zeile");
        if (action != null) {
            Button b = Ui.button(action, null, "primaer", "klein-knopf");
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setOnAction(e -> { if (notePopup != null) notePopup.hide(); run.run(); });
            h.getChildren().add(b);
        }
        return h;
    }

    private Node sidebar() {
        ToggleGroup g = new ToggleGroup();
        VBox items = new VBox(4);
        items.getStyleClass().add("nav");
        Object[][] defs = {
                {"dashboard", "Dashboard", "home", null},
                {"bibliothek", "Bibliothek", "library", null},
                {"screenshots", "Screenshots", "eye", null},
                {"entdecken", "Entdecken", "globe", null},
                {"downloads", "Downloads", "download", aufgaben.active()},
                {"updates", "Updates", "refresh", updateCount},
                {"account", "Account", "user", null},
                {"einstellungen", "Einstellungen", "settings", null},
                {"protokoll", "Support", "help", aufgaben.failed()},
        };
        for (Object[] d : defs) {
            String key = (String) d[0];
            ImageView ic = Ui.icon((String) d[2], 28);
            Label text = new Label((String) d[1]);
            text.setMinWidth(Region.USE_PREF_SIZE);
            HBox box = new HBox(20, ic, text, Ui.spacer());
            box.setAlignment(Pos.CENTER_LEFT);
            if (d[3] != null) {
                @SuppressWarnings("unchecked") javafx.beans.value.ObservableValue<Number> n = (javafx.beans.value.ObservableValue<Number>) d[3];
                box.getChildren().add(Ui.badge(n));
            }
            ToggleButton t = new ToggleButton();
            t.setGraphic(box);
            t.setAccessibleText((String) d[1]);
            t.getStyleClass().add("nav-eintrag");
            t.setMaxWidth(Double.MAX_VALUE);
            t.setToggleGroup(g);
            t.selectedProperty().addListener((o, a, b) -> ic.setImage(Ui.iconImage((String) d[2], b ? "active" : "normal")));
            t.setOnAction(e -> { if (!t.isSelected()) t.setSelected(true); else show(key); });
            nav.put(key, t);
            items.getChildren().add(t);
        }

        // Unten: Spielbereitschaft + Kurzinfo
        Label state = Ui.label("", "bereit-text");
        Circle dot = new Circle(4);
        state.setGraphic(dot);
        Runnable upd = () -> {
            boolean run = processAlive.get();
            boolean busy = aufgaben.active().get() > 0 || gameRunning.get();
            boolean in = loggedIn.get();
            state.setText(run ? "Spiel läuft" : busy ? "Vorgang läuft" : in ? "Bereit zum Spielen" : "Anmelden zum Spielen");
            dot.setFill(Color.web(run ? "#bfa1ff" : busy ? "#ffd27a" : in ? "#75d6a4" : "#a8b0c2"));
            state.setStyle(run || busy || in ? "" : "-fx-text-fill: #c9cbd6;");
        };
        loggedIn.addListener((o, a, b) -> upd.run());
        gameRunning.addListener((o, a, b) -> upd.run());
        processAlive.addListener((o, a, b) -> upd.run());
        aufgaben.active().addListener((o, a, b) -> upd.run());
        upd.run();
        ImageView mc = Ui.icon("cube", "active", 30);
        HBox mcRow = new HBox(10, mc, new VBox(1, Ui.label("Minecraft", "zeilen-titel"), state));
        mcRow.setAlignment(Pos.CENTER_LEFT);
        Label java = Ui.label("Java automatisch", "klein");
        java.setGraphic(Ui.icon("terminal", 14));
        Label ram = Ui.label("", "klein");
        ram.setGraphic(Ui.icon("memory", 14));
        Runnable ramUpd = () -> ram.setText(EinstellungenSeite.ramGb(settings) + " GB RAM");
        ramUpd.run();
        ram.setUserData(ramUpd);
        sidebarRam = ramUpd;
        VBox facts = new VBox(4, java, ram);
        VBox card = new VBox(10, mcRow, facts);
        card.getStyleClass().add("bereit-karte");
        card.setOnMouseClicked(e -> show("einstellungen"));

        ImageView art = new ImageView(Ui.image("assets/v3/sidebar.png"));
        art.fitWidthProperty().bind(sidebarWidth);
        art.setPreserveRatio(true);
        art.setOpacity(0.85);
        art.setMouseTransparent(true);
        VBox side = new VBox(items, Ui.spacer(), card);
        side.getStyleClass().add("seitenleiste");
        StackPane sp = new StackPane(art, side);
        StackPane.setAlignment(art, Pos.BOTTOM_CENTER);
        art.setTranslateY(-70);
        // niedrige Fenster: Turmbild ausblenden, sonst liegt es hinter den Menuepunkten
        sp.heightProperty().addListener((o, a, h) -> art.setVisible(h.doubleValue() > 820));
        sp.getStyleClass().add("seitenleiste-rahmen");
        sp.minWidthProperty().bind(sidebarWidth);
        sp.prefWidthProperty().bind(sidebarWidth);
        sp.maxWidthProperty().bind(sidebarWidth);
        return sp;
    }

    /** Breite der Seitenleiste: 262 normal, 214 im Kompaktmodus. */
    private final javafx.beans.property.DoubleProperty sidebarWidth = new javafx.beans.property.SimpleDoubleProperty(262);

    private Runnable sidebarRam = () -> { };
    /** Kartenbreite der Bibliothek: drei Karten je Zeile wie in der Vorlage (wird je Seitenaufbau aus der Breite berechnet). */
    private double CARD_W = 396;
    private double libraryWidth = -1;

    /** Erst nach dem Start-Laden zaehlen Statusmeldungen als "neu" (sonst stuende die Leiste beim Start immer da). */
    private boolean footerReady;

    private Node footer() {
        ImageView ic = Ui.icon("package", "active", 30);
        StackPane icBox = new StackPane(ic);
        icBox.getStyleClass().add("fuss-symbol");
        Label title = Ui.label("", "zeilen-titel");
        title.textProperty().bind(Bindings.createStringBinding(() -> {
            Aufgaben.Aufgabe a = aufgaben.current().get();
            return a != null ? a.title : gameRunning.get() ? "Minecraft läuft" : "Blackspire Launcher";
        }, aufgaben.current(), gameRunning));
        status.setMinWidth(0);
        VBox text = new VBox(1, title, status);
        text.setMinWidth(260);
        text.setPrefWidth(420);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setAccessibleText("Fortschritt");
        HBox.setHgrow(bar, Priority.ALWAYS);
        Label pct = Ui.label("", "fuss-zahl");
        pct.textProperty().bind(Bindings.createStringBinding(() -> {
            double p = bar.getProgress();
            return p < 0 ? "…" : Math.round(p * 100) + " %";
        }, bar.progressProperty()));
        pct.setMinWidth(Region.USE_PREF_SIZE);
        Button active = Ui.button("", "download", "fuss-link");
        active.textProperty().bind(Bindings.createStringBinding(() -> {
            int n = aufgaben.active().get();
            return n == 0 ? "Keine aktiven Vorgänge" : n == 1 ? "1 aktiver Vorgang" : n + " aktive Vorgänge";
        }, aufgaben.active()));
        active.setOnAction(e -> show("downloads"));
        Button stop = Ui.button("Spiel beenden", "stop", "gefahr");
        stop.setAccessibleText("Laufendes Spiel beenden");
        stop.setTooltip(new Tooltip("Beendet Minecraft sofort. Nicht gespeicherter Fortschritt kann verloren gehen."));
        stop.visibleProperty().bind(processAlive);
        stop.managedProperty().bind(processAlive);
        stop.setOnAction(e -> stopGame(true));
        Button cancel = Ui.iconButton("close", "Laufenden Vorgang abbrechen");
        ((ImageView) cancel.getGraphic()).setImage(Ui.iconImage("close", "danger"));
        cancel.visibleProperty().bind(aufgaben.current().isNotNull());
        cancel.managedProperty().bind(cancel.visibleProperty());
        cancel.setOnAction(e -> { Aufgaben.Aufgabe a = aufgaben.current().get(); if (a != null) aufgaben.cancel(a); });
        HBox f = new HBox(16, icBox, text, bar, pct, cancel, stop, active);
        f.setAlignment(Pos.CENTER_LEFT);
        f.getStyleClass().add("fuss");
        // Wie in den Vorlagen nur sichtbar, solange etwas laeuft (und kurz nach einer neuen Statusmeldung)
        javafx.beans.property.BooleanProperty recent = new javafx.beans.property.SimpleBooleanProperty(false);
        javafx.animation.PauseTransition hide = new javafx.animation.PauseTransition(Duration.seconds(8));
        hide.setOnFinished(e -> recent.set(false));
        lastStatus.addListener((o, a, b) -> {
            if (b == null || b.isBlank() || !footerReady) return;
            recent.set(true);
            hide.playFromStart();
        });
        javafx.beans.binding.BooleanBinding shown = aufgaben.current().isNotNull().or(gameRunning).or(processAlive).or(recent);
        f.visibleProperty().bind(shown);
        f.managedProperty().bind(shown);
        return f;
    }

    /** Seite wechseln. */
    private void show(String key) {
        page = key;
        ToggleButton t = nav.get(key);
        if (t != null && !t.isSelected()) t.setSelected(true);
        Node n = switch (key) {
            case "bibliothek" -> library();
            case "entdecken" -> entdecken();
            case "downloads" -> downloads();
            case "updates" -> updates();
            case "account" -> loginScreen(false);
            case "einstellungen" -> einstellungen.node();
            case "screenshots" -> screenshots.node();
            case "protokoll" -> protokoll();
            default -> dashboard();
        };
        content.getChildren().setAll(n);
        FadeTransition ft = new FadeTransition(Duration.millis(140), n);
        ft.setFromValue(0.4);
        ft.setToValue(1);
        ft.play();
        if ("entdecken".equals(key)) entdecken.shown();
        if ("downloads".equals(key)) downloadsRefresh.run();
    }

    /** Aktuelle Seite neu aufbauen (nach neuen Daten). Einstellungen/Entdecken behalten ihren Zustand. */
    private void refreshPage() {
        sidebarRam.run();
        updateCount.set((update != null ? 1 : 0) + (int) modUpdates.values().stream().filter(l -> !l.isEmpty()).count()
                + modpackUpdates.size());
        if (List.of("dashboard", "bibliothek", "updates").contains(page)) {
            Node n = "dashboard".equals(page) ? dashboard() : "updates".equals(page) ? updates() : library();
            content.getChildren().setAll(n);
        }
        if (entdecken != null) entdecken.refresh();
        if ("screenshots".equals(page) && screenshots != null) screenshots.aktualisieren(); // Namen nach dem Laden der Pakete
    }

    /** Nach Aenderungen der Warteschlange nur Seiten neu bauen, die das anzeigen. */
    private void refreshPageSoft() {
        if ("dashboard".equals(page) || "bibliothek".equals(page)) refreshPage();
        if (entdecken != null) entdecken.refresh();
    }

    private void refreshAll() {
        loadPacksAsync();
        refreshModpacks();
        checkUpdateAsync();
        loadNewsAsync();
        if (versions == null) loadVersionsAsync();
    }

    // =====================================================================================================
    // Dashboard
    // =====================================================================================================

    private Node dashboard() {
        // --- Hero mit echten Inhalten, Punkte schalten um
        List<Object[]> slides = new ArrayList<>();
        slides.add(new Object[]{"assets/v3/hero.png", "Willkommen im\nBlackspire Launcher",
                (validName(playerName.get()) ? "Hallo " + playerName.get() + "! " : "")
                        + "Deine zentrale Plattform für alle Projekte,\nModpacks und Inhalte von Blackspire Studios.",
                "Projekte entdecken", (Runnable) () -> show("entdecken")});
        String last = settings.getProperty("zuletzt.letztes", "");
        Runnable resume = resumeAction(last);
        if (resume != null) {
            slides.add(new Object[]{"assets/v3/abgeleitet/banner-burg.png", "Weiterspielen",
                    "Zuletzt gespielt: " + lastTitle(last) + "\n" + lastWhen(last)
                            + (Spielzeit.text(Spielzeit.sekunden(settings, last)).isEmpty() ? ""
                               : " · insgesamt " + Spielzeit.text(Spielzeit.sekunden(settings, last))), "Jetzt spielen", resume});
        }
        slides.add(new Object[]{"assets/v3/abgeleitet/entdecken-banner.png", "Tausende Modpacks",
                "Forge-, NeoForge- und Fabric-Modpacks von Modrinth –\nmit einem Klick installiert, jedes mit eigenem Ordner.",
                "Modpacks durchsuchen", (Runnable) () -> show("entdecken")});
        heroIndex = Math.min(heroIndex, slides.size() - 1);
        StackPane hero = new StackPane();
        hero.getStyleClass().add("hero");
        HBox dots = new HBox(8);
        dots.setAlignment(Pos.CENTER);
        StackPane.setAlignment(dots, Pos.BOTTOM_CENTER);
        dots.setTranslateY(-14);
        dots.setMaxHeight(Region.USE_PREF_SIZE);
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            Object[] s = slides.get(heroIndex);
            StackPane img = Ui.wideCover(Ui.image((String) s[0]), 340, 12, Pos.CENTER_RIGHT);
            img.minHeightProperty().bind(hero.heightProperty());
            img.prefHeightProperty().bind(hero.heightProperty());
            img.maxHeightProperty().bind(hero.heightProperty());
            Region shade = new Region();
            shade.getStyleClass().add("hero-schatten");
            ImageView emblem = new ImageView(Ui.image("assets/emblem.png"));
            emblem.setFitHeight(74);
            emblem.setPreserveRatio(true);
            ImageView word = new ImageView(Ui.image("assets/wordmark.png"));
            word.setFitHeight(78);
            word.setPreserveRatio(true);
            HBox brand = new HBox(4, emblem, word);
            brand.setAlignment(Pos.CENTER_LEFT);
            Label h = Ui.label((String) s[1], "hero-titel");
            Label t = Ui.label((String) s[2], "hero-text");
            Button b = Ui.button((String) s[3], "play", "primaer", "gross-knopf");
            b.setContentDisplay(javafx.scene.control.ContentDisplay.LEFT);
            b.setGraphic(new HBox(14, Ui.glyph("play", 18, Color.WHITE), new Label((String) s[3]), Ui.glyph("pfeil", 17, Color.WHITE)) {{ setAlignment(Pos.CENTER_LEFT); }});
            b.setText("");
            b.setAccessibleText((String) s[3]);
            b.setOnAction(e -> ((Runnable) s[4]).run());
            if (s[4] != slides.get(0)[4] && resume != null && s[4] == resume) b.disableProperty().bind(locked);
            h.setMinHeight(Region.USE_PREF_SIZE);
            t.setMinHeight(Region.USE_PREF_SIZE);
            VBox text = new VBox(6, brand, h, t, b);
            VBox.setMargin(b, new Insets(12, 0, 0, 0));
            VBox.setMargin(h, new Insets(4, 0, 0, 0));
            text.setAlignment(Pos.CENTER_LEFT);
            text.setPadding(new Insets(0, 0, 18, 56));
            text.setMaxWidth(Region.USE_PREF_SIZE);
            // niedriges Titelbild (kleine Fenster): Logo-Zeile weglassen, damit Text und Knopf ganz hineinpassen
            brand.visibleProperty().bind(hero.heightProperty().greaterThan(300));
            emblem.fitHeightProperty().bind(Bindings.when(hero.heightProperty().lessThan(380)).then(52.0).otherwise(74.0));
            word.fitHeightProperty().bind(Bindings.when(hero.heightProperty().lessThan(380)).then(56.0).otherwise(78.0));
            brand.managedProperty().bind(brand.visibleProperty());
            StackPane.setAlignment(text, Pos.CENTER_LEFT);
            dots.getChildren().clear();
            for (int i = 0; i < slides.size(); i++) {
                int idx = i;
                Button d = new Button();
                d.getStyleClass().add(i == heroIndex ? "punkt-aktiv" : "punkt");
                d.setAccessibleText("Bild " + (i + 1) + " von " + slides.size());
                d.setOnAction(e -> { heroIndex = idx; render[0].run(); });
                dots.getChildren().add(d);
            }
            hero.getChildren().setAll(img, shade, text, dots);
        };
        render[0].run();
        Timeline rotate = new Timeline(new KeyFrame(Duration.seconds(9), e -> {
            if (hero.getScene() == null) return;
            heroIndex = (heroIndex + 1) % slides.size();
            render[0].run();
        }));
        rotate.setCycleCount(Timeline.INDEFINITE);
        rotate.play();
        hero.sceneProperty().addListener((o, a, b) -> { if (b == null) rotate.stop(); });

        // --- Neuigkeiten (aus echten Daten: Launcher-Version, Paketliste, Updates)
        VBox news = Ui.panel(Ui.panelHead("home", "Aktuelle Neuigkeiten", null, linkButton("Alle anzeigen", () -> {
            if (neuigkeiten.isEmpty()) getHostServices().showDocument("https://github.com/" + LauncherInfo.DOWNLOAD_REPO + "/releases");
            else ChangelogFenster.zeigen(stage, "Neuigkeiten & Changelogs", neuigkeiten, getHostServices()::showDocument);
        })));
        news.getChildren().addAll(newsItems());
        HBox.setHgrow(news, Priority.ALWAYS);
        news.setPrefWidth(600);
        news.setMinHeight(0);
        javafx.scene.shape.Rectangle newsClip = new javafx.scene.shape.Rectangle();
        newsClip.widthProperty().bind(news.widthProperty());
        newsClip.heightProperty().bind(news.heightProperty());
        news.setClip(newsClip);
        // nur ganze Neuigkeiten zeigen: was unten nicht mehr ganz hineinpasst, wird ausgeblendet
        Runnable fitNews = () -> {
            for (Node n : news.getChildren()) {
                if (!n.getStyleClass().contains("news-zeile")) continue;
                n.setVisible(n.getBoundsInParent().getMaxY() <= news.getHeight() - 8);
            }
        };
        news.heightProperty().addListener((o, a, b) -> Platform.runLater(fitNews));
        news.needsLayoutProperty().addListener((o, a, b) -> { if (!b) fitNews.run(); });

        // --- Deine Modpacks
        VBox mine = Ui.panel(Ui.panelHead("layers", "Deine Modpacks", null, linkButton("Bibliothek öffnen", () -> show("bibliothek"))));
        VBox rows = new VBox(10);
        for (Pack p : packs) rows.getChildren().add(dashRow(packCover(p), p.title(), packTagline(p),
                p.version().equals("-") ? "Forge " + p.mcVersion() : "Stand " + p.version(), instanceExists(p.instance()),
                () -> startGame(p), packMenu(p)));
        for (Modpacks.Modpack m : modpacks) rows.getChildren().add(dashRow(modpackIcon(m), m.title(), m.loaderName() + " " + m.mc(),
                "v" + m.version(), true, () -> startModpack(m), modpackMenu(m)));
        String lastVanilla = lastKeyPrefix("vanilla:");
        String vv = lastVanilla != null ? lastVanilla.substring(8) : versionBox.getValue() != null ? versionBox.getValue().id() : null;
        if (vv != null) {
            StackPane vc = Ui.cover(Ui.image("assets/v3/abgeleitet/cover-vanilla.png"), 116, 104, 8);
            vc.getChildren().add(Ui.icon("cube", "active", 54));
            Runnable vr = resumeAction("vanilla:" + vv);
            rows.getChildren().add(dashRow(vc, "Minecraft Vanilla", "Ohne Mods · eigene Instanz", vv, lastVanilla != null,
                    vr != null ? vr : () -> startGame(null),
                    new ContextMenu(menu("Version wählen (Bibliothek)", "library", () -> show("bibliothek")),
                            menu("Spielordner öffnen", "folder", () -> openFolder(service.paths().instance("vanilla-" + vv))))));
        }
        if (rows.getChildren().isEmpty()) rows.getChildren().add(Ui.label(packNote != null ? packNote : "Lade Paketliste ...", "klein"));
        ScrollPane rs = new ScrollPane(rows);
        rs.setFitToWidth(true);
        rs.getStyleClass().add("seiten-scroll");
        rs.setPrefViewportHeight(236);
        rs.setMinViewportHeight(90);
        mine.getChildren().add(rs);
        HBox.setHgrow(mine, Priority.ALWAYS);
        mine.setPrefWidth(600);

        HBox middle = new HBox(18, news, mine);
        middle.setMinHeight(236);
        middle.setPrefHeight(306);
        VBox.setVgrow(middle, Priority.ALWAYS); // grosse Fenster: Neuigkeiten und Modpacks werden hoeher
        VBox.setVgrow(rs, Priority.ALWAYS);

        // --- Schnellaktionen
        Aufgaben.Aufgabe cur = aufgaben.current().get();
        ProgressBar dlBar = new ProgressBar(cur == null ? 0 : cur.progress.get());
        if (cur != null) dlBar.progressProperty().bind(cur.progress);
        dlBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(dlBar, Priority.ALWAYS);
        Label dlPct = Ui.label("", "klein");
        dlPct.textProperty().bind(Bindings.createStringBinding(() -> dlBar.getProgress() < 0 ? "…" : Math.round(dlBar.getProgress() * 100) + " %", dlBar.progressProperty()));
        int act = aufgaben.active().get();
        Node dlTile = tile("download", "Downloads", act == 0 ? "Keine aktiven Vorgänge" : act == 1 ? "1 aktiver Vorgang" : act + " aktive Vorgänge",
                act > 0 ? new HBox(10, dlBar, dlPct) : null, () -> show("downloads"), null);
        int upd = updateCount.get();
        Node upTile = tile("refresh", "Updates", upd == 0 ? "Alles aktuell" : upd == 1 ? "1 Update verfügbar" : upd + " Updates verfügbar",
                null, () -> show("updates"), updateCount);
        Node mpTile = serverTile();
        Node stTile = tile("settings", "Einstellungen", "Launcher & Spiel", null, () -> show("einstellungen"), null);
        HBox tiles = new HBox(18, dlTile, upTile, mpTile, stTile);
        for (Node n : tiles.getChildren()) HBox.setHgrow(n, Priority.ALWAYS);

        VBox page = new VBox(18, hero, middle, tiles);
        page.getStyleClass().addAll("seite", "dashboard");
        ScrollPane sp = new ScrollPane(page);
        sp.setFitToWidth(true);
        sp.setFitToHeight(true);
        sp.getStyleClass().add("seiten-scroll");
        // Titelbild waechst in hohen Fenstern mit (1440p/2160p), bleibt aber im Verhaeltnis zur Vorlage
        hero.prefHeightProperty().bind(Bindings.createDoubleBinding(() ->
                Math.max(236, Math.min(560, 340 + (sp.getHeight() - 850) * (sp.getHeight() < 850 ? 1.0 : 0.45))), sp.heightProperty()));
        hero.minHeightProperty().bind(hero.prefHeightProperty());
        return sp;
    }

    // ---------------------------------------------------------------- Server (seit 0.15.0)

    private String serverAdresse() {
        return settings.getProperty("server.adresse", "").trim();
    }

    /** Fragt den Server im Hintergrund ab und aktualisiert die Kachel. */
    private void refreshServerAsync() {
        String adr = serverAdresse();
        if (adr.isEmpty()) {
            serverOnline.set(false);
            serverZeile.set("Adresse in den Einstellungen eintragen");
            serverDetails.set("");
            return;
        }
        if (serverAbfrageLaeuft) return;
        serverAbfrageLaeuft = true;
        if (serverZeile.get().isEmpty() || serverZeile.get().startsWith("Adresse")) serverZeile.set("Prüfe Server ...");
        Thread t = new Thread(() -> {
            ServerStatus.Status st = ServerStatus.abfragen(adr, 4000);
            Platform.runLater(() -> {
                serverAbfrageLaeuft = false;
                if (!adr.equals(serverAdresse())) { refreshServerAsync(); return; }
                serverOnline.set(st.online());
                if (st.online()) {
                    serverZeile.set("Online · " + st.spieler() + "/" + st.max() + " Spieler");
                    StringBuilder d = new StringBuilder(adr);
                    if (!st.motd().isEmpty()) d.append("\n").append(st.motd());
                    if (!st.version().isEmpty()) d.append("\nVersion: ").append(st.version());
                    if (!st.namen().isEmpty()) d.append("\nGerade online: ").append(String.join(", ", st.namen()));
                    d.append("\nAntwortzeit: ").append(st.pingMs()).append(" ms");
                    serverDetails.set(d.toString());
                } else {
                    serverZeile.set("Offline · " + st.fehler());
                    serverDetails.set(adr + "\n" + st.fehler() + "\nKlick: erneut prüfen");
                }
            });
        }, "server-status");
        t.setDaemon(true);
        t.start();
    }

    private Node serverTile() {
        StackPane ic = new StackPane(Ui.icon("server", 52));
        ic.getStyleClass().add("kachel-symbol");
        Label sub = Ui.label("", "kachel-unter");
        sub.textProperty().bind(serverZeile);
        Region dot = new Region();
        dot.getStyleClass().add("status-punkt");
        dot.styleProperty().bind(Bindings.when(serverOnline).then("-fx-background-color:#3ddc84;").otherwise("-fx-background-color:#8a8d99;"));
        dot.setMinSize(9, 9);
        dot.setMaxSize(9, 9);
        HBox subRow = new HBox(7, dot, sub);
        subRow.setAlignment(Pos.CENTER_LEFT);
        Button join = Ui.button("Beitreten", "play", "primaer");
        join.getStyleClass().add("kachel-knopf");
        join.visibleProperty().bind(serverOnline);
        join.managedProperty().bind(serverOnline);
        join.disableProperty().bind(locked);
        join.setOnAction(e -> joinServer());
        VBox text = new VBox(4, Ui.label("Blackspire-Server", "kachel-titel"), subRow, join);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox h = new HBox(20, ic, text);
        h.setMinHeight(124);
        h.setPrefHeight(124);
        h.setPrefWidth(300);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().addAll("kachel", "klickbar");
        Runnable click = () -> { if (serverAdresse().isEmpty()) show("einstellungen"); else refreshServerAsync(); };
        h.setOnMouseClicked(e -> { if (!(e.getTarget() instanceof Node n && isInside(n, join))) click.run(); });
        h.setFocusTraversable(true);
        h.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) click.run(); });
        h.accessibleTextProperty().bind(Bindings.concat("Blackspire-Server: ", serverZeile));
        Tooltip tip = new Tooltip();
        tip.textProperty().bind(serverDetails);
        Tooltip.install(h, tip);
        return h;
    }

    private static boolean isInside(Node n, Node parent) {
        for (Node x = n; x != null; x = x.getParent()) if (x == parent) return true;
        return false;
    }

    /** Startet Blackspire Arcane (sonst Vanilla) und verbindet direkt mit dem eingetragenen Server. */
    private void joinServer() {
        String adr = serverAdresse();
        if (adr.isEmpty() || gameRunning.get()) return;
        if (!konto.angemeldet()) {
            lastStatus.set("Bitte zuerst mit deinem Microsoft-Konto anmelden – ohne Anmeldung startet kein Spiel.");
            show("account");
            return;
        }
        service.joinOnNextStart(adr);
        naechsterStartBeitritt = true;
        startGame(packs.isEmpty() ? null : packs.get(0));
        naechsterStartBeitritt = false;
    }

    private Button linkButton(String text, Runnable r) {
        Button b = new Button(text);
        b.setGraphic(Ui.glyph("pfeil", 16, Color.web("#e8eaf1")));
        b.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
        b.getStyleClass().add("link-knopf");
        b.setOnAction(e -> r.run());
        return b;
    }

    private List<Node> newsItems() {
        List<Node> out = new ArrayList<>();
        if (update != null) {
            out.add(newsRow("assets/v3/abgeleitet/news-launcher.png", "BLACKSPIRE STUDIOS", "Launcher " + update.version() + " verfügbar",
                    "Installiert ist " + SelfUpdate.currentVersion() + ". Ein Klick lädt das Update und installiert es.",
                    "Neu", this::installUpdate));
        }
        java.time.format.DateTimeFormatter tag = java.time.format.DateTimeFormatter.ofPattern("d. MMM", java.util.Locale.GERMANY);
        // Dashboard: nur die neueste Launcher-Version, damit Changelogs nicht verdraengt werden (alle unter "Alle anzeigen")
        List<Neuigkeiten.Eintrag> dashboard = new ArrayList<>();
        boolean launcherDa = false;
        for (Neuigkeiten.Eintrag e : neuigkeiten) {
            if (dashboard.size() >= 4) break;
            if ("launcher".equals(e.bereich())) {
                if (launcherDa) continue;
                launcherDa = true;
            }
            dashboard.add(e);
        }
        for (Neuigkeiten.Eintrag e : dashboard) {
            String[] art = switch (e.bereich()) {
                case "launcher" -> new String[]{"news-launcher", "BLACKSPIRE LAUNCHER"};
                case "arcane" -> new String[]{"news-arcane", "BLACKSPIRE ARCANE"};
                case "tech" -> new String[]{"news-tech", "BLACKSPIRE TECH"};
                case "mods" -> new String[]{"news-arcane", "BLACKSPIRE MODS"};
                default -> new String[]{"news-launcher", "BLACKSPIRE STUDIOS"};
            };
            String wann = e.zeitMs() > 0 ? java.time.Instant.ofEpochMilli(e.zeitMs()).atZone(java.time.ZoneId.systemDefault()).format(tag) : "";
            // Klick zeigt den ganzen Text (Changelogs sind mehrzeilig), seit 0.15.1
            out.add(newsRow("assets/v3/abgeleitet/" + art[0] + ".png", art[1], e.titel(), Neuigkeiten.vorschau(e.text()), wann,
                    () -> ChangelogFenster.zeigen(stage, e.titel(), List.of(e), getHostServices()::showDocument)));
        }
        if (neuigkeiten.isEmpty()) {
            out.add(newsRow("assets/v3/abgeleitet/news-launcher.png", "BLACKSPIRE LAUNCHER", "Launcher v" + LauncherInfo.VERSION,
                    "Server-Status, Crash-Hilfe, Welten-Backup, Discord-Status, Spielzeit und Screenshot-Galerie.", "Installiert", null));
        }
        for (Pack p : packs) {
            long fixed = p.mods().stream().filter(m -> !m.optional()).count();
            out.add(newsRow("assets/v3/abgeleitet/news-arcane.png", "BLACKSPIRE ARCANE",
                    p.title() + (p.version().equals("-") ? "" : " – Stand " + p.version()),
                    "Forge " + p.mcVersion() + " (" + p.forgeVersion() + ")" + (fixed > 0 ? ", " + fixed + " Mods immer dabei" : "")
                            + (p.choices().isEmpty() ? "" : ", " + p.choices().size() + " Zusatz-Mods wählbar") + ".",
                    instanceExists(p.instance()) ? "Installiert" : "Bereit", () -> show("bibliothek")));
            p.mods().stream().filter(m -> m.id().contains("industrial")).findFirst().ifPresent(m ->
                    out.add(newsRow("assets/v3/abgeleitet/news-tech.png", "BLACKSPIRE TECH", m.name(),
                            "Die Technik-Mod ist Teil von " + p.title() + (m.optional() ? " (per Häkchen wählbar)." : "."),
                            "Im Paket", () -> show("bibliothek"))));
        }
        for (Modpacks.Modpack m : modpacks) {
            String v = modpackUpdates.get(m.slug());
            if (v != null) out.add(newsRow("assets/v3/abgeleitet/news-launcher.png", "MODPACK", "Update für " + m.title(),
                    "Version " + v + " ist verfügbar (installiert: " + m.version() + ").", "Update", () -> show("bibliothek")));
        }
        return out.subList(0, Math.min(out.size(), 6)); // was nicht passt, schneidet der Rahmen ab (Clip)
    }

    private HBox newsRow(String img, String tag, String title, String text, String right, Runnable action) {
        StackPane thumb = Ui.cover(Ui.image(img), 140, 60, 6);
        Label tg = Ui.chip(tag, "chip-tag");
        Label r = Ui.label(right, "klein");
        r.setMinWidth(Region.USE_PREF_SIZE);
        HBox top = new HBox(10, tg, Ui.spacer(), r);
        top.setAlignment(Pos.CENTER_LEFT);
        Label t = Ui.label(title, "news-titel");
        Label s = Ui.label(text, "news-text");
        t.setMinWidth(0);
        s.setMinWidth(0);
        VBox v = new VBox(0, top, t, s);
        v.setMinWidth(0);
        HBox.setHgrow(v, Priority.ALWAYS);
        HBox h = new HBox(16, thumb, v);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("news-zeile");
        if (action != null) {
            h.setOnMouseClicked(e -> action.run());
            h.getStyleClass().add("klickbar");
        }
        return h;
    }

    private HBox dashRow(Node cover, String title, String sub, String ver, boolean installed, Runnable play, ContextMenu menu) {
        Label t = Ui.label(title, "pack-titel");
        Label s = Ui.label(sub, "pack-unter");
        Label v = Ui.chip(ver, "chip-version");
        v.setMinWidth(Region.USE_PREF_SIZE);
        Label ok = Ui.label(installed ? "Installiert" : "Nicht installiert", installed ? "ok-text" : "klein");
        ok.setMinWidth(installed ? Region.USE_PREF_SIZE : 0);
        chipsMin(ok);
        if (installed) ok.setGraphic(okPunkt());
        HBox chips = new HBox(10, v, ok);
        chips.setMinWidth(0);
        chips.setAlignment(Pos.CENTER_LEFT);
        VBox text = new VBox(3, t, s, chips);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        Button p = Ui.button("Spielen", "play", "primaer");
        p.setAccessibleText(title + " spielen");
        p.disableProperty().bind(locked);
        p.setOnAction(e -> play.run());
        Button more = Ui.iconButton("more", "Weitere Aktionen für " + title);
        more.setOnAction(e -> menu.show(more, Side.BOTTOM, 0, 4));
        HBox h = new HBox(18, cover, text, p, more);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("pack-zeile");
        return h;
    }

    private static void chipsMin(Label l) {
        l.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
    }

    private Node tile(String icon, String title, String sub, Node extra, Runnable action, IntegerProperty badge) {
        StackPane ic = new StackPane(Ui.icon(icon, 52));
        ic.getStyleClass().add("kachel-symbol");
        VBox text = new VBox(2, Ui.label(title, "kachel-titel"), Ui.label(sub, "kachel-unter"));
        text.setAlignment(Pos.CENTER_LEFT);
        if (extra != null) text.getChildren().add(extra);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox h = new HBox(20, ic, text);
        if (badge != null) {
            Label b = Ui.badge(badge);
            StackPane bp = new StackPane(b);
            bp.setAlignment(Pos.TOP_RIGHT);
            bp.setMaxHeight(Double.MAX_VALUE);
            h.getChildren().add(bp);
        }
        h.setMinHeight(124);
        h.setPrefHeight(124);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().addAll("kachel", "klickbar");
        h.setOnMouseClicked(e -> action.run());
        h.setFocusTraversable(true);
        h.setAccessibleText(title + ": " + sub);
        h.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) action.run(); });
        h.setPrefWidth(300);
        return h;
    }

    /** Gruener Punkt mit Haken wie "Installiert" in den Vorlagen. */
    private static Node okPunkt() {
        Circle c = new Circle(7, Color.web("#3fcf7f"));
        javafx.scene.shape.SVGPath hk = new javafx.scene.shape.SVGPath();
        hk.setContent("M-3.5 0 L-1 2.6 L3.8 -2.4");
        hk.setStroke(Color.web("#0d2a18"));
        hk.setStrokeWidth(1.8);
        hk.setFill(null);
        return new StackPane(c, hk);
    }

    private Node packCover(Pack p) {
        StackPane c = Ui.cover(Ui.image("assets/v3/abgeleitet/cover-arcane.png"), 116, 104, 8);
        ImageView e = new ImageView(Ui.image("assets/emblem.png"));
        e.setFitHeight(84);
        e.setPreserveRatio(true);
        c.getChildren().add(e);
        return c;
    }

    private Node modpackIcon(Modpacks.Modpack m) {
        StackPane c = Ui.cover(Ui.image("assets/v3/abgeleitet/cover-studios.png"), 116, 104, 8);
        ImageView iv = new ImageView(Ui.iconImage("cube", "active"));
        iv.setFitWidth(64);
        iv.setFitHeight(64);
        iv.setPreserveRatio(true);
        ModSymbole.load(m.iconUrl(), iv::setImage);
        c.getChildren().add(iv);
        return c;
    }

    private static String packTagline(Pack p) {
        return p.title().toLowerCase(Locale.ROOT).contains("arcane") ? "Magie · Klassen · Rituale" : "Forge · Minecraft " + p.mcVersion();
    }

    // =====================================================================================================
    // Bibliothek
    // =====================================================================================================

    private Node library() {
        double avail = content.getWidth() > 0 ? content.getWidth() : stage.getWidth() - 250;
        libraryWidth = avail;
        CARD_W = Math.max(300, Math.floor((avail - 40 - 14 - 2 * 18) / 3) - 12);
        Node head = pageWithBanner(Ui.pageHead("library", "Bibliothek", "Deine installierten Spiele und Spielinstanzen"),
                "assets/v3/abgeleitet/banner-burg.png");

        // Reiter, Suche, Sortierung, Ansicht
        ToggleGroup tg = new ToggleGroup();
        HBox tabs = new HBox(4);
        tabs.getStyleClass().add("reiter-gruppe");
        String[][] defs = {{"alle", "Alle (" + (packs.size() + modpacks.size() + 1) + ")"},
                {"blackspire", "Blackspire (" + packs.size() + ")"}, {"modpacks", "Modpacks (" + modpacks.size() + ")"}, {"vanilla", "Vanilla"},
                {"favoriten", "Favoriten (" + favoriten().size() + ")"}};
        for (String[] d : defs) {
            ToggleButton t = new ToggleButton(d[1]);
            t.getStyleClass().add("reiter-klein");
            t.setMinWidth(Region.USE_PREF_SIZE);
            t.setToggleGroup(tg);
            t.setSelected(d[0].equals(libraryTab));
            t.setOnAction(e -> { libraryTab = d[0]; refreshPage(); });
            tabs.getChildren().add(t);
        }
        TextField search = new TextField(librarySearch);
        search.setPromptText("Bibliothek durchsuchen ...");
        search.setAccessibleText("Bibliothek durchsuchen");
        search.getStyleClass().add("suchfeld");
        StackPane sbox = new StackPane(search, Ui.icon("search", 18));
        StackPane.setAlignment(sbox.getChildren().get(1), Pos.CENTER_LEFT);
        sbox.getChildren().get(1).setTranslateX(12);
        sbox.getChildren().get(1).setMouseTransparent(true);
        sbox.setPrefWidth(280);
        sbox.setMinWidth(120);
        HBox.setHgrow(sbox, Priority.SOMETIMES);
        tabs.setMinWidth(Region.USE_PREF_SIZE);
        ComboBox<String> sort = new ComboBox<>(FXCollections.observableArrayList("Zuletzt gespielt", "Name"));
        sort.getSelectionModel().select(settings.getProperty("bibliothek.sortierung", "Zuletzt gespielt"));
        sort.setAccessibleText("Sortierung");
        sort.setOnAction(e -> { settings.setProperty("bibliothek.sortierung", sort.getValue()); saveSettings(); refreshPage(); });
        ToggleGroup vg = new ToggleGroup();
        ToggleButton gridB = new ToggleButton(), listB = new ToggleButton();
        gridB.setGraphic(Ui.icon("grid", 18));
        listB.setGraphic(Ui.icon("list", 18));
        gridB.setAccessibleText("Kachelansicht");
        listB.setAccessibleText("Nur Tabelle");
        for (ToggleButton t : List.of(gridB, listB)) { t.setToggleGroup(vg); t.getStyleClass().add("ansicht-knopf"); }
        (libraryList ? listB : gridB).setSelected(true);
        gridB.setOnAction(e -> { libraryList = false; refreshPage(); });
        listB.setOnAction(e -> { libraryList = true; refreshPage(); });
        HBox tools = new HBox(12, tabs, Ui.spacer(), sbox, sort, new HBox(2, gridB, listB));
        tools.setAlignment(Pos.CENTER_LEFT);

        // Eintraege sammeln (echte Daten), filtern und sortieren
        record Item(String key, String title, Node card, Node row, long last) {}
        List<Item> items = new ArrayList<>();
        for (Pack p : packs) if (inTab("blackspire")) items.add(new Item("pack:" + p.instance(), p.title(), packCard(p), packRow(p), lastPlayed("pack:" + p.instance())));
        for (Modpacks.Modpack m : modpacks) if (inTab("modpacks")) items.add(new Item("modpack:" + m.instance(), m.title(), modpackCard(m), modpackRow(m), lastPlayed("modpack:" + m.instance())));
        if (inTab("vanilla")) items.add(new Item("vanilla", "Minecraft Vanilla", vanillaCard(), vanillaRow(), lastPlayedPrefix("vanilla:")));
        if ("favoriten".equals(libraryTab)) items.removeIf(i -> !favoriten().contains(i.key()));
        for (Item i : items) addStar(i.card(), i.key(), i.title());
        String q = librarySearch.trim().toLowerCase(Locale.ROOT);
        items.removeIf(i -> !q.isEmpty() && !i.title().toLowerCase(Locale.ROOT).contains(q));
        if ("Name".equals(sort.getValue())) items.sort(Comparator.comparing(i -> i.title().toLowerCase(Locale.ROOT)));
        else items.sort(Comparator.comparingLong(Item::last).reversed());

        FlowPane cards = new FlowPane(18, 18);
        cards.getStyleClass().add("karten-raster");
        for (Item i : items) cards.getChildren().add(i.card());
        Ui.setShown(cards, !libraryList);

        VBox table = new VBox(0);
        table.getStyleClass().add("tabelle");
        table.getChildren().add(tableHead());
        for (Item i : items) table.getChildren().add(i.row());
        if (items.isEmpty()) table.getChildren().add(Ui.label(!q.isEmpty() ? "Keine Treffer für „" + librarySearch + "“."
                : "favoriten".equals(libraryTab) ? "Noch keine Favoriten – auf den Stern einer Karte klicken." : "Noch nichts installiert.", "leer-hinweis"));
        Button newInst = Ui.button("Modpack hinzufügen", "plus", "primaer");
        newInst.setOnAction(e -> show("entdecken"));
        VBox instances = Ui.panel(Ui.panelHead("layers", "Spielinstanzen", "Verwalte deine Instanzen, Versionen und Mods", newInst), table);

        // Zusatz-Mods und Mod-Updates der Blackspire-Pakete
        VBox extras = new VBox(16);
        for (Pack p : packs) if (inTab("blackspire") && (q.isEmpty() || p.title().toLowerCase(Locale.ROOT).contains(q))) extras.getChildren().add(packDetails(p));
        if (packNote != null) extras.getChildren().add(Ui.label(packNote, "klein"));

        VBox inner = new VBox(18, cards, instances, extras);
        ScrollPane scroll = new ScrollPane(inner);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("seiten-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        inner.widthProperty().addListener((o, a, b) -> cards.setPrefWrapLength(b.doubleValue()));

        // Unten: Speicherplatz und Update-Status
        HBox bottom = libraryBottom();

        VBox root = new VBox(16, head, tools, scroll, bottom);
        root.getStyleClass().add("seite");
        // Suche erst nach dem Aufbau verbinden (sonst baut jeder Tastendruck die Seite neu, Fokus bleibt im Feld)
        search.textProperty().addListener((o, a, b) -> {
            librarySearch = b;
            Platform.runLater(() -> {
                refreshPage();
                Node f = content.lookup(".suchfeld");
                if (f instanceof TextField tf) { tf.requestFocus(); tf.positionCaret(tf.getText().length()); }
            });
        });
        return root;
    }

    private boolean inTab(String tab) {
        return "alle".equals(libraryTab) || "favoriten".equals(libraryTab) || tab.equals(libraryTab);
    }

    /** Favoriten der Bibliothek (Schluessel pack:..., modpack:..., vanilla), gespeichert in den Einstellungen. */
    private Set<String> favoriten() {
        Set<String> out = new LinkedHashSet<>();
        for (String k : settings.getProperty("favoriten", "").split(",")) if (!k.isBlank()) out.add(k.trim());
        return out;
    }

    private void toggleFavorit(String key) {
        Set<String> f = favoriten();
        if (!f.remove(key)) f.add(key);
        settings.setProperty("favoriten", String.join(",", f));
        saveSettings();
        refreshPage();
    }

    /** Stern oben rechts auf dem Cover einer Bibliothekskarte. */
    private void addStar(Node card, String key, String title) {
        if (!(card instanceof VBox v) || v.getChildren().isEmpty() || !(v.getChildren().get(0) instanceof StackPane cover)) return;
        boolean on = favoriten().contains(key);
        Button star = new Button();
        Node g = Ui.glyph("stern", 22, on ? Color.web("#ffd27a") : Color.TRANSPARENT);
        if (!on) ((javafx.scene.shape.SVGPath) ((javafx.scene.Group) ((StackPane) g).getChildren().get(0)).getChildren().get(0)).setStroke(Color.WHITE);
        star.setGraphic(g);
        star.getStyleClass().add("stern-knopf");
        star.setAccessibleText((on ? "Aus Favoriten entfernen: " : "Zu Favoriten: ") + title);
        star.setTooltip(new Tooltip(on ? "Aus den Favoriten entfernen" : "Zu den Favoriten"));
        star.setOnAction(e -> toggleFavorit(key));
        StackPane.setAlignment(star, Pos.TOP_RIGHT);
        StackPane.setMargin(star, new Insets(10, 10, 0, 0));
        cover.getChildren().add(star);
    }

    private HBox libraryBottom() {
        Label disk = Ui.label("Speicherplatz", "zeilen-titel");
        disk.setGraphic(Ui.icon("disk", 22));
        Label free = Ui.label("", "klein");
        ProgressBar used = new ProgressBar(0);
        used.setPrefWidth(320);
        used.setAccessibleText("Belegter Speicherplatz");
        try {
            Files.createDirectories(service.paths().root);
            FileStore fs = Files.getFileStore(service.paths().root);
            long f = fs.getUsableSpace(), t = fs.getTotalSpace();
            free.setText(gb(f) + " frei von " + gb(t));
            used.setProgress(t > 0 ? 1 - (double) f / t : 0);
        } catch (IOException e) {
            free.setText("unbekannt");
        }
        VBox d = new VBox(4, new HBox(18, disk, free), used);
        int upd = updateCount.get();
        Label state = Ui.label(upd == 0 ? "Alle Spiele sind aktuell" : upd == 1 ? "1 Update verfügbar" : upd + " Updates verfügbar",
                upd == 0 ? "ok-text-gross" : "warn-text");
        state.setGraphic(Ui.icon(upd == 0 ? "check" : "update", upd == 0 ? "success" : "active", 22));
        Button check = Ui.button("Nach Updates suchen", "refresh", "sekundaer");
        check.setOnAction(e -> { check.setDisable(true); check.setText("Suche ..."); refreshAll(); });
        HBox h = new HBox(24, d, Ui.spacer(), state, check);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("aktionsleiste");
        return h;
    }

    private Node pageWithBanner(Node head, String banner) {
        // Die Kulisse liegt seit der Angleichung an die Vorlagen fensterweit hinter Kopf und Titel (siehe start)
        if (banner != null) return head;
        StackPane p = new StackPane();
        ImageView img = new ImageView(Ui.image(banner));
        img.setFitHeight(130);
        img.setPreserveRatio(true);
        img.setMouseTransparent(true);
        img.setOpacity(0.9);
        StackPane.setAlignment(img, Pos.CENTER_RIGHT);
        StackPane.setAlignment(head, Pos.CENTER_LEFT);
        p.getChildren().addAll(img, head);
        p.setMinHeight(96);
        p.setPrefHeight(96);
        p.getStyleClass().add("seiten-banner");
        Region clip = new Region();
        p.setClip(new javafx.scene.shape.Rectangle(0, 0, 4000, 96) {{
            widthProperty().bind(p.widthProperty());
        }});
        clip.setManaged(false);
        return p;
    }

    private VBox cardBase(Node cover, String title, String sub, Node... buttons) {
        Label t = Ui.label(title, "karte-titel-gross");
        Label s = Ui.label(sub, "klein");
        VBox text = new VBox(2, t, s);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(10, text);
        row.getChildren().addAll(buttons);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("karte-inhalt");
        VBox card = new VBox(cover, row);
        card.getStyleClass().add("spiel-karte");
        card.setPrefWidth(CARD_W + 12);
        card.setMaxWidth(CARD_W + 12);
        return card;
    }

    private StackPane coverWithBrand(String img, String brand, boolean installed, Node extra) {
        StackPane c = Ui.cover(Ui.image(img), CARD_W, Math.round(CARD_W * 0.42), 9);
        Region shade = new Region();
        shade.getStyleClass().add("cover-schatten");
        c.getChildren().add(shade);
        if (brand != null) {
            Node b = brandTitle(brand, Math.round(CARD_W * 0.13));
            StackPane.setAlignment(b, Pos.CENTER_RIGHT);
            StackPane.setMargin(b, new Insets(0, Math.round(CARD_W * 0.07), 8, 0));
            c.getChildren().add(b);
        }
        if (extra != null) c.getChildren().add(extra);
        if (installed) {
            Label ok = Ui.chip("Installiert", "chip-ok");
            ok.setGraphic(Ui.icon("check", "success", 14));
            StackPane.setAlignment(ok, Pos.BOTTOM_LEFT);
            StackPane.setMargin(ok, new Insets(0, 0, 12, 14));
            c.getChildren().add(ok);
        }
        return c;
    }

    /**
     * Grosser Schriftzug wie auf den Vorlagen-Karten ("BLACKSPIRE" / "ARCANE"), aber in unserer Hausschrift:
     * erstes Wort silbrig-weiss, der Rest violett.
     */
    private Node brandTitle(String brand, double size) {
        String[] w = brand.trim().toUpperCase(Locale.ROOT).split("\\s+", 2);
        javafx.scene.canvas.Canvas top = Hausschrift.get().render(w[0], size, Color.WHITE);
        Node topN = tint(top, new javafx.scene.paint.LinearGradient(0, 0, 0, 1, true, javafx.scene.paint.CycleMethod.NO_CYCLE,
                new javafx.scene.paint.Stop(0, Color.web("#ffffff")), new javafx.scene.paint.Stop(1, Color.web("#bfc3d4"))));
        VBox v = new VBox(-size * 0.12, topN);
        if (w.length > 1) {
            javafx.scene.canvas.Canvas bottom = Hausschrift.get().render(w[1], size * 0.95, Color.WHITE);
            v.getChildren().add(tint(bottom, new javafx.scene.paint.LinearGradient(0, 0, 0, 1, true, javafx.scene.paint.CycleMethod.NO_CYCLE,
                    new javafx.scene.paint.Stop(0, Color.web("#e2c9ff")), new javafx.scene.paint.Stop(1, Color.web("#9a5cf5")))));
        }
        v.setAlignment(Pos.CENTER);
        v.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        javafx.scene.effect.DropShadow glow = new javafx.scene.effect.DropShadow(16, Color.rgb(0, 0, 0, 0.9));
        glow.setSpread(0.25);
        v.setEffect(glow);
        return v;
    }

    /** Faerbt eine Hausschrift-Zeichnung ein (Farbe nur dort, wo Schrift ist). */
    private static Node tint(javafx.scene.canvas.Canvas c, javafx.scene.paint.Paint paint) {
        c.setEffect(new javafx.scene.effect.Blend(javafx.scene.effect.BlendMode.SRC_ATOP, null,
                new javafx.scene.effect.ColorInput(0, 0, c.getWidth(), c.getHeight(), paint)));
        return c;
    }

    private Node packCard(Pack p) {
        StackPane cover = coverWithBrand("assets/v3/abgeleitet/cover-arcane.png", p.title(), instanceExists(p.instance()), null);
        Button play = Ui.button("Spielen", "play", "primaer");
        play.setAccessibleText(p.title() + " spielen");
        play.disableProperty().bind(locked);
        play.setOnAction(e -> startGame(p));
        Button more = Ui.iconButton("settings", "Einstellungen von " + p.title());
        ContextMenu m = packMenu(p);
        more.setOnAction(e -> m.show(more, Side.BOTTOM, 0, 4));
        VBox card = cardBase(cover, p.title(), (p.version().equals("-") ? "" : "Stand " + p.version() + "  ·  ") + p.mcVersion(), play, more);
        card.getStyleClass().add("hervorgehoben");
        return card;
    }

    private Node modpackCard(Modpacks.Modpack m) {
        ImageView iv = new ImageView(Ui.iconImage("cube", "active"));
        iv.setFitWidth(84);
        iv.setFitHeight(84);
        iv.setPreserveRatio(true);
        iv.setClip(new javafx.scene.shape.Rectangle(84, 84) {{ setArcWidth(18); setArcHeight(18); }});
        ModSymbole.load(m.iconUrl(), iv::setImage);
        StackPane cover = coverWithBrand("assets/v3/abgeleitet/cover-studios.png", null, true, iv);
        Button play = Ui.button("Spielen", "play", "primaer");
        play.setAccessibleText(m.title() + " spielen");
        play.disableProperty().bind(locked);
        play.setOnAction(e -> startModpack(m));
        Button more = Ui.iconButton("settings", "Aktionen für " + m.title());
        ContextMenu cm = modpackMenu(m);
        more.setOnAction(e -> cm.show(more, Side.BOTTOM, 0, 4));
        return cardBase(cover, m.title(), "v" + m.version() + "  |  " + m.loaderName() + " " + m.mc(), play, more);
    }

    private Node vanillaCard() {
        StackPane cover = coverWithBrand("assets/v3/abgeleitet/cover-vanilla.png", null, false, null);
        Label mc = Ui.label("Minecraft", "cover-titel");
        VBox t = new VBox(0, mc);
        t.setAlignment(Pos.CENTER);
        t.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        cover.getChildren().add(t);
        Button play = Ui.button("Spielen", "play", "primaer");
        play.setAccessibleText("Vanilla spielen");
        play.disableProperty().bind(locked.or(versionBox.valueProperty().isNull()));
        play.setOnAction(e -> startGame(null));
        filter.setPrefWidth(140);
        versionBox.setPrefWidth(150);
        HBox sel = new HBox(8, filter, versionBox);
        sel.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        StackPane.setAlignment(sel, Pos.BOTTOM_CENTER);
        StackPane.setMargin(sel, new Insets(0, 0, 12, 0));
        StackPane.setAlignment(t, Pos.CENTER);
        t.setTranslateY(-26);
        cover.getChildren().add(sel);
        return cardBase(cover, "Minecraft Vanilla", "Ohne Mods · eigene Instanz je Version", play);
    }

    private Node tableHead() {
        GridPane g = tableGrid();
        String[] cols = {"", "Name", "Version", "Modloader", "Zuletzt gespielt", "Status", ""};
        for (int i = 0; i < cols.length; i++) g.add(Ui.label(cols[i], "tabelle-kopf"), i, 0);
        g.getStyleClass().add("tabelle-kopfzeile");
        return g;
    }

    private GridPane tableGrid() {
        GridPane g = new GridPane();
        g.setHgap(14);
        double[] w = {48, -1, 110, 170, 190, 160, 190};
        for (double d : w) {
            ColumnConstraints c = new ColumnConstraints();
            // Spalten duerfen in schmalen Fenstern schrumpfen (Kompaktmodus), Name waechst
            if (d < 0) { c.setHgrow(Priority.ALWAYS); c.setMinWidth(140); }
            else { c.setMinWidth(Math.min(d, Math.max(48, d * 0.55))); c.setPrefWidth(d); c.setHgrow(Priority.NEVER); }
            g.getColumnConstraints().add(c);
        }
        g.setAlignment(Pos.CENTER_LEFT);
        return g;
    }

    private Node tableRow(Node icon, String name, String sub, String version, String loader, String last, String state,
                          String stateStyle, Runnable play, ContextMenu menu, String title) {
        GridPane g = tableGrid();
        VBox n = new VBox(0, Ui.label(name, "zeilen-titel"), Ui.label(sub, "klein"));
        Label st = Ui.label(state, "status-zeile");
        Circle dot = new Circle(5, Color.web(stateStyle.equals("ok-text") ? "#75d6a4" : stateStyle.equals("warn-text") ? "#ffd27a" : "#a8b0c2"));
        st.setGraphic(dot);
        Button p = new Button();
        p.setGraphic(Ui.glyph("play", 17, Color.WHITE));
        p.getStyleClass().addAll("primaer", "icon-knopf");
        p.setAccessibleText(title + " spielen");
        p.setTooltip(new Tooltip("Spielen"));
        p.disableProperty().bind(play == null ? new SimpleBooleanProperty(true) : locked);
        if (play != null) p.setOnAction(e -> play.run());
        Button gear = Ui.iconButton("settings", "Einstellungen (Arbeitsspeicher, Java)");
        gear.setOnAction(e -> show("einstellungen"));
        Button more = Ui.iconButton("more", "Weitere Aktionen für " + title);
        more.setOnAction(e -> menu.show(more, Side.BOTTOM, -120, 4));
        HBox actions = new HBox(10, p, gear, more);
        actions.setAlignment(Pos.CENTER_RIGHT);
        // "Heute, 19:35 · 3 Std." -> Datum oben, Spielzeit klein darunter (seit 0.15.0)
        int sep = last.indexOf(" · ");
        Node lastCell = sep < 0 ? Ui.label(last, "wert")
                : new VBox(1, Ui.label(last.substring(0, sep), "wert"), Ui.label(last.substring(sep + 3) + " gespielt", "klein"));
        g.addRow(0, icon, n, Ui.label(version, "wert"), Ui.label(loader, "wert"), lastCell, st, actions);
        g.getStyleClass().add("tabelle-zeile");
        return g;
    }

    private Node smallIcon(String img, String url) {
        StackPane s = Ui.cover(Ui.image(img), 40, 40, 6);
        if (url != null) {
            ImageView iv = (ImageView) s.getChildren().get(0);
            ModSymbole.load(url, im -> { iv.setViewport(null); iv.setImage(im); });
        }
        return s;
    }

    private Node packRow(Pack p) {
        List<ModBrowser.Entry> up = modUpdates.get(p.instance());
        boolean hasUp = up != null && !up.isEmpty();
        return tableRow(smallIcon("assets/v3/abgeleitet/cover-arcane.png", null), p.title(),
                "Blackspire-Paket · Instanz „" + p.instance() + "“", p.mcVersion(), "Forge " + p.forgeVersion(),
                lastWhenMitZeit("pack:" + p.instance()), hasUp ? up.size() + " Mod-Updates" : instanceExists(p.instance()) ? "Bereit" : "Wird beim Start installiert",
                hasUp ? "warn-text" : instanceExists(p.instance()) ? "ok-text" : "klein", () -> startGame(p), packMenu(p), p.title());
    }

    private Node modpackRow(Modpacks.Modpack m) {
        String v = modpackUpdates.get(m.slug());
        return tableRow(smallIcon("assets/v3/abgeleitet/cover-studios.png", m.iconUrl()), m.title(),
                "Modrinth-Modpack · Version " + m.version(), m.mc(), m.loaderName() + " " + m.loaderVersion(),
                lastWhenMitZeit("modpack:" + m.instance()), v != null ? "Update: " + v : "Bereit", v != null ? "warn-text" : "ok-text",
                () -> startModpack(m), modpackMenu(m), m.title());
    }

    private Node vanillaRow() {
        String last = lastKeyPrefix("vanilla:");
        String ver = last == null ? settings.getProperty("version", "–") : last.substring("vanilla:".length());
        ContextMenu cm = new ContextMenu(menu("Spielordner öffnen", "folder", () -> openFolder(service.paths().instance("vanilla-" + ver))));
        return tableRow(smallIcon("assets/v3/abgeleitet/cover-vanilla.png", null), "Minecraft Vanilla",
                "Version oben in der Karte wählen", ver, "–", last == null ? "noch nie" : lastWhenMitZeit(last),
                versions == null ? "Offline" : "Bereit", versions == null ? "klein" : "ok-text",
                versionBox.getValue() == null ? null : () -> startGame(null), cm, "Vanilla");
    }

    private ContextMenu packMenu(Pack p) {
        Path dir = service.paths().instance(p.instance());
        return new ContextMenu(
                menu("Mods suchen (Modrinth)", "search", () -> openModBrowser(p)),
                menu("Mods-Ordner öffnen", "folder", () -> openFolder(dir.resolve("mods"))),
                menu("Spielordner öffnen", "folder", () -> openFolder(dir)),
                menu("Zusatz-Mods wählen", "settings", () -> show("bibliothek")),
                menu("Screenshots ansehen", "eye", () -> zeigeScreenshots(p.instance())),
                new SeparatorMenuItem(),
                backupItem(p.instance(), p.title()),
                menu("Backups öffnen", "folder", () -> openFolder(WeltenBackup.ordner(service.paths(), p.instance()))));
    }

    // ---------------------------------------------------------------- Screenshots (seit 0.15.0)

    private void zeigeScreenshots(String instanz) {
        show("screenshots");
        screenshots.zeige(instanz);
    }

    /** Anzeigename einer Instanz (Ordnername unter instances/). */
    private String instanzTitel(String id) {
        for (Pack p : packs) if (p.instance().equals(id)) return p.title();
        for (Modpacks.Modpack m : modpacks) if (m.instance().equals(id)) return m.title();
        if (id.startsWith("vanilla-")) return "Minecraft " + id.substring(8);
        return id;
    }

    // ---------------------------------------------------------------- Welten-Backup (seit 0.15.0)

    private MenuItem backupItem(String instanz, String titel) {
        MenuItem b = menu("Welten sichern", "disk", () -> backupWorlds(instanz, titel));
        b.disableProperty().bind(gameRunning);
        return b;
    }

    private void backupWorlds(String instanz, String titel) {
        if (gameRunning.get()) return;
        Path dir = service.paths().instance(instanz);
        aufgaben.submit("Welten sichern: " + titel, "disk", ui -> {
            Path zip = WeltenBackup.sichern(service.paths(), instanz, dir, ui);
            Platform.runLater(() -> {
                if (zip == null) lastStatus.set(titel + ": noch keine Welten zum Sichern.");
                else lastStatus.set("Backup gespeichert: " + zip.getFileName());
            });
        }, null);
        show("downloads");
    }

    /** Vor Updates sichern (Einstellung, Standard an): leise, ohne eigenen Vorgang. */
    private void autoBackup(String instanz, Progress ui) {
        if ("nein".equals(settings.getProperty("backupVorUpdate"))) return;
        try {
            Path zip = WeltenBackup.sichern(service.paths(), instanz, service.paths().instance(instanz), ui);
            if (zip != null) ui.log("Welten vor dem Update gesichert: " + zip.getFileName());
        } catch (IOException e) {
            ui.log("Backup vor dem Update nicht möglich: " + e.getMessage());
        }
    }

    private ContextMenu modpackMenu(Modpacks.Modpack m) {
        ContextMenu cm = new ContextMenu(menu("Ordner öffnen", "folder", () -> openFolder(service.paths().instance(m.instance()))),
                menu("Screenshots ansehen", "eye", () -> zeigeScreenshots(m.instance())),
                backupItem(m.instance(), m.title()),
                menu("Backups öffnen", "folder", () -> openFolder(WeltenBackup.ordner(service.paths(), m.instance()))));
        String v = modpackUpdates.get(m.slug());
        if (v != null) {
            MenuItem u = menu("Auf " + v + " aktualisieren", "update", () -> updateModpack(m));
            u.disableProperty().bind(locked);
            cm.getItems().add(u);
        }
        MenuItem r = menu("Entfernen ...", "trash", () -> removeModpack(m));
        r.disableProperty().bind(locked);
        cm.getItems().addAll(new SeparatorMenuItem(), r);
        return cm;
    }

    /** Paneel je Blackspire-Paket: Zusatz-Mods (Haekchen), Mod-Updates, Mod-Browser, Mods-Ordner. */
    private VBox packDetails(Pack pack) {
        Set<String> chosen = chosenMods(pack);
        Map<String, CheckBox> boxes = new LinkedHashMap<>();
        FlowPane extras = new FlowPane(18, 10);
        for (Pack.Mod m : pack.choices()) {
            CheckBox cb = new CheckBox(m.name());
            cb.setSelected(chosen.contains(m.id()));
            if (!m.description().isEmpty()) cb.setTooltip(new Tooltip(m.description()));
            boxes.put(m.id(), cb);
            extras.getChildren().add(cb);
        }
        for (Pack.Mod m : pack.choices()) {
            boxes.get(m.id()).selectedProperty().addListener((o, was, now) -> {
                if (now) for (String req : m.requires()) if (boxes.containsKey(req)) boxes.get(req).setSelected(true);
                if (!now) for (Pack.Mod other : pack.choices()) {
                    if (other.requires().contains(m.id())) boxes.get(other.id()).setSelected(false);
                }
                Set<String> sel = new LinkedHashSet<>();
                boxes.forEach((id, b) -> { if (b.isSelected()) sel.add(id); });
                settings.setProperty("mods." + pack.instance(), String.join(",", sel));
                saveSettings();
            });
        }
        Path instanceDir = service.paths().instance(pack.instance());
        Button browse = Ui.button("Mods suchen", "search", "sekundaer");
        browse.setTooltip(new Tooltip("Weitere Forge-Mods von Modrinth zu diesem Paket hinzufügen"));
        browse.setOnAction(e -> openModBrowser(pack, boxes));
        Button modsDir = Ui.button("Mods-Ordner öffnen", "folder", "sekundaer");
        modsDir.setOnAction(e -> openFolder(instanceDir.resolve("mods")));
        long fixed = pack.mods().stream().filter(m -> !m.optional()).count();
        VBox v = Ui.panel(Ui.panelHead("package", pack.title() + " – Mods",
                "Forge " + pack.mcVersion() + " (" + pack.forgeVersion() + ")  ·  eigene Instanz „" + pack.instance() + "“"
                        + (fixed > 0 ? "  ·  " + fixed + " Blackspire-Mods immer dabei" : ""), browse, modsDir));
        if (!boxes.isEmpty()) v.getChildren().addAll(Ui.label("Zusatz-Mods (von Modrinth):", "filter-titel"), extras);
        List<ModBrowser.Entry> up = modUpdates.get(pack.instance());
        if (up != null && !up.isEmpty()) {
            Label hint = Ui.label("Neue Versionen für " + up.size() + (up.size() == 1 ? " Mod" : " Mods") + ": "
                    + up.stream().map(ModBrowser.Entry::title).collect(Collectors.joining(", ")), "update-hinweis");
            hint.setWrapText(true);
            HBox.setHgrow(hint, Priority.ALWAYS);
            Button updateMods = Ui.button("Mods aktualisieren", "update", "primaer");
            updateMods.setAccessibleText("Mods von " + pack.title() + " aktualisieren");
            updateMods.disableProperty().bind(locked);
            updateMods.setOnAction(e -> updatePackMods(pack, up));
            HBox row = new HBox(12, hint, updateMods);
            row.setAlignment(Pos.CENTER_LEFT);
            v.getChildren().add(row);
        }
        return v;
    }

    private void openModBrowser(Pack pack) {
        openModBrowser(pack, null);
    }

    /** Vom Spieler gewaehlte Browser-Mods eines Pakets auf den neuesten Stand bringen (Vorgang in der Warteschlange). */
    private void updatePackMods(Pack pack, List<ModBrowser.Entry> up) {
        Path instanceDir = service.paths().instance(pack.instance());
        aufgaben.submit("Mods von " + pack.title() + " aktualisieren", "package", ui -> {
            List<String> changed = ModBrowser.update(instanceDir, up, pack.mcVersion(), pack, ui);
            ui.log("Aktualisiert: " + (changed.isEmpty() ? "nichts" : String.join(", ", changed)));
        }, () -> checkModUpdatesAsync(pack));
    }

    // =====================================================================================================
    // Updates (seit 0.13.0): Launcher, Modrinth-Modpacks und Zusatz-Mods der Blackspire-Pakete an einer Stelle
    // =====================================================================================================

    private Node updates() {
        Node head = Ui.pageHead("refresh", "Updates", "Launcher, Modpacks und Mods auf dem neuesten Stand halten.");
        Button check = Ui.button("Nach Updates suchen", "refresh", "sekundaer");
        check.setOnAction(e -> { check.setDisable(true); check.setText("Suche ..."); refreshAll(); });
        HBox top = new HBox(head, Ui.spacer(), check);
        top.setAlignment(Pos.CENTER_LEFT);

        VBox list = new VBox(10);
        if (update != null) {
            Button b = Ui.button("Jetzt installieren", "download", "primaer");
            b.disableProperty().bind(locked);
            b.setOnAction(e -> installUpdate());
            list.getChildren().add(updateRow("update", "Blackspire Launcher", "Version " + update.version() + " verfügbar · installiert ist "
                    + SelfUpdate.currentVersion() + ". Der Launcher beendet sich dafür.", "Launcher", b));
        }
        for (Modpacks.Modpack m : modpacks) {
            String v = modpackUpdates.get(m.slug());
            if (v == null) continue;
            Button b = Ui.button("Aktualisieren", "update", "primaer");
            b.disableProperty().bind(locked);
            b.setOnAction(e -> updateModpack(m));
            list.getChildren().add(updateRow("layers", m.title(), "Version " + v + " verfügbar · installiert ist " + m.version()
                    + " (" + m.loaderName() + " " + m.mc() + ")", "Modpack", b));
        }
        for (Pack p : packs) {
            List<ModBrowser.Entry> up = modUpdates.get(p.instance());
            if (up == null || up.isEmpty()) continue;
            Button b = Ui.button("Mods aktualisieren", "update", "primaer");
            b.disableProperty().bind(locked);
            b.setOnAction(e -> updatePackMods(p, up));
            list.getChildren().add(updateRow("package", p.title() + " – Zusatz-Mods", up.size() + (up.size() == 1 ? " Mod hat" : " Mods haben")
                    + " eine neue Version: " + up.stream().map(ModBrowser.Entry::title).collect(Collectors.joining(", ")), "Mods", b));
        }
        if (list.getChildren().isEmpty()) {
            Label ok = Ui.label("Alles ist aktuell.", "ok-text-gross");
            ok.setGraphic(Ui.icon("check", "success", 26));
            list.getChildren().add(ok);
        }
        VBox avail = Ui.panel(Ui.panelHead("download", "Verfügbare Updates (" + updateCount.get() + ")",
                "Updates laufen über die Warteschlange im Downloadcenter."), list);

        // Installierte Staende
        VBox cur = new VBox(0);
        cur.getChildren().add(stateRow("update", "Blackspire Launcher", "v" + LauncherInfo.VERSION, update == null));
        for (Pack p : packs) {
            List<ModBrowser.Entry> up = modUpdates.get(p.instance());
            cur.getChildren().add(stateRow("package", p.title(), p.version().equals("-") ? "Forge " + p.mcVersion() : "Stand " + p.version(),
                    up == null || up.isEmpty()));
        }
        for (Modpacks.Modpack m : modpacks) cur.getChildren().add(stateRow("layers", m.title(), "v" + m.version(), !modpackUpdates.containsKey(m.slug())));
        VBox installed = Ui.panel(Ui.panelHead("library", "Installierte Versionen", "Stand aller Inhalte, die der Launcher verwaltet"), cur);

        CheckBox auto = Ui.toggle("Beim Start nach Launcher-Updates suchen");
        auto.setSelected(!"nein".equals(settings.getProperty("updatePruefung")));
        auto.setOnAction(e -> { settings.setProperty("updatePruefung", auto.isSelected() ? "ja" : "nein"); saveSettings(); });
        VBox opts = Ui.panel(Ui.panelHead("settings", "Einstellungen", null), toggleRow("Beim Start nach Updates suchen", auto),
                Ui.label("Modpacks und Zusatz-Mods prüft der Launcher bei jedem Start und mit F5.", "klein"));
        opts.setMinWidth(340);
        opts.setMaxWidth(380);
        VBox right = new VBox(18, opts);
        HBox body = new HBox(18, new VBox(18, avail, installed) {{ HBox.setHgrow(this, Priority.ALWAYS); }}, right);
        ScrollPane sp = new ScrollPane(body);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("seiten-scroll");
        VBox.setVgrow(sp, Priority.ALWAYS);
        VBox root = new VBox(16, top, sp);
        root.getStyleClass().add("seite");
        return root;
    }

    private Node updateRow(String icon, String title, String text, String tag, Button action) {
        StackPane ic = new StackPane(Ui.icon(icon, "active", 30));
        ic.getStyleClass().add("listen-symbol");
        Label t = Ui.label(title, "zeilen-titel");
        Label x = Ui.label(text, "klein");
        x.setWrapText(true);
        VBox v = new VBox(2, new HBox(10, t, Ui.chip(tag, "chip-tag")) {{ setAlignment(Pos.CENTER_LEFT); }}, x);
        v.setMinWidth(0);
        HBox.setHgrow(v, Priority.ALWAYS);
        HBox h = new HBox(16, ic, v, action);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("listen-zeile");
        return h;
    }

    private Node stateRow(String icon, String title, String version, boolean current) {
        Label t = Ui.label(title, "wert");
        t.setGraphic(Ui.icon(icon, 22));
        t.setGraphicTextGap(14);
        Label v = Ui.chip(version, "chip-version");
        Label s = Ui.label(current ? "Aktuell" : "Update verfügbar", current ? "ok-text" : "warn-text");
        if (current) s.setGraphic(okPunkt());
        s.setMinWidth(Region.USE_PREF_SIZE);
        HBox h = new HBox(14, t, Ui.spacer(), v, s);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("tabelle-zeile");
        return h;
    }

    private void openModBrowser(Pack pack, Map<String, CheckBox> boxes) {
        new ModBrowserFenster(stage, pack, service.paths().instance(pack.instance()), this::logLine, ids -> {
            Set<String> sel = chosenMods(pack);
            for (String id : ids) {
                if (boxes != null && boxes.containsKey(id)) boxes.get(id).setSelected(true);
                else if (pack.choices().stream().anyMatch(m -> m.id().equals(id))) sel.add(id);
            }
            if (boxes == null) { settings.setProperty("mods." + pack.instance(), String.join(",", sel)); saveSettings(); }
            checkModUpdatesAsync(pack);
        }).show();
    }

    // =====================================================================================================
    // Entdecken
    // =====================================================================================================

    private Node entdecken() {
        if (entdecken == null) {
            Supplier<List<String>> mc = () -> versions == null ? null
                    : versions.versions.stream().filter(v -> v.type().equals("release")).map(VersionList.Entry::id).limit(40).toList();
            entdecken = new EntdeckenSeite(new EntdeckenSeite.Aktionen() {
                @Override public EntdeckenSeite.Status status(String art, ModBrowser.Hit h, EntdeckenSeite.Ziel z) {
                    return ModBrowser.MODPACK.equals(art) ? modpackStatus(h.slug()) : inhaltStatus(art, h, z);
                }
                @Override public void install(String art, ModBrowser.Hit h, EntdeckenSeite.Ziel z) {
                    if (ModBrowser.MODPACK.equals(art)) installModpack(h);
                    else installInhalt(art, h, z);
                }
                @Override public List<EntdeckenSeite.Ziel> ziele(String art) { return entdeckenZiele(art); }
                @Override public List<String> mcVersions() { return mc.get(); }
                @Override public void openUrl(String url) { getHostServices().showDocument(url); }
            });
        }
        return entdecken.node();
    }

    /** Instanzen fuer Mods (nur Blackspire-Pakete, Forge) bzw. Ressourcenpakete/Shader (Pakete und Modpacks). */
    private List<EntdeckenSeite.Ziel> entdeckenZiele(String art) {
        List<EntdeckenSeite.Ziel> out = new ArrayList<>();
        for (Pack p : packs) out.add(new EntdeckenSeite.Ziel("pack:" + p.instance(), p.title(), service.paths().instance(p.instance()), p.mcVersion(), p));
        if (!ModBrowser.MOD.equals(art)) {
            for (Modpacks.Modpack m : modpacks) {
                out.add(new EntdeckenSeite.Ziel("modpack:" + m.instance(), m.title(), service.paths().instance(m.instance()), m.mc(), null));
            }
        }
        return out;
    }

    private static String inhaltTag(String art, ModBrowser.Hit h, EntdeckenSeite.Ziel z) {
        return "[" + art + ":" + h.slug() + "@" + z.key() + "]";
    }

    private EntdeckenSeite.Status inhaltStatus(String art, ModBrowser.Hit h, EntdeckenSeite.Ziel z) {
        if (z == null) return EntdeckenSeite.Status.NEU;
        String tag = inhaltTag(art, h, z);
        Aufgaben.Aufgabe cur = aufgaben.current().get();
        if (cur != null && cur.title.endsWith(tag)) return EntdeckenSeite.Status.LAEUFT;
        for (Aufgaben.Aufgabe a : aufgaben.queue()) if (a.title.endsWith(tag)) return EntdeckenSeite.Status.WARTET;
        try {
            boolean has = ModBrowser.MOD.equals(art)
                    ? ModBrowser.installedIds(z.dir()).stream().anyMatch(id -> id.equals(h.slug()) || id.equals(h.id()))
                    : ModBrowser.loadInhalte(z.dir()).containsKey(h.slug());
            return has ? EntdeckenSeite.Status.INSTALLIERT : EntdeckenSeite.Status.NEU;
        } catch (IOException e) {
            return EntdeckenSeite.Status.NEU;
        }
    }

    /** Mod, Ressourcenpaket oder Shader aus "Entdecken" in eine Instanz legen (Vorgang in der Warteschlange). */
    private void installInhalt(String art, ModBrowser.Hit h, EntdeckenSeite.Ziel z) {
        if (z == null) return;
        String tag = inhaltTag(art, h, z);
        if (ModBrowser.MOD.equals(art)) {
            List<String> needed = new ArrayList<>();
            aufgaben.submit(h.title() + " → " + z.title() + " " + tag, "package", ui -> {
                ModBrowser.InstallResult r = ModBrowser.install(z.dir(), h.slug(), z.mc(), z.pack(), ui);
                ui.log("Mod-Browser: " + h.title() + " hinzugefügt" + (r.installed().size() > 1
                        ? " (mit " + (r.installed().size() - 1) + " Abhängigkeiten)" : "") + ". Wirkt beim nächsten Spielstart.");
                synchronized (needed) { needed.addAll(r.packMods()); }
            }, () -> {
                Pack pack = z.pack();
                if (pack != null) {
                    List<String> ids;
                    synchronized (needed) { ids = new ArrayList<>(needed); }
                    if (!ids.isEmpty()) {
                        Set<String> sel = chosenMods(pack);
                        sel.addAll(ids);
                        settings.setProperty("mods." + pack.instance(), String.join(",", sel));
                        saveSettings();
                        logLine("Mod-Browser: " + h.title() + " braucht " + String.join(", ", ids) + " – beim Paket angehakt.");
                    }
                    checkModUpdatesAsync(pack);
                }
                if (entdecken != null) entdecken.refresh();
            });
        } else {
            aufgaben.submit(h.title() + " → " + z.title() + " " + tag, ModBrowser.SHADER.equals(art) ? "eye" : "grid",
                    ui -> ModBrowser.installInhalt(z.dir(), art, h.slug(), h.title(), z.mc(), ui),
                    () -> { if (entdecken != null) entdecken.refresh(); });
        }
        if (entdecken != null) entdecken.refresh();
    }

    private EntdeckenSeite.Status modpackStatus(String slug) {
        Aufgaben.Aufgabe cur = aufgaben.current().get();
        if (cur != null && cur.title.endsWith("[" + slug + "]")) return EntdeckenSeite.Status.LAEUFT;
        for (Aufgaben.Aufgabe a : aufgaben.queue()) if (a.title.endsWith("[" + slug + "]")) return EntdeckenSeite.Status.WARTET;
        for (Modpacks.Modpack m : modpacks) if (m.slug().equals(slug)) return EntdeckenSeite.Status.INSTALLIERT;
        return EntdeckenSeite.Status.NEU;
    }

    private void installModpack(ModBrowser.Hit h) {
        aufgaben.submit(h.title() + " installieren [" + h.slug() + "]", "layers", ui -> {
            Modpacks.Modpack m = Modpacks.install(service.paths(), h.slug(), ui);
            ui.log("Modpack " + m.title() + " " + m.version() + " installiert (" + m.loaderName() + " " + m.mc() + ").");
        }, this::refreshModpacks);
        if (entdecken != null) entdecken.refresh();
    }

    private void updateModpack(Modpacks.Modpack m) {
        aufgaben.submit(m.title() + " aktualisieren [" + m.slug() + "]", "update",
                ui -> { autoBackup(m.instance(), ui); Modpacks.install(service.paths(), m.slug(), ui); }, this::refreshModpacks);
    }

    // =====================================================================================================
    // Downloads (Downloadcenter)
    // =====================================================================================================

    private Node downloads() {
        if (downloadsPage != null) return downloadsPage;
        Node head = pageWithBanner(Ui.pageHead("download", "Downloadcenter",
                "Verwalte alle aktiven Downloads, Installationen und Warteschlangen."), "assets/v3/abgeleitet/banner-gebirge.png");

        Label sActive = Ui.label("0", "kachel-zahl"), sQueue = Ui.label("0", "kachel-zahl"), sRate = Ui.label("–", "kachel-zahl"),
                sDone = Ui.label("–", "kachel-zahl"), sEta = Ui.label("–", "kachel-zahl");
        HBox stats = new HBox(14, stat("download", "Aktiver Vorgang", sActive), stat("list", "In Warteschlange", sQueue),
                stat("sort", "Download-Rate", sRate), stat("disk", "Dateien", sDone), stat("clock", "Verbleibende Zeit", sEta));
        for (Node n : stats.getChildren()) HBox.setHgrow(n, Priority.ALWAYS);

        // Aktiver Vorgang
        VBox activeBox = new VBox(10);
        VBox activePanel = Ui.panel(Ui.panelHead("download", "Aktiver Vorgang", null), activeBox);

        // Warteschlange
        VBox queueBox = new VBox(6);
        Button clear = Ui.button("Liste leeren", "trash", "sekundaer");
        clear.setOnAction(e -> aufgaben.clearQueue());
        Label qTitle = Ui.label("Warteschlange", "panel-titel");
        HBox qHead = new HBox(12, Ui.icon("list", 26), qTitle, Ui.spacer(), clear);
        qHead.setAlignment(Pos.CENTER_LEFT);
        qHead.getStyleClass().add("panel-kopf");
        VBox queuePanel = Ui.panel(qHead, queueBox);

        // Verlauf (abgeschlossen und Fehler)
        VBox historyBox = new VBox(6);
        VBox historyPanel = Ui.panel(Ui.panelHead("clock", "Abgeschlossen & Fehler", "Vorgänge seit dem Start des Launchers"), historyBox);

        VBox left = new VBox(16, activePanel, queuePanel, historyPanel);
        HBox.setHgrow(left, Priority.ALWAYS);

        // Rechts: Statistik mit Verlauf der Rate, Einstellungen
        Polyline spark = new Polyline();
        spark.getStyleClass().add("sparkline");
        Pane sparkPane = new Pane(spark);
        sparkPane.setPrefSize(300, 90);
        sparkPane.setMinHeight(90);
        sparkPane.getStyleClass().add("sparkline-flaeche");
        List<Double> samples = new ArrayList<>();
        Label rateBig = Ui.label("–", "statistik-zahl");
        Label okCount = Ui.label("0", "zeilen-titel"), failCount = Ui.label("0", "zeilen-titel"), filesCount = Ui.label("0", "zeilen-titel");
        VBox statPanel = Ui.panel(Ui.panelHead("sort", "Download-Statistik", null), sparkPane,
                statLine("download", rateBig, "Aktuelle Geschwindigkeit (Dateien pro Sekunde)"),
                statLine("check", okCount, "Abgeschlossen"), statLine("error", failCount, "Fehlgeschlagen"),
                statLine("disk", filesCount, "Dateien im aktuellen Abschnitt"));
        CheckBox upd = Ui.toggle("Beim Start nach Launcher-Updates suchen");
        upd.setSelected(!"nein".equals(settings.getProperty("updatePruefung")));
        upd.setOnAction(e -> { settings.setProperty("updatePruefung", upd.isSelected() ? "ja" : "nein"); saveSettings(); });
        CheckBox min = Ui.toggle("Launcher nach dem Spielstart minimieren");
        min.setSelected("minimieren".equals(settings.getProperty("nachStart")));
        min.setOnAction(e -> { settings.setProperty("nachStart", min.isSelected() ? "minimieren" : "offen"); saveSettings(); });
        VBox setPanel = Ui.panel(Ui.panelHead("settings", "Einstellungen", null),
                toggleRow("Nach Updates suchen", upd), toggleRow("Nach Spielstart minimieren", min),
                wrapped("Es läuft immer ein Vorgang, weitere warten. Ein laufender Vorgang lässt sich abbrechen, aber nicht pausieren."));
        VBox right = new VBox(16, statPanel, setPanel);
        right.setMinWidth(320);
        right.setPrefWidth(340);
        right.setMaxWidth(340);

        HBox body = new HBox(18, left, right);
        VBox inner = new VBox(16, stats, body);
        ScrollPane scroll = new ScrollPane(inner);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("seiten-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        downloadsPage = new VBox(16, head, scroll);
        downloadsPage.getStyleClass().add("seite");

        // Live-Werte
        Runnable live = () -> {
            Aufgaben.Aufgabe a = aufgaben.current().get();
            sActive.setText(a == null ? "0" : "1");
            sQueue.setText(String.valueOf(aufgaben.queue().size()));
            double r = a == null ? 0 : a.rate.get();
            sRate.setText(a == null || r <= 0 ? "–" : String.format(Locale.GERMANY, "%.1f/s", r));
            rateBig.setText(a == null || r <= 0 ? "–" : String.format(Locale.GERMANY, "%.1f Dateien/s", r));
            sDone.setText(a == null || a.total.get() <= 0 ? "–" : a.done.get() + " / " + a.total.get());
            filesCount.setText(a == null || a.total.get() <= 0 ? "–" : a.done.get() + " / " + a.total.get());
            long rem = a == null ? -1 : a.remaining();
            sEta.setText(rem < 0 ? "–" : "≈ " + dauer(rem));
            okCount.setText(String.valueOf(aufgaben.history().stream().filter(x -> x.zustand.get() == Aufgaben.Zustand.FERTIG).count()));
            failCount.setText(String.valueOf(aufgaben.failed().get()));
            if (a != null) {
                samples.add(r);
                if (samples.size() > 60) samples.remove(0);
            }
            double max = Math.max(1, samples.stream().mapToDouble(Double::doubleValue).max().orElse(1));
            double w = Math.max(10, sparkPane.getWidth()), h = sparkPane.getHeight() - 6;
            spark.getPoints().clear();
            for (int i = 0; i < samples.size(); i++) {
                spark.getPoints().addAll(i * w / 59.0, 3 + h - samples.get(i) / max * h);
            }
        };
        Runnable rebuild = () -> {
            Aufgaben.Aufgabe a = aufgaben.current().get();
            activeBox.getChildren().setAll(a == null ? List.of(empty("Gerade läuft kein Vorgang. Installationen aus „Entdecken“ und "
                    + "Spielstarts erscheinen hier.")) : List.of(taskCard(a)));
            queueBox.getChildren().clear();
            qTitle.setText("Warteschlange (" + aufgaben.queue().size() + ")");
            clear.setDisable(aufgaben.queue().isEmpty());
            for (Aufgaben.Aufgabe q : aufgaben.queue()) queueBox.getChildren().add(queueRow(q));
            if (aufgaben.queue().isEmpty()) queueBox.getChildren().add(empty("Keine wartenden Vorgänge."));
            historyBox.getChildren().clear();
            for (Aufgaben.Aufgabe h : aufgaben.history()) historyBox.getChildren().add(historyRow(h));
            if (aufgaben.history().isEmpty()) historyBox.getChildren().add(empty("Noch nichts abgeschlossen."));
            live.run();
        };
        downloadsRefresh = rebuild;
        aufgaben.current().addListener((o, a, b) -> rebuild.run());
        aufgaben.queue().addListener((ListChangeListener<Aufgaben.Aufgabe>) c -> rebuild.run());
        aufgaben.history().addListener((ListChangeListener<Aufgaben.Aufgabe>) c -> rebuild.run());
        Timeline t = new Timeline(new KeyFrame(Duration.millis(700), e -> live.run()));
        t.setCycleCount(Timeline.INDEFINITE);
        t.play();
        rebuild.run();
        return downloadsPage;
    }

    private Node stat(String icon, String title, Label value) {
        ImageView si = Ui.icon(icon, "active", 46);
        si.fitWidthProperty().bind(Bindings.when(sidebarWidth.greaterThan(250)).then(46.0).otherwise(30.0));
        si.fitHeightProperty().bind(si.fitWidthProperty());
        HBox h = new HBox(18, si, new VBox(0, Ui.label(title, "kachel-label"), value));
        h.spacingProperty().bind(Bindings.when(sidebarWidth.greaterThan(250)).then(18.0).otherwise(8.0));
        h.setAlignment(Pos.CENTER_LEFT);
        h.setMinHeight(84);
        HBox.setMargin(h.getChildren().get(0), new Insets(0, 0, 0, 12));
        h.getStyleClass().add("kachel");
        h.setPrefWidth(220);
        return h;
    }

    private HBox statLine(String icon, Label value, String text) {
        HBox h = new HBox(12, Ui.icon(icon, 22), new VBox(0, value, Ui.label(text, "klein")));
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("statistik-zeile");
        return h;
    }

    private HBox toggleRow(String text, CheckBox t) {
        HBox h = new HBox(10, Ui.label(text, "wert"), Ui.spacer(), t);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("schalter-zeile");
        return h;
    }

    private static Label wrapped(String text) {
        Label l = Ui.label(text, "klein");
        l.setWrapText(true);
        return l;
    }

    private Label empty(String text) {
        Label l = Ui.label(text, "leer-hinweis");
        l.setWrapText(true);
        return l;
    }

    private Node taskCard(Aufgaben.Aufgabe a) {
        StackPane ic = new StackPane(Ui.icon(a.icon, "active", 40));
        ic.getStyleClass().add("kachel-symbol");
        Label t = Ui.label(a.title.replaceAll(" \\[[^]]*]$", ""), "zeilen-titel-gross");
        Label s = Ui.label("", "klein");
        s.textProperty().bind(a.step);
        Label n = Ui.label("", "wert");
        n.textProperty().bind(Bindings.createStringBinding(() -> a.total.get() <= 0 ? ""
                : a.done.get() + " / " + a.total.get() + " Dateien (" + Math.round(a.progress.get() * 100) + " %)", a.done, a.total, a.progress));
        ProgressBar b = new ProgressBar();
        b.progressProperty().bind(a.progress);
        b.setMaxWidth(Double.MAX_VALUE);
        b.getStyleClass().add("gross-balken");
        Label time = Ui.label("", "klein");
        time.setGraphic(Ui.icon("clock", 14));
        Timeline tl = new Timeline(new KeyFrame(Duration.seconds(1), e -> time.setText("Läuft seit " + dauer(a.elapsed()))));
        tl.setCycleCount(Timeline.INDEFINITE);
        tl.play();
        time.setText("Läuft seit " + dauer(a.elapsed()));
        a.zustand.addListener((o, x, y) -> tl.stop());
        HBox top = new HBox(12, new VBox(2, t, s), Ui.spacer(), n);
        top.setAlignment(Pos.CENTER_LEFT);
        HBox bottom = new HBox(time);
        bottom.setAlignment(Pos.CENTER_RIGHT);
        VBox v = new VBox(8, top, b, bottom);
        HBox.setHgrow(v, Priority.ALWAYS);
        Button cancel = Ui.button("Abbrechen", "close", "gefahr", "klein-knopf");
        ((ImageView) cancel.getGraphic()).setImage(Ui.iconImage("close", "danger"));
        cancel.setAccessibleText("Vorgang abbrechen: " + a.title);
        cancel.setTooltip(new Tooltip("Bricht den Vorgang ab. Bereits geladene Dateien bleiben und werden beim nächsten Mal weiterverwendet."));
        cancel.setOnAction(e -> { cancel.setDisable(true); aufgaben.cancel(a); });
        HBox h = new HBox(18, ic, v, cancel);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("vorgang-karte");
        return h;
    }

    private Node queueRow(Aufgaben.Aufgabe a) {
        Label t = Ui.label(a.title.replaceAll(" \\[[^]]*]$", ""), "zeilen-titel");
        t.setGraphic(Ui.icon(a.icon, 20));
        t.setGraphicTextGap(12);
        Label w = Ui.label("Wartet ...", "klein");
        w.setGraphic(Ui.icon("clock", 14));
        Button up = Ui.iconButton("upload", "Nach oben");
        up.setOnAction(e -> aufgaben.move(a, -1));
        Button down = Ui.iconButton("download", "Nach unten");
        down.setOnAction(e -> aufgaben.move(a, 1));
        Button rm = Ui.iconButton("close", "Aus der Warteschlange entfernen");
        ((ImageView) rm.getGraphic()).setImage(Ui.iconImage("close", "danger"));
        rm.setOnAction(e -> { aufgaben.remove(a); if (entdecken != null) entdecken.refresh(); });
        int i = aufgaben.queue().indexOf(a);
        up.setDisable(i <= 0);
        down.setDisable(i >= aufgaben.queue().size() - 1);
        HBox h = new HBox(12, t, Ui.spacer(), w, up, down, rm);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("listen-zeile");
        return h;
    }

    private Node historyRow(Aufgaben.Aufgabe a) {
        boolean ok = a.zustand.get() == Aufgaben.Zustand.FERTIG;
        boolean stop = a.zustand.get() == Aufgaben.Zustand.ABGEBROCHEN;
        Label t = Ui.label(a.title.replaceAll(" \\[[^]]*]$", ""), "zeilen-titel");
        t.setGraphic(Ui.icon(ok ? "check" : stop ? "close" : "error", ok ? "success" : stop ? "normal" : "danger", 20));
        t.setGraphicTextGap(12);
        Label m = Ui.label(ok ? "Fertig nach " + dauer(a.elapsed()) : stop ? "Abgebrochen nach " + dauer(a.elapsed()) : a.message.get(),
                ok || stop ? "klein" : "fehler-text");
        m.setWrapText(true);
        m.setMaxWidth(520);
        HBox h = new HBox(12, t, Ui.spacer(), m);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("listen-zeile");
        return h;
    }

    private static String dauer(long ms) {
        long s = ms / 1000;
        if (s < 60) return s + " s";
        return (s / 60) + " min " + (s % 60) + " s";
    }

    // =====================================================================================================
    // Account: ausschliesslich Microsoft-Anmeldung mit Besitzpruefung (Mojang-Vorgaben, siehe docs/LAUNCHER.md)
    // =====================================================================================================

    /** Laufende Anmeldung (Geraetecode) – Abbrechen setzt das Flag. */
    private java.util.concurrent.atomic.AtomicBoolean loginCancel;
    private MicrosoftAuth.DeviceCode loginCode;
    private String loginStep = "";
    private String loginError = "";
    private boolean loginBusy;

    /** Beim Start: gespeicherte Anmeldung still erneuern (Besitz wird dabei online neu geprueft). */
    private void restoreLoginAsync() {
        if (!konto.gespeichert() || !MicrosoftAuth.configured()) return;
        loginBusy = true;
        loginStep = "Gespeicherte Anmeldung wird erneuert ...";
        Thread t = new Thread(() -> {
            try {
                Account a = konto.wiederherstellen(s -> Platform.runLater(() -> { loginStep = s; refreshLogin(); }));
                Platform.runLater(() -> loginDone(a));
            } catch (Exception ex) {
                Platform.runLater(() -> loginFailed(ex));
            }
        }, "anmeldung-erneuern");
        t.setDaemon(true);
        t.start();
    }

    private void startLogin(boolean merken) {
        if (loginBusy) return;
        loginBusy = true;
        loginError = "";
        loginCode = null;
        loginStep = "Anmeldecode wird bei Microsoft angefordert ...";
        java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean();
        loginCancel = cancel;
        refreshLogin();
        Thread t = new Thread(() -> {
            try {
                MicrosoftAuth.DeviceCode code = konto.anmeldungStarten();
                Platform.runLater(() -> { loginCode = code; refreshLogin(); });
                Account a = konto.anmeldungAbschliessen(code, merken, cancel::get,
                        s -> Platform.runLater(() -> { loginStep = s; refreshLogin(); }));
                Platform.runLater(() -> loginDone(a));
            } catch (InterruptedException ex) {
                Platform.runLater(() -> { loginBusy = false; loginCode = null; loginStep = ""; refreshLogin(); });
            } catch (Exception ex) {
                Platform.runLater(() -> loginFailed(ex));
            }
        }, "anmeldung");
        t.setDaemon(true);
        t.start();
    }

    private void loginDone(Account a) {
        loginBusy = false;
        loginCode = null;
        loginStep = "";
        loginError = "";
        if (a == null) { refreshLogin(); return; }
        playerName.set(a.name());
        loggedIn.set(true);
        logLine("Angemeldet als " + a.name() + " (Microsoft-Konto, Besitz von Minecraft: Java Edition bestätigt)");
        if (loginOverlay != null) {
            ((StackPane) loginOverlay.getParent()).getChildren().remove(loginOverlay);
            loginOverlay = null;
            show("dashboard");
        } else refreshLogin();
    }

    private void loginFailed(Exception ex) {
        loginBusy = false;
        loginCode = null;
        loginStep = "";
        loginError = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        logLine("Anmeldung fehlgeschlagen: " + loginError);
        refreshLogin();
    }

    private void logout() {
        konto.abmelden();
        playerName.set("");
        loggedIn.set(false);
        logLine("Abgemeldet. Gespeicherte Anmeldung gelöscht.");
        show("account");
    }

    /** Login-Karte neu aufbauen (Overlay oder Account-Seite). */
    private void refreshLogin() {
        if (loginOverlay != null) {
            StackPane parent = (StackPane) loginOverlay.getParent();
            int i = parent.getChildren().indexOf(loginOverlay);
            loginOverlay = loginScreen(true);
            parent.getChildren().set(i, loginOverlay);
        } else if ("account".equals(page)) {
            show("account");
        }
    }

    private StackPane loginScreen(boolean overlay) {
        StackPane root = new StackPane();
        root.getStyleClass().add(overlay ? "login-vollbild" : "login-seite");
        // Hintergrund aus den gelieferten Ausschnitten (keine Komplett-Screenshots)
        ImageView castle = new ImageView(Ui.image("assets/v3/abgeleitet/banner-burg.png"));
        castle.setPreserveRatio(true);
        castle.fitWidthProperty().bind(root.widthProperty().multiply(0.62));
        castle.setOpacity(0.85);
        castle.setMouseTransparent(true);
        StackPane.setAlignment(castle, Pos.TOP_RIGHT);
        // links das Bannermotiv der Login-Vorlage (Fahne mit Emblem, Kristalle), volle Hoehe
        ImageView left = new ImageView(Ui.image("assets/v3/abgeleitet/login-links.png"));
        left.setPreserveRatio(true);
        left.fitHeightProperty().bind(root.heightProperty());
        left.setMouseTransparent(true);
        StackPane.setAlignment(left, Pos.CENTER_LEFT);
        root.getChildren().addAll(castle, left);
        root.setMinSize(0, 0);
        javafx.scene.shape.Rectangle clipR = new javafx.scene.shape.Rectangle();
        clipR.widthProperty().bind(root.widthProperty());
        clipR.heightProperty().bind(root.heightProperty());
        root.setClip(clipR);

        // Marke
        ImageView emblem = new ImageView(Ui.image("assets/emblem.png"));
        emblem.setFitHeight(overlay ? 130 : 96);
        emblem.setPreserveRatio(true);
        ImageView word = new ImageView(Ui.image("assets/wordmark.png"));
        word.setFitHeight(overlay ? 120 : 88);
        word.setPreserveRatio(true);
        emblem.setEffect(new javafx.scene.effect.DropShadow(28, Color.rgb(150, 80, 255, 0.45)));
        VBox brand = new VBox(overlay ? -40 : -28, emblem, word);
        brand.setAlignment(Pos.CENTER);

        // Karte
        Label title = Ui.label(loggedIn.get() ? "Angemeldet" : "Mit Microsoft anmelden", "login-titel");
        title.setGraphic(Ui.icon(loggedIn.get() ? "check" : "lock", loggedIn.get() ? "success" : "active", 22));
        Label err = Ui.label(loginError, "fehler-text");
        err.setWrapText(true);
        Ui.setShown(err, !loginError.isEmpty());
        VBox card = new VBox(14, title, err);

        Account a = konto.aktuell();
        Node primaryFocus = null;
        if (a != null) {
            // --- angemeldet
            Label who = Ui.label(a.name(), "zeilen-titel-gross");
            Label owned = PremiumUI.status("Minecraft: Java Edition – Besitz bestätigt", "ok");
            Label how = Ui.label("Microsoft-Konto · " + (konto.gespeichert() ? "angemeldet bleiben (verschlüsselt auf diesem PC)"
                    : "nur bis zum Schließen des Launchers"), "klein");
            how.setWrapText(true);
            Button out = Ui.button("Abmelden", "logout", "sekundaer");
            out.setOnAction(e -> logout());
            Button manage = Ui.button("Zugriff bei Microsoft verwalten", "external", "sekundaer");
            manage.setOnAction(e -> getHostServices().showDocument("https://account.live.com/consent/Manage"));
            HBox btns = new HBox(10, out, manage);
            card.getChildren().addAll(new VBox(4, who, owned), how, btns);
            if (overlay) {
                Button go = Ui.button("Weiter zum Launcher", "check", "primaer", "login-knopf");
                go.setMaxWidth(Double.MAX_VALUE);
                go.setOnAction(e -> loginDone(a));
                card.getChildren().add(go);
                primaryFocus = go;
            }
        } else if (loginCode != null) {
            // --- Geraetecode anzeigen: Anmeldung passiert auf der Microsoft-Seite, nicht im Launcher
            Label s1 = Ui.label("1.  Öffne die Anmeldeseite von Microsoft:", "zeilen-titel");
            Hyperlink uri = new Hyperlink(loginCode.verificationUri());
            uri.setOnAction(e -> getHostServices().showDocument(loginCode.verificationUri()));
            Button open = Ui.button("Anmeldeseite öffnen", "external", "primaer");
            open.setOnAction(e -> getHostServices().showDocument(loginCode.verificationUri()));
            Label s2 = Ui.label("2.  Gib dort diesen Code ein und melde dich mit deinem Microsoft-Konto an:", "zeilen-titel");
            s2.setWrapText(true);
            Label code = Ui.label(loginCode.userCode(), "login-code");
            code.setAccessibleText("Anmeldecode " + loginCode.userCode());
            Button copy = Ui.button("Code kopieren", "copy", "sekundaer");
            copy.setOnAction(e -> {
                ClipboardContent c = new ClipboardContent();
                c.putString(loginCode.userCode());
                Clipboard.getSystemClipboard().setContent(c);
                copy.setText("Kopiert");
            });
            HBox codeRow = new HBox(14, code, copy);
            codeRow.setAlignment(Pos.CENTER_LEFT);
            ProgressBar wait = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
            wait.getStyleClass().add("bs-progress");
            wait.setMaxWidth(Double.MAX_VALUE);
            Label step = PremiumUI.status(loginStep, "neutral");
            Button cancel = Ui.button("Abbrechen", "close", "sekundaer");
            cancel.setOnAction(e -> { if (loginCancel != null) loginCancel.set(true); });
            card.getChildren().addAll(s1, new HBox(12, open, uri) {{ setAlignment(Pos.CENTER_LEFT); }}, s2, codeRow, wait, step, cancel);
            primaryFocus = open;
        } else {
            // --- nicht angemeldet
            Label why = Ui.label("Zum Spielen brauchst du ein Microsoft-Konto, das Minecraft: Java Edition besitzt. "
                    + "Der Besitz wird bei jeder Anmeldung über die offiziellen Minecraft-Dienste geprüft.", "klein");
            why.setWrapText(true);
            CheckBox remember = new CheckBox("Angemeldet bleiben");
            remember.setSelected(KontoSpeicher.verfuegbar() && !"nein".equals(settings.getProperty("profilMerken")));
            remember.setDisable(!KontoSpeicher.verfuegbar());
            Tooltip.install(remember, new Tooltip("Speichert nur ein Microsoft-Anmeldetoken, verschlüsselt mit Windows (DPAPI) "
                    + "für dein Windows-Benutzerkonto. Kein Passwort."));
            Button go = new Button();
            go.setGraphic(new HBox(12, Ui.icon("user", 22), new Label(loginBusy ? "Bitte warten ..." : "Mit Microsoft anmelden")) {{ setAlignment(Pos.CENTER); }});
            go.setAccessibleText("Mit Microsoft anmelden");
            go.getStyleClass().addAll("primaer", "login-knopf");
            go.setMaxWidth(Double.MAX_VALUE);
            go.setDefaultButton(true);
            go.setDisable(loginBusy || !MicrosoftAuth.configured());
            go.setOnAction(e -> {
                settings.setProperty("profilMerken", remember.isSelected() ? "ja" : "nein");
                saveSettings();
                startLogin(remember.isSelected());
            });
            card.getChildren().addAll(why, remember, go);
            if (loginBusy && !loginStep.isEmpty()) card.getChildren().add(PremiumUI.status(loginStep, "neutral"));
            if (!MicrosoftAuth.configured()) {
                Label missing = Ui.label("In dieser Launcher-Version ist keine Microsoft-App-ID eingetragen – "
                        + "Anmeldung und Spielstart sind darum nicht möglich.", "fehler-text");
                missing.setWrapText(true);
                card.getChildren().add(missing);
            }
            if (overlay) {
                Button browse = Ui.button("Erst umsehen (ohne Spielen)", "eye", "sekundaer");
                browse.setMaxWidth(Double.MAX_VALUE);
                browse.setOnAction(e -> {
                    if (loginOverlay != null) {
                        ((StackPane) loginOverlay.getParent()).getChildren().remove(loginOverlay);
                        loginOverlay = null;
                        show("dashboard");
                    }
                });
                card.getChildren().add(browse);
            }
            primaryFocus = go;
        }

        Label safe = Ui.label("Die Anmeldung läuft ausschließlich auf der offiziellen Microsoft-Seite. Der Blackspire Launcher "
                + "sieht und speichert dein Passwort nie.", "klein");
        safe.setGraphic(Ui.icon("shield", "active", 16));
        safe.setWrapText(true);
        Label legal = Ui.label(LauncherInfo.DISCLAIMER, "login-fuss");
        legal.setWrapText(true);
        card.getChildren().addAll(safe, legal);
        card.setAlignment(Pos.TOP_LEFT);
        card.getStyleClass().add("login-karte");
        card.setMaxWidth(630);
        card.setPrefWidth(630);
        card.setMaxHeight(Region.USE_PREF_SIZE);

        VBox center = new VBox(overlay ? 10 : 8, brand, ornamentFrame(card));
        center.setAlignment(Pos.CENTER);
        center.setMaxWidth(Region.USE_PREF_SIZE);
        center.setMaxHeight(Region.USE_PREF_SIZE);

        // Rechts: was der Launcher bietet (nur Vorhandenes)
        VBox infos = new VBox(0,
                infoRow("gamepad", "Deine Spiele", "Blackspire-Pakete, Modpacks und Vanilla"),
                infoRow("layers", "Modding", "Mods und Modpacks von Modrinth installieren"),
                infoRow("download", "Downloadcenter", "Installationen mit Warteschlange und Fortschritt"),
                infoRow("shield", "Dein Konto", "Microsoft-Anmeldung mit Besitzprüfung"));
        infos.getStyleClass().add("login-infos");
        infos.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        StackPane.setAlignment(infos, Pos.CENTER_RIGHT);
        StackPane.setMargin(infos, new Insets(0, 30, 0, 0));
        ScrollPane centerScroll = new ScrollPane(new StackPane(center) {{ setPadding(new Insets(overlay ? 70 : 10, 0, 10, 0)); }});
        centerScroll.setFitToWidth(true);
        centerScroll.setFitToHeight(true);
        centerScroll.getStyleClass().add("bs-scroll");
        root.getChildren().addAll(centerScroll, infos);
        // schmale Fenster: Infokasten ausblenden, damit er die Karte nicht verdeckt
        Runnable fitInfos = () -> Ui.setShown(infos,
                (root.getWidth() - center.getWidth()) / 2 >= infos.prefWidth(-1) + 50);
        root.widthProperty().addListener((o, x, y) -> fitInfos.run());
        center.widthProperty().addListener((o, x, y) -> fitInfos.run());

        if (overlay) {
            HBox bar = new HBox(10);
            ImageView e = new ImageView(Ui.image("assets/emblem.png"));
            e.setFitHeight(30);
            e.setPreserveRatio(true);
            bar.getChildren().addAll(e, Ui.label("BLACKSPIRE STUDIOS", "login-kopf-titel"), Ui.label("Launcher", "klein"), Ui.spacer(), rahmen.buttons());
            bar.setAlignment(Pos.CENTER_LEFT);
            bar.getStyleClass().add("login-kopf");
            bar.setMaxHeight(Region.USE_PREF_SIZE);
            StackPane.setAlignment(bar, Pos.TOP_CENTER);
            rahmen.dragArea(bar);
            root.getChildren().add(bar);
        }
        if (primaryFocus != null) { Node f = primaryFocus; Platform.runLater(f::requestFocus); }
        return root;
    }

    /**
     * Silberne Eckverzierungen wie auf der Login-Vorlage: vier Winkel mit Spitze, als Vektor gezeichnet
     * (kein Bild), liegen ueber dem Kartenrand und lassen Klicks durch.
     */
    private static StackPane ornamentFrame(Region card) {
        StackPane p = new StackPane(card);
        p.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        javafx.scene.paint.LinearGradient silver = new javafx.scene.paint.LinearGradient(0, 0, 1, 1, true,
                javafx.scene.paint.CycleMethod.NO_CYCLE, new javafx.scene.paint.Stop(0, Color.web("#f4f1ff")),
                new javafx.scene.paint.Stop(0.5, Color.web("#a9a3bd")), new javafx.scene.paint.Stop(1, Color.web("#6c6680")));
        Pos[] corners = {Pos.TOP_LEFT, Pos.TOP_RIGHT, Pos.BOTTOM_LEFT, Pos.BOTTOM_RIGHT};
        for (Pos c : corners) {
            javafx.scene.shape.SVGPath o = new javafx.scene.shape.SVGPath();
            // Winkel aus zwei Schenkeln (je 46 px) mit Diagonal-Fase und kleiner Spitze an der Ecke
            o.setContent("M0 46 L0 14 L14 0 L46 0 L46 3 L15.5 3 L3 15.5 L3 46 Z M6 18 L18 6 L24 6 L6 24 Z M-4 -4 L6 2 L2 6 Z");
            o.setFill(silver);
            o.setEffect(new javafx.scene.effect.DropShadow(8, Color.rgb(190, 150, 255, 0.55)));
            o.setMouseTransparent(true);
            boolean right = c.getHpos() == javafx.geometry.HPos.RIGHT, bottom = c.getVpos() == javafx.geometry.VPos.BOTTOM;
            o.setScaleX(right ? -1 : 1);
            o.setScaleY(bottom ? -1 : 1);
            StackPane.setAlignment(o, c);
            StackPane.setMargin(o, new Insets(-3));
            p.getChildren().add(o);
        }
        return p;
    }

    private Region line() {
        Region r = new Region();
        r.getStyleClass().add("trennlinie");
        r.setPrefWidth(60);
        r.setMinWidth(30);
        return r;
    }

    private HBox infoRow(String icon, String title, String sub) {
        HBox h = new HBox(16, Ui.icon(icon, "active", 34), new VBox(2, Ui.label(title, "zeilen-titel-gross"), Ui.label(sub, "klein")));
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("login-info");
        return h;
    }

    private static boolean validName(String n) {
        return n != null && n.matches("[A-Za-z0-9_]{3,16}");
    }

    // =====================================================================================================
    // Protokoll & Support
    // =====================================================================================================

    private Node protokoll() {
        if (protokollPage != null) return protokollPage;
        ComboBox<String> level = new ComboBox<>(FXCollections.observableArrayList("Alle Stufen", "Nur Warnungen und Fehler", "Nur Fehler", "Nur Launcher"));
        level.getSelectionModel().select(0);
        level.setAccessibleText("Log-Stufe");
        TextField search = new TextField();
        search.setPromptText("Protokoll durchsuchen ...");
        search.setAccessibleText("Protokoll durchsuchen");
        search.getStyleClass().add("suchfeld-schlicht");
        HBox.setHgrow(search, Priority.ALWAYS);
        Runnable apply = () -> {
            String q = search.getText().toLowerCase(Locale.ROOT);
            int l = level.getSelectionModel().getSelectedIndex();
            logFiltered.setPredicate(e -> {
                boolean lv = switch (l) {
                    case 1 -> e.level() == LogParser.Level.WARN || e.level() == LogParser.Level.ERROR;
                    case 2 -> e.level() == LogParser.Level.ERROR;
                    case 3 -> e.level() == LogParser.Level.LAUNCHER;
                    default -> true;
                };
                return lv && (q.isEmpty() || e.toString().toLowerCase(Locale.ROOT).contains(q));
            });
        };
        level.setOnAction(e -> apply.run());
        search.textProperty().addListener((o, a, b) -> apply.run());
        Button copy = Ui.button("Kopieren", "copy", "sekundaer");
        copy.setOnAction(e -> {
            ClipboardContent c = new ClipboardContent();
            c.putString(log.getItems().stream().map(LogParser.Entry::toString).collect(Collectors.joining("\n")));
            Clipboard.getSystemClipboard().setContent(c);
            lastStatus.set("Protokoll in die Zwischenablage kopiert (" + log.getItems().size() + " Zeilen).");
        });
        Button export = Ui.button("Exportieren", "upload", "sekundaer");
        export.setOnAction(e -> exportLog());
        Button clear = Ui.button("Leeren", "trash", "sekundaer");
        clear.setOnAction(e -> rawLog().clear());
        HBox tools = new HBox(10, level, search, copy, export, clear);
        tools.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(log, Priority.ALWAYS);
        VBox logPanel = Ui.panel(Ui.panelHead("log", "Protokoll", "Ausgabe von Launcher und Spiel – Fehler rot, Warnungen gelb"), tools, log);
        VBox.setVgrow(logPanel, Priority.ALWAYS);
        HBox.setHgrow(logPanel, Priority.ALWAYS);

        Button dir = Ui.button("Launcher-Ordner öffnen", "folder", "sekundaer");
        dir.setOnAction(e -> openFolder(service.paths().root));
        Button site = Ui.button("Download-Seite öffnen", "external", "sekundaer");
        site.setOnAction(e -> getHostServices().showDocument("https://github.com/" + LauncherInfo.DOWNLOAD_REPO));
        Button settingsB = Ui.button("Einstellungen", "settings", "sekundaer");
        settingsB.setOnAction(e -> show("einstellungen"));
        for (Button b : List.of(dir, site, settingsB)) b.setMaxWidth(Double.MAX_VALUE);
        Label diag = Ui.label("Launcher " + LauncherInfo.VERSION + "\nJava " + System.getProperty("java.version")
                + "\n" + System.getProperty("os.name") + " " + System.getProperty("os.version")
                + "\nOrdner: " + service.paths().root, "mono-klein");
        diag.setWrapText(true);
        Label help = Ui.label("Startet ein Spiel nicht, hier nach roten Zeilen suchen und das Protokoll exportieren. "
                + "Die Datei enthält keine Passwörter und keine Anmeldetokens (die werden nie protokolliert).", "klein");
        help.setWrapText(true);
        VBox side = new VBox(16, Ui.panel(Ui.panelHead("info", "Diagnose", null), diag),
                Ui.panel(Ui.panelHead("help", "Hilfe", null), help, dir, site, settingsB));
        side.setMinWidth(320);
        side.setPrefWidth(340);
        side.setMaxWidth(340);
        HBox body = new HBox(18, logPanel, side);
        VBox.setVgrow(body, Priority.ALWAYS);
        protokollPage = new VBox(16, Ui.pageHead("log", "Protokoll & Support", "Log, Diagnose und Hilfe bei Problemen"), body);
        protokollPage.getStyleClass().add("seite");
        return protokollPage;
    }

    private void exportLog() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Protokoll exportieren");
        fc.setInitialFileName("blackspire-launcher-" + new SimpleDateFormat("yyyy-MM-dd_HH-mm").format(new Date()) + ".log");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Protokoll", "*.log", "*.txt"));
        java.io.File f = fc.showSaveDialog(stage);
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), rawLog().stream().map(LogParser.Entry::toString).collect(Collectors.joining(System.lineSeparator())));
            lastStatus.set("Protokoll gespeichert: " + f);
        } catch (IOException ex) {
            lastStatus.set("Speichern fehlgeschlagen: " + ex.getMessage());
        }
    }

    private boolean isLastVisible() {
        var flow = (javafx.scene.control.skin.VirtualFlow<?>) log.lookup(".virtual-flow");
        return flow == null || flow.getLastVisibleCell() == null
                || flow.getLastVisibleCell().getIndex() >= log.getItems().size() - 2;
    }

    private void logLine(String text) {
        pendingLog.add(new LogParser.Entry("", LogParser.Level.LAUNCHER, "", text));
    }

    /** Protokollzeile, Farbe nach Stufe. */
    private static final class LogCell extends ListCell<LogParser.Entry> {
        @Override protected void updateItem(LogParser.Entry e, boolean empty) {
            super.updateItem(e, empty);
            getStyleClass().removeAll("log-warn", "log-error", "log-launcher", "log-debug");
            if (empty || e == null) { setText(null); setTooltip(null); return; }
            String t = e.toString();
            int nl = t.indexOf('\n');
            setText(nl < 0 ? t : t.substring(0, nl) + "  (+" + (t.split("\n").length - 1) + " Zeilen)");
            setTooltip(nl < 0 ? null : new Tooltip(t.length() > 3000 ? t.substring(0, 3000) + " ..." : t));
            switch (e.level()) {
                case WARN -> getStyleClass().add("log-warn");
                case ERROR -> getStyleClass().add("log-error");
                case LAUNCHER -> getStyleClass().add("log-launcher");
                case DEBUG -> getStyleClass().add("log-debug");
                default -> { }
            }
        }
    }

    // =====================================================================================================
    // Daten laden
    // =====================================================================================================

    private void loadPacksAsync() {
        Thread t = new Thread(() -> {
            List<Pack> list;
            String note = null;
            try {
                list = PackManifest.load(service.paths());
                if (list == null) { list = List.of(Pack.BLACKSPIRE); note = "Keine Paketliste eingerichtet - Mods selbst in den Mods-Ordner legen."; }
            } catch (Exception ex) {
                list = List.of(Pack.BLACKSPIRE);
                note = "Paketliste nicht lesbar (" + ex.getMessage() + ") - Paket ohne Mods.";
            }
            List<Pack> fp = list;
            String fn = note;
            Platform.runLater(() -> {
                packs = new ArrayList<>(fp);
                packNote = fn;
                if (fn != null) logLine(fn);
                refreshPage();
                for (Pack p : fp) checkModUpdatesAsync(p);
            });
        }, "paketliste");
        t.setDaemon(true);
        t.start();
    }

    private void loadVersionsAsync() {
        Thread t = new Thread(() -> {
            try {
                VersionList v = VersionList.fetch();
                Platform.runLater(() -> {
                    versions = v;
                    online.set(true);
                    onlineKnown.set(true);
                    fillVersions();
                    lastStatus.set(v.versions.size() + " Versionen geladen. Neueste: " + v.latestRelease);
                    refreshPage();
                });
            } catch (IOException ex) {
                Platform.runLater(() -> {
                    online.set(false);
                    onlineKnown.set(true);
                    versionBox.setPromptText("Offline");
                    lastStatus.set("Versionsliste nicht erreichbar: " + ex.getMessage());
                });
            }
        }, "versionsliste");
        t.setDaemon(true);
        t.start();
    }

    private void fillVersions() {
        if (versions == null) return;
        int idx = filter.getSelectionModel().getSelectedIndex();
        List<VersionList.Entry> shown = versions.versions.stream().filter(v -> switch (idx) {
            case 1 -> v.type().equals("snapshot");
            case 2 -> v.type().startsWith("old_");
            default -> v.type().equals("release");
        }).toList();
        versionBox.setItems(FXCollections.observableArrayList(shown));
        String last = settings.getProperty("version", versions.latestRelease);
        shown.stream().filter(v -> v.id().equals(last)).findFirst()
                .ifPresentOrElse(versionBox.getSelectionModel()::select, () -> versionBox.getSelectionModel().selectFirst());
    }

    /** Liste "Modpacks" neu laden (nach Installieren/Entfernen) und nach Updates fragen. */
    private void refreshModpacks() {
        modpacks = Modpacks.list(service.paths());
        modpackUpdates.keySet().retainAll(modpacks.stream().map(Modpacks.Modpack::slug).collect(Collectors.toSet()));
        refreshPage();
        for (Modpacks.Modpack m : modpacks) {
            Thread t = new Thread(() -> {
                String newer;
                try { newer = Modpacks.newerVersion(m); } catch (IOException ex) { return; }
                Platform.runLater(() -> {
                    if (newer == null) modpackUpdates.remove(m.slug()); else modpackUpdates.put(m.slug(), newer);
                    refreshPage();
                });
            }, "modpack-update");
            t.setDaemon(true);
            t.start();
        }
    }

    private void checkModUpdatesAsync(Pack pack) {
        Path instanceDir = service.paths().instance(pack.instance());
        Thread t = new Thread(() -> {
            List<ModBrowser.Entry> list;
            try { list = ModBrowser.checkUpdates(instanceDir, pack.mcVersion()); } catch (IOException ex) { return; }
            Platform.runLater(() -> {
                modUpdates.put(pack.instance(), list);
                refreshPage();
            });
        }, "mod-updates");
        t.setDaemon(true);
        t.start();
    }

    private void loadNewsAsync() {
        Thread t = new Thread(() -> {
            List<Neuigkeiten.Eintrag> n = Neuigkeiten.laden(service.paths());
            Platform.runLater(() -> {
                if (n.equals(neuigkeiten)) return;
                neuigkeiten = n;
                if ("dashboard".equals(page)) refreshPage();
            });
        }, "neuigkeiten");
        t.setDaemon(true);
        t.start();
    }

    private void checkUpdateAsync() {
        SelfUpdate.Ergebnis erg = SelfUpdate.letztesErgebnis(LauncherPaths.standard());
        if (erg != null) {
            if (erg.ok()) logLine("Launcher auf " + erg.version() + " aktualisiert.");
            else logLine("Das Update auf " + erg.version() + " wurde nicht installiert (Protokoll: " + erg.log()
                    + "). Der nächste Versuch nutzt das Setup-Programm.");
        }
        if ("nein".equals(settings.getProperty("updatePruefung"))) return;
        Thread t = new Thread(() -> {
            try {
                SelfUpdate.Update u = SelfUpdate.check();
                if (u == null) return;
                Platform.runLater(() -> {
                    update = u;
                    updateButton.setText("Update auf " + u.version());
                    updateButton.setTooltip(new Tooltip("Lädt die neue Version (" + (u.size() / (1024 * 1024)) + " MB), "
                            + "beendet den Launcher und startet die Installation."));
                    updateButton.setAccessibleText("Update installieren");
                    Ui.setShown(updateButton, true);
                    updateButton.disableProperty().bind(gameRunning);
                    logLine("Neue Launcher-Version " + u.version() + " verfügbar (installiert: " + SelfUpdate.currentVersion() + ").");
                    refreshPage();
                });
            } catch (Exception ex) {
                // ohne Internet oder GitHub nicht erreichbar: einfach ohne Update weiter
                Platform.runLater(() -> logLine("Update-Prüfung nicht möglich: " + ex.getMessage()));
            }
        }, "update-pruefung");
        t.setDaemon(true);
        t.start();
    }

    private void installUpdate() {
        SelfUpdate.Update u = update;
        if (u == null || gameRunning.get()) return;
        if (!Meldung.frage(stage, "Launcher aktualisieren", "Version " + u.version() + " jetzt installieren?",
                "Der Launcher lädt die neue Version von GitHub, prüft sie und beendet sich. Windows zeigt dann den Fortschritt der "
                        + "Installation. Danach startest du den Launcher wieder wie gewohnt.", "Installieren", "Später", false)) return;
        updateButton.disableProperty().unbind();
        updateButton.setDisable(true);
        aufgaben.submit("Launcher " + u.version() + " installieren", "update", ui -> {
            ui.step("Lade Launcher " + u.version() + " ...");
            Path datei = SelfUpdate.download(u, LauncherPaths.standard());
            ui.log("Starte Installation: " + datei);
            if (u.msi()) SelfUpdate.startMsi(u, datei, LauncherPaths.standard());
            else SelfUpdate.startSetup(datei);
            Platform.runLater(() -> { Platform.exit(); System.exit(0); });
        }, () -> updateButton.setDisable(false));
        show("downloads");
    }

    // =====================================================================================================
    // Spielstart
    // =====================================================================================================

    /** Startet Paket, Modpack oder (beides null) die gewaehlte Vanilla-Version. */
    private interface GameStart { Process start(Account account, int ramMb, Progress progress) throws Exception; }

    private void startGame(Pack pack) {
        if (pack != null) {
            runGame(pack.title(), "pack:" + pack.instance(), true, null,
                    (a, ram, ui) -> {
                        // neuer Paket-Stand seit dem letzten Spielen: vorher die Welten sichern
                        String key = "paket.stand." + pack.instance(), alt = settings.getProperty(key, "");
                        if (!alt.isEmpty() && !alt.equals(pack.version())) autoBackup(pack.instance(), ui);
                        settings.setProperty(key, pack.version());
                        return service.launchPack(pack, chosenMods(pack), a, ram, ui);
                    });
            return;
        }
        VersionList.Entry entry = versionBox.getValue();
        if (entry == null) { lastStatus.set("Bitte eine Version wählen."); show("bibliothek"); return; }
        runGame("Minecraft " + entry.id(), "vanilla:" + entry.id(), false, entry.id(), (a, ram, ui) -> service.launchVanilla(entry, a, ram, ui));
    }

    private void startModpack(Modpacks.Modpack m) {
        runGame(m.title(), "modpack:" + m.instance(), "forge".equals(m.loader()), null, (a, ram, ui) -> service.launchModpack(m, a, ram, ui));
    }

    private Runnable resumeAction(String key) {
        if (key.startsWith("pack:")) {
            String inst = key.substring(5);
            for (Pack p : packs) if (p.instance().equals(inst)) return () -> startGame(p);
        } else if (key.startsWith("modpack:")) {
            String inst = key.substring(8);
            for (Modpacks.Modpack m : modpacks) if (m.instance().equals(inst)) return () -> startModpack(m);
        } else if (key.startsWith("vanilla:") && versions != null) {
            String id = key.substring(8);
            for (VersionList.Entry v : versions.versions) if (v.id().equals(id)) return () -> {
                runGame("Minecraft " + id, key, false, id, (a, ram, ui) -> service.launchVanilla(v, a, ram, ui));
            };
        }
        return null;
    }

    private String lastTitle(String key) {
        if (key.startsWith("pack:")) for (Pack p : packs) if (key.equals("pack:" + p.instance())) return p.title();
        if (key.startsWith("modpack:")) for (Modpacks.Modpack m : modpacks) if (key.equals("modpack:" + m.instance())) return m.title();
        if (key.startsWith("vanilla:")) return "Minecraft " + key.substring(8);
        return key;
    }

    private long lastPlayed(String key) {
        try { return Long.parseLong(settings.getProperty("zuletzt." + key, "0")); } catch (NumberFormatException e) { return 0; }
    }

    private String lastKeyPrefix(String prefix) {
        String best = null;
        long t = 0;
        for (String k : settings.stringPropertyNames()) {
            if (!k.startsWith("zuletzt." + prefix)) continue;
            long v = lastPlayed(k.substring(8));
            if (v > t) { t = v; best = k.substring(8); }
        }
        return best;
    }

    private long lastPlayedPrefix(String prefix) {
        String k = lastKeyPrefix(prefix);
        return k == null ? 0 : lastPlayed(k);
    }

    /** "Heute, 14:03 · 3 Std. 20 Min." (Spielzeit seit 0.15.0). */
    private String lastWhenMitZeit(String key) {
        String z = Spielzeit.text(Spielzeit.sekunden(settings, key));
        return lastWhen(key) + (z.isEmpty() ? "" : " · " + z);
    }

    private String lastWhen(String key) {
        long t = lastPlayed(key);
        if (t <= 0) return "noch nie";
        long days = (System.currentTimeMillis() / 86_400_000L) - (t / 86_400_000L);
        String time = new SimpleDateFormat("HH:mm").format(new Date(t));
        if (days == 0) return "Heute, " + time;
        if (days == 1) return "Gestern, " + time;
        return new SimpleDateFormat("d. MMM yyyy, HH:mm", Locale.GERMANY).format(new Date(t));
    }

    private void runGame(String what, String key, boolean forge, String vanillaVersion, GameStart starter) {
        // Spielen nur mit Microsoft-Konto, dessen Besitz von Minecraft: Java Edition bestaetigt ist
        if (!konto.angemeldet()) {
            lastStatus.set("Bitte zuerst mit deinem Microsoft-Konto anmelden – ohne Anmeldung startet kein Spiel.");
            show("account");
            return;
        }
        int ram = EinstellungenSeite.ramGb(settings);
        if (vanillaVersion != null) settings.setProperty("version", vanillaVersion);
        settings.setProperty("zuletzt." + key, String.valueOf(System.currentTimeMillis()));
        settings.setProperty("zuletzt.letztes", key);
        rawLog().clear();
        pendingLog.clear();
        LogParser parser = new LogParser(pendingLog::add);
        if (forge && !"ja".equals(settings.getProperty("forgeSeiteGezeigt"))) {
            showForgeNotice();
            settings.setProperty("forgeSeiteGezeigt", "ja");
        }
        saveSettings();
        gameRunning.set(true);
        String discordZeile = naechsterStartBeitritt ? "Auf dem Blackspire-Server" : "Im Spiel";
        aufgaben.submit(what + " starten", "play", ui -> {
            Progress game = new Progress() {
                @Override public void step(String text) { ui.step(text); }
                @Override public void progress(long done, long total) { ui.progress(done, total); }
                @Override public void log(String line) {
                    if (line.startsWith("  [forge]")) return; // tausende Zeilen beim Forge-Einrichten, nur in der Konsole
                    synchronized (parser) { parser.feed(line); }
                }
            };
            Process p;
            try {
                Account account = konto.fuerSpielstart(ui::step);
                p = starter.start(account, ram * 1024, game);
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    service.joinOnNextStart(null);
                    pendingLog.add(new LogParser.Entry("", LogParser.Level.ERROR, "", "FEHLER: " + ex));
                    lastStatus.set("Fehler: " + ex.getMessage());
                    gameRunning.set(false);
                    if (!konto.angemeldet()) { playerName.set(""); loggedIn.set(false); show("account"); }
                });
                throw ex;
            }
            gameProcess = p;
            gameStarted = System.currentTimeMillis();
            gameStoppedByUser = false;
            long started = gameStarted;
            Path dir = service.lastGameDir();
            boolean minimize = "minimieren".equals(settings.getProperty("nachStart"));
            discord.setAktiv(!"nein".equals(settings.getProperty("discordStatus")));
            discord.zeigen(what, discordZeile, started);
            Platform.runLater(() -> {
                processAlive.set(true);
                lastStatus.set(what + " läuft.");
                if (minimize) stage.setIconified(true);
            });
            Thread wait = new Thread(() -> {
                int code;
                try { code = p.waitFor(); } catch (InterruptedException e) { return; }
                int c = code;
                gameProcess = null;
                // Crash-Hilfe: nicht, wenn der Spieler selbst "Spiel beenden" gedrueckt hat
                discord.loeschen();
                CrashAnalyse.Diagnose crash = !gameStoppedByUser && dir != null && CrashAnalyse.abgestuerzt(c, dir, started)
                        ? CrashAnalyse.analysieren(dir, started, c, ram * 1024) : null;
                long gespielt = (System.currentTimeMillis() - started) / 1000;
                Platform.runLater(() -> {
                    Spielzeit.addieren(settings, key, gespielt);
                    saveSettings();
                    if (crash != null) showCrash(what, crash);
                    lastStatus.set(what + (crash != null ? " abgestürzt: " + crash.titel() : " beendet (Code " + c + ")."));
                    processAlive.set(false);
                    gameRunning.set(false);
                    if (minimize) stage.setIconified(false);
                    refreshPage();
                });
            }, "spiel-ende");
            wait.setDaemon(true);
            wait.start();
        }, null);
    }

    /** Crash-Hilfe: Erklaerung in einfachen Worten, Bericht oeffnen/kopieren, Ordner oeffnen. */
    private void showCrash(String what, CrashAnalyse.Diagnose d) {
        logLine("Absturz: " + d.titel() + (d.bericht() != null ? " – Bericht: " + d.bericht() : ""));
        java.util.Map<String, Runnable> aktionen = new java.util.LinkedHashMap<>();
        if (d.bericht() != null) {
            aktionen.put("Bericht kopieren", () -> {
                String inhalt = what + " – " + d.alsText() + "\n\n" + CrashAnalyse.berichtText(d.bericht());
                javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                cc.putString(inhalt);
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
                lastStatus.set("Absturzbericht kopiert – jetzt z. B. im Discord einfügen.");
            });
            aktionen.put("Bericht öffnen", () -> getHostServices().showDocument(d.bericht().toUri().toString()));
            aktionen.put("Ordner öffnen", () -> openFolder(d.bericht().getParent()));
        }
        String text = d.erklaerung() + (d.tipp().isEmpty() ? "" : "\n\nTipp: " + d.tipp());
        Meldung.fehlerMitAktionen(stage, "Absturz", what + ": " + d.titel(), text, aktionen);
    }

    /** Laufendes Spiel beenden (mit Rueckfrage, weil Minecraft dabei nicht speichert). */
    private void stopGame(boolean ask) {
        Process p = gameProcess;
        if (p == null || !p.isAlive()) return;
        if (ask) {
            if (!Meldung.frage(stage, "Spiel beenden", "Minecraft wirklich sofort beenden?",
                    "Das Spiel wird hart geschlossen – nicht gespeicherter Fortschritt kann verloren gehen. "
                            + "Besser im Spiel über „Speichern und Verlassen“ beenden.", "Sofort beenden", "Abbrechen", true)) return;
        }
        logLine("Spiel wird beendet ...");
        gameStoppedByUser = true;
        p.destroy();
    }

    /**
     * Einmalig vor der ersten Forge-Installation: Forge bittet darum, die Installation nicht zu automatisieren,
     * weil Werbung auf der Download-Seite das Projekt finanziert. Wir zeigen die Seite deshalb einmal an
     * (Entscheidung Leon, 13.12.2026, siehe docs/LAUNCHER.md).
     */
    private void showForgeNotice() {
        getHostServices().showDocument(FORGE_PAGE);
        Meldung.info(stage, "Minecraft Forge", "Blackspire läuft mit Minecraft Forge",
                "Forge ist ein kostenloses Projekt und finanziert sich über Werbung auf seiner Download-Seite. "
                + "Die Seite wurde dir deshalb einmal im Browser geöffnet – du musst dort nichts herunterladen, "
                + "der Launcher richtet Forge gleich selbst ein.\n\nDanke, dass du Forge unterstützt!"); // blockiert nicht
        logLine("Hinweis: Forge-Seite geöffnet (" + FORGE_PAGE + ")");
    }

    /** Einstellungen, die der Spielstart braucht, an den LaunchService geben (Fenstergroesse, Java-Argumente). */
    private void applySettings() {
        int w = parseInt(settings.getProperty("spiel.breite")), h = parseInt(settings.getProperty("spiel.hoehe"));
        service.setGameOptions(w, h, "ja".equals(settings.getProperty("spiel.vollbild")),
                settings.getProperty("java.argumente", ""));
    }

    private static int parseInt(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    /** Gewaehlte Zusatz-Mods; ohne gespeicherte Auswahl die Voreinstellung der Paketliste. */
    private Set<String> chosenMods(Pack pack) {
        String saved = settings.getProperty("mods." + pack.instance());
        Set<String> sel = new LinkedHashSet<>();
        if (saved == null) {
            for (Pack.Mod m : pack.choices()) if (m.defaultOn()) sel.add(m.id());
        } else if (!saved.isBlank()) {
            sel.addAll(Arrays.asList(saved.split(",")));
        }
        return sel;
    }

    private boolean instanceExists(String instance) {
        return Files.isDirectory(service.paths().instance(instance));
    }

    private void removeModpack(Modpacks.Modpack m) {
        if (Meldung.frage(stage, "Modpack entfernen", m.title() + " wirklich entfernen?",
                "Der ganze Ordner des Modpacks wird gelöscht – auch Welten, Screenshots und Einstellungen "
                        + "darin. Das lässt sich nicht rückgängig machen.", "Endgültig entfernen", "Abbrechen", true)) {
            try {
                Modpacks.remove(service.paths(), m);
                logLine("Modpack " + m.title() + " entfernt.");
            } catch (IOException ex) {
                lastStatus.set("Entfernen fehlgeschlagen (läuft das Spiel noch?): " + ex.getMessage());
            }
            refreshModpacks();
        }
    }

    private void openFolder(Path dir) {
        try {
            Files.createDirectories(dir);
            getHostServices().showDocument(dir.toUri().toString());
        } catch (IOException ex) {
            lastStatus.set("Ordner nicht erreichbar: " + ex.getMessage());
        }
    }

    private static String gb(long bytes) {
        double g = bytes / (1024.0 * 1024 * 1024);
        return g >= 1000 ? String.format(Locale.GERMANY, "%.2f TB", g / 1024) : String.format(Locale.GERMANY, "%.1f GB", g);
    }

    private Path settingsFile() { return service.paths().root.resolve("launcher.properties"); }

    private void loadSettings() {
        Path f = settingsFile();
        if (!Files.isRegularFile(f)) return;
        try (Reader r = Files.newBufferedReader(f)) { settings.load(r); } catch (IOException ignored) { }
    }

    private void saveSettings() {
        try {
            Files.createDirectories(settingsFile().getParent());
            try (Writer w = Files.newBufferedWriter(settingsFile())) { settings.store(w, "Blackspire Launcher"); }
        } catch (IOException ignored) { }
    }
}
