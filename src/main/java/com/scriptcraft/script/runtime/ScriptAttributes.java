package com.scriptcraft.script.runtime;

import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.AttributeDefinition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;

/** One compound per changed attribute. Reads do not allocate persistent data for untouched mobs. */
public final class ScriptAttributes {
    private ScriptAttributes() {}

    private static boolean applies(AttributeDefinition def, Entity entity) {
        if (!(entity instanceof LivingEntity) || entity.level().isClientSide) return false;
        return switch (def.target()) {
            case "players" -> entity instanceof Player;
            case "mobs" -> entity instanceof Mob;
            default -> true;
        };
    }

    private static double read(AttributeDefinition def, Entity entity) {
        String key = "scriptcraft:attr/" + def.id();
        CompoundTag data = entity.getPersistentData();
        if (!data.contains(key)) return def.initial();
        CompoundTag state = data.getCompound(key);
        return def.current(state.getDouble("value"), entity.level().getGameTime() - state.getLong("tick"));
    }

    private static void write(AttributeDefinition def, Entity entity, double value) {
        if (!Double.isFinite(value)) return;
        CompoundTag state = new CompoundTag();
        state.putDouble("value", def.clamp(value));
        state.putLong("tick", entity.level().getGameTime());
        entity.getPersistentData().put("scriptcraft:attr/" + def.id(), state);
    }

    public static float absorb(LivingEntity entity, float damage) {
        if (!(damage > 0) || !Float.isFinite(damage)) return damage;
        double left = damage;
        for (var def : ScriptLoader.getProgram().attributes().values()) {
            if (!def.type().equals("shield") || !applies(def, entity)) continue;
            double available = read(def, entity);
            double spent = def.absorbed(available, left);
            // A hit on an empty shield also restarts its recovery delay.
            if (spent > 0 || (def.regen() > 0 && def.delay() > 0)) write(def, entity, available - spent);
            left -= spent;
            if (left <= 0) return 0;
        }
        return (float) left;
    }

    private static AttributeDefinition require(String id) {
        var def = ScriptLoader.getProgram().attributes().get(id);
        if (def == null) throw new ScriptRuntimeException("Неизвестный атрибут: " + id);
        return def;
    }

    public record Read(String id, EntityTarget target, boolean maximum) implements Expression {
        public Object evaluate(ExecutionContext ctx) {
            var def = require(id);
            Entity entity = target.first(ctx);
            if (!applies(def, entity)) return 0.0;
            return maximum ? def.max() : read(def, entity);
        }
    }

    public record Change(String id, EntityTarget target, String operation, Expression amount) implements Action {
        public void execute(ExecutionContext ctx) {
            var def = require(id);
            double n = amount == null ? def.initial() : Effects.number(amount, ctx);
            for (Entity entity : target.resolve(ctx)) {
                if (!applies(def, entity)) continue;
                write(def, entity, operation.equals("add") ? read(def, entity) + n : n);
            }
        }
    }
}
