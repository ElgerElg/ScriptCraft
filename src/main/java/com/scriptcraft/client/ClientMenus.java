package com.scriptcraft.client;

import com.scriptcraft.script.runtime.MenuNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.SoundOptionsScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.VideoSettingsScreen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.controls.KeyBindsScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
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
        if (bypassMenu.equals(MenuNames.normalize(menu))) {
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
        if (screen instanceof ChatScreen) return "chat";
        if (screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) return "inventory";
        if (screen instanceof AdvancementsScreen) return "advancements";
        if (screen instanceof OptionsScreen) return "options";
        if (screen instanceof net.minecraft.client.gui.screens.inventory.BookViewScreen
                || screen instanceof net.minecraft.client.gui.screens.inventory.BookEditScreen) return "book";
        if (screen instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen) return "sign";
        return switch (screen.getClass().getSimpleName()) {
            case "InventoryScreen", "CreativeModeInventoryScreen" -> "inventory";
            case "ContainerScreen" -> "chest";
            case "ShulkerBoxScreen" -> "shulker";
            case "BarrelScreen" -> "barrel";
            case "CraftingScreen" -> "crafting";
            case "FurnaceScreen", "BlastFurnaceScreen", "SmokerScreen" -> "furnace";
            case "AnvilScreen" -> "anvil";
            case "EnchantmentScreen" -> "enchanting";
            case "BrewingStandScreen" -> "brewing";
            case "MerchantScreen" -> "villager";
            case "HopperScreen" -> "hopper";
            case "HorseInventoryScreen" -> "horse";
            case "BeaconScreen" -> "beacon";
            case "SmithingScreen" -> "smithing";
            case "GrindstoneScreen" -> "grindstone";
            case "LoomScreen" -> "loom";
            case "CartographyTableScreen" -> "cartography";
            case "StonecutterScreen" -> "stonecutter";
            case "ChatScreen" -> "chat";
            case "PauseScreen" -> "pause";
            case "AdvancementsScreen" -> "advancements";
            case "BookViewScreen", "BookEditScreen" -> "book";
            case "SignEditScreen", "HangingSignEditScreen" -> "sign";
            case "OptionsScreen" -> "options";
            default -> null;
        };
    }

    /** Открывает ванильный экран напрямую по команде скрипта open vanilla <меню> for player. */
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
            case "controls", "keybinds" -> mc.setScreen(new KeyBindsScreen(null, mc.options));
            case "video", "video_settings" -> mc.setScreen(new VideoSettingsScreen(null, mc.options));
            case "sound", "sounds", "audio" -> mc.setScreen(new SoundOptionsScreen(null, mc.options));
            case "chat" -> {
                bypassNext("chat");
                mc.setScreen(new ChatScreen(""));
            }
            case "inventory", "inv" -> {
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
            case "disconnect", "quit", "leave" -> {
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
