package com.scriptcraft.script.runtime;

import com.scriptcraft.hud.HudBinding;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.VanillaOverlayManager;
import com.scriptcraft.world.AiPatrolManager;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Новые runtime-действия, условия и выражения ScriptCraft:
 * <ul>
 *   <li>направленные источники света (фонарики, прожекторы, фары авто — {@link SpotlightManager});</li>
 *   <li>мировые декали / наклейки на поверхностях ({@link DecalManager});</li>
 *   <li>патрульный ИИ и машина состояний для NPC и мобов ({@link AiPatrolManager});</li>
 *   <li>кастомные GUI-оверлеи поверх ванильных экранов ({@link VanillaOverlayManager}).</li>
 * </ul>
 */
public final class V154Actions {
    private V154Actions() {
    }

    private static double num(@Nullable Expression e, ExecutionContext ctx, double def) {
        if (e == null) return def;
        Object v = e.evaluate(ctx);
        if (v instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(Expression.toText(v).strip());
        } catch (NumberFormatException ignored) {
            return def;
        }
    }

    private static String txt(@Nullable Expression e, ExecutionContext ctx, String def) {
        if (e == null) return def;
        String s = Expression.toText(e.evaluate(ctx)).strip();
        return s.isEmpty() || "<none>".equals(s) ? def : s;
    }

    private static int parseColorRgb(@Nullable Expression e, ExecutionContext ctx, int defRgb) {
        if (e == null) return defRgb;
        String raw = txt(e, ctx, "").replace("#", "").replace("0x", "").replace("0X", "");
        if (raw.isEmpty()) return defRgb;
        try {
            return (int) (Long.parseLong(raw, 16) & 0x00FFFFFFL);
        } catch (NumberFormatException ignored) {
            return switch (raw.toLowerCase(Locale.ROOT)) {
                case "white" -> 0xFFFFFF;
                case "warm", "warm_white", "flashlight" -> 0xFFF4D6;
                case "red", "alarm" -> 0xFF2828;
                case "green" -> 0x38E068;
                case "blue" -> 0x3898FF;
                case "cyan" -> 0x38E8FF;
                case "yellow", "amber" -> 0xFFCC44;
                case "orange" -> 0xFF8822;
                case "purple", "magenta" -> 0xC855FF;
                default -> defRgb;
            };
        }
    }

    @Nullable
    private static ScriptLocation evalLocation(@Nullable Expression locExpr, ExecutionContext ctx) {
        if (locExpr == null) return null;
        Object val = locExpr.evaluate(ctx);
        if (val instanceof ScriptLocation sl) return sl;
        ScriptLocation dec = ScriptLocation.decode(val);
        if (dec != null) return dec;
        String s = Expression.toText(val).strip();
        String[] parts = s.replace(",", " ").split("\\s+");
        if (parts.length >= 3) {
            try {
                double x = Double.parseDouble(parts[0]);
                double y = Double.parseDouble(parts[1]);
                double z = Double.parseDouble(parts[2]);
                float yaw = parts.length >= 4 ? Float.parseFloat(parts[3]) : 0f;
                float pitch = parts.length >= 5 ? Float.parseFloat(parts[4]) : 0f;
                return new ScriptLocation(levelOf(ctx).dimension().location().toString(), x, y, z, yaw, pitch);
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private static ServerLevel levelOf(ExecutionContext ctx) {
        if (ctx.player() != null) return ctx.player().serverLevel();
        return ctx.server().overworld();
    }

    // =========================================================================
    // 1. НАПРАВЛЕННЫЕ ИСТОЧНИКИ СВЕТА (SPOTLIGHT: ФОНАРИКИ, ПРОЖЕКТОРЫ, ФАРЫ)
    // =========================================================================

    public record SpawnSpotlight(
            Expression idExpr,
            @Nullable EntityTarget attachEntity,
            byte attachMode, // SpotlightManager.MODE_WORLD / MODE_LOOK / MODE_BODY
            @Nullable Expression locExpr,
            @Nullable Expression xExpr,
            @Nullable Expression yExpr,
            @Nullable Expression zExpr,
            @Nullable Expression yawExpr,
            @Nullable Expression pitchExpr,
            @Nullable Expression towardsLocExpr,
            @Nullable Expression colorExpr,
            @Nullable Expression rangeExpr,
            @Nullable Expression angleExpr,
            @Nullable Expression intensityExpr,
            @Nullable Expression spinExpr,
            @Nullable Expression flickerExpr,
            boolean beam,
            @Nullable Expression beamAlphaExpr,
            @Nullable Target viewerTarget
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            String id = txt(idExpr, ctx, "");
            if (id.isEmpty()) return;

            int color = parseColorRgb(colorExpr, ctx, 0xFFF4D6);
            float range = (float) num(rangeExpr, ctx, 20.0);
            float angle = (float) num(angleExpr, ctx, 48.0);
            float intensity = (float) num(intensityExpr, ctx, 1.25);
            float spin = (float) num(spinExpr, ctx, 0.0);
            float flicker = (float) num(flickerExpr, ctx, 0.0);
            float beamAlpha = (float) num(beamAlphaExpr, ctx, 0.16);

            List<UUID> viewers = resolveViewers(viewerTarget, ctx);

            if (attachEntity != null && attachMode != SpotlightManager.MODE_WORLD) {
                Entity ent = attachEntity.first(ctx);
                if (ent == null || !(ent.level() instanceof ServerLevel sl)) return;
                double ox = num(xExpr, ctx, attachMode == SpotlightManager.MODE_LOOK ? 0.24 : 0.0);
                double oy = num(yExpr, ctx, attachMode == SpotlightManager.MODE_LOOK ? -0.16 : 0.9);
                double oz = num(zExpr, ctx, attachMode == SpotlightManager.MODE_LOOK ? 0.28 : 1.0);
                float yaw = (float) num(yawExpr, ctx, 0.0);
                float pitch = (float) num(pitchExpr, ctx, attachMode == SpotlightManager.MODE_BODY ? 8.0 : 0.0);
                for (UUID v : viewers) {
                    SpotlightManager.spawn(ctx.server(), id, sl, ox, oy, oz, ent.getId(), attachMode,
                            yaw, pitch, color, range, angle, intensity, spin, flicker, beam, beamAlpha, v);
                }
                return;
            }

            ServerLevel level = levelOf(ctx);
            double x, y, z;
            float yaw = (float) num(yawExpr, ctx, ctx.player() != null ? ctx.player().getYRot() : 0.0);
            float pitch = (float) num(pitchExpr, ctx, ctx.player() != null ? ctx.player().getXRot() : 25.0);

            ScriptLocation loc = evalLocation(locExpr, ctx);
            if (loc != null) {
                level = Places.level(ctx.server(), loc);
                x = loc.x();
                y = loc.y();
                z = loc.z();
            } else if (xExpr != null && yExpr != null && zExpr != null) {
                x = num(xExpr, ctx, 0.0);
                y = num(yExpr, ctx, 64.0);
                z = num(zExpr, ctx, 0.0);
            } else if (ctx.player() != null) {
                x = ctx.player().getX();
                y = ctx.player().getEyeY();
                z = ctx.player().getZ();
            } else {
                return;
            }

            if (towardsLocExpr != null) {
                ScriptLocation toLoc = evalLocation(towardsLocExpr, ctx);
                if (toLoc != null) {
                    double ddx = toLoc.x() - x;
                    double ddy = toLoc.y() - y;
                    double ddz = toLoc.z() - z;
                    double horiz = Math.sqrt(ddx * ddx + ddz * ddz);
                    yaw = (float) (Math.toDegrees(Math.atan2(-ddx, ddz)));
                    pitch = (float) (-Math.toDegrees(Math.atan2(ddy, Math.max(1e-5, horiz))));
                }
            }

            for (UUID v : viewers) {
                SpotlightManager.spawn(ctx.server(), id, level, x, y, z, -1, SpotlightManager.MODE_WORLD,
                        yaw, pitch, color, range, angle, intensity, spin, flicker, beam, beamAlpha, v);
            }
        }
    }

    public record UpdateSpotlight(
            Expression idExpr,
            String prop,
            Expression valueExpr,
            @Nullable Expression secondExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            String id = txt(idExpr, ctx, "");
            if (id.isEmpty()) return;
            switch (prop) {
                case "color" -> {
                    int rgb = parseColorRgb(valueExpr, ctx, 0xFFF4D6);
                    SpotlightManager.update(ctx.server(), id, e -> e.withColor(rgb));
                }
                case "range", "distance" -> {
                    float r = (float) num(valueExpr, ctx, 18.0);
                    SpotlightManager.update(ctx.server(), id, e -> e.withRange(r));
                }
                case "angle", "fov" -> {
                    float a = (float) num(valueExpr, ctx, 45.0);
                    SpotlightManager.update(ctx.server(), id, e -> e.withAngle(a));
                }
                case "intensity", "brightness" -> {
                    float in = (float) num(valueExpr, ctx, 1.2);
                    SpotlightManager.update(ctx.server(), id, e -> e.withIntensity(in));
                }
                case "spin", "rotate" -> {
                    float sp = (float) num(valueExpr, ctx, 0.0);
                    SpotlightManager.update(ctx.server(), id, e -> e.withSpin(sp));
                }
                case "flicker" -> {
                    float fl = (float) num(valueExpr, ctx, 0.0);
                    SpotlightManager.update(ctx.server(), id, e -> e.withFlicker(fl));
                }
                case "beam" -> {
                    String s = txt(valueExpr, ctx, "true").toLowerCase(Locale.ROOT);
                    boolean on = !s.equals("false") && !s.equals("off") && !s.equals("0") && !s.equals("no");
                    float alpha = secondExpr != null ? (float) num(secondExpr, ctx, 0.16) : 0.16f;
                    SpotlightManager.update(ctx.server(), id, e -> e.withBeam(on, secondExpr != null ? alpha : e.beamAlpha()));
                }
                case "facing", "direction" -> {
                    float yaw = (float) num(valueExpr, ctx, 0.0);
                    float pitch = (float) num(secondExpr, ctx, 0.0);
                    SpotlightManager.update(ctx.server(), id, e -> e.withFacing(yaw, pitch));
                }
            }
        }
    }

    public record MoveSpotlight(
            Expression idExpr,
            @Nullable Expression locExpr,
            @Nullable Expression xExpr,
            @Nullable Expression yExpr,
            @Nullable Expression zExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            String id = txt(idExpr, ctx, "");
            if (id.isEmpty()) return;
            ServerLevel level = levelOf(ctx);
            double x, y, z;
            ScriptLocation loc = evalLocation(locExpr, ctx);
            if (loc != null) {
                level = Places.level(ctx.server(), loc);
                x = loc.x();
                y = loc.y();
                z = loc.z();
            } else {
                x = num(xExpr, ctx, 0.0);
                y = num(yExpr, ctx, 64.0);
                z = num(zExpr, ctx, 0.0);
            }
            String wk = level.dimension().location().toString();
            SpotlightManager.update(ctx.server(), id, e -> e.withWorldPos(wk, x, y, z));
        }
    }

    public record RemoveSpotlight(Expression idExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            SpotlightManager.remove(ctx.server(), txt(idExpr, ctx, ""));
        }
    }

    public record ClearSpotlights() implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            SpotlightManager.clearAll(ctx.server());
        }
    }

    public record SpotlightExistsCond(Expression idExpr, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            boolean ok = SpotlightManager.exists(txt(idExpr, ctx, ""));
            return negate != ok;
        }
    }

    public record SpotlightsExpr(boolean countOnly) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            return countOnly ? SpotlightManager.count() : String.join(", ", SpotlightManager.allIds());
        }
    }

    // =========================================================================
    // 2. МИРОВЫЕ ДЕКАЛИ / НАКЛЕЙКИ НА ПОВЕРХНОСТЯХ (DECAL)
    // =========================================================================

    public record PlaceDecal(
            @Nullable Expression idExpr,
            @Nullable Expression locExpr,
            @Nullable Expression xExpr,
            @Nullable Expression yExpr,
            @Nullable Expression zExpr,
            @Nullable Expression faceExpr,
            Expression textureExpr,
            @Nullable Expression widthExpr,
            @Nullable Expression heightExpr,
            @Nullable Expression rotationExpr,
            @Nullable Expression colorExpr,
            @Nullable Expression alphaExpr,
            boolean emissive,
            @Nullable Expression ttlSecExpr,
            boolean persistent,
            @Nullable Target viewerTarget
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            String tex = txt(textureExpr, ctx, "");
            if (tex.isEmpty()) return;

            ServerLevel level = levelOf(ctx);
            double x, y, z;
            ScriptLocation loc = evalLocation(locExpr, ctx);
            if (loc != null) {
                level = Places.level(ctx.server(), loc);
                x = loc.x();
                y = loc.y();
                z = loc.z();
            } else if (xExpr != null && yExpr != null && zExpr != null) {
                x = num(xExpr, ctx, 0.0);
                y = num(yExpr, ctx, 64.0);
                z = num(zExpr, ctx, 0.0);
            } else if (ctx.player() != null) {
                x = ctx.player().getX();
                y = ctx.player().getY();
                z = ctx.player().getZ();
            } else {
                return;
            }

            Direction fallbackFace = Direction.UP;
            String rayFace = ctx.placeholderOrNull("ray_face");
            if (rayFace != null && !rayFace.isEmpty() && !"<none>".equals(rayFace)) {
                fallbackFace = DecalManager.parseFace(rayFace, Direction.UP);
            }
            Direction face = faceExpr != null
                    ? DecalManager.parseFace(txt(faceExpr, ctx, ""), fallbackFace)
                    : fallbackFace;

            // Если передана целочисленная координата блока (например location of clicked-block),
            // аккуратно смещаем точку прямо на поверхность выбранной грани блока!
            boolean isBlockCenter = Math.abs(x - Math.floor(x) - 0.5) < 0.01
                    && Math.abs(y - Math.floor(y) - 0.5) < 0.01
                    && Math.abs(z - Math.floor(z) - 0.5) < 0.01;
            boolean isBlockCorner = Math.abs(x - Math.floor(x)) < 0.001
                    && Math.abs(y - Math.floor(y)) < 0.001
                    && Math.abs(z - Math.floor(z)) < 0.001;
            if (isBlockCorner) {
                x = Math.floor(x) + 0.5 + face.getStepX() * 0.5;
                y = Math.floor(y) + 0.5 + face.getStepY() * 0.5;
                z = Math.floor(z) + 0.5 + face.getStepZ() * 0.5;
            } else if (isBlockCenter) {
                x += face.getStepX() * 0.5;
                y += face.getStepY() * 0.5;
                z += face.getStepZ() * 0.5;
            }

            String id = idExpr != null ? txt(idExpr, ctx, "") : "";
            float w = (float) num(widthExpr, ctx, 1.0);
            float h = (float) num(heightExpr, ctx, w);
            float rot = (float) num(rotationExpr, ctx, 0.0);
            int rgb = parseColorRgb(colorExpr, ctx, 0xFFFFFF);
            float alpha = (float) num(alphaExpr, ctx, 1.0);
            long ttlMs = ttlSecExpr != null ? Math.max(0L, Math.round(num(ttlSecExpr, ctx, 0.0) * 1000.0)) : 0L;

            List<UUID> viewers = resolveViewers(viewerTarget, ctx);
            for (UUID v : viewers) {
                DecalManager.place(ctx.server(), id, level, x, y, z, face, tex, w, h, rot, rgb, alpha,
                        emissive, ttlMs, persistent, v);
            }
        }
    }

    public record RemoveDecal(Expression idExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            DecalManager.remove(ctx.server(), txt(idExpr, ctx, ""));
        }
    }

    public record RemoveDecalsInRadius(Expression radiusExpr, @Nullable Expression locExpr, @Nullable Target centerTarget) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            double r = num(radiusExpr, ctx, 5.0);
            if (r <= 0) return;
            ScriptLocation loc = evalLocation(locExpr, ctx);
            if (loc != null) {
                DecalManager.removeInRadius(ctx.server(), Places.level(ctx.server(), loc), loc.x(), loc.y(), loc.z(), r);
                return;
            }
            if (centerTarget != null) {
                for (ServerPlayer p : centerTarget.resolve(ctx)) {
                    DecalManager.removeInRadius(ctx.server(), p.serverLevel(), p.getX(), p.getY(), p.getZ(), r);
                }
            } else if (ctx.player() != null) {
                ServerPlayer p = ctx.player();
                DecalManager.removeInRadius(ctx.server(), p.serverLevel(), p.getX(), p.getY(), p.getZ(), r);
            }
        }
    }

    public record ClearDecals() implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            DecalManager.clearAll(ctx.server());
        }
    }

    public record DecalExistsCond(Expression idExpr, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            boolean ok = DecalManager.exists(txt(idExpr, ctx, ""));
            return negate != ok;
        }
    }

    public record DecalsExpr(boolean countOnly) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            return countOnly ? DecalManager.count() : String.join(", ", DecalManager.allIds());
        }
    }

    // =========================================================================
    // 3. ПАТРУЛЬНЫЙ ИИ ДЛЯ NPC И МОБОВ (AI / PATROL)
    // =========================================================================

    public record SetAiProfile(EntityTarget entities, Expression profileIdExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String prof = txt(profileIdExpr, ctx, "");
            if (prof.isEmpty()) return;
            for (Entity e : entities.resolve(ctx)) {
                if (e instanceof Mob mob) {
                    AiPatrolManager.setAiProfile(mob, prof);
                }
            }
        }
    }

    public record SetPatrol(EntityTarget entities, Expression patrolIdExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String pat = txt(patrolIdExpr, ctx, "");
            if (pat.isEmpty()) return;
            for (Entity e : entities.resolve(ctx)) {
                if (e instanceof Mob mob) {
                    AiPatrolManager.setPatrol(mob, pat);
                }
            }
        }
    }

    public record ClearAi(EntityTarget entities) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (Entity e : entities.resolve(ctx)) {
                if (e instanceof Mob mob) {
                    AiPatrolManager.clearAi(mob);
                }
            }
        }
    }

    public record SetAiState(EntityTarget entities, Expression stateExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            AiPatrolManager.AiState st = AiPatrolManager.AiState.byName(txt(stateExpr, ctx, ""));
            if (st == null) return;
            for (Entity e : entities.resolve(ctx)) {
                if (e instanceof Mob mob) {
                    AiPatrolManager.setState(mob, st);
                }
            }
        }
    }

    public record SetAiTarget(EntityTarget entities, @Nullable EntityTarget newTarget) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            LivingEntity tgt = null;
            if (newTarget != null) {
                Entity first = newTarget.first(ctx);
                if (first instanceof LivingEntity le) tgt = le;
            }
            for (Entity e : entities.resolve(ctx)) {
                if (e instanceof Mob mob) {
                    AiPatrolManager.setTarget(mob, tgt);
                }
            }
        }
    }

    public record InvestigateLocation(EntityTarget entities, @Nullable Expression locExpr,
                                      @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double x, y, z;
            ScriptLocation loc = evalLocation(locExpr, ctx);
            if (loc != null) {
                x = loc.x();
                y = loc.y();
                z = loc.z();
            } else {
                x = num(xExpr, ctx, 0.0);
                y = num(yExpr, ctx, 64.0);
                z = num(zExpr, ctx, 0.0);
            }
            for (Entity e : entities.resolve(ctx)) {
                if (e instanceof Mob mob) {
                    AiPatrolManager.investigateLocation(mob, x, y, z);
                }
            }
        }
    }

    public record NotifyAiSound(@Nullable Expression locExpr, @Nullable Expression xExpr,
                                @Nullable Expression yExpr, @Nullable Expression zExpr,
                                @Nullable Expression radiusExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            ServerLevel level = levelOf(ctx);
            double x, y, z;
            ScriptLocation loc = evalLocation(locExpr, ctx);
            if (loc != null) {
                level = Places.level(ctx.server(), loc);
                x = loc.x();
                y = loc.y();
                z = loc.z();
            } else if (xExpr != null && yExpr != null && zExpr != null) {
                x = num(xExpr, ctx, 0.0);
                y = num(yExpr, ctx, 64.0);
                z = num(zExpr, ctx, 0.0);
            } else if (ctx.player() != null) {
                x = ctx.player().getX();
                y = ctx.player().getY();
                z = ctx.player().getZ();
            } else {
                return;
            }
            double radius = num(radiusExpr, ctx, 14.0);
            AiPatrolManager.notifySound(level, x, y, z, radius);
        }
    }

    public record AddPatrolPoint(Expression patrolIdExpr, @Nullable Expression locExpr,
                                 @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                                 @Nullable Expression waitSecExpr, @Nullable Expression yawExpr,
                                 @Nullable Expression pitchExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            String id = txt(patrolIdExpr, ctx, "");
            if (id.isEmpty()) return;
            ServerLevel level = levelOf(ctx);
            double x, y, z;
            ScriptLocation loc = evalLocation(locExpr, ctx);
            if (loc != null) {
                level = Places.level(ctx.server(), loc);
                x = loc.x();
                y = loc.y();
                z = loc.z();
            } else {
                x = num(xExpr, ctx, 0.0);
                y = num(yExpr, ctx, 64.0);
                z = num(zExpr, ctx, 0.0);
            }
            int waitTicks = waitSecExpr != null ? Math.max(0, (int) Math.round(num(waitSecExpr, ctx, 0.0) * 20.0)) : 40;
            boolean hasLook = yawExpr != null;
            float yaw = (float) num(yawExpr, ctx, 0.0);
            float pitch = (float) num(pitchExpr, ctx, 0.0);
            AiPatrolManager.addPatrolPoint(ctx.server(), id, level.dimension().location().toString(),
                    x, y, z, waitTicks, yaw, pitch, hasLook);
        }
    }

    public record ClearPatrol(Expression patrolIdExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            AiPatrolManager.clearPatrol(ctx.server(), txt(patrolIdExpr, ctx, ""));
        }
    }

    public record AiQueryExpr(String kind, EntityTarget entities) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Entity e = entities.first(ctx);
            if (e == null) return "";
            return switch (kind) {
                case "state" -> AiPatrolManager.stateName(e);
                case "patrol" -> AiPatrolManager.patrolName(e);
                case "waypoint" -> AiPatrolManager.waypointNumber(e);
                case "target" -> {
                    LivingEntity t = AiPatrolManager.currentTarget(ctx.server(), e);
                    yield t == null ? "" : t.getName().getString();
                }
                default -> "";
            };
        }
    }

    public record AiCanSeeCond(EntityTarget observer, EntityTarget target,
                               @Nullable Expression rangeExpr, @Nullable Expression fovExpr, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            Entity obs = observer.first(ctx);
            Entity tgt = target.first(ctx);
            boolean sees = false;
            if (obs != null && tgt instanceof LivingEntity le) {
                double range = num(rangeExpr, ctx, 20.0);
                float fov = (float) num(fovExpr, ctx, 120.0);
                sees = AiPatrolManager.canEntitySee(obs, le, range, fov);
            }
            return negate != sees;
        }
    }

    public record AiHasAiCond(EntityTarget entities, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            Entity e = entities.first(ctx);
            boolean has = e != null && AiPatrolManager.hasActiveAi(e.getUUID());
            return negate != has;
        }
    }

    // =========================================================================
    // 4. КАСТОМНЫЕ GUI-ОВЕРЛЕИ ПОВЕРХ ВАНИЛЬНЫХ МЕНЮ
    // =========================================================================

    public record SetVanillaOverlay(
            Target target,
            String id,
            String menu,
            boolean persistent,
            List<ScreenElement> elements
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = target.resolve(ctx);
            if (players.isEmpty()) return;
            for (ServerPlayer player : players) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(player.getUUID()))
                        ? ctx : ctx.forTargetPlayer(player);
                List<ScreenElement> formatted = new ArrayList<>(elements.size());
                List<HudBinding> bindings = new ArrayList<>(elements.size());
                String resolvedId = pCtx.format(id);
                String resolvedMenu = MenuNames.normalize(pCtx.format(menu));
                boolean prevUi = pCtx.enterUiFormat();
                try {
                    var uiFmt = pCtx.uiFormatter(false);
                    for (int i = 0; i < elements.size(); i++) {
                        ScreenElement element = elements.get(i);
                        ScreenElement out = VariableLists.expand(element, pCtx).format(uiFmt);
                        formatted.add(out);
                        String eid = ScreenMeta.elementId(out);
                        String slotKey = eid.isEmpty() ? ("idx:" + i) : ("id:" + eid.toLowerCase(Locale.ROOT));
                        HudBinding b = HudBinding.captureScreenElement(slotKey, element, pCtx);
                        if (!b.isEmpty()) {
                            bindings.add(b);
                        }
                    }
                } finally {
                    pCtx.exitUiFormat(prevUi);
                }
                VanillaOverlayManager.setOverlay(player, resolvedId, resolvedMenu, persistent, formatted, bindings);
            }
        }
    }

    public record RemoveVanillaOverlay(Target target, Expression idExpr, @Nullable String menu) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = txt(idExpr, ctx, "");
            if (id.isEmpty()) return;
            for (ServerPlayer p : target.resolve(ctx)) {
                VanillaOverlayManager.removeOverlay(p, id, menu);
            }
        }
    }

    public record ClearVanillaOverlays(Target target, @Nullable String menu) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                if (menu == null || menu.isEmpty()) {
                    VanillaOverlayManager.clearAll(p);
                } else {
                    VanillaOverlayManager.clearMenu(p, menu);
                }
            }
        }
    }

    public record ActiveVanillaMenuExpr(Target target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            List<ServerPlayer> ps = target.resolve(ctx);
            if (ps.isEmpty()) return "none";
            String m = VanillaOverlayManager.activeVanillaMenu(ps.get(0));
            return m == null ? "none" : m;
        }
    }

    // =========================================================================
    // 5. КЛИЕНТСКИЙ LOOK-HUD И СОБЫТИЯ / УСЛОВИЯ / ВЫРАЖЕНИЯ ВЗГЛЯДА (v1.5.4)
    // =========================================================================

    public record CreateLookHud(
            Target target,
            String group,
            com.scriptcraft.hud.LookFilter filter,
            List<com.scriptcraft.hud.HudEntry> entries,
            @Nullable com.scriptcraft.screen.ScreenAnim groupAnim
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String owner = ctx.script() == null ? "" : ctx.script();
            for (ServerPlayer player : target.resolve(ctx)) {
                ExecutionContext pCtx = ctx.forTargetPlayer(player);
                String resolvedGroup = pCtx.format(group);
                com.scriptcraft.hud.LookFilter resolvedFilter = new com.scriptcraft.hud.LookFilter(
                        filter.kind(),
                        pCtx.format(filter.filter()),
                        filter.range(),
                        pCtx.format(filter.world()),
                        filter.locX(), filter.locY(), filter.locZ(),
                        filter.locRadius(), filter.aboveTarget(), filter.worldOffsetY()
                );
                com.scriptcraft.hud.LookManager.registerLookHud(
                        player, resolvedGroup, owner, resolvedFilter, entries, groupAnim, pCtx);
            }
        }
    }

    public record LookAtCond(
            Target target,
            String kind,
            @Nullable Expression filterExpr,
            @Nullable Expression locExpr,
            @Nullable Expression radExpr,
            boolean negate
    ) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            List<ServerPlayer> ps = target.resolve(ctx);
            if (ps.isEmpty()) return negate;
            ServerPlayer p = ps.get(0);
            var cur = com.scriptcraft.hud.LookManager.currentOf(p);
            boolean hit = false;
            if (cur != null && cur.kind != com.scriptcraft.hud.LookFilter.TARGET_NONE) {
                String fStr = filterExpr == null ? "" : txt(filterExpr, ctx, "");
                if (com.scriptcraft.hud.LookFilter.KIND_LOCATION.equals(kind) && locExpr != null) {
                    ScriptLocation sl = evalLocation(locExpr, ctx);
                    double rad = radExpr == null ? 1.5 : Math.max(0.25, num(radExpr, ctx, 1.5));
                    if (sl != null) {
                        var lf = com.scriptcraft.hud.LookFilter.location(sl.world(), sl.x(), sl.y(), sl.z(), rad, 32.0, false, Float.NaN);
                        hit = lf.matches(cur.kind, cur.targetId, cur.parentBlockId, cur.targetName,
                                cur.world, cur.hitX, cur.hitY, cur.hitZ, cur.distance);
                    }
                } else {
                    var lf = com.scriptcraft.hud.LookFilter.simple(kind, fStr, 32.0);
                    hit = lf.matches(cur.kind, cur.targetId, cur.parentBlockId, cur.targetName,
                            cur.world, cur.hitX, cur.hitY, cur.hitZ, cur.distance);
                }
            }
            return negate != hit;
        }
    }

    public record LookQueryExpr(String prop, Target target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            List<ServerPlayer> ps = target.resolve(ctx);
            if (ps.isEmpty()) return "";
            var cur = com.scriptcraft.hud.LookManager.currentOf(ps.get(0));
            if (cur == null || cur.kind == com.scriptcraft.hud.LookFilter.TARGET_NONE) {
                return "distance".equals(prop) || "hp".equals(prop) || "max_hp".equals(prop) ? 0.0 : "";
            }
            return switch (prop) {
                case "block" -> cur.blockId;
                case "parent_block" -> cur.parentBlockId.isEmpty() ? cur.blockId : cur.parentBlockId;
                case "entity" -> cur.entityUuid != null ? cur.entityUuid.toString() : "";
                case "player" -> cur.kind == com.scriptcraft.hud.LookFilter.TARGET_PLAYER ? cur.targetName : "";
                case "npc" -> cur.npcId;
                case "location" -> cur.locationEncoded();
                case "distance" -> cur.distance;
                case "type" -> cur.entityType.isEmpty() ? cur.targetId : cur.entityType;
                case "name" -> cur.targetName;
                case "kind" -> com.scriptcraft.hud.LookFilter.kindName(cur.kind);
                case "id" -> cur.targetId;
                case "facing" -> cur.facing;
                case "hp" -> cur.hp;
                case "max_hp" -> cur.maxHp;
                default -> cur.targetId;
            };
        }
    }

    private static List<UUID> resolveViewers(@Nullable Target viewerTarget, ExecutionContext ctx) {
        if (viewerTarget == null) {
            List<UUID> all = new ArrayList<>(1);
            all.add(null);
            return all;
        }
        List<ServerPlayer> ps = viewerTarget.resolve(ctx);
        List<UUID> out = new ArrayList<>(ps.size());
        for (ServerPlayer p : ps) {
            out.add(p.getUUID());
        }
        return out;
    }
}
