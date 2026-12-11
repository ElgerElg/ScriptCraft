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
    private static final int BG_DARK = 0xFF0A0E15;
    private static final int PANEL_BG = 0xF4131A26;
    private static final int PANEL_HDR = 0xF8182130;
    private static final int ROW_BG = 0xFF1B2434;
    private static final int ROW_HOT = 0xFF263349;
    private static final int ROW_SEL = 0xFF233856;
    private static final int EDGE = 0xFF2B364A;
    private static final int EDGE_HOT = 0xFF4A6084;
    private static final int GOLD = 0xFFF0B85B;
    private static final int ACCENT = 0xFF58A6FF;
    private static final int GREEN = 0xFF4CC38A;
    private static final int RED = 0xFFE56B6F;
    private static final int TEXT = 0xFFE8EDF5;
    private static final int MUTED = 0xFF8A96AA;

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
    private static final List<HitBtn> rowModalHits = new ArrayList<>();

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
        public float animAmp = 1.0f;
        public float hoverAmp = 0f;
        public float enterAmp = 0f;
        public float exitAmp = 0f;
        public float idleAmp = 0f;
        public String animEase = "";

        // Box / Style properties
        public int styleBg = 0;
        public boolean styleChanged = false;
        public int boxGrad = 0;
        public int boxBorder = 0;
        public int boxBorderW = 1;
        public int boxRadius = 0;
        public boolean boxHoriz = false;
        public boolean boxBlur = false;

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
        public int marqueeSpeed = 0;

        // Input / Slider / Toggle
        public String inputValue = "";
        public String placeholder = "";
        public int maxLength = 64;
        public double sliderMin = 0;
        public double sliderMax = 100;
        public double sliderVal = 50;
        public double sliderStep = 1;
        public boolean toggleChecked = false;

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

        // Actions & meta
        public String runAction = ""; // "", "close", "/cmd", "Func(player)"
        public boolean isFunctionCall = false;
        public String hoverSound = "";
        public double hoverVolume = 0.45;
        public double hoverPitch = 1.0;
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
            c.animAmp = animAmp;
            c.hoverAmp = hoverAmp;
            c.enterAmp = enterAmp;
            c.exitAmp = exitAmp;
            c.idleAmp = idleAmp;
            c.animEase = animEase;
            c.styleBg = styleBg;
            c.styleChanged = styleChanged;
            c.boxGrad = boxGrad;
            c.boxBorder = boxBorder;
            c.boxBorderW = boxBorderW;
            c.boxRadius = boxRadius;
            c.boxHoriz = boxHoriz;
            c.boxBlur = boxBlur;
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
            c.marqueeSpeed = marqueeSpeed;
            c.inputValue = inputValue;
            c.placeholder = placeholder;
            c.maxLength = maxLength;
            c.sliderMin = sliderMin;
            c.sliderMax = sliderMax;
            c.sliderVal = sliderVal;
            c.sliderStep = sliderStep;
            c.toggleChecked = toggleChecked;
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
        // Общие анимации всего экрана целиком (появление / цикл / закрытие)
        public String enterAnim = "";
        public String idleAnim = "";
        public String exitAnim = "";
        public int animInMs = 320;
        public int animOutMs = 260;
        public float animAmp = 1.0f;
        public String animEase = "";
        public String vanillaReplace = ""; // "", "pause", "chat", "inventory", "tab"
        public String contextName = ""; // например "function TdOpenMenu" или "command /menu"
        public int headerLine = -1;     // 0-based индекс строки "open screen ...:" (-1 для нового экрана)
        public int bodyStartLine = -1;  // 0-based первая строка тела
        public int bodyEndLine = -1;    // 0-based индекс строки после тела (exclusive)
        public String headerIndent = "\t";
        public String bodyIndent = "\t\t";
        public final List<GuiNode> nodes = new ArrayList<>();

        public String displayName(int index, int total) {
            String kindTag = isWorldScreen ? "3D " : (isHud ? "HUD " : "");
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

        FloatingDock(String id, int w, int h) {
            this.id = id;
            this.w = w;
            this.h = h;
        }

        int currentH() {
            return collapsed ? 18 : h;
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
        final int nodeIndex;
        final int eyeX, lockX, upX, downX;

        LayerRowHit(int x, int y, int w, int h, int nodeIndex, int eyeX, int lockX, int upX, int downX) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.nodeIndex = nodeIndex;
            this.eyeX = eyeX;
            this.lockX = lockX;
            this.upX = upX;
            this.downX = downX;
        }
    }

    private enum DragMode {
        NONE,
        DOCK_MOVE,
        DOCK_RESIZE,
        LAYERS_HSCROLL,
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

    // Три плавающие панели
    private static final FloatingDock paletteDock = new FloatingDock("palette", 150, 242);
    private static final FloatingDock layersDock = new FloatingDock("layers", 184, 186);
    private static final FloatingDock inspectorDock = new FloatingDock("inspector", 204, 344);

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
            if (s.startsWith("#") || !s.endsWith(":")) continue;
            String lower = s.toLowerCase(Locale.ROOT);
            if (lower.startsWith("open screen ") || lower.startsWith("create hud ")
                    || lower.startsWith("create world screen ") || lower.startsWith("create 3d screen ")) {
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
        focusedField = null;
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
        focusedField = null;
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
            if (expandedHeader.endsWith(":") && (lower.startsWith("open screen ") || lower.startsWith("create hud ") || isWorldHdr)) {
                boolean isHud = lower.startsWith("create hud ");
                String withoutColon = expandedHeader.substring(0, expandedHeader.length() - 1).strip();
                try {
                    List<Token> tokens = Tokenizer.tokenize(withoutColon);
                    int titleTokIdx = isWorldHdr ? 3 : 2;
                    if (tokens.size() > titleTokIdx && tokens.get(titleTokIdx).quoted()) {
                        ParsedScreenBlock block = new ParsedScreenBlock();
                        block.isHud = isHud;
                        block.isWorldScreen = isWorldHdr;
                        block.title = tokens.get(titleTokIdx).value();
                        block.contextName = currentTopContext;
                        String ctxLow = currentTopContext == null ? "" : currentTopContext.toLowerCase(Locale.ROOT).strip();
                        if (ctxLow.startsWith("on open ")) {
                            String mNorm = com.scriptcraft.script.runtime.MenuNames.normalize(ctxLow.substring(8));
                            if (mNorm.equals("pause") || mNorm.equals("chat") || mNorm.equals("inventory") || mNorm.equals("tab")) {
                                block.vanillaReplace = mNorm;
                            }
                        } else if (ctxLow.equals("on tab open") || ctxLow.equals("on tab list open")) {
                            block.vanillaReplace = "tab";
                        }
                        block.headerLine = lineIdx;
                        block.headerIndent = leadingWhitespace(raw);
                        block.bodyIndent = block.headerIndent + (doc.usesSpacesIndent() ? "    " : "\t");
                        parseScreenHeaderOptions(block, tokens, titleTokIdx + 1, withoutColon);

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
                } else if (mode == 1) {
                    posSb.append(' ').append(rawTok);
                } else if (mode == 2) {
                    rotSb.append(' ').append(rawTok);
                }
            }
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

    /** Создаёт готовый шаблон замены ванильного экрана или TAB-листа и переключается на него. */
    private static void createVanillaReplacementPreset(ScriptDocument doc, String kind) {
        ParsedScreenBlock b = new ParsedScreenBlock();
        b.vanillaReplace = kind;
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
        } else {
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
        }

        screens.add(b);
        activeScreenIdx = screens.size() - 1;
        selectedNodeIdx = -1;
        dirtyOnCanvas = true;
        ClientToasts.push(tr("&aСоздан шаблон замены &e" + kind + "&a! Нажмите «Применить» для вставки в скрипт",
                "&aCreated &e" + kind + "&a replacement preset! Click Apply to insert into script"));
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
                case "bar", "progress" -> {
                    n.kind = "bar";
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
                            n.boxGrad = parseColorSafe(t.get(idx + 1).value(), 0);
                            n.styleChanged = true;
                        }
                        idx += 2;
                    }
                    case "border", "outline" -> {
                        if (idx + 1 < t.size()) {
                            String bRaw = word(t, idx + 1);
                            if ("list".equals(n.kind)) {
                                n.listBorderColor = bRaw.equals("none") ? 0 : parseColorSafe(t.get(idx + 1).value(), ListElement.DEFAULT_BORDER);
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
                            n.boxBorderW = Math.max(0, Math.min(16, parseIntSafe(t.get(idx + 1).value(), 1)));
                            n.styleChanged = true;
                        }
                        idx += 2;
                    }
                    case "radius", "round" -> {
                        if (idx + 1 < t.size()) {
                            n.boxRadius = Math.max(0, Math.min(32, parseIntSafe(t.get(idx + 1).value(), 0)));
                            n.styleChanged = true;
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
                    case "smooth" -> {
                        n.barSmooth = true;
                        idx++;
                    }
                    case "trail", "damage_trail", "damage-trail" -> {
                        n.barTrail = true;
                        idx++;
                    }
                    case "radial", "ring" -> {
                        n.barDir = opt.equals("ring") ? BarDirection.RING : BarDirection.RADIAL;
                        idx++;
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
                        if ("list".equals(n.kind) && idx + 1 < t.size()) {
                            String raw = t.get(idx + 1).value();
                            if (raw.startsWith("{") && raw.endsWith("}")) raw = raw.substring(1, raw.length() - 1);
                            n.listFrom = raw;
                        } else if (idx + 1 < t.size()) {
                            n.sliderMin = parseDoubleSafe(t.get(idx + 1).value(), 0);
                        }
                        idx += 2;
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
                                if (opt.equals("value")) n.barValue = v;
                                else n.barMax = v;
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
                            n.animDelayMs = Math.max(0, Math.min(5000, parseIntSafe(t.get(idx + 1).value(), 0)));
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
                    case "anim_ease", "anim-ease", "easing" -> {
                        if (idx + 1 < t.size()) {
                            String v = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.animEase = UiAnimEngine.normalizeEase(v);
                        }
                        idx += 2;
                    }
                    case "design", "style" -> {
                        if (idx + 1 < t.size()) {
                            String d = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                            n.design = "nanovg".equals(d) ? "nanovg" : "vanilla";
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
                    case "text" -> {
                        if (idx + 1 < t.size()) n.text = t.get(idx + 1).value();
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
                            if ("entity".equals(n.kind) || "player".equals(n.kind)) n.entYaw = rv;
                            else n.rotation = rv;
                        }
                        idx += 2;
                    }
                    case "pitch" -> {
                        if (idx + 1 < t.size()) n.entPitch = parseDoubleSafe(t.get(idx + 1).value(), 0.0);
                        idx += 2;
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
                        if (idx + 1 < t.size()) {
                            n.entGlow = t.get(idx + 1).value();
                            n.kind = "player";
                        }
                        idx += 2;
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
                        if (idx + 1 < t.size()) n.fps = Math.max(1, parseIntSafe(t.get(idx + 1).value(), 8));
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
                    case "keep", "stay" -> {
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
            hdr.append(animSb).append(':');
            out.add(hdr.toString());
        } else {
            String verb = block.isHud ? "create hud" : "open screen";
            String target = block.targetClause == null || block.targetClause.isBlank()
                    ? "" : " " + block.targetClause.strip();
            String dimSuffix = (!block.isHud && !block.dimBackground) ? " no dim" : "";
            out.add(hInd + verb + " \"" + escapeQuotes(block.title) + "\"" + target + dimSuffix + animSb + ":");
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
                sb.append("box at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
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
                appendStyleOptions(sb, n);
            }
            case "image" -> {
                sb.append("image \"").append(escapeQuotes(n.text)).append("\"");
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                if (n.texW > 0 && n.texH > 0) {
                    sb.append(" texture ").append(n.texW).append('x').append(n.texH);
                }
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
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
                sb.append(" value ").append(n.barValue.isEmpty() ? "0" : n.barValue);
                if (!n.barMax.isEmpty()) sb.append(" max ").append(n.barMax);
                if (n.barDir != BarDirection.LEFT_TO_RIGHT) {
                    sb.append(" direction ").append(n.barDir.name().toLowerCase(Locale.ROOT));
                }
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                sb.append(" color ").append(formatHexColor(n.color, false));
                if (!n.barFillTex.isEmpty()) sb.append(" fill \"").append(escapeQuotes(n.barFillTex)).append("\"");
                if (!n.barBgTex.isEmpty()) sb.append(" background \"").append(escapeQuotes(n.barBgTex)).append("\"");
                else if (n.barBgColor == 0) sb.append(" background none");
                else if (n.barBgColor != 0x80000000) sb.append(" background ").append(formatHexColor(n.barBgColor, true));
                if (!n.text.isEmpty()) sb.append(" text \"").append(escapeQuotes(n.text)).append("\"");
                if (n.shadow) sb.append(" shadow");
                if (n.barSmooth) sb.append(" smooth");
                if (n.barTrail) sb.append(" trail");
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
                appendStyleOptions(sb, n);
            }
            case "toggle" -> {
                sb.append("toggle \"").append(escapeQuotes(n.text)).append("\"");
                if (n.toggleChecked) sb.append(" checked");
                sb.append(" at ").append(n.x).append(' ').append(n.y);
                sb.append(" size ").append(Math.max(1, n.w)).append('x').append(Math.max(1, n.h));
                sb.append(" anchor ").append(n.anchor.name().toLowerCase(Locale.ROOT));
                if (n.colorSet && n.color != 0xFFFFFFFF) sb.append(" color ").append(formatHexColor(n.color, false));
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
        }

        if (!"entity".equals(n.kind) && !"player".equals(n.kind) && !"list".equals(n.kind)) {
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
        if (n.layer != 0 || "box".equals(n.kind) || "image".equals(n.kind) || "text".equals(n.kind)
                || "entity".equals(n.kind) || "player".equals(n.kind)) {
            sb.append(" layer ").append(n.layer);
        }
        if (!n.id.isEmpty() && !"bar".equals(n.kind) && !"input".equals(n.kind)) {
            sb.append(" id ").append(n.id);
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
        if (n.animDelayMs > 0) sb.append(" anim_delay ").append(n.animDelayMs);
        if (Math.abs(n.animAmp - 1.0f) >= 0.01f) sb.append(" anim_amp ").append(String.format(Locale.ROOT, "%.2f", n.animAmp));
        if (n.hoverAmp > 0.01f) sb.append(" hover_amp ").append(String.format(Locale.ROOT, "%.2f", n.hoverAmp));
        if (n.enterAmp > 0.01f) sb.append(" enter_amp ").append(String.format(Locale.ROOT, "%.2f", n.enterAmp));
        if (n.exitAmp > 0.01f) sb.append(" exit_amp ").append(String.format(Locale.ROOT, "%.2f", n.exitAmp));
        if (n.idleAmp > 0.01f) sb.append(" idle_amp ").append(String.format(Locale.ROOT, "%.2f", n.idleAmp));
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
                    String wrapHdr = "on open " + vr + ":";
                    String extraClose = "tab".equals(vr)
                            ? "\n\non close tab:\n" + ind + "remove hud \"" + block.title + "\" for player"
                            : "";
                    String cmdWrap = prefix + wrapHdr + "\n" + ind + "cancel event\n" + joined + extraClose + "\n";
                    int startLine = doc.lines.size() + (prefix.isEmpty() ? 0 : 1) + 1;
                    doc.insert(cmdWrap);
                    block.headerLine = startLine;
                    block.bodyStartLine = startLine + 1;
                    block.bodyEndLine = startLine + generated.size();
                    block.contextName = "on open " + vr;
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
        if (!"box".equals(n.kind) && (n.styleChanged || n.styleBg != 0 || n.boxGrad != 0 || n.boxBorder != 0
                || n.boxRadius > 0 || n.boxBlur || (n.shadow && !"text".equals(n.kind) && !"bar".equals(n.kind)))) {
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
        if (n.animDelayMs > 0) {
            if (!extra.isEmpty()) extra.append(';');
            extra.append("ad=").append(n.animDelayMs);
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
            case "text" -> new TextElement(layout, colorize(n.text), n.shadow, packed);
            case "button" -> new ButtonElement(layout, colorize(n.text), packed);
            case "image" -> new ImageElement(layout, n.text, n.texW, n.texH, packed);
            case "bar" -> new BarElement(layout, ScreenMeta.packBarId(n.id, false, colorize(n.tooltip), extra.toString()),
                    previewBarNum(n.barValue, "75"), previewBarNum(n.barMax, "100"), n.barDir,
                    n.barBgColor, n.barFillTex, n.barBgTex, n.texW, n.texH, colorize(n.text), n.shadow);
            case "slot" -> new SlotElement(layout, n.slotContent,
                    n.slotContent == SlotElement.Content.TEXT ? colorize(n.text) : n.text,
                    n.slotCount, n.slotFrame, packed);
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

    private static String previewBarNum(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        if (raw.startsWith("{") || raw.startsWith("%")) return fallback;
        return raw;
    }

    /** Вычисляет реальный прямоугольник элемента на виртуальном экране virtualW × virtualH. */
    private static int[] nodeBounds(Font font, GuiNode n, int sw, int sh) {
        int ew = n.w;
        int eh = n.h;
        if ("text".equals(n.kind)) {
            String s = colorize(n.text);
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
                for (int idx : drawOrder) {
                    GuiNode node = scr.nodes.get(idx);
                    if (!node.editorVisible) continue;
                    if (node.scriptHidden && !showScriptHidden && idx != selectedNodeIdx) continue;
                    if (layerFilter != null && node.layer != layerFilter && idx != selectedNodeIdx) continue;

                    ScreenElement el = toPreviewElement(node);
                    g.pose().pushPose();
                    g.pose().translate(0f, 0f, z);
                    renderPreviewElement(g, font, node, el, virtualW, virtualH, vmx, vmy);
                    g.flush();
                    g.pose().popPose();
                    float zStep = ElementRenderer.drawsItem(el) ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP;
                    z = Math.min(z + zStep, ElementRenderer.MAX_Z);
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

    private static void renderPreviewElement(GuiGraphics g, Font font, GuiNode n, ScreenElement el,
                                             int sw, int sh, int vmx, int vmy) {
        int[] nb = nodeBounds(font, n, sw, sh);
        boolean elHot = vmx >= nb[0] && vmy >= nb[1] && vmx < nb[0] + nb[2] && vmy < nb[1] + nb[3];
        String aKey = "stu:" + activeScreenIdx + ":" + n.id + ":" + n.kind + ":" + n.x + ":" + n.y;
        boolean testExiting = aKey.equals(animExitTestKey) && !n.exitAnim.isEmpty()
                && (System.currentTimeMillis() - animExitTestStartMs) < (long) animExitTestDurMs + 220L;
        boolean hasUiAnim = !n.hoverAnim.isEmpty() || !n.enterAnim.isEmpty() || !n.idleAnim.isEmpty() || testExiting;
        long nowMs = System.currentTimeMillis();
        long nowNs = System.nanoTime();
        UiAnimEngine.Transform anim = UiAnimEngine.Transform.IDENTITY;
        boolean pushedAnim = false;
        boolean changedAlpha = false;
        if (hasUiAnim) {
            long exitEl = testExiting ? Math.min(animExitTestDurMs, Math.max(0L, nowMs - animExitTestStartMs)) : 0L;
            anim = UiAnimEngine.compute(aKey, n.hoverAnim, n.enterAnim, n.exitAnim, n.idleAnim,
                    elHot, testExiting, exitEl, n.animInMs, n.animOutMs, n.animHoverMs, n.animDelayMs, n.animAmp, n.animEase,
                    n.hoverAmp, n.enterAmp, n.exitAmp, n.idleAmp,
                    nowMs, nowNs);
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
        }
        if (el instanceof ButtonElement btn) {
            int[] b = nodeBounds(font, n, sw, sh);
            int bx = b[0], by = b[1], bw = b[2], bh = b[3];
            boolean hot = vmx >= bx && vmy >= by && vmx < bx + bw && vmy < by + bh;
            ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(el);
            boolean nanoBtn = ScreenMeta.isNanoVg(el);
            if (nanoBtn) {
                NanoVgEngine.drawNanoButton(g, bx, by, bw, bh, n.color, bs, hot, n.scriptDisabled);
            } else if (bs != null) {
                ElementRenderer.renderBoxStyle(g, bs, bx, by, bw, bh, 0xFF3B4252, hot);
            } else {
                g.fill(bx, by, bx + bw, by + bh, 0xFF000000);
                g.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, hot ? 0xFF5A6578 : 0xFF49505C);
                g.fill(bx + 1, by + 1, bx + bw - 2, by + 2, hot ? 0xFF8B9BB4 : 0xFF6E7785);
                g.fill(bx + 1, by + bh - 2, bx + bw - 1, by + bh - 1, 0xFF2B3038);
            }
            int txtCol = (n.color == 0xFFFFFFFF || n.color == 0) ? 0xFFFFFFFF : (0xFF000000 | (n.color & 0x00FFFFFF));
            if (nanoBtn && bs == null && n.color != 0 && n.color != 0xFFFFFFFF) txtCol = 0xFFFFFFFF;
            if (n.scriptDisabled) txtCol = 0xFFA0A0A0;
            byte ha = n.hAlign == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : n.hAlign;
            byte va = n.vAlign == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : n.vAlign;
            UiAnimEngine.drawAnimatedAlignedText(g, font, n.font, n.fontSize, btn.label(), bx + 4, by, Math.max(4, bw - 8), bh,
                    ha, va, n.wrapWidth, txtCol, true, aKey + ":btn", n.textAnim, n.textSpeed, n.textLoop, nowMs);
        } else if (el instanceof InputElement in) {
            int[] b = nodeBounds(font, n, sw, sh);
            int bx = b[0], by = b[1], bw = b[2], bh = b[3];
            ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(el);
            if (ScreenMeta.isNanoVg(el)) {
                NanoVgEngine.drawNanoInput(g, bx, by, bw, bh, n.color, bs, false);
            } else if (bs != null) {
                ElementRenderer.renderBoxStyle(g, bs, bx, by, bw, bh, 0xCC111827, false);
            } else {
                g.fill(bx, by, bx + bw, by + bh, 0xFF000000);
                border(g, bx, by, bw, bh, 0xFFA0A0A0);
            }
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
            double range = sl.max() - sl.min();
            double norm = range > 0 ? Math.max(0.0, Math.min(1.0, (sl.value() - sl.min()) / range)) : 0.5;
            int accent = (n.color == 0xFFFFFFFF || n.color == 0) ? 0xFF3B82F6 : n.color;
            ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(el);
            boolean nanoSl = ScreenMeta.isNanoVg(el);
            if (nanoSl) {
                NanoVgEngine.drawNanoSlider(g, bx, by, bw, bh, norm, accent, bs, hot);
            } else if (bs != null) {
                ElementRenderer.renderBoxStyle(g, bs, bx, by, bw, bh, 0xCC1E1E24, hot);
                int fillW = (int) Math.round((bw - 2) * norm);
                if (fillW > 0) g.fill(bx + 1, by + 1, bx + 1 + fillW, by + bh - 1, (accent & 0x00FFFFFF) | 0x99000000);
                int knobX = bx + 1 + (int) Math.round((bw - 8) * norm);
                g.fill(knobX, by + 1, knobX + 6, by + bh - 1, 0xFFE2E8F0);
            } else {
                g.fill(bx, by, bx + bw, by + bh, 0xCC1E1E24);
                border(g, bx, by, bw, bh, 0xFF45475A);
                int fillW = (int) Math.round((bw - 2) * norm);
                if (fillW > 0) g.fill(bx + 1, by + 1, bx + 1 + fillW, by + bh - 1, (accent & 0x00FFFFFF) | 0x99000000);
                int knobX = bx + 1 + (int) Math.round((bw - 8) * norm);
                g.fill(knobX, by + 1, knobX + 6, by + bh - 1, 0xFFE2E8F0);
            }
            String txt = sl.label().isEmpty() ? fmtNum(sl.value()) : (sl.label() + ": " + fmtNum(sl.value()));
            byte ha = n.hAlign == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : n.hAlign;
            byte va = n.vAlign == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : n.vAlign;
            int textH = nanoSl && bh > 14 ? Math.max(8, bh - 6) : bh;
            UiAnimEngine.drawAnimatedAlignedText(g, font, n.font, n.fontSize, txt, bx + 4, by, Math.max(4, bw - 8), textH,
                    ha, va, n.wrapWidth, 0xFFFFFFFF, true, aKey + ":sl", n.textAnim, n.textSpeed, n.textLoop, nowMs);
        } else if (el instanceof ToggleElement tg) {
            int[] b = nodeBounds(font, n, sw, sh);
            int bx = b[0], by = b[1], bw = b[2], bh = b[3];
            boolean hot = vmx >= bx && vmy >= by && vmx < bx + bw && vmy < by + bh;
            boolean on = tg.value();
            int onColor = (n.color == 0xFFFFFFFF || n.color == 0) ? 0xFF22C55E : n.color;
            ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(el);
            boolean nanoTg = ScreenMeta.isNanoVg(el);
            if (nanoTg) {
                NanoVgEngine.drawNanoToggleCard(g, bx, by, bw, bh, on, onColor, bs, hot);
            } else if (bs != null) {
                ElementRenderer.renderBoxStyle(g, bs, bx, by, bw, bh, 0xB0181920, hot);
            } else {
                g.fill(bx, by, bx + bw, by + bh, 0xB0181920);
                border(g, bx, by, bw, bh, 0xFF45475A);
            }
            int swW = 24;
            int swX = bx + 5;
            if (nanoTg) {
                NanoVgEngine.drawNanoToggle(g, swX, by, bh, on, onColor, hot);
            } else {
                int swH = Math.min(12, bh - 4);
                int swY = by + (bh - swH) / 2;
                g.fill(swX, swY, swX + swW, swY + swH, on ? onColor : 0xFF52525B);
                int knob = swH - 2;
                int kx = on ? (swX + swW - knob - 1) : (swX + 1);
                g.fill(kx, swY + 1, kx + knob, swY + 1 + knob, 0xFFFFFFFF);
            }
            String lbl = tg.label().isEmpty() ? (on ? "ON" : "OFF") : tg.label();
            byte ha = n.hAlign == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : n.hAlign;
            byte va = n.vAlign == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : n.vAlign;
            int tx = swX + swW + 6;
            UiAnimEngine.drawAnimatedAlignedText(g, font, n.font, n.fontSize, lbl, tx, by, Math.max(8, bx + bw - tx - 4), bh,
                    ha, va, n.wrapWidth, on ? 0xFFFFFFFF : 0xFFB4B4C2, true, aKey + ":tg", n.textAnim, n.textSpeed, n.textLoop, nowMs);
        } else {
            ElementRenderer.render(g, font, el, sw, sh, vmx, vmy, 0);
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

        int cx = x + 6;
        int by = y + 3;
        ParsedScreenBlock scr = activeScreen();

        // Переключатель экранов: ◀ [Экран 1/N: "Title" ▾] ▶ [+ Экран]
        cx = addTopBtn(g, font, mx, my, cx, by, 15, 16, "◀", "scr:prev",
                tr("Предыдущий экран в скрипте", "Previous screen in script"), false) + 2;
        String scrTitle = scr == null ? tr("Нет экранов", "No screens")
                : trimWidth(font, scr.displayName(activeScreenIdx, screens.size()) + " ▾", Math.min(210, Math.max(100, w / 4)));
        int dropW = font.width(scrTitle) + 12;
        cx = addTopBtn(g, font, mx, my, cx, by, dropW, 16, scrTitle, "scr:drop",
                tr("Выбрать блок open screen / create hud в этом скрипте", "Select open screen / create hud block in script"),
                screenDropdownOpen) + 2;
        cx = addTopBtn(g, font, mx, my, cx, by, 15, 16, "▶", "scr:next",
                tr("Следующий экран в скрипте", "Next screen in script"), false) + 3;
        cx = addTopBtn(g, font, mx, my, cx, by, font.width("+ GUI") + 8, 16, "+ GUI", "scr:new",
                tr("Создать новый интерактивный экран (open screen)", "Create new open screen block"), false) + 2;
        cx = addTopBtn(g, font, mx, my, cx, by, font.width("+ HUD") + 8, 16, "+ HUD", "scr:new_hud",
                tr("Создать новый игровой оверлей (create hud)", "Create new HUD overlay block"), false) + 2;
        cx = addTopBtn(g, font, mx, my, cx, by, font.width("+ 3D") + 8, 16, "+ 3D", "scr:new_world",
                tr("Создать новый мировой 3D-экран (create world screen)", "Create new 3D world screen block"), false) + 6;

        g.fill(cx, y + 4, cx + 1, y + TOP_BAR_H - 4, EDGE);
        cx += 6;

        // Сетка, привязка, скрытые элементы, масштаб
        String gridLbl = (gridSize == 0 ? tr("Сетка: ВЫКЛ", "Grid: OFF") : tr("Сетка: ", "Grid: ") + gridSize + "px");
        cx = addTopBtn(g, font, mx, my, cx, by, font.width(gridLbl) + 10, 16, gridLbl, "opt:grid",
                tr("Шаг сетки (Выкл / 2 / 4 / 8 / 16 px)", "Cycle grid size"), gridSize > 0) + 3;

        String snapLbl = tr("Привязка", "Snap");
        cx = addTopBtn(g, font, mx, my, cx, by, font.width(snapLbl) + 10, 16, snapLbl, "opt:snap",
                tr("Привязка координат и размеров к сетке", "Snap position & size to grid"), snapToGrid) + 3;

        String hidLbl = tr("Hidden", "Hidden");
        cx = addTopBtn(g, font, mx, my, cx, by, font.width(hidLbl) + 10, 16, hidLbl, "opt:hidden",
                tr("Показывать элементы со свойством hidden из скрипта", "Show script elements marked hidden"), showScriptHidden) + 3;

        cx = addTopBtn(g, font, mx, my, cx, by, 26, 16, "1:1", "opt:reset_zoom",
                tr("Сбросить масштаб и центрировать холст", "Reset zoom & center canvas"), false) + 6;

        g.fill(cx, y + 4, cx + 1, y + TOP_BAR_H - 4, EDGE);
        cx += 6;

        // Кнопки показа/скрытия плавающих панелей
        cx = addTopBtn(g, font, mx, my, cx, by, font.width(tr("Элементы", "Elements")) + 10, 16,
                tr("Элементы", "Elements"), "dock:palette",
                tr("Показать / скрыть панель элементов", "Toggle Elements panel"),
                paletteDock.open && !allPanelsHiddenTab) + 3;
        cx = addTopBtn(g, font, mx, my, cx, by, font.width(tr("Слои", "Layers")) + 10, 16,
                tr("Слои", "Layers"), "dock:layers",
                tr("Показать / скрыть панель слоёв", "Toggle Layers panel"),
                layersDock.open && !allPanelsHiddenTab) + 3;
        cx = addTopBtn(g, font, mx, my, cx, by, font.width(tr("Инспектор", "Inspector")) + 10, 16,
                tr("Инспектор", "Inspector"), "dock:inspector",
                tr("Показать / скрыть инспектор свойств", "Toggle Property Inspector panel"),
                inspectorDock.open && !allPanelsHiddenTab) + 4;

        // Кнопки справа: [</> К коду] [⎘ Копия] [✔ В скрипт]
        int rx = x + w - 6;
        String applyLbl = tr("✔ В скрипт", "✔ Apply") + (dirtyOnCanvas ? "*" : "");
        int applyW = font.width(applyLbl) + 12;
        rx -= applyW;
        drawActionBtn(g, font, mx, my, rx, by, applyW, 16, applyLbl, "act:apply",
                tr("Записать изменения этого экрана обратно в скрипт", "Write this screen back into the script"), GREEN);

        String copyLbl = tr("⎘ Код", "⎘ Copy");
        int copyW = font.width(copyLbl) + 10;
        rx -= copyW + 3;
        if (rx > cx + 20) {
            addTopBtn(g, font, mx, my, rx, by, copyW, 16, copyLbl, "act:copy",
                    tr("Скопировать сгенерированный блок open screen в буфер обмена", "Copy generated open screen block"), false);
        }

        String jumpLbl = "</>";
        int jumpW = font.width(jumpLbl) + 10;
        rx -= jumpW + 3;
        if (rx > cx + 4) {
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
    // 6. ПАНЕЛЬ 1: ПАЛИТРА ЭЛЕМЕНТОВ (+ Box, + Text, + Button, + Image, ...)
    // =========================================================================

    private static void renderPaletteDock(GuiGraphics g, Font font, int mx, int my) {
        int x = paletteDock.x, y = paletteDock.y, w = paletteDock.w, h = paletteDock.currentH();
        drawDockFrame(g, font, paletteDock, tr("❖ Элементы", "❖ Elements"), mx, my, paletteHits);
        if (paletteDock.collapsed) return;

        ParsedScreenBlock scr = activeScreen();
        int ix = x + 6;
        int iw = w - 12;
        int cy = y + 22;

        // ID экрана / HUD / 3D, тип блока (GUI / HUD / 3D) и цель
        if (scr != null) {
            int mThird = (iw - 6) / 3;
            drawDockBtn(g, font, mx, my, ix, cy, mThird, 13, "GUI", "scr:mode_gui",
                    tr("Режим интерактивного окна: open screen \"id\" to player:", "Interactive window mode: open screen"),
                    !scr.isHud && !scr.isWorldScreen, paletteHits);
            drawDockBtn(g, font, mx, my, ix + mThird + 3, cy, mThird, 13, "HUD", "scr:mode_hud",
                    tr("Режим игрового оверлея: create hud \"id\" for player:", "In-game HUD overlay mode: create hud"),
                    scr.isHud && !scr.isWorldScreen, paletteHits);
            drawDockBtn(g, font, mx, my, ix + (mThird + 3) * 2, cy, iw - (mThird + 3) * 2, 13, "3D", "scr:mode_world",
                    tr("Режим мирового 3D-экрана в пространстве: create world screen \"id\" at ...:", "In-world 3D screen mode: create world screen"),
                    scr.isWorldScreen, paletteHits);
            cy += 16;
            g.drawString(font, scr.isWorldScreen ? "3D ID:" : (scr.isHud ? "HUD ID:" : tr("ID экр.:", "Scr ID:")), ix, cy + 3, MUTED, false);
            cy = drawField(g, font, mx, my, ix + 40, cy, iw - 40, "scr_title", scr.title, paletteHits) + 3;
            if (scr.isWorldScreen) {
                g.drawString(font, tr("Поз.:", "Pos:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 40, cy, iw - 40, "ws_pos", scr.worldPosClause, paletteHits) + 3;
            } else {
                g.drawString(font, tr("Цель:", "Target:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 40, cy, iw - 40, "scr_target", scr.targetClause, paletteHits) + 3;
            }
            int sHalf = (iw - 4) / 2;
            drawDockBtn(g, font, mx, my, ix, cy, sHalf, 13,
                    tr("🎬 Аним. экр.", "🎬 Scr Anims"), "scr:focus_props",
                    tr("Открыть настройки и анимации всего экрана целиком в Инспекторе", "Open whole-screen properties & animations in Inspector"),
                    selectedNode() == null, paletteHits);
            if (!scr.isWorldScreen) {
                drawDockBtn(g, font, mx, my, ix + sHalf + 4, cy, iw - sHalf - 4, 13,
                        tr("⧉ Клон в 3D", "⧉ Clone 3D"), "scr:clone_to_3d",
                        tr("Воссоздать этот экран со всеми элементами и кнопками как мировой 3D-экран", "Clone this screen with all elements & interactions as a 3D world screen"),
                        false, paletteHits);
            } else {
                drawDockBtn(g, font, mx, my, ix + sHalf + 4, cy, iw - sHalf - 4, 13,
                        scr.worldDoubleSided ? tr("2 стор.: ВКЛ", "2-Side: ON") : tr("2 стор.: ВЫКЛ", "2-Side: OFF"),
                        "ws:toggle_double",
                        tr("Отрисовывать 3D-экран с обеих сторон", "Render 3D world screen on both sides"),
                        scr.worldDoubleSided, paletteHits);
            }
            cy += 16;
            if (!scr.isHud && !scr.isWorldScreen) {
                drawDockBtn(g, font, mx, my, ix, cy, iw, 13,
                        scr.dimBackground ? tr("Затемн. фона: ВКЛ", "BG Dimming: ON") : tr("Затемн. фона: ВЫКЛ", "BG Dimming: OFF"),
                        "scr:toggle_dim",
                        tr("Включить / выключить затемнение экрана позади меню (по умолчанию ВКЛ)", "Toggle screen background darkening behind GUI (default ON)"),
                        scr.dimBackground, paletteHits);
                cy += 15;
            }
            if (!scr.isWorldScreen) {
                int vLeft = (iw * 62) / 100;
                String vLbl = switch (scr.vanillaReplace) {
                    case "pause" -> "ESC";
                    case "chat" -> "Chat";
                    case "inventory" -> "Inv";
                    case "tab" -> "TAB";
                    default -> tr("Нет", "None");
                };
                drawDockBtn(g, font, mx, my, ix, cy, vLeft, 13,
                        tr("Замена: ", "Replace: ") + vLbl, "scr:vanilla_cycle",
                        tr("Привязать этот экран/HUD к замене ванильного UI: ESC, Chat, Inventory или TAB", "Bind this screen/HUD to replace a vanilla UI: ESC, Chat, Inventory, or TAB"),
                        !scr.vanillaReplace.isEmpty(), paletteHits);
                drawDockBtn(g, font, mx, my, ix + vLeft + 3, cy, iw - vLeft - 3, 13,
                        tr("+ Шаблон", "+ Preset"), "scr:vanilla_preset",
                        tr("Создать готовый шаблон замены ванильного экрана/TAB (ESC/Chat/TAB/Inv)", "Create a ready-made vanilla replacement preset (ESC/Chat/TAB/Inv)"),
                        false, paletteHits);
                cy += 15;
            }
        }

        g.fill(ix, cy, ix + iw, cy + 1, EDGE);
        cy += 4;
        g.drawString(font, tr("Добавить элемент:", "Add element:"), ix, cy, GOLD, false);
        cy += 11;

        String[][] types = {
                {"box", "+ Box", tr("Прямоугольная панель / карточка (градиент, рамка, скругление, blur)", "Box / card panel")},
                {"text", "+ Text", tr("Текстовая надпись", "Text label")},
                {"button", "+ Button", tr("Интерактивная кнопка", "Interactive button")},
                {"image", "+ Image", tr("Картинка / спрайт из текстур", "Texture image / sprite")},
                {"player", "+ Player", tr("3D-игрок со скином (по нику, ссылке или из ресурсов), оверлеем и автоподбором Алекс/Стив", "3D Player / custom skin render")},
                {"entity", "+ Entity", tr("3D-рендер любой сущности / моба с размером, вращением и слежением взгляда", "3D Entity / Mob render")},
                {"list", "+ List", tr("Продвинутый список (высота строк, разделители, тултипы, иконки, выравнивание)", "Rich scrollable list")},
                {"slot", "+ Slot", tr("Слот с предметом / иконкой", "Item or icon slot")},
                {"bar", "+ Bar", tr("Полоса прогресса / здоровья", "Progress bar")},
                {"input", "+ Input", tr("Поле ввода текста", "Text input field")},
                {"slider", "+ Slider", tr("Ползунок выбора числа", "Numeric slider")},
                {"toggle", "+ Toggle", tr("Чекбокс / переключатель", "Toggle switch")}
        };
        int colW = (iw - 4) / 2;
        for (int i = 0; i < types.length; i++) {
            int bx = (i % 2 == 0) ? ix : ix + colW + 4;
            int by = cy + (i / 2) * 17;
            drawDockBtn(g, font, mx, my, bx, by, colW, 15, types[i][1], "add:" + types[i][0], types[i][2], false, paletteHits);
        }
        cy += (types.length / 2) * 17 + 4;

        g.fill(ix, cy, ix + iw, cy + 1, EDGE);
        cy += 4;
        int half = (iw - 4) / 2;
        drawDockBtn(g, font, mx, my, ix, cy, half, 15, tr("⧉ Дубл.", "⧉ Dupl"), "node:dup",
                tr("Дублировать выбранный элемент (Ctrl+D)", "Duplicate selected element (Ctrl+D)"), false, paletteHits);
        drawDockBtn(g, font, mx, my, ix + half + 4, cy, half, 15, tr("🗑 Удал.", "🗑 Del"), "node:del",
                tr("Удалить выбранный элемент (Delete)", "Delete selected element (Delete)"), false, paletteHits);
        cy += 17;
        drawDockBtn(g, font, mx, my, ix, cy, half, 15, tr("⎘ Копир.", "⎘ Copy"), "node:copy",
                tr("Копировать выделенные элементы (Ctrl+C)", "Copy selected elements (Ctrl+C)"), false, paletteHits);
        drawDockBtn(g, font, mx, my, ix + half + 4, cy, half, 15, tr("📋 Встав.", "📋 Paste"), "node:paste",
                tr("Вставить скопированные элементы (Ctrl+V, работает между скриптами)", "Paste copied elements (Ctrl+V, works across scripts)"), false, paletteHits);
        cy += 17;
        drawDockBtn(g, font, mx, my, ix, cy, half, 15, "↶ Undo", "edit:undo",
                tr("Отменить действие на холсте (Ctrl+Z)", "Undo canvas edit (Ctrl+Z)"), false, paletteHits);
        drawDockBtn(g, font, mx, my, ix + half + 4, cy, half, 15, "↷ Redo", "edit:redo",
                tr("Вернуть действие на холсте (Ctrl+Y)", "Redo canvas edit (Ctrl+Y)"), false, paletteHits);
    }

    // =========================================================================
    // 7. ПАНЕЛЬ 2: СЛОИ В СТИЛЕ PHOTOSHOP (👁 Видимость, 🔒 Блокировка, Фильтр L:N)
    // =========================================================================

    private static void renderLayersDock(GuiGraphics g, Font font, ScriptDocument doc, int mx, int my) {
        ParsedScreenBlock scr = activeScreen();
        String title = tr("◫ Слои", "◫ Layers") + (scr == null ? "" : " [" + scr.nodes.size() + "]");
        drawDockFrame(g, font, layersDock, title, mx, my, layerBtnHits);
        if (layersDock.collapsed || scr == null) return;

        int x = layersDock.x, y = layersDock.y, w = layersDock.w, h = layersDock.currentH();
        int ix = x + 5;
        int iw = w - 10;
        int cy = y + 20;

        // Верхняя полоса фильтрации по реальным номерам слоёв (layer N), как группы слоёв в Photoshop
        Set<Integer> distinctLayers = new LinkedHashSet<>();
        List<Integer> sortedNums = new ArrayList<>();
        for (GuiNode n : scr.nodes) {
            if (distinctLayers.add(n.layer)) sortedNums.add(n.layer);
        }
        sortedNums.sort(Comparator.reverseOrder());

        int fx = ix;
        String allChip = tr("Все", "All");
        int allW = font.width(allChip) + 8;
        drawDockBtn(g, font, mx, my, fx, cy, allW, 13, allChip, "lfilt:all",
                tr("Показать все слои", "Show all layers"), layerFilter == null, layerBtnHits);
        fx += allW + 2;
        for (int ln : sortedNums) {
            String chip = "L:" + ln;
            int cw = font.width(chip) + 6;
            if (fx + cw > ix + iw) break;
            drawDockBtn(g, font, mx, my, fx, cy, cw, 13, chip, "lfilt:" + ln,
                    tr("Изолировать слой layer " + ln, "Isolate layer " + ln),
                    layerFilter != null && layerFilter == ln, layerBtnHits);
            fx += cw + 2;
        }
        cy += 16;

        // Список слоёв сверху вниз (верхние по z-order идут первыми, как в Photoshop)
        List<Integer> drawOrder = getSortedDrawOrder(scr);
        List<Integer> psOrder = new ArrayList<>(drawOrder.size());
        for (int i = drawOrder.size() - 1; i >= 0; i--) {
            int idx = drawOrder.get(i);
            if (layerFilter != null && scr.nodes.get(idx).layer != layerFilter) continue;
            psOrder.add(idx);
        }

        int listTop = cy;
        int footH = 19;
        int listH = Math.max(24, y + h - listTop - footH - 2);
        int rowH = 15;
        int totalH = psOrder.size() * rowH + 4;
        layersDock.maxScroll = Math.max(0, totalH - listH);
        layersDock.scroll = Math.max(0, Math.min(layersDock.scroll, layersDock.maxScroll));

        int maxContentW = 0;
        for (int nodeIdx : psOrder) {
            GuiNode n = scr.nodes.get(nodeIdx);
            String lBadge = "L" + n.layer;
            String label = "[" + shortKind(n.kind) + "] " + (!n.id.isEmpty() ? "#" + n.id : n.text);
            if (n.scriptHidden) label = "(hid) " + label;
            int rowNeedW = 25 + font.width(lBadge) + 4 + font.width(label) + 34;
            if (rowNeedW > maxContentW) maxContentW = rowNeedW;
        }
        layersDock.maxHorizScroll = Math.max(0, maxContentW - iw);
        layersDock.horizScroll = Math.max(0, Math.min(layersDock.horizScroll, layersDock.maxHorizScroll));
        int hxOff = layersDock.horizScroll;
        int hBarSpace = layersDock.maxHorizScroll > 0 ? 7 : 0;
        int availRowsH = Math.max(12, listH - hBarSpace);
        layersDock.maxScroll = Math.max(0, totalH - availRowsH);
        layersDock.scroll = Math.max(0, Math.min(layersDock.scroll, layersDock.maxScroll));

        g.fill(ix, listTop, ix + iw, listTop + listH, 0xFF0D121B);
        border(g, ix, listTop, iw, listH, EDGE);

        g.enableScissor(ix + 1, listTop + 1, ix + iw - 1, listTop + listH - 1 - hBarSpace);
        int ry = listTop + 2 - layersDock.scroll;
        for (int nodeIdx : psOrder) {
            GuiNode n = scr.nodes.get(nodeIdx);
            if (ry + rowH >= listTop && ry <= listTop + listH - hBarSpace) {
                boolean sel = nodeIdx == selectedNodeIdx || selectedNodes.contains(nodeIdx);
                boolean hot = hover(mx, my, ix + 1, ry, iw - 2, rowH - 1);
                g.fill(ix + 1, ry, ix + iw - 1, ry + rowH - 1, sel ? ROW_SEL : (hot ? ROW_HOT : ROW_BG));
                if (sel) {
                    g.fill(ix + 1, ry, ix + 3, ry + rowH - 1, GOLD);
                }

                // 1) Иконка глаза (видимость слоя 👁)
                int eyeX = ix + 4 - hxOff;
                boolean vis = n.editorVisible && (!n.scriptHidden || showScriptHidden);
                g.drawString(font, n.editorVisible ? "◉" : "○", eyeX, ry + 3,
                        vis ? GREEN : 0xFF525E72, false);

                // 2) Иконка замка (блокировка слоя 🔒)
                int lockX = ix + 15 - hxOff;
                g.drawString(font, n.editorLocked ? "🔒" : "·", lockX, ry + 3,
                        n.editorLocked ? RED : 0xFF525E72, false);

                // 3) Номер слоя L:N
                String lBadge = "L" + n.layer;
                int lbX = ix + 25 - hxOff;
                g.drawString(font, lBadge, lbX, ry + 3, ACCENT, false);

                // 4) Тип и имя/ID элемента (со скроллом влево/вправо!)
                int nameX = lbX + font.width(lBadge) + 4;
                int upX = ix + iw - 24;
                int downX = ix + iw - 13;
                String label = "[" + shortKind(n.kind) + "] " + (!n.id.isEmpty() ? "#" + n.id : n.text);
                if (n.scriptHidden) label = "(hid) " + label;
                g.drawString(font, label, nameX, ry + 3, sel ? GOLD : (vis ? TEXT : MUTED), false);

                // Заглушка справа, чтобы кнопки ▲/▼ всегда читались поверх прокручиваемого текста
                g.fill(upX - 3, ry, ix + iw - 1, ry + rowH - 1, sel ? ROW_SEL : (hot ? ROW_HOT : ROW_BG));
                if (doc != null && doc.live && n.sourceLine >= 0) {
                    java.util.UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
                    int pxOff = upX - 13;
                    for (StudioLivePacket.Peer p : StudioSession.peers(doc.name)) {
                        if (selfId != null && selfId.equals(p.id())) continue;
                        if (p.line() == n.sourceLine) {
                            int pc = StudioScreen.peerColor(p);
                            g.fill(pxOff - 1, ry + 2, pxOff + 9, ry + 12, pc);
                            blitPeerHead(g, p.id(), pxOff, ry + 3, 8);
                            if (hover(mx, my, pxOff - 1, ry + 2, 10, 10)) {
                                hoverTip = p.name();
                                hoverTipX = mx + 8;
                                hoverTipY = my + 14;
                            }
                            pxOff -= 12;
                        }
                    }
                }

                // 5) Кнопки перемещения слоя вверх/вниз (▲ / ▼)
                g.drawString(font, "▲", upX, ry + 3, hover(mx, my, upX, ry, 10, rowH) ? GOLD : MUTED, false);
                g.drawString(font, "▼", downX, ry + 3, hover(mx, my, downX, ry, 10, rowH) ? GOLD : MUTED, false);

                layerRowHits.add(new LayerRowHit(ix + 1, ry, iw - 2, rowH - 1, nodeIdx, eyeX, lockX, upX, downX));
            }
            ry += rowH;
        }
        g.disableScissor();
        if (layersDock.maxHorizScroll > 0) {
            layersHBarX = ix + 2;
            layersHBarY = listTop + listH - 7;
            layersHBarW = Math.max(20, iw - 4);
            layersHThumbW = Math.max(16, layersHBarW * iw / (iw + layersDock.maxHorizScroll));
            layersHThumbX = layersHBarX + ((layersHBarW - layersHThumbW) * hxOff) / layersDock.maxHorizScroll;
            boolean barHot = dragMode == DragMode.LAYERS_HSCROLL || hover(mx, my, layersHBarX, layersHBarY, layersHBarW, 6);
            g.fill(layersHBarX, layersHBarY, layersHBarX + layersHBarW, layersHBarY + 6, 0x88070A10);
            g.fill(layersHThumbX, layersHBarY + 1, layersHThumbX + layersHThumbW, layersHBarY + 5, barHot ? GOLD : ACCENT);
        } else {
            layersHBarW = 0;
        }

        // Нижняя панель управления слоями: [◀] [▶] [+L] [-L] [👁] [🔒]
        int fy = listTop + listH + 3;
        int navW = 14;
        drawDockBtn(g, font, mx, my, ix, fy, navW, 14, "◀", "layer:hleft",
                tr("Прокрутить слои влево (Shift+Колесо)", "Scroll layers left (Shift+Wheel)"), false, layerBtnHits);
        drawDockBtn(g, font, mx, my, ix + navW + 2, fy, navW, 14, "▶", "layer:hright",
                tr("Прокрутить слои вправо (Shift+Колесо)", "Scroll layers right (Shift+Wheel)"), false, layerBtnHits);
        int remX = ix + (navW + 2) * 2;
        int remW = iw - (navW + 2) * 2;
        int bw = (remW - 6) / 4;
        drawDockBtn(g, font, mx, my, remX, fy, bw, 14, "+L", "layer:inc",
                tr("Поднять выбранный элемент на слой выше (+1 к layer)", "Increase layer (+1)"), false, layerBtnHits);
        drawDockBtn(g, font, mx, my, remX + bw + 2, fy, bw, 14, "-L", "layer:dec",
                tr("Опустить выбранный элемент на слой ниже (-1 к layer)", "Decrease layer (-1)"), false, layerBtnHits);
        drawDockBtn(g, font, mx, my, remX + (bw + 2) * 2, fy, bw, 14, "👁", "layer:vis_all",
                tr("Показать / скрыть все слои", "Show / hide all layers"), false, layerBtnHits);
        drawDockBtn(g, font, mx, my, remX + (bw + 2) * 3, fy, remW - (bw + 2) * 3, 14, "🔒", "layer:lock_sel",
                tr("Заблокировать / разблокировать выбранный слой", "Lock / unlock selected layer"),
                selectedNode() != null && selectedNode().editorLocked, layerBtnHits);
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
            default -> "Raw";
        };
    }

    // =========================================================================
    // 8. ПАНЕЛЬ 3: ИНСПЕКТОР СВОЙСТВ СПРАВА
    // =========================================================================

    private static void renderInspectorDock(GuiGraphics g, Font font, int mx, int my) {
        GuiNode n = selectedNode();
        String hdr = tr("⚙ Свойства", "⚙ Inspector") + (n == null ? "" : " [" + shortKind(n.kind) + "]");
        drawDockFrame(g, font, inspectorDock, hdr, mx, my, inspectorHits);
        if (inspectorDock.collapsed) return;

        int x = inspectorDock.x, y = inspectorDock.y, w = inspectorDock.w, h = inspectorDock.currentH();
        int ix = x + 6;
        int iw = w - 12;
        int topY = y + 20;
        int viewH = h - 24;

        if (n == null) {
            ParsedScreenBlock scr = activeScreen();
            if (scr == null) {
                g.drawCenteredString(font, tr("Кликните элемент", "Click an element"), x + w / 2, topY + viewH / 2 - 10, MUTED);
                return;
            }
            g.enableScissor(x + 1, topY, x + w - 1, y + h - 2);
            int cy = topY + 2 - inspectorDock.scroll;
            g.drawString(font, tr("⚙ Свойства экрана", "⚙ Screen Properties"), ix, cy, GOLD, false);
            cy += 13;

            if (scr.isWorldScreen) {
                g.drawString(font, tr("🧊 Параметры 3D-экрана", "🧊 3D World Screen"), ix, cy, ACCENT, false);
                cy += 12;
                g.drawString(font, tr("Поз.:", "Pos:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 34, cy, iw - 34, "ws_pos", scr.worldPosClause, inspectorHits) + 3;
                g.drawString(font, tr("Угол:", "Rot:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 34, cy, iw - 34, "ws_rot", scr.worldRotClause, inspectorHits) + 3;

                int half3 = (iw - 4) / 2;
                g.drawString(font, tr("Блок:", "Size:"), ix, cy + 3, MUTED, false);
                drawField(g, font, mx, my, ix + 30, cy, half3 - 30, "ws_size",
                        fmtNum(scr.worldWidth) + "x" + fmtNum(scr.worldHeight), inspectorHits);
                g.drawString(font, tr("Дист:", "Dist:"), ix + half3 + 4, cy + 3, MUTED, false);
                drawField(g, font, mx, my, ix + half3 + 34, cy, iw - half3 - 34, "ws_dist",
                        fmtNum(scr.worldDistance), inspectorHits);
                cy += 17;

                g.drawString(font, tr("Разр.:", "Res:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 34, cy, iw - 34, "ws_res",
                        scr.worldResW + "x" + scr.worldResH, inspectorHits) + 3;
                drawDockBtn(g, font, mx, my, ix, cy, iw, 14,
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
                int holoBtnW = isSpin ? Math.max(70, iw - 44) : iw;
                drawDockBtn(g, font, mx, my, ix, cy, holoBtnW, 14, holoLabel, "ws:cycle_hologram",
                        tr("Режим голограммы: ВЫКЛ / Вращение на месте / Поворот к камере / Горизонтальный биллборд",
                                "Hologram mode: OFF / Self-Spin / Camera Billboard / Vertical Billboard"),
                        scr.worldHologramMode != com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE, inspectorHits);
                if (isSpin) {
                    drawField(g, font, mx, my, ix + holoBtnW + 3, cy, iw - holoBtnW - 3, "ws_spin",
                            fmtNum(scr.worldSpinSpeed), inspectorHits);
                }
                cy += 17;
                g.fill(ix, cy, ix + iw, cy + 1, EDGE);
                cy += 5;
            }

            // Общие анимации всего экрана целиком (Появление / Цикл / Закрытие + настройки + предпросмотр)
            g.drawString(font, tr("🎬 Анимации всего экрана", "🎬 Whole-Screen Animations"), ix, cy, GOLD, false);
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
                g.drawString(font, row[1], ix, cy + 3, MUTED, false);
                int bx = ix + 44;
                int bw = iw - 44;
                boolean isOpen = row[0].equals(animDropdownCat);
                String cmd = "scr_anim:open_drop:" + row[0] + ":" + bx + ":" + (cy + 14) + ":" + bw;
                drawDockBtn(g, font, mx, my, bx, cy, bw, 14,
                        trimWidth(font, row[2], bw - 14) + " ▾", cmd, row[3], isOpen, inspectorHits);
                cy += 16;
            }

            // Поля настроек анимации экрана: In (ms), Out (ms), Amp
            int aHalf = (iw - 4) / 2;
            g.drawString(font, "In ms:", ix, cy + 3, MUTED, false);
            drawField(g, font, mx, my, ix + 34, cy, aHalf - 34, "scr_anim_in", Integer.toString(scr.animInMs), inspectorHits);
            g.drawString(font, "Out:", ix + aHalf + 4, cy + 3, MUTED, false);
            drawField(g, font, mx, my, ix + aHalf + 28, cy, iw - aHalf - 28, "scr_anim_out", Integer.toString(scr.animOutMs), inspectorHits);
            cy += 17;

            g.drawString(font, tr("Сила (Amp):", "Amp:"), ix, cy + 3, MUTED, false);
            cy = drawField(g, font, mx, my, ix + 62, cy, iw - 62, "scr_anim_amp", fmtNum(scr.animAmp), inspectorHits) + 4;

            // Кнопки живого предпросмотра на всём холсте!
            drawDockBtn(g, font, mx, my, ix, cy, aHalf, 15,
                    tr("▶ Появл.", "▶ Enter"), "scr_anim:test_enter",
                    tr("Проиграть анимацию появления всего экрана прямо на холсте", "Preview whole-screen enter animation on canvas"),
                    false, inspectorHits);
            drawDockBtn(g, font, mx, my, ix + aHalf + 4, cy, iw - aHalf - 4, 15,
                    tr("▶ Закр.", "▶ Exit"), "scr_anim:test_exit",
                    tr("Проиграть анимацию закрытия всего экрана прямо на холсте", "Preview whole-screen exit animation on canvas"),
                    scrAnimExitTestStartMs > 0L, inspectorHits);
            cy += 19;

            if (!scr.isWorldScreen) {
                g.fill(ix, cy, ix + iw, cy + 1, EDGE);
                cy += 5;
                drawDockBtn(g, font, mx, my, ix, cy, iw, 15,
                        tr("⧉ Воссоздать как 3D-экран", "⧉ Clone as 3D World Screen"), "scr:clone_to_3d",
                        tr("Создаст копию этого экрана со всеми кнопками, списками и анимациями в виде 3D-экрана", "Creates a 3D world screen copy with all elements & animations"),
                        false, inspectorHits);
                cy += 18;
            }

            int contentH = (cy + inspectorDock.scroll) - topY + 8;
            inspectorDock.maxScroll = Math.max(0, contentH - (y + h - 4 - topY));
            inspectorDock.scroll = Math.max(0, Math.min(inspectorDock.scroll, inspectorDock.maxScroll));
            g.disableScissor();
            return;
        }

        g.enableScissor(x + 1, topY, x + w - 1, y + h - 2);
        int cy = topY + 2 - inspectorDock.scroll;

        // 1. ID и Слой (Layer)
        int half = (iw - 4) / 2;
        g.drawString(font, "ID:", ix, cy + 3, MUTED, false);
        drawField(g, font, mx, my, ix + 18, cy, half - 18, "id", n.id, inspectorHits);

        int lx = ix + half + 4;
        g.drawString(font, "L:", lx, cy + 3, MUTED, false);
        drawDockBtn(g, font, mx, my, lx + 12, cy, 13, 14, "-", "step:layer:-1", null, false, inspectorHits);
        drawField(g, font, mx, my, lx + 26, cy, half - 40, "layer", Integer.toString(n.layer), inspectorHits);
        drawDockBtn(g, font, mx, my, lx + half - 13, cy, 13, 14, "+", "step:layer:1", null, false, inspectorHits);
        cy += 17;

        // 2. Координаты X, Y и размеры W, H (для text 0 = авто-размер)
        cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "X", "x", n.x, "Y", "y", n.y) + 3;
        cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "W", "w", n.w, "H", "h", n.h) + 3;

        // 3. Якорь привязки (Anchor 3×3 сетка + название)
        g.drawString(font, tr("Якорь:", "Anchor:"), ix, cy + 3, MUTED, false);
        g.drawString(font, n.anchor.name().toLowerCase(Locale.ROOT), ix + 44, cy + 3, GOLD, false);
        int gridX = ix + iw - 42;
        Anchor[] anchors = {
                Anchor.TOP_LEFT, Anchor.TOP, Anchor.TOP_RIGHT,
                Anchor.LEFT, Anchor.CENTER, Anchor.RIGHT,
                Anchor.BOTTOM_LEFT, Anchor.BOTTOM, Anchor.BOTTOM_RIGHT
        };
        for (int ai = 0; ai < 9; ai++) {
            int ax = gridX + (ai % 3) * 14;
            int ay = cy + (ai / 3) * 9;
            boolean on = n.anchor == anchors[ai];
            drawDockBtn(g, font, mx, my, ax, ay, 13, 8, "•", "anchor:" + anchors[ai].name(),
                    "Anchor: " + anchors[ai].name().toLowerCase(Locale.ROOT) + tr(" (пересчитывает X/Y на месте)", " (keeps visual pos)"),
                    on, inspectorHits);
        }
        cy += 29;

        g.fill(ix, cy, ix + iw, cy + 1, EDGE);
        cy += 4;

        // 4. Специфичные свойства по типу элемента
        switch (n.kind) {
            case "box" -> {
                // Вкладки выбора цели для палитры цветов: Заливка / Градиент / Рамка
                int tabW = (iw - 4) / 3;
                drawDockBtn(g, font, mx, my, ix, cy, tabW, 13, tr("Цвет", "Fill"), "ctarg:0", null, colorTarget == 0, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + tabW + 2, cy, tabW, 13, tr("Град.", "Grad"), "ctarg:1", null, colorTarget == 1, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (tabW + 2) * 2, cy, iw - (tabW + 2) * 2, 13, tr("Рамка", "Bord"), "ctarg:2", null, colorTarget == 2, inspectorHits);
                cy += 15;

                String cField = colorTarget == 0 ? "color" : (colorTarget == 1 ? "boxGrad" : "boxBorder");
                int cVal = colorTarget == 0 ? n.color : (colorTarget == 1 ? n.boxGrad : n.boxBorder);
                cy = drawColorSection(g, font, mx, my, ix, cy, iw, cField, cVal) + 3;

                // Скругление (Radius) и Толщина рамки (Border W)
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "Rad", "boxRadius", n.boxRadius, "Brd", "boxBorderW", n.boxBorderW) + 3;

                // Флаги Box: Shadow, Blur, Horiz
                int third = (iw - 4) / 3;
                drawDockBtn(g, font, mx, my, ix, cy, third, 14, tr("Тень", "Shadow"), "tog:shadow", null, n.shadow, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + third + 2, cy, third, 14, tr("Блюр", "Blur"), "tog:blur", null, n.boxBlur, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (third + 2) * 2, cy, iw - (third + 2) * 2, 14,
                        n.boxHoriz ? tr("Гориз.", "Horiz") : tr("Верт.", "Vert"), "tog:boxHoriz", null, n.boxHoriz, inspectorHits);
                cy += 17;
            }
            case "text" -> {
                g.drawString(font, tr("Текст:", "Text:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 36, cy, iw - 36, "text", n.text, inspectorHits) + 3;
                cy = drawColorSection(g, font, mx, my, ix, cy, iw, "color", n.color) + 3;
                int thirdT = (iw - 4) / 3;
                drawDockBtn(g, font, mx, my, ix, cy, thirdT, 14, tr("Тень", "Shadow"), "tog:shadow", null, n.shadow, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + thirdT + 2, cy, thirdT, 14, tr("Бегущ.", "Marquee"), "tog:marquee",
                        tr("Бегущая строка (используйте W/H для области обрезки)", "Scrolling marquee ticker"), n.marqueeSpeed > 0, inspectorHits);
                g.drawString(font, "Sc:", ix + (thirdT + 2) * 2 + 2, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + (thirdT + 2) * 2 + 18, cy, iw - (thirdT + 2) * 2 - 18, "scale", fmtNum(n.scale), inspectorHits) + 3;
                if (n.marqueeSpeed > 0) {
                    cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "W", "w", Math.max(40, n.w), "Spd", "marqueeSpeed", n.marqueeSpeed) + 3;
                }
            }
            case "button" -> {
                g.drawString(font, tr("Текст:", "Label:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 36, cy, iw - 36, "text", n.text, inspectorHits) + 3;
                cy = drawBoxStyleSection(g, font, mx, my, ix, cy, iw, n, false);
            }
            case "image" -> {
                g.drawString(font, "Tex:", ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "text", n.text, inspectorHits) + 3;
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "TW", "texW", n.texW, "TH", "texH", n.texH) + 3;
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "Frm", "frames", n.frames, "FPS", "fps", n.fps) + 3;
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "Cir", "hoverCircle", n.hoverCircle, "Rot", "rotation", (int) Math.round(n.rotation)) + 3;
                drawDockBtn(g, font, mx, my, ix, cy, iw, 14, tr("Следовать за курсором (follow cursor)", "Follow cursor"),
                        "tog:followCursor", null, n.followCursor, inspectorHits);
                cy += 17;
                cy = drawColorSection(g, font, mx, my, ix, cy, iw, "color", n.color) + 3;
            }
            case "bar" -> {
                g.drawString(font, "Val:", ix, cy + 3, MUTED, false);
                drawField(g, font, mx, my, ix + 22, cy, half - 22, "barValue", n.barValue, inspectorHits);
                g.drawString(font, "Max:", ix + half + 4, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + half + 28, cy, half - 24, "barMax", n.barMax, inspectorHits) + 3;

                g.drawString(font, tr("Текст:", "Text:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 36, cy, iw - 36, "text", n.text, inspectorHits) + 3;

                drawDockBtn(g, font, mx, my, ix, cy, iw - 50, 14, tr("Напр.: ", "Dir: ") + n.barDir.name().toLowerCase(Locale.ROOT),
                        "cycle:barDir", tr("Направление полосы (включая radial и ring!)", "Bar direction (including radial & ring!)"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + iw - 48, cy, 48, 14, tr("Тень", "Shadow"), "tog:shadow", null, n.shadow, inspectorHits);
                cy += 17;
                drawDockBtn(g, font, mx, my, ix, cy, half, 13, tr("Плавн.", "Smooth"), "tog:barSmooth",
                        tr("Плавная клиентская интерполяция полосы", "Smooth client-side bar interpolation"), n.barSmooth, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + half + 4, cy, half, 13, tr("Шлейф урона", "Damage Trail"), "tog:barTrail",
                        tr("Шлейф отнятого здоровья/энергии (как в RPG)", "Damage/energy lag trail"), n.barTrail, inspectorHits);
                cy += 16;

                int tabW = (iw - 2) / 2;
                drawDockBtn(g, font, mx, my, ix, cy, tabW, 13, tr("Полоса", "Fill Col"), "ctarg:0", null, colorTarget == 0, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + tabW + 2, cy, iw - tabW - 2, 13, tr("Фон", "Bg Col"), "ctarg:1", null, colorTarget != 0, inspectorHits);
                cy += 15;
                cy = drawColorSection(g, font, mx, my, ix, cy, iw, colorTarget == 0 ? "color" : "barBgColor",
                        colorTarget == 0 ? n.color : n.barBgColor) + 3;
            }
            case "slot" -> {
                drawDockBtn(g, font, mx, my, ix, cy, half, 14, tr("Тип: ", "Kind: ") + n.slotContent.name(), "cycle:slotContent", null, false, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + half + 4, cy, half, 14, tr("Рамка", "Frame"), "tog:slotFrame", null, n.slotFrame, inspectorHits);
                cy += 17;
                g.drawString(font, tr("Предм:", "Item:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 30, cy, iw - 30, "text", n.text, inspectorHits) + 3;
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "Cnt", "slotCount", n.slotCount, "L", "layer", n.layer) + 3;
            }
            case "input" -> {
                g.drawString(font, tr("Знач:", "Val:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "inputValue", n.inputValue, inspectorHits) + 3;
                g.drawString(font, tr("Подск:", "Hint:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "placeholder", n.placeholder, inspectorHits) + 3;
                cy = drawBoxStyleSection(g, font, mx, my, ix, cy, iw, n, false);
            }
            case "slider" -> {
                g.drawString(font, tr("Подп:", "Lbl:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "text", n.text, inspectorHits) + 3;
                g.drawString(font, "Min:", ix, cy + 3, MUTED, false);
                drawField(g, font, mx, my, ix + 24, cy, half - 24, "sliderMin", fmtNum(n.sliderMin), inspectorHits);
                g.drawString(font, "Max:", ix + half + 4, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + half + 28, cy, half - 24, "sliderMax", fmtNum(n.sliderMax), inspectorHits) + 3;
                g.drawString(font, tr("Знач:", "Val:"), ix, cy + 3, MUTED, false);
                drawField(g, font, mx, my, ix + 24, cy, half - 24, "sliderVal", fmtNum(n.sliderVal), inspectorHits);
                g.drawString(font, tr("Шаг:", "Stp:"), ix + half + 4, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + half + 28, cy, half - 24, "sliderStep", fmtNum(n.sliderStep), inspectorHits) + 3;
                cy = drawBoxStyleSection(g, font, mx, my, ix, cy, iw, n, false);
            }
            case "toggle" -> {
                g.drawString(font, tr("Подп:", "Lbl:"), ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "text", n.text, inspectorHits) + 3;
                drawDockBtn(g, font, mx, my, ix, cy, iw, 14, tr("Включён: ", "Checked: ") + n.toggleChecked, "tog:toggleChecked", null, n.toggleChecked, inspectorHits);
                cy += 17;
                cy = drawBoxStyleSection(g, font, mx, my, ix, cy, iw, n, false);
            }
            case "entity", "player" -> {
                boolean isPl = "player".equals(n.kind);
                drawDockBtn(g, font, mx, my, ix, cy, half, 13, tr("Игрок / Скин", "Player / Skin"),
                        "ent_kind:player", tr("Рендер игрока со скином по нику, URL или из ресурсов", "Render player with skin"), isPl, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + half + 4, cy, half, 13, tr("Моб / Энтити", "Mob / Entity"),
                        "ent_kind:entity", tr("Рендер любой сущности Minecraft по ID", "Render any entity by ID"), !isPl, inspectorHits);
                cy += 16;

                if (isPl) {
                    // Быстрый выбор типа источника скина (Свой %player% / По нику / Из файла ресурсов / По URL / Пресет)
                    String curSrc = n.text == null ? "" : n.text.strip();
                    boolean isSelfSrc = curSrc.isEmpty() || "%player%".equalsIgnoreCase(curSrc) || "self".equalsIgnoreCase(curSrc);
                    boolean isUrlSrc = curSrc.startsWith("http://") || curSrc.startsWith("https://");
                    boolean isPresetSrc = !isSelfSrc && !isUrlSrc && ClientSkinManager.findPreset(curSrc) != null;
                    boolean isFileSrc = !isSelfSrc && !isUrlSrc && !isPresetSrc
                            && (curSrc.contains(":") || curSrc.contains("/") || curSrc.endsWith(".png"));
                    boolean isNickSrc = !isSelfSrc && !isUrlSrc && !isPresetSrc && !isFileSrc;

                    int swBtn = (iw - 8) / 5;
                    drawDockBtn(g, font, mx, my, ix, cy, swBtn, 12, "Self", "ent_src:self",
                            tr("Скин зрителя (%player%)", "Viewer's own skin (%player%)"), isSelfSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (swBtn + 2), cy, swBtn, 12, tr("Ник", "Nick"), "ent_src:nick",
                            tr("Скин по нику игрока (онлайн или Mojang API + кэш)", "Skin by player nickname"), isNickSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (swBtn + 2) * 2, cy, swBtn, 12, tr("Файл", "File"), "ent_src:file",
                            tr("PNG из папки resources/assets/<ns>/textures/skins/ (включая HD и прозрачные)", "PNG from scriptcraft/resources (supports HD & alpha)"), isFileSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (swBtn + 2) * 3, cy, swBtn, 12, "URL", "ent_src:url",
                            tr("Прямая ссылка https://... на PNG-скин (скачивается в кэш)", "Direct https:// PNG skin URL"), isUrlSrc, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (swBtn + 2) * 4, cy, iw - (swBtn + 2) * 4, 12, "Def", "ent_src:preset",
                            tr("Пресет из define skin <id>:", "Preset from define skin <id>:"), isPresetSrc, inspectorHits);
                    cy += 14;

                    g.drawString(font, tr("Скин:", "Skin:"), ix, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, ix + 30, cy, iw - 30, "text", n.text, inspectorHits) + 3;
                    int mw = (iw - 8) / 5;
                    drawDockBtn(g, font, mx, my, ix, cy, mw, 13, "Auto", "ent_mdl:AUTO",
                            tr("Автоподбор модели Стив/Алекс по профилю или PNG", "Auto-detect Alex/Steve"),
                            n.entModelStyle == EntityElement.ModelStyle.AUTO, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + mw + 2, cy, mw, 13, "Steve", "ent_mdl:WIDE",
                            tr("Широкие руки 4px (Стив)", "Wide 4px arms (Steve)"),
                            n.entModelStyle == EntityElement.ModelStyle.WIDE, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (mw + 2) * 2, cy, mw, 13, "Alex", "ent_mdl:SLIM",
                            tr("Тонкие руки 3px (Алекс)", "Slim 3px arms (Alex)"),
                            n.entModelStyle == EntityElement.ModelStyle.SLIM, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (mw + 2) * 3, cy, mw, 13, "Ovrl", "tog:entOverlay",
                            tr("Второй слой скина (шляпа, куртка, рукава, штаны)", "2nd skin overlay layer"),
                            n.entOverlay, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (mw + 2) * 4, cy, iw - (mw + 2) * 4, 13, "Alpha", "tog:entTranslucent",
                            tr("Полупрозрачность скина (alpha-канал визоров/призраков)", "Translucent alpha skin rendering"),
                            n.entTranslucent, inspectorHits);
                    cy += 16;

                    g.drawString(font, "Cape:", ix, cy + 3, MUTED, false);
                    drawField(g, font, mx, my, ix + 28, cy, half - 28, "entCape", n.entCape, inspectorHits);
                    g.drawString(font, "Glow:", ix + half + 4, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, ix + half + 32, cy, half - 28, "entGlow", n.entGlow, inspectorHits) + 3;

                    g.drawString(font, "Layr:", ix, cy + 3, MUTED, false);
                    drawField(g, font, mx, my, ix + 28, cy, iw - 74, "entLayers", n.entLayers, inspectorHits);
                    g.drawString(font, "FPS:", ix + iw - 43, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, ix + iw - 22, cy, 22, "entSkinFps",
                            n.entSkinFps > 0 ? Integer.toString(n.entSkinFps) : "0", inspectorHits) + 3;

                    g.drawString(font, "Anim:", ix, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, ix + 30, cy, iw - 30, "entAnim", n.entAnim, inspectorHits) + 3;
                } else {
                    g.drawString(font, "Entity:", ix, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, ix + 34, cy, iw - 34, "text", n.text, inspectorHits) + 3;
                    g.drawString(font, "NBT:", ix, cy + 3, MUTED, false);
                    cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "entNbt", n.entNbt, inspectorHits) + 3;
                }

                // Размер (Scale: 0 = авто по рамке WxH) и углы поворота
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw,
                        "Scl", "entScale", (int) Math.round(n.entScale),
                        "Yaw", "entYaw", (int) Math.round(n.entYaw)) + 3;
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw,
                        "Pit", "entPitch", (int) Math.round(n.entPitch),
                        "Rol", "entRoll", (int) Math.round(n.entRoll)) + 4;

                // Вращение (Spin: Выкл / Влево / Вправо + Скорость град/сек)
                g.drawString(font, tr("Вращ.:", "Spin:"), ix, cy + 3, MUTED, false);
                int spX = ix + 34;
                int spBtnW = 22;
                drawDockBtn(g, font, mx, my, spX, cy, spBtnW, 14, "Off", "ent_spin:0",
                        tr("Без постоянного вращения", "No continuous spin"), Math.abs(n.entSpinSpeed) < 0.01, inspectorHits);
                drawDockBtn(g, font, mx, my, spX + spBtnW + 2, cy, spBtnW, 14, "↺L", "ent_spin:-1",
                        tr("Крутиться влево", "Spin left"), n.entSpinSpeed < -0.01, inspectorHits);
                drawDockBtn(g, font, mx, my, spX + (spBtnW + 2) * 2, cy, spBtnW, 14, "↻R", "ent_spin:1",
                        tr("Крутиться вправо", "Spin right"), n.entSpinSpeed > 0.01, inspectorHits);
                int spdX = spX + (spBtnW + 2) * 3 + 2;
                drawField(g, font, mx, my, spdX, cy, Math.max(24, ix + iw - spdX), "entSpinAbs",
                        fmtNum(Math.abs(n.entSpinSpeed)), inspectorHits);
                cy += 17;

                // Режим взгляда (Look: Фикс / За курсором / В точку X,Y)
                int lkw = (iw - 4) / 3;
                drawDockBtn(g, font, mx, my, ix, cy, lkw, 13, tr("Фикс", "Fixed"), "ent_look:NONE",
                        tr("Фиксированный угол Yaw/Pitch", "Fixed Yaw/Pitch"), n.entLookMode == EntityElement.LookMode.NONE, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + lkw + 2, cy, lkw, 13, tr("Курсор", "Cursor"), "ent_look:CURSOR",
                        tr("Следить взглядом за курсором мыши", "Look at mouse cursor"), n.entLookMode == EntityElement.LookMode.CURSOR, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (lkw + 2) * 2, cy, iw - (lkw + 2) * 2, 13, tr("Точка", "Point"), "ent_look:POINT",
                        tr("Смотреть в конкретную точку экрана (LX, LY)", "Look at target point (LX, LY)"), n.entLookMode == EntityElement.LookMode.POINT, inspectorHits);
                cy += 15;
                if (n.entLookMode == EntityElement.LookMode.POINT) {
                    cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "LX", "entLookX", n.entLookX, "LY", "entLookY", n.entLookY) + 3;
                }

                // Поза и экипировка
                int qw = (iw - 6) / 4;
                drawDockBtn(g, font, mx, my, ix, cy, qw, 13, "Walk", "tog:entWalk",
                        tr("Анимация ходьбы", "Walking animation"), n.entWalk, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + qw + 2, cy, qw, 13, "Sneak", "tog:entSneaking",
                        tr("Приседание (Shift)", "Sneaking pose"), n.entSneaking, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (qw + 2) * 2, cy, qw, 13, "Baby", "tog:entBaby",
                        tr("Детская модель", "Baby model"), n.entBaby, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (qw + 2) * 3, cy, iw - (qw + 2) * 3, 13, "Clip", "tog:entClip",
                        tr("Обрезать рендер по рамке W×H", "Clip to WxH bounds"), n.entClip, inspectorHits);
                cy += 16;

                g.drawString(font, "Hand:", ix, cy + 3, MUTED, false);
                drawField(g, font, mx, my, ix + 28, cy, half - 28, "entWeapon", n.entWeapon, inspectorHits);
                g.drawString(font, "Helm:", ix + half + 4, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + half + 32, cy, half - 28, "entHelmet", n.entHelmet, inspectorHits) + 3;
            }
            case "list" -> {
                g.drawString(font, "Hdr:", ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "listHeader", n.listHeader, inspectorHits) + 3;
                g.drawString(font, "From:", ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 30, cy, iw - 30, "listFrom", n.listFrom, inspectorHits) + 3;
                g.drawString(font, "Emp:", ix, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "listEmptyText", n.listEmptyText, inspectorHits) + 3;

                // Высота строк (RowH) и отступ (Gap)
                cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "RowH", "listRowHeight", n.listRowHeight, "Gap", "listSpacing", n.listSpacing) + 3;

                // Масштаб текста и Выравнивание (Left / Center / Right)
                g.drawString(font, "Scl:", ix, cy + 3, MUTED, false);
                drawField(g, font, mx, my, ix + 22, cy, 34, "listScale", fmtNum(n.listScale), inspectorHits);
                int alX = ix + 60;
                int alW = (iw - 60 - 4) / 3;
                drawDockBtn(g, font, mx, my, alX, cy, alW, 14, "L", "list_align:0",
                        tr("Выравнивание влево", "Align left"), n.listAlign == ListElement.ALIGN_LEFT, inspectorHits);
                drawDockBtn(g, font, mx, my, alX + alW + 2, cy, alW, 14, "C", "list_align:1",
                        tr("Выравнивание по центру", "Align center"), n.listAlign == ListElement.ALIGN_CENTER, inspectorHits);
                drawDockBtn(g, font, mx, my, alX + (alW + 2) * 2, cy, iw - 60 - (alW + 2) * 2, 14, "R", "list_align:2",
                        tr("Выравнивание вправо", "Align right"), n.listAlign == ListElement.ALIGN_RIGHT, inspectorHits);
                cy += 17;

                int third = (iw - 4) / 3;
                drawDockBtn(g, font, mx, my, ix, cy, third, 14, n.listHoriz ? "Horiz" : "Vert", "tog:listHoriz", null, n.listHoriz, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + third + 2, cy, third, 14, "Select", "tog:listSelect", null, n.listSelect, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (third + 2) * 2, cy, iw - (third + 2) * 2, 14, "Scroll", "tog:listScroll", null, !n.listNoScrollbar, inspectorHits);
                cy += 16;

                drawDockBtn(g, font, mx, my, ix, cy, half, 13,
                        n.scriptDisabled ? tr("⊘ Неактивен", "⊘ Inactive") : tr("✓ Активен", "✓ Active"),
                        "tog:scriptDisabled", tr("Активный или неактивный (disabled) список", "Toggle active / disabled list"),
                        !n.scriptDisabled, inspectorHits);
                g.drawString(font, "Cols:", ix + half + 4, cy + 3, MUTED, false);
                cy = drawField(g, font, mx, my, ix + half + 30, cy, half - 26, "listColumns", n.listColumns, inspectorHits) + 4;

                // Цвета списка: Текст / Фон / Рамка
                int cTabW = (iw - 4) / 3;
                drawDockBtn(g, font, mx, my, ix, cy, cTabW, 13, tr("Текст", "Text"), "ctarg:0", null, colorTarget == 0, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + cTabW + 2, cy, cTabW, 13, tr("Фон", "Bg"), "ctarg:1", null, colorTarget == 1, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (cTabW + 2) * 2, cy, iw - (cTabW + 2) * 2, 13, tr("Рамка", "Bord"), "ctarg:2", null, colorTarget == 2, inspectorHits);
                cy += 15;
                String lcField = colorTarget == 0 ? "color" : (colorTarget == 1 ? "listBgColor" : "listBorderColor");
                int lcVal = colorTarget == 0 ? n.color : (colorTarget == 1 ? n.listBgColor : n.listBorderColor);
                cy = drawColorSection(g, font, mx, my, ix, cy, iw, lcField, lcVal) + 4;

                // Редактор строк списка (row / separator / empty + вложенные элементы строки)
                g.fill(ix, cy, ix + iw, cy + 1, EDGE);
                cy += 4;
                g.drawString(font, !n.listFrom.isEmpty()
                        ? tr("Шаблон строки (from):", "Row template:")
                        : tr("Строки списка [", "Rows [") + n.listRows.size() + "]:", ix, cy, GOLD, false);
                cy += 11;

                int b3 = (iw - 10) / 6;
                drawDockBtn(g, font, mx, my, ix, cy, b3 + 8, 13, "+Row", "lrow:add_row",
                        tr("Добавить обычную строку (row)", "Add row"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + b3 + 10, cy, b3 + 6, 13, "+Sep", "lrow:add_sep",
                        tr("Добавить разделитель (separator)", "Add separator"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, ix + (b3 + 8) * 2, cy, b3 + 6, 13, "+Emp", "lrow:add_emp",
                        tr("Добавить пустой отступ (empty)", "Add empty spacer"), false, inspectorHits);
                int rActX = ix + iw - 42;
                drawDockBtn(g, font, mx, my, rActX, cy, 13, 13, "▲", "lrow:up", tr("Строку вверх", "Move row up"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, rActX + 14, cy, 13, 13, "▼", "lrow:down", tr("Строку вниз", "Move row down"), false, inspectorHits);
                drawDockBtn(g, font, mx, my, rActX + 28, cy, 14, 13, "×", "lrow:del", tr("Удалить строку", "Delete row"), false, inspectorHits);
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
                        drawDockBtn(g, font, mx, my, ix, cy, iw, 13, rowChip, "lrow:sel:" + ri, null,
                                ri == selectedListRowIdx, inspectorHits);
                        cy += 14;
                    }
                    cy += 2;

                    ListRowNode sr = n.listRows.get(selectedListRowIdx);
                    int rThird = (iw - 4) / 3;
                    String kindLbl = sr.kind == ListElement.RowKind.SEPARATOR ? "Sep"
                            : (sr.kind == ListElement.RowKind.EMPTY ? "Empty" : "Row");
                    String stateLbl = sr.state == ListElement.STATE_ACTIVE ? "Active★"
                            : (sr.state == ListElement.STATE_DISABLED ? "Disab⊘" : "Normal");
                    String alLbl = sr.align == ListElement.ALIGN_INHERIT ? "Al:Auto"
                            : ("Al:" + ListElement.alignName(sr.align).substring(0, 1).toUpperCase(Locale.ROOT));
                    drawDockBtn(g, font, mx, my, ix, cy, rThird, 13, kindLbl, "lrow:kind",
                            tr("Тип позиции: Row / Separator / Empty", "Cycle Row / Separator / Empty"), false, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + rThird + 2, cy, rThird, 13, stateLbl, "lrow:state",
                            tr("Состояние строки: Обычная / Активная / Неактивная", "Cycle Normal / Active / Disabled"),
                            sr.state != ListElement.STATE_NORMAL, inspectorHits);
                    drawDockBtn(g, font, mx, my, ix + (rThird + 2) * 2, cy, iw - (rThird + 2) * 2, 13, alLbl, "lrow:align",
                            tr("Выравнивание этой строки: Auto / Left / Center / Right", "Cycle row alignment"),
                            sr.align != ListElement.ALIGN_INHERIT, inspectorHits);
                    cy += 15;

                    // Индивидуальная ширина и высота конкретной позиции списка
                    cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "RW", "r_width", sr.customWidth, "RH", "r_height", sr.customHeight) + 3;

                    if (sr.kind != ListElement.RowKind.EMPTY) {
                        g.drawString(font, "Txt:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 24, cy, iw - 24, "r_text", sr.text, inspectorHits) + 3;

                        g.drawString(font, "Fnt:", ix, cy + 3, MUTED, false);
                        String rfLbl = (sr.font.isEmpty() ? tr("Как у списка", "Inherit") : NanoVgEngine.shortFontLabel(sr.font)) + " ▾";
                        int rfx = ix + 24;
                        int rfw = Math.max(40, iw - 24);
                        drawDockBtn(g, font, mx, my, rfx, cy, rfw, 14, rfLbl, "r_font_drop:" + rfx + ":" + (cy + 15) + ":" + rfw,
                                tr("Шрифт этой строки / разделителя", "Font for this row / separator"),
                                fontDropdownOpen && fontDropdownForRow, inspectorHits);
                        cy += 17;

                        g.drawString(font, "FSz:", ix, cy + 3, MUTED, false);
                        int rfsX = ix + 24;
                        int rfsW = Math.max(44, iw - 24);
                        drawDockBtn(g, font, mx, my, rfsX, cy, 14, 14, "-", "step:r_fontSize:-1",
                                tr("Уменьшить шрифт строки/разделителя", "Decrease row/separator font size"), false, inspectorHits);
                        drawField(g, font, mx, my, rfsX + 15, cy, Math.max(18, rfsW - 30), "r_fontSize",
                                sr.fontSize > 0 ? Integer.toString(sr.fontSize) : "auto", inspectorHits);
                        drawDockBtn(g, font, mx, my, rfsX + rfsW - 14, cy, 14, 14, "+", "step:r_fontSize:1",
                                tr("Увеличить шрифт строки/разделителя", "Increase row/separator font size"), false, inspectorHits);
                        cy += 17;
                    }
                    if (sr.kind == ListElement.RowKind.NORMAL) {
                        StringBuilder boxBadge = new StringBuilder();
                        if (sr.leftBox.enabled) boxBadge.append("L");
                        if (sr.midBox.enabled) boxBadge.append(boxBadge.isEmpty() ? "M" : "·M");
                        if (sr.rightBox.enabled) boxBadge.append(boxBadge.isEmpty() ? "R" : "·R");
                        String modLbl = tr("✦ Визуал строки и боксы", "✦ Row Visual & Boxes")
                                + (boxBadge.isEmpty() ? "" : " [" + boxBadge + "]");
                        drawDockBtn(g, font, mx, my, ix, cy, iw, 15, modLbl, "lrow:open_modal",
                                tr("Открыть отдельное окно: фон/градиент/рамка/акцент строки, 3 колонки и боксы Лево/Центр/Право",
                                        "Open dedicated popup: row bg/grad/border/accent, 3 columns and Left/Mid/Right boxes"),
                                rowModalOpen || sr.hasCustomVisual(), inspectorHits);
                        cy += 18;

                        g.drawString(font, "Mid:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 24, cy, iw - 24, "r_mid", sr.midText, inspectorHits) + 3;

                        g.drawString(font, "Rgt:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 24, cy, iw - 24, "r_right", sr.rightText, inspectorHits) + 3;

                        g.drawString(font, "Ico:", ix, cy + 3, MUTED, false);
                        drawField(g, font, mx, my, ix + 22, cy, half - 22, "r_icon", sr.icon, inspectorHits);
                        g.drawString(font, "Hd:", ix + half + 4, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + half + 22, cy, half - 18, "r_head", sr.head, inspectorHits) + 3;

                        g.drawString(font, "Bdg:", ix, cy + 3, MUTED, false);
                        drawField(g, font, mx, my, ix + 24, cy, half - 24, "r_badge", sr.badge, inspectorHits);
                        g.drawString(font, "Bar:", ix + half + 4, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + half + 26, cy, half - 22, "r_bar", sr.barSpec, inspectorHits) + 3;

                        g.drawString(font, "Btn:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 24, cy, iw - 24, "r_btn", sr.buttonLabel, inspectorHits) + 3;

                        g.drawString(font, "Run:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 24, cy, iw - 24, "r_run", sr.runAction, inspectorHits) + 3;

                        g.drawString(font, "HSnd:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 28, cy, iw - 28, "r_hsnd", sr.hoverSound, inspectorHits) + 3;

                        g.drawString(font, "OnHv:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 28, cy, iw - 28, "r_hrun", sr.hoverRun, inspectorHits) + 3;

                        g.drawString(font, "Tip:", ix, cy + 3, MUTED, false);
                        cy = drawField(g, font, mx, my, ix + 24, cy, iw - 24, "r_tooltip", sr.tooltip, inspectorHits) + 3;

                        drawDockBtn(g, font, mx, my, ix, cy, iw, 13, "Row Keep Open", "lrow:keep",
                                tr("Не закрывать экран при клике по этой строке", "Keep screen open on row click"),
                                sr.keepOpen, inspectorHits);
                        cy += 15;
                    }
                }
            }
        }

        g.fill(ix, cy, ix + iw, cy + 1, EDGE);
        cy += 4;

        // 4.5. Дизайн (Ванила / NanoVG), Шрифт, Выравнивание (H/V) и Перенос текста
        cy = drawStyleFontAlignSection(g, font, mx, my, ix, cy, iw, n);

        g.fill(ix, cy, ix + iw, cy + 1, EDGE);
        cy += 4;

        // 5. Действие клика (Run / Function / Close), Звук/действие наведения, Тултип, Клавиша, Keep Open, Hidden
        g.drawString(font, "Run:", ix, cy + 3, MUTED, false);
        cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "runAction", n.runAction, inspectorHits) + 3;

        g.drawString(font, "HSnd:", ix, cy + 3, MUTED, false);
        cy = drawField(g, font, mx, my, ix + 28, cy, iw - 28, "hoverSound", n.hoverSound, inspectorHits) + 3;

        g.drawString(font, "OnHv:", ix, cy + 3, MUTED, false);
        cy = drawField(g, font, mx, my, ix + 28, cy, iw - 28, "hoverRun", n.hoverRun, inspectorHits) + 3;

        g.drawString(font, "Tip:", ix, cy + 3, MUTED, false);
        cy = drawField(g, font, mx, my, ix + 26, cy, iw - 26, "tooltip", n.tooltip, inspectorHits) + 3;

        g.drawString(font, "Key:", ix, cy + 3, MUTED, false);
        drawField(g, font, mx, my, ix + 26, cy, half - 26, "hotkey", n.hotkey, inspectorHits);
        drawDockBtn(g, font, mx, my, ix + half + 4, cy, half, 14, "Keep Open", "tog:keepOpen", null, n.keepOpen, inspectorHits);
        cy += 17;

        int fThird = (iw - 4) / 3;
        drawDockBtn(g, font, mx, my, ix, cy, fThird, 14, "Hidden", "tog:scriptHidden",
                tr("Скрыть элемент при старте экрана (флаг hidden в скрипте)", "Start element hidden in script"),
                n.scriptHidden, inspectorHits);
        drawDockBtn(g, font, mx, my, ix + fThird + 2, cy, fThird, 14, "Disab", "tog:scriptDisabled",
                tr("Неактивный элемент при старте (флаг disabled в скрипте)", "Start element disabled in script"),
                n.scriptDisabled, inspectorHits);
        drawDockBtn(g, font, mx, my, ix + (fThird + 2) * 2, cy, iw - (fThird + 2) * 2, 14, tr("🔒 Блок.", "🔒 Lock"), "layer:lock_sel",
                tr("Заблокировать перемещение мышкой на холсте", "Lock dragging on canvas"),
                n.editorLocked, inspectorHits);
        cy += 18;

        int contentH = (cy + inspectorDock.scroll) - (topY + 2);
        inspectorDock.maxScroll = Math.max(0, contentH - viewH + 6);
        inspectorDock.scroll = Math.max(0, Math.min(inspectorDock.scroll, inspectorDock.maxScroll));
        g.disableScissor();
    }

    private static int drawBoxStyleSection(GuiGraphics g, Font font, int mx, int my,
                                           int ix, int cy, int iw, GuiNode n, boolean isBox) {
        int tabW = (iw - 4) / 3;
        drawDockBtn(g, font, mx, my, ix, cy, tabW, 13, isBox ? tr("Цвет", "Fill") : tr("Фон", "Bg"), "ctarg:0", null, colorTarget == 0, inspectorHits);
        drawDockBtn(g, font, mx, my, ix + tabW + 2, cy, tabW, 13, tr("Град.", "Grad"), "ctarg:1", null, colorTarget == 1, inspectorHits);
        drawDockBtn(g, font, mx, my, ix + (tabW + 2) * 2, cy, iw - (tabW + 2) * 2, 13, tr("Рамка", "Bord"), "ctarg:2", null, colorTarget == 2, inspectorHits);
        cy += 15;

        String cField = colorTarget == 0 ? (isBox ? "color" : "styleBg") : (colorTarget == 1 ? "boxGrad" : "boxBorder");
        int cVal = colorTarget == 0 ? (isBox ? n.color : n.styleBg) : (colorTarget == 1 ? n.boxGrad : n.boxBorder);
        cy = drawColorSection(g, font, mx, my, ix, cy, iw, cField, cVal) + 3;

        cy = drawStepperRow(g, font, mx, my, ix, cy, iw, "Rad", "boxRadius", n.boxRadius, "Brd", "boxBorderW", n.boxBorderW) + 3;

        int third = (iw - 4) / 3;
        drawDockBtn(g, font, mx, my, ix, cy, third, 14, "Shadow", "tog:shadow", null, n.shadow, inspectorHits);
        drawDockBtn(g, font, mx, my, ix + third + 2, cy, third, 14, "Blur", "tog:blur", null, n.boxBlur, inspectorHits);
        drawDockBtn(g, font, mx, my, ix + (third + 2) * 2, cy, iw - (third + 2) * 2, 14,
                n.boxHoriz ? "Horiz" : "Vert", "tog:boxHoriz", null, n.boxHoriz, inspectorHits);
        return cy + 17;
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

    private static int drawStyleFontAlignSection(GuiGraphics g, Font font, int mx, int my,
                                                   int ix, int cy, int iw, GuiNode n) {
        boolean supportsDesign = !"text".equals(n.kind) && !"image".equals(n.kind)
                && !"entity".equals(n.kind) && !"player".equals(n.kind) && !"raw".equals(n.kind);
        boolean hasText = "text".equals(n.kind) || "button".equals(n.kind) || "bar".equals(n.kind)
                || "input".equals(n.kind) || "slider".equals(n.kind) || "toggle".equals(n.kind)
                || "list".equals(n.kind) || ("slot".equals(n.kind) && n.slotContent == SlotElement.Content.TEXT);

        if ("raw".equals(n.kind)) {
            return cy;
        }
        if (supportsDesign) {
            g.drawString(font, tr("Дизайн:", "Design:"), ix, cy + 3, MUTED, false);
            int bw = (iw - 44) / 2;
            boolean isNvg = "nanovg".equals(n.design);
            drawDockBtn(g, font, mx, my, ix + 42, cy, bw, 13, tr("Ванила", "Vanilla"), "design:vanilla",
                    tr("Классический стиль Minecraft", "Classic Minecraft style"), !isNvg, inspectorHits);
            drawDockBtn(g, font, mx, my, ix + 44 + bw, cy, iw - 44 - bw, 13, "NanoVG", "design:nanovg",
                    tr("Современный векторный стиль NanoVG", "Modern vector NanoVG style"), isNvg, inspectorHits);
            cy += 16;
        }
        if (hasText) {
            g.drawString(font, tr("Шрифт:", "Font:"), ix, cy + 3, MUTED, false);
            String fLbl = NanoVgEngine.shortFontLabel(n.font) + " ▾";
            int fx = ix + 40;
            int fw = Math.max(40, iw - 40);
            drawDockBtn(g, font, mx, my, fx, cy, fw, 14, fLbl, "font_drop:" + fx + ":" + (cy + 15) + ":" + fw,
                    tr("Выбрать ванильный или загруженный .ttf/.otf шрифт", "Select vanilla or custom .ttf/.otf font"),
                    fontDropdownOpen, inspectorHits);
            cy += 17;

            g.drawString(font, tr("Разм:", "Size:"), ix, cy + 3, MUTED, false);
            int fsX = ix + 40;
            int fsW = Math.max(44, iw - 40);
            drawDockBtn(g, font, mx, my, fsX, cy, 14, 14, "-", "step:fontSize:-1",
                    tr("Уменьшить размер шрифта", "Decrease font size"), false, inspectorHits);
            drawField(g, font, mx, my, fsX + 15, cy, Math.max(18, fsW - 30), "fontSize",
                    Integer.toString(n.fontSize > 0 ? n.fontSize : 10), inspectorHits);
            drawDockBtn(g, font, mx, my, fsX + fsW - 14, cy, 14, 14, "+", "step:fontSize:1",
                    tr("Увеличить размер шрифта", "Increase font size"), false, inspectorHits);
            cy += 16;

            if (!"list".equals(n.kind)) {
                g.drawString(font, "H:", ix, cy + 3, MUTED, false);
                int hbW = 15;
                int hx = ix + 13;
                drawDockBtn(g, font, mx, my, hx, cy, hbW, 13, "◀", "ha:0", tr("Выравнивание влево", "Align Left"), n.hAlign == ScreenMeta.ALIGN_LEFT, inspectorHits);
                drawDockBtn(g, font, mx, my, hx + hbW + 1, cy, hbW, 13, "▬", "ha:1", tr("Выравнивание по центру", "Align Center"), n.hAlign == ScreenMeta.ALIGN_CENTER, inspectorHits);
                drawDockBtn(g, font, mx, my, hx + (hbW + 1) * 2, cy, hbW, 13, "▶", "ha:2", tr("Выравнивание вправо", "Align Right"), n.hAlign == ScreenMeta.ALIGN_RIGHT, inspectorHits);

                int vx0 = hx + (hbW + 1) * 3 + 5;
                g.drawString(font, "V:", vx0, cy + 3, MUTED, false);
                int vx = vx0 + 13;
                drawDockBtn(g, font, mx, my, vx, cy, hbW, 13, "▲", "va:0", tr("Выравнивание вверх", "Align Top"), n.vAlign == ScreenMeta.VALIGN_TOP, inspectorHits);
                drawDockBtn(g, font, mx, my, vx + hbW + 1, cy, hbW, 13, "═", "va:1", tr("Выравнивание по центру", "Align Middle"), n.vAlign == ScreenMeta.VALIGN_MIDDLE, inspectorHits);
                drawDockBtn(g, font, mx, my, vx + (hbW + 1) * 2, cy, hbW, 13, "▼", "va:2", tr("Выравнивание вниз", "Align Bottom"), n.vAlign == ScreenMeta.VALIGN_BOTTOM, inspectorHits);
                cy += 16;
            }

            g.drawString(font, tr("Перенос:", "Wrap:"), ix, cy + 3, MUTED, false);
            int togW = 30;
            boolean wrapOn = n.wrapWidth > 0;
            drawDockBtn(g, font, mx, my, ix + 44, cy, togW, 14, wrapOn ? tr("Вкл", "On") : tr("Выкл", "Off"), "tog:wrapWidth",
                    tr("Включить / выключить перенос строк по ширине в пикселях", "Toggle word-wrap boundary in pixels"),
                    wrapOn, inspectorHits);
            int stpX = ix + 46 + togW;
            int stpW = Math.max(44, iw - 46 - togW);
            drawDockBtn(g, font, mx, my, stpX, cy, 12, 14, "-", "step:wrapWidth:-1", null, false, inspectorHits);
            drawField(g, font, mx, my, stpX + 13, cy, Math.max(18, stpW - 26), "wrapWidth",
                    wrapOn ? Integer.toString(n.wrapWidth) : "0", inspectorHits);
            drawDockBtn(g, font, mx, my, stpX + stpW - 12, cy, 12, 14, "+", "step:wrapWidth:1", null, false, inspectorHits);
            cy += 16;
        }

        // UI Animations & Select Menus (v1.2.3)
        int dropW = Math.max(40, iw - 40);
        g.drawString(font, tr("Навед:", "Hover:"), ix, cy + 3, MUTED, false);
        String hLbl = (n.hoverAnim.isEmpty() ? tr("нет", "none") : n.hoverAnim) + " ▾";
        drawDockBtn(g, font, mx, my, ix + 40, cy, dropW, 13, hLbl,
                "anim_drop:hover:" + (ix + 40) + ":" + (cy + 14) + ":" + Math.max(115, dropW),
                tr("Выбрать анимацию при наведении (с превью при наведении)", "Select hover animation (with live preview)"),
                !n.hoverAnim.isEmpty() || "hover".equals(animDropdownCat), inspectorHits);
        cy += 15;

        g.drawString(font, tr("Появл:", "Enter:"), ix, cy + 3, MUTED, false);
        String eLbl = (n.enterAnim.isEmpty() ? tr("нет", "none") : n.enterAnim) + " ▾";
        int repW = 15;
        int eDropW = Math.max(24, iw - 40 - repW - 2);
        drawDockBtn(g, font, mx, my, ix + 40, cy, eDropW, 13, eLbl,
                "anim_drop:enter:" + (ix + 40) + ":" + (cy + 14) + ":" + Math.max(115, eDropW),
                tr("Выбрать анимацию появления при открытии экрана/HUD", "Select entrance animation on open"),
                !n.enterAnim.isEmpty() || "enter".equals(animDropdownCat), inspectorHits);
        drawDockBtn(g, font, mx, my, ix + iw - repW, cy, repW, 13, "▶", "anim:replay",
                tr("Проиграть анимацию появления", "Replay entrance animation"), false, inspectorHits);
        cy += 15;

        g.drawString(font, tr("Вылет:", "Exit:"), ix, cy + 3, MUTED, false);
        String xLbl = (n.exitAnim.isEmpty() ? tr("нет", "none") : n.exitAnim) + " ▾";
        drawDockBtn(g, font, mx, my, ix + 40, cy, eDropW, 13, xLbl,
                "anim_drop:exit:" + (ix + 40) + ":" + (cy + 14) + ":" + Math.max(115, eDropW),
                tr("Выбрать анимацию вылета/исчезновения при закрытии экрана", "Select exit/fly-out animation on close"),
                !n.exitAnim.isEmpty() || "exit".equals(animDropdownCat), inspectorHits);
        drawDockBtn(g, font, mx, my, ix + iw - repW, cy, repW, 13, "◀", "anim:replay_exit",
                tr("Проиграть анимацию вылета", "Replay exit animation"), false, inspectorHits);
        cy += 15;

        g.drawString(font, tr("Цикл:", "Idle:"), ix, cy + 3, MUTED, false);
        String iLbl = (n.idleAnim.isEmpty() ? tr("нет", "none") : n.idleAnim) + " ▾";
        drawDockBtn(g, font, mx, my, ix + 40, cy, dropW, 13, iLbl,
                "anim_drop:idle:" + (ix + 40) + ":" + (cy + 14) + ":" + Math.max(115, dropW),
                tr("Выбрать постоянную фоновую анимацию", "Select continuous idle animation"),
                !n.idleAnim.isEmpty() || "idle".equals(animDropdownCat), inspectorHits);
        cy += 15;

        if ("list".equals(n.kind)) {
            g.drawString(font, tr("Список:", "Rows:"), ix, cy + 3, MUTED, false);
            String lLbl = (n.listAnim.isEmpty() ? tr("нет", "none") : n.listAnim) + " ▾";
            drawDockBtn(g, font, mx, my, ix + 40, cy, dropW, 13, lLbl,
                    "anim_drop:list:" + (ix + 40) + ":" + (cy + 14) + ":" + Math.max(115, dropW),
                    tr("Выбрать анимацию перетекания строк списка", "Select list row transition animation"),
                    !n.listAnim.isEmpty() || "list".equals(animDropdownCat), inspectorHits);
            cy += 15;
        }

        if (hasText) {
            g.drawString(font, tr("Текст:", "Text:"), ix, cy + 3, MUTED, false);
            String tLbl = (n.textAnim.isEmpty() ? tr("нет", "none") : n.textAnim) + " ▾";
            drawDockBtn(g, font, mx, my, ix + 40, cy, eDropW, 13, tLbl,
                    "anim_drop:text:" + (ix + 40) + ":" + (cy + 14) + ":" + Math.max(122, eDropW),
                    tr("Анимация самого текста (печатание, волна, глитч, радуга и др.)", "Text animation (typewriter, wave, glitch, rainbow, etc.)"),
                    !n.textAnim.isEmpty() || "text".equals(animDropdownCat), inspectorHits);
            drawDockBtn(g, font, mx, my, ix + iw - repW, cy, repW, 13, "▶", "anim:replay_text",
                    tr("Перезапустить анимацию текста", "Replay text animation"), false, inspectorHits);
            cy += 15;
            if (!n.textAnim.isEmpty()) {
                g.drawString(font, tr("Скор:", "Spd:"), ix, cy + 3, MUTED, false);
                int spW = Math.max(30, (iw - 40 - 44));
                drawField(g, font, mx, my, ix + 40, cy, spW, "textSpeed", fmtNum(n.textSpeed), inspectorHits);
                drawDockBtn(g, font, mx, my, ix + 42 + spW, cy, iw - 42 - spW, 14, tr("Цикл", "Loop"), "tog:textLoop",
                        tr("Зациклить печатание / декодирование текста", "Loop typewriter / decode text animation"),
                        n.textLoop, inspectorHits);
                cy += 16;
            }
        }

        g.drawString(font, tr("Сглаж:", "Ease:"), ix, cy + 3, MUTED, false);
        String easeShown = (n.animEase.isEmpty() ? "ease_out" : n.animEase) + " ▾";
        drawDockBtn(g, font, mx, my, ix + 40, cy, dropW, 13, easeShown,
                "anim_drop:ease:" + (ix + 40) + ":" + (cy + 14) + ":" + Math.max(115, dropW),
                tr("Кривая плавности анимации (easing)", "Animation easing curve"),
                !n.animEase.isEmpty() || "ease".equals(animDropdownCat), inspectorHits);
        cy += 16;

        // Текстовые/числовые поля настройки длительности и силы анимации
        int halfW = Math.max(40, (iw - 6) / 2);
        int rxCol = ix + halfW + 6;
        g.drawString(font, tr("Появл мс", "In ms"), ix, cy, MUTED, false);
        g.drawString(font, tr("Вылет мс", "Out ms"), rxCol, cy, MUTED, false);
        cy += 10;
        drawField(g, font, mx, my, ix, cy, halfW, "animInMs", Integer.toString(n.animInMs), inspectorHits);
        drawField(g, font, mx, my, rxCol, cy, halfW, "animOutMs", Integer.toString(n.animOutMs), inspectorHits);
        cy += 16;

        g.drawString(font, tr("Навед мс", "Hov ms"), ix, cy, MUTED, false);
        g.drawString(font, tr("Задерж мс", "Delay ms"), rxCol, cy, MUTED, false);
        cy += 10;
        drawField(g, font, mx, my, ix, cy, halfW, "animHoverMs", Integer.toString(n.animHoverMs), inspectorHits);
        drawField(g, font, mx, my, rxCol, cy, halfW, "animDelayMs", Integer.toString(n.animDelayMs), inspectorHits);
        cy += 16;

        g.drawString(font, tr("Сила:", "Amp:"), ix, cy + 3, MUTED, false);
        drawField(g, font, mx, my, ix + 40, cy, Math.max(40, iw - 40), "animAmp", fmtNum(n.animAmp), inspectorHits);
        cy += 16;

        // Опциональная индивидуальная сила для каждой анимации (пусто = общая Сила)
        g.drawString(font, tr("Сила отд. (опц.):", "Per-anim amp (opt):"), ix, cy, MUTED, false);
        cy += 10;
        int qw = Math.max(24, (iw - 9) / 4);
        g.drawString(font, tr("Нав", "Hov"), ix, cy, MUTED, false);
        g.drawString(font, tr("Появ", "In"), ix + (qw + 3), cy, MUTED, false);
        g.drawString(font, tr("Выл", "Out"), ix + (qw + 3) * 2, cy, MUTED, false);
        g.drawString(font, tr("Цикл", "Idl"), ix + (qw + 3) * 3, cy, MUTED, false);
        cy += 9;
        drawField(g, font, mx, my, ix, cy, qw, "hoverAmp", n.hoverAmp > 0.01f ? fmtNum(n.hoverAmp) : "", inspectorHits);
        drawField(g, font, mx, my, ix + (qw + 3), cy, qw, "enterAmp", n.enterAmp > 0.01f ? fmtNum(n.enterAmp) : "", inspectorHits);
        drawField(g, font, mx, my, ix + (qw + 3) * 2, cy, qw, "exitAmp", n.exitAmp > 0.01f ? fmtNum(n.exitAmp) : "", inspectorHits);
        drawField(g, font, mx, my, ix + (qw + 3) * 3, cy, iw - (qw + 3) * 3, "idleAmp", n.idleAmp > 0.01f ? fmtNum(n.idleAmp) : "", inspectorHits);
        cy += 16;
        return cy;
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
            int trackH = Math.max(12, dh - 6);
            int thumbH = Math.max(10, trackH * vis / Math.max(1, fonts.size()));
            int thumbY = dy + 3 + (trackH - thumbH) * fontDropScroll / Math.max(1, fontDropMaxScroll);
            g.fill(dx + dw - 3, thumbY, dx + dw - 1, thumbY + thumbH, ACCENT);
        }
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
            int sbH = Math.max(10, Math.round((vis / (float) opts.size()) * (dh - 4)));
            int sbY = dy + 2 + Math.round((animDropScroll / (float) animDropMaxScroll) * (dh - 4 - sbH));
            g.fill(dx + dw - 3, sbY, dx + dw - 1, sbY + sbH, EDGE_HOT);
        }

        // Короткое всплывающее окно живого превью при наведении на вариант в селект-меню
        if (hoveredOpt != null) {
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
        if (focused) {
            activeField.render(g, font, x, y, fw, 14, true, "", 0xFF0B1018, GOLD, GOLD, MUTED);
            acX = x;
            acY = y + 15;
            acW = Math.max(150, fw + (expandable ? 15 : 0));
        } else {
            g.fill(x, y, x + fw, y + 14, 0xFF0B1018);
            border(g, x, y, fw, 14, hot ? ACCENT : EDGE);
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
            case "hoverSound", "r_hsnd" -> ClientResourceCatalog.Kind.SOUND;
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
            for (var seq : font.split(net.minecraft.network.chat.Component.literal(line), Math.max(40, pvW - 8))) {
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

        // Живое 1-в-1 интерактивное превью именно этой строки через ElementRenderer (можно тягать виджеты мышкой!)
        int pvX = rmX + 10;
        int pvY = rmY + 25;
        int pvW = rmW - 20;
        int rawRowH = sr.customHeight > 0 ? sr.customHeight : n.listRowHeight;
        int rowH = rowModalTab == 4 ? Math.min(54, Math.max(30, rawRowH)) : Math.min(36, Math.max(18, rawRowH));
        int pvH = rowH + 10;
        rmPvRowX = pvX + 4;
        rmPvRowY = pvY + 4;
        rmPvRowW = pvW - 8;
        rmPvRowH = rowH;
        NanoVgEngine.nvgFillRoundedSolid(g, pvX, pvY, pvW, pvH, 5f, 0xFF0A0F18);
        NanoVgEngine.nvgStrokeRoundedRect(g, pvX, pvY, pvW, pvH, 5f, 1.0f, rowModalTab == 4 ? ACCENT : EDGE_HOT, EDGE_HOT);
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
                new Layout(rmPvRowX, rmPvRowY, rmPvRowW, rowH + 2, Anchor.TOP_LEFT, n.color, 0),
                pvHdr, false, n.listSelect, false, rowH, 0, (float) n.listScale, n.listAlign,
                0, 0, "", "", List.of(pvRow));
        g.enableScissor(pvX + 1, pvY + 1, pvX + pvW - 1, pvY + pvH - 1);
        ElementRenderer.render(g, font, pvList, viewX + viewW, viewY + viewH, mx, my, 0);
        if (rowModalTab == 4 && !sr.widgets.isEmpty()) {
            selectedRowWidgetIdx = Math.max(0, Math.min(selectedRowWidgetIdx, sr.widgets.size() - 1));
            for (int wi = 0; wi < sr.widgets.size(); wi++) {
                RowWidgetNode rw = sr.widgets.get(wi);
                int wx = rmPvRowX + rw.x;
                int wy = rmPvRowY + rw.y;
                boolean isSel = wi == selectedRowWidgetIdx;
                border(g, wx - 1, wy - 1, rw.w + 2, rw.h + 2, isSel ? GOLD : 0x6638BDF8);
                if (isSel) {
                    g.fill(wx - 2, wy - 2, wx + 1, wy + 1, GOLD);
                    g.fill(wx + rw.w - 1, wy + rw.h - 1, wx + rw.w + 2, wy + rw.h + 2, GOLD);
                }
            }
        }
        g.disableScissor();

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
                            String aKey = "stu:" + activeScreenIdx + ":" + sel.id + ":" + sel.kind + ":" + sel.x + ":" + sel.y;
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

        // 0.5. Плавающее модальное окно визуальной настройки строки списка, боксов и виджетов
        if (rowModalOpen) {
            if (!hover(mx, my, rmX, rmY, rmW, rmH)) {
                rowModalOpen = false;
                return true;
            }
            // Интерактивное перетаскивание виджетов прямо на превью строки сверху
            GuiNode selModal = selectedNode();
            if (rowModalTab == 4 && selModal != null && "list".equals(selModal.kind)
                    && hover(mx, my, rmPvRowX - 4, rmPvRowY - 4, rmPvRowW + 8, rmPvRowH + 8)) {
                ListRowNode sr = selectedListRow(selModal);
                if (sr != null && !sr.widgets.isEmpty()) {
                    for (int wi = sr.widgets.size() - 1; wi >= 0; wi--) {
                        RowWidgetNode rw = sr.widgets.get(wi);
                        int wx = rmPvRowX + rw.x;
                        int wy = rmPvRowY + rw.y;
                        if (hover(mx, my, wx - 2, wy - 2, rw.w + 4, rw.h + 4)) {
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
                return clickDock(inspectorDock, inspectorHits, doc, mx, my, button);
            }
            if (layersDock.open && hover(mx, my, layersDock.x, layersDock.y, layersDock.w, layersDock.currentH())) {
                return clickLayersDock(doc, mx, my);
            }
            if (paletteDock.open && hover(mx, my, paletteDock.x, paletteDock.y, paletteDock.w, paletteDock.currentH())) {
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
        boolean belowHdr = my >= dock.y + 18;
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
        if (my < dock.y + 18) {
            dragMode = DragMode.DOCK_MOVE;
            draggedDock = dock;
            dragStartMouseX = mx - dock.x;
            dragStartMouseY = my - dock.y;
            return true;
        }
        return true;
    }

    private static boolean clickLayersDock(ScriptDocument doc, int mx, int my) {
        if (tryStartDockResize(layersDock, mx, my)) {
            return true;
        }
        for (HitBtn hit : layerBtnHits) {
            if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                handleActionId(doc, hit.id);
                return true;
            }
        }
        ParsedScreenBlock scr = activeScreen();
        if (scr != null && !layersDock.collapsed) {
            if (layersDock.maxHorizScroll > 0 && layersHBarW > 0
                    && hover(mx, my, layersHBarX, layersHBarY - 1, layersHBarW, 8)) {
                dragMode = DragMode.LAYERS_HSCROLL;
                layersHGrab = (mx >= layersHThumbX && mx <= layersHThumbX + layersHThumbW)
                        ? (mx - layersHThumbX) : (layersHThumbW / 2);
                applyLayersHScrollFromMouse(mx);
                return true;
            }
            for (LayerRowHit row : layerRowHits) {
                if (hover(mx, my, row.x, row.y, row.w, row.h)) {
                    GuiNode n = scr.nodes.get(row.nodeIndex);
                    if (mx >= row.eyeX - 1 && mx < row.eyeX + 10) {
                        n.editorVisible = !n.editorVisible;
                        return true;
                    }
                    if (mx >= row.lockX - 1 && mx < row.lockX + 10) {
                        n.editorLocked = !n.editorLocked;
                        return true;
                    }
                    if (mx >= row.upX - 1 && mx < row.upX + 10) {
                        moveNodeInStack(doc, scr, row.nodeIndex, true);
                        return true;
                    }
                    if (mx >= row.downX - 1 && mx < row.downX + 10) {
                        moveNodeInStack(doc, scr, row.nodeIndex, false);
                        return true;
                    }
                    selectNode(doc, row.nodeIndex);
                    return true;
                }
            }
        }
        return clickDock(layersDock, List.of(), doc, mx, my, 0);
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

    public static boolean mouseDragged(Font font, int mx, int my, int button) {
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
        if (dragMode == DragMode.ROW_WIDGET_MOVE) {
            RowWidgetNode rw = selectedRowWidget(selectedNode());
            if (rw != null) {
                rw.x = dragStartX + (mx - dragStartMouseX);
                rw.y = dragStartY + (my - dragStartMouseY);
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
        if (cpDragZone != 0) {
            cpDragZone = 0;
            syncLiveIfNeeded(doc);
            return true;
        }
        activeField.mouseReleased();
        expandedInput.mouseReleased();
        if (dragMode != DragMode.NONE) {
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
                if (Screen.hasShiftDown()) {
                    layersDock.horizScroll = Math.max(0, Math.min(layersDock.maxHorizScroll, layersDock.horizScroll + step));
                } else {
                    layersDock.scroll = Math.max(0, Math.min(layersDock.maxScroll, layersDock.scroll + step));
                }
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
                if (!fieldUndoPushed) {
                    pushUndo();
                    fieldUndoPushed = true;
                }
                applyFieldLive(focusedField, activeField.value());
                refreshFieldAutocomplete();
            }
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
        boolean ctrl = Screen.hasControlDown();
        boolean shift = Screen.hasShiftDown();
        boolean alt = Screen.hasAltDown();

        if (ClientUiSettings.matches("undo", key, ctrl, shift, alt) || (ctrl && !shift && key == GLFW.GLFW_KEY_Z)) {
            undo(doc);
            return true;
        }
        if (ClientUiSettings.matches("redo", key, ctrl, shift, alt) || (ctrl && key == GLFW.GLFW_KEY_Y) || (ctrl && shift && key == GLFW.GLFW_KEY_Z)) {
            redo(doc);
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
                if (!fieldUndoPushed) {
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
            String aKey = "stu:" + activeScreenIdx + ":" + sel.id + ":" + sel.kind + ":" + sel.x + ":" + sel.y;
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
                animExitTestDurMs = Math.max(60, sel.animOutMs);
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
                nw.x = Math.min(Math.max(4, sr.widgets.size() * 14 + 6), Math.max(8, rmPvRowW - nw.w - 4));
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
                case "shadow" -> sel.shadow = !sel.shadow;
                case "blur" -> sel.boxBlur = !sel.boxBlur;
                case "boxHoriz" -> sel.boxHoriz = !sel.boxHoriz;
                case "barSmooth" -> sel.barSmooth = !sel.barSmooth;
                case "barTrail" -> sel.barTrail = !sel.barTrail;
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
                sel.barDir = dirs[(sel.barDir.ordinal() + 1) % dirs.length];
            } else if ("slotContent".equals(what)) {
                SlotElement.Content[] cs = SlotElement.Content.values();
                sel.slotContent = cs[(sel.slotContent.ordinal() + 1) % cs.length];
            }
            syncLiveIfNeeded(doc);
            return;
        }

        switch (id) {
            case "node:copy" -> copySelectedNodes();
            case "node:paste" -> pasteNodes(doc);
            case "layer:hleft" -> layersDock.horizScroll = Math.max(0, layersDock.horizScroll - 24);
            case "layer:hright" -> layersDock.horizScroll = Math.min(layersDock.maxHorizScroll, layersDock.horizScroll + 24);
            case "scr:prev" -> {
                if (!screens.isEmpty()) {
                    activeScreenIdx = (activeScreenIdx - 1 + screens.size()) % screens.size();
                    selectedNodeIdx = -1;
                    layerFilter = null;
                    undoStack.clear();
                    redoStack.clear();
                }
            }
            case "scr:next" -> {
                if (!screens.isEmpty()) {
                    activeScreenIdx = (activeScreenIdx + 1) % screens.size();
                    selectedNodeIdx = -1;
                    layerFilter = null;
                    undoStack.clear();
                    redoStack.clear();
                }
            }
            case "scr:drop" -> screenDropdownOpen = !screenDropdownOpen;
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
            case "scr:mode_gui" -> {
                if (scr != null && (scr.isHud || scr.isWorldScreen)) {
                    scr.isHud = false;
                    scr.isWorldScreen = false;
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
                if (scr != null && (!scr.isHud || scr.isWorldScreen)) {
                    scr.isHud = true;
                    scr.isWorldScreen = false;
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
                    scr.vanillaReplace = switch (scr.vanillaReplace) {
                        case "" -> "pause";
                        case "pause" -> "chat";
                        case "chat" -> "inventory";
                        case "inventory" -> "tab";
                        default -> "";
                    };
                    if ("tab".equals(scr.vanillaReplace)) {
                        scr.isHud = true;
                        scr.targetClause = "for player";
                    } else if (!scr.vanillaReplace.isEmpty()) {
                        scr.isHud = false;
                        scr.targetClause = "to player";
                    }
                    dirtyOnCanvas = true;
                    ClientToasts.push(scr.vanillaReplace.isEmpty()
                            ? tr("&7Привязка к ванильному UI снята", "&7Vanilla UI binding cleared")
                            : tr("&aПривязка к ванильному UI: &e" + scr.vanillaReplace + " &7(примените в скрипт)",
                                    "&aVanilla UI binding: &e" + scr.vanillaReplace + " &7(apply to script)"));
                }
            }
            case "scr:vanilla_preset" -> {
                String targetKind = (scr != null && !scr.vanillaReplace.isEmpty()) ? scr.vanillaReplace : "pause";
                createVanillaReplacementPreset(doc, targetKind);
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
        if ("scr_title".equals(field)) return scr == null ? "" : scr.title;
        if ("scr_target".equals(field)) return scr == null ? "" : scr.targetClause;
        if ("ws_pos".equals(field)) return scr == null ? "" : scr.worldPosClause;
        if ("ws_rot".equals(field)) return scr == null ? "" : scr.worldRotClause;
        if ("ws_size".equals(field)) return scr == null ? "3x2" : (fmtNum(scr.worldWidth) + "x" + fmtNum(scr.worldHeight));
        if ("ws_res".equals(field)) return scr == null ? "360x240" : (scr.worldResW + "x" + scr.worldResH);
        if ("ws_dist".equals(field)) return scr == null ? "10" : fmtNum(scr.worldDistance);
        if ("ws_spin".equals(field)) return scr == null ? "45" : fmtNum(scr.worldSpinSpeed);
        if ("scr_anim_in".equals(field)) return scr == null ? "320" : Integer.toString(scr.animInMs);
        if ("scr_anim_out".equals(field)) return scr == null ? "260" : Integer.toString(scr.animOutMs);
        if ("scr_anim_amp".equals(field)) return scr == null ? "1" : fmtNum(scr.animAmp);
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
            case "hoverRun" -> n.hoverRun;
            case "tooltip" -> n.tooltip;
            case "hotkey" -> n.hotkey;
            case "animInMs" -> Integer.toString(n.animInMs);
            case "animOutMs" -> Integer.toString(n.animOutMs);
            case "animHoverMs" -> Integer.toString(n.animHoverMs);
            case "animDelayMs" -> Integer.toString(n.animDelayMs);
            case "animAmp" -> fmtNum(n.animAmp);
            case "hoverAmp" -> n.hoverAmp > 0.01f ? fmtNum(n.hoverAmp) : "";
            case "enterAmp" -> n.enterAmp > 0.01f ? fmtNum(n.enterAmp) : "";
            case "exitAmp" -> n.exitAmp > 0.01f ? fmtNum(n.exitAmp) : "";
            case "idleAmp" -> n.idleAmp > 0.01f ? fmtNum(n.idleAmp) : "";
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
        GuiNode n = selectedNode();
        if (n == null) return;
        switch (field) {
            case "id" -> n.id = raw.strip().replace(' ', '_');
            case "layer" -> n.layer = parseIntSafe(raw, n.layer);
            case "x" -> n.x = parseIntSafe(raw, n.x);
            case "y" -> n.y = parseIntSafe(raw, n.y);
            case "w" -> n.w = Math.max("text".equals(n.kind) ? 0 : 1, parseIntSafe(raw, n.w));
            case "h" -> n.h = Math.max("text".equals(n.kind) ? 0 : 1, parseIntSafe(raw, n.h));
            case "text" -> n.text = raw;
            case "color", "styleBg", "boxGrad", "boxBorder", "barBgColor", "listBgColor", "listBorderColor",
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
            case "barValue" -> n.barValue = raw.strip();
            case "barMax" -> n.barMax = raw.strip();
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
            case "hoverRun" -> {
                n.hoverRun = raw.strip();
                n.hoverIsFn = !n.hoverRun.startsWith("/") && n.hoverRun.contains("(") && n.hoverRun.endsWith(")");
            }
            case "tooltip" -> n.tooltip = raw;
            case "hotkey" -> n.hotkey = raw.strip().toLowerCase(Locale.ROOT);
            case "animInMs" -> n.animInMs = Math.max(40, Math.min(5000, parseIntSafe(raw, n.animInMs)));
            case "animOutMs" -> n.animOutMs = Math.max(40, Math.min(5000, parseIntSafe(raw, n.animOutMs)));
            case "animHoverMs" -> n.animHoverMs = Math.max(20, Math.min(3000, parseIntSafe(raw, n.animHoverMs)));
            case "animDelayMs" -> n.animDelayMs = Math.max(0, Math.min(5000, parseIntSafe(raw, n.animDelayMs)));
            case "animAmp" -> n.animAmp = (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(raw, n.animAmp)));
            case "hoverAmp" -> n.hoverAmp = raw.isBlank() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(raw, 1.0)));
            case "enterAmp" -> n.enterAmp = raw.isBlank() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(raw, 1.0)));
            case "exitAmp" -> n.exitAmp = raw.isBlank() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(raw, 1.0)));
            case "idleAmp" -> n.idleAmp = raw.isBlank() ? 0f : (float) Math.max(0.1, Math.min(3.0, parseDoubleSafe(raw, 1.0)));
            case "textSpeed" -> n.textSpeed = (float) Math.max(0.1, Math.min(5.0, parseDoubleSafe(raw, n.textSpeed)));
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
            case "listBgColor" -> n.listBgColor;
            case "listBorderColor" -> n.listBorderColor;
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
            case "listBgColor" -> n.listBgColor = col;
            case "listBorderColor" -> n.listBorderColor = col;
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
            paletteDock.placed = true;
        }
        if (!layersDock.placed) {
            layersDock.x = areaX + 6;
            layersDock.y = areaY + paletteDock.h + 12;
            layersDock.placed = true;
        }
        if (!inspectorDock.placed) {
            inspectorDock.x = areaX + areaW - inspectorDock.w - 6;
            inspectorDock.y = areaY + 6;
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
        int x = dock.x, y = dock.y, w = dock.w, h = dock.currentH();
        float r = 6.0f;
        NanoVgEngine.nvgDropShadow(g, x, y, w, h, r, 7.0f, 2.5f, 0x7A000000);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, r, 0xF4121824, 0xF40B1018, false);
        NanoVgEngine.nvgFillRoundedGradient(g, x + 1, y + 1, w - 2, 17, 5.0f, 0xFF1A2438, 0xFF131B2A, false);
        NanoVgEngine.nvgFillRoundedGradient(g, x + 5, y + 1, Math.max(8, w - 10), 1.5f, 0.75f, 0xDDF0B85B, 0xBB38BDF8, true);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, EDGE_HOT, 0xAA1F2B40);
        // Подсветка активных границ ресайза (слева, справа, снизу) + уголок ◢
        boolean overDock = hover(mx, my, x, y, w, h);
        boolean activeResize = dragMode == DragMode.DOCK_RESIZE && draggedDock == dock;
        if ((activeResize && dockResizeLeft) || (overDock && my >= y + 18 && mx <= x + 4)) {
            g.fill(x, y + 18, x + 2, y + h - 4, GOLD);
        }
        if ((activeResize && dockResizeRight) || (overDock && my >= y + 18 && mx >= x + w - 4)) {
            g.fill(x + w - 2, y + 18, x + w, y + h - 4, GOLD);
        }
        if (!dock.collapsed) {
            if ((activeResize && dockResizeBottom) || (overDock && my >= y + h - 5)) {
                g.fill(x + 4, y + h - 2, x + w - 4, y + h, GOLD);
            }
            g.fill(x + w - 5, y + h - 3, x + w - 2, y + h - 2, MUTED);
            g.fill(x + w - 3, y + h - 5, x + w - 2, y + h - 2, MUTED);
            g.fill(x + 2, y + 18, x + w - 2, y + 19, 0x9926344C);
        }
        g.drawString(font, trimWidth(font, title, w - 36), x + 6, y + 5, GOLD, false);

        // Кнопка сворачивания [– / +] и закрытия [×]
        int colX = x + w - 28;
        int clsX = x + w - 14;
        boolean colHot = hover(mx, my, colX, y + 2, 12, 14);
        boolean clsHot = hover(mx, my, clsX, y + 2, 12, 14);
        if (colHot) NanoVgEngine.nvgFillRoundedSolid(g, colX, y + 3, 12, 12, 3f, ROW_HOT);
        if (clsHot) NanoVgEngine.nvgFillRoundedSolid(g, clsX, y + 3, 12, 12, 3f, 0x66E56B6F);
        g.drawString(font, dock.collapsed ? "+" : "–", colX + 3, y + 5, colHot ? GOLD : MUTED, false);
        g.drawString(font, "×", clsX + 3, y + 5, clsHot ? RED : MUTED, false);
        hits.add(new HitBtn(colX, y + 2, 12, 14, "dock_col:" + dock.id,
                tr("Свернуть / развернуть панель", "Collapse / expand panel")));
        hits.add(new HitBtn(clsX, y + 2, 12, 14, "dock_close:" + dock.id,
                tr("Скрыть панель (включается обратно сверху)", "Hide panel")));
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
        return s.replaceAll("&([0-9a-fk-orA-FK-OR])", "\u00a7$1");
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
