package com.scriptcraft.script.runtime;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.lang.Messages;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Над кем выполняется эффект. Любая цель — это НАБОР игроков (может быть пустым):
 * действия выполняются для каждого игрока по очереди, пустой набор = ничего не делать (без ошибки).
 *
 * Синтаксис целей разбирает {@code TargetParser}; здесь только выполнение.
 */
public sealed interface Target permits Target.Self, Target.Named, Target.LoopPlayer, Target.All,
        Target.InWorld, Target.Targeted, Target.InRadius, Target.Selector, Target.Local, Target.VarList,
        Target.LookTarget {

    /** Сам выбор игроков (без учёта статистики). */
    List<ServerPlayer> select(ExecutionContext ctx);

    /**
     * Выбрать игроков и отметить в контексте, сколько нашлось
     * (эффект-команда в чате по этой статистике пишет "нет целей").
     */
    default List<ServerPlayer> resolve(ExecutionContext ctx) {
        List<ServerPlayer> players = select(ctx);
        ctx.noteTargets(players.size());
        return players;
    }

    /**
     * Как {@link #resolve}, но цель {@code player} без игрока в контексте (on load при перезагрузке)
     * означает всех, кто сейчас онлайн. Так HUD из {@code on load} обновляется без перезахода.
     */
    default List<ServerPlayer> resolveHud(ExecutionContext ctx) {
        if (this instanceof Self && ctx.player() == null) {
            List<ServerPlayer> players = new ArrayList<>(ctx.server().getPlayerList().getPlayers());
            ctx.noteTargets(players.size());
            return players;
        }
        return resolve(ctx);
    }

    /** Первый игрок набора или null (для "teleport X to <цель>"). */
    @Nullable
    default ServerPlayer first(ExecutionContext ctx) {
        List<ServerPlayer> players = select(ctx);
        return players.isEmpty() ? null : players.get(0);
    }

    /** player / %player% / @s-подобная запись — игрок из контекста (вызвал команду, зашёл, написал эффект-команду). */
    record Self() implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            return List.of(ctx.requirePlayer());
        }
    }

    /**
     * target / %target% / looked player / event-entity (когда это игрок) —
     * игрок-цель из событий {@code on look at / away}, Look-HUD или текущего прицела.
     */
    record LookTarget() implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            if (ctx.server() == null) return List.of();
            var pl = ctx.server().getPlayerList();
            for (String uKey : new String[]{"target_uuid", "event_entity_uuid", "entity_uuid"}) {
                String uStr = ctx.placeholder(uKey);
                if (!uStr.isEmpty() && !"<none>".equals(uStr)) {
                    try {
                        ServerPlayer sp = pl.getPlayer(java.util.UUID.fromString(uStr));
                        if (sp != null) return List.of(sp);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            for (String nKey : new String[]{"target", "target_name", "event_entity"}) {
                String name = ctx.placeholder(nKey);
                if (!name.isEmpty() && !"<none>".equals(name)) {
                    ServerPlayer sp = pl.getPlayerByName(name);
                    if (sp != null) return List.of(sp);
                }
            }
            if (ctx.player() != null) {
                var cur = com.scriptcraft.hud.LookManager.currentOf(ctx.player());
                if (cur != null && cur.entityUuid != null) {
                    ServerPlayer sp = pl.getPlayer(cur.entityUuid);
                    if (sp != null) return List.of(sp);
                }
                ServerPlayer looked = Targeted.lookedAt(ctx.player());
                if (looked != null) return List.of(looked);
            }
            return List.of();
        }
    }

    /**
     * Игрок по имени: "Steve", {var}, "%args%". Если такого игрока нет в сети — пустой набор
     * (раньше была ошибка). Селекторы (@a и т.п.) внутри ТЕКСТА не разбираются — только написанные в скрипте.
     */
    record Named(Expression name) implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            Object raw = name.evaluate(ctx);
            if (raw instanceof ServerPlayer sp) {
                ServerPlayer live = ctx.server().getPlayerList().getPlayer(sp.getUUID());
                return live == null ? List.of() : List.of(live);
            }
            String n = Expression.toText(raw).strip();
            if (n.isEmpty() || n.equals("<none>")) {
                return List.of();
            }
            ServerPlayer p = ctx.server().getPlayerList().getPlayerByName(n);
            if (p == null && n.length() == 36 && n.indexOf('-') == 8) {
                try {
                    p = ctx.server().getPlayerList().getPlayer(java.util.UUID.fromString(n));
                } catch (IllegalArgumentException ignored) {
                }
            }
            return p == null ? List.of() : List.of(p);
        }
    }

    /** loop-player — текущий игрок внутри "loop <цель>:". Вне цикла — пустой набор. */
    record LoopPlayer() implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            ServerPlayer p = ctx.loopPlayer();
            return p == null ? List.of() : List.of(p);
        }
    }

    /** all players — все игроки онлайн. */
    record All() implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            return new ArrayList<>(ctx.server().getPlayerList().getPlayers());
        }
    }

    /** all players in [world] <мир> — все онлайн-игроки в конкретном мире. */
    record InWorld(Expression worldExpr) implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            String raw = Expression.toText(worldExpr.evaluate(ctx)).strip();
            if (raw.isEmpty() || "<none>".equals(raw)) {
                return List.of();
            }
            List<ServerPlayer> out = new ArrayList<>();
            for (ServerPlayer p : ctx.server().getPlayerList().getPlayers()) {
                var rl = p.level().dimension().location();
                if (rl.toString().equalsIgnoreCase(raw) || rl.getPath().equalsIgnoreCase(raw)) {
                    out.add(p);
                }
            }
            return out;
        }
    }

    /**
     * targeted player [of <цель>] / target of <цель> — игрок, на которого смотрит каждый игрок из source
     * (луч из глаз на config targetedPlayerRange блоков, сквозь блоки не видит).
     */
    record Targeted(Target source) implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            Set<ServerPlayer> result = new LinkedHashSet<>();
            for (ServerPlayer viewer : source.select(ctx)) {
                ServerPlayer hit = lookedAt(viewer);
                if (hit != null) {
                    result.add(hit);
                }
            }
            return new ArrayList<>(result);
        }

        /** Луч из глаз игрока: сначала блоки (ClipContext), потом сущности (ProjectileUtil), только игроки. */
        @Nullable
        public static ServerPlayer lookedAt(ServerPlayer viewer) {
            double range = ScriptCraftConfig.targetedPlayerRange();
            Vec3 eye = viewer.getEyePosition();
            Vec3 look = viewer.getViewVector(1.0F);
            Vec3 end = eye.add(look.scale(range));
            BlockHitResult block = viewer.level().clip(
                    new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer));
            if (block.getType() != HitResult.Type.MISS) {
                end = block.getLocation(); // дальше стены не смотрим
            }
            AABB box = viewer.getBoundingBox().expandTowards(look.scale(range)).inflate(1.0D);
            EntityHitResult hit = ProjectileUtil.getEntityHitResult(viewer, eye, end, box,
                    e -> e instanceof ServerPlayer && e != viewer && !e.isSpectator() && e.isPickable(),
                    eye.distanceToSqr(end));
            if (hit == null) {
                return null;
            }
            Entity e = hit.getEntity();
            return e instanceof ServerPlayer sp ? sp : null;
        }
    }

    /**
     * [other] players in radius N of <центр> — игроки в том же мире не дальше N блоков от любого центра
     * (игрок, сущность, блок события, targeted block, локация, {переменная}).
     * Центр входит в набор, если не написано "other".
     */
    record InRadius(Expression radius, @Nullable Target center, @Nullable EntityTarget centerEntity,
                    @Nullable Expression centerLoc, boolean excludeCenter) implements Target {
        public InRadius(Expression radius, Target center, boolean excludeCenter) {
            this(radius, center, null, null, excludeCenter);
        }

        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            Object raw = radius.evaluate(ctx);
            Double r = Expression.toNumber(raw);
            if (r == null) {
                throw new ScriptRuntimeException(Messages.get("effect.not_number", Expression.toText(raw)));
            }
            double dist = Math.max(0.0D, r);
            double r2 = dist * dist;
            Set<ServerPlayer> result = new LinkedHashSet<>();

            if (centerLoc != null) {
                ScriptLocation loc = Places.tryResolveLocation(centerLoc, ctx);
                if (loc != null) {
                    var lvl = Places.level(ctx.server(), loc);
                    for (ServerPlayer p : ctx.server().getPlayerList().getPlayers()) {
                        if (p.level() == lvl && p.distanceToSqr(loc.x(), loc.y(), loc.z()) <= r2) {
                            result.add(p);
                        }
                    }
                }
                return new ArrayList<>(result);
            }
            if (centerEntity != null) {
                List<Entity> ents = centerEntity.select(ctx);
                for (Entity c : ents) {
                    for (ServerPlayer p : ctx.server().getPlayerList().getPlayers()) {
                        if (p.level() == c.level() && p.distanceToSqr(c) <= r2) {
                            if (!excludeCenter || p != c) {
                                result.add(p);
                            }
                        }
                    }
                }
                return new ArrayList<>(result);
            }
            if (center != null) {
                ScriptLocation namedLoc = Places.fromNamed(center, ctx);
                if (namedLoc != null) {
                    var lvl = Places.level(ctx.server(), namedLoc);
                    for (ServerPlayer p : ctx.server().getPlayerList().getPlayers()) {
                        if (p.level() == lvl && p.distanceToSqr(namedLoc.x(), namedLoc.y(), namedLoc.z()) <= r2) {
                            result.add(p);
                        }
                    }
                    return new ArrayList<>(result);
                }
                List<ServerPlayer> centers = center.select(ctx);
                for (ServerPlayer c : centers) {
                    for (ServerPlayer p : ctx.server().getPlayerList().getPlayers()) {
                        if (p.level() == c.level() && p.distanceToSqr(c) <= r2) {
                            result.add(p);
                        }
                    }
                }
                if (excludeCenter) {
                    centers.forEach(result::remove);
                }
            }
            return new ArrayList<>(result);
        }
    }

    /**
     * Ванильный селектор игроков: @a, @p, @r, @s, в том числе с аргументами (@a[distance=..10,limit=3]).
     * Разбирается EntitySelectorParser при первом запуске и кэшируется; выполняется от лица игрока из контекста
     * (его позиция и мир) или от консоли, с уровнем прав 2 — селектор написал автор скрипта, а не игрок.
     */
    final class Selector implements Target {
        private final String raw;
        @Nullable
        private EntitySelector parsed;

        public Selector(String raw) {
            this.raw = raw;
        }

        public String raw() {
            return raw;
        }

        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            try {
                if (parsed == null) {
                    StringReader reader = new StringReader(raw);
                    EntitySelector s = new EntitySelectorParser(reader, true).parse();
                    if (reader.canRead()) {
                        throw new ScriptRuntimeException(Messages.get("target.bad_selector", raw, "trailing: " + reader.getRemaining()));
                    }
                    if (s.includesEntities()) {
                        throw new ScriptRuntimeException(Messages.get("target.bad_selector", raw, "players only"));
                    }
                    parsed = s;
                }
                ServerPlayer player = ctx.player();
                CommandSourceStack source = player != null
                        ? player.createCommandSourceStack()
                        : ctx.server().createCommandSourceStack();
                return new ArrayList<>(parsed.findPlayers(source.withPermission(2).withSuppressedOutput()));
            } catch (CommandSyntaxException e) {
                throw new ScriptRuntimeException(Messages.get("target.bad_selector", raw, e.getMessage()));
            }
        }

        @Override
        public String toString() {
            return "Selector[" + raw + "]";
        }
    }

    /**
     * Параметр функции типа player или offline player.
     * Имя само по себе — цель: send "hi" to who, heal who.
     */
    record Local(String name) implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            if (!ctx.hasLocal(name)) {
                ServerPlayer byName = ctx.server().getPlayerList().getPlayerByName(name);
                return byName == null ? List.of() : List.of(byName);
            }
            Object value = ctx.local(name);
            if (value instanceof ServerPlayer player) {
                ServerPlayer live = ctx.server().getPlayerList().getPlayer(player.getUUID());
                return live == null ? List.of() : List.of(live);
            }
            if (value instanceof String text && !text.isBlank() && !text.equals("<none>")) {
                String clean = text.strip();
                ServerPlayer found = ctx.server().getPlayerList().getPlayerByName(clean);
                if (found == null && clean.length() == 36 && clean.indexOf('-') == 8) {
                    try {
                        found = ctx.server().getPlayerList().getPlayer(java.util.UUID.fromString(clean));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                return found == null ? List.of() : List.of(found);
            }
            return List.of();
        }
    }

    /**
     * Список игроков прямо из переменной-списка: {team::*}, {-td-online::%g%::*}.
     * Позволяет писать send "hi" to {-team::*} или set position ... for {-team::*} без loop.
     */
    record VarList(String rawPrefix) implements Target {
        @Override
        public List<ServerPlayer> select(ExecutionContext ctx) {
            String prefix = ctx.variableName(rawPrefix);
            var children = ctx.variableChildren(prefix);
            if (children.isEmpty()) {
                return List.of();
            }
            Set<ServerPlayer> result = new LinkedHashSet<>();
            for (var entry : children) {
                Object val = entry.getValue();
                if (val instanceof ServerPlayer sp) {
                    ServerPlayer live = ctx.server().getPlayerList().getPlayer(sp.getUUID());
                    if (live != null) {
                        result.add(live);
                    }
                } else {
                    String n = Expression.toText(val).strip();
                    if (!n.isEmpty() && !n.equals("<none>")) {
                        ServerPlayer found = ctx.server().getPlayerList().getPlayerByName(n);
                        if (found == null && n.length() == 36 && n.indexOf('-') == 8) {
                            try {
                                found = ctx.server().getPlayerList().getPlayer(java.util.UUID.fromString(n));
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                        if (found != null) {
                            result.add(found);
                        }
                    }
                }
            }
            return new ArrayList<>(result);
        }
    }
}
