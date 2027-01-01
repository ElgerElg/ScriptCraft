package com.scriptcraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.mixin.KeyMappingAccessor;
import com.scriptcraft.network.ClientKeybindSyncPacket;
import com.scriptcraft.network.InputPacket;
import com.scriptcraft.network.KeybindDefsPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.script.parser.KeybindDefinition;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.controls.KeyBindsScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Клиентская система пользовательских привязок ({@code define keybind}) в ванильном меню
 * «Настройки → Управление → Назначение клавиш» и живое чтение ЛЮБОЙ клавиши/кнопки мыши
 * (ванильной, модовой или кастомной) в реальном времени для HUD, GUI и 3D-экранов.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientKeybinds {
    private static final class CustomSlot {
        final KeybindDefsPacket.Entry def;
        final String mappingName;
        final String categoryKey;
        final KeyMapping mapping;
        boolean held;

        CustomSlot(KeybindDefsPacket.Entry def, String mappingName, String categoryKey, KeyMapping mapping) {
            this.def = def;
            this.mappingName = mappingName;
            this.categoryKey = categoryKey;
            this.mapping = mapping;
        }
    }

    private static final Map<String, String> DYNAMIC_TRANSLATIONS = new ConcurrentHashMap<>();
    private static final Map<String, CustomSlot> CUSTOM_SLOTS = new LinkedHashMap<>();
    private static final Properties SAVED_BINDS = new Properties();
    private static boolean loadedProps = false;

    /** Быстрый клиентский индекс всех KeyMapping (ванильных + модовых + кастомных) по нижнему регистру ID. */
    private static volatile Map<String, KeyMapping> lookupIndex = Map.of();
    private static volatile int lastOptionsCount = -1;
    private static long lastSyncHash = Long.MIN_VALUE;
    private static int syncTickCounter = 0;
    private static boolean wasInKeyBindsScreen = false;
    private static int nextCategorySortOrder = 1000;

    private ClientKeybinds() {
    }

    private static Path propsPath() {
        return FMLPaths.CONFIGDIR.get().resolve("scriptcraft-keybinds.properties");
    }

    private static void ensurePropsLoaded() {
        if (loadedProps) return;
        loadedProps = true;
        Path p = propsPath();
        if (Files.isRegularFile(p)) {
            try (InputStream in = Files.newInputStream(p)) {
                SAVED_BINDS.load(in);
            } catch (Exception e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать {}: {}", p.getFileName(), e.getMessage());
            }
        }
    }

    private static void saveProps() {
        Path p = propsPath();
        try {
            Files.createDirectories(p.getParent());
            try (OutputStream out = Files.newOutputStream(p)) {
                SAVED_BINDS.store(out, "ScriptCraft custom keybinds (auto-managed)");
            }
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сохранить {}: {}", p.getFileName(), e.getMessage());
        }
    }

    @Nullable
    public static String translation(String key) {
        return key == null ? null : DYNAMIC_TRANSLATIONS.get(key);
    }

    /** Применяет список define keybind с сервера прямо на лету (при входе и при /sc reload) без перезапуска! */
    public static void applyServerDefs(List<KeybindDefsPacket.Entry> entries) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return;
        ensurePropsLoaded();

        // Сохраняем текущие переназначения перед пересозданием слотов (например при /sc reload)
        persistCurrentCustomBinds(false);
        unregisterCustomMappings(mc);

        DYNAMIC_TRANSLATIONS.clear();
        CUSTOM_SLOTS.clear();

        if (entries != null && !entries.isEmpty()) {
            List<KeyMapping> base = new ArrayList<>(Arrays.asList(mc.options.keyMappings));
            Map<String, Integer> sortMap = KeyMappingAccessor.scriptcraft$getCategorySortOrder();
            Set<String> catSet = KeyMappingAccessor.scriptcraft$getCategories();

            for (KeybindDefsPacket.Entry def : entries) {
                String cleanId = KeybindDefinition.normalizeId(def.id());
                if (cleanId.isEmpty()) continue;
                String mappingName = KeybindDefinition.mappingName(cleanId);
                String catClean = (def.category() == null || def.category().isBlank()) ? "ScriptCraft" : def.category().strip();
                String catKey = "key.categories.scriptcraft." + sanitizeCategoryKey(catClean);

                DYNAMIC_TRANSLATIONS.put(mappingName, stripColorCodes(def.name()));
                DYNAMIC_TRANSLATIONS.put(catKey, stripColorCodes(catClean));

                if (!sortMap.containsKey(catKey)) {
                    sortMap.put(catKey, nextCategorySortOrder++);
                }
                catSet.add(catKey);

                InputConstants.Key defInput = parseDefaultInput(def.defaultKey());
                KeyMapping km = new KeyMapping(
                        mappingName,
                        def.allowInGui() ? KeyConflictContext.UNIVERSAL : KeyConflictContext.IN_GAME,
                        KeyModifier.NONE,
                        defInput,
                        catKey
                );

                // Восстанавливаем пользовательскую перепривязку, если игрок уже менял её в «Управлении»
                String saved = SAVED_BINDS.getProperty(cleanId);
                if (saved != null && !saved.isBlank()) {
                    applySavedBind(km, saved);
                }

                base.add(km);
                CUSTOM_SLOTS.put(cleanId, new CustomSlot(def, mappingName, catKey, km));
            }
            mc.options.keyMappings = base.toArray(new KeyMapping[0]);
            KeyMapping.resetMapping();
        }

        rebuildLookupIndex(mc);
        lastSyncHash = Long.MIN_VALUE;
        syncToServerIfChanged(mc, true);
    }

    public static void onLoggingOut() {
        Minecraft mc = Minecraft.getInstance();
        persistCurrentCustomBinds(true);
        if (mc != null && mc.options != null) {
            unregisterCustomMappings(mc);
            rebuildLookupIndex(mc);
        }
        CUSTOM_SLOTS.clear();
        DYNAMIC_TRANSLATIONS.clear();
        lastSyncHash = Long.MIN_VALUE;
        wasInKeyBindsScreen = false;
    }

    private static void unregisterCustomMappings(Minecraft mc) {
        if (CUSTOM_SLOTS.isEmpty()) return;
        Set<String> customNames = new java.util.HashSet<>();
        for (CustomSlot slot : CUSTOM_SLOTS.values()) {
            customNames.add(slot.mappingName);
            KeyMappingAccessor.scriptcraft$getAll().remove(slot.mappingName);
        }
        KeyMapping[] arr = mc.options.keyMappings;
        if (arr != null) {
            List<KeyMapping> kept = new ArrayList<>(arr.length);
            for (KeyMapping km : arr) {
                if (km != null && !customNames.contains(km.getName())) {
                    kept.add(km);
                }
            }
            mc.options.keyMappings = kept.toArray(new KeyMapping[0]);
        }
        KeyMapping.resetMapping();
    }

    private static boolean persistCurrentCustomBinds(boolean writeDisk) {
        if (CUSTOM_SLOTS.isEmpty()) return false;
        boolean changed = false;
        for (Map.Entry<String, CustomSlot> e : CUSTOM_SLOTS.entrySet()) {
            KeyMapping km = e.getValue().mapping;
            String encoded = encodeBind(km);
            String prev = SAVED_BINDS.getProperty(e.getKey());
            if (!encoded.equals(prev)) {
                SAVED_BINDS.setProperty(e.getKey(), encoded);
                changed = true;
            }
        }
        if (changed && writeDisk) {
            saveProps();
        }
        return changed;
    }

    private static String encodeBind(KeyMapping km) {
        String keyName = km.getKey().getName();
        KeyModifier mod = km.getKeyModifier();
        if (mod != null && mod != KeyModifier.NONE) {
            return keyName + ":" + mod.name();
        }
        return keyName;
    }

    private static void applySavedBind(KeyMapping km, String saved) {
        try {
            String keyPart = saved.strip();
            KeyModifier mod = KeyModifier.NONE;
            int idx = keyPart.lastIndexOf(':');
            if (idx > 0) {
                String tail = keyPart.substring(idx + 1).strip().toUpperCase(Locale.ROOT);
                try {
                    mod = KeyModifier.valueOf(tail);
                    keyPart = keyPart.substring(0, idx).strip();
                } catch (IllegalArgumentException ignored) {
                }
            }
            InputConstants.Key key = InputConstants.getKey(keyPart);
            km.setKeyModifierAndCode(mod, key);
        } catch (Exception ignored) {
        }
    }

    /** Тик клиента: обработка нажатий/удержаний кастомных биндов + живая синхронизация всех биндов на сервер. */
    public static void clientTick(Minecraft mc) {
        if (mc == null || mc.options == null) return;

        boolean inBindsScreen = mc.screen instanceof KeyBindsScreen;
        boolean justClosedBinds = wasInKeyBindsScreen && !inBindsScreen;
        wasInKeyBindsScreen = inBindsScreen;

        if (justClosedBinds) {
            if (persistCurrentCustomBinds(true)) {
                KeyMapping.resetMapping();
            }
            rebuildLookupIndex(mc);
            syncToServerIfChanged(mc, true);
        } else if (++syncTickCounter >= 10) {
            syncTickCounter = 0;
            if (mc.options.keyMappings.length != lastOptionsCount) {
                rebuildLookupIndex(mc);
            }
            boolean savedChanged = persistCurrentCustomBinds(true);
            syncToServerIfChanged(mc, savedChanged);
        }

        if (mc.player == null || mc.getConnection() == null || CUSTOM_SLOTS.isEmpty()) {
            return;
        }
        if (ClientCameraEffects.shouldBlockScriptKeys()) {
            releaseAllHeld(mc);
            return;
        }

        for (CustomSlot slot : CUSTOM_SLOTS.values()) {
            if (!slot.def.allowInGui() && mc.screen != null) {
                if (slot.held) {
                    slot.held = false;
                    if (slot.def.watchRelease()) {
                        sendKeybindEvent(InputPacket.KEYBIND_RELEASE, slot);
                    }
                }
                while (slot.mapping.consumeClick()) {
                    // сбрасываем накопившиеся клики, пока открыт экран
                }
                continue;
            }
            boolean clicked = false;
            while (slot.mapping.consumeClick()) {
                clicked = true;
            }
            boolean down;
            if (mc.screen != null && slot.def.allowInGui()) {
                down = isRawInputDown(mc, slot.mapping);
            } else {
                down = slot.mapping.isDown();
            }
            if ((down && !slot.held) || (!slot.held && clicked)) {
                slot.held = down;
                if (slot.def.watchPress()) {
                    sendKeybindEvent(InputPacket.KEYBIND_PRESS, slot);
                }
                if (!down && clicked && slot.def.watchRelease()) {
                    sendKeybindEvent(InputPacket.KEYBIND_RELEASE, slot);
                }
            } else if (down && slot.held) {
                if (slot.def.watchHold()) {
                    sendKeybindEvent(InputPacket.KEYBIND_HOLD, slot);
                }
            } else if (!down && slot.held) {
                slot.held = false;
                if (slot.def.watchRelease()) {
                    sendKeybindEvent(InputPacket.KEYBIND_RELEASE, slot);
                }
            }
        }
    }

    private static boolean isRawInputDown(Minecraft mc, KeyMapping km) {
        if (km == null || km.isUnbound() || mc.getWindow() == null) return false;
        long win = mc.getWindow().getWindow();
        InputConstants.Key k = km.getKey();
        boolean keyPressed;
        if (k.getType() == InputConstants.Type.MOUSE) {
            keyPressed = GLFW.glfwGetMouseButton(win, k.getValue()) == GLFW.GLFW_PRESS;
        } else if (k.getType() == InputConstants.Type.KEYSYM) {
            keyPressed = GLFW.glfwGetKey(win, k.getValue()) == GLFW.GLFW_PRESS;
        } else {
            return false;
        }
        if (!keyPressed) return false;
        KeyModifier mod = km.getKeyModifier();
        if (mod == null || mod == KeyModifier.NONE) return true;
        return mod.isActive(null);
    }

    private static void releaseAllHeld(Minecraft mc) {
        for (CustomSlot slot : CUSTOM_SLOTS.values()) {
            if (slot.held) {
                slot.held = false;
                if (mc.getConnection() != null && slot.def.watchRelease()) {
                    sendKeybindEvent(InputPacket.KEYBIND_RELEASE, slot);
                }
            }
        }
    }

    private static void sendKeybindEvent(byte packetKind, CustomSlot slot) {
        String display = displayName(slot.mapping);
        String shortNm = shortKeyName(slot.mapping);
        String code = codeName(slot.mapping);
        ModNetwork.sendToServer(new InputPacket(packetKind,
                slot.def.id() + "\0" + display + "\0" + shortNm + "\0" + code));
    }

    private static void syncToServerIfChanged(Minecraft mc, boolean force) {
        if (mc.getConnection() == null || mc.player == null || mc.options == null) return;
        KeyMapping[] arr = mc.options.keyMappings;
        if (arr == null) return;

        long h = 1469598103934665603L;
        for (KeyMapping km : arr) {
            if (km == null) continue;
            h = fnv(h, km.getName());
            h = fnv(h, km.getKey().getName());
            h = fnv(h, km.getKeyModifier().name());
            h = fnv(h, displayName(km));
        }
        if (!force && h == lastSyncHash) {
            return;
        }
        lastSyncHash = h;
        rebuildLookupIndex(mc);

        List<ClientKeybindSyncPacket.Entry> list = new ArrayList<>(arr.length);
        for (KeyMapping km : arr) {
            if (km == null) continue;
            list.add(new ClientKeybindSyncPacket.Entry(
                    km.getName(),
                    displayName(km),
                    shortKeyName(km),
                    codeName(km)
            ));
        }
        ModNetwork.sendToServer(new ClientKeybindSyncPacket(list));
    }

    private static long fnv(long h, String s) {
        if (s == null) return h;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 1099511628211L;
        }
        return h ^ 0xFFL;
    }

    private static void rebuildLookupIndex(Minecraft mc) {
        if (mc == null || mc.options == null || mc.options.keyMappings == null) return;
        KeyMapping[] arr = mc.options.keyMappings;
        Map<String, KeyMapping> map = new HashMap<>(arr.length * 2);
        for (KeyMapping km : arr) {
            if (km != null && km.getName() != null) {
                map.put(km.getName().toLowerCase(Locale.ROOT), km);
            }
        }
        lookupIndex = map;
        lastOptionsCount = arr.length;
    }

    /**
     * Мгновенное (каждый кадр, 0 мс задержки) разрешение живых плейсхолдеров привязок в HUD, GUI и 3D-экранах:
     * - {@code %keybind:<id>%} — локализованное имя клавиши/кнопки мыши (например «E», «Правая кнопка», «Mouse 4»);
     * - {@code %keybind_short:<id>%} — компактный бейдж для HUD («E», «RMB», «M4», «Space», «LShift», «-»);
     * - {@code %keybind_code:<id>%} — системный код Minecraft («key.keyboard.e», «key.mouse.right», «key.mouse.4»);
     * - {@code %key:<id>%} — короткий алиас для {@code %keybind:<id>%}.
     */
    @Nullable
    public static String tryResolvePlaceholder(String rawKey) {
        if (rawKey == null || rawKey.isEmpty()) return null;
        int colon = rawKey.indexOf(':');
        if (colon <= 0) return null;
        String prefix = rawKey.substring(0, colon).strip().toLowerCase(Locale.ROOT).replace('-', '_');
        int mode;
        switch (prefix) {
            case "keybind", "key" -> mode = 0;
            case "keybind_short", "key_short" -> mode = 1;
            case "keybind_code", "key_code" -> mode = 2;
            default -> {
                return null;
            }
        }
        String targetId = rawKey.substring(colon + 1).strip();
        if (targetId.isEmpty()) return "-";
        KeyMapping km = findKeyMapping(targetId);
        if (km == null) {
            return mode == 2 ? "" : "-";
        }
        return switch (mode) {
            case 1 -> shortKeyName(km);
            case 2 -> codeName(km);
            default -> displayName(km);
        };
    }

    @Nullable
    public static KeyMapping findKeyMapping(String rawId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null || mc.options.keyMappings == null) return null;
        if (mc.options.keyMappings.length != lastOptionsCount || lookupIndex.isEmpty()) {
            rebuildLookupIndex(mc);
        }
        String low = rawId.strip().toLowerCase(Locale.ROOT);
        Map<String, KeyMapping> idx = lookupIndex;

        KeyMapping km = idx.get(low);
        if (km != null) return km;

        // Кастомный define keybind ("flashlight" или "myserver:flashlight" -> "key.scriptcraft.flashlight")
        String customName = KeybindDefinition.mappingName(low);
        km = idx.get(customName);
        if (km != null) return km;

        // Удобное сокращение без "key." ("inventory" -> "key.inventory", "use" -> "key.use")
        if (!low.startsWith("key.")) {
            km = idx.get("key." + low);
            if (km != null) return km;
        }

        // Поиск по окончанию (.id или :id) — удобно для модовых клавиш
        String dotSuffix = "." + low;
        String colonSuffix = ":" + low;
        for (Map.Entry<String, KeyMapping> e : idx.entrySet()) {
            String k = e.getKey();
            if (k.endsWith(dotSuffix) || k.endsWith(colonSuffix)) {
                return e.getValue();
            }
        }
        return null;
    }

    public static String displayName(KeyMapping km) {
        if (km == null) return "-";
        try {
            String s = km.getTranslatedKeyMessage().getString();
            return (s == null || s.isBlank()) ? "-" : s;
        } catch (Throwable t) {
            return km.getKey().getName();
        }
    }

    public static String codeName(KeyMapping km) {
        if (km == null) return "";
        String base = km.getKey().getName();
        KeyModifier mod = km.getKeyModifier();
        if (mod != null && mod != KeyModifier.NONE) {
            return mod.name().toLowerCase(Locale.ROOT) + "+" + base;
        }
        return base;
    }

    /** Компактное обозначение клавиши/мыши для HUD-подсказок (LMB, RMB, MMB, M4, Space, LShift, E, F, -). */
    public static String shortKeyName(KeyMapping km) {
        if (km == null || km.isUnbound()) return "-";
        InputConstants.Key key = km.getKey();
        String base;
        if (key.getType() == InputConstants.Type.MOUSE) {
            base = switch (key.getValue()) {
                case GLFW.GLFW_MOUSE_BUTTON_LEFT -> "LMB";
                case GLFW.GLFW_MOUSE_BUTTON_RIGHT -> "RMB";
                case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> "MMB";
                default -> "M" + (key.getValue() + 1);
            };
        } else if (key.getType() == InputConstants.Type.KEYSYM) {
            int code = key.getValue();
            if (code >= GLFW.GLFW_KEY_A && code <= GLFW.GLFW_KEY_Z) {
                base = String.valueOf((char) ('A' + (code - GLFW.GLFW_KEY_A)));
            } else if (code >= GLFW.GLFW_KEY_0 && code <= GLFW.GLFW_KEY_9) {
                base = String.valueOf((char) ('0' + (code - GLFW.GLFW_KEY_0)));
            } else if (code >= GLFW.GLFW_KEY_F1 && code <= GLFW.GLFW_KEY_F25) {
                base = "F" + (code - GLFW.GLFW_KEY_F1 + 1);
            } else if (code >= GLFW.GLFW_KEY_KP_0 && code <= GLFW.GLFW_KEY_KP_9) {
                base = "Num" + (code - GLFW.GLFW_KEY_KP_0);
            } else {
                base = switch (code) {
                    case GLFW.GLFW_KEY_SPACE -> "Space";
                    case GLFW.GLFW_KEY_LEFT_SHIFT -> "LShift";
                    case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RShift";
                    case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCtrl";
                    case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCtrl";
                    case GLFW.GLFW_KEY_LEFT_ALT -> "LAlt";
                    case GLFW.GLFW_KEY_RIGHT_ALT -> "RAlt";
                    case GLFW.GLFW_KEY_TAB -> "Tab";
                    case GLFW.GLFW_KEY_ESCAPE -> "Esc";
                    case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> "Enter";
                    case GLFW.GLFW_KEY_BACKSPACE -> "Bksp";
                    case GLFW.GLFW_KEY_DELETE -> "Del";
                    case GLFW.GLFW_KEY_INSERT -> "Ins";
                    case GLFW.GLFW_KEY_HOME -> "Home";
                    case GLFW.GLFW_KEY_END -> "End";
                    case GLFW.GLFW_KEY_PAGE_UP -> "PgUp";
                    case GLFW.GLFW_KEY_PAGE_DOWN -> "PgDn";
                    case GLFW.GLFW_KEY_CAPS_LOCK -> "Caps";
                    case GLFW.GLFW_KEY_UP -> "Up";
                    case GLFW.GLFW_KEY_DOWN -> "Down";
                    case GLFW.GLFW_KEY_LEFT -> "Left";
                    case GLFW.GLFW_KEY_RIGHT -> "Right";
                    case GLFW.GLFW_KEY_GRAVE_ACCENT -> "`";
                    case GLFW.GLFW_KEY_MINUS -> "-";
                    case GLFW.GLFW_KEY_EQUAL -> "=";
                    case GLFW.GLFW_KEY_LEFT_BRACKET -> "[";
                    case GLFW.GLFW_KEY_RIGHT_BRACKET -> "]";
                    case GLFW.GLFW_KEY_BACKSLASH -> "\\";
                    case GLFW.GLFW_KEY_SEMICOLON -> ";";
                    case GLFW.GLFW_KEY_APOSTROPHE -> "'";
                    case GLFW.GLFW_KEY_COMMA -> ",";
                    case GLFW.GLFW_KEY_PERIOD -> ".";
                    case GLFW.GLFW_KEY_SLASH -> "/";
                    default -> displayName(km);
                };
            }
        } else {
            base = displayName(km);
        }
        KeyModifier mod = km.getKeyModifier();
        if (mod != null && mod != KeyModifier.NONE) {
            String pfx = switch (mod) {
                case CONTROL -> "Ctrl+";
                case SHIFT -> "Shift+";
                case ALT -> "Alt+";
                default -> "";
            };
            return pfx + base;
        }
        return base;
    }

    /** Разбирает значение {@code default:} из define keybind (клавиатура, кнопки мыши, коды Minecraft или none). */
    public static InputConstants.Key parseDefaultInput(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return InputConstants.UNKNOWN;
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (s.equals("none") || s.equals("unbound") || s.equals("unknown") || s.equals("empty") || s.equals("null")) {
            return InputConstants.UNKNOWN;
        }
        if (s.startsWith("key.keyboard.") || s.startsWith("key.mouse.") || s.startsWith("scancode.")) {
            try {
                return InputConstants.getKey(raw.strip().toLowerCase(Locale.ROOT));
            } catch (Exception ignored) {
                return InputConstants.UNKNOWN;
            }
        }
        // Кнопки мыши
        Integer mouseBtn = switch (s) {
            case "mouse_left", "lmb", "left_click", "mouse_0", "mouse0", "mouse_1", "mouse1", "m1" -> GLFW.GLFW_MOUSE_BUTTON_LEFT;
            case "mouse_right", "rmb", "right_click", "mouse_2", "mouse2", "m2" -> GLFW.GLFW_MOUSE_BUTTON_RIGHT;
            case "mouse_middle", "mmb", "middle_click", "mouse_3", "mouse3", "m3" -> GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
            case "mouse_4", "mouse4", "m4" -> GLFW.GLFW_MOUSE_BUTTON_4;
            case "mouse_5", "mouse5", "m5" -> GLFW.GLFW_MOUSE_BUTTON_5;
            case "mouse_6", "mouse6", "m6" -> GLFW.GLFW_MOUSE_BUTTON_6;
            case "mouse_7", "mouse7", "m7" -> GLFW.GLFW_MOUSE_BUTTON_7;
            case "mouse_8", "mouse8", "m8" -> GLFW.GLFW_MOUSE_BUTTON_8;
            default -> null;
        };
        if (mouseBtn != null) {
            return InputConstants.Type.MOUSE.getOrCreate(mouseBtn);
        }
        // Одиночные буквы и цифры
        if (s.length() == 1) {
            char c = s.charAt(0);
            if (c >= 'a' && c <= 'z') {
                return InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_A + (c - 'a'));
            }
            if (c >= '0' && c <= '9') {
                return InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_0 + (c - '0'));
            }
        }
        // Функциональные клавиши f1..f25
        if (s.startsWith("f") && s.length() <= 3) {
            try {
                int fn = Integer.parseInt(s.substring(1));
                if (fn >= 1 && fn <= 25) {
                    return InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F1 + (fn - 1));
                }
            } catch (NumberFormatException ignored) {
            }
        }
        Integer keyCode = switch (s) {
            case "space", "spacebar" -> GLFW.GLFW_KEY_SPACE;
            case "tab" -> GLFW.GLFW_KEY_TAB;
            case "enter", "return" -> GLFW.GLFW_KEY_ENTER;
            case "escape", "esc" -> GLFW.GLFW_KEY_ESCAPE;
            case "backspace", "bksp" -> GLFW.GLFW_KEY_BACKSPACE;
            case "delete", "del" -> GLFW.GLFW_KEY_DELETE;
            case "insert", "ins" -> GLFW.GLFW_KEY_INSERT;
            case "home" -> GLFW.GLFW_KEY_HOME;
            case "end" -> GLFW.GLFW_KEY_END;
            case "page_up", "pgup" -> GLFW.GLFW_KEY_PAGE_UP;
            case "page_down", "pgdn" -> GLFW.GLFW_KEY_PAGE_DOWN;
            case "caps", "caps_lock" -> GLFW.GLFW_KEY_CAPS_LOCK;
            case "lshift", "left_shift", "shift" -> GLFW.GLFW_KEY_LEFT_SHIFT;
            case "rshift", "right_shift" -> GLFW.GLFW_KEY_RIGHT_SHIFT;
            case "lctrl", "left_ctrl", "left_control", "ctrl", "control" -> GLFW.GLFW_KEY_LEFT_CONTROL;
            case "rctrl", "right_ctrl", "right_control" -> GLFW.GLFW_KEY_RIGHT_CONTROL;
            case "lalt", "left_alt", "alt" -> GLFW.GLFW_KEY_LEFT_ALT;
            case "ralt", "right_alt" -> GLFW.GLFW_KEY_RIGHT_ALT;
            case "up" -> GLFW.GLFW_KEY_UP;
            case "down" -> GLFW.GLFW_KEY_DOWN;
            case "left" -> GLFW.GLFW_KEY_LEFT;
            case "right" -> GLFW.GLFW_KEY_RIGHT;
            case "grave", "tilde", "backtick" -> GLFW.GLFW_KEY_GRAVE_ACCENT;
            case "minus" -> GLFW.GLFW_KEY_MINUS;
            case "equal", "equals" -> GLFW.GLFW_KEY_EQUAL;
            case "left_bracket", "lbracket" -> GLFW.GLFW_KEY_LEFT_BRACKET;
            case "right_bracket", "rbracket" -> GLFW.GLFW_KEY_RIGHT_BRACKET;
            case "backslash" -> GLFW.GLFW_KEY_BACKSLASH;
            case "semicolon" -> GLFW.GLFW_KEY_SEMICOLON;
            case "apostrophe", "quote" -> GLFW.GLFW_KEY_APOSTROPHE;
            case "comma" -> GLFW.GLFW_KEY_COMMA;
            case "period", "dot" -> GLFW.GLFW_KEY_PERIOD;
            case "slash" -> GLFW.GLFW_KEY_SLASH;
            default -> null;
        };
        if (keyCode != null) {
            return InputConstants.Type.KEYSYM.getOrCreate(keyCode);
        }
        try {
            return InputConstants.getKey("key.keyboard." + s.replace('_', '.'));
        } catch (Exception ignored) {
            return InputConstants.UNKNOWN;
        }
    }

    private static String sanitizeCategoryKey(String cat) {
        StringBuilder sb = new StringBuilder();
        String low = cat.toLowerCase(Locale.ROOT);
        for (int i = 0; i < low.length(); i++) {
            char c = low.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_') {
                sb.append(c);
            } else if (c == ' ' || c == '-' || c == '.') {
                sb.append('_');
            } else {
                // Для кириллицы и юникода добавляем стабильный hex-хэш символа
                sb.append(Integer.toHexString(c));
            }
        }
        return sb.isEmpty() ? "custom" : sb.toString();
    }

    private static String stripColorCodes(String s) {
        if (s == null) return "";
        return com.scriptcraft.util.TextFormat.format(s).getString();
    }
}
