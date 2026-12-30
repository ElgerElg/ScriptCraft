package com.scriptcraft.script.runtime;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.scriptcraft.lang.Messages;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Цель-сущность (игроки, targeted entity, entities in radius, селектор @e).
 * Используется в эффектах, которые умеют работать не только с игроками (например, push).
 */
public sealed interface EntityTarget permits EntityTarget.Players, EntityTarget.TargetedEntity,
        EntityTarget.InRadius, EntityTarget.Selector, EntityTarget.LastSpawned,
        EntityTarget.ContextEntity, EntityTarget.NpcById,
        EntityTarget.RaycastHit, EntityTarget.VehicleOf, EntityTarget.LoopEntity, EntityTarget.AllInWorld {

    List<Entity> select(ExecutionContext ctx);

    default List<Entity> resolve(ExecutionContext ctx) {
        List<Entity> list = select(ctx);
        ctx.noteTargets(list.size());
        return list;
    }

    @Nullable
    default Entity first(ExecutionContext ctx) {
        List<Entity> list = select(ctx);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Любая цель-игрок (player, targeted player, all players, {var}, ...), либо UUID сущности в {var}. */
    record Players(Target target) implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            List<ServerPlayer> players = target.select(ctx);
            if (!players.isEmpty()) {
                return new ArrayList<>(players);
            }
            if (target instanceof Target.Named named) {
                String raw = Expression.toText(named.name().evaluate(ctx)).strip();
                if (raw.length() == 36 && raw.indexOf('-') == 8) {
                    try {
                        java.util.UUID uuid = java.util.UUID.fromString(raw);
                        Entity found = LeashManager.findEntity(ctx.server(), uuid, null);
                        if (found != null) {
                            return List.of(found);
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            return List.of();
        }
    }

    /** last spawned entity — последняя созданная через spawn entity сущность. */
    record LastSpawned() implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            Entity e = Effects.resolveLastSpawned(ctx);
            return e != null && e.isAlive() ? List.of(e) : List.of();
        }
    }

    /** victim / attacker / shooter / clicked_entity / target / event_entity из текущего события (игрок или моб). */
    record ContextEntity(String role) implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            if (ctx.server() == null) {
                return List.of();
            }
            boolean isLookRole = "target".equals(role) || "event_entity".equals(role);
            String[] uuidKeys = isLookRole
                    ? new String[]{role + "_uuid", "target_uuid", "event_entity_uuid", "entity_uuid"}
                    : new String[]{role + "_uuid"};
            for (String uk : uuidKeys) {
                String uuidStr = ctx.placeholder(uk);
                if (!uuidStr.isEmpty() && !"<none>".equals(uuidStr)) {
                    try {
                        java.util.UUID uuid = java.util.UUID.fromString(uuidStr);
                        Entity found = LeashManager.findEntity(ctx.server(), uuid, null);
                        if (found != null) {
                            return List.of(found);
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            String[] nameKeys = isLookRole
                    ? new String[]{role, "target", "target_name", "event_entity"}
                    : new String[]{role};
            for (String nk : nameKeys) {
                String name = ctx.placeholder(nk);
                if (!name.isEmpty() && !name.equals("<none>")) {
                    ServerPlayer p = ctx.server().getPlayerList().getPlayerByName(name);
                    if (p != null) {
                        return List.of(p);
                    }
                }
            }
            if (isLookRole && ctx.player() != null) {
                var cur = com.scriptcraft.hud.LookManager.currentOf(ctx.player());
                if (cur != null && cur.entityUuid != null) {
                    Entity found = LeashManager.findEntity(ctx.server(), cur.entityUuid, null);
                    if (found != null) {
                        return List.of(found);
                    }
                }
                Look.Sight sight = Look.sight(ctx.player());
                if (sight.entity() != null) {
                    return List.of(sight.entity());
                }
            }
            return List.of();
        }
    }

    /** npc "<id>" — фейковый NPC по его id. */
    record NpcById(Expression idExpr) implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            if (ctx.server() == null) {
                return List.of();
            }
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            if (id.isEmpty() || id.equals("<none>")) {
                return List.of();
            }
            var npc = NpcManager.find(ctx.server(), id);
            return npc != null ? List.of(npc) : List.of();
        }
    }

    /** targeted entity [of <цель>] — сущность, на которую смотрит игрок (включая мобов и игроков). */
    record TargetedEntity(Target source) implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            Set<Entity> result = new LinkedHashSet<>();
            for (ServerPlayer viewer : source.select(ctx)) {
                Look.Sight sight = Look.sight(viewer);
                if (sight.entity() != null) {
                    result.add(sight.entity());
                }
            }
            return new ArrayList<>(result);
        }
    }

    /** all entities|mobs|living entities|items [in [world] <мир>] — все сущности в указанном мире или во всех мирах. */
    record AllInWorld(@Nullable Expression worldExpr, String entityFilter) implements EntityTarget {
        private boolean matches(Entity ent) {
            if (ent == null || !ent.isAlive() || ent.isSpectator()) return false;
            return switch (entityFilter) {
                case "mobs" -> ent instanceof net.minecraft.world.entity.Mob;
                case "living" -> ent instanceof net.minecraft.world.entity.LivingEntity;
                case "items" -> ent instanceof net.minecraft.world.entity.item.ItemEntity;
                default -> true;
            };
        }

        @Override
        public List<Entity> select(ExecutionContext ctx) {
            if (ctx.server() == null) return List.of();
            String filterWorld = worldExpr == null ? "" : Expression.toText(worldExpr.evaluate(ctx)).strip();
            List<Entity> out = new ArrayList<>();
            for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                if (!filterWorld.isEmpty() && !"<none>".equals(filterWorld)) {
                    var rl = lvl.dimension().location();
                    if (!rl.toString().equalsIgnoreCase(filterWorld) && !rl.getPath().equalsIgnoreCase(filterWorld)) {
                        continue;
                    }
                }
                for (Entity e : lvl.getAllEntities()) {
                    if (matches(e)) {
                        out.add(e);
                    }
                }
            }
            return out;
        }
    }

    /** loop-entity — текущая сущность внутри цикла "loop entities/mobs ...:". */
    record LoopEntity() implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            Entity e = ctx.loopEntity();
            return e != null && e.isAlive() ? List.of(e) : List.of();
        }
    }

    /** [other] entities|mobs|living entities|items in radius N of <любой центр> — сущности в том же мире не дальше N блоков. */
    record InRadius(Expression radius, @Nullable Target center, @Nullable EntityTarget centerEntity,
                    @Nullable Expression centerLoc, boolean excludeCenter, String entityFilter) implements EntityTarget {
        public InRadius(Expression radius, Target center, boolean excludeCenter) {
            this(radius, center, null, null, excludeCenter, "");
        }

        private boolean matchesFilter(Entity ent) {
            if (ent.isSpectator()) return false;
            return switch (entityFilter) {
                case "mobs" -> ent instanceof net.minecraft.world.entity.Mob;
                case "living" -> ent instanceof net.minecraft.world.entity.LivingEntity;
                case "items" -> ent instanceof net.minecraft.world.entity.item.ItemEntity;
                default -> true;
            };
        }

        @Override
        public List<Entity> select(ExecutionContext ctx) {
            Object raw = radius.evaluate(ctx);
            Double r = Expression.toNumber(raw);
            if (r == null) {
                throw new ScriptRuntimeException(Messages.get("effect.not_number", Expression.toText(raw)));
            }
            double dist = Math.max(0.0D, r);
            double r2 = dist * dist;
            Set<Entity> result = new LinkedHashSet<>();

            if (centerLoc != null) {
                ScriptLocation loc = Places.tryResolveLocation(centerLoc, ctx);
                if (loc != null) {
                    var lvl = Places.level(ctx.server(), loc);
                    AABB box = new AABB(loc.x() - dist, loc.y() - dist, loc.z() - dist,
                            loc.x() + dist, loc.y() + dist, loc.z() + dist);
                    for (Entity e : lvl.getEntities((Entity) null, box,
                            ent -> matchesFilter(ent) && ent.distanceToSqr(loc.x(), loc.y(), loc.z()) <= r2)) {
                        result.add(e);
                    }
                }
                return new ArrayList<>(result);
            }
            if (centerEntity != null) {
                List<Entity> centers = centerEntity.select(ctx);
                for (Entity c : centers) {
                    AABB box = c.getBoundingBox().inflate(dist);
                    for (Entity e : c.level().getEntities(excludeCenter ? c : null, box,
                            ent -> matchesFilter(ent) && ent.distanceToSqr(c) <= r2)) {
                        result.add(e);
                    }
                }
                if (excludeCenter) {
                    centers.forEach(result::remove);
                }
                return new ArrayList<>(result);
            }
            if (center != null) {
                ScriptLocation namedLoc = Places.fromNamed(center, ctx);
                if (namedLoc != null) {
                    var lvl = Places.level(ctx.server(), namedLoc);
                    AABB box = new AABB(namedLoc.x() - dist, namedLoc.y() - dist, namedLoc.z() - dist,
                            namedLoc.x() + dist, namedLoc.y() + dist, namedLoc.z() + dist);
                    for (Entity e : lvl.getEntities((Entity) null, box,
                            ent -> matchesFilter(ent) && ent.distanceToSqr(namedLoc.x(), namedLoc.y(), namedLoc.z()) <= r2)) {
                        result.add(e);
                    }
                    return new ArrayList<>(result);
                }
                List<ServerPlayer> centers = center.select(ctx);
                for (ServerPlayer c : centers) {
                    AABB box = c.getBoundingBox().inflate(dist);
                    for (Entity e : c.level().getEntities(excludeCenter ? c : null, box,
                            ent -> matchesFilter(ent) && ent.distanceToSqr(c) <= r2)) {
                        result.add(e);
                    }
                }
                if (excludeCenter) {
                    centers.forEach(result::remove);
                }
            }
            return new ArrayList<>(result);
        }
    }

    /** Ванильный селектор сущностей: @e, @e[type=zombie,distance=..10]. */
    final class Selector implements EntityTarget {
        private final String raw;
        @Nullable
        private EntitySelector parsed;

        public Selector(String raw) {
            this.raw = raw;
        }

        @Override
        public List<Entity> select(ExecutionContext ctx) {
            try {
                if (parsed == null) {
                    StringReader reader = new StringReader(raw);
                    EntitySelector s = new EntitySelectorParser(reader, true).parse();
                    if (reader.canRead()) {
                        throw new ScriptRuntimeException(Messages.get("target.bad_selector", raw, "trailing: " + reader.getRemaining()));
                    }
                    parsed = s;
                }
                ServerPlayer player = ctx.player();
                CommandSourceStack source = player != null
                        ? player.createCommandSourceStack()
                        : ctx.server().createCommandSourceStack();
                return new ArrayList<>(parsed.findEntities(source.withPermission(2).withSuppressedOutput()));
            } catch (CommandSyntaxException e) {
                throw new ScriptRuntimeException(Messages.get("target.bad_selector", raw, e.getMessage()));
            }
        }
    }

    /** Сущность, в которую попал последний 3D raycast (raycast hit entity). */
    record RaycastHit() implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            String uuidStr = ctx.placeholder("ray_entity_uuid");
            if (uuidStr == null || uuidStr.isEmpty() || "<none>".equals(uuidStr)) {
                return List.of();
            }
            try {
                java.util.UUID id = java.util.UUID.fromString(uuidStr);
                Entity e = EntityScaleManager.findEntityByUuid(ctx.server(), id);
                return e != null && e.isAlive() ? List.of(e) : List.of();
            } catch (IllegalArgumentException ignored) {
                return List.of();
            }
        }
    }

    /** Транспорт или сущность, на которой сидит игрок (vehicle of player). */
    record VehicleOf(Target target) implements EntityTarget {
        @Override
        public List<Entity> select(ExecutionContext ctx) {
            List<Entity> out = new ArrayList<>();
            for (ServerPlayer sp : target.select(ctx)) {
                Entity veh = sp.getVehicle();
                if (veh != null && veh.isAlive()) {
                    out.add(veh);
                }
            }
            return out;
        }
    }
}
