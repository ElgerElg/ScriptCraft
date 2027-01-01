package com.scriptcraft.script.runtime;

import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.ScriptCraft;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.UserBanList;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.Date;
import java.util.List;

/**
 * Эффекты над игроком (белый список, синтаксис как в Skript). Разбираются таблицей шаблонов в
 * {@link com.scriptcraft.script.parser.EffectPatterns}. Новый эффект = record здесь + одна строка в таблице.
 */
public final class Effects {
    private Effects() {
    }

    // ------------------------------------------------------------------ помощники

    static double number(Expression e, ExecutionContext ctx) {
        Double d = Expression.toNumber(e.evaluate(ctx));
        if (d == null || d.isNaN() || d.isInfinite()) {
            throw new ScriptRuntimeException(Messages.get("effect.not_number", Expression.toText(e.evaluate(ctx))));
        }
        return d;
    }

    static boolean bool(Expression e, ExecutionContext ctx) {
        Object v = e.evaluate(ctx);
        if (v instanceof Boolean b) {
            return b;
        }
        String s = Expression.toText(v).strip().toLowerCase();
        return s.equals("true") || s.equals("yes") || s.equals("on") || s.equals("1");
    }

    /** "speed" -> minecraft:speed, "MyMod:X" -> mymod:x. */
    static ResourceLocation id(String raw) {
        String clean = raw == null ? "" : raw.strip().toLowerCase(java.util.Locale.ROOT);
        ResourceLocation rl = ResourceLocation.tryParse(clean.contains(":") ? clean : "minecraft:" + clean);
        if (rl == null) {
            throw new ScriptRuntimeException(Messages.get("effect.bad_id", raw));
        }
        return rl;
    }

    static MobEffect mobEffect(String raw) {
        ResourceLocation rl = id(raw);
        MobEffect effect = ForgeRegistries.MOB_EFFECTS.getValue(rl);
        if (effect == null || !ForgeRegistries.MOB_EFFECTS.containsKey(rl)) {
            throw new ScriptRuntimeException(Messages.get("effect.unknown_effect", rl));
        }
        return effect;
    }

    private static int ticks(double seconds) {
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE / 2.0, seconds * 20));
    }

    // ------------------------------------------------------------------ режим игры, здоровье, голод

    /** set gamemode of player to creative */
    public record SetGameMode(Target target, GameType mode) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                p.setGameMode(mode);
            }
        }
    }

    /** heal <сущность|игрок> (полностью) / heal <сущность|игрок> by 4 */
    public record Heal(EntityTarget target, @Nullable Expression amount) implements Action {
        public Heal(Target target, @Nullable Expression amount) {
            this(new EntityTarget.Players(target), amount);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            Float by = amount == null ? null : (float) number(amount, ctx);
            for (Entity e : target.resolve(ctx)) {
                if (e instanceof LivingEntity le) {
                    if (by == null) {
                        le.setHealth(le.getMaxHealth());
                    } else {
                        le.heal(by);
                    }
                }
            }
        }
    }

    /** set health of player to 10 */
    public record SetHealth(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double v = number(value, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                p.setHealth((float) Math.max(0, Math.min(p.getMaxHealth(), v)));
            }
        }
    }

    /** damage <сущность|игрок> by 4 (обычный урон: учитывает броню и режим игры) */
    public record Damage(EntityTarget target, Expression amount) implements Action {
        public Damage(Target target, Expression amount) {
            this(new EntityTarget.Players(target), amount);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            float v = (float) Math.max(0, number(amount, ctx));
            for (Entity e : target.resolve(ctx)) {
                e.hurt(e.damageSources().generic(), v);
            }
        }
    }

    /** feed player (полностью: голод 20, насыщение 20) / feed player by 6 */
    public record Feed(Target target, @Nullable Expression amount) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Double by = amount == null ? null : number(amount, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                FoodData food = p.getFoodData();
                if (by == null) {
                    food.setFoodLevel(20);
                    food.setSaturation(20f);
                } else {
                    food.setFoodLevel((int) Math.max(0, Math.min(20, food.getFoodLevel() + by)));
                }
            }
        }
    }

    /** set food level of player to 10 */
    public record SetFood(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int v = (int) Math.max(0, Math.min(20, number(value, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.getFoodData().setFoodLevel(v);
            }
        }
    }

    /** set saturation of player to 5 (не больше уровня голода — так работает ванилла) */
    public record SetSaturation(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double v = number(value, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                FoodData food = p.getFoodData();
                food.setSaturation((float) Math.max(0, Math.min(food.getFoodLevel(), v)));
            }
        }
    }

    /** kill <сущность|игрок> */
    public record Kill(EntityTarget target) implements Action {
        public Kill(Target target) {
            this(new EntityTarget.Players(target));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            for (Entity e : target.resolve(ctx)) {
                e.kill();
            }
        }
    }

    /** extinguish <сущность|игрок> */
    public record Extinguish(EntityTarget target) implements Action {
        public Extinguish(Target target) {
            this(new EntityTarget.Players(target));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            for (Entity e : target.resolve(ctx)) {
                e.clearFire();
            }
        }
    }

    /** ignite <сущность|игрок> for 5 seconds */
    public record Ignite(EntityTarget target, Expression seconds) implements Action {
        public Ignite(Target target, Expression seconds) {
            this(new EntityTarget.Players(target), seconds);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            int v = (int) Math.max(1, Math.min(3600, number(seconds, ctx)));
            for (Entity e : target.resolve(ctx)) {
                e.setSecondsOnFire(v);
            }
        }
    }

    /** clear inventory of player */
    public record ClearInventory(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                p.getInventory().clearContent();
            }
        }
    }

    // ------------------------------------------------------------------ эффекты зелий

    /** give <сущность|игрок> effect speed for 30 seconds [level 2] (level 1 = без усиления) */
    public record GiveEffect(EntityTarget target, String effectId, Expression seconds, @Nullable Expression level) implements Action {
        public GiveEffect(Target target, String effectId, Expression seconds, @Nullable Expression level) {
            this(new EntityTarget.Players(target), effectId, seconds, level);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            MobEffect effect = mobEffect(effectId);
            int amplifier = level == null ? 0 : (int) Math.max(0, Math.min(255, number(level, ctx) - 1));
            int duration = ticks(number(seconds, ctx));
            for (Entity e : target.resolve(ctx)) {
                if (e instanceof LivingEntity le) {
                    le.addEffect(new MobEffectInstance(effect, duration, amplifier));
                }
            }
        }
    }

    /** remove effect speed from <сущность|игрок> */
    public record RemoveEffect(EntityTarget target, String effectId) implements Action {
        public RemoveEffect(Target target, String effectId) {
            this(new EntityTarget.Players(target), effectId);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            MobEffect effect = mobEffect(effectId);
            for (Entity e : target.resolve(ctx)) {
                if (e instanceof LivingEntity le) {
                    le.removeEffect(effect);
                }
            }
        }
    }

    /** clear effects of <сущность|игрок> */
    public record ClearEffects(EntityTarget target) implements Action {
        public ClearEffects(Target target) {
            this(new EntityTarget.Players(target));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            for (Entity e : target.resolve(ctx)) {
                if (e instanceof LivingEntity le) {
                    le.removeAllEffects();
                }
            }
        }
    }

    // ------------------------------------------------------------------ звук, титры, опыт, полёт

    /** play sound entity.player.levelup to player [with volume N] [pitch N] [min volume N] (слышит только этот игрок) */
    public record PlaySound(Target target, String soundId, @Nullable Expression volume,
                            @Nullable Expression pitch, @Nullable Expression minVolume) implements Action {
        public PlaySound(Target target, String soundId, @Nullable Expression volume, @Nullable Expression pitch) {
            this(target, soundId, volume, pitch, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            SoundEvent sound = soundEvent(ctx.format(soundId));
            float vol = volume == null ? 1f : (float) Math.max(0, Math.min(16, number(volume, ctx)));
            float pit = pitch == null ? 1f : (float) Math.max(0.5, Math.min(2, number(pitch, ctx)));
            float minVol = minVolume == null ? 0f : (float) Math.max(0, Math.min(1, number(minVolume, ctx)));
            com.scriptcraft.network.ScriptSoundPacket pkt = new com.scriptcraft.network.ScriptSoundPacket(
                    sound.getLocation(), 0, 0, 0, -1, vol, pit, minVol, false);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    /**
     * play sound <id> at <x y z | target | entity | location> [following] [for <listeners>] [with volume N] [pitch N] [min volume N]
     * или play sound <id> from|following|attached to <target | entity> [for <listeners>] [with volume N] [pitch N] [min volume N].
     * Плавное затухание по дистанции (mono и stereo .ogg), поддержка minVolume и динамической привязки к движущемуся игроку/энтити.
     */
    public record PlaySoundAt(String soundId, @Nullable Target atTarget, @Nullable EntityTarget atEntity,
                              @Nullable Expression atPlace, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                              boolean followEntity, @Nullable Target listeners,
                              @Nullable Expression volume, @Nullable Expression pitch, @Nullable Expression minVolume) implements Action {
        public PlaySoundAt(String soundId, @Nullable Target atTarget, @Nullable Expression atPlace,
                           @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                           @Nullable Target listeners, @Nullable Expression volume, @Nullable Expression pitch) {
            this(soundId, atTarget, null, atPlace, x, y, z, false, listeners, volume, pitch, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            SoundEvent sound = soundEvent(ctx.format(soundId));
            float vol = volume == null ? 1f : (float) Math.max(0, Math.min(16, number(volume, ctx)));
            float pit = pitch == null ? 1f : (float) Math.max(0.5, Math.min(2, number(pitch, ctx)));
            float minVol = minVolume == null ? 0f : (float) Math.max(0, Math.min(1, number(minVolume, ctx)));
            if (followEntity) {
                List<? extends net.minecraft.world.entity.Entity> srcs = atEntity != null
                        ? atEntity.resolve(ctx)
                        : (atTarget != null ? atTarget.resolve(ctx) : List.of());
                for (net.minecraft.world.entity.Entity src : srcs) {
                    if (src.level() instanceof ServerLevel sl) {
                        emitSound(ctx, sl, src.getX(), src.getY() + src.getBbHeight() * 0.5, src.getZ(),
                                src.getId(), sound, vol, pit, minVol, listeners);
                    }
                }
                return;
            }
            if (x != null && y != null && z != null) {
                emitSound(ctx, levelOf(ctx), number(x, ctx), number(y, ctx), number(z, ctx), -1, sound, vol, pit, minVol, listeners);
                return;
            }
            if (atPlace != null) {
                ScriptLocation loc = Places.require(atPlace, ctx);
                emitSound(ctx, Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z(), -1, sound, vol, pit, minVol, listeners);
                return;
            }
            if (atEntity != null) {
                for (net.minecraft.world.entity.Entity src : atEntity.resolve(ctx)) {
                    if (src.level() instanceof ServerLevel sl) {
                        emitSound(ctx, sl, src.getX(), src.getY() + src.getBbHeight() * 0.5, src.getZ(),
                                -1, sound, vol, pit, minVol, listeners);
                    }
                }
                return;
            }
            if (atTarget != null) {
                ScriptLocation loc = Places.fromNamed(atTarget, ctx);
                if (loc != null) {
                    emitSound(ctx, Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z(), -1, sound, vol, pit, minVol, listeners);
                    return;
                }
                for (ServerPlayer src : atTarget.resolve(ctx)) {
                    emitSound(ctx, src.serverLevel(), src.getX(), src.getY() + src.getBbHeight() * 0.5, src.getZ(),
                            -1, sound, vol, pit, minVol, listeners);
                }
            }
        }

        private static void emitSound(ExecutionContext ctx, ServerLevel level, double sx, double sy, double sz,
                                      int entityId, SoundEvent sound, float vol, float pit, float minVol,
                                      @Nullable Target listeners) {
            com.scriptcraft.network.ScriptSoundPacket packet = new com.scriptcraft.network.ScriptSoundPacket(
                    sound.getLocation(), sx, sy, sz, entityId, vol, pit, minVol, true);
            if (listeners != null) {
                for (ServerPlayer p : listeners.resolve(ctx)) {
                    com.scriptcraft.network.ModNetwork.sendTo(p, packet);
                }
                return;
            }
            double sendRadius = minVol > 0f ? Double.POSITIVE_INFINITY : Math.max(16.0, vol * 16.0) + 48.0;
            double sendSq = Double.isInfinite(sendRadius) ? Double.POSITIVE_INFINITY : sendRadius * sendRadius;
            for (ServerPlayer p : level.players()) {
                boolean nearPlayer = Double.isInfinite(sendSq) || p.distanceToSqr(sx, sy, sz) <= sendSq;
                if (!nearPlayer && com.scriptcraft.world.RemoteCameraManager.isActive(p)) {
                    net.minecraft.world.phys.Vec3 cam = com.scriptcraft.world.RemoteCameraManager.effectivePosition(p);
                    nearPlayer = cam.distanceToSqr(sx, sy, sz) <= sendSq;
                }
                if (nearPlayer) {
                    com.scriptcraft.network.ModNetwork.sendTo(p, packet);
                }
            }
        }
    }

    private static SoundEvent soundEvent(String raw) {
        String clean = raw == null ? "" : raw.replace('\\', '/').strip().toLowerCase(java.util.Locale.ROOT);
        if (clean.startsWith("resources/")) {
            clean = clean.substring("resources/".length());
        }
        if (clean.startsWith("assets/")) {
            clean = clean.substring("assets/".length());
            int sl = clean.indexOf('/');
            if (sl > 0) {
                clean = clean.substring(0, sl) + ":" + clean.substring(sl + 1);
            }
        }
        int colon = clean.indexOf(':');
        if (colon >= 0) {
            String ns = clean.substring(0, colon).strip();
            String p = clean.substring(colon + 1).strip();
            if (p.startsWith("sounds/")) p = p.substring("sounds/".length());
            if (p.endsWith(".ogg")) p = p.substring(0, p.length() - 4);
            clean = ns + ":" + p;
        } else {
            if (clean.startsWith("sounds/")) clean = clean.substring("sounds/".length());
            if (clean.endsWith(".ogg")) clean = clean.substring(0, clean.length() - 4);
        }
        ResourceLocation rl = id(clean);
        SoundEvent sound = ForgeRegistries.SOUND_EVENTS.getValue(rl);
        if (sound != null && ForgeRegistries.SOUND_EVENTS.containsKey(rl)) {
            return sound;
        }
        // Если namespace не указан (clean без ':'), ищем кастомный .ogg в ресурсах (scriptcraft: или любой namespace)
        if (!clean.contains(":")) {
            String foundNs = com.scriptcraft.resources.ResourceIndex.findSoundNamespace(clean);
            if (foundNs != null) {
                ResourceLocation customRl = ResourceLocation.tryBuild(foundNs, clean);
                if (customRl != null) {
                    return SoundEvent.createVariableRangeEvent(customRl);
                }
            }
        }
        // Кастомные звуки из scriptcraft/resources/assets/<ns>/sounds.json + .ogg (любой не-minecraft namespace или любой кастомный путь)
        if (!"minecraft".equals(rl.getNamespace()) || hasCustomSoundResource(rl)) {
            return SoundEvent.createVariableRangeEvent(rl);
        }
        throw new ScriptRuntimeException(Messages.get("effect.unknown_sound", rl));
    }

    private static boolean hasCustomSoundResource(ResourceLocation rl) {
        String ns = rl.getNamespace();
        String soundsJson = "assets/" + ns + "/sounds.json";
        if (com.scriptcraft.resources.ResourceIndex.containsPathIgnoreCase(soundsJson)) {
            return true;
        }
        String oggDirect = "assets/" + ns + "/sounds/" + rl.getPath() + ".ogg";
        String oggSlash = "assets/" + ns + "/sounds/" + rl.getPath().replace('.', '/') + ".ogg";
        return com.scriptcraft.resources.ResourceIndex.containsPathIgnoreCase(oggDirect)
                || com.scriptcraft.resources.ResourceIndex.containsPathIgnoreCase(oggSlash);
    }

    /** stop sound [<id>] for|to <target> */
    public record StopSound(Target target, @Nullable String soundId) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ResourceLocation rl = soundId == null || soundId.isBlank() ? null : id(ctx.format(soundId));
            net.minecraft.network.protocol.game.ClientboundStopSoundPacket packet =
                    new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(rl, null);
            for (ServerPlayer p : target.resolve(ctx)) {
                p.connection.send(packet);
            }
        }
    }

    /** send title "..."/<expr> [with subtitle "..."/<expr>] [to player] */
    public record Title(Target target, Expression titleExpr, @Nullable Expression subtitleExpr) implements Action {
        public Title(Target target, String title, @Nullable String subtitle) {
            this(target, new Expression.Text(title), subtitle == null ? null : new Expression.Text(subtitle));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            Component titleText = Component.literal(Expression.toText(titleExpr.evaluate(ctx)));
            Component subtitleText = subtitleExpr == null ? null : Component.literal(Expression.toText(subtitleExpr.evaluate(ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                // Порядок как у ванильной /title: тайминги, подзаголовок, потом заголовок (он запускает показ).
                p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 70, 20));
                if (subtitleText != null) {
                    p.connection.send(new ClientboundSetSubtitleTextPacket(subtitleText));
                }
                p.connection.send(new ClientboundSetTitleTextPacket(titleText));
            }
        }
    }

    /** send action bar "..."/<expr> [to player] */
    public record ActionBar(Target target, Expression textExpr) implements Action {
        public ActionBar(Target target, String text) {
            this(target, new Expression.Text(text));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            Component message = Component.literal(Expression.toText(textExpr.evaluate(ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.displayClientMessage(message, true);
            }
        }
    }

    /** set xp level of player to 30 */
    public record SetXpLevel(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int v = (int) Math.max(0, Math.min(1_000_000, number(value, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.setExperienceLevels(v);
            }
        }
    }

    /** give 3 levels to player (уровни, можно отрицательное — снять) */
    public record GiveLevels(Target target, Expression amount) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int v = (int) Math.max(-1000, Math.min(1000, number(amount, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.giveExperienceLevels(v);
            }
        }
    }

    /** give 100 xp to player (очки опыта, не уровни) */
    public record GiveXp(Target target, Expression amount) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int v = (int) Math.max(-1_000_000, Math.min(1_000_000, number(amount, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.giveExperiencePoints(v);
            }
        }
    }

    /** set flying of player to true (true даёт и право летать, false — забирает и останавливает полёт) */
    public record SetFlying(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            boolean fly = bool(value, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                if (!p.isCreative() && !p.isSpectator()) {
                    p.getAbilities().mayfly = fly;
                }
                p.getAbilities().flying = fly && p.getAbilities().mayfly;
                p.onUpdateAbilities();
            }
        }
    }

    // ------------------------------------------------------------------ чат, предметы, телепорт

    /** send "текст"/<выражение> [to <цель>] — сообщение игрокам (по умолчанию — самому игроку). */
    public record SendMessage(Target target, Expression textExpr) implements Action {
        public SendMessage(Target target, String text) {
            this(target, new Expression.Text(text));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            Component message = com.scriptcraft.util.TextFormat.format(Expression.toText(textExpr.evaluate(ctx)));
            if (target instanceof Target.Self && ctx.player() == null && ctx.source() != null) {
                ctx.source().sendSuccess(() -> message, false);
                return;
            }
            for (ServerPlayer p : target.resolve(ctx)) {
                p.sendSystemMessage(message);
            }
        }
    }

    /** %arg-1% и {переменная} в id предмета раскрываются здесь, не при разборе строки. Регистр nbt сохраняется. */
    private static String expandItem(String raw, ExecutionContext ctx) {
        String expanded = ctx.expandPlaceholders(raw).strip();
        if (expanded.length() > 2 && expanded.startsWith("{") && expanded.endsWith("}")) {
            expanded = Expression.toText(ctx.getVariable(expanded.substring(1, expanded.length() - 1)));
        }
        return expanded;
    }

    private static ItemStack stackOf(String raw, ExecutionContext ctx) {
        return ItemStacks.create(expandItem(raw, ctx), 1);
    }

    private static String itemText(Expression item, ExecutionContext ctx) {
        String text = Expression.toText(item.evaluate(ctx));
        if (text.equals("<none>")) {
            throw new ScriptRuntimeException(Messages.get("effect.unknown_item", text));
        }
        return text.strip();
    }

    private static void giveStacks(ServerPlayer player, ItemStack proto, int total) {
        int maxStack = Math.max(1, proto.getMaxStackSize());
        int left = total;
        while (left > 0) {
            int size = Math.min(left, maxStack);
            ItemStack stack = proto.copy();
            stack.setCount(size);
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
            left -= size;
        }
    }

    private static void giveDrop(ServerPlayer player, ItemStack proto, int total) {
        int maxStack = Math.max(1, proto.getMaxStackSize());
        int left = total;
        while (left > 0) {
            int size = Math.min(left, maxStack);
            ItemStack stack = proto.copy();
            stack.setCount(size);
            player.drop(stack, false);
            left -= size;
        }
    }

    private static void dropStacks(ExecutionContext ctx, ScriptLocation loc, ItemStack proto, int total) {
        int maxStack = Math.max(1, proto.getMaxStackSize());
        int left = total;
        while (left > 0) {
            int size = Math.min(left, maxStack);
            ItemStack stack = proto.copy();
            stack.setCount(size);
            Places.drop(ctx.server(), loc, stack);
            left -= size;
        }
    }

    private static int itemCount(@Nullable Expression count, ExecutionContext ctx) {
        return count == null ? 1 : (int) Math.max(1, Math.min(64 * 36, number(count, ctx)));
    }

    /** Универсальная сборка предмета с поддержкой inline-NBT, with nbt, named / with name и with lore. */
    public static ItemStack buildItemStack(String idOrSpec, int count,
                                           @Nullable Expression nameExpr,
                                           @Nullable List<Expression> loreExprs,
                                           @Nullable Expression nbtExpr,
                                           ExecutionContext ctx) {
        String id = idOrSpec == null ? "" : idOrSpec.strip();
        if (id.equalsIgnoreCase("air") || id.equalsIgnoreCase("minecraft:air") || count <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = ItemStacks.create(id, 1);
        stack.setCount(Math.min(count, Math.max(1, stack.getMaxStackSize())));
        applyItemDecorations(stack, nameExpr, loreExprs, nbtExpr, ctx);
        return stack;
    }

    public static void applyItemDecorations(ItemStack stack,
                                            @Nullable Expression nameExpr,
                                            @Nullable List<Expression> loreExprs,
                                            @Nullable Expression nbtExpr,
                                            ExecutionContext ctx) {
        if (stack.isEmpty()) {
            return;
        }
        if (nbtExpr != null) {
            String extra = ctx.format(Expression.toText(nbtExpr.evaluate(ctx))).strip();
            if (!extra.isEmpty() && !extra.equals("<none>")) {
                stack.getOrCreateTag().merge(ItemStacks.parseCompound(extra));
            }
        }
        if (nameExpr != null) {
            String label = ctx.format(Expression.toText(nameExpr.evaluate(ctx)));
            if (!label.isEmpty() && !label.equals("<none>")) {
                stack.setHoverName(colored(label).copy().withStyle(style -> style.withItalic(false)));
            }
        }
        if (loreExprs != null && !loreExprs.isEmpty()) {
            CompoundTag display = stack.getOrCreateTagElement("display");
            net.minecraft.nbt.ListTag loreTag = new net.minecraft.nbt.ListTag();
            for (Expression lineExpr : loreExprs) {
                String txt = ctx.format(Expression.toText(lineExpr.evaluate(ctx)))
                        .replace("\\n", "\n").replace("%nl%", "\n").replace("%newline%", "\n");
                for (String piece : txt.split("\n", -1)) {
                    Component comp = colored(piece).copy().withStyle(s -> s.withItalic(false));
                    loreTag.add(net.minecraft.nbt.StringTag.valueOf(Component.Serializer.toJson(comp)));
                }
            }
            display.put("Lore", loreTag);
        }
    }

    /** give <цель> <предмет> [количество] [named ...] [with lore ...] [with nbt ...] */
    public record GiveItem(Target target, String itemId, @Nullable Expression count,
                           @Nullable Expression name, @Nullable List<Expression> lore,
                           @Nullable Expression nbt) implements Action {
        public GiveItem(Target target, String itemId, @Nullable Expression count) {
            this(target, itemId, count, null, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ItemStack proto = stackOf(itemId, ctx);
            applyItemDecorations(proto, name, lore, nbt, ctx);
            int total = itemCount(count, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                giveStacks(p, proto, total);
            }
        }
    }

    /**
     * set slot 0 of player to 1 diamond [named/with name "тест"] [with lore "..."] [with nbt {Unbreakable:1b}].
     * item == null — очистить слот. 0–8 хотбар, 9–35 инвентарь, 36–39 броня, 40 левая рука.
     */
    public record SetSlot(Expression slot, boolean hotbar, Target target, @Nullable Expression count,
                          @Nullable Expression item, @Nullable Expression name,
                          @Nullable List<Expression> lore, @Nullable Expression nbt) implements Action {
        public SetSlot(Expression slot, boolean hotbar, Target target, @Nullable Expression count,
                       @Nullable Expression item, @Nullable Expression name, @Nullable Expression nbt) {
            this(slot, hotbar, target, count, item, name, null, nbt);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ItemStack stack = item == null ? ItemStack.EMPTY : decorate(ctx);
            for (ServerPlayer player : target.resolve(ctx)) {
                int index = slotIndex(player, ctx);
                player.getInventory().setItem(index, stack.copy());
                player.inventoryMenu.broadcastChanges();
            }
        }

        private ItemStack decorate(ExecutionContext ctx) {
            String id = itemText(item, ctx);
            int total = count == null ? 1 : (int) Math.round(number(count, ctx));
            return buildItemStack(id, total, name, lore, nbt, ctx);
        }

        private int slotIndex(ServerPlayer player, ExecutionContext ctx) {
            return inventorySlot(player, slot, hotbar, ctx);
        }
    }

    /** 0–40, hotbar 1–9 или имя: helmet, chestplate, leggings, boots, offhand, mainhand. */
    public static int inventorySlot(ServerPlayer player, Expression slot, boolean hotbar, ExecutionContext ctx) {
        if (hotbar) {
            int n = (int) Math.round(number(slot, ctx));
            if (n < 1 || n > 9) {
                throw new ScriptRuntimeException(Messages.get("effect.bad_slot", n));
            }
            return n - 1;
        }
        Object raw = slot.evaluate(ctx);
        if (raw instanceof String text && !text.isBlank() && Expression.toNumber(text) == null) {
            Integer named = namedSlot(player, text.strip().toLowerCase(java.util.Locale.ROOT));
            if (named == null) {
                throw new ScriptRuntimeException(Messages.get("effect.bad_slot", text));
            }
            return named;
        }
        int index = (int) Math.round(number(slot, ctx));
        if (index < 0 || index >= player.getInventory().getContainerSize()) {
            throw new ScriptRuntimeException(Messages.get("effect.bad_slot", index));
        }
        return index;
    }

    private static Integer namedSlot(ServerPlayer player, String name) {
        return switch (name) {
            case "mainhand", "hand", "tool" -> player.getInventory().selected;
            case "offhand", "off-hand" -> 40;
            case "boots", "feet" -> 36;
            case "leggings", "legs" -> 37;
            case "chestplate", "chest" -> 38;
            case "helmet", "head" -> 39;
            default -> null;
        };
    }

    /** give player player's tool / give player {слот} — предмет из выражения. */
    public record GiveExpr(Target target, Expression item, @Nullable Expression count,
                           @Nullable Expression name, @Nullable List<Expression> lore,
                           @Nullable Expression nbt) implements Action {
        public GiveExpr(Target target, Expression item, @Nullable Expression count) {
            this(target, item, count, null, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ItemStack proto = ItemStacks.create(itemText(item, ctx), 1);
            applyItemDecorations(proto, name, lore, nbt, ctx);
            int total = itemCount(count, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                giveStacks(p, proto, total);
            }
        }
    }

    /** teleport <сущность|игрок> to x, y, z — в текущем мире каждой сущности. */
    public record TeleportToPos(EntityTarget target, Expression x, Expression y, Expression z) implements Action {
        public TeleportToPos(Target target, Expression x, Expression y, Expression z) {
            this(new EntityTarget.Players(target), x, y, z);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            double tx = number(x, ctx), ty = number(y, ctx), tz = number(z, ctx);
            for (Entity e : target.resolve(ctx)) {
                if (e instanceof ServerPlayer p) {
                    p.teleportTo(tx, ty, tz);
                } else {
                    e.teleportTo(tx, ty, tz);
                }
            }
        }
    }

    /**
     * teleport <сущность|игрок> to <сущность|игрок> — к первой цели второго набора.
     * Пустой второй набор = ничего не делать.
     */
    public record TeleportToPlayer(EntityTarget target, EntityTarget destination) implements Action {
        public TeleportToPlayer(Target target, Target destination) {
            this(new EntityTarget.Players(target), new EntityTarget.Players(destination));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            if (destination instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                ScriptLocation loc = ScriptLocation.decode(named.name().evaluate(ctx));
                if (loc != null) {
                    for (Entity e : target.resolve(ctx)) {
                        if (e instanceof ServerPlayer p) {
                            Places.teleport(p, loc, ctx.server());
                        } else if (Places.level(ctx.server(), loc) != null) {
                            e.teleportTo(Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z(), java.util.Set.of(), loc.yaw(), loc.pitch());
                        }
                    }
                    return;
                }
            }
            List<Entity> dest = destination.resolve(ctx);
            if (dest.isEmpty()) {
                return;
            }
            Entity to = dest.get(0);
            if (to.level() instanceof ServerLevel sl) {
                for (Entity e : target.resolve(ctx)) {
                    if (e != to) {
                        if (e instanceof ServerPlayer p) {
                            p.teleportTo(sl, to.getX(), to.getY(), to.getZ(), to.getYRot(), to.getXRot());
                            alignBodyRotation(p, to.getYRot());
                        } else {
                            e.teleportTo(sl, to.getX(), to.getY(), to.getZ(), java.util.Set.of(), to.getYRot(), to.getXRot());
                            alignBodyRotation(e, to.getYRot());
                        }
                    }
                }
            }
        }
    }

    /** teleport <сущность|игрок> to player's location / location of targeted block / {переменная} [keep_body]. */
    public record TeleportToLocation(EntityTarget target, Expression place, boolean keepBody) implements Action {
        public TeleportToLocation(EntityTarget target, Expression place) {
            this(target, place, false);
        }

        public TeleportToLocation(Target target, Expression place) {
            this(new EntityTarget.Players(target), place, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ScriptLocation loc = Places.require(place, ctx);
            ServerLevel sl = Places.level(ctx.server(), loc);
            for (Entity e : target.resolve(ctx)) {
                if (e instanceof ServerPlayer p) {
                    Places.teleport(p, loc, ctx.server(), keepBody);
                } else if (sl != null) {
                    e.teleportTo(sl, loc.x(), loc.y(), loc.z(), java.util.Set.of(), loc.yaw(), loc.pitch());
                    if (!keepBody) {
                        alignBodyRotation(e, loc.yaw());
                    }
                }
            }
        }
    }

    /** Мгновенно выравнивает поворот тела и головы (yBodyRot / yHeadRot) на сервере и всех клиентах (v1.5.8). */
    public static void alignBodyRotation(Entity e, float yaw) {
        if (e == null) return;
        e.setYBodyRot(yaw);
        e.setYHeadRot(yaw);
        if (e instanceof LivingEntity le) {
            le.yBodyRot = yaw;
            le.yBodyRotO = yaw;
            le.yHeadRot = yaw;
            le.yHeadRotO = yaw;
        }
        com.scriptcraft.network.BodyRotationPacket.sendToTrackingAndSelf(
                e, com.scriptcraft.network.BodyRotationPacket.snapBody(e.getUUID(), yaw));
    }

    /**
     * set yaw|pitch|body yaw|head yaw|rotation of <сущность|игрок> to <число> [<число>] (v1.5.8).
     */
    public record SetEntityRotation(
            EntityTarget target,
            @Nullable Expression yawExpr,
            @Nullable Expression pitchExpr,
            @Nullable Expression bodyYawExpr,
            @Nullable Expression headYawExpr,
            boolean alignBodyWithYaw
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Float setYaw = yawExpr != null ? (float) number(yawExpr, ctx) : null;
            Float setPitch = pitchExpr != null ? (float) Math.max(-90.0, Math.min(90.0, number(pitchExpr, ctx))) : null;
            Float setBody = bodyYawExpr != null ? (float) number(bodyYawExpr, ctx) : null;
            Float setHead = headYawExpr != null ? (float) number(headYawExpr, ctx) : null;

            for (Entity e : target.resolve(ctx)) {
                float curYaw = e.getYRot();
                float curPitch = e.getXRot();
                float curBody = (e instanceof LivingEntity le) ? le.yBodyRot : curYaw;
                float curHead = e.getYHeadRot();

                float newYaw = setYaw != null ? setYaw : curYaw;
                float newPitch = setPitch != null ? setPitch : curPitch;
                float newBody = setBody != null ? setBody : ((setYaw != null && alignBodyWithYaw) ? newYaw : curBody);
                float newHead = setHead != null ? setHead : (setYaw != null ? newYaw : curHead);

                byte flags = 0;
                if (setYaw != null) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_YAW;
                if (setPitch != null) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_PITCH;
                if (setBody != null || (setYaw != null && alignBodyWithYaw)) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_BODY;
                if (setHead != null || setYaw != null) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_HEAD;

                if (e instanceof ServerPlayer sp) {
                    if (setYaw != null || setPitch != null) {
                        // Телепорт с относительными координатами X/Y/Z — меняет углы мгновенно без отброса позиции!
                        sp.connection.teleport(sp.getX(), sp.getY(), sp.getZ(), newYaw, newPitch,
                                java.util.EnumSet.of(
                                        net.minecraft.world.entity.RelativeMovement.X,
                                        net.minecraft.world.entity.RelativeMovement.Y,
                                        net.minecraft.world.entity.RelativeMovement.Z));
                    }
                    if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_BODY) != 0) {
                        sp.setYBodyRot(newBody);
                        sp.yBodyRot = newBody;
                        sp.yBodyRotO = newBody;
                    }
                    if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_HEAD) != 0) {
                        sp.setYHeadRot(newHead);
                        sp.yHeadRot = newHead;
                        sp.yHeadRotO = newHead;
                    }
                    com.scriptcraft.network.BodyRotationPacket.sendToTrackingAndSelf(
                            sp, com.scriptcraft.network.BodyRotationPacket.setRot(
                                    sp.getUUID(), newYaw, newPitch, newBody, newHead, flags));
                } else {
                    if (setYaw != null) {
                        e.setYRot(newYaw);
                        e.yRotO = newYaw;
                    }
                    if (setPitch != null) {
                        e.setXRot(newPitch);
                        e.xRotO = newPitch;
                    }
                    if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_BODY) != 0) {
                        e.setYBodyRot(newBody);
                        if (e instanceof LivingEntity le) {
                            le.yBodyRot = newBody;
                            le.yBodyRotO = newBody;
                        }
                    }
                    if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_HEAD) != 0) {
                        e.setYHeadRot(newHead);
                        if (e instanceof LivingEntity le) {
                            le.yHeadRot = newHead;
                            le.yHeadRotO = newHead;
                        }
                    }
                    com.scriptcraft.network.BodyRotationPacket.sendToTrackingAndSelf(
                            e, com.scriptcraft.network.BodyRotationPacket.setRot(
                                    e.getUUID(), newYaw, newPitch, newBody, newHead, flags));
                }
            }
        }
    }

    /** align body of <target> [to <yaw>] / lock body of <target> [to <yaw>] / unlock body of <target> (v1.5.8). */
    public record BodyLockAction(EntityTarget target, byte mode, @Nullable Expression yawExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Float explicitYaw = yawExpr != null ? (float) number(yawExpr, ctx) : null;
            for (Entity e : target.resolve(ctx)) {
                if (mode == com.scriptcraft.network.BodyRotationPacket.MODE_SNAP_BODY) {
                    float yaw = explicitYaw != null ? explicitYaw : e.getYRot();
                    alignBodyRotation(e, yaw);
                } else if (mode == com.scriptcraft.network.BodyRotationPacket.MODE_LOCK_BODY) {
                    boolean followLook = explicitYaw == null;
                    float yaw = followLook ? e.getYRot() : explicitYaw;
                    e.setYBodyRot(yaw);
                    com.scriptcraft.network.BodyRotationPacket.sendToTrackingAndSelf(
                            e, com.scriptcraft.network.BodyRotationPacket.lockBody(e.getUUID(), yaw, followLook));
                } else {
                    com.scriptcraft.network.BodyRotationPacket.sendToTrackingAndSelf(
                            e, com.scriptcraft.network.BodyRotationPacket.unlockBody(e.getUUID()));
                }
            }
        }
    }

    /**
     * make <сущность|игрок> face|look at <сущность|игрок|локация|x y z>
     * rotate <сущность|игрок> towards|facing <сущность|игрок|локация|x y z>
     */
    public record MakeFaceAction(
            EntityTarget subject,
            @Nullable EntityTarget lookEntity,
            @Nullable Expression lookPlace,
            @Nullable Expression xExpr,
            @Nullable Expression yExpr,
            @Nullable Expression zExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double tx = 0, ty = 0, tz = 0;
            boolean found = false;
            if (xExpr != null && yExpr != null && zExpr != null) {
                tx = number(xExpr, ctx);
                ty = number(yExpr, ctx);
                tz = number(zExpr, ctx);
                found = true;
            } else if (lookEntity != null) {
                if (lookEntity instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                    ScriptLocation loc = ScriptLocation.decode(named.name().evaluate(ctx));
                    if (loc != null) {
                        tx = loc.x(); ty = loc.y(); tz = loc.z();
                        found = true;
                    }
                }
                if (!found) {
                    Entity le = lookEntity.first(ctx);
                    if (le != null) {
                        tx = le.getX();
                        ty = le.getEyeY();
                        tz = le.getZ();
                        found = true;
                    }
                }
            }
            if (!found && lookPlace != null) {
                ScriptLocation loc = Places.tryResolveLocation(lookPlace, ctx);
                if (loc != null) {
                    tx = loc.x();
                    ty = loc.y();
                    tz = loc.z();
                    found = true;
                }
            }
            if (!found) {
                return;
            }
            for (Entity e : subject.resolve(ctx)) {
                orientEntityTowards(e, tx, ty, tz);
            }
        }
    }

    public static void orientEntityTowards(Entity e, double tx, double ty, double tz) {
        double dx = tx - e.getX();
        double dy = ty - e.getEyeY();
        double dz = tz - e.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz < 1.0E-5D && Math.abs(dy) < 1.0E-5D) {
            return;
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(1.0E-5D, horiz)));
        if (e instanceof ServerPlayer sp) {
            sp.teleportTo(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ(), yaw, pitch);
            alignBodyRotation(sp, yaw);
        } else {
            e.setYRot(yaw);
            e.setXRot(pitch);
            alignBodyRotation(e, yaw);
        }
    }

    /**
     * teleport <сущность|игрок> to|in front of|behind <цель|локация|x y z> [facing <цель|локация|north|south|east|west>]
     */
    public record TeleportWithFacingAction(
            EntityTarget subject,
            @Nullable EntityTarget destEntity,
            @Nullable Expression destPlace,
            @Nullable Expression xExpr,
            @Nullable Expression yExpr,
            @Nullable Expression zExpr,
            @Nullable String facingCardinal,
            @Nullable EntityTarget facingEntity,
            @Nullable Expression facingPlace,
            @Nullable Expression fxExpr,
            @Nullable Expression fyExpr,
            @Nullable Expression fzExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ServerLevel destLvl = levelOf(ctx);
            double tx = 0, ty = 64, tz = 0;
            float baseYaw = 0f, basePitch = 0f;
            boolean hasBaseRot = false;

            if (xExpr != null && yExpr != null && zExpr != null) {
                tx = number(xExpr, ctx);
                ty = number(yExpr, ctx);
                tz = number(zExpr, ctx);
            } else if (destEntity != null) {
                boolean resolvedNamed = false;
                if (destEntity instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                    ScriptLocation loc = ScriptLocation.decode(named.name().evaluate(ctx));
                    if (loc != null) {
                        ServerLevel sl = Places.level(ctx.server(), loc);
                        if (sl != null) destLvl = sl;
                        tx = loc.x(); ty = loc.y(); tz = loc.z();
                        baseYaw = loc.yaw(); basePitch = loc.pitch();
                        hasBaseRot = true;
                        resolvedNamed = true;
                    }
                }
                if (!resolvedNamed) {
                    Entity de = destEntity.first(ctx);
                    if (de == null) return;
                    if (de.level() instanceof ServerLevel sl) destLvl = sl;
                    tx = de.getX(); ty = de.getY(); tz = de.getZ();
                    baseYaw = de.getYRot(); basePitch = de.getXRot();
                    hasBaseRot = true;
                }
            } else if (destPlace != null) {
                ScriptLocation loc = Places.require(destPlace, ctx);
                ServerLevel sl = Places.level(ctx.server(), loc);
                if (sl != null) destLvl = sl;
                tx = loc.x(); ty = loc.y(); tz = loc.z();
                baseYaw = loc.yaw(); basePitch = loc.pitch();
                hasBaseRot = true;
            } else {
                return;
            }

            Double lookX = null, lookY = null, lookZ = null;
            Float fixedYaw = null, fixedPitch = null;
            if (facingCardinal != null) {
                switch (facingCardinal) {
                    case "south" -> { fixedYaw = 0f; fixedPitch = 0f; }
                    case "west" -> { fixedYaw = 90f; fixedPitch = 0f; }
                    case "north" -> { fixedYaw = 180f; fixedPitch = 0f; }
                    case "east" -> { fixedYaw = -90f; fixedPitch = 0f; }
                    case "up" -> { fixedPitch = -90f; }
                    case "down" -> { fixedPitch = 90f; }
                }
            } else if (fxExpr != null && fyExpr != null && fzExpr != null) {
                lookX = number(fxExpr, ctx);
                lookY = number(fyExpr, ctx);
                lookZ = number(fzExpr, ctx);
            } else if (facingEntity != null) {
                Entity fe = facingEntity.first(ctx);
                if (fe != null) {
                    lookX = fe.getX();
                    lookY = fe.getEyeY();
                    lookZ = fe.getZ();
                }
            } else if (facingPlace != null) {
                ScriptLocation fl = Places.tryResolveLocation(facingPlace, ctx);
                if (fl != null) {
                    lookX = fl.x();
                    lookY = fl.y();
                    lookZ = fl.z();
                }
            }

            for (Entity e : subject.resolve(ctx)) {
                float yaw = hasBaseRot ? baseYaw : e.getYRot();
                float pitch = hasBaseRot ? basePitch : e.getXRot();
                if (fixedYaw != null) yaw = fixedYaw;
                if (fixedPitch != null) pitch = fixedPitch;
                if (lookX != null && lookY != null && lookZ != null) {
                    double dx = lookX - tx;
                    double dy = lookY - (ty + e.getEyeHeight());
                    double dz = lookZ - tz;
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    if (horiz > 1.0E-5D || Math.abs(dy) > 1.0E-5D) {
                        yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                        pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(1.0E-5D, horiz)));
                    }
                }
                if (e instanceof ServerPlayer sp) {
                    sp.teleportTo(destLvl, tx, ty, tz, yaw, pitch);
                    alignBodyRotation(sp, yaw);
                } else {
                    e.teleportTo(destLvl, tx, ty, tz, java.util.Set.of(), yaw, pitch);
                    alignBodyRotation(e, yaw);
                }
            }
        }
    }

    // ------------------------------------------------------------------ команды (allowCommandEffects)

    private static String command(Expression rawExpr, ExecutionContext ctx) {
        if (!ScriptCraftConfig.allowCommandEffects()) {
            throw new ScriptRuntimeException(Messages.get("effect.commands_disabled"));
        }
        // Из эффект-команды в чате команды доступны только операторам, даже если effectCommandsRequireOp=false:
        // иначе любой игрок получил бы права консоли.
        if (ctx.isEffectCommand() && (ctx.player() == null || !ctx.player().hasPermissions(2))) {
            throw new ScriptRuntimeException(Messages.get("effect.commands_need_op"));
        }
        String cmd;
        if (rawExpr instanceof Expression.Text t) {
            cmd = ctx.formatCommand(t.raw()).strip();
        } else {
            Object val = rawExpr.evaluate(ctx);
            cmd = val == null ? "" : Expression.toText(val).strip();
        }
        return cmd.startsWith("/") ? cmd.substring(1).strip() : cmd;
    }

    /** execute console command "say hi" — от имени сервера (полные права!). */
    public record ConsoleCommand(Expression rawExpr) implements Action {
        public ConsoleCommand(String raw) {
            this(new Expression.Text(raw));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String cmd = command(rawExpr, ctx);
            if (cmd.isEmpty()) {
                return;
            }
            MinecraftServer server = ctx.server();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), cmd);
        }
    }

    /** make player execute command "spawn" — с правами самого игрока. */
    public record PlayerCommand(Target target, Expression rawExpr) implements Action {
        public PlayerCommand(Target target, String raw) {
            this(target, new Expression.Text(raw));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = target.resolve(ctx);
            if (players.isEmpty()) {
                return;
            }
            boolean perPlayerCtx = ctx.player() == null;
            String sharedCmd = perPlayerCtx ? null : command(rawExpr, ctx);
            for (ServerPlayer p : players) {
                String cmd = perPlayerCtx ? command(rawExpr, ctx.forTargetPlayer(p)) : sharedCmd;
                if (cmd != null && !cmd.isEmpty()) {
                    ctx.server().getCommands().performPrefixedCommand(p.createCommandSourceStack(), cmd);
                }
            }
        }
    }

    // ------------------------------------------------------------------ кик, права, чат, мир

    /**
     * set block at x y z to stone / set block at {home} to air / set block at targeted block to glass.
     * Координаты без локации — мир игрока из контекста, иначе обычный мир. Ставится состояние блока по умолчанию.
     */
    public record SetBlock(Mode mode, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                           @Nullable Expression place, Expression block,
                           @Nullable Expression propsExpr, @Nullable Expression nbtExpr) implements Action {
        public enum Mode { LOOK, XYZ, PLACE }

        public SetBlock(Mode mode, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                        @Nullable Expression place, Expression block) {
            this(mode, x, y, z, place, block, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String rawBlock = Expression.toText(block.evaluate(ctx));
            String extraProps = propsExpr == null ? null : Expression.toText(propsExpr.evaluate(ctx));
            String extraNbt = nbtExpr == null ? null : Expression.toText(nbtExpr.evaluate(ctx));
            BlockStateHelper.ParsedBlockSpec spec = BlockStateHelper.parseBlockSpec(rawBlock);
            BlockState state = BlockStateHelper.buildState(rawBlock, extraProps);

            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                throw new ScriptRuntimeException(Messages.get("effect.no_block"));
            }
            BlockPos pos = posHolder[0];
            com.scriptcraft.world.BlockStorageManager.onBlockReplaced(level, pos, false);
            level.setBlock(pos, state, 3);
            String nbtToApply = extraNbt != null && !extraNbt.isBlank() ? extraNbt : spec.nbtSpec();
            if (nbtToApply != null && !nbtToApply.isBlank()) {
                BlockStateHelper.applyNbt(level, pos, nbtToApply, true);
            }
        }
    }

    private static Block resolveBlock(@Nullable Object raw) {
        String text = Expression.toText(raw).strip();
        String id = text.toLowerCase(java.util.Locale.ROOT);
        Block bound = com.scriptcraft.registry.Bindings.current().resolveBlock(id);
        if (bound != null) {
            return bound;
        }
        throw new ScriptRuntimeException(Messages.get("effect.unknown_block", text));
    }

    /** kick player [due to "причина"] */
    public record Kick(Target target, @Nullable String reason) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Component message = Component.literal(reason == null ? "Kicked" : ctx.format(reason));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.connection.disconnect(message);
            }
        }
    }

    /** ban player [due to|because|for "причина"]. Оффлайн-имя банится, если сервер уже видел этот профиль. */
    public record Ban(Target target, @Nullable String reason) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String why = reason == null ? "Banned" : ctx.format(reason);
            if (target instanceof Target.Local local) {
                Object value = ctx.local(local.name());
                if (value instanceof ServerPlayer player) {
                    banAndKick(ctx, player.getGameProfile(), why);
                    return;
                }
            }
            List<ServerPlayer> players = target.resolve(ctx);
            if (!players.isEmpty()) {
                for (ServerPlayer player : players) {
                    banAndKick(ctx, player.getGameProfile(), why);
                }
                return;
            }
            String name = storedName(target, ctx);
            if (name == null) {
                return;
            }
            GameProfile profile = profileByName(ctx, name);
            if (profile == null || profile.getId() == null) {
                throw new ScriptRuntimeException(Messages.get("effect.ban_unknown", name));
            }
            banAndKick(ctx, profile, why);
        }
    }

    private static void banAndKick(ExecutionContext ctx, GameProfile profile, String why) {
        if (profile.getId() == null) {
            throw new ScriptRuntimeException(Messages.get("effect.ban_unknown", profile.getName()));
        }
        UserBanList bans = ctx.server().getPlayerList().getBans();
        bans.add(new UserBanListEntry(profile, new Date(), "ScriptCraft", null, why));
        ServerPlayer live = ctx.server().getPlayerList().getPlayer(profile.getId());
        if (live != null) {
            live.connection.disconnect(Component.literal(why));
        }
    }

    @Nullable
    static String storedName(Target target, ExecutionContext ctx) {
        if (target instanceof Target.LookTarget) {
            ServerPlayer sp = target.first(ctx);
            if (sp != null) return sp.getGameProfile().getName();
            String t = plainName(ctx.placeholder("target"));
            return t != null ? t : plainName(ctx.placeholder("target_name"));
        }
        if (target instanceof Target.Named named) {
            return plainName(Expression.toText(named.name().evaluate(ctx)));
        }
        if (target instanceof Target.Local local) {
            return plainName(Expression.toText(ctx.local(local.name())));
        }
        return null;
    }

    @Nullable
    private static String plainName(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String name = raw.strip();
        if (name.isEmpty() || name.equals("<none>")) {
            return null;
        }
        return name;
    }

    @Nullable
    static GameProfile profileByName(ExecutionContext ctx, String name) {
        if (ctx.server() == null || name == null || name.isBlank()) {
            return null;
        }
        ServerPlayer live = ctx.server().getPlayerList().getPlayerByName(name.strip());
        if (live != null) {
            return live.getGameProfile();
        }
        var cache = ctx.server().getProfileCache();
        if (cache != null) {
            GameProfile cached = cache.get(name.strip()).orElse(null);
            if (cached != null) {
                return cached;
            }
        }
        OfflinePlayers.Ref ref = OfflinePlayers.parseOfflinePlayer(ctx.server(), name);
        return ref != null ? new GameProfile(ref.uuid(), ref.name()) : null;
    }

    static boolean isBanned(ExecutionContext ctx, @Nullable GameProfile profile) {
        return profile != null && profile.getId() != null && ctx.server().getPlayerList().getBans().isBanned(profile);
    }

    static boolean isBannedName(ExecutionContext ctx, String name) {
        return isBanned(ctx, profileByName(ctx, name));
    }

    /** op player / deop player */
    public record ChangeOp(Target target, boolean op) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            var list = ctx.server().getPlayerList();
            for (ServerPlayer p : target.resolve(ctx)) {
                if (op) {
                    list.op(p.getGameProfile());
                } else {
                    list.deop(p.getGameProfile());
                }
            }
        }
    }

    /** spawn|create [colored] light <id> at <loc|x y z|target> / following <target|entity> color #HEX [radius R] [intensity I] */
    public record SpawnColoredLight(
            String lightId,
            @Nullable Target atTarget,
            @Nullable EntityTarget atEntity,
            @Nullable Expression atPlace,
            @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
            boolean followEntity,
            Expression colorExpr,
            @Nullable Expression radiusExpr,
            @Nullable Expression intensityExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = ctx.format(lightId);
            int rgb = parseHexRgb(Expression.toText(colorExpr.evaluate(ctx)));
            float radius = radiusExpr == null ? 10f : (float) number(radiusExpr, ctx);
            float intensity = intensityExpr == null ? 1.0f : (float) number(intensityExpr, ctx);

            if (followEntity) {
                List<? extends net.minecraft.world.entity.Entity> srcs = atEntity != null
                        ? atEntity.resolve(ctx)
                        : (atTarget != null ? atTarget.resolve(ctx) : List.of());
                if (!srcs.isEmpty()) {
                    net.minecraft.world.entity.Entity e = srcs.get(0);
                    if (e.level() instanceof ServerLevel sl) {
                        ColoredLightManager.spawn(ctx.server(), id, sl,
                                e.getX(), e.getY() + e.getBbHeight() * 0.65, e.getZ(),
                                e.getId(), rgb, radius, intensity);
                    }
                }
                return;
            }
            if (x != null && y != null && z != null) {
                ColoredLightManager.spawn(ctx.server(), id, levelOf(ctx),
                        number(x, ctx), number(y, ctx), number(z, ctx), -1, rgb, radius, intensity);
                return;
            }
            if (atPlace != null) {
                ScriptLocation loc = Places.require(atPlace, ctx);
                ColoredLightManager.spawn(ctx.server(), id, Places.level(ctx.server(), loc),
                        loc.x(), loc.y(), loc.z(), -1, rgb, radius, intensity);
                return;
            }
            if (atEntity != null) {
                List<? extends net.minecraft.world.entity.Entity> srcs = atEntity.resolve(ctx);
                if (!srcs.isEmpty() && srcs.get(0).level() instanceof ServerLevel sl) {
                    net.minecraft.world.entity.Entity e = srcs.get(0);
                    ColoredLightManager.spawn(ctx.server(), id, sl,
                            e.getX(), e.getY() + e.getBbHeight() * 0.65, e.getZ(), -1, rgb, radius, intensity);
                }
                return;
            }
            if (atTarget != null) {
                ScriptLocation loc = Places.fromNamed(atTarget, ctx);
                if (loc != null) {
                    ColoredLightManager.spawn(ctx.server(), id, Places.level(ctx.server(), loc),
                            loc.x(), loc.y(), loc.z(), -1, rgb, radius, intensity);
                    return;
                }
                List<ServerPlayer> ps = atTarget.resolve(ctx);
                if (!ps.isEmpty()) {
                    ServerPlayer p = ps.get(0);
                    ColoredLightManager.spawn(ctx.server(), id, p.serverLevel(),
                            p.getX(), p.getY() + p.getEyeHeight() * 0.8, p.getZ(), -1, rgb, radius, intensity);
                }
            }
        }
    }

    /** set [colored] light <id> color|radius|intensity to <val> */
    public record UpdateColoredLight(String lightId, String prop, Expression valueExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = ctx.format(lightId);
            switch (prop) {
                case "color" -> ColoredLightManager.updateColor(ctx.server(), id, parseHexRgb(Expression.toText(valueExpr.evaluate(ctx))));
                case "radius" -> ColoredLightManager.updateRadius(ctx.server(), id, (float) number(valueExpr, ctx));
                case "intensity" -> ColoredLightManager.updateIntensity(ctx.server(), id, (float) number(valueExpr, ctx));
            }
        }
    }

    /** move [colored] light <id> to <loc|x y z|target> */
    public record MoveColoredLight(String lightId, @Nullable Target atTarget, @Nullable Expression atPlace,
                                   @Nullable Expression x, @Nullable Expression y, @Nullable Expression z) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = ctx.format(lightId);
            if (x != null && y != null && z != null) {
                ColoredLightManager.move(ctx.server(), id, levelOf(ctx), number(x, ctx), number(y, ctx), number(z, ctx));
                return;
            }
            if (atPlace != null) {
                ScriptLocation loc = Places.require(atPlace, ctx);
                ColoredLightManager.move(ctx.server(), id, Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z());
                return;
            }
            if (atTarget != null) {
                ScriptLocation loc = Places.fromNamed(atTarget, ctx);
                if (loc != null) {
                    ColoredLightManager.move(ctx.server(), id, Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z());
                    return;
                }
                List<ServerPlayer> ps = atTarget.resolve(ctx);
                if (!ps.isEmpty()) {
                    ServerPlayer p = ps.get(0);
                    ColoredLightManager.move(ctx.server(), id, p.serverLevel(), p.getX(), p.getY() + 1.0, p.getZ());
                }
            }
        }
    }

    /** remove|delete|clear [colored] light <id> */
    public record RemoveColoredLight(String lightId) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ColoredLightManager.remove(ctx.server(), ctx.format(lightId));
        }
    }

    /** clear|remove all [colored] lights */
    public record ClearColoredLights() implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ColoredLightManager.clearAll(ctx.server());
        }
    }

    private static int parseHexRgb(String raw) {
        if (raw == null) return 0xFFFFFF;
        String s = raw.strip();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            if (s.length() == 8) {
                return (int) (Long.parseLong(s, 16) & 0x00FFFFFFL);
            }
            if (s.length() == 6) {
                return Integer.parseInt(s, 16) & 0x00FFFFFF;
            }
            if (s.length() == 3) {
                int r = Integer.parseInt(s.substring(0, 1), 16) * 17;
                int g = Integer.parseInt(s.substring(1, 2), 16) * 17;
                int b = Integer.parseInt(s.substring(2, 3), 16) * 17;
                return (r << 16) | (g << 8) | b;
            }
        } catch (NumberFormatException ignored) {
        }
        return switch (s.toLowerCase(java.util.Locale.ROOT)) {
            case "red" -> 0xFF3333;
            case "green" -> 0x33FF55;
            case "blue" -> 0x3388FF;
            case "cyan", "aqua" -> 0x22EEFF;
            case "yellow", "gold" -> 0xFFDD33;
            case "orange" -> 0xFF8822;
            case "purple", "violet" -> 0xBB44FF;
            case "pink", "magenta" -> 0xFF44BB;
            case "white" -> 0xFFFFFF;
            default -> 0xFFFFFF;
        };
    }

    /** set join|quit message to "..." / "" — подмена или скрытие ванильного сообщения входа/выхода. */
    public record SetJoinQuitMessage(boolean join, @Nullable Expression textExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ServerPlayer p = ctx.player();
            if (p == null) return;
            String text = textExpr == null ? "" : Expression.toText(textExpr.evaluate(ctx));
            if (join) {
                JoinQuitMessages.setJoinMessage(p, text);
            } else {
                JoinQuitMessages.setQuitMessage(p, text);
            }
        }
    }

    /** make player say "текст"/<выражение> — сообщение в чат от имени игрока (или команда, если начинается с /). */
    public record Say(Target target, Expression textExpr) implements Action {
        public Say(Target target, String text) {
            this(target, new Expression.Text(text));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String body = Expression.toText(textExpr.evaluate(ctx));
            if (body == null || body.isBlank() || "<none>".equals(body)) return;
            for (ServerPlayer p : target.resolve(ctx)) {
                if (body.startsWith("/") && body.length() > 1) {
                    ctx.server().getCommands().performPrefixedCommand(p.createCommandSourceStack(), body.substring(1));
                } else {
                    Component line = Component.translatable("chat.type.text", p.getDisplayName(), com.scriptcraft.util.TextFormat.format(body));
                    ctx.server().getPlayerList().broadcastSystemMessage(line, false);
                }
            }
        }
    }

    /** log "текст"/<выражение> — строка в лог сервера. */
    public record Log(Expression textExpr) implements Action {
        public Log(String text) {
            this(new Expression.Text(text));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ScriptCraft.LOGGER.info("[Script] {}", Expression.toText(textExpr.evaluate(ctx)));
        }
    }

    /** close inventory of player */
    public record CloseInventory(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                p.closeContainer();
            }
        }
    }

    /** wake up player */
    public record Wake(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                if (p.isSleeping()) {
                    p.stopSleeping();
                }
            }
        }
    }

    /** set walk speed / fly speed of player to N (ванильные значения: ходьба 0.1, полёт 0.05). */
    public record SetSpeed(Target target, boolean flying, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float v = (float) Math.max(0, Math.min(1, number(value, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                if (flying) {
                    p.getAbilities().setFlyingSpeed(v);
                } else {
                    p.getAbilities().setWalkingSpeed(v);
                }
                p.onUpdateAbilities();
            }
        }
    }

    /** set air of player to N */
    public record SetAir(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int v = (int) number(value, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                p.setAirSupply(Math.max(0, Math.min(p.getMaxAirSupply(), v)));
            }
        }
    }

    /** set absorption of player to N */
    public record SetAbsorption(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float v = (float) Math.max(0, Math.min(2048, number(value, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.setAbsorptionAmount(v);
            }
        }
    }

    /** strike [fake|effect] lightning at <сущность|игрок|x y z>. */
    public record Lightning(@Nullable EntityTarget target, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                            boolean visualOnly) implements Action {
        public Lightning(@Nullable Target target, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z) {
            this(target == null ? null : new EntityTarget.Players(target), x, y, z, false);
        }

        public Lightning(@Nullable Target target, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z, boolean visualOnly) {
            this(target == null ? null : new EntityTarget.Players(target), x, y, z, visualOnly);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            if (x != null && y != null && z != null) {
                bolt(levelOf(ctx), number(x, ctx), number(y, ctx), number(z, ctx), visualOnly);
                return;
            }
            if (target instanceof EntityTarget.Players pl) {
                ScriptLocation loc = Places.fromNamed(pl.target(), ctx);
                if (loc != null) {
                    bolt(Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z(), visualOnly);
                    return;
                }
            }
            if (target != null) {
                for (Entity e : target.resolve(ctx)) {
                    if (e.level() instanceof ServerLevel sl) {
                        bolt(sl, e.getX(), e.getY(), e.getZ(), visualOnly);
                    }
                }
            }
        }
    }

    /** strike [fake|effect] lightning at location of player / at {переменная}. */
    public record LightningAt(Expression place, boolean visualOnly) implements Action {
        public LightningAt(Expression place) {
            this(place, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ScriptLocation loc = Places.require(place, ctx);
            bolt(Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z(), visualOnly);
        }
    }

    /** set time to day|night|noon|midnight|<число> — во всех мирах. */
    public record SetTime(Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            long time = timeOf(value.evaluate(ctx));
            for (ServerLevel level : ctx.server().getAllLevels()) {
                level.setDayTime(time);
            }
        }

        private static long timeOf(Object v) {
            if (v instanceof String s) {
                long named = switch (s.strip().toLowerCase(java.util.Locale.ROOT)) {
                    case "day", "daytime" -> 1000;
                    case "noon" -> 6000;
                    case "sunset", "evening" -> 12000;
                    case "night" -> 13000;
                    case "midnight" -> 18000;
                    case "sunrise" -> 23000;
                    default -> Long.MIN_VALUE;
                };
                if (named != Long.MIN_VALUE) {
                    return named;
                }
            }
            Double n = Expression.toNumber(v);
            if (n == null) {
                throw new ScriptRuntimeException(com.scriptcraft.lang.Phrase.pick(
                        "unknown time: " + Expression.toText(v) + " (day, noon, night, midnight or a tick number)",
                        "неизвестное время: " + Expression.toText(v) + " (day, noon, night, midnight или число тиков)"));
            }
            return Math.floorMod(n.longValue(), 24000L);
        }
    }

    /** set weather to clear|rain|thunder [for N seconds] — во всех мирах. */
    public record SetWeather(String kind, @Nullable Expression seconds) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int duration = seconds == null ? 6000 : ticks(number(seconds, ctx));
            boolean rain = kind.equals("rain") || kind.equals("thunder");
            boolean thunder = kind.equals("thunder");
            for (ServerLevel level : ctx.server().getAllLevels()) {
                if (rain) {
                    level.setWeatherParameters(0, duration, true, thunder);
                } else {
                    level.setWeatherParameters(duration, 0, false, false);
                }
            }
        }
    }

    /** drop [N] <предмет> [named ...] [with lore ...] [with nbt ...] at <цель> */
    public record DropItem(Target target, String itemId, @Nullable Expression count,
                           @Nullable Expression name, @Nullable List<Expression> lore,
                           @Nullable Expression nbt) implements Action {
        public DropItem(Target target, String itemId, @Nullable Expression count) {
            this(target, itemId, count, null, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ItemStack proto = stackOf(itemId, ctx);
            applyItemDecorations(proto, name, lore, nbt, ctx);
            int total = itemCount(count, ctx);
            ScriptLocation loc = Places.fromNamed(target, ctx);
            if (loc != null) {
                dropStacks(ctx, loc, proto, total);
                return;
            }
            for (ServerPlayer p : target.resolve(ctx)) {
                giveDrop(p, proto, total);
            }
        }
    }

    /** drop player's tool at player / drop diamond at location of targeted block. */
    public record DropExpr(Expression item, @Nullable Expression count, @Nullable Target atPlayer,
                           @Nullable Expression atPlace, @Nullable Expression name,
                           @Nullable List<Expression> lore, @Nullable Expression nbt) implements Action {
        public DropExpr(Expression item, @Nullable Expression count, @Nullable Target atPlayer, @Nullable Expression atPlace) {
            this(item, count, atPlayer, atPlace, null, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ItemStack proto = ItemStacks.create(itemText(item, ctx), 1);
            applyItemDecorations(proto, name, lore, nbt, ctx);
            int total = itemCount(count, ctx);
            if (atPlace != null) {
                dropStacks(ctx, Places.require(atPlace, ctx), proto, total);
                return;
            }
            ScriptLocation loc = Places.fromNamed(atPlayer, ctx);
            if (loc != null) {
                dropStacks(ctx, loc, proto, total);
                return;
            }
            for (ServerPlayer p : atPlayer.resolve(ctx)) {
                giveDrop(p, proto, total);
            }
        }
    }

    /**
     * teleport player to spawn — точка возрождения (кровать), иначе спавн обычного мира.
     * teleport player to world spawn — общий спавн обычного мира.
     */
    public record TeleportSpawn(Target target, boolean worldSpawn) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                ServerLevel level;
                BlockPos pos;
                float yaw = p.getYRot();
                if (worldSpawn) {
                    level = ctx.server().overworld();
                    pos = level.getSharedSpawnPos();
                    yaw = level.getSharedSpawnAngle();
                } else {
                    ResourceKey<Level> dim = p.getRespawnDimension();
                    BlockPos bed = p.getRespawnPosition();
                    level = ctx.server().getLevel(dim);
                    if (bed == null || level == null) {
                        level = ctx.server().overworld();
                        pos = level.getSharedSpawnPos();
                        yaw = level.getSharedSpawnAngle();
                    } else {
                        pos = bed;
                    }
                }
                p.teleportTo(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, yaw, p.getXRot());
                alignBodyRotation(p, yaw);
            }
        }
    }

    /** set spawn of player — здесь; set spawn of player to x y z — в его текущем мире. */
    public record SetSpawn(Target target, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Double tx = x == null ? null : number(x, ctx);
            Double ty = y == null ? null : number(y, ctx);
            Double tz = z == null ? null : number(z, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                BlockPos pos = tx == null
                        ? p.blockPosition()
                        : BlockPos.containing(tx, ty, tz);
                p.setRespawnPosition(p.serverLevel().dimension(), pos, p.getYRot(), true, false);
            }
        }
    }

    /** set spawn of player to {дом} / to location of targeted block. */
    public record SetSpawnAt(Target target, Expression place) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ScriptLocation loc = Places.require(place, ctx);
            ServerLevel level = Places.level(ctx.server(), loc);
            BlockPos pos = BlockPos.containing(loc.x(), loc.y(), loc.z());
            for (ServerPlayer p : target.resolve(ctx)) {
                p.setRespawnPosition(level.dimension(), pos, loc.yaw(), true, false);
            }
        }
    }

    /** set velocity of <сущность|игрок> to x y z */
    public record SetVelocity(EntityTarget target, Expression x, Expression y, Expression z) implements Action {
        public SetVelocity(Target target, Expression x, Expression y, Expression z) {
            this(new EntityTarget.Players(target), x, y, z);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            double vx = number(x, ctx), vy = number(y, ctx), vz = number(z, ctx);
            for (Entity e : target.resolve(ctx)) {
                motion(e, vx, vy, vz);
            }
        }
    }

    /** set velocity of <сущность|игрок> to vector(x, y, z) */
    public record SetVelocityVec(EntityTarget target, Expression vector) implements Action {
        public SetVelocityVec(Target target, Expression vector) {
            this(new EntityTarget.Players(target), vector);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            Object raw = vector.evaluate(ctx);
            double[] vec = ScriptLocation.decodeVec(raw);
            if (vec == null) {
                throw new ScriptRuntimeException("ожидается vector(x, y, z), а не '" + Expression.toText(raw) + "'");
            }
            for (Entity e : target.resolve(ctx)) {
                motion(e, vec[0], vec[1], vec[2]);
            }
        }
    }

    /** launch <сущность|игрок> upwards|forwards [by N] */
    public record Launch(EntityTarget target, boolean forwards, @Nullable Expression speed) implements Action {
        public Launch(Target target, boolean forwards, @Nullable Expression speed) {
            this(new EntityTarget.Players(target), forwards, speed);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            double v = speed == null ? (forwards ? 1.5 : 1.2) : Math.max(-8, Math.min(8, number(speed, ctx)));
            for (Entity e : target.resolve(ctx)) {
                if (forwards) {
                    Vec3 look = e.getLookAngle();
                    motion(e, look.x * v, look.y * v, look.z * v);
                } else {
                    motion(e, 0, v, 0);
                }
            }
        }
    }

    /** Режим относительного толчка: от источника, к источнику или по направлению взгляда источника. */
    public enum PushMode {
        AWAY,
        TOWARDS,
        LOOK
    }

    /** push <цель-сущность> upwards|downwards|forwards|backwards|north|south|east|west [with force N] */
    public record Push(EntityTarget target, String direction, @Nullable Expression force) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double v = force == null ? 1.0 : Math.max(-8, Math.min(8, number(force, ctx)));
            String dir = direction.toLowerCase(java.util.Locale.ROOT);
            for (Entity e : target.resolve(ctx)) {
                Vec3 cur = e.getDeltaMovement();
                Vec3 look = e.getLookAngle();
                double dx = 0, dy = 0, dz = 0;
                switch (dir) {
                    case "up", "upwards" -> dy = v;
                    case "down", "downwards" -> dy = -v;
                    case "forward", "forwards" -> { dx = look.x * v; dy = look.y * v; dz = look.z * v; }
                    case "backward", "backwards" -> { dx = -look.x * v; dy = -look.y * v; dz = -look.z * v; }
                    case "north" -> dz = -v;
                    case "south" -> dz = v;
                    case "east" -> dx = v;
                    case "west" -> dx = -v;
                    default -> dy = v;
                }
                motion(e, cur.x + dx, cur.y + dy, cur.z + dz);
            }
        }
    }

    /**
     * push <цель-сущность> away from|from|towards|in direction of <источник> [with force N].
     * Позволяет толкнуть targeted entity / targeted player / player от игрока, другой сущности или точки.
     */
    public record PushFrom(EntityTarget target, @Nullable EntityTarget sourceEntity,
                           @Nullable Expression sourceLocation, PushMode mode,
                           @Nullable Expression force) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double v = force == null ? 1.0 : Math.max(-8, Math.min(8, number(force, ctx)));
            Entity srcEntity = null;
            Vec3 srcPos = null;
            Vec3 srcLook = null;
            if (sourceEntity != null) {
                srcEntity = sourceEntity.first(ctx);
                if (srcEntity != null) {
                    srcPos = srcEntity.position();
                    srcLook = srcEntity.getLookAngle();
                } else if (sourceEntity instanceof EntityTarget.Players players && players.target() instanceof Target.Named named) {
                    ScriptLocation loc = Places.fromNamed(named, ctx);
                    if (loc != null) {
                        srcPos = new Vec3(loc.x(), loc.y(), loc.z());
                    }
                }
            } else if (sourceLocation != null) {
                ScriptLocation loc = Places.require(sourceLocation, ctx);
                srcPos = new Vec3(loc.x(), loc.y(), loc.z());
            }
            if (srcPos == null && (mode != PushMode.LOOK || srcLook == null)) {
                return;
            }
            for (Entity e : target.resolve(ctx)) {
                if (srcEntity != null && e == srcEntity && mode != PushMode.LOOK) {
                    continue;
                }
                Vec3 dir;
                if (mode == PushMode.LOOK) {
                    dir = srcLook != null ? srcLook : e.getLookAngle();
                } else if (mode == PushMode.AWAY) {
                    Vec3 diff = e.position().subtract(srcPos);
                    if (diff.lengthSqr() < 1.0e-6) {
                        dir = srcLook != null ? srcLook : e.getLookAngle();
                    } else {
                        dir = diff.normalize();
                    }
                } else {
                    Vec3 diff = srcPos.subtract(e.position());
                    if (diff.lengthSqr() < 1.0e-6) {
                        continue;
                    }
                    dir = diff.normalize();
                }
                Vec3 cur = e.getDeltaMovement();
                double dx = dir.x * v;
                double dy = dir.y * v;
                double dz = dir.z * v;
                if (mode == PushMode.AWAY && v > 0 && e.onGround() && dy < 0.25) {
                    dy = Math.max(dy, Math.min(0.35, 0.2 * v));
                }
                motion(e, cur.x + dx, cur.y + dy, cur.z + dz);
            }
        }
    }

    /** explode / create [safe] explosion at ... [with force|power N]. */
    public record Explode(@Nullable EntityTarget target, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                          @Nullable Expression force, boolean safe) implements Action {
        public Explode(@Nullable Target target, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                       @Nullable Expression force) {
            this(target == null ? null : new EntityTarget.Players(target), x, y, z, force, false);
        }

        public Explode(@Nullable Target target, @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                       @Nullable Expression force, boolean safe) {
            this(target == null ? null : new EntityTarget.Players(target), x, y, z, force, safe);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            float power = force == null ? 3f : (float) Math.max(0, Math.min(8, number(force, ctx)));
            Level.ExplosionInteraction mode = safe ? Level.ExplosionInteraction.NONE : Level.ExplosionInteraction.BLOCK;
            if (x != null && y != null && z != null) {
                levelOf(ctx).explode(null, number(x, ctx), number(y, ctx), number(z, ctx), power, mode);
                return;
            }
            if (target instanceof EntityTarget.Players pl) {
                ScriptLocation loc = Places.fromNamed(pl.target(), ctx);
                if (loc != null) {
                    Places.level(ctx.server(), loc).explode(null, loc.x(), loc.y(), loc.z(), power, mode);
                    return;
                }
            }
            if (target != null) {
                for (Entity e : target.resolve(ctx)) {
                    if (e.level() instanceof ServerLevel sl) {
                        sl.explode(null, e.getX(), e.getY(), e.getZ(), power, mode);
                    }
                }
            }
        }
    }

    /** explode / create [safe] explosion at location of player [with force|power N]. */
    public record ExplodeAt(Expression place, @Nullable Expression force, boolean safe) implements Action {
        public ExplodeAt(Expression place, @Nullable Expression force) {
            this(place, force, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            float power = force == null ? 3f : (float) Math.max(0, Math.min(8, number(force, ctx)));
            Level.ExplosionInteraction mode = safe ? Level.ExplosionInteraction.NONE : Level.ExplosionInteraction.BLOCK;
            ScriptLocation loc = Places.require(place, ctx);
            Places.level(ctx.server(), loc).explode(null, loc.x(), loc.y(), loc.z(), power, mode);
        }
    }

    /**
     * spawn particle [ring|circle] <id> [block|itemId] [at <x y z | entity | location>]
     *   [count N] [speed S] [offset dx dy dz] [color #RRGGBB] [scale S] [radius R] [points N] [for <listeners>]
     */
    public record SpawnParticle(Expression particleId, @Nullable String extraParam,
                                @Nullable EntityTarget entityTarget, @Nullable Expression place,
                                @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                @Nullable Expression offsetVec,
                                @Nullable Expression count, @Nullable Expression speed,
                                @Nullable Expression dx, @Nullable Expression dy, @Nullable Expression dz,
                                @Nullable Expression colorExpr, @Nullable Expression colorEndExpr,
                                @Nullable Expression scale,
                                @Nullable Target listeners) implements Action {

        public SpawnParticle(Expression particleId, @Nullable String extraParam,
                             @Nullable EntityTarget entityTarget, @Nullable Expression place,
                             @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                             @Nullable Expression offsetVec,
                             @Nullable Expression count, @Nullable Expression speed,
                             @Nullable Expression dx, @Nullable Expression dy, @Nullable Expression dz,
                             @Nullable String hexColor, @Nullable Expression scale,
                             @Nullable Target listeners) {
            this(particleId, extraParam, entityTarget, place, x, y, z, offsetVec, count, speed, dx, dy, dz,
                    hexColor == null ? null : new Expression.Text(hexColor), null, scale, listeners);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String rawPart = Expression.toText(particleId.evaluate(ctx)).strip();
            if (rawPart.length() >= 2 && ((rawPart.startsWith("\"") && rawPart.endsWith("\""))
                    || (rawPart.startsWith("'") && rawPart.endsWith("'")))) {
                rawPart = rawPart.substring(1, rawPart.length() - 1).strip();
            }
            // Если id объявлен через define particle — шлём кастомный VFX-пакет со всеми оверрайдами (и поддержкой {loc}!)
            if (com.scriptcraft.script.ScriptLoader.getProgram().particle(rawPart) != null) {
                Integer cntOv = count == null ? null : (int) Math.round(number(count, ctx));
                String colStr = colorExpr == null ? null : Expression.toText(colorExpr.evaluate(ctx)).strip();
                String colEndStr = colorEndExpr == null ? null : Expression.toText(colorEndExpr.evaluate(ctx)).strip();
                Float scOv = scale == null ? null : (float) Math.max(0.05, Math.min(8.0, number(scale, ctx)));
                Float spdOv = speed == null ? null : (float) Math.max(0.05, Math.min(20.0, number(speed, ctx)));
                double vdx = 0.0, vdy = 0.0, vdz = 0.0;
                if (offsetVec != null) {
                    double[] v = ScriptLocation.decodeVec(offsetVec.evaluate(ctx));
                    if (v != null && v.length >= 3) { vdx = v[0]; vdy = v[1]; vdz = v[2]; }
                }
                if (x != null && y != null && z != null) {
                    ServerPlayer ref = ctx.player();
                    double px = evalCoord(x, ctx, ref != null ? ref.getX() : 0.0) + vdx;
                    double py = evalCoord(y, ctx, ref != null ? ref.getY() : 0.0) + vdy;
                    double pz = evalCoord(z, ctx, ref != null ? ref.getZ() : 0.0) + vdz;
                    V144Actions.trySpawnCustomParticle(ctx, rawPart, levelOf(ctx), px, py, pz, cntOv, null, colStr, colEndStr, scOv, spdOv, listeners);
                    return;
                }
                if (place != null) {
                    ScriptLocation loc = Places.require(place, ctx);
                    V144Actions.trySpawnCustomParticle(ctx, rawPart, Places.level(ctx.server(), loc), loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, cntOv, null, colStr, colEndStr, scOv, spdOv, listeners);
                    return;
                }
                if (entityTarget != null) {
                    if (entityTarget instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                        ScriptLocation loc = ScriptLocation.decode(named.name().evaluate(ctx));
                        if (loc != null) {
                            V144Actions.trySpawnCustomParticle(ctx, rawPart, Places.level(ctx.server(), loc), loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, cntOv, null, colStr, colEndStr, scOv, spdOv, listeners);
                            return;
                        }
                    }
                    for (Entity ent : entityTarget.resolve(ctx)) {
                        if (ent.level() instanceof ServerLevel sLevel) {
                            double yOff = offsetVec != null ? 0.0 : Math.max(0.2, ent.getBbHeight() * 0.55);
                            V144Actions.trySpawnCustomParticle(ctx, rawPart, sLevel, ent.getX() + vdx, ent.getY() + yOff + vdy, ent.getZ() + vdz, cntOv, null, colStr, colEndStr, scOv, spdOv, listeners);
                        }
                    }
                    return;
                }
            }
            float dustScale = scale == null ? 1.0f : (float) Math.max(0.05, Math.min(4.0, number(scale, ctx)));
            String extra = extraParam == null ? null : ctx.format(extraParam).strip();
            String colStr = colorExpr == null ? null : Expression.toText(colorExpr.evaluate(ctx)).strip();
            String colEndStr = colorEndExpr == null ? null : Expression.toText(colorEndExpr.evaluate(ctx)).strip();
            ParticleOptions opts = resolveParticle(rawPart, colStr, colEndStr, dustScale, extra);

            int cnt = count == null ? 12 : (int) Math.max(0, Math.min(1000, Math.round(number(count, ctx))));
            double spd = speed == null ? 0.05 : Math.max(0.0, Math.min(10.0, number(speed, ctx)));
            double ox = dx == null ? (cnt == 0 ? 0.0 : 0.25) : Math.max(-32.0, Math.min(32.0, number(dx, ctx)));
            double oy = dy == null ? (cnt == 0 ? 0.0 : 0.25) : Math.max(-32.0, Math.min(32.0, number(dy, ctx)));
            double oz = dz == null ? (cnt == 0 ? 0.0 : 0.25) : Math.max(-32.0, Math.min(32.0, number(ozExpr(dz), ctx)));

            double vdx = 0.0, vdy = 0.0, vdz = 0.0;
            if (offsetVec != null) {
                double[] v = ScriptLocation.decodeVec(offsetVec.evaluate(ctx));
                if (v != null && v.length >= 3) {
                    vdx = v[0];
                    vdy = v[1];
                    vdz = v[2];
                }
            }

            if (x != null && y != null && z != null) {
                ServerPlayer ref = ctx.player();
                double px = evalCoord(x, ctx, ref != null ? ref.getX() : 0.0) + vdx;
                double py = evalCoord(y, ctx, ref != null ? ref.getY() : 0.0) + vdy;
                double pz = evalCoord(z, ctx, ref != null ? ref.getZ() : 0.0) + vdz;
                emit(ctx, levelOf(ctx), opts, px, py, pz, cnt, ox, oy, oz, spd, listeners);
                return;
            }
            if (place != null) {
                ScriptLocation loc = Places.require(place, ctx);
                emit(ctx, Places.level(ctx.server(), loc), opts, loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, cnt, ox, oy, oz, spd, listeners);
                return;
            }
            if (entityTarget != null) {
                if (entityTarget instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                    ScriptLocation loc = ScriptLocation.decode(named.name().evaluate(ctx));
                    if (loc != null) {
                        emit(ctx, Places.level(ctx.server(), loc), opts, loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, cnt, ox, oy, oz, spd, listeners);
                        return;
                    }
                }
                for (Entity ent : entityTarget.resolve(ctx)) {
                    if (ent.level() instanceof ServerLevel sLevel) {
                        double yOff = offsetVec != null ? 0.0 : Math.max(0.2, ent.getBbHeight() * 0.55);
                        emit(ctx, sLevel, opts, ent.getX() + vdx, ent.getY() + yOff + vdy, ent.getZ() + vdz, cnt, ox, oy, oz, spd, listeners);
                    }
                }
            }
        }

        private static Expression ozExpr(Expression e) {
            return e;
        }

        static double evalCoord(Expression expr, ExecutionContext ctx, double base) {
            if (expr instanceof Expression.Text txt) {
                String raw = ctx.format(txt.raw()).strip();
                if (raw.endsWith(",")) raw = raw.substring(0, raw.length() - 1).strip();
                if (raw.startsWith("~")) {
                    String rest = raw.substring(1).strip();
                    return rest.isEmpty() ? base : base + Double.parseDouble(rest);
                }
                return Double.parseDouble(raw);
            }
            Object val = expr.evaluate(ctx);
            Double n = Expression.toNumber(val);
            if (n != null) return n;
            String raw = Expression.toText(val).strip();
            if (raw.endsWith(",")) raw = raw.substring(0, raw.length() - 1).strip();
            if (raw.startsWith("~")) {
                String rest = raw.substring(1).strip();
                return rest.isEmpty() ? base : base + Double.parseDouble(rest);
            }
            return number(expr, ctx);
        }

        static ParticleOptions resolveParticle(String rawId, @Nullable String hexColor, float dustScale, @Nullable String extraParam) {
            return resolveParticle(rawId, hexColor, null, dustScale, extraParam);
        }

        static ParticleOptions resolveParticle(String rawId, @Nullable String hexColor, @Nullable String hexColorEnd,
                                               float dustScale, @Nullable String extraParam) {
            String low = rawId == null ? "" : rawId.strip().toLowerCase(java.util.Locale.ROOT);
            if (low.startsWith("\"") && low.endsWith("\"") && low.length() >= 2) {
                low = low.substring(1, low.length() - 1).strip();
            }
            String plain = low.startsWith("minecraft:") ? low.substring("minecraft:".length()) : low;

            // Прямое указание цвета как имени частицы: spawn particle #FF3366 / spawn particle colored ...
            String effectiveColor = hexColor;
            boolean directColorId = plain.startsWith("#") || plain.startsWith("0x") || plain.startsWith("rgb(")
                    || plain.equals("colored") || plain.equals("color") || isNamedColor(plain);
            if (directColorId && (effectiveColor == null || effectiveColor.isBlank())) {
                effectiveColor = (plain.equals("colored") || plain.equals("color")) ? "#FFFFFF" : low;
            }
            boolean hasColor = effectiveColor != null && !effectiveColor.isBlank();
            boolean hasEndColor = hexColorEnd != null && !hexColorEnd.isBlank();

            if (plain.equals("dust_color_transition") || plain.equals("dust_transition") || (hasColor && hasEndColor)) {
                int rgb1 = parseHexRgb(effectiveColor, 0xFF3366);
                int rgb2 = parseHexRgb(hexColorEnd, rgb1);
                return new net.minecraft.core.particles.DustColorTransitionOptions(
                        new org.joml.Vector3f(((rgb1 >> 16) & 0xFF) / 255f, ((rgb1 >> 8) & 0xFF) / 255f, (rgb1 & 0xFF) / 255f),
                        new org.joml.Vector3f(((rgb2 >> 16) & 0xFF) / 255f, ((rgb2 >> 8) & 0xFF) / 255f, (rgb2 & 0xFF) / 255f),
                        dustScale);
            }
            if (plain.equals("dust") || plain.equals("redstone") || plain.equals("reddust") || directColorId
                    || (hasColor && !plain.equals("block") && !plain.equals("block_crack") && !plain.equals("block_dust")
                    && !plain.equals("block_marker") && !plain.equals("falling_dust") && !plain.equals("item") && !plain.equals("item_crack"))) {
                int rgb = parseHexRgb(effectiveColor, 0xFF3333);
                float r = ((rgb >> 16) & 0xFF) / 255f;
                float g = ((rgb >> 8) & 0xFF) / 255f;
                float b = (rgb & 0xFF) / 255f;
                return new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(r, g, b), dustScale);
            }
            if (plain.equals("block") || plain.equals("block_crack") || plain.equals("block_dust")
                    || plain.equals("block_marker") || plain.equals("falling_dust")) {
                net.minecraft.world.level.block.Block blk = extraParam != null && !extraParam.isEmpty()
                        ? ForgeRegistries.BLOCKS.getValue(id(extraParam))
                        : net.minecraft.world.level.block.Blocks.STONE;
                if (blk == null) blk = net.minecraft.world.level.block.Blocks.STONE;
                @SuppressWarnings("unchecked")
                ParticleType<net.minecraft.core.particles.BlockParticleOption> bt =
                        (ParticleType<net.minecraft.core.particles.BlockParticleOption>) (plain.equals("falling_dust")
                                ? net.minecraft.core.particles.ParticleTypes.FALLING_DUST
                                : (plain.equals("block_marker")
                                ? net.minecraft.core.particles.ParticleTypes.BLOCK_MARKER
                                : net.minecraft.core.particles.ParticleTypes.BLOCK));
                return new net.minecraft.core.particles.BlockParticleOption(bt, blk.defaultBlockState());
            }
            if (plain.equals("item") || plain.equals("item_crack")) {
                net.minecraft.world.item.Item it = extraParam != null && !extraParam.isEmpty()
                        ? ForgeRegistries.ITEMS.getValue(id(extraParam))
                        : net.minecraft.world.item.Items.SLIME_BALL;
                if (it == null) it = net.minecraft.world.item.Items.SLIME_BALL;
                return new net.minecraft.core.particles.ItemParticleOption(
                        net.minecraft.core.particles.ParticleTypes.ITEM, new net.minecraft.world.item.ItemStack(it));
            }

            // Популярные алиасы из Skript / старых версий Minecraft -> точные ID 1.20.1
            String mapped = switch (plain) {
                case "villager_happy", "villagergreen" -> "minecraft:happy_villager";
                case "villager_angry" -> "minecraft:angry_villager";
                case "hearts" -> "minecraft:heart";
                case "flames" -> "minecraft:flame";
                case "spark", "sparks" -> "minecraft:electric_spark";
                case "totem" -> "minecraft:totem_of_undying";
                case "mobspell", "spell_mob" -> "minecraft:entity_effect";
                case "witch_magic", "spell_witch" -> "minecraft:witch";
                case "magic_crit", "crit_magic" -> "minecraft:enchanted_hit";
                case "explosion_huge", "huge_explosion" -> "minecraft:explosion_emitter";
                case "explosion_large", "large_explosion" -> "minecraft:explosion";
                case "smoke_normal" -> "minecraft:smoke";
                case "smoke_large" -> "minecraft:large_smoke";
                case "snowball", "snow_shovel" -> "minecraft:item_snowball";
                case "slime" -> "minecraft:item_slime";
                case "water_drop", "droplet" -> "minecraft:rain";
                case "water_splash" -> "minecraft:splash";
                case "water_bubble" -> "minecraft:bubble";
                case "enchantment_table" -> "minecraft:enchant";
                case "spell", "instant_spell" -> "minecraft:effect";
                default -> low;
            };

            ResourceLocation rl = id(mapped);
            ParticleType<?> type = ForgeRegistries.PARTICLE_TYPES.getValue(rl);
            if (!(type instanceof SimpleParticleType simple)) {
                throw new ScriptRuntimeException("неизвестная или неподдерживаемая частица: " + rl
                        + " (примеры: flame, heart, end_rod, crit, cloud, totem_of_undying, electric_spark, happy_villager, dust)");
            }
            return simple;
        }

        private static boolean isNamedColor(String s) {
            return switch (s) {
                case "red", "green", "blue", "yellow", "cyan", "aqua", "purple", "magenta", "pink",
                        "orange", "white", "black", "gray", "grey", "lime", "gold" -> true;
                default -> false;
            };
        }

        public static int parseHexRgb(@Nullable String raw, int fallback) {
            if (raw == null || raw.isBlank()) return fallback;
            String s = raw.strip().toLowerCase(java.util.Locale.ROOT);
            switch (s) {
                case "red" -> { return 0xFF3333; }
                case "green" -> { return 0x33FF66; }
                case "lime" -> { return 0x84CC16; }
                case "blue" -> { return 0x3388FF; }
                case "cyan", "aqua" -> { return 0x00E5FF; }
                case "yellow" -> { return 0xFFE033; }
                case "gold" -> { return 0xF59E0B; }
                case "orange" -> { return 0xFF7A18; }
                case "purple" -> { return 0xA855F7; }
                case "magenta" -> { return 0xFF00FF; }
                case "pink" -> { return 0xFF55AA; }
                case "white" -> { return 0xFFFFFF; }
                case "black" -> { return 0x111111; }
                case "gray", "grey" -> { return 0x94A3B8; }
            }
            if (s.startsWith("rgb(") && s.endsWith(")")) {
                String[] p = s.substring(4, s.length() - 1).split(",");
                if (p.length >= 3) {
                    try {
                        int r = Math.max(0, Math.min(255, Integer.parseInt(p[0].strip())));
                        int g = Math.max(0, Math.min(255, Integer.parseInt(p[1].strip())));
                        int b = Math.max(0, Math.min(255, Integer.parseInt(p[2].strip())));
                        return (r << 16) | (g << 8) | b;
                    } catch (NumberFormatException ignored) {}
                }
            }
            if (s.startsWith("#")) s = s.substring(1);
            else if (s.startsWith("0x")) s = s.substring(2);
            if (s.length() == 3) {
                s = "" + s.charAt(0) + s.charAt(0) + s.charAt(1) + s.charAt(1) + s.charAt(2) + s.charAt(2);
            }
            if (s.length() == 8) s = s.substring(2);
            try {
                return Integer.parseInt(s, 16) & 0xFFFFFF;
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        static void emit(ExecutionContext ctx, ServerLevel level, ParticleOptions opts,
                         double px, double py, double pz, int cnt, double ox, double oy, double oz, double spd,
                         @Nullable Target listeners) {
            net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket pkt =
                    new net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket(
                            opts, true, px, py, pz, (float) ox, (float) oy, (float) oz, (float) spd, cnt);
            if (listeners != null) {
                for (ServerPlayer p : listeners.resolve(ctx)) {
                    if (p.serverLevel() == level) {
                        p.connection.send(pkt);
                    }
                }
                return;
            }
            for (ServerPlayer p : level.players()) {
                // overrideLimiter = true: видно до 512 блоков и не режется настройкой графики «Частицы: Минимум / Меньше»!
                if (p.position().distanceToSqr(px, py, pz) <= 512.0 * 512.0) {
                    p.connection.send(pkt);
                }
            }
        }
    }

    /** spawn particle ring|circle <id> [at <target|loc|x y z>] [radius <r>] [points <n>] [speed <s>] [color #RRGGBB] [scale <s>] [for <listeners>] */
    public record SpawnParticleRing(Expression particleId, @Nullable String extraParam,
                                    @Nullable EntityTarget entityTarget, @Nullable Expression place,
                                    @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                    @Nullable Expression offsetVec,
                                    @Nullable Expression radius, @Nullable Expression points,
                                    @Nullable Expression speed, @Nullable Expression colorExpr,
                                    @Nullable Expression colorEndExpr,
                                    @Nullable Expression scale, @Nullable Target listeners) implements Action {
        public SpawnParticleRing(Expression particleId, @Nullable String extraParam,
                                 @Nullable EntityTarget entityTarget, @Nullable Expression place,
                                 @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                 @Nullable Expression offsetVec,
                                 @Nullable Expression radius, @Nullable Expression points,
                                 @Nullable Expression speed, @Nullable String hexColor,
                                 @Nullable Expression scale, @Nullable Target listeners) {
            this(particleId, extraParam, entityTarget, place, x, y, z, offsetVec, radius, points, speed,
                    hexColor == null ? null : new Expression.Text(hexColor), null, scale, listeners);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String rawPart = Expression.toText(particleId.evaluate(ctx)).strip();
            if (rawPart.length() >= 2 && ((rawPart.startsWith("\"") && rawPart.endsWith("\""))
                    || (rawPart.startsWith("'") && rawPart.endsWith("'")))) {
                rawPart = rawPart.substring(1, rawPart.length() - 1).strip();
            }
            // Если id объявлен через define particle (даже с параметром radius!) — шлём кастомный VFX-пакет!
            if (com.scriptcraft.script.ScriptLoader.getProgram().particle(rawPart) != null) {
                Float radOv = radius == null ? null : (float) Math.max(0.0, Math.min(16.0, number(radius, ctx)));
                Integer cntOv = points == null ? null : (int) Math.max(1, Math.min(256, Math.round(number(points, ctx))));
                String colStr = colorExpr == null ? null : Expression.toText(colorExpr.evaluate(ctx)).strip();
                String colEndStr = colorEndExpr == null ? null : Expression.toText(colorEndExpr.evaluate(ctx)).strip();
                Float scOv = scale == null ? null : (float) Math.max(0.05, Math.min(8.0, number(scale, ctx)));
                Float spdOv = speed == null ? null : (float) Math.max(0.05, Math.min(20.0, number(speed, ctx)));
                double vdx = 0.0, vdy = 0.0, vdz = 0.0;
                if (offsetVec != null) {
                    double[] v = ScriptLocation.decodeVec(offsetVec.evaluate(ctx));
                    if (v != null && v.length >= 3) { vdx = v[0]; vdy = v[1]; vdz = v[2]; }
                }
                if (x != null && y != null && z != null) {
                    ServerPlayer ref = ctx.player();
                    double cx = SpawnParticle.evalCoord(x, ctx, ref != null ? ref.getX() : 0.0) + vdx;
                    double cy = SpawnParticle.evalCoord(y, ctx, ref != null ? ref.getY() : 0.0) + vdy;
                    double cz = SpawnParticle.evalCoord(z, ctx, ref != null ? ref.getZ() : 0.0) + vdz;
                    V144Actions.trySpawnCustomParticle(ctx, rawPart, levelOf(ctx), cx, cy, cz, cntOv, radOv, colStr, colEndStr, scOv, spdOv, listeners);
                    return;
                }
                if (place != null) {
                    ScriptLocation loc = Places.require(place, ctx);
                    V144Actions.trySpawnCustomParticle(ctx, rawPart, Places.level(ctx.server(), loc), loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, cntOv, radOv, colStr, colEndStr, scOv, spdOv, listeners);
                    return;
                }
                if (entityTarget != null) {
                    if (entityTarget instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                        ScriptLocation loc = ScriptLocation.decode(named.name().evaluate(ctx));
                        if (loc != null) {
                            V144Actions.trySpawnCustomParticle(ctx, rawPart, Places.level(ctx.server(), loc), loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, cntOv, radOv, colStr, colEndStr, scOv, spdOv, listeners);
                            return;
                        }
                    }
                    for (Entity ent : entityTarget.resolve(ctx)) {
                        if (ent.level() instanceof ServerLevel sLevel) {
                            double yOff = offsetVec != null ? 0.0 : Math.max(0.2, ent.getBbHeight() * 0.55);
                            V144Actions.trySpawnCustomParticle(ctx, rawPart, sLevel, ent.getX() + vdx, ent.getY() + yOff + vdy, ent.getZ() + vdz, cntOv, radOv, colStr, colEndStr, scOv, spdOv, listeners);
                        }
                    }
                    return;
                }
            }
            float dustScale = scale == null ? 1.0f : (float) Math.max(0.05, Math.min(4.0, number(scale, ctx)));
            String extra = extraParam == null ? null : ctx.format(extraParam).strip();
            String colStr = colorExpr == null ? null : Expression.toText(colorExpr.evaluate(ctx)).strip();
            String colEndStr = colorEndExpr == null ? null : Expression.toText(colorEndExpr.evaluate(ctx)).strip();
            ParticleOptions opts = SpawnParticle.resolveParticle(rawPart, colStr, colEndStr, dustScale, extra);
            double rad = radius == null ? 2.0 : Math.max(0.1, Math.min(64.0, number(radius, ctx)));
            int pts = points == null ? 28 : (int) Math.max(4, Math.min(360, Math.round(number(points, ctx))));
            double spd = speed == null ? 0.0 : Math.max(0.0, Math.min(5.0, number(speed, ctx)));

            double vdx = 0.0, vdy = 0.0, vdz = 0.0;
            if (offsetVec != null) {
                double[] v = ScriptLocation.decodeVec(offsetVec.evaluate(ctx));
                if (v != null && v.length >= 3) {
                    vdx = v[0];
                    vdy = v[1];
                    vdz = v[2];
                }
            }

            if (x != null && y != null && z != null) {
                ServerPlayer ref = ctx.player();
                double cx = SpawnParticle.evalCoord(x, ctx, ref != null ? ref.getX() : 0.0) + vdx;
                double cy = SpawnParticle.evalCoord(y, ctx, ref != null ? ref.getY() : 0.0) + vdy;
                double cz = SpawnParticle.evalCoord(z, ctx, ref != null ? ref.getZ() : 0.0) + vdz;
                drawRing(ctx, levelOf(ctx), opts, cx, cy, cz, rad, pts, spd, listeners);
                return;
            }
            if (place != null) {
                ScriptLocation loc = Places.require(place, ctx);
                drawRing(ctx, Places.level(ctx.server(), loc), opts, loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, rad, pts, spd, listeners);
                return;
            }
            if (entityTarget != null) {
                if (entityTarget instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                    ScriptLocation loc = ScriptLocation.decode(named.name().evaluate(ctx));
                    if (loc != null) {
                        drawRing(ctx, Places.level(ctx.server(), loc), opts, loc.x() + vdx, loc.y() + vdy, loc.z() + vdz, rad, pts, spd, listeners);
                        return;
                    }
                }
                for (Entity ent : entityTarget.resolve(ctx)) {
                    if (ent.level() instanceof ServerLevel sLevel) {
                        double yOff = offsetVec != null ? 0.0 : 0.15;
                        drawRing(ctx, sLevel, opts, ent.getX() + vdx, ent.getY() + yOff + vdy, ent.getZ() + vdz, rad, pts, spd, listeners);
                    }
                }
            }
        }

        private static void drawRing(ExecutionContext ctx, ServerLevel level, ParticleOptions opts,
                                     double cx, double cy, double cz, double r, int pts, double spd, @Nullable Target listeners) {
            for (int i = 0; i < pts; i++) {
                double ang = (Math.PI * 2.0 * i) / pts;
                SpawnParticle.emit(ctx, level, opts, cx + Math.cos(ang) * r, cy, cz + Math.sin(ang) * r, 1, 0, 0, 0, spd, listeners);
            }
        }
    }

    /** shake camera of <target> [with intensity N] [for T ticks|seconds] */
    public record CameraShake(Target target, @Nullable Expression intensity, @Nullable Expression duration, int ticksPerUnit) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float amp = intensity == null ? 1.5f : (float) Math.max(0.05, Math.min(15.0, number(intensity, ctx)));
            int ticks = duration == null ? 20 : (int) Math.max(1, Math.min(20 * 60, Math.round(number(duration, ctx) * ticksPerUnit)));
            com.scriptcraft.network.CameraEffectPacket pkt = com.scriptcraft.network.CameraEffectPacket.shake(amp, ticks);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    /** fade screen of <target> [to #RRGGBB] [in N] [stay N] [out N] */
    public record CameraFade(Target target, @Nullable String hexColor, Expression fadeIn, Expression stay, Expression fadeOut, int ticksPerUnit) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int argb = 0xFF000000;
            if (hexColor != null && !hexColor.isBlank()) {
                String s = ctx.format(hexColor).strip();
                if (s.startsWith("#")) s = s.substring(1);
                try {
                    long v = Long.parseLong(s, 16);
                    if (s.length() <= 6) v |= 0xFF000000L;
                    argb = (int) v;
                } catch (NumberFormatException ignored) {
                }
            }
            int inT = (int) Math.max(0, Math.min(20 * 60, Math.round(number(fadeIn, ctx) * ticksPerUnit)));
            int stayT = (int) Math.max(0, Math.min(20 * 60, Math.round(number(stay, ctx) * ticksPerUnit)));
            int outT = (int) Math.max(0, Math.min(20 * 60, Math.round(number(fadeOut, ctx) * ticksPerUnit)));
            com.scriptcraft.network.CameraEffectPacket pkt = com.scriptcraft.network.CameraEffectPacket.fade(argb, inT, stayT, outT);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    /** set camera fov of <target> to <offset> [for T ticks|seconds] */
    public record CameraFov(Target target, Expression offset, @Nullable Expression duration, int ticksPerUnit) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float off = (float) Math.max(-50.0, Math.min(60.0, number(offset, ctx)));
            int ticks = duration == null ? 0 : (int) Math.max(1, Math.min(20 * 300, Math.round(number(duration, ctx) * ticksPerUnit)));
            com.scriptcraft.network.CameraEffectPacket pkt = com.scriptcraft.network.CameraEffectPacket.fov(off, ticks);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    /** roll/tilt camera of <target> by <degrees> [for T ticks|seconds] */
    public record CameraRoll(Target target, Expression degrees, @Nullable Expression duration, int ticksPerUnit) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float deg = (float) Math.max(-180.0, Math.min(180.0, number(degrees, ctx)));
            int ticks = duration == null ? 0 : (int) Math.max(1, Math.min(20 * 300, Math.round(number(duration, ctx) * ticksPerUnit)));
            com.scriptcraft.network.CameraEffectPacket pkt = com.scriptcraft.network.CameraEffectPacket.roll(deg, ticks);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    /** reset camera of <target> */
    public record CameraReset(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            com.scriptcraft.network.CameraEffectPacket pkt = com.scriptcraft.network.CameraEffectPacket.reset();
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
                com.scriptcraft.world.RemoteCameraManager.deactivate(p);
            }
        }
    }

    /**
     * Управление перспективой (F5) и её блокировкой (v1.5.7):
     * - set perspective of <target> to first_person|third_person|third_person_front [locked|unlocked]
     * - lock perspective of <target> [to ...]
     * - unlock|reset perspective of <target>
     */
    public record CameraPerspective(@Nullable Target target, int cameraTypeMode, boolean lockF5) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> viewers = target == null
                    ? (ctx.player() == null ? List.of() : List.of(ctx.player()))
                    : target.resolve(ctx);
            if (viewers.isEmpty()) return;
            var pkt = com.scriptcraft.network.CameraEffectPacket.perspective(cameraTypeMode, lockF5);
            for (ServerPlayer p : viewers) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    /**
     * Плавный поворот / изменение параметров активной камеры или взгляда игрока из скрипта (v1.5.7):
     * - rotate camera [of <target>] to yaw <Y> [pitch <P>] [distance <D>] [height <H>] [shoulder <S>] [in <N>s]
     * - rotate camera [of <target>] by yaw <dY> [pitch <dP>] [in <N>s]
     * - rotate camera [of <target>] to look at <entity|npc|loc|x y z> [in <N>s]
     * - set camera orbit [of <target>] [yaw <Y>] [pitch <P>] [distance <D>] [height <H>] [shoulder <S>] [world_yaw|relative_yaw] [no_clip|collide] [in <N>s]
     */
    public record CameraRotate(
            @Nullable Target target,
            @Nullable Expression yawExpr,
            @Nullable Expression pitchExpr,
            @Nullable Expression distExpr,
            @Nullable Expression heightExpr,
            @Nullable Expression shoulderExpr,
            @Nullable Expression duration,
            int ticksPerUnit,
            boolean relativeDelta,
            boolean clearLookIfAngles,
            @Nullable Boolean relativeYawFlag,
            @Nullable Boolean clipWallsFlag,
            @Nullable Boolean lockPerspectiveFlag,
            @Nullable EntityTarget lookEntity,
            @Nullable Expression lookNpcId,
            @Nullable Expression lookPlace,
            @Nullable Expression lookX, @Nullable Expression lookY, @Nullable Expression lookZ
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> viewers = target == null
                    ? (ctx.player() == null ? List.of() : List.of(ctx.player()))
                    : target.resolve(ctx);
            if (viewers.isEmpty()) return;

            int durTicks = duration == null ? 0
                    : Math.max(0, Math.min(20 * 600, (int) Math.round(number(duration, ctx) * ticksPerUnit)));

            int flags = 0;
            float yaw = 0f, pitch = 0f, dist = 3.5f, height = 1.65f, shoulder = 0f;
            if (yawExpr != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_YAW;
                yaw = (float) number(yawExpr, ctx);
            }
            if (pitchExpr != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_PITCH;
                pitch = (float) number(pitchExpr, ctx);
            }
            if (distExpr != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_DISTANCE;
                dist = (float) number(distExpr, ctx);
            }
            if (heightExpr != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_HEIGHT;
                height = (float) number(heightExpr, ctx);
            }
            if (shoulderExpr != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_SHOULDER;
                shoulder = (float) number(shoulderExpr, ctx);
            }
            if (relativeDelta) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_DELTA;
            }
            boolean relYawVal = true;
            if (relativeYawFlag != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_RELATIVE_YAW;
                relYawVal = relativeYawFlag;
            }
            boolean clipVal = true;
            if (clipWallsFlag != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_CLIP_WALLS;
                clipVal = clipWallsFlag;
            }
            boolean lockPerspVal = true;
            if (lockPerspectiveFlag != null) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_LOCK_PERSPECTIVE;
                lockPerspVal = lockPerspectiveFlag;
            }

            boolean wantsLook = lookNpcId != null || lookEntity != null || lookPlace != null
                    || (lookX != null && lookY != null && lookZ != null);
            if (!wantsLook && clearLookIfAngles && (yawExpr != null || pitchExpr != null)) {
                flags |= com.scriptcraft.network.CameraPathPacket.UPD_CLEAR_LOOK;
            }

            for (ServerPlayer viewer : viewers) {
                boolean hasLook = false;
                double lx = 0, ly = 0, lz = 0;
                int entNetId = -1;
                int vFlags = flags;
                if (lookNpcId != null) {
                    var npc = NpcManager.find(ctx.server(), Expression.toText(lookNpcId.evaluate(ctx)).strip());
                    if (npc != null) {
                        hasLook = true;
                        entNetId = npc.getId();
                        lx = npc.getX(); ly = npc.getEyeY(); lz = npc.getZ();
                    }
                } else if (lookEntity != null) {
                    Entity le = lookEntity.first(ctx);
                    if (le != null) {
                        hasLook = true;
                        entNetId = le.getId();
                        lx = le.getX(); ly = le.getEyeY(); lz = le.getZ();
                    }
                } else if (lookX != null && lookY != null && lookZ != null) {
                    hasLook = true;
                    lx = CameraCutscene.parseExprOrRel(lookX, viewer.getX(), ctx);
                    ly = CameraCutscene.parseExprOrRel(lookY, viewer.getY(), ctx);
                    lz = CameraCutscene.parseExprOrRel(lookZ, viewer.getZ(), ctx);
                } else if (lookPlace != null) {
                    ScriptLocation l = Places.require(lookPlace, ctx);
                    hasLook = true;
                    lx = l.x(); ly = l.y(); lz = l.z();
                }
                if (hasLook) {
                    vFlags |= com.scriptcraft.network.CameraPathPacket.UPD_SET_LOOK;
                }
                var pkt = com.scriptcraft.network.CameraPathPacket.updateCamera(
                        durTicks, vFlags, yaw, pitch, dist, height, shoulder,
                        relYawVal, clipVal, lockPerspVal, hasLook, lx, ly, lz, entNetId);
                com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);
            }
        }
    }

    /** set scoreboard title "..." [for <target>] */
    public record ScoreboardTitle(Target target, String title) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String formatted = ctx.format(title);
            for (ServerPlayer p : target.resolve(ctx)) {
                ScoreboardManager.setTitle(p, formatted);
            }
        }
    }

    /** set scoreboard line N to "..." [for <target>] */
    public record ScoreboardLine(Target target, Expression line, String text) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int num = (int) Math.round(number(line, ctx));
            String formatted = ctx.format(text);
            for (ServerPlayer p : target.resolve(ctx)) {
                ScoreboardManager.setLine(p, num, formatted);
            }
        }
    }

    /** clear scoreboard [of <target>] */
    public record ScoreboardClear(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                ScoreboardManager.clear(p);
            }
        }
    }

    /** spawn entity <id> at|in front of|behind <loc|target|xyz> [facing <цель|локация|north|south|east|west>] [...] */
    public record SpawnEntity(String entityId, @Nullable Target target, @Nullable Expression place,
                              @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                              @Nullable String customName, @Nullable Expression health, @Nullable String snbt,
                              @Nullable java.util.Map<EquipmentSlot, String> equipment,
                              @Nullable String facingCardinal,
                              @Nullable EntityTarget facingEntity,
                              @Nullable Expression facingPlace) implements Action {
        public SpawnEntity(String entityId, @Nullable Target target, @Nullable Expression place,
                           @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                           @Nullable String customName, @Nullable Expression health, @Nullable String snbt,
                           @Nullable java.util.Map<EquipmentSlot, String> equipment) {
            this(entityId, target, place, x, y, z, customName, health, snbt, equipment, null, null, null);
        }
        @Override
        public void execute(ExecutionContext ctx) {
            String formattedId = ctx.format(entityId).strip();
            String lookupId = formattedId.contains(":") ? formattedId.toLowerCase(java.util.Locale.ROOT)
                    : (ScriptCraft.MODID + ":" + formattedId.toLowerCase(java.util.Locale.ROOT));
            var customGeoDef = com.scriptcraft.script.ScriptLoader.getProgram().entity(lookupId);
            if (customGeoDef == null && !formattedId.contains(":")) {
                // Проверяем по короткому имени среди всех define entity
                for (var entry : com.scriptcraft.script.ScriptLoader.getProgram().entities().entrySet()) {
                    if (entry.getKey().endsWith(":" + formattedId.toLowerCase(java.util.Locale.ROOT))) {
                        customGeoDef = entry.getValue();
                        break;
                    }
                }
            }
            EntityType<?> type;
            if (customGeoDef != null) {
                type = com.scriptcraft.registry.ScriptRegistries.GEO_ENTITY.get();
            } else {
                ResourceLocation rl = id(formattedId);
                type = ForgeRegistries.ENTITY_TYPES.getValue(rl);
                if (type == null || !ForgeRegistries.ENTITY_TYPES.containsKey(rl)) {
                    throw new ScriptRuntimeException("неизвестная сущность: " + rl);
                }
            }
            final var resolvedGeoDef = customGeoDef;
            if (x != null && y != null && z != null) {
                spawnOne(ctx, levelOf(ctx), type, resolvedGeoDef, number(x, ctx), number(y, ctx), number(z, ctx));
                return;
            }
            if (place != null) {
                ScriptLocation loc = Places.require(place, ctx);
                spawnOne(ctx, Places.level(ctx.server(), loc), type, resolvedGeoDef, loc.x(), loc.y(), loc.z());
                return;
            }
            if (target != null) {
                ScriptLocation loc = Places.fromNamed(target, ctx);
                if (loc != null) {
                    spawnOne(ctx, Places.level(ctx.server(), loc), type, resolvedGeoDef, loc.x(), loc.y(), loc.z());
                    return;
                }
                for (ServerPlayer p : target.resolve(ctx)) {
                    spawnOne(ctx, p.serverLevel(), type, resolvedGeoDef, p.getX(), p.getY(), p.getZ());
                }
            }
        }

        private void spawnOne(ExecutionContext ctx, ServerLevel level, EntityType<?> type,
                              @Nullable com.scriptcraft.script.parser.EntityDefinition geoDef,
                              double sx, double sy, double sz) {
            Entity entity = type.create(level);
            if (entity == null) {
                return;
            }
            entity.moveTo(sx, sy, sz, 0f, 0f);
            if (geoDef != null && entity instanceof com.scriptcraft.entity.ScriptGeoEntity geoEntity) {
                geoEntity.applyDefinition(geoDef);
            }
            if (snbt != null && !snbt.isBlank()) {
                try {
                    CompoundTag merged = entity.saveWithoutId(new CompoundTag());
                    CompoundTag extra = TagParser.parseTag(ctx.format(snbt));
                    merged.merge(extra);
                    entity.load(merged);
                    entity.moveTo(sx, sy, sz, entity.getYRot(), entity.getXRot());
                } catch (Exception e) {
                    throw new ScriptRuntimeException("ошибка NBT у spawn entity: " + e.getMessage());
                }
            }
            if (customName != null) {
                entity.setCustomName(com.scriptcraft.util.TextFormat.format(ctx.format(customName)));
                entity.setCustomNameVisible(true);
            }
            if (entity instanceof LivingEntity living) {
                if (health != null) {
                    double hp = Math.max(1.0, Math.min(2048.0, number(health, ctx)));
                    AttributeInstance attr = living.getAttribute(Attributes.MAX_HEALTH);
                    if (attr != null) {
                        attr.setBaseValue(hp);
                    }
                    living.setHealth((float) hp);
                }
                if (equipment != null) {
                    for (var entry : equipment.entrySet()) {
                        ItemStack stack = ItemStacks.create(ctx.format(entry.getValue()), 1);
                        living.setItemSlot(entry.getKey(), stack);
                    }
                }
            }
            applyOptionalSpawnFacing(entity, ctx, facingCardinal, facingEntity, facingPlace);
            level.addFreshEntity(entity);
            LAST_SPAWNED_UUID = entity.getUUID();
            ctx.setPlaceholder("last_spawned_uuid", entity.getStringUUID());
        }
    }

    private static volatile java.util.UUID LAST_SPAWNED_UUID;

    @Nullable
    public static Entity resolveLastSpawned(ExecutionContext ctx) {
        String local = ctx.placeholderOrNull("last_spawned_uuid");
        java.util.UUID id = null;
        if (local != null && !local.isBlank()) {
            try {
                id = java.util.UUID.fromString(local);
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (id == null) {
            id = LAST_SPAWNED_UUID;
        }
        return id == null ? null : LeashManager.findEntity(ctx.server(), id, null);
    }

    /**
     * leash <entity> to <entity | block at x y z | targeted block | location> [опции поводка...]
     */
    public record AttachLeash(
            EntityTarget subject,
            @Nullable EntityTarget holderEntity,
            boolean toTargetedBlock,
            @Nullable Expression bx,
            @Nullable Expression by,
            @Nullable Expression bz,
            @Nullable Expression locExpr,
            @Nullable Expression maxLen,
            @Nullable Expression minLen,
            @Nullable Expression stiffness,
            @Nullable Expression breakDist,
            @Nullable Boolean breakableFlag,
            @Nullable Expression colorExpr,
            @Nullable Expression widthExpr,
            @Nullable Expression sagExpr,
            @Nullable Expression twoWayExpr,
            @Nullable Expression knotExpr,
            @Nullable Expression dropLeadExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<Entity> subjects = subject.resolve(ctx);
            if (subjects.isEmpty()) {
                return;
            }
            float len = maxLen != null ? (float) number(maxLen, ctx) : 6.0f;
            float mLen = minLen != null ? (float) number(minLen, ctx) : 0.0f;
            float stiff = stiffness != null ? (float) number(stiffness, ctx) : 1.0f;
            float brk = 0.0f;
            if (breakDist != null) {
                brk = (float) number(breakDist, ctx);
            } else if (breakableFlag != null) {
                brk = breakableFlag ? len + 4.0f : 0.0f;
            }
            int col = colorExpr != null
                    ? LeashManager.parseHexColor(Expression.toText(colorExpr.evaluate(ctx)), LeashManager.DEFAULT_COLOR)
                    : LeashManager.DEFAULT_COLOR;
            float w = widthExpr != null ? (float) number(widthExpr, ctx) : 1.0f;
            float s = sagExpr != null ? (float) number(sagExpr, ctx) : 1.0f;
            boolean bidir = twoWayExpr != null && Boolean.parseBoolean(Expression.toText(twoWayExpr.evaluate(ctx)).strip());
            boolean knot = knotExpr == null || !"false".equalsIgnoreCase(Expression.toText(knotExpr.evaluate(ctx)).strip());
            boolean drop = dropLeadExpr != null && Boolean.parseBoolean(Expression.toText(dropLeadExpr.evaluate(ctx)).strip());

            LeashManager.Config cfg = new LeashManager.Config(len, mLen, stiff, brk, bidir, col, w, s, knot, drop);

            if (toTargetedBlock) {
                ServerPlayer viewer = ctx.player();
                if (viewer == null) {
                    return;
                }
                net.minecraft.world.phys.BlockHitResult hit = Look.sight(viewer).block();
                if (hit == null) {
                    return;
                }
                for (Entity sub : subjects) {
                    LeashManager.attachToBlock(ctx.server(), sub, viewer.serverLevel(), hit.getBlockPos(), cfg);
                }
                return;
            }

            if (bx != null && by != null && bz != null) {
                ServerLevel lvl = levelOf(ctx);
                BlockPos bp = BlockPos.containing(number(bx, ctx), number(by, ctx), number(bz, ctx));
                for (Entity sub : subjects) {
                    ServerLevel subLvl = sub.level() instanceof ServerLevel sl ? sl : lvl;
                    LeashManager.attachToBlock(ctx.server(), sub, subLvl, bp, cfg);
                }
                return;
            }

            if (locExpr != null) {
                ScriptLocation loc = Places.require(locExpr, ctx);
                ServerLevel lvl = Places.level(ctx.server(), loc);
                BlockPos bp = BlockPos.containing(loc.x(), loc.y(), loc.z());
                for (Entity sub : subjects) {
                    LeashManager.attachToBlock(ctx.server(), sub, lvl, bp, cfg);
                }
                return;
            }

            if (holderEntity != null) {
                // Если в holderEntity передали {var} с локацией (например, leash player to {anchor_loc}) — поддержим!
                if (holderEntity instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                    ScriptLocation maybeLoc = ScriptLocation.decode(named.name().evaluate(ctx));
                    if (maybeLoc != null) {
                        ServerLevel lvl = Places.level(ctx.server(), maybeLoc);
                        BlockPos bp = BlockPos.containing(maybeLoc.x(), maybeLoc.y(), maybeLoc.z());
                        for (Entity sub : subjects) {
                            LeashManager.attachToBlock(ctx.server(), sub, lvl, bp, cfg);
                        }
                        return;
                    }
                }
                Entity holder = holderEntity.first(ctx);
                if (holder == null) {
                    return;
                }
                for (Entity sub : subjects) {
                    if (sub != holder) {
                        LeashManager.attachToEntity(ctx.server(), sub, holder, cfg);
                    }
                }
            }
        }
    }

    /** set leash <prop> of <entity> to <expr> */
    public record SetLeashProperty(String property, EntityTarget target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Object v = value.evaluate(ctx);
            for (Entity e : target.resolve(ctx)) {
                LeashManager.updateProperty(ctx.server(), e, property, v);
            }
        }
    }

    /** unleash <entity> */
    public record UnleashEntity(EntityTarget target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (Entity e : target.resolve(ctx)) {
                LeashManager.unleash(ctx.server(), e, false, true);
            }
        }
    }

    /** clear [all] leashes */
    public record ClearLeashes() implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            LeashManager.clearAll(ctx.server());
        }
    }

    /** Преобразует &-цвета в Component. */
    public static Component colored(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        return Component.literal(raw.replace('&', '\u00a7'));
    }

    /** replace <find> with <repl> in {<var>} */
    public record ReplaceInVar(Expression find, Expression repl, String varName) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String key = ctx.format(varName);
            Object raw = ctx.getVariable(key);
            if (raw == null) {
                return;
            }
            String src = Expression.toText(raw);
            String f = Expression.toText(find.evaluate(ctx));
            String r = Expression.toText(repl.evaluate(ctx));
            if (!f.isEmpty()) {
                ctx.setVariable(key, src.replace(f, r));
            }
        }
    }

    /** split <text> by <sep> into {<list>::*} */
    public record SplitIntoList(Expression text, Expression sep, String listPrefix) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String prefix = ctx.format(listPrefix);
            ctx.deleteVariableChildren(prefix);
            String src = Expression.toText(text.evaluate(ctx));
            String delimiter = Expression.toText(sep.evaluate(ctx));
            String[] parts = delimiter.isEmpty()
                    ? src.split("")
                    : src.split(java.util.regex.Pattern.quote(delimiter), -1);
            int idx = 1;
            for (String part : parts) {
                ctx.setVariable(prefix + idx, part);
                idx++;
            }
        }
    }

    /** set max health of <target> to <N> */
    public record SetMaxHealth(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double maxHp = Math.max(1.0, Math.min(2048.0, number(value, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                AttributeInstance attr = p.getAttribute(Attributes.MAX_HEALTH);
                if (attr != null) {
                    attr.setBaseValue(maxHp);
                    if (p.getHealth() > maxHp) {
                        p.setHealth((float) maxHp);
                    }
                }
            }
        }
    }

    /**
     * Универсальная арифметическая модификация всех числовых свойств игрока и сущностей (v1.5.8):
     * add/remove/subtract/increase/decrease/multiply/divide/set/reset для
     * health, max_health, food, saturation, level, xp, air, absorption, walk_speed, fly_speed,
     * fire_ticks, fall_distance, x, y, z, yaw, pitch, body_yaw, head_yaw, scale, visual_scale,
     * reach, step_height, gravity, armor, attack_damage, selected_slot, hotbar_slot.
     */
    public record ModifyNumericProperty(
            String prop,
            String op,
            EntityTarget target,
            @Nullable Expression valueExpr
    ) implements Action {
        private static double applyOp(double cur, double val, String op) {
            return switch (op) {
                case "set" -> val;
                case "add" -> cur + val;
                case "sub" -> cur - val;
                case "mul" -> cur * val;
                case "div" -> Math.abs(val) < 1.0e-9D ? cur : cur / val;
                default -> cur;
            };
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            boolean isReset = "reset".equals(op);
            double val = (isReset || valueExpr == null) ? 0.0D : number(valueExpr, ctx);
            if (!Double.isFinite(val)) {
                return;
            }
            for (Entity e : target.resolve(ctx)) {
                LivingEntity le = e instanceof LivingEntity l ? l : null;
                ServerPlayer sp = e instanceof ServerPlayer p ? p : null;
                switch (prop) {
                    case "health" -> {
                        if (le == null) break;
                        double next = isReset ? le.getMaxHealth() : applyOp(le.getHealth(), val, op);
                        le.setHealth((float) Math.max(0.0D, Math.min(le.getMaxHealth(), next)));
                    }
                    case "max_health" -> {
                        if (le == null) break;
                        AttributeInstance attr = le.getAttribute(Attributes.MAX_HEALTH);
                        if (attr == null) break;
                        double cur = attr.getBaseValue();
                        double def = attr.getAttribute().getDefaultValue();
                        double next = isReset ? def : applyOp(cur, val, op);
                        next = Math.max(1.0D, Math.min(2048.0D, next));
                        attr.setBaseValue(next);
                        if (le.getHealth() > next) {
                            le.setHealth((float) next);
                        }
                    }
                    case "food" -> {
                        if (sp == null) break;
                        int cur = sp.getFoodData().getFoodLevel();
                        int next = isReset ? 20 : (int) Math.round(applyOp(cur, val, op));
                        sp.getFoodData().setFoodLevel(Math.max(0, Math.min(20, next)));
                    }
                    case "saturation" -> {
                        if (sp == null) break;
                        FoodData fd = sp.getFoodData();
                        double next = isReset ? Math.min(5.0D, fd.getFoodLevel()) : applyOp(fd.getSaturationLevel(), val, op);
                        fd.setSaturation((float) Math.max(0.0D, Math.min(fd.getFoodLevel(), next)));
                    }
                    case "level" -> {
                        if (sp == null) break;
                        if (isReset) {
                            sp.setExperienceLevels(0);
                        } else if ("add".equals(op) || "sub".equals(op)) {
                            int delta = (int) Math.round("add".equals(op) ? val : -val);
                            int clamped = Math.max(0, sp.experienceLevel + delta);
                            sp.setExperienceLevels(clamped);
                        } else {
                            int next = (int) Math.round(applyOp(sp.experienceLevel, val, op));
                            sp.setExperienceLevels(Math.max(0, next));
                        }
                    }
                    case "xp" -> {
                        if (sp == null) break;
                        if (isReset) {
                            sp.setExperienceLevels(0);
                            sp.setExperiencePoints(0);
                            sp.totalExperience = 0;
                        } else if ("add".equals(op) && val >= 0) {
                            sp.giveExperiencePoints((int) Math.round(val));
                        } else {
                            int next = Math.max(0, (int) Math.round(applyOp(sp.totalExperience, val, op)));
                            sp.setExperienceLevels(0);
                            sp.setExperiencePoints(0);
                            sp.totalExperience = 0;
                            if (next > 0) {
                                sp.giveExperiencePoints(next);
                            }
                        }
                    }
                    case "air" -> {
                        int maxAir = e.getMaxAirSupply();
                        int next = isReset ? maxAir : (int) Math.round(applyOp(e.getAirSupply(), val, op));
                        e.setAirSupply(Math.max(0, Math.min(maxAir, next)));
                    }
                    case "absorption" -> {
                        if (le == null) break;
                        double next = isReset ? 0.0D : applyOp(le.getAbsorptionAmount(), val, op);
                        le.setAbsorptionAmount((float) Math.max(0.0D, Math.min(2048.0D, next)));
                    }
                    case "walk_speed" -> {
                        if (sp == null) break;
                        double cur = sp.getAbilities().getWalkingSpeed();
                        double next = isReset ? 0.1D : applyOp(cur, val, op);
                        sp.getAbilities().setWalkingSpeed((float) Math.max(0.0D, Math.min(1.0D, next)));
                        sp.onUpdateAbilities();
                    }
                    case "fly_speed" -> {
                        if (sp == null) break;
                        double cur = sp.getAbilities().getFlyingSpeed();
                        double next = isReset ? 0.05D : applyOp(cur, val, op);
                        sp.getAbilities().setFlyingSpeed((float) Math.max(0.0D, Math.min(1.0D, next)));
                        sp.onUpdateAbilities();
                    }
                    case "fire_ticks" -> {
                        int cur = Math.max(0, e.getRemainingFireTicks());
                        int next = isReset ? 0 : (int) Math.round(applyOp(cur, val, op));
                        e.setRemainingFireTicks(Math.max(0, Math.min(100000, next)));
                    }
                    case "fall_distance" -> {
                        double next = isReset ? 0.0D : applyOp(e.fallDistance, val, op);
                        e.fallDistance = (float) Math.max(0.0D, Math.min(10000.0D, next));
                    }
                    case "x", "y", "z" -> {
                        double nx = e.getX(), ny = e.getY(), nz = e.getZ();
                        if ("x".equals(prop)) nx = isReset ? 0.0D : applyOp(nx, val, op);
                        else if ("y".equals(prop)) ny = isReset ? 64.0D : applyOp(ny, val, op);
                        else nz = isReset ? 0.0D : applyOp(nz, val, op);
                        if (sp != null) {
                            sp.teleportTo(sp.serverLevel(), nx, ny, nz, sp.getYRot(), sp.getXRot());
                        } else {
                            e.teleportTo(nx, ny, nz);
                        }
                    }
                    case "yaw", "pitch", "body_yaw", "head_yaw" -> {
                        float curYaw = e.getYRot();
                        float curPitch = e.getXRot();
                        float curBody = le != null ? le.yBodyRot : curYaw;
                        float curHead = e.getYHeadRot();
                        Float sYaw = null, sPitch = null, sBody = null, sHead = null;
                        switch (prop) {
                            case "yaw" -> sYaw = (float) (isReset ? 0.0D : applyOp(curYaw, val, op));
                            case "pitch" -> sPitch = (float) Math.max(-90.0D, Math.min(90.0D, isReset ? 0.0D : applyOp(curPitch, val, op)));
                            case "body_yaw" -> sBody = (float) (isReset ? curYaw : applyOp(curBody, val, op));
                            case "head_yaw" -> sHead = (float) (isReset ? curYaw : applyOp(curHead, val, op));
                        }
                        float newYaw = sYaw != null ? sYaw : curYaw;
                        float newPitch = sPitch != null ? sPitch : curPitch;
                        float newBody = sBody != null ? sBody : (sYaw != null ? newYaw : curBody);
                        float newHead = sHead != null ? sHead : (sYaw != null ? newYaw : curHead);
                        byte flags = 0;
                        if (sYaw != null) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_YAW | com.scriptcraft.network.BodyRotationPacket.FLAG_BODY | com.scriptcraft.network.BodyRotationPacket.FLAG_HEAD;
                        if (sPitch != null) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_PITCH;
                        if (sBody != null) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_BODY;
                        if (sHead != null) flags |= com.scriptcraft.network.BodyRotationPacket.FLAG_HEAD;
                        if (sp != null) {
                            if (sYaw != null || sPitch != null) {
                                sp.connection.teleport(sp.getX(), sp.getY(), sp.getZ(), newYaw, newPitch,
                                        java.util.EnumSet.of(
                                                net.minecraft.world.entity.RelativeMovement.X,
                                                net.minecraft.world.entity.RelativeMovement.Y,
                                                net.minecraft.world.entity.RelativeMovement.Z));
                            }
                            if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_BODY) != 0) {
                                sp.setYBodyRot(newBody);
                                sp.yBodyRot = newBody;
                                sp.yBodyRotO = newBody;
                            }
                            if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_HEAD) != 0) {
                                sp.setYHeadRot(newHead);
                                sp.yHeadRot = newHead;
                                sp.yHeadRotO = newHead;
                            }
                            com.scriptcraft.network.BodyRotationPacket.sendToTrackingAndSelf(
                                    sp, com.scriptcraft.network.BodyRotationPacket.setRot(
                                            sp.getUUID(), newYaw, newPitch, newBody, newHead, flags));
                        } else {
                            if (sYaw != null) { e.setYRot(newYaw); e.yRotO = newYaw; }
                            if (sPitch != null) { e.setXRot(newPitch); e.xRotO = newPitch; }
                            if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_BODY) != 0) {
                                e.setYBodyRot(newBody);
                                if (le != null) { le.yBodyRot = newBody; le.yBodyRotO = newBody; }
                            }
                            if ((flags & com.scriptcraft.network.BodyRotationPacket.FLAG_HEAD) != 0) {
                                e.setYHeadRot(newHead);
                                if (le != null) { le.yHeadRot = newHead; le.yHeadRotO = newHead; }
                            }
                        }
                    }
                    case "scale" -> {
                        if (isReset) {
                            EntityScaleManager.reset(ctx.server(), e);
                        } else {
                            EntityScaleData d = EntityScaleManager.get(e);
                            double cur = d == null ? 1.0D : d.baseScale();
                            float next = (float) Math.max(0.05D, Math.min(16.0D, applyOp(cur, val, op)));
                            EntityScaleManager.update(ctx.server(), e,
                                    prev -> new EntityScaleData(next, -1f, -1f, -1f, -1f));
                        }
                    }
                    case "visual_scale" -> {
                        if (isReset) {
                            EntityScaleManager.update(ctx.server(), e, prev -> prev.withVisualScale(-1f));
                        } else {
                            double cur = EntityScaleManager.visualScaleOf(e);
                            float next = (float) Math.max(0.05D, Math.min(16.0D, applyOp(cur, val, op)));
                            EntityScaleManager.update(ctx.server(), e, prev -> prev.withVisualScale(next));
                        }
                    }
                    case "reach" -> {
                        if (le == null) break;
                        double cur = le.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get());
                        double next = isReset ? 0.0D : Math.max(0.5D, Math.min(64.0D, applyOp(cur, val, op)));
                        PhysicsAttrAction.applyAttr(le, net.minecraftforge.common.ForgeMod.BLOCK_REACH.get(), MOD_BLOCK_REACH_UUID, "sc_block_reach", isReset, next);
                        PhysicsAttrAction.applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_REACH.get(), MOD_ENTITY_REACH_UUID, "sc_entity_reach", isReset, Math.max(0.5D, next - 1.5D));
                    }
                    case "step_height" -> {
                        double cur = e.getStepHeight();
                        double next = isReset ? 0.6D : Math.max(0.0D, Math.min(10.0D, applyOp(cur, val, op)));
                        if (isReset) {
                            e.setMaxUpStep(0.6f);
                            if (le != null) {
                                var inst = le.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get());
                                if (inst != null) inst.removeModifier(MOD_STEP_HEIGHT_UUID);
                            }
                        } else {
                            e.setMaxUpStep((float) next);
                            if (le != null) {
                                var inst = le.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get());
                                if (inst != null) {
                                    inst.removeModifier(MOD_STEP_HEIGHT_UUID);
                                    inst.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                                            MOD_STEP_HEIGHT_UUID, "sc_step_height", next - 0.6D,
                                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
                                }
                            }
                        }
                    }
                    case "gravity" -> {
                        if (le == null) break;
                        double cur = e.isNoGravity() ? 0.0D : le.getAttributeValue(net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get());
                        double next = isReset ? 0.08D : Math.max(0.0D, Math.min(2.0D, applyOp(cur, val, op)));
                        if (isReset) {
                            e.setNoGravity(false);
                            PhysicsAttrAction.applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get(), MOD_GRAVITY_UUID, "sc_gravity", true, 0);
                        } else if (Math.abs(next) < 1.0e-5D) {
                            e.setNoGravity(true);
                            PhysicsAttrAction.applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get(), MOD_GRAVITY_UUID, "sc_gravity", false, 0.0D);
                        } else {
                            e.setNoGravity(false);
                            PhysicsAttrAction.applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get(), MOD_GRAVITY_UUID, "sc_gravity", false, next);
                        }
                    }
                    case "armor" -> {
                        if (le == null) break;
                        AttributeInstance attr = le.getAttribute(Attributes.ARMOR);
                        if (attr == null) break;
                        double next = isReset ? attr.getAttribute().getDefaultValue() : applyOp(attr.getBaseValue(), val, op);
                        attr.setBaseValue(Math.max(0.0D, Math.min(1024.0D, next)));
                    }
                    case "attack_damage" -> {
                        if (le == null) break;
                        AttributeInstance attr = le.getAttribute(Attributes.ATTACK_DAMAGE);
                        if (attr == null) break;
                        double next = isReset ? attr.getAttribute().getDefaultValue() : applyOp(attr.getBaseValue(), val, op);
                        attr.setBaseValue(Math.max(0.0D, Math.min(2048.0D, next)));
                    }
                    case "selected_slot", "hotbar_slot" -> {
                        if (sp == null) break;
                        boolean oneBased = "hotbar_slot".equals(prop);
                        int cur = sp.getInventory().selected + (oneBased ? 1 : 0);
                        int next;
                        if (isReset) {
                            next = 0;
                        } else {
                            int raw = (int) Math.round(applyOp(cur, val, op)) - (oneBased ? 1 : 0);
                            next = ("add".equals(op) || "sub".equals(op))
                                    ? Math.floorMod(raw, 9)
                                    : Math.max(0, Math.min(8, raw));
                        }
                        sp.getInventory().selected = next;
                        sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(next));
                    }
                }
            }
        }
    }

    private static final java.util.Map<java.util.UUID, String> CUSTOM_DISPLAY_NAMES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, String> CUSTOM_TABLIST_NAMES = new java.util.concurrent.ConcurrentHashMap<>();

    @Nullable
    public static Component customDisplayName(java.util.UUID uuid) {
        String raw = CUSTOM_DISPLAY_NAMES.get(uuid);
        return raw == null ? null : colored(raw);
    }

    @Nullable
    public static Component customTabListName(java.util.UUID uuid) {
        String raw = CUSTOM_TABLIST_NAMES.get(uuid);
        return raw == null ? null : colored(raw);
    }

    public static void clearCustomNames() {
        CUSTOM_DISPLAY_NAMES.clear();
        CUSTOM_TABLIST_NAMES.clear();
    }

    /** set display name / tablist name of <цель> to <текст> (или reset при value == null). */
    public record SetDisplayName(Target target, @Nullable Expression value, boolean tabList) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String text = null;
            if (value != null) {
                Object raw = value.evaluate(ctx);
                if (raw != null) {
                    String s = Expression.toText(raw);
                    if (!"<none>".equals(s) && !s.isEmpty()) {
                        text = s;
                    }
                }
            }
            for (ServerPlayer p : target.resolve(ctx)) {
                java.util.UUID uid = p.getUUID();
                if (tabList) {
                    if (text == null) {
                        CUSTOM_TABLIST_NAMES.remove(uid);
                    } else {
                        CUSTOM_TABLIST_NAMES.put(uid, text);
                    }
                    p.refreshTabListName();
                    if (p.getServer() != null) {
                        p.getServer().getPlayerList().broadcastAll(
                                new net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket(
                                        net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, p));
                    }
                } else {
                    if (text == null) {
                        CUSTOM_DISPLAY_NAMES.remove(uid);
                    } else {
                        CUSTOM_DISPLAY_NAMES.put(uid, text);
                    }
                    p.refreshDisplayName();
                }
            }
        }
    }

    /** set xp/experience of <цель> to <число>. */
    public record SetXp(Target target, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int xp = Math.max(0, (int) Math.round(number(value, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                p.setExperienceLevels(0);
                p.setExperiencePoints(0);
                p.totalExperience = 0;
                p.giveExperiencePoints(xp);
            }
        }
    }

    /** remove [all|<N>] <предмет> from <цель>'s inventory / take <предмет> from <цель>. */
    public record RemoveItem(Target target, Expression item, @Nullable Expression count, boolean removeAll) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String spec = itemText(item, ctx);
            if (spec.isEmpty() || "<none>".equals(spec)) {
                return;
            }
            int limit = removeAll ? Integer.MAX_VALUE : (count == null ? 1 : Math.max(0, (int) Math.round(number(count, ctx))));
            if (limit <= 0) {
                return;
            }
            for (ServerPlayer p : target.resolve(ctx)) {
                int left = limit;
                var inv = p.getInventory();
                int size = inv.getContainerSize();
                for (int slot = 0; slot < size && left > 0; slot++) {
                    ItemStack st = inv.getItem(slot);
                    if (st.isEmpty() || !ItemStacks.matches(st, spec)) {
                        continue;
                    }
                    if (removeAll || st.getCount() <= left) {
                        if (!removeAll) {
                            left -= st.getCount();
                        }
                        inv.setItem(slot, ItemStack.EMPTY);
                    } else {
                        st.shrink(left);
                        left = 0;
                    }
                }
                inv.setChanged();
                p.inventoryMenu.broadcastChanges();
            }
        }
    }

    /** set name of player's tool / slot <N> of <цель> to <текст>. */
    public record ItemRename(Target target, @Nullable Expression slot, boolean hotbar, boolean heldTool,
                             @Nullable Expression nameExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String text = nameExpr == null ? null : Expression.toText(nameExpr.evaluate(ctx));
            if ("<none>".equals(text)) {
                text = null;
            }
            for (ServerPlayer p : target.resolve(ctx)) {
                ItemStack stack = resolveTargetStack(p, slot, hotbar, heldTool, ctx);
                if (stack.isEmpty()) {
                    continue;
                }
                if (text == null || text.isEmpty()) {
                    stack.resetHoverName();
                } else {
                    stack.setHoverName(colored(text).copy().withStyle(s -> s.withItalic(false)));
                }
                p.getInventory().setChanged();
                p.inventoryMenu.broadcastChanges();
            }
        }
    }

    /**
     * Изменение имени или лора предмета в переменной ({@code set {_item}'s name to "..."} / {@code set {_item}'s lore to "..."}).
     * Если {@code field} == {@code "name"} и в переменной лежит имя онлайн-игрока (не предмет), меняет его display name.
     */
    public record MutateItemVar(String rawVarName, String field, @Nullable Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String varName = ctx.variableName(rawVarName);
            Object current = ctx.getVariable(varName);
            if (current == null) {
                return;
            }
            String rawCur = Expression.toText(current).strip();
            String valText = value == null ? null : Expression.toText(value.evaluate(ctx));
            if ("<none>".equals(valText)) {
                valText = null;
            }
            if ("name".equals(field) && ctx.server() != null) {
                ServerPlayer online = ctx.server().getPlayerList().getPlayerByName(rawCur);
                if (online != null) {
                    if (valText == null || valText.isEmpty()) {
                        CUSTOM_DISPLAY_NAMES.remove(online.getUUID());
                    } else {
                        CUSTOM_DISPLAY_NAMES.put(online.getUUID(), valText);
                    }
                    online.refreshDisplayName();
                    return;
                }
            }
            ItemStacks.Spec spec = ItemStacks.parse(rawCur);
            if (spec.id().isEmpty()) {
                return;
            }
            CompoundTag root = spec.tag() != null ? spec.tag().copy() : new CompoundTag();
            CompoundTag display = root.contains("display", 10) ? root.getCompound("display") : new CompoundTag();
            if ("name".equals(field)) {
                if (valText == null || valText.isEmpty()) {
                    display.remove("Name");
                } else {
                    Component comp = colored(valText).copy().withStyle(s -> s.withItalic(false));
                    display.putString("Name", Component.Serializer.toJson(comp));
                }
            } else if ("lore".equals(field)) {
                if (valText == null) {
                    display.remove("Lore");
                } else {
                    net.minecraft.nbt.ListTag loreTag = new net.minecraft.nbt.ListTag();
                    for (String line : valText.replace("\\n", "\n").split("\n")) {
                        Component comp = colored(line).copy().withStyle(s -> s.withItalic(false));
                        loreTag.add(net.minecraft.nbt.StringTag.valueOf(Component.Serializer.toJson(comp)));
                    }
                    display.put("Lore", loreTag);
                }
            }
            if (!display.isEmpty()) {
                root.put("display", display);
            } else {
                root.remove("display");
            }
            String encoded = root.isEmpty() ? spec.id() : spec.id() + root.toString();
            ctx.setVariable(varName, encoded);
        }
    }

    /** Собрать строковую спецификацию предмета {@code id{SNBT}} с опциональными именем, лором и NBT. */
    public static String encodeDecoratedItem(String rawItem, @Nullable Expression name,
                                             @Nullable List<Expression> lore, @Nullable Expression nbt,
                                             ExecutionContext ctx) {
        ItemStacks.Spec spec = ItemStacks.parse(rawItem);
        if (spec.id().isEmpty()) {
            return rawItem;
        }
        CompoundTag root = spec.tag() != null ? spec.tag().copy() : new CompoundTag();
        if (nbt != null) {
            Object rawNbt = nbt.evaluate(ctx);
            if (rawNbt != null) {
                String snbt = Expression.toText(rawNbt).strip();
                if (!snbt.isEmpty() && !"<none>".equals(snbt)) {
                    root.merge(ItemStacks.parseCompound(snbt));
                }
            }
        }
        if (name != null) {
            Object rawName = name.evaluate(ctx);
            if (rawName != null) {
                String nText = Expression.toText(rawName);
                if (!"<none>".equals(nText)) {
                    CompoundTag display = root.contains("display", 10) ? root.getCompound("display") : new CompoundTag();
                    Component comp = colored(nText).copy().withStyle(s -> s.withItalic(false));
                    display.putString("Name", Component.Serializer.toJson(comp));
                    root.put("display", display);
                }
            }
        }
        if (lore != null && !lore.isEmpty()) {
            CompoundTag display = root.contains("display", 10) ? root.getCompound("display") : new CompoundTag();
            net.minecraft.nbt.ListTag loreTag = new net.minecraft.nbt.ListTag();
            for (Expression le : lore) {
                Object rawLine = le.evaluate(ctx);
                if (rawLine == null) continue;
                String s = Expression.toText(rawLine).replace("\\n", "\n");
                for (String piece : s.split("\n")) {
                    Component comp = colored(piece).copy().withStyle(s2 -> s2.withItalic(false));
                    loreTag.add(net.minecraft.nbt.StringTag.valueOf(Component.Serializer.toJson(comp)));
                }
            }
            display.put("Lore", loreTag);
            root.put("display", display);
        }
        return root.isEmpty() ? spec.id() : spec.id() + root.toString();
    }

    /** set / add / clear lore of slot / player's tool */
    public record ItemLore(Target target, @Nullable Expression slot, boolean hotbar, boolean heldTool,
                           String mode, List<Expression> lines) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<String> resolved = new java.util.ArrayList<>();
            for (Expression lineExpr : lines) {
                String txt = Expression.toText(lineExpr.evaluate(ctx)).replace("\\n", "\n");
                for (String piece : txt.split("\n")) {
                    resolved.add(piece);
                }
            }
            for (ServerPlayer p : target.resolve(ctx)) {
                ItemStack stack = resolveTargetStack(p, slot, hotbar, heldTool, ctx);
                if (stack.isEmpty()) {
                    continue;
                }
                if ("clear".equals(mode)) {
                    CompoundTag display = stack.getTagElement("display");
                    if (display != null) {
                        display.remove("Lore");
                    }
                    continue;
                }
                CompoundTag display = stack.getOrCreateTagElement("display");
                net.minecraft.nbt.ListTag loreTag = "add".equals(mode) && display.contains("Lore", 9)
                        ? display.getList("Lore", 8)
                        : new net.minecraft.nbt.ListTag();
                for (String line : resolved) {
                    Component comp = colored(line).copy().withStyle(s -> s.withItalic(false));
                    loreTag.add(net.minecraft.nbt.StringTag.valueOf(Component.Serializer.toJson(comp)));
                }
                display.put("Lore", loreTag);
            }
        }
    }

    /** enchant slot / player's tool with <id> [level <N>] */
    public record EnchantItem(Target target, @Nullable Expression slot, boolean hotbar, boolean heldTool,
                              Expression enchantId, @Nullable Expression level) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String rawId = Expression.toText(enchantId.evaluate(ctx)).strip().toLowerCase(java.util.Locale.ROOT);
            if (!rawId.contains(":")) {
                rawId = "minecraft:" + rawId;
            }
            ResourceLocation rl = ResourceLocation.tryParse(rawId.strip().toLowerCase(java.util.Locale.ROOT));
            if (rl == null) {
                throw new ScriptRuntimeException("неизвестное зачарование: " + rawId);
            }
            net.minecraft.world.item.enchantment.Enchantment ench =
                    net.minecraftforge.registries.ForgeRegistries.ENCHANTMENTS.getValue(rl);
            if (ench == null) {
                throw new ScriptRuntimeException("зачарование не найдено: " + rawId);
            }
            int lvl = level == null ? 1 : Math.max(1, Math.min(255, (int) Math.round(number(level, ctx))));
            for (ServerPlayer p : target.resolve(ctx)) {
                ItemStack stack = resolveTargetStack(p, slot, hotbar, heldTool, ctx);
                if (!stack.isEmpty()) {
                    stack.enchant(ench, lvl);
                }
            }
        }
    }

    private static ItemStack resolveTargetStack(ServerPlayer p, @Nullable Expression slot, boolean hotbar,
                                                boolean heldTool, ExecutionContext ctx) {
        if (heldTool || slot == null) {
            return p.getMainHandItem();
        }
        int idx = resolveSlotIdx(slot.evaluate(ctx), hotbar, p);
        if (idx < 0) {
            return ItemStack.EMPTY;
        }
        return p.getInventory().getItem(idx);
    }

    private static int resolveSlotIdx(@Nullable Object raw, boolean hotbar, ServerPlayer p) {
        if (hotbar) {
            Double n = Expression.toNumber(raw);
            if (n == null) return -1;
            int idx = (int) Math.round(n) - 1;
            return (idx >= 0 && idx <= 8) ? idx : -1;
        }
        String text = Expression.toText(raw).strip().toLowerCase(java.util.Locale.ROOT);
        return switch (text) {
            case "boots" -> 36;
            case "leggings" -> 37;
            case "chestplate" -> 38;
            case "helmet" -> 39;
            case "offhand", "off-hand" -> 40;
            case "mainhand" -> p.getInventory().selected;
            default -> {
                Double n = Expression.toNumber(raw);
                if (n == null) yield -1;
                int idx = (int) Math.round(n);
                yield (idx >= 0 && idx <= 40) ? idx : -1;
            }
        };
    }

    /** animate screen "<id>" [for <target>] to <X> <Y> [in <T> ticks|seconds] */
    public record AnimateScreenElement(Expression id, @Nullable Target target, Expression x, Expression y,
                                       @Nullable Expression durationTicks) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String elemId = Expression.toText(id.evaluate(ctx));
            int tx = (int) Math.round(number(x, ctx));
            int ty = (int) Math.round(number(y, ctx));
            int ticks = durationTicks == null ? 6 : Math.max(1, Math.min(400, (int) Math.round(number(durationTicks, ctx))));
            int durMs = ticks * 50;
            List<ServerPlayer> players = target == null
                    ? (ctx.player() == null ? List.of() : List.of(ctx.player()))
                    : target.resolve(ctx);
            for (ServerPlayer p : players) {
                com.scriptcraft.screen.ScreenManager.animatePosition(p, elemId, tx, ty, durMs);
            }
        }
    }

    /** 3D-голограммы TextDisplay (1.20.1). */
    public record HologramAction(String op, @Nullable Expression id, @Nullable Expression text,
                                 @Nullable Expression location, @Nullable Target target,
                                 @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                 @Nullable Expression scale, @Nullable String billboard) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if ("clear".equals(op)) {
                HologramManager.clearAll(ctx.server());
                return;
            }
            String holoId = id == null ? "" : Expression.toText(id.evaluate(ctx));
            if ("remove".equals(op)) {
                HologramManager.remove(ctx.server(), holoId);
                return;
            }
            if ("text".equals(op)) {
                HologramManager.setText(ctx.server(), holoId, text == null ? "" : Expression.toText(text.evaluate(ctx)));
                return;
            }
            ServerLevel level = levelOf(ctx);
            double px, py, pz;
            if (location != null) {
                ScriptLocation loc = Places.require(location, ctx);
                ServerLevel resolved = Places.level(ctx.server(), loc);
                if (resolved != null) {
                    level = resolved;
                }
                px = loc.x();
                py = loc.y();
                pz = loc.z();
            } else if (target != null) {
                ServerPlayer p = target.first(ctx);
                if (p == null) {
                    return;
                }
                level = p.serverLevel();
                px = p.getX();
                py = p.getY() + 2.2;
                pz = p.getZ();
            } else {
                px = number(x, ctx);
                py = number(y, ctx);
                pz = number(z, ctx);
            }
            if ("move".equals(op)) {
                HologramManager.move(ctx.server(), level, holoId, px, py, pz);
            } else if ("create".equals(op)) {
                float sc = scale == null ? 1.0f : (float) number(scale, ctx);
                String txt = text == null ? "" : Expression.toText(text.evaluate(ctx));
                HologramManager.create(ctx.server(), level, holoId, txt, px, py, pz, sc, billboard == null ? "center" : billboard);
            }
        }
    }

    /** Ванильные боссбары (ServerBossEvent). */
    public record BossBarAction(String op, @Nullable Expression id, @Nullable Expression title,
                                @Nullable String color, @Nullable String style,
                                @Nullable Expression progress, @Nullable Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if ("clear".equals(op)) {
                BossBarManager.clearAll();
                return;
            }
            String barId = id == null ? "" : Expression.toText(id.evaluate(ctx));
            if ("remove".equals(op)) {
                BossBarManager.remove(barId);
                return;
            }
            List<ServerPlayer> players = target == null
                    ? (ctx.player() == null ? List.of() : List.of(ctx.player()))
                    : target.resolve(ctx);
            switch (op) {
                case "create" -> {
                    String t = title == null ? barId : Expression.toText(title.evaluate(ctx));
                    double prog = progress == null ? 1.0 : number(progress, ctx);
                    BossBarManager.create(barId, t, color == null ? "red" : color, style == null ? "progress" : style, prog, players);
                }
                case "title" -> BossBarManager.setTitle(barId, title == null ? "" : Expression.toText(title.evaluate(ctx)));
                case "progress" -> BossBarManager.setProgress(barId, progress == null ? 1.0 : number(progress, ctx));
                case "color" -> BossBarManager.setColor(barId, color == null ? "red" : color);
                case "style" -> BossBarManager.setStyle(barId, style == null ? "progress" : style);
                case "show" -> BossBarManager.show(barId, players);
                case "hide" -> BossBarManager.hide(barId, players);
                default -> {
                }
            }
        }
    }

    /** play [player] animation <id> [on <цель>] [for <зрители>] [first person|first person only|third person] [speed N] [fade N] */
    public record PlayAnimation(Expression animation, @Nullable Target target, @Nullable Target viewers,
                                @Nullable Expression firstPerson, boolean firstPersonDefault,
                                int viewModeOverride,
                                @Nullable Expression speed, @Nullable Expression fadeTicks) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String animId = Expression.toText(animation.evaluate(ctx)).strip();
            if (animId.isEmpty()) {
                return;
            }
            int vm;
            if (viewModeOverride >= 0) {
                vm = viewModeOverride;
            } else {
                boolean fp = firstPersonDefault;
                if (firstPerson != null) {
                    fp = bool(firstPerson, ctx);
                }
                vm = fp ? com.scriptcraft.network.PlayerAnimPacket.VIEW_ALL
                        : com.scriptcraft.network.PlayerAnimPacket.VIEW_THIRD_PERSON;
            }
            float spd = speed == null ? 1.0f : (float) Math.max(0.05, Math.min(10.0, number(speed, ctx)));
            int fade = fadeTicks == null ? 4 : Math.max(0, Math.min(40, (int) Math.round(number(fadeTicks, ctx))));

            List<ServerPlayer> animated = target == null
                    ? List.of(ctx.requirePlayer())
                    : target.resolve(ctx);
            if (animated.isEmpty()) {
                return;
            }
            List<ServerPlayer> audience = viewers == null ? null : viewers.resolve(ctx);
            for (ServerPlayer subject : animated) {
                if (!AnimationStateTracker.onPlayerPlay(subject, animId, spd)) continue;
                PlayerAnimHitboxManager.onServerPlay(subject, animId, spd);
                com.scriptcraft.network.PlayerAnimPacket pkt = com.scriptcraft.network.PlayerAnimPacket.playWithMode(
                        subject.getUUID(), animId, vm, spd, fade);
                if (audience != null) {
                    for (ServerPlayer viewer : audience) {
                        com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);
                    }
                } else if (vm == com.scriptcraft.network.PlayerAnimPacket.VIEW_FIRST_PERSON) {
                    com.scriptcraft.network.ModNetwork.sendTo(subject, pkt);
                } else {
                    for (ServerPlayer viewer : subject.serverLevel().players()) {
                        com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);
                    }
                }
            }
        }
    }

    /** stop [player] animation [on|of <цель>] [for <зрители>] [fade N] */
    public record StopAnimation(@Nullable Target target, @Nullable Target viewers,
                                @Nullable Expression fadeTicks) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int fade = fadeTicks == null ? 4 : Math.max(0, Math.min(40, (int) Math.round(number(fadeTicks, ctx))));
            List<ServerPlayer> animated = target == null
                    ? List.of(ctx.requirePlayer())
                    : target.resolve(ctx);
            if (animated.isEmpty()) {
                return;
            }
            List<ServerPlayer> audience = viewers == null ? null : viewers.resolve(ctx);
            for (ServerPlayer subject : animated) {
                AnimationStateTracker.onPlayerStop(subject.getUUID());
                PlayerAnimHitboxManager.clearServer(subject);
                com.scriptcraft.network.PlayerAnimPacket pkt = com.scriptcraft.network.PlayerAnimPacket.stop(
                        subject.getUUID(), fade);
                if (audience != null) {
                    for (ServerPlayer viewer : audience) {
                        com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);
                    }
                } else {
                    for (ServerPlayer viewer : subject.serverLevel().players()) {
                        com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);
                    }
                }
            }
        }
    }

    private static void motion(Entity e, double x, double y, double z) {
        e.setDeltaMovement(x, y, z);
        e.hurtMarked = true;
        e.hasImpulse = true;
        if (e instanceof ServerPlayer sp) {
            sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(sp));
        }
    }

    private static ServerLevel levelOf(ExecutionContext ctx) {
        return ctx.player() != null ? ctx.player().serverLevel() : ctx.server().overworld();
    }

    private static void bolt(ServerLevel level, double x, double y, double z, boolean visualOnly) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt == null) {
            return;
        }
        bolt.moveTo(x, y, z);
        bolt.setVisualOnly(visualOnly);
        level.addFreshEntity(bolt);
    }

    // =========================================================================
    // 3D GECKOLIB / BLOCKBENCH СУЩНОСТИ, ПРЕДМЕТЫ, БЛОКИ, NPC, АТТАЧИ И КАТСЦЕНЫ
    // =========================================================================

    private static ServerLevel resolvePosAndLevel(ExecutionContext ctx, @Nullable Target target, @Nullable Expression place,
                                                  @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                                  double[] outXyz) {
        if (x != null && y != null && z != null) {
            outXyz[0] = number(x, ctx);
            outXyz[1] = number(y, ctx);
            outXyz[2] = number(z, ctx);
            return levelOf(ctx);
        }
        if (place != null) {
            ScriptLocation loc = Places.require(place, ctx);
            outXyz[0] = loc.x();
            outXyz[1] = loc.y();
            outXyz[2] = loc.z();
            return Places.level(ctx.server(), loc);
        }
        if (target != null) {
            ScriptLocation loc = Places.fromNamed(target, ctx);
            if (loc != null) {
                outXyz[0] = loc.x();
                outXyz[1] = loc.y();
                outXyz[2] = loc.z();
                return Places.level(ctx.server(), loc);
            }
            ServerPlayer p = target.first(ctx);
            if (p != null) {
                outXyz[0] = p.getX();
                outXyz[1] = p.getY();
                outXyz[2] = p.getZ();
                return p.serverLevel();
            }
        }
        ServerPlayer self = ctx.player();
        if (self != null) {
            outXyz[0] = self.getX();
            outXyz[1] = self.getY();
            outXyz[2] = self.getZ();
            return self.serverLevel();
        }
        outXyz[0] = 0;
        outXyz[1] = 64;
        outXyz[2] = 0;
        return ctx.server().overworld();
    }

    private static void applyOptionalSpawnFacing(Entity entity, ExecutionContext ctx,
                                                 @Nullable String facingCardinal,
                                                 @Nullable EntityTarget facingEntity,
                                                 @Nullable Expression facingPlace) {
        if (facingCardinal != null) {
            Float yaw = switch (facingCardinal) {
                case "south" -> 0f;
                case "west" -> 90f;
                case "north" -> 180f;
                case "east" -> -90f;
                default -> null;
            };
            if (yaw != null) {
                entity.setYRot(yaw);
                entity.setYHeadRot(yaw);
                entity.setYBodyRot(yaw);
            }
            return;
        }
        if (facingEntity != null) {
            Entity fe = facingEntity.first(ctx);
            if (fe != null) {
                orientEntityTowards(entity, fe.getX(), fe.getEyeY(), fe.getZ());
            }
            return;
        }
        if (facingPlace != null) {
            ScriptLocation fl = Places.tryResolveLocation(facingPlace, ctx);
            if (fl != null) {
                orientEntityTowards(entity, fl.x(), fl.y(), fl.z());
            }
        }
    }

    /** spawn geo [entity|mob|boss|turret|prop] <idExpr> at|in front of|behind <pos> [facing ...] [...] */
    public record SpawnGeoEntity(
            Expression idOrModel,
            @Nullable Target atTarget, @Nullable Expression atPlace,
            @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
            @Nullable Expression modelOverride,
            @Nullable Expression texOverride,
            @Nullable Expression animOverride,
            @Nullable String customName,
            @Nullable Expression health,
            @Nullable Expression damage,
            @Nullable Expression scale,
            float hitboxW, float hitboxH,
            @Nullable String aiOverride,
            @Nullable String facingCardinal,
            @Nullable EntityTarget facingEntity,
            @Nullable Expression facingPlace
    ) implements Action {
        public SpawnGeoEntity(
                Expression idOrModel,
                @Nullable Target atTarget, @Nullable Expression atPlace,
                @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                @Nullable Expression modelOverride,
                @Nullable Expression texOverride,
                @Nullable Expression animOverride,
                @Nullable String customName,
                @Nullable Expression health,
                @Nullable Expression damage,
                @Nullable Expression scale,
                float hitboxW, float hitboxH,
                @Nullable String aiOverride) {
            this(idOrModel, atTarget, atPlace, x, y, z, modelOverride, texOverride, animOverride,
                    customName, health, damage, scale, hitboxW, hitboxH, aiOverride, null, null, null);
        }
        @Override
        public void execute(ExecutionContext ctx) {
            double[] xyz = new double[3];
            ServerLevel level = resolvePosAndLevel(ctx, atTarget, atPlace, x, y, z, xyz);
            var geo = com.scriptcraft.registry.ScriptRegistries.GEO_ENTITY.get().create(level);
            if (geo == null) return;
            geo.moveTo(xyz[0], xyz[1], xyz[2], ctx.player() != null ? ctx.player().getYRot() + 180f : 0f, 0f);

            String rawId = Expression.toText(idOrModel.evaluate(ctx)).strip();
            String fullId = rawId.contains(":") ? rawId.toLowerCase(java.util.Locale.ROOT)
                    : (ScriptCraft.MODID + ":" + rawId.toLowerCase(java.util.Locale.ROOT));
            var def = com.scriptcraft.script.ScriptLoader.getProgram().entity(fullId);
            if (def == null && !rawId.contains(":")) {
                for (var e : com.scriptcraft.script.ScriptLoader.getProgram().entities().entrySet()) {
                    if (e.getKey().endsWith(":" + rawId.toLowerCase(java.util.Locale.ROOT))) {
                        def = e.getValue();
                        break;
                    }
                }
            }
            if (def != null) {
                geo.applyDefinition(def);
            } else {
                geo.setDefId(fullId);
                geo.setModelPath(rawId);
                geo.setTexturePath(rawId);
                geo.setAnimFilePath(rawId);
                geo.setAiMode(aiOverride != null ? aiOverride : "hostile");
            }

            if (modelOverride != null) geo.setModelPath(Expression.toText(modelOverride.evaluate(ctx)).strip());
            if (texOverride != null) geo.setTexturePath(Expression.toText(texOverride.evaluate(ctx)).strip());
            if (animOverride != null) geo.setAnimFilePath(Expression.toText(animOverride.evaluate(ctx)).strip());
            if (customName != null) {
                geo.setCustomName(com.scriptcraft.util.TextFormat.format(ctx.format(customName)));
                geo.setCustomNameVisible(true);
            }
            if (health != null) {
                double hp = Math.max(1.0, number(health, ctx));
                AttributeInstance attr = geo.getAttribute(Attributes.MAX_HEALTH);
                if (attr != null) attr.setBaseValue(hp);
                geo.setHealth((float) hp);
            }
            if (damage != null) {
                AttributeInstance attr = geo.getAttribute(Attributes.ATTACK_DAMAGE);
                if (attr != null) attr.setBaseValue(Math.max(0.0, number(damage, ctx)));
            }
            if (scale != null) {
                geo.setGeoScale((float) number(scale, ctx));
            }
            if (hitboxW > 0f && hitboxH > 0f) {
                geo.setHitbox(hitboxW, hitboxH);
            }
            if (aiOverride != null) {
                geo.setAiMode(aiOverride);
            }
            applyOptionalSpawnFacing(geo, ctx, facingCardinal, facingEntity, facingPlace);

            level.addFreshEntity(geo);
            LAST_SPAWNED_UUID = geo.getUUID();
            ctx.setPlaceholder("last_spawned_uuid", geo.getStringUUID());
        }
    }

    /** play/stop geo animation / set geo texture / set geo scale / clear geo entities */
    public record GeoEntityControl(
            String op,
            @Nullable EntityTarget target,
            @Nullable Expression value,
            int loopMode,
            @Nullable Expression speed
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if ("clear_all".equals(op)) {
                for (ServerLevel lvl : ctx.server().getAllLevels()) {
                    List<com.scriptcraft.entity.ScriptGeoEntity> list = new java.util.ArrayList<>();
                    for (Entity e : lvl.getAllEntities()) {
                        if (e instanceof com.scriptcraft.entity.ScriptGeoEntity g) list.add(g);
                    }
                    list.forEach(Entity::discard);
                }
                return;
            }
            if (target == null) return;
            float spd = speed == null ? 1.0f : (float) number(speed, ctx);
            String txt = value == null ? "" : Expression.toText(value.evaluate(ctx)).strip();
            for (Entity e : target.resolve(ctx)) {
                if (e instanceof com.scriptcraft.entity.ScriptGeoEntity geo) {
                    switch (op) {
                        case "play" -> geo.playAnimation(txt, loopMode, spd);
                        case "stop" -> geo.stopAnimation();
                        case "texture" -> geo.setTexturePath(txt);
                        case "scale" -> geo.setGeoScale((float) number(value, ctx));
                        default -> {
                        }
                    }
                }
            }
        }
    }

    /** play / stop item animation <anim> [for <target>] [mainhand|offhand] [first person|third person] [loop|once] [speed N] */
    public record GeoItemAnim(
            @Nullable Expression animName,
            @Nullable Target target,
            boolean offhand,
            int loopMode,
            int viewMode,
            @Nullable Expression speed
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String anim = animName == null ? "" : Expression.toText(animName.evaluate(ctx)).strip();
            float spd = speed == null ? 1.0f : (float) number(speed, ctx);
            List<ServerPlayer> players = target == null
                    ? (ctx.player() == null ? List.of() : List.of(ctx.player()))
                    : target.resolve(ctx);
            for (ServerPlayer p : players) {
                if (!AnimationStateTracker.onGeoItemPlay(p, offhand, anim, loopMode, spd)) continue;
                var pkt = com.scriptcraft.network.GeoSyncPacket.itemAnim(p.getUUID(), offhand, anim, loopMode, spd, viewMode);
                if (viewMode == com.scriptcraft.network.GeoSyncPacket.VIEW_FIRST_PERSON) {
                    com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
                } else {
                    for (ServerPlayer viewer : p.serverLevel().players()) {
                        com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);
                    }
                }
            }
        }
    }

    /** play / stop block animation <anim> at <targeted block | x y z | expr> [loop|once|hold] [speed N] */
    public record GeoBlockAnim(
            @Nullable Expression animName,
            boolean targetedBlock,
            @Nullable Expression place,
            @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
            int loopMode,
            @Nullable Expression speed
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ServerLevel level;
            BlockPos pos;
            if (targetedBlock) {
                ServerPlayer viewer = ctx.requirePlayer();
                String enc = Places.blockLocation(viewer);
                if (enc == null) enc = Places.eventBlockLocation(viewer, ctx);
                if (enc == null) return;
                ScriptLocation loc = Places.require(enc);
                level = Places.level(ctx.server(), loc);
                pos = BlockPos.containing(loc.x(), loc.y(), loc.z());
            } else if (x != null && y != null && z != null) {
                level = levelOf(ctx);
                pos = BlockPos.containing(number(x, ctx), number(y, ctx), number(z, ctx));
            } else if (place != null) {
                ScriptLocation loc = Places.require(place, ctx);
                level = Places.level(ctx.server(), loc);
                pos = BlockPos.containing(loc.x(), loc.y(), loc.z());
            } else {
                return;
            }
            String anim = animName == null ? "" : Expression.toText(animName.evaluate(ctx)).strip();
            float spd = speed == null ? 1.0f : (float) number(speed, ctx);
            if (!AnimationStateTracker.onGeoBlockPlay(level, pos, anim, loopMode, spd)) return;
            if (level.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptBlockEntity sbe) {
                sbe.triggerAnimation(anim, loopMode, spd);
            }
            var pkt = com.scriptcraft.network.GeoSyncPacket.blockAnim(pos, anim, loopMode, spd);
            for (ServerPlayer viewer : level.players()) {
                if (viewer.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 96.0 * 96.0) {
                    com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);
                }
            }
        }
    }

    /** Управление фейковыми игроками-NPC (spawn, remove, clear, skin, name, equip, anim, stop_anim, look, walk). */
    public record NpcAction(
            String op,
            @Nullable Expression npcId,
            @Nullable Target atTarget, @Nullable Expression atPlace,
            @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
            @Nullable Expression strArg,
            @Nullable String modelStyle,
            @Nullable Boolean lookPlayers,
            @Nullable Boolean vulnerable,
            @Nullable Boolean sneaking,
            @Nullable EquipmentSlot slot,
            @Nullable Expression numArg,
            @Nullable Boolean skinTranslucent,
            @Nullable Expression glowExpr,
            @Nullable Expression capeExpr,
            @Nullable Expression layerExpr,
            @Nullable Expression fpsExpr,
            @Nullable String facingCardinal,
            @Nullable EntityTarget facingEntity,
            @Nullable Expression facingPlace
    ) implements Action {
        public NpcAction(
                String op,
                @Nullable Expression npcId,
                @Nullable Target atTarget, @Nullable Expression atPlace,
                @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                @Nullable Expression strArg,
                @Nullable String modelStyle,
                @Nullable Boolean lookPlayers,
                @Nullable Boolean vulnerable,
                @Nullable Boolean sneaking,
                @Nullable EquipmentSlot slot,
                @Nullable Expression numArg,
                @Nullable Boolean skinTranslucent,
                @Nullable Expression glowExpr,
                @Nullable Expression capeExpr,
                @Nullable Expression layerExpr,
                @Nullable Expression fpsExpr
        ) {
            this(op, npcId, atTarget, atPlace, x, y, z, strArg, modelStyle, lookPlayers, vulnerable, sneaking, slot, numArg,
                    skinTranslucent, glowExpr, capeExpr, layerExpr, fpsExpr, null, null, null);
        }
        public NpcAction(
                String op,
                @Nullable Expression npcId,
                @Nullable Target atTarget, @Nullable Expression atPlace,
                @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                @Nullable Expression strArg,
                @Nullable String modelStyle,
                @Nullable Boolean lookPlayers,
                @Nullable Boolean vulnerable,
                @Nullable Boolean sneaking,
                @Nullable EquipmentSlot slot,
                @Nullable Expression numArg
        ) {
            this(op, npcId, atTarget, atPlace, x, y, z, strArg, modelStyle, lookPlayers, vulnerable, sneaking, slot, numArg,
                    null, null, null, null, null, null, null, null);
        }
        @Override
        public void execute(ExecutionContext ctx) {
            if ("clear".equals(op)) {
                NpcManager.clearAll(ctx.server());
                return;
            }
            String id = npcId == null ? "" : Expression.toText(npcId.evaluate(ctx)).strip();
            if (id.isEmpty()) return;

            if ("remove".equals(op)) {
                NpcManager.remove(ctx.server(), id);
                return;
            }
            if ("spawn".equals(op)) {
                NpcManager.remove(ctx.server(), id);
                double[] xyz = new double[3];
                ServerLevel level = resolvePosAndLevel(ctx, atTarget, atPlace, x, y, z, xyz);
                var npc = com.scriptcraft.registry.ScriptRegistries.FAKE_NPC.get().create(level);
                if (npc == null) return;
                float yaw = ctx.player() != null ? ctx.player().getYRot() + 180f : 0f;
                npc.moveTo(xyz[0], xyz[1], xyz[2], yaw, 0f);
                npc.setYHeadRot(yaw);
                npc.setYBodyRot(yaw);
                npc.setNpcId(id);
                if (strArg != null) {
                    npc.setSkinSource(Expression.toText(strArg.evaluate(ctx)).strip());
                } else {
                    npc.setSkinSource(id);
                }
                if (modelStyle != null) npc.setModelStyle(modelStyle);
                if (lookPlayers != null) npc.setLookAtPlayers(lookPlayers);
                if (vulnerable != null) npc.setVulnerable(vulnerable);
                if (sneaking != null) npc.setNpcSneaking(sneaking);
                if (skinTranslucent != null) npc.setSkinTranslucent(skinTranslucent);
                if (glowExpr != null) npc.setSkinGlow(Expression.toText(glowExpr.evaluate(ctx)).strip());
                if (capeExpr != null) npc.setSkinCape(Expression.toText(capeExpr.evaluate(ctx)).strip());
                if (layerExpr != null) npc.setSkinLayers(Expression.toText(layerExpr.evaluate(ctx)).strip());
                if (fpsExpr != null) {
                    Double fv = Expression.toNumber(fpsExpr.evaluate(ctx));
                    if (fv != null) npc.setSkinFps((int) Math.round(fv));
                }
                if (numArg != null) {
                    String display = ctx.format(Expression.toText(numArg.evaluate(ctx)));
                    npc.setCustomName(com.scriptcraft.util.TextFormat.format(display));
                    npc.setCustomNameVisible(true);
                }
                level.addFreshEntity(npc);
                applyOptionalSpawnFacing(npc, ctx, facingCardinal, facingEntity, facingPlace);
                NpcManager.register(npc);
                LAST_SPAWNED_UUID = npc.getUUID();
                ctx.setPlaceholder("last_spawned_uuid", npc.getStringUUID());
                return;
            }

            var npc = NpcManager.find(ctx.server(), id);
            if (npc == null) return;

            switch (op) {
                case "skin" -> {
                    npc.setSkinSource(strArg == null ? "" : Expression.toText(strArg.evaluate(ctx)).strip());
                    if (modelStyle != null) npc.setModelStyle(modelStyle);
                    if (skinTranslucent != null) npc.setSkinTranslucent(skinTranslucent);
                    if (glowExpr != null) npc.setSkinGlow(Expression.toText(glowExpr.evaluate(ctx)).strip());
                    if (capeExpr != null) npc.setSkinCape(Expression.toText(capeExpr.evaluate(ctx)).strip());
                    if (layerExpr != null) npc.setSkinLayers(Expression.toText(layerExpr.evaluate(ctx)).strip());
                    if (fpsExpr != null) {
                        Double fv = Expression.toNumber(fpsExpr.evaluate(ctx));
                        if (fv != null) npc.setSkinFps((int) Math.round(fv));
                    }
                }
                case "cape" -> npc.setSkinCape(strArg == null ? "" : Expression.toText(strArg.evaluate(ctx)).strip());
                case "glow" -> npc.setSkinGlow(strArg == null ? "" : Expression.toText(strArg.evaluate(ctx)).strip());
                case "add_layer" -> {
                    String add = strArg == null ? "" : Expression.toText(strArg.evaluate(ctx)).strip();
                    if (!add.isEmpty()) {
                        String cur = npc.getSkinLayers();
                        npc.setSkinLayers(cur.isEmpty() ? add : (cur + ";" + add));
                    }
                }
                case "clear_layers" -> npc.setSkinLayers("");
                case "name" -> {
                    String nm = strArg == null ? "" : ctx.format(Expression.toText(strArg.evaluate(ctx)));
                    npc.setCustomName(nm.isEmpty() ? null : com.scriptcraft.util.TextFormat.format(nm));
                    npc.setCustomNameVisible(!nm.isEmpty());
                }
                case "equip" -> {
                    if (slot != null && strArg != null) {
                        String itemSpec = Expression.toText(strArg.evaluate(ctx)).strip();
                        ItemStack st = (itemSpec.isEmpty() || itemSpec.equalsIgnoreCase("air") || itemSpec.equalsIgnoreCase("none"))
                                ? ItemStack.EMPTY : ItemStacks.create(itemSpec, 1);
                        npc.setItemSlot(slot, st);
                    }
                }
                case "anim" -> {
                    String anim = strArg == null ? "" : Expression.toText(strArg.evaluate(ctx)).strip();
                    float spd = numArg == null ? 1.0f : (float) number(numArg, ctx);
                    npc.playNpcAnimation(anim, spd);
                }
                case "stop_anim" -> npc.stopNpcAnimation();
                case "look" -> {
                    double[] xyz = new double[3];
                    resolvePosAndLevel(ctx, atTarget, atPlace, x, y, z, xyz);
                    npc.setLookAtPlayers(false);
                    npc.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                            new Vec3(xyz[0], xyz[1] + (atTarget != null ? 1.6 : 0.0), xyz[2]));
                }
                case "walk" -> {
                    double[] xyz = new double[3];
                    resolvePosAndLevel(ctx, atTarget, atPlace, x, y, z, xyz);
                    double spd = numArg == null ? 1.0 : Math.max(0.2, Math.min(3.0, number(numArg, ctx)));
                    npc.getNavigation().moveTo(xyz[0], xyz[1], xyz[2], spd);
                }
                default -> {
                }
            }
        }
    }

    /** Привязка / отвязка 3D-моделей (.geo.json) и предметов к костям игроков и NPC (Props, обновлено в v1.5.5). */
    public record PropAction(
            String op,
            @Nullable Expression slotId,
            @Nullable String bone,
            boolean itemMode,
            @Nullable Expression modelOrItem,
            @Nullable Expression texture,
            @Nullable Expression animation,
            @Nullable EntityTarget entityTarget,
            @Nullable Expression npcIdTarget,
            @Nullable Expression ox, @Nullable Expression oy, @Nullable Expression oz,
            @Nullable Expression rx, @Nullable Expression ry, @Nullable Expression rz,
            @Nullable Expression scale,
            @Nullable Expression boneFilter,
            @Nullable Expression rigMap,
            @Nullable Expression animFile,
            @Nullable Expression animSpeed,
            @Nullable Expression animMode,
            boolean fullBright,
            @Nullable Expression glowTexture,
            @Nullable Expression tintColor
    ) implements Action {
        public PropAction(
                String op,
                @Nullable Expression slotId,
                @Nullable String bone,
                boolean itemMode,
                @Nullable Expression modelOrItem,
                @Nullable Expression texture,
                @Nullable Expression animation,
                @Nullable EntityTarget entityTarget,
                @Nullable Expression npcIdTarget,
                @Nullable Expression ox, @Nullable Expression oy, @Nullable Expression oz,
                @Nullable Expression rx, @Nullable Expression ry, @Nullable Expression rz,
                @Nullable Expression scale
        ) {
            this(op, slotId, bone, itemMode, modelOrItem, texture, animation, entityTarget, npcIdTarget,
                    ox, oy, oz, rx, ry, rz, scale, null, null, null, null, null, false, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            List<java.util.UUID> uuids = new java.util.ArrayList<>();
            if (npcIdTarget != null) {
                var npc = NpcManager.find(ctx.server(), Expression.toText(npcIdTarget.evaluate(ctx)).strip());
                if (npc != null) uuids.add(npc.getUUID());
            } else if (entityTarget != null) {
                for (Entity e : entityTarget.resolve(ctx)) {
                    uuids.add(e.getUUID());
                }
            } else if (ctx.player() != null) {
                uuids.add(ctx.player().getUUID());
            }
            if (uuids.isEmpty()) return;

            if ("clear".equals(op)) {
                for (java.util.UUID u : uuids) {
                    PropManager.clearEntity(ctx.server(), u);
                }
                return;
            }
            String slot = slotId == null ? "default" : Expression.toText(slotId.evaluate(ctx)).strip();
            if ("detach".equals(op)) {
                for (java.util.UUID u : uuids) {
                    PropManager.detach(ctx.server(), u, slot);
                }
                return;
            }
            String mainVal = modelOrItem == null ? "" : Expression.toText(modelOrItem.evaluate(ctx)).strip();
            String texVal = texture == null ? "" : Expression.toText(texture.evaluate(ctx)).strip();
            String animVal = animation == null ? "" : Expression.toText(animation.evaluate(ctx)).strip();
            String filterVal = boneFilter == null ? "" : Expression.toText(boneFilter.evaluate(ctx)).strip();
            String rigVal = rigMap == null ? "" : Expression.toText(rigMap.evaluate(ctx)).strip();
            String animFileVal = animFile == null ? "" : Expression.toText(animFile.evaluate(ctx)).strip();
            float fAnimSpd = animSpeed == null ? 1.0f : (float) Math.max(0.0, Math.min(10.0, number(animSpeed, ctx)));
            String animModeVal = animMode == null ? "auto" : PropManager.normalizeAnimMode(Expression.toText(animMode.evaluate(ctx)));
            String glowTexVal = glowTexture == null ? "" : Expression.toText(glowTexture.evaluate(ctx)).strip();
            int tintArgb = tintColor == null ? 0xFFFFFFFF : PropManager.parseColorArgb(Expression.toText(tintColor.evaluate(ctx)));
            float fox = ox == null ? 0f : (float) number(ox, ctx);
            float foy = oy == null ? 0f : (float) number(oy, ctx);
            float foz = oz == null ? 0f : (float) number(oz, ctx);
            float frx = rx == null ? 0f : (float) number(rx, ctx);
            float fry = ry == null ? 0f : (float) number(ry, ctx);
            float frz = rz == null ? 0f : (float) number(rz, ctx);
            float fsc = scale == null ? 1.0f : (float) number(scale, ctx);

            PropManager.PropSpec spec = new PropManager.PropSpec(
                    slot, bone == null ? "body" : bone, itemMode, mainVal, texVal, animVal,
                    fox, foy, foz, frx, fry, frz, fsc, filterVal, rigVal,
                    animFileVal, fAnimSpd, animModeVal, fullBright, glowTexVal, tintArgb);
            for (java.util.UUID u : uuids) {
                PropManager.attach(ctx.server(), u, spec);
            }
        }
    }

    /** Плавный пролёт камеры / катсцена по точкам Catmull-Rom, удалённые CCTV-камеры и закреплённая 3rd-person камера (v1.5.7). */
    public record CameraCutscene(
            boolean stop,
            @Nullable Target target,
            @Nullable Expression pointsSpec,
            @Nullable Expression fromLoc,
            @Nullable Expression toLoc,
            @Nullable Expression atLoc,
            @Nullable Expression atX, @Nullable Expression atY, @Nullable Expression atZ,
            @Nullable Expression atYaw, @Nullable Expression atPitch,
            @Nullable Expression duration,
            int ticksPerUnit,
            @Nullable EntityTarget lookEntity,
            @Nullable Expression lookNpcId,
            @Nullable Expression lookPlace,
            @Nullable Expression lookX, @Nullable Expression lookY, @Nullable Expression lookZ,
            boolean lockInput,
            boolean lockLook,
            boolean hideHand,
            boolean infinite,
            boolean loadChunks,
            boolean forceCctv,
            int viewDistance,
            byte keyLockMode,
            boolean allowInteract,
            boolean lockPerspective,
            boolean followMode,
            @Nullable EntityTarget followEntity,
            @Nullable Expression followNpcId,
            @Nullable Expression orbitDistance,
            @Nullable Expression orbitHeight,
            @Nullable Expression orbitShoulder,
            boolean orbitRelativeYaw,
            boolean orbitClipWalls,
            boolean freezeHitbox
    ) implements Action {
        public CameraCutscene(
                boolean stop,
                @Nullable Target target,
                @Nullable Expression pointsSpec,
                @Nullable Expression fromLoc,
                @Nullable Expression toLoc,
                @Nullable Expression atLoc,
                @Nullable Expression atX, @Nullable Expression atY, @Nullable Expression atZ,
                @Nullable Expression atYaw, @Nullable Expression atPitch,
                @Nullable Expression duration,
                int ticksPerUnit,
                @Nullable EntityTarget lookEntity,
                @Nullable Expression lookNpcId,
                @Nullable Expression lookPlace,
                @Nullable Expression lookX, @Nullable Expression lookY, @Nullable Expression lookZ,
                boolean lockInput,
                boolean lockLook,
                boolean hideHand,
                boolean infinite,
                boolean loadChunks,
                boolean forceCctv,
                int viewDistance,
                byte keyLockMode,
                boolean allowInteract
        ) {
            this(stop, target, pointsSpec, fromLoc, toLoc, atLoc, atX, atY, atZ, atYaw, atPitch,
                    duration, ticksPerUnit, lookEntity, lookNpcId, lookPlace, lookX, lookY, lookZ,
                    lockInput, lockLook, hideHand, infinite, loadChunks, forceCctv, viewDistance,
                    keyLockMode, allowInteract, true, false, null, null, null, null, null, true, true, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> viewers = target == null
                    ? (ctx.player() == null ? List.of() : List.of(ctx.player()))
                    : target.resolve(ctx);
            if (viewers.isEmpty()) return;

            if (stop) {
                var stopPkt = com.scriptcraft.network.CameraPathPacket.stopCutscene();
                for (ServerPlayer p : viewers) {
                    // Сначала возвращаем камеру и ClientChunkCache игрока на клиенте, затем шлём домашние чанки!
                    com.scriptcraft.network.ModNetwork.sendTo(p, stopPkt);
                    com.scriptcraft.world.RemoteCameraManager.deactivate(p);
                }
                return;
            }

            int durTicks = infinite ? 0
                    : (duration == null ? 100
                    : Math.max(2, Math.min(20 * 600, (int) Math.round(number(duration, ctx) * ticksPerUnit))));

            for (ServerPlayer viewer : viewers) {
                List<com.scriptcraft.network.CameraPathPacket.Waypoint> waypoints = new java.util.ArrayList<>();
                int followEntNetId = -1;
                float fDist = 3.5f, fHeight = 1.65f, fShoulder = 0f, fYaw = 0f, fPitch = 12f;

                if (followMode) {
                    if (followNpcId != null) {
                        var npc = NpcManager.find(ctx.server(), Expression.toText(followNpcId.evaluate(ctx)).strip());
                        if (npc != null) followEntNetId = npc.getId();
                    } else if (followEntity != null) {
                        Entity fe = followEntity.first(ctx);
                        if (fe != null && fe != viewer) followEntNetId = fe.getId();
                    }
                    fDist = orbitDistance != null ? (float) Math.max(0.0, Math.min(64.0, number(orbitDistance, ctx))) : 3.5f;
                    fHeight = orbitHeight != null ? (float) Math.max(-16.0, Math.min(32.0, number(orbitHeight, ctx))) : 1.65f;
                    fShoulder = orbitShoulder != null ? (float) Math.max(-16.0, Math.min(16.0, number(orbitShoulder, ctx))) : 0f;
                    fYaw = atYaw != null ? (float) number(atYaw, ctx) : (orbitRelativeYaw ? 0f : viewer.getYRot());
                    fPitch = atPitch != null ? (float) number(atPitch, ctx) : (lockLook ? 12f : 0f);
                } else if (atLoc != null) {
                    ScriptLocation loc = Places.require(atLoc, ctx);
                    float wyaw = atYaw != null ? (float) number(atYaw, ctx) : loc.yaw();
                    float wpitch = atPitch != null ? (float) number(atPitch, ctx) : loc.pitch();
                    waypoints.add(new com.scriptcraft.network.CameraPathPacket.Waypoint(
                            loc.x(), loc.y(), loc.z(), wyaw, wpitch, true));
                } else if (atX != null && atY != null && atZ != null) {
                    double wx = parseExprOrRel(atX, viewer.getX(), ctx);
                    double wy = parseExprOrRel(atY, viewer.getY(), ctx);
                    double wz = parseExprOrRel(atZ, viewer.getZ(), ctx);
                    boolean hasAng = atYaw != null || atPitch != null;
                    float wyaw = atYaw != null ? (float) number(atYaw, ctx) : viewer.getYRot();
                    float wpitch = atPitch != null ? (float) number(atPitch, ctx) : viewer.getXRot();
                    waypoints.add(new com.scriptcraft.network.CameraPathPacket.Waypoint(wx, wy, wz, wyaw, wpitch, hasAng));
                } else if (pointsSpec != null) {
                    Object evalVal = pointsSpec.evaluate(ctx);
                    ScriptLocation directLoc = ScriptLocation.decode(evalVal);
                    if (directLoc != null) {
                        float wyaw = atYaw != null ? (float) number(atYaw, ctx) : directLoc.yaw();
                        float wpitch = atPitch != null ? (float) number(atPitch, ctx) : directLoc.pitch();
                        waypoints.add(new com.scriptcraft.network.CameraPathPacket.Waypoint(
                                directLoc.x(), directLoc.y(), directLoc.z(), wyaw, wpitch, true));
                    } else {
                        String raw = ctx.format(Expression.toText(evalVal));
                        for (String seg : raw.split(";")) {
                            String trimmed = seg.strip();
                            if (trimmed.isEmpty()) continue;
                            ScriptLocation segLoc = ScriptLocation.decode(trimmed);
                            if (segLoc != null) {
                                waypoints.add(new com.scriptcraft.network.CameraPathPacket.Waypoint(
                                        segLoc.x(), segLoc.y(), segLoc.z(), segLoc.yaw(), segLoc.pitch(), true));
                                continue;
                            }
                            String[] parts = trimmed.split("[,\\s]+");
                            int off = (parts.length >= 4 && parts[0].contains(":")) ? 1 : 0;
                            if (parts.length - off < 3) continue;
                            double wx = parseCoord(parts[off], viewer.getX());
                            double wy = parseCoord(parts[off + 1], viewer.getY());
                            double wz = parseCoord(parts[off + 2], viewer.getZ());
                            boolean hasAng = parts.length - off >= 5;
                            float wyaw = hasAng ? (float) parseCoord(parts[off + 3], viewer.getYRot()) : 0f;
                            float wpitch = hasAng ? (float) parseCoord(parts[off + 4], viewer.getXRot()) : 0f;
                            waypoints.add(new com.scriptcraft.network.CameraPathPacket.Waypoint(wx, wy, wz, wyaw, wpitch, hasAng));
                        }
                    }
                } else if (fromLoc != null && toLoc != null) {
                    ScriptLocation a = Places.require(fromLoc, ctx);
                    ScriptLocation b = Places.require(toLoc, ctx);
                    waypoints.add(new com.scriptcraft.network.CameraPathPacket.Waypoint(a.x(), a.y(), a.z(), a.yaw(), a.pitch(), false));
                    waypoints.add(new com.scriptcraft.network.CameraPathPacket.Waypoint(b.x(), b.y(), b.z(), b.yaw(), b.pitch(), false));
                }
                if (!followMode && waypoints.isEmpty()) continue;

                boolean hasLook = false;
                double lx = 0, ly = 0, lz = 0;
                int entNetId = -1;
                if (lookNpcId != null) {
                    var npc = NpcManager.find(ctx.server(), Expression.toText(lookNpcId.evaluate(ctx)).strip());
                    if (npc != null) {
                        hasLook = true;
                        entNetId = npc.getId();
                        lx = npc.getX(); ly = npc.getEyeY(); lz = npc.getZ();
                    }
                } else if (lookEntity != null) {
                    Entity le = lookEntity.first(ctx);
                    if (le != null) {
                        hasLook = true;
                        entNetId = le.getId();
                        lx = le.getX(); ly = le.getEyeY(); lz = le.getZ();
                    }
                } else if (lookX != null && lookY != null && lookZ != null) {
                    hasLook = true;
                    lx = parseExprOrRel(lookX, viewer.getX(), ctx);
                    ly = parseExprOrRel(lookY, viewer.getY(), ctx);
                    lz = parseExprOrRel(lookZ, viewer.getZ(), ctx);
                } else if (lookPlace != null) {
                    ScriptLocation l = Places.require(lookPlace, ctx);
                    hasLook = true;
                    lx = l.x(); ly = l.y(); lz = l.z();
                }

                // Сначала переключаем камеру и ClientChunkCache на клиенте, и только затем запускаем стриминг чанков с сервера!
                boolean remoteView = !followMode && com.scriptcraft.world.RemoteCameraManager.willUseRemoteView(
                        viewer, waypoints, loadChunks, forceCctv);

                var pkt = new com.scriptcraft.network.CameraPathPacket(
                        com.scriptcraft.network.CameraPathPacket.MODE_PLAY, waypoints, durTicks,
                        hasLook, lx, ly, lz, entNetId,
                        lockInput, lockLook, hideHand, infinite, keyLockMode, remoteView, allowInteract,
                        lockPerspective, followMode, followEntNetId, fDist, fHeight, fShoulder, fYaw, fPitch,
                        orbitRelativeYaw, orbitClipWalls, 0, freezeHitbox);
                com.scriptcraft.network.ModNetwork.sendTo(viewer, pkt);

                if (followMode) {
                    com.scriptcraft.world.RemoteCameraManager.deactivate(viewer);
                } else {
                    com.scriptcraft.world.RemoteCameraManager.activate(
                            viewer, waypoints, durTicks, infinite, loadChunks, forceCctv, viewDistance, lockInput);
                }
                if (freezeHitbox) {
                    com.scriptcraft.world.RemoteCameraManager.freezeHitbox(viewer, durTicks, infinite);
                } else {
                    com.scriptcraft.world.RemoteCameraManager.unfreezeHitbox(viewer);
                }
            }
        }

        private static double parseCoord(String token, double origin) {
            String t = token.strip();
            if (t.startsWith("~")) {
                if (t.length() == 1) return origin;
                return origin + Double.parseDouble(t.substring(1));
            }
            return Double.parseDouble(t);
        }

        static double parseExprOrRel(Expression expr, double origin, ExecutionContext ctx) {
            Object val = expr.evaluate(ctx);
            String txt = Expression.toText(val).strip();
            if (txt.startsWith("~")) {
                return parseCoord(txt, origin);
            }
            return number(expr, ctx);
        }
    }

    // =========================================================================
    // ДИНАМИЧЕСКИЕ БЛОКИ-ХАМЕЛЕОНЫ И УПРАВЛЕНИЕ РЕДСТОУН-СИГНАЛОМ (v1.2.0)
    // =========================================================================

    private static ServerLevel resolveTargetBlockAndPos(ExecutionContext ctx, SetBlock.Mode mode,
                                                        @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                                        @Nullable Expression place, BlockPos[] outPos) {
        switch (mode) {
            case LOOK -> {
                ServerPlayer viewer = ctx.requirePlayer();
                String encoded = Places.blockLocation(viewer);
                if (encoded == null) {
                    encoded = Places.eventBlockLocation(viewer, ctx);
                }
                if (encoded == null) {
                    return null;
                }
                ScriptLocation loc = Places.require(encoded);
                outPos[0] = BlockPos.containing(loc.x(), loc.y(), loc.z());
                return Places.level(ctx.server(), loc);
            }
            case PLACE -> {
                ScriptLocation loc = Places.require(place, ctx);
                outPos[0] = BlockPos.containing(loc.x(), loc.y(), loc.z());
                return Places.level(ctx.server(), loc);
            }
            default -> {
                outPos[0] = BlockPos.containing(number(x, ctx), number(y, ctx), number(z, ctx));
                return levelOf(ctx);
            }
        }
    }

    /** set camouflage|mimic|disguise|texture of block ... [side|face <dir> [bottom|top|left|right]] to <block> [face 0..5] / reset camouflage of block ... [side|face <dir> [half]] */
    public record BlockCamouflage(SetBlock.Mode mode,
                                  @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                  @Nullable Expression place,
                                  @Nullable Expression mimicBlock,
                                  @Nullable Expression faceExpr,
                                  @Nullable Expression targetFaceExpr,
                                  @Nullable Expression halfExpr) implements Action {
        public BlockCamouflage(SetBlock.Mode mode,
                               @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                               @Nullable Expression place,
                               @Nullable Expression mimicBlock,
                               @Nullable Expression faceExpr) {
            this(mode, x, y, z, place, mimicBlock, faceExpr, null, null);
        }

        public BlockCamouflage(SetBlock.Mode mode,
                               @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                               @Nullable Expression place,
                               @Nullable Expression mimicBlock,
                               @Nullable Expression faceExpr,
                               @Nullable Expression targetFaceExpr) {
            this(mode, x, y, z, place, mimicBlock, faceExpr, targetFaceExpr, null);
        }

        /** Возвращает {splitMode, halfIdx} или null, если половина не указана. */
        private static int @Nullable [] parseHalfSpec(@Nullable Expression expr, ExecutionContext ctx) {
            if (expr == null) return null;
            String s = Expression.toText(expr.evaluate(ctx)).strip().toLowerCase(java.util.Locale.ROOT);
            if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
                s = s.substring(1, s.length() - 1).strip();
            }
            return switch (s) {
                case "bottom", "lower", "down_half", "h0", "horizontal_0", "half1", "first" ->
                        new int[]{com.scriptcraft.registry.ScriptBlockEntity.SPLIT_H, 0};
                case "top", "upper", "up_half", "h1", "horizontal_1", "half2", "second" ->
                        new int[]{com.scriptcraft.registry.ScriptBlockEntity.SPLIT_H, 1};
                case "left", "west_half", "v0", "vertical_0" ->
                        new int[]{com.scriptcraft.registry.ScriptBlockEntity.SPLIT_V, 0};
                case "right", "east_half", "v1", "vertical_1" ->
                        new int[]{com.scriptcraft.registry.ScriptBlockEntity.SPLIT_V, 1};
                default -> null;
            };
        }

        private static int parseFaceIndex(@Nullable Expression expr, ExecutionContext ctx) {
            if (expr == null) return -1;
            Object val = expr.evaluate(ctx);
            if (val instanceof Number n) {
                int i = (int) Math.round(n.doubleValue());
                return (i >= 0 && i <= 5) ? i : -1;
            }
            String s = Expression.toText(val).strip().toLowerCase(java.util.Locale.ROOT);
            if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
                s = s.substring(1, s.length() - 1).strip();
            }
            return switch (s) {
                case "down", "bottom", "0" -> net.minecraft.core.Direction.DOWN.get3DDataValue();
                case "up", "top", "1" -> net.minecraft.core.Direction.UP.get3DDataValue();
                case "north", "2" -> net.minecraft.core.Direction.NORTH.get3DDataValue();
                case "south", "3" -> net.minecraft.core.Direction.SOUTH.get3DDataValue();
                case "west", "4" -> net.minecraft.core.Direction.WEST.get3DDataValue();
                case "east", "5" -> net.minecraft.core.Direction.EAST.get3DDataValue();
                default -> {
                    try {
                        int i = (int) Math.round(Double.parseDouble(s));
                        yield (i >= 0 && i <= 5) ? i : -1;
                    } catch (NumberFormatException ex) {
                        yield -1;
                    }
                }
            };
        }

        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            BlockPos pos = posHolder[0];
            com.scriptcraft.registry.ScriptBlockEntity sbe = com.scriptcraft.registry.ScriptBlock.getOrCreateBlockEntity(level, pos);
            if (sbe == null) {
                return;
            }
            int targetFace = parseFaceIndex(targetFaceExpr, ctx);
            int[] halfSpec = parseHalfSpec(halfExpr, ctx);
            if (mimicBlock == null) {
                if (targetFace >= 0 && halfSpec != null) sbe.clearFaceHalfMimic(targetFace, halfSpec[1]);
                else if (targetFace >= 0) sbe.clearFaceMimic(targetFace);
                else sbe.clearAllMimics();
                return;
            }
            String raw = Expression.toText(mimicBlock.evaluate(ctx)).strip().toLowerCase(java.util.Locale.ROOT);
            if (raw.isEmpty() || raw.equals("none") || raw.equals("air") || raw.equals("minecraft:air") || raw.equals("reset")) {
                if (targetFace >= 0 && halfSpec != null) sbe.clearFaceHalfMimic(targetFace, halfSpec[1]);
                else if (targetFace >= 0) sbe.clearFaceMimic(targetFace);
                else sbe.clearAllMimics();
                return;
            }
            Block b = com.scriptcraft.registry.Bindings.current().resolveBlock(raw);
            if (b == null || b == net.minecraft.world.level.block.Blocks.AIR) {
                throw new ScriptRuntimeException(Messages.get("effect.unknown_block", raw));
            }
            net.minecraft.resources.ResourceLocation key = ForgeRegistries.BLOCKS.getKey(b);
            if (key == null) {
                return;
            }
            int srcFace = parseFaceIndex(faceExpr, ctx);
            if (targetFace >= 0 && halfSpec != null) {
                sbe.setFaceHalfMimic(targetFace, (byte) halfSpec[0], halfSpec[1], key.toString(), srcFace);
            } else if (targetFace >= 0) {
                sbe.setFaceMimic(targetFace, key.toString(), srcFace);
            } else {
                sbe.setMimic(key.toString(), srcFace);
            }
        }
    }

    /** set redstone [power|signal] of block ... to <0..15> / reset redstone of block ... */
    public record BlockRedstone(SetBlock.Mode mode,
                                @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                @Nullable Expression place,
                                @Nullable Expression powerExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            BlockPos pos = posHolder[0];
            com.scriptcraft.registry.ScriptBlockEntity sbe = com.scriptcraft.registry.ScriptBlock.getOrCreateBlockEntity(level, pos);
            if (sbe == null) {
                return;
            }
            int val = powerExpr == null ? -1 : Math.max(-1, Math.min(15, (int) Math.round(number(powerExpr, ctx))));
            sbe.setDynamicSignal(val);
            Block srcBlock = level.getBlockState(pos).getBlock();
            level.updateNeighborsAt(pos, srcBlock);
            for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
                level.updateNeighborsAt(pos.relative(dir), srcBlock);
            }
        }
    }

    /** set collision of block ... to <true|false> / reset collision of block ... */
    public record BlockCollision(SetBlock.Mode mode,
                                 @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                 @Nullable Expression place,
                                 @Nullable Expression collisionExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            BlockPos pos = posHolder[0];
            if (level.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptGeoColliderEntity collider
                    && collider.parentPos() != null) {
                pos = collider.parentPos();
            }
            com.scriptcraft.registry.ScriptBlockEntity sbe = com.scriptcraft.registry.ScriptBlock.getOrCreateBlockEntity(level, pos);
            if (sbe == null) {
                return;
            }
            if (collisionExpr == null) {
                sbe.setDynamicCollision(-1);
                return;
            }
            Object raw = collisionExpr.evaluate(ctx);
            boolean val;
            if (raw instanceof Boolean b) {
                val = b;
            } else if (raw instanceof Number n) {
                val = n.doubleValue() != 0;
            } else {
                String s = Expression.toText(raw).strip().toLowerCase(java.util.Locale.ROOT);
                if (s.equals("reset") || s.equals("default") || s.equals("auto")) {
                    sbe.setDynamicCollision(-1);
                    return;
                }
                val = s.equals("true") || s.equals("yes") || s.equals("on") || s.equals("1");
            }
            sbe.setDynamicCollision(val ? 1 : 0);
        }
    }

    /** set facing|powered|lit|open|waterlogged|half|face|axis|part|roll | property <name> of block ... to <val> */
    public record SetBlockProperty(SetBlock.Mode mode,
                                   @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                   @Nullable Expression place,
                                   @Nullable String fixedProp,
                                   @Nullable Expression propNameExpr,
                                   Expression valueExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            String prop = fixedProp != null ? fixedProp : Expression.toText(propNameExpr.evaluate(ctx));
            String val = Expression.toText(valueExpr.evaluate(ctx));
            BlockStateHelper.setProperty(level, posHolder[0], prop, val);
        }
    }

    /** set properties|state of block ... to "facing=south,powered=true" */
    public record SetBlockProperties(SetBlock.Mode mode,
                                     @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                     @Nullable Expression place,
                                     Expression propsExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            BlockStateHelper.setProperties(level, posHolder[0], Expression.toText(propsExpr.evaluate(ctx)));
        }
    }

    /** toggle [property <name> of] block ... */
    public record ToggleBlock(SetBlock.Mode mode,
                              @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                              @Nullable Expression place,
                              @Nullable Expression propNameExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            String prop = propNameExpr == null ? null : Expression.toText(propNameExpr.evaluate(ctx));
            BlockStateHelper.toggleProperty(level, posHolder[0], prop);
        }
    }

    /** rotate block ... */
    public record RotateBlock(SetBlock.Mode mode,
                              @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                              @Nullable Expression place) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            BlockStateHelper.rotateBlock(level, posHolder[0]);
        }
    }

    /** set|merge block nbt of block ... to "{...}" */
    public record SetBlockNbt(SetBlock.Mode mode,
                              @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                              @Nullable Expression place,
                              Expression nbtExpr, boolean merge) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, mode, x, y, z, place, posHolder);
            if (level == null || posHolder[0] == null) {
                return;
            }
            BlockStateHelper.applyNbt(level, posHolder[0], Expression.toText(nbtExpr.evaluate(ctx)), merge);
        }
    }

    // =========================================================================
    // ФИЗИКА, RAYCAST, ТРАНСПОРТ, МАСШТАБ/ХИТБОКСЫ, МИРЫ, СХЕМАТИКИ И БЛОЧНЫЕ ДАННЫЕ (v1.2.6)
    // =========================================================================

    private static final java.util.UUID MOD_BLOCK_REACH_UUID = java.util.UUID.fromString("a1b2c3d4-1260-4001-8000-000000000001");
    private static final java.util.UUID MOD_ENTITY_REACH_UUID = java.util.UUID.fromString("a1b2c3d4-1260-4001-8000-000000000002");
    private static final java.util.UUID MOD_GRAVITY_UUID = java.util.UUID.fromString("a1b2c3d4-1260-4001-8000-000000000003");
    private static final java.util.UUID MOD_STEP_HEIGHT_UUID = java.util.UUID.fromString("a1b2c3d4-1260-4001-8000-000000000004");

    /** Универсальный 3D Raycast: raycast from ... [direction ...] distance <N> [ignore blocks|entities] [include fluids] [pass_through "..."] */
    public record RaycastAction(
            @Nullable EntityTarget fromEntity,
            boolean eyeOrigin,
            @Nullable Expression fromPlace,
            @Nullable Expression oxExpr,
            @Nullable Expression oyExpr,
            @Nullable Expression ozExpr,
            @Nullable Expression dirVecExpr,
            @Nullable Expression yawExpr,
            @Nullable Expression pitchExpr,
            Expression distanceExpr,
            boolean ignoreBlocks,
            boolean ignoreEntities,
            boolean includeFluids,
            @Nullable Expression passThroughExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            ServerLevel level = levelOf(ctx);
            Entity shooter = null;
            net.minecraft.world.phys.Vec3 origin;
            net.minecraft.world.phys.Vec3 dir = new net.minecraft.world.phys.Vec3(0, 0, 1);

            if (fromEntity != null) {
                if (!eyeOrigin && fromEntity instanceof EntityTarget.Players pl) {
                    ScriptLocation namedLoc = Places.fromNamed(pl.target(), ctx);
                    if (namedLoc != null) {
                        level = Places.level(ctx.server(), namedLoc);
                        origin = new net.minecraft.world.phys.Vec3(namedLoc.x(), namedLoc.y(), namedLoc.z());
                        dir = net.minecraft.world.phys.Vec3.directionFromRotation(namedLoc.pitch(), namedLoc.yaw());
                        if (ctx.player() != null) shooter = ctx.player();
                    } else {
                        Entity e = fromEntity.first(ctx);
                        if (e == null) return;
                        shooter = e;
                        if (e.level() instanceof ServerLevel sl) level = sl;
                        origin = e.position();
                        dir = e.getViewVector(1.0f);
                    }
                } else {
                    Entity e = fromEntity.first(ctx);
                    if (e == null) {
                        return;
                    }
                    shooter = e;
                    if (e.level() instanceof ServerLevel sl) {
                        level = sl;
                    }
                    origin = eyeOrigin ? e.getEyePosition() : e.position();
                    dir = e.getViewVector(1.0f);
                }
            } else if (oxExpr != null && oyExpr != null && ozExpr != null) {
                origin = new net.minecraft.world.phys.Vec3(number(oxExpr, ctx), number(oyExpr, ctx), number(ozExpr, ctx));
                if (ctx.player() != null) {
                    shooter = ctx.player();
                    dir = ctx.player().getViewVector(1.0f);
                }
            } else if (fromPlace != null) {
                ScriptLocation sl = Places.require(fromPlace, ctx);
                level = Places.level(ctx.server(), sl);
                origin = new net.minecraft.world.phys.Vec3(sl.x(), sl.y(), sl.z());
                dir = net.minecraft.world.phys.Vec3.directionFromRotation(sl.pitch(), sl.yaw());
                if (ctx.player() != null) {
                    shooter = ctx.player();
                }
            } else {
                ServerPlayer sp = ctx.requirePlayer();
                shooter = sp;
                level = sp.serverLevel();
                origin = sp.getEyePosition();
                dir = sp.getViewVector(1.0f);
            }

            if (yawExpr != null && pitchExpr != null) {
                float yw = (float) number(yawExpr, ctx);
                float pt = (float) number(pitchExpr, ctx);
                dir = net.minecraft.world.phys.Vec3.directionFromRotation(pt, yw);
            } else if (dirVecExpr != null) {
                Object rawVec = dirVecExpr.evaluate(ctx);
                double[] dv = ScriptLocation.decodeVec(rawVec);
                if (dv != null) {
                    dir = new net.minecraft.world.phys.Vec3(dv[0], dv[1], dv[2]);
                } else {
                    String txt = Expression.toText(rawVec).strip();
                    String[] sp = txt.split("[\\s,;]+");
                    if (sp.length >= 3) {
                        try {
                            dir = new net.minecraft.world.phys.Vec3(
                                    Double.parseDouble(sp[0]), Double.parseDouble(sp[1]), Double.parseDouble(sp[2]));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }

            java.util.Set<String> passSet = new java.util.HashSet<>();
            if (passThroughExpr != null) {
                String rawPass = Expression.toText(passThroughExpr.evaluate(ctx));
                for (String item : rawPass.split("[,;\\s]+")) {
                    String clean = item.strip().toLowerCase(java.util.Locale.ROOT);
                    if (!clean.isEmpty() && !"<none>".equals(clean)) {
                        passSet.add(clean);
                    }
                }
            }

            double maxDist = number(distanceExpr, ctx);
            RaycastEngine.Result res = RaycastEngine.perform(
                    level, origin, dir, maxDist, shooter,
                    ignoreBlocks, ignoreEntities, includeFluids, passSet);
            RaycastEngine.applyToContext(ctx, res);
        }
    }

    /** Посадка / высадка: make <rider> ride/sit <vehicle | block at X Y Z | clicked block | targeted block> [offset <Y>] [facing ...] [yaw <N>] [pitch <N>] [lock_rotation] */
    public record MountAction(
            String mode,
            EntityTarget riders,
            @Nullable EntityTarget vehicleTarget,
            boolean seatOnBlock,
            @Nullable SetBlock.Mode blockMode,
            @Nullable Expression bx,
            @Nullable Expression by,
            @Nullable Expression bz,
            @Nullable Expression bPlace,
            @Nullable Expression offsetYExpr,
            @Nullable String facingMode,
            @Nullable EntityTarget facingEntity,
            @Nullable Expression facingExpr,
            @Nullable Expression pitchExpr,
            boolean lockRotation,
            @Nullable Expression seatExpr
    ) implements Action {
        public MountAction(String mode, EntityTarget riders, @Nullable EntityTarget vehicleTarget,
                           boolean seatOnBlock, @Nullable SetBlock.Mode blockMode,
                           @Nullable Expression bx, @Nullable Expression by, @Nullable Expression bz,
                           @Nullable Expression bPlace, @Nullable Expression offsetYExpr,
                           @Nullable String facingMode, @Nullable EntityTarget facingEntity,
                           @Nullable Expression facingExpr, @Nullable Expression pitchExpr,
                           boolean lockRotation) {
            this(mode, riders, vehicleTarget, seatOnBlock, blockMode, bx, by, bz, bPlace, offsetYExpr,
                    facingMode, facingEntity, facingExpr, pitchExpr, lockRotation, null);
        }

        public MountAction(String mode, EntityTarget riders, @Nullable EntityTarget vehicleTarget,
                           boolean seatOnBlock, @Nullable SetBlock.Mode blockMode,
                           @Nullable Expression bx, @Nullable Expression by, @Nullable Expression bz,
                           @Nullable Expression bPlace, @Nullable Expression offsetYExpr) {
            this(mode, riders, vehicleTarget, seatOnBlock, blockMode, bx, by, bz, bPlace, offsetYExpr,
                    null, null, null, null, false, null);
        }

        private static @Nullable Float parseDirectionYaw(String raw) {
            if (raw == null || raw.isBlank()) return null;
            String s = raw.strip().toLowerCase(java.util.Locale.ROOT);
            return switch (s) {
                case "south", "s", "юг" -> 0.0f;
                case "west", "w", "запад" -> 90.0f;
                case "north", "n", "север" -> 180.0f;
                case "east", "e", "восток" -> -90.0f;
                case "southwest", "sw" -> 45.0f;
                case "northwest", "nw" -> 135.0f;
                case "northeast", "ne" -> -135.0f;
                case "southeast", "se" -> -45.0f;
                default -> {
                    try {
                        yield Float.parseFloat(s.replace(",", "."));
                    } catch (NumberFormatException ignored) {
                        yield null;
                    }
                }
            };
        }

        private static @Nullable Float blockFacingYaw(ServerLevel level, BlockPos pos, boolean opposite) {
            BlockState st = level.getBlockState(pos);
            net.minecraft.core.Direction dir = null;
            if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)) {
                dir = st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING);
            } else if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)) {
                dir = st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING);
            } else {
                for (var prop : st.getProperties()) {
                    if (prop instanceof net.minecraft.world.level.block.state.properties.DirectionProperty dp) {
                        dir = st.getValue(dp);
                        break;
                    }
                }
            }
            if (dir == null || dir.getAxis().isVertical()) {
                return null;
            }
            if (opposite) {
                dir = dir.getOpposite();
            }
            return dir.toYRot();
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            if ("dismount".equals(mode)) {
                for (Entity r : riders.resolve(ctx)) {
                    VehicleManager.dismount(r);
                }
                return;
            }
            if ("eject".equals(mode)) {
                for (Entity v : riders.resolve(ctx)) {
                    VehicleManager.ejectPassengers(v);
                }
                return;
            }
            Float customOff = offsetYExpr == null ? null : (float) number(offsetYExpr, ctx);
            if (seatOnBlock) {
                double offY = customOff != null ? customOff : 0.55D;
                Float explicitPitch = pitchExpr == null ? null : (float) number(pitchExpr, ctx);
                if (blockMode != null) {
                    BlockPos[] posHolder = new BlockPos[1];
                    ServerLevel level = resolveTargetBlockAndPos(ctx, blockMode, bx, by, bz, bPlace, posHolder);
                    if (level == null || posHolder[0] == null) return;
                    BlockPos seatPos = posHolder[0];
                    Float yaw = resolveSitYaw(ctx, level, seatPos, offY);
                    for (Entity r : riders.resolve(ctx)) {
                        VehicleManager.sitOnBlock(level, r, seatPos, offY, yaw, explicitPitch, lockRotation);
                    }
                } else {
                    for (Entity r : riders.resolve(ctx)) {
                        if (!(r.level() instanceof ServerLevel sl)) continue;
                        BlockPos seatPos = r.blockPosition();
                        Float yaw = resolveSitYaw(ctx, sl, seatPos, offY);
                        VehicleManager.sitOnBlock(sl, r, seatPos, offY, yaw, explicitPitch, lockRotation);
                    }
                }
                return;
            }
            if (vehicleTarget != null) {
                Entity veh = vehicleTarget.first(ctx);
                if (veh == null) return;
                String seatSpec = seatExpr == null ? null : Expression.toText(seatExpr.evaluate(ctx));
                if ("dismount_seat".equals(mode) && seatSpec != null) {
                    VehicleManager.dismountSeat(veh, seatSpec);
                    return;
                }
                if ("set_driver".equals(mode)) {
                    Entity drv = riders.first(ctx);
                    if (drv != null) VehicleManager.setDriver(veh, drv);
                    return;
                }
                for (Entity r : riders.resolve(ctx)) {
                    VehicleManager.mountEntityInSeat(r, veh, seatSpec, customOff);
                }
            }
        }

        private @Nullable Float resolveSitYaw(ExecutionContext ctx, ServerLevel level, BlockPos seatPos, double offY) {
            if (facingMode == null || facingMode.isEmpty()) {
                return null;
            }
            double sx = seatPos.getX() + 0.5D;
            double sz = seatPos.getZ() + 0.5D;
            return switch (facingMode) {
                case "block" -> blockFacingYaw(level, seatPos, false);
                case "block_opposite" -> blockFacingYaw(level, seatPos, true);
                case "yaw" -> facingExpr == null ? null : (float) number(facingExpr, ctx);
                case "entity" -> {
                    Entity tgt = facingEntity == null ? null : facingEntity.first(ctx);
                    if (tgt == null) yield null;
                    yield (float) (Math.atan2(tgt.getZ() - sz, tgt.getX() - sx) * (180.0D / Math.PI) - 90.0D);
                }
                case "expr" -> {
                    if (facingExpr == null) yield null;
                    Object raw = facingExpr.evaluate(ctx);
                    if (raw instanceof Number num) {
                        yield num.floatValue();
                    }
                    ScriptLocation loc = ScriptLocation.decode(raw);
                    if (loc != null) {
                        yield (float) (Math.atan2(loc.z() - sz, loc.x() - sx) * (180.0D / Math.PI) - 90.0D);
                    }
                    String txt = Expression.toText(raw);
                    Float dirYaw = parseDirectionYaw(txt);
                    if (dirYaw != null) yield dirYaw;
                    yield null;
                }
                default -> null;
            };
        }
    }

    /** Плавное физическое вождение транспорта в on steer: drive vehicle [of <player>] speed <N> [turn_speed <deg>] [step_height <N>] */
    public record DriveVehicleAction(Target driverTarget, Expression speedExpr,
                                     @Nullable Expression turnSpeedExpr, @Nullable Expression stepHeightExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            double maxSpd = number(speedExpr, ctx);
            double turnDeg = turnSpeedExpr == null ? 4.5D : number(turnSpeedExpr, ctx);
            float stepH = stepHeightExpr == null ? 1.1f : (float) number(stepHeightExpr, ctx);
            for (ServerPlayer sp : driverTarget.resolve(ctx)) {
                VehicleManager.driveVehicle(sp, maxSpd, turnDeg, stepH);
            }
        }
    }

    /** Масштаб + опциональный независимый визуал и независимый хитбокс (set scale / set visual scale / set hitbox / reset scale / reset hitbox). */
    public record ScaleHitboxAction(
            String mode,
            EntityTarget targets,
            @Nullable Expression baseScaleExpr,
            @Nullable Expression visualScaleExpr,
            float hitboxWidth,
            float hitboxHeight,
            @Nullable Expression hbWExpr,
            @Nullable Expression hbHExpr,
            @Nullable Expression eyeHeightExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            if ("reset_all".equals(mode)) {
                for (Entity e : targets.resolve(ctx)) {
                    EntityScaleManager.reset(ctx.server(), e);
                }
                return;
            }
            Float bs = baseScaleExpr == null ? null : (float) number(baseScaleExpr, ctx);
            Float vs = visualScaleExpr == null ? null : (float) number(visualScaleExpr, ctx);
            float hw = hbWExpr != null ? (float) number(hbWExpr, ctx) : hitboxWidth;
            float hh = hbHExpr != null ? (float) number(hbHExpr, ctx) : hitboxHeight;
            Float eh = eyeHeightExpr == null ? null : (float) number(eyeHeightExpr, ctx);

            for (Entity e : targets.resolve(ctx)) {
                EntityScaleManager.update(ctx.server(), e, prev -> switch (mode) {
                    case "scale" -> {
                        float nextBase = bs != null ? bs : prev.baseScale();
                        float nextVis = vs != null ? vs : -1f;
                        float nextW = hw > 0f ? hw : -1f;
                        float nextH = hh > 0f ? hh : -1f;
                        float nextEye = eh != null ? eh : -1f;
                        yield new EntityScaleData(nextBase, nextVis, nextW, nextH, nextEye);
                    }
                    case "visual" -> prev.withVisualScale(vs != null ? vs : 1.0f);
                    case "hitbox" -> prev.withHitbox(hw, hh, eh != null ? eh : -1f);
                    case "reset_hitbox" -> prev.withHitbox(-1f, -1f, -1f);
                    default -> prev;
                });
            }
        }
    }

    /** Физические атрибуты дальности рук (reach), гравитации (gravity) и высоты шага (step height). */
    public record PhysicsAttrAction(String attr, boolean reset, EntityTarget targets, @Nullable Expression valueExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            double val = (reset || valueExpr == null) ? 0.0D : number(valueExpr, ctx);
            for (Entity e : targets.resolve(ctx)) {
                switch (attr) {
                    case "reach" -> {
                        if (e instanceof LivingEntity le) {
                            applyAttr(le, net.minecraftforge.common.ForgeMod.BLOCK_REACH.get(), MOD_BLOCK_REACH_UUID, "sc_block_reach", reset, val);
                            applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_REACH.get(), MOD_ENTITY_REACH_UUID, "sc_entity_reach", reset, Math.max(0.5D, val - 1.5D));
                        }
                    }
                    case "gravity" -> {
                        if (reset) {
                            e.setNoGravity(false);
                            if (e instanceof LivingEntity le) {
                                applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get(), MOD_GRAVITY_UUID, "sc_gravity", true, 0);
                            }
                        } else {
                            if (Math.abs(val) < 1.0e-5D) {
                                e.setNoGravity(true);
                                if (e instanceof LivingEntity le) {
                                    applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get(), MOD_GRAVITY_UUID, "sc_gravity", false, 0.0D);
                                }
                            } else {
                                e.setNoGravity(false);
                                if (e instanceof LivingEntity le) {
                                    applyAttr(le, net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get(), MOD_GRAVITY_UUID, "sc_gravity", false, val);
                                }
                            }
                        }
                    }
                    case "step_height" -> {
                        if (reset) {
                            e.setMaxUpStep(0.6f);
                            if (e instanceof LivingEntity le) {
                                var inst = le.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get());
                                if (inst != null) inst.removeModifier(MOD_STEP_HEIGHT_UUID);
                            }
                        } else {
                            float clamped = (float) Math.max(0.0D, Math.min(10.0D, val));
                            e.setMaxUpStep(clamped);
                            if (e instanceof LivingEntity le) {
                                var inst = le.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get());
                                if (inst != null) {
                                    inst.removeModifier(MOD_STEP_HEIGHT_UUID);
                                    inst.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                                            MOD_STEP_HEIGHT_UUID, "sc_step_height", clamped - 0.6D,
                                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
                                }
                            }
                        }
                    }
                }
            }
        }

        static void applyAttr(LivingEntity le, net.minecraft.world.entity.ai.attributes.Attribute attr,
                                      java.util.UUID uuid, String name, boolean reset, double desiredTotal) {
            var inst = le.getAttribute(attr);
            if (inst == null) return;
            inst.removeModifier(uuid);
            if (!reset) {
                double diff = desiredTotal - inst.getBaseValue();
                inst.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        uuid, name, diff, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
            }
        }
    }

    /** Массовая заливка и замена блоков: fill from <pos1> to <pos2> [in world <w>] with <block> [replacing <filter>] [hollow|outline] */
    public record FillBlocksAction(
            @Nullable Expression place1, @Nullable Expression x1, @Nullable Expression y1, @Nullable Expression z1,
            @Nullable Expression place2, @Nullable Expression x2, @Nullable Expression y2, @Nullable Expression z2,
            @Nullable Expression worldExpr,
            Expression fillBlockExpr,
            @Nullable Expression replacingExpr,
            String mode
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            ServerLevel[] lvlOut = new ServerLevel[]{levelOf(ctx)};
            BlockPos p1 = resolveCornerPos(ctx, place1, x1, y1, z1, lvlOut);
            BlockPos p2 = resolveCornerPos(ctx, place2, x2, y2, z2, lvlOut);
            ServerLevel level = resolveExplicitWorld(ctx, worldExpr, lvlOut[0]);
            String rawFill = Expression.toText(fillBlockExpr.evaluate(ctx));
            BlockState fillState = com.scriptcraft.world.SchematicWorldEngine.parseBlockState(level, rawFill);
            String repl = replacingExpr == null ? null : Expression.toText(replacingExpr.evaluate(ctx));
            com.scriptcraft.world.SchematicWorldEngine.fillBlocks(level, p1, p2, fillState, repl, mode);
        }
    }

    /** Сохранение и вставка схематик: save schematic / paste schematic */
    public record SchematicAction(
            boolean paste,
            Expression nameExpr,
            @Nullable Expression place1, @Nullable Expression x1, @Nullable Expression y1, @Nullable Expression z1,
            @Nullable Expression place2, @Nullable Expression x2, @Nullable Expression y2, @Nullable Expression z2,
            @Nullable Target atTarget,
            @Nullable Expression originPlace, @Nullable Expression ox, @Nullable Expression oy, @Nullable Expression oz,
            @Nullable Expression worldExpr,
            @Nullable Expression rotateExpr,
            String mirrorMode,
            boolean ignoreAir
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            String name = Expression.toText(nameExpr.evaluate(ctx)).strip();
            if (name.isEmpty() || "<none>".equals(name)) return;
            ServerLevel[] lvlOut = new ServerLevel[]{levelOf(ctx)};
            if (!paste) {
                BlockPos p1 = resolveCornerPos(ctx, place1, x1, y1, z1, lvlOut);
                BlockPos p2 = resolveCornerPos(ctx, place2, x2, y2, z2, lvlOut);
                ServerLevel level = resolveExplicitWorld(ctx, worldExpr, lvlOut[0]);
                BlockPos origin = null;
                if (atTarget != null) {
                    ScriptLocation namedOrig = Places.fromNamed(atTarget, ctx);
                    if (namedOrig != null) {
                        origin = BlockPos.containing(namedOrig.x(), namedOrig.y(), namedOrig.z());
                    } else {
                        ServerPlayer sp = atTarget.first(ctx);
                        if (sp != null) origin = sp.blockPosition();
                    }
                } else if (originPlace != null || (ox != null && oy != null && oz != null)) {
                    origin = resolveCornerPos(ctx, originPlace, ox, oy, oz, new ServerLevel[]{level});
                }
                com.scriptcraft.world.SchematicWorldEngine.saveSchematic(level, name, p1, p2, origin);
            } else {
                BlockPos targetPos;
                if (atTarget != null) {
                    ScriptLocation namedLoc = Places.fromNamed(atTarget, ctx);
                    if (namedLoc != null) {
                        lvlOut[0] = Places.level(ctx.server(), namedLoc);
                        targetPos = BlockPos.containing(namedLoc.x(), namedLoc.y(), namedLoc.z());
                    } else {
                        ServerPlayer sp = atTarget.first(ctx);
                        if (sp == null) return;
                        lvlOut[0] = sp.serverLevel();
                        targetPos = sp.blockPosition();
                    }
                } else {
                    targetPos = resolveCornerPos(ctx, place1, x1, y1, z1, lvlOut);
                }
                ServerLevel level = resolveExplicitWorld(ctx, worldExpr, lvlOut[0]);
                int rot = rotateExpr == null ? 0 : (int) Math.round(number(rotateExpr, ctx));
                com.scriptcraft.world.SchematicWorldEngine.pasteSchematic(level, name, targetPos, rot, mirrorMode, ignoreAir);
            }
        }
    }

    private static BlockPos resolveCornerPos(ExecutionContext ctx, @Nullable Expression place,
                                             @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                             ServerLevel[] lvlOut) {
        if (x != null && y != null && z != null) {
            return BlockPos.containing(number(x, ctx), number(y, ctx), number(z, ctx));
        }
        if (place != null) {
            ScriptLocation sl = Places.require(place, ctx);
            lvlOut[0] = Places.level(ctx.server(), sl);
            return BlockPos.containing(sl.x(), sl.y(), sl.z());
        }
        return ctx.requirePlayer().blockPosition();
    }

    private static ServerLevel resolveExplicitWorld(ExecutionContext ctx, @Nullable Expression worldExpr, ServerLevel fallback) {
        if (worldExpr == null) return fallback;
        String raw = Expression.toText(worldExpr.evaluate(ctx)).strip();
        if (raw.isEmpty() || "<none>".equals(raw)) return fallback;
        for (ServerLevel sl : ctx.server().getAllLevels()) {
            if (sl.dimension().location().toString().equalsIgnoreCase(raw)
                    || sl.dimension().location().getPath().equalsIgnoreCase(raw)) {
                return sl;
            }
        }
        ResourceLocation norm = com.scriptcraft.world.DynamicWorldManager.normalizeWorldId(raw);
        ServerLevel custom = ctx.server().getLevel(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, norm));
        return custom != null ? custom : fallback;
    }

    /** Динамические измерения: create world / unload world / delete world */
    public record DynamicWorldAction(String op, Expression nameExpr, String worldType, @Nullable Expression seedExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            String name = Expression.toText(nameExpr.evaluate(ctx)).strip();
            if (name.isEmpty() || "<none>".equals(name)) return;
            switch (op) {
                case "create" -> {
                    Long seed = seedExpr == null ? null : Math.round(number(seedExpr, ctx));
                    com.scriptcraft.world.DynamicWorldManager.createOrGet(ctx.server(), name, worldType, seed, true);
                }
                case "unload" -> com.scriptcraft.world.DynamicWorldManager.unloadWorld(ctx.server(), name, false);
                case "delete" -> com.scriptcraft.world.DynamicWorldManager.unloadWorld(ctx.server(), name, true);
            }
        }
    }

    /** Постоянные данные и инвентари блоков: set/delete block data, open block inventory, set slot of block, clear block inventory */
    public record BlockStorageAction(
            String op,
            SetBlock.Mode blockMode,
            @Nullable Expression bx, @Nullable Expression by, @Nullable Expression bz,
            @Nullable Expression bPlace,
            @Nullable Expression keyOrSlotExpr,
            @Nullable Expression valOrItemExpr,
            @Nullable Expression countOrRowsExpr,
            @Nullable Expression titleExpr,
            @Nullable Target viewerTarget
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            BlockPos[] posHolder = new BlockPos[1];
            ServerLevel level = resolveTargetBlockAndPos(ctx, blockMode, bx, by, bz, bPlace, posHolder);
            if (level == null || posHolder[0] == null) return;
            BlockPos pos = posHolder[0];

            switch (op) {
                case "set_data" -> {
                    if (keyOrSlotExpr == null || valOrItemExpr == null) return;
                    String key = Expression.toText(keyOrSlotExpr.evaluate(ctx));
                    Object val = valOrItemExpr.evaluate(ctx);
                    com.scriptcraft.world.BlockStorageManager.setData(level, pos, key, val);
                }
                case "delete_data" -> {
                    String key = keyOrSlotExpr == null ? "*" : Expression.toText(keyOrSlotExpr.evaluate(ctx));
                    com.scriptcraft.world.BlockStorageManager.deleteData(level, pos, key);
                }
                case "open_inv" -> {
                    int rows = countOrRowsExpr == null ? 3 : (int) Math.round(number(countOrRowsExpr, ctx));
                    String title = titleExpr == null ? null : ctx.format(Expression.toText(titleExpr.evaluate(ctx)));
                    Target tgt = viewerTarget != null ? viewerTarget : new Target.Self();
                    for (ServerPlayer sp : tgt.resolve(ctx)) {
                        com.scriptcraft.world.BlockStorageManager.openInventory(sp, level, pos, rows, title);
                    }
                }
                case "set_slot" -> {
                    if (keyOrSlotExpr == null) return;
                    int slot = (int) Math.round(number(keyOrSlotExpr, ctx));
                    if (valOrItemExpr == null) {
                        com.scriptcraft.world.BlockStorageManager.setSlot(level, pos, slot, ItemStack.EMPTY);
                        return;
                    }
                    String itemRaw = Expression.toText(valOrItemExpr.evaluate(ctx)).strip();
                    if (itemRaw.isEmpty() || "air".equalsIgnoreCase(itemRaw) || "minecraft:air".equalsIgnoreCase(itemRaw)) {
                        com.scriptcraft.world.BlockStorageManager.setSlot(level, pos, slot, ItemStack.EMPTY);
                        return;
                    }
                    net.minecraft.world.item.Item resolvedItem = ItemResolver.resolve(itemRaw).orElse(null);
                    if (resolvedItem == null) return;
                    int count = countOrRowsExpr == null ? 1 : Math.max(1, Math.min(64, (int) Math.round(number(countOrRowsExpr, ctx))));
                    com.scriptcraft.world.BlockStorageManager.setSlot(level, pos, slot, new ItemStack(resolvedItem, count));
                }
                case "clear_inv" -> com.scriptcraft.world.BlockStorageManager.clearInventory(level, pos);
            }
        }
    }

    /**
     * Универсальная замена или ломание блоков в радиусе вокруг любого центра (игрок, сущность, блок события, targeted block, локация):
     * {@code set block[s] in radius <R> of <center> to <block> [replacing <filter>] [sphere|cube|hollow]}
     * {@code break block[s] in radius <R> of <center> [replacing|matching <filter>] [naturally|with drops] [sphere|cube]}
     */
    public record SetBlocksInRadius(
            boolean breakMode,
            boolean dropItems,
            Expression radiusExpr,
            @Nullable Target centerPlayer,
            @Nullable EntityTarget centerEntity,
            @Nullable Expression centerLoc,
            @Nullable Expression blockExpr,
            @Nullable Expression filterExpr,
            String shape
    ) implements Action {
        private static final int MAX_RADIUS = 32;

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            double rVal = Math.max(0.0D, Math.min(MAX_RADIUS, number(radiusExpr, ctx)));
            int rad = (int) Math.ceil(rVal);
            double r2 = rVal * rVal;

            ServerLevel level = null;
            double cx = 0, cy = 0, cz = 0;
            if (centerLoc != null) {
                ScriptLocation loc = Places.tryResolveLocation(centerLoc, ctx);
                if (loc == null) return;
                level = Places.level(ctx.server(), loc);
                cx = loc.x(); cy = loc.y(); cz = loc.z();
            } else if (centerEntity != null) {
                Entity e = centerEntity.first(ctx);
                if (e == null || !(e.level() instanceof ServerLevel sl)) return;
                level = sl;
                cx = e.getX(); cy = e.getY(); cz = e.getZ();
            } else if (centerPlayer != null) {
                ScriptLocation namedLoc = Places.fromNamed(centerPlayer, ctx);
                if (namedLoc != null) {
                    level = Places.level(ctx.server(), namedLoc);
                    cx = namedLoc.x(); cy = namedLoc.y(); cz = namedLoc.z();
                } else {
                    ServerPlayer sp = centerPlayer.first(ctx);
                    if (sp == null) return;
                    level = sp.serverLevel();
                    cx = sp.getX(); cy = sp.getY(); cz = sp.getZ();
                }
            }
            if (level == null) return;

            BlockState targetState = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            if (!breakMode) {
                if (blockExpr == null) return;
                String rawBlock = Expression.toText(blockExpr.evaluate(ctx)).strip();
                Block blk = resolveBlock(rawBlock);
                if (blk == null) return;
                targetState = blk.defaultBlockState();
            }

            String filterRaw = filterExpr == null ? "" : Expression.toText(filterExpr.evaluate(ctx)).strip().toLowerCase(java.util.Locale.ROOT);
            Block filterBlock = filterRaw.isEmpty() || filterRaw.startsWith("#") ? null : resolveBlock(filterRaw);
            String filterTag = filterRaw.startsWith("#") ? filterRaw.substring(1) : "";

            int minX = (int) Math.floor(cx - rVal);
            int maxX = (int) Math.floor(cx + rVal);
            int minY = (int) Math.floor(cy - rVal);
            int maxY = (int) Math.floor(cy + rVal);
            int minZ = (int) Math.floor(cz - rVal);
            int maxZ = (int) Math.floor(cz + rVal);
            boolean isCube = "cube".equals(shape);
            boolean isHollow = "hollow".equals(shape);
            double innerR2 = Math.max(0.0D, (rVal - 1.0D) * (rVal - 1.0D));

            BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
            for (int bx = minX; bx <= maxX; bx++) {
                for (int by = minY; by <= maxY; by++) {
                    for (int bz = minZ; bz <= maxZ; bz++) {
                        double d2 = Actions.LoopBlocksInRadius.distSqToBlockBox(cx, cy, cz, bx, by, bz);
                        if (!isCube && d2 > r2 + 1e-9D) continue;
                        if (isHollow) {
                            if (isCube) {
                                if (bx > minX && bx < maxX && by > minY && by < maxY && bz > minZ && bz < maxZ) continue;
                            } else if (rVal > 1.0D && Actions.LoopBlocksInRadius.maxDistSqToBlockBox(cx, cy, cz, bx, by, bz) < innerR2) {
                                continue;
                            }
                        }
                        mpos.set(bx, by, bz);
                        if (!level.isInWorldBounds(mpos)) continue;
                        BlockState cur = level.getBlockState(mpos);
                        if (breakMode && filterRaw.isEmpty() && (cur.isAir() || cur.is(net.minecraft.world.level.block.Blocks.BEDROCK))) {
                            continue;
                        }
                        if (!filterRaw.isEmpty()) {
                            if (filterBlock != null && !cur.is(filterBlock)) continue;
                            if (!filterTag.isEmpty()) {
                                ResourceLocation tl = ResourceLocation.tryParse((filterTag.contains(":") ? filterTag : "minecraft:" + filterTag).toLowerCase(java.util.Locale.ROOT));
                                if (tl == null || !cur.is(net.minecraft.tags.BlockTags.create(tl))) continue;
                            }
                        }
                        if (breakMode && dropItems) {
                            level.destroyBlock(mpos.immutable(), true, ctx.player());
                        } else {
                            level.setBlock(mpos.immutable(), targetState, 3);
                        }
                    }
                }
            }
        }
    }

    /** open vanilla pause|options|controls|video|sound|chat|inventory|advancements|disconnect [for <цель>]. */
    public record OpenVanillaMenu(Target target, Expression menuExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String menu = Expression.toText(menuExpr.evaluate(ctx)).strip();
            if (menu.isEmpty() || "<none>".equals(menu)) return;
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, new com.scriptcraft.network.OpenVanillaMenuPacket(menu));
            }
        }
    }
}
