package com.scriptcraft.world;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.mixin.RecipeManagerAccessor;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.script.parser.RecipeDefinition;
import net.minecraft.core.NonNullList;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Горячая регистрация и перезагрузка кастомных рецептов (define recipe) напрямую в RecipeManager
 * с мгновенной отправкой ClientboundUpdateRecipesPacket всем онлайн-игрокам (книга рецептов и JEI обновляются сразу!).
 */
public final class DynamicRecipeManager {
    private static final Set<ResourceLocation> INJECTED_IDS = new HashSet<>();

    private DynamicRecipeManager() {
    }

    public static void apply(@Nullable MinecraftServer server, Collection<RecipeDefinition> definitions) {
        if (server == null) {
            return;
        }
        RecipeManager manager = server.getRecipeManager();
        RecipeManagerAccessor acc = (RecipeManagerAccessor) manager;

        Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> mutableByType = new HashMap<>();
        for (var e : acc.scriptcraft$getRecipes().entrySet()) {
            Map<ResourceLocation, Recipe<?>> inner = new HashMap<>(e.getValue());
            inner.keySet().removeAll(INJECTED_IDS);
            mutableByType.put(e.getKey(), inner);
        }
        Map<ResourceLocation, Recipe<?>> mutableByName = new HashMap<>(acc.scriptcraft$getByName());
        mutableByName.keySet().removeAll(INJECTED_IDS);
        INJECTED_IDS.clear();

        for (RecipeDefinition def : definitions) {
            try {
                Recipe<?> built = buildRecipe(def);
                if (built != null) {
                    ResourceLocation id = built.getId();
                    mutableByType.computeIfAbsent(built.getType(), k -> new HashMap<>()).put(id, built);
                    mutableByName.put(id, built);
                    INJECTED_IDS.add(id);
                }
            } catch (Exception e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось собрать define recipe '{}': {}", def.id(), e.toString());
            }
        }

        acc.scriptcraft$setRecipes(mutableByType);
        acc.scriptcraft$setByName(mutableByName);

        if (!server.getPlayerList().getPlayers().isEmpty()) {
            ClientboundUpdateRecipesPacket pkt = new ClientboundUpdateRecipesPacket(manager.getRecipes());
            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                sp.connection.send(pkt);
            }
        }
    }

    public static void onServerStopped() {
        INJECTED_IDS.clear();
    }

    @Nullable
    private static Recipe<?> buildRecipe(RecipeDefinition def) {
        ResourceLocation id = def.id().contains(":")
                ? ResourceLocation.tryParse(def.id().toLowerCase(Locale.ROOT))
                : new ResourceLocation(ScriptCraft.MODID, def.id().toLowerCase(Locale.ROOT));
        if (id == null) return null;

        Item resItem = resolveItem(def.resultItem());
        if (resItem == null || resItem == Items.AIR) {
            return null;
        }
        ItemStack result = new ItemStack(resItem, Math.max(1, Math.min(64, def.resultCount())));

        return switch (def.type()) {
            case RecipeDefinition.SHAPELESS -> {
                NonNullList<Ingredient> list = NonNullList.create();
                for (String ingRaw : def.ingredients()) {
                    Ingredient ing = parseIngredient(ingRaw);
                    if (!ing.isEmpty()) {
                        list.add(ing);
                    }
                }
                if (list.isEmpty()) yield null;
                yield new ShapelessRecipe(id, "", CraftingBookCategory.MISC, result, list);
            }
            case RecipeDefinition.SMELTING -> {
                Ingredient in = def.ingredients().isEmpty() ? Ingredient.EMPTY : parseIngredient(def.ingredients().get(0));
                if (in.isEmpty()) yield null;
                yield new SmeltingRecipe(id, "", CookingBookCategory.MISC, in, result,
                        def.experience(), def.cookingTime() > 0 ? def.cookingTime() : 200);
            }
            case RecipeDefinition.BLASTING -> {
                Ingredient in = def.ingredients().isEmpty() ? Ingredient.EMPTY : parseIngredient(def.ingredients().get(0));
                if (in.isEmpty()) yield null;
                yield new BlastingRecipe(id, "", CookingBookCategory.MISC, in, result,
                        def.experience(), def.cookingTime() > 0 ? def.cookingTime() : 100);
            }
            case RecipeDefinition.SMOKING -> {
                Ingredient in = def.ingredients().isEmpty() ? Ingredient.EMPTY : parseIngredient(def.ingredients().get(0));
                if (in.isEmpty()) yield null;
                yield new SmokingRecipe(id, "", CookingBookCategory.FOOD, in, result,
                        def.experience(), def.cookingTime() > 0 ? def.cookingTime() : 100);
            }
            case RecipeDefinition.CAMPFIRE -> {
                Ingredient in = def.ingredients().isEmpty() ? Ingredient.EMPTY : parseIngredient(def.ingredients().get(0));
                if (in.isEmpty()) yield null;
                yield new CampfireCookingRecipe(id, "", CookingBookCategory.FOOD, in, result,
                        def.experience(), def.cookingTime() > 0 ? def.cookingTime() : 600);
            }
            case RecipeDefinition.STONECUTTING -> {
                Ingredient in = def.ingredients().isEmpty() ? Ingredient.EMPTY : parseIngredient(def.ingredients().get(0));
                if (in.isEmpty()) yield null;
                yield new StonecutterRecipe(id, "", in, result);
            }
            default -> {
                // SHAPED (1..3 строки по 1..3 символа)
                if (def.shape().isEmpty()) yield null;
                int h = Math.min(3, def.shape().size());
                int w = 0;
                for (int r = 0; r < h; r++) {
                    w = Math.max(w, Math.min(3, def.shape().get(r).length()));
                }
                if (w <= 0) yield null;
                NonNullList<Ingredient> grid = NonNullList.withSize(w * h, Ingredient.EMPTY);
                boolean anyNonEmpty = false;
                for (int r = 0; r < h; r++) {
                    String row = def.shape().get(r);
                    for (int c = 0; c < w; c++) {
                        char ch = c < row.length() ? row.charAt(c) : ' ';
                        if (ch != ' ' && ch != '_' && ch != '.') {
                            String itemSpec = def.keys().get(ch);
                            if (itemSpec != null) {
                                Ingredient ing = parseIngredient(itemSpec);
                                if (!ing.isEmpty()) {
                                    grid.set(r * w + c, ing);
                                    anyNonEmpty = true;
                                }
                            }
                        }
                    }
                }
                if (!anyNonEmpty) yield null;
                yield new ShapedRecipe(id, "", CraftingBookCategory.MISC, w, h, grid, result);
            }
        };
    }

    private static Ingredient parseIngredient(String raw) {
        if (raw == null || raw.isBlank()) return Ingredient.EMPTY;
        String[] alts = raw.split("\\|");
        java.util.List<ItemStack> stacks = new java.util.ArrayList<>();
        for (String alt : alts) {
            Item item = resolveItem(alt.strip());
            if (item != null && item != Items.AIR) {
                stacks.add(new ItemStack(item));
            }
        }
        return stacks.isEmpty() ? Ingredient.EMPTY : Ingredient.of(stacks.stream());
    }

    @Nullable
    private static Item resolveItem(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.replace("\"", "").strip();
        Item bound = Bindings.current().resolveItem(clean);
        if (bound != null && bound != Items.AIR) {
            return bound;
        }
        ResourceLocation rl = clean.contains(":")
                ? ResourceLocation.tryParse(clean.toLowerCase(Locale.ROOT))
                : new ResourceLocation("minecraft", clean.toLowerCase(Locale.ROOT));
        return rl == null ? null : ForgeRegistries.ITEMS.getValue(rl);
    }
}
