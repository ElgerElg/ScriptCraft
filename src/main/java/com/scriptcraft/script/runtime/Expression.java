package com.scriptcraft.script.runtime;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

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

    /** Свойство игрока в духе Skript: health of player, gamemode of player, x of player... */
    enum Prop {
        HEALTH, MAX_HEALTH, FOOD, SATURATION, LEVEL, XP, AIR, MAX_AIR, ABSORPTION,
        WALK_SPEED, FLY_SPEED, PING, X, Y, Z, YAW, PITCH, GAMEMODE, WORLD, NAME, UUID, HELD, LOCATION, ONLINE, SCREEN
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

    /** health of player / x of loop-player / number of all players (target = null, prop = ONLINE). */
    record Property(Prop prop, @Nullable Target target) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            if (prop == Prop.ONLINE) {
                return (double) ctx.server().getPlayerCount();
            }
            ServerPlayer p = target == null ? null : target.first(ctx);
            if (p == null) {
                return null;
            }
            return switch (prop) {
                case HEALTH -> (double) p.getHealth();
                case MAX_HEALTH -> (double) p.getMaxHealth();
                case FOOD -> (double) p.getFoodData().getFoodLevel();
                case SATURATION -> (double) p.getFoodData().getSaturationLevel();
                case LEVEL -> (double) p.experienceLevel;
                case XP -> (double) p.totalExperience;
                case AIR -> (double) p.getAirSupply();
                case MAX_AIR -> (double) p.getMaxAirSupply();
                case ABSORPTION -> (double) p.getAbsorptionAmount();
                case WALK_SPEED -> (double) p.getAbilities().getWalkingSpeed();
                case FLY_SPEED -> (double) p.getAbilities().getFlyingSpeed();
                case PING -> (double) p.latency;
                case X -> p.getX();
                case Y -> p.getY();
                case Z -> p.getZ();
                case YAW -> (double) p.getYRot();
                case PITCH -> (double) p.getXRot();
                case GAMEMODE -> p.gameMode.getGameModeForPlayer().getName();
                case WORLD -> p.level().dimension().location().toString();
                case NAME -> p.getGameProfile().getName();
                case UUID -> p.getStringUUID();
                case HELD -> itemId(p.getMainHandItem());
                case LOCATION -> Places.ofPlayer(p);
                case ONLINE -> (double) ctx.server().getPlayerCount();
                case SCREEN -> com.scriptcraft.screen.ScreenManager.activeScreen(p);
            };
        }

        private static String itemId(ItemStack stack) {
            if (stack.isEmpty()) {
                return "minecraft:air";
            }
            return com.scriptcraft.registry.Bindings.Snapshot.logicalItemId(stack.getItem());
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
    record Look(String kind) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            ServerPlayer viewer = ctx.player();
            if (viewer == null) {
                return null;
            }
            return switch (kind) {
                case "block" -> Places.blockId(viewer);
                case "entity" -> Places.entityId(viewer);
                case "player" -> Places.playerName(viewer);
                case "location" -> Places.targetedLocation(viewer);
                case "loc-block" -> Places.blockLocation(viewer);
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
     * Смещение локации на вектор: {@code <локация> ~~vector(dx, dy, dz)}, {@code <локация> ~vector(dx, dy, dz)}
     * или {@code ~~vector(dx, dy, dz)} (без базовой локации берётся локация игрока из контекста).
     */
    record LocationOffset(@Nullable Expression base, Expression vector, boolean subtract) implements Expression {
        public LocationOffset(@Nullable Expression base, Expression vector) {
            this(base, vector, false);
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
            return loc.offset(dx, dy, dz).encode();
        }

        @Nullable
        private static ScriptLocation resolveBaseLocation(@Nullable Expression base, ExecutionContext ctx) {
            if (base == null) {
                ServerPlayer self = ctx.player();
                return self == null
                        ? new ScriptLocation("minecraft:overworld", 0, 0, 0, 0f, 0f)
                        : ScriptLocation.decode(Places.ofPlayer(self));
            }
            if (base instanceof Look look) {
                ServerPlayer viewer = ctx.player();
                if (viewer == null) return null;
                String enc = switch (look.kind()) {
                    case "block", "loc-block" -> Places.blockLocation(viewer);
                    case "entity", "loc-entity" -> Places.entityLocation(viewer);
                    case "player", "loc-player" -> {
                        ServerPlayer looked = Target.Targeted.lookedAt(viewer);
                        yield looked == null ? null : Places.ofPlayer(looked);
                    }
                    default -> Places.targetedLocation(viewer);
                };
                return ScriptLocation.decode(enc);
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

    /** Пытается превратить значение в число (Double или текст "12.5"). null — если это не число. */
    @Nullable
    static Double toNumber(@Nullable Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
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

    /** Арифметика: +, -, *, /, %, ^. Поддерживает также смещение локации на vector(...) и сложение векторов. */
    record MathBinary(Expression left, String op, Expression right) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            Object lv = left.evaluate(ctx);
            Object rv = right.evaluate(ctx);
            if ("+".equals(op) || "-".equals(op)) {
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
                double[] lVec = ScriptLocation.decodeVec(lv);
                Double scale = toNumber(rv);
                if (lVec != null && scale != null) {
                    return ScriptLocation.encodeVec(lVec[0] * scale, lVec[1] * scale, lVec[2] * scale);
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
                case "+" -> a + b;
                case "-" -> a - b;
                case "*" -> a * b;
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
            java.util.List<java.util.Map.Entry<String, Object>> entries =
                    com.scriptcraft.script.variables.VariableStore.children(prefix);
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
            return (double) com.scriptcraft.script.variables.VariableStore.children(prefix).size();
        }
    }

    /** first/last element of {list::*} */
    record ListEdge(String rawList, boolean last) implements Expression {
        @Override
        public Object evaluate(ExecutionContext ctx) {
            String resolved = ctx.variableName(rawList);
            String prefix = resolved.endsWith("::*") ? resolved.substring(0, resolved.length() - 3) : resolved;
            java.util.List<java.util.Map.Entry<String, Object>> entries =
                    com.scriptcraft.script.variables.VariableStore.children(prefix);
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
            for (java.util.Map.Entry<String, Object> e : com.scriptcraft.script.variables.VariableStore.children(prefix)) {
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
            for (java.util.Map.Entry<String, Object> e : com.scriptcraft.script.variables.VariableStore.children(prefix)) {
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

    /** Значение -> текст для вывода: 5.0 -> "5", null -> "<none>" (как в Skript). */
    static String toText(@Nullable Object value) {
        if (value == null) {
            return "<none>";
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
            if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15) {
                return Long.toString(d.longValue());
            }
            return Double.toString(d);
        }
        return String.valueOf(value);
    }
}
