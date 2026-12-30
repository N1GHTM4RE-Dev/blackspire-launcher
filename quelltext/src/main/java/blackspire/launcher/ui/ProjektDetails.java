package blackspire.launcher.ui;

import blackspire.launcher.core.ModBrowser;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Detailansicht eines Modrinth-Projekts (seit V4) – Modpack, Mod, Ressourcenpaket oder Shader:
 * Titelbild aus der Galerie, Kennzahlen, Beschreibung, Galerie, Versionen, Informationen und Links.
 * Alle Angaben kommen live von Modrinth ({@link ModBrowser#details}); Installieren nutzt denselben Knopf wie die Karte.
 */
final class ProjektDetails {
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);

    private ProjektDetails() { }

    /**
     * @param hit       Suchtreffer (fuer Sofort-Anzeige, bis die Details geladen sind)
     * @param action    liefert den aktuellen Installieren-/Status-Knopf
     * @param back      zurueck zur Liste
     * @param openUrl   Link im Browser oeffnen
     */
    static Node build(ModBrowser.Hit hit, Supplier<Button> action, Runnable back, Consumer<String> openUrl) {
        Button backBtn = Ui.button("Zurück zu Entdecken", "back", "link-knopf");
        backBtn.setOnAction(e -> back.run());
        backBtn.setMinHeight(34);
        backBtn.setMinWidth(230);

        // --- Titelbild mit Kopf
        StackPane hero = Ui.wideCover(Ui.image("assets/v4/discover-banner.jpg"), 300, 10, Pos.CENTER_RIGHT);
        ImageView heroImg = (ImageView) hero.getChildren().get(0);
        loadCover(heroImg, hit.galleryUrl().isEmpty() ? hit.iconUrl() : hit.galleryUrl(), hero);
        Region shade = new Region();
        shade.getStyleClass().add("banner-schatten");
        ImageView icon = new ImageView(Ui.iconImage("cube", "active"));
        icon.setFitWidth(104);
        icon.setFitHeight(104);
        icon.setClip(new javafx.scene.shape.Rectangle(104, 104) {{ setArcWidth(18); setArcHeight(18); }});
        ModSymbole.load(hit.iconUrl(), icon::setImage);
        StackPane iconBox = new StackPane(icon);
        iconBox.getStyleClass().add("details-symbol");
        Label title = Ui.label(hit.title(), "hero-titel");
        title.setWrapText(true);
        Label by = Ui.label("von " + hit.author(), "banner-text");
        Label desc = Ui.label(hit.description(), "banner-text");
        desc.setWrapText(true);
        desc.setMaxWidth(640);
        Button act = action.get();
        act.getStyleClass().remove("klein-knopf");
        act.getStyleClass().add("gross-knopf");
        HBox stats = new HBox(10, stat("download", EntdeckenSeite.kurz(hit.downloads()) + " Downloads"),
                stat("heart", EntdeckenSeite.kurz(hit.follows()) + " Folgen"));
        stats.setAlignment(Pos.CENTER_LEFT);
        HBox acts = new HBox(12, act);
        acts.setAlignment(Pos.CENTER_LEFT);
        VBox text = new VBox(6, title, by, desc, stats, acts);
        VBox.setMargin(acts, new Insets(8, 0, 0, 0));
        text.setMaxWidth(760);
        HBox head = new HBox(24, iconBox, text);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMaxWidth(Region.USE_PREF_SIZE);
        StackPane.setAlignment(head, Pos.CENTER_LEFT);
        StackPane.setMargin(head, new Insets(0, 0, 0, 40));
        hero.getChildren().addAll(shade, head);
        hero.getStyleClass().add("banner");

        // --- Inhalt (wird nach dem Laden gefuellt)
        VBox left = new VBox(16);
        HBox.setHgrow(left, Priority.ALWAYS);
        left.setMinWidth(0);
        VBox right = new VBox(16);
        right.setMinWidth(340);
        right.setPrefWidth(360);
        right.setMaxWidth(360);
        Label loading = Ui.label("Lade Details von Modrinth ...", "leer-hinweis");
        left.getChildren().add(loading);
        HBox cols = new HBox(18, left, right);

        VBox page = new VBox(14, hero, cols);
        ScrollPane sp = new ScrollPane(page);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("seiten-scroll");
        VBox.setVgrow(sp, Priority.ALWAYS);
        HBox backRow = new HBox(backBtn);
        backRow.setMinHeight(36);
        backRow.setAlignment(Pos.CENTER_LEFT);
        VBox root = new VBox(6, backRow, sp);
        VBox.setVgrow(root, Priority.ALWAYS);

        Thread t = new Thread(() -> {
            try {
                ModBrowser.Details d = ModBrowser.details(hit.slug());
                Platform.runLater(() -> fill(d, hit, left, right, heroImg, hero, stats, acts, openUrl));
            } catch (Exception ex) {
                Platform.runLater(() -> loading.setText("Details nicht erreichbar: " + ex.getMessage()));
            }
        }, "projekt-details");
        t.setDaemon(true);
        t.start();
        return root;
    }

    private static void fill(ModBrowser.Details d, ModBrowser.Hit hit, VBox left, VBox right, ImageView heroImg, StackPane hero,
                             HBox stats, HBox acts, Consumer<String> openUrl) {
        left.getChildren().clear();
        if (!d.gallery().isEmpty()) loadCover(heroImg, d.gallery().get(0).url(), hero);
        if (!d.updated().isEmpty()) stats.getChildren().add(stat("clock", "Aktualisiert " + datum(d.updated())));
        Button web = Ui.button("Auf Modrinth", "external", "sekundaer", "gross-knopf");
        web.setOnAction(e -> openUrl.accept(d.links().get("Modrinth")));
        acts.getChildren().add(web);

        // Beschreibung
        VBox body = new VBox(8);
        for (Node n : markdown(d.body())) body.getChildren().add(n);
        if (body.getChildren().isEmpty()) body.getChildren().add(Ui.label(d.description(), "dialog-text"));
        left.getChildren().add(Ui.panel(Ui.panelHead("info", "Beschreibung", "Text des Projekts auf Modrinth (Englisch möglich)"), body));

        // Galerie
        if (!d.gallery().isEmpty()) {
            FlowPane g = new FlowPane(12, 12);
            for (ModBrowser.Bild b : d.gallery().subList(0, Math.min(8, d.gallery().size()))) {
                StackPane th = Ui.cover(Ui.image("assets/v4/discover-banner.jpg"), 200, 112, 6);
                ImageView iv = (ImageView) th.getChildren().get(0);
                ModSymbole.load(b.url(), 400, img -> fit(iv, img, 200, 112));
                th.getStyleClass().add("klickbar");
                Button pick = new Button();
                pick.setGraphic(th);
                pick.getStyleClass().add("galerie-knopf");
                pick.setAccessibleText("Bild zeigen: " + b.title());
                pick.setOnAction(e -> loadCover(heroImg, b.url(), hero));
                if (!b.title().isEmpty()) pick.setTooltip(new javafx.scene.control.Tooltip(b.title()));
                g.getChildren().add(pick);
            }
            left.getChildren().add(Ui.panel(Ui.panelHead("eye", "Galerie", d.gallery().size() + " Bilder – Klick zeigt das Bild oben"), g));
        }

        // Informationen
        VBox info = new VBox(0);
        info.getChildren().add(infoRow("Kategorien", d.categories().isEmpty() ? "–" : String.join(", ", d.categories())));
        info.getChildren().add(infoRow("Loader", d.loaders().isEmpty() ? "–" : String.join(", ", d.loaders().stream().map(ProjektDetails::gross).toList())));
        info.getChildren().add(infoRow("Minecraft", versionen(d.gameVersions())));
        if (!d.license().isEmpty()) info.getChildren().add(infoRow("Lizenz", d.license()));
        if (!d.published().isEmpty()) info.getChildren().add(infoRow("Veröffentlicht", datum(d.published())));
        if (!d.updated().isEmpty()) info.getChildren().add(infoRow("Aktualisiert", datum(d.updated())));
        right.getChildren().add(Ui.panel(Ui.panelHead("list", "Informationen", null), info));

        // Versionen
        VBox vs = new VBox(0);
        for (ModBrowser.Version v : d.versions()) {
            Label n = Ui.label(v.number(), "zeilen-titel");
            n.setMinWidth(0);
            Label m = Ui.label(String.join(", ", v.loaders().stream().map(ProjektDetails::gross).toList()) + " · "
                    + versionen(v.gameVersions()) + " · " + datum(v.date()), "klein");
            m.setMinWidth(0);
            VBox tv = new VBox(0, n, m);
            tv.setMinWidth(0);
            HBox.setHgrow(tv, Priority.ALWAYS);
            Label type = Ui.chip("release".equals(v.type()) ? "Release" : "beta".equals(v.type()) ? "Beta" : "Alpha",
                    "release".equals(v.type()) ? "chip-ok" : "chip-tag");
            type.setMinWidth(Region.USE_PREF_SIZE);
            HBox row = new HBox(10, tv, type);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("tabelle-zeile");
            vs.getChildren().add(row);
        }
        if (vs.getChildren().isEmpty()) vs.getChildren().add(Ui.label("Keine Versionen.", "klein"));
        right.getChildren().add(Ui.panel(Ui.panelHead("layers", "Neueste Versionen", null), vs));

        // Links
        VBox links = new VBox(8);
        for (Map.Entry<String, String> l : d.links().entrySet()) {
            Button b = Ui.button(l.getKey(), "external", "sekundaer");
            b.setMaxWidth(Double.MAX_VALUE);
            b.setAlignment(Pos.CENTER_LEFT);
            b.setOnAction(e -> openUrl.accept(l.getValue()));
            links.getChildren().add(b);
        }
        right.getChildren().add(Ui.panel(Ui.panelHead("link", "Links", null), links));
    }

    private static void loadCover(ImageView iv, String url, StackPane box) {
        if (url == null || url.isEmpty()) return;
        ModSymbole.load(url, 1280, img -> fit(iv, img, box.getWidth() > 0 ? box.getWidth() : iv.getFitWidth(),
                box.getHeight() > 0 ? box.getHeight() : iv.getFitHeight()));
    }

    /** Bild so zuschneiden, dass es die Flaeche fuellt (wie CSS cover). */
    private static void fit(ImageView iv, javafx.scene.image.Image img, double w, double h) {
        iv.setImage(img);
        if (w <= 0 || h <= 0) return;
        double r = Math.max(w / img.getWidth(), h / img.getHeight());
        double vw = w / r, vh = h / r;
        iv.setViewport(new javafx.geometry.Rectangle2D((img.getWidth() - vw) / 2, (img.getHeight() - vh) / 2, vw, vh));
    }

    private static Node stat(String icon, String text) {
        Label l = Ui.label(text, "chip-wert-gross");
        l.setGraphic(Ui.icon(icon, "active", 18));
        l.getStyleClass().add("info-chip");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    private static Node infoRow(String key, String value) {
        Label k = Ui.label(key, "kachel-label");
        k.setMinWidth(120);
        Label v = Ui.label(value, "wert");
        v.setWrapText(true);
        v.setMinWidth(0);
        HBox.setHgrow(v, Priority.ALWAYS);
        HBox h = new HBox(10, k, v);
        h.setAlignment(Pos.TOP_LEFT);
        h.getStyleClass().add("tabelle-zeile");
        return h;
    }

    private static String gross(String s) {
        return switch (s) {
            case "neoforge" -> "NeoForge";
            case "optifine" -> "OptiFine";
            default -> s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
        };
    }

    /** "1.16.5 – 1.21.4" statt einer langen Liste (Snapshots weggelassen). */
    private static String versionen(List<String> v) {
        List<String> rel = v.stream().filter(x -> x.matches("\\d+(\\.\\d+)+")).toList();
        if (rel.isEmpty()) return v.isEmpty() ? "–" : String.join(", ", v);
        if (rel.size() <= 3) return String.join(", ", rel);
        return rel.get(0) + " – " + rel.get(rel.size() - 1) + " (" + rel.size() + " Versionen)";
    }

    private static String datum(String iso) {
        try {
            return DATUM.format(Instant.parse(iso).atZone(ZoneId.systemDefault()));
        } catch (Exception e) {
            return iso.length() >= 10 ? iso.substring(0, 10) : iso;
        }
    }

    /**
     * Sehr einfache Markdown-Darstellung: Ueberschriften, Absaetze, Aufzaehlungen. Bilder, HTML und Tabellen
     * werden weggelassen, Links zeigen nur ihren Text. Laenge begrenzt.
     */
    static List<Node> markdown(String md) {
        List<Node> out = new java.util.ArrayList<>();
        if (md == null || md.isBlank()) return out;
        String s = md.replaceAll("(?s)<!--.*?-->", "")
                .replaceAll("(?s)<(details|summary|table|style|script)[^>]*>.*?</\\1>", "")
                .replaceAll("!\\[[^]]*]\\([^)]*\\)", "")
                .replaceAll("\\[!\\[[^]]*]\\([^)]*\\)]\\([^)]*\\)", "")
                .replaceAll("\\[([^]]*)]\\([^)]*\\)", "$1")
                .replaceAll("\\[([^]]+)]\\[[^]]*]", "$1")
                .replaceAll("(?m)^\\s*\\[[^]]+]:\\s*\\S+.*$", "")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&amp;", "&");
        StringBuilder para = new StringBuilder();
        int chars = 0;
        for (String raw : s.split("\\R")) {
            String line = raw.strip();
            if (chars > 4000) break;
            if (line.isEmpty() || line.matches("[-*_=|: ]{3,}")) {
                flush(out, para);
                continue;
            }
            if (line.startsWith("|")) continue;
            line = line.replaceAll("\\*\\*|__|`", "").replaceAll("(?<!\\w)[*_](\\S[^*_]*)[*_](?!\\w)", "$1");
            chars += line.length();
            if (line.startsWith("#")) {
                flush(out, para);
                String h = line.replaceAll("^#+\\s*", "");
                if (!h.isBlank()) out.add(Ui.label(h, "details-ueberschrift"));
            } else if (line.matches("^([-*+]|\\d+\\.)\\s+.*")) {
                flush(out, para);
                Label l = Ui.label("•  " + line.replaceAll("^([-*+]|\\d+\\.)\\s+", ""), "dialog-text");
                l.setWrapText(true);
                l.setPadding(new Insets(0, 0, 0, 10));
                out.add(l);
            } else {
                if (para.length() > 0) para.append(' ');
                para.append(line.replaceAll("^>\\s*", ""));
            }
        }
        flush(out, para);
        return out;
    }

    private static void flush(List<Node> out, StringBuilder para) {
        if (para.length() == 0) return;
        Label l = Ui.label(para.toString(), "dialog-text");
        l.setWrapText(true);
        out.add(l);
        para.setLength(0);
    }
}
