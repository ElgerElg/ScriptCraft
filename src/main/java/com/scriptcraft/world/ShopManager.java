package com.scriptcraft.world;

import com.scriptcraft.screen.Anchor;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ScreenAnim;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenManager;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.script.parser.ShopDefinition;
import com.scriptcraft.script.variables.VariableStore;
import com.scriptcraft.script.runtime.LuckPermsLink;
import com.scriptcraft.util.TextFormat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Серверный менеджер магазинов ({@code define shop <id>:}, v1.4.3):
 * строит готовый интерактивный NanoVG-экран с иконками товаров, балансом, пагинацией,
 * покупкой и продажей за переменную ({@code {coins::%player%}}) или предмет ({@code minecraft:emerald}).
 */
public final class ShopManager {
    private static final Map<String, ShopDefinition> SHOPS = new LinkedHashMap<>();
    private static final int ITEMS_PER_PAGE = 6;

    private ShopManager() {
    }

    public static void apply(Collection<ShopDefinition> defs) {
        SHOPS.clear();
        for (ShopDefinition s : defs) {
            SHOPS.put(s.id(), s);
        }
    }

    public static void clear() {
        SHOPS.clear();
    }

    public static Collection<ShopDefinition> all() {
        return SHOPS.values();
    }

    @Nullable
    public static ShopDefinition byId(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.strip().toLowerCase(Locale.ROOT);
        ShopDefinition direct = SHOPS.get(clean);
        if (direct != null) return direct;
        if (!clean.contains(":")) {
            ShopDefinition sc = SHOPS.get("scriptcraft:" + clean);
            if (sc != null) return sc;
            String suf = ":" + clean;
            for (var e : SHOPS.entrySet()) {
                if (e.getKey().endsWith(suf)) return e.getValue();
            }
        }
        return null;
    }

    public static void openShop(ServerPlayer player, String shopId) {
        openShop(player, shopId, 0);
    }

    public static void openShop(ServerPlayer player, String shopId, int page) {
        ShopDefinition shop = byId(shopId);
        if (player == null || shop == null) return;

        int totalPages = Math.max(1, (shop.offers().size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        int curPage = Math.max(0, Math.min(page, totalPages - 1));
        double balance = getBalance(player, shop);
        String balStr = formatNum(balance);

        int pw = 340;
        int ph = 228;
        List<ScreenElement> els = new ArrayList<>();

        // 1. Фон NanoVG-окна магазина + заголовок + баланс
        String cardMeta = ScreenMeta.pack("shop_bg", false, "", false, "", "r=9;bg2=0xFA0C1220;bc=0xFF3A4F70;bw=1;sh=8", "");
        els.add(new ImageElement(new Layout(0, 0, pw, ph, Anchor.CENTER, 0xFA141D2E, 0), "", 0, 0, cardMeta));
        String hdrMeta = ScreenMeta.pack("shop_hdr", false, "", false, "", "r=8;bc=0xFF283752;bw=1", "");
        els.add(new ImageElement(new Layout(0, -ph / 2 + 15, pw - 2, 28, Anchor.CENTER, 0xFF1A253A, 1), "", 0, 0, hdrMeta));

        els.add(new TextElement(new Layout(-pw / 2 + 12, -ph / 2 + 11, 190, 12, Anchor.CENTER, 0xFFF0B85B, 2),
                shop.title(), true, ""));

        String balLabel = "&7Баланс: &f" + balStr + " " + shop.currencyName();
        els.add(new TextElement(new Layout(pw / 2 - 120, -ph / 2 + 11, 92, 12, Anchor.CENTER, 0xFFE8EDF5, 2),
                balLabel, true, ""));

        // Кнопка закрытия
        String closeMeta = ScreenMeta.pack("shop_close", false, "Закрыть", false, "", "r=4;bc=0xFFE56B6F;bw=1", "close");
        els.add(new ButtonElement(new Layout(pw / 2 - 15, -ph / 2 + 15, 18, 16, Anchor.CENTER, 0xCC3B1A22, 3), "✕", closeMeta));

        // 2. Карточки товаров (2 колонки × 3 строки = 6 на страницу)
        int startIdx = curPage * ITEMS_PER_PAGE;
        int endIdx = Math.min(shop.offers().size(), startIdx + ITEMS_PER_PAGE);
        int colW = 156;
        int rowH = 52;
        int startX = -pw / 2 + 12 + colW / 2;
        int startY = -ph / 2 + 60;

        for (int i = startIdx; i < endIdx; i++) {
            ShopDefinition.Offer off = shop.offers().get(i);
            int local = i - startIdx;
            int col = local % 2;
            int row = local / 2;
            int cx = startX + col * (colW + 8);
            int cy = startY + row * (rowH + 6);

            String boxMeta = ScreenMeta.pack("offer_bg_" + i, false, "", false, "", "r=6;bc=0xFF2B3A54;bw=1", "");
            els.add(new ImageElement(new Layout(cx, cy, colW, rowH, Anchor.CENTER, 0xEE182336, 2), "", 0, 0, boxMeta));

            // Реальный слот предмета слева
            els.add(new SlotElement(new Layout(cx - colW / 2 + 16, cy - 4, 22, 22, Anchor.CENTER, 0xFFFFFFFF, 3),
                    SlotElement.Content.ITEM, off.item(), off.count(), true, ""));

            // Название и описание
            String itemName = !off.customName().isEmpty() ? off.customName() : shortItemName(off.item());
            els.add(new TextElement(new Layout(cx - colW / 2 + 32, cy - 19, colW - 38, 10, Anchor.CENTER, 0xFFE8EDF5, 3),
                    itemName, true, ""));
            if (!off.lore().isEmpty()) {
                String firstLore = off.lore().split("\\|")[0].strip();
                els.add(new TextElement(new Layout(cx - colW / 2 + 32, cy - 8, colW - 38, 9, Anchor.CENTER, 0xFF94A3B8, 3),
                        firstLore, false, ""));
            }

            // Кнопки Купить / Продать
            boolean hasBuy = off.buyPrice() > 0;
            boolean hasSell = off.sellPrice() > 0;
            int btnY = cy + 14;
            if (hasBuy && hasSell) {
                String buyAct = ScreenMeta.pack("buy_" + i, false, "Купить ×" + off.count(), true, "", "r=4;bc=0xFF4CC38A;bw=1",
                        "fn:__sc_shop:buy:" + shop.id() + ":" + i + ":" + curPage);
                els.add(new ButtonElement(new Layout(cx - 20, btnY, 70, 15, Anchor.CENTER, 0xCC1E4B39, 4),
                        "&a" + formatNum(off.buyPrice()) + " " + shop.currencyName(), buyAct));

                String sellAct = ScreenMeta.pack("sell_" + i, false, "Продать ×" + off.count(), true, "", "r=4;bc=0xFFF0B85B;bw=1",
                        "fn:__sc_shop:sell:" + shop.id() + ":" + i + ":" + curPage);
                els.add(new ButtonElement(new Layout(cx + 46, btnY, 54, 15, Anchor.CENTER, 0xCC4A391C, 4),
                        "&e+" + formatNum(off.sellPrice()), sellAct));
            } else if (hasBuy) {
                String buyAct = ScreenMeta.pack("buy_" + i, false, "Купить ×" + off.count(), true, "", "r=4;bc=0xFF4CC38A;bw=1",
                        "fn:__sc_shop:buy:" + shop.id() + ":" + i + ":" + curPage);
                els.add(new ButtonElement(new Layout(cx + 12, btnY, 118, 15, Anchor.CENTER, 0xCC1E4B39, 4),
                        "&aКупить · " + formatNum(off.buyPrice()) + " " + shop.currencyName(), buyAct));
            } else if (hasSell) {
                String sellAct = ScreenMeta.pack("sell_" + i, false, "Продать ×" + off.count(), true, "", "r=4;bc=0xFFF0B85B;bw=1",
                        "fn:__sc_shop:sell:" + shop.id() + ":" + i + ":" + curPage);
                els.add(new ButtonElement(new Layout(cx + 12, btnY, 118, 15, Anchor.CENTER, 0xCC4A391C, 4),
                        "&eПродать · +" + formatNum(off.sellPrice()) + " " + shop.currencyName(), sellAct));
            }
        }

        // 3. Пагинация снизу
        if (totalPages > 1) {
            int py = ph / 2 - 14;
            if (curPage > 0) {
                String prevAct = ScreenMeta.pack("shop_prev", false, "", true, "", "r=4",
                        "fn:__sc_shop:page:" + shop.id() + ":0:" + (curPage - 1));
                els.add(new ButtonElement(new Layout(-48, py, 24, 15, Anchor.CENTER, 0xFF1E293B, 4), "◀", prevAct));
            }
            els.add(new TextElement(new Layout(0, py - 4, 54, 10, Anchor.CENTER, 0xFF94A3B8, 4),
                    (curPage + 1) + " / " + totalPages, false, ""));
            if (curPage + 1 < totalPages) {
                String nextAct = ScreenMeta.pack("shop_next", false, "", true, "", "r=4",
                        "fn:__sc_shop:page:" + shop.id() + ":0:" + (curPage + 1));
                els.add(new ButtonElement(new Layout(48, py, 24, 15, Anchor.CENTER, 0xFF1E293B, 4), "▶", nextAct));
            }
        }

        ScreenManager.open(player, "shop:" + shop.id(), els, true, ScreenAnim.NONE);
    }

    /** Обрабатывает клик кнопки из магазина (__sc_shop:buy|sell|page:<shopId>:<offerIdx>:<page>). */
    public static void handleAction(ServerPlayer player, String rawAction) {
        if (player == null || rawAction == null || !rawAction.startsWith("__sc_shop:")) return;
        String[] parts = rawAction.split(":");
        if (parts.length < 5) return;
        String op = parts[1];
        String shopId = parts[2];
        int idx;
        int page;
        try {
            idx = Integer.parseInt(parts[3]);
            page = Integer.parseInt(parts[4]);
        } catch (NumberFormatException e) {
            return;
        }
        ShopDefinition shop = byId(shopId);
        if (shop == null) return;

        if ("page".equals(op)) {
            openShop(player, shop.id(), page);
            return;
        }
        if (idx < 0 || idx >= shop.offers().size()) return;
        ShopDefinition.Offer off = shop.offers().get(idx);

        if (!off.permission().isEmpty() && !Boolean.TRUE.equals(LuckPermsLink.check(player, off.permission())) && !player.hasPermissions(2)) {
            player.displayClientMessage(TextFormat.format("&cНет доступа к этому товару!"), true);
            return;
        }

        if ("buy".equals(op) && off.buyPrice() > 0) {
            double bal = getBalance(player, shop);
            if (bal < off.buyPrice()) {
                player.displayClientMessage(TextFormat.format(
                        "&cНедостаточно средств! Нужно &e" + formatNum(off.buyPrice()) + " " + shop.currencyName()), true);
                return;
            }
            ItemStack item = LootTableManager.resolveItemStack(off.item(), off.count(), off.customName(), off.lore());
            if (item.isEmpty()) return;
            if (!changeBalance(player, shop, -off.buyPrice())) return;
            if (!player.getInventory().add(item)) {
                player.drop(item, false);
            }
            player.displayClientMessage(TextFormat.format(
                    "&aКуплено: &f" + (!off.customName().isEmpty() ? off.customName() : shortItemName(off.item())) + " &7×" + off.count()), true);
            openShop(player, shop.id(), page);
        } else if ("sell".equals(op) && off.sellPrice() > 0) {
            ItemStack sample = LootTableManager.resolveItemStack(off.item(), 1, "", "");
            if (sample.isEmpty()) return;
            int found = countItem(player, sample);
            if (found < off.count()) {
                player.displayClientMessage(TextFormat.format(
                        "&cНужно хотя бы &f×" + off.count() + " &cдля продажи"), true);
                return;
            }
            removeItem(player, sample, off.count());
            changeBalance(player, shop, off.sellPrice());
            player.displayClientMessage(TextFormat.format(
                    "&eПродано ×" + off.count() + " за &a+" + formatNum(off.sellPrice()) + " " + shop.currencyName()), true);
            openShop(player, shop.id(), page);
        }
    }

    private static String resolveVarKey(ServerPlayer p, ShopDefinition shop) {
        String raw = shop.currency().substring(1, shop.currency().length() - 1);
        return raw.replace("%player%", p.getGameProfile().getName())
                .replace("%uuid%", p.getUUID().toString());
    }

    private static double getBalance(ServerPlayer p, ShopDefinition shop) {
        if (shop.isVariableCurrency()) {
            Object v = VariableStore.get(resolveVarKey(p, shop));
            if (v instanceof Number n) return n.doubleValue();
            if (v != null) {
                try { return Double.parseDouble(String.valueOf(v).strip()); } catch (Exception ignored) {}
            }
            return 0.0;
        }
        ItemStack cur = LootTableManager.resolveItemStack(shop.currency(), 1, "", "");
        return cur.isEmpty() ? 0.0 : countItem(p, cur);
    }

    private static boolean changeBalance(ServerPlayer p, ShopDefinition shop, double delta) {
        if (shop.isVariableCurrency()) {
            String key = resolveVarKey(p, shop);
            double next = Math.max(0.0, getBalance(p, shop) + delta);
            VariableStore.set(key, next);
            return true;
        }
        ItemStack cur = LootTableManager.resolveItemStack(shop.currency(), 1, "", "");
        if (cur.isEmpty()) return false;
        int amt = (int) Math.round(Math.abs(delta));
        if (delta < 0) {
            if (countItem(p, cur) < amt) return false;
            removeItem(p, cur, amt);
        } else if (amt > 0) {
            int rem = amt;
            while (rem > 0) {
                int part = Math.min(64, rem);
                ItemStack st = cur.copy();
                st.setCount(part);
                if (!p.getInventory().add(st)) p.drop(st, false);
                rem -= part;
            }
        }
        return true;
    }

    private static int countItem(ServerPlayer p, ItemStack sample) {
        int total = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (!st.isEmpty() && st.getItem() == sample.getItem()) total += st.getCount();
        }
        return total;
    }

    private static void removeItem(ServerPlayer p, ItemStack sample, int count) {
        int rem = count;
        for (int i = 0; i < p.getInventory().getContainerSize() && rem > 0; i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (!st.isEmpty() && st.getItem() == sample.getItem()) {
                int take = Math.min(rem, st.getCount());
                st.shrink(take);
                rem -= take;
            }
        }
    }

    private static String shortItemName(String id) {
        int c = id.indexOf(':');
        return c >= 0 ? id.substring(c + 1).replace('_', ' ') : id.replace('_', ' ');
    }

    private static String formatNum(double v) {
        if (Math.abs(v - Math.round(v)) < 0.005) return Long.toString(Math.round(v));
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
