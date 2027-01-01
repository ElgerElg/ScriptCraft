package com.scriptcraft.script.runtime;

import com.scriptcraft.lang.Feedback;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.ExprParser;
import com.scriptcraft.script.parser.ParseException;
import com.scriptcraft.script.variables.VariableStore;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Контекст одного запуска скрипта: сервер, игрок (если есть), источник команды,
 * плейсхолдеры (%player%, %player's world%, %%текст%%...), доступ к переменным {name} и лимит выполнения.
 */
public final class ExecutionContext {
    /** В кавычках значение переменной только так: %{имя}%. Голые {имя} в тексте остаются как есть. */
    private static final Pattern TEXT_VARIABLE = Pattern.compile("%\\{([^{}]+)}%");
    /** Цветовые коды в стиле Bukkit: &a, &l ... -> §a, §l. */
    private static final Pattern COLOR = Pattern.compile("&([0-9a-fk-orA-FK-OR])");

    /** Клиентские реактивные плейсхолдеры HUD/экранов/вейпоинтов (считаются на клиенте каждый кадр). */
    private static final Set<String> CLIENT_UI_PLACEHOLDERS = Set.of(
            "health", "max_health", "absorption", "food", "saturation", "armor",
            "air", "max_air", "xp", "level", "fps", "client_fps", "client fps", "ping", "client_ping", "client ping",
            "speed", "bps", "compass_yaw", "yaw", "pitch", "cooldown",
            "durability", "max_durability", "client_x", "client_y", "client_z",
            "biome", "time_hhmm", "compass_dir", "held_item",
            "client_time", "client time", "client_time_sec", "client time sec", "client_time_seconds", "client time seconds",
            "client_date", "client date", "client_datetime", "client datetime", "client_date_time", "client date time",
            "client_download_percent", "client_reload_percent", "client_loading_percent",
            "client_downloaded_files", "client_remaining_files", "client_total_files",
            "client_download_file", "client_download_file_name",
            "value", "max", "percent", "distance", "element"
    );

    /** Проверяет, является ли плейсхолдер клиентским (включая живые привязки %keybind:id%, %keybind_short:id%, %keybind_code:id%, %key:id%). */
    public static boolean isClientUiPlaceholder(String key) {
        if (key == null || key.isEmpty()) return false;
        if (CLIENT_UI_PLACEHOLDERS.contains(key)) return true;
        return key.startsWith("keybind:") || key.startsWith("keybind_short:") || key.startsWith("keybind-short:")
                || key.startsWith("keybind_code:") || key.startsWith("keybind-code:")
                || key.startsWith("key:") || key.startsWith("key_short:") || key.startsWith("key-short:")
                || key.startsWith("key_code:") || key.startsWith("key-code:");
    }

    /** Законные событийные/контекстные одиночные плейсхолдеры (даже если в данной ветке не заданы -> <none>). */
    private static final Set<String> KNOWN_EVENT_PLACEHOLDERS = Set.of(
            "player", "uuid", "online", "script", "args", "command", "message",
            "attacker", "attacker_name", "attacker_type",
            "victim", "victim_name", "victim_type",
            "shooter", "projectile", "cause", "damage",
            "block", "x", "y", "z", "from_x", "from_y", "from_z",
            "yaw", "pitch", "from_yaw", "from_pitch", "distance", "moved", "turned",
            "clicked_entity", "clicked_entity_name", "clicked_player",
            "npc", "npc_name", "item", "amount", "from", "world", "gamemode",
            "sneaking", "sprinting", "key", "keybind", "key_short", "key_code", "screen", "menu",
            "loop-player", "loop-entity", "loop-entity-uuid", "loop-block", "loop-location", "loop-x", "loop-y", "loop-z", "loop-world", "loop-index", "loop-value", "loop-number", "loop-item", "loop-slot", "loop-waypoint", "loop-distance", "loop-text",
            "remaining_time", "remaining_seconds",
            "targeted", "location", "tool", "nl", "newline",
            "prefix", "suffix", "group", "groups", "element",
            "position", "tab-position", "tab_position", "root_command",
            "ray_hit", "ray_x", "ray_y", "ray_z", "ray_distance", "ray_block", "ray_face",
            "ray_entity", "ray_entity_uuid", "ray_bone",
            "forward", "sideways", "jump", "vehicle", "vehicle_uuid", "button",
            "percent", "progress", "download_percent", "downloaded", "downloaded_files",
            "remaining", "remaining_files", "total", "total_files",
            "downloaded_bytes", "total_bytes", "remaining_bytes",
            "downloaded_mb", "total_mb", "remaining_mb",
            "file", "current_file", "file_name",
            "reload_percent", "reload_source", "source",
            "ai_state", "old_state", "new_state", "patrol", "waypoint", "waypoint_index",
            "entity", "entity_uuid", "event_entity", "event_entity_uuid", "target", "target_uuid",
            "target_name", "target_id", "target_kind", "target_type", "target_npc",
            "target_hp", "target_max_hp", "target_block", "parent_block", "target_facing", "facing",
            "target_distance", "target_x", "target_y", "target_z",
            "target_prefix", "target_suffix", "target_group", "target_groups", "target_display_name",
            "target_world", "target_world_name", "target_biome", "target_gamemode", "target_ping",
            "target_food", "target_armor", "target_level", "target_xp",
            "target_tool", "target_held_item", "target_offhand",
            "target_helmet", "target_chestplate", "target_leggings", "target_boots",
            "target_sneaking", "target_sprinting", "target_flying",
            "old_target", "old_target_name", "old_target_id", "old_target_kind", "old_target_type",
            "old_target_block", "old_parent_block", "old_target_distance",
            "old_target_prefix", "old_target_suffix", "old_target_group",
            "sound_x", "sound_y", "sound_z"
    );

    private static final Pattern EPHEMERAL_EXPR_REF = Pattern.compile(
            "(?i)\\b(?:loop-(?:player|entity|entity-uuid|block|item|slot|value|index|number|location|world|x|y|z|waypoint|distance|text)(?:-\\d+)?|"
                    + "arg-?\\d+|args|"
                    + "(?:player|offline-player|text|number|integer|item|block|world)-argument|"
                    + "event-(?:block|entity|item|world|location|player)|"
                    + "clicked-(?:block|entity|player)|"
                    + "attacker|victim|shooter|projectile|damage|"
                    + "ray_(?:hit|x|y|z|distance|block|face|entity|bone))\\b");

    private static final Pattern EPHEMERAL_EXPR_REF_KEEP_LOOP = Pattern.compile(
            "(?i)\\b(?:arg-?\\d+|args|"
                    + "(?:player|offline-player|text|number|integer|item|block|world)-argument|"
                    + "event-(?:block|entity|item|world|location|player)|"
                    + "clicked-(?:block|entity|player)|"
                    + "attacker|victim|shooter|projectile|damage|"
                    + "ray_(?:hit|x|y|z|distance|block|face|entity|bone))\\b");

    private static final Set<String> LIVE_SERVER_BUILTINS = Set.of(
            "online", "prefix", "suffix", "group", "groups",
            "targeted", "targeted player", "targeted entity", "targeted block",
            "location", "tool"
    );

    /** Живые свойства игрока (если не переопределены одноразовой переменной события, как x/y/z блока в on break). */
    private static final Set<String> LIVE_PLAYER_BUILTINS = Set.of(
            "world", "dimension", "world_name", "gamemode", "x", "y", "z"
    );

    private static final Set<String> STATIC_OR_EPHEMERAL_BUILTINS = Set.of(
            "sender", "command-sender", "executor", "nl", "newline", "script"
    );

    private static final Pattern EXPR_VAR_BRACE = Pattern.compile("\\{([^{}]+)}");
    private static final Pattern IDENT_WORD = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_-]*");

    /** Результат разбора строки HUD в живой шаблон: разделяет глобальные переменные, атрибуты и прочие живые выражения. */
    public record HudTemplate(String template, boolean hasVar, boolean hasAttr, boolean hasLiveExpr) {
        public boolean isDynamic() {
            return hasVar || hasAttr || hasLiveExpr;
        }
    }

    @Nullable
    public static Expression parseStrictExpression(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return cachedStrictExpr(raw.strip());
    }

    private static final int MAX_EXPR_CACHE = 2048;
    private static final ConcurrentHashMap<String, Optional<Expression>> EXPR_CACHE = new ConcurrentHashMap<>();

    @Nullable
    private static Expression cachedStrictExpr(String raw) {
        Optional<Expression> cached = EXPR_CACHE.get(raw);
        if (cached != null) {
            return cached.orElse(null);
        }
        Expression parsed;
        try {
            parsed = ExprParser.parseWholeStrict(raw);
        } catch (ParseException e) {
            parsed = null;
        }
        if (EXPR_CACHE.size() < MAX_EXPR_CACHE) {
            EXPR_CACHE.put(raw, Optional.ofNullable(parsed));
        }
        return parsed;
    }

    private static String applyColorsFast(String s) {
        int amp = s.indexOf('&');
        if (amp < 0) {
            return s;
        }
        char[] chars = s.toCharArray();
        boolean changed = false;
        for (int i = amp; i < chars.length - 1; i++) {
            if (chars[i] == '&') {
                char c = chars[i + 1];
                if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')
                        || (c >= 'k' && c <= 'o') || (c >= 'K' && c <= 'O') || c == 'r' || c == 'R') {
                    chars[i] = '\u00a7';
                    changed = true;
                    i++;
                }
            }
        }
        return changed ? new String(chars) : s;
    }

    private final MinecraftServer server;
    @Nullable
    private final ServerPlayer player;
    @Nullable
    private final CommandSourceStack source;
    private final Map<String, String> variables = new HashMap<>();
    private final ExecutionBudget budget = ExecutionBudget.fromConfig();
    /** Запуск из эффект-команды в чате (?heal player): некоторые эффекты здесь строже. */
    private boolean effectCommand;
    /** Форматирование для клиентского UI (HUD, open screen, вейпоинты), где %health%/%fps% считает клиент. */
    private boolean uiFormat;
    @Nullable
    private Set<String> warnedUnknownExprs;
    /** Текущий игрок цикла "loop <цель>:" (loop-player), null вне цикла. */
    @Nullable
    private ServerPlayer loopPlayer;
    /** Текущая сущность цикла "loop entities/mobs ...:" (loop-entity), null вне цикла. */
    @Nullable
    private net.minecraft.world.entity.Entity loopEntity;
    /** Текущий блок цикла "loop blocks in radius ...:" (loop-block / loop-location), null вне цикла. */
    @Nullable
    private ScriptLocation loopBlockLoc;
    @Nullable
    private String loopBlockId;
    /** Текущий предмет и слот цикла "loop <цель>'s inventory:" (loop-item / loop-slot). */
    @Nullable
    private ItemStack loopItem;
    private int loopSlot = -1;
    /** Текущая глубина вложенности циклов (1, 2, 3...) для loop-value-1, loop-value-2 и т.д. */
    private int loopDepth = 0;
    /** Файл скрипта, чей код сейчас выполняется (владелец созданного HUD); null — эффект-команда в чате. */
    @Nullable
    private String script;
    /** Разобранные аргументы команды и их типы. Пусто вне команды и у команды без списка аргументов. */
    private List<Object> commandArgs = List.of();
    private List<ArgType> commandArgTypes = List.of();
    private int targetQueries;
    private int targetHits;
    /** stop — прервать остальные действия этого запуска. */
    private boolean stopped;
    /** wait — приостановить выполнение и продолжить через waitTicks на главном потоке сервера. */
    private boolean waiting;
    private int waitTicks;
    private int runDepth;
    private final List<Action> continuation = new java.util.ArrayList<>();
    /** Кадры параметров функций. Верхний кадр — текущий вызов. */
    private final ArrayDeque<Map<String, Object>> frames = new ArrayDeque<>();
    /** Кадры истинных локальных переменных {_var} (нижний — корень события/команды, верхние — вызовы function). */
    private final ArrayDeque<Map<String, Object>> localVarFrames = new ArrayDeque<>();
    private final ArrayDeque<Boolean> stopMarks = new ArrayDeque<>();
    private int functionDepth;
    /** cancel event — отменить отменяемое событие Forge (чат, ломание блока, урон...). */
    private boolean cancelled;
    /** set damage to <число> внутри on damage: — изменённая величина урона. */
    @Nullable
    private Float modifiedDamage;
    /** Позиция аргумента (1..N) и список вариантов в "on tab complete:". */
    private int tabPosition;
    @Nullable
    private Map<Integer, List<String>> tabCompletions;

    public ExecutionContext(MinecraftServer server, @Nullable ServerPlayer player, @Nullable CommandSourceStack source) {
        this.server = server;
        this.player = player;
        this.source = source;
        this.localVarFrames.push(new LinkedHashMap<>());
        if (player != null) {
            variables.put("player", player.getGameProfile().getName());
            variables.put("uuid", player.getStringUUID());
        }
        variables.put("online", Integer.toString(server == null ? 0 : server.getPlayerCount()));
    }

    public MinecraftServer server() {
        return server;
    }

    @Nullable
    public ServerPlayer player() {
        return player;
    }

    @Nullable
    public CommandSourceStack source() {
        return source;
    }

    /** Возвращает игрока или бросает ошибку (например, команду вызвали из консоли). */
    public ServerPlayer requirePlayer() {
        if (player == null) {
            throw new ScriptRuntimeException("Это действие требует игрока (команда вызвана не игроком?)");
        }
        return player;
    }

    public boolean isEffectCommand() {
        return effectCommand;
    }

    public void setModifiedDamage(float amount) {
        float clamped = Math.max(0f, amount);
        this.modifiedDamage = clamped;
        this.variables.put("damage", Expression.toText((double) clamped));
    }

    @Nullable
    public Float modifiedDamage() {
        return modifiedDamage;
    }

    public ExecutionContext markEffectCommand() {
        this.effectCommand = true;
        return this;
    }

    public boolean enterUiFormat() {
        boolean prev = this.uiFormat;
        this.uiFormat = true;
        return prev;
    }

    public void exitUiFormat(boolean prev) {
        this.uiFormat = prev;
    }

    public boolean isUiFormat() {
        return uiFormat;
    }

    @Nullable
    public String script() {
        return script;
    }

    private int currentLine;

    public int line() {
        return currentLine;
    }

    public ExecutionContext setLine(int line) {
        this.currentLine = Math.max(0, line);
        return this;
    }

    /** Ставится движком перед запуском обработчика события или команды из файла. */
    public ExecutionContext setScript(@Nullable String script) {
        this.script = script;
        this.currentLine = 0;
        variables.put("script", scriptNameOf(script));
        return this;
    }

    /** Имя скрипта для выражения script и %script%: путь и .sc отброшены. */
    public String scriptName() {
        return scriptNameOf(script);
    }

    private static String scriptNameOf(@Nullable String script) {
        if (script == null || script.isEmpty()) {
            return "";
        }
        String name = script;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        if (name.endsWith(".sc")) {
            name = name.substring(0, name.length() - 3);
        }
        return name;
    }

    /**
     * Создаёт производный контекст для целевого игрока (например при запуске из консоли, on load, every или на другого игрока),
     * сохраняя аргументы команды, параметры функций, локальные переменные {_var}, контекстные плейсхолдеры и циклы,
     * но НЕ перенося чужие живые свойства игрока/блока из родительского события (x/y/z/world/gamemode/prefix...).
     */
    public ExecutionContext forTargetPlayer(ServerPlayer target) {
        if (target == null) {
            return this;
        }
        ExecutionContext copy = new ExecutionContext(this.server, target, target.createCommandSourceStack());
        for (Map.Entry<String, String> me : this.variables.entrySet()) {
            String k = me.getKey();
            if (LIVE_PLAYER_BUILTINS.contains(k) || LIVE_SERVER_BUILTINS.contains(k)) {
                continue;
            }
            copy.variables.put(k, me.getValue());
        }
        copy.variables.put("player", target.getGameProfile().getName());
        copy.variables.put("uuid", target.getStringUUID());
        copy.variables.put("online", Integer.toString(this.server == null ? 0 : this.server.getPlayerCount()));
        copy.effectCommand = this.effectCommand;
        copy.uiFormat = this.uiFormat;
        copy.script = this.script;
        copy.currentLine = this.currentLine;
        copy.commandArgs = this.commandArgs;
        copy.commandArgTypes = this.commandArgTypes;
        copy.loopPlayer = this.loopPlayer;
        copy.loopEntity = this.loopEntity;
        copy.loopBlockLoc = this.loopBlockLoc;
        copy.loopBlockId = this.loopBlockId;
        copy.loopItem = this.loopItem;
        copy.loopSlot = this.loopSlot;
        copy.loopDepth = this.loopDepth;
        var fIt = this.frames.descendingIterator();
        while (fIt.hasNext()) {
            copy.frames.push(new LinkedHashMap<>(fIt.next()));
        }
        copy.localVarFrames.clear();
        var lvIt = this.localVarFrames.descendingIterator();
        while (lvIt.hasNext()) {
            copy.localVarFrames.push(new LinkedHashMap<>(lvIt.next()));
        }
        if (copy.localVarFrames.isEmpty()) {
            copy.localVarFrames.push(new LinkedHashMap<>());
        }
        return copy;
    }

    /** Кладёт arg-1, arg1, arg 1, argument-1, argument 1, %args% и значения для player-argument и остальных. */
    public void setCommandArguments(List<ArgType> types, List<Object> values) {
        commandArgTypes = List.copyOf(types);
        commandArgs = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(values));
        variables.keySet().removeIf(k -> k.matches("(?:arg|argument)[ -]?\\d+"));
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            Object value = values.get(i);
            if (value == null) {
                continue;
            }
            String text = Expression.toText(value);
            if (!all.isEmpty()) {
                all.append(' ');
            }
            all.append(text);
            int idx = i + 1;
            setPlaceholder("arg-" + idx, text);
            setPlaceholder("arg" + idx, text);
            setPlaceholder("arg " + idx, text);
            setPlaceholder("argument-" + idx, text);
            setPlaceholder("argument " + idx, text);
        }
        setPlaceholder("args", all.toString());
    }

    @Nullable
    public Object commandArg(int index) {
        if (index < 1 || index > commandArgs.size()) {
            return null;
        }
        return commandArgs.get(index - 1);
    }

    @Nullable
    public Object commandArgOfType(ArgType type) {
        for (int i = 0; i < commandArgTypes.size() && i < commandArgs.size(); i++) {
            if (commandArgTypes.get(i) == type && commandArgs.get(i) != null) {
                return commandArgs.get(i);
            }
        }
        return null;
    }

    @Nullable
    public ServerPlayer loopPlayer() {
        return loopPlayer;
    }

    /** Ставит игрока цикла (null — выход из цикла); возвращает предыдущего, чтобы вложенные циклы восстанавливали его. */
    @Nullable
    public ServerPlayer setLoopPlayer(@Nullable ServerPlayer player) {
        ServerPlayer previous = loopPlayer;
        loopPlayer = player;
        return previous;
    }

    @Nullable
    public net.minecraft.world.entity.Entity loopEntity() {
        return loopEntity != null ? loopEntity : loopPlayer;
    }

    @Nullable
    public net.minecraft.world.entity.Entity setLoopEntity(@Nullable net.minecraft.world.entity.Entity entity) {
        net.minecraft.world.entity.Entity previous = loopEntity;
        loopEntity = entity;
        return previous;
    }

    @Nullable
    public ScriptLocation loopBlockLocation() {
        return loopBlockLoc;
    }

    @Nullable
    public String loopBlockId() {
        return loopBlockId;
    }

    public ScriptLocation setLoopBlock(@Nullable ScriptLocation loc, @Nullable String blockId) {
        ScriptLocation prev = loopBlockLoc;
        loopBlockLoc = loc;
        loopBlockId = blockId;
        return prev;
    }

    @Nullable
    public ItemStack loopItem() {
        return loopItem;
    }

    public int loopSlot() {
        return loopSlot;
    }

    @Nullable
    public ItemStack setLoopItem(@Nullable ItemStack stack) {
        ItemStack prev = loopItem;
        loopItem = stack;
        return prev;
    }

    public int setLoopSlot(int slot) {
        int prev = loopSlot;
        loopSlot = slot;
        return prev;
    }

    public int enterLoop() {
        return ++loopDepth;
    }

    public void exitLoop() {
        if (loopDepth > 0) {
            loopDepth--;
        }
    }

    public int loopDepth() {
        return loopDepth;
    }

    public void setLoopDepth(int depth) {
        this.loopDepth = Math.max(0, depth);
    }

    /** Нормализует loop_block / loop_location / loop_entity_1 -> loop-block / loop-location / loop-entity-1. */
    public static String normalizeLoopKey(String key) {
        if (key == null || key.length() < 6) {
            return key == null ? "" : key;
        }
        String low = key.toLowerCase(Locale.ROOT);
        if (low.startsWith("loop_") || (low.startsWith("loop-") && low.indexOf('_') >= 0)) {
            return low.replace('_', '-');
        }
        return low;
    }

    @Nullable
    private String liveLoopPlaceholder(String key) {
        return switch (key) {
            case "loop-player" -> loopPlayer == null ? null : loopPlayer.getGameProfile().getName();
            case "loop-entity" -> {
                net.minecraft.world.entity.Entity le = loopEntity();
                yield le == null ? null : le.getName().getString();
            }
            case "loop-entity-uuid" -> {
                net.minecraft.world.entity.Entity le = loopEntity();
                yield le == null ? null : le.getStringUUID();
            }
            case "loop-block" -> loopBlockId;
            case "loop-location" -> loopBlockLoc == null ? null : loopBlockLoc.encode();
            case "loop-x" -> loopBlockLoc == null ? null : Integer.toString((int) Math.floor(loopBlockLoc.x()));
            case "loop-y" -> loopBlockLoc == null ? null : Integer.toString((int) Math.floor(loopBlockLoc.y()));
            case "loop-z" -> loopBlockLoc == null ? null : Integer.toString((int) Math.floor(loopBlockLoc.z()));
            case "loop-item" -> loopItem == null ? null : Expression.Property.itemId(loopItem);
            case "loop-slot" -> loopSlot < 0 ? null : Integer.toString(loopSlot);
            default -> null;
        };
    }

    /** Отметка от Target.resolve: действие выбрало цели, нашлось count игроков. */
    public void noteTargets(int count) {
        targetQueries++;
        targetHits += count;
    }

    /** true, если действия выбирали цели, но ни разу никого не нашли. */
    public boolean hadOnlyEmptyTargets() {
        return targetQueries > 0 && targetHits == 0;
    }

    /** Плейсхолдер события (%key%, %menu%, %item%) или пустая строка. */
    public String placeholder(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        String value = variables.get(key);
        if (value != null) {
            return value;
        }
        String norm = normalizeLoopKey(key);
        if (!norm.equals(key)) {
            value = variables.get(norm);
            if (value != null) {
                return value;
            }
        }
        String live = liveLoopPlaceholder(norm);
        return live == null ? "" : live;
    }

    /** Задаёт плейсхолдер %name% (например, %args% для команд, %message% в on chat). */
    public void setPlaceholder(String name, String value) {
        variables.put(name.toLowerCase(Locale.ROOT), value);
    }

    /** Копия плейсхолдеров для "wait" (продолжение увидит %message% и остальные). */
    public Map<String, String> snapshotPlaceholders() {
        return new HashMap<>(variables);
    }

    /** Возвращает плейсхолдеры события после паузы и обновляет %online% и имя игрока. */
    public void restorePlaceholders(Map<String, String> saved) {
        variables.putAll(saved);
        variables.put("online", Integer.toString(server == null ? 0 : server.getPlayerCount()));
        if (player != null) {
            variables.put("player", player.getGameProfile().getName());
            variables.put("uuid", player.getStringUUID());
        }
    }

    public boolean hasLocal(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        for (Map<String, Object> frame : frames) {
            if (frame.containsKey(key)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public Object local(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        for (Map<String, Object> frame : frames) {
            if (frame.containsKey(key)) {
                return frame.get(key);
            }
        }
        return null;
    }

    public void pushFrame(Map<String, Object> frame) {
        frames.push(frame);
        localVarFrames.push(new LinkedHashMap<>());
    }

    public void popFrame() {
        if (!frames.isEmpty()) {
            frames.pop();
        }
        if (localVarFrames.size() > 1) {
            localVarFrames.pop();
        }
    }

    /** Копия параметров для wait: продолжение видит те же аргументы функции. */
    public Map<String, Object> snapshotLocals() {
        Map<String, Object> all = new LinkedHashMap<>();
        var oldestFirst = frames.descendingIterator();
        while (oldestFirst.hasNext()) {
            all.putAll(oldestFirst.next());
        }
        return all;
    }

    public void restoreLocals(@Nullable Map<String, Object> saved) {
        frames.clear();
        if (saved != null && !saved.isEmpty()) {
            frames.push(new LinkedHashMap<>(saved));
        }
    }

    /** false — вызовы вложены глубже 32. stop внутри функции не останавливает вызывающего. */
    public boolean enterFunction() {
        if (functionDepth >= 32) {
            return false;
        }
        functionDepth++;
        stopMarks.push(stopped);
        stopped = false;
        return true;
    }

    public void exitFunction() {
        functionDepth = Math.max(0, functionDepth - 1);
        stopped = stopMarks.isEmpty() ? stopped : stopMarks.pop();
    }

    public List<ArgType> snapshotCommandArgTypes() {
        return commandArgTypes;
    }

    public List<Object> snapshotCommandArgs() {
        return commandArgs;
    }

    public void restoreCommandArguments(List<ArgType> types, List<Object> values) {
        this.commandArgTypes = types == null ? List.of() : List.copyOf(types);
        this.commandArgs = values == null ? List.of() : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(values));
    }

    /** Копия всех кадров параметров функций (от старого к новому) для wait. */
    public List<Map<String, Object>> snapshotFrames() {
        List<Map<String, Object>> out = new java.util.ArrayList<>(frames.size());
        var it = frames.descendingIterator();
        while (it.hasNext()) {
            out.add(new LinkedHashMap<>(it.next()));
        }
        return out;
    }

    public void restoreFrames(@Nullable List<Map<String, Object>> saved, MinecraftServer srv) {
        frames.clear();
        stopMarks.clear();
        functionDepth = 0;
        if (saved == null) {
            return;
        }
        for (Map<String, Object> frame : saved) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : frame.entrySet()) {
                Object val = e.getValue();
                if (val instanceof ServerPlayer sp) {
                    ServerPlayer live = srv.getPlayerList().getPlayer(sp.getUUID());
                    val = live != null ? live : sp;
                }
                copy.put(e.getKey(), val);
            }
            frames.push(copy);
            stopMarks.push(false);
            functionDepth++;
        }
    }

    /** Копия всех кадров локальных переменных {_var} (включая корневой кадр события) для сохранения через wait. */
    public List<Map<String, Object>> snapshotLocalVarFrames() {
        List<Map<String, Object>> out = new java.util.ArrayList<>(localVarFrames.size());
        var it = localVarFrames.descendingIterator();
        while (it.hasNext()) {
            out.add(new LinkedHashMap<>(it.next()));
        }
        return out;
    }

    public void restoreLocalVarFrames(@Nullable List<Map<String, Object>> saved) {
        localVarFrames.clear();
        if (saved == null || saved.isEmpty()) {
            localVarFrames.push(new LinkedHashMap<>());
            return;
        }
        for (Map<String, Object> frame : saved) {
            localVarFrames.push(new LinkedHashMap<>(frame));
        }
    }

    private Map<String, Object> activeLocalVars() {
        if (localVarFrames.isEmpty()) {
            localVarFrames.push(new LinkedHashMap<>());
        }
        return localVarFrames.peek();
    }

    public static boolean isCallLocal(String name) {
        return name != null && name.startsWith("_");
    }

    public void requestWait(int ticks) {
        this.waiting = true;
        this.waitTicks = Math.max(1, ticks);
        this.continuation.clear();
    }

    public boolean isWaiting() {
        return waiting;
    }

    public void appendContinuation(Action action) {
        this.continuation.add(action);
    }

    public void appendContinuation(List<Action> actions) {
        this.continuation.addAll(actions);
    }

    public void enterRun() {
        this.runDepth++;
    }

    public boolean exitRun() {
        this.runDepth = Math.max(0, this.runDepth - 1);
        return this.runDepth == 0;
    }

    public int consumeWaitTicks() {
        int t = this.waitTicks;
        this.waitTicks = 0;
        this.waiting = false;
        return t;
    }

    public List<Action> consumeContinuation() {
        List<Action> copy = List.copyOf(this.continuation);
        this.continuation.clear();
        return copy;
    }

    public void stop() {
        stopped = true;
    }

    public boolean isStopped() {
        return stopped;
    }

    public void cancelEvent() {
        cancelled = true;
    }

    public void uncancelEvent() {
        cancelled = false;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Имя переменной из скрипта -> настоящее имя: подставляются плейсхолдеры (%player%, %player's world%)
     * и вложенные переменные (%{-rank::%who%}%).
     */
    public String variableName(String rawName) {
        String stripped = rawName.strip();
        if (stripped.indexOf('%') < 0) {
            return stripped;
        }
        return evaluateTemplate(stripped, true, false, false);
    }

    /** Плейсхолдеры %player% и выражения, без подстановки {переменных}. Нужно, чтобы HUD запомнил шаблон. */
    public String expandPlaceholders(String raw) {
        if (raw.indexOf('%') < 0) {
            return raw;
        }
        return evaluateTemplate(raw, false, false, true, false);
    }

    /** То же, что expandPlaceholders, но сохраняет живые %...attribute...% выражения для автообновления HUD. */
    public String expandPlaceholdersKeepAttributes(String raw) {
        if (raw.indexOf('%') < 0) {
            return raw;
        }
        return evaluateTemplate(raw, false, false, true, true);
    }

    /**
     * Строит живой шаблон для HUD-строки:
     * - запекает одноразовые контекстные значения (%arg-1%, %message%, %{_local}%, параметры функций, %player%...);
     * - оставляет клиентские плейсхолдеры (%health%, %fps%, %value%...) клиенту;
     * - сохраняет живыми ВСЕ глобальные %{переменные}%, %attribute ...%, %prefix%/%suffix%/%group%/%online%/%tps% и любые
     *   серверные выражения %expr% (с развёрнутыми именами переменных вроде {coins::%player%} -> {coins::Steve}).
     */
    public HudTemplate expandForHud(String raw) {
        return expandForHud(raw, false);
    }

    public HudTemplate expandForHud(String raw, boolean preserveLoopVars) {
        if (raw == null || raw.isEmpty() || raw.indexOf('%') < 0) {
            return new HudTemplate(raw == null ? "" : raw, false, false, false);
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        boolean hasVar = false;
        boolean hasAttr = false;
        boolean hasLiveExpr = false;
        int n = raw.length();
        int i = 0;
        while (i < n) {
            int p = raw.indexOf('%', i);
            if (p < 0) {
                sb.append(raw, i, n);
                break;
            }
            sb.append(raw, i, p);

            // 1. Экранирование %% сохраняем в шаблоне как %% (чтобы повторный format не ломал 50%% -> 100%%)
            if (p + 1 < n && raw.charAt(p + 1) == '%') {
                sb.append("%%");
                i = p + 2;
                continue;
            }

            // 2. Переменная %{имя}%
            if (p + 1 < n && raw.charAt(p + 1) == '{') {
                int braceEnd = scanBalancedBrace(raw, p + 1);
                if (braceEnd > p + 2 && braceEnd + 1 < n && raw.charAt(braceEnd + 1) == '%') {
                    String innerVar = raw.substring(p + 2, braceEnd);
                    if (preserveLoopVars && (innerVar.toLowerCase(Locale.ROOT).contains("%loop-index%")
                            || innerVar.toLowerCase(Locale.ROOT).contains("%loop-value%"))) {
                        sb.append("%{").append(innerVar).append("}%");
                        hasVar = true;
                        hasLiveExpr = true;
                        i = braceEnd + 2;
                        continue;
                    }
                    String resolvedName = variableName(innerVar);
                    if (isCallLocal(resolvedName)) {
                        sb.append(escapePercentForTemplate(Expression.toText(getVariable(resolvedName))));
                    } else {
                        sb.append("%{").append(resolvedName).append("}%");
                        hasVar = true;
                    }
                    i = braceEnd + 2;
                    continue;
                }
            }

            // 3. Одиночный % перед пробелом или концом строки
            if (p + 1 >= n || Character.isWhitespace(raw.charAt(p + 1))) {
                sb.append('%');
                i = p + 1;
                continue;
            }

            // 4. Поиск закрывающего %
            int end = findClosingPercent(raw, p + 1);
            if (end < 0) {
                sb.append('%');
                i = p + 1;
                continue;
            }

            String inner = raw.substring(p + 1, end).strip();
            if (inner.isEmpty()) {
                sb.append('%');
                i = end + 1;
                continue;
            }

            String key = inner.toLowerCase(Locale.ROOT);
            if (preserveLoopVars && (key.equals("loop-index") || key.equals("loop-value"))) {
                sb.append('%').append(inner).append('%');
                i = end + 1;
                continue;
            }

            // Клиентские плейсхолдеры (%health%, %fps%, %value%, %max%, %percent%, %keybind:id%...) оставляем клиенту
            if (isClientUiPlaceholder(key) && !hasLocal(key)
                    && ("distance".equals(key) || !variables.containsKey(key))) {
                sb.append('%').append(inner).append('%');
                i = end + 1;
                continue;
            }

            // Параметр функции — запекаем
            if (hasLocal(key)) {
                sb.append(escapePercentForTemplate(resolvePercentToken(inner, true)));
                i = end + 1;
                continue;
            }

            // Живые встроенные серверные источники (%online%, %prefix%, %suffix%, %group%, %groups%, %location%, %tool%, %targeted...%)
            if (LIVE_SERVER_BUILTINS.contains(key)) {
                sb.append('%').append(inner).append('%');
                hasLiveExpr = true;
                i = end + 1;
                continue;
            }

            // Одноразовые событийные плейсхолдеры (%player%, %arg-1%, %message%, %loop-value%...) — запекаем.
            // Составные выражения вроде %loop-player's world% пропускаем ниже в ExprParser + rewriteSelfPlayerLocals!
            boolean singleLoopToken = (key.startsWith("loop-") || key.startsWith("loop_"))
                    && key.indexOf(' ') < 0 && key.indexOf('\'') < 0;
            if (variables.containsKey(key) || STATIC_OR_EPHEMERAL_BUILTINS.contains(key) || singleLoopToken) {
                sb.append(escapePercentForTemplate(resolvePercentToken(inner, true)));
                i = end + 1;
                continue;
            }

            // Живые свойства игрока (%world%, %world_name%, %dimension%, %gamemode%, %x%, %y%, %z%)
            if (LIVE_PLAYER_BUILTINS.contains(key)) {
                sb.append('%').append(inner).append('%');
                hasLiveExpr = true;
                i = end + 1;
                continue;
            }

            // Пробуем разобрать как полноценное выражение ExprParser
            VarExpandResult expanded = expandVarsInExprForHud(inner, preserveLoopVars);
            if (expanded.usesCallLocal()) {
                sb.append(escapePercentForTemplate(resolvePercentToken(inner, true)));
                i = end + 1;
                continue;
            }
            String normalizedExpr = rewriteSelfPlayerLocals(expanded.text());
            Expression expr = cachedStrictExpr(normalizedExpr);
            if (expr == null) {
                expr = cachedStrictExpr(expanded.text());
                if (expr != null) {
                    normalizedExpr = expanded.text();
                }
            }
            if (expr == null) {
                expr = cachedStrictExpr(inner);
                if (expr != null) {
                    normalizedExpr = inner;
                }
            }
            if (expr == null || isRandomOrConstant(expr)
                    || isEphemeralHudExpr(normalizedExpr, expr, preserveLoopVars)) {
                sb.append(escapePercentForTemplate(resolvePercentToken(inner, true)));
                i = end + 1;
                continue;
            }

            // Живое выражение! Сохраняем в шаблоне с развёрнутыми именами переменных.
            sb.append('%').append(normalizedExpr).append('%');
            boolean tokenHasVar = expanded.hasGlobalVar();
            boolean tokenHasAttr = com.scriptcraft.hud.HudBinding.containsAttributeRef(normalizedExpr);
            if (tokenHasVar) hasVar = true;
            if (tokenHasAttr) hasAttr = true;
            if (!isPureVarOrAttrOnly(expr)) {
                hasLiveExpr = true;
            }
            i = end + 1;
        }
        return new HudTemplate(sb.toString(), hasVar, hasAttr, hasLiveExpr);
    }

    /** Строит живой шаблон для выражения полосы bar (после EXPR_PREFIX). */
    public HudTemplate expandBarExprForHud(String exprBody) {
        if (exprBody == null || exprBody.isBlank()) {
            return new HudTemplate("", false, false, false);
        }
        String trimmed = exprBody.strip();
        VarExpandResult expanded = expandVarsInExprForHud(trimmed, false);
        if (expanded.usesCallLocal()) {
            return new HudTemplate("", false, false, false);
        }
        String normalizedExpr = rewriteSelfPlayerLocals(expanded.text());
        Expression expr = cachedStrictExpr(normalizedExpr);
        if (expr == null) {
            try {
                List<com.scriptcraft.script.parser.Tokenizer.Token> toks =
                        com.scriptcraft.script.parser.Tokenizer.tokenize(normalizedExpr);
                if (!toks.isEmpty()) {
                    ExprParser.Parsed p = ExprParser.parse(toks, 0);
                    if (p.end() == toks.size()) {
                        expr = p.expression();
                    }
                }
            } catch (ParseException ignored) {
                expr = null;
            }
        }
        if (expr == null || isRandomOrConstant(expr) || isEphemeralHudExpr(normalizedExpr, expr, false)) {
            return new HudTemplate("", false, false, false);
        }
        boolean hasVar = expanded.hasGlobalVar();
        boolean hasAttr = com.scriptcraft.hud.HudBinding.containsAttributeRef(normalizedExpr);
        boolean hasLiveExpr = !isPureVarOrAttrOnly(expr);
        return new HudTemplate(com.scriptcraft.screen.BarElement.EXPR_PREFIX + normalizedExpr, hasVar, hasAttr, hasLiveExpr);
    }

    private record VarExpandResult(String text, boolean hasGlobalVar, boolean usesCallLocal) {
    }

    private VarExpandResult expandVarsInExprForHud(String expr, boolean preserveLoopVars) {
        if (expr.indexOf('{') < 0) {
            return new VarExpandResult(expr, false, false);
        }
        Matcher m = EXPR_VAR_BRACE.matcher(expr);
        StringBuffer sb = new StringBuffer(expr.length());
        boolean hasGlobal = false;
        boolean hasCallLocal = false;
        while (m.find()) {
            String rawVar = m.group(1);
            if (preserveLoopVars && (rawVar.toLowerCase(Locale.ROOT).contains("%loop-index%")
                    || rawVar.toLowerCase(Locale.ROOT).contains("%loop-value%"))) {
                hasGlobal = true;
                m.appendReplacement(sb, Matcher.quoteReplacement("{" + rawVar + "}"));
                continue;
            }
            String resolved = variableName(rawVar);
            if (isCallLocal(resolved)) {
                hasCallLocal = true;
            } else {
                hasGlobal = true;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement("{" + resolved + "}"));
        }
        m.appendTail(sb);
        return new VarExpandResult(sb.toString(), hasGlobal, hasCallLocal);
    }

    private static String escapePercentForTemplate(String s) {
        return s == null || s.indexOf('%') < 0 ? (s == null ? "" : s) : s.replace("%", "%%");
    }

    private static final Set<String> HUD_EXPR_SYNTAX_WORDS = Set.of(
            "of", "in", "at", "to", "from", "for", "the", "and", "or", "is", "not", "by", "as", "with", "between",
            "player", "players", "all", "world", "world_name", "dimension", "biome", "gamemode",
            "max", "min", "maximum", "minimum", "attribute", "attribute_max", "attribute_min", "attribute-max", "attribute-min",
            "prefix", "suffix", "group", "groups", "online", "tps", "time", "formatted", "date", "now",
            "health", "food", "level", "xp", "armor", "air", "saturation", "absorption", "name", "uuid",
            "location", "x", "y", "z", "yaw", "pitch", "velocity", "speed", "ping", "fps", "region", "regions",
            "amount", "count", "size", "length", "index", "first", "last", "keys", "values", "element",
            "round", "floor", "ceil", "abs", "clamp", "sqrt", "pow", "down", "up",
            "tool", "hand", "mainhand", "offhand", "helmet", "chestplate", "leggings", "boots", "slot", "inventory",
            "item", "block", "entity", "npc", "value", "text", "number", "integer", "boolean", "parsed",
            "trim", "trimmed", "lower", "upper", "substring", "replace", "split", "join", "contains",
            "distance", "difference", "highest", "targeted", "target", "looked", "drag", "screen", "hud", "waypoint", "waypoints", "nearest"
    );

    /** true, если локальный параметр функции указывает на целевого игрока текущего HUD/GUI. */
    private boolean isSelfPlayerLocal(String key) {
        if (!hasLocal(key)) return false;
        Object val = local(key);
        if (val == null) return false;
        if (this.player != null) {
            if (val instanceof ServerPlayer sp) {
                return sp.getUUID().equals(this.player.getUUID());
            }
            if (val instanceof String s) {
                return s.equalsIgnoreCase(this.player.getGameProfile().getName());
            }
        } else {
            String pName = variables.get("player");
            if (pName != null && !pName.isEmpty()) {
                if (val instanceof ServerPlayer sp) {
                    return sp.getGameProfile().getName().equalsIgnoreCase(pName);
                }
                if (val instanceof String s) {
                    return s.equalsIgnoreCase(pName);
                }
            }
        }
        return false;
    }

    /**
     * Внутри {@code function ShowHud(p: player): create hud ... for p:}, {@code loop all players: create hud ... for loop-player:}
     * или {@code command /hud <player>: create hud ... for arg-1:} заменяет ссылки на того же целевого игрока
     * ({@code p}, {@code loop-player}, {@code arg-1}, {@code player-argument}) на {@code player},
     * чтобы выражения вроде {@code %prefix of p%}, {@code %loop-player's world%} и {@code attribute "stamina" of loop-player}
     * оставались живыми в HUD/GUI после завершения функции/цикла/команды.
     */
    private String rewriteSelfPlayerLocals(String expr) {
        if (expr == null || expr.isEmpty()) {
            return expr;
        }
        Set<String> selfTokens = null;
        if (!frames.isEmpty()) {
            for (Map<String, Object> frame : frames) {
                for (String k : frame.keySet()) {
                    if (!"player".equals(k) && !HUD_EXPR_SYNTAX_WORDS.contains(k) && isSelfPlayerLocal(k)) {
                        if (selfTokens == null) selfTokens = new HashSet<>();
                        selfTokens.add(k);
                    }
                }
            }
        }
        if (matchesTargetPlayer(this.loopPlayer) || matchesTargetPlayer(variables.get("loop-player"))) {
            if (selfTokens == null) selfTokens = new HashSet<>();
            selfTokens.add("loop-player");
            selfTokens.add("loop_player");
        }
        if (!commandArgs.isEmpty()) {
            for (int idx = 1; idx <= commandArgs.size(); idx++) {
                if (matchesTargetPlayer(commandArgs.get(idx - 1))) {
                    if (selfTokens == null) selfTokens = new HashSet<>();
                    selfTokens.add("arg-" + idx);
                    selfTokens.add("arg" + idx);
                    selfTokens.add("argument-" + idx);
                }
            }
            Object pArg = commandArgOfType(ArgType.PLAYER);
            if (pArg != null && matchesTargetPlayer(pArg)) {
                if (selfTokens == null) selfTokens = new HashSet<>();
                selfTokens.add("player-argument");
            }
        }
        if (selfTokens == null || selfTokens.isEmpty()) {
            return expr;
        }
        StringBuilder out = new StringBuilder(expr.length() + 16);
        boolean inQuote = false;
        int braceDepth = 0;
        int n = expr.length();
        int i = 0;
        while (i < n) {
            char c = expr.charAt(i);
            if (c == '"' && (i == 0 || expr.charAt(i - 1) != '\\')) {
                inQuote = !inQuote;
                out.append(c);
                i++;
                continue;
            }
            if (!inQuote) {
                if (c == '{') {
                    braceDepth++;
                    out.append(c);
                    i++;
                    continue;
                }
                if (c == '}' && braceDepth > 0) {
                    braceDepth--;
                    out.append(c);
                    i++;
                    continue;
                }
                if (braceDepth == 0 && (Character.isLetter(c) || c == '_')) {
                    int start = i;
                    i++;
                    while (i < n && (Character.isLetterOrDigit(expr.charAt(i)) || expr.charAt(i) == '_' || expr.charAt(i) == '-')) {
                        i++;
                    }
                    String word = expr.substring(start, i);
                    String low = word.toLowerCase(Locale.ROOT);
                    if (selfTokens.contains(low)) {
                        out.append("player");
                    } else {
                        out.append(word);
                    }
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private boolean matchesTargetPlayer(@Nullable Object val) {
        if (val == null) return false;
        if (this.player != null) {
            if (val instanceof ServerPlayer sp) {
                return sp.getUUID().equals(this.player.getUUID());
            }
            if (val instanceof String s) {
                return s.equalsIgnoreCase(this.player.getGameProfile().getName());
            }
        } else {
            String pName = variables.get("player");
            if (pName != null && !pName.isEmpty()) {
                if (val instanceof ServerPlayer sp) {
                    return sp.getGameProfile().getName().equalsIgnoreCase(pName);
                }
                if (val instanceof String s) {
                    return s.equalsIgnoreCase(pName);
                }
            }
        }
        return false;
    }

    /** Убирает строковые литералы "..." и имена переменных {...}, чтобы не ловить ложные совпадения ключевых слов (вроде "damage"). */
    private static String stripQuotedAndBraced(String raw) {
        if (raw == null || (raw.indexOf('"') < 0 && raw.indexOf('{') < 0)) {
            return raw == null ? "" : raw;
        }
        StringBuilder sb = new StringBuilder(raw.length());
        boolean inQuote = false;
        int braceDepth = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '"' && (i == 0 || raw.charAt(i - 1) != '\\')) {
                inQuote = !inQuote;
                sb.append(' ');
                continue;
            }
            if (!inQuote) {
                if (c == '{') {
                    braceDepth++;
                    sb.append(' ');
                    continue;
                }
                if (c == '}' && braceDepth > 0) {
                    braceDepth--;
                    sb.append(' ');
                    continue;
                }
                if (braceDepth == 0) {
                    sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    public boolean isEphemeralHudExpr(String raw, @Nullable Expression expr, boolean preserveLoopVars) {
        if (raw != null) {
            String bare = stripQuotedAndBraced(raw);
            Pattern p = preserveLoopVars ? EPHEMERAL_EXPR_REF_KEEP_LOOP : EPHEMERAL_EXPR_REF;
            if (p.matcher(bare).find()) {
                return true;
            }
            if (!frames.isEmpty()) {
                Matcher wm = IDENT_WORD.matcher(bare);
                while (wm.find()) {
                    String w = wm.group().toLowerCase(Locale.ROOT);
                    if (HUD_EXPR_SYNTAX_WORDS.contains(w)) {
                        continue;
                    }
                    if (hasLocal(w) && !isSelfPlayerLocal(w)) {
                        return true;
                    }
                }
            }
        }
        return containsEphemeralAst(expr);
    }

    public static boolean containsEphemeralAst(@Nullable Expression expr) {
        if (expr == null) return false;
        if (expr instanceof Expression.Arg || expr instanceof Expression.Local
                || expr instanceof Expression.RaycastHitLocation) {
            return true;
        }
        if (expr instanceof Expression.EventValue ev) {
            return !"online".equalsIgnoreCase(ev.key());
        }
        if (expr instanceof Expression.Variable v) {
            return isCallLocal(v.rawName());
        }
        if (expr instanceof Expression.MathBinary mb) {
            return containsEphemeralAst(mb.left()) || containsEphemeralAst(mb.right());
        }
        if (expr instanceof Expression.MathUnary mu) {
            return containsEphemeralAst(mu.value());
        }
        if (expr instanceof Expression.MathClamp mc) {
            return containsEphemeralAst(mc.value()) || containsEphemeralAst(mc.min()) || containsEphemeralAst(mc.max());
        }
        if (expr instanceof Expression.TextLength tl) {
            return containsEphemeralAst(tl.text());
        }
        if (expr instanceof Expression.StringOp so) {
            return containsEphemeralAst(so.text()) || containsEphemeralAst(so.a()) || containsEphemeralAst(so.b());
        }
        if (expr instanceof Expression.ParsedAs pa) {
            return containsEphemeralAst(pa.source());
        }
        if (expr instanceof Expression.DifferenceBetween db) {
            return containsEphemeralAst(db.a()) || containsEphemeralAst(db.b());
        }
        return false;
    }

    public static boolean isRandomOrConstant(@Nullable Expression expr) {
        if (expr == null) return true;
        if (expr instanceof Expression.Literal || expr instanceof Expression.Script
                || expr instanceof Expression.RandomInt || expr instanceof Expression.RandomNum
                || expr instanceof Expression.RandomElement) {
            return true;
        }
        if (expr instanceof Expression.Text t) {
            return t.raw() == null || t.raw().indexOf('%') < 0;
        }
        if (expr instanceof Expression.TimespanExpr te) {
            return isRandomOrConstant(te.amount());
        }
        if (expr instanceof Expression.MathBinary mb) {
            return isRandomOrConstant(mb.left()) && isRandomOrConstant(mb.right());
        }
        if (expr instanceof Expression.MathUnary mu) {
            return isRandomOrConstant(mu.value());
        }
        if (expr instanceof Expression.MathClamp mc) {
            return isRandomOrConstant(mc.value()) && isRandomOrConstant(mc.min()) && isRandomOrConstant(mc.max());
        }
        return false;
    }

    /** true, если выражение зависит ТОЛЬКО от глобальных {переменных}, кастомных атрибутов и констант (поллинг не нужен). */
    public static boolean isPureVarOrAttrOnly(@Nullable Expression expr) {
        if (expr == null) return false;
        if (expr instanceof Expression.Literal || expr instanceof Expression.Script
                || expr instanceof Expression.Variable
                || expr instanceof Expression.ListSize || expr instanceof Expression.ListKeys
                || expr instanceof Expression.ListEdge
                || expr instanceof ScriptAttributes.Read || expr instanceof ScriptAttributes.ReadMin) {
            return true;
        }
        if (expr instanceof Expression.Text t) {
            return t.raw() == null || t.raw().indexOf('%') < 0;
        }
        if (expr instanceof Expression.TimespanExpr te) {
            return isPureVarOrAttrOnly(te.amount());
        }
        if (expr instanceof Expression.ListElementAt le) {
            return isPureVarOrAttrOnly(le.indexExpr());
        }
        if (expr instanceof Expression.ListIndexOf li) {
            return isPureVarOrAttrOnly(li.needle());
        }
        if (expr instanceof Expression.ListJoin lj) {
            return isPureVarOrAttrOnly(lj.sep());
        }
        if (expr instanceof Expression.MathBinary mb) {
            return isPureVarOrAttrOnly(mb.left()) && isPureVarOrAttrOnly(mb.right());
        }
        if (expr instanceof Expression.MathUnary mu) {
            return isPureVarOrAttrOnly(mu.value());
        }
        if (expr instanceof Expression.MathClamp mc) {
            return isPureVarOrAttrOnly(mc.value()) && isPureVarOrAttrOnly(mc.min()) && isPureVarOrAttrOnly(mc.max());
        }
        if (expr instanceof Expression.TextLength tl) {
            return isPureVarOrAttrOnly(tl.text());
        }
        if (expr instanceof Expression.StringOp so) {
            return isPureVarOrAttrOnly(so.text())
                    && (so.a() == null || isPureVarOrAttrOnly(so.a()))
                    && (so.b() == null || isPureVarOrAttrOnly(so.b()));
        }
        if (expr instanceof Expression.ParsedAs pa) {
            return isPureVarOrAttrOnly(pa.source());
        }
        if (expr instanceof Expression.DifferenceBetween db) {
            return isPureVarOrAttrOnly(db.a()) && isPureVarOrAttrOnly(db.b());
        }
        return false;
    }

    /**
     * Вычисление шаблона HUD для конкретного игрока (поддерживает {переменные},
     * выражения полос \u0005..., %attribute ...%, %prefix%/%suffix%/%group%/%online%/%tps% и любые %expr%).
     * Клиентские плейсхолдеры вроде %health%, %value%, %max%, %percent% не трогает — их считает клиент.
     */
    public static String evaluateForPlayer(String template, @Nullable ServerPlayer player, @Nullable MinecraftServer server) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        if (template.startsWith(com.scriptcraft.screen.BarElement.EXPR_PREFIX)) {
            ExecutionContext ctx = new ExecutionContext(server, player, null);
            return ctx.evaluateBarExpression(template.substring(1));
        }
        if (player != null || server != null) {
            ExecutionContext ctx = new ExecutionContext(server, player, null);
            return evaluateWithContext(template, ctx);
        }
        return fillVariables(template);
    }

    /** Быстрое вычисление шаблона HUD с переиспользуемым ExecutionContext одного игрока за тик. */
    public static String evaluateWithContext(String template, ExecutionContext ctx) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        if (template.startsWith(com.scriptcraft.screen.BarElement.EXPR_PREFIX)) {
            return ctx.evaluateBarExpression(template.substring(1));
        }
        if (template.indexOf('%') < 0 && template.startsWith("{") && template.endsWith("}")) {
            return fillVariables(template);
        }
        boolean prevUi = ctx.enterUiFormat();
        try {
            return ctx.format(template);
        } finally {
            ctx.exitUiFormat(prevUi);
        }
    }

    public static String fillVariables(String template) {
        String text = replaceTextVariables(template, name -> {
            if (name.endsWith("::*")) {
                String prefix = name.substring(0, name.length() - 3);
                return Expression.toText(new Expression.VarListValue(prefix, VariableStore.children(prefix)));
            }
            return Expression.toText(VariableStore.get(name));
        });
        if (text.matches("\\{[^{}]+}")) {
            String inner = text.substring(1, text.length() - 1).strip();
            if (inner.endsWith("::*")) {
                String prefix = inner.substring(0, inner.length() - 3);
                text = Expression.toText(new Expression.VarListValue(prefix, VariableStore.children(prefix)));
            } else {
                text = Expression.toText(VariableStore.get(inner));
            }
        }
        return COLOR.matcher(text).replaceAll("\u00a7$1");
    }

    public Object getVariable(String name) {
        if (isCallLocal(name)) {
            if (name.endsWith("::*")) {
                String prefix = name.substring(0, name.length() - 3);
                return new Expression.VarListValue(prefix, VariableStore.childrenFromMap(activeLocalVars(), prefix));
            }
            return activeLocalVars().get(name);
        }
        // {list::*} — список элементов (текстом — перечень через запятую, числом — размер).
        if (name.endsWith("::*")) {
            String prefix = name.substring(0, name.length() - 3);
            return new Expression.VarListValue(prefix, VariableStore.children(prefix));
        }
        return VariableStore.get(name);
    }

    public List<Map.Entry<String, Object>> variableChildren(String prefix) {
        if (isCallLocal(prefix)) {
            return VariableStore.childrenFromMap(activeLocalVars(), prefix);
        }
        return VariableStore.children(prefix);
    }

    public void deleteVariableChildren(String prefix) {
        if (isCallLocal(prefix)) {
            VariableStore.deleteChildrenFromMap(activeLocalVars(), prefix);
            return;
        }
        VariableStore.deleteChildren(prefix);
    }

    /** Плейсхолдер, если он задан в этом запуске, иначе null. */
    @Nullable
    public String placeholderOrNull(String name) {
        return variables.get(name.toLowerCase(Locale.ROOT));
    }

    public void clearPlaceholder(String name) {
        variables.remove(name.toLowerCase(Locale.ROOT));
    }

    public void setVariable(String name, Object value) {
        if (isCallLocal(name)) {
            if (value == null) {
                activeLocalVars().remove(name);
            } else {
                activeLocalVars().put(name, value);
            }
            return;
        }
        VariableStore.set(name, value);
    }

    public void deleteVariable(String name) {
        if (isCallLocal(name)) {
            activeLocalVars().remove(name);
            return;
        }
        VariableStore.delete(name);
    }

    /** Один шаг выполнения (проверка лимитов). */
    public void step() {
        budget.step();
    }

    /**
     * Подставляет в строку из скрипта:
     * 1) экранирование %% -> % (например, %%тест%% -> %тест%, 100%% -> 100%),
     * 2) значения переменных %{name}%,
     * 3) плейсхолдеры и любые выражения %expression% (с уведомлением, если такого выражения не существует),
     * 4) цветовые коды &x.
     */
    public String format(String raw) {
        if (raw.isEmpty()) {
            return raw;
        }
        if (raw.startsWith(com.scriptcraft.screen.BarElement.EXPR_PREFIX)) {
            return evaluateBarExpression(raw.substring(1));
        }
        if (raw.indexOf('%') < 0) {
            return applyColorsFast(raw);
        }
        return evaluateTemplate(raw, true, true, uiFormat);
    }

    private String evaluateBarExpression(String exprRaw) {
        String trimmed = exprRaw == null ? "" : exprRaw.strip();
        if (trimmed.isEmpty()) {
            return "0";
        }
        if (com.scriptcraft.screen.BarElement.isSource(trimmed)) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        Expression expr = cachedStrictExpr(trimmed);
        if (expr == null) {
            try {
                List<com.scriptcraft.script.parser.Tokenizer.Token> toks = com.scriptcraft.script.parser.Tokenizer.tokenize(trimmed);
                if (!toks.isEmpty()) {
                    ExprParser.Parsed p = ExprParser.parse(toks, 0);
                    if (p.end() == toks.size()) {
                        expr = p.expression();
                        if (EXPR_CACHE.size() < MAX_EXPR_CACHE) {
                            EXPR_CACHE.put(trimmed, Optional.of(expr));
                        }
                    }
                }
            } catch (ParseException ignored) {
                return "0";
            }
        }
        if (expr == null) {
            return "0";
        }
        Object val = expr.evaluate(this);
        if (val instanceof String s && com.scriptcraft.screen.BarElement.isSource(s)) {
            return s.strip().toLowerCase(Locale.ROOT);
        }
        Double num = Expression.toNumber(val);
        if (num != null && Double.isFinite(num)) {
            return Expression.toText(num);
        }
        return val == null ? "0" : Expression.toText(val);
    }

    /**
     * Форматирует строку запускаемой команды (/cmd ...):
     * - не подставляет мусорное {@code <none>} вместо незаданных опциональных аргументов (%arg-2%, %args%) и null-параметров функций;
     * - если {@code keepMissingPlayer} == true и {@code player == null} (например 3D-экран из on load),
     *   сохраняет %player% / %uuid% / %sender% для подстановки в момент клика.
     */
    public String formatCommand(String raw, boolean keepMissingPlayer) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        if (raw.indexOf('%') < 0) {
            return raw.strip();
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        int n = raw.length();
        int i = 0;
        while (i < n) {
            int p = raw.indexOf('%', i);
            if (p < 0) {
                sb.append(raw, i, n);
                break;
            }
            sb.append(raw, i, p);
            if (p + 1 < n && raw.charAt(p + 1) == '%') {
                sb.append('%');
                i = p + 2;
                continue;
            }
            if (p + 1 < n && raw.charAt(p + 1) == '{') {
                int braceEnd = scanBalancedBrace(raw, p + 1);
                if (braceEnd > p + 2 && braceEnd + 1 < n && raw.charAt(braceEnd + 1) == '%') {
                    String resolvedName = variableName(raw.substring(p + 2, braceEnd));
                    Object val = getVariable(resolvedName);
                    if (val != null) {
                        sb.append(Expression.toText(val));
                    }
                    i = braceEnd + 2;
                    continue;
                }
            }
            if (p + 1 >= n || Character.isWhitespace(raw.charAt(p + 1))) {
                sb.append('%');
                i = p + 1;
                continue;
            }
            int end = findClosingPercent(raw, p + 1);
            if (end < 0) {
                sb.append('%');
                i = p + 1;
                continue;
            }
            String inner = raw.substring(p + 1, end).strip();
            if (inner.isEmpty()) {
                sb.append('%');
                i = end + 1;
                continue;
            }
            String key = inner.toLowerCase(Locale.ROOT);
            if (keepMissingPlayer && this.player == null
                    && ("player".equals(key) || "uuid".equals(key) || "sender".equals(key)
                    || "command-sender".equals(key) || "executor".equals(key))) {
                sb.append('%').append(inner).append('%');
                i = end + 1;
                continue;
            }
            if (uiFormat && ("value".equals(key) || "element".equals(key))) {
                sb.append('%').append(key).append('%');
                i = end + 1;
                continue;
            }
            // Незаданные опциональные аргументы команды или null-параметры функции не превращаем в строку "<none>"!
            if (hasLocal(key) && local(key) == null) {
                i = end + 1;
                continue;
            }
            if (isUnsetCommandArgKey(key)) {
                i = end + 1;
                continue;
            }
            String resolved = resolvePercentToken(inner, false);
            if (!"<none>".equals(resolved) || !isArgOrNullableExpr(inner)) {
                sb.append(resolved);
            }
            i = end + 1;
        }
        return collapseCommandSpaces(sb.toString());
    }

    public String formatCommand(String raw) {
        return formatCommand(raw, false);
    }

    private boolean isUnsetCommandArgKey(String key) {
        if ("args".equals(key) || "arguments".equals(key)) {
            return commandArgs.isEmpty() && variables.getOrDefault("args", "").isEmpty();
        }
        Matcher m = Pattern.compile("(?:arg|argument)[ -]?([1-9]\\d*)").matcher(key);
        if (m.matches()) {
            int idx = Integer.parseInt(m.group(1));
            return commandArg(idx) == null && !variables.containsKey(key);
        }
        if (key.endsWith("-argument")) {
            ArgType t = ArgType.parse(key.substring(0, key.length() - "-argument".length()));
            return t != null && commandArgOfType(t) == null;
        }
        return false;
    }

    private static boolean isArgOrNullableExpr(String inner) {
        String k = inner.toLowerCase(Locale.ROOT);
        return k.matches("(?:arg|argument)[ -]?\\d+") || k.equals("args") || k.equals("arguments")
                || k.endsWith("-argument");
    }

    private static String collapseCommandSpaces(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder out = new StringBuilder(s.length());
        boolean inQuote = false;
        boolean prevSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                inQuote = !inQuote;
                out.append(c);
                prevSpace = false;
            } else if (!inQuote && Character.isWhitespace(c)) {
                if (!prevSpace) {
                    out.append(' ');
                    prevSpace = true;
                }
            } else {
                out.append(c);
                prevSpace = false;
            }
        }
        int len = out.length();
        while (len > 0 && out.charAt(len - 1) == ' ') {
            len--;
        }
        return out.substring(0, len);
    }

    /**
     * Универсальный форматтер для {@link com.scriptcraft.screen.ScreenElement#format}:
     * упакованные метаданные {@code ScreenMeta} (включая {@code id}, {@code group}, {@code fn:...} и {@code /cmd ...})
     * прогоняет через {@link #formatScreenAction}, а обычные тексты — через {@link #format}.
     */
    public java.util.function.UnaryOperator<String> uiFormatter(boolean keepMissingPlayer) {
        return s -> {
            if (s == null || s.isEmpty()) return s == null ? "" : s;
            if (s.charAt(0) == '\u0001') {
                return formatScreenAction(s, keepMissingPlayer);
            }
            if (s.startsWith("fn:")) {
                return formatRawScreenAction(s, keepMissingPlayer);
            }
            return format(s);
        };
    }

    /**
     * Форматирует упакованный action элемента GUI / HUD / 3D-экрана (id, group, tooltip, extraTags и rawAction).
     * Для {@code fn:Name(args...)} безопасно запекает аргументы команды (arg-1), локальные параметры функций и {_var},
     * даже если они указаны без %...%, а для 3D-экранов без игрока сохраняет %player%/%uuid%/%sender% до клика!
     */
    public String formatScreenAction(@Nullable String packedAction, boolean keepMissingPlayer) {
        if (packedAction == null || packedAction.isEmpty()) {
            return "";
        }
        // BarElement.id() упакован через ScreenMeta.packBarId (1..3 поля: V|H, tooltip, extraTags) — сохраняем его формат!
        if (com.scriptcraft.screen.ScreenMeta.isBarPacked(packedAction)) {
            boolean hidden = com.scriptcraft.screen.ScreenMeta.isBarHidden(packedAction);
            String cleanId = format(com.scriptcraft.screen.ScreenMeta.unpackBarId(packedAction));
            String fmtTip = format(com.scriptcraft.screen.ScreenMeta.unpackBarTooltip(packedAction));
            String extra = com.scriptcraft.screen.ScreenMeta.unpackBarExtraTags(packedAction);
            String fmtExtra = extra.isEmpty() ? "" : formatScreenExtraTags(extra, keepMissingPlayer);
            return com.scriptcraft.screen.ScreenMeta.packBarId(cleanId, hidden, fmtTip, fmtExtra);
        }
        com.scriptcraft.screen.ScreenMeta meta = com.scriptcraft.screen.ScreenMeta.unpack(packedAction);
        String extra = com.scriptcraft.screen.ScreenMeta.packedExtraTags(packedAction);
        String fmtId = format(meta.id());
        String fmtTip = format(meta.tooltip());
        String fmtExtra = extra.isEmpty() ? "" : formatScreenExtraTags(extra, keepMissingPlayer);
        String fmtRaw = formatRawScreenAction(meta.rawAction(), keepMissingPlayer);
        if (packedAction.charAt(0) != '\u0001') {
            return fmtRaw;
        }
        return com.scriptcraft.screen.ScreenMeta.pack(fmtId, meta.keepOpen(), meta.hotkey(), meta.hidden(), fmtTip, fmtExtra, fmtRaw);
    }

    private String formatScreenExtraTags(String extra, boolean keepMissingPlayer) {
        if (extra.indexOf('%') < 0 && !extra.contains("hr=")) {
            return extra;
        }
        String[] toks = extra.split(";", -1);
        StringBuilder sb = new StringBuilder(extra.length() + 16);
        for (int i = 0; i < toks.length; i++) {
            if (i > 0) sb.append(';');
            String tok = toks[i];
            if (tok.startsWith("hr=")) {
                sb.append("hr=").append(formatRawScreenAction(tok.substring(3), keepMissingPlayer));
            } else if (tok.indexOf('%') >= 0) {
                sb.append(format(tok));
            } else {
                sb.append(tok);
            }
        }
        return sb.toString();
    }

    private String formatRawScreenAction(String raw, boolean keepMissingPlayer) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.startsWith("fn:")) {
            return "fn:" + formatFunctionCallArgs(raw.substring(3), keepMissingPlayer);
        }
        if (raw.startsWith("/")) {
            String cmd = formatCommand(raw.substring(1), keepMissingPlayer);
            return cmd.isEmpty() ? "/" : "/" + cmd;
        }
        return format(raw);
    }

    private String formatFunctionCallArgs(String call, boolean keepMissingPlayer) {
        int open = call.indexOf('(');
        int close = call.lastIndexOf(')');
        if (open <= 0 || close < open) {
            return format(call);
        }
        String name = call.substring(0, open).strip();
        String inside = call.substring(open + 1, close).strip();
        if (inside.isEmpty()) {
            return name + "()";
        }
        List<String> parts = splitCallArgs(inside);
        StringBuilder sb = new StringBuilder(call.length() + 16);
        sb.append(name).append('(');
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(bakeScreenFuncArg(parts.get(i).strip(), keepMissingPlayer));
        }
        sb.append(')');
        return sb.toString();
    }

    private String bakeScreenFuncArg(String arg, boolean keepMissingPlayer) {
        if (arg.isEmpty()) return "\"\"";
        // Строковый литерал в кавычках — форматируем содержимое (сохраняя %value%/%element% и %player% на 3D-экране без игрока)
        if (arg.length() >= 2 && arg.startsWith("\"") && arg.endsWith("\"")) {
            String inner = arg.substring(1, arg.length() - 1);
            String formatted = formatCommand(inner, keepMissingPlayer);
            return "\"" + escapeQuotes(formatted) + "\"";
        }
        // Оставляем динамические кликовые аргументы (player/sender/value/element) вычисляться в момент клика
        String low = arg.toLowerCase(Locale.ROOT);
        if ("player".equals(low) || "sender".equals(low) || "executor".equals(low) || "command-sender".equals(low)
                || "%value%".equals(low) || "%element%".equals(low)) {
            return arg;
        }
        if (keepMissingPlayer && this.player == null && ("%player%".equals(low) || "%uuid%".equals(low) || "%sender%".equals(low))) {
            return arg;
        }
        // Некавычечные %...% (например MyFunc(%arg-1%) или MyFunc(%player%)) — раскрываем и безопасно экранируем!
        if (arg.indexOf('%') >= 0) {
            String formatted = formatCommand(arg, keepMissingPlayer);
            return quoteFuncLiteral(formatted);
        }
        // Некавычечная локальная переменная {_var} — запекаем значение!
        if (arg.length() > 2 && arg.startsWith("{") && arg.endsWith("}")) {
            String rawVar = arg.substring(1, arg.length() - 1);
            String resolvedName = variableName(rawVar);
            if (isCallLocal(resolvedName)) {
                Object val = getVariable(resolvedName);
                return val == null ? "\"\"" : quoteFuncValue(val);
            }
            // Глобальную {var} с %player% внутри имени резолвим имя, оставляя чтение в момент клика
            return "{" + resolvedName + "}";
        }
        // Некавычечные arg-1, arg 1, argument-1, args, player-argument, loop-*, локальный параметр функции — запекаем!
        if (hasLocal(low)) {
            Object v = local(low);
            if (v instanceof ServerPlayer sp) return "\"" + escapeQuotes(sp.getGameProfile().getName()) + "\"";
            return v == null ? "\"\"" : quoteFuncValue(v);
        }
        Matcher argM = Pattern.compile("(?:arg|argument)[ -]?([1-9]\\d*)").matcher(low);
        if (argM.matches()) {
            Object v = commandArg(Integer.parseInt(argM.group(1)));
            return v == null ? "\"\"" : quoteFuncValue(v);
        }
        if ("args".equals(low) || "arguments".equals(low)) {
            return quoteFuncLiteral(placeholder("args"));
        }
        if (low.endsWith("-argument")) {
            ArgType t = ArgType.parse(low.substring(0, low.length() - "-argument".length()));
            if (t != null) {
                Object v = commandArgOfType(t);
                return v == null ? "\"\"" : quoteFuncValue(v);
            }
        }
        if (low.startsWith("loop-") || low.startsWith("loop_")) {
            String resolved = resolvePercentToken(low, false);
            return "<none>".equals(resolved) ? "\"\"" : quoteFuncLiteral(resolved);
        }
        return arg;
    }

    private static String quoteFuncValue(Object val) {
        if (val instanceof Number || val instanceof Boolean) {
            return Expression.toText(val);
        }
        return quoteFuncLiteral(Expression.toText(val));
    }

    private static String quoteFuncLiteral(String s) {
        if (s == null) return "\"\"";
        if (s.matches("-?\\d+(?:\\.\\d+)?") || "true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)) {
            return s;
        }
        return "\"" + escapeQuotes(s) + "\"";
    }

    private static String escapeQuotes(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static List<String> splitCallArgs(String inside) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        boolean inQ = false;
        int start = 0;
        for (int i = 0; i < inside.length(); i++) {
            char c = inside.charAt(i);
            if (c == '"' && (i == 0 || inside.charAt(i - 1) != '\\')) {
                inQ = !inQ;
            } else if (!inQ) {
                if (c == '(' || c == '{' || c == '[') depth++;
                else if (c == ')' || c == '}' || c == ']') depth--;
                else if (c == ',' && depth == 0) {
                    out.add(inside.substring(start, i));
                    start = i + 1;
                }
            }
        }
        out.add(inside.substring(start));
        return out;
    }

    private String evaluateTemplate(String raw, boolean substituteVars, boolean applyColors, boolean uiMode) {
        return evaluateTemplate(raw, substituteVars, applyColors, uiMode, false);
    }

    private String evaluateTemplate(String raw, boolean substituteVars, boolean applyColors, boolean uiMode, boolean keepAttributes) {
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        int n = raw.length();
        int i = 0;
        while (i < n) {
            int p = raw.indexOf('%', i);
            if (p < 0) {
                sb.append(raw, i, n);
                break;
            }
            sb.append(raw, i, p);

            // 1. Экранирование двойного процента %% -> буквальный % (%%тест%% -> %тест%)
            if (p + 1 < n && raw.charAt(p + 1) == '%') {
                if (uiMode) {
                    int closeEsc = raw.indexOf("%%", p + 2);
                    if (closeEsc > p + 2) {
                        String maybeClientKey = raw.substring(p + 2, closeEsc).toLowerCase(Locale.ROOT);
                        if (isClientUiPlaceholder(maybeClientKey)) {
                            sb.append("%%").append(raw, p + 2, closeEsc).append("%%");
                            i = closeEsc + 2;
                            continue;
                        }
                    }
                }
                sb.append('%');
                i = p + 2;
                continue;
            }

            // 2. Переменная %{имя}% (с поддержкой вложенных %...% и скобок внутри имени)
            if (p + 1 < n && raw.charAt(p + 1) == '{') {
                int braceEnd = scanBalancedBrace(raw, p + 1);
                if (braceEnd > p + 2 && braceEnd + 1 < n && raw.charAt(braceEnd + 1) == '%') {
                    String innerVar = raw.substring(p + 2, braceEnd);
                    String resolvedName = variableName(innerVar);
                    if (substituteVars) {
                        sb.append(Expression.toText(getVariable(resolvedName)));
                    } else {
                        sb.append("%{").append(resolvedName).append("}%");
                    }
                    i = braceEnd + 2;
                    continue;
                }
            }

            // 3. Одиночный знак процента перед пробелом или в конце строки (например "50% урон")
            if (p + 1 >= n || Character.isWhitespace(raw.charAt(p + 1))) {
                sb.append('%');
                i = p + 1;
                continue;
            }

            // 4. Поиск закрывающего % на этой же строке
            int end = findClosingPercent(raw, p + 1);
            if (end < 0) {
                sb.append('%');
                i = p + 1;
                continue;
            }

            String inner = raw.substring(p + 1, end).strip();
            if (inner.isEmpty()) {
                sb.append('%');
                i = end + 1;
                continue;
            }
            if (keepAttributes && com.scriptcraft.hud.HudBinding.containsAttributeRef(inner)) {
                sb.append('%').append(inner).append('%');
            } else {
                sb.append(resolvePercentToken(inner, uiMode));
            }
            i = end + 1;
        }
        String res = sb.toString();
        return applyColors ? applyColorsFast(res) : res;
    }

    private static int scanBalancedBrace(String s, int openBrace) {
        int depth = 0;
        for (int k = openBrace; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return k;
                }
            }
        }
        return -1;
    }

    private static int findClosingPercent(String s, int from) {
        boolean inQuote = false;
        int braceDepth = 0;
        for (int k = from; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '\n' || c == '\r') {
                return -1;
            }
            if (c == '"') {
                inQuote = !inQuote;
                continue;
            }
            if (!inQuote) {
                if (c == '{') {
                    braceDepth++;
                    continue;
                }
                if (c == '}' && braceDepth > 0) {
                    braceDepth--;
                    continue;
                }
                if (braceDepth == 0 && c == '%') {
                    if (Character.isWhitespace(s.charAt(k - 1))) {
                        return -1;
                    }
                    return k;
                }
            }
        }
        return -1;
    }

    private String resolvePercentToken(String inner, boolean uiMode) {
        String key = inner.toLowerCase(Locale.ROOT);

        // В режиме HUD/Screen/Waypoint реактивные клиентские источники оставляем клиенту (кроме явно заданных событийных значений, кроме distance в вейпоинте)
        if (uiMode && isClientUiPlaceholder(key) && !hasLocal(key)) {
            if ("distance".equals(key) || !variables.containsKey(key)) {
                return "%" + inner + "%";
            }
        }
        // В серверном тексте (send/title/actionbar) подставляем %keybind:id% из живой таблицы игрока
        if (!uiMode && (key.startsWith("keybind:") || key.startsWith("keybind_short:") || key.startsWith("keybind-short:")
                || key.startsWith("keybind_code:") || key.startsWith("keybind-code:")
                || key.startsWith("key:") || key.startsWith("key_short:") || key.startsWith("key-short:")
                || key.startsWith("key_code:") || key.startsWith("key-code:"))) {
            String resolved = KeybindManager.resolvePlaceholder(player, inner);
            if (resolved != null) {
                return resolved;
            }
        }

        // 1. Локальный параметр функции
        if (hasLocal(key)) {
            Object loc = local(key);
            if (loc instanceof ServerPlayer sp) {
                return sp.getGameProfile().getName();
            }
            return Expression.toText(loc);
        }

        // 2. Плейсхолдер текущего события / команды
        String fromVars = variables.get(key);
        if (fromVars == null && key.startsWith("loop")) {
            String norm = normalizeLoopKey(key);
            if (!norm.equals(key)) {
                fromVars = variables.get(norm);
            }
        }
        if (fromVars != null) {
            ScriptLocation decLoc = ScriptLocation.decode(fromVars);
            return decLoc != null ? decLoc.display() : fromVars;
        }

        // 3. Встроенные одиночные плейсхолдеры и свойства игрока/сервера
        String builtin = resolveBuiltinPlaceholder(key, uiMode);
        if (builtin != null) {
            return builtin;
        }

        // 4. Совместимость с %targeted block% / %targeted entity% / %targeted player%
        if (key.equals("targeted player")) {
            return lookText("player");
        }
        if (key.equals("targeted entity")) {
            return lookText("entity");
        }
        if (key.equals("targeted block")) {
            return lookText("block");
        }

        // 5. Любое выражение из ExprParser (%player's world%, %tps%, %distance between ...%, %round(...)%, %arg-1%...)
        Expression expr = cachedStrictExpr(inner);
        if (expr != null) {
            return Expression.toText(expr.evaluate(this));
        }

        // 6. Неизвестное выражение — отправляем уведомление!
        notifyUnknownExpression("%" + inner + "%");
        return "%" + inner + "%";
    }

    @Nullable
    private String resolveBuiltinPlaceholder(String key, boolean uiMode) {
        switch (key) {
            case "sender", "command-sender", "executor" -> {
                return player != null ? player.getGameProfile().getName()
                        : (source != null ? source.getTextName() : "Console");
            }
            case "nl", "newline" -> {
                return "\n";
            }
            case "targeted" -> {
                return lookText("player");
            }
            case "location" -> {
                return player == null ? "<none>" : Expression.toText(Places.ofPlayer(player));
            }
            case "tool" -> {
                return player == null ? "<none>" : Places.tool(player);
            }
            case "loop-player" -> {
                return loopPlayer == null ? "<none>" : loopPlayer.getGameProfile().getName();
            }
            case "loop-entity" -> {
                net.minecraft.world.entity.Entity le = loopEntity();
                return le == null ? "<none>" : le.getName().getString();
            }
            case "loop-entity-uuid" -> {
                net.minecraft.world.entity.Entity le = loopEntity();
                return le == null ? "<none>" : le.getStringUUID();
            }
            case "loop-block" -> {
                return loopBlockId == null ? "<none>" : loopBlockId;
            }
            case "loop-location" -> {
                return loopBlockLoc == null ? "<none>" : loopBlockLoc.display();
            }
            case "loop-x" -> {
                return loopBlockLoc == null ? "<none>" : Integer.toString((int) Math.floor(loopBlockLoc.x()));
            }
            case "loop-y" -> {
                return loopBlockLoc == null ? "<none>" : Integer.toString((int) Math.floor(loopBlockLoc.y()));
            }
            case "loop-z" -> {
                return loopBlockLoc == null ? "<none>" : Integer.toString((int) Math.floor(loopBlockLoc.z()));
            }
            case "loop-item" -> {
                return loopItem == null ? "<none>" : Expression.Property.itemId(loopItem);
            }
            case "loop-slot" -> {
                return loopSlot < 0 ? "<none>" : Integer.toString(loopSlot);
            }
            case "script" -> {
                return scriptName();
            }
            case "prefix", "suffix", "group", "groups" -> {
                return lpText(key, null);
            }
            default -> {
                String norm = normalizeLoopKey(key);
                if (norm.matches("loop-(?:value|index|number|player|entity|entity-uuid|world|block|location|x|y|z|item|slot)(?:-[1-9]\\d*)?")) {
                    String v = variables.get(norm);
                    if (v != null) {
                        ScriptLocation decLoc = ScriptLocation.decode(v);
                        return decLoc != null ? decLoc.display() : v;
                    }
                    String live = liveLoopPlaceholder(norm);
                    if (live != null) {
                        ScriptLocation decLoc = ScriptLocation.decode(live);
                        return decLoc != null ? decLoc.display() : live;
                    }
                    return "<none>";
                }
            }
        }
        if (player != null) {
            switch (key) {
                case "world", "dimension" -> {
                    return player.level().dimension().location().toString();
                }
                case "world_name" -> {
                    return player.level().dimension().location().getPath();
                }
                case "gamemode" -> {
                    return player.gameMode.getGameModeForPlayer().getName();
                }
                case "x" -> {
                    return Expression.toText(Math.round(player.getX() * 100.0) / 100.0);
                }
                case "y" -> {
                    return Expression.toText(Math.round(player.getY() * 100.0) / 100.0);
                }
                case "z" -> {
                    return Expression.toText(Math.round(player.getZ() * 100.0) / 100.0);
                }
                default -> {
                }
            }
        }
        if (!uiMode && player != null) {
            switch (key) {
                case "biome" -> {
                    return player.level().getBiome(player.blockPosition()).unwrapKey()
                            .map(k -> k.location().toString()).orElse("minecraft:plains");
                }
                case "health" -> {
                    return Expression.toText((double) player.getHealth());
                }
                case "max_health" -> {
                    return Expression.toText((double) player.getMaxHealth());
                }
                case "absorption" -> {
                    return Expression.toText((double) player.getAbsorptionAmount());
                }
                case "food" -> {
                    return Integer.toString(player.getFoodData().getFoodLevel());
                }
                case "saturation" -> {
                    return Expression.toText((double) player.getFoodData().getSaturationLevel());
                }
                case "armor" -> {
                    return Integer.toString(player.getArmorValue());
                }
                case "air" -> {
                    return Integer.toString(Math.max(0, player.getAirSupply()));
                }
                case "max_air" -> {
                    return Integer.toString(player.getMaxAirSupply());
                }
                case "xp" -> {
                    return Integer.toString(player.totalExperience);
                }
                case "level" -> {
                    return Integer.toString(player.experienceLevel);
                }
                case "ping", "client_ping" -> {
                    return Integer.toString(player.latency);
                }
                case "speed", "bps" -> {
                    return Expression.toText(Math.round(player.getDeltaMovement().horizontalDistance() * 2000.0) / 100.0);
                }
                case "yaw", "compass_yaw" -> {
                    return Expression.toText((double) player.getYRot());
                }
                case "pitch" -> {
                    return Expression.toText((double) player.getXRot());
                }
                case "client_x" -> {
                    return Expression.toText(Math.round(player.getX() * 100.0) / 100.0);
                }
                case "client_y" -> {
                    return Expression.toText(Math.round(player.getY() * 100.0) / 100.0);
                }
                case "client_z" -> {
                    return Expression.toText(Math.round(player.getZ() * 100.0) / 100.0);
                }
                case "held_item" -> {
                    ItemStack st = player.getMainHandItem();
                    return st.isEmpty() ? "<none>" : st.getHoverName().getString();
                }
                case "durability" -> {
                    ItemStack st = player.getMainHandItem();
                    return st.isDamageableItem() ? Integer.toString(st.getMaxDamage() - st.getDamageValue()) : "0";
                }
                case "max_durability" -> {
                    ItemStack st = player.getMainHandItem();
                    return st.isDamageableItem() ? Integer.toString(st.getMaxDamage()) : "0";
                }
                case "cooldown" -> {
                    return Expression.toText((double) Math.round(player.getAttackStrengthScale(0.5f) * 100.0));
                }
                case "compass_dir" -> {
                    float yw = net.minecraft.util.Mth.wrapDegrees(player.getYRot());
                    String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
                    return dirs[Math.floorMod(Math.round((yw + 22.5f) / 45.0f), 8)];
                }
                case "time_hhmm" -> {
                    long dayTicks = (player.level().getDayTime() + 6000L) % 24000L;
                    if (dayTicks < 0) dayTicks += 24000L;
                    int hours = (int) (dayTicks / 1000L);
                    int mins = (int) ((dayTicks % 1000L) * 60L / 1000L);
                    return String.format(Locale.ROOT, "%02d:%02d", hours, mins);
                }
                default -> {
                }
            }
        }
        if (KNOWN_EVENT_PLACEHOLDERS.contains(key)) {
            return "<none>";
        }
        return null;
    }

    private void notifyUnknownExpression(String token) {
        if (warnedUnknownExprs == null) {
            warnedUnknownExprs = new HashSet<>();
        }
        if (!warnedUnknownExprs.add(token)) {
            return;
        }
        if (effectCommand && player != null) {
            Feedback.toPlayer(player, "expr.unknown", token);
        } else {
            ScriptLoader.noteRuntime(script == null ? "" : script, currentLine,
                    Messages.get("expr.unknown", token), player, server);
        }
    }

    private static String replaceTextVariables(String raw, java.util.function.Function<String, String> values) {
        String current = raw;
        for (int depth = 0; depth < 8; depth++) {
            Matcher m = TEXT_VARIABLE.matcher(current);
            if (!m.find()) {
                break;
            }
            StringBuilder sb = new StringBuilder();
            do {
                m.appendReplacement(sb, Matcher.quoteReplacement(values.apply(m.group(1).strip())));
            } while (m.find());
            m.appendTail(sb);
            current = sb.toString();
        }
        return current;
    }

    private String lpText(String kind, @Nullable String key) {
        if (player == null || !LuckPermsLink.available()) {
            return "<none>";
        }
        String value = LuckPermsLink.value(this, new Target.Self(), kind, key);
        return value == null || value.isBlank() ? "<none>" : value;
    }

    private String lookText(String kind) {
        if (player == null) {
            return "<none>";
        }
        return switch (kind) {
            case "player" -> {
                ServerPlayer p = Target.Targeted.lookedAt(player);
                yield p == null ? "<none>" : p.getGameProfile().getName();
            }
            case "entity", "block" -> NbtAccess.describe(player, kind);
            default -> "<none>";
        };
    }

    /** Ответ тому, кто запустил скрипт (игроку или консоли). */
    public void reply(String message) {
        Component text = Component.literal(message);
        if (source != null) {
            source.sendSuccess(() -> text, false);
        } else if (player != null) {
            player.sendSystemMessage(text);
        }
    }

    // ------------------------------------------------------------------ tab complete

    public void initTabComplete(int position, List<String> initial) {
        this.tabPosition = Math.max(1, position);
        this.tabCompletions = new LinkedHashMap<>();
        this.tabCompletions.put(this.tabPosition, new java.util.ArrayList<>(initial));
        setPlaceholder("position", Integer.toString(this.tabPosition));
        setPlaceholder("tab-position", Integer.toString(this.tabPosition));
        setPlaceholder("tab_position", Integer.toString(this.tabPosition));
    }

    public int tabPosition() {
        return tabPosition;
    }

    public void setTabCompletions(int pos, List<String> values) {
        if (tabCompletions == null) {
            tabCompletions = new LinkedHashMap<>();
        }
        int targetPos = pos <= 0 ? Math.max(1, tabPosition) : pos;
        java.util.LinkedHashSet<String> unique = new java.util.LinkedHashSet<>();
        for (String v : values) {
            if (v != null && !v.isEmpty() && !v.equals("<none>")) {
                unique.add(v);
            }
        }
        tabCompletions.put(targetPos, new java.util.ArrayList<>(unique));
    }

    public void addTabCompletions(int pos, List<String> values) {
        if (tabCompletions == null) {
            tabCompletions = new LinkedHashMap<>();
        }
        int targetPos = pos <= 0 ? Math.max(1, tabPosition) : pos;
        List<String> list = tabCompletions.computeIfAbsent(targetPos, k -> new java.util.ArrayList<>());
        for (String v : values) {
            if (v != null && !v.isEmpty() && !v.equals("<none>") && !list.contains(v)) {
                list.add(v);
            }
        }
    }

    public void removeTabCompletions(int pos, List<String> values) {
        if (tabCompletions == null) {
            return;
        }
        int targetPos = pos <= 0 ? Math.max(1, tabPosition) : pos;
        List<String> list = tabCompletions.get(targetPos);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (String want : values) {
            if (want == null) continue;
            list.removeIf(x -> x.equalsIgnoreCase(want));
        }
    }

    public void clearTabCompletions(int pos) {
        if (tabCompletions == null) {
            return;
        }
        if (pos <= 0) {
            tabCompletions.clear();
        } else {
            tabCompletions.put(pos, new java.util.ArrayList<>());
        }
    }

    public List<String> tabCompletionsForCurrentPosition() {
        if (cancelled || tabCompletions == null) {
            return List.of();
        }
        List<String> list = tabCompletions.get(Math.max(1, tabPosition));
        return list == null ? List.of() : List.copyOf(list);
    }
}
