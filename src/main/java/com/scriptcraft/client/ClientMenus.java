package com.scriptcraft.client;

import com.scriptcraft.script.runtime.MenuNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.ChatOptionsScreen;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.gui.screens.LanguageSelectScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.SkinCustomizationScreen;
import net.minecraft.client.gui.screens.SoundOptionsScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.VideoSettingsScreen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.controls.KeyBindsScreen;
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen;
import net.minecraft.client.gui.screens.inventory.BlastFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LecternScreen;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.gui.screens.social.SocialInteractionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Ванильный экран -> имя для on open. Свой ScriptScreen сюда не попадает:
 * его зовущий код отсекает раньше, иначе отмена inventory закрыла бы и меню скрипта.
 * Также поддерживает одноразовый обход перехвата для {@code open vanilla <меню> for player}.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientMenus {
    private static String bypassMenu = null;
    private static long bypassUntilMs = 0L;

    private ClientMenus() {
    }

    public static void bypassNext(String menu) {
        bypassMenu = MenuNames.normalize(menu);
        bypassUntilMs = System.currentTimeMillis() + 2000L;
    }

    public static boolean consumeBypass(String menu) {
        if (bypassMenu == null) return false;
        if (System.currentTimeMillis() > bypassUntilMs) {
            bypassMenu = null;
            return false;
        }
        String norm = MenuNames.normalize(menu);
        String parent = MenuNames.parentCategory(norm);
        if (bypassMenu.equals(norm) || (parent != null && bypassMenu.equals(parent))) {
            bypassMenu = null;
            return true;
        }
        return false;
    }

    public static void reset() {
        bypassMenu = null;
        bypassUntilMs = 0L;
    }

    @Nullable
    public static String name(Screen screen) {
        if (screen == null) return null;
        if (screen instanceof PauseScreen) return "pause";
        if (screen instanceof InBedChatScreen) return "sleep";
        if (screen instanceof ChatScreen) return "chat";
        if (screen instanceof DeathScreen) return "death";
        if (screen instanceof CreativeModeInventoryScreen) return "creative_inventory";
        if (screen instanceof InventoryScreen) return "inventory";
        if (screen instanceof AdvancementsScreen) return "advancements";
        if (screen instanceof StatsScreen) return "stats";
        if (screen instanceof SocialInteractionsScreen) return "social";
        if (screen instanceof OptionsScreen) return "options";
        if (screen instanceof KeyBindsScreen) return "controls";
        if (screen instanceof VideoSettingsScreen) return "video";
        if (screen instanceof SoundOptionsScreen) return "sound";
        if (screen instanceof LanguageSelectScreen) return "language";
        if (screen instanceof PackSelectionScreen) return "resource_packs";
        if (screen instanceof SkinCustomizationScreen) return "skin_customization";
        if (screen instanceof ChatOptionsScreen) return "chat_settings";
        if (screen instanceof AccessibilityOptionsScreen) return "accessibility";
        if (screen instanceof ShareToLanScreen) return "lan";
        if (screen instanceof net.minecraft.client.gui.screens.MouseSettingsScreen) return "mouse_settings";
        if (screen instanceof AbstractCommandBlockEditScreen) return "command_block";
        if (screen instanceof LecternScreen) return "lectern";
        if (screen instanceof DispenserScreen) return "dispenser";
        if (screen instanceof BlastFurnaceScreen) return "blast_furnace";
        if (screen instanceof SmokerScreen) return "smoker";
        if (screen instanceof net.minecraft.client.gui.screens.inventory.BookViewScreen
                || screen instanceof net.minecraft.client.gui.screens.inventory.BookEditScreen) return "book";
        if (screen instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen) return "sign";
        return switch (screen.getClass().getSimpleName()) {
            case "InventoryScreen" -> "inventory";
            case "CreativeModeInventoryScreen" -> "creative_inventory";
            case "ContainerScreen" -> "chest";
            case "ShulkerBoxScreen" -> "shulker";
            case "BarrelScreen" -> "barrel";
            case "CraftingScreen" -> "crafting";
            case "BlastFurnaceScreen" -> "blast_furnace";
            case "SmokerScreen" -> "smoker";
            case "FurnaceScreen" -> "furnace";
            case "AnvilScreen" -> "anvil";
            case "EnchantmentScreen" -> "enchanting";
            case "BrewingStandScreen" -> "brewing";
            case "MerchantScreen" -> "villager";
            case "HopperScreen" -> "hopper";
            case "DispenserScreen" -> "dispenser";
            case "HorseInventoryScreen" -> "horse";
            case "BeaconScreen" -> "beacon";
            case "SmithingScreen" -> "smithing";
            case "GrindstoneScreen" -> "grindstone";
            case "LoomScreen" -> "loom";
            case "CartographyTableScreen" -> "cartography";
            case "StonecutterScreen" -> "stonecutter";
            case "LecternScreen" -> "lectern";
            case "InBedChatScreen" -> "sleep";
            case "ChatScreen" -> "chat";
            case "PauseScreen" -> "pause";
            case "DeathScreen" -> "death";
            case "AdvancementsScreen" -> "advancements";
            case "StatsScreen" -> "stats";
            case "SocialInteractionsScreen" -> "social";
            case "BookViewScreen", "BookEditScreen" -> "book";
            case "SignEditScreen", "HangingSignEditScreen" -> "sign";
            case "OptionsScreen" -> "options";
            case "KeyBindsScreen" -> "controls";
            case "VideoSettingsScreen" -> "video";
            case "SoundOptionsScreen" -> "sound";
            case "LanguageSelectScreen" -> "language";
            case "PackSelectionScreen" -> "resource_packs";
            case "SkinCustomizationScreen" -> "skin_customization";
            case "ChatOptionsScreen" -> "chat_settings";
            case "AccessibilityOptionsScreen" -> "accessibility";
            case "MouseSettingsScreen" -> "mouse_settings";
            case "ShareToLanScreen" -> "lan";
            case "CommandBlockEditScreen", "MinecartCommandBlockEditScreen" -> "command_block";
            default -> null;
        };
    }

    /** Открывает ванильный экран напрямую по команде скрипта open vanilla <меню> for player или кнопке vanilla:<меню>. */
    public static void openVanilla(String rawMenu) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String m = rawMenu == null ? "" : rawMenu.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        switch (m) {
            case "pause", "esc", "escape", "pause_menu" -> {
                bypassNext("pause");
                mc.setScreen(new PauseScreen(true));
            }
            case "options", "settings" -> {
                bypassNext("options");
                mc.setScreen(new OptionsScreen(null, mc.options));
            }
            case "controls", "keybinds", "keys" -> {
                bypassNext("controls");
                mc.setScreen(new KeyBindsScreen(null, mc.options));
            }
            case "video", "video_settings", "graphics" -> {
                bypassNext("video");
                mc.setScreen(new VideoSettingsScreen(null, mc.options));
            }
            case "sound", "sounds", "audio", "sound_settings" -> {
                bypassNext("sound");
                mc.setScreen(new SoundOptionsScreen(null, mc.options));
            }
            case "language", "lang" -> {
                bypassNext("language");
                mc.setScreen(new LanguageSelectScreen(null, mc.options, mc.getLanguageManager()));
            }
            case "resource_packs", "packs", "resourcepacks", "resource_pack" -> {
                bypassNext("resource_packs");
                mc.setScreen(new PackSelectionScreen(
                        mc.getResourcePackRepository(),
                        repo -> {
                            mc.options.updateResourcePacks(repo);
                            mc.setScreen(null);
                        },
                        mc.getResourcePackDirectory(),
                        Component.translatable("resourcePack.title")));
            }
            case "skin_customization", "skin_options", "skin_settings" -> {
                bypassNext("skin_customization");
                mc.setScreen(new SkinCustomizationScreen(null, mc.options));
            }
            case "chat_settings", "chat_options" -> {
                bypassNext("chat_settings");
                mc.setScreen(new ChatOptionsScreen(null, mc.options));
            }
            case "accessibility" -> mc.setScreen(new AccessibilityOptionsScreen(null, mc.options));
            case "chat" -> {
                bypassNext("chat");
                mc.setScreen(new ChatScreen(""));
            }
            case "inventory", "inv", "creative_inventory", "creative" -> {
                bypassNext("inventory");
                if (mc.player.isCreative()) {
                    mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
                } else {
                    mc.setScreen(new InventoryScreen(mc.player));
                }
            }
            case "advancements", "advancement" -> {
                bypassNext("advancements");
                mc.setScreen(new AdvancementsScreen(mc.player.connection.getAdvancements()));
            }
            case "stats", "statistics" -> {
                bypassNext("stats");
                mc.setScreen(new StatsScreen(null, mc.player.getStats()));
            }
            case "social", "social_interactions" -> {
                bypassNext("social");
                mc.setScreen(new SocialInteractionsScreen());
            }
            case "lan", "share_to_lan" -> {
                if (mc.hasSingleplayerServer() && mc.getSingleplayerServer() != null && !mc.getSingleplayerServer().isPublished()) {
                    mc.setScreen(new ShareToLanScreen(null));
                }
            }
            case "respawn" -> {
                mc.player.respawn();
                mc.setScreen(null);
            }
            case "disconnect", "quit", "leave", "title" -> {
                boolean local = mc.isLocalServer();
                if (mc.level != null) {
                    mc.level.disconnect();
                }
                if (local) {
                    mc.clearLevel(new GenericDirtMessageScreen(Component.translatable("menu.savingLevel")));
                    mc.setScreen(new TitleScreen());
                } else {
                    mc.clearLevel();
                    mc.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
                }
            }
            default -> {
            }
        }
    }
}
