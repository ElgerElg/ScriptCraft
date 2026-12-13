package com.scriptcraft.script.parser;

import java.util.List;
import java.util.Locale;

/**
 * Объявление таблицы лута через {@code define loot <id>:} (v1.4.3).
 * Используется эффектами {@code give loot "<id>" to <игрок>}, {@code drop loot "<id>" at <лок>}
 * и {@code fill chest at <лок> with loot "<id>"}.
 */
public record LootTableDefinition(
        String id,
        int rollsMin,
        int rollsMax,
        int bonusRolls,
        List<Entry> entries
) {
    public record Entry(
            String item,
            int minCount,
            int maxCount,
            int weight,
            float chance,
            String customName,
            String lore
    ) {
        public Entry {
            item = item == null ? "minecraft:stone" : item.strip();
            minCount = Math.max(1, minCount);
            maxCount = Math.max(minCount, maxCount);
            weight = Math.max(1, weight);
            chance = Math.max(0.001f, Math.min(1.0f, chance));
            customName = customName == null ? "" : customName;
            lore = lore == null ? "" : lore;
        }
    }

    public LootTableDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        rollsMin = Math.max(1, rollsMin);
        rollsMax = Math.max(rollsMin, rollsMax);
        bonusRolls = Math.max(0, bonusRolls);
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}
