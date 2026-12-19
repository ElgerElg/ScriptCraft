package com.scriptcraft.client;

import com.scriptcraft.ModPaths;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Настройки журнала, уведомлений и редактора на этом клиенте.
 * Файл scriptcraft/client-ui.properties, не Forge-конфиг и не меню «Управление».
 */
@OnlyIn(Dist.CLIENT)
public final class ClientUiSettings {
    public record KeyBind(int key, boolean ctrl, boolean shift, boolean alt) {
        public boolean matches(int k, boolean c, boolean s, boolean a) {
            return key == k && ctrl == c && shift == s && alt == a;
        }

        public String label() {
            StringBuilder sb = new StringBuilder();
            if (ctrl) sb.append("Ctrl+");
            if (alt) sb.append("Alt+");
            if (shift) sb.append("Shift+");
            sb.append(keyName(key));
            return sb.toString();
        }

        String encode() {
            return key + ":" + (ctrl ? 1 : 0) + ":" + (shift ? 1 : 0) + ":" + (alt ? 1 : 0);
        }

        static KeyBind decode(String raw, KeyBind fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            String[] p = raw.trim().split(":");
            if (p.length != 4) {
                return fallback;
            }
            try {
                return new KeyBind(Integer.parseInt(p[0]), "1".equals(p[1]), "1".equals(p[2]), "1".equals(p[3]));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
    }

    public enum Place {
        CHAT, TOP_LEFT, TOP_RIGHT, BOTTOM_RIGHT;

        static Place parse(String raw) {
            if (raw == null) {
                return CHAT;
            }
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return CHAT;
            }
        }
    }

    private static boolean loaded;
    private static int openKey = GLFW.GLFW_KEY_GRAVE_ACCENT;
    private static boolean withF3 = true;
    private static float seconds = 4f;
    private static float scale = 1f;
    private static Place place = Place.CHAT;
    private static boolean autocomplete = true;
    private static boolean autoClose = true;
    private static boolean sidebarRight = false;
    private static boolean sidebarOpen = true;
    private static int sidebarWidth = 188;
    private static String language = "ru";
    private static boolean showProfiler = true;
    /** Автоматическая перезагрузка скрипта на сервере после сохранения (по умолчанию включена). */
    private static boolean autoReloadOnSave = true;
    /** Показывать предупреждения и подсказки жёлтого линтера в Studio (по умолчанию включён). */
    private static boolean yellowLinter = true;
    /** Звуки нажатия клавиш keyboard_ux при наборе текста в Studio (по умолчанию включены). */
    private static boolean keyboardSounds = true;
    /** Глобальный масштаб интерфейса Studio (0.20..2.00, по умолчанию 1.00 = 100%). */
    private static float studioScale = 1.0f;
    /** Идентификатор клиентской темы Studio (midnight, emerald, cyber, crimson, amber, arctic, forest, custom). */
    private static String studioTheme = "midnight";
    private static int customThemeBg = 0x10151E;
    private static int customThemeSurface = 0x161D29;
    private static int customThemeBar = 0x18202D;
    private static int customThemeAccent = 0x58A6FF;
    private static int customThemeGold = 0xF0B85B;
    private static int customThemeText = 0xE8EDF5;
    /** Выбранный цвет курсора/рамки редактора для совместной работы (0 = авто по нику). */
    private static int editorColor = 0;
    /** Развёрнута ли нижняя панель закладок проводника. */
    private static boolean bookmarksOpen = true;
    /** Режим плиток/миниатюр проводника (true = Сетка ⊞, false = Дерево/Список ☰). */
    private static boolean explorerGrid = false;
    /** Активная вкладка Activity Bar проводника: 0 = Файлы, 1 = Структура, 2 = Ассеты, 3 = Корзина. */
    private static int explorerTab = 0;
    /** Сортировка фич в окне выбора Редактора: false = по алфавиту (по умолчанию), true = по категориям. */
    private static boolean editorSortByCategory = false;
    /** Избранные типы фич и конкретные фичи Редактора на этом клиенте (отображаются выше всех). */
    private static final java.util.Set<String> EDITOR_FAVORITES = new java.util.LinkedHashSet<>();

    /** Закладка клиента в проводнике Studio (файл или папка относительно scriptcraft/). */
    public record Bookmark(String path, boolean dir) {
    }

    private static final java.util.List<Bookmark> BOOKMARKS = new java.util.ArrayList<>();

    /** Настройки закрепления, сворачивания и пропорций панелей 3D-редактора анимаций на клиенте. */
    public static final class AnimPanelState {
        public boolean docked;
        public boolean collapsed;
        public float dockedRatio;
        public float fx;
        public float fy;
        public float fw;
        public float fh;

        public AnimPanelState(boolean docked, boolean collapsed, float dockedRatio,
                              float fx, float fy, float fw, float fh) {
            this.docked = docked;
            this.collapsed = collapsed;
            this.dockedRatio = dockedRatio;
            this.fx = fx;
            this.fy = fy;
            this.fw = fw;
            this.fh = fh;
        }

        String encode() {
            return String.format(Locale.ROOT, "%d:%d:%.4f:%.4f:%.4f:%.4f:%.4f",
                    docked ? 1 : 0, collapsed ? 1 : 0, dockedRatio, fx, fy, fw, fh);
        }

        void decodeFrom(String raw) {
            if (raw == null || raw.isBlank()) return;
            String[] p = raw.trim().split(":");
            if (p.length != 7) return;
            try {
                this.docked = "1".equals(p[0]);
                this.collapsed = "1".equals(p[1]);
                this.dockedRatio = clamp(Float.parseFloat(p[2]), 0.08f, 0.70f);
                this.fx = clamp(Float.parseFloat(p[3]), 0.0f, 0.95f);
                this.fy = clamp(Float.parseFloat(p[4]), 0.0f, 0.95f);
                this.fw = clamp(Float.parseFloat(p[5]), 0.10f, 0.95f);
                this.fh = clamp(Float.parseFloat(p[6]), 0.10f, 0.95f);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private static final AnimPanelState animLeftPanel = new AnimPanelState(true, false, 0.19f, 0.02f, 0.09f, 0.21f, 0.56f);
    private static final AnimPanelState animRightPanel = new AnimPanelState(true, false, 0.25f, 0.73f, 0.09f, 0.25f, 0.58f);
    private static final AnimPanelState animTimelinePanel = new AnimPanelState(true, false, 0.30f, 0.04f, 0.66f, 0.92f, 0.31f);
    public static final int[] EDITOR_COLORS = {
            0x00000000, // Авто
            0xFF58A6FF, // Небесный
            0xFF4CC38A, // Изумрудный
            0xFFF0B85B, // Золотой
            0xFFE06C75, // Коралловый
            0xFFC678DD, // Фиолетовый
            0xFF56B6C2, // Бирюзовый
            0xFFF97316, // Оранжевый
            0xFFEC4899, // Розовый
            0xFF22D3EE, // Циан
            0xFFA3E635, // Лаймовый
            0xFFFFFFFF  // Белый
    };
    private static final Map<String, KeyBind> DEFAULTS = defaultBinds();
    private static final Map<String, KeyBind> BINDS = new LinkedHashMap<>(DEFAULTS);

    private static Map<String, KeyBind> defaultBinds() {
        Map<String, KeyBind> m = new LinkedHashMap<>();
        m.put("save", new KeyBind(GLFW.GLFW_KEY_S, true, false, false));
        m.put("saveAll", new KeyBind(GLFW.GLFW_KEY_S, true, true, false));
        m.put("reload", new KeyBind(GLFW.GLFW_KEY_R, true, false, false));
        m.put("find", new KeyBind(GLFW.GLFW_KEY_F, true, false, false));
        m.put("replace", new KeyBind(GLFW.GLFW_KEY_H, true, false, false));
        m.put("undo", new KeyBind(GLFW.GLFW_KEY_Z, true, false, false));
        m.put("redo", new KeyBind(GLFW.GLFW_KEY_Y, true, false, false));
        m.put("comment", new KeyBind(GLFW.GLFW_KEY_SLASH, true, false, false));
        m.put("duplicate", new KeyBind(GLFW.GLFW_KEY_D, true, false, false));
        m.put("gotoLine", new KeyBind(GLFW.GLFW_KEY_G, true, false, false));
        m.put("moveUp", new KeyBind(GLFW.GLFW_KEY_UP, false, false, true));
        m.put("moveDown", new KeyBind(GLFW.GLFW_KEY_DOWN, false, false, true));
        m.put("toggleSidebar", new KeyBind(GLFW.GLFW_KEY_B, true, false, false));
        m.put("lockToggle", new KeyBind(GLFW.GLFW_KEY_L, true, false, false));
        m.put("autocomplete", new KeyBind(GLFW.GLFW_KEY_SPACE, true, false, false));
        return m;
    }

    private ClientUiSettings() {
    }

    public static int openKey() {
        load();
        return openKey;
    }

    public static boolean withF3() {
        load();
        return withF3;
    }

    public static float seconds() {
        load();
        return seconds;
    }

    public static float scale() {
        load();
        return scale;
    }

    public static Place place() {
        load();
        return place;
    }

    public static boolean autocomplete() {
        load();
        return autocomplete;
    }

    public static boolean autoClose() {
        load();
        return autoClose;
    }

    public static boolean sidebarRight() {
        load();
        return sidebarRight;
    }

    public static boolean sidebarOpen() {
        load();
        return sidebarOpen;
    }

    public static int sidebarWidth() {
        load();
        return sidebarWidth;
    }

    public static String language() {
        load();
        return language;
    }

    public static void setLanguage(String value) {
        load();
        language = normalizeLang(value);
        com.scriptcraft.lang.Messages.setClientLanguage(language);
        save();
    }

    public static boolean showProfiler() {
        load();
        return showProfiler;
    }

    public static void setShowProfiler(boolean value) {
        load();
        showProfiler = value;
        save();
    }

    public static boolean autoReloadOnSave() {
        load();
        return autoReloadOnSave;
    }

    public static void setAutoReloadOnSave(boolean value) {
        load();
        autoReloadOnSave = value;
        save();
    }

    public static boolean yellowLinter() {
        load();
        return yellowLinter;
    }

    public static void setYellowLinter(boolean value) {
        load();
        yellowLinter = value;
        save();
    }

    public static boolean keyboardSounds() {
        load();
        return keyboardSounds;
    }

    public static void setKeyboardSounds(boolean value) {
        load();
        keyboardSounds = value;
        save();
    }

    public static float studioScale() {
        load();
        return studioScale;
    }

    public static void setStudioScale(float value) {
        load();
        studioScale = clamp(Math.round(value * 100f) / 100f, 0.20f, 2.00f);
        save();
    }

    public static String studioTheme() {
        load();
        return studioTheme;
    }

    public static void setStudioTheme(String id) {
        load();
        studioTheme = StudioTheme.Preset.parse(id).id;
        save();
    }

    public static int customThemeBg() { load(); return customThemeBg; }
    public static int customThemeSurface() { load(); return customThemeSurface; }
    public static int customThemeBar() { load(); return customThemeBar; }
    public static int customThemeAccent() { load(); return customThemeAccent; }
    public static int customThemeGold() { load(); return customThemeGold; }
    public static int customThemeText() { load(); return customThemeText; }

    public static int customThemeSlot(int slot) {
        return switch (slot) {
            case 0 -> customThemeBg();
            case 1 -> customThemeSurface();
            case 2 -> customThemeBar();
            case 3 -> customThemeAccent();
            case 4 -> customThemeGold();
            default -> customThemeText();
        };
    }

    public static void setCustomThemeSlot(int slot, int rgb) {
        load();
        int clean = rgb & 0xFFFFFF;
        switch (slot) {
            case 0 -> customThemeBg = clean;
            case 1 -> customThemeSurface = clean;
            case 2 -> customThemeBar = clean;
            case 3 -> customThemeAccent = clean;
            case 4 -> customThemeGold = clean;
            default -> customThemeText = clean;
        }
        studioTheme = "custom";
        save();
    }

    public static void seedCustomFromPreset(StudioTheme.Preset preset) {
        load();
        if (preset == null || preset == StudioTheme.Preset.CUSTOM) return;
        customThemeBg = preset.bgRgb;
        customThemeSurface = preset.surfaceRgb;
        customThemeBar = preset.barRgb;
        customThemeAccent = preset.accentRgb;
        customThemeGold = preset.goldRgb;
        customThemeText = preset.textRgb;
        save();
    }

    public static int editorColor() {
        load();
        return editorColor;
    }

    public static void setEditorColor(int color) {
        load();
        editorColor = color;
        save();
    }

    public static AnimPanelState animPanel(String id) {
        load();
        return switch (id) {
            case "left" -> animLeftPanel;
            case "right" -> animRightPanel;
            default -> animTimelinePanel;
        };
    }

    public static void saveAnimPanels() {
        load();
        save();
    }

    private static String normalizeLang(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ru";
        }
        return raw.trim().toLowerCase(Locale.ROOT).startsWith("en") ? "en" : "ru";
    }

    public static Map<String, KeyBind> keyBinds() {
        load();
        return BINDS;
    }

    public static KeyBind keyBind(String id) {
        load();
        return BINDS.getOrDefault(id, DEFAULTS.get(id));
    }

    public static boolean matches(String id, int key, boolean ctrl, boolean shift, boolean alt) {
        KeyBind bind = keyBind(id);
        return bind != null && bind.matches(key, ctrl, shift, alt);
    }

    public static void setOpenKey(int key, boolean f3) {
        load();
        if (key == GLFW.GLFW_KEY_UNKNOWN || key == GLFW.GLFW_KEY_F3) {
            return;
        }
        openKey = key;
        withF3 = f3;
        save();
    }

    public static void setSeconds(float value) {
        load();
        seconds = clamp(value, 1.5f, 10f);
        save();
    }

    public static void setScale(float value) {
        load();
        scale = clamp(value, 0.7f, 1.5f);
        save();
    }

    public static void setPlace(Place value) {
        load();
        place = value;
        save();
    }

    public static void setAutocomplete(boolean value) {
        load();
        autocomplete = value;
        save();
    }

    public static void setAutoClose(boolean value) {
        load();
        autoClose = value;
        save();
    }

    public static void setSidebarRight(boolean value) {
        load();
        sidebarRight = value;
        save();
    }

    public static void setSidebarOpen(boolean value) {
        load();
        sidebarOpen = value;
        save();
    }

    public static void setSidebarWidth(int value) {
        load();
        sidebarWidth = Math.max(128, Math.min(440, value));
        save();
    }

    public static boolean explorerGrid() {
        load();
        return explorerGrid;
    }

    public static void setExplorerGrid(boolean value) {
        load();
        explorerGrid = value;
        save();
    }

    public static int explorerTab() {
        load();
        return explorerTab;
    }

    public static void setExplorerTab(int tab) {
        load();
        explorerTab = Math.max(0, Math.min(3, tab));
        save();
    }

    public static boolean bookmarksOpen() {
        load();
        return bookmarksOpen;
    }

    public static void setBookmarksOpen(boolean value) {
        load();
        bookmarksOpen = value;
        save();
    }

    public static java.util.List<Bookmark> bookmarks() {
        load();
        return java.util.List.copyOf(BOOKMARKS);
    }

    private static String normBookmarkPath(String raw) {
        if (raw == null) return "";
        String s = raw.replace('\\', '/').trim();
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    public static boolean isBookmarked(String rawPath) {
        load();
        String p = normBookmarkPath(rawPath);
        for (Bookmark b : BOOKMARKS) {
            if (b.path().equals(p)) return true;
        }
        return false;
    }

    public static void addBookmark(String rawPath, boolean dir) {
        load();
        String p = normBookmarkPath(rawPath);
        for (int i = 0; i < BOOKMARKS.size(); i++) {
            if (BOOKMARKS.get(i).path().equals(p)) {
                BOOKMARKS.set(i, new Bookmark(p, dir));
                save();
                return;
            }
        }
        if (BOOKMARKS.size() < 48) {
            BOOKMARKS.add(new Bookmark(p, dir));
            save();
        }
    }

    public static void removeBookmark(String rawPath) {
        load();
        String p = normBookmarkPath(rawPath);
        if (BOOKMARKS.removeIf(b -> b.path().equals(p))) {
            save();
        }
    }

    public static boolean toggleBookmark(String rawPath, boolean dir) {
        if (isBookmarked(rawPath)) {
            removeBookmark(rawPath);
            return false;
        }
        addBookmark(rawPath, dir);
        return true;
    }

    public static boolean editorSortByCategory() {
        load();
        return editorSortByCategory;
    }

    public static void setEditorSortByCategory(boolean byCategory) {
        load();
        if (editorSortByCategory != byCategory) {
            editorSortByCategory = byCategory;
            save();
        }
    }

    public static java.util.Set<String> editorFavorites() {
        load();
        return java.util.Collections.unmodifiableSet(EDITOR_FAVORITES);
    }

    public static boolean isEditorFavorite(String key) {
        load();
        if (key == null || key.isBlank()) return false;
        return EDITOR_FAVORITES.contains(key.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean toggleEditorFavorite(String key) {
        load();
        if (key == null || key.isBlank()) return false;
        String norm = key.trim().toLowerCase(Locale.ROOT);
        boolean added;
        if (EDITOR_FAVORITES.contains(norm)) {
            EDITOR_FAVORITES.remove(norm);
            added = false;
        } else {
            if (EDITOR_FAVORITES.size() >= 128) {
                var it = EDITOR_FAVORITES.iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            EDITOR_FAVORITES.add(norm);
            added = true;
        }
        save();
        return added;
    }

    public static void setKeyBind(String id, KeyBind bind) {
        load();
        if (bind == null || bind.key() == GLFW.GLFW_KEY_UNKNOWN) {
            return;
        }
        if (DEFAULTS.containsKey(id)) {
            BINDS.put(id, bind);
            save();
        }
    }

    public static void resetKeyBinds() {
        load();
        BINDS.clear();
        BINDS.putAll(DEFAULTS);
        save();
    }

    /** Подпись клавиши для журнала: «F3 + `». */
    public static String keyLabel() {
        load();
        String name = keyName(openKey);
        return withF3 ? "F3 + " + name : name;
    }

    public static String keyName(int key) {
        if (key == GLFW.GLFW_KEY_GRAVE_ACCENT) return "`";
        if (key == GLFW.GLFW_KEY_SLASH) return "/";
        if (key == GLFW.GLFW_KEY_UP) return "Up";
        if (key == GLFW.GLFW_KEY_DOWN) return "Down";
        if (key == GLFW.GLFW_KEY_LEFT) return "Left";
        if (key == GLFW.GLFW_KEY_RIGHT) return "Right";
        if (key == GLFW.GLFW_KEY_TAB) return "Tab";
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) return "Enter";
        if (key == GLFW.GLFW_KEY_BACKSPACE) return "Backspace";
        if (key == GLFW.GLFW_KEY_DELETE) return "Del";
        if (key == GLFW.GLFW_KEY_HOME) return "Home";
        if (key == GLFW.GLFW_KEY_END) return "End";
        if (key >= GLFW.GLFW_KEY_F1 && key <= GLFW.GLFW_KEY_F25) {
            return "F" + (key - GLFW.GLFW_KEY_F1 + 1);
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            return "Space";
        }
        if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z) {
            return String.valueOf((char) ('A' + (key - GLFW.GLFW_KEY_A)));
        }
        if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9) {
            return String.valueOf((char) ('0' + (key - GLFW.GLFW_KEY_0)));
        }
        String named = GLFW.glfwGetKeyName(key, 0);
        return named == null ? "#" + key : named.toUpperCase(Locale.ROOT);
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        language = normalizeLang(com.scriptcraft.config.ScriptCraftConfig.language());
        com.scriptcraft.lang.Messages.setClientLanguage(language);
        Path file = file();
        if (!Files.isRegularFile(file)) {
            return;
        }
        Properties p = new Properties();
        try (var in = Files.newInputStream(file)) {
            p.load(in);
        } catch (IOException e) {
            return;
        }
        openKey = parseInt(p.getProperty("openKey"), openKey);
        withF3 = Boolean.parseBoolean(p.getProperty("withF3", "true"));
        seconds = clamp(parseFloat(p.getProperty("seconds"), seconds), 1.5f, 10f);
        scale = clamp(parseFloat(p.getProperty("scale"), scale), 0.7f, 1.5f);
        place = Place.parse(p.getProperty("place"));
        autocomplete = Boolean.parseBoolean(p.getProperty("autocomplete", "true"));
        autoClose = Boolean.parseBoolean(p.getProperty("autoClose", "true"));
        sidebarRight = Boolean.parseBoolean(p.getProperty("sidebarRight", "false"));
        sidebarOpen = Boolean.parseBoolean(p.getProperty("sidebarOpen", "true"));
        sidebarWidth = Math.max(128, Math.min(440, parseInt(p.getProperty("sidebarWidth"), sidebarWidth)));
        language = normalizeLang(p.getProperty("language", language));
        showProfiler = Boolean.parseBoolean(p.getProperty("showProfiler", "true"));
        autoReloadOnSave = Boolean.parseBoolean(p.getProperty("autoReloadOnSave", "true"));
        yellowLinter = Boolean.parseBoolean(p.getProperty("yellowLinter", "true"));
        keyboardSounds = Boolean.parseBoolean(p.getProperty("keyboardSounds", "true"));
        studioScale = clamp(parseFloat(p.getProperty("studioScale"), 1.0f), 0.20f, 2.00f);
        studioTheme = StudioTheme.Preset.parse(p.getProperty("studioTheme", "midnight")).id;
        customThemeBg = parseInt(p.getProperty("customThemeBg"), customThemeBg) & 0xFFFFFF;
        customThemeSurface = parseInt(p.getProperty("customThemeSurface"), customThemeSurface) & 0xFFFFFF;
        customThemeBar = parseInt(p.getProperty("customThemeBar"), customThemeBar) & 0xFFFFFF;
        customThemeAccent = parseInt(p.getProperty("customThemeAccent"), customThemeAccent) & 0xFFFFFF;
        customThemeGold = parseInt(p.getProperty("customThemeGold"), customThemeGold) & 0xFFFFFF;
        customThemeText = parseInt(p.getProperty("customThemeText"), customThemeText) & 0xFFFFFF;
        editorColor = parseInt(p.getProperty("editorColor"), editorColor);
        bookmarksOpen = Boolean.parseBoolean(p.getProperty("bookmarksOpen", "true"));
        explorerGrid = Boolean.parseBoolean(p.getProperty("explorerGrid", "false"));
        explorerTab = Math.max(0, Math.min(3, parseInt(p.getProperty("explorerTab"), 0)));
        editorSortByCategory = Boolean.parseBoolean(p.getProperty("editorSortByCategory", "false"));
        EDITOR_FAVORITES.clear();
        int favCount = Math.max(0, Math.min(128, parseInt(p.getProperty("editorFav.count"), 0)));
        for (int i = 0; i < favCount; i++) {
            String fk = p.getProperty("editorFav." + i, "").trim().toLowerCase(Locale.ROOT);
            if (!fk.isEmpty()) {
                EDITOR_FAVORITES.add(fk);
            }
        }
        BOOKMARKS.clear();
        int bmCount = Math.max(0, Math.min(48, parseInt(p.getProperty("bookmark.count"), 0)));
        for (int i = 0; i < bmCount; i++) {
            String rawBm = p.getProperty("bookmark." + i, "");
            int sep = rawBm.indexOf(':');
            if (sep > 0) {
                boolean isDir = "d".equals(rawBm.substring(0, sep));
                String bmPath = normBookmarkPath(rawBm.substring(sep + 1));
                BOOKMARKS.add(new Bookmark(bmPath, isDir));
            }
        }
        animLeftPanel.decodeFrom(p.getProperty("animPanel.left"));
        animRightPanel.decodeFrom(p.getProperty("animPanel.right"));
        animTimelinePanel.decodeFrom(p.getProperty("animPanel.tl"));
        com.scriptcraft.lang.Messages.setClientLanguage(language);
        for (var entry : DEFAULTS.entrySet()) {
            BINDS.put(entry.getKey(), KeyBind.decode(p.getProperty("bind." + entry.getKey()), entry.getValue()));
        }
    }

    private static void save() {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            StringBuilder sb = new StringBuilder();
            sb.append("openKey=").append(openKey).append('\n');
            sb.append("withF3=").append(withF3).append('\n');
            sb.append("seconds=").append(seconds).append('\n');
            sb.append("scale=").append(scale).append('\n');
            sb.append("place=").append(place.name()).append('\n');
            sb.append("autocomplete=").append(autocomplete).append('\n');
            sb.append("autoClose=").append(autoClose).append('\n');
            sb.append("sidebarRight=").append(sidebarRight).append('\n');
            sb.append("sidebarOpen=").append(sidebarOpen).append('\n');
            sb.append("sidebarWidth=").append(sidebarWidth).append('\n');
            sb.append("language=").append(language).append('\n');
            sb.append("showProfiler=").append(showProfiler).append('\n');
            sb.append("autoReloadOnSave=").append(autoReloadOnSave).append('\n');
            sb.append("yellowLinter=").append(yellowLinter).append('\n');
            sb.append("keyboardSounds=").append(keyboardSounds).append('\n');
            sb.append("studioScale=").append(String.format(Locale.ROOT, "%.2f", studioScale)).append('\n');
            sb.append("studioTheme=").append(studioTheme).append('\n');
            sb.append("customThemeBg=").append(customThemeBg).append('\n');
            sb.append("customThemeSurface=").append(customThemeSurface).append('\n');
            sb.append("customThemeBar=").append(customThemeBar).append('\n');
            sb.append("customThemeAccent=").append(customThemeAccent).append('\n');
            sb.append("customThemeGold=").append(customThemeGold).append('\n');
            sb.append("customThemeText=").append(customThemeText).append('\n');
            sb.append("editorColor=").append(editorColor).append('\n');
            sb.append("bookmarksOpen=").append(bookmarksOpen).append('\n');
            sb.append("explorerGrid=").append(explorerGrid).append('\n');
            sb.append("explorerTab=").append(explorerTab).append('\n');
            sb.append("editorSortByCategory=").append(editorSortByCategory).append('\n');
            sb.append("editorFav.count=").append(EDITOR_FAVORITES.size()).append('\n');
            int favIdx = 0;
            for (String fk : EDITOR_FAVORITES) {
                sb.append("editorFav.").append(favIdx++).append('=').append(fk).append('\n');
            }
            sb.append("bookmark.count=").append(BOOKMARKS.size()).append('\n');
            for (int i = 0; i < BOOKMARKS.size(); i++) {
                Bookmark bm = BOOKMARKS.get(i);
                sb.append("bookmark.").append(i).append('=').append(bm.dir() ? "d:" : "f:").append(bm.path()).append('\n');
            }
            sb.append("animPanel.left=").append(animLeftPanel.encode()).append('\n');
            sb.append("animPanel.right=").append(animRightPanel.encode()).append('\n');
            sb.append("animPanel.tl=").append(animTimelinePanel.encode()).append('\n');
            for (var entry : BINDS.entrySet()) {
                sb.append("bind.").append(entry.getKey()).append('=').append(entry.getValue().encode()).append('\n');
            }
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // журнал всё равно открывается, просто настройка не переживёт перезапуск
        }
    }

    private static Path file() {
        return ModPaths.root().resolve("client-ui.properties");
    }

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static float parseFloat(String raw, float fallback) {
        try {
            return Float.parseFloat(raw.trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
