package com.example.support;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Captures failure screenshots for all test types into a single project directory:
 * real browser PNGs when a WebDriver session is active, and readable rendered PNG
 * diagnostic cards for API, unit, and non-browser failures.
 */
public final class FailureScreenshots {
    private static final Logger LOGGER = Logger.getLogger("failure-screenshots");
    private static final ExtensionContext.Namespace STORE_NAMESPACE =
            ExtensionContext.Namespace.create(FailureScreenshots.class);
    private static final DateTimeFormatter FILE_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final DateTimeFormatter DISPLAY_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS XXX");
    private static final AtomicInteger SEQUENCE = new AtomicInteger(0);

    private static final int IMAGE_WIDTH = 1280;
    private static final int PADDING_X = 36;
    private static final int HEADER_HEIGHT = 86;
    private static final int MAX_STACK_LINES = 28;
    private static final int MAX_MESSAGE_LINES = 14;

    private FailureScreenshots() {
    }

    public static Path directory() {
        String configured = ApiConfig.setting("failure.screenshots.dir", "FAILURE_SCREENSHOTS_DIR", "");
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured.trim());
        }
        return Path.of("artifacts", "failure-screenshots");
    }

    public static Path captureForJunit(
            ExtensionContext context,
            String phase,
            Throwable cause,
            WebDriver driver
    ) {
        String key = "captured:" + context.getUniqueId() + ":" + System.identityHashCode(cause);
        ExtensionContext.Store store = context.getStore(STORE_NAMESPACE);
        if (Boolean.TRUE.equals(store.get(key, Boolean.class))) {
            return null;
        }
        store.put(key, Boolean.TRUE);

        String fileLabel = buildJunitFileLabel(context, phase);
        String displayTitle = buildJunitDisplayTitle(context, phase);
        String status = deriveStatus(phase, cause);
        return capture(fileLabel, displayTitle, status, cause, driver);
    }

    public static Path captureBrowserOrCard(
            String fileLabel,
            String displayTitle,
            String status,
            Throwable cause,
            WebDriver driver
    ) {
        return capture(fileLabel, displayTitle, status, cause, driver);
    }

    public static Path captureBrowser(String testName, WebDriver driver) throws IOException {
        if (!(driver instanceof TakesScreenshot screenshotTaker)) {
            throw new IllegalStateException("Active WebDriver does not implement TakesScreenshot");
        }
        Path target = allocatePath(testName);
        byte[] pngBytes = screenshotTaker.getScreenshotAs(OutputType.BYTES);
        Files.write(target, pngBytes);
        LOGGER.log(Level.SEVERE, "Failure browser screenshot saved: {0}", target);
        return target;
    }

    public static Path captureFailureCard(
            String fileLabel,
            String displayTitle,
            String status,
            Throwable cause,
            String contextNote
    ) throws IOException {
        Path target = allocatePath(fileLabel);
        BufferedImage image = renderCard(displayTitle, status, cause, contextNote);
        ImageIO.write(image, "png", target.toFile());
        LOGGER.log(Level.SEVERE, "Failure diagnostic PNG saved: {0}", target);
        return target;
    }

    private static Path capture(
            String fileLabel,
            String displayTitle,
            String status,
            Throwable cause,
            WebDriver driver
    ) {
        String fallbackNote = "No active browser session (API / non-browser test failure)";
        if (driver != null) {
            try {
                return captureBrowser(fileLabel, driver);
            } catch (Throwable browserError) {
                LOGGER.log(Level.WARNING,
                        "Browser screenshot failed ({0}), falling back to diagnostic PNG",
                        browserError.toString());
                fallbackNote = "Browser screenshot capture failed ("
                        + browserError.getClass().getSimpleName() + ": "
                        + safeMessage(browserError) + "); rendered diagnostic card instead";
            }
        }
        try {
            return captureFailureCard(fileLabel, displayTitle, status, cause, fallbackNote);
        } catch (IOException ioError) {
            LOGGER.log(Level.WARNING, "Failed to write failure PNG for " + displayTitle, ioError);
            return null;
        }
    }

    private static synchronized Path allocatePath(String rawName) throws IOException {
        Path dir = directory();
        Files.createDirectories(dir);
        String safe = sanitize(rawName);
        if (safe.length() > 110) {
            safe = safe.substring(0, 110);
        }
        String timestamp = OffsetDateTime.now().format(FILE_TIMESTAMP);
        Path candidate = dir.resolve(safe + "-" + timestamp + ".png");
        if (!Files.exists(candidate)) {
            return candidate;
        }
        int seq = SEQUENCE.incrementAndGet();
        return dir.resolve(safe + "-" + timestamp + "-" + seq + ".png");
    }

    private static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown-test";
        }
        String cleaned = raw.replaceAll("[^A-Za-z0-9._-]+", "_")
                .replaceAll("^_+|_+$", "");
        return cleaned.isEmpty() ? "unknown-test" : cleaned;
    }

    private static String buildJunitFileLabel(ExtensionContext context, String phase) {
        String className = context.getTestClass()
                .map(Class::getSimpleName)
                .filter(s -> !s.isBlank())
                .orElse("UnknownClass");
        if (context.getTestMethod().isPresent()) {
            String methodName = context.getTestMethod().get().getName();
            String display = context.getDisplayName();
            if (display != null && !display.equals(methodName + "()") && !display.equals(methodName)) {
                return className + "-" + methodName + "-" + display;
            }
            return className + "-" + methodName;
        }
        return className + "-" + (phase == null || phase.isBlank() ? "lifecycle" : phase);
    }

    private static String buildJunitDisplayTitle(ExtensionContext context, String phase) {
        String fqClass = context.getTestClass()
                .map(Class::getName)
                .orElse("UnknownClass");
        if (context.getTestMethod().isPresent()) {
            String method = context.getTestMethod().get().getName();
            String display = context.getDisplayName();
            if (display != null && !display.equals(method + "()") && !display.equals(method)) {
                return fqClass + "#" + method + " [" + display + "]";
            }
            return fqClass + "#" + method + "()";
        }
        return fqClass + " [" + phase + "]";
    }

    private static String deriveStatus(String phase, Throwable cause) {
        String kind = (cause instanceof AssertionError) ? "FAILED" : "ERROR";
        if (phase != null && !phase.isBlank() && !"TEST".equalsIgnoreCase(phase)) {
            return kind + " (" + phase + ")";
        }
        return kind;
    }

    private static BufferedImage renderCard(
            String displayTitle,
            String status,
            Throwable cause,
            String contextNote
    ) {
        OffsetDateTime now = OffsetDateTime.now();
        String formattedTime = now.format(DISPLAY_TIMESTAMP);
        String threadName = Thread.currentThread().getName();
        String exceptionType = cause != null ? cause.getClass().getName() : "UnknownFailure";
        String exceptionMessage = cause != null ? safeMessage(cause) : "No exception message";

        Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, 24);
        Font badgeFont = new Font(Font.SANS_SERIF, Font.BOLD, 15);
        Font labelFont = new Font(Font.SANS_SERIF, Font.BOLD, 15);
        Font valueFont = new Font(Font.SANS_SERIF, Font.PLAIN, 15);
        Font errorTitleFont = new Font(Font.SANS_SERIF, Font.BOLD, 16);
        Font monoFont = new Font(Font.MONOSPACED, Font.PLAIN, 13);

        BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D measureG = scratch.createGraphics();
        FontMetrics valueMetrics = measureG.getFontMetrics(valueFont);
        FontMetrics errorMetrics = measureG.getFontMetrics(errorTitleFont);
        FontMetrics monoMetrics = measureG.getFontMetrics(monoFont);

        int innerWidth = IMAGE_WIDTH - 2 * PADDING_X - 36;
        List<String> testLines = wrapText(displayTitle, valueMetrics, innerWidth - 110, 3);
        List<String> contextLines = wrapText(contextNote, valueMetrics, innerWidth - 110, 2);
        List<String> errorHeaderLines = wrapText(exceptionType, errorMetrics, innerWidth, 2);
        List<String> messageLines = wrapText(exceptionMessage, valueMetrics, innerWidth, MAX_MESSAGE_LINES);
        List<String> stackLines = formatStackTrace(cause, monoMetrics, innerWidth, MAX_STACK_LINES);
        measureG.dispose();

        int metaHeight = 24
                + (testLines.size() * 22)
                + 28
                + 28
                + 28
                + (contextLines.size() * 22)
                + 16;

        int errorBoxHeight = 28
                + (errorHeaderLines.size() * 22)
                + 8
                + (messageLines.size() * 22)
                + 20;

        int stackBoxHeight = 38 + (stackLines.size() * 19) + 20;

        int totalHeight = HEADER_HEIGHT + 24 + metaHeight + 18 + errorBoxHeight + 18 + stackBoxHeight + 28;
        totalHeight = Math.max(640, Math.min(2200, totalHeight));

        BufferedImage image = new BufferedImage(IMAGE_WIDTH, totalHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Page background
        g.setColor(new Color(241, 245, 249));
        g.fillRect(0, 0, IMAGE_WIDTH, totalHeight);

        // Header banner
        g.setColor(new Color(153, 27, 27));
        g.fillRect(0, 0, IMAGE_WIDTH, HEADER_HEIGHT);
        g.setColor(new Color(127, 29, 29));
        g.fillRect(0, HEADER_HEIGHT - 4, IMAGE_WIDTH, 4);

        g.setColor(Color.WHITE);
        g.setFont(titleFont);
        g.drawString("TEST FAILURE DIAGNOSTIC", PADDING_X, 42);

        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        g.setColor(new Color(254, 226, 226));
        g.drawString("Captured at " + formattedTime, PADDING_X, 66);

        // Status pill on right of header
        g.setFont(badgeFont);
        FontMetrics badgeMetrics = g.getFontMetrics();
        String badgeText = status.toUpperCase(Locale.ROOT);
        int badgeWidth = badgeMetrics.stringWidth(badgeText) + 28;
        int badgeX = IMAGE_WIDTH - PADDING_X - badgeWidth;
        g.setColor(new Color(220, 38, 38));
        g.fillRoundRect(badgeX, 24, badgeWidth, 34, 10, 10);
        g.setColor(new Color(254, 202, 202));
        g.drawRoundRect(badgeX, 24, badgeWidth, 34, 10, 10);
        g.setColor(Color.WHITE);
        g.drawString(badgeText, badgeX + 14, 46);

        int y = HEADER_HEIGHT + 24;
        int cardWidth = IMAGE_WIDTH - 2 * PADDING_X;

        // Metadata card
        g.setColor(Color.WHITE);
        g.fillRoundRect(PADDING_X, y, cardWidth, metaHeight, 10, 10);
        g.setColor(new Color(203, 213, 225));
        g.drawRoundRect(PADDING_X, y, cardWidth, metaHeight, 10, 10);

        int labelX = PADDING_X + 18;
        int valX = PADDING_X + 130;
        int curY = y + 30;

        drawMetaMultiline(g, labelFont, valueFont, "Test:", testLines, labelX, valX, curY);
        curY += testLines.size() * 22 + 6;
        drawMetaRow(g, labelFont, valueFont, "Status:", status, labelX, valX, curY);
        curY += 28;
        drawMetaRow(g, labelFont, valueFont, "Timestamp:", formattedTime, labelX, valX, curY);
        curY += 28;
        drawMetaRow(g, labelFont, valueFont, "Thread:", threadName, labelX, valX, curY);
        curY += 28;
        drawMetaMultiline(g, labelFont, valueFont, "Mode:", contextLines, labelX, valX, curY);

        y += metaHeight + 18;

        // Failure message box
        g.setColor(new Color(254, 242, 242));
        g.fillRoundRect(PADDING_X, y, cardWidth, errorBoxHeight, 10, 10);
        g.setColor(new Color(252, 165, 165));
        g.drawRoundRect(PADDING_X, y, cardWidth, errorBoxHeight, 10, 10);

        curY = y + 28;
        g.setFont(errorTitleFont);
        g.setColor(new Color(153, 27, 27));
        for (String line : errorHeaderLines) {
            g.drawString(line, labelX, curY);
            curY += 22;
        }
        curY += 6;
        g.setFont(valueFont);
        g.setColor(new Color(30, 41, 59));
        for (String line : messageLines) {
            g.drawString(line, labelX, curY);
            curY += 22;
        }

        y += errorBoxHeight + 18;

        // Stack trace dark panel
        int remainingHeight = Math.max(120, totalHeight - y - 24);
        g.setColor(new Color(15, 23, 42));
        g.fillRoundRect(PADDING_X, y, cardWidth, remainingHeight, 10, 10);
        g.setColor(new Color(51, 65, 85));
        g.drawRoundRect(PADDING_X, y, cardWidth, remainingHeight, 10, 10);

        g.setFont(labelFont);
        g.setColor(new Color(148, 163, 184));
        g.drawString("Failure Details & Stack Trace", labelX, y + 26);

        g.setFont(monoFont);
        curY = y + 50;
        for (String line : stackLines) {
            if (curY > y + remainingHeight - 14) {
                break;
            }
            if (line.startsWith("Caused by:") || line.startsWith("Suppressed:")) {
                g.setColor(new Color(252, 165, 165));
            } else if (line.contains("com.example.")) {
                g.setColor(new Color(147, 197, 253));
            } else {
                g.setColor(new Color(226, 232, 240));
            }
            g.drawString(line, labelX, curY);
            curY += 19;
        }

        g.dispose();
        return image;
    }

    private static void drawMetaRow(
            Graphics2D g,
            Font labelFont,
            Font valueFont,
            String label,
            String value,
            int labelX,
            int valX,
            int y
    ) {
        g.setFont(labelFont);
        g.setColor(new Color(71, 85, 105));
        g.drawString(label, labelX, y);
        g.setFont(valueFont);
        g.setColor(new Color(15, 23, 42));
        g.drawString(value == null ? "" : value, valX, y);
    }

    private static void drawMetaMultiline(
            Graphics2D g,
            Font labelFont,
            Font valueFont,
            String label,
            List<String> lines,
            int labelX,
            int valX,
            int y
    ) {
        g.setFont(labelFont);
        g.setColor(new Color(71, 85, 105));
        g.drawString(label, labelX, y);
        g.setFont(valueFont);
        g.setColor(new Color(15, 23, 42));
        int curY = y;
        for (String line : lines) {
            g.drawString(line, valX, curY);
            curY += 22;
        }
    }

    private static String safeMessage(Throwable throwable) {
        if (throwable == null) {
            return "";
        }
        String msg = throwable.getMessage();
        if (msg == null || msg.isBlank()) {
            return throwable.getClass().getSimpleName() + " (no message)";
        }
        return msg.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static List<String> formatStackTrace(
            Throwable cause,
            FontMetrics metrics,
            int maxWidth,
            int maxLines
    ) {
        if (cause == null) {
            return List.of("(no stack trace available)");
        }
        StringWriter sw = new StringWriter();
        cause.printStackTrace(new PrintWriter(sw));
        String[] rawLines = sw.toString().replace("\r\n", "\n").replace('\t', ' ').split("\n");
        List<String> result = new ArrayList<>();
        for (String raw : rawLines) {
            List<String> wrapped = wrapSingleLine(raw, metrics, maxWidth);
            for (String w : wrapped) {
                if (result.size() >= maxLines - 1) {
                    result.add("... (truncated, see Surefire/TestNG logs for full stack trace)");
                    return result;
                }
                result.add(w);
            }
        }
        return result;
    }

    private static List<String> wrapText(
            String text,
            FontMetrics metrics,
            int maxWidth,
            int maxLines
    ) {
        if (text == null || text.isBlank()) {
            return List.of("(empty)");
        }
        List<String> lines = new ArrayList<>();
        String[] paragraphs = text.replace("\r\n", "\n").split("\n");
        for (String paragraph : paragraphs) {
            List<String> wrapped = wrapSingleLine(paragraph, metrics, maxWidth);
            for (String line : wrapped) {
                if (lines.size() >= maxLines - 1) {
                    lines.add(line + " ...");
                    return lines;
                }
                lines.add(line);
            }
        }
        return lines.isEmpty() ? List.of("(empty)") : lines;
    }

    private static List<String> wrapSingleLine(String text, FontMetrics metrics, int maxWidth) {
        List<String> result = new ArrayList<>();
        if (text.isEmpty()) {
            result.add("");
            return result;
        }
        String remaining = text;
        while (!remaining.isEmpty()) {
            if (metrics.stringWidth(remaining) <= maxWidth) {
                result.add(remaining);
                break;
            }
            int cut = findBreakPoint(remaining, metrics, maxWidth);
            result.add(remaining.substring(0, cut).stripTrailing());
            remaining = remaining.substring(cut).stripLeading();
        }
        return result;
    }

    private static int findBreakPoint(String text, FontMetrics metrics, int maxWidth) {
        int lo = 1;
        int hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (metrics.stringWidth(text.substring(0, mid)) <= maxWidth) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        int best = lo;
        int lastSpace = text.lastIndexOf(' ', best);
        if (lastSpace > best / 2) {
            return lastSpace + 1;
        }
        return Math.max(1, best);
    }
}
