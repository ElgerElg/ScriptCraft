package com.scriptcraft.script.runtime;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Условие для "if ...:".
 * Сравнения, is set, and/or, и проверки игрока: is sneaking, is op, is holding, has item, gamemode, world.
 */
@FunctionalInterface
public interface Condition {
    boolean test(ExecutionContext ctx);

    /** {var} is set / is not set (для {list::*} проверяет, не пуст ли список) */
    record IsSet(Expression value, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            Object v = value.evaluate(ctx);
            boolean set = v instanceof Expression.VarListValue vlv ? !vlv.entries().isEmpty() : (v != null);
            return set != negate;
        }
    }

    /** <цель> is set / is not set — набор игроков не пуст / пуст (например, targeted player is set). */
    record TargetSet(Target target, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            if (target instanceof Target.Self && ctx.player() == null) {
                return negate; // "player is set" из консоли — игрока нет, это не ошибка
            }
            return !target.select(ctx).isEmpty() != negate;
        }
    }

    /** Сравнение двух значений. op: "is", "is not", ">", "<", ">=", "<=". */
    record Compare(Expression left, String op, Expression right) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            Object a = left.evaluate(ctx);
            Object b = right.evaluate(ctx);
            Double na = Expression.toNumber(a);
            Double nb = Expression.toNumber(b);
            switch (op) {
                case "is", "is not" -> {
                    boolean equal;
                    if (na != null && nb != null) {
                        equal = na.doubleValue() == nb.doubleValue();
                    } else if (a == null || b == null) {
                        equal = Objects.equals(a, b);
                    } else {
                        // Текст сравнивается без учёта регистра, как в Skript; "minecraft:stone" == "stone".
                        String sa = Expression.toText(a);
                        String sb = Expression.toText(b);
                        equal = sa.equalsIgnoreCase(sb) || matchesMinecraftId(sa, sb);
                    }
                    return op.equals("is") == equal;
                }
                default -> {
                    if (na == null || nb == null) {
                        return false; // сравнивать можно только числа
                    }
                    return switch (op) {
                        case ">" -> na > nb;
                        case "<" -> na < nb;
                        case ">=" -> na >= nb;
                        case "<=" -> na <= nb;
                        default -> false;
                    };
                }
            }
        }

        private static boolean matchesMinecraftId(String a, String b) {
            String la = a.strip().toLowerCase(java.util.Locale.ROOT);
            String lb = b.strip().toLowerCase(java.util.Locale.ROOT);
            if (la.startsWith("minecraft:") && !lb.contains(":") && !lb.contains(" ")) {
                return la.substring("minecraft:".length()).equals(lb);
            }
            if (lb.startsWith("minecraft:") && !la.contains(":") && !la.contains(" ")) {
                return lb.substring("minecraft:".length()).equals(la);
            }
            return false;
        }
    }

    record And(Condition left, Condition right) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            return left.test(ctx) && right.test(ctx);
        }
    }

    record Or(Condition left, Condition right) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            return left.test(ctx) || right.test(ctx);
        }
    }

    /** Логическое отрицание условия: if not <условие>: */
    record Not(Condition inner) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            return !inner.test(ctx);
        }
    }

    /** Проверка истинности булевого выражения: if {flag}: */
    record Truthy(Expression value) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            Object v = value.evaluate(ctx);
            if (v == null) {
                return false;
            }
            if (v instanceof Boolean b) {
                return b;
            }
            if (v instanceof Number n) {
                return n.doubleValue() != 0.0;
            }
            String s = Expression.toText(v).strip().toLowerCase(java.util.Locale.ROOT);
            return s.equals("true") || s.equals("yes") || s.equals("on") || s.equals("1");
        }
    }

    /** player is [not] sneaking / sprinting / walking / moving / flying / sleeping / burning / op / alive / blocking / gliding / swimming / downloading resources / reloading resources. */
    enum Check {
        SNEAKING, SPRINTING, WALKING, MOVING, FLYING, SLEEPING, ON_FIRE, OP, ALIVE, BLOCKING, GLIDING, SWIMMING,
        DOWNLOADING_RESOURCES, RELOADING_RESOURCES, RESOURCES_READY
    }

    record State(Target target, Check check, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            // Denied client input is reported before the corresponding player flag changes.
            if (target instanceof Target.Self && (check == Check.SPRINTING || check == Check.SNEAKING)) {
                String attempt = ctx.placeholderOrNull(check == Check.SPRINTING ? "sprinting" : "sneaking");
                if (attempt != null) return Boolean.parseBoolean(attempt) != negate;
            }
            if (check == Check.OP && target instanceof Target.Self && ctx.player() == null && ctx.source() != null) {
                return ctx.source().hasPermission(2) != negate;
            }
            return every(target, ctx, p -> matches(p, check), negate);
        }

        private static boolean matches(ServerPlayer p, Check check) {
            return switch (check) {
                case SNEAKING -> p.isCrouching();
                case SPRINTING -> p.isSprinting();
                case WALKING -> com.scriptcraft.event.ServerEvents.isWalking(p);
                case MOVING -> com.scriptcraft.event.ServerEvents.isMoving(p);
                case FLYING -> p.getAbilities().flying;
                case SLEEPING -> p.isSleeping();
                case ON_FIRE -> p.isOnFire();
                case OP -> p.getServer() != null && p.getServer().getPlayerList().isOp(p.getGameProfile());
                case ALIVE -> p.isAlive();
                case BLOCKING -> p.isBlocking();
                case GLIDING -> p.isFallFlying();
                case SWIMMING -> p.isSwimming();
                case DOWNLOADING_RESOURCES -> ResourceStateTracker.get(p.getUUID()).downloading();
                case RELOADING_RESOURCES -> ResourceStateTracker.get(p.getUUID()).reloading();
                case RESOURCES_READY -> ResourceStateTracker.get(p.getUUID()).ready();
            };
        }
    }

    /** <сущность/игрок> is [not] leashed — привязана ли сущность/игрок поводком. */
    record Leashed(EntityTarget target, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            List<net.minecraft.world.entity.Entity> list = target.select(ctx);
            if (list.isEmpty()) {
                return false;
            }
            for (net.minecraft.world.entity.Entity e : list) {
                if (LeashManager.isLeashed(e) == negate) {
                    return false;
                }
            }
            return true;
        }
    }

    /** player is [not] in creative|survival|adventure|spectator [mode]. */
    record GameModeIs(Target target, GameType mode, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            return every(target, ctx, p -> p.gameMode.getGameModeForPlayer() == mode, negate);
        }
    }

    /** player has screen ["Title"] open / player is [not] in screen ["Title"]. */
    record ScreenOpen(Target target, @Nullable Expression expectedTitleExpr, boolean negate) implements Condition {
        public ScreenOpen(Target target, @Nullable String expectedTitle, boolean negate) {
            this(target, expectedTitle == null ? null : new Expression.Text(expectedTitle), negate);
        }

        @Override
        public boolean test(ExecutionContext ctx) {
            String title = expectedTitleExpr == null ? null : Expression.toText(expectedTitleExpr.evaluate(ctx));
            if ("<none>".equals(title)) title = null;
            final String fTitle = title;
            return every(target, ctx, p -> com.scriptcraft.screen.ScreenManager.hasScreenOpen(p, fTitle), negate);
        }
    }

    /** player is [not] online. Пустая цель (игрока нет в сети) — это offline. */
    record Online(Target target, boolean wantOnline) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            return !target.select(ctx).isEmpty() == wantOnline;
        }
    }

    /** player is [not] holding &lt;предмет&gt; — предмет в основной руке. Поддерживает плейсхолдеры и переменные. */
    record Holding(Target target, Expression itemExpr, boolean negate) implements Condition {
        public Holding(Target target, String itemId, boolean negate) {
            this(target, new Expression.Text(itemId), negate);
        }

        @Override
        public boolean test(ExecutionContext ctx) {
            String itemId = Expression.toText(itemExpr.evaluate(ctx)).strip();
            return every(target, ctx, p -> ItemStacks.matches(p.getMainHandItem(), itemId), negate);
        }
    }

    /** player has &lt;предмет&gt; / player does not have &lt;предмет&gt; — есть в инвентаре. Поддерживает плейсхолдеры и переменные. */
    record HasItem(Target target, Expression itemExpr, boolean negate) implements Condition {
        public HasItem(Target target, String itemId, boolean negate) {
            this(target, new Expression.Text(itemId), negate);
        }

        @Override
        public boolean test(ExecutionContext ctx) {
            String itemId = Expression.toText(itemExpr.evaluate(ctx)).strip();
            return every(target, ctx, p -> {
                for (ItemStack stack : p.getInventory().items) {
                    if (ItemStacks.matches(stack, itemId)) {
                        return true;
                    }
                }
                for (ItemStack stack : p.getInventory().armor) {
                    if (ItemStacks.matches(stack, itemId)) {
                        return true;
                    }
                }
                return ItemStacks.matches(p.getInventory().offhand.get(0), itemId);
            }, negate);
        }
    }

    /** player has permission &lt;0-4&gt; или узел LuckPerms (поддерживает плейсхолдеры %...% и {переменные}). */
    record Permission(Target target, int level, @Nullable Expression nodeExpr, boolean negate) implements Condition {
        public Permission(Target target, int level, @Nullable String node, boolean negate) {
            this(target, level, node == null ? null : new Expression.Text(node), negate);
        }

        @Override
        public boolean test(ExecutionContext ctx) {
            String resolvedNode = null;
            int resolvedLevel = level;
            if (nodeExpr != null) {
                String raw = Expression.toText(nodeExpr.evaluate(ctx)).strip();
                if (!raw.isEmpty() && !"<none>".equals(raw)) {
                    if (raw.matches("[0-4]")) {
                        resolvedLevel = Integer.parseInt(raw);
                    } else {
                        resolvedNode = raw;
                    }
                }
            }
            final String fNode = resolvedNode;
            final int fLevel = resolvedLevel;
            if (target instanceof Target.Self && ctx.player() == null && ctx.source() != null) {
                boolean has = fNode != null ? ctx.source().hasPermission(4) : ctx.source().hasPermission(fLevel);
                return has != negate;
            }
            List<ServerPlayer> online = target.select(ctx);
            if (!online.isEmpty()) {
                return every(target, ctx, p -> fNode != null ? Permissions.hasNode(p, fNode) : p.hasPermissions(fLevel), negate);
            }
            // Поддержка проверки прав у оффлайн-игроков (<offline player> / имя / переменная)
            String offlineName = Effects.storedName(target, ctx);
            if (offlineName != null) {
                if (fNode != null) {
                    Boolean lp = LuckPermsLink.checkOffline(ctx, target, fNode);
                    boolean has = Boolean.TRUE.equals(lp);
                    return has != negate;
                }
                var profile = Effects.profileByName(ctx, offlineName);
                boolean hasOp = false;
                if (profile != null && ctx.server() != null) {
                    var opEntry = ctx.server().getPlayerList().getOps().get(profile);
                    int lvl = opEntry != null ? opEntry.getLevel() : 0;
                    hasOp = lvl >= fLevel;
                }
                return hasOp != negate;
            }
            return false;
        }
    }

    /** group "vip" has permission "node" / group "vip" does not have permission "node". */
    record GroupPermission(Expression groupName, Expression node, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String g = Expression.toText(groupName.evaluate(ctx)).strip();
            String n = Expression.toText(node.evaluate(ctx)).strip();
            return LuckPermsLink.checkGroup(g, n) != negate;
        }
    }

    /** player is [not] in world overworld|nether|the_end|namespace:path (поддерживает плейсхолдеры и переменные). */
    record InWorld(Target target, Expression worldExpr, boolean negate) implements Condition {
        public InWorld(Target target, String worldId, boolean negate) {
            this(target, new Expression.Text(worldId), negate);
        }

        @Override
        public boolean test(ExecutionContext ctx) {
            String want = Expression.worldId(Expression.toText(worldExpr.evaluate(ctx)));
            return every(target, ctx, p -> p.level().dimension().location().toString().equals(want), negate);
        }
    }

    /**
     * player is banned / "Steve" is banned.
     * Пустая цель без имени — ложь. Имя, которого нет в сети, проверяется по бан-листу.
     */
    record Banned(Target target, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            if (target instanceof Target.Local local) {
                Object value = ctx.local(local.name());
                if (value instanceof ServerPlayer player) {
                    return Effects.isBanned(ctx, player.getGameProfile()) != negate;
                }
            }
            List<ServerPlayer> players = target.select(ctx);
            if (!players.isEmpty()) {
                for (ServerPlayer player : players) {
                    if (Effects.isBanned(ctx, player.getGameProfile()) == negate) {
                        return false;
                    }
                }
                return true;
            }
            String name = Effects.storedName(target, ctx);
            if (name != null) {
                return Effects.isBannedName(ctx, name) != negate;
            }
            return false;
        }
    }

    /** player is in group "vip". Нет LuckPerms — ложь. Имя оффлайн проверяется, если профиль уже загружен. */
    record InGroup(Target target, Expression group, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
        if (!LuckPermsLink.available()) {
            return false;
        }
        String name = Expression.toText(group.evaluate(ctx));
        List<ServerPlayer> players = target.select(ctx);
        if (!players.isEmpty()) {
            for (ServerPlayer player : players) {
                if (LuckPermsLink.inGroup(player, name) == negate) {
                    return false;
                }
            }
            return true;
        }
        if (Effects.storedName(target, ctx) == null) {
            return false;
        }
        return LuckPermsLink.member(ctx, target, name) != negate;
        }
    }

    /** {list::*} contains <val> / does not contain <val>. */
    record ListContains(String rawPattern, Expression needle, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            Object want = needle.evaluate(ctx);
            Double wantNum = Expression.toNumber(want);
            String wantStr = Expression.toText(want);
            boolean found = false;
            for (java.util.Map.Entry<String, Object> e : ctx.variableChildren(prefix)) {
                Object v = e.getValue();
                Double vNum = Expression.toNumber(v);
                if (wantNum != null && vNum != null) {
                    if (Double.compare(wantNum, vNum) == 0) {
                        found = true;
                        break;
                    }
                } else if (wantStr.equalsIgnoreCase(Expression.toText(v))) {
                    found = true;
                    break;
                }
            }
            return found != negate;
        }
    }

    /** {list::*} has key <key> / does not have key <key>. */
    record ListHasKey(String rawPattern, Expression key, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            String k = Expression.toText(key.evaluate(ctx));
            boolean exists = ctx.getVariable(prefix + "::" + k) != null;
            return exists != negate;
        }
    }

    /** {list::*} is [not] empty. */
    record ListEmpty(String rawPattern, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            boolean empty = ctx.variableChildren(prefix).isEmpty();
            return empty != negate;
        }
    }

    /** Проверка текста: <текст> contains / starts with / ends with <подстрока> (без учёта регистра, как в Skript). */
    record TextMatch(Expression text, Expression part, String mode, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            Object a = text.evaluate(ctx);
            Object b = part.evaluate(ctx);
            if (a == null || b == null) {
                return negate;
            }
            String hay = Expression.toText(a).toLowerCase(java.util.Locale.ROOT);
            String needle = Expression.toText(b).toLowerCase(java.util.Locale.ROOT);
            boolean match = switch (mode) {
                case "starts" -> hay.startsWith(needle);
                case "ends" -> hay.endsWith(needle);
                default -> hay.contains(needle);
            };
            return match != negate;
        }
    }

    /** <текст/переменная/список> is [not] empty */
    record TextEmpty(Expression text, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            Object a = text.evaluate(ctx);
            boolean empty;
            if (a instanceof Expression.VarListValue vlv) {
                empty = vlv.entries().isEmpty();
            } else {
                empty = a == null || Expression.toText(a).isEmpty() || "<none>".equals(Expression.toText(a));
            }
            return empty != negate;
        }
    }

    /** block is [not] powered|lit|open|waterlogged|solid */
    record BlockPropertyFlag(Expression locExpr, String propName, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(locExpr, ctx);
            if (lp == null) {
                return negate;
            }
            boolean flag = "solid".equals(propName)
                    ? BlockStateHelper.isBooleanPropertyTrue(lp.level(), lp.pos(), "collision")
                    : BlockStateHelper.isBooleanPropertyTrue(lp.level(), lp.pos(), propName);
            return flag != negate;
        }
    }

    /** block has [no] property <name> */
    record BlockHasProperty(Expression locExpr, Expression propExpr, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(locExpr, ctx);
            if (lp == null) {
                return negate;
            }
            boolean has = BlockStateHelper.hasProperty(lp.level(), lp.pos(), Expression.toText(propExpr.evaluate(ctx)));
            return has != negate;
        }
    }

    /** block at <loc> has [no] data [<key>] */
    record BlockHasData(Expression locExpr, @Nullable Expression keyExpr, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(locExpr, ctx);
            if (lp == null) {
                return negate;
            }
            String key = keyExpr == null ? null : Expression.toText(keyExpr.evaluate(ctx));
            boolean has = com.scriptcraft.world.BlockStorageManager.hasData(lp.level(), lp.pos(), key);
            return has != negate;
        }
    }

    /** <entity/player> is [not] riding|mounted */
    record Riding(EntityTarget target, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            List<net.minecraft.world.entity.Entity> list = target.select(ctx);
            if (list.isEmpty()) return false;
            for (net.minecraft.world.entity.Entity e : list) {
                if (e.isPassenger() == negate) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Универсальная проверка состояния сущности (loop-entity, victim, attacker, targeted entity, last spawned entity...). */
    record EntityState(EntityTarget target, String kind, @Nullable Expression argExpr, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            List<net.minecraft.world.entity.Entity> list = target.select(ctx);
            if ("set".equals(kind)) {
                return !list.isEmpty() != negate;
            }
            if (list.isEmpty()) {
                return false;
            }
            String want = argExpr == null ? null : Expression.toText(argExpr.evaluate(ctx)).strip();
            for (net.minecraft.world.entity.Entity e : list) {
                boolean matched = switch (kind) {
                    case "alive" -> e.isAlive();
                    case "burning", "on_fire" -> e.isOnFire();
                    case "sneaking" -> e.isShiftKeyDown();
                    case "sprinting" -> e.isSprinting();
                    case "walking", "walk" -> com.scriptcraft.event.ServerEvents.isWalking(e);
                    case "moving" -> com.scriptcraft.event.ServerEvents.isMoving(e);
                    case "swimming" -> e.isSwimming();
                    case "sleeping" -> e instanceof net.minecraft.world.entity.LivingEntity le && le.isSleeping();
                    case "glowing" -> e.isCurrentlyGlowing();
                    case "invisible" -> e.isInvisible();
                    case "on_ground" -> e.onGround();
                    case "in_world" -> {
                        if (want == null || want.isEmpty()) yield false;
                        String wantWorld = Expression.worldId(want);
                        yield e.level().dimension().location().toString().equalsIgnoreCase(wantWorld);
                    }
                    case "is_player" -> e instanceof ServerPlayer;
                    case "is_living" -> e instanceof net.minecraft.world.entity.LivingEntity;
                    case "is_mob" -> e instanceof net.minecraft.world.entity.Mob;
                    case "type_is" -> {
                        if (want == null || want.isEmpty()) yield false;
                        String lowWant = want.toLowerCase(java.util.Locale.ROOT);
                        if (lowWant.equals("player")) yield e instanceof ServerPlayer;
                        if (lowWant.equals("mob")) yield e instanceof net.minecraft.world.entity.Mob;
                        if (lowWant.equals("living") || lowWant.equals("living entity")) yield e instanceof net.minecraft.world.entity.LivingEntity;
                        String typeId;
                        if (e instanceof com.scriptcraft.entity.ScriptGeoEntity geo && !geo.getDefId().isEmpty()) {
                            typeId = geo.getDefId();
                        } else if (e instanceof com.scriptcraft.entity.ScriptFakeNpcEntity npc && !npc.getNpcId().isEmpty()) {
                            typeId = npc.getNpcId();
                        } else {
                            var rl = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
                            typeId = rl != null ? rl.toString() : e.getType().toShortString();
                        }
                        yield typeId.equalsIgnoreCase(lowWant)
                                || (typeId.startsWith("minecraft:") && typeId.substring("minecraft:".length()).equalsIgnoreCase(lowWant));
                    }
                    default -> false;
                };
                if (matched == negate) {
                    return false;
                }
            }
            return true;
        }
    }

    /** keybind "<id>" is [not] pressed [by <player>] / <player> is [not] pressing keybind "<id>" */
    record KeybindPressed(Expression idExpr, Target target, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            ServerPlayer sp = target == null ? ctx.player() : target.first(ctx);
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            boolean pressed = KeybindManager.isPressed(sp, id);
            return pressed != negate;
        }
    }

    /** raycast hit [entity|block] / raycast missed */
    record RaycastHit(@Nullable String wantKind, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String hit = ctx.placeholder("ray_hit");
            boolean matched;
            if (wantKind == null || wantKind.isEmpty() || "any".equals(wantKind)) {
                matched = "block".equalsIgnoreCase(hit) || "entity".equalsIgnoreCase(hit);
            } else {
                matched = wantKind.equalsIgnoreCase(hit);
            }
            return matched != negate;
        }
    }

    /** world <name> exists / schematic <name> exists / world screen <id> exists */
    record ResourceExists(String kind, Expression nameExpr, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String raw = Expression.toText(nameExpr.evaluate(ctx)).strip();
            if (raw.isEmpty() || "<none>".equals(raw)) {
                return negate;
            }
            boolean exists = switch (kind) {
                case "world" -> com.scriptcraft.world.DynamicWorldManager.worldExists(ctx.server(), raw);
                case "schematic" -> com.scriptcraft.world.SchematicWorldEngine.schematicExists(raw);
                case "world_screen" -> com.scriptcraft.screen.WorldScreenManager.exists(raw);
                default -> false;
            };
            return exists != negate;
        }
    }

    /** Режим проверки анимации (PlayerAnimator / GeckoLib). */
    enum AnimState {
        PLAYING, STARTED, FINISHED, EXISTS
    }

    /** [player] animation "<id>" exists / does not exist. */
    record PlayerAnimExists(Expression animId, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String id = Expression.toText(animId.evaluate(ctx)).strip();
            boolean ok = !id.isEmpty() && !"<none>".equals(id) && AnimationStateTracker.playerAnimExists(id);
            return ok != negate;
        }
    }

    /**
     * <player> is [not] playing [player] animation ["<id>"] /
     * <player> has [player] animation "<id>" /
     * [player] animation ["<id>"] of <player> is playing | has started | has finished.
     */
    record PlayerAnimCheck(Target target, @Nullable Expression animId, AnimState state, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String want = animId == null ? null : Expression.toText(animId.evaluate(ctx)).strip();
            if ("<none>".equals(want)) want = null;
            final String fWant = want;
            return every(target, ctx, p -> switch (state) {
                case PLAYING -> AnimationStateTracker.isPlayerPlaying(p.getUUID(), fWant);
                case STARTED -> AnimationStateTracker.hasPlayerStarted(p.getUUID(), fWant);
                case FINISHED -> AnimationStateTracker.hasPlayerFinished(p.getUUID(), fWant);
                case EXISTS -> fWant != null && AnimationStateTracker.playerAnimExists(fWant);
            }, negate);
        }
    }

    /**
     * Строго GeckoLib-сущность (не PlayerAnimator!):
     * <entity> is [not] playing geo animation ["<name>"] /
     * <entity> has geo animation "<name>" /
     * geo [entity|mob] animation ["<name>"] of <entity> is playing | has started | has finished | exists.
     */
    record GeoEntityAnimCheck(EntityTarget target, @Nullable Expression animName, AnimState state, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            List<net.minecraft.world.entity.Entity> list = target.select(ctx);
            if (list.isEmpty()) return false;
            String want = animName == null ? null : Expression.toText(animName.evaluate(ctx)).strip();
            if ("<none>".equals(want)) want = null;
            for (net.minecraft.world.entity.Entity e : list) {
                boolean matched = switch (state) {
                    case PLAYING -> AnimationStateTracker.isGeoEntityPlaying(e, want);
                    case STARTED -> AnimationStateTracker.hasGeoEntityStarted(e, want);
                    case FINISHED -> AnimationStateTracker.hasGeoEntityFinished(e, want);
                    case EXISTS -> want != null && AnimationStateTracker.geoEntityHasAnimation(e, want);
                };
                if (matched == negate) return false;
            }
            return true;
        }
    }

    /**
     * block at <loc> / targeted block is [not] playing [geo] animation ["<name>"] /
     * has [geo] animation "<name>" / animation ["<name>"] of block at <loc> has started|finished.
     */
    record GeoBlockAnimCheck(Expression locExpr, @Nullable Expression animName, AnimState state, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(locExpr, ctx);
            if (lp == null) return negate;
            String want = animName == null ? null : Expression.toText(animName.evaluate(ctx)).strip();
            if ("<none>".equals(want)) want = null;
            boolean matched = switch (state) {
                case PLAYING -> AnimationStateTracker.isGeoBlockPlaying(lp.level(), lp.pos(), want);
                case STARTED -> AnimationStateTracker.hasGeoBlockStarted(lp.level(), lp.pos(), want);
                case FINISHED -> AnimationStateTracker.hasGeoBlockFinished(lp.level(), lp.pos(), want);
                case EXISTS -> want != null && AnimationStateTracker.geoBlockHasAnimation(lp.level(), lp.pos(), want);
            };
            return matched != negate;
        }
    }

    /**
     * <player>'s tool|offhand is [not] playing [geo] animation ["<name>"] /
     * has [geo] animation "<name>" / item animation ["<name>"] of <player> has started|finished.
     */
    record GeoItemAnimCheck(Target target, boolean offhand, @Nullable Expression animName, AnimState state, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String want = animName == null ? null : Expression.toText(animName.evaluate(ctx)).strip();
            if ("<none>".equals(want)) want = null;
            final String fWant = want;
            return every(target, ctx, p -> switch (state) {
                case PLAYING -> AnimationStateTracker.isGeoItemPlaying(p, offhand, fWant);
                case STARTED -> AnimationStateTracker.hasGeoItemStarted(p, offhand, fWant);
                case FINISHED -> AnimationStateTracker.hasGeoItemFinished(p, offhand, fWant);
                case EXISTS -> fWant != null && AnimationStateTracker.geoItemHasAnimation(p, offhand, fWant);
            }, negate);
        }
    }

    /**
     * geo prop "<slot>" animation ["<name>"] of <entity> is [not] playing | has [not] started | has [not] finished | exists.
     */
    record GeoPropAnimCheck(EntityTarget target, Expression slotExpr, @Nullable Expression animName, AnimState state, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            List<net.minecraft.world.entity.Entity> list = target.select(ctx);
            if (list.isEmpty()) return false;
            String slot = Expression.toText(slotExpr.evaluate(ctx)).strip();
            String want = animName == null ? null : Expression.toText(animName.evaluate(ctx)).strip();
            if ("<none>".equals(want)) want = null;
            for (net.minecraft.world.entity.Entity e : list) {
                boolean matched = switch (state) {
                    case PLAYING -> AnimationStateTracker.isGeoPropPlaying(e.getUUID(), slot, want);
                    case STARTED -> AnimationStateTracker.hasGeoPropStarted(e.getUUID(), slot, want);
                    case FINISHED -> AnimationStateTracker.hasGeoPropFinished(e.getUUID(), slot, want);
                    case EXISTS -> want != null && AnimationStateTracker.geoPropHasAnimation(e.getUUID(), slot, want);
                };
                if (matched == negate) return false;
            }
            return true;
        }
    }

    /**
     * Проверка существования и/или попадания вейпоинта игрока в радиус от центра (v1.4.1):
     * - {@code waypoint "shop" exists [for player]}
     * - {@code waypoint "shop" is [not] in radius 5 of player}
     * - {@code player has [no] waypoint ["shop"] [in radius 5 [of <center>]]}
     * - {@code there is [no] waypoint ["shop"] in radius 5 of player}
     */
    record WaypointCheck(
            Target ownerTarget,
            @Nullable Expression idExpr,
            @Nullable Expression radiusExpr,
            @Nullable Target centerPlayer,
            @Nullable EntityTarget centerEntity,
            @Nullable Expression centerLoc,
            boolean negate
    ) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            String wantId = null;
            if (idExpr != null) {
                Object v = idExpr.evaluate(ctx);
                if (v != null) {
                    String s = Expression.toText(v).strip();
                    if (!s.isEmpty() && !"<none>".equals(s)) {
                        wantId = s;
                    }
                }
                if (wantId == null) {
                    return negate;
                }
            }
            double rad = -1.0;
            if (radiusExpr != null) {
                Double d = Expression.toNumber(radiusExpr.evaluate(ctx));
                if (d == null || !Double.isFinite(d) || d < 0.0) {
                    return negate;
                }
                rad = d;
            }
            // Резолвим центр (если задан явно), иначе центр = сам проверяемый игрок
            String explicitDim = null;
            double ex = 0, ey = 0, ez = 0;
            boolean hasExplicitCenter = false;
            if (centerLoc != null) {
                ScriptLocation loc = Places.tryResolveLocation(centerLoc, ctx);
                if (loc == null) return negate;
                explicitDim = loc.world();
                ex = loc.x(); ey = loc.y(); ez = loc.z();
                hasExplicitCenter = true;
            } else if (centerEntity != null) {
                net.minecraft.world.entity.Entity e = centerEntity.first(ctx);
                if (e == null) return negate;
                explicitDim = e.level().dimension().location().toString();
                ex = e.getX(); ey = e.getY(); ez = e.getZ();
                hasExplicitCenter = true;
            } else if (centerPlayer != null) {
                ScriptLocation namedLoc = Places.fromNamed(centerPlayer, ctx);
                if (namedLoc != null) {
                    explicitDim = namedLoc.world();
                    ex = namedLoc.x(); ey = namedLoc.y(); ez = namedLoc.z();
                    hasExplicitCenter = true;
                } else {
                    ServerPlayer sp = centerPlayer.first(ctx);
                    if (sp == null) return negate;
                    explicitDim = sp.serverLevel().dimension().location().toString();
                    ex = sp.getX(); ey = sp.getY(); ez = sp.getZ();
                    hasExplicitCenter = true;
                }
            }
            final String fId = wantId;
            final double fRad = rad;
            final boolean fHasCenter = hasExplicitCenter;
            final String fDim = explicitDim;
            final double fX = ex, fY = ey, fZ = ez;
            return every(ownerTarget, ctx, p -> {
                String dim = fHasCenter ? fDim : p.serverLevel().dimension().location().toString();
                double cx = fHasCenter ? fX : p.getX();
                double cy = fHasCenter ? fY : p.getY();
                double cz = fHasCenter ? fZ : p.getZ();
                return com.scriptcraft.hud.HudManager.hasWaypoint(p, fId, dim, cx, cy, cz, fRad);
            }, negate);
        }
    }

    /** Проверки видимости неймтегов и теней (v1.5.9): nametag|shadow of <entity> is [not] hidden|visible [for|from <viewer>]. */
    record EntityVisibilityHidden(EntityTarget target, boolean shadow, @Nullable Target viewerTarget, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            net.minecraft.world.entity.Entity e = target.first(ctx);
            if (e == null) return false;
            ServerPlayer viewer = viewerTarget != null ? viewerTarget.first(ctx) : ctx.player();
            boolean hidden = shadow
                    ? EntityVisibilityManager.isShadowHidden(e, viewer)
                    : EntityVisibilityManager.isNametagHidden(e, viewer);
            return hidden != negate;
        }
    }

    /** Проверки многоместного транспорта (v1.4.4): is driver, is passenger, has free seat, is driven. */
    record VehicleCheck(EntityTarget target, @Nullable EntityTarget vehicleTarget, String mode, boolean negate) implements Condition {
        @Override
        public boolean test(ExecutionContext ctx) {
            net.minecraft.world.entity.Entity e = target.first(ctx);
            if (e == null) return false;
            net.minecraft.world.entity.Entity veh = vehicleTarget != null ? vehicleTarget.first(ctx) : null;
            boolean ok = switch (mode) {
                case "driver" -> VehicleManager.isDriver(e, veh);
                case "passenger" -> VehicleManager.isPassengerOnly(e, veh);
                case "free_seat" -> VehicleManager.freeSeatCount(veh != null ? veh : e) > 0;
                case "driven" -> VehicleManager.getDriver(veh != null ? veh : e) != null;
                default -> false;
            };
            return ok != negate;
        }
    }

    /**
     * Условие верно, если оно верно для каждого игрока цели.
     * Никого нет — условие ложно (и для "is", и для "is not"): оффлайн — это не "не крадётся".
     */
    private static boolean every(Target target, ExecutionContext ctx, Predicate<ServerPlayer> test, boolean negate) {
        List<ServerPlayer> players = target.select(ctx);
        if (players.isEmpty()) {
            return false;
        }
        for (ServerPlayer p : players) {
            if (test.test(p) == negate) {
                return false;
            }
        }
        return true;
    }
}
