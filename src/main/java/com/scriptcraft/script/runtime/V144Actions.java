package com.scriptcraft.script.runtime;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.ParticlePacket;
import com.scriptcraft.network.RegionAtmospherePacket;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.ParticleDefinition;
import com.scriptcraft.world.MovingStructureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Runtime-действия для возможностей ScriptCraft v1.4.4+:
 * динамические экранные фильтры, движущиеся конструкции и кастомные VFX-частицы.
 */
public final class V144Actions {
    private V144Actions() {
    }

    /** {@code set screen filter for <player> ...} / {@code clear screen filter for <player> [over <sec>]} */
    public record ScreenFilterAction(
            Target target,
            boolean clear,
            @Nullable Expression fogColorExpr,
            @Nullable Expression fogStartExpr,
            @Nullable Expression fogEndExpr,
            @Nullable Expression vignetteExpr,
            @Nullable Expression vignetteColorExpr,
            @Nullable Expression blurExpr,
            @Nullable Expression grainExpr,
            @Nullable Expression glitchExpr,
            @Nullable Expression shakeExpr,
            @Nullable Expression swayExpr,
            @Nullable Expression pulseExpr,
            @Nullable Expression waveExpr,
            @Nullable Expression lightTintExpr,
            @Nullable Expression tintColorExpr,
            @Nullable Expression tintAlphaExpr,
            @Nullable Expression transitionExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float trans = num(transitionExpr, ctx, 0.5f);
            RegionAtmospherePacket pkt;
            if (clear) {
                pkt = RegionAtmospherePacket.clearFilter(trans);
            } else {
                int fogCol = color(fogColorExpr, ctx, 0);
                float fogStart = num(fogStartExpr, ctx, -1f);
                float fogEnd = num(fogEndExpr, ctx, -1f);
                float vig = num(vignetteExpr, ctx, 0f);
                int vigCol = color(vignetteColorExpr, ctx, 0xFF000000);
                float blur = num(blurExpr, ctx, 0f);
                float grain = num(grainExpr, ctx, 0f);
                float glitch = num(glitchExpr, ctx, 0f);
                int tintCol = color(tintColorExpr, ctx, 0);
                float tintAlpha = num(tintAlphaExpr, ctx, tintCol != 0 ? 0.25f : 0f);
                pkt = new RegionAtmospherePacket(
                        true, false,
                        fogCol, fogStart, fogEnd,
                        0, -1f, color(lightTintExpr, ctx, 0), "inherit", -1L,
                        vig, vigCol, blur, grain, glitch,
                        num(shakeExpr, ctx, 0f), num(swayExpr, ctx, 0f), num(pulseExpr, ctx, 0f), num(waveExpr, ctx, 0f),
                        tintCol, tintAlpha, Math.max(0.05f, trans));
            }
            for (ServerPlayer sp : target.resolve(ctx)) {
                ModNetwork.sendTo(sp, pkt);
            }
        }
    }

    /** {@code create|move|rotate|place|remove|stop structure "<id>" ...} */
    public record StructureAction(
            String mode, // create | move | rotate | place | remove | stop
            Expression idExpr,
            @Nullable Expression p1Expr, @Nullable Expression p1x, @Nullable Expression p1y, @Nullable Expression p1z,
            @Nullable Expression p2Expr, @Nullable Expression p2x, @Nullable Expression p2y, @Nullable Expression p2z,
            @Nullable Expression anchorExpr, @Nullable Expression ax, @Nullable Expression ay, @Nullable Expression az,
            @Nullable Expression durationTicksExpr,
            @Nullable Expression speedExpr,
            @Nullable Expression angleExpr,
            @Nullable String axis,
            @Nullable String easing,
            boolean placeBack,
            boolean relativeMove
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            if (id.isEmpty()) return;
            switch (mode) {
                case "create" -> {
                    BlockPos p1 = resolvePos(ctx, p1Expr, p1x, p1y, p1z);
                    BlockPos p2 = resolvePos(ctx, p2Expr, p2x, p2y, p2z);
                    BlockPos anc = (anchorExpr != null || (ax != null && ay != null && az != null))
                            ? resolvePos(ctx, anchorExpr, ax, ay, az) : null;
                    ServerLevel level = resolveLevel(ctx, p1Expr != null ? p1Expr : anchorExpr);
                    if (level != null && p1 != null && p2 != null) {
                        MovingStructureManager.create(level, id, p1, p2, anc);
                    }
                }
                case "move" -> {
                    MovingStructureManager.Structure st = MovingStructureManager.get(id);
                    if (st == null || ctx.server() == null) return;
                    double[] target;
                    if (relativeMove) {
                        double[] delta = resolveVec3RelativeTo(ctx, p1Expr, p1x, p1y, p1z, 0, 0, 0);
                        if (delta == null) return;
                        target = new double[]{st.curX + delta[0], st.curY + delta[1], st.curZ + delta[2]};
                    } else {
                        // ~ в move structure "id" to ~0 ~10 ~0 теперь отсчитывается от текущей позиции СТРУКТУРЫ!
                        target = resolveVec3RelativeTo(ctx, p1Expr, p1x, p1y, p1z, st.curX, st.curY, st.curZ);
                    }
                    if (target == null) return;
                    if (speedExpr != null) {
                        double spd = Math.max(0.05, num(speedExpr, ctx, 4.0f));
                        MovingStructureManager.moveBySpeed(ctx.server(), id, target[0], target[1], target[2], spd, easing, placeBack);
                    } else {
                        int ticks = Math.max(1, (int) Math.round(evalDurationTicks(durationTicksExpr, ctx, 20f)));
                        MovingStructureManager.move(ctx.server(), id, target[0], target[1], target[2], ticks, easing, placeBack);
                    }
                }
                case "rotate" -> {
                    if (ctx.server() != null) {
                        float deg = num(angleExpr, ctx, 90f);
                        int ticks;
                        if (speedExpr != null) {
                            double degPerSec = Math.max(1.0, num(speedExpr, ctx, 90f));
                            ticks = Math.max(1, (int) Math.round((Math.abs(deg) / degPerSec) * 20.0));
                        } else {
                            ticks = Math.max(1, (int) Math.round(evalDurationTicks(durationTicksExpr, ctx, 20f)));
                        }
                        MovingStructureManager.rotate(ctx.server(), id, deg, axis == null ? "y" : axis, ticks, easing, placeBack);
                    }
                }
                case "place" -> MovingStructureManager.remove(ctx.server(), id, true);
                case "remove" -> MovingStructureManager.remove(ctx.server(), id, placeBack);
                case "stop" -> MovingStructureManager.stop(ctx.server(), id);
            }
        }
    }

    /** {@code structure "<id>" is [not] moving} / {@code structure "<id>" exists} */
    public record StructureCheck(Expression idExpr, String mode, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            boolean ok = switch (mode) {
                case "moving" -> MovingStructureManager.isMoving(id);
                case "exists" -> MovingStructureManager.exists(id);
                default -> false;
            };
            return ok != negate;
        }
    }

    /**
     * Кастомные VFX-частицы из {@code define particle <id>:}:
     * {@code spawn vfx "<id>" [at <target|loc|x y z>] [count <N>] [radius <R>] [color <#HEX>] [color_end <#HEX>] [scale <S>]}
     * {@code attach vfx "<id>" to <entity|loc|x y z> [bone "<name>"]}
     * {@code stop vfx "<id>" on <entity|loc|x y z>}
     * {@code clear vfx}
     */
    public record CustomParticleAction(
            String mode, // play | burst | attach_entity | detach_entity | attach_block | detach_block | stop_instance | clear
            @Nullable Expression idExpr,
            @Nullable Expression instanceIdExpr,
            @Nullable EntityTarget entityTarget,
            @Nullable Expression locExpr,
            @Nullable Expression bx, @Nullable Expression by, @Nullable Expression bz,
            @Nullable Expression boneExpr,
            @Nullable String playModeOverride, // null | "once" | "loop" | "burst"
            @Nullable Expression durationExpr, // seconds
            @Nullable Expression offX, @Nullable Expression offY, @Nullable Expression offZ,
            @Nullable Expression offsetVecExpr,
            @Nullable EntityTarget destEntityTarget,
            @Nullable Expression destLocExpr,
            @Nullable Expression dx, @Nullable Expression dy, @Nullable Expression dz,
            @Nullable Expression countExpr,
            @Nullable Expression rateExpr,
            @Nullable Expression radiusExpr,
            @Nullable Expression colorStartExpr,
            @Nullable Expression colorEndExpr,
            @Nullable Expression scaleExpr,
            @Nullable Expression speedExpr,
            @Nullable Target listeners
    ) implements Action {
        public CustomParticleAction(String mode, @Nullable Expression idExpr, @Nullable EntityTarget entityTarget,
                                    @Nullable Expression locExpr, @Nullable Expression bx, @Nullable Expression by,
                                    @Nullable Expression bz, @Nullable Expression boneExpr) {
            this(mode, idExpr, null, entityTarget, locExpr, bx, by, bz, boneExpr,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            if ("clear".equals(mode)) {
                sendParticle(ctx, listeners, ParticlePacket.clear());
                return;
            }
            String id = idExpr == null ? "" : stripQuotes(Expression.toText(idExpr.evaluate(ctx)).strip());
            String instId = instanceIdExpr == null ? "" : stripQuotes(Expression.toText(instanceIdExpr.evaluate(ctx)).strip());

            if ("stop_instance".equals(mode)) {
                String want = !instId.isEmpty() ? instId : id;
                if (!want.isEmpty()) {
                    ParticleDefinition base = ScriptLoader.getProgram().particle(want);
                    String targetKey = base != null ? base.id() : want;
                    sendParticle(ctx, listeners, ParticlePacket.stopInstance(targetKey));
                    if (!targetKey.equalsIgnoreCase(want)) {
                        sendParticle(ctx, listeners, ParticlePacket.stopInstance(want));
                    }
                }
                return;
            }

            switch (mode) {
                case "play", "burst", "attach_entity", "attach_block" -> {
                    ParticleDefinition base = ScriptLoader.getProgram().particle(id);
                    if (base == null) {
                        com.scriptcraft.ScriptCraft.LOGGER.warn(
                                "[ScriptCraft] VFX '{}' not found in define particle (...) — check ID/namespace", id);
                        return;
                    }
                    ParticleDefinition def = applyOverrides(base, ctx);
                    int cnt = countExpr == null ? def.count() : Math.max(1, Math.min(256, Math.round(num(countExpr, ctx, def.count()))));
                    byte pm = resolvePlayModeByte(mode, playModeOverride, durationExpr != null);
                    float durSec = durationExpr == null ? -1f : Math.max(0f, num(durationExpr, ctx, -1f));
                    float[] off = resolveOffset(ctx, offX, offY, offZ, offsetVecExpr);
                    float spdMul = speedExpr == null ? 1.0f : Math.max(0.05f, Math.min(20f, num(speedExpr, ctx, 1.0f)));
                    String bone = boneExpr == null ? def.attachBone() : stripQuotes(Expression.toText(boneExpr.evaluate(ctx)).strip());

                    // Цель полёта (to <dest | entity | x y z>)
                    boolean hasTarget = false;
                    double tx = 0, ty = 0, tz = 0;
                    boolean hasTargetUuid = false;
                    java.util.UUID destUuid = ParticlePacket.ZERO_UUID;
                    if (dx != null && dy != null && dz != null) {
                        double[] pt = resolveVec3(ctx, null, dx, dy, dz);
                        if (pt != null) { hasTarget = true; tx = pt[0]; ty = pt[1]; tz = pt[2]; }
                    } else if (destLocExpr != null) {
                        double[] pt = resolveVec3(ctx, destLocExpr, null, null, null);
                        if (pt != null) { hasTarget = true; tx = pt[0]; ty = pt[1]; tz = pt[2]; }
                    } else if (destEntityTarget != null) {
                        ScriptLocation namedDest = tryDecodeNamedLocation(destEntityTarget, ctx);
                        if (namedDest != null) {
                            hasTarget = true; tx = namedDest.x(); ty = namedDest.y(); tz = namedDest.z();
                        } else {
                            List<Entity> dests = destEntityTarget.resolve(ctx);
                            if (!dests.isEmpty()) {
                                Entity de = dests.get(0);
                                hasTarget = true;
                                tx = de.getX(); ty = de.getY() + Math.max(0.2, de.getBbHeight() * 0.55); tz = de.getZ();
                                hasTargetUuid = true;
                                destUuid = de.getUUID();
                            }
                        }
                    }

                    // Якорь спавна: координаты -> локация -> {loc} в Target.Named -> сущности -> сам игрок
                    if (bx != null && by != null && bz != null) {
                        double[] pt = resolveVec3(ctx, null, bx, by, bz);
                        ServerLevel lvl = resolveLevel(ctx, null);
                        if (pt != null && lvl != null) {
                            int act = "attach_block".equals(mode) ? ParticlePacket.ATTACH_BLOCK : ParticlePacket.PLAY_WORLD;
                            sendParticle(ctx, listeners, new ParticlePacket(
                                    act, def.id(), instId, lvl.dimension().location().toString(),
                                    pt[0], pt[1], pt[2], false, ParticlePacket.ZERO_UUID, cnt, bone,
                                    pm, durSec, off[0], off[1], off[2],
                                    hasTarget, tx, ty, tz, hasTargetUuid, destUuid, spdMul, def));
                        }
                        return;
                    }
                    if (locExpr != null) {
                        double[] pt = resolveVec3(ctx, locExpr, null, null, null);
                        ServerLevel lvl = resolveLevel(ctx, locExpr);
                        if (pt != null && lvl != null) {
                            int act = "attach_block".equals(mode) ? ParticlePacket.ATTACH_BLOCK : ParticlePacket.PLAY_WORLD;
                            sendParticle(ctx, listeners, new ParticlePacket(
                                    act, def.id(), instId, lvl.dimension().location().toString(),
                                    pt[0], pt[1], pt[2], false, ParticlePacket.ZERO_UUID, cnt, bone,
                                    pm, durSec, off[0], off[1], off[2],
                                    hasTarget, tx, ty, tz, hasTargetUuid, destUuid, spdMul, def));
                        }
                        return;
                    }
                    if (entityTarget != null) {
                        ScriptLocation namedOrigin = tryDecodeNamedLocation(entityTarget, ctx);
                        if (namedOrigin != null) {
                            ServerLevel lvl = Places.level(ctx.server(), namedOrigin);
                            if (lvl != null) {
                                int act = "attach_block".equals(mode) ? ParticlePacket.ATTACH_BLOCK : ParticlePacket.PLAY_WORLD;
                                sendParticle(ctx, listeners, new ParticlePacket(
                                        act, def.id(), instId, lvl.dimension().location().toString(),
                                        namedOrigin.x(), namedOrigin.y(), namedOrigin.z(), false, ParticlePacket.ZERO_UUID, cnt, bone,
                                        pm, durSec, off[0], off[1], off[2],
                                        hasTarget, tx, ty, tz, hasTargetUuid, destUuid, spdMul, def));
                            }
                            return;
                        }
                        boolean attachToEnt = "attach_entity".equals(mode) || !bone.isEmpty() || def.localSpace();
                        for (Entity e : entityTarget.resolve(ctx)) {
                            if (!(e.level() instanceof ServerLevel sl)) continue;
                            String dim = sl.dimension().location().toString();
                            if (attachToEnt) {
                                sendParticle(ctx, listeners, new ParticlePacket(
                                        ParticlePacket.ATTACH_ENTITY, def.id(), instId, dim,
                                        e.getX(), e.getY(), e.getZ(), true, e.getUUID(), cnt, bone,
                                        pm, durSec, off[0], off[1], off[2],
                                        hasTarget, tx, ty, tz, hasTargetUuid, destUuid, spdMul, def));
                            } else {
                                double py = e.getY() + Math.max(0.2, e.getBbHeight() * 0.55);
                                sendParticle(ctx, listeners, new ParticlePacket(
                                        ParticlePacket.PLAY_WORLD, def.id(), instId, dim,
                                        e.getX(), py, e.getZ(), false, ParticlePacket.ZERO_UUID, cnt, bone,
                                        pm, durSec, off[0], off[1], off[2],
                                        hasTarget, tx, ty, tz, hasTargetUuid, destUuid, spdMul, def));
                            }
                        }
                        return;
                    }
                    if (ctx.player() != null) {
                        ServerPlayer sp = ctx.player();
                        String dim = sp.serverLevel().dimension().location().toString();
                        boolean attachToEnt = "attach_entity".equals(mode) || !bone.isEmpty() || def.localSpace();
                        if (attachToEnt) {
                            sendParticle(ctx, listeners, new ParticlePacket(
                                    ParticlePacket.ATTACH_ENTITY, def.id(), instId, dim,
                                    sp.getX(), sp.getY(), sp.getZ(), true, sp.getUUID(), cnt, bone,
                                    pm, durSec, off[0], off[1], off[2],
                                    hasTarget, tx, ty, tz, hasTargetUuid, destUuid, spdMul, def));
                        } else {
                            sendParticle(ctx, listeners, new ParticlePacket(
                                    ParticlePacket.PLAY_WORLD, def.id(), instId, dim,
                                    sp.getX(), sp.getY() + Math.max(0.2, sp.getBbHeight() * 0.55), sp.getZ(),
                                    false, ParticlePacket.ZERO_UUID, cnt, bone,
                                    pm, durSec, off[0], off[1], off[2],
                                    hasTarget, tx, ty, tz, hasTargetUuid, destUuid, spdMul, def));
                        }
                    }
                }
                case "detach_entity" -> {
                    String targetId = "";
                    if (!id.isEmpty() && !"*".equals(id) && !"all".equalsIgnoreCase(id)) {
                        ParticleDefinition base = ScriptLoader.getProgram().particle(id);
                        targetId = base != null ? base.id() : id;
                    }
                    if (entityTarget != null) {
                        ScriptLocation namedOrigin = tryDecodeNamedLocation(entityTarget, ctx);
                        if (namedOrigin != null) {
                            ServerLevel lvl = Places.level(ctx.server(), namedOrigin);
                            if (lvl != null) {
                                sendParticle(ctx, listeners, new ParticlePacket(
                                        ParticlePacket.DETACH_BLOCK, targetId, "", lvl.dimension().location().toString(),
                                        namedOrigin.x(), namedOrigin.y(), namedOrigin.z(),
                                        false, ParticlePacket.ZERO_UUID, 0, "",
                                        ParticlePacket.MODE_AUTO, -1f, 0f, 0f, 0f,
                                        false, 0, 0, 0, false, ParticlePacket.ZERO_UUID, 1.0f, null));
                            }
                            return;
                        }
                        for (Entity e : entityTarget.resolve(ctx)) {
                            sendParticle(ctx, listeners, ParticlePacket.detachEntity(e.getUUID(), targetId));
                        }
                    } else if (!instId.isEmpty() || !targetId.isEmpty()) {
                        // stop vfx "my_laser" без указания цели — глушим именованный инстанс и/или все эмиттеры этого VFX ID
                        String key = !instId.isEmpty() ? instId : targetId;
                        sendParticle(ctx, listeners, ParticlePacket.stopInstance(key));
                        if (!id.isEmpty() && !id.equalsIgnoreCase(key)) {
                            sendParticle(ctx, listeners, ParticlePacket.stopInstance(id));
                        }
                    } else if (ctx.player() != null) {
                        sendParticle(ctx, listeners, ParticlePacket.detachEntity(ctx.player().getUUID(), ""));
                    }
                }
                case "detach_block" -> {
                    double[] pt = resolveVec3(ctx, locExpr, bx, by, bz);
                    ServerLevel level = resolveLevel(ctx, locExpr);
                    if (pt == null || level == null) return;
                    String targetId = "";
                    if (!id.isEmpty() && !"*".equals(id) && !"all".equalsIgnoreCase(id)) {
                        ParticleDefinition base = ScriptLoader.getProgram().particle(id);
                        targetId = base != null ? base.id() : id;
                    }
                    sendParticle(ctx, listeners, new ParticlePacket(
                            ParticlePacket.DETACH_BLOCK, targetId, "", level.dimension().location().toString(),
                            pt[0], pt[1], pt[2],
                            false, ParticlePacket.ZERO_UUID, 0, "",
                            ParticlePacket.MODE_AUTO, -1f, 0f, 0f, 0f,
                            false, 0, 0, 0, false, ParticlePacket.ZERO_UUID, 1.0f, null));
                }
            }
        }

        private ParticleDefinition applyOverrides(ParticleDefinition d, ExecutionContext ctx) {
            if (rateExpr == null && radiusExpr == null && colorStartExpr == null && colorEndExpr == null && scaleExpr == null) {
                return d;
            }
            float rate = rateExpr == null ? d.rate() : Math.max(0f, Math.min(120f, num(rateExpr, ctx, d.rate())));
            float rad = radiusExpr == null ? d.radius() : num(radiusExpr, ctx, d.radius());
            int c1 = colorStartExpr == null ? d.colorStart()
                    : Effects.SpawnParticle.parseHexRgb(Expression.toText(colorStartExpr.evaluate(ctx)), d.colorStart());
            int c2 = colorEndExpr == null ? (colorStartExpr != null ? c1 : d.colorEnd())
                    : Effects.SpawnParticle.parseHexRgb(Expression.toText(colorEndExpr.evaluate(ctx)), d.colorEnd());
            float sMul = scaleExpr == null ? 1.0f : Math.max(0.1f, Math.min(8.0f, num(scaleExpr, ctx, 1.0f)));
            return new ParticleDefinition(d.id(), d.shape(), d.sprite(), d.count(), rate, d.lifetime(),
                    rad, d.spread(), c1, c2, d.alphaStart(), d.alphaEnd(),
                    d.sizeStart() * sMul, d.sizeEnd() * sMul,
                    d.velX(), d.velY(), d.velZ(), d.gravity(), d.drag(), d.glow(), d.spin(), d.attachBone(),
                    d.playMode(), d.duration(), d.offX(), d.offY(), d.offZ(), d.localSpace());
        }

        private static byte resolvePlayModeByte(String mode, @Nullable String override, boolean hasExplicitDuration) {
            if (override != null && !override.isEmpty()) {
                return switch (override.toLowerCase(Locale.ROOT)) {
                    case "burst", "instant" -> ParticlePacket.MODE_BURST;
                    case "once" -> ParticlePacket.MODE_ONCE;
                    case "loop", "repeat" -> ParticlePacket.MODE_LOOP;
                    default -> ParticlePacket.MODE_AUTO;
                };
            }
            if ("attach_entity".equals(mode) || "attach_block".equals(mode)) {
                return hasExplicitDuration ? ParticlePacket.MODE_ONCE : ParticlePacket.MODE_LOOP;
            }
            if ("burst".equals(mode)) {
                return ParticlePacket.MODE_BURST;
            }
            return hasExplicitDuration ? ParticlePacket.MODE_ONCE : ParticlePacket.MODE_AUTO;
        }

        private static float[] resolveOffset(ExecutionContext ctx, @Nullable Expression ox, @Nullable Expression oy,
                                             @Nullable Expression oz, @Nullable Expression vecExpr) {
            float rx = 0f, ry = 0f, rz = 0f;
            if (vecExpr != null) {
                double[] v = ScriptLocation.decodeVec(vecExpr.evaluate(ctx));
                if (v != null && v.length >= 3) {
                    rx += (float) v[0]; ry += (float) v[1]; rz += (float) v[2];
                }
            }
            if (ox != null) rx += num(ox, ctx, 0f);
            if (oy != null) ry += num(oy, ctx, 0f);
            if (oz != null) rz += num(oz, ctx, 0f);
            return new float[]{rx, ry, rz};
        }

        @Nullable
        private static ScriptLocation tryDecodeNamedLocation(EntityTarget et, ExecutionContext ctx) {
            if (et instanceof EntityTarget.Players pl && pl.target() instanceof Target.Named named) {
                return ScriptLocation.decode(named.name().evaluate(ctx));
            }
            return null;
        }

        private static String stripQuotes(String s) {
            if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\""))
                    || (s.startsWith("'") && s.endsWith("'")))) {
                return s.substring(1, s.length() - 1).strip();
            }
            return s;
        }

        private static void sendParticle(ExecutionContext ctx, @Nullable Target listeners, ParticlePacket pkt) {
            if (listeners != null) {
                for (ServerPlayer sp : listeners.resolve(ctx)) {
                    ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), pkt);
                }
            } else {
                ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), pkt);
            }
        }
    }

    /** Вспомогательный перехват для Effects.SpawnParticle / SpawnParticleRing: если id объявлен через define particle — шлём VFX-пакет со всеми оверрайдами. */
    public static boolean trySpawnCustomParticle(ExecutionContext ctx, String rawId, ServerLevel level,
                                                 double x, double y, double z, @Nullable Integer countOverride) {
        return trySpawnCustomParticle(ctx, rawId, level, x, y, z, countOverride, null, null, null, null, null, null);
    }

    public static boolean trySpawnCustomParticle(ExecutionContext ctx, String rawId, ServerLevel level,
                                                 double x, double y, double z,
                                                 @Nullable Integer countOverride,
                                                 @Nullable Float radiusOverride,
                                                 @Nullable String colorStartOverride,
                                                 @Nullable String colorEndOverride,
                                                 @Nullable Float scaleOverride,
                                                 @Nullable Float speedOverride,
                                                 @Nullable Target listeners) {
        ParticleDefinition base = ScriptLoader.getProgram().particle(rawId);
        if (base == null || level == null) return false;
        ParticleDefinition def = base;
        if (radiusOverride != null || colorStartOverride != null || colorEndOverride != null || scaleOverride != null) {
            float rad = radiusOverride != null ? radiusOverride : base.radius();
            int c1 = (colorStartOverride != null && !colorStartOverride.isBlank())
                    ? Effects.SpawnParticle.parseHexRgb(colorStartOverride, base.colorStart()) : base.colorStart();
            int c2 = (colorEndOverride != null && !colorEndOverride.isBlank())
                    ? Effects.SpawnParticle.parseHexRgb(colorEndOverride, base.colorEnd())
                    : ((colorStartOverride != null && !colorStartOverride.isBlank()) ? c1 : base.colorEnd());
            float sMul = scaleOverride != null ? Math.max(0.1f, Math.min(8.0f, scaleOverride)) : 1.0f;
            def = new ParticleDefinition(base.id(), base.shape(), base.sprite(), base.count(), base.rate(), base.lifetime(),
                    rad, base.spread(), c1, c2, base.alphaStart(), base.alphaEnd(),
                    base.sizeStart() * sMul, base.sizeEnd() * sMul,
                    base.velX(), base.velY(), base.velZ(), base.gravity(), base.drag(), base.glow(), base.spin(), base.attachBone(),
                    base.playMode(), base.duration(), base.offX(), base.offY(), base.offZ(), base.localSpace());
        }
        int cnt = countOverride == null ? def.count() : Math.max(1, Math.min(256, countOverride));
        float spdMul = speedOverride == null ? 1.0f : Math.max(0.05f, Math.min(20.0f, speedOverride));
        ParticlePacket pkt = new ParticlePacket(
                ParticlePacket.PLAY_WORLD, def.id(), "", level.dimension().location().toString(),
                x, y, z, false, ParticlePacket.ZERO_UUID, cnt, def.attachBone(),
                ParticlePacket.MODE_AUTO, -1f, 0f, 0f, 0f,
                false, 0, 0, 0, false, ParticlePacket.ZERO_UUID, spdMul, def);
        if (listeners != null) {
            for (ServerPlayer sp : listeners.resolve(ctx)) {
                ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), pkt);
            }
        } else {
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), pkt);
        }
        return true;
    }

    private static float evalDurationTicks(@Nullable Expression e, ExecutionContext ctx, float fallback) {
        if (e == null) return fallback;
        Object v = e.evaluate(ctx);
        if (v instanceof Number n) return n.floatValue();
        String s = Expression.toText(v).strip().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return fallback;
        try {
            if (s.endsWith("ms")) return Float.parseFloat(s.substring(0, s.length() - 2).strip()) / 50f;
            if (s.endsWith("sec")) return Float.parseFloat(s.substring(0, s.length() - 3).strip()) * 20f;
            if (s.endsWith("s")) return Float.parseFloat(s.substring(0, s.length() - 1).strip()) * 20f;
            if (s.endsWith("t")) return Float.parseFloat(s.substring(0, s.length() - 1).strip());
            return Float.parseFloat(s);
        } catch (Exception ex) {
            return fallback;
        }
    }

    @Nullable
    private static double[] resolveVec3RelativeTo(ExecutionContext ctx, @Nullable Expression locExpr,
                                                  @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                                  double refX, double refY, double refZ) {
        if (x != null && y != null && z != null) {
            double px = Effects.SpawnParticle.evalCoord(x, ctx, refX);
            double py = Effects.SpawnParticle.evalCoord(y, ctx, refY);
            double pz = Effects.SpawnParticle.evalCoord(z, ctx, refZ);
            return new double[]{px, py, pz};
        }
        return resolveVec3(ctx, locExpr, x, y, z);
    }

    private static float num(@Nullable Expression e, ExecutionContext ctx, float fallback) {
        if (e == null) return fallback;
        Object v = e.evaluate(ctx);
        if (v instanceof Number n) return n.floatValue();
        try {
            return Float.parseFloat(Expression.toText(v).strip());
        } catch (Exception ex) {
            return fallback;
        }
    }

    private static int color(@Nullable Expression e, ExecutionContext ctx, int fallback) {
        if (e == null) return fallback;
        String s = Expression.toText(e.evaluate(ctx)).strip();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            long val = Long.parseLong(s, 16);
            if (s.length() <= 6) val |= 0xFF000000L;
            return (int) val;
        } catch (Exception ex) {
            return fallback;
        }
    }

    @Nullable
    private static BlockPos resolvePos(ExecutionContext ctx, @Nullable Expression locExpr,
                                       @Nullable Expression x, @Nullable Expression y, @Nullable Expression z) {
        double[] v = resolveVec3(ctx, locExpr, x, y, z);
        if (v == null) return null;
        return BlockPos.containing(Math.floor(v[0]), Math.floor(v[1]), Math.floor(v[2]));
    }

    @Nullable
    private static double[] resolveVec3(ExecutionContext ctx, @Nullable Expression locExpr,
                                        @Nullable Expression x, @Nullable Expression y, @Nullable Expression z) {
        if (x != null && y != null && z != null) {
            ServerPlayer ref = ctx.player();
            double px = Effects.SpawnParticle.evalCoord(x, ctx, ref != null ? ref.getX() : 0);
            double py = Effects.SpawnParticle.evalCoord(y, ctx, ref != null ? ref.getY() : 0);
            double pz = Effects.SpawnParticle.evalCoord(z, ctx, ref != null ? ref.getZ() : 0);
            return new double[]{px, py, pz};
        }
        if (locExpr != null) {
            Object v = locExpr.evaluate(ctx);
            ScriptLocation loc = ScriptLocation.decode(v);
            if (loc != null) return new double[]{loc.x(), loc.y(), loc.z()};
            double[] vec = ScriptLocation.decodeVec(v);
            if (vec != null && vec.length >= 3) return vec;
        }
        return null;
    }

    @Nullable
    private static ServerLevel resolveLevel(ExecutionContext ctx, @Nullable Expression locExpr) {
        if (locExpr != null) {
            ScriptLocation loc = ScriptLocation.decode(locExpr.evaluate(ctx));
            if (loc != null) {
                ServerLevel l = Places.level(ctx.server(), loc);
                if (l != null) return l;
            }
        }
        if (ctx.player() != null) return ctx.player().serverLevel();
        return ctx.server() != null ? ctx.server().overworld() : null;
    }
}
