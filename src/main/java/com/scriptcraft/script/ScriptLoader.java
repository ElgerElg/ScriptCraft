package com.scriptcraft.script;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.command.ScriptCommands;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.hud.HudManager;
import com.scriptcraft.lang.Feedback;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.registry.BindingSync;
import com.scriptcraft.script.parser.CommandDefinition;
import com.scriptcraft.script.engine.ScriptEngine;
import com.scriptcraft.script.engine.ScriptProgram;
import com.scriptcraft.script.engine.SimpleScriptEngine;
import com.scriptcraft.script.runtime.ArgType;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.LuckPermsLink;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.script.runtime.ScriptScheduler;
import com.scriptcraft.script.variables.VariableStore;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Загрузчик скриптов: хранит исходники включённых скриптов, компилирует их движком в одну программу,
 * запускает события и команды, делает горячую перезагрузку, включает и выключает скрипты.
 *
 * Как работает перезагрузка одного скрипта: заново читается только этот файл, остальные берутся из памяти,
 * затем вся программа пересобирается (разбор быстрый). Так нет "полузагруженных" состояний.
 *
 * Жизненный цикл скрипта: "on unload:" старой версии -> пересборка -> "on load:" новой версии.
 * load срабатывает при старте сервера, /sc reload, /sc reload &lt;скрипт&gt; и /sc enable — только у затронутых
 * файлов. После этого HUD из on load и on join заново применяется игрокам, которые уже онлайн.
 */
public final class ScriptLoader {
    /** Текущий движок. Сюда можно подставить другой (например, на Rhino) — см. TODO в README. */
    private static final ScriptEngine ENGINE = new SimpleScriptEngine();

    /** Исходники включённых скриптов: относительное имя -> текст. */
    private static final Map<String, ScriptSource> SOURCES = new TreeMap<>();

    /** Текущая программа. volatile + замена целиком = безопасная горячая перезагрузка. */
    private static volatile ScriptProgram program = ENGINE.compile(List.of(), new ArrayList<>());
    private static volatile List<String> lastErrors = List.of();
    /** Ошибки чтения файлов (накапливаются до следующей полной перезагрузки). */
    private static final List<String> READ_ERRORS = new ArrayList<>();

    private ScriptLoader() {
    }

    public static ScriptProgram getProgram() {
        return program;
    }

    public static int activeScriptCount() {
        return SOURCES.size();
    }

    public static int disabledScriptCount() {
        return (int) ScriptPaths.listScripts().stream().filter(ScriptPaths::isDisabled).count();
    }

    public static int errorCount() {
        return lastErrors.size();
    }

    /** Вызов function из эффекта. Смотрит в программу, которая загружена прямо сейчас. */
    public static void callFunction(String name, List<Object> args, ExecutionContext ctx) {
        program.callFunction(name, args, ctx);
    }

    /** Вызов function по клику на кнопку/элемент экрана (open screen). */
    public static void runScreenFunction(ServerPlayer player, String call) {
        if (player == null || player.getServer() == null || call == null || call.isBlank()) {
            return;
        }
        ExecutionContext ctx = new ExecutionContext(player.getServer(), player, player.createCommandSourceStack());
        try {
            com.scriptcraft.script.runtime.Action action = com.scriptcraft.script.parser.ScriptParser.parseScreenFunctionCall(call);
            if (action != null) {
                com.scriptcraft.script.runtime.Actions.runAll(List.of(action), ctx);
            }
        } catch ( Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            String file = ctx.script() == null ? "" : ctx.script();
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка функции экрана '{}': {}", call, msg);
            noteRuntime(file, ctx.line(), msg, player, player.getServer());
        }
    }

    public static List<String> lastErrors() {
        return lastErrors;
    }

    /** Журнал для оператора: ошибки разбора и ошибки во время игры, плюс фрагменты файлов. */
    public static ScriptLog.View journal() {
        return ScriptLog.capture(SOURCES, lastErrors);
    }

    public static void noteRuntime(String file, String message, @Nullable ServerPlayer player, @Nullable MinecraftServer server) {
        ScriptLog.runtime(file, 0, message, player, server);
    }

    public static void noteRuntime(String file, int line, String message, @Nullable ServerPlayer player, @Nullable MinecraftServer server) {
        ScriptLog.runtime(file, line, message, player, server);
    }

    /** Имена загруженных (включённых) скриптов. */
    public static List<String> loadedScripts() {
        return List.copyOf(SOURCES.keySet());
    }

    // ------------------------------------------------------------------ загрузка

    /**
     * Первая загрузка — из конструктора мода (до регистрации реестров; define отсюда задают только подсказки слотов).
     * Конфиг в этот момент ещё не загружен, поэтому используются настройки по умолчанию.
     */
    public static void initialLoad() {
        loadAllFromDisk();
        ScriptCraft.LOGGER.info("[ScriptCraft] Загружено скриптов {}: команд {}, блоков {}, предметов {}, ошибок {}",
                SOURCES.size(), program.commandNames().size(), program.blocks().size(), program.items().size(), lastErrors.size());
        lastErrors.forEach(e -> ScriptCraft.LOGGER.warn("[ScriptCraft] {}", e));
    }

    private static void loadAllFromDisk() {
        ScriptLog.clearRuntime();
        SOURCES.clear();
        READ_ERRORS.clear();
        for (ScriptSource source : ScriptPaths.readAll(READ_ERRORS)) {
            SOURCES.put(source.fileName(), source);
        }
        recompile();
    }

    /** Пересобирает программу из SOURCES и атомарно подменяет текущую. */
    private static void recompile() {
        long start = System.nanoTime();
        List<String> errors = new ArrayList<>(READ_ERRORS);
        try {
            ScriptProgram compiled = ENGINE.compile(new ArrayList<>(SOURCES.values()), errors);
            program = compiled;
        } catch (RuntimeException e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            ScriptCraft.LOGGER.error("[ScriptCraft] Скрипты не собрались", e);
            errors.add("compile: " + msg);
        }
        lastErrors = List.copyOf(errors);
        if (ScriptCraftConfig.logScriptLoadTimes()) {
            ScriptCraft.LOGGER.info("[ScriptCraft] {}", Messages.get("reload.time", (System.nanoTime() - start) / 1_000_000L));
        }
    }

    // ------------------------------------------------------------------ команды /sc

    /** /sc reload — перезагрузить все скрипты с диска. */
    public static int reloadAll(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        com.scriptcraft.studio.StudioExplorer.enforceDiskLocks(server);
        ScriptScheduler.clear(null);
        fireScriptEvent(ScriptEvent.UNLOAD, f -> true, server);
        HudManager.unloadAll(server);
        com.scriptcraft.hud.LookManager.clearAll();
        com.scriptcraft.screen.WorldScreenManager.clearAll(server);
        loadAllFromDisk();
        afterChange(source);
        fireScriptEvent(ScriptEvent.LOAD, f -> true, server);
        program.replayHud(f -> true, server);
        InputSync.sync(server);
        com.scriptcraft.hud.LookManager.refreshFromScripts(server);
        com.scriptcraft.world.ChunkRelighter.relightLoadedScriptChunks(server);
        int errors = lastErrors.size();
        Feedback.ok(source, "reload.all", SOURCES.size(), program.commandNames().size(), errors);
        sendErrors(source);
        return errors == 0 ? 1 : 0;
    }

    /** /sc reload <скрипт> — перезагрузить один файл. */
    public static int reloadOne(CommandSourceStack source, String input) {
        if (isAll(input)) {
            return reloadAll(source);
        }
        com.scriptcraft.studio.StudioExplorer.enforceDiskLocks(source.getServer());
        String name = ScriptPaths.normalize(input);
        if (name == null || !Files.isRegularFile(ScriptPaths.resolve(name))) {
            if (name != null && Files.isRegularFile(ScriptPaths.resolve(ScriptPaths.disabledName(name)))) {
                Feedback.fail(source, "script.is_disabled", name);
            } else {
                Feedback.fail(source, "script.not_found", input);
            }
            return 0;
        }
        List<String> errors = new ArrayList<>();
        ScriptSource fresh = ScriptPaths.readOne(name, errors);
        if (fresh == null) {
            errors.forEach(e -> Feedback.failText(source, e));
            return 0;
        }
        ScriptLog.clearRuntime();
        ScriptScheduler.clear(name);
        fireScriptEvent(ScriptEvent.UNLOAD, name::equals, source.getServer());
        HudManager.unloadScript(name, source.getServer());
        com.scriptcraft.screen.WorldScreenManager.unloadScript(name, source.getServer());
        SOURCES.put(name, fresh);
        recompile();
        afterChange(source);
        fireScriptEvent(ScriptEvent.LOAD, name::equals, source.getServer());
        program.replayHud(name::equals, source.getServer());
        InputSync.sync(source.getServer());
        com.scriptcraft.world.ChunkRelighter.relightLoadedScriptChunks(source.getServer());
        Feedback.ok(source, "reload.one", name, lastErrors.size());
        sendErrors(source);
        return 1;
    }

    /** /sc disable <скрипт> — выгрузить и переименовать в "-имя.sc". */
    public static int disable(CommandSourceStack source, String input) {
        String name = ScriptPaths.normalize(input);
        if (name == null) {
            Feedback.fail(source, "script.not_found", input);
            return 0;
        }
        String disabled = ScriptPaths.disabledName(name);
        if (!Files.isRegularFile(ScriptPaths.resolve(name))) {
            Feedback.showColored(source, Files.isRegularFile(ScriptPaths.resolve(disabled))
                    ? Messages.get("script.already_disabled", name)
                    : Messages.get("script.not_found", input));
            return 0;
        }
        String relLock = "scripts/" + com.scriptcraft.studio.StudioExplorer.normalizeRel(name);
        if (source.getEntity() instanceof ServerPlayer sp) {
            if (!com.scriptcraft.studio.StudioExplorer.checkWriteAllowed(sp, relLock, true)) {
                return 0;
            }
        } else {
            var blk = com.scriptcraft.studio.StudioExplorer.findBlockingLock(relLock, null, true);
            if (blk != null) {
                Feedback.fail(source, "studio.lock.denied", blk.ownerName());
                return 0;
            }
        }
        try {
            ScriptPaths.rename(name, disabled);
            com.scriptcraft.studio.StudioExplorer.remapLocksExternal("scripts/" + name, "scripts/" + disabled);
            com.scriptcraft.studio.StudioRooms.renameRoom(name, disabled);
            com.scriptcraft.studio.StudioExplorer.broadcastRename(source.getServer(), "scripts/" + name, "scripts/" + disabled);
            com.scriptcraft.studio.StudioExplorer.broadcastDirs(source.getServer());
        } catch (IOException e) {
            Feedback.fail(source, "script.rename_failed", e.getMessage());
            return 0;
        }
        boolean hadDefines = hasDefines(SOURCES.get(name));
        // Сначала "on unload:" ещё загруженной версии, потом убираем всё, что скрипт оставил в HUD.
        ScriptScheduler.clear(name);
        fireScriptEvent(ScriptEvent.UNLOAD, name::equals, source.getServer());
        HudManager.unloadScript(name, source.getServer());
        com.scriptcraft.screen.WorldScreenManager.unloadScript(name, source.getServer());
        SOURCES.remove(name);
        recompile();
        afterChange(source);
        InputSync.sync(source.getServer());
        Feedback.ok(source, "script.disabled", name, disabled);
        if (hadDefines) {
            Feedback.ok(source, "script.defines_warning");
        }
        return 1;
    }

    /** Удалить файл скрипта со студии. Включённый скрипт сначала выгружается. */
    public static int removeScript(CommandSourceStack source, String rel) {
        if (!ScriptPaths.contained(rel)) {
            Feedback.fail(source, "studio.bad_name", rel);
            return 0;
        }
        String enabled = ScriptPaths.enabledName(rel);
        if (!ScriptPaths.isDisabled(rel) && SOURCES.containsKey(enabled)) {
            ScriptScheduler.clear(enabled);
            fireScriptEvent(ScriptEvent.UNLOAD, enabled::equals, source.getServer());
            HudManager.unloadScript(enabled, source.getServer());
            com.scriptcraft.screen.WorldScreenManager.unloadScript(enabled, source.getServer());
            SOURCES.remove(enabled);
            recompile();
            afterChange(source);
            InputSync.sync(source.getServer());
        }
        try {
            ScriptPaths.delete(rel);
        } catch (IOException e) {
            Feedback.fail(source, "studio.delete_failed", e.getMessage());
            return 0;
        }
        Feedback.ok(source, "studio.deleted", rel);
        return 1;
    }

    /** /sc enable <скрипт> — переименовать "-имя.sc" обратно и загрузить. */
    public static int enable(CommandSourceStack source, String input) {
        String name = ScriptPaths.normalize(input);
        if (name == null) {
            Feedback.fail(source, "script.not_found", input);
            return 0;
        }
        String disabled = ScriptPaths.disabledName(name);
        if (!Files.isRegularFile(ScriptPaths.resolve(disabled))) {
            Feedback.showColored(source, Files.isRegularFile(ScriptPaths.resolve(name))
                    ? Messages.get("script.already_enabled", name)
                    : Messages.get("script.not_found", input));
            return 0;
        }
        String relLock = "scripts/" + com.scriptcraft.studio.StudioExplorer.normalizeRel(disabled);
        if (source.getEntity() instanceof ServerPlayer sp) {
            if (!com.scriptcraft.studio.StudioExplorer.checkWriteAllowed(sp, relLock, true)) {
                return 0;
            }
        } else {
            var blk = com.scriptcraft.studio.StudioExplorer.findBlockingLock(relLock, null, true);
            if (blk != null) {
                Feedback.fail(source, "studio.lock.denied", blk.ownerName());
                return 0;
            }
        }
        try {
            ScriptPaths.rename(disabled, name);
            com.scriptcraft.studio.StudioExplorer.remapLocksExternal("scripts/" + disabled, "scripts/" + name);
            com.scriptcraft.studio.StudioRooms.renameRoom(disabled, name);
            com.scriptcraft.studio.StudioExplorer.broadcastRename(source.getServer(), "scripts/" + disabled, "scripts/" + name);
            com.scriptcraft.studio.StudioExplorer.broadcastDirs(source.getServer());
        } catch (IOException e) {
            Feedback.fail(source, "script.rename_failed", e.getMessage());
            return 0;
        }
        List<String> errors = new ArrayList<>();
        ScriptSource fresh = ScriptPaths.readOne(name, errors);
        if (fresh != null) {
            SOURCES.put(name, fresh);
        }
        recompile();
        afterChange(source);
        // "on load:" / "on join or load:" — HUD и прочая подготовка сразу для игроков онлайн.
        fireScriptEvent(ScriptEvent.LOAD, name::equals, source.getServer());
        program.replayHud(name::equals, source.getServer());
        InputSync.sync(source.getServer());
        Feedback.ok(source, "script.enabled", name);
        errors.forEach(e -> Feedback.failText(source, e));
        sendErrors(source);
        return 1;
    }

    /** /sc list */
    public static int list(CommandSourceStack source) {
        List<String> disabled = ScriptPaths.listScripts().stream().filter(ScriptPaths::isDisabled).toList();
        String none = Messages.get("list.none");
        Feedback.ok(source, "list.scripts", SOURCES.isEmpty() ? none : String.join(", ", SOURCES.keySet()));
        if (!disabled.isEmpty()) {
            Feedback.ok(source, "list.disabled", String.join(", ", disabled));
        }
        String commands = program.commandNames().isEmpty() ? none : "/" + String.join(", /", program.commandNames());
        Feedback.ok(source, "list.summary", commands, program.blocks().size(),
                program.items().size(), VariableStore.size(), lastErrors.size());
        sendErrors(source);
        return 1;
    }

    private static boolean isAll(String input) {
        String s = input.strip().toLowerCase();
        return s.equals("all") || s.equals("*") || s.equals("scripts");
    }

    /** Есть ли в скрипте define (при выключении его блоки остаются в мире "свободными слотами"). Грубая, но достаточная проверка. */
    private static boolean hasDefines(@Nullable ScriptSource source) {
        return source != null && source.lines().stream().anyMatch(l -> l.strip().toLowerCase().startsWith("define "));
    }

    /**
     * После любого изменения: новые команды добавляются в дерево Brigadier и дерево заново рассылается игрокам;
     * define заново привязываются к слотам пула — новые блоки/предметы появляются у всех игроков сразу,
     * без перезапуска (см. {@link BindingSync}).
     */
    private static void afterChange(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        ScriptCommands.registerScriptCommands(server.getCommands().getDispatcher());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            server.getCommands().sendCommands(player);
        }
        BindingSync.apply(server, program, source);
        com.scriptcraft.world.DynamicRecipeManager.apply(server, program.recipes());
        com.scriptcraft.world.RegionManager.apply(server, program.regions());
        com.scriptcraft.world.LootTableManager.apply(program.loots());
        com.scriptcraft.world.AiPatrolManager.applyDefinitions(server, program.patrols(), program.aiProfiles());
        com.scriptcraft.hud.LookManager.refreshFromScripts(server);
        LuckPermsLink.publishNodes(commandNodes());
    }

    /** Узлы permission: из команд, эффект-команды и студия. */
    private static java.util.Set<String> commandNodes() {
        java.util.Set<String> nodes = new java.util.LinkedHashSet<>();
        nodes.add("scriptcraft.effectcommands");
        nodes.add("scriptcraft.studio");
        nodes.add("scriptcraft.admin_unlock");
        for (String name : program.commandNames()) {
            com.scriptcraft.script.parser.CommandDefinition def = program.command(name);
            if (def != null && def.permissionNode() != null) {
                nodes.add(def.permissionNode());
            }
        }
        return nodes;
    }

    private static void sendErrors(CommandSourceStack source) {
        if (!lastErrors.isEmpty()) {
            Feedback.fail(source, "log.errors_toast", lastErrors.size());
        }
    }

    // ------------------------------------------------------------------ выполнение

    /**
     * Запуск обработчиков события ("on join:" и т.д.). Ошибки пишутся в лог и не роняют сервер.
     * Плейсхолдеры (%message%, %block%...) кладутся в контекст до запуска.
     * Если скрипт вызвал cancel event, у контекста поднят флаг cancelled.
     */
    public static ExecutionContext fireEvent(ScriptEvent event, ServerPlayer player) {
        return fireEvent(event, player, Map.of());
    }

    public static ExecutionContext fireEvent(ScriptEvent event, ServerPlayer player, Map<String, String> placeholders) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return null;
        }
        return fireEvent(event, server, player, placeholders);
    }

    public static ExecutionContext fireEvent(ScriptEvent event, MinecraftServer server,
                                             @Nullable ServerPlayer player, Map<String, String> placeholders) {
        return fireEntityEvent(event, server, player, null, placeholders);
    }

    public static ExecutionContext fireEntityEvent(ScriptEvent event, MinecraftServer server,
                                                   @Nullable ServerPlayer player,
                                                   @Nullable net.minecraft.world.entity.Entity entity,
                                                   Map<String, String> placeholders) {
        if (server == null) {
            return null;
        }
        ExecutionContext ctx = new ExecutionContext(server, player, null);
        if (entity != null) {
            ctx.setPlaceholder("entity_uuid", entity.getUUID().toString());
        }
        placeholders.forEach(ctx::setPlaceholder);
        try {
            program.fireEvent(event, ctx);
        } catch (RuntimeException e) {
            String file = ctx.script() == null ? "" : ctx.script();
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка в 'on {}' ({}): {}", event.scriptName(), file.isEmpty() ? "?" : file, e.getMessage());
            noteRuntime(file, ctx.line(), e.getMessage(), player, server);
        }
        return ctx;
    }

    /** "every ..." и отложенные "wait". Конец серверного тика. */
    public static void tick(MinecraftServer server) {
        com.scriptcraft.studio.StudioExplorer.tickDiskGuard(server);
        try {
            program.tickEvery(server);
        } catch (RuntimeException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка периодических скриптов: {}", e.getMessage());
            noteRuntime("", e.getMessage(), null, server);
        }
        ScriptScheduler.tick(server);
    }

    /** "on load:"/"on unload:" для файлов, прошедших фильтр. Ошибки — в лог, сервер не падает. */
    private static void fireScriptEvent(ScriptEvent event, Predicate<String> files, MinecraftServer server) {
        try {
            program.fireScriptEvent(event, files, server);
        } catch (RuntimeException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка в 'on {}': {}", event.scriptName(), e.getMessage());
            noteRuntime("", e.getMessage(), null, server);
        }
    }

    /** Сервер запущен (мир загружен, переменные прочитаны): "on load:" и "on server start:" всех включённых скриптов. */
    public static void onServerStarted(MinecraftServer server) {
        LuckPermsLink.logPresence();
        LuckPermsLink.publishNodes(commandNodes());
        com.scriptcraft.command.EffectCommands.hookChat();
        fireScriptEvent(ScriptEvent.LOAD, f -> true, server);
        fireScriptEvent(ScriptEvent.SERVER_START, f -> true, server);
        InputSync.sync(server);
        com.scriptcraft.hud.LookManager.refreshFromScripts(server);
    }

    /** Сервер останавливается (игроки ещё на месте, переменные ещё не сохранены): "on server stop:" и "on unload:". */
    public static void onServerStopping(MinecraftServer server) {
        fireScriptEvent(ScriptEvent.SERVER_STOP, f -> true, server);
        fireScriptEvent(ScriptEvent.UNLOAD, f -> true, server);
    }

    private static final java.util.Map<String, Long> COMMAND_COOLDOWNS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void clearCommandCooldowns() {
        COMMAND_COOLDOWNS.clear();
    }

    private static boolean hasCommandPermission(CommandDefinition def, CommandSourceStack source) {
        if (def.permissionNode() != null && source.getEntity() instanceof ServerPlayer online
                && !com.scriptcraft.script.runtime.Permissions.hasNode(online, def.permissionNode())) {
            return false;
        }
        return def.permissionLevel() <= 0 || source.hasPermission(def.permissionLevel());
    }

    private static String formatRemainingMs(long ms) {
        if (ms <= 0L) return "0s";
        if (ms < 60_000L) {
            double sec = ms / 1000.0;
            return sec >= 10.0
                    ? String.format(java.util.Locale.ROOT, "%.0fs", Math.ceil(sec))
                    : String.format(java.util.Locale.ROOT, "%.1fs", sec);
        }
        long totalSec = (ms + 999L) / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) {
            return m > 0 ? (h + "h " + m + "m " + s + "s") : (h + "h " + s + "s");
        }
        return s > 0 ? (m + "m " + s + "s") : (m + "m");
    }

    /**
     * Можно ли этому источнику видеть команду. Команды, которой уже нет в скриптах,
     * остаются доступными: обработчик ответит «выключена».
     */
    public static boolean commandAllowed(String name, CommandSourceStack source) {
        CommandDefinition def = getProgram().command(name);
        if (def == null) {
            return true;
        }
        boolean player = source.getEntity() instanceof ServerPlayer;
        if (player && !def.players()) {
            return false;
        }
        if (!player && !def.console()) {
            return false;
        }
        // Если у команды задан кастомный permission message — пропускаем в обработчик, чтобы отправить сообщение вместо vanilla "Unknown command"
        if (def.permissionMessage() != null && !def.permissionMessage().isEmpty()) {
            return true;
        }
        return hasCommandPermission(def, source);
    }

    /** Запуск команды из скрипта. Возвращает результат для Brigadier (1 — успех). */
    public static int runCommand(String name, CommandSourceStack source, @Nullable String rawArgs,
                                 List<ArgType> types, List<Object> values) {
        CommandDefinition def = program.command(name);
        ExecutionContext ctx = new ExecutionContext(source.getServer(), source.getPlayer(), source);
        if (types.isEmpty()) {
            ctx.setPlaceholder("args", rawArgs == null ? "" : rawArgs);
            List<Object> split = com.scriptcraft.command.CommandTabCompleter.splitRawArgs(rawArgs);
            if (!split.isEmpty()) {
                List<ArgType> textTypes = java.util.Collections.nCopies(split.size(), ArgType.TEXT);
                ctx.setCommandArguments(textTypes, split);
                ctx.setPlaceholder("args", rawArgs == null ? "" : rawArgs);
            }
        } else {
            ctx.setCommandArguments(types, values);
        }
        if (def != null) {
            if (!hasCommandPermission(def, source)) {
                String pMsg = def.permissionMessage();
                if (pMsg != null && !pMsg.isEmpty()) {
                    String formatted = ctx.format(pMsg);
                    if (source.getPlayer() != null) {
                        source.getPlayer().sendSystemMessage(net.minecraft.network.chat.Component.literal(formatted));
                    } else {
                        source.sendFailure(net.minecraft.network.chat.Component.literal(formatted));
                    }
                } else {
                    Feedback.fail(source, "command.disabled", name);
                }
                return 0;
            }
            if (def.cooldownMs() > 0L && source.getEntity() instanceof ServerPlayer sp) {
                long now = System.currentTimeMillis();
                String cdKey = def.name() + ":" + sp.getUUID();
                Long until = COMMAND_COOLDOWNS.get(cdKey);
                if (until != null && until > now) {
                    long remMs = until - now;
                    String remStr = formatRemainingMs(remMs);
                    String remSec = String.format(java.util.Locale.ROOT, "%.1f", remMs / 1000.0);
                    ctx.setPlaceholder("remaining_time", remStr);
                    ctx.setPlaceholder("remaining time", remStr);
                    ctx.setPlaceholder("remaining_seconds", remSec);
                    String rawCdMsg = (def.cooldownMessage() != null && !def.cooldownMessage().isEmpty())
                            ? def.cooldownMessage()
                            : "&cПодождите ещё %remaining time%!";
                    sp.sendSystemMessage(net.minecraft.network.chat.Component.literal(ctx.format(rawCdMsg)));
                    return 0;
                }
                COMMAND_COOLDOWNS.put(cdKey, now + def.cooldownMs());
            }
        }
        try {
            if (!program.runCommand(name, ctx)) {
                // Скрипт выключен или команда удалена, но узел Brigadier остаётся до перезапуска.
                Feedback.fail(source, "command.disabled", name);
                return 0;
            }
            return 1;
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? e.toString() : e.getMessage();
            String errFile = ctx.script() != null && !ctx.script().isEmpty() ? ctx.script() : (def == null ? "" : def.file());
            noteRuntime(errFile, ctx.line(), message, source.getPlayer(), source.getServer());
            Feedback.fail(source, "command.error", name, message);
            return 0;
        }
    }
}
