package blackspire.launcher.ui;

import blackspire.launcher.core.ModBrowser;
import blackspire.launcher.core.Pack;
import blackspire.launcher.core.Progress;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Fenster "Mod-Browser" (seit 0.8.0): Modrinth-Suche fuer ein Paket, Hinzufuegen/Entfernen, Liste der installierten.
 * Logik in {@link ModBrowser}; packModsNeeded haekelt Paket-Mods an, die eine gewaehlte Mod braucht.
 */
final class ModBrowserFenster {
    private final Pack pack;
    private final Path gameDir;
    private final Consumer<String> log;
    private final Consumer<List<String>> packModsNeeded;
    private final Stage stage = new Stage();

    private final TextField query = new TextField();
    private final CheckBox nurClient = new CheckBox("Nur Mods, die ohne Server-Installation laufen");
    private final ObservableList<ModBrowser.Hit> hits = FXCollections.observableArrayList();
    private final ListView<ModBrowser.Hit> hitList = new ListView<>(hits);
    private final ObservableList<ModBrowser.Entry> installed = FXCollections.observableArrayList();
    private final ListView<ModBrowser.Entry> installedList = new ListView<>(installed);
    private final Button more = new Button("Mehr laden");
    private final Label status = new Label();
    private final Tab installedTab = new Tab();
    private Set<String> installedIds = new HashSet<>();
    private final Set<String> busy = new HashSet<>();
    private int total;
    private int searchId;

    ModBrowserFenster(Window owner, Pack pack, Path gameDir, Consumer<String> log, Consumer<List<String>> packModsNeeded) {
        this.pack = pack;
        this.gameDir = gameDir;
        this.log = log;
        this.packModsNeeded = packModsNeeded;
        stage.initOwner(owner);
        stage.setTitle("Mod-Browser – " + pack.title());

        Node title = Hausschrift.get().render("Mod-Browser", 32, Color.web("#e6dcf5"));
        Label sub = new Label("Forge-Mods für " + pack.title() + " (Minecraft " + pack.mcVersion() + ") von Modrinth. "
                + "Sie kommen zusätzlich in den Mods-Ordner dieses Pakets.");
        sub.getStyleClass().add("klein");
        sub.setWrapText(true);

        query.setPromptText("Mod suchen, z. B. Karte, Inventar, Shader ...");
        query.setAccessibleText("Suchbegriff");
        query.setOnAction(e -> search(false));
        HBox.setHgrow(query, Priority.ALWAYS);
        Button go = new Button("Suchen");
        go.getStyleClass().add("spielen");
        go.setOnAction(e -> search(false));
        nurClient.setSelected(true);
        nurClient.setTooltip(new Tooltip("Mods, die auch auf dem Server installiert sein müssten, funktionieren auf dem "
                + "Blackspire-Server nicht. Ohne Häkchen siehst du alle Forge-Mods (z. B. für Einzelspieler)."));
        nurClient.setOnAction(e -> search(false));
        HBox searchRow = new HBox(8, query, go);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        hitList.setCellFactory(v -> new HitCell());
        hitList.setPlaceholder(new Label("Keine Treffer."));
        VBox.setVgrow(hitList, Priority.ALWAYS);
        more.setOnAction(e -> search(true));
        more.setVisible(false);
        VBox searchPane = new VBox(8, searchRow, nurClient, hitList, more);
        searchPane.setPadding(new Insets(10, 0, 0, 0));

        installedList.setCellFactory(v -> new EntryCell());
        installedList.setPlaceholder(new Label("Noch keine Mods aus dem Browser installiert."));
        Label hint = new Label("Mitgeladene Abhängigkeiten werden beim Entfernen automatisch mit aufgeräumt.");
        hint.getStyleClass().add("klein");
        VBox.setVgrow(installedList, Priority.ALWAYS);
        VBox installedPane = new VBox(8, installedList, hint);
        installedPane.setPadding(new Insets(10, 0, 0, 0));

        Tab searchTab = new Tab("Suchen", searchPane);
        installedTab.setContent(installedPane);
        TabPane tabs = new TabPane(searchTab, installedTab);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        VBox center = new VBox(6, title, sub, tabs);
        center.getStyleClass().add("flaeche");
        status.getStyleClass().addAll("klein", "fusszeile");
        status.setMaxWidth(Double.MAX_VALUE);
        BorderPane root = new BorderPane(center);
        root.setBottom(status);
        BorderPane.setMargin(status, new Insets(6, 4, 0, 4));
        root.setPadding(new Insets(14));
        root.getStyleClass().add("wurzel");
        Scene scene = new Scene(root, 900, 700);
        scene.getStylesheets().add(getClass().getResource("/blackspire/launcher/launcher.css").toExternalForm());
        stage.setScene(scene);
    }

    void show() {
        stage.show();
        refreshInstalled();
        search(false);
    }

    private void search(boolean append) {
        int id = ++searchId;
        int offset = append ? hits.size() : 0;
        String q = query.getText();
        boolean client = nurClient.isSelected();
        status.setText("Suche ...");
        more.setDisable(true);
        Thread t = new Thread(() -> {
            try {
                ModBrowser.Result r = ModBrowser.search(q, pack.mcVersion(), client, offset);
                Platform.runLater(() -> {
                    if (id != searchId) return; // neuere Suche laeuft schon
                    if (!append) { hits.clear(); hitList.scrollTo(0); }
                    hits.addAll(r.hits());
                    total = r.total();
                    more.setVisible(hits.size() < total);
                    more.setDisable(false);
                    status.setText(fmt(total) + " Treffer" + (q.isBlank() ? " (beliebteste zuerst)" : "") + ", "
                            + hits.size() + " angezeigt.");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> { if (id == searchId) status.setText("Modrinth nicht erreichbar: " + ex.getMessage()); });
            }
        }, "mod-suche");
        t.setDaemon(true);
        t.start();
    }

    private void refreshInstalled() {
        try {
            installed.setAll(ModBrowser.list(gameDir));
            installedIds = ModBrowser.installedIds(gameDir);
        } catch (Exception ex) {
            status.setText("Liste nicht lesbar: " + ex.getMessage());
        }
        installedTab.setText("Installiert (" + installed.size() + ")");
        hitList.refresh();
    }

    private void install(ModBrowser.Hit h) {
        busy.add(h.slug());
        hitList.refresh();
        status.setText("Lade " + h.title() + " ...");
        Thread t = new Thread(() -> {
            try {
                ModBrowser.InstallResult r = ModBrowser.install(gameDir, h.slug(), pack.mcVersion(), pack, Progress.CONSOLE);
                Platform.runLater(() -> {
                    busy.remove(h.slug());
                    refreshInstalled();
                    String extra = r.installed().size() > 1 ? " (mit " + (r.installed().size() - 1) + " Abhängigkeit"
                            + (r.installed().size() > 2 ? "en" : "") + ")" : "";
                    status.setText(h.title() + " hinzugefügt" + extra + ". Wirkt beim nächsten Spielstart.");
                    log.accept("Mod-Browser: " + h.title() + " hinzugefügt" + extra + ".");
                    if (!r.packMods().isEmpty()) {
                        packModsNeeded.accept(r.packMods());
                        log.accept("Mod-Browser: " + h.title() + " braucht " + String.join(", ", r.packMods())
                                + " – beim Paket angehakt.");
                    }
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    busy.remove(h.slug());
                    hitList.refresh();
                    status.setText(h.title() + ": " + ex.getMessage());
                });
            }
        }, "mod-installieren");
        t.setDaemon(true);
        t.start();
    }

    private void remove(String id, String title) {
        try {
            ModBrowser.remove(gameDir, id);
            status.setText(title + " entfernt.");
            log.accept("Mod-Browser: " + title + " entfernt.");
        } catch (Exception ex) {
            status.setText(title + " konnte nicht entfernt werden (läuft das Spiel noch?): " + ex.getMessage());
        }
        refreshInstalled();
    }

    private boolean isInstalled(ModBrowser.Hit h) {
        return installed.stream().anyMatch(e -> e.id().equals(h.slug()));
    }

    private static String fmt(long n) {
        return NumberFormat.getIntegerInstance(Locale.GERMANY).format(n);
    }

    private static String kurz(long n) {
        if (n >= 1_000_000) return String.format(Locale.GERMANY, "%.1f Mio.", n / 1_000_000.0);
        if (n >= 1_000) return String.format(Locale.GERMANY, "%.0f Tsd.", n / 1_000.0);
        return Long.toString(n);
    }

    /** Suchtreffer: Symbol, Name, Autor, Downloads, Beschreibung, Knopf. */
    private final class HitCell extends ListCell<ModBrowser.Hit> {
        private final ImageView icon = new ImageView();
        private final Label name = new Label();
        private final Label meta = new Label();
        private final Label desc = new Label();
        private final Button action = new Button();
        private final HBox box;

        HitCell() {
            icon.setFitWidth(48);
            icon.setFitHeight(48);
            icon.setPreserveRatio(true);
            name.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #e6dcf5;");
            meta.getStyleClass().add("klein");
            desc.setWrapText(true);
            desc.setStyle("-fx-text-fill: #c8bedb;");
            VBox text = new VBox(2, name, meta, desc);
            HBox.setHgrow(text, Priority.ALWAYS);
            text.setMinWidth(0);
            text.setPrefWidth(0);
            action.setMinWidth(130);
            box = new HBox(12, icon, text, action);
            box.setAlignment(Pos.CENTER_LEFT);
            box.setPadding(new Insets(4));
        }

        @Override protected void updateItem(ModBrowser.Hit h, boolean empty) {
            super.updateItem(h, empty);
            setText(null);
            if (empty || h == null) { setGraphic(null); return; }
            name.setText(h.title());
            meta.setText("von " + h.author() + "  ·  " + kurz(h.downloads()) + " Downloads"
                    + (h.nurClient() ? "" : "  ·  braucht die Mod auch auf dem Server"));
            desc.setText(h.description());
            icon.setImage(null);
            ModSymbole.load(h.iconUrl(), img -> { if (getItem() == h) icon.setImage(img); });
            boolean inPack = pack.mods().stream().anyMatch(m -> m.id().equals(h.slug()));
            if (busy.contains(h.slug())) {
                action.setText("Lädt ...");
                action.setDisable(true);
                action.setOnAction(null);
            } else if (inPack) {
                action.setText("Im Paket");
                action.setDisable(true);
                action.setOnAction(null);
            } else if (isInstalled(h)) {
                action.setText("Entfernen");
                action.setDisable(false);
                action.setOnAction(e -> remove(h.slug(), h.title()));
            } else if (installedIds.contains(h.slug())) {
                action.setText("Hinzufügen");  // bisher nur als Abhaengigkeit da
                action.setDisable(false);
                action.setOnAction(e -> install(h));
            } else {
                action.setText("Hinzufügen");
                action.setDisable(false);
                action.setOnAction(e -> install(h));
            }
            action.getStyleClass().remove("spielen");
            if ("Hinzufügen".equals(action.getText())) action.getStyleClass().add("spielen");
            action.setAccessibleText(action.getText() + " " + h.title());
            setGraphic(box);
        }
    }

    /** Installierte Mod mit Entfernen-Knopf. */
    private final class EntryCell extends ListCell<ModBrowser.Entry> {
        @Override protected void updateItem(ModBrowser.Entry e, boolean empty) {
            super.updateItem(e, empty);
            setText(null);
            if (empty || e == null) { setGraphic(null); return; }
            Label name = new Label(e.title());
            name.setStyle("-fx-font-weight: bold; -fx-text-fill: #e6dcf5;");
            Label file = new Label(e.file());
            file.getStyleClass().add("klein");
            VBox text = new VBox(2, name, file);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Button rm = new Button("Entfernen");
            rm.setAccessibleText("Entfernen " + e.title());
            rm.setOnAction(x -> remove(e.id(), e.title()));
            HBox box = new HBox(12, text, spacer, rm);
            box.setAlignment(Pos.CENTER_LEFT);
            box.setPadding(new Insets(4));
            setGraphic(box);
        }
    }
}
