package com.scriptcraft.script.parser;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;

/**
 * Предмет, еда/напиток, яйцо призыва, инструмент, зажимаемый предмет или 3D-броня
 * из "define item <id>:" / "define armor <id>:".
 */
public record ItemDefinition(String id, @Nullable String displayName, int stackSize, boolean fireResistant, String rarity,
                             String type, int nutrition, float saturation, boolean alwaysEat, String tier, int durability,
                             int defense, float toughness,
                             String geoModel, String geoTexture, String geoAnimation,
                             String idleAnimation, float geoScale,
                             @Nullable String lore, boolean glow, float customDamage,
                             int useDuration, @Nullable String returnItem, int cooldownTicks,
                             float healAmount, @Nullable String consumeEffects,
                             String useAnim, boolean hold,
                             @Nullable String holdGeoAnim, String holdGeoView,
                             @Nullable String holdPlayerAnim, String holdPlayerView,
                             @Nullable String releaseGeoAnim, @Nullable String releasePlayerAnim,
                             @Nullable String spawnEntity, int eggPrimaryColor, int eggSecondaryColor,
                             @Nullable String creativeTab,
                             int lightColor, float lightRadius, float lightIntensity) {
    public ItemDefinition(String id, @Nullable String displayName, int stackSize, boolean fireResistant, String rarity,
                          String type, int nutrition, float saturation, boolean alwaysEat, String tier, int durability,
                          int defense, float toughness,
                          String geoModel, String geoTexture, String geoAnimation,
                          String idleAnimation, float geoScale,
                          @Nullable String lore, boolean glow, float customDamage,
                          int useDuration, @Nullable String returnItem, int cooldownTicks,
                          float healAmount, @Nullable String consumeEffects,
                          String useAnim, boolean hold,
                          @Nullable String holdGeoAnim, String holdGeoView,
                          @Nullable String holdPlayerAnim, String holdPlayerView,
                          @Nullable String releaseGeoAnim, @Nullable String releasePlayerAnim,
                          @Nullable String spawnEntity, int eggPrimaryColor, int eggSecondaryColor,
                          @Nullable String creativeTab) {
        this(id, displayName, stackSize, fireResistant, rarity, type, nutrition, saturation, alwaysEat, tier, durability,
                defense, toughness, geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow, customDamage,
                useDuration, returnItem, cooldownTicks, healAmount, consumeEffects, useAnim, hold,
                holdGeoAnim, holdGeoView, holdPlayerAnim, holdPlayerView, releaseGeoAnim, releasePlayerAnim,
                spawnEntity, eggPrimaryColor, eggSecondaryColor, creativeTab, 0, 0f, 1.0f);
    }

    public float effectiveLightRadius() {
        return lightRadius > 0.1f ? Math.max(1f, Math.min(20f, lightRadius)) : 10f;
    }

    public float effectiveLightIntensity() {
        return lightIntensity <= 0.01f ? 1.0f : Math.max(0.1f, Math.min(2.0f, lightIntensity));
    }
    public static final Set<String> TYPES = Set.of(
            "item", "food", "drink", "spawn_egg",
            "sword", "pickaxe", "axe", "shovel", "hoe", "fishing_rod", "shears",
            "helmet", "chestplate", "leggings", "boots");

    public static final String VIEW_ALL = "all";
    public static final String VIEW_FIRST_PERSON = "first_person";
    public static final String VIEW_THIRD_PERSON = "third_person";

    public ItemDefinition(String id, @Nullable String displayName, int stackSize, boolean fireResistant, String rarity,
                          String type, int nutrition, float saturation, boolean alwaysEat, String tier, int durability) {
        this(id, displayName, stackSize, fireResistant, rarity, type, nutrition, saturation, alwaysEat, tier, durability,
                0, 0f, "", "", "", "idle", 1.0f, null, false, -1f,
                0, null, 0, 0f, null, "", false, null, VIEW_ALL, null, VIEW_THIRD_PERSON, null, null, null, 0x1E293B, 0x38BDF8, null);
    }

    public ItemDefinition(String id, @Nullable String displayName, int stackSize, boolean fireResistant, String rarity,
                          String type, int nutrition, float saturation, boolean alwaysEat, String tier, int durability,
                          int defense, float toughness,
                          String geoModel, String geoTexture, String geoAnimation,
                          String idleAnimation, float geoScale) {
        this(id, displayName, stackSize, fireResistant, rarity, type, nutrition, saturation, alwaysEat, tier, durability,
                defense, toughness, geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, null, false, -1f,
                0, null, 0, 0f, null, "", false, null, VIEW_ALL, null, VIEW_THIRD_PERSON, null, null, null, 0x1E293B, 0x38BDF8, null);
    }

    public ItemDefinition(String id, @Nullable String displayName, int stackSize, boolean fireResistant, String rarity,
                          String type, int nutrition, float saturation, boolean alwaysEat, String tier, int durability,
                          int defense, float toughness,
                          String geoModel, String geoTexture, String geoAnimation,
                          String idleAnimation, float geoScale,
                          @Nullable String lore, boolean glow, float customDamage) {
        this(id, displayName, stackSize, fireResistant, rarity, type, nutrition, saturation, alwaysEat, tier, durability,
                defense, toughness, geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow, customDamage,
                0, null, 0, 0f, null, "", false, null, VIEW_ALL, null, VIEW_THIRD_PERSON, null, null, null, 0x1E293B, 0x38BDF8, null);
    }

    public ItemDefinition(String id, @Nullable String displayName, int stackSize, boolean fireResistant, String rarity,
                          String type, int nutrition, float saturation, boolean alwaysEat, String tier, int durability,
                          int defense, float toughness,
                          String geoModel, String geoTexture, String geoAnimation,
                          String idleAnimation, float geoScale,
                          @Nullable String lore, boolean glow, float customDamage,
                          int useDuration, @Nullable String returnItem, int cooldownTicks,
                          float healAmount, @Nullable String consumeEffects,
                          String useAnim, boolean hold,
                          @Nullable String holdGeoAnim, String holdGeoView,
                          @Nullable String holdPlayerAnim, String holdPlayerView,
                          @Nullable String releaseGeoAnim, @Nullable String releasePlayerAnim,
                          @Nullable String spawnEntity, int eggPrimaryColor, int eggSecondaryColor) {
        this(id, displayName, stackSize, fireResistant, rarity, type, nutrition, saturation, alwaysEat, tier, durability,
                defense, toughness, geoModel, geoTexture, geoAnimation, idleAnimation, geoScale, lore, glow, customDamage,
                useDuration, returnItem, cooldownTicks, healAmount, consumeEffects, useAnim, hold,
                holdGeoAnim, holdGeoView, holdPlayerAnim, holdPlayerView, releaseGeoAnim, releasePlayerAnim,
                spawnEntity, eggPrimaryColor, eggSecondaryColor, null);
    }

    public boolean isGeo() {
        if (geoModel == null || geoModel.isBlank()) {
            return false;
        }
        String low = geoModel.trim().toLowerCase(Locale.ROOT);
        if (low.endsWith(".geo.json") || low.contains("geo/") || low.startsWith("geo:")) {
            return true;
        }
        return geoAnimation != null && !geoAnimation.isBlank();
    }

    /** Обычная (не-Geo) JSON-модель предмета, например "minecraft:item/diamond_sword" или "mymod:item/staff". */
    public String customModel() {
        if (isGeo() || geoModel == null || geoModel.isBlank()) {
            return "";
        }
        return normalizeModelRef(namespace(), geoModel, "item/");
    }

    public static String normalizeModelRef(String defaultNs, String raw, String defaultSubdir) {
        String s = raw.trim().replace('\\', '/');
        String ns = defaultNs;
        String body = s;
        int colon = s.indexOf(':');
        if (colon >= 0) {
            ns = s.substring(0, colon).trim();
            body = s.substring(colon + 1).trim();
        }
        if (body.startsWith("models/")) {
            body = body.substring("models/".length());
        }
        if (body.endsWith(".json")) {
            body = body.substring(0, body.length() - ".json".length());
        }
        if (!body.contains("/") && defaultSubdir != null && !defaultSubdir.isEmpty()) {
            body = defaultSubdir + body;
        }
        if (ns.isEmpty()) {
            ns = defaultNs;
        }
        return ns + ":" + body;
    }

    public boolean isArmor() {
        return armorSlot() != null;
    }

    @Nullable
    public EquipmentSlot armorSlot() {
        return switch (type) {
            case "helmet" -> EquipmentSlot.HEAD;
            case "chestplate" -> EquipmentSlot.CHEST;
            case "leggings" -> EquipmentSlot.LEGS;
            case "boots" -> EquipmentSlot.FEET;
            default -> null;
        };
    }

    public String namespace() {
        return id.substring(0, id.indexOf(':'));
    }

    public String path() {
        return id.substring(id.indexOf(':') + 1);
    }

    public int clampedStackSize() {
        if (isArmor()) {
            return 1;
        }
        return Math.max(1, Math.min(64, stackSize));
    }

    public Rarity rarityValue() {
        return switch (rarity) {
            case "uncommon" -> Rarity.UNCOMMON;
            case "rare" -> Rarity.RARE;
            case "epic" -> Rarity.EPIC;
            default -> Rarity.COMMON;
        };
    }

    public boolean food() {
        return "food".equals(type);
    }

    public boolean drink() {
        return "drink".equals(type);
    }

    public boolean consumable() {
        return food() || drink();
    }

    public boolean spawnEgg() {
        return "spawn_egg".equals(type);
    }

    public boolean holdable() {
        if (consumable()) return false;
        if (hold) return true;
        if (holdGeoAnim != null && !holdGeoAnim.isBlank()) return true;
        if (holdPlayerAnim != null && !holdPlayerAnim.isBlank()) return true;
        return useAnim != null && !useAnim.isBlank() && !"none".equalsIgnoreCase(useAnim);
    }

    public int effectiveUseDuration() {
        if (useDuration > 0) {
            return useDuration;
        }
        if (consumable()) {
            return 32;
        }
        if (holdable()) {
            return 72000;
        }
        return 0;
    }

    public UseAnim effectiveUseAnim() {
        if (useAnim != null && !useAnim.isBlank()) {
            return switch (useAnim.toLowerCase(Locale.ROOT)) {
                case "eat", "food" -> UseAnim.EAT;
                case "drink" -> UseAnim.DRINK;
                case "block", "shield" -> UseAnim.BLOCK;
                case "bow" -> UseAnim.BOW;
                case "spear", "trident", "throw" -> UseAnim.SPEAR;
                case "crossbow" -> UseAnim.CROSSBOW;
                case "spyglass", "scope", "zoom" -> UseAnim.SPYGLASS;
                case "toot_horn", "horn" -> UseAnim.TOOT_HORN;
                case "brush" -> UseAnim.BRUSH;
                default -> UseAnim.NONE;
            };
        }
        if (drink()) return UseAnim.DRINK;
        if (food()) return UseAnim.EAT;
        return UseAnim.NONE;
    }

    public static String parseViewMode(@Nullable String raw, String def) {
        if (raw == null || raw.isBlank()) return def;
        return switch (raw.replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_')) {
            case "first_person", "first", "fp", "1p", "self" -> VIEW_FIRST_PERSON;
            case "third_person", "third", "tp", "3p", "others", "world" -> VIEW_THIRD_PERSON;
            case "all", "both", "any", "true" -> VIEW_ALL;
            default -> def;
        };
    }

    public static int viewModeCode(String view) {
        if (VIEW_FIRST_PERSON.equals(view)) return 2;
        if (VIEW_ALL.equals(view)) return 1;
        return 0; // third_person
    }

    public boolean fishingRod() {
        return "fishing_rod".equals(type);
    }

    public boolean digger() {
        return switch (type) {
            case "sword", "pickaxe", "axe", "shovel", "hoe" -> true;
            default -> false;
        };
    }

    public boolean wearableTool() {
        return digger() || fishingRod() || "shears".equals(type) || isArmor();
    }

    public Tiers tierValue() {
        return switch (tier) {
            case "wood", "wooden" -> Tiers.WOOD;
            case "stone" -> Tiers.STONE;
            case "gold", "golden" -> Tiers.GOLD;
            case "diamond" -> Tiers.DIAMOND;
            case "netherite" -> Tiers.NETHERITE;
            default -> Tiers.IRON;
        };
    }

    public boolean hasWeaponStats() {
        return digger() || customDamage >= 0f;
    }

    public double attackDamage() {
        if (customDamage >= 0f) {
            return Math.max(0.0, customDamage - 1.0);
        }
        double bonus = tierValue().getAttackDamageBonus();
        return switch (type) {
            case "sword" -> bonus + 3;
            case "axe" -> bonus + 6;
            case "shovel" -> bonus + 1.5;
            case "pickaxe" -> bonus + 1;
            case "hoe" -> bonus - 2;
            default -> 0;
        };
    }

    public double attackSpeed() {
        return switch (type) {
            case "sword" -> -2.4;
            case "axe" -> -3.1;
            case "shovel" -> -3.0;
            case "pickaxe" -> -2.8;
            case "hoe" -> switch (tier) {
                case "wood", "wooden", "gold", "golden" -> -3.0;
                case "stone" -> -2.0;
                case "diamond" -> 0;
                case "netherite" -> 0;
                default -> -1.0;
            };
            default -> customDamage >= 0f ? -2.0 : 0;
        };
    }

    public int blockWear() {
        return "sword".equals(type) ? 2 : 1;
    }

    public boolean digs(BlockState state) {
        return switch (type) {
            case "pickaxe" -> state.is(BlockTags.MINEABLE_WITH_PICKAXE);
            case "axe" -> state.is(BlockTags.MINEABLE_WITH_AXE);
            case "shovel" -> state.is(BlockTags.MINEABLE_WITH_SHOVEL);
            case "hoe" -> state.is(BlockTags.MINEABLE_WITH_HOE);
            case "sword" -> state.is(BlockTags.SWORD_EFFICIENT);
            case "shears" -> state.is(BlockTags.WOOL) || state.is(BlockTags.LEAVES)
                    || state.is(BlockTags.WOOL_CARPETS) || state.is(Blocks.COBWEB);
            default -> false;
        };
    }

    public float destroySpeed(BlockState state) {
        if (!digs(state)) {
            return 1f;
        }
        if ("sword".equals(type)) {
            return 15f;
        }
        if ("shears".equals(type)) {
            return state.is(BlockTags.WOOL) ? 5f : 15f;
        }
        return tierValue().getSpeed();
    }

    public static int defaultDefense(String type, String tier) {
        return switch (type) {
            case "helmet" -> switch (tier) {
                case "wood" -> 1;
                case "gold", "stone" -> 2;
                case "diamond", "netherite" -> 3;
                default -> 2;
            };
            case "chestplate" -> switch (tier) {
                case "wood" -> 3;
                case "gold", "stone" -> 5;
                case "diamond", "netherite" -> 8;
                default -> 6;
            };
            case "leggings" -> switch (tier) {
                case "wood" -> 2;
                case "gold" -> 3;
                case "stone" -> 4;
                case "diamond", "netherite" -> 6;
                default -> 5;
            };
            case "boots" -> switch (tier) {
                case "wood", "gold", "stone" -> 1;
                case "diamond", "netherite" -> 3;
                default -> 2;
            };
            default -> 0;
        };
    }

    public static int defaultDurability(String type, String tier) {
        if ("fishing_rod".equals(type)) {
            return 64;
        }
        if ("shears".equals(type)) {
            return 238;
        }
        if (switch (type) {
            case "helmet", "chestplate", "leggings", "boots" -> true;
            default -> false;
        }) {
            int base = switch (type) {
                case "helmet" -> 11;
                case "chestplate" -> 16;
                case "leggings" -> 15;
                default -> 13;
            };
            int mul = switch (tier) {
                case "wood", "wooden" -> 5;
                case "gold", "golden" -> 7;
                case "stone" -> 15;
                case "diamond" -> 33;
                case "netherite" -> 37;
                default -> 15;
            };
            return base * mul;
        }
        if (switch (type) {
            case "sword", "pickaxe", "axe", "shovel", "hoe" -> true;
            default -> false;
        }) {
            return switch (tier) {
                case "wood", "wooden" -> 59;
                case "stone" -> 131;
                case "gold", "golden" -> 32;
                case "diamond" -> 1561;
                case "netherite" -> 2031;
                default -> 250;
            };
        }
        return 0;
    }

    @Nullable
    public static String normalizeType(String raw) {
        String v = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        return switch (v) {
            case "item", "normal", "basic", "weapon", "gun", "prop" -> "item";
            case "food", "eat", "edible" -> "food";
            case "drink", "beverage", "potion", "liquid" -> "drink";
            case "spawn_egg", "egg", "spawnegg" -> "spawn_egg";
            case "sword" -> "sword";
            case "pickaxe", "pick" -> "pickaxe";
            case "axe" -> "axe";
            case "shovel", "spade" -> "shovel";
            case "hoe" -> "hoe";
            case "fishing_rod", "fishing", "rod" -> "fishing_rod";
            case "shears", "shear", "scissors" -> "shears";
            case "helmet", "head", "hat", "mask", "visor" -> "helmet";
            case "chestplate", "chest", "vest", "jacket", "body", "torso", "wings", "backpack" -> "chestplate";
            case "leggings", "legs", "pants" -> "leggings";
            case "boots", "feet", "shoes" -> "boots";
            default -> null;
        };
    }

    @Nullable
    public static String normalizeTier(String raw) {
        String v = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT);
        return switch (v) {
            case "wood", "wooden", "leather" -> "wood";
            case "stone", "chain", "chainmail" -> "stone";
            case "iron" -> "iron";
            case "gold", "golden" -> "gold";
            case "diamond" -> "diamond";
            case "netherite" -> "netherite";
            default -> null;
        };
    }
}
