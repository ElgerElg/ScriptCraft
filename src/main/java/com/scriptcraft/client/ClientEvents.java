package com.scriptcraft.client;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.network.InputPacket;
import com.scriptcraft.network.LogRequestPacket;
import com.scriptcraft.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.lwjgl.glfw.GLFW;

/** Клиентские события на шине Forge (класс загружается только на клиенте). */
@Mod.EventBusSubscriber(modid = ScriptCraft.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientEvents {
    private ClientEvents() {
    }

    @Mod.EventBusSubscriber(modid = ScriptCraft.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModBusEvents {
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            ClientMovingStructures.init();
            if (ModList.get().isLoaded("playeranimator")) {
                event.enqueueWork(PlayerAnimBridge::register);
            }
        }
    }

    private static int steerCoastTicks = 0;
    private static boolean tabListDown = false;
    private static final java.util.Map<Integer, Float> SEAT_SMOOTH_YAW = new java.util.HashMap<>();

    /**
     * Устраняет резкое дёргание тела сидящего игрока на ArmorStand-сиденье ScriptCraft:
     * плавно интерполирует yBodyRot сиденья и игрока за поворотом головы с мягкой мёртвой зоной.
     */
    private static void smoothSeatedPlayers(Minecraft mc) {
        if (mc == null || mc.level == null) {
            SEAT_SMOOTH_YAW.clear();
            return;
        }
        java.util.Set<Integer> seen = null;
        for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
            net.minecraft.world.entity.Entity veh = p.getVehicle();
            if (!(veh instanceof net.minecraft.world.entity.decoration.ArmorStand seat)) {
                continue;
            }
            net.minecraft.network.chat.Component cn = seat.getCustomName();
            if (cn == null) {
                continue;
            }
            String sName = cn.getString();
            boolean freeSeat = com.scriptcraft.script.runtime.VehicleManager.SEAT_NAME_FREE.equals(sName);
            boolean lockedSeat = com.scriptcraft.script.runtime.VehicleManager.SEAT_NAME_LOCKED.equals(sName);
            if (!freeSeat && !lockedSeat) {
                continue;
            }
            if (seen == null) seen = new java.util.HashSet<>();
            seen.add(p.getId());

            if (lockedSeat) {
                float fixedYaw = net.minecraft.util.Mth.wrapDegrees(seat.getYRot());
                seat.yRotO = fixedYaw;
                seat.yBodyRotO = fixedYaw;
                seat.yBodyRot = fixedYaw;
                p.yBodyRotO = fixedYaw;
                p.yBodyRot = fixedYaw;
                SEAT_SMOOTH_YAW.put(p.getId(), fixedYaw);
            } else {
                float headYaw = net.minecraft.util.Mth.wrapDegrees(p.getYHeadRot());
                Float prevObj = SEAT_SMOOTH_YAW.get(p.getId());
                float prevSmooth = prevObj != null ? prevObj : net.minecraft.util.Mth.wrapDegrees(seat.getYRot());
                float diff = net.minecraft.util.Mth.wrapDegrees(headYaw - prevSmooth);
                float target;
                if (Math.abs(diff) > 22.0f) {
                    target = net.minecraft.util.Mth.wrapDegrees(headYaw - Math.signum(diff) * 22.0f);
                } else {
                    target = net.minecraft.util.Mth.rotLerp(0.06f, prevSmooth, headYaw);
                }
                float nextSmooth = net.minecraft.util.Mth.rotLerp(0.22f, prevSmooth, target);
                SEAT_SMOOTH_YAW.put(p.getId(), nextSmooth);
                seat.yRotO = prevSmooth;
                seat.setYRot(nextSmooth);
                seat.yBodyRotO = prevSmooth;
                seat.yBodyRot = nextSmooth;
                p.yBodyRotO = prevSmooth;
                p.yBodyRot = nextSmooth;
            }
        }
        if (seen == null) {
            SEAT_SMOOTH_YAW.clear();
        } else {
            java.util.Set<Integer> keep = seen;
            SEAT_SMOOTH_YAW.keySet().removeIf(id -> !keep.contains(id));
        }
    }

    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.START) {
            ClientMovingStructures.tickClientStart(Minecraft.getInstance());
            return;
        }
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END) {
            Minecraft mc = Minecraft.getInstance();
            ClientInput.tickHeld(mc);
            ClientKeybinds.clientTick(mc);
            ClientResources.clientTick(mc);
            ClientMovingStructures.tickClientEnd(mc);
            ClientColoredLights.clientTick(mc);
            ClientAtmosphere.clientTick(mc);
            ClientLookTracker.tick(mc);
            ClientBodyRotationTracker.tick(mc);
            if (ModList.get().isLoaded("playeranimator")) {
                PlayerAnimBridge.tickClientHitboxWatchdog(mc);
            }
            smoothSeatedPlayers(mc);
            if (mc.player != null) {
                boolean nowTab = mc.screen == null && mc.options.keyPlayerList.isDown();
                if (nowTab && !tabListDown) {
                    tabListDown = true;
                    if (ClientInput.watchesMenu("tab")) {
                        ModNetwork.sendToServer(new InputPacket(InputPacket.OPEN, "tab"));
                    }
                } else if (!nowTab && tabListDown) {
                    tabListDown = false;
                    if (ClientInput.watchesMenu(com.scriptcraft.script.InputSync.TAB_CLOSE_TOKEN)) {
                        ModNetwork.sendToServer(new InputPacket(InputPacket.CLOSE, "tab"));
                    }
                }
            } else {
                tabListDown = false;
            }
            if (mc.player != null && mc.screen == null && mc.player.getVehicle() != null) {
                net.minecraft.world.entity.Entity veh = mc.player.getVehicle();
                float fwd = mc.player.input != null ? mc.player.input.forwardImpulse : mc.player.zza;
                float side = mc.player.input != null ? mc.player.input.leftImpulse : mc.player.xxa;
                boolean jump = mc.player.input != null && mc.player.input.jumping;
                boolean active = Math.abs(fwd) > 0.01f || Math.abs(side) > 0.01f || jump;
                double dx = veh.getX() - veh.xo;
                double dz = veh.getZ() - veh.zo;
                boolean moving = veh.getDeltaMovement().horizontalDistanceSqr() > 1.0e-5D || (dx * dx + dz * dz) > 1.0e-5D;
                if (active || moving) {
                    steerCoastTicks = 28;
                }
                if (active || moving || steerCoastTicks > 0) {
                    if (steerCoastTicks > 0 && !active) {
                        steerCoastTicks--;
                    }
                    ModNetwork.sendToServer(new com.scriptcraft.network.SteerPacket(fwd, side, jump));
                }
            } else {
                steerCoastTicks = 0;
            }
        }
    }

    @SubscribeEvent
    public static void onFogColor(net.minecraftforge.client.event.ViewportEvent.ComputeFogColor event) {
        ClientAtmosphere.applyFogColor(event);
    }

    @SubscribeEvent
    public static void onRenderFog(net.minecraftforge.client.event.ViewportEvent.RenderFog event) {
        ClientAtmosphere.applyFogDistance(event);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        boolean inPiP = ClientPiPCameraEngine.isRenderingPiP();
        if (event.getStage() == net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            ClientMovingStructures.renderWorld(event.getPoseStack(), event.getCamera().getPosition(), event.getPartialTick());
            ClientDecals.renderWorld(event.getPoseStack(), event.getCamera().getPosition());
            if (!inPiP) {
                ClientColoredLights.renderWorld(event.getPoseStack(), event.getCamera().getPosition());
                ClientSpotlights.renderWorld(event.getPoseStack(), event.getCamera().getPosition(), event.getPartialTick());
                ClientHud.renderWaypointBeams(event.getPoseStack(), event.getCamera().getPosition());
                ClientRegionCamera.renderWorldBoundaries(event.getPoseStack(), event.getCamera().getPosition());
            }
        }
        if (event.getStage() == net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            ClientParticleSystem.renderWorld(event.getPoseStack(), event.getCamera());
            if (!inPiP) {
                ClientHud.captureWorldMatrices(
                        event.getPoseStack().last().pose(),
                        event.getProjectionMatrix(),
                        event.getCamera().getPosition());
                ClientWorldScreens.renderWorld(
                        event.getPoseStack(),
                        event.getCamera().getPosition(),
                        event.getPartialTick());
            }
        }
    }

    /**
     * Визуальная подсветка разделённой грани хамелеона при удержании Alt (горизонталь) или Alt+Ctrl (вертикаль):
     * показывает разделительную линию и рамку выбранной половины прямо на грани блока до клика.
     */
    @SubscribeEvent
    public static void onBlockHighlight(net.minecraftforge.client.event.RenderHighlightEvent.Block event) {
        if (!Screen.hasAltDown()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()) return;
        net.minecraft.world.item.ItemStack held = mc.player.getMainHandItem();
        boolean holdingBlock = held.getItem() instanceof net.minecraft.world.item.BlockItem;
        boolean shiftEmpty = mc.player.isShiftKeyDown() && held.isEmpty();
        if (!holdingBlock && !shiftEmpty) return;

        net.minecraft.world.phys.BlockHitResult bhr = event.getTarget();
        net.minecraft.core.BlockPos pos = bhr.getBlockPos();
        net.minecraft.world.level.block.state.BlockState st = mc.level.getBlockState(pos);
        if (!(st.getBlock() instanceof com.scriptcraft.registry.ScriptBlock sb)) return;
        var def = sb.definition();
        if (def == null || !def.dynamic() || !def.dynamicFaces() || !def.dynamicSplit()) return;
        if (!com.scriptcraft.registry.ScriptBlock.canPlayerUseDynamic(mc.player, def.dynamicClick())) return;

        net.minecraft.core.Direction face = bhr.getDirection();
        int faceIdx = face.get3DDataValue();
        byte splitMode = Screen.hasControlDown()
                ? com.scriptcraft.registry.ScriptBlockEntity.SPLIT_V
                : com.scriptcraft.registry.ScriptBlockEntity.SPLIT_H;
        boolean locked = false;
        if (mc.level.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptBlockEntity sbe) {
            byte existing = sbe.faceSplit(faceIdx);
            if (existing != com.scriptcraft.registry.ScriptBlockEntity.SPLIT_NONE) {
                splitMode = existing;
            }
            net.minecraft.world.phys.Vec3 hl = bhr.getLocation();
            int half = com.scriptcraft.registry.ScriptBlockEntity.halfFromHit(face, splitMode,
                    hl.x - pos.getX(), hl.y - pos.getY(), hl.z - pos.getZ());
            if (holdingBlock && !def.dynamicReplace() && sbe.isHalfTextured(faceIdx, half)) {
                locked = true;
            }
        }
        net.minecraft.world.phys.Vec3 loc = bhr.getLocation();
        int half = com.scriptcraft.registry.ScriptBlockEntity.halfFromHit(face, splitMode,
                loc.x - pos.getX(), loc.y - pos.getY(), loc.z - pos.getZ());
        net.minecraft.core.Direction.Axis ax = com.scriptcraft.registry.ScriptBlockEntity.splitAxis(face, splitMode);

        float x0 = 0f, y0 = 0f, z0 = 0f, x1 = 1f, y1 = 1f, z1 = 1f;
        switch (face) {
            case DOWN -> { y0 = -0.004f; y1 = -0.004f; }
            case UP -> { y0 = 1.004f; y1 = 1.004f; }
            case NORTH -> { z0 = -0.004f; z1 = -0.004f; }
            case SOUTH -> { z0 = 1.004f; z1 = 1.004f; }
            case WEST -> { x0 = -0.004f; x1 = -0.004f; }
            case EAST -> { x0 = 1.004f; x1 = 1.004f; }
        }
        if (ax == net.minecraft.core.Direction.Axis.X) { if (half == 0) x1 = 0.5f; else x0 = 0.5f; }
        else if (ax == net.minecraft.core.Direction.Axis.Y) { if (half == 0) y1 = 0.5f; else y0 = 0.5f; }
        else { if (half == 0) z1 = 0.5f; else z0 = 0.5f; }

        net.minecraft.world.phys.Vec3 cam = event.getCamera().getPosition();
        com.mojang.blaze3d.vertex.PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);
        var vc = event.getMultiBufferSource().getBuffer(net.minecraft.client.renderer.RenderType.lines());
        float r = locked ? 0.95f : (shiftEmpty ? 0.96f : (splitMode == com.scriptcraft.registry.ScriptBlockEntity.SPLIT_V ? 0.98f : 0.22f));
        float g = locked ? 0.28f : (shiftEmpty ? 0.45f : (splitMode == com.scriptcraft.registry.ScriptBlockEntity.SPLIT_V ? 0.80f : 0.74f));
        float b = locked ? 0.28f : (shiftEmpty ? 0.22f : (splitMode == com.scriptcraft.registry.ScriptBlockEntity.SPLIT_V ? 0.16f : 0.97f));
        float a = 0.95f;
        net.minecraft.client.renderer.LevelRenderer.renderLineBox(ps, vc, x0, y0, z0, x1, y1, z1, r, g, b, a);
        ps.popPose();
    }

    @SubscribeEvent
    public static void onRenderNameTag(net.minecraftforge.client.event.RenderNameTagEvent event) {
        if (GuiEntityRenderer.shouldSuppressNametag(event.getEntity())
                || ClientEntityVisibility.isNametagHidden(event.getEntity())) {
            event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientMovingStructures.reset();
        ClientResources.onClientLoggingIn();
    }

    /** После смерти/респавна или смены измерения сбрасываем локальные кэши освещения и пересобираем видимые чанки. */
    @SubscribeEvent
    public static void onPlayerClone(ClientPlayerNetworkEvent.Clone event) {
        com.scriptcraft.registry.ScriptBlock.invalidateAllCaches();
        ClientColoredLights.onRespawn();
        ClientSpotlights.onRespawn();
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.execute(() -> {
                if (mc.levelRenderer != null) {
                    mc.levelRenderer.allChanged();
                }
            });
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientLoadScreenRenderer.resetJoinState();
        ClientResources.reset();
        ClientSkinManager.resetSession();
        ClientPiPCameraEngine.reset();
        ClientWorldScreens.reset();
        ClientColoredLights.reset();
        ClientSpotlights.reset();
        ClientDecals.reset();
        ClientVanillaOverlays.reset();
        ClientLookTracker.clear();
        ClientAtmosphere.reset();
        ClientMovingStructures.reset();
        ClientParticleSystem.reset();
        ClientEntityVisibility.reset();
        PlayerBoneScaleTracker.clearAll();
        com.scriptcraft.script.runtime.EntityScaleManager.resetClient();
        com.scriptcraft.script.runtime.PlayerAnimHitboxManager.resetClient();
        if (ModList.get().isLoaded("playeranimator")) {
            PlayerAnimBridge.onLoggingOut();
        }
        ClientHud.reset();
        ClientBindings.onLoggingOut();
        ClientToasts.clear();
        StudioSession.reset();
        ClientInput.reset();
        ClientKeybinds.onLoggingOut();
        ClientMenus.reset();
        tabListDown = false;
        SEAT_SMOOTH_YAW.clear();
        ClientLeash.reset();
        com.scriptcraft.client.geo.PlayerPropLayer.clearAll();
        com.scriptcraft.client.geo.ScriptGeoItemRenderer.clearAnims();
        com.scriptcraft.client.geo.GeoParticleHelper.clear();
        com.scriptcraft.registry.DynamicRegistryManager.cleanupClientSessionEntries();
    }

    /**
     * Ванильное меню ещё не открылось. Если в on open есть cancel event, экран не показывается.
     * Свой экран скрипта не трогаем: его открывают как раз после отмены инвентаря.
     * InputEvent.Key отменять нельзя — клавиша E сама по себе инвентарь не открывает, это делает экран.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen prev = event.getCurrentScreen();
        Screen screen = event.getNewScreen();
        String prevMenu = (prev != null && !(prev instanceof ScriptScreen) && !(prev instanceof StudioScreen))
                ? ClientMenus.name(prev) : null;
        String nextMenu = (screen != null && !(screen instanceof ScriptScreen) && !(screen instanceof StudioScreen))
                ? ClientMenus.name(screen) : null;
        if (prevMenu != null && !prevMenu.equals(nextMenu)) {
            ClientVanillaOverlays.onVanillaMenuClosed(prevMenu);
            if (Minecraft.getInstance().getConnection() != null) {
                ModNetwork.sendToServer(new InputPacket(InputPacket.CLOSE, prevMenu));
            }
        }
        if (screen instanceof ScriptScreen || nextMenu == null) {
            return;
        }
        if (ClientMenus.consumeBypass(nextMenu)) {
            if (Minecraft.getInstance().getConnection() != null) {
                ModNetwork.sendToServer(new InputPacket(InputPacket.OPEN, nextMenu));
            }
            return;
        }
        String parent = com.scriptcraft.script.runtime.MenuNames.parentCategory(nextMenu);
        if (ClientInput.cancels(nextMenu) || (parent != null && ClientInput.cancels(parent))) {
            event.setCanceled(true);
        }
        if (ClientInput.watchesMenu(nextMenu)) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.OPEN, nextMenu));
        } else if (parent != null && ClientInput.watchesMenu(parent)) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.OPEN, parent));
        } else if (!event.isCanceled() && Minecraft.getInstance().getConnection() != null) {
            // Сообщаем серверу об открытии ванильного экрана для живого обновления оверлеев поверх ванильных меню
            ModNetwork.sendToServer(new InputPacket(InputPacket.OPEN, nextMenu));
        }
    }

    @SubscribeEvent
    public static void onVanillaOverlayRenderPost(ScreenEvent.Render.Post event) {
        ClientVanillaOverlays.onScreenRenderPost(event);
    }

    @SubscribeEvent
    public static void onVanillaOverlayMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        ClientVanillaOverlays.onMousePressed(event);
    }

    @SubscribeEvent
    public static void onVanillaOverlayMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        ClientVanillaOverlays.onMouseReleased(event);
    }

    @SubscribeEvent
    public static void onVanillaOverlayMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        ClientVanillaOverlays.onMouseDragged(event);
    }

    @SubscribeEvent
    public static void onVanillaOverlayMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        ClientVanillaOverlays.onMouseScrolled(event);
    }

    @SubscribeEvent
    public static void onVanillaOverlayKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        ClientVanillaOverlays.onKeyPressed(event);
    }

    @SubscribeEvent
    public static void onVanillaOverlayCharTyped(ScreenEvent.CharacterTyped.Pre event) {
        ClientVanillaOverlays.onCharTyped(event);
    }

    /**
     * Студия: F3 + ` по умолчанию. Клавиша не регистрируется в «Управлении» —
     * её меняет шестерёнка. Без права scriptcraft.studio и без оператора сервер отвечает отказом.
     */
    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        int key = event.getKey();
        if (event.getAction() == GLFW.GLFW_PRESS && key == ClientUiSettings.openKey()) {
            boolean studio = true;
            if (ClientUiSettings.withF3()) {
                long window = mc.getWindow().getWindow();
                studio = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_F3) == GLFW.GLFW_PRESS;
            }
            if (studio) {
                ModNetwork.sendToServer(new LogRequestPacket());
            }
        }
        // Клавиша не проглатывается: setCanceled на InputEvent.Key роняет игру.
        if (ClientCameraEffects.shouldBlockScriptKeys()) {
            return;
        }
        String name = ClientKeys.name(key);
        if (name == null) {
            return;
        }
        ClientInput.track(key, name, event.getAction() != GLFW.GLFW_RELEASE);
        if (event.getAction() == GLFW.GLFW_PRESS && ClientInput.watchesKey(name)) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.KEY, name));
        } else if (event.getAction() == GLFW.GLFW_RELEASE && ClientInput.watchesRelease(name)) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.KEY_RELEASE, name));
        }
    }

    /** Скрытие частей ванильного HUD по команде скрипта (hide vanilla hotbar / tab / chat) и отмена TAB при on open tab: cancel event. */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onRenderOverlay(RenderGuiOverlayEvent.Pre event) {
        if (ClientHud.isHidden(event.getOverlay().id())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onMovementInput(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (event.getEntity() != Minecraft.getInstance().player) return;
        var input = event.getInput();
        boolean both = ClientInput.cancels("$bothMove");
        boolean frozen = both || ClientInput.cancels("$move");
        if (frozen) {
            if (input.forwardImpulse != 0 || input.leftImpulse != 0)
                ClientInput.attempt(both ? "$bothMove" : "$move");
            input.up = input.down = input.left = input.right = false;
            input.forwardImpulse = input.leftImpulse = 0;
        }
        if (input.jumping && (frozen || ClientInput.cancels("$jump"))) {
            if (event.getEntity().onGround()) ClientInput.attempt("$jump");
            input.jumping = false;
        }
        if (input.shiftKeyDown && ClientInput.cancels("$sneak")) {
            ClientInput.attempt("$sneak");
            input.shiftKeyDown = false;
        }
        if (ClientInput.cancels("$sprint") && event.getEntity().isSprinting())
            event.getEntity().setSprinting(false);
    }

    @SubscribeEvent
    public static void onWorldScreenScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()) {
            return;
        }
        if (ClientWorldScreens.handleMouseScroll(mc, event.getScrollDelta())) {
            event.setCanceled(true);
            return;
        }
        // Leave the wheel to the region editor, cutscenes and normal hotbar scrolling
        // unless the targeted face can actually be turned on the connected server.
        if (ClientRegionCamera.isActive() || ClientCameraEffects.isCutsceneActive()
                || !mc.player.isShiftKeyDown() || event.getScrollDelta() == 0
                || !(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)
                || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return;
        var pos = hit.getBlockPos();
        if (mc.level.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptGeoColliderEntity gce && gce.parentPos() != null) {
            pos = gce.parentPos();
        }
        if (!(mc.level.getBlockState(pos).getBlock() instanceof com.scriptcraft.registry.ScriptBlock block)
                || !(mc.level.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptBlockEntity entity)
                || !block.canRotateTexture(mc.player, entity, hit.getDirection())) return;

        event.setCanceled(true);
        ModNetwork.sendToServer(new com.scriptcraft.network.DynamicTextureTurnPacket(
                pos, hit.getDirection(), event.getScrollDelta() > 0));
    }

    /**
     * Перехват ЛКМ (атаки) на клиенте для двух случаев, где ванильный Minecraft 1.20.1 НЕ шлёт пакет блока на сервер:
     * 1) Режим Приключения (Adventure): MultiPlayerGameMode.startDestroyBlock() прерывается на blockActionRestricted().
     * 2) Клик ЛКМ по воздуху (HitResult.Type.MISS) в любом игровом режиме.
     */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null || mc.player.isSpectator()) {
            return;
        }
        if ((event.isAttack() || event.isUseItem()) && ClientWorldScreens.handleMouseClick(mc)) {
            event.setCanceled(true);
            event.setSwingHand(true);
            return;
        }
        if (event.isUseItem()) {
            // Ctrl + ПКМ (целая грань) / Alt + ПКМ (горизонтальная половина) / Alt + Ctrl + ПКМ (вертикальная половина)
            boolean ctrlDown = net.minecraft.client.gui.screens.Screen.hasControlDown();
            boolean altDown = net.minecraft.client.gui.screens.Screen.hasAltDown();
            if ((ctrlDown || altDown)
                    && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr
                    && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                net.minecraft.core.BlockPos bpos = bhr.getBlockPos();
                net.minecraft.world.level.block.state.BlockState bst = mc.level.getBlockState(bpos);
                if (bst.getBlock() instanceof com.scriptcraft.registry.ScriptBlock sb) {
                    var def = sb.definition();
                    boolean modeAllowed = def != null && def.dynamic() && def.dynamicFaces()
                            && (!altDown || def.dynamicSplit());
                    if (modeAllowed
                            && com.scriptcraft.registry.ScriptBlock.canPlayerUseDynamic(mc.player, def.dynamicClick())) {
                        net.minecraft.world.item.ItemStack held = mc.player.getMainHandItem();
                        boolean holdingBlock = held.getItem() instanceof net.minecraft.world.item.BlockItem;
                        boolean shiftEmpty = mc.player.isShiftKeyDown() && held.isEmpty();
                        if (holdingBlock || shiftEmpty) {
                            net.minecraft.world.phys.Vec3 loc = bhr.getLocation();
                            ModNetwork.sendToServer(new com.scriptcraft.network.DynamicBlockClickPacket(
                                    bpos, bhr.getDirection(), ctrlDown, mc.player.isShiftKeyDown(), altDown,
                                    (float) (loc.x - bpos.getX()),
                                    (float) (loc.y - bpos.getY()),
                                    (float) (loc.z - bpos.getZ())));
                            event.setCanceled(true);
                            event.setSwingHand(true);
                            return;
                        }
                    }
                }
            }
            if (ClientInput.watchesMenu(com.scriptcraft.script.InputSync.RIGHT_CLICK_TOKEN)) {
                net.minecraft.world.phys.HitResult rHit = mc.hitResult;
                boolean hitAir = rHit == null || rHit.getType() == net.minecraft.world.phys.HitResult.Type.MISS;
                // В Forge 1.20.1 ПКМ пустой рукой по воздуху не шлёт пакет на сервер — отправляем его явно.
                if (hitAir && mc.player.getMainHandItem().isEmpty()) {
                    ModNetwork.sendToServer(new InputPacket(InputPacket.RIGHT_CLICK, "air"));
                }
            }
            return;
        }
        if (!event.isAttack()) {
            return;
        }
        if (!ClientInput.watchesMenu(com.scriptcraft.script.InputSync.LEFT_CLICK_TOKEN)) {
            return;
        }
        net.minecraft.world.phys.HitResult hit = mc.hitResult;
        if (hit != null && hit.getType() == net.minecraft.world.phys.HitResult.Type.ENTITY) {
            return;
        }
        if (hit instanceof net.minecraft.world.phys.BlockHitResult bhr
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && !mc.level.isEmptyBlock(bhr.getBlockPos())) {
            net.minecraft.core.BlockPos pos = bhr.getBlockPos();
            if (!mc.player.blockActionRestricted(mc.level, pos, mc.gameMode.getPlayerMode())) {
                // В Выживании/Креативе ванильный клиент сам отправит START_DESTROY_BLOCK -> сработает ServerEvents.onLeftClick.
                return;
            }
            ModNetwork.sendToServer(new InputPacket(InputPacket.LEFT_CLICK,
                    pos.getX() + "," + pos.getY() + "," + pos.getZ()));
            return;
        }
        ModNetwork.sendToServer(new InputPacket(InputPacket.LEFT_CLICK, "air"));
    }
}
