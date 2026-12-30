package blackspire.launcher.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Blackspire-Hausschrift im Launcher: derselbe Bild-Atlas wie in der Mod (blackspire_gross.png/.json,
 * erzeugt von Blackspire_Arcane/tools/modellgenerator/blackspire_schrift.ps1 - bei Aenderungen hierher kopieren).
 * Zeichenbreiten werden wie in Minecraft aus der letzten sichtbaren Spalte jeder Zelle bestimmt.
 * Zeichen ohne Glyphe (z. B. Gedankenstrich) fallen auf Segoe UI zurueck.
 */
public final class Hausschrift {
    private static Hausschrift instance;

    private final Image atlas;
    private final int cellW;
    private final int cellH;
    private final double spaceUnits;
    private final double unitPx;               // Atlas-Pixel je Schrifteinheit
    private final Map<Integer, int[]> glyphs = new HashMap<>(); // Codepunkt -> {x, y, breite}

    private Hausschrift() {
        atlas = new Image(Hausschrift.class.getResourceAsStream("/blackspire/launcher/schrift/blackspire_gross.png"));
        JsonObject json;
        try (InputStream in = Hausschrift.class.getResourceAsStream("/blackspire/launcher/schrift/blackspire_gross.json")) {
            json = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException("Hausschrift fehlt", e);
        }
        double space = 3;
        JsonObject bitmap = null;
        for (JsonElement p : json.getAsJsonArray("providers")) {
            JsonObject o = p.getAsJsonObject();
            String type = o.get("type").getAsString();
            if (type.equals("space")) space = o.getAsJsonObject("advances").get(" ").getAsDouble();
            if (type.equals("bitmap")) bitmap = o;
        }
        var rows = bitmap.getAsJsonArray("chars");
        int cols = rows.get(0).getAsString().codePointCount(0, rows.get(0).getAsString().length());
        cellW = (int) atlas.getWidth() / cols;
        cellH = (int) atlas.getHeight() / rows.size();
        unitPx = cellH / bitmap.get("height").getAsDouble();
        spaceUnits = space;
        PixelReader pr = atlas.getPixelReader();
        for (int r = 0; r < rows.size(); r++) {
            int[] cps = rows.get(r).getAsString().codePoints().toArray();
            for (int c = 0; c < cps.length; c++) {
                if (cps[c] == 0) continue;
                int x0 = c * cellW, y0 = r * cellH, w = 0;
                for (int x = cellW - 1; x >= 0 && w == 0; x--) {
                    for (int y = 0; y < cellH; y++) {
                        if (pr.getColor(x0 + x, y0 + y).getOpacity() > 0.02) { w = x + 1; break; }
                    }
                }
                glyphs.put(cps[c], new int[]{x0, y0, w});
            }
        }
    }

    public static synchronized Hausschrift get() {
        if (instance == null) instance = new Hausschrift();
        return instance;
    }

    /**
     * Zeichnet text als Canvas. height = Zeilenhoehe in Bildschirmpixeln.
     * Zeichenabstand 0,6 Einheiten (enger als in Minecraft, dort wirkt die Schrift leicht gesperrt).
     */
    public Canvas render(String text, double height, Color fallbackColor) {
        double scale = height / cellH;
        double gap = 0.6 * unitPx * scale;
        Font fallback = Font.font("Segoe UI", height * 0.62);
        double width = 0;
        int[] cps = text.codePoints().toArray();
        for (int cp : cps) width += advance(cp, scale, gap, fallback);
        Canvas canvas = new Canvas(Math.ceil(width), Math.ceil(height));
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setImageSmoothing(true);
        g.setFill(fallbackColor);
        g.setFont(fallback);
        double x = 0;
        for (int cp : cps) {
            int[] gl = glyphs.get(cp);
            if (cp == ' ') {
                // nur vorruecken
            } else if (gl != null && gl[2] > 0) {
                g.drawImage(atlas, gl[0], gl[1], gl[2], cellH, x, 0, gl[2] * scale, height);
            } else {
                g.fillText(new String(Character.toChars(cp)), x, height * 0.75);
            }
            x += advance(cp, scale, gap, fallback);
        }
        return canvas;
    }

    private double advance(int cp, double scale, double gap, Font fallback) {
        if (cp == ' ') return spaceUnits * unitPx * scale;
        int[] gl = glyphs.get(cp);
        if (gl != null && gl[2] > 0) return gl[2] * scale + gap;
        javafx.scene.text.Text t = new javafx.scene.text.Text(new String(Character.toChars(cp)));
        t.setFont(fallback);
        return t.getLayoutBounds().getWidth() + gap;
    }
}
