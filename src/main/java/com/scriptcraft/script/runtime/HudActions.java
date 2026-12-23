package com.scriptcraft.script.runtime;

import com.scriptcraft.hud.HudEntry;
import com.scriptcraft.hud.HudManager;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.screen.BarElement;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Действия HUD (create hud, set value of bar, show/hide/remove hud, hide vanilla ...).
 * Сами действия только вычисляют значения; состояние и отправку изменений клиенту ведёт {@link HudManager}.
 *
 * Плейсхолдеры считаются один раз в контексте скрипта (%player% — игрок события).
 * {переменная} в тексте или в value/max полосы остаётся связью: запись переменной сама обновляет HUD.
 * Для своего текста каждому игроку — loop all players + %loop-player%.
 */
public final class HudActions {
    private HudActions() {
    }

    /** {coins::%player%} -> "{coins::Steve}", attribute -> живое выражение. Число и источник health за связью не следят. */
    @Nullable
    private static String liveVariable(Expression expression, ExecutionContext ctx) {
        if (expression instanceof Expression.Variable variable) {
            String resolved = ctx.variableName(variable.rawName());
            return ExecutionContext.isCallLocal(resolved) ? null : ("{" + resolved + "}");
        }
        if (expression instanceof ScriptAttributes.Read read) {
            return BarElement.EXPR_PREFIX + (read.maximum() ? "attribute_max " : "attribute ")
                    + "\"" + read.id() + "\" of player";
        }
        if (expression instanceof ScriptAttributes.ReadMin readMin) {
            return BarElement.EXPR_PREFIX + "attribute_min \"" + readMin.id() + "\" of player";
        }
        if (expression instanceof Expression.Text t && t.raw() != null && t.raw().indexOf('%') >= 0) {
            var cap = ctx.expandForHud(t.raw(), false);
            return cap.isDynamic() ? cap.template() : null;
        }
        return null;
    }

    private static boolean isLiveTextTemplate(@Nullable Expression expr, ExecutionContext ctx) {
        if (expr instanceof Expression.Text t && t.raw() != null && t.raw().indexOf('%') >= 0) {
            return ctx.expandForHud(t.raw(), false).hasLiveExpr();
        }
        return false;
    }

    /** Живое AST-выражение для set value/max of bar (например online, amount of diamond, distance...). */
    @Nullable
    private static Expression liveBarExpression(@Nullable Expression expression, @Nullable String liveTemplate, ExecutionContext ctx) {
        if (expression == null || liveTemplate != null) {
            return null;
        }
        if (ExecutionContext.isRandomOrConstant(expression) || ExecutionContext.containsEphemeralAst(expression)) {
            return null;
        }
        return expression;
    }

    /**
     * Значение полосы: имя источника (health, food...) — как есть, иначе число.
     * Текстовые источники клиент считает сам каждый кадр, числа фиксированы до следующего set.
     */
    static String barValue(Expression e, ExecutionContext ctx) {
        Object v = e.evaluate(ctx);
        if (v instanceof String s && BarElement.isSource(s)) {
            return s.strip().toLowerCase(Locale.ROOT);
        }
        Double d = Expression.toNumber(v);
        if (d == null || d.isNaN() || d.isInfinite()) {
            throw new ScriptRuntimeException(Messages.get("effect.not_number", Expression.toText(v)));
        }
        return Expression.toText(d);
    }

    /** create hud "группа" for <цель> [enter_anim ...]: + элементы. */
    public record CreateHud(Target target, String group, List<HudEntry> entries, com.scriptcraft.screen.ScreenAnim anim,
                            boolean update) implements Action {
        public CreateHud(Target target, String group, List<HudEntry> entries, com.scriptcraft.screen.ScreenAnim anim) {
            this(target, group, entries, anim, false);
        }

        public CreateHud(Target target, String group, List<HudEntry> entries) {
            this(target, group, entries, com.scriptcraft.screen.ScreenAnim.NONE);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            if (target instanceof Target.Self && ctx.player() == null) {
                List<ServerPlayer> players = new ArrayList<>(ctx.server().getPlayerList().getPlayers());
                ctx.noteTargets(players.size());
                for (ServerPlayer player : players) {
                    send(playerContext(ctx, player), List.of(player));
                }
                return;
            }
            List<ServerPlayer> resolved = target.resolve(ctx);
            if (resolved.isEmpty()) {
                return;
            }
            if (resolved.size() == 1 && ctx.player() != null && ctx.player().getUUID().equals(resolved.get(0).getUUID())) {
                send(ctx, resolved);
                return;
            }
            for (ServerPlayer player : resolved) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(player.getUUID()))
                        ? ctx : playerContext(ctx, player);
                send(pCtx, List.of(player));
            }
        }

        private void send(ExecutionContext ctx, List<ServerPlayer> players) {
            if (players.isEmpty()) {
                return;
            }
            String resolvedGroup = (group == null || group.isEmpty()) ? "" : ctx.format(group).strip();
            List<HudEntry> formatted = new ArrayList<>(entries.size());
            List<com.scriptcraft.hud.HudBinding> bindings = new ArrayList<>(entries.size());
            boolean prevUi = ctx.enterUiFormat();
            try {
                var uiFmt = ctx.uiFormatter(false);
                for (HudEntry e : entries) {
                    String resolvedId = ctx.format(e.id()).strip();
                    if (resolvedId.isEmpty()) resolvedId = e.id();
                    HudEntry rawResolved = new HudEntry(resolvedId, resolvedGroup, e.visible(), e.element());
                    bindings.add(com.scriptcraft.hud.HudBinding.capture(rawResolved, ctx));
                    formatted.add(rawResolved.withElement(VariableLists.expand(e.element(), ctx).format(uiFmt)));
                }
            } finally {
                ctx.exitUiFormat(prevUi);
            }
            for (ServerPlayer p : players) {
                if (update) HudManager.update(p, resolvedGroup, formatted, bindings);
                else HudManager.create(p, resolvedGroup, formatted, bindings, ctx.script(), anim);
            }
        }
    }

    /** set value of bar "id" for <цель> to V  /  set max of bar "id" for <цель> to V (null — не менять). */
    public record SetBar(Target target, String id, @Nullable Expression value, @Nullable Expression max) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (target instanceof Target.Self && ctx.player() == null) {
                List<ServerPlayer> players = new ArrayList<>(ctx.server().getPlayerList().getPlayers());
                ctx.noteTargets(players.size());
                for (ServerPlayer player : players) {
                    send(playerContext(ctx, player), List.of(player));
                }
                return;
            }
            List<ServerPlayer> resolved = target.resolve(ctx);
            if (resolved.isEmpty()) {
                return;
            }
            if (resolved.size() == 1 && ctx.player() != null && ctx.player().getUUID().equals(resolved.get(0).getUUID())) {
                send(ctx, resolved);
                return;
            }
            for (ServerPlayer player : resolved) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(player.getUUID()))
                        ? ctx : playerContext(ctx, player);
                send(pCtx, List.of(player));
            }
        }

        private void send(ExecutionContext ctx, List<ServerPlayer> players) {
            if (players.isEmpty()) {
                return;
            }
            String v = value == null ? null : barValue(value, ctx);
            String m = max == null ? null : barValue(max, ctx);
            // {переменная}, attribute и любые живые выражения остаются активной связью. Число/источник health её снимают.
            String liveValue = value == null ? null : liveVariable(value, ctx);
            String liveMax = max == null ? null : liveVariable(max, ctx);
            Expression liveValExpr = liveBarExpression(value, liveValue, ctx);
            Expression liveMaxExpr = liveBarExpression(max, liveMax, ctx);
            boolean valLive = liveValExpr != null || isLiveTextTemplate(value, ctx);
            boolean maxLive = liveMaxExpr != null || isLiveTextTemplate(max, ctx);
            String resolvedId = ctx.format(id).strip();
            for (ServerPlayer p : players) {
                HudManager.setBar(p, resolvedId, v, m);
                HudManager.rebindBar(p, resolvedId, value != null, liveValue, liveValExpr, valLive,
                        max != null, liveMax, liveMaxExpr, maxLive);
            }
        }
    }

    /** set text of hud "id" for <цель> to "текст". */
    public record SetText(Target target, String id, String text) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (target instanceof Target.Self && ctx.player() == null) {
                List<ServerPlayer> players = new ArrayList<>(ctx.server().getPlayerList().getPlayers());
                ctx.noteTargets(players.size());
                for (ServerPlayer player : players) {
                    send(playerContext(ctx, player), List.of(player));
                }
                return;
            }
            List<ServerPlayer> resolved = target.resolve(ctx);
            if (resolved.isEmpty()) {
                return;
            }
            if (resolved.size() == 1 && ctx.player() != null && ctx.player().getUUID().equals(resolved.get(0).getUUID())) {
                send(ctx, resolved);
                return;
            }
            for (ServerPlayer player : resolved) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(player.getUUID()))
                        ? ctx : playerContext(ctx, player);
                send(pCtx, List.of(player));
            }
        }

        private void send(ExecutionContext ctx, List<ServerPlayer> players) {
            if (players.isEmpty()) {
                return;
            }
            boolean prevUi = ctx.enterUiFormat();
            String formatted;
            ExecutionContext.HudTemplate tpl;
            try {
                formatted = ctx.format(text);
                tpl = com.scriptcraft.hud.HudBinding.captureTextTemplate(text, ctx);
            } finally {
                ctx.exitUiFormat(prevUi);
            }
            String resolvedId = ctx.format(id).strip();
            String live = tpl.isDynamic() ? tpl.template() : null;
            for (ServerPlayer p : players) {
                HudManager.setText(p, resolvedId, formatted);
                HudManager.rebindText(p, resolvedId, live, tpl.hasLiveExpr());
            }
        }
    }

    /** show hud "имя" to <цель>  /  hide hud "имя" from <цель> — элемент или вся группа. */
    public record Visibility(Target target, String name, boolean visible, boolean elementOnly) implements Action {
        public Visibility(Target target, String name, boolean visible) {
            this(target, name, visible, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolveHud(ctx)) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(p.getUUID()))
                        ? ctx : ctx.forTargetPlayer(p);
                HudManager.setVisible(p, pCtx.format(name).strip(), visible, elementOnly);
            }
        }
    }

    /** remove hud "имя" from <цель> — элемент или вся группа. */
    public record Remove(Target target, String name) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolveHud(ctx)) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(p.getUUID()))
                        ? ctx : ctx.forTargetPlayer(p);
                HudManager.remove(p, pCtx.format(name).strip());
            }
        }
    }

    /** clear hud of <цель> — весь HUD из скриптов + вернуть ванильный. */
    public record Clear(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolveHud(ctx)) {
                HudManager.clear(p);
            }
        }
    }

    /** Контекст одного игрока, когда on load/консоль шлёт HUD без игрока в событии (сохраняя аргументы и локальные переменные). */
    private static ExecutionContext playerContext(ExecutionContext ctx, ServerPlayer player) {
        return ctx.forTargetPlayer(player);
    }

    /** hide vanilla hotbar for <цель>  /  show vanilla hotbar for <цель>. */
    public record Vanilla(Target target, int mask, boolean hide) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolveHud(ctx)) {
                HudManager.setVanilla(p, mask, hide, ctx.script());
            }
        }
    }

    /** Плавная клиентская анимация элемента или группы HUD (animate hud ...). */
    public record AnimateHud(Target target, boolean groupMode, Expression idExpr,
                             @Nullable Expression xExpr, @Nullable Expression yExpr,
                             @Nullable Expression alphaExpr, @Nullable Expression scaleExpr,
                             @Nullable Expression rotExpr, @Nullable Expression ticksExpr,
                             String easing) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = (target instanceof Target.Self && ctx.player() == null)
                    ? new ArrayList<>(ctx.server().getPlayerList().getPlayers())
                    : target.resolve(ctx);
            if (players.isEmpty()) return;
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            if (id.isEmpty()) return;
            boolean hasPos = xExpr != null && yExpr != null;
            int tx = hasPos ? (int) Math.round(numOr(xExpr, ctx, 0.0)) : 0;
            int ty = hasPos ? (int) Math.round(numOr(yExpr, ctx, 0.0)) : 0;
            float ta = -1f;
            if (alphaExpr != null) {
                double rawA = numOr(alphaExpr, ctx, 1.0);
                if (rawA > 1.001) {
                    rawA /= 255.0;
                }
                ta = (float) Math.max(0.0, Math.min(1.0, rawA));
            }
            float ts = scaleExpr == null ? -1f : (float) Math.max(0.05, Math.min(10.0, numOr(scaleExpr, ctx, 1.0)));
            float tr = rotExpr == null ? Float.NaN : (float) numOr(rotExpr, ctx, 0.0);
            double ticks = ticksExpr == null ? 8.0 : Math.max(1.0, numOr(ticksExpr, ctx, 8.0));
            int durMs = (int) Math.min(60000L, Math.round(ticks * 50.0));
            for (ServerPlayer p : players) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(p.getUUID()))
                        ? ctx : ctx.forTargetPlayer(p);
                String pId = Expression.toText(idExpr.evaluate(pCtx)).strip();
                if (!pId.isEmpty()) {
                    HudManager.animate(p, groupMode, pId, hasPos, tx, ty, ta, ts, tr, durMs, easing);
                }
            }
        }
    }

    /** 3D-маркер мира на HUD (set waypoint ...). */
    public record SetWaypoint(Target target, Expression idExpr,
                              @Nullable Target atTarget, @Nullable Expression atPlace,
                              @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                              @Nullable Expression labelExpr, List<Expression> extraLineExprs,
                              @Nullable Expression iconExpr,
                              int color, boolean clampEdge, @Nullable Expression maxDistExpr,
                              int iconW, int iconH, int iconColor,
                              @Nullable Expression fontExpr, int fontSize, float textScale, int lineSpacing, byte align,
                              boolean shadow, boolean showDistance,
                              int bgColor, int borderColor, int radius, int pad,
                              int textOffsetX, int textOffsetY,
                              @Nullable Expression minDistExpr, @Nullable Expression fadeDistExpr, boolean distScale,
                              String anim, boolean beam, boolean persistent,
                              int beamColor, @Nullable Expression nearFadeExpr,
                              @Nullable Expression distFormatExpr,
                              String textAnim, float animSpeed, float animStrength,
                              boolean textAnimLoop) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = (target instanceof Target.Self && ctx.player() == null)
                    ? new ArrayList<>(ctx.server().getPlayerList().getPlayers())
                    : target.resolve(ctx);
            if (players.isEmpty()) return;
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            if (id.isEmpty()) return;
            String dim = "";
            double wx = 0, wy = 64, wz = 0;
            if (xExpr != null && yExpr != null && zExpr != null) {
                wx = numOr(xExpr, ctx, 0);
                wy = numOr(yExpr, ctx, 64);
                wz = numOr(zExpr, ctx, 0);
                if (ctx.player() != null) dim = ctx.player().level().dimension().location().toString();
            } else if (atTarget != null) {
                ScriptLocation namedLoc = Places.fromNamed(atTarget, ctx);
                if (namedLoc != null) {
                    dim = namedLoc.world();
                    wx = namedLoc.x();
                    wy = namedLoc.y();
                    wz = namedLoc.z();
                } else {
                    List<ServerPlayer> ts = atTarget.resolve(ctx);
                    if (ts.isEmpty()) return;
                    ServerPlayer tp = ts.get(0);
                    dim = tp.level().dimension().location().toString();
                    wx = tp.getX();
                    wy = tp.getEyeY() + 0.35;
                    wz = tp.getZ();
                }
            } else if (atPlace != null) {
                ScriptLocation loc = ScriptLocation.decode(atPlace.evaluate(ctx));
                if (loc == null) return;
                dim = loc.world();
                wx = loc.x();
                wy = loc.y();
                wz = loc.z();
            }
            boolean prevUi = ctx.enterUiFormat();
            String lbl;
            try {
                StringBuilder sb = new StringBuilder();
                if (labelExpr != null) {
                    sb.append(Expression.toText(labelExpr.evaluate(ctx)));
                } else if (extraLineExprs == null || extraLineExprs.isEmpty()) {
                    sb.append(id);
                }
                if (extraLineExprs != null && !extraLineExprs.isEmpty()) {
                    for (Expression le : extraLineExprs) {
                        if (!sb.isEmpty()) sb.append('\n');
                        sb.append(Expression.toText(le.evaluate(ctx)));
                    }
                }
                lbl = sb.toString().replace("\\n", "\n");
            } finally {
                ctx.exitUiFormat(prevUi);
            }
            String ico = iconExpr == null ? "" : Expression.toText(iconExpr.evaluate(ctx)).strip();
            String fnt = fontExpr == null ? "" : Expression.toText(fontExpr.evaluate(ctx)).strip();
            double maxD = maxDistExpr == null ? 0.0 : Math.max(0.0, numOr(maxDistExpr, ctx, 0.0));
            double minD = minDistExpr == null ? 0.0 : Math.max(0.0, numOr(minDistExpr, ctx, 0.0));
            double fadeD = fadeDistExpr == null ? 0.0 : Math.max(0.0, numOr(fadeDistExpr, ctx, 0.0));
            double nearFadeD = nearFadeExpr == null ? 0.0 : Math.max(0.0, numOr(nearFadeExpr, ctx, 0.0));
            String distFmt = distFormatExpr == null ? "" : Expression.toText(distFormatExpr.evaluate(ctx));
            var op = new com.scriptcraft.hud.HudOp.Waypoint(
                    id, dim, wx, wy, wz, lbl, ico, color, clampEdge, maxD,
                    iconW, iconH, iconColor,
                    fnt, fontSize, textScale, lineSpacing, align,
                    shadow, showDistance,
                    bgColor, borderColor, radius, pad,
                    textOffsetX, textOffsetY,
                    minD, fadeD, distScale,
                    anim, beam, persistent,
                    beamColor, nearFadeD, distFmt,
                    textAnim == null ? "" : textAnim, animSpeed, animStrength, textAnimLoop);
            for (ServerPlayer p : players) {
                HudManager.setWaypoint(p, op, ctx.script());
            }
        }
    }

    /** Удаление 3D-маркера (remove waypoint "<id>" / clear waypoints). */
    public record RemoveWaypoint(Target target, @Nullable Expression idExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = idExpr == null ? "" : Expression.toText(idExpr.evaluate(ctx)).strip();
            for (ServerPlayer p : target.resolveHud(ctx)) {
                HudManager.removeWaypoint(p, id);
            }
        }
    }

    /** Полноэкранные и боевые HUD-оверлеи (vignette, flash, shake, hitmarker, damage_arc, crosshair). */
    public record TriggerOverlayFx(Target target, String fxKind, int color,
                                   @Nullable Expression intensityExpr, float defaultIntensity,
                                   @Nullable Expression ticksExpr, int defaultTicks,
                                   @Nullable Expression param1Expr, float defaultParam1,
                                   @Nullable Target srcTarget, @Nullable Expression srcPlace,
                                   String style) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = (target instanceof Target.Self && ctx.player() == null)
                    ? new ArrayList<>(ctx.server().getPlayerList().getPlayers())
                    : target.resolve(ctx);
            if (players.isEmpty()) return;
            float inten = intensityExpr == null ? defaultIntensity : (float) numOr(intensityExpr, ctx, defaultIntensity);
            double ticks = ticksExpr == null ? defaultTicks : Math.max(0.0, numOr(ticksExpr, ctx, defaultTicks));
            int durMs = (int) Math.min(120000L, Math.round(ticks * 50.0));
            float p1 = param1Expr == null ? defaultParam1 : (float) numOr(param1Expr, ctx, defaultParam1);
            double sx = Double.NaN, sz = Double.NaN;
            if (srcTarget != null) {
                List<ServerPlayer> sp = srcTarget.resolve(ctx);
                if (!sp.isEmpty()) {
                    sx = sp.get(0).getX();
                    sz = sp.get(0).getZ();
                }
            } else if (srcPlace != null) {
                Object raw = srcPlace.evaluate(ctx);
                ScriptLocation loc = ScriptLocation.decode(raw);
                if (loc != null) {
                    sx = loc.x();
                    sz = loc.z();
                } else if (raw instanceof String s && !s.isBlank() && ctx.server() != null) {
                    try {
                        java.util.UUID u = java.util.UUID.fromString(s.strip());
                        for (var lvl : ctx.server().getAllLevels()) {
                            var ent = lvl.getEntity(u);
                            if (ent != null) {
                                sx = ent.getX();
                                sz = ent.getZ();
                                break;
                            }
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            var op = new com.scriptcraft.hud.HudOp.OverlayFx(fxKind, color, inten, durMs, p1, sx, sz, style == null ? "" : style);
            for (ServerPlayer p : players) {
                HudManager.sendOverlayFx(p, op, ctx.script());
            }
        }
    }

    private static double numOr(Expression e, ExecutionContext ctx, double fallback) {
        Double d = Expression.toNumber(e.evaluate(ctx));
        return d == null || !Double.isFinite(d) ? fallback : d;
    }
}
