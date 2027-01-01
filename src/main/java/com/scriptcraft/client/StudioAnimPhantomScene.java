package com.scriptcraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.scriptcraft.client.geo.GeoModelData;
import com.scriptcraft.client.geo.GeoRenderer;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptBlock;
import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Сцена фантомных блоков в 3D-редакторе анимаций игрока (v1.5.8):
 * — Позволяет расставлять любые ванильные, кастомные и GeckoLib-блоки вокруг манекена игрока
 *   (включая захват реального окружения 3×3×3 вокруг вас в мире в 1 клик!);
 * — Для GeckoLib-блоков с анимациями проигрывает выбранный клип синхронно с таймлайном анимации игрока
 *   (с настройкой стартового тика, скорости и цикла — идеально для открывания дверей, рычагов и сцен!).
 */
@OnlyIn(Dist.CLIENT)
public final class StudioAnimPhantomScene {

    public static final class PhantomBlock {
        public String blockId;
        public int dx, dy, dz;
        public Direction facing = Direction.NORTH;
        public String animClip = "";
        public int startTick = 0;
        public float speed = 1.0f;
        public boolean loop = false;
        @Nullable
        public BlockState capturedState = null;

        public PhantomBlock(String blockId, int dx, int dy, int dz, Direction facing) {
            this.blockId = blockId;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            this.facing = facing == null ? Direction.NORTH : facing;
        }
    }

    private static final List<PhantomBlock> BLOCKS = new ArrayList<>();
    private static boolean modalOpen = false;
    private static int selectedIdx = -1;
    private static int listScroll = 0;
    private static final StudioScrollBar listSb = new StudioScrollBar();

    // Поля формы добавления / редактирования фантомного блока
    private static final StudioTextField idField = new StudioTextField().maxLength(96);
    private static final StudioTextField dxField = new StudioTextField().maxLength(6);
    private static final StudioTextField dyField = new StudioTextField().maxLength(6);
    private static final StudioTextField dzField = new StudioTextField().maxLength(6);
    private static final StudioTextField clipField = new StudioTextField().maxLength(64);
    private static final StudioTextField startTickField = new StudioTextField().digitsOnly(5);
    private static final StudioTextField speedField = new StudioTextField().maxLength(6);
    private static Direction editFacing = Direction.NORTH;
    private static boolean editLoop = false;
    private static int activeField = -1; // 0=id, 1=dx, 2=dy, 3=dz, 4=clip, 5=startTick, 6=speed
    private static List<String> suggestions = List.of();

    private record Hit(int x, int y, int w, int h, String id) {}
    private static final List<Hit> hits = new ArrayList<>();
    private record FBox(int idx, int x, int y, int w, int h, StudioTextField tf) {}
    private static final List<FBox> fboxes = new ArrayList<>();

    static {
        idField.setValue("minecraft:oak_stairs");
        dxField.setValue("0");
        dyField.setValue("0");
        dzField.setValue("-1");
        clipField.setValue("");
        startTickField.setValue("0");
        speedField.setValue("1.0");
    }

    private StudioAnimPhantomScene() {
    }

    private static String tr(String ru, String en) {
        return "ru".equals(Messages.language()) ? ru : en;
    }

    public static boolean isModalOpen() {
        return modalOpen;
    }

    public static void setModalOpen(boolean open) {
        modalOpen = open;
        activeField = -1;
        suggestions = List.of();
        if (open && selectedIdx >= 0 && selectedIdx < BLOCKS.size()) {
            loadFormFrom(BLOCKS.get(selectedIdx));
        }
    }

    public static boolean isEmpty() {
        return BLOCKS.isEmpty();
    }

    public static int count() {
        return BLOCKS.size();
    }

    public static void clear() {
        BLOCKS.clear();
        selectedIdx = -1;
    }

    /**
     * Рендерит все фантомные блоки прямо в мировом 3D-PoseStack редактора (где ноги игрока в (0, 0, 0),
     * взгляд игрока направлен в -Z, а 1.0 единица = 1 блок Minecraft).
     */
    public static void renderIn3D(GuiGraphics g, Minecraft mc, PoseStack pose, float playheadTick) {
        if (BLOCKS.isEmpty() || mc == null) return;
        BlockRenderDispatcher brd = mc.getBlockRenderer();
        var buf = g.bufferSource();

        for (PhantomBlock pb : BLOCKS) {
            BlockDefinition def = resolveBlockDef(pb.blockId);
            pose.pushPose();
            pose.translate(pb.dx, pb.dy, pb.dz);

            if (def != null && def.isGeo()) {
                GeoModelData.GeoModel model = GeoRenderer.resolveModel(def.geoModel());
                if (model != null) {
                    GeoModelData.AnimationClip clip = null;
                    float timeSec = 0f;
                    String clipName = pb.animClip != null && !pb.animClip.isBlank()
                            ? pb.animClip.strip()
                            : (def.idleAnimation() != null ? def.idleAnimation().strip() : "");
                    if (!clipName.isEmpty()) {
                        GeoModelData.AnimationFile af = GeoRenderer.resolveAnimations(
                                def.geoAnimation() != null && !def.geoAnimation().isBlank()
                                        ? def.geoAnimation() : def.geoModel());
                        if (af != null) {
                            clip = af.find(clipName);
                        }
                    }
                    if (clip != null) {
                        float relTicks = playheadTick - pb.startTick;
                        if (relTicks < 0f) {
                            timeSec = 0f;
                        } else {
                            float rawSec = (relTicks / 20.0f) * Math.max(0.05f, pb.speed);
                            float len = Math.max(0.001f, clip.lengthSec());
                            if (pb.loop || clip.loopMode() == GeoModelData.LoopMode.LOOP) {
                                timeSec = rawSec % len;
                            } else {
                                timeSec = Math.min(rawSec, len);
                            }
                        }
                    }
                    ResourceLocation tex = GeoRenderer.resolveTexture(def.geoTexture(), def.geoModel(), "block");
                    ResourceLocation glow = GeoRenderer.resolveGlowTexture(def.geoTexture(), def.geoModel(), "block");
                    pose.mulPose(Axis.YP.rotationDegrees(facingToYawDeg(pb.facing)));
                    float sc = def.geoScale() > 0.01f ? def.geoScale() : 1.0f;
                    if (Math.abs(sc - 1.0f) > 0.005f) {
                        pose.scale(sc, sc, sc);
                    }
                    GeoModelData.MolangVars vars = new GeoModelData.MolangVars(timeSec, timeSec, 0f, 0f, 0f);
                    GeoRenderer.renderModel(model, clip, timeSec, vars, pose, buf,
                            tex, glow, 0xF000F0, OverlayTexture.NO_OVERLAY, 1f, 1f, 1f, 1f, null);
                    pose.popPose();
                    continue;
                }
            }

            BlockState state = pb.capturedState != null ? pb.capturedState : resolveBlockState(pb.blockId, pb.facing);
            if (state != null && !state.isAir()) {
                pose.translate(-0.5f, 0.0f, -0.5f);
                try {
                    brd.renderSingleBlock(state, pose, buf, 0xF000F0, OverlayTexture.NO_OVERLAY);
                } catch (Throwable ignored) {
                }
            }
            pose.popPose();
        }
        g.flush();
    }

    /** Захватывает реальное окружение 3×3×3 блоков вокруг игрока в мире (с учётом его направления взгляда!). */
    public static int captureAroundPlayer(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null) return 0;
        BLOCKS.clear();
        selectedIdx = -1;
        BlockPos base = mc.player.blockPosition();
        Direction look = mc.player.getDirection(); // куда смотрит игрок -> в редакторе это -Z!
        int count = 0;
        for (int wy = -1; wy <= 2; wy++) {
            for (int wx = -2; wx <= 2; wx++) {
                for (int wz = -2; wz <= 2; wz++) {
                    BlockPos p = base.offset(wx, wy, wz);
                    BlockState st = mc.level.getBlockState(p);
                    if (st.isAir()) continue;
                    // Переводим (wx, wz) в локальные координаты редактора (взгляд игрока = -Z)
                    int[] loc = worldOffsetToLocal(wx, wz, look);
                    ResourceLocation rl = ForgeRegistries.BLOCKS.getKey(st.getBlock());
                    String id = rl != null ? rl.toString() : "minecraft:stone";
                    if (st.getBlock() instanceof ScriptBlock sb && sb.definition() != null) {
                        id = sb.definition().id();
                    }
                    Direction f = Direction.NORTH;
                    if (st.hasProperty(HorizontalDirectionalBlock.FACING)) {
                        f = rotateDirectionToEditor(st.getValue(HorizontalDirectionalBlock.FACING), look);
                    } else if (st.hasProperty(BlockStateProperties.FACING)) {
                        Direction raw = st.getValue(BlockStateProperties.FACING);
                        f = raw.getAxis().isHorizontal() ? rotateDirectionToEditor(raw, look) : raw;
                    }
                    PhantomBlock pb = new PhantomBlock(id, loc[0], wy, loc[1], f);
                    pb.capturedState = rotateStateToEditor(st, look);
                    BLOCKS.add(pb);
                    count++;
                }
            }
        }
        return count;
    }

    private static int[] worldOffsetToLocal(int wx, int wz, Direction look) {
        // В редакторе лицо игрока направлено в -Z (NORTH), правая рука = +X (EAST)
        return switch (look) {
            case NORTH -> new int[]{wx, wz};
            case SOUTH -> new int[]{-wx, -wz};
            case EAST -> new int[]{wz, -wx};
            case WEST -> new int[]{-wz, wx};
            default -> new int[]{wx, wz};
        };
    }

    private static Direction rotateDirectionToEditor(Direction d, Direction look) {
        if (!d.getAxis().isHorizontal()) return d;
        return switch (look) {
            case SOUTH -> d.getOpposite();
            case EAST -> d.getCounterClockWise();
            case WEST -> d.getClockWise();
            default -> d;
        };
    }

    private static BlockState rotateStateToEditor(BlockState st, Direction look) {
        net.minecraft.world.level.block.Rotation rot = switch (look) {
            case SOUTH -> net.minecraft.world.level.block.Rotation.CLOCKWISE_180;
            case EAST -> net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90;
            case WEST -> net.minecraft.world.level.block.Rotation.CLOCKWISE_90;
            default -> net.minecraft.world.level.block.Rotation.NONE;
        };
        try {
            return st.rotate(rot);
        } catch (Throwable ignored) {
            return st;
        }
    }

    private static float facingToYawDeg(Direction dir) {
        return switch (dir) {
            case SOUTH -> 0f;
            case WEST -> 90f;
            case NORTH -> 180f;
            case EAST -> -90f;
            default -> 180f;
        };
    }

    @Nullable
    private static BlockDefinition resolveBlockDef(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        String clean = rawId.strip().toLowerCase(Locale.ROOT);
        BlockDefinition d = Bindings.current().blockById(clean);
        if (d != null) return d;
        if (!clean.contains(":")) {
            d = Bindings.current().blockById("scriptcraft:" + clean);
        }
        return d;
    }

    @Nullable
    private static BlockState resolveBlockState(String rawId, Direction facing) {
        if (rawId == null || rawId.isBlank()) return null;
        String clean = rawId.strip().toLowerCase(Locale.ROOT);
        ResourceLocation rl = ResourceLocation.tryParse(clean.contains(":") ? clean : "minecraft:" + clean);
        Block blk = rl != null ? ForgeRegistries.BLOCKS.getValue(rl) : null;
        if (blk == null || blk == Blocks.AIR) return null;
        BlockState st = blk.defaultBlockState();
        if (facing != null) {
            if (st.hasProperty(HorizontalDirectionalBlock.FACING) && facing.getAxis().isHorizontal()) {
                st = st.setValue(HorizontalDirectionalBlock.FACING, facing);
            } else if (st.hasProperty(BlockStateProperties.FACING)) {
                st = st.setValue(BlockStateProperties.FACING, facing);
            }
        }
        return st;
    }

    private static void loadFormFrom(PhantomBlock pb) {
        idField.setValue(pb.blockId);
        dxField.setValue(Integer.toString(pb.dx));
        dyField.setValue(Integer.toString(pb.dy));
        dzField.setValue(Integer.toString(pb.dz));
        clipField.setValue(pb.animClip == null ? "" : pb.animClip);
        startTickField.setValue(Integer.toString(pb.startTick));
        speedField.setValue(String.format(Locale.ROOT, "%.2f", pb.speed));
        editFacing = pb.facing;
        editLoop = pb.loop;
    }

    private static PhantomBlock buildFromForm() {
        String id = idField.value().strip();
        if (id.isEmpty()) id = "minecraft:stone";
        int dx = parseInt(dxField.value(), 0);
        int dy = parseInt(dyField.value(), 0);
        int dz = parseInt(dzField.value(), -1);
        PhantomBlock pb = new PhantomBlock(id, dx, dy, dz, editFacing);
        pb.animClip = clipField.value().strip();
        pb.startTick = Math.max(0, parseInt(startTickField.value(), 0));
        pb.speed = Math.max(0.05f, Math.min(10f, parseFloat(speedField.value(), 1.0f)));
        pb.loop = editLoop;
        return pb;
    }

    private static List<String> computeBlockSuggestions(String query) {
        String q = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>(12);
        // Сначала кастомные define block (в том числе Geo с анимациями!)
        for (BlockDefinition bd : Bindings.current().realBlocks().values()) {
            if (q.isEmpty() || bd.id().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(bd.id());
                if (out.size() >= 10) return out;
            }
        }
        for (ResourceLocation rl : ForgeRegistries.BLOCKS.getKeys()) {
            String s = rl.toString();
            if (q.isEmpty() || s.contains(q)) {
                out.add(s);
                if (out.size() >= 12) return out;
            }
        }
        return out;
    }

    private static List<String> computeClipSuggestions(String blockId, String query) {
        BlockDefinition def = resolveBlockDef(blockId);
        if (def == null || !def.isGeo()) return List.of();
        GeoModelData.AnimationFile af = GeoRenderer.resolveAnimations(
                def.geoAnimation() != null && !def.geoAnimation().isBlank() ? def.geoAnimation() : def.geoModel());
        if (af == null) return List.of();
        String q = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String name : af.clips().keySet()) {
            if (q.isEmpty() || name.toLowerCase(Locale.ROOT).contains(q)) {
                out.add(name);
            }
        }
        return out;
    }

    // =========================================================================
    //  МОДАЛЬНОЕ ОКНО НАСТРОЙКИ ФАНТОМНЫХ БЛОКОВ
    // =========================================================================

    public static void renderModal(GuiGraphics g, Font font, int rootX, int rootY, int rootW, int rootH, int mx, int my) {
        hits.clear();
        fboxes.clear();

        int surface = StudioTheme.surface();
        int bar = StudioTheme.bar();
        int edge = StudioTheme.edge();
        int edgeHot = StudioTheme.edgeHot();
        int gold = StudioTheme.gold();
        int accent = StudioTheme.accent();
        int green = StudioTheme.green();
        int red = StudioTheme.red();
        int text = StudioTheme.text();
        int muted = StudioTheme.muted();
        int row = StudioTheme.row();
        int rowHot = StudioTheme.rowHot();

        int mw = Math.min(392, rootW - 18);
        int mh = Math.min(266, rootH - 18);
        int x0 = rootX + (rootW - mw) / 2;
        int y0 = rootY + (rootH - mh) / 2;

        g.pose().pushPose();
        g.pose().translate(0f, 0f, 418f);
        g.fill(rootX, rootY, rootX + rootW, rootY + rootH, 0x88000000);
        NanoVgEngine.nvgFillRoundedSolid(g, x0, y0, mw, mh, 5f, 0xFA121926);
        NanoVgEngine.nvgStrokeRoundedRect(g, x0, y0, mw, mh, 5f, 1.1f, accent, edge);
        g.fill(x0 + 1, y0 + 1, x0 + mw - 1, y0 + 20, bar);
        StudioIcons.drawCube(g, x0 + 11f, y0 + 10.5f, 10f, accent);
        g.drawString(font, tr("Фантом-блоки и синхронизация анимаций (" + BLOCKS.size() + ")",
                "Phantom Blocks & Synced Block Animations (" + BLOCKS.size() + ")"), x0 + 20, y0 + 6, gold, false);
        drawModalBtn(g, font, mx, my, x0 + mw - 19, y0 + 3, 16, 14, "", "close", false, red, row, rowHot, edge, edgeHot, text);
        StudioIcons.drawCloseX(g, x0 + mw - 11f, y0 + 10f, 8.5f, red);

        // Быстрые пресеты сверху
        int py = y0 + 24;
        int px = x0 + 6;
        px = drawModalBtn(g, font, mx, my, px, py, font.width(tr("Захватить мир 3×3×3", "Capture World 3x3x3")) + 10, 15,
                tr("Захватить мир 3×3×3", "Capture World 3x3x3"), "preset:capture", true, green, row, rowHot, edge, edgeHot, text) + 3;
        px = drawModalBtn(g, font, mx, my, px, py, font.width(tr("+ Стул", "+ Chair")) + 8, 15,
                tr("+ Стул", "+ Chair"), "preset:chair", false, accent, row, rowHot, edge, edgeHot, text) + 3;
        px = drawModalBtn(g, font, mx, my, px, py, font.width(tr("+ Спереди", "+ Front")) + 8, 15,
                tr("+ Спереди", "+ Front"), "preset:front", false, accent, row, rowHot, edge, edgeHot, text) + 3;
        drawModalBtn(g, font, mx, my, x0 + mw - 58, py, 52, 15,
                tr("Очистить", "Clear"), "preset:clear", false, red, row, rowHot, edge, edgeHot, text);

        // Левая колонка: список блоков; правая колонка: форма добавления/правки
        int bodyY = py + 19;
        int bodyH = mh - (bodyY - y0) - 6;
        int leftW = Math.max(132, mw * 44 / 100);
        int rightX = x0 + leftW + 8;
        int rightW = mw - leftW - 14;

        g.fill(x0 + 6, bodyY, x0 + 6 + leftW, bodyY + bodyH, 0xFF0C1119);
        g.fill(x0 + 6, bodyY, x0 + 6 + leftW, bodyY + 1, edge);
        g.fill(x0 + 6, bodyY + bodyH - 1, x0 + 6 + leftW, bodyY + bodyH, edge);

        int maxSc = Math.max(0, BLOCKS.size() * 16 - (bodyH - 4));
        listScroll = Math.max(0, Math.min(listScroll, maxSc));
        if (BLOCKS.isEmpty()) {
            g.drawCenteredString(font, tr("Нет блоков", "No blocks"), x0 + 6 + leftW / 2, bodyY + bodyH / 2 - 4, muted);
        } else {
            g.enableScissor(x0 + 7, bodyY + 2, x0 + 5 + leftW, bodyY + bodyH - 2);
            int ry = bodyY + 2 - listScroll;
            for (int i = 0; i < BLOCKS.size(); i++) {
                PhantomBlock pb = BLOCKS.get(i);
                if (ry + 15 >= bodyY && ry <= bodyY + bodyH) {
                    boolean sel = i == selectedIdx;
                    boolean hot = hover(mx, my, x0 + 8, ry, leftW - 24, 15);
                    g.fill(x0 + 8, ry, x0 + 6 + leftW - 7, ry + 15, sel ? 0xFF233856 : (hot ? rowHot : row));
                    String shortId = pb.blockId.contains(":") ? pb.blockId.substring(pb.blockId.indexOf(':') + 1) : pb.blockId;
                    String line = shortId + " (" + pb.dx + "," + pb.dy + "," + pb.dz + ")";
                    if (pb.animClip != null && !pb.animClip.isEmpty()) line = "▶ " + line;
                    g.drawString(font, trim(font, line, leftW - 30), x0 + 11, ry + 4, sel ? gold : text, false);
                    hits.add(new Hit(x0 + 8, ry, leftW - 26, 15, "sel:" + i));
                    drawModalBtn(g, font, mx, my, x0 + 6 + leftW - 20, ry + 1, 13, 13, "", "del:" + i, false, red, row, rowHot, edge, edgeHot, text);
                    StudioIcons.drawCloseX(g, x0 + 6 + leftW - 13.5f, ry + 7.5f, 7f, red);
                }
                ry += 16;
            }
            g.disableScissor();
            listSb.draw(g, x0 + 6 + leftW - 5, bodyY + 2, 4, bodyH - 4, listScroll, maxSc, bodyH - 4, mx, my);
        }

        // Правая колонка: форма
        int fy = bodyY;
        g.drawString(font, tr("ID блока (Tab — подсказки):", "Block ID (Tab — autocomplete):"), rightX, fy, muted, false);
        fy += 10;
        idField.render(g, font, rightX, fy, rightW, 14, activeField == 0, "minecraft:oak_stairs", 0xFF0C1119,
                activeField == 0 ? gold : edge, text, muted);
        fboxes.add(new FBox(0, rightX, fy, rightW, 14, idField));
        fy += 18;

        g.drawString(font, tr("Позиция (dX, dY, dZ) относительно ног:", "Offset (dX, dY, dZ) from feet:"), rightX, fy, muted, false);
        fy += 10;
        int cw = (rightW - 8) / 3;
        dxField.render(g, font, rightX, fy, cw, 14, activeField == 1, "0", 0xFF0C1119, activeField == 1 ? gold : edge, text, muted);
        fboxes.add(new FBox(1, rightX, fy, cw, 14, dxField));
        dyField.render(g, font, rightX + cw + 4, fy, cw, 14, activeField == 2, "0", 0xFF0C1119, activeField == 2 ? gold : edge, text, muted);
        fboxes.add(new FBox(2, rightX + cw + 4, fy, cw, 14, dyField));
        dzField.render(g, font, rightX + (cw + 4) * 2, fy, rightW - (cw + 4) * 2, 14, activeField == 3, "-1", 0xFF0C1119, activeField == 3 ? gold : edge, text, muted);
        fboxes.add(new FBox(3, rightX + (cw + 4) * 2, fy, rightW - (cw + 4) * 2, 14, dzField));
        fy += 18;

        drawModalBtn(g, font, mx, my, rightX, fy, rightW / 2 - 2, 14,
                tr("Поворот: ", "Facing: ") + editFacing.getName().toUpperCase(Locale.ROOT), "cycle:facing", false, accent, row, rowHot, edge, edgeHot, text);
        drawModalBtn(g, font, mx, my, rightX + rightW / 2 + 2, fy, rightW - rightW / 2 - 2, 14,
                tr("Цикл аним.: ", "Anim loop: ") + (editLoop ? "ON" : "OFF"), "toggle:loop", editLoop, green, row, rowHot, edge, edgeHot, text);
        fy += 19;

        BlockDefinition curDef = resolveBlockDef(idField.value());
        boolean isGeo = curDef != null && curDef.isGeo();
        g.drawString(font, isGeo
                ? tr("Geo-анимация блока (Tab — клипы):", "Geo block animation clip (Tab):")
                : tr("Geo-клип (если блок GeckoLib):", "Geo clip (for GeckoLib blocks):"), rightX, fy, isGeo ? green : muted, false);
        fy += 10;
        clipField.render(g, font, rightX, fy, rightW, 14, activeField == 4, tr("например open", "e.g. open"), 0xFF0C1119,
                activeField == 4 ? gold : (isGeo ? green : edge), text, muted);
        fboxes.add(new FBox(4, rightX, fy, rightW, 14, clipField));
        fy += 18;

        int hw = (rightW - 4) / 2;
        g.drawString(font, tr("Старт (тик):", "Start tick:"), rightX, fy, muted, false);
        g.drawString(font, tr("Скорость:", "Speed:"), rightX + hw + 4, fy, muted, false);
        fy += 10;
        startTickField.render(g, font, rightX, fy, hw, 14, activeField == 5, "0", 0xFF0C1119, activeField == 5 ? gold : edge, text, muted);
        fboxes.add(new FBox(5, rightX, fy, hw, 14, startTickField));
        speedField.render(g, font, rightX + hw + 4, fy, rightW - hw - 4, 14, activeField == 6, "1.0", 0xFF0C1119, activeField == 6 ? gold : edge, text, muted);
        fboxes.add(new FBox(6, rightX + hw + 4, fy, rightW - hw - 4, 14, speedField));
        fy += 20;

        int btnW = (rightW - 4) / 2;
        drawModalBtn(g, font, mx, my, rightX, fy, btnW, 16, tr("+ Добавить", "+ Add"), "act:add", true, green, row, rowHot, edge, edgeHot, text);
        boolean canUpd = selectedIdx >= 0 && selectedIdx < BLOCKS.size();
        drawModalBtn(g, font, mx, my, rightX + btnW + 4, fy, rightW - btnW - 4, 16,
                tr("Применить", "Update"), "act:update", canUpd, gold, row, rowHot, edge, edgeHot, text);

        // Выпадающий список автодополнения (ID блока или Geo-клипа)
        if ((activeField == 0 || activeField == 4) && !suggestions.isEmpty()) {
            FBox anchor = activeField == 0 ? fboxes.get(0) : fboxes.get(4);
            int sy = anchor.y + anchor.h + 1;
            int vis = Math.min(6, suggestions.size());
            int sh = vis * 13 + 4;
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 20f);
            g.fill(anchor.x, sy, anchor.x + anchor.w, sy + sh, 0xFC0C111B);
            NanoVgEngine.nvgStrokeRoundedRect(g, anchor.x, sy, anchor.w, sh, 3f, 1f, gold, edge);
            for (int i = 0; i < vis; i++) {
                String sg = suggestions.get(i);
                int sry = sy + 2 + i * 13;
                boolean shot = hover(mx, my, anchor.x + 1, sry, anchor.w - 2, 13);
                if (shot) g.fill(anchor.x + 1, sry, anchor.x + anchor.w - 1, sry + 13, rowHot);
                g.drawString(font, trim(font, sg, anchor.w - 8), anchor.x + 4, sry + 2, shot ? gold : text, false);
                hits.add(new Hit(anchor.x + 1, sry, anchor.w - 2, 13, "sug:" + sg));
            }
            g.pose().popPose();
        }

        g.pose().popPose();
    }

    public static boolean mouseClicked(Font font, int mx, int my, int button) {
        if (!modalOpen) return false;
        if (listSb.mouseClicked(mx, my, button, listScroll, v -> listScroll = v)) return true;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (hover(mx, my, h.x, h.y, h.w, h.h)) {
                handleHit(h.id);
                return true;
            }
        }
        activeField = -1;
        suggestions = List.of();
        for (FBox fb : fboxes) {
            if (hover(mx, my, fb.x, fb.y, fb.w, fb.h)) {
                activeField = fb.idx;
                fb.tf.mouseClicked(font, mx, my, button);
                refreshSuggestions();
                return true;
            }
        }
        return true;
    }

    public static boolean mouseDragged(Font font, int mx, int my) {
        if (!modalOpen) return false;
        if (listSb.mouseDragged(my, v -> listScroll = v)) return true;
        for (FBox fb : fboxes) {
            if (fb.idx == activeField) {
                return fb.tf.mouseDragged(font, mx);
            }
        }
        return true;
    }

    public static void mouseReleased() {
        listSb.mouseReleased();
        for (FBox fb : fboxes) {
            fb.tf.mouseReleased();
        }
    }

    public static boolean mouseScrolled(double delta) {
        if (!modalOpen) return false;
        listScroll = Math.max(0, listScroll - (int) Math.signum(delta) * 16);
        return true;
    }

    public static boolean keyPressed(int key) {
        if (!modalOpen) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (!suggestions.isEmpty()) {
                suggestions = List.of();
                return true;
            }
            setModalOpen(false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB && (activeField == 0 || activeField == 4)) {
            refreshSuggestions();
            if (!suggestions.isEmpty()) {
                if (activeField == 0) idField.setValue(suggestions.get(0));
                else clipField.setValue(suggestions.get(0));
                suggestions = List.of();
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            if (selectedIdx >= 0 && selectedIdx < BLOCKS.size()) {
                BLOCKS.set(selectedIdx, buildFromForm());
            } else {
                BLOCKS.add(buildFromForm());
                selectedIdx = BLOCKS.size() - 1;
            }
            suggestions = List.of();
            return true;
        }
        for (FBox fb : fboxes) {
            if (fb.idx == activeField) {
                fb.tf.keyPressed(key);
                refreshSuggestions();
                return true;
            }
        }
        return true;
    }

    public static boolean charTyped(char ch) {
        if (!modalOpen) return false;
        for (FBox fb : fboxes) {
            if (fb.idx == activeField) {
                fb.tf.charTyped(ch);
                refreshSuggestions();
                return true;
            }
        }
        return true;
    }

    private static void refreshSuggestions() {
        if (activeField == 0) {
            suggestions = computeBlockSuggestions(idField.value());
        } else if (activeField == 4) {
            suggestions = computeClipSuggestions(idField.value(), clipField.value());
        } else {
            suggestions = List.of();
        }
    }

    private static void handleHit(String id) {
        if ("close".equals(id)) {
            setModalOpen(false);
            return;
        }
        if (id.startsWith("sug:")) {
            String val = id.substring(4);
            if (activeField == 0) idField.setValue(val);
            else if (activeField == 4) clipField.setValue(val);
            suggestions = List.of();
            return;
        }
        if (id.startsWith("sel:")) {
            int idx = parseInt(id.substring(4), -1);
            if (idx >= 0 && idx < BLOCKS.size()) {
                selectedIdx = idx;
                loadFormFrom(BLOCKS.get(idx));
            }
            return;
        }
        if (id.startsWith("del:")) {
            int idx = parseInt(id.substring(4), -1);
            if (idx >= 0 && idx < BLOCKS.size()) {
                BLOCKS.remove(idx);
                if (selectedIdx >= BLOCKS.size()) selectedIdx = BLOCKS.size() - 1;
            }
            return;
        }
        switch (id) {
            case "preset:capture" -> {
                int n = captureAroundPlayer(Minecraft.getInstance());
                ClientToasts.push(tr("§aЗахвачено блоков из мира: §f" + n, "§aCaptured world blocks: §f" + n));
            }
            case "preset:chair" -> {
                PhantomBlock pb = new PhantomBlock("minecraft:oak_stairs", 0, 0, 0, Direction.SOUTH);
                BLOCKS.add(pb);
                selectedIdx = BLOCKS.size() - 1;
                loadFormFrom(pb);
            }
            case "preset:front" -> {
                PhantomBlock pb = new PhantomBlock("minecraft:iron_door", 0, 0, -1, Direction.SOUTH);
                BLOCKS.add(pb);
                selectedIdx = BLOCKS.size() - 1;
                loadFormFrom(pb);
            }
            case "preset:clear" -> clear();
            case "cycle:facing" -> {
                Direction[] dirs = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
                int next = 0;
                for (int i = 0; i < dirs.length; i++) {
                    if (dirs[i] == editFacing) { next = (i + 1) % dirs.length; break; }
                }
                editFacing = dirs[next];
            }
            case "toggle:loop" -> editLoop = !editLoop;
            case "act:add" -> {
                PhantomBlock pb = buildFromForm();
                BLOCKS.add(pb);
                selectedIdx = BLOCKS.size() - 1;
                suggestions = List.of();
            }
            case "act:update" -> {
                if (selectedIdx >= 0 && selectedIdx < BLOCKS.size()) {
                    BLOCKS.set(selectedIdx, buildFromForm());
                } else {
                    BLOCKS.add(buildFromForm());
                    selectedIdx = BLOCKS.size() - 1;
                }
                suggestions = List.of();
            }
            default -> {
            }
        }
    }

    private static int drawModalBtn(GuiGraphics g, Font font, int mx, int my, int x, int y, int w, int h,
                                    String label, String id, boolean active, int accentCol,
                                    int row, int rowHot, int edge, int edgeHot, int text) {
        boolean hot = hover(mx, my, x, y, w, h);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, h, 3f, active ? 0xFF233856 : (hot ? rowHot : row));
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 3f, 1f, active ? accentCol : (hot ? edgeHot : edge), edge);
        if (label != null && !label.isEmpty()) {
            String s = trim(font, label, Math.max(6, w - 4));
            g.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - 8) / 2, active ? accentCol : text, false);
        }
        hits.add(new Hit(x, y, w, h, id));
        return x + w;
    }

    private static boolean hover(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    private static String trim(Font font, String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(6, maxW - 6)) + "…";
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.strip()); } catch (Exception e) { return def; }
    }

    private static float parseFloat(String s, float def) {
        try { return Float.parseFloat(s.strip().replace(',', '.')); } catch (Exception e) { return def; }
    }
}
