package com.scriptcraft.client;

import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.StudioLivePacket;
import com.scriptcraft.screen.Anchor;
import com.scriptcraft.screen.BarDirection;
import com.scriptcraft.screen.BarElement;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.EntityElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.InputElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.ListRowStyle;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.SliderElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.screen.ToggleElement;
import com.scriptcraft.script.parser.BarValue;
import com.scriptcraft.script.parser.Tokenizer;
import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.script.runtime.VariableLists;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Визуальный редактор экранов (GUI Builder) внутри ScriptCraft Studio:
 * - автоматически находит все блоки {@code open screen} и {@code create hud} в открытом .sc скрипте
 *   и разделяет их на отдельные экраны для просмотра и редактирования;
 * - рендерит элементы 1-в-1 через {@link ElementRenderer};
 * - поддерживает перетаскивание мышкой, ресайз за 8 маркеров, сетку и привязку;
 * - содержит перемещаемые и сворачиваемые/скрываемые панели:
 *   1) Палитра элементов (+ Box, + Text, + Button, + Image, + Bar, + Slot, + Input, + Slider, + Toggle, + List),
 *   2) Слои в стиле Photoshop (видимость 👁, блокировка 🔒, фильтр по номеру слоя, порядок ▲/▼, дублирование/удаление),
 *   3) Инспектор свойств справа (3×3 якорь anchor, палитра цветов, градиент, скругление, тень, blur, run, tooltip и т.д.);
 * - генерирует чистый код {@code open screen} и обновляет блок прямо в активном скрипте.
 */
@OnlyIn(Dist.CLIENT)
public final class StudioGuiEditor {
    private static int BG_DARK = 0xFF0A0E15;
    private static int PANEL_BG = 0xF4131A26;
    private static int PANEL_HDR = 0xF8182130;
    private static int ROW_BG = 0xFF1B2434;
    private static int ROW_HOT = 0xFF263349;
    private static int ROW_SEL = 0xFF233856;
    private static int EDGE = 0xFF2B364A;
    private static int EDGE_HOT = 0xFF4A6084;
    private static int GOLD = 0xFFF0B85B;
    private static int ACCENT = 0xFF58A6FF;
    private static int GREEN = 0xFF4CC38A;
    private static int RED = 0xFFE56B6F;
    private static int TEXT = 0xFFE8EDF5;
    private static int MUTED = 0xFF8A96AA;

    public static void syncTheme() {
        BG_DARK = StudioTheme.codeBg();
        PANEL_BG = StudioTheme.surface();
        PANEL_HDR = StudioTheme.bar();
        ROW_BG = StudioTheme.row();
        ROW_HOT = StudioTheme.rowHot();
        ROW_SEL = StudioTheme.rowSel();
        EDGE = StudioTheme.edge();
        EDGE_HOT = StudioTheme.edgeHot();
        GOLD = StudioTheme.gold();
        ACCENT = StudioTheme.accent();
        GREEN = StudioTheme.green();
        RED = StudioTheme.red();
        TEXT = StudioTheme.text();
        MUTED = StudioTheme.muted();
    }

    private static final int TOP_BAR_H = 22;
    private static final Pattern SIZE_PAT = Pattern.compile("(\\d{1,4})x(\\d{1,4})");
    private static final Pattern OPTION_REF = Pattern.compile("\\{@([A-Za-z0-9_-]+)}");

    /** 10 индивидуальных клиентских слотов цвета на сеанс (перезаписывается только выбранный слот). */
    private static final int COLOR_SLOT_COUNT = 10;
    private static final int[] COLOR_SLOTS = new int[COLOR_SLOT_COUNT];
    private static final boolean[] COLOR_SLOT_USED = new boolean[COLOR_SLOT_COUNT];
    private static int activeColorSlot = -1;

    /** Базовые цвета Minecraft (&0 - &f) для быстрого выбора в палитре NanoVG. */
    private static final int[] VANILLA_COLORS = {
            0xFF000000, 0xFF0000AA, 0xFF00AA00, 0xFF00AAAA,
            0xFFAA0000, 0xFFAA00AA, 0xFFFFAA00, 0xFFAAAAAA,
            0xFF555555, 0xFF5555FF, 0xFF55FF55, 0xFF55FFFF,
            0xFFFF5555, 0xFFFF55FF, 0xFFFFFF55, 0xFFFFFFFF
    };
    private static final String[] VANILLA_CODES = {
            "&0", "&1", "&2", "&3", "&4", "&5", "&6", "&7",
            "&8", "&9", "&a", "&b", "&c", "&d", "&e", "&f"
    };

    private static String colorPickerField = null;
    private static int cpX, cpY;
    private static float cpHue = 0.58f, cpSat = 0.8f, cpBri = 0.9f, cpAlpha = 1.0f;
    private static int cpDragZone = 0; // 1 = SV square, 2 = Hue bar, 3 = Alpha bar

    private static boolean fontDropdownOpen = false;
    private static boolean fontDropdownForRow = false;
    private static int fontDropX, fontDropY, fontDropW;
    private static int fontDropScroll = 0;
    private static int fontDropMaxScroll = 0;
    private static final StudioScrollBar fontDropSb = new StudioScrollBar();
    private static final StudioScrollBar animDropSb = new StudioScrollBar();
    private static final List<HitBtn> fontDropHits = new ArrayList<>();

    private static String animDropdownCat = null; // "hover" | "enter" | "exit" | "idle" | "list" | "ease" | "text" | "row_text" | "cell_text" | "rw_text"
    private static int animDropX, animDropY, animDropW;
    private static int animDropScroll = 0;
    private static int animDropMaxScroll = 0;
    private static final List<HitBtn> animDropHits = new ArrayList<>();
    private static String animExitTestKey = "";
    private static long animExitTestStartMs = 0L;
    private static int animExitTestDurMs = 260;
    private static long scrAnimExitTestStartMs = 0L;
    private static int scrAnimExitTestDurMs = 260;

    // Плавающее модальное окно визуальной настройки строки списка, боксов и произвольных виджетов (v1.3.7)
    private static boolean rowModalOpen = false;
    private static int rowModalTab = 0; // 0 = Строка, 1 = Лево, 2 = Центр, 3 = Право, 4 = Виджеты
    private static int selectedRowWidgetIdx = 0;
    private static int rmX, rmY, rmW, rmH;
    private static int rmPvRowX, rmPvRowY, rmPvRowW, rmPvRowH;
    private static int rmPvRealW = 200, rmPvRealH = 20;
    private static float rmPvScale = 1.0f;
    private static final List<HitBtn> rowModalHits = new ArrayList<>();

    // Плавающий выборщик замены/оверлея ванильных меню (GUI) и HUD-ов (v1.4.0 / v1.5.3)
    private static boolean vanillaPickerOpen = false;
    private static boolean showVanillaBackdrop = true;
    private static boolean vanillaPickerOverlay = false;
    private static int vpX, vpY, vpW, vpH;
    private static final List<HitBtn> vanillaPickerHits = new ArrayList<>();

    private record VanillaTargetSpec(String id, String ru, String en, boolean isHud, String hidePart) {
    }

    private static final VanillaTargetSpec[] VANILLA_MENU_TARGETS = {
            new VanillaTargetSpec("pause", "ESC / Пауза", "ESC / Pause", false, ""),
            new VanillaTargetSpec("inventory", "Инвентарь (E)", "Inventory (E)", false, ""),
            new VanillaTargetSpec("creative_inventory", "Креатив (E)", "Creative (E)", false, ""),
            new VanillaTargetSpec("options", "Настройки", "Options", false, ""),
            new VanillaTargetSpec("controls", "Управление", "Controls", false, ""),
            new VanillaTargetSpec("video", "Графика", "Video Settings", false, ""),
            new VanillaTargetSpec("sound", "Музыка/звук", "Sound Settings", false, ""),
            new VanillaTargetSpec("language", "Язык", "Language", false, ""),
            new VanillaTargetSpec("resource_packs", "Ресурспаки", "Resource Packs", false, ""),
            new VanillaTargetSpec("skin_customization", "Скин", "Skin Custom.", false, ""),
            new VanillaTargetSpec("chat_settings", "Настр. чата", "Chat Settings", false, ""),
            new VanillaTargetSpec("accessibility", "Спец. возм.", "Accessibility", false, ""),
            new VanillaTargetSpec("mouse_settings", "Мышь", "Mouse Settings", false, ""),
            new VanillaTargetSpec("lan", "Открыть LAN", "Open to LAN", false, ""),
            new VanillaTargetSpec("chat", "Чат (T)", "Chat (T)", false, ""),
            new VanillaTargetSpec("chest", "Сундук", "Chest", false, ""),
            new VanillaTargetSpec("crafting", "Верстак", "Crafting", false, ""),
            new VanillaTargetSpec("furnace", "Печь", "Furnace", false, ""),
            new VanillaTargetSpec("anvil", "Наковальня", "Anvil", false, ""),
            new VanillaTargetSpec("enchanting", "Чародейство", "Enchanting", false, ""),
            new VanillaTargetSpec("villager", "Торговец", "Villager", false, ""),
            new VanillaTargetSpec("death", "Экран смерти", "Death Screen", false, ""),
            new VanillaTargetSpec("advancements", "Достижения (L)", "Advancements", false, ""),
            new VanillaTargetSpec("stats", "Статистика", "Statistics", false, ""),
            new VanillaTargetSpec("social", "Соц. меню (P)", "Social (P)", false, ""),
            new VanillaTargetSpec("book", "Книга", "Book", false, ""),
            new VanillaTargetSpec("sign", "Табличка", "Sign", false, ""),
            new VanillaTargetSpec("sleep", "Кровать", "Bed / Sleep", false, "")
    };

    private static final VanillaTargetSpec[] VANILLA_HUD_TARGETS = {
            new VanillaTargetSpec("tab", "TAB список", "TAB List", true, ""),
            new VanillaTargetSpec("hud_hotbar", "Хотбар", "Hotbar", true, "hotbar"),
            new VanillaTargetSpec("hud_vitals", "HP / Голод / XP", "Vitals HUD", true, "vitals"),
            new VanillaTargetSpec("hud_bossbar", "Боссбар", "Bossbar", true, "bossbar"),
            new VanillaTargetSpec("hud_scoreboard", "Скорборд", "Scoreboard", true, "scoreboard"),
            new VanillaTargetSpec("hud_crosshair", "Прицел", "Crosshair", true, "crosshair"),
            new VanillaTargetSpec("hud_debug", "F3 Отладка", "F3 Debug", true, "debug"),
            new VanillaTargetSpec("hud_loading", "Загрузка рес.", "Loading Screen", true, "resource_overlay")
    };

    private static boolean isVanillaHudTarget(String id) {
        if (id == null || id.isEmpty()) return false;
        for (VanillaTargetSpec s : VANILLA_HUD_TARGETS) {
            if (s.id.equals(id)) return true;
        }
        return false;
    }

    private static String vanillaHidePartFor(String id) {
        for (VanillaTargetSpec s : VANILLA_HUD_TARGETS) {
            if (s.id.equals(id)) return s.hidePart;
        }
        return "";
    }

    private static String vanillaShortLabel(String id) {
        if (id == null || id.isEmpty()) return tr("Нет", "None");
        for (VanillaTargetSpec s : VANILLA_MENU_TARGETS) {
            if (s.id.equals(id)) return tr(s.ru, s.en);
        }
        for (VanillaTargetSpec s : VANILLA_HUD_TARGETS) {
            if (s.id.equals(id)) return tr(s.ru, s.en);
        }
        return id;
    }

    private static void writeActiveColorSlot(int argb) {
        if (argb == 0 || activeColorSlot < 0 || activeColorSlot >= COLOR_SLOT_COUNT) return;
        int norm = (argb >>> 24) == 0 ? (argb | 0xFF000000) : argb;
        COLOR_SLOTS[activeColorSlot] = norm;
        COLOR_SLOT_USED[activeColorSlot] = true;
    }

    /** Настройки визуального бокса одной колонки строки списка (left / mid / right). */
    public static final class CellBoxNode {
        public boolean enabled = false;
        public int bg = 0;
        public int border = 0;
        public int radius = 3;
        public int padX = 4;
        public int textColor = 0;
        public String textAnim = "";

        public CellBoxNode copy() {
            CellBoxNode c = new CellBoxNode();
            c.copyFrom(this);
            return c;
        }

        public void copyFrom(CellBoxNode other) {
            this.enabled = other.enabled;
            this.bg = other.bg;
            this.border = other.border;
            this.radius = other.radius;
            this.padX = other.padX;
            this.textColor = other.textColor;
            this.textAnim = other.textAnim == null ? "" : other.textAnim;
        }

        public void reset() {
            this.enabled = false;
            this.bg = 0;
            this.border = 0;
            this.radius = 3;
            this.padX = 4;
            this.textColor = 0;
            this.textAnim = "";
        }

        public boolean isEmpty() {
            return !enabled && bg == 0 && border == 0 && textColor == 0 && (textAnim == null || textAnim.isEmpty());
        }

        public ListRowStyle.CellBox toCellBox() {
            if (isEmpty()) return ListRowStyle.EMPTY_CELL;
            return new ListRowStyle.CellBox(enabled, bg, border, radius, padX, textColor, textAnim == null ? "" : textAnim);
        }
    }

    /** Произвольный вложенный суб-виджет внутри строки списка (box, text, image, item, player, entity, bar). */
    public static final class RowWidgetNode {
        public String kind = "box";
        public int x = 4;
        public int y = 2;
        public int w = 48;
        public int h = 16;
        public String value = "";
        public int color = 0x661E293B;
        public int border = 0x9938BDF8;
        public int radius = 3;
        public float scale = 1.0f;
        public float spinSpeed = 0f;
        public boolean lookCursor = false;
        public String textAnim = "";

        public RowWidgetNode copy() {
            RowWidgetNode c = new RowWidgetNode();
            c.kind = kind;
            c.x = x;
            c.y = y;
            c.w = w;
            c.h = h;
            c.value = value;
            c.color = color;
            c.border = border;
            c.radius = radius;
            c.scale = scale;
            c.spinSpeed = spinSpeed;
            c.lookCursor = lookCursor;
            c.textAnim = textAnim;
            return c;
        }

        public static RowWidgetNode createDefault(String kind) {
            RowWidgetNode w = new RowWidgetNode();
            w.kind = ListRowStyle.RowWidget.normalizeKind(kind);
            switch (w.kind) {
                case "box" -> { w.x = 6; w.y = 2; w.w = 64; w.h = 18; w.color = 0x881E293B; w.border = 0xCC38BDF8; w.radius = 4; }
                case "text" -> { w.x = 12; w.y = 4; w.w = 84; w.h = 12; w.value = "&eНовый текст"; w.color = 0xFFFFFFFF; w.border = 0; w.radius = 0; }
                case "image" -> { w.x = 6; w.y = 2; w.w = 18; w.h = 18; w.value = "minecraft:textures/item/diamond.png"; w.color = 0xFFFFFFFF; w.border = 0; }
                case "item" -> { w.x = 6; w.y = 2; w.w = 16; w.h = 16; w.value = "diamond_sword"; w.color = 0xFFFFFFFF; w.border = 0; }
                case "player" -> { w.x = 8; w.y = 1; w.w = 26; w.h = 30; w.value = "%player%"; w.color = 0xFFFFFFFF; w.border = 0; w.scale = 1.0f; w.spinSpeed = 45f; w.lookCursor = false; }
                case "entity" -> { w.x = 8; w.y = 1; w.w = 26; w.h = 30; w.value = "minecraft:zombie"; w.color = 0xFFFFFFFF; w.border = 0; w.scale = 1.0f; w.spinSpeed = 45f; w.lookCursor = false; }
                case "bar" -> { w.x = 10; w.y = 8; w.w = 60; w.h = 6; w.value = "75/100"; w.color = 0xFF22C55E; w.border = 0xCC0B1120; w.radius = 3; }
            }
            return w;
        }

        public ListRowStyle.RowWidget toRowWidget(java.util.function.UnaryOperator<String> sub) {
            String val = value == null ? "" : sub.apply(value);
            if ("player".equals(kind) && val.contains("%player%")) {
                String selfName = Minecraft.getInstance().player != null
                        ? Minecraft.getInstance().player.getGameProfile().getName() : "self";
                val = val.replace("%player%", selfName);
            }
            return new ListRowStyle.RowWidget(kind, x, y, w, h, val, color, border, radius, scale, spinSpeed, lookCursor, textAnim);
        }
    }

    /** Описание одной строки внутри {@code list} в визуальном редакторе. */
    public static final class ListRowNode {
        public ListElement.RowKind kind = ListElement.RowKind.NORMAL;
        public String text = "";
        public String midText = "";
        public String rightText = "";
        public String icon = "";
        public int iconCount = 1;
        public String head = "";
        public String badge = "";
        public int badgeColor = 0xFFF59E0B;
        public String barSpec = "";
        public int barColor = 0xFF3B82F6;
        public String buttonLabel = "";
        public String buttonRun = "";
        public int customWidth = 0;
        public int customHeight = 0;
        public byte align = ListElement.ALIGN_INHERIT;
        public byte state = ListElement.STATE_NORMAL;
        public int rowColor = 0;
        public int rowGrad = 0;
        public int rowBorder = 0;
        public int rowRadius = 0;
        public int rowAccent = 0;
        public int rowHoverColor = 0;
        public String textAnim = "";
        public float textSpeed = 1.0f;
        public boolean textLoop = false;
        public final CellBoxNode leftBox = new CellBoxNode();
        public final CellBoxNode midBox = new CellBoxNode();
        public final CellBoxNode rightBox = new CellBoxNode();
        public final List<RowWidgetNode> widgets = new ArrayList<>();
        public String tooltip = "";
        public String runAction = "";
        public boolean isFunctionCall = false;
        public String hoverSound = "";
        public double hoverVolume = 0.45;
        public double hoverPitch = 1.0;
        public String clickableOverride = ""; // "" (auto/inherit), "true", "false"
        public String clickSound = "";        // "" (inherit), "none", or sound id
        public String hoverRun = "";
        public boolean hoverIsFn = false;
        public boolean keepOpen = false;
        public String font = "";
        public int fontSize = 0;

        public CellBoxNode boxForTab(int tab) {
            return switch (tab) {
                case 1 -> leftBox;
                case 2 -> midBox;
                case 3 -> rightBox;
                default -> null;
            };
        }

        public boolean hasCustomVisual() {
            return rowColor != 0 || rowGrad != 0 || rowBorder != 0 || rowRadius > 0
                    || rowAccent != 0 || rowHoverColor != 0
                    || !textAnim.isEmpty() || !leftBox.isEmpty() || !midBox.isEmpty() || !rightBox.isEmpty()
                    || !widgets.isEmpty();
        }

        public void copyVisualStyleFrom(ListRowNode src) {
            this.rowColor = src.rowColor;
            this.rowGrad = src.rowGrad;
            this.rowBorder = src.rowBorder;
            this.rowRadius = src.rowRadius;
            this.rowAccent = src.rowAccent;
            this.rowHoverColor = src.rowHoverColor;
            this.textAnim = src.textAnim;
            this.textSpeed = src.textSpeed;
            this.textLoop = src.textLoop;
            this.leftBox.copyFrom(src.leftBox);
            this.midBox.copyFrom(src.midBox);
            this.rightBox.copyFrom(src.rightBox);
            this.widgets.clear();
            for (RowWidgetNode w : src.widgets) this.widgets.add(w.copy());
            this.font = src.font;
            this.fontSize = src.fontSize;
        }

        public ListRowNode copy() {
            ListRowNode c = new ListRowNode();
            c.kind = kind;
            c.text = text;
            c.midText = midText;
            c.rightText = rightText;
            c.icon = icon;
            c.iconCount = iconCount;
            c.head = head;
            c.badge = badge;
            c.badgeColor = badgeColor;
            c.barSpec = barSpec;
            c.barColor = barColor;
            c.buttonLabel = buttonLabel;
            c.buttonRun = buttonRun;
            c.customWidth = customWidth;
            c.customHeight = customHeight;
            c.align = align;
            c.state = state;
            c.rowColor = rowColor;
            c.rowGrad = rowGrad;
            c.rowBorder = rowBorder;
            c.rowRadius = rowRadius;
            c.rowAccent = rowAccent;
            c.rowHoverColor = rowHoverColor;
            c.textAnim = textAnim;
            c.textSpeed = textSpeed;
            c.textLoop = textLoop;
            c.leftBox.copyFrom(leftBox);
            c.midBox.copyFrom(midBox);
            c.rightBox.copyFrom(rightBox);
            for (RowWidgetNode w : widgets) c.widgets.add(w.copy());
            c.tooltip = tooltip;
            c.runAction = runAction;
            c.isFunctionCall = isFunctionCall;
            c.hoverSound = hoverSound;
            c.hoverVolume = hoverVolume;
            c.hoverPitch = hoverPitch;
            c.clickableOverride = clickableOverride;
            c.clickSound = clickSound;
            c.hoverRun = hoverRun;
            c.hoverIsFn = hoverIsFn;
            c.keepOpen = keepOpen;
            c.font = font;
            c.fontSize = fontSize;
            return c;
        }

        public ListElement.Row toPreviewRow(String sampleIdx, String sampleVal) {
            java.util.function.UnaryOperator<String> sub = s -> {
                if (s == null || s.isEmpty()) return "";
                String r = s;
                if (sampleIdx != null) r = r.replace("%loop-index%", sampleIdx);
                if (sampleVal != null) r = r.replace("%loop-value%", sampleVal);
                return colorize(r);
            };
            float prog = barSpec.isBlank() ? -1f : VariableLists.parseBarSpec(
                    sampleVal != null ? barSpec.replace("%loop-value%", sampleVal).replace("%loop-index%", sampleIdx) : barSpec);
            if (!barSpec.isBlank() && prog < 0f) prog = 0.65f;
            StringBuilder rowExtra = new StringBuilder();
            if (!font.isEmpty() && !"default".equalsIgnoreCase(font)) {
                rowExtra.append("fnt=").append(font.strip().replace(';', '_'));
            }
            if (fontSize > 0) {
                if (!rowExtra.isEmpty()) rowExtra.append(';');
                rowExtra.append("fsz=").append(fontSize);
            }
            List<ListRowStyle.RowWidget> pvWidgets = new ArrayList<>(widgets.size());
            for (RowWidgetNode w : widgets) {
                pvWidgets.add(w.toRowWidget(sub));
            }
            ListRowStyle style = new ListRowStyle(
                    sub.apply(midText), rowGrad, rowBorder, rowRadius > 0 ? rowRadius : -1, rowAccent, rowHoverColor,
                    textAnim, textSpeed, textLoop,
                    leftBox.toCellBox(), midBox.toCellBox(), rightBox.toCellBox(), pvWidgets);
            style.appendTags(rowExtra);
            String packedAct = ScreenMeta.pack("", keepOpen, "", false, "", rowExtra.toString(), runAction);
            String packedBtn = buttonRun.isEmpty() ? "" : ScreenMeta.pack("", keepOpen, "", false, buttonRun);
            return new ListElement.Row(
                    kind,
                    sub.apply(text),
                    sub.apply(rightText),
                    sub.apply(icon),
                    iconCount,
                    sub.apply(head),
                    sub.apply(badge),
                    badgeColor,
                    prog,
                    barColor,
                    sub.apply(buttonLabel),
                    packedBtn,
                    customWidth,
                    customHeight,
                    align,
                    state,
                    rowColor,
                    sub.apply(tooltip),
                    packedAct
            );
        }
    }

    /** Описание одного элемента на холсте. */
    public static final class GuiNode {
        public String kind = "box"; // box, text, button, image, bar, slot, input, slider, toggle, list, entity, player, raw
        public String id = "";
        public int x = 0;
        public int y = 0;
        public int w = 100;
        public int h = 40;
        public Anchor anchor = Anchor.CENTER;
        public int layer = 0;
        public int color = 0xFFFFFFFF;
        public boolean colorSet = false;

        // Primary content
        public String text = ""; // text, button label, image texture, slot item, slider/toggle label, bar text, entity id / player skin
        public boolean shadow = false;

        // Design, Font & Text Layout (v1.1.5+)
        public String design = "vanilla"; // "vanilla" | "nanovg"
        public String font = "";          // "", "default", "alt", "illageralt", "uniform", or custom .ttf/.otf
        public byte hAlign = ScreenMeta.ALIGN_AUTO;
        public byte vAlign = ScreenMeta.VALIGN_AUTO;
        public int wrapWidth = 0;
        public int fontSize = 0;

        // UI Animations (v1.1.9+)
        public String hoverAnim = "";
        public String enterAnim = "";
        public String exitAnim = "";
        public String idleAnim = "";
        public String listAnim = "";
        public String textAnim = "";
        public float textSpeed = 1.0f;
        public boolean textLoop = false;
        public int animInMs = UiAnimEngine.DEFAULT_IN_MS;
        public int animOutMs = UiAnimEngine.DEFAULT_OUT_MS;
        public int animHoverMs = UiAnimEngine.DEFAULT_HOVER_MS;
        public int animDelayMs = 0;
        public int hoverDelayMs = -1;
        public int exitDelayMs = -1;
        public int idleDelayMs = -1;
        public int textDelayMs = -1;
        public int listDelayMs = -1;
        public float animAmp = 1.0f;
        public float hoverAmp = 0f;
        public float enterAmp = 0f;
        public float exitAmp = 0f;
        public float idleAmp = 0f;
        public float textAmp = 0f;
        public float listAmp = 0f;
        public float animSpeed = 1.0f;
        public float hoverSpeed = 0f;
        public float idleSpeed = 0f;
        public float listSpeed = 0f;
        public int animColor = 0;
        public String animEase = "";
        public String animAfter = "";
        public int animStayMs = 0;
        public int animStaggerMs = 0;

        public boolean hasAnyAnim() {
            return !hoverAnim.isEmpty() || !enterAnim.isEmpty() || !exitAnim.isEmpty()
                    || !idleAnim.isEmpty() || !listAnim.isEmpty() || !textAnim.isEmpty()
                    || !animAfter.isEmpty() || animStayMs > 0 || animStaggerMs > 0;
        }

        // Box / Style properties
        public int styleBg = 0;
        public boolean styleChanged = false;
        public int boxGrad = 0;
        public int boxBorder = 0;
        public int boxBorderW = 1;
        public int boxRadius = 0;
        public boolean boxHoriz = false;
        public boolean boxBlur = false;
        public boolean boxFullscreen = false;

        // Image / Sprite properties
        public int texW = 0;
        public int texH = 0;
        public int frames = 1;
        public int fps = 8;
        public double scale = 1.0;
        public double hoverScale = 1.0;
        public double rotation = 0.0;
        public boolean followCursor = false;
        public int hoverCircle = 0;
        public int hoverCircleColor = 0x38BDF8;

        // Entity / Player 3D Render properties
        public String entSkin = "";
        public EntityElement.ModelStyle entModelStyle = EntityElement.ModelStyle.AUTO;
        public boolean entOverlay = true;
        public boolean entTranslucent = true;
        public String entGlow = "";
        public String entCape = "";
        public String entLayers = "";
        public int entSkinFps = 0;
        public double entScale = 0.0; // 0 = auto-fit to WxH
        public double entYaw = 0.0;
        public double entPitch = 0.0;
        public double entRoll = 0.0;
        public double entSpinSpeed = 0.0; // >0 right, <0 left
        public EntityElement.LookMode entLookMode = EntityElement.LookMode.NONE;
        public int entLookX = 0;
        public int entLookY = 0;
        public boolean entClip = false;
        public boolean entBaby = false;
        public boolean entSneaking = false;
        public boolean entWalk = false;
        public boolean entNametag = false;
        public String entNbt = "";
        public String entAnim = "";
        public String entWeapon = "";
        public String entOffhand = "";
        public String entHelmet = "";
        public String entChestplate = "";
        public String entLeggings = "";
        public String entBoots = "";

        // Slot properties
        public SlotElement.Content slotContent = SlotElement.Content.ITEM;
        public int slotCount = 1;
        public boolean slotFrame = true;

        // Bar properties
        public String barValue = "75";
        public String barMax = "100";
        public BarDirection barDir = BarDirection.LEFT_TO_RIGHT;
        public int barBgColor = 0x80000000;
        public String barFillTex = "";
        public String barBgTex = "";
        public boolean barSmooth = false;
        public boolean barTrail = false;
        public String barStyle = "";
        public int barSegments = 10;
        public int barThickness = 0;
        public int barColor2 = 0;
        public int barBorder = 0;
        public int barBorderW = 1;
        public int barRadius = -1;
        public int barTrailColor = 0;
        public boolean barShimmer = false;
        public boolean barStripes = false;
        public boolean barPulseLow = false;
        public boolean barGlow = false;
        public int marqueeSpeed = 0;

        // Input / Slider / Toggle / Button design
        public String inputValue = "";
        public String placeholder = "";
        public int maxLength = 64;
        public double sliderMin = 0;
        public double sliderMax = 100;
        public double sliderVal = 50;
        public double sliderStep = 1;
        public boolean sliderShowValue = true;
        public boolean toggleChecked = false;
        public String widgetStyle = "";
        public int knobColor = 0;
        public int trackColor = 0;
        public int focusColor = 0;
        public boolean inputAutofocus = false;

        // List properties
        public String listHeader = "";
        public String listFrom = "";
        public String listEmptyText = "";
        public String listColumns = "";
        public boolean listHoriz = false;
        public boolean listSelect = false;
        public boolean listNoScrollbar = false;
        public int listRowHeight = ListElement.ROW;
        public int listSpacing = 0;
        public double listScale = 1.0;
        public byte listAlign = ListElement.ALIGN_LEFT;
        public int listBgColor = ListElement.DEFAULT_BG;
        public int listBorderColor = ListElement.DEFAULT_BORDER;
        public final List<ListRowNode> listRows = new ArrayList<>();

        // Live PiP Perspective (Camera / Mirror) properties (v1.5.6–1.5.9, 3D World Screens)
        public String camFrom = "0 70 0";
        public String camLookAt = "";
        public double camYaw = 0.0;
        public double camPitch = 15.0;
        public boolean camHasAngles = false;
        public String camMirrorMode = "auto"; // "auto" | "offset" | "pos"
        public String camOffset = "0 0 0";
        public double camFov = 75.0;
        public int camFps = 15;
        public String camRes = "256x160";
        public double camMaxDist = 32.0;
        public String camFilter = "crt";
        public String camLabel = "";

        // Actions & meta
        public String runAction = ""; // "", "close", "/cmd", "Func(player)"
        public boolean isFunctionCall = false;
        public String hoverSound = "";
        public double hoverVolume = 0.45;
        public double hoverPitch = 1.0;
        public String clickableOverride = ""; // "" (auto/inherit), "true", "false"
        public String clickSound = "";        // "" (inherit), "none", or sound id
        public String group = "";             // логическая группа элементов (group "chat_panel")
        public boolean draggable = false;     // можно ли перетаскивать элемент / группу игроком
        public boolean dragHandle = false;    // элемент-ручка перетаскивания группы (drag_handle)
        public String hoverRun = "";
        public boolean hoverIsFn = false;
        public boolean keepOpen = false;
        public String hotkey = "";
        public String tooltip = "";
        public boolean scriptHidden = false;
        public boolean scriptDisabled = false;

        // Photoshop Layer states (editor-only)
        public boolean editorVisible = true;
        public boolean editorLocked = false;

        // Preserved script comments above this element or raw unparsed line
        public final List<String> leadingComments = new ArrayList<>();
        public String rawUnparsedLine = null;
        /** 0-based индекс строки этого элемента в открытом ScriptDocument (для совместного редактирования). */
        public int sourceLine = -1;

        public GuiNode copy() {
            GuiNode c = new GuiNode();
            c.kind = kind;
            c.id = id;
            c.x = x;
            c.y = y;
            c.w = w;
            c.h = h;
            c.anchor = anchor;
            c.layer = layer;
            c.color = color;
            c.colorSet = colorSet;
            c.text = text;
            c.shadow = shadow;
            c.design = design;
            c.font = font;
            c.hAlign = hAlign;
            c.vAlign = vAlign;
            c.wrapWidth = wrapWidth;
            c.fontSize = fontSize;
            c.hoverAnim = hoverAnim;
            c.enterAnim = enterAnim;
            c.exitAnim = exitAnim;
            c.idleAnim = idleAnim;
            c.listAnim = listAnim;
            c.textAnim = textAnim;
            c.textSpeed = textSpeed;
            c.textLoop = textLoop;
            c.animInMs = animInMs;
            c.animOutMs = animOutMs;
            c.animHoverMs = animHoverMs;
            c.animDelayMs = animDelayMs;
            c.hoverDelayMs = hoverDelayMs;
            c.exitDelayMs = exitDelayMs;
            c.idleDelayMs = idleDelayMs;
            c.textDelayMs = textDelayMs;
            c.listDelayMs = listDelayMs;
            c.animAmp = animAmp;
            c.hoverAmp = hoverAmp;
            c.enterAmp = enterAmp;
            c.exitAmp = exitAmp;
            c.idleAmp = idleAmp;
            c.textAmp = textAmp;
            c.listAmp = listAmp;
            c.animSpeed = animSpeed;
            c.hoverSpeed = hoverSpeed;
            c.idleSpeed = idleSpeed;
            c.listSpeed = listSpeed;
            c.animColor = animColor;
            c.animEase = animEase;
            c.animAfter = animAfter;
            c.animStayMs = animStayMs;
            c.animStaggerMs = animStaggerMs;
            c.styleBg = styleBg;
            c.styleChanged = styleChanged;
            c.boxGrad = boxGrad;
            c.boxBorder = boxBorder;
            c.boxBorderW = boxBorderW;
            c.boxRadius = boxRadius;
            c.boxHoriz = boxHoriz;
            c.boxBlur = boxBlur;
            c.boxFullscreen = boxFullscreen;
            c.texW = texW;
            c.texH = texH;
            c.frames = frames;
            c.fps = fps;
            c.scale = scale;
            c.hoverScale = hoverScale;
            c.rotation = rotation;
            c.followCursor = followCursor;
            c.hoverCircle = hoverCircle;
            c.hoverCircleColor = hoverCircleColor;
            c.entSkin = entSkin;
            c.entModelStyle = entModelStyle;
            c.entOverlay = entOverlay;
            c.entTranslucent = entTranslucent;
            c.entGlow = entGlow;
            c.entCape = entCape;
            c.entLayers = entLayers;
            c.entSkinFps = entSkinFps;
            c.entScale = entScale;
            c.entYaw = entYaw;
            c.entPitch = entPitch;
            c.entRoll = entRoll;
            c.entSpinSpeed = entSpinSpeed;
            c.entLookMode = entLookMode;
            c.entLookX = entLookX;
            c.entLookY = entLookY;
            c.entClip = entClip;
            c.entBaby = entBaby;
            c.entSneaking = entSneaking;
            c.entWalk = entWalk;
            c.entNametag = entNametag;
            c.entNbt = entNbt;
            c.entAnim = entAnim;
            c.entWeapon = entWeapon;
            c.entOffhand = entOffhand;
            c.entHelmet = entHelmet;
            c.entChestplate = entChestplate;
            c.entLeggings = entLeggings;
            c.entBoots = entBoots;
            c.slotContent = slotContent;
            c.slotCount = slotCount;
            c.slotFrame = slotFrame;
            c.barValue = barValue;
            c.barMax = barMax;
            c.barDir = barDir;
            c.barBgColor = barBgColor;
            c.barFillTex = barFillTex;
            c.barBgTex = barBgTex;
            c.barSmooth = barSmooth;
            c.barTrail = barTrail;
            c.barStyle = barStyle;
            c.barSegments = barSegments;
            c.barThickness = barThickness;
            c.barColor2 = barColor2;
            c.barBorder = barBorder;
            c.barBorderW = barBorderW;
            c.barRadius = barRadius;
            c.barTrailColor = barTrailColor;
            c.barShimmer = barShimmer;
            c.barStripes = barStripes;
            c.barPulseLow = barPulseLow;
            c.barGlow = barGlow;
            c.marqueeSpeed = marqueeSpeed;
            c.camFrom = camFrom;
            c.camLookAt = camLookAt;
            c.camYaw = camYaw;
            c.camPitch = camPitch;
            c.camHasAngles = camHasAngles;
            c.camMirrorMode = camMirrorMode;
            c.camOffset = camOffset;
            c.camFov = camFov;
            c.camFps = camFps;
            c.camRes = camRes;
            c.camMaxDist = camMaxDist;
            c.camFilter = camFilter;
            c.camLabel = camLabel;
            c.inputValue = inputValue;
            c.placeholder = placeholder;
            c.maxLength = maxLength;
            c.sliderMin = sliderMin;
            c.sliderMax = sliderMax;
            c.sliderVal = sliderVal;
            c.sliderStep = sliderStep;
            c.sliderShowValue = sliderShowValue;
            c.toggleChecked = toggleChecked;
            c.widgetStyle = widgetStyle;
            c.knobColor = knobColor;
            c.trackColor = trackColor;
            c.focusColor = focusColor;
            c.inputAutofocus = inputAutofocus;
            c.listHeader = listHeader;
            c.listFrom = listFrom;
            c.listEmptyText = listEmptyText;
            c.listColumns = listColumns;
            c.listHoriz = listHoriz;
            c.listSelect = listSelect;
            c.listNoScrollbar = listNoScrollbar;
            c.listRowHeight = listRowHeight;
            c.listSpacing = listSpacing;
            c.listScale = listScale;
            c.listAlign = listAlign;
            c.listBgColor = listBgColor;
            c.listBorderColor = listBorderColor;
            for (ListRowNode r : listRows) c.listRows.add(r.copy());
            c.runAction = runAction;
            c.isFunctionCall = isFunctionCall;
            c.hoverSound = hoverSound;
            c.hoverVolume = hoverVolume;
            c.hoverPitch = hoverPitch;
            c.clickableOverride = clickableOverride;
            c.clickSound = clickSound;
            c.group = group;
            c.draggable = draggable;
            c.dragHandle = dragHandle;
            c.hoverRun = hoverRun;
            c.hoverIsFn = hoverIsFn;
            c.keepOpen = keepOpen;
            c.hotkey = hotkey;
            c.tooltip = tooltip;
            c.scriptHidden = scriptHidden;
            c.scriptDisabled = scriptDisabled;
            c.editorVisible = editorVisible;
            c.editorLocked = editorLocked;
            c.rawUnparsedLine = rawUnparsedLine;
            c.sourceLine = sourceLine;
            return c;
        }
    }

    /** Один найденный (или созданный) экран внутри скрипта. */
    public static final class ParsedScreenBlock {
        public boolean isHud = false;
        public boolean isWorldScreen = false;
        public String title = "Меню";
        public String targetClause = "to player";
        public boolean dimBackground = true;
        // Настройки 3D-экрана (create world screen)
        public String worldPosClause = "at location of player ~~ vector(0, 1.65, 3.5)";
        public String worldRotClause = "yaw (yaw of player + 180)";
        public float worldWidth = 3.0f;
        public float worldHeight = 2.0f;
        public int worldResW = 360;
        public int worldResH = 240;
        public float worldDistance = 10.0f;
        public boolean worldDoubleSided = true;
        public byte worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE;
        public float worldSpinSpeed = 45.0f;
        public String worldClickMode = "";  // "" (auto), "all", "none", or "button,list,..."
        public String worldClickSound = ""; // "" (default), "none", or sound id
        // Общие анимации всего экрана целиком (появление / цикл / закрытие)
        public String enterAnim = "";
        public String idleAnim = "";
        public String exitAnim = "";
        public int animInMs = 320;
        public int animOutMs = 260;
        public float animAmp = 1.0f;
        public String animEase = "";
        public String vanillaReplace = ""; // "", "pause", "chat", "inventory", "options", "chest", "tab", ...
        public boolean vanillaOverlayMode = false; // true = overlay screen "..." on vanilla <menu>: (не отменяет ванильное меню)
        // Настройки Look-HUD (create hud ... on_look <kind> ["<filter>"] [range R] [radius r] [above_target]):
        public String lookKind = ""; // "", "any", "block", "player", "entity", "npc", "location"
        public String lookFilter = "";
        public float lookRange = 6.0f;
        public float lookRadius = 1.5f;
        public boolean lookAboveTarget = false;
        public float lookOffsetY = 0.7f;
        public String contextName = ""; // например "function TdOpenMenu" или "command /menu"
        public int headerLine = -1;     // 0-based индекс строки "open screen ...:" (-1 для нового экрана)
        public int bodyStartLine = -1;  // 0-based первая строка тела
        public int bodyEndLine = -1;    // 0-based индекс строки после тела (exclusive)
        public String headerIndent = "\t";
        public String bodyIndent = "\t\t";
        public final List<GuiNode> nodes = new ArrayList<>();

        public String displayName(int index, int total) {
            String kindTag = isWorldScreen ? "3D " : (vanillaOverlayMode ? "OVR " : (isHud ? (lookKind != null && !lookKind.isEmpty() ? "LOOK-HUD " : "HUD ") : ""));
            String ctx = contextName.isEmpty() ? "" : " · " + contextName;
            String ln = headerLine >= 0 ? " (:" + (headerLine + 1) + ")" : " (new)";
            return "#" + (index + 1) + "/" + total + " " + kindTag + "\"" + title + "\"" + ctx + ln;
        }
    }

    /** Плавающее окно инструментария (перемещаемое и сворачиваемое/скрываемое). */
    private static final class FloatingDock {
        final String id;
        int x, y, w, h;
        boolean open = true;
        boolean collapsed = false;
        boolean placed = false;
        int scroll = 0;
        int maxScroll = 0;
        int horizScroll = 0;
        int maxHorizScroll = 0;
        final StudioScrollBar vScroll = new StudioScrollBar();

        FloatingDock(String id, int w, int h) {
            this.id = id;
            this.w = w;
            this.h = h;
        }

        int currentH() {
            return collapsed ? 20 : h;
        }
    }

    private static final class HitBtn {
        final int x, y, w, h;
        final String id;
        final String tip;

        HitBtn(int x, int y, int w, int h, String id, String tip) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.id = id;
            this.tip = tip;
        }
    }

    private static final class LayerRowHit {
        final int x, y, w, h;
        final boolean isGroupHeader;
        final String groupName;
        final int nodeIndex;
        final int dragX, badgeX, badgeW, eyeX, lockX, ejectX, dragTogX;

        LayerRowHit(int x, int y, int w, int h, int nodeIndex, String groupName,
                    int dragX, int badgeX, int badgeW, int eyeX, int lockX, int ejectX) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.isGroupHeader = false;
            this.groupName = groupName == null ? "" : groupName;
            this.nodeIndex = nodeIndex;
            this.dragX = dragX;
            this.badgeX = badgeX;
            this.badgeW = badgeW;
            this.eyeX = eyeX;
            this.lockX = lockX;
            this.ejectX = ejectX;
            this.dragTogX = -1;
        }

        static LayerRowHit groupHeader(int x, int y, int w, int h, String groupName,
                                       int chevX, int dragTogX, int ungroupX, int eyeX, int lockX) {
            return new LayerRowHit(x, y, w, h, true, groupName, chevX, dragTogX, ungroupX, eyeX, lockX);
        }

        private LayerRowHit(int x, int y, int w, int h, boolean isGroupHeader, String groupName,
                            int chevX, int dragTogX, int ungroupX, int eyeX, int lockX) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.isGroupHeader = isGroupHeader;
            this.groupName = groupName == null ? "" : groupName;
            this.nodeIndex = -1;
            this.dragX = chevX;
            this.badgeX = -1;
            this.badgeW = 0;
            this.eyeX = eyeX;
            this.lockX = lockX;
            this.ejectX = ungroupX;
            this.dragTogX = dragTogX;
        }
    }

    private record LayerDisplayRow(boolean isGroupHeader, String groupName, int nodeIndex, List<Integer> groupMembers) {
    }

    private enum DragMode {
        NONE,
        DOCK_MOVE,
        DOCK_RESIZE,
        LAYERS_HSCROLL,
        LAYER_REORDER,
        CANVAS_PAN,
        MARQUEE,
        ROW_WIDGET_MOVE,
        NODE_MOVE,
        NODE_N, NODE_S, NODE_E, NODE_W, NODE_NE, NODE_NW, NODE_SE, NODE_SW
    }

    // Состояние редактора
    private static String parsedDocName = "";
    private static String parsedDocSnapshot = "";
    private static final List<ParsedScreenBlock> screens = new ArrayList<>();
    private static int activeScreenIdx = 0;
    private static int selectedNodeIdx = -1;
    private static final Set<Integer> selectedNodes = new LinkedHashSet<>();
    private static final List<GuiNode> CLIPBOARD = new ArrayList<>();
    private static boolean dirtyOnCanvas = false;
    private static final Map<String, String> fileOptions = new LinkedHashMap<>();

    // Undo / Redo стек для текущего экрана на холсте
    private static final Deque<List<GuiNode>> undoStack = new ArrayDeque<>();
    private static final Deque<List<GuiNode>> redoStack = new ArrayDeque<>();

    // Настройки холста
    private static float canvasZoom = 1.0f;
    private static float panX = 0f;
    private static float panY = 0f;
    private static boolean zoomInitialized = false;
    private static int gridSize = 4; // 0 = off, 2, 4, 8, 16
    private static boolean snapToGrid = true;
    private static boolean showScriptHidden = false;
    private static boolean showAnchorGuides = true;
    private static boolean allPanelsHiddenTab = false;
    private static boolean screenDropdownOpen = false;
    private static Integer layerFilter = null; // null = все слои, иначе конкретный номер layer
    private static int colorTarget = 0; // 0 = color, 1 = gradient/barBg/listBg, 2 = border/hoverColor/listBorder
    private static int selectedListRowIdx = 0;

    // Состояние обновлённых 3 панелей (Elements / Layers / Properties)
    private static String elementsSearch = "";
    private static int elementsCatFilter = 0; // 0=All, 1=Basic, 2=Widgets, 3=Rich
    private static boolean elementsScreenExpanded = false;
    private static int inspectorTab = 0; // 0=Layout, 1=Style, 2=Anim, 3=Action
    private static int animAccExpanded = 0; // bitmask: 0=hover, 1=enter, 2=exit, 3=idle, 4=text, 5=list
    private static int layerDragNodeIdx = -1;
    private static int layerDragInsertSlot = -1;
    private static String layerDragTargetGroup = null;
    private static int layersListTopY = 0;
    private static final int LAYERS_ROW_PITCH = 21;
    private static final List<Integer> lastLayersPsOrder = new ArrayList<>();
    private static final List<LayerDisplayRow> lastLayerDisplayRows = new ArrayList<>();
    private static final Set<String> collapsedGroups = new LinkedHashSet<>();

    // Три плавающие панели
    private static final FloatingDock paletteDock = new FloatingDock("palette", 168, 258);
    private static final FloatingDock layersDock = new FloatingDock("layers", 186, 206);
    private static final FloatingDock inspectorDock = new FloatingDock("inspector", 224, 352);

    // Ввод текста в инспекторе (полноценное поле с курсором, мышкой и выделением)
    private static String focusedField = null;
    private static boolean fieldUndoPushed = false;
    private static final StudioTextField activeField = new StudioTextField().maxLength(1024);
    // Раскрываемый редактор полной строки для длинных текстов (текст, тултип, run и т.д.)
    private static String expandedField = null;
    private static String expandedBeforeVal = "";
    private static final StudioTextField expandedInput = new StudioTextField().maxLength(2048);
    private static int expX, expY, expW, expH, expOkX, expOkY, expCancelX;

    // Перетаскивание
    private static DragMode dragMode = DragMode.NONE;
    private static FloatingDock draggedDock = null;
    private static int dragStartMouseX, dragStartMouseY;
    private static float dragStartPanX, dragStartPanY;
    private static int dragStartX, dragStartY, dragStartW, dragStartH;
    private static boolean dockResizeLeft, dockResizeRight, dockResizeBottom;
    private static int layersHBarX, layersHBarY, layersHBarW, layersHThumbX, layersHThumbW, layersHGrab;
    private static int marqueeStartVX, marqueeStartVY, marqueeCurVX, marqueeCurVY;
    private static final List<int[]> multiDragStarts = new ArrayList<>();

    // Геометрия последнего кадра
    private static int viewX, viewY, viewW, viewH;
    private static int virtualW = 480, virtualH = 270;
    private static float effScale = 1f;
    private static int stageX, stageY, stageW, stageH;
    private static String hoverTip = null;
    private static int hoverTipX, hoverTipY;
    private static int acX, acY, acW;
    private static int acFieldSel = 0;
    private static List<ClientResourceCatalog.Entry> acFieldItems = List.of();
    private static final List<HitBtn> acHits = new ArrayList<>();

    private static final List<HitBtn> topHits = new ArrayList<>();
    private static final List<HitBtn> dropdownHits = new ArrayList<>();
    private static final List<HitBtn> paletteHits = new ArrayList<>();
    private static final List<HitBtn> layerBtnHits = new ArrayList<>();
    private static final List<LayerRowHit> layerRowHits = new ArrayList<>();
    private static final List<HitBtn> inspectorHits = new ArrayList<>();

    private StudioGuiEditor() {
    }

    private static boolean isRu() {
        return "ru".equals(Messages.language());
    }

    private static String tr(String ru, String en) {
        return isRu() ? ru : en;
    }

    /** Подсчитывает количество блоков open screen / create hud в документе (для бейджа на кнопке тулбара). */
    public static int countScreensIn(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage) return 0;
        int count = 0;
        for (String line : doc.lines) {
            String s = line.strip();
            if (s.startsWith("#")) continue;
            String lower = s.toLowerCase(Locale.ROOT);
            boolean isWorld = lower.startsWith("create world screen ") || lower.startsWith("create 3d screen ");
            if (isWorld) {
                if (s.endsWith(":") || lower.contains(" mirror") || lower.contains(" camera") || lower.contains(" perspective")) {
                    count++;
                }
                continue;
            }
            if (!s.endsWith(":")) continue;
            if (lower.startsWith("open screen ") || lower.startsWith("create hud ")
                    || lower.startsWith("overlay screen ") || lower.startsWith("attach screen ")) {
                count++;
            }
        }
        return count;
    }

    /** Синхронизирует список экранов с открытым документом при входе в GUI-редактор или смене вкладки. */
    public static void ensureSynced(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage) {
            screens.clear();
            parsedDocName = "";
            parsedDocSnapshot = "";
            return;
        }
        String text = doc.text();
        boolean sameDoc = doc.name.equals(parsedDocName);
        if (sameDoc && text.equals(parsedDocSnapshot) && !screens.isEmpty()) {
            return;
        }
        // Во время перетаскивания, ввода в поле или локальных неприменённых правок не откатываем холст из-за чужих правок
        if (sameDoc && !screens.isEmpty() && (dragMode != DragMode.NONE || focusedField != null || expandedField != null || dirtyOnCanvas)) {
            return;
        }
        if (sameDoc && !screens.isEmpty()) {
            // Аккуратная пересинхронизация от удалённой правки другого игрока с сохранением выбора, undo и слоёв
            String keepId = selectedNode() != null ? selectedNode().id : "";
            int keepScreen = activeScreenIdx;
            int keepNode = selectedNodeIdx;
            Integer keepFilter = layerFilter;
            Map<String, boolean[]> keepLayerFlags = new LinkedHashMap<>();
            ParsedScreenBlock curScr = activeScreen();
            if (curScr != null) {
                for (int i = 0; i < curScr.nodes.size(); i++) {
                    GuiNode n = curScr.nodes.get(i);
                    String k = !n.id.isEmpty() ? "id:" + n.id : "idx:" + i;
                    keepLayerFlags.put(k, new boolean[]{n.editorVisible, n.editorLocked});
                }
            }
            parseDocument(doc, false);
            activeScreenIdx = Math.max(0, Math.min(keepScreen, screens.size() - 1));
            layerFilter = keepFilter;
            ParsedScreenBlock nextScr = activeScreen();
            if (nextScr != null) {
                for (int i = 0; i < nextScr.nodes.size(); i++) {
                    GuiNode n = nextScr.nodes.get(i);
                    boolean[] fl = !n.id.isEmpty() ? keepLayerFlags.get("id:" + n.id) : keepLayerFlags.get("idx:" + i);
                    if (fl != null) {
                        n.editorVisible = fl[0];
                        n.editorLocked = fl[1];
                    }
                }
                int matched = -1;
                if (!keepId.isEmpty()) {
                    for (int i = 0; i < nextScr.nodes.size(); i++) {
                        if (keepId.equals(nextScr.nodes.get(i).id)) {
                            matched = i;
                            break;
                        }
                    }
                }
                if (matched < 0 && keepNode >= 0 && keepNode < nextScr.nodes.size()) {
                    matched = keepNode;
                }
                selectedNodeIdx = matched;
            }
            return;
        }
        int prevLine = doc.line;
        parseDocument(doc, true);
        // Если курсор в текстовом редакторе стоял внутри какого-то open screen, выбираем его автоматически
        for (int i = 0; i < screens.size(); i++) {
            ParsedScreenBlock b = screens.get(i);
            if (b.headerLine >= 0 && prevLine >= b.headerLine && prevLine <= b.bodyEndLine) {
                activeScreenIdx = i;
                break;
            }
        }
    }

    /** Принудительно перечитывает экраны из текста документа, выбирая блок рядом со строкой курсора. */
    public static void reloadFromDocument(ScriptDocument doc) {
        parsedDocSnapshot = "";
        dirtyOnCanvas = false;
        vanillaPickerOpen = false;
        ensureSynced(doc);
    }

    private static void selectNode(ScriptDocument doc, int idx) {
        selectedNodeIdx = idx;
        selectedNodes.clear();
        if (idx >= 0) selectedNodes.add(idx);
        ParsedScreenBlock scr = activeScreen();
        if (doc != null && scr != null && idx >= 0 && idx < scr.nodes.size()) {
            GuiNode n = scr.nodes.get(idx);
            if (n.sourceLine >= 0 && n.sourceLine < doc.lines.size()) {
                doc.line = n.sourceLine;
                doc.col = 0;
                doc.anchorLine = -1;
                doc.box = false;
            }
        }
    }

    private static void syncLiveIfNeeded(ScriptDocument doc) {
        if (doc != null && doc.live && dirtyOnCanvas) {
            applyToDocumentInternal(doc, false);
        }
    }

    public static ParsedScreenBlock activeScreen() {
        if (screens.isEmpty()) return null;
        activeScreenIdx = Math.max(0, Math.min(activeScreenIdx, screens.size() - 1));
        return screens.get(activeScreenIdx);
    }

    /** Доступ для {@link StudioUniversalEditor}: все найденные экраны GUI/HUD/3D в текущем документе. */
    static List<ParsedScreenBlock> screensList() {
        return screens;
    }

    static int activeScreenIndex() {
        return activeScreenIdx;
    }

    static void selectScreenIndex(int idx) {
        if (screens.isEmpty()) return;
        int clamped = Math.max(0, Math.min(idx, screens.size() - 1));
        if (clamped == activeScreenIdx) {
            screenDropdownOpen = false;
            return;
        }
        activeScreenIdx = clamped;
        selectedNodeIdx = -1;
        selectedNodes.clear();
        layerFilter = null;
        undoStack.clear();
        redoStack.clear();
        screenDropdownOpen = false;
        vanillaPickerOpen = false;
    }

    static int createNewScreenOfKind(ScriptDocument doc, String kind) {
        ensureSynced(doc);
        ParsedScreenBlock created;
        int initSel = 0;
        if ("hud".equals(kind)) {
            created = createDefaultHud(doc);
        } else if ("world".equals(kind)) {
            created = createDefaultWorldScreen(doc);
            initSel = -1;
        } else {
            created = createDefaultScreen(doc);
            created.title = "menu_" + (screens.size() + 1);
        }
        screens.add(created);
        activeScreenIdx = screens.size() - 1;
        selectedNodeIdx = initSel;
        selectedNodes.clear();
        if (initSel >= 0) selectedNodes.add(initSel);
        layerFilter = null;
        undoStack.clear();
        redoStack.clear();
        dirtyOnCanvas = true;
        applyToDocumentInternal(doc, false);
        return activeScreenIdx;
    }

    static boolean hasOverlayPopupOpen() {
        return rowModalOpen || vanillaPickerOpen || colorPickerField != null
                || fontDropdownOpen || animDropdownCat != null || expandedField != null || focusedField != null;
    }

    public static GuiNode selectedNode() {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null || selectedNodeIdx < 0 || selectedNodeIdx >= scr.nodes.size()) return null;
        return scr.nodes.get(selectedNodeIdx);
    }

    /** Применяет локальные несохранённые правки GUI-редактора к указанному документу (например, перед сменой вкладки). */
    public static void flushIfDirty(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) return;
        if (!doc.name.equals(parsedDocName)) return;
        if (focusedField != null) {
            applyFieldLive(focusedField, activeField.value());
            focusedField = null;
            fieldUndoPushed = false;
        }
        if (dirtyOnCanvas) {
            applyToDocumentInternal(doc, false);
        }
    }

    public static boolean isDirty() {
        return dirtyOnCanvas;
    }

    private static void pushUndo() {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null) return;
        dirtyOnCanvas = true;
        List<GuiNode> snap = new ArrayList<>(scr.nodes.size());
        for (GuiNode n : scr.nodes) snap.add(n.copy());
        undoStack.addLast(snap);
        while (undoStack.size() > 50) undoStack.removeFirst();
        redoStack.clear();
    }

    public static void undo(ScriptDocument doc) {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null || undoStack.isEmpty()) return;
        List<GuiNode> cur = new ArrayList<>(scr.nodes.size());
        for (GuiNode n : scr.nodes) cur.add(n.copy());
        redoStack.addLast(cur);
        List<GuiNode> prev = undoStack.removeLast();
        scr.nodes.clear();
        scr.nodes.addAll(prev);
        selectedNodeIdx = Math.min(selectedNodeIdx, scr.nodes.size() - 1);
        selectedNodes.clear();
        if (selectedNodeIdx >= 0) selectedNodes.add(selectedNodeIdx);
        focusedField = null;
        expandedField = null;
        fieldUndoPushed = false;
        acFieldItems = List.of();
        dirtyOnCanvas = true;
        syncLiveIfNeeded(doc);
    }

    public static void redo(ScriptDocument doc) {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null || redoStack.isEmpty()) return;
        List<GuiNode> cur = new ArrayList<>(scr.nodes.size());
        for (GuiNode n : scr.nodes) cur.add(n.copy());
        undoStack.addLast(cur);
        List<GuiNode> next = redoStack.removeLast();
        scr.nodes.clear();
        scr.nodes.addAll(next);
        selectedNodeIdx = Math.min(selectedNodeIdx, scr.nodes.size() - 1);
        selectedNodes.clear();
        if (selectedNodeIdx >= 0) selectedNodes.add(selectedNodeIdx);
        focusedField = null;
        expandedField = null;
        fieldUndoPushed = false;
        acFieldItems = List.of();
        dirtyOnCanvas = true;
        syncLiveIfNeeded(doc);
    }

    // =========================================================================
    // 1. ПАРСЕР СУЩЕСТВУЮЩИХ СКРИПТОВ (находит все open screen / create hud)
    // =========================================================================

    private static void parseDocument(ScriptDocument doc, boolean resetHistory) {
        parsedDocName = doc.name;
        parsedDocSnapshot = doc.text();
        screens.clear();
        fileOptions.clear();
        if (resetHistory) {
            undoStack.clear();
            redoStack.clear();
            selectedNodeIdx = -1;
            layerFilter = null;
        }
        focusedField = null;
        dirtyOnCanvas = false;

        List<String> lines = doc.lines;
        // 1. Собираем options: для подстановки {@name} при предпросмотре
        int i = 0;
        while (i < lines.size()) {
            String raw = lines.get(i);
            String stripped = raw.strip();
            if (indentOf(raw) == 0 && stripped.equalsIgnoreCase("options:")) {
                i++;
                while (i < lines.size()) {
                    String optRaw = lines.get(i);
                    String optStrip = optRaw.strip();
                    if (optStrip.isEmpty() || optStrip.startsWith("#")) {
                        i++;
                        continue;
                    }
                    if (indentOf(optRaw) == 0) break;
                    int colon = optStrip.indexOf(':');
                    if (colon > 0) {
                        fileOptions.put(optStrip.substring(0, colon).strip().toLowerCase(Locale.ROOT),
                                optStrip.substring(colon + 1).strip());
                    }
                    i++;
                }
                continue;
            }
            i++;
        }
        for (int pass = 0; pass < 5; pass++) {
            for (Map.Entry<String, String> e : fileOptions.entrySet()) {
                e.setValue(expandOptions(e.getValue()));
            }
        }

        // 2. Ищем все блоки open screen "..." ...: и create hud "..." ...:
        String currentTopContext = "";
        int lineIdx = 0;
        while (lineIdx < lines.size()) {
            String raw = lines.get(lineIdx);
            String stripped = raw.strip();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                lineIdx++;
                continue;
            }
            int ind = indentOf(raw);
            if (ind == 0 && (stripped.endsWith(":") || stripped.toLowerCase(Locale.ROOT).startsWith("function "))) {
                String hdr = stripped.endsWith(":") ? stripped.substring(0, stripped.length() - 1).strip() : stripped;
                int paren = hdr.indexOf('(');
                if (paren > 0) hdr = hdr.substring(0, paren).strip();
                if (hdr.toLowerCase(Locale.ROOT).startsWith("function ")) {
                    currentTopContext = hdr.substring(9).strip() + "()";
                } else {
                    currentTopContext = hdr;
                }
            }

            String expandedHeader = expandOptions(stripped);
            String lower = expandedHeader.toLowerCase(Locale.ROOT);
            boolean isWorldHdr = lower.startsWith("create world screen ") || lower.startsWith("create 3d screen ");
            boolean isOverlayHdr = lower.startsWith("overlay screen ") || lower.startsWith("attach screen ");
            boolean isInlineWorldPersp = isWorldHdr && !expandedHeader.endsWith(":")
                    && (lower.contains(" mirror") || lower.contains(" camera") || lower.contains(" perspective"));
            if ((expandedHeader.endsWith(":") && (lower.startsWith("open screen ") || lower.startsWith("create hud ") || isWorldHdr || isOverlayHdr))
                    || isInlineWorldPersp) {
                boolean isHud = lower.startsWith("create hud ");
                String withoutColon = expandedHeader.endsWith(":")
                        ? expandedHeader.substring(0, expandedHeader.length() - 1).strip()
                        : expandedHeader.strip();
                try {
                    List<Token> tokens = Tokenizer.tokenize(withoutColon);
                    int titleTokIdx = isWorldHdr ? 3 : 2;
                    if (tokens.size() > titleTokIdx && tokens.get(titleTokIdx).quoted()) {
                        ParsedScreenBlock block = new ParsedScreenBlock();
                        block.isHud = isHud;
                        block.isWorldScreen = isWorldHdr;
                        block.vanillaOverlayMode = isOverlayHdr;
                        block.title = tokens.get(titleTokIdx).value();
                        block.contextName = currentTopContext;
                        if (isOverlayHdr) {
                            block.dimBackground = false;
                            int optStart = titleTokIdx + 1;
                            if (optStart < tokens.size() && (tokens.get(optStart).value().equalsIgnoreCase("on") || tokens.get(optStart).value().equalsIgnoreCase("to"))) {
                                optStart++;
                            }
                            if (optStart < tokens.size() && (tokens.get(optStart).value().equalsIgnoreCase("vanilla") || tokens.get(optStart).value().equalsIgnoreCase("menu"))) {
                                optStart++;
                            }
                            if (optStart < tokens.size()) {
                                StringBuilder menuRaw = new StringBuilder(tokens.get(optStart++).value());
                                if (optStart < tokens.size() && !tokens.get(optStart).quoted()) {
                                    String nw = tokens.get(optStart).value().toLowerCase(Locale.ROOT);
                                    if (!nw.equals("for") && !nw.equals("to") && !nw.equals("enter_anim")
                                            && !nw.equals("idle_anim") && !nw.equals("exit_anim")
                                            && !nw.equals("anim_in") && !nw.equals("anim_out")
                                            && !nw.equals("anim_amp") && !nw.equals("anim_ease")) {
                                        String cand = com.scriptcraft.script.runtime.MenuNames.normalize(menuRaw + " " + nw);
                                        if (com.scriptcraft.script.runtime.MenuNames.known(cand)) {
                                            menuRaw.append(' ').append(tokens.get(optStart++).value());
                                        }
                                    }
                                }
                                String mNorm = com.scriptcraft.script.runtime.MenuNames.normalize(menuRaw.toString());
                                block.vanillaReplace = com.scriptcraft.script.runtime.MenuNames.known(mNorm) ? mNorm : "inventory";
                            }
                            block.headerLine = lineIdx;
                            block.headerIndent = leadingWhitespace(raw);
                            block.bodyIndent = block.headerIndent + (doc.usesSpacesIndent() ? "    " : "\t");
                            parseScreenHeaderOptions(block, tokens, optStart, withoutColon);
                            if (block.targetClause == null || block.targetClause.isBlank() || "to player".equalsIgnoreCase(block.targetClause.strip())) {
                                block.targetClause = "for player";
                            }
                        } else {
                            String ctxLow = currentTopContext == null ? "" : currentTopContext.toLowerCase(Locale.ROOT).strip();
                            if (ctxLow.startsWith("on open ")) {
                                String mNorm = com.scriptcraft.script.runtime.MenuNames.normalize(ctxLow.substring(8));
                                if (com.scriptcraft.script.runtime.MenuNames.known(mNorm) && !"any".equals(mNorm)) {
                                    block.vanillaReplace = mNorm;
                                }
                            } else if (ctxLow.equals("on tab open") || ctxLow.equals("on tab list open")) {
                                block.vanillaReplace = "tab";
                            } else if (ctxLow.startsWith("on resource download") || ctxLow.startsWith("on resource reload")) {
                                block.vanillaReplace = "hud_loading";
                            } else if (isHud) {
                                for (int back = Math.max(0, lineIdx - 4); back < lineIdx; back++) {
                                    String bLow = lines.get(back).strip().toLowerCase(Locale.ROOT);
                                    if (bLow.startsWith("hide vanilla ")) {
                                        String rest = bLow.substring(13).strip();
                                        String part = rest.contains(" ") ? rest.substring(0, rest.indexOf(' ')) : rest;
                                        block.vanillaReplace = switch (part) {
                                            case "hotbar" -> "hud_hotbar";
                                            case "vitals", "health", "food", "armor", "experience" -> "hud_vitals";
                                            case "bossbar", "boss_bar" -> "hud_bossbar";
                                            case "scoreboard" -> "hud_scoreboard";
                                            case "crosshair" -> "hud_crosshair";
                                            case "debug", "f3" -> "hud_debug";
                                            case "resource_overlay", "loading_overlay", "download_overlay" -> "hud_loading";
                                            default -> block.vanillaReplace;
                                        };
                                        break;
                                    }
                                }
                            }
                            block.headerLine = lineIdx;
                            block.headerIndent = leadingWhitespace(raw);
                            block.bodyIndent = block.headerIndent + (doc.usesSpacesIndent() ? "    " : "\t");
                            parseScreenHeaderOptions(block, tokens, titleTokIdx + 1, withoutColon);
                        }

                        if (isInlineWorldPersp) {
                            block.bodyStartLine = lineIdx + 1;
                            block.bodyEndLine = lineIdx + 1;
                            GuiNode pNode = extractInlineWorldPerspectiveNode(block, tokens, titleTokIdx + 1);
                            if (pNode != null) {
                                block.nodes.add(pNode);
                            }
                            screens.add(block);
                            lineIdx++;
                            continue;
                        }

                        // Находим конец блока open screen по отступу
                        int bodyStart = lineIdx + 1;
                        int bodyEnd = bodyStart;
                        int lastElementEnd = bodyStart;
                        String firstElemIndent = null;
                        while (bodyEnd < lines.size()) {
                            String bRaw = lines.get(bodyEnd);
                            String bStrip = bRaw.strip();
                            if (bStrip.isEmpty() || bStrip.startsWith("#")) {
                                bodyEnd++;
                                continue;
                            }
                            int bInd = indentOf(bRaw);
                            if (bInd <= ind) {
                                break;
                            }
                            if (firstElemIndent == null) {
                                firstElemIndent = leadingWhitespace(bRaw);
                            }
                            bodyEnd++;
                            lastElementEnd = bodyEnd;
                        }
                        if (firstElemIndent != null) {
                            block.bodyIndent = firstElemIndent;
                        }
                        block.bodyStartLine = bodyStart;
                        block.bodyEndLine = lastElementEnd;
                        parseScreenBlockLines(lines, bodyStart, lastElementEnd, block);
                        screens.add(block);
                        lineIdx = lastElementEnd;
                        continue;
                    }
                } catch (Exception ignored) {
                }
            }
            lineIdx++;
        }

        if (screens.isEmpty()) {
            // Создаём стартовый экран-шаблон, если в скрипте ещё нет ни одного open screen
            ParsedScreenBlock def = createDefaultScreen(doc);
            screens.add(def);
        }
        activeScreenIdx = Math.max(0, Math.min(activeScreenIdx, screens.size() - 1));
    }

    /** Извлекает встроенный элемент перспективы (mirror / camera) из однострочного create world screen без ':'. */
    private static GuiNode extractInlineWorldPerspectiveNode(ParsedScreenBlock block, List<Token> tokens, int startIdx) {
        GuiNode n = new GuiNode();
        n.x = 0;
        n.y = 0;
        n.w = Math.max(64, block.worldResW);
        n.h = Math.max(64, block.worldResH);
        n.anchor = Anchor.TOP_LEFT;
        n.id = "persp_1";
        n.kind = "camera";
        n.camMirrorMode = "auto";
        n.camFps = 20;
        n.camFov = 75.0;
        n.camRes = Math.min(1024, Math.max(64, block.worldResW)) + "x" + Math.min(1024, Math.max(64, block.worldResH));
        n.camFilter = "none";
        n.camMaxDist = 32.0;

        boolean found = false;
        boolean inCam = false;
        for (int ti = startIdx; ti < tokens.size(); ti++) {
            Token tk = tokens.get(ti);
            String w = tk.quoted() ? "" : tk.value().toLowerCase(Locale.ROOT);
            if (w.equals("mirror")) {
                found = true;
                inCam = true;
                n.kind = "mirror";
                n.camMirrorMode = "auto";
                if (ti + 1 < tokens.size() && (word(tokens, ti + 1).equals("at") || word(tokens, ti + 1).equals("from"))) {
                    ti += 2;
                    n.camMirrorMode = "pos";
                    if (ti + 2 < tokens.size() && isNumericCoordToken(tokens.get(ti).value())
                            && isNumericCoordToken(tokens.get(ti + 1).value()) && isNumericCoordToken(tokens.get(ti + 2).value())) {
                        n.camFrom = tokens.get(ti).value() + " " + tokens.get(ti + 1).value() + " " + tokens.get(ti + 2).value();
                        ti += 2;
                    } else if (ti + 1 < tokens.size() && (word(tokens, ti).equals("npc") || word(tokens, ti).equals("player") || word(tokens, ti).equals("entity"))) {
                        n.camFrom = tokens.get(ti).value() + " \"" + escapeQuotes(tokens.get(ti + 1).value()) + "\"";
                        ti += 1;
                    } else if (ti < tokens.size()) {
                        n.camFrom = tokens.get(ti).value();
                    }
                }
            } else if (w.equals("camera") || w.equals("cam") || w.equals("perspective")) {
                boolean wasMirror = found && "mirror".equals(n.kind);
                found = true;
                inCam = true;
                if (!wasMirror) {
                    n.kind = "camera";
                } else {
                    n.camMirrorMode = "pos";
                }
                int pIdx = ti + 1;
                if (pIdx < tokens.size() && (word(tokens, pIdx).equals("at") || word(tokens, pIdx).equals("from") || word(tokens, pIdx).equals("to"))) {
                    pIdx++;
                }
                if (pIdx < tokens.size() && word(tokens, pIdx).equals("offset") && pIdx + 3 < tokens.size()) {
                    n.kind = "mirror";
                    n.camMirrorMode = "offset";
                    n.camOffset = tokens.get(pIdx + 1).value() + " " + tokens.get(pIdx + 2).value() + " " + tokens.get(pIdx + 3).value();
                    ti = pIdx + 3;
                } else if (pIdx + 2 < tokens.size() && isNumericCoordToken(tokens.get(pIdx).value())
                        && isNumericCoordToken(tokens.get(pIdx + 1).value()) && isNumericCoordToken(tokens.get(pIdx + 2).value())) {
                    n.camFrom = tokens.get(pIdx).value() + " " + tokens.get(pIdx + 1).value() + " " + tokens.get(pIdx + 2).value();
                    ti = pIdx + 2;
                } else if (pIdx + 1 < tokens.size() && (word(tokens, pIdx).equals("npc") || word(tokens, pIdx).equals("player") || word(tokens, pIdx).equals("entity"))) {
                    n.camFrom = tokens.get(pIdx).value() + " \"" + escapeQuotes(tokens.get(pIdx + 1).value()) + "\"";
                    ti = pIdx + 1;
                } else if (pIdx < tokens.size() && !word(tokens, pIdx).equals("fps") && !word(tokens, pIdx).equals("fov")
                        && !word(tokens, pIdx).equals("res") && !word(tokens, pIdx).equals("cam_res")
                        && !word(tokens, pIdx).equals("filter") && !word(tokens, pIdx).equals("label")) {
                    n.camFrom = tokens.get(pIdx).value();
                    ti = pIdx;
                }
            } else if ((w.equals("offset") || w.equals("cam_offset") || w.equals("cam-offset")
                    || w.equals("mirror_offset") || w.equals("mirror-offset")) && ti + 3 < tokens.size()) {
                found = true;
                inCam = true;
                n.kind = "mirror";
                n.camMirrorMode = "offset";
                n.camOffset = tokens.get(ti + 1).value() + " " + tokens.get(ti + 2).value() + " " + tokens.get(ti + 3).value();
                ti += 3;
            } else if (inCam && w.equals("looking")) {
                int sIdx = (ti + 1 < tokens.size() && word(tokens, ti + 1).equals("at")) ? ti + 2 : ti + 1;
                if (sIdx + 1 < tokens.size() && (word(tokens, sIdx).equals("npc") || word(tokens, sIdx).equals("player") || word(tokens, sIdx).equals("entity"))) {
                    n.camLookAt = tokens.get(sIdx).value() + " \"" + escapeQuotes(tokens.get(sIdx + 1).value()) + "\"";
                    ti = sIdx + 1;
                } else if (sIdx + 2 < tokens.size() && isNumericCoordToken(tokens.get(sIdx).value())
                        && isNumericCoordToken(tokens.get(sIdx + 1).value()) && isNumericCoordToken(tokens.get(sIdx + 2).value())) {
                    n.camLookAt = tokens.get(sIdx).value() + " " + tokens.get(sIdx + 1).value() + " " + tokens.get(sIdx + 2).value();
                    ti = sIdx + 2;
                } else if (sIdx < tokens.size()) {
                    n.camLookAt = tokens.get(sIdx).value();
                    ti = sIdx;
                }
            } else if ((w.equals("cam_yaw") || (inCam && w.equals("yaw"))) && ti + 1 < tokens.size()) {
                n.camYaw = parseDoubleSafe(tokens.get(++ti).value(), 0.0);
                n.camHasAngles = true;
            } else if ((w.equals("cam_pitch") || (inCam && w.equals("pitch"))) && ti + 1 < tokens.size()) {
                n.camPitch = parseDoubleSafe(tokens.get(++ti).value(), 0.0);
                n.camHasAngles = true;
            } else if (w.equals("fov") && ti + 1 < tokens.size()) {
                n.camFov = Math.max(25.0, Math.min(130.0, parseDoubleSafe(tokens.get(++ti).value(), 75.0)));
            } else if (w.equals("fps") && ti + 1 < tokens.size()) {
                n.camFps = Math.max(1, Math.min(60, parseIntSafe(tokens.get(++ti).value(), 20)));
            } else if ((w.equals("cam_res") || w.equals("cam-res") || (inCam && (w.equals("res") || w.equals("resolution")))) && ti + 1 < tokens.size()) {
                n.camRes = tokens.get(++ti).value().strip();
            } else if (w.equals("filter") && ti + 1 < tokens.size()) {
                n.camFilter = tokens.get(++ti).value().strip().toLowerCase(Locale.ROOT);
            } else if (w.equals("label") && ti + 1 < tokens.size()) {
                n.camLabel = tokens.get(++ti).value();
            } else if ((w.equals("cam_distance") || w.equals("cam_range")) && ti + 1 < tokens.size()) {
                n.camMaxDist = Math.max(4.0, Math.min(64.0, parseDoubleSafe(tokens.get(++ti).value(), 32.0)));
            }
        }
        return found ? n : null;
    }

    private static void parseScreenHeaderOptions(ParsedScreenBlock block, List<Token> tokens, int startIdx, String withoutColon) {
        if (block.isWorldScreen) {
            block.worldDoubleSided = false;
            block.worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE;
            block.worldSpinSpeed = 45.0f;
            block.worldPosClause = "";
            block.worldRotClause = "";
            StringBuilder posSb = new StringBuilder();
            StringBuilder rotSb = new StringBuilder();
            int mode = 0; // 1 = pos, 2 = rot
            for (int ti = startIdx; ti < tokens.size(); ti++) {
                Token tk = tokens.get(ti);
                String w = tk.quoted() ? "" : tk.value().toLowerCase(Locale.ROOT);
                String rawTok = tk.quoted() ? "\"" + tk.value() + "\"" : tk.value();
                if (w.equals("at")) {
                    mode = 1;
                    posSb.setLength(0);
                    posSb.append("at");
                } else if (posSb.isEmpty() && ((w.equals("in") && ti + 2 < tokens.size()
                        && tokens.get(ti + 1).value().equalsIgnoreCase("front")
                        && tokens.get(ti + 2).value().equalsIgnoreCase("of")) || w.equals("behind"))) {
                    mode = 1;
                    posSb.append(tk.value());
                } else if (w.equals("facing") || w.equals("yaw") || w.equals("pitch")) {
                    mode = 2;
                    if (!rotSb.isEmpty()) rotSb.append(' ');
                    rotSb.append(tk.value());
                } else if (w.equals("size") && ti + 1 < tokens.size() && tokens.get(ti + 1).value().toLowerCase(Locale.ROOT).contains("x")) {
                    mode = 0;
                    String[] sp = tokens.get(++ti).value().toLowerCase(Locale.ROOT).split("x", 2);
                    block.worldWidth = (float) Math.max(0.25, parseDoubleSafe(sp[0], 3.0));
                    block.worldHeight = (float) Math.max(0.25, parseDoubleSafe(sp[1], 2.0));
                } else if ((w.equals("resolution") || w.equals("res")) && ti + 1 < tokens.size() && tokens.get(ti + 1).value().toLowerCase(Locale.ROOT).contains("x")) {
                    mode = 0;
                    String[] sp = tokens.get(++ti).value().toLowerCase(Locale.ROOT).split("x", 2);
                    block.worldResW = Math.max(64, Math.min(2048, (int) Math.round(parseDoubleSafe(sp[0], 360))));
                    block.worldResH = Math.max(64, Math.min(2048, (int) Math.round(parseDoubleSafe(sp[1], 240))));
                } else if ((w.equals("distance") || w.equals("range")) && ti + 1 < tokens.size()) {
                    if (mode == 1 && (posSb.toString().toLowerCase(Locale.ROOT).startsWith("in front of")
                            || posSb.toString().toLowerCase(Locale.ROOT).startsWith("behind")
                            || posSb.toString().toLowerCase(Locale.ROOT).startsWith("at in front of")
                            || posSb.toString().toLowerCase(Locale.ROOT).startsWith("at behind"))
                            && !posSb.toString().toLowerCase(Locale.ROOT).contains(" distance ")
                            && !posSb.toString().toLowerCase(Locale.ROOT).contains(" by ")) {
                        posSb.append(" distance ").append(tokens.get(++ti).value());
                        mode = 0;
                    } else {
                        mode = 0;
                        block.worldDistance = (float) Math.max(1.5, Math.min(64.0, parseDoubleSafe(tokens.get(++ti).value(), 10.0)));
                    }
                } else if (w.equals("double_sided") || w.equals("double-sided") || w.equals("both_sides")) {
                    mode = 0;
                    block.worldDoubleSided = true;
                } else if (w.equals("hologram") || w.equals("billboard")) {
                    mode = 0;
                    block.worldDoubleSided = true;
                    String nx = (ti + 1 < tokens.size() && !tokens.get(ti + 1).quoted())
                            ? tokens.get(ti + 1).value().toLowerCase(Locale.ROOT) : "";
                    if (nx.equals("off") || nx.equals("none") || nx.equals("false")) {
                        block.worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE;
                        ti++;
                    } else if (nx.equals("vertical") || nx.equals("yaw")) {
                        block.worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_VERTICAL;
                        ti++;
                    } else if (nx.equals("billboard") || nx.equals("camera") || nx.equals("look") || nx.equals("true") || nx.equals("on")) {
                        block.worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD;
                        ti++;
                    } else if (nx.equals("spin") || nx.equals("rotate") || nx.equals("rotating")) {
                        block.worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                        ti++;
                        if (ti + 1 < tokens.size() && !tokens.get(ti + 1).quoted()) {
                            double sp = parseDoubleSafe(tokens.get(ti + 1).value(), Double.NaN);
                            if (!Double.isNaN(sp)) {
                                block.worldSpinSpeed = (float) sp;
                                ti++;
                            }
                        }
                    } else {
                        double sp = (!nx.isEmpty()) ? parseDoubleSafe(tokens.get(ti + 1).value(), Double.NaN) : Double.NaN;
                        if (!Double.isNaN(sp)) {
                            block.worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                            block.worldSpinSpeed = (float) sp;
                            ti++;
                        } else {
                            block.worldHologramMode = w.equals("billboard")
                                    ? com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD
                                    : com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                        }
                    }
                } else if (w.equals("spin") || w.equals("auto_rotate") || w.equals("auto-rotate") || w.equals("rotating")) {
                    mode = 0;
                    block.worldDoubleSided = true;
                    block.worldHologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                    if (ti + 1 < tokens.size() && !tokens.get(ti + 1).quoted()) {
                        double sp = parseDoubleSafe(tokens.get(ti + 1).value(), Double.NaN);
                        if (!Double.isNaN(sp)) {
                            block.worldSpinSpeed = (float) sp;
                            ti++;
                        }
                    }
                } else if ((w.equals("clickable") || w.equals("click_mode") || w.equals("click-mode")
                        || w.equals("click_filter") || w.equals("click-filter") || w.equals("interactive")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.worldClickMode = tokens.get(++ti).value().strip();
                } else if (w.equals("no_click") || w.equals("no-click") || w.equals("non_clickable") || w.equals("non-clickable")) {
                    mode = 0;
                    block.worldClickMode = "none";
                } else if ((w.equals("click_sound") || w.equals("click-sound") || w.equals("csound") || w.equals("sound")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.worldClickSound = tokens.get(++ti).value().strip();
                } else if ((w.equals("enter_anim") || w.equals("open_anim") || w.equals("in_anim")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.enterAnim = UiAnimEngine.normalizeEnter(tokens.get(++ti).value());
                } else if ((w.equals("idle_anim") || w.equals("loop_anim")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.idleAnim = UiAnimEngine.normalizeIdle(tokens.get(++ti).value());
                } else if ((w.equals("exit_anim") || w.equals("close_anim") || w.equals("out_anim")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.exitAnim = UiAnimEngine.normalizeExit(tokens.get(++ti).value());
                } else if ((w.equals("anim_in") || w.equals("in_ms")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.animInMs = Math.max(40, Math.min(5000, parseIntSafe(tokens.get(++ti).value(), 320)));
                } else if ((w.equals("anim_out") || w.equals("out_ms")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.animOutMs = Math.max(40, Math.min(5000, parseIntSafe(tokens.get(++ti).value(), 260)));
                } else if ((w.equals("anim_amp") || w.equals("amp")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.animAmp = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(tokens.get(++ti).value(), 1.0)));
                } else if ((w.equals("anim_ease") || w.equals("ease")) && ti + 1 < tokens.size()) {
                    mode = 0;
                    block.animEase = UiAnimEngine.normalizeEase(tokens.get(++ti).value());
                } else if (w.equals("mirror") || w.equals("camera") || w.equals("cam") || w.equals("perspective")
                        || w.equals("offset") || w.equals("cam_offset") || w.equals("cam-offset")
                        || w.equals("mirror_offset") || w.equals("mirror-offset")
                        || w.equals("looking") || w.equals("fov") || w.equals("fps")
                        || w.equals("cam_res") || w.equals("cam-res") || w.equals("filter")
                        || w.equals("label") || w.equals("cam_distance") || w.equals("cam_range")
                        || w.equals("cam_yaw") || w.equals("cam_pitch")) {
                    // Не заглатываем параметры встроенной перспективы (mirror/camera) в pos/rot экрана!
                    mode = 0;
                    if ((w.equals("fov") || w.equals("fps") || w.equals("cam_res") || w.equals("cam-res")
                            || w.equals("filter") || w.equals("label") || w.equals("cam_distance")
                            || w.equals("cam_range") || w.equals("cam_yaw") || w.equals("cam_pitch"))
                            && ti + 1 < tokens.size()) {
                        ti++;
                    }
                } else if (mode == 1) {
                    posSb.append(' ').append(rawTok);
                } else if (mode == 2) {
                    rotSb.append(' ').append(rawTok);
                }
            }
            if (block.worldRotClause == null) block.worldRotClause = "";
            block.worldPosClause = posSb.isEmpty() ? "at location of player ~~ vector(0, 1.65, 3.5)" : posSb.toString().strip();
            block.worldRotClause = rotSb.toString().strip();
            return;
        }

        StringBuilder tb = new StringBuilder();
        for (int ti = startIdx; ti < tokens.size(); ti++) {
            Token tk = tokens.get(ti);
            String w = tk.quoted() ? "" : tk.value().toLowerCase(Locale.ROOT);
            String wNext = (ti + 1 < tokens.size() && !tokens.get(ti + 1).quoted())
                    ? tokens.get(ti + 1).value().toLowerCase(Locale.ROOT) : "";
            if (!block.isHud && w.equals("no") && (wNext.equals("dim") || wNext.equals("dimming") || wNext.equals("background") || wNext.equals("bg"))) {
                block.dimBackground = false;
                ti++;
                continue;
            }
            if (!block.isHud && (w.equals("nodim") || w.equals("no_dim") || w.equals("no-dim")
                    || w.equals("no_background") || w.equals("no-background"))) {
                block.dimBackground = false;
                continue;
            }
            if (!block.isHud && (w.equals("dim") || w.equals("dimming") || w.equals("background"))) {
                if (wNext.equals("false") || wNext.equals("off") || wNext.equals("no") || wNext.equals("0")) {
                    block.dimBackground = false;
                    ti++;
                } else if (wNext.equals("true") || wNext.equals("on") || wNext.equals("yes") || wNext.equals("1")) {
                    block.dimBackground = true;
                    ti++;
                } else {
                    block.dimBackground = true;
                }
                continue;
            }
            if (block.isHud && (w.equals("on_look") || w.equals("on-look") || (w.equals("on") && wNext.equals("look")))) {
                if (w.equals("on")) ti++;
                if (ti + 1 < tokens.size() && !tokens.get(ti + 1).quoted() && tokens.get(ti + 1).value().equalsIgnoreCase("at")) {
                    ti++;
                }
                if (ti + 1 < tokens.size()) {
                    String kRaw = tokens.get(++ti).value().toLowerCase(Locale.ROOT).replace('-', '_');
                    block.lookKind = switch (kRaw) {
                        case "block", "blocks" -> "block";
                        case "player", "players" -> "player";
                        case "entity", "entities", "mob", "mobs" -> "entity";
                        case "npc", "npcs" -> "npc";
                        case "location", "loc", "pos", "point", "coords" -> "location";
                        default -> "any";
                    };
                    if ("location".equals(block.lookKind) && ti + 3 < tokens.size()) {
                        String sx = tokens.get(ti + 1).value();
                        String sy = tokens.get(ti + 2).value();
                        String sz = tokens.get(ti + 3).value();
                        if (!Double.isNaN(parseDoubleSafe(sx, Double.NaN))
                                && !Double.isNaN(parseDoubleSafe(sy, Double.NaN))
                                && !Double.isNaN(parseDoubleSafe(sz, Double.NaN))) {
                            block.lookFilter = sx + " " + sy + " " + sz;
                            ti += 3;
                        }
                    } else if (ti + 1 < tokens.size() && tokens.get(ti + 1).quoted()) {
                        block.lookFilter = tokens.get(++ti).value().strip();
                    } else if (ti + 1 < tokens.size() && !tokens.get(ti + 1).quoted()) {
                        String cand = tokens.get(ti + 1).value().toLowerCase(Locale.ROOT);
                        if (!cand.equals("range") && !cand.equals("distance") && !cand.equals("max_distance")
                                && !cand.equals("radius") && !cand.equals("above_target") && !cand.equals("above")
                                && !cand.equals("floating") && !cand.equals("world") && !cand.equals("offset")
                                && !cand.equals("enter_anim") && !cand.equals("exit_anim") && !cand.equals("idle_anim")
                                && !cand.equals("anim_in") && !cand.equals("anim_out") && !cand.equals("anim_amp")
                                && !cand.equals("anim_ease") && !cand.equals("for") && !cand.equals("to")) {
                            block.lookFilter = tokens.get(++ti).value().strip();
                        }
                    }
                }
                continue;
            }
            if (block.isHud && !block.lookKind.isEmpty() && (w.equals("range") || w.equals("distance") || w.equals("max_distance")) && ti + 1 < tokens.size()) {
                block.lookRange = (float) Math.max(1.0, Math.min(64.0, parseDoubleSafe(tokens.get(++ti).value(), 6.0)));
                continue;
            }
            if (block.isHud && !block.lookKind.isEmpty() && w.equals("radius") && ti + 1 < tokens.size()) {
                block.lookRadius = (float) Math.max(0.25, Math.min(16.0, parseDoubleSafe(tokens.get(++ti).value(), 1.5)));
                continue;
            }
            if (block.isHud && !block.lookKind.isEmpty() && (w.equals("above_target") || w.equals("above-target") || w.equals("above") || w.equals("floating") || w.equals("world"))) {
                block.lookAboveTarget = true;
                if (ti + 2 < tokens.size() && !tokens.get(ti + 1).quoted() && tokens.get(ti + 1).value().equalsIgnoreCase("offset")) {
                    ti++;
                    block.lookOffsetY = (float) Math.max(-4.0, Math.min(8.0, parseDoubleSafe(tokens.get(++ti).value(), 0.7)));
                }
                continue;
            }
            if (block.isHud && !block.lookKind.isEmpty() && (w.equals("offset") || w.equals("offset_y")) && ti + 1 < tokens.size()) {
                block.lookOffsetY = (float) Math.max(-4.0, Math.min(8.0, parseDoubleSafe(tokens.get(++ti).value(), 0.7)));
                continue;
            }
            if ((w.equals("enter_anim") || w.equals("open_anim") || w.equals("in_anim")) && ti + 1 < tokens.size()) {
                block.enterAnim = UiAnimEngine.normalizeEnter(tokens.get(++ti).value());
                continue;
            }
            if ((w.equals("idle_anim") || w.equals("loop_anim")) && ti + 1 < tokens.size()) {
                block.idleAnim = UiAnimEngine.normalizeIdle(tokens.get(++ti).value());
                continue;
            }
            if ((w.equals("exit_anim") || w.equals("close_anim") || w.equals("out_anim")) && ti + 1 < tokens.size()) {
                block.exitAnim = UiAnimEngine.normalizeExit(tokens.get(++ti).value());
                continue;
            }
            if ((w.equals("anim_in") || w.equals("in_ms")) && ti + 1 < tokens.size()) {
                block.animInMs = Math.max(40, Math.min(5000, parseIntSafe(tokens.get(++ti).value(), 320)));
                continue;
            }
            if ((w.equals("anim_out") || w.equals("out_ms")) && ti + 1 < tokens.size()) {
                block.animOutMs = Math.max(40, Math.min(5000, parseIntSafe(tokens.get(++ti).value(), 260)));
                continue;
            }
            if ((w.equals("anim_amp") || w.equals("amp")) && ti + 1 < tokens.size()) {
                block.animAmp = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(tokens.get(++ti).value(), 1.0)));
                continue;
            }
            if ((w.equals("anim_ease") || w.equals("ease")) && ti + 1 < tokens.size()) {
                block.animEase = UiAnimEngine.normalizeEase(tokens.get(++ti).value());
                continue;
            }
            if (!tb.isEmpty()) tb.append(' ');
            tb.append(tk.quoted() ? "\"" + tk.value() + "\"" : tk.value());
        }
        block.targetClause = tb.isEmpty() ? (block.isHud ? "for player" : "to player") : tb.toString().strip();
    }

    private static ParsedScreenBlock createDefaultWorldScreen(ScriptDocument doc) {
        ParsedScreenBlock b = new ParsedScreenBlock();
        b.isWorldScreen = true;
        b.title = "world_panel_" + (screens.size() + 1);
        b.worldPosClause = "at location of player ~~ vector(0, 1.65, 3.5)";
        b.worldRotClause = "yaw (yaw of player + 180)";
        b.worldWidth = 3.0f;
        b.worldHeight = 2.0f;
        b.worldResW = 360;
        b.worldResH = 240;
        b.worldDistance = 10.0f;
        b.worldDoubleSided = true;
        b.enterAnim = "pop";
        b.contextName = tr("Новый 3D-экран", "New 3D Screen");
        b.headerLine = -1;
        b.headerIndent = doc != null && doc.usesSpacesIndent() ? "    " : "\t";
        b.bodyIndent = b.headerIndent + b.headerIndent;

        GuiNode bg = new GuiNode();
        bg.kind = "box";
        bg.id = "bg";
        bg.x = 0; bg.y = 0; bg.w = 340; bg.h = 220;
        bg.anchor = Anchor.CENTER;
        bg.color = 0xDD0B1120;
        bg.boxBorder = 0xAA38BDF8;
        bg.boxRadius = 10;
        bg.layer = 0;
        b.nodes.add(bg);

        GuiNode ttl = new GuiNode();
        ttl.kind = "text";
        ttl.id = "title";
        ttl.text = "&b&l3D TERMINAL";
        ttl.x = 0; ttl.y = 18; ttl.anchor = Anchor.TOP;
        ttl.hAlign = ScreenMeta.ALIGN_CENTER;
        ttl.scale = 1.2f;
        ttl.shadow = true;
        ttl.layer = 2;
        b.nodes.add(ttl);

        GuiNode btn = new GuiNode();
        btn.kind = "button";
        btn.id = "btn_action";
        btn.text = "&aАктивировать";
        btn.x = 0; btn.y = 12; btn.w = 150; btn.h = 26;
        btn.anchor = Anchor.CENTER;
        btn.color = 0xFF0284C7;
        btn.boxRadius = 6;
        btn.hoverAnim = "lift";
        btn.layer = 2;
        b.nodes.add(btn);
        return b;
    }

    private static ParsedScreenBlock createDefaultHud(ScriptDocument doc) {
        ParsedScreenBlock b = new ParsedScreenBlock();
        b.isHud = true;
        b.title = "hud_" + (screens.size() + 1);
        b.targetClause = "for player";
        b.contextName = tr("Новый HUD", "New HUD");
        b.headerLine = -1;
        b.headerIndent = doc != null && doc.usesSpacesIndent() ? "    " : "\t";
        b.bodyIndent = b.headerIndent + b.headerIndent;

        GuiNode bg = new GuiNode();
        bg.kind = "box";
        bg.id = "hud_card";
        bg.x = 8;
        bg.y = 8;
        bg.w = 132;
        bg.h = 38;
        bg.anchor = Anchor.TOP_LEFT;
        bg.color = 0xCC0D1322;
        bg.colorSet = true;
        bg.boxGrad = 0xCC162034;
        bg.boxBorder = 0xFF38BDF8;
        bg.boxBorderW = 1;
        bg.boxRadius = 5;
        bg.shadow = true;
        bg.layer = 0;
        b.nodes.add(bg);

        GuiNode hp = new GuiNode();
        hp.kind = "bar";
        hp.id = "hp_bar";
        hp.barValue = "health";
        hp.barMax = "max_health";
        hp.x = 14;
        hp.y = 28;
        hp.w = 120;
        hp.h = 10;
        hp.anchor = Anchor.TOP_LEFT;
        hp.color = 0xFFEF4444;
        hp.barBgColor = 0x99111827;
        hp.text = "&f❤ %value% / %max%";
        hp.shadow = true;
        hp.barSmooth = true;
        hp.barTrail = true;
        hp.layer = 1;
        b.nodes.add(hp);

        GuiNode info = new GuiNode();
        info.kind = "text";
        info.id = "hud_info";
        info.text = "&b%player% &7· &a%fps% FPS &7· &e%compass_dir%";
        info.x = 14;
        info.y = 14;
        info.anchor = Anchor.TOP_LEFT;
        info.color = 0xFFFFFFFF;
        info.shadow = true;
        info.layer = 2;
        b.nodes.add(info);
        return b;
    }

    private static ParsedScreenBlock createDefaultScreen(ScriptDocument doc) {
        ParsedScreenBlock b = new ParsedScreenBlock();
        b.title = "Меню";
        b.targetClause = "to player";
        b.contextName = tr("Новый экран", "New Screen");
        b.headerLine = -1;
        b.headerIndent = doc != null && doc.usesSpacesIndent() ? "    " : "\t";
        b.bodyIndent = b.headerIndent + b.headerIndent;

        GuiNode bg = new GuiNode();
        bg.kind = "box";
        bg.id = "bg_card";
        bg.x = 0;
        bg.y = 0;
        bg.w = 240;
        bg.h = 150;
        bg.anchor = Anchor.CENTER;
        bg.color = 0xE60D1322;
        bg.colorSet = true;
        bg.boxGrad = 0xE6162034;
        bg.boxBorder = 0xFF38BDF8;
        bg.boxBorderW = 1;
        bg.boxRadius = 6;
        bg.shadow = true;
        bg.boxBlur = true;
        bg.layer = 0;
        b.nodes.add(bg);

        GuiNode title = new GuiNode();
        title.kind = "text";
        title.id = "lbl_title";
        title.text = "&b&l✦ НОВОЕ МЕНЮ ✦";
        title.x = 0;
        title.y = -52;
        title.anchor = Anchor.CENTER;
        title.color = 0xFFFFFFFF;
        title.shadow = true;
        title.layer = 2;
        b.nodes.add(title);

        GuiNode btn = new GuiNode();
        btn.kind = "button";
        btn.id = "btn_close";
        btn.text = "Закрыть";
        btn.x = 0;
        btn.y = 48;
        btn.w = 96;
        btn.h = 20;
        btn.anchor = Anchor.CENTER;
        btn.runAction = "close";
        btn.layer = 2;
        b.nodes.add(btn);

        return b;
    }

    /** Создаёт готовый шаблон замены или оверлея поверх ванильного экрана и переключается на него. */
    private static void createVanillaReplacementPreset(ScriptDocument doc, String kind) {
        createVanillaReplacementPreset(doc, kind, false);
    }

    private static void createVanillaReplacementPreset(ScriptDocument doc, String kind, boolean asOverlay) {
        if (asOverlay && !isVanillaHudTarget(kind)) {
            createVanillaOverlayPreset(doc, kind);
            return;
        }
        ParsedScreenBlock b = new ParsedScreenBlock();
        b.vanillaReplace = kind;
        b.vanillaOverlayMode = false;
        b.headerLine = -1;
        b.headerIndent = doc != null && doc.usesSpacesIndent() ? "    " : "\t";
        b.bodyIndent = b.headerIndent + b.headerIndent;
        b.enterAnim = "fade";

        if ("tab".equals(kind)) {
            b.isHud = true;
            b.title = "custom_tab";
            b.targetClause = "for player";
            b.contextName = "on open tab";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "tab_bg";
            bg.x = 0; bg.y = 14; bg.w = 240; bg.h = 150;
            bg.anchor = Anchor.TOP;
            bg.color = 0xD80B1220; bg.colorSet = true; bg.boxGrad = 0xD8152035;
            bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 8; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = "tab_title";
            hdr.text = "&#38BDF8&l✦ SERVER ONLINE &7(%online%/%max_players%)";
            hdr.x = 0; hdr.y = 24; hdr.anchor = Anchor.TOP;
            hdr.color = 0xFFFFFFFF; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode list = new GuiNode();
            list.kind = "text"; list.id = "tab_players";
            list.text = "&f%online_players%";
            list.x = 0; list.y = 46; list.anchor = Anchor.TOP;
            list.color = 0xFFE2E8F0; list.shadow = true; list.layer = 2;
            b.nodes.add(list);
        } else if ("chat".equals(kind)) {
            b.isHud = false;
            b.dimBackground = false;
            b.title = "custom_chat";
            b.targetClause = "to player";
            b.contextName = "on open chat";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "chat_bg";
            bg.x = 12; bg.y = -14; bg.w = 290; bg.h = 34;
            bg.anchor = Anchor.BOTTOM_LEFT;
            bg.color = 0xE60B1220; bg.colorSet = true;
            bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 6; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode inp = new GuiNode();
            inp.kind = "input"; inp.id = "chat_msg";
            inp.x = 18; inp.y = -21; inp.w = 216; inp.h = 20;
            inp.anchor = Anchor.BOTTOM_LEFT;
            inp.placeholder = tr("Введите сообщение...", "Type a message...");
            inp.layer = 2;
            b.nodes.add(inp);

            GuiNode sendBtn = new GuiNode();
            sendBtn.kind = "button"; sendBtn.id = "chat_send";
            sendBtn.text = tr("Отправить", "Send");
            sendBtn.x = 240; sendBtn.y = -21; sendBtn.w = 56; sendBtn.h = 20;
            sendBtn.anchor = Anchor.BOTTOM_LEFT;
            sendBtn.runAction = "close";
            sendBtn.layer = 2;
            b.nodes.add(sendBtn);
        } else if ("inventory".equals(kind)) {
            b.isHud = false;
            b.title = "custom_inventory";
            b.targetClause = "to player";
            b.contextName = "on open inventory";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "inv_bg";
            bg.x = 0; bg.y = 0; bg.w = 260; bg.h = 166;
            bg.anchor = Anchor.CENTER;
            bg.color = 0xEB0E1525; bg.colorSet = true; bg.boxGrad = 0xEB172238;
            bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 8; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = "inv_title";
            hdr.text = "&#38BDF8&l" + tr("ИНВЕНТАРЬ", "INVENTORY") + " &7· %player%";
            hdr.x = 0; hdr.y = -66; hdr.anchor = Anchor.CENTER;
            hdr.color = 0xFFFFFFFF; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode closeBtn = new GuiNode();
            closeBtn.kind = "button"; closeBtn.id = "inv_close";
            closeBtn.text = tr("Закрыть", "Close");
            closeBtn.x = 0; closeBtn.y = 60; closeBtn.w = 92; closeBtn.h = 18;
            closeBtn.anchor = Anchor.CENTER;
            closeBtn.runAction = "close";
            closeBtn.layer = 2;
            b.nodes.add(closeBtn);
        } else if ("pause".equals(kind)) {
            // pause (ESC)
            b.isHud = false;
            b.title = "custom_pause";
            b.targetClause = "to player";
            b.contextName = "on open pause";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "esc_bg";
            bg.x = 0; bg.y = 0; bg.w = 210; bg.h = 166;
            bg.anchor = Anchor.CENTER;
            bg.color = 0xE80B1220; bg.colorSet = true; bg.boxGrad = 0xE8162034;
            bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 8; bg.shadow = true; bg.boxBlur = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = "esc_title";
            hdr.text = "&#38BDF8&l✦ " + tr("ПАУЗА", "GAME MENU") + " ✦";
            hdr.x = 0; hdr.y = -62; hdr.anchor = Anchor.CENTER;
            hdr.color = 0xFFFFFFFF; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode bResume = new GuiNode();
            bResume.kind = "button"; bResume.id = "esc_resume";
            bResume.text = tr("Продолжить", "Back to Game");
            bResume.x = 0; bResume.y = -28; bResume.w = 156; bResume.h = 20;
            bResume.anchor = Anchor.CENTER; bResume.runAction = "close"; bResume.layer = 2;
            b.nodes.add(bResume);

            GuiNode bOpts = new GuiNode();
            bOpts.kind = "button"; bOpts.id = "esc_options";
            bOpts.text = tr("Настройки...", "Options...");
            bOpts.x = 0; bOpts.y = -2; bOpts.w = 156; bOpts.h = 20;
            bOpts.anchor = Anchor.CENTER; bOpts.runAction = "vanilla:options"; bOpts.layer = 2;
            b.nodes.add(bOpts);

            GuiNode bCtrl = new GuiNode();
            bCtrl.kind = "button"; bCtrl.id = "esc_controls";
            bCtrl.text = tr("Управление...", "Controls...");
            bCtrl.x = 0; bCtrl.y = 24; bCtrl.w = 156; bCtrl.h = 20;
            bCtrl.anchor = Anchor.CENTER; bCtrl.runAction = "vanilla:controls"; bCtrl.layer = 2;
            b.nodes.add(bCtrl);

            GuiNode bQuit = new GuiNode();
            bQuit.kind = "button"; bQuit.id = "esc_disconnect";
            bQuit.text = "&c" + tr("Выйти", "Disconnect");
            bQuit.x = 0; bQuit.y = 52; bQuit.w = 156; bQuit.h = 20;
            bQuit.anchor = Anchor.CENTER; bQuit.runAction = "vanilla:disconnect"; bQuit.layer = 2;
            b.nodes.add(bQuit);
        } else if ("death".equals(kind)) {
            b.isHud = false;
            b.title = "custom_death";
            b.targetClause = "to player";
            b.contextName = "on open death";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "death_bg";
            bg.x = 0; bg.y = 0; bg.w = 246; bg.h = 148; bg.anchor = Anchor.CENTER;
            bg.color = 0xEE180B10; bg.colorSet = true; bg.boxGrad = 0xEE2B1018;
            bg.boxBorder = 0xFFEF4444; bg.boxBorderW = 1; bg.boxRadius = 10; bg.shadow = true; bg.boxBlur = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = "death_title";
            hdr.text = "&#F87171&l" + tr("ВЫ ПОГИБЛИ", "YOU DIED");
            hdr.x = 0; hdr.y = -46; hdr.anchor = Anchor.CENTER; hdr.scale = 1.4; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode sub = new GuiNode();
            sub.kind = "text"; sub.id = "death_sub";
            sub.text = "&7" + tr("Игрок %player% выведен из строя", "Player %player% was eliminated");
            sub.x = 0; sub.y = -20; sub.anchor = Anchor.CENTER; sub.shadow = true; sub.layer = 2;
            b.nodes.add(sub);

            GuiNode bResp = new GuiNode();
            bResp.kind = "button"; bResp.id = "death_respawn";
            bResp.text = "&a&l" + tr("Возродиться", "Respawn");
            bResp.x = 0; bResp.y = 14; bResp.w = 166; bResp.h = 22;
            bResp.anchor = Anchor.CENTER; bResp.runAction = "vanilla:respawn"; bResp.layer = 2;
            b.nodes.add(bResp);

            GuiNode bLeave = new GuiNode();
            bLeave.kind = "button"; bLeave.id = "death_quit";
            bLeave.text = "&c" + tr("Выйти в меню", "Title Screen");
            bLeave.x = 0; bLeave.y = 44; bLeave.w = 166; bLeave.h = 20;
            bLeave.anchor = Anchor.CENTER; bLeave.runAction = "vanilla:disconnect"; bLeave.layer = 2;
            b.nodes.add(bLeave);
        } else if ("hud_hotbar".equals(kind)) {
            b.isHud = true;
            b.title = "custom_hotbar";
            b.targetClause = "for player";
            b.contextName = "on join or load";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "hb_bg";
            bg.x = 0; bg.y = -8; bg.w = 212; bg.h = 34; bg.anchor = Anchor.BOTTOM;
            bg.color = 0xDD0B1220; bg.colorSet = true; bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 8; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hb = new GuiNode();
            hb.kind = "hotbar"; hb.id = "hb_slots";
            hb.x = 0; hb.y = -13; hb.anchor = Anchor.BOTTOM; hb.color = 0xFF38BDF8; hb.layer = 2;
            b.nodes.add(hb);
        } else if ("hud_vitals".equals(kind)) {
            b.isHud = true;
            b.title = "custom_vitals";
            b.targetClause = "for player";
            b.contextName = "on join or load";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "vit_bg";
            bg.x = 12; bg.y = -12; bg.w = 158; bg.h = 56; bg.anchor = Anchor.BOTTOM_LEFT;
            bg.color = 0xDD0B1220; bg.colorSet = true; bg.boxBorder = 0xFF334155; bg.boxBorderW = 1; bg.boxRadius = 7; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hp = new GuiNode();
            hp.kind = "bar"; hp.id = "vit_hp"; hp.barValue = "health"; hp.barMax = "max_health";
            hp.x = 20; hp.y = -50; hp.w = 142; hp.h = 10; hp.anchor = Anchor.BOTTOM_LEFT;
            hp.color = 0xFFEF4444; hp.barBgColor = 0xCC1E1015; hp.barSmooth = true; hp.barTrail = true; hp.text = "HP %value%/%max%"; hp.shadow = true; hp.layer = 2;
            b.nodes.add(hp);

            GuiNode food = new GuiNode();
            food.kind = "bar"; food.id = "vit_food"; food.barValue = "food"; food.barMax = "20";
            food.x = 20; food.y = -34; food.w = 142; food.h = 8; food.anchor = Anchor.BOTTOM_LEFT;
            food.color = 0xFFF59E0B; food.barBgColor = 0xCC1E180E; food.barSmooth = true; food.layer = 2;
            b.nodes.add(food);

            GuiNode xp = new GuiNode();
            xp.kind = "bar"; xp.id = "vit_xp"; xp.barValue = "xp"; xp.barMax = "1";
            xp.x = 20; xp.y = -20; xp.w = 142; xp.h = 6; xp.anchor = Anchor.BOTTOM_LEFT;
            xp.color = 0xFF22C55E; xp.barBgColor = 0xCC0C1D13; xp.barSmooth = true; xp.layer = 2;
            b.nodes.add(xp);
        } else if ("hud_bossbar".equals(kind)) {
            b.isHud = true;
            b.title = "custom_bossbar";
            b.targetClause = "for player";
            b.contextName = "on join or load";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "bb_bg";
            bg.x = 0; bg.y = 8; bg.w = 240; bg.h = 30; bg.anchor = Anchor.TOP;
            bg.color = 0xDD140B1C; bg.colorSet = true; bg.boxBorder = 0xFFA855F7; bg.boxBorderW = 1; bg.boxRadius = 7; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode t = new GuiNode();
            t.kind = "text"; t.id = "bb_title"; t.text = "&#E879F9&l" + tr("БОСС СЕКТОРА", "SECTOR BOSS");
            t.x = 0; t.y = 12; t.anchor = Anchor.TOP; t.shadow = true; t.layer = 2;
            b.nodes.add(t);

            GuiNode bar = new GuiNode();
            bar.kind = "bar"; bar.id = "bb_bar"; bar.barValue = "75"; bar.barMax = "100";
            bar.x = 0; bar.y = 25; bar.w = 216; bar.h = 8; bar.anchor = Anchor.TOP;
            bar.color = 0xFFC084FC; bar.barBgColor = 0xCC1E1028; bar.barSmooth = true; bar.barTrail = true; bar.layer = 2;
            b.nodes.add(bar);
        } else if ("hud_scoreboard".equals(kind)) {
            b.isHud = true;
            b.title = "custom_scoreboard";
            b.targetClause = "for player";
            b.contextName = "on join or load";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "sb_bg";
            bg.x = -10; bg.y = 0; bg.w = 138; bg.h = 98; bg.anchor = Anchor.RIGHT;
            bg.color = 0xD80B1220; bg.colorSet = true; bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 7; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = "sb_hdr"; hdr.text = "&#38BDF8&lSERVER INFO";
            hdr.x = -79; hdr.y = -38; hdr.anchor = Anchor.RIGHT; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode l1 = new GuiNode();
            l1.kind = "text"; l1.id = "sb_l1"; l1.text = "&7" + tr("Игрок: ", "Player: ") + "&f%player%";
            l1.x = -140; l1.y = -18; l1.anchor = Anchor.RIGHT; l1.shadow = true; l1.layer = 2;
            b.nodes.add(l1);

            GuiNode l2 = new GuiNode();
            l2.kind = "text"; l2.id = "sb_l2"; l2.text = "&7" + tr("Онлайн: ", "Online: ") + "&a%online%";
            l2.x = -140; l2.y = -2; l2.anchor = Anchor.RIGHT; l2.shadow = true; l2.layer = 2;
            b.nodes.add(l2);

            GuiNode l3 = new GuiNode();
            l3.kind = "text"; l3.id = "sb_l3"; l3.text = "&7FPS / Ping: &e%fps% &7/ &b%ping%ms";
            l3.x = -140; l3.y = 16; l3.anchor = Anchor.RIGHT; l3.shadow = true; l3.layer = 2;
            b.nodes.add(l3);
        } else if ("hud_crosshair".equals(kind)) {
            b.isHud = true;
            b.title = "custom_crosshair";
            b.targetClause = "for player";
            b.contextName = "on join or load";

            GuiNode dot = new GuiNode();
            dot.kind = "box"; dot.id = "xh_dot";
            dot.x = 0; dot.y = 0; dot.w = 3; dot.h = 3; dot.anchor = Anchor.CENTER;
            dot.color = 0xFF38BDF8; dot.colorSet = true; dot.boxRadius = 1; dot.layer = 2;
            b.nodes.add(dot);

            GuiNode lBar = new GuiNode();
            lBar.kind = "box"; lBar.id = "xh_l"; lBar.x = -7; lBar.y = 0; lBar.w = 5; lBar.h = 1; lBar.anchor = Anchor.CENTER;
            lBar.color = 0xDDFFFFFF; lBar.colorSet = true; lBar.layer = 2; b.nodes.add(lBar);

            GuiNode rBar = new GuiNode();
            rBar.kind = "box"; rBar.id = "xh_r"; rBar.x = 7; rBar.y = 0; rBar.w = 5; rBar.h = 1; rBar.anchor = Anchor.CENTER;
            rBar.color = 0xDDFFFFFF; rBar.colorSet = true; rBar.layer = 2; b.nodes.add(rBar);
        } else if ("hud_debug".equals(kind)) {
            b.isHud = true;
            b.title = "custom_debug";
            b.targetClause = "for player";
            b.contextName = "on join or load";

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "dbg_bg";
            bg.x = 8; bg.y = 8; bg.w = 186; bg.h = 44; bg.anchor = Anchor.TOP_LEFT;
            bg.color = 0xCC0B1220; bg.colorSet = true; bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 6; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode l1 = new GuiNode();
            l1.kind = "text"; l1.id = "dbg_l1"; l1.text = "&#38BDF8&lFPS: &f%fps%  &#64748B|  &#4ADE80Ping: &f%ping%ms";
            l1.x = 16; l1.y = 14; l1.anchor = Anchor.TOP_LEFT; l1.shadow = true; l1.layer = 2;
            b.nodes.add(l1);

            GuiNode l2 = new GuiNode();
            l2.kind = "text"; l2.id = "dbg_l2"; l2.text = "&7XYZ: &f%client_x%, %client_y%, %client_z%  &7(%compass_dir%)";
            l2.x = 16; l2.y = 28; l2.anchor = Anchor.TOP_LEFT; l2.shadow = true; l2.layer = 2;
            b.nodes.add(l2);

            GuiNode l3 = new GuiNode();
            l3.kind = "text"; l3.id = "dbg_l3"; l3.text = "&7Biome: &e%biome%  &7Time: &f%time_hhmm%";
            l3.x = 16; l3.y = 40; l3.anchor = Anchor.TOP_LEFT; l3.shadow = true; l3.layer = 2;
            b.nodes.add(l3);
        } else if ("hud_loading".equals(kind)) {
            b.isHud = true;
            b.title = "custom_loading";
            b.targetClause = "for player";
            b.contextName = "on resource download start";
            b.exitAnim = "fade_out";

            GuiNode fs = new GuiNode();
            fs.kind = "box"; fs.id = "load_bg"; fs.boxFullscreen = true;
            fs.x = 0; fs.y = 0; fs.w = 420; fs.h = 240; fs.anchor = Anchor.CENTER;
            fs.color = 0xFF060A13; fs.colorSet = true; fs.boxGrad = 0xFF0E1729; fs.layer = 100;
            b.nodes.add(fs);

            GuiNode card = new GuiNode();
            card.kind = "box"; card.id = "load_card";
            card.x = 0; card.y = 0; card.w = 290; card.h = 116; card.anchor = Anchor.CENTER;
            card.color = 0xEC0B1220; card.colorSet = true; card.boxGrad = 0xEC142038;
            card.boxBorder = 0xFF38BDF8; card.boxBorderW = 1; card.boxRadius = 10; card.shadow = true; card.layer = 101;
            b.nodes.add(card);

            GuiNode title = new GuiNode();
            title.kind = "text"; title.id = "load_title";
            title.text = "&#38BDF8&l" + tr("ЗАГРУЗКА РЕСУРСОВ", "LOADING RESOURCES");
            title.x = 0; title.y = -34; title.anchor = Anchor.CENTER; title.shadow = true; title.layer = 102;
            b.nodes.add(title);

            GuiNode pct = new GuiNode();
            pct.kind = "text"; pct.id = "load_pct";
            pct.text = "&f&l%client_loading_percent%%";
            pct.x = 0; pct.y = -12; pct.anchor = Anchor.CENTER; pct.shadow = true; pct.layer = 102;
            b.nodes.add(pct);

            GuiNode bar = new GuiNode();
            bar.kind = "bar"; bar.id = "load_bar"; bar.barValue = "client_loading_percent"; bar.barMax = "100";
            bar.x = 0; bar.y = 12; bar.w = 240; bar.h = 10; bar.anchor = Anchor.CENTER;
            bar.color = 0xFF38BDF8; bar.barBgColor = 0xCC070C17; bar.barSmooth = true; bar.layer = 102;
            b.nodes.add(bar);

            GuiNode sub = new GuiNode();
            sub.kind = "text"; sub.id = "load_sub";
            sub.text = "&7%client_download_file_name%";
            sub.x = 0; sub.y = 34; sub.anchor = Anchor.CENTER; sub.shadow = true; sub.layer = 102;
            b.nodes.add(sub);
        } else {
            // Универсальный шаблон для любого другого ванильного меню (advancements, stats, options, social, chest, crafting, villager, book, sign, sleep...)
            b.isHud = false;
            b.title = "custom_" + kind;
            b.targetClause = "to player";
            b.contextName = "on open " + kind;

            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = kind + "_bg";
            bg.x = 0; bg.y = 0; bg.w = 250; bg.h = 156; bg.anchor = Anchor.CENTER;
            bg.color = 0xEB0B1220; bg.colorSet = true; bg.boxGrad = 0xEB142038;
            bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 8; bg.shadow = true; bg.boxBlur = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = kind + "_title";
            hdr.text = "&#38BDF8&l✦ " + vanillaShortLabel(kind).toUpperCase(Locale.ROOT) + " ✦";
            hdr.x = 0; hdr.y = -58; hdr.anchor = Anchor.CENTER; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode info = new GuiNode();
            info.kind = "text"; info.id = kind + "_info";
            info.text = "&7" + tr("Кастомная замена ванильного меню: ", "Custom replacement for vanilla menu: ") + "&e" + kind;
            info.x = 0; info.y = -12; info.anchor = Anchor.CENTER; info.shadow = true; info.layer = 2;
            b.nodes.add(info);

            GuiNode closeBtn = new GuiNode();
            closeBtn.kind = "button"; closeBtn.id = kind + "_close";
            closeBtn.text = tr("Закрыть", "Close");
            closeBtn.x = 0; closeBtn.y = 50; closeBtn.w = 110; closeBtn.h = 20;
            closeBtn.anchor = Anchor.CENTER; closeBtn.runAction = "close"; closeBtn.layer = 2;
            b.nodes.add(closeBtn);
        }

        screens.add(b);
        activeScreenIdx = screens.size() - 1;
        selectedNodeIdx = -1;
        dirtyOnCanvas = true;
        ClientToasts.push(tr("&aСоздан шаблон замены &e" + kind + "&a! Нажмите «Применить» для вставки в скрипт",
                "&aCreated &e" + kind + "&a replacement preset! Click Apply to insert into script"));
    }

    /** Создаёт интерактивный оверлей поверх ванильного меню (не отменяет само меню, например панель справа от инвентаря). */
    private static void createVanillaOverlayPreset(ScriptDocument doc, String kind) {
        ParsedScreenBlock b = new ParsedScreenBlock();
        b.vanillaReplace = kind;
        b.vanillaOverlayMode = true;
        b.isHud = false;
        b.dimBackground = false;
        b.title = kind + "_panel";
        b.targetClause = "for player";
        b.contextName = "on open " + kind;
        b.headerLine = -1;
        b.headerIndent = doc != null && doc.usesSpacesIndent() ? "    " : "\t";
        b.bodyIndent = b.headerIndent + b.headerIndent;
        b.enterAnim = "slide_right";

        boolean isContainer = "inventory".equals(kind) || "chest".equals(kind) || "crafting".equals(kind)
                || "furnace".equals(kind) || "anvil".equals(kind) || "enchanting".equals(kind);
        if (isContainer) {
            // Аккуратная боковая панель вплотную справа от 176×166 ванильного инвентаря/контейнера!
            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "ovr_bg";
            bg.x = 136; bg.y = 0; bg.w = 88; bg.h = 166; bg.anchor = Anchor.CENTER;
            bg.color = 0xE80D1524; bg.colorSet = true; bg.boxGrad = 0xE8162238;
            bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 7; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = "ovr_title";
            hdr.text = "&#38BDF8&l✦ " + tr("МЕНЮ", "MENU");
            hdr.x = 136; hdr.y = -68; hdr.anchor = Anchor.CENTER; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode b1 = new GuiNode();
            b1.kind = "button"; b1.id = "ovr_btn1";
            b1.text = tr("🎒 Рюкзак", "🎒 Backpack");
            b1.x = 136; b1.y = -40; b1.w = 74; b1.h = 20; b1.anchor = Anchor.CENTER;
            b1.runAction = "say backpack"; b1.layer = 2;
            b.nodes.add(b1);

            GuiNode b2 = new GuiNode();
            b2.kind = "button"; b2.id = "ovr_btn2";
            b2.text = tr("🔨 Крафты", "🔨 Crafts");
            b2.x = 136; b2.y = -14; b2.w = 74; b2.h = 20; b2.anchor = Anchor.CENTER;
            b2.runAction = "say crafts"; b2.layer = 2;
            b.nodes.add(b2);

            GuiNode b3 = new GuiNode();
            b3.kind = "button"; b3.id = "ovr_btn3";
            b3.text = tr("⭐ Навыки", "⭐ Skills");
            b3.x = 136; b3.y = 12; b3.w = 74; b3.h = 20; b3.anchor = Anchor.CENTER;
            b3.runAction = "say skills"; b3.layer = 2;
            b.nodes.add(b3);

            GuiNode stat = new GuiNode();
            stat.kind = "text"; stat.id = "ovr_stat";
            stat.text = "&7HP: &c%health% &7| &e%player%";
            stat.x = 136; stat.y = 58; stat.anchor = Anchor.CENTER; stat.scale = 0.85; stat.shadow = true; stat.layer = 2;
            b.nodes.add(stat);
        } else {
            // Боковая карточка справа от кнопок ванильного ESC / Настроек
            GuiNode bg = new GuiNode();
            bg.kind = "box"; bg.id = "ovr_bg";
            bg.x = -14; bg.y = 0; bg.w = 112; bg.h = 124; bg.anchor = Anchor.RIGHT;
            bg.color = 0xE60D1524; bg.colorSet = true; bg.boxGrad = 0xE6162238;
            bg.boxBorder = 0xFF38BDF8; bg.boxBorderW = 1; bg.boxRadius = 7; bg.shadow = true; bg.layer = 0;
            b.nodes.add(bg);

            GuiNode hdr = new GuiNode();
            hdr.kind = "text"; hdr.id = "ovr_title";
            hdr.text = "&#38BDF8&l" + tr("СЕРВЕР", "SERVER");
            hdr.x = -70; hdr.y = -46; hdr.anchor = Anchor.RIGHT; hdr.shadow = true; hdr.layer = 2;
            b.nodes.add(hdr);

            GuiNode b1 = new GuiNode();
            b1.kind = "button"; b1.id = "ovr_site";
            b1.text = tr("🌐 Правила", "🌐 Rules");
            b1.x = -22; b1.y = -18; b1.w = 96; b1.h = 20; b1.anchor = Anchor.RIGHT;
            b1.runAction = "say rules"; b1.layer = 2;
            b.nodes.add(b1);

            GuiNode b2 = new GuiNode();
            b2.kind = "button"; b2.id = "ovr_help";
            b2.text = tr("❓ Помощь", "❓ Help");
            b2.x = -22; b2.y = 10; b2.w = 96; b2.h = 20; b2.anchor = Anchor.RIGHT;
            b2.runAction = "say help"; b2.layer = 2;
            b.nodes.add(b2);
        }

        showVanillaBackdrop = true;
        screens.add(b);
        activeScreenIdx = screens.size() - 1;
        selectedNodeIdx = -1;
        dirtyOnCanvas = true;
        ClientToasts.push(tr("&aСоздан оверлей поверх &e" + vanillaShortLabel(kind) + "&a! Нажмите «В скрипт»",
                "&aCreated overlay on &e" + vanillaShortLabel(kind) + "&a! Click Apply to insert"));
    }

    private record RawNestedRow(String line, List<String> childLines) {
    }

    private static String stripTrailingComment(String s) {
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
            } else if (ch == '#' && !inQuotes) {
                // Не обрезаем hex-цвета (#RGB, #RGBA, #RRGGBB, #AARRGGBB) — комментарием считается только не-hex '#'
                int j = i + 1;
                while (j < s.length() && !Character.isWhitespace(s.charAt(j)) && s.charAt(j) != ',' && s.charAt(j) != ':') {
                    j++;
                }
                int hexLen = j - (i + 1);
                boolean isHexColor = (hexLen == 3 || hexLen == 4 || hexLen == 6 || hexLen == 8);
                if (isHexColor) {
                    for (int k = i + 1; k < j; k++) {
                        char hc = s.charAt(k);
                        if (!((hc >= '0' && hc <= '9') || (hc >= 'a' && hc <= 'f') || (hc >= 'A' && hc <= 'F'))) {
                            isHexColor = false;
                            break;
                        }
                    }
                }
                if (isHexColor) {
                    i = j - 1;
                    continue;
                }
                return s.substring(0, i).strip();
            }
        }
        return s.strip();
    }

    private static void parseScreenBlockLines(List<String> lines, int start, int end, ParsedScreenBlock block) {
        List<String> pendingComments = new ArrayList<>();
        int i = start;
        while (i < end) {
            String raw = lines.get(i);
            String stripped = raw.strip();
            if (stripped.isEmpty()) {
                i++;
                continue;
            }
            if (stripped.startsWith("#")) {
                pendingComments.add(stripped);
                i++;
                continue;
            }
            int elemIndent = indentOf(raw);
            String expanded = expandOptions(stripped);
            String cleanNoComment = stripTrailingComment(expanded);
            boolean isListBlock = cleanNoComment.toLowerCase(Locale.ROOT).startsWith("list ")
                    || cleanNoComment.toLowerCase(Locale.ROOT).startsWith("list:")
                    || cleanNoComment.equalsIgnoreCase("list");
            List<RawNestedRow> nestedRows = new ArrayList<>();
            int nextI = i + 1;
            if (isListBlock) {
                boolean hasColon = cleanNoComment.endsWith(":");
                // Даже если пользователь забыл двоеточие в конце строки list, но ниже с отступом идут row/separator/empty — не теряем их!
                int peek = nextI;
                while (peek < end && (lines.get(peek).strip().isEmpty() || lines.get(peek).strip().startsWith("#"))) {
                    peek++;
                }
                boolean hasIndentedRows = peek < end && indentOf(lines.get(peek)) > elemIndent;
                if (hasColon || hasIndentedRows) {
                    int rowIndent = -1;
                    while (nextI < end) {
                        String nRaw = lines.get(nextI);
                        String nStrip = nRaw.strip();
                        if (nStrip.isEmpty() || nStrip.startsWith("#")) {
                            nextI++;
                            continue;
                        }
                        int nInd = indentOf(nRaw);
                        if (nInd <= elemIndent) break;
                        String nExp = expandOptions(nStrip);
                        if (rowIndent < 0) rowIndent = nInd;
                        if (nInd <= rowIndent) {
                            rowIndent = nInd;
                            nestedRows.add(new RawNestedRow(nExp, new ArrayList<>()));
                        } else if (!nestedRows.isEmpty()) {
                            nestedRows.get(nestedRows.size() - 1).childLines().add(nExp);
                        } else {
                            nestedRows.add(new RawNestedRow(nExp, new ArrayList<>()));
                        }
                        nextI++;
                    }
                }
            }
            GuiNode node = parseSingleElementLine(cleanNoComment, nestedRows);
            node.sourceLine = i;
            node.leadingComments.addAll(pendingComments);
            pendingComments.clear();
            // Автоблокировка гигантских прозрачных фонов-ловушек клика (как 2000x2000 в td.sc), чтобы они не мешали кликать на холсте
            if ("box".equals(node.kind) && node.w >= 900 && node.h >= 900 && ((node.color >>> 24) == 0)) {
                node.editorLocked = true;
            }
            block.nodes.add(node);
            i = nextI;
        }
    }

    private static GuiNode parseSingleElementLine(String lineText, List<RawNestedRow> nestedRows) {
        GuiNode n = new GuiNode();
        String clean = lineText.endsWith(":") ? lineText.substring(0, lineText.length() - 1).strip() : lineText;
        try {
            List<Token> t = Tokenizer.tokenize(clean);
            if (t.isEmpty()) {
                n.kind = "raw";
                n.rawUnparsedLine = lineText;
                return n;
            }
            String kind = word(t, 0);
            int idx = 1;
            switch (kind) {
                case "text" -> {
                    n.kind = "text";
                    n.text = t.size() > 1 ? t.get(1).value() : "Текст";
                    n.w = 0;
                    n.h = 0;
                    idx = 2;
                }
                case "scrolling" -> {
                    if (word(t, 1).equals("text")) {
                        n.kind = "text";
                        n.text = t.size() > 2 ? t.get(2).value() : "Бегущая строка";
                        n.w = 120;
                        n.h = 14;
                        n.marqueeSpeed = 45;
                        idx = 3;
                    } else {
                        n.kind = "raw";
                        n.rawUnparsedLine = lineText;
                        return n;
                    }
                }
                case "button" -> {
                    n.kind = "button";
                    n.text = t.size() > 1 ? t.get(1).value() : "Кнопка";
                    n.w = 100;
                    n.h = 20;
                    n.runAction = "close";
                    idx = 2;
                }
                case "image" -> {
                    n.kind = "image";
                    n.text = t.size() > 1 ? t.get(1).value() : "minecraft:textures/item/diamond.png";
                    n.w = 16;
                    n.h = 16;
                    idx = 2;
                }
                case "box", "rect" -> {
                    n.kind = "box";
                    n.w = 100;
                    n.h = 60;
                    n.color = 0xCC111827;
                    idx = 1;
                }
                case "slot" -> {
                    n.kind = "slot";
                    n.w = 18;
                    n.h = 18;
                    String what = word(t, 1);
                    idx = 2;
                    if (what.equals("hotbar") && t.size() > 2 && !t.get(2).quoted() && t.get(2).value().matches("\\d+")) {
                        n.slotContent = SlotElement.Content.HOTBAR;
                        n.slotCount = parseIntSafe(t.get(2).value(), 1);
                        idx = 3;
                    } else if ((what.equals("image") || what.equals("text")) && t.size() > 2 && t.get(2).quoted()) {
                        n.slotContent = what.equals("image") ? SlotElement.Content.IMAGE : SlotElement.Content.TEXT;
                        n.text = t.get(2).value();
                        idx = 3;
                    } else {
                        n.slotContent = SlotElement.Content.ITEM;
                        n.text = t.size() > 1 ? t.get(1).value() : "diamond";
                        if (t.size() > 2 && !t.get(2).quoted() && t.get(2).value().matches("\\d+")) {
                            n.slotCount = parseIntSafe(t.get(2).value(), 1);
                            idx = 3;
                        }
                    }
                }
                case "hotbar" -> {
                    n.kind = "hotbar";
                    n.w = 180;
                    n.h = 20;
                    n.anchor = Anchor.BOTTOM;
                    n.color = 0xFF38BDF8;
                    idx = 1;
                }
                case "bar", "progress" -> {
                    n.kind = "bar";
                    n.barMax = "";
                    n.w = 80;
                    n.h = 8;
                    n.color = 0xFF4CAF50;
                    if (t.size() > 1 && t.get(1).quoted()) {
                        n.id = t.get(1).value();
                        idx = 2;
                    }
                }
                case "input" -> {
                    n.kind = "input";
                    n.w = 140;
                    n.h = 20;
                    if (t.size() > 1 && t.get(1).quoted()) {
                        n.id = t.get(1).value();
                        idx = 2;
                    }
                }
                case "slider" -> {
                    n.kind = "slider";
                    n.w = 150;
                    n.h = 20;
                    if (t.size() > 1 && t.get(1).quoted()) {
                        n.text = t.get(1).value();
                        idx = 2;
                    }
                }
                case "toggle", "checkbox" -> {
                    n.kind = "toggle";
                    n.w = 130;
                    n.h = 20;
                    if (t.size() > 1 && t.get(1).quoted()) {
                        n.text = t.get(1).value();
                        idx = 2;
                    }
                }
                case "entity", "player", "skin" -> {
                    boolean isPl = !kind.equals("entity");
                    n.kind = isPl ? "player" : "entity";
                    n.w = EntityElement.DEFAULT_WIDTH;
                    n.h = EntityElement.DEFAULT_HEIGHT;
                    idx = 1;
                    if (t.size() > 1) {
                        Token first = t.get(1);
                        String fw = first.value().toLowerCase(Locale.ROOT);
                        if (first.quoted() || !isEntityOptWord(fw)) {
                            n.text = first.value();
                            idx = 2;
                        }
                    }
                    if (!isPl && ("player".equalsIgnoreCase(n.text) || "minecraft:player".equalsIgnoreCase(n.text) || "self".equalsIgnoreCase(n.text))) {
                        n.kind = "player";
                    }
                }
                case "list" -> {
                    n.kind = "list";
                    n.w = 120;
                    n.h = 140;
                    for (RawNestedRow rEntry : nestedRows) {
                        ListRowNode parsedRow = parseListRowLine(rEntry.line(), rEntry.childLines());
                        if (parsedRow != null) {
                            n.listRows.add(parsedRow);
                        }
                    }
                }
                case "camera", "cam", "monitor", "cctv", "mirror", "perspective", "persp" -> {
                    boolean isMir = kind.equals("mirror");
                    n.kind = isMir ? "mirror" : "camera";
                    n.w = isMir ? 110 : 120;
                    n.h = isMir ? 110 : 80;
                    n.camFps = isMir ? 20 : 15;
                    n.camRes = isMir ? "256x256" : "256x160";
                    n.camFilter = isMir ? "none" : "crt";
                    n.camMirrorMode = "auto";
                    idx = 1;
                    if (t.size() > 1 && t.get(1).quoted()) {
                        n.id = t.get(1).value();
                        idx = 2;
                    }
                }
                default -> {
                    n.kind = "raw";
                    n.rawUnparsedLine = lineText;
                    return n;
                }
            }

            while (idx < t.size()) {
                String opt = word(t, idx);
                switch (opt) {
                    case "at" -> {
                        if (idx + 2 < t.size()) {
                            n.x = parseIntSafe(t.get(idx + 1).value(), 0);
                            n.y = parseIntSafe(t.get(idx + 2).value(), 0);
                        }
                        idx += 3;
                    }
                    case "size", "texture" -> {
                        if (idx + 1 < t.size()) {
                            Matcher m = SIZE_PAT.matcher(t.get(idx + 1).value());
                            if (m.matches()) {
                                int sw = Integer.parseInt(m.group(1));
                                int sh = Integer.parseInt(m.group(2));
                                if (opt.equals("size")) {
                                    n.w = sw;
                                    n.h = sh;
                                } else {
                                    n.texW = sw;
                                    n.texH = sh;
                                }
                            }
                        }
                        idx += 2;
                    }
                    case "anchor" -> {
                        if (idx + 1 < t.size()) {
                            Anchor a = Anchor.byName(t.get(idx + 1).value());
                            if (a != null) n.anchor = a;
                        }
                        idx += 2;
                    }
                    case "layer" -> {
                        if (idx + 1 < t.size()) n.layer = parseIntSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "id" -> {
                        if (idx + 1 < t.size()) n.id = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "color" -> {
                        if (idx + 1 < t.size()) {
                            n.color = parseColorSafe(t.get(idx + 1).value(), n.color);
                            n.colorSet = true;
                        }
                        idx += 2;
                    }
                    case "gradient", "grad" -> {
                        if (idx + 1 < t.size()) {
                            if ("bar".equals(n.kind)) {
                                n.barColor2 = parseColorSafe(t.get(idx + 1).value(), 0);
                            } else {
                                n.boxGrad = parseColorSafe(t.get(idx + 1).value(), 0);
                                n.styleChanged = true;
                            }
                        }
                        idx += 2;
                    }
                    case "color2", "fill2" -> {
                        if (idx + 1 < t.size()) {
                            n.barColor2 = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                        }
                        idx += 2;
                    }
                    case "border", "outline" -> {
                        if (idx + 1 < t.size()) {
                            String bRaw = word(t, idx + 1);
                            if ("list".equals(n.kind)) {
                                n.listBorderColor = bRaw.equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), ListElement.DEFAULT_BORDER);
                            } else if ("bar".equals(n.kind)) {
                                n.barBorder = bRaw.equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                            } else if ("box".equals(n.kind)) {
                                n.boxBorder = bRaw.equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                            } else {
                                int parsed = bRaw.equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                                n.boxBorder = (parsed >>> 24) == 0 ? 0x00000001 : parsed;
                                n.styleChanged = true;
                            }
                        }
                        idx += 2;
                    }
                    case "border_width", "border-width" -> {
                        if (idx + 1 < t.size()) {
                            if ("bar".equals(n.kind)) {
                                n.barBorderW = Math.max(0, Math.min(8, parseIntSafe(t.get(idx + 1).value(), 1)));
                            } else {
                                n.boxBorderW = Math.max(0, Math.min(16, parseIntSafe(t.get(idx + 1).value(), 1)));
                                n.styleChanged = true;
                            }
                        }
                        idx += 2;
                    }
                    case "radius", "round" -> {
                        if (idx + 1 < t.size()) {
                            if ("bar".equals(n.kind)) {
                                n.barRadius = Math.max(0, Math.min(32, parseIntSafe(t.get(idx + 1).value(), 0)));
                            } else {
                                n.boxRadius = Math.max(0, Math.min(32, parseIntSafe(t.get(idx + 1).value(), 0)));
                                n.styleChanged = true;
                            }
                        }
                        idx += 2;
                    }
                    case "shadow" -> {
                        n.shadow = true;
                        idx++;
                    }
                    case "blur" -> {
                        n.boxBlur = true;
                        n.styleChanged = true;
                        idx++;
                    }
                    case "fullscreen", "fill_screen", "fill-screen" -> {
                        n.boxFullscreen = true;
                        idx++;
                    }
                    case "smooth" -> {
                        n.barSmooth = true;
                        idx++;
                    }
                    case "trail", "damage_trail", "damage-trail" -> {
                        n.barTrail = true;
                        idx++;
                    }
                    case "trail_color", "trail-color" -> {
                        if (idx + 1 < t.size()) {
                            n.barTrailColor = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                            if ((n.barTrailColor >>> 24) > 0) n.barTrail = true;
                        }
                        idx += 2;
                    }
                    case "shimmer" -> {
                        n.barShimmer = true;
                        idx++;
                    }
                    case "stripes" -> {
                        n.barStripes = true;
                        idx++;
                    }
                    case "pulse_low", "pulse-low" -> {
                        n.barPulseLow = true;
                        idx++;
                    }
                    case "bar_anim", "bar-anim" -> {
                        if (idx + 1 < t.size()) {
                            String ba = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                            switch (ba) {
                                case "shimmer" -> n.barShimmer = true;
                                case "stripes" -> n.barStripes = true;
                                case "pulse_low", "pulse" -> n.barPulseLow = true;
                                case "glow" -> n.barGlow = true;
                                case "smooth" -> n.barSmooth = true;
                                case "trail" -> n.barTrail = true;
                            }
                        }
                        idx += 2;
                    }
                    case "segments", "segs" -> {
                        if (idx + 1 < t.size()) {
                            n.barSegments = Math.max(2, Math.min(32, parseIntSafe(t.get(idx + 1).value(), 10)));
                        }
                        idx += 2;
                    }
                    case "thickness", "thick" -> {
                        if (idx + 1 < t.size()) {
                            n.barThickness = Math.max(0, Math.min(64, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "radial", "ring" -> {
                        n.barDir = opt.equals("ring") ? BarDirection.RING : BarDirection.RADIAL;
                        n.barStyle = opt.equals("ring") ? "ring" : "radial";
                        idx++;
                    }
                    case "arc", "gauge", "pill", "segmented", "chevron", "skew", "framed" -> {
                        if ("bar".equals(n.kind)) {
                            n.barStyle = ScreenMeta.normalizeBarStyle(opt);
                        }
                        idx++;
                    }
                    case "bar_style", "bar-style", "slider_style", "slider-style", "toggle_style", "toggle-style",
                            "input_style", "input-style", "button_style", "button-style", "shape" -> {
                        if (idx + 1 < t.size()) {
                            String rawSt = t.get(idx + 1).value();
                            if ("bar".equals(n.kind)) {
                                n.barStyle = ScreenMeta.normalizeBarStyle(rawSt);
                                if ("ring".equals(n.barStyle)) n.barDir = BarDirection.RING;
                                else if ("radial".equals(n.barStyle)) n.barDir = BarDirection.RADIAL;
                            } else if ("slider".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeSliderStyle(rawSt);
                            } else if ("toggle".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeToggleStyle(rawSt);
                            } else if ("input".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeInputStyle(rawSt);
                            } else if ("button".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeButtonStyle(rawSt);
                            }
                        }
                        idx += 2;
                    }
                    case "knob_color", "knob-color" -> {
                        if (idx + 1 < t.size()) {
                            n.knobColor = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                        }
                        idx += 2;
                    }
                    case "track_color", "track-color", "off_color", "off-color" -> {
                        if (idx + 1 < t.size()) {
                            n.trackColor = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                        }
                        idx += 2;
                    }
                    case "focus_color", "focus-color" -> {
                        if (idx + 1 < t.size()) {
                            n.focusColor = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                        }
                        idx += 2;
                    }
                    case "autofocus", "auto_focus", "auto-focus", "focus" -> {
                        if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                                && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.inputAutofocus = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            n.inputAutofocus = true;
                            idx++;
                        }
                    }
                    case "no_value", "no-value" -> {
                        n.sliderShowValue = false;
                        idx++;
                    }
                    case "show_value", "show-value" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.sliderShowValue = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            n.sliderShowValue = true;
                            idx++;
                        }
                    }
                    case "marquee", "scroll_speed", "scroll-speed" -> {
                        if (idx + 1 < t.size() && !t.get(idx + 1).quoted() && t.get(idx + 1).value().matches("\\d+")) {
                            n.marqueeSpeed = Math.max(5, Math.min(400, parseIntSafe(t.get(idx + 1).value(), 45)));
                            idx += 2;
                        } else {
                            n.marqueeSpeed = 45;
                            idx++;
                        }
                    }
                    case "horizontal" -> {
                        if ("list".equals(n.kind)) n.listHoriz = true;
                        else n.boxHoriz = true;
                        idx++;
                    }
                    case "vertical" -> {
                        if ("list".equals(n.kind)) n.listHoriz = false;
                        else n.boxHoriz = false;
                        idx++;
                    }
                    case "select" -> {
                        n.listSelect = true;
                        idx++;
                    }
                    case "header" -> {
                        if (idx + 1 < t.size()) n.listHeader = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "from" -> {
                        if ("camera".equals(n.kind) || "mirror".equals(n.kind)) {
                            if ("mirror".equals(n.kind)) n.camMirrorMode = "pos";
                            if (idx + 3 < t.size() && !t.get(idx + 1).quoted() && !t.get(idx + 2).quoted() && !t.get(idx + 3).quoted()
                                    && isNumericCoordToken(t.get(idx + 1).value()) && isNumericCoordToken(t.get(idx + 2).value()) && isNumericCoordToken(t.get(idx + 3).value())) {
                                n.camFrom = t.get(idx + 1).value() + " " + t.get(idx + 2).value() + " " + t.get(idx + 3).value();
                                idx += 4;
                            } else if (idx + 2 < t.size() && (word(t, idx + 1).equals("npc") || word(t, idx + 1).equals("player") || word(t, idx + 1).equals("entity"))) {
                                n.camFrom = t.get(idx + 1).value() + " \"" + escapeQuotes(t.get(idx + 2).value()) + "\"";
                                idx += 3;
                            } else if (idx + 1 < t.size()) {
                                n.camFrom = t.get(idx + 1).value();
                                idx += 2;
                            } else {
                                idx++;
                            }
                        } else if ("list".equals(n.kind) && idx + 1 < t.size()) {
                            String raw = t.get(idx + 1).value();
                            if (raw.startsWith("{") && raw.endsWith("}")) raw = raw.substring(1, raw.length() - 1);
                            n.listFrom = raw;
                            idx += 2;
                        } else if (idx + 1 < t.size()) {
                            n.sliderMin = parseDoubleSafe(t.get(idx + 1).value(), 0);
                            idx += 2;
                        } else {
                            idx++;
                        }
                    }
                    case "min" -> {
                        if (idx + 1 < t.size()) n.sliderMin = parseDoubleSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "to" -> {
                        if (idx + 1 < t.size()) {
                            if ("box".equals(n.kind)) n.boxGrad = parseColorSafe(t.get(idx + 1).value(), 0);
                            else n.sliderMax = parseDoubleSafe(t.get(idx + 1).value(), 100);
                        }
                        idx += 2;
                    }
                    case "step" -> {
                        if (idx + 1 < t.size()) n.sliderStep = parseDoubleSafe(t.get(idx + 1).value(), 1);
                        idx += 2;
                    }
                    case "value", "max" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value();
                            if ("input".equals(n.kind)) {
                                if (opt.equals("value")) n.inputValue = v;
                                else n.maxLength = parseIntSafe(v, 64);
                            } else if ("slider".equals(n.kind)) {
                                if (opt.equals("value")) n.sliderVal = parseDoubleSafe(v, 50);
                                else n.sliderMax = parseDoubleSafe(v, 100);
                            } else if ("toggle".equals(n.kind)) {
                                n.toggleChecked = "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v) || "1".equals(v);
                            } else {
                                BarValue parsed = BarValue.read(t, idx + 1);
                                if (opt.equals("value")) n.barValue = parsed.value();
                                else n.barMax = parsed.value();
                                idx = parsed.end();
                                continue;
                            }
                        }
                        idx += 2;
                    }
                    case "checked" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.toggleChecked = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            n.toggleChecked = true;
                            idx++;
                        }
                    }
                    case "placeholder", "hint" -> {
                        if (idx + 1 < t.size()) {
                            if ("list".equals(n.kind)) n.listEmptyText = t.get(idx + 1).value();
                            else n.placeholder = t.get(idx + 1).value();
                        }
                        idx += 2;
                    }
                    case "empty_text", "empty-text", "empty" -> {
                        if (idx + 1 < t.size()) n.listEmptyText = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "columns", "widths" -> {
                        if (idx + 1 < t.size()) n.listColumns = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "row_height", "row-height", "item_height", "item-height", "row_size", "row-size" -> {
                        if (idx + 1 < t.size()) n.listRowHeight = Math.max(8, Math.min(120, parseIntSafe(t.get(idx + 1).value(), ListElement.ROW)));
                        idx += 2;
                    }
                    case "spacing", "gap" -> {
                        if (idx + 1 < t.size()) n.listSpacing = Math.max(0, Math.min(32, parseIntSafe(t.get(idx + 1).value(), 0)));
                        idx += 2;
                    }
                    case "align", "h_align", "h-align" -> {
                        if (idx + 1 < t.size()) {
                            if ("list".equals(n.kind)) {
                                n.listAlign = ListElement.parseAlign(t.get(idx + 1).value(), ListElement.ALIGN_LEFT);
                            } else {
                                n.hAlign = ScreenMeta.parseHAlign(t.get(idx + 1).value(), ScreenMeta.ALIGN_AUTO);
                            }
                        }
                        idx += 2;
                    }
                    case "valign", "v_align", "v-align" -> {
                        if (idx + 1 < t.size()) {
                            n.vAlign = ScreenMeta.parseVAlign(t.get(idx + 1).value(), ScreenMeta.VALIGN_AUTO);
                        }
                        idx += 2;
                    }
                    case "wrap", "wrap_width", "wrap-width" -> {
                        if (idx + 1 < t.size()) {
                            n.wrapWidth = Math.max(0, Math.min(2000, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "font_size", "font-size" -> {
                        if (idx + 1 < t.size()) {
                            n.fontSize = Math.max(0, Math.min(72, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "hover_anim", "hover-anim", "hanim" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            String asList = UiAnimEngine.normalizeList(v);
                            if ("list".equals(n.kind) && !asList.isEmpty()) n.listAnim = asList;
                            else n.hoverAnim = UiAnimEngine.normalizeHover(v);
                        }
                        idx += 2;
                    }
                    case "enter_anim", "enter-anim", "open_anim", "open-anim" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.enterAnim = UiAnimEngine.normalizeEnter(v);
                        }
                        idx += 2;
                    }
                    case "idle_anim", "idle-anim", "loop_anim", "loop-anim" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.idleAnim = UiAnimEngine.normalizeIdle(v);
                        }
                        idx += 2;
                    }
                    case "list_anim", "list-anim", "row_anim", "row-anim" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.listAnim = UiAnimEngine.normalizeList(v);
                        }
                        idx += 2;
                    }
                    case "exit_anim", "exit-anim", "close_anim", "close-anim", "out_anim", "out-anim" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.exitAnim = UiAnimEngine.normalizeExit(v);
                        }
                        idx += 2;
                    }
                    case "text_anim", "text-anim", "tanim" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.textAnim = UiAnimEngine.normalizeTextAnim(v);
                        }
                        idx += 2;
                    }
                    case "text_speed", "text-speed", "tspeed" -> {
                        if (idx + 1 < t.size()) {
                            n.textSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "text_loop", "text-loop", "tloop" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.textLoop = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            n.textLoop = true;
                            idx++;
                        }
                    }
                    case "in_ms", "enter_ms", "enter-ms", "anim_in", "anim-in" -> {
                        if (idx + 1 < t.size()) {
                            n.animInMs = Math.max(40, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), UiAnimEngine.DEFAULT_IN_MS)));
                        }
                        idx += 2;
                    }
                    case "out_ms", "exit_ms", "exit-ms", "anim_out", "anim-out" -> {
                        if (idx + 1 < t.size()) {
                            n.animOutMs = Math.max(40, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), UiAnimEngine.DEFAULT_OUT_MS)));
                        }
                        idx += 2;
                    }
                    case "hover_ms", "hover-ms", "anim_hover", "anim-hover" -> {
                        if (idx + 1 < t.size()) {
                            n.animHoverMs = Math.max(20, Math.min(3000, parseIntSafe(t.get(idx + 1).value(), UiAnimEngine.DEFAULT_HOVER_MS)));
                        }
                        idx += 2;
                    }
                    case "anim_delay", "anim-delay", "delay_ms", "delay-ms" -> {
                        if (idx + 1 < t.size()) {
                            n.animDelayMs = Math.max(-5000, Math.min(15000, parseDurationMsSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "anim_after", "anim-after", "after_anim", "after-anim", "after" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip();
                            n.animAfter = "none".equalsIgnoreCase(v) ? "" : v;
                        }
                        idx += 2;
                    }
                    case "stay", "anim_stay", "anim-stay", "stay_ms", "stay-ms", "auto_hide", "auto-hide" -> {
                        if (opt.equals("stay") && idx + 1 < t.size() && word(t, idx + 1).equals("open")) {
                            n.keepOpen = true;
                            idx += 2;
                        } else {
                            if (idx + 1 < t.size()) {
                                n.animStayMs = Math.max(0, Math.min(600000, parseDurationMsSafe(t.get(idx + 1).value(), 0)));
                            }
                            idx += 2;
                        }
                    }
                    case "stagger", "anim_stagger", "anim-stagger", "group_stagger", "group-stagger", "stagger_ms" -> {
                        if (idx + 1 < t.size()) {
                            n.animStaggerMs = Math.max(0, Math.min(5000, parseDurationMsSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "anim_amp", "anim-amp", "anim_power", "amp" -> {
                        if (idx + 1 < t.size()) {
                            n.animAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "hover_amp", "hover-amp", "hamp" -> {
                        if (idx + 1 < t.size()) {
                            n.hoverAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "enter_amp", "enter-amp", "enamp" -> {
                        if (idx + 1 < t.size()) {
                            n.enterAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "exit_amp", "exit-amp", "examp" -> {
                        if (idx + 1 < t.size()) {
                            n.exitAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "idle_amp", "idle-amp", "iamp" -> {
                        if (idx + 1 < t.size()) {
                            n.idleAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "text_amp", "text-amp", "tamp" -> {
                        if (idx + 1 < t.size()) {
                            n.textAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "list_amp", "list-amp", "lamp" -> {
                        if (idx + 1 < t.size()) {
                            n.listAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "anim_speed", "anim-speed", "aspeed" -> {
                        if (idx + 1 < t.size()) {
                            n.animSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "hover_speed", "hover-speed", "hspeed" -> {
                        if (idx + 1 < t.size()) {
                            n.hoverSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "idle_speed", "idle-speed", "ispeed" -> {
                        if (idx + 1 < t.size()) {
                            n.idleSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "list_speed", "list-speed", "lspeed" -> {
                        if (idx + 1 < t.size()) {
                            n.listSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "hover_delay", "hover-delay", "hdelay" -> {
                        if (idx + 1 < t.size()) {
                            n.hoverDelayMs = Math.max(0, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "exit_delay", "exit-delay", "xdelay" -> {
                        if (idx + 1 < t.size()) {
                            n.exitDelayMs = Math.max(0, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "idle_delay", "idle-delay", "idelay" -> {
                        if (idx + 1 < t.size()) {
                            n.idleDelayMs = Math.max(0, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "text_delay", "text-delay", "tdelay" -> {
                        if (idx + 1 < t.size()) {
                            n.textDelayMs = Math.max(0, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "list_delay", "list-delay", "ldelay" -> {
                        if (idx + 1 < t.size()) {
                            n.listDelayMs = Math.max(0, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), 0)));
                        }
                        idx += 2;
                    }
                    case "anim_color", "anim-color", "acolor" -> {
                        if (idx + 1 < t.size()) {
                            String rawC = t.get(idx + 1).value().strip();
                            n.animColor = "none".equalsIgnoreCase(rawC) ? 0 : parseColorSafe(rawC, 0);
                        }
                        idx += 2;
                    }
                    case "anim_ease", "anim-ease", "easing" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.animEase = UiAnimEngine.normalizeEase(v);
                        }
                        idx += 2;
                    }
                    case "design", "style" -> {
                        if (idx + 1 < t.size()) {
                            String rawVal = t.get(idx + 1).value();
                            String d = rawVal.replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            if ("nanovg".equals(d) || "vanilla".equals(d) || "design".equals(opt)) {
                                n.design = "nanovg".equals(d) ? "nanovg" : "vanilla";
                            } else if ("bar".equals(n.kind)) {
                                n.barStyle = ScreenMeta.normalizeBarStyle(rawVal);
                                if ("ring".equals(n.barStyle)) n.barDir = BarDirection.RING;
                                else if ("radial".equals(n.barStyle)) n.barDir = BarDirection.RADIAL;
                            } else if ("slider".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeSliderStyle(rawVal);
                            } else if ("toggle".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeToggleStyle(rawVal);
                            } else if ("input".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeInputStyle(rawVal);
                            } else if ("button".equals(n.kind)) {
                                n.widgetStyle = ScreenMeta.normalizeButtonStyle(rawVal);
                            }
                        }
                        idx += 2;
                    }
                    case "nanovg" -> {
                        n.design = "nanovg";
                        idx++;
                    }
                    case "vanilla" -> {
                        n.design = "vanilla";
                        idx++;
                    }
                    case "font" -> {
                        if (idx + 1 < t.size()) {
                            n.font = t.get(idx + 1).value();
                        }
                        idx += 2;
                    }
                    case "centered" -> {
                        n.listAlign = ListElement.ALIGN_CENTER;
                        idx++;
                    }
                    case "disabled", "inactive" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.scriptDisabled = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            n.scriptDisabled = true;
                            idx++;
                        }
                    }
                    case "active", "enabled" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.scriptDisabled = word(t, idx + 1).equals("false");
                            idx += 2;
                        } else {
                            n.scriptDisabled = false;
                            idx++;
                        }
                    }
                    case "length" -> {
                        if (idx + 1 < t.size()) n.maxLength = parseIntSafe(t.get(idx + 1).value(), 64);
                        idx += 2;
                    }
                    case "direction" -> {
                        if (idx + 1 < t.size()) {
                            BarDirection d = BarDirection.byName(t.get(idx + 1).value());
                            if (d != null) n.barDir = d;
                        }
                        idx += 2;
                    }
                    case "background", "bg" -> {
                        if (idx + 1 < t.size()) {
                            if ("list".equals(n.kind)) {
                                n.listBgColor = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), ListElement.DEFAULT_BG);
                            } else if ("bar".equals(n.kind)) {
                                if (t.get(idx + 1).quoted()) {
                                    n.barBgTex = t.get(idx + 1).value();
                                } else if (word(t, idx + 1).equals("none")) {
                                    n.barBgColor = 0;
                                    n.barBgTex = "";
                                } else {
                                    n.barBgColor = parseColorSafe(t.get(idx + 1).value(), 0x80000000);
                                }
                            } else {
                                if (word(t, idx + 1).equals("none")) {
                                    n.styleBg = 0x00000001;
                                } else {
                                    int parsed = parseColorSafe(t.get(idx + 1).value(), 0xCC111827);
                                    n.styleBg = (parsed >>> 24) == 0 ? 0x00000001 : parsed;
                                }
                                n.styleChanged = true;
                            }
                        }
                        idx += 2;
                    }
                    case "fill" -> {
                        if (idx + 1 < t.size()) {
                            if (t.get(idx + 1).quoted()) n.barFillTex = t.get(idx + 1).value();
                            else {
                                n.color = parseColorSafe(t.get(idx + 1).value(), n.color);
                                n.colorSet = true;
                            }
                        }
                        idx += 2;
                    }
                    case "text", "label" -> {
                        if (idx + 1 < t.size()) {
                            if ("camera".equals(n.kind) || "mirror".equals(n.kind)) n.camLabel = t.get(idx + 1).value();
                            else n.text = t.get(idx + 1).value();
                        }
                        idx += 2;
                    }
                    case "no", "without" -> {
                        String nw = word(t, idx + 1);
                        if (nw.equals("frame")) n.slotFrame = false;
                        else if (nw.equals("scrollbar") || nw.equals("slider")) n.listNoScrollbar = true;
                        else if (nw.equals("overlay")) n.entOverlay = false;
                        else if (nw.equals("translucent")) n.entTranslucent = false;
                        idx += 2;
                    }
                    case "scrollbar", "slider" -> {
                        n.listNoScrollbar = false;
                        idx++;
                    }
                    case "scale", "entity_size", "entity-size", "row_scale", "row-scale", "text_scale", "text-scale" -> {
                        if (idx + 1 < t.size()) {
                            double sv = parseDoubleSafe(t.get(idx + 1).value(), 1.0);
                            if ("entity".equals(n.kind) || "player".equals(n.kind)) n.entScale = sv;
                            else if ("list".equals(n.kind)) n.listScale = sv;
                            else n.scale = sv;
                        }
                        idx += 2;
                    }
                    case "hscale", "hover_scale", "hover-scale" -> {
                        if (idx + 1 < t.size()) n.hoverScale = parseDoubleSafe(t.get(idx + 1).value(), 1.0);
                        idx += 2;
                    }
                    case "yaw", "rotate", "rotation" -> {
                        if (idx + 1 < t.size()) {
                            double rv = parseDoubleSafe(t.get(idx + 1).value(), 0.0);
                            if ("camera".equals(n.kind) || "mirror".equals(n.kind)) { n.camYaw = rv; n.camHasAngles = true; }
                            else if ("entity".equals(n.kind) || "player".equals(n.kind)) n.entYaw = rv;
                            else n.rotation = rv;
                        }
                        idx += 2;
                    }
                    case "pitch" -> {
                        if (idx + 1 < t.size()) {
                            double pv = parseDoubleSafe(t.get(idx + 1).value(), 0.0);
                            if ("camera".equals(n.kind) || "mirror".equals(n.kind)) { n.camPitch = pv; n.camHasAngles = true; }
                            else n.entPitch = pv;
                        }
                        idx += 2;
                    }
                    case "fov" -> {
                        if (idx + 1 < t.size()) n.camFov = Math.max(25.0, Math.min(130.0, parseDoubleSafe(t.get(idx + 1).value(), 75.0)));
                        idx += 2;
                    }
                    case "res", "resolution", "cam_res", "cam-res" -> {
                        if (idx + 1 < t.size()) n.camRes = t.get(idx + 1).value().strip();
                        idx += 2;
                    }
                    case "distance", "range", "max_distance", "max-distance" -> {
                        if (idx + 1 < t.size()) n.camMaxDist = Math.max(4.0, Math.min(64.0, parseDoubleSafe(t.get(idx + 1).value(), 32.0)));
                        idx += 2;
                    }
                    case "offset", "cam_offset", "cam-offset", "mirror_offset", "mirror-offset" -> {
                        if (idx + 3 < t.size()) {
                            n.camOffset = t.get(idx + 1).value() + " " + t.get(idx + 2).value() + " " + t.get(idx + 3).value();
                            n.camMirrorMode = "offset";
                            idx += 4;
                        } else {
                            idx++;
                        }
                    }
                    case "cam", "cam_pos", "cam-pos", "camera" -> {
                        int pIdx = idx + 1;
                        if (pIdx < t.size() && (word(t, pIdx).equals("at") || word(t, pIdx).equals("from"))) pIdx++;
                        if ("mirror".equals(n.kind)) n.camMirrorMode = "pos";
                        if (pIdx + 2 < t.size() && isNumericCoordToken(t.get(pIdx).value()) && isNumericCoordToken(t.get(pIdx + 1).value()) && isNumericCoordToken(t.get(pIdx + 2).value())) {
                            n.camFrom = t.get(pIdx).value() + " " + t.get(pIdx + 1).value() + " " + t.get(pIdx + 2).value();
                            idx = pIdx + 3;
                        } else if (pIdx + 1 < t.size() && (word(t, pIdx).equals("npc") || word(t, pIdx).equals("player") || word(t, pIdx).equals("entity"))) {
                            n.camFrom = t.get(pIdx).value() + " \"" + escapeQuotes(t.get(pIdx + 1).value()) + "\"";
                            idx = pIdx + 2;
                        } else if (pIdx < t.size()) {
                            n.camFrom = t.get(pIdx).value();
                            idx = pIdx + 1;
                        } else {
                            idx++;
                        }
                    }
                    case "filter", "mode" -> {
                        if (idx + 1 < t.size()) {
                            String fv = t.get(idx + 1).value().strip().toLowerCase(Locale.ROOT);
                            if ("mirror".equals(fv)) n.kind = "mirror";
                            else if ("camera".equals(fv) || "cctv".equals(fv)) n.kind = "camera";
                            else n.camFilter = fv;
                        }
                        idx += 2;
                    }
                    case "looking" -> {
                        int sIdx = (idx + 1 < t.size() && word(t, idx + 1).equals("at")) ? idx + 2 : idx + 1;
                        if (sIdx + 1 < t.size() && (word(t, sIdx).equals("npc") || word(t, sIdx).equals("player"))) {
                            n.camLookAt = t.get(sIdx).value() + " \"" + escapeQuotes(t.get(sIdx + 1).value()) + "\"";
                            idx = sIdx + 2;
                        } else if (sIdx + 2 < t.size() && isNumericCoordToken(t.get(sIdx).value()) && isNumericCoordToken(t.get(sIdx + 1).value()) && isNumericCoordToken(t.get(sIdx + 2).value())) {
                            n.camLookAt = t.get(sIdx).value() + " " + t.get(sIdx + 1).value() + " " + t.get(sIdx + 2).value();
                            idx = sIdx + 3;
                        } else if (sIdx < t.size()) {
                            n.camLookAt = t.get(sIdx).value();
                            idx = sIdx + 1;
                        } else {
                            idx++;
                        }
                    }
                    case "roll" -> {
                        if (idx + 1 < t.size()) n.entRoll = parseDoubleSafe(t.get(idx + 1).value(), 0.0);
                        idx += 2;
                    }
                    case "skin" -> {
                        if (idx + 1 < t.size()) {
                            n.entSkin = t.get(idx + 1).value();
                            n.kind = "player";
                        }
                        idx += 2;
                    }
                    case "model" -> {
                        if (idx + 1 < t.size()) {
                            EntityElement.ModelStyle ms = EntityElement.ModelStyle.byName(t.get(idx + 1).value());
                            if (ms != null) n.entModelStyle = ms;
                        }
                        idx += 2;
                    }
                    case "auto" -> {
                        n.entModelStyle = EntityElement.ModelStyle.AUTO;
                        idx++;
                    }
                    case "slim", "alex" -> {
                        n.entModelStyle = EntityElement.ModelStyle.SLIM;
                        n.kind = "player";
                        idx++;
                    }
                    case "wide", "steve", "classic" -> {
                        n.entModelStyle = EntityElement.ModelStyle.WIDE;
                        n.kind = "player";
                        idx++;
                    }
                    case "overlay" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.entOverlay = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            n.entOverlay = true;
                            idx++;
                        }
                    }
                    case "translucent" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.entTranslucent = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            n.entTranslucent = true;
                            idx++;
                        }
                    }
                    case "glow" -> {
                        if ("bar".equals(n.kind)) {
                            if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                                n.barGlow = word(t, idx + 1).equals("true");
                                idx += 2;
                            } else {
                                n.barGlow = true;
                                idx++;
                            }
                        } else {
                            if (idx + 1 < t.size()) {
                                n.entGlow = t.get(idx + 1).value();
                                n.kind = "player";
                            }
                            idx += 2;
                        }
                    }
                    case "cape", "cloak" -> {
                        if (idx + 1 < t.size()) {
                            n.entCape = t.get(idx + 1).value();
                            n.kind = "player";
                        }
                        idx += 2;
                    }
                    case "layers", "skin_layer", "skin-layer" -> {
                        if (idx + 1 < t.size()) {
                            String lv = t.get(idx + 1).value();
                            n.entLayers = n.entLayers.isEmpty() ? lv : (n.entLayers + "," + lv);
                            n.kind = "player";
                        }
                        idx += 2;
                    }
                    case "skin_fps", "skin-fps" -> {
                        if (idx + 1 < t.size()) {
                            n.entSkinFps = Math.max(0, Math.min(60, parseIntSafe(t.get(idx + 1).value(), 0)));
                            n.kind = "player";
                        }
                        idx += 2;
                    }
                    case "spin" -> {
                        int cur = idx + 1;
                        double sign = 1.0;
                        if (cur < t.size()) {
                            String dir = word(t, cur);
                            if (dir.equals("left") || dir.equals("ccw")) {
                                sign = -1.0;
                                cur++;
                            } else if (dir.equals("right") || dir.equals("cw")) {
                                sign = 1.0;
                                cur++;
                            } else if (dir.equals("off") || dir.equals("none")) {
                                n.entSpinSpeed = 0.0;
                                idx = cur + 1;
                                break;
                            }
                        }
                        if (cur < t.size() && word(t, cur).equals("speed")) cur++;
                        if (cur < t.size() && !t.get(cur).quoted() && t.get(cur).value().matches("-?\\d+(\\.\\d+)?")) {
                            n.entSpinSpeed = parseDoubleSafe(t.get(cur).value(), 35.0) * sign;
                            idx = cur + 1;
                        } else {
                            n.entSpinSpeed = 35.0 * sign;
                            idx = cur;
                        }
                    }
                    case "look" -> {
                        int cur = idx + 1;
                        if (cur < t.size() && word(t, cur).equals("at")) cur++;
                        String lw = word(t, cur);
                        if (lw.equals("cursor") || lw.equals("mouse")) {
                            n.entLookMode = EntityElement.LookMode.CURSOR;
                            idx = cur + 1;
                        } else if (lw.equals("none") || lw.equals("fixed") || lw.equals("off")) {
                            n.entLookMode = EntityElement.LookMode.NONE;
                            idx = cur + 1;
                        } else {
                            if (lw.equals("point") || lw.equals("target")) cur++;
                            if (cur + 1 < t.size()) {
                                n.entLookMode = EntityElement.LookMode.POINT;
                                n.entLookX = parseIntSafe(t.get(cur).value(), 0);
                                n.entLookY = parseIntSafe(t.get(cur + 1).value(), 0);
                                idx = cur + 2;
                            } else {
                                idx = cur;
                            }
                        }
                    }
                    case "clip" -> {
                        n.entClip = true;
                        idx++;
                    }
                    case "baby", "child" -> {
                        n.entBaby = true;
                        idx++;
                    }
                    case "sneak", "sneaking", "crouch", "crouching" -> {
                        n.entSneaking = true;
                        idx++;
                    }
                    case "walk", "walking" -> {
                        n.entWalk = true;
                        idx++;
                    }
                    case "nametag" -> {
                        n.entNametag = true;
                        idx++;
                    }
                    case "nbt" -> {
                        if (idx + 1 < t.size()) n.entNbt = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "anim", "animation", "player_anim", "player-anim" -> {
                        if (idx + 1 < t.size()) n.entAnim = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "with" -> idx++;
                    case "weapon", "hand", "mainhand" -> {
                        if (idx + 1 < t.size()) n.entWeapon = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "offhand", "shield" -> {
                        if (idx + 1 < t.size()) n.entOffhand = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "helmet", "head" -> {
                        if (idx + 1 < t.size()) n.entHelmet = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "chestplate", "chest" -> {
                        if (idx + 1 < t.size()) n.entChestplate = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "leggings", "legs" -> {
                        if (idx + 1 < t.size()) n.entLeggings = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "boots", "feet" -> {
                        if (idx + 1 < t.size()) n.entBoots = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "frames" -> {
                        if (idx + 1 < t.size()) n.frames = Math.max(1, parseIntSafe(t.get(idx + 1).value(), 1));
                        idx += 2;
                    }
                    case "fps" -> {
                        if (idx + 1 < t.size()) {
                            int fv = Math.max(1, parseIntSafe(t.get(idx + 1).value(), 15));
                            if ("camera".equals(n.kind) || "mirror".equals(n.kind)) n.camFps = Math.min(60, fv);
                            else n.fps = fv;
                        }
                        idx += 2;
                    }
                    case "follow" -> {
                        n.followCursor = true;
                        idx += 2;
                    }
                    case "hover_circle", "hover-circle" -> {
                        if (idx + 1 < t.size()) n.hoverCircle = Math.max(0, parseIntSafe(t.get(idx + 1).value(), 0));
                        idx += 2;
                    }
                    case "hover_color", "hover-color" -> {
                        if (idx + 1 < t.size()) n.hoverCircleColor = parseColorSafe(t.get(idx + 1).value(), 0x38BDF8) & 0x00FFFFFF;
                        idx += 2;
                    }
                    case "tooltip", "hover" -> {
                        if (idx + 1 < t.size()) n.tooltip = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "clickable", "interactive" -> {
                        if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                                && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false")
                                || word(t, idx + 1).equals("yes") || word(t, idx + 1).equals("no"))) {
                            String v = word(t, idx + 1);
                            n.clickableOverride = (v.equals("true") || v.equals("yes")) ? "true" : "false";
                            idx += 2;
                        } else {
                            n.clickableOverride = "true";
                            idx++;
                        }
                    }
                    case "no_click", "no-click", "non_clickable", "non-clickable", "unclickable" -> {
                        n.clickableOverride = "false";
                        idx++;
                    }
                    case "click_sound", "click-sound", "csound" -> {
                        if (idx + 1 < t.size()) n.clickSound = t.get(idx + 1).value().strip();
                        idx += 2;
                    }
                    case "group", "grp" -> {
                        if (idx + 1 < t.size()) n.group = t.get(idx + 1).value().strip();
                        idx += 2;
                    }
                    case "draggable", "drag" -> {
                        if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                                && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false")
                                || word(t, idx + 1).equals("yes") || word(t, idx + 1).equals("no"))) {
                            String v = word(t, idx + 1);
                            n.draggable = v.equals("true") || v.equals("yes");
                            idx += 2;
                        } else {
                            n.draggable = true;
                            idx++;
                        }
                    }
                    case "drag_handle", "drag-handle", "handle" -> {
                        if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                                && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            n.dragHandle = word(t, idx + 1).equals("true");
                            if (n.dragHandle) n.draggable = true;
                            idx += 2;
                        } else {
                            n.dragHandle = true;
                            n.draggable = true;
                            idx++;
                        }
                    }
                    case "hover_sound", "hover-sound", "hsound" -> {
                        if (idx + 1 < t.size()) n.hoverSound = t.get(idx + 1).value().strip();
                        int cur = idx + 2;
                        if (cur < t.size() && word(t, cur).equals("with")) cur++;
                        if (cur + 1 < t.size() && (word(t, cur).equals("volume") || word(t, cur).equals("vol"))) {
                            n.hoverVolume = parseDoubleSafe(t.get(cur + 1).value(), 0.45);
                            cur += 2;
                            if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                                n.hoverPitch = parseDoubleSafe(t.get(cur + 1).value(), 1.0);
                                cur += 2;
                            }
                        } else if (!"entity".equals(n.kind) && !"player".equals(n.kind) && cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                            n.hoverPitch = parseDoubleSafe(t.get(cur + 1).value(), 1.0);
                            cur += 2;
                        }
                        idx = cur;
                    }
                    case "hover_volume", "hover-volume", "hvol" -> {
                        if (idx + 1 < t.size()) n.hoverVolume = parseDoubleSafe(t.get(idx + 1).value(), 0.45);
                        idx += 2;
                    }
                    case "hover_pitch", "hover-pitch", "hpitch" -> {
                        if (idx + 1 < t.size()) n.hoverPitch = parseDoubleSafe(t.get(idx + 1).value(), 1.0);
                        idx += 2;
                    }
                    case "on_hover", "on-hover", "hover_run", "hover-run" -> {
                        boolean forceFn = false;
                        int cur = idx + 1;
                        if (cur < t.size() && word(t, cur).equals("function")) {
                            forceFn = true;
                            cur++;
                        }
                        if (cur < t.size()) {
                            if (t.get(cur).quoted()) {
                                n.hoverRun = t.get(cur).value();
                                n.hoverIsFn = forceFn;
                                idx = cur + 1;
                            } else {
                                String fnName = t.get(cur).value();
                                int p = cur + 1;
                                if (p < t.size() && word(t, p).equals("(")) {
                                    int depth = 0;
                                    int closeIdx = p;
                                    StringBuilder args = new StringBuilder();
                                    for (int k = p; k < t.size(); k++) {
                                        String v = t.get(k).value();
                                        if (!t.get(k).quoted() && v.equals("(")) {
                                            depth++;
                                            if (depth == 1) continue;
                                        } else if (!t.get(k).quoted() && v.equals(")")) {
                                            depth--;
                                            if (depth == 0) {
                                                closeIdx = k;
                                                break;
                                            }
                                        }
                                        if (!args.isEmpty()) args.append(", ");
                                        args.append(t.get(k).quoted() ? "\"" + v + "\"" : v);
                                    }
                                    n.hoverRun = fnName + "(" + args + ")";
                                    n.hoverIsFn = true;
                                    idx = closeIdx + 1;
                                } else {
                                    n.hoverRun = fnName + "()";
                                    n.hoverIsFn = true;
                                    idx = p;
                                }
                            }
                        } else {
                            idx++;
                        }
                    }
                    case "key", "hotkey" -> {
                        if (idx + 1 < t.size()) n.hotkey = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "keep" -> {
                        n.keepOpen = true;
                        idx += 2;
                    }
                    case "close" -> {
                        n.runAction = "close";
                        n.isFunctionCall = false;
                        idx++;
                    }
                    case "hidden" -> {
                        n.scriptHidden = true;
                        idx++;
                    }
                    case "run", "function" -> {
                        boolean forceFn = opt.equals("function");
                        int cur = idx + 1;
                        if (!forceFn && cur < t.size() && word(t, cur).equals("function")) {
                            forceFn = true;
                            cur++;
                        }
                        if (cur < t.size()) {
                            if (t.get(cur).quoted()) {
                                n.runAction = t.get(cur).value();
                                n.isFunctionCall = forceFn;
                                idx = cur + 1;
                            } else {
                                String fnName = t.get(cur).value();
                                int p = cur + 1;
                                if (p < t.size() && word(t, p).equals("(")) {
                                    int depth = 0;
                                    int closeIdx = p;
                                    StringBuilder args = new StringBuilder();
                                    for (int k = p; k < t.size(); k++) {
                                        String v = t.get(k).value();
                                        if (!t.get(k).quoted() && v.equals("(")) {
                                            depth++;
                                            if (depth == 1) continue;
                                        } else if (!t.get(k).quoted() && v.equals(")")) {
                                            depth--;
                                            if (depth == 0) {
                                                closeIdx = k;
                                                break;
                                            }
                                        }
                                        if (!args.isEmpty()) args.append(", ");
                                        args.append(t.get(k).quoted() ? "\"" + v + "\"" : v);
                                    }
                                    n.runAction = fnName + "(" + args + ")";
                                    n.isFunctionCall = true;
                                    idx = closeIdx + 1;
                                } else {
                                    n.runAction = fnName + "()";
                                    n.isFunctionCall = true;
                                    idx = p;
                                }
                            }
                        } else {
                            idx++;
                        }
                    }
                    default -> idx++;
                }
            }
        } catch (Exception e) {
            n.kind = "raw";
            n.rawUnparsedLine = lineText;
        }
        return n;
    }

    private static boolean isEntityOptWord(String w) {
        return switch (w) {
            case "at", "size", "anchor", "color", "layer", "id", "run", "function", "close", "keep", "stay", "key", "hotkey",
                    "hidden", "disabled", "inactive", "tooltip", "hover", "scale", "entity_size", "entity-size",
                    "hscale", "hover_scale", "hover-scale", "follow", "hover_circle", "hover-circle", "hover_color", "hover-color",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch",
                    "on_hover", "on-hover", "hover_run", "hover-run",
                    "skin", "model", "auto", "slim", "alex", "wide", "steve", "classic", "overlay", "no", "without",
                    "yaw", "rotate", "rotation", "pitch", "roll", "spin", "look", "clip",
                    "baby", "child", "sneak", "sneaking", "crouch", "crouching", "walk", "walking", "nametag", "nbt",
                    "with", "weapon", "hand", "mainhand", "offhand", "shield", "helmet", "head", "chestplate", "chest",
                    "leggings", "legs", "boots", "feet" -> true;
            default -> false;
        };
    }

    private static ListRowNode parseListRowLine(String lineText) {
        return parseListRowLine(lineText, List.of());
    }

    private static ListRowNode parseListRowLine(String lineText, List<String> childLines) {
        String cleanRow = stripTrailingComment(lineText);
        if (cleanRow.endsWith(":")) {
            cleanRow = cleanRow.substring(0, cleanRow.length() - 1).strip();
        }
        try {
            List<Token> t = Tokenizer.tokenize(cleanRow);
            if (t.isEmpty()) return null;
            String head = word(t, 0);
            ListRowNode r = new ListRowNode();
            if (head.equals("separator") || head.equals("divider")) {
                r.kind = ListElement.RowKind.SEPARATOR;
                int idx = 1;
                if (idx < t.size() && t.get(idx).quoted()) {
                    r.text = t.get(idx).value();
                    idx++;
                }
                while (idx < t.size()) {
                    String opt = word(t, idx);
                    switch (opt) {
                        case "color" -> {
                            if (idx + 1 < t.size()) r.rowColor = parseColorSafe(t.get(idx + 1).value(), 0);
                            idx += 2;
                        }
                        case "height", "h" -> {
                            if (idx + 1 < t.size()) r.customHeight = Math.max(0, parseIntSafe(t.get(idx + 1).value(), 0));
                            idx += 2;
                        }
                        case "width", "w" -> {
                            if (idx + 1 < t.size()) r.customWidth = Math.max(0, parseIntSafe(t.get(idx + 1).value(), 0));
                            idx += 2;
                        }
                        case "align" -> {
                            if (idx + 1 < t.size()) r.align = ListElement.parseAlign(t.get(idx + 1).value(), ListElement.ALIGN_CENTER);
                            idx += 2;
                        }
                        case "left", "center", "centered", "right" -> {
                            r.align = ListElement.parseAlign(opt.equals("centered") ? "center" : opt, ListElement.ALIGN_CENTER);
                            idx++;
                        }
                        case "font" -> {
                            if (idx + 1 < t.size()) r.font = t.get(idx + 1).value().strip();
                            idx += 2;
                        }
                        case "font_size", "fontsize" -> {
                            if (idx + 1 < t.size()) r.fontSize = Math.max(0, Math.min(72, parseIntSafe(t.get(idx + 1).value(), 0)));
                            idx += 2;
                        }
                        default -> idx++;
                    }
                }
                return r;
            }
            if (head.equals("empty") || head.equals("spacer") || head.equals("blank")) {
                r.kind = ListElement.RowKind.EMPTY;
                int idx = 1;
                if (idx < t.size() && !t.get(idx).quoted() && t.get(idx).value().matches("\\d+")) {
                    r.customHeight = Math.max(0, parseIntSafe(t.get(idx).value(), 0));
                    idx++;
                }
                while (idx < t.size()) {
                    String opt = word(t, idx);
                    switch (opt) {
                        case "height", "h" -> {
                            if (idx + 1 < t.size()) r.customHeight = Math.max(0, parseIntSafe(t.get(idx + 1).value(), 0));
                            idx += 2;
                        }
                        case "width", "w" -> {
                            if (idx + 1 < t.size()) r.customWidth = Math.max(0, parseIntSafe(t.get(idx + 1).value(), 0));
                            idx += 2;
                        }
                        default -> idx++;
                    }
                }
                return r;
            }
            if (!head.equals("row")) return null;
            r.kind = ListElement.RowKind.NORMAL;
            int idx = 1;
            if (idx < t.size() && t.get(idx).quoted()) {
                r.text = t.get(idx).value();
                idx++;
            }
            while (idx < t.size()) {
                String opt = word(t, idx);
                switch (opt) {
                    case "width", "w" -> {
                        if (idx + 1 < t.size()) r.customWidth = Math.max(0, parseIntSafe(t.get(idx + 1).value(), 0));
                        idx += 2;
                    }
                    case "height", "h" -> {
                        if (idx + 1 < t.size()) r.customHeight = Math.max(0, parseIntSafe(t.get(idx + 1).value(), 0));
                        idx += 2;
                    }
                    case "align" -> {
                        if (idx + 1 < t.size()) r.align = ListElement.parseAlign(t.get(idx + 1).value(), ListElement.ALIGN_LEFT);
                        idx += 2;
                    }
                    case "left", "center", "centered" -> {
                        r.align = ListElement.parseAlign(opt.equals("centered") ? "center" : opt, ListElement.ALIGN_LEFT);
                        idx++;
                    }
                    case "right" -> {
                        if (idx + 1 < t.size() && t.get(idx + 1).quoted()) {
                            r.rightText = t.get(idx + 1).value();
                            idx += 2;
                        } else {
                            r.align = ListElement.ALIGN_RIGHT;
                            idx++;
                        }
                    }
                    case "active", "selected", "current" -> {
                        r.state = ListElement.STATE_ACTIVE;
                        idx++;
                    }
                    case "disabled", "inactive" -> {
                        r.state = ListElement.STATE_DISABLED;
                        idx++;
                    }
                    case "color", "background", "bg", "row_bg", "row-bg" -> {
                        if (idx + 1 < t.size()) r.rowColor = parseColorSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "mid", "middle", "center_text", "center-text", "mid_text", "mid-text" -> {
                        if (idx + 1 < t.size()) r.midText = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "row_grad", "row-grad", "row_gradient", "row-gradient", "gradient", "grad" -> {
                        if (idx + 1 < t.size()) r.rowGrad = parseColorSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "row_border", "row-border", "border" -> {
                        if (idx + 1 < t.size()) r.rowBorder = parseColorSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "row_radius", "row-radius", "radius" -> {
                        if (idx + 1 < t.size()) r.rowRadius = Math.max(0, Math.min(24, parseIntSafe(t.get(idx + 1).value(), 0)));
                        idx += 2;
                    }
                    case "row_accent", "row-accent", "accent" -> {
                        if (idx + 1 < t.size()) r.rowAccent = parseColorSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "row_hover", "row-hover", "hover_bg", "hover-bg" -> {
                        if (idx + 1 < t.size()) r.rowHoverColor = parseColorSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "text_anim", "text-anim", "tanim" -> {
                        if (idx + 1 < t.size()) {
                            r.textAnim = UiAnimEngine.normalizeTextAnim(t.get(idx + 1).value().replace("\"", "").strip());
                        }
                        idx += 2;
                    }
                    case "text_speed", "text-speed", "tspeed" -> {
                        if (idx + 1 < t.size()) {
                            r.textSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        }
                        idx += 2;
                    }
                    case "text_loop", "text-loop", "tloop" -> {
                        if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                            r.textLoop = word(t, idx + 1).equals("true");
                            idx += 2;
                        } else {
                            r.textLoop = true;
                            idx++;
                        }
                    }
                    case "left_box", "left-box", "left_bg", "left-bg", "left_border", "left-border",
                            "left_radius", "left-radius", "left_pad", "left-pad", "left_color", "left-color",
                            "left_anim", "left-anim" -> idx = parseCellBoxOpt(t, idx, opt.substring(5), r.leftBox);
                    case "mid_box", "mid-box", "mid_bg", "mid-bg", "mid_border", "mid-border",
                            "mid_radius", "mid-radius", "mid_pad", "mid-pad", "mid_color", "mid-color",
                            "mid_anim", "mid-anim" -> idx = parseCellBoxOpt(t, idx, opt.substring(4), r.midBox);
                    case "center_box", "center-box", "center_bg", "center-bg", "center_border", "center-border",
                            "center_radius", "center-radius", "center_pad", "center-pad", "center_color", "center-color",
                            "center_anim", "center-anim" -> idx = parseCellBoxOpt(t, idx, opt.substring(7), r.midBox);
                    case "right_box", "right-box", "right_bg", "right-bg", "right_border", "right-border",
                            "right_radius", "right-radius", "right_pad", "right-pad", "right_color", "right-color",
                            "right_anim", "right-anim" -> idx = parseCellBoxOpt(t, idx, opt.substring(6), r.rightBox);
                    case "tooltip", "hover" -> {
                        if (idx + 1 < t.size()) r.tooltip = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "subtext", "right_text", "right-text" -> {
                        if (idx + 1 < t.size()) r.rightText = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "icon", "image" -> {
                        if (idx + 1 < t.size()) r.icon = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "item" -> {
                        if (idx + 1 < t.size()) r.icon = t.get(idx + 1).value();
                        idx += 2;
                        if (idx < t.size() && !t.get(idx).quoted() && t.get(idx).value().matches("\\d+")) {
                            r.iconCount = Math.max(1, parseIntSafe(t.get(idx).value(), 1));
                            idx++;
                        }
                    }
                    case "head", "skin" -> {
                        if (idx + 1 < t.size()) r.head = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "badge" -> {
                        if (idx + 1 < t.size()) r.badge = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "badge_color", "badge-color" -> {
                        if (idx + 1 < t.size()) r.badgeColor = parseColorSafe(t.get(idx + 1).value(), 0xFFF59E0B);
                        idx += 2;
                    }
                    case "bar", "progress" -> {
                        if (idx + 1 < t.size()) r.barSpec = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "bar_color", "bar-color" -> {
                        if (idx + 1 < t.size()) r.barColor = parseColorSafe(t.get(idx + 1).value(), 0xFF3B82F6);
                        idx += 2;
                    }
                    case "button", "btn" -> {
                        if (idx + 1 < t.size()) r.buttonLabel = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "button_run", "button-run" -> {
                        if (idx + 1 < t.size()) r.buttonRun = t.get(idx + 1).value();
                        idx += 2;
                    }
                    case "font" -> {
                        if (idx + 1 < t.size()) r.font = t.get(idx + 1).value().strip();
                        idx += 2;
                    }
                    case "font_size", "fontsize" -> {
                        if (idx + 1 < t.size()) r.fontSize = Math.max(0, Math.min(72, parseIntSafe(t.get(idx + 1).value(), 0)));
                        idx += 2;
                    }
                    case "clickable", "interactive" -> {
                        if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                                && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false")
                                || word(t, idx + 1).equals("yes") || word(t, idx + 1).equals("no"))) {
                            String v = word(t, idx + 1);
                            r.clickableOverride = (v.equals("true") || v.equals("yes")) ? "true" : "false";
                            idx += 2;
                        } else {
                            r.clickableOverride = "true";
                            idx++;
                        }
                    }
                    case "no_click", "no-click", "non_clickable", "non-clickable", "unclickable" -> {
                        r.clickableOverride = "false";
                        idx++;
                    }
                    case "click_sound", "click-sound", "csound" -> {
                        if (idx + 1 < t.size()) r.clickSound = t.get(idx + 1).value().strip();
                        idx += 2;
                    }
                    case "hover_sound", "hover-sound", "hsound" -> {
                        if (idx + 1 < t.size()) r.hoverSound = t.get(idx + 1).value().strip();
                        int cur = idx + 2;
                        if (cur < t.size() && word(t, cur).equals("with")) cur++;
                        if (cur + 1 < t.size() && (word(t, cur).equals("volume") || word(t, cur).equals("vol"))) {
                            r.hoverVolume = parseDoubleSafe(t.get(cur + 1).value(), 0.45);
                            cur += 2;
                            if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                                r.hoverPitch = parseDoubleSafe(t.get(cur + 1).value(), 1.0);
                                cur += 2;
                            }
                        } else if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                            r.hoverPitch = parseDoubleSafe(t.get(cur + 1).value(), 1.0);
                            cur += 2;
                        }
                        idx = cur;
                    }
                    case "hover_volume", "hover-volume", "hvol" -> {
                        if (idx + 1 < t.size()) r.hoverVolume = parseDoubleSafe(t.get(idx + 1).value(), 0.45);
                        idx += 2;
                    }
                    case "hover_pitch", "hover-pitch", "hpitch" -> {
                        if (idx + 1 < t.size()) r.hoverPitch = parseDoubleSafe(t.get(idx + 1).value(), 1.0);
                        idx += 2;
                    }
                    case "on_hover", "on-hover", "hover_run", "hover-run" -> {
                        boolean forceFn = false;
                        int cur = idx + 1;
                        if (cur < t.size() && word(t, cur).equals("function")) {
                            forceFn = true;
                            cur++;
                        }
                        if (cur < t.size()) {
                            if (t.get(cur).quoted()) {
                                r.hoverRun = t.get(cur).value();
                                r.hoverIsFn = forceFn;
                                idx = cur + 1;
                            } else {
                                String fnName = t.get(cur).value();
                                int p = cur + 1;
                                if (p < t.size() && word(t, p).equals("(")) {
                                    int depth = 0;
                                    int closeIdx = p;
                                    StringBuilder args = new StringBuilder();
                                    for (int k = p; k < t.size(); k++) {
                                        String v = t.get(k).value();
                                        if (!t.get(k).quoted() && v.equals("(")) {
                                            depth++;
                                            if (depth == 1) continue;
                                        } else if (!t.get(k).quoted() && v.equals(")")) {
                                            depth--;
                                            if (depth == 0) {
                                                closeIdx = k;
                                                break;
                                            }
                                        }
                                        if (!args.isEmpty()) args.append(", ");
                                        args.append(t.get(k).quoted() ? "\"" + v + "\"" : v);
                                    }
                                    r.hoverRun = fnName + "(" + args + ")";
                                    r.hoverIsFn = true;
                                    idx = closeIdx + 1;
                                } else {
                                    r.hoverRun = fnName + "()";
                                    r.hoverIsFn = true;
                                    idx = p;
                                }
                            }
                        } else {
                            idx++;
                        }
                    }
                    case "keep", "stay" -> {
                        r.keepOpen = true;
                        idx += 2;
                    }
                    case "close" -> {
                        r.runAction = "close";
                        r.isFunctionCall = false;
                        idx++;
                    }
                    case "run", "function" -> {
                        boolean forceFn = opt.equals("function");
                        int cur = idx + 1;
                        if (!forceFn && cur < t.size() && word(t, cur).equals("function")) {
                            forceFn = true;
                            cur++;
                        }
                        if (cur < t.size()) {
                            if (t.get(cur).quoted()) {
                                r.runAction = t.get(cur).value();
                                r.isFunctionCall = forceFn;
                                idx = cur + 1;
                            } else {
                                String fnName = t.get(cur).value();
                                int p = cur + 1;
                                if (p < t.size() && word(t, p).equals("(")) {
                                    int depth = 0;
                                    int closeIdx = p;
                                    StringBuilder args = new StringBuilder();
                                    for (int k = p; k < t.size(); k++) {
                                        String v = t.get(k).value();
                                        if (!t.get(k).quoted() && v.equals("(")) {
                                            depth++;
                                            if (depth == 1) continue;
                                        } else if (!t.get(k).quoted() && v.equals(")")) {
                                            depth--;
                                            if (depth == 0) {
                                                closeIdx = k;
                                                break;
                                            }
                                        }
                                        if (!args.isEmpty()) args.append(", ");
                                        args.append(t.get(k).quoted() ? "\"" + v + "\"" : v);
                                    }
                                    r.runAction = fnName + "(" + args + ")";
                                    r.isFunctionCall = true;
                                    idx = closeIdx + 1;
                                } else {
                                    r.runAction = fnName + "()";
                                    r.isFunctionCall = true;
                                    idx = p;
                                }
                            }
                        } else {
                            idx++;
                        }
                    }
                    default -> idx++;
                }
            }
            if (childLines != null) {
                for (String child : childLines) {
                    RowWidgetNode w = parseRowWidgetLine(child);
                    if (w != null) r.widgets.add(w);
                }
            }
            return r;
        } catch (Exception e) {
            // Никогда не удаляем строку списка молча при ошибке токенизации (например, незакрытая кавычка)
            ListRowNode fallback = new ListRowNode();
            fallback.text = cleanRow;
            return fallback;
        }
    }

    private static RowWidgetNode parseRowWidgetLine(String lineText) {
        try {
            List<Token> t = Tokenizer.tokenize(stripTrailingComment(lineText));
            if (t.isEmpty()) return null;
            String rawKind = word(t, 0);
            String kind = ListRowStyle.RowWidget.normalizeKind(rawKind);
            RowWidgetNode w = RowWidgetNode.createDefault(kind);
            w.value = "";
            int idx = 1;
            if (!"box".equals(kind) && idx < t.size()) {
                String nw = word(t, idx);
                if (t.get(idx).quoted() || (!nw.equals("at") && !nw.equals("size") && !nw.equals("color")
                        && !nw.equals("bg") && !nw.equals("background") && !nw.equals("border")
                        && !nw.equals("radius") && !nw.equals("scale") && !nw.equals("spin")
                        && !nw.equals("look") && !nw.equals("text_anim") && !nw.equals("text-anim"))) {
                    w.value = t.get(idx).value();
                    idx++;
                }
            }
            while (idx < t.size()) {
                String opt = word(t, idx);
                switch (opt) {
                    case "at" -> {
                        if (idx + 2 < t.size()) {
                            w.x = parseIntSafe(t.get(idx + 1).value(), w.x);
                            w.y = parseIntSafe(t.get(idx + 2).value(), w.y);
                        }
                        idx += 3;
                    }
                    case "size" -> {
                        if (idx + 1 < t.size()) {
                            Matcher m = SIZE_PAT.matcher(t.get(idx + 1).value());
                            if (m.matches()) {
                                w.w = Math.max(2, Math.min(1000, Integer.parseInt(m.group(1))));
                                w.h = Math.max(2, Math.min(400, Integer.parseInt(m.group(2))));
                            }
                        }
                        idx += 2;
                    }
                    case "color", "fill" -> {
                        if (idx + 1 < t.size()) w.color = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), w.color);
                        idx += 2;
                    }
                    case "bg", "background" -> {
                        if (idx + 1 < t.size()) {
                            int parsed = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                            if ("bar".equals(kind)) w.border = parsed;
                            else w.color = parsed;
                        }
                        idx += 2;
                    }
                    case "border", "outline" -> {
                        if (idx + 1 < t.size()) w.border = word(t, idx + 1).equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), 0);
                        idx += 2;
                    }
                    case "radius", "round" -> {
                        if (idx + 1 < t.size()) w.radius = Math.max(0, Math.min(24, parseIntSafe(t.get(idx + 1).value(), w.radius)));
                        idx += 2;
                    }
                    case "scale" -> {
                        if (idx + 1 < t.size()) w.scale = (float) Math.max(0.2, Math.min(5.0, parseDoubleSafe(t.get(idx + 1).value(), 1.0)));
                        idx += 2;
                    }
                    case "spin", "rotate_speed" -> {
                        if (idx + 1 < t.size()) w.spinSpeed = (float) Math.max(-720.0, Math.min(720.0, parseDoubleSafe(t.get(idx + 1).value(), 0.0)));
                        idx += 2;
                    }
                    case "look" -> {
                        if (idx + 1 < t.size()) {
                            String lm = word(t, idx + 1);
                            w.lookCursor = lm.equals("cursor") || lm.equals("mouse") || lm.equals("true");
                        }
                        idx += 2;
                    }
                    case "text_anim", "text-anim", "tanim" -> {
                        if (idx + 1 < t.size()) w.textAnim = UiAnimEngine.normalizeTextAnim(t.get(idx + 1).value().replace("\"", "").strip());
                        idx += 2;
                    }
                    case "value", "text", "skin" -> {
                        if (idx + 1 < t.size()) w.value = t.get(idx + 1).value();
                        idx += 2;
                    }
                    default -> idx++;
                }
            }
            return w;
        } catch (Exception e) {
            return null;
        }
    }

    private static String formatRowWidgetLine(RowWidgetNode w) {
        StringBuilder sb = new StringBuilder();
        sb.append(w.kind);
        if (!"box".equals(w.kind) && w.value != null && !w.value.isEmpty()) {
            sb.append(" \"").append(escapeQuotes(w.value)).append("\"");
        }
        sb.append(" at ").append(w.x).append(' ').append(w.y);
        sb.append(" size ").append(Math.max(2, w.w)).append('x').append(Math.max(2, w.h));
        if ("box".equals(w.kind)) {
            if (w.color == 0) sb.append(" color none");
            else sb.append(" color ").append(formatHexColor(w.color, true));
            if (w.border == 0) sb.append(" border none");
            else sb.append(" border ").append(formatHexColor(w.border, true));
            if (w.radius > 0) sb.append(" radius ").append(w.radius);
        } else if ("bar".equals(w.kind)) {
            if (w.color != 0) sb.append(" color ").append(formatHexColor(w.color, true));
            if (w.border != 0) sb.append(" bg ").append(formatHexColor(w.border, true));
            if (w.radius > 0) sb.append(" radius ").append(w.radius);
        } else if ("text".equals(w.kind)) {
            if (w.color != 0 && w.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(w.color, false));
            if (Math.abs(w.scale - 1.0f) >= 0.01f) sb.append(" scale ").append(fmtNum(w.scale));
            if (w.textAnim != null && !w.textAnim.isEmpty()) sb.append(" text_anim ").append(w.textAnim);
        } else if ("image".equals(w.kind)) {
            if (w.color != 0 && w.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(w.color, true));
        } else if ("item".equals(w.kind)) {
            if (Math.abs(w.scale - 1.0f) >= 0.01f) sb.append(" scale ").append(fmtNum(w.scale));
        } else if ("player".equals(w.kind) || "entity".equals(w.kind)) {
            if (Math.abs(w.scale - 1.0f) >= 0.01f) sb.append(" scale ").append(fmtNum(w.scale));
            if (Math.abs(w.spinSpeed) >= 0.1f) sb.append(" spin ").append(fmtNum(w.spinSpeed));
            if (w.lookCursor) sb.append(" look cursor");
        }
        return sb.toString();
    }

    private static int parseCellBoxOpt(List<Token> t, int idx, String sub, CellBoxNode box) {
        return switch (sub) {
            case "box" -> {
                if (idx + 1 < t.size()) {
                    String nxt = word(t, idx + 1);
                    if (nxt.equals("false") || nxt.equals("none") || nxt.equals("off")) {
                        box.enabled = false;
                        yield idx + 2;
                    }
                    if (nxt.equals("true") || nxt.equals("on")) {
                        box.enabled = true;
                        yield idx + 2;
                    }
                    int col = parseColorSafe(t.get(idx + 1).value(), 0);
                    if (col != 0) {
                        box.enabled = true;
                        box.bg = col;
                        yield idx + 2;
                    }
                }
                box.enabled = true;
                yield idx + 1;
            }
            case "bg" -> {
                if (idx + 1 < t.size()) {
                    int col = parseColorSafe(t.get(idx + 1).value(), 0);
                    box.bg = col;
                    if (col != 0) box.enabled = true;
                }
                yield idx + 2;
            }
            case "border" -> {
                if (idx + 1 < t.size()) {
                    int col = parseColorSafe(t.get(idx + 1).value(), 0);
                    box.border = col;
                    if (col != 0) box.enabled = true;
                }
                yield idx + 2;
            }
            case "radius" -> {
                if (idx + 1 < t.size()) box.radius = Math.max(0, Math.min(16, parseIntSafe(t.get(idx + 1).value(), 3)));
                yield idx + 2;
            }
            case "pad" -> {
                if (idx + 1 < t.size()) box.padX = Math.max(1, Math.min(16, parseIntSafe(t.get(idx + 1).value(), 4)));
                yield idx + 2;
            }
            case "color" -> {
                if (idx + 1 < t.size()) box.textColor = parseColorSafe(t.get(idx + 1).value(), 0);
                yield idx + 2;
            }
            case "anim" -> {
                if (idx + 1 < t.size()) box.textAnim = UiAnimEngine.normalizeTextAnim(t.get(idx + 1).value().replace("\"", "").strip());
                yield idx + 2;
            }
            default -> idx + 1;
        };
    }

    private static void appendCellBoxOptions(StringBuilder sb, String prefix, CellBoxNode box) {
        if (box == null || box.isEmpty()) return;
        if (box.enabled) {
            if (box.bg != 0) sb.append(' ').append(prefix).append("_box ").append(formatHexColor(box.bg, true));
            else sb.append(' ').append(prefix).append("_box");
            if (box.border != 0) sb.append(' ').append(prefix).append("_border ").append(formatHexColor(box.border, true));
            if (box.radius != 3) sb.append(' ').append(prefix).append("_radius ").append(box.radius);
            if (box.padX != 4) sb.append(' ').append(prefix).append("_pad ").append(box.padX);
        }
        if (box.textColor != 0) sb.append(' ').append(prefix).append("_color ").append(formatHexColor(box.textColor, false));
        if (box.textAnim != null && !box.textAnim.isEmpty() && !"none".equalsIgnoreCase(box.textAnim)) {
            sb.append(' ').append(prefix).append("_anim ").append(box.textAnim);
        }
    }

    private static String formatListRowLine(ListRowNode r) {
        StringBuilder sb = new StringBuilder();
        if (r.kind == ListElement.RowKind.SEPARATOR) {
            sb.append("separator");
            if (!r.text.isEmpty()) sb.append(" \"").append(escapeQuotes(r.text)).append("\"");
            if (r.rowColor != 0) sb.append(" color ").append(formatHexColor(r.rowColor, true));
            if (r.customHeight > 0) sb.append(" height ").append(r.customHeight);
            if (r.customWidth > 0) sb.append(" width ").append(r.customWidth);
            if (r.align != ListElement.ALIGN_INHERIT) sb.append(" align ").append(ListElement.alignName(r.align));
            if (!r.font.isEmpty() && !"default".equalsIgnoreCase(r.font)) sb.append(" font \"").append(escapeQuotes(r.font)).append("\"");
            if (r.fontSize > 0) sb.append(" font_size ").append(r.fontSize);
            return sb.toString();
        }
        if (r.kind == ListElement.RowKind.EMPTY) {
            sb.append("empty");
            if (r.customHeight > 0) sb.append(" height ").append(r.customHeight);
            if (r.customWidth > 0) sb.append(" width ").append(r.customWidth);
            return sb.toString();
        }
        sb.append("row \"").append(escapeQuotes(r.text)).append("\"");
        if (!r.head.isEmpty()) sb.append(" head \"").append(escapeQuotes(r.head)).append("\"");
        if (!r.icon.isEmpty()) {
            if (r.icon.endsWith(".png") || r.icon.contains("/")) {
                sb.append(" icon \"").append(escapeQuotes(r.icon)).append("\"");
            } else {
                sb.append(" item ").append(r.icon);
                if (r.iconCount > 1) sb.append(' ').append(r.iconCount);
            }
        }
        if (!r.badge.isEmpty()) {
            sb.append(" badge \"").append(escapeQuotes(r.badge)).append("\"");
            if ((r.badgeColor & 0x00FFFFFF) != 0xF59E0B) {
                sb.append(" badge_color ").append(formatHexColor(r.badgeColor, false));
            }
        }
        if (!r.midText.isEmpty()) sb.append(" mid \"").append(escapeQuotes(r.midText)).append("\"");
        if (!r.rightText.isEmpty()) sb.append(" right \"").append(escapeQuotes(r.rightText)).append("\"");
        if (!r.barSpec.isBlank()) {
            sb.append(" bar ").append(r.barSpec.strip());
            if ((r.barColor & 0x00FFFFFF) != 0x3B82F6) {
                sb.append(" bar_color ").append(formatHexColor(r.barColor, false));
            }
        }
        if (!r.buttonLabel.isEmpty()) {
            sb.append(" button \"").append(escapeQuotes(r.buttonLabel)).append("\"");
            if (!r.buttonRun.isEmpty()) sb.append(" button_run \"").append(escapeQuotes(r.buttonRun)).append("\"");
        }
        if (r.customWidth > 0) sb.append(" width ").append(r.customWidth);
        if (r.customHeight > 0) sb.append(" height ").append(r.customHeight);
        if (r.align != ListElement.ALIGN_INHERIT) sb.append(" align ").append(ListElement.alignName(r.align));
        if (r.state == ListElement.STATE_ACTIVE) sb.append(" active");
        else if (r.state == ListElement.STATE_DISABLED) sb.append(" disabled");
        if (r.rowColor != 0) sb.append(" color ").append(formatHexColor(r.rowColor, true));
        if (r.rowGrad != 0) sb.append(" row_grad ").append(formatHexColor(r.rowGrad, true));
        if (r.rowBorder != 0) sb.append(" row_border ").append(formatHexColor(r.rowBorder, true));
        if (r.rowRadius > 0) sb.append(" row_radius ").append(r.rowRadius);
        if (r.rowAccent != 0) sb.append(" row_accent ").append(formatHexColor(r.rowAccent, true));
        if (r.rowHoverColor != 0) sb.append(" row_hover ").append(formatHexColor(r.rowHoverColor, true));
        if (r.textAnim != null && !r.textAnim.isEmpty() && !"none".equalsIgnoreCase(r.textAnim)) {
            sb.append(" text_anim ").append(r.textAnim);
            if (Math.abs(r.textSpeed - 1.0f) >= 0.01f) sb.append(" text_speed ").append(fmtNum(r.textSpeed));
            if (r.textLoop) sb.append(" text_loop");
        }
        appendCellBoxOptions(sb, "left", r.leftBox);
        appendCellBoxOptions(sb, "mid", r.midBox);
        appendCellBoxOptions(sb, "right", r.rightBox);
        if (!r.font.isEmpty() && !"default".equalsIgnoreCase(r.font)) sb.append(" font \"").append(escapeQuotes(r.font)).append("\"");
        if (r.fontSize > 0) sb.append(" font_size ").append(r.fontSize);
        if (!r.runAction.isEmpty()) {
            if ("close".equalsIgnoreCase(r.runAction)) {
                sb.append(" close");
            } else if (r.isFunctionCall || (!r.runAction.startsWith("/") && r.runAction.contains("(") && r.runAction.endsWith(")"))) {
                sb.append(" run ").append(r.runAction);
            } else {
                sb.append(" run \"").append(escapeQuotes(r.runAction)).append("\"");
            }
        }
        if (r.keepOpen) sb.append(" keep open");
        if (!r.hoverSound.isEmpty()) {
            sb.append(" hover_sound ").append(r.hoverSound);
            if (Math.abs(r.hoverVolume - 0.45) > 0.01 || Math.abs(r.hoverPitch - 1.0) > 0.01) {
                sb.append(" volume ").append(fmtNum(r.hoverVolume)).append(" pitch ").append(fmtNum(r.hoverPitch));
            }
        }
        if (!r.hoverRun.isEmpty()) {
            if (r.hoverIsFn || (!r.hoverRun.startsWith("/") && r.hoverRun.contains("(") && r.hoverRun.endsWith(")"))) {
                sb.append(" on_hover ").append(r.hoverRun);
            } else {
                sb.append(" on_hover \"").append(escapeQuotes(r.hoverRun)).append("\"");
            }
        }
        if (!r.tooltip.isEmpty()) sb.append(" tooltip \"").append(escapeQuotes(r.tooltip)).append("\"");
        if (!r.widgets.isEmpty()) sb.append(':');
        return sb.toString();
    }

    // =========================================================================
    // 2. ГЕНЕРАЦИЯ КОДА OPEN SCREEN И ЗАПИСЬ ОБРАТНО В СКРИПТ
    // =========================================================================

    public static List<String> generateScreenCodeLines(ParsedScreenBlock block) {
        List<String> out = new ArrayList<>();
        String hInd = block.headerIndent == null ? "\t" : block.headerIndent;
        String bInd = block.bodyIndent == null ? hInd + "\t" : block.bodyIndent;
        StringBuilder animSb = new StringBuilder();
        if (block.enterAnim != null && !block.enterAnim.isEmpty()) animSb.append(" enter_anim ").append(block.enterAnim);
        if (block.idleAnim != null && !block.idleAnim.isEmpty()) animSb.append(" idle_anim ").append(block.idleAnim);
        if (block.exitAnim != null && !block.exitAnim.isEmpty()) animSb.append(" exit_anim ").append(block.exitAnim);
        if (!animSb.isEmpty()) {
            if (block.animInMs != 320) animSb.append(" anim_in ").append(block.animInMs);
            if (block.animOutMs != 260) animSb.append(" anim_out ").append(block.animOutMs);
            if (Math.abs(block.animAmp - 1.0f) > 0.01f) animSb.append(" anim_amp ").append(fmtNum(block.animAmp));
            if (block.animEase != null && !block.animEase.isEmpty()) animSb.append(" anim_ease ").append(block.animEase);
        }

        if (block.isWorldScreen) {
            StringBuilder hdr = new StringBuilder();
            hdr.append(hInd).append("create world screen \"").append(escapeQuotes(block.title)).append('"');
            String pos = block.worldPosClause == null || block.worldPosClause.isBlank()
                    ? "in front of player distance 2.5" : block.worldPosClause.strip();
            String lowPos = pos.toLowerCase(Locale.ROOT);
            if (!lowPos.startsWith("at ") && !lowPos.startsWith("in front of ") && !lowPos.startsWith("behind ")) {
                pos = "at " + pos;
            }
            hdr.append(' ').append(pos);
            if (block.worldRotClause != null && !block.worldRotClause.isBlank()) {
                hdr.append(' ').append(block.worldRotClause.strip());
            }
            hdr.append(" size ").append(fmtNum(block.worldWidth)).append('x').append(fmtNum(block.worldHeight));
            hdr.append(" resolution ").append(Math.max(64, block.worldResW)).append('x').append(Math.max(64, block.worldResH));
            hdr.append(" distance ").append(fmtNum(block.worldDistance));
            if (block.worldDoubleSided) hdr.append(" double_sided");
            switch (block.worldHologramMode) {
                case com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN -> {
                    hdr.append(" hologram spin");
                    if (Math.abs(block.worldSpinSpeed - 45.0f) > 0.05f) {
                        hdr.append(' ').append(fmtNum(block.worldSpinSpeed));
                    }
                }
                case com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD -> hdr.append(" billboard");
                case com.scriptcraft.screen.WorldScreenEntry.HOLO_VERTICAL -> hdr.append(" hologram vertical");
                default -> {}
            }
            if (block.worldClickMode != null && !block.worldClickMode.isBlank()
                    && !"auto".equalsIgnoreCase(block.worldClickMode.strip())) {
                String cm = block.worldClickMode.strip();
                if (cm.contains(",") || cm.contains(" ")) {
                    hdr.append(" clickable \"").append(escapeQuotes(cm)).append('"');
                } else {
                    hdr.append(" clickable ").append(cm);
                }
            }
            if (block.worldClickSound != null && !block.worldClickSound.isBlank()) {
                hdr.append(" click_sound \"").append(escapeQuotes(block.worldClickSound.strip())).append('"');
            }
            hdr.append(animSb).append(':');
            out.add(hdr.toString());
        } else if (block.vanillaOverlayMode && !block.vanillaReplace.isEmpty() && !isVanillaHudTarget(block.vanillaReplace)) {
            String target = block.targetClause == null || block.targetClause.isBlank()
                    ? "for player" : block.targetClause.strip();
            if (target.equalsIgnoreCase("to player")) target = "for player";
            out.add(hInd + "overlay screen \"" + escapeQuotes(block.title) + "\" on vanilla "
                    + block.vanillaReplace + " " + target + animSb + ":");
        } else {
            String verb = block.isHud ? "create hud" : "open screen";
            String target = block.targetClause == null || block.targetClause.isBlank()
                    ? "" : " " + block.targetClause.strip();
            StringBuilder lookSb = new StringBuilder();
            if (block.isHud && block.lookKind != null && !block.lookKind.isBlank()) {
                String lk = block.lookKind.strip().toLowerCase(Locale.ROOT);
                lookSb.append(" on_look ").append(lk);
                if (block.lookFilter != null && !block.lookFilter.isBlank()) {
                    if ("location".equals(lk)) {
                        lookSb.append(' ').append(block.lookFilter.strip());
                    } else {
                        lookSb.append(" \"").append(escapeQuotes(block.lookFilter.strip())).append('"');
                    }
                }
                if (Math.abs(block.lookRange - 6.0f) > 0.05f) {
                    lookSb.append(" range ").append(fmtNum(block.lookRange));
                }
                if ("location".equals(lk) && Math.abs(block.lookRadius - 1.5f) > 0.05f) {
                    lookSb.append(" radius ").append(fmtNum(block.lookRadius));
                }
                if (block.lookAboveTarget) {
                    lookSb.append(" above_target");
                    if (Math.abs(block.lookOffsetY - 0.7f) > 0.05f) {
                        lookSb.append(" offset ").append(fmtNum(block.lookOffsetY));
                    }
                }
            }
            String dimSuffix = (!block.isHud && !block.dimBackground) ? " no dim" : "";
            out.add(hInd + verb + " \"" + escapeQuotes(block.title) + "\"" + target + lookSb + dimSuffix + animSb + ":");
        }

        for (GuiNode n : block.nodes) {
            for (String comment : n.leadingComments) {
                out.add(bInd + comment);
            }
            if ("raw".equals(n.kind) && n.rawUnparsedLine != null) {
                out.add(bInd + n.rawUnparsedLine);
                continue;
            }
            out.add(bInd + formatNodeLine(n));
            if ("list".equals(n.kind)) {
                String stepInd = bInd.startsWith(" ") ? "    " : "\t";
                String rInd = bInd + stepInd;
                String wInd = rInd + stepInd;
                for (ListRowNode r : n.listRows) {
                    out.add(rInd + formatListRowLine(r));
                    if (r.kind == ListElement.RowKind.NORMAL && !r.widgets.isEmpty()) {
                        for (RowWidgetNode rw : r.widgets) {
                            out.add(wInd + formatRowWidgetLine(rw));
                        }
                    }
                }
            }
        }
        return out;
    }

    private static String formatNodeLine(GuiNode n) {
        StringBuilder sb = new StringBuilder();
        switch (n.kind) {
            case "box" -> {
                if (n.boxFullscreen) {
                    sb.append("box fullscreen");
                } else {
                    sb.append("box at ").append(n.x).append(' ').append(n.y);
                    sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                    sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                }
                sb.append(" color ").append(formatHexColor(n.color, true));
                if (n.boxGrad != 0) {
                    sb.append(" gradient ").append(formatHexColor(n.boxGrad, true));
                    if (n.boxHoriz) sb.append(" horizontal");
                }
                if (n.boxBorder != 0) {
                    sb.append(" border ").append(formatHexColor(n.boxBorder, true));
                    if (n.boxBorderW != 1) sb.append(" border_width ").append(n.boxBorderW);
                }
                if (n.boxRadius > 0) sb.append(" radius ").append(n.boxRadius);
                if (n.shadow) sb.append(" shadow");
                if (n.boxBlur) sb.append(" blur");
            }
            case "text" -> {
                sb.append("text \"").append(escapeQuotes(n.text)).append("\"");
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                if (n.w > 0 && (n.h > 0 || n.marqueeSpeed > 0)) {
                    sb.append(" size ").append(Math.max(8, n.w)).append('x').append(Math.max(8, n.h > 0 ? n.h : 10));
                }
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (n.colorSet || (n.color & 0x00FFFFFF) != 0x00FFFFFF) {
                    sb.append(" color ").append(formatHexColor(n.color, false));
                }
                if (n.shadow) sb.append(" shadow");
                if (n.marqueeSpeed > 0) sb.append(" marquee ").append(n.marqueeSpeed);
            }
            case "button" -> {
                sb.append("button \"").append(escapeQuotes(n.text)).append("\"");
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (n.colorSet && n.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(n.color, false));
                if (!n.widgetStyle.isEmpty()) sb.append(" button_style ").append(n.widgetStyle);
                appendStyleOptions(sb, n);
            }
            case "image" -> {
                sb.append("image \"").append(escapeQuotes(n.text)).append("\"");
                if (n.boxFullscreen) {
                    sb.append(" fullscreen");
                } else {
                    sb.append(" at ").append(n.x).append(' ').append(n.y);
                    sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                }
                if (n.texW > 0 && n.texH > 0) {
                    sb.append(" texture ").append(n.texW).append('x').append(n.texH);
                }
                if (!n.boxFullscreen) {
                    sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                }
                if (n.colorSet || n.color != 0xFFFFFFFF) {
                    sb.append(" color ").append(formatHexColor(n.color, (n.color >>> 24) < 255));
                }
                if (n.frames > 1) {
                    sb.append(" frames ").append(n.frames).append(" fps ").append(n.fps);
                }
            }
            case "bar" -> {
                sb.append("bar");
                if (!n.id.isEmpty()) sb.append(" \"").append(escapeQuotes(n.id)).append("\"");
                sb.append(" value ").append(formatBarFieldForScript(n.barValue.isEmpty() ? "0" : n.barValue));
                if (!n.barMax.isEmpty()) sb.append(" max ").append(formatBarFieldForScript(n.barMax));
                if (n.barDir != null && n.barDir != BarDirection.LEFT_TO_RIGHT) {
                    sb.append(" direction ").append(n.barDir.name().toLowerCase(Locale.ROOT));
                }
                if (!n.barStyle.isEmpty()) sb.append(" bar_style ").append(n.barStyle);
                if (n.barSegments != 10) sb.append(" segments ").append(n.barSegments);
                if (n.barThickness > 0) sb.append(" thickness ").append(n.barThickness);
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                sb.append(" color ").append(formatHexColor(n.color, false));
                if ((n.barColor2 >>> 24) > 0) sb.append(" color2 ").append(formatHexColor(n.barColor2, false));
                if (!n.barFillTex.isEmpty()) sb.append(" fill \"").append(escapeQuotes(n.barFillTex)).append("\"");
                if (!n.barBgTex.isEmpty()) sb.append(" background \"").append(escapeQuotes(n.barBgTex)).append("\"");
                else if (n.barBgColor == 0) sb.append(" background none");
                else if (n.barBgColor != 0x80000000) sb.append(" background ").append(formatHexColor(n.barBgColor, true));
                if ((n.barBorder >>> 24) > 0) {
                    sb.append(" border ").append(formatHexColor(n.barBorder, true));
                    if (n.barBorderW != 1) sb.append(" border_width ").append(n.barBorderW);
                } else if (n.barBorderW == 0) {
                    sb.append(" border_width 0");
                }
                if (n.barRadius >= 0) sb.append(" radius ").append(n.barRadius);
                if (!n.text.isEmpty()) sb.append(" text \"").append(escapeQuotes(n.text)).append("\"");
                if (n.shadow) sb.append(" shadow");
                if (n.barSmooth) sb.append(" smooth");
                if (n.barTrail) sb.append(" trail");
                if ((n.barTrailColor >>> 24) > 0) sb.append(" trail_color ").append(formatHexColor(n.barTrailColor, true));
                if (n.barShimmer) sb.append(" shimmer");
                if (n.barStripes) sb.append(" stripes");
                if (n.barPulseLow) sb.append(" pulse_low");
                if (n.barGlow) sb.append(" glow");
            }
            case "slot" -> {
                sb.append("slot ");
                if (n.slotContent == SlotElement.Content.HOTBAR) {
                    sb.append("hotbar ").append(Math.max(1, Math.min(9, n.slotCount)));
                } else if (n.slotContent == SlotElement.Content.IMAGE) {
                    sb.append("image \"").append(escapeQuotes(n.text)).append("\"");
                } else if (n.slotContent == SlotElement.Content.TEXT) {
                    sb.append("text \"").append(escapeQuotes(n.text)).append("\"");
                } else {
                    sb.append(n.text.isEmpty() ? "diamond" : n.text);
                    if (n.slotCount > 1) sb.append(' ').append(n.slotCount);
                }
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                if (n.w > 0 && n.h > 0 && (n.w != 18 || n.h != 18)) {
                    sb.append(" size ").append(n.w).append('x').append(n.h);
                }
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (!n.slotFrame) sb.append(" no frame");
                appendStyleOptions(sb, n);
            }
            case "hotbar" -> {
                sb.append("hotbar");
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (n.colorSet || (n.color & 0x00FFFFFF) != 0x00FFFFFF) {
                    sb.append(" color ").append(formatHexColor(n.color, false));
                }
                if (!n.slotFrame) sb.append(" no frame");
            }
            case "input" -> {
                sb.append("input");
                if (!n.id.isEmpty()) sb.append(" \"").append(escapeQuotes(n.id)).append("\"");
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (!n.placeholder.isEmpty()) sb.append(" placeholder \"").append(escapeQuotes(n.placeholder)).append("\"");
                if (!n.inputValue.isEmpty()) sb.append(" value \"").append(escapeQuotes(n.inputValue)).append("\"");
                if (n.maxLength != 64) sb.append(" length ").append(n.maxLength);
                if (n.colorSet && n.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(n.color, false));
                if (!n.widgetStyle.isEmpty()) sb.append(" input_style ").append(n.widgetStyle);
                if ((n.focusColor >>> 24) > 0) sb.append(" focus_color ").append(formatHexColor(n.focusColor, false));
                if (n.inputAutofocus) sb.append(" autofocus");
                appendStyleOptions(sb, n);
            }
            case "slider" -> {
                sb.append("slider \"").append(escapeQuotes(n.text)).append("\"");
                sb.append(" from ").append(fmtNum(n.sliderMin)).append(" to ").append(fmtNum(n.sliderMax));
                sb.append(" value ").append(fmtNum(n.sliderVal)).append(" step ").append(fmtNum(n.sliderStep));
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (n.colorSet && n.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(n.color, false));
                if (!n.widgetStyle.isEmpty()) sb.append(" slider_style ").append(n.widgetStyle);
                if ((n.knobColor >>> 24) > 0) sb.append(" knob_color ").append(formatHexColor(n.knobColor, false));
                if ((n.trackColor >>> 24) > 0) sb.append(" track_color ").append(formatHexColor(n.trackColor, true));
                if (!n.sliderShowValue) sb.append(" no_value");
                appendStyleOptions(sb, n);
            }
            case "toggle" -> {
                sb.append("toggle \"").append(escapeQuotes(n.text)).append("\"");
                if (n.toggleChecked) sb.append(" checked");
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (n.colorSet && n.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(n.color, false));
                if (!n.widgetStyle.isEmpty()) sb.append(" toggle_style ").append(n.widgetStyle);
                if ((n.knobColor >>> 24) > 0) sb.append(" knob_color ").append(formatHexColor(n.knobColor, false));
                if ((n.trackColor >>> 24) > 0) sb.append(" off_color ").append(formatHexColor(n.trackColor, true));
                appendStyleOptions(sb, n);
            }
            case "entity", "player" -> {
                boolean isPl = "player".equals(n.kind);
                sb.append(isPl ? "player" : "entity");
                String tgt = n.text == null ? "" : n.text.strip();
                if (!tgt.isEmpty()) {
                    sb.append(" \"").append(escapeQuotes(tgt)).append("\"");
                } else if (!isPl) {
                    sb.append(" \"minecraft:zombie\"");
                }
                if (!n.entSkin.isEmpty()) {
                    sb.append(" skin \"").append(escapeQuotes(n.entSkin)).append("\"");
                }
                if (isPl && n.entModelStyle != EntityElement.ModelStyle.AUTO) {
                    sb.append(" model ").append(n.entModelStyle == EntityElement.ModelStyle.SLIM ? "slim" : "wide");
                }
                if (isPl && !n.entOverlay) {
                    sb.append(" no overlay");
                }
                if (isPl && !n.entTranslucent) {
                    sb.append(" translucent false");
                }
                if (isPl && !n.entGlow.isEmpty()) {
                    sb.append(" glow \"").append(escapeQuotes(n.entGlow)).append("\"");
                }
                if (isPl && !n.entCape.isEmpty()) {
                    sb.append(" cape \"").append(escapeQuotes(n.entCape)).append("\"");
                }
                if (isPl && !n.entLayers.isEmpty()) {
                    sb.append(" layers \"").append(escapeQuotes(n.entLayers)).append("\"");
                }
                if (isPl && n.entSkinFps > 0) {
                    sb.append(" skin_fps ").append(n.entSkinFps);
                }
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (n.entScale > 0.01) sb.append(" scale ").append(fmtNum(n.entScale));
                if (Math.abs(n.entYaw) > 0.01) sb.append(" yaw ").append(fmtNum(n.entYaw));
                if (Math.abs(n.entPitch) > 0.01) sb.append(" pitch ").append(fmtNum(n.entPitch));
                if (Math.abs(n.entRoll) > 0.01) sb.append(" roll ").append(fmtNum(n.entRoll));
                if (Math.abs(n.entSpinSpeed) > 0.01) {
                    sb.append(" spin ").append(n.entSpinSpeed < 0 ? "left" : "right")
                            .append(" speed ").append(fmtNum(Math.abs(n.entSpinSpeed)));
                }
                if (n.entLookMode == EntityElement.LookMode.CURSOR) {
                    sb.append(" look cursor");
                } else if (n.entLookMode == EntityElement.LookMode.POINT) {
                    sb.append(" look at ").append(n.entLookX).append(' ').append(n.entLookY);
                }
                if (n.entClip) sb.append(" clip");
                if (n.entBaby) sb.append(" baby");
                if (n.entSneaking) sb.append(" sneaking");
                if (n.entWalk) sb.append(" walk");
                if (n.entNametag) sb.append(" nametag");
                if (!n.entWeapon.isEmpty()) sb.append(" weapon ").append(n.entWeapon);
                if (!n.entOffhand.isEmpty()) sb.append(" offhand ").append(n.entOffhand);
                if (!n.entHelmet.isEmpty()) sb.append(" helmet ").append(n.entHelmet);
                if (!n.entChestplate.isEmpty()) sb.append(" chestplate ").append(n.entChestplate);
                if (!n.entLeggings.isEmpty()) sb.append(" leggings ").append(n.entLeggings);
                if (!n.entBoots.isEmpty()) sb.append(" boots ").append(n.entBoots);
                if (!n.entNbt.isEmpty()) sb.append(" nbt \"").append(escapeQuotes(n.entNbt)).append("\"");
                if (!n.entAnim.isEmpty()) sb.append(" anim \"").append(escapeQuotes(n.entAnim)).append("\"");
            }
            case "list" -> {
                sb.append("list");
                if (!n.listFrom.isEmpty()) sb.append(" from {").append(n.listFrom).append("}");
                sb.append(n.listHoriz ? " horizontal" : " vertical");
                if (n.listSelect) sb.append(" select");
                if (n.listNoScrollbar) sb.append(" no scrollbar");
                if (!n.listHeader.isEmpty()) sb.append(" header \"").append(escapeQuotes(n.listHeader)).append("\"");
                if (!n.listEmptyText.isEmpty()) sb.append(" empty_text \"").append(escapeQuotes(n.listEmptyText)).append("\"");
                if (!n.listColumns.isEmpty()) sb.append(" columns \"").append(escapeQuotes(n.listColumns)).append("\"");
                if (n.listRowHeight != ListElement.ROW) sb.append(" row_height ").append(n.listRowHeight);
                if (n.listSpacing > 0) sb.append(" spacing ").append(n.listSpacing);
                if (Math.abs(n.listScale - 1.0) > 0.01) sb.append(" scale ").append(fmtNum(n.listScale));
                if (n.listAlign != ListElement.ALIGN_LEFT) sb.append(" align ").append(ListElement.alignName(n.listAlign));
                if (n.colorSet && n.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(n.color, false));
                if ((n.listBgColor >>> 24) == 0) sb.append(" background none");
                else if (n.listBgColor != ListElement.DEFAULT_BG) sb.append(" background ").append(formatHexColor(n.listBgColor, true));
                if ((n.listBorderColor >>> 24) == 0) sb.append(" border none");
                else if (n.listBorderColor != ListElement.DEFAULT_BORDER) sb.append(" border ").append(formatHexColor(n.listBorderColor, true));
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
            }
            case "camera", "mirror" -> {
                boolean isMir = "mirror".equals(n.kind);
                sb.append(isMir ? "mirror" : "camera");
                if (!n.id.isEmpty()) sb.append(" \"").append(escapeQuotes(n.id)).append("\"");
                if (isMir) {
                    if ("offset".equals(n.camMirrorMode) && n.camOffset != null && !n.camOffset.isBlank()) {
                        sb.append(" offset ").append(n.camOffset.strip());
                    } else if ("pos".equals(n.camMirrorMode) && n.camFrom != null && !n.camFrom.isBlank()) {
                        sb.append(" camera at ").append(n.camFrom.strip());
                    }
                    if (n.camLookAt != null && !n.camLookAt.isBlank()) {
                        sb.append(" looking at ").append(n.camLookAt.strip());
                    } else if (n.camHasAngles && !"auto".equals(n.camMirrorMode)) {
                        sb.append(" yaw ").append(fmtNum(n.camYaw)).append(" pitch ").append(fmtNum(n.camPitch));
                    }
                } else {
                    String cf = (n.camFrom == null || n.camFrom.isBlank()) ? "0 70 0" : n.camFrom.strip();
                    sb.append(" from ").append(cf);
                    if (n.camLookAt != null && !n.camLookAt.isBlank()) {
                        sb.append(" looking at ").append(n.camLookAt.strip());
                    } else {
                        sb.append(" yaw ").append(fmtNum(n.camYaw)).append(" pitch ").append(fmtNum(n.camPitch));
                    }
                }
                sb.append(" fov ").append(fmtNum(n.camFov));
                sb.append(" fps ").append(Math.max(1, Math.min(60, n.camFps)));
                if (n.camRes != null && !n.camRes.isBlank()) sb.append(" res ").append(n.camRes.strip());
                if (Math.abs(n.camMaxDist - 32.0) > 0.5) sb.append(" distance ").append(fmtNum(n.camMaxDist));
                if (n.camFilter != null && !n.camFilter.isBlank() && !"none".equalsIgnoreCase(n.camFilter)) {
                    sb.append(" filter ").append(n.camFilter.strip().toLowerCase(Locale.ROOT));
                }
                if (n.camLabel != null && !n.camLabel.isBlank()) {
                    sb.append(" label \"").append(escapeQuotes(n.camLabel)).append("\"");
                }
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(8, n.w)).append('x').append(Math.max(8, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
            }
        }

        if (!"entity".equals(n.kind) && !"player".equals(n.kind) && !"list".equals(n.kind)
                && !"hotbar".equals(n.kind) && !"camera".equals(n.kind) && !"mirror".equals(n.kind)) {
            if (Math.abs(n.scale - 1.0) > 0.001) sb.append(" scale ").append(fmtNum(n.scale));
            if (Math.abs(n.rotation) > 0.01) sb.append(" rotate ").append(fmtNum(n.rotation));
        }
        if (Math.abs(n.hoverScale - 1.0) > 0.001) sb.append(" hover_scale ").append(fmtNum(n.hoverScale));
        if (n.followCursor) sb.append(" follow cursor");
        if (n.hoverCircle > 0) {
            sb.append(" hover_circle ").append(n.hoverCircle);
            if ((n.hoverCircleColor & 0x00FFFFFF) != 0x38BDF8) {
                sb.append(" hover_color ").append(formatHexColor(0xFF000000 | n.hoverCircleColor, false));
            }
        }
        if (n.boxFullscreen && !"box".equals(n.kind) && !"image".equals(n.kind)) {
            sb.append(" fullscreen");
        }
        if (n.layer != 0 || "box".equals(n.kind) || "image".equals(n.kind) || "text".equals(n.kind)
                || "entity".equals(n.kind) || "player".equals(n.kind)) {
            sb.append(" layer ").append(n.layer);
        }
        if (!n.id.isEmpty() && !"bar".equals(n.kind) && !"input".equals(n.kind)) {
            if (n.id.indexOf(' ') >= 0 || n.id.indexOf('\'') >= 0 || n.id.indexOf('"') >= 0) {
                sb.append(" id \"").append(escapeQuotes(n.id)).append("\"");
            } else {
                sb.append(" id ").append(n.id);
            }
        }
        if (!n.runAction.isEmpty() && !"list".equals(n.kind)) {
            if ("close".equalsIgnoreCase(n.runAction)) {
                sb.append(" close");
            } else if (n.isFunctionCall || (!n.runAction.startsWith("/") && n.runAction.contains("(") && n.runAction.endsWith(")"))) {
                sb.append(" run ").append(n.runAction);
            } else {
                sb.append(" run \"").append(escapeQuotes(n.runAction)).append("\"");
            }
        }
        if (n.keepOpen && !"list".equals(n.kind)) sb.append(" keep open");
        if (!n.hotkey.isEmpty() && !"list".equals(n.kind)) sb.append(" key ").append(n.hotkey);
        if (!n.hoverSound.isEmpty()) {
            sb.append(" hover_sound ").append(n.hoverSound);
            if (Math.abs(n.hoverVolume - 0.45) > 0.01) sb.append(" hover_volume ").append(fmtNum(n.hoverVolume));
            if (Math.abs(n.hoverPitch - 1.0) > 0.01) sb.append(" hover_pitch ").append(fmtNum(n.hoverPitch));
        }
        if ("true".equals(n.clickableOverride)) sb.append(" clickable");
        else if ("false".equals(n.clickableOverride)) sb.append(" no_click");
        if (!n.clickSound.isEmpty()) sb.append(" click_sound \"").append(escapeQuotes(n.clickSound)).append("\"");
        if (n.group != null && !n.group.isBlank()) {
            String gClean = n.group.strip();
            if (gClean.matches("[a-zA-Z0-9_.-]+")) {
                sb.append(" group \"").append(gClean).append("\"");
            } else {
                sb.append(" group \"").append(escapeQuotes(gClean)).append("\"");
            }
        }
        if (n.dragHandle) {
            sb.append(" drag_handle");
        } else if (n.draggable) {
            sb.append(" draggable");
        }
        if (!n.hoverRun.isEmpty()) {
            if (n.hoverIsFn || (!n.hoverRun.startsWith("/") && n.hoverRun.contains("(") && n.hoverRun.endsWith(")"))) {
                sb.append(" on_hover ").append(n.hoverRun);
            } else {
                sb.append(" on_hover \"").append(escapeQuotes(n.hoverRun)).append("\"");
            }
        }
        if (!n.tooltip.isEmpty()) sb.append(" tooltip \"").append(escapeQuotes(n.tooltip)).append("\"");
        if ("nanovg".equals(n.design)) sb.append(" design nanovg");
        if (!n.font.isEmpty() && !"default".equalsIgnoreCase(n.font)) sb.append(" font \"").append(escapeQuotes(n.font)).append("\"");
        if (!"list".equals(n.kind) && n.hAlign != ScreenMeta.ALIGN_AUTO) sb.append(" align ").append(ScreenMeta.formatHAlign(n.hAlign));
        if (n.vAlign != ScreenMeta.VALIGN_AUTO) sb.append(" valign ").append(ScreenMeta.formatVAlign(n.vAlign));
        if (n.wrapWidth > 0) sb.append(" wrap ").append(n.wrapWidth);
        if (n.fontSize > 0) sb.append(" font_size ").append(n.fontSize);
        if (!n.hoverAnim.isEmpty() && !"none".equalsIgnoreCase(n.hoverAnim)) sb.append(" hover_anim ").append(n.hoverAnim);
        if (!n.enterAnim.isEmpty() && !"none".equalsIgnoreCase(n.enterAnim)) sb.append(" enter_anim ").append(n.enterAnim);
        if (!n.exitAnim.isEmpty() && !"none".equalsIgnoreCase(n.exitAnim)) sb.append(" exit_anim ").append(n.exitAnim);
        if (!n.idleAnim.isEmpty() && !"none".equalsIgnoreCase(n.idleAnim)) sb.append(" idle_anim ").append(n.idleAnim);
        if ("list".equals(n.kind) && !n.listAnim.isEmpty() && !"none".equalsIgnoreCase(n.listAnim)) sb.append(" list_anim ").append(n.listAnim);
        if (n.animInMs != UiAnimEngine.DEFAULT_IN_MS) sb.append(" in_ms ").append(n.animInMs);
        if (n.animOutMs != UiAnimEngine.DEFAULT_OUT_MS) sb.append(" out_ms ").append(n.animOutMs);
        if (n.animHoverMs != UiAnimEngine.DEFAULT_HOVER_MS) sb.append(" hover_ms ").append(n.animHoverMs);
        if (n.animDelayMs != 0) sb.append(" anim_delay ").append(n.animDelayMs);
        if (!n.animAfter.isEmpty() && !"none".equalsIgnoreCase(n.animAfter)) {
            sb.append(" anim_after \"").append(escapeQuotes(n.animAfter)).append('"');
        }
        if (n.animStayMs > 0) sb.append(" stay ").append(n.animStayMs);
        if (n.animStaggerMs > 0) sb.append(" stagger ").append(n.animStaggerMs);
        if (Math.abs(n.animAmp - 1.0f) >= 0.01f) sb.append(" anim_amp ").append(String.format(Locale.ROOT, "%.2f", n.animAmp));
        if (n.hoverAmp > 0.01f) sb.append(" hover_amp ").append(String.format(Locale.ROOT, "%.2f", n.hoverAmp));
        if (n.enterAmp > 0.01f) sb.append(" enter_amp ").append(String.format(Locale.ROOT, "%.2f", n.enterAmp));
        if (n.exitAmp > 0.01f) sb.append(" exit_amp ").append(String.format(Locale.ROOT, "%.2f", n.exitAmp));
        if (n.idleAmp > 0.01f) sb.append(" idle_amp ").append(String.format(Locale.ROOT, "%.2f", n.idleAmp));
        if (n.textAmp > 0.01f) sb.append(" text_amp ").append(String.format(Locale.ROOT, "%.2f", n.textAmp));
        if (n.listAmp > 0.01f) sb.append(" list_amp ").append(String.format(Locale.ROOT, "%.2f", n.listAmp));
        if (Math.abs(n.animSpeed - 1.0f) >= 0.01f) sb.append(" anim_speed ").append(String.format(Locale.ROOT, "%.2f", n.animSpeed));
        if (n.hoverSpeed > 0.01f) sb.append(" hover_speed ").append(String.format(Locale.ROOT, "%.2f", n.hoverSpeed));
        if (n.idleSpeed > 0.01f) sb.append(" idle_speed ").append(String.format(Locale.ROOT, "%.2f", n.idleSpeed));
        if (n.listSpeed > 0.01f) sb.append(" list_speed ").append(String.format(Locale.ROOT, "%.2f", n.listSpeed));
        if (n.hoverDelayMs >= 0) sb.append(" hover_delay ").append(n.hoverDelayMs);
        if (n.exitDelayMs >= 0) sb.append(" exit_delay ").append(n.exitDelayMs);
        if (n.idleDelayMs >= 0) sb.append(" idle_delay ").append(n.idleDelayMs);
        if (n.textDelayMs >= 0) sb.append(" text_delay ").append(n.textDelayMs);
        if (n.listDelayMs >= 0) sb.append(" list_delay ").append(n.listDelayMs);
        if (n.animColor != 0) sb.append(" anim_color ").append(formatHexColor(n.animColor, true));
        if (!n.animEase.isEmpty() && !"ease_out".equalsIgnoreCase(n.animEase)) sb.append(" anim_ease ").append(n.animEase);
        if (!n.textAnim.isEmpty() && !"none".equalsIgnoreCase(n.textAnim)) {
            sb.append(" text_anim ").append(n.textAnim);
            if (Math.abs(n.textSpeed - 1.0f) >= 0.01f) sb.append(" text_speed ").append(fmtNum(n.textSpeed));
            if (n.textLoop) sb.append(" text_loop");
        }
        if (n.scriptDisabled) sb.append(" disabled");
        if (n.scriptHidden) sb.append(" hidden");
        if ("list".equals(n.kind)) {
            sb.append(':');
        }
        return sb.toString();
    }

    private static void appendStyleOptions(StringBuilder sb, GuiNode n) {
        if (n.styleBg != 0) {
            if ((n.styleBg >>> 24) == 0) sb.append(" bg none");
            else sb.append(" bg ").append(formatHexColor(n.styleBg, true));
        }
        if ((n.boxGrad >>> 24) > 0) {
            sb.append(" gradient ").append(formatHexColor(n.boxGrad, true));
            if (n.boxHoriz) sb.append(" horizontal");
        }
        if (n.boxBorder != 0) {
            if ((n.boxBorder >>> 24) == 0) {
                sb.append(" border none");
            } else {
                sb.append(" border ").append(formatHexColor(n.boxBorder, true));
                if (n.boxBorderW != 1) sb.append(" border_width ").append(n.boxBorderW);
            }
        } else if (n.styleChanged && n.boxBorderW == 0) {
            sb.append(" border_width 0");
        }
        if (n.boxRadius > 0) sb.append(" radius ").append(n.boxRadius);
        if (n.shadow) sb.append(" shadow");
        if (n.boxBlur) sb.append(" blur");
    }

    /** Применяет текущий экран обратно в открытый {@link ScriptDocument} (с поддержкой Ctrl+Z в документе). */
    public static void applyToDocument(ScriptDocument doc) {
        applyToDocumentInternal(doc, true);
    }

    private static void applyToDocumentInternal(ScriptDocument doc, boolean notifyToast) {
        if (focusedField != null) {
            applyFieldLive(focusedField, activeField.value());
            focusedField = null;
            fieldUndoPushed = false;
        }
        ParsedScreenBlock block = activeScreen();
        if (doc == null || !doc.loaded || doc.isImage || block == null) return;
        List<String> generated = generateScreenCodeLines(block);
        String joined = String.join("\n", generated);

        if (block.headerLine >= 0 && block.headerLine < doc.lines.size()
                && block.bodyEndLine >= block.headerLine && block.bodyEndLine <= doc.lines.size()) {
            // Заменяем диапазон строк существующего open screen
            doc.box = false;
            doc.anchorLine = block.headerLine;
            doc.anchorCol = 0;
            doc.line = Math.max(block.headerLine, block.bodyEndLine - 1);
            doc.col = doc.lines.get(doc.line).length();
            doc.insert(joined);
            int newEnd = block.headerLine + generated.size();
            int delta = newEnd - block.bodyEndLine;
            block.bodyStartLine = block.headerLine + 1;
            block.bodyEndLine = newEnd;
            for (int i = activeScreenIdx + 1; i < screens.size(); i++) {
                ParsedScreenBlock other = screens.get(i);
                if (other.headerLine >= 0) {
                    other.headerLine += delta;
                    other.bodyStartLine += delta;
                    other.bodyEndLine += delta;
                    for (GuiNode gn : other.nodes) {
                        if (gn.sourceLine >= 0) gn.sourceLine += delta;
                    }
                }
            }
        } else {
            // Вставляем новый блок open screen в конец файла или в команду
            String prefix = doc.lines.isEmpty() || doc.lines.get(doc.lines.size() - 1).isBlank() ? "" : "\n";
            boolean atTop = doc.line >= 0 && doc.line < doc.lines.size() && indentOf(doc.lines.get(doc.line)) == 0
                    && doc.lines.get(doc.line).strip().isEmpty();
            doc.box = false;
            doc.anchorLine = -1;
            doc.line = doc.lines.size() - 1;
            doc.col = doc.lines.get(doc.line).length();
            if (atTop || doc.text().isBlank() || !block.vanillaReplace.isEmpty()) {
                String ind = block.headerIndent == null || block.headerIndent.isEmpty() ? "\t" : block.headerIndent;
                if (!block.vanillaReplace.isEmpty()) {
                    String vr = block.vanillaReplace;
                    String cmdWrap;
                    int startLine;
                    if ("hud_loading".equals(vr)) {
                        String hdr = "on resource download start:";
                        String body = ind + "hide vanilla resource_overlay for player\n" + joined
                                + "\n\non resource reload start:\n" + ind + "hide vanilla resource_overlay for player\n" + joined
                                + "\n\non resource reload finish:\n" + ind + "remove hud \"" + block.title + "\" for player";
                        cmdWrap = prefix + hdr + "\n" + body + "\n";
                        startLine = doc.lines.size() + (prefix.isEmpty() ? 0 : 1) + 1;
                        block.contextName = "on resource download start";
                    } else if (vr.startsWith("hud_")) {
                        String hidePart = vanillaHidePartFor(vr);
                        String hdr = "on join or load:";
                        String hideLine = hidePart.isEmpty() ? "" : (ind + "hide vanilla " + hidePart + " for player\n");
                        cmdWrap = prefix + hdr + "\n" + hideLine + joined + "\n";
                        startLine = doc.lines.size() + (prefix.isEmpty() ? 0 : 1) + (hideLine.isEmpty() ? 0 : 1);
                        block.contextName = "on join or load";
                    } else if (block.vanillaOverlayMode && !isVanillaHudTarget(vr)) {
                        String wrapHdr = "on open " + vr + ":";
                        cmdWrap = prefix + wrapHdr + "\n" + joined + "\n";
                        startLine = doc.lines.size() + (prefix.isEmpty() ? 0 : 1);
                        block.contextName = "on open " + vr;
                    } else {
                        String wrapHdr = "on open " + vr + ":";
                        String extraClose = "tab".equals(vr)
                                ? "\n\non close tab:\n" + ind + "remove hud \"" + block.title + "\" for player"
                                : "";
                        cmdWrap = prefix + wrapHdr + "\n" + ind + "cancel event\n" + joined + extraClose + "\n";
                        startLine = doc.lines.size() + (prefix.isEmpty() ? 0 : 1) + 1;
                        block.contextName = "on open " + vr;
                    }
                    doc.insert(cmdWrap);
                    block.headerLine = startLine;
                    block.bodyStartLine = startLine + 1;
                    block.bodyEndLine = startLine + generated.size();
                } else {
                    String wrapHdr = block.isWorldScreen ? "command /world_panel:" : (block.isHud ? "on join:" : "command /gui_menu:");
                    String cmdWrap = prefix + wrapHdr + "\n" + joined + "\n";
                    int startLine = doc.lines.size() + (prefix.isEmpty() ? 0 : 1);
                    doc.insert(cmdWrap);
                    block.headerLine = startLine;
                    block.bodyStartLine = startLine + 1;
                    block.bodyEndLine = startLine + generated.size();
                    block.contextName = block.isWorldScreen ? "command /world_panel" : (block.isHud ? "on join" : "command /gui_menu");
                }
            } else {
                int insertAt = doc.line + (prefix.isEmpty() ? 0 : 1);
                doc.insert(prefix + joined);
                block.headerLine = insertAt;
                block.bodyStartLine = insertAt + 1;
                block.bodyEndLine = insertAt + generated.size();
            }
        }
        // Обновляем sourceLine каждого элемента, чтобы совместное редактирование показывало точный элемент
        int curLine = block.headerLine + 1;
        for (GuiNode n : block.nodes) {
            curLine += n.leadingComments.size();
            n.sourceLine = curLine;
            curLine++;
            if ("list".equals(n.kind)) {
                for (ListRowNode r : n.listRows) {
                    curLine++;
                    if (r.kind == ListElement.RowKind.NORMAL && !r.widgets.isEmpty()) {
                        curLine += r.widgets.size();
                    }
                }
            }
        }
        // Ставим курсор документа на выбранный элемент, чтобы пиры видели, что мы редактируем
        GuiNode sel = selectedNode();
        if (sel != null && sel.sourceLine >= 0 && sel.sourceLine < doc.lines.size()) {
            doc.line = sel.sourceLine;
            doc.col = 0;
            doc.anchorLine = -1;
        }
        parsedDocSnapshot = doc.text();
        dirtyOnCanvas = false;
        if (notifyToast) {
            ClientToasts.push(tr("&aЭкран обновлён в скрипте (" + generated.size() + " стр.)",
                    "&aScreen applied to script (" + generated.size() + " lines)"));
        }
    }

    // =========================================================================
    // 3. ПРЕОБРАЗОВАНИЕ GuiNode -> ScreenElement ДЛЯ 1-В-1 РЕНДЕРА НА ХОЛСТЕ
    // =========================================================================

    private static ScreenElement toPreviewElement(GuiNode n) {
        Layout layout = new Layout(n.x, n.y, n.w, n.h, n.anchor, n.color, n.layer);
        StringBuilder extra = new StringBuilder();
        if (n.scriptDisabled) {
            extra.append("dis1");
        }
        if (n.boxFullscreen) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("fs=1");
        }
        if (!"entity".equals(n.kind) && !"player".equals(n.kind) && !"list".equals(n.kind) && Math.abs(n.scale - 1.0) > 0.001) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("sc").append(String.format(Locale.ROOT, "%.3f", n.scale));
        }
        if (Math.abs(n.hoverScale - 1.0) > 0.001) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("hs").append(String.format(Locale.ROOT, "%.3f", n.hoverScale));
        }
        if (!"entity".equals(n.kind) && !"player".equals(n.kind) && Math.abs(n.rotation) > 0.01) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("rt").append(String.format(Locale.ROOT, "%.2f", n.rotation));
        }
        if (n.frames > 1) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("fr").append(n.frames).append('x').append(n.fps);
        }
        if (n.hoverCircle > 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("hc").append(n.hoverCircle).append('x').append(Integer.toHexString(n.hoverCircleColor & 0x00FFFFFF));
        }
        if (!"box".equals(n.kind) && !"bar".equals(n.kind) && (n.styleChanged || n.styleBg != 0 || n.boxGrad != 0 || n.boxBorder != 0
                || n.boxRadius > 0 || n.boxBlur || (n.shadow && !"text".equals(n.kind)))) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("bx").append(new ScreenMeta.BoxStyle(
                    n.styleBg, n.boxGrad, n.boxBorder, n.boxHoriz, n.boxBorderW, n.boxRadius, n.shadow, n.boxBlur).toExtraTag());
        }
        if (("entity".equals(n.kind) || "player".equals(n.kind)) && !n.entAnim.isEmpty()) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("pa").append(n.entAnim.replace(';', ' ').strip());
        }
        if ("player".equals(n.kind)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("sktr=").append(n.entTranslucent ? '1' : '0');
            if (!n.entGlow.isEmpty()) {
                extra.append(";skgl=").append(n.entGlow.strip().replace(';', '\u0003'));
            }
            if (!n.entCape.isEmpty()) {
                extra.append(";skcp=").append(n.entCape.strip().replace(';', '\u0003'));
            }
            if (!n.entLayers.isEmpty()) {
                extra.append(";skly=").append(n.entLayers.strip().replace(';', '\u0003'));
            }
            if (n.entSkinFps > 0) {
                extra.append(";skfp=").append(n.entSkinFps);
            }
        }
        if ("bar".equals(n.kind)) {
            if (n.barSmooth) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bsm1");
            }
            if (n.barTrail) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("btr1");
            }
            if (!n.barStyle.isEmpty()) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bst=").append(n.barStyle);
            }
            if (n.barSegments != 10) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bseg=").append(n.barSegments);
            }
            if (n.barThickness > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bth=").append(n.barThickness);
            }
            if ((n.barColor2 >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bc2=").append(Integer.toHexString(n.barColor2));
            }
            if ((n.barBorder >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bbrd=").append(Integer.toHexString(n.barBorder));
            }
            if (n.barBorderW != 1) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bbw=").append(n.barBorderW);
            }
            if (n.barRadius >= 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("brad=").append(n.barRadius);
            }
            if ((n.barTrailColor >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("btrc=").append(Integer.toHexString(n.barTrailColor));
            }
            if (n.barShimmer) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bsh=1");
            }
            if (n.barStripes) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bstr=1");
            }
            if (n.barPulseLow) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bpl=1");
            }
            if (n.barGlow) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("bgl=1");
            }
        }
        if ("button".equals(n.kind) && !n.widgetStyle.isEmpty()) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("btnst=").append(n.widgetStyle);
        }
        if ("input".equals(n.kind)) {
            if (!n.widgetStyle.isEmpty()) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("ist=").append(n.widgetStyle);
            }
            if ((n.focusColor >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("ifc=").append(Integer.toHexString(n.focusColor));
            }
            if (n.inputAutofocus) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("af=1");
            }
        }
        if ("slider".equals(n.kind)) {
            if (!n.widgetStyle.isEmpty()) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("sst=").append(n.widgetStyle);
            }
            if (!n.sliderShowValue) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("shv=0");
            }
            if ((n.knobColor >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("skc=").append(Integer.toHexString(n.knobColor));
            }
            if ((n.trackColor >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("stc=").append(Integer.toHexString(n.trackColor));
            }
        }
        if ("toggle".equals(n.kind)) {
            if (!n.widgetStyle.isEmpty()) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("tst=").append(n.widgetStyle);
            }
            if ((n.knobColor >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("skc=").append(Integer.toHexString(n.knobColor));
            }
            if ((n.trackColor >>> 24) > 0) {
                if (!extra.isEmpty()) extra.append(';');
                extra.append("stc=").append(Integer.toHexString(n.trackColor));
            }
        }
        if ("text".equals(n.kind) && n.marqueeSpeed > 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("mq").append(n.marqueeSpeed);
        }
        if ("nanovg".equals(n.design)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("dsn=nanovg");
        }
        if (!n.font.isEmpty() && !"default".equalsIgnoreCase(n.font)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("fnt=").append(n.font.strip().replace(';', '_'));
        }
        if (n.hAlign != ScreenMeta.ALIGN_AUTO) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ha=").append(n.hAlign == ScreenMeta.ALIGN_LEFT ? "l" : (n.hAlign == ScreenMeta.ALIGN_CENTER ? "c" : "r"));
        }
        if (n.vAlign != ScreenMeta.VALIGN_AUTO) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("va=").append(n.vAlign == ScreenMeta.VALIGN_TOP ? "t" : (n.vAlign == ScreenMeta.VALIGN_MIDDLE ? "m" : "b"));
        }
        if (n.wrapWidth > 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ww=").append(n.wrapWidth);
        }
        if (n.fontSize > 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("fsz=").append(n.fontSize);
        }
        if (!n.hoverAnim.isEmpty() && !"none".equalsIgnoreCase(n.hoverAnim)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ha_a=").append(n.hoverAnim.strip());
        }
        if (!n.enterAnim.isEmpty() && !"none".equalsIgnoreCase(n.enterAnim)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("en_a=").append(n.enterAnim.strip());
        }
        if (!n.idleAnim.isEmpty() && !"none".equalsIgnoreCase(n.idleAnim)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("id_a=").append(n.idleAnim.strip());
        }
        if ("list".equals(n.kind) && !n.listAnim.isEmpty() && !"none".equalsIgnoreCase(n.listAnim)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ls_a=").append(n.listAnim.strip());
        }
        if (!n.exitAnim.isEmpty() && !"none".equalsIgnoreCase(n.exitAnim)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ex_a=").append(n.exitAnim.strip());
        }
        if (n.animInMs != UiAnimEngine.DEFAULT_IN_MS) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ai=").append(n.animInMs);
        }
        if (n.animOutMs != UiAnimEngine.DEFAULT_OUT_MS) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ao=").append(n.animOutMs);
        }
        if (n.animHoverMs != UiAnimEngine.DEFAULT_HOVER_MS) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ah=").append(n.animHoverMs);
        }
        if (n.animDelayMs != 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ad=").append(n.animDelayMs);
        }
        if (!n.animAfter.isEmpty() && !"none".equalsIgnoreCase(n.animAfter)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("af=").append(n.animAfter.strip().replace(';', '_'));
        }
        if (n.animStayMs > 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("sty=").append(n.animStayMs);
        }
        if (n.animStaggerMs > 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("stg=").append(n.animStaggerMs);
        }
        if (Math.abs(n.animAmp - 1.0f) >= 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("aa=").append(String.format(Locale.ROOT, "%.2f", n.animAmp));
        }
        if (n.hoverAmp > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("haa=").append(String.format(Locale.ROOT, "%.2f", n.hoverAmp));
        }
        if (n.enterAmp > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ena=").append(String.format(Locale.ROOT, "%.2f", n.enterAmp));
        }
        if (n.exitAmp > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("exa=").append(String.format(Locale.ROOT, "%.2f", n.exitAmp));
        }
        if (n.idleAmp > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ida=").append(String.format(Locale.ROOT, "%.2f", n.idleAmp));
        }
        if (n.textAmp > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("txa=").append(String.format(Locale.ROOT, "%.2f", n.textAmp));
        }
        if (n.listAmp > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("lsa=").append(String.format(Locale.ROOT, "%.2f", n.listAmp));
        }
        if (Math.abs(n.animSpeed - 1.0f) >= 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("asp=").append(String.format(Locale.ROOT, "%.2f", n.animSpeed));
        }
        if (n.hoverSpeed > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("hsp=").append(String.format(Locale.ROOT, "%.2f", n.hoverSpeed));
        }
        if (n.idleSpeed > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("isp=").append(String.format(Locale.ROOT, "%.2f", n.idleSpeed));
        }
        if (n.listSpeed > 0.01f) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("lsp=").append(String.format(Locale.ROOT, "%.2f", n.listSpeed));
        }
        if (n.hoverDelayMs >= 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("hdly=").append(n.hoverDelayMs);
        }
        if (n.exitDelayMs >= 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("xdly=").append(n.exitDelayMs);
        }
        if (n.idleDelayMs >= 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("idly=").append(n.idleDelayMs);
        }
        if (n.textDelayMs >= 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("tdly=").append(n.textDelayMs);
        }
        if (n.listDelayMs >= 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ldly=").append(n.listDelayMs);
        }
        if (n.animColor != 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ac=").append(String.format(Locale.ROOT, "%08X", n.animColor));
        }
        if (!n.animEase.isEmpty() && !"ease_out".equalsIgnoreCase(n.animEase)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ae=").append(n.animEase.strip());
        }
        if (!n.textAnim.isEmpty() && !"none".equalsIgnoreCase(n.textAnim)) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("tx_a=").append(n.textAnim.strip());
            if (Math.abs(n.textSpeed - 1.0f) >= 0.01f) {
                extra.append(";tx_sp=").append(String.format(Locale.ROOT, "%.2f", n.textSpeed));
            }
            if (n.textLoop) {
                extra.append(";tx_lp=1");
            }
        }
        String packed = ScreenMeta.pack(n.id, n.keepOpen, n.hotkey, false, colorize(n.tooltip), extra.toString(), n.runAction);
        return switch (n.kind) {
            case "box" -> {
                String spec = "box:" + (n.boxGrad == 0 ? "0" : Integer.toHexString(n.boxGrad))
                        + ":" + (n.boxBorder == 0 ? "0" : Integer.toHexString(n.boxBorder))
                        + ":" + (n.boxHoriz ? "h" : "v") + ":" + n.boxBorderW
                        + ":" + n.boxRadius + ":" + (n.shadow ? "1" : "0") + ":" + (n.boxBlur ? "1" : "0");
                yield new ImageElement(layout, spec, 0, 0, packed);
            }
            case "text" -> new TextElement(layout, colorize(previewUiText(n.text, null, null, collectStudioAttributes())), n.shadow, packed);
            case "button" -> new ButtonElement(layout, colorize(n.text), packed);
            case "image" -> new ImageElement(layout, n.text, n.texW, n.texH, packed);
            case "bar" -> {
                Map<String, com.scriptcraft.script.parser.AttributeDefinition> sAttrs = collectStudioAttributes();
                String[] pv = previewBarValues(n.barValue, n.barMax, sAttrs);
                String pvText = previewUiText(n.text, pv[0], pv[1], sAttrs);
                yield new BarElement(layout, ScreenMeta.packBarId(n.id, false, colorize(n.tooltip), extra.toString()),
                        pv[0], pv[1],
                        n.barDir == null ? BarDirection.LEFT_TO_RIGHT : n.barDir,
                        n.barBgColor, n.barFillTex, n.barBgTex, n.texW, n.texH, colorize(pvText), n.shadow);
            }
            case "slot" -> new SlotElement(layout, n.slotContent,
                    n.slotContent == SlotElement.Content.TEXT
                            ? colorize(previewUiText(n.text, null, null, collectStudioAttributes()))
                            : n.text,
                    n.slotCount, n.slotFrame, packed);
            case "hotbar" -> {
                String spec = "__box__:" + Integer.toUnsignedString(0x88111827, 16)
                        + ":0:" + Integer.toUnsignedString(n.color | 0xFF000000, 16)
                        + ":v:1:4:0:0";
                yield new ImageElement(layout, spec, 0, 0, packed);
            }
            case "input" -> new InputElement(layout, colorize(n.inputValue), colorize(n.placeholder), n.maxLength, packed);
            case "slider" -> new SliderElement(layout, colorize(n.text), n.sliderMin, n.sliderMax, n.sliderVal, n.sliderStep, packed);
            case "toggle" -> new ToggleElement(layout, colorize(n.text), n.toggleChecked, packed);
            case "entity", "player" -> {
                boolean isPl = "player".equals(n.kind);
                String previewTarget = n.text;
                if (previewTarget != null && previewTarget.contains("%player%")) {
                    String selfName = Minecraft.getInstance().player != null
                            ? Minecraft.getInstance().player.getGameProfile().getName() : "self";
                    previewTarget = previewTarget.replace("%player%", selfName);
                }
                String previewSkin = n.entSkin;
                if (previewSkin != null && previewSkin.contains("%player%")) {
                    String selfName = Minecraft.getInstance().player != null
                            ? Minecraft.getInstance().player.getGameProfile().getName() : "self";
                    previewSkin = previewSkin.replace("%player%", selfName);
                }
                StringBuilder eq = new StringBuilder();
                appendEquip(eq, "mainhand", n.entWeapon);
                appendEquip(eq, "offhand", n.entOffhand);
                appendEquip(eq, "head", n.entHelmet);
                appendEquip(eq, "chest", n.entChestplate);
                appendEquip(eq, "legs", n.entLeggings);
                appendEquip(eq, "feet", n.entBoots);
                yield new EntityElement(layout, isPl, previewTarget == null ? "" : previewTarget,
                        previewSkin == null ? "" : previewSkin, n.entModelStyle, n.entOverlay,
                        (float) n.entScale, (float) n.entYaw, (float) n.entPitch, (float) n.entRoll,
                        (float) n.entSpinSpeed, n.entLookMode, n.entLookX, n.entLookY,
                        n.entClip, n.entBaby, n.entSneaking, n.entWalk, n.entNametag,
                        n.entNbt, eq.toString(), packed);
            }
            case "camera", "mirror" -> {
                boolean isMir = "mirror".equals(n.kind);
                int rw = 256, rh = isMir ? 256 : 160;
                if (n.camRes != null) {
                    Matcher m = SIZE_PAT.matcher(n.camRes.strip());
                    if (m.matches()) {
                        rw = Math.max(64, Math.min(1024, Integer.parseInt(m.group(1))));
                        rh = Math.max(64, Math.min(1024, Integer.parseInt(m.group(2))));
                    }
                }
                String src = "";
                double cx = 0, cy = isMir ? 0 : 70, cz = 0;
                boolean hasAng = !isMir || n.camHasAngles;
                if (isMir && "offset".equals(n.camMirrorMode)) {
                    src = com.scriptcraft.screen.CameraElement.MIRROR_OFFSET_SRC;
                    String[] p = (n.camOffset == null ? "0 0 0" : n.camOffset.strip()).split("\\s+");
                    if (p.length >= 3) {
                        cx = parseDoubleSafe(p[0], 0);
                        cy = parseDoubleSafe(p[1], 0);
                        cz = parseDoubleSafe(p[2], 0);
                    }
                } else if (!isMir || "pos".equals(n.camMirrorMode)) {
                    String cf = n.camFrom == null ? "" : n.camFrom.strip();
                    String[] p = cf.split("\\s+");
                    if (p.length >= 3 && isNumericCoordToken(p[0]) && isNumericCoordToken(p[1]) && isNumericCoordToken(p[2])) {
                        cx = parseDoubleSafe(p[0], 0);
                        cy = parseDoubleSafe(p[1], 70);
                        cz = parseDoubleSafe(p[2], 0);
                        if (isMir) src = com.scriptcraft.screen.CameraElement.MIRROR_POS_SRC;
                    } else if (!cf.isEmpty()) {
                        String normSrc = cf.replace("\"", "").replaceFirst("(?i)^(npc|player|entity)\\s+", "$1:");
                        src = isMir ? (com.scriptcraft.screen.CameraElement.MIRROR_ENT_PREFIX + normSrc) : normSrc;
                    }
                }
                boolean hasLookCoords = false;
                double lx = 0, ly = 0, lz = 0;
                String lookTgt = "";
                if (n.camLookAt != null && !n.camLookAt.isBlank()) {
                    String lk = n.camLookAt.strip();
                    String[] lp = lk.split("\\s+");
                    if (lp.length >= 3 && isNumericCoordToken(lp[0]) && isNumericCoordToken(lp[1]) && isNumericCoordToken(lp[2])) {
                        hasLookCoords = true;
                        lx = parseDoubleSafe(lp[0], 0);
                        ly = parseDoubleSafe(lp[1], 0);
                        lz = parseDoubleSafe(lp[2], 0);
                    } else {
                        lookTgt = lk.replace("\"", "").replaceFirst("(?i)^(npc|player|entity)\\s+", "$1:");
                    }
                }
                String filt = (n.camFilter == null || n.camFilter.isBlank()) ? "none" : n.camFilter.strip().toLowerCase(Locale.ROOT);
                String lbl = (n.camLabel != null && !n.camLabel.isBlank()) ? n.camLabel : "";
                yield new com.scriptcraft.screen.CameraElement(
                        layout,
                        isMir ? com.scriptcraft.screen.CameraElement.MODE_MIRROR : com.scriptcraft.screen.CameraElement.MODE_CAMERA,
                        src, cx, cy, cz,
                        (float) n.camYaw, (float) n.camPitch, hasAng,
                        hasLookCoords, lx, ly, lz, lookTgt,
                        (float) n.camFov, Math.max(1, Math.min(60, n.camFps)), rw, rh, filt, (float) n.camMaxDist, lbl, packed);
            }
            case "list" -> {
                String pHdr = ScreenMeta.pack(n.id, false, n.listNoScrollbar ? "noslider" : "", false,
                        colorize(n.tooltip), extra.toString(), colorize(n.listHeader));
                List<ListElement.Row> pvRows = new ArrayList<>();
                if (!n.listFrom.isEmpty()) {
                    ListRowNode tpl = n.listRows.isEmpty() ? null : n.listRows.get(0);
                    if (tpl != null) {
                        pvRows.add(tpl.toPreviewRow("1", "100"));
                        pvRows.add(tpl.toPreviewRow("2", "250"));
                    } else {
                        pvRows.add(new ListElement.Row(colorize("&fЭлемент 1 &7x100"), ""));
                        pvRows.add(new ListElement.Row(colorize("&fЭлемент 2 &7x250"), ""));
                    }
                } else {
                    for (ListRowNode rn : n.listRows) {
                        pvRows.add(rn.toPreviewRow(null, null));
                    }
                }
                yield new ListElement(layout, pHdr, n.listHoriz, n.listSelect, n.scriptDisabled,
                        n.listRowHeight, n.listSpacing, (float) n.listScale, n.listAlign,
                        n.listBgColor, n.listBorderColor, colorize(n.listEmptyText), n.listColumns, pvRows);
            }
            default -> new TextElement(layout, colorize(n.rawUnparsedLine == null ? "?" : n.rawUnparsedLine), true, packed);
        };
    }

    private static void appendEquip(StringBuilder sb, String key, String val) {
        if (val != null && !val.isBlank()) {
            if (!sb.isEmpty()) sb.append(';');
            sb.append(key).append('=').append(val.strip());
        }
    }

    private static final Pattern PREVIEW_ATTR_REF = Pattern.compile(
            "(?i)\\b(?:(?:max|maximum|min|minimum)\\s+(?:of\\s+)?)?attribute(?:_(?:max|min)|-(?:max|min))?\\s+(?:\"([^\"]+)\"|([a-z0-9_.:-]+))");
    private static final Pattern PREVIEW_PERCENT_TOKEN = Pattern.compile("%([^%\\r\\n]+)%");

    private static String formatBarFieldForScript(String raw) {
        if (raw == null || raw.isBlank()) return "0";
        String s = raw.strip();
        if (s.contains("%") && (s.contains(" ") || s.contains("\""))) {
            return "\"" + escapeQuotes(s) + "\"";
        }
        return s;
    }

    private static Map<String, com.scriptcraft.script.parser.AttributeDefinition> collectStudioAttributes() {
        Map<String, com.scriptcraft.script.parser.AttributeDefinition> out = new LinkedHashMap<>();
        try {
            out.putAll(com.scriptcraft.script.ScriptLoader.getProgram().attributes());
        } catch (Throwable ignored) {
        }
        try {
            for (ScriptDocument d : StudioSession.docs.values()) {
                if (d == null || !d.loaded || d.isImage) continue;
                scanAttributesFromLines(d.lines, out);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void scanAttributesFromLines(List<String> lines,
                                                Map<String, com.scriptcraft.script.parser.AttributeDefinition> out) {
        if (lines == null || lines.isEmpty()) return;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            if (raw == null) continue;
            String trimmed = raw.strip();
            String low = trimmed.toLowerCase(Locale.ROOT);
            if (!low.startsWith("define attribute ") || !low.endsWith(":")) continue;
            String id = low.substring(17, low.length() - 1).strip();
            if (id.isEmpty()) continue;
            Map<String, String> props = new LinkedHashMap<>();
            for (int j = i + 1; j < lines.size(); j++) {
                String child = lines.get(j);
                if (child == null) break;
                String ct = child.strip();
                if (ct.isEmpty() || ct.startsWith("#")) continue;
                if (!child.startsWith("\t") && !child.startsWith("  ")) break;
                String[] pair = ct.split(":", 2);
                if (pair.length == 2) {
                    String k = pair[0].strip().toLowerCase(Locale.ROOT);
                    String v = pair[1].strip().toLowerCase(Locale.ROOT);
                    if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
                        v = v.substring(1, v.length() - 1);
                    }
                    if (com.scriptcraft.script.parser.AttributeDefinition.KEYS.contains(k)) {
                        props.putIfAbsent(k, v);
                    }
                }
            }
            try {
                out.put(id, com.scriptcraft.script.parser.AttributeDefinition.parse(id, props));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    @Nullable
    private static com.scriptcraft.script.parser.AttributeDefinition lookupPreviewAttr(
            @Nullable String expr, Map<String, com.scriptcraft.script.parser.AttributeDefinition> attrs) {
        if (expr == null || expr.isBlank() || attrs == null || attrs.isEmpty()) return null;
        Matcher m = PREVIEW_ATTR_REF.matcher(expr);
        if (!m.find()) return null;
        String id = (m.group(1) != null ? m.group(1) : m.group(2));
        if (id == null || id.isBlank()) return null;
        String clean = id.strip().toLowerCase(Locale.ROOT);
        var exact = attrs.get(clean);
        if (exact != null) return exact;
        String scPrefix = com.scriptcraft.ScriptCraft.MODID + ":";
        if (clean.startsWith(scPrefix)) {
            return attrs.get(clean.substring(scPrefix.length()));
        }
        return attrs.get(scPrefix + clean);
    }

    @Nullable
    private static Double tryParseFiniteDouble(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            double d = Double.parseDouble(raw.strip());
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String fmtPreviewNum(double d) {
        double r = Math.round(d * 10.0) / 10.0;
        if (r == Math.rint(r)) return Long.toString((long) r);
        return String.format(Locale.ROOT, "%.1f", r);
    }

    private static double previewAttrCurrent(com.scriptcraft.script.parser.AttributeDefinition def) {
        if (def.initial() > def.min() + 1e-6 && def.initial() < def.max() - 1e-6) {
            return def.initial();
        }
        return def.min() + (def.max() - def.min()) * 0.75;
    }

    private static double previewMaxForSource(String source) {
        return switch (source.toLowerCase(Locale.ROOT)) {
            case "max_health", "health", "food", "saturation", "armor", "absorption" -> 20.0;
            case "max_air", "air" -> 300.0;
            case "xp" -> 1.0;
            default -> 100.0;
        };
    }

    /** Вычисляет согласованную пару [previewVal, previewMax] для превью полосы в Студии. */
    public static String[] previewBarValues(@Nullable String rawVal, @Nullable String rawMax,
                                            @Nullable Map<String, com.scriptcraft.script.parser.AttributeDefinition> attrs) {
        String vStr = rawVal == null ? "" : rawVal.strip();
        String mStr = rawMax == null ? "" : rawMax.strip();
        boolean vSrc = BarElement.isSource(vStr);
        boolean mSrc = BarElement.isSource(mStr);
        Double vNum = vSrc ? null : tryParseFiniteDouble(vStr);
        Double mNum = mSrc ? null : tryParseFiniteDouble(mStr);

        var attrDef = lookupPreviewAttr(vStr, attrs);
        if (attrDef == null) {
            attrDef = lookupPreviewAttr(mStr, attrs);
        }

        if (vSrc) {
            String pvVal = vStr.toLowerCase(Locale.ROOT);
            String pvMax;
            if (mNum != null) pvMax = fmtPreviewNum(mNum);
            else if (mSrc) pvMax = mStr.toLowerCase(Locale.ROOT);
            else if (attrDef != null) pvMax = fmtPreviewNum(attrDef.max());
            else pvMax = BarElement.defaultMax(pvVal);
            return new String[]{pvVal, pvMax};
        }

        if (vNum != null) {
            String pvVal = fmtPreviewNum(vNum);
            String pvMax;
            if (mNum != null) pvMax = fmtPreviewNum(mNum);
            else if (mSrc) pvMax = mStr.toLowerCase(Locale.ROOT);
            else if (attrDef != null) pvMax = fmtPreviewNum(attrDef.max());
            else pvMax = fmtPreviewNum(Math.max(100.0, Math.ceil(Math.max(1.0, vNum) / 0.75)));
            return new String[]{pvVal, pvMax};
        }

        // rawVal — выражение (например attribute "armor" of player или {mana::%player%})
        double effMax;
        String pvMax;
        if (mNum != null && mNum > 0) {
            effMax = mNum;
            pvMax = fmtPreviewNum(effMax);
        } else if (mSrc) {
            pvMax = mStr.toLowerCase(Locale.ROOT);
            effMax = previewMaxForSource(pvMax);
        } else if (attrDef != null) {
            effMax = attrDef.max();
            pvMax = fmtPreviewNum(effMax);
        } else {
            effMax = 100.0;
            pvMax = "100";
        }

        double effVal = (attrDef != null && mNum == null && !mSrc)
                ? previewAttrCurrent(attrDef)
                : effMax * 0.75;
        return new String[]{fmtPreviewNum(effVal), pvMax};
    }

    /** Подставляет аккуратные значения-примеры вместо %attribute ...% (и %{var}% в полосах) для превью в Студии. */
    public static String previewUiText(@Nullable String rawText, @Nullable String barValPreview,
                                       @Nullable String barMaxPreview,
                                       @Nullable Map<String, com.scriptcraft.script.parser.AttributeDefinition> attrs) {
        if (rawText == null || rawText.isEmpty() || rawText.indexOf('%') < 0) {
            return rawText == null ? "" : rawText;
        }
        Matcher m = PREVIEW_PERCENT_TOKEN.matcher(rawText);
        StringBuffer sb = new StringBuffer(rawText.length());
        while (m.find()) {
            String inner = m.group(1).strip();
            String replacement = null;
            if (PREVIEW_ATTR_REF.matcher(inner).find()) {
                String low = inner.toLowerCase(Locale.ROOT);
                var def = lookupPreviewAttr(inner, attrs);
                boolean isMax = low.contains("attribute_max") || low.contains("attribute-max")
                        || low.startsWith("max ") || low.startsWith("maximum ")
                        || low.matches(".*\\bmax\\s+of\\b.*") || low.matches(".*\\bmaximum\\s+of\\b.*");
                boolean isMin = !isMax && (low.contains("attribute_min") || low.contains("attribute-min")
                        || low.startsWith("min ") || low.startsWith("minimum ")
                        || low.matches(".*\\bmin\\s+of\\b.*") || low.matches(".*\\bminimum\\s+of\\b.*"));
                if (isMax) {
                    replacement = def != null ? fmtPreviewNum(def.max())
                            : (barMaxPreview != null && !BarElement.isSource(barMaxPreview) ? barMaxPreview : "100");
                } else if (isMin) {
                    replacement = def != null ? fmtPreviewNum(def.min()) : "0";
                } else {
                    replacement = def != null ? fmtPreviewNum(previewAttrCurrent(def))
                            : (barValPreview != null && !BarElement.isSource(barValPreview) ? barValPreview : "75");
                }
            } else if (barValPreview != null && inner.startsWith("{") && inner.endsWith("}")) {
                replacement = BarElement.isSource(barValPreview) ? "75" : barValPreview;
            }
            if (replacement != null) {
                m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Вычисляет реальный прямоугольник элемента на виртуальном экране virtualW × virtualH. */
    private static int[] nodeBounds(Font font, GuiNode n, int sw, int sh) {
        if (n.boxFullscreen) {
            return new int[]{0, 0, Math.max(4, sw), Math.max(4, sh)};
        }
        int ew = n.w;
        int eh = n.h;
        if ("text".equals(n.kind)) {
            String s = colorize(previewUiText(n.text, null, null, collectStudioAttributes()));
            List<String> lines = NanoVgEngine.wrapLines(font, n.font, n.fontSize, s, n.wrapWidth);
            int lh = NanoVgEngine.lineHeight(font, n.font, n.fontSize);
            int maxW = 8;
            for (String ln : lines) {
                maxW = Math.max(maxW, NanoVgEngine.measureWidth(font, n.font, n.fontSize, ln));
            }
            int contentH = Math.max(lh, lines.size() * (lh + 2) - 2);
            ew = n.w > 0 ? n.w : (n.wrapWidth > 0 ? Math.max(n.wrapWidth, maxW) : maxW);
            eh = n.h > 0 ? n.h : contentH;
        } else {
            if (ew <= 0) ew = "slot".equals(n.kind) ? 18 : ("bar".equals(n.kind) ? 80 : 100);
            if (eh <= 0) eh = "slot".equals(n.kind) ? 18 : ("bar".equals(n.kind) ? 8 : 20);
        }
        int rx = n.anchor.resolveX(sw, ew, n.x);
        int ry = n.anchor.resolveY(sh, eh, n.y);
        return new int[]{rx, ry, Math.max(4, ew), Math.max(4, eh)};
    }

    // =========================================================================
    // 4. ОТРИСОВКА ХОЛСТА И ПЕРЕМЕЩАЕМЫХ ПАНЕЛЕЙ
    // =========================================================================

    public static void render(GuiGraphics g, Font font, ScriptDocument doc,
                              int x, int y, int w, int h,
                              int mcScreenW, int mcScreenH, int mx, int my) {
        ensureSynced(doc);
        viewX = x;
        viewY = y;
        viewW = w;
        viewH = h;
        ParsedScreenBlock curScrForDims = activeScreen();
        if (curScrForDims != null && curScrForDims.isWorldScreen) {
            virtualW = Math.max(64, curScrForDims.worldResW);
            virtualH = Math.max(64, curScrForDims.worldResH);
        } else {
            virtualW = Math.max(320, mcScreenW);
            virtualH = Math.max(200, mcScreenH);
        }
        hoverTip = null;
        topHits.clear();
        dropdownHits.clear();
        paletteHits.clear();
        layerBtnHits.clear();
        layerRowHits.clear();
        inspectorHits.clear();

        int canvasAreaY = y + TOP_BAR_H;
        int canvasAreaH = Math.max(40, h - TOP_BAR_H);

        // Инициализация масштаба холста и позиций плавающих доков
        float fitScale = Math.min((w - 24f) / virtualW, (canvasAreaH - 20f) / virtualH);
        fitScale = Math.max(0.35f, Math.min(1.0f, fitScale));
        if (!zoomInitialized) {
            canvasZoom = 1.0f;
            panX = 0f;
            panY = 0f;
            zoomInitialized = true;
        }
        effScale = fitScale * canvasZoom;
        stageW = Math.round(virtualW * effScale);
        stageH = Math.round(virtualH * effScale);
        stageX = x + Math.round((w - stageW) / 2f + panX);
        stageY = canvasAreaY + Math.round((canvasAreaH - stageH) / 2f + panY);

        layoutDocks(x, canvasAreaY, w, canvasAreaH);

        // 1. Фон холста
        g.fill(x, canvasAreaY, x + w, y + h, BG_DARK);
        g.enableScissor(x + 1, canvasAreaY, x + w - 1, y + h - 1);

        // Тень и подложка виртуального экрана Minecraft
        g.fill(stageX + 4, stageY + 4, stageX + stageW + 4, stageY + stageH + 4, 0x77000000);
        g.fillGradient(stageX, stageY, stageX + stageW, stageY + stageH, 0xFF101520, 0xFF0C1018);

        // Сетка на виртуальном экране
        if (gridSize > 0) {
            int stepPx = Math.max(4, Math.round(gridSize * 2 * effScale));
            int gridCol = 0x16FFFFFF;
            for (int gx = stageX + stepPx; gx < stageX + stageW; gx += stepPx) {
                g.fill(gx, stageY, gx + 1, stageY + stageH, gridCol);
            }
            for (int gy = stageY + stepPx; gy < stageY + stageH; gy += stepPx) {
                g.fill(stageX, gy, stageX + stageW, gy + 1, gridCol);
            }
        }
        // Оси центра экрана (Anchor guides)
        if (showAnchorGuides) {
            int cx = stageX + stageW / 2;
            int cy = stageY + stageH / 2;
            g.fill(cx, stageY, cx + 1, stageY + stageH, 0x3338BDF8);
            g.fill(stageX, cy, stageX + stageW, cy + 1, 0x3338BDF8);
        }
        border(g, stageX - 1, stageY - 1, stageW + 2, stageH + 2, 0xFF334155);

        // 2. Рендер всех элементов текущего экрана 1-в-1 в виртуальных координатах virtualW × virtualH
        ParsedScreenBlock scr = activeScreen();
        int vmx = Math.round((mx - stageX) / effScale);
        int vmy = Math.round((my - stageY) / effScale);

        if (scr != null) {
            g.pose().pushPose();
            g.pose().translate(stageX, stageY, 0f);
            g.pose().scale(effScale, effScale, 1f);

            // 1:1 предпросмотр ванильного меню Minecraft позади элементов (для точного позиционирования оверлеев и замен)
            if (!scr.isWorldScreen && !scr.vanillaReplace.isEmpty() && showVanillaBackdrop) {
                renderVanillaMenuPreview(g, font, scr.vanillaReplace, virtualW, virtualH, scr.vanillaOverlayMode);
            }

            // Предпросмотр общей анимации всего экрана целиком (Появление / Цикл / Закрытие)
            boolean hasScrAnim = (scr.enterAnim != null && !scr.enterAnim.isEmpty())
                    || (scr.idleAnim != null && !scr.idleAnim.isEmpty())
                    || (scr.exitAnim != null && !scr.exitAnim.isEmpty());
            long scrNowMs = System.currentTimeMillis();
            long scrNowNs = System.nanoTime();
            boolean scrExiting = scrAnimExitTestStartMs > 0L;
            long scrExitElapsed = scrExiting ? Math.max(0L, scrNowMs - scrAnimExitTestStartMs) : 0L;
            if (scrExiting && scrExitElapsed >= scrAnimExitTestDurMs + 180L) {
                scrAnimExitTestStartMs = 0L;
                scrExiting = false;
                scrExitElapsed = 0L;
            }
            UiAnimEngine.Transform scrRootTr = UiAnimEngine.Transform.IDENTITY;
            if (hasScrAnim) {
                String scrRootKey = "stu_scr:" + activeScreenIdx + ":" + scr.title;
                UiAnimEngine.AnimConfig scrCfg = new UiAnimEngine.AnimConfig(
                        "", scr.enterAnim, scr.exitAnim, scr.idleAnim,
                        scr.animInMs, scr.animOutMs, 130, 0, scr.animAmp, scr.animEase);
                scrRootTr = UiAnimEngine.compute(scrRootKey, scrCfg, false, scrExiting, scrExitElapsed, scrNowMs, scrNowNs);
            }
            if (scrRootTr.hasMatrix()) {
                UiAnimEngine.applyMatrix(g, scrRootTr, virtualW * 0.5f, virtualH * 0.5f);
            }
            boolean pushedScrAlpha = scrRootTr.alpha() < 0.995f;
            if (pushedScrAlpha) {
                ElementRenderer.setAlphaMultiplier(scrRootTr.alpha());
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, scrRootTr.alpha());
            }

            List<Integer> drawOrder = getSortedDrawOrder(scr);
            float z = 0f;
            if (scrRootTr.alpha() > 0.005f) {
                UiAnimEngine.setActiveScope("stu:" + activeScreenIdx);
                try {
                for (int idx : drawOrder) {
                    GuiNode node = scr.nodes.get(idx);
                    if (!node.editorVisible) continue;
                    if (node.scriptHidden && !showScriptHidden && idx != selectedNodeIdx) continue;
                    if (layerFilter != null && node.layer != layerFilter && idx != selectedNodeIdx) continue;

                    try {
                        ScreenElement el = toPreviewElement(node);
                        g.pose().pushPose();
                        g.pose().translate(0f, 0f, z);
                        try {
                            renderPreviewElement(g, font, node, el, idx, virtualW, virtualH, vmx, vmy);
                            g.flush();
                        } finally {
                            g.pose().popPose();
                        }
                        float zStep = ElementRenderer.drawsItem(el) ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP;
                        z = Math.min(z + zStep, ElementRenderer.MAX_Z);
                    } catch (Throwable elErr) {
                        ElementRenderer.setAlphaMultiplier(1f);
                        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                        int[] eb = nodeBounds(font, node, virtualW, virtualH);
                        g.fill(eb[0], eb[1], eb[0] + Math.max(12, eb[2]), eb[1] + Math.max(10, eb[3]), 0x88EF4444);
                        border(g, eb[0], eb[1], Math.max(12, eb[2]), Math.max(10, eb[3]), 0xFFFCA5A5);
                    }
                }
                } finally {
                    UiAnimEngine.clearActiveScope();
                }
            }
            if (pushedScrAlpha) {
                ElementRenderer.setAlphaMultiplier(1f);
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            }

            // Рамка выделенного элемента + 8 маркеров ресайза + линия к точке привязки Anchor
            GuiNode sel = selectedNode();
            if (sel != null && sel.editorVisible) {
                g.pose().pushPose();
                g.pose().translate(0f, 0f, z + 20f);
                int[] b = nodeBounds(font, sel, virtualW, virtualH);
                int bx = b[0], by = b[1], bw = b[2], bh = b[3];

                // Если у элемента есть hover_circle — показываем его пунктирный радиус
                if (sel.hoverCircle > 0) {
                    drawPreviewCircle(g, bx + bw / 2, by + bh / 2, sel.hoverCircle, sel.hoverCircleColor);
                }

                // Если у 3D-сущности/игрока выбран режим взгляда в точку (look at X Y) — рисуем прицел точки взгляда
                if (("entity".equals(sel.kind) || "player".equals(sel.kind)) && sel.entLookMode == EntityElement.LookMode.POINT) {
                    int lpx = virtualW / 2 + sel.entLookX;
                    int lpy = virtualH / 2 + sel.entLookY;
                    g.fill(lpx - 5, lpy, lpx + 6, lpy + 1, ACCENT);
                    g.fill(lpx, lpy - 5, lpx + 1, lpy + 6, ACCENT);
                    border(g, lpx - 3, lpy - 3, 7, 7, ACCENT);
                }

                // Линия от точки Anchor к элементу
                int ancX = sel.anchor.resolveX(virtualW, 0, 0);
                int ancY = sel.anchor.resolveY(virtualH, 0, 0);
                g.fill(ancX - 2, ancY - 2, ancX + 3, ancY + 3, GOLD);

                // Контур выделения
                int selCol = sel.editorLocked ? RED : GOLD;
                border(g, bx - 1, by - 1, bw + 2, bh + 2, selCol);

                // 8 маркеров изменения размера (если слой не заблокирован)
                if (!sel.editorLocked) {
                    drawHandle(g, bx - 2, by - 2);
                    drawHandle(g, bx + bw / 2 - 2, by - 2);
                    drawHandle(g, bx + bw - 2, by - 2);
                    drawHandle(g, bx + bw - 2, by + bh / 2 - 2);
                    drawHandle(g, bx + bw - 2, by + bh - 2);
                    drawHandle(g, bx + bw / 2 - 2, by + bh - 2);
                    drawHandle(g, bx - 2, by + bh - 2);
                    drawHandle(g, bx - 2, by + bh / 2 - 2);
                }

                // Бейдж координат и размера над выделенным элементом
                String badge = (sel.id.isEmpty() ? sel.kind : "#" + sel.id)
                        + " (" + sel.x + ", " + sel.y + ") " + bw + "×" + bh + " L:" + sel.layer;
                int badgeW = font.width(badge) + 8;
                int badgeX = Math.max(2, Math.min(bx, virtualW - badgeW - 2));
                int badgeY = by - 14 >= 2 ? by - 14 : by + bh + 3;
                g.fill(badgeX, badgeY, badgeX + badgeW, badgeY + 12, 0xE6101724);
                border(g, badgeX, badgeY, badgeW, 12, selCol);
                g.drawString(font, badge, badgeX + 4, badgeY + 2, selCol, false);
                g.pose().popPose();
            }
            if (selectedNodes.size() > 1) {
                g.pose().pushPose();
                g.pose().translate(0f, 0f, z + 19f);
                for (int si : selectedNodes) {
                    if (si == selectedNodeIdx || si < 0 || si >= scr.nodes.size()) continue;
                    GuiNode sn = scr.nodes.get(si);
                    if (!sn.editorVisible) continue;
                    int[] sb = nodeBounds(font, sn, virtualW, virtualH);
                    border(g, sb[0] - 1, sb[1] - 1, sb[2] + 2, sb[3] + 2, sn.editorLocked ? RED : ACCENT);
                }
                g.pose().popPose();
            }
            if (dragMode == DragMode.MARQUEE) {
                int mx1 = Math.min(marqueeStartVX, marqueeCurVX);
                int my1 = Math.min(marqueeStartVY, marqueeCurVY);
                int mx2 = Math.max(marqueeStartVX, marqueeCurVX);
                int my2 = Math.max(marqueeStartVY, marqueeCurVY);
                g.pose().pushPose();
                g.pose().translate(0f, 0f, z + 30f);
                g.fill(mx1, my1, mx2, my2, 0x3338BDF8);
                border(g, mx1, my1, Math.max(1, mx2 - mx1), Math.max(1, my2 - my1), 0xFF38BDF8);
                g.pose().popPose();
            }

            // Совместное редактирование: рамки и бейджи других редакторов на их выбранных элементах
            if (doc != null && doc.live) {
                java.util.UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
                List<StudioLivePacket.Peer> peers = StudioSession.peers(doc.name);
                if (!peers.isEmpty()) {
                    g.pose().pushPose();
                    g.pose().translate(0f, 0f, z + 25f);
                    for (StudioLivePacket.Peer peer : peers) {
                        if (selfId != null && selfId.equals(peer.id())) continue;
                        GuiNode peerNode = findPeerNode(scr, peer.line());
                        if (peerNode == null || !peerNode.editorVisible) continue;
                        int pc = StudioScreen.peerColor(peer);
                        int[] pb = nodeBounds(font, peerNode, virtualW, virtualH);
                        int pbx = pb[0], pby = pb[1], pbw = pb[2], pbh = pb[3];
                        // Двойная цветная рамка вокруг элемента, который редактирует пир
                        border(g, pbx - 2, pby - 2, pbw + 4, pbh + 4, pc);
                        border(g, pbx - 1, pby - 1, pbw + 2, pbh + 2, pc);
                        String pTag = peer.name();
                        int pTagW = font.width(pTag) + 16;
                        int pTagX = Math.max(2, Math.min(pbx, virtualW - pTagW - 2));
                        int pTagY = pby - 15 >= 2 ? pby - 15 : pby + pbh + 4;
                        g.fill(pTagX, pTagY, pTagX + pTagW, pTagY + 12, 0xF0101724);
                        border(g, pTagX, pTagY, pTagW, 12, pc);
                        blitPeerHead(g, peer.id(), pTagX + 2, pTagY + 2, 8);
                        g.drawString(font, pTag, pTagX + 12, pTagY + 2, pc, false);
                    }
                    g.pose().popPose();
                }
            }
            g.pose().popPose();
        }

        // Инфо-бейдж разрешения холста внизу
        String resInfo = virtualW + "×" + virtualH + " px  ·  " + Math.round(canvasZoom * 100) + "%  ·  "
                + tr("Колесо: зум | ПКМ/СКМ: панорама | Tab: скрыть панели", "Wheel: zoom | RMB/MMB: pan | Tab: toggle panels");
        g.drawString(font, resInfo, x + 8, y + h - 12, 0x998A96AA, false);

        // 3. Плавающие панели инструментов (Палитра, Слои Photoshop, Инспектор) — сбрасываем depth-буфер, чтобы 3D-сущности/слоты/кнопки не просвечивали поверх окон
        g.flush();
        com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        g.pose().pushPose();
        g.pose().translate(0f, 0f, 500f);
        if (!allPanelsHiddenTab) {
            if (paletteDock.open) renderPaletteDock(g, font, mx, my);
            if (layersDock.open) renderLayersDock(g, font, doc, mx, my);
            if (inspectorDock.open) renderInspectorDock(g, font, mx, my);
        }

        g.disableScissor();

        // 4. Верхняя панель управления GUI-редактором + выпадающий список экранов
        renderTopBar(g, font, doc, x, y, w, mx, my);
        if (screenDropdownOpen && scr != null) {
            renderScreenDropdown(g, font, doc, x + 6, y + TOP_BAR_H + 1, mx, my);
        }
        GuiNode modalSel = selectedNode();
        if (rowModalOpen && (modalSel == null || !"list".equals(modalSel.kind) || modalSel.listRows.isEmpty())) {
            rowModalOpen = false;
        }
        if (rowModalOpen && modalSel != null) {
            renderRowStyleModal(g, font, modalSel, mx, my);
        }
        if (vanillaPickerOpen && scr != null && !scr.isWorldScreen) {
            renderVanillaPickerPopup(g, font, scr, mx, my);
        }
        if (colorPickerField != null && selectedNode() != null) {
            renderColorPickerPopup(g, font, selectedNode(), mx, my);
        }
        if (fontDropdownOpen && selectedNode() != null) {
            renderFontDropdown(g, font, selectedNode(), mx, my);
        }
        if (animDropdownCat != null && (animDropdownCat.startsWith("scr_") ? activeScreen() != null : selectedNode() != null)) {
            renderAnimDropdown(g, font, selectedNode(), mx, my);
        }
        if (expandedField != null) {
            renderExpandedEditor(g, font, mx, my);
        }

        // Тултип поверх всего
        if (focusedField != null && !acFieldItems.isEmpty() && acW > 0) {
            renderFieldAutocomplete(g, font, mx, my);
        }
        if (hoverTip != null && !hoverTip.isEmpty()) {
            int tw = font.width(hoverTip) + 10;
            int tx = Math.max(x + 4, Math.min(hoverTipX, x + w - tw - 4));
            int ty = Math.max(y + 18, Math.min(hoverTipY, y + h - 4));
            g.fill(tx, ty - 14, tx + tw, ty, 0xF8101622);
            border(g, tx, ty - 14, tw, 14, EDGE_HOT);
            g.drawString(font, hoverTip, tx + 5, ty - 11, TEXT, false);
        }
        g.pose().popPose();
    }

    private static String nodeAnimKey(GuiNode n, int nodeIdx) {
        String idPart = (n != null && n.id != null && !n.id.isEmpty()) ? n.id : ("#" + nodeIdx);
        return "stu:" + activeScreenIdx + ":" + idPart;
    }

    private static void renderPreviewElement(GuiGraphics g, Font font, GuiNode n, ScreenElement el,
                                             int nodeIdx, int sw, int sh, int vmx, int vmy) {
        int[] nb = nodeBounds(font, n, sw, sh);
        boolean elHot = vmx >= nb[0] && vmy >= nb[1] && vmx < nb[0] + nb[2] && vmy < nb[1] + nb[3];
        String aKey = nodeAnimKey(n, nodeIdx);
        boolean testExiting = aKey.equals(animExitTestKey) && !n.exitAnim.isEmpty()
                && (System.currentTimeMillis() - animExitTestStartMs) < (long) animExitTestDurMs + 220L;
        boolean hasUiAnim = n.hasAnyAnim() || n.animDelayMs != 0 || testExiting;
        long nowMs = System.currentTimeMillis();
        long nowNs = System.nanoTime();
        UiAnimEngine.Transform anim = UiAnimEngine.Transform.IDENTITY;
        boolean pushedAnim = false;
        boolean changedAlpha = false;
        if (hasUiAnim) {
            long exitEl = testExiting ? Math.min(animExitTestDurMs, Math.max(0L, nowMs - animExitTestStartMs)) : 0L;
            UiAnimEngine.AnimConfig aCfg = UiAnimEngine.AnimConfig.from(el);
            anim = UiAnimEngine.compute(aKey, aCfg, elHot, testExiting, exitEl, nowMs, nowNs);
            if (anim.alpha() <= 0.005f) return;
            if (anim.hasMatrix()) {
                g.pose().pushPose();
                UiAnimEngine.applyMatrix(g, anim, nb[0] + nb[2] * 0.5f, nb[1] + nb[3] * 0.5f);
                pushedAnim = true;
            }
            if (anim.alpha() < 0.995f) {
                ElementRenderer.setAlphaMultiplier(anim.alpha());
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, anim.alpha());
                changedAlpha = true;
            }
        } else {
            UiAnimEngine.recordPhaseDone("stu:" + activeScreenIdx, n.id.isEmpty() ? ("#" + nodeIdx) : n.id, "enter", nowMs);
        }
        if (el instanceof ButtonElement btn) {
            int[] b = nodeBounds(font, n, sw, sh);
            int bx = b[0], by = b[1], bw = b[2], bh = b[3];
            boolean hot = vmx >= bx && vmy >= by && vmx < bx + bw && vmy < by + bh;
            ElementRenderer.renderButtonFrame(g, btn, bx, by, bw, bh, hot, n.scriptDisabled);
            ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(el);
            boolean nanoBtn = ScreenMeta.isNanoVg(el);
            String btnSt = ScreenMeta.buttonStyle(el);
            int txtCol = (n.color == 0xFFFFFFFF || n.color == 0) ? 0xFFFFFFFF : (0xFF000000 | (n.color & 0x00FFFFFF));
            if ((nanoBtn || "pill".equals(btnSt)) && bs == null && n.color != 0 && n.color != 0xFFFFFFFF
                    && !"outline".equals(btnSt) && !"ghost".equals(btnSt) && !"neon".equals(btnSt)) {
                txtCol = 0xFFFFFFFF;
            }
            if (n.scriptDisabled) txtCol = 0xFFA0A0A0;
            byte ha = n.hAlign == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : n.hAlign;
            byte va = n.vAlign == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : n.vAlign;
            String btnLbl = ElementRenderer.placeholders(btn.label(), null, 0, 0);
            float btnTSpd = Math.max(0.1f, Math.min(5.0f, n.textSpeed * n.animSpeed));
            float btnTAmp = n.textAmp > 0.01f ? n.textAmp : n.animAmp;
            int btnTDly = n.textDelayMs >= 0 ? n.textDelayMs : n.animDelayMs;
            UiAnimEngine.drawAnimatedAlignedText(g, font, n.font, n.fontSize, btnLbl, bx + 4, by, Math.max(4, bw - 8), bh,
                    ha, va, n.wrapWidth, txtCol, true, aKey + ":btn", n.textAnim, btnTSpd, n.textLoop, btnTAmp, btnTDly, n.animColor);
        } else if (el instanceof InputElement in) {
            int[] b = nodeBounds(font, n, sw, sh);
            int bx = b[0], by = b[1], bw = b[2], bh = b[3];
            boolean hot = vmx >= bx && vmy >= by && vmx < bx + bw && vmy < by + bh;
            ElementRenderer.renderInputFrame(g, in, bx, by, bw, bh, hot);
            String shown = !in.value().isEmpty() ? in.value() : in.placeholder();
            int col = !in.value().isEmpty() ? ((n.color == 0xFFFFFFFF || n.color == 0) ? 0xFFE0E0E0 : n.color) : 0xFF707070;
            byte ha = n.hAlign == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : n.hAlign;
            byte va = n.vAlign == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : n.vAlign;
            String shownTxt = n.wrapWidth > 0 ? shown : trimWidth(font, shown, bw - 8);
            NanoVgEngine.drawAlignedText(g, font, n.font, n.fontSize, shownTxt, bx + 4, by, Math.max(4, bw - 8), bh,
                    ha, va, n.wrapWidth, col, false);
        } else if (el instanceof SliderElement sl) {
            int[] b = nodeBounds(font, n, sw, sh);
            int bx = b[0], by = b[1], bw = b[2], bh = b[3];
            boolean hot = vmx >= bx && vmy >= by && vmx < bx + bw && vmy < by + bh;
            ElementRenderer.renderSliderWidget(g, font, sl, bx, by, bw, bh, sl.value(), hot, false);
        } else if (el instanceof ToggleElement tg) {
            int[] b = nodeBounds(font, n, sw, sh);
            int bx = b[0], by = b[1], bw = b[2], bh = b[3];
            boolean hot = vmx >= bx && vmy >= by && vmx < bx + bw && vmy < by + bh;
            ElementRenderer.setAnimKeyPrefix("stu:" + activeScreenIdx + ":");
            try {
                ElementRenderer.renderToggleWidget(g, font, tg, bx, by, bw, bh, tg.value(), hot);
            } finally {
                ElementRenderer.setAnimKeyPrefix("");
            }
        } else {
            ElementRenderer.setAnimKeyPrefix("stu:" + activeScreenIdx + ":");
            try {
                ElementRenderer.render(g, font, el, sw, sh, vmx, vmy, 0);
            } finally {
                ElementRenderer.setAnimKeyPrefix("");
            }
            // Если это картинка и текстура ещё не загружена, рисуем аккуратный плейсхолдер, чтобы элемент было видно на холсте
            if ("image".equals(n.kind)) {
                int[] b = nodeBounds(font, n, sw, sh);
                border(g, b[0], b[1], b[2], b[3], 0x3358A6FF);
            }
        }
        if (hasUiAnim) {
            UiAnimEngine.drawPostOverlay(g, n.hoverAnim, n.idleAnim, ScreenMeta.isNanoVg(el),
                    nb[0], nb[1], nb[2], nb[3], n.color, anim, nowNs, ElementRenderer.drawsItem(el));
            if (changedAlpha) {
                ElementRenderer.setAlphaMultiplier(1f);
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            }
            if (pushedAnim) {
                g.pose().popPose();
            }
        }
    }

    private static void drawPreviewCircle(GuiGraphics g, int cx, int cy, int r, int rgb) {
        if (r <= 0) return;
        int rimCol = 0xAA000000 | (rgb & 0x00FFFFFF);
        int segs = Math.max(36, Math.min(72, r));
        for (int i = 0; i < segs; i += 2) {
            double a = (2.0 * Math.PI * i) / segs;
            int px = cx + (int) Math.round(Math.cos(a) * r);
            int py = cy + (int) Math.round(Math.sin(a) * r);
            g.fill(px - 1, py - 1, px + 1, py + 1, rimCol);
        }
    }

    private static void drawHandle(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + 4, y + 4, 0xFF0F172A);
        g.fill(x + 1, y + 1, x + 3, y + 3, GOLD);
    }

    // =========================================================================
    // 5. ВЕРХНЯЯ ПАНЕЛЬ И ВЫПАДАЮЩИЙ СПИСОК ЭКРАНОВ СКРИПТА
    // =========================================================================

    private static void renderTopBar(GuiGraphics g, Font font, ScriptDocument doc,
                                     int x, int y, int w, int mx, int my) {
        g.fill(x, y, x + w, y + TOP_BAR_H, PANEL_HDR);
        g.fill(x, y + TOP_BAR_H - 1, x + w, y + TOP_BAR_H, EDGE);

        int by = y + 3;
        boolean compact = w < 660;
        boolean ultra = w < 520;

        // Сначала резервируем правую кнопку «✔ В скрипт», чтобы левые кнопки НИКОГДА не перекрывались с ней!
        String applyLbl = (ultra ? tr("✔ Прим.", "✔ Apply") : tr("✔ В скрипт", "✔ Apply")) + (dirtyOnCanvas ? "*" : "");
        int applyW = font.width(applyLbl) + 12;
        int applyX = x + w - 6 - applyW;
        drawActionBtn(g, font, mx, my, applyX, by, applyW, 16, applyLbl, "act:apply",
                tr("Записать изменения этого экрана обратно в скрипт", "Write this screen back into the script"), GREEN);

        int leftLimit = applyX - 6;

        // Подбираем компактные подписи для средних/узких экранов, чтобы влезли все основные панели (Элементы / Слои / Свойства)
        String newFeatLbl = compact ? "+" : tr("+ Фича", "+ Feature");
        int newFeatW = compact ? 18 : (font.width(newFeatLbl) + 10);
        String gridLbl = compact
                ? (gridSize == 0 ? tr("Сетка:-", "Grid:-") : (gridSize + "px"))
                : (gridSize == 0 ? tr("Сетка: ВЫКЛ", "Grid: OFF") : tr("Сетка: ", "Grid: ") + gridSize + "px");
        int gridW = font.width(gridLbl) + 8;
        String snapLbl = compact ? tr("Прив.", "Snap") : tr("Привязка", "Snap");
        int snapW = font.width(snapLbl) + 8;
        String hidLbl = compact ? "Hid" : "Hidden";
        int hidW = font.width(hidLbl) + 8;
        String elLbl = compact ? tr("Элем.", "Elem") : tr("Элементы", "Elements");
        int elW = font.width(elLbl) + 8;
        String layLbl = tr("Слои", "Layers");
        int layW = font.width(layLbl) + 8;
        String propLbl = compact ? tr("Свойст.", "Props") : tr("Свойства", "Properties");
        int propW = font.width(propLbl) + 8;

        int fixedLeft = 15 + 2 + 2 + 15 + 3 + newFeatW + 10
                + gridW + 3 + snapW + 3 + hidW + 3 + 24 + 10
                + elW + 3 + layW + 3 + propW + 4;
        int availForDrop = Math.max(58, (leftLimit - (x + 6)) - fixedLeft);
        int maxDropW = Math.min(220, Math.max(58, availForDrop - 12));

        int cx = x + 6;
        // Переключатель фич (единое окно выбора всех фич скрипта): ◀ [❖ #1/N · GUI "Title" ▾] ▶ [+ Фича]
        if (cx + 15 <= leftLimit) {
            cx = addTopBtn(g, font, mx, my, cx, by, 15, 16, "◀", "scr:prev",
                    tr("Предыдущая фича в скрипте", "Previous feature in script"), false) + 2;
        }
        String scrTitle = StudioUniversalEditor.topBarSelectorLabel(font, maxDropW);
        int dropW = Math.min(Math.max(46, leftLimit - cx - 22), font.width(scrTitle) + 12);
        if (dropW >= 46 && cx + dropW <= leftLimit) {
            cx = addTopBtn(g, font, mx, my, cx, by, dropW, 16, trimWidth(font, scrTitle, Math.max(24, dropW - 10)), "scr:drop",
                    tr("Открыть окно выбора фич скрипта (GUI, HUD, 3D, Waypoint, NPC, Мобы, Блоки, Предметы)",
                            "Open Script Feature Browser (GUI, HUD, 3D, Waypoint, NPC, Mobs, Blocks, Items)"),
                    StudioUniversalEditor.isFeatureBrowserOpen()) + 2;
        }
        if (cx + 15 <= leftLimit) {
            cx = addTopBtn(g, font, mx, my, cx, by, 15, 16, "▶", "scr:next",
                    tr("Следующая фича в скрипте", "Next feature in script"), false) + 3;
        }
        if (cx + newFeatW <= leftLimit) {
            cx = addTopBtn(g, font, mx, my, cx, by, newFeatW, 16, newFeatLbl, "scr:browser_new",
                    tr("Создать новую фичу (GUI, HUD, 3D, Waypoint, NPC, Моб, Блок, Предмет)",
                            "Create a new feature (GUI, HUD, 3D, Waypoint, NPC, Mob, Block, Item)"), false) + 5;
        }

        // Важные кнопки переключения панелей рисуем с гарантированной проверкой места, чтобы не вылезти на «✔ В скрипт»
        int docksNeed = elW + 3 + layW + 3 + propW + 4;
        boolean showCanvasOpts = (cx + 8 + gridW + 3 + snapW + 3 + hidW + 3 + 24 + 8 + docksNeed) <= leftLimit;
        if (showCanvasOpts) {
            g.fill(cx, y + 4, cx + 1, y + TOP_BAR_H - 4, EDGE);
            cx += 5;
            cx = addTopBtn(g, font, mx, my, cx, by, gridW, 16, gridLbl, "opt:grid",
                    tr("Шаг сетки (Выкл / 2 / 4 / 8 / 16 px)", "Cycle grid size"), gridSize > 0) + 3;
            cx = addTopBtn(g, font, mx, my, cx, by, snapW, 16, snapLbl, "opt:snap",
                    tr("Привязка координат и размеров к сетке", "Snap position & size to grid"), snapToGrid) + 3;
            cx = addTopBtn(g, font, mx, my, cx, by, hidW, 16, hidLbl, "opt:hidden",
                    tr("Показывать элементы со свойством hidden из скрипта", "Show script elements marked hidden"), showScriptHidden) + 3;
            cx = addTopBtn(g, font, mx, my, cx, by, 24, 16, "1:1", "opt:reset_zoom",
                    tr("Сбросить масштаб и центрировать холст", "Reset zoom & center canvas"), false) + 5;
        } else if (cx + 8 + gridW + 3 + 24 + 8 + docksNeed <= leftLimit) {
            g.fill(cx, y + 4, cx + 1, y + TOP_BAR_H - 4, EDGE);
            cx += 5;
            cx = addTopBtn(g, font, mx, my, cx, by, gridW, 16, gridLbl, "opt:grid",
                    tr("Шаг сетки (Выкл / 2 / 4 / 8 / 16 px)", "Cycle grid size"), gridSize > 0) + 3;
            cx = addTopBtn(g, font, mx, my, cx, by, 24, 16, "1:1", "opt:reset_zoom",
                    tr("Сбросить масштаб и центрировать холст", "Reset zoom & center canvas"), false) + 5;
        }

        if (cx + 6 + elW <= leftLimit) {
            g.fill(cx, y + 4, cx + 1, y + TOP_BAR_H - 4, EDGE);
            cx += 5;
            cx = addTopBtn(g, font, mx, my, cx, by, elW, 16, elLbl, "dock:palette",
                    tr("Показать / скрыть панель элементов", "Toggle Elements panel"),
                    paletteDock.open && !allPanelsHiddenTab) + 3;
        }
        if (cx + layW <= leftLimit) {
            cx = addTopBtn(g, font, mx, my, cx, by, layW, 16, layLbl, "dock:layers",
                    tr("Показать / скрыть панель слоёв", "Toggle Layers panel"),
                    layersDock.open && !allPanelsHiddenTab) + 3;
        }
        if (cx + propW <= leftLimit) {
            cx = addTopBtn(g, font, mx, my, cx, by, propW, 16, propLbl, "dock:inspector",
                    tr("Показать / скрыть панель свойств", "Toggle Properties panel"),
                    inspectorDock.open && !allPanelsHiddenTab) + 4;
        }

        // Дополнительные кнопки справа (⎘ Код и </>), только если точно не пересекаются с левой частью!
        int rx = applyX;
        String copyLbl = tr("⎘ Код", "⎘ Copy");
        int copyW = font.width(copyLbl) + 10;
        if (rx - copyW - 3 >= cx + 4) {
            rx -= copyW + 3;
            addTopBtn(g, font, mx, my, rx, by, copyW, 16, copyLbl, "act:copy",
                    tr("Скопировать сгенерированный блок open screen в буфер обмена", "Copy generated open screen block"), false);
        }

        String jumpLbl = "</>";
        int jumpW = font.width(jumpLbl) + 10;
        if (rx - jumpW - 3 >= cx + 4) {
            rx -= jumpW + 3;
            addTopBtn(g, font, mx, my, rx, by, jumpW, 16, jumpLbl, "act:jump",
                    tr("Перейти к строке этого open screen в текстовом редакторе", "Jump to this open screen in code editor"), false);
        }
    }

    private static void renderScreenDropdown(GuiGraphics g, Font font, ScriptDocument doc, int x, int y, int mx, int my) {
        int w = 310;
        int rowH = 16;
        int h = screens.size() * rowH + 6;
        g.fill(x + 2, y + 2, x + w + 2, y + h + 2, 0x77000000);
        g.fill(x, y, x + w, y + h, 0xFA121926);
        border(g, x, y, w, h, ACCENT);
        List<StudioLivePacket.Peer> peers = doc != null && doc.live ? StudioSession.peers(doc.name) : List.of();
        java.util.UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
        for (int i = 0; i < screens.size(); i++) {
            ParsedScreenBlock b = screens.get(i);
            int ry = y + 3 + i * rowH;
            boolean sel = i == activeScreenIdx;
            boolean hot = hover(mx, my, x + 2, ry, w - 4, rowH);
            if (sel || hot) {
                g.fill(x + 2, ry, x + w - 2, ry + rowH, sel ? ROW_SEL : ROW_HOT);
                if (sel) g.fill(x + 2, ry + 1, x + 4, ry + rowH - 1, GOLD);
            }
            int rightLim = x + w - 6;
            for (StudioLivePacket.Peer p : peers) {
                if (selfId != null && selfId.equals(p.id())) continue;
                if (b.headerLine >= 0 && p.line() >= b.headerLine && p.line() <= b.bodyEndLine) {
                    rightLim -= 12;
                    int pc = StudioScreen.peerColor(p);
                    g.fill(rightLim - 1, ry + 3, rightLim + 9, ry + 13, pc);
                    blitPeerHead(g, p.id(), rightLim, ry + 4, 8);
                    rightLim -= 2;
                }
            }
            String lbl = b.displayName(i, screens.size()) + "  [" + b.nodes.size() + "]";
            g.drawString(font, trimWidth(font, lbl, Math.max(40, rightLim - x - 12)), x + 8, ry + 4, sel ? GOLD : TEXT, false);
            dropdownHits.add(new HitBtn(x + 2, ry, w - 4, rowH, "pick_scr:" + i, null));
        }
    }

    // =========================================================================
    // 6. ПАНЕЛЬ 1: ELEMENTS (Поиск, категории BASIC / WIDGETS / RICH, настройки экрана)
    // =========================================================================

    private static void drawDockCard(GuiGraphics g, int x, int y, int w, int h) {
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 5.0f, 0xCC141C2B, 0xCC101724, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 5.0f, 1.0f, 0xFF233046, 0xFF233046);
    }

    private static void drawDockScrollbar(GuiGraphics g, int x, int y, int h, int scroll, int maxScroll, int viewH) {
        if (maxScroll <= 0 || h <= 10) return;
        int total = Math.max(1, viewH + maxScroll);
        int thumbH = Math.max(14, (h * viewH) / total);
        int thumbY = y + ((h - thumbH) * scroll) / maxScroll;
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, 3, h, 1.5f, 0x44090D16);
        NanoVgEngine.nvgFillRoundedSolid(g, x, thumbY, 3, thumbH, 1.5f, 0xAA38BDF8);
    }

    private static int layerBadgeColor(int layer) {
        if (layer <= 0) return 0xFF334155;
        return switch (layer) {
            case 1 -> 0xFF1D9BF0;
            case 2 -> 0xFF8B5CF6;
            case 3 -> 0xFF22C55E;
            case 4 -> 0xFFF59E0B;
            default -> switch ((layer - 5) % 3) {
                case 0 -> 0xFFEC4899;
                case 1 -> 0xFF06B6D4;
                default -> 0xFFEF4444;
            };
        };
    }

    /** Чёткая векторная иконка типа UI-элемента в стиле Проводника (NanoVG). */
    private static void drawNodeTypeIcon(GuiGraphics g, Font font, String kind, int x, int y, int col) {
        StudioIcons.drawElementKind(g, kind, x + 5.0f, y + 5.0f, 10.5f, col);
    }

    private static void renderPaletteDock(GuiGraphics g, Font font, int mx, int my) {
        int x = paletteDock.x, y = paletteDock.y, w = paletteDock.w, h = paletteDock.currentH();
        ParsedScreenBlock scr = activeScreen();
        String modeTag = scr == null ? null : (scr.isWorldScreen ? "3D" : (scr.isHud ? "HUD" : "GUI"));
        drawDockFrame(g, font, paletteDock, tr("❖ ЭЛЕМЕНТЫ", "❖ ELEMENTS"), modeTag, ACCENT, mx, my, paletteHits);
        if (paletteDock.collapsed) return;

        int ix = x + 7;
        int iw = w - 14;
        int topY = y + 23;
        int viewH = Math.max(24, y + h - topY - 4);

        // 1. Строка поиска + кнопка фильтра категории (прямо под шапкой, как на концепте)
        int filterBtnW = 16;
        int searchW = iw - filterBtnW - 3;
        drawSearchField(g, font, mx, my, ix, topY, searchW, "el_search", elementsSearch,
                tr("Поиск...", "Search..."), paletteHits);

        String filtLbl = switch (elementsCatFilter) {
            case 1 -> "B";
            case 2 -> "W";
            case 3 -> "R";
            default -> (!elementsSearch.isEmpty() ? "×" : "⛛");
        };
        String filtTip = !elementsSearch.isEmpty()
                ? tr("Очистить поиск", "Clear search")
                : tr("Фильтр категории: Все / Базовые / Виджеты / Сложные", "Filter category: All / Basic / Widgets / Rich");
        drawDockBtn(g, font, mx, my, ix + searchW + 3, topY, filterBtnW, 15, filtLbl,
                !elementsSearch.isEmpty() ? "el:clear_search" : "el:cycle_cat", filtTip,
                elementsCatFilter != 0 || !elementsSearch.isEmpty(), paletteHits);

        int scrollAreaTop = topY + 19;
        int scrollAreaH = Math.max(20, y + h - scrollAreaTop - 4);
        g.enableScissor(x + 2, scrollAreaTop, x + w - 2, y + h - 3);
        int cy = scrollAreaTop + 1 - paletteDock.scroll;

        // 2. Категоризированные 2-колоночные икон-тайлы (BASIC / WIDGETS / RICH)
        String q = elementsSearch == null ? "" : elementsSearch.strip().toLowerCase(Locale.ROOT);
        String[][][] groups = {
                { // BASIC (cat 1)
                        {"box", "Box", tr("Прямоугольная панель / карточка (градиент, рамка, скругление, blur)", "Box / card panel"), "panel rect card панель блок рамка"},
                        {"text", "Text", tr("Текстовая надпись", "Text label"), "label string надпись текст"},
                        {"button", "Button", tr("Интерактивная кнопка", "Interactive button"), "btn click кнопка"},
                        {"image", "Image", tr("Картинка / спрайт из текстур", "Texture image / sprite"), "img png sprite картинка текстура"}
                },
                { // WIDGETS (cat 2)
                        {"input", "Input", tr("Поле ввода текста", "Text input field"), "field textbox ввод поле"},
                        {"slider", "Slider", tr("Ползунок выбора числа", "Numeric slider"), "range ползунок слайдер"},
                        {"toggle", "Toggle", tr("Чекбокс / переключатель", "Toggle switch"), "checkbox switch тумблер чекбокс"},
                        {"bar", "Bar", tr("Полоса прогресса / здоровья", "Progress bar"), "progress hp health полоса бар"},
                        {"slot", "Slot", tr("Слот с предметом / иконкой", "Item or icon slot"), "item inventory слот предмет"}
                },
                { // RICH (cat 3)
                        {"list", "List", tr("Продвинутый список со строками, боксами и 3D-виджетами", "Rich scrollable list"), "rows scroll список таблица"},
                        {"player", "3D Player", tr("3D-игрок со скином (по нику, URL или из ресурсов)", "3D Player / skin render"), "skin avatar игрок скин 3d"},
                        {"entity", "3D Entity", tr("3D-рендер сущности / моба с вращением и взглядом", "3D Entity / Mob render"), "mob model моб сущность 3d"},
                        {"perspective", tr("Перспектива", "Perspective"), tr("Живая перспектива (камера наблюдения или зеркало) с предпросмотром и настройками", "Live perspective (CCTV camera or planar mirror) with live preview & full settings"), "perspective camera mirror cctv monitor reflection pip перспектива камера зеркало монитор отражение 3d"}
                }
        };
        String[] catHeaders = {
                tr("БАЗОВЫЕ", "BASIC"),
                tr("ВИДЖЕТЫ", "WIDGETS"),
                tr("СЛОЖНЫЕ", "RICH")
        };

        int colW = (iw - 5) / 2;
        int matchedTotal = 0;
        for (int gi = 0; gi < groups.length; gi++) {
            if (elementsCatFilter != 0 && elementsCatFilter != gi + 1) continue;
            List<String[]> visible = new ArrayList<>();
            for (String[] item : groups[gi]) {
                if (q.isEmpty() || item[0].contains(q) || item[1].toLowerCase(Locale.ROOT).contains(q) || item[3].contains(q)) {
                    visible.add(item);
                }
            }
            if (visible.isEmpty()) continue;
            matchedTotal += visible.size();

            g.drawString(font, catHeaders[gi], ix + 1, cy, 0xFF6B7B94, false);
            cy += 11;

            for (int i = 0; i < visible.size(); i++) {
                String[] it = visible.get(i);
                int col = i % 2;
                int tx = col == 0 ? ix : ix + colW + 5;
                int ty = cy + (i / 2) * 20;
                boolean hot = hover(mx, my, tx, ty, colW, 17);
                int bg1 = hot ? 0xFF1A2C47 : 0xFF141C2B;
                int bg2 = hot ? 0xFF132238 : 0xFF0F1623;
                int brd = hot ? ACCENT : 0xFF233046;
                NanoVgEngine.nvgFillRoundedGradient(g, tx, ty, colW, 17, 4.5f, bg1, bg2, false);
                NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty, colW, 17, 4.5f, hot ? 1.15f : 1.0f, brd, brd);
                drawNodeTypeIcon(g, font, it[0], tx + 4, ty + 3, hot ? ACCENT : 0xFF9FB0C8);
                String lbl = trimWidth(font, it[1], Math.max(16, colW - 18));
                g.drawString(font, lbl, tx + 16, ty + 5, hot ? 0xFFF2F6FC : TEXT, false);
                if (hot) {
                    hoverTip = it[2];
                    hoverTipX = mx + 8;
                    hoverTipY = my + 16;
                }
                paletteHits.add(new HitBtn(tx, ty, colW, 17, "add:" + it[0], it[2]));
            }
            int rows = (visible.size() + 1) / 2;
            cy += rows * 20 + 4;
        }
        if (matchedTotal == 0) {
            g.drawCenteredString(font, tr("Ничего не найдено", "No elements found"), ix + iw / 2, cy + 6, MUTED);
            cy += 22;
        }

        // 3. Компактный блок: Экран (GUI/HUD/3D + раскрытие настроек) и буфер (Copy/Paste/Undo/Redo)
        g.fill(ix, cy, ix + iw, cy + 1, 0x88233046);
        cy += 5;

        if (scr != null) {
            int setBtnW = 18;
            int modeAreaW = iw - setBtnW - 3;
            int mThird = (modeAreaW - 4) / 3;
            drawDockBtn(g, font, mx, my, ix, cy, mThird, 14, "GUI", "scr:mode_gui",
                    tr("Режим окна: open screen", "Interactive window: open screen"), !scr.isHud && !scr.isWorldScreen, paletteHits);
            drawDockBtn(g, font, mx, my, ix + mThird + 2, cy, mThird, 14, "HUD", "scr:mode_hud",
                    tr("Режим HUD-оверлея: create hud", "HUD overlay: create hud"), scr.isHud && !scr.isWorldScreen, paletteHits);
            drawDockBtn(g, font, mx, my, ix + (mThird + 2) * 2, cy, modeAreaW - (mThird + 2) * 2, 14, "3D", "scr:mode_world",
                    tr("Режим мирового 3D-экрана", "3D world screen"), scr.isWorldScreen, paletteHits);
            drawDockBtn(g, font, mx, my, ix + iw - setBtnW, cy, setBtnW, 14, elementsScreenExpanded ? "▾" : "⚙", "el:toggle_scr",
                    tr("Показать / скрыть настройки экрана (ID, цель, затемнение, замена UI)", "Expand / collapse screen settings"),
                    elementsScreenExpanded, paletteHits);
            cy += 17;

            if (elementsScreenExpanded) {
                int cardTop = cy;
                boolean hasVanillaBind = !scr.isWorldScreen && !scr.vanillaReplace.isEmpty();
                boolean hasLook = scr.isHud && scr.lookKind != null && !scr.lookKind.isEmpty();
                int lookExtraH = scr.isHud ? (18 + (hasLook ? 36 : 0)) : 0;
                int cardH = (!scr.isWorldScreen ? (scr.isHud ? 78 : 94) + (hasVanillaBind ? 16 : 0) + lookExtraH : 64);
                drawDockCard(g, ix, cardTop, iw, cardH);
                int cx = ix + 5;
                int cw = iw - 10;
                cy += 5;
                g.drawString(font, scr.isWorldScreen ? "3D:" : (scr.vanillaOverlayMode ? "OVR:" : (scr.isHud ? "HUD:" : "ID:")), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "scr_title", scr.title, paletteHits) + 3;
                if (scr.isWorldScreen) {
                    g.drawString(font, tr("Поз:", "Pos:"), cx, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "ws_pos", scr.worldPosClause, paletteHits) + 3;
                } else {
                    g.drawString(font, tr("Цель:", "Trg:"), cx, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "scr_target", scr.targetClause, paletteHits) + 3;
                }
                int sHalf = (cw - 3) / 2;
                drawDockBtn(g, font, mx, my, cx, cy, sHalf, 13, tr("🎬 Аним.", "🎬 Anims"), "scr:focus_props",
                        tr("Свойства и анимации всего экрана в Свойствах", "Open whole-screen animations in Properties"),
                        selectedNode() == null, paletteHits);
                if (!scr.isWorldScreen) {
                    drawDockBtn(g, font, mx, my, cx + sHalf + 3, cy, cw - sHalf - 3, 13, tr("⧉ В 3D", "⧉ To 3D"), "scr:clone_to_3d",
                            tr("Воссоздать этот экран как 3D-экран", "Clone as 3D world screen"), false, paletteHits);
                } else {
                    drawDockBtn(g, font, mx, my, cx + sHalf + 3, cy, cw - sHalf - 3, 13,
                            scr.worldDoubleSided ? tr("2 стор: ВКЛ", "2-Side: ON") : tr("2 стор: ВЫКЛ", "2-Side: OFF"),
                            "ws:toggle_double", tr("Двусторонний рендер 3D-экрана", "Render 3D screen on both sides"),
                            scr.worldDoubleSided, paletteHits);
                }
                cy += 16;
                if (scr.isHud) {
                    int lLeft = (cw * 62) / 100;
                    drawDockBtn(g, font, mx, my, cx, cy, lLeft, 13,
                            tr("Взгл: ", "Look: ") + lookKindLabel(scr.lookKind), "scr:look_cycle",
                            tr("Клиентский Look-HUD: показывать при наведении прицела (Выкл / Блок / Игрок / Сущность / NPC / Локация / Всё)",
                                    "Client Look-HUD: show when looking at target (Off / Block / Player / Entity / NPC / Location / Any)"),
                            hasLook, paletteHits);
                    drawDockBtn(g, font, mx, my, cx + lLeft + 3, cy, cw - lLeft - 3, 13, tr("+Карт", "+Card"), "scr:look_preset",
                            tr("Создать готовый Look-HUD инфокарточки с цепочкой анимаций", "Create ready Look-HUD inspect card with animation chain"),
                            false, paletteHits);
                    cy += 16;
                    if (hasLook) {
                        int fW = (cw * 62) / 100;
                        drawLabeledCompactField(g, font, mx, my, cx, cy, fW,
                                "location".equals(scr.lookKind) ? "XYZ" : tr("Фил", "Flt"),
                                "scr_look_filter", scr.lookFilter, paletteHits);
                        drawLabeledCompactField(g, font, mx, my, cx + fW + 3, cy, cw - fW - 3,
                                tr("Д", "R"), "scr_look_range", fmtNum(scr.lookRange), paletteHits);
                        cy += 17;
                        int aW = (cw * 62) / 100;
                        drawDockBtn(g, font, mx, my, cx, cy, aW, 13,
                                scr.lookAboveTarget ? tr("3D над целью", "3D Above") : tr("На экране", "Screen HUD"),
                                "scr:look_above",
                                tr("Проецировать карточку в 3D над целью (above_target) или рисовать по якорю экрана",
                                        "Project card in 3D above target (above_target) or anchor on screen"),
                                scr.lookAboveTarget, paletteHits);
                        if ("location".equals(scr.lookKind)) {
                            drawLabeledCompactField(g, font, mx, my, cx + aW + 3, cy, cw - aW - 3,
                                    "r", "scr_look_radius", fmtNum(scr.lookRadius), paletteHits);
                        } else if (scr.lookAboveTarget) {
                            drawLabeledCompactField(g, font, mx, my, cx + aW + 3, cy, cw - aW - 3,
                                    "Y+", "scr_look_offset_y", fmtNum(scr.lookOffsetY), paletteHits);
                        }
                        cy += 17;
                    }
                }
                if (!scr.isHud && !scr.isWorldScreen) {
                    drawDockBtn(g, font, mx, my, cx, cy, cw, 13,
                            scr.dimBackground ? tr("Затемнение: ВКЛ", "BG Dim: ON") : tr("Затемнение: ВЫКЛ", "BG Dim: OFF"),
                            "scr:toggle_dim", tr("Затемнение позади меню", "Toggle background dim"), scr.dimBackground, paletteHits);
                    cy += 15;
                }
                if (!scr.isWorldScreen) {
                    int vLeft = (cw * 60) / 100;
                    String vLbl = vanillaShortLabel(scr.vanillaReplace);
                    String vPref = scr.vanillaOverlayMode ? tr("Поверх: ", "Ovr: ") : tr("Ванила: ", "Van: ");
                    drawDockBtn(g, font, mx, my, cx, cy, vLeft, 13, vPref + vLbl, "scr:vanilla_cycle",
                            tr("Выбрать ванильное меню/HUD для замены или интерактивного оверлея (Инвентарь, ESC, Настройки, Сундук...)",
                                    "Pick vanilla menu/HUD to replace or overlay (Inventory, ESC, Options, Chest...)"),
                            !scr.vanillaReplace.isEmpty() || vanillaPickerOpen, paletteHits);
                    drawDockBtn(g, font, mx, my, cx + vLeft + 3, cy, cw - vLeft - 3, 13, tr("+Шаб", "+Pre"), "scr:vanilla_preset",
                            tr("Создать готовый шаблон для выбранного ванильного UI/HUD", "Create ready preset for selected vanilla UI/HUD"), false, paletteHits);
                    cy += 16;
                    if (hasVanillaBind) {
                        int mHalf = (cw - 3) / 2;
                        if (!isVanillaHudTarget(scr.vanillaReplace)) {
                            drawDockBtn(g, font, mx, my, cx, cy, mHalf, 13,
                                    scr.vanillaOverlayMode ? tr("Оверлей", "Overlay") : tr("Замена", "Replace"),
                                    "scr:vanilla_mode",
                                    tr("Переключить: Замена (cancel event) ↔ Оверлей поверх ванильного меню (overlay screen)",
                                            "Toggle: Replace (cancel event) ↔ Overlay on live vanilla menu (overlay screen)"),
                                    scr.vanillaOverlayMode, paletteHits);
                        } else {
                            drawDockBtn(g, font, mx, my, cx, cy, mHalf, 13, "HUD", "scr:vanilla_cycle",
                                    tr("Ванильный HUD-таргет", "Vanilla HUD target"), true, paletteHits);
                        }
                        drawDockBtn(g, font, mx, my, cx + mHalf + 3, cy, cw - mHalf - 3, 13,
                                showVanillaBackdrop ? tr("👁 Фон: ВКЛ", "👁 BG: ON") : tr("👁 Фон: ВЫКЛ", "👁 BG: OFF"),
                                "scr:vanilla_bg",
                                tr("Показать/скрыть 1:1 превью ванильного меню на холсте", "Show/hide 1:1 vanilla menu backdrop on canvas"),
                                showVanillaBackdrop, paletteHits);
                        cy += 15;
                    }
                }
                cy = Math.max(cy, cardTop + cardH) + 4;
            }
        }

        // Компактная строка буфера и Undo/Redo (4 ровные векторные кнопки)
        int qbW = (iw - 9) / 4;
        int qb1 = ix;
        int qb2 = ix + (qbW + 3);
        int qb3 = ix + (qbW + 3) * 2;
        int qb4 = ix + (qbW + 3) * 3;
        int qb4W = iw - (qbW + 3) * 3;
        drawDockBtn(g, font, mx, my, qb1, cy, qbW, 14, "", "node:copy", tr("Копировать (Ctrl+C)", "Copy (Ctrl+C)"), false, paletteHits);
        StudioIcons.drawCopy(g, qb1 + qbW * 0.5f, cy + 7.0f, 9.5f, hover(mx, my, qb1, cy, qbW, 14) ? GOLD : TEXT);
        drawDockBtn(g, font, mx, my, qb2, cy, qbW, 14, "", "node:paste", tr("Вставить (Ctrl+V)", "Paste (Ctrl+V)"), false, paletteHits);
        StudioIcons.drawPaste(g, qb2 + qbW * 0.5f, cy + 7.0f, 9.5f, hover(mx, my, qb2, cy, qbW, 14) ? GOLD : TEXT);
        drawDockBtn(g, font, mx, my, qb3, cy, qbW, 14, "", "edit:undo", tr("Отменить (Ctrl+Z)", "Undo (Ctrl+Z)"), false, paletteHits);
        StudioIcons.drawUndo(g, qb3 + qbW * 0.5f, cy + 7.0f, 9.5f, undoStack.isEmpty() ? MUTED : (hover(mx, my, qb3, cy, qbW, 14) ? GOLD : TEXT));
        drawDockBtn(g, font, mx, my, qb4, cy, qb4W, 14, "", "edit:redo", tr("Повторить (Ctrl+Y)", "Redo (Ctrl+Y)"), false, paletteHits);
        StudioIcons.drawRedo(g, qb4 + qb4W * 0.5f, cy + 7.0f, 9.5f, redoStack.isEmpty() ? MUTED : (hover(mx, my, qb4, cy, qb4W, 14) ? GOLD : TEXT));
        cy += 18;

        int contentH = (cy + paletteDock.scroll) - scrollAreaTop + 4;
        paletteDock.maxScroll = Math.max(0, contentH - scrollAreaH);
        paletteDock.scroll = Math.max(0, Math.min(paletteDock.scroll, paletteDock.maxScroll));
        g.disableScissor();
        paletteDock.vScroll.draw(g, x + w - 6, scrollAreaTop, 4, scrollAreaH, paletteDock.scroll, paletteDock.maxScroll, scrollAreaH, mx, my);
    }

    // =========================================================================
    // 7. ПАНЕЛЬ 2: LAYERS (Z-пилюли, карточки с ⋮⋮ drag-reorder, цветные L0/L1/L2, нижний бар)
    // =========================================================================

    private static void renderLayersDock(GuiGraphics g, Font font, ScriptDocument doc, int mx, int my) {
        ParsedScreenBlock scr = activeScreen();
        String countTag = scr == null ? "(0)" : "(" + scr.nodes.size() + ")";
        drawDockFrame(g, font, layersDock, tr("◫ СЛОИ", "◫ LAYERS"), countTag, MUTED, mx, my, layerBtnHits);
        if (layersDock.collapsed || scr == null) return;

        int x = layersDock.x, y = layersDock.y, w = layersDock.w, h = layersDock.currentH();
        int ix = x + 7;
        int iw = w - 14;
        int cy = y + 24;

        // 1. Компактные Z-пилюли фильтрации (All, 0, 1, 2...)
        Set<Integer> distinctLayers = new LinkedHashSet<>();
        List<Integer> sortedNums = new ArrayList<>();
        for (GuiNode n : scr.nodes) {
            if (distinctLayers.add(n.layer)) sortedNums.add(n.layer);
        }
        sortedNums.sort(Comparator.naturalOrder());

        int fx = ix;
        String allChip = tr("Все", "All");
        int allW = Math.max(24, font.width(allChip) + 12);
        drawFilterPill(g, font, mx, my, fx, cy, allW, 14, allChip, "lfilt:all",
                tr("Показать все слои", "Show all layers"), layerFilter == null, layerBtnHits);
        fx += allW + 4;
        for (int ln : sortedNums) {
            String chip = Integer.toString(ln);
            int cw = Math.max(18, font.width(chip) + 10);
            if (fx + cw > ix + iw) break;
            drawFilterPill(g, font, mx, my, fx, cy, cw, 14, chip, "lfilt:" + ln,
                    tr("Изолировать слой L" + ln, "Isolate layer L" + ln),
                    layerFilter != null && layerFilter == ln, layerBtnHits);
            fx += cw + 4;
        }
        cy += 18;
        g.fill(ix, cy, ix + iw, cy + 1, 0x88233046);
        cy += 5;

        // 2. Список слоёв с группами (верхние по z-order идут первыми, как в Photoshop / Проводнике)
        List<Integer> drawOrder = getSortedDrawOrder(scr);
        List<Integer> psOrder = new ArrayList<>(drawOrder.size());
        for (int i = drawOrder.size() - 1; i >= 0; i--) {
            int idx = drawOrder.get(i);
            if (layerFilter != null && scr.nodes.get(idx).layer != layerFilter) continue;
            psOrder.add(idx);
        }
        lastLayersPsOrder.clear();
        lastLayersPsOrder.addAll(psOrder);

        // Формируем отображаемое дерево: группы (папки) + их элементы с отступом + отдельные элементы
        Map<String, List<Integer>> groupMembersMap = new LinkedHashMap<>();
        for (int idx : psOrder) {
            String grp = scr.nodes.get(idx).group == null ? "" : scr.nodes.get(idx).group.strip();
            if (!grp.isEmpty()) {
                groupMembersMap.computeIfAbsent(grp, k -> new ArrayList<>()).add(idx);
            }
        }
        List<LayerDisplayRow> displayRows = new ArrayList<>();
        Set<String> emittedGroups = new LinkedHashSet<>();
        for (int idx : psOrder) {
            String grp = scr.nodes.get(idx).group == null ? "" : scr.nodes.get(idx).group.strip();
            if (grp.isEmpty()) {
                displayRows.add(new LayerDisplayRow(false, "", idx, List.of()));
            } else if (emittedGroups.add(grp)) {
                List<Integer> members = groupMembersMap.getOrDefault(grp, List.of());
                displayRows.add(new LayerDisplayRow(true, grp, -1, members));
                if (!collapsedGroups.contains(grp)) {
                    for (int mIdx : members) {
                        displayRows.add(new LayerDisplayRow(false, grp, mIdx, List.of()));
                    }
                }
            }
        }
        lastLayerDisplayRows.clear();
        lastLayerDisplayRows.addAll(displayRows);

        int listTop = cy;
        layersListTopY = listTop;
        int footH = 24;
        int listH = Math.max(24, y + h - listTop - footH - 4);
        int rowH = 19;
        int pitch = LAYERS_ROW_PITCH;
        int totalH = displayRows.size() * pitch + 4;
        layersDock.maxScroll = Math.max(0, totalH - listH);
        layersDock.scroll = Math.max(0, Math.min(layersDock.scroll, layersDock.maxScroll));
        layersHBarW = 0;

        int listW = layersDock.maxScroll > 0 ? iw - 5 : iw;
        g.enableScissor(x + 2, listTop, x + w - 2, listTop + listH);
        int ry = listTop + 1 - layersDock.scroll;
        for (int rowIdx = 0; rowIdx < displayRows.size(); rowIdx++) {
            LayerDisplayRow drow = displayRows.get(rowIdx);
            if (ry + rowH >= listTop && ry <= listTop + listH) {
                if (drow.isGroupHeader()) {
                    String gName = drow.groupName();
                    List<Integer> members = drow.groupMembers();
                    boolean expanded = !collapsedGroups.contains(gName);
                    boolean allSel = !members.isEmpty() && selectedNodes.containsAll(members);
                    boolean anyVis = false, allLocked = !members.isEmpty(), anyDrag = false;
                    for (int mi : members) {
                        GuiNode mn = scr.nodes.get(mi);
                        if (mn.editorVisible) anyVis = true;
                        if (!mn.editorLocked) allLocked = false;
                        if (mn.draggable || mn.dragHandle) anyDrag = true;
                    }
                    boolean dropHot = dragMode == DragMode.LAYER_REORDER && gName.equals(layerDragTargetGroup);
                    boolean hot = hover(mx, my, ix, ry, listW, rowH);

                    int bg1 = dropHot ? 0xFF1F3B5C : (allSel ? 0xFF19304E : (hot ? 0xFF1A2840 : 0xFF141F32));
                    int bg2 = dropHot ? 0xFF152942 : (allSel ? 0xFF12233B : (hot ? 0xFF131E31 : 0xFF0F1727));
                    int brd = dropHot ? GOLD : (allSel ? ACCENT : (hot ? 0xFF3A5278 : 0xFF283A56));
                    NanoVgEngine.nvgFillRoundedGradient(g, ix, ry, listW, rowH, 4.5f, bg1, bg2, false);
                    NanoVgEngine.nvgStrokeRoundedRect(g, ix, ry, listW, rowH, 4.5f, (dropHot || allSel) ? 1.25f : 1.0f, brd, brd);

                    float midY = ry + rowH * 0.5f;
                    int chevX = ix + 4;
                    StudioIcons.drawChevron(g, chevX + 4.0f, midY, 8.5f, expanded, hot ? GOLD : 0xFF9FB0C8);
                    StudioIcons.drawFolder(g, ix + 18.5f, midY + 0.5f, 10.5f, allSel ? GOLD : ACCENT);

                    // Правые векторные иконки группы: [✥ Drag] [⎋ Ungroup] [👁 Eye] [🔒 Lock]
                    int lockX = ix + listW - 14;
                    int eyeX = lockX - 14;
                    int ungrpX = eyeX - 14;
                    int dragTogX = ungrpX - 14;

                    int nameX = ix + 27;
                    int nameMaxW = Math.max(16, dragTogX - nameX - 4);
                    String grpTitle = gName + " (" + members.size() + ")";
                    g.drawString(font, trimWidth(font, grpTitle, nameMaxW), nameX, ry + 6,
                            allSel ? 0xFFFFF2C2 : (anyVis ? 0xFFE8F0FF : MUTED), false);

                    boolean dragTogHot = hover(mx, my, dragTogX - 1, ry + 2, 13, 15);
                    StudioIcons.drawMoveCross(g, dragTogX + 5.5f, midY, 10.0f,
                            dragTogHot ? GOLD : (anyDrag ? GREEN : 0xFF4F607A));
                    if (dragTogHot) {
                        hoverTip = anyDrag
                                ? tr("Перетаскивание группы: ВКЛ (клик — выкл)", "Group Drag&Drop: ON (click to disable)")
                                : tr("Включить Drag&Drop для всей группы", "Enable Drag&Drop for whole group");
                        hoverTipX = mx + 8; hoverTipY = my + 16;
                    }

                    boolean ungrpHot = hover(mx, my, ungrpX - 1, ry + 2, 13, 15);
                    StudioIcons.drawUngroup(g, ungrpX + 5.5f, midY, 9.5f, ungrpHot ? RED : 0xFF7B8CA8);
                    if (ungrpHot) {
                        hoverTip = tr("Разгруппировать элементы", "Ungroup elements");
                        hoverTipX = mx + 8; hoverTipY = my + 16;
                    }

                    boolean eyeHot = hover(mx, my, eyeX - 1, ry + 2, 13, 15);
                    StudioIcons.drawEye(g, eyeX + 5.5f, midY, 10.5f, anyVis,
                            eyeHot ? GOLD : (anyVis ? 0xFF93C5FD : 0xFF475569));
                    if (eyeHot) {
                        hoverTip = anyVis ? tr("Скрыть всю группу", "Hide whole group") : tr("Показать всю группу", "Show whole group");
                        hoverTipX = mx + 8; hoverTipY = my + 16;
                    }

                    boolean lockHot = hover(mx, my, lockX - 1, ry + 2, 13, 15);
                    StudioIcons.drawLock(g, lockX + 5.5f, midY, 10.0f, allLocked,
                            lockHot ? GOLD : (allLocked ? RED : 0xFF53637C));
                    if (lockHot) {
                        hoverTip = allLocked ? tr("Разблокировать всю группу", "Unlock whole group") : tr("Заблокировать всю группу", "Lock whole group");
                        hoverTipX = mx + 8; hoverTipY = my + 16;
                    }

                    layerRowHits.add(LayerRowHit.groupHeader(ix, ry, listW, rowH, gName, chevX, dragTogX, ungrpX, eyeX, lockX));
                } else {
                    int nodeIdx = drow.nodeIndex();
                    GuiNode n = scr.nodes.get(nodeIdx);
                    boolean inGroup = !drow.groupName().isEmpty();
                    int indent = inGroup ? 10 : 0;
                    int rx = ix + indent;
                    int rw = Math.max(40, listW - indent);

                    if (inGroup) {
                        g.fill(ix + 5, ry - 2, ix + 6, ry + rowH + 1, 0x6638BDF8);
                        g.fill(ix + 5, ry + rowH / 2, rx, ry + rowH / 2 + 1, 0x6638BDF8);
                    }

                    boolean sel = nodeIdx == selectedNodeIdx || selectedNodes.contains(nodeIdx);
                    boolean draggingThis = dragMode == DragMode.LAYER_REORDER && layerDragNodeIdx == nodeIdx;
                    boolean hot = !draggingThis && hover(mx, my, rx, ry, rw, rowH);

                    int bg1 = draggingThis ? 0xAA1D3252 : (sel ? 0xFF162A44 : (hot ? 0xFF182234 : 0xFF131B2A));
                    int bg2 = draggingThis ? 0xAA14243D : (sel ? 0xFF112136 : (hot ? 0xFF131B2B : 0xFF0E1522));
                    int brd = sel ? ACCENT : (hot ? 0xFF33496B : 0xFF222E44);
                    NanoVgEngine.nvgFillRoundedGradient(g, rx, ry, rw, rowH, 4.5f, bg1, bg2, false);
                    NanoVgEngine.nvgStrokeRoundedRect(g, rx, ry, rw, rowH, 4.5f, sel ? 1.2f : 1.0f, brd, brd);

                    float midY = ry + rowH * 0.5f;

                    // 1) Векторная 6-точечная ручка перетаскивания (⋮⋮)
                    int dragX = rx + 3;
                    boolean dragHot = draggingThis || hover(mx, my, dragX - 1, ry, 9, rowH);
                    StudioIcons.drawGrip(g, dragX + 3.0f, midY, 10.0f, dragHot ? GOLD : 0xFF5A6B86);

                    // 2) Векторная иконка типа элемента в стиле Проводника
                    int icoX = rx + 11;
                    boolean vis = n.editorVisible && (!n.scriptHidden || showScriptHidden);
                    StudioIcons.drawElementKind(g, n.kind, icoX + 5.5f, midY, 11.0f,
                            sel ? ACCENT : (vis ? 0xFFAEC0DA : 0xFF4F5D73));

                    // Правая группа: [⎋ out] [L0] [👁] [🔒]
                    int lockX = rx + rw - 14;
                    int eyeX = lockX - 14;
                    String lBadge = "L" + n.layer;
                    int badgeW = Math.max(17, font.width(lBadge) + 6);
                    int badgeX = eyeX - badgeW - 3;
                    int ejectX = inGroup ? (badgeX - 13) : -1;
                    int rightEdge = inGroup ? ejectX : badgeX;

                    // 3) Имя / ID элемента (+ индикатор draggable/drag_handle)
                    int nameX = icoX + 14;
                    int nameMaxW = Math.max(16, rightEdge - nameX - 3);
                    if (doc != null && doc.live && n.sourceLine >= 0) {
                        java.util.UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
                        int pxOff = rightEdge - 12;
                        for (StudioLivePacket.Peer p : StudioSession.peers(doc.name)) {
                            if (selfId != null && selfId.equals(p.id())) continue;
                            if (p.line() == n.sourceLine && pxOff > nameX + 12) {
                                int pc = StudioScreen.peerColor(p);
                                g.fill(pxOff - 1, ry + 4, pxOff + 9, ry + 14, pc);
                                blitPeerHead(g, p.id(), pxOff, ry + 5, 8);
                                if (hover(mx, my, pxOff - 1, ry + 4, 10, 10)) {
                                    hoverTip = p.name();
                                    hoverTipX = mx + 8;
                                    hoverTipY = my + 14;
                                }
                                nameMaxW = Math.max(12, pxOff - nameX - 4);
                                pxOff -= 12;
                            }
                        }
                    }
                    if (n.draggable || n.dragHandle) {
                        StudioIcons.drawMoveCross(g, rightEdge - 7.0f, midY, 8.5f, n.dragHandle ? GOLD : GREEN);
                        nameMaxW = Math.max(12, nameMaxW - 11);
                    }
                    String rawName = !n.id.isEmpty() ? n.id : (n.text != null && !n.text.isBlank() ? n.text.replaceAll("&[0-9a-fk-or]", "") : shortKind(n.kind));
                    if (n.scriptHidden) rawName = "(hid) " + rawName;
                    g.drawString(font, trimWidth(font, rawName, nameMaxW), nameX, ry + 6,
                            sel ? 0xFFF4F8FF : (vis ? TEXT : MUTED), false);

                    // Вытащить элемент из группы (для сгруппированных элементов)
                    if (inGroup && ejectX > 0) {
                        boolean ejHot = hover(mx, my, ejectX - 1, ry + 2, 12, 15);
                        StudioIcons.drawUngroup(g, ejectX + 5.0f, midY, 8.8f, ejHot ? GOLD : (hot ? 0xFF8EA1BE : 0xFF47576F));
                        if (ejHot) {
                            hoverTip = tr("Достать элемент из группы", "Remove element from group");
                            hoverTipX = mx + 8; hoverTipY = my + 16;
                        }
                    }

                    // 4) Цветной бейдж глубины L0 / L1 / L2 (ЛКМ +1, ПКМ -1)
                    int bCol = layerBadgeColor(n.layer);
                    boolean badgeHot = hover(mx, my, badgeX, ry + 3, badgeW, 13);
                    NanoVgEngine.nvgFillRoundedSolid(g, badgeX, ry + 3, badgeW, 13, 3.5f, bCol);
                    if (badgeHot) {
                        NanoVgEngine.nvgStrokeRoundedRect(g, badgeX, ry + 3, badgeW, 13, 3.5f, 1.0f, 0xEEFFFFFF, 0xEEFFFFFF);
                        hoverTip = tr("Слой L" + n.layer + " (ЛКМ: +1, ПКМ: -1)", "Layer L" + n.layer + " (LMB: +1, RMB: -1)");
                        hoverTipX = mx + 8;
                        hoverTipY = my + 16;
                    }
                    g.drawString(font, lBadge, badgeX + (badgeW - font.width(lBadge)) / 2, ry + 6, 0xFFFFFFFF, false);

                    // 5) Векторная иконка видимости (глаз)
                    boolean eyeHot = hover(mx, my, eyeX - 1, ry + 2, 13, 15);
                    StudioIcons.drawEye(g, eyeX + 5.5f, midY, 10.5f, n.editorVisible,
                            eyeHot ? GOLD : (vis ? 0xFF93C5FD : 0xFF475569));

                    // 6) Векторная иконка замка
                    boolean lockHot = hover(mx, my, lockX - 1, ry + 2, 13, 15);
                    StudioIcons.drawLock(g, lockX + 5.5f, midY, 10.0f, n.editorLocked,
                            lockHot ? GOLD : (n.editorLocked ? RED : 0xFF53637C));

                    layerRowHits.add(new LayerRowHit(rx, ry, rw, rowH, nodeIdx, drow.groupName(), dragX, badgeX, badgeW, eyeX, lockX, ejectX));
                }
            }
            ry += pitch;
        }
        // Линия-индикатор вставки при drag-and-drop перестановке слоёв (если не наведено на шапку группы)
        if (dragMode == DragMode.LAYER_REORDER && layerDragTargetGroup == null && layerDragInsertSlot >= 0) {
            int lineY = listTop + 1 - layersDock.scroll + layerDragInsertSlot * pitch - 1;
            if (lineY >= listTop - 2 && lineY <= listTop + listH + 2) {
                NanoVgEngine.nvgFillRoundedSolid(g, ix + 2, lineY, listW - 4, 2, 1.0f, ACCENT);
                NanoVgEngine.nvgFillCircle(g, ix + 3, lineY + 1, 2.5f, ACCENT, ACCENT);
                NanoVgEngine.nvgFillCircle(g, ix + listW - 3, lineY + 1, 2.5f, ACCENT, ACCENT);
            }
        }
        g.disableScissor();
        layersDock.vScroll.draw(g, x + w - 6, listTop, 4, listH, layersDock.scroll, layersDock.maxScroll, listH, mx, my);

        // 3. Нижняя прикреплённая панель действий с векторными иконками (+Группа | Дубл | Удал | ↑ | ↓)
        int footTop = y + h - footH - 2;
        g.fill(ix, footTop, ix + iw, footTop + 1, 0xAA233046);
        int fy = footTop + 4;
        int bw = (iw - 12) / 5;
        int b1 = ix;
        int b2 = ix + (bw + 3);
        int b3 = ix + (bw + 3) * 2;
        int b4 = ix + (bw + 3) * 3;
        int b5 = ix + (bw + 3) * 4;
        int b5W = iw - (bw + 3) * 4;
        drawDockBtn(g, font, mx, my, b1, fy, bw, 16, "", "layer:group_sel",
                tr("Сгруппировать выбранные элементы (создать группу)", "Group selected elements"), false, layerBtnHits);
        StudioIcons.drawGroupAdd(g, b1 + bw * 0.5f, fy + 8.0f, 10.5f, hover(mx, my, b1, fy, bw, 16) ? GOLD : ACCENT);

        drawDockBtn(g, font, mx, my, b2, fy, bw, 16, "", "node:dup",
                tr("Дублировать выбранный элемент (Ctrl+D)", "Duplicate selected element (Ctrl+D)"), false, layerBtnHits);
        StudioIcons.drawCopy(g, b2 + bw * 0.5f, fy + 8.0f, 10.0f, hover(mx, my, b2, fy, bw, 16) ? GOLD : TEXT);

        drawDockBtn(g, font, mx, my, b3, fy, bw, 16, "", "node:del",
                tr("Удалить выбранный элемент (Delete)", "Delete selected element (Delete)"), false, layerBtnHits);
        StudioIcons.drawTrash(g, b3 + bw * 0.5f, fy + 8.0f, 10.0f, hover(mx, my, b3, fy, bw, 16) ? RED : TEXT);

        drawDockBtn(g, font, mx, my, b4, fy, bw, 16, "", "layer:move_up",
                tr("Поднять выбранный слой выше", "Move selected layer up"), false, layerBtnHits);
        StudioIcons.drawArrowUD(g, b4 + bw * 0.5f, fy + 8.0f, 10.0f, true, hover(mx, my, b4, fy, bw, 16) ? GOLD : TEXT);

        drawDockBtn(g, font, mx, my, b5, fy, b5W, 16, "", "layer:move_down",
                tr("Опустить выбранный слой ниже", "Move selected layer down"), false, layerBtnHits);
        StudioIcons.drawArrowUD(g, b5 + b5W * 0.5f, fy + 8.0f, 10.0f, false, hover(mx, my, b5, fy, b5W, 16) ? GOLD : TEXT);
    }

    private static void drawFilterPill(GuiGraphics g, Font font, int mx, int my,
                                       int x, int y, int w, int h, String label, String id, String tip,
                                       boolean active, List<HitBtn> hits) {
        boolean hot = hover(mx, my, x, y, w, h);
        float r = h * 0.5f;
        if (active) {
            NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, r, 0xFFF5C26B, 0xFFE5A43C, false);
        } else {
            NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, h, r, hot ? 0xFF1B273D : 0xFF131B2A);
            NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, hot ? ACCENT : 0xFF233046, hot ? ACCENT : 0xFF233046);
        }
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2,
                active ? 0xFF0E131D : (hot ? TEXT : MUTED), false);
        if (hot && tip != null) {
            hoverTip = tip;
            hoverTipX = mx + 8;
            hoverTipY = my + 16;
        }
        hits.add(new HitBtn(x, y, w, h, id, tip));
    }

    private static void drawSearchField(GuiGraphics g, Font font, int mx, int my,
                                        int x, int y, int w, String fieldId, String value, String placeholder,
                                        List<HitBtn> hits) {
        boolean focused = fieldId.equals(focusedField);
        boolean hot = hover(mx, my, x, y, w, 15);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, 15, 4.0f, 0xFF0B1018);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, 15, 4.0f, 1.0f,
                focused ? GOLD : (hot ? ACCENT : 0xFF233046), focused ? GOLD : (hot ? ACCENT : 0xFF233046));
        StudioIcons.drawSearch(g, x + 7.5f, y + 7.5f, 9.0f, focused ? GOLD : MUTED);
        int tx = x + 15;
        int tw = Math.max(16, w - 18);
        if (focused) {
            activeField.render(g, font, tx, y + 1, tw, 13, true, placeholder, 0x00000000, 0x00000000, GOLD, MUTED);
        } else if (value == null || value.isEmpty()) {
            g.drawString(font, trimWidth(font, placeholder, tw), tx + 1, y + 4, 0xFF5F6E85, false);
        } else {
            g.drawString(font, trimWidth(font, value, tw), tx + 1, y + 4, TEXT, false);
        }
        hits.add(new HitBtn(x, y, w, 15, "field:" + fieldId, null));
    }

    private static String shortKind(String kind) {
        return switch (kind) {
            case "box" -> "Box";
            case "text" -> "Txt";
            case "button" -> "Btn";
            case "image" -> "Img";
            case "bar" -> "Bar";
            case "slot" -> "Slt";
            case "input" -> "Inp";
            case "slider" -> "Sld";
            case "toggle" -> "Tgl";
            case "list" -> "Lst";
            case "entity" -> "Ent";
            case "player" -> "Plr";
            case "camera" -> tr("Прсп·К", "Prsp·C");
            case "mirror" -> tr("Прсп·З", "Prsp·M");
            default -> "Raw";
        };
    }

    // =========================================================================
    // 8. ПАНЕЛЬ 3: PROPERTIES (4 вкладки: Layout / Style / Anim / Action + NanoVG карточки)
    // =========================================================================

    private static void renderInspectorDock(GuiGraphics g, Font font, int mx, int my) {
        GuiNode n = selectedNode();
        ParsedScreenBlock scr = activeScreen();
        String rightTag = null;
        if (n != null) {
            rightTag = !n.id.isEmpty() ? n.id : shortKind(n.kind);
        } else if (scr != null && scr.title != null && !scr.title.isEmpty()) {
            rightTag = scr.title;
        }
        drawDockFrame(g, font, inspectorDock, tr("⚙ СВОЙСТВА", "⚙ PROPERTIES"), rightTag, ACCENT, mx, my, inspectorHits);
        if (inspectorDock.collapsed) return;

        int x = inspectorDock.x, y = inspectorDock.y, w = inspectorDock.w, h = inspectorDock.currentH();
        int ix = x + 7;
        int iw = w - 14;

        if (n == null) {
            int topY = y + 23;
            int viewH = Math.max(24, h - 27);
            if (scr == null) {
                g.drawCenteredString(font, tr("Кликните элемент", "Click an element"), x + w / 2, topY + viewH / 2 - 10, MUTED);
                return;
            }
            g.enableScissor(x + 2, topY, x + w - 2, y + h - 3);
            int cy = topY + 2 - inspectorDock.scroll;
            int contentW = inspectorDock.maxScroll > 0 ? iw - 5 : iw;

            g.drawString(font, tr("⚙ Свойства экрана", "⚙ Screen Properties"), ix, cy, GOLD, false);
            cy += 13;

            if (scr.isWorldScreen) {
                int cardStart = cy;
                drawDockCard(g, ix, cardStart, contentW, 170);
                int cx = ix + 6, cw = contentW - 12;
                cy += 5;
                g.drawString(font, tr("🧊 3D-экран", "🧊 3D World Screen"), cx, cy, ACCENT, false);
                cy += 12;
                g.drawString(font, tr("Поз.:", "Pos:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 32, cy, cw - 32, "ws_pos", scr.worldPosClause, inspectorHits) + 3;
                g.drawString(font, tr("Угол:", "Rot:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 32, cy, cw - 32, "ws_rot", scr.worldRotClause, inspectorHits) + 3;

                int half3 = (cw - 4) / 2;
                g.drawString(font, tr("Разм:", "Size:"), cx, cy + 3, MUTED, false);
                drawField(g, font, mx, my, cx + 28, cy, half3 - 28, "ws_size",
                        fmtNum(scr.worldWidth) + "x" + fmtNum(scr.worldHeight), inspectorHits);
                g.drawString(font, tr("Дист:", "Dist:"), cx + half3 + 4, cy + 3, MUTED, false);
                drawField(g, font, mx, my, cx + half3 + 32, cy, cw - half3 - 32, "ws_dist",
                        fmtNum(scr.worldDistance), inspectorHits);
                cy += 17;

                g.drawString(font, tr("Разр:", "Res:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 32, cy, cw - 32, "ws_res",
                        scr.worldResW + "x" + scr.worldResH, inspectorHits) + 3;
                drawDockBtn(g, font, mx, my, cx, cy, cw, 14,
                        scr.worldDoubleSided ? tr("Двусторонний: ВКЛ", "Double-Sided: ON") : tr("Двусторонний: ВЫКЛ", "Double-Sided: OFF"),
                        "ws:toggle_double",
                        tr("Отрисовывать и принимать клики с обеих сторон 3D-плоскости", "Render and accept clicks on both sides of 3D plane"),
                        scr.worldDoubleSided, inspectorHits);
                cy += 16;

                String holoLabel = switch (scr.worldHologramMode) {
                    case com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN -> tr("Голограмма: Вращение", "Hologram: Spin");
                    case com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD -> tr("Голограмма: К камере", "Hologram: Billboard");
                    case com.scriptcraft.screen.WorldScreenEntry.HOLO_VERTICAL -> tr("Голограмма: Гориз.", "Hologram: Vertical");
                    default -> tr("Голограмма: ВЫКЛ", "Hologram: OFF");
                };
                boolean isSpin = scr.worldHologramMode == com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                int holoBtnW = isSpin ? Math.max(70, cw - 44) : cw;
                drawDockBtn(g, font, mx, my, cx, cy, holoBtnW, 14, holoLabel, "ws:cycle_hologram",
                        tr("Режим голограммы: ВЫКЛ / Вращение / К камере / Горизонтальный", "Hologram mode"),
                        scr.worldHologramMode != com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE, inspectorHits);
                if (isSpin) {
                    drawField(g, font, mx, my, cx + holoBtnW + 3, cy, cw - holoBtnW - 3, "ws_spin",
                            fmtNum(scr.worldSpinSpeed), inspectorHits);
                }
                cy += 17;
                g.drawString(font, tr("Клик:", "Click:"), cx, cy + 3, MUTED, false);
                drawField(g, font, mx, my, cx + 32, cy, cw - 52, "ws_click_mode",
                        scr.worldClickMode.isEmpty() ? "auto" : scr.worldClickMode, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + cw - 18, cy, 18, 14, "↻", "ws:cycle_click",
                        tr("Режим кликов: auto / all / none / button,list", "Click filter: auto / all / none / button,list"), false, inspectorHits);
                cy += 17;
                g.drawString(font, tr("Звук:", "Snd:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 32, cy, cw - 32, "ws_click_sound",
                        scr.worldClickSound.isEmpty() ? "default" : scr.worldClickSound, inspectorHits) + 3;
                cy = Math.max(cy, cardStart + 170) + 6;
            }

            // Карточка анимаций всего экрана
            int animCardStart = cy;
            drawDockCard(g, ix, animCardStart, contentW, 140);
            int acx = ix + 6, acw = contentW - 12;
            cy += 5;
            g.drawString(font, tr("🎬 Анимации экрана", "🎬 Screen Animations"), acx, cy, 0xFFE8EEF8, false);
            cy += 13;

            String[][] scrAnimRows = {
                    {"scr_enter", tr("Появл.:", "Enter:"), scr.enterAnim.isEmpty() ? "none" : scr.enterAnim,
                            tr("Анимация появления всего экрана (enter_anim)", "Whole-screen open animation (enter_anim)")},
                    {"scr_idle", tr("Цикл:", "Loop:"), scr.idleAnim.isEmpty() ? "none" : scr.idleAnim,
                            tr("Постоянная зацикленная анимация экрана (idle_anim)", "Continuous screen loop animation (idle_anim)")},
                    {"scr_exit", tr("Закр.:", "Exit:"), scr.exitAnim.isEmpty() ? "none" : scr.exitAnim,
                            tr("Анимация закрытия / удаления экрана (exit_anim)", "Whole-screen close animation (exit_anim)")},
                    {"scr_ease", tr("Крив.:", "Ease:"), scr.animEase.isEmpty() ? "ease_out" : scr.animEase,
                            tr("Кривая ускорения анимации экрана (anim_ease)", "Screen animation easing curve (anim_ease)")}
            };
            for (String[] row : scrAnimRows) {
                g.drawString(font, row[1], acx, cy + 3, MUTED, false);
                int bx = acx + 42;
                int bw = acw - 42;
                boolean isOpen = row[0].equals(animDropdownCat);
                String cmd = "scr_anim:open_drop:" + row[0] + ":" + bx + ":" + (cy + 14) + ":" + bw;
                drawDockBtn(g, font, mx, my, bx, cy, bw, 14,
                        trimWidth(font, row[2], bw - 14) + " ▾", cmd, row[3], isOpen, inspectorHits);
                cy += 16;
            }

            int aHalf = (acw - 4) / 2;
            g.drawString(font, "In ms:", acx, cy + 3, MUTED, false);
            drawField(g, font, mx, my, acx + 32, cy, aHalf - 32, "scr_anim_in", Integer.toString(scr.animInMs), inspectorHits);
            g.drawString(font, "Out:", acx + aHalf + 4, cy + 3, MUTED, false);
            drawField(g, font, mx, my, acx + aHalf + 26, cy, acw - aHalf - 26, "scr_anim_out", Integer.toString(scr.animOutMs), inspectorHits);
            cy += 17;

            g.drawString(font, tr("Сила:", "Amp:"), acx, cy + 3, MUTED, false);
            cy = drawField(g, font, mx, my, acx + 42, cy, acw - 42, "scr_anim_amp", fmtNum(scr.animAmp), inspectorHits) + 4;

            drawDockBtn(g, font, mx, my, acx, cy, aHalf, 15,
                    tr("▶ Появл.", "▶ Enter"), "scr_anim:test_enter",
                    tr("Проиграть анимацию появления всего экрана", "Preview whole-screen enter animation"), false, inspectorHits);
            drawDockBtn(g, font, mx, my, acx + aHalf + 4, cy, acw - aHalf - 4, 15,
                    tr("▶ Закр.", "▶ Exit"), "scr_anim:test_exit",
                    tr("Проиграть анимацию закрытия всего экрана", "Preview whole-screen exit animation"),
                    scrAnimExitTestStartMs > 0L, inspectorHits);
            cy = Math.max(cy + 19, animCardStart + 140) + 6;

            if (!scr.isWorldScreen) {
                drawDockBtn(g, font, mx, my, ix, cy, contentW, 15,
                        tr("⧉ Воссоздать как 3D-экран", "⧉ Clone as 3D World Screen"), "scr:clone_to_3d",
                        tr("Создаст копию этого экрана со всеми кнопками, списками и анимациями в виде 3D-экрана", "Creates a 3D world screen copy"),
                        false, inspectorHits);
                cy += 19;
            }

            int contentH = (cy + inspectorDock.scroll) - topY + 8;
            inspectorDock.maxScroll = Math.max(0, contentH - viewH);
            inspectorDock.scroll = Math.max(0, Math.min(inspectorDock.scroll, inspectorDock.maxScroll));
            g.disableScissor();
            inspectorDock.vScroll.draw(g, x + w - 6, topY, 4, viewH, inspectorDock.scroll, inspectorDock.maxScroll, viewH, mx, my);
            return;
        }

        // 1. Четыре сфокусированные вкладки Properties: Layout | Style | Anim | Action (1-в-1 как на концепте!)
        int tabBarY = y + 21;
        int tabBarH = 27;
        String[] tabIcons = {"⊞", "◔", "〰", "⚡"};
        String[] tabLabels = {
                tr("Макет", "Layout"),
                tr("Стиль", "Style"),
                tr("Аним", "Anim"),
                tr("Действ", "Action")
        };
        String[] tabTips = {
                tr("Трансформ, якорь 3×3, ID, слой и содержимое элемента", "Transform, 3x3 anchor, ID, layer & content"),
                tr("Заливка, градиент, рамка, скругление, блюр, дизайн и шрифт", "Fill, gradient, border, radius, blur, design & font"),
                tr("Анимации наведения, появления, вылета, цикла и текста + сила", "Hover, enter, exit, idle & text animations + strength"),
                tr("Команды клика, звуки наведения, тултип, клавиша и флаги состояния", "Click actions, hover sound, tooltip, hotkey & state")
        };
        int tabW = (w - 8) / 4;
        for (int ti = 0; ti < 4; ti++) {
            int tx = x + 4 + ti * tabW;
            int tw = (ti == 3) ? (x + w - 4 - tx) : tabW;
            boolean active = inspectorTab == ti;
            boolean hot = hover(mx, my, tx, tabBarY, tw, tabBarH);
            if (hot && !active) {
                NanoVgEngine.nvgFillRoundedSolid(g, tx + 1, tabBarY + 1, tw - 2, tabBarH - 3, 4.0f, 0x4422304A);
            }
            int col = active ? GOLD : (hot ? TEXT : MUTED);
            g.drawString(font, tabIcons[ti], tx + (tw - font.width(tabIcons[ti])) / 2, tabBarY + 3, col, false);
            String tl = trimWidth(font, tabLabels[ti], tw - 2);
            g.drawString(font, tl, tx + (tw - font.width(tl)) / 2, tabBarY + 14, col, false);
            if (active) {
                NanoVgEngine.nvgFillRoundedSolid(g, tx + 4, tabBarY + tabBarH - 2, tw - 8, 2, 1.0f, GOLD);
            }
            if (hot) {
                hoverTip = tabTips[ti];
                hoverTipX = mx - 40;
                hoverTipY = my + 16;
            }
            inspectorHits.add(new HitBtn(tx, tabBarY, tw, tabBarH, "itab:" + ti, tabTips[ti]));
        }
        g.fill(x + 2, tabBarY + tabBarH, x + w - 2, tabBarY + tabBarH + 1, 0xAA233046);

        int topY = tabBarY + tabBarH + 3;
        int viewH = Math.max(24, y + h - topY - 4);
        int contentW = inspectorDock.maxScroll > 0 ? iw - 5 : iw;

        g.enableScissor(x + 2, topY, x + w - 2, y + h - 3);
        int cy = topY + 2 - inspectorDock.scroll;

        switch (inspectorTab) {
            case 0 -> cy = renderInspectorLayoutTab(g, font, mx, my, ix, cy, contentW, n);
            case 1 -> cy = renderInspectorStyleTab(g, font, mx, my, ix, cy, contentW, n);
            case 2 -> cy = renderInspectorAnimTab(g, font, mx, my, ix, cy, contentW, n);
            default -> cy = renderInspectorActionTab(g, font, mx, my, ix, cy, contentW, n);
        }

        int contentH = (cy + inspectorDock.scroll) - topY + 6;
        inspectorDock.maxScroll = Math.max(0, contentH - viewH);
        inspectorDock.scroll = Math.max(0, Math.min(inspectorDock.scroll, inspectorDock.maxScroll));
        g.disableScissor();
        inspectorDock.vScroll.draw(g, x + w - 6, topY, 4, viewH, inspectorDock.scroll, inspectorDock.maxScroll, viewH, mx, my);
    }

    /** Вкладка 0 — Layout: карточка Transform (3×3 визуальный якорь + X/Y/W/H + ID/Layer) и карточка Content. */
    private static int renderInspectorLayoutTab(GuiGraphics g, Font font, int mx, int my,
                                                int ix, int cy, int iw, GuiNode n) {
        // 1. Карточка Transform (слева 3×3 сетка якоря, справа 2×2 X/Y/W/H, ниже ID & Layer и тумблер Fullscreen)
        int cardH = 92;
        drawDockCard(g, ix, cy, iw, cardH);
        int cx = ix + 6;
        int cw = iw - 12;
        g.drawString(font, tr("Трансформ", "Transform"), cx, cy + 5, 0xFFE8EEF8, false);
        String ancLbl = n.anchor.name().toLowerCase(Locale.ROOT);
        g.drawString(font, ancLbl, cx + cw - font.width(ancLbl), cy + 5, 0xFF64748B, false);

        // Визуальный 3×3 Anchor Picker слева (36×34 px с линиями сетки и светящейся голубой точкой!)
        int agX = cx;
        int agY = cy + 17;
        int agW = 36;
        int agH = 34;
        NanoVgEngine.nvgFillRoundedSolid(g, agX, agY, agW, agH, 4.0f, 0xFF0C121D);
        NanoVgEngine.nvgStrokeRoundedRect(g, agX, agY, agW, agH, 4.0f, 1.0f, 0xFF222E44, 0xFF222E44);
        int gx0 = agX + 6, gx1 = agX + 18, gx2 = agX + 30;
        int gy0 = agY + 6, gy1 = agY + 17, gy2 = agY + 28;
        int gridCol = 0xFF23324B;
        g.fill(gx0, gy0, gx2 + 1, gy0 + 1, gridCol);
        g.fill(gx0, gy1, gx2 + 1, gy1 + 1, gridCol);
        g.fill(gx0, gy2, gx2 + 1, gy2 + 1, gridCol);
        g.fill(gx0, gy0, gx0 + 1, gy2 + 1, gridCol);
        g.fill(gx1, gy0, gx1 + 1, gy2 + 1, gridCol);
        g.fill(gx2, gy0, gx2 + 1, gy2 + 1, gridCol);

        Anchor[] anchors = {
                Anchor.TOP_LEFT, Anchor.TOP, Anchor.TOP_RIGHT,
                Anchor.LEFT, Anchor.CENTER, Anchor.RIGHT,
                Anchor.BOTTOM_LEFT, Anchor.BOTTOM, Anchor.BOTTOM_RIGHT
        };
        int[] xs = {gx0, gx1, gx2};
        int[] ys = {gy0, gy1, gy2};
        for (int ai = 0; ai < 9; ai++) {
            int px = xs[ai % 3];
            int py = ys[ai / 3];
            boolean on = n.anchor == anchors[ai];
            boolean hot = hover(mx, my, px - 5, py - 5, 11, 11);
            if (on) {
                NanoVgEngine.nvgFillCircle(g, px + 0.5f, py + 0.5f, 5.5f, 0x6638BDF8, 0x0038BDF8);
                NanoVgEngine.nvgFillCircle(g, px + 0.5f, py + 0.5f, 2.8f, 0xFF38BDF8, 0xFF0EA5E9);
            } else {
                NanoVgEngine.nvgFillCircle(g, px + 0.5f, py + 0.5f, hot ? 2.5f : 1.9f,
                        hot ? 0xFFA5D8FF : 0xFF566882, hot ? 0xFF38BDF8 : 0xFF42526B);
            }
            String tip = "Anchor: " + anchors[ai].name().toLowerCase(Locale.ROOT)
                    + tr(" (Shift+клик: X=0, Y=0)", " (Shift+click: reset X/Y to 0)");
            if (hot) {
                hoverTip = tip;
                hoverTipX = mx + 8;
                hoverTipY = my + 16;
            }
            inspectorHits.add(new HitBtn(px - 5, py - 5, 11, 11, "anchor:" + anchors[ai].name(), tip));
        }

        // 2×2 поля X / Y / W / H справа от 3×3 сетки
        int fx0 = agX + agW + 7;
        int fwArea = Math.max(60, cw - agW - 7);
        int cellW = (fwArea - 5) / 2;
        drawLabeledCompactField(g, font, mx, my, fx0, agY, cellW, "X", "x", Integer.toString(n.x), inspectorHits);
        drawLabeledCompactField(g, font, mx, my, fx0 + cellW + 5, agY, fwArea - cellW - 5, "Y", "y", Integer.toString(n.y), inspectorHits);
        drawLabeledCompactField(g, font, mx, my, fx0, agY + 19, cellW, "W", "w", Integer.toString(n.w), inspectorHits);
        drawLabeledCompactField(g, font, mx, my, fx0 + cellW + 5, agY + 19, fwArea - cellW - 5, "H", "h", Integer.toString(n.h), inspectorHits);

        // Нижняя строка карточки Transform: ID и Layer [-][N][+]
        int idY = cy + 55;
        int half = (cw - 6) / 2;
        drawLabeledCompactField(g, font, mx, my, cx, idY, half + 10, "ID", "id", n.id, inspectorHits);
        int lx = cx + half + 14;
        int lw = cw - half - 14;
        g.drawString(font, "L:", lx, idY + 3, MUTED, false);
        drawDockBtn(g, font, mx, my, lx + 11, idY, 12, 14, "-", "step:layer:-1", null, false, inspectorHits);
        drawField(g, font, mx, my, lx + 24, idY, Math.max(16, lw - 37), "layer", Integer.toString(n.layer), inspectorHits);
        drawDockBtn(g, font, mx, my, lx + lw - 12, idY, 12, 14, "+", "step:layer:1", null, false, inspectorHits);

        // Тумблер Fullscreen (на весь экран) — работает для ЛЮБОГО элемента (box, image, list, bar, button, text и др.)
        int fsY = cy + 73;
        String fsLbl = n.boxFullscreen
                ? tr("⛶ На весь экран: ВКЛ", "⛶ Fullscreen: ON")
                : tr("⛶ На весь экран (fullscreen)", "⛶ Fullscreen (stretch to screen)");
        drawDockBtn(g, font, mx, my, cx, fsY, cw, 14, fsLbl, "tog:fullscreen",
                tr("Растянуть элемент на весь экран (0,0 .. W×H) без сдвига адаптивного масштаба",
                        "Stretch any element to cover the entire screen (0,0 .. W×H) without affecting adaptive scaling"),
                n.boxFullscreen, inspectorHits);

        cy += cardH + 6;

        // 2. Секция контента (специфичная для типа элемента)
        cy = renderElementContentSection(g, font, mx, my, ix, cy, iw, n);
        return cy;
    }

    /** Вкладка 1 — Style: карточка Style (живые свотчи Fill/Grad/Border + Radius/Blur + HEX/слоты) и Дизайн/Шрифт. */
    private static int renderInspectorStyleTab(GuiGraphics g, Font font, int mx, int my,
                                               int ix, int cy, int iw, GuiNode n) {
        boolean isBoxLike = "box".equals(n.kind) || "button".equals(n.kind) || "input".equals(n.kind)
                || "slider".equals(n.kind) || "toggle".equals(n.kind) || "slot".equals(n.kind);
        boolean isControl = "button".equals(n.kind) || "input".equals(n.kind)
                || "slider".equals(n.kind) || "toggle".equals(n.kind);
        boolean isBar = "bar".equals(n.kind);
        boolean isList = "list".equals(n.kind);
        boolean isSingleCol = "text".equals(n.kind) || "image".equals(n.kind);

        // 1. Карточка Style (живые свотчи Fill / Grad / Border рядом с Radius и Blur — 1-в-1 как на концепте!)
        if (isBoxLike || isBar || isList || isSingleCol) {
            boolean isBox = "box".equals(n.kind);
            int cardH = isBoxLike ? (isControl ? 156 : 124) : (isBar ? 136 : (isSingleCol ? 88 : 96));
            drawDockCard(g, ix, cy, iw, cardH);
            int cx = ix + 6, cw = iw - 12;
            int innerY = cy + 5;
            g.drawString(font, tr("Оформление", "Style"), cx, innerY, 0xFFE8EEF8, false);
            innerY += 12;

            if (isBoxLike) {
                int fillCol = isBox ? n.color : n.styleBg;
                int swW = 24, swH = 22, swGap = 5;
                drawStyleSwatch(g, font, mx, my, cx, innerY, swW, swH, isBox ? tr("Цвет", "Fill") : tr("Фон", "Bg"),
                        fillCol, 0, colorTarget == 0, "ctarg:0", isBox ? "color" : "styleBg");
                drawStyleSwatch(g, font, mx, my, cx + (swW + swGap), innerY, swW, swH, tr("Град", "Grad"),
                        fillCol, n.boxGrad, colorTarget == 1, "ctarg:1", "boxGrad");
                drawStyleSwatch(g, font, mx, my, cx + (swW + swGap) * 2, innerY, swW, swH, tr("Рамк", "Bord"),
                        n.boxBorder, 0, colorTarget == 2, "ctarg:2", "boxBorder");

                // Справа от свотчей — компактные боксы Radius и Blur (точно как на макете!)
                int rx0 = cx + (swW + swGap) * 3 + 4;
                int remW = Math.max(54, cw - (swW + swGap) * 3 - 4);
                int rBoxW = (remW - 4) / 2;
                g.drawString(font, "Radius", rx0 + (rBoxW - font.width("Radius")) / 2, innerY, MUTED, false);
                drawField(g, font, mx, my, rx0, innerY + 10, rBoxW, "boxRadius", Integer.toString(n.boxRadius), inspectorHits);

                int bx0 = rx0 + rBoxW + 4;
                int bBoxW = remW - rBoxW - 4;
                g.drawString(font, "Blur", bx0 + (bBoxW - font.width("Blur")) / 2, innerY, MUTED, false);
                drawDockBtn(g, font, mx, my, bx0, innerY + 10, bBoxW, 14,
                        n.boxBlur ? tr("ВКЛ", "ON") : tr("ВЫК", "OFF"), "tog:blur",
                        tr("Размытие фона позади элемента (Blur)", "Background blur behind element"), n.boxBlur, inspectorHits);
                innerY += 35;

                // Дополнительные акцентные свотчи для интерактивных элементов (Accent / Knob / Track / Focus)
                if (isControl) {
                    int cSwW = 28, cSwH = 18, cGap = 6;
                    drawStyleSwatch(g, font, mx, my, cx, innerY, cSwW, cSwH,
                            "toggle".equals(n.kind) ? tr("Вкл", "On") : tr("Акц", "Acc"),
                            n.color, 0, colorTarget == 3, "ctarg:3", "color");
                    if ("input".equals(n.kind)) {
                        drawStyleSwatch(g, font, mx, my, cx + cSwW + cGap, innerY, cSwW, cSwH,
                                tr("Фокс", "Foc"), n.focusColor, 0, colorTarget == 4, "ctarg:4", "focusColor");
                    } else if ("slider".equals(n.kind) || "toggle".equals(n.kind)) {
                        drawStyleSwatch(g, font, mx, my, cx + cSwW + cGap, innerY, cSwW, cSwH,
                                tr("Полз", "Knob"), n.knobColor, 0, colorTarget == 4, "ctarg:4", "knobColor");
                        drawStyleSwatch(g, font, mx, my, cx + (cSwW + cGap) * 2, innerY, cSwW, cSwH,
                                "toggle".equals(n.kind) ? tr("Выкл", "Off") : tr("Трек", "Trk"),
                                n.trackColor, 0, colorTarget == 5, "ctarg:5", "trackColor");
                    }
                    innerY += 31;
                }

                String cField;
                int cVal;
                if (colorTarget == 1) {
                    cField = "boxGrad";
                    cVal = n.boxGrad;
                } else if (colorTarget == 2) {
                    cField = "boxBorder";
                    cVal = n.boxBorder;
                } else if (colorTarget == 3 && isControl) {
                    cField = "color";
                    cVal = n.color;
                } else if (colorTarget == 4 && "input".equals(n.kind)) {
                    cField = "focusColor";
                    cVal = n.focusColor;
                } else if (colorTarget == 4 && ("slider".equals(n.kind) || "toggle".equals(n.kind))) {
                    cField = "knobColor";
                    cVal = n.knobColor;
                } else if (colorTarget == 5 && ("slider".equals(n.kind) || "toggle".equals(n.kind))) {
                    cField = "trackColor";
                    cVal = n.trackColor;
                } else {
                    cField = isBox ? "color" : "styleBg";
                    cVal = fillCol;
                }
                innerY = drawColorSection(g, font, mx, my, cx, innerY, cw, cField, cVal) + 4;

                // Толщина рамки + флаги Shadow / Horiz
                int halfS = (cw - 4) / 2;
                drawSingleStepper(g, font, mx, my, cx, innerY, halfS, "Brd", "boxBorderW", n.boxBorderW);
                int flW = (cw - halfS - 6) / 2;
                drawDockBtn(g, font, mx, my, cx + halfS + 4, innerY, flW, 14, tr("Тень", "Shdw"), "tog:shadow",
                        tr("Тень элемента", "Drop shadow"), n.shadow, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + halfS + 6 + flW, innerY, cw - halfS - 6 - flW, 14,
                        n.boxHoriz ? tr("Гор", "Hor") : tr("Врт", "Vrt"), "tog:boxHoriz",
                        tr("Направление градиента: Горизонтальный / Вертикальный", "Gradient direction: Horizontal / Vertical"),
                        n.boxHoriz, inspectorHits);
            } else if (isBar) {
                int swGap = 3;
                int swW = Math.max(22, Math.min(32, (cw - swGap * 4) / 5));
                drawStyleSwatch(g, font, mx, my, cx, innerY, swW, 20, tr("Цвет", "Fill"), n.color, 0, colorTarget == 0, "ctarg:0", "color");
                drawStyleSwatch(g, font, mx, my, cx + (swW + swGap), innerY, swW, 20, tr("Град", "Grad"), n.color, n.barColor2, colorTarget == 1, "ctarg:1", "barColor2");
                drawStyleSwatch(g, font, mx, my, cx + (swW + swGap) * 2, innerY, swW, 20, tr("Фон", "Bg"), n.barBgColor, 0, colorTarget == 2, "ctarg:2", "barBgColor");
                drawStyleSwatch(g, font, mx, my, cx + (swW + swGap) * 3, innerY, swW, 20, tr("Рамк", "Bord"), n.barBorder, 0, colorTarget == 3, "ctarg:3", "barBorder");
                drawStyleSwatch(g, font, mx, my, cx + (swW + swGap) * 4, innerY, swW, 20, tr("Шлф", "Trl"), n.barTrailColor, 0, colorTarget == 4, "ctarg:4", "barTrailColor");
                innerY += 33;
                String bField = switch (colorTarget) {
                    case 1 -> "barColor2";
                    case 2 -> "barBgColor";
                    case 3 -> "barBorder";
                    case 4 -> "barTrailColor";
                    default -> "color";
                };
                int bVal = switch (colorTarget) {
                    case 1 -> n.barColor2;
                    case 2 -> n.barBgColor;
                    case 3 -> n.barBorder;
                    case 4 -> n.barTrailColor;
                    default -> n.color;
                };
                innerY = drawColorSection(g, font, mx, my, cx, innerY, cw, bField, bVal) + 4;
                int halfB = (cw - 4) / 2;
                drawSingleStepper(g, font, mx, my, cx, innerY, halfB, "Rad", "barRadius", Math.max(0, n.barRadius));
                drawSingleStepper(g, font, mx, my, cx + halfB + 4, innerY, cw - halfB - 4, "Brd", "barBorderW", n.barBorderW);
                innerY += 17;
                drawDockBtn(g, font, mx, my, cx, innerY, cw, 14, tr("Тень текста", "Text Shadow"), "tog:shadow", null, n.shadow, inspectorHits);
            } else if (isList) {
                drawStyleSwatch(g, font, mx, my, cx, innerY, 28, 22, tr("Текст", "Text"), n.color, 0, colorTarget == 0, "ctarg:0", "color");
                drawStyleSwatch(g, font, mx, my, cx + 34, innerY, 28, 22, tr("Фон", "Bg"), n.listBgColor, 0, colorTarget == 1, "ctarg:1", "listBgColor");
                drawStyleSwatch(g, font, mx, my, cx + 68, innerY, 28, 22, tr("Рамк", "Bord"), n.listBorderColor, 0, colorTarget == 2, "ctarg:2", "listBorderColor");
                innerY += 35;
                String lcField = colorTarget == 0 ? "color" : (colorTarget == 1 ? "listBgColor" : "listBorderColor");
                int lcVal = colorTarget == 0 ? n.color : (colorTarget == 1 ? n.listBgColor : n.listBorderColor);
                drawColorSection(g, font, mx, my, cx, innerY, cw, lcField, lcVal);
            } else {
                drawStyleSwatch(g, font, mx, my, cx, innerY, 28, 22, tr("Цвет", "Color"), n.color, 0, true, "cpick:color", "color");
                if ("text".equals(n.kind)) {
                    drawDockBtn(g, font, mx, my, cx + 36, innerY + 6, Math.max(44, cw - 36), 15,
                            tr("Тень текста", "Text Shadow"), "tog:shadow", null, n.shadow, inspectorHits);
                }
                innerY += 34;
                drawColorSection(g, font, mx, my, cx, innerY, cw, "color", n.color);
            }
            cy += cardH + 6;
        }

        // 1.5. Карточка цвета анимации во вкладке Стиль (показывается, когда включена любая анимация!)
        if (n.hasAnyAnim()) {
            int animColH = 38;
            drawDockCard(g, ix, cy, iw, animColH);
            int acx = ix + 6, acw = iw - 12;
            int acy = cy + 5;
            g.drawString(font, tr("Цвет анимации", "Animation Color"), acx, acy, 0xFFE8EEF8, false);
            acy += 13;
            int swX = acx;
            int shownCol = n.animColor != 0 ? n.animColor : 0xFF38BDF8;
            NanoVgEngine.nvgFillRoundedSolid(g, swX, acy, 16, 14, 3f,
                    (shownCol >>> 24) == 0 ? (0xFF000000 | shownCol) : shownCol);
            NanoVgEngine.nvgStrokeRoundedRect(g, swX, acy, 16, 14, 3f, 1.0f,
                    "animColor".equals(colorPickerField) ? GOLD : 0xFF3B4D6B, 0xFF233046);
            inspectorHits.add(new HitBtn(swX, acy, 16, 14, "cpick:animColor",
                    tr("Выбрать цвет анимаций (glide, glow, shimmer, scanline, neon_border...)",
                            "Pick animation accent color (glide, glow, shimmer, scanline, neon_border...)")));
            int clrW = n.animColor != 0 ? 16 : 0;
            int hexW = Math.max(40, acw - 20 - (clrW > 0 ? clrW + 3 : 0));
            drawField(g, font, mx, my, swX + 19, acy, hexW, "animColor",
                    n.animColor == 0 ? "" : formatHexColor(n.animColor, true), inspectorHits);
            if (clrW > 0) {
                drawDockBtn(g, font, mx, my, acx + acw - clrW, acy, clrW, 14, "×", "anim:clear_color",
                        tr("Сбросить цвет анимации на авто", "Reset animation color to auto"), false, inspectorHits);
            }
            cy += animColH + 6;
        }

        // 2. Карточка Design & Typography (Vanilla / NanoVG, Font, Size, H/V Align, Word Wrap)
        cy = drawDesignAndTypographyCard(g, font, mx, my, ix, cy, iw, n);
        return cy;
    }

    /** Вкладка 2 — Anim: карточка-аккордеон Animations (скорость, сила, задержка и цвет для ВСЕХ анимаций) + Easing & Timing. */
    private static int renderInspectorAnimTab(GuiGraphics g, Font font, int mx, int my,
                                              int ix, int cy, int iw, GuiNode n) {
        if ("raw".equals(n.kind)) {
            g.drawCenteredString(font, tr("Недоступно для raw", "Unavailable for raw"), ix + iw / 2, cy + 12, MUTED);
            return cy + 28;
        }
        boolean hasText = "text".equals(n.kind) || "button".equals(n.kind) || "bar".equals(n.kind)
                || "input".equals(n.kind) || "slider".equals(n.kind) || "toggle".equals(n.kind)
                || "list".equals(n.kind) || ("slot".equals(n.kind) && n.slotContent == SlotElement.Content.TEXT);
        boolean isList = "list".equals(n.kind);

        // Расчёт точной высоты карточки-аккордеона Animations
        int accRowsH = 18; // header
        accRowsH += 21 + (((animAccExpanded & (1 << 0)) != 0) ? 53 : 0); // hover (drop + ms/Spd + Amp/Dly)
        accRowsH += 21 + (((animAccExpanded & (1 << 1)) != 0) ? 53 : 0); // enter (drop + In/Dly + Amp)
        accRowsH += 21 + (((animAccExpanded & (1 << 2)) != 0) ? 53 : 0); // exit (drop + Out/Dly + Amp)
        accRowsH += 21 + (((animAccExpanded & (1 << 3)) != 0) ? 53 : 0); // idle (drop + Spd/Amp + Dly)
        if (hasText) accRowsH += 21 + (((animAccExpanded & (1 << 4)) != 0) ? 53 : 0); // text (drop + Spd/Loop + Amp/Dly)
        if (isList) accRowsH += 21 + (((animAccExpanded & (1 << 5)) != 0) ? 53 : 0); // list (drop + Spd/Amp + Dly)
        accRowsH += 4;

        drawDockCard(g, ix, cy, iw, accRowsH);
        int cx = ix + 6, cw = iw - 12;
        int ay = cy + 5;
        g.drawString(font, tr("Анимации", "Animations"), cx, ay, 0xFFE8EEF8, false);
        ay += 13;
        int halfW = (cw - 4) / 2;
        int rightW = cw - halfW - 4;

        // 1) Hover
        float hovDispAmp = n.hoverAmp > 0.01f ? n.hoverAmp : n.animAmp;
        ay = drawAnimAccordionRow(g, font, mx, my, cx, ay, cw, 0, tr("Навед.", "Hover"), n.hoverAnim,
                "hoverAmp", "x" + fmtNum(hovDispAmp), !n.hoverAnim.isEmpty());
        if ((animAccExpanded & (1 << 0)) != 0) {
            String hLbl = (n.hoverAnim.isEmpty() ? tr("нет", "none") : n.hoverAnim) + " ▾";
            drawDockBtn(g, font, mx, my, cx, ay, cw, 14, hLbl,
                    "anim_drop:hover:" + cx + ":" + (ay + 15) + ":" + Math.max(120, cw),
                    tr("Выбрать анимацию при наведении", "Select hover animation"),
                    !n.hoverAnim.isEmpty() || "hover".equals(animDropdownCat), inspectorHits);
            ay += 17;
            drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "ms", "animHoverMs", Integer.toString(n.animHoverMs), inspectorHits);
            drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Spd", "hoverSpeed",
                    n.hoverSpeed > 0.01f ? fmtNum(n.hoverSpeed) : "", inspectorHits);
            ay += 18;
            drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "Amp", "hoverAmp",
                    n.hoverAmp > 0.01f ? fmtNum(n.hoverAmp) : "", inspectorHits);
            drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Dly", "hoverDelayMs",
                    n.hoverDelayMs >= 0 ? Integer.toString(n.hoverDelayMs) : "", inspectorHits);
            ay += 18;
        }

        // 2) Enter
        float entDispAmp = n.enterAmp > 0.01f ? n.enterAmp : n.animAmp;
        ay = drawAnimAccordionRow(g, font, mx, my, cx, ay, cw, 1, tr("Появл.", "Enter"), n.enterAnim,
                "enterAmp", "x" + fmtNum(entDispAmp), !n.enterAnim.isEmpty());
        if ((animAccExpanded & (1 << 1)) != 0) {
            int repW = 16;
            int eDropW = cw - repW - 3;
            String eLbl = (n.enterAnim.isEmpty() ? tr("нет", "none") : n.enterAnim) + " ▾";
            drawDockBtn(g, font, mx, my, cx, ay, eDropW, 14, eLbl,
                    "anim_drop:enter:" + cx + ":" + (ay + 15) + ":" + Math.max(120, eDropW),
                    tr("Выбрать анимацию появления", "Select entrance animation"),
                    !n.enterAnim.isEmpty() || "enter".equals(animDropdownCat), inspectorHits);
            drawDockBtn(g, font, mx, my, cx + cw - repW, ay, repW, 14, "▶", "anim:replay",
                    tr("Проиграть появление", "Replay enter"), false, inspectorHits);
            ay += 17;
            drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "In", "animInMs", Integer.toString(n.animInMs), inspectorHits);
            drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Dly", "animDelayMs", Integer.toString(n.animDelayMs), inspectorHits);
            ay += 18;
            drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "Amp", "enterAmp",
                    n.enterAmp > 0.01f ? fmtNum(n.enterAmp) : "", inspectorHits);
            drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Spd", "animSpeed", fmtNum(n.animSpeed), inspectorHits);
            ay += 18;
        }

        // 3) Exit
        float exDispAmp = n.exitAmp > 0.01f ? n.exitAmp : n.animAmp;
        ay = drawAnimAccordionRow(g, font, mx, my, cx, ay, cw, 2, tr("Вылет", "Exit"), n.exitAnim,
                "exitAmp", "x" + fmtNum(exDispAmp), !n.exitAnim.isEmpty());
        if ((animAccExpanded & (1 << 2)) != 0) {
            int repW = 16;
            int xDropW = cw - repW - 3;
            String xLbl = (n.exitAnim.isEmpty() ? tr("нет", "none") : n.exitAnim) + " ▾";
            drawDockBtn(g, font, mx, my, cx, ay, xDropW, 14, xLbl,
                    "anim_drop:exit:" + cx + ":" + (ay + 15) + ":" + Math.max(120, xDropW),
                    tr("Выбрать анимацию вылета при закрытии", "Select exit animation"),
                    !n.exitAnim.isEmpty() || "exit".equals(animDropdownCat), inspectorHits);
            drawDockBtn(g, font, mx, my, cx + cw - repW, ay, repW, 14, "◀", "anim:replay_exit",
                    tr("Проиграть вылет", "Replay exit"), false, inspectorHits);
            ay += 17;
            drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "Out", "animOutMs", Integer.toString(n.animOutMs), inspectorHits);
            drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Dly", "exitDelayMs",
                    n.exitDelayMs >= 0 ? Integer.toString(n.exitDelayMs) : "", inspectorHits);
            ay += 18;
            drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "Amp", "exitAmp",
                    n.exitAmp > 0.01f ? fmtNum(n.exitAmp) : "", inspectorHits);
            drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Spd", "animSpeed", fmtNum(n.animSpeed), inspectorHits);
            ay += 18;
        }

        // 4) Idle
        float idlDispSpd = n.idleSpeed > 0.01f ? n.idleSpeed : n.animSpeed;
        ay = drawAnimAccordionRow(g, font, mx, my, cx, ay, cw, 3, tr("Цикл", "Idle"), n.idleAnim,
                "idleSpeed", "x" + fmtNum(idlDispSpd), !n.idleAnim.isEmpty());
        if ((animAccExpanded & (1 << 3)) != 0) {
            String iLbl = (n.idleAnim.isEmpty() ? tr("нет", "none") : n.idleAnim) + " ▾";
            drawDockBtn(g, font, mx, my, cx, ay, cw, 14, iLbl,
                    "anim_drop:idle:" + cx + ":" + (ay + 15) + ":" + Math.max(120, cw),
                    tr("Выбрать фоновую анимацию", "Select idle animation"),
                    !n.idleAnim.isEmpty() || "idle".equals(animDropdownCat), inspectorHits);
            ay += 17;
            drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "Spd", "idleSpeed",
                    n.idleSpeed > 0.01f ? fmtNum(n.idleSpeed) : "", inspectorHits);
            drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Amp", "idleAmp",
                    n.idleAmp > 0.01f ? fmtNum(n.idleAmp) : "", inspectorHits);
            ay += 18;
            drawLabeledCompactField(g, font, mx, my, cx, ay, cw, "Dly", "idleDelayMs",
                    n.idleDelayMs >= 0 ? Integer.toString(n.idleDelayMs) : "", inspectorHits);
            ay += 18;
        }

        // 5) Text (если элемент содержит текст)
        if (hasText) {
            ay = drawAnimAccordionRow(g, font, mx, my, cx, ay, cw, 4, tr("Текст", "Text"), n.textAnim,
                    "textSpeed", "x" + fmtNum(n.textSpeed), !n.textAnim.isEmpty());
            if ((animAccExpanded & (1 << 4)) != 0) {
                int repW = 16;
                int tDropW = cw - repW - 3;
                String tLbl = (n.textAnim.isEmpty() ? tr("нет", "none") : n.textAnim) + " ▾";
                drawDockBtn(g, font, mx, my, cx, ay, tDropW, 14, tLbl,
                        "anim_drop:text:" + cx + ":" + (ay + 15) + ":" + Math.max(122, tDropW),
                        tr("Посимвольная анимация текста", "Per-character text animation"),
                        !n.textAnim.isEmpty() || "text".equals(animDropdownCat), inspectorHits);
                drawDockBtn(g, font, mx, my, cx + cw - repW, ay, repW, 14, "▶", "anim:replay_text",
                        tr("Перезапустить анимацию текста", "Replay text animation"), false, inspectorHits);
                ay += 17;
                drawLabeledCompactField(g, font, mx, my, cx, ay, cw - 48, "Spd", "textSpeed", fmtNum(n.textSpeed), inspectorHits);
                drawDockBtn(g, font, mx, my, cx + cw - 44, ay, 44, 14, tr("Цикл", "Loop"), "tog:textLoop",
                        tr("Зациклить печатание/декодирование", "Loop text animation"), n.textLoop, inspectorHits);
                ay += 18;
                drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "Amp", "textAmp",
                        n.textAmp > 0.01f ? fmtNum(n.textAmp) : "", inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Dly", "textDelayMs",
                        n.textDelayMs >= 0 ? Integer.toString(n.textDelayMs) : "", inspectorHits);
                ay += 18;
            }
        }

        // 6) Rows (для list)
        if (isList) {
            float lstDispSpd = n.listSpeed > 0.01f ? n.listSpeed : n.animSpeed;
            ay = drawAnimAccordionRow(g, font, mx, my, cx, ay, cw, 5, tr("Строки", "Rows"), n.listAnim,
                    "listSpeed", "x" + fmtNum(lstDispSpd), !n.listAnim.isEmpty());
            if ((animAccExpanded & (1 << 5)) != 0) {
                String lLbl = (n.listAnim.isEmpty() ? tr("нет", "none") : n.listAnim) + " ▾";
                drawDockBtn(g, font, mx, my, cx, ay, cw, 14, lLbl,
                        "anim_drop:list:" + cx + ":" + (ay + 15) + ":" + Math.max(120, cw),
                        tr("Анимация перетекания строк списка", "List row transition animation"),
                        !n.listAnim.isEmpty() || "list".equals(animDropdownCat), inspectorHits);
                ay += 17;
                drawLabeledCompactField(g, font, mx, my, cx, ay, halfW, "Spd", "listSpeed",
                        n.listSpeed > 0.01f ? fmtNum(n.listSpeed) : "", inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + halfW + 4, ay, rightW, "Amp", "listAmp",
                        n.listAmp > 0.01f ? fmtNum(n.listAmp) : "", inspectorHits);
                ay += 18;
                drawLabeledCompactField(g, font, mx, my, cx, ay, cw, "Dly", "listDelayMs",
                        n.listDelayMs >= 0 ? Integer.toString(n.listDelayMs) : "", inspectorHits);
                ay += 18;
            }
        }

        cy += accRowsH + 6;

        // Карточка общих параметров, цепочек (anim_after / stay / stagger) и предпросмотра (v1.5.4)
        boolean showAnimColor = n.hasAnyAnim();
        int baseCardH = showAnimColor ? 148 : 130;
        drawDockCard(g, ix, cy, iw, baseCardH);
        int bx = ix + 6, bw = iw - 12;
        int by = cy + 5;
        g.drawString(font, tr("Цепочка, кривая и общие", "Chain, Easing & Base"), bx, by, 0xFFE8EEF8, false);
        by += 13;

        g.drawString(font, tr("Посл:", "Aftr:"), bx, by + 3, MUTED, false);
        String afterShown = (n.animAfter.isEmpty() ? tr("сразу", "none") : n.animAfter) + " ▾";
        drawDockBtn(g, font, mx, my, bx + 34, by, bw - 34, 14, afterShown,
                "anim_drop:after:" + (bx + 34) + ":" + (by + 15) + ":" + Math.max(125, bw - 34),
                tr("Запустить элемент после анимации другого (anim_after: id, id:text, id:exit)",
                        "Start this element after another element finishes (anim_after: id, id:text, id:exit)"),
                !n.animAfter.isEmpty() || "after".equals(animDropdownCat), inspectorHits);
        by += 17;

        g.drawString(font, tr("Крив:", "Ease:"), bx, by + 3, MUTED, false);
        String easeShown = (n.animEase.isEmpty() ? "ease_out" : n.animEase) + " ▾";
        drawDockBtn(g, font, mx, my, bx + 34, by, bw - 34, 14, easeShown,
                "anim_drop:ease:" + (bx + 34) + ":" + (by + 15) + ":" + Math.max(115, bw - 34),
                tr("Кривая плавности анимации (easing)", "Animation easing curve"),
                !n.animEase.isEmpty() || "ease".equals(animDropdownCat), inspectorHits);
        by += 17;

        int half = (bw - 4) / 2;
        drawLabeledCompactField(g, font, mx, my, bx, by, half, tr("Скор", "Spd"), "animSpeed", fmtNum(n.animSpeed), inspectorHits);
        drawLabeledCompactField(g, font, mx, my, bx + half + 4, by, bw - half - 4, tr("Сила", "Amp"), "animAmp", fmtNum(n.animAmp), inspectorHits);
        by += 18;
        drawLabeledCompactField(g, font, mx, my, bx, by, half, tr("Зад", "Dly"), "animDelayMs", Integer.toString(n.animDelayMs), inspectorHits);
        drawLabeledCompactField(g, font, mx, my, bx + half + 4, by, bw - half - 4, tr("Каск", "Stg"), "animStaggerMs",
                n.animStaggerMs > 0 ? Integer.toString(n.animStaggerMs) : "", inspectorHits);
        by += 18;
        drawLabeledCompactField(g, font, mx, my, bx, by, bw, tr("Автоскрытие (мс)", "Stay ms (auto-hide)"), "animStayMs",
                n.animStayMs > 0 ? Integer.toString(n.animStayMs) : "", inspectorHits);
        by += 18;

        if (showAnimColor) {
            int swX = bx;
            int shownCol = n.animColor != 0 ? n.animColor : 0xFF38BDF8;
            NanoVgEngine.nvgFillRoundedSolid(g, swX, by, 16, 14, 3f,
                    (shownCol >>> 24) == 0 ? (0xFF000000 | shownCol) : shownCol);
            NanoVgEngine.nvgStrokeRoundedRect(g, swX, by, 16, 14, 3f, 1.0f,
                    "animColor".equals(colorPickerField) ? GOLD : 0xFF3B4D6B, 0xFF233046);
            inspectorHits.add(new HitBtn(swX, by, 16, 14, "cpick:animColor",
                    tr("Цвет анимации (glide, glow, shimmer, scanline, neon_border...)",
                            "Animation accent color (glide, glow, shimmer, scanline, neon_border...)")));
            int clrW = n.animColor != 0 ? 16 : 0;
            int hexW = Math.max(36, bw - 20 - (clrW > 0 ? clrW + 3 : 0));
            drawField(g, font, mx, my, swX + 19, by, hexW, "animColor",
                    n.animColor == 0 ? "" : formatHexColor(n.animColor, true), inspectorHits);
            if (clrW > 0) {
                drawDockBtn(g, font, mx, my, bx + bw - clrW, by, clrW, 14, "×", "anim:clear_color",
                        tr("Сбросить цвет анимации на авто", "Reset animation color to auto"), false, inspectorHits);
            }
            by += 18;
        }

        int pBtns = hasText ? 4 : 3;
        int pbW = (bw - (pBtns - 1) * 2) / pBtns;
        drawDockBtn(g, font, mx, my, bx, by, pbW, 14, tr("▶ Цепь", "▶ Chain"), "anim:replay_chain",
                tr("Проиграть всю цепочку экрана (anim_after / stay / stagger)", "Replay whole screen animation chain"), false, inspectorHits);
        drawDockBtn(g, font, mx, my, bx + (pbW + 2), by, pbW, 14, tr("▶ Появ", "▶ In"), "anim:replay",
                tr("Проиграть появление элемента", "Replay enter"), false, inspectorHits);
        drawDockBtn(g, font, mx, my, bx + (pbW + 2) * 2, by, hasText ? pbW : (bw - (pbW + 2) * 2), 14, tr("◀ Выл", "◀ Out"), "anim:replay_exit",
                tr("Проиграть вылет элемента", "Replay exit"), false, inspectorHits);
        if (hasText) {
            drawDockBtn(g, font, mx, my, bx + (pbW + 2) * 3, by, bw - (pbW + 2) * 3, 14, tr("▶ Текс", "▶ Txt"), "anim:replay_text",
                    tr("Перезапустить анимацию текста", "Replay text anim"), false, inspectorHits);
        }
        return cy + baseCardH + 6;
    }

    /** Вкладка 3 — Action: события клика/наведения, тултип, хоткей, Keep Open, Hidden/Disabled/Lock. */
    private static int renderInspectorActionTab(GuiGraphics g, Font font, int mx, int my,
                                                int ix, int cy, int iw, GuiNode n) {
        int evCardH = 148;
        drawDockCard(g, ix, cy, iw, evCardH);
        int cx = ix + 6, cw = iw - 12;
        int y0 = cy + 5;
        g.drawString(font, tr("События и клик", "Interaction"), cx, y0, 0xFFE8EEF8, false);
        y0 += 13;

        g.drawString(font, "Run:", cx, y0 + 3, MUTED, false);
        y0 = drawField(g, font, mx, my, cx + 28, y0, cw - 28, "runAction", n.runAction, inspectorHits) + 3;

        g.drawString(font, "CSnd:", cx, y0 + 3, MUTED, false);
        y0 = drawField(g, font, mx, my, cx + 28, y0, cw - 28, "clickSound", n.clickSound, inspectorHits) + 3;

        g.drawString(font, "HSnd:", cx, y0 + 3, MUTED, false);
        y0 = drawField(g, font, mx, my, cx + 28, y0, cw - 28, "hoverSound", n.hoverSound, inspectorHits) + 3;

        g.drawString(font, "OnHv:", cx, y0 + 3, MUTED, false);
        y0 = drawField(g, font, mx, my, cx + 28, y0, cw - 28, "hoverRun", n.hoverRun, inspectorHits) + 3;

        g.drawString(font, "Tip:", cx, y0 + 3, MUTED, false);
        y0 = drawField(g, font, mx, my, cx + 28, y0, cw - 28, "tooltip", n.tooltip, inspectorHits) + 3;

        int half = (cw - 4) / 2;
        drawLabeledCompactField(g, font, mx, my, cx, y0, half, "Key", "hotkey", n.hotkey, inspectorHits);
        drawDockBtn(g, font, mx, my, cx + half + 4, y0, cw - half - 4, 14, "Keep Open", "tog:keepOpen",
                tr("Не закрывать меню при клике", "Keep menu open on click"), n.keepOpen, inspectorHits);
        y0 += 17;
        String clLbl = switch (n.clickableOverride) {
            case "true" -> tr("Клик 3D: ДА", "3D Click: YES");
            case "false" -> tr("Клик 3D: НЕТ", "3D Click: NO");
            default -> tr("Клик 3D: Авто", "3D Click: Auto");
        };
        drawDockBtn(g, font, mx, my, cx, y0, cw, 14, clLbl, "tog:clickable",
                tr("Переопределить кликабельность элемента на 3D-экране (Авто / Да / Нет)", "Override 3D clickability (Auto / Yes / No)"),
                !n.clickableOverride.isEmpty(), inspectorHits);
        cy += evCardH + 6;

        // Карточка группы и Drag & Drop (v1.5.0)
        int grpCardH = 56;
        drawDockCard(g, ix, cy, iw, grpCardH);
        int gy = cy + 5;
        g.drawString(font, tr("Группа и Drag & Drop", "Group & Drag & Drop"), cx, gy, 0xFFE8EEF8, false);
        gy += 13;
        g.drawString(font, tr("Гр.:", "Grp:"), cx, gy + 3, MUTED, false);
        gy = drawField(g, font, mx, my, cx + 28, gy, cw - 28, "group", n.group, inspectorHits) + 3;
        int dHalf = (cw - 4) / 2;
        drawDockBtn(g, font, mx, my, cx, gy, dHalf, 15, tr("✥ Drag", "✥ Draggable"), "tog:draggable",
                tr("Позволить игроку перетаскивать элемент / группу мышью (draggable)", "Allow player to drag element / group (draggable)"),
                n.draggable, inspectorHits);
        drawDockBtn(g, font, mx, my, cx + dHalf + 4, gy, cw - dHalf - 4, 15, tr("Ручка", "Handle"), "tog:dragHandle",
                tr("Только этот элемент будет ручкой перетаскивания своей группы (drag_handle)", "Only this element acts as group drag handle (drag_handle)"),
                n.dragHandle, inspectorHits);
        cy += grpCardH + 6;

        // Карточка состояния
        int stCardH = 40;
        drawDockCard(g, ix, cy, iw, stCardH);
        int sy = cy + 5;
        g.drawString(font, tr("Состояние", "State"), cx, sy, 0xFFE8EEF8, false);
        sy += 13;
        int fThird = (cw - 6) / 3;
        drawDockBtn(g, font, mx, my, cx, sy, fThird, 15, "Hidden", "tog:scriptHidden",
                tr("Скрыть элемент при старте экрана (флаг hidden)", "Start element hidden"), n.scriptHidden, inspectorHits);
        drawDockBtn(g, font, mx, my, cx + fThird + 3, sy, fThird, 15, "Disab", "tog:scriptDisabled",
                tr("Неактивный элемент при старте (флаг disabled)", "Start element disabled"), n.scriptDisabled, inspectorHits);
        drawDockBtn(g, font, mx, my, cx + (fThird + 3) * 2, sy, cw - (fThird + 3) * 2, 15, tr("🔒 Блок", "🔒 Lock"), "layer:lock_sel",
                tr("Заблокировать перемещение на холсте", "Lock dragging on canvas"), n.editorLocked, inspectorHits);
        return cy + stCardH + 6;
    }

    private static void drawLabeledCompactField(GuiGraphics g, Font font, int mx, int my,
                                                int x, int y, int w, String lbl, String fieldId, String value,
                                                List<HitBtn> hits) {
        boolean focused = fieldId.equals(focusedField);
        boolean hot = hover(mx, my, x, y, w, 14);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, 14, 3.5f, 0xFF0C111B);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, 14, 3.5f, 1.0f,
                focused ? GOLD : (hot ? ACCENT : 0xFF233046), focused ? GOLD : (hot ? ACCENT : 0xFF233046));
        int lw = font.width(lbl) + 5;
        g.drawString(font, lbl, x + 3, y + 3, 0xFF6B7B94, false);
        int vx = x + lw;
        int vw = Math.max(12, w - lw - 2);
        if (focused) {
            activeField.render(g, font, vx, y, vw, 14, true, "", 0x00000000, 0x00000000, GOLD, MUTED);
            acX = x;
            acY = y + 15;
            acW = Math.max(120, w);
        } else {
            String shown = trimWidth(font, value == null ? "" : value, vw);
            g.drawString(font, shown, vx, y + 3, TEXT, false);
        }
        hits.add(new HitBtn(x, y, w, 14, "field:" + fieldId, null));
    }

    private static void drawStyleSwatch(GuiGraphics g, Font font, int mx, int my,
                                        int x, int y, int w, int h, String label,
                                        int colTop, int colBot, boolean active, String actionId, String pickField) {
        boolean hot = hover(mx, my, x, y, w, h + 11);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, h, 4.5f, 0xFF0B1018);
        // Шашечка прозрачности если нет альфы
        int a1 = (colTop >>> 24) & 0xFF;
        int a2 = (colBot >>> 24) & 0xFF;
        if (a1 < 220 && a2 < 220) {
            for (int cy0 = 2; cy0 < h - 2; cy0 += 4) {
                for (int cx0 = 2; cx0 < w - 2; cx0 += 4) {
                    if (((cx0 + cy0) / 4) % 2 == 0) {
                        g.fill(x + cx0, y + cy0, Math.min(x + w - 2, x + cx0 + 4), Math.min(y + h - 2, y + cy0 + 4), 0xFF1A2233);
                    }
                }
            }
        }
        if (colBot != 0 && a2 > 0) {
            int topC = a1 > 0 ? colTop : colBot;
            NanoVgEngine.nvgFillRoundedGradient(g, x + 1, y + 1, w - 2, h - 2, 3.8f, topC, colBot, false);
        } else if (a1 > 0) {
            NanoVgEngine.nvgFillRoundedSolid(g, x + 1, y + 1, w - 2, h - 2, 3.8f, colTop);
        }
        int brd = active ? ACCENT : (hot ? GOLD : 0xFF283750);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 4.5f, active ? 1.3f : 1.0f, brd, brd);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + h + 3, active ? TEXT : MUTED, false);
        String tip = tr("ЛКМ: выбрать цвет / открыть палитру NanoVG (ПКМ: палитра)", "LMB: select / open NanoVG palette (RMB: palette)");
        if (hot) {
            hoverTip = tip;
            hoverTipX = mx + 8;
            hoverTipY = my + 16;
        }
        inspectorHits.add(new HitBtn(x, y, w, h + 11, "swatch:" + actionId + ":" + pickField, tip));
    }

    private static int drawAnimAccordionRow(GuiGraphics g, Font font, int mx, int my,
                                            int x, int y, int w, int bit, String title, String activeAnim,
                                            String ampField, String ampPillText, boolean isActive) {
        boolean open = (animAccExpanded & (1 << bit)) != 0;
        int pillW = (ampField != null) ? 32 : 0;
        int pillX = x + w - pillW;
        int dotX = (ampField != null ? pillX - 10 : x + w - 8);
        boolean rowHot = hover(mx, my, x, y, Math.max(20, dotX - x + 8), 18);

        g.fill(x, y, x + w, y + 1, 0x55233046);
        if (rowHot) {
            NanoVgEngine.nvgFillRoundedSolid(g, x, y + 1, w, 18, 3.5f, 0x441F2E49);
        }
        g.drawString(font, open ? "▾" : "▸", x + 2, y + 6, open ? GOLD : MUTED, false);
        g.drawString(font, title, x + 11, y + 6, open ? 0xFFF2F6FC : TEXT, false);

        if (activeAnim != null && !activeAnim.isEmpty()) {
            int tagX = x + 11 + font.width(title) + 5;
            int maxTagW = Math.max(0, dotX - tagX - 6);
            if (maxTagW >= 18) {
                g.drawString(font, trimWidth(font, activeAnim, maxTagW), tagX, y + 6, 0xFF64748B, false);
            }
        }

        // Живая точка статуса анимации (зелёная если включена, серая если выкл)
        int dotCol = isActive ? 0xFF34D399 : 0xFF39465E;
        if (isActive) {
            NanoVgEngine.nvgFillCircle(g, dotX + 2.5f, y + 10.0f, 4.5f, 0x4434D399, 0x0034D399);
        }
        NanoVgEngine.nvgFillCircle(g, dotX + 2.5f, y + 10.0f, 2.3f, dotCol, dotCol);

        inspectorHits.add(new HitBtn(x, y + 1, Math.max(20, (ampField != null ? pillX : x + w) - x - 2), 18,
                "anim_acc:" + bit, tr("Раскрыть / свернуть параметры анимации", "Expand / collapse animation settings")));

        // Инлайн-пилюля силы (x1.2) прямо на строке аккордеона!
        if (ampField != null) {
            boolean focused = ampField.equals(focusedField);
            boolean pillHot = hover(mx, my, pillX, y + 3, pillW, 14);
            NanoVgEngine.nvgFillRoundedSolid(g, pillX, y + 3, pillW, 14, 7.0f, focused ? 0xFF142136 : 0xFF0E1522);
            NanoVgEngine.nvgStrokeRoundedRect(g, pillX, y + 3, pillW, 14, 7.0f, 1.0f,
                    focused ? GOLD : (pillHot ? ACCENT : 0xFF233046), focused ? GOLD : (pillHot ? ACCENT : 0xFF233046));
            if (focused) {
                activeField.render(g, font, pillX + 3, y + 3, pillW - 6, 14, true, "", 0x00000000, 0x00000000, GOLD, MUTED);
            } else {
                String txt = trimWidth(font, ampPillText == null ? "x1" : ampPillText, pillW - 6);
                g.drawString(font, txt, pillX + (pillW - font.width(txt)) / 2, y + 6, isActive ? TEXT : MUTED, false);
            }
            if (pillHot) {
                hoverTip = tr("Индивидуальная сила / скорость (нажмите для ввода)", "Per-animation strength / speed (click to edit)");
                hoverTipX = mx - 60;
                hoverTipY = my + 16;
            }
            inspectorHits.add(new HitBtn(pillX, y + 3, pillW, 14, "field:" + ampField, null));
        }
        return y + 21;
    }

    /** Карточка дизайна и типографики (Vanilla / NanoVG, Font, Size, H/V Align, Word Wrap) во вкладке Style. */
    private static int drawDesignAndTypographyCard(GuiGraphics g, Font font, int mx, int my,
                                                   int ix, int cy, int iw, GuiNode n) {
        if ("raw".equals(n.kind)) return cy;
        boolean supportsDesign = !"text".equals(n.kind) && !"image".equals(n.kind)
                && !"entity".equals(n.kind) && !"player".equals(n.kind);
        boolean hasText = "text".equals(n.kind) || "button".equals(n.kind) || "bar".equals(n.kind)
                || "input".equals(n.kind) || "slider".equals(n.kind) || "toggle".equals(n.kind)
                || "list".equals(n.kind) || ("slot".equals(n.kind) && n.slotContent == SlotElement.Content.TEXT);
        if (!supportsDesign && !hasText) return cy;

        int estH = 22 + (supportsDesign ? 18 : 0) + (hasText ? ("list".equals(n.kind) ? 52 : 68) : 0);
        drawDockCard(g, ix, cy, iw, estH);
        int cx = ix + 6, cw = iw - 12;
        int y0 = cy + 5;
        g.drawString(font, hasText ? tr("Дизайн и шрифт", "Design & Font") : tr("Дизайн", "Design"), cx, y0, 0xFFE8EEF8, false);
        y0 += 13;

        if (supportsDesign) {
            g.drawString(font, tr("Стиль:", "Style:"), cx, y0 + 3, MUTED, false);
            int bw = (cw - 38) / 2;
            boolean isNvg = "nanovg".equals(n.design);
            drawDockBtn(g, font, mx, my, cx + 36, y0, bw, 14, tr("Ванила", "Vanilla"), "design:vanilla",
                    tr("Классический стиль Minecraft", "Classic Minecraft style"), !isNvg, inspectorHits);
            drawDockBtn(g, font, mx, my, cx + 38 + bw, y0, cw - 38 - bw, 14, "NanoVG", "design:nanovg",
                    tr("Современный векторный стиль NanoVG", "Modern vector NanoVG style"), isNvg, inspectorHits);
            y0 += 17;
        }
        if (hasText) {
            g.drawString(font, tr("Шрифт:", "Font:"), cx, y0 + 3, MUTED, false);
            String fLbl = NanoVgEngine.shortFontLabel(n.font) + " ▾";
            int fx = cx + 38;
            int fw = Math.max(40, cw - 38);
            drawDockBtn(g, font, mx, my, fx, y0, fw, 14, fLbl, "font_drop:" + fx + ":" + (y0 + 15) + ":" + fw,
                    tr("Выбрать ванильный или загруженный .ttf/.otf шрифт", "Select vanilla or custom .ttf/.otf font"),
                    fontDropdownOpen, inspectorHits);
            y0 += 17;

            g.drawString(font, tr("Разм:", "Size:"), cx, y0 + 3, MUTED, false);
            int fsX = cx + 38;
            int fsW = Math.max(44, cw - 38);
            drawDockBtn(g, font, mx, my, fsX, y0, 14, 14, "-", "step:fontSize:-1",
                    tr("Уменьшить размер шрифта", "Decrease font size"), false, inspectorHits);
            drawField(g, font, mx, my, fsX + 15, y0, Math.max(18, fsW - 30), "fontSize",
                    Integer.toString(n.fontSize > 0 ? n.fontSize : 10), inspectorHits);
            drawDockBtn(g, font, mx, my, fsX + fsW - 14, y0, 14, 14, "+", "step:fontSize:1",
                    tr("Увеличить размер шрифта", "Increase font size"), false, inspectorHits);
            y0 += 17;

            if (!"list".equals(n.kind)) {
                g.drawString(font, "H:", cx, y0 + 3, MUTED, false);
                int hbW = 16;
                int hx = cx + 13;
                drawDockBtn(g, font, mx, my, hx, y0, hbW, 13, "◀", "ha:0", tr("Выравнивание влево", "Align Left"), n.hAlign == ScreenMeta.ALIGN_LEFT, inspectorHits);
                drawDockBtn(g, font, mx, my, hx + hbW + 1, y0, hbW, 13, "▬", "ha:1", tr("По центру", "Align Center"), n.hAlign == ScreenMeta.ALIGN_CENTER, inspectorHits);
                drawDockBtn(g, font, mx, my, hx + (hbW + 1) * 2, y0, hbW, 13, "▶", "ha:2", tr("Вправо", "Align Right"), n.hAlign == ScreenMeta.ALIGN_RIGHT, inspectorHits);

                int vx0 = hx + (hbW + 1) * 3 + 6;
                g.drawString(font, "V:", vx0, y0 + 3, MUTED, false);
                int vx = vx0 + 13;
                drawDockBtn(g, font, mx, my, vx, y0, hbW, 13, "▲", "va:0", tr("Вверх", "Align Top"), n.vAlign == ScreenMeta.VALIGN_TOP, inspectorHits);
                drawDockBtn(g, font, mx, my, vx + hbW + 1, y0, hbW, 13, "═", "va:1", tr("По центру", "Align Middle"), n.vAlign == ScreenMeta.VALIGN_MIDDLE, inspectorHits);
                drawDockBtn(g, font, mx, my, vx + (hbW + 1) * 2, y0, hbW, 13, "▼", "va:2", tr("Вниз", "Align Bottom"), n.vAlign == ScreenMeta.VALIGN_BOTTOM, inspectorHits);
                y0 += 16;
            }

            g.drawString(font, tr("Перен:", "Wrap:"), cx, y0 + 3, MUTED, false);
            int togW = 30;
            boolean wrapOn = n.wrapWidth > 0;
            drawDockBtn(g, font, mx, my, cx + 38, y0, togW, 14, wrapOn ? tr("Вкл", "On") : tr("Вык", "Off"), "tog:wrapWidth",
                    tr("Перенос строк по ширине в пикселях", "Word-wrap boundary in pixels"), wrapOn, inspectorHits);
            int stpX = cx + 40 + togW;
            int stpW = Math.max(44, cw - 40 - togW);
            drawDockBtn(g, font, mx, my, stpX, y0, 12, 14, "-", "step:wrapWidth:-1", null, false, inspectorHits);
            drawField(g, font, mx, my, stpX + 13, y0, Math.max(18, stpW - 26), "wrapWidth",
                    wrapOn ? Integer.toString(n.wrapWidth) : "0", inspectorHits);
            drawDockBtn(g, font, mx, my, stpX + stpW - 12, y0, 12, 14, "+", "step:wrapWidth:1", null, false, inspectorHits);
        }
        return cy + estH + 6;
    }

    /** Содержимое и специфичные свойства конкретного типа элемента во вкладке Layout. */
    private static int renderElementContentSection(GuiGraphics g, Font font, int mx, int my,
                                                   int ix, int cy, int iw, GuiNode n) {
        if ("box".equals(n.kind) || "raw".equals(n.kind)) {
            if ("box".equals(n.kind)) {
                // Быстрый переход к цветам/скруглению во вкладку Style + компактная сводка стиля
                drawDockCard(g, ix, cy, iw, 38);
                int cx = ix + 6, cw = iw - 12;
                g.drawString(font, tr("Быстрый стиль", "Quick Style"), cx, cy + 5, 0xFFE8EEF8, false);
                drawDockBtn(g, font, mx, my, cx, cy + 17, cw, 15,
                        tr("◔ Открыть вкладку Стиль (Цвет / Град / Рамка / Блюр)", "◔ Open Style Tab (Fill / Grad / Border / Blur)"),
                        "itab:1", null, false, inspectorHits);
                return cy + 44;
            }
            return cy;
        }

        int half = (iw - 16) / 2;
        int cx = ix + 6;
        int cw = iw - 12;
        int cardStart = cy;
        // Для компактных типов рисуем аккуратную карточку; для list/player/entity — динамическую секцию с заголовком
        if (!"list".equals(n.kind) && !"player".equals(n.kind) && !"entity".equals(n.kind)) {
            int estH = switch (n.kind) {
                case "text" -> n.marqueeSpeed > 0 ? 74 : 56;
                case "button" -> 58;
                case "image" -> 108;
                case "bar" -> 124;
                case "slot" -> 74;
                case "input" -> 74;
                case "slider" -> 92;
                case "toggle" -> 58;
                default -> 44;
            };
            drawDockCard(g, ix, cardStart, iw, estH);
            cy += 5;
            g.drawString(font, tr("Содержимое", "Content") + " · " + shortKind(n.kind), cx, cy, 0xFFE8EEF8, false);
            cy += 13;
        } else {
            g.drawString(font, tr("Содержимое", "Content") + " · " + shortKind(n.kind), ix + 2, cy, GOLD, false);
            cy += 12;
            cx = ix;
            cw = iw;
            half = (cw - 4) / 2;
        }

        switch (n.kind) {
            case "text" -> {
                g.drawString(font, tr("Текст:", "Text:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 34, cy, cw - 34, "text", n.text, inspectorHits) + 4;
                int thirdT = (cw - 4) / 3;
                drawDockBtn(g, font, mx, my, cx, cy, thirdT, 14, tr("Тень", "Shadow"), "tog:shadow", null, n.shadow, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + thirdT + 2, cy, thirdT, 14, tr("Бегущ.", "Marquee"), "tog:marquee",
                        tr("Бегущая строка (используйте W/H для области обрезки)", "Scrolling marquee ticker"), n.marqueeSpeed > 0, inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + (thirdT + 2) * 2, cy, cw - (thirdT + 2) * 2, "Sc", "scale", fmtNum(n.scale), inspectorHits);
                cy += 17;
                if (n.marqueeSpeed > 0) {
                    cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "W", "w", Math.max(40, n.w), "Spd", "marqueeSpeed", n.marqueeSpeed) + 3;
                }
            }
            case "button" -> {
                g.drawString(font, tr("Текст:", "Label:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 34, cy, cw - 34, "text", n.text, inspectorHits) + 4;
                String bStLbl = tr("Форма: ", "Style: ") + (n.widgetStyle.isEmpty() ? "default" : n.widgetStyle) + " ▾";
                drawDockBtn(g, font, mx, my, cx, cy, cw, 14, bStLbl,
                        "anim_drop:button_style:" + cx + ":" + (cy + 15) + ":" + Math.max(122, cw),
                        tr("Стиль кнопки (default, outline, ghost, neon, pill)", "Button visual style (default, outline, ghost, neon, pill)"),
                        !n.widgetStyle.isEmpty() || "button_style".equals(animDropdownCat), inspectorHits);
                cy += 17;
            }
            case "image" -> {
                g.drawString(font, "Tex:", cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 26, cy, cw - 26, "text", n.text, inspectorHits) + 3;
                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "TW", "texW", n.texW, "TH", "texH", n.texH) + 3;
                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Frm", "frames", n.frames, "FPS", "fps", n.fps) + 3;
                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Cir", "hoverCircle", n.hoverCircle, "Rot", "rotation", (int) Math.round(n.rotation)) + 3;
                drawDockBtn(g, font, mx, my, cx, cy, cw, 14, tr("Следовать за курсором", "Follow cursor"),
                        "tog:followCursor", null, n.followCursor, inspectorHits);
                cy += 17;
            }
            case "bar" -> {
                drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Val", "barValue", n.barValue, inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Max", "barMax", n.barMax, inspectorHits);
                cy += 17;
                g.drawString(font, tr("Текст:", "Text:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 34, cy, cw - 34, "text", n.text, inspectorHits) + 3;
                String shLbl = tr("Форма: ", "Shape: ") + (n.barStyle.isEmpty() ? "rect" : n.barStyle) + " ▾";
                drawDockBtn(g, font, mx, my, cx, cy, half, 14, shLbl,
                        "anim_drop:bar_style:" + cx + ":" + (cy + 15) + ":" + Math.max(122, half),
                        tr("Форма полосы (rect, pill, segmented, chevron, ring, radial, arc, framed)",
                                "Bar shape (rect, pill, segmented, chevron, ring, radial, arc, framed)"),
                        !n.barStyle.isEmpty() || "bar_style".equals(animDropdownCat), inspectorHits);
                BarDirection safeDir = n.barDir == null ? BarDirection.LEFT_TO_RIGHT : n.barDir;
                drawDockBtn(g, font, mx, my, cx + half + 4, cy, cw - half - 4, 14,
                        tr("Напр: ", "Dir: ") + safeDir.name().toLowerCase(Locale.ROOT) + " ▾",
                        "anim_drop:bar_dir:" + (cx + half + 4) + ":" + (cy + 15) + ":" + Math.max(122, cw - half - 4),
                        tr("Направление заполнения (включая radial и ring)", "Fill direction (including radial & ring)"),
                        "bar_dir".equals(animDropdownCat), inspectorHits);
                cy += 17;
                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Segs", "barSegments", n.barSegments, "Thk", "barThickness", n.barThickness) + 3;
                int thirdB = (cw - 4) / 3;
                drawDockBtn(g, font, mx, my, cx, cy, thirdB, 14, tr("Плавн", "Smooth"), "tog:barSmooth",
                        tr("Плавная интерполяция значения полосы", "Smooth value interpolation"), n.barSmooth, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + thirdB + 2, cy, thirdB, 14, tr("Шлейф", "Trail"), "tog:barTrail",
                        tr("Шлейф урона / падения значения", "RPG damage lag trail"), n.barTrail, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + (thirdB + 2) * 2, cy, cw - (thirdB + 2) * 2, 14, tr("Блик", "Shmr"), "tog:barShimmer",
                        tr("Бегущий блик по заполненной части", "Animated shimmer sweep across bar"), n.barShimmer, inspectorHits);
                cy += 16;
                drawDockBtn(g, font, mx, my, cx, cy, thirdB, 14, tr("Полос", "Strp"), "tog:barStripes",
                        tr("Анимированные диагональные полосы", "Animated diagonal stripes"), n.barStripes, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + thirdB + 2, cy, thirdB, 14, tr("Пульс", "Pls<25"), "tog:barPulseLow",
                        tr("Тревожная пульсация при значении ниже 25%", "Warning pulse below 25%"), n.barPulseLow, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + (thirdB + 2) * 2, cy, cw - (thirdB + 2) * 2, 14, tr("Свеч", "Glow"), "tog:barGlow",
                        tr("Внешнее свечение полосы", "Outer neon glow effect"), n.barGlow, inspectorHits);
                cy += 17;
            }
            case "slot" -> {
                SlotElement.Content safeContent = n.slotContent == null ? SlotElement.Content.ITEM : n.slotContent;
                drawDockBtn(g, font, mx, my, cx, cy, half, 14, tr("Тип: ", "Kind: ") + safeContent.name().toLowerCase(Locale.ROOT) + " ▾",
                        "anim_drop:slot_kind:" + cx + ":" + (cy + 15) + ":" + Math.max(110, half),
                        tr("Выбрать тип содержимого слота", "Select slot content kind"),
                        "slot_kind".equals(animDropdownCat), inspectorHits);
                drawDockBtn(g, font, mx, my, cx + half + 4, cy, cw - half - 4, 14, tr("Рамка", "Frame"), "tog:slotFrame", null, n.slotFrame, inspectorHits);
                cy += 17;
                g.drawString(font, tr("Предм:", "Item:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 32, cy, cw - 32, "text", n.text, inspectorHits) + 3;
                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Cnt", "slotCount", n.slotCount, "L", "layer", n.layer) + 3;
            }
            case "input" -> {
                g.drawString(font, tr("Знач:", "Val:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "inputValue", n.inputValue, inspectorHits) + 3;
                g.drawString(font, tr("Подск:", "Hint:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "placeholder", n.placeholder, inspectorHits) + 3;
                String iStLbl = tr("Форма: ", "Style: ") + (n.widgetStyle.isEmpty() ? "default" : n.widgetStyle) + " ▾";
                drawDockBtn(g, font, mx, my, cx, cy, cw, 14, iStLbl,
                        "anim_drop:input_style:" + cx + ":" + (cy + 15) + ":" + Math.max(122, cw),
                        tr("Стиль поля ввода (default, underline, pill, flat)", "Input field style (default, underline, pill, flat)"),
                        !n.widgetStyle.isEmpty() || "input_style".equals(animDropdownCat), inspectorHits);
                cy += 17;
            }
            case "slider" -> {
                g.drawString(font, tr("Подп:", "Lbl:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "text", n.text, inspectorHits) + 3;
                drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Min", "sliderMin", fmtNum(n.sliderMin), inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Max", "sliderMax", fmtNum(n.sliderMax), inspectorHits);
                cy += 17;
                drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Val", "sliderVal", fmtNum(n.sliderVal), inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Stp", "sliderStep", fmtNum(n.sliderStep), inspectorHits);
                cy += 17;
                String sStLbl = tr("Вид: ", "Style: ") + (n.widgetStyle.isEmpty() ? "default" : n.widgetStyle) + " ▾";
                drawDockBtn(g, font, mx, my, cx, cy, cw - 54, 14, sStLbl,
                        "anim_drop:slider_style:" + cx + ":" + (cy + 15) + ":" + Math.max(122, cw - 54),
                        tr("Стиль ползунка (default, pill, thin, neon, ticked)", "Slider style (default, pill, thin, neon, ticked)"),
                        !n.widgetStyle.isEmpty() || "slider_style".equals(animDropdownCat), inspectorHits);
                drawDockBtn(g, font, mx, my, cx + cw - 52, cy, 52, 14,
                        n.sliderShowValue ? tr("Число", "Value") : tr("Скрыт", "NoVal"), "tog:sliderShowValue",
                        tr("Показывать числовое значение на ползунке", "Show numeric value on slider"), n.sliderShowValue, inspectorHits);
                cy += 17;
            }
            case "toggle" -> {
                g.drawString(font, tr("Подп:", "Lbl:"), cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "text", n.text, inspectorHits) + 3;
                drawDockBtn(g, font, mx, my, cx, cy, half, 14,
                        n.toggleChecked ? tr("Вкл: ДА", "On: YES") : tr("Вкл: НЕТ", "On: NO"), "tog:toggleChecked", null, n.toggleChecked, inspectorHits);
                String tStLbl = (n.widgetStyle.isEmpty() ? "switch" : n.widgetStyle) + " ▾";
                drawDockBtn(g, font, mx, my, cx + half + 4, cy, cw - half - 4, 14, tStLbl,
                        "anim_drop:toggle_style:" + (cx + half + 4) + ":" + (cy + 15) + ":" + Math.max(115, cw - half - 4),
                        tr("Вид переключателя (switch, checkbox, pill, led)", "Toggle style (switch, checkbox, pill, led)"),
                        !n.widgetStyle.isEmpty() || "toggle_style".equals(animDropdownCat), inspectorHits);
                cy += 17;
            }
            case "entity", "player" -> {
                boolean isPl = "player".equals(n.kind);
                drawDockBtn(g, font, mx, my, cx, cy, half, 14, tr("Игрок / Скин", "Player / Skin"),
                        "ent_kind:player", tr("Рендер игрока со скином", "Render player with skin"), isPl, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + half + 4, cy, cw - half - 4, 14, tr("Моб / Энтити", "Mob / Entity"),
                        "ent_kind:entity", tr("Рендер любой сущности по ID", "Render any entity by ID"), !isPl, inspectorHits);
                cy += 17;

                if (isPl) {
                    String curSrc = n.text == null ? "" : n.text.strip();
                    boolean isSelfSrc = curSrc.isEmpty() || "%player%".equalsIgnoreCase(curSrc) || "self".equalsIgnoreCase(curSrc);
                    boolean isUrlSrc = curSrc.startsWith("http://") || curSrc.startsWith("https://");
                    boolean isPresetSrc = !isSelfSrc && !isUrlSrc && ClientSkinManager.findPreset(curSrc) != null;
                    boolean isFileSrc = !isSelfSrc && !isUrlSrc && !isPresetSrc
                            && (curSrc.contains(":") || curSrc.contains("/") || curSrc.endsWith(".png"));
                    boolean isNickSrc = !isSelfSrc && !isUrlSrc && !isPresetSrc && !isFileSrc;

                    int swBtn = (cw - 8) / 5;
                    drawDockBtn(g, font, mx, my, cx, cy, swBtn, 13, "Self", "ent_src:self", tr("Скин зрителя (%player%)", "Viewer skin"), isSelfSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (swBtn + 2), cy, swBtn, 13, tr("Ник", "Nick"), "ent_src:nick", tr("По нику игрока", "By nickname"), isNickSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (swBtn + 2) * 2, cy, swBtn, 13, tr("Файл", "File"), "ent_src:file", tr("PNG из resources", "PNG file"), isFileSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (swBtn + 2) * 3, cy, swBtn, 13, "URL", "ent_src:url", tr("Ссылка https://", "HTTPS URL"), isUrlSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (swBtn + 2) * 4, cy, cw - (swBtn + 2) * 4, 13, "Def", "ent_src:preset", tr("define skin", "Skin preset"), isPresetSrc, inspectorHits);
                    cy += 15;

                    g.drawString(font, tr("Скин:", "Skin:"), cx, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, cx + 30, cy, cw - 30, "text", n.text, inspectorHits) + 3;
                    int mw = (cw - 8) / 5;
                    drawDockBtn(g, font, mx, my, cx, cy, mw, 13, "Auto", "ent_mdl:AUTO", tr("Авто Стив/Алекс", "Auto Alex/Steve"), n.entModelStyle == EntityElement.ModelStyle.AUTO, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + mw + 2, cy, mw, 13, "Steve", "ent_mdl:WIDE", tr("Широкие 4px", "Wide 4px"), n.entModelStyle == EntityElement.ModelStyle.WIDE, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (mw + 2) * 2, cy, mw, 13, "Alex", "ent_mdl:SLIM", tr("Тонкие 3px", "Slim 3px"), n.entModelStyle == EntityElement.ModelStyle.SLIM, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (mw + 2) * 3, cy, mw, 13, "Ovrl", "tog:entOverlay", tr("2-й слой скина", "Skin overlay"), n.entOverlay, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (mw + 2) * 4, cy, cw - (mw + 2) * 4, 13, "Alpha", "tog:entTranslucent", tr("Полупрозрачность", "Alpha translucency"), n.entTranslucent, inspectorHits);
                    cy += 16;

                    drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Cape", "entCape", n.entCape, inspectorHits);
                    drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Glow", "entGlow", n.entGlow, inspectorHits);
                    cy += 17;

                    drawLabeledCompactField(g, font, mx, my, cx, cy, cw - 48, "Layr", "entLayers", n.entLayers, inspectorHits);
                    drawLabeledCompactField(g, font, mx, my, cx + cw - 44, cy, 44, "FPS", "entSkinFps",
                            n.entSkinFps > 0 ? Integer.toString(n.entSkinFps) : "0", inspectorHits);
                    cy += 17;

                    g.drawString(font, "Anim:", cx, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, cx + 30, cy, cw - 30, "entAnim", n.entAnim, inspectorHits) + 3;
                } else {
                    g.drawString(font, "Entity:", cx, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, cx + 34, cy, cw - 34, "text", n.text, inspectorHits) + 3;
                    g.drawString(font, "NBT:", cx, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, cx + 26, cy, cw - 26, "entNbt", n.entNbt, inspectorHits) + 3;
                }

                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Scl", "entScale", (int) Math.round(n.entScale), "Yaw", "entYaw", (int) Math.round(n.entYaw)) + 3;
                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Pit", "entPitch", (int) Math.round(n.entPitch), "Rol", "entRoll", (int) Math.round(n.entRoll)) + 4;

                g.drawString(font, tr("Вращ:", "Spin:"), cx, cy + 3, MUTED, false);
                int spX = cx + 32;
                int spBtnW = 22;
                drawDockBtn(g, font, mx, my, spX, cy, spBtnW, 14, "Off", "ent_spin:0", tr("Без вращения", "No spin"), Math.abs(n.entSpinSpeed) < 0.01, inspectorHits);
                drawDockBtn(g, font, mx, my, spX + spBtnW + 2, cy, spBtnW, 14, "↺L", "ent_spin:-1", tr("Влево", "Spin left"), n.entSpinSpeed < -0.01, inspectorHits);
                drawDockBtn(g, font, mx, my, spX + (spBtnW + 2) * 2, cy, spBtnW, 14, "↻R", "ent_spin:1", tr("Вправо", "Spin right"), n.entSpinSpeed > 0.01, inspectorHits);
                int spdX = spX + (spBtnW + 2) * 3 + 2;
                drawField(g, font, mx, my, spdX, cy, Math.max(24, cx + cw - spdX), "entSpinAbs", fmtNum(Math.abs(n.entSpinSpeed)), inspectorHits);
                cy += 17;

                int lkw = (cw - 4) / 3;
                drawDockBtn(g, font, mx, my, cx, cy, lkw, 13, tr("Фикс", "Fixed"), "ent_look:NONE", null, n.entLookMode == EntityElement.LookMode.NONE, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + lkw + 2, cy, lkw, 13, tr("Курсор", "Cursor"), "ent_look:CURSOR", null, n.entLookMode == EntityElement.LookMode.CURSOR, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + (lkw + 2) * 2, cy, cw - (lkw + 2) * 2, 13, tr("Точка", "Point"), "ent_look:POINT", null, n.entLookMode == EntityElement.LookMode.POINT, inspectorHits);
                cy += 15;
                if (n.entLookMode == EntityElement.LookMode.POINT) {
                    cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "LX", "entLookX", n.entLookX, "LY", "entLookY", n.entLookY) + 3;
                }

                int qw = (cw - 6) / 4;
                drawDockBtn(g, font, mx, my, cx, cy, qw, 13, "Walk", "tog:entWalk", null, n.entWalk, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + qw + 2, cy, qw, 13, "Sneak", "tog:entSneaking", null, n.entSneaking, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + (qw + 2) * 2, cy, qw, 13, "Baby", "tog:entBaby", null, n.entBaby, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + (qw + 2) * 3, cy, cw - (qw + 2) * 3, 13, "Clip", "tog:entClip", null, n.entClip, inspectorHits);
                cy += 16;

                drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Hand", "entWeapon", n.entWeapon, inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Helm", "entHelmet", n.entHelmet, inspectorHits);
                cy += 17;
            }
            case "camera", "mirror" -> {
                boolean isMir = "mirror".equals(n.kind);
                drawDockBtn(g, font, mx, my, cx, cy, half, 14, tr("📹 Камера", "📹 Camera"),
                        "cam_mode:camera", tr("Режим камеры наблюдения (CCTV)", "CCTV camera perspective mode"), !isMir, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + half + 4, cy, cw - half - 4, 14, tr("🪞 Зеркало", "🪞 Mirror"),
                        "cam_mode:mirror", tr("Режим плоского зеркала", "Planar mirror perspective mode"), isMir, inspectorHits);
                cy += 17;

                boolean liveOn = ClientPiPCameraEngine.isStudioLivePreview();
                drawDockBtn(g, font, mx, my, cx, cy, cw, 14,
                        liveOn ? tr("👁 Живое превью: ВКЛ", "👁 Live Preview: ON") : tr("👁 Живое превью: ВЫКЛ", "👁 Live Preview: OFF"),
                        "cam_live_toggle", tr("Включить или выключить живой 3D-предпросмотр перспективы на холсте",
                                "Toggle live 3D perspective preview directly on the editor canvas"), liveOn, inspectorHits);
                cy += 17;

                if (isMir) {
                    int mThird = (cw - 4) / 3;
                    String mm = n.camMirrorMode == null ? "auto" : n.camMirrorMode;
                    drawDockBtn(g, font, mx, my, cx, cy, mThird, 13, tr("Авто", "Auto"), "cam_mir_mode:auto",
                            tr("Физическое отражение от плоскости зеркала", "Physical planar reflection"), "auto".equals(mm), inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + mThird + 2, cy, mThird, 13, tr("Смещ.", "Offset"), "cam_mir_mode:offset",
                            tr("Смещение камеры зеркала (dx dy dz: вправо вверх вперёд)", "Mirror camera local offset (dx dy dz)"), "offset".equals(mm), inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (mThird + 2) * 2, cy, cw - (mThird + 2) * 2, 13, tr("Точка", "Point"), "cam_mir_mode:pos",
                            tr("Явные мировые координаты камеры зеркала", "Explicit world camera coordinates"), "pos".equals(mm), inspectorHits);
                    cy += 16;

                    if ("offset".equals(mm)) {
                        g.drawString(font, "Off:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "camOffset", n.camOffset, inspectorHits) + 3;
                        g.drawString(font, "Look:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 30, cy, cw - 30, "camLookAt", n.camLookAt, inspectorHits) + 3;
                        cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Yaw", "camYaw", (int) Math.round(n.camYaw), "Pit", "camPitch", (int) Math.round(n.camPitch)) + 3;
                    } else if ("pos".equals(mm)) {
                        g.drawString(font, "Pos:", cx, cy + 3, MUTED, false);
                        drawField(g, font, mx, my, cx + 28, cy, cw - 52, "camFrom", n.camFrom, inspectorHits);
                        drawDockBtn(g, font, mx, my, cx + cw - 22, cy, 22, 15, "📍", "cam_here",
                                tr("Подставить мои текущие координаты и взгляд", "Fill from my current position & look"), false, inspectorHits);
                        cy += 18;
                        g.drawString(font, "Look:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 30, cy, cw - 30, "camLookAt", n.camLookAt, inspectorHits) + 3;
                        cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Yaw", "camYaw", (int) Math.round(n.camYaw), "Pit", "camPitch", (int) Math.round(n.camPitch)) + 3;
                    }
                } else {
                    g.drawString(font, "From:", cx, cy + 3, MUTED, false);
                    drawField(g, font, mx, my, cx + 30, cy, cw - 54, "camFrom", n.camFrom, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + cw - 22, cy, 22, 15, "📍", "cam_here",
                            tr("Подставить мои текущие координаты и взгляд", "Fill from my current position & look"), false, inspectorHits);
                    cy += 18;
                    g.drawString(font, "Look:", cx, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, cx + 30, cy, cw - 30, "camLookAt", n.camLookAt, inspectorHits) + 3;
                    cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "Yaw", "camYaw", (int) Math.round(n.camYaw), "Pit", "camPitch", (int) Math.round(n.camPitch)) + 3;
                }
                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "FOV", "camFov", (int) Math.round(n.camFov), "FPS", "camFps", n.camFps) + 3;
                drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Res", "camRes", n.camRes, inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Dst", "camMaxDist", fmtNum(n.camMaxDist), inspectorHits);
                cy += 17;
                g.drawString(font, "Lbl:", cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 26, cy, cw - 26, "camLabel", n.camLabel, inspectorHits) + 3;

                String curF = n.camFilter == null ? "none" : n.camFilter.strip().toLowerCase(Locale.ROOT);
                String[][] fOpts = {{"none", "Off"}, {"crt", "CRT"}, {"nightvision", "NV"}, {"thermal", "Thrm"}, {"gray", "Gray"}};
                int fw = (cw - 8) / 5;
                for (int fi = 0; fi < fOpts.length; fi++) {
                    int fx = cx + fi * (fw + 2);
                    int thisW = fi == fOpts.length - 1 ? (cw - fi * (fw + 2)) : fw;
                    drawDockBtn(g, font, mx, my, fx, cy, thisW, 13, fOpts[fi][1], "cam_filter:" + fOpts[fi][0],
                            tr("Видеофильтр: ", "Video filter: ") + fOpts[fi][0], curF.equals(fOpts[fi][0]), inspectorHits);
                }
                cy += 16;
            }
            case "list" -> {
                g.drawString(font, "Hdr:", cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 26, cy, cw - 26, "listHeader", n.listHeader, inspectorHits) + 3;
                g.drawString(font, "From:", cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 30, cy, cw - 30, "listFrom", n.listFrom, inspectorHits) + 3;
                g.drawString(font, "Emp:", cx, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, cx + 26, cy, cw - 26, "listEmptyText", n.listEmptyText, inspectorHits) + 3;

                cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "RowH", "listRowHeight", n.listRowHeight, "Gap", "listSpacing", n.listSpacing) + 3;

                drawLabeledCompactField(g, font, mx, my, cx, cy, 52, "Scl", "listScale", fmtNum(n.listScale), inspectorHits);
                int alX = cx + 56;
                int alW = (cw - 56 - 4) / 3;
                drawDockBtn(g, font, mx, my, alX, cy, alW, 14, "L", "list_align:0", tr("Влево", "Align left"), n.listAlign == ListElement.ALIGN_LEFT, inspectorHits);
                drawDockBtn(g, font, mx, my, alX + alW + 2, cy, alW, 14, "C", "list_align:1", tr("По центру", "Align center"), n.listAlign == ListElement.ALIGN_CENTER, inspectorHits);
                drawDockBtn(g, font, mx, my, alX + (alW + 2) * 2, cy, cw - 56 - (alW + 2) * 2, 14, "R", "list_align:2", tr("Вправо", "Align right"), n.listAlign == ListElement.ALIGN_RIGHT, inspectorHits);
                cy += 17;

                int third = (cw - 4) / 3;
                drawDockBtn(g, font, mx, my, cx, cy, third, 14, n.listHoriz ? "Horiz" : "Vert", "tog:listHoriz", null, n.listHoriz, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + third + 2, cy, third, 14, "Select", "tog:listSelect", null, n.listSelect, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + (third + 2) * 2, cy, cw - (third + 2) * 2, 14, "Scroll", "tog:listScroll", null, !n.listNoScrollbar, inspectorHits);
                cy += 16;

                drawDockBtn(g, font, mx, my, cx, cy, half, 14,
                        n.scriptDisabled ? tr("⊘ Неактив.", "⊘ Inactive") : tr("✓ Активен", "✓ Active"),
                        "tog:scriptDisabled", null, !n.scriptDisabled, inspectorHits);
                drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Cols", "listColumns", n.listColumns, inspectorHits);
                cy += 18;

                // Редактор строк списка
                g.fill(cx, cy, cx + cw, cy + 1, 0x88233046);
                cy += 4;
                g.drawString(font, !n.listFrom.isEmpty()
                        ? tr("Шаблон строки (from):", "Row template:")
                        : tr("Строки списка [", "Rows [") + n.listRows.size() + "]:", cx, cy, GOLD, false);
                cy += 11;

                int b3 = (cw - 10) / 6;
                drawDockBtn(g, font, mx, my, cx, cy, b3 + 8, 13, "+Row", "lrow:add_row", tr("Добавить строку", "Add row"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + b3 + 10, cy, b3 + 6, 13, "+Sep", "lrow:add_sep", tr("Добавить разделитель", "Add separator"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, cx + (b3 + 8) * 2, cy, b3 + 6, 13, "+Emp", "lrow:add_emp", tr("Добавить пустой отступ", "Add empty spacer"), false, inspectorHits);
                int rActX = cx + cw - 42;
                drawDockBtn(g, font, mx, my, rActX, cy, 13, 13, "▲", "lrow:up", tr("Вверх", "Up"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, rActX + 14, cy, 13, 13, "▼", "lrow:down", tr("Вниз", "Down"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, rActX + 28, cy, 14, 13, "×", "lrow:del", tr("Удалить", "Delete"), false, inspectorHits);
                cy += 15;

                if (!n.listRows.isEmpty()) {
                    selectedListRowIdx = Math.max(0, Math.min(selectedListRowIdx, n.listRows.size() - 1));
                    int maxShow = Math.min(n.listRows.size(), 6);
                    int startIdx = Math.max(0, Math.min(selectedListRowIdx - maxShow / 2, n.listRows.size() - maxShow));
                    for (int ri = startIdx; ri < startIdx + maxShow; ri++) {
                        ListRowNode rn = n.listRows.get(ri);
                        String tag = rn.kind == ListElement.RowKind.SEPARATOR ? "─── " + rn.text
                                : (rn.kind == ListElement.RowKind.EMPTY ? tr("[пусто / spacer]", "[empty / spacer]") : rn.text);
                        String rowChip = "#" + (ri + 1) + " " + (tag.isEmpty() ? tr("(без текста)", "(no text)") : tag);
                        drawDockBtn(g, font, mx, my, cx, cy, cw, 13, rowChip, "lrow:sel:" + ri, null,
                                ri == selectedListRowIdx, inspectorHits);
                        cy += 14;
                    }
                    cy += 2;

                    ListRowNode sr = n.listRows.get(selectedListRowIdx);
                    int rThird = (cw - 4) / 3;
                    String kindLbl = sr.kind == ListElement.RowKind.SEPARATOR ? "Sep"
                            : (sr.kind == ListElement.RowKind.EMPTY ? "Empty" : "Row");
                    String stateLbl = sr.state == ListElement.STATE_ACTIVE ? "Active★"
                            : (sr.state == ListElement.STATE_DISABLED ? "Disab⊘" : "Normal");
                    String alLbl = sr.align == ListElement.ALIGN_INHERIT ? "Al:Auto"
                            : ("Al:" + ListElement.alignName(sr.align).substring(0, 1).toUpperCase(Locale.ROOT));
                    drawDockBtn(g, font, mx, my, cx, cy, rThird, 13, kindLbl, "lrow:kind", null, false, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + rThird + 2, cy, rThird, 13, stateLbl, "lrow:state", null, sr.state != ListElement.STATE_NORMAL, inspectorHits);
                    drawDockBtn(g, font, mx, my, cx + (rThird + 2) * 2, cy, cw - (rThird + 2) * 2, 13, alLbl, "lrow:align", null, sr.align != ListElement.ALIGN_INHERIT, inspectorHits);
                    cy += 15;

                    cy = drawStepperRow(g, font, mx, my, cx, cy, cw, "RW", "r_width", sr.customWidth, "RH", "r_height", sr.customHeight) + 3;

                    if (sr.kind != ListElement.RowKind.EMPTY) {
                        g.drawString(font, "Txt:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 24, cy, cw - 24, "r_text", sr.text, inspectorHits) + 3;

                        g.drawString(font, "Fnt:", cx, cy + 3, MUTED, false);
                        String rfLbl = (sr.font.isEmpty() ? tr("Как у списка", "Inherit") : NanoVgEngine.shortFontLabel(sr.font)) + " ▾";
                        int rfx = cx + 24;
                        int rfw = Math.max(40, cw - 24);
                        drawDockBtn(g, font, mx, my, rfx, cy, rfw, 14, rfLbl, "r_font_drop:" + rfx + ":" + (cy + 15) + ":" + rfw,
                                tr("Шрифт этой строки", "Font for this row"), fontDropdownOpen && fontDropdownForRow, inspectorHits);
                        cy += 17;

                        g.drawString(font, "FSz:", cx, cy + 3, MUTED, false);
                        int rfsX = cx + 24;
                        int rfsW = Math.max(44, cw - 24);
                        drawDockBtn(g, font, mx, my, rfsX, cy, 14, 14, "-", "step:r_fontSize:-1", null, false, inspectorHits);
                        drawField(g, font, mx, my, rfsX + 15, cy, Math.max(18, rfsW - 30), "r_fontSize",
                                sr.fontSize > 0 ? Integer.toString(sr.fontSize) : "auto", inspectorHits);
                        drawDockBtn(g, font, mx, my, rfsX + rfsW - 14, cy, 14, 14, "+", "step:r_fontSize:1", null, false, inspectorHits);
                        cy += 17;
                    }
                    if (sr.kind == ListElement.RowKind.NORMAL) {
                        StringBuilder boxBadge = new StringBuilder();
                        if (sr.leftBox.enabled) boxBadge.append("L");
                        if (sr.midBox.enabled) boxBadge.append(boxBadge.isEmpty() ? "M" : "·M");
                        if (sr.rightBox.enabled) boxBadge.append(boxBadge.isEmpty() ? "R" : "·R");
                        if (!sr.widgets.isEmpty()) boxBadge.append(boxBadge.isEmpty() ? "W:" + sr.widgets.size() : "·W" + sr.widgets.size());
                        String modLbl = tr("✦ Конструктор строки", "✦ Row Designer")
                                + (boxBadge.isEmpty() ? "" : " [" + boxBadge + "]");
                        drawDockBtn(g, font, mx, my, cx, cy, cw, 16, modLbl, "lrow:open_modal",
                                tr("Открыть 5-вкладочный конструктор строки: боксы, 3 колонки и 3D-виджеты",
                                        "Open 5-tab row designer: boxes, 3 columns & 3D widgets"),
                                rowModalOpen || sr.hasCustomVisual(), inspectorHits);
                        cy += 19;

                        g.drawString(font, "Mid:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 24, cy, cw - 24, "r_mid", sr.midText, inspectorHits) + 3;

                        g.drawString(font, "Rgt:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 24, cy, cw - 24, "r_right", sr.rightText, inspectorHits) + 3;

                        drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Ico", "r_icon", sr.icon, inspectorHits);
                        drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Hd", "r_head", sr.head, inspectorHits);
                        cy += 17;

                        drawLabeledCompactField(g, font, mx, my, cx, cy, half, "Bdg", "r_badge", sr.badge, inspectorHits);
                        drawLabeledCompactField(g, font, mx, my, cx + half + 4, cy, cw - half - 4, "Bar", "r_bar", sr.barSpec, inspectorHits);
                        cy += 17;

                        g.drawString(font, "Btn:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 24, cy, cw - 24, "r_btn", sr.buttonLabel, inspectorHits) + 3;

                        g.drawString(font, "Run:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 24, cy, cw - 24, "r_run", sr.runAction, inspectorHits) + 3;

                        g.drawString(font, "HSnd:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "r_hsnd", sr.hoverSound, inspectorHits) + 3;

                        g.drawString(font, "OnHv:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 28, cy, cw - 28, "r_hrun", sr.hoverRun, inspectorHits) + 3;

                        g.drawString(font, "Tip:", cx, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, cx + 24, cy, cw - 24, "r_tooltip", sr.tooltip, inspectorHits) + 3;

                        drawDockBtn(g, font, mx, my, cx, cy, cw, 13, "Row Keep Open", "lrow:keep",
                                tr("Не закрывать экран при клике по этой строке", "Keep screen open on row click"),
                                sr.keepOpen, inspectorHits);
                        cy += 16;
                    }
                }
            }
        }
        return cy + 4;
    }

    private static int drawStepperRow(GuiGraphics g, Font font, int mx, int my,
                                      int x, int y, int w,
                                      String lbl1, String field1, int val1,
                                      String lbl2, String field2, int val2) {
        int half = (w - 4) / 2;
        drawSingleStepper(g, font, mx, my, x, y, half, lbl1, field1, val1);
        drawSingleStepper(g, font, mx, my, x + half + 4, y, half, lbl2, field2, val2);
        return y + 14;
    }

    private static void drawSingleStepper(GuiGraphics g, Font font, int mx, int my,
                                          int x, int y, int w, String lbl, String field, int val) {
        g.drawString(font, lbl + ":", x, y + 3, MUTED, false);
        int lw = font.width(lbl + ":") + 2;
        drawDockBtn(g, font, mx, my, x + lw, y, 12, 14, "-", "step:" + field + ":-1", null, false, inspectorHits);
        int fw = Math.max(20, w - lw - 26);
        drawField(g, font, mx, my, x + lw + 13, y, fw, field, Integer.toString(val), inspectorHits);
        drawDockBtn(g, font, mx, my, x + w - 12, y, 12, 14, "+", "step:" + field + ":1", null, false, inspectorHits);
    }

    private static int drawColorSection(GuiGraphics g, Font font, int mx, int my,
                                        int x, int y, int w, String field, int colorVal) {
        // Квадратик текущего цвета (клик -> открыть NanoVG-палитру) + кнопка 🎨 + текстовое поле #AARRGGBB
        g.fill(x, y, x + 14, y + 14, 0xFF000000);
        if ((colorVal >>> 24) > 0) {
            g.fill(x + 1, y + 1, x + 13, y + 13, colorVal);
        }
        boolean pickerActive = field.equals(colorPickerField);
        boolean sqHot = hover(mx, my, x, y, 14, 14);
        border(g, x, y, 14, 14, pickerActive || sqHot ? GOLD : EDGE_HOT);
        inspectorHits.add(new HitBtn(x, y, 14, 14, "cpick:" + field,
                tr("Открыть палитру NanoVG (цвет элемента без перезаписи слотов)",
                        "Open NanoVG palette (element color without overwriting slots)")));

        drawDockBtn(g, font, mx, my, x + 16, y, 14, 14, "🎨", "cpick:" + field,
                tr("Палитра NanoVG", "NanoVG Palette"),
                pickerActive, inspectorHits);

        String hexStr = (colorVal == 0 || (colorVal >>> 24) == 0) ? "#00000000" : formatHexColor(colorVal, true);
        drawField(g, font, mx, my, x + 32, y, Math.max(30, w - 32), field, hexStr, inspectorHits);
        int cy = y + 16;

        // 10 индивидуальных клиентских слотов за сеанс (меняется ТОЛЬКО тот слот, на который нажали для настройки)
        int cols = COLOR_SLOT_COUNT;
        int gap = 1;
        int sw = Math.max(10, (w - (cols - 1) * gap) / cols);
        for (int i = 0; i < cols; i++) {
            int sx = x + i * (sw + gap);
            boolean has = COLOR_SLOT_USED[i];
            boolean isSelSlot = i == activeColorSlot;
            int sc = has ? COLOR_SLOTS[i] : 0;
            g.fill(sx, cy, sx + sw, cy + 11, has ? sc : 0xFF0C121D);
            if (!has) {
                g.fill(sx + sw / 2, cy + 4, sx + sw / 2 + 1, cy + 7, 0x558A96AA);
                g.fill(sx + sw / 2 - 1, cy + 5, sx + sw / 2 + 2, cy + 6, 0x558A96AA);
            }
            boolean hot = hover(mx, my, sx, cy, sw, 11);
            int brdCol = isSelSlot ? GOLD : (hot ? ACCENT : EDGE);
            border(g, sx, cy, sw, 11, brdCol);
            if (isSelSlot) {
                g.fill(sx + 1, cy - 1, sx + sw - 1, cy, GOLD);
            }
            String tip = has
                    ? tr("Слот #" + (i + 1) + " (" + formatHexColor(sc, true) + ") — ЛКМ: выбрать/применить, повторный клик/ПКМ: настроить",
                    "Slot #" + (i + 1) + " (" + formatHexColor(sc, true) + ") — LMB: select/apply, click again/RMB: edit")
                    : tr("Пустой слот #" + (i + 1) + " — нажмите, чтобы настроить цвет именно этого слота",
                    "Empty slot #" + (i + 1) + " — click to configure this slot's color");
            inspectorHits.add(new HitBtn(sx, cy, sw, 11, "cslot:" + field + ":" + i, tip));
        }
        return cy + 13;
    }

    private static void renderColorPickerPopup(GuiGraphics g, Font font, GuiNode n, int mx, int my) {
        int pw = 172;
        int ph = 240;
        if (rowModalOpen) {
            int prefX = (rmX + rmW + 6 + pw <= viewX + viewW - 4) ? (rmX + rmW + 6) : (rmX - pw - 6);
            cpX = Math.max(viewX + 4, Math.min(prefX, viewX + viewW - pw - 4));
            cpY = Math.max(viewY + TOP_BAR_H + 4, Math.min(rmY + 12, viewY + viewH - ph - 4));
        } else {
            cpX = Math.max(viewX + 4, Math.min(inspectorDock.x - pw - 6, viewX + viewW - pw - 4));
            cpY = Math.max(viewY + TOP_BAR_H + 4, Math.min(inspectorDock.y + 32, viewY + viewH - ph - 4));
        }

        NanoVgEngine.nvgDropShadow(g, cpX, cpY, pw, ph, 7f, 6f, 2f, 0x77000000);
        NanoVgEngine.nvgFillRoundedGradient(g, cpX, cpY, pw, ph, 7f, 0xFA121928, 0xFA0C111C, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, cpX, cpY, pw, ph, 7f, 1.1f, EDGE_HOT, EDGE);

        String hdrTxt = activeColorSlot >= 0
                ? tr("NanoVG · Слот #", "NanoVG · Slot #") + (activeColorSlot + 1)
                : tr("Палитра NanoVG", "NanoVG Palette");
        g.drawString(font, hdrTxt, cpX + 8, cpY + 6, GOLD, false);
        boolean closeHot = hover(mx, my, cpX + pw - 16, cpY + 4, 12, 12);
        g.drawString(font, "×", cpX + pw - 13, cpY + 5, closeHot ? RED : MUTED, false);

        // 1. SV-квадрат (Saturation x Brightness)
        int svX = cpX + 8;
        int svY = cpY + 20;
        int svW = 118;
        int svH = 84;
        int step = 3;
        for (int py = 0; py < svH; py += step) {
            float b = 1.0f - (float) py / Math.max(1, svH - 1);
            for (int px = 0; px < svW; px += step) {
                float s = (float) px / Math.max(1, svW - 1);
                int rgb = java.awt.Color.HSBtoRGB(cpHue, s, b) | 0xFF000000;
                g.fill(svX + px, svY + py, Math.min(svX + svW, svX + px + step), Math.min(svY + svH, svY + py + step), rgb);
            }
        }
        border(g, svX, svY, svW, svH, EDGE_HOT);
        int curSvX = svX + Math.round(cpSat * (svW - 1));
        int curSvY = svY + Math.round((1f - cpBri) * (svH - 1));
        border(g, curSvX - 2, curSvY - 2, 5, 5, 0xFFFFFFFF);

        // 2. Полоса оттенка (Hue)
        int hueX = svX + svW + 6;
        int hueW = 14;
        for (int py = 0; py < svH; py += 2) {
            float h = (float) py / Math.max(1, svH - 1);
            int rgb = java.awt.Color.HSBtoRGB(h, 1f, 1f) | 0xFF000000;
            g.fill(hueX, svY + py, hueX + hueW, Math.min(svY + svH, svY + py + 2), rgb);
        }
        border(g, hueX, svY, hueW, svH, EDGE_HOT);
        int curHY = svY + Math.round(cpHue * (svH - 1));
        g.fill(hueX - 1, curHY - 1, hueX + hueW + 1, curHY + 1, 0xFFFFFFFF);

        // 3. Полоса прозрачности (Alpha)
        int alpX = hueX + hueW + 5;
        int alpW = 13;
        int pureRgb = java.awt.Color.HSBtoRGB(cpHue, cpSat, cpBri) & 0x00FFFFFF;
        for (int py = 0; py < svH; py += 2) {
            float a = 1.0f - (float) py / Math.max(1, svH - 1);
            int col = (Math.round(a * 255f) << 24) | pureRgb;
            g.fill(alpX, svY + py, alpX + alpW, Math.min(svY + svH, svY + py + 2), col);
        }
        border(g, alpX, svY, alpW, svH, EDGE_HOT);
        int curAY = svY + Math.round((1f - cpAlpha) * (svH - 1));
        g.fill(alpX - 1, curAY - 1, alpX + alpW + 1, curAY + 1, 0xFFFFFFFF);

        // 3.5. 10 слотов прямо внутри окна палитры — клик переключает настраиваемый слот без перезаписи остальных
        int slY = svY + svH + 6;
        int slW = 14;
        for (int i = 0; i < COLOR_SLOT_COUNT; i++) {
            int sx = cpX + 8 + i * (slW + 2);
            boolean has = COLOR_SLOT_USED[i];
            boolean act = i == activeColorSlot;
            g.fill(sx, slY, sx + slW, slY + 11, has ? COLOR_SLOTS[i] : 0xFF0B101A);
            border(g, sx, slY, slW, 11, act ? GOLD : (hover(mx, my, sx, slY, slW, 11) ? ACCENT : EDGE));
        }

        // 4. Базовые цвета ванильного Minecraft (&0 - &f)
        int vanY = slY + 15;
        g.drawString(font, tr("Ванильные (&0–&f):", "Vanilla (&0–&f):"), cpX + 8, vanY, MUTED, false);
        int gridY = vanY + 11;
        int cw = 18;
        int ch = 15;
        for (int i = 0; i < VANILLA_COLORS.length; i++) {
            int vx = cpX + 8 + (i % 8) * (cw + 2);
            int vy = gridY + (i / 8) * (ch + 2);
            int vc = VANILLA_COLORS[i];
            boolean vHot = hover(mx, my, vx, vy, cw, ch);
            g.fill(vx, vy, vx + cw, vy + ch, vc);
            border(g, vx, vy, cw, ch, vHot ? GOLD : 0xFF2B364A);
            int lum = (((vc >> 16) & 0xFF) * 299 + ((vc >> 8) & 0xFF) * 587 + (vc & 0xFF) * 114) / 1000;
            g.drawString(font, VANILLA_CODES[i], vx + 2, vy + 4, lum > 130 ? 0xFF0A0E15 : 0xFFE8EDF5, false);
        }

        // 5. Текущий код HEX / RGB + кнопки копирования и вставки в текст
        int codeY = gridY + 36;
        int curR = (pureRgb >> 16) & 0xFF;
        int curG = (pureRgb >> 8) & 0xFF;
        int curB = pureRgb & 0xFF;
        String hexTag = String.format(Locale.ROOT, "&#%06X", pureRgb);
        String rgbShort = curR + "," + curG + "," + curB;
        g.fill(cpX + 8, codeY, cpX + 20, codeY + 11, 0xFF000000 | pureRgb);
        border(g, cpX + 8, codeY, 12, 11, EDGE_HOT);
        g.drawString(font, hexTag + "  " + rgbShort, cpX + 24, codeY + 2, TEXT, false);

        int btnY = codeY + 14;
        int bW1 = 48, bW2 = 48, bW3 = pw - 16 - bW1 - bW2 - 6;
        int bX1 = cpX + 8;
        int bX2 = bX1 + bW1 + 3;
        int bX3 = bX2 + bW2 + 3;
        boolean hHex = hover(mx, my, bX1, btnY, bW1, 14);
        boolean hRgb = hover(mx, my, bX2, btnY, bW2, 14);
        boolean hIns = hover(mx, my, bX3, btnY, bW3, 14);
        g.fill(bX1, btnY, bX1 + bW1, btnY + 14, hHex ? ROW_SEL : ROW_BG);
        border(g, bX1, btnY, bW1, 14, hHex ? ACCENT : EDGE);
        g.drawCenteredString(font, "HEX", bX1 + bW1 / 2, btnY + 3, hHex ? GOLD : TEXT);

        g.fill(bX2, btnY, bX2 + bW2, btnY + 14, hRgb ? ROW_SEL : ROW_BG);
        border(g, bX2, btnY, bW2, 14, hRgb ? ACCENT : EDGE);
        g.drawCenteredString(font, "RGB", bX2 + bW2 / 2, btnY + 3, hRgb ? GOLD : TEXT);

        g.fill(bX3, btnY, bX3 + bW3, btnY + 14, hIns ? ROW_SEL : ROW_BG);
        border(g, bX3, btnY, bW3, 14, hIns ? GREEN : EDGE);
        g.drawCenteredString(font, tr("+Текст", "+Text"), bX3 + bW3 / 2, btnY + 3, hIns ? GREEN : TEXT);

        // Кнопка прозрачного сброса (0x00000000)
        int clrY = btnY + 18;
        boolean clrHot = hover(mx, my, cpX + 8, clrY, pw - 16, 13);
        g.fill(cpX + 8, clrY, cpX + pw - 8, clrY + 13, clrHot ? ROW_HOT : ROW_BG);
        border(g, cpX + 8, clrY, pw - 16, 13, clrHot ? RED : EDGE);
        g.drawCenteredString(font, tr("Сбросить / Прозрачный", "Clear / Transparent"), cpX + pw / 2, clrY + 3, clrHot ? RED : MUTED);
    }

    private static void renderFontDropdown(GuiGraphics g, Font font, GuiNode n, int mx, int my) {
        fontDropHits.clear();
        List<String> fonts = NanoVgEngine.availableFonts();
        int vis = Math.min(10, fonts.size());
        fontDropMaxScroll = Math.max(0, fonts.size() - vis);
        fontDropScroll = Math.max(0, Math.min(fontDropScroll, fontDropMaxScroll));
        int dw = Math.max(120, fontDropW);
        int dh = vis * 14 + 4;
        int dx = Math.max(viewX + 4, Math.min(fontDropX, viewX + viewW - dw - 4));
        int dy = Math.max(viewY + TOP_BAR_H + 2, Math.min(fontDropY, viewY + viewH - dh - 4));

        g.fill(dx + 2, dy + 2, dx + dw + 2, dy + dh + 2, 0x66000000);
        g.fill(dx, dy, dx + dw, dy + dh, 0xFA101622);
        border(g, dx, dy, dw, dh, EDGE_HOT);
        for (int i = 0; i < vis; i++) {
            String fName = fonts.get(fontDropScroll + i);
            int iy = dy + 2 + i * 14;
            String activeFont = n.font;
            if (fontDropdownForRow && !n.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < n.listRows.size()) {
                activeFont = n.listRows.get(selectedListRowIdx).font;
            }
            boolean sel = ("default".equals(fName) && activeFont.isEmpty()) || fName.equalsIgnoreCase(activeFont);
            boolean hot = hover(mx, my, dx + 1, iy, dw - 2, 14);
            if (sel || hot) {
                g.fill(dx + 2, iy, dx + dw - 2, iy + 14, sel ? ROW_SEL : ROW_HOT);
            }
            String tag = NanoVgEngine.isVanillaFont(fName) ? "[MC] " : "[TTF] ";
            int tagCol = NanoVgEngine.isVanillaFont(fName) ? GREEN : ACCENT;
            g.drawString(font, tag, dx + 5, iy + 3, tagCol, false);
            g.drawString(font, trimWidth(font, NanoVgEngine.shortFontLabel(fName), dw - 38), dx + 34, iy + 3, sel ? GOLD : TEXT, false);
            fontDropHits.add(new HitBtn(dx + 1, iy, dw - 2, 14, "pick_font:" + fName, null));
        }
        if (fontDropMaxScroll > 0) {
            fontDropSb.draw(g, dx + dw - 5, dy + 3, 3, Math.max(12, dh - 6), fontDropScroll, fontDropMaxScroll, vis, mx, my);
        } else {
            fontDropSb.reset();
        }
    }

    /** Сбрасывает временные попапы/перетаскивания редактора (например, при восстановлении после сбоя). */
    public static void resetTransientUi() {
        focusedField = null;
        expandedField = null;
        colorPickerField = null;
        cpDragZone = 0;
        fontDropdownOpen = false;
        animDropdownCat = null;
        screenDropdownOpen = false;
        vanillaPickerOpen = false;
        rowModalOpen = false;
        dragMode = DragMode.NONE;
        draggedDock = null;
        ElementRenderer.clearBarAnims();
    }

    private static List<String> animOptionsForCat(String cat) {
        if (cat == null) return List.of();
        String base = cat.startsWith("scr_") ? cat.substring(4) : cat;
        return switch (base) {
            case "hover" -> UiAnimEngine.HOVER_ANIMS;
            case "enter" -> UiAnimEngine.ENTER_ANIMS;
            case "exit" -> UiAnimEngine.EXIT_ANIMS;
            case "idle" -> UiAnimEngine.IDLE_ANIMS;
            case "list" -> UiAnimEngine.LIST_ANIMS;
            case "text", "row_text", "cell_text", "rw_text" -> UiAnimEngine.TEXT_ANIMS;
            case "ease" -> UiAnimEngine.EASINGS;
            case "after" -> {
                List<String> ids = new ArrayList<>();
                ids.add("none");
                ParsedScreenBlock scr = activeScreen();
                GuiNode self = selectedNode();
                if (scr != null) {
                    for (GuiNode other : scr.nodes) {
                        if (other == self || other.id == null || other.id.isBlank()) continue;
                        ids.add(other.id);
                        if (!other.textAnim.isEmpty()) ids.add(other.id + ":text");
                        if (!other.exitAnim.isEmpty() || other.animStayMs > 0) ids.add(other.id + ":exit");
                    }
                }
                yield ids;
            }
            case "bar_dir" -> {
                List<String> dirs = new ArrayList<>();
                for (BarDirection d : BarDirection.values()) dirs.add(d.name().toLowerCase(Locale.ROOT));
                yield dirs;
            }
            case "bar_style" -> List.of("rect", "pill", "segmented", "chevron", "ring", "radial", "arc", "framed");
            case "slider_style" -> List.of("default", "pill", "thin", "neon", "ticked");
            case "toggle_style" -> List.of("switch", "checkbox", "pill", "led");
            case "input_style" -> List.of("default", "underline", "pill", "flat");
            case "button_style" -> List.of("default", "outline", "ghost", "neon", "pill");
            case "slot_kind" -> {
                List<String> ks = new ArrayList<>();
                for (SlotElement.Content c : SlotElement.Content.values()) ks.add(c.name().toLowerCase(Locale.ROOT));
                yield ks;
            }
            default -> List.of();
        };
    }

    private static String currentNodeAnimForCat(GuiNode n, String cat) {
        if (cat == null) return "";
        if (cat.startsWith("scr_")) {
            ParsedScreenBlock scr = activeScreen();
            if (scr == null) return "";
            return switch (cat.substring(4)) {
                case "enter" -> scr.enterAnim;
                case "exit" -> scr.exitAnim;
                case "idle" -> scr.idleAnim;
                case "ease" -> scr.animEase.isEmpty() ? "ease_out" : scr.animEase;
                default -> "";
            };
        }
        if (n == null) return "";
        if ("row_text".equals(cat)) {
            ListRowNode sr = selectedListRow(n);
            return sr == null ? "" : sr.textAnim;
        }
        if ("cell_text".equals(cat)) {
            ListRowNode sr = selectedListRow(n);
            CellBoxNode cb = sr == null ? null : sr.boxForTab(rowModalTab);
            return cb == null ? "" : cb.textAnim;
        }
        if ("rw_text".equals(cat)) {
            RowWidgetNode rw = selectedRowWidget(n);
            return rw == null ? "" : rw.textAnim;
        }
        return switch (cat) {
            case "hover" -> n.hoverAnim;
            case "enter" -> n.enterAnim;
            case "exit" -> n.exitAnim;
            case "idle" -> n.idleAnim;
            case "list" -> n.listAnim;
            case "text" -> n.textAnim;
            case "ease" -> n.animEase.isEmpty() ? "ease_out" : n.animEase;
            case "after" -> n.animAfter;
            case "bar_dir" -> (n.barDir == null ? BarDirection.LEFT_TO_RIGHT : n.barDir).name().toLowerCase(Locale.ROOT);
            case "bar_style" -> n.barStyle.isEmpty() ? "rect" : n.barStyle;
            case "slider_style" -> n.widgetStyle.isEmpty() ? "default" : n.widgetStyle;
            case "toggle_style" -> n.widgetStyle.isEmpty() ? "switch" : n.widgetStyle;
            case "input_style" -> n.widgetStyle.isEmpty() ? "default" : n.widgetStyle;
            case "button_style" -> n.widgetStyle.isEmpty() ? "default" : n.widgetStyle;
            case "slot_kind" -> (n.slotContent == null ? SlotElement.Content.ITEM : n.slotContent).name().toLowerCase(Locale.ROOT);
            default -> "";
        };
    }

    private static ListRowNode selectedListRow(GuiNode n) {
        if (n == null || !"list".equals(n.kind) || n.listRows.isEmpty()) return null;
        int idx = Math.max(0, Math.min(selectedListRowIdx, n.listRows.size() - 1));
        return n.listRows.get(idx);
    }

    private static RowWidgetNode selectedRowWidget(GuiNode n) {
        ListRowNode sr = selectedListRow(n);
        if (sr == null || sr.widgets.isEmpty()) return null;
        int idx = Math.max(0, Math.min(selectedRowWidgetIdx, sr.widgets.size() - 1));
        return sr.widgets.get(idx);
    }

    /** Плавающий 3-колоночный выборщик замены / интерактивного оверлея поверх ванильных меню и HUD-ов (v1.5.3). */
    private static void renderVanillaPickerPopup(GuiGraphics g, Font font, ParsedScreenBlock scr, int mx, int my) {
        vanillaPickerHits.clear();
        int halfMenus = (VANILLA_MENU_TARGETS.length + 1) / 2;
        int rows = Math.max(halfMenus, VANILLA_HUD_TARGETS.length);
        int rowH = 14;
        vpW = Math.min(viewW - 12, 412);
        vpH = 50 + rows * rowH + 22;
        int prefX = paletteDock.x + paletteDock.w + 6;
        if (prefX + vpW > viewX + viewW - 4) {
            prefX = Math.max(viewX + 4, viewX + (viewW - vpW) / 2);
        }
        vpX = prefX;
        vpY = Math.max(viewY + TOP_BAR_H + 4, Math.min(paletteDock.y + 18, viewY + viewH - vpH - 4));

        NanoVgEngine.nvgFillRoundedSolid(g, vpX + 3, vpY + 4, vpW, vpH, 8.0f, 0x70000000);
        NanoVgEngine.nvgFillRoundedGradient(g, vpX, vpY, vpW, vpH, 8.0f, 0xFA111826, 0xFA0B101A, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, vpX, vpY, vpW, vpH, 8.0f, 1.0f, EDGE_HOT, EDGE_HOT);

        g.drawString(font, tr("Ванильные меню & HUD (Превью 1:1)", "Vanilla Menus & HUD (1:1 Preview)"), vpX + 10, vpY + 6, GOLD, false);
        String hintTxt = tr("Клик = привязать · [+] = шаблон", "Click = bind · [+] = preset");
        g.drawString(font, hintTxt, vpX + vpW - 8 - font.width(hintTxt), vpY + 6, MUTED, false);

        // Верхняя полоса режима: [Замена меню] | [+ Оверлей поверх меню] | [👁 Фон 1:1]
        int barY = vpY + 18;
        int bw1 = (vpW - 24) * 36 / 100;
        int bw2 = (vpW - 24) * 40 / 100;
        int bw3 = (vpW - 24) - bw1 - bw2;
        drawDockBtn(g, font, mx, my, vpX + 8, barY, bw1, 14,
                tr("⇄ Замена меню", "⇄ Replace Menu"), "vp:mode_replace",
                tr("Отменяет ванильное меню (cancel event) и открывает ваше", "Cancels vanilla menu and opens yours"),
                !vanillaPickerOverlay, vanillaPickerHits);
        drawDockBtn(g, font, mx, my, vpX + 8 + bw1 + 4, barY, bw2, 14,
                tr("＋ Оверлей поверх", "＋ Overlay on Top"), "vp:mode_overlay",
                tr("Оставляет ванильное меню открытым и добавляет ваши кнопки/панели поверх (overlay screen)",
                        "Keeps live vanilla menu open and adds interactive panels on top (overlay screen)"),
                vanillaPickerOverlay, vanillaPickerHits);
        drawDockBtn(g, font, mx, my, vpX + 8 + bw1 + 4 + bw2 + 4, barY, bw3, 14,
                showVanillaBackdrop ? tr("👁 Превью: ВКЛ", "👁 Preview: ON") : tr("👁 Превью: ВЫКЛ", "👁 Preview: OFF"),
                "vp:toggle_bg",
                tr("Отображать 1:1 макет ванильного меню на холсте редактора", "Show 1:1 vanilla menu mockup on canvas"),
                showVanillaBackdrop, vanillaPickerHits);

        int colW = (vpW - 28) / 3;
        int c1x = vpX + 8;
        int c2x = c1x + colW + 6;
        int c3x = c2x + colW + 6;
        int headY = barY + 18;
        g.drawString(font, tr("Меню и Настройки", "Menus & Options"), c1x, headY, 0xFF7DD3FC, false);
        g.drawString(font, tr("Контейнеры / Мир", "Containers / World"), c2x, headY, 0xFF7DD3FC, false);
        g.drawString(font, tr("HUD / Оверлеи", "HUD / Overlays"), c3x, headY, 0xFFFDE68A, false);

        int y0 = headY + 12;
        for (int i = 0; i < VANILLA_MENU_TARGETS.length; i++) {
            VanillaTargetSpec sp = VANILLA_MENU_TARGETS[i];
            int colX = (i < halfMenus) ? c1x : c2x;
            int rowIdx = (i < halfMenus) ? i : (i - halfMenus);
            drawVanillaPickerRow(g, font, mx, my, colX, y0 + rowIdx * rowH, colW, rowH - 2, sp, sp.id.equals(scr.vanillaReplace));
        }
        for (int i = 0; i < VANILLA_HUD_TARGETS.length; i++) {
            VanillaTargetSpec sp = VANILLA_HUD_TARGETS[i];
            drawVanillaPickerRow(g, font, mx, my, c3x, y0 + i * rowH, colW, rowH - 2, sp, sp.id.equals(scr.vanillaReplace));
        }

        int footY = vpY + vpH - 19;
        drawDockBtn(g, font, mx, my, vpX + 8, footY, vpW - 16, 14,
                tr("✕ Снять привязку к ванильному UI", "✕ Clear Vanilla UI Binding"),
                "vp:clear", tr("Отключить привязку к ванильному UI для этого экрана", "Detach vanilla UI binding"),
                scr.vanillaReplace.isEmpty(), vanillaPickerHits);
    }

    /**
     * 1:1 визуальный макет ванильного меню Minecraft прямо на холсте GUI-редактора (v1.5.3).
     * Использует точные ванильные размеры (176×166 для инвентаря/верстака/печи/наковальни,
     * 176×168 для сундука, 276×166 для торговца, 195×136 для креатива, кнопки 200×20 для ESC/Настроек и т.д.).
     */
    private static void renderVanillaMenuPreview(GuiGraphics g, Font font, String targetId, int vw, int vh, boolean overlayMode) {
        if (targetId == null || targetId.isEmpty()) return;
        String id = targetId.toLowerCase(Locale.ROOT);

        // Затемнение позади ванильного экрана (кроме HUD)
        if (!isVanillaHudTarget(id) && !"chat".equals(id)) {
            g.fillGradient(0, 0, vw, vh, 0x72101010, 0x82101010);
        }

        switch (id) {
            case "inventory" -> {
                int gw = 176, gh = 166;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                // 4 слота брони слева
                for (int i = 0; i < 4; i++) drawVanillaSlot(g, gx + 7, gy + 7 + i * 18);
                // Чёрное окошко модели игрока (49×70)
                g.fill(gx + 26, gy + 8, gx + 75, gy + 78, 0xFF000000);
                border(g, gx + 25, gy + 7, 51, 72, 0xFF555555);
                g.drawString(font, "👤", gx + 47, gy + 38, 0xFF64748B, false);
                // Слот левой руки (offhand)
                drawVanillaSlot(g, gx + 76, gy + 61);
                // Крафт 2×2 + стрелка + результат
                g.drawString(font, tr("Крафт", "Crafting"), gx + 97, gy + 7, 0xFF404040, false);
                for (int r = 0; r < 2; r++) {
                    for (int c = 0; c < 2; c++) {
                        drawVanillaSlot(g, gx + 97 + c * 18, gy + 17 + r * 18);
                    }
                }
                g.drawString(font, "→", gx + 137, gy + 30, 0xFF555555, false);
                drawVanillaSlot(g, gx + 153, gy + 27);
                // Кнопка книги рецептов
                g.fill(gx + 104, gy + 61, gx + 124, gy + 79, 0xFF3E8E41);
                border(g, gx + 104, gy + 61, 20, 18, 0xFF1F4E21);
                // Инвентарь 3×9 + хотбар 1×9
                drawVanillaPlayerInvSlots(g, gx + 7, gy + 83);
            }
            case "creative_inventory" -> {
                int gw = 195, gh = 136;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                // Верхние вкладки
                for (int t = 0; t < 6; t++) {
                    drawVanillaPanel(g, gx + t * 28, gy - 26, 26, 28);
                }
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.drawString(font, tr("Креатив", "Creative Mode"), gx + 8, gy + 6, 0xFF404040, false);
                for (int r = 0; r < 5; r++) {
                    for (int c = 0; c < 9; c++) {
                        drawVanillaSlot(g, gx + 8 + c * 18, gy + 17 + r * 18);
                    }
                }
                // Скроллбар справа
                g.fill(gx + 175, gy + 18, gx + 187, gy + 128, 0xFF8B8B8B);
                g.fill(gx + 176, gy + 19, gx + 186, gy + 34, 0xFFD0D0D0);
                // Хотбар внизу
                for (int c = 0; c < 9; c++) drawVanillaSlot(g, gx + 8 + c * 18, gy + 111);
            }
            case "chest" -> {
                int gw = 176, gh = 168;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.drawString(font, tr("Сундук", "Chest"), gx + 8, gy + 6, 0xFF404040, false);
                for (int r = 0; r < 3; r++) {
                    for (int c = 0; c < 9; c++) {
                        drawVanillaSlot(g, gx + 7 + c * 18, gy + 17 + r * 18);
                    }
                }
                g.drawString(font, tr("Инвентарь", "Inventory"), gx + 8, gy + 74, 0xFF404040, false);
                drawVanillaPlayerInvSlots(g, gx + 7, gy + 84);
            }
            case "crafting" -> {
                int gw = 176, gh = 166;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.drawString(font, tr("Верстак", "Crafting"), gx + 28, gy + 6, 0xFF404040, false);
                for (int r = 0; r < 3; r++) {
                    for (int c = 0; c < 3; c++) {
                        drawVanillaSlot(g, gx + 29 + c * 18, gy + 16 + r * 18);
                    }
                }
                g.drawString(font, "→", gx + 94, gy + 38, 0xFF555555, false);
                drawVanillaSlot(g, gx + 119, gy + 30, 26, 26);
                g.drawString(font, tr("Инвентарь", "Inventory"), gx + 8, gy + 72, 0xFF404040, false);
                drawVanillaPlayerInvSlots(g, gx + 7, gy + 83);
            }
            case "furnace" -> {
                int gw = 176, gh = 166;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.drawString(font, tr("Печь", "Furnace"), gx + 70, gy + 6, 0xFF404040, false);
                drawVanillaSlot(g, gx + 55, gy + 16);
                g.drawString(font, "🔥", gx + 59, gy + 37, 0xFFF59E0B, false);
                drawVanillaSlot(g, gx + 55, gy + 52);
                g.drawString(font, "→", gx + 84, gy + 36, 0xFF555555, false);
                drawVanillaSlot(g, gx + 111, gy + 30, 26, 26);
                drawVanillaPlayerInvSlots(g, gx + 7, gy + 83);
            }
            case "anvil" -> {
                int gw = 176, gh = 166;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.drawString(font, tr("Ремонт и переименование", "Repair & Name"), gx + 60, gy + 6, 0xFF404040, false);
                g.fill(gx + 59, gy + 19, gx + 169, gy + 35, 0xFF222222);
                border(g, gx + 59, gy + 19, 110, 16, 0xFF555555);
                drawVanillaSlot(g, gx + 26, gy + 46);
                g.drawString(font, "+", gx + 54, gy + 51, 0xFF555555, false);
                drawVanillaSlot(g, gx + 75, gy + 46);
                g.drawString(font, "→", gx + 105, gy + 51, 0xFF555555, false);
                drawVanillaSlot(g, gx + 133, gy + 46);
                drawVanillaPlayerInvSlots(g, gx + 7, gy + 83);
            }
            case "enchanting" -> {
                int gw = 176, gh = 166;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.drawString(font, tr("Зачарование", "Enchant"), gx + 12, gy + 5, 0xFF404040, false);
                drawVanillaSlot(g, gx + 14, gy + 46);
                drawVanillaSlot(g, gx + 34, gy + 46);
                for (int r = 0; r < 3; r++) {
                    g.fill(gx + 60, gy + 14 + r * 19, gx + 168, gy + 32 + r * 19, 0xFF7B6E5C);
                    border(g, gx + 60, gy + 14 + r * 19, 108, 18, 0xFF4D4337);
                }
                drawVanillaPlayerInvSlots(g, gx + 7, gy + 83);
            }
            case "villager" -> {
                int gw = 276, gh = 166;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.drawString(font, tr("Торги", "Trades"), gx + 10, gy + 6, 0xFF404040, false);
                for (int r = 0; r < 6; r++) {
                    g.fill(gx + 5, gy + 18 + r * 20, gx + 94, gy + 36 + r * 20, 0xFF8B8B8B);
                    border(g, gx + 5, gy + 18 + r * 20, 89, 18, 0xFF555555);
                }
                drawVanillaSlot(g, gx + 135, gy + 36);
                drawVanillaSlot(g, gx + 161, gy + 36);
                g.drawString(font, "→", gx + 190, gy + 41, 0xFF555555, false);
                drawVanillaSlot(g, gx + 219, gy + 36);
                drawVanillaPlayerInvSlots(g, gx + 107, gy + 83);
            }
            case "pause" -> {
                int cy = vh / 4 + 16;
                int cx = vw / 2;
                String title = tr("Меню игры", "Game Menu");
                g.drawString(font, title, cx - font.width(title) / 2, cy - 22, 0xFFFFFFFF, true);
                drawVanillaBtn(g, font, cx - 102, cy, 204, 20, tr("Вернуться к игре", "Back to Game"));
                drawVanillaBtn(g, font, cx - 102, cy + 24, 98, 20, tr("Достижения", "Advancements"));
                drawVanillaBtn(g, font, cx + 4, cy + 24, 98, 20, tr("Статистика", "Statistics"));
                drawVanillaBtn(g, font, cx - 102, cy + 48, 98, 20, tr("Отзыв", "Give Feedback"));
                drawVanillaBtn(g, font, cx + 4, cy + 48, 98, 20, tr("Баги", "Report Bugs"));
                drawVanillaBtn(g, font, cx - 102, cy + 72, 98, 20, tr("Настройки...", "Options..."));
                drawVanillaBtn(g, font, cx + 4, cy + 72, 98, 20, tr("Открыть для сети", "Open to LAN"));
                drawVanillaBtn(g, font, cx - 102, cy + 96, 204, 20, tr("Выйти в главное меню", "Disconnect"));
            }
            case "options", "controls", "video", "sound", "language", "resource_packs",
                    "skin_customization", "chat_settings", "accessibility", "mouse_settings", "lan" -> {
                int cx = vw / 2;
                int cy = vh / 6 + 12;
                String title = vanillaShortLabel(id);
                g.drawString(font, title, cx - font.width(title) / 2, Math.max(12, cy - 18), 0xFFFFFFFF, true);
                for (int r = 0; r < 5; r++) {
                    drawVanillaBtn(g, font, cx - 155, cy + r * 24, 150, 20, "Option " + (r * 2 + 1));
                    drawVanillaBtn(g, font, cx + 5, cy + r * 24, 150, 20, "Option " + (r * 2 + 2));
                }
                drawVanillaBtn(g, font, cx - 100, Math.min(vh - 28, cy + 132), 200, 20, tr("Готово", "Done"));
            }
            case "chat" -> {
                g.fill(2, vh - 16, vw - 2, vh - 2, 0xBB000000);
                g.drawString(font, "_", 6, vh - 13, 0xFFE0E0E0, false);
                g.fill(2, vh - 110, Math.min(vw - 20, 320), vh - 24, 0x55000000);
                g.drawString(font, "<Player> " + tr("Пример сообщения чата...", "Sample chat message..."), 6, vh - 36, 0xCCFFFFFF, false);
            }
            case "death" -> {
                g.fillGradient(0, 0, vw, vh, 0x60500000, 0x80803030);
                int cx = vw / 2;
                String title = tr("Вы погибли!", "You Died!");
                g.drawString(font, title, cx - font.width(title) / 2, vh / 4, 0xFFFFFFFF, true);
                drawVanillaBtn(g, font, cx - 100, vh / 4 + 72, 200, 20, tr("Возродиться", "Respawn"));
                drawVanillaBtn(g, font, cx - 100, vh / 4 + 96, 200, 20, tr("Главное меню", "Title Screen"));
            }
            case "advancements" -> {
                int gw = 252, gh = 140;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                g.fill(gx + 9, gy + 18, gx + gw - 9, gy + gh - 9, 0xFF1A1F2B);
                g.drawString(font, tr("Достижения", "Advancements"), gx + 10, gy + 6, 0xFF404040, false);
            }
            case "tab" -> {
                int gw = Math.min(vw - 40, 220), gh = 92;
                int gx = (vw - gw) / 2, gy = 10;
                g.fill(gx, gy, gx + gw, gy + gh, 0x99000000);
                for (int r = 0; r < 5; r++) {
                    g.fill(gx + 4, gy + 4 + r * 16, gx + gw - 4, gy + 18 + r * 16, 0x44FFFFFF);
                    g.drawString(font, "Player_" + (r + 1), gx + 18, gy + 7 + r * 16, 0xFFE0E0E0, false);
                }
            }
            case "hud_hotbar", "hud_vitals" -> {
                int hw = 182, hh = 22;
                int hx = (vw - hw) / 2, hy = vh - 22;
                g.fill(hx, hy, hx + hw, hy + hh, 0xAA181818);
                border(g, hx, hy, hw, hh, 0xCC707070);
                for (int i = 0; i < 9; i++) {
                    border(g, hx + 1 + i * 20, hy + 1, 20, 20, i == 0 ? 0xFFFFFFFF : 0x88555555);
                }
                // HP + Food + XP
                g.fill(hx, hy - 7, hx + hw, hy - 2, 0xCC1B431E);
                g.fill(hx, hy - 7, hx + hw * 2 / 3, hy - 2, 0xCC80FF20);
                g.drawString(font, "❤❤❤❤❤❤❤❤❤❤", hx, hy - 18, 0xFFEF4444, true);
            }
            default -> {
                int gw = 220, gh = 140;
                int gx = (vw - gw) / 2, gy = (vh - gh) / 2;
                drawVanillaPanel(g, gx, gy, gw, gh);
                String t = vanillaShortLabel(id);
                g.drawString(font, t, gx + (gw - font.width(t)) / 2, gy + 8, 0xFF404040, false);
            }
        }

        // Ненавязчивая метка-подсказка в верхнем левом углу виртуального холста
        String badge = (overlayMode ? tr("Ванила 1:1 (Оверлей): ", "Vanilla 1:1 (Overlay): ")
                : tr("Ванила 1:1 (Замена): ", "Vanilla 1:1 (Replace): ")) + vanillaShortLabel(id);
        int bw = font.width(badge) + 10;
        g.fill(4, 4, 4 + bw, 16, 0xAA0B1220);
        border(g, 4, 4, bw, 12, overlayMode ? 0xCC22C55E : 0xCC38BDF8);
        g.drawString(font, badge, 9, 6, overlayMode ? 0xFF86EFAC : 0xFF7DD3FC, false);
    }

    private static void drawVanillaPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xE6C6C6C6);
        g.fill(x, y, x + w, y + 2, 0xE6FFFFFF);
        g.fill(x, y, x + 2, y + h, 0xE6FFFFFF);
        g.fill(x, y + h - 2, x + w, y + h, 0xE6555555);
        g.fill(x + w - 2, y, x + w, y + h, 0xE6555555);
        border(g, x - 1, y - 1, w + 2, h + 2, 0xCC000000);
    }

    private static void drawVanillaSlot(GuiGraphics g, int x, int y) {
        drawVanillaSlot(g, x, y, 18, 18);
    }

    private static void drawVanillaSlot(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xDD8B8B8B);
        g.fill(x, y, x + w - 1, y + 1, 0xDD373737);
        g.fill(x, y, x + 1, y + h - 1, 0xDD373737);
        g.fill(x + 1, y + h - 1, x + w, y + h, 0xDDFFFFFF);
        g.fill(x + w - 1, y + 1, x + w, y + h, 0xDDFFFFFF);
    }

    private static void drawVanillaPlayerInvSlots(GuiGraphics g, int sx, int sy) {
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                drawVanillaSlot(g, sx + c * 18, sy + r * 18);
            }
        }
        for (int c = 0; c < 9; c++) {
            drawVanillaSlot(g, sx + c * 18, sy + 58);
        }
    }

    private static void drawVanillaBtn(GuiGraphics g, Font font, int x, int y, int w, int h, String label) {
        g.fill(x, y, x + w, y + h, 0xCC6E6E6E);
        g.fill(x, y, x + w, y + 1, 0xCCAAAAAA);
        g.fill(x, y, x + 1, y + h, 0xCCAAAAAA);
        g.fill(x, y + h - 2, x + w, y + h, 0xCC3C3C3C);
        g.fill(x + w - 1, y, x + w, y + h, 0xCC3C3C3C);
        border(g, x - 1, y - 1, w + 2, h + 2, 0xCC000000);
        String t = trimWidth(font, label, w - 8);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2, 0xFFE0E0E0, true);
    }

    private static void drawVanillaPickerRow(GuiGraphics g, Font font, int mx, int my,
                                             int x, int y, int w, int h, VanillaTargetSpec sp, boolean selected) {
        int plusW = 16;
        int mainW = w - plusW - 2;
        boolean hotMain = hover(mx, my, x, y, mainW, h);
        boolean hotPlus = hover(mx, my, x + mainW + 2, y, plusW, h);
        int bg = selected ? 0xFF1A2D46 : (hotMain ? 0xFF182234 : 0xFF0E1522);
        int bd = selected ? GOLD : (hotMain ? ACCENT : 0xFF222E42);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, mainW, h, 4.0f, bg);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, mainW, h, 4.0f, 1.0f, bd, bd);
        String lbl = trimWidth(font, tr(sp.ru, sp.en), mainW - 8);
        g.drawString(font, lbl, x + 5, y + (h - 7) / 2, selected ? 0xFFFDE68A : TEXT, false);
        vanillaPickerHits.add(new HitBtn(x, y, mainW, h, "vp:bind:" + sp.id,
                tr("Привязать текущий экран/HUD к: " + sp.ru, "Bind current screen/HUD to: " + sp.en)));

        int px = x + mainW + 2;
        NanoVgEngine.nvgFillRoundedSolid(g, px, y, plusW, h, 4.0f, hotPlus ? 0xFF1E3A5F : 0xFF121A2A);
        NanoVgEngine.nvgStrokeRoundedRect(g, px, y, plusW, h, 4.0f, 1.0f, hotPlus ? ACCENT : 0xFF233046, hotPlus ? ACCENT : 0xFF233046);
        g.drawString(font, "+", px + (plusW - font.width("+")) / 2, y + (h - 7) / 2, hotPlus ? 0xFF7DD3FC : MUTED, false);
        vanillaPickerHits.add(new HitBtn(px, y, plusW, h, "vp:preset:" + sp.id,
                tr("Создать готовый шаблон замены: " + sp.ru, "Create ready replacement preset: " + sp.en)));
    }

    private static void renderAnimDropdown(GuiGraphics g, Font font, GuiNode n, int mx, int my) {
        animDropHits.clear();
        List<String> opts = animOptionsForCat(animDropdownCat);
        if (opts.isEmpty()) return;
        int vis = Math.min(10, opts.size());
        animDropMaxScroll = Math.max(0, opts.size() - vis);
        animDropScroll = Math.max(0, Math.min(animDropScroll, animDropMaxScroll));
        int dw = Math.max(122, animDropW);
        int dh = vis * 14 + 4;
        int dx = Math.max(viewX + 4, Math.min(animDropX, viewX + viewW - dw - 4));
        int dy = Math.max(viewY + TOP_BAR_H + 2, Math.min(animDropY, viewY + viewH - dh - 4));

        g.fill(dx + 2, dy + 2, dx + dw + 2, dy + dh + 2, 0x66000000);
        g.fill(dx, dy, dx + dw, dy + dh, 0xFA101622);
        border(g, dx, dy, dw, dh, EDGE_HOT);

        String cur = currentNodeAnimForCat(n, animDropdownCat);
        String hoveredOpt = null;
        int hoveredRowY = dy;
        for (int i = 0; i < vis; i++) {
            String opt = opts.get(animDropScroll + i);
            int iy = dy + 2 + i * 14;
            boolean sel = ("none".equals(opt) && cur.isEmpty()) || opt.equals(cur);
            boolean hot = hover(mx, my, dx + 1, iy, dw - 2, 14);
            if (hot) {
                hoveredOpt = opt;
                hoveredRowY = iy;
            }
            if (sel || hot) {
                g.fill(dx + 2, iy, dx + dw - 2, iy + 14, sel ? ROW_SEL : ROW_HOT);
            }
            if (sel) {
                g.drawString(font, "✓", dx + 5, iy + 3, GREEN, false);
            }
            String shown = "none".equals(opt) ? tr("нет (none)", "none") : opt;
            g.drawString(font, trimWidth(font, shown, dw - 20), dx + 16, iy + 3, sel ? GOLD : (hot ? 0xFFFFFFFF : TEXT), false);
            animDropHits.add(new HitBtn(dx + 1, iy, dw - 2, 14, "pick_anim:" + opt, null));
        }

        if (animDropMaxScroll > 0) {
            animDropSb.draw(g, dx + dw - 5, dy + 2, 3, Math.max(12, dh - 4), animDropScroll, animDropMaxScroll, vis, mx, my);
        } else {
            animDropSb.reset();
        }

        // Короткое всплывающее окно живого превью при наведении на вариант в селект-меню (только для анимаций)
        boolean isStyleDrop = "after".equals(animDropdownCat) || "bar_dir".equals(animDropdownCat) || "slot_kind".equals(animDropdownCat)
                || "bar_style".equals(animDropdownCat) || "slider_style".equals(animDropdownCat)
                || "toggle_style".equals(animDropdownCat) || "input_style".equals(animDropdownCat)
                || "button_style".equals(animDropdownCat);
        if (hoveredOpt != null && !isStyleDrop) {
            int pvW = 114;
            int pvH = 74;
            int pvX = (dx - pvW - 6 >= viewX + 4) ? (dx - pvW - 6) : Math.min(viewX + viewW - pvW - 4, dx + dw + 6);
            int pvY = Math.max(viewY + TOP_BAR_H + 2, Math.min(hoveredRowY - 12, viewY + viewH - pvH - 4));

            g.fill(pvX + 2, pvY + 2, pvX + pvW + 2, pvY + pvH + 2, 0x77000000);
            g.fill(pvX, pvY, pvX + pvW, pvY + pvH, 0xFA0B1019);
            border(g, pvX, pvY, pvW, pvH, GOLD);
            g.drawString(font, trimWidth(font, "▶ " + hoveredOpt, pvW - 10), pvX + 5, pvY + 5, GOLD, false);
            boolean isScrCat = animDropdownCat != null && animDropdownCat.startsWith("scr_");
            String baseCat = isScrCat ? animDropdownCat.substring(4) : animDropdownCat;
            ParsedScreenBlock pvScr = activeScreen();
            int pvInMs = isScrCat && pvScr != null ? pvScr.animInMs : (n != null ? n.animInMs : 320);
            int pvOutMs = isScrCat && pvScr != null ? pvScr.animOutMs : (n != null ? n.animOutMs : 260);
            int pvHoverMs = n != null ? n.animHoverMs : 130;
            float pvAmp = isScrCat && pvScr != null ? pvScr.animAmp : (n != null ? switch (baseCat) {
                case "hover" -> n.hoverAmp > 0.01f ? n.hoverAmp : n.animAmp;
                case "enter" -> n.enterAmp > 0.01f ? n.enterAmp : n.animAmp;
                case "exit" -> n.exitAmp > 0.01f ? n.exitAmp : n.animAmp;
                case "idle" -> n.idleAmp > 0.01f ? n.idleAmp : n.animAmp;
                default -> n.animAmp;
            } : 1.0f);
            String pvEase = isScrCat && pvScr != null ? pvScr.animEase : (n != null ? n.animEase : "");
            String meta = ("exit".equals(baseCat) ? pvOutMs : pvInMs)
                    + "ms  x" + fmtNum(pvAmp);
            g.drawString(font, meta, pvX + 5, pvY + pvH - 12, MUTED, false);

            long nowMs = System.currentTimeMillis();
            long nowNs = System.nanoTime();
            if ("text".equals(baseCat) || "row_text".equals(baseCat) || "cell_text".equals(baseCat) || "rw_text".equals(baseCat)) {
                int bx = pvX + 6;
                int by = pvY + 23;
                int bw = pvW - 12;
                int bh = 26;
                g.fill(bx, by, bx + bw, by + bh, 0xFF141B29);
                border(g, bx, by, bw, bh, EDGE_HOT);
                String sample = tr("Текст 123!", "Hello UI!");
                g.enableScissor(bx + 1, by + 1, bx + bw - 1, by + bh - 1);
                UiAnimEngine.drawAnimatedAlignedText(g, font, "", 0, sample, bx + 4, by, bw - 8, bh,
                        ScreenMeta.ALIGN_CENTER, ScreenMeta.VALIGN_MIDDLE, 0, TEXT, true,
                        "pv_txt:" + hoveredOpt, "none".equals(hoveredOpt) ? "" : hoveredOpt, 1.0f, true, nowMs);
                g.disableScissor();
            } else if ("list".equals(baseCat)) {
                int rx = pvX + 10;
                int rw = pvW - 20;
                int hoverRow = (int) ((nowMs / 420L) % 3L);
                for (int r = 0; r < 3; r++) {
                    int ry = pvY + 19 + r * 13;
                    boolean act = r == hoverRow && !"none".equals(hoveredOpt);
                    float shiftX = 0f;
                    float sc = 1f;
                    if ("cascade".equals(hoveredOpt)) {
                        float phase = ((nowMs % 1500L) - r * 160f) / 360f;
                        float p = Math.max(0f, Math.min(1f, phase));
                        shiftX = (1f - UiAnimEngine.applyEase(p, "ease_out")) * 16f;
                    } else if ("stagger_pop".equals(hoveredOpt)) {
                        float phase = ((nowMs % 1500L) - r * 150f) / 320f;
                        float p = Math.max(0f, Math.min(1f, phase));
                        sc = 0.72f + 0.28f * UiAnimEngine.applyEase(p, "ease_back");
                    } else if (act) {
                        if ("accent_bar".equals(hoveredOpt)) shiftX = 4f;
                        else if ("wave".equals(hoveredOpt)) shiftX = 5f;
                        else if ("slide_indent".equals(hoveredOpt)) shiftX = 8f;
                        else if ("pop".equals(hoveredOpt)) sc = 1.04f;
                    } else if (!"none".equals(hoveredOpt) && "wave".equals(hoveredOpt) && Math.abs(r - hoverRow) == 1) {
                        shiftX = 2f;
                    }
                    int dRx = rx + Math.round(shiftX);
                    int dRw = Math.max(10, rw - Math.round(shiftX));
                    g.pose().pushPose();
                    if (sc != 1f) {
                        float cx = dRx + dRw * 0.5f, cy = ry + 5.5f;
                        g.pose().translate(cx, cy, 0f);
                        g.pose().scale(sc, sc, 1f);
                        g.pose().translate(-cx, -cy, 0f);
                    }
                    g.fill(dRx, ry, dRx + dRw, ry + 11, act ? 0xFF1F3654 : 0xFF141B29);
                    if (act) {
                        border(g, dRx, ry, dRw, 11, "glow_row".equals(hoveredOpt) ? GOLD : ACCENT);
                        if ("accent_bar".equals(hoveredOpt) || "wave".equals(hoveredOpt)) {
                            g.fill(dRx + 1, ry + 1, dRx + 3, ry + 10, GOLD);
                        }
                        if ("shimmer".equals(hoveredOpt)) {
                            UiAnimEngine.drawShimmerSweep(g, dRx, ry, dRw, 11, (nowMs % 420L) / 420f);
                        }
                        if ("scanline".equals(hoveredOpt)) {
                            UiAnimEngine.drawScanline(g, dRx, ry, dRw, 11, (nowMs % 420L) / 420f, ACCENT, 1f);
                        }
                    }
                    g.drawString(font, "Row " + (r + 1), dRx + 6, ry + 2, act ? 0xFFFFFFFF : MUTED, false);
                    g.pose().popPose();
                }
            } else if ("ease".equals(baseCat)) {
                int trX = pvX + 12;
                int trW = pvW - 24;
                int trY = pvY + 38;
                g.fill(trX, trY, trX + trW, trY + 2, 0xFF283548);
                float raw = Math.min(1f, (nowMs % 1150L) / 820f);
                float e = UiAnimEngine.applyEase(raw, hoveredOpt);
                int dotX = trX + Math.round((trW - 10) * e);
                g.fill(dotX, trY - 4, dotX + 10, trY + 6, ACCENT);
                border(g, dotX, trY - 4, 10, 10, GOLD);
            } else {
                UiAnimEngine.Transform pvTr = UiAnimEngine.previewTransform(
                        baseCat, hoveredOpt, pvAmp, pvEase,
                        pvInMs, pvOutMs, pvHoverMs, nowMs);
                int bx = pvX + (pvW - 64) / 2;
                int by = pvY + 27;
                int bw = 64, bh = 20;
                g.enableScissor(pvX + 2, pvY + 16, pvX + pvW - 2, pvY + pvH - 14);
                g.pose().pushPose();
                UiAnimEngine.applyMatrix(g, pvTr, bx + bw * 0.5f, by + bh * 0.5f);
                float pa = pvTr.alpha();
                if (pa < 0.995f) {
                    com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, pa);
                }
                g.fill(bx, by, bx + bw, by + bh, 0xFF1F2B3E);
                border(g, bx, by, bw, bh, ACCENT);
                String btnTxt = tr("Тест", "Demo");
                g.drawString(font, btnTxt, bx + (bw - font.width(btnTxt)) / 2, by + 6, TEXT, false);
                String hvArg = "hover".equals(animDropdownCat) ? hoveredOpt : "";
                String idArg = "idle".equals(animDropdownCat) ? hoveredOpt : "";
                UiAnimEngine.drawPostOverlay(g, hvArg, idArg, false, bx, by, bw, bh, ACCENT, pvTr, nowNs);
                if (pa < 0.995f) {
                    com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                }
                g.pose().popPose();
                g.disableScissor();
            }
        }
    }

    private static boolean isExpandableField(String fieldId) {
        return switch (fieldId) {
            case "text", "tooltip", "runAction", "hoverSound", "hoverRun", "placeholder", "inputValue",
                    "listHeader", "listFrom", "listEmptyText", "scr_title", "scr_target", "ws_pos", "ws_rot",
                    "entSkin", "entNbt", "r_text", "r_mid", "r_right", "r_tooltip", "r_run", "r_hsnd", "r_hrun" -> true;
            default -> false;
        };
    }

    private static int drawField(GuiGraphics g, Font font, int mx, int my,
                                 int x, int y, int w, String fieldId, String value, List<HitBtn> hits) {
        boolean expandable = isExpandableField(fieldId) && w >= 42;
        int fw = expandable ? w - 15 : w;
        boolean focused = fieldId.equals(focusedField);
        boolean hot = hover(mx, my, x, y, fw, 14);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, fw, 14, 3.5f, 0xFF0C111B);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, fw, 14, 3.5f, 1.0f,
                focused ? GOLD : (hot ? ACCENT : 0xFF233046), focused ? GOLD : (hot ? ACCENT : 0xFF233046));
        if (focused) {
            activeField.render(g, font, x + 1, y, fw - 2, 14, true, "", 0x00000000, 0x00000000, GOLD, MUTED);
            acX = x;
            acY = y + 15;
            acW = Math.max(150, fw + (expandable ? 15 : 0));
        } else {
            String shown = trimWidth(font, value == null ? "" : value, fw - 6);
            g.drawString(font, shown, x + 3, y + 3, TEXT, false);
        }
        hits.add(new HitBtn(x, y, fw, 14, "field:" + fieldId, null));
        if (expandable) {
            int ex = x + fw + 1;
            drawDockBtn(g, font, mx, my, ex, y, 14, 14, "⤢", "expand:" + fieldId,
                    tr("Раскрыть и редактировать всю строку", "Expand full text editor"), false, hits);
        }
        return y + 14;
    }

    private static ClientResourceCatalog.Kind resourceKindForField(GuiNode n, String field) {
        if (field == null) return null;
        return switch (field) {
            case "entSkin", "entCape", "entGlow", "entLayers", "r_head" -> ClientResourceCatalog.Kind.SKIN_SOURCE;
            case "barFillTex", "barBgTex" -> ClientResourceCatalog.Kind.TEXTURE;
            case "entAnim" -> ClientResourceCatalog.Kind.ANIMATION;
            case "hoverSound", "r_hsnd", "clickSound", "ws_click_sound" -> ClientResourceCatalog.Kind.SOUND;
            case "entWeapon", "entOffhand", "entHelmet", "entChestplate", "entLeggings", "entBoots", "r_icon" ->
                    ClientResourceCatalog.Kind.ITEM;
            case "text" -> {
                if (n == null) yield null;
                yield switch (n.kind) {
                    case "image" -> ClientResourceCatalog.Kind.TEXTURE;
                    case "slot" -> ClientResourceCatalog.Kind.ITEM;
                    case "player" -> ClientResourceCatalog.Kind.SKIN_SOURCE;
                    case "entity" -> ClientResourceCatalog.Kind.GEO_OR_ENTITY;
                    default -> null;
                };
            }
            default -> null;
        };
    }

    private static void refreshFieldAutocomplete() {
        GuiNode sel = selectedNode();
        ClientResourceCatalog.Kind kind = resourceKindForField(sel, focusedField);
        if (kind == null) {
            acFieldItems = List.of();
            acFieldSel = 0;
            return;
        }
        String val = activeField.value();
        if (val.isEmpty()) {
            acFieldItems = List.of();
            acFieldSel = 0;
            return;
        }
        acFieldItems = ClientResourceCatalog.suggest(val, kind, 8);
        acFieldSel = 0;
    }

    private static void acceptFieldAutocomplete(ScriptDocument doc, int idx) {
        if (focusedField == null || idx < 0 || idx >= acFieldItems.size()) return;
        String picked = acFieldItems.get(idx).id();
        if (!fieldUndoPushed) {
            pushUndo();
            fieldUndoPushed = true;
        }
        activeField.setValue(picked);
        applyFieldLive(focusedField, picked);
        acFieldItems = List.of();
        syncLiveIfNeeded(doc);
    }

    private static void renderFieldAutocomplete(GuiGraphics g, Font font, int mx, int my) {
        acHits.clear();
        int maxVis = Math.min(8, acFieldItems.size());
        int rowH = 13;
        int h = maxVis * rowH + 4;
        int x = Math.max(viewX + 4, Math.min(acX, viewX + viewW - acW - 4));
        int y = acY + h <= viewY + viewH - 4 ? acY : Math.max(viewY + TOP_BAR_H + 2, acY - 15 - h);
        g.fill(x, y, x + acW, y + h, 0xF6101622);
        border(g, x, y, acW, h, ACCENT);
        for (int i = 0; i < maxVis; i++) {
            ClientResourceCatalog.Entry e = acFieldItems.get(i);
            int ry = y + 2 + i * rowH;
            boolean hot = hover(mx, my, x + 1, ry, acW - 2, rowH);
            boolean sel = i == acFieldSel;
            if (sel || hot) {
                g.fill(x + 1, ry, x + acW - 1, ry + rowH, sel ? ROW_SEL : ROW_HOT);
            }
            int tagW = font.width(e.tag()) + 4;
            g.drawString(font, trimWidth(font, e.id(), acW - tagW - 8), x + 4, ry + 2, sel ? GOLD : TEXT, false);
            g.drawString(font, e.tag(), x + acW - tagW - 2, ry + 2, ACCENT, false);
            acHits.add(new HitBtn(x + 1, ry, acW - 2, rowH, "ac:" + i, null));
        }
    }

    private static void renderExpandedEditor(GuiGraphics g, Font font, int mx, int my) {
        g.fill(viewX, viewY, viewX + viewW, viewY + viewH, 0x99000000);
        expW = Math.min(540, Math.max(260, viewW - 40));
        expH = 114;
        expX = viewX + (viewW - expW) / 2;
        expY = viewY + (viewH - expH) / 2;

        g.fill(expX + 3, expY + 3, expX + expW + 3, expY + expH + 3, 0x77000000);
        g.fill(expX, expY, expX + expW, expY + expH, 0xFA131B28);
        border(g, expX, expY, expW, expH, GOLD);
        g.fill(expX + 1, expY + 1, expX + expW - 1, expY + 18, PANEL_HDR);
        g.drawString(font, tr("Редактирование поля: ", "Edit field: ") + expandedField, expX + 8, expY + 5, GOLD, false);

        // Полноценное широкое поле ввода с курсором, мышкой и выделением
        expandedInput.render(g, font, expX + 8, expY + 24, expW - 16, 18, true, "", 0xFF0B1018, ACCENT, TEXT, MUTED);

        // Предпросмотр полной строки с переносом и цветовыми кодами &
        int pvX = expX + 8;
        int pvY = expY + 46;
        int pvW = expW - 16;
        int pvH = 42;
        g.fill(pvX, pvY, pvX + pvW, pvY + pvH, 0xFF0D121B);
        border(g, pvX, pvY, pvW, pvH, EDGE);
        String preview = colorize(expandedInput.value()).replace("%nl%", "\n").replace("%newline%", "\n");
        g.enableScissor(pvX + 2, pvY + 2, pvX + pvW - 2, pvY + pvH - 2);
        int py = pvY + 4;
        for (String line : preview.split("\n", -1)) {
            for (var seq : font.split(com.scriptcraft.util.TextFormat.format(line), Math.max(40, pvW - 8))) {
                if (py > pvY + pvH - 8) break;
                g.drawString(font, seq, pvX + 4, py, TEXT, false);
                py += 10;
            }
        }
        g.disableScissor();

        // Кнопки Готово / Отмена
        expOkY = expY + expH - 21;
        String okLbl = tr("✔ Готово (Enter)", "✔ Done (Enter)");
        String canLbl = tr("Отмена (Esc)", "Cancel (Esc)");
        int okW = font.width(okLbl) + 14;
        int canW = font.width(canLbl) + 14;
        expOkX = expX + expW - okW - 8;
        expCancelX = expOkX - canW - 6;
        boolean okHot = hover(mx, my, expOkX, expOkY, okW, 15);
        boolean canHot = hover(mx, my, expCancelX, expOkY, canW, 15);
        g.fill(expOkX, expOkY, expOkX + okW, expOkY + 15, okHot ? 0xFF1F4E38 : 0xFF173A2B);
        border(g, expOkX, expOkY, okW, 15, GREEN);
        g.drawString(font, okLbl, expOkX + 7, expOkY + 4, GREEN, false);

        g.fill(expCancelX, expOkY, expCancelX + canW, expOkY + 15, canHot ? ROW_HOT : ROW_BG);
        border(g, expCancelX, expOkY, canW, 15, EDGE_HOT);
        g.drawString(font, canLbl, expCancelX + 7, expOkY + 4, TEXT, false);
    }

    /** Плавающее модальное окно визуальной настройки выбранной строки списка, боксов и произвольных виджетов (v1.3.7). */
    private static void renderRowStyleModal(GuiGraphics g, Font font, GuiNode n, int mx, int my) {
        rowModalHits.clear();
        ListRowNode sr = selectedListRow(n);
        if (sr == null) {
            rowModalOpen = false;
            return;
        }
        g.fill(viewX, viewY, viewX + viewW, viewY + viewH, 0x88000000);
        rmW = Math.min(426, Math.max(316, viewW - 20));
        rmH = Math.min(312, Math.max(264, viewH - 20));
        rmX = viewX + (viewW - rmW) / 2;
        rmY = viewY + TOP_BAR_H + Math.max(2, (viewH - TOP_BAR_H - rmH) / 2);

        NanoVgEngine.nvgDropShadow(g, rmX, rmY, rmW, rmH, 7f, 8f, 3f, 0x88000000);
        NanoVgEngine.nvgFillRoundedGradient(g, rmX, rmY, rmW, rmH, 7f, 0xFA141C2A, 0xFA0E1420, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, rmX, rmY, rmW, rmH, 7f, 1.1f, GOLD, EDGE_HOT);

        // Шапка модального окна + переключатель строк ◀ #N/M ▶ + закрытие ×
        NanoVgEngine.nvgFillRoundedSolid(g, rmX + 1, rmY + 1, rmW - 2, 19, 6f, PANEL_HDR);
        g.fill(rmX + 1, rmY + 20, rmX + rmW - 1, rmY + 21, EDGE);
        g.drawString(font, tr("✦ Конструктор строки списка", "✦ List Row Designer"), rmX + 8, rmY + 6, GOLD, false);

        int closeX = rmX + rmW - 18;
        drawDockBtn(g, font, mx, my, closeX, rmY + 3, 14, 14, "×", "rm:close", tr("Закрыть (Esc)", "Close (Esc)"), false, rowModalHits);
        String idxLbl = "#" + (selectedListRowIdx + 1) + "/" + n.listRows.size();
        int idxW = font.width(idxLbl) + 8;
        int nextX = closeX - 18;
        int prevX = nextX - idxW - 16;
        drawDockBtn(g, font, mx, my, prevX, rmY + 3, 14, 14, "◀", "rm:prev", tr("Предыдущая строка", "Previous row"), false, rowModalHits);
        g.drawCenteredString(font, idxLbl, prevX + 14 + idxW / 2, rmY + 6, TEXT);
        drawDockBtn(g, font, mx, my, nextX, rmY + 3, 14, 14, "▶", "rm:next", tr("Следующая строка", "Next row"), false, rowModalHits);

        // Живое 1-в-1 интерактивное превью именно этой строки с РЕАЛЬНЫМИ размерами списка (n.w × rowH)
        int pvX = rmX + 10;
        int pvY = rmY + 25;
        int pvW = rmW - 20;
        int realRowW = sr.customWidth > 0 ? sr.customWidth : Math.max(24, n.w);
        int realRowH = Math.max(10, sr.customHeight > 0 ? sr.customHeight : Math.max(10, n.listRowHeight));
        int maxPvInnerW = Math.max(40, pvW - 12);
        int maxPvInnerH = rowModalTab == 4 ? 64 : 44;
        rmPvScale = Math.min(1.0f, Math.min((float) maxPvInnerW / (float) realRowW, (float) maxPvInnerH / (float) realRowH));
        rmPvRealW = realRowW;
        rmPvRealH = realRowH;
        rmPvRowW = Math.max(12, Math.round(realRowW * rmPvScale));
        rmPvRowH = Math.max(10, Math.round(realRowH * rmPvScale));
        int pvH = Math.max(rowModalTab == 4 ? 42 : 28, rmPvRowH + 16);
        rmPvRowX = pvX + (pvW - rmPvRowW) / 2;
        rmPvRowY = pvY + (pvH - rmPvRowH) / 2;
        NanoVgEngine.nvgFillRoundedSolid(g, pvX, pvY, pvW, pvH, 5f, 0xFF0A0F18);
        NanoVgEngine.nvgStrokeRoundedRect(g, pvX, pvY, pvW, pvH, 5f, 1.0f, rowModalTab == 4 ? ACCENT : EDGE_HOT, EDGE_HOT);
        // Чёткая рамка реальных границ строки внутри превью + подпись WxH
        border(g, rmPvRowX - 1, rmPvRowY - 1, rmPvRowW + 2, rmPvRowH + 2, 0x66475569);
        String dimTag = realRowW + "×" + realRowH + (rmPvScale < 0.995f ? (" (" + Math.round(rmPvScale * 100f) + "%)") : "");
        g.drawString(font, dimTag, pvX + pvW - font.width(dimTag) - 4, pvY + 2, 0x8894A3B8, false);

        ListElement.Row pvRow = sr.toPreviewRow("1", "100");
        StringBuilder pvExtra = new StringBuilder();
        if ("nanovg".equals(n.design)) pvExtra.append("dsn=nanovg");
        if (!n.font.isEmpty() && !"default".equalsIgnoreCase(n.font)) {
            if (!pvExtra.isEmpty()) pvExtra.append(';');
            pvExtra.append("fnt=").append(n.font.strip().replace(';', '_'));
        }
        if (n.fontSize > 0) {
            if (!pvExtra.isEmpty()) pvExtra.append(';');
            pvExtra.append("fsz=").append(n.fontSize);
        }
        if (!n.textAnim.isEmpty()) {
            if (!pvExtra.isEmpty()) pvExtra.append(';');
            pvExtra.append("tx_a=").append(n.textAnim);
            if (Math.abs(n.textSpeed - 1.0f) >= 0.01f) pvExtra.append(";tx_sp=").append(String.format(Locale.ROOT, "%.2f", n.textSpeed));
            if (n.textLoop) pvExtra.append(";tx_lp=1");
        }
        String pvHdr = ScreenMeta.pack("rm_pv", false, "noslider", false, "", pvExtra.toString(), "");
        ListElement pvList = new ListElement(
                new Layout(0, 0, realRowW, realRowH, Anchor.TOP_LEFT, n.color, 0),
                pvHdr, false, n.listSelect, false, realRowH, 0, (float) n.listScale, n.listAlign,
                0, 0, "", "", List.of(pvRow));
        int pvMx = Math.round((mx - rmPvRowX) / Math.max(0.05f, rmPvScale));
        int pvMy = Math.round((my - rmPvRowY) / Math.max(0.05f, rmPvScale));
        g.pose().pushPose();
        g.pose().translate(rmPvRowX, rmPvRowY, 0f);
        g.pose().scale(rmPvScale, rmPvScale, 1f);
        ElementRenderer.render(g, font, pvList, realRowW + 64, realRowH + 64, pvMx, pvMy, 0);
        if (rowModalTab == 4 && !sr.widgets.isEmpty()) {
            selectedRowWidgetIdx = Math.max(0, Math.min(selectedRowWidgetIdx, sr.widgets.size() - 1));
            for (int wi = 0; wi < sr.widgets.size(); wi++) {
                RowWidgetNode rw = sr.widgets.get(wi);
                int wx = rw.x;
                int wy = rw.y;
                boolean isSel = wi == selectedRowWidgetIdx;
                border(g, wx - 1, wy - 1, rw.w + 2, rw.h + 2, isSel ? GOLD : 0x6638BDF8);
                if (isSel) {
                    g.fill(wx - 2, wy - 2, wx + 1, wy + 1, GOLD);
                    g.fill(wx + rw.w - 1, wy + rw.h - 1, wx + rw.w + 2, wy + rw.h + 2, GOLD);
                }
            }
        }
        g.pose().popPose();

        // 5 вкладок: Строка | Лево | Центр | Право | Виджеты (N)
        int cy = pvY + pvH + 5;
        int ix = rmX + 10;
        int iw = rmW - 20;
        int tabGap = 2;
        int tabW = (iw - tabGap * 4) / 5;
        String[] tabNames = {
                tr("Строка", "Row"),
                tr("Лево", "Left") + (sr.leftBox.enabled ? "▪" : ""),
                tr("Центр", "Mid") + (sr.midBox.enabled ? "▪" : ""),
                tr("Право", "Right") + (sr.rightBox.enabled ? "▪" : ""),
                tr("Видж.", "Widg.") + (sr.widgets.isEmpty() ? "" : "(" + sr.widgets.size() + ")")
        };
        for (int ti = 0; ti < 5; ti++) {
            int tx = ix + ti * (tabW + tabGap);
            int tw = (ti == 4) ? (iw - ti * (tabW + tabGap)) : tabW;
            drawDockBtn(g, font, mx, my, tx, cy, tw, 15, tabNames[ti], "rm:tab:" + ti, null, rowModalTab == ti, rowModalHits);
        }
        cy += 19;

        int colGap = 8;
        int halfW = (iw - colGap) / 2;
        int col2X = ix + halfW + colGap;

        if (rowModalTab == 0) {
            // === Вкладка 0: Общий визуал всей строки ===
            drawModalColorChip(g, font, mx, my, ix, cy, halfW, tr("Фон:", "Bg:"), "r_rowColor", sr.rowColor);
            drawModalColorChip(g, font, mx, my, col2X, cy, halfW, tr("Град:", "Grad:"), "r_rowGrad", sr.rowGrad);
            cy += 18;

            drawModalColorChip(g, font, mx, my, ix, cy, halfW, tr("Рамка:", "Bord:"), "r_rowBorder", sr.rowBorder);
            drawModalColorChip(g, font, mx, my, col2X, cy, halfW, tr("Акцент:", "Acc:"), "r_rowAccent", sr.rowAccent);
            cy += 18;

            drawModalColorChip(g, font, mx, my, ix, cy, halfW, tr("Навед:", "Hov:"), "r_rowHover", sr.rowHoverColor);
            g.drawString(font, tr("Радиус:", "Rad:"), col2X, cy + 3, MUTED, false);
            int radX = col2X + 44;
            int radW = Math.max(40, halfW - 44);
            drawDockBtn(g, font, mx, my, radX, cy, 14, 14, "-", "step:r_rowRadius:-1", null, false, rowModalHits);
            drawField(g, font, mx, my, radX + 15, cy, Math.max(16, radW - 30), "r_rowRadius", Integer.toString(sr.rowRadius), rowModalHits);
            drawDockBtn(g, font, mx, my, radX + radW - 14, cy, 14, 14, "+", "step:r_rowRadius:1", null, false, rowModalHits);
            cy += 20;

            g.fill(ix, cy, ix + iw, cy + 1, EDGE);
            cy += 5;

            g.drawString(font, tr("Аним. текста:", "Text anim:"), ix, cy + 3, MUTED, false);
            int aDropX = ix + 74;
            int aDropW = Math.max(80, iw - 74 - 18);
            String rtLbl = (sr.textAnim.isEmpty() ? tr("как у списка", "inherit") : sr.textAnim) + " ▾";
            drawDockBtn(g, font, mx, my, aDropX, cy, aDropW, 14, rtLbl,
                    "anim_drop:row_text:" + aDropX + ":" + (cy + 15) + ":" + Math.max(122, aDropW),
                    tr("Анимация текста именно для этой строки", "Text animation for this row"),
                    !sr.textAnim.isEmpty() || "row_text".equals(animDropdownCat), rowModalHits);
            drawDockBtn(g, font, mx, my, ix + iw - 16, cy, 16, 14, "▶", "anim:replay_text",
                    tr("Перезапустить анимацию текста", "Replay text animation"), false, rowModalHits);
            cy += 18;

            g.drawString(font, tr("Скорость:", "Speed:"), ix, cy + 3, MUTED, false);
            drawField(g, font, mx, my, ix + 56, cy, 66, "r_textSpeed", fmtNum(sr.textSpeed), rowModalHits);
            drawDockBtn(g, font, mx, my, ix + 128, cy, 74, 14,
                    sr.textLoop ? tr("Цикл: ВКЛ", "Loop: ON") : tr("Цикл: ВЫКЛ", "Loop: OFF"),
                    "rm:row_loop", tr("Зациклить анимацию текста этой строки", "Loop row text animation"),
                    sr.textLoop, rowModalHits);
            drawDockBtn(g, font, mx, my, ix + iw - 76, cy, 76, 14, tr("Сброс строки", "Reset row"),
                    "rm:row_reset", tr("Сбросить визуал этой строки", "Reset visual styling for this row"), false, rowModalHits);
        } else if (rowModalTab == 4) {
            // === Вкладка 4: Произвольные вложенные виджеты строки (Box, Text, Img, Item, 3D Player, 3D Entity, Bar) ===
            String[][] addKinds = {
                    {"box", "+Box", tr("Произвольный цветной бокс/плашка", "Custom colored box/panel")},
                    {"text", "+Txt", tr("Произвольный текст (поддержка &/#HEX/анимаций)", "Custom text (&/#HEX/anim)")},
                    {"image", "+Img", tr("Изображение / текстура", "Image / texture")},
                    {"item", "+Item", tr("Предмет Minecraft", "Minecraft item")},
                    {"player", "+3D Plr", tr("Вращающийся 3D-игрок со скином", "Spinning 3D player model")},
                    {"entity", "+3D Ent", tr("Вращающийся 3D-моб / сущность", "Spinning 3D entity/mob")},
                    {"bar", "+Bar", tr("Мини полоса прогресса", "Mini progress bar")}
            };
            int abGap = 2;
            int abW = (iw - abGap * (addKinds.length - 1)) / addKinds.length;
            for (int k = 0; k < addKinds.length; k++) {
                int bx = ix + k * (abW + abGap);
                int bw = (k == addKinds.length - 1) ? (iw - k * (abW + abGap)) : abW;
                drawDockBtn(g, font, mx, my, bx, cy, bw, 14, addKinds[k][1], "rw:add:" + addKinds[k][0], addKinds[k][2], false, rowModalHits);
            }
            cy += 17;

            if (sr.widgets.isEmpty()) {
                g.drawCenteredString(font, tr("Нажмите кнопку выше, чтобы добавить свой бокс, 3D-сущность или виджет",
                        "Click a button above to add a custom box, 3D entity or widget"), ix + iw / 2, cy + 22, MUTED);
                g.drawCenteredString(font, tr("После добавления виджеты можно перетаскивать мышкой прямо на превью сверху!",
                        "Once added, drag widgets directly on the live preview above!"), ix + iw / 2, cy + 36, 0xFF64748B);
            } else {
                selectedRowWidgetIdx = Math.max(0, Math.min(selectedRowWidgetIdx, sr.widgets.size() - 1));
                // Полоса выбора виджетов + кнопки перемещения и удаления
                int actW = 46;
                int chipAreaW = iw - actW - 4;
                int maxChips = Math.min(sr.widgets.size(), 5);
                int startW = Math.max(0, Math.min(selectedRowWidgetIdx - 2, sr.widgets.size() - maxChips));
                int chipW = Math.max(36, (chipAreaW - (maxChips - 1) * 2) / Math.max(1, maxChips));
                for (int wi = startW; wi < startW + maxChips; wi++) {
                    RowWidgetNode wItem = sr.widgets.get(wi);
                    int cx = ix + (wi - startW) * (chipW + 2);
                    String lbl = "#" + (wi + 1) + " " + wItem.kind;
                    drawDockBtn(g, font, mx, my, cx, cy, chipW, 13, lbl, "rw:sel:" + wi, null, wi == selectedRowWidgetIdx, rowModalHits);
                }
                int rwx = ix + iw - actW;
                drawDockBtn(g, font, mx, my, rwx, cy, 14, 13, "▲", "rw:up", tr("Слой выше", "Move up"), false, rowModalHits);
                drawDockBtn(g, font, mx, my, rwx + 15, cy, 14, 13, "▼", "rw:down", tr("Слой ниже", "Move down"), false, rowModalHits);
                drawDockBtn(g, font, mx, my, rwx + 30, cy, 16, 13, "×", "rw:del", tr("Удалить виджет", "Delete widget"), false, rowModalHits);
                cy += 17;

                RowWidgetNode rw = sr.widgets.get(selectedRowWidgetIdx);
                // Строка 1: Значение (текст / путь / предмет / ник / моб / bar)
                if (!"box".equals(rw.kind)) {
                    String valLbl = switch (rw.kind) {
                        case "text" -> tr("Текст:", "Text:");
                        case "image" -> tr("Текс:", "Tex:");
                        case "item" -> tr("Предм:", "Item:");
                        case "player" -> tr("Игрок:", "Plr:");
                        case "entity" -> tr("Моб:", "Mob:");
                        case "bar" -> tr("Знач:", "Val:");
                        default -> tr("Знач:", "Val:");
                    };
                    g.drawString(font, valLbl, ix, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, ix + 38, cy, iw - 38, "rw_val", rw.value, rowModalHits) + 4;
                }

                // Строка 2: X, Y, W, H (можно и тягать мышкой по превью!)
                int q4 = (iw - 9) / 4;
                drawMiniStepper(g, font, mx, my, ix, cy, q4, "X", "rw_x", rw.x, rowModalHits);
                drawMiniStepper(g, font, mx, my, ix + (q4 + 3), cy, q4, "Y", "rw_y", rw.y, rowModalHits);
                drawMiniStepper(g, font, mx, my, ix + (q4 + 3) * 2, cy, q4, "W", "rw_w", rw.w, rowModalHits);
                drawMiniStepper(g, font, mx, my, ix + (q4 + 3) * 3, cy, iw - (q4 + 3) * 3, "H", "rw_h", rw.h, rowModalHits);
                cy += 17;

                // Строка 3: Специфичные настройки по типу виджета
                if ("box".equals(rw.kind) || "bar".equals(rw.kind)) {
                    drawModalColorChip(g, font, mx, my, ix, cy, halfW, "box".equals(rw.kind) ? tr("Фон:", "Bg:") : tr("Цвет:", "Fill:"), "rw_color", rw.color);
                    drawModalColorChip(g, font, mx, my, col2X, cy, halfW, "box".equals(rw.kind) ? tr("Рамка:", "Bord:") : tr("Фон:", "Bg:"), "rw_border", rw.border);
                    cy += 18;
                    g.drawString(font, tr("Радиус:", "Radius:"), ix, cy + 3, MUTED, false);
                    int rrx = ix + 44;
                    int rrw = Math.max(44, halfW - 44);
                    drawDockBtn(g, font, mx, my, rrx, cy, 14, 14, "-", "step:rw_rad:-1", null, false, rowModalHits);
                    drawField(g, font, mx, my, rrx + 15, cy, Math.max(16, rrw - 30), "rw_rad", Integer.toString(rw.radius), rowModalHits);
                    drawDockBtn(g, font, mx, my, rrx + rrw - 14, cy, 14, 14, "+", "step:rw_rad:1", null, false, rowModalHits);
                    g.drawString(font, tr("Подсказка: тяните виджет на превью!", "Tip: drag widget on preview!"), col2X, cy + 3, 0xFF64748B, false);
                } else if ("player".equals(rw.kind) || "entity".equals(rw.kind)) {
                    g.drawString(font, tr("Масшт:", "Scale:"), ix, cy + 3, MUTED, false);
                    drawField(g, font, mx, my, ix + 40, cy, halfW - 40, "rw_scale", fmtNum(rw.scale), rowModalHits);
                    g.drawString(font, tr("Вращ:", "Spin:"), col2X, cy + 3, MUTED, false);
                    drawField(g, font, mx, my, col2X + 34, cy, halfW - 34, "rw_spin", fmtNum(rw.spinSpeed), rowModalHits);
                    cy += 18;
                    drawDockBtn(g, font, mx, my, ix, cy, halfW, 14,
                            rw.lookCursor ? tr("👁 Взгляд за курсором: ВКЛ", "👁 Look cursor: ON")
                                    : tr("👁 Взгляд за курсором: ВЫКЛ", "👁 Look cursor: OFF"),
                            "rw:look", tr("3D-модель поворачивает голову к курсору", "3D model follows mouse cursor"),
                            rw.lookCursor, rowModalHits);
                    drawDockBtn(g, font, mx, my, col2X, cy, halfW, 14,
                            Math.abs(rw.spinSpeed) > 0.1f ? tr("↻ Крутится (" + fmtNum(rw.spinSpeed) + "°/с)", "↻ Spinning (" + fmtNum(rw.spinSpeed) + "°/s)")
                                    : tr("↻ Включить вращение (45°/с)", "↻ Enable spin (45°/s)"),
                            "rw:toggle_spin", tr("Быстро вкл/выкл плавное вращение 3D-модели", "Quickly toggle smooth 3D spin"),
                            Math.abs(rw.spinSpeed) > 0.1f, rowModalHits);
                } else if ("text".equals(rw.kind)) {
                    drawModalColorChip(g, font, mx, my, ix, cy, halfW, tr("Цвет:", "Color:"), "rw_color", rw.color);
                    g.drawString(font, tr("Масшт:", "Scale:"), col2X, cy + 3, MUTED, false);
                    drawField(g, font, mx, my, col2X + 40, cy, halfW - 40, "rw_scale", fmtNum(rw.scale), rowModalHits);
                    cy += 18;
                    g.drawString(font, tr("Аним:", "Anim:"), ix, cy + 3, MUTED, false);
                    int taX = ix + 38;
                    int taW = Math.max(70, iw - 38 - 18);
                    String taLbl = (rw.textAnim.isEmpty() ? tr("нет", "none") : rw.textAnim) + " ▾";
                    drawDockBtn(g, font, mx, my, taX, cy, taW, 14, taLbl,
                            "anim_drop:rw_text:" + taX + ":" + (cy + 15) + ":" + Math.max(122, taW),
                            tr("Анимация этого текста", "Animation for this text widget"),
                            !rw.textAnim.isEmpty() || "rw_text".equals(animDropdownCat), rowModalHits);
                    drawDockBtn(g, font, mx, my, ix + iw - 16, cy, 16, 14, "▶", "anim:replay_text", null, false, rowModalHits);
                } else {
                    drawModalColorChip(g, font, mx, my, ix, cy, halfW, tr("Тинт:", "Tint:"), "rw_color", rw.color);
                    g.drawString(font, tr("Масшт:", "Scale:"), col2X, cy + 3, MUTED, false);
                    drawField(g, font, mx, my, col2X + 40, cy, halfW - 40, "rw_scale", fmtNum(rw.scale), rowModalHits);
                }
            }
        } else {
            // === Вкладки 1 / 2 / 3: Колонка Лево / Центр / Право и её визуальный бокс ===
            CellBoxNode cb = sr.boxForTab(rowModalTab);
            String txtFieldId = rowModalTab == 1 ? "r_text" : (rowModalTab == 2 ? "r_mid" : "r_right");
            String txtVal = rowModalTab == 1 ? sr.text : (rowModalTab == 2 ? sr.midText : sr.rightText);

            g.drawString(font, tr("Текст:", "Text:"), ix, cy + 3, MUTED, false);
            cy = drawField(g, font, mx, my, ix + 38, cy, iw - 38, txtFieldId, txtVal, rowModalHits) + 6;

            drawDockBtn(g, font, mx, my, ix, cy, iw - 82, 15,
                    cb.enabled ? tr("✔ Визуальный бокс колонки: ВКЛ", "✔ Column Visual Box: ON")
                            : tr("☐ Визуальный бокс колонки: ВЫКЛ", "☐ Column Visual Box: OFF"),
                    "rm:cell_toggle",
                    tr("Включить / выключить цветной контейнер-бокс вокруг этой колонки",
                            "Toggle colored pill/box container around this column"),
                    cb.enabled, rowModalHits);
            drawDockBtn(g, font, mx, my, ix + iw - 78, cy, 78, 15, tr("Сброс бокса", "Reset box"),
                    "rm:cell_reset", tr("Сбросить настройки бокса этой колонки", "Reset this column's box"), false, rowModalHits);
            cy += 19;

            drawModalColorChip(g, font, mx, my, ix, cy, halfW, tr("Фон:", "Bg:"), "rc_bg", cb.bg);
            drawModalColorChip(g, font, mx, my, col2X, cy, halfW, tr("Рамка:", "Bord:"), "rc_border", cb.border);
            cy += 18;

            drawModalColorChip(g, font, mx, my, ix, cy, halfW, tr("Цвет:", "Text:"), "rc_text", cb.textColor);
            g.drawString(font, tr("Аним:", "Anim:"), col2X, cy + 3, MUTED, false);
            int caX = col2X + 34;
            int caW = Math.max(54, halfW - 34);
            String caLbl = (cb.textAnim.isEmpty() ? tr("авто", "auto") : cb.textAnim) + " ▾";
            drawDockBtn(g, font, mx, my, caX, cy, caW, 14, caLbl,
                    "anim_drop:cell_text:" + caX + ":" + (cy + 15) + ":" + Math.max(122, caW),
                    tr("Анимация текста именно в этой колонке", "Text animation for this column only"),
                    !cb.textAnim.isEmpty() || "cell_text".equals(animDropdownCat), rowModalHits);
            cy += 18;

            g.drawString(font, tr("Радиус:", "Radius:"), ix, cy + 3, MUTED, false);
            int crX = ix + 44;
            int crW = Math.max(40, halfW - 44);
            drawDockBtn(g, font, mx, my, crX, cy, 14, 14, "-", "step:rc_radius:-1", null, false, rowModalHits);
            drawField(g, font, mx, my, crX + 15, cy, Math.max(16, crW - 30), "rc_radius", Integer.toString(cb.radius), rowModalHits);
            drawDockBtn(g, font, mx, my, crX + crW - 14, cy, 14, 14, "+", "step:rc_radius:1", null, false, rowModalHits);

            g.drawString(font, tr("Отступ:", "Pad X:"), col2X, cy + 3, MUTED, false);
            int cpPx = col2X + 44;
            int cpPw = Math.max(40, halfW - 44);
            drawDockBtn(g, font, mx, my, cpPx, cy, 14, 14, "-", "step:rc_pad:-1", null, false, rowModalHits);
            drawField(g, font, mx, my, cpPx + 15, cy, Math.max(16, cpPw - 30), "rc_pad", Integer.toString(cb.padX), rowModalHits);
            drawDockBtn(g, font, mx, my, cpPx + cpPw - 14, cy, 14, 14, "+", "step:rc_pad:1", null, false, rowModalHits);
        }

        // Нижняя панель модалки: Применить стиль ко всем строкам + Готово
        int footY = rmY + rmH - 22;
        g.fill(rmX + 1, footY - 4, rmX + rmW - 1, footY - 3, EDGE);
        String applyAllLbl = tr("✦ Применить ко всем строкам", "✦ Apply to all rows");
        int applyAllW = Math.min(iw - 86, font.width(applyAllLbl) + 14);
        drawDockBtn(g, font, mx, my, ix, footY, applyAllW, 15, applyAllLbl, "rm:apply_all",
                tr("Скопировать фон, рамку, боксы и виджеты на все строки списка (тексты останутся своими)",
                        "Copy row style, boxes and widgets to all rows (keeping each row's texts)"),
                false, rowModalHits);

        String doneLbl = tr("✔ Готово", "✔ Done");
        int doneW = Math.max(66, font.width(doneLbl) + 14);
        int doneX = ix + iw - doneW;
        boolean doneHot = hover(mx, my, doneX, footY, doneW, 15);
        NanoVgEngine.nvgFillRoundedGradient(g, doneX, footY, doneW, 15, 4f, doneHot ? 0xFF1F4E38 : 0xFF173A2B, doneHot ? 0xFF173E2C : 0xFF102A20, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, doneX, footY, doneW, 15, 4f, 1.0f, GREEN, GREEN);
        g.drawCenteredString(font, doneLbl, doneX + doneW / 2, footY + 4, GREEN);
        rowModalHits.add(new HitBtn(doneX, footY, doneW, 15, "rm:close", null));
    }

    private static void drawMiniStepper(GuiGraphics g, Font font, int mx, int my,
                                        int x, int y, int w, String lbl, String fieldId, int val, List<HitBtn> hits) {
        g.drawString(font, lbl, x, y + 3, MUTED, false);
        int fx = x + 10;
        int fw = Math.max(24, w - 10);
        drawDockBtn(g, font, mx, my, fx, y, 11, 14, "-", "step:" + fieldId + ":-1", null, false, hits);
        drawField(g, font, mx, my, fx + 12, y, Math.max(12, fw - 24), fieldId, Integer.toString(val), hits);
        drawDockBtn(g, font, mx, my, fx + fw - 11, y, 11, 14, "+", "step:" + fieldId + ":1", null, false, hits);
    }

    private static void drawModalColorChip(GuiGraphics g, Font font, int mx, int my,
                                           int x, int y, int w, String label, String fieldId, int argb) {
        g.drawString(font, label, x, y + 3, MUTED, false);
        int lx = x + 42;
        g.fill(lx, y, lx + 14, y + 14, 0xFF000000);
        if (argb != 0) {
            g.fill(lx + 1, y + 1, lx + 13, y + 13, (argb >>> 24) == 0 ? (argb | 0xFF000000) : argb);
        }
        boolean active = fieldId.equals(colorPickerField);
        boolean sqHot = hover(mx, my, lx, y, 14, 14);
        border(g, lx, y, 14, 14, active || sqHot ? GOLD : EDGE_HOT);
        rowModalHits.add(new HitBtn(lx, y, 14, 14, "cpick:" + fieldId,
                tr("Открыть палитру NanoVG", "Open NanoVG color palette")));

        int clrW = 14;
        int fW = Math.max(36, w - 42 - 16 - clrW - 2);
        String hex = argb == 0 ? "" : formatHexColor(argb, true);
        drawField(g, font, mx, my, lx + 16, y, fW, fieldId, hex, rowModalHits);
        drawDockBtn(g, font, mx, my, x + w - clrW, y, clrW, 14, "×", "rm:clr:" + fieldId,
                tr("Сбросить цвет (прозрачный)", "Clear color (transparent)"), false, rowModalHits);
    }

    private static GuiNode findPeerNode(ParsedScreenBlock scr, int peerLine) {
        if (scr == null || scr.headerLine < 0 || peerLine < scr.headerLine || peerLine > scr.bodyEndLine) {
            return null;
        }
        GuiNode best = null;
        int bestDist = Integer.MAX_VALUE;
        for (GuiNode n : scr.nodes) {
            if (n.sourceLine == peerLine) return n;
            if (n.sourceLine >= 0) {
                int d = Math.abs(n.sourceLine - peerLine);
                if (d < bestDist && d <= 2) {
                    bestDist = d;
                    best = n;
                }
            }
        }
        return best;
    }

    private static void blitPeerHead(GuiGraphics g, java.util.UUID id, int x, int y, int size) {
        Minecraft mc = Minecraft.getInstance();
        ResourceLocation skin = DefaultPlayerSkin.getDefaultSkin(id);
        if (mc.getConnection() != null) {
            PlayerInfo info = mc.getConnection().getPlayerInfo(id);
            if (info != null) skin = info.getSkinLocation();
        }
        g.blit(skin, x, y, size, size, 8, 8, 8, 8, 64, 64);
        g.blit(skin, x, y, size, size, 40, 8, 8, 8, 64, 64);
    }

    // =========================================================================
    // 9. ОБРАБОТКА МЫШИ И КЛАВИАТУРЫ НА ХОЛСТЕ И В ПАНЕЛЯХ
    // =========================================================================

    public static boolean mouseClicked(Font font, ScriptDocument doc, int mx, int my, int button) {
        ensureSynced(doc);
        if (mx < viewX || mx >= viewX + viewW || my < viewY || my >= viewY + viewH) {
            return false;
        }

        // 0. Раскрытое модальное окно редактирования строки
        if (expandedField != null) {
            if (!hover(mx, my, expX, expY, expW, expH)) {
                closeExpandedEditor(doc, true);
                return true;
            }
            String okLbl = tr("✔ Готово (Enter)", "✔ Done (Enter)");
            String canLbl = tr("Отмена (Esc)", "Cancel (Esc)");
            int okW = font.width(okLbl) + 14;
            int canW = font.width(canLbl) + 14;
            if (hover(mx, my, expOkX, expOkY, okW, 15)) {
                closeExpandedEditor(doc, true);
                return true;
            }
            if (hover(mx, my, expCancelX, expOkY, canW, 15)) {
                closeExpandedEditor(doc, false);
                return true;
            }
            expandedInput.mouseClicked(font, mx, my, button);
            return true;
        }

        // Если кликнули по подсказке автодополнения ресурса
        if (focusedField != null && !acFieldItems.isEmpty()) {
            for (int i = 0; i < acHits.size(); i++) {
                HitBtn hit = acHits.get(i);
                if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                    acceptFieldAutocomplete(doc, i);
                    return true;
                }
            }
        }
        // Если кликнули внутри уже активного поля — перемещаем курсор мышкой / выделяем
        if (focusedField != null && activeField.mouseClicked(font, mx, my, button)) {
            return true;
        }
        commitFocusedField(doc);
        acFieldItems = List.of();

        // 0. Выпадающее меню шрифтов и всплывающая палитра NanoVG
        if (fontDropdownOpen) {
            if (fontDropSb.mouseClicked(mx, my, button, fontDropScroll, v -> fontDropScroll = v)) return true;
            for (HitBtn hit : fontDropHits) {
                if (hover(mx, my, hit.x, hit.y, hit.w, hit.h) && hit.id.startsWith("pick_font:")) {
                    GuiNode sel = selectedNode();
                    if (sel != null) {
                        pushUndo();
                        String picked = hit.id.substring("pick_font:".length());
                        if (fontDropdownForRow && !sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                            sel.listRows.get(selectedListRowIdx).font = "default".equals(picked) ? "" : picked;
                        } else {
                            sel.font = "default".equals(picked) ? "" : picked;
                        }
                        syncLiveIfNeeded(doc);
                    }
                    fontDropdownOpen = false;
                    fontDropdownForRow = false;
                    return true;
                }
            }
            fontDropdownOpen = false;
            return true;
        }
        if (animDropdownCat != null) {
            if (animDropSb.mouseClicked(mx, my, button, animDropScroll, v -> animDropScroll = v)) return true;
            for (HitBtn hit : animDropHits) {
                if (hover(mx, my, hit.x, hit.y, hit.w, hit.h) && hit.id.startsWith("pick_anim:")) {
                    String picked = hit.id.substring("pick_anim:".length());
                    String norm = "none".equals(picked) ? "" : picked;
                    if (animDropdownCat.startsWith("scr_")) {
                        ParsedScreenBlock scr = activeScreen();
                        if (scr != null) {
                            String scrKey = "stu_scr:" + activeScreenIdx + ":" + scr.title;
                            switch (animDropdownCat.substring(4)) {
                                case "enter" -> {
                                    scr.enterAnim = norm;
                                    scrAnimExitTestStartMs = 0L;
                                    UiAnimEngine.resetEnterTime(scrKey);
                                }
                                case "idle" -> scr.idleAnim = norm;
                                case "exit" -> {
                                    scr.exitAnim = norm;
                                    if (!norm.isEmpty()) {
                                        scrAnimExitTestStartMs = System.currentTimeMillis();
                                        scrAnimExitTestDurMs = Math.max(60, scr.animOutMs);
                                    }
                                }
                                case "ease" -> scr.animEase = "ease_out".equals(picked) ? "" : picked;
                            }
                            dirtyOnCanvas = true;
                            syncLiveIfNeeded(doc);
                        }
                    } else {
                        GuiNode sel = selectedNode();
                        if (sel != null) {
                            pushUndo();
                            String aKey = nodeAnimKey(sel, selectedNodeIdx);
                            switch (animDropdownCat) {
                                case "hover" -> sel.hoverAnim = norm;
                                case "enter" -> {
                                    sel.enterAnim = norm;
                                    UiAnimEngine.resetEnterTime(aKey);
                                }
                                case "exit" -> {
                                    sel.exitAnim = norm;
                                    if (!norm.isEmpty()) {
                                        animExitTestKey = aKey;
                                        animExitTestStartMs = System.currentTimeMillis();
                                        animExitTestDurMs = sel.animOutMs;
                                    }
                                }
                                case "idle" -> sel.idleAnim = norm;
                                case "list" -> sel.listAnim = norm;
                                case "text" -> {
                                    sel.textAnim = norm;
                                    UiAnimEngine.resetAllTextAnims();
                                }
                                case "after" -> {
                                    sel.animAfter = norm;
                                    UiAnimEngine.replayScope("stu:" + activeScreenIdx);
                                }
                                case "row_text" -> {
                                    ListRowNode sr = selectedListRow(sel);
                                    if (sr != null) {
                                        sr.textAnim = norm;
                                        UiAnimEngine.resetAllTextAnims();
                                    }
                                }
                                case "cell_text" -> {
                                    ListRowNode sr = selectedListRow(sel);
                                    CellBoxNode cb = sr == null ? null : sr.boxForTab(rowModalTab);
                                    if (cb != null) {
                                        cb.textAnim = norm;
                                        UiAnimEngine.resetAllTextAnims();
                                    }
                                }
                                case "rw_text" -> {
                                    RowWidgetNode rw = selectedRowWidget(sel);
                                    if (rw != null) {
                                        rw.textAnim = norm;
                                        UiAnimEngine.resetAllTextAnims();
                                    }
                                }
                                case "ease" -> sel.animEase = "ease_out".equals(picked) ? "" : picked;
                                case "bar_dir" -> {
                                    BarDirection bd = BarDirection.byName(picked);
                                    if (bd != null) sel.barDir = bd;
                                }
                                case "bar_style" -> {
                                    sel.barStyle = ScreenMeta.normalizeBarStyle(picked);
                                    if ("ring".equals(sel.barStyle)) sel.barDir = BarDirection.RING;
                                    else if ("radial".equals(sel.barStyle)) sel.barDir = BarDirection.RADIAL;
                                    else if (sel.barDir == BarDirection.RING || sel.barDir == BarDirection.RADIAL) {
                                        sel.barDir = BarDirection.LEFT_TO_RIGHT;
                                    }
                                }
                                case "slider_style" -> sel.widgetStyle = ScreenMeta.normalizeSliderStyle(picked);
                                case "toggle_style" -> sel.widgetStyle = ScreenMeta.normalizeToggleStyle(picked);
                                case "input_style" -> sel.widgetStyle = ScreenMeta.normalizeInputStyle(picked);
                                case "button_style" -> sel.widgetStyle = ScreenMeta.normalizeButtonStyle(picked);
                                case "slot_kind" -> {
                                    for (SlotElement.Content c : SlotElement.Content.values()) {
                                        if (c.name().equalsIgnoreCase(picked)) {
                                            sel.slotContent = c;
                                            break;
                                        }
                                    }
                                }
                            }
                            syncLiveIfNeeded(doc);
                        }
                    }
                    animDropdownCat = null;
                    return true;
                }
            }
            animDropdownCat = null;
            return true;
        }
        if (colorPickerField != null && selectedNode() != null) {
            int pw = 172, ph = 240;
            if (hover(mx, my, cpX, cpY, pw, ph)) {
                if (hover(mx, my, cpX + pw - 16, cpY + 4, 12, 12)) {
                    colorPickerField = null;
                    cpDragZone = 0;
                    return true;
                }
                int svX = cpX + 8, svY = cpY + 20, svW = 118, svH = 84;
                int hueX = svX + svW + 6, hueW = 14;
                int alpX = hueX + hueW + 5, alpW = 13;
                if (hover(mx, my, svX, svY, svW, svH)) {
                    cpDragZone = 1;
                    pushUndo();
                    applyPickerMouse(doc, selectedNode(), mx, my);
                    return true;
                }
                if (hover(mx, my, hueX, svY, hueW, svH)) {
                    cpDragZone = 2;
                    pushUndo();
                    applyPickerMouse(doc, selectedNode(), mx, my);
                    return true;
                }
                if (hover(mx, my, alpX, svY, alpW, svH)) {
                    cpDragZone = 3;
                    pushUndo();
                    applyPickerMouse(doc, selectedNode(), mx, my);
                    return true;
                }
                int slY = svY + svH + 6;
                int slW = 14;
                for (int i = 0; i < COLOR_SLOT_COUNT; i++) {
                    int sx = cpX + 8 + i * (slW + 2);
                    if (hover(mx, my, sx, slY, slW, 11)) {
                        activeColorSlot = i;
                        if (button == 1) {
                            COLOR_SLOT_USED[i] = false;
                            COLOR_SLOTS[i] = 0;
                            return true;
                        }
                        if (COLOR_SLOT_USED[i]) {
                            pushUndo();
                            setNodeColorOnly(selectedNode(), colorPickerField, COLOR_SLOTS[i]);
                            syncHsbFromArgb(COLOR_SLOTS[i]);
                            syncLiveIfNeeded(doc);
                        } else {
                            int cur = readColorFieldVal(selectedNode(), colorPickerField);
                            if (cur != 0) {
                                writeActiveColorSlot(cur);
                                syncHsbFromArgb(cur);
                            }
                        }
                        return true;
                    }
                }
                int gridY = slY + 26;
                int cw = 18, ch = 15;
                for (int i = 0; i < VANILLA_COLORS.length; i++) {
                    int vx = cpX + 8 + (i % 8) * (cw + 2);
                    int vy = gridY + (i / 8) * (ch + 2);
                    if (hover(mx, my, vx, vy, cw, ch)) {
                        pushUndo();
                        int vc = VANILLA_COLORS[i];
                        setNodeColorAndSelectedSlot(selectedNode(), colorPickerField, vc);
                        syncHsbFromArgb(vc);
                        syncLiveIfNeeded(doc);
                        return true;
                    }
                }
                int codeY = gridY + 36;
                int btnY = codeY + 14;
                int bW1 = 48, bW2 = 48, bW3 = pw - 16 - bW1 - bW2 - 6;
                int bX1 = cpX + 8;
                int bX2 = bX1 + bW1 + 3;
                int bX3 = bX2 + bW2 + 3;
                int pureRgb = java.awt.Color.HSBtoRGB(cpHue, cpSat, cpBri) & 0x00FFFFFF;
                String hexTag = String.format(Locale.ROOT, "&#%06X", pureRgb);
                String rgbTag = "<rgb(" + ((pureRgb >> 16) & 0xFF) + "," + ((pureRgb >> 8) & 0xFF) + "," + (pureRgb & 0xFF) + ")>";
                if (hover(mx, my, bX1, btnY, bW1, 14)) {
                    Minecraft.getInstance().keyboardHandler.setClipboard(hexTag);
                    ClientToasts.push(tr("&aСкопирован HEX-тег: &f" + hexTag + " &7(вставьте в текст)",
                            "&aCopied HEX tag: &f" + hexTag + " &7(paste into text)"));
                    return true;
                }
                if (hover(mx, my, bX2, btnY, bW2, 14)) {
                    Minecraft.getInstance().keyboardHandler.setClipboard(rgbTag);
                    ClientToasts.push(tr("&aСкопирован RGB-тег: &f" + rgbTag + " &7(вставьте в текст)",
                            "&aCopied RGB tag: &f" + rgbTag + " &7(paste into text)"));
                    return true;
                }
                if (hover(mx, my, bX3, btnY, bW3, 14)) {
                    Minecraft.getInstance().keyboardHandler.setClipboard(hexTag);
                    GuiNode sn = selectedNode();
                    if (sn != null) {
                        pushUndo();
                        sn.text = (sn.text == null ? "" : sn.text) + hexTag;
                        syncLiveIfNeeded(doc);
                        ClientToasts.push(tr("&aДобавлен тег &f" + hexTag + " &aв текст элемента (и в буфер)",
                                "&aInserted &f" + hexTag + " &ainto element text (and clipboard)"));
                    }
                    return true;
                }
                int clrY = btnY + 18;
                if (hover(mx, my, cpX + 8, clrY, pw - 16, 13)) {
                    pushUndo();
                    setNodeColorOnly(selectedNode(), colorPickerField, 0);
                    syncLiveIfNeeded(doc);
                    return true;
                }
                return true;
            }
            colorPickerField = null;
            cpDragZone = 0;
        }

        // 0.45. Плавающий выборщик замены/оверлея ванильных меню и HUD-ов (v1.4.0 / v1.5.3)
        if (vanillaPickerOpen) {
            if (!hover(mx, my, vpX, vpY, vpW, vpH)) {
                vanillaPickerOpen = false;
                return true;
            }
            for (int i = vanillaPickerHits.size() - 1; i >= 0; i--) {
                HitBtn hb = vanillaPickerHits.get(i);
                if (hover(mx, my, hb.x, hb.y, hb.w, hb.h)) {
                    ParsedScreenBlock scr = activeScreen();
                    if ("vp:mode_replace".equals(hb.id)) {
                        vanillaPickerOverlay = false;
                        if (scr != null && !scr.vanillaReplace.isEmpty() && !isVanillaHudTarget(scr.vanillaReplace)) {
                            scr.vanillaOverlayMode = false;
                            dirtyOnCanvas = true;
                        }
                    } else if ("vp:mode_overlay".equals(hb.id)) {
                        vanillaPickerOverlay = true;
                        if (scr != null && !scr.vanillaReplace.isEmpty() && !isVanillaHudTarget(scr.vanillaReplace)) {
                            scr.vanillaOverlayMode = true;
                            scr.isHud = false;
                            scr.dimBackground = false;
                            if (scr.targetClause == null || scr.targetClause.isBlank() || "to player".equalsIgnoreCase(scr.targetClause.strip())) {
                                scr.targetClause = "for player";
                            }
                            dirtyOnCanvas = true;
                        }
                    } else if ("vp:toggle_bg".equals(hb.id)) {
                        showVanillaBackdrop = !showVanillaBackdrop;
                    } else if ("vp:clear".equals(hb.id)) {
                        if (scr != null) {
                            scr.vanillaReplace = "";
                            scr.vanillaOverlayMode = false;
                            dirtyOnCanvas = true;
                        }
                        vanillaPickerOpen = false;
                        ClientToasts.push(tr("&7Привязка к ванильному UI снята", "&7Vanilla UI binding cleared"));
                    } else if (hb.id.startsWith("vp:bind:")) {
                        String id = hb.id.substring(8);
                        if (scr != null) {
                            scr.vanillaReplace = id;
                            boolean hudMode = isVanillaHudTarget(id);
                            scr.isHud = hudMode;
                            scr.vanillaOverlayMode = !hudMode && vanillaPickerOverlay;
                            if (scr.vanillaOverlayMode) {
                                scr.dimBackground = false;
                            }
                            scr.targetClause = (hudMode || scr.vanillaOverlayMode) ? "for player" : "to player";
                            showVanillaBackdrop = true;
                            dirtyOnCanvas = true;
                            ClientToasts.push(tr(
                                    (scr.vanillaOverlayMode ? "&aОверлей поверх ванильного меню: &e" : "&aПривязка к ванильному UI: &e")
                                            + vanillaShortLabel(id) + " &7(примените в скрипт)",
                                    (scr.vanillaOverlayMode ? "&aOverlay on vanilla menu: &e" : "&aVanilla UI binding: &e")
                                            + vanillaShortLabel(id) + " &7(apply to script)"));
                        }
                        vanillaPickerOpen = false;
                    } else if (hb.id.startsWith("vp:preset:")) {
                        String id = hb.id.substring(10);
                        vanillaPickerOpen = false;
                        createVanillaReplacementPreset(doc, id, vanillaPickerOverlay);
                    }
                    return true;
                }
            }
            return true;
        }

        // 0.5. Плавающее модальное окно визуальной настройки строки списка, боксов и виджетов
        if (rowModalOpen) {
            if (!hover(mx, my, rmX, rmY, rmW, rmH)) {
                rowModalOpen = false;
                return true;
            }
            // Интерактивное перетаскивание виджетов прямо на превью строки сверху
            GuiNode selModal = selectedNode();
            if (rowModalTab == 4 && selModal != null && "list".equals(selModal.kind)
                    && hover(mx, my, rmPvRowX - 10, rmPvRowY - 10, rmPvRowW + 20, rmPvRowH + 20)) {
                ListRowNode sr = selectedListRow(selModal);
                if (sr != null && !sr.widgets.isEmpty()) {
                    float invSc = 1.0f / Math.max(0.05f, rmPvScale);
                    int localMx = Math.round((mx - rmPvRowX) * invSc);
                    int localMy = Math.round((my - rmPvRowY) * invSc);
                    for (int wi = sr.widgets.size() - 1; wi >= 0; wi--) {
                        RowWidgetNode rw = sr.widgets.get(wi);
                        if (hover(localMx, localMy, rw.x - 3, rw.y - 3, rw.w + 6, rw.h + 6)) {
                            selectedRowWidgetIdx = wi;
                            pushUndo();
                            dragMode = DragMode.ROW_WIDGET_MOVE;
                            dragStartMouseX = mx;
                            dragStartMouseY = my;
                            dragStartX = rw.x;
                            dragStartY = rw.y;
                            return true;
                        }
                    }
                }
            }
            for (HitBtn hit : rowModalHits) {
                if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                    handleActionId(doc, hit.id, mx, my, button);
                    return true;
                }
            }
            return true;
        }

        // 1. Выпадающий список экранов
        if (screenDropdownOpen) {
            for (HitBtn hit : dropdownHits) {
                if (hover(mx, my, hit.x, hit.y, hit.w, hit.h) && hit.id.startsWith("pick_scr:")) {
                    activeScreenIdx = Integer.parseInt(hit.id.substring("pick_scr:".length()));
                    selectedNodeIdx = -1;
                    layerFilter = null;
                    undoStack.clear();
                    redoStack.clear();
                    screenDropdownOpen = false;
                    return true;
                }
            }
            screenDropdownOpen = false;
            return true;
        }

        // 2. Верхняя панель управления
        if (my < viewY + TOP_BAR_H) {
            for (HitBtn hit : topHits) {
                if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                    handleActionId(doc, hit.id);
                    return true;
                }
            }
            return true;
        }

        // 3. Плавающие панели инструментов (проверяем в обратном порядке отрисовки: Инспектор -> Слои -> Палитра)
        if (!allPanelsHiddenTab) {
            if (inspectorDock.open && hover(mx, my, inspectorDock.x, inspectorDock.y, inspectorDock.w, inspectorDock.currentH())) {
                if (inspectorDock.vScroll.mouseClicked(mx, my, button, inspectorDock.scroll, v -> inspectorDock.scroll = v)) return true;
                return clickDock(inspectorDock, inspectorHits, doc, mx, my, button);
            }
            if (layersDock.open && hover(mx, my, layersDock.x, layersDock.y, layersDock.w, layersDock.currentH())) {
                if (layersDock.vScroll.mouseClicked(mx, my, button, layersDock.scroll, v -> layersDock.scroll = v)) return true;
                return clickLayersDock(doc, mx, my, button);
            }
            if (paletteDock.open && hover(mx, my, paletteDock.x, paletteDock.y, paletteDock.w, paletteDock.currentH())) {
                if (paletteDock.vScroll.mouseClicked(mx, my, button, paletteDock.scroll, v -> paletteDock.scroll = v)) return true;
                return clickDock(paletteDock, paletteHits, doc, mx, my, button);
            }
        }

        // 4. Клик по холсту: ПКМ или СКМ — панорамирование
        if (button == 1 || button == 2) {
            dragMode = DragMode.CANVAS_PAN;
            dragStartMouseX = mx;
            dragStartMouseY = my;
            dragStartPanX = panX;
            dragStartPanY = panY;
            return true;
        }

        ParsedScreenBlock scr = activeScreen();
        if (scr == null) return true;

        int vmx = Math.round((mx - stageX) / effScale);
        int vmy = Math.round((my - stageY) / effScale);

        // Проверяем маркеры ресайза выделенного элемента
        GuiNode sel = selectedNode();
        if (sel != null && sel.editorVisible && !sel.editorLocked) {
            int[] b = nodeBounds(font, sel, virtualW, virtualH);
            DragMode handle = hitResizeHandle(vmx, vmy, b[0], b[1], b[2], b[3]);
            if (handle != DragMode.NONE) {
                pushUndo();
                dragMode = handle;
                dragStartMouseX = vmx;
                dragStartMouseY = vmy;
                dragStartX = sel.x;
                dragStartY = sel.y;
                dragStartW = b[2];
                dragStartH = b[3];
                return true;
            }
        }

        // Находим все видимые незаблокированные элементы под курсором (сверху вниз по слоям)
        List<Integer> drawOrder = getSortedDrawOrder(scr);
        List<Integer> hitsUnderMouse = new ArrayList<>();
        for (int i = drawOrder.size() - 1; i >= 0; i--) {
            int idx = drawOrder.get(i);
            GuiNode node = scr.nodes.get(idx);
            if (!node.editorVisible || node.editorLocked) continue;
            if (node.scriptHidden && !showScriptHidden && idx != selectedNodeIdx) continue;
            if (layerFilter != null && node.layer != layerFilter && idx != selectedNodeIdx) continue;
            int[] b = nodeBounds(font, node, virtualW, virtualH);
            if (vmx >= b[0] && vmy >= b[1] && vmx < b[0] + b[2] && vmy < b[1] + b[3]) {
                hitsUnderMouse.add(idx);
            }
        }

            if (!hitsUnderMouse.isEmpty()) {
                int pickIdx = hitsUnderMouse.get(0);
                // Alt+Клик циклически выбирает элементы, лежащие друг под другом
                if (Screen.hasAltDown() && hitsUnderMouse.size() > 1) {
                    int curPos = hitsUnderMouse.indexOf(selectedNodeIdx);
                    if (curPos >= 0) {
                        pickIdx = hitsUnderMouse.get((curPos + 1) % hitsUnderMouse.size());
                    }
                }
                if (Screen.hasShiftDown()) {
                    if (selectedNodes.contains(pickIdx)) {
                        selectedNodes.remove(pickIdx);
                        if (selectedNodeIdx == pickIdx) {
                            selectedNodeIdx = selectedNodes.isEmpty() ? -1 : selectedNodes.iterator().next();
                        }
                    } else {
                        selectedNodes.add(pickIdx);
                        selectedNodeIdx = pickIdx;
                    }
                    return true;
                }
                if (!selectedNodes.contains(pickIdx)) {
                    selectNode(doc, pickIdx);
                } else {
                    selectedNodeIdx = pickIdx;
                }
                GuiNode picked = scr.nodes.get(pickIdx);
                if (!picked.editorLocked) {
                    pushUndo();
                    dragMode = DragMode.NODE_MOVE;
                    dragStartMouseX = vmx;
                    dragStartMouseY = vmy;
                    dragStartX = picked.x;
                    dragStartY = picked.y;
                    multiDragStarts.clear();
                    for (int si : selectedNodes) {
                        if (si >= 0 && si < scr.nodes.size()) {
                            GuiNode sn = scr.nodes.get(si);
                            if (!sn.editorLocked) {
                                multiDragStarts.add(new int[]{si, sn.x, sn.y});
                            }
                        }
                    }
                }
                return true;
            }

            // Зажатие в пустом месте — квадрат выделения (marquee)
            if (!Screen.hasShiftDown()) {
                selectedNodeIdx = -1;
                selectedNodes.clear();
            }
            marqueeStartVX = marqueeCurVX = vmx;
            marqueeStartVY = marqueeCurVY = vmy;
            dragMode = DragMode.MARQUEE;
            return true;
    }

    private static boolean tryStartDockResize(FloatingDock dock, int mx, int my) {
        int ch = dock.currentH();
        boolean belowHdr = my >= dock.y + 20;
        boolean left = (belowHdr || mx < dock.x + 4) && mx <= dock.x + 4;
        boolean right = belowHdr && mx >= dock.x + dock.w - 4;
        boolean bottom = !dock.collapsed && my >= dock.y + ch - 5;
        if (!left && !right && !bottom) {
            return false;
        }
        dragMode = DragMode.DOCK_RESIZE;
        draggedDock = dock;
        dockResizeLeft = left;
        dockResizeRight = right;
        dockResizeBottom = bottom;
        dragStartMouseX = mx;
        dragStartMouseY = my;
        dragStartX = dock.x;
        dragStartY = dock.y;
        dragStartW = dock.w;
        dragStartH = dock.h;
        return true;
    }

    private static void applyLayersHScrollFromMouse(int mx) {
        if (layersDock.maxHorizScroll <= 0 || layersHBarW <= layersHThumbW) return;
        int trackSpan = Math.max(1, layersHBarW - layersHThumbW);
        int pos = Math.max(0, Math.min(trackSpan, mx - layersHBarX - layersHGrab));
        layersDock.horizScroll = Math.round((float) pos * layersDock.maxHorizScroll / (float) trackSpan);
    }

    private static boolean clickDock(FloatingDock dock, List<HitBtn> hits, ScriptDocument doc, int mx, int my, int button) {
        if (tryStartDockResize(dock, mx, my)) {
            return true;
        }
        // Кнопки в шапке и внутри панели
        for (HitBtn hit : hits) {
            if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                handleActionId(doc, hit.id, mx, my, button);
                return true;
            }
        }
        // Перетаскивание за шапку панели
        if (my < dock.y + 20) {
            dragMode = DragMode.DOCK_MOVE;
            draggedDock = dock;
            dragStartMouseX = mx - dock.x;
            dragStartMouseY = my - dock.y;
            return true;
        }
        return true;
    }

    private static boolean clickLayersDock(ScriptDocument doc, int mx, int my, int button) {
        if (tryStartDockResize(layersDock, mx, my)) {
            return true;
        }
        for (HitBtn hit : layerBtnHits) {
            if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                handleActionId(doc, hit.id, mx, my, button);
                return true;
            }
        }
        ParsedScreenBlock scr = activeScreen();
        if (scr != null && !layersDock.collapsed) {
            for (LayerRowHit row : layerRowHits) {
                if (hover(mx, my, row.x, row.y, row.w, row.h)) {
                    if (row.isGroupHeader) {
                        String gName = row.groupName;
                        List<Integer> members = new ArrayList<>();
                        for (int i = 0; i < scr.nodes.size(); i++) {
                            if (gName.equals(scr.nodes.get(i).group == null ? "" : scr.nodes.get(i).group.strip())) {
                                members.add(i);
                            }
                        }
                        if (mx >= row.lockX - 1 && mx < row.lockX + 12) {
                            boolean allLocked = !members.isEmpty();
                            for (int mi : members) if (!scr.nodes.get(mi).editorLocked) { allLocked = false; break; }
                            for (int mi : members) scr.nodes.get(mi).editorLocked = !allLocked;
                            return true;
                        }
                        if (mx >= row.eyeX - 1 && mx < row.eyeX + 12) {
                            boolean anyVis = false;
                            for (int mi : members) if (scr.nodes.get(mi).editorVisible) { anyVis = true; break; }
                            for (int mi : members) scr.nodes.get(mi).editorVisible = !anyVis;
                            return true;
                        }
                        if (mx >= row.ejectX - 1 && mx < row.ejectX + 12) {
                            pushUndo();
                            for (int mi : members) scr.nodes.get(mi).group = "";
                            collapsedGroups.remove(gName);
                            dirtyOnCanvas = true;
                            syncLiveIfNeeded(doc);
                            return true;
                        }
                        if (mx >= row.dragTogX - 1 && mx < row.dragTogX + 12) {
                            pushUndo();
                            boolean anyDrag = false;
                            for (int mi : members) if (scr.nodes.get(mi).draggable || scr.nodes.get(mi).dragHandle) { anyDrag = true; break; }
                            for (int mi : members) {
                                scr.nodes.get(mi).draggable = !anyDrag;
                                if (anyDrag) scr.nodes.get(mi).dragHandle = false;
                            }
                            dirtyOnCanvas = true;
                            syncLiveIfNeeded(doc);
                            return true;
                        }
                        if (mx < row.x + 25) {
                            if (collapsedGroups.contains(gName)) collapsedGroups.remove(gName);
                            else collapsedGroups.add(gName);
                            return true;
                        }
                        // Клик по шапке группы выделяет все элементы группы для общего перемещения на холсте
                        selectedNodes.clear();
                        selectedNodes.addAll(members);
                        selectedNodeIdx = members.isEmpty() ? -1 : members.get(0);
                        return true;
                    }
                    GuiNode n = scr.nodes.get(row.nodeIndex);
                    if (mx >= row.eyeX - 1 && mx < row.eyeX + 12) {
                        n.editorVisible = !n.editorVisible;
                        return true;
                    }
                    if (mx >= row.lockX - 1 && mx < row.lockX + 12) {
                        n.editorLocked = !n.editorLocked;
                        return true;
                    }
                    if (row.ejectX > 0 && mx >= row.ejectX - 1 && mx < row.ejectX + 11) {
                        pushUndo();
                        n.group = "";
                        dirtyOnCanvas = true;
                        syncLiveIfNeeded(doc);
                        return true;
                    }
                    if (mx >= row.badgeX && mx < row.badgeX + row.badgeW) {
                        pushUndo();
                        n.layer += (button == 1 ? -1 : 1);
                        selectNode(doc, row.nodeIndex);
                        syncLiveIfNeeded(doc);
                        return true;
                    }
                    selectNode(doc, row.nodeIndex);
                    if (button == 0) {
                        dragMode = DragMode.LAYER_REORDER;
                        layerDragNodeIdx = row.nodeIndex;
                        layerDragInsertSlot = -1;
                        layerDragTargetGroup = null;
                        dragStartMouseX = mx;
                        dragStartMouseY = my;
                    }
                    return true;
                }
            }
        }
        return clickDock(layersDock, List.of(), doc, mx, my, button);
    }

    private static void moveNodeInStack(ScriptDocument doc, ParsedScreenBlock scr, int idx, boolean upVisual) {
        if (idx < 0 || idx >= scr.nodes.size()) return;
        pushUndo();
        GuiNode node = scr.nodes.get(idx);
        List<Integer> order = getSortedDrawOrder(scr);
        int pos = order.indexOf(idx);
        if (upVisual) {
            if (pos >= 0 && pos + 1 < order.size()) {
                int targetIdx = order.get(pos + 1);
                GuiNode above = scr.nodes.get(targetIdx);
                if (above.layer > node.layer + 1) {
                    // Не перепрыгиваем через промежуточные слои (например 0 -> 1, а не сразу 0 -> 2)
                    node.layer++;
                    selectedNodeIdx = idx;
                } else {
                    node.layer = Math.max(node.layer, above.layer);
                    scr.nodes.remove(idx);
                    int insertAt = scr.nodes.indexOf(above) + 1;
                    scr.nodes.add(insertAt, node);
                    selectedNodeIdx = insertAt;
                }
            } else {
                node.layer++;
                selectedNodeIdx = idx;
            }
        } else {
            if (pos > 0) {
                int targetIdx = order.get(pos - 1);
                GuiNode below = scr.nodes.get(targetIdx);
                if (below.layer < node.layer - 1) {
                    // Не перепрыгиваем через промежуточные слои (например 2 -> 1, а не сразу 2 -> 0)
                    node.layer--;
                    selectedNodeIdx = idx;
                } else {
                    node.layer = Math.min(node.layer, below.layer);
                    scr.nodes.remove(idx);
                    int insertAt = scr.nodes.indexOf(below);
                    scr.nodes.add(insertAt, node);
                    selectedNodeIdx = insertAt;
                }
            } else {
                node.layer--;
                selectedNodeIdx = idx;
            }
        }
        selectedNodes.clear();
        selectedNodes.add(selectedNodeIdx);
        syncLiveIfNeeded(doc);
    }

    /** Переставляет элемент в стеке слоёв и/или перемещает его в группу (или достаёт из группы) после drag-and-drop. */
    private static void reorderLayerByDrop(ScriptDocument doc, ParsedScreenBlock scr, int draggedNodeIdx, int targetDisplaySlot, String targetGroup) {
        if (scr == null || draggedNodeIdx < 0 || draggedNodeIdx >= scr.nodes.size()) {
            return;
        }
        GuiNode moving = scr.nodes.get(draggedNodeIdx);
        // 1) Сброс прямо на шапку группы — добавляем элемент в эту группу
        if (targetGroup != null && !targetGroup.isBlank()) {
            if (!targetGroup.equals(moving.group)) {
                pushUndo();
                moving.group = targetGroup.strip();
                collapsedGroups.remove(moving.group);
                dirtyOnCanvas = true;
                syncLiveIfNeeded(doc);
            }
            return;
        }
        if (lastLayerDisplayRows.isEmpty() || targetDisplaySlot < 0) {
            return;
        }
        // Определяем целевую группу и целевой слот в psOrder по отображаемой позиции
        String nextGroup = "";
        int clampedSlot = Math.max(0, Math.min(lastLayerDisplayRows.size(), targetDisplaySlot));
        if (clampedSlot > 0 && clampedSlot < lastLayerDisplayRows.size()) {
            LayerDisplayRow aboveRow = lastLayerDisplayRows.get(clampedSlot - 1);
            LayerDisplayRow belowRow = lastLayerDisplayRows.get(clampedSlot);
            if (!aboveRow.groupName().isEmpty() && aboveRow.groupName().equals(belowRow.groupName())) {
                nextGroup = aboveRow.groupName();
            } else if (aboveRow.isGroupHeader() && !collapsedGroups.contains(aboveRow.groupName())) {
                nextGroup = aboveRow.groupName();
            }
        } else if (clampedSlot > 0 && clampedSlot == lastLayerDisplayRows.size()) {
            LayerDisplayRow lastRow = lastLayerDisplayRows.get(clampedSlot - 1);
            if (lastRow.isGroupHeader()) {
                nextGroup = lastRow.groupName();
            }
        }

        // Конвертируем displaySlot -> psOrderSlot
        int psSlot = 0;
        for (int i = 0; i < clampedSlot && i < lastLayerDisplayRows.size(); i++) {
            LayerDisplayRow dr = lastLayerDisplayRows.get(i);
            if (!dr.isGroupHeader()) {
                psSlot++;
            } else if (collapsedGroups.contains(dr.groupName())) {
                psSlot += dr.groupMembers().size();
            }
        }
        psSlot = Math.max(0, Math.min(lastLayersPsOrder.size(), psSlot));

        int fromSlot = lastLayersPsOrder.indexOf(draggedNodeIdx);
        boolean groupChanged = !nextGroup.equals(moving.group == null ? "" : moving.group.strip());
        boolean orderChanged = fromSlot >= 0 && psSlot != fromSlot && psSlot != fromSlot + 1;
        if (!groupChanged && !orderChanged) {
            return;
        }
        pushUndo();
        moving.group = nextGroup;
        if (orderChanged && !lastLayersPsOrder.isEmpty()) {
            if (psSlot <= 0) {
                GuiNode topRef = scr.nodes.get(lastLayersPsOrder.get(0));
                if (layerFilter == null) {
                    moving.layer = Math.max(moving.layer, topRef.layer);
                }
                scr.nodes.remove(moving);
                int idx = scr.nodes.indexOf(topRef);
                scr.nodes.add(idx >= 0 ? idx + 1 : scr.nodes.size(), moving);
            } else if (psSlot >= lastLayersPsOrder.size()) {
                GuiNode botRef = scr.nodes.get(lastLayersPsOrder.get(lastLayersPsOrder.size() - 1));
                if (layerFilter == null) {
                    moving.layer = Math.min(moving.layer, botRef.layer);
                }
                scr.nodes.remove(moving);
                int idx = scr.nodes.indexOf(botRef);
                scr.nodes.add(Math.max(0, idx), moving);
            } else {
                GuiNode above = scr.nodes.get(lastLayersPsOrder.get(psSlot - 1));
                GuiNode below = scr.nodes.get(lastLayersPsOrder.get(psSlot));
                scr.nodes.remove(moving);
                if (above.layer == below.layer) {
                    moving.layer = below.layer;
                    int bIdx = scr.nodes.indexOf(below);
                    scr.nodes.add(bIdx >= 0 ? bIdx + 1 : scr.nodes.size(), moving);
                } else if (psSlot > fromSlot) {
                    if (layerFilter == null) moving.layer = below.layer;
                    int bIdx = scr.nodes.indexOf(below);
                    scr.nodes.add(bIdx >= 0 ? bIdx + 1 : scr.nodes.size(), moving);
                } else {
                    if (layerFilter == null) moving.layer = above.layer;
                    int aIdx = scr.nodes.indexOf(above);
                    scr.nodes.add(Math.max(0, aIdx), moving);
                }
            }
        }
        selectedNodeIdx = scr.nodes.indexOf(moving);
        selectedNodes.clear();
        if (selectedNodeIdx >= 0) selectedNodes.add(selectedNodeIdx);
        dirtyOnCanvas = true;
        syncLiveIfNeeded(doc);
    }

    public static boolean mouseDragged(Font font, int mx, int my, int button) {
        if (fontDropSb.mouseDragged(my, v -> fontDropScroll = v)) return true;
        if (animDropSb.mouseDragged(my, v -> animDropScroll = v)) return true;
        if (inspectorDock.vScroll.mouseDragged(my, v -> inspectorDock.scroll = v)) return true;
        if (layersDock.vScroll.mouseDragged(my, v -> layersDock.scroll = v)) return true;
        if (paletteDock.vScroll.mouseDragged(my, v -> paletteDock.scroll = v)) return true;
        if (cpDragZone != 0 && colorPickerField != null && selectedNode() != null) {
            applyPickerMouse(null, selectedNode(), mx, my);
            return true;
        }
        if (expandedField != null && expandedInput.mouseDragged(font, mx)) return true;
        if (focusedField != null && activeField.mouseDragged(font, mx)) return true;
        if (dragMode == DragMode.NONE) return false;
        if (dragMode == DragMode.DOCK_MOVE && draggedDock != null) {
            draggedDock.x = mx - dragStartMouseX;
            draggedDock.y = my - dragStartMouseY;
            draggedDock.placed = true;
            return true;
        }
        if (dragMode == DragMode.LAYERS_HSCROLL) {
            applyLayersHScrollFromMouse(mx);
            return true;
        }
        if (dragMode == DragMode.LAYER_REORDER) {
            if (Math.abs(my - dragStartMouseY) >= 4 && !lastLayerDisplayRows.isEmpty()) {
                layerDragTargetGroup = null;
                for (LayerRowHit rh : layerRowHits) {
                    if (rh.isGroupHeader && my >= rh.y + 3 && my <= rh.y + rh.h - 3) {
                        layerDragTargetGroup = rh.groupName;
                        break;
                    }
                }
                int relY = my - (layersListTopY + 1 - layersDock.scroll);
                int slot = Math.round((float) relY / (float) LAYERS_ROW_PITCH);
                layerDragInsertSlot = Math.max(0, Math.min(lastLayerDisplayRows.size(), slot));
            }
            return true;
        }
        if (dragMode == DragMode.ROW_WIDGET_MOVE) {
            RowWidgetNode rw = selectedRowWidget(selectedNode());
            if (rw != null) {
                float invSc = 1.0f / Math.max(0.05f, rmPvScale);
                rw.x = dragStartX + Math.round((mx - dragStartMouseX) * invSc);
                rw.y = dragStartY + Math.round((my - dragStartMouseY) * invSc);
                dirtyOnCanvas = true;
            }
            return true;
        }
        if (dragMode == DragMode.DOCK_RESIZE && draggedDock != null) {
            int minW = 128;
            int maxW = Math.max(160, viewW - 16);
            if (dockResizeRight) {
                draggedDock.w = Math.max(minW, Math.min(maxW, dragStartW + (mx - dragStartMouseX)));
                draggedDock.placed = true;
            } else if (dockResizeLeft) {
                int newW = Math.max(minW, Math.min(maxW, dragStartW - (mx - dragStartMouseX)));
                draggedDock.x = dragStartX + (dragStartW - newW);
                draggedDock.w = newW;
                draggedDock.placed = true;
            }
            if (dockResizeBottom) {
                draggedDock.h = Math.max(90, Math.min(Math.max(90, viewH - TOP_BAR_H - 8), dragStartH + (my - dragStartMouseY)));
                draggedDock.placed = true;
            }
            return true;
        }
        if (dragMode == DragMode.CANVAS_PAN) {
            panX = dragStartPanX + (mx - dragStartMouseX);
            panY = dragStartPanY + (my - dragStartMouseY);
            return true;
        }
        if (dragMode == DragMode.MARQUEE) {
            marqueeCurVX = Math.round((mx - stageX) / effScale);
            marqueeCurVY = Math.round((my - stageY) / effScale);
            ParsedScreenBlock scr = activeScreen();
            if (scr != null) {
                int rx1 = Math.min(marqueeStartVX, marqueeCurVX);
                int ry1 = Math.min(marqueeStartVY, marqueeCurVY);
                int rx2 = Math.max(marqueeStartVX, marqueeCurVX);
                int ry2 = Math.max(marqueeStartVY, marqueeCurVY);
                if (Math.abs(rx2 - rx1) >= 2 || Math.abs(ry2 - ry1) >= 2) {
                    selectedNodes.clear();
                    int lastPicked = -1;
                    for (int i = 0; i < scr.nodes.size(); i++) {
                        GuiNode node = scr.nodes.get(i);
                        if (!node.editorVisible) continue;
                        if (node.scriptHidden && !showScriptHidden) continue;
                        if (layerFilter != null && node.layer != layerFilter) continue;
                        int[] b = nodeBounds(font, node, virtualW, virtualH);
                        if (b[0] + b[2] >= rx1 && b[0] <= rx2 && b[1] + b[3] >= ry1 && b[1] <= ry2) {
                            selectedNodes.add(i);
                            lastPicked = i;
                        }
                    }
                    selectedNodeIdx = lastPicked;
                }
            }
            return true;
        }

        GuiNode sel = selectedNode();
        if (sel == null || sel.editorLocked) return true;

        int vmx = Math.round((mx - stageX) / effScale);
        int vmy = Math.round((my - stageY) / effScale);
        int dx = vmx - dragStartMouseX;
        int dy = vmy - dragStartMouseY;
        int step = (snapToGrid && gridSize > 0 && !Screen.hasAltDown()) ? gridSize : 1;

        if (dragMode == DragMode.NODE_MOVE) {
            if (multiDragStarts.size() > 1) {
                ParsedScreenBlock scr = activeScreen();
                if (scr != null) {
                    for (int[] st : multiDragStarts) {
                        if (st[0] >= 0 && st[0] < scr.nodes.size()) {
                            GuiNode sn = scr.nodes.get(st[0]);
                            sn.x = snap(st[1] + dx, step);
                            sn.y = snap(st[2] + dy, step);
                        }
                    }
                }
            } else {
                sel.x = snap(dragStartX + dx, step);
                sel.y = snap(dragStartY + dy, step);
            }
            return true;
        }

        // Ресайз за 8 маркеров с учётом Anchor элемента
        int newW = dragStartW;
        int newH = dragStartH;
        int shiftLeft = 0;
        int shiftTop = 0;
        if (dragMode == DragMode.NODE_E || dragMode == DragMode.NODE_NE || dragMode == DragMode.NODE_SE) {
            newW = Math.max(4, snap(dragStartW + dx, step));
        }
        if (dragMode == DragMode.NODE_W || dragMode == DragMode.NODE_NW || dragMode == DragMode.NODE_SW) {
            newW = Math.max(4, snap(dragStartW - dx, step));
            shiftLeft = dragStartW - newW;
        }
        if (dragMode == DragMode.NODE_S || dragMode == DragMode.NODE_SE || dragMode == DragMode.NODE_SW) {
            newH = Math.max(4, snap(dragStartH + dy, step));
        }
        if (dragMode == DragMode.NODE_N || dragMode == DragMode.NODE_NE || dragMode == DragMode.NODE_NW) {
            newH = Math.max(4, snap(dragStartH - dy, step));
            shiftTop = dragStartH - newH;
        }

        int oldScreenX = sel.anchor.resolveX(virtualW, dragStartW, dragStartX);
        int oldScreenY = sel.anchor.resolveY(virtualH, dragStartH, dragStartY);
        int nextScreenX = oldScreenX + shiftLeft;
        int nextScreenY = oldScreenY + shiftTop;
        int baseAncX = sel.anchor.resolveX(virtualW, newW, 0);
        int baseAncY = sel.anchor.resolveY(virtualH, newH, 0);

        sel.w = newW;
        sel.h = newH;
        sel.x = nextScreenX - baseAncX;
        sel.y = nextScreenY - baseAncY;
        return true;
    }

    public static boolean mouseReleased(ScriptDocument doc) {
        if (fontDropSb.mouseReleased() | animDropSb.mouseReleased()
                | inspectorDock.vScroll.mouseReleased() | layersDock.vScroll.mouseReleased()
                | paletteDock.vScroll.mouseReleased()) {
            return true;
        }
        if (cpDragZone != 0) {
            cpDragZone = 0;
            syncLiveIfNeeded(doc);
            return true;
        }
        activeField.mouseReleased();
        expandedInput.mouseReleased();
        if (dragMode != DragMode.NONE) {
            if (dragMode == DragMode.LAYER_REORDER) {
                int dragged = layerDragNodeIdx;
                int slot = layerDragInsertSlot;
                String targetGrp = layerDragTargetGroup;
                dragMode = DragMode.NONE;
                layerDragNodeIdx = -1;
                layerDragInsertSlot = -1;
                layerDragTargetGroup = null;
                if (dragged >= 0 && (slot >= 0 || targetGrp != null)) {
                    reorderLayerByDrop(doc, activeScreen(), dragged, slot, targetGrp);
                }
                return true;
            }
            boolean wasNodeEdit = dragMode != DragMode.DOCK_MOVE
                    && dragMode != DragMode.DOCK_RESIZE
                    && dragMode != DragMode.LAYERS_HSCROLL
                    && dragMode != DragMode.CANVAS_PAN
                    && dragMode != DragMode.MARQUEE;
            dragMode = DragMode.NONE;
            draggedDock = null;
            if (wasNodeEdit) {
                syncLiveIfNeeded(doc);
            }
            return true;
        }
        return false;
    }

    public static boolean mouseScrolled(int mx, int my, double delta) {
        int step = (int) Math.signum(delta) * -14;
        if (fontDropdownOpen && fontDropMaxScroll > 0) {
            fontDropScroll = Math.max(0, Math.min(fontDropMaxScroll, fontDropScroll + (delta < 0 ? 1 : -1)));
            return true;
        }
        if (animDropdownCat != null && animDropMaxScroll > 0) {
            animDropScroll = Math.max(0, Math.min(animDropMaxScroll, animDropScroll + (delta < 0 ? 1 : -1)));
            return true;
        }
        if (rowModalOpen) {
            return true;
        }
        if (!allPanelsHiddenTab) {
            if (inspectorDock.open && !inspectorDock.collapsed
                    && hover(mx, my, inspectorDock.x, inspectorDock.y, inspectorDock.w, inspectorDock.currentH())) {
                inspectorDock.scroll = Math.max(0, Math.min(inspectorDock.maxScroll, inspectorDock.scroll + step));
                return true;
            }
            if (layersDock.open && !layersDock.collapsed
                    && hover(mx, my, layersDock.x, layersDock.y, layersDock.w, layersDock.currentH())) {
                layersDock.scroll = Math.max(0, Math.min(layersDock.maxScroll, layersDock.scroll + step));
                return true;
            }
            if (paletteDock.open && !paletteDock.collapsed
                    && hover(mx, my, paletteDock.x, paletteDock.y, paletteDock.w, paletteDock.currentH())) {
                paletteDock.scroll = Math.max(0, Math.min(paletteDock.maxScroll, paletteDock.scroll + step));
                return true;
            }
        }
        if (mx >= viewX && mx < viewX + viewW && my >= viewY + TOP_BAR_H && my < viewY + viewH) {
            float factor = delta > 0 ? 1.12f : (1f / 1.12f);
            canvasZoom = Math.max(0.35f, Math.min(2.75f, canvasZoom * factor));
            return true;
        }
        return false;
    }

    public static boolean keyPressed(ScriptDocument doc, int key) {
        boolean ctrl = Screen.hasControlDown();
        boolean shift = Screen.hasShiftDown();
        boolean alt = Screen.hasAltDown();

        if (ClientUiSettings.matches("redo", key, ctrl, shift, alt)
                || (ctrl && !alt && key == GLFW.GLFW_KEY_Y)
                || (ctrl && shift && !alt && key == GLFW.GLFW_KEY_Z)) {
            animDropdownCat = null;
            colorPickerField = null;
            cpDragZone = 0;
            redo(doc);
            return true;
        }
        if (ClientUiSettings.matches("undo", key, ctrl, shift, alt)
                || (ctrl && !shift && !alt && key == GLFW.GLFW_KEY_Z)) {
            animDropdownCat = null;
            colorPickerField = null;
            cpDragZone = 0;
            undo(doc);
            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE && animDropdownCat != null) {
            animDropdownCat = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && colorPickerField != null) {
            colorPickerField = null;
            cpDragZone = 0;
            return true;
        }
        if (expandedField != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                closeExpandedEditor(doc, false);
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                closeExpandedEditor(doc, true);
                return true;
            }
            if (expandedInput.keyPressed(key)) {
                if (!fieldUndoPushed) {
                    pushUndo();
                    fieldUndoPushed = true;
                }
                applyFieldLive(expandedField, expandedInput.value());
            }
            return true;
        }
        if (focusedField != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                focusedField = null;
                acFieldItems = List.of();
                return true;
            }
            if (!acFieldItems.isEmpty()) {
                if (key == GLFW.GLFW_KEY_DOWN) {
                    acFieldSel = (acFieldSel + 1) % acFieldItems.size();
                    return true;
                }
                if (key == GLFW.GLFW_KEY_UP) {
                    acFieldSel = (acFieldSel - 1 + acFieldItems.size()) % acFieldItems.size();
                    return true;
                }
                if (key == GLFW.GLFW_KEY_TAB) {
                    acceptFieldAutocomplete(doc, acFieldSel);
                    return true;
                }
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_TAB) {
                commitFocusedField(doc);
                acFieldItems = List.of();
                return true;
            }
            if (activeField.keyPressed(key)) {
                if (!fieldUndoPushed && !"el_search".equals(focusedField)) {
                    pushUndo();
                    fieldUndoPushed = true;
                }
                applyFieldLive(focusedField, activeField.value());
                refreshFieldAutocomplete();
            }
            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE && vanillaPickerOpen) {
            vanillaPickerOpen = false;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && rowModalOpen) {
            rowModalOpen = false;
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) {
            allPanelsHiddenTab = !allPanelsHiddenTab;
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_D) {
            duplicateSelected(doc);
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_C) {
            copySelectedNodes();
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_V) {
            pasteNodes(doc);
            return true;
        }
        GuiNode sel = selectedNode();
        if (sel != null && !sel.editorLocked) {
            int step = shift ? 5 : 1;
            if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
                deleteSelected(doc);
                return true;
            }
            if (key == GLFW.GLFW_KEY_LEFT) {
                pushUndo();
                sel.x -= step;
                syncLiveIfNeeded(doc);
                return true;
            }
            if (key == GLFW.GLFW_KEY_RIGHT) {
                pushUndo();
                sel.x += step;
                syncLiveIfNeeded(doc);
                return true;
            }
            if (key == GLFW.GLFW_KEY_UP) {
                pushUndo();
                sel.y -= step;
                syncLiveIfNeeded(doc);
                return true;
            }
            if (key == GLFW.GLFW_KEY_DOWN) {
                pushUndo();
                sel.y += step;
                syncLiveIfNeeded(doc);
                return true;
            }
        }
        return false;
    }

    public static boolean charTyped(char ch) {
        if (expandedField != null) {
            if (expandedInput.charTyped(ch)) {
                applyFieldLive(expandedField, expandedInput.value());
            }
            return true;
        }
        if (focusedField != null) {
            if (activeField.charTyped(ch)) {
                if (!fieldUndoPushed && !"el_search".equals(focusedField)) {
                    pushUndo();
                    fieldUndoPushed = true;
                }
                applyFieldLive(focusedField, activeField.value());
                refreshFieldAutocomplete();
            }
            return true;
        }
        return false;
    }

    private static void closeExpandedEditor(ScriptDocument doc, boolean save) {
        if (expandedField == null) return;
        if (save) {
            applyFieldLive(expandedField, expandedInput.value());
            syncLiveIfNeeded(doc);
        } else {
            applyFieldLive(expandedField, expandedBeforeVal);
        }
        expandedField = null;
    }

    // =========================================================================
    // 10. ДЕЙСТВИЯ КНОПОК, СОЗДАНИЕ ЭЛЕМЕНТОВ И ОБНОВЛЕНИЕ ПОЛЕЙ ИНСПЕКТОРА
    // =========================================================================

    private static void handleActionId(ScriptDocument doc, String id) {
        handleActionId(doc, id, -1, -1, 0);
    }

    private static void handleActionId(ScriptDocument doc, String id, int clickX, int clickY, int mouseBtn) {
        ParsedScreenBlock scr = activeScreen();
        GuiNode sel = selectedNode();

        if (id.startsWith("expand:")) {
            String f = id.substring("expand:".length());
            focusedField = null;
            expandedField = f;
            expandedBeforeVal = readFieldString(scr, sel, f);
            pushUndo();
            expandedInput.setValue(expandedBeforeVal);
            return;
        }
        if (id.startsWith("field:")) {
            String f = id.substring("field:".length());
            focusedField = f;
            fieldUndoPushed = false;
            activeField.setValue(readFieldString(scr, sel, f));
            if (clickX >= 0 && clickY >= 0) {
                activeField.mouseClicked(Minecraft.getInstance().font, clickX, clickY, 0);
            }
            refreshFieldAutocomplete();
            return;
        }
        if (id.startsWith("add:")) {
            addNewNode(doc, id.substring("add:".length()));
            return;
        }
        if (id.startsWith("lfilt:")) {
            String v = id.substring("lfilt:".length());
            layerFilter = "all".equals(v) ? null : parseIntSafe(v, 0);
            return;
        }
        if (id.startsWith("itab:")) {
            inspectorTab = Math.max(0, Math.min(3, parseIntSafe(id.substring("itab:".length()), 0)));
            inspectorDock.scroll = 0;
            animDropdownCat = null;
            fontDropdownOpen = false;
            return;
        }
        if (id.startsWith("anim_acc:")) {
            int bit = parseIntSafe(id.substring("anim_acc:".length()), 0);
            if (bit >= 0 && bit < 16) {
                animAccExpanded ^= (1 << bit);
            }
            return;
        }
        if (id.startsWith("swatch:") && sel != null) {
            String rest = id.substring("swatch:".length());
            int lastColon = rest.lastIndexOf(':');
            if (lastColon > 0) {
                String actionPart = rest.substring(0, lastColon);
                String pickField = rest.substring(lastColon + 1);
                if (actionPart.startsWith("ctarg:")) {
                    int tgt = parseIntSafe(actionPart.substring("ctarg:".length()), 0);
                    boolean wasSame = (colorTarget == tgt);
                    colorTarget = tgt;
                    if (mouseBtn == 1 || wasSame || colorPickerField != null) {
                        if (pickField.equals(colorPickerField) && activeColorSlot < 0 && mouseBtn == 0 && wasSame) {
                            colorPickerField = null;
                        } else {
                            colorPickerField = pickField;
                            activeColorSlot = -1;
                            syncHsbFromArgb(readColorFieldVal(sel, pickField));
                            cpDragZone = 0;
                        }
                    }
                } else {
                    handleActionId(doc, actionPart, clickX, clickY, mouseBtn);
                }
            }
            return;
        }
        if (id.startsWith("ctarg:")) {
            colorTarget = parseIntSafe(id.substring("ctarg:".length()), 0);
            return;
        }
        if (id.startsWith("cpick:") && sel != null) {
            String f = id.substring("cpick:".length());
            if (f.equals(colorPickerField) && activeColorSlot < 0) {
                colorPickerField = null;
            } else {
                colorPickerField = f;
                activeColorSlot = -1;
                syncHsbFromArgb(readColorFieldVal(sel, f));
            }
            cpDragZone = 0;
            return;
        }
        if (id.startsWith("design:") && sel != null) {
            pushUndo();
            sel.design = "nanovg".equals(id.substring("design:".length())) ? "nanovg" : "vanilla";
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("anim:") && sel != null) {
            String sub = id.substring("anim:".length());
            String aKey = nodeAnimKey(sel, selectedNodeIdx);
            if ("replay_chain".equals(sub)) {
                animExitTestKey = "";
                UiAnimEngine.replayScope("stu:" + activeScreenIdx);
                UiAnimEngine.resetAllTextAnims();
                return;
            }
            if ("replay".equals(sub)) {
                animExitTestKey = "";
                UiAnimEngine.resetEnterTime(aKey);
                UiAnimEngine.resetAllTextAnims();
                return;
            }
            if ("replay_text".equals(sub)) {
                UiAnimEngine.resetAllTextAnims();
                return;
            }
            if ("replay_exit".equals(sub)) {
                animExitTestKey = aKey;
                animExitTestStartMs = System.currentTimeMillis();
                float spd = Math.max(0.1f, sel.animSpeed);
                animExitTestDurMs = Math.max(60, Math.round(sel.animOutMs / spd) + Math.max(0, sel.exitDelayMs));
                return;
            }
            if ("clear_color".equals(sub)) {
                pushUndo();
                sel.animColor = 0;
                if ("animColor".equals(colorPickerField)) colorPickerField = null;
                syncLiveIfNeeded(doc);
                return;
            }
            return;
        }
        if (id.startsWith("scr_anim:open_drop:")) {
            String[] p = id.substring("scr_anim:open_drop:".length()).split(":");
            if (p.length >= 4) {
                String cat = p[0];
                if (cat.equals(animDropdownCat)) {
                    animDropdownCat = null;
                } else {
                    animDropdownCat = cat;
                    animDropX = parseIntSafe(p[1], inspectorDock.x);
                    animDropY = parseIntSafe(p[2], inspectorDock.y + 40);
                    animDropW = parseIntSafe(p[3], 130);
                    animDropScroll = 0;
                    fontDropdownOpen = false;
                    colorPickerField = null;
                }
            }
            return;
        }
        if ("scr_anim:test_enter".equals(id)) {
            if (scr != null) {
                scrAnimExitTestStartMs = 0L;
                UiAnimEngine.resetEnterTime("stu_scr:" + activeScreenIdx + ":" + scr.title);
            }
            return;
        }
        if ("scr_anim:test_exit".equals(id)) {
            if (scr != null) {
                scrAnimExitTestStartMs = System.currentTimeMillis();
                scrAnimExitTestDurMs = Math.max(60, scr.animOutMs);
            }
            return;
        }
        if (id.startsWith("anim_drop:") && sel != null) {
            String[] p = id.substring("anim_drop:".length()).split(":");
            if (p.length == 4) {
                String cat = p[0];
                if (cat.equals(animDropdownCat)) {
                    animDropdownCat = null;
                } else {
                    animDropdownCat = cat;
                    animDropX = parseIntSafe(p[1], inspectorDock.x);
                    animDropY = parseIntSafe(p[2], inspectorDock.y + 40);
                    animDropW = parseIntSafe(p[3], 130);
                    animDropScroll = 0;
                    fontDropdownOpen = false;
                }
            }
            return;
        }
        if ((id.startsWith("font_drop:") || id.startsWith("r_font_drop:")) && sel != null) {
            boolean forRow = id.startsWith("r_font_drop:");
            String[] p = id.substring(forRow ? "r_font_drop:".length() : "font_drop:".length()).split(":");
            if (p.length == 3) {
                fontDropX = parseIntSafe(p[0], inspectorDock.x);
                fontDropY = parseIntSafe(p[1], inspectorDock.y + 40);
                fontDropW = parseIntSafe(p[2], 130);
                boolean same = fontDropdownOpen && fontDropdownForRow == forRow;
                fontDropdownOpen = !same;
                fontDropdownForRow = forRow;
                if (fontDropdownOpen) {
                    fontDropScroll = 0;
                    NanoVgEngine.invalidateFontList();
                }
            }
            return;
        }
        if (id.startsWith("ha:") && sel != null) {
            pushUndo();
            byte next = (byte) parseIntSafe(id.substring("ha:".length()), 0);
            sel.hAlign = (sel.hAlign == next) ? ScreenMeta.ALIGN_AUTO : next;
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("va:") && sel != null) {
            pushUndo();
            byte next = (byte) parseIntSafe(id.substring("va:".length()), 0);
            sel.vAlign = (sel.vAlign == next) ? ScreenMeta.VALIGN_AUTO : next;
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("cslot:") && sel != null) {
            String[] parts = id.split(":");
            if (parts.length == 3) {
                String f = parts[1];
                int slotIdx = Math.max(0, Math.min(COLOR_SLOT_COUNT - 1, parseIntSafe(parts[2], 0)));
                boolean wasAlreadyActive = (activeColorSlot == slotIdx);
                activeColorSlot = slotIdx;
                if (mouseBtn == 1) {
                    // ПКМ по слоту сразу открывает палитру NanoVG для настройки именно этого слота
                    colorPickerField = f;
                    int base = COLOR_SLOT_USED[slotIdx] ? COLOR_SLOTS[slotIdx] : readColorFieldVal(sel, f);
                    syncHsbFromArgb(base);
                    cpDragZone = 0;
                    return;
                }
                if (COLOR_SLOT_USED[slotIdx]) {
                    pushUndo();
                    setNodeColorOnly(sel, f, COLOR_SLOTS[slotIdx]);
                    syncLiveIfNeeded(doc);
                    if (wasAlreadyActive || f.equals(colorPickerField)) {
                        colorPickerField = f;
                        syncHsbFromArgb(COLOR_SLOTS[slotIdx]);
                        cpDragZone = 0;
                    }
                } else {
                    // Клик по пустому слоту выбирает его и открывает палитру NanoVG для записи цвета в этот слот
                    int cur = readColorFieldVal(sel, f);
                    if (cur != 0) {
                        writeActiveColorSlot(cur);
                    }
                    colorPickerField = f;
                    syncHsbFromArgb(cur);
                    cpDragZone = 0;
                }
            }
            return;
        }
        if (id.startsWith("anchor:") && sel != null) {
            Anchor nextAnc = Anchor.byName(id.substring("anchor:".length()));
            if (nextAnc != null && nextAnc != sel.anchor) {
                pushUndo();
                if (Screen.hasShiftDown()) {
                    sel.anchor = nextAnc;
                    sel.x = 0;
                    sel.y = 0;
                } else {
                    // Пересчитываем x, y так, чтобы элемент остался на том же пикселе экрана
                    Font font = Minecraft.getInstance().font;
                    int[] b = nodeBounds(font, sel, virtualW, virtualH);
                    int baseX = nextAnc.resolveX(virtualW, b[2], 0);
                    int baseY = nextAnc.resolveY(virtualH, b[3], 0);
                    sel.anchor = nextAnc;
                    sel.x = b[0] - baseX;
                    sel.y = b[1] - baseY;
                }
                syncLiveIfNeeded(doc);
            }
            return;
        }
        if (id.startsWith("ent_kind:") && sel != null) {
            pushUndo();
            String nextK = id.substring("ent_kind:".length());
            sel.kind = nextK;
            if ("player".equals(nextK) && (sel.text.isEmpty() || sel.text.startsWith("minecraft:"))) {
                sel.text = "%player%";
            } else if ("entity".equals(nextK) && (sel.text.isEmpty() || "%player%".equals(sel.text))) {
                sel.text = "minecraft:zombie";
            }
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("ent_src:") && sel != null) {
            pushUndo();
            String mode = id.substring("ent_src:".length());
            switch (mode) {
                case "self" -> sel.text = "%player%";
                case "nick" -> {
                    if (sel.text == null || sel.text.contains(":") || sel.text.contains("/") || sel.text.startsWith("%")) {
                        sel.text = Minecraft.getInstance().player != null
                                ? Minecraft.getInstance().player.getGameProfile().getName() : "Notch";
                    }
                }
                case "file" -> {
                    if (sel.text == null || !sel.text.contains(":") || sel.text.startsWith("http")) {
                        sel.text = "gecko:textures/skins/commander.png";
                    }
                }
                case "url" -> {
                    if (sel.text == null || (!sel.text.startsWith("https://") && !sel.text.startsWith("http://"))) {
                        sel.text = "https://s.namemc.com/i/2d6c1e2e8f1c1d2b.png";
                    }
                }
                case "preset" -> {
                    var presets = com.scriptcraft.registry.Bindings.current().skins().keySet();
                    if (presets.isEmpty()) presets = com.scriptcraft.script.ScriptLoader.getProgram().skins().keySet();
                    if (!presets.isEmpty()) {
                        java.util.List<String> list = new java.util.ArrayList<>(presets);
                        int curIdx = list.indexOf(sel.text);
                        sel.text = list.get((curIdx + 1) % list.size());
                    } else {
                        sel.text = "commander";
                    }
                }
            }
            if ("text".equals(focusedField)) {
                activeField.setValue(sel.text);
                refreshFieldAutocomplete();
            }
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("ent_mdl:") && sel != null) {
            pushUndo();
            sel.entModelStyle = EntityElement.ModelStyle.valueOf(id.substring("ent_mdl:".length()));
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("ent_spin:") && sel != null) {
            pushUndo();
            int dir = parseIntSafe(id.substring("ent_spin:".length()), 0);
            double mag = Math.abs(sel.entSpinSpeed) > 0.1 ? Math.abs(sel.entSpinSpeed) : 35.0;
            sel.entSpinSpeed = dir * mag;
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("ent_look:") && sel != null) {
            pushUndo();
            sel.entLookMode = EntityElement.LookMode.valueOf(id.substring("ent_look:".length()));
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("cam_mode:") && sel != null) {
            pushUndo();
            String mk = id.substring("cam_mode:".length());
            sel.kind = "mirror".equals(mk) ? "mirror" : "camera";
            if ("mirror".equals(sel.kind) && "crt".equalsIgnoreCase(sel.camFilter)) sel.camFilter = "none";
            syncLiveIfNeeded(doc);
            return;
        }
        if ("cam_live_toggle".equals(id)) {
            ClientPiPCameraEngine.setStudioLivePreview(!ClientPiPCameraEngine.isStudioLivePreview());
            return;
        }
        if (id.startsWith("cam_mir_mode:") && sel != null) {
            pushUndo();
            sel.camMirrorMode = id.substring("cam_mir_mode:".length());
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("cam_filter:") && sel != null) {
            pushUndo();
            sel.camFilter = id.substring("cam_filter:".length());
            syncLiveIfNeeded(doc);
            return;
        }
        if ("cam_here".equals(id) && sel != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                pushUndo();
                net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition(1.0f);
                sel.camFrom = String.format(Locale.ROOT, "%.1f %.1f %.1f", eye.x, eye.y, eye.z);
                sel.camYaw = Math.round(mc.player.getYRot());
                sel.camPitch = Math.round(mc.player.getXRot());
                sel.camHasAngles = true;
                sel.camLookAt = "";
                if ("mirror".equals(sel.kind)) sel.camMirrorMode = "pos";
                syncLiveIfNeeded(doc);
            }
            return;
        }
        if (id.startsWith("list_align:") && sel != null) {
            pushUndo();
            sel.listAlign = (byte) parseIntSafe(id.substring("list_align:".length()), 0);
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("rm:") && sel != null && "list".equals(sel.kind)) {
            String sub = id.substring("rm:".length());
            ListRowNode sr = selectedListRow(sel);
            if ("close".equals(sub)) {
                rowModalOpen = false;
                colorPickerField = null;
                animDropdownCat = null;
                return;
            }
            if ("prev".equals(sub) && !sel.listRows.isEmpty()) {
                selectedListRowIdx = (selectedListRowIdx - 1 + sel.listRows.size()) % sel.listRows.size();
                return;
            }
            if ("next".equals(sub) && !sel.listRows.isEmpty()) {
                selectedListRowIdx = (selectedListRowIdx + 1) % sel.listRows.size();
                return;
            }
            if (sub.startsWith("tab:")) {
                rowModalTab = Math.max(0, Math.min(4, parseIntSafe(sub.substring(4), 0)));
                colorPickerField = null;
                animDropdownCat = null;
                return;
            }
            if (sr == null) return;
            pushUndo();
            if ("row_loop".equals(sub)) {
                sr.textLoop = !sr.textLoop;
                UiAnimEngine.resetAllTextAnims();
            } else if ("row_reset".equals(sub)) {
                sr.rowColor = 0;
                sr.rowGrad = 0;
                sr.rowBorder = 0;
                sr.rowRadius = 0;
                sr.rowAccent = 0;
                sr.rowHoverColor = 0;
                sr.textAnim = "";
                sr.textSpeed = 1.0f;
                sr.textLoop = false;
            } else if ("cell_toggle".equals(sub)) {
                CellBoxNode cb = sr.boxForTab(rowModalTab);
                if (cb != null) {
                    cb.enabled = !cb.enabled;
                    if (cb.enabled && cb.bg == 0 && cb.border == 0) {
                        cb.bg = 0xCC1E293B;
                        cb.border = 0xFF38BDF8;
                    }
                }
            } else if ("cell_reset".equals(sub)) {
                CellBoxNode cb = sr.boxForTab(rowModalTab);
                if (cb != null) cb.reset();
            } else if (sub.startsWith("clr:")) {
                setNodeColorOnly(sel, sub.substring(4), 0);
            } else if ("apply_all".equals(sub)) {
                int applied = 0;
                for (ListRowNode target : sel.listRows) {
                    if (target.kind == ListElement.RowKind.NORMAL) {
                        target.copyVisualStyleFrom(sr);
                        applied++;
                    }
                }
                ClientToasts.push(tr("&aВизуал и боксы применены ко всем строкам (" + applied + ")",
                        "&aVisual & boxes applied to all rows (" + applied + ")"));
            }
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("rw:") && sel != null && "list".equals(sel.kind)) {
            ListRowNode sr = selectedListRow(sel);
            if (sr == null) return;
            String sub = id.substring("rw:".length());
            if (sub.startsWith("sel:")) {
                selectedRowWidgetIdx = Math.max(0, Math.min(sr.widgets.size() - 1, parseIntSafe(sub.substring(4), 0)));
                colorPickerField = null;
                animDropdownCat = null;
                return;
            }
            pushUndo();
            if (sub.startsWith("add:")) {
                String k = sub.substring(4);
                RowWidgetNode nw = RowWidgetNode.createDefault(k);
                nw.x = Math.min(Math.max(4, sr.widgets.size() * 14 + 6), Math.max(4, rmPvRealW - nw.w - 4));
                nw.y = Math.max(0, Math.min(nw.y, Math.max(0, rmPvRealH - nw.h)));
                sr.widgets.add(nw);
                selectedRowWidgetIdx = sr.widgets.size() - 1;
                if (("player".equals(nw.kind) || "entity".equals(nw.kind)) && sr.customHeight < 34 && sel.listRowHeight < 34) {
                    sr.customHeight = 36;
                }
            } else if ("del".equals(sub) && !sr.widgets.isEmpty()) {
                int idx = Math.max(0, Math.min(selectedRowWidgetIdx, sr.widgets.size() - 1));
                sr.widgets.remove(idx);
                selectedRowWidgetIdx = Math.max(0, Math.min(idx, sr.widgets.size() - 1));
            } else if ("up".equals(sub) && selectedRowWidgetIdx > 0 && selectedRowWidgetIdx < sr.widgets.size()) {
                RowWidgetNode tmp = sr.widgets.get(selectedRowWidgetIdx - 1);
                sr.widgets.set(selectedRowWidgetIdx - 1, sr.widgets.get(selectedRowWidgetIdx));
                sr.widgets.set(selectedRowWidgetIdx, tmp);
                selectedRowWidgetIdx--;
            } else if ("down".equals(sub) && selectedRowWidgetIdx >= 0 && selectedRowWidgetIdx + 1 < sr.widgets.size()) {
                RowWidgetNode tmp = sr.widgets.get(selectedRowWidgetIdx + 1);
                sr.widgets.set(selectedRowWidgetIdx + 1, sr.widgets.get(selectedRowWidgetIdx));
                sr.widgets.set(selectedRowWidgetIdx, tmp);
                selectedRowWidgetIdx++;
            } else if ("look".equals(sub)) {
                RowWidgetNode rw = selectedRowWidget(sel);
                if (rw != null) rw.lookCursor = !rw.lookCursor;
            } else if ("toggle_spin".equals(sub)) {
                RowWidgetNode rw = selectedRowWidget(sel);
                if (rw != null) rw.spinSpeed = Math.abs(rw.spinSpeed) > 0.1f ? 0f : 45f;
            }
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("lrow:") && sel != null && "list".equals(sel.kind)) {
            String sub = id.substring("lrow:".length());
            if ("open_modal".equals(sub)) {
                rowModalOpen = !rowModalOpen;
                if (rowModalOpen) {
                    colorPickerField = null;
                    animDropdownCat = null;
                    fontDropdownOpen = false;
                }
                return;
            }
            if (sub.startsWith("sel:")) {
                selectedListRowIdx = parseIntSafe(sub.substring(4), 0);
                return;
            }
            pushUndo();
            switch (sub) {
                case "add_row" -> {
                    ListRowNode nr = new ListRowNode();
                    nr.text = "&fПункт " + (sel.listRows.size() + 1);
                    sel.listRows.add(nr);
                    selectedListRowIdx = sel.listRows.size() - 1;
                }
                case "add_sep" -> {
                    ListRowNode nr = new ListRowNode();
                    nr.kind = ListElement.RowKind.SEPARATOR;
                    nr.text = "&7Раздел";
                    sel.listRows.add(nr);
                    selectedListRowIdx = sel.listRows.size() - 1;
                }
                case "add_emp" -> {
                    ListRowNode nr = new ListRowNode();
                    nr.kind = ListElement.RowKind.EMPTY;
                    nr.customHeight = 8;
                    sel.listRows.add(nr);
                    selectedListRowIdx = sel.listRows.size() - 1;
                }
                case "del" -> {
                    if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                        sel.listRows.remove(selectedListRowIdx);
                        selectedListRowIdx = Math.max(0, Math.min(selectedListRowIdx, sel.listRows.size() - 1));
                    }
                }
                case "up" -> {
                    if (selectedListRowIdx > 0 && selectedListRowIdx < sel.listRows.size()) {
                        ListRowNode tmp = sel.listRows.get(selectedListRowIdx - 1);
                        sel.listRows.set(selectedListRowIdx - 1, sel.listRows.get(selectedListRowIdx));
                        sel.listRows.set(selectedListRowIdx, tmp);
                        selectedListRowIdx--;
                    }
                }
                case "down" -> {
                    if (selectedListRowIdx >= 0 && selectedListRowIdx + 1 < sel.listRows.size()) {
                        ListRowNode tmp = sel.listRows.get(selectedListRowIdx + 1);
                        sel.listRows.set(selectedListRowIdx + 1, sel.listRows.get(selectedListRowIdx));
                        sel.listRows.set(selectedListRowIdx, tmp);
                        selectedListRowIdx++;
                    }
                }
                case "kind" -> {
                    if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                        ListRowNode sr = sel.listRows.get(selectedListRowIdx);
                        ListElement.RowKind[] ks = ListElement.RowKind.values();
                        sr.kind = ks[(sr.kind.ordinal() + 1) % ks.length];
                    }
                }
                case "state" -> {
                    if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                        ListRowNode sr = sel.listRows.get(selectedListRowIdx);
                        sr.state = (byte) ((sr.state + 1) % 3);
                    }
                }
                case "align" -> {
                    if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                        ListRowNode sr = sel.listRows.get(selectedListRowIdx);
                        sr.align = switch (sr.align) {
                            case ListElement.ALIGN_INHERIT -> ListElement.ALIGN_LEFT;
                            case ListElement.ALIGN_LEFT -> ListElement.ALIGN_CENTER;
                            case ListElement.ALIGN_CENTER -> ListElement.ALIGN_RIGHT;
                            default -> ListElement.ALIGN_INHERIT;
                        };
                    }
                }
                case "keep" -> {
                    if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                        ListRowNode sr = sel.listRows.get(selectedListRowIdx);
                        sr.keepOpen = !sr.keepOpen;
                    }
                }
            }
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("step:") && sel != null) {
            String[] parts = id.split(":");
            if (parts.length == 3) {
                pushUndo();
                int delta = parseIntSafe(parts[2], 0);
                if (Screen.hasShiftDown()) delta *= 5;
                switch (parts[1]) {
                    case "x" -> sel.x += delta;
                    case "y" -> sel.y += delta;
                    case "w" -> sel.w = Math.max("text".equals(sel.kind) ? 0 : 1, sel.w + delta);
                    case "h" -> sel.h = Math.max("text".equals(sel.kind) ? 0 : 1, sel.h + delta);
                    case "layer" -> sel.layer += delta;
                    case "boxRadius" -> sel.boxRadius = Math.max(0, Math.min(32, sel.boxRadius + delta));
                    case "boxBorderW" -> sel.boxBorderW = Math.max(0, Math.min(16, sel.boxBorderW + delta));
                    case "barSegments" -> sel.barSegments = Math.max(2, Math.min(32, sel.barSegments + delta));
                    case "barThickness" -> sel.barThickness = Math.max(0, Math.min(64, sel.barThickness + delta));
                    case "barRadius" -> sel.barRadius = Math.max(0, Math.min(32, (sel.barRadius < 0 ? 0 : sel.barRadius) + delta));
                    case "barBorderW" -> sel.barBorderW = Math.max(0, Math.min(8, sel.barBorderW + delta));
                    case "marqueeSpeed" -> sel.marqueeSpeed = Math.max(5, Math.min(400, sel.marqueeSpeed + delta * 5));
                    case "wrapWidth" -> {
                        if (sel.wrapWidth <= 0 && delta > 0) {
                            int defW = sel.w > 24 ? sel.w : 120;
                            sel.wrapWidth = Math.max(60, Math.min(2000, defW));
                        } else {
                            int next = sel.wrapWidth + delta * 10;
                            sel.wrapWidth = next < 20 ? 0 : Math.min(2000, next);
                        }
                    }
                    case "fontSize" -> {
                        int cur = sel.fontSize > 0 ? sel.fontSize : 10;
                        sel.fontSize = Math.max(6, Math.min(72, cur + delta));
                    }
                    case "r_fontSize" -> {
                        if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                            ListRowNode sr = sel.listRows.get(selectedListRowIdx);
                            int cur = sr.fontSize > 0 ? sr.fontSize : (sel.fontSize > 0 ? sel.fontSize : 10);
                            sr.fontSize = Math.max(6, Math.min(72, cur + delta));
                        }
                    }
                    case "texW" -> sel.texW = Math.max(0, sel.texW + delta);
                    case "texH" -> sel.texH = Math.max(0, sel.texH + delta);
                    case "frames" -> sel.frames = Math.max(1, sel.frames + delta);
                    case "fps" -> sel.fps = Math.max(1, Math.min(60, sel.fps + delta));
                    case "hoverCircle" -> sel.hoverCircle = Math.max(0, sel.hoverCircle + delta);
                    case "rotation" -> sel.rotation += delta * 5;
                    case "slotCount" -> sel.slotCount = Math.max(1, Math.min(64, sel.slotCount + delta));
                    case "entScale" -> sel.entScale = Math.max(0, Math.min(400, sel.entScale + delta * 2));
                    case "entYaw" -> sel.entYaw += delta * 5;
                    case "entPitch" -> sel.entPitch = Math.max(-90, Math.min(90, sel.entPitch + delta * 5));
                    case "entRoll" -> sel.entRoll += delta * 5;
                    case "entLookX" -> sel.entLookX += delta * 4;
                    case "entLookY" -> sel.entLookY += delta * 4;
                    case "camYaw" -> sel.camYaw += delta * 5;
                    case "camPitch" -> sel.camPitch = Math.max(-90, Math.min(90, sel.camPitch + delta * 5));
                    case "camFov" -> sel.camFov = Math.max(20, Math.min(120, sel.camFov + delta * 5));
                    case "camFps" -> sel.camFps = Math.max(1, Math.min(60, sel.camFps + delta));
                    case "listRowHeight" -> sel.listRowHeight = Math.max(8, Math.min(120, sel.listRowHeight + delta));
                    case "listSpacing" -> sel.listSpacing = Math.max(0, Math.min(32, sel.listSpacing + delta));
                    case "r_width" -> {
                        if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                            ListRowNode sr = sel.listRows.get(selectedListRowIdx);
                            sr.customWidth = Math.max(0, Math.min(1000, sr.customWidth + delta * 4));
                        }
                    }
                    case "r_height" -> {
                        if (!sel.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < sel.listRows.size()) {
                            ListRowNode sr = sel.listRows.get(selectedListRowIdx);
                            sr.customHeight = Math.max(0, Math.min(160, sr.customHeight + delta));
                        }
                    }
                    case "r_rowRadius" -> {
                        ListRowNode sr = selectedListRow(sel);
                        if (sr != null) sr.rowRadius = Math.max(0, Math.min(24, sr.rowRadius + delta));
                    }
                    case "rc_radius" -> {
                        ListRowNode sr = selectedListRow(sel);
                        CellBoxNode cb = sr == null ? null : sr.boxForTab(rowModalTab);
                        if (cb != null) cb.radius = Math.max(0, Math.min(16, cb.radius + delta));
                    }
                    case "rc_pad" -> {
                        ListRowNode sr = selectedListRow(sel);
                        CellBoxNode cb = sr == null ? null : sr.boxForTab(rowModalTab);
                        if (cb != null) cb.padX = Math.max(1, Math.min(16, cb.padX + delta));
                    }
                    case "rw_x" -> {
                        RowWidgetNode rw = selectedRowWidget(sel);
                        if (rw != null) rw.x += delta;
                    }
                    case "rw_y" -> {
                        RowWidgetNode rw = selectedRowWidget(sel);
                        if (rw != null) rw.y += delta;
                    }
                    case "rw_w" -> {
                        RowWidgetNode rw = selectedRowWidget(sel);
                        if (rw != null) rw.w = Math.max(2, Math.min(1000, rw.w + delta));
                    }
                    case "rw_h" -> {
                        RowWidgetNode rw = selectedRowWidget(sel);
                        if (rw != null) rw.h = Math.max(2, Math.min(400, rw.h + delta));
                    }
                    case "rw_rad" -> {
                        RowWidgetNode rw = selectedRowWidget(sel);
                        if (rw != null) rw.radius = Math.max(0, Math.min(24, rw.radius + delta));
                    }
                }
                syncLiveIfNeeded(doc);
            }
            return;
        }
        if (id.startsWith("tog:") && sel != null) {
            pushUndo();
            switch (id.substring("tog:".length())) {
                case "fullscreen" -> sel.boxFullscreen = !sel.boxFullscreen;
                case "shadow" -> sel.shadow = !sel.shadow;
                case "blur" -> sel.boxBlur = !sel.boxBlur;
                case "boxHoriz" -> sel.boxHoriz = !sel.boxHoriz;
                case "barSmooth" -> sel.barSmooth = !sel.barSmooth;
                case "barTrail" -> sel.barTrail = !sel.barTrail;
                case "barShimmer" -> sel.barShimmer = !sel.barShimmer;
                case "barStripes" -> sel.barStripes = !sel.barStripes;
                case "barPulseLow" -> sel.barPulseLow = !sel.barPulseLow;
                case "barGlow" -> sel.barGlow = !sel.barGlow;
                case "sliderShowValue" -> sel.sliderShowValue = !sel.sliderShowValue;
                case "marquee" -> {
                    sel.marqueeSpeed = sel.marqueeSpeed > 0 ? 0 : 45;
                    if (sel.marqueeSpeed > 0 && sel.w <= 0) sel.w = 120;
                }
                case "wrapWidth" -> {
                    if (sel.wrapWidth > 0) {
                        sel.wrapWidth = 0;
                    } else {
                        sel.wrapWidth = sel.w > 24 ? sel.w : 120;
                    }
                }
                case "followCursor" -> sel.followCursor = !sel.followCursor;
                case "slotFrame" -> sel.slotFrame = !sel.slotFrame;
                case "toggleChecked" -> sel.toggleChecked = !sel.toggleChecked;
                case "listHoriz" -> sel.listHoriz = !sel.listHoriz;
                case "listSelect" -> sel.listSelect = !sel.listSelect;
                case "listScroll" -> sel.listNoScrollbar = !sel.listNoScrollbar;
                case "keepOpen" -> sel.keepOpen = !sel.keepOpen;
                case "scriptHidden" -> sel.scriptHidden = !sel.scriptHidden;
                case "scriptDisabled" -> sel.scriptDisabled = !sel.scriptDisabled;
                case "entOverlay" -> sel.entOverlay = !sel.entOverlay;
                case "entTranslucent" -> sel.entTranslucent = !sel.entTranslucent;
                case "entWalk" -> sel.entWalk = !sel.entWalk;
                case "entSneaking" -> sel.entSneaking = !sel.entSneaking;
                case "entBaby" -> sel.entBaby = !sel.entBaby;
                case "entClip" -> sel.entClip = !sel.entClip;
                case "textLoop" -> {
                    sel.textLoop = !sel.textLoop;
                    UiAnimEngine.resetAllTextAnims();
                }
            }
            syncLiveIfNeeded(doc);
            return;
        }
        if (id.startsWith("cycle:") && sel != null) {
            pushUndo();
            String what = id.substring("cycle:".length());
            if ("barDir".equals(what)) {
                BarDirection[] dirs = BarDirection.values();
                BarDirection cur = sel.barDir == null ? BarDirection.LEFT_TO_RIGHT : sel.barDir;
                sel.barDir = dirs[(cur.ordinal() + 1) % dirs.length];
            } else if ("slotContent".equals(what)) {
                SlotElement.Content[] cs = SlotElement.Content.values();
                SlotElement.Content cur = sel.slotContent == null ? SlotElement.Content.ITEM : sel.slotContent;
                sel.slotContent = cs[(cur.ordinal() + 1) % cs.length];
            }
            syncLiveIfNeeded(doc);
            return;
        }

        switch (id) {
            case "el:clear_search" -> {
                elementsSearch = "";
                if ("el_search".equals(focusedField)) {
                    activeField.setValue("");
                }
                paletteDock.scroll = 0;
            }
            case "el:cycle_cat" -> {
                elementsCatFilter = (elementsCatFilter + 1) % 4;
                paletteDock.scroll = 0;
            }
            case "el:toggle_scr" -> elementsScreenExpanded = !elementsScreenExpanded;
            case "layer:move_up" -> {
                if (scr != null && selectedNodeIdx >= 0 && selectedNodeIdx < scr.nodes.size()) {
                    moveNodeInStack(doc, scr, selectedNodeIdx, true);
                }
            }
            case "layer:move_down" -> {
                if (scr != null && selectedNodeIdx >= 0 && selectedNodeIdx < scr.nodes.size()) {
                    moveNodeInStack(doc, scr, selectedNodeIdx, false);
                }
            }
            case "layer:group_sel" -> {
                if (scr != null) {
                    Set<Integer> targets = new LinkedHashSet<>(selectedNodes);
                    if (targets.isEmpty() && selectedNodeIdx >= 0 && selectedNodeIdx < scr.nodes.size()) {
                        targets.add(selectedNodeIdx);
                    }
                    if (!targets.isEmpty()) {
                        pushUndo();
                        Set<String> existing = new LinkedHashSet<>();
                        for (GuiNode gn : scr.nodes) {
                            if (gn.group != null && !gn.group.isBlank()) existing.add(gn.group.strip());
                        }
                        int gNum = 1;
                        while (existing.contains("group_" + gNum)) gNum++;
                        String newGrp = "group_" + gNum;
                        for (int idx : targets) {
                            if (idx >= 0 && idx < scr.nodes.size()) {
                                scr.nodes.get(idx).group = newGrp;
                            }
                        }
                        collapsedGroups.remove(newGrp);
                        dirtyOnCanvas = true;
                        syncLiveIfNeeded(doc);
                        inspectorTab = 3;
                        inspectorDock.open = true;
                        inspectorDock.collapsed = false;
                    }
                }
            }
            case "node:copy" -> copySelectedNodes();
            case "node:paste" -> pasteNodes(doc);
            case "layer:hleft" -> layersDock.horizScroll = Math.max(0, layersDock.horizScroll - 24);
            case "layer:hright" -> layersDock.horizScroll = Math.min(layersDock.maxHorizScroll, layersDock.horizScroll + 24);
            case "scr:prev" -> StudioUniversalEditor.cycleFeature(doc, -1);
            case "scr:next" -> StudioUniversalEditor.cycleFeature(doc, 1);
            case "scr:drop", "scr:browser_new" -> {
                screenDropdownOpen = false;
                StudioUniversalEditor.toggleFeatureBrowser();
            }
            case "scr:new" -> {
                ParsedScreenBlock created = createDefaultScreen(doc);
                created.title = "menu_" + (screens.size() + 1);
                screens.add(created);
                activeScreenIdx = screens.size() - 1;
                selectedNodeIdx = 0;
                selectedNodes.clear();
                selectedNodes.add(0);
                layerFilter = null;
                undoStack.clear();
                redoStack.clear();
            }
            case "scr:new_hud" -> {
                ParsedScreenBlock created = createDefaultHud(doc);
                screens.add(created);
                activeScreenIdx = screens.size() - 1;
                selectedNodeIdx = 0;
                selectedNodes.clear();
                selectedNodes.add(0);
                layerFilter = null;
                undoStack.clear();
                redoStack.clear();
            }
            case "scr:new_world" -> {
                ParsedScreenBlock created = createDefaultWorldScreen(doc);
                screens.add(created);
                activeScreenIdx = screens.size() - 1;
                selectedNodeIdx = -1;
                selectedNodes.clear();
                layerFilter = null;
                undoStack.clear();
                redoStack.clear();
            }
            case "scr:focus_props" -> {
                selectedNodeIdx = -1;
                selectedNodes.clear();
                inspectorDock.open = true;
                inspectorDock.collapsed = false;
                inspectorDock.scroll = 0;
            }
            case "scr:clone_to_3d" -> {
                if (scr != null) {
                    ParsedScreenBlock copy = new ParsedScreenBlock();
                    copy.isWorldScreen = true;
                    copy.isHud = false;
                    copy.title = scr.title + "_3d";
                    copy.worldPosClause = "at location of player ~~ vector(0, 1.65, 3.5)";
                    copy.worldRotClause = "yaw (yaw of player + 180)";
                    copy.worldWidth = 3.0f;
                    copy.worldHeight = 2.0f;
                    copy.worldResW = Math.max(240, Math.min(640, virtualW));
                    copy.worldResH = Math.max(160, Math.min(480, virtualH));
                    copy.worldDistance = 10.0f;
                    copy.worldDoubleSided = true;
                    copy.enterAnim = scr.enterAnim;
                    copy.idleAnim = scr.idleAnim;
                    copy.exitAnim = scr.exitAnim;
                    copy.animInMs = scr.animInMs;
                    copy.animOutMs = scr.animOutMs;
                    copy.animAmp = scr.animAmp;
                    copy.animEase = scr.animEase;
                    copy.contextName = tr("3D-копия", "3D Copy");
                    copy.headerLine = -1;
                    copy.headerIndent = scr.headerIndent;
                    copy.bodyIndent = scr.bodyIndent;
                    for (GuiNode gn : scr.nodes) {
                        copy.nodes.add(gn.copy());
                    }
                    screens.add(copy);
                    activeScreenIdx = screens.size() - 1;
                    selectedNodeIdx = -1;
                    selectedNodes.clear();
                    layerFilter = null;
                    undoStack.clear();
                    redoStack.clear();
                    dirtyOnCanvas = true;
                    inspectorDock.open = true;
                    inspectorDock.collapsed = false;
                    inspectorDock.scroll = 0;
                }
            }
            case "ws:toggle_double" -> {
                if (scr != null && scr.isWorldScreen) {
                    scr.worldDoubleSided = !scr.worldDoubleSided;
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "ws:cycle_hologram" -> {
                if (scr != null && scr.isWorldScreen) {
                    scr.worldHologramMode = switch (scr.worldHologramMode) {
                        case com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE -> com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                        case com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN -> com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD;
                        case com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD -> com.scriptcraft.screen.WorldScreenEntry.HOLO_VERTICAL;
                        default -> com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE;
                    };
                    if (scr.worldHologramMode != com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE) {
                        scr.worldDoubleSided = true;
                    }
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "ws:cycle_click" -> {
                if (scr != null && scr.isWorldScreen) {
                    String curM = scr.worldClickMode == null ? "" : scr.worldClickMode.strip().toLowerCase(Locale.ROOT);
                    scr.worldClickMode = switch (curM) {
                        case "", "auto" -> "all";
                        case "all" -> "button,list,toggle,slider";
                        case "button,list,toggle,slider" -> "none";
                        default -> "";
                    };
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "tog:clickable" -> {
                if (sel != null) {
                    pushUndo();
                    sel.clickableOverride = switch (sel.clickableOverride) {
                        case "" -> "true";
                        case "true" -> "false";
                        default -> "";
                    };
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "tog:draggable" -> {
                if (sel != null) {
                    pushUndo();
                    sel.draggable = !sel.draggable;
                    if (!sel.draggable) sel.dragHandle = false;
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "tog:dragHandle" -> {
                if (sel != null) {
                    pushUndo();
                    sel.dragHandle = !sel.dragHandle;
                    if (sel.dragHandle) sel.draggable = true;
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "scr:mode_gui" -> {
                if (scr != null && (scr.isHud || scr.isWorldScreen || scr.vanillaOverlayMode)) {
                    scr.isHud = false;
                    scr.isWorldScreen = false;
                    scr.vanillaOverlayMode = false;
                    if (scr.targetClause == null || scr.targetClause.isBlank()) {
                        scr.targetClause = "to player";
                    } else if (scr.targetClause.startsWith("for ")) {
                        scr.targetClause = "to " + scr.targetClause.substring(4);
                    }
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "scr:toggle_dim" -> {
                if (scr != null && !scr.isHud && !scr.isWorldScreen) {
                    scr.dimBackground = !scr.dimBackground;
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "scr:mode_hud" -> {
                if (scr != null && (!scr.isHud || scr.isWorldScreen || scr.vanillaOverlayMode)) {
                    scr.isHud = true;
                    scr.isWorldScreen = false;
                    scr.vanillaOverlayMode = false;
                    if (scr.targetClause != null && scr.targetClause.startsWith("to ")) {
                        scr.targetClause = "for " + scr.targetClause.substring(3);
                    } else if (scr.targetClause == null || scr.targetClause.isBlank()) {
                        scr.targetClause = "for player";
                    }
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "scr:mode_world" -> {
                if (scr != null && !scr.isWorldScreen) {
                    scr.isWorldScreen = true;
                    scr.isHud = false;
                    scr.vanillaOverlayMode = false;
                    if (scr.worldPosClause == null || scr.worldPosClause.isBlank()) {
                        scr.worldPosClause = "at location of player ~~ vector(0, 1.65, 3.5)";
                    }
                    if (scr.worldRotClause == null || scr.worldRotClause.isBlank()) {
                        scr.worldRotClause = "yaw (yaw of player + 180)";
                    }
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "scr:vanilla_cycle" -> {
                if (scr != null && !scr.isWorldScreen) {
                    vanillaPickerOverlay = scr.vanillaOverlayMode;
                    vanillaPickerOpen = !vanillaPickerOpen;
                }
            }
            case "scr:vanilla_mode" -> {
                if (scr != null && !scr.isWorldScreen && !scr.vanillaReplace.isEmpty() && !isVanillaHudTarget(scr.vanillaReplace)) {
                    scr.vanillaOverlayMode = !scr.vanillaOverlayMode;
                    vanillaPickerOverlay = scr.vanillaOverlayMode;
                    if (scr.vanillaOverlayMode) {
                        scr.isHud = false;
                        scr.dimBackground = false;
                        if (scr.targetClause == null || scr.targetClause.isBlank() || "to player".equalsIgnoreCase(scr.targetClause.strip())) {
                            scr.targetClause = "for player";
                        }
                    } else if ("for player".equalsIgnoreCase(scr.targetClause.strip())) {
                        scr.targetClause = "to player";
                    }
                    dirtyOnCanvas = true;
                }
            }
            case "scr:vanilla_bg" -> showVanillaBackdrop = !showVanillaBackdrop;
            case "scr:look_cycle" -> {
                if (scr != null && scr.isHud) {
                    scr.lookKind = switch (scr.lookKind == null ? "" : scr.lookKind) {
                        case "" -> "block";
                        case "block" -> "player";
                        case "player" -> "entity";
                        case "entity" -> "npc";
                        case "npc" -> "location";
                        case "location" -> "any";
                        default -> "";
                    };
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "scr:look_above" -> {
                if (scr != null && scr.isHud && scr.lookKind != null && !scr.lookKind.isEmpty()) {
                    scr.lookAboveTarget = !scr.lookAboveTarget;
                    dirtyOnCanvas = true;
                    syncLiveIfNeeded(doc);
                }
            }
            case "scr:look_preset" -> createLookHudPreset(doc);
            case "scr:vanilla_preset" -> {
                String targetKind = (scr != null && !scr.vanillaReplace.isEmpty())
                        ? scr.vanillaReplace
                        : (scr != null && scr.isHud ? "hud_vitals" : "inventory");
                boolean ovr = scr != null && scr.vanillaOverlayMode;
                createVanillaReplacementPreset(doc, targetKind, ovr);
            }
            case "opt:grid" -> gridSize = switch (gridSize) {
                case 0 -> 2;
                case 2 -> 4;
                case 4 -> 8;
                case 8 -> 16;
                default -> 0;
            };
            case "opt:snap" -> snapToGrid = !snapToGrid;
            case "opt:hidden" -> showScriptHidden = !showScriptHidden;
            case "opt:reset_zoom" -> {
                canvasZoom = 1.0f;
                panX = 0f;
                panY = 0f;
            }
            case "dock:palette" -> {
                allPanelsHiddenTab = false;
                paletteDock.open = !paletteDock.open;
                if (paletteDock.open) paletteDock.collapsed = false;
            }
            case "dock:layers" -> {
                allPanelsHiddenTab = false;
                layersDock.open = !layersDock.open;
                if (layersDock.open) layersDock.collapsed = false;
            }
            case "dock:inspector" -> {
                allPanelsHiddenTab = false;
                inspectorDock.open = !inspectorDock.open;
                if (inspectorDock.open) inspectorDock.collapsed = false;
            }
            case "dock_col:palette" -> paletteDock.collapsed = !paletteDock.collapsed;
            case "dock_col:layers" -> layersDock.collapsed = !layersDock.collapsed;
            case "dock_col:inspector" -> inspectorDock.collapsed = !inspectorDock.collapsed;
            case "dock_close:palette" -> paletteDock.open = false;
            case "dock_close:layers" -> layersDock.open = false;
            case "dock_close:inspector" -> inspectorDock.open = false;
            case "node:dup" -> duplicateSelected(doc);
            case "node:del" -> deleteSelected(doc);
            case "edit:undo" -> undo(doc);
            case "edit:redo" -> redo(doc);
            case "layer:inc" -> {
                if (sel != null) {
                    pushUndo();
                    sel.layer++;
                    syncLiveIfNeeded(doc);
                }
            }
            case "layer:dec" -> {
                if (sel != null) {
                    pushUndo();
                    sel.layer--;
                    syncLiveIfNeeded(doc);
                }
            }
            case "layer:vis_all" -> {
                if (scr != null) {
                    boolean anyHidden = false;
                    for (GuiNode n : scr.nodes) if (!n.editorVisible) anyHidden = true;
                    for (GuiNode n : scr.nodes) n.editorVisible = anyHidden;
                }
            }
            case "layer:lock_sel" -> {
                if (sel != null) sel.editorLocked = !sel.editorLocked;
            }
            case "act:apply" -> applyToDocument(doc);
            case "act:copy" -> {
                if (scr != null) {
                    String code = String.join("\n", generateScreenCodeLines(scr));
                    Minecraft.getInstance().keyboardHandler.setClipboard(code);
                    ClientToasts.push(tr("&aКод экрана скопирован в буфер обмена", "&aScreen code copied to clipboard"));
                }
            }
            case "act:jump" -> {
                if (doc != null && scr != null) {
                    StudioSession.guiEditorMode = false;
                    if (scr.headerLine >= 0 && scr.headerLine < doc.lines.size()) {
                        doc.move(scr.headerLine, 0, false);
                        doc.followCaret = true;
                    }
                }
            }
        }
    }

    private static void addNewNode(ScriptDocument doc, String kind) {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null) return;
        pushUndo();
        GuiNode n = new GuiNode();
        n.kind = kind;
        int topLayer = 0;
        for (GuiNode existing : scr.nodes) topLayer = Math.max(topLayer, existing.layer);
        n.layer = layerFilter != null ? layerFilter : Math.max(1, topLayer);
        n.id = kind + "_" + (scr.nodes.size() + 1);
        switch (kind) {
            case "box" -> {
                n.w = 120;
                n.h = 70;
                n.color = 0xE60D1322;
                n.colorSet = true;
                n.boxGrad = 0xE6162034;
                n.boxBorder = 0xFF38BDF8;
                n.boxRadius = 5;
                n.shadow = true;
                n.boxBlur = true;
            }
            case "text" -> {
                n.text = tr("&eНовый текст", "&eNew Text");
                n.w = 0;
                n.h = 0;
                n.shadow = true;
            }
            case "button" -> {
                n.text = tr("Кнопка", "Button");
                n.w = 90;
                n.h = 20;
                n.runAction = "close";
            }
            case "image" -> {
                n.text = "minecraft:textures/item/diamond.png";
                n.w = 24;
                n.h = 24;
                n.texW = 16;
                n.texH = 16;
            }
            case "bar" -> {
                n.w = 100;
                n.h = 10;
                n.color = 0xFF22C55E;
                n.barBgColor = 0xAA000000;
                n.barValue = "75";
                n.barMax = "100";
                n.text = "%value% / %max%";
                n.shadow = true;
            }
            case "slot" -> {
                n.text = "diamond";
                n.w = 18;
                n.h = 18;
                n.slotCount = 1;
                n.slotFrame = true;
            }
            case "input" -> {
                n.w = 130;
                n.h = 20;
                n.placeholder = tr("Введите текст...", "Enter text...");
            }
            case "slider" -> {
                n.text = tr("Громкость", "Volume");
                n.w = 140;
                n.h = 20;
            }
            case "toggle" -> {
                n.text = tr("Включить", "Enable");
                n.w = 120;
                n.h = 20;
                n.toggleChecked = true;
            }
            case "player" -> {
                n.text = "%player%";
                n.w = EntityElement.DEFAULT_WIDTH;
                n.h = EntityElement.DEFAULT_HEIGHT;
                n.entModelStyle = EntityElement.ModelStyle.AUTO;
                n.entOverlay = true;
                n.entLookMode = EntityElement.LookMode.CURSOR;
            }
            case "entity" -> {
                n.text = "minecraft:zombie";
                n.w = EntityElement.DEFAULT_WIDTH;
                n.h = EntityElement.DEFAULT_HEIGHT;
                n.entSpinSpeed = 35.0;
            }
            case "camera", "perspective" -> {
                n.kind = "camera";
                n.w = 130;
                n.h = 84;
                n.camFov = 75.0;
                n.camFps = 20;
                n.camRes = "320x200";
                n.camMaxDist = 32.0;
                n.camFilter = "none";
                n.camLabel = "CAM-01";
                n.camHasAngles = true;
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.player != null) {
                    net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition(1.0f);
                    n.camFrom = String.format(Locale.ROOT, "%.1f %.1f %.1f", eye.x, eye.y, eye.z);
                    n.camYaw = Math.round(mc.player.getYRot());
                    n.camPitch = Math.round(mc.player.getXRot());
                }
            }
            case "mirror" -> {
                n.w = 110;
                n.h = 110;
                n.camFov = 75.0;
                n.camFps = 30;
                n.camRes = "512x512";
                n.camMaxDist = 32.0;
                n.camMirrorMode = "auto";
                n.camFilter = "none";
                n.camLabel = "";
            }
            case "list" -> {
                n.w = 150;
                n.h = 120;
                n.listHeader = tr("&6Список", "&6List");
                n.listRowHeight = 18;
                n.listSpacing = 2;
                n.listSelect = true;
                n.listEmptyText = tr("&7Список пуст", "&7List is empty");
                ListRowNode r1 = new ListRowNode();
                r1.text = tr("&fАлмазный меч", "&fDiamond Sword");
                r1.icon = "diamond_sword";
                r1.rightText = "&e250 ⛁";
                r1.tooltip = tr("&bНажмите для покупки", "&bClick to buy");
                ListRowNode sep = new ListRowNode();
                sep.kind = ListElement.RowKind.SEPARATOR;
                sep.text = tr("&7Разное", "&7Misc");
                ListRowNode r2 = new ListRowNode();
                r2.text = tr("&fЗолотое яблоко", "&fGolden Apple");
                r2.icon = "golden_apple";
                r2.badge = "NEW";
                r2.rightText = "&a50 ⛁";
                n.listRows.add(r1);
                n.listRows.add(sep);
                n.listRows.add(r2);
                selectedListRowIdx = 0;
            }
        }
        scr.nodes.add(n);
        selectedNodeIdx = scr.nodes.size() - 1;
        syncLiveIfNeeded(doc);
    }

    /** Добавление виджета Image перетаскиванием .png файла прямо из проводника Studio на холст GUI/HUD. */
    public static boolean dropImageFromExplorer(ScriptDocument doc, String texId, int imgW, int imgH, int screenMx, int screenMy) {
        if (doc == null || texId == null || texId.isBlank()) return false;
        ensureSynced(doc);
        if (screens.isEmpty()) {
            ParsedScreenBlock created = createDefaultScreen(doc);
            created.title = "menu_1";
            screens.add(created);
            activeScreenIdx = 0;
        }
        ParsedScreenBlock scr = activeScreen();
        if (scr == null) return false;
        pushUndo();
        GuiNode n = new GuiNode();
        boolean isSkinTex = texId.toLowerCase(Locale.ROOT).contains("/skins/")
                || texId.toLowerCase(Locale.ROOT).startsWith("skins/");
        int topLayer = 0;
        for (GuiNode existing : scr.nodes) topLayer = Math.max(topLayer, existing.layer);
        n.layer = layerFilter != null ? layerFilter : Math.max(1, topLayer);
        int w;
        int h;
        if (isSkinTex) {
            n.kind = "player";
            n.id = "player_" + (scr.nodes.size() + 1);
            n.text = texId;
            n.entLookMode = EntityElement.LookMode.CURSOR;
            w = EntityElement.DEFAULT_WIDTH;
            h = EntityElement.DEFAULT_HEIGHT;
            n.w = w;
            n.h = h;
        } else {
            n.kind = "image";
            n.id = "image_" + (scr.nodes.size() + 1);
            n.text = texId;
            w = imgW > 0 ? Math.max(12, Math.min(160, imgW)) : 32;
            h = imgH > 0 ? Math.max(12, Math.min(160, imgH)) : 32;
            n.w = w;
            n.h = h;
            n.texW = imgW > 0 ? imgW : w;
            n.texH = imgH > 0 ? imgH : h;
        }
        n.anchor = Anchor.CENTER;
        if (effScale > 0.05f && stageW > 0 && stageH > 0) {
            int vmx = Math.round((screenMx - stageX) / effScale) - w / 2;
            int vmy = Math.round((screenMy - stageY) / effScale) - h / 2;
            int baseX = n.anchor.resolveX(virtualW, w, 0);
            int baseY = n.anchor.resolveY(virtualH, h, 0);
            n.x = snapToGrid && gridSize > 0 ? Math.round((vmx - baseX) / (float) gridSize) * gridSize : (vmx - baseX);
            n.y = snapToGrid && gridSize > 0 ? Math.round((vmy - baseY) / (float) gridSize) * gridSize : (vmy - baseY);
        }
        scr.nodes.add(n);
        selectedNodeIdx = scr.nodes.size() - 1;
        selectedNodes.clear();
        selectedNodes.add(selectedNodeIdx);
        dirtyOnCanvas = true;
        syncLiveIfNeeded(doc);
        return true;
    }

    private static void duplicateSelected(ScriptDocument doc) {
        ParsedScreenBlock scr = activeScreen();
        GuiNode sel = selectedNode();
        if (scr == null || sel == null) return;
        pushUndo();
        GuiNode copy = sel.copy();
        copy.x += 8;
        copy.y += 8;
        if (!copy.id.isEmpty()) copy.id = copy.id + "_copy";
        scr.nodes.add(selectedNodeIdx + 1, copy);
        selectedNodeIdx = selectedNodeIdx + 1;
        syncLiveIfNeeded(doc);
    }

    private static void copySelectedNodes() {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null) return;
        List<GuiNode> copied = new ArrayList<>();
        if (!selectedNodes.isEmpty()) {
            for (int i = 0; i < scr.nodes.size(); i++) {
                if (selectedNodes.contains(i)) {
                    copied.add(scr.nodes.get(i).copy());
                }
            }
        } else if (selectedNodeIdx >= 0 && selectedNodeIdx < scr.nodes.size()) {
            copied.add(scr.nodes.get(selectedNodeIdx).copy());
        }
        if (copied.isEmpty()) return;
        CLIPBOARD.clear();
        CLIPBOARD.addAll(copied);
        ClientToasts.push(tr("&aСкопировано элементов: " + copied.size(), "&aCopied elements: " + copied.size()));
    }

    private static void pasteNodes(ScriptDocument doc) {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null || CLIPBOARD.isEmpty()) return;
        pushUndo();
        selectedNodes.clear();
        int lastIdx = -1;
        for (GuiNode src : CLIPBOARD) {
            GuiNode c = src.copy();
            c.x += 8;
            c.y += 8;
            c.sourceLine = -1;
            scr.nodes.add(c);
            lastIdx = scr.nodes.size() - 1;
            selectedNodes.add(lastIdx);
        }
        selectedNodeIdx = lastIdx;
        dirtyOnCanvas = true;
        syncLiveIfNeeded(doc);
        ClientToasts.push(tr("&aВставлено элементов: " + CLIPBOARD.size(), "&aPasted elements: " + CLIPBOARD.size()));
    }

    private static void deleteSelected(ScriptDocument doc) {
        ParsedScreenBlock scr = activeScreen();
        if (scr == null) return;
        if (selectedNodes.size() > 1) {
            pushUndo();
            List<Integer> desc = new ArrayList<>(selectedNodes);
            desc.sort(Comparator.reverseOrder());
            for (int idx : desc) {
                if (idx >= 0 && idx < scr.nodes.size()) {
                    scr.nodes.remove(idx);
                }
            }
            selectedNodes.clear();
            selectedNodeIdx = scr.nodes.isEmpty() ? -1 : Math.min(selectedNodeIdx, scr.nodes.size() - 1);
            if (selectedNodeIdx >= 0) selectedNodes.add(selectedNodeIdx);
            syncLiveIfNeeded(doc);
            return;
        }
        if (selectedNodeIdx < 0 || selectedNodeIdx >= scr.nodes.size()) return;
        pushUndo();
        scr.nodes.remove(selectedNodeIdx);
        selectedNodes.clear();
        selectedNodeIdx = Math.min(selectedNodeIdx, scr.nodes.size() - 1);
        if (selectedNodeIdx >= 0) selectedNodes.add(selectedNodeIdx);
        syncLiveIfNeeded(doc);
    }

    private static String readFieldString(ParsedScreenBlock scr, GuiNode n, String field) {
        if ("el_search".equals(field)) return elementsSearch == null ? "" : elementsSearch;
        if ("scr_title".equals(field)) return scr == null ? "" : scr.title;
        if ("scr_target".equals(field)) return scr == null ? "" : scr.targetClause;
        if ("ws_pos".equals(field)) return scr == null ? "" : scr.worldPosClause;
        if ("ws_rot".equals(field)) return scr == null ? "" : scr.worldRotClause;
        if ("ws_size".equals(field)) return scr == null ? "3x2" : (fmtNum(scr.worldWidth) + "x" + fmtNum(scr.worldHeight));
        if ("ws_res".equals(field)) return scr == null ? "360x240" : (scr.worldResW + "x" + scr.worldResH);
        if ("ws_dist".equals(field)) return scr == null ? "10" : fmtNum(scr.worldDistance);
        if ("ws_spin".equals(field)) return scr == null ? "45" : fmtNum(scr.worldSpinSpeed);
        if ("ws_click_mode".equals(field)) return scr == null ? "" : scr.worldClickMode;
        if ("ws_click_sound".equals(field)) return scr == null ? "" : scr.worldClickSound;
        if ("scr_anim_in".equals(field)) return scr == null ? "320" : Integer.toString(scr.animInMs);
        if ("scr_anim_out".equals(field)) return scr == null ? "260" : Integer.toString(scr.animOutMs);
        if ("scr_anim_amp".equals(field)) return scr == null ? "1" : fmtNum(scr.animAmp);
        if ("scr_look_filter".equals(field)) return scr == null ? "" : scr.lookFilter;
        if ("scr_look_range".equals(field)) return scr == null ? "6" : fmtNum(scr.lookRange);
        if ("scr_look_radius".equals(field)) return scr == null ? "1.5" : fmtNum(scr.lookRadius);
        if ("scr_look_offset_y".equals(field)) return scr == null ? "0.7" : fmtNum(scr.lookOffsetY);
        if (n == null) return "";
        return switch (field) {
            case "id" -> n.id;
            case "layer" -> Integer.toString(n.layer);
            case "x" -> Integer.toString(n.x);
            case "y" -> Integer.toString(n.y);
            case "w" -> Integer.toString(n.w);
            case "h" -> Integer.toString(n.h);
            case "text" -> n.text;
            case "color" -> formatHexColor(n.color, true);
            case "styleBg" -> (n.styleBg == 0 || (n.styleBg >>> 24) == 0) ? "#00000000" : formatHexColor(n.styleBg, true);
            case "boxGrad" -> n.boxGrad == 0 ? "#00000000" : formatHexColor(n.boxGrad, true);
            case "boxBorder" -> (n.boxBorder == 0 || (n.boxBorder >>> 24) == 0) ? "#00000000" : formatHexColor(n.boxBorder, true);
            case "boxRadius" -> Integer.toString(n.boxRadius);
            case "boxBorderW" -> Integer.toString(n.boxBorderW);
            case "marqueeSpeed" -> Integer.toString(n.marqueeSpeed);
            case "wrapWidth" -> Integer.toString(n.wrapWidth);
            case "fontSize" -> Integer.toString(n.fontSize > 0 ? n.fontSize : 10);
            case "scale" -> fmtNum(n.scale);
            case "texW" -> Integer.toString(n.texW);
            case "texH" -> Integer.toString(n.texH);
            case "frames" -> Integer.toString(n.frames);
            case "fps" -> Integer.toString(n.fps);
            case "hoverCircle" -> Integer.toString(n.hoverCircle);
            case "rotation" -> Integer.toString((int) Math.round(n.rotation));
            case "barValue" -> n.barValue;
            case "barMax" -> n.barMax;
            case "barBgColor" -> formatHexColor(n.barBgColor, true);
            case "barColor2" -> n.barColor2 == 0 ? "#00000000" : formatHexColor(n.barColor2, true);
            case "barBorder" -> n.barBorder == 0 ? "#00000000" : formatHexColor(n.barBorder, true);
            case "barTrailColor" -> n.barTrailColor == 0 ? "#00000000" : formatHexColor(n.barTrailColor, true);
            case "barSegments" -> Integer.toString(n.barSegments);
            case "barThickness" -> Integer.toString(n.barThickness);
            case "barRadius" -> Integer.toString(Math.max(0, n.barRadius));
            case "barBorderW" -> Integer.toString(n.barBorderW);
            case "knobColor" -> n.knobColor == 0 ? "#00000000" : formatHexColor(n.knobColor, true);
            case "trackColor" -> n.trackColor == 0 ? "#00000000" : formatHexColor(n.trackColor, true);
            case "focusColor" -> n.focusColor == 0 ? "#00000000" : formatHexColor(n.focusColor, true);
            case "slotCount" -> Integer.toString(n.slotCount);
            case "inputValue" -> n.inputValue;
            case "placeholder" -> n.placeholder;
            case "sliderMin" -> fmtNum(n.sliderMin);
            case "sliderMax" -> fmtNum(n.sliderMax);
            case "sliderVal" -> fmtNum(n.sliderVal);
            case "sliderStep" -> fmtNum(n.sliderStep);
            case "listHeader" -> n.listHeader;
            case "listFrom" -> n.listFrom;
            case "listEmptyText" -> n.listEmptyText;
            case "listColumns" -> n.listColumns;
            case "listRowHeight" -> Integer.toString(n.listRowHeight);
            case "listSpacing" -> Integer.toString(n.listSpacing);
            case "listScale" -> fmtNum(n.listScale);
            case "listBgColor" -> n.listBgColor == 0 ? "#00000000" : formatHexColor(n.listBgColor, true);
            case "listBorderColor" -> n.listBorderColor == 0 ? "#00000000" : formatHexColor(n.listBorderColor, true);
            case "entSkin" -> n.entSkin;
            case "entCape" -> n.entCape;
            case "entGlow" -> n.entGlow;
            case "entLayers" -> n.entLayers;
            case "entSkinFps" -> Integer.toString(n.entSkinFps);
            case "entNbt" -> n.entNbt;
            case "entAnim" -> n.entAnim;
            case "entScale" -> Integer.toString((int) Math.round(n.entScale));
            case "entYaw" -> Integer.toString((int) Math.round(n.entYaw));
            case "entPitch" -> Integer.toString((int) Math.round(n.entPitch));
            case "entRoll" -> Integer.toString((int) Math.round(n.entRoll));
            case "entSpinAbs" -> fmtNum(Math.abs(n.entSpinSpeed));
            case "entLookX" -> Integer.toString(n.entLookX);
            case "entLookY" -> Integer.toString(n.entLookY);
            case "entWeapon" -> n.entWeapon;
            case "entHelmet" -> n.entHelmet;
            case "camFrom" -> n.camFrom;
            case "camOffset" -> n.camOffset;
            case "camLookAt" -> n.camLookAt;
            case "camYaw" -> Integer.toString((int) Math.round(n.camYaw));
            case "camPitch" -> Integer.toString((int) Math.round(n.camPitch));
            case "camFov" -> Integer.toString((int) Math.round(n.camFov));
            case "camFps" -> Integer.toString(n.camFps);
            case "camRes" -> n.camRes;
            case "camMaxDist" -> fmtNum(n.camMaxDist);
            case "camLabel" -> n.camLabel;
            case "r_text", "r_mid", "r_right", "r_icon", "r_head", "r_badge", "r_bar", "r_btn", "r_run", "r_hsnd", "r_hrun", "r_tooltip", "r_width", "r_height", "r_fontSize",
                    "r_rowColor", "r_rowGrad", "r_rowBorder", "r_rowAccent", "r_rowHover", "r_rowRadius", "r_textSpeed",
                    "rc_bg", "rc_border", "rc_text", "rc_radius", "rc_pad" -> {
                if (n.listRows.isEmpty() || selectedListRowIdx < 0 || selectedListRowIdx >= n.listRows.size()) yield "";
                ListRowNode sr = n.listRows.get(selectedListRowIdx);
                CellBoxNode cb = sr.boxForTab(rowModalTab);
                yield switch (field) {
                    case "r_text" -> sr.text;
                    case "r_mid" -> sr.midText;
                    case "r_right" -> sr.rightText;
                    case "r_icon" -> sr.icon;
                    case "r_head" -> sr.head;
                    case "r_badge" -> sr.badge;
                    case "r_bar" -> sr.barSpec;
                    case "r_btn" -> sr.buttonLabel;
                    case "r_run" -> sr.runAction;
                    case "r_hsnd" -> sr.hoverSound;
                    case "r_hrun" -> sr.hoverRun;
                    case "r_tooltip" -> sr.tooltip;
                    case "r_width" -> Integer.toString(sr.customWidth);
                    case "r_height" -> Integer.toString(sr.customHeight);
                    case "r_fontSize" -> sr.fontSize > 0 ? Integer.toString(sr.fontSize) : "";
                    case "r_rowColor" -> sr.rowColor == 0 ? "" : formatHexColor(sr.rowColor, true);
                    case "r_rowGrad" -> sr.rowGrad == 0 ? "" : formatHexColor(sr.rowGrad, true);
                    case "r_rowBorder" -> sr.rowBorder == 0 ? "" : formatHexColor(sr.rowBorder, true);
                    case "r_rowAccent" -> sr.rowAccent == 0 ? "" : formatHexColor(sr.rowAccent, true);
                    case "r_rowHover" -> sr.rowHoverColor == 0 ? "" : formatHexColor(sr.rowHoverColor, true);
                    case "r_rowRadius" -> Integer.toString(sr.rowRadius);
                    case "r_textSpeed" -> fmtNum(sr.textSpeed);
                    case "rc_bg" -> (cb == null || cb.bg == 0) ? "" : formatHexColor(cb.bg, true);
                    case "rc_border" -> (cb == null || cb.border == 0) ? "" : formatHexColor(cb.border, true);
                    case "rc_text" -> (cb == null || cb.textColor == 0) ? "" : formatHexColor(cb.textColor, true);
                    case "rc_radius" -> Integer.toString(cb == null ? 3 : cb.radius);
                    case "rc_pad" -> Integer.toString(cb == null ? 4 : cb.padX);
                    default -> "";
                };
            }
            case "runAction" -> n.runAction;
            case "hoverSound" -> n.hoverSound;
            case "clickSound" -> n.clickSound;
            case "group" -> n.group;
            case "hoverRun" -> n.hoverRun;
            case "tooltip" -> n.tooltip;
            case "hotkey" -> n.hotkey;
            case "animInMs" -> Integer.toString(n.animInMs);
            case "animOutMs" -> Integer.toString(n.animOutMs);
            case "animHoverMs" -> Integer.toString(n.animHoverMs);
            case "animDelayMs" -> Integer.toString(n.animDelayMs);
            case "animStayMs" -> n.animStayMs > 0 ? Integer.toString(n.animStayMs) : "";
            case "animStaggerMs" -> n.animStaggerMs > 0 ? Integer.toString(n.animStaggerMs) : "";
            case "hoverDelayMs" -> n.hoverDelayMs >= 0 ? Integer.toString(n.hoverDelayMs) : "";
            case "exitDelayMs" -> n.exitDelayMs >= 0 ? Integer.toString(n.exitDelayMs) : "";
            case "idleDelayMs" -> n.idleDelayMs >= 0 ? Integer.toString(n.idleDelayMs) : "";
            case "textDelayMs" -> n.textDelayMs >= 0 ? Integer.toString(n.textDelayMs) : "";
            case "listDelayMs" -> n.listDelayMs >= 0 ? Integer.toString(n.listDelayMs) : "";
            case "animAmp" -> fmtNum(n.animAmp);
            case "hoverAmp" -> n.hoverAmp > 0.01f ? fmtNum(n.hoverAmp) : "";
            case "enterAmp" -> n.enterAmp > 0.01f ? fmtNum(n.enterAmp) : "";
            case "exitAmp" -> n.exitAmp > 0.01f ? fmtNum(n.exitAmp) : "";
            case "idleAmp" -> n.idleAmp > 0.01f ? fmtNum(n.idleAmp) : "";
            case "textAmp" -> n.textAmp > 0.01f ? fmtNum(n.textAmp) : "";
            case "listAmp" -> n.listAmp > 0.01f ? fmtNum(n.listAmp) : "";
            case "animSpeed" -> fmtNum(n.animSpeed);
            case "hoverSpeed" -> n.hoverSpeed > 0.01f ? fmtNum(n.hoverSpeed) : "";
            case "idleSpeed" -> n.idleSpeed > 0.01f ? fmtNum(n.idleSpeed) : "";
            case "listSpeed" -> n.listSpeed > 0.01f ? fmtNum(n.listSpeed) : "";
            case "animColor" -> n.animColor == 0 ? "" : formatHexColor(n.animColor, true);
            case "textSpeed" -> fmtNum(n.textSpeed);
            case "rw_val", "rw_x", "rw_y", "rw_w", "rw_h", "rw_rad", "rw_scale", "rw_spin", "rw_color", "rw_border" -> {
                RowWidgetNode rw = selectedRowWidget(n);
                if (rw == null) yield "";
                yield switch (field) {
                    case "rw_val" -> rw.value;
                    case "rw_x" -> Integer.toString(rw.x);
                    case "rw_y" -> Integer.toString(rw.y);
                    case "rw_w" -> Integer.toString(rw.w);
                    case "rw_h" -> Integer.toString(rw.h);
                    case "rw_rad" -> Integer.toString(rw.radius);
                    case "rw_scale" -> fmtNum(rw.scale);
                    case "rw_spin" -> fmtNum(rw.spinSpeed);
                    case "rw_color" -> rw.color == 0 ? "" : formatHexColor(rw.color, true);
                    case "rw_border" -> rw.border == 0 ? "" : formatHexColor(rw.border, true);
                    default -> "";
                };
            }
            default -> "";
        };
    }

    private static void commitFocusedField(ScriptDocument doc) {
        if (focusedField != null) {
            applyFieldLive(focusedField, activeField.value());
            focusedField = null;
            fieldUndoPushed = false;
            syncLiveIfNeeded(doc);
        }
    }

    private static void applyFieldLive(String field, String raw) {
        if ("el_search".equals(field)) {
            elementsSearch = raw == null ? "" : raw;
            paletteDock.scroll = 0;
            return;
        }
        dirtyOnCanvas = true;
        ParsedScreenBlock scr = activeScreen();
        if ("scr_title".equals(field)) {
            if (scr != null) scr.title = raw;
            return;
        }
        if ("scr_target".equals(field)) {
            if (scr != null) scr.targetClause = raw;
            return;
        }
        if ("ws_pos".equals(field)) {
            if (scr != null) scr.worldPosClause = raw;
            return;
        }
        if ("ws_rot".equals(field)) {
            if (scr != null) scr.worldRotClause = raw;
            return;
        }
        if ("ws_size".equals(field)) {
            if (scr != null && raw.toLowerCase(Locale.ROOT).contains("x")) {
                String[] sp = raw.toLowerCase(Locale.ROOT).split("x", 2);
                scr.worldWidth = (float) Math.max(0.25, Math.min(32.0, parseDoubleSafe(sp[0], scr.worldWidth)));
                scr.worldHeight = (float) Math.max(0.25, Math.min(32.0, parseDoubleSafe(sp[1], scr.worldHeight)));
            }
            return;
        }
        if ("ws_res".equals(field)) {
            if (scr != null && raw.toLowerCase(Locale.ROOT).contains("x")) {
                String[] sp = raw.toLowerCase(Locale.ROOT).split("x", 2);
                scr.worldResW = Math.max(64, Math.min(2048, parseIntSafe(sp[0], scr.worldResW)));
                scr.worldResH = Math.max(64, Math.min(2048, parseIntSafe(sp[1], scr.worldResH)));
            }
            return;
        }
        if ("ws_dist".equals(field)) {
            if (scr != null) scr.worldDistance = (float) Math.max(1.5, Math.min(64.0, parseDoubleSafe(raw, scr.worldDistance)));
            return;
        }
        if ("ws_spin".equals(field)) {
            if (scr != null) scr.worldSpinSpeed = (float) Math.max(-720.0, Math.min(720.0, parseDoubleSafe(raw, scr.worldSpinSpeed)));
            return;
        }
        if ("ws_click_mode".equals(field)) {
            if (scr != null) {
                String c = raw.strip();
                scr.worldClickMode = "auto".equalsIgnoreCase(c) ? "" : c;
            }
            return;
        }
        if ("ws_click_sound".equals(field)) {
            if (scr != null) {
                String c = raw.strip();
                scr.worldClickSound = "default".equalsIgnoreCase(c) ? "" : c;
            }
            return;
        }
        if ("scr_anim_in".equals(field)) {
            if (scr != null) scr.animInMs = Math.max(40, Math.min(5000, parseIntSafe(raw, scr.animInMs)));
            return;
        }
        if ("scr_anim_out".equals(field)) {
            if (scr != null) scr.animOutMs = Math.max(40, Math.min(5000, parseIntSafe(raw, scr.animOutMs)));
            return;
        }
        if ("scr_anim_amp".equals(field)) {
            if (scr != null) scr.animAmp = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(raw, scr.animAmp)));
            return;
        }
        if ("scr_look_filter".equals(field)) {
            if (scr != null) scr.lookFilter = raw == null ? "" : raw.strip();
            return;
        }
        if ("scr_look_range".equals(field)) {
            if (scr != null) scr.lookRange = (float) Math.max(1.0, Math.min(64.0, parseDoubleSafe(raw, scr.lookRange)));
            return;
        }
        if ("scr_look_radius".equals(field)) {
            if (scr != null) scr.lookRadius = (float) Math.max(0.25, Math.min(16.0, parseDoubleSafe(raw, scr.lookRadius)));
            return;
        }
        if ("scr_look_offset_y".equals(field)) {
            if (scr != null) scr.lookOffsetY = (float) Math.max(-4.0, Math.min(8.0, parseDoubleSafe(raw, scr.lookOffsetY)));
            return;
        }
        GuiNode n = selectedNode();
        if (n == null) return;
        switch (field) {
            case "id" -> {
                // Пробелы внутри %...% и {...} (например hud_%player's name%) сохраняем, а внешние заменяем на '_'
                String s = raw.strip();
                StringBuilder cleaned = new StringBuilder(s.length());
                boolean inPct = false;
                int br = 0;
                for (int ci = 0; ci < s.length(); ci++) {
                    char ch = s.charAt(ci);
                    if (ch == '{') br++;
                    else if (ch == '}' && br > 0) br--;
                    else if (ch == '%' && br == 0) inPct = !inPct;
                    cleaned.append((ch == ' ' && !inPct && br == 0) ? '_' : ch);
                }
                n.id = cleaned.toString();
            }
            case "layer" -> n.layer = parseIntSafe(raw, n.layer);
            case "x" -> n.x = parseIntSafe(raw, n.x);
            case "y" -> n.y = parseIntSafe(raw, n.y);
            case "w" -> n.w = Math.max("text".equals(n.kind) ? 0 : 1, parseIntSafe(raw, n.w));
            case "h" -> n.h = Math.max("text".equals(n.kind) ? 0 : 1, parseIntSafe(raw, n.h));
            case "text" -> n.text = raw;
            case "color", "styleBg", "boxGrad", "boxBorder", "barBgColor", "barColor2", "barBorder", "barTrailColor",
                    "knobColor", "trackColor", "focusColor", "listBgColor", "listBorderColor", "animColor",
                    "r_rowColor", "r_rowGrad", "r_rowBorder", "r_rowAccent", "r_rowHover", "rc_bg", "rc_border", "rc_text",
                    "rw_color", "rw_border" -> {
                if (raw.isBlank() || "none".equalsIgnoreCase(raw.strip())) {
                    setNodeColorOnly(n, field, 0);
                } else if (raw.matches("#?([0-9a-fA-F]{6}|[0-9a-fA-F]{8})")) {
                    String hex = raw.startsWith("#") ? raw : "#" + raw;
                    int parsed = parseColorSafe(hex, 0);
                    setNodeColorOnly(n, field, parsed);
                    if (field.equals(colorPickerField)) {
                        writeActiveColorSlot(parsed);
                        syncHsbFromArgb(parsed);
                    }
                }
            }
            case "boxRadius" -> n.boxRadius = Math.max(0, Math.min(32, parseIntSafe(raw, n.boxRadius)));
            case "boxBorderW" -> n.boxBorderW = Math.max(0, Math.min(16, parseIntSafe(raw, n.boxBorderW)));
            case "marqueeSpeed" -> n.marqueeSpeed = Math.max(0, Math.min(400, parseIntSafe(raw, n.marqueeSpeed)));
            case "wrapWidth" -> n.wrapWidth = Math.max(0, Math.min(2000, parseIntSafe(raw, n.wrapWidth)));
            case "fontSize" -> {
                int v = parseIntSafe(raw, n.fontSize > 0 ? n.fontSize : 10);
                n.fontSize = v <= 0 ? 0 : Math.max(6, Math.min(72, v));
            }
            case "scale" -> n.scale = Math.max(0.1, Math.min(10.0, parseDoubleSafe(raw, n.scale)));
            case "texW" -> n.texW = Math.max(0, parseIntSafe(raw, n.texW));
            case "texH" -> n.texH = Math.max(0, parseIntSafe(raw, n.texH));
            case "frames" -> n.frames = Math.max(1, parseIntSafe(raw, n.frames));
            case "fps" -> n.fps = Math.max(1, Math.min(60, parseIntSafe(raw, n.fps)));
            case "hoverCircle" -> n.hoverCircle = Math.max(0, parseIntSafe(raw, n.hoverCircle));
            case "rotation" -> n.rotation = parseDoubleSafe(raw, n.rotation);
            case "barValue" -> {
                n.barValue = BarValue.fromField(raw);
                ElementRenderer.clearStudioBarAnims();
            }
            case "barMax" -> {
                n.barMax = BarValue.fromField(raw);
                ElementRenderer.clearStudioBarAnims();
            }
            case "barSegments" -> n.barSegments = Math.max(2, Math.min(32, parseIntSafe(raw, n.barSegments)));
            case "barThickness" -> n.barThickness = Math.max(0, Math.min(64, parseIntSafe(raw, n.barThickness)));
            case "barRadius" -> n.barRadius = Math.max(0, Math.min(32, parseIntSafe(raw, Math.max(0, n.barRadius))));
            case "barBorderW" -> n.barBorderW = Math.max(0, Math.min(8, parseIntSafe(raw, n.barBorderW)));
            case "slotCount" -> n.slotCount = Math.max(1, Math.min(64, parseIntSafe(raw, n.slotCount)));
            case "inputValue" -> n.inputValue = raw;
            case "placeholder" -> n.placeholder = raw;
            case "sliderMin" -> n.sliderMin = parseDoubleSafe(raw, n.sliderMin);
            case "sliderMax" -> n.sliderMax = parseDoubleSafe(raw, n.sliderMax);
            case "sliderVal" -> n.sliderVal = parseDoubleSafe(raw, n.sliderVal);
            case "sliderStep" -> n.sliderStep = Math.max(0.01, parseDoubleSafe(raw, n.sliderStep));
            case "listHeader" -> n.listHeader = raw;
            case "listFrom" -> n.listFrom = raw.strip().replace("{", "").replace("}", "").replace(" ", "");
            case "listEmptyText" -> n.listEmptyText = raw;
            case "listColumns" -> n.listColumns = raw;
            case "listRowHeight" -> n.listRowHeight = Math.max(8, Math.min(120, parseIntSafe(raw, n.listRowHeight)));
            case "listSpacing" -> n.listSpacing = Math.max(0, Math.min(32, parseIntSafe(raw, n.listSpacing)));
            case "listScale" -> n.listScale = Math.max(0.5, Math.min(3.0, parseDoubleSafe(raw, n.listScale)));
            case "entSkin" -> n.entSkin = raw.strip();
            case "entCape" -> n.entCape = raw.strip();
            case "entGlow" -> n.entGlow = raw.strip();
            case "entLayers" -> n.entLayers = raw.strip();
            case "entSkinFps" -> n.entSkinFps = Math.max(0, Math.min(60, parseIntSafe(raw, n.entSkinFps)));
            case "entNbt" -> n.entNbt = raw.strip();
            case "entAnim" -> n.entAnim = raw.strip();
            case "entScale" -> n.entScale = Math.max(0, Math.min(400, parseDoubleSafe(raw, n.entScale)));
            case "entYaw" -> n.entYaw = parseDoubleSafe(raw, n.entYaw);
            case "entPitch" -> n.entPitch = Math.max(-90, Math.min(90, parseDoubleSafe(raw, n.entPitch)));
            case "entRoll" -> n.entRoll = parseDoubleSafe(raw, n.entRoll);
            case "entSpinAbs" -> {
                double mag = Math.max(0, Math.min(720, parseDoubleSafe(raw, Math.abs(n.entSpinSpeed))));
                double sign = n.entSpinSpeed < -0.001 ? -1.0 : 1.0;
                n.entSpinSpeed = mag * sign;
            }
            case "entLookX" -> n.entLookX = parseIntSafe(raw, n.entLookX);
            case "entLookY" -> n.entLookY = parseIntSafe(raw, n.entLookY);
            case "entWeapon" -> n.entWeapon = raw.strip();
            case "entHelmet" -> n.entHelmet = raw.strip();
            case "camFrom" -> n.camFrom = raw.strip();
            case "camOffset" -> { n.camOffset = raw.strip(); n.camMirrorMode = "offset"; }
            case "camLookAt" -> n.camLookAt = raw.strip();
            case "camYaw" -> { n.camYaw = parseDoubleSafe(raw, n.camYaw); n.camHasAngles = true; }
            case "camPitch" -> { n.camPitch = Math.max(-90, Math.min(90, parseDoubleSafe(raw, n.camPitch))); n.camHasAngles = true; }
            case "camFov" -> n.camFov = Math.max(25, Math.min(130, parseDoubleSafe(raw, n.camFov)));
            case "camFps" -> n.camFps = Math.max(1, Math.min(60, parseIntSafe(raw, n.camFps)));
            case "camRes" -> n.camRes = raw.strip();
            case "camMaxDist" -> n.camMaxDist = Math.max(4, Math.min(64, parseDoubleSafe(raw, n.camMaxDist)));
            case "camLabel" -> n.camLabel = raw;
            case "r_text", "r_mid", "r_right", "r_icon", "r_head", "r_badge", "r_bar", "r_btn", "r_run", "r_hsnd", "r_hrun", "r_tooltip", "r_width", "r_height", "r_fontSize",
                    "r_rowRadius", "r_textSpeed", "rc_radius", "rc_pad" -> {
                if (!n.listRows.isEmpty() && selectedListRowIdx >= 0 && selectedListRowIdx < n.listRows.size()) {
                    ListRowNode sr = n.listRows.get(selectedListRowIdx);
                    CellBoxNode cb = sr.boxForTab(rowModalTab);
                    switch (field) {
                        case "r_text" -> sr.text = raw;
                        case "r_mid" -> sr.midText = raw;
                        case "r_right" -> sr.rightText = raw;
                        case "r_icon" -> sr.icon = raw.strip();
                        case "r_head" -> sr.head = raw.strip();
                        case "r_badge" -> sr.badge = raw;
                        case "r_bar" -> sr.barSpec = raw.strip();
                        case "r_btn" -> sr.buttonLabel = raw;
                        case "r_run" -> {
                            sr.runAction = raw.strip();
                            sr.isFunctionCall = !sr.runAction.startsWith("/") && sr.runAction.contains("(") && sr.runAction.endsWith(")");
                        }
                        case "r_hsnd" -> sr.hoverSound = raw.strip();
                        case "r_hrun" -> {
                            sr.hoverRun = raw.strip();
                            sr.hoverIsFn = !sr.hoverRun.startsWith("/") && sr.hoverRun.contains("(") && sr.hoverRun.endsWith(")");
                        }
                        case "r_tooltip" -> sr.tooltip = raw;
                        case "r_width" -> sr.customWidth = Math.max(0, Math.min(1000, parseIntSafe(raw, sr.customWidth)));
                        case "r_height" -> sr.customHeight = Math.max(0, Math.min(160, parseIntSafe(raw, sr.customHeight)));
                        case "r_fontSize" -> {
                            int v = parseIntSafe(raw, 0);
                            sr.fontSize = v <= 0 ? 0 : Math.max(6, Math.min(72, v));
                        }
                        case "r_rowRadius" -> sr.rowRadius = Math.max(0, Math.min(24, parseIntSafe(raw, sr.rowRadius)));
                        case "r_textSpeed" -> sr.textSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(raw, sr.textSpeed)));
                        case "rc_radius" -> {
                            if (cb != null) cb.radius = Math.max(0, Math.min(16, parseIntSafe(raw, cb.radius)));
                        }
                        case "rc_pad" -> {
                            if (cb != null) cb.padX = Math.max(1, Math.min(16, parseIntSafe(raw, cb.padX)));
                        }
                    }
                }
            }
            case "runAction" -> {
                n.runAction = raw.strip();
                n.isFunctionCall = !n.runAction.startsWith("/") && n.runAction.contains("(") && n.runAction.endsWith(")");
            }
            case "hoverSound" -> n.hoverSound = raw.strip();
            case "clickSound" -> n.clickSound = "default".equalsIgnoreCase(raw.strip()) ? "" : raw.strip();
            case "group" -> n.group = raw.strip().replace(';', '_');
            case "hoverRun" -> {
                n.hoverRun = raw.strip();
                n.hoverIsFn = !n.hoverRun.startsWith("/") && n.hoverRun.contains("(") && n.hoverRun.endsWith(")");
            }
            case "tooltip" -> n.tooltip = raw;
            case "hotkey" -> n.hotkey = raw.strip().toLowerCase(Locale.ROOT);
            case "animInMs" -> {
                n.animInMs = Math.max(40, Math.min(5000, parseIntSafe(raw, n.animInMs)));
                UiAnimEngine.resetEnterTime(nodeAnimKey(n, selectedNodeIdx));
            }
            case "animOutMs" -> n.animOutMs = Math.max(40, Math.min(5000, parseIntSafe(raw, n.animOutMs)));
            case "animHoverMs" -> n.animHoverMs = Math.max(20, Math.min(3000, parseIntSafe(raw, n.animHoverMs)));
            case "animDelayMs" -> {
                n.animDelayMs = Math.max(-5000, Math.min(15000, parseDurationMsSafe(raw, n.animDelayMs)));
                UiAnimEngine.replayScope("stu:" + activeScreenIdx);
                UiAnimEngine.resetAllTextAnims();
            }
            case "animStayMs" -> {
                String c = raw.strip();
                n.animStayMs = c.isEmpty() ? 0 : Math.max(0, Math.min(600000, parseDurationMsSafe(c, 0)));
                UiAnimEngine.replayScope("stu:" + activeScreenIdx);
            }
            case "animStaggerMs" -> {
                String c = raw.strip();
                n.animStaggerMs = c.isEmpty() ? 0 : Math.max(0, Math.min(5000, parseDurationMsSafe(c, 0)));
                UiAnimEngine.replayScope("stu:" + activeScreenIdx);
            }
            case "hoverDelayMs" -> {
                String c = raw.strip();
                n.hoverDelayMs = c.isEmpty() ? -1 : Math.max(0, Math.min(5000, parseIntSafe(c, 0)));
            }
            case "exitDelayMs" -> {
                String c = raw.strip();
                n.exitDelayMs = c.isEmpty() ? -1 : Math.max(0, Math.min(5000, parseIntSafe(c, 0)));
            }
            case "idleDelayMs" -> {
                String c = raw.strip();
                n.idleDelayMs = c.isEmpty() ? -1 : Math.max(0, Math.min(5000, parseIntSafe(c, 0)));
                UiAnimEngine.resetEnterTime("stu:" + activeScreenIdx + ":" + n.id + ":" + n.kind + ":" + n.x + ":" + n.y);
            }
            case "textDelayMs" -> {
                String c = raw.strip();
                n.textDelayMs = c.isEmpty() ? -1 : Math.max(0, Math.min(5000, parseIntSafe(c, 0)));
                UiAnimEngine.resetAllTextAnims();
            }
            case "listDelayMs" -> {
                String c = raw.strip();
                n.listDelayMs = c.isEmpty() ? -1 : Math.max(0, Math.min(5000, parseIntSafe(c, 0)));
                UiAnimEngine.resetAllTextAnims();
            }
            case "animAmp" -> n.animAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(raw.replace("x", "").replace("X", ""), n.animAmp)));
            case "hoverAmp" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.hoverAmp = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(c, 1.0)));
            }
            case "enterAmp" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.enterAmp = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(c, 1.0)));
                UiAnimEngine.resetEnterTime("stu:" + activeScreenIdx + ":" + n.id + ":" + n.kind + ":" + n.x + ":" + n.y);
            }
            case "exitAmp" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.exitAmp = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(c, 1.0)));
            }
            case "idleAmp" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.idleAmp = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(c, 1.0)));
            }
            case "textAmp" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.textAmp = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(c, 1.0)));
                UiAnimEngine.resetAllTextAnims();
            }
            case "listAmp" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.listAmp = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(c, 1.0)));
            }
            case "animSpeed" -> {
                n.animSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(raw.replace("x", "").replace("X", ""), n.animSpeed)));
                UiAnimEngine.resetEnterTime("stu:" + activeScreenIdx + ":" + n.id + ":" + n.kind + ":" + n.x + ":" + n.y);
                UiAnimEngine.resetAllTextAnims();
            }
            case "hoverSpeed" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.hoverSpeed = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(c, 1.0)));
            }
            case "idleSpeed" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.idleSpeed = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(c, 1.0)));
            }
            case "listSpeed" -> {
                String c = raw.replace("x", "").replace("X", "").strip();
                n.listSpeed = c.isEmpty() ? 0f : (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(c, 1.0)));
                UiAnimEngine.resetAllTextAnims();
            }
            case "textSpeed" -> {
                n.textSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(raw.replace("x", "").replace("X", ""), n.textSpeed)));
                UiAnimEngine.resetAllTextAnims();
            }
            case "rw_val", "rw_x", "rw_y", "rw_w", "rw_h", "rw_rad", "rw_scale", "rw_spin" -> {
                RowWidgetNode rw = selectedRowWidget(n);
                if (rw != null) {
                    switch (field) {
                        case "rw_val" -> rw.value = raw;
                        case "rw_x" -> rw.x = parseIntSafe(raw, rw.x);
                        case "rw_y" -> rw.y = parseIntSafe(raw, rw.y);
                        case "rw_w" -> rw.w = Math.max(2, Math.min(1000, parseIntSafe(raw, rw.w)));
                        case "rw_h" -> rw.h = Math.max(2, Math.min(400, parseIntSafe(raw, rw.h)));
                        case "rw_rad" -> rw.radius = Math.max(0, Math.min(24, parseIntSafe(raw, rw.radius)));
                        case "rw_scale" -> rw.scale = (float) Math.max(0.2, Math.min(5.0, parseDoubleSafe(raw, rw.scale)));
                        case "rw_spin" -> rw.spinSpeed = (float) Math.max(-720.0, Math.min(720.0, parseDoubleSafe(raw, rw.spinSpeed)));
                    }
                }
            }
        }
    }

    private static void syncHsbFromArgb(int argb) {
        if (argb == 0) {
            cpAlpha = 1.0f;
            return;
        }
        int a = (argb >>> 24) & 0xFF;
        cpAlpha = (a == 0 ? 255 : a) / 255f;
        float[] hsb = java.awt.Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);
        cpHue = hsb[0];
        cpSat = hsb[1];
        cpBri = hsb[2];
    }

    private static void applyPickerMouse(ScriptDocument doc, GuiNode sel, int mx, int my) {
        int svX = cpX + 8, svY = cpY + 20, svW = 118, svH = 84;
        if (cpDragZone == 1) {
            cpSat = Math.max(0f, Math.min(1f, (mx - svX) / (float) Math.max(1, svW - 1)));
            cpBri = 1.0f - Math.max(0f, Math.min(1f, (my - svY) / (float) Math.max(1, svH - 1)));
        } else if (cpDragZone == 2) {
            cpHue = Math.max(0f, Math.min(1f, (my - svY) / (float) Math.max(1, svH - 1)));
        } else if (cpDragZone == 3) {
            cpAlpha = 1.0f - Math.max(0f, Math.min(1f, (my - svY) / (float) Math.max(1, svH - 1)));
        }
        int rgb = java.awt.Color.HSBtoRGB(cpHue, cpSat, cpBri) & 0x00FFFFFF;
        int alpha = Math.max(0, Math.min(255, Math.round(cpAlpha * 255f)));
        setNodeColorAndSelectedSlot(sel, colorPickerField, (alpha << 24) | rgb);
    }

    private static int readColorFieldVal(GuiNode n, String field) {
        ListRowNode sr = selectedListRow(n);
        CellBoxNode cb = sr == null ? null : sr.boxForTab(rowModalTab);
        return switch (field) {
            case "color" -> n.color;
            case "styleBg" -> n.styleBg;
            case "boxGrad" -> n.boxGrad;
            case "boxBorder" -> n.boxBorder;
            case "barBgColor" -> n.barBgColor;
            case "barColor2" -> n.barColor2;
            case "barBorder" -> n.barBorder;
            case "barTrailColor" -> n.barTrailColor;
            case "knobColor" -> n.knobColor;
            case "trackColor" -> n.trackColor;
            case "focusColor" -> n.focusColor;
            case "listBgColor" -> n.listBgColor;
            case "listBorderColor" -> n.listBorderColor;
            case "animColor" -> n.animColor;
            case "r_rowColor" -> sr != null ? sr.rowColor : 0;
            case "r_rowGrad" -> sr != null ? sr.rowGrad : 0;
            case "r_rowBorder" -> sr != null ? sr.rowBorder : 0;
            case "r_rowAccent" -> sr != null ? sr.rowAccent : 0;
            case "r_rowHover" -> sr != null ? sr.rowHoverColor : 0;
            case "rc_bg" -> cb != null ? cb.bg : 0;
            case "rc_border" -> cb != null ? cb.border : 0;
            case "rc_text" -> cb != null ? cb.textColor : 0;
            case "rw_color" -> {
                RowWidgetNode rw = selectedRowWidget(n);
                yield rw != null ? rw.color : 0;
            }
            case "rw_border" -> {
                RowWidgetNode rw = selectedRowWidget(n);
                yield rw != null ? rw.border : 0;
            }
            default -> n.color;
        };
    }

    private static void setNodeColorAndSelectedSlot(GuiNode n, String field, int col) {
        writeActiveColorSlot(col);
        setNodeColorOnly(n, field, col);
    }

    private static void setNodeColorOnly(GuiNode n, String field, int col) {
        ListRowNode sr = selectedListRow(n);
        CellBoxNode cb = sr == null ? null : sr.boxForTab(rowModalTab);
        switch (field) {
            case "color" -> {
                n.color = col;
                n.colorSet = true;
            }
            case "styleBg" -> {
                n.styleBg = !"box".equals(n.kind) && (col >>> 24) == 0 ? 0x00000001 : col;
                n.styleChanged = true;
            }
            case "boxGrad" -> {
                n.boxGrad = col;
                n.styleChanged = true;
            }
            case "boxBorder" -> {
                n.boxBorder = !"box".equals(n.kind) && (col >>> 24) == 0 ? 0x00000001 : col;
                n.styleChanged = true;
            }
            case "barBgColor" -> n.barBgColor = col;
            case "barColor2" -> n.barColor2 = col;
            case "barBorder" -> n.barBorder = col;
            case "barTrailColor" -> {
                n.barTrailColor = col;
                if ((col >>> 24) > 0) n.barTrail = true;
            }
            case "knobColor" -> n.knobColor = col;
            case "trackColor" -> n.trackColor = col;
            case "focusColor" -> n.focusColor = col;
            case "listBgColor" -> n.listBgColor = col;
            case "listBorderColor" -> n.listBorderColor = col;
            case "animColor" -> n.animColor = col;
            case "r_rowColor" -> {
                if (sr != null) sr.rowColor = col;
            }
            case "r_rowGrad" -> {
                if (sr != null) sr.rowGrad = col;
            }
            case "r_rowBorder" -> {
                if (sr != null) sr.rowBorder = col;
            }
            case "r_rowAccent" -> {
                if (sr != null) sr.rowAccent = col;
            }
            case "r_rowHover" -> {
                if (sr != null) sr.rowHoverColor = col;
            }
            case "rc_bg" -> {
                if (cb != null) {
                    cb.bg = col;
                    if (col != 0) cb.enabled = true;
                }
            }
            case "rc_border" -> {
                if (cb != null) {
                    cb.border = col;
                    if (col != 0) cb.enabled = true;
                }
            }
            case "rc_text" -> {
                if (cb != null) cb.textColor = col;
            }
            case "rw_color" -> {
                RowWidgetNode rw = selectedRowWidget(n);
                if (rw != null) rw.color = col;
            }
            case "rw_border" -> {
                RowWidgetNode rw = selectedRowWidget(n);
                if (rw != null) rw.border = col;
            }
        }
    }

    // =========================================================================
    // 11. ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ UI И ГЕОМЕТРИИ
    // =========================================================================

    private static void layoutDocks(int areaX, int areaY, int areaW, int areaH) {
        if (!paletteDock.placed) {
            paletteDock.x = areaX + 6;
            paletteDock.y = areaY + 6;
            int availLeft = Math.max(180, areaH - 18);
            paletteDock.h = Math.min(258, Math.max(140, (availLeft * 56) / 100));
            paletteDock.placed = true;
        }
        if (!layersDock.placed) {
            layersDock.x = areaX + 6;
            layersDock.y = areaY + paletteDock.h + 12;
            int remH = Math.max(110, areaH - paletteDock.h - 18);
            layersDock.h = Math.min(216, remH);
            layersDock.placed = true;
        }
        if (!inspectorDock.placed) {
            inspectorDock.x = areaX + areaW - inspectorDock.w - 6;
            inspectorDock.y = areaY + 6;
            inspectorDock.h = Math.min(360, Math.max(180, areaH - 12));
            inspectorDock.placed = true;
        }
        clampDock(paletteDock, areaX, areaY, areaW, areaH);
        clampDock(layersDock, areaX, areaY, areaW, areaH);
        clampDock(inspectorDock, areaX, areaY, areaW, areaH);
    }

    private static void clampDock(FloatingDock d, int ax, int ay, int aw, int ah) {
        d.w = Math.max(128, Math.min(d.w, Math.max(140, aw - 8)));
        d.h = Math.min(d.h, Math.max(90, ah - 8));
        int ch = d.currentH();
        d.x = Math.max(ax + 2, Math.min(d.x, ax + aw - Math.min(d.w, 60) - 2));
        d.y = Math.max(ay + 2, Math.min(d.y, ay + ah - ch - 2));
    }

    private static void drawDockFrame(GuiGraphics g, Font font, FloatingDock dock, String title,
                                      int mx, int my, List<HitBtn> hits) {
        drawDockFrame(g, font, dock, title, null, MUTED, mx, my, hits);
    }

    private static void drawDockFrame(GuiGraphics g, Font font, FloatingDock dock, String title,
                                      String rightTag, int rightTagCol, int mx, int my, List<HitBtn> hits) {
        int x = dock.x, y = dock.y, w = dock.w, h = dock.currentH();
        float r = 7.0f;
        NanoVgEngine.nvgDropShadow(g, x, y, w, h, r, 8.0f, 3.0f, 0x88000000);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, r, 0xF5111723, 0xF50B1019, false);
        NanoVgEngine.nvgFillRoundedGradient(g, x + 1, y + 1, w - 2, 19, 6.0f, 0xFF172031, 0xFF121928, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, 0xFF24324A, 0xFF1C273B);
        // Подсветка активных границ ресайза (слева, справа, снизу) + уголок ◢
        boolean overDock = hover(mx, my, x, y, w, h);
        boolean activeResize = dragMode == DragMode.DOCK_RESIZE && draggedDock == dock;
        if ((activeResize && dockResizeLeft) || (overDock && my >= y + 20 && mx <= x + 4)) {
            g.fill(x, y + 20, x + 2, y + h - 4, GOLD);
        }
        if ((activeResize && dockResizeRight) || (overDock && my >= y + 20 && mx >= x + w - 4)) {
            g.fill(x + w - 2, y + 20, x + w, y + h - 4, GOLD);
        }
        if (!dock.collapsed) {
            if ((activeResize && dockResizeBottom) || (overDock && my >= y + h - 5)) {
                g.fill(x + 4, y + h - 2, x + w - 4, y + h, GOLD);
            }
            g.fill(x + w - 5, y + h - 3, x + w - 2, y + h - 2, MUTED);
            g.fill(x + w - 3, y + h - 5, x + w - 2, y + h - 2, MUTED);
            g.fill(x + 2, y + 20, x + w - 2, y + 21, 0xAA233046);
        }

        // Кнопки сворачивания [– / +] и закрытия [×]
        int colX = x + w - 28;
        int clsX = x + w - 14;
        boolean colHot = hover(mx, my, colX, y + 3, 12, 14);
        boolean clsHot = hover(mx, my, clsX, y + 3, 12, 14);
        if (colHot) NanoVgEngine.nvgFillRoundedSolid(g, colX, y + 4, 12, 12, 3f, ROW_HOT);
        if (clsHot) NanoVgEngine.nvgFillRoundedSolid(g, clsX, y + 4, 12, 12, 3f, 0x66E56B6F);
        g.drawString(font, dock.collapsed ? "+" : "–", colX + 3, y + 6, colHot ? GOLD : MUTED, false);
        g.drawString(font, "×", clsX + 3, y + 6, clsHot ? RED : MUTED, false);
        hits.add(new HitBtn(colX, y + 3, 12, 14, "dock_col:" + dock.id,
                tr("Свернуть / развернуть панель", "Collapse / expand panel")));
        hits.add(new HitBtn(clsX, y + 3, 12, 14, "dock_close:" + dock.id,
                tr("Скрыть панель (включается обратно сверху)", "Hide panel")));

        // Опциональный правый мета-тег (например "(6)" или голубой "HP_Bar")
        int titleRightLim = colX - 4;
        if (rightTag != null && !rightTag.isEmpty()) {
            int maxTagW = Math.min(72, Math.max(20, w / 3));
            String trimmedTag = trimWidth(font, rightTag, maxTagW);
            int tw = font.width(trimmedTag);
            int tagX = colX - tw - 5;
            g.drawString(font, trimmedTag, tagX, y + 6, rightTagCol, false);
            titleRightLim = tagX - 4;
        }
        g.drawString(font, trimWidth(font, title, Math.max(30, titleRightLim - (x + 7))), x + 7, y + 6, 0xFFF1F5F9, false);
    }

    private static int addTopBtn(GuiGraphics g, Font font, int mx, int my,
                                 int x, int y, int w, int h, String label, String id, String tip, boolean active) {
        boolean hot = hover(mx, my, x, y, w, h);
        int bg1 = active ? 0xFF223452 : (hot ? 0xFF1D2940 : 0xFF131B2A);
        int bg2 = active ? 0xFF18263D : (hot ? 0xFF152033 : 0xFF0E1420);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 4.0f, bg1, bg2, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 4.0f, 1.0f, active ? GOLD : (hot ? ACCENT : EDGE), active ? 0xCCF0B85B : EDGE);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, active ? GOLD : (hot ? TEXT : MUTED), false);
        if (hot && tip != null) {
            hoverTip = tip;
            hoverTipX = mx + 6;
            hoverTipY = my + 18;
        }
        topHits.add(new HitBtn(x, y, w, h, id, tip));
        return x + w;
    }

    private static void drawActionBtn(GuiGraphics g, Font font, int mx, int my,
                                      int x, int y, int w, int h, String label, String id, String tip, int accentCol) {
        boolean hot = hover(mx, my, x, y, w, h);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 4.0f, hot ? 0xFF215A40 : 0xFF184230, hot ? 0xFF174330 : 0xFF102E22, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 4.0f, 1.0f, accentCol, accentCol);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, accentCol, false);
        if (hot && tip != null) {
            hoverTip = tip;
            hoverTipX = mx - font.width(tip) - 8;
            hoverTipY = my + 18;
        }
        topHits.add(new HitBtn(x, y, w, h, id, tip));
    }

    private static void drawDockBtn(GuiGraphics g, Font font, int mx, int my,
                                    int x, int y, int w, int h, String label, String id, String tip,
                                    boolean active, List<HitBtn> hits) {
        boolean hot = hover(mx, my, x, y, w, h);
        float r = Math.min(3.8f, h * 0.35f);
        int bg1 = active ? 0xFF223554 : (hot ? 0xFF1C283E : 0xFF121927);
        int bg2 = active ? 0xFF192840 : (hot ? 0xFF141E30 : 0xFF0D131F);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, r, bg1, bg2, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, active ? GOLD : (hot ? ACCENT : EDGE), active ? 0xBBF0B85B : EDGE);
        String shown = trimWidth(font, label, w - 4);
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - 8) / 2,
                active ? GOLD : (hot ? TEXT : MUTED), false);
        if (hot && tip != null) {
            hoverTip = tip;
            hoverTipX = mx + 8;
            hoverTipY = my + 16;
        }
        hits.add(new HitBtn(x, y, w, h, id, tip));
    }

    private static DragMode hitResizeHandle(int vmx, int vmy, int bx, int by, int bw, int bh) {
        int r = 4;
        if (Math.abs(vmx - bx) <= r && Math.abs(vmy - by) <= r) return DragMode.NODE_NW;
        if (Math.abs(vmx - (bx + bw)) <= r && Math.abs(vmy - by) <= r) return DragMode.NODE_NE;
        if (Math.abs(vmx - (bx + bw)) <= r && Math.abs(vmy - (by + bh)) <= r) return DragMode.NODE_SE;
        if (Math.abs(vmx - bx) <= r && Math.abs(vmy - (by + bh)) <= r) return DragMode.NODE_SW;
        if (Math.abs(vmx - (bx + bw / 2)) <= r && Math.abs(vmy - by) <= r) return DragMode.NODE_N;
        if (Math.abs(vmx - (bx + bw / 2)) <= r && Math.abs(vmy - (by + bh)) <= r) return DragMode.NODE_S;
        if (Math.abs(vmx - (bx + bw)) <= r && Math.abs(vmy - (by + bh / 2)) <= r) return DragMode.NODE_E;
        if (Math.abs(vmx - bx) <= r && Math.abs(vmy - (by + bh / 2)) <= r) return DragMode.NODE_W;
        return DragMode.NONE;
    }

    private static List<Integer> getSortedDrawOrder(ParsedScreenBlock scr) {
        List<Integer> order = new ArrayList<>(scr.nodes.size());
        for (int i = 0; i < scr.nodes.size(); i++) order.add(i);
        order.sort(Comparator.comparingInt(i -> scr.nodes.get(i).layer));
        return order;
    }

    private static int snap(int val, int step) {
        if (step <= 1) return val;
        return Math.round(val / (float) step) * step;
    }

    private static String expandOptions(String text) {
        if (fileOptions.isEmpty() || !text.contains("{@")) return text;
        Matcher m = OPTION_REF.matcher(text);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            sb.append(text, last, m.start());
            String rep = fileOptions.get(m.group(1).toLowerCase(Locale.ROOT));
            sb.append(rep != null ? rep : m.group());
            last = m.end();
        }
        sb.append(text.substring(last));
        return sb.toString();
    }

    private static int indentOf(String raw) {
        int ind = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ') ind++;
            else if (c == '\t') ind += 4;
            else break;
        }
        return ind;
    }

    private static String leadingWhitespace(String raw) {
        int i = 0;
        while (i < raw.length() && (raw.charAt(i) == ' ' || raw.charAt(i) == '\t')) i++;
        return raw.substring(0, i);
    }

    private static String word(List<Token> t, int i) {
        return i < t.size() && !t.get(i).quoted() ? t.get(i).value().toLowerCase(Locale.ROOT) : "";
    }

    private static boolean isNumericCoordToken(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        String s = raw.strip();
        if (s.startsWith("~")) s = s.substring(1);
        if (s.isEmpty()) return true;
        try {
            Double.parseDouble(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String lookKindLabel(String kind) {
        if (kind == null || kind.isEmpty()) return tr("Выкл", "Off");
        return switch (kind) {
            case "block" -> tr("Блок", "Block");
            case "player" -> tr("Игрок", "Player");
            case "entity" -> tr("Сущн.", "Entity");
            case "npc" -> "NPC";
            case "location" -> tr("Точка", "Point");
            default -> tr("Всё", "Any");
        };
    }

    private static void createLookHudPreset(ScriptDocument doc) {
        ensureSynced(doc);
        ParsedScreenBlock b = createDefaultHud(doc);
        b.title = "inspect_card_" + (screens.size() + 1);
        b.targetClause = "for player";
        b.lookKind = "any";
        b.lookFilter = "";
        b.lookRange = 8.0f;
        b.lookAboveTarget = true;
        b.lookOffsetY = 0.7f;
        b.enterAnim = "slide_fade_up";
        b.exitAnim = "fade_out";
        b.animInMs = 220;
        b.animOutMs = 160;
        b.nodes.clear();

        GuiNode card = new GuiNode();
        card.kind = "box";
        card.id = "card_bg";
        card.x = 0;
        card.y = 0;
        card.w = 152;
        card.h = 44;
        card.anchor = Anchor.CENTER;
        card.layer = 0;
        card.color = 0xE60B1120;
        card.colorSet = true;
        card.boxGrad = 0xE6152238;
        card.boxBorder = 0xFF38BDF8;
        card.boxRadius = 6;
        card.shadow = true;
        card.boxBlur = true;
        card.design = "nanovg";
        card.enterAnim = "elastic_pop";
        card.animInMs = 240;
        b.nodes.add(card);

        GuiNode title = new GuiNode();
        title.kind = "text";
        title.id = "card_title";
        title.text = "&b&l%target_name%";
        title.x = 0;
        title.y = -11;
        title.w = 140;
        title.h = 12;
        title.anchor = Anchor.CENTER;
        title.hAlign = ScreenMeta.ALIGN_CENTER;
        title.layer = 1;
        title.shadow = true;
        title.design = "nanovg";
        title.enterAnim = "fade_in";
        title.textAnim = "typewriter";
        title.textSpeed = 1.6f;
        title.animAfter = "card_bg";
        title.animDelayMs = -100;
        b.nodes.add(title);

        GuiNode sub = new GuiNode();
        sub.kind = "text";
        sub.id = "card_info";
        sub.text = "&7HP: &a%target_hp%&7/%target_max_hp%  &8|  &f%target_distance%m";
        sub.x = 0;
        sub.y = 7;
        sub.w = 140;
        sub.h = 10;
        sub.anchor = Anchor.CENTER;
        sub.hAlign = ScreenMeta.ALIGN_CENTER;
        sub.layer = 1;
        sub.shadow = true;
        sub.design = "nanovg";
        sub.enterAnim = "slide_fade_up";
        sub.animAfter = "card_title:text";
        sub.animDelayMs = -60;
        b.nodes.add(sub);

        screens.add(b);
        activeScreenIdx = screens.size() - 1;
        selectedNodeIdx = 0;
        selectedNodes.clear();
        selectedNodes.add(0);
        elementsScreenExpanded = true;
        dirtyOnCanvas = true;
        UiAnimEngine.replayScope("stu:" + activeScreenIdx);
        applyToDocumentInternal(doc, false);
    }

    private static int parseDurationMsSafe(String raw, int def) {
        if (raw == null) return def;
        String s = raw.replace(",", ".").strip().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return def;
        try {
            if (s.endsWith("ms")) return (int) Math.round(Double.parseDouble(s.substring(0, s.length() - 2).strip()));
            if (s.endsWith("s")) return (int) Math.round(Double.parseDouble(s.substring(0, s.length() - 1).strip()) * 1000.0);
            if (s.endsWith("t")) return (int) Math.round(Double.parseDouble(s.substring(0, s.length() - 1).strip()) * 50.0);
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int parseIntSafe(String raw, int def) {
        if (raw == null) return def;
        try {
            return Integer.parseInt(raw.replace(",", "").strip());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static double parseDoubleSafe(String raw, double def) {
        if (raw == null) return def;
        try {
            double d = Double.parseDouble(raw.replace(",", ".").strip());
            return Double.isFinite(d) ? d : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int parseColorSafe(String raw, int def) {
        if (raw == null) return def;
        String s = raw.strip();
        if (s.startsWith("#")) s = s.substring(1);
        if (!s.matches("[0-9a-fA-F]{6}|[0-9a-fA-F]{8}")) return def;
        long v = Long.parseLong(s, 16);
        if (s.length() == 6) v |= 0xFF000000L;
        return (int) v;
    }

    private static String formatHexColor(int argb, boolean includeAlpha) {
        int a = (argb >>> 24) & 0xFF;
        if (!includeAlpha && (a == 0xFF || a == 0)) {
            return String.format(Locale.ROOT, "#%06X", argb & 0x00FFFFFF);
        }
        return String.format(Locale.ROOT, "#%08X", argb);
    }

    private static String fmtNum(double d) {
        if (Math.abs(d - Math.rint(d)) < 1e-6) {
            return Long.toString(Math.round(d));
        }
        return String.format(Locale.ROOT, "%.2f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static String escapeQuotes(String s) {
        return s == null ? "" : s.replace("\"", "\\\"");
    }

    private static String colorize(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = null;
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < n) {
                char next = Character.toLowerCase(s.charAt(i + 1));
                if ((next >= '0' && next <= '9') || (next >= 'a' && next <= 'f')
                        || (next >= 'k' && next <= 'o') || next == 'r') {
                    if (sb == null) {
                        sb = new StringBuilder(n);
                        sb.append(s, 0, i);
                    }
                    sb.append('\u00a7').append(next);
                    i++;
                    continue;
                }
            }
            if (sb != null) sb.append(c);
        }
        return sb == null ? s : sb.toString();
    }

    private static String trimWidth(Font font, String text, int maxW) {
        if (text == null) return "";
        if (font.width(text) <= maxW) return text;
        return font.plainSubstrByWidth(text, Math.max(6, maxW - 6)) + "…";
    }

    private static boolean hover(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    private static String cycleAnim(List<String> list, String current, boolean prev) {
        if (list.isEmpty()) return "";
        String cur = (current == null || current.isEmpty()) ? "none" : current;
        int idx = list.indexOf(cur);
        if (idx < 0) idx = 0;
        int nextIdx = prev ? (idx - 1 + list.size()) % list.size() : (idx + 1) % list.size();
        String next = list.get(nextIdx);
        return "none".equals(next) ? "" : next;
    }

    private static void border(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
