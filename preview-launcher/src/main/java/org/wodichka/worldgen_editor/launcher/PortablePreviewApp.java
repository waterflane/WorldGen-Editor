package org.wodichka.worldgen_editor.launcher;

import com.google.gson.*;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Standalone Windows portable desktop launcher for WorldGen Editor Preview.
 * Opens the user's default browser and provides a compact dark controller window + system tray icon.
 */
public final class PortablePreviewApp {
    private static final int DEFAULT_PORT = 8765;
    private static final Color BG_DARK = new Color(0x18, 0x1A, 0x1F);
    private static final Color CARD_BG = new Color(0x22, 0x25, 0x2C);
    private static final Color TEXT_MAIN = new Color(0xF0, 0xF2, 0xF5);
    private static final Color TEXT_MUTED = new Color(0x9A, 0xA1, 0xAD);
    private static final Color ACCENT = new Color(0xD4, 0x9B, 0x54);
    private static final Color ACCENT_TEXT = new Color(0x18, 0x16, 0x12);
    private static final Color BTN_BG = new Color(0x2F, 0x34, 0x3E);
    private static final Color BORDER_COLOR = new Color(0x34, 0x39, 0x44);

    private final PreviewRouter router;
    private final String url;
    private final JFrame frame;
    private final JLabel statusLabel;
    private final JProgressBar progressBar;
    private TrayIcon trayIcon;
    private final AtomicBoolean trayHintShown = new AtomicBoolean(false);
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    private PortablePreviewApp(PreviewRouter router, int port, BufferedImage iconImage) {
        this.router = router;
        this.url = "http://127.0.0.1:" + port + "/";

        frame = new JFrame("WorldGen Editor Preview 0.4.0");
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.setResizable(false);
        frame.setSize(456, 224);
        frame.getContentPane().setBackground(BG_DARK);
        frame.setLayout(new BorderLayout());
        if (iconImage != null) {
            frame.setIconImages(buildIconSet(iconImage));
        }
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(BG_DARK);
        root.setBorder(new EmptyBorder(16, 18, 16, 18));

        // Header card
        JPanel card = new JPanel(new BorderLayout(12, 6));
        card.setBackground(CARD_BG);
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER_COLOR, 1),
            new EmptyBorder(12, 14, 12, 14)
        ));

        JPanel headerRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        headerRow.setOpaque(false);
        JLabel title = new JLabel("WorldGen Editor Preview");
        title.setForeground(TEXT_MAIN);
        title.setFont(new Font("Segoe UI", Font.BOLD, 15));
        JLabel badge = new JLabel("  0.4.0");
        badge.setForeground(ACCENT);
        badge.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        headerRow.add(title);
        headerRow.add(badge);

        JLabel urlLabel = new JLabel("Local server: " + url);
        urlLabel.setForeground(TEXT_MUTED);
        urlLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        statusLabel = new JLabel("Ready — Map editor running in browser");
        statusLabel.setForeground(TEXT_MAIN);
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        progressBar = new JProgressBar(0, 100);
        progressBar.setVisible(false);
        progressBar.setPreferredSize(new Dimension(380, 12));
        progressBar.setForeground(ACCENT);
        progressBar.setBackground(BG_DARK);
        progressBar.setBorderPainted(false);

        JPanel textStack = new JPanel();
        textStack.setOpaque(false);
        textStack.setLayout(new BoxLayout(textStack, BoxLayout.Y_AXIS));
        textStack.add(headerRow);
        textStack.add(Box.createVerticalStrut(3));
        textStack.add(urlLabel);
        textStack.add(Box.createVerticalStrut(8));
        textStack.add(statusLabel);
        textStack.add(Box.createVerticalStrut(6));
        textStack.add(progressBar);

        card.add(textStack, BorderLayout.CENTER);
        root.add(card, BorderLayout.CENTER);

        // Button bar
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);

        JButton openBtn = makeButton("Open in Browser", ACCENT, ACCENT_TEXT, true);
        openBtn.addActionListener(e -> openBrowser(url));
        buttons.add(openBtn);

        if (SystemTray.isSupported()) {
            JButton hideBtn = makeButton("Hide to Tray", BTN_BG, TEXT_MAIN, false);
            hideBtn.addActionListener(e -> hideToTray());
            buttons.add(hideBtn);
            setupTray(iconImage);
        }

        JButton stopBtn = makeButton("Stop & Exit", BTN_BG, TEXT_MAIN, false);
        stopBtn.addActionListener(e -> shutdown());
        buttons.add(stopBtn);

        root.add(buttons, BorderLayout.SOUTH);
        frame.add(root, BorderLayout.CENTER);
        frame.setLocationRelativeTo(null);
    }

    private static JButton makeButton(String text, Color bg, Color fg, boolean bold) {
        JButton b = new JButton(text);
        b.setFocusPainted(false);
        b.setBorderPainted(false);
        b.setOpaque(true);
        b.setBackground(bg);
        b.setForeground(fg);
        b.setFont(new Font("Segoe UI", bold ? Font.BOLD : Font.PLAIN, 12));
        b.setBorder(new EmptyBorder(7, 14, 7, 14));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private static List<Image> buildIconSet(BufferedImage src) {
        List<Image> list = new ArrayList<>();
        for (int size : new int[]{16, 24, 32, 48, 64, 128}) {
            BufferedImage scaled = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, size, size, null);
            g.dispose();
            list.add(scaled);
        }
        return list;
    }

    private void setupTray(BufferedImage iconImage) {
        try {
            Image img = iconImage != null ? iconImage : new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            PopupMenu menu = new PopupMenu();
            MenuItem openItem = new MenuItem("Open in Browser");
            openItem.addActionListener(e -> openBrowser(url));
            MenuItem showItem = new MenuItem("Show Controller");
            showItem.addActionListener(e -> showWindow());
            MenuItem exitItem = new MenuItem("Stop & Exit");
            exitItem.addActionListener(e -> shutdown());
            menu.add(openItem);
            menu.add(showItem);
            menu.addSeparator();
            menu.add(exitItem);

            trayIcon = new TrayIcon(img, "WorldGen Editor Preview — " + url, menu);
            trayIcon.setImageAutoSize(true);
            trayIcon.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() >= 2) {
                        showWindow();
                    }
                }
            });
            SystemTray.getSystemTray().add(trayIcon);
        } catch (Throwable ignored) {
            trayIcon = null;
        }
    }

    private void showWindow() {
        SwingUtilities.invokeLater(() -> {
            frame.setVisible(true);
            frame.setExtendedState(Frame.NORMAL);
            frame.toFront();
            frame.requestFocus();
        });
    }

    private void hideToTray() {
        frame.setVisible(false);
        if (trayIcon != null && trayHintShown.compareAndSet(false, true)) {
            trayIcon.displayMessage(
                "WorldGen Editor Preview",
                "Still running in the system tray at " + url,
                TrayIcon.MessageType.INFO
            );
        }
    }

    private void updateStatus(String text, int progress) {
        SwingUtilities.invokeLater(() -> {
            statusLabel.setText(text);
            if (trayIcon != null) {
                trayIcon.setToolTip("WorldGen Editor Preview — " + text);
            }
            if (progress < 0) {
                progressBar.setIndeterminate(true);
                progressBar.setVisible(true);
            } else if (progress >= 100) {
                progressBar.setIndeterminate(false);
                progressBar.setValue(100);
                progressBar.setVisible(false);
            } else if (progress == 0) {
                progressBar.setIndeterminate(false);
                progressBar.setVisible(false);
            } else {
                progressBar.setIndeterminate(false);
                progressBar.setValue(progress);
                progressBar.setVisible(true);
            }
        });
    }

    private void shutdown() {
        if (!shuttingDown.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                if (trayIcon != null) {
                    try { SystemTray.getSystemTray().remove(trayIcon); } catch (Throwable ignored) {}
                }
                router.close();
            } finally {
                System.exit(0);
            }
        }, "wge-shutdown").start();
    }

    private static void openBrowser(String targetUrl) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(targetUrl));
                return;
            }
        } catch (Throwable ignored) {}
        try {
            new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", targetUrl).start();
        } catch (IOException ignored) {}
    }

    private static Path resolveAppDir() throws Exception {
        String override = System.getProperty("wge.portable.appDir");
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath().normalize();
        }
        URI loc = PortablePreviewApp.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        Path jar = Path.of(loc).toAbsolutePath().normalize();
        return Files.isDirectory(jar) ? jar : jar.getParent();
    }

    private static Path resolveCacheDir(Path appDir) {
        String override = System.getProperty("wge.preview.cacheDir");
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath().normalize();
        }
        Path preferred = appDir.getParent() != null ? appDir.getParent().resolve("cache") : appDir.resolve("cache");
        try {
            Files.createDirectories(preferred);
            Path probe = preferred.resolve(".write-probe");
            Files.writeString(probe, "ok", StandardCharsets.UTF_8);
            Files.deleteIfExists(probe);
            return preferred;
        } catch (Throwable ignored) {
            String localAppData = System.getenv("LOCALAPPDATA");
            Path fallback = (localAppData != null && !localAppData.isBlank())
                ? Path.of(localAppData, "WorldGenEditorPreview", "cache")
                : Path.of(System.getProperty("user.home"), ".worldgen-editor-preview", "cache");
            try { Files.createDirectories(fallback); } catch (IOException ignored2) {}
            return fallback;
        }
    }

    private static boolean isExistingPreviewRunning(int port) {
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(700)).build();
            HttpRequest r = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/info"))
                .timeout(Duration.ofMillis(1000)).GET().build();
            HttpResponse<String> res = c.send(r, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) return false;
            JsonObject obj = JsonParser.parseString(res.body()).getAsJsonObject();
            return obj.has("protocol") && obj.get("protocol").getAsInt() == 4;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void runSmokeTest(Path siteDir, Path manifest, Path cacheDir) throws Exception {
        System.out.println("[SMOKE] appSite=" + siteDir);
        System.out.println("[SMOKE] manifest=" + manifest);
        System.out.println("[SMOKE] cache=" + cacheDir);
        try (PreviewRouter router = new PreviewRouter(siteDir, manifest, cacheDir,
            (msg, pct) -> System.out.println("[SMOKE] " + pct + "% " + msg))) {
            int port = router.startServer(0);
            String base = "http://127.0.0.1:" + port + "/api/";
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

            JsonObject info = getJson(http, base + "info");
            if (info.get("protocol").getAsInt() != 4) throw new IllegalStateException("Expected protocol 4");
            System.out.println("[SMOKE] /api/info OK: " + info.get("targets"));

            for (String target : List.of("neoforge-1.21.1", "forge-1.20.1")) {
                JsonObject metaCatalog = getJson(http, base + "catalog?profile=vanilla&target=" + target);
                if (!metaCatalog.has("biomes") || metaCatalog.getAsJsonArray("biomes").size() < 40) {
                    throw new IllegalStateException("Invalid cached metadata catalog for " + target);
                }
                System.out.println("[SMOKE] metadata catalog OK for " + target + " (" + metaCatalog.getAsJsonArray("biomes").size() + " biomes)");

                JsonObject liveCatalog = getJson(http, base + "catalog?profile=vanilla&live=true&target=" + target);
                String resources = liveCatalog.get("resources").getAsString();
                System.out.println("[SMOKE] live catalog OK for " + target + " resources=" + resources.substring(0, Math.min(28, resources.length())) + "...");

                JsonObject sessionReq = new JsonObject();
                sessionReq.addProperty("target", target);
                sessionReq.addProperty("profile", "vanilla");
                sessionReq.addProperty("world_preset", "minecraft:normal");
                sessionReq.addProperty("seed", "6");
                sessionReq.addProperty("generation_version", 5);
                sessionReq.addProperty("coast_revision", 3);
                sessionReq.addProperty("expected_resources", resources);
                JsonObject cfg = JsonParser.parseString(
                    "{\"enabled\":true,\"generation_version\":5,\"ocean_temperature\":\"cold\",\"entries\":[{\"type\":\"island\",\"name\":\"Smoke\",\"x\":0,\"z\":0,\"radius\":256}]}"
                ).getAsJsonObject();
                sessionReq.add("config", cfg);

                JsonObject session = postJson(http, base + "session", sessionReq);
                String sessionId = session.get("session").getAsString();

                JsonObject tileReq = new JsonObject();
                tileReq.addProperty("target", target);
                tileReq.addProperty("session", sessionId);
                tileReq.addProperty("client", "smoke");
                tileReq.addProperty("request", 1);
                tileReq.addProperty("x", -128);
                tileReq.addProperty("z", -128);
                tileReq.addProperty("size", 8);
                tileReq.addProperty("step", 32);
                tileReq.addProperty("height_mode", "surface");
                tileReq.addProperty("include_heights", true);

                JsonObject tile = postJson(http, base + "tile", tileReq);
                if (tile.getAsJsonArray("biomes").size() != 64 || tile.getAsJsonArray("heights").size() != 64) {
                    throw new IllegalStateException("Unexpected tile size for " + target);
                }
                System.out.println("[SMOKE] 8x8 surface tile OK for " + target + " palette=" + tile.getAsJsonArray("palette"));
            }
        }
        System.out.println("PORTABLE SMOKE TEST PASSED");
    }

    private static JsonObject getJson(HttpClient http, String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(300)).GET().build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) throw new IOException("GET " + url + " -> HTTP " + res.statusCode() + ": " + res.body());
        return JsonParser.parseString(res.body()).getAsJsonObject();
    }

    private static JsonObject postJson(HttpClient http, String url, JsonObject body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(180))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) throw new IOException("POST " + url + " -> HTTP " + res.statusCode() + ": " + res.body());
        return JsonParser.parseString(res.body()).getAsJsonObject();
    }

    public static void main(String[] args) throws Exception {
        Path appDir = resolveAppDir();
        Path siteDir = appDir.resolve("site");
        Path manifest = appDir.resolve("portable-targets.json");
        Path cacheDir = resolveCacheDir(appDir);

        if (Arrays.asList(args).contains("--smoke-test")) {
            try {
                runSmokeTest(siteDir, manifest, cacheDir);
                System.exit(0);
            } catch (Throwable error) {
                error.printStackTrace(System.err);
                System.exit(1);
            }
            return;
        }

        if (isExistingPreviewRunning(DEFAULT_PORT)) {
            openBrowser("http://127.0.0.1:" + DEFAULT_PORT + "/");
            return;
        }

        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Throwable ignored) {}

        BufferedImage icon = null;
        try {
            Path iconPath = siteDir.resolve("worldgen_editor_icon.png");
            if (Files.isRegularFile(iconPath)) icon = ImageIO.read(iconPath.toFile());
        } catch (Throwable ignored) {}

        final PortablePreviewApp[] holder = new PortablePreviewApp[1];
        PreviewRouter router = new PreviewRouter(siteDir, manifest, cacheDir, (text, pct) -> {
            PortablePreviewApp app = holder[0];
            if (app != null) app.updateStatus(text, pct);
        });

        int port;
        try {
            port = router.startServer(DEFAULT_PORT);
        } catch (IOException busy) {
            port = router.startServer(0);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(router::close));

        int finalPort = port;
        BufferedImage finalIcon = icon;
        SwingUtilities.invokeAndWait(() -> {
            PortablePreviewApp app = new PortablePreviewApp(router, finalPort, finalIcon);
            holder[0] = app;
            app.frame.setVisible(true);
        });
        openBrowser("http://127.0.0.1:" + finalPort + "/");
    }
}
