package com.scriptcraft.client;

import com.scriptcraft.lang.Messages;
import com.scriptcraft.script.parser.Tokenizer;
import com.scriptcraft.script.parser.Tokenizer.Token;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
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

/**
 * Универсальный визуальный Редактор внутри ScriptCraft Studio (v1.4.1):
 * - объединяет редактирование и создание GUI ({@code open screen}), HUD ({@code create hud}),
 *   3D-экранов ({@code create world screen}), меток Waypoint ({@code set waypoint}),
 *   NPC ({@code spawn npc}), мобов/сущностей ({@code define entity/mob/boss}),
 *   блоков ({@code define block}) и предметов/брони ({@code define item/armor});
 * - заменяет выпадающий список экранов на отдельное окно выбора фич (Feature Browser)
 *   с переключением сортировки (по алфавиту по умолчанию / по категориям) и клиентским
 *   избранным ({@code ★}), которое всегда закреплено отдельным блоком выше всех.
 */
@OnlyIn(Dist.CLIENT)
public final class StudioUniversalEditor {
    private static final int BG_DARK = 0xFF0A0E15;
    private static final int PANEL_BG = 0xF5121926;
    private static final int PANEL_HDR = 0xFA172131;
    private static final int CARD_BG = 0xEE141D2D;
    private static final int ROW_BG = 0xFF1A2334;
    private static final int ROW_HOT = 0xFF243249;
    private static final int ROW_SEL = 0xFF213654;
    private static final int EDGE = 0xFF2A364B;
    private static final int EDGE_HOT = 0xFF4C658C;
    private static final int GOLD = 0xFFF0B85B;
    private static final int ACCENT = 0xFF58A6FF;
    private static final int GREEN = 0xFF4CC38A;
    private static final int RED = 0xFFE56B6F;
    private static final int TEXT = 0xFFE8EDF5;
    private static final int MUTED = 0xFF8A96AA;
    private static final int TOP_BAR_H = 22;

    /** Категории фич для режима сортировки «По категориям». */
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

    /** Все 8 типов фич, поддерживаемых универсальным Редактором. */
    public enum FeatureKind {
        GUI("gui", "GUI", FeatureCategory.UI, 0xFF38BDF8, "GUI Экран", "GUI Screen", true),
        HUD("hud", "HUD", FeatureCategory.UI, 0xFF60A5FA, "HUD Оверлей", "HUD Overlay", true),
        WORLD_SCREEN("world", "3D", FeatureCategory.UI, 0xFFA78BFA, "3D Экран", "3D Screen", true),
        WAYPOINT("waypoint", "WP", FeatureCategory.WORLD, 0xFFFBBF24, "Метка (Waypoint)", "Waypoint", false),
        NPC("npc", "NPC", FeatureCategory.WORLD, 0xFFFB923C, "NPC", "NPC", false),
        ENTITY("entity", "MOB", FeatureCategory.CONTENT, 0xFFF87171, "Моб / Сущность", "Mob / Entity", false),
        BLOCK("block", "BLK", FeatureCategory.CONTENT, 0xFF4ADE80, "Блок", "Block", false),
        ITEM("item", "ITM", FeatureCategory.CONTENT, 0xFF2DD4BF, "Предмет", "Item", false);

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

    /** Единая запись любой фичи, найденной в открытом .sc скрипте (или только что созданной). */
    public static final class FeatureEntry {
        public FeatureKind kind;
        public String id = "";
        public String headerKeyword = "";
        public String contextName = "";
        public int screenIndex = -1;
        public int startLine = -1;
        public int endLine = -1; // exclusive
        public String indent = "";
        public String bodyIndent = "\t";
        public final LinkedHashMap<String, String> props = new LinkedHashMap<>();
        public final List<String> extraRawLines = new ArrayList<>();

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
                    String txt = props.getOrDefault("text", "");
                    String clean = stripColorCodes(txt);
                    yield (!clean.isEmpty() ? clean + " · " : "") + ln;
                }
                case NPC -> {
                    String nm = stripColorCodes(props.getOrDefault("named", ""));
                    String skin = props.getOrDefault("skin", "");
                    String part = !nm.isEmpty() ? nm : skin;
                    yield (!part.isEmpty() ? part + " · " : "") + ln;
                }
                case ENTITY -> {
                    String ai = props.getOrDefault("ai", "hostile");
                    String hp = props.getOrDefault("health", "20");
                    yield ai + " · " + hp + " HP · " + ln;
                }
                case BLOCK -> {
                    String shape = props.getOrDefault("shape", "cube");
                    String rnd = props.getOrDefault("render", "solid");
                    yield shape + " · " + rnd + " · " + ln;
                }
                case ITEM -> {
                    String tp = props.getOrDefault("type", "item");
                    String rar = props.getOrDefault("rarity", "common");
                    yield tp + " · " + rar + " · " + ln;
                }
            };
        }

        public FeatureEntry copy() {
            FeatureEntry c = new FeatureEntry();
            c.kind = this.kind;
            c.id = this.id;
            c.headerKeyword = this.headerKeyword;
            c.contextName = this.contextName;
            c.screenIndex = this.screenIndex;
            c.startLine = this.startLine;
            c.endLine = this.endLine;
            c.indent = this.indent;
            c.bodyIndent = this.bodyIndent;
            c.props.putAll(this.props);
            c.extraRawLines.addAll(this.extraRawLines);
            return c;
        }
    }

    private enum PropType { TEXT, BOOL, CYCLE, COLOR }

    private record PropSpec(String key, String ru, String en, PropType type, String[] options,
                            String defaultVal, String sectionRu, String sectionEn, String placeholder) {
        static PropSpec text(String key, String ru, String en, String def, String secRu, String secEn, String ph) {
            return new PropSpec(key, ru, en, PropType.TEXT, null, def, secRu, secEn, ph);
        }

        static PropSpec bool(String key, String ru, String en, String def, String secRu, String secEn) {
            return new PropSpec(key, ru, en, PropType.BOOL, null, def, secRu, secEn, "");
        }

        static PropSpec cycle(String key, String ru, String en, String[] opts, String def, String secRu, String secEn) {
            return new PropSpec(key, ru, en, PropType.CYCLE, opts, def, secRu, secEn, "");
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

    // ── Состояние единого редактора ──────────────────────────────────────────
    private static final List<FeatureEntry> features = new ArrayList<>();
    private static int activeFeatureIdx = -1;
    private static String syncedDocName = "";
    private static String syncedDocSnapshot = "";
    private static boolean nonUiDirty = false;

    private static final Deque<Map<String, String>> nonUiUndo = new ArrayDeque<>();
    private static final Deque<Map<String, String>> nonUiRedo = new ArrayDeque<>();

    // Состояние окна выбора фич (отдельное окно вместо select-меню)
    private static boolean browserOpen = false;
    private static FeatureKind browserFilterKind = null; // null = все типы
    private static final StudioTextField browserSearchField = new StudioTextField().maxLength(64);
    private static boolean browserSearchFocused = false;
    private static int browserLeftScroll = 0;
    private static int browserLeftMaxScroll = 0;
    private static int browserRightScroll = 0;
    private static int browserRightMaxScroll = 0;
    private static int brX, brY, brW, brH;
    private static int brLeftX, brLeftY, brLeftW, brLeftH;
    private static int brRightX, brRightY, brRightW, brRightH;
    private static final List<HitRect> browserHits = new ArrayList<>();

    // Состояние редактора свойств для не-UI фич (Waypoint, NPC, Entity, Block, Item)
    private static int propScroll = 0;
    private static int propMaxScroll = 0;
    private static int propPanelX, propPanelY, propPanelW, propPanelH;
    private static final StudioTextField propField = new StudioTextField().maxLength(300);
    private static String focusedPropKey = null;
    private static boolean propUndoPushed = false;
    private static final List<HitRect> nonUiHits = new ArrayList<>();
    private static final List<HitRect> nonUiFieldHits = new ArrayList<>();
    private static String hoverTip = null;
    private static int hoverTipX, hoverTipY;
    private static int lastAreaX, lastAreaY, lastAreaW, lastAreaH;

    // ── Схемы редактируемых свойств по типам ─────────────────────────────────
    private static final List<PropSpec> WAYPOINT_PROPS = List.of(
            PropSpec.text("id", "ID метки", "Waypoint ID", "marker", "Основное", "General", "quest_1"),
            PropSpec.text("for", "Для игрока", "Target", "player", "Основное", "General", "player / all players"),
            PropSpec.text("at", "Позиция (at)", "Position (at)", "location of player ~~ vector(0, 1.5, 0)", "Основное", "General", "0 64 0 / location of player"),
            PropSpec.text("text", "Заголовок", "Title Text", "&eЦель", "Текст", "Text", "&eНажмите кнопку"),
            PropSpec.text("lines", "Доп. строки (|)", "Extra lines (|)", "", "Текст", "Text", "&7Строка 2 | &aСтрока 3"),
            PropSpec.text("font", "Шрифт", "Font", "", "Текст", "Text", "default / custom.ttf"),
            PropSpec.text("font_size", "Размер шрифта", "Font Size", "0", "Текст", "Text", "0 (auto) / 6..48"),
            PropSpec.text("scale", "Масштаб текста", "Text Scale", "1.0", "Текст", "Text", "0.25..4.0"),
            PropSpec.text("line_spacing", "Межстрочный", "Line Spacing", "2", "Текст", "Text", "0..24"),
            PropSpec.cycle("align", "Выравнивание", "Align", new String[]{"center", "left", "right"}, "center", "Текст", "Text"),
            PropSpec.bool("shadow", "Тень текста", "Text Shadow", "true", "Текст", "Text"),
            PropSpec.bool("show_distance", "Показать дистанцию", "Show Distance", "false", "Текст", "Text"),
            PropSpec.text("icon", "Иконка", "Icon", "compass", "Иконка и стиль", "Icon & Style", "compass / item / texture.png"),
            PropSpec.text("icon_size", "Размер иконки", "Icon Size", "14x14", "Иконка и стиль", "Icon & Style", "14x14"),
            PropSpec.color("icon_color", "Цвет иконки", "Icon Color", "", "Иконка и стиль", "Icon & Style", "#FFFFFF"),
            PropSpec.color("color", "Цвет текста", "Text Color", "#FFD166", "Иконка и стиль", "Icon & Style", "#FFD166"),
            PropSpec.color("bg", "Фон (или none)", "Background", "#99000000", "Иконка и стиль", "Icon & Style", "#99000000 / none"),
            PropSpec.color("border", "Рамка (или none)", "Border", "none", "Иконка и стиль", "Icon & Style", "#38BDF8 / none"),
            PropSpec.text("radius", "Скругление", "Corner Radius", "3", "Иконка и стиль", "Icon & Style", "0..16"),
            PropSpec.text("pad", "Отступ (pad)", "Padding", "3", "Иконка и стиль", "Icon & Style", "0..16"),
            PropSpec.text("offset", "Сдвиг X Y", "Offset X Y", "0 0", "Иконка и стиль", "Icon & Style", "0 -6"),
            PropSpec.cycle("anim", "Анимация", "Animation", new String[]{"none", "bob", "float", "pulse", "bounce"}, "none", "Поведение", "Behavior"),
            PropSpec.text("max_distance", "Макс. дистанция", "Max Distance", "", "Поведение", "Behavior", "64"),
            PropSpec.text("min_distance", "Мин. дистанция", "Min Distance", "", "Поведение", "Behavior", "2"),
            PropSpec.text("fade_distance", "Дист. затухания", "Fade Distance", "", "Поведение", "Behavior", "12"),
            PropSpec.bool("clamp_edge", "У края экрана", "Clamp to Edge", "true", "Поведение", "Behavior"),
            PropSpec.bool("distance_scale", "Масштаб от дист.", "Distance Scale", "false", "Поведение", "Behavior"),
            PropSpec.bool("beam", "Луч маяка", "Beacon Beam", "false", "Поведение", "Behavior"),
            PropSpec.bool("persistent", "Сохранять перезаход", "Persistent", "false", "Поведение", "Behavior")
    );

    private static final List<PropSpec> NPC_PROPS = List.of(
            PropSpec.text("id", "ID NPC", "NPC ID", "guard", "Основное", "General", "commander"),
            PropSpec.text("named", "Имя над головой", "Display Name", "&eСтражник", "Основное", "General", "&6Командир"),
            PropSpec.text("at", "Позиция (at)", "Position (at)", "in front of player distance 2", "Позиция", "Position", "player / 0 64 0"),
            PropSpec.text("facing", "Поворот (facing)", "Facing", "", "Позиция", "Position", "player / north / south / east / west"),
            PropSpec.text("skin", "Скин / Ник / PNG", "Skin / Name / PNG", "", "Внешность", "Appearance", "skin_id / Steve / textures/npc.png"),
            PropSpec.cycle("model", "Модель рук", "Arm Model", new String[]{"auto", "wide", "slim"}, "auto", "Внешность", "Appearance"),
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
            PropSpec.cycle("ai", "Интеллект (AI)", "AI Mode", new String[]{"hostile", "passive", "turret", "vehicle", "none"}, "hostile", "Основное", "General"),
            PropSpec.text("health", "Здоровье (HP)", "Health (HP)", "20", "Характеристики", "Stats", "40"),
            PropSpec.text("speed", "Скорость", "Move Speed", "0.25", "Характеристики", "Stats", "0.25"),
            PropSpec.text("damage", "Урон", "Attack Damage", "4", "Характеристики", "Stats", "6"),
            PropSpec.text("attack_range", "Дальность атаки", "Attack Range", "2.5", "Характеристики", "Stats", "2.5"),
            PropSpec.text("follow_range", "Дальность обзора", "Follow Range", "24", "Характеристики", "Stats", "24"),
            PropSpec.text("width", "Ширина хитбокса", "Hitbox Width", "0.8", "Габариты", "Dimensions", "0.8"),
            PropSpec.text("height", "Высота хитбокса", "Hitbox Height", "1.9", "Габариты", "Dimensions", "1.9"),
            PropSpec.text("scale", "Масштаб модели", "Model Scale", "1.0", "Габариты", "Dimensions", "1.0"),
            PropSpec.text("mount_y", "Высота посадки", "Mount Y", "", "Габариты", "Dimensions", "0.9"),
            PropSpec.text("model", "Geo модель", "Geo Model", "", "3D Модель (GeckoLib)", "3D Model (GeckoLib)", "geo/mob.geo.json"),
            PropSpec.text("texture", "Текстура", "Texture", "", "3D Модель (GeckoLib)", "3D Model (GeckoLib)", "textures/entity/mob.png"),
            PropSpec.text("animation", "Файл анимаций", "Animations File", "", "3D Модель (GeckoLib)", "3D Model (GeckoLib)", "animations/mob.animation.json"),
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
            PropSpec.bool("gravity", "Гравитация", "Gravity", "true", "Флаги", "Flags")
    );

    private static final List<PropSpec> BLOCK_PROPS = List.of(
            PropSpec.text("id", "ID блока", "Block ID", "custom_block", "Основное", "General", "steel_panel"),
            PropSpec.text("name", "Название", "Display Name", "&fНовый блок", "Основное", "General", "&bСтальная панель"),
            PropSpec.text("lore", "Описание (lore)", "Lore", "", "Основное", "General", "&7Строка 1 | &8Строка 2"),
            PropSpec.text("tab", "Вкладка креатива", "Creative Tab", "", "Основное", "General", "my_tab"),
            PropSpec.cycle("shape", "Форма (shape)", "Shape", new String[]{"cube", "slab", "stairs", "vertical_slab", "pane", "slope"}, "cube", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.cycle("facing", "Поворот (facing)", "Facing", new String[]{"none", "horizontal", "all"}, "none", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.cycle("render", "Рендер (render)", "Render Layer", new String[]{"solid", "cutout", "translucent"}, "solid", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.cycle("full", "Цельный (full)", "Full Block", new String[]{"auto", "true", "false"}, "auto", "Геометрия и рендер", "Geometry & Render"),
            PropSpec.text("hitbox", "Хитбокс", "Hitbox", "auto", "Геометрия и рендер", "Geometry & Render", "auto / 0 0 0 16 16 16"),
            PropSpec.text("forms", "Доп. формы", "Extra Forms", "", "Геометрия и рендер", "Geometry & Render", "slab, stairs"),
            PropSpec.text("model", "Модель (JSON/Geo)", "Model (JSON/Geo)", "", "Модель и текстура", "Model & Texture", "geo/chair.geo.json"),
            PropSpec.text("texture", "Текстура", "Texture", "", "Модель и текстура", "Model & Texture", "textures/block/chair.png"),
            PropSpec.text("animation", "Анимации (Geo)", "Geo Animations", "", "Модель и текстура", "Model & Texture", "animations/chair.animation.json"),
            PropSpec.text("idle_animation", "Idle анимация", "Idle Anim", "", "Модель и текстура", "Model & Texture", "idle"),
            PropSpec.text("scale", "Масштаб Geo", "Geo Scale", "1.0", "Модель и текстура", "Model & Texture", "1.0"),
            PropSpec.text("hardness", "Твёрдость", "Hardness", "1.5", "Физика", "Physics", "1.5"),
            PropSpec.text("resistance", "Взрывостойкость", "Resistance", "6", "Физика", "Physics", "6"),
            PropSpec.cycle("sound", "Звук", "Sound Type", new String[]{"stone", "wood", "metal", "glass", "grass", "sand", "wool", "snow"}, "stone", "Физика", "Physics"),
            PropSpec.text("light", "Свет (0..15)", "Light Level", "0", "Освещение", "Lighting", "0..15"),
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
            PropSpec.bool("dynamic", "Хамелеон (dynamic)", "Dynamic Mimic", "false", "Флаги", "Flags")
    );

    private static final List<PropSpec> ITEM_PROPS = List.of(
            PropSpec.text("id", "ID предмета", "Item ID", "custom_item", "Основное", "General", "keycard_l3"),
            PropSpec.text("name", "Название", "Display Name", "&eНовый предмет", "Основное", "General", "&bКлюч-карта"),
            PropSpec.text("lore", "Описание (lore)", "Lore", "", "Основное", "General", "&7Уровень доступа 3"),
            PropSpec.text("tab", "Вкладка креатива", "Creative Tab", "", "Основное", "General", "my_tab"),
            PropSpec.cycle("type", "Тип предмета", "Item Type", new String[]{
                    "item", "food", "drink", "sword", "pickaxe", "axe", "shovel", "hoe",
                    "helmet", "chestplate", "leggings", "boots", "fishing_rod", "shears", "spawn_egg"
            }, "item", "Параметры", "Parameters"),
            PropSpec.cycle("rarity", "Редкость", "Rarity", new String[]{"common", "uncommon", "rare", "epic"}, "common", "Параметры", "Parameters"),
            PropSpec.text("stack_size", "Размер стака", "Max Stack", "64", "Параметры", "Parameters", "1..64"),
            PropSpec.cycle("tier", "Материал (tier)", "Tool Tier", new String[]{"iron", "wood", "stone", "gold", "diamond", "netherite"}, "iron", "Бой и броня", "Combat & Armor"),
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
            PropSpec.text("model", "Модель (JSON/Geo)", "Model (JSON/Geo)", "", "3D и Анимации", "3D & Animations", "geo/item.geo.json"),
            PropSpec.text("texture", "Текстура", "Texture", "", "3D и Анимации", "3D & Animations", "textures/item/card.png"),
            PropSpec.text("animation", "Анимации (Geo)", "Geo Animations", "", "3D и Анимации", "3D & Animations", "animations/item.animation.json"),
            PropSpec.text("idle_animation", "Idle анимация", "Idle Anim", "", "3D и Анимации", "3D & Animations", "idle"),
            PropSpec.text("scale", "Масштаб 3D", "3D Scale", "1.0", "3D и Анимации", "3D & Animations", "1.0"),
            PropSpec.bool("hold", "Удержание ПКМ", "Hold RMB Mode", "false", "3D и Анимации", "3D & Animations"),
            PropSpec.text("hold_geo_animation", "Hold Geo аним.", "Hold Geo Anim", "", "3D и Анимации", "3D & Animations", "aim"),
            PropSpec.text("hold_player_animation", "Hold Player аним.", "Hold Player Anim", "", "3D и Анимации", "3D & Animations", "hold_rifle"),
            PropSpec.color("light_color", "Цветной свет", "Colored Light", "", "Свет и флаги", "Light & Flags", "#38BDF8"),
            PropSpec.text("light_radius", "Радиус света", "Light Radius", "", "Свет и флаги", "Light & Flags", "6.0"),
            PropSpec.text("light_intensity", "Яркость света", "Light Intensity", "1.0", "Свет и флаги", "Light & Flags", "1.0"),
            PropSpec.bool("fire_resistant", "Огнестойкий", "Fire Resistant", "false", "Свет и флаги", "Light & Flags"),
            PropSpec.bool("glow", "Свечение (glint)", "Glint / Glow", "false", "Свет и флаги", "Light & Flags"),
            PropSpec.bool("always_eat", "Есть при полном сыт.", "Always Eat", "false", "Свет и флаги", "Light & Flags")
    );

    private StudioUniversalEditor() {
    }

    // =========================================================================
    // 1. ПУБЛИЧНЫЙ API ДЛЯ StudioScreen И StudioGuiEditor
    // =========================================================================

    /** Подсчитывает ВСЕ редактируемые фичи в документе (для бейджа на кнопке «❖ Редактор»). */
    public static int countFeaturesIn(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) return 0;
        int count = StudioGuiEditor.countScreensIn(doc);
        for (String line : doc.lines) {
            String s = line.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            String lower = s.toLowerCase(Locale.ROOT);
            if (lower.startsWith("set waypoint ") || lower.startsWith("spawn npc ")) {
                count++;
            } else if (s.endsWith(":") && (lower.startsWith("define block ")
                    || lower.startsWith("define item ")
                    || lower.startsWith("define armor ")
                    || lower.startsWith("define entity ")
                    || lower.startsWith("define mob ")
                    || lower.startsWith("define boss "))) {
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
        propUndoPushed = false;
        nonUiUndo.clear();
        nonUiRedo.clear();
        ensureSynced(doc, true);
    }

    public static void flushIfDirty(ScriptDocument doc) {
        StudioGuiEditor.flushIfDirty(doc);
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) return;
        if (!doc.name.equals(syncedDocName)) return;
        commitFocusedProp(false);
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
        commitFocusedProp(false);
        nonUiRedo.addLast(new LinkedHashMap<>(cur.props));
        Map<String, String> prev = nonUiUndo.removeLast();
        cur.props.clear();
        cur.props.putAll(prev);
        cur.id = cur.props.getOrDefault("id", cur.id);
        nonUiDirty = true;
    }

    public static void redo(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            StudioGuiEditor.redo(doc);
            return;
        }
        if (cur == null || nonUiRedo.isEmpty()) return;
        commitFocusedProp(false);
        nonUiUndo.addLast(new LinkedHashMap<>(cur.props));
        Map<String, String> next = nonUiRedo.removeLast();
        cur.props.clear();
        cur.props.putAll(next);
        cur.id = cur.props.getOrDefault("id", cur.id);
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

    // ── Хуки для StudioGuiEditor ─────────────────────────────────────────────

    static boolean isFeatureBrowserOpen() {
        return browserOpen;
    }

    static void toggleFeatureBrowser() {
        browserOpen = !browserOpen;
        if (browserOpen) {
            browserSearchFocused = false;
            browserLeftScroll = 0;
            browserRightScroll = 0;
        }
    }

    static String topBarSelectorLabel(Font font, int maxW) {
        FeatureEntry cur = activeFeature();
        if (cur == null || features.isEmpty()) {
            return tr("❖ Выбрать фичу ▾", "❖ Choose Feature ▾");
        }
        String raw = "#" + (activeFeatureIdx + 1) + "/" + features.size()
                + " [" + cur.kind.badge + "] " + cur.displayName() + " ▾";
        return trimWidth(font, raw, Math.max(80, maxW));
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
            // Синхронизируем индекс, если StudioGuiEditor добавил новый экран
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

        // 1. UI-блоки из StudioGuiEditor (только реально присутствующие в документе или созданные)
        List<StudioGuiEditor.ParsedScreenBlock> screens = StudioGuiEditor.screensList();
        boolean hasRealScreens = false;
        for (StudioGuiEditor.ParsedScreenBlock s : screens) {
            if (s.headerLine >= 0) {
                hasRealScreens = true;
                break;
            }
        }
        List<FeatureEntry> nonUi = scanNonUiLines(doc.lines);
        // Если экранов в скрипте не было, а не-UI фичи есть — не подсовываем фантомный «Новый экран»
        if (hasRealScreens || nonUi.isEmpty()) {
            for (int i = 0; i < screens.size(); i++) {
                StudioGuiEditor.ParsedScreenBlock s = screens.get(i);
                // Пропускаем автосозданный пустой шаблон, если в скрипте уже есть другие фичи
                if (s.headerLine < 0 && !nonUi.isEmpty() && !StudioGuiEditor.isDirty()) {
                    continue;
                }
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
        features.sort(Comparator.comparingInt(a -> a.startLine < 0 ? Integer.MAX_VALUE : a.startLine));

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
        if (chosen < 0) chosen = 0;
        activeFeatureIdx = chosen;
        FeatureEntry sel = features.get(activeFeatureIdx);
        if (sel.kind.uiBacked && sel.screenIndex >= 0) {
            StudioGuiEditor.selectScreenIndex(sel.screenIndex);
        }
    }

    /**
     * Сканирует строки .sc скрипта и извлекает все не-UI фичи:
     * {@code set waypoint}, {@code spawn npc}, {@code define entity/mob/boss}, {@code define block}, {@code define item/armor}.
     * Метод не зависит от Minecraft/GL и используется также в автотестах.
     */
    public static List<FeatureEntry> scanNonUiLines(List<String> lines) {
        List<FeatureEntry> out = new ArrayList<>();
        if (lines == null || lines.isEmpty()) return out;

        String currentCtx = "";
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
            if (indLen == 0 && stripped.endsWith(":")) {
                if (lower.startsWith("define block ")
                        || lower.startsWith("define item ")
                        || lower.startsWith("define armor ")
                        || lower.startsWith("define entity ")
                        || lower.startsWith("define mob ")
                        || lower.startsWith("define boss ")) {
                    int end = i + 1;
                    String bodyInd = "\t";
                    boolean foundBodyInd = false;
                    List<String> bodyLines = new ArrayList<>();
                    while (end < lines.size()) {
                        String bl = lines.get(end);
                        String bs = bl.strip();
                        if (bs.isEmpty() || bs.startsWith("#")) {
                            // Пустые строки между блоками не включаем в конец блока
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
                    FeatureEntry fe = parseDefineBlockEntry(raw, bodyLines, i, end, bodyInd);
                    if (fe != null) out.add(fe);
                    i = end;
                    continue;
                } else {
                    currentCtx = stripped.substring(0, stripped.length() - 1).strip();
                }
            }

            if (lower.startsWith("set waypoint ")) {
                FeatureEntry wp = parseWaypointLine(raw, i, currentCtx);
                if (wp != null) out.add(wp);
            } else if (lower.startsWith("spawn npc ")) {
                FeatureEntry npc = parseNpcLine(raw, i, currentCtx);
                if (npc != null) out.add(npc);
            }
            i++;
        }
        return out;
    }

    private static FeatureEntry parseDefineBlockEntry(String headerRaw, List<String> bodyLines,
                                                      int startLine, int endLine, String bodyInd) {
        String stripped = headerRaw.strip();
        String noColon = stripped.endsWith(":") ? stripped.substring(0, stripped.length() - 1).strip() : stripped;
        String lower = noColon.toLowerCase(Locale.ROOT);

        FeatureKind kind;
        String kw;
        String id;
        if (lower.startsWith("define block ")) {
            kind = FeatureKind.BLOCK;
            kw = "define block";
            id = noColon.substring("define block ".length()).strip();
        } else if (lower.startsWith("define item ")) {
            kind = FeatureKind.ITEM;
            kw = "define item";
            id = noColon.substring("define item ".length()).strip();
        } else if (lower.startsWith("define armor ")) {
            kind = FeatureKind.ITEM;
            kw = "define armor";
            id = noColon.substring("define armor ".length()).strip();
        } else if (lower.startsWith("define entity ")) {
            kind = FeatureKind.ENTITY;
            kw = "define entity";
            id = noColon.substring("define entity ".length()).strip();
        } else if (lower.startsWith("define mob ")) {
            kind = FeatureKind.ENTITY;
            kw = "define mob";
            id = noColon.substring("define mob ".length()).strip();
        } else if (lower.startsWith("define boss ")) {
            kind = FeatureKind.ENTITY;
            kw = "define boss";
            id = noColon.substring("define boss ".length()).strip();
        } else {
            return null;
        }

        FeatureEntry fe = new FeatureEntry();
        fe.kind = kind;
        fe.id = id;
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
            } else if (knownKeys.contains(canon)) {
                fe.props.put(canon, val);
            } else {
                fe.extraRawLines.add(bs);
            }
        }
        return fe;
    }

    private static String canonicalDefineKey(FeatureKind kind, String rawKey) {
        return switch (kind) {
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
                default -> rawKey;
            };
            case BLOCK -> switch (rawKey) {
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
                "color", "bg", "background", "border", "radius", "pad", "padding",
                "offset", "text_offset", "text-offset",
                "max_distance", "max-distance", "distance", "min_distance", "min-distance",
                "fade_distance", "fade-distance", "fade", "distance_scale", "distance-scale",
                "anim", "animation", "beam", "beacon",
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
                    while (idx < t.size() && (t.get(idx).quoted() || !wpOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
                        idx++;
                    }
                    fe.props.put("for", joinTokens(t, start, idx));
                }
                case "at" -> {
                    int start = ++idx;
                    while (idx < t.size() && (t.get(idx).quoted() || !wpOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
                        idx++;
                    }
                    fe.props.put("at", joinTokens(t, start, idx));
                }
                case "text", "label", "named", "name" -> {
                    if (idx + 1 < t.size()) fe.props.put("text", t.get(idx + 1).value());
                    idx += 2;
                }
                case "line", "subtext" -> {
                    if (idx + 1 < t.size()) extraLines.add(t.get(idx + 1).value());
                    idx += 2;
                }
                case "lines" -> {
                    idx++;
                    while (idx < t.size() && (t.get(idx).quoted() || !wpOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
                        extraLines.add(t.get(idx).value());
                        idx++;
                    }
                }
                case "icon" -> {
                    if (idx + 1 < t.size()) fe.props.put("icon", t.get(idx + 1).value());
                    idx += 2;
                }
                case "icon_size", "icon-size", "size" -> {
                    if (idx + 1 < t.size()) fe.props.put("icon_size", t.get(idx + 1).value());
                    idx += 2;
                }
                case "icon_color", "icon-color" -> {
                    if (idx + 1 < t.size()) fe.props.put("icon_color", t.get(idx + 1).value());
                    idx += 2;
                }
                case "font" -> {
                    if (idx + 1 < t.size()) fe.props.put("font", t.get(idx + 1).value());
                    idx += 2;
                }
                case "font_size", "font-size", "text_size", "text-size" -> {
                    if (idx + 1 < t.size()) fe.props.put("font_size", t.get(idx + 1).value());
                    idx += 2;
                }
                case "scale", "text_scale", "text-scale" -> {
                    if (idx + 1 < t.size()) fe.props.put("scale", t.get(idx + 1).value());
                    idx += 2;
                }
                case "line_spacing", "line-spacing", "spacing" -> {
                    if (idx + 1 < t.size()) fe.props.put("line_spacing", t.get(idx + 1).value());
                    idx += 2;
                }
                case "align" -> {
                    if (idx + 1 < t.size()) fe.props.put("align", t.get(idx + 1).value().toLowerCase(Locale.ROOT));
                    idx += 2;
                }
                case "shadow" -> { fe.props.put("shadow", "true"); idx++; }
                case "no_shadow", "no-shadow" -> { fe.props.put("shadow", "false"); idx++; }
                case "show_distance", "show-distance" -> { fe.props.put("show_distance", "true"); idx++; }
                case "no_distance", "no-distance" -> { fe.props.put("show_distance", "false"); idx++; }
                case "color" -> {
                    if (idx + 1 < t.size()) fe.props.put("color", t.get(idx + 1).value());
                    idx += 2;
                }
                case "bg", "background" -> {
                    if (idx + 1 < t.size()) fe.props.put("bg", t.get(idx + 1).value());
                    idx += 2;
                }
                case "border" -> {
                    if (idx + 1 < t.size()) fe.props.put("border", t.get(idx + 1).value());
                    idx += 2;
                }
                case "radius" -> {
                    if (idx + 1 < t.size()) fe.props.put("radius", t.get(idx + 1).value());
                    idx += 2;
                }
                case "pad", "padding" -> {
                    if (idx + 1 < t.size()) fe.props.put("pad", t.get(idx + 1).value());
                    idx += 2;
                }
                case "offset", "text_offset", "text-offset" -> {
                    if (idx + 2 < t.size() && !t.get(idx + 2).quoted() && t.get(idx + 2).value().matches("-?\\d+(?:\\.\\d+)?")) {
                        fe.props.put("offset", t.get(idx + 1).value() + " " + t.get(idx + 2).value());
                        idx += 3;
                    } else if (idx + 1 < t.size()) {
                        fe.props.put("offset", "0 " + t.get(idx + 1).value());
                        idx += 2;
                    } else {
                        idx++;
                    }
                }
                case "max_distance", "max-distance", "distance" -> {
                    if (idx + 1 < t.size()) fe.props.put("max_distance", t.get(idx + 1).value());
                    idx += 2;
                }
                case "min_distance", "min-distance" -> {
                    if (idx + 1 < t.size()) fe.props.put("min_distance", t.get(idx + 1).value());
                    idx += 2;
                }
                case "fade_distance", "fade-distance", "fade" -> {
                    if (idx + 1 < t.size()) fe.props.put("fade_distance", t.get(idx + 1).value());
                    idx += 2;
                }
                case "distance_scale", "distance-scale" -> { fe.props.put("distance_scale", "true"); idx++; }
                case "anim", "animation" -> {
                    if (idx + 1 < t.size()) fe.props.put("anim", t.get(idx + 1).value().toLowerCase(Locale.ROOT));
                    idx += 2;
                }
                case "beam", "beacon" -> { fe.props.put("beam", "true"); idx++; }
                case "clamp_edge", "clamp-edge" -> { fe.props.put("clamp_edge", "true"); idx++; }
                case "no_clamp", "no-clamp" -> { fe.props.put("clamp_edge", "false"); idx++; }
                case "persistent", "save", "keep", "permanent", "keep_on_rejoin", "keep-on-rejoin" -> {
                    fe.props.put("persistent", "true");
                    idx++;
                }
                default -> idx++;
            }
        }
        if (!extraLines.isEmpty()) {
            fe.props.put("lines", String.join(" | ", extraLines));
        }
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
        if (idx < t.size() && !t.get(idx).quoted() && t.get(idx).value().equalsIgnoreCase("at")) {
            idx++;
        }
        int posStart = idx;
        while (idx < t.size() && (t.get(idx).quoted() || !npcOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
            idx++;
        }
        if (idx > posStart) {
            fe.props.put("at", joinTokens(t, posStart, idx));
        }

        while (idx < t.size()) {
            String w = t.get(idx).quoted() ? "" : t.get(idx).value().toLowerCase(Locale.ROOT);
            if ("with".equals(w)) {
                idx++;
                continue;
            }
            switch (w) {
                case "facing" -> {
                    int fs = ++idx;
                    while (idx < t.size() && (t.get(idx).quoted() || !npcOpts.contains(t.get(idx).value().toLowerCase(Locale.ROOT)))) {
                        idx++;
                    }
                    fe.props.put("facing", joinTokens(t, fs, idx));
                    fe.props.put("look", "false");
                }
                case "named", "name" -> {
                    if (idx + 1 < t.size()) fe.props.put("named", t.get(idx + 1).value());
                    idx += 2;
                }
                case "skin" -> {
                    if (idx + 1 < t.size()) fe.props.put("skin", t.get(idx + 1).value());
                    idx += 2;
                }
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
                case "glow" -> {
                    if (idx + 1 < t.size()) fe.props.put("glow", t.get(idx + 1).value());
                    idx += 2;
                }
                case "cape", "cloak" -> {
                    if (idx + 1 < t.size()) fe.props.put("cape", t.get(idx + 1).value());
                    idx += 2;
                }
                case "layer", "layers" -> {
                    if (idx + 1 < t.size()) fe.props.put("layer", t.get(idx + 1).value());
                    idx += 2;
                }
                case "fps" -> {
                    if (idx + 1 < t.size()) fe.props.put("fps", t.get(idx + 1).value());
                    idx += 2;
                }
                case "look", "vulnerable", "sneak", "sneaking", "translucent" -> {
                    String canon = "sneaking".equals(w) ? "sneak" : w;
                    idx++;
                    if (idx < t.size() && !t.get(idx).quoted()
                            && ("true".equalsIgnoreCase(t.get(idx).value()) || "false".equalsIgnoreCase(t.get(idx).value()))) {
                        fe.props.put(canon, t.get(idx).value().toLowerCase(Locale.ROOT));
                        idx++;
                    } else {
                        fe.props.put(canon, "true");
                    }
                }
                default -> idx++;
            }
        }
        return fe;
    }

    // =========================================================================
    // 3. СЕРИАЛИЗАЦИЯ И СОЗДАНИЕ НОВЫХ ФИЧ (HEADLESS-SAFE)
    // =========================================================================

    /** Создаёт шаблон новой не-UI фичи с валидными свойствами по умолчанию. */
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
                fe.indent = ind;
                fe.bodyIndent = ind;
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
                fe.indent = ind;
                fe.bodyIndent = ind;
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
                fe.indent = "";
                fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("name", "&cМоб #" + seqNum);
                fe.props.put("ai", "hostile");
                fe.props.put("health", "30");
                fe.props.put("speed", "0.26");
                fe.props.put("damage", "5");
                fe.props.put("spawn_egg", "#1E293B #38BDF8");
            }
            case BLOCK -> {
                fe.headerKeyword = "define block";
                fe.id = "custom_block_" + seqNum;
                fe.indent = "";
                fe.bodyIndent = ind;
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
                fe.indent = "";
                fe.bodyIndent = ind;
                fe.contextName = "define";
                fe.props.put("id", fe.id);
                fe.props.put("name", "&eПредмет #" + seqNum);
                fe.props.put("type", "item");
                fe.props.put("rarity", "uncommon");
                fe.props.put("stack_size", "64");
            }
            default -> {
            }
        }
        return fe;
    }

    /** Сериализует редактируемую не-UI фичу в чистые валидные строки .sc скрипта. */
    public static List<String> serializeFeature(FeatureEntry fe) {
        if (fe == null || fe.kind == null) return List.of();
        return switch (fe.kind) {
            case WAYPOINT -> List.of(serializeWaypoint(fe));
            case NPC -> List.of(serializeNpc(fe));
            case ENTITY, BLOCK, ITEM -> serializeDefineBlock(fe);
            default -> List.of();
        };
    }

    private static String serializeWaypoint(FeatureEntry fe) {
        String id = sanitizeId(fe.props.getOrDefault("id", fe.id), "marker");
        String ind = fe.indent == null ? "" : fe.indent;
        StringBuilder sb = new StringBuilder();
        sb.append(ind).append("set waypoint ").append(quote(id));
        String target = trimOrEmpty(fe.props.get("for"));
        if (!target.isEmpty()) {
            sb.append(" for ").append(target);
        }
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
        if (!iconSize.isEmpty() && !"14x14".equalsIgnoreCase(iconSize)) {
            sb.append(" icon_size ").append(iconSize);
        }
        String iconColor = trimOrEmpty(fe.props.get("icon_color"));
        if (!iconColor.isEmpty() && !"none".equalsIgnoreCase(iconColor)) {
            sb.append(" icon_color ").append(iconColor);
        }
        String font = trimOrEmpty(fe.props.get("font"));
        if (!font.isEmpty() && !"default".equalsIgnoreCase(font)) {
            sb.append(" font ").append(quote(font));
        }
        String fontSize = trimOrEmpty(fe.props.get("font_size"));
        if (!fontSize.isEmpty() && !"0".equals(fontSize)) {
            sb.append(" font_size ").append(fontSize);
        }
        String scale = trimOrEmpty(fe.props.get("scale"));
        if (!scale.isEmpty() && !"1".equals(scale) && !"1.0".equals(scale)) {
            sb.append(" scale ").append(scale);
        }
        String spacing = trimOrEmpty(fe.props.get("line_spacing"));
        if (!spacing.isEmpty() && !"2".equals(spacing)) {
            sb.append(" line_spacing ").append(spacing);
        }
        String align = trimOrEmpty(fe.props.get("align")).toLowerCase(Locale.ROOT);
        if ("left".equals(align) || "right".equals(align)) {
            sb.append(" align ").append(align);
        }
        if ("false".equalsIgnoreCase(fe.props.get("shadow"))) {
            sb.append(" no_shadow");
        }
        if ("true".equalsIgnoreCase(fe.props.get("show_distance"))) {
            sb.append(" show_distance");
        }
        String color = trimOrEmpty(fe.props.get("color"));
        if (!color.isEmpty()) sb.append(" color ").append(color);

        String bg = trimOrEmpty(fe.props.get("bg"));
        if (!bg.isEmpty() && !"#99000000".equalsIgnoreCase(bg)) {
            sb.append(" bg ").append(bg);
        }
        String border = trimOrEmpty(fe.props.get("border"));
        if (!border.isEmpty() && !"none".equalsIgnoreCase(border)) {
            sb.append(" border ").append(border);
        }
        String radius = trimOrEmpty(fe.props.get("radius"));
        if (!radius.isEmpty() && !"3".equals(radius)) {
            sb.append(" radius ").append(radius);
        }
        String pad = trimOrEmpty(fe.props.get("pad"));
        if (!pad.isEmpty() && !"3".equals(pad)) {
            sb.append(" pad ").append(pad);
        }
        String offset = trimOrEmpty(fe.props.get("offset"));
        if (!offset.isEmpty() && !"0 0".equals(offset) && !"0".equals(offset)) {
            sb.append(" offset ").append(offset);
        }
        String maxDist = trimOrEmpty(fe.props.get("max_distance"));
        if (!maxDist.isEmpty()) sb.append(" max_distance ").append(maxDist);
        String minDist = trimOrEmpty(fe.props.get("min_distance"));
        if (!minDist.isEmpty()) sb.append(" min_distance ").append(minDist);
        String fadeDist = trimOrEmpty(fe.props.get("fade_distance"));
        if (!fadeDist.isEmpty()) sb.append(" fade_distance ").append(fadeDist);

        String anim = trimOrEmpty(fe.props.get("anim")).toLowerCase(Locale.ROOT);
        if (!anim.isEmpty() && !"none".equals(anim)) {
            sb.append(" anim ").append(anim);
        }
        if ("true".equalsIgnoreCase(fe.props.get("distance_scale"))) sb.append(" distance_scale");
        if ("true".equalsIgnoreCase(fe.props.get("beam"))) sb.append(" beam");
        if ("false".equalsIgnoreCase(fe.props.get("clamp_edge"))) {
            sb.append(" no_clamp");
        } else {
            sb.append(" clamp_edge");
        }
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
        if (posLow.startsWith("in front of ") || posLow.startsWith("behind ")) {
            sb.append(' ').append(pos);
        } else {
            sb.append(" at ").append(pos);
        }

        String facing = trimOrEmpty(fe.props.get("facing"));
        if (!facing.isEmpty()) {
            sb.append(" facing ").append(facing);
        }
        String named = trimOrEmpty(fe.props.get("named"));
        if (!named.isEmpty()) sb.append(" named ").append(quote(named));
        String skin = trimOrEmpty(fe.props.get("skin"));
        if (!skin.isEmpty()) sb.append(" skin ").append(quote(skin));
        String model = trimOrEmpty(fe.props.get("model")).toLowerCase(Locale.ROOT);
        if ("slim".equals(model) || "wide".equals(model)) {
            sb.append(' ').append(model);
        }
        String glow = trimOrEmpty(fe.props.get("glow"));
        if (!glow.isEmpty()) sb.append(" glow ").append(quote(glow));
        String cape = trimOrEmpty(fe.props.get("cape"));
        if (!cape.isEmpty()) sb.append(" cape ").append(quote(cape));
        String layer = trimOrEmpty(fe.props.get("layer"));
        if (!layer.isEmpty()) sb.append(" layer ").append(quote(layer));
        String fps = trimOrEmpty(fe.props.get("fps"));
        if (!fps.isEmpty()) sb.append(" fps ").append(fps);

        boolean look = !"false".equalsIgnoreCase(fe.props.get("look"));
        if (!facing.isEmpty() && look) {
            sb.append(" look true");
        } else if (facing.isEmpty() && !look) {
            sb.append(" look false");
        }
        if ("true".equalsIgnoreCase(fe.props.get("vulnerable"))) sb.append(" vulnerable");
        if ("true".equalsIgnoreCase(fe.props.get("sneak"))) sb.append(" sneak");
        if ("true".equalsIgnoreCase(fe.props.get("translucent"))) sb.append(" translucent");
        return sb.toString();
    }

    private static List<String> serializeDefineBlock(FeatureEntry fe) {
        List<String> lines = new ArrayList<>();
        String kw = (fe.headerKeyword == null || fe.headerKeyword.isBlank())
                ? switch (fe.kind) {
            case BLOCK -> "define block";
            case ENTITY -> "define entity";
            default -> "define item";
        } : fe.headerKeyword;
        String id = sanitizeDefineId(fe.props.getOrDefault("id", fe.id), fe.kind.key + "_1");
        String ind = fe.indent == null ? "" : fe.indent;
        String bInd = (fe.bodyIndent == null || fe.bodyIndent.isEmpty()) ? "\t" : fe.bodyIndent;

        lines.add(ind + kw + " " + id + ":");
        List<PropSpec> specs = propSpecsFor(fe.kind);
        for (PropSpec sp : specs) {
            if ("id".equals(sp.key)) continue;
            String val = trimOrEmpty(fe.props.get(sp.key));
            if (val.isEmpty()) continue;
            if ("full".equals(sp.key) && "auto".equalsIgnoreCase(val)) continue;
            // Пропускаем значения по умолчанию для компактности, кроме ключевых визуальных полей
            if (isOmissibleDefault(fe.kind, sp, val)) continue;
            lines.add(bInd + sp.key + ": " + formatDefineValue(sp, val));
        }
        for (String extra : fe.extraRawLines) {
            if (extra != null && !extra.isBlank()) {
                lines.add(bInd + extra.strip());
            }
        }
        if (lines.size() == 1) {
            lines.add(bInd + "name: " + quote(id));
        }
        return lines;
    }

    private static boolean isOmissibleDefault(FeatureKind kind, PropSpec sp, String val) {
        if ("name".equals(sp.key) || "ai".equals(sp.key) || "type".equals(sp.key)) return false;
        if (sp.defaultVal == null) return false;
        if (sp.type == PropType.BOOL) {
            return val.equalsIgnoreCase(sp.defaultVal);
        }
        return switch (sp.key) {
            case "scale", "light_intensity", "speed", "jump" ->
                    "1".equals(val) || "1.0".equals(val);
            case "light", "redstone_power", "inventory", "durability", "defense", "toughness",
                    "use_duration", "cooldown", "heal" ->
                    "0".equals(val) || "0.0".equals(val);
            case "friction" -> "0.6".equals(val);
            case "hitbox" -> "auto".equalsIgnoreCase(val);
            case "shape" -> kind == FeatureKind.BLOCK && "cube".equalsIgnoreCase(val);
            case "facing" -> kind == FeatureKind.BLOCK && "none".equalsIgnoreCase(val);
            case "render" -> kind == FeatureKind.BLOCK && "solid".equalsIgnoreCase(val);
            case "rarity" -> kind == FeatureKind.ITEM && "common".equalsIgnoreCase(val);
            case "tier" -> kind == FeatureKind.ITEM && "iron".equalsIgnoreCase(val) && !isTieredItem(kind);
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

    private static boolean isTieredItem(FeatureKind kind) {
        return false;
    }

    private static String formatDefineValue(PropSpec sp, String val) {
        if (sp.type == PropType.BOOL) {
            return "true".equalsIgnoreCase(val) ? "true" : "false";
        }
        if (sp.type == PropType.CYCLE) {
            return val.toLowerCase(Locale.ROOT);
        }
        if (sp.type == PropType.COLOR || val.contains("#") || val.contains(" ") || val.contains("&") || val.contains(":")) {
            // Простые числа не берём в кавычки, всё со спецсимволами — в кавычки (защищает # от комментариев!)
            if (val.matches("-?\\d+(?:\\.\\d+)?")) return val;
            return quote(val);
        }
        if ("name".equals(sp.key) || "lore".equals(sp.key) || "inventory_title".equals(sp.key)) {
            return quote(val);
        }
        return val;
    }

    // =========================================================================
    // 4. СОРТИРОВКА И ИЗБРАННОЕ ДЛЯ ОКНА ВЫБОРА ФИЧ (HEADLESS-SAFE)
    // =========================================================================

    /**
     * Разделяет 8 типов фич на:
     * [0] — Избранные (всегда отдельной группой выше всех!),
     * [1] — Остальные (либо все, отсортированные по алфавиту A–Z по умолчанию, либо по категориям).
     */
    public static List<List<FeatureKind>> partitionKinds(boolean byCategory, Set<String> favorites, boolean russian) {
        List<FeatureKind> favs = new ArrayList<>();
        List<FeatureKind> others = new ArrayList<>();
        Set<String> favNorm = favorites == null ? Set.of() : favorites;

        for (FeatureKind k : FeatureKind.values()) {
            if (favNorm.contains(k.typeFavKey())) {
                favs.add(k);
            } else {
                others.add(k);
            }
        }
        Comparator<FeatureKind> cmp = byCategory
                ? Comparator.comparingInt((FeatureKind k) -> k.category.ordinal())
                .thenComparing(k -> k.label(russian), String.CASE_INSENSITIVE_ORDER)
                : Comparator.comparing(k -> k.label(russian), String.CASE_INSENSITIVE_ORDER);
        favs.sort(cmp);
        others.sort(cmp);
        return List.of(favs, others);
    }

    /**
     * Разделяет список фич скрипта на:
     * [0] — Избранные (отдельно сверху),
     * [1] — Остальные, отсортированные по алфавиту (по умолчанию) или по категориям.
     */
    public static List<List<FeatureEntry>> partitionEntries(List<FeatureEntry> all, boolean byCategory,
                                                            Set<String> favorites, FeatureKind filterKind, String query) {
        List<FeatureEntry> favs = new ArrayList<>();
        List<FeatureEntry> others = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Set<String> favNorm = favorites == null ? Set.of() : favorites;

        for (FeatureEntry fe : all) {
            if (filterKind != null && fe.kind != filterKind) continue;
            if (!q.isEmpty()) {
                String hay = (fe.displayName() + " " + fe.kind.badge + " " + fe.kind.ruName + " "
                        + fe.kind.enName + " " + fe.subtitle()).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            if (favNorm.contains(fe.favKey())) {
                favs.add(fe);
            } else {
                others.add(fe);
            }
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
        commitFocusedProp(false);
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
            // Вставляем новую фичу в конец документа
            String prefix = doc.lines.isEmpty() || doc.lines.get(doc.lines.size() - 1).isBlank() ? "" : "\n\n";
            String blockText;
            int headerOffset = 0;
            if (cur.kind == FeatureKind.WAYPOINT || cur.kind == FeatureKind.NPC) {
                String cmdName = (cur.kind == FeatureKind.WAYPOINT ? "/wp_" : "/npc_") + sanitizeCommandSlug(cur.id);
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
        features.add(created);
        activeFeatureIdx = features.size() - 1;
        nonUiUndo.clear();
        nonUiRedo.clear();
        propScroll = 0;
        focusedPropKey = null;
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
        commitFocusedProp(false);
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
        nonUiDirty = false;
        syncedDocSnapshot = "";
        rebuildFeatureList(doc, false);
        ClientToasts.push(tr("&eФича удалена (Ctrl+Z в коде отменит)", "&eFeature deleted (Ctrl+Z in code to undo)"));
    }

    private static void flushActiveEditsBeforeSwitch(ScriptDocument doc) {
        FeatureEntry cur = activeFeature();
        if (cur == null) return;
        if (cur.kind.uiBacked) {
            StudioGuiEditor.flushIfDirty(doc);
        } else {
            commitFocusedProp(false);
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
        propUndoPushed = false;
        propScroll = 0;
        nonUiUndo.clear();
        nonUiRedo.clear();
        nonUiDirty = false;
        if (sel.kind.uiBacked && sel.screenIndex >= 0) {
            StudioGuiEditor.selectScreenIndex(sel.screenIndex);
        }
    }

    private static FeatureEntry activeFeature() {
        if (features.isEmpty()) return null;
        if (activeFeatureIdx < 0 || activeFeatureIdx >= features.size()) {
            activeFeatureIdx = 0;
        }
        return features.get(activeFeatureIdx);
    }

    // =========================================================================
    // 6. РЕНДЕР (ЕДИНЫЙ РЕДАКТОР + ОТДЕЛЬНОЕ ОКНО ВЫБОРА ФИЧ)
    // =========================================================================

    public static void render(GuiGraphics g, Font font, ScriptDocument doc,
                              int x, int y, int w, int h, int fullW, int fullH, int mx, int my) {
        lastAreaX = x;
        lastAreaY = y;
        lastAreaW = w;
        lastAreaH = h;
        hoverTip = null;
        ensureSynced(doc, false);

        int effMx = browserOpen ? -9999 : mx;
        int effMy = browserOpen ? -9999 : my;

        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            StudioGuiEditor.render(g, font, doc, x, y, w, h, fullW, fullH, effMx, effMy);
        } else {
            renderNonUiEditor(g, font, doc, cur, x, y, w, h, effMx, effMy);
        }

        // Отдельное модальное окно выбора фич поверх холста и 3D-элементов
        if (browserOpen) {
            g.flush();
            com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 650f);
            renderFeatureBrowser(g, font, doc, x, y, w, h, mx, my);
            g.pose().popPose();
        }

        // Тултип поверх всего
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
                                          int x, int y, int w, int h, int mx, int my) {
        nonUiHits.clear();
        nonUiFieldHits.clear();

        // Тёмный фон с тонкой сеткой
        g.fill(x, y, x + w, y + h, BG_DARK);
        int step = 20;
        for (int gx = x + step; gx < x + w; gx += step) {
            g.fill(gx, y + TOP_BAR_H, gx + 1, y + h, 0x0A58A6FF);
        }
        for (int gy = y + TOP_BAR_H + step; gy < y + h; gy += step) {
            g.fill(x, gy, x + w, gy + 1, 0x0A58A6FF);
        }

        // Верхняя панель управления
        renderNonUiTopBar(g, font, cur, x, y, w, mx, my);

        int bodyY = y + TOP_BAR_H;
        int bodyH = Math.max(40, h - TOP_BAR_H);

        if (cur == null) {
            renderEmptyWelcome(g, font, x, bodyY, w, bodyH, mx, my);
            return;
        }

        // Две колонки: слева — визуальная карточка-превью + сгенерированный код; справа — инспектор свойств
        int inspW = Math.max(230, Math.min(340, (int) (w * 0.44f)));
        int previewW = Math.max(180, w - inspW - 14);
        int pvX = x + 6;
        int pvY = bodyY + 6;
        int pvH = bodyH - 12;

        propPanelX = pvX + previewW + 4;
        propPanelY = pvY;
        propPanelW = Math.max(180, x + w - propPanelX - 6);
        propPanelH = pvH;

        renderPreviewPane(g, font, cur, pvX, pvY, previewW, pvH);
        renderPropertyInspector(g, font, cur, propPanelX, propPanelY, propPanelW, propPanelH, mx, my);
    }

    private static void renderNonUiTopBar(GuiGraphics g, Font font, FeatureEntry cur,
                                          int x, int y, int w, int mx, int my) {
        g.fill(x, y, x + w, y + TOP_BAR_H, PANEL_HDR);
        g.fill(x, y + TOP_BAR_H - 1, x + w, y + TOP_BAR_H, EDGE);

        int by = y + 3;
        int rx = x + w - 6;
        // Резервируем правую главную кнопку «✔ В скрипт» заранее, чтобы левые кнопки никогда с ней не перекрывались!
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
                    tr("Открыть отдельное окно выбора всех фич скрипта", "Open Feature Browser window"),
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

        // Остальные кнопки справа (только если помещаются без наложения!)
        if (cur != null) {
            int curRx = applyX;
            int delW = 18;
            if (curRx - delW - 3 >= cx + 4) {
                curRx -= delW + 3;
                addBtn(g, font, nonUiHits, mx, my, curRx, by, delW, 16, "✕", "act:delete",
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
            String jumpLbl = "</>";
            int jumpW = font.width(jumpLbl) + 10;
            if (curRx - jumpW - 3 >= cx + 4) {
                curRx -= jumpW + 3;
                addBtn(g, font, nonUiHits, mx, my, curRx, by, jumpW, 16, jumpLbl, "act:jump",
                        tr("Перейти к строке этой фичи в коде", "Jump to this feature in code editor"), false, 0);
            }
        }
    }

    private static void renderEmptyWelcome(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        int cardW = Math.min(w - 24, 460);
        int cardH = Math.min(h - 24, 240);
        int cx = x + (w - cardW) / 2;
        int cy = y + (h - cardH) / 2;

        NanoVgEngine.nvgFillRoundedGradient(g, cx, cy, cardW, cardH, 8.0f, 0xF0151E2E, 0xF00F1624, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, cx, cy, cardW, cardH, 8.0f, 1.0f, EDGE_HOT, EDGE_HOT);

        String title = tr("❖ Редактор ScriptCraft", "❖ ScriptCraft Editor");
        g.drawString(font, title, cx + (cardW - font.width(title)) / 2, cy + 14, GOLD, false);
        String sub = tr("В этом скрипте пока нет фич — выберите, что создать:",
                "No features in this script yet — pick what to create:");
        g.drawString(font, trimWidth(font, sub, cardW - 24),
                cx + (cardW - Math.min(cardW - 24, font.width(sub))) / 2, cy + 30, MUTED, false);

        boolean ru = isRu();
        List<List<FeatureKind>> parts = partitionKinds(ClientUiSettings.editorSortByCategory(),
                ClientUiSettings.editorFavorites(), ru);
        List<FeatureKind> ordered = new ArrayList<>();
        ordered.addAll(parts.get(0));
        ordered.addAll(parts.get(1));

        int cols = 2;
        int gap = 8;
        int tileW = (cardW - 28 - gap) / cols;
        int tileH = 28;
        int startY = cy + 50;
        for (int i = 0; i < ordered.size(); i++) {
            FeatureKind k = ordered.get(i);
            int tx = cx + 14 + (i % cols) * (tileW + gap);
            int ty = startY + (i / cols) * (tileH + 6);
            if (ty + tileH > cy + cardH - 34) break;
            boolean hot = mx >= tx && mx < tx + tileW && my >= ty && my < ty + tileH;
            boolean fav = ClientUiSettings.isEditorFavorite(k.typeFavKey());
            NanoVgEngine.nvgFillRoundedSolid(g, tx, ty, tileW, tileH, 5.0f, hot ? ROW_HOT : ROW_BG);
            NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty, tileW, tileH, 5.0f, 1.0f, hot ? k.color : EDGE, hot ? k.color : EDGE);
            drawKindBadge(g, font, k, tx + 6, ty + 7);
            String name = (fav ? "★ " : "") + k.label(ru);
            g.drawString(font, trimWidth(font, name, tileW - 56), tx + 38, ty + 10, fav ? GOLD : TEXT, false);
            g.drawString(font, "+", tx + tileW - 14, ty + 10, GREEN, false);
            nonUiHits.add(new HitRect(tx, ty, tileW, tileH, "create:" + k.key,
                    tr("Создать: ", "Create: ") + k.label(ru)));
        }

        String openBr = tr("❖ Открыть окно выбора фич и избранного", "❖ Open Feature Browser & Favorites");
        int bw = Math.min(cardW - 28, font.width(openBr) + 20);
        addBtn(g, font, nonUiHits, mx, my, cx + (cardW - bw) / 2, cy + cardH - 26, bw, 18, openBr, "nav:browser",
                tr("Сортировка по алфавиту / категориям и избранное", "Alphabetical / Category sort & Favorites"), true, ACCENT);
    }

    private static void renderPreviewPane(GuiGraphics g, Font font, FeatureEntry fe, int x, int y, int w, int h) {
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 7.0f, 0xE6121A28, 0xE60D131F, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 7.0f, 1.0f, EDGE, EDGE);

        // Заголовок превью
        drawKindBadge(g, font, fe.kind, x + 10, y + 9);
        g.drawString(font, trimWidth(font, fe.displayName(), Math.max(40, w - 90)), x + 44, y + 11, TEXT, false);
        String lineTag = fe.startLine >= 0 ? (":" + (fe.startLine + 1)) : "new";
        g.drawString(font, lineTag, x + w - font.width(lineTag) - 10, y + 11, MUTED, false);
        g.fill(x + 8, y + 26, x + w - 8, y + 27, EDGE);

        int visH = Math.max(96, (int) ((h - 34) * 0.56f));
        int visY = y + 32;
        g.enableScissor(x + 6, visY, x + w - 6, visY + visH);
        switch (fe.kind) {
            case WAYPOINT -> renderWaypointPreview(g, font, fe, x + 10, visY, w - 20, visH);
            case NPC -> renderNpcPreview(g, font, fe, x + 10, visY, w - 20, visH);
            case ENTITY -> renderEntityPreview(g, font, fe, x + 10, visY, w - 20, visH);
            case BLOCK -> renderBlockPreview(g, font, fe, x + 10, visY, w - 20, visH);
            case ITEM -> renderItemPreview(g, font, fe, x + 10, visY, w - 20, visH);
            default -> {
            }
        }
        g.disableScissor();

        // Нижняя секция: живой предпросмотр генерируемого кода .sc
        int codeY = visY + visH + 6;
        int codeH = Math.max(44, y + h - codeY - 8);
        NanoVgEngine.nvgFillRoundedSolid(g, x + 8, codeY, w - 16, codeH, 5.0f, 0xEE0A0F18);
        NanoVgEngine.nvgStrokeRoundedRect(g, x + 8, codeY, w - 16, codeH, 5.0f, 1.0f, 0xFF212C40, 0xFF212C40);
        g.drawString(font, tr("Предпросмотр кода .sc", "Generated .sc Preview"), x + 14, codeY + 5, MUTED, false);
        g.fill(x + 12, codeY + 16, x + w - 12, codeY + 17, 0xFF1B2435);

        List<String> codeLines = serializeFeature(fe);
        g.enableScissor(x + 10, codeY + 18, x + w - 10, codeY + codeH - 4);
        int ly = codeY + 21;
        for (String cl : codeLines) {
            if (ly + 9 > codeY + codeH - 2) break;
            String disp = cl.replace("\t", "  ");
            g.drawString(font, trimWidth(font, disp, w - 28), x + 14, ly, 0xFFC8D6EA, false);
            ly += 10;
        }
        g.disableScissor();
    }

    private static void renderWaypointPreview(GuiGraphics g, Font font, FeatureEntry fe, int x, int y, int w, int h) {
        int bgCol = parseHexArgb(fe.props.get("bg"), 0x99000000);
        int brdCol = parseHexArgb(fe.props.get("border"), 0);
        int txtCol = parseHexArgb(fe.props.get("color"), 0xFFFFD166);
        int radius = parseIntSafe(fe.props.get("radius"), 3);
        int pad = Math.max(2, Math.min(12, parseIntSafe(fe.props.get("pad"), 3)));
        boolean beam = "true".equalsIgnoreCase(fe.props.get("beam"));
        boolean showDist = "true".equalsIgnoreCase(fe.props.get("show_distance"));
        String icon = trimOrEmpty(fe.props.get("icon"));
        String title = stripColorCodes(fe.props.getOrDefault("text", fe.id));
        if (title.isEmpty()) title = fe.id;

        List<String> lines = new ArrayList<>();
        lines.add(title);
        String extra = trimOrEmpty(fe.props.get("lines"));
        if (!extra.isEmpty()) {
            for (String p : extra.split("\\|")) {
                String clean = stripColorCodes(p.strip());
                if (!clean.isEmpty()) lines.add(clean);
            }
        }
        if (showDist) lines.add("12.4 m");

        int cx = x + w / 2;
        int cy = y + h / 2 - 4;

        // Луч маяка если включён beam
        if (beam) {
            int beamCol = (txtCol & 0x00FFFFFF) | 0x44000000;
            g.fill(cx - 5, y + 4, cx + 5, y + h - 20, beamCol);
            g.fill(cx - 2, y + 4, cx + 2, y + h - 20, (txtCol & 0x00FFFFFF) | 0x88000000);
        }

        int maxTxtW = 40;
        for (String ln : lines) maxTxtW = Math.max(maxTxtW, font.width(ln));
        int boxW = Math.min(w - 20, maxTxtW + pad * 2 + (!icon.isEmpty() ? 20 : 4));
        int boxH = Math.max(22, lines.size() * 11 + pad * 2);
        int bx = cx - boxW / 2;
        int by = cy - boxH / 2;

        if (bgCol != 0) {
            NanoVgEngine.nvgFillRoundedSolid(g, bx, by, boxW, boxH, Math.min(12, radius), bgCol);
        }
        if (brdCol != 0) {
            NanoVgEngine.nvgStrokeRoundedRect(g, bx, by, boxW, boxH, Math.min(12, radius), 1.0f, brdCol, brdCol);
        } else {
            NanoVgEngine.nvgStrokeRoundedRect(g, bx, by, boxW, boxH, Math.min(12, radius), 1.0f, 0x55FFFFFF, 0x55FFFFFF);
        }

        int txStart = bx + pad;
        if (!icon.isEmpty()) {
            int icCol = parseHexArgb(fe.props.get("icon_color"), txtCol);
            NanoVgEngine.nvgFillRoundedSolid(g, bx + pad, by + (boxH - 14) / 2, 14, 14, 3.0f, (icCol & 0x00FFFFFF) | 0x44000000);
            NanoVgEngine.nvgStrokeRoundedRect(g, bx + pad, by + (boxH - 14) / 2, 14, 14, 3.0f, 1.0f, icCol, icCol);
            g.drawString(font, "✦", bx + pad + 4, by + (boxH - 8) / 2, icCol, false);
            txStart += 18;
        }
        int ty = by + pad + 1;
        for (int i = 0; i < lines.size(); i++) {
            int col = i == 0 ? txtCol : MUTED;
            g.drawString(font, trimWidth(font, lines.get(i), Math.max(20, bx + boxW - txStart - pad)), txStart, ty, col,
                    !"false".equalsIgnoreCase(fe.props.get("shadow")));
            ty += 11;
        }

        // Плашки активных флагов снизу
        List<String> tags = new ArrayList<>();
        tags.add("at: " + trimOrEmpty(fe.props.get("at")));
        if ("true".equalsIgnoreCase(fe.props.get("clamp_edge"))) tags.add("clamp_edge");
        if (beam) tags.add("beam");
        if ("true".equalsIgnoreCase(fe.props.get("persistent"))) tags.add("persistent");
        String anim = trimOrEmpty(fe.props.get("anim"));
        if (!anim.isEmpty() && !"none".equalsIgnoreCase(anim)) tags.add("anim:" + anim);
        drawTagStrip(g, font, x, y + h - 16, w, tags, FeatureKind.WAYPOINT.color);
    }

    private static void renderNpcPreview(GuiGraphics g, Font font, FeatureEntry fe, int x, int y, int w, int h) {
        int cx = x + w / 2;
        int topY = y + 8;
        String name = stripColorCodes(fe.props.getOrDefault("named", fe.id));
        if (name.isEmpty()) name = fe.id;
        int nw = font.width(name) + 10;
        NanoVgEngine.nvgFillRoundedSolid(g, cx - nw / 2, topY, nw, 13, 3.0f, 0xAA000000);
        g.drawString(font, name, cx - font.width(name) / 2, topY + 3, TEXT, true);

        // Схематический силуэт NPC (Steve / Alex)
        boolean slim = "slim".equalsIgnoreCase(fe.props.get("model"));
        boolean sneak = "true".equalsIgnoreCase(fe.props.get("sneak"));
        int armW = slim ? 6 : 8;
        int headY = topY + 18 + (sneak ? 4 : 0);
        int colBody = 0xFF334155;
        int colSkin = 0xFFE2B791;
        int colBrd = FeatureKind.NPC.color;
        NanoVgEngine.nvgFillRoundedSolid(g, cx - 10, headY, 20, 20, 3.0f, colSkin);
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - 10, headY, 20, 20, 3.0f, 1.0f, colBrd, colBrd);
        g.fill(cx - 6, headY + 7, cx - 3, headY + 10, 0xFF1E293B);
        g.fill(cx + 3, headY + 7, cx + 6, headY + 10, 0xFF1E293B);
        NanoVgEngine.nvgFillRoundedSolid(g, cx - 10, headY + 22, 20, 26, 2.0f, colBody);
        NanoVgEngine.nvgFillRoundedSolid(g, cx - 11 - armW, headY + 22, armW, 24, 2.0f, 0xFF475569);
        NanoVgEngine.nvgFillRoundedSolid(g, cx + 11, headY + 22, armW, 24, 2.0f, 0xFF475569);
        NanoVgEngine.nvgFillRoundedSolid(g, cx - 9, headY + 49, 8, 22, 2.0f, 0xFF1E293B);
        NanoVgEngine.nvgFillRoundedSolid(g, cx + 1, headY + 49, 8, 22, 2.0f, 0xFF1E293B);

        List<String> tags = new ArrayList<>();
        tags.add("model:" + fe.props.getOrDefault("model", "auto"));
        String skin = trimOrEmpty(fe.props.get("skin"));
        if (!skin.isEmpty()) tags.add("skin:" + shortTail(skin, 18));
        if (!"false".equalsIgnoreCase(fe.props.get("look"))) tags.add("look");
        String facing = trimOrEmpty(fe.props.get("facing"));
        if (!facing.isEmpty()) tags.add("facing:" + facing);
        if ("true".equalsIgnoreCase(fe.props.get("vulnerable"))) tags.add("vulnerable");
        drawTagStrip(g, font, x, y + h - 16, w, tags, FeatureKind.NPC.color);
    }

    private static void renderEntityPreview(GuiGraphics g, Font font, FeatureEntry fe, int x, int y, int w, int h) {
        float ew = parseFloatSafe(fe.props.get("width"), 0.8f);
        float eh = parseFloatSafe(fe.props.get("height"), 1.9f);
        float sc = parseFloatSafe(fe.props.get("scale"), 1.0f);
        float hp = parseFloatSafe(fe.props.get("health"), 20f);
        float dmg = parseFloatSafe(fe.props.get("damage"), 4f);
        float spd = parseFloatSafe(fe.props.get("speed"), 0.25f);

        // Визуализация хитбокса слева
        int boxAreaW = Math.min(110, w / 2 - 8);
        int boxAreaH = Math.max(54, h - 24);
        int baseX = x + boxAreaW / 2;
        int baseY = y + boxAreaH - 6;
        float pxPerBlock = Math.min(34f, (boxAreaH - 18f) / Math.max(1.5f, eh * sc));
        int bw = Math.max(12, Math.min(boxAreaW - 10, Math.round(ew * sc * pxPerBlock)));
        int bh = Math.max(16, Math.min(boxAreaH - 14, Math.round(eh * sc * pxPerBlock)));
        NanoVgEngine.nvgFillRoundedSolid(g, baseX - bw / 2, baseY - bh, bw, bh, 4.0f, 0x33F87171);
        NanoVgEngine.nvgStrokeRoundedRect(g, baseX - bw / 2, baseY - bh, bw, bh, 4.0f, 1.2f, FeatureKind.ENTITY.color, FeatureKind.ENTITY.color);
        String dimLbl = String.format(Locale.ROOT, "%.1f×%.1f (×%.1f)", ew, eh, sc);
        g.drawString(font, dimLbl, Math.max(x, baseX - font.width(dimLbl) / 2), baseY + 2, MUTED, false);

        // Статы справа
        int sx = x + boxAreaW + 10;
        int sw = Math.max(60, w - boxAreaW - 12);
        int sy = y + 6;
        g.drawString(font, trimWidth(font, stripColorCodes(fe.props.getOrDefault("name", fe.id)), sw), sx, sy, TEXT, false);
        sy += 13;
        drawStatBar(g, font, sx, sy, sw, "HP " + trimNum(hp), Math.min(1f, hp / 100f), RED);
        sy += 16;
        drawStatBar(g, font, sx, sy, sw, "DMG " + trimNum(dmg), Math.min(1f, dmg / 20f), GOLD);
        sy += 16;
        drawStatBar(g, font, sx, sy, sw, "SPD " + trimNum(spd), Math.min(1f, spd / 0.6f), ACCENT);

        List<String> tags = new ArrayList<>();
        tags.add("AI:" + fe.props.getOrDefault("ai", "hostile"));
        String mdl = trimOrEmpty(fe.props.get("model"));
        if (!mdl.isEmpty()) tags.add("geo:" + shortTail(mdl, 16));
        String egg = trimOrEmpty(fe.props.get("spawn_egg"));
        if (!egg.isEmpty() && !"false".equalsIgnoreCase(egg)) tags.add("spawn_egg");
        drawTagStrip(g, font, x, y + h - 16, w, tags, FeatureKind.ENTITY.color);
    }

    private static void renderBlockPreview(GuiGraphics g, Font font, FeatureEntry fe, int x, int y, int w, int h) {
        String shape = fe.props.getOrDefault("shape", "cube");
        int light = parseIntSafe(fe.props.get("light"), 0);
        int lightCol = parseHexArgb(fe.props.get("light_color"), light > 0 ? 0xFFFFD166 : 0);

        int cx = x + Math.min(64, w / 3);
        int cy = y + (h - 20) / 2;

        // Аура света, если задан light или light_color
        if (light > 0 || lightCol != 0) {
            int aura = (lightCol != 0 ? lightCol : 0xFFFFD166) & 0x00FFFFFF;
            NanoVgEngine.nvgFillRoundedSolid(g, cx - 34, cy - 34, 68, 68, 34.0f, aura | 0x26000000);
            NanoVgEngine.nvgFillRoundedSolid(g, cx - 26, cy - 26, 52, 52, 26.0f, aura | 0x40000000);
        }

        // Силуэт формы блока
        int col = FeatureKind.BLOCK.color;
        switch (shape) {
            case "slab" -> {
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 22, cy, 44, 22, 3.0f, 0x554ADE80);
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - 22, cy, 44, 22, 3.0f, 1.2f, col, col);
            }
            case "vertical_slab" -> {
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 22, cy - 22, 22, 44, 3.0f, 0x554ADE80);
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - 22, cy - 22, 22, 44, 3.0f, 1.2f, col, col);
            }
            case "pane" -> {
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 5, cy - 22, 10, 44, 2.0f, 0x554ADE80);
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - 5, cy - 22, 10, 44, 2.0f, 1.2f, col, col);
            }
            case "stairs" -> {
                g.fill(cx - 22, cy, cx + 22, cy + 22, 0x554ADE80);
                g.fill(cx, cy - 22, cx + 22, cy, 0x664ADE80);
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - 22, cy, 44, 22, 2.0f, 1.0f, col, col);
                NanoVgEngine.nvgStrokeRoundedRect(g, cx, cy - 22, 22, 22, 2.0f, 1.0f, col, col);
            }
            default -> {
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 22, cy - 22, 44, 44, 4.0f, 0x444ADE80);
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - 22, cy - 22, 44, 44, 4.0f, 1.2f, col, col);
            }
        }

        int sx = cx + 36;
        int sw = Math.max(50, x + w - sx - 4);
        int sy = y + 8;
        g.drawString(font, trimWidth(font, stripColorCodes(fe.props.getOrDefault("name", fe.id)), sw), sx, sy, TEXT, false);
        sy += 13;
        g.drawString(font, trimWidth(font, "shape: " + shape + " · " + fe.props.getOrDefault("render", "solid"), sw), sx, sy, MUTED, false);
        sy += 12;
        g.drawString(font, trimWidth(font, "facing: " + fe.props.getOrDefault("facing", "none")
                + " · full: " + fe.props.getOrDefault("full", "auto"), sw), sx, sy, MUTED, false);
        sy += 12;
        g.drawString(font, trimWidth(font, "hard: " + fe.props.getOrDefault("hardness", "1.5")
                + " · light: " + light, sw), sx, sy, MUTED, false);

        List<String> tags = new ArrayList<>();
        tags.add("sound:" + fe.props.getOrDefault("sound", "stone"));
        String mdl = trimOrEmpty(fe.props.get("model"));
        if (!mdl.isEmpty()) tags.add("model:" + shortTail(mdl, 16));
        if (!trimOrEmpty(fe.props.get("light_color")).isEmpty()) tags.add("RGB:" + fe.props.get("light_color"));
        if ("true".equalsIgnoreCase(fe.props.get("glow"))) tags.add("glow");
        drawTagStrip(g, font, x, y + h - 16, w, tags, col);
    }

    private static void renderItemPreview(GuiGraphics g, Font font, FeatureEntry fe, int x, int y, int w, int h) {
        String rarity = fe.props.getOrDefault("rarity", "common").toLowerCase(Locale.ROOT);
        int rarCol = switch (rarity) {
            case "uncommon" -> 0xFFFFFF55;
            case "rare" -> 0xFF55FFFF;
            case "epic" -> 0xFFFF55FF;
            default -> 0xFFFFFFFF;
        };

        // Карточка в стиле тултипа Minecraft
        int cardW = Math.min(w - 16, 260);
        int cardH = Math.min(h - 24, 86);
        int cx = x + (w - cardW) / 2;
        int cy = y + Math.max(4, (h - 20 - cardH) / 2);

        NanoVgEngine.nvgFillRoundedSolid(g, cx, cy, cardW, cardH, 5.0f, 0xF010081A);
        NanoVgEngine.nvgStrokeRoundedRect(g, cx, cy, cardW, cardH, 5.0f, 1.2f, 0xCC5018B8, 0xCC280864);

        int ty = cy + 8;
        String name = stripColorCodes(fe.props.getOrDefault("name", fe.id));
        if (name.isEmpty()) name = fe.id;
        g.drawString(font, trimWidth(font, name, cardW - 16), cx + 8, ty, rarCol, true);
        ty += 12;
        String lore = trimOrEmpty(fe.props.get("lore"));
        if (!lore.isEmpty()) {
            for (String l : lore.split("\\|")) {
                if (ty + 10 > cy + cardH - 18) break;
                g.drawString(font, trimWidth(font, stripColorCodes(l.strip()), cardW - 16), cx + 8, ty, 0xFFAA88CC, false);
                ty += 10;
            }
        }
        String type = fe.props.getOrDefault("type", "item");
        StringBuilder meta = new StringBuilder(type).append(" · stack ").append(fe.props.getOrDefault("stack_size", "64"));
        if (!trimOrEmpty(fe.props.get("damage")).isEmpty()) meta.append(" · DMG ").append(fe.props.get("damage"));
        if (parseIntSafe(fe.props.get("defense"), 0) > 0) meta.append(" · DEF ").append(fe.props.get("defense"));
        g.drawString(font, trimWidth(font, meta.toString(), cardW - 16), cx + 8, cy + cardH - 14, MUTED, false);

        List<String> tags = new ArrayList<>();
        tags.add("rarity:" + rarity);
        String mdl = trimOrEmpty(fe.props.get("model"));
        if (!mdl.isEmpty()) tags.add("3D:" + shortTail(mdl, 15));
        if ("true".equalsIgnoreCase(fe.props.get("hold"))) tags.add("hold");
        if ("true".equalsIgnoreCase(fe.props.get("glow"))) tags.add("glow");
        drawTagStrip(g, font, x, y + h - 16, w, tags, FeatureKind.ITEM.color);
    }

    private static void renderPropertyInspector(GuiGraphics g, Font font, FeatureEntry fe,
                                                int x, int y, int w, int h, int mx, int my) {
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 7.0f, 0xEE131B2A, 0xEE0F1623, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 7.0f, 1.0f, EDGE, EDGE);

        boolean ru = isRu();
        String hdr = tr("Свойства · ", "Properties · ") + fe.kind.label(ru);
        g.drawString(font, trimWidth(font, hdr, w - 16), x + 10, y + 8, GOLD, false);
        g.fill(x + 6, y + 21, x + w - 6, y + 22, EDGE);

        int viewX = x + 6;
        int viewY = y + 25;
        int viewW = w - 16;
        int viewH = Math.max(20, h - 30);

        List<PropSpec> specs = propSpecsFor(fe.kind);
        g.enableScissor(viewX, viewY, viewX + viewW, viewY + viewH);

        int cy = viewY - propScroll;
        String lastSec = "";
        int labelW = Math.min(114, Math.max(76, viewW / 3 + 8));
        int ctrlX = viewX + labelW + 4;
        int ctrlW = Math.max(60, viewW - labelW - 6);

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
                String lbl = ru ? sp.ru : sp.en;
                g.drawString(font, trimWidth(font, lbl, labelW - 2), viewX + 2, cy + 5, TEXT, false);
                String val = fe.props.getOrDefault(sp.key, sp.defaultVal == null ? "" : sp.defaultVal);

                switch (sp.type) {
                    case BOOL -> {
                        boolean on = "true".equalsIgnoreCase(val);
                        boolean hot = mx >= ctrlX && mx < ctrlX + 54 && my >= cy + 1 && my < cy + 17;
                        int bg = on ? (hot ? 0xFF2B6E52 : 0xFF1F543E) : (hot ? ROW_HOT : ROW_BG);
                        int brd = on ? GREEN : EDGE;
                        NanoVgEngine.nvgFillRoundedSolid(g, ctrlX, cy + 1, 54, 16, 4.0f, bg);
                        NanoVgEngine.nvgStrokeRoundedRect(g, ctrlX, cy + 1, 54, 16, 4.0f, 1.0f, brd, brd);
                        String txt = on ? tr("ВКЛ", "ON") : tr("ВЫКЛ", "OFF");
                        g.drawString(font, txt, ctrlX + (54 - font.width(txt)) / 2, cy + 5, on ? GREEN : MUTED, false);
                        nonUiHits.add(new HitRect(ctrlX, cy + 1, 54, 16, "prop_bool:" + sp.key, null));
                    }
                    case CYCLE -> {
                        boolean hot = mx >= ctrlX && mx < ctrlX + ctrlW && my >= cy + 1 && my < cy + 17;
                        NanoVgEngine.nvgFillRoundedSolid(g, ctrlX, cy + 1, ctrlW, 16, 4.0f, hot ? ROW_HOT : ROW_BG);
                        NanoVgEngine.nvgStrokeRoundedRect(g, ctrlX, cy + 1, ctrlW, 16, 4.0f, 1.0f, hot ? ACCENT : EDGE, hot ? ACCENT : EDGE);
                        g.drawString(font, trimWidth(font, val, ctrlW - 18), ctrlX + 5, cy + 5, GOLD, false);
                        g.drawString(font, "▸", ctrlX + ctrlW - 10, cy + 5, MUTED, false);
                        nonUiHits.add(new HitRect(ctrlX, cy + 1, ctrlW, 16, "prop_cycle:" + sp.key,
                                tr("Нажмите для переключения значения", "Click to cycle option")));
                    }
                    case TEXT, COLOR -> {
                        int fx = ctrlX;
                        int fw = ctrlW;
                        if (sp.type == PropType.COLOR) {
                            int swCol = parseHexArgb(val, 0);
                            NanoVgEngine.nvgFillRoundedSolid(g, ctrlX, cy + 2, 14, 14, 3.0f, swCol != 0 ? swCol : 0xFF1E293B);
                            NanoVgEngine.nvgStrokeRoundedRect(g, ctrlX, cy + 2, 14, 14, 3.0f, 1.0f, EDGE_HOT, EDGE_HOT);
                            fx += 17;
                            fw = Math.max(40, fw - 17);
                        }
                        boolean foc = sp.key.equals(focusedPropKey);
                        if (foc) {
                            propField.render(g, font, fx, cy + 1, fw, 16, true, sp.placeholder,
                                    0xFF0E1522, ACCENT, TEXT, MUTED);
                        } else {
                            boolean hot = mx >= fx && mx < fx + fw && my >= cy + 1 && my < cy + 17;
                            g.fill(fx, cy + 1, fx + fw, cy + 17, hot ? 0xFF162033 : 0xFF101826);
                            borderRect(g, fx, cy + 1, fw, 16, hot ? EDGE_HOT : EDGE);
                            String show = val.isEmpty() ? sp.placeholder : val;
                            g.drawString(font, trimWidth(font, show, fw - 8), fx + 4, cy + 5,
                                    val.isEmpty() ? MUTED : TEXT, false);
                        }
                        nonUiFieldHits.add(new HitRect(fx, cy + 1, fw, 16, sp.key, null));
                    }
                }
            }
            cy += rowH + 2;
        }

        g.disableScissor();
        int totalContentH = (cy + propScroll) - viewY + 8;
        propMaxScroll = Math.max(0, totalContentH - viewH);
        propScroll = Math.max(0, Math.min(propScroll, propMaxScroll));
        drawScrollbar(g, x + w - 7, viewY, viewH, propScroll, propMaxScroll, viewH);
    }

    // =========================================================================
    // 7. ОТДЕЛЬНОЕ ОКНО ВЫБОРА ФИЧ (FEATURE BROWSER: АЛФАВИТ / КАТЕГОРИИ / ★ ИЗБРАННОЕ)
    // =========================================================================

    private static void renderFeatureBrowser(GuiGraphics g, Font font, ScriptDocument doc,
                                             int x, int y, int w, int h, int mx, int my) {
        browserHits.clear();
        // Затемнение фона под модальным окном
        g.fill(x, y, x + w, y + h, 0x99060910);

        brW = Math.max(360, Math.min(w - 24, 650));
        brH = Math.max(240, Math.min(h - 24, 410));
        brX = x + (w - brW) / 2;
        brY = y + (h - brH) / 2;

        // Тень и карточка окна
        NanoVgEngine.nvgFillRoundedSolid(g, brX + 4, brY + 5, brW, brH, 9.0f, 0x88000000);
        NanoVgEngine.nvgFillRoundedGradient(g, brX, brY, brW, brH, 8.0f, 0xFC141C2B, 0xFC0F1522, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, brX, brY, brW, brH, 8.0f, 1.2f, EDGE_HOT, EDGE_HOT);

        boolean ru = isRu();
        boolean byCat = ClientUiSettings.editorSortByCategory();
        Set<String> favs = ClientUiSettings.editorFavorites();

        // Шапка окна
        NanoVgEngine.nvgFillRoundedSolid(g, brX + 1, brY + 1, brW - 2, 26, 7.0f, PANEL_HDR);
        g.fill(brX + 1, brY + 26, brX + brW - 1, brY + 27, EDGE);
        String title = tr("❖ Выбор фич скрипта", "❖ Script Feature Browser");
        g.drawString(font, title, brX + 10, brY + 9, GOLD, false);

        // Переключатель сортировки: [А–Я / A–Z (по умолчанию)] [Категории]
        int closeX = brX + brW - 24;
        addBtn(g, font, browserHits, mx, my, closeX, brY + 5, 18, 16, "✕", "br:close",
                tr("Закрыть окно (Esc)", "Close window (Esc)"), false, RED);

        String catLbl = tr("Категории", "Categories");
        int catW = font.width(catLbl) + 12;
        int catX = closeX - catW - 6;
        addBtn(g, font, browserHits, mx, my, catX, brY + 5, catW, 16, catLbl, "br:sort_cat",
                tr("Группировать по категориям (Интерфейс / Мир / Контент)", "Group by category (Interface / World / Content)"),
                byCat, ACCENT);

        String azLbl = tr("А–Я", "A–Z");
        int azW = font.width(azLbl) + 12;
        int azX = catX - azW - 3;
        addBtn(g, font, browserHits, mx, my, azX, brY + 5, azW, 16, azLbl, "br:sort_az",
                tr("Сортировка по алфавиту (по умолчанию)", "Sort alphabetically (default)"),
                !byCat, ACCENT);

        // Строка поиска
        int searchY = brY + 32;
        int searchX = brX + 10;
        int searchW = brW - 20;
        browserSearchField.render(g, font, searchX, searchY, searchW, 18, browserSearchFocused,
                tr("Поиск фич по имени, типу или ID...", "Search features by name, type or ID..."),
                0xFF0C121D, browserSearchFocused ? ACCENT : EDGE, TEXT, MUTED);
        browserHits.add(new HitRect(searchX, searchY, searchW, 18, "br:search", null));
        if (!browserSearchField.value().isEmpty()) {
            addBtn(g, font, browserHits, mx, my, searchX + searchW - 18, searchY + 1, 16, 16, "×", "br:clear_search",
                    tr("Очистить поиск", "Clear search"), false, 0);
        }

        // Две колонки внутри окна: слева — Типы фич (+ Избранное сверху + [+]), справа — Фичи в скрипте (+ Избранное сверху)
        int colsY = searchY + 24;
        int colsH = Math.max(80, brY + brH - colsY - 10);
        brLeftX = brX + 10;
        brLeftY = colsY;
        brLeftW = Math.min(226, Math.max(175, (int) (brW * 0.36f)));
        brLeftH = colsH;

        brRightX = brLeftX + brLeftW + 8;
        brRightY = colsY;
        brRightW = Math.max(150, brX + brW - brRightX - 10);
        brRightH = colsH;

        // Подложки левой и правой панелей
        NanoVgEngine.nvgFillRoundedSolid(g, brLeftX, brLeftY, brLeftW, brLeftH, 6.0f, 0xEE0E1522);
        NanoVgEngine.nvgStrokeRoundedRect(g, brLeftX, brLeftY, brLeftW, brLeftH, 6.0f, 1.0f, EDGE, EDGE);
        NanoVgEngine.nvgFillRoundedSolid(g, brRightX, brRightY, brRightW, brRightH, 6.0f, 0xEE0E1522);
        NanoVgEngine.nvgStrokeRoundedRect(g, brRightX, brRightY, brRightW, brRightH, 6.0f, 1.0f, EDGE, EDGE);

        renderBrowserLeftTypes(g, font, ru, byCat, favs, mx, my);
        renderBrowserRightFeatures(g, font, ru, byCat, favs, mx, my);
    }

    private static void renderBrowserLeftTypes(GuiGraphics g, Font font, boolean ru, boolean byCat,
                                               Set<String> favs, int mx, int my) {
        g.drawString(font, tr("Типы фич (+ создать)", "Feature Types (+ create)"), brLeftX + 8, brLeftY + 6, MUTED, false);
        g.fill(brLeftX + 6, brLeftY + 18, brLeftX + brLeftW - 6, brLeftY + 19, EDGE);

        int vx = brLeftX + 4;
        int vy = brLeftY + 22;
        int vw = brLeftW - 12;
        int vh = Math.max(20, brLeftH - 26);

        // Подсчёт количества каждого типа в текущем скрипте
        int[] counts = new int[FeatureKind.values().length];
        for (FeatureEntry fe : features) {
            counts[fe.kind.ordinal()]++;
        }

        List<List<FeatureKind>> parts = partitionKinds(byCat, favs, ru);
        List<FeatureKind> favKinds = parts.get(0);
        List<FeatureKind> otherKinds = parts.get(1);

        g.enableScissor(vx, vy, vx + vw, vy + vh);
        int cy = vy - browserLeftScroll;

        // 1. ОТДЕЛЬНАЯ СЕКЦИЯ «★ ИЗБРАННОЕ» ВЫШЕ ВСЕХ!
        if (!favKinds.isEmpty()) {
            if (cy + 14 >= vy && cy <= vy + vh) {
                g.drawString(font, tr("★ ИЗБРАННОЕ", "★ FAVORITES"), vx + 4, cy + 2, GOLD, false);
                g.fill(vx + 4, cy + 12, vx + vw - 2, cy + 13, 0x55F0B85B);
            }
            cy += 15;
            for (FeatureKind k : favKinds) {
                cy = drawBrowserTypeRow(g, font, k, counts[k.ordinal()], true, ru, vx, cy, vw, vy, vh, mx, my);
            }
            cy += 4;
        }

        // Строка «Все фичи» (сброс фильтра типа)
        {
            int rh = 19;
            if (cy + rh >= vy && cy <= vy + vh) {
                boolean sel = browserFilterKind == null;
                boolean hot = mx >= vx && mx < vx + vw && my >= cy && my < cy + rh;
                NanoVgEngine.nvgFillRoundedSolid(g, vx, cy, vw, rh, 4.0f, sel ? ROW_SEL : (hot ? ROW_HOT : ROW_BG));
                if (sel) g.fill(vx, cy + 2, vx + 2, cy + rh - 2, ACCENT);
                String allLbl = tr("Все фичи", "All Features") + " (" + features.size() + ")";
                g.drawString(font, trimWidth(font, allLbl, vw - 12), vx + 6, cy + 6, sel ? GOLD : TEXT, false);
                browserHits.add(new HitRect(vx, cy, vw, rh, "br:filter_all", null));
            }
            cy += rh + 4;
        }

        // 2. Все остальные типы (по алфавиту или с заголовками категорий)
        FeatureCategory lastCat = null;
        for (FeatureKind k : otherKinds) {
            if (byCat && k.category != lastCat) {
                lastCat = k.category;
                if (cy + 14 >= vy && cy <= vy + vh) {
                    g.drawString(font, lastCat.label(ru).toUpperCase(Locale.ROOT), vx + 4, cy + 2, lastCat.color, false);
                    g.fill(vx + 4, cy + 12, vx + vw - 2, cy + 13, (lastCat.color & 0x00FFFFFF) | 0x44000000);
                }
                cy += 15;
            }
            cy = drawBrowserTypeRow(g, font, k, counts[k.ordinal()], false, ru, vx, cy, vw, vy, vh, mx, my);
        }

        g.disableScissor();
        int totalH = (cy + browserLeftScroll) - vy + 6;
        browserLeftMaxScroll = Math.max(0, totalH - vh);
        browserLeftScroll = Math.max(0, Math.min(browserLeftScroll, browserLeftMaxScroll));
        drawScrollbar(g, brLeftX + brLeftW - 6, vy, vh, browserLeftScroll, browserLeftMaxScroll, vh);
    }

    private static int drawBrowserTypeRow(GuiGraphics g, Font font, FeatureKind k, int count, boolean isFav,
                                          boolean ru, int x, int y, int w, int vy, int vh, int mx, int my) {
        int rh = 20;
        if (y + rh >= vy && y <= vy + vh) {
            boolean sel = browserFilterKind == k;
            boolean hot = mx >= x && mx < x + w && my >= y && my < y + rh;
            NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, rh, 4.0f, sel ? ROW_SEL : (hot ? ROW_HOT : ROW_BG));
            if (sel) g.fill(x, y + 2, x + 2, y + rh - 2, k.color);

            // Звезда избранного слева
            int starX = x + 3;
            boolean starHot = mx >= starX && mx < starX + 14 && my >= y + 2 && my < y + rh - 2;
            g.drawString(font, isFav ? "★" : "☆", starX + 2, y + 6,
                    isFav ? GOLD : (starHot ? GOLD : MUTED), false);
            browserHits.add(new HitRect(starX, y + 1, 14, rh - 2, "br:fav_type:" + k.key,
                    tr("В избранное клиента (всегда сверху)", "Toggle client favorite (pinned on top)")));

            // Цветной бейдж типа
            drawKindBadge(g, font, k, x + 19, y + 3);

            // Кнопка [+] создания нового экземпляра справа
            int plusX = x + w - 18;
            boolean plusHot = mx >= plusX && mx < plusX + 16 && my >= y + 2 && my < y + rh - 2;
            NanoVgEngine.nvgFillRoundedSolid(g, plusX, y + 2, 16, rh - 4, 3.0f, plusHot ? 0xFF23523D : 0xFF182433);
            g.drawString(font, "+", plusX + 5, y + 6, GREEN, false);
            browserHits.add(new HitRect(plusX, y + 2, 16, rh - 4, "br:create:" + k.key,
                    tr("Создать: ", "Create: ") + k.label(ru)));

            // Название + счётчик
            String cntStr = count > 0 ? " (" + count + ")" : "";
            int labelMaxW = Math.max(24, plusX - (x + 51) - 4);
            g.drawString(font, trimWidth(font, k.label(ru) + cntStr, labelMaxW),
                    x + 51, y + 6, sel ? GOLD : (isFav ? 0xFFFCE7B2 : TEXT), false);
            browserHits.add(new HitRect(x + 18, y, Math.max(10, plusX - (x + 18)), rh, "br:filter:" + k.key,
                    tr("Фильтр по типу: ", "Filter by type: ") + k.label(ru)));
        }
        return y + rh + 3;
    }

    private static void renderBrowserRightFeatures(GuiGraphics g, Font font, boolean ru, boolean byCat,
                                                   Set<String> favs, int mx, int my) {
        String hdr = browserFilterKind == null
                ? tr("В текущем скрипте (" + features.size() + ")", "In Current Script (" + features.size() + ")")
                : (browserFilterKind.label(ru) + " " + tr("в скрипте", "in script"));
        g.drawString(font, trimWidth(font, hdr, brRightW - 16), brRightX + 8, brRightY + 6, MUTED, false);
        g.fill(brRightX + 6, brRightY + 18, brRightX + brRightW - 6, brRightY + 19, EDGE);

        int vx = brRightX + 4;
        int vy = brRightY + 22;
        int vw = brRightW - 12;
        int vh = Math.max(20, brRightH - 26);

        List<List<FeatureEntry>> parts = partitionEntries(features, byCat, favs, browserFilterKind, browserSearchField.value());
        List<FeatureEntry> favEntries = parts.get(0);
        List<FeatureEntry> otherEntries = parts.get(1);

        g.enableScissor(vx, vy, vx + vw, vy + vh);
        int cy = vy - browserRightScroll;

        if (favEntries.isEmpty() && otherEntries.isEmpty()) {
            String emptyMsg = features.isEmpty()
                    ? tr("В скрипте пока нет фич.", "No features in this script yet.")
                    : tr("Ничего не найдено по фильтру.", "No features match this filter.");
            g.drawString(font, emptyMsg, vx + 8, cy + 12, MUTED, false);
            String hint = tr("Нажмите [+] слева, чтобы создать новую фичу.",
                    "Click [+] on the left to create a new feature.");
            g.drawString(font, trimWidth(font, hint, vw - 14), vx + 8, cy + 28, ACCENT, false);
            cy += 48;
        } else {
            // 1. ОТДЕЛЬНАЯ СЕКЦИЯ «★ ИЗБРАННОЕ» ВЫШЕ ВСЕХ ФИЧ СКРИПТА!
            if (!favEntries.isEmpty()) {
                if (cy + 14 >= vy && cy <= vy + vh) {
                    g.drawString(font, tr("★ ИЗБРАННОЕ", "★ FAVORITES"), vx + 4, cy + 2, GOLD, false);
                    g.fill(vx + 4, cy + 12, vx + vw - 2, cy + 13, 0x55F0B85B);
                }
                cy += 15;
                for (FeatureEntry fe : favEntries) {
                    cy = drawBrowserFeatureRow(g, font, fe, true, vx, cy, vw, vy, vh, mx, my);
                }
                cy += 5;
            }

            // 2. Остальные фичи скрипта (по алфавиту или по категориям)
            FeatureCategory lastCat = null;
            for (FeatureEntry fe : otherEntries) {
                if (byCat && fe.kind.category != lastCat) {
                    lastCat = fe.kind.category;
                    if (cy + 14 >= vy && cy <= vy + vh) {
                        g.drawString(font, lastCat.label(ru).toUpperCase(Locale.ROOT), vx + 4, cy + 2, lastCat.color, false);
                        g.fill(vx + 4, cy + 12, vx + vw - 2, cy + 13, (lastCat.color & 0x00FFFFFF) | 0x44000000);
                    }
                    cy += 15;
                }
                cy = drawBrowserFeatureRow(g, font, fe, false, vx, cy, vw, vy, vh, mx, my);
            }
        }

        g.disableScissor();
        int totalH = (cy + browserRightScroll) - vy + 8;
        browserRightMaxScroll = Math.max(0, totalH - vh);
        browserRightScroll = Math.max(0, Math.min(browserRightScroll, browserRightMaxScroll));
        drawScrollbar(g, brRightX + brRightW - 6, vy, vh, browserRightScroll, browserRightMaxScroll, vh);
    }

    private static int drawBrowserFeatureRow(GuiGraphics g, Font font, FeatureEntry fe, boolean isFav,
                                             int x, int y, int w, int vy, int vh, int mx, int my) {
        int rh = 28;
        if (y + rh >= vy && y <= vy + vh) {
            int realIdx = features.indexOf(fe);
            boolean active = realIdx == activeFeatureIdx;
            boolean hot = mx >= x && mx < x + w && my >= y && my < y + rh;
            NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, rh, 5.0f, active ? ROW_SEL : (hot ? ROW_HOT : ROW_BG));
            if (active) {
                NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, rh, 5.0f, 1.0f, GOLD, GOLD);
            } else if (hot) {
                NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, rh, 5.0f, 1.0f, fe.kind.color, fe.kind.color);
            }

            // Звезда избранного
            int starX = x + 4;
            boolean starHot = mx >= starX && mx < starX + 14 && my >= y + 4 && my < y + rh - 4;
            g.drawString(font, isFav ? "★" : "☆", starX + 2, y + 10,
                    isFav ? GOLD : (starHot ? GOLD : MUTED), false);
            browserHits.add(new HitRect(starX, y + 2, 14, rh - 4, "br:fav_item:" + realIdx,
                    tr("Закрепить фичу в избранном", "Pin feature in favorites")));

            // Бейдж типа
            drawKindBadge(g, font, fe.kind, x + 20, y + 7);

            // Имя + подзаголовок (контекст / строка / параметры)
            int tx = x + 52;
            int maxW = Math.max(40, w - 58);
            g.drawString(font, trimWidth(font, fe.displayName(), maxW), tx, y + 4,
                    active ? GOLD : TEXT, false);
            g.drawString(font, trimWidth(font, fe.subtitle(), maxW), tx, y + 15, MUTED, false);

            browserHits.add(new HitRect(x + 19, y, Math.max(10, w - 19), rh, "br:pick:" + realIdx, null));
        }
        return y + rh + 3;
    }

    // =========================================================================
    // 8. ОБРАБОТКА ВВОДА (МЫШЬ, КОЛЕСО, КЛАВИАТУРА)
    // =========================================================================

    public static boolean mouseClicked(Font font, ScriptDocument doc, int mx, int my, int button) {
        ensureSynced(doc, false);

        if (browserOpen) {
            if (mx < brX || mx >= brX + brW || my < brY || my >= brY + brH) {
                browserOpen = false;
                browserSearchFocused = false;
                return true;
            }
            // Проверяем клики в обратном порядке (чтобы приоритетные кнопки вроде ★ и [+] срабатывали раньше строки!)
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
                if ("br:close".equals(id)) {
                    browserOpen = false;
                    return true;
                }
                if ("br:clear_search".equals(id)) {
                    browserSearchField.setValue("");
                    browserRightScroll = 0;
                    return true;
                }
                if ("br:sort_az".equals(id)) {
                    ClientUiSettings.setEditorSortByCategory(false);
                    browserLeftScroll = 0;
                    browserRightScroll = 0;
                    return true;
                }
                if ("br:sort_cat".equals(id)) {
                    ClientUiSettings.setEditorSortByCategory(true);
                    browserLeftScroll = 0;
                    browserRightScroll = 0;
                    return true;
                }
                if ("br:filter_all".equals(id)) {
                    browserFilterKind = null;
                    browserRightScroll = 0;
                    return true;
                }
                if (id.startsWith("br:filter:")) {
                    FeatureKind k = findKind(id.substring("br:filter:".length()));
                    browserFilterKind = (browserFilterKind == k) ? null : k;
                    browserRightScroll = 0;
                    return true;
                }
                if (id.startsWith("br:fav_type:")) {
                    FeatureKind k = findKind(id.substring("br:fav_type:".length()));
                    if (k != null) ClientUiSettings.toggleEditorFavorite(k.typeFavKey());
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

        // Текстовые поля инспектора свойств
        for (int i = nonUiFieldHits.size() - 1; i >= 0; i--) {
            HitRect h = nonUiFieldHits.get(i);
            if (h.contains(mx, my)) {
                if (cur == null) return true;
                if (!h.id.equals(focusedPropKey)) {
                    commitFocusedProp(false);
                    focusedPropKey = h.id;
                    propUndoPushed = false;
                    propField.setValue(cur.props.getOrDefault(h.id, ""));
                }
                propField.mouseClicked(font, mx, my, button);
                return true;
            }
        }
        commitFocusedProp(false);

        // Кнопки панели и инспектора
        for (int i = nonUiHits.size() - 1; i >= 0; i--) {
            HitRect h = nonUiHits.get(i);
            if (!h.contains(mx, my)) continue;
            String id = h.id;
            switch (id) {
                case "nav:prev" -> { cycleFeature(doc, -1); return true; }
                case "nav:next" -> { cycleFeature(doc, 1); return true; }
                case "nav:browser" -> { toggleFeatureBrowser(); return true; }
                case "act:fav_cur" -> {
                    if (cur != null) ClientUiSettings.toggleEditorFavorite(cur.favKey());
                    return true;
                }
                case "act:apply" -> { applyNonUiToDocument(doc, true); return true; }
                case "act:dup" -> { duplicateActiveNonUi(doc); return true; }
                case "act:delete" -> { deleteActiveNonUi(doc); return true; }
                case "act:copy" -> {
                    if (cur != null) {
                        String code = String.join("\n", serializeFeature(cur));
                        Minecraft.getInstance().keyboardHandler.setClipboard(code);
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
                default -> {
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
                    if (id.startsWith("prop_cycle:") && cur != null) {
                        String key = id.substring("prop_cycle:".length());
                        PropSpec sp = findPropSpec(cur.kind, key);
                        if (sp != null && sp.options != null && sp.options.length > 0) {
                            pushNonUiUndo(cur);
                            String val = cur.props.getOrDefault(key, sp.defaultVal);
                            int curIdx = 0;
                            for (int oi = 0; oi < sp.options.length; oi++) {
                                if (sp.options[oi].equalsIgnoreCase(val)) {
                                    curIdx = oi;
                                    break;
                                }
                            }
                            cur.props.put(key, sp.options[(curIdx + 1) % sp.options.length]);
                            nonUiDirty = true;
                        }
                        return true;
                    }
                }
            }
        }
        return mx >= lastAreaX && mx < lastAreaX + lastAreaW && my >= lastAreaY && my < lastAreaY + lastAreaH;
    }

    public static boolean mouseDragged(Font font, int mx, int my, int button) {
        if (browserOpen) {
            if (browserSearchFocused) return browserSearchField.mouseDragged(font, mx);
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.mouseDragged(font, mx, my, button);
        }
        if (focusedPropKey != null) {
            return propField.mouseDragged(font, mx);
        }
        return false;
    }

    public static boolean mouseReleased(ScriptDocument doc) {
        if (browserOpen) {
            browserSearchField.mouseReleased();
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.mouseReleased(doc);
        }
        propField.mouseReleased();
        return false;
    }

    public static boolean mouseScrolled(int mx, int my, double delta) {
        if (browserOpen) {
            int step = (int) (-delta * 24);
            if (mx >= brLeftX && mx < brLeftX + brLeftW && my >= brLeftY && my < brLeftY + brLeftH) {
                browserLeftScroll = Math.max(0, Math.min(browserLeftMaxScroll, browserLeftScroll + step));
            } else if (mx >= brRightX && mx < brRightX + brRightW && my >= brRightY && my < brRightY + brRightH) {
                browserRightScroll = Math.max(0, Math.min(browserRightMaxScroll, browserRightScroll + step));
            }
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.mouseScrolled(mx, my, delta);
        }
        if (mx >= propPanelX && mx < propPanelX + propPanelW && my >= propPanelY && my < propPanelY + propPanelH) {
            propScroll = Math.max(0, Math.min(propMaxScroll, propScroll + (int) (-delta * 26)));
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
                if (handled) browserRightScroll = 0;
                return true;
            }
            return true;
        }
        FeatureEntry cur = activeFeature();
        if (cur != null && cur.kind.uiBacked) {
            return StudioGuiEditor.keyPressed(doc, key);
        }
        if (focusedPropKey != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                commitFocusedProp(key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER);
                return true;
            }
            if (propField.keyPressed(key)) {
                applyLivePropField();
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
                if (handled) browserRightScroll = 0;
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
                applyLivePropField();
                return true;
            }
            return true;
        }
        return false;
    }

    private static void applyLivePropField() {
        FeatureEntry cur = activeFeature();
        if (cur == null || focusedPropKey == null) return;
        if (!propUndoPushed) {
            pushNonUiUndo(cur);
            propUndoPushed = true;
        }
        String val = propField.value();
        cur.props.put(focusedPropKey, val);
        if ("id".equals(focusedPropKey)) {
            cur.id = val.trim();
        }
        nonUiDirty = true;
    }

    private static void commitFocusedProp(boolean keepDirty) {
        if (focusedPropKey != null) {
            FeatureEntry cur = activeFeature();
            if (cur != null) {
                String next = propField.value();
                String prev = cur.props.getOrDefault(focusedPropKey, "");
                if (!next.equals(prev)) {
                    if (!propUndoPushed) pushNonUiUndo(cur);
                    cur.props.put(focusedPropKey, next);
                    if ("id".equals(focusedPropKey)) cur.id = next.trim();
                    nonUiDirty = true;
                }
            }
            focusedPropKey = null;
            propUndoPushed = false;
        }
    }

    private static void pushNonUiUndo(FeatureEntry fe) {
        if (fe == null) return;
        nonUiUndo.addLast(new LinkedHashMap<>(fe.props));
        if (nonUiUndo.size() > 40) nonUiUndo.removeFirst();
        nonUiRedo.clear();
    }

    // =========================================================================
    // 9. ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ UI И ПАРСИНГА
    // =========================================================================

    private static int addBtn(GuiGraphics g, Font font, List<HitRect> hits, int mx, int my,
                              int x, int y, int w, int h, String label, String id, String tip,
                              boolean active, int accent) {
        boolean hot = mx >= x && mx < x + w && my >= y && my < y + h;
        int effAccent = accent != 0 ? accent : ACCENT;
        int bg = active ? ((effAccent & 0x00FFFFFF) | 0x44000000) : (hot ? ROW_HOT : ROW_BG);
        int brd = active ? effAccent : (hot ? EDGE_HOT : EDGE);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, h, 4.0f, bg);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 4.0f, 1.0f, brd, brd);
        int textCol = active ? (accent == GREEN ? GREEN : (accent == GOLD ? GOLD : TEXT)) : (hot ? TEXT : 0xFFD4DDF0);
        if (accent == RED && !active) textCol = hot ? 0xFFFF8A8E : RED;
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, textCol, false);
        hits.add(new HitRect(x, y, w, h, id, tip));
        if (hot && tip != null && !tip.isEmpty()) {
            hoverTip = tip;
            hoverTipX = mx + 8;
            hoverTipY = my - 4;
        }
        return x + w;
    }

    private static void drawKindBadge(GuiGraphics g, Font font, FeatureKind k, int x, int y) {
        int bw = 28;
        int bh = 13;
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, bw, bh, 3.0f, (k.color & 0x00FFFFFF) | 0x33000000);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, bw, bh, 3.0f, 0.9f, k.color, k.color);
        g.drawString(font, k.badge, x + (bw - font.width(k.badge)) / 2, y + 3, k.color, false);
    }

    private static void drawStatBar(GuiGraphics g, Font font, int x, int y, int w, String label, float ratio, int color) {
        g.drawString(font, label, x, y, TEXT, false);
        int barY = y + 9;
        NanoVgEngine.nvgFillRoundedSolid(g, x, barY, w, 4, 2.0f, 0xFF1A2233);
        int fillW = Math.max(2, Math.round(w * Math.max(0f, Math.min(1f, ratio))));
        NanoVgEngine.nvgFillRoundedSolid(g, x, barY, fillW, 4, 2.0f, color);
    }

    private static void drawTagStrip(GuiGraphics g, Font font, int x, int y, int w, List<String> tags, int col) {
        int cx = x;
        for (String tag : tags) {
            if (tag == null || tag.isBlank()) continue;
            String t = tag.length() > 26 ? tag.substring(0, 25) + "…" : tag;
            int tw = font.width(t) + 8;
            if (cx + tw > x + w) break;
            NanoVgEngine.nvgFillRoundedSolid(g, cx, y, tw, 13, 3.0f, (col & 0x00FFFFFF) | 0x22000000);
            NanoVgEngine.nvgStrokeRoundedRect(g, cx, y, tw, 13, 3.0f, 0.8f, (col & 0x00FFFFFF) | 0x88000000, (col & 0x00FFFFFF) | 0x88000000);
            g.drawString(font, t, cx + 4, y + 3, 0xFFD4DDF0, false);
            cx += tw + 4;
        }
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
            case ENTITY -> ENTITY_PROPS;
            case BLOCK -> BLOCK_PROPS;
            case ITEM -> ITEM_PROPS;
            default -> List.of();
        };
    }

    private static PropSpec findPropSpec(FeatureKind kind, String key) {
        for (PropSpec sp : propSpecsFor(kind)) {
            if (sp.key.equals(key)) return sp;
        }
        return null;
    }

    private static Set<String> knownPropKeys(FeatureKind kind) {
        Set<String> out = new LinkedHashSet<>();
        for (PropSpec sp : propSpecsFor(kind)) out.add(sp.key);
        return out;
    }

    private static void initDefaults(FeatureEntry fe) {
        for (PropSpec sp : propSpecsFor(fe.kind)) {
            if (sp.defaultVal != null && !sp.defaultVal.isEmpty()) {
                fe.props.put(sp.key, sp.defaultVal);
            }
        }
    }

    private static FeatureKind findKind(String key) {
        for (FeatureKind k : FeatureKind.values()) {
            if (k.key.equalsIgnoreCase(key)) return k;
        }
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
        String ell = "…";
        int ew = font.width(ell);
        int end = s.length();
        while (end > 0 && font.width(s.substring(0, end)) + ew > maxW) end--;
        return end <= 0 ? ell : s.substring(0, end) + ell;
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
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
            } else if (c == '#' && !inQuotes) {
                // Не обрезаем HEX-цвет (#RRGGBB / #AARRGGBB)
                boolean hexColor = i + 6 < s.length() && s.substring(i + 1, Math.min(s.length(), i + 7)).matches("[0-9A-Fa-f]{6}");
                if (!hexColor) {
                    return s.substring(0, i).stripTrailing();
                }
            }
        }
        return s;
    }

    private static String unquote(String s) {
        if (s == null) return "";
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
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
        try {
            return (int) Math.round(Double.parseDouble(raw.strip()));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float parseFloatSafe(String raw, float def) {
        if (raw == null || raw.isBlank()) return def;
        try {
            return Float.parseFloat(raw.strip());
        } catch (NumberFormatException e) {
            return def;
        }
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
