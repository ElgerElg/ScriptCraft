package com.scriptcraft.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Умное контекстное автодополнение для .sc скриптов в редакторе Студии.
 * Поддерживает:
 * - все события (включая поиск по смыслу и алиасам, например "on player" -> все события игрока),
 * - все эффекты, условия и выражения (включая поводки leash, анимации, камеру, GUI, NBT, LuckPerms),
 * - контекст внутри open screen / update screen / create hud / define item / define block,
 * - живые переменные {...} и пользовательские функции Name(...) из текущего открытого скрипта,
 * - умную постановку курсора ($0) внутрь кавычек/скобок/аргументов и ненавязчивый режим (не мешает Enter/комментариям/тексту).
 */
@OnlyIn(Dist.CLIENT)
public final class StudioAutocomplete {
    public static final int COL_EVENT = 0xFFF59E0B;
    public static final int COL_EFFECT = 0xFF38BDF8;
    public static final int COL_EXPR = 0xFFC084FC;
    public static final int COL_COND = 0xFF4ADE80;
    public static final int COL_FLOW = 0xFF34D399;
    public static final int COL_GUI = 0xFFF472B6;
    public static final int COL_DEF = 0xFFFB923C;
    public static final int COL_VAR = 0xFFFACC15;
    public static final int COL_FUNC = 0xFF60A5FA;

    private static final Pattern VAR_SCAN = Pattern.compile("\\{([^{}\\s]{1,64})}");
    private static final Pattern FUNC_SCAN = Pattern.compile("^\\s*function\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^)]*)\\)\\s*:");

    public record Item(String label, String insertText, int caretOffset, String tag, int tagColor, String hint) {
        @Override
        public String toString() {
            return label;
        }
    }

    public record Match(int replaceFrom, List<Item> items) {
    }

    private record Spec(String template, String labelOverride, String tag, int tagColor, String hint, String searchTokens) {
        Item toItem() {
            int marker = template.indexOf("$0");
            String clean = marker >= 0 ? template.replace("$0", "") : template;
            int caret = marker >= 0 ? marker : clean.length();
            String lbl = labelOverride != null ? labelOverride : template.replace("$0", "");
            return new Item(lbl, clean, caret, tag, tagColor, hint);
        }
    }

    private enum BlockKind {
        NONE, CODE, SCREEN, LIST, HUD, DEFINE_ITEM, DEFINE_BLOCK, DEFINE_ENTITY,
        DEFINE_ATTRIBUTE, DEFINE_KEYBIND, DEFINE_REGION, DEFINE_PARTICLE, DEFINE_LOOT,
        DEFINE_PATROL, DEFINE_AI
    }

    private static final List<Spec> EVENTS = new ArrayList<>();
    private static final List<Spec> TOP_STRUCTURES = new ArrayList<>();
    private static final List<Spec> FLOW = new ArrayList<>();
    private static final List<Spec> EFFECTS = new ArrayList<>();
    private static final List<Spec> CONDITIONS = new ArrayList<>();
    private static final List<Spec> EXPRESSIONS = new ArrayList<>();
    private static final List<Spec> PLACEHOLDERS = new ArrayList<>();
    private static final List<Spec> GUI_ELEMENTS = new ArrayList<>();
    private static final List<Spec> GUI_LIST_ROWS = new ArrayList<>();
    private static final List<Spec> GUI_MODIFIERS = new ArrayList<>();
    private static final List<Spec> DEFINE_PROPS = new ArrayList<>();
    private static final List<Spec> ATTRIBUTE_PROPS = new ArrayList<>();
    private static final List<Spec> KEYBIND_PROPS = new ArrayList<>();
    private static final List<Spec> REGION_PROPS = new ArrayList<>();
    private static final List<Spec> PARTICLE_PROPS = new ArrayList<>();
    private static final List<Spec> LOOT_PROPS = new ArrayList<>();
    private static final List<Spec> PATROL_PROPS = new ArrayList<>();
    private static final List<Spec> AI_PROPS = new ArrayList<>();
    private static final List<Spec> ATTACH_PROP_MODS = new ArrayList<>();
    private static final List<Spec> WORLD_SCREEN_MODS = new ArrayList<>();
    private static final List<Spec> BLOCK_ANIM_MODS = new ArrayList<>();
    private static final List<Spec> VFX_MODS = new ArrayList<>();

    static {
        // ==================== СОБЫТИЯ (on ...:) ====================
        ev("on join:", "%player%", "on player join login вход");
        ev("on first join:", "%player%", "on player first join firstjoin первый вход");
        ev("on quit:", "%player%", "on player quit leave disconnect выход");
        ev("on death:", "cancel, %attacker%, %cause%", "on player death die смерть");
        ev("on respawn:", "%player%", "on player respawn возрождение");
        ev("on chat:", "cancel, %message%", "on player chat message чат");
        ev("on command:", "cancel, %command%, %args%", "on player command cmd команда");
        ev("on tab complete of /$0:", "on tab complete of /<команда>:", "%position%, arg-1, set tab completions", "on tab complete completion command таб автодополнение команды");
        ev("on tab complete:", "глобальный tab complete", "%command%, %position%, arg-1", "on tab complete completion таб");
        ev("on damage:", "cancel, set damage, %damage%, %victim%, %attacker%, %cause%", "on entity player damage hurt урон удар");
        ev("on player damage:", "только урон по игрокам", "cancel, set damage, %damage%, %attacker%, %cause%", "on player damage hurt урон игрока");
        ev("on damage of $0:", "on damage of <player|mob|entity_id>:", "cancel, set damage, %damage%, %victim%, %attacker%", "on damage hurt of entity mob boss урон по мобу сущности");
        ev("on damage by player:", "урон, нанесённый игроком по любой сущности", "cancel, set damage, %damage%, %victim%, %victim_type%", "on damage by player hit attack удар игрока по мобу");
        ev("on attack:", "cancel, %victim%, %attacker%", "on player attack hit удар атака");
        ev("on kill:", "%victim%, %attacker%, %cause%", "on player kill entity death убийство");
        ev("on move:", "cancel, %x%, %y%, %z%, %distance%", "on player move walk движение");
        ev("on turning around:", "cancel, %yaw%, %pitch%", "on player turn around look поворот камеры");
        ev("on move or turning around:", "cancel, %moved%, %turned%", "on player move turn");
        ev("on jump:", "cancel, %player%", "on player jump прыжок");
        ev("on sneak:", "%sneaking%", "on player sneak crouch shift присед");
        ev("on sprint:", "%sprinting%", "on player sprint run бег");
        ev("on walk:", "%walking%, %moving%", "on player walk walking move ходьба идти");
        ev("on break:", "cancel, %block%, %x%, %y%, %z%", "on player block break mine сломал блок");
        ev("on place:", "cancel, %block%, %x%, %y%, %z%", "on player block place поставил блок");
        ev("on right click:", "cancel, %block%, %item%, clicked entity", "on player right click block air entity пкм");
        ev("on right click block:", "cancel, %block%, %x%, %y%, %z%, %item%", "on right click block пкм блок");
        ev("on right click air:", "cancel, %item%, %x%, %y%, %z%", "on right click air пкм воздух");
        ev("on right click entity:", "cancel, clicked entity, clicked player", "on right click entity player пкм сущность");
        ev("on right click with \"$0\":", "on right click with \"<item>\":", "cancel, %item%, %block%", "on right click holding with item пкм предмет");
        ev("on right click on \"$0\":", "on right click on \"<block|entity>\":", "cancel, %block%, clicked entity", "on right click on block entity пкм по");
        ev("on left click:", "cancel, %block%", "on player left click block лкм");
        ev("on drop:", "cancel, %item%", "on player item drop выбросил");
        ev("on pickup:", "cancel, %item%", "on player item pickup pick up подобрал");
        ev("on receive:", "cancel, %item%, %amount%", "on player item receive инвентарь получил");
        ev("on consume:", "cancel, %item%", "on player item consume eat drink еда зелье");
        ev("on start using \"$0\":", "on start using [\"<item>\"]:", "cancel, %item%, %max_duration%", "on start using hold start item use пкм зажатие начало");
        ev("on using \"$0\":", "on using [\"<item>\"]:", "cancel, %item%, %use_ticks%, %remaining_ticks%", "on using hold tick holding item зажатие пкм удержание");
        ev("on stop using \"$0\":", "on stop using [\"<item>\"]:", "cancel, %item%, %use_ticks%", "on stop release using hold stop отпустил пкм");
        ev("on craft:", "%item%, %amount%", "on player item craft крафт");
        ev("on fish:", "cancel, %item%", "on player fish fishing рыбалка");
        ev("on item break:", "%item%", "on player item tool break поломка");
        ev("on shoot:", "cancel, %projectile%", "on player bow shoot выстрел");
        ev("on projectile hit:", "%projectile%, %victim%, %block%", "on projectile hit impact попадание снаряда");
        ev("on leash break:", "%victim%, %holder%", "on player entity leash break snap unleash обрыв поводка");
        ev("on npc click:", "%npc%, %npc_name%", "on npc click interact right click рп нпс клик");
        ev("on npc click \"$0\":", "on npc click \"<id>\":", "%npc%, %npc_name%", "on npc click id нпс");
        ev("on npc attack \"$0\":", "on npc attack \"<id>\":", "cancel, %npc%", "on npc attack hit удар нпс");
        ev("on world change:", "%world%, %from%", "on player world dimension change смена мира");
        ev("on gamemode change:", "cancel, %gamemode%, %from%", "on player gamemode game mode change режим");
        ev("on key $0:", "on key <клавиша>:", "%key%, %screen%", "on player key press клавиша");
        ev("on key $0 in screen \"\":", "on key <клавиша> in screen \"...\":", "горячая клавиша GUI", "on player key in screen gui");
        ev("on key release $0:", "on key release <клавиша>:", "%key%", "on player key release отпустил");
        ev("on key hold $0:", "on key hold <клавиша>:", "%key%", "on player key hold удержание");
        ev("on keybind \"$0\":", "on keybind \"<id>\":", "%keybind%, %key%, %key_short%, %key_code%, %screen%", "on keybind press custom controls управление клавиша мышь");
        ev("on keybind release \"$0\":", "on keybind release \"<id>\":", "%keybind%, %key%, %key_short%, %key_code%", "on keybind release custom controls отпустил");
        ev("on keybind hold \"$0\":", "on keybind hold \"<id>\":", "%keybind%, %key%, %key_short%, %key_code%", "on keybind hold custom controls удержание");
        ev("on open $0:", "on open <pause|chat|inventory|death|tab|chest|stats|...>:", "cancel, %menu%", "on player open menu inventory chat pause esc tab death stats social sleep");
        ev("on open pause:", "on open pause: (замена ESC меню)", "cancel, %menu%", "on open pause esc menu escape пауза");
        ev("on open chat:", "on open chat: (замена ванильного чата)", "cancel, %menu%", "on open chat menu чат");
        ev("on open inventory:", "on open inventory: (замена инвентаря E)", "cancel, %menu%", "on open inventory creative_inventory инвентарь");
        ev("on open death:", "on open death: (замена экрана смерти)", "cancel, %menu%", "on open death died respawn экран смерти");
        ev("on open stats:", "on open stats: (замена статистики)", "cancel, %menu%", "on open stats statistics статистика");
        ev("on open social:", "on open social: (замена экрана игроков P)", "cancel, %menu%", "on open social interactions игроки");
        ev("on open sleep:", "on open sleep: (замена экрана сна)", "cancel, %menu%", "on open sleep bed кровать сон");
        ev("on open tab:", "on open tab: (замена TAB-листа)", "cancel, %menu%", "on open tab player_list таб список игроков");
        ev("on close $0:", "on close <inventory|pause|options|chest|tab|any>:", "%menu%", "on close menu inventory pause options chest crafting furnace anvil tab закрытие меню");
        ev("on close inventory:", "on close inventory: (закрыл инвентарь)", "%menu%", "on close inventory инвентарь закрыл");
        ev("on close pause:", "on close pause: (закрыл ESC паузу)", "%menu%", "on close pause esc пауза закрыл");
        ev("on close tab:", "on close tab: (отпустил TAB)", "%menu%", "on close tab player_list таб");
        ev("on open options:", "on open options: (открытие Настроек)", "cancel, %menu%", "on open options settings controls video sound language resource_packs настройки");
        ev("on open chest:", "on open chest: (открытие сундука)", "cancel, %menu%", "on open chest container crafting furnace anvil enchanting сундук");
        ev("on ai spot target:", "event-entity, %entity%, %target%, %ai%, %state%", "on ai npc mob spot target see alert заметил цель ии");
        ev("on ai spot target of \"$0\":", "on ai spot target of \"<ai_id>\":", "event-entity, %target%, %ai%", "on ai npc mob spot target of фильтр");
        ev("on ai lose target:", "event-entity, %entity%, %target%, %ai%, %state%", "on ai npc mob lose lost target потерял цель ии");
        ev("on ai reach waypoint:", "event-entity, %patrol%, %waypoint%, %x%, %y%, %z%", "on ai npc mob reach waypoint point patrol точка патруля ии");
        ev("on ai state change:", "event-entity, %ai%, %state%, %old_state%", "on ai npc mob state change смена состояния ии");
        ev("on ai hear sound:", "event-entity, %ai%, %x%, %y%, %z%, %radius%", "on ai npc mob hear sound noise услышал звук шум ии");
        ev("on screen open:", "%screen%", "on player screen gui open открытие экрана");
        ev("on screen close:", "%screen%", "on player screen gui close закрытие экрана");
        ev("on screen close \"$0\":", "on screen close \"...\":", "%screen%", "on player screen gui close");
        ev("on gui change:", "%element%, %value%, %screen%", "on player gui screen input slider toggle change");
        ev("on input \"$0\":", "on input \"<id>\":", "%value%", "on gui screen input текстовое поле");
        ev("on slider \"$0\":", "on slider \"<id>\":", "%value%", "on gui screen slider ползунок");
        ev("on toggle \"$0\":", "on toggle \"<id>\":", "%value%", "on gui screen toggle переключатель");
        ev("on gui drag start:", "cancel, %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%", "on gui screen drag start начало перетаскивания");
        ev("on gui drag start \"$0\":", "on gui drag start \"<group_or_id>\":", "cancel, %group%, %element%, %x%, %y%", "on gui screen drag start фильтр");
        ev("on gui drag:", "cancel, %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%", "on gui screen drag перетаскивание");
        ev("on gui drag \"$0\":", "on gui drag \"<group_or_id>\":", "cancel, %group%, %element%, %x%, %y%, %dx%, %dy%", "on gui screen drag фильтр");
        ev("on gui drag end:", "cancel, %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%, %offset_x%, %offset_y%", "on gui screen drag end drop завершение перетаскивания");
        ev("on gui drag end \"$0\":", "on gui drag end \"<group_or_id>\":", "cancel, %group%, %element%, %x%, %y%, %dx%, %dy%, %offset_x%, %offset_y%", "on gui screen drag end drop фильтр");
        ev("on world screen click:", "%screen%, %element%, %button%", "on world 3d screen click interact мировой 3д экран клик");
        ev("on world screen click \"$0\":", "on world screen click \"<id>\":", "%screen%, %element%, %button%", "on world 3d screen click мировой экран");
        ev("on steer:", "%forward%, %sideways%, %jump%, %vehicle%", "on steer vehicle drive player вождение машина транспорт руль wasd");
        ev("on steer \"$0\":", "on steer \"<vehicle_id>\":", "%forward%, %sideways%, %jump%, %vehicle%", "on steer vehicle drive транспорт машина");
        ev("on mount:", "cancel, %vehicle%, %vehicle_uuid%", "on mount ride enter vehicle сел посадка транспорт");
        ev("on mount \"$0\":", "on mount \"<vehicle_id>\":", "cancel, %vehicle%, %vehicle_uuid%", "on mount ride vehicle сел в машину");
        ev("on dismount:", "cancel, %vehicle%, %vehicle_uuid%", "on dismount exit leave vehicle слез высадка транспорт");
        ev("on dismount \"$0\":", "on dismount \"<vehicle_id>\":", "cancel, %vehicle%, %vehicle_uuid%", "on dismount leave vehicle выход из машины");
        ev("on load:", "старт скрипта", "on script load загрузка");
        ev("on unload:", "выгрузка скрипта", "on script unload выгрузка");
        ev("on server start:", "сервер полностью запущен (1 раз)", "on server start load ready старт сервера");
        ev("on server stop:", "остановка сервера (до сохранения)", "on server stop shutdown stopping остановка сервера");
        ev("on player animation start:", "%animation%, %duration%, %speed%, %loop%", "on player animation anim start playeranimator старт анимации игрока");
        ev("on player animation start of \"$0\":", "on player animation start of \"<id>\":", "%animation%, %duration%, %speed%", "on player animation start of фильтр");
        ev("on player animation tick:", "%animation%, %tick%, %elapsed%, %remaining%, %progress%, %percent%, %duration%", "on player animation anim tick playing progress playeranimator идёт анимация игрока");
        ev("on player animation tick of \"$0\":", "on player animation tick of \"<id>\":", "%animation%, %tick%, %progress%, %percent%", "on player animation tick playing of фильтр");
        ev("on player animation finish:", "%animation%, %duration%, %next_animation%", "on player animation anim finish end playeranimator конец анимации игрока");
        ev("on player animation finish of \"$0\":", "on player animation finish of \"<id>\":", "%animation%, %next_animation%", "on player animation finish end of фильтр");
        ev("on geo entity animation start:", "event-entity, %animation%, %entity%, %entity_uuid%", "on geo entity mob animation anim start geckolib старт анимации моба");
        ev("on geo entity animation start of \"$0\":", "on geo entity animation start of \"<name>\":", "event-entity, %animation%", "on geo entity mob animation start of");
        ev("on geo entity animation tick:", "event-entity, %animation%, %tick%, %elapsed%, %progress%, %percent%", "on geo entity mob animation anim tick playing geckolib идёт анимация моба");
        ev("on geo entity animation tick of \"$0\":", "on geo entity animation tick of \"<name>\":", "event-entity, %animation%, %tick%, %progress%, %percent%", "on geo entity mob animation tick of");
        ev("on geo entity animation finish:", "event-entity, %animation%, %entity%, %entity_uuid%", "on geo entity mob animation anim finish end geckolib конец анимации моба");
        ev("on geo entity animation finish of \"$0\":", "on geo entity animation finish of \"<name>\":", "event-entity, %animation%", "on geo entity mob animation finish end of");
        ev("on geo block animation start:", "event-block, %animation%, %block%, %x%, %y%, %z%", "on geo block animation anim start geckolib старт анимации блока");
        ev("on geo block animation start of \"$0\":", "on geo block animation start of \"<name>\":", "event-block, %animation%", "on geo block animation start of");
        ev("on geo block animation tick:", "event-block, %animation%, %tick%, %elapsed%, %progress%, %percent%, %block%", "on geo block animation anim tick playing geckolib идёт анимация блока");
        ev("on geo block animation tick of \"$0\":", "on geo block animation tick of \"<name>\":", "event-block, %animation%, %tick%, %progress%, %percent%", "on geo block animation tick of");
        ev("on geo block animation finish:", "event-block, %animation%, %block%, %x%, %y%, %z%", "on geo block animation anim finish end geckolib конец анимации блока");
        ev("on geo block animation finish of \"$0\":", "on geo block animation finish of \"<name>\":", "event-block, %animation%", "on geo block animation finish end of");
        ev("on geo item animation start:", "player, %animation%, %item%, %hand%", "on geo item animation anim start geckolib старт анимации предмета");
        ev("on geo item animation start of \"$0\":", "on geo item animation start of \"<name>\":", "player, %animation%, %item%, %hand%", "on geo item animation start of");
        ev("on geo item animation tick:", "player, %animation%, %tick%, %elapsed%, %progress%, %percent%, %item%, %hand%", "on geo item animation anim tick playing geckolib идёт анимация предмета");
        ev("on geo item animation tick of \"$0\":", "on geo item animation tick of \"<name>\":", "player, %animation%, %tick%, %progress%, %percent%", "on geo item animation tick of");
        ev("on geo item animation finish:", "player, %animation%, %item%, %hand%", "on geo item animation anim finish end geckolib конец анимации предмета");
        ev("on geo item animation finish of \"$0\":", "on geo item animation finish of \"<name>\":", "player, %animation%, %item%, %hand%", "on geo item animation finish end of");
        ev("on geo prop animation start:", "player/event-entity, %prop%, %slot%, %model%, %animation%", "on geo prop animation anim start geckolib старт анимации пропа аттача");
        ev("on geo prop animation start of \"$0\":", "on geo prop animation start of \"<name|slot:name>\":", "player/event-entity, %prop%, %animation%", "on geo prop animation start of");
        ev("on geo prop animation tick:", "player/event-entity, %prop%, %slot%, %animation%, %tick%, %progress%, %percent%", "on geo prop animation anim tick playing geckolib идёт анимация пропа аттача");
        ev("on geo prop animation tick of \"$0\":", "on geo prop animation tick of \"<name|slot:name>\":", "player/event-entity, %prop%, %animation%, %tick%, %percent%", "on geo prop animation tick of");
        ev("on geo prop animation finish:", "player/event-entity, %prop%, %slot%, %model%, %animation%", "on geo prop animation anim finish end geckolib конец анимации пропа аттача");
        ev("on geo prop animation finish of \"$0\":", "on geo prop animation finish of \"<name|slot:name>\":", "player/event-entity, %prop%, %animation%", "on geo prop animation finish end of");
        ev("on resource download start:", "%percent%, %downloaded%, %remaining%, %total%, %file%", "on resource resources download start begin старт скачивание ресурсов");
        ev("on resource download:", "%percent%, %downloaded%, %remaining%, %total%, %file%, %downloaded_mb%, %total_mb%", "on resource resources download progress downloading скачивание ресурсов прогресс");
        ev("on resource download finish:", "%percent%, %downloaded%, %total%, %file%", "on resource resources download finish complete end конец скачивание ресурсов");
        ev("on resource reload start:", "%percent%, %reload_source%", "on resource resources pack reload start minecraft перезагрузка ресурсов старт");
        ev("on resource reload:", "%percent%, %reload_percent%, %reload_source%", "on resource resources pack reload progress minecraft перезагрузка ресурсов прогресс");
        ev("on resource reload finish:", "%percent%, %reload_source%", "on resource resources pack reload finish complete end minecraft перезагрузка ресурсов конец");
        ev("on enter region:", "%region%, %region_name%, event-region", "on enter zone region вход в регион зона");
        ev("on enter region \"$0\":", "on enter region \"<id>\":", "%region%, %region_name%, event-region", "on enter zone region id вход в регион");
        ev("on leave region:", "%region%, %region_name%, event-region", "on leave exit zone region выход из региона зона");
        ev("on leave region \"$0\":", "on leave region \"<id>\":", "%region%, %region_name%, event-region", "on leave exit zone region id выход из региона");
        ev("on look at:", "нулевой лаг (отправка только при смене цели): event-block, event-entity, event-location, %target%, %target_name%, %target_kind%, %target_id%, %distance%", "on look at aim target block player entity npc location взгляд прицел наведение");
        ev("on look at block \"$0\":", "on look at block [\"<id|wild>\"] [range <R>]:", "event-block, event-location, %target_block%, %parent_block%, %facing%, %distance%", "on look at block range взгляд на блок прицел");
        ev("on look at player:", "on look at player [\"<ник>\"] [range <R>]:", "event-entity, %target%, %target_name%, %target_hp%, %target_max_hp%, %distance%", "on look at player range взгляд на игрока прицел");
        ev("on look at entity \"$0\":", "on look at entity [\"<тип|id>\"] [range <R>]:", "event-entity, %target_name%, %target_type%, %target_hp%, %target_max_hp%, %distance%", "on look at entity mob range взгляд на моба сущность");
        ev("on look at npc \"$0\":", "on look at npc [\"<id>\"] [range <R>]:", "event-entity, %target_npc%, %target_name%, %distance%", "on look at npc range взгляд на нпс");
        ev("on look at location $0 64 0 radius 1.5 range 8:", "on look at location <X Y Z> [radius <r>] [range <R>]:", "event-location, %x%, %y%, %z%, %distance%", "on look at location point coords radius range взгляд на точку локацию");
        ev("on look away:", "срабатывает когда игрок отвёл прицел: %old_target%, %old_target_kind%, %old_target_id%", "on look away stop unlook отвёл взгляд");
        ev("on look away from $0:", "on look away [from block|player|entity|npc|location \"<id>\"]:", "%old_target%, %old_target_kind%, %old_target_id%", "on look away from отвёл взгляд от");

        // ==================== СТРУКТУРЫ ВЕРХНЕГО УРОВНЯ ====================
        TOP_STRUCTURES.add(new Spec("command /$0 [text]:", "command /<имя> [аргументы]:", "CMD", COL_FLOW, "команда чата", "command cmd команда"));
        TOP_STRUCTURES.add(new Spec("command /$0 <offline player>:", "command /<имя> <offline player>:", "CMD", COL_FLOW, "команда для оффлайн-игроков", "command offline player оффлайн игрок"));
        TOP_STRUCTURES.add(new Spec("every $0 seconds:", "every <N> seconds:", "TMR", COL_FLOW, "таймер (сек)", "every seconds timer периодически"));
        TOP_STRUCTURES.add(new Spec("every $0 ticks:", "every <N> ticks:", "TMR", COL_FLOW, "таймер (тики)", "every ticks timer тики"));
        TOP_STRUCTURES.add(new Spec("function $0(p: player):", "function Name(p: player):", "FUN", COL_FUNC, "объявление функции", "function def функция"));
        TOP_STRUCTURES.add(new Spec("define item $0:", "define item <ns:id>:", "DEF", COL_DEF, "кастомный предмет / 3D оружие", "define item custom geo предмет оружие"));
        TOP_STRUCTURES.add(new Spec("define armor $0:", "define armor <ns:id>:", "DEF", COL_DEF, "3D Geo-броня / одежда", "define armor helmet chestplate leggings boots броня одежда"));
        TOP_STRUCTURES.add(new Spec("define block $0:", "define block <ns:id>:", "DEF", COL_DEF, "кастомный / 3D блок", "define block custom geo блок мебель"));
        TOP_STRUCTURES.add(new Spec("define entity $0:", "define entity <ns:id>:", "DEF", COL_DEF, "3D моб / босс / турель / декор", "define entity mob boss turret geo моб босс турель"));
        TOP_STRUCTURES.add(new Spec("define tab $0:", "define tab <id>:", "DEF", COL_DEF, "своя вкладка креатива", "define tab creative_tab вкладка креатив"));
        TOP_STRUCTURES.add(new Spec("define skin $0:", "define skin <id>:", "DEF", COL_DEF, "пресет скина (файл/URL/ник, HD, прозрачность, слои, свечение)", "define skin hd slim steve alex translucent glow cape скин"));
        TOP_STRUCTURES.add(new Spec("define recipe $0:", "define recipe <id>:", "DEF", COL_DEF, "кастомный рецепт верстака/печи/камнереза (горячий /sc reload!)", "define recipe craft shaped shapeless smelting stonecutting рецепт крафт"));
        TOP_STRUCTURES.add(new Spec("define attribute $0:", "define attribute <id>:", "DEF", COL_DEF, "числовой атрибут сущности", "define attribute атрибут"));
        TOP_STRUCTURES.add(new Spec("define keybind \"$0\":", "define keybind \"<id>\":", "DEF", COL_DEF, "свой элемент управления в ванильных Настройках → Управление (клавиатура/мышь)", "define keybind key controls управление бинд клавиша мышь"));
        for (String tpl : List.of("name: \"Действие\"", "category: \"Мой сервер\"", "default: f", "default: mouse_4", "default: none", "in_gui: false"))
            KEYBIND_PROPS.add(new Spec(tpl, tpl, "KEY", COL_DEF, "параметр define keybind", tpl));
        expr("keybind \"$0\" of player", "локализованное имя забинденной клавиши/мыши игрока (ванильной, модовой или define keybind)", "keybind key controls бинд клавиша мышь");
        expr("short keybind \"$0\" of player", "короткий бейдж клавиши/мыши для HUD (E, F, RMB, M4, Space, LShift)", "short keybind_short badge бинд");
        expr("keybind code \"$0\" of player", "системный код Minecraft (key.keyboard.f, key.mouse.right, key.mouse.4)", "keybind code keybind_code код");
        expr("all keybinds of player", "список всех ID привязок клиента (ванильных + всех модов + define keybind)", "all keybinds list список всех биндов клавиш");
        for (String tpl : List.of("target: players", "target: mobs", "target: all", "type: number",
                "default: 20", "min: 0", "max: 20", "regen: 2", "delay: 5"))
            ATTRIBUTE_PROPS.add(new Spec(tpl, tpl, "ATR", COL_DEF, "атрибут · время в секундах", tpl));
        eff("set attribute \"$0\" of player to 20", "set attribute <id> of player to <n>", "задать текущее значение атрибута", "set attribute атрибут");
        eff("add attribute \"$0\" of player by 5", "add attribute <id> of player by <n>", "изменить значение атрибута (также add <n> to / remove <n> from attribute)", "add remove subtract attribute атрибут");
        eff("reset attribute \"$0\" of player", "reset attribute <id> of player", "сбросить текущее значение атрибута (с сохранением персональных min/max)", "reset attribute атрибут");
        eff("set attribute_max \"$0\" of player to 50", "set attribute_max <id> of player to <n>", "задать персональный максимум атрибута (также set max attribute ...)", "set attribute_max max attribute атрибут максимум");
        eff("add attribute_max \"$0\" of player by 10", "add attribute_max <id> of player by <n>", "изменить персональный максимум атрибута", "add remove attribute_max max attribute атрибут максимум");
        eff("reset attribute_max \"$0\" of player", "reset attribute_max <id> of player", "сбросить персональный максимум атрибута к глобальному", "reset attribute_max max attribute атрибут максимум");
        eff("set attribute_min \"$0\" of player to 0", "set attribute_min <id> of player to <n>", "задать персональный минимум атрибута (также set min attribute ...)", "set attribute_min min attribute атрибут минимум");
        eff("add attribute_min \"$0\" of player by 5", "add attribute_min <id> of player by <n>", "изменить персональный минимум атрибута", "add remove attribute_min min attribute атрибут минимум");
        eff("reset attribute_min \"$0\" of player", "reset attribute_min <id> of player", "сбросить персональный минимум атрибута к глобальному", "reset attribute_min min attribute атрибут минимум");
        eff("reset all attribute \"$0\" of player", "reset all attribute <id> of player", "полностью сбросить персональные value, min и max атрибута к глобальным", "reset all attribute атрибут");
        expr("attribute \"$0\" of player", "персональное значение атрибута (синхронизировано с Forge ATTRIBUTES)", "attribute атрибут");
        expr("attribute_max \"$0\" of player", "персональный максимум атрибута (также max attribute \"...\" of player)", "attribute_max max attribute атрибут максимум");
        expr("attribute_min \"$0\" of player", "персональный минимум атрибута (также min attribute \"...\" of player)", "attribute_min min attribute атрибут минимум");
        TOP_STRUCTURES.add(new Spec("define region $0:", "define region <id>:", "DEF", COL_DEF, "защищённая зона/регион (cuboid/sphere/cylinder, флаги PvP/build/entry, 3D-камера)", "define region zone worldguard wg cuboid sphere cylinder flags регион зона"));
        TOP_STRUCTURES.add(new Spec("define patrol \"$0\":", "define patrol \"<id>\":", "DEF", COL_DEF, "маршрут патрулирования для NPC и мобов (point, mode, speed, 3D-камера)", "define patrol route waypoints path npc mob патруль маршрут"));
        TOP_STRUCTURES.add(new Spec("define ai \"$0\":", "define ai \"<id>\":", "DEF", COL_DEF, "профиль ИИ для NPC и мобов (зрение FOV, слух, двери, анимации, патруль)", "define ai profile guard patrol vision hearing npc mob ии интеллект"));
        for (String tpl : List.of("world: \"minecraft:overworld\"", "mode: loop", "mode: pingpong", "mode: once",
                "speed: 0.9", "point: 0.5 64 0.5 wait 3s look 90 0")) {
            PATROL_PROPS.add(new Spec(tpl, tpl, "PTR", COL_DEF, "свойство define patrol", tpl));
        }
        for (String tpl : List.of("patrol: \"guard_route\"", "behavior: attack", "behavior: chase", "behavior: flee",
                "behavior: investigate", "behavior: observe", "target: players", "target: mobs", "target: hostile",
                "target: all", "target: none", "vision_range: 16", "vision_fov: 110", "hearing_range: 12",
                "ignore_creative: true", "ignore_permission: \"role.guard\"", "patrol_speed: 0.85", "chase_speed: 1.2",
                "attack_range: 2.2", "attack_damage: 4.0", "attack_cooldown: 20t", "lose_time: 5s", "investigate_time: 4s",
                "open_doors: true", "return_home: true", "idle_anim: \"idle\"", "walk_anim: \"walk\"",
                "chase_anim: \"run\"", "attack_anim: \"attack\"", "investigate_anim: \"look_around\"", "flee_anim: \"flee\"")) {
            AI_PROPS.add(new Spec(tpl, tpl, "AI", COL_DEF, "свойство define ai", tpl));
        }
        TOP_STRUCTURES.add(new Spec("define loot $0:", "define loot <id>:", "DEF", COL_DEF, "таблица лута с весами, шансами и бросками (rolls)", "define loot table drop crate chest лут таблица дроп"));
        TOP_STRUCTURES.add(new Spec("define particle $0:", "define particle <id>:", "DEF", COL_DEF, "кастомные VFX-частицы / эмиттер (формы, градиенты, PNG-спрайт, FX Studio)", "define particle vfx fx emitter sprite glow частицы эффект"));
        TOP_STRUCTURES.add(new Spec("define region __global__:", "define region __global__:", "DEF", COL_DEF, "глобальный регион всего мира с каскадным наследованием флагов", "define region global world flags атмосфера глобальный"));
        TOP_STRUCTURES.add(new Spec("tab $0", "tab <id>", "DEF", COL_DEF, "вкладка по умолчанию для файла", "tab creative_tab вкладка креатив"));

        // ==================== УПРАВЛЕНИЕ ПОТОКОМ ====================
        flow("if $0:", "if <условие>:", "ветвление", "if условие");
        flow("else if $0:", "else if <условие>:", "иначе если", "else if elseif");
        flow("else:", "else:", "иначе", "else иначе");
        flow("while $0:", "while <условие>:", "цикл по условию", "while цикл");
        flow("loop all players:", "loop all players:", "%loop-player%", "loop all players цикл игроки");
        flow("loop blocks in radius $0 of player:", "loop blocks in radius <R> of <центр>:", "%loop-block%, %loop-location%, loop-block", "loop blocks radius блоки цикл");
        flow("loop blocks from {$0} to {$1}:", "loop blocks from <p1> to <p2>:", "%loop-block%, %loop-location%, loop-block", "loop blocks region блоки цикл");
        flow("loop entities in radius $0 of player:", "loop entities in radius <R> of <центр>:", "%loop-entity%, loop-entity", "loop entities mobs сущности цикл");
        flow("loop player's inventory:", "loop player's inventory:", "%loop-item%, %loop-slot%, loop-item", "loop inventory предметы слоты цикл");
        flow("loop all worlds:", "loop all worlds:", "%loop-world%", "loop worlds миры цикл");
        flow("loop $0 times:", "loop <N> times:", "%loop-number%", "loop times цикл раз");
        flow("loop {$0::*}:", "loop {список::*}:", "%loop-index%, %loop-value%", "loop list список");
        flow("loop {$0::*} sorted descending:", "loop {список::*} sorted descending:", "топ по убыванию", "loop list sorted descending топ");
        flow("wait $0 seconds", "wait <N> seconds", "пауза (сек)", "wait delay sleep seconds");
        flow("wait $0 ticks", "wait <N> ticks", "пауза (тики)", "wait delay ticks");
        flow("chance of $0%:", "chance of <N>%:", "случайный шанс", "chance random шанс");
        flow("return $0", "return <значение>", "вернуть из функции", "return выход результат");
        flow("stop", "stop", "прервать выполнение", "stop break выход");
        flow("uncancel event", "uncancel event", "снять отмену в текущем событии", "uncancel the event разрешить");
        flow("cancel event", "cancel event", "отменить событие", "cancel the event отмена");

        // ==================== ЭФФЕКТЫ (ВСЕ КАТЕГОРИИ МОДА + ПОВОДОК LEASH) ====================
        // Переменные и списки (включая истинные локальные переменные вызова {_var})
        eff("set {$0} to ", "set {имя} to <значение>", "задать глобальную переменную", "set var variable переменная");
        eff("set {_$0} to ", "set {_имя} to <значение>", "истинная локальная переменная вызова (изолирована в функции/событии)", "set local var _ переменная локальная");
        eff("add $0 to {_list::*}", "add <знач> to {_список::*}", "добавить в локальный список вызова", "add local list _ список локальный");
        eff("add $0 to {}", "add <знач> to {имя}", "прибавить / в список", "add variable list добавить");
        eff("remove $0 from {}", "remove <знач> from {имя}", "вычесть / из списка", "remove subtract variable list");
        eff("remove index $0 from {::*}", "remove index <ключ> from {список::*}", "удалить ключ списка", "remove index key from list");
        eff("delete {$0}", "delete {имя}", "удалить переменную", "delete clear variable");
        eff("clear {$0::*}", "clear {список::*}", "очистить список", "clear delete list");
        eff("sort {$0::*} descending", "sort {список::*} descending", "сортировать список", "sort list ascending descending");
        eff("reverse {$0::*}", "reverse {список::*}", "развернуть список", "reverse list");
        eff("shuffle {$0::*}", "shuffle {список::*}", "перемешать список", "shuffle list random");
        eff("remove all $0 from {::*}", "remove all <значение> from {список::*}", "удалить все вхождения", "remove all from list");
        eff("open vanilla $0 for player", "open vanilla <options|controls|video|sound|language|resource_packs|skin_customization|chat_settings|stats|social|advancements|pause|chat|inventory|respawn|disconnect> for player", "открыть ванильный экран или возродиться", "open vanilla menu screen options pause esc chat death respawn stats language resource_packs");
        eff("replace \"$0\" with \"\" in {}", "replace \"...\" with \"...\" in {var}", "замена в переменной", "replace string text variable");
        eff("split $0 by \",\" into {::*}", "split <текст> by \",\" into {список::*}", "разбить строку в список", "split string into list");

        // Поводки (Leash — НОВАЯ МЕХАНИКА!)
        eff("leash $0 to player length 6", "leash <сущность/игрок> to player length 6", "привязать поводком к игроку", "leash tether tie rope player entity поводок привязать");
        eff("leash targeted entity to player length $0", "leash targeted entity to player length <N>", "моба в прицеле на поводок", "leash targeted entity mob player поводок");
        eff("leash targeted player to player length 5 color #94A3B8", "leash targeted player to player ...", "привязать игрока к игроку", "leash targeted player handcuffs наручники поводок");
        eff("leash player to targeted block length $0", "leash player to targeted block length <N>", "привязать к блоку в прицеле", "leash player entity to targeted block fence блок");
        eff("leash $0 to block at 0 64 0 length 6", "leash <цель> to block at <x> <y> <z>", "привязать к координатам блока", "leash to block at coords блок");
        eff("leash last spawned entity to player length $0", "leash last spawned entity to player ...", "привязать созданную сущность", "leash last spawned entity поводок");
        eff("leash targeted player to player length 6 two_way color #38BDF8", "leash ... two_way color #HEX", "двусторонний поводок (цепь)", "leash two_way bidirectional color width sag break");
        eff("set leash length of $0 to 8", "set leash length of <цель> to <N>", "изменить длину поводка", "set leash length max_length min_length поводок длина");
        eff("set leash strength of $0 to 1.5", "set leash strength of <цель> to <N>", "упругость/сила натяжения (0..5)", "set leash strength pull stiffness force натяжение");
        eff("set leash break of $0 to 14", "set leash break of <цель> to <N>", "дистанция разрыва (0 = не рвётся)", "set leash break break_at unbreakable разрыв");
        eff("set leash color of $0 to #38BDF8", "set leash color of <цель> to <#HEX>", "цвет верёвки поводка", "set leash color colour цвет");
        eff("set leash width of $0 to 1.5", "set leash width of <цель> to <N>", "толщина верёвки (0.2..6)", "set leash width thickness толщина");
        eff("set leash sag of $0 to 0.5", "set leash sag of <цель> to <N>", "провисание верёвки (0..4)", "set leash sag droop slack провисание");
        eff("set leash two_way of $0 to true", "set leash two_way of <цель> to true", "обоюдное натяжение", "set leash two_way bidirectional");
        eff("unleash $0", "unleash <сущность/игрок>", "отвязать поводок", "unleash untie release remove leash отвязать поводок");
        eff("clear all leashes", "clear all leashes", "снять все поводки на сервере", "clear all leashes поводок");

        // Сообщения, Тайтлы, Уведомления
        eff("send \"$0\"", "send \"...\" [to <цель>]", "сообщение себе или цели", "send message chat player");
        eff("send $0", "send <выражение> [to <цель>]", "вывести значение expression", "send print expression targeted player world");
        eff("send \"$0\" to all players", "send \"...\" to all players", "сообщение всем", "send message all players");
        eff("broadcast \"$0\"", "broadcast \"...\" | <выражение>", "объявление в чат", "broadcast chat all");
        eff("reply \"$0\"", "reply \"...\" | <выражение>", "ответ вызвавшему", "reply command message");
        eff("send actionbar \"$0\"", "send actionbar \"...\" [to <цель>]", "текст над хотбаром", "send actionbar action bar player");
        eff("send title \"$0\" with subtitle \"\"", "send title \"...\" [with subtitle \"...\"] [to <цель>]", "экранный заголовок", "send title subtitle fadein stay fadeout");
        eff("notify \"$0\" to player", "notify \"...\" to player", "тост-уведомление", "notify toast alert");
        eff("log \"$0\"", "log \"...\" | <выражение>", "запись в консоль/журнал", "log console debug");

        // Игрок: характеристики, эффекты, предметы
        eff("heal player", "heal player", "полное исцеление", "heal player health лечение");
        eff("heal player by $0", "heal player by <N>", "исцелить на N HP", "heal player by health");
        eff("damage player by $0", "damage <цель> by <N>", "нанести урон цели", "damage hurt player victim attacker entity by");
        eff("set damage to $0", "set [event] damage to <N>", "изменить величину урона в on damage", "set event damage to hurt modify урон");
        eff("feed player", "feed player", "восстановить сытость", "feed hunger food player");
        eff("kill player", "kill player", "убить цель", "kill player смерть");
        eff("ignite player for $0 seconds", "ignite <цель> for <N> seconds", "поджечь цель", "ignite burn fire player");
        eff("extinguish player", "extinguish <цель>", "потушить огонь", "extinguish fire player");
        eff("give player $0 1", "give <цель> <предмет> [кол-во]", "выдать предмет", "give item player выдать");
        eff("take 1 $0 from player", "take <кол-во> <предмет> from <цель>", "забрать предмет", "take remove item inventory");
        eff("clear inventory of player", "clear inventory of <цель>", "очистить инвентарь", "clear inventory player");
        eff("set slot $0 of player to ", "set slot <0..40> of <цель> to <предмет>", "предмет в слот", "set slot inventory armor offhand");
        eff("set slot hotbar $0 of player to ", "set slot hotbar <1..9> of <цель> to <предмет>", "предмет в хотбар", "set slot hotbar player");
        eff("set lore of player's tool to \"$0\"", "set lore of player's tool to \"...\"", "описание предмета", "set add clear lore item tool");
        eff("enchant player's tool with $0 level 1", "enchant player's tool with <чары> level <N>", "зачаровать предмет", "enchant item tool level");
        eff("set nbt \"$0\" of player's tool to ", "set nbt \"<путь>\" of player's tool to <знач>", "записать NBT тег", "set remove delete nbt item entity block");
        eff("set gamemode of player to $0", "set gamemode of <цель> to survival|creative|...", "сменить режим игры", "set gamemode game mode creative survival adventure spectator");
        eff("set health of player to $0", "set health of <цель> to <N>", "здоровье игрока", "set health player");
        eff("set max health of player to $0", "set max health of <цель> to <N>", "макс. здоровье", "set max health player");
        eff("set food level of player to $0", "set food level of <цель> to <0..20>", "уровень голода", "set food hunger saturation");
        eff("set xp level of player to $0", "set xp level of <цель> to <N>", "уровень опыта", "set xp level experience");
        eff("set flight of player to $0", "set flight of <цель> to true|false", "разрешить полёт", "set flight flying player");
        eff("set walk speed of player to $0", "set walk speed of <цель> to <0.2>", "скорость ходьбы", "set walk fly speed player");
        eff("give player effect $0 for 10 seconds level 1", "give <цель> effect <id> for <N> seconds [level M]", "эффект зелья", "give potion effect speed strength regeneration");
        eff("remove effect $0 from player", "remove effect <id> from <цель>", "снять эффект зелья", "remove potion effect");
        eff("clear effects of player", "clear effects of <цель>", "снять все эффекты", "clear all effects potion");
        eff("kick player due to \"$0\"", "kick <цель> due to \"...\"", "кикнуть игрока", "kick ban pardon player");

        // Перемещение, Импульсы, Мир и Сущности
        eff("teleport player to $0", "teleport <цель> to <x y z | цель | локация> [keep_body]", "телепортация (авто-выравнивание тела; keep_body — ванильное)", "teleport tp player location keep_body телепортация");
        eff("set pitch of player to $0", "set pitch of <цель> to <число>", "установить наклон головы/взгляда (-90..90)", "set pitch rotation look head player entity наклон взгляд");
        eff("set yaw of player to $0", "set yaw of <цель> to <число> [keep_body]", "установить поворот взгляда и тела (keep_body — только голову)", "set yaw rotation look body player entity поворот взгляд тело");
        eff("set body yaw of player to $0", "set body yaw of <цель> to <число>", "установить поворот тела (торса) отдельно от головы", "set body yaw rotation torso player entity тело торс");
        eff("set head yaw of player to $0", "set head yaw of <цель> to <число>", "установить поворот головы отдельно от тела", "set head yaw rotation player entity голова");
        eff("set rotation of player to yaw $0 pitch 0", "set rotation of <цель> to yaw <Y> pitch <P> [keep_body]", "установить yaw и pitch одновременно с выравниванием тела", "set rotation yaw pitch facing player entity поворот взгляд");
        eff("align body of player", "align body of <цель> [to <yaw>]", "мгновенно выровнять тело игрока по взгляду (или заданному углу)", "align snap sync body yaw rotation player выровнять тело");
        eff("lock body of player", "lock body of <цель> [to <yaw>]", "зафиксировать тело по направлению взгляда (или по углу)", "lock body yaw rotation player зафиксировать тело");
        eff("unlock body of player", "unlock body of <цель>", "снять фиксацию поворота тела (вернуть ванильное поведение)", "unlock body yaw rotation player разблокировать тело");
        eff("push player upwards with force $0", "push <сущность> upwards|forwards with force <N>", "толкнуть по направлению", "push launch upwards forwards force");
        eff("push targeted entity away from player with force $0", "push <сущность> away from|towards <цель> with force <N>", "оттолкнуть / притянуть", "push entity away from towards");
        eff("set velocity of player to $0 1 0", "set velocity of <цель> to <vx> <vy> <vz>", "задать вектор скорости", "set velocity vector motion");
        eff("spawn entity \"minecraft:$0\" at player", "spawn entity \"<id>\" at <локация>", "призвать сущность", "spawn entity mob summon named health equipment");
        eff("set block at $0 to stone", "set block at <x y z | локация> to <блок> [with properties \"...\" and nbt \"...\"]", "поставить блок (свойства и NBT)", "set block properties state nbt fill world");
        eff("set facing of targeted block to $0", "set facing of <targeted block | block at ...> to <north|south|east|west|up|down>", "повернуть блок (facing)", "set facing direction rotate block");
        eff("set powered of targeted block to $0", "set powered|lit|open|waterlogged|half|roll of <targeted block | block at ...> to <значение>", "изменить свойство блока", "set powered lit open waterlogged half face axis part roll block");
        eff("set property \"$0\" of targeted block to true", "set property \"<имя>\" of <targeted block | block at ...> to <значение>", "изменить любое свойство блока", "set property state of targeted block at");
        eff("set properties of targeted block to \"$0\"", "set properties of <targeted block | block at ...> to \"k=v,...\"", "задать сразу несколько свойств блока", "set properties state of targeted block");
        eff("toggle targeted block", "toggle [property \"...\"] of <targeted block | block at ...>", "переключить дверь/рычаг/лампу", "toggle property open powered lit block");
        eff("rotate targeted block", "rotate <targeted block | block at ...>", "повернуть блок по часовой", "rotate targeted block facing roll");
        eff("merge block nbt of targeted block to \"$0\"", "set|merge block nbt of <targeted block | block at ...> to \"{...}\"", "задать/дополнить NBT блока", "set merge block nbt entity");
        eff("set camouflage of targeted block to $0", "set camouflage|texture of <targeted block | block at ...> [face <dir>] to <блок>", "замаскировать динамический блок целиком или по одной грани", "set camouflage mimic disguise texture dynamic block face хамелеон камуфляж");
        eff("set camouflage of targeted block face north to $0", "set camouflage|texture of <targeted block | block at ...> face <north|south|east|west|up|down> [bottom|top|left|right] to <блок>", "наложить текстуру на конкретную грань или половину грани хамелеона", "set camouflage mimic texture face side half bottom top left right split north south east west up down");
        eff("set camouflage of targeted block face north bottom to $0", "set camouflage|texture of <targeted block | block at ...> face <dir> <bottom|top|left|right> to <блок>", "разделить грань хамелеона пополам и наложить текстуру на выбранную половину", "set camouflage mimic texture face half split bottom top left right");
        eff("reset camouflage of targeted block", "reset camouflage|texture of <targeted block | block at ...> [face <dir> [bottom|top|left|right]]", "сбросить камуфляж блока целиком, с грани или с половины грани", "reset clear camouflage mimic texture dynamic block face half split");
        eff("set redstone power of targeted block to $0", "set redstone power of <targeted block | block at ...> to <0..15>", "задать редстоун-сигнал блока", "set redstone power signal block редстоун сигнал");
        eff("reset redstone power of targeted block", "reset redstone power of <targeted block | block at ...>", "вернуть дефолтный редстоун блока", "reset clear redstone power signal block");
        eff("set collision of targeted block to $0", "set collision of <targeted block | block at ...> to <true|false>", "включить или выключить коллизию блока", "set collision solid block geo hitbox коллизия твердость");
        eff("reset collision of targeted block", "reset collision of <targeted block | block at ...>", "сбросить коллизию блока к define block", "reset clear collision solid block");
        eff("fill from $0 to  with stone", "fill from <x1 y1 z1 | лок1> to <x2 y2 z2 | лок2> with <блок> [replacing <фильтр>] [hollow|outline]", "массовая заливка или замена блоков", "fill blocks region replacing hollow outline заливка замена блоков");
        eff("save schematic \"$0\" from 0 64 0 to 10 74 10 origin player", "save schematic \"<имя>\" from <pos1> to <pos2> [origin <pos|player>]", "сохранить постройку в .nbt схематику", "save schematic structure nbt сохранить схематику постройку");
        eff("paste schematic \"$0\" at player rotate 0 ignore_air", "paste schematic \"<имя>\" at <pos|player> [rotate 0|90|180|270] [mirror x|z] [ignore_air]", "вставить .nbt схематику в мир", "paste load schematic rotate mirror вставить схематику постройку");
        eff("create world \"$0\" type void", "create world \"<имя>\" [type void|flat|normal|nether|end] [seed <N>]", "создать новое измерение на лету без рестарта", "create world dimension void flat normal создать мир измерение");
        eff("unload world \"$0\"", "unload world \"<имя>\"", "выгрузить динамическое измерение", "unload world dimension выгрузить мир");
        eff("delete world \"$0\"", "delete world \"<имя>\"", "выгрузить и полностью удалить файлы измерения", "delete world dimension удалить мир");
        eff("set block data \"$0\" at targeted block to ", "set block data \"<ключ>\" at <targeted block | X Y Z> to <знач>", "привязать постоянные данные к координатам блока", "set block data storage ключ данные блока");
        eff("delete block data \"$0\" at targeted block", "delete block data [\"<ключ>\"] at <targeted block | X Y Z>", "удалить данные блока", "delete clear block data данные блока");
        eff("open block inventory at targeted block to player rows 3 named \"&eХранилище\"", "open block inventory at <targeted block | X Y Z> [to <игрок>] [rows 1..6] [named \"...\"]", "открыть постоянный сундук-инвентарь у любого блока", "open block inventory chest rows инвентарь сундук блока");
        eff("set slot $0 of targeted block to 1 diamond", "set slot <0..53> of <targeted block | block at X Y Z> to [кол-во] <предмет>", "положить предмет в слот блока", "set slot of targeted block inventory слот блока");
        eff("clear block inventory at targeted block", "clear block inventory at <targeted block | X Y Z>", "очистить инвентарь блока", "clear block inventory chest очистить инвентарь блока");

        // Физика v1.2.6: Raycast, Транспорт (ride/steer/drive) и Масштаб (scale / visual / hitbox / reach / gravity)
        eff("raycast from eye of player distance $0 pass_through \"glass,tall_grass\"", "raycast from <eye of player | лок> distance <N> [ignore blocks|entities] [pass_through \"...\"]", "универсальный 3D-луч (заполняет %ray_hit%, %ray_bone%, raycast hit entity)", "raycast hitscan trace head headshot луч выстрел рейкаст");
        eff("make player ride $0", "make <игрок/сущность> ride <сущность | targeted block | block at X Y Z> [offset <Y>]", "посадить верхом на транспорт, моба или блок-стул", "make player ride mount sit vehicle block сесть верхом стул машина");
        eff("sit player on clicked block offset 0.55 facing block", "sit <игрок> on <clicked block | block at X Y Z> [offset <Y>] [facing block|north|target] [yaw <N>] [lock_rotation]", "усадить на блок с поворотом и плавным вращением", "sit block chair стул сесть facing yaw lock_rotation");
        eff("dismount player", "dismount <игрок/сущность>", "высадить с транспорта или стула", "dismount player entity слезть высадить");
        eff("eject passengers of $0", "eject passengers of <сущность>", "высадить всех пассажиров сущности", "eject passengers vehicle выкинуть пассажиров");
        eff("drive vehicle of player speed $0 turn_speed 4.8 step_height 1.2", "drive vehicle [of <игрок>] speed <N> [turn_speed <град>] [step_height <N>]", "аркадно-физическое вождение машины в on steer", "drive vehicle steer car speed turn_speed вождение машина физика");
        eff("set scale of player to $0", "set scale of <цель> to <N> [visual <V>] [hitbox <W>x<H>] [eye_height <E>]", "изменить размер (с опциональным раздельным визуалом и хитбоксом!)", "set scale size player entity visual hitbox eye_height размер масштаб рост хитбокс");
        eff("set scale of player to 1.0 visual $0 hitbox 0.6x1.8", "set scale of <цель> to <база> visual <визуал> hitbox <Ш>x<В>", "раздельный визуальный масштаб модели и физический хитбокс", "set scale visual hitbox separate визуал хитбокс");
        eff("set visual scale of player to $0", "set visual scale of <цель> to <V>", "изменить только визуальный размер 3D-модели без смены хитбокса", "set visual scale model размер модели визуал");
        eff("set hitbox of player to $0x1.8 eye_height 1.62", "set hitbox of <цель> to <Ш>x<В> [eye_height <E>]", "задать точный физический хитбокс и высоту камеры", "set hitbox bounds eye_height хитбокс коллизия");
        eff("reset scale of player", "reset scale [of <цель>]", "сбросить масштаб, визуал и хитбокс к норме", "reset scale hitbox player entity сбросить размер");
        eff("reset hitbox of player", "reset hitbox [of <цель>]", "сбросить кастомный хитбокс", "reset hitbox сбросить хитбокс");
        eff("set reach of player to $0", "set reach of <цель> to <блоки>", "изменить дальность удара и ломания/установки блоков", "set reach distance block entity дальность руки");
        eff("reset reach of player", "reset reach [of <цель>]", "вернуть стандартную дальность рук", "reset reach дальность");
        eff("set gravity of player to $0", "set gravity of <цель> to <N> (0.08 норма, 0 невесомость)", "изменить гравитацию игрока или моба", "set gravity moon zero невесомость гравитация");
        eff("reset gravity of player", "reset gravity [of <цель>]", "вернуть стандартную гравитацию", "reset gravity гравитация");
        eff("set step height of player to $0", "set step height of <цель> to <блоки>", "высота авто-шага на блоки без прыжка", "set step height auto jump высота шага");
        eff("reset step height of player", "reset step height [of <цель>]", "вернуть стандартную высоту шага (0.6)", "reset step height шаг");
        eff("drop 1 $0 at player", "drop [кол-во] <предмет> at <локация>", "выбросить предмет в мир", "drop item location");
        eff("strike lightning at $0", "strike [fake] lightning at <цель|локация>", "удар молнии", "strike fake lightning");
        eff("create safe explosion at $0 with power 2", "create [safe] explosion at <локация> with power <N>", "взрыв (safe — без поломки блоков)", "create safe explosion explode");
        eff("set time to $0", "set time to day|night|noon|<тики>", "время мира", "set time day night weather clear rain thunder");

        // Звуки, Частицы, Анимации и Камера
        eff("play sound $0 to player with volume 1.0 pitch 1.0", "play sound <id> to|at|following <цель|лок> [with volume V pitch P min volume M]", "проиграть звук (плавное затухание, min volume, привязка к энтити)", "play sound audio volume pitch min volume following attached from");
        eff("play sound $0 following player with volume 2.0 pitch 1.0 min volume 0.0", "play sound <id> following <игрок|энтити> [for <слушатели>] [with volume V pitch P min volume M]", "звук с привязкой к движущемуся игроку/энтити", "play sound following attached from entity player music");
        eff("set join message to \"$0\"", "set join message to \"<текст>\" | \"\" | none", "заменить или скрыть ванильное сообщение входа", "set join message login enter");
        eff("set quit message to \"$0\"", "set quit message to \"<текст>\" | \"\" | none", "заменить или скрыть ванильное сообщение выхода", "set quit leave message logout exit");
        eff("spawn colored light $0 at player color #FF3366 radius 10 intensity 1.0", "spawn colored light <id> at <лок|цель> color <#HEX> [radius R] [intensity I]", "цветной RGB-свет (не проходит сквозь стены)", "spawn create colored rgb light lamp glow");
        eff("spawn colored light $0 following player color #00E5FF radius 10 intensity 1.0", "spawn colored light <id> following <игрок|энтити> color <#HEX> [radius R] [intensity I]", "динамический цветной RGB-свет за игроком/энтити", "spawn colored rgb light following attached player entity");
        eff("set colored light $0 color to #00FF88", "set colored light <id> color|radius|intensity to <значение>", "изменить цвет/радиус/яркость цветного света", "set colored light color radius intensity");
        eff("remove colored light $0", "remove colored light <id>", "удалить цветной источник света", "remove delete clear colored light");
        eff("play animation \"scriptcraft:$0\" on player for all players", "play animation \"<id>\" on <цель> [first person]", "3D-анимация игрока", "play player animation first person");
        eff("stop animation of player", "stop animation of <цель>", "остановить анимацию", "stop player animation");
        eff("spawn particle $0 at player count 20 speed 0.05", "spawn particle <id|#HEX> at <цель|лок|x y z> [count <N>] [speed <S>] [offset dx dy dz] [color #RRGGBB] [to_color #RRGGBB] [scale <S>] [radius <R>] [points <N>] [for <цель>]", "единый спавн обычных, цветных, градиентных и кольцевых частиц", "spawn colored particle ring dust color to_color offset частицы цветные");
        eff("spawn particle ring dust at player radius 2.5 points 36 color #FF44AA", "spawn particle ring|circle <id|#HEX> at <цель> radius <R> [points <N>] [color #RRGGBB] [to_color #RRGGBB]", "кольцо обычных или цветных частиц", "spawn particle ring circle colored color dust");
        eff("spawn vfx \"$0\" at player", "spawn vfx \"<id>\" [at <цель|лок|x y z>] [count <N>] [radius <R>] [color #RRGGBB] [color_end #RRGGBB] [scale <S>]", "разовый залп кастомных VFX-частиц из define particle", "spawn play vfx fx custom particle burst define");
        eff("shake camera of player with intensity $0 for 10 ticks", "shake camera of <цель> with intensity <I> for <N> ticks", "тряска камеры", "shake camera screen");
        eff("fade screen of player to #000000 in 4 stay 8 out 8 ticks", "fade screen of <цель> to <#HEX> in <A> stay <B> out <C> ticks", "затемнение экрана", "fade screen camera color");
        eff("set camera fov of player to $0 for 20 ticks", "set camera fov of <цель> to <FOV> for <N> ticks", "зум / FOV камеры", "set camera fov roll tilt reset");
        eff("reset camera of player", "reset camera of <цель>", "сброс эффектов камеры", "reset camera");
        eff("play cutscene for player points \"$0\" for 6 seconds", "play cutscene for <цель> points \"x y z; ...\" for <N> seconds [cctv] [view_distance 5] [lock_f5|allow_f5] [lock_keys|lock_all_keys|free_keys] [free_look] [show_hand]", "катсцена: пролёт (с авто-прогрузкой дальних чанков, блокировкой F5 и настройкой клавиатуры)", "play cutscene camera path spline points cctv load_chunks view_distance lock_f5 lock_keys free_keys free_look show_hand hide_hand катсцена камера пролет");
        eff("play cutscene for player at {$0} cctv view_distance 5 lock_keys freeze_hitbox", "play cutscene for <цель> at <лок|X Y Z> [yaw Y] [pitch P] [cctv] [view_distance 2..8] [infinite|for <N>s] [lock_f5|allow_f5] [lock_keys|lock_all_keys|free_keys] [freeze_hitbox|free_hitbox] [free_look]", "удалённая CCTV-камера в любых чанках (стриминг чанков, звуков и опционально неподвижный хитбокс)", "play cutscene camera cctv remote static load_chunks view_distance lock_f5 lock_keys freeze_hitbox immovable камера видеонаблюдение хитбокс");
        eff("play cutscene for player third_person distance 4.0 height 1.7 yaw 0 pitch 12 lock_f5", "play cutscene for <цель> third_person|follow|orbit [entity] [distance D] [height H] [shoulder S] [yaw Y] [pitch P] [world_yaw|relative_yaw] [no_clip|collide] [lock|unlock] [freeze_hitbox] [lock_look|free_look] [lock_f5|allow_f5]", "закреплённая 3rd-person / орбитальная камера от игрока (блокирует F5, опционально freeze_hitbox)", "play cutscene camera third_person follow orbit shoulder distance height yaw pitch lock_f5 freeze_hitbox третье лицо камера от игрока");
        eff("rotate camera of player to yaw $0 pitch 12 in 1 second", "rotate camera [of <цель>] to|by yaw <Y> [pitch <P>] [distance <D>] [height <H>] [shoulder <S>] [in <N>s]", "плавно повернуть закреплённую камеру (или взгляд игрока) из скрипта", "rotate turn camera yaw pitch distance height shoulder orbit повернуть камеру");
        eff("set camera orbit of player yaw $0 pitch 15 distance 4.5 in 1 second", "set camera orbit [of <цель>] [yaw Y] [pitch P] [distance D] [height H] [shoulder S] [world_yaw|relative_yaw] [no_clip|collide] [in <N>s]", "плавно изменить угол/дистанцию/плечо орбитальной камеры", "set camera orbit angle rotation distance height shoulder world_yaw relative_yaw");
        eff("lock perspective of player to third_person", "lock perspective [of <цель>] [to first_person|third_person|third_person_front]", "зафиксировать вид камеры (F5) и запретить клиенту переключать перспективу", "lock perspective f5 camera first_person third_person перспектива третье лицо");
        eff("set perspective of player to first_person locked", "set perspective [of <цель>] to first_person|third_person|third_person_front [locked|unlocked]", "установить перспективу камеры игрока (опционально заблокировать F5)", "set perspective f5 camera first_person third_person locked перспектива");
        eff("unlock perspective of player", "unlock|reset perspective [of <цель>]", "разблокировать переключение перспективы F5", "unlock reset perspective f5 camera разблокировать перспективу");
        eff("stop cutscene of player", "stop cutscene of <цель>", "остановить катсцену / CCTV / 3rd-person камеру и вернуть F5 и чанки", "stop cutscene camera cctv third_person");

        eff("add $0 to max health of player", "add <N> to <свойство> of <цель> (max health, health, food, walk speed, y, yaw, scale...)", "прибавить число к любому числовому свойству игрока или моба", "add increase max health food saturation level xp air absorption walk fly speed y yaw pitch scale reach armor свойство");
        eff("remove $0 from max health of player", "remove|subtract <N> from <свойство> of <цель>", "вычесть число из любого числового свойства игрока или моба", "remove subtract decrease max health food speed absorption свойство");
        eff("multiply walk speed of player by $0", "multiply|divide <свойство> of <цель> by <N>", "умножить/разделить любое числовое свойство игрока или моба", "multiply divide max health walk speed scale свойство");
        eff("reset max health of player", "reset <свойство> of <цель>", "сбросить числовое свойство игрока или моба к стандартному", "reset max health walk speed fly speed absorption fire ticks свойство");

        // 3D GeckoLib / Blockbench мобы, оружие, блоки, NPC и Props (аттачи на костях)
        eff("spawn geo entity \"$0\" at player", "spawn geo entity \"<ns:id>\" at <лок>", "призвать 3D Geo-моба/босса/турель", "spawn geo entity mob boss turret prop 3d geckolib");
        eff("play geo animation \"$0\" on last spawned entity", "play geo animation \"<клип>\" on <сущность> [loop]", "запустить 3D-анимацию моба", "play geo animation entity boss geckolib");
        eff("stop geo animation on last spawned entity", "stop geo animation on <сущность>", "остановить 3D-анимацию моба", "stop geo animation entity");
        eff("clear all geo entities", "clear all geo entities", "удалить всех 3D Geo-мобов", "clear remove all geo entities");
        eff("play item animation \"$0\" for player", "play item animation \"<клип>\" for <игрок> [offhand]", "3D-анимация оружия/предмета в руке", "play item weapon animation geckolib");
        eff("play block animation \"$0\" at targeted block", "play block animation \"<клип>\" at <блок> [hold|loop|once] [speed N]", "3D-анимация блока/мебели (режим из .animation.json или hold/loop/once)", "play block animation geckolib hold loop once");
        eff("play block animation \"$0\" at targeted block hold", "play block animation \"<клип>\" at <блок> hold", "проиграть 3D-анимацию блока и удержать последний кадр (с хитбоксом!)", "play block animation hold last frame hitbox дверь");
        eff("play block animation \"$0\" at targeted block loop", "play block animation \"<клип>\" at <блок> loop", "зациклить 3D-анимацию блока (и его анимированный хитбокс!)", "play block animation loop cycle hitbox цикл");
        eff("stop block animation at targeted block", "stop block animation at <блок>", "остановить 3D-анимацию блока и вернуть исходную позу", "stop block animation geckolib остановить");
        eff("spawn npc \"$0\" at player named \"&eNPC\" skin \"Notch\"", "spawn npc \"<id>\" at <лок> named \"...\" skin \"...\"", "создать фейкового игрока-NPC со скином", "spawn npc fake player skin рп нпс");
        eff("set skin of player to \"$0\"", "set skin of <цель> to \"<файл|URL|ник|пресет>\" [steve|alex] [translucent] [glow \"...\"] [cape \"...\"]", "установить скин игроку (сохраняется при перезаходе)", "set apply skin player url file nick hd slim steve alex translucent скин");
        eff("set skin of player to skin of targeted player", "set skin of <цель> to skin of <другой_игрок>", "скопировать скин другого игрока (мимик/шпион)", "set skin of player to targeted copy disguise скин");
        eff("reset skin of player", "reset skin [of <цель>]", "вернуть стандартный скин игрока", "reset clear skin player сбросить скин");
        eff("set skin model of player to $0", "set skin model of <цель> to steve|alex|auto", "сменить модель рук скина (4px Steve / 3px Alex)", "set skin model steve alex slim wide руки");
        eff("set skin translucent of player to true", "set skin translucent of <цель> to true|false", "включить/выключить полупрозрачность скина", "set skin translucent alpha прозрачный скин");
        eff("set skin glow of player to \"$0\"", "set skin glow of <цель> to \"<файл|URL>\"", "светящийся в темноте слой скина (глаза/визор)", "set reset skin glow emissive свечение скина");
        eff("set cape of player to \"$0\"", "set cape of <цель> to \"<файл|URL|ник>\"", "кастомный плащ и элитры игрока", "set reset cape cloak elytra плащ элитры");
        eff("add skin layer \"$0\" to player", "add skin layer \"<файл|URL>\" to <цель>", "надеть РП-слой одежды/формы поверх лица игрока", "add remove clear skin layer outfit одежда форма слой скина");
        eff("remove skin layer \"$0\" from player", "remove skin layer \"<файл|URL>\" from <цель>", "снять конкретный слой со скина", "remove skin layer outfit снять слой");
        eff("clear skin layers of player", "clear skin layers [of <цель>]", "снять все наложенные слои со скина", "clear reset skin layers очистить слои скина");
        eff("equip npc \"$0\" with mainhand diamond_sword", "equip npc \"<id>\" with <слот> <предмет>", "экипировать NPC бронёй/оружием", "equip npc weapon armor helmet chestplate");
        eff("play npc animation \"$0\" on npc \"commander\"", "play npc animation \"<id>\" on npc \"<id>\"", "проиграть РП-анимацию на NPC", "play npc animation playeranimator");
        eff("make npc \"$0\" walk to player speed 1.0", "make npc \"<id>\" walk to <лок> [speed N]", "отправить NPC идти к точке", "make npc walk move look");
        eff("remove npc \"$0\"", "remove npc \"<id>\"", "удалить NPC по id", "remove delete clear all npcs");
        eff("attach prop \"$0\" model \"gecko:shoulder_drone\" anim_file \"gecko:animations/drone.animation.json\" animation \"hover\" anim_speed 1.2 anim_mode loop to body of player offset 6 4 3", "attach prop \"<слот>\" model \"<geo>\" [anim_file \"...\"] [animation \"...\"] [anim_speed N] [anim_mode auto|loop|once|hold] [glow] [glow_texture \"...\"] [color #HEX] [bones \"...\"] to <кость> of player [offset/rotation/scale]", "привязать 3D-модель/кости к кости игрока/NPC (с файлом анимации, скоростью, режимом и свечением)", "attach prop model item bone head body right_arm anim_file anim_speed anim_mode glow color bones slice аттач проп");
        eff("attach prop \"$0\" model \"gecko:exo_suit\" rigged to player", "attach prop \"<слот>\" model \"<geo>\" rigged [map \"shoulder_r=right_arm\"] to <target>", "риггинг одной .geo.json модели на все 6 частей тела (плечи с руками, шлем с головой)", "attach prop rigged armor suit map all limbs плечи броня риг проп");
        eff("attach prop \"$0\" model \"gecko:exo_suit\" bones \"shoulder_r,pauldron_r\" to right_arm of player", "attach prop \"<слот>\" model \"<geo>\" bones \"<b1,b2>\" to <кость> of player", "кадрировать и привязать только выбранные кости из .geo.json", "attach prop bones slice parts кадрирование кости проп");
        eff("attach prop \"$0\" item \"minecraft:bundle\" to body of player offset 0 -3 4 rotation 0 180 0 scale 1.1", "attach prop \"<слот>\" item \"<item_id>\" to <кость> of player [offset/rotation/scale]", "привязать предмет к кости игрока/NPC", "attach prop item bundle sword предмет проп");
        eff("detach prop \"$0\" from player", "detach prop \"<слот>\" from <цель>", "отвязать 3D-аттач со слота", "detach prop player отвязать проп");
        eff("clear props of player", "clear props of <цель | npc \"id\">", "снять все 3D-пропы с игрока или NPC", "clear all props remove очистить пропы");
        eff("play vfx \"$0\" at player", "play vfx \"<id>\" [at <цель|лок>] [count N] [color #HEX] [color_end #HEX] [scale S]", "запустить залп VFX-частиц из define particle", "play spawn vfx fx custom particle частицы");
        eff("attach vfx \"$0\" to player", "attach vfx \"<id>\" to <target|x y z> [bone \"head\"]", "привязать непрерывный VFX-эмиттер к сущности или блоку", "attach vfx fx particle emitter bone частицы");
        eff("stop vfx \"$0\" on player", "stop|detach vfx \"<id>\" on|from <target|x y z>", "убрать конкретный привязанный VFX-эмиттер с игрока/блока", "stop detach remove vfx fx particle частицы убрать");
        eff("stop vfx on player", "stop vfx on <target>  |  clear vfx of <target>", "убрать ВСЕ привязанные VFX-частицы с тела игрока/сущности", "stop clear detach all vfx on of player убрать все частицы");
        eff("clear vfx", "clear vfx [of <target>]", "очистить все VFX-частицы (глобально или только с цели)", "clear vfx fx custom particles of player");
        eff("set screen filter for player fog_color #1A2E1A fog_end 35 vignette 0.5 grain 0.2 over 1.5s", "set screen filter for <player> ...", "динамические фильтры тумана и пост-обработки", "set screen filter fog vignette blur grain glitch tint light_tint shake sway pulse wave");
        eff("clear screen filter for player over 1s", "clear screen filter for <player> [over <sec>]", "сбросить экранные фильтры игрока", "clear screen filter reset");
        eff("create structure \"$0\" from 0 60 0 to 3 64 0", "create structure \"<id>\" from <p1> to <p2> [anchor <pos>]", "захватить блоки (включая NBT сундуков/Geo) в плавную движущуюся конструкцию", "create structure door elevator platform структура дверь лифт");
        eff("move structure \"$0\" by 0 10 0 speed 3.0 easing smooth and place", "move structure \"<id>\" to <лок|~dx ~dy ~dz> | by <dx dy dz> over <time> | speed <бл/с> [easing smooth] [and place]", "плавно переместить лифт/дверь с твёрдой коллизией, подъёмом/спуском игроков и мгновенной установкой блоков", "move structure door elevator platform by speed easing place лифт дверь");
        eff("rotate structure \"$0\" by 90 around y over 1.5s easing ease_in_out and place", "rotate structure \"<id>\" by <deg> [around x|y|z] over <time> | speed <град/с> [and place]", "плавно повернуть конструкцию (с переносом игроков)", "rotate structure door gate speed place");
        eff("place structure \"$0\"", "place structure \"<id>\"", "вернуть реальные блоки конструкции на место", "place structure конструкция");
        eff("remove structure \"$0\"", "remove structure \"<id>\" [place]", "удалить движущуюся конструкцию (с place — поставить блоки)", "remove delete structure конструкция");
        eff("stop structure \"$0\"", "stop structure \"<id>\"", "остановить движение/вращение конструкции на месте", "stop pause freeze structure конструкция дверь лифт");
        eff("mount player in last spawned entity at seat \"driver\"", "mount <rider> in <vehicle> [at seat <id|name> | as driver|passenger]", "посадить на конкретное место транспорта", "mount seat vehicle driver passenger машина место");
        eff("dismount seat \"passenger\" from last spawned entity", "dismount seat <spec> from <vehicle>", "высадить пассажира с указанного места", "dismount seat vehicle");
        eff("set driver of last spawned entity to player", "set driver of <vehicle> to <player>", "назначить водителя транспорта", "set driver vehicle");

        // Голограммы, Боссбары, Скорборд, Команды, LuckPerms
        eff("create hologram \"$0\" text \"&eТекст\" at player scale 1.2", "create hologram \"<id>\" text \"...\" at <лок>", "3D-голограмма", "create move remove clear hologram");
        eff("create bossbar \"$0\" title \"&cБосс\" color red progress 100 for all players", "create bossbar \"<id>\" title \"...\"", "полоса босса сверху", "create set show hide remove bossbar");
        eff("set scoreboard title \"$0\" for player", "set scoreboard title \"...\" for <цель>", "заголовок скорборда", "set clear scoreboard title line");
        eff("set scoreboard line $0 to \"\" for player", "set scoreboard line <1..15> to \"...\" for <цель>", "строка скорборда", "set scoreboard line");
        eff("execute console command \"$0\"", "execute console command <выражение>", "команда от консоли (поддерживает выражения)", "execute console make player command");
        eff("make console execute command \"$0\"", "make console execute command <выражение>", "команда от консоли (алиас)", "make console execute run command");
        eff("execute command \"$0\" as player", "execute command <выражение> as <цель|console>", "выполнить команду от имени игрока или консоли", "execute run command as player console");
        eff("make player execute command \"$0\"", "make <цель> execute command <выражение>", "команда от имени игрока", "make player execute command");
        eff("sudo player \"$0\"", "sudo <цель> <выражение>", "выполнить команду от имени игрока (сокращение)", "sudo make player execute command");
        eff("auto tab complete: true", "auto tab complete: true|false", "умный авто-таб аргументов команды", "auto tab complete command property автодополнение");
        eff("set tab completions for position $0 to \"\"", "set tab completions [for position N] to ...", "задать варианты Tab на позиции N", "set tab completions position таб автодополнение");
        eff("add $0 to tab completions for position 1", "add <знач | {list::*}> to tab completions [for position N]", "добавить в варианты Tab", "add to tab completions list position таб");
        eff("remove $0 from tab completions for position 1", "remove <знач> from tab completions [for position N]", "убрать вариант из Tab", "remove from tab completions таб");
        eff("clear tab completions", "clear tab completions [for position N]", "очистить подсказки Tab", "clear delete tab completions таб");
        eff("add group \"$0\" to player", "add group \"<группа>\" to <цель>", "LuckPerms группа", "add remove set group grant revoke permission prefix suffix luckperms");

        // Мировые интерактивные 3D-экраны (In-World NanoVG Surfaces — v1.2.6)
        eff("console command \"$0\"", "console command \"<команда>\"", "выполнить команду от консоли (сокр. от execute console command)", "console command execute run консоль команда");
        eff("make player command \"$0\"", "make <цель> command \"<команда>\"", "выполнить команду от имени игрока (сокр. от make ... execute command)", "make player command execute run");
        eff("set block in radius $0 of block to air", "set block[s] in radius <R> of <центр> to <блок> [replacing ...] [cube|sphere|hollow]", "массово заменить блоки в радиусе от блока/игрока/локации", "set block blocks in radius of event-block sphere cube hollow");
        eff("break blocks in radius $0 of block naturally", "break block[s] in radius <R> of <центр> [naturally] [cube|sphere]", "сломать блоки в радиусе (как кирка 3x3)", "break block blocks in radius of event-block naturally");
        eff("create world screen \"$0\" at targeted block facing north size 3x2 resolution 360x240 distance 8 double_sided clickable \"button,list\" click_sound \"minecraft:ui.button.click\":", "create world screen \"<id>\" at <лок> [facing ...] [size WxH] [clickable \"...\"] [click_sound \"...\"]:", "создать интерактивный 3D NanoVG-экран прямо в мире", "create world 3d screen surface panel terminal clickable click_sound мировой 3д экран панель enter_anim");
        eff("create world screen \"$0\" in front of player distance 1.7 facing player size 2.2x1.5 resolution 320x220 clickable \"button,list\" click_sound \"minecraft:ui.button.click\":", "create world screen \"<id>\" in front of player distance <N> facing player ...", "3D-экран перед лицом игрока с фильтром кликов и звуком", "create world 3d screen in front of facing clickable click_sound перед игроком");
        eff("create world screen \"$0\" in front of player distance 3.0 size 2.4x1.4 hologram spin 40 clickable none:", "create world screen \"<id>\" ... hologram spin|billboard|vertical [clickable none]:", "вращающаяся 3D-голограмма в мире", "create world 3d screen hologram spin billboard vertical голограмма");
        eff("create world screen \"$0\" at targeted block facing north size 3x2 camera at 0 70 0 yaw 0 pitch 15 fov 75 fps 15 cam_res 320x200 filter crt label \"CAM-01\"", "create world screen \"<id>\" at <лок> facing <dir> size WxH camera at <X Y Z|лок|npc> [yaw Y] [pitch P] [looking at ...] [fov N] [fps N] [cam_res WxH] [filter crt|nightvision|thermal|gray|none] [label \"...\"]", "живой 3D-монитор / CCTV-камера в мире (Render-to-Texture PiP)", "create world 3d screen camera cctv monitor live pip render texture filter crt nightvision thermal камера монитор");
        eff("create world screen \"$0\" at targeted block facing north size 2x2.5 mirror offset 0 0 0.15 fov 75 fps 20 cam_res 256x320", "create world screen \"<id>\" at <лок> facing <dir> size WxH mirror [offset dx dy dz | camera at X Y Z|лок] [yaw Y] [pitch P] [fov N] [fps N] [cam_res WxH] [filter ...]", "живое 3D-зеркало в мире (авто-отражение, локальное смещение offset или явная точка камеры)", "create world 3d screen mirror reflection offset camera at зеркало отражение камера");
        eff("set camera of world screen \"$0\" to 0 70 0 yaw 90 pitch 15 filter crt label \"CAM-02\"", "set camera of world screen \"<id>\" [element \"<el>\"] to <X Y Z|лок|npc> [yaw Y] [pitch P] [looking at ...] [fov N] [fps N] [filter ...] [label \"...\"]", "переключить камеру или фильтр на 3D-мониторе в реальном времени", "set camera of world 3d screen switch cctv переключить камеру");
        eff("set mirror of world screen \"$0\" offset 0 0 0.15 fov 75 fps 20 filter none", "set mirror of world screen \"<id>\" [element \"<el>\"] [offset dx dy dz | at X Y Z|лок] [fov N] [fps N] [filter ...]", "переключить 3D-монитор в режим живого зеркала (с опциональным смещением/точкой камеры)", "set mirror of world 3d screen offset camera зеркало");
        eff("update world screen \"$0\":", "update world screen \"<id>\":", "обновить элементы мирового 3D-экрана без пересоздания", "update world 3d screen обновить мировой экран");
        eff("set text of world screen \"$0\" element \"\" to \"\"", "set text of world screen \"<id>\" element \"<el>\" to <текст>", "изменить текст элемента на мировом 3D-экране", "set text of world 3d screen element");
        eff("set value of world screen \"$0\" element \"\" to ", "set value of world screen \"<id>\" element \"<el>\" to <знач>", "изменить значение toggle/slider/bar на 3D-экране", "set value of world 3d screen element");
        eff("remove world screen \"$0\"", "remove world screen \"<id>\"", "удалить мировой 3D-экран по ID", "remove delete world 3d screen удалить мировой экран");
        eff("clear all world screens", "clear all world screens", "удалить все мировые 3D-экраны", "clear all world 3d screens");

        // Кастомные GUI-экраны и HUD
        eff("open screen \"$0\" to player:", "open screen \"<Заголовок>\" to <цель>:", "открыть GUI-экран", "open screen gui menu");
        eff("overlay screen \"$0\" on vanilla inventory for player:", "overlay screen \"<id>\" on vanilla <menu> [for <цель>]:", "добавить интерактивный оверлей прямо поверх живого ванильного меню (инвентарь/ESC/сундук/настройки)", "overlay attach screen on to vanilla menu inventory pause options chest оверлей инвентарь");
        eff("remove overlay \"$0\" for player", "remove overlay \"<id>\" [on vanilla <menu>] [for <цель>]", "убрать интерактивный оверлей с ванильного меню", "remove delete overlay vanilla menu убрать оверлей");
        eff("clear vanilla overlays for player", "clear vanilla overlays [for <цель>]", "убрать все оверлеи ванильных меню у игрока", "clear vanilla overlays очистить оверлеи");
        eff("update screen \"$0\" for player:", "update screen [\"...\"] for <цель>:", "обновить элементы GUI", "update screen gui");
        eff("close screen of player", "close screen of <цель>", "закрыть GUI-экран", "close screen gui");
        eff("set text of screen \"$0\" for player to \"\"", "set text of screen \"<id>\" for <цель> to <знач>", "обновить текст в GUI", "set text of screen element");
        eff("set position of screen \"$0\" for player to 0 0", "set position of screen \"<id>\" for <цель> to <X> <Y>", "переместить элемент GUI", "set position move of screen element");
        eff("set size of screen \"$0\" for player to 100 20", "set size of screen \"<id>\" for <цель> to <W> <H>", "размер элемента GUI", "set size of screen element");
        eff("set offset of screen group \"$0\" for player to 0 0", "set offset of screen group \"<группа>\" [for <цель>] to <dX> <dY>", "задать смещение группы GUI", "set offset move screen group drag");
        eff("move screen group \"$0\" for player by 0 0", "move screen group \"<группа>\" [for <цель>] by <dX> <dY>", "сдвинуть группу GUI относительно", "move screen group offset drag");
        eff("set offset of hud \"$0\" for player to 0 0", "set offset of hud [group] \"<группа>\" [for <цель>] to <dX> <dY>", "задать смещение HUD-группы (синхронизация с GUI)", "set offset move hud group drag");
        eff("move hud group \"$0\" for player by 0 0", "move hud group \"<группа>\" [for <цель>] by <dX> <dY>", "сдвинуть HUD-группу относительно", "move hud group offset drag");
        eff("set image of screen \"$0\" for player to \"\"", "set image of screen \"<id>\" for <цель> to \"...\"", "сменить текстуру в GUI", "set image texture of screen");
        eff("set skin of screen \"$0\" for player to \"%player%\"", "set skin of screen \"<id>\" for <цель> to \"...\"", "сменить скин 3D-модели в GUI", "set skin entity spin look of screen");
        eff("set value of screen bar \"$0\" for player to 50", "set value of screen bar \"<id>\" for <цель> to <N>", "значение полосы/контрола GUI", "set value max of screen bar");
        eff("animate screen \"$0\" for player to 0 0 in 5 ticks", "animate screen \"<id>\" for <цель> to <X> <Y> in <N> ticks", "плавная анимация (tween)", "animate tween screen element");
        eff("show screen element \"$0\" to player", "show screen element \"<id>\" to <цель>", "показать скрытый элемент", "show hide enable disable remove screen element");
        eff("hide screen element \"$0\" from player", "hide screen element \"<id>\" from <цель>", "скрыть элемент GUI", "hide screen element");
        eff("gui float \"$0\" at 0 0 color #FACC15 for 20 ticks to player", "gui float \"...\" at <X> <Y> color <#HEX>", "всплывающий текст в GUI", "gui float particle fx");
        eff("gui particle \"spark\" count 10 at 0 0 color #38BDF8 spread 20 to player", "gui particle \"<тип>\" count <N> at <X> <Y>", "частицы поверх GUI", "gui particle spark magic gold fire ice");
        eff("hide hud element \"$0\" for player", "hide hud element \"<id>\" [for <цель>]", "скрыть только один элемент HUD", "hide hud element скрыть элемент");
        eff("show hud element \"$0\" for player", "show hud element \"<id>\" [for <цель>]", "показать скрытый элемент HUD", "show hud element показать элемент");
        eff("update hud \"$0\" for player:", "update hud [\"<группа>\"] for <цель>:", "обновить элементы HUD по id", "update hud обновить худ");
        eff("set image of hud \"$0\" for player to \"texture\"", "set image of hud", "заменить текстуру HUD", "set image texture hud");
        eff("move hud \"$0\" for player to 20 30", "move hud", "переместить элемент HUD", "move hud set position");
        eff("set size of hud \"$0\" for player to 24 24", "set size of hud", "изменить размер элемента HUD", "set size hud");
        eff("set scale of hud \"$0\" for player to 1.5", "set scale of hud", "масштаб элемента HUD", "set scale hud");
        eff("set rotation of hud \"$0\" for player to 45", "set rotation of hud", "поворот элемента HUD", "set rotation hud");
        eff("set item of hud \"$0\" for player to minecraft:apple 2", "set item of hud", "заменить предмет в слоте HUD", "set item slot hud");
        eff("set value of hud bar \"$0\" for player to 50", "set value of hud bar", "значение полосы HUD", "set value hud bar");
        eff("create hud \"$0\" for player:", "create hud \"<группа>\" for <цель>:", "постоянный HUD на экране", "create show hide remove clear hud hide vanilla");
        eff("create hud \"$0\" for player on_look any range 8 above_target:", "create hud \"<группа>\" [for <цель>] on_look <block|player|entity|npc|location|any> [\"<фильтр>\"|<X Y Z>] [range <R>] [radius <r>] [above_target [offset <Y>]]:", "клиентский Look-HUD при наведении прицела (0 мс показ + живые переменные сервера)", "create hud on_look look inspect card tooltip above_target block player entity npc location взгляд карточка");
        eff("hide vanilla $0 for player", "hide vanilla <hotbar|vitals|health|food|armor|air|experience|crosshair|bossbar|scoreboard|debug|resource_overlay|portal|vignette|sleep_fade|spyglass|helmet|frostbite|hud|all> for <цель>", "скрыть часть ванильного HUD или оверлей загрузки", "hide show vanilla hud hotbar vitals debug f3 resource_overlay loading_overlay portal vignette");
        eff("show vanilla $0 for player", "show vanilla <hotbar|vitals|debug|resource_overlay|hud|all> for <цель>", "вернуть скрытую часть ванильного HUD", "show restore vanilla hud hotbar vitals debug resource_overlay");
        eff("animate hud \"$0\" for player to 0 0 alpha 1.0 scale 1.0 in 8 ticks ease_out", "animate hud [group] \"<id>\" [for <цель>] [to <X> <Y>] [alpha <A>] [scale <S>] [in <N> ticks]", "плавная 60+ FPS анимация HUD (tween)", "animate tween hud group alpha scale rotate bounce ease_out");
        eff("set waypoint \"$0\" for player at 0 70 0 text \"&eТочка\" line \"&7%distance%м\" icon \"pin\" icon_size 18x18 font_size 10 color #FACC15 bg #AA0A0E17 border #38BDF8 radius 4 near_fade 4 beam beam_color #38BDF8 anim bob text_anim wave anim_speed 1.0 anim_strength 1.0 clamp_edge persistent", "set waypoint \"<id>\" [for <цель>] at <лок> [text/line] [distance_text] [icon/icon_size] [font/font_size] [bg/border] [near_fade <R>] [beam [beam_color #HEX] | no_beam] [anim] [text_anim] [anim_speed] [anim_strength] [persistent]", "3D-маркер мира со шрифтом, строками, иконкой, лучом, анимациями маркера/текста и затемнением при подходе", "set create remove clear waypoint waypoints навигатор метка persistent font icon_size beam beam_color near_fade distance_text anim text_anim anim_speed anim_strength neon_border shimmer scanline");
        eff("remove waypoint \"$0\" for player", "remove waypoint \"<id>\" [for <цель>]", "удалить 3D-маркер", "remove clear waypoints");
        eff("loop waypoints in radius 5 of player:", "loop [all] waypoints [of <цель>] [in radius <R> of <центр>]:", "перебрать вейпоинты в радиусе (%loop-waypoint%, %loop-distance%)", "loop waypoints in radius of player вейпоинты метки радиус");
        eff("vignette for player color #99DC2626 intensity 1.0 pulse 1.5", "vignette [for <цель>] color <#HEX> [intensity <0..2>] [pulse <скорость>]", "полноэкранная виньетка (кровь/холод/пульс)", "vignette clear vignette overlay виньетка");
        eff("clear vignette for player", "clear vignette [for <цель>]", "убрать виньетку", "clear hide vignette");
        eff("flash screen for player color #CCFFFFFF in 10 ticks", "flash screen [for <цель>] [color <#HEX>] [in <N> ticks]", "вспышка экрана с затуханием", "flash screen overlay вспышка");
        eff("shake hud for player intensity 5 in 10 ticks", "shake hud [for <цель>] [intensity <px>] [in <N> ticks]", "тряска интерфейса HUD при уроне/взрыве", "shake hud trauma тряска");
        eff("show hitmarker for player color #FFFFFF in 7 ticks", "show hitmarker [for <цель>] [color <#HEX>] [crit] [in <N> ticks]", "анимированный хитмаркер вокруг прицела", "show hitmarker crit хитмаркер");
        eff("show damage indicator for player from attacker in 18 ticks", "show damage indicator [for <цель>] from <источник> [in <N> ticks]", "дуга направления полученного урона", "show damage indicator arc направление урона");
        eff("set crosshair for player style tactical color #38BDF8 size 5 gap 3 dynamic", "set crosshair [for <цель>] [cross|dot|circle|tactical] [dynamic]", "кастомный динамический прицел", "set reset crosshair прицел");
        eff("reset crosshair for player", "reset crosshair [for <цель>]", "вернуть стандартный прицел", "reset clear crosshair");

        // Регионы и Лут-таблицы (v1.4.3)
        eff("set flag \"$0\" of region \"spawn\" to false", "set flag \"<pvp|break|place|interact|damage|fall_damage|hunger|mob_spawn|explosions|item_drop|item_pickup|entry>\" of region \"<id>\" to true|false", "изменить флаг региона в рантайме", "set flag of region zone pvp break place build регион флаг");
        eff("show region boundaries for player", "show region boundaries [of \"<id>\"] [for <цель>]", "включить 3D-подсветку границ регионов", "show region zone boundaries borders 3d показать границы регионов");
        eff("hide region boundaries for player", "hide region boundaries [for <цель>]", "скрыть 3D-подсветку границ регионов", "hide region zone boundaries borders скрыть границы регионов");
        eff("give loot \"$0\" to player", "give loot \"<id>\" to <игрок> [rolls <N>]", "выдать игроку случайный дроп из define loot", "give loot table crate drop выдать лут");
        eff("drop loot \"$0\" at player", "drop loot \"<id>\" at <локация|цель> [rolls <N>]", "выбросить дроп из define loot в мир", "drop loot table crate выбросить лут");
        eff("fill chest at targeted block with loot \"$0\" clear", "fill chest at <лок|targeted block> with loot \"<id>\" [rolls <N>] [clear]", "заполнить сундук/контейнер предметами из define loot", "fill chest container with loot table сундук лут");

        // Динамические прожекторы / фонарики (Spotlights — без шейдеров!)
        eff("attach spotlight \"$0\" to player color #FFF4D6 range 22 angle 34 intensity 1.25 beam", "attach spotlight \"<id>\" to <игрок|сущность> [body] [color #HEX] [range R] [angle A] [intensity I] [beam] [offset dx dy dz]", "привязать направленный фонарик/прожектор к взгляду или корпусу", "attach spawn spotlight flashlight headlamp beam прожектор фонарик фара луч");
        eff("spawn spotlight \"$0\" at player yaw 0 pitch 25 color #38BDF8 range 28 angle 30 beam spin 35", "spawn spotlight \"<id>\" at <лок> [yaw Y] [pitch P] [color #HEX] [range R] [angle A] [intensity I] [beam] [spin S] [flicker F]", "создать направленный прожектор в мире (вращение, мерцание, стены)", "spawn create spotlight searchlight light beam spin flicker прожектор свет");
        eff("set spotlight \"$0\" color to #FF4444", "set spotlight \"<id>\" color|range|angle|intensity|yaw|pitch|spin|flicker|beam to <знач>", "изменить параметры прожектора на лету", "set spotlight color range angle intensity beam прожектор");
        eff("move spotlight \"$0\" to player", "move spotlight \"<id>\" to <лок> [yaw Y] [pitch P]", "переместить прожектор", "move spotlight прожектор");
        eff("remove spotlight \"$0\"", "remove spotlight \"<id>\"", "удалить прожектор", "remove delete spotlight прожектор");
        eff("clear spotlights", "clear spotlights [for <цель>]", "удалить все прожекторы", "clear all spotlights прожекторы");

        // Наклейки / Декали на поверхностях (Decals)
        eff("place decal \"$0\" texture \"minecraft:textures/block/cracked_stone_bricks.png\" at targeted block face up size 1.5", "place decal \"<id>\" texture \"<путь>\" at <лок|targeted block> [face up|down|north|south|east|west] [size W [x H]] [rotation D] [color #HEX] [alpha A] [emissive] [duration 30s] [persistent]", "наклеить PNG-декаль на грань любого блока без замены блока", "place spawn decal sticker graffiti blood bullet hole poster декаль наклейка граффити");
        eff("remove decal \"$0\"", "remove decal \"<id>\"", "удалить декаль по ID", "remove delete decal декаль наклейка");
        eff("remove decals in radius $0 of player", "remove decals in radius <R> of <лок|цель>", "очистить декали в радиусе", "remove clear decals in radius декали");
        eff("clear decals", "clear decals [for <цель>]", "удалить все декали", "clear all decals декали");

        // ИИ и патрулирование для NPC и мобов
        eff("set ai of npc \"$0\" to \"guard_ai\"", "set ai of <сущность|npc \"id\"> to \"<ai_id>\" [patrol \"<patrol_id>\"]", "назначить профиль ИИ (зрение, слух, патруль, двери, анимации) NPC или мобу", "set ai profile npc mob entity patrol ии патруль");
        eff("set patrol of npc \"$0\" to \"guard_route\"", "set patrol of <сущность|npc \"id\"> to \"<patrol_id>\"", "назначить маршрут патрулирования NPC или мобу", "set patrol route npc mob entity патруль маршрут");
        eff("set ai state of npc \"$0\" to investigate", "set ai state of <сущность|npc \"id\"> to idle|patrol|investigate|chase|attack|flee|return", "принудительно сменить состояние ИИ", "set ai state fsm npc mob состояние ии");
        eff("set ai target of npc \"$0\" to player", "set ai target of <сущность|npc \"id\"> to <сущность|none>", "задать или сбросить цель ИИ", "set ai target npc mob цель ии");
        eff("clear ai of npc \"$0\"", "clear ai of <сущность|npc \"id\">", "отключить ИИ и патруль у NPC/моба", "clear remove stop ai npc mob отключить ии");
        eff("make npc \"$0\" investigate player", "make <сущность|npc \"id\"> investigate <лок|цель>", "отправить NPC/моба проверить точку/источник шума", "make ai npc mob investigate осмотреть проверить");
        eff("notify ai sound at player radius $0", "notify ai sound at <лок|цель> radius <R>", "поднять шум — все ИИ (NPC и мобы) в радиусе слуха пойдут проверять", "notify ai sound noise alert звук шум тревога ии");
        eff("add patrol point player wait 3s to \"$0\"", "add patrol point <X Y Z | loc> [wait 3s] [look yaw pitch] to \"<patrol_id>\"", "динамически добавить точку к маршруту патрулирования", "add patrol point waypoint маршрут точка");
        eff("clear patrol \"$0\"", "clear patrol \"<patrol_id>\"", "удалить/очистить маршрут патрулирования", "clear remove patrol маршрут");

        // Видимость неймтегов и теней игроков/сущностей (v1.5.9)
        eff("hide nametag of $0", "hide nametag [of <игрок|сущность>] [from <зритель|all players>]", "скрыть неймтег (имя над головой) игрока или сущности", "hide nametag nameplate ник имя над головой скрыть");
        eff("show nametag of $0", "show nametag [of <игрок|сущность>] [for <зритель|all players>]", "показать неймтег игрока или сущности", "show nametag nameplate ник имя над головой показать");
        eff("hide all player nametags", "hide all [player] nametags [from <зритель>]", "скрыть неймтеги всех игроков (или всех сущностей)", "hide all player nametags скрыть все ники неймтеги");
        eff("show all player nametags", "show all [player] nametags [for <зритель>]", "вернуть отображение всех неймтегов", "show all player nametags показать все ники неймтеги");
        eff("hide shadow of $0", "hide shadow [of <игрок|сущность>] [from <зритель|all players>]", "скрыть тень под ногами игрока или сущности", "hide shadow shadows тень скрыть");
        eff("show shadow of $0", "show shadow [of <игрок|сущность>] [for <зритель|all players>]", "показать тень игрока или сущности", "show shadow shadows тень показать");
        eff("hide all player shadows", "hide all [player] shadows [from <зритель>]", "скрыть тени всех игроков (или всех сущностей)", "hide all player shadows скрыть все тени");
        eff("hide nametag and shadow of $0", "hide nametag and shadow [of <игрок|сущность>] [from <зритель>]", "скрыть сразу и неймтег, и тень игрока/сущности", "hide nametag and shadow ник тень скрыть");
        eff("show nametag and shadow of $0", "show nametag and shadow [of <игрок|сущность>] [for <зритель>]", "показать сразу и неймтег, и тень", "show nametag and shadow ник тень показать");
        eff("reset nametag and shadow of $0", "reset nametag|shadow|nametag and shadow [of <игрок|сущность>]", "сбросить правила видимости неймтегов и теней", "reset nametag shadow сброс видимости");

        // Повороты и арифметика свойств игрока/сущностей (v1.5.8)
        eff("set pitch of player to $0", "set pitch of <игрок|сущность> to <угол>", "установить вертикальный угол взгляда (pitch)", "set pitch of player entity поворот взгляд");
        eff("set yaw of player to $0", "set yaw of <игрок|сущность> to <угол>", "установить горизонтальный угол поворота (yaw + тело)", "set yaw of player entity поворот тело");
        eff("add $0 to max health of player", "add|subtract|multiply|divide <число> to|from|by <свойство> of <игрок|сущность>", "прямая арифметика любого числового свойства (health, max health, food, speed, xp...)", "add remove subtract multiply divide max health food speed armor property свойство");
        eff("set mirror of world screen \"$0\" offset 0 0 0.15 fps 30 res 512x512", "set mirror of world screen \"<id>\" [offset dx dy dz | camera at X Y Z] [fps 1..60] [res WxH] [filter ...]", "переключить 3D-экран в режим зеркала с настройкой камеры, FPS и разрешения", "set mirror world screen perspective offset fps res зеркало");
        eff("set camera of world screen \"$0\" to 0 70 0 yaw 0 pitch 15 fps 30 res 512x320", "set camera of world screen \"<id>\" to <X Y Z|лок|npc> [looking at ...] [fov/fps/res/filter]", "переключить камеру на 3D-экране в реальном времени", "set camera world screen perspective cctv fps res камера");

        // ==================== УСЛОВИЯ (if ...:) ====================
        cond("{$0} is set", "{переменная} is set", "переменная задана", "is set not variable");
        cond("{$0} is not set", "{переменная} is not set", "переменная пуста", "is not set null");
        cond("{$0::*} is empty", "{список::*} is empty", "список пуст", "list is empty not");
        cond("{$0::*} contains ", "{список::*} contains <знач>", "значение есть в списке", "list contains does not contain");
        cond("{$0::*} has key ", "{список::*} has key <ключ>", "ключ есть в списке", "list has key index");
        cond("waypoint \"$0\" is in radius 5 of player", "waypoint \"<id>\" [for <цель>] is [not] in radius <R> of <центр>", "проверить вейпоинт в радиусе", "waypoint exists in radius within distance метка вейпоинт радиус");
        cond("player has waypoint \"$0\" in radius 5", "<цель> has [no] waypoint [\"<id>\"] [in radius <R> [of <центр>]]", "есть ли у игрока вейпоинт (рядом или вообще)", "player has waypoint in radius метка вейпоинт");
        cond("there is waypoint \"$0\" in radius 5 of player", "there is [no] waypoint [\"<id>\"] [in radius <R> of <центр>]", "существует ли вейпоинт в радиусе", "there is waypoint in radius метка вейпоинт");
        cond("player is leashed", "<сущность/игрок> is leashed", "привязан ли поводком", "is not leashed tethered поводок");
        cond("targeted entity is leashed", "targeted entity is leashed", "моб в прицеле на поводке", "targeted entity player is leashed");
        cond("player is sneaking", "player is sneaking", "игрок крадётся (Shift)", "player is sneaking crouching");
        cond("player is sprinting", "player is sprinting", "игрок бежит", "player is sprinting");
        cond("player is walking", "player is walking", "игрок идёт (обычная ходьба, не бег)", "player is walking walk ходьба идёт");
        cond("player is moving", "player is moving", "игрок/сущность движется (ходьба, бег, полёт...)", "player is moving движется движение");
        cond("player is flying", "player is flying", "игрок летит", "player is flying gliding swimming sleeping alive burning op");
        cond("player is op", "player is op", "оператор сервера", "player is op permission");
        cond("player is online", "<цель> is online", "игрок в сети", "player is online offline banned");
        cond("player is holding $0", "player is holding <предмет>", "держит предмет в руке", "player is holding tool hand");
        cond("player has $0", "player has <предмет>", "предмет есть в инвентаре", "player has item inventory");
        cond("player has permission \"$0\"", "player has permission <0..4 | \"узел\">", "проверка прав / LuckPerms", "player group has permission");
        cond("player has screen \"$0\" open", "player has screen [\"...\"] open", "открыт ли GUI-экран", "player has screen open in gui");
        cond("player is in world $0", "player is in world overworld|the_nether|...", "проверка измерения", "player is in world creative survival group");
        cond("targeted entity is set", "targeted entity is set", "есть ли сущность в прицеле", "targeted clicked entity player block is set");
        cond("raycast hit", "raycast hit [entity|block]", "попал ли последний 3D raycast во что-либо", "raycast hit missed блок сущность луч");
        cond("raycast hit entity", "raycast hit entity", "попал ли 3D raycast в сущность/игрока", "raycast hit entity попадание в моба игрока");
        cond("raycast hit block", "raycast hit block", "попал ли 3D raycast в блок", "raycast hit block попадание в блок");
        cond("player is riding", "<игрок/сущность> is [not] riding", "сидит ли игрок верхом на транспорте/блоке", "player entity is riding mounted верхом в машине");
        cond("player is driver", "<игрок> is [not] driver", "является ли игрок водителем транспорта", "player is not driver vehicle seat водитель машина");
        cond("player is passenger", "<игрок> is [not] passenger", "является ли игрок пассажиром транспорта", "player is not passenger vehicle seat пассажир машина");
        cond("last spawned entity has free seat", "<транспорт> has [no] free seat", "есть ли свободное место в многоместном транспорте", "entity vehicle has free seat место машина транспорт");
        cond("targeted entity has free seat", "targeted entity has [no] free seat", "есть ли свободное место в транспорте под прицелом", "targeted entity vehicle has free seat место машина");
        cond("world \"$0\" exists", "world \"<имя>\" exists", "существует и загружено ли измерение", "world dimension exists мир существует");
        cond("schematic \"$0\" exists", "schematic \"<имя>\" exists", "есть ли файл .nbt схематики на диске", "schematic exists схематика существует");
        cond("world screen \"$0\" exists", "world screen \"<id>\" exists", "активен ли мировой 3D-экран с таким ID", "world screen exists 3d экран");
        cond("structure \"$0\" is moving", "structure \"<id>\" is [not] moving", "движется/вращается ли сейчас конструкция", "structure is moving лифт дверь конструкция");
        cond("structure \"$0\" is not moving", "structure \"<id>\" is not moving", "стоит ли конструкция на месте", "structure is not moving stopped конструкция");
        cond("structure \"$0\" exists", "structure \"<id>\" exists | does not exist", "существует ли созданная движущаяся конструкция", "structure exists конструкция дверь лифт");
        cond("structure \"$0\" does not exist", "structure \"<id>\" does not exist", "не создана ли ещё движущаяся конструкция", "structure does not exist конструкция дверь лифт");
        cond("targeted block has data \"$0\"", "targeted block | block at <лок> has data [\"<ключ>\"]", "привязаны ли кастомные данные к блоку", "targeted block at has data данные блока");
        // PlayerAnimatorAPI условия
        cond("player animation \"$0\" exists", "player animation \"<id>\" exists", "существует ли PlayerAnimator-анимация в ресурсах", "player animation exists playeranimator анимация игрока");
        cond("player is playing player animation \"$0\"", "<игрок> is [not] playing [player] animation [\"<id>\"]", "проигрывается ли анимация PlayerAnimator на игроке", "player is playing animation playeranimator анимация игрока");
        cond("player animation \"$0\" of player has finished", "player animation [\"<id>\"] of <игрок> is playing | has started | has finished", "состояние PlayerAnimator-анимации игрока", "player animation of has started finished ended playeranimator");
        // GeckoLib (geo) условия — отдельный синтаксис
        cond("targeted entity is playing geo animation \"$0\"", "<сущность> is [not] playing geo animation [\"<name>\"]", "проигрывается ли GeckoLib-анимация у 3D-моба", "entity is playing geo animation geckolib моб");
        cond("geo entity animation \"$0\" of event-entity has finished", "geo entity animation [\"<name>\"] of <сущность> is playing | has started | has finished", "состояние GeckoLib-анимации 3D-сущности", "geo entity mob animation of has started finished geckolib");
        cond("geo block animation \"$0\" of targeted block is playing", "geo block animation [\"<name>\"] of <блок> is playing | has started | has finished", "состояние GeckoLib-анимации 3D-блока", "geo block animation of playing started finished geckolib");
        cond("geo item animation \"$0\" of player is playing", "geo item animation [\"<name>\"] of <игрок> [offhand] is playing | has started | has finished", "состояние GeckoLib-анимации 3D-предмета в руке", "geo item animation of playing started finished geckolib");
        cond("geo prop \"$0\" animation of player is playing", "[geo] prop \"<слот>\" animation [\"<name>\"] of <сущность> is playing | has started | has finished", "состояние GeckoLib-анимации 3D-пропа (attach prop)", "geo prop animation of playing started finished geckolib аттач проп");
        cond("player is downloading resources", "<игрок> is [not] downloading resources", "скачивает ли игрок серверные ресурсы прямо сейчас", "player is downloading resources assets скачивает ресурсы");
        cond("player is reloading resources", "<игрок> is [not] reloading resources", "перезагружает ли клиент игрока ресурспаки Minecraft", "player is reloading resources pack packs перезагружает ресурсы");
        cond("player has loaded resources", "<игрок> has [not] loaded resources", "готовы ли серверные ресурсы у игрока", "player has loaded resources ready ресурсы загружены");
        cond("player is in region \"$0\"", "<цель|локация> is [not] in region \"<id>\"", "находится ли игрок/точка внутри региона", "player is in region zone внутри региона зона");
        cond("player is in any region", "<цель|локация> is [not] in any region", "находится ли игрок/точка в каком-либо регионе", "player is in any region zone регион");
        cond("region \"$0\" allows \"pvp\"", "region \"<id>\" allows|denies \"<флаг>\"", "разрешён или запрещён флаг в регионе", "region allows denies flag pvp break place регион флаг");
        cond("spotlight \"$0\" exists", "spotlight \"<id>\" exists | does not exist", "активен ли прожектор с таким ID", "spotlight exists прожектор фонарик");
        cond("decal \"$0\" exists", "decal \"<id>\" exists | does not exist", "существует ли декаль с таким ID", "decal exists декаль наклейка");
        cond("npc \"$0\" can see player", "<сущность|npc \"id\"> can [not] see <цель>", "видит ли NPC/моб цель в своём конусе зрения без стен", "can see line of sight vision fov ai npc mob видит зрение");
        cond("targeted entity has ai", "<сущность|npc \"id\"> has [no] ai", "управляется ли NPC/моб профилем ScriptCraft ИИ", "has ai profile patrol npc mob имеет ии");
        cond("player is looking at block \"$0\"", "<игрок> is [not] looking at block|player|entity|npc|location|any [\"<фильтр>\"] [range <R>]", "проверяет на какую цель смотрит игрок (из клиентского Look-трекера)", "player is looking at block player entity npc location any смотрит взгляд");
        cond("player is looking at player", "<игрок> is [not] looking at player [\"<ник>\"] [range <R>]", "смотрит ли игрок на другого игрока", "player is looking at player смотрит на игрока");
        cond("player is looking at npc \"$0\"", "<игрок> is [not] looking at npc [\"<id>\"] [range <R>]", "смотрит ли игрок на NPC", "player is looking at npc смотрит на нпс");
        cond("player has hud \"$0\"", "<игрок> has [no] hud [\"<id>\"]", "проверяет открыт ли у игрока конкретный (или любой) HUD", "player has hud open худ открыт");
        cond("keybind \"$0\" is pressed", "keybind \"<id>\" is [not] pressed [by <игрок>]", "зажата ли пользовательская/ванильная/модовая клавиша (define keybind)", "keybind is pressed held клавиша бинд");
        cond("nametag of player is hidden", "nametag of <игрок|сущность> is [not] hidden|visible [for <зритель>]", "скрыт ли неймтег над головой игрока или сущности", "nametag of is hidden visible ник скрыт");
        cond("shadow of player is hidden", "shadow of <игрок|сущность> is [not] hidden|visible [for <зритель>]", "скрыта ли тень под игроком или сущностью", "shadow of is hidden visible тень скрыта");

        // ==================== ВЫРАЖЕНИЯ (Expressions) ====================
        expr("player's world", "измерение игрока (minecraft:overworld)", "player's world dimension мир");
        expr("player's world name", "короткое имя мира (overworld)", "player's world name мир");
        expr("player's biome", "биом игрока (minecraft:plains)", "player's biome биом");
        expr("player's armor", "очки брони игрока", "player's armor armour броня");
        expr("player's offhand", "предмет во второй руке", "player's offhand off-hand");
        expr("player's helmet", "шлем на игроке", "player's helmet chestplate leggings boots броня");
        expr("player's velocity", "вектор скорости игрока", "player's velocity motion speed");
        expr("player's look vector", "вектор направления взгляда", "player's look view direction vector");
        expr("player's eye location", "локация глаз игрока", "player's eye head location");
        expr("player's facing", "сторона света (north/south/east/west)", "player's facing direction");
        expr("player's display name", "отображаемое имя", "player's display name");
        expr("player's selected slot", "активный слот хотбара (0..8)", "player's selected hotbar empty slots");
        expr("player's light level", "уровень освещения (0..15)", "player's light level block sky");
        expr("victim's health", "здоровье жертвы (игрока или моба)", "victim's attacker's health world location type");
        expr("targeted entity's type", "тип сущности в прицеле", "targeted entity's type health location");
        expr("name of player's tool", "имя предмета в руке", "name lore durability amount max custom model data of player's tool");
        expr("durability of player's tool", "остаток прочности предмета", "durability damage max durability of player's tool");
        expr("amount of $0 in player's inventory", "amount of <предмет> in player's inventory", "кол-во предметов в инвентаре", "amount count of item in player's inventory");
        expr("distance between player and $0", "distance between <A> and <B>", "расстояние в блоках", "distance between player targeted block location");
        expr("block at $0", "block at <локация>", "id блока в точке", "block highest y at location vector");
        expr("camouflage of targeted block", "камуфляж динамического блока (или none)", "camouflage mimic disguise of targeted block at");
        expr("parent block of loop-block", "ID исходного блока для geo_collider (или самого блока)", "parent block geo_collider auto hitbox ParentBlock of loop-block targeted clicked");
        expr("parent location of loop-block", "локация исходного блока для geo_collider (или самого блока)", "parent location pos geo_collider auto hitbox ParentPos of loop-block targeted clicked");
        expr("nbt \"ParentBlock\" of loop-block", "NBT-тег ParentBlock у geo_collider (ID исходного блока)", "nbt ParentBlock ParentFacing ParentX ParentY ParentZ geo_collider loop-block targeted block");
        expr("redstone power of targeted block", "текущий редстоун-сигнал блока (0..15)", "redstone power signal of targeted block at");
        expr("facing of targeted block", "направление блока (north/south/east/west...)", "facing direction of targeted block at");
        expr("roll of targeted block", "крен блока вокруг оси (0..3)", "roll of targeted block at");
        expr("property \"$0\" of targeted block", "значение свойства блока", "property state properties of targeted block at");
        expr("properties of targeted block", "все свойства состояния блока (k=v,...)", "properties state of targeted block at");
        expr("tps", "текущий TPS сервера (до 20.0)", "tps mspt server max online players motd");
        expr("time of world", "игровое время мира (0..24000)", "time formatted hhmm day weather difficulty seed of world");
        expr("weather of world", "погода (clear / rain / thunder)", "weather of world");
        expr("unix time", "UNIX-время в секундах", "unix time now timestamp system millis");
        expr("spotlights", "список ID активных прожекторов", "spotlights list spotlight count прожекторы");
        expr("spotlight count", "количество активных прожекторов", "spotlight count прожекторы");
        expr("decals", "список ID установленных декалей", "decals list decal count декали наклейки");
        expr("decal count", "количество установленных декалей", "decal count декали наклейки");
        expr("ai state of targeted entity", "текущее состояние ИИ (idle/patrol/investigate/chase/attack/flee/return)", "ai state of npc mob entity состояние ии");
        expr("ai patrol of targeted entity", "ID активного маршрута патрулирования сущности", "ai patrol route of npc mob entity патруль");
        expr("ai target of targeted entity", "текущая цель ИИ (сущность/игрок)", "ai target of npc mob entity цель ии");
        expr("ai waypoint of targeted entity", "номер текущей точки маршрута патрулирования", "ai waypoint index of npc mob entity точка патруля");
        expr("vanilla menu of player", "ID текущего открытого ванильного меню игрока (inventory, pause, options, chest...)", "vanilla menu screen of player ванильное меню инвентарь");
        expr("looked block of player", "ID блока, на который смотрит игрок (с учётом geo_collider)", "looked look target block of player блок в прицеле взгляд");
        expr("looked parent_block of player", "исходный ID блока (ParentBlock) для geo_collider в прицеле", "looked parent_block parent block geo_collider of player");
        expr("looked entity of player", "сущность, на которую смотрит игрок", "looked look target entity mob of player сущность в прицеле");
        expr("looked player of player", "игрок, на которого смотрит игрок", "looked look target player of player игрок в прицеле");
        expr("looked npc of player", "ID NPC, на которого смотрит игрок", "looked look target npc of player нпс в прицеле");
        expr("looked location of player", "точные координаты цели в прицеле игрока", "looked look target location pos of player координаты прицел");
        expr("looked distance of player", "расстояние до цели в прицеле игрока", "looked look target distance dist of player дистанция прицел");
        expr("looked name of player", "имя цели в прицеле (ник / имя моба / название блока)", "looked look target name of player имя цели прицел");
        expr("looked kind of player", "тип цели в прицеле (block / player / entity / npc / location / none)", "looked look target kind type id facing hp max_hp of player");
        expr("health of player", "текущее HP (число)", "health hp of player");
        expr("max health of player", "максимум HP", "max health of player");
        expr("food level of player", "сытость (0..20)", "food level hunger saturation of player");
        expr("xp level of player", "уровень опыта", "xp level experience of player");
        expr("walk speed of player", "скорость ходьбы", "walk fly speed of player");
        expr("gamemode of player", "режим игры (текст)", "gamemode game mode of player");
        expr("world of player", "id мира игрока", "world dimension of player");
        expr("name of player", "ник игрока", "name uuid ping of player");
        expr("uuid of player", "UUID игрока", "uuid of player");
        expr("uuid of targeted entity", "UUID сущности в прицеле", "uuid of targeted last spawned entity");
        expr("uuid of last spawned entity", "UUID последней созданной сущности", "uuid of last spawned entity");
        expr("player's tool", "предмет в основной руке", "player's tool held item");
        expr("location of player", "локация игрока", "location x y z yaw pitch of player");
        expr("yaw of player", "горизонтальный поворот взгляда (-180..180)", "yaw rotation look of player entity поворот");
        expr("pitch of player", "вертикальный наклон взгляда (-90..90)", "pitch rotation look of player entity наклон");
        expr("body yaw of player", "поворот тела (торса) сущности/игрока", "body yaw body_yaw torso rotation of player entity тело");
        expr("head yaw of player", "поворот головы сущности/игрока", "head yaw head_yaw rotation of player entity голова");
        expr("location($0, 64, 0)", "location(x, y, z [, world])", "создать локацию", "location at coords world");
        expr("vector($0, 0, 0)", "vector(x, y, z)", "3D-вектор смещения/скорости", "vector ~~vector offset");
        expr("^^^vector($0, 0, 2)", "^^^vector(вбок, вверх, вперёд)", "локальный вектор взгляда (аналог ^ ^ ^ в Minecraft)", "vector local look ^^^ смещение взгляд перед");
        expr("in front of player distance $0", "in front of <цель> [distance <N>]", "точка прямо перед взглядом цели", "in front of behind distance перед игроком");
        expr("targeted block", "id блока в прицеле", "targeted block location of");
        expr("targeted entity", "тип сущности в прицеле", "targeted entity player location");
        expr("targeted player", "игрок в прицеле", "targeted player");
        expr("last spawned entity", "последняя созданная сущность", "last spawned entity");
        expr("clicked entity", "кликнутая сущность", "clicked entity player block");
        expr("raycast hit entity", "сущность, в которую попал 3D raycast (цель или id)", "raycast hit entity цель попадания");
        expr("raycast hit location", "точная 3D-точка попадания луча raycast", "raycast hit location point точка попадания");
        expr("raycast hit bone", "зона попадания raycast (head / body / left_arm / right_arm / legs)", "raycast hit bone head headshot зона кость голова");
        expr("raycast hit block", "блок, в который попал raycast", "raycast hit block face distance");
        expr("vehicle of player", "транспорт/сущность, на которой сидит игрок", "vehicle mount of player машина транспорт");
        expr("vehicle speed of player", "текущая скорость транспорта игрока (блоков/сек)", "vehicle speed of player скорость машины");
        expr("driver of last spawned entity", "driver of <транспорт>", "текущий водитель многоместного транспорта", "driver of vehicle entity водитель машина");
        expr("passengers of last spawned entity", "passengers of <транспорт>", "список пассажиров многоместного транспорта", "passengers of vehicle entity пассажиры машина");
        expr("seat of player", "seat of <игрок>", "имя/индекс места, на котором сидит игрок", "seat of player vehicle место машина");
        expr("free seats of last spawned entity", "free seats of <транспорт>", "количество свободных мест в транспорте", "free seats of vehicle entity свободные места машина");
        expr("scale of player", "базовый масштаб сущности/игрока", "scale visual scale of player entity масштаб размер");
        expr("visual scale of player", "визуальный масштаб модели сущности/игрока", "visual scale of player entity визуальный размер");
        expr("reach of player", "дальность рук игрока в блоках", "reach of player дальность");
        expr("gravity of player", "текущая гравитация игрока/сущности", "gravity step height of player гравитация");
        expr("step height of player", "высота авто-шага игрока/сущности", "step height of player шаг");
        expr("block data \"$0\" at targeted block", "block data \"<ключ>\" at <targeted block | лок>", "прочитать данные, привязанные к блоку", "block data at targeted block данные блока");
        expr("slot $0 of targeted block", "slot <0..53> of <targeted block | block at лок>", "предмет в слоте инвентаря блока", "slot of targeted block inventory слот блока");
        expr("value of world screen \"$0\" element \"\"", "value of world screen \"<id>\" element \"<el>\"", "значение контрола/текста на мировом 3D-экране", "value of world 3d screen element");
        expr("leash length of player", "макс. длина поводка (число)", "leash length max_length of player entity поводок");
        expr("leash distance of player", "текущее натяжение поводка (блоки)", "leash distance stretch of player entity поводок");
        expr("leash holder of player", "кто держит поводок (ник/тип/block)", "leash holder owner of player entity поводок");
        expr("leash anchor of player", "локация крепления поводка", "leash anchor location of player entity поводок");
        expr("formatted datetime", "реальная дата и время сервера (dd.MM.yyyy HH:mm:ss)", "formatted real date time datetime server clock");
        expr("formatted date \"$0\"", "formatted date \"<формат>\"", "реальная дата сервера в нужном формате", "formatted real date now as");
        expr("formatted time", "реальное время сервера (HH:mm:ss)", "formatted real time clock");
        expr("screen of player", "заголовок открытого экрана", "active open screen of player");
        expr("value of screen \"$0\" of player", "value of screen \"<id>\" of player", "значение input/slider/toggle", "value of screen element input");
        expr("drag x of \"$0\" of player", "drag x of \"<группа|id>\" [of <цель>]", "смещение X перетаскиваемой GUI/HUD-группы", "drag offset x of group screen hud");
        expr("drag y of \"$0\" of player", "drag y of \"<группа|id>\" [of <цель>]", "смещение Y перетаскиваемой GUI/HUD-группы", "drag offset y of group screen hud");
        expr("number of all players", "онлайн сервера (число)", "number of all online players");
        expr("size of {$0::*}", "size of {список::*}", "размер списка", "size count length of list");
        expr("first element of {$0::*}", "first element of {список::*}", "первый элемент списка", "first last element index of list");
        expr("join {$0::*} with \", \"", "join {список::*} with \", \"", "склеить список в строку", "join list with string");
        expr("random integer between $0 and 10", "random integer between <A> and <B>", "случайное целое число", "random integer int number element between");
        expr("random number between $0 and 1", "random number between <A> and <B>", "случайное дробное число", "random number float between");
        expr("random element out of {$0::*}", "random element out of {список::*}", "случайный элемент списка", "random element out of list");
        expr("round($0)", "round(x)", "округление до целого", "round math");
        expr("floor($0)", "floor(x)", "округление вниз", "floor ceil math");
        expr("ceil($0)", "ceil(x)", "округление вверх", "ceil math");
        expr("abs($0)", "abs(x)", "модуль числа", "abs math");
        expr("sqrt($0)", "sqrt(x)", "квадратный корень", "sqrt sin cos tan pow math");
        expr("min($0, )", "min(a, b)", "меньшее из двух", "min max math");
        expr("max($0, )", "max(a, b)", "большее из двух", "max min math");
        expr("clamp($0, 0, 100)", "clamp(v, min, max)", "ограничить диапазон", "clamp math");
        expr("length of $0", "length of <текст>", "длина строки", "length lowercase uppercase trim of string");
        expr("substring of $0 from 1 to 5", "substring of <текст> from <A> to <B>", "срез строки", "substring replace string");
        expr("nbt of player's tool", "SNBT предмета в руке", "nbt of slot player's tool inventory");
        expr("group of player", "основная группа LuckPerms", "group groups prefix suffix meta of player");
        expr("prefix of target", "префикс LuckPerms цели взгляда (on look at / Look-HUD)", "prefix of target looked player luckperms префикс");
        expr("suffix of target", "суффикс LuckPerms цели взгляда (on look at / Look-HUD)", "suffix of target looked player luckperms суффикс");
        expr("group of target", "основная группа LuckPerms цели взгляда (on look at / Look-HUD)", "group groups meta of target looked player luckperms группа");
        expr("health of target", "текущее здоровье цели взгляда (игрок / моб / NPC)", "health max health armor food ping gamemode of target target's");
        expr("arg-1 parsed as player", "<выражение> parsed as player", "привести текст к онлайн-игроку", "parsed as player online ник игрок");
        expr("arg-1 parsed as offline player", "<выражение> parsed as offline player", "привести текст к оффлайн-профилю", "parsed as offline player оффлайн игрок");
        expr("arg-1 parsed as integer", "<выражение> parsed as integer|number|boolean|item|block|world|timespan", "привести текст к типу", "parsed as integer number boolean item block world timespan число предмет");
        expr("arg-1 parsed as timespan", "<выражение> parsed as timespan", "разобрать длительность (например \"5m\", \"30s\", \"2h\") в тики", "parsed as timespan time duration время тики");
        expr("current player animation of player", "текущая PlayerAnimator-анимация игрока (или none)", "current player animation of playeranimator анимация");
        expr("current geo entity animation of event-entity", "текущая GeckoLib-анимация 3D-сущности (или none)", "current geo entity mob animation of geckolib");
        expr("current geo block animation of targeted block", "текущая GeckoLib-анимация 3D-блока (или none)", "current geo block animation of geckolib");
        expr("current geo item animation of player", "текущая GeckoLib-анимация 3D-предмета в руке (или none)", "current geo item animation of offhand geckolib");
        expr("current geo prop \"$0\" animation of player", "текущая GeckoLib-анимация 3D-пропа в указанном слоте (или none)", "current geo prop animation of geckolib аттач проп");
        expr("download percent of player", "процент скачивания ресурсов игрока (0..100)", "download percent progress resource of player процент скачивания");
        expr("downloaded files of player", "сколько файлов ресурсов уже скачано", "downloaded files count resources of player скачано файлов");
        expr("remaining files of player", "сколько файлов ресурсов осталось скачать", "remaining download files left of player осталось файлов");
        expr("total files of player", "сколько всего файлов в текущей загрузке", "total download files of player всего файлов");
        expr("current download file of player", "путь текущего скачиваемого файла ресурса", "current downloading download file of player текущий файл");
        expr("current download file name of player", "короткое имя текущего скачиваемого файла", "current download file name of player имя файла");
        expr("downloaded mb of player", "сколько МБ ресурсов уже скачано", "downloaded total remaining mb bytes of player мегабайты байты");
        expr("reload percent of player", "процент перезагрузки ресурспаков Minecraft (0..100)", "reload percent progress resource of player процент перезагрузки");
        expr("reload source of player", "источник перезагрузки ресурсов (scriptcraft / vanilla)", "reload source resource of player источник перезагрузки");
        expr("server resource count", "общее количество проиндексированных файлов ресурсов на сервере", "server resource resources count size mb сервер ресурсы");
        expr("location of waypoint \"$0\" of player", "location of waypoint \"<id>\" [of <игрок>]", "локация вейпоинта игрока", "location of waypoint метка координаты");
        expr("distance to waypoint \"$0\" of player", "distance to waypoint \"<id>\" [of <игрок>]", "3D-дистанция до вейпоинта", "distance to waypoint метка дистанция");
        expr("nearest waypoint in radius 5 of player", "nearest waypoint [of <игрок>] [in radius <R> [of <центр>]]", "ID ближайшего вейпоинта", "nearest closest waypoint in radius ближайшая метка");
        expr("waypoints in radius 5 of player", "[all] waypoints [of <игрок>] [in radius <R> of <центр>]", "список ID вейпоинтов в радиусе", "all waypoints in radius of player список меток");
        expr("event-region", "ID региона из события on enter/leave region", "event-region region регион события");
        expr("region of player", "ID приоритетного региона игрока (или none)", "region of player at location регион игрока");
        expr("regions of player", "все регионы, в которых находится игрок", "regions of player at location все регионы игрока");
        expr("all regions", "список ID всех объявленных регионов", "all regions zones список регионов");
        expr("players in region \"$0\"", "players in region \"<id>\"", "игроки, находящиеся в регионе", "players in region zone игроки в регионе");

        // ==================== ПЛЕЙСХОЛДЕРЫ (%...%) ====================
        ph("%player%", "имя игрока", "join quit chat death move");
        ph("%online%", "онлайн сервера", "");
        ph("%position%", "номер текущего аргумента в on tab complete", "tab complete");
        ph("%arg-1%", "1-й аргумент команды", "command");
        ph("%arg-2%", "2-й аргумент команды", "command");
        ph("%args%", "все аргументы команды", "command");
        ph("%message%", "текст сообщения чата", "chat");
        ph("%victim%", "жертва (игрок или id/тип сущности)", "damage kill attack projectile hit leash break");
        ph("%victim_name%", "отображаемое имя жертвы", "damage");
        ph("%victim_type%", "тип сущности жертвы (player / zombie / ns:id)", "damage");
        ph("%attacker%", "атакующий (игрок или id/тип сущности)", "death damage kill attack");
        ph("%attacker_name%", "отображаемое имя атакующего", "damage");
        ph("%attacker_type%", "тип сущности атакующего", "damage");
        ph("%holder%", "держатель поводка / block", "leash break");
        ph("%damage%", "величина урона", "damage");
        ph("%cause%", "причина урона/смерти", "death damage kill");
        ph("%block%", "id блока события", "break place right click left click");
        ph("%item%", "id предмета события", "drop pickup receive consume craft fish item break");
        ph("%amount%", "количество предметов", "receive craft");
        ph("%x%", "координата X", "move break place projectile hit");
        ph("%y%", "координата Y", "move break place projectile hit");
        ph("%z%", "координата Z", "move break place projectile hit");
        ph("%distance%", "пройденная дистанция", "move");
        ph("%yaw%", "поворот головы по горизонтали", "turning around");
        ph("%pitch%", "наклон головы по вертикали", "turning around");
        ph("%world%", "мир игрока", "world change");
        ph("%from%", "предыдущий мир/режим", "world change gamemode change");
        ph("%gamemode%", "режим игры", "gamemode change");
        ph("%command%", "выполненная команда", "command");
        ph("%key%", "нажатая клавиша (или имя забинденной кнопки в on keybind)", "key key release key hold keybind");
        ph("%keybind%", "ID нажатой пользовательской привязки (в on keybind)", "keybind custom controls");
        ph("%key_short%", "короткий бейдж забинденной кнопки в on keybind (F, RMB, M4, Space)", "keybind key_short");
        ph("%key_code%", "системный код кнопки Minecraft в on keybind (key.keyboard.f, key.mouse.4)", "keybind key_code");
        ph("%keybind:key.inventory%", "живое (0 мс) имя ЛЮБОЙ клавиши/мыши клиента (ванильной, модовой или define keybind)", "keybind live hud controls vanilla mod бинд клавиша мышь");
        ph("%keybind_short:key.use%", "живой (0 мс) короткий бейдж клавиши/мыши клиента для HUD (RMB, LMB, M4, E, Space)", "keybind_short live hud badge бинд");
        ph("%keybind_code:key.attack%", "живой системный код клавиши/мыши клиента (key.mouse.left, key.keyboard.f)", "keybind_code live hud code");
        ph("%client_time%", "локальное реальное время клиента (HH:mm)", "client real time clock hud");
        ph("%client_time_sec%", "локальное реальное время клиента с секундами (HH:mm:ss)", "client real time sec clock hud");
        ph("%client_date%", "локальная реальная дата клиента (dd.MM.yyyy)", "client real date hud");
        ph("%client_datetime%", "локальные дата и время клиента", "client real datetime hud");
        ph("%remaining time%", "оставшееся время кулдауна команды", "remaining time cooldown command");
        ph("%screen%", "открытый GUI-экран", "screen open screen close key gui change");
        ph("%region%", "ID региона (on enter/leave region)", "enter region leave region");
        ph("%region_name%", "отображаемое имя региона", "enter region leave region");
        ph("%element%", "id изменённого контрола", "gui change");
        ph("%value%", "новое значение контрола", "gui change input slider toggle");
        ph("%loop-number%", "номер итерации 1..N", "loop");
        ph("%loop-player%", "игрок текущей итерации", "loop");
        ph("%loop-entity%", "сущность текущей итерации", "loop entity");
        ph("%loop-entity-uuid%", "UUID сущности текущей итерации", "loop entity uuid");
        ph("%loop-block%", "ID блока текущей итерации", "loop block");
        ph("%loop-location%", "локация блока текущей итерации", "loop block location");
        ph("%loop-x%", "X координата блока цикла", "loop block x");
        ph("%loop-y%", "Y координата блока цикла", "loop block y");
        ph("%loop-z%", "Z координата блока цикла", "loop block z");
        ph("%loop-item%", "ID предмета текущей итерации инвентаря", "loop item inventory");
        ph("%loop-slot%", "номер слота текущей итерации инвентаря", "loop slot inventory");
        ph("%loop-world%", "мир текущей итерации loop all worlds", "loop world");
        ph("%loop-index%", "ключ элемента списка", "loop");
        ph("%loop-value%", "значение элемента списка", "loop");
        ph("%loop-waypoint%", "ID вейпоинта текущей итерации loop waypoints", "loop waypoint вейпоинт метка");
        ph("%loop-distance%", "дистанция до вейпоинта в loop waypoints", "loop waypoint distance дистанция");
        ph("%loop-text%", "текст вейпоинта в loop waypoints", "loop waypoint text текст");
        ph("%sneaking%", "крадётся ли (true/false)", "sneak");
        ph("%sprinting%", "бежит ли (true/false)", "sprint");
        ph("%walking%", "идёт ли обычной ходьбой (true/false)", "walk");
        ph("%moving%", "движется ли вообще (true/false)", "walk");
        ph("%projectile%", "тип снаряда", "shoot projectile hit");
        ph("%targeted entity%", "сущность в прицеле", "");
        ph("%targeted block%", "блок в прицеле", "");
        ph("%targeted player%", "игрок в прицеле", "");
        ph("%target_prefix%", "префикс LuckPerms игрока в прицеле (on look at / Look-HUD)", "look at on_look prefix");
        ph("%target_suffix%", "суффикс LuckPerms игрока в прицеле (on look at / Look-HUD)", "look at on_look suffix");
        ph("%target_group%", "группа LuckPerms игрока в прицеле (on look at / Look-HUD)", "look at on_look group");
        ph("%target_display_name%", "отображаемое имя цели в прицеле (on look at / Look-HUD)", "look at on_look display name");
        ph("%target_gamemode%", "режим игры игрока в прицеле (on look at / Look-HUD)", "look at on_look gamemode");
        ph("%target_ping%", "пинг игрока в прицеле (on look at / Look-HUD)", "look at on_look ping");
        ph("%target_level%", "уровень опыта игрока в прицеле (on look at / Look-HUD)", "look at on_look level xp");
        ph("%target_tool%", "предмет в руке цели в прицеле (on look at / Look-HUD)", "look at on_look tool held item");
        ph("%nl%", "перенос строки в тултипе/тексте", "screen gui");
        ph("%ray_hit%", "итог raycast: entity / block / none", "raycast");
        ph("%ray_bone%", "зона попадания raycast: head / body / left_arm / right_arm / legs", "raycast head headshot");
        ph("%ray_entity%", "имя/id сущности из raycast", "raycast");
        ph("%ray_entity_uuid%", "UUID сущности из raycast", "raycast");
        ph("%ray_block%", "id блока из raycast", "raycast");
        ph("%ray_face%", "грань блока из raycast (up/down/north/south/east/west)", "raycast");
        ph("%ray_distance%", "дистанция до точки попадания raycast", "raycast");
        ph("%ray_x%", "координата X попадания raycast", "raycast");
        ph("%ray_y%", "координата Y попадания raycast", "raycast");
        ph("%ray_z%", "координата Z попадания raycast", "raycast");
        ph("%forward%", "нажатие W/S в транспорте (-1..1)", "steer drive");
        ph("%sideways%", "нажатие A/D в транспорте (-1..1)", "steer drive");
        ph("%jump%", "зажат ли Пробел в транспорте (true/false)", "steer drive");
        ph("%vehicle%", "id транспорта или сиденья", "steer mount dismount");
        ph("%vehicle_uuid%", "UUID сущности транспорта", "steer mount dismount");
        ph("%button%", "текст нажатой кнопки на 3D-экране", "world screen click");
        ph("%animation%", "имя/id текущей анимации в событии start/finish", "player geo entity block item animation start finish");
        ph("%percent%", "процент скачивания/перезагрузки ресурсов (0..100)", "resource download reload");
        ph("%downloaded%", "кол-во скачанных файлов в on resource download", "resource download");
        ph("%remaining%", "сколько файлов осталось скачать в on resource download", "resource download");
        ph("%total%", "всего файлов в текущей загрузке ресурсов", "resource download");
        ph("%file%", "путь текущего скачиваемого файла ресурса", "resource download");
        ph("%file_name%", "короткое имя текущего скачиваемого файла", "resource download");
        ph("%downloaded_mb%", "скачано мегабайт в текущей загрузке ресурсов", "resource download");
        ph("%total_mb%", "всего мегабайт в текущей загрузке ресурсов", "resource download");
        ph("%reload_source%", "источник перезагрузки ресурспаков (scriptcraft / vanilla)", "resource reload");
        ph("%client_download_percent%", "живой клиентский % скачивания ресурсов (60-240 FPS в HUD)", "client download percent hud");
        ph("%client_reload_percent%", "живой клиентский % перезагрузки ресурспаков (60-240 FPS в HUD)", "client reload percent hud");
        ph("%client_loading_percent%", "живой клиентский % активной загрузки или перезагрузки (60-240 FPS в HUD)", "client loading percent hud");
        ph("%duration%", "длительность анимации в секундах (с учётом speed)", "animation start finish");
        ph("%speed%", "скорость воспроизведения анимации", "animation start finish");
        ph("%loop%", "циклична ли анимация (true/false)", "animation start finish");
        ph("%next_animation%", "следующая анимация перехода PlayerAnimator (или none)", "player animation start finish");
        ph("%hand%", "рука предмета (mainhand / offhand)", "geo item animation start finish");
        ph("%entity%", "id/тип сущности в событии geo entity animation", "geo entity animation start finish");
        ph("%entity_uuid%", "UUID сущности в событии geo entity animation", "geo entity animation start finish");

        // ==================== ЭЛЕМЕНТЫ И МОДИФИКАТОРЫ GUI ====================
        gui("box at 0 0 size 200x120 anchor center color #EE0F172A border #FF38BDF8 radius 6 layer 0", "box at X Y size WxH ...", "прямоугольник / панель", "box rect panel background");
        gui("text \"$0\" at 0 0 anchor center shadow layer 2", "text \"...\" at X Y ...", "текстовая надпись", "text label shadow scale");
        gui("button \"$0\" at 0 0 size 100x20 anchor center run  keep open", "button \"...\" at X Y size WxH ...", "интерактивная кнопка", "button btn click run");
        gui("image \"$0\" at 0 0 size 32x32 texture 64x64 anchor center", "image \"...\" at X Y size WxH ...", "PNG-изображение / спрайт", "image sprite texture png");
        gui("slot diamond 1 at 0 0 anchor center", "slot <предмет> [кол-во] at X Y", "иконка предмета / хотбар", "slot item hotbar");
        gui("bar \"$0\" value health max max_health direction ring at 8 -48 size 44x36 anchor bottom_left color #A000FF5E background #9D5F0000 text \"%health%\" shadow smooth trail design nanovg", "bar \"<id>\" value health direction ring", "кольцо здоровья игрока с живым значением HP", "bar health of player max health ring hp здоровье");
        gui("bar \"$0\" value attribute \"armor\" of player max attribute_max \"armor\" of player bar_style pill at 8 -28 size 120x10 anchor bottom_left color #FF38BDF8 color2 #FF0284C7 smooth shimmer design nanovg", "bar \"<id>\" value attribute \"...\" of player max attribute_max \"...\" of player ...", "полоса по кастомному атрибуту или выражению (v1.4.9)", "bar attribute attribute_max expression bar_style pill arc ring segmented shimmer");
        gui("bar \"$0\" value 100 max 100 at 0 0 size 120x8 anchor center color #FF22C55E", "bar \"<id>\" value V max M ...", "полоса прогресса / HP", "bar progress health");
        gui("input \"$0\" at 0 0 size 120x18 anchor center placeholder \"Текст...\"", "input \"<id>\" at X Y size WxH", "поле ввода текста", "input field text");
        gui("slider \"$0\" min 0 max 100 value 50 at 0 0 size 120x14 anchor center", "slider \"<id>\" min A max B ...", "ползунок числа", "slider range");
        gui("toggle \"$0\" at 0 0 size 64x16 anchor center value true", "toggle \"<текст>\" id ... value true", "переключатель вкл/выкл", "toggle checkbox switch");
        gui("player \"%player%\" at 0 0 size 64x96 anchor center scale 32 look cursor", "player \"<ник/скин>\" at X Y ...", "3D-игрок со скином и бронёй", "player skin 3d model avatar");
        gui("entity \"minecraft:$0\" at 0 0 size 64x96 anchor center spin right speed 35", "entity \"<id>\" at X Y ...", "3D-модель любой сущности", "entity mob 3d model");
        gui("perspective \"$0\" from 0 70 0 yaw 0 pitch 15 fov 75 fps 30 res 320x200 filter none label \"CAM-01\" at 8 24 size 220x130 layer 1", "perspective \"<id>\" [mode mirror|camera] [from X Y Z|offset dx dy dz] [fov/fps/res/filter/label] at X Y size WxH", "живая перспектива (камера наблюдения или плоское зеркало) на 3D-экране", "perspective camera mirror cctv monitor pip live feed перспектива камера зеркало монитор");
        gui("camera \"$0\" from 0 70 0 yaw 0 pitch 15 fov 75 fps 30 res 320x200 filter crt label \"CAM-01\" at 8 24 size 220x130 layer 1", "camera \"<id>\" from <X Y Z|лок|npc> [looking at ...] [fov/fps/res/filter/label] at X Y size WxH", "живой видеопоток камеры внутри 3D-экрана (мультиэкранный CCTV-пост)", "camera cam cctv monitor pip live feed перспектива камера монитор");
        gui("mirror \"$0\" offset 0 0 0.15 fov 75 fps 30 res 512x512 at 0 0 size 220x220 layer 1", "mirror \"<id>\" [offset dx dy dz | camera at X Y Z|лок] [fov/fps/res/filter] at X Y size WxH", "панель живого зеркала внутри 3D-экрана (с опциональным смещением или точкой камеры)", "mirror reflection offset camera perspective зеркало отражение перспектива");
        gui("list vertical at 0 0 size 180x140 anchor center row_height 22 scrollbar id $0:", "list vertical at X Y size WxH ...:", "прокручиваемый список", "list from vertical horizontal");

        GUI_LIST_ROWS.add(new Spec("row \"$0\" mid \"\" right \"\" hover_sound ui.button.click keep open", "row \"<текст>\" [mid/right/left_box/mid_box/right_box/row_bg/text_anim]", "GUI", COL_GUI, "строка списка (3 колонки, боксы, визуал)", "row item icon head badge bar button mid right left_box mid_box right_box row_bg row_grad row_border row_accent text_anim on_hover hover_sound"));
        GUI_LIST_ROWS.add(new Spec("separator \"$0\"", "separator [\"заголовок\"]", "GUI", COL_GUI, "разделитель секций", "separator divider"));
        GUI_LIST_ROWS.add(new Spec("empty 6", "empty [высота]", "GUI", COL_GUI, "пустой отступ", "empty spacer"));

        gmod("anchor center", "привязка (center/left/right/top/bottom)");
        gmod("size $0x20", "размер элемента WxH");
        gmod("color #FF$0", "основной цвет #AARRGGBB");
        gmod("gradient #FF$0", "цвет градиента");
        gmod("border #FF$0", "цвет рамки");
        gmod("border_width 1", "толщина рамки");
        gmod("radius 6", "скругление углов");
        gmod("layer $0", "слой отрисовки (Z-order; >= 100 — поверх LoadingOverlay!)");
        gmod("fullscreen", "растянуть ЛЮБОЙ элемент (box, image, list, bar, button, text и др.) на весь экран");
        gmod("id $0", "идентификатор для динамики");
        gmod("run $0", "функция или /команда по ЛКМ");
        gmod("keep open", "не закрывать экран при клике");
        gmod("tooltip \"$0\"", "всплывающая подсказка");
        gmod("hover_scale 1.08", "увеличение при наведении");
        gmod("hover_sound ui.button.click volume 0.4 pitch 1.2", "звук наведения курсора");
        gmod("on_hover $0", "функция при наведении курсора");
        gmod("look cursor", "3D-модель следит за курсором");
        gmod("spin right speed 35", "вращение 3D-модели");
        gmod("cape \"$0\"", "плащ / элитры 3D-игрока (файл, URL или ник)");
        gmod("glow \"$0\"", "светящийся в темноте слой 3D-скина в GUI/HUD");
        gmod("layers \"$0\"", "слои РП-одежды поверх скина в GUI/HUD");
        gmod("translucent", "полупрозрачный рендер скина в GUI/HUD");
        gmod("skin_fps 8", "скорость анимации многокадрового скина в GUI/HUD");
        gmod("follow cursor", "иконка следует за курсором");
        gmod("hidden", "скрыть элемент при открытии");
        gmod("hover_anim $0", "анимация при наведении (scale|lift|press|glow|border_glow|neon_border|shimmer|scanline|bounce|heartbeat|shake|tilt|pulse|underline|rubber|wobble|flash|slide_up|slide_down|slide_left|slide_right|magnetic|float_up|swing|glitch_hover|prism|skew_x|elastic_scale|elevate|ripple|corner_brackets|aura|double_border)");
        gmod("enter_anim $0", "анимация появления (fade|pop|slide_up|slide_down|slide_left|slide_right|drop_in|rise_in|swing_in|glitch_in|zoom_in|zoom_out|bounce_in|flip_in|rotate_in|expand_x|expand_y|elastic_pop|slide_fade_up|slide_fade_down|slide_fade_left|slide_fade_right|curtain_left|curtain_right|unfold_x|unfold_y|spiral_in|squash_in|skew_in|slam_in|pixel_snap)");
        gmod("exit_anim $0", "анимация вылета при закрытии (fade_out|shrink|fly_up|fly_down|fly_left|fly_right|zoom_out|rotate_out|collapse|slide_fade_up|slide_fade_down|slide_fade_left|slide_fade_right|glitch_out|flip_out|elastic_out|spiral_out|squash_out|drop_out|curtain_out|evaporate)");
        gmod("idle_anim $0", "фоновая анимация (float|bob|pulse|heartbeat|glow|neon_border|shimmer|scanline|stripes|sway|tilt_wave|breathe|blink|spin|jitter|orbit|wave_y|glow_pulse|rainbow_border|radar_sweep|pendulum|levitate|glitch_idle|sparkle|flicker_neon|heartbeat_glow|marquee_border)");
        gmod("list_anim $0", "анимация строк списка (glide|accent_bar|wave|shimmer|scanline|pop|slide_indent|glow_row|cascade|stagger_pop|elastic_glide|neon_rail|slide_left_reveal|flip_in|depth_lift|aurora_hover|ripple_row|bracket_focus|type_reveal|magnetic_row)");
        gmod("text_anim $0", "анимация текста (typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars|slide_chars|bounce_chars|shimmer_text|neon_pulse|matrix|scramble_in|color_wave|rgb_glow|shake_text|pulse_chars)");
        gmod("anim_after \"$0\"", "клиентская цепочка: запустить элемент после окончания анимации другого (\"id\", \"id:text\", \"id:exit\")");
        gmod("stay 2500", "клиентское автоскрытие через N мс (или 2.5s / 50t) с проигрыванием exit_anim без серверного wait");
        gmod("stagger 70", "клиентский каскад задержки N мс между элементами одной группы/экрана");
        gmod("text_speed 1.0", "скорость анимации текста (0.1..5.0)");
        gmod("text_loop", "зациклить анимацию текста (typewriter/decode/fade_chars)");
        gmod("mid \"$0\"", "текст центральной колонки строки списка");
        gmod("row_bg #CC1E293B", "фон отдельной строки списка");
        gmod("row_grad #CC0F172A", "градиент фона строки списка");
        gmod("row_border #FF38BDF8", "рамка отдельной строки списка");
        gmod("row_radius 4", "скругление углов строки списка");
        gmod("row_accent #FF38BDF8", "цветная акцент-полоса слева от строки");
        gmod("row_hover #CC263B59", "цвет подсветки строки при наведении");
        gmod("left_box #CC1E293B", "визуальный бокс вокруг левой колонки строки");
        gmod("mid_box #CC1E293B", "визуальный бокс вокруг центральной колонки строки");
        gmod("right_box #CC1E293B", "визуальный бокс вокруг правой колонки строки");
        gmod("left_border #FF38BDF8", "рамка бокса левой колонки");
        gmod("mid_border #FF38BDF8", "рамка бокса центральной колонки");
        gmod("right_border #FF38BDF8", "рамка бокса правой колонки");
        gmod("left_color #FFFFFFFF", "цвет текста левой колонки");
        gmod("mid_color #FFFFFFFF", "цвет текста центральной колонки");
        gmod("right_color #FFFFFFFF", "цвет текста правой колонки");
        gmod("left_anim typewriter", "анимация текста левой колонки");
        gmod("mid_anim wave", "анимация текста центральной колонки");
        gmod("right_anim rainbow", "анимация текста правой колонки");
        gmod("in_ms 320", "длительность появления (мс)");
        gmod("out_ms 260", "длительность вылета/закрытия (мс)");
        gmod("hover_ms 130", "длительность перехода при наведении (мс)");
        gmod("anim_delay 0", "задержка запуска анимаций в мс (при anim_after может быть отрицательной, напр. -120 для нахлёста)");
        gmod("hover_delay 0", "индивидуальная задержка hover-анимации (мс)");
        gmod("exit_delay 0", "индивидуальная задержка exit-анимации (мс)");
        gmod("idle_delay 0", "индивидуальная задержка idle-анимации (мс)");
        gmod("text_delay 0", "индивидуальная задержка text-анимации (мс)");
        gmod("list_delay 0", "индивидуальная задержка list-анимации (мс)");
        gmod("anim_speed 1.0", "общий множитель скорости всех анимаций (0.1..5.0)");
        gmod("hover_speed 1.0", "индивидуальная скорость hover-анимации (0.1..5.0)");
        gmod("idle_speed 1.0", "индивидуальная скорость фоновой анимации (0.1..5.0)");
        gmod("list_speed 1.0", "индивидуальная скорость анимаций списка (0.1..5.0)");
        gmod("anim_amp 1.0", "общий множитель силы анимации (0.1..3.0)");
        gmod("hover_amp 1.2", "индивидуальная сила hover-анимации (0.1..3.0)");
        gmod("enter_amp 1.0", "индивидуальная сила анимации появления (0.1..3.0)");
        gmod("exit_amp 1.0", "индивидуальная сила анимации закрытия (0.1..3.0)");
        gmod("idle_amp 1.0", "индивидуальная сила фоновой анимации (0.1..3.0)");
        gmod("text_amp 1.0", "индивидуальная сила текстовой анимации (0.1..3.0)");
        gmod("list_amp 1.0", "индивидуальная сила анимаций списка (0.1..3.0)");
        gmod("anim_color #FF38BDF8", "цвет акцента анимаций (glide, glow, shimmer, scanline, neon_border...)");
        gmod("anim_ease ease_out", "кривая плавности (ease_out|ease_in|ease_in_out|spring|smooth|bounce|elastic|back_out|expo_out|cubic_out|linear)");
        gmod("fullscreen", "растянуть элемент на весь экран (box/image/text/bar/list/...)");
        gmod("clickable", "разрешить клик по этому элементу на 3D-экране (переопределяет фильтр экрана)");
        gmod("no_click", "запретить клик по этому элементу на 3D-экране");
        gmod("click_sound \"$0\"", "индивидуальный звук клика на 3D-экране (или \"none\" для тишины)");
        gmod("click_sound \"none\"", "отключить звук клика на этом элементе 3D-экрана");
        gmod("group \"$0\"", "объединить элемент в логическую группу (для Слоёв и общего Drag & Drop)");
        gmod("draggable", "разрешить игроку перетаскивать этот элемент или всю его группу мышью");
        gmod("drag_handle", "сделать этот элемент единственной ручкой перетаскивания своей группы");
        gmod("bar_style $0", "форма полосы (rect|pill|segmented|chevron|ring|radial|arc|framed)");
        gmod("segments 10", "число делений для segmented/chevron/ring/arc полосы (2..32)");
        gmod("thickness 6", "толщина дуги/кольца полосы в px (0 = авто)");
        gmod("color2 #FF$0", "второй цвет градиента заполнения полосы (bar)");
        gmod("trail_color #88FFFFFF", "цвет шлейфа урона на полосе (bar)");
        gmod("shimmer", "анимированный блик по заполненной полосе (bar)");
        gmod("stripes", "анимированные диагональные полосы (bar)");
        gmod("pulse_low", "тревожная пульсация полосы при значении < 25% (bar)");
        gmod("bar_anim shimmer", "эффект полосы (shimmer|stripes|pulse_low|glow|smooth|trail)");
        gmod("slider_style $0", "дизайн ползунка (default|pill|thin|neon|ticked)");
        gmod("toggle_style $0", "дизайн переключателя (switch|checkbox|pill|led)");
        gmod("input_style $0", "дизайн поля ввода (default|underline|pill|flat)");
        gmod("button_style $0", "дизайн кнопки (default|outline|ghost|neon|pill)");
        gmod("knob_color #FFFFFFFF", "цвет бегунка / ползунка (slider / toggle)");
        gmod("track_color #CC1E293B", "цвет дорожки ползунка (slider)");
        gmod("off_color #FF475569", "цвет выключенного переключателя (toggle)");
        gmod("focus_color #FF38BDF8", "цвет рамки поля ввода в фокусе (input)");
        gmod("autofocus", "автофокус поля ввода при открытии экрана (input)");
        gmod("no_value", "скрыть числовое значение на ползунке (slider)");

        // ==================== СВОЙСТВА DEFINE ITEM / BLOCK / ENTITY / ARMOR ====================
        defp("name: \"$0\"", "отображаемое имя");
        defp("texture: \"$0\"", "путь к PNG-текстуре");
        defp("model: \"$0\"", "путь к 3D-модели .geo.json (GeckoLib)");
        defp("animation: \"$0\"", "путь к .animation.json");
        defp("idle_animation: \"idle\"", "фоновая анимация покоя");
        defp("walk_animation: \"walk\"", "анимация ходьбы 3D-моба");
        defp("attack_animation: \"attack\"", "анимация атаки 3D-моба/турели");
        defp("death_animation: \"death\"", "анимация смерти 3D-моба");
        defp("ai: hostile", "ИИ моба (hostile / passive / turret / vehicle / none)");
        defp("mount_y: 0.38", "высота посадки водителя/всадника для 3D-машины или моба");
        defp("vehicle_type: car", "физика транспорта (car / boat / aircraft / hover)");
        defp("seats: \"driver 0 0.7 0.5; passenger 0.6 0.7 -0.4\"", "места транспорта (driver / passenger / shoot / bone=...)");
        defp("max_speed: 0.65", "макс. скорость транспорта");
        defp("reverse_speed: 0.25", "макс. скорость заднего хода транспорта");
        defp("acceleration: 0.16", "ускорение разгона транспорта");
        defp("braking: 0.30", "сила торможения и инерции транспорта");
        defp("turn_speed: 4.5", "скорость поворота руля транспорта (град/тик)");
        defp("step_height: 1.1", "высота авто-заезда на ступеньки/блоки (транспорт)");
        defp("water_float: true", "плавучесть транспорта на воде (лодки/амфибии)");
        defp("health: 100", "здоровье 3D-моба или босса");
        defp("speed: 0.28", "скорость передвижения 3D-моба");
        defp("attack_range: 12.0", "радиус атаки моба или турели");
        defp("hitbox: 1.2x2.4", "хитбокс ШxВ в блоках");
        defp("scale: 1.0", "масштаб 3D-модели");
        defp("particle_bone: \"core=end_rod\"", "партиклы из кости/локатора");
        defp("slot: helmet", "слот 3D-брони (helmet/chestplate/leggings/boots)");
        defp("defense: 6", "очки защиты 3D-брони");
        defp("toughness: 2.0", "твёрдость 3D-брони");
        defp("lore: \"$0\"", "описание предмета");
        defp("glow: true", "перелив зачарования / _glowmask.png");
        defp("stack: 64", "макс. размер стака");
        defp("type: $0", "тип (sword/pickaxe/axe/shovel/food/helmet/chestplate)");
        defp("damage: $0", "урон оружия или моба");
        defp("food: $0", "сытость еды");
        defp("hardness: 2.0", "прочность блока");
        defp("resistance: 6.0", "взрывоустойчивость блока");
        defp("light: 15", "свечение блока (0..15)");
        defp("block_light: true", "блокировать свет (auto/true/sky/solid/false/0..15): у неполных 3D-моделей true закрывает 100% неба без затемнения внутренних граней");
        defp("facing: horizontal", "поворот блока к игроку");
        defp("tool: pickaxe", "нужный инструмент");
        defp("render: cutout", "прозрачность (solid/cutout/translucent)");
        defp("shape: $0", "форма блока (cube/slab/stairs/vertical_slab/pane/slope)");
        defp("forms: slab, stairs, vertical_slab, pane, slope", "авто-генерация форм из одного define block");
        defp("redstone_power: 15", "отдача редстоун-сигнала (0..15)");
        defp("dynamic: true", "динамический блок-хамелеон (ПКМ — авто на незакрашенные грани, Ctrl+ПКМ — на грань)");
        defp("dynamic_click: creative", "кто меняет текстуру ПКМ (creative/op/all/none)");
        defp("dynamic_faces: true", "Ctrl+ПКМ красит грань, Shift+колёсико поворачивает её текстуру на 90° (по умолч. true)");
        defp("dynamic_split: true", "разрешить деление грани пополам: Alt+ПКМ (верх/низ) и Alt+Ctrl+ПКМ (лево/право) (по умолч. true)");
        defp("dynamic_replace: false", "разрешить перезапись уже нанесённой текстуры кликом (по умолч. false — защита от перезаписи)");
        defp("hitbox: \"0 0 0 16 8 16\"", "кастомный хитбокс блока (0..16, через ;)");
        defp("hitbox: auto", "авто-хитбокс из 3D .geo.json или обычной JSON-модели (включая многоблочные модели)");
        defp("auto_hitbox: true", "авто-регулирование хитбокса по модели (для Geo и обычных блоков)");
        defp("hitbox_on_animate: true", "динамический хитбокс Geo-блока, двигающийся за анимацией (двери/люки)");
        defp("geo_hitbox: true", "синоним auto_hitbox: true");
        defp("roll: true", "поворот блока по оси на 90° ПКМ пустой рукой в креативе (Geo и обычные)");
        defp("use_duration: 32", "длительность еды/напитка/зажатия в тиках");
        defp("return_item: \"minecraft:glass_bottle\"", "возвращаемый предмет после еды/питья");
        defp("cooldown: 20", "кулдаун предмета после использования (тики)");
        defp("effects: \"speed 20 1, regeneration 5 0\"", "эффекты зелий при съедании/выпивании");
        defp("spawn_egg: \"#0F172A #38BDF8\"", "авто-создание яйца призыва в define entity");
        defp("spawn_entity: \"$0\"", "ID призываемого моба для type: spawn_egg");
        defp("egg_colors: \"#1E293B #38BDF8\"", "цвета яйца призыва (#основной #пятна)");
        defp("hold: true", "режим зажатия ПКМ предметом");
        defp("use_animation: bow", "ванильная поза зажатия (bow/spyglass/spear/block/drink)");
        defp("hold_geo_animation: \"$0\"", "GeckoLib-анимация предмета при зажатии ПКМ");
        defp("hold_geo_view: first_person", "вид Geo-анимации (first_person/third_person/all)");
        defp("hold_player_animation: \"$0\"", "PlayerAnimator-анимация при зажатии ПКМ");
        defp("hold_player_view: third_person", "вид анимации игрока (third_person/first_person/all)");
        defp("release_geo_animation: \"$0\"", "GeckoLib-анимация при отпускании ПКМ");
        defp("release_player_animation: \"$0\"", "PlayerAnimator-анимация при отпускании ПКМ");
        defp("tab: \"$0\"", "вкладка креатива (свой id / building_blocks / combat / none)");
        defp("icon: \"$0\"", "предмет-иконка для define tab");
        defp("search: true", "добавить строку поиска в define tab");
        defp("url: \"https://$0\"", "прямая ссылка на PNG-скин в define skin");
        defp("nick: \"$0\"", "никнейм игрока-источника в define skin");
        defp("translucent: true", "полупрозрачность скина (alpha-канал) в define skin");
        defp("cape: \"$0\"", "текстура или ссылка плаща/элитр в define skin");
        defp("layers: \"$0\"", "слои одежды через запятую в define skin");
        defp("fps: 8", "кадров в секунду для анимированного скина в define skin");
        defp("inventory: 3", "встроенный инвентарь сундука у define block (1..6 рядов)");
        defp("inventory_title: \"&eСейф\"", "заголовок инвентаря у define block");
        defp("result: \"$0\"", "результат крафта в define recipe (например \"4 minecraft:diamond\")");
        defp("count: 1", "количество результата в define recipe");
        defp("shape: \"ABA\", \" B \", \" B \"", "сетка 3x3 форменного крафта в define recipe");
        defp("keys: A = \"minecraft:iron_ingot\", B = \"minecraft:stick\"", "расшифровка букв сетки в define recipe (поддерживает #теги)");
        defp("ingredients: \"$0\"", "ингредиенты для shapeless / smelting / stonecutting в define recipe");
        defp("xp: 0.7", "опыт за переплавку в define recipe");
        defp("time: 200", "время переплавки в тиках в define recipe");

        // ==================== СВОЙСТВА DEFINE REGION (v1.4.3–1.4.6) ====================
        regp("name: \"$0\"", "отображаемое название региона");
        regp("world: \"minecraft:overworld\"", "измерение региона (или \"any\" для всех миров)");
        regp("shape: cuboid", "форма региона (cuboid / sphere / cylinder / global)");
        regp("pos1: 0 60 0", "первая угловая точка кубоида (x y z)");
        regp("pos2: 20 90 20", "вторая угловая точка кубоида (x y z)");
        regp("center: 0 64 0", "центр сферы или цилиндра (x y z)");
        regp("radius: 25", "радиус сферы или цилиндра в блоках");
        regp("min_y: 50", "нижняя граница Y для shape: cylinder");
        regp("max_y: 120", "верхняя граница Y для shape: cylinder");
        regp("priority: 10", "приоритет региона (выше число — выше приоритет; __global__ = -1000)");
        regp("color: \"#38BDF8\"", "цвет 3D-границ региона в Studio и show region boundaries");
        regp("pvp: false", "флаг PvP между игроками (true/false; не задано — наследуется)");
        regp("break: false", "флаг ломания блоков");
        regp("place: false", "флаг установки блоков");
        regp("build: false", "алиас сразу для break + place");
        regp("interact: true", "флаг взаимодействия с блоками (кнопки/двери/сундуки)");
        regp("damage: false", "флаг получения любого урона (invincible: true = damage: false)");
        regp("invincible: true", "неуязвимость игроков в регионе");
        regp("fall_damage: false", "флаг урона от падения");
        regp("hunger: false", "флаг траты голода");
        regp("mob_spawn: false", "флаг спавна враждебных мобов");
        regp("explosions: false", "флаг разрушения от взрывов");
        regp("item_drop: true", "флаг выбрасывания предметов");
        regp("item_pickup: true", "флаг подбора предметов");
        regp("entry: true", "флаг разрешения входа в регион");
        regp("bypass_permission: \"$0\"", "право обхода запретов региона");
        regp("greeting: \"$0\"", "сообщение при входе в регион");
        regp("farewell: \"$0\"", "сообщение при выходе из региона");
        regp("music: \"$0\"", "эмбиент-музыка региона (ID звука)");
        regp("fog_color: \"#1A2E1A\"", "цвет атмосферного тумана региона");
        regp("fog_start: 8", "дистанция начала тумана в блоках");
        regp("fog_end: 42", "дистанция плотного тумана в блоках");
        regp("sky_color: \"#0F172A\"", "оттенок неба внутри региона");
        regp("ambient_light: 0.25", "мягкая подсветка/атмосферный свет в регионе (0..1)");
        regp("light_tint: \"#38BDF8\"", "цветовой оттенок освещения в регионе");
        regp("weather: storm", "визуальная погода региона (inherit / clear / rain / storm / snow / ash)");
        regp("time: 18000", "визуальное время суток региона (0..24000, -1 = как в мире)");
        regp("vignette: 0.45", "сила экранной виньетки региона (0..1)");
        regp("vignette_color: \"#000000\"", "цвет виньетки региона (#HEX)");
        regp("blur: 0.2", "размытие экрана (0..1)");
        regp("grain: 0.15", "эффект плёночного зерна/радиации (0..1)");
        regp("glitch: 0.2", "RGB-глитч экрана (0..1)");
        regp("shake: 0.2", "Тряска экрана (0..1)");
        regp("sway: 0.2", "Покачивание (0..1)");
        regp("pulse: 0.2", "Пульсация зума (0..1)");
        regp("wave: 0.2", "Волны (0..1)");
        regp("color_tint: \"#22C55E\"", "цветокоррекция экрана (#HEX)");
        regp("tint_alpha: 0.15", "прозрачность цветокоррекции (0..1)");
        regp("transition_time: 1.5", "длительность плавного перехода атмосферы в секундах");

        // ==================== СВОЙСТВА DEFINE PARTICLE / VFX (v1.4.4–1.5.6) ====================
        partp("shape: sphere", "форма эмиттера (point / sphere / ring / helix / beam / line / orbit / cone / box / burst)");
        partp("play_mode: once", "режим воспроизведения как у анимаций (once / loop / burst)");
        partp("duration: 1.5", "длительность проигрывания эмиттера в секундах (для once)");
        partp("sprite: \"$0\"", "PNG-спрайт частицы (например \"ns:particle/spark\" или пусто = мягкое свечение)");
        partp("count: 24", "количество частиц в разовом залпе (burst / стартовый всплеск)");
        partp("rate: 16", "скорость эмиссии частиц в секунду (once / loop / attach)");
        partp("lifetime: 1.4", "время жизни частицы в секундах");
        partp("radius: 0.8", "радиус формы спавна в блоках");
        partp("spread: 0.2", "случайный разброс скорости частиц");
        partp("color_start: \"#38BDF8\"", "начальный цвет частицы (#HEX)");
        partp("color_end: \"#A78BFA\"", "конечный цвет градиента частицы (#HEX)");
        partp("alpha_start: 1.0", "начальная непрозрачность (0..1)");
        partp("alpha_end: 0.0", "конечная непрозрачность (0..1)");
        partp("size_start: 0.25", "начальный размер частицы в блоках");
        partp("size_end: 0.04", "конечный размер частицы в блоках");
        partp("velocity: 0 0.35 0", "начальный вектор скорости (vx vy vz)");
        partp("gravity: 0.0", "гравитация частицы (+ падает вниз, - взлетает; 1:1 с FX Studio)");
        partp("drag: 0.96", "сопротивление воздуха (0.5..1.0)");
        partp("glow: true", "аддитивное свечение в темноте (true/false)");
        partp("spin: 90", "скорость вращения спрайта (град/сек)");
        partp("bone: \"head\"", "кость привязки по умолчанию (head/body/right_arm/left_arm/right_leg/left_leg/feet)");
        partp("offset: 0 0.5 0", "смещение точки спавна относительно якоря/кости (dx dy dz)");
        partp("local_space: true", "поворачивать offset и velocity по направлению взгляда сущности");

        // ==================== СВОЙСТВА DEFINE LOOT (v1.4.3) ====================
        lootp("rolls: 2..3", "количество бросков лута (число или диапазон min..max)");
        lootp("bonus_rolls: 0", "дополнительные броски удачи");
        lootp("entry: minecraft:$0 count 1..3 weight 25 chance 1.0", "запись дропа: entry: <item> [count N..M] [weight W] [chance 0..1] [name \"...\"] [lore \"...\"]");

        // ==================== ХВОСТОВЫЕ МОДИФИКАТОРЫ НОВЫХ СИНТАКСИСОВ (v1.4.6) ====================
        pmod("model \"$0\"", "путь к 3D-модели .geo.json");
        pmod("item \"$0\"", "ID предмета (minecraft:... или кастомный)");
        pmod("texture \"$0\"", "кастомная PNG-текстура .geo.json модели");
        pmod("glow_texture \"$0\"", "текстура свечения (_glowmask.png) для .geo.json модели");
        pmod("anim_file \"$0\"", "путь к файлу анимаций .animation.json");
        pmod("animation \"$0\"", "имя клипа анимации из .animation.json");
        pmod("anim_speed 1.0", "скорость воспроизведения анимации пропа (0.0..10.0)");
        pmod("anim_mode loop", "режим анимации пропа (auto / loop / once / hold)");
        pmod("glow", "полное свечение пропа в темноте (fullbright)");
        pmod("color #FFFFFFFF", "цветовой оттенок и прозрачность 3D-пропа (#AARRGGBB)");
        pmod("bones \"$0\"", "кадрирование конкретных костей модели через запятую (\"shoulder_r,glove_r\")");
        pmod("rigged", "риггинг одной .geo.json модели на все 6 частей тела (плечи с руками, шлем с головой!)");
        pmod("map \"$0\"", "ручная карта костей для rigged (\"shoulder_r=right_arm; cape=body; extra=off\")");
        pmod("to all of player", "привязать rigged-модель ко всем частям тела игрока");
        pmod("to head of player", "привязать проп к голове игрока");
        pmod("to body of player", "привязать проп к торсу/спине игрока");
        pmod("to right_arm of player", "привязать проп к правой руке игрока");
        pmod("to left_arm of player", "привязать проп к левой руке игрока");
        pmod("to right_leg of player", "привязать проп к правой ноге игрока");
        pmod("to left_leg of player", "привязать проп к левой ноге игрока");
        pmod("to npc \"$0\"", "привязать проп к фейковому NPC по ID");
        pmod("offset 0 0 0", "смещение X Y Z в пикселях Blockbench (16 px = 1 блок)");
        pmod("rotation 0 0 0", "поворот RX RY RZ в градусах");
        pmod("scale 1.0", "масштаб пропа (0.1..5.0)");

        wmod("in front of player distance 1.7", "разместить 3D-экран перед глазами игрока");
        wmod("facing player", "развернуть 3D-экран лицом к игроку");
        wmod("size 2.2x1.5", "размер 3D-экрана в блоках (ШxВ)");
        wmod("resolution 320x220", "разрешение холста 3D-экрана в пикселях");
        wmod("distance 8", "макс. дистанция взаимодействия в блоках");
        wmod("double_sided", "двусторонняя отрисовка 3D-экрана");
        wmod("hologram spin 40", "режим самовращающейся голограммы (град/сек)");
        wmod("hologram billboard", "голограмма всегда смотрит на камеру (yaw + pitch)");
        wmod("hologram vertical", "голограмма поворачивается к игроку по горизонтали");
        wmod("clickable \"button,list\"", "глобальный фильтр кликабельных типов (auto|all|none|список через запятую)");
        wmod("clickable all", "разрешить клики по всем элементам 3D-экрана");
        wmod("clickable none", "сделать 3D-экран полностью некликабельным (кроме элементов с clickable)");
        wmod("click_sound \"minecraft:ui.button.click\"", "глобальный звук клика для 3D-экрана");
        wmod("click_sound \"none\"", "отключить звук клика по умолчанию на 3D-экране");
        wmod("enter_anim pop", "анимация появления 3D-экрана (fade|pop|slide_up|...)");
        wmod("idle_anim float", "фоновая анимация 3D-экрана (float|pulse|...)");
        wmod("mirror offset 0 0 0.15", "зеркало с локальным смещением камеры (dx=вправо, dy=вверх, dz=вперёд из зеркала)");
        wmod("mirror camera at 0 70 0", "зеркало с явными координатами или {локацией} камеры");
        wmod("offset 0 0 0.15", "смещение камеры зеркала от поверхности (вправо, вверх, вперёд)");
        wmod("exit_anim fade_out", "анимация исчезновения 3D-экрана");

        bamod("hold", "удержать последний кадр анимации (включая хитбокс hitbox_on_animate!)");
        bamod("loop", "бесконечный цикл анимации блока (с обновлением хитбокса в цикле!)");
        bamod("once", "проиграть анимацию 1 раз");
        bamod("speed 1.0", "скорость воспроизведения анимации блока");

        vmod("at player", "точка спавна VFX-частиц (цель, локация или X Y Z)");
        vmod("to target", "точка/цель полёта частиц (X Y Z, локация или сущность)");
        vmod("once", "проиграть эффект один раз на время duration и остановиться");
        vmod("loop", "зациклить эффект до stop vfx");
        vmod("burst", "мгновенный разовый залп count частиц");
        vmod("for 2 seconds", "длительность проигрывания эффекта");
        vmod("id \"$0\"", "именованный ID запущенного VFX (для точечной остановки stop vfx \"<имя>\")");
        vmod("offset 0 0.5 0", "смещение точки спавна (dx dy dz или ~~vector(...))");
        vmod("count 24", "переопределить количество частиц залпа");
        vmod("rate 20", "переопределить частоту эмиссии (/сек)");
        vmod("speed 1.5", "множитель скорости частиц / полёта к цели");
        vmod("radius 1.0", "переопределить радиус формы частиц");
        vmod("color #38BDF8", "переопределить начальный цвет (#HEX)");
        vmod("color_end #A78BFA", "переопределить конечный цвет градиента (#HEX)");
        vmod("to_color #A78BFA", "конечный цвет градиента для spawn particle");
        vmod("scale 1.0", "множитель размера частиц");
        vmod("bone \"head\"", "кость привязки для attach / play vfx");
    }

    private static void ev(String tpl, String hint, String search) {
        EVENTS.add(new Spec(tpl, null, "EVT", COL_EVENT, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void ev(String tpl, String lbl, String hint, String search) {
        EVENTS.add(new Spec(tpl, lbl, "EVT", COL_EVENT, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void flow(String tpl, String lbl, String hint, String search) {
        FLOW.add(new Spec(tpl, lbl, "FLW", COL_FLOW, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void eff(String tpl, String lbl, String hint, String search) {
        EFFECTS.add(new Spec(tpl, lbl, "EFF", COL_EFFECT, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void cond(String tpl, String lbl, String hint, String search) {
        CONDITIONS.add(new Spec(tpl, lbl, "CND", COL_COND, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void expr(String tpl, String hint, String search) {
        EXPRESSIONS.add(new Spec(tpl, null, "EXP", COL_EXPR, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void expr(String tpl, String lbl, String hint, String search) {
        EXPRESSIONS.add(new Spec(tpl, lbl, "EXP", COL_EXPR, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void ph(String tpl, String hint, String eventHint) {
        PLACEHOLDERS.add(new Spec(tpl, null, "PH", COL_EXPR, hint, (tpl + " " + eventHint).toLowerCase(Locale.ROOT)));
    }

    private static void gui(String tpl, String lbl, String hint, String search) {
        GUI_ELEMENTS.add(new Spec(tpl, lbl, "GUI", COL_GUI, hint, (tpl + " " + search).toLowerCase(Locale.ROOT)));
    }

    private static void gmod(String tpl, String hint) {
        GUI_MODIFIERS.add(new Spec(tpl, tpl.replace("$0", "..."), "OPT", COL_GUI, hint, tpl.replace("$0", "").toLowerCase(Locale.ROOT)));
    }

    private static void defp(String tpl, String hint) {
        DEFINE_PROPS.add(new Spec(tpl, tpl.replace("$0", "..."), "DEF", COL_DEF, hint, tpl.replace("$0", "").toLowerCase(Locale.ROOT)));
    }

    private static void regp(String tpl, String hint) {
        REGION_PROPS.add(new Spec(tpl, tpl.replace("$0", "..."), "REG", COL_DEF, hint, (tpl.replace("$0", "") + " " + hint).toLowerCase(Locale.ROOT)));
    }

    private static void partp(String tpl, String hint) {
        PARTICLE_PROPS.add(new Spec(tpl, tpl.replace("$0", "..."), "VFX", COL_DEF, hint, (tpl.replace("$0", "") + " " + hint).toLowerCase(Locale.ROOT)));
    }

    private static void lootp(String tpl, String hint) {
        LOOT_PROPS.add(new Spec(tpl, tpl.replace("$0", "..."), "LUT", COL_DEF, hint, (tpl.replace("$0", "") + " " + hint).toLowerCase(Locale.ROOT)));
    }

    private static void pmod(String tpl, String hint) {
        ATTACH_PROP_MODS.add(new Spec(tpl, tpl.replace("$0", "..."), "PRP", COL_EFFECT, hint, (tpl.replace("$0", "") + " " + hint).toLowerCase(Locale.ROOT)));
    }

    private static void wmod(String tpl, String hint) {
        WORLD_SCREEN_MODS.add(new Spec(tpl, tpl.replace("$0", "..."), "3D", COL_GUI, hint, (tpl.replace("$0", "") + " " + hint).toLowerCase(Locale.ROOT)));
    }

    private static void bamod(String tpl, String hint) {
        BLOCK_ANIM_MODS.add(new Spec(tpl, tpl.replace("$0", "..."), "OPT", COL_EFFECT, hint, (tpl.replace("$0", "") + " " + hint).toLowerCase(Locale.ROOT)));
    }

    private static void vmod(String tpl, String hint) {
        VFX_MODS.add(new Spec(tpl, tpl.replace("$0", "..."), "VFX", COL_EFFECT, hint, (tpl.replace("$0", "") + " " + hint).toLowerCase(Locale.ROOT)));
    }

    private StudioAutocomplete() {
    }

    /** Совместимость с одиночным вызовом одной строки. */
    public static Match suggest(String line, int col, boolean manual) {
        return suggest(line == null ? List.of() : List.of(line), 0, col, manual);
    }

    /**
     * Главная точка входа контекстного автодополнения с анализом окружающего блока и переменных документа.
     */
    public static Match suggest(List<String> lines, int lineIdx, int col, boolean manual) {
        if (lines == null || lines.isEmpty() || lineIdx < 0 || lineIdx >= lines.size()) {
            return null;
        }
        String line = lines.get(lineIdx);
        if (line == null || col < 0 || col > line.length()) {
            return null;
        }

        String before = line.substring(0, col);
        String trimmed = before.stripLeading();
        int indentCols = before.length() - trimmed.length();
        boolean indented = indentCols > 0;

        // 1. Никогда не мешаем внутри комментариев (# ...)
        if (trimmed.startsWith("#")) {
            return null;
        }
        // Если курсор стоит прямо посреди слова (справа буква/цифра) и это не ручной вызов Ctrl+Space — не мешаем
        if (!manual && col < line.length() && Character.isLetterOrDigit(line.charAt(col))) {
            return null;
        }

        // 2. Проверяем: внутри ли кавычек "..." сейчас находится курсор?
        boolean inQuotes = isInsideQuotes(before);
        int lastPct = before.lastIndexOf('%');
        int lastBrace = before.lastIndexOf('{');

        // Внутри текстовой строки "..." показываем ТОЛЬКО %плейсхолдеры% или %{переменные}%, чтобы не мешать писать обычный текст!
        if (inQuotes) {
            if (lastBrace > lastPct && before.indexOf('}', lastBrace) < 0) {
                return suggestVariables(lines, before, lastBrace, manual);
            }
            if (lastPct >= 0 && countPercentsSinceQuote(before) % 2 == 1) {
                String phPrefix = before.substring(lastPct).toLowerCase(Locale.ROOT);
                if (phPrefix.indexOf(' ') < 0 || phPrefix.startsWith("%targeted") || phPrefix.startsWith("%nbt")) {
                    return suggestPlaceholders(lines, lineIdx, lastPct, phPrefix);
                }
            }
            int resStart = findResourceTokenStart(before);
            String resTok = before.substring(resStart);
            ClientResourceCatalog.Kind qKind = detectResourceKind(lines, lineIdx, before, resStart);
            if (resTok.contains(":") || (qKind != ClientResourceCatalog.Kind.ALL && (manual || resTok.length() >= 2))) {
                Match rm = suggestResources(resStart, resTok, qKind);
                if (rm != null) {
                    return rm;
                }
            }
            return null;
        }

        // Если строка уже закончена двоеточием ':' (например, написали "on join:" или "else:") — не мешаем Enter'у!
        if (!manual && trimmed.endsWith(":")) {
            return null;
        }

        // 3. Ввод переменной {...} в любом месте строки
        if (lastBrace >= 0 && before.indexOf('}', lastBrace) < 0) {
            String varPart = before.substring(lastBrace);
            if (varPart.indexOf(' ') < 0 && varPart.indexOf('"') < 0) {
                Match vm = suggestVariables(lines, before, lastBrace, true);
                if (vm != null) {
                    return vm;
                }
            }
        }

        // 4. Ввод плейсхолдера %...% или ресурса namespace:path вне кавычек (со строгой фильтрацией по контексту!)
        int resStart = findResourceTokenStart(before);
        String resTok = before.substring(resStart);
        if (resTok.contains(":")) {
            ClientResourceCatalog.Kind rKind = detectResourceKind(lines, lineIdx, before, resStart);
            Match rm = suggestResources(resStart, resTok, rKind);
            if (rm != null) {
                return rm;
            }
        }
        int wordStart = findTokenStart(before);
        String word = before.substring(wordStart).toLowerCase(Locale.ROOT);
        if (word.startsWith("%")) {
            return suggestPlaceholders(lines, lineIdx, wordStart, word);
        }

        // Определяем родительский контекст по отступам выше (код / open screen / list / define)
        int curIndent = measureIndent(line);
        BlockKind blockKind = detectBlockKind(lines, lineIdx, curIndent);

        // 5. ВЕРХНИЙ УРОВЕНЬ (без отступа): события "on ...:" (включая "on player"!), command, every, function, define
        if (!indented) {
            if (trimmed.isEmpty() && !manual) {
                return null;
            }
            List<Scored> scored = new ArrayList<>();
            String q = trimmed.toLowerCase(Locale.ROOT);
            if (q.startsWith("on ") || q.equals("on") || "on".startsWith(q)) {
                scorePool(EVENTS, q, true, scored);
            }
            if (!q.startsWith("on ")) {
                scorePool(TOP_STRUCTURES, q, true, scored);
                if (scored.isEmpty()) {
                    scorePool(EVENTS, q, true, scored);
                }
            }
            return packResult(indentCols, trimmed, scored, manual);
        }

        // 6. Контекст внутри DEFINE блоков (item/block/entity/region/particle/loot)
        if (blockKind == BlockKind.DEFINE_ITEM || blockKind == BlockKind.DEFINE_BLOCK || blockKind == BlockKind.DEFINE_ENTITY) {
            if (!manual && trimmed.length() < 2) {
                return null;
            }
            List<Scored> scored = new ArrayList<>();
            scorePool(DEFINE_PROPS, trimmed.toLowerCase(Locale.ROOT), true, scored);
            return packResult(indentCols, trimmed, scored, manual);
        }
        if (blockKind == BlockKind.DEFINE_ATTRIBUTE || blockKind == BlockKind.DEFINE_KEYBIND || blockKind == BlockKind.DEFINE_REGION || blockKind == BlockKind.DEFINE_PARTICLE
                || blockKind == BlockKind.DEFINE_LOOT || blockKind == BlockKind.DEFINE_PATROL || blockKind == BlockKind.DEFINE_AI) {
            if (!manual && trimmed.length() < 2) {
                return null;
            }
            List<Spec> pool = switch (blockKind) {
                case DEFINE_ATTRIBUTE -> ATTRIBUTE_PROPS;
                case DEFINE_KEYBIND -> KEYBIND_PROPS;
                case DEFINE_REGION -> REGION_PROPS;
                case DEFINE_PARTICLE -> PARTICLE_PROPS;
                case DEFINE_PATROL -> PATROL_PROPS;
                case DEFINE_AI -> AI_PROPS;
                default -> LOOT_PROPS;
            };
            List<Scored> scored = new ArrayList<>();
            scorePool(pool, trimmed.toLowerCase(Locale.ROOT), true, scored);
            return packResult(indentCols, trimmed, scored, manual);
        }

        // 7. Контекст внутри OPEN SCREEN / UPDATE SCREEN / CREATE HUD / LIST
        if (blockKind == BlockKind.SCREEN || blockKind == BlockKind.HUD || blockKind == BlockKind.LIST) {
            int firstSpace = trimmed.indexOf(' ');
            if (firstSpace < 0) {
                // Пользователь печатает тип элемента (box, text, button, player, entity, row...)
                if (!manual && trimmed.length() < 2) {
                    return null;
                }
                List<Scored> scored = new ArrayList<>();
                String q = trimmed.toLowerCase(Locale.ROOT);
                if (blockKind == BlockKind.LIST) {
                    scorePool(GUI_LIST_ROWS, q, true, scored);
                } else {
                    scorePool(GUI_ELEMENTS, q, true, scored);
                }
                return packResult(indentCols, trimmed, scored, manual);
            } else {
                // Пользователь дописывает модификатор в конце строки GUI-элемента (anchor, hover_sound, on_hover, tooltip...)
                if (!manual && word.length() < 2) {
                    return null;
                }
                List<Scored> scored = new ArrayList<>();
                scorePool(GUI_MODIFIERS, word, false, scored);
                return packResult(wordStart, word, scored, manual);
            }
        }

        // 8. ОБЫЧНЫЙ БЛОК КОДА: разбираем подконтекст (хвостовые опции / условие / выражение / начало эффекта)
        String lowerTrimmed = trimmed.toLowerCase(Locale.ROOT);

        // 8.0. Хвостовые опции в уже начатых командах (attach prop / create world screen / play block animation / spawn vfx)
        List<Spec> inlineMods = detectInlineCommandMods(lowerTrimmed);
        if (inlineMods != null) {
            if (!manual && word.length() < 2) {
                return null;
            }
            List<Scored> scored = new ArrayList<>();
            scorePool(inlineMods, word, false, scored);
            Match m = packResult(wordStart, word, scored, manual);
            if (m != null) {
                return m;
            }
        }

        // 8a. Контекст условия: после "if ", "else if ", "while ", а также после " and " / " or " внутри if/while
        int condExprStart = conditionClauseOffset(before, indentCols);
        if (condExprStart >= 0) {
            String clause = before.substring(condExprStart).stripLeading();
            int replaceAt = before.length() - clause.length();
            if (!manual && clause.length() < 2) {
                return null;
            }
            String cq = clause.toLowerCase(Locale.ROOT);
            List<Scored> scored = new ArrayList<>();
            // Если уже написана цель (например "player is l" или "targeted entity "), подсказываем и хвост условия, и целые шаблоны
            scorePool(CONDITIONS, cq, false, scored);
            scorePool(EXPRESSIONS, cq, false, scored);
            if (!word.isEmpty() && word.length() >= 2 && scored.isEmpty()) {
                scorePool(CONDITIONS, word, false, scored);
                scorePool(EXPRESSIONS, word, false, scored);
                return packResult(wordStart, word, scored, manual);
            }
            return packResult(replaceAt, clause, scored, manual);
        }

        // 8b. Контекст значения/выражения: после "to ", "by ", "with ", "from ", "return ", "(", ",", "+", "-", "*", "/"
        int valStart = valueClauseOffset(before, indentCols);
        if (valStart >= 0) {
            String valClause = before.substring(valStart).stripLeading();
            int replaceAt = before.length() - valClause.length();
            if (!manual && valClause.length() < 2) {
                return null;
            }
            String vq = valClause.toLowerCase(Locale.ROOT);
            List<Scored> scored = new ArrayList<>();
            scorePool(EXPRESSIONS, vq, false, scored);
            scoreUserFunctions(lines, vq, scored);
            if (scored.isEmpty() && word.length() >= 2 && wordStart > replaceAt) {
                scorePool(EXPRESSIONS, word, false, scored);
                return packResult(wordStart, word, scored, manual);
            }
            return packResult(replaceAt, valClause, scored, manual);
        }

        // 8c. Начало строки действия: эффекты + конструкции потока + пользовательские функции скрипта
        if (!manual && trimmed.length() < 2) {
            return null;
        }
        // Если пользователь поставил пробел после длинной законченной команды и ничего не совпадёт префиксно — не спамим
        List<Scored> scored = new ArrayList<>();
        scorePool(FLOW, lowerTrimmed, true, scored);
        scorePool(EFFECTS, lowerTrimmed, true, scored);
        scoreUserFunctions(lines, lowerTrimmed, scored);

        // Если человек в конце длинной команды начал печатать выражение в последнем слове (например "send round")
        if (scored.isEmpty() && word.length() >= 3 && wordStart > indentCols) {
            scorePool(EXPRESSIONS, word, false, scored);
            return packResult(wordStart, word, scored, manual);
        }
        return packResult(indentCols, trimmed, scored, manual);
    }

    private record Scored(Spec spec, int score) {
    }

    /**
     * Умное ранжирование по префиксу строки, префиксам отдельных слов по порядку и поисковым тегам/алиасам
     * (благодаря чему "on player" находит все события игрока, а "set leash" или "leash block" — нужные формы поводка!).
     */
    private static void scorePool(List<Spec> pool, String query, boolean statementMode, List<Scored> out) {
        String q = query.strip().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            for (Spec sp : pool) {
                out.add(new Scored(sp, 50));
            }
            return;
        }
        String[] qTokens = q.split("\\s+");
        boolean endsWithSpace = !query.isEmpty() && Character.isWhitespace(query.charAt(query.length() - 1));

        for (Spec sp : pool) {
            String cleanTpl = sp.template.replace("$0", "").toLowerCase(Locale.ROOT);
            // Не предлагаем шаблон, если строка уже один-в-один совпадает с ним
            if (cleanTpl.equals(q)) {
                continue;
            }
            int sc = computeScore(cleanTpl, sp.searchTokens, q, qTokens, endsWithSpace, statementMode);
            if (sc > 0) {
                out.add(new Scored(sp, sc));
            }
        }
    }

    private static int computeScore(String cleanTpl, String searchHaystack, String q, String[] qTokens,
                                    boolean endsWithSpace, boolean statementMode) {
        // 1. Точное совпадение с начала шаблона — наивысший приоритет
        if (cleanTpl.startsWith(q)) {
            return 1000 - Math.min(200, cleanTpl.length());
        }
        // Если пользователь только что нажал пробел в длинной строке (3+ слов), не вываливаем далёкие fuzzy-совпадения
        if (endsWithSpace && qTokens.length >= 3 && !searchHaystack.contains(q)) {
            return 0;
        }

        String[] tplWords = splitWords(cleanTpl);
        String[] searchWords = splitWords(searchHaystack);

        // 2. Все слова запроса по порядку являются префиксами слов шаблона (напр. "set pos screen" -> "set position of screen...")
        int ti = 0;
        int matchedInTpl = 0;
        for (String qt : qTokens) {
            while (ti < tplWords.length) {
                if (tplWords[ti].startsWith(qt)) {
                    matchedInTpl++;
                    ti++;
                    break;
                }
                ti++;
            }
        }
        if (matchedInTpl == qTokens.length) {
            boolean firstWordMatches = tplWords.length > 0 && tplWords[0].startsWith(qTokens[0]);
            return (firstWordMatches ? 780 : 620) - Math.min(120, cleanTpl.length());
        }

        // 3. Все слова запроса совпадают как префиксы слов в поисковых ключевых словах / алиасах
        //    (например: "on player" -> searchWords содержит "on" и "player" у всех событий игрока!)
        for (String qt : qTokens) {
            if (qt.length() < 2 && !qt.equals("on") && !qt.equals("if")) {
                return 0;
            }
            boolean tokenFound = false;
            for (String sw : searchWords) {
                if (sw.startsWith(qt)) {
                    tokenFound = true;
                    break;
                }
            }
            if (!tokenFound) {
                return 0;
            }
        }
        // Для однословного короткого запроса в режиме начала строки требуем совпадение первого слова или сильного тега
        if (statementMode && qTokens.length == 1 && q.length() < 3) {
            if (tplWords.length == 0 || !tplWords[0].startsWith(q)) {
                return 0;
            }
        }
        boolean sameHead = tplWords.length > 0 && qTokens.length > 0 && tplWords[0].equals(qTokens[0]);
        return (sameHead ? 520 : 360) - Math.min(100, cleanTpl.length());
    }

    private static String[] splitWords(String s) {
        return s.replaceAll("[^a-zа-яё0-9_%#-]+", " ").trim().split("\\s+");
    }

    private static Match packResult(int replaceFrom, String currentTyped, List<Scored> scored, boolean manual) {
        if (scored.isEmpty()) {
            return null;
        }
        scored.sort(Comparator.comparingInt(Scored::score).reversed());
        List<Item> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Scored sc : scored) {
            Item item = sc.spec.toItem();
            if (item.insertText().equalsIgnoreCase(currentTyped)) {
                continue;
            }
            if (seen.add(item.label())) {
                out.add(item);
                if (out.size() >= 24) {
                    break;
                }
            }
        }
        return out.isEmpty() ? null : new Match(replaceFrom, out);
    }

    /** Собирает все {переменные} и {списки::*} из открытого документа и подсказывает их! */
    private static Match suggestVariables(List<String> lines, String before, int bracePos, boolean manual) {
        String typed = before.substring(bracePos).toLowerCase(Locale.ROOT); // например "{-td"
        Set<String> vars = new LinkedHashSet<>();
        for (String ln : lines) {
            if (ln == null || ln.stripLeading().startsWith("#")) {
                continue;
            }
            Matcher m = VAR_SCAN.matcher(ln);
            while (m.find()) {
                String full = "{" + m.group(1) + "}";
                if (full.length() > 2 && !full.equalsIgnoreCase(typed)) {
                    vars.add(full);
                }
            }
        }
        List<Item> items = new ArrayList<>();
        for (String v : vars) {
            if (v.toLowerCase(Locale.ROOT).startsWith(typed)) {
                boolean isCallLocal = v.startsWith("{_");
                boolean isTemp = v.startsWith("{-");
                boolean isList = v.endsWith("::*}");
                String hint = isList
                        ? (isCallLocal ? "локальный список вызова" : "список скрипта")
                        : (isCallLocal ? "локальная переменная вызова" : (isTemp ? "временная переменная" : "глобальная переменная"));
                items.add(new Item(v, v, v.length(), "VAR", COL_VAR, hint));
                if (items.size() >= 18) {
                    break;
                }
            }
        }
        if (items.isEmpty() && typed.equals("{") && manual) {
            items.add(new Item("{_local}", "{_$0}", 2, "VAR", COL_VAR, "локальная переменная вызова (функция/ивент)"));
            items.add(new Item("{-temp}", "{-$0}", 2, "VAR", COL_VAR, "временная переменная в RAM"));
            items.add(new Item("{global::%player%}", "{$0::%player%}", 1, "VAR", COL_VAR, "постоянная переменная игрока"));
        }
        return items.isEmpty() ? null : new Match(bracePos, items);
    }

    /** Подсказывает %плейсхолдеры%, поднимая наверх те, которые относятся к текущему событию "on ...:". */
    private static Match suggestPlaceholders(List<String> lines, int lineIdx, int startPos, String prefix) {
        String curEvent = findEnclosingEvent(lines, lineIdx);
        List<Scored> scored = new ArrayList<>();
        for (Spec sp : PLACEHOLDERS) {
            String low = sp.template.toLowerCase(Locale.ROOT);
            if (low.startsWith(prefix) && !low.equals(prefix)) {
                int bonus = (!curEvent.isEmpty() && sp.searchTokens.contains(curEvent)) ? 300 : 0;
                scored.add(new Scored(sp, 800 + bonus - low.length()));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::score).reversed());
        List<Item> out = new ArrayList<>();
        for (Scored sc : scored) {
            out.add(sc.spec.toItem());
            if (out.size() >= 16) {
                break;
            }
        }
        return out.isEmpty() ? null : new Match(startPos, out);
    }

    /** Сканирует объявленные в этом файле функции "function Name(a: type, ...):" и предлагает их вызовы! */
    private static void scoreUserFunctions(List<String> lines, String query, List<Scored> out) {
        if (query.isEmpty()) {
            return;
        }
        for (String ln : lines) {
            if (ln == null) continue;
            Matcher m = FUNC_SCAN.matcher(ln);
            if (m.find()) {
                String fnName = m.group(1);
                String params = m.group(2).strip();
                String tpl = params.isEmpty() ? fnName + "()" : fnName + "($0)";
                String lbl = fnName + "(" + params + ")";
                Spec sp = new Spec(tpl, lbl, "FUN", COL_FUNC, "функция скрипта", fnName.toLowerCase(Locale.ROOT));
                if (fnName.toLowerCase(Locale.ROOT).startsWith(query)) {
                    out.add(new Scored(sp, 920 - fnName.length()));
                }
            }
        }
    }

    private static BlockKind detectBlockKind(List<String> lines, int lineIdx, int curIndent) {
        if (curIndent <= 0) {
            return BlockKind.NONE;
        }
        boolean sawListParent = false;
        for (int i = lineIdx - 1; i >= 0; i--) {
            String s = lines.get(i);
            if (s == null) continue;
            String tr = s.strip();
            if (tr.isEmpty() || tr.startsWith("#")) continue;
            int ind = measureIndent(s);
            if (ind < curIndent) {
                String low = tr.toLowerCase(Locale.ROOT);
                if (low.startsWith("list ") && low.endsWith(":")) {
                    sawListParent = true;
                    curIndent = ind;
                    continue;
                }
                if ((low.startsWith("open screen ") || low.startsWith("update screen")
                        || low.startsWith("overlay screen ") || low.startsWith("attach screen ")
                        || low.startsWith("create world screen ") || low.startsWith("update world screen ")
                        || low.startsWith("create 3d screen ") || low.startsWith("update 3d screen ")) && low.endsWith(":")) {
                    return sawListParent ? BlockKind.LIST : BlockKind.SCREEN;
                }
                if ((low.startsWith("create hud ") || low.startsWith("update hud")) && low.endsWith(":")) {
                    return BlockKind.HUD;
                }
                if ((low.startsWith("define item ") || low.startsWith("define armor ")
                        || low.startsWith("define recipe ") || low.startsWith("define skin ")
                        || low.startsWith("define tab ")) && low.endsWith(":")) {
                    return BlockKind.DEFINE_ITEM;
                }
                if (low.startsWith("define block ") && low.endsWith(":")) {
                    return BlockKind.DEFINE_BLOCK;
                }
                if ((low.startsWith("define entity ") || low.startsWith("define mob ") || low.startsWith("define boss ")) && low.endsWith(":")) {
                    return BlockKind.DEFINE_ENTITY;
                }
                if (low.startsWith("define attribute ") && low.endsWith(":")) return BlockKind.DEFINE_ATTRIBUTE;
                if ((low.startsWith("define keybind ") || low.startsWith("define key ")) && low.endsWith(":")) return BlockKind.DEFINE_KEYBIND;
                if ((low.startsWith("define region ") || low.startsWith("define zone ")) && low.endsWith(":")) {
                    return BlockKind.DEFINE_REGION;
                }
                if (low.startsWith("define patrol ") && low.endsWith(":")) {
                    return BlockKind.DEFINE_PATROL;
                }
                if (low.startsWith("define ai ") && low.endsWith(":")) {
                    return BlockKind.DEFINE_AI;
                }
                if ((low.startsWith("define particle ") || low.startsWith("define vfx ") || low.startsWith("define fx ")) && low.endsWith(":")) {
                    return BlockKind.DEFINE_PARTICLE;
                }
                if (low.startsWith("define loot ") && low.endsWith(":")) {
                    return BlockKind.DEFINE_LOOT;
                }
                if (ind == 0) {
                    return BlockKind.CODE;
                }
                curIndent = ind;
            }
        }
        return BlockKind.CODE;
    }

    private static String findEnclosingEvent(List<String> lines, int lineIdx) {
        for (int i = lineIdx; i >= 0; i--) {
            String s = lines.get(i);
            if (s == null) continue;
            String tr = s.strip();
            if (measureIndent(s) == 0 && tr.toLowerCase(Locale.ROOT).startsWith("on ") && tr.endsWith(":")) {
                return tr.substring(3, tr.length() - 1).strip().toLowerCase(Locale.ROOT);
            }
        }
        return "";
    }

    private static int conditionClauseOffset(String before, int indentCols) {
        String tr = before.substring(indentCols);
        String low = tr.toLowerCase(Locale.ROOT);
        int base = -1;
        if (low.startsWith("if ")) {
            base = indentCols + 3;
        } else if (low.startsWith("else if ")) {
            base = indentCols + 8;
        } else if (low.startsWith("elseif ")) {
            base = indentCols + 7;
        } else if (low.startsWith("while ")) {
            base = indentCols + 6;
        }
        if (base < 0) {
            return -1;
        }
        String afterIf = before.substring(base);
        String lowAfter = afterIf.toLowerCase(Locale.ROOT);
        int lastAnd = lowAfter.lastIndexOf(" and ");
        int lastOr = lowAfter.lastIndexOf(" or ");
        if (lastAnd >= 0 && lastAnd > lastOr) {
            return base + lastAnd + 5;
        }
        if (lastOr >= 0) {
            return base + lastOr + 4;
        }
        return base;
    }

    private static List<Spec> detectInlineCommandMods(String lowerTrimmed) {
        // Активируем хвостовые опции, только когда базовый префикс + аргумент уже введены (есть кавычка или >= 3 слов)
        if (lowerTrimmed.startsWith("attach prop ") && lowerTrimmed.indexOf(' ', 12) > 0) {
            return ATTACH_PROP_MODS;
        }
        if ((lowerTrimmed.startsWith("create world screen ") && lowerTrimmed.indexOf(' ', 20) > 0)
                || (lowerTrimmed.startsWith("create 3d screen ") && lowerTrimmed.indexOf(' ', 17) > 0)) {
            return WORLD_SCREEN_MODS;
        }
        if (lowerTrimmed.startsWith("play block animation ") && lowerTrimmed.contains(" at ")) {
            return BLOCK_ANIM_MODS;
        }
        if ((lowerTrimmed.startsWith("spawn vfx ") || lowerTrimmed.startsWith("play vfx ")
                || lowerTrimmed.startsWith("attach vfx ") || lowerTrimmed.startsWith("spawn particle "))
                && lowerTrimmed.indexOf(' ', 10) > 0) {
            return VFX_MODS;
        }
        return null;
    }

    private static int valueClauseOffset(String before, int indentCols) {
        String tr = before.substring(indentCols);
        String low = tr.toLowerCase(Locale.ROOT);
        // Не перехватываем команды с собственным хвостовым синтаксисом ("to ...", "by ...", "at ..."), чтобы подсказки эффектов не ломались!
        if (low.startsWith("leash ") || low.startsWith("tether ") || low.startsWith("tie ")
                || low.startsWith("send ") || low.startsWith("play ") || low.startsWith("show ")
                || low.startsWith("hide ") || low.startsWith("open ") || low.startsWith("animate ")
                || low.startsWith("attach ") || low.startsWith("detach ")
                || low.startsWith("create world screen ") || low.startsWith("create 3d screen ")
                || low.startsWith("spawn vfx ") || low.startsWith("spawn particle ")
                || low.startsWith("move structure ") || low.startsWith("rotate structure ")) {
            return -1;
        }
        if (low.startsWith("return ")) {
            return indentCols + 7;
        }
        // После арифметики или открывающей скобки/запятой
        for (int i = before.length() - 1; i >= indentCols; i--) {
            char c = before.charAt(i);
            if (c == '(' || c == ',' || c == '+' || c == '*' || c == '/') {
                return i + 1;
            }
        }
        int toIdx = low.lastIndexOf(" to ");
        if (toIdx > 0 && (low.startsWith("set ") || low.startsWith("add "))) {
            return indentCols + toIdx + 4;
        }
        int byIdx = low.lastIndexOf(" by ");
        if (byIdx > 0 && (low.startsWith("heal ") || low.startsWith("damage ") || low.startsWith("feed "))) {
            return indentCols + byIdx + 4;
        }
        return -1;
    }

    private static int measureIndent(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\t') w += 4;
            else if (c == ' ') w += 1;
            else break;
        }
        return w;
    }

    /**
     * Определяет строгий тип ресурса по контексту строки (play sound -> только звуки, texture/image -> только PNG,
     * model -> только модели, anim_file -> только .animation.json, play animation -> только анимации игрока и т.д.).
     */
    private static ClientResourceCatalog.Kind detectResourceKind(List<String> lines, int lineIdx, String before, int tokenStart) {
        String pre = before.substring(0, Math.max(0, Math.min(tokenStart, before.length()))).strip().toLowerCase(Locale.ROOT);
        while (pre.endsWith("\"")) {
            pre = pre.substring(0, pre.length() - 1).strip();
        }
        String lineLow = before.stripLeading().toLowerCase(Locale.ROOT);
        int curIndent = measureIndent(lines.get(lineIdx));
        BlockKind bk = detectBlockKind(lines, lineIdx, curIndent);

        // 1. Ключи в define-блоках ("key: ...")
        int colonIdx = lineLow.indexOf(':');
        if (colonIdx > 0 && colonIdx < tokenStart && (bk == BlockKind.DEFINE_BLOCK || bk == BlockKind.DEFINE_ITEM
                || bk == BlockKind.DEFINE_ENTITY || bk == BlockKind.DEFINE_REGION || bk == BlockKind.DEFINE_PARTICLE
                || bk == BlockKind.DEFINE_LOOT || bk == BlockKind.DEFINE_AI)) {
            String key = lineLow.substring(0, colonIdx).strip();
            switch (key) {
                case "music", "ambient_sound", "death_sound", "hurt_sound", "step_sound", "click_sound", "hover_sound" -> {
                    return ClientResourceCatalog.Kind.SOUND;
                }
                case "sound" -> {
                    return bk == BlockKind.DEFINE_BLOCK ? ClientResourceCatalog.Kind.ALL : ClientResourceCatalog.Kind.SOUND;
                }
                case "texture", "glow_texture", "sprite", "icon", "cape", "layer", "background_image" -> {
                    return ClientResourceCatalog.Kind.TEXTURE;
                }
                case "skin" -> {
                    return ClientResourceCatalog.Kind.SKIN_SOURCE;
                }
                case "model", "geo_model" -> {
                    return ClientResourceCatalog.Kind.MODEL_FILE;
                }
                case "animation", "anim_file", "geo_animation" -> {
                    return ClientResourceCatalog.Kind.GEO_ANIM_FILE;
                }
                case "hold_player_animation", "release_player_animation", "player_anim" -> {
                    return ClientResourceCatalog.Kind.ANIMATION;
                }
                case "font" -> {
                    return ClientResourceCatalog.Kind.FONT;
                }
                case "result", "return_item", "ingredients", "keys", "entry", "item" -> {
                    return ClientResourceCatalog.Kind.ITEM;
                }
                case "spawn_entity" -> {
                    return ClientResourceCatalog.Kind.GEO_OR_ENTITY;
                }
                default -> {}
            }
        }

        // 2. Последнее ключевое слово прямо перед токеном (работает и в длинных строках с несколькими опциями!)
        String lastKw = lastKeywordBefore(pre);
        switch (lastKw) {
            case "sound", "click_sound", "click-sound", "hover_sound", "hover-sound", "hsound", "csound", "music" -> {
                return ClientResourceCatalog.Kind.SOUND;
            }
            case "texture", "glow_texture", "glow-texture", "sprite", "image", "cape", "layer", "bg_tex", "fill_tex", "fill", "background" -> {
                return ClientResourceCatalog.Kind.TEXTURE;
            }
            case "icon" -> {
                return lineLow.startsWith("set waypoint ") ? ClientResourceCatalog.Kind.WAYPOINT_ICON : ClientResourceCatalog.Kind.TEXTURE;
            }
            case "skin" -> {
                return ClientResourceCatalog.Kind.SKIN_SOURCE;
            }
            case "model", "geo_model", "geo-model" -> {
                return ClientResourceCatalog.Kind.MODEL_FILE;
            }
            case "anim_file", "anim-file", "geo_animation" -> {
                return ClientResourceCatalog.Kind.GEO_ANIM_FILE;
            }
            case "font" -> {
                return ClientResourceCatalog.Kind.FONT;
            }
            case "item", "slot", "helmet", "chestplate", "leggings", "boots", "weapon", "hand", "offhand", "holding" -> {
                return ClientResourceCatalog.Kind.ITEM;
            }
            case "entity", "mob" -> {
                return ClientResourceCatalog.Kind.GEO_OR_ENTITY;
            }
            default -> {}
        }

        // 3. Начало команды (play sound, stop sound, play animation, give, set block, spawn, image, decal...)
        if (lineLow.startsWith("play sound ") || lineLow.startsWith("stop sound ") || lineLow.startsWith("play music ")) {
            return ClientResourceCatalog.Kind.SOUND;
        }
        if (lineLow.startsWith("play animation ") || lineLow.startsWith("play player animation ")
                || lineLow.startsWith("stop animation ") || lineLow.startsWith("stop player animation ")) {
            return ClientResourceCatalog.Kind.ANIMATION;
        }
        if (lineLow.startsWith("image ") || lineLow.startsWith("place decal ") || lineLow.startsWith("spawn decal ")
                || lineLow.startsWith("set loading screen ")) {
            return ClientResourceCatalog.Kind.TEXTURE;
        }
        if (lineLow.startsWith("set skin ")) {
            return ClientResourceCatalog.Kind.SKIN_SOURCE;
        }
        if (lineLow.startsWith("give ") || lineLow.startsWith("drop ") || lineLow.startsWith("set block")
                || lineLow.startsWith("set blocks") || lineLow.startsWith("slot ")) {
            return ClientResourceCatalog.Kind.ITEM;
        }
        if ((lineLow.startsWith("spawn ") || lineLow.startsWith("summon "))
                && !lineLow.startsWith("spawn npc") && !lineLow.startsWith("spawn vfx")
                && !lineLow.startsWith("spawn particle") && !lineLow.startsWith("spawn decal")
                && !lineLow.startsWith("spawn spotlight")) {
            return ClientResourceCatalog.Kind.GEO_OR_ENTITY;
        }
        return ClientResourceCatalog.Kind.ALL;
    }

    private static String lastKeywordBefore(String pre) {
        if (pre.isEmpty()) return "";
        String[] parts = pre.split("[\\s=,(:]+");
        for (int i = parts.length - 1; i >= 0; i--) {
            String p = parts[i].strip();
            if (!p.isEmpty() && !p.equals("of") && !p.equals("to") && !p.equals("at") && !p.equals("from") && !p.equals("with")) {
                return p;
            }
        }
        return "";
    }

    private static Match suggestResources(int tokenStart, String rawToken, ClientResourceCatalog.Kind filter) {
        List<ClientResourceCatalog.Entry> found = ClientResourceCatalog.suggest(rawToken, filter, 32);
        if (found.isEmpty()) {
            return null;
        }
        boolean ru = "ru".equals(com.scriptcraft.lang.Messages.language());
        List<Item> items = new ArrayList<>(found.size());
        for (ClientResourceCatalog.Entry e : found) {
            String badge;
            int col;
            String kindLbl;
            switch (e.kind()) {
                case SOUND -> { badge = "SND"; col = 0xFF4ADE80; kindLbl = ru ? "звук" : "sound"; }
                case TEXTURE -> { badge = "TEX"; col = 0xFFF472B6; kindLbl = ru ? "текстура (.png)" : "texture (.png)"; }
                case MODEL_FILE -> { badge = "GEO"; col = 0xFFFBBF24; kindLbl = e.id().endsWith(".geo.json") ? (ru ? "3D Geo-модель" : "3D Geo model") : (ru ? "JSON-модель" : "JSON model"); }
                case GEO_ANIM_FILE -> { badge = "ANM"; col = 0xFFA78BFA; kindLbl = ru ? "Geo-анимация" : "Geo animation"; }
                case ANIMATION -> { badge = "ANM"; col = 0xFFC084FC; kindLbl = ru ? "анимация игрока" : "player animation"; }
                case SKIN_SOURCE -> { badge = "SKN"; col = 0xFFFB923C; kindLbl = ru ? "скин" : "skin"; }
                case FONT -> { badge = "FNT"; col = 0xFFFDE047; kindLbl = ru ? "шрифт" : "font"; }
                case ITEM -> { badge = "ITM"; col = 0xFF38BDF8; kindLbl = ru ? "предмет / блок" : "item / block"; }
                case GEO_OR_ENTITY -> { badge = "ENT"; col = 0xFFF87171; kindLbl = ru ? "сущность / модель" : "entity / model"; }
                default -> { badge = e.tag().toUpperCase(Locale.ROOT); col = 0xFF38BDF8; kindLbl = ru ? "ресурс" : "resource"; }
            }
            items.add(new Item(e.id(), e.id(), e.id().length(), badge, col, kindLbl));
        }
        return new Match(tokenStart, items);
    }

    private static int findResourceTokenStart(String before) {
        int i = before.length();
        while (i > 0) {
            char c = before.charAt(i - 1);
            if (Character.isWhitespace(c) || c == '(' || c == ')' || c == ',' || c == '"' || c == '=') {
                break;
            }
            i--;
        }
        return i;
    }

    private static int findTokenStart(String before) {
        int i = before.length();
        while (i > 0) {
            char c = before.charAt(i - 1);
            if (Character.isWhitespace(c) || c == '(' || c == ')' || c == ',' || c == ':' || c == '"') {
                break;
            }
            i--;
        }
        return i;
    }

    private static boolean isInsideQuotes(String before) {
        int q = 0;
        for (int i = 0; i < before.length(); i++) {
            if (before.charAt(i) == '"') {
                q++;
            }
        }
        return (q % 2) == 1;
    }

    private static int countPercentsSinceQuote(String before) {
        int lastQ = before.lastIndexOf('"');
        int cnt = 0;
        for (int i = Math.max(0, lastQ + 1); i < before.length(); i++) {
            if (before.charAt(i) == '%') {
                cnt++;
            }
        }
        return cnt;
    }
}
