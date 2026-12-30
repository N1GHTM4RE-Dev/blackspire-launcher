package blackspire.launcher.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/** Downloads per HTTP mit SHA-1-Pruefung. Schon vorhandene, passende Dateien werden nicht neu geladen. */
public final class Http {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build();
    private static final String USER_AGENT = "BlackspireLauncher/" + LauncherInfo.VERSION
            + " (github.com/" + LauncherInfo.DOWNLOAD_REPO + ")"; // Modrinth verlangt eine erkennbare Kennung

    private Http() {}

    public static String getString(String url) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT).timeout(Duration.ofSeconds(60)).GET().build();
        try {
            HttpResponse<String> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " bei " + url);
            return res.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Abgebrochen: " + url, e);
        }
    }

    public static byte[] getBytes(String url) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT).timeout(Duration.ofSeconds(30)).GET().build();
        try {
            HttpResponse<byte[]> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " bei " + url);
            return res.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Abgebrochen: " + url, e);
        }
    }

    public static JsonElement getJson(String url) throws IOException {
        return JsonParser.parseString(getString(url));
    }

    /**
     * Laedt url nach target. Ist die Datei schon da und stimmt die Groesse (und, falls angegeben, SHA-1),
     * passiert nichts. Bis zu 3 Versuche.
     */
    public static void download(String url, Path target, String sha1, long size) throws IOException {
        if (isValid(target, sha1, size)) return;
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        if (url.startsWith("file:")) { // lokale Paketliste zum Testen
            Files.copy(Path.of(URI.create(url)), tmp, StandardCopyOption.REPLACE_EXISTING);
            if (sha1 != null && !sha1.equalsIgnoreCase(sha1(tmp))) {
                Files.delete(tmp);
                throw new IOException("Prüfsumme falsch: " + url);
            }
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        IOException last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .header("User-Agent", USER_AGENT).timeout(Duration.ofMinutes(5)).GET().build();
                HttpResponse<InputStream> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (res.statusCode() != 200) {
                    res.body().close();
                    throw new IOException("HTTP " + res.statusCode() + " bei " + url);
                }
                try (InputStream in = res.body()) {
                    Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                }
                if (sha1 != null && !sha1.equalsIgnoreCase(sha1(tmp))) {
                    throw new IOException("Prüfsumme falsch: " + url);
                }
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Abgebrochen: " + url, e);
            } catch (IOException e) {
                last = e;
            }
        }
        Files.deleteIfExists(tmp);
        throw last;
    }

    /** Schnelle Pruefung: Groesse immer, SHA-1 nur wenn keine Groesse bekannt ist oder fullCheck. */
    static boolean isValid(Path file, String sha1, long size) throws IOException {
        if (!Files.isRegularFile(file)) return false;
        if (size > 0) return Files.size(file) == size;
        if (sha1 != null) return sha1.equalsIgnoreCase(sha1(file));
        return true;
    }

    public static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
