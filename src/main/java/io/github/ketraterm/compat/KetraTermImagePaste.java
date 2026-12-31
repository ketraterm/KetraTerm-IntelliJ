package io.github.ketraterm.compat;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/**
 * KetraTerm compatibility hook: an image clipboard entry cannot be represented as plain
 * clipboard text. OpenCode TUI reads a pasted local image path as an attachment, so write
 * the clipboard image to a temporary PNG and paste that path through the terminal's normal
 * bracketed-paste path. Text-only clipboards are left to KetraTerm's normal handling.
 *
 * <p>Meta+V normally reaches the IDE action (KetraTermPasteClipboardAction ->
 * KetraTermTerminalPane.performTerminalAction); Ctrl+V reaches the Swing terminal key path
 * once the conflicting IDE Keymap shortcut has been removed.
 */
public final class KetraTermImagePaste {
    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final Path LOG_FILE = Paths.get(System.getProperty("user.home", "/tmp"),
            "Library", "Logs", "opencode-ketraterm-ime.log");
    private static volatile long lastImagePasteAt = 0L;

    private KetraTermImagePaste() {}

    /** Entry point for IDE keymap action PASTE_CLIPBOARD (Meta+V on macOS). */
    public static boolean handleAction(Object pane, Object hostAction) {
        try {
            if (pane == null || hostAction == null) return false;
            String name = hostAction instanceof Enum
                    ? ((Enum<?>) hostAction).name()
                    : String.valueOf(hostAction);
            if (!"PASTE_CLIPBOARD".equals(name)) return false;
            return pasteImage(pane, "action");
        } catch (Throwable t) {
            log("paste(action): error " + t);
            return false;
        }
    }

    /** Entry point for ketraterm-terminal pre-encoding key handling (Ctrl+V path). */
    public static boolean handle(Object shortcutController, KeyEvent event) {
        try {
            if (shortcutController == null || event == null) return false;
            if (event.getKeyCode() != KeyEvent.VK_V) return false;
            int modifiers = event.getModifiersEx();
            boolean ctrl = (modifiers & InputEvent.CTRL_DOWN_MASK) != 0;
            boolean meta = (modifiers & InputEvent.META_DOWN_MASK) != 0;
            if (!ctrl && !meta) return false;
            int extras = InputEvent.ALT_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;
            if ((modifiers & extras) != 0) return false;
            Object pane = field(shortcutController, "pane");
            return pasteImage(pane, "key");
        } catch (Throwable t) {
            log("paste(key): error " + t);
            return false;
        }
    }

    private static boolean pasteImage(Object pane, String source) {
        try {
            if (pane == null) return false;
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (clipboard == null || !clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                return false;
            }
            long now = System.currentTimeMillis();
            if (now - lastImagePasteAt < 400L) {
                log("paste(" + source + "): duplicate suppressed");
                return true;
            }
            Object data = clipboard.getData(DataFlavor.imageFlavor);
            if (!(data instanceof Image)) return false;
            Image image = (Image) data;
            int width = image.getWidth(null);
            int height = image.getHeight(null);
            if (width <= 0 || height <= 0 || (long) width * height > 64L * 1024 * 1024) {
                log("paste(" + source + "): unsupported image size " + width + "x" + height);
                return false;
            }
            BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = buffered.createGraphics();
            try {
                graphics.drawImage(image, 0, 0, null);
            } finally {
                graphics.dispose();
            }
            File file = new File(System.getProperty("java.io.tmpdir", "/tmp"),
                    "opencode-clipboard-" + System.currentTimeMillis() + "-" + COUNTER.getAndIncrement() + ".png");
            if (!ImageIO.write(buffered, "png", file)) {
                log("paste(" + source + "): no png writer");
                return false;
            }

            Object tab = pane.getClass().getMethod("getTab").invoke(pane);
            Object session = tab == null ? null : tab.getClass().getMethod("getSession").invoke(tab);
            if (session == null) {
                log("paste(" + source + "): session null");
                return false;
            }
            Object closed = session.getClass().getMethod("isClosed").invoke(session);
            if (Boolean.TRUE.equals(closed)) {
                log("paste(" + source + "): session closed");
                return false;
            }
            ClassLoader loader = session.getClass().getClassLoader();
            Class<?> pasteClass = Class.forName("io.github.ketraterm.input.event.TerminalPasteEvent", false, loader);
            Class<?> inputEventClass = Class.forName("io.github.ketraterm.input.event.TerminalInputEvent", false, loader);
            Object pasteEvent = pasteClass.getConstructor(String.class).newInstance(file.getAbsolutePath());
            Method submit = session.getClass().getMethod("submitInput", inputEventClass);
            Object admission = submit.invoke(session, pasteEvent);
            lastImagePasteAt = System.currentTimeMillis();
            log("paste(" + source + "): ok " + width + "x" + height + " admission=" + admission
                    + " file=" + file.getAbsolutePath());
            return true;
        } catch (Throwable t) {
            log("paste(" + source + "): error " + t);
            return false;
        }
    }

    private static Object field(Object target, String name) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        return null;
    }

    private static void log(String message) {
        try {
            Files.createDirectories(LOG_FILE.getParent());
            if (Files.exists(LOG_FILE) && Files.size(LOG_FILE) > 262144) {
                Files.delete(LOG_FILE);
            }
            String line = DateFormat.getDateTimeInstance().format(new Date()) + " " + message + "\n";
            Files.write(LOG_FILE, line.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
            // Never break the UI event thread.
        }
    }
}
