package com.scriptcraft.script.runtime;

import com.scriptcraft.lang.Messages;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptBlock;
import com.scriptcraft.registry.ScriptBlockEntity;
import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Общий хелпер для чтения, изменения, переключения и парсинга свойств любых блоков
 * (ванильных, модовых, 3D Geo и обычных JSON-моделей) и их BlockEntity NBT.
 */
public final class BlockStateHelper {
    private static final List<String> TOGGLE_PRIORITY = List.of(
            "open", "powered", "lit", "enabled", "triggered", "inverted", "occupied", "extended"
    );

    public record ParsedBlockSpec(String blockId, @Nullable String propsSpec, @Nullable String nbtSpec) {
    }

    public record LevelPos(ServerLevel level, BlockPos pos) {
    }

    private BlockStateHelper() {
    }

    /** Разбирает "minecraft:lever[face=wall,powered=true]{CustomName:'\"A\"'}". */
    public static ParsedBlockSpec parseBlockSpec(String raw) {
        String s = raw == null ? "" : raw.strip();
        String nbt = null;
        String props = null;

        int braceIdx = s.indexOf('{');
        if (braceIdx >= 0 && s.endsWith("}")) {
            nbt = s.substring(braceIdx).strip();
            s = s.substring(0, braceIdx).strip();
        }
        int bracketOpen = s.indexOf('[');
        if (bracketOpen >= 0 && s.endsWith("]")) {
            props = s.substring(bracketOpen + 1, s.length() - 1).strip();
            s = s.substring(0, bracketOpen).strip();
        }
        return new ParsedBlockSpec(s, props, nbt);
    }

    /** Собирает BlockState по ID + необязательным [props] и extraProps. */
    public static BlockState buildState(String rawBlock, @Nullable String extraProps) {
        ParsedBlockSpec spec = parseBlockSpec(rawBlock);
        String id = spec.blockId().toLowerCase(Locale.ROOT);
        Block block = Bindings.current().resolveBlock(id);
        if (block == null) {
            throw new ScriptRuntimeException(Messages.get("effect.unknown_block", rawBlock));
        }
        BlockState state = block.defaultBlockState();
        if (spec.propsSpec() != null && !spec.propsSpec().isBlank()) {
            state = applyPropertiesStringToState(state, spec.propsSpec());
        }
        if (extraProps != null && !extraProps.isBlank()) {
            state = applyPropertiesStringToState(state, extraProps);
        }
        return state;
    }

    @Nullable
    public static LevelPos resolveBlockLocation(Expression locExpr, ExecutionContext ctx) {
        if (ctx.server() == null) {
            return null;
        }
        ScriptLocation loc = Expression.LocationOffset.resolveBaseLocation(locExpr, ctx);
        if (loc == null && ctx.player() != null) {
            String evEnc = Places.eventBlockLocation(ctx.player(), ctx);
            if (evEnc != null) {
                loc = ScriptLocation.decode(evEnc);
            }
        }
        if (loc == null) {
            return null;
        }
        ServerLevel lvl;
        try {
            lvl = Places.level(ctx.server(), loc);
        } catch (RuntimeException e) {
            return null;
        }
        return new LevelPos(lvl, BlockPos.containing(loc.x(), loc.y(), loc.z()));
    }

    public static BlockState applyPropertiesStringToState(BlockState state, String rawProps) {
        String cleaned = rawProps.strip();
        if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).strip();
        }
        if (cleaned.isEmpty()) {
            return state;
        }
        BlockState cur = state;
        for (String pair : cleaned.split("[,;]")) {
            String p = pair.strip();
            if (p.isEmpty()) continue;
            int eq = p.indexOf('=');
            if (eq <= 0) {
                eq = p.indexOf(':');
            }
            if (eq <= 0) continue;
            String key = p.substring(0, eq).strip().toLowerCase(Locale.ROOT);
            String val = normalizeBoolToken(p.substring(eq + 1).strip().toLowerCase(Locale.ROOT));
            Property<?> prop = findProperty(cur, key);
            if (prop != null) {
                cur = applyPropertyValue(cur, prop, val);
            }
        }
        return cur;
    }

    public static void setProperty(ServerLevel level, BlockPos pos, String propName, String rawValue) {
        BlockState state = level.getBlockState(pos);
        String key = propName.strip().toLowerCase(Locale.ROOT);
        String val = normalizeBoolToken(rawValue.strip().toLowerCase(Locale.ROOT));

        if ("roll".equals(key)) {
            ScriptBlockEntity sbe = ScriptBlock.getOrCreateBlockEntity(level, pos);
            if (sbe == null) return;
            int rollVal;
            try {
                rollVal = Integer.parseInt(val);
            } catch (NumberFormatException e) {
                rollVal = switch (val) {
                    case "east" -> 1;
                    case "south" -> 2;
                    case "west" -> 3;
                    default -> 0;
                };
            }
            if (state.getBlock() instanceof ScriptBlock sb && sb.definition() != null && sb.definition().isAutoHitbox()) {
                sb.removeGeoColliders(level, pos, state, sb.definition());
                sbe.setRoll(rollVal);
                sb.placeGeoColliders(level, pos, state, sb.definition());
            } else {
                sbe.setRoll(rollVal);
            }
            return;
        }

        if ("collision".equals(key)) {
            ScriptBlockEntity sbe = ScriptBlock.getOrCreateBlockEntity(level, pos);
            if (sbe == null) return;
            if ("reset".equals(val) || "default".equals(val) || "auto".equals(val)) {
                sbe.setDynamicCollision(-1);
            } else {
                boolean solid = "true".equals(val);
                sbe.setDynamicCollision(solid ? 1 : 0);
            }
            return;
        }

        Property<?> prop = findProperty(state, key);
        if (prop == null) {
            return;
        }
        BlockState next = applyPropertyValue(state, prop, val);
        if (next == state) {
            return;
        }
        applyNewBlockState(level, pos, state, next);
    }

    public static void setProperties(ServerLevel level, BlockPos pos, String rawProps) {
        BlockState state = level.getBlockState(pos);
        BlockState next = applyPropertiesStringToState(state, rawProps);
        if (next != state) {
            applyNewBlockState(level, pos, state, next);
        }
    }

    public static void rotateBlock(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Property<?> facingProp = findProperty(state, "facing");
        if (facingProp instanceof DirectionProperty dp) {
            Direction cur = state.getValue(dp);
            Direction next = cur.getAxis().isHorizontal() ? cur.getClockWise() : cur;
            if (dp.getPossibleValues().contains(next) && next != cur) {
                applyNewBlockState(level, pos, state, state.setValue(dp, next));
                return;
            }
        }
        if (state.getBlock() instanceof ScriptBlock sb && sb.definition() != null && sb.definition().roll()
                && level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
            if (sb.definition().isAutoHitbox()) {
                sb.removeGeoColliders(level, pos, state, sb.definition());
                sbe.setRoll(sbe.roll() + 1);
                sb.placeGeoColliders(level, pos, state, sb.definition());
            } else {
                sbe.setRoll(sbe.roll() + 1);
            }
        }
    }

    public static void toggleProperty(ServerLevel level, BlockPos pos, @Nullable String propName) {
        BlockState state = level.getBlockState(pos);
        if (propName != null && !propName.isBlank()) {
            String key = propName.strip().toLowerCase(Locale.ROOT);
            if ("roll".equals(key)) {
                if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
                    setProperty(level, pos, "roll", String.valueOf((sbe.roll() + 1) % 4));
                }
                return;
            }
            Property<?> prop = findProperty(state, key);
            if (prop != null) {
                BlockState next = cycleProperty(state, prop);
                if (next != state) {
                    applyNewBlockState(level, pos, state, next);
                }
            }
            return;
        }
        for (String candidate : TOGGLE_PRIORITY) {
            Property<?> prop = findProperty(state, candidate);
            if (prop instanceof BooleanProperty bp) {
                applyNewBlockState(level, pos, state, state.setValue(bp, !state.getValue(bp)));
                return;
            }
        }
        rotateBlock(level, pos);
    }

    public static String getPropertyValue(ServerLevel level, BlockPos pos, String propName) {
        BlockState state = level.getBlockState(pos);
        String key = propName.strip().toLowerCase(Locale.ROOT);
        if ("roll".equals(key)) {
            if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
                return String.valueOf(sbe.roll());
            }
            return "0";
        }
        if ("collision".equals(key)) {
            if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe && sbe.dynamicCollision() >= 0) {
                return String.valueOf(sbe.dynamicCollision() > 0);
            }
            if (state.getBlock() instanceof ScriptBlock sb && sb.definition() != null) {
                return String.valueOf(sb.definition().collision());
            }
            return String.valueOf(!state.getCollisionShape(level, pos).isEmpty());
        }
        if ("properties".equals(key) || "state".equals(key)) {
            return formatAllProperties(state);
        }
        Property<?> prop = findProperty(state, key);
        if (prop == null) {
            return "none";
        }
        return propertyValueName(state, prop);
    }

    public static boolean hasProperty(ServerLevel level, BlockPos pos, String propName) {
        BlockState state = level.getBlockState(pos);
        String key = propName.strip().toLowerCase(Locale.ROOT);
        if ("roll".equals(key) && level.getBlockEntity(pos) instanceof ScriptBlockEntity) {
            return true;
        }
        return findProperty(state, key) != null;
    }

    public static boolean isBooleanPropertyTrue(ServerLevel level, BlockPos pos, String propName) {
        String val = getPropertyValue(level, pos, propName);
        return "true".equalsIgnoreCase(val);
    }

    public static void applyNbt(ServerLevel level, BlockPos pos, @Nullable String nbtText, boolean merge) {
        if (nbtText == null || nbtText.isBlank()) {
            return;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) {
            return;
        }
        CompoundTag parsed;
        try {
            parsed = TagParser.parseTag(nbtText.strip());
        } catch (Exception e) {
            throw new ScriptRuntimeException(Messages.get("nbt.bad_path", nbtText));
        }
        CompoundTag target = merge ? be.saveWithoutMetadata() : new CompoundTag();
        target.merge(parsed);
        target.putInt("x", pos.getX());
        target.putInt("y", pos.getY());
        target.putInt("z", pos.getZ());
        be.load(target);
        be.setChanged();
        BlockState st = level.getBlockState(pos);
        level.sendBlockUpdated(pos, st, st, Block.UPDATE_ALL);
    }

    private static void applyNewBlockState(ServerLevel level, BlockPos pos, BlockState oldState, BlockState next) {
        ScriptBlock sb = next.getBlock() instanceof ScriptBlock s ? s : null;
        BlockDefinition def = sb != null ? sb.definition() : null;
        boolean rebuildColliders = def != null && def.isAutoHitbox();
        if (rebuildColliders) {
            sb.removeGeoColliders(level, pos, oldState, def);
        }
        level.setBlock(pos, next, Block.UPDATE_ALL);
        if (rebuildColliders) {
            sb.placeGeoColliders(level, pos, next, def);
        }
        level.updateNeighborsAt(pos, next.getBlock());
        Property<?> facingProp = findProperty(next, "facing");
        if (facingProp instanceof DirectionProperty dp) {
            Direction opp = next.getValue(dp).getOpposite();
            level.updateNeighborsAt(pos.relative(opp), next.getBlock());
        }
    }

    private static String formatAllProperties(BlockState state) {
        StringBuilder sb = new StringBuilder();
        for (Property<?> p : state.getProperties()) {
            if (!sb.isEmpty()) sb.append(',');
            sb.append(p.getName()).append('=').append(propertyValueName(state, p));
        }
        return sb.toString();
    }

    @Nullable
    private static Property<?> findProperty(BlockState state, String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (Property<?> p : state.getProperties()) {
            if (p.getName().equalsIgnoreCase(lower)) {
                return p;
            }
        }
        if ("direction".equals(lower)) {
            return findProperty(state, "facing");
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState applyPropertyValue(BlockState state, Property prop, String rawVal) {
        Optional<?> opt = prop.getValue(rawVal);
        if (opt.isPresent()) {
            return state.setValue(prop, (Comparable) opt.get());
        }
        if (prop instanceof IntegerProperty ip) {
            try {
                int v = Integer.parseInt(rawVal);
                if (ip.getPossibleValues().contains(v)) {
                    return state.setValue(ip, v);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (prop instanceof EnumProperty ep) {
            for (Object candidate : ep.getPossibleValues()) {
                if (candidate.toString().equalsIgnoreCase(rawVal)) {
                    return state.setValue(ep, (Comparable) candidate);
                }
            }
        }
        return state;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState cycleProperty(BlockState state, Property prop) {
        if (prop instanceof BooleanProperty bp) {
            return state.setValue(bp, !state.getValue(bp));
        }
        var values = List.copyOf(prop.getPossibleValues());
        if (values.isEmpty()) return state;
        Object cur = state.getValue(prop);
        int idx = values.indexOf(cur);
        Object next = values.get((idx + 1) % values.size());
        return state.setValue(prop, (Comparable) next);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String propertyValueName(BlockState state, Property prop) {
        return prop.getName((Comparable) state.getValue(prop));
    }

    private static String normalizeBoolToken(String raw) {
        return switch (raw) {
            case "yes", "on" -> "true";
            case "no", "off" -> "false";
            default -> raw;
        };
    }
}
