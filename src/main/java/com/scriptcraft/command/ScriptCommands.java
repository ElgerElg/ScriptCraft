package com.scriptcraft.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.lang.Feedback;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.resources.ResourceIndex;
import com.scriptcraft.resources.ResourceSync;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.ScriptPaths;
import com.scriptcraft.script.parser.ArgSpec;
import com.scriptcraft.script.parser.CommandDefinition;
import com.scriptcraft.script.runtime.ArgType;
import com.scriptcraft.script.runtime.ItemResolver;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Команды мода (/scriptcraft, /sc, /script) и команды, объявленные в скриптах (command /hello:).
 *
 * Почему три одинаковых дерева, а не redirect: у Brigadier redirect не переносит executes() корневого узла,
 * поэтому "/sc" без аргументов не показал бы справку. Одна функция строит дерево трижды — поведение идентично.
 *
 * Горячая перезагрузка:
 * - новая команда добавляется в дерево, и дерево заново отправляется игрокам;
 * - аргументы уже существующей команды скрипта собираются заново (старый узел снимается);
 * - удалённая или выключенная команда остаётся в дереве до перезапуска и при вызове пишет «выключена»;
 * - изменённые действия и permission применяются сразу.
 */
public final class ScriptCommands {
    /** Корневые команды мода. Первая — основная, остальные — синонимы. */
    public static final List<String> ROOTS = List.of("scriptcraft", "sc", "script");
    /** Защищённые корни управления модом: их нельзя перекрыть из скрипта, чтобы не потерять /sc reload. */
    private static final Set<String> PROTECTED_ROOTS = Set.of("scriptcraft", "sc");

    /** Имена, которые зарегистрировали мы (чтобы не путать со своими при повторной регистрации). */
    private static final Set<String> REGISTERED = new HashSet<>();
    /** Сохранённые ванильные/модовые узлы команд, временно заменённые скриптом при commandOverridePriority = "high". */
    private static final Map<String, com.mojang.brigadier.tree.CommandNode<CommandSourceStack>> OVERRIDDEN_EXTERNAL = new java.util.HashMap<>();
    /** Алиасы /minecraft:<имя>, созданные для доступа к заменённым ванильным командам. */
    private static final Set<String> ADDED_FALLBACK_ALIASES = new HashSet<>();
    private static CommandDispatcher<CommandSourceStack> LAST_DISPATCHER;
    /** Нужен ItemArgument: без него тип item в команде скрипта не собрать. */
    private static net.minecraft.commands.CommandBuildContext BUILD;

    /** Подсказки: включённые скрипты (для reload и disable). */
    private static final SuggestionProvider<CommandSourceStack> ENABLED_SCRIPTS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(suggestions(name -> !ScriptPaths.isDisabled(name)), builder);
    /**
     * Имена скриптов для /sc reload. config и resources — не скрипты, а отдельные слова команды,
     * поэтому файл с таким именем в подсказках не показывается и этой командой не перечитывается.
     */
    private static final SuggestionProvider<CommandSourceStack> RELOAD_SCRIPTS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(suggestions(name -> !ScriptPaths.isDisabled(name))
                    .filter(name -> !name.equals("config") && !name.equals("resources")), builder);
    /** Подсказки: выключенные скрипты (для enable), показываются без минуса. */
    private static final SuggestionProvider<CommandSourceStack> DISABLED_SCRIPTS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(suggestions(ScriptPaths::isDisabled), builder);

    /** Подсказки: id привязанных define (для /sc give). */
    private static final SuggestionProvider<CommandSourceStack> BOUND_IDS = (ctx, builder) -> {
        return SharedSuggestionProvider.suggest(Bindings.current().allIds(), builder);
    };

    /** Подсказки: id 3D-сущностей из define entity (для /sc summon и /sc spawn). */
    private static final SuggestionProvider<CommandSourceStack> GEO_ENTITY_IDS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(ScriptLoader.getProgram().entities().keySet(), builder);

    private ScriptCommands() {
    }

    /** Имена скриптов без ".sc" и без ведущего "-" (как их удобно набирать). */
    private static Stream<String> suggestions(Predicate<String> filter) {
        return ScriptPaths.listScripts().stream()
                .filter(filter)
                .map(ScriptPaths::enabledName)
                .map(ScriptCommands::withoutExtension);
    }

    private static String withoutExtension(String name) {
        if (name.endsWith(ScriptPaths.EXTENSION)) {
            return name.substring(0, name.length() - ScriptPaths.EXTENSION.length());
        }
        if (name.endsWith(ScriptPaths.LEGACY_EXTENSION)) {
            return name.substring(0, name.length() - ScriptPaths.LEGACY_EXTENSION.length());
        }
        return name;
    }

    /** Вызывается из RegisterCommandsEvent — каждый раз с НОВЫМ диспетчером. */
    public static void registerAll(CommandDispatcher<CommandSourceStack> dispatcher,
                                   net.minecraft.commands.CommandBuildContext build) {
        BUILD = build;
        LAST_DISPATCHER = dispatcher;
        REGISTERED.clear();
        OVERRIDDEN_EXTERNAL.clear();
        ADDED_FALLBACK_ALIASES.clear();
        for (String root : ROOTS) {
            if (root.equals("script") && dispatcher.getRoot().getChild(root) != null) {
                // На случай, если другой мод уже занял /script — основная команда и /sc всё равно работают.
                continue;
            }
            dispatcher.register(buildRoot(root));
        }
        registerScriptCommands(dispatcher);
    }

    /** Дерево одной корневой команды: help, reload [config|resources|скрипт], enable, disable, list. */
    private static LiteralArgumentBuilder<CommandSourceStack> buildRoot(String root) {
        return Commands.literal(root)
                .requires(src -> src.hasPermission(2))
                // "/sc" без аргументов — справка
                .executes(ctx -> help(ctx.getSource(), root))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource(), root)))
                .then(Commands.literal("reload")
                        .executes(ctx -> reloadAll(ctx.getSource()))
                        // Слова раньше аргумента: Brigadier отдаёт им точное совпадение, скрипт не ищется.
                        .then(Commands.literal("config")
                                .executes(ctx -> reloadConfig(ctx.getSource())))
                        .then(Commands.literal("resources")
                                .executes(ctx -> reloadResources(ctx.getSource())))
                        // greedyString — чтобы работали подпапки "sub/name"
                        .then(Commands.argument("script", StringArgumentType.greedyString())
                                .suggests(RELOAD_SCRIPTS)
                                .executes(ctx -> ScriptLoader.reloadOne(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "script")))))
                .then(Commands.literal("enable")
                        .then(Commands.argument("script", StringArgumentType.greedyString())
                                .suggests(DISABLED_SCRIPTS)
                                .executes(ctx -> ScriptLoader.enable(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "script")))))
                .then(Commands.literal("disable")
                        .then(Commands.argument("script", StringArgumentType.greedyString())
                                .suggests(ENABLED_SCRIPTS)
                                .executes(ctx -> ScriptLoader.disable(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "script")))))
                .then(Commands.literal("list").executes(ctx -> ScriptLoader.list(ctx.getSource())))
                .then(Commands.literal("ids").executes(ctx -> ids(ctx.getSource())))
                // Ванильная /give не знает id скриптов (в реестре только scriptcraft:dyn_*), поэтому своя.
                .then(Commands.literal("give")
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("item", ResourceLocationArgument.id())
                                        .suggests(BOUND_IDS)
                                        .executes(ctx -> give(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"),
                                                ResourceLocationArgument.getId(ctx, "item"), 1))
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64 * 36))
                                                .executes(ctx -> give(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"),
                                                        ResourceLocationArgument.getId(ctx, "item"),
                                                        IntegerArgumentType.getInteger(ctx, "count")))))))
                // Призыв кастомных 3D-мобов из define entity: /sc summon <id> [x y z]  или  /sc spawn <id> [x y z]
                .then(buildSummonNode("summon"))
                .then(buildSummonNode("spawn"))
                // Пересчёт небесного и блочного света для уже построенных чанков: /sc relight [radius|all]
                .then(Commands.literal("relight")
                        .executes(ctx -> relightChunks(ctx.getSource(), 8, false))
                        .then(Commands.literal("all")
                                .executes(ctx -> relightChunks(ctx.getSource(), 0, true)))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(1, 24))
                                .executes(ctx -> relightChunks(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "radius"), false))));
    }

    /**
     * Полный пересчёт SkyLight + BlockLight для уже загруженных чанков текущего измерения
     * (чинит старые .mca-чанки с залипшим {@code 15 sky} после правок {@code block_light} / крыш).
     */
    private static int relightChunks(CommandSourceStack source, int radius, boolean allLoaded) {
        net.minecraft.server.level.ServerLevel level = source.getLevel();
        net.minecraft.server.MinecraftServer server = source.getServer();
        com.scriptcraft.registry.ScriptBlock.invalidateAllCaches();

        java.util.LinkedHashMap<Long, net.minecraft.world.level.chunk.LevelChunk> targets = new java.util.LinkedHashMap<>();
        net.minecraft.server.level.ServerChunkCache chunkSource = level.getChunkSource();
        if (allLoaded) {
            if (chunkSource.chunkMap instanceof com.scriptcraft.mixin.ChunkMapAccessor acc) {
                for (net.minecraft.server.level.ChunkHolder holder : acc.scriptcraft$getChunks()) {
                    net.minecraft.world.level.chunk.LevelChunk lc = holder.getFullChunk();
                    if (lc != null) {
                        targets.put(lc.getPos().toLong(), lc);
                    }
                }
            }
        } else {
            net.minecraft.core.BlockPos center = net.minecraft.core.BlockPos.containing(source.getPosition());
            int ccx = center.getX() >> 4;
            int ccz = center.getZ() >> 4;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    net.minecraft.world.level.chunk.LevelChunk lc = chunkSource.getChunkNow(ccx + dx, ccz + dz);
                    if (lc != null) {
                        targets.put(lc.getPos().toLong(), lc);
                    }
                }
            }
        }

        if (targets.isEmpty()) {
            Feedback.fail(source, "relight.none");
            return 0;
        }

        java.util.List<net.minecraft.world.level.chunk.LevelChunk> chunks = new java.util.ArrayList<>(targets.values());
        net.minecraft.server.level.ThreadedLevelLightEngine lightEngine = chunkSource.getLightEngine();
        int minSec = level.getMinSection() - 1;
        int maxSec = level.getMaxSection() + 1;
        long startNs = System.nanoTime();
        Feedback.ok(source, "relight.start", chunks.size());

        // 1. Обнуляем старые световые секции и заново строим ChunkSkyLightSources по актуальным свойствам блоков
        for (net.minecraft.world.level.chunk.LevelChunk chunk : chunks) {
            net.minecraft.world.level.ChunkPos cp = chunk.getPos();
            chunk.setLightCorrect(false);
            chunk.initializeLightSources();
            lightEngine.setLightEnabled(cp, false);
            for (int sy = minSec; sy <= maxSec; sy++) {
                net.minecraft.core.SectionPos sp = net.minecraft.core.SectionPos.of(cp, sy);
                lightEngine.queueSectionData(net.minecraft.world.level.LightLayer.SKY, sp,
                        new net.minecraft.world.level.chunk.DataLayer());
                lightEngine.queueSectionData(net.minecraft.world.level.LightLayer.BLOCK, sp,
                        new net.minecraft.world.level.chunk.DataLayer());
            }
            net.minecraft.world.level.chunk.LevelChunkSection[] secs = chunk.getSections();
            for (int si = 0; si < secs.length; si++) {
                int secY = level.getSectionYFromSectionIndex(si);
                lightEngine.updateSectionStatus(net.minecraft.core.SectionPos.of(cp, secY), secs[si].hasOnlyAir());
            }
            lightEngine.setLightEnabled(cp, true);
        }

        // 2. Пересчитываем источники неба и блоков во всех выбранных чанках + на 1-чанковой границе соседей
        java.util.HashSet<Long> borderNeighbors = new java.util.HashSet<>();
        for (net.minecraft.world.level.chunk.LevelChunk chunk : chunks) {
            net.minecraft.world.level.ChunkPos cp = chunk.getPos();
            lightEngine.propagateLightSources(cp);
            for (int ox = -1; ox <= 1; ox++) {
                for (int oz = -1; oz <= 1; oz++) {
                    if (ox == 0 && oz == 0) continue;
                    long nKey = net.minecraft.world.level.ChunkPos.asLong(cp.x + ox, cp.z + oz);
                    if (!targets.containsKey(nKey) && borderNeighbors.add(nKey)) {
                        net.minecraft.world.level.chunk.LevelChunk nChunk = chunkSource.getChunkNow(cp.x + ox, cp.z + oz);
                        if (nChunk != null) {
                            lightEngine.propagateLightSources(nChunk.getPos());
                        }
                    }
                }
            }
        }

        lightEngine.tryScheduleUpdate();

        // 3. Барьер: после завершения всех задач потока освещения помечаем чанки на сохранение и шлём клиентам пакеты
        net.minecraft.world.level.chunk.LevelChunk lastChunk = chunks.get(chunks.size() - 1);
        lightEngine.initializeLight(lastChunk, true).thenRunAsync(() -> {
            for (net.minecraft.world.level.chunk.LevelChunk chunk : chunks) {
                net.minecraft.world.level.ChunkPos cp = chunk.getPos();
                chunk.setLightCorrect(true);
                chunk.setUnsaved(true);
                net.minecraft.network.protocol.game.ClientboundLightUpdatePacket pkt =
                        new net.minecraft.network.protocol.game.ClientboundLightUpdatePacket(cp, lightEngine, null, null);
                for (ServerPlayer sp : chunkSource.chunkMap.getPlayers(cp, false)) {
                    sp.connection.send(pkt);
                }
            }
            long ms = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
            Feedback.ok(source, "relight.done", chunks.size(), ms);
        }, server);

        return chunks.size();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildSummonNode(String literal) {
        return Commands.literal(literal)
                .then(Commands.argument("entity", ResourceLocationArgument.id())
                        .suggests(GEO_ENTITY_IDS)
                        .executes(ctx -> summonGeo(ctx.getSource(), ResourceLocationArgument.getId(ctx, "entity"),
                                ctx.getSource().getPosition()))
                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.Vec3Argument.vec3())
                                .executes(ctx -> summonGeo(ctx.getSource(), ResourceLocationArgument.getId(ctx, "entity"),
                                        net.minecraft.commands.arguments.coordinates.Vec3Argument.getVec3(ctx, "pos")))));
    }

    private static int summonGeo(CommandSourceStack source, ResourceLocation id, net.minecraft.world.phys.Vec3 pos) {
        String key = id.toString().toLowerCase(Locale.ROOT);
        var def = ScriptLoader.getProgram().entity(key);
        if (def == null && "minecraft".equals(id.getNamespace())) {
            for (var e : ScriptLoader.getProgram().entities().entrySet()) {
                if (e.getKey().endsWith(":" + id.getPath().toLowerCase(Locale.ROOT))) {
                    def = e.getValue();
                    break;
                }
            }
        }
        if (def == null) {
            Feedback.failText(source, "Неизвестная 3D-сущность '" + id + "' (доступные: "
                    + String.join(", ", ScriptLoader.getProgram().entities().keySet()) + ")");
            return 0;
        }
        var level = source.getLevel();
        var geo = com.scriptcraft.registry.ScriptRegistries.GEO_ENTITY.get().create(level);
        if (geo == null) return 0;
        float yaw = source.getEntity() != null ? source.getEntity().getYRot() + 180f : 0f;
        geo.moveTo(pos.x, pos.y, pos.z, yaw, 0f);
        geo.applyDefinition(def);
        if (def.displayName() != null && !def.displayName().isBlank()) {
            geo.setCustomName(com.scriptcraft.util.TextFormat.format(def.displayName()));
        }
        level.addFreshEntity(geo);
        Feedback.showColored(source, "\u00a7aПризвана 3D-сущность \u00a7e" + def.id());
        return 1;
    }

    /** /sc ids: какие технические id (F3, ванильные команды, датапаки) получили define из скриптов. */
    private static int ids(CommandSourceStack source) {
        Bindings.Snapshot b = Bindings.current();
        if (b.isEmpty()) {
            Feedback.ok(source, "ids.none");
            return 1;
        }
        Feedback.ok(source, "ids.header");
        List<String> all = b.allIds();
        for (String id : all) {
            String poolId = b.poolId(id);
            if (poolId == null) {
                Feedback.ok(source, "ids.real", id);
            } else {
                Feedback.ok(source, "ids.temporary", id, poolId);
            }
        }
        return all.size();
    }

    /** /sc give <игроки> <id> [количество] — как give в скриптах: example:ruby_block, ruby, diamond. */
    private static int give(CommandSourceStack source, Collection<ServerPlayer> targets, ResourceLocation id, int count) {
        // "ruby" Brigadier читает как minecraft:ruby — тогда ищем ещё и по короткому имени.
        Item item = ItemResolver.resolve(id.toString())
                .or(() -> "minecraft".equals(id.getNamespace()) ? ItemResolver.resolve(id.getPath()) : java.util.Optional.empty())
                .orElse(null);
        if (item == null) {
            Feedback.fail(source, "give.unknown", id.toString());
            return 0;
        }
        int maxStack = new ItemStack(item).getMaxStackSize();
        for (ServerPlayer p : targets) {
            int left = count;
            while (left > 0) {
                int size = Math.min(left, maxStack);
                ItemStack stack = new ItemStack(item, size);
                if (!p.getInventory().add(stack)) {
                    p.drop(stack, false);
                }
                left -= size;
            }
        }
        Component name = new ItemStack(item).getHoverName();
        Feedback.ok(source, "give.done", count, name.getString(), targets.size());
        return targets.size();
    }

    /** /sc reload: конфиг, ресурсы и все скрипты. */
    private static int reloadAll(CommandSourceStack source) {
        reloadConfig(source);
        reloadResources(source);
        return ScriptLoader.reloadAll(source);
    }

    /** Перечитать scriptcraft/config.toml. */
    public static int reloadConfig(CommandSourceStack source) {
        String error = ScriptCraftConfig.reloadFromDisk();
        if (error != null) {
            Feedback.fail(source, "config.reload_failed", error);
            return 0;
        }
        com.scriptcraft.studio.StudioRooms.onConfigChange(source.getServer());
        syncCommands(source.getServer());
        Feedback.ok(source, "config.reloaded", ScriptCraftConfig.language());
        return 1;
    }

    /** Пересобрать команды скриптов и разослать дерево онлайн-игрокам (например после смены commandOverridePriority). */
    public static void syncCommands(@Nullable net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        registerScriptCommands(server.getCommands().getDispatcher());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            server.getCommands().sendCommands(player);
        }
    }

    /** /sc reload resources: перечитать scriptcraft/resources/assets и разослать изменения игрокам онлайн. */
    public static int reloadResources(CommandSourceStack source) {
        String error = ResourceSync.reloadAndPush(source.getServer());
        if (error != null) {
            Feedback.fail(source, "resources.reload_failed", error);
            return 0;
        }
        com.scriptcraft.studio.StudioExplorer.clearResourcesDirty(source.getServer());
        int files = ResourceIndex.entries().size();
        long kb = ResourceIndex.totalBytes() / 1024;
        if (ScriptCraftConfig.syncResourcesToClients()) {
            int players = source.getServer().getPlayerList().getPlayerCount();
            Feedback.ok(source, "resources.reloaded", files, kb, players);
        } else {
            Feedback.ok(source, "resources.reloaded_nosync", files, kb);
        }
        // data/ (лут, теги, рецепты) перечитывает ванильная /reload — подсказываем.
        Feedback.ok(source, "resources.data_hint");
        return 1;
    }

    private static int help(CommandSourceStack source, String root) {
        for (String line : Messages.helpLines(root)) {
            Feedback.showColored(source, line);
        }
        return 1;
    }

    /**
     * Команды текущих скриптов. Уже нашу команду снимаем и ставим снова:
     * так новый список аргументов виден после /sc reload, без перезапуска сервера.
     * При commandOverridePriority = "high" (по умолчанию) команда скрипта заменяет одноимённую
     * ванильную/модовую команду (например /gamemode), сохраняя оригинал в резерв и под /minecraft:<имя>.
     */
    public static void registerScriptCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (LAST_DISPATCHER != dispatcher) {
            LAST_DISPATCHER = dispatcher;
            REGISTERED.clear();
            OVERRIDDEN_EXTERNAL.clear();
            ADDED_FALLBACK_ALIASES.clear();
        }
        boolean highPriority = ScriptCraftConfig.highCommandOverridePriority();
        java.util.Set<String> activeNames = new java.util.HashSet<>(ScriptLoader.getProgram().commandNames());
        for (String stale : List.copyOf(REGISTERED)) {
            boolean mustYieldToExternal = !highPriority && OVERRIDDEN_EXTERNAL.containsKey(stale);
            if (!activeNames.contains(stale) || mustYieldToExternal) {
                if (dispatcher.getRoot().getChild(stale) == null || removeChild(dispatcher.getRoot(), stale)) {
                    REGISTERED.remove(stale);
                    restoreExternalIfPresent(dispatcher, stale);
                }
            }
        }
        for (String name : ScriptLoader.getProgram().commandNames()) {
            if (PROTECTED_ROOTS.contains(name)) {
                continue;
            }
            var existing = dispatcher.getRoot().getChild(name);
            if (REGISTERED.contains(name)) {
                if (existing != null && !removeChild(dispatcher.getRoot(), name)) {
                    continue;
                }
                REGISTERED.remove(name);
            } else if (existing != null) {
                if (!highPriority) {
                    continue;
                }
                OVERRIDDEN_EXTERNAL.putIfAbsent(name, existing);
                registerVanillaFallback(dispatcher, name, existing);
                if (!removeChild(dispatcher.getRoot(), name)) {
                    OVERRIDDEN_EXTERNAL.remove(name);
                    removeVanillaFallback(dispatcher, name);
                    continue;
                }
            }
            CommandDefinition def = ScriptLoader.getProgram().command(name);
            LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(name)
                    .requires(src -> ScriptLoader.commandAllowed(name, src));
            if (def == null || def.arguments().isEmpty()) {
                root.executes(ctx -> ScriptLoader.runCommand(name, ctx.getSource(), "", List.of(), List.of()));
                root.then(Commands.argument("args", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> CommandTabCompleter.suggest(name, ctx, builder))
                        .executes(ctx -> ScriptLoader.runCommand(name, ctx.getSource(),
                                StringArgumentType.getString(ctx, "args"), List.of(), List.of())));
            } else {
                attachArguments(root, name, def.arguments(), 0);
            }
            dispatcher.register(root);
            REGISTERED.add(name);
        }
        hookExternalTabCompleteTargets(dispatcher);
    }

    private static void registerVanillaFallback(CommandDispatcher<CommandSourceStack> dispatcher,
                                                String name,
                                                com.mojang.brigadier.tree.CommandNode<CommandSourceStack> original) {
        if (name.indexOf(':') >= 0) {
            return;
        }
        String fallbackName = "minecraft:" + name;
        if (dispatcher.getRoot().getChild(fallbackName) != null) {
            return;
        }
        LiteralArgumentBuilder<CommandSourceStack> fb = Commands.literal(fallbackName)
                .requires(original.getRequirement());
        if (original.getCommand() != null) {
            fb.executes(original.getCommand());
        }
        if (original.getRedirect() != null) {
            fb.forward(original.getRedirect(), original.getRedirectModifier(), original.isFork());
        }
        for (var child : original.getChildren()) {
            fb.then(child);
        }
        dispatcher.register(fb);
        ADDED_FALLBACK_ALIASES.add(fallbackName);
    }

    private static void removeVanillaFallback(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        String fallbackName = "minecraft:" + name;
        if (ADDED_FALLBACK_ALIASES.remove(fallbackName) && dispatcher.getRoot().getChild(fallbackName) != null) {
            removeChild(dispatcher.getRoot(), fallbackName);
        }
    }

    private static void restoreExternalIfPresent(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        var orig = OVERRIDDEN_EXTERNAL.remove(name);
        removeVanillaFallback(dispatcher, name);
        if (orig != null && dispatcher.getRoot().getChild(name) == null) {
            dispatcher.getRoot().addChild(orig);
        }
    }

    private static final java.util.Map<com.mojang.brigadier.tree.ArgumentCommandNode<?, ?>, SuggestionProvider<CommandSourceStack>> WRAPPED_EXTERNAL =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** Если в скрипте объявлен "on tab complete of /чужая_команда:", оборачиваем её аргументы без потери ванильных подсказок. */
    @SuppressWarnings("unchecked")
    private static void hookExternalTabCompleteTargets(CommandDispatcher<CommandSourceStack> dispatcher) {
        var handlers = ScriptLoader.getProgram().eventHandlers(com.scriptcraft.script.runtime.ScriptEvent.TAB_COMPLETE);
        if (handlers.isEmpty()) {
            return;
        }
        Set<String> externalTargets = new HashSet<>();
        for (var h : handlers) {
            if (h.filter() == null || h.filter().equals("*") || h.filter().equals("any")) {
                continue;
            }
            for (String part : h.filter().split(",")) {
                String c = part.strip();
                if (!c.isEmpty() && !REGISTERED.contains(c) && !ROOTS.contains(c)) {
                    externalTargets.add(c);
                }
            }
        }
        if (externalTargets.isEmpty()) {
            return;
        }
        try {
            Field customField = com.mojang.brigadier.tree.ArgumentCommandNode.class.getDeclaredField("customSuggestions");
            customField.setAccessible(true);
            for (String ext : externalTargets) {
                var node = dispatcher.getRoot().getChild(ext);
                if (node != null) {
                    wrapNodeChildren(node, ext, customField);
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static void wrapNodeChildren(com.mojang.brigadier.tree.CommandNode<CommandSourceStack> parent,
                                         String rootName, Field customField) throws IllegalAccessException {
        for (var child : parent.getChildren()) {
            if (child instanceof com.mojang.brigadier.tree.ArgumentCommandNode<CommandSourceStack, ?> argNode) {
                if (!WRAPPED_EXTERNAL.containsKey(argNode)) {
                    SuggestionProvider<CommandSourceStack> orig =
                            (SuggestionProvider<CommandSourceStack>) customField.get(argNode);
                    WRAPPED_EXTERNAL.put(argNode, orig);
                    SuggestionProvider<CommandSourceStack> wrapper = (ctx, builder) -> {
                        var res = CommandTabCompleter.suggest(rootName, ctx, builder);
                        if (!ScriptLoader.getProgram().eventHandlers(com.scriptcraft.script.runtime.ScriptEvent.TAB_COMPLETE).isEmpty()) {
                            return res;
                        }
                        SuggestionProvider<CommandSourceStack> saved = WRAPPED_EXTERNAL.get(argNode);
                        return saved != null ? saved.getSuggestions(ctx, builder) : argNode.listSuggestions(ctx, builder);
                    };
                    customField.set(argNode, wrapper);
                }
            }
            wrapNodeChildren(child, rootName, customField);
        }
    }

    /** Снимает узел, который поставили мы. Brigadier сам узлы не удаляет, карты детей у него закрытые. */
    private static boolean removeChild(com.mojang.brigadier.tree.CommandNode<?> node, String name) {
        try {
            for (String fieldName : List.of("children", "literals", "arguments")) {
                Field field = com.mojang.brigadier.tree.CommandNode.class.getDeclaredField(fieldName);
                field.setAccessible(true);
                @SuppressWarnings("unchecked")
                Map<String, ?> map = (Map<String, ?>) field.get(node);
                map.remove(name);
            }
            return node.getChild(name) == null;
        } catch (ReflectiveOperationException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось заменить команду /{}: {}", name, e.toString());
            return false;
        }
    }

    /** Слово (take) — узел literal. Тип — аргумент. Необязательный тип можно пропустить. */
    private static void attachArguments(ArgumentBuilder<CommandSourceStack, ?> parent, String name,
                                        List<ArgSpec> specs, int index) {
        if (index >= specs.size()) {
            parent.executes(ctx -> invoke(name, ctx, specs));
            return;
        }
        ArgSpec spec = specs.get(index);
        if (spec.isLiteral()) {
            var next = Commands.literal(spec.literal());
            attachArguments(next, name, specs, index + 1);
            parent.then(next);
            return;
        }
        // Всегда разрешаем выполнить команду без оставшихся аргументов (тогда они равны <none> / is not set),
        // чтобы в скрипте работала проверка "if arg-1 is not set:" даже для <text>, <player>, <integer> и т.д.
        parent.executes(ctx -> invoke(name, ctx, specs));
        boolean isLast = (index == specs.size() - 1);
        var next = Commands.argument("a" + index, argumentType(spec.type(), isLast))
                .suggests((ctx, builder) -> CommandTabCompleter.suggest(name, ctx, builder));
        attachArguments(next, name, specs, index + 1);
        parent.then(next);
    }

    private static int invoke(String name, CommandContext<CommandSourceStack> ctx, List<ArgSpec> specs) {
        List<ArgType> types = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < specs.size(); i++) {
            ArgSpec spec = specs.get(i);
            if (spec.isLiteral()) {
                continue;
            }
            ArgType argType = spec.type();
            Object val = readArgument(ctx, argType, "a" + i);
            if (val == null && spec.defaultValue() != null) {
                val = coerceDefault(argType, spec.defaultValue());
            }
            if (argType == ArgType.OFFLINE && val instanceof String s && !s.isBlank()) {
                var srv = ctx.getSource().getServer();
                var resolved = com.scriptcraft.script.runtime.OfflinePlayers.parseOfflinePlayer(srv, s);
                if (resolved == null) {
                    boolean ru = "ru".equalsIgnoreCase(ScriptCraftConfig.language());
                    Feedback.failText(ctx.getSource(), ru
                            ? "Некорректный ник игрока '" + s + "'"
                            : "Invalid player name '" + s + "'");
                    return 0;
                }
                val = resolved.name();
            }
            types.add(argType);
            values.add(val);
        }
        return ScriptLoader.runCommand(name, ctx.getSource(), null, types, values);
    }

    @Nullable
    private static Object coerceDefault(ArgType type, String raw) {
        if (raw == null) return null;
        return switch (type) {
            case TEXT, OFFLINE, PLAYER, WORLD, ITEM -> raw;
            case DATE -> dateText(raw);
            case TIMESPAN -> {
                Long ms = com.scriptcraft.script.runtime.ScriptTimespan.parseText(raw);
                yield ms != null ? com.scriptcraft.script.runtime.ScriptTimespan.encode(ms) : raw;
            }
            case INTEGER -> {
                try {
                    yield (double) Long.parseLong(raw.strip());
                } catch (NumberFormatException e) {
                    yield raw;
                }
            }
            case NUMBER -> {
                try {
                    yield Double.parseDouble(raw.strip());
                } catch (NumberFormatException e) {
                    yield raw;
                }
            }
            case BOOLEAN -> "true".equalsIgnoreCase(raw.strip()) || "yes".equalsIgnoreCase(raw.strip()) || "1".equals(raw.strip());
        };
    }

    private static com.mojang.brigadier.arguments.ArgumentType<?> argumentType(ArgType type, boolean last) {
        return switch (type) {
            case TEXT -> last ? StringArgumentType.greedyString() : UnicodeTextArgument.unicodeText();
            case DATE, TIMESPAN -> UnicodeTextArgument.unicodeText();
            case PLAYER -> EntityArgument.player();
            case OFFLINE -> StringArgumentType.word();
            case INTEGER -> IntegerArgumentType.integer();
            case NUMBER -> DoubleArgumentType.doubleArg();
            case BOOLEAN -> BoolArgumentType.bool();
            case WORLD -> DimensionArgument.dimension();
            case ITEM -> ItemArgument.item(BUILD);
        };
    }

    @Nullable
    private static Object readArgument(CommandContext<CommandSourceStack> ctx, ArgType type, String id) {
        try {
            ctx.getArgument(id, Object.class);
        } catch (IllegalArgumentException e) {
            return null;
        }
        try {
            return readPresent(ctx, type, id);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            // Если EntityArgument.getPlayer не смог разрешить селектор (например, @p/регистр из консоли),
            // пробуем достать сырой токен аргумента и найти онлайн-игрока без учёта регистра
            if (type == ArgType.PLAYER) {
                String rawTok = rawArgToken(ctx, id);
                if (rawTok != null && !rawTok.isEmpty() && !rawTok.startsWith("@")) {
                    var srv = ctx.getSource().getServer();
                    if (srv != null) {
                        for (ServerPlayer p : srv.getPlayerList().getPlayers()) {
                            if (p.getGameProfile().getName().equalsIgnoreCase(rawTok)) {
                                return p.getGameProfile().getName();
                            }
                        }
                    }
                    return rawTok;
                }
            }
            return null;
        }
    }

    @Nullable
    private static String rawArgToken(CommandContext<CommandSourceStack> ctx, String id) {
        try {
            var nodes = ctx.getNodes();
            String input = ctx.getInput();
            for (var pn : nodes) {
                if (id.equals(pn.getNode().getName())) {
                    var range = pn.getRange();
                    if (range.getStart() >= 0 && range.getEnd() <= input.length() && range.getStart() < range.getEnd()) {
                        return input.substring(range.getStart(), range.getEnd()).strip();
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static Object readPresent(CommandContext<CommandSourceStack> ctx, ArgType type, String id)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return switch (type) {
            case TEXT -> ctx.getArgument(id, String.class);
            case DATE -> dateText(ctx.getArgument(id, String.class));
            case TIMESPAN -> {
                String raw = ctx.getArgument(id, String.class);
                Long ms = com.scriptcraft.script.runtime.ScriptTimespan.parseText(raw);
                yield ms != null ? com.scriptcraft.script.runtime.ScriptTimespan.encode(ms) : raw;
            }
            case PLAYER -> EntityArgument.getPlayer(ctx, id).getGameProfile().getName();
            case OFFLINE -> StringArgumentType.getString(ctx, id);
            case INTEGER -> (double) IntegerArgumentType.getInteger(ctx, id);
            case NUMBER -> DoubleArgumentType.getDouble(ctx, id);
            case BOOLEAN -> BoolArgumentType.getBool(ctx, id);
            case WORLD -> DimensionArgument.getDimension(ctx, id).dimension().location().toString();
            case ITEM -> {
                ItemInput input = ItemArgument.getItem(ctx, id);
                var key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(input.getItem());
                yield key == null ? "minecraft:air" : key.toString();
            }
        };
    }

    /** today, tomorrow, yesterday и ГГГГ-ММ-ДД. Незнакомое слово остаётся как есть. */
    private static String dateText(String raw) {
        String s = raw.strip().toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now();
        LocalDate date = switch (s) {
            case "today", "now" -> today;
            case "tomorrow" -> today.plusDays(1);
            case "yesterday" -> today.minusDays(1);
            default -> {
                try {
                    yield LocalDate.parse(s);
                } catch (RuntimeException e) {
                    yield null;
                }
            }
        };
        return date == null ? raw : date.toString();
    }
}
