package com.scriptcraft.registry;

import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Геометрия и формы блоков v1.2.0:
 * - полублоки (slab: bottom=0, top=1, double=2),
 * - вертикальные плиты (vertical_slab: N/S/E/W + double=2),
 * - ступени с авто-углами (stairs: part=0..9 -> bottom/top x straight/inner_left/inner_right/outer_left/outer_right),
 * - соединяющиеся панели/решётки (pane: авто-соединение N/S/E/W с соседями),
 * - скосы/рампы (slope: bottom=0, top=1),
 * - кастомные хитбоксы из define block (hitbox: "x1 y1 z1 x2 y2 z2; ...") с авто-поворотом по facing.
 */
public final class ScriptBlockShapes {
    public static final int PART_BOTTOM = 0;
    public static final int PART_TOP = 1;
    public static final int PART_DOUBLE = 2;

    // Коды part для ступеней (0..9):
    // 0 = bottom straight, 1 = top straight
    // 2 = bottom inner_left, 3 = bottom inner_right, 4 = bottom outer_left, 5 = bottom outer_right
    // 6 = top inner_left, 7 = top inner_right, 8 = top outer_left, 9 = top outer_right

    private static final VoxelShape SLAB_BOTTOM = Block.box(0, 0, 0, 16, 8, 16);
    private static final VoxelShape SLAB_TOP = Block.box(0, 8, 0, 16, 16, 16);

    private static final VoxelShape VSLAB_NORTH = Block.box(0, 0, 8, 16, 16, 16);
    private static final VoxelShape VSLAB_SOUTH = Block.box(0, 0, 0, 16, 16, 8);
    private static final VoxelShape VSLAB_EAST = Block.box(0, 0, 0, 8, 16, 16);
    private static final VoxelShape VSLAB_WEST = Block.box(8, 0, 0, 16, 16, 16);

    // 8 октантов куба для точной сборки любой формы ступеней
    private static final VoxelShape OCT_B_NW = Block.box(0, 0, 0, 8, 8, 8);
    private static final VoxelShape OCT_B_NE = Block.box(8, 0, 0, 16, 8, 8);
    private static final VoxelShape OCT_B_SW = Block.box(0, 0, 8, 8, 8, 16);
    private static final VoxelShape OCT_B_SE = Block.box(8, 0, 8, 16, 8, 16);
    private static final VoxelShape OCT_T_NW = Block.box(0, 8, 0, 8, 16, 8);
    private static final VoxelShape OCT_T_NE = Block.box(8, 8, 0, 16, 16, 8);
    private static final VoxelShape OCT_T_SW = Block.box(0, 8, 8, 8, 16, 16);
    private static final VoxelShape OCT_T_SE = Block.box(8, 8, 8, 16, 16, 16);

    // Кэш ступеней: [facing 0..3 (N,S,W,E)][part 0..9]
    private static final VoxelShape[][] STAIR_CACHE = new VoxelShape[4][10];

    // Панели (16 масок N=1, E=2, S=4, W=8)
    private static final VoxelShape PANE_POST = Block.box(7, 0, 7, 9, 16, 9);
    private static final VoxelShape PANE_NORTH = Block.box(7, 0, 0, 9, 16, 7);
    private static final VoxelShape PANE_SOUTH = Block.box(7, 0, 9, 9, 16, 16);
    private static final VoxelShape PANE_WEST = Block.box(0, 0, 7, 7, 16, 9);
    private static final VoxelShape PANE_EAST = Block.box(9, 0, 7, 16, 16, 9);
    private static final VoxelShape[] PANE_SHAPES = new VoxelShape[16];

    // Скосы (8 ступенек): [facing 0..3][top 0..1]
    private static final VoxelShape[][] SLOPE_SHAPES = new VoxelShape[4][2];

    // Кэш кастомных хитбоксов: строка hitbox -> Map<Direction, VoxelShape>
    private static final Map<String, Map<Direction, VoxelShape>> HITBOX_CACHE = new ConcurrentHashMap<>();

    static {
        for (int mask = 0; mask < 16; mask++) {
            VoxelShape s = PANE_POST;
            if ((mask & 1) != 0) s = Shapes.or(s, PANE_NORTH);
            if ((mask & 2) != 0) s = Shapes.or(s, PANE_EAST);
            if ((mask & 4) != 0) s = Shapes.or(s, PANE_SOUTH);
            if ((mask & 8) != 0) s = Shapes.or(s, PANE_WEST);
            PANE_SHAPES[mask] = s;
        }
        String baseSlopeSpec = "0 0 0 16 2 16; 0 2 2 16 4 16; 0 4 4 16 6 16; 0 6 6 16 8 16; "
                + "0 8 8 16 10 16; 0 10 10 16 12 16; 0 12 12 16 14 16; 0 14 14 16 16 16";
        String topSlopeSpec = "0 14 0 16 16 16; 0 12 2 16 14 16; 0 10 4 16 12 16; 0 8 6 16 10 16; "
                + "0 6 8 16 8 16; 0 4 10 16 6 16; 0 2 12 16 4 16; 0 0 14 16 2 16";
        Map<Direction, VoxelShape> bMap = parseAndRotateHitbox(baseSlopeSpec);
        Map<Direction, VoxelShape> tMap = parseAndRotateHitbox(topSlopeSpec);
        Direction[] hDirs = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        for (int i = 0; i < 4; i++) {
            SLOPE_SHAPES[i][0] = bMap.get(hDirs[i]);
            SLOPE_SHAPES[i][1] = tMap.get(hDirs[i]);
            for (int p = 0; p < 10; p++) {
                STAIR_CACHE[i][p] = buildStairShape(hDirs[i], p);
            }
        }
    }

    private ScriptBlockShapes() {
    }

    public static VoxelShape getShape(@Nullable BlockDefinition def, BlockState state, BlockGetter level, BlockPos pos) {
        if (def == null) {
            return Shapes.block();
        }
        int roll = 0;
        if (def.roll() && level != null && pos != null) {
            try {
                if (level.getBlockEntity(pos) instanceof ScriptBlockEntity sbe) {
                    roll = sbe.roll();
                }
            } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) {
            }
        }
        return getShapeWithRoll(def, state, level, pos, roll);
    }

    public static VoxelShape getShapeWithRoll(@Nullable BlockDefinition def, BlockState state,
                                              @Nullable BlockGetter level, @Nullable BlockPos pos, int explicitRoll) {
        if (def == null) {
            return Shapes.block();
        }
        int roll = def.roll() ? Math.floorMod(explicitRoll, 4) : 0;
        if (def.isGeoHitbox()) {
            Direction dir = def.rotatable() ? state.getValue(ScriptBlock.FACING) : Direction.NORTH;
            return GeoHitboxExtractor.layoutFor(def, dir, roll).originShape();
        }
        VoxelShape shape;
        if (def.hasCustomHitbox()) {
            Map<Direction, VoxelShape> map = HITBOX_CACHE.computeIfAbsent(def.hitbox().strip(), ScriptBlockShapes::parseAndRotateHitbox);
            Direction dir = def.rotatable() ? state.getValue(ScriptBlock.FACING) : Direction.NORTH;
            shape = map.getOrDefault(dir, Shapes.block());
        } else {
            int part = state.getValue(ScriptBlock.PART);
            Direction facing = state.getValue(ScriptBlock.FACING);
            shape = switch (def.shape()) {
                case BlockDefinition.SHAPE_SLAB -> switch (part) {
                    case PART_TOP -> SLAB_TOP;
                    case PART_DOUBLE -> Shapes.block();
                    default -> SLAB_BOTTOM;
                };
                case BlockDefinition.SHAPE_VERTICAL_SLAB -> {
                    if (part == PART_DOUBLE) yield Shapes.block();
                    yield switch (facing) {
                        case SOUTH -> VSLAB_SOUTH;
                        case EAST -> VSLAB_EAST;
                        case WEST -> VSLAB_WEST;
                        default -> VSLAB_NORTH;
                    };
                }
                case BlockDefinition.SHAPE_STAIRS -> STAIR_CACHE[horizIdx(facing)][Math.max(0, Math.min(9, part))];
                case BlockDefinition.SHAPE_PANE -> PANE_SHAPES[computePaneMask(level, pos)];
                case BlockDefinition.SHAPE_SLOPE -> SLOPE_SHAPES[horizIdx(facing)][part == PART_TOP ? 1 : 0];
                default -> Shapes.block();
            };
        }
        if (roll != 0) {
            return rollAround(shape, rollAxis(state, def), roll);
        }
        return shape;
    }

    public static Direction.Axis rollAxis(BlockState state, @Nullable BlockDefinition def) {
        if (def != null && def.rotatable() && state.hasProperty(ScriptBlock.FACING)) {
            Direction facing = state.getValue(ScriptBlock.FACING);
            return facing.getAxis().isVertical() ? Direction.Axis.Y : facing.getAxis();
        }
        return Direction.Axis.Y;
    }

    public static VoxelShape rollAround(VoxelShape shape, Direction.Axis axis, int times) {
        times = Math.floorMod(times, 4);
        if (times == 0 || shape.isEmpty()) {
            return shape;
        }
        VoxelShape result = Shapes.empty();
        for (AABB aabb : shape.toAabbs()) {
            AABB rolled = aabb;
            for (int i = 0; i < times; i++) {
                rolled = rollBoxOnce(rolled, axis);
            }
            result = Shapes.or(result, Shapes.box(rolled.minX, rolled.minY, rolled.minZ, rolled.maxX, rolled.maxY, rolled.maxZ));
        }
        return result.optimize();
    }

    public static AABB rollBoxOnce(AABB b, Direction.Axis axis) {
        return switch (axis) {
            case X -> new AABB(b.minX, 1.0D - b.maxZ, b.minY, b.maxX, 1.0D - b.minZ, b.maxY);
            case Y -> new AABB(1.0D - b.maxZ, b.minY, b.minX, 1.0D - b.minZ, b.maxY, b.maxX);
            case Z -> new AABB(1.0D - b.maxY, b.minX, b.minZ, 1.0D - b.minY, b.maxX, b.maxZ);
        };
    }

    public static VoxelShape getPaneShapeByMask(int mask) {
        return PANE_SHAPES[mask & 15];
    }

    public static int computePaneMask(@Nullable BlockGetter level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return 2 | 8; // В инвентаре / без мира — плоская панель W-E
        }
        int mask = 0;
        if (connectsPaneTo(level, pos, Direction.NORTH)) mask |= 1;
        if (connectsPaneTo(level, pos, Direction.EAST)) mask |= 2;
        if (connectsPaneTo(level, pos, Direction.SOUTH)) mask |= 4;
        if (connectsPaneTo(level, pos, Direction.WEST)) mask |= 8;
        return mask;
    }

    private static boolean connectsPaneTo(BlockGetter level, BlockPos pos, Direction dir) {
        BlockPos adjPos = pos.relative(dir);
        BlockState adj;
        try {
            adj = level.getBlockState(adjPos);
        } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) {
            return false;
        }
        if (adj.isAir()) return false;
        if (adj.getBlock() instanceof ScriptBlock sb) {
            BlockDefinition d = sb.definition();
            if (d != null && BlockDefinition.SHAPE_PANE.equals(d.shape())) {
                return true;
            }
        }
        String clsName = adj.getBlock().getClass().getSimpleName();
        if (clsName.contains("Pane") || clsName.contains("IronBars") || clsName.contains("Wall")) {
            return true;
        }
        return adj.isFaceSturdy(level, adjPos, dir.getOpposite());
    }

    public static boolean isTopStairsPart(int part) {
        return part == 1 || part >= 6;
    }

    public static int encodeStairsPart(boolean top, StairsShape shape) {
        return switch (shape) {
            case STRAIGHT -> top ? 1 : 0;
            case INNER_LEFT -> top ? 6 : 2;
            case INNER_RIGHT -> top ? 7 : 3;
            case OUTER_LEFT -> top ? 8 : 4;
            case OUTER_RIGHT -> top ? 9 : 5;
        };
    }

    public static int computeStairsPart(BlockState selfState, BlockGetter level, BlockPos pos, boolean top) {
        Direction facing = selfState.getValue(ScriptBlock.FACING);
        if (facing.getAxis().isVertical()) facing = Direction.NORTH;
        // В наших ступенях модель ступеньки поднимается к ЮГУ при facing=NORTH (лицевая сторона ступеньки смотрит на игрока = NORTH, спинка сзади = SOUTH)
        Direction backDir = facing.getOpposite();
        Direction frontDir = facing;

        // 1. Проверяем блок позади спинки (даёт OUTER_LEFT / OUTER_RIGHT)
        BlockState behind = level.getBlockState(pos.relative(backDir));
        StairInfo bInfo = stairInfoOf(behind);
        if (bInfo != null && bInfo.top == top && bInfo.facing.getAxis() != facing.getAxis()) {
            if (canTakeShape(selfState, level, pos, bInfo.facing, top)) {
                if (bInfo.facing == facing.getCounterClockWise()) {
                    return encodeStairsPart(top, StairsShape.OUTER_LEFT);
                }
                return encodeStairsPart(top, StairsShape.OUTER_RIGHT);
            }
        }

        // 2. Проверяем блок спереди ступеньки (даёт INNER_LEFT / INNER_RIGHT)
        BlockState front = level.getBlockState(pos.relative(frontDir));
        StairInfo fInfo = stairInfoOf(front);
        if (fInfo != null && fInfo.top == top && fInfo.facing.getAxis() != facing.getAxis()) {
            if (canTakeShape(selfState, level, pos, fInfo.facing.getOpposite(), top)) {
                if (fInfo.facing == facing.getCounterClockWise()) {
                    return encodeStairsPart(top, StairsShape.INNER_LEFT);
                }
                return encodeStairsPart(top, StairsShape.INNER_RIGHT);
            }
        }

        return encodeStairsPart(top, StairsShape.STRAIGHT);
    }

    private static boolean canTakeShape(BlockState selfState, BlockGetter level, BlockPos pos, Direction checkDir, boolean top) {
        BlockState side = level.getBlockState(pos.relative(checkDir));
        StairInfo sInfo = stairInfoOf(side);
        if (sInfo == null) return true;
        Direction selfFacing = selfState.getValue(ScriptBlock.FACING);
        return sInfo.facing != selfFacing || sInfo.top != top;
    }

    private record StairInfo(Direction facing, boolean top) {
    }

    @Nullable
    private static StairInfo stairInfoOf(BlockState state) {
        if (state.getBlock() instanceof ScriptBlock sb) {
            BlockDefinition d = sb.definition();
            if (d != null && BlockDefinition.SHAPE_STAIRS.equals(d.shape())) {
                Direction f = state.getValue(ScriptBlock.FACING);
                if (f.getAxis().isHorizontal()) {
                    return new StairInfo(f, isTopStairsPart(state.getValue(ScriptBlock.PART)));
                }
            }
        } else if (state.getBlock() instanceof StairBlock) {
            // Совместимость с ванильными ступенями! (в ванили FACING ступени указывает на СПИНКУ, т.е. противоположен нашему лицу)
            Direction vf = state.getValue(StairBlock.FACING).getOpposite();
            boolean vTop = state.getValue(StairBlock.HALF) == Half.TOP;
            return new StairInfo(vf, vTop);
        }
        return null;
    }

    private static int horizIdx(Direction dir) {
        return switch (dir) {
            case SOUTH -> 1;
            case WEST -> 2;
            case EAST -> 3;
            default -> 0; // NORTH
        };
    }

    private static VoxelShape buildStairShape(Direction facing, int part) {
        boolean top = isTopStairsPart(part);
        VoxelShape base = top ? SLAB_TOP : SLAB_BOTTOM;
        // Для facing=NORTH игрок смотрит с севера на юг: спинка ступеньки находится на ЮГЕ (SW + SE)
        // INNER добавляет ещё 1 передний квадрант, OUTER оставляет только 1 задний квадрант
        int kind = switch (part) {
            case 2, 6 -> 1; // inner_left
            case 3, 7 -> 2; // inner_right
            case 4, 8 -> 3; // outer_left
            case 5, 9 -> 4; // outer_right
            default -> 0;   // straight
        };
        // Квадранты в локальных координатах facing=NORTH: BL=SE, BR=SW, FL=NE, FR=NW
        // (если смотреть со стороны игрока с севера на юг, слева от блока — ВОСТОК, справа — ЗАПАД;
        //  в ванили LEFT = против часовой стрелки от взгляда в спинку = WEST при спинке SOUTH -> проверим:
        //  при взгляде игрока на ЮГ (спинка на юге): слева = EAST, справа = WEST. В ванильном StairBlock
        //  FACING=SOUTH (спинка на юге): CounterClockWise от SOUTH = EAST -> LEFT = EAST!)
        boolean qNW = false, qNE = false, qSW = false, qSE = false;
        switch (kind) {
            case 0 -> { qSW = true; qSE = true; }                       // straight (задняя половина ЮГ)
            case 1 -> { qSW = true; qSE = true; qNE = true; }           // inner_left (+передний левый = NE)
            case 2 -> { qSW = true; qSE = true; qNW = true; }           // inner_right (+передний правый = NW)
            case 3 -> { qSE = true; }                                   // outer_left (только задний левый = SE)
            case 4 -> { qSW = true; }                                   // outer_right (только задний правый = SW)
        }
        // Поворачиваем флаги квадрантов из NORTH в целевой facing
        int turns = switch (facing) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        for (int t = 0; t < turns; t++) {
            // Поворот по часовой стрелке сверху: NW -> NE -> SE -> SW -> NW
            boolean tmp = qNW;
            qNW = qSW;
            qSW = qSE;
            qSE = qNE;
            qNE = tmp;
        }
        VoxelShape res = base;
        // Для нижних ступеней (top == false) основа снизу (SLAB_BOTTOM), а ступенька поднимается ВВЕРХ (OCT_T_*);
        // для перевёрнутых верхних ступеней (top == true) основа сверху (SLAB_TOP), а выступ уходит ВНИЗ (OCT_B_*).
        if (qNW) res = Shapes.or(res, top ? OCT_B_NW : OCT_T_NW);
        if (qNE) res = Shapes.or(res, top ? OCT_B_NE : OCT_T_NE);
        if (qSW) res = Shapes.or(res, top ? OCT_B_SW : OCT_T_SW);
        if (qSE) res = Shapes.or(res, top ? OCT_B_SE : OCT_T_SE);
        return res.optimize();
    }

    private static Map<Direction, VoxelShape> parseAndRotateHitbox(String raw) {
        Map<Direction, VoxelShape> out = new EnumMap<>(Direction.class);
        for (Direction d : Direction.values()) {
            out.put(d, Shapes.empty());
        }
        String[] segments = raw.split("[;|]");
        boolean anyValid = false;
        for (String seg : segments) {
            String s = seg.strip().replace(',', ' ');
            if (s.isEmpty()) continue;
            String[] nums = s.split("\\s+");
            if (nums.length < 6) continue;
            try {
                double x1 = Double.parseDouble(nums[0]);
                double y1 = Double.parseDouble(nums[1]);
                double z1 = Double.parseDouble(nums[2]);
                double x2 = Double.parseDouble(nums[3]);
                double y2 = Double.parseDouble(nums[4]);
                double z2 = Double.parseDouble(nums[5]);
                double minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
                double minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
                double minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);
                anyValid = true;
                for (Direction d : Direction.values()) {
                    double[] r = rotateBoxFromNorth(minX, minY, minZ, maxX, maxY, maxZ, d);
                    out.put(d, Shapes.or(out.get(d), Block.box(r[0], r[1], r[2], r[3], r[4], r[5])));
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (!anyValid) {
            for (Direction d : Direction.values()) {
                out.put(d, Shapes.block());
            }
        }
        return out;
    }

    private static double[] rotateBoxFromNorth(double x1, double y1, double z1, double x2, double y2, double z2, Direction dir) {
        return switch (dir) {
            case NORTH -> new double[]{x1, y1, z1, x2, y2, z2};
            case SOUTH -> new double[]{16.0 - x2, y1, 16.0 - z2, 16.0 - x1, y2, 16.0 - z1};
            case EAST -> new double[]{16.0 - z2, y1, x1, 16.0 - z1, y2, x2};
            case WEST -> new double[]{z1, y1, 16.0 - x2, z2, y2, 16.0 - x1};
            case UP -> new double[]{x1, 16.0 - z2, y1, x2, 16.0 - z1, y2};
            case DOWN -> new double[]{x1, z1, 16.0 - y2, x2, z2, 16.0 - y1};
        };
    }
}
