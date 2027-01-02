package com.scriptcraft.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.scriptcraft.client.geo.GeoModelData;
import com.scriptcraft.client.geo.GeoRenderer;
import com.scriptcraft.client.geo.JsonModel3d;
import com.scriptcraft.client.geo.PlayerPropLayer;
import com.scriptcraft.hud.HudOp;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.SchematicStudioPacket;
import com.scriptcraft.screen.Anchor;
import com.scriptcraft.screen.EntityElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.script.parser.AiProfileDefinition;
import com.scriptcraft.script.parser.PatrolDefinition;
import com.scriptcraft.script.parser.RecipeDefinition;
import com.scriptcraft.script.parser.RegionDefinition;
import com.scriptcraft.script.parser.Tokenizer;
import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.script.runtime.PropManager;
import com.scriptcraft.world.SchematicWorldEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Универсальный визуальный Редактор внутри ScriptCraft Studio (v1.4.4):
 * - объединяет редактирование и создание GUI, HUD, 3D-экранов, Waypoint, NPC, Регионов (incl. __global__ + Post-FX),
 *   Мобов/Транспорта, Блоков (включая hitbox_on_animate), Предметов, Крафтов, Лута, Частиц (FX Studio) и 3D-пропов (Prop Gizmo).
 * - однопанельное окно выбора фич с раскрываемыми категориями, сквозным поиском по всем категориям
 *   и клиентским ★ Избранным по конкретным фичам (закреплено выше всех);
 * - выпадающие селект-меню вместо циклического переключения и автодополнение ресурсов (Tab / клик) во всех полях;
 * - реальные живые 3D-превью (GeckoLib .geo.json + .animation.json, Minecraft JSON-модели, хитбоксы,
 *   3D-модель NPC с реальным скином через {@link GuiEntityRenderer}, 1-в-1 превью вейпоинта с иконкой,
 *   лучом, настройкой радиуса затемнения при подходе и слайдером дистанции).
 */
@OnlyIn(Dist.CLIENT)
public final class StudioUniversalEditor {
    private static int BG_DARK = 0xFF0A0E15;
    private static int PANEL_HDR = 0xFA172131;
    private static int ROW_BG = 0xFF1A2334;
    private static int ROW_HOT = 0xFF243249;
    private static int ROW_SEL = 0xFF213654;
    private static int EDGE = 0xFF2A364B;
    private static int EDGE_HOT = 0xFF4C658C;
    private static int GOLD = 0xFFF0B85B;
    private static int ACCENT = 0xFF58A6FF;
    private static int GREEN = 0xFF4CC38A;
    private static int RED = 0xFFE56B6F;
    private static int TEXT = 0xFFE8EDF5;
    private static int MUTED = 0xFF8A96AA;
    private static final int TOP_BAR_H = 22;

    public static void syncTheme() {
        BG_DARK = StudioTheme.codeBg();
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

    public enum FeatureCategory {
        UI("Интерфейс", "Interface", 0xFF38BDF8),
        WORLD("Мир", "World", 0xFFF59E0B),
        CONTENT("Контент", "Content", 0xFF4CC38A);

        public final String ru;
        public final String en;
        public final int color;

        FeatureCategory(String ru, String en, int color) {
            this.ru = ru;
            this.en = en;
            this.color = color;
        }

        public String label(boolean russian) {
            return russian ? ru : en;
        }
    }

    public enum FeatureKind {
        GUI("gui", "GUI", FeatureCategory.UI, 0xFF38BDF8, "GUI Экраны", "GUI Screens", true),
        HUD("hud", "HUD", FeatureCategory.UI, 0xFF60A5FA, "HUD Оверлеи", "HUD Overlays", true),
        WORLD_SCREEN("world", "3D", FeatureCategory.UI, 0xFFA78BFA, "3D Экраны", "3D Screens", true),
        WAYPOINT("waypoint", "WP", FeatureCategory.WORLD, 0xFFFBBF24, "Метки (Waypoints)", "Waypoints", false),
        NPC("npc", "NPC", FeatureCategory.WORLD, 0xFFFB923C, "NPC", "NPCs", false),
        ATTRIBUTE("attribute", "ATR", FeatureCategory.WORLD, 0xFF2DD4BF, "Атрибуты", "Attributes", false),
        REGION("region", "REG", FeatureCategory.WORLD, 0xFF38BDF8, "Регионы (Зоны)", "Regions (Zones)", false),
        PATROL("patrol", "PTR", FeatureCategory.WORLD, 0xFFF59E0B, "Патрули (Маршруты)", "Patrols (Routes)", false),
        AI("ai", "AI", FeatureCategory.WORLD, 0xFFFB7185, "Профили ИИ", "AI Profiles", false),
        SCHEMATIC("schematic", "SCH", FeatureCategory.WORLD, 0xFF10B981, "Схематики (Постройки)", "Schematics (Builds)", false),
        ENTITY("entity", "MOB", FeatureCategory.CONTENT, 0xFFF87171, "Мобы / Geo Сущности", "Mobs / Geo Entities", false),
        BLOCK("block", "BLK", FeatureCategory.CONTENT, 0xFF4ADE80, "Блоки", "Blocks", false),
        ITEM("item", "ITM", FeatureCategory.CONTENT, 0xFF2DD4BF, "Предметы", "Items", false),
        RECIPE("recipe", "RCP", FeatureCategory.CONTENT, 0xFFF59E0B, "Крафты (Рецепты)", "Recipes (Crafting)", false),
        LOOT("loot", "LOOT", FeatureCategory.CONTENT, 0xFFE879F9, "Лут-таблицы", "Loot Tables", false),
        PARTICLE("particle", "FX", FeatureCategory.CONTENT, 0xFF38BDF8, "Частицы / VFX", "Particles / VFX", false),
        PROP("prop", "PRP", FeatureCategory.CONTENT, 0xFFF472B6, "3D Пропы (Gizmo)", "3D Props (Gizmo)", false);

        public final String key;
        public final String badge;
        public final FeatureCategory category;
        public final int color;
        public final String ruName;
        public final String enName;
        public final boolean uiBacked;

        FeatureKind(String key, String badge, FeatureCategory category, int color,
                    String ruName, String enName, boolean uiBacked) {
            this.key = key;
            this.badge = badge;
            this.category = category;
            this.color = color;
            this.ruName = ruName;
            this.enName = enName;
            this.uiBacked = uiBacked;
        }

        public String label(boolean russian) {
            return russian ? ruName : enName;
        }

        public String typeFavKey() {
            return "type:" + key;
        }
    }

    public static final class FeatureEntry {
        public FeatureKind kind;
        public String id = "";
        public String namespace = "scriptcraft";
        public String headerKeyword = "";
        public String contextName = "";
        public int screenIndex = -1;
        public int startLine = -1;
        public int endLine = -1;
        public String indent = "";
        public String bodyIndent = "\t";
        public final LinkedHashMap<String, String> props = new LinkedHashMap<>();
        public final List<LinkedHashMap<String, String>> listItems = new ArrayList<>();
        public final List<String> extraRawLines = new ArrayList<>();

        public String fullId() {
            String cleanId = id == null ? "" : id.trim();
            if (cleanId.contains(":")) return cleanId;
            String ns = (namespace == null || namespace.isBlank()) ? "scriptcraft" : namespace.trim().toLowerCase(Locale.ROOT);
            return ns + ":" + cleanId;
        }

        public String favKey() {
            String safeId = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
            return "item:" + kind.key + ":" + safeId;
        }

        public String displayName() {
            if (id != null && !id.isBlank()) return id;
            return kind.badge;
        }

        public String subtitle() {
            String ln = startLine >= 0 ? ":" + (startLine + 1) : "new";
            return switch (kind) {
                case GUI, HUD, WORLD_SCREEN -> (contextName.isEmpty() ? "" : contextName + " · ") + ln;
                case WAYPOINT -> {
                    String clean = stripColorCodes(props.getOrDefault("text", ""));
                    yield (!clean.isEmpty() ? clean + " · " : "") + ln;
                }
                case NPC -> {
                    String nm = stripColorCodes(props.getOrDefault("named", ""));
                    String skin = props.getOrDefault("skin", "");
                    String part = !nm.isEmpty() ? nm : skin;
                    yield (!part.isEmpty() ? part + " · " : "") + ln;
                }
                case REGION -> {
                    String sh = props.getOrDefault("shape", "cuboid");
                    String wld = props.getOrDefault("world", "overworld");
                    if (wld.contains(":")) wld = wld.substring(wld.indexOf(':') + 1);
                    yield sh + " · p" + props.getOrDefault("priority", "0") + " · " + wld + " · " + ln;
                }
                case PATROL -> listItems.size() + " pts · " + props.getOrDefault("mode", "loop") + " · " + ln;
                case AI -> props.getOrDefault("behavior", "attack") + " · " + props.getOrDefault("target", "players")
                        + " · " + props.getOrDefault("vision_range", "16") + "m · " + ln;
                case SCHEMATIC -> {
                    SchematicWorldEngine.SchematicSummary sum = findServerSchematic(id);
                    if (sum != null) {
                        yield sum.sizeX() + "×" + sum.sizeY() + "×" + sum.sizeZ() + " · " + sum.nonAirBlocks() + " blk · "
                                + (startLine >= 0 ? ln : ".nbt");
                    }
                    yield props.getOrDefault("action", "paste") + " · " + ln;
                }
                case ENTITY -> props.getOrDefault("ai", "hostile") + " · " + props.getOrDefault("health", "20") + " HP · " + ln;
                case BLOCK -> props.getOrDefault("shape", "cube") + " · " + props.getOrDefault("render", "solid") + " · " + ln;
                case ITEM -> props.getOrDefault("type", "item") + " · " + props.getOrDefault("rarity", "common") + " · " + ln;
                case RECIPE -> props.getOrDefault("type", "shaped") + " → " + shortTail(props.getOrDefault("result", ""), 18) + " · " + ln;
                case LOOT -> listItems.size() + " drops · rolls " + props.getOrDefault("rolls", "1") + " · " + ln;
                case ATTRIBUTE -> props.get("target") + " · " + props.get("min") + ".." + props.get("max") + " · " + ln;
                case PARTICLE -> props.getOrDefault("shape", "sphere") + " · " + props.getOrDefault("rate", "12") + "/s · " + ln;
                case PROP -> props.getOrDefault("bone", "body") + " · " + shortTail(props.getOrDefault("model", props.getOrDefault("item", "")), 14) + " · " + ln;
            };
        }

        public FeatureEntry copy() {
            FeatureEntry c = new FeatureEntry();
            c.kind = this.kind;
            c.id = this.id;
            c.namespace = this.namespace;
            c.headerKeyword = this.headerKeyword;
            c.contextName = this.contextName;
            c.screenIndex = this.screenIndex;
            c.startLine = this.startLine;
            c.endLine = this.endLine;
            c.indent = this.indent;
            c.bodyIndent = this.bodyIndent;
            c.props.putAll(this.props);
            for (LinkedHashMap<String, String> row : this.listItems) {
                c.listItems.add(new LinkedHashMap<>(row));
            }
            c.extraRawLines.addAll(this.extraRawLines);
            return c;
        }
    }

    /** Строка однопанельного раскрываемого окна выбора фич (используется и в рендере, и в автотестах). */
    public record BrowserRow(String rowType, @Nullable FeatureKind kind, @Nullable FeatureEntry entry,
                             int count, boolean expanded, boolean favorite) {
    }

    private enum PropType { TEXT, BOOL, SELECT, COLOR }

    private record PropSpec(String key, String ru, String en, PropType type, String[] options,
                            String defaultVal, String sectionRu, String sectionEn, String placeholder) {
        static PropSpec text(String key, String ru, String en, String def, String secRu, String secEn, String ph) {
            return new PropSpec(key, ru, en, PropType.TEXT, null, def, secRu, secEn, ph);
        }

        static PropSpec bool(String key, String ru, String en, String def, String secRu, String secEn) {
            return new PropSpec(key, ru, en, PropType.BOOL, null, def, secRu, secEn, "");
        }

        static PropSpec select(String key, String ru, String en, String[] opts, String def, String secRu, String secEn) {
            return new PropSpec(key, ru, en, PropType.SELECT, opts, def, secRu, secEn, "");
        }

        static PropSpec color(String key, String ru, String en, String def, String secRu, String secEn, String ph) {
            return new PropSpec(key, ru, en, PropType.COLOR, null, def, secRu, secEn, ph);
        }
    }

    private record HitRect(int x, int y, int w, int h, String id, String tip) {
        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record NonUiSnap(LinkedHashMap<String, String> props, List<LinkedHashMap<String, String>> listItems) {
        static NonUiSnap of(FeatureEntry fe) {
            List<LinkedHashMap<String, String>> rows = new ArrayList<>(fe.listItems.size());
            for (LinkedHashMap<String, String> r : fe.listItems) rows.add(new LinkedHashMap<>(r));
            return new NonUiSnap(new LinkedHashMap<>(fe.props), rows);
        }
    }

    // ── Состояние единого редактора ──────────────────────────────────────────
    private static final List<FeatureEntry> features = new ArrayList<>();
    private static int activeFeatureIdx = -1;
    private static String syncedDocName = "";
    private static String syncedDocSnapshot = "";
    private static boolean nonUiDirty = false;
    private static final Deque<NonUiSnap> nonUiUndo = new ArrayDeque<>();
    private static final Deque<NonUiSnap> nonUiRedo = new ArrayDeque<>();
    private static int activeListItemIdx = 0;
    private static int listPreviewScroll = 0;
    private static int listPreviewMaxScroll = 0;
    private static final StudioScrollBar listPreviewSb = new StudioScrollBar();
    private static int activeRecipeSlot = 0;

    // Однопанельное окно выбора фич с раскрываемыми категориями + ★ Избранное сверху
    private static boolean browserOpen = false;
    private static final Set<FeatureKind> expandedKinds = EnumSet.allOf(FeatureKind.class);
    private static boolean expandedInitialized = false;
    private static final StudioTextField browserSearchField = new StudioTextField().maxLength(64);
    private static boolean browserSearchFocused = false;
    private static int browserScroll = 0;
    private static int browserMaxScroll = 0;
    private static final StudioScrollBar browserSb = new StudioScrollBar();
    private static int brX, brY, brW, brH;
    private static int brListX, brListY, brListW, brListH;
    private static final List<HitRect> browserHits = new ArrayList<>();

    // Инспектор свойств + выпадающие селект-меню + автодополнение ресурсов
    private static int propScroll = 0;
    private static int propMaxScroll = 0;
    private static final StudioScrollBar propSb = new StudioScrollBar();
    private static int propPanelX, propPanelY, propPanelW, propPanelH;
    private static final StudioTextField propField = new StudioTextField().maxLength(300);
    private static String focusedPropKey = null;
    private static boolean propUndoPushed = false;

    // Выпадающее Select-меню для любого PropType.SELECT
    private static String selectPopupKey = null;
    private static int selectX, selectY, selectW;
    private static int selectScroll = 0;
    private static int selectMaxScroll = 0;
    private static final StudioScrollBar selectSb = new StudioScrollBar();
    private static final List<HitRect> selectHits = new ArrayList<>();

    // Выпадающая палитра NanoVG (HSV + Alpha + 10 слотов + &0-&f + HEX/RGB/+Текст) для всех не-UI редакторов
    private static boolean colorPickerOpen = false;
    private static String colorPickerPropKey = null;       // ключ PropType.COLOR или null в режиме текста
    private static String colorPickerTextTargetKey = null; // ключ текстового поля для кнопки «+Текст»
    private static boolean colorPickerHasAlpha = false;
    private static float cpHue = 0.58f;
    private static float cpSat = 0.78f;
    private static float cpBri = 0.96f;
    private static float cpAlpha = 1.0f;
    private static int cpX, cpY;
    private static int cpDragMode = 0; // 0=none, 1=SV, 2=Hue, 3=Alpha
    private static boolean cpUndoPushed = false;
    private static final int CP_W = 176;
    private static final int CP_H = 244;
    private static final int[] CP_SLOTS = new int[]{
            0xFFFFD166, 0xFF38BDF8, 0xFF4CC38A, 0xFFE56B6F, 0xFFA78BFA,
            0xFFFB923C, 0xFFF472B6, 0xFFFFFFFF, 0xCC0B1120, 0x00000000
    };
    private static final boolean[] CP_SLOT_USED = new boolean[]{
            true, true, true, true, true, true, true, true, true, false
    };
    private static int cpActiveSlot = -1;
    private static final int[] VANILLA_COLORS = new int[]{
            0xFF000000, 0xFF0000AA, 0xFF00AA00, 0xFF00AAAA,
            0xFFAA0000, 0xFFAA00AA, 0xFFFFAA00, 0xFFAAAAAA,
            0xFF555555, 0xFF5555FF, 0xFF55FF55, 0xFF55FFFF,
            0xFFFF5555, 0xFFFF55FF, 0xFFFFFF55, 0xFFFFFFFF
    };
    private static final String[] VANILLA_CODES = new String[]{
            "&0", "&1", "&2", "&3", "&4", "&5", "&6", "&7",
            "&8", "&9", "&a", "&b", "&c", "&d", "&e", "&f"
    };

    // Плавные NanoVG UI-анимации (окна, попапы, прокрутка, hover-переходы)
    private static float browserAnim = 0f;
    private static float selectPopupAnim = 0f;
    private static float acPopupAnim = 0f;
    private static float colorPopupAnim = 0f;
    private static float featureSwitchAnim = 1f;
    private static float propScrollVis = 0f;
    private static float browserScrollVis = 0f;
    private static float lastDt = 0.016f;
    private static final Map<String, Float> hoverAnimMap = new HashMap<>();

    // Автодополнение ресурсов и значений для текстовых полей (Tab / Enter / клик)
    private static List<ClientResourceCatalog.Entry> acItems = List.of();
    private static int acSelectedIdx = 0;
    private static int acX, acY, acW;
    private static final List<HitRect> acHits = new ArrayList<>();

    // Состояние интерактивного 3D-превью и превью вейпоинта
    private static float pvYaw = 35f;
    private static float pvPitch = 16f;
    private static float pvZoom = 1.0f;
    private static float pvPanX = 0f;
    private static float pvPanY = 0f;
    private static boolean pvAutoSpin = false;
    private static boolean pvShowHitbox = true;
    private static boolean pvLightTest = false;
    private static boolean pvAnimPlaying = true;
    private static float pvAnimTimeSec = 0f;
    private static long pvLastNs = System.nanoTime();
    private static String pvActiveClip = "";
    private static boolean pvDraggingOrbit = false;
    private static boolean pvDraggingPan = false;
    private static int pvLastMx, pvLastMy;
    private static int pvBoxX, pvBoxY, pvBoxW, pvBoxH;

    private record LightPreviewSpec(boolean nightMode, int blockLight, int rgbColor, float radius,
                                    float intensity, boolean emissiveGlow) {
        static final LightPreviewSpec DAY = new LightPreviewSpec(false, 15, 0, 0f, 1f, false);

        boolean emitsLight() {
            return blockLight > 0 || rgbColor != 0;
        }

        int effectiveRgb() {
            return rgbColor != 0 ? (rgbColor & 0x00FFFFFF) : 0xFFCE73;
        }

        float effectiveRadius() {
            if (radius > 0.1f) return Math.max(1f, Math.min(20f, radius));
            if (blockLight > 0) return Math.max(4f, Math.min(20f, (float) blockLight));
            return rgbColor != 0 ? 8f : 0f;
        }

        float effectiveIntensity() {
            return intensity <= 0.05f ? 1.0f : Math.max(0.1f, Math.min(2.0f, intensity));
        }

        float brightness01() {
            if (!nightMode) return 1.0f;
            float base = blockLight > 0 ? (blockLight / 15f) : (rgbColor != 0 ? 0.65f : 0f);
            return Mth.clamp(base * Math.min(1.5f, effectiveIntensity()), 0f, 1f);
        }
    }

    // Симуляция дистанции до вейпоинта в превью (для проверки near_fade / fade_distance / %distance%)
    private static double wpSimDist = 12.0;
    private static boolean wpDraggingDist = false;
    private static int wpSliderX, wpSliderY, wpSliderW;

    private static final List<HitRect> nonUiHits = new ArrayList<>();
    private static final List<HitRect> nonUiFieldHits = new ArrayList<>();
    private static String hoverTip = null;
    private static int hoverTipX, hoverTipY;
    private static int lastAreaX, lastAreaY, lastAreaW, lastAreaH;

    // ── Схемы свойств (везде SELECT вместо CYCLE!) ───────────────────────────
    private static final List<PropSpec> WAYPOINT_PROPS = List.of(
            PropSpec.text("id", "ID метки", "Waypoint ID", "marker", "Основное", "General", "quest_1"),
            PropSpec.text("for", "Для игрока", "Target", "player", "Основное", "General", "player / all players"),
            PropSpec.text("at", "Позиция (at)", "Position (at)", "location of player ~~ vector(0, 1.5, 0)", "Основное", "General", "0 64 0 / location of player"),
            PropSpec.text("text", "Заголовок", "Title Text", "&eЦель", "Текст и дистанция", "Text & Distance", "&eНажмите (%distance%м)"),
            PropSpec.text("lines", "Доп. строки (|)", "Extra lines (|)", "", "Текст и дистанция", "Text & Distance", "&7%distance%м | &aПКМ"),
            PropSpec.bool("show_distance", "Строка дистанции", "Auto Distance Line", "false", "Текст и дистанция", "Text & Distance"),
            PropSpec.text("distance_text", "Формат дистанции", "Distance Format", "", "Текст и дистанция", "Text & Distance", "&7%distance% м (или в text)"),
            PropSpec.text("font", "Шрифт", "Font", "", "Текст и дистанция", "Text & Distance", "default / custom.ttf"),
            PropSpec.text("font_size", "Размер шрифта", "Font Size", "0", "Текст и дистанция", "Text & Distance", "0 (auto) / 6..48"),
            PropSpec.text("scale", "Масштаб текста", "Text Scale", "1.0", "Текст и дистанция", "Text & Distance", "0.25..4.0"),
            PropSpec.text("line_spacing", "Межстрочный", "Line Spacing", "2", "Текст и дистанция", "Text & Distance", "0..24"),
            PropSpec.select("align", "Выравнивание", "Align", new String[]{"center", "left", "right"}, "center", "Текст и дистанция", "Text & Distance"),
            PropSpec.bool("shadow", "Тень текста", "Text Shadow", "true", "Текст и дистанция", "Text & Distance"),
            PropSpec.text("icon", "Иконка", "Icon", "compass", "Иконка и стиль", "Icon & Style", "compass / pin / ns:tex.png"),
            PropSpec.text("icon_size", "Размер иконки", "Icon Size", "14x14", "Иконка и стиль", "Icon & Style", "14x14 / 24x24"),
            PropSpec.color("icon_color", "Цвет иконки", "Icon Color", "", "Иконка и стиль", "Icon & Style", "#FFFFFF"),
            PropSpec.color("color", "Цвет текста", "Text Color", "#FFD166", "Иконка и стиль", "Icon & Style", "#FFD166"),
            PropSpec.color("bg", "Фон (или none)", "Background", "#99000000", "Иконка и стиль", "Icon & Style", "#99000000 / none"),
            PropSpec.color("border", "Рамка (или none)", "Border", "none", "Иконка и стиль", "Icon & Style", "#38BDF8 / none"),
            PropSpec.text("radius", "Скругление", "Corner Radius", "3", "Иконка и стиль", "Icon & Style", "0..16"),
            PropSpec.text("pad", "Отступ (pad)", "Padding", "3", "Иконка и стиль", "Icon & Style", "0..16"),
            PropSpec.text("offset", "Сдвиг X Y", "Offset X Y", "0 0", "Иконка и стиль", "Icon & Style", "0 -6"),
            PropSpec.select("anim", "Анимация метки", "Marker Animation",
                    new String[]{"none", "bob", "float", "pulse", "bounce", "heartbeat", "spin", "shake", "glow", "neon_border", "shimmer", "scanline"},
                    "none", "Анимации", "Animations"),
            PropSpec.select("text_anim", "Анимация текста", "Text Animation",
                    new String[]{"none", "typewriter", "typewriter_cursor", "decode", "wave", "rainbow", "glitch", "flicker", "fade_chars"},
                    "none", "Анимации", "Animations"),
            PropSpec.text("anim_speed", "Скорость аним.", "Anim Speed", "1.0", "Анимации", "Animations", "0.1..5.0"),
            PropSpec.text("anim_strength", "Сила аним.", "Anim Strength", "1.0", "Анимации", "Animations", "0.1..3.0"),
            PropSpec.bool("text_anim_loop", "Цикл аним. текста", "Loop Text Anim", "true", "Анимации", "Animations"),
            PropSpec.bool("beam", "Столбик (луч)", "Color Beam Pillar", "false", "Луч и затухание", "Beam & Fade"),
            PropSpec.color("beam_color", "Цвет столбика", "Beam Color", "", "Луч и затухание", "Beam & Fade", "#38BDF8 (авто = цвет)"),
            PropSpec.text("near_fade", "Затемнение при подходе", "Approach Fade Radius", "0", "Луч и затухание", "Beam & Fade", "радиус в блоках (напр. 5)"),
            PropSpec.text("fade_distance", "Затухание у границ", "Edge Fade Distance", "", "Луч и затухание", "Beam & Fade", "12"),
            PropSpec.text("min_distance", "Мин. дистанция", "Min Distance", "", "Луч и затухание", "Beam & Fade", "2"),
            PropSpec.text("max_distance", "Макс. дистанция", "Max Distance", "", "Луч и затухание", "Beam & Fade", "64"),
            PropSpec.bool("clamp_edge", "У края экрана", "Clamp to Edge", "true", "Поведение", "Behavior"),
            PropSpec.bool("distance_scale", "Масштаб от дист.", "Distance Scale", "false", "Поведение", "Behavior"),
            PropSpec.bool("persistent", "Сохранять перезаход", "Persistent", "false", "Поведение", "Behavior")
    );

    private static final List<PropSpec> NPC_PROPS = List.of(
            PropSpec.text("id", "ID NPC", "NPC ID", "guard", "Основное", "General", "commander"),
            PropSpec.text("named", "Имя над головой", "Display Name", "&eСтражник", "Основное", "General", "&6Командир"),
            PropSpec.text("at", "Позиция (at)", "Position (at)", "in front of player distance 2", "Позиция", "Position", "player / 0 64 0"),
            PropSpec.text("facing", "Поворот (facing)", "Facing", "", "Позиция", "Position", "player / north / south / east / west"),
            PropSpec.text("skin", "Скин / Ник / PNG", "Skin / Name / PNG", "", "Внешность", "Appearance", "skin_id / Steve / textures/npc.png"),
            PropSpec.select("model", "Модель рук", "Arm Model", new String[]{"auto", "wide", "slim"}, "auto", "Внешность", "Appearance"),
            PropSpec.text("glow", "Светящийся слой", "Glow Layer", "", "Внешность", "Appearance", "textures/npc_glow.png"),
            PropSpec.text("cape", "Плащ (cape)", "Cape Texture", "", "Внешность", "Appearance", "textures/cape.png"),
            PropSpec.text("layer", "Доп. слой (layer)", "Extra Layer", "", "Внешность", "Appearance", "textures/overlay.png"),
            PropSpec.text("fps", "FPS анимации скина", "Skin Anim FPS", "", "Внешность", "Appearance", "12"),
            PropSpec.bool("look", "Смотреть на игрока", "Look at Player", "true", "Поведение", "Behavior"),
            PropSpec.bool("vulnerable", "Уязвимый", "Vulnerable", "false", "Поведение", "Behavior"),
            PropSpec.bool("sneak", "Присевший (sneak)", "Sneaking", "false", "Поведение", "Behavior"),
            PropSpec.bool("translucent", "Полупрозрачный", "Translucent", "false", "Поведение", "Behavior")
    );

    private static final List<PropSpec> ENTITY_PROPS = List.of(
            PropSpec.text("id", "ID сущности", "Entity ID", "custom_mob", "Основное", "General", "guard_bot"),
            PropSpec.text("name", "Имя", "Display Name", "&cОхранник", "Основное", "General", "&cБосс"),
            PropSpec.select("ai", "Интеллект (AI)", "AI Mode", new String[]{"hostile", "passive", "turret", "vehicle", "none"}, "hostile", "Основное", "General"),
            PropSpec.text("health", "Здоровье (HP)", "Health (HP)", "20", "Характеристики", "Stats", "40"),
            PropSpec.text("speed", "Скорость", "Move Speed", "0.25", "Характеристики", "Stats", "0.25"),
            PropSpec.text("damage", "Урон", "Attack Damage", "4", "Характеристики", "Stats", "6"),
            PropSpec.text("attack_range", "Дальность атаки", "Attack Range", "2.5", "Характеристики", "Stats", "2.5"),
            PropSpec.text("follow_range", "Дальность обзора", "Follow Range", "24", "Характеристики", "Stats", "24"),
            PropSpec.text("width", "Ширина хитбокса", "Hitbox Width", "0.8", "Габариты", "Dimensions", "0.8"),
            PropSpec.text("height", "Высота хитбокса", "Hitbox Height", "1.9", "Габариты", "Dimensions", "1.9"),
            PropSpec.text("scale", "Масштаб модели", "Model Scale", "1.0", "Габариты", "Dimensions", "1.0"),
            PropSpec.text("mount_y", "Высота посадки", "Mount Y", "", "Габариты", "Dimensions", "0.9"),
            PropSpec.text("model", "Geo модель", "Geo Model", "", "3D Модель (GeckoLib)", "3D Model (GeckoLib)", "ns:geo/mob.geo.json"),
            PropSpec.text("texture", "Текстура", "Texture", "", "3D Модель (GeckoLib)", "3D Model (GeckoLib)", "ns:textures/entity/mob.png"),
            PropSpec.text("animation", "Файл анимаций", "Animations File", "", "3D Модель (GeckoLib)", "3D Model (GeckoLib)", "ns:animations/mob.animation.json"),
            PropSpec.text("idle_animation", "Аним. покоя", "Idle Anim", "idle", "Анимации", "Animations", "idle"),
            PropSpec.text("walk_animation", "Аним. ходьбы", "Walk Anim", "walk", "Анимации", "Animations", "walk"),
            PropSpec.text("attack_animation", "Аним. атаки", "Attack Anim", "attack", "Анимации", "Animations", "attack"),
            PropSpec.text("death_animation", "Аним. смерти", "Death Anim", "death", "Анимации", "Animations", "death"),
            PropSpec.text("spawn_animation", "Аним. спавна", "Spawn Anim", "", "Анимации", "Animations", "spawn"),
            PropSpec.text("spawn_egg", "Яйцо призыва", "Spawn Egg", "", "Прочее", "Other", "true / #1E293B #38BDF8"),
            PropSpec.text("tab", "Вкладка креатива", "Creative Tab", "", "Прочее", "Other", "custom_tab"),
            PropSpec.text("particle_bone", "Частицы костей", "Particle Bones", "", "Прочее", "Other", "head=flame"),
            PropSpec.bool("glow", "Свечение (glow)", "Glow Layer", "true", "Флаги", "Flags"),
            PropSpec.bool("nametag", "Имя над головой", "Show Nametag", "true", "Флаги", "Flags"),
            PropSpec.bool("pushable", "Толкаемый", "Pushable", "true", "Флаги", "Flags"),
            PropSpec.bool("invulnerable", "Бессмертный", "Invulnerable", "false", "Флаги", "Flags"),
            PropSpec.bool("gravity", "Гравитация", "Gravity", "true", "Флаги", "Flags"),
            PropSpec.select("vehicle_type", "Тип транспорта", "Vehicle Type", new String[]{"car", "boat", "aircraft", "hover"}, "car", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)"),
            PropSpec.text("seats", "Места (seats)", "Seats List", "", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)", "driver 0 0.8 0.6; passenger -0.6 0.8 -0.4"),
            PropSpec.text("max_speed", "Макс. скорость", "Max Speed", "0.45", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)", "0.45"),
            PropSpec.text("reverse_speed", "Задний ход", "Reverse Speed", "0.25", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)", "0.25"),
            PropSpec.text("acceleration", "Разгон", "Acceleration", "0.16", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)", "0.16"),
            PropSpec.text("braking", "Торможение", "Braking", "0.28", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)", "0.28"),
            PropSpec.text("turn_speed", "Поворот (град/тик)", "Turn Speed", "4.5", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)", "4.5"),
            PropSpec.text("step_height", "Высота шага", "Step Height", "1.0", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)", "1.0"),
            PropSpec.bool("water_float", "Плавает на воде", "Floats on Water", "false", "Транспорт (Multi-seat)", "Vehicle (Multi-seat)")
    );

    private static final List<PropSpec> BLOCK_PROPS = List.of(
            PropSpec.text("id", "ID блока", "Block ID", "custom_block", "Основное", "General", "steel_panel"),
            PropSpec.text("name", "Название", "Display Name", "&fНовый блок", "Основное", "General", "&bСтальная панель"),
            PropSpec.text("lore", "Описание (lore)", "Lore", "", "Основное", "General", "&7Строка 1 | &8Строка 2"),
            PropSpec.text("tab", "Вкладка креатива", "Creative Tab", "", "Основное", "General", "my_tab"),
            PropSpec.select("shape", "Форма (shape)", "Shape", new String[]{"cube", "slab", "stairs", "vertical_slab", "pane", "slope"}, "cube", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.select("facing", "Поворот (facing)", "Facing", new String[]{"none", "horizontal", "all"}, "none", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.select("render", "Рендер (render)", "Render Layer", new String[]{"solid", "cutout", "translucent"}, "solid", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.select("full", "Цельный (full)", "Full Block", new String[]{"auto", "true", "false"}, "auto", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.text("hitbox", "Хитбокс", "Hitbox", "", "Геометрия и рендер", "Geometry & Render", "auto / 0 0 0 16 16 16"),
            PropSpec.bool("hitbox_on_animate", "Аним. хитбокс (Geo)", "Animated Hitbox (Geo)", "false", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.text("forms", "Доп. формы", "Extra Forms", "", "Геометрия и рендер", "Geometry & Render", "slab, stairs"),
            PropSpec.text("model", "Модель (JSON/Geo)", "Model (JSON/Geo)", "", "Модель и текстура", "Model & Texture", "ns:geo/chair.geo.json"),
            PropSpec.text("texture", "Текстура", "Texture", "", "Модель и текстура", "Model & Texture", "ns:textures/block/chair.png"),
            PropSpec.text("animation", "Анимации (Geo)", "Geo Animations", "", "Модель и текстура", "Model & Texture", "ns:animations/chair.animation.json"),
            PropSpec.text("idle_animation", "Idle анимация", "Idle Anim", "", "Модель и текстура", "Model & Texture", "idle"),
            PropSpec.text("scale", "Масштаб Geo", "Geo Scale", "1.0", "Модель и текстура", "Model & Texture", "1.0"),
            PropSpec.text("hardness", "Твёрдость", "Hardness", "1.5", "Физика", "Physics", "1.5"),
            PropSpec.text("resistance", "Взрывостойкость", "Resistance", "6", "Физика", "Physics", "6"),
            PropSpec.select("sound", "Звук", "Sound Type", new String[]{"stone", "wood", "metal", "glass", "grass", "sand", "wool", "snow"}, "stone", "Физика", "Physics"),
            PropSpec.text("light", "Свет (0..15)", "Light Level", "0", "Освещение", "Lighting", "0..15"),
            PropSpec.select("block_light", "Блокировать свет", "Block Sunlight", new String[]{"auto", "true", "sky", "solid", "false", "15", "8", "4", "0"}, "auto", "Освещение", "Lighting"),
            PropSpec.color("light_color", "Цветной свет", "Colored Light", "", "Освещение", "Lighting", "#38BDF8"),
            PropSpec.text("light_radius", "Радиус света", "Light Radius", "", "Освещение", "Lighting", "6.0"),
            PropSpec.text("light_intensity", "Яркость света", "Light Intensity", "1.0", "Освещение", "Lighting", "1.0"),
            PropSpec.text("redstone_power", "Редстоун (0..15)", "Redstone Power", "0", "Механика", "Mechanics", "0..15"),
            PropSpec.text("inventory", "Строк инвентаря", "Inventory Rows", "0", "Механика", "Mechanics", "0..6"),
            PropSpec.text("inventory_title", "Заголовок сундука", "Inventory Title", "", "Механика", "Mechanics", "Шкафчик"),
            PropSpec.text("friction", "Трение (0..1)", "Friction", "0.6", "Механика", "Mechanics", "0.6"),
            PropSpec.text("speed", "Множ. скорости", "Speed Factor", "1.0", "Механика", "Mechanics", "1.0"),
            PropSpec.text("jump", "Множ. прыжка", "Jump Factor", "1.0", "Механика", "Mechanics", "1.0"),
            PropSpec.bool("collision", "Коллизия", "Collision", "true", "Флаги", "Flags"),
            PropSpec.bool("requires_tool", "Нужен инструмент", "Requires Tool", "false", "Флаги", "Flags"),
            PropSpec.bool("gravity", "Падает как песок", "Gravity", "false", "Флаги", "Flags"),
            PropSpec.bool("glow", "Светящийся слой", "Emissive Glow", "false", "Флаги", "Flags"),
            PropSpec.bool("roll", "Вращение осями", "Axis Roll", "false", "Флаги", "Flags"),
            PropSpec.bool("dynamic", "Хамелеон (dynamic)", "Dynamic Mimic", "false", "Флаги", "Flags"),
            PropSpec.select("dynamic_click", "Доступ ПКМ (dynamic)", "Dynamic Click", new String[]{"creative", "op", "all", "none"}, "creative", "Флаги", "Flags"),
            PropSpec.bool("dynamic_faces", "По граням (Ctrl+ПКМ, Shift+колесо)", "Per-face (Ctrl+RMB, Shift+wheel)", "true", "Флаги", "Flags"),
            PropSpec.bool("dynamic_split", "Деление грани (Alt+ПКМ)", "Split Face (Alt+RMB)", "true", "Флаги", "Flags"),
            PropSpec.bool("dynamic_replace", "Перезапись текстуры", "Allow Retexture", "false", "Флаги", "Flags")
    );

    private static final List<PropSpec> ITEM_PROPS = List.of(
            PropSpec.text("id", "ID предмета", "Item ID", "custom_item", "Основное", "General", "keycard_l3"),
            PropSpec.text("name", "Название", "Display Name", "&eНовый предмет", "Основное", "General", "&bКлюч-карта"),
            PropSpec.text("lore", "Описание (lore)", "Lore", "", "Основное", "General", "&7Уровень доступа 3"),
            PropSpec.text("tab", "Вкладка креатива", "Creative Tab", "", "Основное", "General", "my_tab"),
            PropSpec.select("type", "Тип предмета", "Item Type", new String[]{
                    "item", "food", "drink", "sword", "pickaxe", "axe", "shovel", "hoe",
                    "helmet", "chestplate", "leggings", "boots", "fishing_rod", "shears", "spawn_egg"
            }, "item", "Параметры", "Parameters"),
            PropSpec.select("rarity", "Редкость", "Rarity", new String[]{"common", "uncommon", "rare", "epic"}, "common", "Параметры", "Parameters"),
            PropSpec.text("stack_size", "Размер стака", "Max Stack", "64", "Параметры", "Parameters", "1..64"),
            PropSpec.select("tier", "Материал (tier)", "Tool Tier", new String[]{"iron", "wood", "stone", "gold", "diamond", "netherite"}, "iron", "Бой и броня", "Combat & Armor"),
            PropSpec.text("durability", "Прочность", "Durability", "0", "Бой и броня", "Combat & Armor", "250"),
            PropSpec.text("damage", "Урон", "Attack Damage", "", "Бой и броня", "Combat & Armor", "7.0"),
            PropSpec.text("defense", "Защита брони", "Armor Defense", "0", "Бой и броня", "Combat & Armor", "6"),
            PropSpec.text("toughness", "Твёрдость брони", "Toughness", "0", "Бой и броня", "Combat & Armor", "2.0"),
            PropSpec.text("nutrition", "Сытость (еда)", "Nutrition", "4", "Еда и использование", "Food & Use", "1..20"),
            PropSpec.text("saturation", "Насыщение", "Saturation", "0.6", "Еда и использование", "Food & Use", "0.6"),
            PropSpec.text("use_duration", "Длит. исп. (тики)", "Use Duration", "0", "Еда и использование", "Food & Use", "32"),
            PropSpec.text("cooldown", "Кулдаун (тики)", "Cooldown Ticks", "0", "Еда и использование", "Food & Use", "20"),
            PropSpec.text("heal", "Лечение (HP)", "Heal Amount", "0", "Еда и использование", "Food & Use", "4"),
            PropSpec.text("return_item", "Возврат предмета", "Return Item", "", "Еда и использование", "Food & Use", "minecraft:glass_bottle"),
            PropSpec.text("effects", "Эффекты зелий", "Potion Effects", "", "Еда и использование", "Food & Use", "speed 10s 1"),
            PropSpec.text("model", "Модель (JSON/Geo)", "Model (JSON/Geo)", "", "3D и Анимации", "3D & Animations", "ns:geo/item.geo.json"),
            PropSpec.text("texture", "Текстура", "Texture", "", "3D и Анимации", "3D & Animations", "ns:textures/item/card.png"),
            PropSpec.text("animation", "Анимации (Geo)", "Geo Animations", "", "3D и Анимации", "3D & Animations", "ns:animations/item.animation.json"),
            PropSpec.text("idle_animation", "Idle анимация", "Idle Anim", "", "3D и Анимации", "3D & Animations", "idle"),
            PropSpec.text("scale", "Масштаб 3D", "3D Scale", "1.0", "3D и Анимации", "3D & Animations", "1.0"),
            PropSpec.bool("hold", "Удержание ПКМ", "Hold RMB Mode", "false", "3D и Анимации", "3D & Animations"),
            PropSpec.text("hold_geo_animation", "Hold Geo аним.", "Hold Geo Anim", "", "3D и Анимации", "3D & Animations", "aim"),
            PropSpec.text("hold_player_animation", "Hold Player аним.", "Hold Player Anim", "", "3D и Анимации", "3D & Animations", "hold_rifle"),
            PropSpec.text("release_geo_animation", "Release Geo аним.", "Release Geo Anim", "", "3D и Анимации", "3D & Animations", "fire"),
            PropSpec.text("release_player_animation", "Release Player аним.", "Release Player Anim", "", "3D и Анимации", "3D & Animations", "recoil"),
            PropSpec.color("light_color", "Цветной свет", "Colored Light", "", "Свет и флаги", "Light & Flags", "#38BDF8"),
            PropSpec.text("light_radius", "Радиус света", "Light Radius", "", "Свет и флаги", "Light & Flags", "6.0"),
            PropSpec.text("light_intensity", "Яркость света", "Light Intensity", "1.0", "Свет и флаги", "Light & Flags", "1.0"),
            PropSpec.text("spawn_entity", "Сущность яйца", "Spawn Entity", "", "Свет и флаги", "Light & Flags", "ns:guard_bot"),
            PropSpec.bool("fire_resistant", "Огнестойкий", "Fire Resistant", "false", "Свет и флаги", "Light & Flags"),
            PropSpec.bool("glow", "Свечение (glint)", "Glint / Glow", "false", "Свет и флаги", "Light & Flags"),
            PropSpec.bool("always_eat", "Есть при полном сыт.", "Always Eat", "false", "Свет и флаги", "Light & Flags")
    );

    private static final String[] FLAG_OPTS = new String[]{"inherit", "true", "false"};

    private static final List<PropSpec> ATTRIBUTE_PROPS = List.of(
            PropSpec.text("id", "ID атрибута", "Attribute ID", "mana", "Основное", "General", "mana"),
            PropSpec.select("target", "Для кого", "Target", new String[]{"players", "mobs", "all"}, "players", "Основное", "General"),
            PropSpec.text("min", "Минимум", "Minimum", "0", "Значения", "Values", "0"),
            PropSpec.text("max", "Максимум", "Maximum", "20", "Значения", "Values", "20"),
            PropSpec.text("default", "При создании", "Initial value", "", "Значения", "Values", "max"),
            PropSpec.text("regen", "Восстановление / с", "Recovery / s", "0", "Восстановление", "Recovery", "0"),
            PropSpec.text("delay", "Задержка (с)", "Delay (s)", "0", "Восстановление", "Recovery", "0")
    );

    private static final List<PropSpec> REGION_PROPS = List.of(
            PropSpec.text("id", "ID региона", "Region ID", "spawn_zone", "Основное", "General", "spawn_zone"),
            PropSpec.text("name", "Название", "Display Name", "&bБезопасная зона", "Основное", "General", "&bСпавн"),
            PropSpec.text("world", "Мир (world)", "Dimension", "minecraft:overworld", "Основное", "General", "minecraft:overworld / any"),
            PropSpec.text("priority", "Приоритет", "Priority", "10", "Основное", "General", "0..100 (выше важнее)"),
            PropSpec.color("color", "Цвет границ 3D", "3D Border Color", "#38BDF8", "Основное", "General", "#38BDF8"),
            PropSpec.select("shape", "Форма зоны", "Shape", new String[]{"cuboid", "sphere", "cylinder", "global"}, "cuboid", "Геометрия", "Geometry"),
            PropSpec.text("pos1", "Точка 1 (pos1)", "Corner 1 (pos1)", "0 60 0", "Геометрия", "Geometry", "x y z (или 3D-камера)"),
            PropSpec.text("pos2", "Точка 2 (pos2)", "Corner 2 (pos2)", "20 80 20", "Геометрия", "Geometry", "x y z (или 3D-камера)"),
            PropSpec.text("center", "Центр (сфера/цил.)", "Center (sph/cyl)", "10 64 10", "Геометрия", "Geometry", "x y z"),
            PropSpec.text("radius", "Радиус (сфера/цил.)", "Radius", "15", "Геометрия", "Geometry", "15"),
            PropSpec.text("min_y", "Мин. Y (цилиндр)", "Min Y (cylinder)", "60", "Геометрия", "Geometry", "60"),
            PropSpec.text("max_y", "Макс. Y (цилиндр)", "Max Y (cylinder)", "90", "Геометрия", "Geometry", "90"),
            PropSpec.select("pvp", "PvP", "PvP", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("break", "Ломать блоки", "Break Blocks", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("place", "Ставить блоки", "Place Blocks", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("interact", "Взаимодействие", "Interact (RMB)", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("damage", "Получение урона", "Entity Damage", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("fall_damage", "Урон от падения", "Fall Damage", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("hunger", "Голод", "Hunger Drain", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("mob_spawn", "Спавн мобов", "Mob Spawning", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("explosions", "Взрывы", "Explosions", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("item_drop", "Выброс предметов", "Item Drop", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("item_pickup", "Подбор предметов", "Item Pickup", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.select("entry", "Вход в регион", "Allow Entry", FLAG_OPTS, "inherit", "Флаги защиты", "Protection Flags"),
            PropSpec.text("bypass_permission", "Право обхода", "Bypass Perm", "", "Доступ и вход", "Access & Entry", "region.bypass"),
            PropSpec.text("greeting", "Приветствие входа", "Greeting Msg", "", "Доступ и вход", "Access & Entry", "&aВы вошли в зону!"),
            PropSpec.text("farewell", "Прощание выхода", "Farewell Msg", "", "Доступ и вход", "Access & Entry", "&7Вы покинули зону"),
            PropSpec.text("music", "Музыка зоны", "Zone Music", "", "Доступ и вход", "Access & Entry", "ns:music.hub"),
            PropSpec.color("fog_color", "Цвет тумана", "Fog Color", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "#1A2E1A"),
            PropSpec.text("fog_start", "Начало тумана (м)", "Fog Start (m)", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "8"),
            PropSpec.text("fog_end", "Конец тумана (м)", "Fog End (m)", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "40"),
            PropSpec.color("sky_color", "Цвет неба", "Sky Color", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "#2D3B2D"),
            PropSpec.text("ambient_light", "Базовый свет (0..1)", "Ambient Light (0..1)", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "0.25"),
            PropSpec.color("light_tint", "Оттенок света", "Light Tint", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "#88FF88"),
            PropSpec.select("weather", "Погода", "Weather", new String[]{"inherit", "clear", "rain", "storm", "snow", "ash"}, "inherit", "Атмосфера и Пост-FX", "Atmosphere & Post-FX"),
            PropSpec.text("time", "Время (0..24000)", "Visual Time", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "18000"),
            PropSpec.text("vignette", "Виньетка (0..1)", "Vignette (0..1)", "0", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "0.45"),
            PropSpec.color("vignette_color", "Цвет виньетки", "Vignette Color", "#000000", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "#1A0505"),
            PropSpec.text("blur", "Размытие (0..1)", "Blur (0..1)", "0", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "0.3"),
            PropSpec.text("grain", "Зерно плёнки (0..1)", "Film Grain (0..1)", "0", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "0.25"),
            PropSpec.text("glitch", "Глитч (0..1)", "Glitch (0..1)", "0", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "0.2"),
            PropSpec.text("shake", "Тряска экрана (0..1)", "Screen shake (0..1)", "0", "Анимации экрана", "Screen motion", "0.2"),
            PropSpec.text("sway", "Покачивание (0..1)", "Sway (0..1)", "0", "Анимации экрана", "Screen motion", "0.2"),
            PropSpec.text("pulse", "Пульсация зума (0..1)", "Zoom pulse (0..1)", "0", "Анимации экрана", "Screen motion", "0.2"),
            PropSpec.text("wave", "Волны (0..1)", "Waves (0..1)", "0", "Анимации экрана", "Screen motion", "0.2"),
            PropSpec.color("color_tint", "Цветокоррекция", "Color Tint", "", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "#FF4422"),
            PropSpec.text("tint_alpha", "Сила тонировки (0..1)", "Tint Alpha (0..1)", "0", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "0.2"),
            PropSpec.text("transition_time", "Плавность (сек)", "Transition (sec)", "1.5", "Атмосфера и Пост-FX", "Atmosphere & Post-FX", "1.5")
    );

    private static final List<PropSpec> PARTICLE_PROPS = List.of(
            PropSpec.text("id", "ID частицы", "Particle ID", "custom_fx", "Основное", "General", "energy_spark"),
            PropSpec.select("shape", "Форма эмиттера", "Emitter Shape", new String[]{"point", "sphere", "ring", "helix", "beam", "line", "orbit", "cone", "box", "burst"}, "sphere", "Основное", "General"),
            PropSpec.select("play_mode", "Режим (как анимация)", "Play Mode", new String[]{"once", "loop", "burst"}, "once", "Основное", "General"),
            PropSpec.text("duration", "Длительность (сек)", "Duration (sec)", "1.5", "Основное", "General", "0..120 (для once)"),
            PropSpec.text("sprite", "PNG-спрайт", "PNG Sprite", "", "Основное", "General", "ns:textures/particle/spark.png"),
            PropSpec.text("count", "Кол-во (burst)", "Burst Count", "16", "Спавн", "Emission", "1..256"),
            PropSpec.text("rate", "Частота (/сек)", "Rate (/sec)", "12", "Спавн", "Emission", "1..120"),
            PropSpec.text("lifetime", "Время жизни (сек)", "Lifetime (sec)", "1.2", "Спавн", "Emission", "0.1..20"),
            PropSpec.text("radius", "Радиус спавна", "Spawn Radius", "0.5", "Спавн", "Emission", "0.5"),
            PropSpec.text("spread", "Разброс скорости", "Velocity Spread", "0.2", "Спавн", "Emission", "0.2"),
            PropSpec.color("color_start", "Начальный цвет", "Start Color", "#38BDF8", "Градиент и вид", "Gradient & Look", "#38BDF8"),
            PropSpec.color("color_end", "Конечный цвет", "End Color", "#A78BFA", "Градиент и вид", "Gradient & Look", "#A78BFA"),
            PropSpec.text("alpha_start", "Нач. прозрачность", "Start Alpha", "1.0", "Градиент и вид", "Gradient & Look", "0..1"),
            PropSpec.text("alpha_end", "Кон. прозрачность", "End Alpha", "0.0", "Градиент и вид", "Gradient & Look", "0..1"),
            PropSpec.text("size_start", "Нач. размер", "Start Size", "0.25", "Градиент и вид", "Gradient & Look", "0.25"),
            PropSpec.text("size_end", "Кон. размер", "End Size", "0.05", "Градиент и вид", "Gradient & Look", "0.05"),
            PropSpec.text("velocity", "Скорость (x y z)", "Velocity (x y z)", "0 0.35 0", "Физика", "Physics", "0 0.35 0"),
            PropSpec.text("gravity", "Гравитация", "Gravity", "0.0", "Физика", "Physics", "0.0 / 0.8"),
            PropSpec.text("drag", "Сопротивление", "Drag (0.5..1)", "0.96", "Физика", "Physics", "0.96"),
            PropSpec.text("spin", "Вращение (град/с)", "Spin (deg/s)", "0", "Физика", "Physics", "90"),
            PropSpec.bool("glow", "Свечение (unlit)", "Glow (unlit)", "true", "Физика", "Physics"),
            PropSpec.text("bone", "Кость по умолч.", "Default Bone", "", "Привязка и позиция", "Attachment & Offset", "head / right_arm"),
            PropSpec.text("offset", "Смещение (x y z)", "Spawn Offset (x y z)", "0 0 0", "Привязка и позиция", "Attachment & Offset", "0 0.5 0"),
            PropSpec.bool("local_space", "По взгляду (local)", "Local Space (yaw)", "false", "Привязка и позиция", "Attachment & Offset")
    );

    private static final List<PropSpec> PROP_PROPS = List.of(
            PropSpec.text("id", "Слот (ID)", "Slot ID", "prop_1", "Основное", "General", "backpack_tac"),
            PropSpec.text("target", "Цель (of)", "Target (of)", "player", "Основное", "General", "player / npc \"guard\""),
            PropSpec.select("bone", "Кость / Риг", "Bone / Rig",
                    new String[]{"all", "head", "body", "right_arm", "left_arm", "right_leg", "left_leg"},
                    "body", "Основное", "General"),
            PropSpec.select("mode", "Тип пропа", "Prop Mode", new String[]{"model", "item"}, "model", "Основное", "General"),
            PropSpec.text("model", "Geo модель", "Geo Model", "", "Модель / Предмет", "Model / Item", "ns:geo/armor.geo.json"),
            PropSpec.text("item", "Предмет (item)", "Item ID", "minecraft:diamond_sword", "Модель / Предмет", "Model / Item", "minecraft:spyglass"),
            PropSpec.text("texture", "Текстура (Geo)", "Texture (Geo)", "", "Модель / Предмет", "Model / Item", "ns:textures/entity/armor.png"),
            PropSpec.text("glow_texture", "Текстура свечения", "Glowmask Texture", "", "Модель / Предмет", "Model / Item", "ns:textures/entity/armor_glowmask.png"),
            PropSpec.color("color", "Оттенок (color)", "Color Tint", "#FFFFFFFF", "Модель / Предмет", "Model / Item", "#FFFFFFFF"),
            PropSpec.bool("glow", "Свечение (fullbright)", "Glow (fullbright)", "false", "Модель / Предмет", "Model / Item"),
            PropSpec.text("anim_file", "Файл анимации", "Animation File", "", "Анимация (Geo)", "Animation (Geo)", "ns:animations/drone.animation.json"),
            PropSpec.text("animation", "Клип анимации", "Animation Clip", "", "Анимация (Geo)", "Animation (Geo)", "idle / hover"),
            PropSpec.text("anim_speed", "Скорость анимации", "Animation Speed", "1.0", "Анимация (Geo)", "Animation (Geo)", "0.5 / 1.0 / 2.0"),
            PropSpec.select("anim_mode", "Режим анимации", "Play Mode",
                    new String[]{"auto", "loop", "once", "hold"},
                    "auto", "Анимация (Geo)", "Animation (Geo)"),
            PropSpec.text("bones", "Кости (кадрир.)", "Bones (slice)", "", "Риг / Кадрирование", "Rig / Bone Slice", "pauldron_r,glove_r"),
            PropSpec.text("map", "Карта костей (map)", "Rig Map (bone=limb)", "", "Риг / Кадрирование", "Rig / Bone Slice", "shoulder_r=right_arm; shoulder_l=left_arm"),
            PropSpec.text("offset", "Смещение X Y Z (px)", "Offset X Y Z (px)", "0 0 0", "Трансформация (Gizmo)", "Transform (Gizmo)", "-6 5 2"),
            PropSpec.text("rotation", "Поворот (rx ry rz)", "Rotation (rx ry rz)", "0 0 0", "Трансформация (Gizmo)", "Transform (Gizmo)", "0 90 0"),
            PropSpec.text("scale", "Масштаб", "Scale", "1.0", "Трансформация (Gizmo)", "Transform (Gizmo)", "1.0")
    );

    private static final List<PropSpec> RECIPE_PROPS = List.of(
            PropSpec.text("id", "ID рецепта", "Recipe ID", "custom_craft", "Основное", "General", "steel_sword"),
            PropSpec.select("type", "Тип крафта", "Recipe Type",
                    new String[]{"shaped", "shapeless", "smelting", "blasting", "smoking", "campfire", "stonecutting"},
                    "shaped", "Основное", "General"),
            PropSpec.text("result", "Результат", "Result Item", "minecraft:diamond_sword", "Основное", "General", "ns:item или minecraft:iron_ingot"),
            PropSpec.text("count", "Кол-во результата", "Result Count", "1", "Основное", "General", "1..64"),
            PropSpec.text("xp", "Опыт (печь)", "Cooking XP", "0.35", "Печь / Обжиг", "Smelting", "0.35"),
            PropSpec.text("time", "Время (тики)", "Cook Time", "200", "Печь / Обжиг", "Smelting", "200 (10 сек)"),
            PropSpec.text("slot_0", "Слот 1 / Вход", "Slot 1 / Input", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", "minecraft:iron_ingot"),
            PropSpec.text("slot_1", "Слот 2 (верх-ц.)", "Slot 2 (top-mid)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", ""),
            PropSpec.text("slot_2", "Слот 3 (верх-пр.)", "Slot 3 (top-R)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", ""),
            PropSpec.text("slot_3", "Слот 4 (сред-лев)", "Slot 4 (mid-L)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", ""),
            PropSpec.text("slot_4", "Слот 5 (центр)", "Slot 5 (center)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", ""),
            PropSpec.text("slot_5", "Слот 6 (сред-пр.)", "Slot 6 (mid-R)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", ""),
            PropSpec.text("slot_6", "Слот 7 (низ-лев.)", "Slot 7 (bot-L)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", ""),
            PropSpec.text("slot_7", "Слот 8 (низ-ц.)", "Slot 8 (bot-mid)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", ""),
            PropSpec.text("slot_8", "Слот 9 (низ-пр.)", "Slot 9 (bot-R)", "", "Сетка 3×3 / Вход", "3×3 Grid / Input", "")
    );

    private static final List<PropSpec> LOOT_PROPS = List.of(
            PropSpec.text("id", "ID таблицы лута", "Loot Table ID", "supply_crate", "Таблица лута", "Loot Table", "supply_crate"),
            PropSpec.text("rolls", "Броски (rolls)", "Rolls", "2..4", "Таблица лута", "Loot Table", "1 или 2..4"),
            PropSpec.text("bonus_rolls", "Бонус-броски", "Bonus Rolls", "0", "Таблица лута", "Loot Table", "0"),
            PropSpec.text("e_item", "Предмет дропа", "Drop Item", "minecraft:emerald", "Выбранный дроп", "Selected Drop", "minecraft:diamond"),
            PropSpec.text("e_count", "Количество", "Count Range", "1..3", "Выбранный дроп", "Selected Drop", "1 или 1..4"),
            PropSpec.text("e_weight", "Вес (weight)", "Weight", "10", "Выбранный дроп", "Selected Drop", "1..1000"),
            PropSpec.text("e_chance", "Шанс (0..1 / %)", "Chance", "1.0", "Выбранный дроп", "Selected Drop", "1.0 или 25%"),
            PropSpec.text("e_name", "Кастом имя", "Custom Name", "", "Выбранный дроп", "Selected Drop", "&eРедкий трофей"),
            PropSpec.text("e_lore", "Описание (|)", "Lore (|)", "", "Выбранный дроп", "Selected Drop", "&7Из ящика снабжения")
    );

    private static final List<PropSpec> PATROL_PROPS = List.of(
            PropSpec.text("id", "ID маршрута", "Patrol Route ID", "guard_route", "Маршрут", "Route", "guard_route"),
            PropSpec.text("world", "Мир (world)", "World", "", "Маршрут", "Route", "minecraft:overworld"),
            PropSpec.select("mode", "Режим (mode)", "Mode", new String[]{"loop", "pingpong", "once"}, "loop", "Маршрут", "Route"),
            PropSpec.text("speed", "Скорость (speed)", "Speed", "0.9", "Маршрут", "Route", "0.9"),
            PropSpec.text("w_pos", "Координаты X Y Z", "Position X Y Z", "0 64 0", "Выбранная точка", "Selected Waypoint", "10.5 64 -5.5"),
            PropSpec.text("w_wait", "Пауза (wait)", "Wait Time", "", "Выбранная точка", "Selected Waypoint", "3s или 60t"),
            PropSpec.text("w_look", "Взгляд (yaw pitch)", "Look (yaw pitch)", "", "Выбранная точка", "Selected Waypoint", "90 0 (опц.)")
    );

    private static final List<PropSpec> AI_PROPS = List.of(
            PropSpec.text("id", "ID профиля ИИ", "AI Profile ID", "guard_ai", "Основное", "General", "guard_ai"),
            PropSpec.text("patrol", "Маршрут (patrol)", "Patrol Route", "", "Основное", "General", "ID из define patrol"),
            PropSpec.select("behavior", "Поведение", "Behavior", new String[]{"attack", "chase", "flee", "investigate", "observe"}, "attack", "Основное", "General"),
            PropSpec.select("target", "Цели (target)", "Target Filter", new String[]{"players", "mobs", "hostile", "all", "none"}, "players", "Основное", "General"),
            PropSpec.text("vision_range", "Дальность зрения", "Vision Range", "16", "Сенсоры (Зрение и Слух)", "Sensors (Vision & Hearing)", "16"),
            PropSpec.text("vision_fov", "Угол обзора (FOV°)", "Vision FOV (°)", "110", "Сенсоры (Зрение и Слух)", "Sensors (Vision & Hearing)", "110"),
            PropSpec.text("hearing_range", "Радиус слуха", "Hearing Range", "12", "Сенсоры (Зрение и Слух)", "Sensors (Vision & Hearing)", "12"),
            PropSpec.bool("ignore_creative", "Игнор креатив/спект.", "Ignore Creative", "true", "Сенсоры (Зрение и Слух)", "Sensors (Vision & Hearing)"),
            PropSpec.text("ignore_permission", "Право союзника", "Ally Permission", "", "Сенсоры (Зрение и Слух)", "Sensors (Vision & Hearing)", "role.guard"),
            PropSpec.text("patrol_speed", "Скорость патруля", "Patrol Speed", "0.85", "Движение и Бой", "Movement & Combat", "0.85"),
            PropSpec.text("chase_speed", "Скорость погони", "Chase Speed", "1.2", "Движение и Бой", "Movement & Combat", "1.2"),
            PropSpec.text("attack_range", "Дистанция атаки", "Attack Range", "2.2", "Движение и Бой", "Movement & Combat", "2.2"),
            PropSpec.text("attack_damage", "Урон атаки", "Attack Damage", "4.0", "Движение и Бой", "Movement & Combat", "4.0"),
            PropSpec.text("attack_cooldown", "КД атаки", "Attack Cooldown", "20t", "Движение и Бой", "Movement & Combat", "20t или 1s"),
            PropSpec.text("lose_time", "Память цели", "Lose Time", "5s", "Движение и Бой", "Movement & Combat", "5s"),
            PropSpec.text("investigate_time", "Время осмотра", "Investigate Time", "4s", "Движение и Бой", "Movement & Combat", "4s"),
            PropSpec.bool("open_doors", "Открывать двери", "Open Doors", "true", "Движение и Бой", "Movement & Combat"),
            PropSpec.bool("return_home", "Возвращаться домой", "Return Home", "true", "Движение и Бой", "Movement & Combat"),
            PropSpec.text("idle_anim", "Анимация покоя", "Idle Anim", "", "Анимации состояний (NPC / Geo)", "State Animations (NPC / Geo)", "idle"),
            PropSpec.text("walk_anim", "Анимация ходьбы", "Walk Anim", "", "Анимации состояний (NPC / Geo)", "State Animations (NPC / Geo)", "walk"),
            PropSpec.text("chase_anim", "Анимация погони", "Chase Anim", "", "Анимации состояний (NPC / Geo)", "State Animations (NPC / Geo)", "run"),
            PropSpec.text("attack_anim", "Анимация атаки", "Attack Anim", "", "Анимации состояний (NPC / Geo)", "State Animations (NPC / Geo)", "attack"),
            PropSpec.text("investigate_anim", "Анимация осмотра", "Investigate Anim", "", "Анимации состояний (NPC / Geo)", "State Animations (NPC / Geo)", "look_around"),
            PropSpec.text("flee_anim", "Анимация бегства", "Flee Anim", "", "Анимации состояний (NPC / Geo)", "State Animations (NPC / Geo)", "flee")
    );

    private static final List<PropSpec> SCHEMATIC_PROPS = List.of(
            PropSpec.text("id", "Имя схематики", "Schematic Name", "my_build", "Основное", "General", "castle_gate"),
            PropSpec.select("action", "Режим кода .sc", "Script Action", new String[]{"paste", "save"}, "paste", "Основное", "General"),
            PropSpec.text("world", "Мир (world)", "World", "", "Основное", "General", "пусто = текущий / minecraft:overworld"),
            PropSpec.text("pos1", "Угол 1 (pos1)", "Corner 1 (pos1)", "0 64 0", "Создание (Save .nbt)", "Create (Save .nbt)", "X1 Y1 Z1"),
            PropSpec.text("pos2", "Угол 2 (pos2)", "Corner 2 (pos2)", "8 72 8", "Создание (Save .nbt)", "Create (Save .nbt)", "X2 Y2 Z2"),
            PropSpec.text("origin", "Точка опоры (origin)", "Origin Anchor", "min", "Создание (Save .nbt)", "Create (Save .nbt)", "min / player / X Y Z"),
            PropSpec.text("at", "Точка вставки (at)", "Paste Target (at)", "player", "Загрузка (Paste)", "Load (Paste)", "player / X Y Z"),
            PropSpec.select("rotate", "Поворот (rotate)", "Rotation", new String[]{"0", "90", "180", "270"}, "0", "Загрузка (Paste)", "Load (Paste)"),
            PropSpec.select("mirror", "Зеркало (mirror)", "Mirror", new String[]{"none", "x", "z"}, "none", "Загрузка (Paste)", "Load (Paste)"),
            PropSpec.bool("ignore_air", "Игнорировать воздух", "Ignore Air", "true", "Загрузка (Paste)", "Load (Paste)")
    );

    // ── Клиентский кэш схематик сервера (v1.5.2) ─────────────────────────────
    private static List<SchematicWorldEngine.SchematicSummary> serverSchematics = List.of();
    private static final Map<String, SchematicWorldEngine.SchematicPreview> schematicPreviews = new HashMap<>();
    private static final Set<String> schematicPreviewPending = new HashSet<>();
    private static boolean schematicListRequested = false;
    private static String schematicDeleteArmedName = "";
    private static long schematicDeleteArmedAt = 0L;

    public static void resetSchematicCache() {
        serverSchematics = List.of();
        schematicPreviews.clear();
        schematicPreviewPending.clear();
        schematicListRequested = false;
        schematicDeleteArmedName = "";
    }

    @Nullable
    private static SchematicWorldEngine.SchematicSummary findServerSchematic(@Nullable String name) {
        if (name == null || name.isBlank()) return null;
        String clean = name.strip();
        for (SchematicWorldEngine.SchematicSummary s : serverSchematics) {
            if (s.name().equalsIgnoreCase(clean)) return s;
        }
        return null;
    }

    private static void requestSchematicList(boolean force) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.getConnection() == null) return;
        if (!force && schematicListRequested) return;
        schematicListRequested = true;
        ModNetwork.sendToServer(SchematicStudioPacket.Request.list());
    }

    private static void requestSchematicPreview(@Nullable String name, boolean force) {
        if (name == null || name.isBlank()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.getConnection() == null) return;
        String key = name.strip().toLowerCase(Locale.ROOT);
        if (!force && (schematicPreviews.containsKey(key) || schematicPreviewPending.contains(key))) return;
        if (findServerSchematic(name) == null && !force) return;
        schematicPreviewPending.add(key);
        ModNetwork.sendToServer(SchematicStudioPacket.Request.preview(name.strip()));
    }

    public static void onSchematicPacket(SchematicStudioPacket.Response pkt) {
        if (pkt == null) return;
        if (pkt.op() == SchematicStudioPacket.OP_LIST
                || pkt.op() == SchematicStudioPacket.OP_SAVE
                || pkt.op() == SchematicStudioPacket.OP_DELETE) {
            serverSchematics = new ArrayList<>(pkt.summaries());
            schematicListRequested = true;
            syncedDocSnapshot = "";
        }
        if (pkt.preview() != null) {
            String key = pkt.preview().name().strip().toLowerCase(Locale.ROOT);
            schematicPreviews.put(key, pkt.preview());
            schematicPreviewPending.remove(key);
        } else if (pkt.op() == SchematicStudioPacket.OP_PREVIEW && pkt.status().startsWith("err:not_found:")) {
            String nm = pkt.status().substring("err:not_found:".length()).strip().toLowerCase(Locale.ROOT);
            schematicPreviewPending.remove(nm);
            schematicPreviews.remove(nm);
        }
        if (pkt.op() == SchematicStudioPacket.OP_SAVE) {
            if (pkt.ok()) {
                String nm = pkt.status().startsWith("ok:save:") ? pkt.status().substring(8) : "";
                ClientToasts.push(tr("&aСхематика &e" + nm + " &aсохранена в .nbt!",
                        "&aSchematic &e" + nm + " &asaved to .nbt!"));
            } else {
                ClientToasts.push(tr("&cНе удалось сохранить схематику (проверьте pos1/pos2 и права)",
                        "&cFailed to save schematic (check pos1/pos2 and permissions)"));
            }
        } else if (pkt.op() == SchematicStudioPacket.OP_PASTE) {
            if (pkt.ok()) {
                String cnt = pkt.status().startsWith("ok:paste:") ? pkt.status().substring(9) : "?";
                ClientToasts.push(tr("&aСхематика вставлена в мир (&f" + cnt + " &aблоков)!",
                        "&aSchematic pasted into world (&f" + cnt + " &ablocks)!"));
            } else {
                ClientToasts.push(tr("&cНе удалось вставить схематику (файл .nbt не найден)",
                        "&cFailed to paste schematic (.nbt file not found)"));
            }
        } else if (pkt.op() == SchematicStudioPacket.OP_DELETE) {
            if (pkt.ok()) {
                String nm = pkt.status().startsWith("ok:delete:") ? pkt.status().substring(10) : "";
                schematicPreviews.remove(nm.toLowerCase(Locale.ROOT));
                ClientToasts.push(tr("&eСхематика &f" + nm + " &eудалена с сервера",
                        "&eSchematic &f" + nm + " &edeleted from server"));
            } else {
                ClientToasts.push(tr("&cНе удалось удалить схематику", "&cFailed to delete schematic"));
            }
        }
    }

    private StudioUniversalEditor() {
    }

    // =========================================================================
    // 1. ПУБЛИЧНЫЙ API ДЛЯ StudioScreen И StudioGuiEditor
    // =========================================================================

    public static int countFeaturesIn(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) return 0;
        int count = StudioGuiEditor.countScreensIn(doc);
        for (String line : doc.lines) {
            String s = line.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            String lower = s.toLowerCase(Locale.ROOT);
            if (lower.startsWith("set waypoint ") || lower.startsWith("spawn npc ")
                    || lower.startsWith("attach prop ")
                    || lower.startsWith("save schematic ") || lower.startsWith("paste schematic ")
                    || lower.startsWith("load schematic ")) {
                count++;
            } else if (s.endsWith(":") && (lower.startsWith("define block ")
                    || lower.startsWith("define item ")
                    || lower.startsWith("define armor ")
                    || lower.startsWith("define entity ")
                    || lower.startsWith("define mob ")
                    || lower.startsWith("define boss ")
                    || lower.startsWith("define attribute ") || lower.startsWith("define region ")
                    || lower.startsWith("define zone ")
                    || lower.startsWith("define patrol ")
                    || lower.startsWith("define ai ")
                    || lower.startsWith("define recipe ")
                    || lower.startsWith("define loot ")
                    || lower.startsWith("define particle ")
                    || lower.startsWith("define vfx ")
                    || lower.startsWith("define fx "))) {
                count++;
            }
        }
        return count;
    }

    public static void reloadFromDocument(ScriptDocument doc) {
        StudioGuiEditor.reloadFromDocument(doc);
        syncedDocSnapshot = "";
        nonUiDirty = false;
        focusedPropKey = null;
        selectPopupKey = null;
        colorPickerOpen = false;
        colorPickerPropKey = null;
        cpDragMode = 0;
        acItems = List.of();
        propUndoPushed = false;
        expandedInitialized = false;
        nonUiUndo.clear();
        nonUiRedo.clear();
        ensureSynced(doc, true);
    }

    public static void flushIfDirty(ScriptDocument doc) {
        StudioGuiEditor.flushIfDirty(doc);
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) return;
        if (!doc.name.equals(syncedDocName)) return;
        commitFocusedProp();
        if (nonUiDirty) {
            applyNonUiToDocument(doc, false);
        }
    }

    public static boolean isDirty() {
        return StudioGuiEditor.isDirty() || nonUiDirty;
    }

    public static void applyToDocument(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (cur == null) return;
        if (cur.kind.uiBacked) {
            StudioGuiEditor.applyToDocument(doc);
            syncedDocSnapshot = doc != null ? doc.text() : "";
            rebuildFeatureList(doc, false);
        } else {
            applyNonUiToDocument(doc, true);
        }
    }

    public static void undo(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            StudioGuiEditor.undo(doc);
            return;
        }
        if (cur == null || nonUiUndo.isEmpty()) return;
        focusedPropKey = null;
        propUndoPushed = false;
        acItems = List.of();
        colorPickerOpen = false;
        selectPopupKey = null;
        nonUiRedo.addLast(NonUiSnap.of(cur));
        NonUiSnap prev = nonUiUndo.removeLast();
        cur.props.clear();
        cur.props.putAll(prev.props());
        cur.listItems.clear();
        for (LinkedHashMap<String, String> r : prev.listItems()) cur.listItems.add(new LinkedHashMap<>(r));
        cur.id = cur.props.getOrDefault("id", cur.id);
        clampActiveListItem(cur);
        syncActiveListItemToProps(cur);
        nonUiDirty = true;
    }

    public static void redo(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            StudioGuiEditor.redo(doc);
            return;
        }
        if (cur == null || nonUiRedo.isEmpty()) return;
        focusedPropKey = null;
        propUndoPushed = false;
        acItems = List.of();
        colorPickerOpen = false;
        selectPopupKey = null;
        nonUiUndo.addLast(NonUiSnap.of(cur));
        NonUiSnap next = nonUiRedo.removeLast();
        cur.props.clear();
        cur.props.putAll(next.props());
        cur.listItems.clear();
        for (LinkedHashMap<String, String> r : next.listItems()) cur.listItems.add(new LinkedHashMap<>(r));
        cur.id = cur.props.getOrDefault("id", cur.id);
        clampActiveListItem(cur);
        syncActiveListItemToProps(cur);
        nonUiDirty = true;
    }

    public static boolean dropImageFromExplorer(ScriptDocument doc, String texId, int imgW, int imgH, int mx, int my) {
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.dropImageFromExplorer(doc, texId, imgW, imgH, mx, my);
        }
        if (cur != null && texId != null && !texId.isBlank()) {
            pushNonUiUndo(cur);
            String key = switch (cur.kind) {
                case WAYPOINT -> "icon";
                case NPC -> "skin";
                default -> "texture";
            };
            cur.props.put(key, texId);
            nonUiDirty = true;
            ClientToasts.push(tr("&aТекстура назначена в &e" + key + "&a: &f" + texId,
                    "&aTexture assigned to &e" + key + "&a: &f" + texId));
            return true;
        }
        return false;
    }

    static boolean isFeatureBrowserOpen() {
        return browserOpen;
    }

    static void toggleFeatureBrowser() {
        browserOpen = !browserOpen;
        if (browserOpen) {
            browserSearchFocused = false;
            browserScroll = 0;
            browserScrollVis = 0f;
            selectPopupKey = null;
            colorPickerOpen = false;
            cpDragMode = 0;
            acItems = List.of();
        }
    }

    static String topBarSelectorLabel(Font font, int maxW) {
        FeatureEntry cur = activeFeature();
        if (cur == null || features.isEmpty()) {
            return tr("❖ Выбрать фичу ▾", "❖ Choose Feature ▾");
        }
        String raw = "#" + (activeFeatureIdx + 1) + "/" + features.size()
                + " [" + cur.kind.badge + "] " + cur.displayName() + " ▾";
        return trimWidth(font, raw, Math.max(58, maxW));
    }

    static void cycleFeature(ScriptDocument doc, int delta) {
        ensureSynced(doc, false);
        if (features.isEmpty()) return;
        flushActiveEditsBeforeSwitch(doc);
        int next = (activeFeatureIdx + delta + features.size()) % features.size();
        selectFeatureIndex(doc, next);
    }

    // =========================================================================
    // 2. СИНХРОНИЗАЦИЯ И СКАНИРОВАНИЕ СКРИПТА (HEADLESS-SAFE)
    // =========================================================================

    private static void ensureSynced(ScriptDocument doc, boolean pickByCaret) {
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) {
            features.clear();
            activeFeatureIdx = -1;
            syncedDocName = "";
            syncedDocSnapshot = "";
            return;
        }
        StudioGuiEditor.ensureSynced(doc);
        String text = doc.text();
        boolean sameDoc = doc.name.equals(syncedDocName);
        if (sameDoc && text.equals(syncedDocSnapshot) && !features.isEmpty()) {
            if (activeFeatureIdx >= 0 && activeFeatureIdx < features.size()
                    && features.get(activeFeatureIdx).kind.uiBacked
                    && features.get(activeFeatureIdx).screenIndex != StudioGuiEditor.activeScreenIndex()) {
                rebuildFeatureList(doc, false);
            }
            return;
        }
        if (sameDoc && (nonUiDirty || focusedPropKey != null || StudioGuiEditor.isDirty())) {
            return;
        }
        rebuildFeatureList(doc, !sameDoc || pickByCaret);
    }

    private static void rebuildFeatureList(ScriptDocument doc, boolean pickByCaret) {
        FeatureKind prevKind = null;
        String prevId = "";
        int prevLine = -1;
        if (activeFeatureIdx >= 0 && activeFeatureIdx < features.size()) {
            FeatureEntry old = features.get(activeFeatureIdx);
            prevKind = old.kind;
            prevId = old.id;
            prevLine = old.startLine;
        }

        features.clear();
        if (doc == null || !doc.loaded) {
            activeFeatureIdx = -1;
            return;
        }
        syncedDocName = doc.name;
        syncedDocSnapshot = doc.text();

        List<StudioGuiEditor.ParsedScreenBlock> screens = StudioGuiEditor.screensList();
        boolean hasRealScreens = false;
        for (StudioGuiEditor.ParsedScreenBlock s : screens) {
            if (s.headerLine >= 0) {
                hasRealScreens = true;
                break;
            }
        }
        List<FeatureEntry> nonUi = scanNonUiLines(doc.lines);
        boolean hasRealNonUi = !nonUi.isEmpty();
        if (hasRealScreens || !hasRealNonUi) {
            for (int i = 0; i < screens.size(); i++) {
                StudioGuiEditor.ParsedScreenBlock s = screens.get(i);
                if (s.headerLine < 0 && hasRealNonUi && !StudioGuiEditor.isDirty()) continue;
                FeatureEntry fe = new FeatureEntry();
                fe.kind = s.isWorldScreen ? FeatureKind.WORLD_SCREEN : (s.isHud ? FeatureKind.HUD : FeatureKind.GUI);
                fe.id = s.title == null || s.title.isBlank() ? "screen_" + (i + 1) : s.title;
                fe.contextName = s.contextName == null ? "" : s.contextName;
                fe.screenIndex = i;
                fe.startLine = s.headerLine;
                fe.endLine = s.bodyEndLine;
                fe.indent = s.headerIndent;
                fe.bodyIndent = s.bodyIndent;
                features.add(fe);
            }
        }
        features.addAll(nonUi);
        // Глобальный регион __global__ всегда доступен в редакторе (по умолчанию чистый — ничего не трогает и не пишет в скрипт, пока не применишь)
        boolean hasGlobalRegion = false;
        for (FeatureEntry f : nonUi) {
            if (f.kind == FeatureKind.REGION
                    && (RegionDefinition.GLOBAL_ID.equalsIgnoreCase(f.id)
                    || RegionDefinition.GLOBAL.equalsIgnoreCase(f.props.get("shape")))) {
                hasGlobalRegion = true;
                break;
            }
        }
        if (!hasGlobalRegion) {
            FeatureEntry defGlob = createDefaultGlobalRegion(doc.usesSpacesIndent());
            defGlob.namespace = detectScriptNamespace(doc.lines);
            features.add(defGlob);
        }
        // Схематики сервера из scriptcraft/schematics/*.nbt — сразу видны в списке фич для просмотра, загрузки и вставки
        requestSchematicList(false);
        Set<String> seenSchematics = new HashSet<>();
        for (FeatureEntry f : nonUi) {
            if (f.kind == FeatureKind.SCHEMATIC && f.id != null && !f.id.isBlank()) {
                seenSchematics.add(f.id.strip().toLowerCase(Locale.ROOT));
            }
        }
        for (SchematicWorldEngine.SchematicSummary sum : serverSchematics) {
            if (seenSchematics.add(sum.name().toLowerCase(Locale.ROOT))) {
                FeatureEntry sf = createServerSchematicEntry(sum, doc.usesSpacesIndent());
                sf.namespace = detectScriptNamespace(doc.lines);
                features.add(sf);
            }
        }
        features.sort(Comparator.comparingInt(a -> a.startLine < 0 ? Integer.MAX_VALUE : a.startLine));

        if (!expandedInitialized) {
            expandedInitialized = true;
            expandedKinds.clear();
            for (FeatureEntry f : features) {
                expandedKinds.add(f.kind);
            }
            if (expandedKinds.isEmpty()) {
                expandedKinds.addAll(EnumSet.allOf(FeatureKind.class));
            }
        }

        if (features.isEmpty()) {
            activeFeatureIdx = -1;
            return;
        }

        int chosen = -1;
        if (pickByCaret) {
            int caret = doc.line;
            for (int i = 0; i < features.size(); i++) {
                FeatureEntry f = features.get(i);
                if (f.startLine >= 0 && caret >= f.startLine && caret < Math.max(f.startLine + 1, f.endLine)) {
                    chosen = i;
                    break;
                }
            }
        }
        if (chosen < 0 && prevKind != null) {
            for (int i = 0; i < features.size(); i++) {
                FeatureEntry f = features.get(i);
                if (f.kind == prevKind && f.id.equals(prevId) && (prevLine < 0 || f.startLine == prevLine)) {
                    chosen = i;
                    break;
                }
            }
            if (chosen < 0) {
                for (int i = 0; i < features.size(); i++) {
                    FeatureEntry f = features.get(i);
                    if (f.kind == prevKind && f.id.equals(prevId)) {
                        chosen = i;
                        break;
                    }
                }
            }
        }
        if (chosen < 0) {
            for (int i = 0; i < features.size(); i++) {
                if (features.get(i).startLine >= 0) {
                    chosen = i;
                    break;
                }
            }
        }
        if (chosen < 0) chosen = 0;
        activeFeatureIdx = chosen;
        FeatureEntry sel = features.get(activeFeatureIdx);
        if (sel.kind.uiBacked && sel.screenIndex >= 0) {
            StudioGuiEditor.selectScreenIndex(sel.screenIndex);
        }
        if (sel.kind == FeatureKind.SCHEMATIC) {
            requestSchematicList(false);
            requestSchematicPreview(sel.id, false);
        }
    }

    public static List<FeatureEntry> scanNonUiLines(List<String> lines) {
        List<FeatureEntry> out = new ArrayList<>();
        if (lines == null || lines.isEmpty()) return out;

        String currentCtx = "";
        String currentNamespace = "scriptcraft";
        int i = 0;
        while (i < lines.size()) {
            String raw = lines.get(i);
            String stripped = raw.strip();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                i++;
                continue;
            }
            int indLen = indentWidth(raw);
            String lower = stripped.toLowerCase(Locale.ROOT);
            if (indLen == 0 && (lower.startsWith("namespace ") || lower.startsWith("namespace:"))) {
                String nsRaw = stripInlineComment(stripped.substring("namespace".length())).strip();
                if (nsRaw.startsWith(":")) nsRaw = nsRaw.substring(1).strip();
                nsRaw = unquote(nsRaw).strip().toLowerCase(Locale.ROOT);
                if (!nsRaw.isEmpty() && nsRaw.matches("[a-z0-9_.-]+")) {
                    currentNamespace = nsRaw;
                }
                i++;
                continue;
            }
            if (indLen == 0 && stripped.endsWith(":")) {
                if (lower.startsWith("define block ")
                        || lower.startsWith("define item ")
                        || lower.startsWith("define armor ")
                        || lower.startsWith("define entity ")
                        || lower.startsWith("define mob ")
                        || lower.startsWith("define boss ")
                        || lower.startsWith("define attribute ") || lower.startsWith("define region ")
                        || lower.startsWith("define zone ")
                        || lower.startsWith("define patrol ")
                        || lower.startsWith("define ai ")
                        || lower.startsWith("define recipe ")
                        || lower.startsWith("define loot ")
                        || lower.startsWith("define particle ")
                        || lower.startsWith("define vfx ")
                        || lower.startsWith("define fx ")) {
                    int end = i + 1;
                    String bodyInd = "\t";
                    boolean foundBodyInd = false;
                    List<String> bodyLines = new ArrayList<>();
                    while (end < lines.size()) {
                        String bl = lines.get(end);
                        String bs = bl.strip();
                        if (bs.isEmpty() || bs.startsWith("#")) {
                            if (end + 1 < lines.size() && !lines.get(end + 1).isBlank() && indentWidth(lines.get(end + 1)) > 0) {
                                bodyLines.add(bl);
                                end++;
                                continue;
                            }
                            break;
                        }
                        if (indentWidth(bl) == 0) break;
                        if (!foundBodyInd) {
                            bodyInd = leadingWhitespace(bl);
                            foundBodyInd = true;
                        }
                        bodyLines.add(bl);
                        end++;
                    }
                    FeatureEntry fe = parseDefineBlockEntry(raw, bodyLines, i, end, bodyInd, currentNamespace);
                    if (fe != null) out.add(fe);
                    i = end;
                    continue;
                } else {
                    currentCtx = stripped.substring(0, stripped.length() - 1).strip();
                }
            }
            if (lower.startsWith("set waypoint ")) {
                FeatureEntry wp = parseWaypointLine(raw, i, currentCtx);
                if (wp != null) {
                    wp.namespace = currentNamespace;
                    out.add(wp);
                }
            } else if (lower.startsWith("spawn npc ")) {
                FeatureEntry npc = parseNpcLine(raw, i, currentCtx);
                if (npc != null) {
                    npc.namespace = currentNamespace;
                    out.add(npc);
                }
            } else if (lower.startsWith("attach prop ")) {
                FeatureEntry pr = parseAttachPropLine(raw, i, currentCtx);
                if (pr != null) {
                    pr.namespace = currentNamespace;
                    out.add(pr);
                }
            } else if (lower.startsWith("save schematic ") || lower.startsWith("paste schematic ")
                    || lower.startsWith("load schematic ")) {
                FeatureEntry sc = parseSchematicLine(raw, i, currentCtx);
                if (sc != null) {
                    sc.namespace = currentNamespace;
                    out.add(sc);
                }
            }
            i++;
        }
        return out;
    }

    private static FeatureEntry parseDefineBlockEntry(String headerRaw, List<String> bodyLines,
                                                      int startLine, int endLine, String bodyInd,
                                                      String scriptNamespace) {
        String stripped = headerRaw.strip();
        String noColon = stripped.endsWith(":") ? stripped.substring(0, stripped.length() - 1).strip() : stripped;
        String lower = noColon.toLowerCase(Locale.ROOT);

        FeatureKind kind;
        String kw;
        String id;
        if (lower.startsWith("define block ")) {
            kind = FeatureKind.BLOCK; kw = "define block"; id = noColon.substring(13).strip();
        } else if (lower.startsWith("define item ")) {
            kind = FeatureKind.ITEM; kw = "define item"; id = noColon.substring(12).strip();
        } else if (lower.startsWith("define armor ")) {
            kind = FeatureKind.ITEM; kw = "define armor"; id = noColon.substring(13).strip();
        } else if (lower.startsWith("define entity ")) {
            kind = FeatureKind.ENTITY; kw = "define entity"; id = noColon.substring(14).strip();
        } else if (lower.startsWith("define mob ")) {
            kind = FeatureKind.ENTITY; kw = "define mob"; id = noColon.substring(11).strip();
        } else if (lower.startsWith("define boss ")) {
            kind = FeatureKind.ENTITY; kw = "define boss"; id = noColon.substring(12).strip();
        } else if (lower.startsWith("define attribute ")) {
            kind = FeatureKind.ATTRIBUTE; kw = "define attribute"; id = unquote(noColon.substring(17).strip());
        } else if (lower.startsWith("define region ")) {
            kind = FeatureKind.REGION; kw = "define region"; id = unquote(noColon.substring(14).strip());
        } else if (lower.startsWith("define zone ")) {
            kind = FeatureKind.REGION; kw = "define zone"; id = unquote(noColon.substring(12).strip());
        } else if (lower.startsWith("define patrol ")) {
            kind = FeatureKind.PATROL; kw = "define patrol"; id = unquote(noColon.substring(14).strip());
        } else if (lower.startsWith("define ai ")) {
            kind = FeatureKind.AI; kw = "define ai"; id = unquote(noColon.substring(10).strip());
        } else if (lower.startsWith("define recipe ")) {
            kind = FeatureKind.RECIPE; kw = "define recipe"; id = unquote(noColon.substring(14).strip());
        } else if (lower.startsWith("define loot ")) {
            kind = FeatureKind.LOOT; kw = "define loot"; id = unquote(noColon.substring(12).strip());
        } else if (lower.startsWith("define particle ") || lower.startsWith("define vfx ") || lower.startsWith("define fx ")) {
            int pfx = lower.startsWith("define particle ") ? 16 : (lower.startsWith("define vfx ") ? 11 : 10);
            kind = FeatureKind.PARTICLE; kw = "define particle"; id = unquote(noColon.substring(pfx).strip());
        } else {
            return null;
        }

        FeatureEntry fe = new FeatureEntry();
        fe.kind = kind;
        fe.id = id;
        fe.namespace = (scriptNamespace == null || scriptNamespace.isBlank()) ? "scriptcraft" : scriptNamespace;
        fe.headerKeyword = kw;
        fe.contextName = "define";
        fe.startLine = startLine;
        fe.endLine = endLine;
        fe.indent = leadingWhitespace(headerRaw);
        fe.bodyIndent = bodyInd == null || bodyInd.isEmpty() ? "\t" : bodyInd;

        initDefaults(fe);
        fe.props.put("id", id);
        if ("define armor".equals(kw) && !fe.props.containsKey("type")) {
            fe.props.put("type", "helmet");
        }

        if (kind == FeatureKind.REGION) {
            parseRegionBody(fe, bodyLines);
            return fe;
        }
        if (kind == FeatureKind.PATROL) {
            parsePatrolBody(fe, bodyLines);
            return fe;
        }
        if (kind == FeatureKind.RECIPE) {
            parseRecipeBody(fe, bodyLines);
            return fe;
        }
        if (kind == FeatureKind.LOOT) {
            parseLootBody(fe, bodyLines);
            return fe;
        }

        Set<String> knownKeys = knownPropKeys(kind);
        for (String bl : bodyLines) {
            String bs = bl.strip();
            if (bs.isEmpty() || bs.startsWith("#")) {
                fe.extraRawLines.add(bs);
                continue;
            }
            String noComment = stripInlineComment(bs);
            int colon = noComment.indexOf(':');
            if (colon <= 0) {
                fe.extraRawLines.add(bs);
                continue;
            }
            String rawKey = noComment.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String val = unquote(noComment.substring(colon + 1).strip());
            String canon = canonicalDefineKey(kind, rawKey);
            if ("hitbox".equals(rawKey) && kind == FeatureKind.ENTITY && val.toLowerCase(Locale.ROOT).contains("x")) {
                String[] wh = val.toLowerCase(Locale.ROOT).split("x", 2);
                fe.props.put("width", wh[0].strip());
                fe.props.put("height", wh[1].strip());
            } else if (kind == FeatureKind.BLOCK
                    && ("auto_hitbox".equals(rawKey) || "auto_bounds".equals(rawKey)
                    || "geo_hitbox".equals(rawKey) || "model_hitbox".equals(rawKey))) {
                if ("true".equalsIgnoreCase(val) || "yes".equalsIgnoreCase(val) || "on".equalsIgnoreCase(val)) {
                    if (trimOrEmpty(fe.props.get("hitbox")).isEmpty()) {
                        fe.props.put("hitbox", "auto");
                    }
                } else {
                    fe.extraRawLines.add(bs);
                }
            } else if (knownKeys.contains(canon)) {
                fe.props.put(canon, val);
            } else {
                fe.extraRawLines.add(bs);
            }
        }
        return fe;
    }

    private static void parseRegionBody(FeatureEntry fe, List<String> bodyLines) {
        Set<String> flagSet = Set.of("pvp", "break", "place", "interact", "damage", "fall_damage",
                "hunger", "mob_spawn", "explosions", "item_drop", "item_pickup", "entry");
        Set<String> knownKeys = knownPropKeys(FeatureKind.REGION);
        for (String bl : bodyLines) {
            String bs = bl.strip();
            if (bs.isEmpty() || bs.startsWith("#")) { fe.extraRawLines.add(bs); continue; }
            String noComment = stripInlineComment(bs);
            int colon = noComment.indexOf(':');
            if (colon <= 0) { fe.extraRawLines.add(bs); continue; }
            String rawKey = noComment.substring(0, colon).strip().toLowerCase(Locale.ROOT).replace('-', '_');
            String val = unquote(noComment.substring(colon + 1).strip());
            if ("build".equals(rawKey)) {
                String bv = normalizeRegionBool(val);
                fe.props.put("break", bv);
                fe.props.put("place", bv);
                continue;
            }
            if ("invincible".equals(rawKey)) {
                boolean inv = "true".equals(normalizeRegionBool(val));
                fe.props.put("damage", inv ? "false" : "true");
                continue;
            }
            String canon = switch (rawKey) {
                case "title" -> "name";
                case "dimension" -> "world";
                case "type" -> "shape";
                case "from" -> "pos1";
                case "to" -> "pos2";
                case "bypass" -> "bypass_permission";
                case "visual_time" -> "time";
                case "transition" -> "transition_time";
                default -> RegionDefinition.normalizeFlag(rawKey);
            };
            if (flagSet.contains(canon)) {
                fe.props.put(canon, normalizeRegionBool(val));
            } else if ("shape".equals(canon)) {
                fe.props.put("shape", RegionDefinition.normalizeShape(val));
            } else if (knownKeys.contains(canon)) {
                fe.props.put(canon, val);
            } else {
                fe.extraRawLines.add(bs);
            }
        }
    }

    private static String normalizeRegionBool(String raw) {
        String s = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
        if (s.equals("true") || s.equals("allow") || s.equals("yes") || s.equals("on") || s.equals("1")) return "true";
        if (s.equals("false") || s.equals("deny") || s.equals("no") || s.equals("off") || s.equals("0")) return "false";
        return "inherit";
    }

    private static void parseRecipeBody(FeatureEntry fe, List<String> bodyLines) {
        Map<String, String> rawProps = new LinkedHashMap<>();
        List<String> shapeRows = new ArrayList<>();
        Map<Character, String> keyMap = new LinkedHashMap<>();
        List<String> ingredients = new ArrayList<>();
        boolean sawType = false;
        for (String bl : bodyLines) {
            String bs = bl.strip();
            if (bs.isEmpty() || bs.startsWith("#")) { fe.extraRawLines.add(bs); continue; }
            String noComment = stripInlineComment(bs);
            int colon = noComment.indexOf(':');
            if (colon <= 0) { fe.extraRawLines.add(bs); continue; }
            String rk = noComment.substring(0, colon).strip();
            String k = rk.toLowerCase(Locale.ROOT);
            String v = noComment.substring(colon + 1).strip();
            String unq = unquote(v);
            rawProps.put(rk, unq);
            switch (k) {
                case "type" -> { fe.props.put("type", unq.toLowerCase(Locale.ROOT)); sawType = true; }
                case "result", "output", "item" -> {
                    String r = unq.strip();
                    if (r.matches("\\d+\\s+.+")) {
                        String[] sp = r.split("\\s+", 2);
                        fe.props.put("count", sp[0]);
                        fe.props.put("result", sp[1].strip());
                    } else if (r.toLowerCase(Locale.ROOT).contains(" count ")) {
                        int ci = r.toLowerCase(Locale.ROOT).lastIndexOf(" count ");
                        fe.props.put("count", r.substring(ci + 7).strip());
                        fe.props.put("result", r.substring(0, ci).strip());
                    } else {
                        fe.props.put("result", r);
                    }
                }
                case "count", "amount" -> fe.props.put("count", unq);
                case "xp", "experience" -> fe.props.put("xp", unq);
                case "time", "cooking_time" -> fe.props.put("time", unq);
                case "shape", "pattern" -> {
                    for (String part : splitCsvRespectingQuotes(v)) {
                        String row = unquote(part.strip());
                        if (!row.isEmpty()) shapeRows.add(row.toUpperCase(Locale.ROOT));
                    }
                }
                case "row1", "row2", "row3" -> shapeRows.add(unq.toUpperCase(Locale.ROOT));
                case "keys" -> {
                    for (String pair : splitCsvRespectingQuotes(v)) {
                        int eq = pair.indexOf('=');
                        if (eq < 0) eq = pair.indexOf(':');
                        if (eq > 0) {
                            String ks = unquote(pair.substring(0, eq).strip()).toUpperCase(Locale.ROOT);
                            String vs = unquote(pair.substring(eq + 1).strip());
                            if (!ks.isEmpty() && !vs.isEmpty()) keyMap.put(ks.charAt(0), vs);
                        }
                    }
                }
                case "ingredients", "input", "ingredient" -> {
                    for (String part : splitCsvRespectingQuotes(v)) {
                        String it = unquote(part.strip());
                        if (!it.isEmpty()) ingredients.add(it);
                    }
                }
                default -> {
                    if (rk.length() == 1 && Character.isLetterOrDigit(rk.charAt(0))) {
                        keyMap.put(Character.toUpperCase(rk.charAt(0)), unq);
                    } else if (k.startsWith("key_") && k.length() == 5) {
                        keyMap.put(Character.toUpperCase(rk.charAt(4)), unq);
                    } else {
                        fe.extraRawLines.add(bs);
                    }
                }
            }
        }
        if (!sawType) {
            if (!shapeRows.isEmpty()) fe.props.put("type", RecipeDefinition.SHAPED);
            else if (rawProps.containsKey("xp") || rawProps.containsKey("time") || rawProps.containsKey("cooking_time"))
                fe.props.put("type", RecipeDefinition.SMELTING);
            else fe.props.put("type", RecipeDefinition.SHAPELESS);
        }
        for (int s = 0; s < 9; s++) fe.props.put("slot_" + s, "");
        if (!shapeRows.isEmpty()) {
            for (int r = 0; r < Math.min(3, shapeRows.size()); r++) {
                String row = shapeRows.get(r);
                for (int c = 0; c < Math.min(3, row.length()); c++) {
                    char ch = row.charAt(c);
                    if (ch != ' ' && keyMap.containsKey(ch)) {
                        fe.props.put("slot_" + (r * 3 + c), keyMap.get(ch));
                    }
                }
            }
        } else if (!ingredients.isEmpty()) {
            for (int i = 0; i < Math.min(9, ingredients.size()); i++) {
                fe.props.put("slot_" + i, ingredients.get(i));
            }
        }
    }

    private static void parseLootBody(FeatureEntry fe, List<String> bodyLines) {
        fe.listItems.clear();
        for (String bl : bodyLines) {
            String bs = bl.strip();
            if (bs.isEmpty() || bs.startsWith("#")) { fe.extraRawLines.add(bs); continue; }
            String noComment = stripInlineComment(bs);
            int colon = noComment.indexOf(':');
            if (colon <= 0) { fe.extraRawLines.add(bs); continue; }
            String k = noComment.substring(0, colon).strip().toLowerCase(Locale.ROOT).replace('-', '_');
            String v = noComment.substring(colon + 1).strip();
            if ("rolls".equals(k)) {
                fe.props.put("rolls", unquote(v));
            } else if ("bonus_rolls".equals(k) || "bonus".equals(k)) {
                fe.props.put("bonus_rolls", unquote(v));
            } else if ("entry".equals(k) || "drop".equals(k) || "item".equals(k)) {
                try {
                    List<Token> ts = Tokenizer.tokenize(v);
                    if (ts.isEmpty()) continue;
                    LinkedHashMap<String, String> row = new LinkedHashMap<>();
                    row.put("item", ts.get(0).value());
                    row.put("count", "1");
                    row.put("weight", "10");
                    row.put("chance", "1.0");
                    row.put("name", "");
                    row.put("lore", "");
                    int idx = 1;
                    while (idx < ts.size()) {
                        String opt = ts.get(idx).quoted() ? "" : ts.get(idx).value().toLowerCase(Locale.ROOT);
                        if ((opt.equals("count") || opt.equals("amount")) && idx + 1 < ts.size()) {
                            row.put("count", ts.get(idx + 1).value()); idx += 2;
                        } else if (opt.equals("weight") && idx + 1 < ts.size()) {
                            row.put("weight", ts.get(idx + 1).value()); idx += 2;
                        } else if (opt.equals("chance") && idx + 1 < ts.size()) {
                            row.put("chance", ts.get(idx + 1).value()); idx += 2;
                        } else if ((opt.equals("name") || opt.equals("named")) && idx + 1 < ts.size()) {
                            row.put("name", ts.get(idx + 1).value()); idx += 2;
                        } else if (opt.equals("lore") && idx + 1 < ts.size()) {
                            row.put("lore", ts.get(idx + 1).value()); idx += 2;
                        } else {
                            idx++;
                        }
                    }
                    fe.listItems.add(row);
                } catch (Exception ignored) {
                    fe.extraRawLines.add(bs);
                }
            } else {
                fe.extraRawLines.add(bs);
            }
        }
        syncActiveListItemToProps(fe);
    }

    private static void parsePatrolBody(FeatureEntry fe, List<String> bodyLines) {
        for (String bl : bodyLines) {
            String bs = bl.strip();
            if (bs.isEmpty() || bs.startsWith("#")) { fe.extraRawLines.add(bs); continue; }
            String noComment = stripInlineComment(bs);
            int colon = noComment.indexOf(':');
            if (colon <= 0) { fe.extraRawLines.add(bs); continue; }
            String k = noComment.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String v = noComment.substring(colon + 1).strip();
            switch (k) {
                case "world", "dimension" -> fe.props.put("world", unquote(v));
                case "mode", "loop" -> fe.props.put("mode", PatrolDefinition.normalizeMode(unquote(v)));
                case "speed" -> fe.props.put("speed", unquote(v));
                case "point", "waypoint", "wp", "pos" -> {
                    try {
                        List<Token> toks = Tokenizer.tokenize(v);
                        if (toks.size() >= 3) {
                            LinkedHashMap<String, String> row = new LinkedHashMap<>();
                            row.put("pos", toks.get(0).value().replace(",", "") + " "
                                    + toks.get(1).value().replace(",", "") + " "
                                    + toks.get(2).value().replace(",", ""));
                            String waitStr = "";
                            String lookStr = "";
                            int pi = 3;
                            while (pi < toks.size()) {
                                String kw = toks.get(pi).value().toLowerCase(Locale.ROOT);
                                if (kw.equals("wait") && pi + 1 < toks.size()) {
                                    String w1 = toks.get(pi + 1).value();
                                    if (pi + 2 < toks.size() && (toks.get(pi + 2).value().toLowerCase(Locale.ROOT).startsWith("sec")
                                            || toks.get(pi + 2).value().toLowerCase(Locale.ROOT).startsWith("tick"))) {
                                        waitStr = w1 + " " + toks.get(pi + 2).value();
                                        pi += 3;
                                    } else {
                                        waitStr = w1;
                                        pi += 2;
                                    }
                                } else if ((kw.equals("look") || kw.equals("facing")) && pi + 1 < toks.size()) {
                                    String y = toks.get(pi + 1).value();
                                    if (pi + 2 < toks.size() && toks.get(pi + 2).value().matches("-?\\d+(?:\\.\\d+)?")) {
                                        lookStr = y + " " + toks.get(pi + 2).value();
                                        pi += 3;
                                    } else {
                                        lookStr = y + " 0";
                                        pi += 2;
                                    }
                                } else {
                                    pi++;
                                }
                            }
                            row.put("wait", waitStr);
                            row.put("look", lookStr);
                            fe.listItems.add(row);
                        }
                    } catch (Exception ignored) {
                        fe.extraRawLines.add(bs);
                    }
                }
                default -> fe.extraRawLines.add(bs);
            }
        }
        syncActiveListItemToProps(fe);
    }

    private static List<String> splitCsvRespectingQuotes(String raw) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '"' && (i == 0 || raw.charAt(i - 1) != '\\')) { inQ = !inQ; sb.append(c); }
            else if (c == ',' && !inQ) { out.add(sb.toString()); sb.setLength(0); }
            else sb.append(c);
        }
        if (!sb.isEmpty()) out.add(sb.toString());
        return out;
    }

    private static void clampActiveListItem(@Nullable FeatureEntry fe) {
        if (fe == null || fe.listItems.isEmpty()) { activeListItemIdx = 0; return; }
        activeListItemIdx = Math.max(0, Math.min(activeListItemIdx, fe.listItems.size() - 1));
    }

    private static void syncActiveListItemToProps(@Nullable FeatureEntry fe) {
        if (fe == null) return;
        clampActiveListItem(fe);
        if (fe.kind == FeatureKind.LOOT) {
            Map<String, String> row = fe.listItems.isEmpty() ? Map.of() : fe.listItems.get(activeListItemIdx);
            fe.props.put("e_item", row.getOrDefault("item", ""));
            fe.props.put("e_count", row.getOrDefault("count", "1"));
            fe.props.put("e_weight", row.getOrDefault("weight", "10"));
            fe.props.put("e_chance", row.getOrDefault("chance", "1.0"));
            fe.props.put("e_name", row.getOrDefault("name", ""));
            fe.props.put("e_lore", row.getOrDefault("lore", ""));
        } else if (fe.kind == FeatureKind.PATROL) {
            Map<String, String> row = fe.listItems.isEmpty() ? Map.of() : fe.listItems.get(activeListItemIdx);
            fe.props.put("w_pos", row.getOrDefault("pos", ""));
            fe.props.put("w_wait", row.getOrDefault("wait", ""));
            fe.props.put("w_look", row.getOrDefault("look", ""));
        }
    }

    private static void syncPropWriteToListItem(@Nullable FeatureEntry fe, @Nullable String key, String val) {
        if (fe == null || key == null) return;
        if (fe.kind == FeatureKind.LOOT && key.startsWith("e_")) {
            if (fe.listItems.isEmpty()) {
                LinkedHashMap<String, String> def = new LinkedHashMap<>();
                def.put("item", "minecraft:emerald"); def.put("count", "1"); def.put("weight", "10"); def.put("chance", "1.0");
                fe.listItems.add(def);
                activeListItemIdx = 0;
            }
            clampActiveListItem(fe);
            fe.listItems.get(activeListItemIdx).put(key.substring(2), val);
        } else if (fe.kind == FeatureKind.PATROL && key.startsWith("w_")) {
            if (fe.listItems.isEmpty()) {
                LinkedHashMap<String, String> def = new LinkedHashMap<>();
                def.put("pos", "0 64 0"); def.put("wait", ""); def.put("look", "");
                fe.listItems.add(def);
                activeListItemIdx = 0;
            }
            clampActiveListItem(fe);
            fe.listItems.get(activeListItemIdx).put(key.substring(2), val);
        }
    }

    private static String canonicalDefineKey(FeatureKind kind, String rawKey) {
        return switch (kind) {
            case AI -> switch (rawKey) {
                case "vision" -> "vision_range";
                case "fov" -> "vision_fov";
                case "hearing" -> "hearing_range";
                case "targets" -> "target";
                case "ally_permission" -> "ignore_permission";
                case "mode" -> "behavior";
                case "speed" -> "patrol_speed";
                case "damage" -> "attack_damage";
                case "memory" -> "lose_time";
                case "search_time" -> "investigate_time";
                case "idle_animation" -> "idle_anim";
                case "walk_animation" -> "walk_anim";
                case "chase_animation" -> "chase_anim";
                case "attack_animation" -> "attack_anim";
                case "investigate_animation" -> "investigate_anim";
                case "flee_animation" -> "flee_anim";
                default -> rawKey;
            };
            case ENTITY -> switch (rawKey) {
                case "hp" -> "health";
                case "range" -> "attack_range";
                case "animations" -> "animation";
                case "idle" -> "idle_animation";
                case "walk" -> "walk_animation";
                case "attack" -> "attack_animation";
                case "death" -> "death_animation";
                case "spawn" -> "spawn_animation";
                case "egg" -> "spawn_egg";
                case "creative_tab" -> "tab";
                case "particles" -> "particle_bone";
                case "seat_y", "rider_y" -> "mount_y";
                case "vehicle" -> "vehicle_type";
                case "accel" -> "acceleration";
                case "brake" -> "braking";
                default -> rawKey;
            };
            case BLOCK -> switch (rawKey) {
                case "animated_hitbox", "dynamic_hitbox", "animate_hitbox" -> "hitbox_on_animate";
                case "light_block", "blocks_light", "block_skylight", "skylight_block", "opaque_light", "shade_light" -> "block_light";
                case "form", "type" -> "shape";
                case "geo_model" -> "model";
                case "animations" -> "animation";
                case "idle" -> "idle_animation";
                case "bounds", "shape_box" -> "hitbox";
                case "base_texture" -> "texture";
                case "creative_tab" -> "tab";
                case "signal", "redstone" -> "redstone_power";
                case "rows", "chest_rows" -> "inventory";
                case "chest_title" -> "inventory_title";
                case "rgb_light", "glow_color" -> "light_color";
                case "light_range" -> "light_radius";
                case "light_strength" -> "light_intensity";
                case "variants", "shapes" -> "forms";
                case "mimic", "chameleon" -> "dynamic";
                case "mimic_click" -> "dynamic_click";
                case "per_face", "multi_face", "all_faces", "mimic_faces" -> "dynamic_faces";
                case "split_faces", "half_faces", "face_split", "mimic_split" -> "dynamic_split";
                case "mimic_replace", "allow_retexture", "retexture", "overwrite_texture" -> "dynamic_replace";
                case "creative_rotate", "axis_rotate", "turnable", "allow_roll" -> "roll";
                default -> rawKey;
            };
            case ITEM -> switch (rawKey) {
                case "slot" -> "type";
                case "stack" -> "stack_size";
                case "armor" -> "defense";
                case "eat_ticks", "drink_ticks", "hold_duration" -> "use_duration";
                case "container", "remainder" -> "return_item";
                case "cooldown_ticks" -> "cooldown";
                case "potion_effects", "effect" -> "effects";
                case "geo_model" -> "model";
                case "animations" -> "animation";
                case "idle" -> "idle_animation";
                case "use_geo_animation" -> "hold_geo_animation";
                case "use_player_animation", "pa_animation" -> "hold_player_animation";
                case "creative_tab" -> "tab";
                case "rgb_light", "glow_color" -> "light_color";
                case "light_range" -> "light_radius";
                case "light_strength" -> "light_intensity";
                case "entity" -> "spawn_entity";
                default -> rawKey;
            };
            case PARTICLE -> switch (rawKey) {
                case "mode", "play" -> "play_mode";
                case "dur" -> "duration";
                case "pos_offset" -> "offset";
                case "local" -> "local_space";
                case "texture" -> "sprite";
                case "life" -> "lifetime";
                case "vel" -> "velocity";
                case "color" -> "color_start";
                case "alpha" -> "alpha_start";
                case "size" -> "size_start";
                case "attach_bone" -> "bone";
                default -> rawKey;
            };
            default -> rawKey;
        };
    }

    private static FeatureEntry parseWaypointLine(String raw, int lineIdx, String ctx) {
        String clean = stripInlineComment(raw.strip());
        List<Token> t;
        try {
            t = Tokenizer.tokenize(clean);
        } catch (Exception e) {
            return null;
        }
        if (t.size() < 4) return null;

        FeatureEntry fe = new FeatureEntry();
        fe.kind = FeatureKind.WAYPOINT;
        fe.headerKeyword = "set waypoint";
        fe.contextName = ctx;
        fe.startLine = lineIdx;
        fe.endLine = lineIdx + 1;
        fe.indent = leadingWhitespace(raw);
        fe.bodyIndent = fe.indent;
        initDefaults(fe);

        fe.id = t.get(2).value();
        fe.props.put("id", fe.id);

        Set<String> wpOpts = Set.of(
                "for", "to", "at", "text", "label", "named", "name", "line", "subtext", "lines",
                "icon", "icon_size", "icon-size", "size", "icon_color", "icon-color",
                "font", "font_size", "font-size", "text_size", "text-size",
                "scale", "text_scale", "text-scale", "line_spacing", "line-spacing", "spacing",
                "align", "shadow", "no_shadow", "no-shadow", "show_distance", "show-distance", "no_distance", "no-distance",
                "distance_text", "distance-text", "distance_format", "distance-format",
                "color", "bg", "background", "border", "radius", "pad", "padding",
                "offset", "text_offset", "text-offset",
                "max_distance", "max-distance", "distance", "min_distance", "min-distance",
                "fade_distance", "fade-distance", "fade", "near_fade", "near-fade", "approach_fade", "approach-fade",
                "distance_scale", "distance-scale",
                "anim", "animation", "text_anim", "text-anim",
                "anim_speed", "anim-speed", "text_anim_speed", "text-anim-speed",
                "anim_strength", "anim-strength", "anim_amp", "anim-amp", "anim_power",
                "text_anim_loop", "text-anim-loop", "no_text_anim_loop", "no-text-anim-loop",
                "beam", "beacon", "no_beam", "no-beam", "beam_color", "beam-color",
                "clamp_edge", "clamp-edge", "no_clamp", "no-clamp",
                "persistent", "save", "keep", "permanent", "keep_on_rejoin", "keep-on-rejoin", "with"
        );

        List<String> extraLines = new ArrayList<>();
        int idx = 3;
        while (idx < t.size()) {
            String w = t.get(idx).quoted() ? "" : t.get(idx).value().toLowerCase(Locale.ROOT);
            switch (w) {
                case "with" -> idx++;
                case "for", "to" -> {
                    int start = ++idx;
                    while (idx < t.size() && (t.get(idx).quoted() || !wpOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) idx++;
                    fe.props.put("for", joinTokens(t, start, idx));
                }
                case "at" -> {
                    int start = ++idx;
                    while (idx < t.size() && (t.get(idx).quoted() || !wpOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) idx++;
                    fe.props.put("at", joinTokens(t, start, idx));
                }
                case "text", "label", "named", "name" -> { if (idx + 1 < t.size()) fe.props.put("text", t.get(idx + 1).value()); idx += 2; }
                case "line", "subtext" -> { if (idx + 1 < t.size()) extraLines.add(t.get(idx + 1).value()); idx += 2; }
                case "lines" -> {
                    idx++;
                    while (idx < t.size() && (t.get(idx).quoted() || !wpOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
                        extraLines.add(t.get(idx).value()); idx++;
                    }
                }
                case "icon" -> { if (idx + 1 < t.size()) fe.props.put("icon", t.get(idx + 1).value()); idx += 2; }
                case "icon_size", "icon-size", "size" -> { if (idx + 1 < t.size()) fe.props.put("icon_size", t.get(idx + 1).value()); idx += 2; }
                case "icon_color", "icon-color" -> { if (idx + 1 < t.size()) fe.props.put("icon_color", t.get(idx + 1).value()); idx += 2; }
                case "font" -> { if (idx + 1 < t.size()) fe.props.put("font", t.get(idx + 1).value()); idx += 2; }
                case "font_size", "font-size", "text_size", "text-size" -> { if (idx + 1 < t.size()) fe.props.put("font_size", t.get(idx + 1).value()); idx += 2; }
                case "scale", "text_scale", "text-scale" -> { if (idx + 1 < t.size()) fe.props.put("scale", t.get(idx + 1).value()); idx += 2; }
                case "line_spacing", "line-spacing", "spacing" -> { if (idx + 1 < t.size()) fe.props.put("line_spacing", t.get(idx + 1).value()); idx += 2; }
                case "align" -> { if (idx + 1 < t.size()) fe.props.put("align", t.get(idx + 1).value().toLowerCase(Locale.ROOT)); idx += 2; }
                case "shadow" -> { fe.props.put("shadow", "true"); idx++; }
                case "no_shadow", "no-shadow" -> { fe.props.put("shadow", "false"); idx++; }
                case "show_distance", "show-distance" -> { fe.props.put("show_distance", "true"); idx++; }
                case "no_distance", "no-distance" -> { fe.props.put("show_distance", "false"); idx++; }
                case "distance_text", "distance-text", "distance_format", "distance-format" -> {
                    if (idx + 1 < t.size()) {
                        fe.props.put("distance_text", t.get(idx + 1).value());
                        fe.props.put("show_distance", "true");
                    }
                    idx += 2;
                }
                case "color" -> { if (idx + 1 < t.size()) fe.props.put("color", t.get(idx + 1).value()); idx += 2; }
                case "bg", "background" -> { if (idx + 1 < t.size()) fe.props.put("bg", t.get(idx + 1).value()); idx += 2; }
                case "border" -> { if (idx + 1 < t.size()) fe.props.put("border", t.get(idx + 1).value()); idx += 2; }
                case "radius" -> { if (idx + 1 < t.size()) fe.props.put("radius", t.get(idx + 1).value()); idx += 2; }
                case "pad", "padding" -> { if (idx + 1 < t.size()) fe.props.put("pad", t.get(idx + 1).value()); idx += 2; }
                case "offset", "text_offset", "text-offset" -> {
                    if (idx + 2 < t.size() && !t.get(idx + 2).quoted() && t.get(idx + 2).value().matches("-?\\d+(?:\\.\\d+)?")) {
                        fe.props.put("offset", t.get(idx + 1).value() + " " + t.get(idx + 2).value()); idx += 3;
                    } else if (idx + 1 < t.size()) {
                        fe.props.put("offset", "0 " + t.get(idx + 1).value()); idx += 2;
                    } else idx++;
                }
                case "max_distance", "max-distance", "distance" -> { if (idx + 1 < t.size()) fe.props.put("max_distance", t.get(idx + 1).value()); idx += 2; }
                case "min_distance", "min-distance" -> { if (idx + 1 < t.size()) fe.props.put("min_distance", t.get(idx + 1).value()); idx += 2; }
                case "fade_distance", "fade-distance", "fade" -> { if (idx + 1 < t.size()) fe.props.put("fade_distance", t.get(idx + 1).value()); idx += 2; }
                case "near_fade", "near-fade", "approach_fade", "approach-fade" -> { if (idx + 1 < t.size()) fe.props.put("near_fade", t.get(idx + 1).value()); idx += 2; }
                case "distance_scale", "distance-scale" -> { fe.props.put("distance_scale", "true"); idx++; }
                case "anim", "animation" -> {
                    if (idx + 1 < t.size()) {
                        String av = t.get(idx + 1).value().toLowerCase(Locale.ROOT);
                        if ("neon".equals(av)) av = "neon_border";
                        else if ("alert".equals(av) || "jitter".equals(av)) av = "shake";
                        else if ("shine".equals(av) || "glint".equals(av)) av = "shimmer";
                        else if ("holo".equals(av) || "scan".equals(av)) av = "scanline";
                        fe.props.put("anim", av);
                    }
                    idx += 2;
                }
                case "text_anim", "text-anim" -> { if (idx + 1 < t.size()) fe.props.put("text_anim", t.get(idx + 1).value().toLowerCase(Locale.ROOT)); idx += 2; }
                case "anim_speed", "anim-speed", "text_anim_speed", "text-anim-speed" -> { if (idx + 1 < t.size()) fe.props.put("anim_speed", t.get(idx + 1).value()); idx += 2; }
                case "anim_strength", "anim-strength", "anim_amp", "anim-amp", "anim_power" -> { if (idx + 1 < t.size()) fe.props.put("anim_strength", t.get(idx + 1).value()); idx += 2; }
                case "text_anim_loop", "text-anim-loop" -> { fe.props.put("text_anim_loop", "true"); idx++; }
                case "no_text_anim_loop", "no-text-anim-loop" -> { fe.props.put("text_anim_loop", "false"); idx++; }
                case "beam", "beacon" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && ("true".equalsIgnoreCase(t.get(idx + 1).value()) || "false".equalsIgnoreCase(t.get(idx + 1).value()))) {
                        fe.props.put("beam", t.get(idx + 1).value().toLowerCase(Locale.ROOT)); idx += 2;
                    } else {
                        fe.props.put("beam", "true"); idx++;
                    }
                }
                case "no_beam", "no-beam" -> { fe.props.put("beam", "false"); idx++; }
                case "beam_color", "beam-color" -> {
                    if (idx + 1 < t.size()) {
                        fe.props.put("beam_color", t.get(idx + 1).value());
                        fe.props.put("beam", "true");
                    }
                    idx += 2;
                }
                case "clamp_edge", "clamp-edge" -> { fe.props.put("clamp_edge", "true"); idx++; }
                case "no_clamp", "no-clamp" -> { fe.props.put("clamp_edge", "false"); idx++; }
                case "persistent", "save", "keep", "permanent", "keep_on_rejoin", "keep-on-rejoin" -> { fe.props.put("persistent", "true"); idx++; }
                default -> idx++;
            }
        }
        if (!extraLines.isEmpty()) fe.props.put("lines", String.join(" | ", extraLines));
        return fe;
    }

    private static FeatureEntry parseNpcLine(String raw, int lineIdx, String ctx) {
        String clean = stripInlineComment(raw.strip());
        List<Token> t;
        try {
            t = Tokenizer.tokenize(clean);
        } catch (Exception e) {
            return null;
        }
        if (t.size() < 4) return null;

        FeatureEntry fe = new FeatureEntry();
        fe.kind = FeatureKind.NPC;
        fe.headerKeyword = "spawn npc";
        fe.contextName = ctx;
        fe.startLine = lineIdx;
        fe.endLine = lineIdx + 1;
        fe.indent = leadingWhitespace(raw);
        fe.bodyIndent = fe.indent;
        initDefaults(fe);

        fe.id = t.get(2).value();
        fe.props.put("id", fe.id);

        Set<String> npcOpts = Set.of(
                "named", "name", "skin", "slim", "alex", "wide", "steve", "auto", "model",
                "look", "vulnerable", "sneak", "sneaking", "translucent", "glow", "cape", "cloak",
                "layer", "layers", "fps", "with", "facing"
        );

        int idx = 3;
        if (idx < t.size() && !t.get(idx).quoted() && t.get(idx).value().equalsIgnoreCase("at")) idx++;
        int posStart = idx;
        while (idx < t.size() && (t.get(idx).quoted() || !npcOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) idx++;
        if (idx > posStart) fe.props.put("at", joinTokens(t, posStart, idx));

        while (idx < t.size()) {
            String w = t.get(idx).quoted() ? "" : t.get(idx).value().toLowerCase(Locale.ROOT);
            if ("with".equals(w)) { idx++; continue; }
            switch (w) {
                case "facing" -> {
                    int fs = ++idx;
                    while (idx < t.size() && (t.get(idx).quoted() || !npcOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) idx++;
                    fe.props.put("facing", joinTokens(t, fs, idx));
                    fe.props.put("look", "false");
                }
                case "named", "name" -> { if (idx + 1 < t.size()) fe.props.put("named", t.get(idx + 1).value()); idx += 2; }
                case "skin" -> { if (idx + 1 < t.size()) fe.props.put("skin", t.get(idx + 1).value()); idx += 2; }
                case "model" -> {
                    if (idx + 1 < t.size()) {
                        String m = t.get(idx + 1).value().toLowerCase(Locale.ROOT);
                        if ("alex".equals(m)) m = "slim";
                        if ("steve".equals(m)) m = "wide";
                        fe.props.put("model", m);
                    }
                    idx += 2;
                }
                case "slim", "alex" -> { fe.props.put("model", "slim"); idx++; }
                case "wide", "steve" -> { fe.props.put("model", "wide"); idx++; }
                case "auto" -> { fe.props.put("model", "auto"); idx++; }
                case "glow" -> { if (idx + 1 < t.size()) fe.props.put("glow", t.get(idx + 1).value()); idx += 2; }
                case "cape", "cloak" -> { if (idx + 1 < t.size()) fe.props.put("cape", t.get(idx + 1).value()); idx += 2; }
                case "layer", "layers" -> { if (idx + 1 < t.size()) fe.props.put("layer", t.get(idx + 1).value()); idx += 2; }
                case "fps" -> { if (idx + 1 < t.size()) fe.props.put("fps", t.get(idx + 1).value()); idx += 2; }
                case "look", "vulnerable", "sneak", "sneaking", "translucent" -> {
                    String canon = "sneaking".equals(w) ? "sneak" : w;
                    idx++;
                    if (idx < t.size() && !t.get(idx).quoted()
                            && ("true".equalsIgnoreCase(t.get(idx).value()) || "false".equalsIgnoreCase(t.get(idx).value()))) {
                        fe.props.put(canon, t.get(idx).value().toLowerCase(Locale.ROOT)); idx++;
                    } else {
                        fe.props.put(canon, "true");
                    }
                }
                default -> idx++;
            }
        }
        return fe;
    }

    private static boolean isPropBoneWord(String w) {
        if (w == null || w.isEmpty()) return false;
        return switch (w.toLowerCase(Locale.ROOT).replace("-", "_")) {
            case "all", "rig", "rigged", "armor", "full", "body_rig", "limbs",
                    "head", "helmet", "hat",
                    "body", "torso", "chest", "back", "spine",
                    "right_arm", "rightarm", "rarm", "r_arm", "arm_r", "right_hand", "mainhand",
                    "left_arm", "leftarm", "larm", "l_arm", "arm_l", "left_hand", "offhand",
                    "right_leg", "rightleg", "rleg", "r_leg", "leg_r", "right_foot", "right_boot",
                    "left_leg", "leftleg", "lleg", "l_leg", "leg_l", "left_foot", "left_boot" -> true;
            default -> false;
        };
    }

    private static FeatureEntry parseAttachPropLine(String raw, int lineIdx, String ctx) {
        String clean = stripInlineComment(raw.strip());
        List<Token> t;
        try {
            t = Tokenizer.tokenize(clean);
        } catch (Exception e) {
            return null;
        }
        if (t.size() < 5) return null;

        FeatureEntry fe = new FeatureEntry();
        fe.kind = FeatureKind.PROP;
        fe.headerKeyword = "attach prop";
        fe.contextName = ctx;
        fe.startLine = lineIdx;
        fe.endLine = lineIdx + 1;
        fe.indent = leadingWhitespace(raw);
        fe.bodyIndent = fe.indent;
        initDefaults(fe);

        fe.id = t.get(2).value();
        fe.props.put("id", fe.id);

        int idx = 3;
        boolean itemMode = false;
        if (idx < t.size() && !t.get(idx).quoted()) {
            String mk = t.get(idx).value().toLowerCase(Locale.ROOT);
            if ("item".equals(mk)) {
                itemMode = true;
                idx++;
            } else if ("model".equals(mk)) {
                idx++;
            }
        }
        fe.props.put("mode", itemMode ? "item" : "model");
        if (idx < t.size()) {
            String mainVal = t.get(idx).value();
            fe.props.put(itemMode ? "item" : "model", mainVal);
            idx++;
        }

        Set<String> propOpts = Set.of(
                "texture", "tex", "anim_file", "animation_file", "anim_path", "animations",
                "animation", "anim", "clip", "anim_speed", "speed", "anim_mode", "play_mode",
                "loop", "once", "hold", "auto", "glow", "emissive", "fullbright",
                "glow_texture", "glowmask", "glow_tex", "color", "tint",
                "bones", "bone_filter", "parts", "slice",
                "rigged", "auto_rig", "autorig", "map", "rig_map", "rig",
                "to", "offset", "rotation", "rot", "scale"
        );
        boolean boneExplicit = false;
        while (idx < t.size()) {
            String w = t.get(idx).quoted() ? "" : t.get(idx).value().toLowerCase(Locale.ROOT);
            switch (w) {
                case "texture", "tex" -> { if (idx + 1 < t.size()) fe.props.put("texture", t.get(idx + 1).value()); idx += 2; }
                case "anim_file", "animation_file", "anim_path", "animations" -> { if (idx + 1 < t.size()) fe.props.put("anim_file", t.get(idx + 1).value()); idx += 2; }
                case "animation", "anim", "clip" -> { if (idx + 1 < t.size()) fe.props.put("animation", t.get(idx + 1).value()); idx += 2; }
                case "anim_speed", "speed" -> { if (idx + 1 < t.size()) fe.props.put("anim_speed", t.get(idx + 1).value()); idx += 2; }
                case "anim_mode", "play_mode" -> { if (idx + 1 < t.size()) fe.props.put("anim_mode", PropManager.normalizeAnimMode(t.get(idx + 1).value())); idx += 2; }
                case "loop", "once", "hold", "auto" -> { fe.props.put("anim_mode", PropManager.normalizeAnimMode(w)); idx++; }
                case "glow", "emissive", "fullbright" -> {
                    idx++;
                    if (idx < t.size() && !t.get(idx).quoted() && ("true".equalsIgnoreCase(t.get(idx).value()) || "false".equalsIgnoreCase(t.get(idx).value()))) {
                        fe.props.put("glow", t.get(idx).value().toLowerCase(Locale.ROOT));
                        idx++;
                    } else {
                        fe.props.put("glow", "true");
                    }
                }
                case "glow_texture", "glowmask", "glow_tex" -> { if (idx + 1 < t.size()) fe.props.put("glow_texture", t.get(idx + 1).value()); idx += 2; }
                case "color", "tint" -> { if (idx + 1 < t.size()) fe.props.put("color", t.get(idx + 1).value()); idx += 2; }
                case "bones", "bone_filter", "parts", "slice" -> { if (idx + 1 < t.size()) fe.props.put("bones", t.get(idx + 1).value()); idx += 2; }
                case "rigged", "auto_rig", "autorig" -> {
                    fe.props.put("bone", PropManager.BONE_ALL);
                    boneExplicit = true;
                    idx++;
                }
                case "map", "rig_map", "rig" -> {
                    if (idx + 1 < t.size()) fe.props.put("map", t.get(idx + 1).value());
                    if (!boneExplicit) {
                        fe.props.put("bone", PropManager.BONE_ALL);
                        boneExplicit = true;
                    }
                    idx += 2;
                }
                case "to" -> {
                    idx++;
                    if (idx < t.size() && !t.get(idx).quoted() && isPropBoneWord(t.get(idx).value())) {
                        fe.props.put("bone", PropManager.normalizeBone(t.get(idx).value()));
                        boneExplicit = true;
                        idx++;
                        if (idx < t.size() && !t.get(idx).quoted() && "of".equalsIgnoreCase(t.get(idx).value())) {
                            idx++;
                            int start = idx;
                            while (idx < t.size() && (t.get(idx).quoted() || !propOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
                                idx++;
                            }
                            if (idx > start) fe.props.put("target", joinTokens(t, start, idx));
                        }
                    } else {
                        int start = idx;
                        while (idx < t.size() && (t.get(idx).quoted() || !propOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
                            idx++;
                        }
                        if (idx > start) fe.props.put("target", joinTokens(t, start, idx));
                    }
                }
                case "offset" -> {
                    if (idx + 3 < t.size()) {
                        fe.props.put("offset", t.get(idx + 1).value() + " " + t.get(idx + 2).value() + " " + t.get(idx + 3).value());
                        idx += 4;
                    } else idx++;
                }
                case "rotation", "rot" -> {
                    if (idx + 3 < t.size()) {
                        fe.props.put("rotation", t.get(idx + 1).value() + " " + t.get(idx + 2).value() + " " + t.get(idx + 3).value());
                        idx += 4;
                    } else idx++;
                }
                case "scale" -> { if (idx + 1 < t.size()) fe.props.put("scale", t.get(idx + 1).value()); idx += 2; }
                default -> idx++;
            }
        }
        return fe;
    }

    // =========================================================================
    // 3. СЕРИАЛИЗАЦИЯ И СОЗДАНИЕ НОВЫХ ФИЧ (HEADLESS-SAFE)
    // =========================================================================

    /**
     * Создаёт чистый встроенный регион {@code __global__} (настройки всего мира по умолчанию):
     * все флаги и эффекты не тронуты ({@code inherit} / пусто) и не записываются в скрипт до нажатия «В скрипт».
     */
    public static FeatureEntry createDefaultGlobalRegion(boolean usesSpaces) {
        FeatureEntry fe = new FeatureEntry();
        fe.kind = FeatureKind.REGION;
        fe.headerKeyword = "define region";
        fe.id = RegionDefinition.GLOBAL_ID;
        fe.startLine = -1;
        fe.endLine = -1;
        fe.indent = "";
        fe.bodyIndent = usesSpaces ? "    " : "\t";
        fe.contextName = tr("мир · по умолч.", "world · default");
        fe.props.put("id", RegionDefinition.GLOBAL_ID);
        fe.props.put("name", "");
        fe.props.put("world", "any");
        fe.props.put("shape", RegionDefinition.GLOBAL);
        fe.props.put("priority", "-1000");
        fe.props.put("color", "");
        for (String fk : RegionDefinition.ALL_FLAGS) {
            fe.props.put(fk, "inherit");
        }
        fe.props.put("weather", "inherit");
        fe.props.put("transition_time", "1.5");
        return fe;
    }

    public static FeatureEntry createDefaultNonUi(FeatureKind kind, int seqNum, boolean usesSpaces) {
        FeatureEntry fe = new FeatureEntry();
        fe.kind = kind;
        String ind = usesSpaces ? "    " : "\t";
        fe.startLine = -1;
        fe.endLine = -1;
        initDefaults(fe);
        switch (kind) {
            case WAYPOINT -> {
                fe.headerKeyword = "set waypoint";
                fe.id = "marker_" + seqNum;
                fe.indent = ind; fe.bodyIndent = ind;
                fe.contextName = "command /wp_" + seqNum;
                fe.props.put("id", fe.id);
                fe.props.put("for", "player");
                fe.props.put("at", "location of player ~~ vector(0, 1.5, 0)");
                fe.props.put("text", "&eМетка #" + seqNum);
                fe.props.put("icon", "compass");
                fe.props.put("color", "#FFD166");
                fe.props.put("clamp_edge", "true");
            }
            case NPC -> {
                fe.headerKeyword = "spawn npc";
                fe.id = "npc_" + seqNum;
                fe.indent = ind; fe.bodyIndent = ind;
                fe.contextName = "command /npc_" + seqNum;
                fe.props.put("id", fe.id);
                fe.props.put("named", "&6NPC #" + seqNum);
                fe.props.put("at", "in front of player distance 2");
                fe.props.put("model", "auto");
                fe.props.put("look", "true");
            }
            case ENTITY -> {
                fe.headerKeyword = "define entity";
                fe.id = "custom_mob_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("name", "&cGeo Моб #" + seqNum);
                fe.props.put("ai", "hostile");
                fe.props.put("health", "30");
                fe.props.put("speed", "0.26");
                fe.props.put("damage", "5");
                fe.props.put("width", "0.8");
                fe.props.put("height", "1.9");
                fe.props.put("scale", "1.0");
                fe.props.put("idle_animation", "idle");
                fe.props.put("walk_animation", "walk");
                fe.props.put("attack_animation", "attack");
                fe.props.put("death_animation", "death");
                fe.props.put("spawn_egg", "#1E293B #38BDF8");
            }
            case BLOCK -> {
                fe.headerKeyword = "define block";
                fe.id = "custom_block_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("name", "&bБлок #" + seqNum);
                fe.props.put("shape", "cube");
                fe.props.put("facing", "horizontal");
                fe.props.put("render", "solid");
                fe.props.put("hardness", "2.0");
                fe.props.put("sound", "stone");
            }
            case ITEM -> {
                fe.headerKeyword = "define item";
                fe.id = "custom_item_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("name", "&eПредмет #" + seqNum);
                fe.props.put("type", "item");
                fe.props.put("rarity", "uncommon");
                fe.props.put("stack_size", "64");
            }
            case REGION -> {
                fe.headerKeyword = "define region";
                fe.id = "region_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("name", "&bРегион #" + seqNum);
                fe.props.put("world", "minecraft:overworld");
                fe.props.put("shape", "cuboid");
                fe.props.put("pos1", "-10 60 -10");
                fe.props.put("pos2", "10 85 10");
                fe.props.put("priority", "10");
                fe.props.put("color", "#38BDF8");
                fe.props.put("pvp", "false");
                fe.props.put("break", "false");
                fe.props.put("place", "false");
                fe.props.put("greeting", "&aВы вошли в &bРегион #" + seqNum);
                fe.props.put("farewell", "&7Вы покинули регион");
            }
            case PATROL -> {
                fe.headerKeyword = "define patrol";
                fe.id = "patrol_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("mode", "loop");
                fe.props.put("speed", "0.9");
                Minecraft mc = Minecraft.getInstance();
                double bx = 0.5, by = 64.0, bz = 0.5;
                if (mc != null && mc.player != null && mc.level != null) {
                    bx = Math.floor(mc.player.getX()) + 0.5;
                    by = Math.floor(mc.player.getY());
                    bz = Math.floor(mc.player.getZ()) + 0.5;
                    fe.props.put("world", mc.level.dimension().location().toString());
                } else {
                    fe.props.put("world", "minecraft:overworld");
                }
                LinkedHashMap<String, String> p1 = new LinkedHashMap<>();
                p1.put("pos", trimNum((float) bx) + " " + trimNum((float) by) + " " + trimNum((float) bz));
                p1.put("wait", "3s"); p1.put("look", "0 0");
                LinkedHashMap<String, String> p2 = new LinkedHashMap<>();
                p2.put("pos", trimNum((float) (bx + 8)) + " " + trimNum((float) by) + " " + trimNum((float) bz));
                p2.put("wait", ""); p2.put("look", "");
                LinkedHashMap<String, String> p3 = new LinkedHashMap<>();
                p3.put("pos", trimNum((float) (bx + 8)) + " " + trimNum((float) by) + " " + trimNum((float) (bz + 8)));
                p3.put("wait", "2s"); p3.put("look", "");
                fe.listItems.add(p1);
                fe.listItems.add(p2);
                fe.listItems.add(p3);
                syncActiveListItemToProps(fe);
            }
            case AI -> {
                fe.headerKeyword = "define ai";
                fe.id = "ai_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                initDefaults(fe);
                fe.props.put("id", fe.id);
            }
            case RECIPE -> {
                fe.headerKeyword = "define recipe";
                fe.id = "custom_recipe_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("type", "shaped");
                fe.props.put("result", "minecraft:emerald");
                fe.props.put("count", "1");
                fe.props.put("slot_1", "minecraft:iron_ingot");
                fe.props.put("slot_3", "minecraft:iron_ingot");
                fe.props.put("slot_4", "minecraft:diamond");
                fe.props.put("slot_5", "minecraft:iron_ingot");
                fe.props.put("slot_7", "minecraft:iron_ingot");
            }
            case LOOT -> {
                fe.headerKeyword = "define loot";
                fe.id = "loot_crate_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("rolls", "2..3");
                fe.props.put("bonus_rolls", "0");
                LinkedHashMap<String, String> r1 = new LinkedHashMap<>();
                r1.put("item", "minecraft:iron_ingot"); r1.put("count", "2..6"); r1.put("weight", "40"); r1.put("chance", "1.0");
                r1.put("name", ""); r1.put("lore", "");
                LinkedHashMap<String, String> r2 = new LinkedHashMap<>();
                r2.put("item", "minecraft:diamond"); r2.put("count", "1..2"); r2.put("weight", "10"); r2.put("chance", "0.5");
                r2.put("name", "&bРедкий алмаз"); r2.put("lore", "&7Трофей снабжения");
                fe.listItems.add(r1);
                fe.listItems.add(r2);
                syncActiveListItemToProps(fe);
            }
            case ATTRIBUTE -> {
                fe.headerKeyword = "define attribute";
                fe.id = "attribute_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                initDefaults(fe);
                fe.props.put("id", fe.id);
            }
            case PARTICLE -> {
                fe.headerKeyword = "define particle";
                fe.id = "fx_" + seqNum;
                fe.indent = ""; fe.bodyIndent = ind;
                fe.contextName = "define";
                initDefaults(fe);
                fe.props.put("id", fe.id);
            }
            case PROP -> {
                fe.headerKeyword = "attach prop";
                fe.id = "prop_" + seqNum;
                fe.indent = ind; fe.bodyIndent = ind;
                fe.contextName = "command /prop_" + seqNum;
                initDefaults(fe);
                fe.props.put("id", fe.id);
                fe.props.put("target", "player");
                fe.props.put("mode", "item");
                fe.props.put("item", "minecraft:diamond_sword");
                fe.props.put("bone", "body");
            }
            case SCHEMATIC -> {
                fe.headerKeyword = "paste schematic";
                fe.id = "build_" + seqNum;
                fe.indent = ind; fe.bodyIndent = ind;
                fe.contextName = "command /schem_" + seqNum;
                initDefaults(fe);
                fe.props.put("id", fe.id);
                fe.props.put("action", "paste");
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.player != null) {
                    int px = mc.player.getBlockX(), py = mc.player.getBlockY(), pz = mc.player.getBlockZ();
                    fe.props.put("pos1", px + " " + py + " " + pz);
                    fe.props.put("pos2", (px + 8) + " " + (py + 8) + " " + (pz + 8));
                    fe.props.put("at", "player");
                }
            }
            default -> {
            }
        }
        return fe;
    }

    private static FeatureEntry createServerSchematicEntry(SchematicWorldEngine.SchematicSummary sum, boolean usesSpaces) {
        FeatureEntry fe = new FeatureEntry();
        fe.kind = FeatureKind.SCHEMATIC;
        fe.headerKeyword = "paste schematic";
        fe.id = sum.name();
        fe.startLine = -1;
        fe.endLine = -1;
        fe.indent = usesSpaces ? "    " : "\t";
        fe.bodyIndent = fe.indent;
        fe.contextName = "server .nbt";
        initDefaults(fe);
        fe.props.put("id", sum.name());
        fe.props.put("action", "paste");
        fe.props.put("at", "player");
        fe.props.put("rotate", "0");
        fe.props.put("mirror", "none");
        fe.props.put("ignore_air", "true");
        return fe;
    }

    @Nullable
    private static FeatureEntry parseSchematicLine(String raw, int lineIdx, String ctx) {
        List<Token> toks;
        try {
            toks = Tokenizer.tokenize(raw.strip());
        } catch (Exception e) {
            return null;
        }
        if (toks.size() < 4) return null;
        String head = toks.get(0).value().toLowerCase(Locale.ROOT);
        if (!"schematic".equalsIgnoreCase(toks.get(1).value())) return null;
        boolean isSave = "save".equals(head);

        FeatureEntry fe = new FeatureEntry();
        fe.kind = FeatureKind.SCHEMATIC;
        fe.headerKeyword = isSave ? "save schematic" : "paste schematic";
        fe.startLine = lineIdx;
        fe.endLine = lineIdx + 1;
        fe.indent = leadingWhitespace(raw);
        fe.bodyIndent = fe.indent;
        fe.contextName = ctx == null ? "" : ctx;
        initDefaults(fe);
        fe.props.put("action", isSave ? "save" : "paste");
        fe.props.put("ignore_air", "false");

        fe.id = unquote(toks.get(2).value());
        fe.props.put("id", fe.id);

        int idx = 3;
        if (isSave) {
            Set<String> stop = Set.of("from", "to", "origin", "anchor", "in", "world");
            while (idx < toks.size()) {
                String kw = toks.get(idx).value().toLowerCase(Locale.ROOT);
                if ("from".equals(kw)) {
                    int next = collectClauseEnd(toks, idx + 1, stop);
                    fe.props.put("pos1", joinTokens(toks, idx + 1, next));
                    idx = next;
                } else if ("to".equals(kw)) {
                    int next = collectClauseEnd(toks, idx + 1, stop);
                    fe.props.put("pos2", joinTokens(toks, idx + 1, next));
                    idx = next;
                } else if ("origin".equals(kw) || "anchor".equals(kw)) {
                    int next = collectClauseEnd(toks, idx + 1, stop);
                    fe.props.put("origin", joinTokens(toks, idx + 1, next));
                    idx = next;
                } else if ("in".equals(kw) && idx + 1 < toks.size()) {
                    idx++;
                    if (idx < toks.size() && "world".equalsIgnoreCase(toks.get(idx).value())) idx++;
                    if (idx < toks.size()) {
                        fe.props.put("world", unquote(toks.get(idx).value()));
                        idx++;
                    }
                } else if ("world".equals(kw) && idx + 1 < toks.size()) {
                    fe.props.put("world", unquote(toks.get(idx + 1).value()));
                    idx += 2;
                } else {
                    idx++;
                }
            }
        } else {
            Set<String> stop = Set.of("at", "rotate", "rotation", "mirror", "ignore_air", "ignore-air", "no_air", "no-air", "in", "world");
            while (idx < toks.size()) {
                String kw = toks.get(idx).value().toLowerCase(Locale.ROOT);
                if ("at".equals(kw)) {
                    int next = collectClauseEnd(toks, idx + 1, stop);
                    fe.props.put("at", joinTokens(toks, idx + 1, next));
                    idx = next;
                } else if (("rotate".equals(kw) || "rotation".equals(kw)) && idx + 1 < toks.size()) {
                    fe.props.put("rotate", toks.get(idx + 1).value());
                    idx += 2;
                } else if ("mirror".equals(kw) && idx + 1 < toks.size()) {
                    fe.props.put("mirror", toks.get(idx + 1).value().toLowerCase(Locale.ROOT));
                    idx += 2;
                } else if ("ignore_air".equals(kw) || "ignore-air".equals(kw) || "no_air".equals(kw) || "no-air".equals(kw)) {
                    fe.props.put("ignore_air", "true");
                    idx++;
                } else if ("in".equals(kw) && idx + 1 < toks.size()) {
                    idx++;
                    if (idx < toks.size() && "world".equalsIgnoreCase(toks.get(idx).value())) idx++;
                    if (idx < toks.size()) {
                        fe.props.put("world", unquote(toks.get(idx).value()));
                        idx++;
                    }
                } else if ("world".equals(kw) && idx + 1 < toks.size()) {
                    fe.props.put("world", unquote(toks.get(idx + 1).value()));
                    idx += 2;
                } else {
                    idx++;
                }
            }
        }
        return fe;
    }

    private static int collectClauseEnd(List<Token> toks, int start, Set<String> stopWords) {
        int i = start;
        while (i < toks.size()) {
            String w = toks.get(i).value().toLowerCase(Locale.ROOT);
            if (stopWords.contains(w)) break;
            i++;
        }
        return i;
    }

    private static List<String> serializeSchematic(FeatureEntry fe) {
        String ind = (fe.indent == null || fe.indent.isEmpty()) ? "\t" : fe.indent;
        String name = trimOrEmpty(fe.props.getOrDefault("id", fe.id));
        if (name.isEmpty()) name = "my_build";
        String action = trimOrEmpty(fe.props.getOrDefault("action", "paste")).toLowerCase(Locale.ROOT);
        String world = trimOrEmpty(fe.props.get("world"));
        StringBuilder sb = new StringBuilder(ind);
        if ("save".equals(action)) {
            String p1 = trimOrEmpty(fe.props.get("pos1"));
            String p2 = trimOrEmpty(fe.props.get("pos2"));
            if (p1.isEmpty()) p1 = "0 64 0";
            if (p2.isEmpty()) p2 = "8 72 8";
            sb.append("save schematic ").append(quote(name))
                    .append(" from ").append(p1)
                    .append(" to ").append(p2);
            String origin = trimOrEmpty(fe.props.get("origin"));
            if (!origin.isEmpty() && !"min".equalsIgnoreCase(origin) && !"auto".equalsIgnoreCase(origin)) {
                sb.append(" origin ").append(origin);
            }
            if (!world.isEmpty() && !"current".equalsIgnoreCase(world) && !"any".equalsIgnoreCase(world)) {
                sb.append(" in world ").append(quote(world));
            }
        } else {
            String at = trimOrEmpty(fe.props.get("at"));
            if (at.isEmpty()) at = "player";
            sb.append("paste schematic ").append(quote(name)).append(" at ").append(at);
            int rot = parseIntSafe(fe.props.get("rotate"), 0);
            rot = (((rot % 360) + 360) % 360);
            if (rot != 0) {
                sb.append(" rotate ").append(rot);
            }
            String mir = trimOrEmpty(fe.props.get("mirror")).toLowerCase(Locale.ROOT);
            if ("x".equals(mir) || "z".equals(mir)) {
                sb.append(" mirror ").append(mir);
            }
            if ("true".equalsIgnoreCase(fe.props.get("ignore_air"))) {
                sb.append(" ignore_air");
            }
            if (!world.isEmpty() && !"current".equalsIgnoreCase(world) && !"any".equalsIgnoreCase(world)) {
                sb.append(" in world ").append(quote(world));
            }
        }
        return List.of(sb.toString());
    }

    public static List<String> serializeFeature(FeatureEntry fe) {
        if (fe == null || fe.kind == null) return List.of();
        return switch (fe.kind) {
            case WAYPOINT -> List.of(serializeWaypoint(fe));
            case NPC -> List.of(serializeNpc(fe));
            case REGION -> serializeRegion(fe);
            case PATROL -> serializePatrol(fe);
            case AI -> serializeAi(fe);
            case SCHEMATIC -> serializeSchematic(fe);
            case RECIPE -> serializeRecipe(fe);
            case LOOT -> serializeLoot(fe);
            case PARTICLE -> serializeParticle(fe);
            case PROP -> serializeProp(fe);
            case ENTITY, BLOCK, ITEM, ATTRIBUTE -> serializeDefineBlock(fe);
            default -> List.of();
        };
    }

    private static List<String> serializePatrol(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), "patrol_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;
        lines.add(ind + "define patrol " + quote(id) + ":");
        String world = trimOrEmpty(fe.props.get("world"));
        if (!world.isEmpty()) lines.add(bInd + "world: " + quote(world));
        String mode = PatrolDefinition.normalizeMode(fe.props.getOrDefault("mode", "loop"));
        lines.add(bInd + "mode: " + mode);
        String speed = trimOrEmpty(fe.props.get("speed"));
        if (!speed.isEmpty() && !"0.9".equals(speed)) lines.add(bInd + "speed: " + speed);
        for (Map<String, String> row : fe.listItems) {
            String pos = trimOrEmpty(row.get("pos"));
            if (pos.isEmpty()) continue;
            StringBuilder sb = new StringBuilder();
            sb.append(bInd).append("point: ").append(pos);
            String wait = trimOrEmpty(row.get("wait"));
            if (!wait.isEmpty() && !"0".equals(wait) && !"0s".equalsIgnoreCase(wait) && !"0t".equalsIgnoreCase(wait)) {
                sb.append(" wait ").append(wait);
            }
            String look = trimOrEmpty(row.get("look"));
            if (!look.isEmpty()) {
                sb.append(" look ").append(look);
            }
            lines.add(sb.toString());
        }
        for (String extra : fe.extraRawLines) {
            if (extra != null && !extra.isBlank()) lines.add(bInd + extra.strip());
        }
        return lines;
    }

    private static List<String> serializeAi(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), "ai_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;
        lines.add(ind + "define ai " + quote(id) + ":");
        for (PropSpec sp : AI_PROPS) {
            if ("id".equals(sp.key)) continue;
            String val = trimOrEmpty(fe.props.get(sp.key));
            if (val.isEmpty()) continue;
            if (!"behavior".equals(sp.key) && !"target".equals(sp.key) && !"vision_range".equals(sp.key)
                    && sp.defaultVal != null && val.equalsIgnoreCase(sp.defaultVal)) {
                continue;
            }
            if (sp.key.endsWith("_anim") || "patrol".equals(sp.key) || "ignore_permission".equals(sp.key)) {
                lines.add(bInd + sp.key + ": " + quote(val));
            } else {
                lines.add(bInd + sp.key + ": " + val);
            }
        }
        for (String extra : fe.extraRawLines) {
            if (extra != null && !extra.isBlank()) lines.add(bInd + extra.strip());
        }
        return lines;
    }

    private static List<String> serializeRegion(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), "region_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;
        String shape = RegionDefinition.normalizeShape(fe.props.getOrDefault("shape", "cuboid"));

        lines.add(ind + "define region " + id + ":");
        String name = trimOrEmpty(fe.props.get("name"));
        if (!name.isEmpty()) lines.add(bInd + "name: " + quote(name));
        String world = trimOrEmpty(fe.props.get("world"));
        if (!world.isEmpty()) lines.add(bInd + "world: " + quote(world));
        lines.add(bInd + "shape: " + shape);
        if (RegionDefinition.GLOBAL.equals(shape) || RegionDefinition.GLOBAL_ID.equalsIgnoreCase(id)) {
            // Глобальный регион не требует pos1/pos2/center/radius
        } else if (RegionDefinition.CUBOID.equals(shape)) {
            String p1 = trimOrEmpty(fe.props.get("pos1"));
            String p2 = trimOrEmpty(fe.props.get("pos2"));
            lines.add(bInd + "pos1: " + (p1.isEmpty() ? "0 60 0" : p1));
            lines.add(bInd + "pos2: " + (p2.isEmpty() ? "10 80 10" : p2));
        } else {
            String ctr = trimOrEmpty(fe.props.get("center"));
            String rad = trimOrEmpty(fe.props.get("radius"));
            lines.add(bInd + "center: " + (ctr.isEmpty() ? "0 64 0" : ctr));
            lines.add(bInd + "radius: " + (rad.isEmpty() ? "15" : rad));
            if (RegionDefinition.CYLINDER.equals(shape)) {
                String mnY = trimOrEmpty(fe.props.get("min_y"));
                String mxY = trimOrEmpty(fe.props.get("max_y"));
                if (!mnY.isEmpty()) lines.add(bInd + "min_y: " + mnY);
                if (!mxY.isEmpty()) lines.add(bInd + "max_y: " + mxY);
            }
        }
        String prio = trimOrEmpty(fe.props.get("priority"));
        if (!prio.isEmpty() && !"0".equals(prio)) lines.add(bInd + "priority: " + prio);
        String col = trimOrEmpty(fe.props.get("color"));
        if (!col.isEmpty() && !"none".equalsIgnoreCase(col)) lines.add(bInd + "color: " + quote(col));

        for (String fk : RegionDefinition.ALL_FLAGS) {
            String fv = trimOrEmpty(fe.props.get(fk)).toLowerCase(Locale.ROOT);
            if ("true".equals(fv) || "false".equals(fv)) {
                lines.add(bInd + fk + ": " + fv);
            }
        }
        String bypass = trimOrEmpty(fe.props.get("bypass_permission"));
        if (!bypass.isEmpty()) lines.add(bInd + "bypass_permission: " + quote(bypass));
        String greet = trimOrEmpty(fe.props.get("greeting"));
        if (!greet.isEmpty()) lines.add(bInd + "greeting: " + quote(greet));
        String fare = trimOrEmpty(fe.props.get("farewell"));
        if (!fare.isEmpty()) lines.add(bInd + "farewell: " + quote(fare));
        String music = trimOrEmpty(fe.props.get("music"));
        if (!music.isEmpty()) lines.add(bInd + "music: " + quote(music));
        String[] atmoKeys = {"fog_color", "fog_start", "fog_end", "sky_color", "ambient_light", "light_tint",
                "weather", "time", "vignette", "vignette_color", "blur", "grain", "glitch", "shake", "sway", "pulse", "wave", "color_tint", "tint_alpha", "transition_time"};
        for (String ak : atmoKeys) {
            String av = trimOrEmpty(fe.props.get(ak));
            if (av.isEmpty()) continue;
            if ("weather".equals(ak) && "inherit".equalsIgnoreCase(av)) continue;
            if ("vignette_color".equals(ak) && "#000000".equalsIgnoreCase(av) && parseFloatSafe(fe.props.get("vignette"), 0f) <= 0f) continue;
            if (("vignette".equals(ak) || "blur".equals(ak) || "grain".equals(ak) || "glitch".equals(ak)
                    || Set.of("shake", "sway", "pulse", "wave", "tint_alpha").contains(ak))
                    && parseFloatSafe(av, 0f) <= 0.001f) continue;
            if ("transition_time".equals(ak) && Math.abs(parseFloatSafe(av, 1.5f) - 1.5f) < 0.001f) continue;
            lines.add(bInd + ak + ": " + (av.startsWith("#") ? quote(av) : av));
        }
        for (String extra : fe.extraRawLines) {
            if (extra != null && !extra.isBlank()) lines.add(bInd + extra.strip());
        }
        return lines;
    }

    private static List<String> serializeParticle(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), "fx_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;
        lines.add(ind + "define particle " + id + ":");
        for (PropSpec sp : PARTICLE_PROPS) {
            if ("id".equals(sp.key)) continue;
            String val = trimOrEmpty(fe.props.get(sp.key));
            if (val.isEmpty()) continue;
            if (val.equalsIgnoreCase(sp.defaultVal) && !"shape".equals(sp.key) && !"color_start".equals(sp.key)) continue;
            lines.add(bInd + sp.key + ": " + formatDefineValue(sp, val));
        }
        return lines;
    }

    private static List<String> serializeProp(FeatureEntry fe) {
        String slot = sanitizeId(fe.props.getOrDefault("id", fe.id), "prop_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String mode = fe.props.getOrDefault("mode", "model").strip().toLowerCase(Locale.ROOT);
        String bone = PropManager.normalizeBone(fe.props.getOrDefault("bone", "body"));
        String target = trimOrEmpty(fe.props.get("target"));
        if (target.isEmpty()) target = "player";

        StringBuilder sb = new StringBuilder();
        sb.append(ind).append("attach prop ").append(quote(slot));
        if ("item".equals(mode)) {
            String item = trimOrEmpty(fe.props.get("item"));
            if (item.isEmpty()) item = "minecraft:diamond_sword";
            sb.append(" item ").append(quote(item));
            String itemBone = PropManager.BONE_ALL.equals(bone) ? "body" : bone;
            sb.append(" to ").append(itemBone).append(" of ").append(target);
        } else {
            String model = trimOrEmpty(fe.props.get("model"));
            sb.append(" model ").append(quote(model));
            String tex = trimOrEmpty(fe.props.get("texture"));
            if (!tex.isEmpty()) sb.append(" texture ").append(quote(tex));
            String glowTex = trimOrEmpty(fe.props.get("glow_texture"));
            if (!glowTex.isEmpty()) sb.append(" glow_texture ").append(quote(glowTex));
            String animFile = trimOrEmpty(fe.props.get("anim_file"));
            if (!animFile.isEmpty()) sb.append(" anim_file ").append(quote(animFile));
            String anim = trimOrEmpty(fe.props.get("animation"));
            if (!anim.isEmpty()) sb.append(" animation ").append(quote(anim));
            String animSpd = trimOrEmpty(fe.props.get("anim_speed"));
            if (!animSpd.isEmpty() && Math.abs(parseFloatSafe(animSpd, 1f) - 1f) > 0.001f) {
                sb.append(" anim_speed ").append(animSpd);
            }
            String animMode = PropManager.normalizeAnimMode(fe.props.get("anim_mode"));
            if (!"auto".equals(animMode)) {
                sb.append(" anim_mode ").append(animMode);
            }
            String bones = trimOrEmpty(fe.props.get("bones"));
            if (!bones.isEmpty()) sb.append(" bones ").append(quote(bones));
            if (PropManager.BONE_ALL.equals(bone)) {
                sb.append(" rigged");
                String map = trimOrEmpty(fe.props.get("map"));
                if (!map.isEmpty()) sb.append(" map ").append(quote(map));
                sb.append(" to ").append(target);
            } else {
                sb.append(" to ").append(bone).append(" of ").append(target);
            }
        }
        if ("true".equalsIgnoreCase(trimOrEmpty(fe.props.get("glow")))) {
            sb.append(" glow");
        }
        String col = trimOrEmpty(fe.props.get("color"));
        if (!col.isEmpty() && !"#FFFFFFFF".equalsIgnoreCase(col) && !"#FFFFFF".equalsIgnoreCase(col)) {
            sb.append(" color ").append(col);
        }
        String off = trimOrEmpty(fe.props.get("offset"));
        if (!off.isEmpty() && !"0 0 0".equals(off) && !"0.00 0.00 0.00".equals(off)) {
            sb.append(" offset ").append(off);
        }
        String rot = trimOrEmpty(fe.props.get("rotation"));
        if (!rot.isEmpty() && !"0 0 0".equals(rot) && !"0.00 0.00 0.00".equals(rot)) {
            sb.append(" rotation ").append(rot);
        }
        String sc = trimOrEmpty(fe.props.get("scale"));
        if (!sc.isEmpty() && Math.abs(parseFloatSafe(sc, 1f) - 1f) > 0.001f) {
            sb.append(" scale ").append(sc);
        }
        return List.of(sb.toString());
    }

    private static List<String> serializeRecipe(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), "recipe_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;
        String type = trimOrEmpty(fe.props.getOrDefault("type", RecipeDefinition.SHAPED)).toLowerCase(Locale.ROOT);
        if (type.isEmpty()) type = RecipeDefinition.SHAPED;
        String result = trimOrEmpty(fe.props.get("result"));
        if (result.isEmpty()) result = "minecraft:stone";
        int count = Math.max(1, parseIntSafe(fe.props.get("count"), 1));

        lines.add(ind + "define recipe " + id + ":");
        lines.add(bInd + "type: " + type);
        lines.add(bInd + "result: " + quote(result));
        if (count != 1) lines.add(bInd + "count: " + count);

        if (RecipeDefinition.SHAPED.equals(type)) {
            String[] slots = new String[9];
            int minR = 3, maxR = -1, minC = 3, maxC = -1;
            for (int i = 0; i < 9; i++) {
                slots[i] = trimOrEmpty(fe.props.get("slot_" + i));
                if (!slots[i].isEmpty()) {
                    int r = i / 3, c = i % 3;
                    if (r < minR) minR = r;
                    if (r > maxR) maxR = r;
                    if (c < minC) minC = c;
                    if (c > maxC) maxC = c;
                }
            }
            if (maxR < 0) {
                lines.add(bInd + "shape: \"A\"");
                lines.add(bInd + "keys: A=minecraft:stone");
            } else {
                Map<String, Character> itemToChar = new LinkedHashMap<>();
                char nextChar = 'A';
                List<String> rows = new ArrayList<>();
                for (int r = minR; r <= maxR; r++) {
                    StringBuilder row = new StringBuilder();
                    for (int c = minC; c <= maxC; c++) {
                        String it = slots[r * 3 + c];
                        if (it.isEmpty()) {
                            row.append(' ');
                        } else {
                            Character ch = itemToChar.get(it);
                            if (ch == null) {
                                ch = nextChar++;
                                itemToChar.put(it, ch);
                            }
                            row.append(ch);
                        }
                    }
                    rows.add(quote(row.toString()));
                }
                lines.add(bInd + "shape: " + String.join(", ", rows));
                List<String> keyPairs = new ArrayList<>();
                for (var e : itemToChar.entrySet()) {
                    keyPairs.add(e.getValue() + "=" + e.getKey());
                }
                lines.add(bInd + "keys: " + String.join(", ", keyPairs));
            }
        } else if (RecipeDefinition.SHAPELESS.equals(type)) {
            List<String> ings = new ArrayList<>();
            for (int i = 0; i < 9; i++) {
                String it = trimOrEmpty(fe.props.get("slot_" + i));
                if (!it.isEmpty()) ings.add(it);
            }
            if (ings.isEmpty()) ings.add("minecraft:stone");
            lines.add(bInd + "ingredients: " + String.join(", ", ings));
        } else {
            String inp = "";
            for (int i = 0; i < 9; i++) {
                String it = trimOrEmpty(fe.props.get("slot_" + i));
                if (!it.isEmpty()) { inp = it; break; }
            }
            if (inp.isEmpty()) inp = "minecraft:iron_ore";
            lines.add(bInd + "input: " + quote(inp));
            if (!RecipeDefinition.STONECUTTING.equals(type)) {
                String xp = trimOrEmpty(fe.props.get("xp"));
                if (!xp.isEmpty()) lines.add(bInd + "xp: " + xp);
                String tm = trimOrEmpty(fe.props.get("time"));
                if (!tm.isEmpty()) lines.add(bInd + "time: " + tm);
            }
        }
        for (String extra : fe.extraRawLines) {
            if (extra != null && !extra.isBlank()) lines.add(bInd + extra.strip());
        }
        return lines;
    }

    private static List<String> serializeLoot(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), "loot_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;

        lines.add(ind + "define loot " + id + ":");
        String rolls = trimOrEmpty(fe.props.get("rolls"));
        lines.add(bInd + "rolls: " + (rolls.isEmpty() ? "1" : rolls));
        int bonus = parseIntSafe(fe.props.get("bonus_rolls"), 0);
        if (bonus > 0) lines.add(bInd + "bonus_rolls: " + bonus);
        for (Map<String, String> row : fe.listItems) {
            String item = trimOrEmpty(row.get("item"));
            if (item.isEmpty()) continue;
            StringBuilder sb = new StringBuilder();
            sb.append(bInd).append("entry: ").append(item);
            String cnt = trimOrEmpty(row.get("count"));
            if (!cnt.isEmpty() && !"1".equals(cnt)) sb.append(" count ").append(cnt);
            String wt = trimOrEmpty(row.get("weight"));
            if (!wt.isEmpty()) sb.append(" weight ").append(wt);
            String ch = trimOrEmpty(row.get("chance"));
            if (!ch.isEmpty() && !"1".equals(ch) && !"1.0".equals(ch) && !"100%".equals(ch)) sb.append(" chance ").append(ch);
            String nm = trimOrEmpty(row.get("name"));
            if (!nm.isEmpty()) sb.append(" name ").append(quote(nm));
            String lr = trimOrEmpty(row.get("lore"));
            if (!lr.isEmpty()) sb.append(" lore ").append(quote(lr));
            lines.add(sb.toString());
        }
        for (String extra : fe.extraRawLines) {
            if (extra != null && !extra.isBlank()) lines.add(bInd + extra.strip());
        }
        return lines;
    }

    private static String serializeWaypoint(FeatureEntry fe) {
        String id = sanitizeId(fe.props.getOrDefault("id", fe.id), "marker");
        String ind = fe.indent == null ? "" : fe.indent;
        StringBuilder sb = new StringBuilder();
        sb.append(ind).append("set waypoint ").append(quote(id));
        String target = trimOrEmpty(fe.props.get("for"));
        if (!target.isEmpty()) sb.append(" for ").append(target);
        String pos = trimOrEmpty(fe.props.get("at"));
        if (pos.isEmpty()) pos = "location of player";
        sb.append(" at ").append(pos);

        String text = trimOrEmpty(fe.props.get("text"));
        if (!text.isEmpty()) sb.append(" text ").append(quote(text));
        String linesRaw = trimOrEmpty(fe.props.get("lines"));
        if (!linesRaw.isEmpty()) {
            for (String part : linesRaw.split("\\|")) {
                String lp = part.strip();
                if (!lp.isEmpty()) sb.append(" line ").append(quote(lp));
            }
        }
        String icon = trimOrEmpty(fe.props.get("icon"));
        if (!icon.isEmpty()) sb.append(" icon ").append(quote(icon));
        String iconSize = trimOrEmpty(fe.props.get("icon_size"));
        if (!iconSize.isEmpty() && !"14x14".equalsIgnoreCase(iconSize)) sb.append(" icon_size ").append(iconSize);
        String iconColor = trimOrEmpty(fe.props.get("icon_color"));
        if (!iconColor.isEmpty() && !"none".equalsIgnoreCase(iconColor)) sb.append(" icon_color ").append(iconColor);
        String font = trimOrEmpty(fe.props.get("font"));
        if (!font.isEmpty() && !"default".equalsIgnoreCase(font)) sb.append(" font ").append(quote(font));
        String fontSize = trimOrEmpty(fe.props.get("font_size"));
        if (!fontSize.isEmpty() && !"0".equals(fontSize)) sb.append(" font_size ").append(fontSize);
        String scale = trimOrEmpty(fe.props.get("scale"));
        if (!scale.isEmpty() && !"1".equals(scale) && !"1.0".equals(scale)) sb.append(" scale ").append(scale);
        String spacing = trimOrEmpty(fe.props.get("line_spacing"));
        if (!spacing.isEmpty() && !"2".equals(spacing)) sb.append(" line_spacing ").append(spacing);
        String align = trimOrEmpty(fe.props.get("align")).toLowerCase(Locale.ROOT);
        if ("left".equals(align) || "right".equals(align)) sb.append(" align ").append(align);
        if ("false".equalsIgnoreCase(fe.props.get("shadow"))) sb.append(" no_shadow");

        String distText = trimOrEmpty(fe.props.get("distance_text"));
        if (!distText.isEmpty()) {
            sb.append(" distance_text ").append(quote(distText));
        } else if ("true".equalsIgnoreCase(fe.props.get("show_distance"))) {
            sb.append(" show_distance");
        }
        String color = trimOrEmpty(fe.props.get("color"));
        if (!color.isEmpty()) sb.append(" color ").append(color);
        String bg = trimOrEmpty(fe.props.get("bg"));
        if (!bg.isEmpty() && !"#99000000".equalsIgnoreCase(bg)) sb.append(" bg ").append(bg);
        String border = trimOrEmpty(fe.props.get("border"));
        if (!border.isEmpty() && !"none".equalsIgnoreCase(border)) sb.append(" border ").append(border);
        String radius = trimOrEmpty(fe.props.get("radius"));
        if (!radius.isEmpty() && !"3".equals(radius)) sb.append(" radius ").append(radius);
        String pad = trimOrEmpty(fe.props.get("pad"));
        if (!pad.isEmpty() && !"3".equals(pad)) sb.append(" pad ").append(pad);
        String offset = trimOrEmpty(fe.props.get("offset"));
        if (!offset.isEmpty() && !"0 0".equals(offset) && !"0".equals(offset)) sb.append(" offset ").append(offset);
        String maxDist = trimOrEmpty(fe.props.get("max_distance"));
        if (!maxDist.isEmpty()) sb.append(" max_distance ").append(maxDist);
        String minDist = trimOrEmpty(fe.props.get("min_distance"));
        if (!minDist.isEmpty()) sb.append(" min_distance ").append(minDist);
        String fadeDist = trimOrEmpty(fe.props.get("fade_distance"));
        if (!fadeDist.isEmpty()) sb.append(" fade_distance ").append(fadeDist);
        String nearFade = trimOrEmpty(fe.props.get("near_fade"));
        if (!nearFade.isEmpty() && !"0".equals(nearFade) && !"0.0".equals(nearFade)) {
            sb.append(" near_fade ").append(nearFade);
        }
        String anim = trimOrEmpty(fe.props.get("anim")).toLowerCase(Locale.ROOT);
        if (!anim.isEmpty() && !"none".equals(anim)) sb.append(" anim ").append(anim);
        String textAnim = trimOrEmpty(fe.props.get("text_anim")).toLowerCase(Locale.ROOT);
        if (!textAnim.isEmpty() && !"none".equals(textAnim)) sb.append(" text_anim ").append(textAnim);
        String animSpd = trimOrEmpty(fe.props.get("anim_speed"));
        if (!animSpd.isEmpty() && !"1".equals(animSpd) && !"1.0".equals(animSpd)) sb.append(" anim_speed ").append(animSpd);
        String animStr = trimOrEmpty(fe.props.get("anim_strength"));
        if (!animStr.isEmpty() && !"1".equals(animStr) && !"1.0".equals(animStr)) sb.append(" anim_strength ").append(animStr);
        if (!textAnim.isEmpty() && !"none".equals(textAnim) && "false".equalsIgnoreCase(fe.props.get("text_anim_loop"))) {
            sb.append(" no_text_anim_loop");
        }
        if ("true".equalsIgnoreCase(fe.props.get("distance_scale"))) sb.append(" distance_scale");

        boolean beamOn = "true".equalsIgnoreCase(fe.props.get("beam"));
        String beamCol = trimOrEmpty(fe.props.get("beam_color"));
        if (beamOn) {
            sb.append(" beam");
            if (!beamCol.isEmpty() && !"none".equalsIgnoreCase(beamCol)) {
                sb.append(" beam_color ").append(beamCol);
            }
        }
        if ("false".equalsIgnoreCase(fe.props.get("clamp_edge"))) sb.append(" no_clamp");
        else sb.append(" clamp_edge");
        if ("true".equalsIgnoreCase(fe.props.get("persistent"))) sb.append(" persistent");
        return sb.toString();
    }

    private static String serializeNpc(FeatureEntry fe) {
        String id = sanitizeId(fe.props.getOrDefault("id", fe.id), "npc");
        String ind = fe.indent == null ? "" : fe.indent;
        StringBuilder sb = new StringBuilder();
        sb.append(ind).append("spawn npc ").append(quote(id));
        String pos = trimOrEmpty(fe.props.get("at"));
        if (pos.isEmpty()) pos = "player";
        String posLow = pos.toLowerCase(Locale.ROOT);
        if (posLow.startsWith("in front of ") || posLow.startsWith("behind ")) sb.append(' ').append(pos);
        else sb.append(" at ").append(pos);

        String facing = trimOrEmpty(fe.props.get("facing"));
        if (!facing.isEmpty()) sb.append(" facing ").append(facing);
        String named = trimOrEmpty(fe.props.get("named"));
        if (!named.isEmpty()) sb.append(" named ").append(quote(named));
        String skin = trimOrEmpty(fe.props.get("skin"));
        if (!skin.isEmpty()) sb.append(" skin ").append(quote(skin));
        String model = trimOrEmpty(fe.props.get("model")).toLowerCase(Locale.ROOT);
        if ("slim".equals(model) || "wide".equals(model)) sb.append(' ').append(model);
        String glow = trimOrEmpty(fe.props.get("glow"));
        if (!glow.isEmpty()) sb.append(" glow ").append(quote(glow));
        String cape = trimOrEmpty(fe.props.get("cape"));
        if (!cape.isEmpty()) sb.append(" cape ").append(quote(cape));
        String layer = trimOrEmpty(fe.props.get("layer"));
        if (!layer.isEmpty()) sb.append(" layer ").append(quote(layer));
        String fps = trimOrEmpty(fe.props.get("fps"));
        if (!fps.isEmpty()) sb.append(" fps ").append(fps);

        boolean look = !"false".equalsIgnoreCase(fe.props.get("look"));
        if (!facing.isEmpty() && look) sb.append(" look true");
        else if (facing.isEmpty() && !look) sb.append(" look false");
        if ("true".equalsIgnoreCase(fe.props.get("vulnerable"))) sb.append(" vulnerable");
        if ("true".equalsIgnoreCase(fe.props.get("sneak"))) sb.append(" sneak");
        if ("true".equalsIgnoreCase(fe.props.get("translucent"))) sb.append(" translucent");
        return sb.toString();
    }

    private static void renderAttributePreview(GuiGraphics g, Font font, FeatureEntry fe,
                                               int x, int y, int w, int h, int mx, int my) {
        int cx = x + w / 2, cy = y + h / 2;
        Map<String, String> values = new LinkedHashMap<>(fe.props);
        values.values().removeIf(String::isBlank);
        com.scriptcraft.script.parser.AttributeDefinition def;
        try {
            def = com.scriptcraft.script.parser.AttributeDefinition.parse(fe.id, values);
        } catch (IllegalArgumentException ex) {
            g.drawCenteredString(font, font.plainSubstrByWidth(ex.getMessage(), w - 10), cx, cy, 0xFFFF8888);
            return;
        }
        int width = Math.max(1, Math.min(w - 32, 220)), left = cx - width / 2;
        int seconds = mx >= left && mx <= left + width && my >= y && my < y + h
                ? Math.round((mx - left) * 60f / width) : 0;
        double value = def.current(def.initial(), seconds * 20L);
        g.drawCenteredString(font, String.format(Locale.ROOT, "%s   %.1f / %.1f", def.id(), value, def.max()), cx, cy - 21, 0xFFA5F3FC);
        g.fill(left, cy - 8, left + width, cy, 0xFF243449);
        g.fill(left, cy - 8, left + (int)(width * ((value - def.min()) / (def.max() - def.min()))), cy, 0xFF2DD4BF);
        g.drawCenteredString(font, tr("Время", "Time") + "   +" + seconds + tr(" с", " s") + "   ↔", cx, cy + 10, 0xFFFFFFFF);
    }

    private static List<String> serializeDefineBlock(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String kw = (fe.headerKeyword == null || fe.headerKeyword.isBlank())
                ? switch (fe.kind) {
            case ATTRIBUTE -> "define attribute";
            case BLOCK -> "define block";
            case ENTITY -> "define entity";
            default -> "define item";
        } : fe.headerKeyword;
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), fe.kind.key + "_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;

        lines.add(ind + kw + " " + id + ":");
        for (PropSpec sp : propSpecsFor(fe.kind)) {
            if ("id".equals(sp.key)) continue;
            String val = trimOrEmpty(fe.props.get(sp.key));
            if (val.isEmpty()) continue;
            if ("full".equals(sp.key) && "auto".equalsIgnoreCase(val)) continue;
            if (isOmissibleDefault(fe.kind, sp, val)) continue;
            lines.add(bInd + sp.key + ": " + formatDefineValue(sp, val));
        }
        for (String extra : fe.extraRawLines) {
            if (extra != null && !extra.isBlank()) lines.add(bInd + extra.strip());
        }
        if (lines.size() == 1) lines.add(bInd + "name: " + quote(id));
        return lines;
    }

    private static boolean isOmissibleDefault(FeatureKind kind, PropSpec sp, String val) {
        if ("name".equals(sp.key) || "ai".equals(sp.key) || "type".equals(sp.key)) return false;
        if (sp.defaultVal == null) return false;
        if (sp.type == PropType.BOOL) return val.equalsIgnoreCase(sp.defaultVal);
        return switch (sp.key) {
            case "scale", "light_intensity", "speed", "jump" -> "1".equals(val) || "1.0".equals(val);
            case "light", "redstone_power", "inventory", "durability", "defense", "toughness",
                    "use_duration", "cooldown", "heal" -> "0".equals(val) || "0.0".equals(val);
            case "friction" -> "0.6".equals(val);
            case "shape" -> kind == FeatureKind.BLOCK && "cube".equalsIgnoreCase(val);
            case "facing" -> kind == FeatureKind.BLOCK && "none".equalsIgnoreCase(val);
            case "render" -> kind == FeatureKind.BLOCK && "solid".equalsIgnoreCase(val);
            case "rarity" -> kind == FeatureKind.ITEM && "common".equalsIgnoreCase(val);
            case "tier" -> kind == FeatureKind.ITEM && "iron".equalsIgnoreCase(val);
            case "nutrition" -> "4".equals(val);
            case "saturation" -> "0.6".equals(val);
            case "idle_animation" -> kind == FeatureKind.ENTITY && "idle".equalsIgnoreCase(val);
            case "walk_animation" -> kind == FeatureKind.ENTITY && "walk".equalsIgnoreCase(val);
            case "attack_animation" -> kind == FeatureKind.ENTITY && "attack".equalsIgnoreCase(val);
            case "death_animation" -> kind == FeatureKind.ENTITY && "death".equalsIgnoreCase(val);
            case "attack_range" -> kind == FeatureKind.ENTITY && "2.5".equals(val);
            case "follow_range" -> kind == FeatureKind.ENTITY && ("24".equals(val) || "24.0".equals(val));
            case "width" -> kind == FeatureKind.ENTITY && "0.8".equals(val);
            case "height" -> kind == FeatureKind.ENTITY && "1.9".equals(val);
            default -> false;
        };
    }

    private static String formatDefineValue(PropSpec sp, String val) {
        if (sp.type == PropType.BOOL) return "true".equalsIgnoreCase(val) ? "true" : "false";
        if (sp.type == PropType.SELECT) return val.toLowerCase(Locale.ROOT);
        if (sp.type == PropType.COLOR || val.contains("#") || val.contains(" ") || val.contains("&") || val.contains(":")) {
            if (val.matches("-?\\d+(?:\\.\\d+)?")) return val;
            return quote(val);
        }
        if ("name".equals(sp.key) || "lore".equals(sp.key) || "inventory_title".equals(sp.key)) return quote(val);
        return val;
    }

    // =========================================================================
    // 4. МОДЕЛЬ ОДНОПАНЕЛЬНОГО ОКНА ВЫБОРА ФИЧ (HEADLESS-SAFE)
    // =========================================================================

    /**
     * Строит плоский список строк однопанельного окна выбора фич:
     * 1) Отдельная секция «★ Избранное» сверху — только по конкретным избранным фичам (не по категориям!);
     * 2) Раскрываемые категории для каждого типа фич с их элементами внутри;
     * 3) При вводе поиска ищет сквозным образом по ВСЕМ категориям и автоматически раскрывает совпадения.
     */
    public static List<BrowserRow> buildBrowserRows(List<FeatureEntry> all, Set<String> favorites,
                                                    Set<FeatureKind> expanded, String query) {
        List<BrowserRow> rows = new ArrayList<>();
        Set<String> favNorm = favorites == null ? Set.of() : favorites;
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        boolean searching = !q.isEmpty();

        // 1. Избранные фичи (индивидуально, отдельно выше всех категорий!)
        List<FeatureEntry> favEntries = new ArrayList<>();
        for (FeatureEntry fe : all) {
            if (!favNorm.contains(fe.favKey())) continue;
            if (searching && !matchesQuery(fe, q)) continue;
            favEntries.add(fe);
        }
        if (!favEntries.isEmpty()) {
            rows.add(new BrowserRow("fav_hdr", null, null, favEntries.size(), true, true));
            for (FeatureEntry fe : favEntries) {
                rows.add(new BrowserRow("fav_item", fe.kind, fe, 0, false, true));
            }
        }

        // 2. Раскрываемые категории
        for (FeatureKind kind : FeatureKind.values()) {
            List<FeatureEntry> inKind = new ArrayList<>();
            for (FeatureEntry fe : all) {
                if (fe.kind != kind) continue;
                if (searching && !matchesQuery(fe, q)) continue;
                inKind.add(fe);
            }
            boolean kindMatchesQuery = searching && (kind.ruName.toLowerCase(Locale.ROOT).contains(q)
                    || kind.enName.toLowerCase(Locale.ROOT).contains(q)
                    || kind.badge.toLowerCase(Locale.ROOT).contains(q)
                    || kind.key.contains(q));
            if (searching && inKind.isEmpty() && !kindMatchesQuery) {
                continue;
            }
            boolean isExp = searching ? (!inKind.isEmpty()) : (expanded != null && expanded.contains(kind));
            rows.add(new BrowserRow("cat", kind, null, inKind.size(), isExp, false));
            if (isExp) {
                for (FeatureEntry fe : inKind) {
                    rows.add(new BrowserRow("item", kind, fe, 0, false, favNorm.contains(fe.favKey())));
                }
            }
        }
        return rows;
    }

    private static boolean matchesQuery(FeatureEntry fe, String q) {
        String hay = (fe.displayName() + " " + fe.kind.badge + " " + fe.kind.ruName + " "
                + fe.kind.enName + " " + fe.subtitle()).toLowerCase(Locale.ROOT);
        return hay.contains(q);
    }

    // Совместимость со старым тестом TestV141
    public static List<List<FeatureKind>> partitionKinds(boolean byCategory, Set<String> favorites, boolean russian) {
        List<FeatureKind> favs = new ArrayList<>();
        List<FeatureKind> others = new ArrayList<>();
        Set<String> favNorm = favorites == null ? Set.of() : favorites;
        for (FeatureKind k : FeatureKind.values()) {
            if (favNorm.contains(k.typeFavKey())) favs.add(k); else others.add(k);
        }
        Comparator<FeatureKind> cmp = byCategory
                ? Comparator.comparingInt((FeatureKind k) -> k.category.ordinal())
                .thenComparing(k -> k.label(russian), String.CASE_INSENSITIVE_ORDER)
                : Comparator.comparing(k -> k.label(russian), String.CASE_INSENSITIVE_ORDER);
        favs.sort(cmp);
        others.sort(cmp);
        return List.of(favs, others);
    }

    public static List<List<FeatureEntry>> partitionEntries(List<FeatureEntry> all, boolean byCategory,
                                                            Set<String> favorites, FeatureKind filterKind, String query) {
        List<FeatureEntry> favs = new ArrayList<>();
        List<FeatureEntry> others = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Set<String> favNorm = favorites == null ? Set.of() : favorites;
        for (FeatureEntry fe : all) {
            if (filterKind != null && fe.kind != filterKind) continue;
            if (!q.isEmpty() && !matchesQuery(fe, q)) continue;
            if (favNorm.contains(fe.favKey())) favs.add(fe); else others.add(fe);
        }
        Comparator<FeatureEntry> cmp = byCategory
                ? Comparator.comparingInt((FeatureEntry e) -> e.kind.category.ordinal())
                .thenComparingInt(e -> e.kind.ordinal())
                .thenComparing(FeatureEntry::displayName, String.CASE_INSENSITIVE_ORDER)
                : Comparator.comparing(FeatureEntry::displayName, String.CASE_INSENSITIVE_ORDER)
                .thenComparingInt(e -> e.startLine);
        favs.sort(cmp);
        others.sort(cmp);
        return List.of(favs, others);
    }

    // =========================================================================
    // 5. ПРИМЕНЕНИЕ, СОЗДАНИЕ, ДУБЛИРОВАНИЕ И УДАЛЕНИЕ В ДОКУМЕНТЕ
    // =========================================================================

    private static void applyNonUiToDocument(ScriptDocument doc, boolean notifyToast) {
        commitFocusedProp();
        FeatureEntry cur = activeFeature();
        if (doc == null || !doc.loaded || doc.isImage || cur == null || cur.kind.uiBacked) return;

        cur.id = cur.props.getOrDefault("id", cur.id).trim();
        List<String> generated = serializeFeature(cur);
        if (generated.isEmpty()) return;
        String joined = String.join("\n", generated);

        if (cur.startLine >= 0 && cur.startLine < doc.lines.size()
                && cur.endLine > cur.startLine && cur.endLine <= doc.lines.size()) {
            doc.box = false;
            doc.anchorLine = cur.startLine;
            doc.anchorCol = 0;
            doc.line = cur.endLine - 1;
            doc.col = doc.lines.get(doc.line).length();
            doc.insert(joined);
            cur.endLine = cur.startLine + generated.size();
        } else {
            String prefix = doc.lines.isEmpty() || doc.lines.get(doc.lines.size() - 1).isBlank() ? "" : "\n\n";
            String blockText;
            int headerOffset = 0;
            if (cur.kind == FeatureKind.WAYPOINT || cur.kind == FeatureKind.NPC
                    || cur.kind == FeatureKind.PROP || cur.kind == FeatureKind.SCHEMATIC) {
                String pfx = cur.kind == FeatureKind.WAYPOINT ? "/wp_"
                        : (cur.kind == FeatureKind.NPC ? "/npc_"
                        : (cur.kind == FeatureKind.SCHEMATIC ? "/schem_" : "/prop_"));
                String cmdName = pfx + sanitizeCommandSlug(cur.id);
                blockText = prefix + "command " + cmdName + ":\n" + joined + "\n";
                headerOffset = 1;
            } else {
                blockText = prefix + joined + "\n";
            }
            doc.box = false;
            doc.anchorLine = -1;
            doc.line = doc.lines.size() - 1;
            doc.col = doc.lines.get(doc.line).length();
            int baseLine = doc.lines.size() - 1 + (prefix.equals("\n\n") ? 2 : 0);
            doc.insert(blockText);
            cur.startLine = baseLine + headerOffset;
            cur.endLine = cur.startLine + generated.size();
        }
        nonUiDirty = false;
        syncedDocSnapshot = doc.text();
        rebuildFeatureList(doc, false);
        if (notifyToast) {
            ClientToasts.push(tr("&aИзменения [" + cur.kind.badge + "] применены в скрипт",
                    "&a[" + cur.kind.badge + "] changes applied to script"));
        }
    }

    private static void createAndOpenFeature(ScriptDocument doc, FeatureKind kind) {
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) return;
        flushActiveEditsBeforeSwitch(doc);
        browserOpen = false;
        browserSearchFocused = false;
        expandedKinds.add(kind);

        if (kind.uiBacked) {
            int scrIdx = StudioGuiEditor.createNewScreenOfKind(doc, kind.key);
            syncedDocSnapshot = "";
            rebuildFeatureList(doc, false);
            for (int i = 0; i < features.size(); i++) {
                if (features.get(i).kind.uiBacked && features.get(i).screenIndex == scrIdx) {
                    activeFeatureIdx = i;
                    break;
                }
            }
            ClientToasts.push(tr("&aСоздана новая фича: &e" + kind.label(true),
                    "&aCreated new feature: &e" + kind.label(false)));
            return;
        }

        int seq = 1;
        for (FeatureEntry existing : features) {
            if (existing.kind == kind) seq++;
        }
        FeatureEntry created = createDefaultNonUi(kind, seq, doc.usesSpacesIndent());
        created.namespace = detectScriptNamespace(doc.lines);
        features.add(created);
        activeFeatureIdx = features.size() - 1;
        nonUiUndo.clear();
        nonUiRedo.clear();
        propScroll = 0;
        focusedPropKey = null;
        selectPopupKey = null;
        colorPickerOpen = false;
        colorPickerPropKey = null;
        cpDragMode = 0;
        acItems = List.of();
        pvActiveClip = "";
        nonUiDirty = true;
        applyNonUiToDocument(doc, false);
        ClientToasts.push(tr("&aСоздана фича &e[" + kind.badge + "] " + created.id,
                "&aCreated feature &e[" + kind.badge + "] " + created.id));
    }

    private static void duplicateActiveNonUi(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (doc == null || cur == null || cur.kind.uiBacked) return;
        flushActiveEditsBeforeSwitch(doc);
        FeatureEntry copy = cur.copy();
        copy.startLine = -1;
        copy.endLine = -1;
        copy.id = cur.id + "_copy";
        copy.props.put("id", copy.id);
        features.add(copy);
        activeFeatureIdx = features.size() - 1;
        nonUiDirty = true;
        applyNonUiToDocument(doc, false);
        ClientToasts.push(tr("&aДубликат создан: &e" + copy.id, "&aDuplicated as: &e" + copy.id));
    }

    private static void deleteActiveNonUi(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (doc == null || cur == null || cur.kind.uiBacked) return;
        commitFocusedProp();
        if (cur.startLine >= 0 && cur.startLine < doc.lines.size()
                && cur.endLine > cur.startLine && cur.endLine <= doc.lines.size()) {
            doc.box = false;
            doc.anchorLine = cur.startLine;
            doc.anchorCol = 0;
            int lastDel = Math.min(doc.lines.size() - 1, cur.endLine - 1);
            if (cur.endLine < doc.lines.size()) {
                doc.line = cur.endLine;
                doc.col = 0;
            } else if (cur.startLine > 0) {
                doc.anchorLine = cur.startLine - 1;
                doc.anchorCol = doc.lines.get(cur.startLine - 1).length();
                doc.line = lastDel;
                doc.col = doc.lines.get(lastDel).length();
            } else {
                doc.line = lastDel;
                doc.col = doc.lines.get(lastDel).length();
            }
            doc.insert("");
        }
        boolean wasVirtualGlobal = cur.kind == FeatureKind.REGION && cur.startLine < 0
                && RegionDefinition.GLOBAL_ID.equalsIgnoreCase(cur.id);
        nonUiDirty = false;
        syncedDocSnapshot = "";
        rebuildFeatureList(doc, false);
        ClientToasts.push(wasVirtualGlobal
                ? tr("&eНастройки __global__ сброшены к значениям по умолчанию", "&e__global__ reset to untouched defaults")
                : tr("&eФича удалена (Ctrl+Z в коде отменит)", "&eFeature deleted (Ctrl+Z in code to undo)"));
    }

    private static void flushActiveEditsBeforeSwitch(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (cur == null) return;
        if (cur.kind.uiBacked) {
            StudioGuiEditor.flushIfDirty(doc);
        } else {
            commitFocusedProp();
            if (nonUiDirty) applyNonUiToDocument(doc, false);
        }
    }

    private static void selectFeatureIndex(ScriptDocument doc, int idx) {
        if (features.isEmpty()) {
            activeFeatureIdx = -1;
            return;
        }
        activeFeatureIdx = Math.max(0, Math.min(idx, features.size() - 1));
        FeatureEntry sel = features.get(activeFeatureIdx);
        focusedPropKey = null;
        selectPopupKey = null;
        colorPickerOpen = false;
        colorPickerPropKey = null;
        cpDragMode = 0;
        acItems = List.of();
        propUndoPushed = false;
        propScroll = 0;
        propScrollVis = 0f;
        featureSwitchAnim = 0f;
        pvActiveClip = "";
        pvAnimTimeSec = 0f;
        pvPanX = 0f;
        pvPanY = 0f;
        pvDraggingOrbit = false;
        pvDraggingPan = false;
        activeListItemIdx = 0;
        listPreviewScroll = 0;
        activeRecipeSlot = 0;
        nonUiUndo.clear();
        nonUiRedo.clear();
        nonUiDirty = false;
        syncActiveListItemToProps(sel);
        if (sel.kind.uiBacked && sel.screenIndex >= 0) {
            StudioGuiEditor.selectScreenIndex(sel.screenIndex);
        }
        if (sel.kind == FeatureKind.SCHEMATIC) {
            requestSchematicList(false);
            requestSchematicPreview(sel.id, false);
        }
    }

    public static void resetTransientUi() {
        browserOpen = false;
        colorPickerOpen = false;
        selectPopupKey = null;
        focusedPropKey = null;
        acItems = List.of();
        pvDraggingOrbit = false;
        pvDraggingPan = false;
        wpDraggingDist = false;
        StudioGuiEditor.resetTransientUi();
    }

    private static FeatureEntry activeFeature() {
        if (features.isEmpty()) return null;
        if (activeFeatureIdx < 0 || activeFeatureIdx >= features.size()) activeFeatureIdx = 0;
        return features.get(activeFeatureIdx);
    }

    // =========================================================================
    // 6. РЕНДЕР (ЕДИНЫЙ РЕДАКТОР + ПОПАПЫ + ОДНОПАНЕЛЬНОЕ ОКНО ВЫБОРА ФИЧ)
    // =========================================================================

    public static void render(GuiGraphics g, Font font, ScriptDocument doc,
                              int x, int y, int w, int h, int fullW, int fullH, int mx, int my) {
        lastAreaX = x; lastAreaY = y; lastAreaW = w; lastAreaH = h;
        hoverTip = null;
        ensureSynced(doc, false);

        long nowNs = System.nanoTime();
        float dt = Math.min(0.08f, Math.max(0.001f, (nowNs - pvLastNs) * 1e-9f));
        pvLastNs = nowNs;
        lastDt = dt;
        if (pvAnimPlaying) pvAnimTimeSec += dt;
        if (pvAutoSpin && !pvDraggingOrbit) pvYaw = (pvYaw + dt * 36f) % 360f;

        // Плавные NanoVG UI-анимации окон, попапов и прокрутки
        float uiRate = Math.min(1f, dt * 13f);
        float scrRate = Math.min(1f, dt * 18f);
        browserAnim += ((browserOpen ? 1f : 0f) - browserAnim) * uiRate;
        if (!browserOpen && browserAnim < 0.005f) browserAnim = 0f;
        if (browserOpen && browserAnim > 0.995f) browserAnim = 1f;
        selectPopupAnim += ((selectPopupKey != null ? 1f : 0f) - selectPopupAnim) * Math.min(1f, dt * 16f);
        acPopupAnim += (((focusedPropKey != null && !acItems.isEmpty()) ? 1f : 0f) - acPopupAnim) * Math.min(1f, dt * 16f);
        colorPopupAnim += ((colorPickerOpen ? 1f : 0f) - colorPopupAnim) * Math.min(1f, dt * 15f);
        if (!colorPickerOpen && colorPopupAnim < 0.005f) colorPopupAnim = 0f;
        featureSwitchAnim = Math.min(1f, featureSwitchAnim + dt * 6.5f);
        propScrollVis += (propScroll - propScrollVis) * scrRate;
        if (Math.abs(propScroll - propScrollVis) < 0.35f) propScrollVis = propScroll;
        browserScrollVis += (browserScroll - browserScrollVis) * scrRate;
        if (Math.abs(browserScroll - browserScrollVis) < 0.35f) browserScrollVis = browserScroll;

        boolean popupBlocks = browserOpen || colorPickerOpen || selectPopupKey != null || (focusedPropKey != null && !acItems.isEmpty());
        int effMx = browserOpen ? -9999 : mx;
        int effMy = browserOpen ? -9999 : my;

        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            StudioGuiEditor.render(g, font, doc, x, y, w, h, fullW, fullH, effMx, effMy);
        } else {
            renderNonUiEditor(g, font, doc, cur, x, y, w, h, effMx, effMy, popupBlocks);
        }

        // Попапы (NanoVG палитра, выпадающее Select-меню, автодополнение ресурсов) поверх инспектора и 3D-превью
        if (!browserOpen && cur != null && !cur.kind.uiBacked) {
            if (colorPickerOpen || colorPopupAnim > 0.03f) {
                g.flush();
                RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                g.pose().pushPose();
                g.pose().translate(0f, 0f, 590f);
                renderColorPickerPopup(g, font, cur, mx, my);
                g.pose().popPose();
            } else if (selectPopupKey != null) {
                g.flush();
                g.pose().pushPose();
                g.pose().translate(0f, 0f, 560f);
                renderSelectPopup(g, font, cur, mx, my);
                g.pose().popPose();
            } else if (focusedPropKey != null && !acItems.isEmpty()) {
                g.flush();
                g.pose().pushPose();
                g.pose().translate(0f, 0f, 560f);
                renderAutocompletePopup(g, font, mx, my);
                g.pose().popPose();
            }
        }

        // Однопанельное окно выбора фич с раскрываемыми категориями и плавной NanoVG-анимацией открытия/закрытия
        if (browserOpen || browserAnim > 0.02f) {
            g.flush();
            RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 650f);
            renderFeatureBrowser(g, font, x, y, w, h, browserOpen ? mx : -9999, browserOpen ? my : -9999);
            g.pose().popPose();
        }

        if (hoverTip != null && !hoverTip.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 700f);
            int tw = font.width(hoverTip) + 10;
            int tx = Math.max(x + 4, Math.min(hoverTipX, x + w - tw - 4));
            int ty = Math.max(y + 18, Math.min(hoverTipY, y + h - 4));
            NanoVgEngine.nvgFillRoundedSolid(g, tx, ty - 15, tw, 15, 3.0f, 0xFA0E1420);
            NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty - 15, tw, 15, 3.0f, 1.0f, EDGE_HOT, EDGE_HOT);
            g.drawString(font, hoverTip, tx + 5, ty - 11, TEXT, false);
            g.pose().popPose();
        }
    }

    private static void renderNonUiEditor(GuiGraphics g, Font font, ScriptDocument doc, FeatureEntry cur,
                                          int x, int y, int w, int h, int mx, int my, boolean popupActive) {
        nonUiHits.clear();
        nonUiFieldHits.clear();

        g.fill(x, y, x + w, y + h, BG_DARK);
        for (int gx = x + 20; gx < x + w; gx += 20) g.fill(gx, y + TOP_BAR_H, gx + 1, y + h, 0x0A58A6FF);
        for (int gy = y + TOP_BAR_H + 20; gy < y + h; gy += 20) g.fill(x, gy, x + w, gy + 1, 0x0A58A6FF);

        renderNonUiTopBar(g, font, cur, x, y, w, mx, my);

        int bodyY = y + TOP_BAR_H;
        int bodyH = Math.max(40, h - TOP_BAR_H);
        if (cur == null) {
            renderEmptyWelcome(g, font, x, bodyY, w, bodyH, mx, my);
            return;
        }

        int inspW = Math.max(240, Math.min(350, (int) (w * 0.44f)));
        int previewW = Math.max(190, w - inspW - 14);
        int pvX = x + 6;
        int pvY = bodyY + 6;
        int pvH = bodyH - 12;

        propPanelX = pvX + previewW + 4;
        propPanelY = pvY;
        propPanelW = Math.max(180, x + w - propPanelX - 6);
        propPanelH = pvH;

        renderPreviewPane(g, font, cur, pvX, pvY, previewW, pvH, mx, my);
        renderPropertyInspector(g, font, cur, propPanelX, propPanelY, propPanelW, propPanelH,
                popupActive ? -9999 : mx, popupActive ? -9999 : my);
    }

    private static void renderNonUiTopBar(GuiGraphics g, Font font, FeatureEntry cur,
                                          int x, int y, int w, int mx, int my) {
        g.fill(x, y, x + w, y + TOP_BAR_H, PANEL_HDR);
        g.fill(x, y + TOP_BAR_H - 1, x + w, y + TOP_BAR_H, EDGE);

        int by = y + 3;
        int rx = x + w - 6;
        int applyX = rx;
        if (cur != null) {
            String applyLbl = (w < 460 ? tr("✔ Прим.", "✔ Apply") : tr("✔ В скрипт", "✔ Apply")) + (nonUiDirty ? "*" : "");
            int applyW = font.width(applyLbl) + 12;
            applyX = rx - applyW;
            addBtn(g, font, nonUiHits, mx, my, applyX, by, applyW, 16, applyLbl, "act:apply",
                    tr("Записать изменения обратно в скрипт", "Write changes back to script"), true, GREEN);
        }
        int leftLimit = applyX - 6;

        int cx = x + 6;
        if (cx + 15 <= leftLimit) {
            cx = addBtn(g, font, nonUiHits, mx, my, cx, by, 15, 16, "◀", "nav:prev",
                    tr("Предыдущая фича", "Previous feature"), false, 0) + 2;
        }
        String newLbl = w < 520 ? "+" : tr("+ Фича", "+ Feature");
        int newW = w < 520 ? 18 : (font.width(newLbl) + 10);
        int reserveAfterDrop = 2 + 15 + 4 + newW + 4 + (cur != null ? 22 : 0);
        int maxDropW = Math.min(240, Math.max(58, (leftLimit - cx - reserveAfterDrop) - 12));
        String selLbl = topBarSelectorLabel(font, maxDropW);
        int dropW = Math.min(Math.max(46, leftLimit - cx - 20), font.width(selLbl) + 12);
        if (dropW >= 46 && cx + dropW <= leftLimit) {
            cx = addBtn(g, font, nonUiHits, mx, my, cx, by, dropW, 16, trimWidth(font, selLbl, Math.max(24, dropW - 10)), "nav:browser",
                    tr("Открыть окно выбора фич скрипта", "Open Script Features window"),
                    browserOpen, cur != null ? cur.kind.color : ACCENT) + 2;
        }
        if (cx + 15 <= leftLimit) {
            cx = addBtn(g, font, nonUiHits, mx, my, cx, by, 15, 16, "▶", "nav:next",
                    tr("Следующая фича", "Next feature"), false, 0) + 4;
        }
        if (cx + newW <= leftLimit) {
            cx = addBtn(g, font, nonUiHits, mx, my, cx, by, newW, 16, newLbl, "nav:browser",
                    tr("Создать или выбрать фичу", "Create or choose feature"), false, GREEN) + 4;
        }
        if (cur != null && cx + 18 <= leftLimit) {
            boolean fav = ClientUiSettings.isEditorFavorite(cur.favKey());
            cx = addBtn(g, font, nonUiHits, mx, my, cx, by, 18, 16, fav ? "★" : "☆", "act:fav_cur",
                    tr("Добавить / убрать эту фичу из избранного клиента", "Toggle client favorite for this feature"),
                    fav, GOLD) + 4;
        }

        if (cur != null) {
            int curRx = applyX;
            if (curRx - 21 >= cx + 4) {
                curRx -= 21;
                addBtn(g, font, nonUiHits, mx, my, curRx, by, 18, 16, "✕", "act:delete",
                        tr("Удалить эту фичу из скрипта", "Delete this feature from script"), false, RED);
            }
            String dupLbl = tr("Дубл.", "Dup");
            int dupW = font.width(dupLbl) + 10;
            if (curRx - dupW - 3 >= cx + 4) {
                curRx -= dupW + 3;
                addBtn(g, font, nonUiHits, mx, my, curRx, by, dupW, 16, dupLbl, "act:dup",
                        tr("Создать копию этой фичи", "Duplicate this feature"), false, 0);
            }
            String copyLbl = tr("⎘ Код", "⎘ Code");
            int copyW = font.width(copyLbl) + 10;
            if (curRx - copyW - 3 >= cx + 4) {
                curRx -= copyW + 3;
                addBtn(g, font, nonUiHits, mx, my, curRx, by, copyW, 16, copyLbl, "act:copy",
                        tr("Скопировать код этой фичи в буфер обмена", "Copy generated code to clipboard"), false, 0);
            }
            int jumpW = font.width("</>") + 10;
            if (curRx - jumpW - 3 >= cx + 4) {
                curRx -= jumpW + 3;
                addBtn(g, font, nonUiHits, mx, my, curRx, by, jumpW, 16, "</>", "act:jump",
                        tr("Перейти к строке этой фичи в коде", "Jump to this feature in code editor"), false, 0);
            }
            String palLbl = w < 580 ? "◈" : tr("◈ Палитра", "◈ Palette");
            int palW = font.width(palLbl) + 10;
            if (curRx - palW - 3 >= cx + 4) {
                curRx -= palW + 3;
                addBtn(g, font, nonUiHits, mx, my, curRx, by, palW, 16, palLbl, "act:palette",
                        tr("Открыть палитру NanoVG (HEX / RGB / +Текст)", "Open NanoVG Palette (HEX / RGB / +Text)"),
                        colorPickerOpen, GOLD);
            }
        }
    }

    private static void renderEmptyWelcome(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        int cardW = Math.min(w - 20, 560);
        int cardH = Math.min(h - 20, 248);
        int cx = x + (w - cardW) / 2;
        int cy = y + (h - cardH) / 2;

        NanoVgEngine.nvgFillRoundedGradient(g, cx, cy, cardW, cardH, 8.0f, 0xF0151E2E, 0xF00F1624, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, cx, cy, cardW, cardH, 8.0f, 1.0f, EDGE_HOT, EDGE_HOT);

        String title = tr("❖ Редактор ScriptCraft", "❖ ScriptCraft Editor");
        g.drawString(font, title, cx + (cardW - font.width(title)) / 2, cy + 12, GOLD, false);
        String sub = tr("В этом скрипте пока нет фич — выберите, что создать:",
                "No features in this script yet — pick what to create:");
        g.drawString(font, trimWidth(font, sub, cardW - 24),
                cx + (cardW - Math.min(cardW - 24, font.width(sub))) / 2, cy + 26, MUTED, false);

        boolean ru = isRu();
        FeatureKind[] kinds = FeatureKind.values();
        int cols = cardW >= 460 ? 3 : 2;
        int gap = 6;
        int tileW = (cardW - 24 - gap * (cols - 1)) / cols;
        int tileH = 26;
        int startY = cy + 44;
        for (int i = 0; i < kinds.length; i++) {
            FeatureKind k = kinds[i];
            int tx = cx + 12 + (i % cols) * (tileW + gap);
            int ty = startY + (i / cols) * (tileH + 5);
            if (ty + tileH > cy + cardH - 30) break;
            boolean hot = mx >= tx && mx < tx + tileW && my >= ty && my < ty + tileH;
            NanoVgEngine.nvgFillRoundedSolid(g, tx, ty, tileW, tileH, 5.0f, hot ? ROW_HOT : ROW_BG);
            NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty, tileW, tileH, 5.0f, 1.0f, hot ? k.color : EDGE, hot ? k.color : EDGE);
            drawKindBadge(g, font, k, tx + 5, ty + 6);
            g.drawString(font, trimWidth(font, k.label(ru), tileW - 52), tx + 39, ty + 9, TEXT, false);
            g.drawString(font, "+", tx + tileW - 12, ty + 9, GREEN, false);
            nonUiHits.add(new HitRect(tx, ty, tileW, tileH, "create:" + k.key, tr("Создать: ", "Create: ") + k.label(ru)));
        }

        String openBr = tr("❖ Открыть окно выбора фич", "❖ Open Feature Browser");
        int bw = Math.min(cardW - 28, font.width(openBr) + 20);
        addBtn(g, font, nonUiHits, mx, my, cx + (cardW - bw) / 2, cy + cardH - 24, bw, 18, openBr, "nav:browser", null, true, ACCENT);
    }

    // =========================================================================
    // 7. ЖИВЫЕ РЕАЛЬНЫЕ ПРЕВЬЮ (3D GEO/JSON + АНИМАЦИИ + ХИТБОКС + NPC + WAYPOINT)
    // =========================================================================

    private static void renderPreviewPane(GuiGraphics g, Font font, FeatureEntry fe, int x, int y, int w, int h, int mx, int my) {
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 7.0f, 0xE6121A28, 0xE60D131F, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 7.0f, 1.0f, EDGE, EDGE);

        drawKindBadge(g, font, fe.kind, x + 8, y + 7);
        g.drawString(font, trimWidth(font, fe.displayName(), Math.max(40, w - 90)), x + 40, y + 9, TEXT, false);
        String lineTag = fe.startLine >= 0 ? (":" + (fe.startLine + 1)) : "new";
        g.drawString(font, lineTag, x + w - font.width(lineTag) - 8, y + 9, MUTED, false);
        g.fill(x + 6, y + 23, x + w - 6, y + 24, EDGE);

        // Вьюпорт реального превью (64% высоты) + сниппет кода (36%)
        int codeH = Math.max(58, Math.min(118, (int) ((h - 32) * 0.30f)));
        int visY = y + 27;
        int visH = Math.max(120, h - 32 - codeH - 6);
        pvBoxX = x + 8;
        pvBoxY = visY;
        pvBoxW = w - 16;
        pvBoxH = visH;

        boolean nightBg = pvLightTest && (fe.kind == FeatureKind.BLOCK || fe.kind == FeatureKind.ITEM
                || fe.kind == FeatureKind.ENTITY || fe.kind == FeatureKind.NPC);
        NanoVgEngine.nvgFillRoundedSolid(g, pvBoxX, pvBoxY, pvBoxW, pvBoxH, 6.0f, nightBg ? 0xFF03050B : 0xFF0A0F19);
        NanoVgEngine.nvgStrokeRoundedRect(g, pvBoxX, pvBoxY, pvBoxW, pvBoxH, 6.0f, 1.0f,
                nightBg ? 0xFF283450 : 0xFF1E2B40, nightBg ? 0xFF141B2D : 0xFF1E2B40);

        switch (fe.kind) {
            case WAYPOINT -> renderRealWaypointPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case NPC -> renderRealNpcPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case ATTRIBUTE -> renderAttributePreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case REGION -> renderRealRegionPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case PATROL -> renderRealPatrolPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case AI -> renderRealAiPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case SCHEMATIC -> renderRealSchematicPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case ENTITY -> renderRealEntityPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case BLOCK -> renderRealBlockPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case ITEM -> renderRealItemPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case RECIPE -> renderRealRecipePreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case LOOT -> renderRealLootPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case PARTICLE -> renderRealParticlePreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            case PROP -> renderRealPropPreview(g, font, fe, pvBoxX, pvBoxY, pvBoxW, pvBoxH, mx, my);
            default -> {
            }
        }

        // Живой предпросмотр генерируемого кода .sc
        int codeY = pvBoxY + pvBoxH + 6;
        int remCodeH = Math.max(40, y + h - codeY - 6);
        NanoVgEngine.nvgFillRoundedSolid(g, x + 8, codeY, w - 16, remCodeH, 5.0f, 0xEE090D16);
        NanoVgEngine.nvgStrokeRoundedRect(g, x + 8, codeY, w - 16, remCodeH, 5.0f, 1.0f, 0xFF212C40, 0xFF212C40);
        g.drawString(font, tr("Код .sc", "Generated .sc"), x + 14, codeY + 4, MUTED, false);
        g.fill(x + 12, codeY + 14, x + w - 12, codeY + 15, 0xFF1B2435);

        List<String> codeLines = serializeFeature(fe);
        g.enableScissor(x + 10, codeY + 16, x + w - 10, codeY + remCodeH - 3);
        int ly = codeY + 18;
        for (String cl : codeLines) {
            if (ly + 9 > codeY + remCodeH - 2) break;
            g.drawString(font, trimWidth(font, cl.replace("\t", "  "), w - 28), x + 14, ly, 0xFFC8D6EA, false);
            ly += 10;
        }
        g.disableScissor();
    }

    /** 1-в-1 реальный превью вейпоинта через ClientHud.renderWaypointPreview + интерактивный слайдер дистанции. */
    private static void renderRealWaypointPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                                  int x, int y, int w, int h, int mx, int my) {
        // Градиент неба/горизонта для реалистичного контраста метки и луча
        g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 38, 0xFF121C30, 0xFF1C2942);
        g.fill(x + 1, y + h - 38, x + w - 1, y + h - 1, 0xFF0E1522);

        HudOp.Waypoint wp = buildPreviewWaypoint(fe);

        int previewH = Math.max(60, h - 42);
        g.enableScissor(x + 2, y + 2, x + w - 2, y + previewH);
        try {
            ClientHud.renderWaypointPreview(g, font, wp, x + 2, y + 2, w - 4, previewH - 2, wpSimDist);
        } catch (Throwable ignored) {
        } finally {
            g.disableScissor();
        }

        // Инфо-строка позиции + прозрачность на текущей дистанции
        float alpha = ClientHud.computeWaypointAlpha(wp, wpSimDist);
        String posTxt = "at: " + trimOrEmpty(fe.props.get("at"));
        g.drawString(font, trimWidth(font, posTxt, w - 82), x + 6, y + h - 35, MUTED, false);
        String alphaTxt = Math.round(alpha * 100f) + "% α";
        g.drawString(font, alphaTxt, x + w - font.width(alphaTxt) - 6, y + h - 35, alpha > 0.05f ? GREEN : RED, false);

        // Интерактивный слайдер симуляции дистанции (для наглядной проверки near_fade / min / max / %distance%)
        double maxRange = wp.maxDist() > 5.0 ? Math.min(200.0, wp.maxDist() * 1.15) : 60.0;
        wpSimDist = Mth.clamp(wpSimDist, 0.0, maxRange);
        int sy = y + h - 22;
        String dLbl = tr("Дист.: ", "Dist: ") + String.format(Locale.ROOT, "%.1fm", wpSimDist);
        g.drawString(font, dLbl, x + 6, sy + 2, GOLD, false);
        wpSliderX = x + 6 + font.width(dLbl) + 6;
        wpSliderY = sy;
        wpSliderW = Math.max(40, w - (wpSliderX - x) - 10);

        NanoVgEngine.nvgFillRoundedSolid(g, wpSliderX, sy + 4, wpSliderW, 5, 2.5f, 0xFF1D283B);
        // Подсветка зоны near_fade (затемнение при подходе) прямо на шкале!
        if (wp.nearFadeDist() > 0.01) {
            double zEnd = Math.min(maxRange, wp.minDist() + wp.nearFadeDist());
            int zx0 = wpSliderX + (int) Math.round((wp.minDist() / maxRange) * wpSliderW);
            int zx1 = wpSliderX + (int) Math.round((zEnd / maxRange) * wpSliderW);
            if (zx1 > zx0) {
                NanoVgEngine.nvgFillRoundedSolid(g, zx0, sy + 4, zx1 - zx0, 5, 2.0f, 0x99F59E0B);
            }
        }
        int fillW = (int) Math.round((wpSimDist / maxRange) * wpSliderW);
        if (fillW > 0) NanoVgEngine.nvgFillRoundedSolid(g, wpSliderX, sy + 4, fillW, 5, 2.5f, ACCENT);
        int knobX = wpSliderX + Mth.clamp(fillW - 3, 0, Math.max(0, wpSliderW - 6));
        NanoVgEngine.nvgFillRoundedSolid(g, knobX, sy + 1, 6, 11, 2.0f, GOLD);

        String tipLine = tr("Двигайте слайдер — тест затемнения (near_fade) и %distance%",
                "Drag slider to test approach dimming (near_fade) & %distance%");
        g.drawString(font, trimWidth(font, tipLine, w - 12), x + 6, y + h - 10, 0xFF6B7C97, false);
    }

    private static HudOp.Waypoint buildPreviewWaypoint(FeatureEntry fe) {
        String title = trimOrEmpty(fe.props.get("text"));
        String extra = trimOrEmpty(fe.props.get("lines"));
        StringBuilder lbl = new StringBuilder(title);
        if (!extra.isEmpty()) {
            for (String p : extra.split("\\|")) {
                String lp = p.strip();
                if (!lp.isEmpty()) {
                    if (!lbl.isEmpty()) lbl.append('\n');
                    lbl.append(lp);
                }
            }
        }
        int iconW = 14, iconH = 14;
        String isz = trimOrEmpty(fe.props.get("icon_size")).toLowerCase(Locale.ROOT);
        if (isz.contains("x")) {
            String[] sp = isz.split("x", 2);
            iconW = Math.max(4, Math.min(64, parseIntSafe(sp[0], 14)));
            iconH = Math.max(4, Math.min(64, parseIntSafe(sp[1], 14)));
        } else if (!isz.isEmpty()) {
            int n = Math.max(4, Math.min(64, parseIntSafe(isz, 14)));
            iconW = n; iconH = n;
        }
        byte align = switch (trimOrEmpty(fe.props.get("align")).toLowerCase(Locale.ROOT)) {
            case "left" -> (byte) 0;
            case "right" -> (byte) 2;
            default -> (byte) 1;
        };
        int offX = 0, offY = 0;
        String offStr = trimOrEmpty(fe.props.get("offset"));
        if (!offStr.isEmpty()) {
            String[] op = offStr.split("\\s+");
            if (op.length >= 2) { offX = parseIntSafe(op[0], 0); offY = parseIntSafe(op[1], 0); }
            else { offY = parseIntSafe(op[0], 0); }
        }
        int mainCol = parseHexArgb(fe.props.get("color"), 0xFFFFD166);
        int icoCol = parseHexArgb(fe.props.get("icon_color"), 0);
        int bgCol = parseHexArgb(fe.props.get("bg"), HudOp.Waypoint.DEFAULT_BG);
        int brdCol = parseHexArgb(fe.props.get("border"), 0);
        int beamCol = parseHexArgb(fe.props.get("beam_color"), 0);
        return new HudOp.Waypoint(
                fe.id, "", 0, 64, 0,
                lbl.toString(),
                trimOrEmpty(fe.props.get("icon")),
                mainCol,
                !"false".equalsIgnoreCase(fe.props.get("clamp_edge")),
                parseFloatSafe(fe.props.get("max_distance"), 0f),
                iconW, iconH, icoCol,
                trimOrEmpty(fe.props.get("font")),
                parseIntSafe(fe.props.get("font_size"), 0),
                parseFloatSafe(fe.props.get("scale"), 1.0f),
                parseIntSafe(fe.props.get("line_spacing"), 2),
                align,
                !"false".equalsIgnoreCase(fe.props.get("shadow")),
                "true".equalsIgnoreCase(fe.props.get("show_distance")),
                bgCol, brdCol,
                parseIntSafe(fe.props.get("radius"), 3),
                parseIntSafe(fe.props.get("pad"), 3),
                offX, offY,
                parseFloatSafe(fe.props.get("min_distance"), 0f),
                parseFloatSafe(fe.props.get("fade_distance"), 0f),
                "true".equalsIgnoreCase(fe.props.get("distance_scale")),
                trimOrEmpty(fe.props.get("anim")),
                "true".equalsIgnoreCase(fe.props.get("beam")),
                "true".equalsIgnoreCase(fe.props.get("persistent")),
                beamCol,
                parseFloatSafe(fe.props.get("near_fade"), 0f),
                trimOrEmpty(fe.props.get("distance_text")),
                trimOrEmpty(fe.props.get("text_anim")),
                parseFloatSafe(fe.props.get("anim_speed"), 1.0f),
                parseFloatSafe(fe.props.get("anim_strength"), 1.0f),
                !"false".equalsIgnoreCase(fe.props.get("text_anim_loop"))
        );
    }

    /** РЕАЛЬНЫЙ 3D-превью NPC через GuiEntityRenderer (реальная модель игрока, скин, slim/wide, плащ, glow, sneak, взгляд)! */
    private static void renderRealNpcPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                             int x, int y, int w, int h, int mx, int my) {
        draw3dPreviewToolbar(g, font, x, y, w, mx, my, false, false, true);

        String rawSkin = trimOrEmpty(fe.props.get("skin"));
        if (rawSkin.isEmpty()) {
            Minecraft mc = Minecraft.getInstance();
            rawSkin = (mc != null && mc.player != null) ? mc.player.getGameProfile().getName() : "Steve";
        } else if (rawSkin.contains("%player%")) {
            Minecraft mc = Minecraft.getInstance();
            String self = (mc != null && mc.player != null) ? mc.player.getGameProfile().getName() : "Steve";
            rawSkin = rawSkin.replace("%player%", self);
        }
        EntityElement.ModelStyle ms = EntityElement.ModelStyle.byName(fe.props.get("model"));
        if (ms == null) ms = EntityElement.ModelStyle.AUTO;
        boolean look = !"false".equalsIgnoreCase(fe.props.get("look"));
        boolean sneak = "true".equalsIgnoreCase(fe.props.get("sneak"));
        boolean trans = "true".equalsIgnoreCase(fe.props.get("translucent"));

        StringBuilder extra = new StringBuilder();
        extra.append("sktr=").append(trans ? '1' : '0');
        String glow = trimOrEmpty(fe.props.get("glow"));
        if (!glow.isEmpty()) extra.append(";skgl=").append(glow.replace(';', '\u0003'));
        String cape = trimOrEmpty(fe.props.get("cape"));
        if (!cape.isEmpty()) extra.append(";skcp=").append(cape.replace(';', '\u0003'));
        String layer = trimOrEmpty(fe.props.get("layer"));
        if (!layer.isEmpty()) extra.append(";skly=").append(layer.replace(';', '\u0003'));
        int fps = parseIntSafe(fe.props.get("fps"), 0);
        if (fps > 0) extra.append(";skfp=").append(fps);

        String packedAction = ScreenMeta.pack("", false, "", false, "", extra.toString(), "");
        int entW = Math.max(48, w - 16);
        int entH = Math.max(64, h - 42);
        int entX = x + 8 + Math.round(pvPanX);
        int entY = y + 22 + Math.round(pvPanY);
        float entScale = Math.max(18f, Math.min(entW, entH) * 0.38f * pvZoom);

        if (pvLightTest && !glow.isEmpty()) {
            drawLightHalo(g, x + w * 0.5f + pvPanX, y + h * 0.52f + pvPanY, Math.min(w, h) * 0.32f, 0x38BDF8, 0.7f);
        }

        // Имя над головой NPC (с реальными цветами & / HEX!)
        String named = trimOrEmpty(fe.props.get("named"));
        if (!named.isEmpty()) {
            String colored = ElementRenderer.placeholders(named, null, 0, 0).replace('&', '\u00a7');
            int nw = NanoVgEngine.measureWidth(font, "", 0, colored) + 10;
            int nx = x + (w - nw) / 2 + Math.round(pvPanX);
            NanoVgEngine.nvgFillRoundedSolid(g, nx, y + 22, nw, 13, 3.0f, 0xAA000000);
            NanoVgEngine.drawTextLine(g, font, "", 0, colored, nx + 5, y + 25, TEXT, true);
        }

        Layout layout = new Layout(entX, entY, entW, entH, Anchor.TOP_LEFT, 0xFFFFFFFF, 0);
        EntityElement npcEl = new EntityElement(
                layout, true, rawSkin, rawSkin, ms, true,
                entScale, pvYaw, pvPitch, 0f,
                0f,
                (look && !pvDraggingOrbit && !pvDraggingPan && !pvAutoSpin) ? EntityElement.LookMode.CURSOR : EntityElement.LookMode.NONE,
                0, 0, false, false, sneak, false, false,
                "", "", packedAction);

        g.enableScissor(x + 2, y + 20, x + w - 2, y + h - 18);
        try {
            GuiEntityRenderer.render(g, npcEl, lastAreaX + lastAreaW, lastAreaY + lastAreaH, mx, my);
        } catch (Throwable ignored) {
            Lighting.setupForFlatItems();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        } finally {
            g.disableScissor();
        }
        if (pvLightTest) {
            String badge = glow.isEmpty()
                    ? tr("🌙 Ночь (без glow-слоя)", "🌙 Night (no glow layer)")
                    : tr("🌙 Ночь · glow активен", "🌙 Night · glow active");
            drawLightStatusBadge(g, font, x + 6, y + 22, w - 12, badge, !glow.isEmpty() ? 0xFF38BDF8 : MUTED);
        }

        String hint = tr("ЛКМ: вращать · ПКМ: двигать · Колесо: зум", "LMB: rotate · RMB: pan · Wheel: zoom");
        g.drawString(font, trimWidth(font, hint, w - 12), x + 6, y + h - 13, MUTED, false);
    }

    /** РЕАЛЬНЫЙ 3D-превью Моба (GeckoLib модель + клипы анимаций + 3D-хитбокс width×height×scale, либо 3D-сущность). */
    private static void renderRealEntityPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                                int x, int y, int w, int h, int mx, int my) {
        String modelSpec = trimOrEmpty(fe.props.get("model"));
        String texSpec = trimOrEmpty(fe.props.get("texture"));
        String animSpec = trimOrEmpty(fe.props.get("animation"));
        float ew = Math.max(0.1f, parseFloatSafe(fe.props.get("width"), 0.8f));
        float eh = Math.max(0.1f, parseFloatSafe(fe.props.get("height"), 1.9f));
        float sc = Math.max(0.1f, parseFloatSafe(fe.props.get("scale"), 1.0f));
        boolean glowOn = !"false".equalsIgnoreCase(fe.props.get("glow"));

        String effModelSpec = qualifyWithNamespace(modelSpec, fe.namespace);
        GeoModelData.GeoModel geoModel = effModelSpec.isEmpty() ? null : GeoRenderer.resolveModel(effModelSpec);
        if (geoModel == null && !modelSpec.isEmpty()) geoModel = GeoRenderer.resolveModel(modelSpec);
        GeoModelData.AnimationFile animFile = resolveEntityOrItemAnims(qualifyWithNamespace(animSpec, fe.namespace), effModelSpec);
        List<String> clips = animFile != null ? new ArrayList<>(animFile.clips().keySet()) : List.of();
        GeoModelData.AnimationClip activeClip = pickPreviewClip(animFile, clips, fe.props.getOrDefault("idle_animation", "idle"));

        int clipBarH = !clips.isEmpty() ? 18 : 0;
        draw3dPreviewToolbar(g, font, x, y, w, mx, my, !clips.isEmpty(), true, true);

        int vpY = y + 22;
        int vpH = Math.max(64, h - 22 - 18 - clipBarH);
        float[] hitbox = new float[]{-ew * sc * 0.5f, 0f, -ew * sc * 0.5f, ew * sc * 0.5f, eh * sc, ew * sc * 0.5f};
        LightPreviewSpec lightSpec = pvLightTest
                ? new LightPreviewSpec(true, 0, 0, 0f, 1.0f, glowOn)
                : LightPreviewSpec.DAY;

        g.enableScissor(x + 2, vpY, x + w - 2, vpY + vpH);
        if (geoModel != null) {
            String effTexSpec = texSpec.isEmpty() ? null : qualifyWithNamespace(texSpec, fe.namespace);
            ResourceLocation tex = GeoRenderer.resolveTexture(effTexSpec, effModelSpec, "entity");
            ResourceLocation glow = glowOn ? GeoRenderer.resolveGlowTexture(effTexSpec, effModelSpec, "entity") : null;
            renderEmbeddedGeo3d(g, geoModel, activeClip, pvAnimTimeSec, tex, glow, sc, List.of(hitbox), lightSpec, x + 2, vpY, w - 4, vpH);
            if (pvLightTest) {
                String badge = glow != null
                        ? tr("🌙 Ночь · glowmask активен", "🌙 Night · glowmask active")
                        : tr("🌙 Ночь (нет *_glowmask.png)", "🌙 Night (no *_glowmask.png)");
                drawLightStatusBadge(g, font, x + 6, vpY + 3, w - 12, badge, glow != null ? GREEN : MUTED);
            }
        } else {
            renderEmbeddedHitboxOnly3d(g, hitbox, 0xFFF87171, x + 2, vpY, w - 4, vpH);
            String noGeo = modelSpec.isEmpty()
                    ? tr("Укажите model (.geo.json) для 3D-модели · показан 3D-хитбокс", "Set model (.geo.json) for 3D model · showing 3D hitbox")
                    : tr("Модель не найдена: ", "Model not found: ") + shortTail(modelSpec, 22);
            g.drawString(font, trimWidth(font, noGeo, w - 16), x + 8, vpY + 4, MUTED, false);
        }
        String seatsSpec = trimOrEmpty(fe.props.get("seats"));
        boolean isVehicle = "vehicle".equalsIgnoreCase(trimOrEmpty(fe.props.get("ai"))) || !seatsSpec.isEmpty();
        if (isVehicle) {
            List<com.scriptcraft.script.parser.EntityDefinition.SeatDef> seatList =
                    com.scriptcraft.script.parser.EntityDefinition.decodeSeats(seatsSpec);
            if (seatList.isEmpty()) {
                seatList = List.of(new com.scriptcraft.script.parser.EntityDefinition.SeatDef(
                        "driver", 0.0f, parseFloatSafe(fe.props.get("mount_y"), 0.5f), 0.0f, true, false, ""));
            }
            float mh = geoModel != null ? Math.max(1.0f, geoModel.visibleBoundsHeight * sc) : Math.max(1.0f, eh * sc);
            float seatScale = Math.min((w - 4) * 0.42f, (vpH * 0.64f) / Math.max(1.0f, mh * 0.72f)) * pvZoom;
            float scx = (x + 2) + (w - 4) * 0.5f + pvPanX;
            float scy = vpY + vpH * 0.54f + pvPanY;
            for (int si = 0; si < seatList.size(); si++) {
                var seat = seatList.get(si);
                float[] sp = project3d((float) seat.x(), (float) seat.y() - mh * 0.36f, (float) seat.z(), scx, scy, seatScale * 1.05f);
                int sx = (int) sp[0], sy = (int) sp[1];
                int col = seat.canSteer() ? GOLD : (seat.canShoot() ? 0xFF38BDF8 : ACCENT);
                String tag = seat.canSteer() ? "D" : (seat.canShoot() ? "G" + (si + 1) : "P" + (si + 1));
                int tw = font.width(tag) + 6;
                NanoVgEngine.nvgFillRoundedSolid(g, sx - tw * 0.5f, sy - 6f, tw, 12f, 4f, 0xCC0B1220);
                NanoVgEngine.nvgStrokeRoundedRect(g, sx - tw * 0.5f, sy - 6f, tw, 12f, 4f, 1f, col, col);
                g.drawString(font, tag, sx - tw / 2 + 3, sy - 4, col, false);
            }
        }
        g.disableScissor();

        if (!clips.isEmpty()) {
            String autoLbl = tr("✨ Авто-клипы", "✨ Auto-clips");
            int autoW = font.width(autoLbl) + 10;
            drawClipChipsBar(g, font, clips, activeClip != null ? activeClip.name() : "", x + 6, vpY + vpH + 2, Math.max(40, w - 16 - autoW), mx, my);
            addBtn(g, font, nonUiHits, mx, my, x + w - autoW - 6, vpY + vpH + 2, autoW, 14, autoLbl, "act:entity_autoclips",
                    tr("Автоматически заполнить idle / walk / attack / death / spawn из .animation.json",
                            "Auto-map idle / walk / attack / death / spawn clips from .animation.json"), false, GOLD);
        }

        String geoTag = geoModel != null
                ? ("GeckoLib (" + geoModel.bonesByName.size() + "b" + (clips.isEmpty() ? "" : "/" + clips.size() + "c") + ")")
                : tr("Без Geo", "No Geo");
        String stats = geoTag + " · AI:" + fe.props.getOrDefault("ai", "hostile")
                + " · HP " + fe.props.getOrDefault("health", "20")
                + " · " + trimNum(ew * sc) + "×" + trimNum(eh * sc) + "m";
        g.drawString(font, trimWidth(font, stats, w - 12), x + 6, y + h - 13, MUTED, false);
    }

    /** РЕАЛЬНЫЙ 3D-превью Блока (GeckoLib + анимации, обычные Minecraft JSON-модели и blockstates, формы cube/slab/stairs/pane/slope, точный автохитбокс и тест освещения). */
    private static void renderRealBlockPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                               int x, int y, int w, int h, int mx, int my) {
        String modelSpec = trimOrEmpty(fe.props.get("model"));
        String texSpec = trimOrEmpty(fe.props.get("texture"));
        String animSpec = trimOrEmpty(fe.props.get("animation"));
        String shape = trimOrEmpty(fe.props.getOrDefault("shape", "cube")).toLowerCase(Locale.ROOT);
        if (shape.isEmpty()) shape = "cube";
        float sc = Math.max(0.1f, parseFloatSafe(fe.props.get("scale"), 1.0f));
        boolean glowOn = "true".equalsIgnoreCase(fe.props.get("glow"));
        String fullId = fe.fullId();
        String ns = fe.namespace;

        // 1) Резолвим 3D-модель: сперва проверяем явную Geo или Minecraft JSON, затем автопоиск для обычного блока (models/block, blockstates, models/custom)!
        GeoModelData.GeoModel geoModel = null;
        JsonModel3d.ParsedMcModel mcModel = null;
        boolean isSyntheticModel = false;
        String resolvedGeoSpec = "";

        if (!modelSpec.isEmpty()) {
            String lowM = modelSpec.toLowerCase(Locale.ROOT);
            boolean clearlyMcJson = (lowM.endsWith(".json") && !lowM.endsWith(".geo.json"))
                    || lowM.contains("models/") || lowM.contains("block/") || lowM.contains("custom/");
            if (!clearlyMcJson) {
                String qSpec = qualifyWithNamespace(modelSpec, ns);
                geoModel = GeoRenderer.resolveModel(qSpec);
                if (geoModel != null) {
                    resolvedGeoSpec = qSpec;
                } else {
                    geoModel = GeoRenderer.resolveModel(modelSpec);
                    if (geoModel != null) resolvedGeoSpec = modelSpec;
                }
            }
            if (geoModel == null) {
                mcModel = JsonModel3d.resolveBlockMcModel(fullId, modelSpec, ns);
            }
            if (geoModel == null && mcModel == null && clearlyMcJson) {
                String qSpec = qualifyWithNamespace(modelSpec, ns);
                geoModel = GeoRenderer.resolveModel(qSpec);
                if (geoModel != null) resolvedGeoSpec = qSpec;
            }
        } else {
            // Обычный (не-Geo) блок без явного model: — ищем assets/<ns>/models/block/<id>.json, blockstates/<id>.json, models/custom/<id>.json
            if ("cube".equals(shape)) {
                mcModel = JsonModel3d.resolveBlockMcModel(fullId, null, ns);
                if (mcModel != null && !texSpec.isEmpty() && mcModel.parentSpec().toLowerCase(Locale.ROOT).contains("cube_all")) {
                    String ovTex = JsonModel3d.resolveBlockTextureSpec(fullId, texSpec, ns);
                    if (ovTex != null) mcModel = JsonModel3d.withTextureOverride(mcModel, ovTex);
                }
            }
            if (mcModel == null && !animSpec.isEmpty()) {
                geoModel = GeoRenderer.resolveModel(fullId);
                if (geoModel != null) resolvedGeoSpec = fullId;
            }
        }

        if (geoModel == null && mcModel == null) {
            String effTex = JsonModel3d.resolveBlockTextureSpec(fullId, texSpec, ns);
            if (effTex == null && !"cube".equals(shape)) {
                // Если для блока есть JSON-модель, заимствуем её первую текстуру для отображения формы slab/stairs/pane/slope!
                JsonModel3d.ParsedMcModel baseJson = JsonModel3d.resolveBlockMcModel(fullId, null, ns);
                if (baseJson != null && !baseJson.textures().isEmpty()) {
                    for (String tv : baseJson.textures().values()) {
                        if (tv != null && !tv.isBlank() && !tv.startsWith("#")) {
                            effTex = tv;
                            break;
                        }
                    }
                }
            }
            mcModel = JsonModel3d.syntheticBlockShape(shape, effTex);
            isSyntheticModel = true;
        }

        GeoModelData.AnimationFile animFile = geoModel != null
                ? resolveEntityOrItemAnims(qualifyWithNamespace(animSpec, ns), resolvedGeoSpec) : null;
        List<String> clips = animFile != null ? new ArrayList<>(animFile.clips().keySet()) : List.of();
        GeoModelData.AnimationClip activeClip = pickPreviewClip(animFile, clips, fe.props.getOrDefault("idle_animation", "idle"));

        int clipBarH = !clips.isEmpty() ? 18 : 0;
        draw3dPreviewToolbar(g, font, x, y, w, mx, my, !clips.isEmpty(), true, true);

        int vpY = y + 22;
        int vpH = Math.max(64, h - 22 - 18 - clipBarH);
        String rawHitbox = trimOrEmpty(fe.props.get("hitbox"));
        List<float[]> hitboxes = resolveBlockPreviewHitboxes(rawHitbox, shape, geoModel, sc, isSyntheticModel ? null : mcModel);

        int lightLv = Mth.clamp(parseIntSafe(fe.props.get("light"), 0), 0, 15);
        int rgbLight = parseHexArgb(fe.props.get("light_color"), 0) & 0x00FFFFFF;
        float lightRad = parseFloatSafe(fe.props.get("light_radius"), 0f);
        float lightInt = parseFloatSafe(fe.props.get("light_intensity"), 1.0f);
        LightPreviewSpec lightSpec = new LightPreviewSpec(pvLightTest, lightLv, rgbLight, lightRad, lightInt, glowOn);

        // Аура цветного/обычного света за моделью (в режиме «Тест света» — яркая многослойная засветка!)
        if (lightSpec.emitsLight()) {
            float auraCx = x + w * 0.5f + pvPanX;
            float auraCy = vpY + vpH * 0.54f + pvPanY;
            float baseR = Math.min(w, vpH) * (pvLightTest ? 0.44f : 0.30f)
                    * Mth.clamp(0.65f + (lightSpec.effectiveRadius() / 20f) * 0.65f, 0.55f, 1.35f)
                    * Mth.clamp(pvZoom, 0.6f, 1.6f);
            float strength = pvLightTest ? Mth.clamp(0.35f + lightSpec.brightness01() * 0.65f, 0.25f, 1.0f) : 0.32f;
            drawLightHalo(g, auraCx, auraCy, baseR, lightSpec.effectiveRgb(), strength);
        }

        g.enableScissor(x + 2, vpY, x + w - 2, vpY + vpH);
        if (geoModel != null) {
            String effTexSpec = texSpec.isEmpty() ? null : qualifyWithNamespace(texSpec, ns);
            ResourceLocation tex = GeoRenderer.resolveTexture(effTexSpec, resolvedGeoSpec, "block");
            ResourceLocation glow = glowOn ? GeoRenderer.resolveGlowTexture(effTexSpec, resolvedGeoSpec, "block") : null;
            renderEmbeddedGeo3d(g, geoModel, activeClip, pvAnimTimeSec, tex, glow, sc, hitboxes, lightSpec, x + 2, vpY, w - 4, vpH);
        } else if (mcModel != null) {
            renderEmbeddedMc3d(g, mcModel, hitboxes, lightSpec, x + 2, vpY, w - 4, vpH);
        }
        if (pvLightTest) {
            String badge;
            int badgeCol;
            if (lightSpec.emitsLight()) {
                String hex = String.format(Locale.ROOT, "#%06X", lightSpec.effectiveRgb());
                badge = tr("🌙 Свет: ", "🌙 Light: ") + lightLv
                        + (rgbLight != 0 ? (" · " + hex) : "")
                        + " · R=" + trimNum(lightSpec.effectiveRadius())
                        + (Math.abs(lightSpec.effectiveIntensity() - 1f) > 0.05f ? (" · ×" + trimNum(lightSpec.effectiveIntensity())) : "")
                        + (glowOn ? " · glow" : "");
                badgeCol = 0xFF000000 | lightSpec.effectiveRgb();
            } else if (glowOn) {
                badge = tr("🌙 Ночь · light: 0 · glow активен", "🌙 Night · light: 0 · glow active");
                badgeCol = GOLD;
            } else {
                badge = tr("🌙 Ночь · темно (light: 0)", "🌙 Night · dark (light: 0)");
                badgeCol = MUTED;
            }
            drawLightStatusBadge(g, font, x + 6, vpY + 3, w - 12, badge, badgeCol);
        }
        g.disableScissor();

        if (!clips.isEmpty()) {
            drawClipChipsBar(g, font, clips, activeClip != null ? activeClip.name() : "", x + 6, vpY + vpH + 2, w - 12, mx, my);
        }

        String mdlTag = geoModel != null ? "Geo" : (!isSyntheticModel ? "JSON" : shape);
        String hbTag = "auto".equalsIgnoreCase(rawHitbox)
                ? (" · hb:auto(" + hitboxes.size() + ")")
                : (!rawHitbox.isEmpty() ? (" · hb:" + hitboxes.size()) : "");
        String info = mdlTag + " · " + fe.props.getOrDefault("render", "solid")
                + hbTag
                + (lightLv > 0 ? (" · light:" + lightLv) : "")
                + tr(" · ПКМ: двигать", " · RMB: pan");
        g.drawString(font, trimWidth(font, info, w - 12), x + 6, y + h - 13, MUTED, false);
    }

    /** РЕАЛЬНЫЙ превью Предмета (3D Geo + анимации / 3D JSON / реальная PNG-текстура или ItemStack + тултип Minecraft). */
    private static void renderRealItemPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                              int x, int y, int w, int h, int mx, int my) {
        String modelSpec = trimOrEmpty(fe.props.get("model"));
        String texSpec = trimOrEmpty(fe.props.get("texture"));
        String animSpec = trimOrEmpty(fe.props.get("animation"));
        float sc = Math.max(0.1f, parseFloatSafe(fe.props.get("scale"), 1.0f));
        boolean glowOn = "true".equalsIgnoreCase(fe.props.get("glow"));
        String fullId = fe.fullId();
        String ns = fe.namespace;

        GeoModelData.GeoModel geoModel = null;
        String resolvedGeoSpec = "";
        JsonModel3d.ParsedMcModel mcModel = null;

        if (!modelSpec.isEmpty()) {
            String lowM = modelSpec.toLowerCase(Locale.ROOT);
            boolean clearlyMcJson = (lowM.endsWith(".json") && !lowM.endsWith(".geo.json"))
                    || lowM.contains("models/") || lowM.contains("item/") || lowM.contains("block/");
            if (!clearlyMcJson) {
                String qSpec = qualifyWithNamespace(modelSpec, ns);
                geoModel = GeoRenderer.resolveModel(qSpec);
                if (geoModel != null) resolvedGeoSpec = qSpec;
                else {
                    geoModel = GeoRenderer.resolveModel(modelSpec);
                    if (geoModel != null) resolvedGeoSpec = modelSpec;
                }
            }
            if (geoModel == null) {
                mcModel = JsonModel3d.resolveMcModel(modelSpec, "item", ns);
            }
        } else {
            // Автопоиск 3D JSON-модели предмета (если это полноценная 3D-модель, а не плоский item/generated)
            JsonModel3d.ParsedMcModel autoItem = JsonModel3d.resolveMcModel(fullId, "item", ns);
            if (autoItem != null && !autoItem.parentSpec().toLowerCase(Locale.ROOT).contains("item/generated")
                    && !autoItem.parentSpec().toLowerCase(Locale.ROOT).contains("item/handheld")
                    && !autoItem.elements().isEmpty()
                    && !"item_layer0".equals(autoItem.elements().get(0).name())) {
                mcModel = autoItem;
            }
        }

        GeoModelData.AnimationFile animFile = geoModel != null
                ? resolveEntityOrItemAnims(qualifyWithNamespace(animSpec, ns), resolvedGeoSpec) : null;
        List<String> clips = animFile != null ? new ArrayList<>(animFile.clips().keySet()) : List.of();
        String prefClip = !trimOrEmpty(fe.props.get("idle_animation")).isEmpty()
                ? fe.props.get("idle_animation") : fe.props.getOrDefault("hold_geo_animation", "idle");
        GeoModelData.AnimationClip activeClip = pickPreviewClip(animFile, clips, prefClip);

        if (geoModel != null || mcModel != null) {
            int clipBarH = !clips.isEmpty() ? 18 : 0;
            draw3dPreviewToolbar(g, font, x, y, w, mx, my, !clips.isEmpty(), false, true);
            int vpY = y + 22;
            int vpH = Math.max(64, h - 22 - 18 - clipBarH);
            int rgbLight = parseHexArgb(fe.props.get("light_color"), 0) & 0x00FFFFFF;
            float lightRad = parseFloatSafe(fe.props.get("light_radius"), 0f);
            float lightInt = parseFloatSafe(fe.props.get("light_intensity"), 1.0f);
            LightPreviewSpec lightSpec = new LightPreviewSpec(pvLightTest, rgbLight != 0 ? 12 : 0, rgbLight, lightRad, lightInt, glowOn);
            if (lightSpec.emitsLight()) {
                drawLightHalo(g, x + w * 0.5f + pvPanX, vpY + vpH * 0.54f + pvPanY,
                        Math.min(w, vpH) * (pvLightTest ? 0.42f : 0.28f), lightSpec.effectiveRgb(),
                        pvLightTest ? 0.85f : 0.30f);
            }
            g.enableScissor(x + 2, vpY, x + w - 2, vpY + vpH);
            if (geoModel != null) {
                String effTexSpec = texSpec.isEmpty() ? null : qualifyWithNamespace(texSpec, ns);
                ResourceLocation tex = GeoRenderer.resolveTexture(effTexSpec, resolvedGeoSpec, "item");
                ResourceLocation glow = glowOn ? GeoRenderer.resolveGlowTexture(effTexSpec, resolvedGeoSpec, "item") : null;
                renderEmbeddedGeo3d(g, geoModel, activeClip, pvAnimTimeSec, tex, glow, sc, null, lightSpec, x + 2, vpY, w - 4, vpH);
            } else {
                renderEmbeddedMc3d(g, mcModel, null, lightSpec, x + 2, vpY, w - 4, vpH);
            }
            if (pvLightTest) {
                String badge = lightSpec.emitsLight()
                        ? tr("🌙 Свет предмета · ", "🌙 Item Light · ") + String.format(Locale.ROOT, "#%06X", lightSpec.effectiveRgb())
                        : (glowOn ? tr("🌙 Ночь · glow активен", "🌙 Night · glow active") : tr("🌙 Ночь · темно", "🌙 Night · dark"));
                drawLightStatusBadge(g, font, x + 6, vpY + 3, w - 12, badge,
                        lightSpec.emitsLight() ? (0xFF000000 | lightSpec.effectiveRgb()) : (glowOn ? GOLD : MUTED));
            }
            g.disableScissor();
            if (!clips.isEmpty()) {
                drawClipChipsBar(g, font, clips, activeClip != null ? activeClip.name() : "", x + 6, vpY + vpH + 2, w - 12, mx, my);
            }
            String info = fe.props.getOrDefault("type", "item") + " · " + fe.props.getOrDefault("rarity", "common")
                    + (geoModel != null ? " · 3D Geo" : " · 3D JSON")
                    + tr(" · ПКМ: двигать", " · RMB: pan");
            g.drawString(font, trimWidth(font, info, w - 12), x + 6, y + h - 13, MUTED, false);
            return;
        }

        // 2D-предмет: рисуем реальную загруженную PNG-текстуру (с учётом namespace!) или ItemStack из реестра + тултип Minecraft
        int slotSize = 52;
        int sx = x + 14;
        int sy = y + Math.max(10, (h - slotSize) / 2 - 6);
        NanoVgEngine.nvgFillRoundedSolid(g, sx, sy, slotSize, slotSize, 6.0f, 0xFF141C2B);
        NanoVgEngine.nvgStrokeRoundedRect(g, sx, sy, slotSize, slotSize, 6.0f, 1.0f, FeatureKind.ITEM.color, FeatureKind.ITEM.color);

        boolean drew = false;
        String effTex = !texSpec.isEmpty() ? qualifyWithNamespace(texSpec, ns) : fullId;
        ResourceLocation rl = GeoRenderer.resolveTexture(effTex, fullId, "item");
        if (rl != null && !"textures/misc/unknown_server.png".equals(rl.getPath())) {
            ClientResources.ensureGuiTexture(rl);
            Minecraft mc = Minecraft.getInstance();
            boolean exists = ClientResources.ensureDynamicTextureFromPath("assets/" + rl.getNamespace() + "/" + rl.getPath(), null) != null
                    || (mc != null && mc.getResourceManager() != null && mc.getResourceManager().getResource(rl).isPresent());
            if (exists) {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                g.blit(rl, sx + 6, sy + 6, 40, 40, 0f, 0f, 1, 1, 1, 1);
                drew = true;
            }
        }
        if (!drew) {
            ResourceLocation irl = ResourceLocation.tryParse(fullId.toLowerCase(Locale.ROOT));
            if (irl != null && ForgeRegistries.ITEMS.containsKey(irl)) {
                Item it = ForgeRegistries.ITEMS.getValue(irl);
                if (it != null) {
                    g.pose().pushPose();
                    g.pose().translate(sx + slotSize / 2f, sy + slotSize / 2f, 0f);
                    g.pose().scale(2.4f, 2.4f, 1f);
                    g.renderItem(new ItemStack(it), -8, -8);
                    g.pose().popPose();
                    drew = true;
                }
            }
        }
        if (!drew) {
            g.drawString(font, "?", sx + slotSize / 2 - 2, sy + slotSize / 2 - 4, MUTED, false);
        }

        // Карточка тултипа Minecraft справа от иконки
        int tx = sx + slotSize + 10;
        int tw = Math.max(70, x + w - tx - 10);
        int th = Math.min(h - 24, 92);
        int ty = y + Math.max(8, (h - th) / 2 - 4);
        String rarity = fe.props.getOrDefault("rarity", "common").toLowerCase(Locale.ROOT);
        int rarCol = switch (rarity) {
            case "uncommon" -> 0xFFFFFF55;
            case "rare" -> 0xFF55FFFF;
            case "epic" -> 0xFFFF55FF;
            default -> 0xFFFFFFFF;
        };
        NanoVgEngine.nvgFillRoundedSolid(g, tx, ty, tw, th, 5.0f, 0xF010081A);
        NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty, tw, th, 5.0f, 1.1f, 0xCC5018B8, 0xCC280864);
        String dispName = ElementRenderer.placeholders(fe.props.getOrDefault("name", fe.id), null, 0, 0).replace('&', '\u00a7');
        NanoVgEngine.drawTextLine(g, font, "", 0, trimWidth(font, dispName, tw - 14), tx + 7, ty + 7, rarCol, true);
        int ly = ty + 20;
        String lore = trimOrEmpty(fe.props.get("lore"));
        if (!lore.isEmpty()) {
            for (String l : lore.split("\\|")) {
                if (ly + 10 > ty + th - 16) break;
                String cl = ElementRenderer.placeholders(l.strip(), null, 0, 0).replace('&', '\u00a7');
                NanoVgEngine.drawTextLine(g, font, "", 0, trimWidth(font, cl, tw - 14), tx + 7, ly, 0xFFAA88CC, false);
                ly += 10;
            }
        }
        String meta = fe.props.getOrDefault("type", "item") + " · stack " + fe.props.getOrDefault("stack_size", "64")
                + (!trimOrEmpty(fe.props.get("damage")).isEmpty() ? " · DMG " + fe.props.get("damage") : "")
                + (parseIntSafe(fe.props.get("defense"), 0) > 0 ? " · DEF " + fe.props.get("defense") : "");
        g.drawString(font, trimWidth(font, meta, tw - 14), tx + 7, ty + th - 13, MUTED, false);

        String tip = tr("Укажите model (.geo.json / .json) для 3D-превью или texture (.png)",
                "Set model (.geo.json / .json) for 3D preview or texture (.png)");
        g.drawString(font, trimWidth(font, tip, w - 12), x + 6, y + h - 13, 0xFF6B7C97, false);
    }

    /** Визуальный 3D-превью Региона + кнопка запуска свободной 3D-камеры прямо в мире без команд и палок! */
    private static void renderRealRegionPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                                int x, int y, int w, int h, int mx, int my) {
        String shape = RegionDefinition.normalizeShape(fe.props.getOrDefault("shape", "cuboid"));
        int col = parseHexArgb(fe.props.get("color"), 0xFF38BDF8);
        if (col == 0) col = 0xFF38BDF8;

        // Верхняя панель с главной кнопкой 3D-камеры выделения в мире!
        int bx = x + 6, by = y + 4;
        String camLbl = w < 250 ? tr("🎥 3D-камера", "🎥 3D Pick") : tr("🎥 Выделить в мире (3D-камера)", "🎥 Pick in World (3D Cam)");
        int camW = Math.min(w - 64, font.width(camLbl) + 12);
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, camW, 16, trimWidth(font, camLbl, camW - 8), "act:region_freecam",
                tr("Отцепить камеру от игрока и выделить регион мышью прямо в мире (без команд и палок!)",
                        "Detach free 3D camera from player and pick region bounds right in the world (no commands/wands!)"),
                true, ACCENT) + 3;
        String meLbl = tr("⊕ Вокруг", "⊕ Here");
        int meW = font.width(meLbl) + 8;
        if (bx + meW <= x + w - 42) {
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, meW, 16, meLbl, "act:region_here",
                    tr("Задать регион ±10 блоков вокруг текущей позиции игрока", "Set region ±10 blocks around player"), false, GREEN) + 3;
        }
        addBtn(g, font, nonUiHits, mx, my, x + w - 40, by, 16, 16, "", "pv:spin",
                tr("Автовращение", "Auto-spin"), pvAutoSpin, ACCENT);
        StudioIcons.drawReload(g, x + w - 32.0f, by + 8.0f, 10.0f, pvAutoSpin ? GOLD : TEXT);
        addBtn(g, font, nonUiHits, mx, my, x + w - 22, by, 16, 16, "", "pv:reset",
                tr("Сброс камеры", "Reset camera"), false, 0);
        StudioIcons.drawRestore(g, x + w - 14.0f, by + 8.0f, 10.0f, TEXT);

        // Вьюпорт 3D-каркаса (cuboid / sphere / cylinder / global)
        List<String> atmosChips = new ArrayList<>();
        if (!trimOrEmpty(fe.props.get("fog_color")).isEmpty()) atmosChips.add("fog:" + fe.props.get("fog_color"));
        if (!trimOrEmpty(fe.props.get("sky_color")).isEmpty()) atmosChips.add("sky:" + fe.props.get("sky_color"));
        String wthr = trimOrEmpty(fe.props.get("weather"));
        if (!wthr.isEmpty() && !"inherit".equalsIgnoreCase(wthr)) atmosChips.add("w:" + wthr);
        if (parseFloatSafe(fe.props.get("vignette"), 0f) > 0.001f) atmosChips.add("vig:" + fe.props.get("vignette"));
        if (parseFloatSafe(fe.props.get("blur"), 0f) > 0.001f) atmosChips.add("blur:" + fe.props.get("blur"));
        if (parseFloatSafe(fe.props.get("grain"), 0f) > 0.001f) atmosChips.add("grain:" + fe.props.get("grain"));
        if (parseFloatSafe(fe.props.get("glitch"), 0f) > 0.001f) atmosChips.add("glitch:" + fe.props.get("glitch"));
        for (String key : List.of("shake", "sway", "pulse", "wave")) {
            if (parseFloatSafe(fe.props.get(key), 0f) > 0.001f) atmosChips.add(key + ":" + fe.props.get(key));
        }
        if (!trimOrEmpty(fe.props.get("color_tint")).isEmpty()) atmosChips.add("tint:" + fe.props.get("color_tint"));
        if (parseIntSafe(fe.props.get("time"), -1) >= 0) atmosChips.add("t:" + fe.props.get("time"));

        int vpY = y + 23;
        int bottomH = atmosChips.isEmpty() ? 38 : 52;
        int vpH = Math.max(54, h - 23 - bottomH);
        if (RegionDefinition.GLOBAL.equals(shape) || RegionDefinition.GLOBAL_ID.equalsIgnoreCase(fe.id)) {
            int cx = x + w / 2, cy = vpY + vpH / 2;
            int fogC = parseHexArgb(fe.props.get("fog_color"), 0xFF1E293B);
            int skyC = parseHexArgb(fe.props.get("sky_color"), 0xFF0F172A);
            NanoVgEngine.nvgFillRoundedGradient(g, x + 6, vpY + 2, w - 12, vpH - 4, 6f, skyC, fogC, false);
            NanoVgEngine.nvgStrokeRoundedRect(g, x + 6, vpY + 2, w - 12, vpH - 4, 6f, 1f, 0xFF94A3B8, 0xFF475569);
            String title = tr("🌍 Глобальный регион (__global__)", "🌍 Global Region (__global__)");
            g.drawString(font, title, cx - font.width(title) / 2, cy - 14, 0xFFF8FAFC, true);
            String sub = tr("Распространяется на весь мир · Наследуется дочерними зонами",
                    "Applies to entire world · Inherited by child regions");
            g.drawString(font, trimWidth(font, sub, w - 24), cx - font.width(trimWidth(font, sub, w - 24)) / 2, cy + 2, 0xFFCBD5E1, false);
        } else {
            g.enableScissor(x + 2, vpY, x + w - 2, vpY + vpH);
            renderRegionWireframe3d(g, shape, fe, col, x + 2, vpY, w - 4, vpH);
            g.disableScissor();
        }

        // Отображение размеров и формы в углу вьюпорта
        String dimStr;
        if (RegionDefinition.GLOBAL.equals(shape) || RegionDefinition.GLOBAL_ID.equalsIgnoreCase(fe.id)) {
            dimStr = "GLOBAL · " + fe.props.getOrDefault("world", "any") + " · p" + fe.props.getOrDefault("priority", "-1000");
        } else if (RegionDefinition.CUBOID.equals(shape)) {
            int[] p1 = parseVec3Int(fe.props.get("pos1"), 0, 60, 0);
            int[] p2 = parseVec3Int(fe.props.get("pos2"), 10, 80, 10);
            int dx = Math.abs(p2[0] - p1[0]) + 1, dy = Math.abs(p2[1] - p1[1]) + 1, dz = Math.abs(p2[2] - p1[2]) + 1;
            dimStr = "CUBOID · " + dx + "×" + dy + "×" + dz + " (" + (long) dx * dy * dz + " blk)";
        } else if (RegionDefinition.SPHERE.equals(shape)) {
            dimStr = "SPHERE · R=" + fe.props.getOrDefault("radius", "15") + "m";
        } else {
            dimStr = "CYLINDER · R=" + fe.props.getOrDefault("radius", "15")
                    + " · Y=" + fe.props.getOrDefault("min_y", "60") + ".." + fe.props.getOrDefault("max_y", "90");
        }
        g.drawString(font, trimWidth(font, dimStr, w - 16), x + 8, vpY + 4, col, false);

        // Нижняя строка: активные флаги защиты цветными чипами
        int chipY = vpY + vpH + 4;
        int cx = x + 6;
        int drawn = 0;
        for (String fk : RegionDefinition.ALL_FLAGS) {
            String fv = trimOrEmpty(fe.props.get(fk)).toLowerCase(Locale.ROOT);
            if (!"true".equals(fv) && !"false".equals(fv)) continue;
            boolean allow = "true".equals(fv);
            String tag = fk + ":" + (allow ? "✓" : "✕");
            int tw = font.width(tag) + 8;
            if (cx + tw > x + w - 6) break;
            int bg = allow ? 0x4422C55E : 0x44EF4444;
            int brd = allow ? GREEN : RED;
            NanoVgEngine.nvgFillRoundedSolid(g, cx, chipY, tw, 13, 3.0f, bg);
            NanoVgEngine.nvgStrokeRoundedRect(g, cx, chipY, tw, 13, 3.0f, 0.8f, brd, brd);
            g.drawString(font, tag, cx + 4, chipY + 3, allow ? GREEN : RED, false);
            cx += tw + 3;
            drawn++;
        }
        if (drawn == 0) {
            g.drawString(font, tr("Флаги: по умолчанию (все разрешены)", "Flags: default (all inherited)"), x + 6, chipY + 2, MUTED, false);
        }
        if (!atmosChips.isEmpty()) {
            int acx = x + 6, acy = chipY + 15;
            for (String ac : atmosChips) {
                int tw = font.width(ac) + 7;
                if (acx + tw > x + w - 6) break;
                NanoVgEngine.nvgFillRoundedSolid(g, acx, acy, tw, 12, 3.0f, 0x3338BDF8);
                NanoVgEngine.nvgStrokeRoundedRect(g, acx, acy, tw, 12, 3.0f, 0.7f, 0xFF38BDF8, 0xFF6366F1);
                g.drawString(font, ac, acx + 3, acy + 2, 0xFF7DD3FC, false);
                acx += tw + 3;
            }
        }

        String info = "world: " + fe.props.getOrDefault("world", "overworld")
                + " · priority: " + fe.props.getOrDefault("priority", "0")
                + (trimOrEmpty(fe.props.get("bypass_permission")).isEmpty() ? "" : " · bypass: " + fe.props.get("bypass_permission"));
        g.drawString(font, trimWidth(font, info, w - 12), x + 6, y + h - 13, MUTED, false);
    }

    /** Визуальный редактор маршрута патрулирования (2D карта точек + 3D-камера расстановки). */
    private static void renderRealPatrolPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                                int x, int y, int w, int h, int mx, int my) {
        clampActiveListItem(fe);
        int bx = x + 6, by = y + 5;
        String camLbl = w < 280 ? tr("📍 3D-камера", "📍 3D Cam") : tr("📍 Выбрать точки в 3D", "📍 Pick Points in 3D");
        int camW = Math.min(138, font.width(camLbl) + 12);
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, camW, 16, trimWidth(font, camLbl, camW - 6), "act:patrol_freecam",
                tr("Открыть свободную 3D-камеру и расставить точки маршрута кликами прямо в мире!",
                        "Open 3D free-cam to place patrol waypoints by clicking in the world!"), false, GOLD) + 3;
        String hereLbl = tr("+ Здесь", "+ Here");
        int hereW = font.width(hereLbl) + 8;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, hereW, 16, hereLbl, "act:patrol_add_here",
                tr("Добавить точку в вашей текущей позиции", "Add waypoint at your current position"), false, GREEN) + 2;
        if (bx + 122 <= x + w - 4) {
            String postLbl = tr("+Пост", "+Post");
            int postW = font.width(postLbl) + 8;
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, postW, 16, postLbl, "act:patrol_add_post",
                    tr("Добавить пост-точку здесь с направлением взгляда и паузой 3с",
                            "Add guard lookout waypoint here with look direction and 3s wait"), false, 0xFF38BDF8) + 2;
        }
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 16, 16, "+", "act:list_add",
                tr("Добавить новую точку маршрута", "Add waypoint"), false, ACCENT) + 2;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 16, 16, "▲", "act:patrol_up",
                tr("Переместить выбранную точку выше", "Move waypoint up"), false, 0) + 2;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 16, 16, "▼", "act:patrol_down",
                tr("Переместить выбранную точку ниже", "Move waypoint down"), false, 0) + 2;
        if (bx + 36 <= x + w - 4) {
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 16, 16, "⇄", "act:patrol_reverse",
                    tr("Развернуть порядок точек маршрута", "Reverse patrol waypoint order"), false, 0) + 2;
        }
        addBtn(g, font, nonUiHits, mx, my, bx, by, 16, 16, "✕", "act:list_del",
                tr("Удалить выбранную точку", "Delete selected waypoint"), false, RED);

        int mapY = y + 25;
        int mapH = Math.max(54, h - 42);
        int listW = Math.min(130, Math.max(84, w * 38 / 100));
        int mapW = Math.max(60, w - listW - 14);
        int mapX = x + 6;
        int listX = mapX + mapW + 4;

        // Левая часть: 2D карта маршрута (вид сверху X/Z)
        NanoVgEngine.nvgFillRoundedSolid(g, mapX, mapY, mapW, mapH, 5f, 0xFF070C15);
        NanoVgEngine.nvgStrokeRoundedRect(g, mapX, mapY, mapW, mapH, 5f, 1f, 0xFF223048, 0xFF223048);

        List<double[]> coords = new ArrayList<>();
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        double totalDist = 0.0;
        for (int i = 0; i < fe.listItems.size(); i++) {
            Map<String, String> row = fe.listItems.get(i);
            double[] xyz = parseVec3Double(row.get("pos"), 0, 64, 0);
            if (i > 0) {
                double[] prev = coords.get(i - 1);
                totalDist += Math.sqrt((xyz[0] - prev[0]) * (xyz[0] - prev[0])
                        + (xyz[1] - prev[1]) * (xyz[1] - prev[1])
                        + (xyz[2] - prev[2]) * (xyz[2] - prev[2]));
            }
            coords.add(xyz);
            minX = Math.min(minX, xyz[0]); maxX = Math.max(maxX, xyz[0]);
            minZ = Math.min(minZ, xyz[2]); maxZ = Math.max(maxZ, xyz[2]);
        }
        String mode = PatrolDefinition.normalizeMode(fe.props.getOrDefault("mode", "loop"));
        if (coords.size() >= 2 && PatrolDefinition.MODE_LOOP.equals(mode)) {
            double[] a = coords.get(coords.size() - 1), b = coords.get(0);
            totalDist += Math.sqrt((b[0] - a[0]) * (b[0] - a[0]) + (b[1] - a[1]) * (b[1] - a[1]) + (b[2] - a[2]) * (b[2] - a[2]));
        }
        if (coords.isEmpty()) {
            String empty = tr("Нет точек — нажмите «📍 Выбрать точки в 3D»", "No waypoints — click '📍 Pick Points in 3D'");
            g.drawString(font, trimWidth(font, empty, mapW - 10), mapX + 6, mapY + mapH / 2 - 4, MUTED, false);
        } else {
            double spanX = Math.max(4.0, maxX - minX);
            double spanZ = Math.max(4.0, maxZ - minZ);
            double pad = 16.0;
            double scale = Math.min((mapW - pad * 2) / spanX, (mapH - pad * 2) / spanZ);
            double midX = (minX + maxX) * 0.5;
            double midZ = (minZ + maxZ) * 0.5;
            int[] sx = new int[coords.size()];
            int[] sy = new int[coords.size()];
            for (int i = 0; i < coords.size(); i++) {
                sx[i] = mapX + mapW / 2 + (int) Math.round((coords.get(i)[0] - midX) * scale);
                sy[i] = mapY + mapH / 2 + (int) Math.round((coords.get(i)[2] - midZ) * scale);
            }
            for (int i = 0; i + 1 < coords.size(); i++) {
                drawPreviewLine2d(g, sx[i], sy[i], sx[i + 1], sy[i + 1], 0xCCF59E0B);
                drawPreviewArrowMid(g, sx[i], sy[i], sx[i + 1], sy[i + 1], 0xFFFDE047);
            }
            if (coords.size() >= 2 && PatrolDefinition.MODE_LOOP.equals(mode)) {
                drawPreviewLine2d(g, sx[coords.size() - 1], sy[coords.size() - 1], sx[0], sy[0], 0xAA22C55E);
                drawPreviewArrowMid(g, sx[coords.size() - 1], sy[coords.size() - 1], sx[0], sy[0], 0xFF4ADE80);
            }
            for (int i = 0; i < coords.size(); i++) {
                boolean sel = i == activeListItemIdx;
                int col = sel ? 0xFF38BDF8 : (i == 0 ? 0xFF22C55E : 0xFFF59E0B);
                int r = sel ? 6 : 5;
                NanoVgEngine.nvgFillRoundedSolid(g, sx[i] - r, sy[i] - r, r * 2, r * 2, r, col);
                String num = String.valueOf(i + 1);
                g.drawString(font, num, sx[i] - font.width(num) / 2, sy[i] - 3, 0xFF0A0F19, false);
                nonUiHits.add(new HitRect(sx[i] - 7, sy[i] - 7, 14, 14, "act:list_sel:" + i,
                        tr("Выбрать точку #" + (i + 1), "Select waypoint #" + (i + 1))));
            }
        }

        // Правая часть: компактный список точек маршрута
        NanoVgEngine.nvgFillRoundedSolid(g, listX, mapY, listW, mapH, 5f, 0xFF0B111E);
        NanoVgEngine.nvgStrokeRoundedRect(g, listX, mapY, listW, mapH, 5f, 1f, 0xFF223048, 0xFF223048);
        int rowH = 16;
        listPreviewMaxScroll = Math.max(0, fe.listItems.size() * rowH - (mapH - 4));
        listPreviewScroll = Math.max(0, Math.min(listPreviewScroll, listPreviewMaxScroll));
        g.enableScissor(listX + 1, mapY + 2, listX + listW - 1, mapY + mapH - 2);
        int ry = mapY + 3 - listPreviewScroll;
        for (int i = 0; i < fe.listItems.size(); i++) {
            Map<String, String> row = fe.listItems.get(i);
            boolean sel = i == activeListItemIdx;
            boolean hot = mx >= listX + 2 && mx < listX + listW - 2 && my >= ry && my < ry + rowH - 2;
            if (ry + rowH >= mapY && ry <= mapY + mapH) {
                NanoVgEngine.nvgFillRoundedSolid(g, listX + 2, ry, listW - 4, rowH - 2, 3f,
                        sel ? ROW_SEL : (hot ? ROW_HOT : 0xFF121A2A));
                String wTag = trimOrEmpty(row.get("wait")).isEmpty() ? "" : (" ⏱" + row.get("wait"));
                String lbl = "#" + (i + 1) + " " + row.getOrDefault("pos", "0 64 0") + wTag;
                g.drawString(font, trimWidth(font, lbl, listW - 10), listX + 5, ry + 3, sel ? GOLD : TEXT, false);
                nonUiHits.add(new HitRect(listX + 2, ry, listW - 4, rowH - 2, "act:list_sel:" + i,
                        tr("Редактировать точку #" + (i + 1), "Edit waypoint #" + (i + 1))));
            }
            ry += rowH;
        }
        g.disableScissor();

        String foot = tr("Точек: ", "Points: ") + fe.listItems.size()
                + String.format(Locale.ROOT, " · %.1fm", totalDist)
                + " · " + mode
                + " · v=" + fe.props.getOrDefault("speed", "0.9");
        g.drawString(font, trimWidth(font, foot, w - 12), x + 8, y + h - 13, MUTED, false);
    }

    private static void drawPreviewArrowMid(GuiGraphics g, int x0, int y0, int x1, int y1, int col) {
        double dx = x1 - x0, dy = y1 - y0;
        double len = Math.hypot(dx, dy);
        if (len < 16.0) return;
        double ux = dx / len, uy = dy / len;
        double mx = (x0 + x1) * 0.5, my = (y0 + y1) * 0.5;
        int ax = (int) Math.round(mx + ux * 3.0), ay = (int) Math.round(my + uy * 3.0);
        int bx1 = (int) Math.round(mx - ux * 3.0 - uy * 3.0), by1 = (int) Math.round(my - uy * 3.0 + ux * 3.0);
        int bx2 = (int) Math.round(mx - ux * 3.0 + uy * 3.0), by2 = (int) Math.round(my - uy * 3.0 - ux * 3.0);
        drawPreviewLine2d(g, ax, ay, bx1, by1, col);
        drawPreviewLine2d(g, ax, ay, bx2, by2, col);
    }

    /** Визуальный радар-превью профиля ИИ (конус зрения FOV, радиус слуха, радиус атаки, поведение и анимации). */
    private static void renderRealAiPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                            int x, int y, int w, int h, int mx, int my) {
        double visRange = Math.max(1.0, parseFloatSafe(fe.props.get("vision_range"), 16f));
        float fov = Math.max(10f, Math.min(360f, parseFloatSafe(fe.props.get("vision_fov"), 110f)));
        double hearRange = Math.max(0.0, parseFloatSafe(fe.props.get("hearing_range"), 12f));
        double atkRange = Math.max(1.0, parseFloatSafe(fe.props.get("attack_range"), 2.2f));
        String beh = AiProfileDefinition.normalizeBehavior(fe.props.getOrDefault("behavior", "attack"));
        String trg = AiProfileDefinition.normalizeTarget(fe.props.getOrDefault("target", "players"));

        int diagY = y + 6;
        int diagH = Math.max(60, h - 42);
        int cx = x + w / 2;
        int cy = diagY + diagH / 2 + 8;
        double maxR = Math.max(visRange, Math.max(hearRange, 4.0));
        double pxPerM = Math.min((w - 28) * 0.46, (diagH - 18) * 0.46) / maxR;

        // Круг слуха (голубой)
        if (hearRange > 0.2) {
            int hr = Math.max(6, (int) Math.round(hearRange * pxPerM));
            drawRadarCircle(g, cx, cy, hr, 0x8838BDF8);
        }
        // Сектор/конус зрения (янтарный)
        int vr = Math.max(10, (int) Math.round(visRange * pxPerM));
        double halfRad = Math.toRadians(fov * 0.5);
        int steps = Math.max(10, (int) (fov / 10));
        int prevX = cx, prevY = cy;
        for (int i = 0; i <= steps; i++) {
            double a = -Math.PI * 0.5 - halfRad + (2.0 * halfRad * i) / steps;
            int px = cx + (int) Math.round(Math.cos(a) * vr);
            int py = cy + (int) Math.round(Math.sin(a) * vr);
            if (i == 0 || i == steps) {
                drawPreviewLine2d(g, cx, cy, px, py, 0xEEF59E0B);
            }
            if (i > 0) {
                drawPreviewLine2d(g, prevX, prevY, px, py, 0xCCF59E0B);
            }
            prevX = px; prevY = py;
        }
        // Круг дистанции атаки (красный)
        if (AiProfileDefinition.BEHAVIOR_ATTACK.equals(beh)) {
            int ar = Math.max(4, (int) Math.round(atkRange * pxPerM));
            drawRadarCircle(g, cx, cy, ar, 0xCCEF4444);
        }
        // Точка NPC / моба в центре
        NanoVgEngine.nvgFillRoundedSolid(g, cx - 4, cy - 4, 8, 8, 4f, 0xFFFB7185);
        g.drawString(font, "AI", cx - font.width("AI") / 2, cy + 7, 0xFFFDA4AF, false);

        // Чипы параметров сверху + кнопка быстрого выбора 3D-маршрута патруля прямо из профиля ИИ!
        String pBtnLbl = trimOrEmpty(fe.props.get("patrol")).isEmpty()
                ? tr("📍 Задать путь в 3D", "📍 Pick 3D Path")
                : tr("📍 Править путь", "📍 Edit 3D Path");
        int pBtnW = Math.min(118, font.width(pBtnLbl) + 10);
        addBtn(g, font, nonUiHits, mx, my, x + w - pBtnW - 6, y + 4, pBtnW, 15, trimWidth(font, pBtnLbl, pBtnW - 6),
                "act:ai_pick_patrol",
                tr("Создать или открыть 3D-камеру выбора точек маршрута для этого профиля ИИ",
                        "Create or open the 3D world path picker for this AI profile"), false, GOLD);
        String topBadge = beh.toUpperCase(Locale.ROOT) + " · target:" + trg
                + (!trimOrEmpty(fe.props.get("patrol")).isEmpty() ? " · patrol:" + fe.props.get("patrol") : "");
        g.drawString(font, trimWidth(font, topBadge, Math.max(40, w - pBtnW - 18)), x + 8, y + 6, GOLD, false);

        String leg = String.format(Locale.ROOT, "👁 %.0fm (%.0f°)  ·  👂 %.0fm  ·  ⚔ %.1fm (%.1f dmg)",
                visRange, fov, hearRange, atkRange, parseFloatSafe(fe.props.get("attack_damage"), 4f));
        g.drawString(font, trimWidth(font, leg, w - 16), x + 8, y + h - 26, 0xFFCBD5E1, false);

        List<String> anims = new ArrayList<>();
        for (String ak : List.of("idle_anim", "walk_anim", "chase_anim", "attack_anim", "investigate_anim", "flee_anim")) {
            String av = trimOrEmpty(fe.props.get(ak));
            if (!av.isEmpty()) anims.add(ak.replace("_anim", "") + ":" + av);
        }
        String animLine = anims.isEmpty()
                ? tr("Двери: ", "Doors: ") + fe.props.getOrDefault("open_doors", "true")
                + " · " + tr("Домой: ", "Return: ") + fe.props.getOrDefault("return_home", "true")
                : tr("Анимации: ", "Anims: ") + String.join(", ", anims);
        g.drawString(font, trimWidth(font, animLine, w - 16), x + 8, y + h - 13, MUTED, false);
    }

    private static void drawPreviewLine2d(GuiGraphics g, int x0, int y0, int x1, int y1, int col) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        int cx = x0, cy = y0;
        for (int guard = 0; guard < 1200; guard++) {
            g.fill(cx, cy, cx + 1, cy + 1, col);
            if (cx == x1 && cy == y1) break;
            int e2 = err * 2;
            if (e2 > -dy) { err -= dy; cx += sx; }
            if (e2 < dx) { err += dx; cy += sy; }
        }
    }

    private static void drawRadarCircle(GuiGraphics g, int cx, int cy, int r, int col) {
        int segs = 32;
        int px = cx + r, py = cy;
        for (int i = 1; i <= segs; i++) {
            double a = (Math.PI * 2.0 * i) / segs;
            int nx = cx + (int) Math.round(Math.cos(a) * r);
            int ny = cy + (int) Math.round(Math.sin(a) * r);
            drawPreviewLine2d(g, px, py, nx, ny, col);
            px = nx; py = ny;
        }
    }

    private static double[] parseVec3Double(@Nullable String raw, double dx, double dy, double dz) {
        if (raw == null || raw.isBlank()) return new double[]{dx, dy, dz};
        String[] sp = raw.replace(",", " ").trim().split("\\s+");
        if (sp.length < 3) return new double[]{dx, dy, dz};
        return new double[]{
                parseFloatSafe(sp[0], (float) dx),
                parseFloatSafe(sp[1], (float) dy),
                parseFloatSafe(sp[2], (float) dz)
        };
    }

    /** Визуальный 3D-превью Схематики (боксы/воксели) + кнопки 3D-камеры создания/вставки и действий с сервером! */
    private static void renderRealSchematicPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                                   int x, int y, int w, int h, int mx, int my) {
        String name = trimOrEmpty(fe.props.getOrDefault("id", fe.id));
        SchematicWorldEngine.SchematicSummary sum = findServerSchematic(name);
        SchematicWorldEngine.SchematicPreview prev = name.isEmpty() ? null : schematicPreviews.get(name.toLowerCase(Locale.ROOT));
        if (sum != null && prev == null) {
            requestSchematicPreview(name, false);
        }

        // Строка 1: Создание и управление .nbt
        int bx = x + 6, by = y + 4;
        String areaLbl = w < 250 ? tr("🎥 Область", "🎥 Area") : tr("🎥 3D-область", "🎥 3D Area");
        int areaW = Math.min(108, font.width(areaLbl) + 10);
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, areaW, 15, trimWidth(font, areaLbl, areaW - 6), "act:sch_pick_area",
                tr("Выделить углы постройки Pos1/Pos2 свободной 3D-камерой", "Pick schematic Pos1/Pos2 corners with 3D free-cam"),
                false, ACCENT) + 3;

        String saveLbl = w < 250 ? tr("💾 Сохранить", "💾 Save") : tr("💾 Сохранить .nbt", "💾 Save .nbt");
        int saveW = Math.min(116, font.width(saveLbl) + 10);
        if (bx + saveW <= x + w - 76) {
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, saveW, 15, trimWidth(font, saveLbl, saveW - 6), "act:sch_save_now",
                    tr("Сохранить область Pos1..Pos2 в scriptcraft/schematics/" + name + ".nbt прямо сейчас",
                            "Save Pos1..Pos2 area into scriptcraft/schematics/" + name + ".nbt right now"),
                    true, GREEN) + 3;
        }

        int rx = x + w - 21;
        addBtn(g, font, nonUiHits, mx, my, rx, by, 15, 15, "", "pv:reset",
                tr("Сброс камеры", "Reset camera"), false, 0);
        StudioIcons.drawRestore(g, rx + 7.5f, by + 7.5f, 9.5f, TEXT);
        rx -= 17;
        addBtn(g, font, nonUiHits, mx, my, rx, by, 15, 15, "", "pv:spin",
                tr("Автовращение", "Auto-spin"), pvAutoSpin, ACCENT);
        StudioIcons.drawReload(g, rx + 7.5f, by + 7.5f, 9.5f, pvAutoSpin ? GOLD : TEXT);
        rx -= 17;
        addBtn(g, font, nonUiHits, mx, my, rx, by, 15, 15, "↻", "act:sch_refresh",
                tr("Обновить список и 3D-превью с сервера", "Refresh server schematic list & 3D preview"), false, ACCENT);
        if (sum != null) {
            rx -= 17;
            boolean armed = name.equalsIgnoreCase(schematicDeleteArmedName)
                    && (System.currentTimeMillis() - schematicDeleteArmedAt) < 4000L;
            addBtn(g, font, nonUiHits, mx, my, rx, by, 15, 15, armed ? "!" : "×", "act:sch_delete",
                    armed ? tr("Нажмите ещё раз для удаления .nbt с сервера!", "Click again to delete .nbt from server!")
                            : tr("Удалить файл схематики .nbt с сервера", "Delete schematic .nbt from server"),
                    armed, RED);
        }

        // Строка 2: Загрузка / Вставка в мир
        int bx2 = x + 6, by2 = by + 18;
        String spotLbl = w < 250 ? tr("🎯 Место", "🎯 Spot") : tr("🎯 Место в 3D", "🎯 3D Spot");
        int spotW = Math.min(108, font.width(spotLbl) + 10);
        bx2 = addBtn(g, font, nonUiHits, mx, my, bx2, by2, spotW, 15, trimWidth(font, spotLbl, spotW - 6), "act:sch_pick_paste",
                tr("Выбрать точку вставки в 3D с живым контуром постройки и поворотом по R",
                        "Pick paste location in 3D with live bounding-box preview & R rotate"),
                false, GOLD) + 3;

        String pasteLbl = w < 250 ? tr("⚡ Вставить", "⚡ Paste") : tr("⚡ Вставить в мир", "⚡ Paste in World");
        int pasteW = Math.min(120, font.width(pasteLbl) + 10);
        if (bx2 + pasteW <= x + w - 48) {
            bx2 = addBtn(g, font, nonUiHits, mx, my, bx2, by2, pasteW, 15, trimWidth(font, pasteLbl, pasteW - 6), "act:sch_paste_now",
                    tr("Мгновенно вставить схематику в мир с текущими rotate/mirror/ignore_air",
                            "Immediately paste schematic into world with current rotate/mirror/ignore_air"),
                    sum != null, 0xFF10B981) + 3;
        }
        String hereLbl = tr("⊕ Здесь", "⊕ Here");
        int hereW = font.width(hereLbl) + 8;
        if (bx2 + hereW <= x + w - 6) {
            addBtn(g, font, nonUiHits, mx, my, bx2, by2, hereW, 15, hereLbl, "act:sch_here",
                    tr("Задать точку вставки и Pos1/Pos2 вокруг игрока", "Set paste target & Pos1/Pos2 at player"), false, 0);
        }

        // 3D Вьюпорт вокселей / каркаса
        int vpY = by2 + 19;
        int vpH = Math.max(54, h - (vpY - y) - 24);
        g.enableScissor(x + 2, vpY, x + w - 2, vpY + vpH);
        int rotDeg = parseIntSafe(fe.props.get("rotate"), 0);
        String mirror = trimOrEmpty(fe.props.get("mirror")).toLowerCase(Locale.ROOT);
        if (prev != null && prev.voxelPos().length > 0) {
            renderSchematicVoxels3d(g, prev, rotDeg, mirror, x + 2, vpY, w - 4, vpH);
        } else {
            renderSchematicPlaceholder3d(g, fe, sum, x + 2, vpY, w - 4, vpH);
        }
        g.disableScissor();

        // Оверлей статуса в углу 3D-вьюпорта
        if (sum != null) {
            String badge = sum.sizeX() + "×" + sum.sizeY() + "×" + sum.sizeZ() + " · " + sum.nonAirBlocks() + " blk";
            g.drawString(font, trimWidth(font, badge, w - 16), x + 8, vpY + 4, 0xFF34D399, false);
            if (prev == null) {
                String loadTxt = tr("Загрузка 3D-превью...", "Loading 3D preview...");
                g.drawString(font, loadTxt, x + (w - font.width(loadTxt)) / 2, vpY + vpH / 2 - 4, GOLD, false);
            }
        } else {
            int[] p1 = parseVec3Int(fe.props.get("pos1"), 0, 64, 0);
            int[] p2 = parseVec3Int(fe.props.get("pos2"), 8, 72, 8);
            int dx = Math.abs(p2[0] - p1[0]) + 1, dy = Math.abs(p2[1] - p1[1]) + 1, dz = Math.abs(p2[2] - p1[2]) + 1;
            g.drawString(font, dx + "×" + dy + "×" + dz + " · " + tr("новая", "unsaved"), x + 8, vpY + 4, GOLD, false);
            String hint = tr("Нажмите «🎥 3D-область» → «💾 Сохранить .nbt»", "Click '🎥 3D Area' → '💾 Save .nbt'");
            String ht = trimWidth(font, hint, w - 18);
            g.drawString(font, ht, x + (w - font.width(ht)) / 2, vpY + vpH - 14, MUTED, false);
        }

        // Нижняя строка метаданных файла .nbt
        String kb = sum != null ? String.format(Locale.ROOT, "%.1f KB", Math.max(0.1, sum.fileSizeBytes() / 1024.0)) : "—";
        String stateTxt = sum != null
                ? tr("✓ .nbt на сервере (", "✓ .nbt on server (") + kb + ")"
                : tr("○ Файл .nbt ещё не создан", "○ .nbt not saved yet");
        String rotInfo = " · rot " + (((rotDeg % 360) + 360) % 360) + "°"
                + (("x".equals(mirror) || "z".equals(mirror)) ? (" · mir:" + mirror) : "");
        g.drawString(font, trimWidth(font, stateTxt + rotInfo, w - 12), x + 6, y + h - 14, sum != null ? GREEN : MUTED, false);
    }

    /** Аппаратный OpenGL 3D-рендер цветных вокселей схематики с живым поворотом и зеркалированием. */
    private static void renderSchematicVoxels3d(GuiGraphics g, SchematicWorldEngine.SchematicPreview prev,
                                                int rotDeg, String mirror, int x, int y, int w, int h) {
        int sx = Math.max(1, prev.sizeX());
        int sy = Math.max(1, prev.sizeY());
        int sz = Math.max(1, prev.sizeZ());
        float maxD = Math.max(sx, Math.max(sy, sz));
        float normScale = 1.75f / maxD;
        float baseScale = Math.min(w, h) * 0.36f * pvZoom;
        float cx = x + w * 0.5f + pvPanX;
        float cy = y + h * 0.54f + pvPanY;
        int normRot = ((((rotDeg % 360) + 360) % 360) / 90) * 90;
        boolean mirX = "x".equals(mirror) || "left_right".equals(mirror);
        boolean mirZ = "z".equals(mirror) || "front_back".equals(mirror);

        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(cx, cy, 240.0f);
            pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
            pose.mulPose(Axis.XP.rotationDegrees(pvPitch));
            pose.mulPose(Axis.YP.rotationDegrees(pvYaw));

            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            // Тонкая сетка основания и зелёная рамка габаритов
            float hx = (sx * 0.5f) * normScale;
            float hy = (sy * 0.5f) * normScale;
            float hz = (sz * 0.5f) * normScale;

            // Поворот/зеркало самой схематики (живой предпросмотр rotate & mirror!)
            pose.pushPose();
            if (normRot != 0) pose.mulPose(Axis.YP.rotationDegrees(-normRot));
            if (mirX) pose.scale(1f, 1f, -1f);
            if (mirZ) pose.scale(-1f, 1f, 1f);

            Matrix4f mat = pose.last().pose();
            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

            int[] vPos = prev.voxelPos();
            int[] vRgb = prev.voxelRgb();
            float stride = Math.max(1, prev.stride());
            float cell = stride * normScale;
            float offX = -hx;
            float offY = -hy;
            float offZ = -hz;

            for (int i = 0; i < vPos.length; i++) {
                int p = vPos[i];
                int gx = (p >>> 20) & 0x3FF;
                int gy = (p >>> 10) & 0x3FF;
                int gz = p & 0x3FF;
                int rgbRaw = vRgb[i];
                boolean trans = (rgbRaw & 0x01000000) != 0;
                float r = ((rgbRaw >> 16) & 0xFF) / 255f;
                float gr = ((rgbRaw >> 8) & 0xFF) / 255f;
                float b = (rgbRaw & 0xFF) / 255f;
                float a = trans ? 0.58f : 1.0f;

                float x0 = offX + gx * cell;
                float y0 = offY + gy * cell;
                float z0 = offZ + gz * cell;
                float x1 = x0 + cell;
                float y1 = y0 + cell;
                float z1 = z0 + cell;

                // +Y (верх, самый светлый)
                emitVoxelQuad(buf, mat, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, gr, b, a);
                // -Y (низ, тёмный)
                emitVoxelQuad(buf, mat, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r * 0.50f, gr * 0.50f, b * 0.50f, a);
                // +Z / -Z (перед/зад)
                emitVoxelQuad(buf, mat, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r * 0.84f, gr * 0.84f, b * 0.84f, a);
                emitVoxelQuad(buf, mat, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, r * 0.78f, gr * 0.78f, b * 0.78f, a);
                // +X / -X (бока)
                emitVoxelQuad(buf, mat, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, r * 0.68f, gr * 0.68f, b * 0.68f, a);
                emitVoxelQuad(buf, mat, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r * 0.64f, gr * 0.64f, b * 0.64f, a);
            }
            tess.end();

            VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
            LevelRenderer.renderLineBox(pose, lines, -hx, -hy, -hz, hx, hy, hz, 0.06f, 0.73f, 0.51f, 0.65f);
            pose.popPose();
            g.flush();
        } catch (Throwable ignored) {
        } finally {
            pose.popPose();
            RenderSystem.enableCull();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }

    private static void emitVoxelQuad(BufferBuilder buf, Matrix4f m,
                                      float x1, float y1, float z1, float x2, float y2, float z2,
                                      float x3, float y3, float z3, float x4, float y4, float z4,
                                      float r, float g, float b, float a) {
        buf.vertex(m, x1, y1, z1).color(r, g, b, a).endVertex();
        buf.vertex(m, x2, y2, z2).color(r, g, b, a).endVertex();
        buf.vertex(m, x3, y3, z3).color(r, g, b, a).endVertex();
        buf.vertex(m, x4, y4, z4).color(r, g, b, a).endVertex();
    }

    private static void renderSchematicPlaceholder3d(GuiGraphics g, FeatureEntry fe,
                                                     @Nullable SchematicWorldEngine.SchematicSummary sum,
                                                     int x, int y, int w, int h) {
        float baseScale = Math.min(w, h) * 0.28f * pvZoom;
        float cx = x + w * 0.5f + pvPanX;
        float cy = y + h * 0.52f + pvPanY;
        float dx, dy, dz;
        if (sum != null && sum.sizeX() > 0) {
            dx = sum.sizeX(); dy = sum.sizeY(); dz = sum.sizeZ();
        } else {
            int[] p1 = parseVec3Int(fe.props.get("pos1"), 0, 64, 0);
            int[] p2 = parseVec3Int(fe.props.get("pos2"), 8, 72, 8);
            dx = Math.max(1f, Math.abs(p2[0] - p1[0]) + 1f);
            dy = Math.max(1f, Math.abs(p2[1] - p1[1]) + 1f);
            dz = Math.max(1f, Math.abs(p2[2] - p1[2]) + 1f);
        }
        float maxD = Math.max(dx, Math.max(dy, dz));
        float hx = (dx / maxD) * 0.92f;
        float hy = (dy / maxD) * 0.92f;
        float hz = (dz / maxD) * 0.92f;

        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(cx, cy, 200.0f);
            pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
            pose.mulPose(Axis.XP.rotationDegrees(pvPitch));
            pose.mulPose(Axis.YP.rotationDegrees(pvYaw));
            RenderSystem.enableDepthTest();
            VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
            Matrix4f mat = pose.last().pose();
            org.joml.Matrix3f norm = pose.last().normal();
            for (int i = -2; i <= 2; i++) {
                float p = i * 0.6f;
                drawPreviewLine(lines, mat, norm, -1.2f, -hy, p, 1.2f, -hy, p, 0.20f, 0.35f, 0.35f, 0.45f);
                drawPreviewLine(lines, mat, norm, p, -hy, -1.2f, p, -hy, 1.2f, 0.20f, 0.35f, 0.35f, 0.45f);
            }
            LevelRenderer.renderLineBox(pose, lines, -hx, -hy, -hz, hx, hy, hz, 0.06f, 0.73f, 0.51f, 0.95f);
            g.flush();
        } catch (Throwable ignored) {
        } finally {
            pose.popPose();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }

    private static void renderRegionWireframe3d(GuiGraphics g, String shape, FeatureEntry fe, int argb,
                                                int x, int y, int w, int h) {
        float baseScale = Math.min(w, h) * 0.28f * pvZoom;
        float cx = x + w * 0.5f + pvPanX;
        float cy = y + h * 0.54f + pvPanY;
        float r = ((argb >> 16) & 0xFF) / 255f;
        float gr = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;

        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(cx, cy, 200.0f);
            pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
            pose.mulPose(Axis.XP.rotationDegrees(pvPitch));
            pose.mulPose(Axis.YP.rotationDegrees(pvYaw));

            RenderSystem.enableDepthTest();
            VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
            Matrix4f mat = pose.last().pose();
            org.joml.Matrix3f norm = pose.last().normal();

            // Опорная сетка пола
            for (int i = -2; i <= 2; i++) {
                float p = i * 0.6f;
                drawPreviewLine(lines, mat, norm, -1.2f, -0.75f, p, 1.2f, -0.75f, p, 0.25f, 0.35f, 0.50f, 0.45f);
                drawPreviewLine(lines, mat, norm, p, -0.75f, -1.2f, p, -0.75f, 1.2f, 0.25f, 0.35f, 0.50f, 0.45f);
            }

            if (RegionDefinition.CUBOID.equals(shape)) {
                int[] p1 = parseVec3Int(fe.props.get("pos1"), 0, 60, 0);
                int[] p2 = parseVec3Int(fe.props.get("pos2"), 10, 80, 10);
                float dx = Math.max(1f, Math.abs(p2[0] - p1[0]) + 1f);
                float dy = Math.max(1f, Math.abs(p2[1] - p1[1]) + 1f);
                float dz = Math.max(1f, Math.abs(p2[2] - p1[2]) + 1f);
                float maxD = Math.max(dx, Math.max(dy, dz));
                float hx = (dx / maxD) * 0.95f;
                float hy = (dy / maxD) * 0.95f;
                float hz = (dz / maxD) * 0.95f;
                LevelRenderer.renderLineBox(pose, lines, -hx, -hy, -hz, hx, hy, hz, r, gr, b, 1.0f);
                // Вертикальные ребра осей
                drawPreviewLine(lines, mat, norm, -hx, -hy, -hz, hx, hy, hz, r, gr, b, 0.28f);
            } else if (RegionDefinition.SPHERE.equals(shape)) {
                int seg = 28;
                float rad = 0.95f;
                for (int i = 0; i < seg; i++) {
                    double a0 = (i / (double) seg) * Math.PI * 2.0;
                    double a1 = ((i + 1) / (double) seg) * Math.PI * 2.0;
                    float c0 = (float) Math.cos(a0) * rad, s0 = (float) Math.sin(a0) * rad;
                    float c1 = (float) Math.cos(a1) * rad, s1 = (float) Math.sin(a1) * rad;
                    drawPreviewLine(lines, mat, norm, c0, 0, s0, c1, 0, s1, r, gr, b, 1.0f);
                    drawPreviewLine(lines, mat, norm, c0, s0, 0, c1, s1, 0, r, gr, b, 0.85f);
                    drawPreviewLine(lines, mat, norm, 0, s0, c0, 0, s1, c1, r, gr, b, 0.85f);
                }
            } else {
                int seg = 24;
                float rad = 0.88f, hy = 0.75f;
                for (int i = 0; i < seg; i++) {
                    double a0 = (i / (double) seg) * Math.PI * 2.0;
                    double a1 = ((i + 1) / (double) seg) * Math.PI * 2.0;
                    float c0 = (float) Math.cos(a0) * rad, s0 = (float) Math.sin(a0) * rad;
                    float c1 = (float) Math.cos(a1) * rad, s1 = (float) Math.sin(a1) * rad;
                    drawPreviewLine(lines, mat, norm, c0, -hy, s0, c1, -hy, s1, r, gr, b, 1.0f);
                    drawPreviewLine(lines, mat, norm, c0, hy, s0, c1, hy, s1, r, gr, b, 1.0f);
                    if (i % 3 == 0) {
                        drawPreviewLine(lines, mat, norm, c0, -hy, s0, c0, hy, s0, r, gr, b, 0.72f);
                    }
                }
            }
            g.flush();
        } catch (Throwable ignored) {
        } finally {
            pose.popPose();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }

    private static void drawPreviewLine(VertexConsumer vc, Matrix4f mat, org.joml.Matrix3f norm,
                                        float x1, float y1, float z1, float x2, float y2, float z2,
                                        float r, float g, float b, float a) {
        float dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
        float len = Math.max(0.0001f, Mth.sqrt(dx * dx + dy * dy + dz * dz));
        vc.vertex(mat, x1, y1, z1).color(r, g, b, a).normal(norm, dx / len, dy / len, dz / len).endVertex();
        vc.vertex(mat, x2, y2, z2).color(r, g, b, a).normal(norm, dx / len, dy / len, dz / len).endVertex();
    }

    /** Интерактивный визуальный редактор Крафта (3×3 верстак / Печь / Камнерез + клик по слотам). */
    private static void renderRealRecipePreview(GuiGraphics g, Font font, FeatureEntry fe,
                                                int x, int y, int w, int h, int mx, int my) {
        String type = trimOrEmpty(fe.props.getOrDefault("type", RecipeDefinition.SHAPED)).toLowerCase(Locale.ROOT);
        boolean isGrid = RecipeDefinition.SHAPED.equals(type) || RecipeDefinition.SHAPELESS.equals(type);
        boolean isCut = RecipeDefinition.STONECUTTING.equals(type);

        // Заголовок типа крафта
        String modeTitle = switch (type) {
            case RecipeDefinition.SHAPED -> tr("Верстак 3×3 (По форме)", "3×3 Crafting (Shaped)");
            case RecipeDefinition.SHAPELESS -> tr("Верстак 3×3 (Без формы)", "3×3 Crafting (Shapeless)");
            case RecipeDefinition.SMELTING -> tr("Печь (Плавка)", "Furnace (Smelting)");
            case RecipeDefinition.BLASTING -> tr("Плавильня (Blasting)", "Blast Furnace");
            case RecipeDefinition.SMOKING -> tr("Коптильня (Smoking)", "Smoker");
            case RecipeDefinition.CAMPFIRE -> tr("Костёр (Campfire)", "Campfire");
            case RecipeDefinition.STONECUTTING -> tr("Камнерез (Stonecutter)", "Stonecutter");
            default -> type;
        };
        g.drawString(font, modeTitle, x + 8, y + 6, GOLD, false);
        addBtn(g, font, nonUiHits, mx, my, x + w - 58, y + 4, 52, 14, tr("Очистить", "Clear"), "rcp:clear_all",
                tr("Очистить все входные слоты", "Clear all input slots"), false, RED);

        int slotSz = Math.max(22, Math.min(32, Math.min((w - 86) / 4, (h - 56) / 3)));
        int gap = 4;
        int midY = y + 22 + (h - 40) / 2;

        if (isGrid) {
            int gridW = slotSz * 3 + gap * 2;
            int totalW = gridW + 30 + slotSz + 8;
            int gx = x + Math.max(10, (w - totalW) / 2);
            int gy = midY - (slotSz * 3 + gap * 2) / 2;

            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    int idx = r * 3 + c;
                    int sx = gx + c * (slotSz + gap);
                    int sy = gy + r * (slotSz + gap);
                    String itemId = trimOrEmpty(fe.props.get("slot_" + idx));
                    boolean sel = activeRecipeSlot == idx || ("slot_" + idx).equals(focusedPropKey);
                    boolean hot = mx >= sx && mx < sx + slotSz && my >= sy && my < sy + slotSz;
                    drawRecipeSlot(g, font, sx, sy, slotSz, itemId, 1, sel, hot, "#" + (idx + 1));
                    nonUiHits.add(new HitRect(sx, sy, slotSz, slotSz, "rcp:slot:" + idx,
                            tr("ЛКМ: выбрать слот #" + (idx + 1) + " · ПКМ: очистить", "LMB: edit slot #" + (idx + 1) + " · RMB: clear")));
                }
            }

            // Стрелка и слот результата
            int arrowX = gx + gridW + 8;
            g.drawString(font, "➜", arrowX + 4, midY - 4, GOLD, false);
            int resX = arrowX + 24;
            int resSz = slotSz + 6;
            int resY = midY - resSz / 2;
            String resItem = trimOrEmpty(fe.props.get("result"));
            int resCount = Math.max(1, parseIntSafe(fe.props.get("count"), 1));
            boolean resSel = activeRecipeSlot == -1 || "result".equals(focusedPropKey);
            boolean resHot = mx >= resX && mx < resX + resSz && my >= resY && my < resY + resSz;
            drawRecipeSlot(g, font, resX, resY, resSz, resItem, resCount, resSel, resHot, "OUT");
            nonUiHits.add(new HitRect(resX, resY, resSz, resSz, "rcp:result",
                    tr("Клик: редактировать предмет-результат", "Click to edit result item")));
        } else {
            int sz = Math.max(28, Math.min(38, slotSz + 6));
            int totalW = sz + 76 + sz;
            int inX = x + Math.max(10, (w - totalW) / 2);
            int inY = midY - sz / 2;
            String inp = trimOrEmpty(fe.props.get("slot_0"));
            boolean inSel = activeRecipeSlot == 0 || "slot_0".equals(focusedPropKey);
            boolean inHot = mx >= inX && mx < inX + sz && my >= inY && my < inY + sz;
            drawRecipeSlot(g, font, inX, inY, sz, inp, 1, inSel, inHot, "IN");
            nonUiHits.add(new HitRect(inX, inY, sz, sz, "rcp:slot:0",
                    tr("ЛКМ: изменить входной предмет · ПКМ: очистить", "LMB: edit input item · RMB: clear")));

            int midX = inX + sz + 12;
            String icon = isCut ? "⚙" : "🔥";
            g.drawString(font, icon + "  ➜", midX + 6, midY - 8, GOLD, false);
            if (!isCut) {
                String meta = fe.props.getOrDefault("time", "200") + "t · " + fe.props.getOrDefault("xp", "0.35") + "xp";
                g.drawString(font, meta, midX, midY + 5, MUTED, false);
            }

            int resX = inX + sz + 76;
            String resItem = trimOrEmpty(fe.props.get("result"));
            int resCount = Math.max(1, parseIntSafe(fe.props.get("count"), 1));
            boolean resSel = activeRecipeSlot == -1 || "result".equals(focusedPropKey);
            boolean resHot = mx >= resX && mx < resX + sz && my >= inY && my < inY + sz;
            drawRecipeSlot(g, font, resX, inY, sz, resItem, resCount, resSel, resHot, "OUT");
            nonUiHits.add(new HitRect(resX, inY, sz, sz, "rcp:result",
                    tr("Клик: редактировать предмет-результат", "Click to edit result item")));
        }

        String tip = tr("ЛКМ по слоту — задать предмет (с автодополнением) · ПКМ — очистить слот",
                "LMB slot — set item (with autocomplete) · RMB — clear slot");
        g.drawString(font, trimWidth(font, tip, w - 12), x + 6, y + h - 13, 0xFF6B7C97, false);
    }

    private static void drawRecipeSlot(GuiGraphics g, Font font, int x, int y, int sz,
                                       String itemId, int count, boolean selected, boolean hot, String emptyTag) {
        int bg = selected ? ROW_SEL : (hot ? ROW_HOT : 0xFF141D2D);
        int brd = selected ? GOLD : (hot ? ACCENT : EDGE_HOT);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, sz, sz, 4.0f, bg);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, sz, sz, 4.0f, selected ? 1.4f : 1.0f, brd, brd);

        if (itemId != null && !itemId.isEmpty()) {
            renderItemIconInSlot(g, font, itemId, x + (sz - 16) / 2, y + (sz - 16) / 2);
            if (count > 1) {
                String cs = String.valueOf(count);
                g.drawString(font, cs, x + sz - font.width(cs) - 2, y + sz - 9, 0xFFFFFFFF, true);
            }
        } else {
            g.drawString(font, emptyTag, x + (sz - font.width(emptyTag)) / 2, y + (sz - 8) / 2, 0xFF475569, false);
        }
    }

    /** Визуальный редактор Лут-таблицы с реальными иконками и расчётом % шанса каждого дропа. */
    private static void renderRealLootPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                              int x, int y, int w, int h, int mx, int my) {
        clampActiveListItem(fe);
        int bx = x + 6, by = y + 4;
        String addLbl = tr("+ Дроп", "+ Drop");
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, font.width(addLbl) + 10, 15, addLbl, "act:list_add",
                tr("Добавить новый предмет в таблицу лута", "Add new drop entry"), true, GREEN) + 3;
        if (!fe.listItems.isEmpty()) {
            String dupLbl = tr("Дубл.", "Dup");
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, font.width(dupLbl) + 8, 15, dupLbl, "act:list_dup",
                    tr("Дублировать выбранный дроп", "Duplicate selected drop"), false, 0) + 3;
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 18, 15, "✕", "act:list_del",
                    tr("Удалить выбранный дроп", "Delete selected drop"), false, RED) + 6;
        }
        String summary = tr("Броски: ", "Rolls: ") + fe.props.getOrDefault("rolls", "1")
                + " · " + fe.listItems.size() + tr(" поз.", " items");
        g.drawString(font, trimWidth(font, summary, Math.max(30, x + w - bx - 6)), x + w - Math.min(x + w - bx - 6, font.width(summary)) - 6, by + 4, GOLD, false);

        int totalWeight = 0;
        for (Map<String, String> row : fe.listItems) {
            totalWeight += Math.max(1, parseIntSafe(row.get("weight"), 10));
        }

        int listY = y + 23;
        int listH = Math.max(40, h - 38);
        g.enableScissor(x + 4, listY, x + w - 4, listY + listH);
        int rowH = 30;
        int cy = listY - listPreviewScroll;

        if (fe.listItems.isEmpty()) {
            g.drawString(font, tr("Таблица пуста — нажмите «+ Дроп»", "Empty table — click '+ Drop'"),
                    x + 12, listY + 12, MUTED, false);
        } else {
            for (int i = 0; i < fe.listItems.size(); i++) {
                Map<String, String> row = fe.listItems.get(i);
                if (cy + rowH >= listY && cy <= listY + listH) {
                    int rx = x + 6, rw = w - 16;
                    boolean sel = i == activeListItemIdx;
                    boolean inV = my >= listY && my < listY + listH;
                    boolean hot = inV && mx >= rx && mx < rx + rw && my >= cy && my < cy + rowH;
                    NanoVgEngine.nvgFillRoundedSolid(g, rx, cy, rw, rowH, 4.5f, sel ? ROW_SEL : (hot ? ROW_HOT : ROW_BG));
                    NanoVgEngine.nvgStrokeRoundedRect(g, rx, cy, rw, rowH, 4.5f, sel ? 1.2f : 0.9f,
                            sel ? GOLD : (hot ? FeatureKind.LOOT.color : EDGE), sel ? GOLD : (hot ? FeatureKind.LOOT.color : EDGE));

                    String itemId = trimOrEmpty(row.get("item"));
                    NanoVgEngine.nvgFillRoundedSolid(g, rx + 5, cy + 5, 20, 20, 3.0f, 0xFF0E1523);
                    renderItemIconInSlot(g, font, itemId, rx + 7, cy + 7);

                    int wt = Math.max(1, parseIntSafe(row.get("weight"), 10));
                    String chRaw = trimOrEmpty(row.getOrDefault("chance", "1.0")).replace("%", "");
                    float chF = parseFloatSafe(chRaw, 1.0f);
                    if (chF > 1.0f) chF /= 100f;
                    chF = Mth.clamp(chF, 0f, 1f);
                    float effPct = totalWeight > 0 ? (wt / (float) totalWeight) * chF * 100f : 0f;

                    String nm = trimOrEmpty(row.get("name"));
                    String disp = nm.isEmpty() ? shortTail(itemId, 24) : nm;
                    String pctTxt = String.format(Locale.ROOT, "%.1f%%", effPct);
                    int pctW = font.width(pctTxt);
                    var label = com.scriptcraft.util.TextFormat.format(disp);
                    g.drawString(font, net.minecraft.locale.Language.getInstance().getVisualOrder(font.substrByWidth(label, Math.max(30, rw - 42 - pctW))), rx + 30, cy + 4, sel ? GOLD : TEXT, false);
                    g.drawString(font, pctTxt, rx + rw - pctW - 6, cy + 4, FeatureKind.LOOT.color, false);

                    String sub = "×" + row.getOrDefault("count", "1") + " · w:" + wt + (chF < 0.999f ? " · ch:" + Math.round(chF * 100) + "%" : "");
                    g.drawString(font, trimWidth(font, sub, rw - 38), rx + 30, cy + 14, MUTED, false);

                    // Мини-бар вероятности
                    int barX = rx + 30, barW = Math.max(20, rw - 38);
                    NanoVgEngine.nvgFillRoundedSolid(g, barX, cy + 24, barW, 3, 1.5f, 0xFF101827);
                    int fw = Math.max(2, Math.round(barW * Mth.clamp(effPct / 100f, 0f, 1f)));
                    NanoVgEngine.nvgFillRoundedSolid(g, barX, cy + 24, fw, 3, 1.5f, FeatureKind.LOOT.color);

                    int hy1 = Math.max(listY, cy), hy2 = Math.min(listY + listH, cy + rowH);
                    if (hy2 > hy1) {
                        nonUiHits.add(new HitRect(rx, hy1, rw, hy2 - hy1, "act:list_sel:" + i,
                                tr("Клик — редактировать дроп #" + (i + 1), "Click to edit drop #" + (i + 1))));
                    }
                }
                cy += rowH + 4;
            }
        }
        g.disableScissor();

        int totalH = (cy + listPreviewScroll) - listY + 4;
        listPreviewMaxScroll = Math.max(0, totalH - listH);
        listPreviewScroll = Math.max(0, Math.min(listPreviewScroll, listPreviewMaxScroll));
        listPreviewSb.draw(g, x + w - 7, listY, 4, listH, listPreviewScroll, listPreviewMaxScroll, listH, mx, my);

        String tip = tr("Выберите карточку дропа — справа редактируйте предмет, вес и шанс",
                "Click a drop card — edit item, weight & chance on the right");
        g.drawString(font, trimWidth(font, tip, w - 12), x + 6, y + h - 13, 0xFF6B7C97, false);
    }

    private static ItemStack resolvePreviewStack(String rawItemId) {
        if (rawItemId == null || rawItemId.isBlank()) return ItemStack.EMPTY;
        String s = rawItemId.strip().toLowerCase(Locale.ROOT);
        if (s.startsWith("#")) return ItemStack.EMPTY;
        ResourceLocation rl = ResourceLocation.tryParse(s.contains(":") ? s : ("minecraft:" + s));
        if (rl != null && ForgeRegistries.ITEMS.containsKey(rl)) {
            Item it = ForgeRegistries.ITEMS.getValue(rl);
            if (it != null) return new ItemStack(it);
        }
        return ItemStack.EMPTY;
    }

    private static void renderItemIconInSlot(GuiGraphics g, Font font, String itemId, int x, int y) {
        ItemStack stack = resolvePreviewStack(itemId);
        if (!stack.isEmpty()) {
            g.renderItem(stack, x, y);
        } else if (itemId != null && !itemId.isBlank()) {
            String tag = itemId.startsWith("#") ? "#" : "?";
            g.drawString(font, tag, x + 5, y + 4, GOLD, false);
        }
    }

    private static int[] parseVec3Int(@Nullable String raw, int dx, int dy, int dz) {
        if (raw == null || raw.isBlank()) return new int[]{dx, dy, dz};
        String[] p = raw.replace(',', ' ').strip().split("\\s+");
        if (p.length >= 3) {
            return new int[]{parseIntSafe(p[0], dx), parseIntSafe(p[1], dy), parseIntSafe(p[2], dz)};
        }
        return new int[]{dx, dy, dz};
    }

    private static void draw3dPreviewToolbar(GuiGraphics g, Font font, int x, int y, int w, int mx, int my,
                                             boolean hasAnim, boolean hasHitbox, boolean hasLightTest) {
        int bx = x + 5;
        int by = y + 4;
        if (hasAnim) {
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 18, 15, pvAnimPlaying ? "⏸" : "▶", "pv:play",
                    tr("Пауза / воспроизведение анимации", "Play / Pause animation"), pvAnimPlaying, GREEN) + 3;
        }
        int spinX = bx;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 18, 15, "", "pv:spin",
                tr("Автовращение 3D-модели", "Auto-spin 3D preview"), pvAutoSpin, ACCENT) + 3;
        StudioIcons.drawReload(g, spinX + 9.0f, by + 7.5f, 10.0f, pvAutoSpin ? GOLD : TEXT);
        if (hasHitbox) {
            String hbLbl = tr("Хитбокс", "Hitbox");
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, font.width(hbLbl) + 8, 15, hbLbl, "pv:hitbox",
                    tr("Показать / скрыть 3D-хитбокс", "Toggle 3D hitbox wireframe"), pvShowHitbox, GOLD) + 3;
        }
        if (hasLightTest) {
            String ltLbl = tr("Свет", "Light");
            int ltW = font.width(ltLbl) + 20;
            if (bx + ltW <= x + w - 26) {
                int ltX = bx;
                bx = addBtn(g, font, nonUiHits, mx, my, ltX, by, ltW, 15, "", "pv:light",
                        tr("Проверка освещения в темноте (light, light_color, light_radius, glow)",
                                "Test lighting in dark night mode (light, light_color, light_radius, glow)"),
                        pvLightTest, GOLD) + 3;
                StudioIcons.drawLight(g, ltX + 9.0f, by + 7.5f, 10.5f, pvLightTest, pvLightTest ? GOLD : TEXT);
                g.drawString(font, ltLbl, ltX + 16, by + 4, pvLightTest ? GOLD : 0xFFD4DDF0, false);
            } else {
                int ltX = bx;
                bx = addBtn(g, font, nonUiHits, mx, my, ltX, by, 18, 15, "", "pv:light",
                        tr("Проверка освещения в темноте (light, light_color, light_radius, glow)",
                                "Test lighting in dark night mode (light, light_color, light_radius, glow)"),
                        pvLightTest, GOLD) + 3;
                StudioIcons.drawLight(g, ltX + 9.0f, by + 7.5f, 10.5f, pvLightTest, pvLightTest ? GOLD : TEXT);
            }
        }
        int rstX = x + w - 23;
        addBtn(g, font, nonUiHits, mx, my, rstX, by, 18, 15, "", "pv:reset",
                tr("Сбросить камеру (поворот, сдвиг ПКМ, зум)", "Reset camera (orbit, RMB pan, zoom)"), false, 0);
        StudioIcons.drawRestore(g, rstX + 9.0f, by + 7.5f, 10.0f, TEXT);
    }

    private static void drawLightHalo(GuiGraphics g, float cx, float cy, float radius, int rgb, float intensity01) {
        if (radius < 4f || intensity01 <= 0.01f) return;
        int col = rgb & 0x00FFFFFF;
        float k = Mth.clamp(intensity01, 0f, 1.2f);
        int a1 = Math.min(180, Math.round(38f * k));
        int a2 = Math.min(200, Math.round(62f * k));
        int a3 = Math.min(220, Math.round(92f * k));
        NanoVgEngine.nvgFillCircle(g, cx, cy, radius * 1.15f, (a1 << 24) | col, col);
        NanoVgEngine.nvgFillCircle(g, cx, cy, radius * 0.72f, (a2 << 24) | col, col);
        NanoVgEngine.nvgFillCircle(g, cx, cy, radius * 0.36f, (a3 << 24) | col, col);
    }

    private static void drawLightStatusBadge(GuiGraphics g, Font font, int x, int y, int maxW, String text, int col) {
        String shown = trimWidth(font, text, Math.max(40, maxW - 10));
        int bw = font.width(shown) + 10;
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, bw, 13, 3.0f, 0xCC060A14);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, bw, 13, 3.0f, 0.8f, (col & 0x00FFFFFF) | 0x88000000, (col & 0x00FFFFFF) | 0x44000000);
        g.drawString(font, shown, x + 5, y + 3, col, false);
    }

    private static float[] computeNightTint(LightPreviewSpec spec) {
        if (spec == null || !spec.nightMode()) return new float[]{1f, 1f, 1f};
        if (spec.emissiveGlow() && !spec.emitsLight()) {
            return new float[]{0.32f, 0.36f, 0.44f};
        }
        float b = spec.brightness01();
        float ambR = 0.17f, ambG = 0.20f, ambB = 0.28f;
        if (!spec.emitsLight()) return new float[]{ambR, ambG, ambB};
        int rgb = spec.effectiveRgb();
        float lr = ((rgb >> 16) & 0xFF) / 255f;
        float lg = ((rgb >> 8) & 0xFF) / 255f;
        float lb = (rgb & 0xFF) / 255f;
        // Смешиваем ночную темноту с белым+цветным излучением, чтобы цветной свет был хорошо виден на самой модели
        float tr = Mth.clamp(ambR + b * (0.55f + 0.45f * lr), 0.16f, 1.0f);
        float tg = Mth.clamp(ambG + b * (0.55f + 0.45f * lg), 0.18f, 1.0f);
        float tb = Mth.clamp(ambB + b * (0.55f + 0.45f * lb), 0.22f, 1.0f);
        return new float[]{tr, tg, tb};
    }

    private static void renderNightFloorLighting3d(PoseStack pose, VertexConsumer lines, LightPreviewSpec spec) {
        if (spec == null || !spec.nightMode()) return;
        Matrix4f mat = pose.last().pose();
        org.joml.Matrix3f norm = pose.last().normal();
        boolean emits = spec.emitsLight();
        int rgb = spec.effectiveRgb();
        float lr = ((rgb >> 16) & 0xFF) / 255f;
        float lg = ((rgb >> 8) & 0xFF) / 255f;
        float lb = (rgb & 0xFF) / 255f;
        float bright = spec.brightness01();
        float visRad = emits ? Mth.clamp(0.75f + (spec.effectiveRadius() / 16f) * 1.85f, 0.85f, 2.6f) : 0f;

        // 3D-сетка пола вокруг блока с радиальным затуханием света
        int half = 4;
        float step = 0.55f;
        float yFloor = 0.003f;
        for (int gx = -half; gx <= half; gx++) {
            for (int gz = -half; gz < half; gz++) {
                float x0 = gx * step, z0 = gz * step, z1 = (gz + 1) * step;
                float d = Mth.sqrt(x0 * x0 + ((z0 + z1) * 0.5f) * ((z0 + z1) * 0.5f));
                float fall = emits && visRad > 0.01f ? Math.max(0f, 1f - d / (visRad * 1.15f)) * bright : 0f;
                float rr = 0.16f + fall * lr * 0.84f;
                float gg = 0.20f + fall * lg * 0.80f;
                float bb = 0.30f + fall * lb * 0.70f;
                float aa = 0.28f + fall * 0.68f;
                drawPreviewLine(lines, mat, norm, x0, yFloor, z0, x0, yFloor, z1, rr, gg, bb, aa);
            }
        }
        for (int gz = -half; gz <= half; gz++) {
            for (int gx = -half; gx < half; gx++) {
                float z0 = gz * step, x0 = gx * step, x1 = (gx + 1) * step;
                float d = Mth.sqrt(((x0 + x1) * 0.5f) * ((x0 + x1) * 0.5f) + z0 * z0);
                float fall = emits && visRad > 0.01f ? Math.max(0f, 1f - d / (visRad * 1.15f)) * bright : 0f;
                float rr = 0.16f + fall * lr * 0.84f;
                float gg = 0.20f + fall * lg * 0.80f;
                float bb = 0.30f + fall * lb * 0.70f;
                float aa = 0.28f + fall * 0.68f;
                drawPreviewLine(lines, mat, norm, x0, yFloor, z0, x1, yFloor, z0, rr, gg, bb, aa);
            }
        }

        // Кольцо радиуса распространения света на полу
        if (emits && visRad > 0.1f) {
            int seg = 32;
            for (int i = 0; i < seg; i++) {
                double a0 = (i / (double) seg) * Math.PI * 2.0;
                double a1 = ((i + 1) / (double) seg) * Math.PI * 2.0;
                float rx0 = (float) Math.cos(a0) * visRad, rz0 = (float) Math.sin(a0) * visRad;
                float rx1 = (float) Math.cos(a1) * visRad, rz1 = (float) Math.sin(a1) * visRad;
                drawPreviewLine(lines, mat, norm, rx0, yFloor + 0.008f, rz0, rx1, yFloor + 0.008f, rz1,
                        lr, lg, lb, 0.35f + 0.55f * bright);
            }
        }
    }

    private static void renderHitboxList3d(PoseStack pose, VertexConsumer lines, List<float[]> hitboxes, boolean showUnitRef) {
        if (hitboxes == null || hitboxes.isEmpty()) return;
        if (showUnitRef) {
            LevelRenderer.renderLineBox(pose, lines, -0.5, 0.0, -0.5, 0.5, 1.0, 0.5, 0.45f, 0.55f, 0.72f, 0.30f);
        }
        if (hitboxes.size() == 1) {
            float[] hb = hitboxes.get(0);
            if (hb.length == 6) {
                LevelRenderer.renderLineBox(pose, lines, hb[0], hb[1], hb[2], hb[3], hb[4], hb[5],
                        1.0f, 0.78f, 0.22f, 0.96f);
            }
            return;
        }
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        int limit = Math.min(hitboxes.size(), 48);
        for (int i = 0; i < limit; i++) {
            float[] hb = hitboxes.get(i);
            if (hb == null || hb.length != 6) continue;
            LevelRenderer.renderLineBox(pose, lines, hb[0], hb[1], hb[2], hb[3], hb[4], hb[5],
                    1.0f, 0.78f, 0.22f, 0.62f);
            if (hb[0] < minX) minX = hb[0];
            if (hb[1] < minY) minY = hb[1];
            if (hb[2] < minZ) minZ = hb[2];
            if (hb[3] > maxX) maxX = hb[3];
            if (hb[4] > maxY) maxY = hb[4];
            if (hb[5] > maxZ) maxZ = hb[5];
        }
        if (minX <= maxX && minY <= maxY && minZ <= maxZ) {
            LevelRenderer.renderLineBox(pose, lines, minX, minY, minZ, maxX, maxY, maxZ,
                    1.0f, 0.90f, 0.35f, 0.92f);
        }
    }

    private static void drawClipChipsBar(GuiGraphics g, Font font, List<String> clips, String active,
                                         int x, int y, int w, int mx, int my) {
        int cx = x;
        for (String cn : clips) {
            String shortLbl = cn.contains(".") ? cn.substring(cn.lastIndexOf('.') + 1) : cn;
            int cw = font.width(shortLbl) + 10;
            if (cx + cw > x + w) break;
            boolean sel = cn.equals(active);
            cx = addBtn(g, font, nonUiHits, mx, my, cx, y, cw, 14, shortLbl, "pv:clip:" + cn,
                    tr("Проиграть клип: ", "Play animation clip: ") + cn, sel, GOLD) + 3;
        }
    }

    private static void renderEmbeddedGeo3d(GuiGraphics g, GeoModelData.GeoModel model,
                                            @Nullable GeoModelData.AnimationClip clip, float timeSec,
                                            ResourceLocation tex, @Nullable ResourceLocation glow,
                                            float modelScale, @Nullable List<float[]> hitboxes,
                                            LightPreviewSpec lightSpec,
                                            int x, int y, int w, int h) {
        float mh = Math.max(1.0f, model.visibleBoundsHeight * modelScale);
        float baseScale = Math.min(w * 0.42f, (h * 0.64f) / Math.max(1.0f, mh * 0.72f)) * pvZoom;
        float cx = x + w * 0.5f + pvPanX;
        float footY = y + h * 0.80f + pvPanY;

        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(cx, footY, 220.0f);
            pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
            pose.mulPose(Axis.XP.rotationDegrees(pvPitch));
            pose.mulPose(Axis.YP.rotationDegrees(pvYaw));

            Lighting.setupForEntityInInventory();
            RenderSystem.enableDepthTest();
            float[] tint = computeNightTint(lightSpec);
            int packedLight = (lightSpec != null && lightSpec.nightMode())
                    ? LightTexture.pack(lightSpec.emitsLight() ? Math.max(lightSpec.blockLight(), 8) : 0, 2)
                    : LightTexture.FULL_BRIGHT;
            pose.pushPose();
            try {
                if (Math.abs(modelScale - 1.0f) > 0.005f) pose.scale(modelScale, modelScale, modelScale);
                GeoModelData.MolangVars vars = new GeoModelData.MolangVars(timeSec, timeSec, 0f, 0f, 0f);
                GeoRenderer.renderModel(model, clip, timeSec, vars, pose, g.bufferSource(),
                        tex, glow, packedLight, OverlayTexture.NO_OVERLAY, tint[0], tint[1], tint[2], 1f, null);
            } finally {
                pose.popPose();
            }

            if ((lightSpec != null && lightSpec.nightMode()) || (pvShowHitbox && hitboxes != null && !hitboxes.isEmpty())) {
                VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
                renderNightFloorLighting3d(pose, lines, lightSpec);
                if (pvShowHitbox && hitboxes != null && !hitboxes.isEmpty()) {
                    renderHitboxList3d(pose, lines, hitboxes, true);
                }
            }
            g.flush();
        } catch (Throwable ignored) {
        } finally {
            pose.popPose();
            Lighting.setupForFlatItems();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }

    private static void renderEmbeddedMc3d(GuiGraphics g, JsonModel3d.ParsedMcModel mcModel,
                                           @Nullable List<float[]> hitboxes, LightPreviewSpec lightSpec,
                                           int x, int y, int w, int h) {
        float baseScale = Math.min(w * 0.42f, (h * 0.62f) / Math.max(1.0f, mcModel.visibleBoundsHeight())) * pvZoom;
        float cx = x + w * 0.5f + pvPanX;
        float footY = y + h * 0.78f + pvPanY;

        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(cx, footY, 220.0f);
            pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
            pose.mulPose(Axis.XP.rotationDegrees(pvPitch));
            pose.mulPose(Axis.YP.rotationDegrees(pvYaw));

            Lighting.setupForEntityInInventory();
            RenderSystem.enableDepthTest();
            float[] tint;
            int packedLight;
            if (lightSpec != null && lightSpec.nightMode()) {
                if (lightSpec.emissiveGlow()) {
                    tint = new float[]{1f, 1f, 1f};
                    packedLight = LightTexture.FULL_BRIGHT;
                } else {
                    tint = computeNightTint(lightSpec);
                    packedLight = LightTexture.pack(lightSpec.emitsLight() ? Math.max(lightSpec.blockLight(), 8) : 0, 2);
                }
            } else {
                tint = new float[]{1f, 1f, 1f};
                packedLight = LightTexture.FULL_BRIGHT;
            }
            JsonModel3d.renderMcModel(mcModel, pose, g.bufferSource(), packedLight, OverlayTexture.NO_OVERLAY, null,
                    tint[0], tint[1], tint[2]);

            if ((lightSpec != null && lightSpec.nightMode()) || (pvShowHitbox && hitboxes != null && !hitboxes.isEmpty())) {
                VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
                renderNightFloorLighting3d(pose, lines, lightSpec);
                if (pvShowHitbox && hitboxes != null && !hitboxes.isEmpty()) {
                    renderHitboxList3d(pose, lines, hitboxes, false);
                }
            }
            g.flush();
        } catch (Throwable ignored) {
        } finally {
            pose.popPose();
            Lighting.setupForFlatItems();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }

    private static void renderEmbeddedHitboxOnly3d(GuiGraphics g, float[] hitbox, int rgb, int x, int y, int w, int h) {
        float span = Math.max(1.0f, Math.max(hitbox[4] - hitbox[1], hitbox[3] - hitbox[0]));
        float baseScale = Math.min(w * 0.40f, (h * 0.62f) / span) * pvZoom;
        float cx = x + w * 0.5f + pvPanX;
        float footY = y + h * 0.80f + pvPanY;

        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(cx, footY, 220.0f);
            pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
            pose.mulPose(Axis.XP.rotationDegrees(pvPitch));
            pose.mulPose(Axis.YP.rotationDegrees(pvYaw));

            RenderSystem.enableDepthTest();
            VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
            // Опорный блок 1×1×1
            LevelRenderer.renderLineBox(pose, lines, -0.5, 0.0, -0.5, 0.5, 1.0, 0.5, 0.45f, 0.55f, 0.75f, 0.35f);
            float r = ((rgb >> 16) & 0xFF) / 255f;
            float gr = ((rgb >> 8) & 0xFF) / 255f;
            float b = (rgb & 0xFF) / 255f;
            LevelRenderer.renderLineBox(pose, lines, hitbox[0], hitbox[1], hitbox[2], hitbox[3], hitbox[4], hitbox[5], r, gr, b, 1.0f);
            g.flush();
        } catch (Throwable ignored) {
        } finally {
            pose.popPose();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }

    @Nullable
    private static GeoModelData.AnimationFile resolveEntityOrItemAnims(String animSpec, String modelSpec) {
        if (animSpec != null && !animSpec.isBlank()) {
            GeoModelData.AnimationFile f = GeoRenderer.resolveAnimations(animSpec);
            if (f != null) return f;
        }
        if (modelSpec != null && !modelSpec.isBlank()) {
            return GeoRenderer.resolveAnimations(modelSpec);
        }
        return null;
    }

    @Nullable
    private static GeoModelData.AnimationClip pickPreviewClip(@Nullable GeoModelData.AnimationFile file,
                                                              List<String> clips, String preferred) {
        if (file == null || clips.isEmpty()) return null;
        if (!pvActiveClip.isEmpty() && file.clips().containsKey(pvActiveClip)) {
            return file.clips().get(pvActiveClip);
        }
        if (preferred != null && !preferred.isBlank()) {
            GeoModelData.AnimationClip exact = file.find(preferred);
            if (exact != null) {
                pvActiveClip = exact.name();
                return exact;
            }
        }
        pvActiveClip = clips.get(0);
        return file.clips().get(pvActiveClip);
    }

    /**
     * Вычисляет 3D-хитбоксы блока для превью в редакторе:
     * - явные координаты (поддерживает несколько боксов через `;`);
     * - {@code hitbox: auto} (или пустой hitbox у куба с моделью) — реальные границы кубов Geo или Minecraft JSON-модели;
     * - иначе стандартные формы ({@code cube/slab/vertical_slab/stairs/pane/slope}).
     */
    private static List<float[]> resolveBlockPreviewHitboxes(@Nullable String raw, String shape,
                                                             @Nullable GeoModelData.GeoModel geoModel, float geoScale,
                                                             @Nullable JsonModel3d.ParsedMcModel mcModel) {
        String s = raw == null ? "" : raw.strip();
        boolean isAuto = "auto".equalsIgnoreCase(s) || "geo".equalsIgnoreCase(s) || "model".equalsIgnoreCase(s);
        if (!s.isEmpty() && !isAuto) {
            List<float[]> parsed = new ArrayList<>();
            for (String part : s.split(";")) {
                String[] p = part.strip().replace(',', ' ').split("\\s+");
                if (p.length == 6) {
                    try {
                        float x1 = Float.parseFloat(p[0]) / 16f - 0.5f;
                        float y1 = Float.parseFloat(p[1]) / 16f;
                        float z1 = Float.parseFloat(p[2]) / 16f - 0.5f;
                        float x2 = Float.parseFloat(p[3]) / 16f - 0.5f;
                        float y2 = Float.parseFloat(p[4]) / 16f;
                        float z2 = Float.parseFloat(p[5]) / 16f - 0.5f;
                        parsed.add(new float[]{Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2)});
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (!parsed.isEmpty()) return parsed;
        }
        if (isAuto || (s.isEmpty() && (geoModel != null || mcModel != null))) {
            if (geoModel != null) {
                List<float[]> geoBoxes = computeGeoModelHitboxes(geoModel, geoScale);
                if (!geoBoxes.isEmpty()) return geoBoxes;
            }
            if (mcModel != null) {
                List<float[]> mcBoxes = JsonModel3d.computeModelHitboxes(mcModel);
                if (!mcBoxes.isEmpty()) return mcBoxes;
            }
        }
        return switch (shape == null ? "cube" : shape.toLowerCase(Locale.ROOT)) {
            case "slab" -> List.of(new float[]{-0.5f, 0f, -0.5f, 0.5f, 0.5f, 0.5f});
            case "vertical_slab" -> List.of(new float[]{-0.5f, 0f, -0.5f, 0.0f, 1.0f, 0.5f});
            case "pane" -> List.of(new float[]{-0.0625f, 0f, -0.5f, 0.0625f, 1.0f, 0.5f});
            case "stairs" -> List.of(
                    new float[]{-0.5f, 0f, -0.5f, 0.5f, 0.5f, 0.5f},
                    new float[]{-0.5f, 0.5f, 0.0f, 0.5f, 1.0f, 0.5f}
            );
            case "slope" -> List.of(
                    new float[]{-0.5f, 0f, -0.5f, 0.5f, 0.25f, 0.5f},
                    new float[]{-0.5f, 0.25f, -0.25f, 0.5f, 0.5f, 0.5f},
                    new float[]{-0.5f, 0.5f, 0.0f, 0.5f, 0.75f, 0.5f},
                    new float[]{-0.5f, 0.75f, 0.25f, 0.5f, 1.0f, 0.5f}
            );
            default -> List.of(new float[]{-0.5f, 0f, -0.5f, 0.5f, 1.0f, 0.5f});
        };
    }

    private static List<float[]> computeGeoModelHitboxes(GeoModelData.GeoModel model, float scale) {
        List<float[]> out = new ArrayList<>();
        if (model == null || model.rootBones == null) return out;
        PoseStack calc = new PoseStack();
        if (Math.abs(scale - 1.0f) > 0.005f) calc.scale(scale, scale, scale);
        for (GeoModelData.Bone root : model.rootBones) {
            collectGeoHitboxes(root, calc, out);
        }
        return out;
    }

    private static void collectGeoHitboxes(GeoModelData.Bone bone, PoseStack pose, List<float[]> out) {
        pose.pushPose();
        float px = -bone.pivot[0] / 16f;
        float py = bone.pivot[1] / 16f;
        float pz = bone.pivot[2] / 16f;
        pose.translate(px, py, pz);
        if (bone.bindRotDeg[2] != 0f) pose.mulPose(Axis.ZP.rotationDegrees(bone.bindRotDeg[2]));
        if (bone.bindRotDeg[1] != 0f) pose.mulPose(Axis.YP.rotationDegrees(-bone.bindRotDeg[1]));
        if (bone.bindRotDeg[0] != 0f) pose.mulPose(Axis.XP.rotationDegrees(-bone.bindRotDeg[0]));
        pose.translate(-px, -py, -pz);

        Matrix4f boneMat = pose.last().pose();
        org.joml.Vector4f v = new org.joml.Vector4f();
        for (GeoModelData.Cube c : bone.cubes) {
            Matrix4f cm = new Matrix4f(boneMat);
            float[] rot = c.rotationDeg();
            if (rot[0] != 0f || rot[1] != 0f || rot[2] != 0f) {
                float cpx = -c.pivot()[0] / 16f;
                float cpy = c.pivot()[1] / 16f;
                float cpz = c.pivot()[2] / 16f;
                cm.translate(cpx, cpy, cpz);
                if (rot[2] != 0f) cm.rotateZ((float) Math.toRadians(rot[2]));
                if (rot[1] != 0f) cm.rotateY((float) Math.toRadians(-rot[1]));
                if (rot[0] != 0f) cm.rotateX((float) Math.toRadians(-rot[0]));
                cm.translate(-cpx, -cpy, -cpz);
            }
            float inf = c.inflate();
            float x1 = -(c.origin()[0] + c.size()[0] + inf) / 16f;
            float x2 = -(c.origin()[0] - inf) / 16f;
            float y1 = (c.origin()[1] - inf) / 16f;
            float y2 = (c.origin()[1] + c.size()[1] + inf) / 16f;
            float z1 = (c.origin()[2] - inf) / 16f;
            float z2 = (c.origin()[2] + c.size()[2] + inf) / 16f;
            float bx1 = Float.POSITIVE_INFINITY, by1 = Float.POSITIVE_INFINITY, bz1 = Float.POSITIVE_INFINITY;
            float bx2 = Float.NEGATIVE_INFINITY, by2 = Float.NEGATIVE_INFINITY, bz2 = Float.NEGATIVE_INFINITY;
            float[] xs = {x1, x2}, ys = {y1, y2}, zs = {z1, z2};
            for (float vx : xs) {
                for (float vy : ys) {
                    for (float vz : zs) {
                        v.set(vx, vy, vz, 1f).mul(cm);
                        if (v.x < bx1) bx1 = v.x;
                        if (v.y < by1) by1 = v.y;
                        if (v.z < bz1) bz1 = v.z;
                        if (v.x > bx2) bx2 = v.x;
                        if (v.y > by2) by2 = v.y;
                        if (v.z > bz2) bz2 = v.z;
                    }
                }
            }
            if (bx1 <= bx2 && by1 <= by2 && bz1 <= bz2) {
                out.add(new float[]{bx1, by1, bz1, bx2, by2, bz2});
            }
        }
        for (GeoModelData.Bone child : bone.children) {
            collectGeoHitboxes(child, pose, out);
        }
        pose.popPose();
    }

    private static String qualifyWithNamespace(String rawSpec, String scriptNs) {
        if (rawSpec == null || rawSpec.isBlank()) return "";
        String s = rawSpec.strip();
        if (s.contains(":") || s.startsWith("assets/") || s.startsWith("resources/")) return s;
        String ns = (scriptNs == null || scriptNs.isBlank()) ? "scriptcraft" : scriptNs.strip().toLowerCase(Locale.ROOT);
        return ns + ":" + s;
    }

    private static String detectScriptNamespace(List<String> lines) {
        if (lines == null) return "scriptcraft";
        for (String raw : lines) {
            String stripped = raw.strip();
            if (stripped.isEmpty() || stripped.startsWith("#")) continue;
            if (indentWidth(raw) == 0) {
                String lower = stripped.toLowerCase(Locale.ROOT);
                if (lower.startsWith("namespace ") || lower.startsWith("namespace:")) {
                    String nsRaw = stripInlineComment(stripped.substring("namespace".length())).strip();
                    if (nsRaw.startsWith(":")) nsRaw = nsRaw.substring(1).strip();
                    nsRaw = unquote(nsRaw).strip().toLowerCase(Locale.ROOT);
                    if (!nsRaw.isEmpty() && nsRaw.matches("[a-z0-9_.-]+")) return nsRaw;
                }
            }
        }
        return "scriptcraft";
    }

    // =========================================================================
    // 8. ИНСПЕКТОР СВОЙСТВ + ВЫПАДАЮЩИЕ SELECT-МЕНЮ + АВТОДОПОЛНЕНИЕ РЕСУРСОВ
    // =========================================================================

    private static void renderPropertyInspector(GuiGraphics g, Font font, FeatureEntry fe,
                                                int x, int y, int w, int h, int mx, int my) {
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 7.0f, 0xEE131B2A, 0xEE0F1623, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 7.0f, 1.0f, EDGE, EDGE);

        boolean ru = isRu();
        String hdr = tr("Свойства · ", "Properties · ") + fe.kind.label(ru);
        g.drawString(font, trimWidth(font, hdr, w - 16), x + 10, y + 8, GOLD, false);
        g.fill(x + 6, y + 21, x + w - 6, y + 22, EDGE);

        int viewX = x + 6, viewY = y + 25, viewW = w - 16, viewH = Math.max(20, h - 30);
        List<PropSpec> specs = propSpecsFor(fe.kind);
        g.enableScissor(viewX, viewY, viewX + viewW, viewY + viewH);

        int scrollPx = Math.round(propScrollVis);
        int cy = viewY - scrollPx;
        String lastSec = "";
        int labelW = Math.min(118, Math.max(78, viewW / 3 + 12));
        int ctrlX = viewX + labelW + 4;
        int ctrlW = Math.max(64, viewW - labelW - 6);

        for (PropSpec sp : specs) {
            String sec = ru ? sp.sectionRu : sp.sectionEn;
            if (!sec.equals(lastSec)) {
                lastSec = sec;
                if (cy + 14 >= viewY && cy <= viewY + viewH) {
                    g.drawString(font, sec.toUpperCase(Locale.ROOT), viewX + 2, cy + 3, ACCENT, false);
                    g.fill(viewX + 2, cy + 13, viewX + viewW - 2, cy + 14, 0x4438BDF8);
                }
                cy += 17;
            }
            int rowH = 18;
            boolean vis = cy + rowH >= viewY && cy <= viewY + viewH;
            if (vis) {
                boolean inViewY = my >= viewY && my < viewY + viewH;
                int hitY1 = Math.max(viewY, cy + 1);
                int hitY2 = Math.min(viewY + viewH, cy + 17);
                int hitH = Math.max(0, hitY2 - hitY1);
                g.drawString(font, trimWidth(font, ru ? sp.ru : sp.en, labelW - 2), viewX + 2, cy + 5, TEXT, false);
                String val = fe.props.getOrDefault(sp.key, sp.defaultVal == null ? "" : sp.defaultVal);

                switch (sp.type) {
                    case BOOL -> {
                        boolean on = "true".equalsIgnoreCase(val);
                        boolean hot = inViewY && mx >= ctrlX && mx < ctrlX + 56 && my >= cy + 1 && my < cy + 17;
                        float ht = animHover("prop_bool:" + sp.key, hot);
                        int bg = on ? lerpColor(0xFF1F543E, 0xFF2E7858, ht) : lerpColor(ROW_BG, ROW_HOT, ht);
                        int brd = on ? GREEN : lerpColor(EDGE, EDGE_HOT, ht);
                        NanoVgEngine.nvgFillRoundedSolid(g, ctrlX, cy + 1, 56, 16, 4.0f, bg);
                        NanoVgEngine.nvgStrokeRoundedRect(g, ctrlX, cy + 1, 56, 16, 4.0f, 1.0f, brd, brd);
                        String txt = on ? tr("ВКЛ", "ON") : tr("ВЫКЛ", "OFF");
                        g.drawString(font, txt, ctrlX + (56 - font.width(txt)) / 2, cy + 5, on ? GREEN : lerpColor(MUTED, TEXT, ht), false);
                        if (hitH > 0) nonUiHits.add(new HitRect(ctrlX, hitY1, 56, hitH, "prop_bool:" + sp.key, null));
                    }
                    case SELECT -> {
                        boolean open = sp.key.equals(selectPopupKey);
                        boolean hot = inViewY && mx >= ctrlX && mx < ctrlX + ctrlW && my >= cy + 1 && my < cy + 17;
                        float ht = animHover("prop_sel:" + sp.key, hot);
                        int bg = open ? ROW_SEL : lerpColor(ROW_BG, ROW_HOT, ht);
                        int brd = open ? GOLD : lerpColor(EDGE, ACCENT, ht);
                        NanoVgEngine.nvgFillRoundedSolid(g, ctrlX, cy + 1, ctrlW, 16, 4.0f, bg);
                        NanoVgEngine.nvgStrokeRoundedRect(g, ctrlX, cy + 1, ctrlW, 16, 4.0f, 1.0f, brd, brd);
                        g.drawString(font, trimWidth(font, val, ctrlW - 18), ctrlX + 5, cy + 5, open ? GOLD : TEXT, false);
                        g.drawString(font, open ? "▴" : "▾", ctrlX + ctrlW - 10, cy + 5, open ? GOLD : lerpColor(MUTED, ACCENT, ht), false);
                        if (hitH > 0) nonUiHits.add(new HitRect(ctrlX, hitY1, ctrlW, hitH,
                                "prop_select:" + sp.key + ":" + ctrlX + ":" + (cy + 18) + ":" + ctrlW,
                                tr("Открыть список вариантов", "Open select menu")));
                    }
                    case TEXT, COLOR -> {
                        int fx = ctrlX, fw = ctrlW;
                        if (sp.type == PropType.COLOR) {
                            int swCol = parseHexArgb(val, 0);
                            boolean swActive = colorPickerOpen && sp.key.equals(colorPickerPropKey);
                            boolean swHot = inViewY && mx >= ctrlX && mx < ctrlX + 15 && my >= cy + 1 && my < cy + 17;
                            float sht = animHover("prop_sw:" + sp.key, swHot);
                            // Шахматка под полупрозрачным цветом + кликабельный NanoVG свотч палитры
                            NanoVgEngine.nvgFillRoundedSolid(g, ctrlX, cy + 2, 14, 14, 3.0f, 0xFF1A2233);
                            g.fill(ctrlX + 2, cy + 4, ctrlX + 7, cy + 9, 0xFF2B3548);
                            g.fill(ctrlX + 7, cy + 9, ctrlX + 12, cy + 14, 0xFF2B3548);
                            if (swCol != 0) {
                                NanoVgEngine.nvgFillRoundedSolid(g, ctrlX, cy + 2, 14, 14, 3.0f, swCol);
                            }
                            int swBrd = swActive ? GOLD : lerpColor(EDGE_HOT, GOLD, sht);
                            NanoVgEngine.nvgStrokeRoundedRect(g, ctrlX, cy + 2, 14, 14, 3.0f, swActive ? 1.4f : 1.0f, swBrd, swBrd);
                            if (hitH > 0) {
                                nonUiHits.add(new HitRect(ctrlX, hitY1, 15, hitH, "prop_color:" + sp.key,
                                        tr("Открыть палитру NanoVG", "Open NanoVG Palette")));
                                if (swHot) {
                                    hoverTip = tr("Открыть палитру NanoVG", "Open NanoVG Palette");
                                    hoverTipX = mx + 8; hoverTipY = my - 4;
                                }
                            }
                            fx += 17; fw = Math.max(40, fw - 17);
                        } else if (isFormattedTextKey(sp.key) && fw >= 54) {
                            // Кнопка «◈» палитры NanoVG для вставки &#RRGGBB / RGB прямо в текст!
                            int pbx = fx + fw - 15;
                            boolean pbActive = colorPickerOpen && colorPickerPropKey == null && sp.key.equals(colorPickerTextTargetKey);
                            boolean pbHot = inViewY && mx >= pbx && mx < pbx + 15 && my >= cy + 1 && my < cy + 17;
                            float pht = animHover("prop_tc:" + sp.key, pbHot);
                            int pBg = pbActive ? ROW_SEL : lerpColor(ROW_BG, ROW_HOT, pht);
                            int pBrd = pbActive ? GOLD : lerpColor(EDGE, GOLD, pht);
                            NanoVgEngine.nvgFillRoundedSolid(g, pbx, cy + 1, 15, 16, 3.0f, pBg);
                            NanoVgEngine.nvgStrokeRoundedRect(g, pbx, cy + 1, 15, 16, 3.0f, 1.0f, pBrd, pBrd);
                            g.drawString(font, "◈", pbx + 4, cy + 5, pbActive ? GOLD : lerpColor(ACCENT, GOLD, pht), false);
                            if (hitH > 0) {
                                nonUiHits.add(new HitRect(pbx, hitY1, 15, hitH, "prop_text_color:" + sp.key,
                                        tr("Палитра NanoVG: выбрать и вставить HEX/RGB цвет в текст", "NanoVG Palette: pick & insert HEX/RGB color into text")));
                                if (pbHot) {
                                    hoverTip = tr("Палитра NanoVG (+HEX/RGB в текст)", "NanoVG Palette (+HEX/RGB to text)");
                                    hoverTipX = mx + 8; hoverTipY = my - 4;
                                }
                            }
                            fw -= 17;
                        }
                        // Кнопки - / + прямо для near_fade (радиус затемнения при подходе)
                        if ("near_fade".equals(sp.key) && fw >= 64) {
                            int effMy = inViewY ? my : -9999;
                            addBtn(g, font, nonUiHits, mx, effMy, fx, cy + 1, 14, 16, "-", "step:near_fade:-1",
                                    tr("Уменьшить радиус затемнения (-1)", "Decrease fade radius (-1)"), false, 0);
                            addBtn(g, font, nonUiHits, mx, effMy, fx + fw - 14, cy + 1, 14, 16, "+", "step:near_fade:1",
                                    tr("Увеличить радиус затемнения (+1)", "Increase fade radius (+1)"), false, 0);
                            fx += 16; fw -= 32;
                        }
                        boolean foc = sp.key.equals(focusedPropKey);
                        if (foc) {
                            propField.render(g, font, fx, cy + 1, fw, 16, true, sp.placeholder,
                                    0xFF0E1522, ACCENT, TEXT, MUTED);
                            acX = fx;
                            acY = cy + 18;
                            acW = Math.max(150, fw);
                        } else {
                            boolean hot = inViewY && mx >= fx && mx < fx + fw && my >= cy + 1 && my < cy + 17;
                            float fht = animHover("prop_txt:" + sp.key, hot);
                            NanoVgEngine.nvgFillRoundedSolid(g, fx, cy + 1, fw, 16, 3.0f, lerpColor(0xFF101826, 0xFF172236, fht));
                            NanoVgEngine.nvgStrokeRoundedRect(g, fx, cy + 1, fw, 16, 3.0f, 1.0f, lerpColor(EDGE, EDGE_HOT, fht), lerpColor(EDGE, EDGE_HOT, fht));
                            String show = val.isEmpty() ? sp.placeholder : val;
                            g.drawString(font, trimWidth(font, show, fw - 8), fx + 4, cy + 5,
                                    val.isEmpty() ? MUTED : TEXT, false);
                        }
                        if (hitH > 0) nonUiFieldHits.add(new HitRect(fx, hitY1, fw, hitH, sp.key, null));
                    }
                }
            }
            cy += rowH + 2;
        }
        g.disableScissor();

        int totalContentH = (cy + scrollPx) - viewY + 8;
        propMaxScroll = Math.max(0, totalContentH - viewH);
        propScroll = Math.max(0, Math.min(propScroll, propMaxScroll));
        propSb.draw(g, x + w - 7, viewY, 4, viewH, Math.round(propScrollVis), propMaxScroll, viewH, mx, my);
    }

    private static void renderSelectPopup(GuiGraphics g, Font font, FeatureEntry fe, int mx, int my) {
        selectHits.clear();
        PropSpec sp = findPropSpec(fe.kind, selectPopupKey);
        if (sp == null || sp.options == null || sp.options.length == 0) {
            selectPopupKey = null;
            return;
        }
        float ease = easeOutCubic(selectPopupAnim);
        int slideY = Math.round((1f - ease) * -6f);
        String curVal = fe.props.getOrDefault(sp.key, sp.defaultVal == null ? "" : sp.defaultVal);
        int vis = Math.min(9, sp.options.length);
        selectMaxScroll = Math.max(0, sp.options.length - vis);
        selectScroll = Math.max(0, Math.min(selectScroll, selectMaxScroll));

        int dw = Math.max(120, selectW);
        int dh = vis * 15 + 6;
        int dx = Math.max(lastAreaX + 4, Math.min(selectX, lastAreaX + lastAreaW - dw - 4));
        int dy = Math.max(lastAreaY + TOP_BAR_H + 2, Math.min(selectY, lastAreaY + lastAreaH - dh - 4)) + slideY;

        NanoVgEngine.nvgDropShadow(g, dx, dy, dw, dh, 5.0f, 5.0f, 2.0f, scaleAlpha(0x88000000, ease));
        NanoVgEngine.nvgFillRoundedGradient(g, dx, dy, dw, dh, 5.0f, scaleAlpha(0xFA131C2D, ease), scaleAlpha(0xFA0D1320, ease), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, dx, dy, dw, dh, 5.0f, 1.0f, scaleAlpha(GOLD, ease), scaleAlpha(GOLD, ease));

        for (int i = 0; i < vis; i++) {
            String opt = sp.options[selectScroll + i];
            int iy = dy + 3 + i * 15;
            boolean sel = opt.equalsIgnoreCase(curVal);
            boolean hot = mx >= dx + 2 && mx < dx + dw - 2 && my >= iy && my < iy + 15;
            float ht = animHover("sel_opt:" + i, hot);
            if (sel || ht > 0.02f) {
                int rBg = sel ? ROW_SEL : scaleAlpha(ROW_HOT, ht);
                NanoVgEngine.nvgFillRoundedSolid(g, dx + 2, iy, dw - 4, 15, 3.0f, rBg);
            }
            if (sel) g.drawString(font, "✓", dx + 6, iy + 3, GREEN, false);
            g.drawString(font, trimWidth(font, opt, dw - 22), dx + 17, iy + 3, sel ? GOLD : lerpColor(TEXT, 0xFFFFFFFF, ht), false);
            selectHits.add(new HitRect(dx + 2, iy, dw - 4, 15, "pick_sel:" + opt, null));
        }
        if (selectMaxScroll > 0) {
            selectSb.draw(g, dx + dw - 6, dy + 3, 4, dh - 6, selectScroll, selectMaxScroll, vis, mx, my);
        }
    }

    private static void renderAutocompletePopup(GuiGraphics g, Font font, int mx, int my) {
        acHits.clear();
        if (acItems.isEmpty()) return;
        float ease = easeOutCubic(acPopupAnim);
        int slideY = Math.round((1f - ease) * -5f);
        int vis = Math.min(8, acItems.size());
        int dw = Math.max(175, Math.min(290, acW + 40));
        int dh = vis * 15 + 6;
        int dx = Math.max(lastAreaX + 4, Math.min(acX, lastAreaX + lastAreaW - dw - 4));
        int dy = acY;
        if (dy + dh > lastAreaY + lastAreaH - 4) dy = Math.max(lastAreaY + TOP_BAR_H + 2, acY - dh - 19);
        dy += slideY;

        NanoVgEngine.nvgDropShadow(g, dx, dy, dw, dh, 5.0f, 5.0f, 2.0f, scaleAlpha(0x88000000, ease));
        NanoVgEngine.nvgFillRoundedGradient(g, dx, dy, dw, dh, 5.0f, scaleAlpha(0xFA111A2B, ease), scaleAlpha(0xFA0C121E, ease), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, dx, dy, dw, dh, 5.0f, 1.0f, scaleAlpha(ACCENT, ease), scaleAlpha(ACCENT, ease));

        for (int i = 0; i < vis; i++) {
            ClientResourceCatalog.Entry e = acItems.get(i);
            int iy = dy + 3 + i * 15;
            boolean sel = i == acSelectedIdx;
            boolean hot = mx >= dx + 2 && mx < dx + dw - 2 && my >= iy && my < iy + 15;
            float ht = animHover("ac_opt:" + i, hot);
            if (sel || ht > 0.02f) {
                NanoVgEngine.nvgFillRoundedSolid(g, dx + 2, iy, dw - 4, 15, 3.0f, sel ? ROW_SEL : scaleAlpha(ROW_HOT, ht));
            }
            int tagW = font.width(e.tag()) + 8;
            g.drawString(font, e.tag(), dx + dw - tagW - 2, iy + 3, MUTED, false);
            g.drawString(font, trimWidth(font, e.id(), dw - tagW - 12), dx + 6, iy + 3, sel ? GOLD : lerpColor(TEXT, 0xFFFFFFFF, ht), false);
            acHits.add(new HitRect(dx + 2, iy, dw - 4, 15, "pick_ac:" + i, null));
        }
    }

    // =========================================================================
    // 8.5. ПАЛИТРА NanoVG (HSV + ALPHA + 10 СЛОТОВ + &0-&f + HEX/RGB/+ТЕКСТ)
    // =========================================================================

    private static boolean isFormattedTextKey(String key) {
        return "text".equals(key) || "lines".equals(key) || "distance_text".equals(key)
                || "named".equals(key) || "name".equals(key) || "lore".equals(key)
                || "greeting".equals(key) || "farewell".equals(key)
                || "e_name".equals(key) || "e_lore".equals(key);
    }

    private static String defaultTextKeyFor(FeatureKind kind) {
        return switch (kind) {
            case WAYPOINT -> "text";
            case NPC -> "named";
            case ATTRIBUTE -> "default";
            case REGION -> "greeting";
            case SCHEMATIC -> "id";
            case LOOT -> "e_name";
            case PARTICLE -> "sprite";
            case PROP -> "item";
            case ENTITY, BLOCK, ITEM -> "name";
            default -> "text";
        };
    }

    private static void loadHsbFromArgb(int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int gr = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        float[] hsb = java.awt.Color.RGBtoHSB(r, gr, b, null);
        cpHue = hsb[0];
        cpSat = hsb[1];
        cpBri = hsb[2];
        cpAlpha = (argb == 0) ? 1.0f : (a / 255f);
    }

    private static int currentPickerArgb() {
        int rgb = java.awt.Color.HSBtoRGB(cpHue, cpSat, cpBri) & 0x00FFFFFF;
        int a = colorPickerHasAlpha ? Mth.clamp(Math.round(cpAlpha * 255f), 0, 255) : 255;
        return (a << 24) | rgb;
    }

    private static String formatPickerHex(int argb, boolean withAlpha) {
        if (withAlpha && ((argb >>> 24) & 0xFF) < 255) {
            return String.format(Locale.ROOT, "#%08X", argb);
        }
        return String.format(Locale.ROOT, "#%06X", argb & 0x00FFFFFF);
    }

    private static void openColorPickerForProp(FeatureEntry fe, String key) {
        if (fe == null || key == null) return;
        commitFocusedProp();
        selectPopupKey = null;
        colorPickerOpen = true;
        colorPickerPropKey = key;
        colorPickerTextTargetKey = defaultTextKeyFor(fe.kind);
        colorPickerHasAlpha = "bg".equals(key) || "border".equals(key);
        cpUndoPushed = false;
        cpDragMode = 0;
        colorPopupAnim = 0f;
        int curCol = parseHexArgb(fe.props.get(key), "bg".equals(key) ? HudOp.Waypoint.DEFAULT_BG : 0xFFFFD166);
        loadHsbFromArgb(curCol != 0 ? curCol : 0xFF38BDF8);
    }

    private static void openColorPickerForText(FeatureEntry fe, @Nullable String textKey) {
        if (fe == null) return;
        commitFocusedProp();
        selectPopupKey = null;
        colorPickerOpen = true;
        colorPickerPropKey = null;
        colorPickerTextTargetKey = (textKey != null && !textKey.isBlank()) ? textKey : defaultTextKeyFor(fe.kind);
        colorPickerHasAlpha = false;
        cpUndoPushed = false;
        cpDragMode = 0;
        colorPopupAnim = 0f;
    }

    private static void applyColorPickerToProp(@Nullable FeatureEntry cur) {
        if (cur == null) return;
        int argb = currentPickerArgb();
        if (cpActiveSlot >= 0 && cpActiveSlot < CP_SLOTS.length) {
            CP_SLOTS[cpActiveSlot] = argb;
            CP_SLOT_USED[cpActiveSlot] = true;
        }
        if (colorPickerPropKey == null) return;
        if (!cpUndoPushed) {
            pushNonUiUndo(cur);
            cpUndoPushed = true;
        }
        cur.props.put(colorPickerPropKey, formatPickerHex(argb, colorPickerHasAlpha));
        if ("beam_color".equals(colorPickerPropKey)) {
            cur.props.put("beam", "true");
        }
        nonUiDirty = true;
    }

    private static void renderColorPickerPopup(GuiGraphics g, Font font, FeatureEntry fe, int mx, int my) {
        float ease = easeOutCubic(colorPopupAnim);
        int slideY = Math.round((1f - ease) * -8f);
        int pw = CP_W;
        int ph = CP_H;
        cpX = Math.max(lastAreaX + 6, Math.min(propPanelX - pw - 8, lastAreaX + lastAreaW - pw - 6));
        cpY = Math.max(lastAreaY + TOP_BAR_H + 6, Math.min(propPanelY + 26, lastAreaY + lastAreaH - ph - 6)) + slideY;

        NanoVgEngine.nvgDropShadow(g, cpX, cpY, pw, ph, 7.0f, 7.0f, 2.5f, scaleAlpha(0x88000000, ease));
        NanoVgEngine.nvgFillRoundedGradient(g, cpX, cpY, pw, ph, 7.0f, scaleAlpha(0xFC141C2D, ease), scaleAlpha(0xFC0D1320, ease), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, cpX, cpY, pw, ph, 7.0f, 1.1f, scaleAlpha(GOLD, ease), scaleAlpha(EDGE_HOT, ease));

        PropSpec sp = colorPickerPropKey != null ? findPropSpec(fe.kind, colorPickerPropKey) : null;
        String hdr = sp != null
                ? tr("Палитра · ", "Palette · ") + (isRu() ? sp.ru : sp.en)
                : tr("Палитра NanoVG (текст)", "NanoVG Palette (text)");
        g.drawString(font, trimWidth(font, hdr, pw - 26), cpX + 8, cpY + 6, GOLD, false);
        boolean closeHot = mx >= cpX + pw - 17 && mx < cpX + pw - 4 && my >= cpY + 4 && my < cpY + 16;
        g.drawString(font, "×", cpX + pw - 13, cpY + 5, closeHot ? RED : MUTED, false);

        // 1. SV-квадрат (Saturation x Brightness)
        int svX = cpX + 8;
        int svY = cpY + 20;
        int svW = 122;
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
        borderRect(g, svX, svY, svW, svH, EDGE_HOT);
        int curSvX = svX + Math.round(cpSat * (svW - 1));
        int curSvY = svY + Math.round((1f - cpBri) * (svH - 1));
        borderRect(g, curSvX - 2, curSvY - 2, 5, 5, 0xFFFFFFFF);

        // 2. Полоса оттенка (Hue)
        int hueX = svX + svW + 6;
        int hueW = 14;
        for (int py = 0; py < svH; py += 2) {
            float hh = (float) py / Math.max(1, svH - 1);
            int rgb = java.awt.Color.HSBtoRGB(hh, 1f, 1f) | 0xFF000000;
            g.fill(hueX, svY + py, hueX + hueW, Math.min(svY + svH, svY + py + 2), rgb);
        }
        borderRect(g, hueX, svY, hueW, svH, EDGE_HOT);
        int curHY = svY + Math.round(cpHue * (svH - 1));
        g.fill(hueX - 1, curHY - 1, hueX + hueW + 1, curHY + 1, 0xFFFFFFFF);

        // 3. Полоса прозрачности (Alpha) с шахматным фоном
        int alpX = hueX + hueW + 5;
        int alpW = 13;
        int pureRgb = java.awt.Color.HSBtoRGB(cpHue, cpSat, cpBri) & 0x00FFFFFF;
        for (int py = 0; py < svH; py += 4) {
            g.fill(alpX, svY + py, alpX + alpW, Math.min(svY + svH, svY + py + 4), ((py / 4) % 2 == 0) ? 0xFF1F2A3C : 0xFF121826);
        }
        for (int py = 0; py < svH; py += 2) {
            float a = 1.0f - (float) py / Math.max(1, svH - 1);
            int col = (Math.round(a * 255f) << 24) | pureRgb;
            g.fill(alpX, svY + py, alpX + alpW, Math.min(svY + svH, svY + py + 2), col);
        }
        borderRect(g, alpX, svY, alpW, svH, EDGE_HOT);
        int curAY = svY + Math.round((1f - cpAlpha) * (svH - 1));
        g.fill(alpX - 1, curAY - 1, alpX + alpW + 1, curAY + 1, 0xFFFFFFFF);

        // 4. 10 быстрых слотов палитры NanoVG
        int slY = svY + svH + 6;
        int slW = 14;
        for (int i = 0; i < CP_SLOTS.length; i++) {
            int sx = cpX + 8 + i * (slW + 2);
            boolean has = CP_SLOT_USED[i];
            boolean act = i == cpActiveSlot;
            boolean hot = mx >= sx && mx < sx + slW && my >= slY && my < slY + 11;
            NanoVgEngine.nvgFillRoundedSolid(g, sx, slY, slW, 11, 2.0f, has ? CP_SLOTS[i] : 0xFF0B101A);
            NanoVgEngine.nvgStrokeRoundedRect(g, sx, slY, slW, 11, 2.0f, 1.0f,
                    act ? GOLD : (hot ? ACCENT : EDGE), act ? GOLD : (hot ? ACCENT : EDGE));
        }

        // 5. Ванильные цвета Minecraft (&0–&f)
        int vanY = slY + 15;
        g.drawString(font, tr("Ванильные (&0–&f):", "Vanilla (&0–&f):"), cpX + 8, vanY, MUTED, false);
        int gridY = vanY + 11;
        int cw = 18, ch = 15;
        for (int i = 0; i < VANILLA_COLORS.length; i++) {
            int vx = cpX + 8 + (i % 8) * (cw + 2);
            int vy = gridY + (i / 8) * (ch + 2);
            int vc = VANILLA_COLORS[i];
            boolean vHot = mx >= vx && mx < vx + cw && my >= vy && my < vy + ch;
            NanoVgEngine.nvgFillRoundedSolid(g, vx, vy, cw, ch, 2.5f, vc);
            NanoVgEngine.nvgStrokeRoundedRect(g, vx, vy, cw, ch, 2.5f, 1.0f, vHot ? GOLD : 0xFF2B364A, vHot ? GOLD : 0xFF2B364A);
            int lum = (((vc >> 16) & 0xFF) * 299 + ((vc >> 8) & 0xFF) * 587 + (vc & 0xFF) * 114) / 1000;
            g.drawString(font, VANILLA_CODES[i], vx + 2, vy + 4, lum > 130 ? 0xFF0A0E15 : 0xFFE8EDF5, false);
        }

        // 6. Текущий код HEX / RGB + кнопки копирования и вставки в текст
        int codeY = gridY + 36;
        int curR = (pureRgb >> 16) & 0xFF;
        int curG = (pureRgb >> 8) & 0xFF;
        int curB = pureRgb & 0xFF;
        String hexTag = String.format(Locale.ROOT, "&#%06X", pureRgb);
        String rgbShort = curR + "," + curG + "," + curB;
        NanoVgEngine.nvgFillRoundedSolid(g, cpX + 8, codeY, 13, 11, 2.0f, currentPickerArgb());
        NanoVgEngine.nvgStrokeRoundedRect(g, cpX + 8, codeY, 13, 11, 2.0f, 1.0f, EDGE_HOT, EDGE_HOT);
        g.drawString(font, hexTag + "  " + rgbShort, cpX + 25, codeY + 2, TEXT, false);

        int btnY = codeY + 14;
        int bW1 = 48, bW2 = 48, bW3 = pw - 16 - bW1 - bW2 - 6;
        int bX1 = cpX + 8, bX2 = bX1 + bW1 + 3, bX3 = bX2 + bW2 + 3;
        drawMiniCpBtn(g, font, bX1, btnY, bW1, 15, "HEX", mx, my, ACCENT, GOLD);
        drawMiniCpBtn(g, font, bX2, btnY, bW2, 15, "RGB", mx, my, ACCENT, GOLD);
        drawMiniCpBtn(g, font, bX3, btnY, bW3, 15, tr("+Текст", "+Text"), mx, my, GREEN, GREEN);

        // 7. Кнопка сброса / прозрачный (none)
        int clrY = btnY + 19;
        drawMiniCpBtn(g, font, cpX + 8, clrY, pw - 16, 14,
                colorPickerPropKey != null ? tr("Сбросить / Прозрачный (none)", "Clear / Transparent (none)") : tr("Закрыть палитру", "Close Palette"),
                mx, my, RED, RED);
    }

    private static void drawMiniCpBtn(GuiGraphics g, Font font, int x, int y, int w, int h,
                                      String label, int mx, int my, int hotBrd, int hotTxt) {
        boolean hot = mx >= x && mx < x + w && my >= y && my < y + h;
        float t = animHover("cp_btn:" + label, hot);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, h, 3.5f, lerpColor(ROW_BG, ROW_SEL, t));
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 3.5f, 1.0f, lerpColor(EDGE, hotBrd, t), lerpColor(EDGE, hotBrd, t));
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, lerpColor(TEXT, hotTxt, t), false);
    }

    private static boolean handleColorPickerClick(FeatureEntry cur, int mx, int my) {
        int pw = CP_W, ph = CP_H;
        if (mx < cpX || mx >= cpX + pw || my < cpY || my >= cpY + ph) {
            colorPickerOpen = false;
            cpDragMode = 0;
            return true;
        }
        if (mx >= cpX + pw - 18 && mx < cpX + pw - 3 && my >= cpY + 3 && my < cpY + 17) {
            colorPickerOpen = false;
            cpDragMode = 0;
            return true;
        }
        int svX = cpX + 8, svY = cpY + 20, svW = 122, svH = 84;
        if (mx >= svX && mx < svX + svW && my >= svY && my < svY + svH) {
            cpDragMode = 1;
            updateColorPickerDrag(cur, mx, my);
            return true;
        }
        int hueX = svX + svW + 6, hueW = 14;
        if (mx >= hueX && mx < hueX + hueW && my >= svY && my < svY + svH) {
            cpDragMode = 2;
            updateColorPickerDrag(cur, mx, my);
            return true;
        }
        int alpX = hueX + hueW + 5, alpW = 13;
        if (mx >= alpX && mx < alpX + alpW && my >= svY && my < svY + svH) {
            cpDragMode = 3;
            updateColorPickerDrag(cur, mx, my);
            return true;
        }
        // 10 слотов палитры
        int slY = svY + svH + 6, slW = 14;
        for (int i = 0; i < CP_SLOTS.length; i++) {
            int sx = cpX + 8 + i * (slW + 2);
            if (mx >= sx && mx < sx + slW && my >= slY && my < slY + 11) {
                cpActiveSlot = i;
                if (CP_SLOT_USED[i]) {
                    loadHsbFromArgb(CP_SLOTS[i]);
                    applyColorPickerToProp(cur);
                } else {
                    CP_SLOTS[i] = currentPickerArgb();
                    CP_SLOT_USED[i] = true;
                }
                return true;
            }
        }
        // 16 ванильных цветов &0-&f
        int gridY = slY + 26, cw = 18, ch = 15;
        for (int i = 0; i < VANILLA_COLORS.length; i++) {
            int vx = cpX + 8 + (i % 8) * (cw + 2);
            int vy = gridY + (i / 8) * (ch + 2);
            if (mx >= vx && mx < vx + cw && my >= vy && my < vy + ch) {
                loadHsbFromArgb(VANILLA_COLORS[i]);
                applyColorPickerToProp(cur);
                return true;
            }
        }
        // Кнопки HEX / RGB / +Текст
        int pureRgb = java.awt.Color.HSBtoRGB(cpHue, cpSat, cpBri) & 0x00FFFFFF;
        int curR = (pureRgb >> 16) & 0xFF, curG = (pureRgb >> 8) & 0xFF, curB = pureRgb & 0xFF;
        String hexTag = String.format(Locale.ROOT, "&#%06X", pureRgb);
        String rgbTag = String.format(Locale.ROOT, "<rgb(%d,%d,%d)>", curR, curG, curB);
        int btnY = gridY + 50;
        int bW1 = 48, bW2 = 48, bW3 = pw - 16 - bW1 - bW2 - 6;
        int bX1 = cpX + 8, bX2 = bX1 + bW1 + 3, bX3 = bX2 + bW2 + 3;
        if (mx >= bX1 && mx < bX1 + bW1 && my >= btnY && my < btnY + 15) {
            Minecraft.getInstance().keyboardHandler.setClipboard(hexTag);
            ClientToasts.push(tr("&aСкопировано: &e" + hexTag, "&aCopied: &e" + hexTag));
            return true;
        }
        if (mx >= bX2 && mx < bX2 + bW2 && my >= btnY && my < btnY + 15) {
            Minecraft.getInstance().keyboardHandler.setClipboard(rgbTag);
            ClientToasts.push(tr("&aСкопировано: &e" + rgbTag, "&aCopied: &e" + rgbTag));
            return true;
        }
        if (mx >= bX3 && mx < bX3 + bW3 && my >= btnY && my < btnY + 15 && cur != null) {
            String targetKey = (colorPickerTextTargetKey != null && !colorPickerTextTargetKey.isBlank())
                    ? colorPickerTextTargetKey : defaultTextKeyFor(cur.kind);
            pushNonUiUndo(cur);
            String existing = cur.props.getOrDefault(targetKey, "");
            String updated = existing + hexTag;
            cur.props.put(targetKey, updated);
            syncPropWriteToListItem(cur, targetKey, updated);
            nonUiDirty = true;
            ClientToasts.push(tr("&aВставлено в " + targetKey + ": &e" + hexTag, "&aInserted into " + targetKey + ": &e" + hexTag));
            return true;
        }
        // Сбросить / Прозрачный (none)
        int clrY = btnY + 19;
        if (mx >= cpX + 8 && mx < cpX + pw - 8 && my >= clrY && my < clrY + 14) {
            if (colorPickerPropKey != null && cur != null) {
                pushNonUiUndo(cur);
                String cleared = ("bg".equals(colorPickerPropKey) || "border".equals(colorPickerPropKey)) ? "none" : "";
                cur.props.put(colorPickerPropKey, cleared);
                nonUiDirty = true;
            }
            colorPickerOpen = false;
            cpDragMode = 0;
            return true;
        }
        return true;
    }

    private static void updateColorPickerDrag(@Nullable FeatureEntry cur, int mx, int my) {
        int svX = cpX + 8, svY = cpY + 20, svW = 122, svH = 84;
        if (cpDragMode == 1) {
            cpSat = Mth.clamp((mx - svX) / (float) Math.max(1, svW - 1), 0f, 1f);
            cpBri = Mth.clamp(1f - (my - svY) / (float) Math.max(1, svH - 1), 0f, 1f);
            applyColorPickerToProp(cur);
        } else if (cpDragMode == 2) {
            cpHue = Mth.clamp((my - svY) / (float) Math.max(1, svH - 1), 0f, 0.9999f);
            applyColorPickerToProp(cur);
        } else if (cpDragMode == 3) {
            cpAlpha = Mth.clamp(1f - (my - svY) / (float) Math.max(1, svH - 1), 0f, 1f);
            applyColorPickerToProp(cur);
        }
    }

    private static void refreshPropAutocomplete(FeatureEntry fe, String key, String value) {
        if (fe == null || key == null) {
            acItems = List.of();
            acSelectedIdx = 0;
            return;
        }
        String q = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        List<ClientResourceCatalog.Entry> out = new ArrayList<>();

        // 1. Клипы из активного .animation.json для полей имён анимаций!
        if (key.equals("idle_animation") || key.equals("walk_animation") || key.equals("attack_animation")
                || key.equals("death_animation") || key.equals("spawn_animation")
                || key.equals("hold_geo_animation") || key.equals("release_geo_animation")
                || (fe.kind == FeatureKind.PROP && key.equals("animation"))) {
            String mSpec = qualifyWithNamespace(trimOrEmpty(fe.props.get("model")), fe.namespace);
            String animSpecRaw = fe.kind == FeatureKind.PROP ? fe.props.get("anim_file") : fe.props.get("animation");
            String animSpec = trimOrEmpty(animSpecRaw).isEmpty() ? "" : qualifyWithNamespace(trimOrEmpty(animSpecRaw), fe.namespace);
            GeoModelData.AnimationFile af = resolveEntityOrItemAnims(animSpec, mSpec);
            if (af != null) {
                for (String clip : af.clips().keySet()) {
                    if (q.isEmpty() || clip.toLowerCase(Locale.ROOT).contains(q)) {
                        out.add(new ClientResourceCatalog.Entry(clip, "clip", ClientResourceCatalog.Kind.GEO_ANIM_FILE));
                        if (out.size() >= 12) break;
                    }
                }
            }
            if (!out.isEmpty() || fe.kind != FeatureKind.PROP) {
                acItems = out;
                acSelectedIdx = 0;
                return;
            }
        }

        // 1c. Список существующих схематик на сервере для поля имени
        if (fe.kind == FeatureKind.SCHEMATIC && "id".equals(key)) {
            for (SchematicWorldEngine.SchematicSummary s : serverSchematics) {
                if (q.isEmpty() || s.name().toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(s.name(),
                            s.sizeX() + "×" + s.sizeY() + "×" + s.sizeZ(),
                            ClientResourceCatalog.Kind.MODEL_FILE));
                    if (out.size() >= 10) break;
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }

        // 1d. Список маршрутов патрулирования для поля patrol в профиле ИИ
        if (fe.kind == FeatureKind.AI && "patrol".equals(key)) {
            Set<String> seen = new LinkedHashSet<>();
            for (FeatureEntry entry : features) {
                if (entry.kind == FeatureKind.PATROL && !entry.id.isBlank()) {
                    seen.add(entry.id.strip().toLowerCase(Locale.ROOT));
                }
            }
            for (PatrolDefinition pd : ClientRegionCamera.serverPatrols()) {
                if (!pd.id().isBlank()) seen.add(pd.id());
            }
            for (String pid : seen) {
                if (q.isEmpty() || pid.contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(pid, "patrol", ClientResourceCatalog.Kind.ALL));
                    if (out.size() >= 10) break;
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }

        // 1b. Кости и карта риггинга .geo.json в редакторе 3D Prop Gizmo
        if (fe.kind == FeatureKind.PROP && ("bones".equals(key) || "map".equals(key))) {
            String mSpec = qualifyWithNamespace(trimOrEmpty(fe.props.get("model")), fe.namespace);
            GeoModelData.GeoModel gm = mSpec.isEmpty() ? null : GeoRenderer.resolveModel(mSpec);
            if (gm != null) {
                String rawVal = value == null ? "" : value;
                if ("bones".equals(key)) {
                    int sep = Math.max(rawVal.lastIndexOf(','), rawVal.lastIndexOf(';'));
                    String pfx = sep >= 0 ? rawVal.substring(0, sep + 1) : "";
                    String curTok = (sep >= 0 ? rawVal.substring(sep + 1) : rawVal).strip().toLowerCase(Locale.ROOT);
                    for (String bName : gm.bonesByName.keySet()) {
                        if (curTok.isEmpty() || bName.toLowerCase(Locale.ROOT).contains(curTok)) {
                            out.add(new ClientResourceCatalog.Entry(pfx + bName, "bone", ClientResourceCatalog.Kind.ALL));
                            if (out.size() >= 8) break;
                        }
                    }
                } else {
                    int sep = rawVal.lastIndexOf(';');
                    String pfx = sep >= 0 ? (rawVal.substring(0, sep + 1) + " ") : "";
                    String curTok = (sep >= 0 ? rawVal.substring(sep + 1) : rawVal).strip().toLowerCase(Locale.ROOT);
                    int eq = curTok.indexOf('=');
                    if (eq > 0) {
                        String bPart = curTok.substring(0, eq).strip();
                        String lPart = curTok.substring(eq + 1).strip();
                        for (String limb : new String[]{"head", "body", "right_arm", "left_arm", "right_leg", "left_leg", "off"}) {
                            if (lPart.isEmpty() || limb.contains(lPart)) {
                                out.add(new ClientResourceCatalog.Entry(pfx + bPart + "=" + limb, "limb", ClientResourceCatalog.Kind.ALL));
                            }
                        }
                    } else {
                        for (String bName : gm.bonesByName.keySet()) {
                            if (curTok.isEmpty() || bName.toLowerCase(Locale.ROOT).contains(curTok)) {
                                String autoLimb = PropManager.autoMapGeoBoneToLimb(bName);
                                out.add(new ClientResourceCatalog.Entry(pfx + bName + "=" + autoLimb, autoLimb, ClientResourceCatalog.Kind.ALL));
                                if (out.size() >= 8) break;
                            }
                        }
                    }
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }
        if (fe.kind == FeatureKind.PROP && "target".equals(key)) {
            for (String p : new String[]{"player", "npc \"guard\"", "victim", "attacker", "all players"}) {
                if (q.isEmpty() || p.toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(p, "target", ClientResourceCatalog.Kind.ALL));
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }
        if (fe.kind == FeatureKind.PARTICLE && "bone".equals(key)) {
            for (String p : new String[]{"head", "body", "right_arm", "left_arm", "right_leg", "left_leg", "feet"}) {
                if (q.isEmpty() || p.contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(p, "bone", ClientResourceCatalog.Kind.ALL));
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }

        // 2. Позиция / поворот пресеты
        if ("at".equals(key)) {
            String[] presets = {
                    "location of player",
                    "location of player ~~ vector(0, 1.5, 0)",
                    "in front of player distance 2",
                    "player",
                    "0 64 0"
            };
            for (String p : presets) {
                if (q.isEmpty() || p.toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(p, "pos", ClientResourceCatalog.Kind.ALL));
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }
        if ("facing".equals(key)) {
            for (String p : new String[]{"player", "north", "south", "east", "west"}) {
                if (q.isEmpty() || p.contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(p, "dir", ClientResourceCatalog.Kind.ALL));
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }

        if ("world".equals(key)) {
            for (String p : new String[]{"minecraft:overworld", "minecraft:the_nether", "minecraft:the_end", "any"}) {
                if (q.isEmpty() || p.contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(p, "dim", ClientResourceCatalog.Kind.ALL));
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }
        if ("hitbox".equals(key) && fe.kind == FeatureKind.BLOCK) {
            String[][] hbPresets = {
                    {"auto", "model"},
                    {"0 0 0 16 16 16", "full"},
                    {"0 0 0 16 8 16", "slab"},
                    {"0 0 0 16 2 16", "plate"},
                    {"2 0 2 14 14 14", "inset"}
            };
            for (String[] hp : hbPresets) {
                if (q.isEmpty() || hp[0].contains(q) || hp[1].contains(q)) {
                    out.add(new ClientResourceCatalog.Entry(hp[0], hp[1], ClientResourceCatalog.Kind.ALL));
                }
            }
            acItems = out;
            acSelectedIdx = 0;
            return;
        }

        // 3. Ресурсы из ClientResourceCatalog
        ClientResourceCatalog.Kind kind = switch (key) {
            case "model" -> ClientResourceCatalog.Kind.MODEL_FILE;
            case "animation", "anim_file" -> ClientResourceCatalog.Kind.GEO_ANIM_FILE;
            case "texture", "sprite", "glow_texture" -> ClientResourceCatalog.Kind.TEXTURE;
            case "skin", "glow", "cape", "layer" -> ClientResourceCatalog.Kind.SKIN_SOURCE;
            case "font" -> ClientResourceCatalog.Kind.FONT;
            case "icon" -> ClientResourceCatalog.Kind.WAYPOINT_ICON;
            case "music" -> ClientResourceCatalog.Kind.SOUND;
            case "item", "return_item", "result", "e_item",
                    "slot_0", "slot_1", "slot_2", "slot_3", "slot_4", "slot_5", "slot_6", "slot_7", "slot_8" -> ClientResourceCatalog.Kind.ITEM;
            case "spawn_entity" -> ClientResourceCatalog.Kind.GEO_OR_ENTITY;
            case "hold_player_animation", "release_player_animation" -> ClientResourceCatalog.Kind.ANIMATION;
            default -> null;
        };
        if (kind != null) {
            acItems = ClientResourceCatalog.suggest(value, kind, 8);
            acSelectedIdx = 0;
        } else {
            acItems = List.of();
            acSelectedIdx = 0;
        }
    }

    // =========================================================================
    // 9. ОДНОПАНЕЛЬНОЕ ОКНО ВЫБОРА ФИЧ (РАСКРЫВАЕМЫЕ КАТЕГОРИИ + ПОИСК + ★ ИЗБРАННОЕ)
    // =========================================================================

    private static void renderFeatureBrowser(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        browserHits.clear();
        float ease = easeOutCubic(browserAnim);
        int bgA = Math.max(0, Math.min(165, Math.round(153f * ease)));
        if (bgA > 2) g.fill(x, y, x + w, y + h, (bgA << 24) | 0x060910);

        int slideY = Math.round((1f - ease) * 14f);
        brW = Math.max(300, Math.min(w - 24, 430));
        brH = Math.max(240, Math.min(h - 24, 420));
        brX = x + (w - brW) / 2;
        brY = y + (h - brH) / 2 + slideY;

        NanoVgEngine.nvgDropShadow(g, brX, brY, brW, brH, 9.0f, 9.0f, 3.0f, scaleAlpha(0x88000000, ease));
        NanoVgEngine.nvgFillRoundedGradient(g, brX, brY, brW, brH, 8.0f, scaleAlpha(0xFC141C2B, ease), scaleAlpha(0xFC0F1522, ease), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, brX, brY, brW, brH, 8.0f, 1.2f, scaleAlpha(EDGE_HOT, ease), scaleAlpha(EDGE_HOT, ease));

        boolean ru = isRu();
        NanoVgEngine.nvgFillRoundedSolid(g, brX + 1, brY + 1, brW - 2, 26, 7.0f, scaleAlpha(PANEL_HDR, ease));
        g.fill(brX + 1, brY + 26, brX + brW - 1, brY + 27, scaleAlpha(EDGE, ease));
        g.drawString(font, tr("❖ Фичи скрипта (" + features.size() + ")", "❖ Script Features (" + features.size() + ")"),
                brX + 10, brY + 9, scaleAlpha(GOLD, ease), false);
        addBtn(g, font, browserHits, mx, my, brX + brW - 24, brY + 5, 18, 16, "✕", "br:close",
                tr("Закрыть окно (Esc)", "Close window (Esc)"), false, RED);

        // Сквозной поиск по ВСЕМ категориям и фичам
        int searchY = brY + 32, searchX = brX + 10, searchW = brW - 20;
        browserSearchField.render(g, font, searchX, searchY, searchW, 18, browserSearchFocused,
                tr("Поиск по всем категориям и фичам...", "Search across all categories & features..."),
                0xFF0C121D, browserSearchFocused ? ACCENT : EDGE, TEXT, MUTED);
        browserHits.add(new HitRect(searchX, searchY, searchW, 18, "br:search", null));
        if (!browserSearchField.value().isEmpty()) {
            addBtn(g, font, browserHits, mx, my, searchX + searchW - 18, searchY + 1, 16, 16, "×", "br:clear_search",
                    tr("Очистить поиск", "Clear search"), false, 0);
        }

        // Единая панель со списком: сверху ★ Избранные фичи, ниже раскрываемые категории
        brListX = brX + 10;
        brListY = searchY + 24;
        brListW = brW - 20;
        brListH = Math.max(80, brY + brH - brListY - 10);

        NanoVgEngine.nvgFillRoundedSolid(g, brListX, brListY, brListW, brListH, 6.0f, scaleAlpha(0xEE0D1420, ease));
        NanoVgEngine.nvgStrokeRoundedRect(g, brListX, brListY, brListW, brListH, 6.0f, 1.0f, scaleAlpha(EDGE, ease), scaleAlpha(EDGE, ease));

        int vx = brListX + 5, vy = brListY + 5, vw = brListW - 14, vh = brListH - 10;
        List<BrowserRow> rows = buildBrowserRows(features, ClientUiSettings.editorFavorites(),
                expandedKinds, browserSearchField.value());

        int brScrollPx = Math.round(browserScrollVis);
        g.enableScissor(vx, vy, vx + vw, vy + vh);
        int cy = vy - brScrollPx;

        if (rows.isEmpty()) {
            g.drawString(font, tr("Ничего не найдено.", "Nothing found."), vx + 8, cy + 10, MUTED, false);
            cy += 28;
        } else {
            for (BrowserRow row : rows) {
                switch (row.rowType()) {
                    case "fav_hdr" -> {
                        if (cy + 15 >= vy && cy <= vy + vh) {
                            g.drawString(font, tr("★ ИЗБРАННОЕ", "★ FAVORITES") + " (" + row.count() + ")", vx + 4, cy + 2, GOLD, false);
                            g.fill(vx + 4, cy + 12, vx + vw - 2, cy + 13, 0x66F0B85B);
                        }
                        cy += 16;
                    }
                    case "cat" -> {
                        FeatureKind k = row.kind();
                        int rh = 22;
                        if (cy + rh >= vy && cy <= vy + vh && k != null) {
                            boolean inVy = my >= vy && my < vy + vh;
                            int hy1 = Math.max(vy, cy);
                            int hy2 = Math.min(vy + vh, cy + rh);
                            int hh = Math.max(0, hy2 - hy1);
                            boolean hot = inVy && mx >= vx && mx < vx + vw && my >= cy && my < cy + rh;
                            float ht = animHover("br_cat:" + k.key, hot);
                            NanoVgEngine.nvgFillRoundedSolid(g, vx, cy, vw, rh, 4.0f, lerpColor(0xFF162031, 0xFF213048, ht));
                            int cBrd = row.expanded()
                                    ? lerpColor((k.color & 0x00FFFFFF) | 0x77000000, k.color, ht)
                                    : lerpColor(EDGE, EDGE_HOT, ht);
                            NanoVgEngine.nvgStrokeRoundedRect(g, vx, cy, vw, rh, 4.0f, 0.9f, cBrd, cBrd);

                            // Стрелка раскрытия категории ▾ / ▸
                            g.drawString(font, row.expanded() ? "▾" : "▸", vx + 6, cy + 7, row.expanded() ? GOLD : lerpColor(MUTED, TEXT, ht), false);
                            drawKindBadge(g, font, k, vx + 18, cy + 4);

                            // Кнопка [+] создания новой фичи этого типа справа
                            int plusX = vx + vw - 20;
                            boolean plusHot = inVy && mx >= plusX && mx < plusX + 18 && my >= cy + 2 && my < cy + rh - 2;
                            float pht = animHover("br_plus:" + k.key, plusHot);
                            NanoVgEngine.nvgFillRoundedSolid(g, plusX, cy + 2, 18, rh - 4, 3.0f, lerpColor(0xFF121C2A, 0xFF235840, pht));
                            g.drawString(font, "+", plusX + 6, cy + 7, GREEN, false);
                            if (hh > 0) browserHits.add(new HitRect(plusX, hy1, 18, hh, "br:create:" + k.key,
                                    tr("Создать: ", "Create: ") + k.label(ru)));

                            String lbl = k.label(ru) + " (" + row.count() + ")";
                            g.drawString(font, trimWidth(font, lbl, Math.max(40, plusX - (vx + 52) - 4)),
                                    vx + 52, cy + 7, row.count() > 0 ? TEXT : MUTED, false);
                            if (hh > 0) browserHits.add(new HitRect(vx, hy1, Math.max(20, plusX - vx), hh, "br:toggle_cat:" + k.key,
                                    row.expanded() ? tr("Свернуть категорию", "Collapse category") : tr("Раскрыть категорию", "Expand category")));
                        }
                        cy += rh + 3;
                    }
                    case "fav_item", "item" -> {
                        FeatureEntry fe = row.entry();
                        int rh = 26;
                        if (cy + rh >= vy && cy <= vy + vh && fe != null) {
                            boolean inVy = my >= vy && my < vy + vh;
                            int hy1 = Math.max(vy, cy);
                            int hy2 = Math.min(vy + vh, cy + rh);
                            int hh = Math.max(0, hy2 - hy1);
                            int realIdx = features.indexOf(fe);
                            boolean active = realIdx == activeFeatureIdx;
                            boolean isFavRow = "fav_item".equals(row.rowType());
                            int ix = isFavRow ? vx : (vx + 12);
                            int iw = isFavRow ? vw : (vw - 12);
                            boolean hot = inVy && mx >= ix && mx < ix + iw && my >= cy && my < cy + rh;
                            float ht = animHover("br_row:" + row.rowType() + ":" + realIdx, hot);

                            NanoVgEngine.nvgFillRoundedSolid(g, ix, cy, iw, rh, 4.0f,
                                    active ? ROW_SEL : lerpColor(ROW_BG, ROW_HOT, ht));
                            if (active) {
                                NanoVgEngine.nvgStrokeRoundedRect(g, ix, cy, iw, rh, 4.0f, 1.0f, GOLD, GOLD);
                            } else if (ht > 0.02f) {
                                int hCol = scaleAlpha(fe.kind.color, ht);
                                NanoVgEngine.nvgStrokeRoundedRect(g, ix, cy, iw, rh, 4.0f, 1.0f, hCol, hCol);
                            }

                            // Звезда ★ для самой фичи (не категории!)
                            int starX = ix + 4;
                            boolean starHot = inVy && mx >= starX && mx < starX + 14 && my >= cy + 3 && my < cy + rh - 3;
                            g.drawString(font, row.favorite() ? "★" : "☆", starX + 2, cy + 9,
                                    row.favorite() ? GOLD : (starHot ? GOLD : MUTED), false);
                            if (hh > 0) browserHits.add(new HitRect(starX, hy1, 14, hh, "br:fav_item:" + realIdx,
                                    tr("Закрепить эту фичу в избранном сверху", "Pin this feature in Favorites at top")));

                            int textX = ix + 20;
                            if (isFavRow) {
                                drawKindBadge(g, font, fe.kind, ix + 20, cy + 6);
                                textX = ix + 52;
                            }
                            int maxW = Math.max(40, ix + iw - textX - 6);
                            g.drawString(font, trimWidth(font, fe.displayName(), maxW), textX, cy + 4,
                                    active ? GOLD : (row.favorite() ? 0xFFFDE68A : lerpColor(TEXT, 0xFFFFFFFF, ht)), false);
                            g.drawString(font, trimWidth(font, fe.subtitle(), maxW), textX, cy + 14, MUTED, false);
                            if (hh > 0) browserHits.add(new HitRect(ix + 19, hy1, Math.max(10, iw - 19), hh, "br:pick:" + realIdx, null));
                        }
                        cy += rh + 2;
                    }
                }
            }
        }
        g.disableScissor();

        int totalH = (cy + brScrollPx) - vy + 6;
        browserMaxScroll = Math.max(0, totalH - vh);
        browserScroll = Math.max(0, Math.min(browserScroll, browserMaxScroll));
        browserSb.draw(g, brListX + brListW - 7, vy, 4, vh, Math.round(browserScrollVis), browserMaxScroll, vh, mx, my);
    }

    // =========================================================================
    // 10. ОБРАБОТКА ВВОДА (МЫШЬ, ПЕРЕТАСКИВАНИЕ 3D / СЛАЙДЕРА, КЛАВИАТУРА)
    // =========================================================================

    public static boolean mouseClicked(Font font, ScriptDocument doc, int mx, int my, int button) {
        ensureSynced(doc, false);

        if (browserOpen) {
            if (mx < brX || mx >= brX + brW || my < brY || my >= brY + brH) {
                browserOpen = false;
                browserSearchFocused = false;
                return true;
            }
            if (browserSb.mouseClicked(mx, my, button, browserScroll, v -> { browserScroll = v; browserScrollVis = v; })) {
                return true;
            }
            for (int i = browserHits.size() - 1; i >= 0; i--) {
                HitRect h = browserHits.get(i);
                if (!h.contains(mx, my)) continue;
                String id = h.id;
                if ("br:search".equals(id)) {
                    browserSearchFocused = true;
                    browserSearchField.mouseClicked(font, mx, my, button);
                    return true;
                }
                browserSearchFocused = false;
                if ("br:close".equals(id)) { browserOpen = false; return true; }
                if ("br:clear_search".equals(id)) { browserSearchField.setValue(""); browserScroll = 0; return true; }
                if (id.startsWith("br:toggle_cat:")) {
                    FeatureKind k = findKind(id.substring("br:toggle_cat:".length()));
                    if (k != null) {
                        if (expandedKinds.contains(k)) expandedKinds.remove(k); else expandedKinds.add(k);
                    }
                    return true;
                }
                if (id.startsWith("br:create:")) {
                    FeatureKind k = findKind(id.substring("br:create:".length()));
                    if (k != null) createAndOpenFeature(doc, k);
                    return true;
                }
                if (id.startsWith("br:fav_item:")) {
                    int idx = parseIntSafe(id.substring("br:fav_item:".length()), -1);
                    if (idx >= 0 && idx < features.size()) {
                        ClientUiSettings.toggleEditorFavorite(features.get(idx).favKey());
                    }
                    return true;
                }
                if (id.startsWith("br:pick:")) {
                    int idx = parseIntSafe(id.substring("br:pick:".length()), -1);
                    if (idx >= 0 && idx < features.size()) {
                        flushActiveEditsBeforeSwitch(doc);
                        selectFeatureIndex(doc, idx);
                        browserOpen = false;
                    }
                    return true;
                }
            }
            browserSearchFocused = false;
            return true;
        }

        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.mouseClicked(font, doc, mx, my, button);
        }

        // 0. Клик в открытую палитру NanoVG
        if (colorPickerOpen) {
            return handleColorPickerClick(cur, mx, my);
        }

        // 1. Клик в открытое выпадающее Select-меню
        if (selectPopupKey != null) {
            if (selectSb.mouseClicked(mx, my, button, selectScroll, v -> selectScroll = v)) {
                return true;
            }
            for (int i = selectHits.size() - 1; i >= 0; i--) {
                HitRect h = selectHits.get(i);
                if (h.contains(mx, my) && h.id.startsWith("pick_sel:") && cur != null) {
                    pushNonUiUndo(cur);
                    cur.props.put(selectPopupKey, h.id.substring("pick_sel:".length()));
                    nonUiDirty = true;
                    selectPopupKey = null;
                    return true;
                }
            }
            selectPopupKey = null;
            return true;
        }

        // 2. Клик в попап автодополнения ресурсов
        if (focusedPropKey != null && !acItems.isEmpty()) {
            for (int i = acHits.size() - 1; i >= 0; i--) {
                HitRect h = acHits.get(i);
                if (h.contains(mx, my) && h.id.startsWith("pick_ac:")) {
                    int idx = parseIntSafe(h.id.substring("pick_ac:".length()), -1);
                    if (idx >= 0 && idx < acItems.size()) {
                        applyAutocompleteChoice(cur, acItems.get(idx).id());
                        return true;
                    }
                }
            }
        }

        // 2b. Слайдеры прокрутки инспектора и списка лута
        if (propSb.mouseClicked(mx, my, button, propScroll, v -> { propScroll = v; propScrollVis = v; })) {
            return true;
        }
        if (listPreviewSb.mouseClicked(mx, my, button, listPreviewScroll, v -> listPreviewScroll = v)) {
            return true;
        }

        // 3. Клик по текстовому полю инспектора
        for (int i = nonUiFieldHits.size() - 1; i >= 0; i--) {
            HitRect h = nonUiFieldHits.get(i);
            if (h.contains(mx, my)) {
                if (cur == null) return true;
                if (!h.id.equals(focusedPropKey)) {
                    commitFocusedProp();
                    focusedPropKey = h.id;
                    propUndoPushed = false;
                    propField.setValue(cur.props.getOrDefault(h.id, ""));
                }
                propField.mouseClicked(font, mx, my, button);
                refreshPropAutocomplete(cur, focusedPropKey, propField.value());
                return true;
            }
        }
        commitFocusedProp();

        // 4. Клик по кнопкам панели, инспектора и тулбара превью
        for (int i = nonUiHits.size() - 1; i >= 0; i--) {
            HitRect h = nonUiHits.get(i);
            if (!h.contains(mx, my)) continue;
            String id = h.id;
            switch (id) {
                case "nav:prev" -> { cycleFeature(doc, -1); return true; }
                case "nav:next" -> { cycleFeature(doc, 1); return true; }
                case "nav:browser" -> { toggleFeatureBrowser(); return true; }
                case "act:fav_cur" -> { if (cur != null) ClientUiSettings.toggleEditorFavorite(cur.favKey()); return true; }
                case "act:apply" -> { applyNonUiToDocument(doc, true); return true; }
                case "act:dup" -> { duplicateActiveNonUi(doc); return true; }
                case "act:delete" -> { deleteActiveNonUi(doc); return true; }
                case "act:copy" -> {
                    if (cur != null) {
                        Minecraft.getInstance().keyboardHandler.setClipboard(String.join("\n", serializeFeature(cur)));
                        ClientToasts.push(tr("&aКод фичи скопирован в буфер", "&aFeature code copied to clipboard"));
                    }
                    return true;
                }
                case "act:jump" -> {
                    if (doc != null && cur != null) {
                        StudioSession.guiEditorMode = false;
                        if (cur.startLine >= 0 && cur.startLine < doc.lines.size()) {
                            doc.move(cur.startLine, 0, false);
                            doc.followCaret = true;
                        }
                    }
                    return true;
                }
                case "act:palette" -> {
                    if (cur != null) {
                        if (colorPickerOpen) {
                            colorPickerOpen = false;
                            cpDragMode = 0;
                        } else {
                            openColorPickerForText(cur, defaultTextKeyFor(cur.kind));
                        }
                    }
                    return true;
                }
                case "pv:play" -> { pvAnimPlaying = !pvAnimPlaying; return true; }
                case "pv:spin" -> { pvAutoSpin = !pvAutoSpin; return true; }
                case "pv:hitbox" -> { pvShowHitbox = !pvShowHitbox; return true; }
                case "pv:light" -> { pvLightTest = !pvLightTest; return true; }
                case "pv:reset" -> { pvYaw = 35f; pvPitch = 16f; pvZoom = 1.0f; pvPanX = 0f; pvPanY = 0f; pvAutoSpin = false; return true; }
                case "fx:burst" -> {
                    if (cur != null && cur.kind == FeatureKind.PARTICLE) {
                        fxPreviewMode = "burst";
                        fxPreviewElapsed = 0f;
                        fxSpawnBurst(cur);
                    }
                    return true;
                }
                case "fx:once" -> {
                    if (cur != null && cur.kind == FeatureKind.PARTICLE) {
                        fxPreviewMode = "once";
                        fxPreviewElapsed = 0f;
                        fxDots.clear();
                        pvAnimPlaying = true;
                        fxSpawnBurst(cur);
                    }
                    return true;
                }
                case "fx:loop" -> {
                    if (cur != null && cur.kind == FeatureKind.PARTICLE) {
                        fxPreviewMode = "loop";
                        fxPreviewElapsed = 0f;
                        pvAnimPlaying = true;
                    }
                    return true;
                }
                case "fx:world" -> {
                    if (cur != null && cur.kind == FeatureKind.PARTICLE) {
                        var def = buildParticleDefFromFeature(cur);
                        byte pm = switch (fxPreviewMode) {
                            case "burst" -> com.scriptcraft.network.ParticlePacket.MODE_BURST;
                            case "loop" -> com.scriptcraft.network.ParticlePacket.MODE_LOOP;
                            default -> com.scriptcraft.network.ParticlePacket.MODE_ONCE;
                        };
                        com.scriptcraft.client.ClientParticleSystem.previewInWorld(def, pm);
                    }
                    return true;
                }
                case "gizmo:move" -> { gizmoMode = 0; return true; }
                case "gizmo:rotate" -> { gizmoMode = 1; return true; }
                case "gizmo:scale" -> { gizmoMode = 2; return true; }
                case "gizmo:toggle_all" -> { propShowAll = !propShowAll; return true; }
                case "gizmo:toggle_walk" -> { propWalkPreview = !propWalkPreview; return true; }
                case "gizmo:anim_toggle" -> { PlayerPropLayer.setStudioAnimPaused(!PlayerPropLayer.isStudioAnimPaused()); return true; }
                case "gizmo:anim_restart" -> { PlayerPropLayer.setStudioAnimPaused(false); PlayerPropLayer.restartStudioAnim(); return true; }
                case "gizmo:autorig" -> {
                    if (cur != null && cur.kind == FeatureKind.PROP) {
                        pushNonUiUndo(cur);
                        cur.props.put("bone", PropManager.BONE_ALL);
                        cur.props.put("mode", "model");
                        cur.props.put("map", "");
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "gizmo:slice_clear" -> {
                    if (cur != null && cur.kind == FeatureKind.PROP) {
                        pushNonUiUndo(cur);
                        cur.props.put("bones", "");
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "gizmo:reset" -> {
                    if (cur != null && cur.kind == FeatureKind.PROP) {
                        pushNonUiUndo(cur);
                        cur.props.put("offset", "0 0 0");
                        cur.props.put("rotation", "0 0 0");
                        cur.props.put("scale", "1.0");
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "act:region_freecam" -> {
                    if (cur != null && cur.kind == FeatureKind.REGION) {
                        launchRegionFreeCam(doc, cur);
                    }
                    return true;
                }
                case "act:patrol_freecam" -> {
                    if (cur != null && cur.kind == FeatureKind.PATROL) {
                        launchPatrolFreeCam(doc, cur);
                    }
                    return true;
                }
                case "act:ai_pick_patrol" -> {
                    if (cur != null && cur.kind == FeatureKind.AI && doc != null) {
                        String pId = trimOrEmpty(cur.props.get("patrol"));
                        if (pId.isEmpty()) {
                            pId = sanitizeDefineId(cur.id + "_route", "patrol_1");
                            pushNonUiUndo(cur);
                            cur.props.put("patrol", pId);
                            nonUiDirty = true;
                        }
                        applyNonUiToDocument(doc, false);
                        int foundIdx = -1;
                        for (int fi = 0; fi < features.size(); fi++) {
                            FeatureEntry f = features.get(fi);
                            if (f.kind == FeatureKind.PATROL && f.id.equalsIgnoreCase(pId)) {
                                foundIdx = fi;
                                break;
                            }
                        }
                        if (foundIdx >= 0) {
                            selectFeatureIndex(doc, foundIdx);
                            launchPatrolFreeCam(doc, features.get(foundIdx));
                        } else {
                            FeatureEntry created = createDefaultNonUi(FeatureKind.PATROL, features.size() + 1, doc.usesSpacesIndent());
                            created.id = pId;
                            created.props.put("id", pId);
                            created.listItems.clear();
                            created.namespace = detectScriptNamespace(doc.lines);
                            features.add(created);
                            activeFeatureIdx = features.size() - 1;
                            nonUiDirty = true;
                            applyNonUiToDocument(doc, false);
                            FeatureEntry opened = activeFeature();
                            if (opened != null && opened.kind == FeatureKind.PATROL) {
                                launchPatrolFreeCam(doc, opened);
                            }
                        }
                    }
                    return true;
                }
                case "act:entity_autoclips" -> {
                    if (cur != null && cur.kind == FeatureKind.ENTITY) {
                        String mSpec = qualifyWithNamespace(trimOrEmpty(cur.props.get("model")), cur.namespace);
                        String aSpec = qualifyWithNamespace(trimOrEmpty(cur.props.get("animation")), cur.namespace);
                        GeoModelData.AnimationFile af = resolveEntityOrItemAnims(aSpec, mSpec);
                        if (af != null && !af.clips().isEmpty()) {
                            pushNonUiUndo(cur);
                            List<String> keys = new ArrayList<>(af.clips().keySet());
                            String idleC = findClipMatch(keys, "idle", "general", "generic", "stand");
                            String walkC = findClipMatch(keys, "walk", "move", "run", "running");
                            String atkC = findClipMatch(keys, "attack", "bite", "hit", "roar");
                            String deathC = findClipMatch(keys, "death", "die", "despawn");
                            String spawnC = findClipMatch(keys, "spawn", "appear");
                            if (!idleC.isEmpty()) cur.props.put("idle_animation", idleC);
                            if (!walkC.isEmpty()) cur.props.put("walk_animation", walkC);
                            if (!atkC.isEmpty()) cur.props.put("attack_animation", atkC);
                            if (!deathC.isEmpty()) cur.props.put("death_animation", deathC);
                            if (!spawnC.isEmpty()) cur.props.put("spawn_animation", spawnC);
                            nonUiDirty = true;
                            ClientToasts.push(tr("&aКлипы анимаций автоматически заполнены из .animation.json!",
                                    "&aAnimation clips auto-mapped from .animation.json!"));
                        }
                    }
                    return true;
                }
                case "act:patrol_add_here" -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (cur != null && cur.kind == FeatureKind.PATROL && mc != null && mc.player != null && mc.level != null) {
                        pushNonUiUndo(cur);
                        double px = Math.round(mc.player.getX() * 10.0) / 10.0;
                        double py = Math.round(mc.player.getY() * 10.0) / 10.0;
                        double pz = Math.round(mc.player.getZ() * 10.0) / 10.0;
                        if (trimOrEmpty(cur.props.get("world")).isEmpty()) {
                            cur.props.put("world", mc.level.dimension().location().toString());
                        }
                        LinkedHashMap<String, String> row = new LinkedHashMap<>();
                        row.put("pos", trimNum((float) px) + " " + trimNum((float) py) + " " + trimNum((float) pz));
                        row.put("wait", "");
                        row.put("look", "");
                        cur.listItems.add(row);
                        activeListItemIdx = cur.listItems.size() - 1;
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                        ClientToasts.push(tr("&aДобавлена точка маршрута #" + cur.listItems.size(),
                                "&aAdded patrol waypoint #" + cur.listItems.size()));
                    }
                    return true;
                }
                case "act:patrol_add_post" -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (cur != null && cur.kind == FeatureKind.PATROL && mc != null && mc.player != null && mc.level != null) {
                        pushNonUiUndo(cur);
                        double px = Math.round(mc.player.getX() * 10.0) / 10.0;
                        double py = Math.round(mc.player.getY() * 10.0) / 10.0;
                        double pz = Math.round(mc.player.getZ() * 10.0) / 10.0;
                        if (trimOrEmpty(cur.props.get("world")).isEmpty()) {
                            cur.props.put("world", mc.level.dimension().location().toString());
                        }
                        LinkedHashMap<String, String> row = new LinkedHashMap<>();
                        row.put("pos", trimNum((float) px) + " " + trimNum((float) py) + " " + trimNum((float) pz));
                        row.put("wait", "3s");
                        row.put("look", trimNum(Math.round(mc.player.getYRot())) + " " + trimNum(Math.round(mc.player.getXRot())));
                        cur.listItems.add(row);
                        activeListItemIdx = cur.listItems.size() - 1;
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                        ClientToasts.push(tr("&6Добавлен пост #" + cur.listItems.size() + " (3с + взгляд)",
                                "&6Added lookout post #" + cur.listItems.size() + " (3s + look)"));
                    }
                    return true;
                }
                case "act:patrol_reverse" -> {
                    if (cur != null && cur.kind == FeatureKind.PATROL && cur.listItems.size() >= 2) {
                        pushNonUiUndo(cur);
                        java.util.Collections.reverse(cur.listItems);
                        activeListItemIdx = cur.listItems.size() - 1 - Math.max(0, Math.min(activeListItemIdx, cur.listItems.size() - 1));
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                        ClientToasts.push(tr("&bПорядок точек маршрута развёрнут", "&bPatrol waypoint order reversed"));
                    }
                    return true;
                }
                case "act:patrol_up" -> {
                    if (cur != null && cur.kind == FeatureKind.PATROL && activeListItemIdx > 0 && activeListItemIdx < cur.listItems.size()) {
                        pushNonUiUndo(cur);
                        var moved = cur.listItems.remove(activeListItemIdx);
                        activeListItemIdx--;
                        cur.listItems.add(activeListItemIdx, moved);
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "act:patrol_down" -> {
                    if (cur != null && cur.kind == FeatureKind.PATROL && activeListItemIdx >= 0 && activeListItemIdx + 1 < cur.listItems.size()) {
                        pushNonUiUndo(cur);
                        var moved = cur.listItems.remove(activeListItemIdx);
                        activeListItemIdx++;
                        cur.listItems.add(activeListItemIdx, moved);
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "act:region_here" -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (cur != null && cur.kind == FeatureKind.REGION && mc != null && mc.player != null && mc.level != null) {
                        pushNonUiUndo(cur);
                        int px = mc.player.getBlockX(), py = mc.player.getBlockY(), pz = mc.player.getBlockZ();
                        cur.props.put("world", mc.level.dimension().location().toString());
                        cur.props.put("pos1", (px - 10) + " " + (py - 2) + " " + (pz - 10));
                        cur.props.put("pos2", (px + 10) + " " + (py + 12) + " " + (pz + 10));
                        cur.props.put("center", px + " " + py + " " + pz);
                        cur.props.put("min_y", String.valueOf(py - 2));
                        cur.props.put("max_y", String.valueOf(py + 12));
                        nonUiDirty = true;
                        ClientToasts.push(tr("&aКоординаты региона заданы вокруг вас (±10 блоков)",
                                "&aRegion bounds set around your position (±10 blocks)"));
                    }
                    return true;
                }
                case "act:sch_pick_area" -> {
                    if (cur != null && cur.kind == FeatureKind.SCHEMATIC) {
                        launchSchematicAreaCam(doc, cur);
                    }
                    return true;
                }
                case "act:sch_pick_paste" -> {
                    if (cur != null && cur.kind == FeatureKind.SCHEMATIC) {
                        launchSchematicPasteCam(doc, cur);
                    }
                    return true;
                }
                case "act:sch_save_now" -> {
                    if (cur != null && cur.kind == FeatureKind.SCHEMATIC) {
                        commitFocusedProp();
                        String nm = trimOrEmpty(cur.props.getOrDefault("id", cur.id));
                        if (nm.isEmpty()) {
                            ClientToasts.push(tr("&cУкажите имя схематики!", "&cEnter a schematic name first!"));
                            return true;
                        }
                        int[] p1 = parseVec3Int(cur.props.get("pos1"), 0, 64, 0);
                        int[] p2 = parseVec3Int(cur.props.get("pos2"), 8, 72, 8);
                        String world = trimOrEmpty(cur.props.get("world"));
                        String origin = trimOrEmpty(cur.props.getOrDefault("origin", "min"));
                        ModNetwork.sendToServer(SchematicStudioPacket.Request.save(
                                nm, world, p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], origin));
                    }
                    return true;
                }
                case "act:sch_paste_now" -> {
                    if (cur != null && cur.kind == FeatureKind.SCHEMATIC) {
                        commitFocusedProp();
                        String nm = trimOrEmpty(cur.props.getOrDefault("id", cur.id));
                        if (nm.isEmpty()) {
                            ClientToasts.push(tr("&cУкажите имя схематики!", "&cEnter a schematic name first!"));
                            return true;
                        }
                        String at = trimOrEmpty(cur.props.getOrDefault("at", "player"));
                        boolean usePlayer = at.isEmpty() || "player".equalsIgnoreCase(at)
                                || at.toLowerCase(Locale.ROOT).contains("player");
                        int[] tp = usePlayer ? new int[]{0, 0, 0} : parseVec3Int(at, 0, 64, 0);
                        int rot = parseIntSafe(cur.props.get("rotate"), 0);
                        String mir = trimOrEmpty(cur.props.getOrDefault("mirror", "none"));
                        boolean ignAir = "true".equalsIgnoreCase(cur.props.get("ignore_air"));
                        String world = trimOrEmpty(cur.props.get("world"));
                        ModNetwork.sendToServer(SchematicStudioPacket.Request.paste(
                                nm, world, tp[0], tp[1], tp[2], usePlayer, rot, mir, ignAir));
                    }
                    return true;
                }
                case "act:sch_here" -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (cur != null && cur.kind == FeatureKind.SCHEMATIC && mc != null && mc.player != null) {
                        pushNonUiUndo(cur);
                        int px = mc.player.getBlockX(), py = mc.player.getBlockY(), pz = mc.player.getBlockZ();
                        cur.props.put("at", px + " " + py + " " + pz);
                        cur.props.put("pos1", (px - 4) + " " + py + " " + (pz - 4));
                        cur.props.put("pos2", (px + 4) + " " + (py + 8) + " " + (pz + 4));
                        nonUiDirty = true;
                        ClientToasts.push(tr("&aКоординаты схематики заданы у вашей позиции",
                                "&aSchematic coordinates set to your position"));
                    }
                    return true;
                }
                case "act:sch_refresh" -> {
                    schematicPreviews.clear();
                    schematicPreviewPending.clear();
                    requestSchematicList(true);
                    if (cur != null && cur.kind == FeatureKind.SCHEMATIC) {
                        requestSchematicPreview(cur.props.getOrDefault("id", cur.id), true);
                    }
                    return true;
                }
                case "act:sch_delete" -> {
                    if (cur != null && cur.kind == FeatureKind.SCHEMATIC) {
                        String nm = trimOrEmpty(cur.props.getOrDefault("id", cur.id));
                        long now = System.currentTimeMillis();
                        if (nm.equalsIgnoreCase(schematicDeleteArmedName) && (now - schematicDeleteArmedAt) < 4000L) {
                            schematicDeleteArmedName = "";
                            ModNetwork.sendToServer(SchematicStudioPacket.Request.delete(nm));
                        } else {
                            schematicDeleteArmedName = nm;
                            schematicDeleteArmedAt = now;
                            ClientToasts.push(tr("&eНажмите [!] ещё раз, чтобы удалить &f" + nm + ".nbt &eс сервера",
                                    "&eClick [!] again to delete &f" + nm + ".nbt &efrom server"));
                        }
                    }
                    return true;
                }
                case "rcp:clear_all" -> {
                    if (cur != null && cur.kind == FeatureKind.RECIPE) {
                        pushNonUiUndo(cur);
                        for (int s = 0; s < 9; s++) cur.props.put("slot_" + s, "");
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "rcp:result" -> {
                    if (cur != null && cur.kind == FeatureKind.RECIPE) {
                        activeRecipeSlot = -1;
                        focusPropKey(cur, "result");
                    }
                    return true;
                }
                case "act:list_add" -> {
                    if (cur != null && cur.kind == FeatureKind.LOOT) {
                        pushNonUiUndo(cur);
                        LinkedHashMap<String, String> row = new LinkedHashMap<>();
                        row.put("item", "minecraft:emerald"); row.put("count", "1..3");
                        row.put("weight", "15"); row.put("chance", "1.0");
                        row.put("name", ""); row.put("lore", "");
                        cur.listItems.add(row);
                        activeListItemIdx = cur.listItems.size() - 1;
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                    } else if (cur != null && cur.kind == FeatureKind.PATROL) {
                        pushNonUiUndo(cur);
                        LinkedHashMap<String, String> row = new LinkedHashMap<>();
                        String defPos = "0 64 0";
                        if (!cur.listItems.isEmpty()) {
                            double[] last = parseVec3Double(cur.listItems.get(cur.listItems.size() - 1).get("pos"), 0, 64, 0);
                            defPos = trimNum((float) (last[0] + 4)) + " " + trimNum((float) last[1]) + " " + trimNum((float) last[2]);
                        }
                        row.put("pos", defPos); row.put("wait", ""); row.put("look", "");
                        cur.listItems.add(row);
                        activeListItemIdx = cur.listItems.size() - 1;
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "act:list_dup" -> {
                    if (cur != null && (cur.kind == FeatureKind.LOOT || cur.kind == FeatureKind.PATROL) && !cur.listItems.isEmpty()) {
                        clampActiveListItem(cur);
                        pushNonUiUndo(cur);
                        cur.listItems.add(activeListItemIdx + 1, new LinkedHashMap<>(cur.listItems.get(activeListItemIdx)));
                        activeListItemIdx++;
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                    }
                    return true;
                }
                case "act:list_del" -> {
                    if (cur != null && (cur.kind == FeatureKind.LOOT || cur.kind == FeatureKind.PATROL) && !cur.listItems.isEmpty()) {
                        clampActiveListItem(cur);
                        pushNonUiUndo(cur);
                        cur.listItems.remove(activeListItemIdx);
                        clampActiveListItem(cur);
                        syncActiveListItemToProps(cur);
                        nonUiDirty = true;
                    }
                    return true;
                }
                default -> {
                    if (id.startsWith("gizmo:bone:") && cur != null && cur.kind == FeatureKind.PROP) {
                        pushNonUiUndo(cur);
                        String chosenBone = id.substring("gizmo:bone:".length());
                        cur.props.put("bone", chosenBone);
                        if (PropManager.BONE_ALL.equals(chosenBone) && !"model".equalsIgnoreCase(cur.props.get("mode"))) {
                            cur.props.put("mode", "model");
                        }
                        nonUiDirty = true;
                        return true;
                    }
                    if (id.startsWith("gizmo:bpage:")) {
                        int delta = parseIntSafe(id.substring("gizmo:bpage:".length()), 0);
                        propBoneChipPage = Math.max(0, propBoneChipPage + delta);
                        return true;
                    }
                    if (id.startsWith("gizmo:slice_toggle:") && cur != null && cur.kind == FeatureKind.PROP) {
                        String boneName = id.substring("gizmo:slice_toggle:".length());
                        pushNonUiUndo(cur);
                        Set<String> curBones = new LinkedHashSet<>(PropManager.parseBoneFilter(cur.props.get("bones")));
                        String lowerB = boneName.toLowerCase(Locale.ROOT);
                        if (!curBones.remove(lowerB)) curBones.add(lowerB);
                        cur.props.put("bones", String.join(",", curBones));
                        nonUiDirty = true;
                        return true;
                    }
                    if (id.startsWith("gizmo:rig_cycle:") && cur != null && cur.kind == FeatureKind.PROP) {
                        String boneName = id.substring("gizmo:rig_cycle:".length());
                        String lowerB = boneName.toLowerCase(Locale.ROOT);
                        String mSpec = qualifyWithNamespace(trimOrEmpty(cur.props.get("model")), cur.namespace);
                        GeoModelData.GeoModel gm = mSpec.isEmpty() ? null : GeoRenderer.resolveModel(mSpec);
                        Map<String, String> eff = gm != null ? PlayerPropLayer.resolveBoneLimbMap(gm, cur.props.get("map")) : Map.of();
                        String curLimb = eff.getOrDefault(lowerB, PropManager.autoMapGeoBoneToLimb(boneName));
                        String[] cycle = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg", "off"};
                        int nextIdx = 0;
                        for (int ci = 0; ci < cycle.length; ci++) {
                            if (cycle[ci].equals(curLimb)) { nextIdx = (ci + 1) % cycle.length; break; }
                        }
                        pushNonUiUndo(cur);
                        Map<String, String> rigMap = PropManager.parseRigMap(cur.props.get("map"));
                        rigMap.put(lowerB, cycle[nextIdx]);
                        cur.props.put("map", PropManager.encodeRigMap(rigMap));
                        nonUiDirty = true;
                        return true;
                    }
                    if (id.startsWith("rcp:slot:") && cur != null && cur.kind == FeatureKind.RECIPE) {
                        int slotIdx = parseIntSafe(id.substring("rcp:slot:".length()), -1);
                        if (slotIdx >= 0 && slotIdx < 9) {
                            if (button == 1) {
                                pushNonUiUndo(cur);
                                cur.props.put("slot_" + slotIdx, "");
                                nonUiDirty = true;
                            } else {
                                activeRecipeSlot = slotIdx;
                                focusPropKey(cur, "slot_" + slotIdx);
                            }
                        }
                        return true;
                    }
                    if (id.startsWith("act:list_sel:") && cur != null && (cur.kind == FeatureKind.LOOT || cur.kind == FeatureKind.PATROL)) {
                        int idx = parseIntSafe(id.substring("act:list_sel:".length()), 0);
                        if (idx >= 0 && idx < cur.listItems.size()) {
                            activeListItemIdx = idx;
                            syncActiveListItemToProps(cur);
                        }
                        return true;
                    }
                    if (id.startsWith("pv:clip:")) {
                        pvActiveClip = id.substring("pv:clip:".length());
                        pvAnimTimeSec = 0f;
                        pvAnimPlaying = true;
                        return true;
                    }
                    if (id.startsWith("create:")) {
                        FeatureKind k = findKind(id.substring("create:".length()));
                        if (k != null) createAndOpenFeature(doc, k);
                        return true;
                    }
                    if (id.startsWith("prop_bool:") && cur != null) {
                        String key = id.substring("prop_bool:".length());
                        pushNonUiUndo(cur);
                        boolean next = !"true".equalsIgnoreCase(cur.props.get(key));
                        cur.props.put(key, next ? "true" : "false");
                        nonUiDirty = true;
                        return true;
                    }
                    if (id.startsWith("prop_color:") && cur != null) {
                        String key = id.substring("prop_color:".length());
                        if (colorPickerOpen && key.equals(colorPickerPropKey)) {
                            colorPickerOpen = false;
                        } else {
                            openColorPickerForProp(cur, key);
                        }
                        return true;
                    }
                    if (id.startsWith("prop_text_color:") && cur != null) {
                        String key = id.substring("prop_text_color:".length());
                        if (colorPickerOpen && colorPickerPropKey == null && key.equals(colorPickerTextTargetKey)) {
                            colorPickerOpen = false;
                        } else {
                            openColorPickerForText(cur, key);
                        }
                        return true;
                    }
                    if (id.startsWith("prop_select:") && cur != null) {
                        String[] p = id.substring("prop_select:".length()).split(":");
                        if (p.length == 4) {
                            if (p[0].equals(selectPopupKey)) {
                                selectPopupKey = null;
                            } else {
                                selectPopupKey = p[0];
                                selectX = parseIntSafe(p[1], mx);
                                selectY = parseIntSafe(p[2], my);
                                selectW = parseIntSafe(p[3], 120);
                                selectScroll = 0;
                                selectPopupAnim = 0f;
                            }
                        }
                        return true;
                    }
                    if (id.startsWith("step:near_fade:") && cur != null) {
                        int delta = parseIntSafe(id.substring("step:near_fade:".length()), 0);
                        pushNonUiUndo(cur);
                        float v = Math.max(0f, parseFloatSafe(cur.props.get("near_fade"), 0f) + delta);
                        cur.props.put("near_fade", trimNum(v));
                        nonUiDirty = true;
                        return true;
                    }
                }
            }
        }

        // 5. Интерактивный слайдер дистанции вейпоинта
        if (cur != null && cur.kind == FeatureKind.WAYPOINT && button == 0
                && mx >= wpSliderX - 4 && mx <= wpSliderX + wpSliderW + 4
                && my >= wpSliderY - 2 && my <= wpSliderY + 14) {
            wpDraggingDist = true;
            updateWaypointSimDist(cur, mx);
            return true;
        }

        // 5b. Перетаскивание осей 3D Prop Gizmo (X / Y / Z)
        if (cur != null && cur.kind == FeatureKind.PROP && button == 0 && propGizmoCap.valid) {
            for (int ax = 0; ax < 3; ax++) {
                float dx = mx - gizmoTipX[ax], dy = my - gizmoTipY[ax];
                boolean hitTip = dx * dx + dy * dy <= 169f;
                // Также разрешаем хват за сам стержень стрелки!
                boolean hitShaft = distToSegmentSq(mx, my, propGizmoCap.originX, propGizmoCap.originY, gizmoTipX[ax], gizmoTipY[ax]) <= 36f;
                if (hitTip || hitShaft) {
                    pushNonUiUndo(cur);
                    gizmoDragAxis = ax;
                    pvLastMx = mx;
                    pvLastMy = my;
                    return true;
                }
            }
        }

        // 6. Перетаскивание 3D-превью: ЛКМ — орбита (вращение), ПКМ / СКМ — сдвиг камеры (pan)
        if (cur != null && is3dOrbitKind(cur.kind) && (button == 0 || button == 1 || button == 2)
                && mx >= pvBoxX && mx < pvBoxX + pvBoxW && my >= pvBoxY + 20 && my < pvBoxY + pvBoxH - 14) {
            if (button == 1 || button == 2) {
                pvDraggingPan = true;
            } else {
                pvDraggingOrbit = true;
            }
            pvLastMx = mx;
            pvLastMy = my;
            return true;
        }

        return mx >= lastAreaX && mx < lastAreaX + lastAreaW && my >= lastAreaY && my < lastAreaY + lastAreaH;
    }

    public static boolean mouseDragged(Font font, int mx, int my, int button) {
        if (browserOpen) {
            if (browserSb.mouseDragged(my, v -> { browserScroll = v; browserScrollVis = v; })) {
                return true;
            }
            return browserSearchFocused && browserSearchField.mouseDragged(font, mx);
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.mouseDragged(font, mx, my, button);
        }
        if (selectSb.mouseDragged(my, v -> selectScroll = v)) {
            return true;
        }
        if (propSb.mouseDragged(my, v -> { propScroll = v; propScrollVis = v; })) {
            return true;
        }
        if (listPreviewSb.mouseDragged(my, v -> listPreviewScroll = v)) {
            return true;
        }
        if (colorPickerOpen && cpDragMode != 0) {
            updateColorPickerDrag(cur, mx, my);
            return true;
        }
        if (wpDraggingDist && cur != null) {
            updateWaypointSimDist(cur, mx);
            return true;
        }
        if (gizmoDragAxis >= 0 && cur != null && cur.kind == FeatureKind.PROP) {
            float dx = mx - pvLastMx, dy = my - pvLastMy;
            pvLastMx = mx; pvLastMy = my;
            float projPx = gizmoDirX[gizmoDragAxis] * dx + gizmoDirY[gizmoDragAxis] * dy;
            boolean fine = Screen.hasShiftDown();
            if (gizmoMode == 0) {
                float[] off = parseVec3Float(cur.props.get("offset"), 0, 0, 0);
                float pxPerBlock = propGizmoCap.valid ? Math.max(14f, propGizmoCap.pxPerBlock[gizmoDragAxis]) : 48f;
                float deltaPx = (projPx / pxPerBlock) * 16.0f * (fine ? 0.25f : 1.0f);
                off[gizmoDragAxis] = Math.round(Mth.clamp(off[gizmoDragAxis] + deltaPx, -64f, 64f) * 20f) / 20f;
                cur.props.put("offset", fmtVec3(off));
            } else if (gizmoMode == 1) {
                float[] rot = parseVec3Float(cur.props.get("rotation"), 0, 0, 0);
                float degStep = (dx - dy) * (fine ? 0.25f : 1.0f);
                rot[gizmoDragAxis] = Math.round(((rot[gizmoDragAxis] + degStep) % 360f) * 10f) / 10f;
                cur.props.put("rotation", fmtVec3(rot));
            } else {
                float sc = Mth.clamp(parseFloatSafe(cur.props.get("scale"), 1f) + projPx * (fine ? 0.002f : 0.008f), 0.1f, 5f);
                cur.props.put("scale", String.format(Locale.ROOT, "%.2f", sc));
            }
            nonUiDirty = true;
            return true;
        }
        if (pvDraggingPan) {
            int dx = mx - pvLastMx;
            int dy = my - pvLastMy;
            pvLastMx = mx;
            pvLastMy = my;
            pvPanX = Mth.clamp(pvPanX + dx, -pvBoxW * 0.65f, pvBoxW * 0.65f);
            pvPanY = Mth.clamp(pvPanY + dy, -pvBoxH * 0.65f, pvBoxH * 0.65f);
            return true;
        }
        if (pvDraggingOrbit) {
            int dx = mx - pvLastMx;
            int dy = my - pvLastMy;
            pvLastMx = mx;
            pvLastMy = my;
            pvYaw = (pvYaw + dx * 0.9f) % 360f;
            pvPitch = Mth.clamp(pvPitch + dy * 0.7f, -80f, 80f);
            return true;
        }
        if (focusedPropKey != null) {
            return propField.mouseDragged(font, mx);
        }
        return false;
    }

    public static boolean mouseReleased(ScriptDocument doc) {
        propSb.mouseReleased();
        browserSb.mouseReleased();
        listPreviewSb.mouseReleased();
        selectSb.mouseReleased();
        if (browserOpen) {
            browserSearchField.mouseReleased();
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.mouseReleased(doc);
        }
        pvDraggingOrbit = false;
        pvDraggingPan = false;
        wpDraggingDist = false;
        gizmoDragAxis = -1;
        cpDragMode = 0;
        propField.mouseReleased();
        return false;
    }

    public static boolean mouseScrolled(int mx, int my, double delta) {
        if (browserOpen) {
            if (mx >= brListX && mx < brListX + brListW && my >= brListY && my < brListY + brListH) {
                browserScroll = Math.max(0, Math.min(browserMaxScroll, browserScroll + (int) (-delta * 24)));
            }
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.mouseScrolled(mx, my, delta);
        }
        if (selectPopupKey != null) {
            selectScroll = Math.max(0, Math.min(selectMaxScroll, selectScroll + (delta < 0 ? 1 : -1)));
            return true;
        }
        if (mx >= propPanelX && mx < propPanelX + propPanelW && my >= propPanelY && my < propPanelY + propPanelH) {
            propScroll = Math.max(0, Math.min(propMaxScroll, propScroll + (int) (-delta * 26)));
            return true;
        }
        if (cur != null && (cur.kind == FeatureKind.LOOT || cur.kind == FeatureKind.PATROL)
                && mx >= pvBoxX && mx < pvBoxX + pvBoxW && my >= pvBoxY && my < pvBoxY + pvBoxH) {
            listPreviewScroll = Math.max(0, Math.min(listPreviewMaxScroll, listPreviewScroll + (int) (-delta * 24)));
            return true;
        }
        if (cur != null && is3dOrbitKind(cur.kind)
                && mx >= pvBoxX && mx < pvBoxX + pvBoxW && my >= pvBoxY && my < pvBoxY + pvBoxH) {
            pvZoom = Mth.clamp(pvZoom * (delta > 0 ? 1.12f : 0.89f), 0.35f, 3.0f);
            return true;
        }
        return false;
    }

    public static boolean keyPressed(ScriptDocument doc, int key) {
        if (browserOpen) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                browserOpen = false;
                browserSearchFocused = false;
                return true;
            }
            if (browserSearchFocused) {
                boolean handled = browserSearchField.keyPressed(key);
                if (handled) browserScroll = 0;
                return true;
            }
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.keyPressed(doc, key);
        }
        boolean ctrl = Screen.hasControlDown();
        boolean shift = Screen.hasShiftDown();
        boolean alt = Screen.hasAltDown();
        if (ClientUiSettings.matches("redo", key, ctrl, shift, alt)
                || (ctrl && !alt && key == GLFW.GLFW_KEY_Y)
                || (ctrl && shift && !alt && key == GLFW.GLFW_KEY_Z)) {
            redo(doc);
            return true;
        }
        if (ClientUiSettings.matches("undo", key, ctrl, shift, alt)
                || (ctrl && !shift && !alt && key == GLFW.GLFW_KEY_Z)) {
            undo(doc);
            return true;
        }
        if (colorPickerOpen) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                colorPickerOpen = false;
                cpDragMode = 0;
            }
            return true;
        }
        if (selectPopupKey != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) selectPopupKey = null;
            return true;
        }
        if (focusedPropKey != null) {
            if (!acItems.isEmpty()) {
                if (key == GLFW.GLFW_KEY_DOWN) {
                    acSelectedIdx = (acSelectedIdx + 1) % acItems.size();
                    return true;
                }
                if (key == GLFW.GLFW_KEY_UP) {
                    acSelectedIdx = (acSelectedIdx - 1 + acItems.size()) % acItems.size();
                    return true;
                }
                if (key == GLFW.GLFW_KEY_TAB || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                    applyAutocompleteChoice(cur, acItems.get(Math.min(acSelectedIdx, acItems.size() - 1)).id());
                    return true;
                }
            }
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                commitFocusedProp();
                return true;
            }
            if (propField.keyPressed(key)) {
                applyLivePropField(cur);
                refreshPropAutocomplete(cur, focusedPropKey, propField.value());
                return true;
            }
            return true;
        }
        return false;
    }

    public static boolean charTyped(char ch) {
        if (browserOpen) {
            if (browserSearchFocused) {
                boolean handled = browserSearchField.charTyped(ch);
                if (handled) browserScroll = 0;
                return handled;
            }
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.charTyped(ch);
        }
        if (focusedPropKey != null) {
            if (propField.charTyped(ch)) {
                applyLivePropField(cur);
                refreshPropAutocomplete(cur, focusedPropKey, propField.value());
                return true;
            }
            return true;
        }
        return false;
    }

    private static boolean is3dOrbitKind(@Nullable FeatureKind kind) {
        return kind == FeatureKind.NPC || kind == FeatureKind.ENTITY || kind == FeatureKind.BLOCK
                || kind == FeatureKind.ITEM || kind == FeatureKind.REGION || kind == FeatureKind.SCHEMATIC
                || kind == FeatureKind.PARTICLE || kind == FeatureKind.PROP;
    }

    // ── v1.4.4: FX Studio live 3D particle preview & Interactive 3D Prop Gizmo ──

    private static final class FxPreviewDot {
        float x, y, z, vx, vy, vz, age, maxAge, rotDeg;
        boolean orbitMode;
        float orbitRadius, orbitAngle, orbitAngularSpeed, orbitYVel;
    }

    private static final List<FxPreviewDot> fxDots = new ArrayList<>();
    private static long fxLastNs = System.nanoTime();
    private static float fxAccum = 0f;
    private static float fxPhase = 0f;
    private static float fxPreviewElapsed = 0f;
    private static String fxPreviewMode = "loop"; // once | loop | burst
    private static int gizmoMode = 0; // 0=Move, 1=Rotate, 2=Scale
    private static int gizmoDragAxis = -1;
    private static final float[] gizmoTipX = new float[3], gizmoTipY = new float[3];
    private static final float[] gizmoDirX = new float[3], gizmoDirY = new float[3];
    private static final PlayerPropLayer.StudioGizmoCapture propGizmoCap = new PlayerPropLayer.StudioGizmoCapture();
    private static boolean propShowAll = true;
    private static boolean propWalkPreview = false;
    private static int propBoneChipPage = 0;

    private static com.scriptcraft.script.parser.ParticleDefinition buildParticleDefFromFeature(FeatureEntry fe) {
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), "fx_preview");
        if (!id.contains(":") && fe.namespace != null && !fe.namespace.isBlank()) id = fe.namespace + ":" + id;
        float[] v = parseVec3Float(fe.props.get("velocity"), 0f, 0.35f, 0f);
        float[] off = parseVec3Float(fe.props.get("offset"), 0f, 0f, 0f);
        int c1 = parseHexArgb(fe.props.get("color_start"), 0xFF38BDF8) & 0x00FFFFFF;
        int c2 = parseHexArgb(fe.props.get("color_end"), 0xFFA78BFA) & 0x00FFFFFF;
        return new com.scriptcraft.script.parser.ParticleDefinition(
                id,
                fe.props.getOrDefault("shape", "sphere"),
                trimOrEmpty(fe.props.get("sprite")),
                parseIntSafe(fe.props.get("count"), 16),
                parseFloatSafe(fe.props.get("rate"), 12f),
                parseFloatSafe(fe.props.get("lifetime"), 1.2f),
                parseFloatSafe(fe.props.get("radius"), 0.5f),
                parseFloatSafe(fe.props.get("spread"), 0.2f),
                c1, c2,
                parseFloatSafe(fe.props.get("alpha_start"), 1.0f),
                parseFloatSafe(fe.props.get("alpha_end"), 0.0f),
                parseFloatSafe(fe.props.get("size_start"), 0.25f),
                parseFloatSafe(fe.props.get("size_end"), 0.05f),
                v[0], v[1], v[2],
                parseFloatSafe(fe.props.get("gravity"), 0.0f),
                parseFloatSafe(fe.props.get("drag"), 0.96f),
                !"false".equalsIgnoreCase(fe.props.get("glow")),
                parseFloatSafe(fe.props.get("spin"), 0f),
                trimOrEmpty(fe.props.get("bone")),
                fe.props.getOrDefault("play_mode", "once"),
                parseFloatSafe(fe.props.get("duration"), 1.5f),
                off[0], off[1], off[2],
                "true".equalsIgnoreCase(fe.props.get("local_space"))
        );
    }

    private static void fxSpawnBurst(FeatureEntry fe) {
        int cnt = Math.max(1, Math.min(80, parseIntSafe(fe.props.get("count"), 16)));
        for (int i = 0; i < cnt; i++) fxSpawnOne(fe, i, cnt);
    }

    private static void fxSpawnOne(FeatureEntry fe, int i, int total) {
        if (fxDots.size() > 260) fxDots.remove(0);
        String shape = com.scriptcraft.script.parser.ParticleDefinition.normalizeShape(fe.props.get("shape"));
        float r = Math.max(0f, parseFloatSafe(fe.props.get("radius"), 0.5f));
        float sp = Math.max(0f, parseFloatSafe(fe.props.get("spread"), 0.2f));
        float life = Math.max(0.15f, parseFloatSafe(fe.props.get("lifetime"), 1.2f));
        float spin = parseFloatSafe(fe.props.get("spin"), 0f);
        float[] v = parseVec3Float(fe.props.get("velocity"), 0f, 0.35f, 0f);
        float px = 0, py = 0, pz = 0, vx = v[0], vy = v[1], vz = v[2];
        java.util.Random rng = new java.util.Random();
        FxPreviewDot d = new FxPreviewDot();
        d.maxAge = life;
        d.rotDeg = spin != 0f ? rng.nextFloat() * 360f : 0f;
        switch (shape) {
            case "point" -> {}
            case "ring" -> {
                double a = (i / (double) Math.max(1, total)) * Math.PI * 2.0 + fxPhase;
                px = (float) Math.cos(a) * r; pz = (float) Math.sin(a) * r;
            }
            case "orbit" -> {
                d.orbitMode = true;
                d.orbitRadius = Math.max(0.15f, r);
                d.orbitAngle = (float) ((i / (double) Math.max(1, total)) * Math.PI * 2.0 + fxPhase * 2.4 + rng.nextFloat() * 0.4);
                d.orbitAngularSpeed = Math.max(1.5f, 2.5f + sp * 4f);
                d.orbitYVel = v[1] + (rng.nextFloat() - 0.5f) * sp;
                d.x = (float) Math.cos(d.orbitAngle) * d.orbitRadius;
                d.y = (rng.nextFloat() - 0.5f) * Math.min(0.4f, r * 0.4f);
                d.z = (float) Math.sin(d.orbitAngle) * d.orbitRadius;
                fxDots.add(d);
                return;
            }
            case "line" -> {
                // В превью частицы летят от центра (-0.85, 0, 0) к маркеру цели (+0.95, 0.25, 0)
                px = -0.85f + (rng.nextFloat() - 0.5f) * r * 0.25f;
                py = (rng.nextFloat() - 0.5f) * r * 0.25f;
                pz = (rng.nextFloat() - 0.5f) * r * 0.25f;
                vx = 1.80f / life;
                vy = 0.25f / life;
                vz = 0f;
            }
            case "helix" -> {
                double a = fxPhase * 3.0 + i * 0.4;
                px = (float) Math.cos(a) * r; py = (float) ((fxPhase * 0.6) % 1.6) - 0.8f; pz = (float) Math.sin(a) * r;
            }
            case "beam" -> py = (rng.nextFloat() - 0.5f) * 2.0f * Math.max(0.5f, r * 2f);
            case "cone" -> {
                double a = rng.nextDouble() * Math.PI * 2.0;
                vx += (float) Math.cos(a) * sp * 1.4f; vz += (float) Math.sin(a) * sp * 1.4f; vy += 0.35f + rng.nextFloat() * 0.25f;
            }
            case "box" -> {
                px = (rng.nextFloat() * 2f - 1f) * r; py = (rng.nextFloat() * 2f - 1f) * r; pz = (rng.nextFloat() * 2f - 1f) * r;
            }
            case "burst" -> {
                double th = rng.nextDouble() * Math.PI * 2.0, ph = rng.nextDouble() * Math.PI;
                float spd = Math.max(0.25f, sp * 2.4f);
                vx += (float) (Math.sin(ph) * Math.cos(th)) * spd;
                vy += (float) Math.cos(ph) * spd;
                vz += (float) (Math.sin(ph) * Math.sin(th)) * spd;
            }
            default -> {
                double th = rng.nextDouble() * Math.PI * 2.0, ph = Math.acos(2.0 * rng.nextDouble() - 1.0);
                float rr = r * (0.4f + rng.nextFloat() * 0.6f);
                px = (float) (rr * Math.sin(ph) * Math.cos(th));
                py = (float) (rr * Math.cos(ph));
                pz = (float) (rr * Math.sin(ph) * Math.sin(th));
            }
        }
        d.x = px; d.y = py; d.z = pz;
        d.vx = vx + (rng.nextFloat() - 0.5f) * sp;
        d.vy = vy + (rng.nextFloat() - 0.5f) * sp;
        d.vz = vz + (rng.nextFloat() - 0.5f) * sp;
        fxDots.add(d);
    }

    private static float[] project3d(float x, float y, float z, float cx, float cy, float scale) {
        double yr = Math.toRadians(pvYaw), pr = Math.toRadians(pvPitch);
        double cyaw = Math.cos(yr), syaw = Math.sin(yr);
        double cp = Math.cos(pr), sp = Math.sin(pr);
        double rx = x * cyaw - z * syaw;
        double rz = x * syaw + z * cyaw;
        double ry = y * cp - rz * sp;
        double dz = y * sp + rz * cp + 4.5;
        float persp = (float) (3.8 / Math.max(0.8, dz));
        return new float[]{cx + (float) rx * scale * persp, cy - (float) ry * scale * persp, (float) dz};
    }

    private static void renderRealParticlePreview(GuiGraphics g, Font font, FeatureEntry fe,
                                                  int x, int y, int w, int h, int mx, int my) {
        int bx = x + 6, by = y + 4;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 20, 16, pvAnimPlaying ? "⏸" : "▶", "pv:play", tr("Пауза / старт", "Play / pause"), pvAnimPlaying, ACCENT) + 3;
        String oLbl = tr("1×", "1×");
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, font.width(oLbl) + 8, 16, oLbl, "fx:once", tr("Проиграть 1 раз (once + duration)", "Play once (duration)"), "once".equals(fxPreviewMode), ACCENT) + 2;
        String lLbl = tr("∞", "∞");
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, font.width(lLbl) + 8, 16, lLbl, "fx:loop", tr("Зациклить превью (loop)", "Loop preview"), "loop".equals(fxPreviewMode), ACCENT) + 2;
        String bLbl = tr("Залп", "Burst");
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, font.width(bLbl) + 8, 16, bLbl, "fx:burst", tr("Мгновенный залп (burst)", "Instant burst"), "burst".equals(fxPreviewMode), GOLD) + 3;
        String wLbl = tr("▶ В мире", "▶ World");
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, font.width(wLbl) + 8, 16, wLbl, "fx:world", tr("Запустить живой тест перед глазами в мире (без /sc reload)", "Live test in world right in front of you"), false, 0xFF22C55E) + 3;
        addBtn(g, font, nonUiHits, mx, my, x + w - 40, by, 16, 16, "", "pv:spin", tr("Автовращение", "Auto-spin"), pvAutoSpin, ACCENT);
        StudioIcons.drawReload(g, x + w - 32.0f, by + 8.0f, 10.0f, pvAutoSpin ? GOLD : TEXT);
        addBtn(g, font, nonUiHits, mx, my, x + w - 22, by, 16, 16, "", "pv:reset", tr("Сброс камеры", "Reset camera"), false, 0);
        StudioIcons.drawRestore(g, x + w - 14.0f, by + 8.0f, 10.0f, TEXT);

        long now = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0f, (now - fxLastNs) / 1_000_000_000f));
        fxLastNs = now;
        float previewDur = Math.max(0.1f, parseFloatSafe(fe.props.get("duration"), 1.5f));
        float spinDeg = parseFloatSafe(fe.props.get("spin"), 0f);
        if (pvAnimPlaying) {
            fxPhase += dt;
            if ("once".equals(fxPreviewMode)) {
                fxPreviewElapsed += dt;
            }
            boolean shouldEmit = "loop".equals(fxPreviewMode)
                    || ("once".equals(fxPreviewMode) && fxPreviewElapsed <= previewDur);
            if (shouldEmit) {
                float rate = Math.max(1f, Math.min(80f, parseFloatSafe(fe.props.get("rate"), 12f)));
                fxAccum += dt * rate;
                while (fxAccum >= 1f) { fxSpawnOne(fe, fxDots.size(), 16); fxAccum -= 1f; }
            }
            float grav = parseFloatSafe(fe.props.get("gravity"), 0f);
            float drag = Mth.clamp(parseFloatSafe(fe.props.get("drag"), 0.96f), 0.5f, 1f);
            float df = (float) Math.pow(drag, dt * 20f);
            fxDots.removeIf(d -> {
                d.age += dt;
                if (d.age >= d.maxAge) return true;
                d.rotDeg += spinDeg * dt;
                if (d.orbitMode) {
                    d.orbitAngle += d.orbitAngularSpeed * dt;
                    d.y += d.orbitYVel * dt;
                    d.x = (float) Math.cos(d.orbitAngle) * d.orbitRadius;
                    d.z = (float) Math.sin(d.orbitAngle) * d.orbitRadius;
                } else {
                    d.vy -= grav * dt;
                    d.vx *= df; d.vy *= df; d.vz *= df;
                    d.x += d.vx * dt; d.y += d.vy * dt; d.z += d.vz * dt;
                }
                return false;
            });
        }
        int c1 = parseHexArgb(fe.props.get("color_start"), 0xFF38BDF8);
        int c2 = parseHexArgb(fe.props.get("color_end"), 0xFFA78BFA);
        float a1 = Mth.clamp(parseFloatSafe(fe.props.get("alpha_start"), 1f), 0f, 1f);
        float a2 = Mth.clamp(parseFloatSafe(fe.props.get("alpha_end"), 0f), 0f, 1f);
        float s1 = Math.max(0.04f, parseFloatSafe(fe.props.get("size_start"), 0.25f));
        float s2 = Math.max(0f, parseFloatSafe(fe.props.get("size_end"), 0.05f));
        float cx = x + w * 0.5f + pvPanX, cy = y + h * 0.54f + pvPanY;
        float sc = Math.min(w, h) * 0.34f * pvZoom;
        String rawSprite = trimOrEmpty(fe.props.get("sprite"));
        ResourceLocation spriteTex = rawSprite.isEmpty() ? null
                : com.scriptcraft.client.ClientParticleSystem.resolveSpriteStrict(rawSprite, fe.namespace);
        boolean fxGlow = !"false".equalsIgnoreCase(fe.props.get("glow"));
        String shapeNorm = com.scriptcraft.script.parser.ParticleDefinition.normalizeShape(fe.props.get("shape"));

        // Полоска градиента color_start -> color_end + миниатюра загруженного PNG-спрайта (только если хватает ширины)
        if (x + w - 122 > bx + 4) {
            if (spriteTex != null) {
                int tx = x + w - 122, ty = by + 1;
                NanoVgEngine.nvgFillRoundedSolid(g, tx - 1, ty - 1, 16, 16, 3f, 0xFF0E1522);
                NanoVgEngine.nvgStrokeRoundedRect(g, tx - 1, ty - 1, 16, 16, 3f, 0.8f, 0xFF475569, 0xFF475569);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                g.blit(spriteTex, tx, ty, 14, 14, 0f, 0f, 16, 16, 16, 16);
            }
            NanoVgEngine.nvgFillRoundedGradient(g, x + w - 102, by + 4, 56, 8, 3f, c1 | 0xFF000000, c2 | 0xFF000000, true);
            NanoVgEngine.nvgStrokeRoundedRect(g, x + w - 102, by + 4, 56, 8, 3f, 0.7f, 0xFF475569, 0xFF475569);
        }

        g.enableScissor(x + 2, y + 22, x + w - 2, y + h - 14);
        // Перспективная 3D-сетка пола + перекрестие центра эмиттера
        for (int gi = -2; gi <= 2; gi++) {
            float gp = gi * 0.45f;
            float[] a1p = project3d(gp, -0.45f, -0.9f, cx, cy, sc);
            float[] a2p = project3d(gp, -0.45f, 0.9f, cx, cy, sc);
            drawLine2d(g, a1p[0], a1p[1], a2p[0], a2p[1], 1.0f, gi == 0 ? 0x4464748B : 0x22475569);
            float[] b1p = project3d(-0.9f, -0.45f, gp, cx, cy, sc);
            float[] b2p = project3d(0.9f, -0.45f, gp, cx, cy, sc);
            drawLine2d(g, b1p[0], b1p[1], b2p[0], b2p[1], 1.0f, gi == 0 ? 0x4464748B : 0x22475569);
        }
        if ("line".equals(shapeNorm)) {
            float[] sPt = project3d(-0.85f, 0f, 0f, cx, cy, sc);
            float[] ePt = project3d(0.95f, 0.25f, 0f, cx, cy, sc);
            drawLine2d(g, sPt[0], sPt[1], ePt[0], ePt[1], 1.2f, 0x5538BDF8);
            g.fill((int) sPt[0] - 4, (int) sPt[1], (int) sPt[0] + 5, (int) sPt[1] + 1, 0xAA38BDF8);
            g.fill((int) ePt[0] - 4, (int) ePt[1], (int) ePt[0] + 5, (int) ePt[1] + 1, 0xAA22C55E);
            g.fill((int) ePt[0], (int) ePt[1] - 4, (int) ePt[0] + 1, (int) ePt[1] + 5, 0xAA22C55E);
        } else {
            float[] p0 = project3d(0, 0, 0, cx, cy, sc);
            g.fill((int) p0[0] - 6, (int) p0[1], (int) p0[0] + 7, (int) p0[1] + 1, 0x6694A3B8);
            g.fill((int) p0[0], (int) p0[1] - 6, (int) p0[0] + 1, (int) p0[1] + 7, 0x6694A3B8);
        }
        fxDots.sort((da, db) -> Float.compare(
                project3d(db.x, db.y, db.z, cx, cy, sc)[2],
                project3d(da.x, da.y, da.z, cx, cy, sc)[2]));
        for (FxPreviewDot d : fxDots) {
            float t = Mth.clamp(d.age / d.maxAge, 0f, 1f);
            float[] sp = project3d(d.x, d.y, d.z, cx, cy, sc);
            float sz = Math.max(2f, Mth.lerp(t, s1, s2) * sc * 0.55f);
            int r = (int) Mth.lerp(t, (c1 >> 16) & 0xFF, (c2 >> 16) & 0xFF);
            int gr = (int) Mth.lerp(t, (c1 >> 8) & 0xFF, (c2 >> 8) & 0xFF);
            int b = (int) Mth.lerp(t, c1 & 0xFF, c2 & 0xFF);
            int al = (int) (Mth.lerp(t, a1, a2) * 255f);
            int argb = (al << 24) | (r << 16) | (gr << 8) | b;
            if (al > 4) {
                if (spriteTex != null) {
                    int isz = Math.max(6, Math.round(sz * 1.15f));
                    RenderSystem.enableBlend();
                    if (fxGlow) {
                        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
                    } else {
                        RenderSystem.defaultBlendFunc();
                    }
                    RenderSystem.setShaderColor(r / 255f, gr / 255f, b / 255f, al / 255f);
                    if (Math.abs(d.rotDeg) > 0.5f) {
                        g.pose().pushPose();
                        g.pose().translate(sp[0], sp[1], 0f);
                        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(d.rotDeg));
                        g.blit(spriteTex, -isz / 2, -isz / 2, isz, isz, 0f, 0f, 16, 16, 16, 16);
                        g.pose().popPose();
                    } else {
                        g.blit(spriteTex, Math.round(sp[0] - isz * 0.5f), Math.round(sp[1] - isz * 0.5f), isz, isz, 0f, 0f, 16, 16, 16, 16);
                    }
                    RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                    RenderSystem.defaultBlendFunc();
                } else {
                    NanoVgEngine.nvgFillRoundedSolid(g, sp[0] - sz * 0.5f, sp[1] - sz * 0.5f, sz, sz, sz * 0.48f, argb);
                }
            }
        }
        g.disableScissor();
        String sprNote;
        if (spriteTex != null) {
            sprNote = " · PNG: " + shortTail(rawSprite, 14);
        } else if (!rawSprite.isEmpty()) {
            sprNote = tr(" · ⚠ PNG не найден", " · ⚠ PNG not found");
        } else {
            sprNote = "";
        }
        String modeTag = fe.props.getOrDefault("play_mode", "once");
        String durTag = "once".equals(fxPreviewMode)
                ? String.format(Locale.ROOT, " [%.1f/%.1fs]", Math.min(fxPreviewElapsed, previewDur), previewDur)
                : "";
        g.drawString(font, trimWidth(font, "FX · play vfx \"" + fe.id + "\" " + modeTag + durTag + " · " + fxDots.size() + " pts" + sprNote, w - 12),
                x + 8, y + h - 12, !rawSprite.isEmpty() && spriteTex == null ? 0xFFF59E0B : MUTED, false);
    }

    private static PlayerPropLayer.ClientProp buildClientPropFromFeature(FeatureEntry fe) {
        String mode = fe.props.getOrDefault("mode", "model").strip().toLowerCase(Locale.ROOT);
        boolean itemMode = "item".equals(mode);
        String bone = PropManager.normalizeBone(fe.props.get("bone"));
        if (itemMode && PropManager.BONE_ALL.equals(bone)) bone = "body";
        String mainRef = itemMode
                ? trimOrEmpty(fe.props.get("item"))
                : qualifyWithNamespace(trimOrEmpty(fe.props.get("model")), fe.namespace);
        String texRaw = trimOrEmpty(fe.props.get("texture"));
        String texRef = texRaw.isEmpty() ? "" : qualifyWithNamespace(texRaw, fe.namespace);
        String glowTexRaw = trimOrEmpty(fe.props.get("glow_texture"));
        String glowTexRef = glowTexRaw.isEmpty() ? "" : qualifyWithNamespace(glowTexRaw, fe.namespace);
        String animFileRaw = trimOrEmpty(fe.props.get("anim_file"));
        String animFileRef = animFileRaw.isEmpty() ? "" : qualifyWithNamespace(animFileRaw, fe.namespace);
        String animRef = trimOrEmpty(fe.props.get("animation"));
        float animSpd = Mth.clamp(parseFloatSafe(fe.props.get("anim_speed"), 1f), 0f, 10f);
        String animMode = PropManager.normalizeAnimMode(fe.props.get("anim_mode"));
        boolean fullBright = "true".equalsIgnoreCase(trimOrEmpty(fe.props.get("glow")));
        int tintArgb = PropManager.parseColorArgb(fe.props.get("color"));
        float[] off = parseVec3Float(fe.props.get("offset"), 0, 0, 0);
        float[] rot = parseVec3Float(fe.props.get("rotation"), 0, 0, 0);
        float pSc = Mth.clamp(parseFloatSafe(fe.props.get("scale"), 1f), 0.1f, 5f);
        return new PlayerPropLayer.ClientProp(
                fe.id, bone, itemMode, mainRef, texRef, animRef,
                off[0], off[1], off[2], rot[0], rot[1], rot[2], pSc,
                trimOrEmpty(fe.props.get("bones")), trimOrEmpty(fe.props.get("map")),
                animFileRef, animSpd, animMode, fullBright, glowTexRef, tintArgb);
    }

    private static void renderRealPropPreview(GuiGraphics g, Font font, FeatureEntry fe,
                                              int x, int y, int w, int h, int mx, int my) {
        int bx = x + 6, by = y + 4;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 32, 16, tr("Двиг", "Move"), "gizmo:move", tr("Смещение (X/Y/Z, Shift — точно)", "Move offset (Shift = fine)"), gizmoMode == 0, ACCENT) + 2;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 32, 16, tr("Вращ", "Rot"), "gizmo:rotate", tr("Поворот (RX/RY/RZ)", "Rotate"), gizmoMode == 1, GOLD) + 2;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 32, 16, tr("Разм", "Scl"), "gizmo:scale", tr("Масштаб", "Scale"), gizmoMode == 2, GREEN) + 2;
        bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 32, 16, tr("Сбр.", "Zero"), "gizmo:reset", tr("Обнулить offset/rot/scale", "Reset transform"), false, RED) + 3;
        String allLbl = tr("Все", "All");
        int allW = font.width(allLbl) + 8;
        if (bx + allW < x + w - 92) {
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, allW, 16, allLbl, "gizmo:toggle_all",
                    tr("Показать все пропы этого скрипта сразу", "Preview all attach props in this script together"), propShowAll, 0xFFF472B6) + 2;
        }
        String walkLbl = tr("Шаг", "Walk");
        int walkW = font.width(walkLbl) + 8;
        if (bx + walkW < x + w - 62) {
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, walkW, 16, walkLbl, "gizmo:toggle_walk",
                    tr("Анимация ходьбы (проверка плеч и рук)", "Walk cycle preview (test shoulder/limb rigging)"), propWalkPreview, ACCENT) + 2;
        }
        if (!trimOrEmpty(fe.props.get("animation")).isEmpty() && bx + 36 < x + w - 24) {
            boolean paused = PlayerPropLayer.isStudioAnimPaused();
            bx = addBtn(g, font, nonUiHits, mx, my, bx, by, 16, 16, paused ? "▶" : "⏸", "gizmo:anim_toggle",
                    paused ? tr("Продолжить анимацию пропа", "Resume prop animation") : tr("Пауза анимации пропа", "Pause prop animation"),
                    !paused, GREEN) + 2;
            addBtn(g, font, nonUiHits, mx, my, bx, by, 16, 16, "↺", "gizmo:anim_restart",
                    tr("Перезапустить анимацию с начала (удобно для once/hold)", "Restart animation from 0s (great for once/hold)"),
                    false, GOLD);
        }
        addBtn(g, font, nonUiHits, mx, my, x + w - 22, by, 16, 16, "", "pv:reset", tr("Сброс камеры", "Reset camera"), false, 0);
        StudioIcons.drawRestore(g, x + w - 14.0f, by + 8.0f, 10.0f, TEXT);

        String bone = PropManager.normalizeBone(fe.props.get("bone"));
        boolean isRigged = PropManager.BONE_ALL.equals(bone);
        String[][] quickBones = {
                {"all", tr("Риг(Все)", "Rig(All)")},
                {"head", tr("Гол", "Head")}, {"body", tr("Торс", "Body")},
                {"right_arm", tr("Пр.Р", "R.Arm")}, {"left_arm", tr("Лв.Р", "L.Arm")},
                {"right_leg", tr("Пр.Н", "R.Leg")}, {"left_leg", tr("Лв.Н", "L.Leg")}
        };
        int bpx = x + 6, bpy = y + 22;
        for (String[] qb : quickBones) {
            int bw = font.width(qb[1]) + 7;
            if (bpx + bw > x + w - 6) break;
            int ac = "all".equals(qb[0]) ? GOLD : ACCENT;
            bpx = addBtn(g, font, nonUiHits, mx, my, bpx, bpy, bw, 14, qb[1], "gizmo:bone:" + qb[0],
                    "all".equals(qb[0])
                            ? tr("Риггинг одной модели на все части тела (руки/плечи/шлем/ноги)", "Rig single .geo.json across all 6 player limbs")
                            : qb[0],
                    bone.equals(qb[0]), ac) + 2;
        }

        // Проверяем, загружена ли .geo.json модель, чтобы показать панель кадрирования/риггинга костей снизу
        String mode = fe.props.getOrDefault("mode", "model").strip().toLowerCase(Locale.ROOT);
        String mSpec = "model".equals(mode) ? qualifyWithNamespace(trimOrEmpty(fe.props.get("model")), fe.namespace) : "";
        GeoModelData.GeoModel geoM = mSpec.isEmpty() ? null : GeoRenderer.resolveModel(mSpec);
        int boneBarH = (geoM != null && !geoM.bonesByName.isEmpty()) ? 24 : 0;

        // Реальная 3D-модель игрока + РЕАЛЬНЫЙ PlayerPropLayer (1-в-1 с игрой, все модели/предметы/риги!)
        Minecraft mc = Minecraft.getInstance();
        String skin = (mc != null && mc.player != null) ? mc.player.getGameProfile().getName() : "Steve";
        int vpY = y + 38;
        int vpBottom = y + h - 14 - boneBarH;
        int entW = Math.max(48, w - 16), entH = Math.max(60, vpBottom - vpY);
        int entX = x + 8 + Math.round(pvPanX), entY = vpY + Math.round(pvPanY);
        float entScale = Math.max(18f, Math.min(entW, entH) * 0.37f * pvZoom);
        Layout layout = new Layout(entX, entY, entW, entH, Anchor.TOP_LEFT, 0xFFFFFFFF, 0);
        EntityElement playerEl = new EntityElement(layout, true, skin, skin, EntityElement.ModelStyle.AUTO, true,
                entScale, pvYaw, pvPitch, 0f, 0f, EntityElement.LookMode.NONE, 0, 0,
                propWalkPreview, false, false, false, false, "", "", "");

        List<PlayerPropLayer.ClientProp> previewProps = new ArrayList<>();
        if (propShowAll) {
            for (FeatureEntry other : features) {
                if (other.kind == FeatureKind.PROP && other != fe) {
                    previewProps.add(buildClientPropFromFeature(other));
                }
            }
        }
        previewProps.add(buildClientPropFromFeature(fe));

        g.enableScissor(x + 2, vpY, x + w - 2, Math.max(vpY + 10, vpBottom));
        PlayerPropLayer.beginStudioPreview(previewProps, fe.id, propGizmoCap);
        try {
            GuiEntityRenderer.render(g, playerEl, lastAreaX + lastAreaW, lastAreaY + lastAreaH, mx, my);
        } catch (Throwable ignored) {
            Lighting.setupForFlatItems();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        } finally {
            PlayerPropLayer.endStudioPreview();
        }

        // Точный 3D Gizmo прямо из захваченной матрицы ModelPart игрока (никаких кривых стрелок!)
        if (propGizmoCap.valid) {
            int[] cols = {0xFFFF4D4F, 0xFF4ADE80, 0xFF38BDF8};
            String[] labels = {"X", "Y", "Z"};
            float ox = propGizmoCap.originX, oy = propGizmoCap.originY;

            // В режиме вращения рисуем настоящие 3D-кольца в плоскостях YZ, XZ, XY
            if (gizmoMode == 1) {
                float ringR = 0.46f;
                int segs = 28;
                float[] prev = new float[2], curr = new float[2];
                for (int ax = 0; ax < 3; ax++) {
                    boolean hotAx = gizmoDragAxis == ax || (mx - propGizmoCap.tipX[ax]) * (mx - propGizmoCap.tipX[ax]) + (my - propGizmoCap.tipY[ax]) * (my - propGizmoCap.tipY[ax]) <= 169f;
                    int rCol = (cols[ax] & 0x00FFFFFF) | (hotAx ? 0xE6000000 : 0x99000000);
                    for (int s = 0; s <= segs; s++) {
                        double ang = (s / (double) segs) * Math.PI * 2.0;
                        float ca = (float) Math.cos(ang) * ringR, sa = (float) Math.sin(ang) * ringR;
                        if (ax == 0) propGizmoCap.projectPreRot(0f, ca, sa, curr);
                        else if (ax == 1) propGizmoCap.projectPreRot(ca, 0f, sa, curr);
                        else propGizmoCap.projectPreRot(ca, sa, 0f, curr);
                        if (s > 0) drawLine2d(g, prev[0], prev[1], curr[0], curr[1], hotAx ? 2.0f : 1.3f, rCol);
                        prev[0] = curr[0]; prev[1] = curr[1];
                    }
                }
            }

            for (int i = 0; i < 3; i++) {
                gizmoTipX[i] = propGizmoCap.tipX[i];
                gizmoTipY[i] = propGizmoCap.tipY[i];
                gizmoDirX[i] = propGizmoCap.dirX[i];
                gizmoDirY[i] = propGizmoCap.dirY[i];
                boolean active = gizmoDragAxis == i
                        || (mx - gizmoTipX[i]) * (mx - gizmoTipX[i]) + (my - gizmoTipY[i]) * (my - gizmoTipY[i]) <= 169f
                        || distToSegmentSq(mx, my, ox, oy, gizmoTipX[i], gizmoTipY[i]) <= 30f;
                int col = active ? 0xFFFFFFFF : cols[i];
                // Тёмная подложка-контур + яркий стержень оси
                drawLine2d(g, ox, oy, gizmoTipX[i], gizmoTipY[i], active ? 4.0f : 3.0f, 0xAA080D16);
                drawLine2d(g, ox, oy, gizmoTipX[i], gizmoTipY[i], active ? 2.4f : 1.8f, cols[i]);

                if (gizmoMode == 0) {
                    // Наконечник-стрелка вдоль направления оси
                    float dx = gizmoDirX[i], dy = gizmoDirY[i];
                    float px = -dy, py = dx;
                    float headLen = active ? 9.5f : 7.5f, headW = active ? 4.5f : 3.5f;
                    float baseX = gizmoTipX[i] - dx * headLen, baseY = gizmoTipY[i] - dy * headLen;
                    drawLine2d(g, baseX + px * headW, baseY + py * headW, gizmoTipX[i] + dx * 2f, gizmoTipY[i] + dy * 2f, 2.2f, col);
                    drawLine2d(g, baseX - px * headW, baseY - py * headW, gizmoTipX[i] + dx * 2f, gizmoTipY[i] + dy * 2f, 2.2f, col);
                    drawLine2d(g, baseX + px * headW, baseY + py * headW, baseX - px * headW, baseY - py * headW, 2.0f, col);
                } else if (gizmoMode == 2) {
                    // Кубик на конце для масштаба
                    float r = active ? 5.5f : 4.2f;
                    NanoVgEngine.nvgFillRoundedSolid(g, gizmoTipX[i] - r, gizmoTipY[i] - r, r * 2f, r * 2f, 1.5f, cols[i]);
                    NanoVgEngine.nvgStrokeRoundedRect(g, gizmoTipX[i] - r, gizmoTipY[i] - r, r * 2f, r * 2f, 1.5f, 1.0f, 0xFF0A0F19, 0xFF0A0F19);
                }
                float br = active ? 6.5f : 5.2f;
                float lx = gizmoTipX[i] + gizmoDirX[i] * (gizmoMode == 0 ? 7f : 0f);
                float ly = gizmoTipY[i] + gizmoDirY[i] * (gizmoMode == 0 ? 7f : 0f);
                NanoVgEngine.nvgFillRoundedSolid(g, lx - br, ly - br, br * 2f, br * 2f, br, cols[i]);
                g.drawString(font, labels[i], Math.round(lx) - 2, Math.round(ly) - 4, 0xFF0A0F19, false);
            }
            // Белая точка пивота
            NanoVgEngine.nvgFillRoundedSolid(g, ox - 3f, oy - 3f, 6f, 6f, 3f, 0xFFFFFFFF);
            NanoVgEngine.nvgStrokeRoundedRect(g, ox - 3f, oy - 3f, 6f, 6f, 3f, 1f, 0xFF0A0F19, 0xFF0A0F19);
        }
        g.disableScissor();

        // Интерактивная полоска кадрирования / риггинга костей .geo.json (плечи->руки, шлем->голова, отключение костей)
        if (boneBarH > 0 && geoM != null) {
            int barY = vpBottom + 2;
            NanoVgEngine.nvgFillRoundedSolid(g, x + 4, barY, w - 8, 20, 4f, 0xDD0E1524);
            NanoVgEngine.nvgStrokeRoundedRect(g, x + 4, barY, w - 8, 20, 4f, 0.8f, 0xFF28354D, 0xFF28354D);
            int cxB = x + 7;
            if (isRigged) {
                String arLbl = tr("Авто-Риг", "Auto-Rig");
                int arW = font.width(arLbl) + 8;
                cxB = addBtn(g, font, nonUiHits, mx, my, cxB, barY + 3, arW, 14, arLbl, "gizmo:autorig",
                        tr("Сбросить map на авто-определение частей тела", "Reset map to auto-detect limbs"),
                        trimOrEmpty(fe.props.get("map")).isEmpty(), GOLD) + 3;
            } else {
                String clLbl = tr("Все кости", "All Bones");
                int clW = font.width(clLbl) + 8;
                cxB = addBtn(g, font, nonUiHits, mx, my, cxB, barY + 3, clW, 14, clLbl, "gizmo:slice_clear",
                        tr("Показывать все кости модели без кадрирования", "Show all bones without slicing"),
                        trimOrEmpty(fe.props.get("bones")).isEmpty(), ACCENT) + 3;
            }

            List<String> boneNames = new ArrayList<>(geoM.bonesByName.keySet());
            int perPage = 4;
            int totalPages = Math.max(1, (boneNames.size() + perPage - 1) / perPage);
            propBoneChipPage = Math.max(0, Math.min(propBoneChipPage, totalPages - 1));
            int rightLimit = totalPages > 1 ? (x + w - 34) : (x + w - 8);

            Map<String, String> effLimbs = isRigged ? PlayerPropLayer.resolveBoneLimbMap(geoM, fe.props.get("map")) : Map.of();
            Set<String> sliceSet = PropManager.parseBoneFilter(fe.props.get("bones"));
            int startIdx = propBoneChipPage * perPage;
            for (int bi = startIdx; bi < boneNames.size(); bi++) {
                String bn = boneNames.get(bi);
                String lowerB = bn.toLowerCase(Locale.ROOT);
                String chipLbl;
                int chipCol;
                boolean chipAct;
                String chipCmd;
                String chipTip;
                if (isRigged) {
                    String limb = effLimbs.getOrDefault(lowerB, "body");
                    String tag = switch (limb) {
                        case "head" -> "H";
                        case "right_arm" -> "RA";
                        case "left_arm" -> "LA";
                        case "right_leg" -> "RL";
                        case "left_leg" -> "LL";
                        case "off" -> "×";
                        default -> "B";
                    };
                    chipCol = switch (limb) {
                        case "head" -> GOLD;
                        case "right_arm" -> 0xFFFF6B6B;
                        case "left_arm" -> 0xFF38BDF8;
                        case "right_leg" -> 0xFF4ADE80;
                        case "left_leg" -> 0xFFA78BFA;
                        case "off" -> 0xFF64748B;
                        default -> 0xFFCBD5E1;
                    };
                    chipLbl = shortTail(bn, 9) + ":" + tag;
                    chipAct = !"off".equals(limb);
                    chipCmd = "gizmo:rig_cycle:" + bn;
                    chipTip = tr("Клик — сменить часть тела для кости '" + bn + "' (сейчас: " + limb + ")",
                            "Click to cycle limb for bone '" + bn + "' (current: " + limb + ")");
                } else {
                    boolean sel = sliceSet.isEmpty() || sliceSet.contains(lowerB);
                    chipLbl = shortTail(bn, 11);
                    chipCol = sel ? GREEN : 0xFF64748B;
                    chipAct = !sliceSet.isEmpty() && sliceSet.contains(lowerB);
                    chipCmd = "gizmo:slice_toggle:" + bn;
                    chipTip = tr("Клик — кадрировать/включить кость '" + bn + "'",
                            "Click to include/slice bone '" + bn + "'");
                }
                int cw = font.width(chipLbl) + 8;
                if (cxB + cw > rightLimit) break;
                cxB = addBtn(g, font, nonUiHits, mx, my, cxB, barY + 3, cw, 14, chipLbl, chipCmd, chipTip, chipAct, chipCol) + 2;
            }
            if (totalPages > 1) {
                addBtn(g, font, nonUiHits, mx, my, x + w - 32, barY + 3, 12, 14, "‹", "gizmo:bpage:-1", tr("Назад", "Prev"), false, 0);
                addBtn(g, font, nonUiHits, mx, my, x + w - 18, barY + 3, 12, 14, "›", "gizmo:bpage:1", tr("Далее", "Next"), false, 0);
            }
        }

        String statusMode = isRigged ? "RIG(all)" : bone;
        String animClip = trimOrEmpty(fe.props.get("animation"));
        String animInfo = animClip.isEmpty() ? "" : (" · ▶ " + animClip + " ×" + fe.props.getOrDefault("anim_speed", "1.0"));
        String modelWarn = ("model".equals(mode) && !mSpec.isEmpty() && geoM == null)
                ? tr(" · ⚠ .geo.json не найден", " · ⚠ .geo.json not found") : "";
        int stCol = modelWarn.isEmpty() ? MUTED : 0xFFF59E0B;
        g.drawString(font, trimWidth(font, statusMode + " · px(" + fe.props.getOrDefault("offset", "0 0 0")
                        + ") · s=" + fe.props.getOrDefault("scale", "1.0") + animInfo + modelWarn, w - 12),
                x + 6, y + h - 12, stCol, false);
    }

    private static float distToSegmentSq(float px, float py, float x1, float y1, float x2, float y2) {
        float vx = x2 - x1, vy = y2 - y1;
        float lenSq = vx * vx + vy * vy;
        if (lenSq < 0.0001f) return (px - x1) * (px - x1) + (py - y1) * (py - y1);
        float t = Mth.clamp(((px - x1) * vx + (py - y1) * vy) / lenSq, 0f, 1f);
        float dx = px - (x1 + t * vx), dy = py - (y1 + t * vy);
        return dx * dx + dy * dy;
    }

    private static void drawLine2d(GuiGraphics g, float x0, float y0, float x1, float y1, float thick, int argb) {
        int steps = Math.max(2, (int) Math.ceil(Math.hypot(x1 - x0, y1 - y0) / 2.0));
        int t = Math.max(1, Math.round(thick));
        for (int i = 0; i <= steps; i++) {
            float u = i / (float) steps;
            int px = Math.round(Mth.lerp(u, x0, x1)), py = Math.round(Mth.lerp(u, y0, y1));
            g.fill(px - t / 2, py - t / 2, px + (t + 1) / 2, py + (t + 1) / 2, argb);
        }
    }

    private static float[] parseVec3Float(@Nullable String raw, float dx, float dy, float dz) {
        if (raw == null || raw.isBlank()) return new float[]{dx, dy, dz};
        String[] p = raw.replace(',', ' ').strip().split("\\s+");
        if (p.length >= 3) {
            return new float[]{parseFloatSafe(p[0], dx), parseFloatSafe(p[1], dy), parseFloatSafe(p[2], dz)};
        }
        return new float[]{dx, dy, dz};
    }

    private static String fmtVec3(float[] v) {
        return String.format(Locale.ROOT, "%.2f %.2f %.2f", v[0], v[1], v[2]);
    }

    private static void focusPropKey(FeatureEntry cur, String key) {
        commitFocusedProp();
        focusedPropKey = key;
        propUndoPushed = false;
        propField.setValue(cur.props.getOrDefault(key, ""));
        refreshPropAutocomplete(cur, key, propField.value());
    }

    private static String findClipMatch(List<String> clips, String... needles) {
        for (String needle : needles) {
            for (String c : clips) {
                String low = c.toLowerCase(Locale.ROOT);
                if (low.equals(needle) || low.endsWith("." + needle) || low.endsWith("_" + needle) || low.contains(needle)) {
                    return c;
                }
            }
        }
        return "";
    }

    private static void launchPatrolFreeCam(ScriptDocument doc, FeatureEntry fe) {
        commitFocusedProp();
        if (nonUiDirty) applyNonUiToDocument(doc, false);
        StudioSession.guiEditorMode = true;
        String mode = PatrolDefinition.normalizeMode(fe.props.getOrDefault("mode", "loop"));
        double speed = parseFloatSafe(fe.props.get("speed"), 0.9f);
        List<PatrolDefinition.Waypoint> initPts = new ArrayList<>();
        for (Map<String, String> row : fe.listItems) {
            double[] xyz = parseVec3Double(row.get("pos"), 0, 64, 0);
            int waitT = 0;
            String ws = trimOrEmpty(row.get("wait")).toLowerCase(Locale.ROOT);
            if (!ws.isEmpty()) {
                float num = parseFloatSafe(ws.replaceAll("[^0-9.-]", ""), 0f);
                waitT = ws.endsWith("t") || ws.contains("tick") ? Math.round(num) : Math.round(num * 20f);
            }
            String lk = trimOrEmpty(row.get("look"));
            boolean hasLook = !lk.isEmpty();
            float ly = 0f, lp = 0f;
            if (hasLook) {
                String[] sp = lk.split("\\s+");
                ly = parseFloatSafe(sp[0], 0f);
                if (sp.length > 1) lp = parseFloatSafe(sp[1], 0f);
            }
            initPts.add(new PatrolDefinition.Waypoint(xyz[0], xyz[1], xyz[2], Math.max(0, waitT), ly, lp, hasLook));
        }

        final FeatureEntry targetFe = fe;
        final ScriptDocument targetDoc = doc;
        ClientRegionCamera.startPatrolPick(fe.id, mode, speed, initPts, res -> {
            StudioSession.guiEditorMode = true;
            if (res == null) return;
            pushNonUiUndo(targetFe);
            targetFe.props.put("world", res.world());
            targetFe.props.put("mode", res.mode());
            targetFe.listItems.clear();
            for (PatrolDefinition.Waypoint wp : res.points()) {
                LinkedHashMap<String, String> row = new LinkedHashMap<>();
                row.put("pos", trimNum((float) wp.x()) + " " + trimNum((float) wp.y()) + " " + trimNum((float) wp.z()));
                row.put("wait", wp.waitTicks() > 0
                        ? (wp.waitTicks() % 20 == 0 ? (wp.waitTicks() / 20) + "s" : wp.waitTicks() + "t") : "");
                row.put("look", wp.hasLook() ? (trimNum(wp.lookYaw()) + " " + trimNum(wp.lookPitch())) : "");
                targetFe.listItems.add(row);
            }
            activeListItemIdx = Math.max(0, targetFe.listItems.size() - 1);
            syncActiveListItemToProps(targetFe);
            nonUiDirty = true;
            applyNonUiToDocument(targetDoc, true);
        });
    }

    private static void launchRegionFreeCam(ScriptDocument doc, FeatureEntry fe) {
        commitFocusedProp();
        if (nonUiDirty) applyNonUiToDocument(doc, false);
        StudioSession.guiEditorMode = true;
        String shape = RegionDefinition.normalizeShape(fe.props.getOrDefault("shape", "cuboid"));
        int col = parseHexArgb(fe.props.get("color"), 0xFF38BDF8);
        int[] p1 = RegionDefinition.CUBOID.equals(shape)
                ? (trimOrEmpty(fe.props.get("pos1")).isEmpty() ? null : parseVec3Int(fe.props.get("pos1"), 0, 60, 0))
                : (trimOrEmpty(fe.props.get("center")).isEmpty() ? null : parseVec3Int(fe.props.get("center"), 0, 64, 0));
        int[] p2 = RegionDefinition.CUBOID.equals(shape) && !trimOrEmpty(fe.props.get("pos2")).isEmpty()
                ? parseVec3Int(fe.props.get("pos2"), 10, 80, 10) : null;
        double rad = parseFloatSafe(fe.props.get("radius"), 12f);
        int minY = parseIntSafe(fe.props.get("min_y"), 60);
        int maxY = parseIntSafe(fe.props.get("max_y"), 90);

        final FeatureEntry targetFe = fe;
        final ScriptDocument targetDoc = doc;
        ClientRegionCamera.startPicker(fe.id, shape, col, p1, p2, rad, minY, maxY, res -> {
            StudioSession.guiEditorMode = true;
            if (res == null) return;
            pushNonUiUndo(targetFe);
            targetFe.props.put("world", res.world());
            targetFe.props.put("shape", res.shape());
            if (RegionDefinition.CUBOID.equals(res.shape())) {
                targetFe.props.put("pos1", res.x1() + " " + res.y1() + " " + res.z1());
                targetFe.props.put("pos2", res.x2() + " " + res.y2() + " " + res.z2());
            } else {
                targetFe.props.put("center", Math.round(res.cx()) + " " + Math.round(res.cy()) + " " + Math.round(res.cz()));
                targetFe.props.put("radius", trimNum((float) res.radius()));
                if (RegionDefinition.CYLINDER.equals(res.shape())) {
                    targetFe.props.put("min_y", String.valueOf(res.minY()));
                    targetFe.props.put("max_y", String.valueOf(res.maxY()));
                }
            }
            nonUiDirty = true;
            applyNonUiToDocument(targetDoc, true);
        });
    }

    private static void launchSchematicAreaCam(ScriptDocument doc, FeatureEntry fe) {
        commitFocusedProp();
        StudioSession.guiEditorMode = true;
        int[] p1 = trimOrEmpty(fe.props.get("pos1")).isEmpty() ? null : parseVec3Int(fe.props.get("pos1"), 0, 64, 0);
        int[] p2 = trimOrEmpty(fe.props.get("pos2")).isEmpty() ? null : parseVec3Int(fe.props.get("pos2"), 8, 72, 8);
        String nm = trimOrEmpty(fe.props.getOrDefault("id", fe.id));
        final FeatureEntry targetFe = fe;
        ClientRegionCamera.startSchematicAreaPicker(nm, p1, p2, res -> {
            StudioSession.guiEditorMode = true;
            if (res == null) return;
            pushNonUiUndo(targetFe);
            targetFe.props.put("world", res.world());
            targetFe.props.put("pos1", res.x1() + " " + res.y1() + " " + res.z1());
            targetFe.props.put("pos2", res.x2() + " " + res.y2() + " " + res.z2());
            targetFe.props.put("action", "save");
            nonUiDirty = true;
            ClientToasts.push(tr("&aОбласть схематики выбрана! Нажмите «💾 Сохранить .nbt»",
                    "&aSchematic area selected! Click '💾 Save .nbt'"));
        });
    }

    private static void launchSchematicPasteCam(ScriptDocument doc, FeatureEntry fe) {
        commitFocusedProp();
        StudioSession.guiEditorMode = true;
        String nm = trimOrEmpty(fe.props.getOrDefault("id", fe.id));
        SchematicWorldEngine.SchematicSummary sum = findServerSchematic(nm);
        int sx = sum != null ? Math.max(1, sum.sizeX()) : 5;
        int sy = sum != null ? Math.max(1, sum.sizeY()) : 5;
        int sz = sum != null ? Math.max(1, sum.sizeZ()) : 5;
        String atStr = trimOrEmpty(fe.props.get("at"));
        int[] initPos = (atStr.isEmpty() || atStr.toLowerCase(Locale.ROOT).contains("player"))
                ? null : parseVec3Int(atStr, 0, 64, 0);
        int rot = parseIntSafe(fe.props.get("rotate"), 0);
        final FeatureEntry targetFe = fe;
        ClientRegionCamera.startSchematicPastePicker(nm, sx, sy, sz, initPos, rot, res -> {
            StudioSession.guiEditorMode = true;
            if (res == null) return;
            pushNonUiUndo(targetFe);
            targetFe.props.put("world", res.world());
            targetFe.props.put("at", res.x1() + " " + res.y1() + " " + res.z1());
            targetFe.props.put("rotate", String.valueOf(res.minY()));
            targetFe.props.put("action", "paste");
            nonUiDirty = true;
            ClientToasts.push(tr("&aТочка вставки выбрана: &f" + res.x1() + " " + res.y1() + " " + res.z1() + " &7(rot " + res.minY() + "°)",
                    "&aPaste target set: &f" + res.x1() + " " + res.y1() + " " + res.z1() + " &7(rot " + res.minY() + "°)"));
        });
    }

    private static void applyAutocompleteChoice(@Nullable FeatureEntry cur, String chosen) {
        if (cur == null || focusedPropKey == null) return;
        if (!propUndoPushed) {
            pushNonUiUndo(cur);
            propUndoPushed = true;
        }
        propField.setValue(chosen);
        cur.props.put(focusedPropKey, chosen);
        syncPropWriteToListItem(cur, focusedPropKey, chosen);
        if ("id".equals(focusedPropKey)) {
            cur.id = chosen.trim();
            if (cur.kind == FeatureKind.SCHEMATIC) requestSchematicPreview(cur.id, false);
        }
        if ("model".equals(focusedPropKey) || "texture".equals(focusedPropKey) || "glow_texture".equals(focusedPropKey)) {
            JsonModel3d.invalidateNegativeCache();
        }
        if (cur.kind == FeatureKind.PROP && "anim_file".equals(focusedPropKey) && trimOrEmpty(cur.props.get("animation")).isEmpty()) {
            String afSpec = qualifyWithNamespace(trimOrEmpty(chosen), cur.namespace);
            GeoModelData.AnimationFile af = afSpec.isEmpty() ? null : GeoRenderer.resolveAnimations(afSpec);
            if (af != null && !af.clips().isEmpty()) {
                cur.props.put("animation", af.clips().keySet().iterator().next());
                PlayerPropLayer.restartStudioAnim();
            }
        }
        if (cur.kind == FeatureKind.PROP && ("animation".equals(focusedPropKey) || "anim_file".equals(focusedPropKey))) {
            PlayerPropLayer.setStudioAnimPaused(false);
            PlayerPropLayer.restartStudioAnim();
        }
        nonUiDirty = true;
        acItems = List.of();
        acSelectedIdx = 0;
    }

    private static void updateWaypointSimDist(FeatureEntry fe, int mx) {
        double maxD = parseFloatSafe(fe.props.get("max_distance"), 0f);
        double maxRange = maxD > 5.0 ? Math.min(200.0, maxD * 1.15) : 60.0;
        double ratio = Mth.clamp((mx - wpSliderX) / (double) Math.max(1, wpSliderW), 0.0, 1.0);
        wpSimDist = Math.round(ratio * maxRange * 10.0) / 10.0;
    }

    private static void applyLivePropField(@Nullable FeatureEntry cur) {
        if (cur == null || focusedPropKey == null) return;
        if (!propUndoPushed) {
            pushNonUiUndo(cur);
            propUndoPushed = true;
        }
        String val = propField.value();
        cur.props.put(focusedPropKey, val);
        syncPropWriteToListItem(cur, focusedPropKey, val);
        if ("id".equals(focusedPropKey)) cur.id = val.trim();
        if ("model".equals(focusedPropKey) || "texture".equals(focusedPropKey) || "glow_texture".equals(focusedPropKey)) {
            JsonModel3d.invalidateNegativeCache();
        }
        if (cur.kind == FeatureKind.PROP && "anim_file".equals(focusedPropKey) && trimOrEmpty(cur.props.get("animation")).isEmpty()) {
            String afSpec = qualifyWithNamespace(trimOrEmpty(val), cur.namespace);
            GeoModelData.AnimationFile af = afSpec.isEmpty() ? null : GeoRenderer.resolveAnimations(afSpec);
            if (af != null && !af.clips().isEmpty()) {
                cur.props.put("animation", af.clips().keySet().iterator().next());
                PlayerPropLayer.restartStudioAnim();
            }
        }
        if (cur.kind == FeatureKind.PROP && ("animation".equals(focusedPropKey) || "anim_file".equals(focusedPropKey))) {
            PlayerPropLayer.setStudioAnimPaused(false);
            PlayerPropLayer.restartStudioAnim();
        }
        nonUiDirty = true;
    }

    private static void commitFocusedProp() {
        if (focusedPropKey != null) {
            FeatureEntry cur = activeFeature();
            if (cur != null) {
                String next = propField.value();
                String prev = cur.props.getOrDefault(focusedPropKey, "");
                if (!next.equals(prev)) {
                    if (!propUndoPushed) pushNonUiUndo(cur);
                    cur.props.put(focusedPropKey, next);
                    syncPropWriteToListItem(cur, focusedPropKey, next);
                    if ("id".equals(focusedPropKey)) cur.id = next.trim();
                    nonUiDirty = true;
                }
            }
            focusedPropKey = null;
            propUndoPushed = false;
            acItems = List.of();
            acSelectedIdx = 0;
        }
    }

    private static void pushNonUiUndo(FeatureEntry fe) {
        if (fe == null) return;
        nonUiUndo.addLast(NonUiSnap.of(fe));
        if (nonUiUndo.size() > 40) nonUiUndo.removeFirst();
        nonUiRedo.clear();
    }

    // =========================================================================
    // 11. ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ
    // =========================================================================

    private static int addBtn(GuiGraphics g, Font font, List<HitRect> hits, int mx, int my,
                              int x, int y, int w, int h, String label, String id, String tip,
                              boolean active, int accent) {
        boolean hot = mx >= x && mx < x + w && my >= y && my < y + h;
        float ht = animHover("btn:" + id + ":" + x, hot);
        int effAccent = accent != 0 ? accent : ACCENT;
        int baseBg = active ? ((effAccent & 0x00FFFFFF) | 0x44000000) : ROW_BG;
        int hotBg = active ? ((effAccent & 0x00FFFFFF) | 0x62000000) : ROW_HOT;
        int bg = lerpColor(baseBg, hotBg, ht);
        int brd = active ? effAccent : lerpColor(EDGE, accent != 0 ? effAccent : EDGE_HOT, ht);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, h, 4.0f, bg);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 4.0f, 1.0f, brd, brd);
        int baseTxt = active ? (accent == GREEN ? GREEN : (accent == GOLD ? GOLD : TEXT))
                : (accent == RED ? RED : 0xFFD4DDF0);
        int hotTxt = active ? (accent == GREEN ? GREEN : (accent == GOLD ? GOLD : 0xFFFFFFFF))
                : (accent == RED ? 0xFFFF8A8E : 0xFFFFFFFF);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, lerpColor(baseTxt, hotTxt, ht), false);
        hits.add(new HitRect(x, y, w, h, id, tip));
        if (hot && tip != null && !tip.isEmpty()) {
            hoverTip = tip;
            hoverTipX = mx + 8;
            hoverTipY = my - 4;
        }
        return x + w;
    }

    private static float animHover(String key, boolean hot) {
        float cur = hoverAnimMap.getOrDefault(key, 0f);
        float target = hot ? 1f : 0f;
        float next = cur + (target - cur) * Math.min(1f, lastDt * 14f);
        if (Math.abs(next - target) < 0.005f) next = target;
        if (next == 0f) hoverAnimMap.remove(key);
        else hoverAnimMap.put(key, next);
        return next;
    }

    private static float easeOutCubic(float t) {
        float c = Mth.clamp(t, 0f, 1f);
        float inv = 1f - c;
        return 1f - inv * inv * inv;
    }

    private static int lerpColor(int a, int b, float t) {
        float c = Mth.clamp(t, 0f, 1f);
        int aA = (a >>> 24) & 0xFF, aR = (a >> 16) & 0xFF, aG = (a >> 8) & 0xFF, aB = a & 0xFF;
        int bA = (b >>> 24) & 0xFF, bR = (b >> 16) & 0xFF, bG = (b >> 8) & 0xFF, bB = b & 0xFF;
        return (Math.round(aA + (bA - aA) * c) << 24)
                | (Math.round(aR + (bR - aR) * c) << 16)
                | (Math.round(aG + (bG - aG) * c) << 8)
                | Math.round(aB + (bB - aB) * c);
    }

    private static int scaleAlpha(int argb, float mul) {
        int a = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(mul, 0f, 1f))));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static void drawKindBadge(GuiGraphics g, Font font, FeatureKind k, int x, int y) {
        int bw = Math.max(28, font.width(k.badge) + 6);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, bw, 13, 3.0f, (k.color & 0x00FFFFFF) | 0x33000000);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, bw, 13, 3.0f, 0.9f, k.color, k.color);
        g.drawString(font, k.badge, x + (bw - font.width(k.badge)) / 2, y + 3, k.color, false);
    }

    private static void drawScrollbar(GuiGraphics g, int x, int y, int h, int scroll, int maxScroll, int viewH) {
        if (maxScroll <= 0 || h <= 10) return;
        int total = Math.max(1, viewH + maxScroll);
        int thumbH = Math.max(14, (h * viewH) / total);
        int thumbY = y + ((h - thumbH) * scroll) / maxScroll;
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, 3, h, 1.5f, 0x44090D16);
        NanoVgEngine.nvgFillRoundedSolid(g, x, thumbY, 3, thumbH, 1.5f, 0xAA38BDF8);
    }

    private static void borderRect(GuiGraphics g, int x, int y, int w, int h, int col) {
        g.fill(x, y, x + w, y + 1, col);
        g.fill(x, y + h - 1, x + w, y + h, col);
        g.fill(x, y, x + 1, y + h, col);
        g.fill(x + w - 1, y, x + w, y + h, col);
    }

    private static List<PropSpec> propSpecsFor(FeatureKind kind) {
        return switch (kind) {
            case WAYPOINT -> WAYPOINT_PROPS;
            case NPC -> NPC_PROPS;
            case ATTRIBUTE -> ATTRIBUTE_PROPS;
            case REGION -> REGION_PROPS;
            case PATROL -> PATROL_PROPS;
            case AI -> AI_PROPS;
            case SCHEMATIC -> SCHEMATIC_PROPS;
            case ENTITY -> ENTITY_PROPS;
            case BLOCK -> BLOCK_PROPS;
            case ITEM -> ITEM_PROPS;
            case RECIPE -> RECIPE_PROPS;
            case LOOT -> LOOT_PROPS;
            case PARTICLE -> PARTICLE_PROPS;
            case PROP -> PROP_PROPS;
            default -> List.of();
        };
    }

    private static PropSpec findPropSpec(FeatureKind kind, String key) {
        for (PropSpec sp : propSpecsFor(kind)) if (sp.key.equals(key)) return sp;
        return null;
    }

    private static Set<String> knownPropKeys(FeatureKind kind) {
        Set<String> out = new LinkedHashSet<>();
        for (PropSpec sp : propSpecsFor(kind)) out.add(sp.key);
        return out;
    }

    private static void initDefaults(FeatureEntry fe) {
        for (PropSpec sp : propSpecsFor(fe.kind)) {
            if (sp.defaultVal != null && !sp.defaultVal.isEmpty()) fe.props.put(sp.key, sp.defaultVal);
        }
    }

    private static FeatureKind findKind(String key) {
        for (FeatureKind k : FeatureKind.values()) if (k.key.equalsIgnoreCase(key)) return k;
        return null;
    }

    private static boolean isRu() {
        return !"en".equalsIgnoreCase(Messages.language());
    }

    private static String tr(String ru, String en) {
        return isRu() ? ru : en;
    }

    private static String trimWidth(Font font, String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        int ew = font.width("…");
        int end = s.length();
        while (end > 0 && font.width(s.substring(0, end)) + ew > maxW) end--;
        return end <= 0 ? "…" : s.substring(0, end) + "…";
    }

    private static int indentWidth(String line) {
        int n = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ' ') n++;
            else if (c == '\t') n += 4;
            else break;
        }
        return n;
    }

    private static String leadingWhitespace(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i++;
        return line.substring(0, i);
    }

    private static String stripInlineComment(String s) {
        boolean inQuotes = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inQuotes = !inQuotes;
            else if (c == '#' && !inQuotes) {
                boolean hexColor = i + 6 < s.length() && s.substring(i + 1, Math.min(s.length(), i + 7)).matches("[0-9A-Fa-f]{6}");
                if (!hexColor) return s.substring(0, i).stripTrailing();
            }
        }
        return s;
    }

    private static String unquote(String s) {
        if (s == null) return "";
        return (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) ? s.substring(1, s.length() - 1) : s;
    }

    private static String quote(String s) {
        String safe = s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + safe + "\"";
    }

    private static String joinTokens(List<Token> t, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) sb.append(' ');
            sb.append(t.get(i).quoted() ? quote(t.get(i).value()) : t.get(i).value());
        }
        return sb.toString().strip();
    }

    private static String trimOrEmpty(String s) {
        return s == null ? "" : s.strip();
    }

    private static String sanitizeId(String raw, String fallback) {
        String s = raw == null ? "" : raw.strip();
        return s.isEmpty() ? fallback : s;
    }

    private static String sanitizeDefineId(String raw, String fallback) {
        String s = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.:-]", "_");
        return s.isEmpty() ? fallback : s;
    }

    private static String sanitizeCommandSlug(String raw) {
        String s = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        return s.isEmpty() ? "item" : s;
    }

    private static String stripColorCodes(String s) {
        if (s == null) return "";
        return s.replaceAll("&[0-9a-fA-Fk-oK-OrR]", "")
                .replaceAll("&#[0-9a-fA-F]{6}", "")
                .replaceAll("<#[0-9a-fA-F]{6}>", "")
                .strip();
    }

    private static String shortTail(String s, int max) {
        if (s == null || s.length() <= max) return s == null ? "" : s;
        return "…" + s.substring(s.length() - max + 1);
    }

    private static int parseIntSafe(String raw, int def) {
        if (raw == null || raw.isBlank()) return def;
        try { return (int) Math.round(Double.parseDouble(raw.strip())); } catch (NumberFormatException e) { return def; }
    }

    private static float parseFloatSafe(String raw, float def) {
        if (raw == null || raw.isBlank()) return def;
        try { return Float.parseFloat(raw.strip()); } catch (NumberFormatException e) { return def; }
    }

    private static String trimNum(float v) {
        if (Math.abs(v - Math.round(v)) < 0.005f) return String.valueOf(Math.round(v));
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static int parseHexArgb(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String s = raw.strip();
        if ("none".equalsIgnoreCase(s) || "transparent".equalsIgnoreCase(s) || "off".equalsIgnoreCase(s)) return 0;
        if (s.startsWith("#")) s = s.substring(1);
        if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            if (s.length() == 6) return (int) (0xFF000000L | Long.parseLong(s, 16));
            if (s.length() == 8) return (int) Long.parseLong(s, 16);
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }
}
