package com.scriptcraft.network;

import com.scriptcraft.ScriptCraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Сетевой канал мода (Forge SimpleChannel). */
public final class ModNetwork {
    /** Версия протокола: при несовпадении клиент не сможет зайти на сервер. Меняйте при изменении пакетов. */
    // 2: синхронизация ресурсов (манифест / запрос / куски файлов).
    // 3: HUD (HudPacket), слои у элементов, полосы прогресса, новые виды слотов.
    // 4: пул блоков/предметов и таблица привязок (BindingsPacket).
    // 6: журнал ошибок (LogRequest/Log) и всплывающие уведомления (Notify).
    // 7: студия — список скриптов, чтение, запись и перезагрузка.
    // 8: у блока в таблице привязок появились render и full.
    // 9: удаление скрипта из студии.
    // 10: клик по тексту/картинке/слоту, элемент list, пакеты клавиш и меню.
    // 11: у предмета в таблице привязок тип, еда и инструмент; у блока — трение, скорость, прыжок, падение, горение.
    // 12: студия — ревизия сохранения, живая правка, право scriptcraft.studio.
    // 13: студия — проводник по scriptcraft/, картинки, загрузка файлов, активные редакторы.
    // 14: интерактивные контролы GUI (input/slider/toggle/tooltip), эффекты камеры, профайлер, история версий.
    // 15: клиентские GUI-частицы и всплывающие цифры (GuiFxPacket).
    // 16: цвет редактора в StudioLivePacket (совместное редактирование и GUI-редактор).
    // 17: анимации игрока (PlayerAnimPacket) и статус LuckPerms в ScriptListPacket.
    // 18: универсальные настраиваемые поводки (LeashPacket).
    // 19: 3D Geo-анимации предметов/блоков (GeoSyncPacket), аттачи на костях (PropAttachPacket) и катсцены (CameraPathPacket).
    // 20: опции блокировки поворота головы (lockLook) и скрытия руки (hideHand) в CameraPathPacket.
    // 21: Mixin-синхронизация настоящих modid:id при входе (LoginSyncNetwork) и горячем /sc reload (HotRegistryPacket).
    // 22: lore, glow и customDamage в таблицах define предметов и блоков + полное &-форматирование цветов.
    // 23: синхронизация define entity в Bindings.Snapshot для клиентского 3D-превью мобов в экранах и Студии.
    // 24: профайлер технических метрик сервера + Explorer 2.0 (Presence, TreeSnapshot, блокировки и корзина).
    // 25: v1.2.0 (формы/динамические блоки/редстоун/напитки/яйца/зажатие ПКМ + чанковая раздача ResourceRequest/Manifest + GZIP Snapshot).
    // 26: v1.2.4 (кастомные скины игроков, HD/прозрачность/слои/свечение/плащи, define skin и синхронизация SkinSyncPacket).
    // 27: v1.2.6 (мировые 3D-экраны WorldScreenPacket, масштаб/хитбоксы EntityScaleSyncPacket, вождение SteerPacket, динамические измерения DimensionSyncPacket).
    // 28: v1.2.9 (продвинутые звуки ScriptSoundPacket с плавным затуханием, minVolume и привязкой к сущности).
    // 29: v1.3.0 (встроенное цветное RGB-освещение ColoredLightPacket + light_color в define block/item).
    // 30: v1.3.2 (режим голограммы и вращения 3D-экранов WorldScreenEntry hologramMode + spinSpeed).
    // 31: v1.3.3 (OpenVanillaMenuPacket для открытия ванильных меню из кастомных GUI + события замены ванильных меню/TAB).
    // 32: v1.3.9 (ResourceStatusPacket для событий и expression-ов скачивания и перезагрузки ресурсов).
    // 33: v1.4.3 (VariablesStudioPacket для живого менеджера переменных RAM + RegionSyncPacket для 3D-границ регионов).
    // 34: v1.4.4 (RegionAtmospherePacket, MovingStructurePacket, ParticlePacket, hitboxOnAnimate + multi-seat vehicles).
    // 35: v1.4.6 (WorldScreenEntry clickMode/clickSound + PropAttachPacket boneFilter/rigMap).
    // 36: v1.4.7 (screen motion in RegionAtmospherePacket).
    // 37: Spotlights (SpotlightPacket), World Decals (DecalPacket), AI Patrols (PatrolSyncPacket), Vanilla Menu Overlays (VanillaOverlayPacket).
    // 38: v1.5.4 (LookSyncPacket + LookReportPacket for client Look-HUD & on look at/away events).
    // 39: v1.5.5 (MovingStructurePacket REMOVE_PLACED + CameraPathPacket CCTV remoteView/infinite/keyLockMode/allowInteract).
    // 43: v1.5.6 (VFX once/loop/to/offset + DynamicBlockClickPacket Ctrl/Alt split-face + dynamicSplit in BlockDefinition).
    // 44: v1.5.7 (CameraPathPacket third-person follow/orbit, live camera rotation update & F5 perspective lock; CameraEffectPacket PERSPECTIVE).
    // 45: v1.5.8 (BodyRotationPacket + ResourceManifestPacket priority + StudioExplorerPacket SET_RESOURCE_PRIORITY & resourcePriorities).
    // 46: v1.5.8 (CameraPathPacket freezeHitbox option).
    // 47: v1.5.8 (KeybindDefsPacket + ClientKeybindSyncPacket + InputPacket KEYBIND_PRESS/RELEASE/HOLD).
    // 48: v1.5.9 (EntityVisibilityPacket for hiding/showing nametags and shadows of players and entities).
    // 49: v1.5.9 (DynamicTextureTurnPacket + reliable multiplayer sync for per-face UV turns, roll & copied blocks).
    private static final String PROTOCOL_VERSION = "49";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ScriptCraft.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private static boolean registered = false;

    private ModNetwork() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        int id = 0;
        // Сервер -> клиент: открыть экран, описанный в скрипте.
        CHANNEL.messageBuilder(OpenScreenPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenScreenPacket::encode)
                .decoder(OpenScreenPacket::decode)
                .consumerMainThread(OpenScreenPacket::handle)
                .add();
        CHANNEL.messageBuilder(RegionAtmospherePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RegionAtmospherePacket::encode)
                .decoder(RegionAtmospherePacket::decode)
                .consumerMainThread(RegionAtmospherePacket::handle)
                .add();
        CHANNEL.messageBuilder(MovingStructurePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MovingStructurePacket::encode)
                .decoder(MovingStructurePacket::decode)
                .consumerMainThread(MovingStructurePacket::handle)
                .add();
        CHANNEL.messageBuilder(ParticlePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ParticlePacket::encode)
                .decoder(ParticlePacket::decode)
                .consumerMainThread(ParticlePacket::handle)
                .add();
        // Сервер -> клиент: список ресурсов (путь + SHA-1).
        CHANNEL.messageBuilder(ResourceManifestPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ResourceManifestPacket::encode)
                .decoder(ResourceManifestPacket::decode)
                .consumerMainThread(ResourceManifestPacket::handle)
                .add();
        // Клиент -> сервер: запрос недостающих файлов.
        CHANNEL.messageBuilder(ResourceRequestPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ResourceRequestPacket::encode)
                .decoder(ResourceRequestPacket::decode)
                .consumerMainThread(ResourceRequestPacket::handle)
                .add();
        // Сервер -> клиент: кусок файла.
        CHANNEL.messageBuilder(ResourceChunkPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ResourceChunkPacket::encode)
                .decoder(ResourceChunkPacket::decode)
                .consumerMainThread(ResourceChunkPacket::handle)
                .add();
        // Сервер -> клиент: изменения HUD (только разница, а не весь HUD).
        CHANNEL.messageBuilder(HudPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(HudPacket::encode)
                .decoder(HudPacket::decode)
                .consumerMainThread(HudPacket::handle)
                .add();
        // Сервер -> клиент: привязки define к слотам пула (при входе и после /sc reload).
        CHANNEL.messageBuilder(BindingsPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BindingsPacket::encode)
                .decoder(BindingsPacket::decode)
                .consumerMainThread(BindingsPacket::handle)
                .add();
        CHANNEL.messageBuilder(NotifyPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(NotifyPacket::encode)
                .decoder(NotifyPacket::decode)
                .consumerMainThread(NotifyPacket::handle)
                .add();
        CHANNEL.messageBuilder(LogRequestPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LogRequestPacket::encode)
                .decoder(LogRequestPacket::decode)
                .consumerMainThread(LogRequestPacket::handle)
                .add();
        CHANNEL.messageBuilder(LogPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LogPacket::encode)
                .decoder(LogPacket::decode)
                .consumerMainThread(LogPacket::handle)
                .add();
        CHANNEL.messageBuilder(ScriptListPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ScriptListPacket::encode)
                .decoder(ScriptListPacket::decode)
                .consumerMainThread(ScriptListPacket::handle)
                .add();
        CHANNEL.messageBuilder(ScriptListPacket.Request.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ScriptListPacket.Request::encode)
                .decoder(ScriptListPacket.Request::decode)
                .consumerMainThread(ScriptListPacket.Request::handle)
                .add();
        CHANNEL.messageBuilder(ScriptDataPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ScriptDataPacket::encode)
                .decoder(ScriptDataPacket::decode)
                .consumerMainThread(ScriptDataPacket::handle)
                .add();
        CHANNEL.messageBuilder(ScriptDataPacket.Read.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ScriptDataPacket.Read::encode)
                .decoder(ScriptDataPacket.Read::decode)
                .consumerMainThread(ScriptDataPacket.Read::handle)
                .add();
        CHANNEL.messageBuilder(ScriptDataPacket.Save.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ScriptDataPacket.Save::encode)
                .decoder(ScriptDataPacket.Save::decode)
                .consumerMainThread(ScriptDataPacket.Save::handle)
                .add();
        CHANNEL.messageBuilder(ScriptReloadPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ScriptReloadPacket::encode)
                .decoder(ScriptReloadPacket::decode)
                .consumerMainThread(ScriptReloadPacket::handle)
                .add();
        CHANNEL.messageBuilder(ScriptDeletePacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ScriptDeletePacket::encode)
                .decoder(ScriptDeletePacket::decode)
                .consumerMainThread(ScriptDeletePacket::handle)
                .add();
        CHANNEL.messageBuilder(InputSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(InputSyncPacket::encode)
                .decoder(InputSyncPacket::decode)
                .consumerMainThread(InputSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(InputPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(InputPacket::encode)
                .decoder(InputPacket::decode)
                .consumerMainThread(InputPacket::handle)
                .add();
        CHANNEL.messageBuilder(StudioLivePacket.Edit.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(StudioLivePacket.Edit::encode)
                .decoder(StudioLivePacket.Edit::decode)
                .consumerMainThread(StudioLivePacket.Edit::handle)
                .add();
        CHANNEL.messageBuilder(StudioLivePacket.View.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StudioLivePacket.View::encode)
                .decoder(StudioLivePacket.View::decode)
                .consumerMainThread(StudioLivePacket.View::handle)
                .add();
        CHANNEL.messageBuilder(StudioExplorerPacket.Action.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(StudioExplorerPacket.Action::encode)
                .decoder(StudioExplorerPacket.Action::decode)
                .consumerMainThread(StudioExplorerPacket.Action::handle)
                .add();
        CHANNEL.messageBuilder(StudioExplorerPacket.DirView.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StudioExplorerPacket.DirView::encode)
                .decoder(StudioExplorerPacket.DirView::decode)
                .consumerMainThread(StudioExplorerPacket.DirView::handle)
                .add();
        CHANNEL.messageBuilder(StudioExplorerPacket.FileView.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StudioExplorerPacket.FileView::encode)
                .decoder(StudioExplorerPacket.FileView::decode)
                .consumerMainThread(StudioExplorerPacket.FileView::handle)
                .add();
        CHANNEL.messageBuilder(StudioExplorerPacket.PresenceUpdate.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(StudioExplorerPacket.PresenceUpdate::encode)
                .decoder(StudioExplorerPacket.PresenceUpdate::decode)
                .consumerMainThread(StudioExplorerPacket.PresenceUpdate::handle)
                .add();
        CHANNEL.messageBuilder(StudioExplorerPacket.PresenceList.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StudioExplorerPacket.PresenceList::encode)
                .decoder(StudioExplorerPacket.PresenceList::decode)
                .consumerMainThread(StudioExplorerPacket.PresenceList::handle)
                .add();
        CHANNEL.messageBuilder(StudioExplorerPacket.TreeSnapshot.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StudioExplorerPacket.TreeSnapshot::encode)
                .decoder(StudioExplorerPacket.TreeSnapshot::decode)
                .consumerMainThread(StudioExplorerPacket.TreeSnapshot::handle)
                .add();
        CHANNEL.messageBuilder(CameraEffectPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CameraEffectPacket::encode)
                .decoder(CameraEffectPacket::decode)
                .consumerMainThread(CameraEffectPacket::handle)
                .add();
        CHANNEL.messageBuilder(ProfilerPacket.Request.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ProfilerPacket.Request::encode)
                .decoder(ProfilerPacket.Request::decode)
                .consumerMainThread(ProfilerPacket.Request::handle)
                .add();
        CHANNEL.messageBuilder(ProfilerPacket.Data.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ProfilerPacket.Data::encode)
                .decoder(ProfilerPacket.Data::decode)
                .consumerMainThread(ProfilerPacket.Data::handle)
                .add();
        CHANNEL.messageBuilder(ScriptHistoryPacket.Request.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ScriptHistoryPacket.Request::encode)
                .decoder(ScriptHistoryPacket.Request::decode)
                .consumerMainThread(ScriptHistoryPacket.Request::handle)
                .add();
        CHANNEL.messageBuilder(ScriptHistoryPacket.ListView.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ScriptHistoryPacket.ListView::encode)
                .decoder(ScriptHistoryPacket.ListView::decode)
                .consumerMainThread(ScriptHistoryPacket.ListView::handle)
                .add();
        CHANNEL.messageBuilder(ScriptHistoryPacket.PreviewView.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ScriptHistoryPacket.PreviewView::encode)
                .decoder(ScriptHistoryPacket.PreviewView::decode)
                .consumerMainThread(ScriptHistoryPacket.PreviewView::handle)
                .add();
        CHANNEL.messageBuilder(GuiFxPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GuiFxPacket::encode)
                .decoder(GuiFxPacket::decode)
                .consumerMainThread(GuiFxPacket::handle)
                .add();
        CHANNEL.messageBuilder(PlayerAnimPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PlayerAnimPacket::encode)
                .decoder(PlayerAnimPacket::decode)
                .consumerMainThread(PlayerAnimPacket::handle)
                .add();
        CHANNEL.messageBuilder(LeashPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LeashPacket::encode)
                .decoder(LeashPacket::decode)
                .consumerMainThread(LeashPacket::handle)
                .add();
        CHANNEL.messageBuilder(GeoSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GeoSyncPacket::encode)
                .decoder(GeoSyncPacket::decode)
                .consumerMainThread(GeoSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(PropAttachPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PropAttachPacket::encode)
                .decoder(PropAttachPacket::decode)
                .consumerMainThread(PropAttachPacket::handle)
                .add();
        CHANNEL.messageBuilder(CameraPathPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CameraPathPacket::encode)
                .decoder(CameraPathPacket::decode)
                .consumerMainThread(CameraPathPacket::handle)
                .add();
        CHANNEL.messageBuilder(HotRegistryPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(HotRegistryPacket::encode)
                .decoder(HotRegistryPacket::decode)
                .consumerMainThread(HotRegistryPacket::handle)
                .add();
        CHANNEL.messageBuilder(SkinSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SkinSyncPacket::encode)
                .decoder(SkinSyncPacket::decode)
                .consumerMainThread(SkinSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(WorldScreenPacket.Sync.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WorldScreenPacket.Sync::encode)
                .decoder(WorldScreenPacket.Sync::decode)
                .consumerMainThread(WorldScreenPacket.Sync::handle)
                .add();
        CHANNEL.messageBuilder(WorldScreenPacket.Interact.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(WorldScreenPacket.Interact::encode)
                .decoder(WorldScreenPacket.Interact::decode)
                .consumerMainThread(WorldScreenPacket.Interact::handle)
                .add();
        CHANNEL.messageBuilder(EntityScaleSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(EntityScaleSyncPacket::encode)
                .decoder(EntityScaleSyncPacket::decode)
                .consumerMainThread(EntityScaleSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(SteerPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SteerPacket::encode)
                .decoder(SteerPacket::decode)
                .consumerMainThread(SteerPacket::handle)
                .add();
        CHANNEL.messageBuilder(DimensionSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DimensionSyncPacket::encode)
                .decoder(DimensionSyncPacket::decode)
                .consumerMainThread(DimensionSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(ScriptSoundPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ScriptSoundPacket::encode)
                .decoder(ScriptSoundPacket::decode)
                .consumerMainThread(ScriptSoundPacket::handle)
                .add();
        CHANNEL.messageBuilder(ColoredLightPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ColoredLightPacket::encode)
                .decoder(ColoredLightPacket::decode)
                .consumerMainThread(ColoredLightPacket::handle)
                .add();
        CHANNEL.messageBuilder(OpenVanillaMenuPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenVanillaMenuPacket::encode)
                .decoder(OpenVanillaMenuPacket::decode)
                .consumerMainThread(OpenVanillaMenuPacket::handle)
                .add();
        CHANNEL.messageBuilder(ResourceStatusPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ResourceStatusPacket::encode)
                .decoder(ResourceStatusPacket::decode)
                .consumerMainThread(ResourceStatusPacket::handle)
                .add();
        CHANNEL.messageBuilder(VariablesStudioPacket.Request.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(VariablesStudioPacket.Request::encode)
                .decoder(VariablesStudioPacket.Request::decode)
                .consumerMainThread(VariablesStudioPacket.Request::handle)
                .add();
        CHANNEL.messageBuilder(VariablesStudioPacket.Response.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(VariablesStudioPacket.Response::encode)
                .decoder(VariablesStudioPacket.Response::decode)
                .consumerMainThread(VariablesStudioPacket.Response::handle)
                .add();
        CHANNEL.messageBuilder(RegionSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RegionSyncPacket::encode)
                .decoder(RegionSyncPacket::decode)
                .consumerMainThread(RegionSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(SchematicStudioPacket.Request.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SchematicStudioPacket.Request::encode)
                .decoder(SchematicStudioPacket.Request::decode)
                .consumerMainThread(SchematicStudioPacket.Request::handle)
                .add();
        CHANNEL.messageBuilder(SchematicStudioPacket.Response.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SchematicStudioPacket.Response::encode)
                .decoder(SchematicStudioPacket.Response::decode)
                .consumerMainThread(SchematicStudioPacket.Response::handle)
                .add();
        CHANNEL.messageBuilder(SpotlightPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SpotlightPacket::encode)
                .decoder(SpotlightPacket::decode)
                .consumerMainThread(SpotlightPacket::handle)
                .add();
        CHANNEL.messageBuilder(DecalPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DecalPacket::encode)
                .decoder(DecalPacket::decode)
                .consumerMainThread(DecalPacket::handle)
                .add();
        CHANNEL.messageBuilder(PatrolSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PatrolSyncPacket::encode)
                .decoder(PatrolSyncPacket::decode)
                .consumerMainThread(PatrolSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(VanillaOverlayPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(VanillaOverlayPacket::encode)
                .decoder(VanillaOverlayPacket::decode)
                .consumerMainThread(VanillaOverlayPacket::handle)
                .add();
        CHANNEL.messageBuilder(LookSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LookSyncPacket::encode)
                .decoder(LookSyncPacket::decode)
                .consumerMainThread(LookSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(LookReportPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LookReportPacket::encode)
                .decoder(LookReportPacket::decode)
                .consumerMainThread(LookReportPacket::handle)
                .add();
        CHANNEL.messageBuilder(DynamicBlockClickPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(DynamicBlockClickPacket::encode)
                .decoder(DynamicBlockClickPacket::decode)
                .consumerMainThread(DynamicBlockClickPacket::handle)
                .add();
        CHANNEL.messageBuilder(BodyRotationPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BodyRotationPacket::encode)
                .decoder(BodyRotationPacket::decode)
                .consumerMainThread(BodyRotationPacket::handle)
                .add();
        CHANNEL.messageBuilder(KeybindDefsPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(KeybindDefsPacket::encode)
                .decoder(KeybindDefsPacket::decode)
                .consumerMainThread(KeybindDefsPacket::handle)
                .add();
        CHANNEL.messageBuilder(ClientKeybindSyncPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ClientKeybindSyncPacket::encode)
                .decoder(ClientKeybindSyncPacket::decode)
                .consumerMainThread(ClientKeybindSyncPacket::handle)
                .add();
        CHANNEL.messageBuilder(EntityVisibilityPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(EntityVisibilityPacket::encode)
                .decoder(EntityVisibilityPacket::decode)
                .consumerMainThread(EntityVisibilityPacket::handle)
                .add();
        // Appended to preserve all protocol 48 IDs. Only sent when the server
        // advertises the texture-turn field in the targeted block entity's update tag.
        CHANNEL.messageBuilder(DynamicTextureTurnPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(DynamicTextureTurnPacket::encode)
                .decoder(DynamicTextureTurnPacket::decode)
                .consumerMainThread(DynamicTextureTurnPacket::handle)
                .add();

        // Отдельный канал фазы LOGIN (до загрузки мира): передача таблиц modid:id и ресурсов в кэш с прогресс-баром
        LoginSyncNetwork.register();
    }

    public static void sendToServer(Object packet) {
        CHANNEL.sendToServer(packet);
    }

    public static void sendTo(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }
}
