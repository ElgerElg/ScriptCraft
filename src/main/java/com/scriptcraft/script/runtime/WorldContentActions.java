package com.scriptcraft.script.runtime;

import com.scriptcraft.script.parser.RegionDefinition;
import com.scriptcraft.world.LootTableManager;
import com.scriptcraft.world.RegionManager;
import com.scriptcraft.world.ShopManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime-действия, условия и выражения для регионов ({@code define region}),
 * таблиц лута ({@code define loot}) и магазинов ({@code define shop}) (v1.4.3).
 */
public final class WorldContentActions {

    private WorldContentActions() {
    }

    // ── ДЕЙСТВИЯ ──────────────────────────────────────────────────────────────

    /** set flag "<flag>" of region "<id>" to true|false */
    public record SetRegionFlag(Expression regionExpr, Expression flagExpr, Expression valueExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String reg = Expression.toText(regionExpr.evaluate(ctx)).strip();
            String flg = Expression.toText(flagExpr.evaluate(ctx)).strip();
            Object v = valueExpr.evaluate(ctx);
            boolean allow = v instanceof Boolean b ? b
                    : ("true".equalsIgnoreCase(Expression.toText(v).strip())
                    || "allow".equalsIgnoreCase(Expression.toText(v).strip())
                    || "on".equalsIgnoreCase(Expression.toText(v).strip()));
            RegionManager.setRuntimeFlag(reg, flg, allow);
        }
    }

    /** show/hide region boundaries [for <target>] [region "<id>"] */
    public record ToggleRegionBoundaries(Target target, boolean show, @Nullable Expression focusRegionExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String focus = focusRegionExpr == null ? "" : Expression.toText(focusRegionExpr.evaluate(ctx)).strip();
            for (ServerPlayer sp : target.resolve(ctx)) {
                RegionManager.setBoundariesVisible(sp, show, focus);
            }
        }
    }

    /** give loot "<tableId>" to <target> */
    public record GiveLoot(Target target, Expression tableIdExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = Expression.toText(tableIdExpr.evaluate(ctx)).strip();
            for (ServerPlayer sp : target.resolve(ctx)) {
                LootTableManager.giveToPlayer(sp, id);
            }
        }
    }

    /** drop loot "<tableId>" at <location> */
    public record DropLoot(@Nullable Target atTarget, @Nullable Expression atPlace,
                           @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                           Expression tableIdExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = Expression.toText(tableIdExpr.evaluate(ctx)).strip();
            ResolvedPoint pt = resolvePoint(ctx, atTarget, atPlace, xExpr, yExpr, zExpr);
            if (pt != null && pt.level != null) {
                LootTableManager.dropAt(pt.level, pt.x, pt.y, pt.z, id);
            }
        }
    }

    /** fill chest at <location> with loot "<tableId>" [clear] */
    public record FillChestLoot(@Nullable Target atTarget, @Nullable Expression atPlace,
                                @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                                Expression tableIdExpr, boolean clearFirst) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = Expression.toText(tableIdExpr.evaluate(ctx)).strip();
            ResolvedPoint pt = resolvePoint(ctx, atTarget, atPlace, xExpr, yExpr, zExpr);
            if (pt != null && pt.level != null) {
                LootTableManager.fillContainer(pt.level, BlockPos.containing(pt.x, pt.y, pt.z), id, clearFirst);
            }
        }
    }

    /** open shop "<shopId>" for <target> */
    public record OpenShop(Target target, Expression shopIdExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = Expression.toText(shopIdExpr.evaluate(ctx)).strip();
            for (ServerPlayer sp : target.resolve(ctx)) {
                ShopManager.openShop(sp, id);
            }
        }
    }

    // ── УСЛОВИЯ ───────────────────────────────────────────────────────────────

    /** <target/location> is [not] in region "<id>"  |  is [not] in any region */
    public record InRegion(@Nullable Target target, @Nullable Expression locExpr,
                           @Nullable Expression regionIdExpr, boolean negated) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String want = regionIdExpr == null ? null : Expression.toText(regionIdExpr.evaluate(ctx)).strip();
            boolean inside = false;
            if (target != null) {
                List<ServerPlayer> ps = target.resolve(ctx);
                if (!ps.isEmpty()) {
                    ServerPlayer sp = ps.get(0);
                    String dim = sp.level().dimension().location().toString();
                    inside = RegionManager.isInRegion(dim, sp.getX(), sp.getY(), sp.getZ(), want);
                }
            } else if (locExpr != null) {
                ScriptLocation loc = ScriptLocation.decode(locExpr.evaluate(ctx));
                if (loc != null) {
                    inside = RegionManager.isInRegion(loc.world(), loc.x(), loc.y(), loc.z(), want);
                }
            } else if (ctx.player() != null) {
                ServerPlayer sp = ctx.player();
                String dim = sp.level().dimension().location().toString();
                inside = RegionManager.isInRegion(dim, sp.getX(), sp.getY(), sp.getZ(), want);
            }
            return negated != inside;
        }
    }

    /** region "<id>" allows|denies "<flag>" */
    public record RegionFlagCheck(Expression regionIdExpr, Expression flagExpr, boolean expectAllow) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String id = Expression.toText(regionIdExpr.evaluate(ctx)).strip();
            String flg = Expression.toText(flagExpr.evaluate(ctx)).strip();
            boolean allows = RegionManager.regionAllows(id, flg);
            return expectAllow == allows;
        }
    }

    // ── ВЫРАЖЕНИЯ ─────────────────────────────────────────────────────────────

    /** region of <target> | regions of <target> | region at <loc> | regions at <loc> */
    public record RegionAtExpr(@Nullable Target target, @Nullable Expression locExpr, boolean allList) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String dim = null;
            double x = 0, y = 0, z = 0;
            if (target != null) {
                List<ServerPlayer> ps = target.resolve(ctx);
                if (ps.isEmpty()) return allList ? List.of() : "";
                ServerPlayer sp = ps.get(0);
                dim = sp.level().dimension().location().toString();
                x = sp.getX(); y = sp.getY(); z = sp.getZ();
            } else if (locExpr != null) {
                ScriptLocation loc = ScriptLocation.decode(locExpr.evaluate(ctx));
                if (loc == null) return allList ? List.of() : "";
                dim = loc.world(); x = loc.x(); y = loc.y(); z = loc.z();
            } else if (ctx.player() != null) {
                ServerPlayer sp = ctx.player();
                dim = sp.level().dimension().location().toString();
                x = sp.getX(); y = sp.getY(); z = sp.getZ();
            }
            if (dim == null) return allList ? List.of() : "";
            List<RegionDefinition> list = RegionManager.regionsAt(dim, x, y, z);
            if (!allList) {
                return list.isEmpty() ? "" : list.get(0).id();
            }
            List<String> ids = new ArrayList<>(list.size());
            for (RegionDefinition r : list) ids.add(r.id());
            return ids;
        }
    }

    /** all regions */
    public record AllRegionsExpr() implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            List<String> ids = new ArrayList<>();
            for (RegionDefinition r : RegionManager.all()) ids.add(r.id());
            return ids;
        }
    }

    /** players in region "<id>" */
    public record PlayersInRegionExpr(Expression regionIdExpr) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            if (ctx.server() == null) return List.of();
            String regId = Expression.toText(regionIdExpr.evaluate(ctx)).strip();
            List<String> out = new ArrayList<>();
            for (ServerPlayer sp : ctx.server().getPlayerList().getPlayers()) {
                String dim = sp.level().dimension().location().toString();
                if (RegionManager.isInRegion(dim, sp.getX(), sp.getY(), sp.getZ(), regId)) {
                    out.add(sp.getGameProfile().getName());
                }
            }
            return out;
        }
    }

    // ── Хелпер локации ────────────────────────────────────────────────────────

    private record ResolvedPoint(@Nullable ServerLevel level, double x, double y, double z) {
    }

    @Nullable
    private static ResolvedPoint resolvePoint(ExecutionContext ctx, @Nullable Target atTarget,
                                              @Nullable Expression atPlace, @Nullable Expression xExpr,
                                              @Nullable Expression yExpr, @Nullable Expression zExpr) {
        if (xExpr != null && yExpr != null && zExpr != null) {
            Double x = Expression.toNumber(xExpr.evaluate(ctx));
            Double y = Expression.toNumber(yExpr.evaluate(ctx));
            Double z = Expression.toNumber(zExpr.evaluate(ctx));
            if (x == null || y == null || z == null) return null;
            ServerLevel lvl = ctx.player() != null ? ctx.player().serverLevel()
                    : (ctx.server() != null ? ctx.server().overworld() : null);
            return new ResolvedPoint(lvl, x, y, z);
        }
        if (atTarget != null) {
            ScriptLocation named = Places.fromNamed(atTarget, ctx);
            if (named != null) {
                ServerLevel lvl = Places.level(ctx.server(), named);
                return new ResolvedPoint(lvl, named.x(), named.y(), named.z());
            }
            List<ServerPlayer> ts = atTarget.resolve(ctx);
            if (!ts.isEmpty()) {
                ServerPlayer sp = ts.get(0);
                return new ResolvedPoint(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ());
            }
        }
        if (atPlace != null) {
            ScriptLocation loc = ScriptLocation.decode(atPlace.evaluate(ctx));
            if (loc != null) {
                ServerLevel lvl = Places.level(ctx.server(), loc);
                return new ResolvedPoint(lvl, loc.x(), loc.y(), loc.z());
            }
        }
        return null;
    }
}
