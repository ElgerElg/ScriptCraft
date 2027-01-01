package com.scriptcraft.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import com.scriptcraft.client.ClientUiSettings.AnimPanelState;
import com.scriptcraft.client.StudioAnimModel.AnimDoc;
import com.scriptcraft.client.StudioAnimModel.BoneId;
import com.scriptcraft.client.StudioAnimModel.Channel;
import com.scriptcraft.client.StudioAnimModel.EaseCurve;
import com.scriptcraft.client.StudioAnimModel.KeyPoint;
import com.scriptcraft.client.StudioAnimModel.KeyRef;
import com.scriptcraft.client.StudioAnimModel.LoopMode;
import com.scriptcraft.client.geo.PlayerPropLayer;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.StudioExplorerPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Pose;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Полноценный 3D-редактор анимаций игрока в Студии:
 * — Строгий ортогональный 3D-Гизмо в суставе (X вправо, Y строго вверх, Z вперёд) + 2 отдельные
 *   стрелки изгиба Bendy-lib (B — угол, D — направление) посередине сгибаемых костей без слияния;
 * — Настоящий перспективный предпросмотр от 1-го лица (1P, FOV 75°) из глаз игрока;
 * — Отсоединяемые, сворачиваемые и масштабируемые панели (Скелет, Инспектор, Таймлайн)
 *   с сохранением всех пропорций на клиенте (client-ui.properties).
 */
@OnlyIn(Dist.CLIENT)
public final class StudioAnimEditor {
    private static int SURFACE = 0xF2161D29;
    private static int SURFACE_FLOAT = 0xF7141B27;
    private static int BAR = 0xF518202D;
    private static int EDGE = 0xFF2B364A;
    private static int EDGE_HOT = 0xFF425474;
    private static int GOLD = 0xFFF0B85B;
    private static int ACCENT = 0xFF58A6FF;
    private static int GREEN = 0xFF4CC38A;
    private static int RED = 0xFFE56B6F;
    private static final int PURPLE = 0xFFA855F7;
    private static final int PINK = 0xFFEC4899;
    private static int TEXT = 0xFFE8EDF5;
    private static int MUTED = 0xFF8A96AA;
    private static int ROW = 0xFF1D2636;
    private static int ROW_HOT = 0xFF27344A;

    public static void syncTheme() {
        SURFACE = StudioTheme.surface();
        SURFACE_FLOAT = StudioTheme.surfaceFloat();
        BAR = StudioTheme.bar();
        EDGE = StudioTheme.edge();
        EDGE_HOT = StudioTheme.edgeHot();
        GOLD = StudioTheme.gold();
        ACCENT = StudioTheme.accent();
        GREEN = StudioTheme.green();
        RED = StudioTheme.red();
        TEXT = StudioTheme.text();
        MUTED = StudioTheme.muted();
        ROW = StudioTheme.row();
        ROW_HOT = StudioTheme.rowHot();
    }

    public enum ToolMode { ROTATE, MOVE, SCALE, PIVOT }

    public enum PanelId {
        LEFT("left"), RIGHT("right"), TIMELINE("tl");
        public final String key;
        PanelId(String key) { this.key = key; }
        public AnimPanelState state() { return ClientUiSettings.animPanel(key); }
    }

    private static final AnimDoc DOC = new AnimDoc();
    private static boolean initialized = false;
    private static BoneId selectedBone = BoneId.RIGHT_ARM;
    private static ToolMode toolMode = ToolMode.ROTATE;
    /** -1 = свободная ось, 0 = X, 1 = Y, 2 = Z. */
    private static int axisLock = -1;
    /** Временный Easing только для пустого тика, если пользователь выбрал кривую до создания кадра. */
    private static EaseCurve pendingEase = null;
    private static int pendingEaseTick = -1;
    private static long lastRowClickMs = 0L;
    private static String lastRowClickKey = "";

    // Воспроизведение и таймлайн
    private static boolean playing = false;
    private static float playhead = 0f;
    private static float playbackSpeed = 1.0f;
    private static long lastPlayNano = System.nanoTime();
    /** Раскрытые кости в дереве таймлайна (показывают каналы Rot/Pos/Scale/Bend/Pivot прямо под костью). */
    private static final java.util.EnumSet<BoneId> expandedTimelineBones = java.util.EnumSet.noneOf(BoneId.class);
    /** Авто-создание неизменяемых удерживающих кадров у конечностей (включено по умолчанию, v1.5.8). */
    private static boolean autoHoldKeys = true;
    /** Показывать плащ, привязанные 3D-пропы и прозрачный живой фон мира во вьюпорте (v1.5.8). */
    private static boolean showCape = true;
    private static boolean showProps = true;
    private static boolean worldBackdrop = false;
    private static volatile boolean renderingViewportPreview = false;
    private static float pxPerTick = 9.0f;
    private static int timelineScrollX = 0;
    private static int timelineScrollY = 0;
    private static int timelineMaxScrollY = 0;
    private static int leftBonesScroll = 0;
    private static int leftBonesMaxScroll = 0;
    private static int inspectorScroll = 0;
    private static int inspectorMaxScroll = 0;
    private static final StudioScrollBar leftBonesSb = new StudioScrollBar();
    private static final StudioScrollBar inspectorSb = new StudioScrollBar();
    private static final StudioScrollBar timelineSb = new StudioScrollBar();
    private static final StudioScrollBar openModalSb = new StudioScrollBar();
    private static final StudioScrollBar easeModalSb = new StudioScrollBar();
    private static final StudioScrollBar nextModalSb = new StudioScrollBar();
    private static final Set<KeyRef> selectedKeys = new LinkedHashSet<>();

    private record TimelineRow(BoneId bone, @org.jetbrains.annotations.Nullable Channel channel) {
        boolean isBoneHeader() { return channel == null; }
    }
    private static final List<TimelineRow> lastTimelineRows = new ArrayList<>();

    private record CopiedKey(BoneId bone, Channel ch, int relTick, float value, EaseCurve ease) {}
    private static final List<CopiedKey> keyClipboard = new ArrayList<>();

    // Камера 3-го лица и 1-го лица
    private static float camYaw = 26f;
    private static float camPitch = 16f;
    private static float camZoom = 1.0f;
    private static float camPanX = 0f;
    private static float camPanY = 0f;
    private static boolean firstPersonPreview = false;
    private static float fpYaw = 0f;
    private static float fpPitch = 20f;
    private static boolean showGrid = true;

    private static final Matrix4f lastEntityToScreen = new Matrix4f();

    // Прямоугольники панелей и порядок Z плавающих панелей (последний — самый верхний)
    private static final int[][] panelRects = new int[3][4]; // [PanelId.ordinal()][x, y, w, h]
    private static final List<PanelId> floatOrder = new ArrayList<>(List.of(PanelId.LEFT, PanelId.RIGHT, PanelId.TIMELINE));
    private static int vpX, vpY, vpW, vpH;

    // Состояние перетаскивания мыши
    private enum DragKind {
        NONE, ORBIT, PAN, GIZMO_POSE, SCRUB_PLAYHEAD, DRAG_END_TICK, MARQUEE_SELECT, MOVE_KEYS, VALUE_SCRUB,
        DOCK_RESIZE, FLOAT_MOVE, FLOAT_RESIZE
    }
    private static DragKind dragKind = DragKind.NONE;
    private static PanelId dragPanel = null;
    private static int dragResizeMask = 0; // 1=W, 2=E, 4=N, 8=S
    private static float dragPanelOrigRatio, dragPanelOrigFx, dragPanelOrigFy, dragPanelOrigFw, dragPanelOrigFh;

    private static int dragStartX, dragStartY, dragCurX, dragCurY;
    private static float dragStartYaw, dragStartPitch, dragStartPanX, dragStartPanY;
    /** Индекс ручки Гизмо: -1=свободно, 0=X, 1=Y, 2=Z, 3=BendAngle(B), 4=BendDir(D). */
    private static int dragGizmoHandle = -1;
    private static float dragInitA, dragInitB, dragInitC;
    private static final float[] dragJacX = new float[5];
    private static final float[] dragJacY = new float[5];
    private static Channel scrubChannel = null;
    private static float scrubInitVal = 0f;
    private static int dragKeyOriginTick = 0;
    private static int dragEndTickFadeSpan = 5;
    private static final List<CopiedKey> dragMovingSnapshot = new ArrayList<>();

    // Поля ввода инспектора и диалогов (индексы 0..13 заняты channelFields!)
    private static final int FLD_END = 20;
    private static final int FLD_FADE = 21;
    private static final int FLD_RET = 22;
    private static final int FLD_TRANS = 23;
    private static final int FLD_NEW_NS = 24;
    private static final int FLD_NEW_NAME = 25;
    private static final int FLD_LOOP_BLEND = 26;
    private static final int FLD_RENAME_NS = 27;
    private static final int FLD_RENAME_NAME = 28;

    private static final StudioTextField[] channelFields = new StudioTextField[Channel.values().length];
    private static int activeFieldIdx = -1;
    private static final StudioTextField endTickField = new StudioTextField().digitsOnly(5);
    private static final StudioTextField fadeField = new StudioTextField().digitsOnly(3);
    private static final StudioTextField returnTickField = new StudioTextField().digitsOnly(5);
    private static final StudioTextField loopBlendField = new StudioTextField().digitsOnly(3);
    private static final StudioTextField transitionTicksField = new StudioTextField().digitsOnly(3);
    private static long lastInspectorSyncVer = -1L;
    private static float lastInspectorSyncTick = -999f;
    private static BoneId lastInspectorSyncBone = null;

    // Состояние живого предпросмотра перехода на nextAnimation и сглаживания цикла (loopBlendTicks)
    private static AnimDoc previewNextDoc = null;
    private static float previewNextTick = 0f;
    private static float previewTransElapsed = 0f;
    private static boolean previewInTransition = false;
    private static boolean previewLoopStarted = false;
    private static float previewLoopBlendElapsed = -1f;
    private static int previewLoopBlendDur = 0;

    // Модальные окна
    private static boolean openModal = false;
    private static boolean newModal = false;
    private static boolean renameModal = false;
    private static boolean testMenuOpen = false;
    private static boolean copyToBoneDropdown = false;
    private static boolean copyToBoneMirror = false;
    private static boolean easeDropdown = false;
    private static boolean modeDropdown = false;
    private static boolean nextAnimDropdown = false;
    private static boolean helpPopup = false;
    private static int openModalScroll = 0;
    private static int easeModalScroll = 0;
    private static int nextModalScroll = 0;
    private static final StudioTextField newNsField = new StudioTextField().filenameFilter(32);
    private static final StudioTextField newNameField = new StudioTextField().filenameFilter(48);
    private static final StudioTextField renameNsField = new StudioTextField().filenameFilter(32);
    private static final StudioTextField renameNameField = new StudioTextField().filenameFilter(48);
    private static List<StudioExplorerPacket.Entry> serverAnimFiles = List.of();
    private static long lastListReqMs = 0L;

    private static PlayerModel<?> fallbackWide;
    private static PlayerModel<?> fallbackSlim;

    private static int rootX, rootY, rootW, rootH, workY, workH;
    private static int tlTrackX, tlTrackY, tlTrackW, tlTrackH, tlRulerY;
    private static int easeBtnX, easeBtnY, easeBtnW;
    private static int modeBtnX, modeBtnY, modeBtnW;
    private static int nextBtnX, nextBtnY, nextBtnW;
    private static int testBtnX, testBtnY, testBtnW;
    private static int copyBtnX, copyBtnY, copyBtnW;

    /** ownerLayer: 0 = топ-бар / привязанная панель, 1..3 = плавающая панель, 10 = модальное окно. */
    private static int currentLayerTag = 0;
    private record BtnHit(int x, int y, int w, int h, String id, String tip, int layer) {}
    private static final List<BtnHit> btns = new ArrayList<>();

    private record FieldBox(int idx, int x, int y, int w, int h, StudioTextField field, Channel ch, int layer) {}
    private static final List<FieldBox> fieldBoxes = new ArrayList<>();

    private record ProjectedBone(BoneId bone, float sx, float sy, float ex, float ey, float depth) {}
    private static final List<ProjectedBone> projectedBones = new ArrayList<>();
    private static BoneId hoveredViewportBone = null;
    /** -1 = ничего, 0=X, 1=Y, 2=Z, 3=BendAngle(B), 4=BendDir(D). */
    private static int hoveredGizmoHandle = -1;

    // Координаты суставного X/Y/Z Гизмо и срединного Гизмо Изгиба (B / D)
    private static float gizmoOriginX, gizmoOriginY;
    private static final float[] gizmoTipX = new float[3];
    private static final float[] gizmoTipY = new float[3];
    private static boolean hasBendGizmo = false;
    private static float bendOriginX, bendOriginY;
    private static final float[] bendTipX = new float[2]; // 0 = Bend Angle (B), 1 = Bend Dir (D)
    private static final float[] bendTipY = new float[2];

    private record DiamondHit(KeyRef ref, int x, int y, boolean summaryRow) {}
    private static final List<DiamondHit> diamondHits = new ArrayList<>();

    private static String hoverTip = null;
    private static int hoverTipX, hoverTipY;

    static {
        for (int i = 0; i < channelFields.length; i++) {
            channelFields[i] = new StudioTextField().maxLength(10);
        }
    }

    private static String tr(String ru, String en) {
        return "ru".equals(Messages.language()) ? ru : en;
    }

    private StudioAnimEditor() {
    }

    private static void ensureInit() {
        if (initialized) return;
        initialized = true;
        DOC.clearTracks();
        DOC.resetHistory();
        syncInspectorFromDoc(true);
    }

    public static void reset() {
        playing = false;
        clearTransitionPreview();
        closeAllPopups();
        pendingEase = null;
        pendingEaseTick = -1;
        dragKind = DragKind.NONE;
        activeFieldIdx = -1;
        selectedKeys.clear();
        if (ModList.get().isLoaded("playeranimator")) {
            PlayerAnimBridge.clearStudioPreview();
        }
    }

    public static boolean isWorldBackdropActive() {
        return worldBackdrop;
    }

    public static boolean isRenderingPreview() {
        return renderingViewportPreview;
    }

    public static boolean shouldHideCape() {
        return renderingViewportPreview && !showCape;
    }

    private static void closeAllPopups() {
        openModal = newModal = renameModal = testMenuOpen = copyToBoneDropdown
                = easeDropdown = modeDropdown = nextAnimDropdown = helpPopup = false;
        StudioAnimPhantomScene.setModalOpen(false);
    }

    private static boolean hasPopupOpen() {
        return openModal || newModal || renameModal || testMenuOpen || copyToBoneDropdown
                || easeDropdown || modeDropdown || nextAnimDropdown || helpPopup
                || StudioAnimPhantomScene.isModalOpen();
    }

    public static void onLeaveTab() {
        playing = false;
        clearTransitionPreview();
        dragKind = DragKind.NONE;
        if (ModList.get().isLoaded("playeranimator")) {
            PlayerAnimBridge.clearStudioPreview();
        }
    }

    private static void clearTransitionPreview() {
        previewNextDoc = null;
        previewNextTick = 0f;
        previewTransElapsed = 0f;
        previewInTransition = false;
        previewLoopStarted = false;
        previewLoopBlendElapsed = -1f;
        previewLoopBlendDur = 0;
    }

    public static void requestServerFiles() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            lastListReqMs = System.currentTimeMillis();
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.LIST, "$animations", ""));
        }
    }

    public static void acceptServerFiles(List<StudioExplorerPacket.Entry> entries) {
        serverAnimFiles = entries == null ? List.of() : List.copyOf(entries);
    }

    public static void acceptLoadedJson(String relPath, String json) {
        ensureInit();
        AnimDoc temp = new AnimDoc();
        parseRelPathInto(relPath, temp);
        if (!StudioAnimModel.deserialize(json, temp)) {
            ClientToasts.push(Messages.toast("studio.anim.load_err", relPath));
            return;
        }
        DOC.pushUndo();
        DOC.clearTracks();
        DOC.namespace = temp.namespace;
        DOC.fileName = temp.fileName;
        DOC.displayName = temp.displayName;
        DOC.author = temp.author;
        DOC.description = temp.description;
        DOC.beginTick = temp.beginTick;
        DOC.endTick = temp.endTick;
        DOC.stopTick = temp.stopTick;
        DOC.loopMode = temp.loopMode;
        DOC.looped = temp.looped;
        DOC.returnTick = temp.returnTick;
        DOC.loopBlendTicks = temp.loopBlendTicks;
        DOC.easingBefore = temp.easingBefore;
        DOC.nextAnimation = temp.nextAnimation == null ? "" : temp.nextAnimation;
        DOC.transitionTicks = temp.transitionTicks;
        DOC.torsoParenting = temp.torsoParenting;
        DOC.dynamicHitbox = temp.dynamicHitbox;
        DOC.uuid = temp.uuid;
        for (BoneId b : BoneId.values()) {
            for (Channel ch : Channel.values()) {
                for (KeyPoint kp : temp.track(b, ch).values()) {
                    DOC.putKey(b, ch, kp.tick(), kp.value(), kp.ease());
                }
            }
        }
        DOC.markSaved();
        playhead = 0f;
        playing = false;
        clearTransitionPreview();
        selectedKeys.clear();
        openModal = false;
        syncInspectorFromDoc(true);
        ClientToasts.push(Messages.toast("studio.anim.loaded", DOC.fullId()));
    }

    private static void parseRelPathInto(String relPath, AnimDoc doc) {
        if (relPath == null || relPath.isBlank()) return;
        String norm = relPath.replace('\\', '/');
        String[] parts = norm.split("/");
        if (parts.length >= 5 && "resources".equals(parts[0]) && "assets".equals(parts[1])) {
            doc.namespace = parts[2];
            StringBuilder rest = new StringBuilder();
            for (int i = 4; i < parts.length; i++) {
                if (!rest.isEmpty()) rest.append('/');
                rest.append(parts[i]);
            }
            String fn = rest.toString();
            if (fn.toLowerCase(Locale.ROOT).endsWith(".json")) {
                fn = fn.substring(0, fn.length() - 5);
            }
            doc.fileName = fn.isEmpty() ? "anim" : fn;
            doc.displayName = doc.fileName;
            return;
        }
        String last = parts[parts.length - 1];
        if (last.toLowerCase(Locale.ROOT).endsWith(".json")) {
            last = last.substring(0, last.length() - 5);
        }
        String clean = StudioAnimModel.safeResourceSlug(last, "anim");
        doc.fileName = clean;
        doc.displayName = last.isEmpty() ? clean : last;
    }

    public static void saveCurrentToServer() {
        ensureInit();
        commitActiveField();
        String json = StudioAnimModel.serialize(DOC);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        String rel = DOC.serverRelPath();
        ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                StudioExplorerPacket.Kind.WRITE_FILE, rel, "$anim_save", bytes));
        DOC.markSaved();
        ClientToasts.push(Messages.toast("studio.anim.saved", DOC.fullId()));
    }

    // =========================================================================
    //  РАСЧЁТ КОМПОНОВКИ ПАНЕЛЕЙ (ПРИВЯЗАННЫЕ И ПЛАВАЮЩИЕ С СОХРАНЕНИЕМ ПРОПОРЦИЙ)
    // =========================================================================

    private static void computeLayout(int x, int y, int w, int h) {
        rootX = x;
        rootY = y;
        rootW = Math.max(200, w);
        rootH = Math.max(120, h);

        int topBarH = 24;
        workY = y + topBarH + 3;
        workH = Math.max(80, h - topBarH - 3);

        AnimPanelState stLeft = PanelId.LEFT.state();
        AnimPanelState stRight = PanelId.RIGHT.state();
        AnimPanelState stTl = PanelId.TIMELINE.state();

        // 1) Привязанный снизу Таймлайн
        int midH = workH;
        if (stTl.docked) {
            int th = stTl.collapsed ? 18 : clampInt(Math.round(rootH * stTl.dockedRatio), 78, Math.max(80, workH * 60 / 100));
            setPanelRect(PanelId.TIMELINE, x, workY + workH - th, w, th);
            midH = Math.max(54, workH - th - 3);
        }

        // 2) Привязанные слева и справа панели
        int curVpX = x;
        int curVpRight = x + w;
        if (stLeft.docked) {
            int lw = stLeft.collapsed ? 18 : clampInt(Math.round(rootW * stLeft.dockedRatio), 108, Math.max(110, w * 40 / 100));
            setPanelRect(PanelId.LEFT, x, workY, lw, midH);
            curVpX = x + lw + 3;
        }
        if (stRight.docked) {
            int rw = stRight.collapsed ? 18 : clampInt(Math.round(rootW * stRight.dockedRatio), 156, Math.max(158, w * 45 / 100));
            if (curVpRight - rw - 3 < curVpX + 60) {
                rw = Math.max(120, curVpRight - curVpX - 63);
            }
            setPanelRect(PanelId.RIGHT, x + w - rw, workY, rw, midH);
            curVpRight = x + w - rw - 3;
        }

        // 3) 3D-Вьюпорт занимает всё оставшееся место!
        vpX = curVpX;
        vpY = workY;
        vpW = Math.max(60, curVpRight - curVpX);
        vpH = Math.max(54, midH);

        // 4) Плавающие (отсоединённые) панели
        for (PanelId pid : PanelId.values()) {
            AnimPanelState st = pid.state();
            if (st.docked) continue;
            int minW = pid == PanelId.LEFT ? 112 : (pid == PanelId.RIGHT ? 160 : 220);
            int minH = pid == PanelId.TIMELINE ? 78 : 96;
            int fw = clampInt(Math.round(rootW * st.fw), minW, Math.max(minW, rootW - 6));
            int fh = st.collapsed ? 18 : clampInt(Math.round(rootH * st.fh), minH, Math.max(minH, workH - 2));
            int fx = clampInt(Math.round(rootX + rootW * st.fx), rootX + 2, Math.max(rootX + 2, rootX + rootW - fw - 2));
            int fy = clampInt(Math.round(rootY + rootH * st.fy), workY, Math.max(workY, rootY + rootH - fh - 2));
            setPanelRect(pid, fx, fy, fw, fh);
        }
    }

    private static void setPanelRect(PanelId pid, int x, int y, int w, int h) {
        int[] r = panelRects[pid.ordinal()];
        r[0] = x; r[1] = y; r[2] = w; r[3] = h;
    }

    private static int[] rectOf(PanelId pid) {
        return panelRects[pid.ordinal()];
    }

    private static PanelId topmostFloatingAt(int mx, int my) {
        for (int i = floatOrder.size() - 1; i >= 0; i--) {
            PanelId pid = floatOrder.get(i);
            if (!pid.state().docked) {
                int[] r = rectOf(pid);
                if (hover(mx, my, r[0], r[1], r[2], r[3])) {
                    return pid;
                }
            }
        }
        return null;
    }

    private static void bringFloatingToFront(PanelId pid) {
        floatOrder.remove(pid);
        floatOrder.add(pid);
    }

    private static void togglePanelDock(PanelId pid) {
        AnimPanelState st = pid.state();
        int[] cur = rectOf(pid);
        if (st.docked) {
            // При отсоединении берём текущие экранные координаты и чуть сдвигаем внутрь
            int nx = clampInt(cur[0] + 6, rootX + 4, Math.max(rootX + 4, rootX + rootW - cur[2] - 4));
            int ny = clampInt(cur[1] + 6, workY + 2, Math.max(workY + 2, rootY + rootH - cur[3] - 4));
            int nw = Math.max(pid == PanelId.TIMELINE ? 240 : 140, Math.min(cur[2], rootW - 16));
            int nh = st.collapsed ? Math.round(rootH * 0.34f) : Math.max(90, cur[3]);
            st.fx = (nx - rootX) / (float) Math.max(1, rootW);
            st.fy = (ny - rootY) / (float) Math.max(1, rootH);
            st.fw = nw / (float) Math.max(1, rootW);
            st.fh = nh / (float) Math.max(1, rootH);
            st.docked = false;
            st.collapsed = false;
            bringFloatingToFront(pid);
        } else {
            st.docked = true;
        }
        ClientUiSettings.saveAnimPanels();
    }

    private static void togglePanelCollapse(PanelId pid) {
        AnimPanelState st = pid.state();
        st.collapsed = !st.collapsed;
        ClientUiSettings.saveAnimPanels();
    }

    // =========================================================================
    //  ОТРИСОВКА
    // =========================================================================

    public static void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        syncTheme();
        ensureInit();
        tickPlayback();
        btns.clear();
        fieldBoxes.clear();
        diamondHits.clear();
        hoverTip = null;

        if (System.currentTimeMillis() - lastListReqMs > 15000L && serverAnimFiles.isEmpty()) {
            requestServerFiles();
        }

        computeLayout(x, y, w, h);

        boolean popupActive = hasPopupOpen();
        PanelId hoveredFloat = popupActive ? null : topmostFloatingAt(mx, my);

        // 1) Верхняя панель
        currentLayerTag = 0;
        renderTopBar(g, font, x, y, w, 24, popupActive ? -10000 : mx, popupActive ? -10000 : my);

        // 2) Центральный 3D-вьюпорт (если мышь над плавающей панелью — маскируем hover во вьюпорте)
        int vpMx = (popupActive || hoveredFloat != null) ? -10000 : mx;
        int vpMy = (popupActive || hoveredFloat != null) ? -10000 : my;
        renderViewport3D(g, font, vpX, vpY, vpW, vpH, vpMx, vpMy);

        // 3) Привязанные панели + подсветка разделителей ресайза
        for (PanelId pid : PanelId.values()) {
            AnimPanelState st = pid.state();
            if (!st.docked) continue;
            currentLayerTag = 0;
            int pmx = (popupActive || hoveredFloat != null) ? -10000 : mx;
            int pmy = (popupActive || hoveredFloat != null) ? -10000 : my;
            renderPanelById(g, font, pid, pmx, pmy, false);
            renderDockedSplitterHighlight(g, pid, pmx, pmy);
        }

        // 4) Плавающие панели (в порядке Z, поверх 3D-сцены и привязанных панелей!)
        for (int i = 0; i < floatOrder.size(); i++) {
            PanelId pid = floatOrder.get(i);
            if (pid.state().docked) continue;
            currentLayerTag = i + 1;
            int pmx = (popupActive || hoveredFloat != pid) ? -10000 : mx;
            int pmy = (popupActive || hoveredFloat != pid) ? -10000 : my;
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 340f + i * 18f);
            renderPanelById(g, font, pid, pmx, pmy, true);
            g.flush();
            g.pose().popPose();
        }

        if (popupActive) {
            btns.clear();
            fieldBoxes.clear();
            hoverTip = null;
        }

        currentLayerTag = 10;
        if (StudioAnimPhantomScene.isModalOpen()) {
            StudioAnimPhantomScene.renderModal(g, font, rootX, rootY, rootW, rootH, mx, my);
        } else if (openModal) {
            renderOpenModal(g, font, mx, my);
        } else if (newModal) {
            renderNewModal(g, font, mx, my);
        } else if (renameModal) {
            renderRenameModal(g, font, mx, my);
        } else if (testMenuOpen) {
            renderTestMenuDropdown(g, font, mx, my);
        } else if (copyToBoneDropdown) {
            renderCopyToBoneDropdown(g, font, mx, my);
        } else if (easeDropdown) {
            renderEaseDropdown(g, font, mx, my);
        } else if (modeDropdown) {
            renderModeDropdown(g, font, mx, my);
        } else if (nextAnimDropdown) {
            renderNextAnimDropdown(g, font, mx, my);
        } else if (helpPopup) {
            renderHelpPopup(g, font, mx, my);
        }

        if (hoverTip != null && !openModal && !newModal && !renameModal) {
            int tw = font.width(hoverTip) + 10;
            int tx = Math.max(4, Math.min(hoverTipX, x + w - tw - 4));
            int ty = Math.max(18, Math.min(hoverTipY, y + h - 4));
            g.pose().pushPose();
            g.pose().translate(0, 0, 460);
            g.fill(tx, ty - 14, tx + tw, ty, 0xF5101622);
            border(g, tx, ty - 14, tw, 14, EDGE_HOT);
            g.drawString(font, hoverTip, tx + 5, ty - 11, TEXT, false);
            g.pose().popPose();
        }
    }

    private static void renderPanelById(GuiGraphics g, Font font, PanelId pid, int mx, int my, boolean floating) {
        int[] r = rectOf(pid);
        switch (pid) {
            case LEFT -> renderLeftBones(g, font, r[0], r[1], r[2], r[3], mx, my, floating);
            case RIGHT -> renderRightInspector(g, font, r[0], r[1], r[2], r[3], mx, my, floating);
            case TIMELINE -> renderTimeline(g, font, r[0], r[1], r[2], r[3], mx, my, floating);
        }
        if (floating && !pid.state().collapsed) {
            // Уголок масштабирования плавающего окна справа-снизу
            int gx = r[0] + r[2] - 6;
            int gy = r[1] + r[3] - 6;
            g.fill(gx + 3, gy + 1, gx + 5, gy + 5, GOLD);
            g.fill(gx + 1, gy + 3, gx + 5, gy + 5, GOLD);
        }
    }

    private static void renderDockedSplitterHighlight(GuiGraphics g, PanelId pid, int mx, int my) {
        AnimPanelState st = pid.state();
        if (!st.docked || st.collapsed) return;
        int[] r = rectOf(pid);
        boolean active = (dragKind == DragKind.DOCK_RESIZE && dragPanel == pid);
        if (pid == PanelId.LEFT) {
            int sx = r[0] + r[2] + 1;
            if (active || (Math.abs(mx - sx) <= 2 && my >= r[1] && my < r[1] + r[3])) {
                g.fill(sx - 1, r[1], sx + 1, r[1] + r[3], GOLD);
            }
        } else if (pid == PanelId.RIGHT) {
            int sx = r[0] - 2;
            if (active || (Math.abs(mx - sx) <= 2 && my >= r[1] && my < r[1] + r[3])) {
                g.fill(sx, r[1], sx + 2, r[1] + r[3], GOLD);
            }
        } else if (pid == PanelId.TIMELINE) {
            int sy = r[1] - 2;
            if (active || (Math.abs(my - sy) <= 2 && mx >= r[0] && mx < r[0] + r[2])) {
                g.fill(r[0], sy, r[0] + r[2], sy + 2, GOLD);
            }
        }
    }

    private static void tickPlayback() {
        long now = System.nanoTime();
        float dtSec = Math.max(0f, Math.min(0.1f, (now - lastPlayNano) / 1_000_000_000f));
        lastPlayNano = now;
        if (!playing) return;

        float dtTicks = dtSec * 20f * playbackSpeed;

        // Если уже идёт живой предпросмотр автоперехода на nextAnimation
        if (previewNextDoc != null) {
            previewNextTick += dtTicks;
            if (previewInTransition) {
                previewTransElapsed += dtTicks;
                if (previewTransElapsed >= Math.max(1, DOC.transitionTicks)) {
                    previewInTransition = false;
                }
            }
            int nextEnd = Math.max(1, previewNextDoc.endTick);
            switch (previewNextDoc.loopMode) {
                case LOOP -> {
                    if (previewNextTick > nextEnd) {
                        int ret = Math.max(0, Math.min(nextEnd - 1, previewNextDoc.returnTick));
                        int span = Math.max(1, nextEnd - ret);
                        previewNextTick = ret + ((previewNextTick - ret) % span);
                    }
                }
                case HOLD_LAST -> {
                    if (previewNextTick >= nextEnd) {
                        previewNextTick = nextEnd;
                    }
                }
                case ONCE -> {
                    int nextMax = Math.max(previewNextDoc.endTick, previewNextDoc.stopTick);
                    if (previewNextTick > nextMax) {
                        clearTransitionPreview();
                        playhead = 0f;
                        playing = false;
                    }
                }
            }
            return;
        }

        playhead += dtTicks;
        switch (DOC.loopMode) {
            case LOOP -> {
                int maxTick = Math.max(1, DOC.endTick);
                if (previewLoopBlendElapsed >= 0f) {
                    previewLoopBlendElapsed += dtTicks;
                    if (previewLoopBlendElapsed >= Math.max(1, previewLoopBlendDur)) {
                        previewLoopBlendElapsed = -1f;
                        previewLoopBlendDur = 0;
                    }
                }
                if (playhead > maxTick) {
                    int span = Math.max(1, maxTick - DOC.returnTick);
                    playhead = DOC.returnTick + ((playhead - DOC.returnTick) % span);
                    previewLoopStarted = true;
                    if (DOC.hasLoopBlend()) {
                        previewLoopBlendElapsed = 0f;
                        previewLoopBlendDur = DOC.effectiveLoopBlendTicks();
                    }
                }
            }
            case HOLD_LAST -> {
                int maxTick = Math.max(1, DOC.endTick);
                if (playhead >= maxTick) {
                    playhead = maxTick;
                    playing = false;
                }
            }
            case ONCE -> {
                if (playhead >= DOC.endTick && DOC.hasNextAnimation()) {
                    AnimDoc target = resolveNextDocForPreview(DOC.nextAnimation);
                    if (target != null) {
                        playhead = DOC.endTick;
                        previewNextDoc = target;
                        previewNextTick = Math.max(0, target.beginTick);
                        previewTransElapsed = 0f;
                        previewInTransition = DOC.transitionTicks > 0;
                        return;
                    }
                }
                int maxTick = Math.max(DOC.endTick, DOC.stopTick);
                if (playhead > maxTick) {
                    playhead = 0f;
                    playing = false;
                }
            }
        }
        if (activeFieldIdx < 0) {
            syncInspectorFromDoc(false);
        }
    }

    private static AnimDoc resolveNextDocForPreview(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        if (ModList.get().isLoaded("playeranimator")) {
            return PlayerAnimBridge.resolveDoc(rawId);
        }
        // Автономная загрузка JSON из локального кэша ресурсов, если PlayerAnimator не установлен
        String s = rawId.strip().toLowerCase(Locale.ROOT);
        int colon = s.indexOf(':');
        String ns = colon >= 0 ? s.substring(0, colon) : "scriptcraft";
        String path = colon >= 0 ? s.substring(colon + 1) : s;
        if (path.endsWith(".json")) path = path.substring(0, path.length() - 5);
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String folder : List.of("player_animation", "player_animations")) {
                String raw = com.scriptcraft.resources.ClientResourceVault.readStringUnderAssets(ns + "/" + folder + "/" + path + ".json");
                if (raw != null) {
                    AnimDoc d = new AnimDoc();
                    d.namespace = ns;
                    d.fileName = path;
                    if (StudioAnimModel.deserialize(raw, d)) return d;
                }
            }
        }
        java.nio.file.Path cacheRoot = com.scriptcraft.ModPaths.cache().resolve("assets").resolve(ns);
        for (String folder : List.of("player_animation", "player_animations")) {
            java.nio.file.Path f = cacheRoot.resolve(folder).resolve(path + ".json");
            if (java.nio.file.Files.isRegularFile(f)) {
                try {
                    String raw = java.nio.file.Files.readString(f, StandardCharsets.UTF_8);
                    AnimDoc d = new AnimDoc();
                    d.namespace = ns;
                    d.fileName = path;
                    if (StudioAnimModel.deserialize(raw, d)) return d;
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    // -------------------------------------------------------------------------
    //  1. ВЕРХНЯЯ ПАНЕЛЬ ИНСТРУМЕНТОВ (векторные иконки StudioIcons + Пивот/Плащ/Пропы/Фантом/Мир)
    // -------------------------------------------------------------------------

    private static void renderTopBar(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        g.fill(x, y, x + w, y + h, SURFACE);
        border(g, x, y, w, h, EDGE);
        int bx = x + 5;
        int by = y + 4;

        boolean dirty = DOC.isDirty();
        String idBadge = (dirty ? "* " : "") + DOC.fullId();
        int idW = Math.min(118, font.width(idBadge) + 12);
        bx = drawBtn(g, font, mx, my, bx, by, idW, 16, idBadge, "file:open",
                Messages.get("studio.anim.tip.open"), openModal, dirty ? GOLD : ACCENT) + 2;

        drawBtn(g, font, mx, my, bx, by, 16, 16, "", "file:rename",
                tr("Переименовать анимацию", "Rename animation"), renameModal, GOLD);
        StudioIcons.drawRename(g, bx + 8f, by + 8f, 9.5f, renameModal ? GOLD : TEXT);
        bx += 18;

        drawBtn(g, font, mx, my, bx, by, 16, 16, "", "file:new",
                Messages.get("studio.anim.tip.new"), newModal, GREEN);
        StudioIcons.drawPlusMinus(g, bx + 8f, by + 8f, 9.5f, true, GREEN);
        bx += 18;

        drawBtn(g, font, mx, my, bx, by, 18, 16, "", "file:save",
                Messages.get("studio.anim.save") + " (Ctrl+S)", false, dirty ? GOLD : TEXT);
        StudioIcons.drawSave(g, bx + 9f, by + 8f, 9.5f, false, dirty ? GOLD : TEXT);
        bx += 21;

        g.fill(bx, y + 4, bx + 1, y + h - 4, EDGE);
        bx += 4;

        // Режимы Гизмо: Поворот [R], Сдвиг [G], Масштаб [S], Центр вращения / Пивот [P]
        bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "tool:rot",
                Messages.get("studio.anim.tool.rot") + " [R]", toolMode == ToolMode.ROTATE, GOLD,
                (cx, cy, c) -> StudioIcons.drawRotateTool(g, cx, cy, 10.0f, c)) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "tool:pos",
                Messages.get("studio.anim.tool.pos") + " [G]", toolMode == ToolMode.MOVE, ACCENT,
                (cx, cy, c) -> StudioIcons.drawMoveCross(g, cx, cy, 10.5f, c)) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "tool:scale",
                Messages.get("studio.anim.tool.scale") + " [S]", toolMode == ToolMode.SCALE, GREEN,
                (cx, cy, c) -> StudioIcons.drawScaleTool(g, cx, cy, 10.0f, c)) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "tool:pivot",
                tr("Центр вращения (Pivot) [P]", "Rotation Pivot [P]"), toolMode == ToolMode.PIVOT, 0xFFF59E0B,
                (cx, cy, c) -> StudioIcons.drawPivotTool(g, cx, cy, 10.5f, c)) + 4;

        // Фиксация осей X / Y / Z
        bx = drawBtn(g, font, mx, my, bx, by, 13, 16, "X", "axis:0", tr("Ось X [X]", "Axis X [X]"), axisLock == 0, 0xFFEF4444) + 1;
        bx = drawBtn(g, font, mx, my, bx, by, 13, 16, "Y", "axis:1", tr("Ось Y [Y]", "Axis Y [Y]"), axisLock == 1, 0xFF22C55E) + 1;
        bx = drawBtn(g, font, mx, my, bx, by, 13, 16, "Z", "axis:2", tr("Ось Z [Z]", "Axis Z [Z]"), axisLock == 2, 0xFF3B82F6) + 4;

        g.fill(bx, y + 4, bx + 1, y + h - 4, EDGE);
        bx += 4;

        // Правый блок кнопок рассчитываем заранее, чтобы левые иконки не налезали на него
        int rx = x + w - 5;
        rx -= 16;
        drawIconBtn(g, font, mx, my, rx, by, 16, 16, "ui:help", Messages.get("studio.anim.tip.help"), helpPopup, GOLD,
                (cx, cy, c) -> StudioIcons.drawHelp(g, cx, cy, 10.0f, c));

        String codeLbl = Messages.get("studio.anim.to_script");
        int codeW = font.width(codeLbl) + 8;
        if (rx - codeW - 3 > bx + 20) {
            rx -= (codeW + 3);
            drawBtn(g, font, mx, my, rx, by, codeW, 16, codeLbl, "act:insert_code",
                    Messages.get("studio.anim.tip.to_script"), false, ACCENT);
        }

        String stopLbl = Messages.get("studio.anim.stop_world");
        int stopW = font.width(stopLbl) + 8;
        if (rx - stopW - 3 > bx + 20) {
            rx -= (stopW + 2);
            drawBtn(g, font, mx, my, rx, by, stopW, 16, stopLbl, "act:stop_world",
                    Messages.get("studio.anim.tip.stop_world"), false, RED);
        }

        String testLbl = Messages.get("studio.anim.test_world") + " ▾";
        int testW = font.width(testLbl) + 8;
        if (rx - testW - 3 > bx + 20) {
            rx -= (testW + 2);
            testBtnX = rx;
            testBtnY = by;
            testBtnW = testW;
            drawBtn(g, font, mx, my, rx, by, testW, 16, testLbl, "act:test_world",
                    Messages.get("studio.anim.tip.test_world"), testMenuOpen, GREEN);
        }

        int rightLimit = rx - 4;
        if (bx + 18 <= rightLimit) {
            bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "pose:mirror",
                    Messages.get("studio.anim.tip.mirror") + " (Ctrl+M)", false, GOLD,
                    (cx, cy, c) -> StudioIcons.drawMirror(g, cx, cy, 10.5f, c)) + 2;
        }
        if (bx + 20 <= rightLimit) {
            bx = drawBtn(g, font, mx, my, bx, by, 20, 16, "1P", "vp:1p",
                    Messages.get("studio.anim.tip.1p"), firstPersonPreview, GREEN) + 2;
        }
        if (bx + 18 <= rightLimit) {
            bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "vp:reset_cam",
                    Messages.get("studio.anim.tip.cam") + " [F]", false, TEXT,
                    (cx, cy, c) -> StudioIcons.drawRestore(g, cx, cy, 9.5f, c)) + 2;
        }
        if (bx + 18 <= rightLimit) {
            bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "vp:cape",
                    tr("Плащ: " + (showCape ? "Виден" : "Скрыт"), "Cape: " + (showCape ? "Visible" : "Hidden")),
                    showCape, ACCENT,
                    (cx, cy, c) -> StudioIcons.drawCape(g, cx, cy, 10.5f, showCape, c)) + 2;
        }
        if (bx + 18 <= rightLimit) {
            bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "vp:props",
                    tr("Привязанные 3D-пропы: " + (showProps ? "Видны" : "Скрыты"),
                            "Attached 3D Props: " + (showProps ? "Visible" : "Hidden")),
                    showProps, PURPLE,
                    (cx, cy, c) -> {
                        StudioIcons.drawCube(g, cx, cy, 10.0f, c);
                        if (!showProps) {
                            NanoVgEngine.nvgLine(g, cx - 4.2f, cy + 3.8f, cx + 4.2f, cy - 3.8f, 1.35f, RED);
                        }
                    }) + 2;
        }
        if (bx + 24 <= rightLimit) {
            int pCnt = StudioAnimPhantomScene.count();
            int pw = pCnt > 0 ? 28 : 18;
            if (bx + pw <= rightLimit) {
                boolean pAct = StudioAnimPhantomScene.isModalOpen() || pCnt > 0;
                drawBtn(g, font, mx, my, bx, by, pw, 16, "", "vp:phantom",
                        tr("Фантомные блоки и синхр. Geo-анимации (" + pCnt + ")",
                                "Phantom blocks & synced Geo animations (" + pCnt + ")"),
                        pAct, GOLD);
                StudioIcons.drawCube(g, bx + 9f, by + 8f, 10.0f, pAct ? GOLD : TEXT);
                if (pCnt > 0) {
                    g.drawString(font, Integer.toString(pCnt), bx + 16, by + 4, GOLD, false);
                }
                bx += pw + 2;
            }
        }
        if (bx + 18 <= rightLimit) {
            bx = drawIconBtn(g, font, mx, my, bx, by, 18, 16, "vp:world_bg",
                    tr("Живой фон мира (без подложки): " + (worldBackdrop ? "ВКЛ" : "ВЫКЛ"),
                            "Live world backdrop (transparent): " + (worldBackdrop ? "ON" : "OFF")),
                    worldBackdrop, GREEN,
                    (cx, cy, c) -> StudioIcons.drawWorldBg(g, cx, cy, 10.5f, c)) + 2;
        }
    }

    @FunctionalInterface
    private interface IconPainter {
        void paint(float cx, float cy, int color);
    }

    private static int drawIconBtn(GuiGraphics g, Font font, int mx, int my, int x, int y, int w, int h,
                                   String id, String tipText, boolean active, int accentCol, IconPainter painter) {
        boolean hot = hover(mx, my, x, y, w, h);
        drawBtn(g, font, mx, my, x, y, w, h, "", id, tipText, active, accentCol);
        int col = active ? accentCol : (hot ? 0xFFFFFFFF : TEXT);
        painter.paint(x + w * 0.5f, y + h * 0.5f, col);
        return x + w;
    }

    // -------------------------------------------------------------------------
    //  2. ЛЕВАЯ ПАНЕЛЬ: ДЕРЕВО КОСТЕЙ (привязанная / плавающая / сворачиваемая)
    // -------------------------------------------------------------------------

    private static void renderLeftBones(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my, boolean floating) {
        AnimPanelState st = PanelId.LEFT.state();
        if (floating) {
            g.fill(x + 2, y + 2, x + w + 3, y + h + 3, 0x66000000);
        }
        g.fill(x, y, x + w, y + h, floating ? SURFACE_FLOAT : SURFACE);
        border(g, x, y, w, h, floating ? EDGE_HOT : EDGE);

        // Вертикальная узкая полоска, когда панель привязана слева и свёрнута
        if (st.docked && st.collapsed) {
            drawIconBtn(g, font, mx, my, x + 2, y + 2, 14, 14, "panel:collapse:LEFT",
                    Messages.get("studio.anim.panel.expand"), false, GOLD,
                    (cx, cy, c) -> StudioIcons.drawChevron(g, cx, cy, 8.5f, false, c));
            drawIconBtn(g, font, mx, my, x + 2, y + 18, 14, 14, "panel:dock:LEFT",
                    Messages.get("studio.anim.panel.detach"), false, ACCENT,
                    (cx, cy, c) -> StudioIcons.drawPanelDock(g, cx, cy, 8.5f, true, c));
            return;
        }

        g.fill(x + 1, y + 1, x + w - 1, y + 17, BAR);
        g.drawString(font, trim(font, Messages.get("studio.anim.bones"), Math.max(20, w - 38)), x + 6, y + 5, GOLD, false);
        drawPanelHeaderControls(g, font, mx, my, x + w - 32, y + 2, PanelId.LEFT, st);

        if (st.collapsed) return;

        int listTop = y + 18;
        int listH = Math.max(16, h - 19);
        BoneId[] bones = BoneId.values();
        int contentH = bones.length * 16 + 4;
        leftBonesMaxScroll = Math.max(0, contentH - listH);
        leftBonesScroll = Math.max(0, Math.min(leftBonesScroll, leftBonesMaxScroll));

        int curTick = Math.round(playhead);
        g.enableScissor(x + 1, listTop, x + w - 1, y + h - 1);
        int ry = listTop + 2 - leftBonesScroll;
        for (int i = 0; i < bones.length; i++) {
            BoneId b = bones[i];
            if (ry + 15 >= listTop && ry <= y + h - 1) {
                boolean sel = b == selectedBone;
                boolean hot = hover(mx, my, x + 2, ry, w - 5, 15);
                g.fill(x + 2, ry, x + w - 3, ry + 15, sel ? 0xFF24344D : (hot ? ROW_HOT : ROW));
                g.fill(x + 2, ry, x + 4, ry + 15, b.color);
                if (sel) {
                    border(g, x + 2, ry, w - 5, 15, GOLD);
                }

                boolean vis = DOC.isBoneVisible(b);
                int eyeX = x + w - 18;
                StudioIcons.drawEye(g, eyeX + 6f, ry + 7.5f, 9.5f, vis, vis ? TEXT : 0xFF556075);
                if (ry >= listTop - 4 && ry + 11 <= y + h) {
                    btns.add(new BtnHit(eyeX, ry, 13, 15, "vis:" + b.name(), Messages.get("studio.anim.tip.vis"), currentLayerTag));
                }

                int rightLim = eyeX - 3;
                if (b == BoneId.TORSO) {
                    rightLim -= 12;
                    boolean linkHot = hover(mx, my, rightLim, ry, 12, 15);
                    int lCol = DOC.torsoParenting ? GREEN : (linkHot ? TEXT : 0xFF556075);
                    StudioIcons.drawLink(g, rightLim + 6f, ry + 7.5f, 9.0f, DOC.torsoParenting, lCol);
                    if (ry >= listTop - 4 && ry + 11 <= y + h) {
                        btns.add(new BtnHit(rightLim, ry, 12, 15, "torso:parenting",
                                tr("Вести голову и руки за торсом: " + (DOC.torsoParenting ? "ВКЛ" : "ВЫКЛ"),
                                        "Parent head & arms to torso: " + (DOC.torsoParenting ? "ON" : "OFF")),
                                currentLayerTag));
                    }
                    rightLim -= 2;
                }
                if (DOC.boneHasKeyAt(b, curTick)) {
                    rightLim -= 9;
                    StudioIcons.drawKeyDiamond(g, rightLim + 4f, ry + 7.5f, 8.0f, true, GOLD);
                } else if (DOC.boneHasAnyKeys(b)) {
                    rightLim -= 8;
                    NanoVgEngine.nvgFillCircle(g, rightLim + 3.5f, ry + 7.5f, 2.0f, ACCENT, ACCENT);
                }

                String label = (i + 1) + " " + Messages.get(b.langKey);
                g.drawString(font, trim(font, label, Math.max(20, rightLim - (x + 7))), x + 7, ry + 4,
                        sel ? GOLD : (vis ? TEXT : MUTED), false);
                if (ry >= listTop - 4 && ry + 11 <= y + h) {
                    btns.add(new BtnHit(x + 2, ry, Math.max(12, rightLim - (x + 2)), 15, "bone:" + b.name(), null, currentLayerTag));
                }
            }
            ry += 16;
        }
        g.disableScissor();
        leftBonesSb.draw(g, x + w - 5, listTop, 4, listH, leftBonesScroll, leftBonesMaxScroll, listH, mx, my);
    }

    private static void drawPanelHeaderControls(GuiGraphics g, Font font, int mx, int my,
                                                int bx, int by, PanelId pid, AnimPanelState st) {
        String colTip = Messages.get(st.collapsed ? "studio.anim.panel.expand" : "studio.anim.panel.collapse");
        drawIconBtn(g, font, mx, my, bx, by, 14, 13, "panel:collapse:" + pid.name(), colTip, false, GOLD,
                (cx, cy, c) -> StudioIcons.drawChevron(g, cx, cy, 8.0f, !st.collapsed, c));

        String dockTip = Messages.get(st.docked ? "studio.anim.panel.detach" : "studio.anim.panel.dock");
        drawIconBtn(g, font, mx, my, bx + 15, by, 14, 13, "panel:dock:" + pid.name(), dockTip, !st.docked, ACCENT,
                (cx, cy, c) -> StudioIcons.drawPanelDock(g, cx, cy, 8.0f, st.docked, c));
    }

    // -------------------------------------------------------------------------
    //  3. ЦЕНТРАЛЬНЫЙ 3D-ВЬЮПОРТ (3-Е ЛИЦО С ОРТОГОНАЛЬНЫМ + BEND + PIVOT ГИЗМО И НАСТОЯЩИЙ 1P FOV 75°)
    // -------------------------------------------------------------------------

    private static void renderViewport3D(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        if (!worldBackdrop) {
            g.fillGradient(x, y, x + w, y + h, firstPersonPreview ? 0xFF142033 : 0xFF0E1420,
                    firstPersonPreview ? 0xFF1E2D44 : 0xFF172234);
        } else {
            g.fill(x, y, x + w, y + h, 0x18090E16);
        }
        border(g, x, y, w, h, worldBackdrop ? GREEN : EDGE);

        boolean paLoaded = ModList.get().isLoaded("playeranimator");
        boolean bendyLoaded = ModList.get().isLoaded("bendylib");
        Minecraft mc = Minecraft.getInstance();

        if (firstPersonPreview) {
            hoveredGizmoHandle = -1;
            hoveredViewportBone = null;
            renderTrueFirstPersonPerspective(g, mc, paLoaded, x + 1, y + 1, Math.max(2, w - 2), Math.max(2, h - 2));

            // Прицел и подпись режима от 1-го лица поверх 3D
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 325f);
            int chX = x + w / 2;
            int chY = y + h / 2;
            g.fill(chX - 4, chY, chX + 5, chY + 1, 0x99FFFFFF);
            g.fill(chX, chY - 4, chX + 1, chY + 5, 0x99FFFFFF);
            g.drawString(font, Messages.get("studio.anim.vp.1p_badge"), x + 6, y + 6, GREEN, true);
            g.pose().popPose();
            g.disableScissor();
            return;
        }

        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);

        float cx = x + w * 0.5f + camPanX;
        float cy = y + h * 0.54f + camPanY;
        float baseScale = Math.max(26f, Math.min(w * 0.34f, h * 0.41f));
        float pxPerBlock = baseScale * camZoom;
        float pivotY = 0.90f;

        PoseStack camStack = new PoseStack();
        camStack.translate(cx, cy, 0f);
        camStack.mulPoseMatrix(new Matrix4f().scaling(pxPerBlock, pxPerBlock, -pxPerBlock));
        camStack.mulPose(Axis.ZP.rotationDegrees(180f));
        camStack.mulPose(Axis.XP.rotationDegrees(-camPitch));
        camStack.mulPose(Axis.YP.rotationDegrees(camYaw));
        camStack.translate(0f, -pivotY, 0f);
        lastEntityToScreen.set(camStack.last().pose());

        if (showGrid) {
            renderFloorGridSmooth(g, lastEntityToScreen);
        }

        // Изолированный 3D-проход: очищаем буфер глубины СТРОГО внутри scissor-прямоугольника вьюпорта
        // и задаём широкий ортогональный Z-диапазон [-10000 .. +10000], чтобы ни фон (z=0), ни ближняя/дальняя
        // плоскости GUI никогда не «съедали» модельку и загруженное 3D-окружение при любом зуме и угле!
        g.flush();
        RenderSystem.backupProjectionMatrix();
        PoseStack mv3d = RenderSystem.getModelViewStack();
        mv3d.pushPose();
        mv3d.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            var win = mc.getWindow();
            float guiW = (float) (win.getWidth() / win.getGuiScale());
            float guiH = (float) (win.getHeight() / win.getGuiScale());
            Matrix4f wideOrtho = new Matrix4f().setOrtho(0.0f, guiW, guiH, 0.0f, -10000.0f, 10000.0f);
            RenderSystem.setProjectionMatrix(wideOrtho, VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

            if (paLoaded && mc.player != null) {
                renderLivePlayerWithMods(g, mc.player, cx, cy, pxPerBlock, camPitch, camYaw, pivotY);
            } else {
                renderStandalonePlayerModel(g, mc, cx, cy, pxPerBlock, camPitch, camYaw, pivotY);
            }
            g.flush();
        } finally {
            // Повторно очищаем глубину вьюпорта ПОСЛЕ 3D-сцены, чтобы передние блоки окружения
            // не перекрывали гизмо, рамку хитбокса, HUD-подписи и плавающие панели редактора!
            RenderSystem.depthMask(true);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            mv3d.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
            RenderSystem.disableDepthTest();
        }

        if (DOC.dynamicHitbox) {
            renderDynamicHitboxWireframe(g, lastEntityToScreen);
        }

        computeBoneProjections(lastEntityToScreen);
        updateViewportHover(mx, my, x, y, w, h);
        renderSkeletonOverlayAndGizmo(g, font, mx, my);

        RenderSystem.disableDepthTest();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        g.pose().pushPose();
        g.pose().translate(0f, 0f, 330f);
        String topBadge = String.format(Locale.ROOT, "Yaw %.0f°  Pitch %.0f°  Zoom %.0f%%", camYaw, camPitch, camZoom * 100f);
        if (worldBackdrop) topBadge += tr("  |  Мир ●", "  |  World ●");
        if (toolMode == ToolMode.PIVOT) topBadge += tr("  |  PIVOT", "  |  PIVOT");
        if (!StudioAnimPhantomScene.isEmpty()) {
            topBadge += tr("  |  Блоков: ", "  |  Blocks: ") + StudioAnimPhantomScene.count();
        }
        g.drawString(font, topBadge, x + 6, y + 6, worldBackdrop ? GREEN : MUTED, worldBackdrop);
        if (previewNextDoc != null) {
            String nextBadge = "-> " + previewNextDoc.fullId() + (previewInTransition ? " (fade)" : "");
            g.drawString(font, nextBadge, x + 6, y + 17, GREEN, true);
        }

        if (!paLoaded) {
            String warn = Messages.get("studio.anim.no_pa_banner");
            g.fill(x + 4, y + h - 18, x + Math.min(w - 4, font.width(warn) + 12), y + h - 4, 0xCC2A1A1E);
            g.drawString(font, trim(font, warn, w - 16), x + 8, y + h - 15, GOLD, false);
        } else {
            String hint = bendyLoaded
                    ? tr("PlayerAnimator + Bendy-lib ●  |  R/G/S/P: Гизмо  |  B/D: Изгиб  |  ЛКМ: Орбита  ПКМ/СКМ: Сдвиг",
                            "PlayerAnimator + Bendy-lib ●  |  R/G/S/P: Gizmo  |  B/D: Bend  |  LMB: Orbit  RMB/MMB: Pan")
                    : tr("PlayerAnimator ●  |  R/G/S/P: Гизмо  |  B/D: Изгиб  |  ЛКМ: Орбита  ПКМ/СКМ: Сдвиг",
                            "PlayerAnimator ●  |  R/G/S/P: Gizmo  |  B/D: Bend  |  LMB: Orbit  RMB/MMB: Pan");
            g.drawString(font, trim(font, hint, w - 12), x + 6, y + h - 13, 0xAA8A96AA, false);
        }
        g.pose().popPose();

        g.disableScissor();
    }

    /**
     * Настоящий перспективный рендер от 1-го лица (FOV 75°) прямо из глаз игрока!
     * Сбрасывает GUI-матрицу ModelView (убирает смещение z=-11000, из-за которого сцена раньше отсекалась),
     * учитывает анимацию BODY/TORSO/HEAD и рендерит фантомные блоки + руки игрока в перспективе.
     */
    private static void renderTrueFirstPersonPerspective(GuiGraphics g, Minecraft mc, boolean paLoaded,
                                                         int vx, int vy, int vw, int vh) {
        g.flush();
        var win = mc.getWindow();
        double guiScale = win.getGuiScale() * StudioScreen.activeScissorScale();
        int glX = Math.max(0, (int) Math.round(vx * guiScale));
        int glW = Math.max(1, (int) Math.round(vw * guiScale));
        int glH = Math.max(1, (int) Math.round(vh * guiScale));
        int glY = Math.max(0, win.getHeight() - (int) Math.round((vy + vh) * guiScale));

        RenderSystem.backupProjectionMatrix();
        PoseStack mv = RenderSystem.getModelViewStack();
        mv.pushPose();
        mv.setIdentity();
        RenderSystem.applyModelViewMatrix();
        renderingViewportPreview = true;
        PlayerPropLayer.setStudioHideProps(!showProps);
        try {
            RenderSystem.viewport(glX, glY, glW, glH);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);

            Matrix4f persp = new Matrix4f().perspective(
                    (float) Math.toRadians(75.0f),
                    (float) vw / Math.max(1.0f, (float) vh),
                    0.04f,
                    64.0f);
            RenderSystem.setProjectionMatrix(persp, VertexSorting.DISTANCE_TO_ORIGIN);

            // Точная позиция глаз с учётом BODY (включая Pivot) и смещения головы
            float[] bodyTr = DOC.evalComposedTransform(BoneId.BODY, playhead);
            float bodyOffX = bodyTr[0];
            float bodyOffY = bodyTr[1];
            float bodyOffZ = bodyTr[2];
            float[] headTr = DOC.evalComposedTransform(BoneId.HEAD, playhead);
            float headOffX = -(headTr[0] / 16f) * 0.9375f;
            float headOffY = -(headTr[1] / 16f) * 0.9375f;
            float headOffZ = (headTr[2] / 16f) * 0.9375f;

            PoseStack viewPose = new PoseStack();
            viewPose.mulPose(Axis.XP.rotationDegrees(fpPitch));
            viewPose.mulPose(Axis.YP.rotationDegrees(fpYaw));
            // Глаза находятся на высоте ~1.58 блока, чуть сзади плеч (+0.12 по Z), чтобы руки и предметы были видны перед камерой
            viewPose.translate(-(bodyOffX + headOffX), -(1.58f + bodyOffY + headOffY), -(0.12f + bodyOffZ + headOffZ));

            // 3D-сетка пола в перспективе для ощущения пространства
            if (showGrid) {
                VertexConsumer lvc = g.bufferSource().getBuffer(RenderType.lines());
                Matrix4f lm = viewPose.last().pose();
                org.joml.Matrix3f nm = viewPose.last().normal();
                for (float d = -3f; d <= 3.01f; d += 0.5f) {
                    boolean c = Math.abs(d) < 0.01f;
                    int r = c ? 88 : 50, gr = c ? 166 : 68, b = c ? 255 : 98, a = c ? 170 : 95;
                    lvc.vertex(lm, d, 0f, -3f).color(r, gr, b, a).normal(nm, 0f, 1f, 0f).endVertex();
                    lvc.vertex(lm, d, 0f, 3f).color(r, gr, b, a).normal(nm, 0f, 1f, 0f).endVertex();
                    lvc.vertex(lm, -3f, 0f, d).color(r, gr, b, a).normal(nm, 1f, 0f, 0f).endVertex();
                    lvc.vertex(lm, 3f, 0f, d).color(r, gr, b, a).normal(nm, 1f, 0f, 0f).endVertex();
                }
                g.flush();
            }

            Lighting.setupFor3DItems();
            // Фантомные блоки в 1P-сцене (синхронизированы с playhead)
            StudioAnimPhantomScene.renderIn3D(g, mc, viewPose, playhead);

            if (paLoaded && mc.player != null) {
                AbstractClientPlayer player = mc.player;
                beginActiveViewportPreview(true);
                PlayerAnimBridge.setFirstPersonPass(true);

                float oldBodyRot = player.yBodyRot, oldBodyRotO = player.yBodyRotO;
                float oldYRot = player.getYRot(), oldYRotO = player.yRotO;
                float oldXRot = player.getXRot(), oldXRotO = player.xRotO;
                float oldHeadRot = player.yHeadRot, oldHeadRotO = player.yHeadRotO;
                float oldWalk = player.walkAnimation.speed();
                float oldAtk = player.attackAnim, oldOAtk = player.oAttackAnim;
                Pose oldPose = player.getPose();

                player.yBodyRot = player.yBodyRotO = 180f;
                player.setYRot(180f); player.yRotO = 180f;
                player.setXRot(0f); player.xRotO = 0f;
                player.yHeadRot = player.yHeadRotO = 180f;
                player.walkAnimation.setSpeed(0f);
                player.attackAnim = player.oAttackAnim = 0f;
                if (oldPose == Pose.CROUCHING) player.setPose(Pose.STANDING);

                EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
                dispatcher.setRenderShadow(false);
                try {
                    dispatcher.render(player, 0.0, 0.0, 0.0, 0.0f, 0.0f, viewPose, g.bufferSource(), 0xF000F0);
                    g.flush();
                } finally {
                    dispatcher.setRenderShadow(true);
                    PlayerAnimBridge.setFirstPersonPass(false);
                    PlayerAnimBridge.endViewportPreview();
                    player.yBodyRot = oldBodyRot; player.yBodyRotO = oldBodyRotO;
                    player.setYRot(oldYRot); player.yRotO = oldYRotO;
                    player.setXRot(oldXRot); player.xRotO = oldXRotO;
                    player.yHeadRot = oldHeadRot; player.yHeadRotO = oldHeadRotO;
                    player.walkAnimation.setSpeed(oldWalk);
                    player.attackAnim = oldAtk; player.oAttackAnim = oldOAtk;
                    if (oldPose == Pose.CROUCHING) player.setPose(oldPose);
                }
            } else if (mc.getEntityModels() != null) {
                boolean slim = mc.player != null && "slim".equals(mc.player.getModelName());
                ResourceLocation skin = mc.player != null ? mc.player.getSkinTextureLocation() : DefaultPlayerSkin.getDefaultSkin();
                PlayerModel<?> model = getFallbackModel(mc, slim);
                model.young = false;
                applyStandaloneBone(model.body, BoneId.TORSO);
                applyStandaloneBone(model.rightArm, BoneId.RIGHT_ARM);
                applyStandaloneBone(model.leftArm, BoneId.LEFT_ARM);

                viewPose.pushPose();
                viewPose.translate(bodyTr[0], bodyTr[1] + 0.7f, bodyTr[2]);
                viewPose.mulPose(Axis.ZP.rotation(bodyTr[5]));
                viewPose.mulPose(Axis.YP.rotation(bodyTr[4]));
                viewPose.mulPose(Axis.XP.rotation(bodyTr[3]));
                viewPose.translate(0f, -0.7f, 0f);
                viewPose.scale(-0.9375f, -0.9375f, 0.9375f);
                viewPose.translate(0f, -1.501f, 0f);

                model.setAllVisible(false);
                model.rightArm.visible = DOC.isBoneVisible(BoneId.RIGHT_ARM);
                model.leftArm.visible = DOC.isBoneVisible(BoneId.LEFT_ARM);
                model.renderToBuffer(viewPose, g.bufferSource().getBuffer(RenderType.entityCutoutNoCull(skin)),
                        0xF000F0, OverlayTexture.NO_OVERLAY, 1f, 1f, 1f, 1f);
                model.rightArm.visible = false;
                model.leftArm.visible = false;
                model.rightSleeve.visible = DOC.isBoneVisible(BoneId.RIGHT_ARM);
                model.leftSleeve.visible = DOC.isBoneVisible(BoneId.LEFT_ARM);
                model.rightSleeve.copyFrom(model.rightArm);
                model.leftSleeve.copyFrom(model.leftArm);
                model.renderToBuffer(viewPose, g.bufferSource().getBuffer(RenderType.entityCutoutNoCullZOffset(skin)),
                        0xF000F0, OverlayTexture.NO_OVERLAY, 1f, 1f, 1f, 1f);
                restoreVisibility(model);
                viewPose.popPose();
                g.flush();
            }
        } finally {
            renderingViewportPreview = false;
            PlayerPropLayer.setStudioHideProps(false);
            mv.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.viewport(0, 0, win.getWidth(), win.getHeight());
            RenderSystem.restoreProjectionMatrix();
            // Сбрасываем глубину внутри области 1P-вьюпорта, чтобы модальные окна и плавающие панели поверх 1P не обрезались
            g.enableScissor(vx, vy, vx + vw, vy + vh);
            RenderSystem.depthMask(true);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            g.disableScissor();
            Lighting.setupForFlatItems();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
    }

    private static void renderFloorGridSmooth(GuiGraphics g, Matrix4f mat) {
        float extent = 1.5f;
        float step = 0.5f;
        for (float v = -extent; v <= extent + 0.01f; v += step) {
            boolean center = Math.abs(v) < 0.01f;
            int colZ = center ? 0xAA3B82F6 : 0x40384A66;
            int colX = center ? 0xAAEF4444 : 0x40384A66;
            Vector4f a1 = project(mat, v, 0f, -extent);
            Vector4f a2 = project(mat, v, 0f, extent);
            drawSmoothLine(g, a1.x, a1.y, a2.x, a2.y, center ? 1.4f : 1.0f, colZ);

            Vector4f b1 = project(mat, -extent, 0f, v);
            Vector4f b2 = project(mat, extent, 0f, v);
            drawSmoothLine(g, b1.x, b1.y, b2.x, b2.y, center ? 1.4f : 1.0f, colX);
        }
        Vector4f f0 = project(mat, 0f, 0.005f, -0.75f);
        Vector4f f1 = project(mat, 0f, 0.005f, -1.25f);
        Vector4f fl = project(mat, -0.16f, 0.005f, -1.05f);
        Vector4f fr = project(mat, 0.16f, 0.005f, -1.05f);
        drawSmoothLine(g, f0.x, f0.y, f1.x, f1.y, 1.4f, 0xBB4CC38A);
        drawSmoothLine(g, f1.x, f1.y, fl.x, fl.y, 1.4f, 0xBB4CC38A);
        drawSmoothLine(g, f1.x, f1.y, fr.x, fr.y, 1.4f, 0xBB4CC38A);
        g.flush();
    }

    /** Рисует живую зелёную 3D-рамку динамического хитбокса и уровень глаз, когда включён DOC.dynamicHitbox. */
    private static void renderDynamicHitboxWireframe(GuiGraphics g, Matrix4f entityToScreen) {
        var box = com.scriptcraft.script.runtime.PlayerAnimHitboxManager.computeBox(DOC.asHitboxSource(), playhead, 180f);
        float x0 = (float) box.minX(), y0 = (float) box.minY(), z0 = (float) box.minZ();
        float x1 = (float) box.maxX(), y1 = (float) box.maxY(), z1 = (float) box.maxZ();
        Vector4f c000 = project(entityToScreen, x0, y0, z0);
        Vector4f c100 = project(entityToScreen, x1, y0, z0);
        Vector4f c010 = project(entityToScreen, x0, y1, z0);
        Vector4f c110 = project(entityToScreen, x1, y1, z0);
        Vector4f c001 = project(entityToScreen, x0, y0, z1);
        Vector4f c101 = project(entityToScreen, x1, y0, z1);
        Vector4f c011 = project(entityToScreen, x0, y1, z1);
        Vector4f c111 = project(entityToScreen, x1, y1, z1);

        int col = 0xCC4CC38A;
        g.pose().pushPose();
        g.pose().translate(0f, 0f, 305f);
        drawSmoothLine(g, c000.x, c000.y, c100.x, c100.y, 1.25f, col);
        drawSmoothLine(g, c100.x, c100.y, c101.x, c101.y, 1.25f, col);
        drawSmoothLine(g, c101.x, c101.y, c001.x, c001.y, 1.25f, col);
        drawSmoothLine(g, c001.x, c001.y, c000.x, c000.y, 1.25f, col);

        drawSmoothLine(g, c010.x, c010.y, c110.x, c110.y, 1.25f, col);
        drawSmoothLine(g, c110.x, c110.y, c111.x, c111.y, 1.25f, col);
        drawSmoothLine(g, c111.x, c111.y, c011.x, c011.y, 1.25f, col);
        drawSmoothLine(g, c011.x, c011.y, c010.x, c010.y, 1.25f, col);

        drawSmoothLine(g, c000.x, c000.y, c010.x, c010.y, 1.25f, col);
        drawSmoothLine(g, c100.x, c100.y, c110.x, c110.y, 1.25f, col);
        drawSmoothLine(g, c101.x, c101.y, c111.x, c111.y, 1.25f, col);
        drawSmoothLine(g, c001.x, c001.y, c011.x, c011.y, 1.25f, col);

        // Уровень глаз (eyeHeight)
        float ey = box.eyeHeight();
        Vector4f e0 = project(entityToScreen, x0, ey, z0);
        Vector4f e1 = project(entityToScreen, x1, ey, z0);
        Vector4f e2 = project(entityToScreen, x1, ey, z1);
        Vector4f e3 = project(entityToScreen, x0, ey, z1);
        int eyeCol = 0xCCF0B85B;
        drawSmoothLine(g, e0.x, e0.y, e1.x, e1.y, 1.1f, eyeCol);
        drawSmoothLine(g, e1.x, e1.y, e2.x, e2.y, 1.1f, eyeCol);
        drawSmoothLine(g, e2.x, e2.y, e3.x, e3.y, 1.1f, eyeCol);
        drawSmoothLine(g, e3.x, e3.y, e0.x, e0.y, 1.1f, eyeCol);
        g.flush();
        g.pose().popPose();
    }

    private static void beginActiveViewportPreview(boolean firstPerson) {
        if (previewNextDoc != null) {
            if (previewInTransition) {
                float w = Math.max(0f, Math.min(1f, previewTransElapsed / Math.max(1f, DOC.transitionTicks)));
                PlayerAnimBridge.beginBlendedViewportPreview(DOC, DOC.endTick, previewNextDoc, previewNextTick, w, firstPerson);
            } else {
                PlayerAnimBridge.beginViewportPreview(previewNextDoc, previewNextTick, firstPerson);
            }
        } else if (previewLoopStarted && previewLoopBlendElapsed >= 0f && previewLoopBlendDur > 0) {
            float w = Math.max(0f, Math.min(1f, previewLoopBlendElapsed / Math.max(1f, previewLoopBlendDur)));
            PlayerAnimBridge.beginBlendedViewportPreview(DOC, DOC.endTick, DOC, playhead, w, firstPerson);
        } else {
            PlayerAnimBridge.beginViewportPreview(DOC, playhead, firstPerson);
        }
    }

    private static float evalActivePreview(BoneId bone, Channel ch) {
        if (previewNextDoc != null) {
            if (previewInTransition) {
                float t = Math.max(0f, Math.min(1f, previewTransElapsed / Math.max(1f, DOC.transitionTicks)));
                float w = t * t * t * (t * (t * 6f - 15f) + 10f);
                float a = DOC.eval(bone, ch, DOC.endTick);
                float b = previewNextDoc.eval(bone, ch, previewNextTick);
                return a + (b - a) * w;
            }
            return previewNextDoc.eval(bone, ch, previewNextTick);
        }
        if (previewLoopStarted && previewLoopBlendElapsed >= 0f && previewLoopBlendDur > 0) {
            float t = Math.max(0f, Math.min(1f, previewLoopBlendElapsed / Math.max(1f, previewLoopBlendDur)));
            float w = t * t * t * (t * (t * 6f - 15f) + 10f);
            float a = DOC.eval(bone, ch, DOC.endTick);
            float b = DOC.eval(bone, ch, playhead);
            return a + (b - a) * w;
        }
        return DOC.eval(bone, ch, playhead);
    }

    private static void renderLivePlayerWithMods(GuiGraphics g, AbstractClientPlayer player,
                                                 float cx, float cy, float pxPerBlock,
                                                 float effPitch, float effYaw, float pivotY) {
        beginActiveViewportPreview(false);
        renderingViewportPreview = true;
        PlayerPropLayer.setStudioHideProps(!showProps);

        float oldBodyRot = player.yBodyRot, oldBodyRotO = player.yBodyRotO;
        float oldYRot = player.getYRot(), oldYRotO = player.yRotO;
        float oldXRot = player.getXRot(), oldXRotO = player.xRotO;
        float oldHeadRot = player.yHeadRot, oldHeadRotO = player.yHeadRotO;
        float oldWalkSpeed = player.walkAnimation.speed();
        float oldAttack = player.attackAnim, oldOAttack = player.oAttackAnim;
        Pose oldPose = player.getPose();
        double oldCloakX = player.xCloak, oldCloakOX = player.xCloakO;
        double oldCloakY = player.yCloak, oldCloakOY = player.yCloakO;
        double oldCloakZ = player.zCloak, oldCloakOZ = player.zCloakO;

        player.yBodyRot = player.yBodyRotO = 180f;
        player.setYRot(180f); player.yRotO = 180f;
        player.setXRot(0f); player.xRotO = 0f;
        player.yHeadRot = player.yHeadRotO = 180f;
        player.walkAnimation.setSpeed(0f);
        player.attackAnim = player.oAttackAnim = 0f;
        if (oldPose == Pose.CROUCHING) {
            player.setPose(Pose.STANDING);
        }
        player.xCloak = player.xCloakO = player.getX();
        player.yCloak = player.yCloakO = player.getY();
        player.zCloak = player.zCloakO = player.getZ();

        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0.0);
        pose.mulPoseMatrix(new Matrix4f().scaling(pxPerBlock, pxPerBlock, -pxPerBlock));
        pose.mulPose(Axis.ZP.rotationDegrees(180f));
        pose.mulPose(Axis.XP.rotationDegrees(-effPitch));
        pose.mulPose(Axis.YP.rotationDegrees(effYaw));
        pose.translate(0f, -pivotY, 0f);

        Lighting.setupForEntityInInventory();
        Minecraft mc = Minecraft.getInstance();
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        Quaternionf camQuat = new Quaternionf().rotationZ((float) Math.PI);
        dispatcher.overrideCameraOrientation(camQuat);
        dispatcher.setRenderShadow(false);
        try {
            StudioAnimPhantomScene.renderIn3D(g, mc, pose, playhead);
            dispatcher.render(player, 0.0, 0.0, 0.0, 0.0f, 0.0f, pose, g.bufferSource(), 0xF000F0);
            g.flush();
        } finally {
            dispatcher.setRenderShadow(true);
            pose.popPose();
            renderingViewportPreview = false;
            PlayerPropLayer.setStudioHideProps(false);
            Lighting.setupForFlatItems();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

            player.yBodyRot = oldBodyRot; player.yBodyRotO = oldBodyRotO;
            player.setYRot(oldYRot); player.yRotO = oldYRotO;
            player.setXRot(oldXRot); player.xRotO = oldXRotO;
            player.yHeadRot = oldHeadRot; player.yHeadRotO = oldHeadRotO;
            player.walkAnimation.setSpeed(oldWalkSpeed);
            player.attackAnim = oldAttack; player.oAttackAnim = oldOAttack;
            if (oldPose == Pose.CROUCHING) {
                player.setPose(oldPose);
            }
            player.xCloak = oldCloakX; player.xCloakO = oldCloakOX;
            player.yCloak = oldCloakY; player.yCloakO = oldCloakOY;
            player.zCloak = oldCloakZ; player.zCloakO = oldCloakOZ;

            PlayerAnimBridge.endViewportPreview();
        }
    }

    private static void renderStandalonePlayerModel(GuiGraphics g, Minecraft mc,
                                                    float cx, float cy, float pxPerBlock,
                                                    float effPitch, float effYaw, float pivotY) {
        if (mc.getEntityModels() == null) return;
        boolean slim = mc.player != null && "slim".equals(mc.player.getModelName());
        ResourceLocation skin = mc.player != null
                ? mc.player.getSkinTextureLocation()
                : DefaultPlayerSkin.getDefaultSkin();
        PlayerModel<?> model = getFallbackModel(mc, slim);
        model.young = false;

        applyStandaloneBone(model.head, BoneId.HEAD);
        applyStandaloneBone(model.body, BoneId.TORSO);
        applyStandaloneBone(model.rightArm, BoneId.RIGHT_ARM);
        applyStandaloneBone(model.leftArm, BoneId.LEFT_ARM);
        applyStandaloneBone(model.rightLeg, BoneId.RIGHT_LEG);
        applyStandaloneBone(model.leftLeg, BoneId.LEFT_LEG);

        float[] bodyTr = evalActiveComposed(BoneId.BODY);
        float bsx = Math.max(0.05f, Math.min(8f, evalActivePreview(BoneId.BODY, Channel.SCALE_X)));
        float bsy = Math.max(0.05f, Math.min(8f, evalActivePreview(BoneId.BODY, Channel.SCALE_Y)));
        float bsz = Math.max(0.05f, Math.min(8f, evalActivePreview(BoneId.BODY, Channel.SCALE_Z)));

        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0.0);
        pose.mulPoseMatrix(new Matrix4f().scaling(pxPerBlock, pxPerBlock, -pxPerBlock));
        pose.mulPose(Axis.ZP.rotationDegrees(180f));
        pose.mulPose(Axis.XP.rotationDegrees(-effPitch));
        pose.mulPose(Axis.YP.rotationDegrees(effYaw));
        pose.translate(0f, -pivotY, 0f);

        Lighting.setupForEntityInInventory();
        StudioAnimPhantomScene.renderIn3D(g, mc, pose, playhead);

        pose.translate(bodyTr[0], bodyTr[1] + 0.7f, bodyTr[2]);
        pose.mulPose(Axis.ZP.rotation(bodyTr[5]));
        pose.mulPose(Axis.YP.rotation(bodyTr[4]));
        pose.mulPose(Axis.XP.rotation(bodyTr[3]));
        pose.translate(0f, -0.7f, 0f);
        pose.scale(-0.9375f * bsx, -0.9375f * bsy, 0.9375f * bsz);
        pose.translate(0f, -1.501f, 0f);

        var buf = g.bufferSource();
        setOverlayLayer(model, false);
        model.renderToBuffer(pose, buf.getBuffer(RenderType.entityCutoutNoCull(skin)),
                0xF000F0, OverlayTexture.NO_OVERLAY, 1f, 1f, 1f, 1f);
        setOverlayLayer(model, true);
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
        model.renderToBuffer(pose, buf.getBuffer(RenderType.entityCutoutNoCullZOffset(skin)),
                0xF000F0, OverlayTexture.NO_OVERLAY, 1f, 1f, 1f, 1f);
        restoreVisibility(model);
        pose.popPose();
        g.flush();
        Lighting.setupForFlatItems();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    private static float[] evalActiveComposed(BoneId bone) {
        if (previewNextDoc != null) {
            if (previewInTransition) {
                float t = Math.max(0f, Math.min(1f, previewTransElapsed / Math.max(1f, DOC.transitionTicks)));
                float w = t * t * t * (t * (t * 6f - 15f) + 10f);
                float[] a = DOC.evalComposedTransform(bone, DOC.endTick);
                float[] b = previewNextDoc.evalComposedTransform(bone, previewNextTick);
                float[] out = new float[8];
                for (int i = 0; i < 6; i++) out[i] = a[i] + (b[i] - a[i]) * w;
                out[6] = Math.max(a[6], b[6]);
                out[7] = Math.max(a[7], b[7]);
                return out;
            }
            return previewNextDoc.evalComposedTransform(bone, previewNextTick);
        }
        return DOC.evalComposedTransform(bone, playhead);
    }

    private static void applyStandaloneBone(ModelPart part, BoneId bone) {
        part.visible = DOC.isBoneVisible(bone);
        float[] tr = evalActiveComposed(bone);
        part.x = tr[0];
        part.y = tr[1];
        part.z = tr[2];
        part.xRot = tr[3];
        part.yRot = tr[4];
        part.zRot = tr[5];
        part.xScale = Math.max(0.05f, Math.min(8f, evalActivePreview(bone, Channel.SCALE_X)));
        part.yScale = Math.max(0.05f, Math.min(8f, evalActivePreview(bone, Channel.SCALE_Y)));
        part.zScale = Math.max(0.05f, Math.min(8f, evalActivePreview(bone, Channel.SCALE_Z)));
    }

    private static PlayerModel<?> getFallbackModel(Minecraft mc, boolean slim) {
        if (slim) {
            if (fallbackSlim == null) {
                fallbackSlim = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            }
            return fallbackSlim;
        }
        if (fallbackWide == null) {
            fallbackWide = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        }
        return fallbackWide;
    }

    private static void setOverlayLayer(PlayerModel<?> m, boolean overlay) {
        m.head.visible = !overlay && DOC.isBoneVisible(BoneId.HEAD);
        m.body.visible = !overlay && DOC.isBoneVisible(BoneId.TORSO);
        m.rightArm.visible = !overlay && DOC.isBoneVisible(BoneId.RIGHT_ARM);
        m.leftArm.visible = !overlay && DOC.isBoneVisible(BoneId.LEFT_ARM);
        m.rightLeg.visible = !overlay && DOC.isBoneVisible(BoneId.RIGHT_LEG);
        m.leftLeg.visible = !overlay && DOC.isBoneVisible(BoneId.LEFT_LEG);
        m.hat.visible = overlay && DOC.isBoneVisible(BoneId.HEAD);
        m.jacket.visible = overlay && DOC.isBoneVisible(BoneId.TORSO);
        m.rightSleeve.visible = overlay && DOC.isBoneVisible(BoneId.RIGHT_ARM);
        m.leftSleeve.visible = overlay && DOC.isBoneVisible(BoneId.LEFT_ARM);
        m.rightPants.visible = overlay && DOC.isBoneVisible(BoneId.RIGHT_LEG);
        m.leftPants.visible = overlay && DOC.isBoneVisible(BoneId.LEFT_LEG);
    }

    private static void restoreVisibility(PlayerModel<?> m) {
        m.head.visible = m.body.visible = m.rightArm.visible = m.leftArm.visible = m.rightLeg.visible = m.leftLeg.visible = true;
        m.hat.visible = m.jacket.visible = m.rightSleeve.visible = m.leftSleeve.visible = m.rightPants.visible = m.leftPants.visible = true;
    }

    // --- 3D проецирование скелета + ортогональный X/Y/Z + Pivot + 2 стрелки изгиба (B / D) ---

    private static Matrix4f buildModelRootMatrix(Matrix4f entityToScreen, BoneId pertBone, Channel pertCh, float pertDelta) {
        float px = evalPert(BoneId.BODY, Channel.POS_X, pertBone, pertCh, pertDelta);
        float py = evalPert(BoneId.BODY, Channel.POS_Y, pertBone, pertCh, pertDelta);
        float pz = evalPert(BoneId.BODY, Channel.POS_Z, pertBone, pertCh, pertDelta);
        float rx = evalPert(BoneId.BODY, Channel.ROT_X, pertBone, pertCh, pertDelta);
        float ry = evalPert(BoneId.BODY, Channel.ROT_Y, pertBone, pertCh, pertDelta);
        float rz = evalPert(BoneId.BODY, Channel.ROT_Z, pertBone, pertCh, pertDelta);
        float pvx = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_X, evalPert(BoneId.BODY, Channel.PIVOT_X, pertBone, pertCh, pertDelta), 0f);
        float pvy = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Y, evalPert(BoneId.BODY, Channel.PIVOT_Y, pertBone, pertCh, pertDelta), 0f);
        float pvz = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Z, evalPert(BoneId.BODY, Channel.PIVOT_Z, pertBone, pertCh, pertDelta), 0f);

        float ex = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_X, px, 0f);
        float ey = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Y, py, 0f);
        float ez = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Z, pz, 0f);

        return new Matrix4f(entityToScreen)
                .translate(ex + pvx, ey + 0.7f + pvy, ez + pvz)
                .rotateZ((float) Math.toRadians(rz))
                .rotateY((float) Math.toRadians(ry))
                .rotateX((float) Math.toRadians(rx))
                .translate(-pvx, -0.7f - pvy, -pvz)
                .scale(-0.9375f, -0.9375f, 0.9375f)
                .translate(0f, -1.501f, 0f);
    }

    private static float evalPert(BoneId b, Channel c, BoneId pertBone, Channel pertCh, float pertDelta) {
        float v = DOC.eval(b, c, playhead);
        return (b == pertBone && c == pertCh) ? v + pertDelta : v;
    }

    /** Экранные координаты точки-пивота (центра вращения) и базового сустава выбранной кости. */
    private static float[] evalBonePivotAndJointScreen(Matrix4f entityToScreen, BoneId targetBone) {
        if (targetBone == BoneId.BODY) {
            float ex = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_X, DOC.eval(BoneId.BODY, Channel.POS_X, playhead), 0f);
            float ey = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Y, DOC.eval(BoneId.BODY, Channel.POS_Y, playhead), 0f);
            float ez = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Z, DOC.eval(BoneId.BODY, Channel.POS_Z, playhead), 0f);
            float pvx = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_X, DOC.eval(BoneId.BODY, Channel.PIVOT_X, playhead), 0f);
            float pvy = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Y, DOC.eval(BoneId.BODY, Channel.PIVOT_Y, playhead), 0f);
            float pvz = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Z, DOC.eval(BoneId.BODY, Channel.PIVOT_Z, playhead), 0f);
            Vector4f j = project(entityToScreen, ex, ey + 0.7f, ez);
            Vector4f p = project(entityToScreen, ex + pvx, ey + 0.7f + pvy, ez + pvz);
            return new float[]{p.x, p.y, j.x, j.y};
        }
        Matrix4f modelRoot = buildModelRootMatrix(entityToScreen, null, null, 0f);
        if (targetBone == BoneId.RIGHT_ITEM || targetBone == BoneId.LEFT_ITEM) {
            Vector4f o = evalBoneFeatureScreen(entityToScreen, targetBone, null, null, 0f, false);
            return new float[]{o.x, o.y, o.x, o.y};
        }
        Matrix4f parentM = (DOC.torsoParenting && (targetBone == BoneId.HEAD || targetBone == BoneId.RIGHT_ARM || targetBone == BoneId.LEFT_ARM))
                ? buildPartMatrix(modelRoot, BoneId.TORSO, null, null, 0f)
                : modelRoot;
        float ex = StudioAnimModel.uiPosToEngine(targetBone, Channel.POS_X, DOC.eval(targetBone, Channel.POS_X, playhead), targetBone.defX);
        float ey = StudioAnimModel.uiPosToEngine(targetBone, Channel.POS_Y, DOC.eval(targetBone, Channel.POS_Y, playhead), targetBone.defY);
        float ez = StudioAnimModel.uiPosToEngine(targetBone, Channel.POS_Z, DOC.eval(targetBone, Channel.POS_Z, playhead), targetBone.defZ);
        float pvx = DOC.eval(targetBone, Channel.PIVOT_X, playhead);
        float pvy = -DOC.eval(targetBone, Channel.PIVOT_Y, playhead);
        float pvz = DOC.eval(targetBone, Channel.PIVOT_Z, playhead);
        Vector4f j = project(parentM, ex / 16f, ey / 16f, ez / 16f);
        Vector4f p = project(parentM, (ex + pvx) / 16f, (ey + pvy) / 16f, (ez + pvz) / 16f);
        return new float[]{p.x, p.y, j.x, j.y};
    }

    private static Vector4f evalBoneFeatureScreen(Matrix4f entityToScreen, BoneId targetBone,
                                                  BoneId pertBone, Channel pertCh, float pertDelta,
                                                  boolean tipPoint) {
        if (targetBone == BoneId.BODY) {
            float ex = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_X, evalPert(BoneId.BODY, Channel.POS_X, pertBone, pertCh, pertDelta), 0f);
            float ey = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Y, evalPert(BoneId.BODY, Channel.POS_Y, pertBone, pertCh, pertDelta), 0f);
            float ez = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Z, evalPert(BoneId.BODY, Channel.POS_Z, pertBone, pertCh, pertDelta), 0f);
            float pvx = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_X, evalPert(BoneId.BODY, Channel.PIVOT_X, pertBone, pertCh, pertDelta), 0f);
            float pvy = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Y, evalPert(BoneId.BODY, Channel.PIVOT_Y, pertBone, pertCh, pertDelta), 0f);
            float pvz = StudioAnimModel.uiPosToEngine(BoneId.BODY, Channel.POS_Z, evalPert(BoneId.BODY, Channel.PIVOT_Z, pertBone, pertCh, pertDelta), 0f);
            float rx = evalPert(BoneId.BODY, Channel.ROT_X, pertBone, pertCh, pertDelta);
            float ry = evalPert(BoneId.BODY, Channel.ROT_Y, pertBone, pertCh, pertDelta);
            float rz = evalPert(BoneId.BODY, Channel.ROT_Z, pertBone, pertCh, pertDelta);
            if (!tipPoint) {
                return project(entityToScreen, ex + pvx, ey + 0.7f + pvy, ez + pvz);
            }
            Matrix4f bodyRotM = new Matrix4f(entityToScreen)
                    .translate(ex + pvx, ey + 0.7f + pvy, ez + pvz)
                    .rotateZ((float) Math.toRadians(rz))
                    .rotateY((float) Math.toRadians(ry))
                    .rotateX((float) Math.toRadians(rx));
            if (pertCh == Channel.ROT_Y) return project(bodyRotM, 0f, 0f, -0.55f);
            return project(bodyRotM, 0f, 0.75f, 0f);
        }

        Matrix4f modelRoot = buildModelRootMatrix(entityToScreen, pertBone, pertCh, pertDelta);
        if (targetBone == BoneId.RIGHT_ITEM || targetBone == BoneId.LEFT_ITEM) {
            BoneId arm = targetBone == BoneId.RIGHT_ITEM ? BoneId.RIGHT_ARM : BoneId.LEFT_ARM;
            Matrix4f armM = buildPartMatrix(modelRoot, arm, pertBone, pertCh, pertDelta);
            float ox = targetBone == BoneId.RIGHT_ITEM ? -1f : 1f;
            float px = ox + evalPert(targetBone, Channel.POS_X, pertBone, pertCh, pertDelta);
            float py = 10f - evalPert(targetBone, Channel.POS_Y, pertBone, pertCh, pertDelta);
            float pz = -2f + evalPert(targetBone, Channel.POS_Z, pertBone, pertCh, pertDelta);
            Matrix4f itemM = new Matrix4f(armM)
                    .translate(px / 16f, py / 16f, pz / 16f)
                    .rotateZ((float) Math.toRadians(evalPert(targetBone, Channel.ROT_Z, pertBone, pertCh, pertDelta)))
                    .rotateY((float) Math.toRadians(evalPert(targetBone, Channel.ROT_Y, pertBone, pertCh, pertDelta)))
                    .rotateX((float) Math.toRadians(evalPert(targetBone, Channel.ROT_X, pertBone, pertCh, pertDelta)));
            if (!tipPoint) return project(itemM, 0f, 0f, 0f);
            if (pertCh == Channel.ROT_Z) return project(itemM, 4f / 16f, 0f, 0f);
            return project(itemM, 0f, 0f, -6f / 16f);
        }

        Matrix4f m = buildPartMatrix(modelRoot, targetBone, pertBone, pertCh, pertDelta);
        if (!tipPoint) {
            float pvx = evalPert(targetBone, Channel.PIVOT_X, pertBone, pertCh, pertDelta);
            float pvy = -evalPert(targetBone, Channel.PIVOT_Y, pertBone, pertCh, pertDelta);
            float pvz = evalPert(targetBone, Channel.PIVOT_Z, pertBone, pertCh, pertDelta);
            return project(m, pvx / 16f, pvy / 16f, pvz / 16f);
        }
        if (pertCh == Channel.BEND_ANG || pertCh == Channel.BEND_DIR) {
            float dirRad = (float) Math.toRadians(evalPert(targetBone, Channel.BEND_DIR, pertBone, pertCh, pertDelta));
            float angRad = (float) Math.toRadians(evalPert(targetBone, Channel.BEND_ANG, pertBone, pertCh, pertDelta));
            float halfLen = 6f / 16f;
            float bendDisp = (float) Math.sin(angRad * 0.5f) * halfLen;
            float bx = -(float) Math.sin(dirRad) * bendDisp;
            float bz = (float) Math.cos(dirRad) * bendDisp;
            return project(m, bx, 10f / 16f, bz);
        }
        if (pertCh == Channel.ROT_Y) {
            return project(m, 0f, 4f / 16f, -5f / 16f);
        }
        float tipY = targetBone == BoneId.HEAD ? -7.5f : (targetBone == BoneId.TORSO ? 11f : 10.5f);
        return project(m, 0f, tipY / 16f, 0f);
    }

    private static Matrix4f buildPartMatrix(Matrix4f modelRoot, BoneId bone, BoneId pertBone, Channel pertCh, float pertDelta) {
        Matrix4f parent = modelRoot;
        if (DOC.torsoParenting && (bone == BoneId.HEAD || bone == BoneId.RIGHT_ARM || bone == BoneId.LEFT_ARM)) {
            parent = buildPartLocalMatrix(modelRoot, BoneId.TORSO, pertBone, pertCh, pertDelta);
        }
        return buildPartLocalMatrix(parent, bone, pertBone, pertCh, pertDelta);
    }

    private static Matrix4f buildPartLocalMatrix(Matrix4f base, BoneId bone, BoneId pertBone, Channel pertCh, float pertDelta) {
        float ex = StudioAnimModel.uiPosToEngine(bone, Channel.POS_X, evalPert(bone, Channel.POS_X, pertBone, pertCh, pertDelta), bone.defX);
        float ey = StudioAnimModel.uiPosToEngine(bone, Channel.POS_Y, evalPert(bone, Channel.POS_Y, pertBone, pertCh, pertDelta), bone.defY);
        float ez = StudioAnimModel.uiPosToEngine(bone, Channel.POS_Z, evalPert(bone, Channel.POS_Z, pertBone, pertCh, pertDelta), bone.defZ);
        float pvx = evalPert(bone, Channel.PIVOT_X, pertBone, pertCh, pertDelta);
        float pvy = -evalPert(bone, Channel.PIVOT_Y, pertBone, pertCh, pertDelta);
        float pvz = evalPert(bone, Channel.PIVOT_Z, pertBone, pertCh, pertDelta);
        float rx = evalPert(bone, Channel.ROT_X, pertBone, pertCh, pertDelta);
        float ry = evalPert(bone, Channel.ROT_Y, pertBone, pertCh, pertDelta);
        float rz = evalPert(bone, Channel.ROT_Z, pertBone, pertCh, pertDelta);
        return new Matrix4f(base)
                .translate((ex + pvx) / 16f, (ey + pvy) / 16f, (ez + pvz) / 16f)
                .rotateZ((float) Math.toRadians(rz))
                .rotateY((float) Math.toRadians(ry))
                .rotateX((float) Math.toRadians(rx))
                .translate(-pvx / 16f, -pvy / 16f, -pvz / 16f);
    }

    private static void computeBoneProjections(Matrix4f entityToScreen) {
        projectedBones.clear();
        Matrix4f modelRoot = buildModelRootMatrix(entityToScreen, null, null, 0f);

        addProjectedBone(BoneId.BODY, modelRoot, 0f, 11.2f, 0f, 0f, 11.2f, -3.5f);
        addLimbProjection(BoneId.TORSO, modelRoot, 0f, 11f, 0f);
        addLimbProjection(BoneId.HEAD, modelRoot, 0f, -7.5f, 0f);
        Matrix4f rArmMat = addLimbProjection(BoneId.RIGHT_ARM, modelRoot, -1f, 10f, 0f);
        Matrix4f lArmMat = addLimbProjection(BoneId.LEFT_ARM, modelRoot, 1f, 10f, 0f);
        addProjectedItem(BoneId.RIGHT_ITEM, rArmMat, -1f);
        addProjectedItem(BoneId.LEFT_ITEM, lArmMat, 1f);
        addLimbProjection(BoneId.RIGHT_LEG, modelRoot, 0f, 12f, 0f);
        addLimbProjection(BoneId.LEFT_LEG, modelRoot, 0f, 12f, 0f);

        // 1) Ортогональный 3D-Гизмо в суставе выбранной кости:
        //    X (красный) = Вправо, Y (зелёный) = СТРОГО ВВЕРХ, Z (синий) = Вперёд (перпендикулярно X и Y — никогда не сливается с Y!)
        Vector4f origin = evalBoneFeatureScreen(entityToScreen, selectedBone, null, null, 0f, false);
        gizmoOriginX = origin.x;
        gizmoOriginY = origin.y;

        // Проецируем строгие ортогональные 3D-направления сцены через верхнюю 3×3 часть entityToScreen
        Vector4f wZero = project(entityToScreen, 0f, 0f, 0f);
        Vector4f wRight = project(entityToScreen, -1f, 0f, 0f); // +X сцены (вправо при взгляде спереди)
        Vector4f wUp = project(entityToScreen, 0f, 1f, 0f);     // +Y сцены (СТРОГО ВВЕРХ!)
        Vector4f wFwd = project(entityToScreen, 0f, 0f, -1f);   // Вперёд к зрителю (ортогонально X и Y)

        float handleLen = 28f;
        setAxisTip(0, wRight.x - wZero.x, wRight.y - wZero.y, 1f, 0f, handleLen);
        setAxisTip(1, wUp.x - wZero.x, wUp.y - wZero.y, 0f, -1f, handleLen);

        float zDx = wFwd.x - wZero.x;
        float zDy = wFwd.y - wZero.y;
        float zLen = (float) Math.hypot(zDx, zDy);
        // Защита от слияния Z с Y при взгляде строго анфас (Yaw≈0) или сверху: уводим Z в чистую изометрическую диагональ!
        float yDx = gizmoTipX[1] - gizmoOriginX;
        float yDy = gizmoTipY[1] - gizmoOriginY;
        float yNorm = Math.max(1f, (float) Math.hypot(yDx, yDy));
        float cosZY = zLen > 0.001f ? Math.abs((zDx * yDx + zDy * yDy) / (zLen * yNorm)) : 1f;
        if (zLen < 7f || cosZY > 0.90f) {
            zDx = -0.76f;
            zDy = 0.65f;
        }
        setAxisTip(2, zDx, zDy, -0.76f, 0.65f, handleLen);

        // 2) Две отдельные изгибочные стрелки Bendy-lib (B = угол, D = направление) посередине сгибаемой кости!
        hasBendGizmo = selectedBone.bendable;
        if (hasBendGizmo) {
            ProjectedBone selSeg = null;
            for (ProjectedBone pb : projectedBones) {
                if (pb.bone == selectedBone) {
                    selSeg = pb;
                    break;
                }
            }
            if (selSeg != null) {
                float sx = selSeg.ex - selSeg.sx;
                float sy = selSeg.ey - selSeg.sy;
                float segLen = (float) Math.hypot(sx, sy);
                if (segLen >= 26f) {
                    // Размещаем узел изгиба в локте / колене / середине спины (62% длины кости)
                    bendOriginX = selSeg.sx + sx * 0.62f;
                    bendOriginY = selSeg.sy + sy * 0.62f;
                } else {
                    // Если кость короткая (например BODY) или смотрит в камеру — выносим узел вправо-вниз на 26px от сустава
                    bendOriginX = gizmoOriginX + 22f;
                    bendOriginY = gizmoOriginY + 18f;
                }
            } else {
                bendOriginX = gizmoOriginX + 22f;
                bendOriginY = gizmoOriginY + 18f;
            }

            // Направление стрелки B (угол изгиба) — по реальной 2D-производной изгиба кости
            Vector4f bp0 = evalBoneFeatureScreen(entityToScreen, selectedBone, selectedBone, Channel.BEND_ANG, 0f, true);
            Vector4f bp1 = evalBoneFeatureScreen(entityToScreen, selectedBone, selectedBone, Channel.BEND_ANG, 5f, true);
            float bdx = bp1.x - bp0.x;
            float bdy = bp1.y - bp0.y;
            float blen = (float) Math.hypot(bdx, bdy);
            if (blen < 0.4f) {
                bdx = -0.85f;
                bdy = -0.52f;
                blen = (float) Math.hypot(bdx, bdy);
            }
            float ux = bdx / blen;
            float uy = bdy / blen;
            bendTipX[0] = bendOriginX + ux * 23f;
            bendTipY[0] = bendOriginY + uy * 23f;

            // Стрелка D (направление изгиба) — строго под +90° к стрелке B, поэтому они НИКОГДА не сливаются!
            bendTipX[1] = bendOriginX - uy * 21f;
            bendTipY[1] = bendOriginY + ux * 21f;
        }
    }

    private static void setAxisTip(int idx, float dx, float dy, float defX, float defY, float lenPx) {
        float l = (float) Math.hypot(dx, dy);
        if (l < 0.001f) {
            dx = defX;
            dy = defY;
            l = (float) Math.hypot(dx, dy);
        }
        gizmoTipX[idx] = gizmoOriginX + (dx / l) * lenPx;
        gizmoTipY[idx] = gizmoOriginY + (dy / l) * lenPx;
    }

    private static Matrix4f addLimbProjection(BoneId bone, Matrix4f modelRoot, float tipDx, float tipDy, float tipDz) {
        Matrix4f m = buildPartMatrix(modelRoot, bone, null, null, 0f);
        Vector4f s = project(m, 0f, 0f, 0f);
        Vector4f e = project(m, tipDx / 16f, tipDy / 16f, tipDz / 16f);
        projectedBones.add(new ProjectedBone(bone, s.x, s.y, e.x, e.y, (s.z + e.z) * 0.5f));
        return m;
    }

    private static void addProjectedBone(BoneId bone, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1) {
        Vector4f s = project(m, x0 / 16f, y0 / 16f, z0 / 16f);
        Vector4f e = project(m, x1 / 16f, y1 / 16f, z1 / 16f);
        projectedBones.add(new ProjectedBone(bone, s.x, s.y, e.x, e.y, s.z));
    }

    private static void addProjectedItem(BoneId bone, Matrix4f armMat, float ox) {
        float px = ox + DOC.eval(bone, Channel.POS_X, playhead);
        float py = 10f - DOC.eval(bone, Channel.POS_Y, playhead);
        float pz = -2f + DOC.eval(bone, Channel.POS_Z, playhead);
        Matrix4f m = new Matrix4f(armMat).translate(px / 16f, py / 16f, pz / 16f);
        Vector4f s = project(m, 0f, 0f, 0f);
        Vector4f e = project(m, 0f, 0f, -5f / 16f);
        projectedBones.add(new ProjectedBone(bone, s.x, s.y, e.x, e.y, s.z));
    }

    private static Vector4f project(Matrix4f mat, float x, float y, float z) {
        return mat.transform(new Vector4f(x, y, z, 1.0f));
    }

    private static void updateViewportHover(int mx, int my, int x, int y, int w, int h) {
        hoveredGizmoHandle = -1;
        hoveredViewportBone = null;
        if (!hover(mx, my, x, y, w, h)) return;

        float bestDist = 9.5f;
        for (int a = 0; a < 3; a++) {
            float d = distToSegment(mx, my, gizmoOriginX, gizmoOriginY, gizmoTipX[a], gizmoTipY[a]);
            if (d < bestDist) {
                bestDist = d;
                hoveredGizmoHandle = a;
            }
        }
        if (hasBendGizmo) {
            for (int b = 0; b < 2; b++) {
                float d = distToSegment(mx, my, bendOriginX, bendOriginY, bendTipX[b], bendTipY[b]);
                if (d < bestDist) {
                    bestDist = d;
                    hoveredGizmoHandle = 3 + b;
                }
            }
        }
        if (hoveredGizmoHandle >= 0) return;

        float bestScore = 15f;
        for (ProjectedBone pb : projectedBones) {
            if (!DOC.isBoneVisible(pb.bone)) continue;
            float radius = (pb.bone == BoneId.BODY || pb.bone == BoneId.RIGHT_ITEM || pb.bone == BoneId.LEFT_ITEM) ? 9f : 14f;
            float d = distToSegment(mx, my, pb.sx, pb.sy, pb.ex, pb.ey);
            if (d <= radius && d < bestScore) {
                bestScore = d;
                hoveredViewportBone = pb.bone;
            }
        }
    }

    private static void renderSkeletonOverlayAndGizmo(GuiGraphics g, Font font, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 310f);

        if (hoveredViewportBone != null && hoveredViewportBone != selectedBone) {
            for (ProjectedBone pb : projectedBones) {
                if (pb.bone == hoveredViewportBone) {
                    drawSmoothLine(g, pb.sx, pb.sy, pb.ex, pb.ey, 2.0f, 0xBBFFFFFF);
                    int jx = Math.round(pb.sx), jy = Math.round(pb.sy);
                    g.fill(jx - 3, jy - 3, jx + 3, jy + 3, pb.bone.color);
                    g.drawString(font, Messages.get(pb.bone.langKey), mx + 8, my - 10, pb.bone.color, true);
                    break;
                }
            }
        }

        for (ProjectedBone pb : projectedBones) {
            if (pb.bone == selectedBone) {
                drawSmoothLine(g, pb.sx, pb.sy, pb.ex, pb.ey, 2.0f, (0xAA000000) | (selectedBone.color & 0x00FFFFFF));
                break;
            }
        }

        // 1) Ортогональные оси X, Y (вверх), Z в точке пивота выбранной кости
        float[] pj = evalBonePivotAndJointScreen(lastEntityToScreen, selectedBone);
        if (toolMode == ToolMode.PIVOT || DOC.hasPivotKeys(selectedBone)) {
            if (Math.hypot(pj[0] - pj[2], pj[1] - pj[3]) > 2.5f) {
                drawSmoothLine(g, pj[2], pj[3], pj[0], pj[1], 1.2f, 0xCCF59E0B);
                int jx = Math.round(pj[2]), jy = Math.round(pj[3]);
                g.fill(jx - 2, jy - 2, jx + 2, jy + 2, 0x99FFFFFF);
            }
        }
        int[] axisColors = {0xFFEF4444, 0xFF22C55E, 0xFF3B82F6};
        String[] axisNames = {"X", "Y", "Z"};
        for (int a = 0; a < 3; a++) {
            boolean active = (dragKind == DragKind.GIZMO_POSE && dragGizmoHandle == a)
                    || hoveredGizmoHandle == a || axisLock == a;
            int col = active ? 0xFFFFE066 : (toolMode == ToolMode.PIVOT ? 0xFFF59E0B : axisColors[a]);
            drawArrowHandle(g, gizmoOriginX, gizmoOriginY, gizmoTipX[a], gizmoTipY[a],
                    active ? 2.2f : 1.5f, col, toolMode == ToolMode.ROTATE ? 1 : (toolMode == ToolMode.SCALE ? 2 : 0));
            if (active || a == 1 || toolMode == ToolMode.PIVOT) {
                g.drawString(font, axisNames[a], Math.round(gizmoTipX[a]) + 4, Math.round(gizmoTipY[a]) - 4, col, true);
            }
        }
        int ox = Math.round(gizmoOriginX);
        int oy = Math.round(gizmoOriginY);
        if (toolMode == ToolMode.PIVOT || DOC.hasPivotKeys(selectedBone)) {
            StudioIcons.drawPivotTool(g, gizmoOriginX, gizmoOriginY, 12.0f, 0xFFF59E0B);
        } else {
            g.fill(ox - 3, oy - 3, ox + 3, oy + 3, GOLD);
            g.fill(ox - 1, oy - 1, ox + 1, oy + 1, 0xFF0E1420);
        }

        // 2) Две отдельные стрелки Изгиба (B — угол, D — направление) в локте / колене / центре кости
        if (hasBendGizmo) {
            int[] bendCols = {PINK, PURPLE};
            String[] bendNames = {"B⌒", "D⟳"};
            for (int b = 0; b < 2; b++) {
                int hIdx = 3 + b;
                boolean active = (dragKind == DragKind.GIZMO_POSE && dragGizmoHandle == hIdx)
                        || hoveredGizmoHandle == hIdx;
                int col = active ? 0xFFFFE066 : bendCols[b];
                drawArrowHandle(g, bendOriginX, bendOriginY, bendTipX[b], bendTipY[b],
                        active ? 2.2f : 1.5f, col, 0);
                g.drawString(font, active ? bendNames[b] : (b == 0 ? "B" : "D"),
                        Math.round(bendTipX[b]) + 4, Math.round(bendTipY[b]) - 4, col, true);
            }
            int bx = Math.round(bendOriginX);
            int by = Math.round(bendOriginY);
            drawDiamond(g, bx, by, PINK, false);
        }

        g.flush();
        g.pose().popPose();
    }

    /** Рисует стрелку Гизмо: tipStyle 0 = острый наконечник (Move/Bend), 1 = кольцо (Rotate), 2 = кубик (Scale). */
    private static void drawArrowHandle(GuiGraphics g, float x0, float y0, float x1, float y1,
                                        float width, int col, int tipStyle) {
        drawSmoothLine(g, x0, y0, x1, y1, width, col);
        float dx = x1 - x0, dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len > 4f) {
            float ux = dx / len, uy = dy / len;
            float px = -uy, py = ux;
            if (tipStyle == 1) {
                int tx = Math.round(x1), ty = Math.round(y1);
                g.fill(tx - 3, ty - 3, tx + 3, ty + 3, col);
                g.fill(tx - 1, ty - 1, tx + 1, ty + 1, 0xFF0E1420);
            } else if (tipStyle == 2) {
                int tx = Math.round(x1), ty = Math.round(y1);
                g.fill(tx - 3, ty - 3, tx + 3, ty + 3, col);
                border(g, tx - 3, ty - 3, 6, 6, 0xFF0E1420);
            } else {
                drawSmoothLine(g, x1, y1, x1 - ux * 5.5f + px * 3.2f, y1 - uy * 5.5f + py * 3.2f, width, col);
                drawSmoothLine(g, x1, y1, x1 - ux * 5.5f - px * 3.2f, y1 - uy * 5.5f - py * 3.2f, width, col);
            }
        }
    }

    // -------------------------------------------------------------------------
    //  4. ПРАВАЯ ПАНЕЛЬ: ИНСПЕКТОР КОСТИ, ГРАФИК EASING И НАСТРОЙКИ
    // -------------------------------------------------------------------------

    private static void renderRightInspector(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my, boolean floating) {
        AnimPanelState st = PanelId.RIGHT.state();
        if (floating) {
            g.fill(x + 2, y + 2, x + w + 3, y + h + 3, 0x66000000);
        }
        g.fill(x, y, x + w, y + h, floating ? SURFACE_FLOAT : SURFACE);
        border(g, x, y, w, h, floating ? EDGE_HOT : EDGE);

        if (st.docked && st.collapsed) {
            drawIconBtn(g, font, mx, my, x + 2, y + 2, 14, 14, "panel:collapse:RIGHT",
                    Messages.get("studio.anim.panel.expand"), false, GOLD,
                    (cx, cy, c) -> StudioIcons.drawChevron(g, cx, cy, 8.5f, false, c));
            drawIconBtn(g, font, mx, my, x + 2, y + 18, 14, 14, "panel:dock:RIGHT",
                    Messages.get("studio.anim.panel.detach"), false, ACCENT,
                    (cx, cy, c) -> StudioIcons.drawPanelDock(g, cx, cy, 8.5f, true, c));
            return;
        }

        g.fill(x + 1, y + 1, x + w - 1, y + 17, BAR);
        String boneTitle = Messages.get(selectedBone.langKey);
        g.fill(x + 5, y + 5, x + 9, y + 13, selectedBone.color);
        g.drawString(font, trim(font, boneTitle, Math.max(24, w - 92)), x + 12, y + 5, GOLD, false);

        int curTick = Math.round(playhead);
        boolean keyHere = DOC.boneHasKeyAt(selectedBone, curTick);
        drawBtn(g, font, mx, my, x + w - 76, y + 2, 22, 13, "", "bone:key_all",
                Messages.get("studio.anim.tip.insert_key") + " [I]", keyHere, GOLD);
        StudioIcons.drawPlusMinus(g, x + w - 70.5f, y + 8.5f, 7.0f, true, keyHere ? GOLD : TEXT);
        StudioIcons.drawKeyDiamond(g, x + w - 60.5f, y + 8.5f, 8.0f, keyHere, GOLD);
        drawBtn(g, font, mx, my, x + w - 53, y + 2, 19, 13, "", "bone:reset",
                Messages.get("studio.anim.tip.reset_bone"), false, RED);
        StudioIcons.drawRestore(g, x + w - 43.5f, y + 8.5f, 9.0f, RED);
        drawPanelHeaderControls(g, font, mx, my, x + w - 32, y + 2, PanelId.RIGHT, st);

        if (st.collapsed) return;

        if (activeFieldIdx < 0) {
            syncInspectorFromDoc(false);
        }

        int bodyTop = y + 18;
        int bodyBottom = y + h - 1;
        int bodyH = Math.max(20, bodyBottom - bodyTop);
        int extraH = (selectedBone.bendable ? 42 : 0)
                + (selectedBone == BoneId.TORSO ? 22 : 0)
                + (DOC.loopMode == LoopMode.LOOP ? 18 : 0)
                + 90; // секция Pivot + пресеты + тумблер Динам. хитбокс
        int neededH = 324 + extraH;
        inspectorMaxScroll = Math.max(0, neededH - bodyH);
        inspectorScroll = Math.max(0, Math.min(inspectorScroll, inspectorMaxScroll));

        int effMx = (my >= bodyTop && my < bodyBottom) ? mx : -10000;
        int effMy = (my >= bodyTop && my < bodyBottom) ? my : -10000;

        g.enableScissor(x + 1, bodyTop, x + w - 1, bodyBottom);
        int cy = bodyTop + 3 - inspectorScroll;
        int innerW = w - 13;

        if (selectedBone == BoneId.TORSO) {
            String pLbl = DOC.torsoParenting
                    ? tr("   Вести голову/руки: ВКЛ", "   Parent Head/Arms: ON")
                    : tr("   Вести голову/руки: ВЫКЛ", "   Parent Head/Arms: OFF");
            drawClippedBtn(g, font, effMx, effMy, x + 5, cy, innerW, 16, pLbl, "torso:parenting",
                    tr("При включении голова и руки поворачиваются и сдвигаются вместе с торсом",
                            "When enabled, head and arms rotate & move together with the torso"),
                    DOC.torsoParenting, GREEN, bodyTop, bodyBottom);
            if (cy + 14 > bodyTop && cy < bodyBottom) {
                StudioIcons.drawLink(g, x + 13f, cy + 8f, 9.5f, DOC.torsoParenting, DOC.torsoParenting ? GREEN : MUTED);
            }
            cy += 20;
        }

        g.drawString(font, Messages.get("studio.anim.sec.rot"), x + 5, cy, MUTED, false);
        cy += 10;
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 0, Channel.ROT_X, "X", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 1, Channel.ROT_Y, "Y", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 2, Channel.ROT_Z, "Z", bodyTop, bodyBottom);
        cy += 2;

        g.drawString(font, Messages.get("studio.anim.sec.pos"), x + 5, cy, MUTED, false);
        cy += 10;
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 3, Channel.POS_X, "X", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 4, Channel.POS_Y, "Y", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 5, Channel.POS_Z, "Z", bodyTop, bodyBottom);
        cy += 2;

        g.drawString(font, Messages.get("studio.anim.sec.scale"), x + 5, cy, GREEN, false);
        cy += 10;
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 8, Channel.SCALE_X, "X", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 9, Channel.SCALE_Y, "Y", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 10, Channel.SCALE_Z, "Z", bodyTop, bodyBottom);
        cy += 2;

        if (selectedBone.bendable) {
            boolean bendy = ModList.get().isLoaded("bendylib");
            g.drawString(font, tr("Изгиб Bendy (°)", "Bendy-lib (°)"), x + 5, cy, bendy ? PINK : MUTED, false);
            cy += 10;
            cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 6, Channel.BEND_DIR, "D", bodyTop, bodyBottom);
            cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 7, Channel.BEND_ANG, "B", bodyTop, bodyBottom);
            cy += 2;
        }

        // Секция «Центр вращения (Pivot)» + быстрые пресеты
        g.drawString(font, tr("Центр вращения (Pivot)", "Rotation Pivot [P]"), x + 5, cy, 0xFFF59E0B, false);
        cy += 10;
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 11, Channel.PIVOT_X, "X", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 12, Channel.PIVOT_Y, "Y", bodyTop, bodyBottom);
        cy = renderChannelRow(g, font, effMx, effMy, x + 5, cy, innerW, 13, Channel.PIVOT_Z, "Z", bodyTop, bodyBottom);
        cy += 1;
        int pw3 = Math.max(24, (innerW - 4) / 3);
        if (selectedBone == BoneId.BODY) {
            drawClippedBtn(g, font, effMx, effMy, x + 5, cy, pw3, 12, tr("Стопы", "Feet"), "pivot:preset:feet",
                    tr("Центр вращения у ног (Y = -11.2)", "Pivot at feet (Y = -11.2)"), false, 0xFFF59E0B, bodyTop, bodyBottom);
            drawClippedBtn(g, font, effMx, effMy, x + 5 + pw3 + 2, cy, pw3, 12, tr("Пояс", "Waist"), "pivot:preset:zero",
                    tr("Сброс центра вращения (0, 0, 0)", "Reset pivot (0, 0, 0)"), false, MUTED, bodyTop, bodyBottom);
            drawClippedBtn(g, font, effMx, effMy, x + 5 + (pw3 + 2) * 2, cy, innerW - (pw3 + 2) * 2, 12, tr("Грудь", "Chest"), "pivot:preset:chest",
                    tr("Центр вращения в груди (Y = +7)", "Pivot at chest (Y = +7)"), false, 0xFFF59E0B, bodyTop, bodyBottom);
        } else {
            drawClippedBtn(g, font, effMx, effMy, x + 5, cy, pw3, 12, tr("Сустав", "Joint"), "pivot:preset:zero",
                    tr("Стандартный сустав (0, 0, 0)", "Default joint (0, 0, 0)"), false, MUTED, bodyTop, bodyBottom);
            drawClippedBtn(g, font, effMx, effMy, x + 5 + pw3 + 2, cy, pw3, 12, tr("Центр", "Mid"), "pivot:preset:mid",
                    tr("Середина кости", "Bone center"), false, 0xFFF59E0B, bodyTop, bodyBottom);
            drawClippedBtn(g, font, effMx, effMy, x + 5 + (pw3 + 2) * 2, cy, innerW - (pw3 + 2) * 2, 12, tr("Край", "End"), "pivot:preset:end",
                    tr("Дальний край кости", "Far end of bone"), false, 0xFFF59E0B, bodyTop, bodyBottom);
        }
        cy += 15;

        g.fill(x + 5, cy, x + 5 + innerW, cy + 1, EDGE);
        cy += 4;

        EaseCurve shownEase = currentInspectedEase();
        String easeWord = tr("Сглаж.", "Easing");
        String easeHdr = !selectedKeys.isEmpty()
                ? (easeWord + " [" + selectedKeys.size() + "◆]:")
                : (DOC.boneHasKeyAt(selectedBone, curTick) ? (easeWord + " (T:" + curTick + "):") : (easeWord + ":"));
        int graphW = 46;
        int graphH = 30;
        int graphX = x + 5 + innerW - graphW;
        int graphY = cy;
        g.drawString(font, trim(font, easeHdr, Math.max(30, graphX - (x + 5) - 2)), x + 5, cy + 2, GOLD, false);

        int selW = Math.max(54, graphX - (x + 5) - 4);
        easeBtnX = x + 5;
        easeBtnY = cy + 13;
        easeBtnW = selW;
        drawClippedBtn(g, font, effMx, effMy, easeBtnX, easeBtnY, easeBtnW, 16, shownEase.name() + " ▾", "ease:open",
                Messages.get("studio.anim.tip.ease"), easeDropdown, ACCENT, bodyTop, bodyBottom);

        renderEaseCurveGraph(g, graphX, graphY, graphW, graphH, shownEase);
        cy += graphH + 4;

        g.fill(x + 5, cy, x + 5 + innerW, cy + 1, EDGE);
        cy += 4;

        // Свойство анимации: Селект-меню режима проигрывания (Один раз / Остановка на посл. кадре / Цикличная)
        g.drawString(font, Messages.get("studio.anim.mode.label"), x + 5, cy + 1, MUTED, false);
        cy += 11;
        modeBtnX = x + 5;
        modeBtnY = cy;
        modeBtnW = innerW;
        String modeLabel = Messages.get(DOC.loopMode.langKey) + " ▾";
        int modeCol = DOC.loopMode == LoopMode.LOOP ? GREEN : (DOC.loopMode == LoopMode.HOLD_LAST ? GOLD : ACCENT);
        drawClippedBtn(g, font, effMx, effMy, modeBtnX, modeBtnY, modeBtnW, 15,
                modeLabel, "mode:open", Messages.get("studio.anim.tip.mode"), modeDropdown, modeCol, bodyTop, bodyBottom);
        cy += 18;

        int halfW = (innerW - 4) / 2;
        g.drawString(font, tr("Кон:", "End:"), x + 5, cy + 3, MUTED, false);
        int efX = x + 28;
        int efW = Math.max(24, halfW - 23);
        endTickField.render(g, font, efX, cy, efW, 13, activeFieldIdx == FLD_END, "40", 0xFF0C1119,
                activeFieldIdx == FLD_END ? GOLD : EDGE, TEXT, MUTED);
        if (cy + 13 > bodyTop && cy < bodyBottom) {
            fieldBoxes.add(new FieldBox(FLD_END, efX, cy, efW, 13, endTickField, null, currentLayerTag));
        }

        int fx = x + 7 + halfW;
        if (DOC.loopMode == LoopMode.LOOP) {
            g.drawString(font, tr("Воз:", "Ret:"), fx, cy + 3, MUTED, false);
            int rfX = fx + 23;
            int rfW = Math.max(22, x + 5 + innerW - rfX);
            returnTickField.render(g, font, rfX, cy, rfW, 13, activeFieldIdx == FLD_RET, "0", 0xFF0C1119,
                    activeFieldIdx == FLD_RET ? GOLD : EDGE, TEXT, MUTED);
            if (cy + 13 > bodyTop && cy < bodyBottom) {
                fieldBoxes.add(new FieldBox(FLD_RET, rfX, cy, rfW, 13, returnTickField, null, currentLayerTag));
            }
        } else if (DOC.loopMode == LoopMode.ONCE) {
            g.drawString(font, tr("Плав:", "Fade:"), fx, cy + 3, MUTED, false);
            int ffX = fx + 27;
            int ffW = Math.max(20, x + 5 + innerW - ffX);
            fadeField.render(g, font, ffX, cy, ffW, 13, activeFieldIdx == FLD_FADE, "2", 0xFF0C1119,
                    activeFieldIdx == FLD_FADE ? GOLD : EDGE, TEXT, MUTED);
            if (cy + 13 > bodyTop && cy < bodyBottom) {
                fieldBoxes.add(new FieldBox(FLD_FADE, ffX, cy, ffW, 13, fadeField, null, currentLayerTag));
            }
        } else {
            g.drawString(font, "⇥ T:" + DOC.endTick, fx + 2, cy + 3, GOLD, false);
        }
        cy += 17;

        if (DOC.loopMode == LoopMode.LOOP) {
            String lbLbl = tr("Плавн. цикла:", "Loop smooth:");
            g.drawString(font, lbLbl, x + 5, cy + 3, GREEN, false);
            int lbfX = x + 5 + font.width(lbLbl) + 4;
            int lbfW = Math.max(24, Math.min(44, x + 5 + innerW - lbfX - 10));
            loopBlendField.render(g, font, lbfX, cy, lbfW, 13, activeFieldIdx == FLD_LOOP_BLEND, "0", 0xFF0C1119,
                    activeFieldIdx == FLD_LOOP_BLEND ? GOLD : (DOC.loopBlendTicks > 0 ? GREEN : EDGE), TEXT, MUTED);
            if (cy + 13 > bodyTop && cy < bodyBottom) {
                fieldBoxes.add(new FieldBox(FLD_LOOP_BLEND, lbfX, cy, lbfW, 13, loopBlendField, null, currentLayerTag));
                if (hover(effMx, effMy, x + 5, cy, innerW, 13)) {
                    hoverTip = tr("Плавность перехода цикла (тиков): сглаживает скачок при повторе анимации",
                            "Loop transition smoothing (ticks): smoothly blends restart after first play");
                    hoverTipX = mx + 8;
                    hoverTipY = my - 4;
                }
            }
            g.drawString(font, "t", lbfX + lbfW + 3, cy + 3, MUTED, false);
            cy += 17;
        }

        // Тумблер динамического хитбокса игрока во время анимации (AABB + смещение + поворот + высота глаз)
        String hbLbl = DOC.dynamicHitbox
                ? tr("   Динам. хитбокс: ВКЛ", "   Dynamic Hitbox: ON")
                : tr("   Динам. хитбокс: ВЫКЛ", "   Dynamic Hitbox: OFF");
        drawClippedBtn(g, font, effMx, effMy, x + 5, cy, innerW, 16, hbLbl, "anim:dyn_hitbox",
                tr("Менять хитбокс (размер, позицию, поворот и высоту глаз) игрока в реальном времени по позе анимации. Автосброс при стопе или переходе!",
                        "Dynamically adjust player hitbox (size, offset, rotation & eye height) during animation. Auto-resets on stop or transition!"),
                DOC.dynamicHitbox, GREEN, bodyTop, bodyBottom);
        if (cy + 14 > bodyTop && cy < bodyBottom) {
            StudioIcons.drawCube(g, x + 13f, cy + 8f, 9.5f, DOC.dynamicHitbox ? GREEN : MUTED);
        }
        cy += 20;

        // Автопереход на другую анимацию (например intro -> idle)
        g.fill(x + 5, cy, x + 5 + innerW, cy + 1, EDGE);
        cy += 4;
        g.drawString(font, Messages.get("studio.anim.next.label"), x + 5, cy + 1, DOC.hasNextAnimation() ? GREEN : MUTED, false);
        cy += 11;
        nextBtnX = x + 5;
        nextBtnY = cy;
        nextBtnW = innerW;
        String nextDisp = DOC.hasNextAnimation() ? DOC.nextAnimation : Messages.get("studio.anim.next.none");
        drawClippedBtn(g, font, effMx, effMy, nextBtnX, nextBtnY, nextBtnW, 15,
                nextDisp + " ▾", "next:open", Messages.get("studio.anim.tip.next"),
                nextAnimDropdown || DOC.hasNextAnimation(), DOC.hasNextAnimation() ? GREEN : ACCENT, bodyTop, bodyBottom);
        cy += 18;

        g.drawString(font, tr("Смеш.:", "Blend:"), x + 5, cy + 3, MUTED, false);
        int tfX = x + 38;
        int tfW = Math.max(26, Math.min(48, innerW - 72));
        transitionTicksField.render(g, font, tfX, cy, tfW, 13, activeFieldIdx == FLD_TRANS, "6", 0xFF0C1119,
                activeFieldIdx == FLD_TRANS ? GOLD : EDGE, TEXT, MUTED);
        if (cy + 13 > bodyTop && cy < bodyBottom) {
            fieldBoxes.add(new FieldBox(FLD_TRANS, tfX, cy, tfW, 13, transitionTicksField, null, currentLayerTag));
        }
        g.drawString(font, "t", tfX + tfW + 4, cy + 3, MUTED, false);

        g.disableScissor();
        inspectorSb.draw(g, x + w - 5, bodyTop, 4, bodyH, inspectorScroll, inspectorMaxScroll, bodyH, mx, my);
    }

    private static int renderChannelRow(GuiGraphics g, Font font, int mx, int my,
                                        int x, int y, int w, int fieldIdx, Channel ch, String tag,
                                        int clipTop, int clipBottom) {
        int curTick = Math.round(playhead);
        boolean hasKeyHere = DOC.track(selectedBone, ch).containsKey(curTick);
        boolean visible = (y + 12 > clipTop && y < clipBottom);

        boolean tagHot = visible && hover(mx, my, x, y, 12, 12);
        g.fill(x, y, x + 12, y + 12, tagHot ? ROW_HOT : 0xFF101621);
        border(g, x, y, 12, 12, ch.axisColor);
        g.drawString(font, tag, x + 3, y + 2, ch.axisColor, false);
        if (visible) {
            btns.add(new BtnHit(x, y, 12, 12, "scrub:" + ch.name(), Messages.get("studio.anim.tip.scrub"), currentLayerTag));
        }

        int minusX = x + 14;
        drawClippedBtn(g, font, mx, my, minusX, y, 11, 12, "", "step:-:" + ch.name(), null, false, MUTED, clipTop, clipBottom);
        if (visible) StudioIcons.drawPlusMinus(g, minusX + 5.5f, y + 6f, 6.5f, false, MUTED);

        int keyBtnX = x + w - 12;
        drawClippedBtn(g, font, mx, my, keyBtnX, y, 12, 12, "", "kftog:" + ch.name(),
                Messages.get("studio.anim.tip.kftog"), hasKeyHere, hasKeyHere ? GOLD : MUTED, clipTop, clipBottom);
        if (visible) StudioIcons.drawKeyDiamond(g, keyBtnX + 6f, y + 6f, 7.5f, hasKeyHere, hasKeyHere ? GOLD : MUTED);

        int plusX = keyBtnX - 12;
        drawClippedBtn(g, font, mx, my, plusX, y, 11, 12, "", "step:+:" + ch.name(), null, false, MUTED, clipTop, clipBottom);
        if (visible) StudioIcons.drawPlusMinus(g, plusX + 5.5f, y + 6f, 6.5f, true, MUTED);

        int fldX = minusX + 12;
        int fldW = Math.max(24, plusX - fldX - 1);
        StudioTextField tf = channelFields[fieldIdx];
        tf.render(g, font, fldX, y, fldW, 12, activeFieldIdx == fieldIdx, "0", 0xFF0C1119,
                activeFieldIdx == fieldIdx ? GOLD : (hasKeyHere ? 0xFF5A4A24 : EDGE), TEXT, MUTED);
        if (visible) {
            fieldBoxes.add(new FieldBox(fieldIdx, fldX, y, fldW, 12, tf, ch, currentLayerTag));
        }

        return y + 13;
    }

    private static void renderEaseCurveGraph(GuiGraphics g, int x, int y, int w, int h, EaseCurve curve) {
        g.fill(x, y, x + w, y + h, 0xFF0B1018);
        border(g, x, y, w, h, ACCENT);
        int padX = 4, padY = 5;
        int gw = w - padX * 2;
        int gh = h - padY * 2;
        g.fill(x + padX, y + padY, x + padX + gw, y + padY + 1, 0x44425474);
        g.fill(x + padX, y + padY + gh, x + padX + gw, y + padY + gh + 1, 0x44425474);

        float prevX = x + padX;
        float prevY = y + padY + gh;
        int steps = 18;
        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            float v = curve.eval(t);
            float sx = x + padX + t * gw;
            float sy = Math.max(y + 2, Math.min(y + h - 2, y + padY + gh - v * gh));
            drawSmoothLine(g, prevX, prevY, sx, sy, 1.5f, ACCENT);
            prevX = sx;
            prevY = sy;
        }
        g.flush();
        float animT = (System.nanoTime() / 1_000_000L % 1400L) / 1400f;
        float dotX = x + padX + animT * gw;
        float dotY = Math.max(y + 2, Math.min(y + h - 2, y + padY + gh - curve.eval(animT) * gh));
        g.fill(Math.round(dotX) - 2, Math.round(dotY) - 2, Math.round(dotX) + 2, Math.round(dotY) + 2, GOLD);
    }

    // -------------------------------------------------------------------------
    //  5. НИЖНЯЯ ПАНЕЛЬ: ТАЙМЛАЙН КЛЮЧЕВЫХ КАДРОВ (дерево костей + каналы, Auto-Hold, копир. в кость)
    // -------------------------------------------------------------------------

    private static List<TimelineRow> buildTimelineRows() {
        List<TimelineRow> rows = new ArrayList<>();
        for (BoneId b : BoneId.values()) {
            rows.add(new TimelineRow(b, null));
            if (expandedTimelineBones.contains(b)) {
                for (Channel ch : visibleChannelsFor(b)) {
                    rows.add(new TimelineRow(b, ch));
                }
            }
        }
        return rows;
    }

    private static void renderTimeline(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my, boolean floating) {
        AnimPanelState st = PanelId.TIMELINE.state();
        if (floating) {
            g.fill(x + 2, y + 2, x + w + 3, y + h + 3, 0x66000000);
        }
        g.fill(x, y, x + w, y + h, floating ? SURFACE_FLOAT : SURFACE);
        border(g, x, y, w, h, floating ? EDGE_HOT : EDGE);

        int barH = st.collapsed ? 16 : 20;
        g.fill(x + 1, y + 1, x + w - 1, y + barH, BAR);
        if (!st.collapsed) {
            g.fill(x + 1, y + barH, x + w - 1, y + barH + 1, EDGE);
        }

        int bx = x + 5;
        int by = y + (st.collapsed ? 2 : 3);
        int bh = st.collapsed ? 13 : 14;
        bx = drawIconBtn(g, font, mx, my, bx, by, 15, bh, "tl:start", "[Home]", false, TEXT,
                (cx, cy, c) -> StudioIcons.drawSkip(g, cx, cy, 8.5f, false, c)) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 14, bh, "tl:prev", "[←]", false, TEXT,
                (cx, cy, c) -> StudioIcons.drawStep(g, cx, cy, 8.5f, false, c)) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 19, bh, "tl:play", "[Space]", playing, GREEN,
                (cx, cy, c) -> {
                    if (playing) StudioIcons.drawPause(g, cx, cy, 8.5f, c);
                    else StudioIcons.drawPlay(g, cx, cy, 8.5f, c);
                }) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 15, bh, "tl:stop", tr("Стоп", "Stop"), false, RED,
                (cx, cy, c) -> StudioIcons.drawStop(g, cx, cy, 8.0f, c)) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 14, bh, "tl:next", "[→]", false, TEXT,
                (cx, cy, c) -> StudioIcons.drawStep(g, cx, cy, 8.5f, true, c)) + 2;
        bx = drawIconBtn(g, font, mx, my, bx, by, 15, bh, "tl:end", "[End]", false, TEXT,
                (cx, cy, c) -> StudioIcons.drawSkip(g, cx, cy, 8.5f, true, c)) + 5;

        String timeStr = "T:" + formatOneDec(playhead) + "/" + DOC.endTick;
        if (bx + font.width(timeStr) < x + w - 42) {
            g.drawString(font, timeStr, bx, y + (st.collapsed ? 5 : 6), GOLD, false);
            bx += font.width(timeStr) + 5;
        }

        // Кнопки сворачивания и отсоединения таймлайна справа
        int rx = x + w - 33;
        drawPanelHeaderControls(g, font, mx, my, rx, y + (st.collapsed ? 2 : 3), PanelId.TIMELINE, st);

        if (st.collapsed) {
            tlTrackW = 0;
            tlTrackH = 0;
            return;
        }

        rx -= 17;
        if (rx > bx) {
            drawIconBtn(g, font, mx, my, rx, by, 15, bh, "tl:zoom_in", tr("Зум +", "Zoom +"), false, TEXT,
                    (cx, cy, c) -> StudioIcons.drawPlusMinus(g, cx, cy, 8.0f, true, c));
        }
        rx -= 17;
        if (rx > bx) {
            drawIconBtn(g, font, mx, my, rx, by, 15, bh, "tl:zoom_out", tr("Зум -", "Zoom -"), false, TEXT,
                    (cx, cy, c) -> StudioIcons.drawPlusMinus(g, cx, cy, 8.0f, false, c));
        }
        if (!selectedKeys.isEmpty() && rx - 34 > bx) {
            String delLbl = "   " + selectedKeys.size();
            int dw = font.width(delLbl) + 8;
            rx -= (dw + 3);
            drawBtn(g, font, mx, my, rx, by, dw, bh, delLbl, "tl:del_sel", "[Delete]", false, RED);
            StudioIcons.drawTrash(g, rx + 7.5f, by + bh * 0.5f, 8.5f, RED);
        }

        int barLim = rx - 4;
        String spdLbl = formatSpeed(playbackSpeed);
        int spdW = font.width(spdLbl) + 8;
        if (bx + spdW <= barLim) {
            bx = drawBtn(g, font, mx, my, bx, by, spdW, bh, spdLbl, "tl:speed",
                    Messages.get("studio.anim.tip.speed"), false, ACCENT) + 3;
        }
        // Тумблер «Авто-кадры» (Auto-Hold, по умолчанию включён)
        String holdLbl = tr("   Авто-кадры", "   Auto-Hold");
        int holdW = font.width(holdLbl) + 9;
        if (bx + holdW <= barLim) {
            drawBtn(g, font, mx, my, bx, by, holdW, bh, holdLbl, "tl:autohold",
                    tr("Автоматически фиксировать пустые удерживающие кадры у конечностей: " + (autoHoldKeys ? "ВКЛ" : "ВЫКЛ"),
                            "Automatically stamp hold keyframes on limbs: " + (autoHoldKeys ? "ON" : "OFF")),
                    autoHoldKeys, GREEN);
            StudioIcons.drawAutoHold(g, bx + 8.5f, by + bh * 0.5f, 9.0f, autoHoldKeys, autoHoldKeys ? GREEN : MUTED);
            bx += holdW + 3;
        }
        // Кнопка «Копировать кадр(ы) в другую кость ▾»
        String cpLbl = tr("   В кость ▾", "   To bone ▾");
        int cpW = font.width(cpLbl) + 8;
        if (bx + cpW <= barLim) {
            copyBtnX = bx;
            copyBtnY = by;
            copyBtnW = cpW;
            drawBtn(g, font, mx, my, bx, by, cpW, bh, cpLbl, "tl:copy_bone",
                    tr("Скопировать выделенные кадры или позу текущей кости в другую конечность (Ctrl+V / Ctrl+Shift+V)",
                            "Copy selected keyframes or current bone pose to another limb (Ctrl+V / Ctrl+Shift+V)"),
                    copyToBoneDropdown, GOLD);
            StudioIcons.drawCopyToBone(g, bx + 8f, by + bh * 0.5f, 9.0f, copyToBoneDropdown ? GOLD : ACCENT);
            bx += cpW + 3;
        }
        // Кнопка раскрыть/свернуть каналы всех костей
        if (bx + 16 <= barLim) {
            boolean anyExp = !expandedTimelineBones.isEmpty();
            bx = drawIconBtn(g, font, mx, my, bx, by, 16, bh, "tl:expand_all",
                    anyExp ? tr("Свернуть все кости", "Collapse all bones") : tr("Раскрыть все кости (Rot/Pos/Scale/Bend/Pivot)", "Expand all bones"),
                    anyExp, GOLD,
                    (cx, cy, c) -> StudioIcons.drawChevron(g, cx, cy, 8.5f, anyExp, c)) + 2;
        }

        int labelColW = Math.min(126, Math.max(84, w / 4));
        tlRulerY = y + barH + 1;
        int rulerH = 14;
        tlTrackX = x + labelColW;
        tlTrackW = Math.max(30, w - labelColW - 7);
        tlTrackY = tlRulerY + rulerH;
        tlTrackH = Math.max(16, y + h - tlTrackY - 1);

        g.fill(x + 1, tlRulerY, tlTrackX, tlRulerY + rulerH, 0xFF121824);
        g.drawString(font, tr("Кости / Каналы", "Bones / Channels"), x + 6, tlRulerY + 3, MUTED, false);
        g.fill(tlTrackX - 1, tlRulerY, tlTrackX, y + h - 1, EDGE);

        g.fill(tlTrackX, tlRulerY, x + w - 1, tlRulerY + rulerH, 0xFF101520);
        g.fill(x + 1, tlTrackY - 1, x + w - 1, tlTrackY, EDGE);

        int maxVisTick = Math.max(DOC.stopTick + 10, (int) ((timelineScrollX + tlTrackW) / pxPerTick) + 5);
        int tickStep = pxPerTick >= 10f ? 5 : (pxPerTick >= 5f ? 10 : 20);

        g.enableScissor(tlTrackX, tlRulerY, x + w - 6, y + h - 1);
        for (int t = 0; t <= maxVisTick; t++) {
            int tx = tickToX(t);
            if (tx < tlTrackX - 10 || tx > x + w + 10) continue;
            if (t % tickStep == 0) {
                g.fill(tx, tlRulerY + 8, tx + 1, tlRulerY + rulerH, EDGE_HOT);
                g.fill(tx, tlTrackY, tx + 1, y + h - 1, 0x222B364A);
                g.drawString(font, Integer.toString(t), tx + 2, tlRulerY + 2, t == DOC.endTick ? GOLD : MUTED, false);
            } else if (pxPerTick >= 6f) {
                g.fill(tx, tlRulerY + 11, tx + 1, tlRulerY + rulerH, 0x552B364A);
            }
        }

        if (DOC.looped) {
            int rtx = tickToX(DOC.returnTick);
            g.fill(rtx, tlRulerY, rtx + 1, y + h - 1, 0x884CC38A);
        }
        int etx = tickToX(DOC.endTick);
        boolean endMarkerHot = dragKind == DragKind.DRAG_END_TICK
                || (Math.abs(mx - etx) <= 5 && my >= tlRulerY && my <= tlRulerY + rulerH);
        int endCol = endMarkerHot ? 0xFFFFE082 : 0xDDF0B85B;
        g.fill(etx, tlRulerY, etx + (endMarkerHot ? 2 : 1), y + h - 1, endCol);
        if (etx >= tlTrackX - 4 && etx <= x + w + 4) {
            g.fill(etx - 4, tlRulerY, etx + 5, tlRulerY + 5, endCol);
            g.fill(etx - 2, tlRulerY + 5, etx + 3, tlRulerY + 7, endCol);
            g.fill(etx - 1, tlRulerY + 7, etx + 2, tlRulerY + 9, endCol);
            if (endMarkerHot) {
                hoverTip = tr("Конец анимации (End: " + DOC.endTick + ") — тяните мышкой",
                        "Animation end (End: " + DOC.endTick + ") — drag with mouse");
                hoverTipX = mx + 8;
                hoverTipY = my - 4;
            }
        }
        g.disableScissor();

        int rowH = 13;
        lastTimelineRows.clear();
        lastTimelineRows.addAll(buildTimelineRows());
        int rowCount = lastTimelineRows.size();
        timelineMaxScrollY = Math.max(0, rowCount * rowH - tlTrackH);
        timelineScrollY = Math.max(0, Math.min(timelineScrollY, timelineMaxScrollY));

        int trackRight = x + w - 6;
        g.enableScissor(x + 1, tlTrackY, trackRight, y + h - 1);
        for (int i = 0; i < rowCount; i++) {
            int ry = tlTrackY + i * rowH - timelineScrollY;
            if (ry + rowH < tlTrackY || ry > y + h) continue;

            TimelineRow row = lastTimelineRows.get(i);
            boolean even = (i % 2 == 0);
            if (row.isBoneHeader()) {
                BoneId b = row.bone();
                boolean rowSel = b == selectedBone;
                boolean expanded = expandedTimelineBones.contains(b);
                g.fill(x + 1, ry, tlTrackX - 1, ry + rowH, rowSel ? 0xFF213047 : (even ? 0xFF151D2B : 0xFF121824));
                g.fill(tlTrackX, ry, trackRight, ry + rowH, rowSel ? 0xFF192538 : (even ? 0xFF0E131D : 0xFF0B1018));
                g.fill(x + 2, ry + 2, x + 4, ry + rowH - 2, b.color);

                boolean chevHot = hover(mx, my, x + 5, ry, 12, rowH);
                StudioIcons.drawChevron(g, x + 10.5f, ry + rowH * 0.5f, 7.5f, expanded,
                        chevHot ? GOLD : (expanded ? ACCENT : MUTED));
                g.drawString(font, trim(font, Messages.get(b.langKey), labelColW - 22),
                        x + 17, ry + 3, rowSel ? GOLD : TEXT, false);
                if (ry >= tlTrackY - 3 && ry + 10 <= y + h) {
                    btns.add(new BtnHit(x + 4, ry, 13, rowH, "tl:toggle_bone:" + b.name(),
                            expanded ? tr("Свернуть каналы", "Collapse channels")
                                    : tr("Раскрыть Rot/Pos/Scale/Bend/Pivot", "Expand Rot/Pos/Scale/Bend/Pivot"),
                            currentLayerTag));
                    btns.add(new BtnHit(x + 17, ry, labelColW - 18, rowH, "bone:" + b.name(), null, currentLayerTag));
                }
                renderBoneSummaryDiamonds(g, b, ry + rowH / 2, trackRight);
            } else {
                BoneId b = row.bone();
                Channel ch = row.channel();
                boolean hasAny = DOC.hasKeys(b, ch);
                g.fill(x + 1, ry, tlTrackX - 1, ry + rowH, even ? 0xFF101622 : 0xFF0D131E);
                g.fill(tlTrackX, ry, trackRight, ry + rowH, even ? 0xFF0C111A : 0xFF090E16);
                g.fill(x + 10, ry, x + 11, ry + rowH, 0x443B4B66);
                g.fill(x + 14, ry + 3, x + 17, ry + rowH - 3, ch.axisColor);
                g.drawString(font, trim(font, ch.shortLabel, labelColW - 24),
                        x + 20, ry + 3, hasAny ? TEXT : MUTED, false);
                if (ry >= tlTrackY - 3 && ry + 10 <= y + h) {
                    btns.add(new BtnHit(x + 1, ry, labelColW - 2, rowH, "bone:" + b.name(), null, currentLayerTag));
                }
                renderChannelDiamonds(g, b, ch, ry + rowH / 2, trackRight);
            }
        }

        if (dragKind == DragKind.MARQUEE_SELECT) {
            int bx0 = Math.min(dragStartX, dragCurX);
            int by0 = Math.min(dragStartY, dragCurY);
            int bw = Math.abs(dragCurX - dragStartX);
            int bh2 = Math.abs(dragCurY - dragStartY);
            g.fill(bx0, by0, bx0 + bw, by0 + bh2, 0x3858A6FF);
            border(g, bx0, by0, Math.max(1, bw), Math.max(1, bh2), ACCENT);
        }
        g.disableScissor();

        timelineSb.draw(g, x + w - 5, tlTrackY, 4, tlTrackH, timelineScrollY, timelineMaxScrollY, tlTrackH, mx, my);

        int phX = Math.round(tlTrackX + playhead * pxPerTick - timelineScrollX);
        if (phX >= tlTrackX && phX < trackRight) {
            g.fill(phX - 3, tlRulerY, phX + 4, tlRulerY + 5, RED);
            g.fill(phX, tlRulerY, phX + 1, y + h - 1, RED);
        }
    }

    private static void renderChannelDiamonds(GuiGraphics g, BoneId bone, Channel ch, int centerY, int rightEdge) {
        int deltaTick = dragKind == DragKind.MOVE_KEYS ? xToTick(dragCurX) - dragKeyOriginTick : 0;
        KeyPoint prevKp = null;
        for (KeyPoint kp : DOC.track(bone, ch).values()) {
            // Визуальная полоска удержания (Hold Span) между одинаковыми соседними кадрами
            if (prevKp != null && Math.abs(prevKp.value() - kp.value()) < 0.005f) {
                int x0 = Math.max(tlTrackX, tickToX(prevKp.tick()));
                int x1 = Math.min(rightEdge, tickToX(kp.tick()));
                if (x1 > x0 + 2) {
                    int holdCol = (0x44000000) | (ch.axisColor & 0x00FFFFFF);
                    g.fill(x0, centerY - 1, x1, centerY + 2, holdCol);
                }
            }
            prevKp = kp;

            KeyRef ref = new KeyRef(bone, ch, kp.tick());
            boolean sel = selectedKeys.contains(ref);
            int drawTick = sel ? Math.max(0, kp.tick() + deltaTick) : kp.tick();
            int dx = tickToX(drawTick);
            if (dx < tlTrackX - 2 || dx > rightEdge) continue;
            drawDiamond(g, dx, centerY, sel ? GOLD : ch.axisColor, sel);
            diamondHits.add(new DiamondHit(ref, dx, centerY, false));
        }
    }

    private static void renderBoneSummaryDiamonds(GuiGraphics g, BoneId bone, int centerY, int rightEdge) {
        int deltaTick = dragKind == DragKind.MOVE_KEYS ? xToTick(dragCurX) - dragKeyOriginTick : 0;
        Set<Integer> ticks = new LinkedHashSet<>();
        for (Channel ch : Channel.values()) {
            ticks.addAll(DOC.track(bone, ch).keySet());
        }
        for (int t : ticks) {
            boolean anySel = false;
            KeyRef firstRef = null;
            for (Channel ch : Channel.values()) {
                if (DOC.track(bone, ch).containsKey(t)) {
                    KeyRef r = new KeyRef(bone, ch, t);
                    if (firstRef == null) firstRef = r;
                    if (selectedKeys.contains(r)) anySel = true;
                }
            }
            int drawTick = anySel ? Math.max(0, t + deltaTick) : t;
            int dx = tickToX(drawTick);
            if (dx < tlTrackX - 2 || dx > rightEdge) continue;
            drawDiamond(g, dx, centerY, anySel ? GOLD : bone.color, anySel);
            if (firstRef != null) {
                diamondHits.add(new DiamondHit(firstRef, dx, centerY, true));
            }
        }
    }

    private static void drawDiamond(GuiGraphics g, int cx, int cy, int col, boolean sel) {
        if (sel) {
            g.fill(cx - 4, cy - 1, cx + 5, cy + 2, 0xFFFFFFFF);
            g.fill(cx - 1, cy - 4, cx + 2, cy + 5, 0xFFFFFFFF);
        }
        g.fill(cx - 3, cy - 1, cx + 4, cy + 2, col);
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, col);
        g.fill(cx - 1, cy - 3, cx + 2, cy + 4, col);
    }

    // -------------------------------------------------------------------------
    //  6. МОДАЛЬНЫЕ ОКНА
    // -------------------------------------------------------------------------

    private static void renderOpenModal(GuiGraphics g, Font font, int mx, int my) {
        int mw = Math.min(310, rootW - 24);
        int mh = Math.min(210, rootH - 24);
        int mx0 = rootX + (rootW - mw) / 2;
        int my0 = rootY + (rootH - mh) / 2;

        g.pose().pushPose();
        g.pose().translate(0, 0, 410);
        g.fill(rootX, rootY, rootX + rootW, rootY + rootH, 0x88000000);
        g.fill(mx0, my0, mx0 + mw, my0 + mh, 0xF8131A26);
        border(g, mx0, my0, mw, mh, GOLD);
        g.fill(mx0 + 1, my0 + 1, mx0 + mw - 1, my0 + 19, BAR);
        g.drawString(font, Messages.get("studio.anim.open_title"), mx0 + 8, my0 + 6, GOLD, false);
        drawBtn(g, font, mx, my, mx0 + mw - 42, my0 + 3, 20, 14, "", "modal:refresh", null, false, ACCENT);
        StudioIcons.drawReload(g, mx0 + mw - 32.0f, my0 + 10.0f, 9.5f, ACCENT);
        drawBtn(g, font, mx, my, mx0 + mw - 19, my0 + 3, 16, 14, "", "modal:close", null, false, RED);
        StudioIcons.drawCloseX(g, mx0 + mw - 11.0f, my0 + 10.0f, 8.5f, RED);

        int listY = my0 + 22;
        int listH = mh - 26;
        if (serverAnimFiles.isEmpty()) {
            g.drawCenteredString(font, Messages.get("studio.anim.open_empty"), mx0 + mw / 2, listY + listH / 2 - 4, MUTED);
        } else {
            int maxSc = Math.max(0, serverAnimFiles.size() * 16 - listH);
            openModalScroll = Math.max(0, Math.min(openModalScroll, maxSc));
            g.enableScissor(mx0 + 2, listY, mx0 + mw - 2, listY + listH);
            int ry = listY - openModalScroll;
            for (StudioExplorerPacket.Entry e : serverAnimFiles) {
                if (ry + 16 >= listY && ry <= listY + listH) {
                    int visTop = Math.max(listY, ry);
                    int visBot = Math.min(listY + listH, ry + 15);
                    boolean hot = visBot > visTop && hover(mx, my, mx0 + 4, visTop, mw - 28, visBot - visTop);
                    g.fill(mx0 + 4, ry, mx0 + mw - 24, ry + 15, hot ? ROW_HOT : ROW);
                    String shortDisp = e.name().replaceFirst("^resources/assets/", "");
                    g.drawString(font, trim(font, shortDisp, mw - 36), mx0 + 8, ry + 4, hot ? GOLD : TEXT, false);
                    if (visBot > visTop) {
                        btns.add(new BtnHit(mx0 + 4, visTop, mw - 28, visBot - visTop, "openfile:" + e.name(), null, currentLayerTag));
                        drawClippedBtn(g, font, mx, my, mx0 + mw - 22, ry + 1, 16, 13, "×",
                                "delfile:" + e.name(), null, false, RED, listY, listY + listH);
                    }
                }
                ry += 16;
            }
            g.disableScissor();
            openModalSb.draw(g, mx0 + mw - 6, listY, 4, listH, openModalScroll, maxSc, listH, mx, my);
        }
        g.pose().popPose();
    }

    private static void renderNewModal(GuiGraphics g, Font font, int mx, int my) {
        int mw = 236, mh = 104;
        int mx0 = rootX + (rootW - mw) / 2;
        int my0 = rootY + (rootH - mh) / 2;

        g.pose().pushPose();
        g.pose().translate(0, 0, 410);
        g.fill(rootX, rootY, rootX + rootW, rootY + rootH, 0x88000000);
        g.fill(mx0, my0, mx0 + mw, my0 + mh, 0xF8131A26);
        border(g, mx0, my0, mw, mh, GREEN);
        g.fill(mx0 + 1, my0 + 1, mx0 + mw - 1, my0 + 19, BAR);
        g.drawString(font, Messages.get("studio.anim.new_title"), mx0 + 8, my0 + 6, GREEN, false);
        drawBtn(g, font, mx, my, mx0 + mw - 19, my0 + 3, 16, 14, "", "modal:close", null, false, RED);
        StudioIcons.drawCloseX(g, mx0 + mw - 11.0f, my0 + 10.0f, 8.5f, RED);

        g.drawString(font, tr("Простр.:", "Namespace:"), mx0 + 10, my0 + 28, MUTED, false);
        newNsField.render(g, font, mx0 + 78, my0 + 25, mw - 88, 15, activeFieldIdx == FLD_NEW_NS, "scriptcraft",
                0xFF0C1119, activeFieldIdx == FLD_NEW_NS ? GOLD : EDGE, TEXT, MUTED);
        fieldBoxes.add(new FieldBox(FLD_NEW_NS, mx0 + 78, my0 + 25, mw - 88, 15, newNsField, null, currentLayerTag));

        g.drawString(font, Messages.get("studio.anim.name") + ":", mx0 + 10, my0 + 48, MUTED, false);
        newNameField.render(g, font, mx0 + 78, my0 + 45, mw - 88, 15, activeFieldIdx == FLD_NEW_NAME, "my_emote",
                0xFF0C1119, activeFieldIdx == FLD_NEW_NAME ? GOLD : EDGE, TEXT, MUTED);
        fieldBoxes.add(new FieldBox(FLD_NEW_NAME, mx0 + 78, my0 + 45, mw - 88, 15, newNameField, null, currentLayerTag));

        String createLbl = Messages.get("studio.anim.create_btn");
        drawBtn(g, font, mx, my, mx0 + mw - 86, my0 + mh - 22, 76, 16, createLbl, "modal:create_confirm", null, true, GREEN);
        g.pose().popPose();
    }

    private static void renderRenameModal(GuiGraphics g, Font font, int mx, int my) {
        int mw = 244, mh = 106;
        int mx0 = rootX + (rootW - mw) / 2;
        int my0 = rootY + (rootH - mh) / 2;

        g.pose().pushPose();
        g.pose().translate(0, 0, 415);
        g.fill(rootX, rootY, rootX + rootW, rootY + rootH, 0x88000000);
        g.fill(mx0, my0, mx0 + mw, my0 + mh, 0xF8131A26);
        border(g, mx0, my0, mw, mh, GOLD);
        g.fill(mx0 + 1, my0 + 1, mx0 + mw - 1, my0 + 19, BAR);
        g.drawString(font, tr("Переименовать анимацию", "Rename Animation"), mx0 + 8, my0 + 6, GOLD, false);
        drawBtn(g, font, mx, my, mx0 + mw - 19, my0 + 3, 16, 14, "", "modal:close", null, false, RED);
        StudioIcons.drawCloseX(g, mx0 + mw - 11.0f, my0 + 10.0f, 8.5f, RED);

        g.drawString(font, tr("Простр.:", "Namespace:"), mx0 + 10, my0 + 28, MUTED, false);
        renameNsField.render(g, font, mx0 + 80, my0 + 25, mw - 90, 15, activeFieldIdx == FLD_RENAME_NS, "scriptcraft",
                0xFF0C1119, activeFieldIdx == FLD_RENAME_NS ? GOLD : EDGE, TEXT, MUTED);
        fieldBoxes.add(new FieldBox(FLD_RENAME_NS, mx0 + 80, my0 + 25, mw - 90, 15, renameNsField, null, currentLayerTag));

        g.drawString(font, Messages.get("studio.anim.name") + ":", mx0 + 10, my0 + 48, MUTED, false);
        renameNameField.render(g, font, mx0 + 80, my0 + 45, mw - 90, 15, activeFieldIdx == FLD_RENAME_NAME, "my_emote",
                0xFF0C1119, activeFieldIdx == FLD_RENAME_NAME ? GOLD : EDGE, TEXT, MUTED);
        fieldBoxes.add(new FieldBox(FLD_RENAME_NAME, mx0 + 80, my0 + 45, mw - 90, 15, renameNameField, null, currentLayerTag));

        String okLbl = tr("Переименовать", "Rename");
        int okW = Math.max(82, font.width(okLbl) + 14);
        drawBtn(g, font, mx, my, mx0 + mw - okW - 10, my0 + mh - 22, okW, 16, okLbl, "modal:rename_confirm", null, true, GOLD);
        g.pose().popPose();
    }

    private static void renderTestMenuDropdown(GuiGraphics g, Font font, int mx, int my) {
        String[][] opts = {
                {"test:self:0", tr("Для себя (без рук 1P)", "Self only (no 1P arms)")},
                {"test:self:1", tr("Для себя (с руками 1P)", "Self only (with 1P arms)")},
                {"test:all:0", tr("Для всех игроков (без рук)", "For all players (no 1P arms)")},
                {"test:all:1", tr("Для всех игроков (с руками)", "For all players (with 1P arms)")}
        };
        int dw = 178;
        for (String[] o : opts) {
            dw = Math.max(dw, font.width(o[1]) + 22);
        }
        int rowH = 16;
        int dh = opts.length * rowH + 10;
        int dx = Math.max(rootX + 4, Math.min(testBtnX + testBtnW - dw, rootX + rootW - dw - 4));
        int dy = Math.min(rootY + rootH - dh - 4, testBtnY + 18);

        g.pose().pushPose();
        g.pose().translate(0, 0, 425);
        g.fill(dx - 2, dy - 2, dx + dw + 2, dy + dh + 2, 0x77000000);
        g.fill(dx, dy, dx + dw, dy + dh, 0xF8111722);
        border(g, dx, dy, dw, dh, GREEN);
        for (int i = 0; i < opts.length; i++) {
            int ry = dy + 4 + i * rowH + (i >= 2 ? 3 : 0);
            if (i == 2) {
                g.fill(dx + 6, ry - 2, dx + dw - 6, ry - 1, EDGE);
            }
            boolean hot = hover(mx, my, dx + 2, ry, dw - 4, rowH);
            if (hot) {
                g.fill(dx + 2, ry, dx + dw - 2, ry + rowH, ROW_HOT);
                g.fill(dx + 2, ry + 2, dx + 4, ry + rowH - 2, i >= 2 ? GOLD : GREEN);
            }
            int col = hot ? 0xFFFFFFFF : (i >= 2 ? GOLD : TEXT);
            g.drawString(font, opts[i][1], dx + 8, ry + 4, col, false);
            btns.add(new BtnHit(dx + 2, ry, dw - 4, rowH, opts[i][0], null, currentLayerTag));
        }
        g.pose().popPose();
    }

    private static void renderEaseDropdown(GuiGraphics g, Font font, int mx, int my) {
        EaseCurve[] all = EaseCurve.values();
        int dw = Math.max(126, easeBtnW);
        int dh = Math.min(152, Math.max(78, rootH - 40));
        int dx = Math.max(rootX + 4, Math.min(easeBtnX, rootX + rootW - dw - 6));
        int dy = (easeBtnY - dh - 2 >= rootY + 24)
                ? (easeBtnY - dh - 2)
                : Math.min(rootY + rootH - dh - 4, easeBtnY + 17);

        g.pose().pushPose();
        g.pose().translate(0, 0, 420);
        g.fill(dx - 2, dy - 2, dx + dw + 2, dy + dh + 2, 0x77000000);
        g.fill(dx, dy, dx + dw, dy + dh, 0xF8111722);
        border(g, dx, dy, dw, dh, ACCENT);
        int listTop = dy + 2;
        int listBot = dy + dh - 2;
        int listH = listBot - listTop;
        int maxSc = Math.max(0, all.length * 13 - listH);
        easeModalScroll = Math.max(0, Math.min(easeModalScroll, maxSc));
        g.enableScissor(dx + 1, listTop, dx + dw - 1, listBot);
        int ry = listTop - easeModalScroll;
        EaseCurve curShownEase = currentInspectedEase();
        for (EaseCurve c : all) {
            if (ry + 13 > listTop && ry < listBot) {
                int visTop = Math.max(listTop, ry);
                int visBot = Math.min(listBot, ry + 13);
                boolean on = c == curShownEase;
                boolean hot = visBot > visTop && hover(mx, my, dx + 2, visTop, dw - 7, visBot - visTop);
                if (on || hot) g.fill(dx + 2, ry, dx + dw - 5, ry + 13, on ? 0xFF233856 : ROW_HOT);
                g.drawString(font, c.name(), dx + 6, ry + 2, on ? GOLD : TEXT, false);
                if (visBot > visTop) {
                    btns.add(new BtnHit(dx + 2, visTop, dw - 7, visBot - visTop, "setease:" + c.name(), null, currentLayerTag));
                }
            }
            ry += 13;
        }
        g.disableScissor();
        easeModalSb.draw(g, dx + dw - 6, listTop, 4, listH, easeModalScroll, maxSc, listH, mx, my);
        g.pose().popPose();
    }

    private static void renderModeDropdown(GuiGraphics g, Font font, int mx, int my) {
        LoopMode[] modes = LoopMode.values();
        int dw = Math.max(134, modeBtnW);
        int dh = modes.length * 15 + 6;
        int dx = Math.max(rootX + 4, Math.min(modeBtnX, rootX + rootW - dw - 6));
        int dy = (modeBtnY + 16 + dh <= rootY + rootH - 4)
                ? (modeBtnY + 16)
                : Math.max(rootY + 24, modeBtnY - dh - 2);

        g.pose().pushPose();
        g.pose().translate(0, 0, 420);
        g.fill(dx - 2, dy - 2, dx + dw + 2, dy + dh + 2, 0x77000000);
        g.fill(dx, dy, dx + dw, dy + dh, 0xF8111722);
        border(g, dx, dy, dw, dh, GOLD);
        for (int i = 0; i < modes.length; i++) {
            LoopMode m = modes[i];
            int ry = dy + 3 + i * 15;
            boolean on = m == DOC.loopMode;
            boolean hot = hover(mx, my, dx + 2, ry, dw - 4, 15);
            if (on || hot) {
                g.fill(dx + 2, ry, dx + dw - 2, ry + 15, on ? 0xFF233856 : ROW_HOT);
                if (on) g.fill(dx + 2, ry + 2, dx + 4, ry + 13, GOLD);
            }
            String lbl = Messages.get(m.langKey);
            g.drawString(font, trim(font, lbl, dw - 14), dx + 8, ry + 4, on ? GOLD : (hot ? 0xFFFFFFFF : TEXT), false);
            btns.add(new BtnHit(dx + 2, ry, dw - 4, 15, "setmode:" + m.name(), null, currentLayerTag));
        }
        g.pose().popPose();
    }

    private static void renderNextAnimDropdown(GuiGraphics g, Font font, int mx, int my) {
        List<String> items = new ArrayList<>();
        items.add(""); // None
        Set<String> seen = new LinkedHashSet<>();
        for (StudioExplorerPacket.Entry e : serverAnimFiles) {
            String animId = relPathToAnimId(e.name());
            if (!animId.isEmpty() && seen.add(animId)) {
                items.add(animId);
            }
        }
        if (DOC.hasNextAnimation() && seen.add(DOC.nextAnimation.trim())) {
            items.add(DOC.nextAnimation.trim());
        }

        int dw = Math.max(146, nextBtnW);
        int dh = Math.min(156, Math.max(36, items.size() * 14 + 6));
        int dx = Math.max(rootX + 4, Math.min(nextBtnX, rootX + rootW - dw - 6));
        int dy = (nextBtnY - dh - 2 >= rootY + 24)
                ? (nextBtnY - dh - 2)
                : Math.min(rootY + rootH - dh - 4, nextBtnY + 16);

        g.pose().pushPose();
        g.pose().translate(0, 0, 420);
        g.fill(dx - 2, dy - 2, dx + dw + 2, dy + dh + 2, 0x77000000);
        g.fill(dx, dy, dx + dw, dy + dh, 0xF8111722);
        border(g, dx, dy, dw, dh, GREEN);

        int listTop = dy + 3;
        int listBot = dy + dh - 3;
        int listH = Math.max(14, listBot - listTop);
        int maxSc = Math.max(0, items.size() * 14 - listH);
        nextModalScroll = Math.max(0, Math.min(nextModalScroll, maxSc));

        g.enableScissor(dx + 1, listTop, dx + dw - 1, listBot);
        int ry = listTop - nextModalScroll;
        String cur = DOC.nextAnimation == null ? "" : DOC.nextAnimation.trim();
        for (String animId : items) {
            if (ry + 14 > listTop && ry < listBot) {
                int visTop = Math.max(listTop, ry);
                int visBot = Math.min(listBot, ry + 14);
                boolean on = animId.equalsIgnoreCase(cur);
                boolean hot = visBot > visTop && hover(mx, my, dx + 2, visTop, dw - 7, visBot - visTop);
                if (on || hot) {
                    g.fill(dx + 2, ry, dx + dw - 5, ry + 14, on ? 0xFF1E3A2F : ROW_HOT);
                    if (on) g.fill(dx + 2, ry + 2, dx + 4, ry + 12, GREEN);
                }
                String lbl = animId.isEmpty() ? Messages.get("studio.anim.next.none") : animId;
                g.drawString(font, trim(font, lbl, dw - 14), dx + 7, ry + 3,
                        on ? GREEN : (animId.isEmpty() ? MUTED : TEXT), false);
                if (visBot > visTop) {
                    btns.add(new BtnHit(dx + 2, visTop, dw - 7, visBot - visTop, "setnext:" + animId, null, currentLayerTag));
                }
            }
            ry += 14;
        }
        g.disableScissor();
        nextModalSb.draw(g, dx + dw - 6, listTop, 4, listH, nextModalScroll, maxSc, listH, mx, my);
        g.pose().popPose();
    }

    private static String relPathToAnimId(String relPath) {
        if (relPath == null || relPath.isBlank()) return "";
        String norm = relPath.replace('\\', '/');
        String[] parts = norm.split("/");
        if (parts.length >= 5 && "resources".equals(parts[0]) && "assets".equals(parts[1])) {
            String ns = parts[2];
            StringBuilder rest = new StringBuilder();
            for (int i = 4; i < parts.length; i++) {
                if (!rest.isEmpty()) rest.append('/');
                rest.append(parts[i]);
            }
            String fn = rest.toString();
            if (fn.toLowerCase(Locale.ROOT).endsWith(".json")) {
                fn = fn.substring(0, fn.length() - 5);
            }
            return fn.isEmpty() ? "" : (ns + ":" + fn);
        }
        return "";
    }

    private static List<Channel> visibleChannelsFor(BoneId bone) {
        List<Channel> list = new ArrayList<>(11);
        for (Channel ch : Channel.values()) {
            if (!bone.bendable && ch.isBend()) continue;
            list.add(ch);
        }
        return list;
    }

    private static void renderCopyToBoneDropdown(GuiGraphics g, Font font, int mx, int my) {
        BoneId[] bones = BoneId.values();
        int dw = 172;
        int rowH = 14;
        int dh = 24 + bones.length * rowH + 6;
        int dx = Math.max(rootX + 4, Math.min(copyBtnX, rootX + rootW - dw - 4));
        int dy = (copyBtnY - dh - 2 >= rootY + 24)
                ? (copyBtnY - dh - 2)
                : Math.min(rootY + rootH - dh - 4, copyBtnY + 16);

        g.pose().pushPose();
        g.pose().translate(0, 0, 425);
        g.fill(dx - 2, dy - 2, dx + dw + 2, dy + dh + 2, 0x77000000);
        g.fill(dx, dy, dx + dw, dy + dh, 0xF8111722);
        border(g, dx, dy, dw, dh, GOLD);

        // Верхний переключатель «Зеркально»
        String mirLbl = tr("   Зеркально: " + (copyToBoneMirror ? "ВКЛ" : "ВЫКЛ"),
                "   Mirrored: " + (copyToBoneMirror ? "ON" : "OFF"));
        drawBtn(g, font, mx, my, dx + 4, dy + 4, dw - 8, 15, mirLbl, "copybone:mirror",
                tr("Отражать знаки X / RotY / RotZ / BendDir / PivotX при переносе",
                        "Flip X / RotY / RotZ / BendDir / PivotX signs when copying"),
                copyToBoneMirror, GOLD);
        StudioIcons.drawMirror(g, dx + 13f, dy + 11.5f, 9.0f, copyToBoneMirror ? GOLD : MUTED);
        g.fill(dx + 4, dy + 21, dx + dw - 4, dy + 22, EDGE);

        int ry = dy + 24;
        for (BoneId b : bones) {
            boolean isSrc = b == selectedBone;
            boolean hot = hover(mx, my, dx + 3, ry, dw - 6, rowH);
            if (hot) {
                g.fill(dx + 3, ry, dx + dw - 3, ry + rowH, ROW_HOT);
            }
            g.fill(dx + 5, ry + 3, dx + 8, ry + rowH - 3, b.color);
            String lbl = Messages.get(b.langKey) + (isSrc ? tr(" (тек.)", " (cur)") : "");
            g.drawString(font, trim(font, lbl, dw - 18), dx + 12, ry + 3, hot ? GOLD : (isSrc ? MUTED : TEXT), false);
            btns.add(new BtnHit(dx + 3, ry, dw - 6, rowH, "copybone:target:" + b.name(), null, currentLayerTag));
            ry += rowH;
        }
        g.pose().popPose();
    }

    private static void renderHelpPopup(GuiGraphics g, Font font, int mx, int my) {
        String[] lines = {
                Messages.get("studio.anim.hk.title"),
                "Space — Play / Pause   |   ← / → — ±1 tick   |   Home / End",
                "R / G / S / P — Rotate / Move / Scale / Pivot   |   X / Y / Z — Axis",
                "1..9 — Select bone   |   F — Reset camera   |   I / K — Keyframe",
                "LMB (3D) — Pick bone / Drag XYZ, Pivot or Bend / Orbit   |   RMB/MMB — Pan",
                "Ctrl+C / Ctrl+V — Copy / Paste (to selected bone!)   |   Ctrl+Shift+V — Mirror",
                "Ctrl+M — Mirror Pose   |   Ctrl+Z / Ctrl+Y — Undo / Redo   |   Ctrl+S — Save"
        };
        int mw = 374;
        int mh = lines.length * 13 + 18;
        int mx0 = rootX + (rootW - mw) / 2;
        int my0 = rootY + (rootH - mh) / 2;

        g.pose().pushPose();
        g.pose().translate(0, 0, 430);
        g.fill(rootX, rootY, rootX + rootW, rootY + rootH, 0x77000000);
        g.fill(mx0, my0, mx0 + mw, my0 + mh, 0xF8121926);
        border(g, mx0, my0, mw, mh, GOLD);
        drawBtn(g, font, mx, my, mx0 + mw - 18, my0 + 3, 15, 13, "", "modal:close", null, false, RED);
        StudioIcons.drawCloseX(g, mx0 + mw - 10.5f, my0 + 9.5f, 8.0f, RED);
        for (int i = 0; i < lines.length; i++) {
            g.drawString(font, lines[i], mx0 + 10, my0 + 8 + i * 13, i == 0 ? GOLD : TEXT, false);
        }
        g.pose().popPose();
    }

    // =========================================================================
    //  МЫШЬ И КЛАВИАТУРА (С УЧЁТОМ ПЛАВАЮЩИХ ПАНЕЛЕЙ И Z-ПОРЯДКА)
    // =========================================================================

    public static boolean mouseClicked(Font font, int mx, int my, int button) {
        ensureInit();
        if (StudioAnimPhantomScene.isModalOpen()) {
            return StudioAnimPhantomScene.mouseClicked(font, mx, my, button);
        }
        commitActiveField();
        activeFieldIdx = -1;

        boolean popupActive = hasPopupOpen();
        if (popupActive) {
            if (openModal && openModalSb.mouseClicked(mx, my, button, openModalScroll, v -> openModalScroll = v)) return true;
            if (easeDropdown && easeModalSb.mouseClicked(mx, my, button, easeModalScroll, v -> easeModalScroll = v)) return true;
            if (nextAnimDropdown && nextModalSb.mouseClicked(mx, my, button, nextModalScroll, v -> nextModalScroll = v)) return true;
            for (int i = fieldBoxes.size() - 1; i >= 0; i--) {
                FieldBox fb = fieldBoxes.get(i);
                if (hover(mx, my, fb.x, fb.y, fb.w, fb.h)) {
                    activeFieldIdx = fb.idx;
                    fb.field.mouseClicked(font, mx, my, button);
                    return true;
                }
            }
            for (int i = btns.size() - 1; i >= 0; i--) {
                BtnHit b = btns.get(i);
                if (hover(mx, my, b.x, b.y, b.w, b.h)) {
                    handleButton(b.id);
                    return true;
                }
            }
            closeAllPopups();
            return true;
        }

        // 1) Проверяем плавающие панели сверху вниз по Z-порядку (ресайз краёв, поля, кнопки, таймлайн, перетаскивание шапки)
        for (int z = floatOrder.size() - 1; z >= 0; z--) {
            PanelId pid = floatOrder.get(z);
            AnimPanelState st = pid.state();
            if (st.docked) continue;
            int[] r = rectOf(pid);
            int edgeMask = st.collapsed ? 0 : floatResizeMaskAt(mx, my, r[0], r[1], r[2], r[3]);
            if (edgeMask != 0 && button == 0) {
                bringFloatingToFront(pid);
                startFloatResize(pid, mx, my, edgeMask);
                return true;
            }
            if (hover(mx, my, r[0], r[1], r[2], r[3])) {
                int layer = z + 1;
                bringFloatingToFront(pid);
                if (pid == PanelId.TIMELINE && !st.collapsed && timelineSb.mouseClicked(mx, my, button, timelineScrollY, v -> timelineScrollY = v)) {
                    return true;
                }
                if (dispatchLayerControls(font, mx, my, button, layer)) {
                    return true;
                }
                if (pid == PanelId.TIMELINE && !st.collapsed && dispatchTimelineArea(mx, my, button)) {
                    return true;
                }
                if (button == 0 && my < r[1] + 18) {
                    dragKind = DragKind.FLOAT_MOVE;
                    dragPanel = pid;
                    dragStartX = mx;
                    dragStartY = my;
                    dragPanelOrigFx = st.fx;
                    dragPanelOrigFy = st.fy;
                }
                return true; // клик поглощён плавающей панелью!
            }
        }

        // 2) Проверяем разделители привязанных панелей (ресайз ширины/высоты) и скроллбары панелей
        if (leftBonesSb.mouseClicked(mx, my, button, leftBonesScroll, v -> leftBonesScroll = v)) return true;
        if (inspectorSb.mouseClicked(mx, my, button, inspectorScroll, v -> inspectorScroll = v)) return true;
        if (timelineSb.mouseClicked(mx, my, button, timelineScrollY, v -> timelineScrollY = v)) return true;
        if (button == 0) {
            PanelId splitPid = dockedSplitterAt(mx, my);
            if (splitPid != null) {
                dragKind = DragKind.DOCK_RESIZE;
                dragPanel = splitPid;
                dragStartX = mx;
                dragStartY = my;
                dragPanelOrigRatio = splitPid.state().dockedRatio;
                return true;
            }
        }

        // 3) Кнопки и поля топ-бара и привязанных панелей (layer == 0)
        if (dispatchLayerControls(font, mx, my, button, 0)) {
            return true;
        }

        // 4) Область дорожек привязанного Таймлайна
        AnimPanelState tlSt = PanelId.TIMELINE.state();
        if (tlSt.docked && !tlSt.collapsed && dispatchTimelineArea(mx, my, button)) {
            return true;
        }

        // 5) Поглощаем клики внутри привязанных панелей, чтобы они не проваливались в 3D-вьюпорт
        for (PanelId pid : PanelId.values()) {
            if (pid.state().docked) {
                int[] r = rectOf(pid);
                if (hover(mx, my, r[0], r[1], r[2], r[3])) {
                    return true;
                }
            }
        }

        // 6) Клик в 3D-вьюпорте
        if (hover(mx, my, vpX, vpY, vpW, vpH)) {
            if (firstPersonPreview) {
                dragKind = DragKind.ORBIT;
                dragStartX = mx;
                dragStartY = my;
                dragStartYaw = fpYaw;
                dragStartPitch = fpPitch;
                return true;
            }
            if (button == 1 && Screen.hasShiftDown()) {
                dragKind = DragKind.ORBIT;
                dragStartX = mx;
                dragStartY = my;
                dragStartYaw = camYaw;
                dragStartPitch = camPitch;
                return true;
            }
            if (button == 1 || button == 2) {
                dragKind = DragKind.PAN;
                dragStartX = mx;
                dragStartY = my;
                dragStartPanX = camPanX;
                dragStartPanY = camPanY;
                return true;
            }
            if (button == 0) {
                if (hoveredGizmoHandle >= 0 || axisLock >= 0) {
                    startGizmoDrag(mx, my, hoveredGizmoHandle >= 0 ? hoveredGizmoHandle : axisLock);
                    return true;
                }
                if (hoveredViewportBone != null) {
                    if (hoveredViewportBone == selectedBone) {
                        startGizmoDrag(mx, my, -1);
                    } else {
                        selectedBone = hoveredViewportBone;
                        syncInspectorFromDoc(true);
                    }
                    return true;
                }
                dragKind = DragKind.ORBIT;
                dragStartX = mx;
                dragStartY = my;
                dragStartYaw = camYaw;
                dragStartPitch = camPitch;
                return true;
            }
        }

        return true;
    }

    private static boolean dispatchLayerControls(Font font, int mx, int my, int button, int layer) {
        for (int i = fieldBoxes.size() - 1; i >= 0; i--) {
            FieldBox fb = fieldBoxes.get(i);
            if (fb.layer == layer && hover(mx, my, fb.x, fb.y, fb.w, fb.h)) {
                activeFieldIdx = fb.idx;
                fb.field.mouseClicked(font, mx, my, button);
                return true;
            }
        }
        for (int i = btns.size() - 1; i >= 0; i--) {
            BtnHit b = btns.get(i);
            if (b.layer == layer && hover(mx, my, b.x, b.y, b.w, b.h)) {
                if (b.id.startsWith("scrub:") && button == 0) {
                    Channel ch = Channel.valueOf(b.id.substring("scrub:".length()));
                    DOC.pushUndo();
                    scrubChannel = ch;
                    scrubInitVal = DOC.eval(selectedBone, ch, playhead);
                    dragStartX = mx;
                    dragKind = DragKind.VALUE_SCRUB;
                    return true;
                }
                handleButton(b.id);
                return true;
            }
        }
        return false;
    }

    private static boolean dispatchTimelineArea(int mx, int my, int button) {
        if (tlTrackW <= 0 || tlTrackH <= 0) return false;
        if (hover(mx, my, tlTrackX, tlRulerY, tlTrackW, 14)) {
            int etx = tickToX(DOC.endTick);
            if (button == 0 && Math.abs(mx - etx) <= 6) {
                playing = false;
                clearTransitionPreview();
                DOC.pushUndo();
                dragEndTickFadeSpan = Math.max(1, DOC.stopTick - DOC.endTick);
                dragKind = DragKind.DRAG_END_TICK;
                return true;
            }
            playing = false;
            clearTransitionPreview();
            playhead = Math.max(0f, (mx - tlTrackX + timelineScrollX) / pxPerTick);
            syncInspectorFromDoc(false);
            dragKind = DragKind.SCRUB_PLAYHEAD;
            return true;
        }
        if (hover(mx, my, tlTrackX, tlTrackY, tlTrackW, tlTrackH)) {
            if (button == 1) {
                playing = false;
                clearTransitionPreview();
                playhead = Math.max(0f, (mx - tlTrackX + timelineScrollX) / pxPerTick);
                syncInspectorFromDoc(false);
                dragKind = DragKind.SCRUB_PLAYHEAD;
                return true;
            }
            DiamondHit hit = findDiamondAt(mx, my);
            if (hit != null) {
                boolean shift = Screen.hasShiftDown();
                if (hit.summaryRow) {
                    List<KeyRef> group = new ArrayList<>();
                    for (Channel ch : Channel.values()) {
                        if (DOC.track(hit.ref.bone(), ch).containsKey(hit.ref.tick())) {
                            group.add(new KeyRef(hit.ref.bone(), ch, hit.ref.tick()));
                        }
                    }
                    if (!shift && !selectedKeys.containsAll(group)) {
                        selectedKeys.clear();
                    }
                    selectedKeys.addAll(group);
                } else {
                    if (!shift && !selectedKeys.contains(hit.ref)) {
                        selectedKeys.clear();
                    }
                    if (shift && selectedKeys.contains(hit.ref)) {
                        selectedKeys.remove(hit.ref);
                    } else {
                        selectedKeys.add(hit.ref);
                    }
                }
                selectedBone = hit.ref.bone();
                playhead = hit.ref.tick();
                syncInspectorFromDoc(true);

                dragKind = DragKind.MOVE_KEYS;
                dragKeyOriginTick = xToTick(mx);
                dragCurX = mx;
                dragMovingSnapshot.clear();
                for (KeyRef r : selectedKeys) {
                    KeyPoint pt = DOC.track(r.bone(), r.channel()).get(r.tick());
                    if (pt != null) {
                        dragMovingSnapshot.add(new CopiedKey(r.bone(), r.channel(), r.tick(), pt.value(), pt.ease()));
                    }
                }
                return true;
            }

            // Двойной клик по пустой строке дорожки таймлайна — создаёт пустой кадр на этом тике!
            int rowH = 13;
            int rowIdx = (my - tlTrackY + timelineScrollY) / rowH;
            int clickTick = xToTick(mx);
            if (button == 0 && rowIdx >= 0 && rowIdx < lastTimelineRows.size()) {
                TimelineRow row = lastTimelineRows.get(rowIdx);
                String rowKey = row.isBoneHeader() ? ("bn:" + row.bone().name()) : ("ch:" + row.bone().name() + ":" + row.channel().name());
                long nowMs = System.currentTimeMillis();
                boolean dbl = (nowMs - lastRowClickMs) < 380L && rowKey.equals(lastRowClickKey);
                lastRowClickMs = nowMs;
                lastRowClickKey = rowKey;
                selectedBone = row.bone();
                if (dbl) {
                    playing = false;
                    clearTransitionPreview();
                    playhead = clickTick;
                    if (!row.isBoneHeader()) {
                        Channel ch = row.channel();
                        DOC.pushUndo();
                        float curVal = DOC.eval(selectedBone, ch, clickTick);
                        putKeyWithAutoHold(selectedBone, ch, clickTick, curVal,
                                explicitEaseForInteractiveEdit(selectedBone, ch, clickTick));
                        selectedKeys.clear();
                        selectedKeys.add(new KeyRef(selectedBone, ch, clickTick));
                        syncInspectorFromDoc(true);
                    } else {
                        insertEmptyKeyframeForBone(selectedBone, clickTick);
                    }
                    return true;
                }
            }

            if (!Screen.hasShiftDown()) {
                selectedKeys.clear();
            }
            dragKind = DragKind.MARQUEE_SELECT;
            dragStartX = dragCurX = mx;
            dragStartY = dragCurY = my;
            return true;
        }
        return false;
    }

    private static PanelId dockedSplitterAt(int mx, int my) {
        for (PanelId pid : PanelId.values()) {
            AnimPanelState st = pid.state();
            if (!st.docked || st.collapsed) continue;
            int[] r = rectOf(pid);
            if (pid == PanelId.LEFT && Math.abs(mx - (r[0] + r[2] + 1)) <= 3 && my >= r[1] && my < r[1] + r[3]) {
                return PanelId.LEFT;
            }
            if (pid == PanelId.RIGHT && Math.abs(mx - (r[0] - 2)) <= 3 && my >= r[1] && my < r[1] + r[3]) {
                return PanelId.RIGHT;
            }
            if (pid == PanelId.TIMELINE && Math.abs(my - (r[1] - 2)) <= 3 && mx >= r[0] && mx < r[0] + r[2]) {
                return PanelId.TIMELINE;
            }
        }
        return null;
    }

    private static int floatResizeMaskAt(int mx, int my, int x, int y, int w, int h) {
        if (mx < x - 3 || mx > x + w + 3 || my < y - 3 || my > y + h + 3) return 0;
        if (mx >= x + w - 8 && mx <= x + w + 3 && my >= y + h - 8 && my <= y + h + 3) {
            return 2 | 8; // правый нижний уголок SE
        }
        int mask = 0;
        if (Math.abs(mx - x) <= 3) mask |= 1;
        else if (Math.abs(mx - (x + w)) <= 3) mask |= 2;
        if (Math.abs(my - y) <= 3) mask |= 4;
        else if (Math.abs(my - (y + h)) <= 3) mask |= 8;
        // Верхний край над заголовком отдаём ресайзу только на самых верхних 2px
        if (mask == 4 && Math.abs(my - y) > 2) return 0;
        return mask;
    }

    private static void startFloatResize(PanelId pid, int mx, int my, int mask) {
        AnimPanelState st = pid.state();
        int[] r = rectOf(pid);
        dragKind = DragKind.FLOAT_RESIZE;
        dragPanel = pid;
        dragResizeMask = mask;
        dragStartX = mx;
        dragStartY = my;
        dragPanelOrigFx = (r[0] - rootX) / (float) Math.max(1, rootW);
        dragPanelOrigFy = (r[1] - rootY) / (float) Math.max(1, rootH);
        dragPanelOrigFw = r[2] / (float) Math.max(1, rootW);
        dragPanelOrigFh = r[3] / (float) Math.max(1, rootH);
    }

    public static boolean mouseDragged(Font font, int mx, int my, int button) {
        if (StudioAnimPhantomScene.isModalOpen()) {
            return StudioAnimPhantomScene.mouseDragged(font, mx, my);
        }
        if (openModalSb.mouseDragged(my, v -> openModalScroll = v)) return true;
        if (easeModalSb.mouseDragged(my, v -> easeModalScroll = v)) return true;
        if (nextModalSb.mouseDragged(my, v -> nextModalScroll = v)) return true;
        if (leftBonesSb.mouseDragged(my, v -> leftBonesScroll = v)) return true;
        if (inspectorSb.mouseDragged(my, v -> inspectorScroll = v)) return true;
        if (timelineSb.mouseDragged(my, v -> timelineScrollY = v)) return true;
        if (activeFieldIdx >= 0) {
            for (FieldBox fb : fieldBoxes) {
                if (fb.idx == activeFieldIdx) {
                    return fb.field.mouseDragged(font, mx);
                }
            }
        }
        dragCurX = mx;
        dragCurY = my;
        switch (dragKind) {
            case DOCK_RESIZE -> {
                if (dragPanel != null) {
                    AnimPanelState st = dragPanel.state();
                    if (dragPanel == PanelId.LEFT) {
                        st.dockedRatio = clampFloat(dragPanelOrigRatio + (mx - dragStartX) / (float) Math.max(1, rootW), 0.12f, 0.42f);
                    } else if (dragPanel == PanelId.RIGHT) {
                        st.dockedRatio = clampFloat(dragPanelOrigRatio - (mx - dragStartX) / (float) Math.max(1, rootW), 0.16f, 0.46f);
                    } else if (dragPanel == PanelId.TIMELINE) {
                        st.dockedRatio = clampFloat(dragPanelOrigRatio - (my - dragStartY) / (float) Math.max(1, rootH), 0.14f, 0.60f);
                    }
                }
                return true;
            }
            case FLOAT_MOVE -> {
                if (dragPanel != null) {
                    AnimPanelState st = dragPanel.state();
                    st.fx = clampFloat(dragPanelOrigFx + (mx - dragStartX) / (float) Math.max(1, rootW), 0.0f, 0.94f);
                    st.fy = clampFloat(dragPanelOrigFy + (my - dragStartY) / (float) Math.max(1, rootH), 0.04f, 0.94f);
                }
                return true;
            }
            case FLOAT_RESIZE -> {
                if (dragPanel != null) {
                    AnimPanelState st = dragPanel.state();
                    float dxf = (mx - dragStartX) / (float) Math.max(1, rootW);
                    float dyf = (my - dragStartY) / (float) Math.max(1, rootH);
                    float minWf = (dragPanel == PanelId.LEFT ? 112f : (dragPanel == PanelId.RIGHT ? 160f : 220f)) / Math.max(1f, rootW);
                    float minHf = (dragPanel == PanelId.TIMELINE ? 78f : 96f) / Math.max(1f, rootH);
                    float fx = dragPanelOrigFx, fy = dragPanelOrigFy, fw = dragPanelOrigFw, fh = dragPanelOrigFh;
                    if ((dragResizeMask & 2) != 0) fw = Math.max(minWf, dragPanelOrigFw + dxf);
                    if ((dragResizeMask & 8) != 0) fh = Math.max(minHf, dragPanelOrigFh + dyf);
                    if ((dragResizeMask & 1) != 0) {
                        float nw = Math.max(minWf, dragPanelOrigFw - dxf);
                        fx = dragPanelOrigFx + (dragPanelOrigFw - nw);
                        fw = nw;
                    }
                    if ((dragResizeMask & 4) != 0) {
                        float nh = Math.max(minHf, dragPanelOrigFh - dyf);
                        fy = dragPanelOrigFy + (dragPanelOrigFh - nh);
                        fh = nh;
                    }
                    st.fx = clampFloat(fx, 0f, 0.95f);
                    st.fy = clampFloat(fy, 0.04f, 0.95f);
                    st.fw = clampFloat(fw, minWf, 0.98f);
                    st.fh = clampFloat(fh, minHf, 0.95f);
                }
                return true;
            }
            case ORBIT -> {
                if (firstPersonPreview) {
                    fpYaw = clampFloat(dragStartYaw + (mx - dragStartX) * 0.45f, -110f, 110f);
                    fpPitch = clampFloat(dragStartPitch + (my - dragStartY) * 0.45f, -75f, 85f);
                } else {
                    camYaw = dragStartYaw + (mx - dragStartX) * 0.7f;
                    camPitch = clampFloat(dragStartPitch + (my - dragStartY) * 0.6f, -85f, 85f);
                }
                return true;
            }
            case PAN -> {
                camPanX = dragStartPanX + (mx - dragStartX);
                camPanY = dragStartPanY + (my - dragStartY);
                return true;
            }
            case GIZMO_POSE -> {
                applyGizmoDrag(mx, my);
                return true;
            }
            case VALUE_SCRUB -> {
                if (scrubChannel != null) {
                    float factor = scrubChannel.isScale() ? 0.015f : (scrubChannel.angle ? 0.5f : 0.08f);
                    if (Screen.hasShiftDown()) factor *= 0.2f;
                    float next = scrubInitVal + (mx - dragStartX) * factor;
                    int t = Math.round(playhead);
                    putKeyWithAutoHold(selectedBone, scrubChannel, t, next,
                            explicitEaseForInteractiveEdit(selectedBone, scrubChannel, t));
                    syncInspectorFromDoc(true);
                }
                return true;
            }
            case SCRUB_PLAYHEAD -> {
                clearTransitionPreview();
                playhead = Math.max(0f, (mx - tlTrackX + timelineScrollX) / pxPerTick);
                syncInspectorFromDoc(false);
                return true;
            }
            case DRAG_END_TICK -> {
                int nextEnd = Math.max(1, Math.min(2400, xToTick(mx)));
                if (nextEnd != DOC.endTick) {
                    DOC.endTick = nextEnd;
                    DOC.stopTick = DOC.endTick + Math.max(1, dragEndTickFadeSpan);
                    if (DOC.loopMode == LoopMode.HOLD_LAST) {
                        DOC.returnTick = DOC.endTick;
                    } else if (DOC.returnTick >= DOC.endTick) {
                        DOC.returnTick = Math.max(0, DOC.endTick - 1);
                    }
                    DOC.touch();
                    syncInspectorFromDoc(true);
                }
                return true;
            }
            case MARQUEE_SELECT -> {
                updateMarqueeSelection();
                return true;
            }
            case MOVE_KEYS -> {
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    public static void mouseReleased() {
        StudioAnimPhantomScene.mouseReleased();
        openModalSb.mouseReleased();
        easeModalSb.mouseReleased();
        nextModalSb.mouseReleased();
        leftBonesSb.mouseReleased();
        inspectorSb.mouseReleased();
        timelineSb.mouseReleased();
        for (FieldBox fb : fieldBoxes) {
            fb.field.mouseReleased();
        }
        if (dragKind == DragKind.DOCK_RESIZE || dragKind == DragKind.FLOAT_MOVE || dragKind == DragKind.FLOAT_RESIZE) {
            ClientUiSettings.saveAnimPanels();
        }
        if (dragKind == DragKind.MOVE_KEYS && !dragMovingSnapshot.isEmpty()) {
            int delta = xToTick(dragCurX) - dragKeyOriginTick;
            if (delta != 0) {
                DOC.pushUndo();
                for (CopiedKey ck : dragMovingSnapshot) {
                    DOC.removeKey(ck.bone, ck.ch, ck.relTick);
                }
                selectedKeys.clear();
                for (CopiedKey ck : dragMovingSnapshot) {
                    int nt = Math.max(0, ck.relTick + delta);
                    DOC.putKey(ck.bone, ck.ch, nt, ck.value, ck.ease);
                    selectedKeys.add(new KeyRef(ck.bone, ck.ch, nt));
                }
                syncInspectorFromDoc(true);
            }
            dragMovingSnapshot.clear();
        }
        dragKind = DragKind.NONE;
        dragPanel = null;
        scrubChannel = null;
    }

    public static boolean mouseScrolled(int mx, int my, double delta) {
        if (StudioAnimPhantomScene.isModalOpen()) {
            return StudioAnimPhantomScene.mouseScrolled(delta);
        }
        int step = (int) Math.signum(delta);
        if (openModal) {
            openModalScroll = Math.max(0, openModalScroll - step * 18);
            return true;
        }
        if (easeDropdown) {
            easeModalScroll = Math.max(0, easeModalScroll - step * 16);
            return true;
        }
        if (nextAnimDropdown) {
            nextModalScroll = Math.max(0, nextModalScroll - step * 16);
            return true;
        }

        // Сначала проверяем плавающую панель под курсором
        PanelId fpid = topmostFloatingAt(mx, my);
        if (fpid != null) {
            return scrollPanel(fpid, step);
        }
        // Затем привязанные панели
        for (PanelId pid : PanelId.values()) {
            if (!pid.state().docked) continue;
            int[] r = rectOf(pid);
            if (hover(mx, my, r[0], r[1], r[2], r[3])) {
                return scrollPanel(pid, step);
            }
        }
        if (hover(mx, my, vpX, vpY, vpW, vpH) && !firstPersonPreview) {
            camZoom = clampFloat(camZoom + step * 0.12f, 0.35f, 3.2f);
            return true;
        }
        return false;
    }

    private static boolean scrollPanel(PanelId pid, int step) {
        if (pid == PanelId.RIGHT) {
            inspectorScroll = clampInt(inspectorScroll - step * 14, 0, inspectorMaxScroll);
            return true;
        }
        if (pid == PanelId.LEFT) {
            leftBonesScroll = clampInt(leftBonesScroll - step * 14, 0, leftBonesMaxScroll);
            return true;
        }
        if (pid == PanelId.TIMELINE) {
            if (Screen.hasControlDown()) {
                pxPerTick = clampFloat(pxPerTick + step * 1.2f, 2.5f, 28f);
            } else if (Screen.hasShiftDown()) {
                timelineScrollX = Math.max(0, timelineScrollX - step * 28);
            } else {
                timelineScrollY = Math.max(0, timelineScrollY - step * 14);
            }
            return true;
        }
        return false;
    }

    public static void undo() {
        ensureInit();
        activeFieldIdx = -1;
        if (DOC.undo()) syncInspectorFromDoc(true);
    }

    public static void redo() {
        ensureInit();
        activeFieldIdx = -1;
        if (DOC.redo()) syncInspectorFromDoc(true);
    }

    public static boolean keyPressed(int key) {
        ensureInit();
        if (StudioAnimPhantomScene.isModalOpen()) {
            return StudioAnimPhantomScene.keyPressed(key);
        }
        boolean ctrl = Screen.hasControlDown();
        boolean shift = Screen.hasShiftDown();
        boolean alt = Screen.hasAltDown();

        if (ClientUiSettings.matches("redo", key, ctrl, shift, alt)
                || (ctrl && !alt && (key == GLFW.GLFW_KEY_Y || (shift && key == GLFW.GLFW_KEY_Z)))) {
            redo();
            return true;
        }
        if (ClientUiSettings.matches("undo", key, ctrl, shift, alt)
                || (ctrl && !shift && !alt && key == GLFW.GLFW_KEY_Z)) {
            undo();
            return true;
        }

        if (activeFieldIdx >= 0) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                activeFieldIdx = -1;
                syncInspectorFromDoc(true);
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_TAB) {
                if (newModal && key != GLFW.GLFW_KEY_TAB) {
                    confirmCreateNew();
                } else if (renameModal && key != GLFW.GLFW_KEY_TAB) {
                    confirmRename();
                } else {
                    commitActiveField();
                    activeFieldIdx = -1;
                }
                return true;
            }
            for (FieldBox fb : fieldBoxes) {
                if (fb.idx == activeFieldIdx) {
                    fb.field.keyPressed(key);
                    return true;
                }
            }
        }

        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (hasPopupOpen()) {
                closeAllPopups();
                return true;
            }
            if (axisLock >= 0) {
                axisLock = -1;
                return true;
            }
            return false;
        }

        if (ctrl && key == GLFW.GLFW_KEY_S) {
            saveCurrentToServer();
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_M) {
            DOC.pushUndo();
            DOC.mirrorPoseAt(Math.round(playhead), EaseCurve.INOUTSINE);
            syncInspectorFromDoc(true);
            ClientToasts.push(Messages.toast("studio.anim.mirrored"));
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_A) {
            selectAllKeyframes();
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_C) {
            copyKeyframes(shift);
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_V) {
            pasteKeyframes(shift);
            return true;
        }

        if (key == GLFW.GLFW_KEY_SPACE) {
            togglePlay();
            return true;
        }
        if (key == GLFW.GLFW_KEY_LEFT) {
            playing = false;
            clearTransitionPreview();
            playhead = Math.max(0f, Math.round(playhead) - (shift ? 5 : 1));
            syncInspectorFromDoc(false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_RIGHT) {
            playing = false;
            clearTransitionPreview();
            playhead = Math.max(0f, Math.round(playhead) + (shift ? 5 : 1));
            syncInspectorFromDoc(false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_HOME) {
            playing = false;
            clearTransitionPreview();
            playhead = 0f;
            syncInspectorFromDoc(false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_END) {
            playing = false;
            clearTransitionPreview();
            playhead = DOC.endTick;
            syncInspectorFromDoc(false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
            deleteSelectedKeys();
            return true;
        }
        if (key == GLFW.GLFW_KEY_I || key == GLFW.GLFW_KEY_K) {
            insertKeyframesForBone(selectedBone);
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_R) {
            toolMode = ToolMode.ROTATE;
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_G) {
            toolMode = ToolMode.MOVE;
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_S) {
            toolMode = ToolMode.SCALE;
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_P) {
            toolMode = ToolMode.PIVOT;
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_X) {
            axisLock = (axisLock == 0) ? -1 : 0;
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_Y) {
            axisLock = (axisLock == 1) ? -1 : 1;
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_Z) {
            axisLock = (axisLock == 2) ? -1 : 2;
            return true;
        }
        if (!ctrl && key == GLFW.GLFW_KEY_F) {
            resetCamera();
            return true;
        }
        if (!ctrl && key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9) {
            int idx = key - GLFW.GLFW_KEY_1;
            if (idx < BoneId.values().length) {
                selectedBone = BoneId.values()[idx];
                syncInspectorFromDoc(true);
            }
            return true;
        }
        return true;
    }

    public static boolean charTyped(char ch) {
        if (StudioAnimPhantomScene.isModalOpen()) {
            return StudioAnimPhantomScene.charTyped(ch);
        }
        if (activeFieldIdx >= 0) {
            for (FieldBox fb : fieldBoxes) {
                if (fb.idx == activeFieldIdx) {
                    fb.field.charTyped(ch);
                    return true;
                }
            }
        }
        return false;
    }

    // =========================================================================
    //  ДЕЙСТВИЯ КНОПОК И ПРОЕКЦИОННЫЙ 3D-ГИЗМО (XYZ + 2 СТРЕЛКИ ИЗГИБА)
    // =========================================================================

    private static void handleButton(String id) {
        if (id.startsWith("panel:dock:")) {
            togglePanelDock(PanelId.valueOf(id.substring("panel:dock:".length())));
            return;
        }
        if (id.startsWith("panel:collapse:")) {
            togglePanelCollapse(PanelId.valueOf(id.substring("panel:collapse:".length())));
            return;
        }
        if (id.startsWith("bone:")) {
            String sub = id.substring("bone:".length());
            if ("key_all".equals(sub)) {
                insertKeyframesForBone(selectedBone);
            } else if ("reset".equals(sub)) {
                resetBoneAtPlayhead(selectedBone);
            } else {
                BoneId clickedBone = BoneId.valueOf(sub);
                long nowMs = System.currentTimeMillis();
                String rowKey = "bone_row:" + sub;
                boolean dbl = (nowMs - lastRowClickMs) < 380L && rowKey.equals(lastRowClickKey);
                lastRowClickMs = nowMs;
                lastRowClickKey = rowKey;
                selectedBone = clickedBone;
                if (dbl) {
                    insertEmptyKeyframeForBone(clickedBone, Math.round(playhead));
                } else {
                    syncInspectorFromDoc(true);
                }
            }
            return;
        }
        if (id.startsWith("vis:")) {
            DOC.toggleBoneVisible(BoneId.valueOf(id.substring("vis:".length())));
            return;
        }
        if (id.startsWith("step:")) {
            String[] p = id.split(":");
            float dir = "+".equals(p[1]) ? 1f : -1f;
            if (Screen.hasShiftDown()) dir *= 0.2f;
            Channel ch = Channel.valueOf(p[2]);
            int t = Math.round(playhead);
            DOC.pushUndo();
            float cur = DOC.eval(selectedBone, ch, playhead);
            putKeyWithAutoHold(selectedBone, ch, t, cur + dir * ch.step,
                    explicitEaseForInteractiveEdit(selectedBone, ch, t));
            syncInspectorFromDoc(true);
            return;
        }
        if (id.startsWith("tl:toggle_bone:")) {
            BoneId b = BoneId.valueOf(id.substring("tl:toggle_bone:".length()));
            if (expandedTimelineBones.contains(b)) expandedTimelineBones.remove(b);
            else expandedTimelineBones.add(b);
            return;
        }
        if (id.startsWith("copybone:target:")) {
            BoneId target = BoneId.valueOf(id.substring("copybone:target:".length()));
            copyToBoneDropdown = false;
            copySelectedToBone(target, copyToBoneMirror);
            return;
        }
        if (id.startsWith("pivot:preset:")) {
            String preset = id.substring("pivot:preset:".length());
            applyPivotPreset(selectedBone, preset);
            return;
        }
        if (id.startsWith("kftog:")) {
            Channel ch = Channel.valueOf(id.substring("kftog:".length()));
            int t = Math.round(playhead);
            DOC.pushUndo();
            if (DOC.track(selectedBone, ch).containsKey(t)) {
                DOC.removeKey(selectedBone, ch, t);
            } else {
                DOC.putKeyInteractive(selectedBone, ch, t, DOC.eval(selectedBone, ch, playhead),
                        explicitEaseForInteractiveEdit(selectedBone, ch, t));
            }
            syncInspectorFromDoc(true);
            return;
        }
        if (id.startsWith("setease:")) {
            EaseCurve picked = EaseCurve.valueOf(id.substring("setease:".length()));
            int curTick = Math.round(playhead);
            if (!selectedKeys.isEmpty()) {
                DOC.pushUndo();
                for (KeyRef r : selectedKeys) {
                    KeyPoint kp = DOC.track(r.bone(), r.channel()).get(r.tick());
                    if (kp != null) {
                        DOC.putKey(r.bone(), r.channel(), r.tick(), kp.value(), picked);
                    }
                }
                pendingEase = null;
                pendingEaseTick = -1;
            } else if (DOC.boneHasKeyAt(selectedBone, curTick)) {
                DOC.pushUndo();
                selectedKeys.clear();
                for (Channel ch : Channel.values()) {
                    KeyPoint kp = DOC.track(selectedBone, ch).get(curTick);
                    if (kp != null) {
                        DOC.putKey(selectedBone, ch, curTick, kp.value(), picked);
                        selectedKeys.add(new KeyRef(selectedBone, ch, curTick));
                    }
                }
                pendingEase = null;
                pendingEaseTick = -1;
            } else {
                pendingEase = picked;
                pendingEaseTick = curTick;
            }
            easeDropdown = false;
            return;
        }
        if (id.startsWith("setmode:")) {
            LoopMode pickedMode = LoopMode.valueOf(id.substring("setmode:".length()));
            DOC.pushUndo();
            DOC.setLoopMode(pickedMode);
            modeDropdown = false;
            clearTransitionPreview();
            syncInspectorFromDoc(true);
            return;
        }
        if (id.startsWith("setnext:")) {
            String pickedNext = id.substring("setnext:".length()).trim();
            DOC.pushUndo();
            DOC.nextAnimation = pickedNext;
            if (!pickedNext.isEmpty() && DOC.loopMode != LoopMode.ONCE) {
                DOC.setLoopMode(LoopMode.ONCE);
            }
            DOC.touch();
            nextAnimDropdown = false;
            clearTransitionPreview();
            syncInspectorFromDoc(true);
            return;
        }
        if (id.startsWith("openfile:")) {
            String rel = id.substring("openfile:".length());
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.READ_FILE, rel, "$anim_open"));
            return;
        }
        if (id.startsWith("delfile:")) {
            String rel = id.substring("delfile:".length());
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.DELETE, rel, "$anim_del"));
            return;
        }
        if (id.startsWith("axis:")) {
            int a = Integer.parseInt(id.substring("axis:".length()));
            axisLock = (axisLock == a) ? -1 : a;
            return;
        }

        if (id.startsWith("test:")) {
            String[] p = id.split(":");
            boolean forAll = p.length > 1 && "all".equals(p[1]);
            boolean withArms = p.length > 2 && "1".equals(p[2]);
            testMenuOpen = false;
            runWorldTest(forAll, withArms);
            return;
        }

        switch (id) {
            case "file:open" -> {
                boolean next = !openModal;
                closeAllPopups();
                openModal = next;
                if (openModal) requestServerFiles();
            }
            case "file:rename" -> {
                boolean next = !renameModal;
                closeAllPopups();
                renameModal = next;
                if (renameModal) {
                    renameNsField.setValue(DOC.namespace);
                    renameNameField.setValue(DOC.fileName);
                    activeFieldIdx = FLD_RENAME_NAME;
                    renameNameField.selectAll();
                }
            }
            case "file:new" -> {
                boolean next = !newModal;
                closeAllPopups();
                newModal = next;
                if (newModal) {
                    newNsField.setValue(DOC.namespace);
                    newNameField.setValue("new_anim");
                    activeFieldIdx = FLD_NEW_NAME;
                    newNameField.selectAll();
                }
            }
            case "file:save" -> saveCurrentToServer();
            case "modal:close" -> closeAllPopups();
            case "modal:refresh" -> requestServerFiles();
            case "modal:create_confirm" -> confirmCreateNew();
            case "modal:rename_confirm" -> confirmRename();
            case "tool:rot" -> toolMode = ToolMode.ROTATE;
            case "tool:pos" -> toolMode = ToolMode.MOVE;
            case "tool:scale" -> toolMode = ToolMode.SCALE;
            case "tool:pivot" -> toolMode = ToolMode.PIVOT;
            case "pose:mirror" -> {
                DOC.pushUndo();
                DOC.mirrorPoseAt(Math.round(playhead), EaseCurve.INOUTSINE);
                syncInspectorFromDoc(true);
                ClientToasts.push(Messages.toast("studio.anim.mirrored"));
            }
            case "vp:1p" -> firstPersonPreview = !firstPersonPreview;
            case "vp:reset_cam" -> resetCamera();
            case "vp:cape" -> showCape = !showCape;
            case "vp:props" -> showProps = !showProps;
            case "vp:phantom" -> {
                boolean next = !StudioAnimPhantomScene.isModalOpen();
                closeAllPopups();
                StudioAnimPhantomScene.setModalOpen(next);
            }
            case "vp:world_bg" -> worldBackdrop = !worldBackdrop;
            case "torso:parenting" -> {
                DOC.pushUndo();
                DOC.torsoParenting = !DOC.torsoParenting;
                DOC.touch();
                ClientToasts.push(DOC.torsoParenting
                        ? tr("§aТорс теперь ведёт за собой голову и руки", "§aTorso now parents head & arms")
                        : tr("§7Торс вращается независимо", "§7Torso rotates independently"));
            }
            case "tl:autohold" -> autoHoldKeys = !autoHoldKeys;
            case "tl:expand_all" -> {
                if (expandedTimelineBones.isEmpty()) {
                    expandedTimelineBones.addAll(java.util.EnumSet.allOf(BoneId.class));
                } else {
                    expandedTimelineBones.clear();
                    timelineScrollY = 0;
                }
            }
            case "tl:copy_bone" -> {
                boolean next = !copyToBoneDropdown;
                closeAllPopups();
                copyToBoneDropdown = next;
            }
            case "copybone:mirror" -> copyToBoneMirror = !copyToBoneMirror;
            case "ui:help" -> {
                boolean next = !helpPopup;
                closeAllPopups();
                helpPopup = next;
            }
            case "ease:open" -> {
                boolean next = !easeDropdown;
                closeAllPopups();
                easeDropdown = next;
            }
            case "mode:open" -> {
                boolean next = !modeDropdown;
                closeAllPopups();
                modeDropdown = next;
            }
            case "next:open" -> {
                boolean next = !nextAnimDropdown;
                closeAllPopups();
                nextAnimDropdown = next;
                if (nextAnimDropdown) requestServerFiles();
            }
            case "anim:dyn_hitbox" -> {
                DOC.pushUndo();
                DOC.dynamicHitbox = !DOC.dynamicHitbox;
                DOC.touch();
                ClientToasts.push(DOC.dynamicHitbox
                        ? tr("§aДинамический хитбокс анимации ВКЛ (виден зелёной рамкой)", "§aDynamic animation hitbox ON (green wireframe)")
                        : tr("§7Динамический хитбокс анимации ВЫКЛ", "§7Dynamic animation hitbox OFF"));
            }
            case "anim:loop" -> {
                DOC.pushUndo();
                LoopMode[] ms = LoopMode.values();
                DOC.setLoopMode(ms[(DOC.loopMode.ordinal() + 1) % ms.length]);
            }
            case "tl:play" -> togglePlay();
            case "tl:stop" -> {
                playing = false;
                clearTransitionPreview();
                playhead = 0f;
                syncInspectorFromDoc(false);
            }
            case "tl:start" -> {
                playing = false;
                clearTransitionPreview();
                playhead = 0f;
                syncInspectorFromDoc(false);
            }
            case "tl:end" -> {
                playing = false;
                clearTransitionPreview();
                playhead = DOC.endTick;
                syncInspectorFromDoc(false);
            }
            case "tl:prev" -> {
                playing = false;
                clearTransitionPreview();
                playhead = Math.max(0f, Math.round(playhead) - 1);
                syncInspectorFromDoc(false);
            }
            case "tl:next" -> {
                playing = false;
                clearTransitionPreview();
                playhead = Math.round(playhead) + 1;
                syncInspectorFromDoc(false);
            }
            case "tl:speed" -> {
                float[] speeds = {0.25f, 0.5f, 1.0f, 1.5f, 2.0f};
                int next = 0;
                for (int i = 0; i < speeds.length; i++) {
                    if (Math.abs(speeds[i] - playbackSpeed) < 0.05f) {
                        next = (i + 1) % speeds.length;
                        break;
                    }
                }
                playbackSpeed = speeds[next];
            }
            case "tl:zoom_in" -> pxPerTick = Math.min(28f, pxPerTick + 2f);
            case "tl:zoom_out" -> pxPerTick = Math.max(2.5f, pxPerTick - 2f);
            case "tl:del_sel" -> deleteSelectedKeys();
            case "act:test_world" -> {
                boolean next = !testMenuOpen;
                closeAllPopups();
                testMenuOpen = next;
            }
            case "act:stop_world" -> {
                if (ModList.get().isLoaded("playeranimator")) {
                    PlayerAnimBridge.stopOnLocalPlayer();
                    if (Minecraft.getInstance().getConnection() != null) {
                        ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.LIST, "$anim_stop_all", ""));
                    }
                    ClientToasts.push(Messages.toast("studio.anim.stopped_world"));
                } else {
                    ClientToasts.push(Messages.toast("studio.anim.need_pa"));
                }
            }
            case "act:insert_code" -> insertSnippetIntoScript();
            default -> {
            }
        }
    }

    private static void confirmCreateNew() {
        String ns = newNsField.value().strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "");
        String nm = newNameField.value().strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "");
        if (ns.isEmpty()) ns = "scriptcraft";
        if (nm.endsWith(".json")) nm = nm.substring(0, nm.length() - 5);
        if (nm.isEmpty()) nm = "new_anim";

        DOC.pushUndo();
        DOC.clearTracks();
        DOC.namespace = ns;
        DOC.fileName = nm;
        DOC.displayName = nm;
        DOC.beginTick = 0;
        DOC.endTick = 40;
        DOC.stopTick = 45;
        DOC.loopMode = LoopMode.ONCE;
        DOC.looped = false;
        DOC.returnTick = 0;
        DOC.loopBlendTicks = 0;
        DOC.easingBefore = true;
        DOC.nextAnimation = "";
        DOC.transitionTicks = 6;
        DOC.torsoParenting = false;
        DOC.dynamicHitbox = false;
        DOC.uuid = java.util.UUID.randomUUID();
        DOC.markSaved();
        playhead = 0f;
        playing = false;
        clearTransitionPreview();
        selectedKeys.clear();
        newModal = false;
        activeFieldIdx = -1;
        syncInspectorFromDoc(true);
    }

    private static void confirmRename() {
        String ns = renameNsField.value().strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "");
        String nm = renameNameField.value().strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "");
        if (ns.isEmpty()) ns = "scriptcraft";
        if (nm.endsWith(".json")) nm = nm.substring(0, nm.length() - 5);
        if (nm.isEmpty()) nm = DOC.fileName;

        String oldRel = DOC.serverRelPath();
        boolean changed = !ns.equals(DOC.namespace) || !nm.equals(DOC.fileName);
        DOC.pushUndo();
        DOC.namespace = ns;
        DOC.fileName = nm;
        DOC.displayName = nm;
        DOC.touch();
        String newRel = DOC.serverRelPath();

        if (ModList.get().isLoaded("playeranimator")) {
            PlayerAnimBridge.invalidateCache();
            PlayerAnimBridge.cacheDoc(DOC);
        }
        if (Minecraft.getInstance().getConnection() != null) {
            boolean existedOnServer = false;
            for (StudioExplorerPacket.Entry e : serverAnimFiles) {
                if (oldRel.equalsIgnoreCase(e.name())) {
                    existedOnServer = true;
                    break;
                }
            }
            if (changed && existedOnServer) {
                ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.RENAME, oldRel, newRel));
            }
            String json = StudioAnimModel.serialize(DOC);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            StudioExplorerPacket.sendWriteFileToServer(newRel, "$anim_save", bytes);
            DOC.markSaved();
            requestServerFiles();
        }
        renameModal = false;
        activeFieldIdx = -1;
        syncInspectorFromDoc(true);
        ClientToasts.push(tr("§aАнимация переименована: §f" + DOC.fullId(), "§aAnimation renamed: §f" + DOC.fullId()));
    }

    private static void runWorldTest(boolean forAll, boolean withArms) {
        if (!ModList.get().isLoaded("playeranimator")) {
            ClientToasts.push(Messages.toast("studio.anim.need_pa"));
            return;
        }
        commitActiveField();
        PlayerAnimBridge.playInMemoryOnLocalPlayer(DOC, withArms, playbackSpeed);
        if (forAll && Minecraft.getInstance().getConnection() != null) {
            int viewMode = withArms ? com.scriptcraft.network.PlayerAnimPacket.VIEW_ALL
                    : com.scriptcraft.network.PlayerAnimPacket.VIEW_THIRD_PERSON;
            String json = StudioAnimModel.serialize(DOC);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            String extra = "$anim_test:" + viewMode + ":" + String.format(Locale.ROOT, "%.2f", playbackSpeed);
            StudioExplorerPacket.sendWriteFileToServer(DOC.serverRelPath(), extra, bytes);
            DOC.markSaved();
            ClientToasts.push(tr("§aТест для всех (" + (withArms ? "с руками" : "без рук") + "): §f" + DOC.fullId(),
                    "§aPlaying for all (" + (withArms ? "with 1P arms" : "no 1P arms") + "): §f" + DOC.fullId()));
        } else {
            ClientToasts.push(tr("§aТест для себя (" + (withArms ? "с руками" : "без рук") + "): §f" + DOC.fullId(),
                    "§aPlaying for self (" + (withArms ? "with 1P arms" : "no 1P arms") + "): §f" + DOC.fullId()));
        }
    }

    private static void insertSnippetIntoScript() {
        String line = "play animation \"" + DOC.fullId() + "\" on player for all players first person";
        Minecraft mc = Minecraft.getInstance();
        if (mc.keyboardHandler != null) {
            mc.keyboardHandler.setClipboard(line);
        }
        ScriptDocument target = StudioSession.lastScriptTab != null ? StudioSession.docs.get(StudioSession.lastScriptTab) : null;
        if (target != null && target.loaded && !target.genericFile && !target.isImage) {
            target.insert(line);
            StudioSession.active = target.name;
            ClientToasts.push(Messages.toast("studio.anim.inserted_code", target.name));
        } else {
            ClientToasts.push(Messages.toast("studio.anim.copied_code", line));
        }
    }

    private static Channel[] activeJointChannels() {
        return switch (toolMode) {
            case ROTATE -> new Channel[]{Channel.ROT_X, Channel.ROT_Y, Channel.ROT_Z};
            case MOVE -> new Channel[]{Channel.POS_X, Channel.POS_Y, Channel.POS_Z};
            case SCALE -> new Channel[]{Channel.SCALE_X, Channel.SCALE_Y, Channel.SCALE_Z};
            case PIVOT -> new Channel[]{Channel.PIVOT_X, Channel.PIVOT_Y, Channel.PIVOT_Z};
        };
    }

    private static void applyPivotPreset(BoneId bone, String preset) {
        DOC.pushUndo();
        int t = Math.round(playhead);
        float px = 0f, py = 0f, pz = 0f;
        if (bone == BoneId.BODY) {
            switch (preset) {
                case "feet" -> py = -11.2f; // 0.7 * 16 = 11.2 px ниже пояса -> пол (ступни)
                case "chest" -> py = 7.0f;
                default -> py = 0f;
            }
        } else if (bone == BoneId.HEAD) {
            switch (preset) {
                case "mid" -> py = 4.0f;
                case "end" -> py = 8.0f;
                default -> py = 0f;
            }
        } else {
            switch (preset) {
                case "mid" -> py = -6.0f;
                case "end" -> py = -12.0f;
                default -> py = 0f;
            }
        }
        DOC.putKeyInteractive(bone, Channel.PIVOT_X, t, px, explicitEaseForInteractiveEdit(bone, Channel.PIVOT_X, t));
        DOC.putKeyInteractive(bone, Channel.PIVOT_Y, t, py, explicitEaseForInteractiveEdit(bone, Channel.PIVOT_Y, t));
        DOC.putKeyInteractive(bone, Channel.PIVOT_Z, t, pz, explicitEaseForInteractiveEdit(bone, Channel.PIVOT_Z, t));
        syncInspectorFromDoc(true);
    }

    private static void startGizmoDrag(int mx, int my, int handleIdx) {
        DOC.pushUndo();
        dragKind = DragKind.GIZMO_POSE;
        dragStartX = mx;
        dragStartY = my;
        dragGizmoHandle = handleIdx;

        // Ручки 3 (B = BEND_ANG) и 4 (D = BEND_DIR) работают напрямую независимо от режима Rotate/Move/Scale!
        if (handleIdx == 3 || handleIdx == 4) {
            dragInitA = DOC.eval(selectedBone, Channel.BEND_ANG, playhead);
            dragInitB = DOC.eval(selectedBone, Channel.BEND_DIR, playhead);
            // Проецируем вдоль самой нарисованной стрелки B или D, чтобы мышь тянула строго вдоль стрелки!
            int bi = handleIdx - 3;
            float vx = bendTipX[bi] - bendOriginX;
            float vy = bendTipY[bi] - bendOriginY;
            float len = Math.max(1f, (float) Math.hypot(vx, vy));
            dragJacX[handleIdx] = vx / len;
            dragJacY[handleIdx] = vy / len;
            return;
        }

        Channel[] chs = activeJointChannels();
        dragInitA = DOC.eval(selectedBone, chs[0], playhead);
        dragInitB = DOC.eval(selectedBone, chs[1], playhead);
        dragInitC = DOC.eval(selectedBone, chs[2], playhead);

        if (toolMode == ToolMode.SCALE) {
            for (int i = 0; i < 3; i++) {
                float vx = gizmoTipX[i] - gizmoOriginX;
                float vy = gizmoTipY[i] - gizmoOriginY;
                float len = Math.max(1f, (float) Math.hypot(vx, vy));
                dragJacX[i] = vx / len;
                dragJacY[i] = vy / len;
            }
            return;
        }

        boolean useTip = toolMode == ToolMode.ROTATE;
        for (int i = 0; i < 3; i++) {
            Channel ch = chs[i];
            float eps = ch.angle ? 2.0f : 1.0f;
            Vector4f p0 = evalBoneFeatureScreen(lastEntityToScreen, selectedBone, selectedBone, ch, 0f, useTip);
            Vector4f p1 = evalBoneFeatureScreen(lastEntityToScreen, selectedBone, selectedBone, ch, eps, useTip);
            dragJacX[i] = (p1.x - p0.x) / eps;
            dragJacY[i] = (p1.y - p0.y) / eps;
        }
    }

    private static void applyGizmoDrag(int mx, int my) {
        int tick = Math.round(playhead);
        float fine = Screen.hasShiftDown() ? 0.25f : 1.0f;
        float dx = (mx - dragStartX) * fine;
        float dy = (my - dragStartY) * fine;

        if (dragGizmoHandle == 3 && selectedBone.bendable) {
            float along = dx * dragJacX[3] + dy * dragJacY[3];
            putKeyWithAutoHold(selectedBone, Channel.BEND_ANG, tick, dragInitA + along * 1.15f,
                    explicitEaseForInteractiveEdit(selectedBone, Channel.BEND_ANG, tick));
            syncInspectorFromDoc(true);
            return;
        }
        if (dragGizmoHandle == 4 && selectedBone.bendable) {
            float along = dx * dragJacX[4] + dy * dragJacY[4];
            putKeyWithAutoHold(selectedBone, Channel.BEND_DIR, tick, dragInitB + along * 1.4f,
                    explicitEaseForInteractiveEdit(selectedBone, Channel.BEND_DIR, tick));
            syncInspectorFromDoc(true);
            return;
        }

        Channel[] chs = activeJointChannels();
        float[] inits = {dragInitA, dragInitB, dragInitC};

        if (toolMode == ToolMode.SCALE) {
            if (dragGizmoHandle >= 0 && dragGizmoHandle < 3) {
                int a = dragGizmoHandle;
                float along = dx * dragJacX[a] + dy * dragJacY[a];
                putKeyWithAutoHold(selectedBone, chs[a], tick, inits[a] + along * 0.015f,
                        explicitEaseForInteractiveEdit(selectedBone, chs[a], tick));
            } else {
                // Свободное перетаскивание в режиме Scale — равномерное масштабирование всех 3 осей!
                float delta = (dx - dy) * 0.012f;
                for (int a = 0; a < 3; a++) {
                    putKeyWithAutoHold(selectedBone, chs[a], tick, inits[a] + delta,
                            explicitEaseForInteractiveEdit(selectedBone, chs[a], tick));
                }
            }
            syncInspectorFromDoc(true);
            return;
        }

        if (dragGizmoHandle >= 0 && dragGizmoHandle < 3) {
            int a = dragGizmoHandle;
            float jx = dragJacX[a];
            float jy = dragJacY[a];
            float normSq = jx * jx + jy * jy;
            float deltaParam;
            if (normSq > 0.04f) {
                deltaParam = (dx * jx + dy * jy) / normSq;
            } else {
                // Если ось смотрит прямо в камеру — тянем вдоль визуальной стрелки Гизмо!
                float gx = gizmoTipX[a] - gizmoOriginX;
                float gy = gizmoTipY[a] - gizmoOriginY;
                float gl = Math.max(1f, (float) Math.hypot(gx, gy));
                float along = (dx * gx + dy * gy) / gl;
                // В Move/Pivot синяя стрелка Z направлена вперёд (-POS_Z), поэтому +along уменьшает Z
                float sign = ((toolMode == ToolMode.MOVE || toolMode == ToolMode.PIVOT) && a == 2) ? -1f : 1f;
                deltaParam = along * sign * (chs[a].angle ? 1.1f : 0.14f);
            }
            putKeyWithAutoHold(selectedBone, chs[a], tick, inits[a] + deltaParam,
                    explicitEaseForInteractiveEdit(selectedBone, chs[a], tick));
            syncInspectorFromDoc(true);
            return;
        }

        if (toolMode == ToolMode.MOVE || toolMode == ToolMode.PIVOT) {
            int horzIdx = (dragJacX[0] * dragJacX[0] + dragJacY[0] * dragJacY[0])
                    >= (dragJacX[2] * dragJacX[2] + dragJacY[2] * dragJacY[2]) ? 0 : 2;
            float[] d = solve2x2(dragJacX[horzIdx], dragJacY[horzIdx], dragJacX[1], dragJacY[1], dx, dy, 0.08f);
            putKeyWithAutoHold(selectedBone, chs[horzIdx], tick, inits[horzIdx] + d[0],
                    explicitEaseForInteractiveEdit(selectedBone, chs[horzIdx], tick));
            putKeyWithAutoHold(selectedBone, chs[1], tick, dragInitB + d[1],
                    explicitEaseForInteractiveEdit(selectedBone, chs[1], tick));
        } else {
            float[] d = solve2x2(dragJacX[0], dragJacY[0], dragJacX[2], dragJacY[2], dx, dy, 0.65f);
            putKeyWithAutoHold(selectedBone, Channel.ROT_X, tick, dragInitA + d[0],
                    explicitEaseForInteractiveEdit(selectedBone, Channel.ROT_X, tick));
            putKeyWithAutoHold(selectedBone, Channel.ROT_Z, tick, dragInitC + d[1],
                    explicitEaseForInteractiveEdit(selectedBone, Channel.ROT_Z, tick));
        }
        syncInspectorFromDoc(true);
    }

    private static float[] solve2x2(float ax, float ay, float bx, float by, float dx, float dy, float fallbackScale) {
        float det = ax * by - ay * bx;
        if (Math.abs(det) > 0.08f) {
            float da = (dx * by - dy * bx) / det;
            float db = (ax * dy - ay * dx) / det;
            return new float[]{clampFloat(da, -360f, 360f), clampFloat(db, -360f, 360f)};
        }
        float na = ax * ax + ay * ay;
        float nb = bx * bx + by * by;
        float da = na > 0.04f ? (dx * ax + dy * ay) / na : dy * fallbackScale;
        float db = nb > 0.04f ? (dx * bx + dy * by) / nb : dx * fallbackScale;
        return new float[]{da, db};
    }

    private static void commitActiveField() {
        if (activeFieldIdx < 0) return;
        if (activeFieldIdx < channelFields.length) {
            Channel ch = Channel.values()[activeFieldIdx];
            if (!selectedBone.bendable && ch.isBend()) return;
            Float val = parseFloatSafe(channelFields[activeFieldIdx].value());
            if (val != null) {
                int t = Math.round(playhead);
                float cur = DOC.eval(selectedBone, ch, playhead);
                if (Math.abs(val - cur) > 0.001f || !DOC.track(selectedBone, ch).containsKey(t)) {
                    DOC.pushUndo();
                    putKeyWithAutoHold(selectedBone, ch, t, val,
                            explicitEaseForInteractiveEdit(selectedBone, ch, t));
                }
            }
        } else if (activeFieldIdx == FLD_END) {
            Integer v = parseIntSafe(endTickField.value());
            if (v != null && v >= 1) {
                DOC.pushUndo();
                int fadeSpan = Math.max(2, DOC.stopTick - DOC.endTick);
                DOC.endTick = Math.min(2400, v);
                DOC.stopTick = DOC.endTick + fadeSpan;
                if (DOC.loopMode == LoopMode.HOLD_LAST) {
                    DOC.returnTick = DOC.endTick;
                }
                DOC.touch();
            }
        } else if (activeFieldIdx == FLD_FADE) {
            Integer v = parseIntSafe(fadeField.value());
            if (v != null && v >= 0) {
                DOC.pushUndo();
                DOC.beginTick = Math.min(100, v);
                DOC.stopTick = DOC.endTick + Math.max(1, DOC.beginTick);
                DOC.touch();
            }
        } else if (activeFieldIdx == FLD_RET) {
            Integer v = parseIntSafe(returnTickField.value());
            if (v != null && v >= 0) {
                DOC.pushUndo();
                DOC.returnTick = Math.min(DOC.endTick, v);
                DOC.touch();
            }
        } else if (activeFieldIdx == FLD_LOOP_BLEND) {
            Integer v = parseIntSafe(loopBlendField.value());
            if (v != null && v >= 0) {
                DOC.pushUndo();
                DOC.loopBlendTicks = Math.min(100, v);
                DOC.touch();
            }
        } else if (activeFieldIdx == FLD_TRANS) {
            Integer v = parseIntSafe(transitionTicksField.value());
            if (v != null && v >= 0) {
                DOC.pushUndo();
                DOC.transitionTicks = Math.min(200, v);
                DOC.touch();
            }
        }
        syncInspectorFromDoc(true);
    }

    private static void syncInspectorFromDoc(boolean force) {
        if (!force && lastInspectorSyncVer == DOC.version()
                && Math.abs(lastInspectorSyncTick - playhead) < 0.002f
                && lastInspectorSyncBone == selectedBone) {
            return;
        }
        lastInspectorSyncVer = DOC.version();
        lastInspectorSyncTick = playhead;
        lastInspectorSyncBone = selectedBone;

        for (int i = 0; i < channelFields.length; i++) {
            if (activeFieldIdx == i) continue;
            Channel ch = Channel.values()[i];
            channelFields[i].setValue(formatChannelNum(ch, DOC.eval(selectedBone, ch, playhead)));
        }
        if (activeFieldIdx != FLD_END) endTickField.setValue(Integer.toString(DOC.endTick));
        if (activeFieldIdx != FLD_FADE) fadeField.setValue(Integer.toString(DOC.beginTick));
        if (activeFieldIdx != FLD_RET) returnTickField.setValue(Integer.toString(DOC.returnTick));
        if (activeFieldIdx != FLD_LOOP_BLEND) loopBlendField.setValue(Integer.toString(DOC.loopBlendTicks));
        if (activeFieldIdx != FLD_TRANS) transitionTicksField.setValue(Integer.toString(DOC.transitionTicks));
    }

    private static void togglePlay() {
        playing = !playing;
        clearTransitionPreview();
        lastPlayNano = System.nanoTime();
        if (playing && playhead >= DOC.endTick) {
            playhead = 0f;
        }
    }

    private static void resetCamera() {
        if (firstPersonPreview) {
            fpYaw = 0f;
            fpPitch = 20f;
        } else {
            camYaw = 26f;
            camPitch = 16f;
            camZoom = 1.0f;
            camPanX = 0f;
            camPanY = 0f;
        }
    }

    private static EaseCurve currentInspectedEase() {
        if (!selectedKeys.isEmpty()) {
            for (KeyRef r : selectedKeys) {
                KeyPoint kp = DOC.track(r.bone(), r.channel()).get(r.tick());
                if (kp != null) return kp.ease();
            }
        }
        int curTick = Math.round(playhead);
        for (Channel ch : Channel.values()) {
            KeyPoint kp = DOC.track(selectedBone, ch).get(curTick);
            if (kp != null) return kp.ease();
        }
        if (pendingEase != null && pendingEaseTick == curTick) {
            return pendingEase;
        }
        return EaseCurve.INOUTSINE;
    }

    private static EaseCurve explicitEaseForInteractiveEdit(BoneId bone, Channel ch, int tick) {
        if (DOC.track(bone, ch).containsKey(tick)) {
            return null; // сохраняем собственный Easing уже существующего кадра
        }
        if (pendingEase != null && pendingEaseTick == tick) {
            return pendingEase;
        }
        return EaseCurve.INOUTSINE;
    }

    private static void insertEmptyKeyframeForBone(BoneId bone, int tick) {
        DOC.pushUndo();
        int t = Math.max(0, tick);
        selectedKeys.clear();
        Channel[] base = activeJointChannels();
        for (Channel ch : base) {
            float curVal = DOC.eval(bone, ch, t);
            DOC.putKeyInteractive(bone, ch, t, curVal, explicitEaseForInteractiveEdit(bone, ch, t));
            selectedKeys.add(new KeyRef(bone, ch, t));
        }
        for (Channel ch : Channel.values()) {
            if (!bone.bendable && ch.isBend()) continue;
            if (DOC.hasKeys(bone, ch) && !DOC.track(bone, ch).containsKey(t)) {
                float curVal = DOC.eval(bone, ch, t);
                DOC.putKeyInteractive(bone, ch, t, curVal, explicitEaseForInteractiveEdit(bone, ch, t));
                selectedKeys.add(new KeyRef(bone, ch, t));
            }
        }
        syncInspectorFromDoc(true);
    }

    private static void insertKeyframesForBone(BoneId bone) {
        insertEmptyKeyframeForBone(bone, Math.round(playhead));
    }

    private static void resetBoneAtPlayhead(BoneId bone) {
        DOC.pushUndo();
        int t = Math.round(playhead);
        for (Channel ch : Channel.values()) {
            if (DOC.hasKeys(bone, ch)) {
                DOC.putKeyInteractive(bone, ch, t, ch.defaultValue(), explicitEaseForInteractiveEdit(bone, ch, t));
            }
        }
        syncInspectorFromDoc(true);
    }

    private static void deleteSelectedKeys() {
        DOC.pushUndo();
        if (!selectedKeys.isEmpty()) {
            for (KeyRef r : selectedKeys) {
                DOC.removeKey(r.bone(), r.channel(), r.tick());
            }
            selectedKeys.clear();
        } else {
            int t = Math.round(playhead);
            for (Channel ch : Channel.values()) {
                DOC.removeKey(selectedBone, ch, t);
            }
        }
        syncInspectorFromDoc(true);
    }

    /**
     * Записывает ключ в {@code (bone, ch)} на {@code tick} с поддержкой режима «Авто-кадры» ({@link #autoHoldKeys}):
     * 1) Если на сцене уже есть предыдущий ключевой тик {@code anchorTick < tick} (например, от глобальной кости BODY/TORSO),
     *    а у редактируемого канала между {@code anchorTick} и {@code tick} не было ключа — автоматически ставит пустой
     *    удерживающий кадр на {@code anchorTick}, чтобы конечность начинала движение ровно с него, а не с 0-го тика;
     * 2) Если редактируется глобальная кость ({@code BODY} или {@code TORSO}) на {@code tick > 0}, автоматически
     *    протягивает неизменяемый удерживающий кадр на {@code tick} всем остальным анимированным конечностям,
     *    чтобы их позы оставались зафиксированными до следующего движения.
     */
    private static void putKeyWithAutoHold(BoneId bone, Channel ch, int tick, float value, EaseCurve ease) {
        int clampedTick = Math.max(0, tick);
        if (autoHoldKeys && clampedTick > 0) {
            int anchorTick = findPrevGlobalKeyTick(clampedTick);
            var map = DOC.track(bone, ch);
            Integer lastBefore = map.lowerKey(clampedTick);
            if (anchorTick > 0 && (lastBefore == null || lastBefore < anchorTick) && !map.containsKey(clampedTick)) {
                float holdVal = DOC.eval(bone, ch, anchorTick);
                DOC.putKeyInteractive(bone, ch, anchorTick, holdVal, EaseCurve.LINEAR);
            }
            if (bone == BoneId.BODY || bone == BoneId.TORSO) {
                for (BoneId other : BoneId.values()) {
                    if (other == bone) continue;
                    for (Channel och : Channel.values()) {
                        if (!other.bendable && och.isBend()) continue;
                        var omap = DOC.track(other, och);
                        if (omap.isEmpty() || omap.containsKey(clampedTick)) continue;
                        Integer prevK = omap.lowerKey(clampedTick);
                        Integer nextK = omap.higherKey(clampedTick);
                        if (prevK != null && nextK == null) {
                            float holdVal = DOC.eval(other, och, clampedTick);
                            DOC.putKey(other, och, clampedTick, holdVal, EaseCurve.LINEAR);
                        }
                    }
                }
            }
        }
        DOC.putKeyInteractive(bone, ch, clampedTick, value, ease);
    }

    private static int findPrevGlobalKeyTick(int beforeTick) {
        int best = 0;
        for (BoneId b : BoneId.values()) {
            for (Channel ch : Channel.values()) {
                Integer k = DOC.track(b, ch).lowerKey(beforeTick);
                if (k != null && k > best) {
                    best = k;
                }
            }
        }
        return best;
    }

    private static void selectAllKeyframes() {
        selectedKeys.clear();
        for (BoneId b : BoneId.values()) {
            for (Channel ch : Channel.values()) {
                for (int t : DOC.track(b, ch).keySet()) {
                    selectedKeys.add(new KeyRef(b, ch, t));
                }
            }
        }
    }

    private static void copyKeyframes(boolean allBones) {
        keyClipboard.clear();
        if (!selectedKeys.isEmpty() && !allBones) {
            int minTick = Integer.MAX_VALUE;
            for (KeyRef r : selectedKeys) minTick = Math.min(minTick, r.tick());
            for (KeyRef r : selectedKeys) {
                KeyPoint kp = DOC.track(r.bone(), r.channel()).get(r.tick());
                if (kp != null) {
                    keyClipboard.add(new CopiedKey(r.bone(), r.channel(), r.tick() - minTick, kp.value(), kp.ease()));
                }
            }
        } else {
            int t = Math.round(playhead);
            BoneId[] scope = allBones ? BoneId.values() : new BoneId[]{selectedBone};
            for (BoneId b : scope) {
                for (Channel ch : Channel.values()) {
                    if (!b.bendable && ch.isBend()) continue;
                    if (DOC.hasKeys(b, ch)) {
                        KeyPoint kp = DOC.track(b, ch).get(t);
                        EaseCurve ec = kp != null ? kp.ease() : EaseCurve.INOUTSINE;
                        keyClipboard.add(new CopiedKey(b, ch, 0, DOC.eval(b, ch, t), ec));
                    }
                }
            }
        }
        ClientToasts.push(Messages.toast("studio.copied"));
    }

    private static void pasteKeyframes(boolean mirror) {
        if (keyClipboard.isEmpty()) return;
        DOC.pushUndo();
        int baseTick = Math.round(playhead);
        selectedKeys.clear();

        // Если в буфере кадры ровно одной кости — вставляем их прямо в текущую выбранную кость (удобный перенос на другую конечность!)
        BoneId singleSrc = null;
        boolean multipleBones = false;
        for (CopiedKey ck : keyClipboard) {
            if (singleSrc == null) singleSrc = ck.bone;
            else if (singleSrc != ck.bone) {
                multipleBones = true;
                break;
            }
        }
        for (CopiedKey ck : keyClipboard) {
            BoneId dstBone = !multipleBones ? selectedBone : (mirror ? mirrorBonePartner(ck.bone) : ck.bone);
            if (!dstBone.bendable && ck.ch.isBend()) continue;
            float val = mirror ? ck.value * mirrorChannelSign(ck.ch) : ck.value;
            int nt = Math.max(0, baseTick + ck.relTick);
            DOC.putKey(dstBone, ck.ch, nt, val, ck.ease);
            selectedKeys.add(new KeyRef(dstBone, ck.ch, nt));
        }
        syncInspectorFromDoc(true);
        if (!multipleBones && singleSrc != null && singleSrc != selectedBone) {
            ClientToasts.push(tr("§aВставлено в кость: §f" + Messages.get(selectedBone.langKey) + (mirror ? " (зеркально)" : ""),
                    "§aPasted to bone: §f" + Messages.get(selectedBone.langKey) + (mirror ? " (mirrored)" : "")));
        }
    }

    private static void copySelectedToBone(BoneId target, boolean mirror) {
        List<CopiedKey> src = new ArrayList<>();
        if (!selectedKeys.isEmpty()) {
            for (KeyRef r : selectedKeys) {
                KeyPoint kp = DOC.track(r.bone(), r.channel()).get(r.tick());
                if (kp != null) {
                    src.add(new CopiedKey(r.bone(), r.channel(), r.tick(), kp.value(), kp.ease()));
                }
            }
        } else {
            int t = Math.round(playhead);
            for (Channel ch : Channel.values()) {
                if (!selectedBone.bendable && ch.isBend()) continue;
                if (DOC.hasKeys(selectedBone, ch)) {
                    KeyPoint kp = DOC.track(selectedBone, ch).get(t);
                    EaseCurve ec = kp != null ? kp.ease() : EaseCurve.INOUTSINE;
                    src.add(new CopiedKey(selectedBone, ch, t, DOC.eval(selectedBone, ch, t), ec));
                }
            }
        }
        if (src.isEmpty()) {
            ClientToasts.push(tr("§eНет кадров для копирования", "§eNo keyframes to copy"));
            return;
        }
        DOC.pushUndo();
        selectedKeys.clear();
        for (CopiedKey ck : src) {
            if (!target.bendable && ck.ch.isBend()) continue;
            float val = mirror ? ck.value * mirrorChannelSign(ck.ch) : ck.value;
            DOC.putKey(target, ck.ch, ck.relTick, val, ck.ease);
            selectedKeys.add(new KeyRef(target, ck.ch, ck.relTick));
        }
        selectedBone = target;
        syncInspectorFromDoc(true);
        ClientToasts.push(tr("§aКадры перенесены в §f" + Messages.get(target.langKey) + (mirror ? " (зеркально)" : ""),
                "§aKeyframes copied to §f" + Messages.get(target.langKey) + (mirror ? " (mirrored)" : "")));
    }

    private static BoneId mirrorBonePartner(BoneId b) {
        return switch (b) {
            case RIGHT_ARM -> BoneId.LEFT_ARM;
            case LEFT_ARM -> BoneId.RIGHT_ARM;
            case RIGHT_LEG -> BoneId.LEFT_LEG;
            case LEFT_LEG -> BoneId.RIGHT_LEG;
            case RIGHT_ITEM -> BoneId.LEFT_ITEM;
            case LEFT_ITEM -> BoneId.RIGHT_ITEM;
            default -> b;
        };
    }

    private static float mirrorChannelSign(Channel ch) {
        return switch (ch) {
            case ROT_Y, ROT_Z, POS_X, BEND_DIR, PIVOT_X -> -1f;
            default -> 1f;
        };
    }

    private static void updateMarqueeSelection() {
        int x0 = Math.min(dragStartX, dragCurX);
        int x1 = Math.max(dragStartX, dragCurX);
        int y0 = Math.min(dragStartY, dragCurY);
        int y1 = Math.max(dragStartY, dragCurY);
        if (!Screen.hasShiftDown()) {
            selectedKeys.clear();
        }
        for (DiamondHit hit : diamondHits) {
            if (hit.x >= x0 - 3 && hit.x <= x1 + 3 && hit.y >= y0 - 3 && hit.y <= y1 + 3) {
                if (hit.summaryRow) {
                    for (Channel ch : Channel.values()) {
                        if (DOC.track(hit.ref.bone(), ch).containsKey(hit.ref.tick())) {
                            selectedKeys.add(new KeyRef(hit.ref.bone(), ch, hit.ref.tick()));
                        }
                    }
                } else {
                    selectedKeys.add(hit.ref);
                }
            }
        }
    }

    private static DiamondHit findDiamondAt(int mx, int my) {
        DiamondHit best = null;
        int bestDist = 7;
        for (DiamondHit h : diamondHits) {
            int d = Math.abs(mx - h.x) + Math.abs(my - h.y);
            if (d <= bestDist) {
                bestDist = d;
                best = h;
            }
        }
        return best;
    }

    // =========================================================================
    //  УТИЛИТЫ РЕНДЕРА
    // =========================================================================

    private static void drawSmoothLine(GuiGraphics g, float x0, float y0, float x1, float y1, float width, int argb) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.05f) return;
        float halfW = width * 0.5f;
        float nx = (-dy / len) * halfW;
        float ny = (dx / len) * halfW;

        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int gr = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;

        Matrix4f pose = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        vc.vertex(pose, x0 - nx, y0 - ny, 0f).color(r, gr, b, a).endVertex();
        vc.vertex(pose, x0 + nx, y0 + ny, 0f).color(r, gr, b, a).endVertex();
        vc.vertex(pose, x1 + nx, y1 + ny, 0f).color(r, gr, b, a).endVertex();
        vc.vertex(pose, x1 - nx, y1 - ny, 0f).color(r, gr, b, a).endVertex();
    }

    private static void drawMiniScrollbar(GuiGraphics g, int x, int y, int h, int scroll, int maxScroll) {
        if (maxScroll <= 0 || h < 12) return;
        g.fill(x, y, x + 2, y + h, 0x332B364A);
        int thumbH = Math.max(10, Math.round(h * (h / (float) (h + maxScroll))));
        int track = Math.max(1, h - thumbH);
        int thumbY = y + Math.round((scroll / (float) maxScroll) * track);
        g.fill(x, thumbY, x + 2, thumbY + thumbH, 0xAA8A96AA);
    }

    private static int drawClippedBtn(GuiGraphics g, Font font, int mx, int my, int x, int y, int w, int h,
                                      String label, String id, String tipText, boolean active, int accentCol,
                                      int clipTop, int clipBottom) {
        int visTop = Math.max(clipTop, y);
        int visBot = Math.min(clipBottom, y + h);
        boolean hot = visBot > visTop && hover(mx, my, x, visTop, w, visBot - visTop);
        int bg = active ? 0xFF23344E : (hot ? ROW_HOT : ROW);
        int brd = active ? accentCol : (hot ? EDGE_HOT : EDGE);
        g.fill(x, y, x + w, y + h, bg);
        border(g, x, y, w, h, brd);
        String s = trim(font, label, Math.max(6, w - 4));
        g.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - 8) / 2,
                active ? accentCol : (hot ? 0xFFFFFFFF : TEXT), false);
        if (visBot > visTop) {
            btns.add(new BtnHit(x, visTop, w, visBot - visTop, id, tipText, currentLayerTag));
            if (hot && tipText != null) {
                hoverTip = tipText;
                hoverTipX = mx + 6;
                hoverTipY = my + 16;
            }
        }
        return x + w;
    }

    private static int tickToX(int tick) {
        return Math.round(tlTrackX + tick * pxPerTick - timelineScrollX);
    }

    private static int xToTick(int screenX) {
        return Math.max(0, Math.round((screenX - tlTrackX + timelineScrollX) / pxPerTick));
    }

    private static int drawBtn(GuiGraphics g, Font font, int mx, int my, int x, int y, int w, int h,
                               String label, String id, String tipText, boolean active, int accentCol) {
        boolean hot = hover(mx, my, x, y, w, h);
        float r = Math.min(4.0f, h * 0.35f);
        int bg1 = active ? 0xFF263B5A : (hot ? 0xFF213048 : 0xFF151E2E);
        int bg2 = active ? 0xFF1B2B44 : (hot ? 0xFF172235 : 0xFF0F1622);
        int brd = active ? accentCol : (hot ? EDGE_HOT : EDGE);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, r, bg1, bg2, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, brd, EDGE);
        String s = trim(font, label, Math.max(6, w - 4));
        g.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - 8) / 2,
                active ? accentCol : (hot ? 0xFFFFFFFF : TEXT), false);
        btns.add(new BtnHit(x, y, w, h, id, tipText, currentLayerTag));
        if (hot && tipText != null) {
            hoverTip = tipText;
            hoverTipX = mx + 6;
            hoverTipY = my + 16;
        }
        return x + w;
    }

    private static float distToSegment(float px, float py, float x0, float y0, float x1, float y1) {
        float vx = x1 - x0, vy = y1 - y0;
        float wx = px - x0, wy = py - y0;
        float c1 = vx * wx + vy * wy;
        if (c1 <= 0f) return (float) Math.hypot(px - x0, py - y0);
        float c2 = vx * vx + vy * vy;
        if (c2 <= c1) return (float) Math.hypot(px - x1, py - y1);
        float b = c1 / c2;
        return (float) Math.hypot(px - (x0 + b * vx), py - (y0 + b * vy));
    }

    private static int clampInt(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    private static float clampFloat(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    private static String formatChannelNum(Channel ch, float v) {
        if (ch != null && ch.isScale()) {
            int hundredths = Math.round(v * 100f);
            if (hundredths % 100 == 0) return Integer.toString(hundredths / 100);
            if (hundredths % 10 == 0) {
                int abs = Math.abs(hundredths / 10);
                return (hundredths < 0 ? "-" : "") + (abs / 10) + "." + (abs % 10);
            }
            int abs = Math.abs(hundredths);
            int frac = abs % 100;
            return (hundredths < 0 ? "-" : "") + (abs / 100) + "." + (frac < 10 ? "0" : "") + frac;
        }
        return formatNum(v);
    }

    private static String formatNum(float v) {
        if (Math.abs(v) < 0.005f) return "0";
        int tenths = Math.round(v * 10f);
        if (tenths % 10 == 0) {
            return Integer.toString(tenths / 10);
        }
        int abs = Math.abs(tenths);
        return (tenths < 0 ? "-" : "") + (abs / 10) + "." + (abs % 10);
    }

    private static String formatOneDec(float v) {
        int tenths = Math.round(v * 10f);
        int abs = Math.abs(tenths);
        return (tenths < 0 ? "-" : "") + (abs / 10) + "." + (abs % 10);
    }

    private static String formatSpeed(float s) {
        if (Math.abs(s - 0.25f) < 0.01f) return "0.25x";
        if (Math.abs(s - 0.5f) < 0.01f) return "0.5x";
        if (Math.abs(s - 1.5f) < 0.01f) return "1.5x";
        if (Math.abs(s - 2.0f) < 0.01f) return "2x";
        return "1x";
    }

    private static Float parseFloatSafe(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Float.parseFloat(raw.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseIntSafe(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String trim(Font font, String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(6, maxW - 6)) + "…";
    }

    private static boolean hover(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    private static void border(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
