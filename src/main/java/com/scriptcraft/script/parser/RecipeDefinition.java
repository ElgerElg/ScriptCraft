package com.scriptcraft.script.parser;

import java.util.List;
import java.util.Map;

/**
 * Кастомный рецепт из структуры {@code define recipe <id>:} (поддерживает горячий {@code /sc reload} без рестарта!).
 * type: shaped (сетка 1x1..3x3), shapeless (бесформенный), smelting, blasting, smoking, campfire, stonecutting.
 */
public record RecipeDefinition(
        String id,
        String type,
        String resultItem,
        int resultCount,
        List<String> shape,
        Map<Character, String> keys,
        List<String> ingredients,
        float experience,
        int cookingTime
) {
    public static final String SHAPED = "shaped";
    public static final String SHAPELESS = "shapeless";
    public static final String SMELTING = "smelting";
    public static final String BLASTING = "blasting";
    public static final String SMOKING = "smoking";
    public static final String CAMPFIRE = "campfire";
    public static final String STONECUTTING = "stonecutting";
}
