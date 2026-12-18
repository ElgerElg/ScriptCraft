package com.scriptcraft.script.runtime;

import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.ParticlePacket;
import com.scriptcraft.network.RegionAtmospherePacket;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.ParticleDefinition;
import com.scriptcraft.script.parser.PropDefinition;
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
 * Runtime-действия для возможностей ScriptCraft v1.4.4:
 * динамические экранные фильтры, движущиеся конструкции, кастомные VFX-частицы
 * и привязка переиспользуемых {@code define prop}.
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
                        0, -1f, 0, "inherit", -1L,
                        vig, vigCol, blur, grain, glitch, tintCol, tintAlpha, Math.max(0.05f, trans));
            }
            for (ServerPlayer sp : target.resolve(ctx)) {
                ModNetwork.sendTo(sp, pkt);
            }
        }
    }

    /** {@code create|move|rotate|place|remove structure "<id>" ...} */
    public record StructureAction(
            String mode, // create | move | rotate | place | remove
            Expression idExpr,
            @Nullable Expression p1Expr, @Nullable Expression p1x, @Nullable Expression p1y, @Nullable Expression p1z,
            @Nullable Expression p2Expr, @Nullable Expression p2x, @Nullable Expression p2y, @Nullable Expression p2z,
            @Nullable Expression anchorExpr, @Nullable Expression ax, @Nullable Expression ay, @Nullable Expression az,
            @Nullable Expression durationTicksExpr,
            @Nullable Expression angleExpr,
            @Nullable String axis,
            @Nullable String easing,
            boolean placeBack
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
                    double[] target = resolveVec3(ctx, p1Expr, p1x, p1y, p1z);
                    if (target != null && ctx.server() != null) {
                        int ticks = Math.max(1, (int) Math.round(num(durationTicksExpr, ctx, 20f)));
                        MovingStructureManager.move(ctx.server(), id, target[0], target[1], target[2], ticks, easing);
                    }
                }
                case "rotate" -> {
                    if (ctx.server() != null) {
                        float deg = num(angleExpr, ctx, 90f);
                        int ticks = Math.max(1, (int) Math.round(num(durationTicksExpr, ctx, 20f)));
                        MovingStructureManager.rotate(ctx.server(), id, deg, axis == null ? "y" : axis, ticks, easing);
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
            String mode, // burst | attach_entity | detach_entity | attach_block | detach_block | clear
            @Nullable Expression idExpr,
            @Nullable EntityTarget entityTarget,
            @Nullable Expression locExpr,
            @Nullable Expression bx, @Nullable Expression by, @Nullable Expression bz,
            @Nullable Expression boneExpr,
            @Nullable Expression countExpr,
            @Nullable Expression radiusExpr,
            @Nullable Expression colorStartExpr,
            @Nullable Expression colorEndExpr,
            @Nullable Expression scaleExpr
    ) implements Action {
        public CustomParticleAction(String mode, @Nullable Expression idExpr, @Nullable EntityTarget entityTarget,
                                    @Nullable Expression locExpr, @Nullable Expression bx, @Nullable Expression by,
                                    @Nullable Expression bz, @Nullable Expression boneExpr) {
            this(mode, idExpr, entityTarget, locExpr, bx, by, bz, boneExpr, null, null, null, null, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            if ("clear".equals(mode)) {
                ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), ParticlePacket.clear());
                return;
            }
            String id = idExpr == null ? "" : Expression.toText(idExpr.evaluate(ctx)).strip();
            switch (mode) {
                case "burst" -> {
                    ParticleDefinition base = ScriptLoader.getProgram().particle(id);
                    if (base == null) return;
                    ParticleDefinition def = applyOverrides(base, ctx);
                    int cnt = countExpr == null ? def.count() : Math.max(1, Math.min(256, Math.round(num(countExpr, ctx, def.count()))));
                    if (bx != null && by != null && bz != null) {
                        double[] pt = resolveVec3(ctx, null, bx, by, bz);
                        ServerLevel lvl = resolveLevel(ctx, null);
                        if (pt != null && lvl != null) {
                            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                                    ParticlePacket.burst(lvl.dimension().location().toString(), pt[0], pt[1], pt[2], cnt, def));
                        }
                    } else if (locExpr != null) {
                        double[] pt = resolveVec3(ctx, locExpr, null, null, null);
                        ServerLevel lvl = resolveLevel(ctx, locExpr);
                        if (pt != null && lvl != null) {
                            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                                    ParticlePacket.burst(lvl.dimension().location().toString(), pt[0], pt[1], pt[2], cnt, def));
                        }
                    } else if (entityTarget != null) {
                        for (Entity e : entityTarget.resolve(ctx)) {
                            if (e.level() instanceof ServerLevel sl) {
                                ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                                        ParticlePacket.burst(sl.dimension().location().toString(),
                                                e.getX(), e.getY() + Math.max(0.2, e.getBbHeight() * 0.55), e.getZ(), cnt, def));
                            }
                        }
                    } else if (ctx.player() != null) {
                        ServerPlayer sp = ctx.player();
                        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                                ParticlePacket.burst(sp.serverLevel().dimension().location().toString(),
                                        sp.getX(), sp.getY() + Math.max(0.2, sp.getBbHeight() * 0.55), sp.getZ(), cnt, def));
                    }
                }
                case "attach_entity" -> {
                    ParticleDefinition base = ScriptLoader.getProgram().particle(id);
                    if (base == null || entityTarget == null) return;
                    ParticleDefinition def = applyOverrides(base, ctx);
                    String bone = boneExpr == null ? def.attachBone() : Expression.toText(boneExpr.evaluate(ctx)).strip();
                    List<Entity> ents = entityTarget.resolve(ctx);
                    for (Entity e : ents) {
                        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                                ParticlePacket.attachEntity(e.getUUID(), bone, def));
                    }
                }
                case "detach_entity" -> {
                    if (entityTarget == null) return;
                    for (Entity e : entityTarget.resolve(ctx)) {
                        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                                ParticlePacket.detachEntity(e.getUUID(), id));
                    }
                }
                case "attach_block" -> {
                    ParticleDefinition base = ScriptLoader.getProgram().particle(id);
                    BlockPos pos = resolvePos(ctx, locExpr, bx, by, bz);
                    ServerLevel level = resolveLevel(ctx, locExpr);
                    if (base == null || pos == null || level == null) return;
                    ParticleDefinition def = applyOverrides(base, ctx);
                    ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), new ParticlePacket(
                            ParticlePacket.ATTACH_BLOCK, def.id(), level.dimension().location().toString(),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            false, new java.util.UUID(0L, 0L), def.count(), def.attachBone(), def));
                }
                case "detach_block" -> {
                    BlockPos pos = resolvePos(ctx, locExpr, bx, by, bz);
                    ServerLevel level = resolveLevel(ctx, locExpr);
                    if (pos == null || level == null) return;
                    ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), new ParticlePacket(
                            ParticlePacket.DETACH_BLOCK, id, level.dimension().location().toString(),
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            false, new java.util.UUID(0L, 0L), 0, "", null));
                }
            }
        }

        private ParticleDefinition applyOverrides(ParticleDefinition d, ExecutionContext ctx) {
            if (radiusExpr == null && colorStartExpr == null && colorEndExpr == null && scaleExpr == null) {
                return d;
            }
            float rad = radiusExpr == null ? d.radius() : num(radiusExpr, ctx, d.radius());
            int c1 = colorStartExpr == null ? d.colorStart()
                    : Effects.SpawnParticle.parseHexRgb(Expression.toText(colorStartExpr.evaluate(ctx)), d.colorStart());
            int c2 = colorEndExpr == null ? (colorStartExpr != null ? c1 : d.colorEnd())
                    : Effects.SpawnParticle.parseHexRgb(Expression.toText(colorEndExpr.evaluate(ctx)), d.colorEnd());
            float sMul = scaleExpr == null ? 1.0f : Math.max(0.1f, Math.min(8.0f, num(scaleExpr, ctx, 1.0f)));
            return new ParticleDefinition(d.id(), d.shape(), d.sprite(), d.count(), d.rate(), d.lifetime(),
                    rad, d.spread(), c1, c2, d.alphaStart(), d.alphaEnd(),
                    d.sizeStart() * sMul, d.sizeEnd() * sMul,
                    d.velX(), d.velY(), d.velZ(), d.gravity(), d.drag(), d.glow(), d.spin(), d.attachBone());
        }
    }

    /** {@code attach prop "<definedId>" to <target>} (или {@code to npc "<id>"}) */
    public record AttachPropRefAction(
            Expression propIdExpr,
            @Nullable Expression slotOverrideExpr,
            @Nullable EntityTarget entityTarget,
            @Nullable Expression npcTargetExpr
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String id = Expression.toText(propIdExpr.evaluate(ctx)).strip();
            PropDefinition def = ScriptLoader.getProgram().prop(id);
            if (def == null) return;
            String slot = slotOverrideExpr != null
                    ? Expression.toText(slotOverrideExpr.evaluate(ctx)).strip()
                    : def.id();
            PropManager.PropSpec spec = new PropManager.PropSpec(
                    slot, def.bone(), def.itemMode(), def.modelOrItem(), def.texture(), def.animation(),
                    def.ox(), def.oy(), def.oz(), def.rx(), def.ry(), def.rz(), def.scale());
            if (npcTargetExpr != null) {
                String npcId = Expression.toText(npcTargetExpr.evaluate(ctx)).strip();
                Entity npc = NpcManager.find(ctx.server(), npcId);
                if (npc != null) {
                    PropManager.attach(ctx.server(), npc.getUUID(), spec);
                }
                return;
            }
            if (entityTarget != null) {
                for (Entity e : entityTarget.resolve(ctx)) {
                    PropManager.attach(ctx.server(), e.getUUID(), spec);
                }
            } else if (ctx.player() != null) {
                PropManager.attach(ctx.server(), ctx.player().getUUID(), spec);
            }
        }
    }

    /** Вспомогательный перехват для Effects.SpawnParticle: если id объявлен через define particle — шлём VFX-пакет. */
    public static boolean trySpawnCustomParticle(ExecutionContext ctx, String rawId, ServerLevel level,
                                                 double x, double y, double z, @Nullable Integer countOverride) {
        ParticleDefinition def = ScriptLoader.getProgram().particle(rawId);
        if (def == null || level == null) return false;
        int cnt = countOverride == null ? def.count() : Math.max(1, Math.min(256, countOverride));
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                ParticlePacket.burst(level.dimension().location().toString(), x, y, z, cnt, def));
        return true;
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
