package com.scriptcraft.script.runtime;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.hud.HudManager;
import com.scriptcraft.registry.ScriptRegistries;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.AttributeDefinition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Персональные атрибуты сущностей/игроков (define attribute), синхронизированные с реестром
 * {@link ForgeRegistries#ATTRIBUTES} и {@link AttributeInstance}.
 *
 * Глобальные min/max/default из define attribute служат значениями по умолчанию; у каждой сущности
 * могут быть свои персональные value, min и max в PersistentData ({@code scriptcraft:attr/<id>}).
 */
public final class ScriptAttributes {
    public static final String NBT_PREFIX = "scriptcraft:attr/";

    public enum Field {
        VALUE, MAX, MIN, ALL
    }

    private static final Map<UUID, Map<String, Double>> LAST_OBSERVED_VALUE = new HashMap<>();

    private ScriptAttributes() {}

    /** Преобразует ID из define attribute в ResourceLocation-строку для реестра Forge (armor -> scriptcraft:armor). */
    public static String registryId(@Nullable String id) {
        if (id == null) return "";
        String clean = id.strip().toLowerCase(Locale.ROOT);
        if (clean.isEmpty()) return "";
        if (clean.indexOf(':') >= 0) return clean;
        return ScriptCraft.MODID + ":" + clean;
    }

    /** Находит AttributeDefinition по короткому ("armor") или полному ("scriptcraft:armor") ID. */
    @Nullable
    public static AttributeDefinition resolveDefinition(@Nullable String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        String clean = rawId.strip().toLowerCase(Locale.ROOT);
        Map<String, AttributeDefinition> attrs = ScriptLoader.getProgram().attributes();
        AttributeDefinition exact = attrs.get(clean);
        if (exact != null) return exact;
        String scPrefix = ScriptCraft.MODID + ":";
        if (clean.startsWith(scPrefix)) {
            AttributeDefinition bare = attrs.get(clean.substring(scPrefix.length()));
            if (bare != null) return bare;
        } else {
            AttributeDefinition prefixed = attrs.get(scPrefix + clean);
            if (prefixed != null) return prefixed;
        }
        return null;
    }

    private static boolean applies(AttributeDefinition def, @Nullable Entity entity) {
        if (!(entity instanceof LivingEntity) || entity.level().isClientSide) return false;
        return switch (def.target()) {
            case "players" -> entity instanceof Player;
            case "mobs" -> entity instanceof Mob;
            default -> true;
        };
    }

    @Nullable
    private static Attribute resolveMinecraftAttribute(AttributeDefinition def) {
        String regId = registryId(def.id());
        Attribute real = ScriptRegistries.realAttribute(regId);
        if (real != null) return real;
        ResourceLocation rl = ResourceLocation.tryParse(regId);
        if (rl != null && ForgeRegistries.ATTRIBUTES.containsKey(rl)) {
            return ForgeRegistries.ATTRIBUTES.getValue(rl);
        }
        return null;
    }

    @Nullable
    private static AttributeInstance attributeInstance(AttributeDefinition def, Entity entity) {
        if (!(entity instanceof LivingEntity living)) return null;
        Attribute attr = resolveMinecraftAttribute(def);
        if (attr == null) return null;
        return living.getAttribute(attr);
    }

    private static String nbtKey(AttributeDefinition def) {
        return NBT_PREFIX + def.id();
    }

    // ------------------------------------------------------------------ чистые операции над NBT (тестируемые без мира)

    public static double readMinFromTag(AttributeDefinition def, CompoundTag persistentData) {
        String key = nbtKey(def);
        if (persistentData.contains(key)) {
            CompoundTag state = persistentData.getCompound(key);
            if (state.contains("min")) {
                double m = state.getDouble("min");
                if (Double.isFinite(m)) return m;
            }
        }
        return def.min();
    }

    public static double readMaxFromTag(AttributeDefinition def, CompoundTag persistentData) {
        String key = nbtKey(def);
        if (persistentData.contains(key)) {
            CompoundTag state = persistentData.getCompound(key);
            if (state.contains("max")) {
                double m = state.getDouble("max");
                if (Double.isFinite(m)) return m;
            }
        }
        return def.max();
    }

    public static double readValueFromTag(AttributeDefinition def, CompoundTag persistentData, long gameTime) {
        double effMin = readMinFromTag(def, persistentData);
        double effMax = readMaxFromTag(def, persistentData);
        if (effMin > effMax) effMax = effMin;
        String key = nbtKey(def);
        if (!persistentData.contains(key)) {
            return def.clamp(def.initial(), effMin, effMax);
        }
        CompoundTag state = persistentData.getCompound(key);
        if (!state.contains("value")) {
            return def.clamp(def.initial(), effMin, effMax);
        }
        long elapsed = Math.max(0L, gameTime - state.getLong("tick"));
        return def.current(state.getDouble("value"), elapsed, effMin, effMax);
    }

    public static double writeValueToTag(AttributeDefinition def, CompoundTag persistentData, long gameTime, double value) {
        double effMin = readMinFromTag(def, persistentData);
        double effMax = readMaxFromTag(def, persistentData);
        if (effMin > effMax) effMax = effMin;
        double clamped = def.clamp(value, effMin, effMax);
        String key = nbtKey(def);
        CompoundTag state = persistentData.contains(key) ? persistentData.getCompound(key).copy() : new CompoundTag();
        state.putDouble("value", clamped);
        state.putLong("tick", gameTime);
        state.putDouble("syncedBase", clamped);
        persistentData.put(key, state);
        return clamped;
    }

    public static double writeMaxToTag(AttributeDefinition def, CompoundTag persistentData, long gameTime, double newMax) {
        double currentVal = readValueFromTag(def, persistentData, gameTime);
        double effMin = readMinFromTag(def, persistentData);
        String key = nbtKey(def);
        CompoundTag state = persistentData.contains(key) ? persistentData.getCompound(key).copy() : new CompoundTag();
        state.putDouble("max", newMax);
        if (newMax < effMin) {
            effMin = newMax;
            state.putDouble("min", effMin);
        }
        double clamped = def.clamp(currentVal, effMin, newMax);
        state.putDouble("value", clamped);
        state.putLong("tick", gameTime);
        state.putDouble("syncedBase", clamped);
        persistentData.put(key, state);
        return clamped;
    }

    public static double writeMinToTag(AttributeDefinition def, CompoundTag persistentData, long gameTime, double newMin) {
        double currentVal = readValueFromTag(def, persistentData, gameTime);
        double effMax = readMaxFromTag(def, persistentData);
        String key = nbtKey(def);
        CompoundTag state = persistentData.contains(key) ? persistentData.getCompound(key).copy() : new CompoundTag();
        state.putDouble("min", newMin);
        if (newMin > effMax) {
            effMax = newMin;
            state.putDouble("max", effMax);
        }
        double clamped = def.clamp(currentVal, newMin, effMax);
        state.putDouble("value", clamped);
        state.putLong("tick", gameTime);
        state.putDouble("syncedBase", clamped);
        persistentData.put(key, state);
        return clamped;
    }

    public static double resetTag(AttributeDefinition def, CompoundTag persistentData, long gameTime, Field field) {
        String key = nbtKey(def);
        if (field == Field.ALL) {
            persistentData.remove(key);
            return def.initial();
        }
        if (field == Field.MAX) {
            double currentVal = readValueFromTag(def, persistentData, gameTime);
            CompoundTag state = persistentData.contains(key) ? persistentData.getCompound(key).copy() : new CompoundTag();
            state.remove("max");
            double effMin = state.contains("min") ? state.getDouble("min") : def.min();
            double effMax = def.max();
            if (effMin > effMax) {
                effMin = effMax;
                state.putDouble("min", effMin);
            }
            double clamped = def.clamp(currentVal, effMin, effMax);
            state.putDouble("value", clamped);
            state.putLong("tick", gameTime);
            state.putDouble("syncedBase", clamped);
            persistentData.put(key, state);
            return clamped;
        }
        if (field == Field.MIN) {
            double currentVal = readValueFromTag(def, persistentData, gameTime);
            CompoundTag state = persistentData.contains(key) ? persistentData.getCompound(key).copy() : new CompoundTag();
            state.remove("min");
            double effMin = def.min();
            double effMax = state.contains("max") ? state.getDouble("max") : def.max();
            if (effMax < effMin) {
                effMax = effMin;
                state.putDouble("max", effMax);
            }
            double clamped = def.clamp(currentVal, effMin, effMax);
            state.putDouble("value", clamped);
            state.putLong("tick", gameTime);
            state.putDouble("syncedBase", clamped);
            persistentData.put(key, state);
            return clamped;
        }
        // Field.VALUE: сбрасываем текущее значение с сохранением персональных min/max.
        double effMin = readMinFromTag(def, persistentData);
        double effMax = readMaxFromTag(def, persistentData);
        double target = Math.abs(def.initial() - def.max()) < 1e-9 ? effMax : def.initial();
        return writeValueToTag(def, persistentData, gameTime, target);
    }

    // ------------------------------------------------------------------ операции над сущностями + AttributeInstance

    public static double readMin(AttributeDefinition def, Entity entity) {
        return readMinFromTag(def, entity.getPersistentData());
    }

    public static double readMax(AttributeDefinition def, Entity entity) {
        return readMaxFromTag(def, entity.getPersistentData());
    }

    public static double read(AttributeDefinition def, Entity entity) {
        CompoundTag data = entity.getPersistentData();
        double effMin = readMinFromTag(def, data);
        double effMax = readMaxFromTag(def, data);
        if (effMin > effMax) effMax = effMin;

        long now = entity.level().getGameTime();
        String key = nbtKey(def);
        AttributeInstance inst = attributeInstance(def, entity);

        double baseVal;
        if (data.contains(key)) {
            CompoundTag state = data.getCompound(key);
            if (inst != null && state.contains("syncedBase")) {
                double synced = state.getDouble("syncedBase");
                double liveBase = inst.getBaseValue();
                if (Math.abs(liveBase - synced) > 1e-6) {
                    // Внешнее изменение через ванильный /attribute base set — принимаем его!
                    double adopted = def.clamp(liveBase, effMin, effMax);
                    state.putDouble("value", adopted);
                    state.putLong("tick", now);
                    state.putDouble("syncedBase", adopted);
                    if (Math.abs(adopted - liveBase) > 1e-6) {
                        inst.setBaseValue(adopted);
                    }
                    baseVal = adopted;
                } else {
                    baseVal = readValueFromTag(def, data, now);
                    if (Math.abs(baseVal - liveBase) > 1e-6) {
                        inst.setBaseValue(baseVal);
                        state.putDouble("syncedBase", baseVal);
                    }
                }
            } else {
                baseVal = readValueFromTag(def, data, now);
                if (inst != null && Math.abs(baseVal - inst.getBaseValue()) > 1e-6) {
                    inst.setBaseValue(baseVal);
                    state.putDouble("syncedBase", baseVal);
                }
            }
        } else {
            double defVal = def.clamp(def.initial(), effMin, effMax);
            if (inst != null && Math.abs(inst.getBaseValue() - def.initial()) > 1e-6) {
                // Игроку/мобу задали атрибут напрямую через ванильный /attribute до первого script set
                double adopted = def.clamp(inst.getBaseValue(), effMin, effMax);
                writeValueToTag(def, data, now, adopted);
                if (Math.abs(adopted - inst.getBaseValue()) > 1e-6) {
                    inst.setBaseValue(adopted);
                }
                baseVal = adopted;
            } else {
                baseVal = defVal;
            }
        }

        if (inst != null) {
            double modDelta = inst.getValue() - inst.getBaseValue();
            if (Math.abs(modDelta) > 1e-9) {
                return def.clamp(baseVal + modDelta, effMin, effMax);
            }
        }
        return baseVal;
    }

    private static void syncInstanceBase(AttributeDefinition def, Entity entity, double clampedBase) {
        AttributeInstance inst = attributeInstance(def, entity);
        if (inst != null && Math.abs(inst.getBaseValue() - clampedBase) > 1e-6) {
            inst.setBaseValue(clampedBase);
        }
    }

    private static void notifyHud(AttributeDefinition def, Entity entity) {
        if (entity instanceof ServerPlayer sp) {
            recordObserved(sp, def, read(def, sp));
            HudManager.onAttributeChange(sp.getUUID(), def.id());
            com.scriptcraft.screen.ScreenManager.onAttributeChange(sp.getUUID(), def.id());
        }
    }

    public static void write(AttributeDefinition def, Entity entity, double value) {
        if (!Double.isFinite(value)) return;
        double clamped = writeValueToTag(def, entity.getPersistentData(), entity.level().getGameTime(), value);
        syncInstanceBase(def, entity, clamped);
        notifyHud(def, entity);
    }

    public static void writeMax(AttributeDefinition def, Entity entity, double newMax) {
        if (!Double.isFinite(newMax)) return;
        double clamped = writeMaxToTag(def, entity.getPersistentData(), entity.level().getGameTime(), newMax);
        syncInstanceBase(def, entity, clamped);
        notifyHud(def, entity);
    }

    public static void writeMin(AttributeDefinition def, Entity entity, double newMin) {
        if (!Double.isFinite(newMin)) return;
        double clamped = writeMinToTag(def, entity.getPersistentData(), entity.level().getGameTime(), newMin);
        syncInstanceBase(def, entity, clamped);
        notifyHud(def, entity);
    }

    public static void reset(AttributeDefinition def, Entity entity, Field field) {
        double clamped = resetTag(def, entity.getPersistentData(), entity.level().getGameTime(), field);
        syncInstanceBase(def, entity, clamped);
        notifyHud(def, entity);
    }

    /** Синхронизирует все кастомные атрибуты сущности с её ванильным AttributeMap (вход, респавн, /sc reload). */
    public static void syncEntityAttributes(@Nullable LivingEntity entity) {
        if (entity == null || entity.level().isClientSide) return;
        Map<String, AttributeDefinition> defs = ScriptLoader.getProgram().attributes();
        if (defs.isEmpty()) return;
        for (AttributeDefinition def : defs.values()) {
            if (!applies(def, entity)) continue;
            AttributeInstance inst = attributeInstance(def, entity);
            if (inst == null) continue;
            double val = readValueFromTag(def, entity.getPersistentData(), entity.level().getGameTime());
            if (Math.abs(inst.getBaseValue() - val) > 1e-6) {
                inst.setBaseValue(val);
            }
            String key = nbtKey(def);
            if (entity.getPersistentData().contains(key)) {
                entity.getPersistentData().getCompound(key).putDouble("syncedBase", val);
            }
            if (entity instanceof ServerPlayer sp) {
                recordObserved(sp, def, read(def, sp));
            }
        }
    }

    /** Сохраняет персональные значения, min и max атрибутов игрока при смерти/респавне/смене измерения. */
    public static void copyOnClone(Player oldPlayer, Player newPlayer) {
        CompoundTag oldData = oldPlayer.getPersistentData();
        CompoundTag newData = newPlayer.getPersistentData();
        for (String key : oldData.getAllKeys()) {
            if (key.startsWith(NBT_PREFIX)) {
                newData.put(key, oldData.getCompound(key).copy());
            }
        }
        syncEntityAttributes(newPlayer);
    }

    /**
     * Тик сервера (вызывается ДО HudManager.flushDirty):
     * отслеживает регенерацию атрибутов, внешние команды /attribute и модификаторы предметов,
     * мгновенно уведомляя HUD в тот же тик!
     */
    public static void tickServer(@Nullable MinecraftServer server) {
        if (server == null) return;
        Map<String, AttributeDefinition> defs = ScriptLoader.getProgram().attributes();
        if (defs.isEmpty()) return;
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            for (AttributeDefinition def : defs.values()) {
                if (!applies(def, sp)) continue;
                double cur = read(def, sp);
                Map<String, Double> map = LAST_OBSERVED_VALUE.computeIfAbsent(sp.getUUID(), u -> new HashMap<>());
                Double prev = map.put(def.id(), cur);
                if (prev != null && Math.abs(cur - prev) > 1e-4) {
                    HudManager.onAttributeChange(sp.getUUID(), def.id());
                    com.scriptcraft.screen.ScreenManager.onAttributeChange(sp.getUUID(), def.id());
                }
            }
        }
    }

    private static void recordObserved(ServerPlayer sp, AttributeDefinition def, double value) {
        LAST_OBSERVED_VALUE.computeIfAbsent(sp.getUUID(), u -> new HashMap<>()).put(def.id(), value);
    }

    public static void onPlayerQuit(UUID uuid) {
        LAST_OBSERVED_VALUE.remove(uuid);
    }

    public static void onServerStopped() {
        LAST_OBSERVED_VALUE.clear();
    }

    private static AttributeDefinition require(String id) {
        var def = resolveDefinition(id);
        if (def == null) {
            throw new ScriptRuntimeException("Неизвестный атрибут: " + id);
        }
        return def;
    }

    public record Read(String id, EntityTarget target, boolean maximum) implements Expression {
        public Object evaluate(ExecutionContext ctx) {
            var def = require(id);
            Entity entity = target.first(ctx);
            if (!applies(def, entity)) return 0.0;
            return maximum ? readMax(def, entity) : read(def, entity);
        }
    }

    public record ReadMin(String id, EntityTarget target) implements Expression {
        public Object evaluate(ExecutionContext ctx) {
            var def = require(id);
            Entity entity = target.first(ctx);
            if (!applies(def, entity)) return 0.0;
            return readMin(def, entity);
        }
    }

    public record Change(String id, EntityTarget target, Field field, String operation,
                         @Nullable Expression amount) implements Action {
        public Change(String id, EntityTarget target, String operation, @Nullable Expression amount) {
            this(id, target, Field.VALUE, operation, amount);
        }

        public void execute(ExecutionContext ctx) {
            ctx.step();
            var def = require(id);
            double n = amount == null ? def.initial() : Effects.number(amount, ctx);
            if (operation.equals("sub")) n = -n;
            boolean delta = operation.equals("add") || operation.equals("sub");
            for (Entity entity : target.resolve(ctx)) {
                if (!applies(def, entity)) continue;
                if (operation.equals("reset")) {
                    reset(def, entity, field);
                    continue;
                }
                switch (field) {
                    case MAX -> writeMax(def, entity, delta ? readMax(def, entity) + n : n);
                    case MIN -> writeMin(def, entity, delta ? readMin(def, entity) + n : n);
                    case VALUE, ALL -> write(def, entity, delta ? read(def, entity) + n : n);
                }
            }
        }
    }
}
