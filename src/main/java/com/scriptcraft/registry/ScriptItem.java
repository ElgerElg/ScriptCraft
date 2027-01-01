package com.scriptcraft.registry;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.network.GeoSyncPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.PlayerAnimPacket;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.EntityDefinition;
import com.scriptcraft.script.parser.ItemDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.common.TierSortingRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Общая основа предметов из скриптов: слотов пула ({@link PoolItem}) и настоящих ({@link RealItem}).
 * Поддерживает еду, напитки (type: drink), авто-возврат тары (return_item), лечение/эффекты/кулдаун,
 * яйца призыва (type: spawn_egg — для GeckoLib мобов и ванильных сущностей), а также зажатие ПКМ
 * с одновременными анимациями Vanilla + GeckoLib + PlayerAnimator (с флагами вида от 1-го и 3-го лица).
 */
public abstract class ScriptItem extends Item {
    private static final java.util.UUID[] ARMOR_UUIDS = {
            java.util.UUID.fromString("845DB27C-C624-495F-8C9F-6020A9A58B6B"),
            java.util.UUID.fromString("D8499B04-0E66-4726-AB29-64469D734E0D"),
            java.util.UUID.fromString("9F3D476D-C118-4544-8365-64846904B48E"),
            java.util.UUID.fromString("2AD3F246-FEE1-4E67-B886-69FD380BB150")
    };

    protected ScriptItem() {
        super(new Properties().stacksTo(64));
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> consumer) {
        consumer.accept(com.scriptcraft.client.geo.ScriptGeoItemRenderer.EXTENSIONS);
    }

    @Nullable
    @Override
    public EquipmentSlot getEquipmentSlot(ItemStack stack) {
        ItemDefinition def = definition();
        if (def != null && def.armorSlot() != null) {
            return def.armorSlot();
        }
        return super.getEquipmentSlot(stack);
    }

    @Nullable
    public abstract ItemDefinition definition();

    protected abstract Component unboundName();

    @Override
    public String getDescriptionId() {
        ItemDefinition def = definition();
        return def == null ? super.getDescriptionId() : "item." + def.namespace() + "." + def.path();
    }

    @Override
    public String getDescriptionId(ItemStack stack) {
        return getDescriptionId();
    }

    @Override
    public Component getName(ItemStack stack) {
        ItemDefinition def = definition();
        if (def == null) {
            return unboundName();
        }
        return def.displayName() != null
                ? com.scriptcraft.util.TextFormat.formatItemName(def.displayName())
                : Component.translatable(getDescriptionId());
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        ItemDefinition def = definition();
        if (def != null && def.lore() != null && !def.lore().isBlank()) {
            tooltip.addAll(com.scriptcraft.util.TextFormat.formatLore(def.lore()));
        }
        if (flag.isAdvanced() && def != null && this instanceof PoolItem) {
            tooltip.add(ScriptBlockItem.scriptIdLine(def.id()));
        }
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        ItemDefinition def = definition();
        return (def != null && def.glow()) || super.isFoil(stack);
    }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        ItemDefinition def = definition();
        return def == null ? 64 : def.clampedStackSize();
    }

    @Override
    public Rarity getRarity(ItemStack stack) {
        ItemDefinition def = definition();
        return def == null ? Rarity.COMMON : def.rarityValue();
    }

    @Override
    public boolean isFireResistant() {
        ItemDefinition def = definition();
        return def != null && def.fireResistant();
    }

    @Override
    public int getMaxDamage(ItemStack stack) {
        ItemDefinition def = definition();
        return def == null ? 0 : Math.max(0, def.durability());
    }

    @Override
    public boolean isDamageable(ItemStack stack) {
        return getMaxDamage(stack) > 0;
    }

    @Override
    public int getEnchantmentValue() {
        ItemDefinition def = definition();
        if (def == null || !def.wearableTool()) {
            return 0;
        }
        if (def.fishingRod() || "shears".equals(def.type())) {
            return 1;
        }
        return def.tierValue().getEnchantmentValue();
    }

    // ==================== ЕДА, НАПИТКИ И РАСХОДНИКИ ====================

    @Override
    public boolean isEdible() {
        ItemDefinition def = definition();
        return def != null && def.consumable();
    }

    @Override
    public FoodProperties getFoodProperties(ItemStack stack, @Nullable LivingEntity entity) {
        ItemDefinition def = definition();
        if (def == null || !def.consumable()) {
            return null;
        }
        FoodProperties.Builder food = new FoodProperties.Builder()
                .nutrition(Math.max(0, def.nutrition()))
                .saturationMod(def.saturation());
        if (def.alwaysEat()) {
            food.alwaysEat();
        }
        return food.build();
    }

    @Override
    public SoundEvent getDrinkingSound() {
        return SoundEvents.GENERIC_DRINK;
    }

    @Override
    public SoundEvent getEatingSound() {
        ItemDefinition def = definition();
        if (def != null && def.drink()) {
            return SoundEvents.GENERIC_DRINK;
        }
        return SoundEvents.GENERIC_EAT;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        ItemDefinition def = definition();
        if (def != null) {
            int dur = def.effectiveUseDuration();
            if (dur > 0) {
                return dur;
            }
        }
        return super.getUseDuration(stack);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        ItemDefinition def = definition();
        if (def != null) {
            return def.effectiveUseAnim();
        }
        return super.getUseAnimation(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        ItemDefinition def = definition();
        if (def == null) {
            return super.finishUsingItem(stack, level, entity);
        }

        if (def.holdable() && !def.consumable()) {
            stopHoldAnimations(entity, def, true);
            if (entity instanceof Player p && def.cooldownTicks() > 0) {
                p.getCooldowns().addCooldown(this, def.cooldownTicks());
            }
            return stack;
        }

        if (!def.consumable()) {
            return super.finishUsingItem(stack, level, entity);
        }

        ItemStack result = super.finishUsingItem(stack, level, entity);

        if (!level.isClientSide) {
            if (def.healAmount() != 0f) {
                if (def.healAmount() > 0f) {
                    entity.heal(def.healAmount());
                } else {
                    entity.hurt(level.damageSources().magic(), -def.healAmount());
                }
            }
            applyConsumeEffects(entity, def.consumeEffects());
            if (entity instanceof Player p && def.cooldownTicks() > 0) {
                p.getCooldowns().addCooldown(this, def.cooldownTicks());
            }
        }

        ItemStack retStack = resolveReturnItemStack(def.returnItem());
        if (!retStack.isEmpty()) {
            if (entity instanceof Player player && player.getAbilities().instabuild) {
                return result;
            }
            if (result.isEmpty()) {
                return retStack;
            }
            if (entity instanceof Player player) {
                if (!player.getInventory().add(retStack)) {
                    player.drop(retStack, false);
                }
            } else {
                entity.spawnAtLocation(retStack);
            }
        }
        return result;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        ItemDefinition def = definition();
        if (def != null && def.holdable()) {
            stopHoldAnimations(entity, def, true);
            if (entity instanceof Player p && def.cooldownTicks() > 0) {
                p.getCooldowns().addCooldown(this, def.cooldownTicks());
            }
        }
        super.releaseUsing(stack, level, entity, timeLeft);
    }

    private static ItemStack resolveReturnItemStack(@Nullable String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return ItemStack.EMPTY;
        }
        String clean = rawId.strip().toLowerCase(Locale.ROOT);
        String regId = Bindings.current().registryId(clean);
        String lookup = regId != null ? regId : clean;
        ResourceLocation rl = ResourceLocation.tryParse(lookup);
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        Item item = ForgeRegistries.ITEMS.getValue(rl);
        if (item == null || item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item, 1);
    }

    private static void applyConsumeEffects(LivingEntity entity, @Nullable String spec) {
        if (spec == null || spec.isBlank()) {
            return;
        }
        for (String part : spec.split("[,;]")) {
            String s = part.strip();
            if (s.isEmpty()) continue;
            String[] toks = s.split("\\s+");
            String effId = toks[0].toLowerCase(Locale.ROOT);
            if (!effId.contains(":")) effId = "minecraft:" + effId;
            ResourceLocation rl = ResourceLocation.tryParse(effId);
            if (rl == null) continue;
            MobEffect eff = ForgeRegistries.MOB_EFFECTS.getValue(rl);
            if (eff == null) continue;
            int seconds = 10;
            int amp = 0;
            float chance = 1.0f;
            try {
                if (toks.length >= 2) {
                    String durStr = toks[1].toLowerCase(Locale.ROOT);
                    if (durStr.endsWith("s")) seconds = Integer.parseInt(durStr.substring(0, durStr.length() - 1));
                    else seconds = Integer.parseInt(durStr);
                }
                if (toks.length >= 3) amp = Math.max(0, Integer.parseInt(toks[2]));
                if (toks.length >= 4) chance = Float.parseFloat(toks[3].replace("%", "")) / (toks[3].endsWith("%") ? 100f : 1f);
            } catch (NumberFormatException ignored) {
            }
            if (chance >= 1.0f || entity.getRandom().nextFloat() < chance) {
                entity.addEffect(new MobEffectInstance(eff, Math.max(1, seconds * 20), amp));
            }
        }
    }

    // ==================== ЯЙЦА ПРИЗЫВА (spawn_egg) ====================

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        ItemDefinition def = definition();
        if (def != null && def.spawnEgg()) {
            Level level = ctx.getLevel();
            if (!(level instanceof ServerLevel serverLevel)) {
                return InteractionResult.SUCCESS;
            }
            ItemStack stack = ctx.getItemInHand();
            BlockPos clickedPos = ctx.getClickedPos();
            Direction face = ctx.getClickedFace();
            BlockState clickedState = level.getBlockState(clickedPos);

            // Поддержка установки ванильного спавнера, если сущность нативная!
            BlockEntity be = level.getBlockEntity(clickedPos);
            if (be instanceof SpawnerBlockEntity spawner && def.spawnEntity() != null) {
                ResourceLocation entRl = ResourceLocation.tryParse(def.spawnEntity());
                if (entRl != null && ForgeRegistries.ENTITY_TYPES.containsKey(entRl)) {
                    EntityType<?> et = ForgeRegistries.ENTITY_TYPES.getValue(entRl);
                    if (et != null) {
                        spawner.setEntityId(et, level.getRandom());
                        be.setChanged();
                        level.sendBlockUpdated(clickedPos, clickedState, clickedState, 3);
                        level.gameEvent(ctx.getPlayer(), GameEvent.BLOCK_CHANGE, clickedPos);
                        if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) {
                            stack.shrink(1);
                        }
                        return InteractionResult.CONSUME;
                    }
                }
            }

            BlockPos spawnPos = clickedState.getCollisionShape(level, clickedPos).isEmpty()
                    ? clickedPos : clickedPos.relative(face);
            if (spawnFromEgg(serverLevel, def.spawnEntity(), spawnPos, ctx.getPlayer())) {
                if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) {
                    stack.shrink(1);
                }
                level.gameEvent(ctx.getPlayer(), GameEvent.ENTITY_PLACE, spawnPos);
                return InteractionResult.CONSUME;
            }
            return InteractionResult.FAIL;
        }
        return super.useOn(ctx);
    }

    private static boolean spawnFromEgg(ServerLevel level, @Nullable String entitySpec, BlockPos pos, @Nullable Player player) {
        if (entitySpec == null || entitySpec.isBlank()) {
            return false;
        }
        String clean = entitySpec.strip().toLowerCase(Locale.ROOT);
        // 1. Проверяем кастомных GeckoLib мобов из define entity
        EntityDefinition geoDef = ScriptLoader.getProgram().entity(clean);
        if (geoDef == null && !clean.contains(":")) {
            for (var e : ScriptLoader.getProgram().entities().entrySet()) {
                if (e.getKey().endsWith(":" + clean)) {
                    geoDef = e.getValue();
                    break;
                }
            }
        }
        if (geoDef == null) {
            geoDef = Bindings.current().entities().get(clean);
        }
        if (geoDef != null) {
            ScriptGeoEntity mob = new ScriptGeoEntity(ScriptRegistries.GEO_ENTITY.get(), level);
            mob.applyDefinition(geoDef);
            double x = pos.getX() + 0.5D;
            double y = pos.getY();
            double z = pos.getZ() + 0.5D;
            float yaw = player != null ? player.getYRot() + 180f : level.getRandom().nextFloat() * 360f;
            mob.moveTo(x, y, z, yaw, 0f);
            mob.yHeadRot = yaw;
            mob.yBodyRot = yaw;
            level.addFreshEntity(mob);
            return true;
        }

        // 2. Ванильная или модовая сущность ForgeRegistries.ENTITY_TYPES
        ResourceLocation rl = ResourceLocation.tryParse(clean.contains(":") ? clean : ("minecraft:" + clean));
        if (rl != null && ForgeRegistries.ENTITY_TYPES.containsKey(rl)) {
            EntityType<?> et = ForgeRegistries.ENTITY_TYPES.getValue(rl);
            if (et != null) {
                Entity spawned = et.spawn(level, pos, MobSpawnType.SPAWN_EGG);
                return spawned != null;
            }
        }
        return false;
    }

    // ==================== ПКМ И ДВОЙНЫЕ АНИМАЦИИ ЗАЖАТИЯ ====================

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemDefinition def = definition();
        ItemStack held = player.getItemInHand(hand);
        if (def == null) {
            return super.use(level, player, hand);
        }

        // 1. Яйцо призыва по поверхности воды
        if (def.spawnEgg()) {
            BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
            if (hit.getType() != HitResult.Type.BLOCK) {
                return InteractionResultHolder.pass(held);
            }
            if (!(level instanceof ServerLevel serverLevel)) {
                return InteractionResultHolder.success(held);
            }
            BlockPos pos = hit.getBlockPos();
            if (!(level.getBlockState(pos).getBlock() instanceof LiquidBlock)) {
                return InteractionResultHolder.pass(held);
            }
            if (spawnFromEgg(serverLevel, def.spawnEntity(), pos, player)) {
                if (!player.getAbilities().instabuild) {
                    held.shrink(1);
                }
                player.awardStat(Stats.ITEM_USED.get(this));
                level.gameEvent(player, GameEvent.ENTITY_PLACE, pos);
                return InteractionResultHolder.consume(held);
            }
            return InteractionResultHolder.fail(held);
        }

        // 2. Удочка
        if (def.fishingRod()) {
            return castRod(level, player, hand);
        }

        // 3. 3D-броня
        if (def.armorSlot() != null) {
            EquipmentSlot slot = def.armorSlot();
            ItemStack worn = player.getItemBySlot(slot);
            if (worn.isEmpty()) {
                player.setItemSlot(slot, held.copyWithCount(1));
                if (!player.getAbilities().instabuild) {
                    held.shrink(1);
                }
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.ARMOR_EQUIP_NETHERITE, SoundSource.PLAYERS, 1.0f, 1.0f);
                player.awardStat(Stats.ITEM_USED.get(this));
                return InteractionResultHolder.sidedSuccess(held, level.isClientSide());
            } else if (!EnchantmentHelper.hasBindingCurse(worn) && held.getCount() == 1) {
                player.setItemSlot(slot, held.copy());
                player.setItemInHand(hand, worn.copy());
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.ARMOR_EQUIP_NETHERITE, SoundSource.PLAYERS, 1.0f, 1.0f);
                player.awardStat(Stats.ITEM_USED.get(this));
                return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
            }
        }

        // 4. Зажатие ПКМ предметом (Vanilla + GeckoLib + PlayerAnimator одновременно!)
        if (def.holdable()) {
            player.startUsingItem(hand);
            if (!level.isClientSide && player instanceof ServerPlayer sp) {
                startHoldAnimations(sp, hand == InteractionHand.OFF_HAND, def);
            }
            return InteractionResultHolder.consume(held);
        }

        return super.use(level, player, hand);
    }

    private static void startHoldAnimations(ServerPlayer sp, boolean offhand, ItemDefinition def) {
        if (def.holdGeoAnim() != null && !def.holdGeoAnim().isBlank()
                    && com.scriptcraft.script.runtime.AnimationStateTracker.onGeoItemPlay(sp, offhand, def.holdGeoAnim(), 1, 1.0f)) {
            int geoVm = ItemDefinition.viewModeCode(def.holdGeoView());
            ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                    GeoSyncPacket.itemAnim(sp.getUUID(), offhand, def.holdGeoAnim(), 1, 1.0f, geoVm));
        }
        if (def.holdPlayerAnim() != null && !def.holdPlayerAnim().isBlank()
                    && com.scriptcraft.script.runtime.AnimationStateTracker.onPlayerPlay(sp, def.holdPlayerAnim(), 1.0f)) {
            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.onServerPlay(sp, def.holdPlayerAnim(), 1.0f);
            int paVm = ItemDefinition.viewModeCode(def.holdPlayerView());
            PlayerAnimPacket pkt = PlayerAnimPacket.playWithMode(sp.getUUID(), def.holdPlayerAnim(), paVm, 1.0f, 2);
            if (paVm == PlayerAnimPacket.VIEW_FIRST_PERSON) {
                ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), pkt);
            } else {
                ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> sp), pkt);
            }
        }
    }

    public static void stopHoldAnimations(LivingEntity entity, ItemDefinition def, boolean playRelease) {
        if (entity.level().isClientSide || !(entity instanceof ServerPlayer sp)) {
            return;
        }
        boolean offhand = sp.getUsedItemHand() == InteractionHand.OFF_HAND;
        if (def.holdGeoAnim() != null && !def.holdGeoAnim().isBlank()) {
            String relGeo = playRelease && def.releaseGeoAnim() != null ? def.releaseGeoAnim() : "";
            int loop = 0;
            int geoVm = ItemDefinition.viewModeCode(def.holdGeoView());
            if (!com.scriptcraft.script.runtime.AnimationStateTracker.onGeoItemPlay(sp, offhand, relGeo, loop, 1.0f)) {
                relGeo = "";
                com.scriptcraft.script.runtime.AnimationStateTracker.onGeoItemPlay(sp, offhand, relGeo, loop, 1.0f);
            }
            ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp),
                    GeoSyncPacket.itemAnim(sp.getUUID(), offhand, relGeo, loop, 1.0f, geoVm));
        }
        if (def.holdPlayerAnim() != null && !def.holdPlayerAnim().isBlank()) {
            if (playRelease && def.releasePlayerAnim() != null && !def.releasePlayerAnim().isBlank()
                    && com.scriptcraft.script.runtime.AnimationStateTracker.onPlayerPlay(sp, def.releasePlayerAnim(), 1.0f)) {
                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.onServerPlay(sp, def.releasePlayerAnim(), 1.0f);
                int paVm = ItemDefinition.viewModeCode(def.holdPlayerView());
                PlayerAnimPacket pkt = PlayerAnimPacket.playWithMode(sp.getUUID(), def.releasePlayerAnim(), paVm, 1.0f, 2);
                if (paVm == PlayerAnimPacket.VIEW_FIRST_PERSON) {
                    ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), pkt);
                } else {
                    ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> sp), pkt);
                }
            } else {
                com.scriptcraft.script.runtime.AnimationStateTracker.onPlayerStop(sp.getUUID());
                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearServer(sp);
                ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> sp),
                        PlayerAnimPacket.stop(sp.getUUID(), 3));
            }
        }
    }

    private InteractionResultHolder<ItemStack> castRod(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.fishing != null) {
            if (!level.isClientSide) {
                int wear = player.fishing.retrieve(stack);
                stack.hurtAndBreak(wear, player, p -> p.broadcastBreakEvent(hand));
            }
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FISHING_BOBBER_RETRIEVE,
                    SoundSource.NEUTRAL, 1f, 0.4f / (level.getRandom().nextFloat() * 0.4f + 0.8f));
            player.gameEvent(GameEvent.ITEM_INTERACT_FINISH);
        } else {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FISHING_BOBBER_THROW,
                    SoundSource.NEUTRAL, 0.5f, 0.4f / (level.getRandom().nextFloat() * 0.4f + 0.8f));
            if (!level.isClientSide) {
                int luck = EnchantmentHelper.getFishingLuckBonus(stack);
                int speed = EnchantmentHelper.getFishingSpeedBonus(stack);
                level.addFreshEntity(new FishingHook(player, level, luck, speed));
            }
            player.awardStat(Stats.ITEM_USED.get(this));
            player.gameEvent(GameEvent.ITEM_INTERACT_START);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        ItemDefinition def = definition();
        return def == null ? super.getDestroySpeed(stack, state) : def.destroySpeed(state);
    }

    @Override
    public boolean isCorrectToolForDrops(ItemStack stack, BlockState state) {
        ItemDefinition def = definition();
        if (def == null || !def.digs(state)) {
            return false;
        }
        if (!def.digger() || "sword".equals(def.type())) {
            return true;
        }
        return TierSortingRegistry.isCorrectTierForDrops(def.tierValue(), state);
    }

    @Override
    public boolean mineBlock(ItemStack stack, Level level, BlockState state, BlockPos pos, LivingEntity entity) {
        ItemDefinition def = definition();
        if (def != null && def.digs(state) && !level.isClientSide && state.getDestroySpeed(level, pos) != 0f) {
            stack.hurtAndBreak(def.blockWear(), entity, living -> living.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        }
        return true;
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
        ItemDefinition def = definition();
        if (def != null && def.armorSlot() == slot) {
            java.util.UUID u = ARMOR_UUIDS[Math.max(0, Math.min(3, slot.getIndex()))];
            ImmutableMultimap.Builder<Attribute, AttributeModifier> mods = ImmutableMultimap.builder();
            if (def.defense() > 0) {
                mods.put(Attributes.ARMOR, new AttributeModifier(u, "Armor modifier",
                        def.defense(), AttributeModifier.Operation.ADDITION));
            }
            if (def.toughness() > 0f) {
                mods.put(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(u, "Armor toughness",
                        def.toughness(), AttributeModifier.Operation.ADDITION));
            }
            return mods.build();
        }
        if (def == null || slot != EquipmentSlot.MAINHAND || !def.hasWeaponStats()) {
            return super.getDefaultAttributeModifiers(slot);
        }
        ImmutableMultimap.Builder<Attribute, AttributeModifier> mods = ImmutableMultimap.builder();
        mods.put(Attributes.ATTACK_DAMAGE, new AttributeModifier(BASE_ATTACK_DAMAGE_UUID, "Weapon modifier",
                def.attackDamage(), AttributeModifier.Operation.ADDITION));
        mods.put(Attributes.ATTACK_SPEED, new AttributeModifier(BASE_ATTACK_SPEED_UUID, "Weapon modifier",
                def.attackSpeed(), AttributeModifier.Operation.ADDITION));
        return mods.build();
    }
}
