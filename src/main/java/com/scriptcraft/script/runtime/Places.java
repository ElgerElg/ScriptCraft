package com.scriptcraft.script.runtime;

import com.scriptcraft.lang.Messages;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * Локация игрока, блока и сущности в прицеле, спавн.
 * Строка локации пишется в переменную и читается обратно через {@link ScriptLocation}.
 */
public final class Places {
    private Places() {
    }

    public static String tool(ServerPlayer player) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            return "minecraft:air";
        }
        return com.scriptcraft.registry.Bindings.Snapshot.logicalItemId(stack.getItem());
    }

    public static String ofPlayer(ServerPlayer player) {
        return new ScriptLocation(player.level().dimension().location().toString(),
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()).encode();
    }

    /** Id блока в прицеле. Сущность ближе — блока нет. */
    @Nullable
    public static String blockId(ServerPlayer viewer) {
        BlockHitResult hit = Look.sight(viewer).block();
        if (hit == null) {
            return null;
        }
        BlockState state = viewer.level().getBlockState(hit.getBlockPos());
        return com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(state.getBlock());
    }

    /** Id типа сущности в прицеле. */
    @Nullable
    public static String entityId(ServerPlayer viewer) {
        Entity entity = Look.sight(viewer).entity();
        if (entity == null) {
            return null;
        }
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        return key == null ? null : key.toString();
    }

    @Nullable
    public static String playerName(ServerPlayer viewer) {
        Entity entity = Look.sight(viewer).entity();
        return entity instanceof ServerPlayer player ? player.getGameProfile().getName() : null;
    }

    @Nullable
    public static String blockLocation(ServerPlayer viewer) {
        BlockHitResult hit = Look.sight(viewer).block();
        if (hit == null) {
            return null;
        }
        BlockPos pos = hit.getBlockPos();
        return new ScriptLocation(viewer.level().dimension().location().toString(),
                pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, viewer.getYRot(), viewer.getXRot()).encode();
    }

    @Nullable
    public static String entityLocation(ServerPlayer viewer) {
        Entity entity = Look.sight(viewer).entity();
        if (entity == null) {
            return null;
        }
        return new ScriptLocation(entity.level().dimension().location().toString(),
                entity.getX(), entity.getY(), entity.getZ(), entity.getYRot(), entity.getXRot()).encode();
    }

    /** Ближе сущность — её точка, иначе точка блока. */
    @Nullable
    public static String targetedLocation(ServerPlayer viewer) {
        String entity = entityLocation(viewer);
        return entity != null ? entity : blockLocation(viewer);
    }

    /** Точка возрождения игрока или общий спавн обычного мира. */
    public static String spawn(MinecraftServer server, @Nullable ServerPlayer player, boolean worldSpawn) {
        if (worldSpawn || player == null) {
            ServerLevel overworld = server.overworld();
            BlockPos pos = overworld.getSharedSpawnPos();
            return new ScriptLocation(overworld.dimension().location().toString(),
                    pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, overworld.getSharedSpawnAngle(), 0f).encode();
        }
        ResourceKey<Level> dim = player.getRespawnDimension();
        BlockPos bed = player.getRespawnPosition();
        ServerLevel level = server.getLevel(dim);
        if (bed == null || level == null) {
            return spawn(server, player, true);
        }
        return new ScriptLocation(level.dimension().location().toString(),
                bed.getX() + 0.5, bed.getY(), bed.getZ() + 0.5, player.getYRot(), player.getXRot()).encode();
    }

    /** {переменная} с локацией внутри цели-имени. Обычное имя игрока — null. */
    @Nullable
    public static ScriptLocation fromNamed(Target target, ExecutionContext ctx) {
        if (target instanceof Target.Named named) {
            return ScriptLocation.decode(named.name().evaluate(ctx));
        }
        return null;
    }

    public static ScriptLocation require(Expression expr, ExecutionContext ctx) {
        if (expr instanceof Expression.Look look) {
            if ("event-block".equals(look.kind()) || "loc-event-block".equals(look.kind())) {
                String eb = eventBlockLocation(ctx.player(), ctx);
                if (eb != null) return require(eb);
                if (ctx.player() != null) {
                    String bl = blockLocation(ctx.player());
                    if (bl != null) return require(bl);
                }
            } else if ("loop-block".equals(look.kind()) || "loc-loop-block".equals(look.kind())) {
                ScriptLocation lb = ctx.loopBlockLocation();
                if (lb != null) return lb;
            } else if ("loop-entity".equals(look.kind())) {
                Entity le = ctx.loopEntity();
                if (le != null) {
                    return new ScriptLocation(le.level().dimension().location().toString(),
                            le.getX(), le.getY(), le.getZ(), le.getYRot(), le.getXRot());
                }
            }
            ServerPlayer viewer = look.source() != null ? look.source().first(ctx) : ctx.player();
            if (viewer != null) {
                String enc = switch (look.kind()) {
                    case "block", "loc-block" -> {
                        String bl = blockLocation(viewer);
                        yield bl != null ? bl : eventBlockLocation(viewer, ctx);
                    }
                    case "entity", "loc-entity" -> entityLocation(viewer);
                    case "player", "loc-player" -> {
                        ServerPlayer looked = Target.Targeted.lookedAt(viewer);
                        yield looked == null ? null : ofPlayer(looked);
                    }
                    default -> targetedLocation(viewer);
                };
                if (enc != null) {
                    return require(enc);
                }
            }
        }
        if (expr instanceof Expression.EventValue ev) {
            ScriptLocation resolved = Expression.LocationOffset.resolveBaseLocation(ev, ctx);
            if (resolved != null) return resolved;
        }
        return require(expr.evaluate(ctx));
    }

    @Nullable
    public static String eventBlockLocation(@Nullable ServerPlayer viewer, ExecutionContext ctx) {
        String xs = ctx.expandPlaceholders("%x%");
        String ys = ctx.expandPlaceholders("%y%");
        String zs = ctx.expandPlaceholders("%z%");
        Double x = Expression.toNumber(xs);
        Double y = Expression.toNumber(ys);
        Double z = Expression.toNumber(zs);
        if (x != null && y != null && z != null) {
            String world = ctx.placeholder("world");
            if (world == null || world.isBlank() || "<none>".equals(world)) {
                world = viewer != null ? viewer.level().dimension().location().toString() : "minecraft:overworld";
            }
            float yaw = viewer != null ? viewer.getYRot() : 0f;
            float pitch = viewer != null ? viewer.getXRot() : 0f;
            return new ScriptLocation(world, x + 0.5, y, z + 0.5, yaw, pitch).encode();
        }
        return null;
    }

    /** Универсальное разрешение центра/локации из любого выражения (локация, блок события, loop-block, игрок, сущность). */
    @Nullable
    public static ScriptLocation tryResolveLocation(@Nullable Expression expr, ExecutionContext ctx) {
        if (expr == null) return null;
        if (expr instanceof Expression.Look look) {
            if ("event-block".equals(look.kind()) || "loc-event-block".equals(look.kind())) {
                String eb = eventBlockLocation(ctx.player(), ctx);
                if (eb != null) return ScriptLocation.decode(eb);
                if (ctx.player() != null) {
                    String bl = blockLocation(ctx.player());
                    if (bl != null) return ScriptLocation.decode(bl);
                }
                return null;
            }
            if ("loop-block".equals(look.kind()) || "loc-loop-block".equals(look.kind())) {
                return ctx.loopBlockLocation();
            }
            if ("loop-entity".equals(look.kind())) {
                Entity le = ctx.loopEntity();
                if (le != null) {
                    return new ScriptLocation(le.level().dimension().location().toString(),
                            le.getX(), le.getY(), le.getZ(), le.getYRot(), le.getXRot());
                }
                return null;
            }
        }
        return Expression.LocationOffset.resolveBaseLocation(expr, ctx);
    }

    public static ScriptLocation require(Object value) {
        ScriptLocation loc = ScriptLocation.decode(value);
        if (loc == null) {
            throw new ScriptRuntimeException(Messages.get("var.not_location", Expression.toText(value)));
        }
        return loc;
    }

    public static ServerLevel level(MinecraftServer server, ScriptLocation loc) {
        ResourceLocation id = ResourceLocation.tryParse(loc.world());
        if (id != null) {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.dimension().location().equals(id)) {
                    return level;
                }
            }
            for (ServerLevel level : server.getAllLevels()) {
                if (level.dimension().location().getPath().equalsIgnoreCase(id.getPath())) {
                    return level;
                }
            }
        }
        throw new ScriptRuntimeException(Messages.get("var.unknown_world", loc.world()));
    }

    public static void teleport(ServerPlayer player, ScriptLocation loc, MinecraftServer server) {
        teleport(player, loc, server, false);
    }

    public static void teleport(ServerPlayer player, ScriptLocation loc, MinecraftServer server, boolean keepBody) {
        player.teleportTo(level(server, loc), loc.x(), loc.y(), loc.z(), loc.yaw(), loc.pitch());
        if (!keepBody) {
            Effects.alignBodyRotation(player, loc.yaw());
        }
    }

    public static void drop(MinecraftServer server, ScriptLocation loc, ItemStack stack) {
        ServerLevel level = level(server, loc);
        level.addFreshEntity(new ItemEntity(level, loc.x(), loc.y(), loc.z(), stack));
    }
}
