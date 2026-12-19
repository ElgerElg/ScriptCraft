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
            "air", "max_air", "xp", "level", "fps", "client_fps", "ping", "client_ping",
            "speed", "bps", "compass_yaw", "yaw", "pitch", "cooldown",
            "durability", "max_durability", "client_x", "client_y", "client_z",
            "biome", "time_hhmm", "compass_dir", "held_item",
            "client_time", "client_time_sec", "client_date", "client_datetime",
            "client_download_percent", "client_reload_percent", "client_loading_percent",
            "client_downloaded_files", "client_remaining_files", "client_total_files",
            "client_download_file", "client_download_file_name",
            "value", "max", "percent", "distance"
    );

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
            "sneaking", "sprinting", "key", "screen", "menu",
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
            "reload_percent", "reload_source", "source"
    );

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

    /** Кладёт arg-1, %args% и значения для player-argument и остальных. */
    public void setCommandArguments(List<ArgType> types, List<Object> values) {
        commandArgTypes = List.copyOf(types);
        commandArgs = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(values));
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
            setPlaceholder("arg-" + (i + 1), text);
            setPlaceholder("arg" + (i + 1), text);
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
     * Вычисление шаблона HUD для конкретного игрока (поддерживает {переменные},
     * выражения полос \u0005... и живые %attribute ...% плейсхолдеры в тексте/полосах).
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
        if (template.indexOf('%') >= 0 && com.scriptcraft.hud.HudBinding.containsAttributeRef(template)) {
            ExecutionContext ctx = new ExecutionContext(server, player, null);
            boolean prevUi = ctx.enterUiFormat();
            try {
                return ctx.format(template);
            } finally {
                ctx.exitUiFormat(prevUi);
            }
        }
        return fillVariables(template);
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
                        if (CLIENT_UI_PLACEHOLDERS.contains(maybeClientKey)) {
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
        for (int k = from; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '\n' || c == '\r') {
                return -1;
            }
            if (c == '"') {
                inQuote = !inQuote;
                continue;
            }
            if (!inQuote && c == '%') {
                if (Character.isWhitespace(s.charAt(k - 1))) {
                    return -1;
                }
                return k;
            }
        }
        return -1;
    }

    private String resolvePercentToken(String inner, boolean uiMode) {
        String key = inner.toLowerCase(Locale.ROOT);

        // В режиме HUD/Screen/Waypoint реактивные клиентские источники оставляем клиенту (кроме явно заданных событийных значений, кроме distance в вейпоинте)
        if (uiMode && CLIENT_UI_PLACEHOLDERS.contains(key) && !hasLocal(key)) {
            if ("distance".equals(key) || !variables.containsKey(key)) {
                return "%" + key + "%";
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
        if (!uiMode && player != null) {
            switch (key) {
                case "world", "dimension" -> {
                    return player.level().dimension().location().toString();
                }
                case "world_name" -> {
                    return player.level().dimension().location().getPath();
                }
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
                case "gamemode" -> {
                    return player.gameMode.getGameModeForPlayer().getName();
                }
                case "x", "client_x" -> {
                    return Expression.toText(Math.round(player.getX() * 100.0) / 100.0);
                }
                case "y", "client_y" -> {
                    return Expression.toText(Math.round(player.getY() * 100.0) / 100.0);
                }
                case "z", "client_z" -> {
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
