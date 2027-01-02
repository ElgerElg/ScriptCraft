package com.scriptcraft.event;

import com.scriptcraft.command.ScriptCommands;
import com.scriptcraft.hud.HudManager;
import com.scriptcraft.registry.BindingStore;
import com.scriptcraft.registry.BindingSync;
import com.scriptcraft.registry.SlotMigration;
import com.scriptcraft.resources.ResourceSync;
import com.scriptcraft.script.InputSync;
import com.scriptcraft.script.InputPolicy;
import com.scriptcraft.script.InventoryWatch;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.script.variables.VariableStore;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.ScoreboardManager;
import com.scriptcraft.script.runtime.ScriptScheduler;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.ArrowLooseEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.ItemFishedEvent;
import net.minecraftforge.event.entity.player.PlayerDestroyItemEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.MissingMappingsEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Мост между событиями Forge и событиями скриптов.
 * Регистрируется в конструкторе мода: MinecraftForge.EVENT_BUS.register(ServerEvents.class) — поэтому методы static.
 */
public final class ServerEvents {
    private static final Map<UUID, Boolean> SNEAK_STATE = new HashMap<>();
    private static final Map<UUID, Boolean> SPRINT_STATE = new HashMap<>();
    private static final Map<UUID, Boolean> WALK_STATE = new HashMap<>();
    private static final Map<UUID, Boolean> MOVING_STATE = new HashMap<>();
    private static final Map<UUID, WalkTrack> WALK_TRACK = new HashMap<>();
    private static final Map<UUID, MoveState> MOVE_STATE = new HashMap<>();
    private static final Map<UUID, Integer> LAST_LEFT_CLICK_TICK = new HashMap<>();
    private static final Map<UUID, Integer> LAST_RIGHT_CLICK_TICK = new HashMap<>();

    private record WalkTrack(ResourceLocation dim, double x, double y, double z, int idleTicks) {
    }

    private record MoveState(ResourceLocation dim, double x, double y, double z, float yaw, float pitch) {
    }

    /** Проверяет, идёт ли игрок/сущность (движется без спринта, полёта, плавания и транспорта). */
    public static boolean isWalking(net.minecraft.world.entity.Entity entity) {
        if (entity == null) return false;
        if (entity instanceof ServerPlayer sp) {
            return Boolean.TRUE.equals(WALK_STATE.get(sp.getUUID()));
        }
        if (entity.isSprinting() || entity.isSwimming() || entity.isPassenger()) {
            return false;
        }
        double dx = entity.getX() - entity.xo;
        double dz = entity.getZ() - entity.zo;
        return (dx * dx + dz * dz) > 0.0004 || entity.getDeltaMovement().horizontalDistanceSqr() > 0.0004;
    }

    /** Проверяет, движется ли игрок/сущность вообще (ходьба, бег, прыжок, полёт и т.д.). */
    public static boolean isMoving(net.minecraft.world.entity.Entity entity) {
        if (entity == null) return false;
        if (entity instanceof ServerPlayer sp) {
            return Boolean.TRUE.equals(MOVING_STATE.get(sp.getUUID()));
        }
        double dx = entity.getX() - entity.xo;
        double dy = entity.getY() - entity.yo;
        double dz = entity.getZ() - entity.zo;
        return (dx * dx + dy * dy + dz * dz) > 0.0004 || entity.getDeltaMovement().lengthSqr() > 0.0004;
    }

    private ServerEvents() {
    }

    /** Регистрация команд (LOWEST — после ванильных и модовых команд, чтобы работал commandOverridePriority = "high"). */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        ScriptCommands.registerAll(event.getDispatcher(), event.getBuildContext());
    }

    /** "on join:" */
    @SubscribeEvent
    public static void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.scriptcraft.script.runtime.OfflinePlayers.remember(player);
            // Предметы из временных слотов, чьи define теперь настоящие, — на настоящие id (до отправки привязок).
            SlotMigration.onPlayerLogin(player);
            // Сначала манифест ресурсов: клиент начнёт докачку, пока скрипт приветствует игрока.
            ResourceSync.onLogin(player);
            // Таблица привязок define -> слоты пула: клиент сразу знает новые блоки/предметы (без перезапуска).
            BindingSync.onLogin(player);
            // Полная синхронизация сохранённых и активных кастомных скинов всех игроков.
            com.scriptcraft.skin.SkinManager.onLogin(player);
            com.scriptcraft.screen.WorldScreenManager.onLogin(player);
            com.scriptcraft.script.runtime.ColoredLightManager.onLogin(player);
            com.scriptcraft.script.runtime.SpotlightManager.onLogin(player);
            com.scriptcraft.script.runtime.DecalManager.onLogin(player);
            com.scriptcraft.world.AiPatrolManager.onLogin(player);
            com.scriptcraft.screen.VanillaOverlayManager.onLogin(player);
            com.scriptcraft.hud.LookManager.onLogin(player);
            com.scriptcraft.script.runtime.EntityScaleManager.onLogin(player);
            com.scriptcraft.world.DynamicWorldManager.onLogin(player);
            com.scriptcraft.world.RegionManager.onLogin(player);
            com.scriptcraft.world.MovingStructureManager.onLogin(player);
            com.scriptcraft.script.runtime.KeybindManager.onLogin(player);
            com.scriptcraft.script.runtime.EntityVisibilityManager.onLogin(player);
            // HUD, созданный до выхода игрока, отправляется заново (клиент при отключении его стёр).
            // Если скрипт "on join" создаст тот же HUD ещё раз, повторной отправки не будет — сервер сравнит.
            com.scriptcraft.script.runtime.ScriptAttributes.syncEntityAttributes(player);
            HudManager.onLogin(player);
            // До скриптов входа: вещи с диска не считаются получением. give из on join — уже следующий тик.
            InventoryWatch.baseline(player);
            if (player.getServer() != null) {
                InputSync.sync(player.getServer());
                com.scriptcraft.script.runtime.LeashManager.syncToPlayer(player.getServer(), player);
                com.scriptcraft.script.runtime.PropManager.syncToPlayer(player);
            }
            if (player.getStats().getValue(Stats.CUSTOM.get(Stats.LEAVE_GAME)) == 0) {
                var first = ScriptLoader.fireEvent(ScriptEvent.FIRST_JOIN, player);
                if (first != null && first.isCancelled()) com.scriptcraft.script.runtime.JoinQuitMessages.setJoinMessage(player, "");
            }
            var join = ScriptLoader.fireEvent(ScriptEvent.JOIN, player);
            if (join != null && join.isCancelled()) com.scriptcraft.script.runtime.JoinQuitMessages.setJoinMessage(player, "");
            com.scriptcraft.script.runtime.JoinQuitMessages.flushJoinAfterEvent(player);
        }
    }

    /** "on quit:" */
    @SubscribeEvent
    public static void onPlayerQuit(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.scriptcraft.script.runtime.OfflinePlayers.remember(player);
            var quit = ScriptLoader.fireEvent(ScriptEvent.QUIT, player);
            if (quit != null && quit.isCancelled()) com.scriptcraft.script.runtime.JoinQuitMessages.setQuitMessage(player, "");
            com.scriptcraft.script.runtime.JoinQuitMessages.flushQuitAfterEvent(player);
            InventoryWatch.forget(player);
            ResourceSync.onLogout(player);
            com.scriptcraft.studio.StudioRooms.onQuit(player);
            com.scriptcraft.screen.ScreenManager.onQuit(player);
            com.scriptcraft.screen.VanillaOverlayManager.onQuit(player);
            com.scriptcraft.hud.LookManager.onLogout(player);
            com.scriptcraft.world.RemoteCameraManager.onLogout(player);
            com.scriptcraft.script.runtime.VehicleManager.onQuit(player);
            com.scriptcraft.script.runtime.BossBarManager.onQuit(player);
            com.scriptcraft.script.runtime.AnimationStateTracker.onPlayerQuit(player.getUUID());
            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.onServerQuit(player.getUUID());
            com.scriptcraft.script.runtime.ScriptAttributes.onPlayerQuit(player.getUUID());
            com.scriptcraft.script.runtime.KeybindManager.onQuit(player.getUUID());
            com.scriptcraft.world.RegionManager.onQuit(player);
            ScoreboardManager.onQuit(player);
            SNEAK_STATE.remove(player.getUUID());
            SPRINT_STATE.remove(player.getUUID());
            WALK_STATE.remove(player.getUUID());
            MOVING_STATE.remove(player.getUUID());
            WALK_TRACK.remove(player.getUUID());
            LAST_JUMP_TICK.remove(player.getUUID());
            InputPolicy.forget(player.getUUID());
            MOVE_STATE.remove(player.getUUID());
            LAST_LEFT_CLICK_TICK.remove(player.getUUID());
            LAST_RIGHT_CLICK_TICK.remove(player.getUUID());
        }
    }

    // ------------------------------------------------------------------ переменные

    /**
     * Старт сервера (мира): загружаем scriptcraft/variables/variables.json (с резервной копией),
     * временные переменные очищаются; строим индекс ресурсов для клиентов.
     */
    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        VariableStore.load(event.getServer());
        HudManager.loadPersistentWaypoints();
        com.scriptcraft.script.runtime.ColoredLightManager.reset();
        com.scriptcraft.world.BlockStorageManager.load();
        com.scriptcraft.world.DynamicWorldManager.onServerStarting(event.getServer());
        com.scriptcraft.skin.SkinManager.onServerStarting(event.getServer());
        ResourceSync.onServerStarting(event.getServer());
        com.scriptcraft.script.ScriptProfiler.onServerStarting();
        com.scriptcraft.studio.ScriptHistory.cleanup();
        // Мир загружен: define из скриптов получают слоты пула (запоминаются в данных мира).
        BindingSync.onServerStarting(event.getServer(), ScriptLoader.getProgram());
    }

    /** Ванильные команды с id из скриптов: /give @s example:ruby_block -> scriptcraft:dyn_block_N. */
    @SubscribeEvent
    public static void onCommand(net.minecraftforge.event.CommandEvent event) {
        BindingSync.onCommand(event);
        if (event.isCanceled()) {
            return;
        }
        if (event.getParseResults().getContext().getSource().getEntity() instanceof ServerPlayer player) {
            String raw = event.getParseResults().getReader().getString().strip();
            if (raw.startsWith("/")) {
                raw = raw.substring(1);
            }
            int sp = raw.indexOf(' ');
            String cmd = sp < 0 ? raw : raw.substring(0, sp);
            String args = sp < 0 ? "" : raw.substring(sp + 1).strip();
            run(ScriptEvent.COMMAND, player, event, Map.of("command", cmd, "args", args));
        }
    }

    /** Мир из старой версии мода: блоки под id скриптов (example:ruby_block) переназначаются на слоты пула. */
    @SubscribeEvent
    public static void onMissingMappings(MissingMappingsEvent event) {
        BindingSync.onMissingMappings(event);
    }

    /** Сервер полностью запущен: "on load:" всех включённых скриптов. */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        com.scriptcraft.world.DynamicRecipeManager.apply(event.getServer(), ScriptLoader.getProgram().recipes());
        com.scriptcraft.world.RegionManager.apply(event.getServer(), ScriptLoader.getProgram().regions());
        com.scriptcraft.world.LootTableManager.apply(ScriptLoader.getProgram().loots());
        com.scriptcraft.world.AiPatrolManager.applyDefinitions(event.getServer(),
                ScriptLoader.getProgram().patrols(), ScriptLoader.getProgram().aiProfiles());
        com.scriptcraft.script.runtime.DecalManager.loadPersistent();
        ScriptLoader.onServerStarted(event.getServer());
    }

    /** Остановка сервера: "on unload:" скриптов, затем сохраняем переменные, пока мир ещё доступен. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ScriptLoader.onServerStopping(event.getServer());
        VariableStore.save();
        HudManager.savePersistentWaypoints();
        com.scriptcraft.script.runtime.DecalManager.savePersistent();
        com.scriptcraft.world.BlockStorageManager.save();
        com.scriptcraft.world.MovingStructureManager.onServerStopping(event.getServer());
        com.scriptcraft.skin.SkinManager.onServerStopping();
    }

    /** Сервер остановлен: финальное сохранение и очистка памяти (важно для одиночной игры — следующий мир чистый). */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ScriptScheduler.clear(null);
        VariableStore.shutdown();
        com.scriptcraft.world.BlockStorageManager.shutdown();
        com.scriptcraft.screen.WorldScreenManager.onServerStopped();
        com.scriptcraft.script.runtime.EntityScaleManager.onServerStopped();
        com.scriptcraft.script.runtime.VehicleManager.onServerStopped();
        com.scriptcraft.world.DynamicRecipeManager.onServerStopped();
        com.scriptcraft.world.RegionManager.onServerStopped();
        com.scriptcraft.world.ChunkRelighter.clear();
        com.scriptcraft.world.MovingStructureManager.onServerStopped();
        com.scriptcraft.script.runtime.KeybindManager.onServerStopped();
        com.scriptcraft.script.runtime.EntityVisibilityManager.onServerStopped();
        com.scriptcraft.world.RemoteCameraManager.onServerStopped();
        com.scriptcraft.world.LootTableManager.clear();
        com.scriptcraft.script.runtime.SpotlightManager.reset();
        com.scriptcraft.script.runtime.DecalManager.reset();
        com.scriptcraft.world.AiPatrolManager.reset();
        com.scriptcraft.screen.VanillaOverlayManager.reset();
        com.scriptcraft.hud.LookManager.clearAll();
        com.scriptcraft.skin.SkinManager.onServerStopped();
        ResourceSync.onServerStopped();
        HudManager.onServerStopped();
        com.scriptcraft.screen.ScreenManager.clearAll();
        InventoryWatch.clear();
        SlotMigration.onServerStopped();
        BindingStore.onServerStopped();
        com.scriptcraft.studio.StudioRooms.clear();
        com.scriptcraft.script.ScriptProfiler.onServerStopped();
        ScoreboardManager.onServerStopped();
        com.scriptcraft.script.runtime.LeashManager.onServerStopped();
        com.scriptcraft.script.runtime.NpcManager.onServerStopped();
        com.scriptcraft.script.runtime.PropManager.onServerStopped();
        com.scriptcraft.script.runtime.AnimationStateTracker.onServerStopped();
        com.scriptcraft.script.runtime.PlayerAnimHitboxManager.onServerStopped();
        com.scriptcraft.script.runtime.ScriptAttributes.onServerStopped();
        com.scriptcraft.script.runtime.JoinQuitMessages.onServerStopped();
        com.scriptcraft.script.runtime.Effects.clearCustomNames();
        SNEAK_STATE.clear();
        SPRINT_STATE.clear();
        WALK_STATE.clear();
        MOVING_STATE.clear();
        WALK_TRACK.clear();
        LAST_JUMP_TICK.clear();
        InputPolicy.clear();
        MOVE_STATE.clear();
        LAST_LEFT_CLICK_TICK.clear();
        LAST_RIGHT_CLICK_TICK.clear();
    }

    /** Периодическое автосохранение (интервал — variablesSaveIntervalSeconds в конфиге). */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            VariableStore.tick();
            com.scriptcraft.config.ScriptCraftConfig.tick(event.getServer());
            ResourceSync.tick(event.getServer());
            SlotMigration.tick(event.getServer());
            ScriptLoader.tick(event.getServer());
            com.scriptcraft.script.runtime.ScriptAttributes.tickServer(event.getServer());
            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.tickServer(event.getServer());
            for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
                InputPolicy.refresh(player);
                if (InputPolicy.blocked(player, "$sprint") && player.isSprinting()) player.setSprinting(false);
                if (InputPolicy.blocked(player, "$sneak") && player.isShiftKeyDown()) player.setShiftKeyDown(false);
            }
            try { HudManager.tickLiveExpressions(event.getServer()); } catch (Throwable t) { com.scriptcraft.ScriptCraft.LOGGER.error("[ScriptCraft] HudManager.tickLiveExpressions error", t); }
            try { com.scriptcraft.screen.ScreenManager.tickLiveExpressions(event.getServer()); } catch (Throwable t) { com.scriptcraft.ScriptCraft.LOGGER.error("[ScriptCraft] ScreenManager.tickLiveExpressions error", t); }
            try { com.scriptcraft.screen.ScreenManager.flushDirty(event.getServer()); } catch (Throwable t) { com.scriptcraft.ScriptCraft.LOGGER.error("[ScriptCraft] ScreenManager.flushDirty error", t); }
            try { com.scriptcraft.screen.WorldScreenManager.flushDirty(event.getServer()); } catch (Throwable t) { com.scriptcraft.ScriptCraft.LOGGER.error("[ScriptCraft] WorldScreenManager.flushDirty error", t); }
            try { HudManager.flushDirty(event.getServer()); } catch (Throwable t) { com.scriptcraft.ScriptCraft.LOGGER.error("[ScriptCraft] HudManager.flushDirty error", t); }
            InventoryWatch.tick(event.getServer());
            com.scriptcraft.script.ScriptProfiler.tick(event.getServer());
            com.scriptcraft.studio.ScriptHistory.tick();
            com.scriptcraft.script.runtime.LeashManager.tick(event.getServer());
            com.scriptcraft.world.BlockStorageManager.tick();
            HudManager.tickWaypoints();
            com.scriptcraft.script.runtime.VehicleManager.tickCleanup(event.getServer());
            com.scriptcraft.script.runtime.AnimationStateTracker.tick(event.getServer());
            com.scriptcraft.world.RegionManager.tick(event.getServer());
            com.scriptcraft.world.ChunkRelighter.tick(event.getServer());
            com.scriptcraft.world.MovingStructureManager.tick(event.getServer());
            com.scriptcraft.world.RemoteCameraManager.tick(event.getServer());
            com.scriptcraft.script.runtime.SpotlightManager.tick(event.getServer());
            com.scriptcraft.script.runtime.DecalManager.tick(event.getServer());
            com.scriptcraft.world.AiPatrolManager.tick(event.getServer());
            com.scriptcraft.screen.VanillaOverlayManager.tick(event.getServer());
            com.scriptcraft.hud.LookManager.tick(event.getServer());
        }
    }

    // ------------------------------------------------------------------ перевод слотов на настоящие id

    /** Чанк загружен: блоки временных слотов -> настоящие блоки (если define теперь зарегистрирован настоящим). */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk) {
            SlotMigration.onChunkLoad(level, chunk);
        }
    }

    /** Сущность появилась в мире: предметы на земле, в рамках, у стоек и мобов, в вагонетках. */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            SlotMigration.onEntityJoin(level, event.getEntity());
            if (event.getEntity() instanceof net.minecraft.world.entity.Mob mob) {
                com.scriptcraft.world.AiPatrolManager.restoreFromEntityNbt(mob);
            }
        }
    }

    // ------------------------------------------------------------------ события скриптов

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        Entity srcEnt = event.getSource().getEntity();
        if (event.getEntity() instanceof ServerPlayer player) {
            Map<String, String> ph = new HashMap<>();
            ph.put("victim", player.getGameProfile().getName());
            ph.put("victim_uuid", player.getStringUUID());
            ph.put("attacker", attackerName(srcEnt));
            if (srcEnt != null) {
                ph.put("attacker_uuid", srcEnt.getStringUUID());
            }
            ph.put("cause", event.getSource().getMsgId());
            run(ScriptEvent.DEATH, player, event, ph);
        }
        if (!event.isCanceled() && srcEnt instanceof ServerPlayer killer) {
            Entity victim = event.getEntity();
            String vName = victim instanceof Player p ? p.getGameProfile().getName() : entityId(victim);
            run(ScriptEvent.KILL, killer, event, Map.of(
                    "victim", vName,
                    "victim_uuid", victim.getStringUUID(),
                    "attacker", killer.getGameProfile().getName(),
                    "attacker_uuid", killer.getStringUUID(),
                    "cause", event.getSource().getMsgId()));
        }
        if (event.isCanceled() && event.getEntity().getHealth() <= 0)
            event.getEntity().setHealth(1.0F);
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (!event.getEntity().level().isClientSide) {
            com.scriptcraft.script.runtime.ScriptAttributes.copyOnClone(event.getOriginal(), event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MOVE_STATE.remove(player.getUUID());
            com.scriptcraft.script.runtime.EntityScaleManager.onRespawnOrClone(player);
            com.scriptcraft.script.runtime.ScriptAttributes.syncEntityAttributes(player);
            com.scriptcraft.world.RegionManager.onRespawn(player);
            com.scriptcraft.script.runtime.ColoredLightManager.onLogin(player);
            com.scriptcraft.script.runtime.SpotlightManager.onLogin(player);
            ScriptLoader.fireEvent(ScriptEvent.RESPAWN, player);
        }
    }

    @SubscribeEvent
    public static void onChat(ServerChatEvent event) {
        run(ScriptEvent.CHAT, event.getPlayer(), event, Map.of("message", event.getRawText()));
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player) {
            BlockPos bp = event.getPos();
            String dim = player.serverLevel().dimension().location().toString();
            if (!com.scriptcraft.world.RegionManager.isAllowed(player, dim, bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, "break")) {
                event.setCanceled(true);
                return;
            }
            run(ScriptEvent.BREAK, player, event, blockPlaceholders(event.getState(), event.getPos()));
        }
        if (!event.isCanceled() && event.getLevel() instanceof ServerLevel sLevel) {
            com.scriptcraft.world.BlockStorageManager.onBlockReplaced(sLevel, event.getPos(), true);
        }
    }

    @SubscribeEvent
    public static void onExplosionDetonate(net.minecraftforge.event.level.ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel sLevel) {
            String dim = sLevel.dimension().location().toString();
            event.getAffectedBlocks().removeIf(pos ->
                    !com.scriptcraft.world.RegionManager.isAllowed(null, dim, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, "explosions"));
            event.getAffectedEntities().removeIf(ent ->
                    !com.scriptcraft.world.RegionManager.isAllowed(null, dim, ent.getX(), ent.getY(), ent.getZ(), "explosions"));
            for (BlockPos pos : event.getAffectedBlocks()) {
                com.scriptcraft.world.BlockStorageManager.onBlockReplaced(sLevel, pos, true);
            }
        }
    }

    @SubscribeEvent
    public static void onMobFinalizeSpawn(net.minecraftforge.event.entity.living.MobSpawnEvent.FinalizeSpawn event) {
        if (event.getLevel() instanceof ServerLevel sLevel) {
            String dim = sLevel.dimension().location().toString();
            if (!com.scriptcraft.world.RegionManager.isAllowed(null, dim, event.getX(), event.getY(), event.getZ(), "mob_spawn")) {
                event.setSpawnCancelled(true);
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onEntityMount(net.minecraftforge.event.entity.EntityMountEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntityMounting() instanceof ServerPlayer player) {
            Entity veh = event.getEntityBeingMounted();
            String vehId = com.scriptcraft.script.runtime.VehicleManager.logicalVehicleId(veh);
            Map<String, String> ph = new HashMap<>();
            ph.put("vehicle", vehId);
            if (veh != null) {
                ph.put("vehicle_uuid", veh.getStringUUID());
            }
            ScriptEvent ev = event.isMounting() ? ScriptEvent.MOUNT : ScriptEvent.DISMOUNT;
            run(ev, player, event, ph);
            if (!event.isCanceled() && event.isDismounting()
                    && veh != null && !veh.isRemoved()
                    && veh.getTags().contains(com.scriptcraft.script.runtime.VehicleManager.SEAT_TAG)
                    && veh.getPassengers().size() <= 1) {
                // НЕ вызываем veh.discard() прямо внутри EntityMountEvent: discard() вызывает ejectPassengers() ->
                // stopRiding() -> EntityMountEvent -> StackOverflowError! Удаляем отложенно на ближайшем тике.
                com.scriptcraft.script.runtime.VehicleManager.scheduleSeatDiscard(veh);
            }
        }
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            BlockPos bp = event.getPos();
            String dim = player.serverLevel().dimension().location().toString();
            if (!com.scriptcraft.world.RegionManager.isAllowed(player, dim, bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5, "place")) {
                event.setCanceled(true);
                return;
            }
            run(ScriptEvent.PLACE, player, event, blockPlaceholders(event.getPlacedBlock(), event.getPos()));
        }
    }

    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        BlockPos pos = event.getPos();
        BlockState state = event.getLevel().getBlockState(pos);
        // Для многоблочных 3D Geo-моделей проксируем клик по коллайдеру на родительский блок
        if (state.getBlock() instanceof com.scriptcraft.registry.ScriptGeoColliderBlock
                && event.getLevel().getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptGeoColliderEntity gce
                && gce.parentPos() != null) {
            pos = gce.parentPos();
            state = event.getLevel().getBlockState(pos);
        }
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player) {
            String rDim = player.serverLevel().dimension().location().toString();
            if (!com.scriptcraft.world.RegionManager.isAllowed(player, rDim, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, "interact")) {
                event.setCanceled(true);
                return;
            }
            if (player.getServer() != null) {
                LAST_RIGHT_CLICK_TICK.put(player.getUUID(), player.getServer().getTickCount());
            }
            Map<String, String> ph = new HashMap<>(blockPlaceholders(state, pos));
            ph.put("item", itemId(player.getMainHandItem()));
            ph.put("world", player.serverLevel().dimension().location().toString());
            if (event.getFace() != null) {
                ph.put("face", event.getFace().getName());
            }
            run(ScriptEvent.RIGHT_CLICK, player, event, ph);
            if (event.isCanceled()) {
                return;
            }
        }
        Player clicker = event.getEntity();
        if (clicker != null && clicker.isShiftKeyDown()
                && event.getHand() == InteractionHand.MAIN_HAND && clicker.getMainHandItem().isEmpty()
                && state.getBlock() instanceof com.scriptcraft.registry.ScriptBlock sb) {
            var def = sb.definition();
            if (def != null && def.dynamic()
                    && com.scriptcraft.registry.ScriptBlock.canPlayerUseDynamic(clicker, def.dynamicClick())
                    && event.getLevel().getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptBlockEntity sbe
                    && sbe.hasMimic()) {
                event.setUseBlock(Event.Result.ALLOW);
                event.setUseItem(Event.Result.DENY);
            }
        }
    }

    /** ПКМ предметом в воздухе (или по блоку, если RightClickBlock не сработал в этот тик). */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.getServer() != null) {
            int tick = player.getServer().getTickCount();
            Integer prev = LAST_RIGHT_CLICK_TICK.put(player.getUUID(), tick);
            if (prev != null && prev == tick) {
                return;
            }
        }
        BlockPos pos = player.blockPosition();
        Map<String, String> ph = new HashMap<>();
        ph.put("block", "minecraft:air");
        ph.put("item", itemId(event.getItemStack()));
        ph.put("x", Integer.toString(pos.getX()));
        ph.put("y", Integer.toString(pos.getY()));
        ph.put("z", Integer.toString(pos.getZ()));
        ph.put("world", player.serverLevel().dimension().location().toString());
        run(ScriptEvent.RIGHT_CLICK, player, event, ph);
    }

    /** Клиентский пакет ПКМ пустой рукой по воздуху (в Forge RightClickEmpty не доходит до сервера). */
    public static void handleClientRightClick(ServerPlayer player, String payload) {
        if (player == null || player.isSpectator() || player.getServer() == null) {
            return;
        }
        int tick = player.getServer().getTickCount();
        Integer prev = LAST_RIGHT_CLICK_TICK.put(player.getUUID(), tick);
        if (prev != null && prev == tick) {
            return;
        }
        BlockPos pos = player.blockPosition();
        Map<String, String> ph = new HashMap<>();
        ph.put("block", "minecraft:air");
        ph.put("item", itemId(player.getMainHandItem()));
        ph.put("x", Integer.toString(pos.getX()));
        ph.put("y", Integer.toString(pos.getY()));
        ph.put("z", Integer.toString(pos.getZ()));
        ph.put("world", player.serverLevel().dimension().location().toString());
        ScriptLoader.fireEvent(ScriptEvent.RIGHT_CLICK, player, ph);
    }

    /** ПКМ по сущностям с кастомным interactAt (ArmorStand, жители, модовые сущности). */
    @SubscribeEvent
    public static void onRightClickEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        fireEntityRightClick(event.getEntity(), event.getHand(), event.getTarget(), event);
    }

    @SubscribeEvent
    public static void onRightClickEntity(PlayerInteractEvent.EntityInteract event) {
        fireEntityRightClick(event.getEntity(), event.getHand(), event.getTarget(), event);
    }

    private static void fireEntityRightClick(Player rawPlayer, InteractionHand hand, Entity target, Event event) {
        if (hand != InteractionHand.MAIN_HAND || !(rawPlayer instanceof ServerPlayer player) || target == null) {
            return;
        }
        if (player.getServer() != null) {
            int tick = player.getServer().getTickCount();
            Integer prev = LAST_RIGHT_CLICK_TICK.put(player.getUUID(), tick);
            if (prev != null && prev == tick) {
                return;
            }
        }
        Map<String, String> ph = new HashMap<>();
        ph.put("clicked_entity", entityId(target));
        ph.put("clicked_entity_uuid", target.getStringUUID());
        ph.put("clicked_entity_name", target.getName().getString());
        ph.put("item", itemId(player.getMainHandItem()));
        ph.put("world", player.serverLevel().dimension().location().toString());
        if (target instanceof Player targetPlayer) {
            ph.put("clicked_player", targetPlayer.getGameProfile().getName());
        }
        BlockPos pos = target.blockPosition();
        ph.put("x", Integer.toString(pos.getX()));
        ph.put("y", Integer.toString(pos.getY()));
        ph.put("z", Integer.toString(pos.getZ()));
        run(ScriptEvent.RIGHT_CLICK, player, event, ph);
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Entity target = event.getTarget();
            if (target instanceof ServerPlayer) {
                String dim = player.serverLevel().dimension().location().toString();
                if (!com.scriptcraft.world.RegionManager.isAllowed(player, dim, target.getX(), target.getY(), target.getZ(), "pvp")
                        || !com.scriptcraft.world.RegionManager.isAllowed(player, dim, player.getX(), player.getY(), player.getZ(), "pvp")) {
                    event.setCanceled(true);
                    return;
                }
            }
            String vName = target instanceof Player p ? p.getGameProfile().getName() : entityId(target);
            run(ScriptEvent.ATTACK, player, event, Map.of(
                    "victim", vName,
                    "victim_uuid", target.getStringUUID(),
                    "attacker", player.getGameProfile().getName(),
                    "attacker_uuid", player.getStringUUID()));
        }
    }

    @SubscribeEvent
    public static void onShoot(ArrowLooseEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            run(ScriptEvent.SHOOT, player, event, Map.of(
                    "projectile", "minecraft:arrow",
                    "shooter", player.getGameProfile().getName(),
                    "shooter_uuid", player.getStringUUID()));
        }
    }

    @SubscribeEvent
    public static void onProjectileHit(ProjectileImpactEvent event) {
        if (!(event.getProjectile().getOwner() instanceof ServerPlayer shooter)) {
            return;
        }
        Map<String, String> ph = new HashMap<>();
        ph.put("projectile", entityId(event.getProjectile()));
        ph.put("shooter", shooter.getGameProfile().getName());
        ph.put("shooter_uuid", shooter.getStringUUID());
        HitResult hit = event.getRayTraceResult();
        if (hit instanceof EntityHitResult ehr) {
            Entity v = ehr.getEntity();
            ph.put("victim", v instanceof Player p ? p.getGameProfile().getName() : entityId(v));
            ph.put("victim_uuid", v.getStringUUID());
            BlockPos pos = v.blockPosition();
            ph.put("x", Integer.toString(pos.getX()));
            ph.put("y", Integer.toString(pos.getY()));
            ph.put("z", Integer.toString(pos.getZ()));
        } else if (hit instanceof BlockHitResult bhr) {
            BlockPos pos = bhr.getBlockPos();
            BlockState st = event.getProjectile().level().getBlockState(pos);
            ph.putAll(blockPlaceholders(st, pos));
        }
        run(ScriptEvent.PROJECTILE_HIT, shooter, event, ph);
    }

    public static boolean cancelConsumption(ServerPlayer player, net.minecraft.world.item.ItemStack stack) {
        if (ScriptLoader.getProgram().eventHandlers(ScriptEvent.CONSUME).isEmpty()) return false;
        var ctx = ScriptLoader.fireEvent(ScriptEvent.CONSUME, player, Map.of("item", itemId(stack)));
        return ctx != null && ctx.isCancelled();
    }

    @SubscribeEvent
    public static void onUseItemStart(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            run(ScriptEvent.ITEM_USE_START, player, event, Map.of(
                    "item", itemId(event.getItem()),
                    "max_duration", Integer.toString(event.getDuration()),
                    "use_ticks", "0"));
        }
    }

    @SubscribeEvent
    public static void onUseItemTick(LivingEntityUseItemEvent.Tick event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (ScriptLoader.getProgram().eventHandlers(ScriptEvent.ITEM_USE_TICK).isEmpty()) {
            return;
        }
        int used = Math.max(0, event.getItem().getUseDuration() - event.getDuration());
        run(ScriptEvent.ITEM_USE_TICK, player, event, Map.of(
                "item", itemId(event.getItem()),
                "use_ticks", Integer.toString(used),
                "remaining_ticks", Integer.toString(event.getDuration())));
    }

    @SubscribeEvent
    public static void onUseItemStop(LivingEntityUseItemEvent.Stop event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            int used = Math.max(0, event.getItem().getUseDuration() - event.getDuration());
            run(ScriptEvent.ITEM_USE_STOP, player, event, Map.of(
                    "item", itemId(event.getItem()),
                    "use_ticks", Integer.toString(used),
                    "remaining_ticks", Integer.toString(event.getDuration())));
        }
    }

    // For scripts without a cancellation branch preserve the Forge post-event and its item count.
    public static boolean needsBefore(ScriptEvent event) {
        for (var h : ScriptLoader.getProgram().eventHandlers(event))
            if (InputSync.containsCancel(h.actions())) return true;
        return false;
    }

    public static boolean cancelItemAction(ScriptEvent event, ServerPlayer player, ItemStack stack) {
        if (!needsBefore(event)) return false;
        var ctx = ScriptLoader.fireEvent(event, player, Map.of(
                "item", itemId(stack), "amount", Integer.toString(stack.getCount())));
        return ctx != null && ctx.isCancelled();
    }

    @SubscribeEvent
    public static void onCraft(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !needsBefore(ScriptEvent.CRAFT)) {
            ItemStack stack = event.getCrafting();
            ScriptLoader.fireEvent(ScriptEvent.CRAFT, player, Map.of(
                    "item", itemId(stack),
                    "amount", Integer.toString(stack.getCount())));
        }
    }

    @SubscribeEvent
    public static void onFish(ItemFishedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            String item = event.getDrops().isEmpty() ? "minecraft:air" : itemId(event.getDrops().get(0));
            run(ScriptEvent.FISH, player, event, Map.of("item", item));
        }
    }

    private static final Map<UUID, Integer> LAST_JUMP_TICK = new java.util.concurrent.ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onJump(LivingEvent.LivingJumpEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            handleJump(player);
        }
    }

    private static void handleJump(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        int tick = player.getServer().getTickCount();
        Integer prev = LAST_JUMP_TICK.put(player.getUUID(), tick);
        if (prev != null && prev == tick) {
            return;
        }
        ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.JUMP, player);
        if (ctx != null && ctx.isCancelled()) {
            net.minecraft.world.phys.Vec3 v = player.getDeltaMovement();
            player.setDeltaMovement(v.x, Math.min(0.0, v.y), v.z);
            player.hurtMarked = true;
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
        }
    }

    @SubscribeEvent
    public static void onItemBreak(PlayerDestroyItemEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !needsBefore(ScriptEvent.ITEM_BREAK)) {
            ScriptLoader.fireEvent(ScriptEvent.ITEM_BREAK, player, Map.of("item", itemId(event.getOriginal())));
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        UUID id = player.getUUID();
        if (InputPolicy.blocked(player, "$sprint") && player.isSprinting()) player.setSprinting(false);
        if (InputPolicy.blocked(player, "$sneak") && player.isShiftKeyDown()) player.setShiftKeyDown(false);
        boolean sneaking = player.isShiftKeyDown();
        Boolean prevSneak = SNEAK_STATE.put(id, sneaking);
        if (prevSneak != null && prevSneak != sneaking) {
            ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.SNEAK, player, Map.of("sneaking", Boolean.toString(sneaking)));
            if (sneaking && ctx != null && ctx.isCancelled()) {
                player.setShiftKeyDown(false);
                player.setPose(net.minecraft.world.entity.Pose.STANDING);
                SNEAK_STATE.put(id, prevSneak);
            }
        }
        boolean sprinting = player.isSprinting();
        Boolean prevSprint = SPRINT_STATE.put(id, sprinting);
        if (prevSprint != null && prevSprint != sprinting) {
            ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.SPRINT, player, Map.of("sprinting", Boolean.toString(sprinting)));
            if (sprinting && ctx != null && ctx.isCancelled()) {
                player.setSprinting(false);
                InputPolicy.stopSprint(player);
                SPRINT_STATE.put(id, prevSprint);
            }
        }

        // Отслеживание обычной ходьбы (walk) и движения (moving) с защитой от сетевого джиттера (2 тика)
        ResourceLocation walkDim = player.serverLevel().dimension().location();
        double wx = player.getX();
        double wy = player.getY();
        double wz = player.getZ();
        WalkTrack prevWalkTrack = WALK_TRACK.get(id);
        boolean movingNow;
        boolean walkingNow;
        if (prevWalkTrack == null || !prevWalkTrack.dim().equals(walkDim)) {
            WALK_TRACK.put(id, new WalkTrack(walkDim, wx, wy, wz, 10));
            movingNow = false;
            walkingNow = false;
        } else {
            double wdx = wx - prevWalkTrack.x();
            double wdy = wy - prevWalkTrack.y();
            double wdz = wz - prevWalkTrack.z();
            boolean horizStep = (wdx * wdx + wdz * wdz) > 0.0004;
            int nextIdle = horizStep ? 0 : Math.min(10, prevWalkTrack.idleTicks() + 1);
            WALK_TRACK.put(id, new WalkTrack(walkDim, wx, wy, wz, nextIdle));
            movingNow = (nextIdle < 2) || Math.abs(wdy) > 0.05;
            walkingNow = (nextIdle < 2)
                    && !player.isSprinting()
                    && !player.getAbilities().flying
                    && !player.isFallFlying()
                    && !player.isSwimming()
                    && !player.isPassenger();
        }
        MOVING_STATE.put(id, movingNow);
        Boolean prevWalk = WALK_STATE.put(id, walkingNow);
        if (prevWalk != null && prevWalk != walkingNow) {
            ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.WALK, player, Map.of(
                    "walking", Boolean.toString(walkingNow),
                    "moving", Boolean.toString(movingNow)));
            if (walkingNow && ctx != null && ctx.isCancelled() && prevWalkTrack != null) {
                player.connection.teleport(prevWalkTrack.x(), prevWalkTrack.y(), prevWalkTrack.z(), player.getYRot(), player.getXRot());
                WALK_TRACK.put(id, new WalkTrack(walkDim, prevWalkTrack.x(), prevWalkTrack.y(), prevWalkTrack.z(), 10));
                WALK_STATE.put(id, false);
                MOVING_STATE.put(id, false);
            }
        }

        // on move / on turning around / on move or turning around
        var program = ScriptLoader.getProgram();
        boolean hasMove = !program.eventHandlers(ScriptEvent.MOVE).isEmpty();
        boolean hasTurn = !program.eventHandlers(ScriptEvent.TURN_AROUND).isEmpty();
        boolean hasMoveOrTurn = !program.eventHandlers(ScriptEvent.MOVE_OR_TURN).isEmpty();
        if (hasMove || hasTurn || hasMoveOrTurn) {
            ResourceLocation dim = player.serverLevel().dimension().location();
            double x = player.getX();
            double y = player.getY();
            double z = player.getZ();
            float yaw = player.getYRot();
            float pitch = player.getXRot();
            MoveState prev = MOVE_STATE.get(id);
            if (prev == null || !prev.dim().equals(dim)) {
                MOVE_STATE.put(id, new MoveState(dim, x, y, z, yaw, pitch));
            } else {
                double dx = x - prev.x();
                double dy = y - prev.y();
                double dz = z - prev.z();
                double distSq = dx * dx + dy * dy + dz * dz;
                boolean moved = distSq > 1.0e-6;
                boolean turned = Math.abs(yaw - prev.yaw()) > 0.05f || Math.abs(pitch - prev.pitch()) > 0.05f;
                if (moved || turned) {
                    Map<String, String> ph = new HashMap<>();
                    ph.put("x", Expression.toText(x));
                    ph.put("y", Expression.toText(y));
                    ph.put("z", Expression.toText(z));
                    ph.put("from_x", Expression.toText(prev.x()));
                    ph.put("from_y", Expression.toText(prev.y()));
                    ph.put("from_z", Expression.toText(prev.z()));
                    ph.put("yaw", Expression.toText((double) yaw));
                    ph.put("pitch", Expression.toText((double) pitch));
                    ph.put("from_yaw", Expression.toText((double) prev.yaw()));
                    ph.put("from_pitch", Expression.toText((double) prev.pitch()));
                    ph.put("distance", Expression.toText(Math.sqrt(distSq)));
                    ph.put("moved", Boolean.toString(moved));
                    ph.put("turned", Boolean.toString(turned));

                    boolean cancelPos = false;
                    boolean cancelRot = false;
                    if (moved && hasMove) {
                        ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.MOVE, player, ph);
                        if (ctx != null && ctx.isCancelled()) {
                            cancelPos = true;
                        }
                    }
                    if (turned && hasTurn) {
                        ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.TURN_AROUND, player, ph);
                        if (ctx != null && ctx.isCancelled()) {
                            cancelRot = true;
                        }
                    }
                    if (hasMoveOrTurn) {
                        ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.MOVE_OR_TURN, player, ph);
                        if (ctx != null && ctx.isCancelled()) {
                            if (moved) {
                                cancelPos = true;
                            }
                            if (turned) {
                                cancelRot = true;
                            }
                        }
                    }
                    if (cancelPos || cancelRot) {
                        double tx = cancelPos ? prev.x() : x;
                        double ty = cancelPos ? prev.y() : y;
                        double tz = cancelPos ? prev.z() : z;
                        float tyaw = cancelRot ? prev.yaw() : yaw;
                        float tpitch = cancelRot ? prev.pitch() : pitch;
                        player.connection.teleport(tx, ty, tz, tyaw, tpitch);
                        if (cancelPos) {
                            player.setDeltaMovement(0, 0, 0);
                            player.hurtMarked = true;
                            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
                        }
                        MOVE_STATE.put(id, new MoveState(dim, tx, ty, tz, tyaw, tpitch));
                    } else {
                        MOVE_STATE.put(id, new MoveState(dim, x, y, z, yaw, pitch));
                    }
                }
            }
        }
    }

    private static String entityId(Entity entity) {
        if (entity instanceof com.scriptcraft.entity.ScriptGeoEntity geo && !geo.getDefId().isEmpty()) {
            return geo.getDefId();
        }
        if (entity instanceof com.scriptcraft.entity.ScriptFakeNpcEntity npc && !npc.getNpcId().isEmpty()) {
            return npc.getNpcId();
        }
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        return id == null ? entity.getName().getString() : id.toString();
    }

    @SubscribeEvent
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.getServer() != null) {
            LAST_LEFT_CLICK_TICK.put(player.getUUID(), player.getServer().getTickCount());
        }
        BlockState state = event.getLevel().getBlockState(event.getPos());
        run(ScriptEvent.LEFT_CLICK, player, event, blockPlaceholders(state, event.getPos()));
    }

    /** Клиентский пакет ЛКМ: срабатывает в Приключении (Adventure) по блокам и в любом режиме при клике по воздуху. */
    public static void handleClientLeftClick(ServerPlayer player, String payload) {
        if (player == null || player.isSpectator() || player.getServer() == null) {
            return;
        }
        int tick = player.getServer().getTickCount();
        Integer prev = LAST_LEFT_CLICK_TICK.put(player.getUUID(), tick);
        if (prev != null && prev == tick) {
            return;
        }
        if (payload != null && !"air".equals(payload)) {
            String[] parts = payload.split(",");
            if (parts.length == 3) {
                try {
                    int x = Integer.parseInt(parts[0].strip());
                    int y = Integer.parseInt(parts[1].strip());
                    int z = Integer.parseInt(parts[2].strip());
                    BlockPos pos = new BlockPos(x, y, z);
                    if (player.getEyePosition().distanceToSqr(x + 0.5D, y + 0.5D, z + 0.5D) <= 64.0D) {
                        BlockState state = player.level().getBlockState(pos);
                        ScriptLoader.fireEvent(ScriptEvent.LEFT_CLICK, player, blockPlaceholders(state, pos));
                    }
                    return;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        BlockPos airPos = player.blockPosition();
        ScriptLoader.fireEvent(ScriptEvent.LEFT_CLICK, player, Map.of(
                "block", "minecraft:air",
                "x", Integer.toString(airPos.getX()),
                "y", Integer.toString(airPos.getY()),
                "z", Integer.toString(airPos.getZ())));
    }

    @SubscribeEvent
    public static void onDrop(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player) {
            String dim = player.serverLevel().dimension().location().toString();
            if (!com.scriptcraft.world.RegionManager.isAllowed(player, dim, player.getX(), player.getY(), player.getZ(), "item_drop")) {
                event.setCanceled(true);
                player.getInventory().add(event.getEntity().getItem().copy());
                return;
            }
            run(ScriptEvent.DROP, player, event, Map.of("item", itemId(event.getEntity().getItem())));
            // Forge has already removed the stack. Creative tosses can originate in the catalogue.
            if (event.isCanceled() && !player.isCreative()) {
                ItemStack remaining = event.getEntity().getItem().copy();
                player.getInventory().add(remaining);
                if (!remaining.isEmpty()) {
                    // A handler may have filled the free slot. Never destroy the remainder.
                    event.getEntity().setItem(remaining);
                    event.setCanceled(false);
                }
                player.containerMenu.broadcastChanges();
            }
        }
    }

    @SubscribeEvent
    public static void onPickup(EntityItemPickupEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            String dim = player.serverLevel().dimension().location().toString();
            if (!com.scriptcraft.world.RegionManager.isAllowed(player, dim, player.getX(), player.getY(), player.getZ(), "item_pickup")) {
                event.setCanceled(true);
                return;
            }
            run(ScriptEvent.PICKUP, player, event, Map.of("item", itemId(event.getItem().getItem())));
        }
    }

    @SubscribeEvent
    public static void onDamage(LivingHurtEvent event) {
        Entity victim = event.getEntity();
        if (victim == null || victim.level().isClientSide()) {
            return;
        }
        // WorldGuard-флаги регионов: pvp, damage, fall_damage
        String rDim = victim.level().dimension().location().toString();
        Entity dmgAttacker = event.getSource().getEntity();
        if (victim instanceof ServerPlayer vp) {
            if (dmgAttacker instanceof ServerPlayer ap
                    && (!com.scriptcraft.world.RegionManager.isAllowed(ap, rDim, vp.getX(), vp.getY(), vp.getZ(), "pvp")
                    || !com.scriptcraft.world.RegionManager.isAllowed(ap, rDim, ap.getX(), ap.getY(), ap.getZ(), "pvp"))) {
                event.setCanceled(true);
                return;
            }
            if (!com.scriptcraft.world.RegionManager.isAllowed(null, rDim, vp.getX(), vp.getY(), vp.getZ(), "damage")) {
                event.setCanceled(true);
                return;
            }
            if (event.getSource().is(net.minecraft.world.damagesource.DamageTypes.FALL)
                    && !com.scriptcraft.world.RegionManager.isAllowed(null, rDim, vp.getX(), vp.getY(), vp.getZ(), "fall_damage")) {
                event.setCanceled(true);
                return;
            }
        }
        var server = victim.getServer();
        if (server == null || ScriptLoader.getProgram().eventHandlers(ScriptEvent.DAMAGE).isEmpty()) {
            return;
        }
        Entity srcEnt = event.getSource().getEntity();
        Entity directEnt = event.getSource().getDirectEntity();
        ServerPlayer ctxPlayer = victim instanceof ServerPlayer vp
                ? vp
                : (srcEnt instanceof ServerPlayer ap ? ap : null);

        Map<String, String> ph = new HashMap<>();
        ph.put("damage", Expression.toText((double) event.getAmount()));
        ph.put("victim", victim instanceof Player p ? p.getGameProfile().getName() : entityId(victim));
        ph.put("victim_name", victim.getName().getString());
        ph.put("victim_type", victim instanceof Player ? "minecraft:player" : entityId(victim));
        ph.put("victim_uuid", victim.getStringUUID());
        if (srcEnt != null) {
            ph.put("attacker", srcEnt instanceof Player p ? p.getGameProfile().getName() : entityId(srcEnt));
            ph.put("attacker_name", srcEnt.getName().getString());
            ph.put("attacker_type", srcEnt instanceof Player ? "minecraft:player" : entityId(srcEnt));
            ph.put("attacker_uuid", srcEnt.getStringUUID());
        } else {
            ph.put("attacker", "<none>");
            ph.put("attacker_name", "<none>");
            ph.put("attacker_type", "<none>");
        }
        if (directEnt != null && directEnt != srcEnt) {
            ph.put("projectile", entityId(directEnt));
        }
        ph.put("cause", event.getSource().getMsgId());
        ph.put("x", Integer.toString(victim.getBlockX()));
        ph.put("y", Integer.toString(victim.getBlockY()));
        ph.put("z", Integer.toString(victim.getBlockZ()));
        ph.put("world", victim.level().dimension().location().toString());

        ExecutionContext ctx = ScriptLoader.fireEvent(ScriptEvent.DAMAGE, server, ctxPlayer, ph);
        if (ctx != null) {
            if (ctx.isCancelled() && event.isCancelable()) {
                event.setCanceled(true);
            } else if (ctx.modifiedDamage() != null) {
                event.setAmount(ctx.modifiedDamage());
            }
        }
    }

    @SubscribeEvent
    public static void beforeWorldChange(net.minecraftforge.event.entity.EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().dimension().equals(event.getDimension())) {
            run(ScriptEvent.WORLD_CHANGE, player, event, Map.of(
                    "from", player.level().dimension().location().toString(),
                    "world", event.getDimension().location().toString()));
        }
    }

    @SubscribeEvent
    public static void onWorldChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        MOVE_STATE.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            run(ScriptEvent.GAMEMODE_CHANGE, player, event, Map.of(
                    "from", event.getCurrentGameMode().getName(),
                    "gamemode", event.getNewGameMode().getName()));
        }
    }

    @SubscribeEvent
    public static void onNameFormat(PlayerEvent.NameFormat event) {
        var custom = com.scriptcraft.script.runtime.Effects.customDisplayName(event.getEntity().getUUID());
        if (custom != null) {
            event.setDisplayname(custom);
        }
    }

    @SubscribeEvent
    public static void onTabListNameFormat(PlayerEvent.TabListNameFormat event) {
        var custom = com.scriptcraft.script.runtime.Effects.customTabListName(event.getEntity().getUUID());
        if (custom != null) {
            event.setDisplayName(custom);
        }
    }

    private static void run(ScriptEvent type, ServerPlayer player, Event event, Map<String, String> placeholders) {
        ExecutionContext ctx = ScriptLoader.fireEvent(type, player, placeholders);
        if (ctx != null && ctx.isCancelled() && event.isCancelable()) {
            event.setCanceled(true);
        }
    }

    private static Map<String, String> blockPlaceholders(BlockState state, BlockPos pos) {
        return Map.of(
                "block", com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(state.getBlock()),
                "x", Integer.toString(pos.getX()),
                "y", Integer.toString(pos.getY()),
                "z", Integer.toString(pos.getZ()));
    }

    private static String itemId(ItemStack stack) {
        if (stack.isEmpty()) {
            return "minecraft:air";
        }
        return com.scriptcraft.registry.Bindings.Snapshot.logicalItemId(stack.getItem());
    }

    private static String attackerName(Entity entity) {
        if (entity == null) {
            return "<none>";
        }
        if (entity instanceof Player player) {
            return player.getGameProfile().getName();
        }
        return entity.getName().getString();
    }
}
