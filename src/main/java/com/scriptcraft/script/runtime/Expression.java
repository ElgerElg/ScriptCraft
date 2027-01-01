package com.scriptcraft.script.runtime;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Значение в скрипте: число, текст, true/false, переменная {name},
 * свойство игрока (health of player) или random integer between A and B.
 * Результат: Double, String, Boolean или null (переменная не задана, игрока нет).
 */
@FunctionalInterface
public interface Expression {
    @Nullable
    Object evaluate(ExecutionContext ctx);

    /** Свойство игрока или сущности в духе Skript: player's world, health of victim, biome of player... */
    enum Prop {
        HEALTH, MAX_HEALTH, FOOD, SATURATION, LEVEL, XP, AIR, MAX_AIR, ABSORPTION,
        WALK_SPEED, FLY_SPEED, PING, X, Y, Z, YAW, PITCH, BODY_YAW, HEAD_YAW, GAMEMODE, WORLD, WORLD_NAME,
        NAME, DISPLAY_NAME, UUID, HELD, OFFHAND, HELMET, CHESTPLATE, LEGGINGS, BOOTS,
        SELECTED_SLOT, HOTBAR_SLOT, EMPTY_SLOTS, IP, LANGUAGE, ATTACK_COOLDOWN,
        FALL_DISTANCE, FIRE_TICKS, VELOCITY, SPEED, FACING, LOOK_VECTOR, EYE_LOCATION,
        CHUNK, LIGHT_LEVEL, BLOCK_LIGHT, SKY_LIGHT, BIOME, ARMOR, ENTITY_TYPE,
        SNEAKING, SPRINTING, WALKING, MOVING, SWIMMING, GLIDING, FLYING, ON_GROUND, SLEEPING,
        BLOCKING, BURNING, GLOWING, INVISIBLE, ALIVE, OP,
        LOCATION, ONLINE, SCREEN,
        SKIN, SKIN_MODEL, SKIN_GLOW, CAPE,
        SCALE, VISUAL_SCALE, VEHICLE, VEHICLE_SPEED, VEHICLE_DRIVER, VEHICLE_PASSENGERS, VEHICLE_SEAT, VEHICLE_SEAT_COUNT, VEHICLE_FREE_SEATS,
        REACH, STEP_HEIGHT, GRAVITY, PLAYER_ANIMATION, GEO_ANIMATION,
        DOWNLOAD_PERCENT, DOWNLOADED_FILES, REMAINING_DOWNLOAD_FILES, TOTAL_DOWNLOAD_FILES,
        CURRENT_DOWNLOAD_FILE, CURRENT_DOWNLOAD_FILE_NAME,
        DOWNLOADED_BYTES, TOTAL_DOWNLOAD_BYTES, REMAINING_DOWNLOAD_BYTES,
        DOWNLOADED_MB, TOTAL_DOWNLOAD_MB, REMAINING_DOWNLOAD_MB,
        RELOAD_PERCENT, RELOAD_SOURCE, DOWNLOADING_RESOURCES, RELOADING_RESOURCES, RESOURCES_READY
    }

    /** Число/логическое значение как есть. */
    record Literal(Object value) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            return value;
        }
    }

    /** Текст: плейсхолдеры, {переменные} и цвета подставляются при выполнении. */
    record Text(String raw) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            return ctx.format(raw);
        }
    }

    /** Ссылка на переменную {rawName}; внутри имени можно использовать %player% и т.п. */
    record Variable(String rawName) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            return ctx.getVariable(ctx.variableName(rawName));
        }
    }

    /** health of player / victim's health / player's world / number of all players. */
    record Property(Prop prop, @Nullable Target target, @Nullable EntityTarget entityTarget) implements Expression {
        public Property(Prop prop, @Nullable Target target) {
            this(prop, target, null);
        }

        public Property(Prop prop, EntityTarget entityTarget) {
            this(prop, null, entityTarget);
        }

        @Override
        public Object evaluate(ExecutionContext ctx) {
            if (prop == Prop.ONLINE) {
                return (double) ctx.server().getPlayerCount();
            }
            if (prop == Prop.NAME && target instanceof Target.Self && ctx.player() == null && ctx.source() != null) {
                return ctx.source().getTextName();
            }
            net.minecraft.world.entity.Entity e = null;
            if (entityTarget != null) {
                e = entityTarget.first(ctx);
            } else if (target != null) {
                e = target.first(ctx);
            }
            if (e == null) {
                if (target instanceof Target.Named named) {
                    Object raw = named.name().evaluate(ctx);
                    if (raw != null) {
                        ScriptLocation decodedLoc = ScriptLocation.decode(raw);
                        if (decodedLoc != null && isLocationProp(prop)) {
                            return evalLocationProp(prop, decodedLoc, ctx);
                        }
                        if (prop == Prop.UUID || prop == Prop.NAME || prop == Prop.SKIN || prop == Prop.SKIN_MODEL
                                || prop == Prop.SKIN_GLOW || prop == Prop.CAPE) {
                            OfflinePlayers.Ref ref = OfflinePlayers.parseOfflinePlayer(ctx.server(), toText(raw));
                            if (ref != null) {
                                if (prop == Prop.UUID) return ref.uuid().toString();
                                if (prop == Prop.NAME) return ref.name();
                                var sd = com.scriptcraft.skin.SkinManager.get(ref.uuid());
                                return switch (prop) {
                                    case SKIN -> sd.source().isEmpty() ? ref.name() : sd.source();
                                    case SKIN_MODEL -> sd.model();
                                    case SKIN_GLOW -> sd.glow();
                                    case CAPE -> sd.cape();
                                    default -> null;
                                };
                            }
                        }
                    }
                }
                return null;
            }
            ServerPlayer p = e instanceof ServerPlayer sp ? sp : null;
            net.minecraft.world.entity.LivingEntity le = e instanceof net.minecraft.world.entity.LivingEntity l ? l : null;
            return switch (prop) {
                case HEALTH -> le != null ? (double) le.getHealth() : null;
                case MAX_HEALTH -> le != null ? (double) le.getMaxHealth() : null;
                case FOOD -> p != null ? (double) p.getFoodData().getFoodLevel() : null;
                case SATURATION -> p != null ? (double) p.getFoodData().getSaturationLevel() : null;
                case LEVEL -> p != null ? (double) p.experienceLevel : null;
                case XP -> p != null ? (double) p.totalExperience : null;
                case AIR -> (double) Math.max(0, e.getAirSupply());
                case MAX_AIR -> (double) e.getMaxAirSupply();
                case ABSORPTION -> le != null ? (double) le.getAbsorptionAmount() : 0.0;
                case WALK_SPEED -> p != null ? (double) p.getAbilities().getWalkingSpeed()
                        : (le != null ? le.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) : null);
                case FLY_SPEED -> p != null ? (double) p.getAbilities().getFlyingSpeed() : null;
                case PING -> p != null ? (double) p.latency : null;
                case X -> e.getX();
                case Y -> e.getY();
                case Z -> e.getZ();
                case YAW -> (double) e.getYRot();
                case PITCH -> (double) e.getXRot();
                case BODY_YAW -> (double) (le != null ? le.yBodyRot : e.getYRot());
                case HEAD_YAW -> (double) e.getYHeadRot();
                case GAMEMODE -> p != null ? p.gameMode.getGameModeForPlayer().getName() : null;
                case WORLD -> e.level().dimension().location().toString();
                case WORLD_NAME -> e.level().dimension().location().getPath();
                case NAME -> p != null ? p.getGameProfile().getName() : e.getName().getString();
                case DISPLAY_NAME -> e.getDisplayName().getString();
                case UUID -> e.getStringUUID();
                case HELD -> le != null ? itemId(le.getMainHandItem()) : "minecraft:air";
                case OFFHAND -> le != null ? itemId(le.getOffhandItem()) : "minecraft:air";
                case HELMET -> le != null ? itemId(le.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)) : "minecraft:air";
                case CHESTPLATE -> le != null ? itemId(le.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST)) : "minecraft:air";
                case LEGGINGS -> le != null ? itemId(le.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS)) : "minecraft:air";
                case BOOTS -> le != null ? itemId(le.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET)) : "minecraft:air";
                case SELECTED_SLOT -> p != null ? (double) p.getInventory().selected : null;
                case HOTBAR_SLOT -> p != null ? (double) (p.getInventory().selected + 1) : null;
                case EMPTY_SLOTS -> {
                    if (p == null) yield null;
                    int empty = 0;
                    for (int s = 0; s < 36; s++) {
                        if (p.getInventory().getItem(s).isEmpty()) empty++;
                    }
                    yield (double) empty;
                }
                case IP -> p != null ? p.getIpAddress() : null;
                case LANGUAGE -> p != null ? p.getLanguage() : null;
                case ATTACK_COOLDOWN -> p != null ? (double) p.getAttackStrengthScale(0.5f) : null;
                case FALL_DISTANCE -> (double) e.fallDistance;
                case FIRE_TICKS -> (double) Math.max(0, e.getRemainingFireTicks());
                case VELOCITY -> {
                    var dm = e.getDeltaMovement();
                    yield ScriptLocation.encodeVec(dm.x, dm.y, dm.z);
                }
                case SPEED -> e.getDeltaMovement().horizontalDistance() * 20.0;
                case FACING -> e.getDirection().getName();
                case LOOK_VECTOR -> {
                    var lv = e.getViewVector(1.0f);
                    yield ScriptLocation.encodeVec(lv.x, lv.y, lv.z);
                }
                case EYE_LOCATION -> new ScriptLocation(e.level().dimension().location().toString(),
                        e.getX(), e.getEyeY(), e.getZ(), e.getYRot(), e.getXRot()).encode();
                case CHUNK -> (e.blockPosition().getX() >> 4) + ", " + (e.blockPosition().getZ() >> 4);
                case LIGHT_LEVEL -> (double) e.level().getMaxLocalRawBrightness(e.blockPosition());
                case BLOCK_LIGHT -> (double) e.level().getBrightness(net.minecraft.world.level.LightLayer.BLOCK, e.blockPosition());
                case SKY_LIGHT -> (double) e.level().getBrightness(net.minecraft.world.level.LightLayer.SKY, e.blockPosition());
                case BIOME -> e.level().getBiome(e.blockPosition()).unwrapKey()
                        .map(k -> k.location().toString()).orElse("minecraft:plains");
                case ARMOR -> le != null ? (double) le.getArmorValue() : 0.0;
                case ENTITY_TYPE -> {
                    if (e instanceof com.scriptcraft.entity.ScriptGeoEntity geo && !geo.getDefId().isEmpty()) {
                        yield geo.getDefId();
                    }
                    if (e instanceof com.scriptcraft.entity.ScriptFakeNpcEntity npc && !npc.getNpcId().isEmpty()) {
                        yield npc.getNpcId();
                    }
                    ResourceLocation rl = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
                    yield rl != null ? rl.toString() : e.getType().toShortString();
                }
                case SNEAKING -> e.isShiftKeyDown();
                case SPRINTING -> e.isSprinting();
                case WALKING -> com.scriptcraft.event.ServerEvents.isWalking(e);
                case MOVING -> com.scriptcraft.event.ServerEvents.isMoving(e);
                case SWIMMING -> e.isSwimming();
                case GLIDING -> le != null && le.isFallFlying();
                case FLYING -> p != null ? p.getAbilities().flying : !e.onGround();
                case ON_GROUND -> e.onGround();
                case SLEEPING -> le != null && le.isSleeping();
                case BLOCKING -> le != null && le.isBlocking();
                case BURNING -> e.isOnFire();
                case GLOWING -> e.isCurrentlyGlowing();
                case INVISIBLE -> e.isInvisible();
                case ALIVE -> e.isAlive();
                case OP -> p != null && p.hasPermissions(2);
                case LOCATION -> p != null ? Places.ofPlayer(p)
                        : new ScriptLocation(e.level().dimension().location().toString(),
                        e.getX(), e.getY(), e.getZ(), e.getYRot(), e.getXRot()).encode();
                case ONLINE -> (double) ctx.server().getPlayerCount();
                case SCREEN -> p != null ? com.scriptcraft.screen.ScreenManager.activeScreen(p) : null;
                case SKIN -> {
                    if (p != null) {
                        var sd = com.scriptcraft.skin.SkinManager.get(p.getUUID());
                        yield sd.source().isEmpty() ? p.getGameProfile().getName() : sd.source();
                    }
                    if (e instanceof com.scriptcraft.entity.ScriptFakeNpcEntity npc) {
                        yield npc.getSkinSource();
                    }
                    yield e.getName().getString();
                }
                case SKIN_MODEL -> {
                    if (p != null) yield com.scriptcraft.skin.SkinManager.get(p.getUUID()).model();
                    if (e instanceof com.scriptcraft.entity.ScriptFakeNpcEntity npc) yield npc.getModelStyle();
                    yield "auto";
                }
                case SKIN_GLOW -> {
                    if (p != null) yield com.scriptcraft.skin.SkinManager.get(p.getUUID()).glow();
                    if (e instanceof com.scriptcraft.entity.ScriptFakeNpcEntity npc) yield npc.getSkinGlow();
                    yield "";
                }
                case CAPE -> {
                    if (p != null) yield com.scriptcraft.skin.SkinManager.get(p.getUUID()).cape();
                    if (e instanceof com.scriptcraft.entity.ScriptFakeNpcEntity npc) yield npc.getSkinCape();
                    yield "";
                }
                case SCALE -> {
                    EntityScaleData d = EntityScaleManager.get(e);
                    yield (double) (d == null ? 1.0f : d.baseScale());
                }
                case VISUAL_SCALE -> (double) EntityScaleManager.visualScaleOf(e);
                case VEHICLE -> e.getVehicle() != null ? VehicleManager.logicalVehicleId(e.getVehicle()) : null;
                case VEHICLE_SPEED -> {
                    Entity targetVeh = e.getVehicle() != null ? e.getVehicle() : e;
                    yield VehicleManager.currentVehicleSpeed(targetVeh) * 20.0D;
                }
                case VEHICLE_DRIVER -> {
                    Entity veh = e.getVehicle() != null ? e.getVehicle() : e;
                    Entity drv = VehicleManager.getDriver(veh);
                    yield drv == null ? null : (drv instanceof ServerPlayer sp ? sp.getGameProfile().getName() : drv.getName().getString());
                }
                case VEHICLE_PASSENGERS -> {
                    Entity veh = e.getVehicle() != null ? e.getVehicle() : e;
                    java.util.List<String> names = new java.util.ArrayList<>();
                    for (Entity pass : veh.getPassengers()) {
                        names.add(pass instanceof ServerPlayer sp ? sp.getGameProfile().getName() : pass.getName().getString());
                    }
                    yield String.join(", ", names);
                }
                case VEHICLE_SEAT -> VehicleManager.seatNameOf(e);
                case VEHICLE_SEAT_COUNT -> (double) VehicleManager.seatCount(e.getVehicle() != null ? e.getVehicle() : e);
                case VEHICLE_FREE_SEATS -> (double) VehicleManager.freeSeatCount(e.getVehicle() != null ? e.getVehicle() : e);
                case REACH -> p != null ? p.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()) : null;
                case STEP_HEIGHT -> (double) e.getStepHeight();
                case GRAVITY -> le != null
                        ? le.getAttributeValue(net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get())
                        : (e.isNoGravity() ? 0.0D : 0.08D);
                case PLAYER_ANIMATION -> p != null
                        ? AnimationStateTracker.currentPlayerAnim(p.getUUID())
                        : "none";
                case GEO_ANIMATION -> AnimationStateTracker.currentGeoEntityAnim(e);
                case DOWNLOAD_PERCENT -> p != null ? ResourceStateTracker.get(p.getUUID()).downloadPercent() : 0.0;
                case DOWNLOADED_FILES -> p != null ? (double) ResourceStateTracker.get(p.getUUID()).downloadedFiles() : 0.0;
                case REMAINING_DOWNLOAD_FILES -> p != null ? (double) ResourceStateTracker.get(p.getUUID()).remainingFiles() : 0.0;
                case TOTAL_DOWNLOAD_FILES -> p != null ? (double) ResourceStateTracker.get(p.getUUID()).totalFiles() : 0.0;
                case CURRENT_DOWNLOAD_FILE -> p != null ? ResourceStateTracker.get(p.getUUID()).currentFile() : "";
                case CURRENT_DOWNLOAD_FILE_NAME -> p != null ? ResourceStateTracker.get(p.getUUID()).currentFileName() : "";
                case DOWNLOADED_BYTES -> p != null ? (double) ResourceStateTracker.get(p.getUUID()).downloadedBytes() : 0.0;
                case TOTAL_DOWNLOAD_BYTES -> p != null ? (double) ResourceStateTracker.get(p.getUUID()).totalBytes() : 0.0;
                case REMAINING_DOWNLOAD_BYTES -> p != null ? (double) ResourceStateTracker.get(p.getUUID()).remainingBytes() : 0.0;
                case DOWNLOADED_MB -> p != null ? ResourceStateTracker.get(p.getUUID()).downloadedMb() : 0.0;
                case TOTAL_DOWNLOAD_MB -> p != null ? ResourceStateTracker.get(p.getUUID()).totalMb() : 0.0;
                case REMAINING_DOWNLOAD_MB -> p != null ? ResourceStateTracker.get(p.getUUID()).remainingMb() : 0.0;
                case RELOAD_PERCENT -> p != null ? ResourceStateTracker.get(p.getUUID()).reloadPercent() : 0.0;
                case RELOAD_SOURCE -> p != null ? ResourceStateTracker.get(p.getUUID()).reloadSource() : "";
                case DOWNLOADING_RESOURCES -> p != null && ResourceStateTracker.get(p.getUUID()).downloading();
                case RELOADING_RESOURCES -> p != null && ResourceStateTracker.get(p.getUUID()).reloading();
                case RESOURCES_READY -> p != null && ResourceStateTracker.get(p.getUUID()).ready();
            };
        }

        static boolean isLocationProp(Prop prop) {
            return switch (prop) {
                case X, Y, Z, YAW, PITCH, WORLD, WORLD_NAME, BIOME, CHUNK, LIGHT_LEVEL, BLOCK_LIGHT, SKY_LIGHT, LOCATION -> true;
                default -> false;
            };
        }

        @Nullable
        static Object evalLocationProp(Prop prop, ScriptLocation loc, ExecutionContext ctx) {
            return switch (prop) {
                case X -> loc.x();
                case Y -> loc.y();
                case Z -> loc.z();
                case YAW -> (double) loc.yaw();
                case PITCH -> (double) loc.pitch();
                case LOCATION -> loc.encode();
                case WORLD -> loc.world();
                case WORLD_NAME -> {
                    int colon = loc.world().indexOf(':');
                    yield colon >= 0 ? loc.world().substring(colon + 1) : loc.world();
                }
                case CHUNK -> (((int) Math.floor(loc.x())) >> 4) + ", " + (((int) Math.floor(loc.z())) >> 4);
                case BIOME, LIGHT_LEVEL, BLOCK_LIGHT, SKY_LIGHT -> {
                    if (ctx.server() == null) yield null;
                    net.minecraft.server.level.ServerLevel lvl;
                    try {
                        lvl = Places.level(ctx.server(), loc);
                    } catch (RuntimeException ex) {
                        yield null;
                    }
                    net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(loc.x(), loc.y(), loc.z());
                    yield switch (prop) {
                        case BIOME -> lvl.getBiome(pos).unwrapKey()
                                .map(k -> k.location().toString()).orElse("minecraft:plains");
                        case LIGHT_LEVEL -> (double) lvl.getMaxLocalRawBrightness(pos);
                        case BLOCK_LIGHT -> (double) lvl.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos);
                        case SKY_LIGHT -> (double) lvl.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos);
                        default -> null;
                    };
                }
                default -> null;
            };
        }

        static String itemId(ItemStack stack) {
            if (stack.isEmpty()) {
                return "minecraft:air";
            }
            return com.scriptcraft.registry.Bindings.Snapshot.logicalItemId(stack.getItem());
        }
    }

    /** Свойство локации или блока: x/y/z/world/yaw/pitch/biome/chunk/light of loop-block | loop-location | event-block | {loc}. */
    record LocationProp(Prop prop, Expression locExpr) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ScriptLocation loc = LocationOffset.resolveBaseLocation(locExpr, ctx);
            if (loc == null) {
                return null;
            }
            return Property.evalLocationProp(prop, loc, ctx);
        }
    }

    /** random integer between A and B — целое от меньшего к большему, включительно. */
    record RandomInt(Expression min, Expression max) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            int[] bounds = integerBounds(min, max, ctx);
            if (bounds == null) {
                return null;
            }
            int lo = bounds[0];
            int hi = bounds[1];
            if (hi <= lo) {
                return (double) lo;
            }
            return (double) (lo + ctx.server().overworld().getRandom().nextInt(hi - lo + 1));
        }
    }

    /** Имя файла скрипта, чей код сейчас выполняется, без .sc. */
    record Script() implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            return ctx.scriptName();
        }
    }

    /** Свойства поводка: leash length/distance/holder/anchor of <entity>. */
    record LeashInfo(String kind, EntityTarget target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            net.minecraft.world.entity.Entity e = target.first(ctx);
            if (e == null) {
                return null;
            }
            return switch (kind) {
                case "length" -> LeashManager.maxLength(e);
                case "distance" -> LeashManager.currentDistance(ctx.server(), e);
                case "holder" -> LeashManager.holderDescription(ctx.server(), e);
                case "anchor" -> LeashManager.anchorLocation(ctx.server(), e);
                default -> null;
            };
        }
    }

    /** uuid of targeted entity / uuid of last spawned entity. */
    record EntityUuid(EntityTarget target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            net.minecraft.world.entity.Entity e = target.first(ctx);
            return e != null ? e.getStringUUID() : null;
        }
    }

    /**
     * Аргумент команды. index от 1 — arg-1. index 0 и type — первый аргумент этого типа
     * (player-argument и остальные).
     */
    record Arg(int index, @Nullable ArgType type) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            return type != null ? ctx.commandArgOfType(type) : ctx.commandArg(index);
        }
    }

    /**
     * targeted block / entity / player / location и location of targeted block|entity|player.
     * Нет цели — null.
     */
    record Look(String kind, @Nullable Target source) implements Expression {
        public Look(String kind) {
            this(kind, null);
        }

        @Override
        public Object evaluate(ExecutionContext ctx) {
            if ("event-block".equals(kind)) {
                String b = ctx.placeholder("block");
                if (!b.isEmpty()) return b;
                return ctx.player() != null ? Places.blockId(ctx.player()) : null;
            }
            if ("loc-event-block".equals(kind)) {
                String eb = Places.eventBlockLocation(ctx.player(), ctx);
                if (eb != null) return eb;
                return ctx.player() != null ? Places.blockLocation(ctx.player()) : null;
            }
            if ("loop-block".equals(kind)) {
                return ctx.loopBlockId();
            }
            if ("loc-loop-block".equals(kind)) {
                ScriptLocation lb = ctx.loopBlockLocation();
                return lb == null ? null : lb.encode();
            }
            if ("loop-entity".equals(kind)) {
                net.minecraft.world.entity.Entity le = ctx.loopEntity();
                return le == null ? null : le.getName().getString();
            }
            ServerPlayer viewer = source != null ? source.first(ctx) : ctx.player();
            if (viewer == null) {
                return null;
            }
            return switch (kind) {
                case "block" -> Places.blockId(viewer);
                case "entity" -> Places.entityId(viewer);
                case "player" -> Places.playerName(viewer);
                case "location" -> Places.targetedLocation(viewer);
                case "loc-block" -> {
                    String bl = Places.blockLocation(viewer);
                    yield bl != null ? bl : Places.eventBlockLocation(viewer, ctx);
                }
                case "loc-entity" -> Places.entityLocation(viewer);
                case "loc-player" -> {
                    ServerPlayer looked = Target.Targeted.lookedAt(viewer);
                    yield looked == null ? null : Places.ofPlayer(looked);
                }
                default -> null;
            };
        }
    }

    /**
     * location(x, y, z [, [world] "мир"] [, yaw, pitch]) и location at x, y, z [in [world] "мир"].
     * Если мир или углы не переданы — берутся у игрока из контекста (или overworld / 0, 0).
     */
    record LocationAt(Expression x, Expression y, Expression z,
                      @Nullable Expression world, @Nullable Expression yaw, @Nullable Expression pitch) implements Expression {
        public LocationAt(Expression x, Expression y, Expression z) {
            this(x, y, z, null, null, null);
        }

        @Override
        public Object evaluate(ExecutionContext ctx) {
            Double tx = toNumber(x.evaluate(ctx));
            Double ty = toNumber(y.evaluate(ctx));
            Double tz = toNumber(z.evaluate(ctx));
            if (tx == null || ty == null || tz == null) {
                return null;
            }
            ServerPlayer player = ctx.player();
            String worldName;
            if (world != null) {
                Object rawW = world.evaluate(ctx);
                String wText = rawW == null ? "" : toText(rawW).strip();
                worldName = wText.isEmpty() || wText.equals("<none>")
                        ? (player == null ? "minecraft:overworld" : player.level().dimension().location().toString())
                        : worldId(wText);
            } else {
                worldName = player == null
                        ? "minecraft:overworld"
                        : player.level().dimension().location().toString();
            }
            Double yw = yaw == null ? null : toNumber(yaw.evaluate(ctx));
            Double pt = pitch == null ? null : toNumber(pitch.evaluate(ctx));
            float fYaw = yw != null ? yw.floatValue() : (player == null ? 0f : player.getYRot());
            float fPitch = pt != null ? pt.floatValue() : (player == null ? 0f : player.getXRot());
            return new ScriptLocation(worldName, tx, ty, tz, fYaw, fPitch).encode();
        }
    }

    /** vector(x, y, z) — 3D-вектор смещения или скорости. */
    record Vec3Expr(Expression x, Expression y, Expression z) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Double vx = toNumber(x.evaluate(ctx));
            Double vy = toNumber(y.evaluate(ctx));
            Double vz = toNumber(z.evaluate(ctx));
            if (vx == null || vy == null || vz == null) {
                return null;
            }
            return ScriptLocation.encodeVec(vx, vy, vz);
        }
    }

    /**
     * Смещение локации на мировой ({@code ~~vector(dx, dy, dz)}) или локальный по взгляду
     * ({@code ^^^vector(вбок, вверх, вперёд)}) вектор.
     * Без базовой локации берётся локация игрока из контекста.
     */
    record LocationOffset(@Nullable Expression base, Expression vector, boolean subtract, boolean local) implements Expression {
        public LocationOffset(@Nullable Expression base, Expression vector) {
            this(base, vector, false, false);
        }

        public LocationOffset(@Nullable Expression base, Expression vector, boolean subtract) {
            this(base, vector, subtract, false);
        }

        @Override
        public Object evaluate(ExecutionContext ctx) {
            double[] vec = ScriptLocation.decodeVec(vector.evaluate(ctx));
            if (vec == null) {
                return null;
            }
            double dx = subtract ? -vec[0] : vec[0];
            double dy = subtract ? -vec[1] : vec[1];
            double dz = subtract ? -vec[2] : vec[2];
            ScriptLocation loc = resolveBaseLocation(base, ctx);
            if (loc == null) {
                return null;
            }
            if (local) {
                double[] worldDelta = localToWorldDelta(dx, dy, dz, loc.yaw(), loc.pitch());
                return loc.offset(worldDelta[0], worldDelta[1], worldDelta[2]).encode();
            }
            return loc.offset(dx, dy, dz).encode();
        }

        /**
         * Аналог ванильных локальных координат {@code ^side ^up ^forward} в Minecraft:
         * +X — влево от взгляда, +Y — локально вверх от взгляда, +Z — вперёд по лучу взгляда.
         */
        public static double[] localToWorldDelta(double side, double up, double forward, float yawDeg, float pitchDeg) {
            double yawRad = Math.toRadians(yawDeg);
            double pitchRad = Math.toRadians(pitchDeg);
            double sinY = Math.sin(yawRad);
            double cosY = Math.cos(yawRad);
            double sinP = Math.sin(pitchRad);
            double cosP = Math.cos(pitchRad);
            double fx = -sinY * cosP;
            double fy = -sinP;
            double fz = cosY * cosP;
            double ux = -sinY * sinP;
            double uy = cosP;
            double uz = cosY * sinP;
            double lx = cosY;
            double lz = sinY;
            return new double[]{
                    lx * side + ux * up + fx * forward,
                    uy * up + fy * forward,
                    lz * side + uz * up + fz * forward
            };
        }

        @Nullable
        static ScriptLocation resolveBaseLocation(@Nullable Expression base, ExecutionContext ctx) {
            if (base == null) {
                ServerPlayer self = ctx.player();
                return self == null
                        ? new ScriptLocation("minecraft:overworld", 0, 0, 0, 0f, 0f)
                        : ScriptLocation.decode(Places.ofPlayer(self));
            }
            if (base instanceof Look look) {
                if ("event-block".equals(look.kind()) || "loc-event-block".equals(look.kind())) {
                    String eb = Places.eventBlockLocation(ctx.player(), ctx);
                    if (eb != null) return ScriptLocation.decode(eb);
                    return ctx.player() != null ? ScriptLocation.decode(Places.blockLocation(ctx.player())) : null;
                }
                if ("loop-block".equals(look.kind()) || "loc-loop-block".equals(look.kind())) {
                    return ctx.loopBlockLocation();
                }
                if ("loop-entity".equals(look.kind())) {
                    net.minecraft.world.entity.Entity le = ctx.loopEntity();
                    return le == null ? null : new ScriptLocation(le.level().dimension().location().toString(),
                            le.getX(), le.getY(), le.getZ(), le.getYRot(), le.getXRot());
                }
                ServerPlayer viewer = look.source() != null ? look.source().first(ctx) : ctx.player();
                if (viewer == null) return null;
                String enc = switch (look.kind()) {
                    case "block", "loc-block" -> {
                        String bl = Places.blockLocation(viewer);
                        yield bl != null ? bl : Places.eventBlockLocation(viewer, ctx);
                    }
                    case "entity", "loc-entity" -> Places.entityLocation(viewer);
                    case "player", "loc-player" -> {
                        ServerPlayer looked = Target.Targeted.lookedAt(viewer);
                        yield looked == null ? null : Places.ofPlayer(looked);
                    }
                    default -> Places.targetedLocation(viewer);
                };
                return ScriptLocation.decode(enc);
            }
            if (base instanceof EventValue ev) {
                String k = ExecutionContext.normalizeLoopKey(ev.key());
                if (k.equals("loop-block") || k.equals("loop-location")) {
                    return ctx.loopBlockLocation();
                }
                if (k.startsWith("loop-block-")) {
                    String locEnc = ctx.placeholder("loop-location-" + k.substring("loop-block-".length()));
                    ScriptLocation dec = ScriptLocation.decode(locEnc);
                    if (dec != null) return dec;
                }
                if (k.equals("loop-entity")) {
                    net.minecraft.world.entity.Entity le = ctx.loopEntity();
                    if (le != null) {
                        return new ScriptLocation(le.level().dimension().location().toString(),
                                le.getX(), le.getY(), le.getZ(), le.getYRot(), le.getXRot());
                    }
                }
                if (k.startsWith("loop-entity-") && !k.startsWith("loop-entity-uuid") && ctx.server() != null) {
                    String uidStr = ctx.placeholder("loop-entity-uuid-" + k.substring("loop-entity-".length()));
                    if (!uidStr.isEmpty()) {
                        try {
                            net.minecraft.world.entity.Entity ent = LeashManager.findEntity(ctx.server(), java.util.UUID.fromString(uidStr), null);
                            if (ent != null) {
                                return new ScriptLocation(ent.level().dimension().location().toString(),
                                        ent.getX(), ent.getY(), ent.getZ(), ent.getYRot(), ent.getXRot());
                            }
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                }
            }
            Object evaluated = base.evaluate(ctx);
            ScriptLocation decoded = ScriptLocation.decode(evaluated);
            if (decoded != null) {
                return decoded;
            }
            if (evaluated instanceof ServerPlayer sp) {
                return ScriptLocation.decode(Places.ofPlayer(sp));
            }
            if (evaluated instanceof String name && !name.isBlank() && ctx.server() != null) {
                String clean = name.strip();
                ServerPlayer byName = ctx.server().getPlayerList().getPlayerByName(clean);
                if (byName != null) {
                    return ScriptLocation.decode(Places.ofPlayer(byName));
                }
                try {
                    java.util.UUID uuid = java.util.UUID.fromString(clean);
                    for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                        net.minecraft.world.entity.Entity ent = lvl.getEntity(uuid);
                        if (ent != null) {
                            return new ScriptLocation(lvl.dimension().location().toString(),
                                    ent.getX(), ent.getY(), ent.getZ(), ent.getYRot(), ent.getXRot());
                        }
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
            return null;
        }
    }

    /** npc "<id>" как базовая точка локации (например, npc "guard" ~~vector(0, 2, 0)). */
    record NpcLocation(Expression npcId) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String id = toText(npcId.evaluate(ctx)).strip();
            if (id.isEmpty() || ctx.server() == null) return "";
            var npc = NpcManager.find(ctx.server(), id);
            if (npc == null) return "";
            return new ScriptLocation(npc.level().dimension().location().toString(),
                    npc.getX(), npc.getY(), npc.getZ(), npc.getYRot(), npc.getXRot()).encode();
        }
    }

    /**
     * Локация перед или позади цели/сущности/локации:
     * {@code in front of <цель> [distance|by N]} / {@code behind <цель> [distance|by N]}.
     * Сохраняет yaw/pitch базовой цели, чтобы последующие действия и 3D-экраны сразу знали направление взгляда!
     */
    record RelativeFrontLocation(@Nullable EntityTarget entityTarget,
                                 @Nullable Expression baseLocation,
                                 @Nullable Expression distanceExpr,
                                 boolean behind,
                                 boolean eyeLevel) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            double dist = 1.5D;
            if (distanceExpr != null) {
                Double d = toNumber(distanceExpr.evaluate(ctx));
                if (d != null) {
                    dist = d;
                }
            }
            double signedForward = behind ? -dist : dist;
            if (entityTarget != null) {
                java.util.List<net.minecraft.world.entity.Entity> list = entityTarget.resolve(ctx);
                if (!list.isEmpty()) {
                    net.minecraft.world.entity.Entity e = list.get(0);
                    double baseY = eyeLevel ? e.getEyeY() : e.getY();
                    float yaw = e.getYRot();
                    float pitch = eyeLevel ? e.getXRot() : 0.0f;
                    double[] delta = LocationOffset.localToWorldDelta(0.0D, 0.0D, signedForward, yaw, pitch);
                    return new ScriptLocation(
                            e.level().dimension().location().toString(),
                            e.getX() + delta[0],
                            baseY + delta[1],
                            e.getZ() + delta[2],
                            yaw,
                            pitch
                    ).encode();
                }
            }
            ScriptLocation base = LocationOffset.resolveBaseLocation(baseLocation, ctx);
            if (base == null) {
                return null;
            }
            float pitch = eyeLevel ? base.pitch() : 0.0f;
            double[] delta = LocationOffset.localToWorldDelta(0.0D, 0.0D, signedForward, base.yaw(), pitch);
            return new ScriptLocation(
                    base.world(),
                    base.x() + delta[0],
                    base.y() + delta[1],
                    base.z() + delta[2],
                    base.yaw(),
                    base.pitch()
            ).encode();
        }
    }

    /** world "lobby" — идентификатор мира (minecraft:lobby). */
    record WorldRef(Expression name) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object raw = name.evaluate(ctx);
            if (raw == null) return null;
            String text = toText(raw).strip();
            return text.isEmpty() || text.equals("<none>") ? null : worldId(text);
        }
    }

    /** spawn of <цель> или world spawn. */
    record Spawn(@Nullable Target target, boolean worldSpawn) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ServerPlayer player = target == null ? ctx.player() : target.first(ctx);
            return Places.spawn(ctx.server(), player, worldSpawn);
        }
    }

    /** random number between A and B — дробное число в промежутке. */
    record RandomNum(Expression min, Expression max) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Double a = toNumber(min.evaluate(ctx));
            Double b = toNumber(max.evaluate(ctx));
            if (a == null || b == null) {
                return null;
            }
            double lo = Math.min(a, b);
            double hi = Math.max(a, b);
            return lo + ctx.server().overworld().getRandom().nextDouble() * (hi - lo);
        }
    }

    /**
     * Имя мира к виду minecraft:overworld / the_nether / the_end.
     * Принимает overworld, nether, the_end, minecraft:the_nether.
     */
    static String worldId(String raw) {
        String s = raw.strip().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) {
            s = s.substring("minecraft:".length());
        }
        return switch (s) {
            case "overworld", "world", "normal" -> "minecraft:overworld";
            case "nether", "the_nether" -> "minecraft:the_nether";
            case "end", "the_end" -> "minecraft:the_end";
            default -> raw.contains(":") ? raw.strip().toLowerCase(Locale.ROOT) : "minecraft:" + s;
        };
    }

    private static int[] integerBounds(Expression min, Expression max, ExecutionContext ctx) {
        Double a = toNumber(min.evaluate(ctx));
        Double b = toNumber(max.evaluate(ctx));
        if (a == null || b == null) {
            return null;
        }
        int lo = (int) Math.ceil(Math.min(a, b));
        int hi = (int) Math.floor(Math.max(a, b));
        return new int[] {lo, hi};
    }

    /** Представление списка {list::*}: текст — элементы через запятую, число — размер списка. */
    record VarListValue(String prefix, java.util.List<java.util.Map.Entry<String, Object>> entries) {
        public String formatDisplay() {
            if (entries == null || entries.isEmpty()) {
                return "<none>";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < entries.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(Expression.toText(entries.get(i).getValue()));
            }
            return sb.toString();
        }
    }

    /** element <N> of {list::*} — элемент по 1-базному номеру или по ключу. */
    record ListElementAt(String rawPattern, Expression indexExpr) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            Object idxVal = indexExpr.evaluate(ctx);
            if (idxVal == null) return null;
            java.util.List<java.util.Map.Entry<String, Object>> list = ctx.variableChildren(prefix);
            Double num = toNumber(idxVal);
            if (num != null) {
                int oneBased = (int) Math.round(num);
                if (oneBased >= 1 && oneBased <= list.size()) {
                    return list.get(oneBased - 1).getValue();
                }
            }
            String key = toText(idxVal);
            return ctx.getVariable(prefix + "::" + key);
        }
    }

    /** keys/indexes of {list::*} — список всех ключей/индексов. */
    record ListKeys(String rawPattern) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            java.util.List<java.util.Map.Entry<String, Object>> entries = ctx.variableChildren(prefix);
            java.util.List<java.util.Map.Entry<String, Object>> keyEntries = new java.util.ArrayList<>(entries.size());
            int idx = 1;
            for (java.util.Map.Entry<String, Object> e : entries) {
                keyEntries.add(java.util.Map.entry(Integer.toString(idx++), e.getKey()));
            }
            return new VarListValue(prefix, keyEntries);
        }
    }

    /** Пытается превратить значение в число (Double, ScriptTimespan -> секунды, или текст "12.5"). null — если это не число. */
    @Nullable
    static Double toNumber(@Nullable Object value) {
        if (value instanceof VarListValue vlv) {
            return (double) vlv.entries().size();
        }
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        Long tsMs = ScriptTimespan.decodeMillis(value);
        if (tsMs != null) {
            return tsMs / 1000.0;
        }
        if (value instanceof String s) {
            try {
                return Double.parseDouble(s.strip());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** Параметр текущей функции. Игрок здесь — его имя, локация — закодированная точка. */
    record Local(String name) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            if (!ctx.hasLocal(name)) {
                return null;
            }
            Object value = ctx.local(name);
            if (value instanceof ServerPlayer player) {
                return player.getGameProfile().getName();
            }
            return value;
        }
    }

    /** prefix/suffix/group/groups/meta of <цель>. Нет LuckPerms — null. */
    record LpValue(String kind, Target target, @Nullable Expression key) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String extra = key == null ? null : toText(key.evaluate(ctx));
            return LuckPermsLink.value(ctx, target, kind, extra);
        }
    }

    /** prefix/suffix/meta of group <группа>. Нет LuckPerms — null. */
    record LpGroupValue(String kind, Expression groupExpr, @Nullable Expression key) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String g = toText(groupExpr.evaluate(ctx)).strip();
            String extra = key == null ? null : toText(key.evaluate(ctx));
            return LuckPermsLink.groupValue(g, kind, extra);
        }
    }

    /** SNBT непустых слотов. Пустой инвентарь — []. */
    record InventoryNbt(Target target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            java.util.List<ServerPlayer> players = target.select(ctx);
            if (players.isEmpty()) {
                return "[]";
            }
            return InventoryItems.inventory(players.get(0));
        }
    }

    /** NBT одного слота. Пустой слот — &lt;none&gt;. */
    record SlotNbt(Target target, Expression slot, boolean hotbar, @Nullable Expression path) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            java.util.List<ServerPlayer> players = target.select(ctx);
            if (players.isEmpty()) {
                return "<none>";
            }
            ServerPlayer player = players.get(0);
            int index = Effects.inventorySlot(player, slot, hotbar, ctx);
            String extra = path == null ? null : toText(path.evaluate(ctx));
            if (extra != null && (extra.isBlank() || extra.equals("<none>"))) {
                extra = null;
            }
            return InventoryItems.slot(player, index, extra);
        }
    }

    /** Значение плейсхолдера события (clicked_entity, clicked_player, block и т.д.). Пусто -> null, чтобы работал is set. */
    record EventValue(String key) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String value = ctx.placeholder(key);
            return value == null || value.isEmpty() ? null : value;
        }
    }

    /**
     * Живой запрос привязки клавиши / кнопки мыши игрока (ванильной, модовой или define keybind):
     * mode: "display" (keybind "id"), "short" (short keybind "id"), "code" (keybind code "id"), "all" (all keybinds).
     */
    record KeybindQuery(String mode, @Nullable Expression idExpr, Target target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ServerPlayer sp = target == null ? ctx.player() : target.first(ctx);
            if ("all".equals(mode)) {
                return KeybindManager.allIds(sp);
            }
            String id = idExpr == null ? "" : toText(idExpr.evaluate(ctx)).strip();
            if (id.isEmpty() || "<none>".equals(id)) {
                return "code".equals(mode) ? "" : "-";
            }
            return switch (mode) {
                case "short" -> KeybindManager.shortName(sp, id);
                case "code" -> KeybindManager.code(sp, id);
                default -> KeybindManager.display(sp, id);
            };
        }
    }

    /** Арифметика: +, -, *, /, %, ^. Поддерживает также смещение локации на vector(...) и сложение векторов. */
    record MathBinary(Expression left, String op, Expression right) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object lv = left.evaluate(ctx);
            Object rv = right.evaluate(ctx);
            if ("+".equals(op) || "-".equals(op)) {
                Long lTs = ScriptTimespan.decodeMillis(lv);
                Long rTs = ScriptTimespan.decodeMillis(rv);
                if (lTs != null || rTs != null) {
                    if (lTs != null && rTs != null) {
                        return ScriptTimespan.encode("+".equals(op) ? lTs + rTs : lTs - rTs);
                    }
                    Double num = toNumber(lTs == null ? lv : rv);
                    if (num != null) {
                        if (lTs != null) {
                            long delta = Math.round(num * 1000.0);
                            return ScriptTimespan.encode("+".equals(op) ? lTs + delta : lTs - delta);
                        }
                        // Число (например, now) +/- timespan -> число в секундах
                        double sec = rTs / 1000.0;
                        return "+".equals(op) ? cleanAdd(num, sec) : cleanSub(num, sec);
                    }
                }
                double[] rVec = ScriptLocation.decodeVec(rv);
                if (rVec != null) {
                    ScriptLocation loc = ScriptLocation.decode(lv);
                    if (loc != null) {
                        double s = "-".equals(op) ? -1.0 : 1.0;
                        return loc.offset(rVec[0] * s, rVec[1] * s, rVec[2] * s).encode();
                    }
                    double[] lVec = ScriptLocation.decodeVec(lv);
                    if (lVec != null) {
                        double s = "-".equals(op) ? -1.0 : 1.0;
                        return ScriptLocation.encodeVec(lVec[0] + rVec[0] * s, lVec[1] + rVec[1] * s, lVec[2] + rVec[2] * s);
                    }
                }
            }
            if ("*".equals(op)) {
                Long lTs = ScriptTimespan.decodeMillis(lv);
                Long rTs = ScriptTimespan.decodeMillis(rv);
                if (lTs != null && rTs == null) {
                    Double factor = toNumber(rv);
                    if (factor != null) {
                        return ScriptTimespan.encode(Math.round(lTs * factor));
                    }
                } else if (rTs != null && lTs == null) {
                    Double factor = toNumber(lv);
                    if (factor != null) {
                        return ScriptTimespan.encode(Math.round(rTs * factor));
                    }
                }
                double[] lVec = ScriptLocation.decodeVec(lv);
                Double scale = toNumber(rv);
                if (lVec != null && scale != null) {
                    return ScriptLocation.encodeVec(lVec[0] * scale, lVec[1] * scale, lVec[2] * scale);
                }
            }
            if ("/".equals(op)) {
                Long lTs = ScriptTimespan.decodeMillis(lv);
                Long rTs = ScriptTimespan.decodeMillis(rv);
                if (lTs != null && rTs == null) {
                    Double div = toNumber(rv);
                    if (div != null && div != 0.0) {
                        return ScriptTimespan.encode(Math.round(lTs / div));
                    }
                }
            }
            Double a = toNumber(lv);
            Double b = toNumber(rv);
            if (a == null || b == null) {
                if ("+".equals(op) && (lv != null || rv != null)) {
                    return toText(lv) + toText(rv);
                }
                return null;
            }
            return switch (op) {
                case "+" -> cleanAdd(a, b);
                case "-" -> cleanSub(a, b);
                case "*" -> cleanMul(a, b);
                case "/" -> b == 0.0 ? 0.0 : a / b;
                case "%" -> b == 0.0 ? 0.0 : a % b;
                case "^", "pow" -> Math.pow(a, b);
                case "min" -> Math.min(a, b);
                case "max" -> Math.max(a, b);
                default -> null;
            };
        }
    }

    /** Унарные математические функции: round, floor, ceil, abs, sqrt, sin, cos, tan, neg. */
    record MathUnary(String op, Expression value) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Double a = toNumber(value.evaluate(ctx));
            if (a == null) {
                return null;
            }
            return switch (op) {
                case "round" -> (double) Math.round(a);
                case "floor" -> Math.floor(a);
                case "ceil" -> Math.ceil(a);
                case "abs" -> Math.abs(a);
                case "sqrt" -> a < 0 ? 0.0 : Math.sqrt(a);
                case "sin" -> Math.sin(a);
                case "cos" -> Math.cos(a);
                case "tan" -> Math.tan(a);
                case "neg" -> -a;
                default -> a;
            };
        }
    }

    /** clamp(v, lo, hi) — ограничить число диапазоном. */
    record MathClamp(Expression value, Expression min, Expression max) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Double v = toNumber(value.evaluate(ctx));
            Double lo = toNumber(min.evaluate(ctx));
            Double hi = toNumber(max.evaluate(ctx));
            if (v == null || lo == null || hi == null) {
                return null;
            }
            return Math.max(Math.min(lo, hi), Math.min(Math.max(lo, hi), v));
        }
    }

    /** random element out of {list::*} — случайный элемент списка. */
    record RandomElement(String rawList) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String resolved = ctx.variableName(rawList);
            if (!resolved.endsWith("::*")) {
                return null;
            }
            String prefix = resolved.substring(0, resolved.length() - 3);
            java.util.List<java.util.Map.Entry<String, Object>> entries = ctx.variableChildren(prefix);
            if (entries.isEmpty()) {
                return null;
            }
            int idx = ctx.server().overworld().getRandom().nextInt(entries.size());
            return entries.get(idx).getValue();
        }
    }

    /** size/count/amount/length of {list::*} */
    record ListSize(String rawList) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String resolved = ctx.variableName(rawList);
            String prefix = resolved.endsWith("::*") ? resolved.substring(0, resolved.length() - 3) : resolved;
            return (double) ctx.variableChildren(prefix).size();
        }
    }

    /** first/last element of {list::*} */
    record ListEdge(String rawList, boolean last) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String resolved = ctx.variableName(rawList);
            String prefix = resolved.endsWith("::*") ? resolved.substring(0, resolved.length() - 3) : resolved;
            java.util.List<java.util.Map.Entry<String, Object>> entries = ctx.variableChildren(prefix);
            if (entries.isEmpty()) {
                return null;
            }
            return entries.get(last ? entries.size() - 1 : 0).getValue();
        }
    }

    /** index of <val> in {list::*} */
    record ListIndexOf(Expression needle, String rawList) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String resolved = ctx.variableName(rawList);
            String prefix = resolved.endsWith("::*") ? resolved.substring(0, resolved.length() - 3) : resolved;
            Object want = needle.evaluate(ctx);
            Double wantNum = toNumber(want);
            String wantStr = toText(want);
            for (java.util.Map.Entry<String, Object> e : ctx.variableChildren(prefix)) {
                Double vNum = toNumber(e.getValue());
                if (wantNum != null && vNum != null) {
                    if (Double.compare(wantNum, vNum) == 0) return e.getKey();
                } else if (wantStr.equalsIgnoreCase(toText(e.getValue()))) {
                    return e.getKey();
                }
            }
            return null;
        }
    }

    /** join {list::*} with ", " */
    record ListJoin(String rawList, Expression sep) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String resolved = ctx.variableName(rawList);
            String prefix = resolved.endsWith("::*") ? resolved.substring(0, resolved.length() - 3) : resolved;
            String delim = toText(sep.evaluate(ctx));
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, Object> e : ctx.variableChildren(prefix)) {
                if (!sb.isEmpty()) sb.append(delim);
                sb.append(toText(e.getValue()));
            }
            return sb.toString();
        }
    }

    /** value of screen element "<id>" [of <target>] / screen value "<id>" [of <target>] */
    record ScreenControlValue(Expression id, @Nullable Target target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ServerPlayer p = target == null ? ctx.player() : target.first(ctx);
            if (p == null) {
                return null;
            }
            String elemId = toText(id.evaluate(ctx));
            return com.scriptcraft.screen.ScreenManager.controlValue(p, elemId);
        }
    }

    /** drag x/y of "<group_or_id>" [of <target>] / offset x/y of "<group_or_id>" [of <target>] */
    record DragOffset(Expression id, @Nullable Target target, boolean yAxis) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ServerPlayer p = target == null ? ctx.player() : target.first(ctx);
            if (p == null) {
                return 0.0;
            }
            String key = toText(id.evaluate(ctx));
            int val = yAxis
                    ? com.scriptcraft.screen.ScreenManager.dragOffsetY(p, key)
                    : com.scriptcraft.screen.ScreenManager.dragOffsetX(p, key);
            return (double) val;
        }
    }

    /** length of <текст> */
    record TextLength(Expression text) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object v = text.evaluate(ctx);
            if (v == null) {
                return 0.0;
            }
            return (double) toText(v).length();
        }
    }

    /** Строковые функции: lowercase, uppercase, trim, substring, replace. */
    record StringOp(String op, Expression text, @Nullable Expression a, @Nullable Expression b) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object raw = text.evaluate(ctx);
            String s = raw == null ? "" : toText(raw);
            return switch (op) {
                case "lowercase" -> s.toLowerCase(java.util.Locale.ROOT);
                case "uppercase" -> s.toUpperCase(java.util.Locale.ROOT);
                case "trim" -> s.strip();
                case "substring" -> {
                    int len = s.length();
                    if (len == 0) {
                        yield "";
                    }
                    Double fromNum = a == null ? 1.0 : toNumber(a.evaluate(ctx));
                    Double toNum = b == null ? (double) len : toNumber(b.evaluate(ctx));
                    int start = Math.max(0, Math.min(len, (fromNum == null ? 1 : (int) Math.round(fromNum)) - 1));
                    int end = Math.max(start, Math.min(len, toNum == null ? len : (int) Math.round(toNum)));
                    yield s.substring(start, end);
                }
                case "replace" -> {
                    String find = a == null ? "" : toText(a.evaluate(ctx));
                    String repl = b == null ? "" : toText(b.evaluate(ctx));
                    yield find.isEmpty() ? s : s.replace(find, repl);
                }
                default -> s;
            };
        }
    }

    /** Свойства предмета в руке/оффхенде/слоте/loop-item: name/lore/amount/durability/max_durability/custom_model_data. */
    record ItemProperty(String kind, @Nullable Target target, @Nullable Expression slot, boolean hotbar, boolean offhand, boolean fromLoopItem) implements Expression {
        public ItemProperty(String kind, Target target, @Nullable Expression slot, boolean hotbar, boolean offhand) {
            this(kind, target, slot, hotbar, offhand, false);
        }

        @Override
        public Object evaluate(ExecutionContext ctx) {
            ItemStack stack;
            if (fromLoopItem) {
                stack = ctx.loopItem() != null ? ctx.loopItem() : ItemStack.EMPTY;
            } else {
                ServerPlayer p = target == null ? ctx.player() : target.first(ctx);
                if (p == null) {
                    return null;
                }
                if (slot != null) {
                    int idx = Effects.inventorySlot(p, slot, hotbar, ctx);
                    stack = idx >= 0 && idx < p.getInventory().getContainerSize() ? p.getInventory().getItem(idx) : ItemStack.EMPTY;
                } else if (offhand) {
                    stack = p.getOffhandItem();
                } else {
                    stack = p.getMainHandItem();
                }
            }
            return switch (kind) {
                case "name" -> stack.isEmpty() ? "<none>" : stack.getHoverName().getString();
                case "lore" -> {
                    if (stack.isEmpty() || !stack.hasTag() || !stack.getTag().contains("display", 10)) {
                        yield "";
                    }
                    var disp = stack.getTag().getCompound("display");
                    if (!disp.contains("Lore", 9)) {
                        yield "";
                    }
                    var list = disp.getList("Lore", 8);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < list.size(); i++) {
                        if (i > 0) sb.append('\n');
                        String json = list.getString(i);
                        var comp = net.minecraft.network.chat.Component.Serializer.fromJson(json);
                        sb.append(comp != null ? comp.getString() : json);
                    }
                    yield sb.toString();
                }
                case "amount" -> (double) stack.getCount();
                case "durability" -> stack.isDamageableItem() ? (double) (stack.getMaxDamage() - stack.getDamageValue()) : 0.0;
                case "damage" -> stack.isDamageableItem() ? (double) stack.getDamageValue() : 0.0;
                case "max_durability" -> stack.isDamageableItem() ? (double) stack.getMaxDamage() : 0.0;
                case "custom_model_data" -> stack.hasTag() && stack.getTag().contains("CustomModelData", 99)
                        ? (double) stack.getTag().getInt("CustomModelData") : 0.0;
                case "id" -> Property.itemId(stack);
                default -> null;
            };
        }
    }

    /** amount of <item> in <target>'s inventory — общее количество предметов у игрока. */
    record InventoryCount(Expression itemExpr, Target target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ServerPlayer p = target == null ? ctx.player() : target.first(ctx);
            if (p == null) {
                return 0.0;
            }
            String want = toText(itemExpr.evaluate(ctx)).strip().toLowerCase(Locale.ROOT);
            if (want.isEmpty() || want.equals("<none>")) {
                return 0.0;
            }
            if (!want.contains(":")) {
                want = "minecraft:" + want;
            }
            int total = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack st = p.getInventory().getItem(i);
                if (!st.isEmpty()) {
                    String logical = Property.itemId(st).toLowerCase(Locale.ROOT);
                    ResourceLocation reg = ForgeRegistries.ITEMS.getKey(st.getItem());
                    if (logical.equals(want) || (reg != null && reg.toString().equals(want))
                            || logical.endsWith(":" + want.substring(want.indexOf(':') + 1))) {
                        total += st.getCount();
                    }
                }
            }
            return (double) total;
        }
    }

    /** Серверные и мировые показатели: tps, mspt, max players, online players, time, weather, difficulty, seed, now... */
    record ServerStat(String kind, @Nullable Expression worldExpr) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            var server = ctx.server();
            if (server == null) {
                return null;
            }
            return switch (kind) {
                case "tps" -> {
                    double ms = avgTickMs(server);
                    double tps = ms <= 0.0 ? 20.0 : Math.min(20.0, 1000.0 / ms);
                    yield Math.round(tps * 100.0) / 100.0;
                }
                case "mspt" -> Math.round(avgTickMs(server) * 100.0) / 100.0;
                case "max_players" -> (double) server.getMaxPlayers();
                case "online_players" -> {
                    StringBuilder sb = new StringBuilder();
                    for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                        if (!sb.isEmpty()) sb.append(", ");
                        sb.append(sp.getGameProfile().getName());
                    }
                    yield sb.toString();
                }
                case "motd" -> server.getMotd();
                case "server_resource_count" -> (double) com.scriptcraft.resources.ResourceIndex.entries().size();
                case "server_resource_size" -> Math.round((com.scriptcraft.resources.ResourceIndex.totalBytes() / (1024.0 * 1024.0)) * 100.0) / 100.0;
                case "now" -> (double) (System.currentTimeMillis() / 1000L);
                case "real_date", "real_time", "real_datetime", "real_fmt" -> {
                    String defPat = switch (kind) {
                        case "real_date" -> "dd.MM.yyyy";
                        case "real_time" -> "HH:mm:ss";
                        default -> "dd.MM.yyyy HH:mm:ss";
                    };
                    String pat = worldExpr != null ? toText(worldExpr.evaluate(ctx)).strip() : defPat;
                    if (pat.isEmpty() || "<none>".equals(pat)) pat = defPat;
                    try {
                        yield java.time.ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern(pat));
                    } catch (IllegalArgumentException e) {
                        yield java.time.ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern(defPat));
                    }
                }
                case "real_year" -> (double) java.time.LocalDate.now().getYear();
                case "real_month" -> (double) java.time.LocalDate.now().getMonthValue();
                case "real_day" -> (double) java.time.LocalDate.now().getDayOfMonth();
                case "real_hour" -> (double) java.time.LocalTime.now().getHour();
                case "real_minute" -> (double) java.time.LocalTime.now().getMinute();
                case "real_second" -> (double) java.time.LocalTime.now().getSecond();
                case "millis" -> (double) System.currentTimeMillis();
                case "time", "time_hhmm", "day", "weather", "difficulty", "seed" -> {
                    net.minecraft.server.level.ServerLevel lvl = resolveWorld(ctx, worldExpr);
                    if (lvl == null) yield null;
                    yield switch (kind) {
                        case "time" -> (double) (lvl.getDayTime() % 24000L);
                        case "time_hhmm" -> {
                            long dayTicks = (lvl.getDayTime() + 6000L) % 24000L;
                            if (dayTicks < 0) dayTicks += 24000L;
                            int hours = (int) (dayTicks / 1000L);
                            int mins = (int) ((dayTicks % 1000L) * 60L / 1000L);
                            yield String.format(Locale.ROOT, "%02d:%02d", hours, mins);
                        }
                        case "day" -> (double) (lvl.getDayTime() / 24000L);
                        case "weather" -> lvl.isThundering() ? "thunder" : (lvl.isRaining() ? "rain" : "clear");
                        case "difficulty" -> lvl.getDifficulty().getKey();
                        case "seed" -> Long.toString(lvl.getSeed());
                        default -> null;
                    };
                }
                default -> null;
            };
        }

        private static double avgTickMs(net.minecraft.server.MinecraftServer server) {
            long[] times = server.tickTimes;
            if (times == null || times.length == 0) return 0.0;
            long sum = 0L;
            for (long t : times) sum += t;
            return (sum / (double) times.length) * 1.0e-6;
        }

        @Nullable
        private static net.minecraft.server.level.ServerLevel resolveWorld(ExecutionContext ctx, @Nullable Expression worldExpr) {
            if (worldExpr == null) {
                return ctx.player() != null ? ctx.player().serverLevel() : ctx.server().overworld();
            }
            Object raw = worldExpr.evaluate(ctx);
            if (raw == null) return null;
            String wId = worldId(toText(raw));
            ResourceLocation rl = ResourceLocation.tryParse(wId);
            if (rl != null) {
                for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                    if (lvl.dimension().location().equals(rl)
                            || lvl.dimension().location().getPath().equalsIgnoreCase(rl.getPath())) {
                        return lvl;
                    }
                }
            }
            return null;
        }
    }

    /** distance between <A> and <B> — расстояние между двумя локациями/сущностями/игроками. */
    record DistanceBetween(Expression a, Expression b) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ScriptLocation la = LocationOffset.resolveBaseLocation(a, ctx);
            ScriptLocation lb = LocationOffset.resolveBaseLocation(b, ctx);
            if (la == null || lb == null) {
                return null;
            }
            if (!la.world().equalsIgnoreCase(lb.world())) {
                return null;
            }
            double dx = la.x() - lb.x();
            double dy = la.y() - lb.y();
            double dz = la.z() - lb.z();
            return Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz) * 100.0) / 100.0;
        }
    }

    /** block at <loc> / highest y at <loc> */
    record BlockAt(Expression locExpr, boolean highestY) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ScriptLocation loc = LocationOffset.resolveBaseLocation(locExpr, ctx);
            if (loc == null && ctx.player() != null) {
                String evEnc = Places.eventBlockLocation(ctx.player(), ctx);
                if (evEnc != null) {
                    loc = ScriptLocation.decode(evEnc);
                }
            }
            if (loc == null || ctx.server() == null) {
                return null;
            }
            net.minecraft.server.level.ServerLevel lvl;
            try {
                lvl = Places.level(ctx.server(), loc);
            } catch (RuntimeException e) {
                return null;
            }
            int bx = (int) Math.floor(loc.x());
            int by = (int) Math.floor(loc.y());
            int bz = (int) Math.floor(loc.z());
            if (highestY) {
                return (double) lvl.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            }
            var state = lvl.getBlockState(new net.minecraft.core.BlockPos(bx, by, bz));
            return com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(state.getBlock());
        }
    }

    /** camouflage|mimic of block at <loc> / redstone power of block at <loc> */
    record BlockStateInfo(Expression locExpr, String kind) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ScriptLocation loc = LocationOffset.resolveBaseLocation(locExpr, ctx);
            if (loc == null && ctx.player() != null) {
                String evEnc = Places.eventBlockLocation(ctx.player(), ctx);
                if (evEnc != null) {
                    loc = ScriptLocation.decode(evEnc);
                }
            }
            if (loc == null || ctx.server() == null) {
                return "redstone".equals(kind) ? 0.0 : "none";
            }
            net.minecraft.server.level.ServerLevel lvl;
            try {
                lvl = Places.level(ctx.server(), loc);
            } catch (RuntimeException e) {
                return "redstone".equals(kind) ? 0.0 : "none";
            }
            net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(loc.x(), loc.y(), loc.z());
            if ("parent_block".equals(kind)) {
                if (lvl.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptGeoColliderEntity collider) {
                    String pid = collider.parentBlockId();
                    if (pid != null && !pid.isBlank()) {
                        return pid;
                    }
                }
                var st = lvl.getBlockState(pos);
                return com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(st.getBlock());
            }
            if ("parent_location".equals(kind)) {
                net.minecraft.core.BlockPos pPos = pos;
                if (lvl.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptGeoColliderEntity collider
                        && collider.parentPos() != null) {
                    pPos = collider.parentPos();
                }
                return new ScriptLocation(lvl.dimension().location().toString(),
                        pPos.getX() + 0.5, pPos.getY(), pPos.getZ() + 0.5, 0f, 0f).encode();
            }
            if ("redstone".equals(kind)) {
                var st = lvl.getBlockState(pos);
                int sig = 0;
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                    sig = Math.max(sig, st.getSignal(lvl, pos, d));
                }
                return (double) sig;
            }
            if (lvl.getBlockEntity(pos) instanceof com.scriptcraft.registry.ScriptBlockEntity sbe && sbe.hasMimic()) {
                String primaryMimic = sbe.firstNonEmptyMimic();
                net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(primaryMimic);
                if (rl != null) {
                    net.minecraft.world.level.block.Block mb = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(rl);
                    if (mb != null) {
                        return com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(mb);
                    }
                }
                return primaryMimic;
            }
            return "none";
        }
    }

    /** facing|roll|properties|property <name> of targeted block / block at <loc>. */
    record BlockProperty(Expression locExpr, @Nullable Expression propNameExpr, @Nullable String fixedProp) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(locExpr, ctx);
            if (lp == null) {
                return "none";
            }
            String prop = fixedProp != null
                    ? fixedProp
                    : (propNameExpr != null ? toText(propNameExpr.evaluate(ctx)) : "properties");
            return BlockStateHelper.getPropertyValue(lp.level(), lp.pos(), prop);
        }
    }

    /** NBT у targeted entity/block/player, блока по локации (loop-block/event-block/block at), сущности (loop-entity/victim/...) или предмета. */
    record TargetNbt(String kind, @Nullable Expression path, @Nullable Target toolOwner, boolean offhand,
                     @Nullable Expression blockLoc, @Nullable EntityTarget entityTarget) implements Expression {
        public TargetNbt(String kind, @Nullable Expression path, @Nullable Target toolOwner, boolean offhand) {
            this(kind, path, toolOwner, offhand, null, null);
        }

        @Override
        public Object evaluate(ExecutionContext ctx) {
            String pStr = path == null ? "" : toText(path.evaluate(ctx)).strip();
            if (pStr.equals("<none>")) pStr = "";
            if ("loop-item".equals(kind)) {
                ItemStack st = ctx.loopItem();
                if (st == null || st.isEmpty()) return "<none>";
                return NbtAccess.format(st.getTag() == null ? new net.minecraft.nbt.CompoundTag() : st.getTag(), pStr);
            }
            if (blockLoc != null) {
                BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(blockLoc, ctx);
                if (lp == null) return "<none>";
                try {
                    return NbtAccess.readBlock(lp.level(), lp.pos(), pStr);
                } catch (RuntimeException e) {
                    return "<none>";
                }
            }
            if (entityTarget != null) {
                net.minecraft.world.entity.Entity e = entityTarget.first(ctx);
                if (e == null) return "<none>";
                try {
                    return NbtAccess.readEntity(e, pStr);
                } catch (RuntimeException ex) {
                    return "<none>";
                }
            }
            if ("tool".equals(kind)) {
                ServerPlayer p = toolOwner == null ? ctx.player() : toolOwner.first(ctx);
                if (p == null) return "<none>";
                ItemStack st = offhand ? p.getOffhandItem() : p.getMainHandItem();
                if (st.isEmpty()) return "<none>";
                return NbtAccess.format(st.getTag() == null ? new net.minecraft.nbt.CompoundTag() : st.getTag(), pStr);
            }
            ServerPlayer viewer = ctx.player();
            if (viewer == null) return "<none>";
            try {
                return NbtAccess.read(viewer, kind, pStr);
            } catch (RuntimeException e) {
                return "<none>";
            }
        }
    }

    /** <выражение> parsed as <тип> (player, offline player, integer, number, boolean, text, item, block, world). */
    record ParsedAs(Expression source, String kind) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object raw = source.evaluate(ctx);
            if (raw == null) {
                return null;
            }
            return switch (kind) {
                case "player" -> {
                    if (ctx.server() == null) {
                        yield null;
                    }
                    if (raw instanceof ServerPlayer sp) {
                        ServerPlayer live = ctx.server().getPlayerList().getPlayer(sp.getUUID());
                        yield live != null ? live.getGameProfile().getName() : null;
                    }
                    String clean = toText(raw).strip();
                    if (clean.isEmpty() || clean.equals("<none>")) {
                        yield null;
                    }
                    ServerPlayer byName = ctx.server().getPlayerList().getPlayerByName(clean);
                    if (byName != null) {
                        yield byName.getGameProfile().getName();
                    }
                    try {
                        ServerPlayer byId = ctx.server().getPlayerList().getPlayer(java.util.UUID.fromString(clean));
                        yield byId != null ? byId.getGameProfile().getName() : null;
                    } catch (IllegalArgumentException ignored) {
                        yield null;
                    }
                }
                case "offline_player" -> {
                    if (raw instanceof ServerPlayer sp) {
                        yield sp.getGameProfile().getName();
                    }
                    if (raw instanceof OfflinePlayers.Ref ref) {
                        yield ref.name();
                    }
                    OfflinePlayers.Ref ref = OfflinePlayers.parseOfflinePlayer(ctx.server(), toText(raw));
                    yield ref != null ? ref.name() : null;
                }
                case "integer" -> {
                    if (raw instanceof Number n) {
                        double d = n.doubleValue();
                        yield Double.isFinite(d) ? (double) n.longValue() : null;
                    }
                    String s = toText(raw).strip();
                    if (s.isEmpty() || s.equals("<none>")) {
                        yield null;
                    }
                    try {
                        yield (double) Long.parseLong(s);
                    } catch (NumberFormatException e) {
                        try {
                            double d = Double.parseDouble(s);
                            yield (Double.isFinite(d) && d == Math.rint(d)) ? d : null;
                        } catch (NumberFormatException e2) {
                            yield null;
                        }
                    }
                }
                case "number" -> toNumber(raw);
                case "boolean" -> {
                    if (raw instanceof Boolean b) {
                        yield b;
                    }
                    yield switch (toText(raw).strip().toLowerCase(Locale.ROOT)) {
                        case "true", "yes", "on", "1" -> Boolean.TRUE;
                        case "false", "no", "off", "0" -> Boolean.FALSE;
                        default -> null;
                    };
                }
                case "text" -> {
                    String s = toText(raw);
                    yield "<none>".equals(s) ? null : s;
                }
                case "item" -> {
                    String s = toText(raw).strip();
                    if (s.isEmpty() || s.equals("<none>")) {
                        yield null;
                    }
                    yield ItemResolver.resolve(s)
                            .map(com.scriptcraft.registry.Bindings.Snapshot::logicalItemId)
                            .orElse(null);
                }
                case "block" -> {
                    String s = toText(raw).strip().toLowerCase(Locale.ROOT);
                    if (s.isEmpty() || s.equals("<none>")) {
                        yield null;
                    }
                    var snap = com.scriptcraft.registry.Bindings.current();
                    String candidatesId = s.contains(":") ? s : "scriptcraft:" + s;
                    if (snap.realBlock(s) != null || snap.blockSlots().containsKey(s)) {
                        yield s;
                    }
                    if (!s.contains(":") && (snap.realBlock(candidatesId) != null || snap.blockSlots().containsKey(candidatesId))) {
                        yield candidatesId;
                    }
                    ResourceLocation rl = ResourceLocation.tryParse(s.contains(":") ? s : "minecraft:" + s);
                    if (rl == null || !ForgeRegistries.BLOCKS.containsKey(rl)) {
                        yield null;
                    }
                    var blk = ForgeRegistries.BLOCKS.getValue(rl);
                    yield blk != null ? com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(blk) : null;
                }
                case "world" -> {
                    if (ctx.server() == null) {
                        yield null;
                    }
                    String s = toText(raw).strip();
                    if (s.isEmpty() || s.equals("<none>")) {
                        yield null;
                    }
                    String wId = worldId(s);
                    ResourceLocation rl = ResourceLocation.tryParse(wId);
                    if (rl == null) {
                        yield null;
                    }
                    for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                        if (lvl.dimension().location().equals(rl)
                                || lvl.dimension().location().getPath().equalsIgnoreCase(rl.getPath())) {
                            yield lvl.dimension().location().toString();
                        }
                    }
                    yield null;
                }
                case "timespan" -> {
                    Long already = ScriptTimespan.decodeMillis(raw);
                    if (already != null) {
                        yield ScriptTimespan.encode(already);
                    }
                    Long parsedMs = ScriptTimespan.parseText(toText(raw));
                    yield parsedMs != null ? ScriptTimespan.encode(parsedMs) : null;
                }
                default -> null;
            };
        }
    }

    /** Значение -> текст для вывода: 5.0 -> "5", null -> "<none>" (как в Skript). */
    static double cleanAdd(double a, double b) {
        if (!Double.isFinite(a) || !Double.isFinite(b)) return a + b;
        return BigDecimal.valueOf(a).add(BigDecimal.valueOf(b)).doubleValue();
    }

    static double cleanSub(double a, double b) {
        if (!Double.isFinite(a) || !Double.isFinite(b)) return a - b;
        return BigDecimal.valueOf(a).subtract(BigDecimal.valueOf(b)).doubleValue();
    }

    static double cleanMul(double a, double b) {
        if (!Double.isFinite(a) || !Double.isFinite(b)) return a * b;
        return BigDecimal.valueOf(a).multiply(BigDecimal.valueOf(b)).doubleValue();
    }

    static String toText(@Nullable Object value) {
        if (value == null) {
            return "<none>";
        }
        if (value instanceof VarListValue vlv) {
            return vlv.formatDisplay();
        }
        if (value instanceof ServerPlayer sp) {
            return sp.getGameProfile().getName();
        }
        if (value instanceof OfflinePlayers.Ref ref) {
            return ref.name();
        }
        Long tsMs = ScriptTimespan.decodeMillis(value);
        if (tsMs != null) {
            return ScriptTimespan.format(tsMs);
        }
        ScriptLocation location = ScriptLocation.decode(value);
        if (location != null) {
            return location.display();
        }
        double[] vec = ScriptLocation.decodeVec(value);
        if (vec != null) {
            return ScriptLocation.displayVec(vec);
        }
        if (value instanceof Double d) {
            if (!Double.isFinite(d)) {
                return Double.toString(d);
            }
            if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                return Long.toString(d.longValue());
            }
            if (Math.abs(d) < 1e12 && Math.abs(d) > 1e-12) {
                BigDecimal bd = BigDecimal.valueOf(d)
                        .round(new MathContext(12, RoundingMode.HALF_UP))
                        .stripTrailingZeros();
                if (bd.compareTo(BigDecimal.ZERO) == 0) {
                    return "0";
                }
                return bd.toPlainString();
            }
            return Double.toString(d);
        }
        return String.valueOf(value);
    }

    /** Точка попадания последнего 3D raycast (raycast hit location). */
    record RaycastHitLocation() implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String hit = ctx.placeholder("ray_hit");
            if (!"block".equals(hit) && !"entity".equals(hit)) {
                return null;
            }
            try {
                double x = Double.parseDouble(ctx.placeholder("ray_x"));
                double y = Double.parseDouble(ctx.placeholder("ray_y"));
                double z = Double.parseDouble(ctx.placeholder("ray_z"));
                String dim = ctx.player() != null
                        ? ctx.player().level().dimension().location().toString()
                        : ctx.server().overworld().dimension().location().toString();
                return new ScriptLocation(dim, x, y, z, 0f, 0f).encode();
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
    }

    /** Чтение данных блока: block data <key> at <loc>. */
    record BlockDataAt(Expression locExpr, Expression keyExpr) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(locExpr, ctx);
            if (lp == null) return null;
            String key = toText(keyExpr.evaluate(ctx));
            return com.scriptcraft.world.BlockStorageManager.getData(lp.level(), lp.pos(), key);
        }
    }

    /** Чтение слота инвентаря блока: slot <N> of block at <loc> / targeted block. */
    record BlockSlotAt(Expression locExpr, Expression slotExpr) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(locExpr, ctx);
            if (lp == null) return "minecraft:air";
            Double n = toNumber(slotExpr.evaluate(ctx));
            if (n == null) return "minecraft:air";
            return com.scriptcraft.world.BlockStorageManager.getSlotItemId(lp.level(), lp.pos(), (int) Math.round(n));
        }
    }

    /**
     * Текущая анимация:
     * - kind="player": строго PlayerAnimatorAPI (current player animation of <player>)
     * - kind="geo_entity": строго GeckoLib-моб/сущность (current geo [entity] animation of <entity>)
     * - kind="geo_block": строго GeckoLib-блок (current geo [block] animation of <block>)
     * - kind="geo_item": строго GeckoLib-предмет (current geo item animation of <player> [offhand])
     * - kind="geo_prop": строго GeckoLib-проп (current [geo] prop "<slot>" animation of <entity>)
     */
    record CurrentAnimation(String kind, @Nullable Target target, @Nullable EntityTarget entityTarget,
                            @Nullable Expression locExpr, boolean offhand, @Nullable Expression slotExpr) implements Expression {
        public CurrentAnimation(String kind, @Nullable Target target, @Nullable EntityTarget entityTarget,
                                @Nullable Expression locExpr, boolean offhand) {
            this(kind, target, entityTarget, locExpr, offhand, null);
        }

        @Override
        public Object evaluate(ExecutionContext ctx) {
            return switch (kind) {
                case "player" -> {
                    ServerPlayer p = target == null ? ctx.player() : target.first(ctx);
                    yield p == null ? "none" : AnimationStateTracker.currentPlayerAnim(p.getUUID());
                }
                case "geo_entity", "entity" -> {
                    net.minecraft.world.entity.Entity e = entityTarget == null ? null : entityTarget.first(ctx);
                    yield e == null ? "none" : AnimationStateTracker.currentGeoEntityAnim(e);
                }
                case "geo_block", "block" -> {
                    BlockStateHelper.LevelPos lp = locExpr == null ? null : BlockStateHelper.resolveBlockLocation(locExpr, ctx);
                    yield lp == null ? "none" : AnimationStateTracker.currentGeoBlockAnim(lp.level(), lp.pos());
                }
                case "geo_item", "item" -> {
                    ServerPlayer p = target == null ? ctx.player() : target.first(ctx);
                    yield p == null ? "none" : AnimationStateTracker.currentGeoItemAnim(p, offhand);
                }
                case "geo_prop", "prop" -> {
                    net.minecraft.world.entity.Entity e = entityTarget == null ? ctx.player() : entityTarget.first(ctx);
                    String slot = slotExpr == null ? "default" : Expression.toText(slotExpr.evaluate(ctx)).strip();
                    yield e == null ? "none" : AnimationStateTracker.currentGeoPropAnim(e.getUUID(), slot);
                }
                default -> "none";
            };
        }
    }

    /** Литерал интервала времени: {@code 10 seconds}, {@code 5 minutes}, {@code 1 day}. */
    record TimespanExpr(Expression amount, double unitMillis) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Double n = toNumber(amount.evaluate(ctx));
            if (n == null || !Double.isFinite(n)) {
                return null;
            }
            return ScriptTimespan.encode(Math.round(n * unitMillis));
        }
    }

    /** {@code 5 minutes from now} / {@code 5 minutes ago} — Unix-время в секундах. */
    record TimespanFromNow(Expression span, boolean ago) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Double sec = toNumber(span.evaluate(ctx));
            if (sec == null || !Double.isFinite(sec)) {
                return null;
            }
            double nowSec = System.currentTimeMillis() / 1000.0;
            return ago ? cleanSub(nowSec, sec) : cleanAdd(nowSec, sec);
        }
    }

    /** {@code difference between <A> and <B>} — модуль разницы (для timespan и unix-времени возвращает timespan). */
    record DifferenceBetween(Expression a, Expression b) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object va = a.evaluate(ctx);
            Object vb = b.evaluate(ctx);
            Long ta = ScriptTimespan.decodeMillis(va);
            Long tb = ScriptTimespan.decodeMillis(vb);
            if (ta != null || tb != null) {
                Double na = toNumber(va);
                Double nb = toNumber(vb);
                if (na == null || nb == null) return null;
                long ma = ta != null ? ta : Math.round(na * 1000.0);
                long mb = tb != null ? tb : Math.round(nb * 1000.0);
                return ScriptTimespan.encode(Math.abs(ma - mb));
            }
            Double na = toNumber(va);
            Double nb = toNumber(vb);
            if (na == null || nb == null) return null;
            boolean looksTimestamp = (a instanceof ServerStat sa && "now".equals(sa.kind()))
                    || (b instanceof ServerStat sb && "now".equals(sb.kind()))
                    || (na > 1_000_000_000.0 && nb > 1_000_000_000.0);
            double diff = Math.abs(cleanSub(na, nb));
            return looksTimestamp ? ScriptTimespan.encode(Math.round(diff * 1000.0)) : diff;
        }
    }

    /** Предмет с модификаторами ({@code diamond named "..." with lore "..." with nbt {...}}) в виде {@code id{SNBT}}. */
    record DecoratedItem(Expression item, @Nullable Expression name,
                         java.util.List<Expression> lore, @Nullable Expression nbt) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object raw = item.evaluate(ctx);
            if (raw == null) {
                return null;
            }
            return Effects.encodeDecoratedItem(toText(raw), name, lore, nbt, ctx);
        }
    }

    /** Значение элемента на мировом 3D-экране: value of world screen <id> element <el>. */
    record WorldScreenValue(Expression screenIdExpr, Expression elemIdExpr) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String sid = toText(screenIdExpr.evaluate(ctx));
            String eid = toText(elemIdExpr.evaluate(ctx));
            return com.scriptcraft.screen.WorldScreenManager.getElementValue(sid, eid);
        }
    }

    /**
     * Выражения для вейпоинтов (v1.4.1):
     * - {@code location of waypoint "<id>" [of|for <player>]}
     * - {@code distance to waypoint "<id>" [of|for <player>]}
     * - {@code nearest waypoint [of|for <player>] [in radius <R>]}
     * - {@code waypoints [of|for <player>] [in radius <R> of <center>]}
     */
    record WaypointQuery(
            String kind,
            Target ownerTarget,
            @Nullable Expression idExpr,
            @Nullable Expression radiusExpr,
            @Nullable Target centerPlayer,
            @Nullable EntityTarget centerEntity,
            @Nullable Expression centerLoc
    ) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ServerPlayer p = ownerTarget == null ? ctx.player() : ownerTarget.first(ctx);
            if (p == null) {
                return "list".equals(kind) ? new VarListValue("waypoints", java.util.List.of()) : null;
            }
            String dim = p.serverLevel().dimension().location().toString();
            double cx = p.getX(), cy = p.getY(), cz = p.getZ();
            if (centerLoc != null) {
                ScriptLocation loc = Places.tryResolveLocation(centerLoc, ctx);
                if (loc != null) {
                    dim = loc.world();
                    cx = loc.x(); cy = loc.y(); cz = loc.z();
                }
            } else if (centerEntity != null) {
                net.minecraft.world.entity.Entity e = centerEntity.first(ctx);
                if (e != null) {
                    dim = e.level().dimension().location().toString();
                    cx = e.getX(); cy = e.getY(); cz = e.getZ();
                }
            } else if (centerPlayer != null) {
                ScriptLocation namedLoc = Places.fromNamed(centerPlayer, ctx);
                if (namedLoc != null) {
                    dim = namedLoc.world();
                    cx = namedLoc.x(); cy = namedLoc.y(); cz = namedLoc.z();
                } else {
                    ServerPlayer sp = centerPlayer.first(ctx);
                    if (sp != null) {
                        dim = sp.serverLevel().dimension().location().toString();
                        cx = sp.getX(); cy = sp.getY(); cz = sp.getZ();
                    }
                }
            }
            return switch (kind) {
                case "location" -> {
                    if (idExpr == null) yield null;
                    var wp = com.scriptcraft.hud.HudManager.getWaypoint(p, toText(idExpr.evaluate(ctx)));
                    if (wp == null) yield null;
                    String wDim = (wp.dimension() == null || wp.dimension().isEmpty()) ? dim : wp.dimension();
                    yield new ScriptLocation(wDim, wp.x(), wp.y(), wp.z(), 0f, 0f);
                }
                case "distance" -> {
                    if (idExpr == null) yield null;
                    var wp = com.scriptcraft.hud.HudManager.getWaypoint(p, toText(idExpr.evaluate(ctx)));
                    if (wp == null) yield null;
                    double dist = com.scriptcraft.hud.HudManager.distanceToWaypoint(wp, cx, cy, cz);
                    yield Math.round(dist * 100.0) / 100.0;
                }
                case "nearest" -> {
                    double maxR = 0.0;
                    if (radiusExpr != null) {
                        Double d = toNumber(radiusExpr.evaluate(ctx));
                        if (d != null && Double.isFinite(d) && d > 0.0) maxR = d;
                    }
                    var wp = com.scriptcraft.hud.HudManager.nearestWaypoint(p, dim, cx, cy, cz, maxR);
                    yield wp == null ? null : wp.id();
                }
                case "list" -> {
                    java.util.List<com.scriptcraft.hud.HudOp.Waypoint> list;
                    if (radiusExpr != null) {
                        Double d = toNumber(radiusExpr.evaluate(ctx));
                        double r = (d != null && Double.isFinite(d) && d >= 0.0) ? d : 0.0;
                        list = com.scriptcraft.hud.HudManager.waypointsInRadius(p, dim, cx, cy, cz, r);
                    } else {
                        list = com.scriptcraft.hud.HudManager.waypointsOf(p);
                    }
                    java.util.List<java.util.Map.Entry<String, Object>> entries = new java.util.ArrayList<>(list.size());
                    for (int idx = 0; idx < list.size(); idx++) {
                        entries.add(java.util.Map.entry(Integer.toString(idx + 1), list.get(idx).id()));
                    }
                    yield new VarListValue("waypoints", entries);
                }
                default -> null;
            };
        }
    }
}
