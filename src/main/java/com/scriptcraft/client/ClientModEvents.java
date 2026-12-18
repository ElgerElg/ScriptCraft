package com.scriptcraft.client;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.client.geo.GeoArmorLayer;
import com.scriptcraft.client.geo.PlayerPropLayer;
import com.scriptcraft.client.geo.PlayerSkinGlowLayer;
import com.scriptcraft.client.geo.ScriptFakeNpcRenderer;
import com.scriptcraft.client.geo.ScriptGeoBlockRenderer;
import com.scriptcraft.client.geo.ScriptGeoEntityRenderer;
import com.scriptcraft.registry.ScriptBlock;
import com.scriptcraft.registry.ScriptItem;
import com.scriptcraft.registry.ScriptRegistries;
import com.scriptcraft.script.parser.ItemDefinition;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/** Клиентские события на шине МОДА (класс загружается только на клиенте). */
@Mod.EventBusSubscriber(modid = ScriptCraft.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientModEvents {
    private ClientModEvents() {
    }

    @SubscribeEvent
    public static void registerShaders(net.minecraftforge.client.event.RegisterShadersEvent event) throws java.io.IOException {
        ScreenEffects.register(event);
    }

    /** HUD из скриптов: слой < 0 — под ванильным HUD, слой >= 0 — поверх всего. */
    @SubscribeEvent
    public static void onRegisterOverlays(RegisterGuiOverlaysEvent event) {
        event.registerBelowAll("hud_below", ClientHud::renderBelow);
        event.registerBelowAll("atmosphere_fx", ClientAtmosphere::renderPostFx);
        event.registerAboveAll("hud", ClientHud::renderAbove);
        event.registerAboveAll("notices", ClientToasts::render);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ScriptRegistries.GEO_ENTITY.get(), ScriptGeoEntityRenderer::new);
        event.registerEntityRenderer(ScriptRegistries.FAKE_NPC.get(), ScriptFakeNpcRenderer::new);
        event.registerBlockEntityRenderer(ScriptRegistries.SCRIPT_BLOCK_ENTITY.get(), ScriptGeoBlockRenderer::new);
    }

    @SubscribeEvent
    public static void onAddPlayerLayers(EntityRenderersEvent.AddLayers event) {
        for (String skinName : event.getSkins()) {
            if (event.getSkin(skinName) instanceof PlayerRenderer playerRenderer) {
                playerRenderer.addLayer(new PlayerSkinGlowLayer<>(playerRenderer));
                playerRenderer.addLayer(new GeoArmorLayer<>(playerRenderer));
                playerRenderer.addLayer(new PlayerPropLayer<>(playerRenderer));
            }
        }
    }

    /** Оборачиваем модели ScriptBlock в DynamicBakedModel (для блоков-хамелеонов dynamic: true и панелей shape: pane). */
    @SubscribeEvent
    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        for (Block block : ForgeRegistries.BLOCKS.getValues()) {
            if (!(block instanceof ScriptBlock)) {
                continue;
            }
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                ResourceLocation key = BlockModelShaper.stateToModelLocation(state);
                BakedModel base = event.getModels().get(key);
                if (base != null && !(base instanceof DynamicBakedModel)) {
                    event.getModels().put(key, new DynamicBakedModel(base));
                }
            }
        }
    }

    /** Окраска двухслойных яиц призыва (type: spawn_egg и авто-яиц из define entity). */
    @SubscribeEvent
    public static void onRegisterItemColors(RegisterColorHandlersEvent.Item event) {
        for (Item item : ForgeRegistries.ITEMS.getValues()) {
            if (item instanceof ScriptItem) {
                event.register((stack, tintIndex) -> {
                    if (stack.getItem() instanceof ScriptItem si) {
                        ItemDefinition def = si.definition();
                        if (def != null && def.spawnEgg()) {
                            return tintIndex == 0 ? def.eggPrimaryColor() : def.eggSecondaryColor();
                        }
                    }
                    return -1;
                }, item);
            }
        }
    }
}
