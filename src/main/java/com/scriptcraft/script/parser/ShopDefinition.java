package com.scriptcraft.script.parser;

import java.util.List;
import java.util.Locale;

/**
 * Объявление магазина через {@code define shop <id>:} (v1.4.3).
 * Открывается в игре командой скрипта {@code open shop "<id>" for <игрок>} в виде готового
 * интерактивного NanoVG-экрана покупки и продажи за переменную ({@code {coins::%player%}}) или предмет.
 */
public record ShopDefinition(
        String id,
        String title,
        String currency,     // "{coins::%player%}" ИЛИ ID предмета "minecraft:emerald"
        String currencyName, // "&e$" или "&aИзумр."
        List<Offer> offers
) {
    public record Offer(
            String item,
            int count,
            double buyPrice,
            double sellPrice,
            String customName,
            String lore,
            String permission
    ) {
        public Offer {
            item = item == null ? "minecraft:stone" : item.strip();
            count = Math.max(1, Math.min(64, count));
            buyPrice = Math.max(0.0, buyPrice);
            sellPrice = Math.max(0.0, sellPrice);
            customName = customName == null ? "" : customName;
            lore = lore == null ? "" : lore;
            permission = permission == null ? "" : permission.strip();
        }
    }

    public ShopDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        title = (title == null || title.isBlank()) ? ("&6" + id) : title;
        currency = (currency == null || currency.isBlank()) ? "{coins::%player%}" : currency.strip();
        currencyName = (currencyName == null || currencyName.isBlank()) ? "&e$" : currencyName;
        offers = offers == null ? List.of() : List.copyOf(offers);
    }

    public boolean isVariableCurrency() {
        return currency.startsWith("{") && currency.endsWith("}");
    }
}
