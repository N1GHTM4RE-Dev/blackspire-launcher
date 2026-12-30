package blackspire.launcher.ui;

import blackspire.launcher.core.ModBrowser;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Seite "Entdecken" (seit 0.13.0): Modpacks, Mods, Ressourcenpakete und Shader von Modrinth mit Suche, Kategorien
 * (mit echten Trefferzahlen), Loader- und Versionsfilter, Sortierung und Karten. Installieren reiht einen Vorgang in
 * die Warteschlange ({@link Aufgaben}) ein. Mods gehen in ein Blackspire-Paket (Forge), Ressourcenpakete und Shader
 * in eine waehlbare Instanz (resourcepacks/ bzw. shaderpacks/).
 */
final class EntdeckenSeite {
    /** Zustand eines Treffers fuer den Knopf auf der Karte. */
    enum Status { NEU, INSTALLIERT, WARTET, LAEUFT }

    /** Instanz, in die Mods, Ressourcenpakete oder Shader kommen. pack != null = Blackspire-Paket (Forge). */
    record Ziel(String key, String title, Path dir, String mc, blackspire.launcher.core.Pack pack) {
        @Override public String toString() { return title + "  (" + mc + ")"; }
    }

    /** Verbindung zum Hauptfenster: Zustaende, Installieren, Ziele, Versionsliste. */
    interface Aktionen {
        Status status(String art, ModBrowser.Hit h, Ziel ziel);
        void install(String art, ModBrowser.Hit h, Ziel ziel);
        List<Ziel> ziele(String art);
        List<String> mcVersions();
        void openUrl(String url);
    }

    private static final String[][] ARTEN = {
            {ModBrowser.MODPACK, "Modpacks", "layers", "Modpacks"},
            {ModBrowser.MOD, "Mods", "package", "Mods"},
            {ModBrowser.RESSOURCE, "Ressourcenpakete", "grid", "Ressourcenpakete"},
            {ModBrowser.SHADER, "Shader", "eye", "Shader"},
    };

    private final Aktionen aktionen;
    private final TextField query = new TextField();
    private final FlowPane grid = new FlowPane(16, 16);
    private final VBox list = new VBox(8);
    private final Button more = Ui.button("Mehr laden", "plus", "sekundaer");
    private final Label info = Ui.label("", "klein");
    private final ComboBox<String> version = new ComboBox<>();
    private final ComboBox<Ziel> ziel = new ComboBox<>();
    private final HBox zielBox;
    private final Map<String, CheckBox> loaders = new LinkedHashMap<>();
    private final Map<String, Label> loaderCounts = new HashMap<>();
    private final Map<String, Label> categoryCounts = new HashMap<>();
    private final VBox loaderBox = new VBox(8);
    private final VBox loaderSection;
    private final VBox cats;
    private final List<ModBrowser.Hit> hits = new ArrayList<>();
    private final ToggleGroup categoryGroup = new ToggleGroup();
    private final StackPane results = new StackPane();
    private final Label bannerTitle = Ui.label("", "hero-titel");
    private final Label bannerText = Ui.label("", "banner-text");
    private final Label versionHint = Ui.label("", "klein");
    private final ExecutorService counter = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "entdecken-zaehler");
        t.setDaemon(true);
        return t;
    });
    private String art = ModBrowser.MODPACK;
    private String category;
    private String index = "downloads";
    private boolean listView;
    private int searchId, countId;
    private int total;
    private boolean loaded;
    /** Kartenbreite: so gewaehlt, dass die Karten die Zeile fuellen (mindestens 290 px). */
    private double cardW = 300;
    private final VBox root;
    private final HBox body;
    /** offene Detailansicht (ersetzt die Ergebnisliste), sonst null */
    private Node details;
    private ModBrowser.Hit detailHit;

    EntdeckenSeite(Aktionen aktionen) {
        this.aktionen = aktionen;

        // --- Kopf mit Suche
        query.setPromptText("Modpacks, Mods, Shader oder Autoren suchen ...");
        query.setAccessibleText("Modrinth durchsuchen");
        query.setOnAction(e -> search(false));
        query.getStyleClass().add("suchfeld");
        StackPane searchBox = new StackPane(query, Ui.icon("search", 20));
        StackPane.setAlignment(searchBox.getChildren().get(1), Pos.CENTER_LEFT);
        searchBox.getChildren().get(1).setTranslateX(14);
        searchBox.getChildren().get(1).setMouseTransparent(true);
        searchBox.setPrefWidth(400);
        searchBox.setMaxWidth(400);
        HBox head = new HBox(Ui.pageHead("globe", "Entdecken", "Modpacks, Mods und Inhalte für dein Minecraft-Erlebnis"),
                Ui.spacer(), searchBox);
        head.setAlignment(Pos.CENTER_LEFT);

        // --- Reiter je Art, rechts das Ziel (Instanz) fuer Mods/Ressourcenpakete/Shader
        HBox tabs = new HBox(8);
        tabs.getStyleClass().add("reiter-leiste");
        ToggleGroup tg = new ToggleGroup();
        for (String[] a : ARTEN) {
            ToggleButton t = new ToggleButton(a[1]);
            t.setGraphic(Ui.icon(a[2], 20));
            t.getStyleClass().add("reiter");
            t.setToggleGroup(tg);
            t.setSelected(a[0].equals(art));
            t.selectedProperty().addListener((o, x, y) -> ((ImageView) t.getGraphic()).setImage(Ui.iconImage(a[2], y ? "active" : "normal")));
            if (t.isSelected()) ((ImageView) t.getGraphic()).setImage(Ui.iconImage(a[2], "active"));
            t.setOnAction(e -> {
                if (!t.isSelected()) { t.setSelected(true); return; }
                switchArt(a[0]);
            });
            tabs.getChildren().add(t);
        }
        ziel.setAccessibleText("Installieren in");
        ziel.setPrefWidth(300);
        ziel.setOnAction(e -> { if (loaded && !ModBrowser.MODPACK.equals(art)) { syncVersion(); search(false); } });
        zielBox = new HBox(10, Ui.label("Installieren in:", "kachel-label"), ziel);
        zielBox.setAlignment(Pos.CENTER_LEFT);
        Ui.setShown(zielBox, false);
        HBox tabRow = new HBox(12, tabs, Ui.spacer(), zielBox);
        tabRow.setAlignment(Pos.CENTER_LEFT);

        // --- Banner
        StackPane banner = Ui.wideCover(Ui.image("assets/v3/abgeleitet/entdecken-banner.png"), 214, 10, Pos.CENTER_RIGHT);
        Region shade = new Region();
        shade.getStyleClass().add("banner-schatten");
        bannerTitle.setMinHeight(Region.USE_PREF_SIZE);
        bannerTitle.setWrapText(true);
        bannerTitle.setMaxWidth(360);
        bannerText.setWrapText(true);
        bannerText.setMaxWidth(420);
        bannerText.setMinHeight(Region.USE_PREF_SIZE);
        Button browse = Ui.button("Jetzt durchsuchen", null, "primaer");
        browse.setGraphic(Ui.glyph("pfeil", 15, Color.WHITE));
        browse.setContentDisplay(ContentDisplay.RIGHT);
        browse.setOnAction(e -> query.requestFocus());
        VBox bText = new VBox(8, bannerTitle, bannerText, browse);
        javafx.scene.layout.VBox.setMargin(browse, new javafx.geometry.Insets(6, 0, 0, 0));
        bText.setAlignment(Pos.CENTER_LEFT);
        bText.setMaxWidth(Region.USE_PREF_SIZE);
        StackPane.setAlignment(bText, Pos.CENTER_LEFT);
        bText.setTranslateX(52);
        banner.getChildren().addAll(shade, bText);
        banner.getStyleClass().add("banner");

        // --- Sortierung und Ansicht
        ToggleGroup sortGroup = new ToggleGroup();
        HBox sort = new HBox(6);
        sort.getStyleClass().add("reiter-leiste");
        String[][] sorts = {{"Beliebt", "downloads"}, {"Neu", "newest"}, {"Aktualisiert", "updated"}, {"Meistgefolgt", "follows"}};
        for (String[] s : sorts) {
            ToggleButton t = new ToggleButton(s[0]);
            t.getStyleClass().add("reiter-klein");
            t.setMinWidth(Region.USE_PREF_SIZE);
            t.setToggleGroup(sortGroup);
            t.setSelected(s[1].equals(index));
            t.setOnAction(e -> {
                if (!t.isSelected()) { t.setSelected(true); return; }
                index = s[1];
                search(false);
            });
            sort.getChildren().add(t);
        }
        ToggleGroup viewGroup = new ToggleGroup();
        ToggleButton gridBtn = new ToggleButton(), listBtn = new ToggleButton();
        gridBtn.setGraphic(Ui.icon("grid", 20));
        listBtn.setGraphic(Ui.icon("list", 20));
        gridBtn.setAccessibleText("Kachelansicht");
        listBtn.setAccessibleText("Listenansicht");
        for (ToggleButton t : List.of(gridBtn, listBtn)) { t.setToggleGroup(viewGroup); t.getStyleClass().add("ansicht-knopf"); }
        gridBtn.setSelected(true);
        gridBtn.setOnAction(e -> { gridBtn.setSelected(true); listView = false; render(); });
        listBtn.setOnAction(e -> { listBtn.setSelected(true); listView = true; render(); });
        info.setMinWidth(0);
        HBox sortRow = new HBox(12, sort, Ui.spacer(), info, new HBox(4, gridBtn, listBtn));
        sortRow.setAlignment(Pos.CENTER_LEFT);

        grid.getStyleClass().add("karten-raster");
        list.getStyleClass().add("karten-liste");
        results.getChildren().addAll(grid, list);
        more.setOnAction(e -> search(true));
        Ui.setShown(more, false);
        HBox moreRow = new HBox(more);
        moreRow.setAlignment(Pos.CENTER);
        VBox mainContent = new VBox(14, banner, sortRow, results, moreRow);
        ScrollPane scroll = new ScrollPane(mainContent);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("seiten-scroll");
        HBox.setHgrow(scroll, Priority.ALWAYS);
        mainContent.widthProperty().addListener((o, a, b) -> {
            double w = b.doubleValue() - 2;
            grid.setPrefWrapLength(w);
            int n = Math.max(1, (int) ((w + 16) / (290 + 16)));
            double cw = Math.floor((w - 16 * (n - 1) - 10) / n);
            if (Math.abs(cw - cardW) > 3) { cardW = cw; if (loaded && !listView) render(); }
        });

        // --- Rechte Spalte: Kategorien (mit Zaehlern) und Filter
        cats = Ui.panel(Ui.panelHead("list", "Kategorien", null));
        cats.getStyleClass().add("kategorien");

        version.getItems().add("Alle Versionen");
        version.getSelectionModel().select(0);
        version.setMaxWidth(Double.MAX_VALUE);
        version.setAccessibleText("Minecraft-Version");
        version.setOnShowing(e -> fillVersions());
        version.setOnAction(e -> { if (loaded && ModBrowser.MODPACK.equals(art)) search(false); });
        versionHint.setWrapText(true);
        loaderSection = new VBox(8, Ui.label("Loader", "filter-titel"), loaderBox);
        Button reset = Ui.button("Filter zurücksetzen", "refresh", "link-knopf");
        reset.setOnAction(e -> {
            loaders.values().forEach(c -> c.setSelected(false));
            version.getSelectionModel().select(0);
            if (!categoryGroup.getToggles().isEmpty()) categoryGroup.getToggles().get(0).setSelected(true);
            category = null;
            search(false);
        });
        VBox filter = Ui.panel(Ui.panelHead("filter", "Filter", null, reset),
                Ui.label("Minecraft-Version", "filter-titel"), version, versionHint, loaderSection);
        VBox side = new VBox(14, cats, filter);
        side.setMinWidth(330);
        side.setPrefWidth(340);
        side.setMaxWidth(340);
        ScrollPane sideScroll = new ScrollPane(side);
        sideScroll.setFitToWidth(true);
        sideScroll.getStyleClass().add("seiten-scroll");
        sideScroll.setMinWidth(346);
        sideScroll.setPrefWidth(352);

        body = new HBox(18, scroll, sideScroll);
        VBox.setVgrow(body, Priority.ALWAYS);
        root = new VBox(12, head, tabRow, body);
        root.getStyleClass().add("seite");
        applyArt();
    }

    Node node() {
        return root;
    }

    /** Beim ersten Anzeigen suchen (nicht schon beim Start des Launchers). */
    void shown() {
        if (!loaded) { loaded = true; search(false); }
        else render();
    }

    /** Installationszustand hat sich geaendert (Knoepfe neu zeichnen). */
    void refresh() {
        if (loaded) render();
        if (details != null && detailHit != null) openDetails(detailHit); // Knopfzustand in den Details erneuern
    }

    /** Detailansicht eines Treffers anstelle der Liste zeigen (Reiter und Suche bleiben sichtbar). */
    void openDetails(ModBrowser.Hit h) {
        Node old = details;
        detailHit = h;
        details = ProjektDetails.build(h, () -> actionButton(h), this::closeDetails, aktionen::openUrl);
        VBox.setVgrow(details, Priority.ALWAYS);
        int i = old != null ? root.getChildren().indexOf(old) : root.getChildren().indexOf(body);
        root.getChildren().set(i, details);
    }

    private void closeDetails() {
        if (details == null) return;
        root.getChildren().set(root.getChildren().indexOf(details), body);
        details = null;
        detailHit = null;
    }

    /** Fuer den Vorschau-Modus: Details des ersten Treffers oeffnen. */
    boolean zeigeErsteDetails() {
        if (hits.isEmpty()) return false;
        openDetails(hits.get(0));
        return true;
    }

    /** Fuer den Vorschau-Modus: Art direkt waehlen. */
    void zeige(String a) {
        for (Node n : ((HBox) ((HBox) root.getChildren().get(1)).getChildren().get(0)).getChildren()) {
            if (n instanceof ToggleButton t && t.getText().equals(label(a))) t.setSelected(true);
        }
        switchArt(a);
    }

    private static String label(String a) {
        for (String[] x : ARTEN) if (x[0].equals(a)) return x[1];
        return a;
    }

    private void switchArt(String a) {
        closeDetails();
        art = a;
        category = null;
        loaders.values().forEach(c -> c.setSelected(false));
        applyArt();
        if (loaded) search(false);
    }

    /** Kategorien, Loader-Filter, Ziel und Banner fuer die gewaehlte Art aufbauen. */
    private void applyArt() {
        String name = label(art);
        query.setPromptText(name + " oder Autoren suchen ...");
        bannerTitle.setText("Entdecke neue " + name);
        bannerText.setText(switch (art) {
            case ModBrowser.MOD -> "Forge-Mods von Modrinth für deine Blackspire-Pakete – Abhängigkeiten lädt der Launcher automatisch mit.";
            case ModBrowser.RESSOURCE -> "Texturen, Oberflächen und Klänge – das Paket landet im Ordner resourcepacks der gewählten Instanz.";
            case ModBrowser.SHADER -> "Licht, Schatten und Spiegelungen. Braucht Oculus oder Iris (Forge: Oculus) in der gewählten Instanz.";
            default -> "Von Magie über Technik bis zu großen Abenteuer-Modpacks – finde dein nächstes Projekt.";
        });

        // Kategorien neu
        cats.getChildren().remove(1, cats.getChildren().size());
        categoryGroup.getToggles().clear();
        categoryCounts.clear();
        cats.getChildren().add(categoryButton("Alle Inhalte", null, "grid"));
        String[] icons = {"star", "settings", "globe", "eye", "heart", "shield", "user", "package", "update", "check"};
        int i = 0;
        for (Map.Entry<String, String> c : ModBrowser.kategorien(art).entrySet()) {
            cats.getChildren().add(categoryButton(c.getValue(), c.getKey(), icons[i++ % icons.length]));
        }
        ((ToggleButton) cats.getChildren().get(1)).setSelected(true);

        // Loader
        loaders.clear();
        loaderCounts.clear();
        loaderBox.getChildren().clear();
        for (Map.Entry<String, String> l : ModBrowser.loaderFilter(art).entrySet()) {
            CheckBox cb = new CheckBox(l.getValue());
            cb.setOnAction(e -> search(false));
            Label n = Ui.label("", "zaehler");
            HBox row = new HBox(8, cb, Ui.spacer(), n);
            row.setAlignment(Pos.CENTER_LEFT);
            loaders.put(l.getKey(), cb);
            loaderCounts.put(l.getKey(), n);
            loaderBox.getChildren().add(row);
        }
        Ui.setShown(loaderSection, !loaders.isEmpty());

        // Ziel
        boolean needTarget = !ModBrowser.MODPACK.equals(art);
        Ui.setShown(zielBox, needTarget);
        if (needTarget) {
            Ziel old = ziel.getValue();
            ziel.getItems().setAll(aktionen.ziele(art));
            Ziel keep = old == null ? null : ziel.getItems().stream().filter(z -> z.key().equals(old.key())).findFirst().orElse(null);
            if (keep != null) ziel.setValue(keep);
            else if (!ziel.getItems().isEmpty()) ziel.getSelectionModel().select(0);
        }
        syncVersion();
    }

    /** Mods/Ressourcenpakete/Shader passen sich der Minecraft-Version des Ziels an. */
    private void syncVersion() {
        boolean fixed = !ModBrowser.MODPACK.equals(art);
        version.setDisable(fixed);
        Ziel z = ziel.getValue();
        if (fixed && z != null) {
            if (!version.getItems().contains(z.mc())) version.getItems().add(z.mc());
            version.getSelectionModel().select(z.mc());
            versionHint.setText("Folgt der gewählten Instanz (" + z.title() + ").");
        } else if (fixed) {
            versionHint.setText("Keine Instanz vorhanden – erst ein Blackspire-Paket oder Modpack installieren.");
        } else {
            versionHint.setText("Der Launcher startet Forge-, NeoForge- und Fabric-Modpacks.");
        }
    }

    private ToggleButton categoryButton(String text, String key, String icon) {
        ToggleButton t = new ToggleButton();
        Label name = new Label(text);
        Label n = Ui.label("", "zaehler");
        n.setMinWidth(Region.USE_PREF_SIZE);
        ImageView ic = Ui.icon(icon, 20);
        HBox box = new HBox(14, ic, name, Ui.spacer(), n);
        box.setAlignment(Pos.CENTER_LEFT);
        box.prefWidthProperty().bind(t.widthProperty().subtract(26));
        t.setGraphic(box);
        t.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        t.setAccessibleText(text);
        t.getStyleClass().add("kategorie");
        t.setMaxWidth(Double.MAX_VALUE);
        t.setToggleGroup(categoryGroup);
        t.selectedProperty().addListener((o, a, b) -> ic.setImage(Ui.iconImage(icon, b ? "active" : "normal")));
        t.setOnAction(e -> {
            if (!t.isSelected()) { t.setSelected(true); return; }
            category = key;
            search(false);
        });
        categoryCounts.put(key == null ? "" : key, n);
        return t;
    }

    private void fillVersions() {
        if (version.getItems().size() > 2) return;
        List<String> v = aktionen.mcVersions();
        if (v != null) for (String x : v) if (!version.getItems().contains(x)) version.getItems().add(x);
    }

    private String mc() {
        if (!ModBrowser.MODPACK.equals(art)) return ziel.getValue() == null ? null : ziel.getValue().mc();
        return version.getSelectionModel().getSelectedIndex() > 0 ? version.getValue() : null;
    }

    private Set<String> selectedLoaders() {
        Set<String> l = new LinkedHashSet<>();
        loaders.forEach((k, c) -> { if (c.isSelected()) l.add(k); });
        return l;
    }

    private void search(boolean append) {
        if (!append) closeDetails();
        int id = ++searchId;
        int offset = append ? hits.size() : 0;
        String q = query.getText();
        Set<String> l = selectedLoaders();
        String mc = mc();
        String idx = q.isBlank() ? index : "relevance";
        String cat = category;
        String a = art;
        info.setText("Suche ...");
        more.setDisable(true);
        if (!append) {
            hits.clear();
            render();
            counts(q, l, mc);
        }
        Thread t = new Thread(() -> {
            try {
                ModBrowser.Result r = ModBrowser.searchProjects(a, q, cat, l, mc, idx, offset);
                Platform.runLater(() -> {
                    if (id != searchId) return;
                    if (!append) hits.clear();
                    hits.addAll(r.hits());
                    total = r.total();
                    info.setText(String.format(Locale.GERMANY, "%,d %s", total, label(a)) + "  ·  " + hits.size() + " angezeigt");
                    more.setDisable(false);
                    Ui.setShown(more, hits.size() < total);
                    render();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (id != searchId) return;
                    info.setText("Modrinth nicht erreichbar: " + ex.getMessage());
                    if (!append) { hits.clear(); render(); }
                });
            }
        }, "entdecken-suche");
        t.setDaemon(true);
        t.start();
    }

    /** Trefferzahlen fuer alle Kategorien und Loader holen (je eine kleine Modrinth-Anfrage, 4 gleichzeitig). */
    private void counts(String q, Set<String> l, String mc) {
        int id = ++countId;
        String a = art;
        categoryCounts.values().forEach(n -> n.setText("…"));
        for (Map.Entry<String, Label> e : new ArrayList<>(categoryCounts.entrySet())) {
            String cat = e.getKey().isEmpty() ? null : e.getKey();
            counter.submit(() -> {
                try {
                    int n = ModBrowser.count(a, q, cat, l, mc);
                    Platform.runLater(() -> { if (id == countId) e.getValue().setText(zahl(n)); });
                } catch (Exception ex) {
                    Platform.runLater(() -> { if (id == countId) e.getValue().setText("–"); });
                }
            });
        }
        for (Map.Entry<String, Label> e : new ArrayList<>(loaderCounts.entrySet())) {
            counter.submit(() -> {
                try {
                    int n = ModBrowser.count(a, q, category, Set.of(e.getKey()), mc);
                    Platform.runLater(() -> { if (id == countId) e.getValue().setText(zahl(n)); });
                } catch (Exception ex) {
                    Platform.runLater(() -> { if (id == countId) e.getValue().setText("–"); });
                }
            });
        }
    }

    private static String zahl(int n) {
        return String.format(Locale.GERMANY, "%,d", n);
    }

    private void render() {
        grid.getChildren().clear();
        list.getChildren().clear();
        Ui.setShown(grid, !listView);
        Ui.setShown(list, listView);
        if (hits.isEmpty()) {
            String msg = info.getText().startsWith("Suche") ? "Lade " + label(art) + " ..."
                    : !ModBrowser.MODPACK.equals(art) && ziel.getValue() == null ? "Keine passende Instanz installiert." : "Keine Treffer.";
            (listView ? list.getChildren() : grid.getChildren()).add(Ui.label(msg, "leer-hinweis"));
            return;
        }
        for (ModBrowser.Hit h : hits) {
            if (listView) list.getChildren().add(row(h));
            else grid.getChildren().add(card(h));
        }
    }

    private VBox card(ModBrowser.Hit h) {
        double cw = cardW, ch = Math.round(cw * 0.40);
        StackPane cover = Ui.cover(Ui.image("assets/v3/abgeleitet/cover-studios.png"), cw, ch, 8);
        ImageView coverImg = (ImageView) cover.getChildren().get(0);
        String url = h.galleryUrl().isEmpty() ? h.iconUrl() : h.galleryUrl();
        ModSymbole.load(url, 640, img -> {
            coverImg.setImage(img);
            double r = Math.max(cw / img.getWidth(), ch / img.getHeight());
            double vw = cw / r, vh = ch / r;
            coverImg.setViewport(new javafx.geometry.Rectangle2D((img.getWidth() - vw) / 2, (img.getHeight() - vh) / 2, vw, vh));
        });
        StackPane icon = iconCircle(h, 44);
        Label title = Ui.label(h.title(), "karte-titel");
        title.setMinWidth(0);
        List<String> c = h.categories();
        Label cats = Ui.label(c.isEmpty() ? h.loaders() : String.join("  •  ", c.subList(0, Math.min(3, c.size()))), "klein");
        cats.setMinWidth(0);
        VBox head = new VBox(0, title, cats);
        head.setMinWidth(0);
        HBox top = new HBox(12, icon, head);
        top.setAlignment(Pos.CENTER_LEFT);
        Label desc = Ui.label(h.description(), "karte-text");
        desc.setWrapText(true);
        desc.setMinHeight(40);
        desc.setPrefHeight(40);
        desc.setMaxHeight(40);
        Label dl = Ui.label(kurz(h.downloads()), "karte-zahl");
        dl.setGraphic(Ui.icon("download", 16));
        dl.setTooltip(new Tooltip("Downloads auf Modrinth"));
        Label fl = Ui.label(kurz(h.follows()), "karte-zahl");
        fl.setGraphic(Ui.glyph("stern", 15, Color.web("#ffc94d")));
        fl.setTooltip(new Tooltip("Folgen auf Modrinth"));
        dl.setMinWidth(Region.USE_PREF_SIZE);
        fl.setMinWidth(Region.USE_PREF_SIZE);
        HBox bottom = new HBox(14, dl, fl, Ui.spacer(), actionButton(h));
        bottom.setAlignment(Pos.CENTER_LEFT);
        VBox body = new VBox(8, top, desc, bottom);
        body.getStyleClass().add("karte-inhalt");
        body.setMinWidth(0);
        VBox card = new VBox(cover, body);
        card.getStyleClass().add("inhalt-karte");
        cover.setOnMouseClicked(e -> openDetails(h));
        head.setOnMouseClicked(e -> openDetails(h));
        cover.getStyleClass().add("klickbar");
        head.getStyleClass().add("klickbar");
        Tooltip.install(cover, new Tooltip("Details anzeigen"));
        card.setMinWidth(cardW);
        card.setPrefWidth(cardW);
        card.setMaxWidth(cardW);
        return card;
    }

    private HBox row(ModBrowser.Hit h) {
        StackPane icon = iconCircle(h, 48);
        Label title = Ui.label(h.title(), "karte-titel");
        Label meta = Ui.label((h.loaders().isEmpty() ? "" : h.loaders() + "  ·  ") + (h.gameVersion().isEmpty() ? "" : h.gameVersion() + "  ·  ")
                + "von " + h.author() + "  ·  " + kurz(h.downloads()) + " Downloads", "klein");
        Label desc = Ui.label(h.description(), "karte-text");
        desc.setWrapText(true);
        VBox text = new VBox(2, title, meta, desc);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setOnMouseClicked(e -> openDetails(h));
        text.getStyleClass().add("klickbar");
        HBox r = new HBox(14, icon, text, actionButton(h));
        r.setAlignment(Pos.CENTER_LEFT);
        r.getStyleClass().add("listen-zeile");
        return r;
    }

    private StackPane iconCircle(ModBrowser.Hit h, double size) {
        ImageView iv = new ImageView(Ui.iconImage("cube", "active"));
        iv.setFitWidth(size);
        iv.setFitHeight(size);
        iv.setPreserveRatio(true);
        iv.setClip(new Circle(size / 2, size / 2, size / 2));
        ModSymbole.load(h.iconUrl(), iv::setImage);
        StackPane p = new StackPane(iv);
        p.getStyleClass().add("rund-symbol");
        p.setMinSize(size + 6, size + 6);
        p.setMaxSize(size + 6, size + 6);
        return p;
    }

    private Button actionButton(ModBrowser.Hit h) {
        Ziel z = ModBrowser.MODPACK.equals(art) ? null : ziel.getValue();
        Status s = aktionen.status(art, h, z);
        String a = art;
        Button b;
        switch (s) {
            case INSTALLIERT -> { b = Ui.button("Aktualisieren", "refresh", "sekundaer", "klein-knopf"); b.setOnAction(e -> aktionen.install(a, h, z)); }
            case WARTET -> { b = Ui.button("Wartet ...", "clock", "sekundaer", "klein-knopf"); b.setDisable(true); }
            case LAEUFT -> { b = Ui.button("Lädt ...", "download", "sekundaer", "klein-knopf"); b.setDisable(true); }
            default -> {
                b = Ui.button("Installieren", null, "primaer", "klein-knopf");
                b.setOnAction(e -> aktionen.install(a, h, z));
                if (!ModBrowser.MODPACK.equals(art) && z == null) b.setDisable(true);
            }
        }
        if (s == Status.INSTALLIERT && z != null) b.setTooltip(new Tooltip("Ist in " + z.title() + " installiert – neueste Version holen"));
        b.setAccessibleText(b.getText() + ": " + h.title());
        return b;
    }

    static String kurz(long n) {
        if (n >= 1_000_000) return String.format(Locale.GERMANY, "%.1f Mio.", n / 1_000_000.0);
        if (n >= 10_000) return String.format(Locale.GERMANY, "%.0f Tsd.", n / 1_000.0);
        return String.format(Locale.GERMANY, "%,d", n);
    }
}
