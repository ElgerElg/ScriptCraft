package com.scriptcraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.ScriptDataPacket;
import com.scriptcraft.network.ScriptDeletePacket;
import com.scriptcraft.network.ScriptReloadPacket;
import com.scriptcraft.network.LogRequestPacket;
import com.scriptcraft.network.ScriptListPacket;
import com.scriptcraft.network.StudioExplorerPacket;
import com.scriptcraft.network.StudioLivePacket;
import com.scriptcraft.script.ScriptLog;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Окно мода на время сессии: главная, журнал и вкладки скриптов сервера.
 * По умолчанию на весь экран. Свернуть оставляет заголовок, закрытие — только кнопкой или Esc;
 * снова открывается тем же биндом. В окне его двигают за заголовок и тянут за края.
 */
@OnlyIn(Dist.CLIENT)
public class StudioScreen extends Screen {
    private static int BG = 0xF210151E;
    private static int SURFACE = 0xF2161D29;
    private static int BAR = 0xF518202D;
    private static int EDGE = 0xFF2B364A;
    private static int EDGE_HOT = 0xFF425474;
    private static int GOLD = 0xFFF0B85B;
    private static int ACCENT = 0xFF58A6FF;
    private static int GREEN = 0xFF4CC38A;
    private static int RED = 0xFFE56B6F;
    private static int TEXT = 0xFFE8EDF5;
    private static int MUTED = 0xFF8A96AA;
    private static int ROW = 0xFF1D2636;
    private static int ROW_HOT = 0xFF27344A;
    private static final int YELLOW = 0x55D2A84B;
    private static final int BLUE = 0x553B7DD8;
    private static final int QUOTE = 0x4438B070;
    private static final int BAR_W = 8;
    private static final int GUTTER_W = 46;
    private static final int LINE_H = 12;
    private static final int TITLE = 24;
    private static final int MENU_H = 17;
    private static final int TOOL_H = 22;

    /** Текущий активный масштаб рендера Studio для GuiGraphicsScissorMixin (1.0 вне рендера Studio). */
    private static float activeRenderScale = 1.0f;

    public static float activeScissorScale() {
        return activeRenderScale;
    }

    public static float studioUiScale() {
        return Math.max(0.20f, Math.min(2.00f, ClientUiSettings.studioScale()));
    }

    private static void syncThemeColors() {
        BG = StudioTheme.bg();
        SURFACE = StudioTheme.surface();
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
        StudioGuiEditor.syncTheme();
        StudioAnimEditor.syncTheme();
        StudioUniversalEditor.syncTheme();
        StudioVariablesEditor.syncTheme();
    }

    private int uiW() {
        float sc = studioUiScale();
        return Math.max(200, Math.round(this.width / sc));
    }

    private int uiH() {
        float sc = studioUiScale();
        return Math.max(120, Math.round(this.height / sc));
    }

    private enum Drag { NONE, MOVE, N, S, E, W, NE, NW, SE, SW, TEXT, GUTTER, JOURNAL, HISTORY_SEL, HIST_HSCROLL, VSCROLL, HSCROLL,
        SIDEBAR_RESIZE, SIDEBAR_VSCROLL, TAB_HSCROLL, TAB_MOVE, EXPLORER_MOVE, EXPLORER_MARQUEE,
        PANEL_MOVE, PANEL_N, PANEL_S, PANEL_E, PANEL_W, PANEL_NE, PANEL_NW, PANEL_SE, PANEL_SW }

    private static final net.minecraft.resources.ResourceLocation STUDIO_ICON =
            new net.minecraft.resources.ResourceLocation("scriptcraft", "textures/gui/studio_icon.png");

    private String menu;
    private boolean catalog;
    private boolean catalogRequested;
    private boolean naming;
    private final StudioTextField nameField = new StudioTextField().filenameFilter(64);
    private boolean gotoOpen;
    private final StudioTextField gotoField = new StudioTextField().digitsOnly(6);
    private final StudioTextField findField = new StudioTextField().maxLength(256);
    private final StudioTextField replaceField = new StudioTextField().maxLength(256);
    private int setColorX, setColorY;
    /** 0 — нет фокуса, 1 — поле "Найти", 2 — поле "Заменить". */
    private int panelFocus;
    private long panelOpenedAt;
    private boolean ctxOpen;
    private int ctxX, ctxY;
    private long ctxOpenedAt;
    private boolean settings;
    private boolean listening;
    private String listeningBind;
    private int hotkeyScroll;
    private int hotkeyMaxScroll;
    private int sidebarScroll;
    private int sidebarMaxScroll;
    private int sbX, sbY, sbW, sbH;
    private int sbScrollTrackX = -1000, sbScrollTrackY, sbScrollTrackH, sbScrollThumbY, sbScrollThumbH, sbScrollGrab;
    private int expPaneX, expPaneW, expListTopY, expListBottomY;
    private final List<ExpDropChip> expDropChips = new ArrayList<>();

    private record ExpDropChip(int x, int y, int w, int h, String targetDir, String label) {
    }

    // --- Browser-style Tab Bar (shrink, smooth wheel scroll, h-slider, drag reorder, MMB close) ---
    private record DocTabHit(int x, int w, String id, int index) {
    }
    private final List<DocTabHit> docTabHits = new ArrayList<>();
    private int tabStripX, tabStripW;
    private float tabScrollTarget = 0f;
    private float tabScrollSmooth = 0f;
    private float tabScrollMax = 0f;
    private int tabHBarX = -1000, tabHBarY, tabHBarW, tabHThumbX, tabHThumbW, tabHGrab;
    private boolean tabDragPending;
    private int tabPressX;
    private String draggingTabId;
    private int draggingTabIdx = -1;
    private int tabDropInsertIdx = -1;
    private int reloadOneBtnX = -1000, reloadOneBtnY, reloadOneBtnW;
    private int setAutoReloadX, setAutoReloadY;
    private int setYellowLintX, setYellowLintY;
    private final StudioScrollBar journalListSb = new StudioScrollBar();
    private final StudioScrollBar journalCodeSb = new StudioScrollBar();
    private final StudioScrollBar bookmarksSb = new StudioScrollBar();
    private final StudioScrollBar hotkeysSb = new StudioScrollBar();
    private final StudioScrollBar histListSb = new StudioScrollBar();
    private final StudioScrollBar histPreviewSb = new StudioScrollBar();
    private final StudioScrollBar acSb = new StudioScrollBar();
    private int pScopeX, pScopeY, pScopeW;
    private int sbToggleX, sbToggleY, sbBackX, sbFwdX, sbNewX, sbMkdirX, sbCutX, sbPasteX, sbRenX, sbDelX, sbBarY;
    /** Режим диалога ввода имени: "file", "mkdir", "rename". */
    private String namingMode = "file";
    private String renameTarget = "";
    private boolean explorerFocused;
    private boolean expDragPending;
    private int expPressX, expPressY;
    private int expMarqueeX1, expMarqueeY1, expMarqueeX2, expMarqueeY2;
    private final java.util.Set<String> expMarqueeBase = new java.util.LinkedHashSet<>();
    private String expPressPath;
    private boolean expPressDir;
    private long lastExpClickMs;
    private String lastExpClickPath = "";
    private long lastTextClickMs;
    private int lastTextClickX, lastTextClickY;
    private int textClickStreak;
    private int prevSelLine = -1, prevSelStart = -1, prevSelEnd = -1;
    private int gutterAnchorRow;
    private boolean expCtxOpen;
    private int expCtxX, expCtxY;
    private long expCtxOpenedAt;
    private String expCtxTarget;
    private boolean expCtxTargetDir;
    private int animBtnX = -1000, animBtnY, animBtnW;
    private int geoBtnX = -1000, geoBtnY, geoBtnW;
    private StudioAutocomplete.Match acMatch;
    private int acSel;
    private long acSelChangedMs;
    private int acScroll;
    private boolean acTouched;
    private int acX, acY, acW, acH;
    private final List<SidebarHit> sidebarHits = new ArrayList<>();
    private final List<BookmarkHit> bookmarkHits = new ArrayList<>();
    private final List<OutlineHit> outlineHits = new ArrayList<>();
    private final List<AssetGroupHit> assetGroupHits = new ArrayList<>();
    private final List<TrashHit> trashHits = new ArrayList<>();
    private final java.util.Set<StudioExplorerHelper.AssetGroup> collapsedAssetGroups = new java.util.LinkedHashSet<>();
    private final StudioTextField expFilterField = new StudioTextField().maxLength(96);
    private boolean expFilterFocused = false;
    private int sbFilterX = -1000, sbFilterY = -1000, sbFilterW = 0, sbFilterClearX = -1000;
    private int sbGridBtnX = -1000, sbLockBtnX = -1000, sbQuickBtnX = -1000, sbHeadY = -1000;
    private int sbTrashClearX = -1000, sbTrashClearY = -1000, sbTrashClearW = 0;
    private int sbActX = -1000;
    private final int[] sbActY = new int[]{-1000, -1000, -1000, -1000};
    private String lockModalPath = null;
    private String lockModalOwnerName = "";
    private int lockModalPerms = 0;
    private boolean lockModalWasLocked = false;
    private int lockModalX, lockModalY, lockModalW, lockModalH;
    private final int[] lockToggleY = new int[4];
    private int lockSaveX, lockSaveY, lockSaveW, lockUnlockX, lockUnlockY, lockUnlockW, lockCancelX, lockCancelY, lockCancelW;
    private String expHoverPath = "";
    private boolean expHoverDir = false;
    private long expHoverSinceMs = 0L;
    private int expHoverAnchorY = 0;
    private int bmDockY = -1000, bmDockH = 0, bmHeadY = -1000, bmAddX = -1000;
    private int bmScroll = 0, bmMaxScroll = 0;
    private int lastRenderMx, lastRenderMy;
    private StudioExplorerPacket.PresenceUpdate lastSentExpPresence;
    private long lastExpPresenceMs;

    private record BookmarkHit(int y, int h, String path, boolean dir, int delX) {
    }

    private record OutlineHit(int y, int h, int line0) {
    }

    private record AssetGroupHit(int y, int h, StudioExplorerHelper.AssetGroup group) {
    }

    private record TrashHit(int y, int h, String id, int restoreX, int purgeX) {
    }
    private final List<PeerHeadHit> peerHeadHits = new ArrayList<>();
    private final List<HotkeyHit> hotkeyHits = new ArrayList<>();
    private int hkResetX, hkResetY, hkResetW;
    private int setAcX, setAcY, setAutoX, setAutoY, setSbLeftX, setSbRightX, setSbY, setLangRuX, setLangEnX, setLangY;
    private int setKeySndX, setKeySndY;
    private int slider3Y, setScale75X, setScale100X, setScale125X;
    private float pendingStudioScale = -1f;
    private int settingsLeftScroll = 0, settingsLeftMaxScroll = 0;
    private final StudioScrollBar settingsLeftSb = new StudioScrollBar();
    private int setLeftAreaX, setLeftAreaY, setLeftAreaW, setLeftAreaH;
    private int themeSelectedSlot = 3; // 0=BG, 1=Panel, 2=Header, 3=Accent, 4=Gold, 5=Text
    private final List<ThemeChipHit> themeChipHits = new ArrayList<>();
    private final List<ThemeSlotHit> themeSlotHits = new ArrayList<>();
    private int themeRgbX, themeRgbW, themeRgbR_Y, themeRgbG_Y, themeRgbB_Y;

    private record ThemeChipHit(int x, int y, int w, int h, StudioTheme.Preset preset) {}
    private record ThemeSlotHit(int x, int y, int w, int h, int slot) {}

    private boolean histDiffMode = true;
    private boolean histCompareLive = false;
    private String histLastBaseRef = null;
    private boolean histLastDiffFlag = false;
    private boolean histLastCmpLiveFlag = false;
    private StudioLineDiff.Result histDiffResult = null;
    private int histDiffBtnX = -1000, histDiffBtnY, histDiffBtnW;
    private int histCmpBtnX = -1000, histCmpBtnY, histCmpBtnW;
    private int histHBarX = -1000, histHBarY, histHBarW, histHThumbX, histHThumbW, histHGrab;

    private record SidebarHit(int x, int y, int w, int h, String fullPath, String toggleDirPath,
                              boolean dir, boolean parent, int toggleX, int animX) {
    }

    private record PeerHeadHit(int x, int y, int w, int h, int line, int col) {
    }

    private record HotkeyHit(int x, int y, int w, int h, String id) {
    }
    private Drag drag = Drag.NONE;
    private int grabX, grabY, originX, originY, originW, originH;
    private int journal = 0;
    private int listScroll;
    private int codeScroll;
    private int slider;
    private String tip;
    private int tipX, tipY;
    /** close или delete: подтверждение. Закрытие всего окна его не спрашивает. */
    private String ask;
    private String askName;
    private int askYesX, askNoX, askY;
    /** Ссылки главной, собранные в последнем кадре. */
    private final List<HomeLink> homeLinks = new ArrayList<>();
    private final List<PanelCheck> panelChecks = new ArrayList<>();
    private int pFindX, pFindY, pFindW, pRepX, pRepY, pRepW;
    private int pPrevX, pNextX, pNavY;
    private int pRepBtnX, pRepBtnW, pAllBtnX, pAllBtnW, pActY;
    private int pCloseX, pCloseY;
    private TexturePreview.Image preview;
    private int previewX, previewY;
    private int imgSkin3dMode = 0; // 0 = 2D PNG, 1 = 3D Steve, 2 = 3D Alex
    private float imgSkinYaw = 25f;
    private float imgSkinPitch = 8f;
    private float imgSkinPanX = 0f;
    private float imgSkinPanY = 0f;
    private boolean imgSkinDragging = false;
    private boolean imgSkinPanning = false;

    private record PanelCheck(int x, int y, int w, int h, String id) {
    }

    // --- Анимации UI ---
    private final long openedAt = System.currentTimeMillis();
    private long lastFrameNano = System.nanoTime();
    private float dt = 0.016f;
    private float gearAngle;
    private long menuOpenedAt;
    private long catalogOpenedAt;
    private String lastActiveView = "";
    private long viewChangedAt = System.currentTimeMillis();
    private final Map<String, Float> hoverAnim = new HashMap<>();

    private int px, py, pw, ph;

    public StudioScreen() {
        super(Component.literal("ScriptCraft"));
    }

    @Override
    public void onClose() {
        try {
            StudioUniversalEditor.flushIfDirty(script());
        } catch (Throwable t) {
            ScriptCraft.LOGGER.error("[ScriptCraft] Error flushing visual editor on close", t);
        }
        syncExplorerPresence(0, 0, true);
        StudioAnimEditor.onLeaveTab();
        StudioAudioPlayer.stopAndRelease();
        StudioSync.leave();
        super.onClose();
    }

    /** Перетаскивание файлов и целых папок (с подпапками) с рабочего стола прямо в окно Майнкрафта -> загрузка на сервер в текущую папку проводника. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        if (paths == null || paths.isEmpty() || this.minecraft == null || this.minecraft.getConnection() == null) {
            return;
        }
        String baseDir = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir.replace('\\', '/');
        while (baseDir.endsWith("/")) baseDir = baseDir.substring(0, baseDir.length() - 1);

        final int maxFilesPerDrop = 500;
        int uploadedFiles = 0;
        int createdDirs = 0;
        int skippedLarge = 0;
        boolean hitLimit = false;
        String lastFolderName = null;

        for (Path p : paths) {
            try {
                if (Files.isDirectory(p)) {
                    String rootFolderName = p.getFileName() == null ? "folder" : p.getFileName().toString();
                    lastFolderName = rootFolderName;
                    String rootRel = baseDir.isEmpty() ? rootFolderName : baseDir + "/" + rootFolderName;
                    ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                            StudioExplorerPacket.Kind.MKDIR, rootRel, "", new byte[0]));
                    createdDirs++;

                    try (var stream = Files.walk(p)) {
                        List<Path> entries = stream.toList();
                        for (Path entry : entries) {
                            if (entry.equals(p)) continue;
                            Path relPath = p.relativize(entry);
                            if (isIgnoredDropPath(relPath)) continue;
                            String relUnix = relPath.toString().replace('\\', '/');
                            String serverRel = rootRel + "/" + relUnix;

                            if (Files.isDirectory(entry)) {
                                ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                                        StudioExplorerPacket.Kind.MKDIR, serverRel, "", new byte[0]));
                                createdDirs++;
                            } else if (Files.isRegularFile(entry)) {
                                if (uploadedFiles >= maxFilesPerDrop) {
                                    hitLimit = true;
                                    break;
                                }
                                long sz = Files.size(entry);
                                if (sz > com.scriptcraft.studio.StudioExplorer.MAX_FILE_BYTES) {
                                    skippedLarge++;
                                    continue;
                                }
                                byte[] bytes = Files.readAllBytes(entry);
                                StudioExplorerPacket.sendWriteFileToServer(serverRel, "", bytes);
                                uploadedFiles++;
                            }
                        }
                    }
                    if (hitLimit) break;
                } else if (Files.isRegularFile(p)) {
                    if (uploadedFiles >= maxFilesPerDrop) {
                        hitLimit = true;
                        break;
                    }
                    byte[] bytes = Files.readAllBytes(p);
                    if (bytes.length > com.scriptcraft.studio.StudioExplorer.MAX_FILE_BYTES) {
                        ClientToasts.push(Messages.toast("studio.too_large", p.getFileName().toString(),
                                com.scriptcraft.studio.StudioExplorer.MAX_FILE_BYTES / (1024 * 1024)));
                        continue;
                    }
                    String fileName = p.getFileName().toString();
                    String rel = baseDir.isEmpty() ? fileName : baseDir + "/" + fileName;
                    StudioExplorerPacket.sendWriteFileToServer(rel, "", bytes);
                    uploadedFiles++;
                    if (paths.size() == 1 && lastFolderName == null) {
                        ClientToasts.push(Messages.toast("studio.exp.uploaded", fileName));
                    }
                }
            } catch (Exception e) {
                ClientToasts.push(("ru".equals(Messages.language()) ? "Ошибка загрузки: " : "Upload error: ") + e.getMessage());
            }
        }

        if (lastFolderName != null || uploadedFiles > 1) {
            boolean ru = !"en".equalsIgnoreCase(ClientUiSettings.language());
            String msg = lastFolderName != null
                    ? (ru
                        ? "Папка «" + lastFolderName + "»: загружено файлов " + uploadedFiles + " (папок: " + createdDirs + ")"
                        : "Folder \"" + lastFolderName + "\": uploaded " + uploadedFiles + " files (" + createdDirs + " folders)")
                    : (ru
                        ? "Загружено файлов: " + uploadedFiles
                        : "Uploaded files: " + uploadedFiles);
            if (skippedLarge > 0) {
                msg += ru ? " | пропущено > лимита: " + skippedLarge : " | skipped oversized: " + skippedLarge;
            }
            if (hitLimit) {
                msg += ru ? " | лимит " + maxFilesPerDrop + " файлов" : " | limit " + maxFilesPerDrop + " files";
            }
            ClientToasts.push(msg);
        }
    }

    private static boolean isIgnoredDropPath(Path relPath) {
        for (Path part : relPath) {
            String name = part.toString();
            if (name.equals(".git") || name.equals(".svn") || name.equals("__MACOSX")
                    || name.equals(".DS_Store") || name.equalsIgnoreCase("Thumbs.db")
                    || name.equalsIgnoreCase("desktop.ini")) {
                return true;
            }
        }
        return false;
    }

    private float easeOutCubic(float t) {
        float clamped = Math.max(0f, Math.min(1f, t));
        float inv = 1f - clamped;
        return 1f - inv * inv * inv;
    }

    private float animHover(String key, boolean hot) {
        float cur = hoverAnim.getOrDefault(key, 0f);
        float target = hot ? 1f : 0f;
        float next = cur + (target - cur) * Math.min(1f, dt * 14f);
        if (Math.abs(next - target) < 0.005f) {
            next = target;
        }
        hoverAnim.put(key, next);
        return next;
    }

    private static int lerpColor(int a, int b, float t) {
        float c = Math.max(0f, Math.min(1f, t));
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return ((int) (aa + (ba - aa) * c) << 24)
                | ((int) (ar + (br - ar) * c) << 16)
                | ((int) (ag + (bg - ag) * c) << 8)
                | (int) (ab + (bb - ab) * c);
    }

    private static int withAlpha(int argb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, alpha)))));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private boolean hasSystemModal() {
        return naming || gotoOpen || ask != null || StudioSession.historyOpen || lockModalPath != null;
    }

    private static void beginTopLayer(GuiGraphics g, float z, boolean clearDepth) {
        g.flush();
        if (clearDepth) {
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
        g.pose().pushPose();
        g.pose().translate(0f, 0f, z);
    }

    private static void endTopLayer(GuiGraphics g) {
        g.flush();
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int rawMouseX, int rawMouseY, float partialTick) {
        syncThemeColors();
        long now = System.currentTimeMillis();
        long nowNano = System.nanoTime();
        dt = Math.max(0.0005f, Math.min(0.08f, (nowNano - lastFrameNano) / 1_000_000_000f));
        lastFrameNano = nowNano;
        float openT = easeOutCubic((now - openedAt) / 190f);
        String currentView = settings ? "settings" : String.valueOf(StudioSession.active);
        if (!currentView.equals(lastActiveView)) {
            lastActiveView = currentView;
            viewChangedAt = now;
        }

        tip = null;
        preview = null;
        boolean animWorldBg = !settings && StudioSession.ANIMATOR.equals(StudioSession.active)
                && StudioAnimEditor.isWorldBackdropActive() && !StudioSession.minimized;
        if (!animWorldBg) {
            g.fillGradient(0, 0, this.width, this.height, withAlpha(0x78070B12, openT), withAlpha(0x96090D16, openT));
        }

        float uiScale = studioUiScale();
        int mouseX = Math.round(rawMouseX / uiScale);
        int mouseY = Math.round(rawMouseY / uiScale);
        layout();

        int slideY = Math.round((1f - openT) * 10f);
        int localMy = mouseY - slideY;
        lastRenderMx = mouseX;
        lastRenderMy = localMy;
        boolean modalOpen = hasSystemModal();
        boolean popupOpen = modalOpen || StudioExplorerHelper.isQuickOpen() || expCtxOpen || menu != null || catalog || ctxOpen;
        int bgMx = popupOpen ? -10000 : mouseX;
        int bgMy = popupOpen ? -10000 : localMy;

        activeRenderScale = uiScale;
        g.pose().pushPose();
        if (uiScale != 1.0f) {
            g.pose().scale(uiScale, uiScale, 1.0f);
        }
        g.pose().translate(0, slideY, 0);
        try {

        // Тень и NanoVG-корпус окна студии (в режиме «Фон: Мир» аниматора оставляем живой 3D-мир за окном прозрачным!)
        float winRad = StudioSession.maximized ? 0f : 7.0f;
        if (animWorldBg) {
            int headerH = TITLE + MENU_H + 2;
            g.fillGradient(px, py, px + pw, py + headerH, StudioTheme.winTop(), StudioTheme.winBot());
            border(g, px, py, pw, headerH, EDGE);
        } else {
            if (!StudioSession.maximized && !StudioSession.minimized) {
                NanoVgEngine.nvgDropShadow(g, px, py, pw, ph, winRad, 11f, 3.5f, withAlpha(0x88000000, openT));
            }
            if (winRad > 0f) {
                NanoVgEngine.nvgFillRoundedGradient(g, px, py, pw, ph, winRad, StudioTheme.winTop(), StudioTheme.winBot(), false);
                NanoVgEngine.nvgStrokeRoundedRect(g, px, py, pw, ph, winRad, 1.1f, EDGE_HOT, EDGE);
            } else {
                g.fillGradient(px, py, px + pw, py + ph, StudioTheme.winTop(), StudioTheme.winBot());
                border(g, px, py, pw, ph, EDGE);
            }
        }
        // Световая градиентная полоса сверху окна
        NanoVgEngine.nvgFillRoundedGradient(g, px + (winRad > 0f ? 6 : 0), py, Math.max(10, pw - (winRad > 0f ? 12 : 0)), 1.6f, 0.8f,
                withAlpha(GOLD, 0.90f), withAlpha(ACCENT, 0.78f), true);
        renderTitle(g, modalOpen ? -10000 : mouseX, modalOpen ? -10000 : localMy);
        if (!StudioSession.minimized) {
        renderMenuRow(g, modalOpen ? -10000 : mouseX, modalOpen ? -10000 : localMy);
        if (script() != null && !settings) {
            renderToolbar(g, bgMx, bgMy);
        }
        if (settings) {
            renderSettings(g, bgMx, bgMy);
        } else if (StudioSession.HOME.equals(StudioSession.active)) {
            renderHome(g, bgMx, bgMy);
        } else if (StudioSession.JOURNAL.equals(StudioSession.active)) {
            renderJournal(g, bgMx, bgMy);
        } else if (StudioSession.ANIMATOR.equals(StudioSession.active)) {
            try {
                StudioAnimEditor.render(g, this.font, px + 6, py + TITLE + MENU_H + 4,
                        pw - 12, ph - TITLE - MENU_H - 10, bgMx, bgMy);
            } catch (Throwable t) {
                drainScissorSafe(g);
                recoverFromViewCrash("Animator", t);
                StudioSession.active = StudioSession.HOME;
            }
        } else if (StudioSession.PROFILER.equals(StudioSession.active) && ClientUiSettings.showProfiler()) {
            renderProfiler(g, bgMx, bgMy);
        } else if (script() != null) {
            renderEditor(g, bgMx, bgMy);
            if (!StudioSession.guiEditorMode) {
                if (StudioSession.toolPanelOpen) {
                    beginTopLayer(g, 420f, false);
                    renderToolPanel(g, popupOpen ? -10000 : mouseX, popupOpen ? -10000 : localMy);
                    endTopLayer(g);
                }
                if (ctxOpen) {
                    beginTopLayer(g, 480f, true);
                    renderCtxMenu(g, modalOpen ? -10000 : mouseX, modalOpen ? -10000 : localMy);
                    endTopLayer(g);
                }
            }
        }
        boolean showExpHoverCard = !popupOpen && drag == Drag.NONE && ClientUiSettings.sidebarOpen()
                && !expHoverPath.isEmpty() && (now - expHoverSinceMs) >= 400L;
        if (expCtxOpen || (drag == Drag.EXPLORER_MOVE && !StudioSession.selectedExplorerPaths.isEmpty())
                || menu != null || catalog || showExpHoverCard || StudioExplorerHelper.isQuickOpen()) {
            beginTopLayer(g, 560f, true);
            if (showExpHoverCard) {
                boolean sbRight = ClientUiSettings.sidebarRight();
                StudioExplorerHelper.renderHoverCard(g, this.font, expHoverPath, expHoverDir,
                        sbRight ? sbX : (sbX + sbW), expHoverAnchorY, sbRight, px, py, pw, ph);
            }
            if (expCtxOpen) {
                renderExpCtxMenu(g, modalOpen ? -10000 : mouseX, modalOpen ? -10000 : localMy);
            }
            if (drag == Drag.EXPLORER_MOVE && !StudioSession.selectedExplorerPaths.isEmpty()) {
                renderExplorerDragBadge(g, mouseX, localMy);
            }
            if (menu != null) {
                renderMenu(g, modalOpen ? -10000 : mouseX, modalOpen ? -10000 : localMy);
            }
            if (catalog) {
                renderCatalog(g, modalOpen ? -10000 : mouseX, modalOpen ? -10000 : localMy);
            }
            if (StudioExplorerHelper.isQuickOpen()) {
                StudioExplorerHelper.renderQuickOpen(g, this.font, px, py, pw, ph, mouseX, localMy);
            }
            endTopLayer(g);
        }
        if (modalOpen) {
            tip = null;
            preview = null;
            beginTopLayer(g, 700f, true);
            if (!StudioSession.historyOpen) {
                g.fill(px + 1, py + TITLE, px + pw - 1, py + ph - 1, 0x88060A12);
            }
            if (naming) {
                renderNameBox(g);
            }
            if (gotoOpen) {
                renderGotoBox(g);
            }
            if (ask != null) {
                renderAsk(g, mouseX, localMy);
            }
            if (lockModalPath != null) {
                renderLockModal(g, mouseX, localMy);
            }
            if (StudioSession.historyOpen) {
                renderHistoryModal(g, mouseX, localMy);
            }
            endTopLayer(g);
        }
        if (selCtxOpen) {
            beginTopLayer(g, 760f, true);
            renderSelCtxMenu(g, mouseX, localMy);
            endTopLayer(g);
        }
        } // end !minimized
        } catch (Throwable t) {
            drainScissorSafe(g);
            recoverFromViewCrash("Studio", t);
            StudioSession.guiEditorMode = false;
            if (!StudioSession.HOME.equals(StudioSession.active) && !StudioSession.JOURNAL.equals(StudioSession.active)) {
                StudioSession.active = StudioSession.HOME;
            }
        } finally {
            ElementRenderer.setAlphaMultiplier(1f);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            g.flush();
            g.pose().popPose();
            activeRenderScale = 1.0f;
        }
        if (tip != null) {
            activeRenderScale = uiScale;
            g.pose().pushPose();
            if (uiScale != 1.0f) g.pose().scale(uiScale, uiScale, 1.0f);
            beginTopLayer(g, 820f, true);
            drawTip(g);
            endTopLayer(g);
            g.pose().popPose();
            activeRenderScale = 1.0f;
        }
        trackPresence();
    }

    /** Безопасно очищает незакрытый стек scissor только после исключения, никогда не бросая Scissor stack underflow. */
    private static void drainScissorSafe(GuiGraphics g) {
        if (g == null) return;
        for (int i = 0; i < 16; i++) {
            try {
                g.disableScissor();
            } catch (IllegalStateException empty) {
                break;
            } catch (Throwable ignored) {
                break;
            }
        }
    }

    private static void recoverFromViewCrash(String source, Throwable t) {
        ScriptCraft.LOGGER.error("[ScriptCraft] Error in Studio {}", source, t);
        StudioUniversalEditor.resetTransientUi();
        ElementRenderer.setAlphaMultiplier(1f);
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        String msg = t.getMessage() == null || t.getMessage().isBlank()
                ? t.getClass().getSimpleName()
                : (t.getClass().getSimpleName() + ": " + t.getMessage());
        ClientToasts.push(("ru".equals(Messages.language())
                ? "&cОшибка в " + source + " (переключено на безопасный режим): &f"
                : "&cError in " + source + " (switched to safe mode): &f") + msg);
    }

    /** Курсор уходит на сервер, пока открыт скрипт (или редактор временно заглянул в Журнал/Главную, не закрыв вкладку). */
    private void trackPresence() {
        ScriptDocument doc = settings ? null : script();
        if (doc == null && !settings && StudioSession.lastScriptTab != null) {
            doc = StudioSession.docs.get(StudioSession.lastScriptTab);
        }
        if (doc == null || !doc.loaded) {
            StudioSync.leave();
        } else {
            StudioSync.watch(doc);
        }
        syncExplorerPresence(lastRenderMx, lastRenderMy, false);
    }

    private static int expPeerColor(StudioExplorerPacket.PeerPresence pr) {
        if (pr != null && pr.color() != 0) {
            return 0xFF000000 | (pr.color() & 0xFFFFFF);
        }
        return peerColor(pr == null ? "" : pr.name());
    }

    private static String shortExpLabel(String path) {
        if (path == null || path.isEmpty()) return "scriptcraft/";
        int sl = path.lastIndexOf('/');
        return sl < 0 ? path : path.substring(sl + 1);
    }

    private static String summarizeExplorerPaths(java.util.Collection<String> paths) {
        if (paths == null || paths.isEmpty()) return "";
        String first = paths.iterator().next();
        String base = shortExpLabel(first);
        return paths.size() == 1 ? base : (base + " (+" + (paths.size() - 1) + ")");
    }

    private String currentActiveExplorerFile() {
        String act = StudioSession.active;
        if (act == null || act.isEmpty()
                || StudioSession.HOME.equals(act)
                || StudioSession.JOURNAL.equals(act)
                || StudioSession.ANIMATOR.equals(act)
                || StudioSession.PROFILER.equals(act)) {
            return "";
        }
        if (act.startsWith("@")) {
            return com.scriptcraft.studio.StudioExplorer.normalizeRel(act.substring(1));
        }
        if (StudioSession.docs.containsKey(act)) {
            return com.scriptcraft.studio.StudioExplorer.normalizeRel("scripts/" + act);
        }
        return "";
    }

    private String hoveredDropFolder(int mx, int my) {
        if (!hover(mx, my, sbX, sbY, sbW, sbH)) return "";
        for (ExpDropChip chip : expDropChips) {
            if (hover(mx, my, chip.x, chip.y, chip.w, chip.h)) {
                return chip.targetDir.isEmpty() ? "/" : chip.targetDir;
            }
        }
        for (SidebarHit hit : sidebarHits) {
            if (mx >= hit.x && mx < hit.x + hit.w && my >= hit.y && my < hit.y + hit.h) {
                if (hit.parent) {
                    return hit.fullPath.isEmpty() ? "/" : hit.fullPath;
                }
                if (hit.dir && !StudioSession.isExplorerSelected(hit.fullPath)) {
                    return hit.fullPath;
                }
            }
        }
        if (expListBottomY > expListTopY && hover(mx, my, expPaneX, expListTopY, expPaneW, expListBottomY - expListTopY)) {
            String fallbackRoot = defaultDropRootForSelection();
            return fallbackRoot.isEmpty() ? "/" : fallbackRoot;
        }
        return "";
    }

    private String defaultDropRootForSelection() {
        for (String p : StudioSession.selectedExplorerPaths) {
            if (p.startsWith("scripts/")) return "scripts";
            if (p.startsWith("resources/")) return "resources";
        }
        return "";
    }

    private void syncExplorerPresence(int mx, int my, boolean closing) {
        if (this.minecraft == null || this.minecraft.getConnection() == null) {
            return;
        }
        if (closing) {
            lastSentExpPresence = null;
            ModNetwork.sendToServer(new StudioExplorerPacket.PresenceUpdate(
                    false, 0, "", "", "", "", "", ""));
            return;
        }
        String curDir = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
        String actFile = currentActiveExplorerFile();
        StringBuilder selSb = new StringBuilder();
        int n = 0;
        for (String p : StudioSession.selectedExplorerPaths) {
            if (n++ > 0) selSb.append('\n');
            selSb.append(p);
            if (n >= 6) break;
        }
        String selCsv = selSb.toString();

        String intentKind = "";
        String intentSrc = "";
        String intentDst = "";
        if (drag == Drag.EXPLORER_MOVE && !StudioSession.selectedExplorerPaths.isEmpty()) {
            intentKind = "drag";
            intentSrc = summarizeExplorerPaths(StudioSession.selectedExplorerPaths);
            intentDst = hoveredDropFolder(mx, my);
        } else if (naming) {
            if ("rename".equals(namingMode)) {
                intentKind = "rename";
                intentSrc = shortExpLabel(renameTarget);
                intentDst = nameField.value();
            } else {
                intentKind = "new";
                intentSrc = curDir.isEmpty() ? "scriptcraft/" : curDir + "/";
                intentDst = nameField.value();
            }
        } else if (StudioSession.explorerClipCut && !StudioSession.explorerClipPaths.isEmpty()) {
            intentKind = "cut";
            intentSrc = summarizeExplorerPaths(StudioSession.explorerClipPaths);
        }

        StudioExplorerPacket.PresenceUpdate next = new StudioExplorerPacket.PresenceUpdate(
                true, ClientUiSettings.editorColor(), curDir, actFile, selCsv, intentKind, intentSrc, intentDst
        );
        if (next.equals(lastSentExpPresence)) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean majorChange = lastSentExpPresence == null
                || !lastSentExpPresence.currentDir().equals(next.currentDir())
                || !lastSentExpPresence.activeFile().equals(next.activeFile())
                || !lastSentExpPresence.intentKind().equals(next.intentKind());
        if (!majorChange && (now - lastExpPresenceMs) < 90L) {
            return;
        }
        lastSentExpPresence = next;
        lastExpPresenceMs = now;
        ModNetwork.sendToServer(next);
    }

    private int titleTabsStartX() {
        return px + 26 + this.font.width("Script") + this.font.width("Craft") + 16;
    }

    private void renderTitle(GuiGraphics g, int mx, int my) {
        NanoVgEngine.nvgFillRoundedGradient(g, px + 1, py + 1, pw - 2, TITLE - 1,
                StudioSession.maximized ? 0f : 6f, 0xFF172033, 0xFF101724, false);
        g.fill(px + 1, py + TITLE - 1, px + pw - 1, py + TITLE, EDGE);

        // Красивый брендовый бейдж ScriptCraft в левом верхнем углу (с иконкой)
        int brandW = 20 + this.font.width("Script") + this.font.width("Craft") + 10;
        NanoVgEngine.nvgFillRoundedGradient(g, px + 4, py + 3, brandW, TITLE - 6, 5.0f, 0xFF1D2940, 0xFF131C2E, true);
        NanoVgEngine.nvgStrokeRoundedRect(g, px + 4, py + 3, brandW, TITLE - 6, 5.0f, 1.0f, 0x99F0B85B, 0x7738BDF8);
        RenderSystem.enableBlend();
        g.blit(STUDIO_ICON, px + 8, py + 5, 13, 13, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.disableBlend();
        int bxBrand = px + 24;
        g.drawString(this.font, "Script", bxBrand, py + 8, GOLD, true);
        g.drawString(this.font, "Craft", bxBrand + this.font.width("Script"), py + 8, 0xFF58C7FF, true);

        int x = titleTabsStartX();
        int limit = px + pw - 82;
        x = tab(g, mx, my, x, Messages.get("studio.home"), StudioSession.HOME, false, -1);
        String journalLabel = Messages.get("studio.journal");
        if (!StudioSession.issues.isEmpty()) {
            journalLabel = journalLabel + " " + StudioSession.issues.size();
        }
        x = tab(g, mx, my, x, journalLabel, StudioSession.JOURNAL, false, -1);
        x = tab(g, mx, my, x, Messages.get("studio.animator"), StudioSession.ANIMATOR, false, -1);
        if (ClientUiSettings.showProfiler()) {
            x = tab(g, mx, my, x, Messages.get("studio.profiler"), StudioSession.PROFILER, false, -1);
        }
        if (!catalogRequested && this.minecraft != null && this.minecraft.getConnection() != null) {
            catalogRequested = true;
            ModNetwork.sendToServer(new ScriptListPacket.Request());
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.LIST, StudioSession.explorerDir, ""));
        }

        // Полоса открытых вкладок браузерного типа (сужаются, плавный скролл колёсиком + слайдер + drag-reorder + СКМ)
        docTabHits.clear();
        tabStripX = x + 3;
        tabStripW = Math.max(0, limit - tabStripX);
        tabHBarX = -1000;
        tabHBarW = 0;
        List<String> names = new ArrayList<>(StudioSession.docs.keySet());
        if (!names.isEmpty() && tabStripW >= 32) {
            int n = names.size();
            int gap = 3;
            int[] idealW = new int[n];
            int totalIdeal = 0;
            for (int i = 0; i < n; i++) {
                idealW[i] = tabInner(shortName(names.get(i)), true, dirty(names.get(i)));
                totalIdeal += idealW[i] + (i > 0 ? gap : 0);
            }
            int[] actualW = new int[n];
            int totalW = 0;
            if (totalIdeal <= tabStripW) {
                for (int i = 0; i < n; i++) {
                    actualW[i] = idealW[i];
                    totalW += actualW[i] + (i > 0 ? gap : 0);
                }
            } else {
                // Сужаем вкладки пропорционально до минимума 64px (как в браузере)
                float shrink = (tabStripW - (n - 1) * gap) / (float) Math.max(1, totalIdeal - (n - 1) * gap);
                for (int i = 0; i < n; i++) {
                    actualW[i] = Math.max(64, Math.min(idealW[i], Math.round(idealW[i] * shrink)));
                    totalW += actualW[i] + (i > 0 ? gap : 0);
                }
            }
            tabScrollMax = Math.max(0f, totalW - tabStripW);
            tabScrollTarget = Math.max(0f, Math.min(tabScrollTarget, tabScrollMax));
            float lerpK = Math.min(1f, dt * 16f);
            tabScrollSmooth += (tabScrollTarget - tabScrollSmooth) * lerpK;
            if (Math.abs(tabScrollTarget - tabScrollSmooth) < 0.25f) tabScrollSmooth = tabScrollTarget;

            // Вертикальный разделитель между системными и открытыми вкладками
            g.fill(tabStripX - 2, py + 5, tabStripX - 1, py + TITLE - 5, EDGE_HOT);

            boolean hasBar = tabScrollMax > 1f;
            g.enableScissor(tabStripX, py + 1, tabStripX + tabStripW, py + TITLE);
            int tx = tabStripX - Math.round(tabScrollSmooth);
            tabDropInsertIdx = -1;
            for (int i = 0; i < n; i++) {
                String name = names.get(i);
                int tw = actualW[i];
                if (drag == Drag.TAB_MOVE && mx >= tx - 2 && mx < tx + tw + gap) {
                    tabDropInsertIdx = mx < tx + tw / 2 ? i : Math.min(n - 1, i + 1);
                }
                if (tx + tw >= tabStripX && tx <= tabStripX + tabStripW) {
                    boolean beingDragged = drag == Drag.TAB_MOVE && name.equals(draggingTabId);
                    int drawMx = (mx >= tabStripX && mx < tabStripX + tabStripW) ? mx : -10000;
                    drawBrowserTab(g, drawMx, my, tx, tw, shortName(name), name, true, hasBar, beingDragged);
                    int visL = Math.max(tabStripX, tx);
                    int visR = Math.min(tabStripX + tabStripW, tx + tw);
                    if (visR > visL) {
                        docTabHits.add(new DocTabHit(tx, tw, name, i));
                    }
                }
                tx += tw + gap;
            }
            // Линия вставки при перетаскивании вкладки
            if (drag == Drag.TAB_MOVE && draggingTabId != null) {
                int insIdx = tabDropInsertIdx < 0 ? (mx < tabStripX ? 0 : n) : tabDropInsertIdx;
                int ix = tabStripX - Math.round(tabScrollSmooth);
                for (int i = 0; i < Math.min(insIdx, n); i++) ix += actualW[i] + gap;
                NanoVgEngine.nvgFillRoundedSolid(g, ix - 2, py + 3, 2.5f, TITLE - 6, 1.2f, GOLD);
            }
            g.disableScissor();

            // Горизонтальный слайдер прокрутки открытых вкладок
            if (hasBar) {
                tabHBarX = tabStripX;
                tabHBarW = tabStripW;
                tabHBarY = py + TITLE - 3;
                boolean barHot = drag == Drag.TAB_HSCROLL || hover(mx, my, tabHBarX, tabHBarY - 2, tabHBarW, 6);
                NanoVgEngine.nvgFillRoundedSolid(g, tabHBarX, tabHBarY, tabHBarW, 2.5f, 1.2f, 0x661B2435);
                tabHThumbW = Math.max(20, Math.round(tabHBarW * (tabStripW / (float) Math.max(1, totalW))));
                int travel = Math.max(1, tabHBarW - tabHThumbW);
                tabHThumbX = tabHBarX + Math.round((tabScrollSmooth / Math.max(1f, tabScrollMax)) * travel);
                NanoVgEngine.nvgFillRoundedSolid(g, tabHThumbX, tabHBarY - (barHot ? 0.5f : 0f), tabHThumbW,
                        barHot ? 3.2f : 2.2f, 1.5f, barHot ? GOLD : 0xCC58A6FF);
            }
        } else {
            tabScrollTarget = 0f;
            tabScrollSmooth = 0f;
            tabScrollMax = 0f;
        }

        plusX = -1000;
        int by = py + 5;
        windowButton(g, mx, my, px + pw - 70, by, "gear");
        windowButton(g, mx, my, px + pw - 52, by, "min");
        windowButton(g, mx, my, px + pw - 34, by, StudioSession.maximized ? "restore" : "max");
        windowButton(g, mx, my, px + pw - 18, by, "close");
    }

    private int plusX;

    private int tab(GuiGraphics g, int mx, int my, int x, String label, String id, boolean closable, int forcedW) {
        boolean dirty = dirty(id);
        int tw = forcedW > 0 ? forcedW : tabInner(label, closable, dirty);
        drawBrowserTab(g, mx, my, x, tw, label, id, closable, false, false);
        return x + tw + 3;
    }

    private void drawBrowserTab(GuiGraphics g, int mx, int my, int x, int tw, String label, String id,
                                boolean closable, boolean reserveSlider, boolean dimmedDrag) {
        boolean dirty = dirty(id);
        boolean on = id.equals(StudioSession.active) && !settings;
        int th = TITLE - (reserveSlider ? 6 : 4);
        boolean hot = hover(mx, my, x, py + 3, tw, th);
        float h = animHover("tab:" + id, hot);
        int bgTop = on ? 0xFF26354D : lerpColor(0xFF151D2C, 0xFF202B40, h);
        int bgBot = on ? 0xFF1B2639 : lerpColor(0xFF101622, 0xFF182234, h);
        if (dimmedDrag) {
            bgTop = withAlpha(bgTop, 0.5f);
            bgBot = withAlpha(bgBot, 0.5f);
        }
        NanoVgEngine.nvgFillRoundedGradient(g, x, py + 3, tw, th, 4.5f, bgTop, bgBot, false);
        if (on) {
            NanoVgEngine.nvgStrokeRoundedRect(g, x, py + 3, tw, th, 4.5f, 1.0f, 0x88F0B85B, 0x5538BDF8);
            float tabT = easeOutCubic((System.currentTimeMillis() - viewChangedAt) / 180f);
            int barW = Math.max(6, Math.round((tw - 8) * tabT));
            int bx = x + (tw - barW) / 2;
            NanoVgEngine.nvgFillRoundedSolid(g, bx, py + 3 + th - 2, barW, 2.0f, 1.0f, GOLD);
        } else if (h > 0.02f) {
            NanoVgEngine.nvgStrokeRoundedRect(g, x, py + 3, tw, th, 4.5f, 0.9f, withAlpha(ACCENT, h * 0.65f), withAlpha(EDGE_HOT, h * 0.5f));
        }
        int textX = x + 6;
        if (dirty) {
            drawPencil(g, x + 5, py + 8, GOLD);
            textX += 10;
        }
        int textColor = on ? TEXT : lerpColor(MUTED, TEXT, h);
        int textBudget = Math.max(10, tw - (closable ? 19 : 10) - (dirty ? 10 : 0));
        g.drawString(this.font, trim(label, textBudget), textX, py + 7, textColor, false);
        if (closable) {
            boolean closeHot = hover(mx, my, x + tw - 12, py + 4, 11, th - 2);
            if (closeHot) {
                NanoVgEngine.nvgFillRoundedSolid(g, x + tw - 12, py + 6, 10, 10, 3f, 0x55E56B6F);
            }
            g.drawString(this.font, "×", x + tw - 10, py + 7, closeHot ? RED : (hot ? GOLD : MUTED), false);
        }
    }

    private static boolean dirty(String id) {
        ScriptDocument doc = StudioSession.docs.get(id);
        return doc != null && doc.dirty();
    }

    private int tabInner(String label, boolean closable, boolean dirty) {
        return Math.min(156, this.font.width(label) + (closable ? 24 : 14) + (dirty ? 10 : 0));
    }

    private void windowButton(GuiGraphics g, int mx, int my, int x, int y, String kind) {
        boolean hot = hover(mx, my, x, y, 14, 14);
        float h = animHover("win:" + kind, hot || ("gear".equals(kind) && settings));
        if (h > 0.02f) {
            int hoverBg = "close".equals(kind) ? withAlpha(RED, h * 0.30f) : withAlpha(0xFF33435E, h * 0.85f);
            NanoVgEngine.nvgFillRoundedSolid(g, x, y, 14, 14, 3.5f, hoverBg);
        }
        int color = "close".equals(kind) ? lerpColor(MUTED, RED, h) : lerpColor(MUTED, GOLD, h);
        if ("gear".equals(kind)) {
            int bg = h > 0.02f ? lerpColor(BAR, 0xFF33435E, h * 0.8f) : BAR;
            drawGear(g, x + 2, y + 2, color, bg);
            return;
        }
        if ("min".equals(kind)) {
            g.fill(x + 3, y + 9, x + 11, y + 11, color);
        } else if ("max".equals(kind)) {
            g.fill(x + 3, y + 3, x + 11, y + 11, color);
            g.fill(x + 4, y + 4, x + 10, y + 10, BAR);
        } else if ("restore".equals(kind)) {
            g.fill(x + 5, y + 3, x + 12, y + 10, color);
            g.fill(x + 6, y + 4, x + 11, y + 9, BAR);
            g.fill(x + 2, y + 6, x + 9, y + 12, color);
            g.fill(x + 3, y + 7, x + 8, y + 11, BAR);
        } else {
            g.pose().pushPose();
            g.pose().translate(x + 7, y + 7, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(45));
            g.fill(-4, -1, 4, 1, color);
            g.fill(-1, -4, 1, 4, color);
            g.pose().popPose();
        }
    }

    private void renderMenuRow(GuiGraphics g, int mx, int my) {
        int y = py + TITLE;
        g.fill(px + 1, y, px + pw - 1, y + MENU_H, 0xF2141A24);
        g.fill(px + 1, y + MENU_H - 1, px + pw - 1, y + MENU_H, 0xFF212A3A);
        int x = px + 6;
        x = menuWord(g, mx, my, x, y, "file", Messages.get("studio.m.file"));
        x = menuWord(g, mx, my, x, y, "edit", Messages.get("studio.m.edit"));
        x = menuWord(g, mx, my, x, y, "search", Messages.get("studio.m.search"));
        x = menuWord(g, mx, my, x, y, "view", Messages.get("studio.m.view"));
        menuWord(g, mx, my, x, y, "reload", Messages.get("studio.m.reload"));
    }

    private int menuWord(GuiGraphics g, int mx, int my, int x, int y, String id, String label) {
        int w = this.font.width(label) + 12;
        boolean on = id.equals(menu) || hover(mx, my, x, y, w, MENU_H);
        float h = animHover("menu:" + id, on);
        boolean resBlink = "reload".equals(id) && StudioSession.resourcesDirty;
        if (resBlink) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 220.0);
            g.fill(x + 1, y + 1, x + w - 1, y + MENU_H - 1, withAlpha(GREEN, 0.16f + 0.28f * pulse));
            g.fill(x + 1, y + MENU_H - 2, x + w - 1, y + MENU_H - 1, withAlpha(0xFF7EE787, 0.5f + 0.5f * pulse));
            int textCol = lerpColor(0xFF56D364, 0xFFB4FFBF, Math.max(h, pulse));
            g.drawString(this.font, label, x + 6, y + 4, textCol, false);
            return x + w;
        }
        if (h > 0.02f) {
            NanoVgEngine.nvgFillRoundedSolid(g, x + 1, y + 1, w - 2, MENU_H - 2, 3.5f, withAlpha(ROW_HOT, h));
        }
        g.drawString(this.font, label, x + 6, y + 4, lerpColor(MUTED, TEXT, h), false);
        return x + w;
    }

    private void renderToolbar(GuiGraphics g, int mx, int my) {
        int y = py + TITLE + MENU_H;
        g.fill(px + 1, y, px + pw - 1, y + TOOL_H, 0xF211161F);
        g.fill(px + 1, y + TOOL_H - 1, px + pw - 1, y + TOOL_H, 0xFF202938);
        int x = px + 8;
        x = tool(g, mx, my, x, y, "new", Messages.get("studio.m.new"));
        x = tool(g, mx, my, x, y, "open", Messages.get("studio.m.open"));
        x = tool(g, mx, my, x, y, "save", Messages.get("studio.m.save"));
        x = tool(g, mx, my, x, y, "saveall", Messages.get("studio.m.save_all"));
        x = tool(g, mx, my, x, y, "closetab", Messages.get("studio.m.close"));
        x = tool(g, mx, my, x, y, "delete", Messages.get("studio.m.delete"));
        g.fill(x + 2, y + 4, x + 3, y + TOOL_H - 4, EDGE);
        x += 8;
        x = tool(g, mx, my, x, y, "cut", Messages.get("studio.m.cut"));
        x = tool(g, mx, my, x, y, "copy", Messages.get("studio.m.copy"));
        x = tool(g, mx, my, x, y, "paste", Messages.get("studio.m.paste"));
        g.fill(x + 2, y + 4, x + 3, y + TOOL_H - 4, EDGE);
        x += 8;
        x = tool(g, mx, my, x, y, "undo", Messages.get("studio.m.undo"));
        x = tool(g, mx, my, x, y, "redo", Messages.get("studio.m.redo"));
        g.fill(x + 2, y + 4, x + 3, y + TOOL_H - 4, EDGE);
        x += 8;
        x = tool(g, mx, my, x, y, "find", Messages.get("studio.find_replace"));
        histBtnX = -1000;
        guiBtnX = -1000;
        animBtnX = -1000;
        geoBtnX = -1000;
        reloadOneBtnX = -1000;
        ScriptDocument curDoc = script();
        if (curDoc != null && curDoc.genericFile && !curDoc.isImage && !curDoc.isAudio
                && curDoc.name.toLowerCase(Locale.ROOT).endsWith(".json")) {
            var jsonKind = com.scriptcraft.client.geo.JsonModel3d.classifyDocument(curDoc.name, curDoc.editStamp, curDoc.text());
            boolean showModelBtn = com.scriptcraft.client.geo.JsonModel3d.is3dModelKind(jsonKind);
            boolean showAnimBtn = com.scriptcraft.client.geo.JsonModel3d.isPlayerAnimKind(jsonKind);
            if (!showModelBtn && curDoc.geoPreviewMode) {
                curDoc.geoPreviewMode = false;
            }
            if (showModelBtn || showAnimBtn) {
                g.fill(x + 2, y + 4, x + 3, y + TOOL_H - 4, EDGE);
                x += 8;
            }
            if (showModelBtn) {
                String geoLbl = curDoc.geoPreviewMode
                        ? Messages.get("studio.geo.code_btn")
                        : Messages.get("studio.geo.open_btn");
                geoBtnW = this.font.width(geoLbl) + 12;
                geoBtnX = x;
                geoBtnY = y + 3;
                boolean gHot = hover(mx, my, geoBtnX, geoBtnY, geoBtnW, 16);
                g.fill(geoBtnX, geoBtnY, geoBtnX + geoBtnW, geoBtnY + 16,
                        curDoc.geoPreviewMode ? 0xFF1F382E : (gHot ? ROW_HOT : ROW));
                border(g, geoBtnX, geoBtnY, geoBtnW, 16, curDoc.geoPreviewMode ? GREEN : (gHot ? GOLD : GREEN));
                g.drawString(this.font, geoLbl, geoBtnX + 6, geoBtnY + 4,
                        curDoc.geoPreviewMode ? GOLD : GREEN, false);
                if (gHot) {
                    tip = Messages.get("studio.geo.open_tip");
                    tipX = mx + 6;
                    tipY = my + 14;
                }
                x += geoBtnW + 4;
            }
            if (showAnimBtn) {
                String animLbl = Messages.get("studio.anim.open_btn");
                animBtnW = this.font.width(animLbl) + 12;
                animBtnX = x;
                animBtnY = y + 3;
                boolean aHot = hover(mx, my, animBtnX, animBtnY, animBtnW, 16);
                g.fill(animBtnX, animBtnY, animBtnX + animBtnW, animBtnY + 16, aHot ? ROW_HOT : ROW);
                border(g, animBtnX, animBtnY, animBtnW, 16, aHot ? GOLD : ACCENT);
                g.drawString(this.font, animLbl, animBtnX + 6, animBtnY + 4, aHot ? GOLD : ACCENT, false);
                if (aHot) {
                    tip = Messages.get("studio.anim.open_btn_tip");
                    tipX = mx + 6;
                    tipY = my + 14;
                }
                x += animBtnW + 4;
            }
        }
        if (curDoc != null && !curDoc.genericFile && !curDoc.isImage) {
            g.fill(x + 2, y + 4, x + 3, y + TOOL_H - 4, EDGE);
            x += 8;
            reloadOneBtnW = 18;
            reloadOneBtnX = x;
            reloadOneBtnY = y + 2;
            boolean rHot = hover(mx, my, reloadOneBtnX, reloadOneBtnY, reloadOneBtnW, 18);
            float rh = animHover("tool:reload_one", rHot);
            NanoVgEngine.nvgFillRoundedGradient(g, reloadOneBtnX, reloadOneBtnY, reloadOneBtnW, 18, 4.0f,
                    lerpColor(0xFF172235, 0xFF213752, rh), lerpColor(0xFF111927, 0xFF17283D, rh), false);
            NanoVgEngine.nvgStrokeRoundedRect(g, reloadOneBtnX, reloadOneBtnY, reloadOneBtnW, 18, 4.0f, 1.0f,
                    lerpColor(EDGE, GREEN, rh), lerpColor(EDGE, GREEN, rh));
            StudioIcons.drawReload(g, reloadOneBtnX + reloadOneBtnW * 0.5f, reloadOneBtnY + 9.0f, 11.5f,
                    lerpColor(GREEN, GOLD, rh));
            if (rHot) {
                tip = Messages.get("studio.m.reload_current");
                tipX = mx + 6;
                tipY = my + 16;
            }
            x += reloadOneBtnW + 4;

            String histLbl = Messages.get("studio.history");
            histBtnW = this.font.width(histLbl) + 12;
            histBtnX = x;
            histBtnY = y + 3;
            paintMiniBtn(g, mx, my, histBtnX, histBtnY, histBtnW, 16, histLbl, "tool:history");
            x += histBtnW + 4;

            int scrCnt = cachedScreenCount(curDoc);
            String guiLbl = StudioSession.guiEditorMode
                    ? Messages.get("studio.gui.code_btn")
                    : (Messages.get("studio.gui.btn") + (scrCnt > 0 ? " (" + scrCnt + ")" : ""));
            guiBtnW = this.font.width(guiLbl) + 12;
            guiBtnX = x;
            guiBtnY = y + 3;
            boolean gHot = hover(mx, my, guiBtnX, guiBtnY, guiBtnW, 16);
            float gh = animHover("tool:gui_btn", gHot);
            int gBg1 = StudioSession.guiEditorMode ? 0xFF274064 : lerpColor(0xFF172033, 0xFF22304A, gh);
            int gBg2 = StudioSession.guiEditorMode ? 0xFF1C2E4A : lerpColor(0xFF111826, 0xFF192439, gh);
            int gBrd = StudioSession.guiEditorMode ? GOLD : lerpColor(EDGE, ACCENT, gh);
            NanoVgEngine.nvgFillRoundedGradient(g, guiBtnX, guiBtnY, guiBtnW, 16, 4.0f, gBg1, gBg2, false);
            NanoVgEngine.nvgStrokeRoundedRect(g, guiBtnX, guiBtnY, guiBtnW, 16, 4.0f, 1.0f, gBrd, gBrd);
            g.drawString(this.font, guiLbl, guiBtnX + 6, guiBtnY + 4,
                    StudioSession.guiEditorMode ? GOLD : lerpColor(ACCENT, GOLD, gh), false);
            x += guiBtnW + 4;
        }

        // Аватары участников совместной правки в правой части тулбара (клик -> переход на их строку)
        peerHeadHits.clear();
        ScriptDocument doc = script();
        if (doc != null && doc.live) {
            List<StudioLivePacket.Peer> roomPeers = StudioSession.peers(doc.name);
            UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
            int rx = px + pw - 12;
            for (int i = roomPeers.size() - 1; i >= 0; i--) {
                StudioLivePacket.Peer peer = roomPeers.get(i);
                if (selfId != null && selfId.equals(peer.id())) {
                    continue;
                }
                rx -= 14;
                if (rx < x + 30) {
                    break;
                }
                int pc = peerColor(peer);
                int hy = y + 6;
                g.fill(rx - 1, hy - 1, rx + 11, hy + 11, pc);
                blitHead(g, peer.id(), rx, hy, 10);
                peerHeadHits.add(new PeerHeadHit(rx - 1, hy - 1, 12, 12, peer.line(), peer.col()));
                if (hover(mx, my, rx - 1, hy - 1, 12, 12)) {
                    tip = peer.name() + " (Ln " + (peer.line() + 1) + ")";
                    tipX = mx - this.font.width(tip) - 6;
                    tipY = my + 14;
                }
            }
        }
    }

    private int tool(GuiGraphics g, int mx, int my, int x, int y, String id, String label) {
        boolean hot = hover(mx, my, x, y + 2, 18, 18);
        float h = animHover("tool:" + id, hot);
        if (h > 0.02f) {
            NanoVgEngine.nvgFillRoundedSolid(g, x, y + 2, 18, 18, 4.0f, withAlpha(ROW_HOT, h));
            NanoVgEngine.nvgStrokeRoundedRect(g, x, y + 2, 18, 18, 4.0f, 1.0f, withAlpha(EDGE_HOT, h), withAlpha(ACCENT, h * 0.6f));
        }
        if (hot) {
            tip = label;
            tipX = mx + 6;
            tipY = my + 16;
        }
        drawToolIcon(g, x + 3, y + 5, id, lerpColor(MUTED, GOLD, h));
        return x + 20;
    }

    /** Чёткие векторные NanoVG-иконки панели инструментов (12×12). */
    private void drawToolIcon(GuiGraphics g, int x, int y, String id, int c) {
        float cx = x + 6.0f;
        float cy = y + 6.0f;
        float sz = 11.5f;
        switch (id) {
            case "new" -> StudioIcons.drawNewFile(g, cx, cy, sz, c);
            case "open" -> StudioIcons.drawFolder(g, cx, cy, sz, c);
            case "save" -> StudioIcons.drawSave(g, cx, cy, sz, false, c);
            case "saveall" -> StudioIcons.drawSave(g, cx, cy, sz, true, c);
            case "closetab" -> StudioIcons.drawCloseTab(g, cx, cy, sz, c);
            case "delete" -> StudioIcons.drawTrash(g, cx, cy, sz, c);
            case "cut" -> StudioIcons.drawCut(g, cx, cy, sz, c);
            case "copy" -> StudioIcons.drawCopy(g, cx, cy, sz, c);
            case "paste" -> StudioIcons.drawPaste(g, cx, cy, sz, c);
            case "undo" -> StudioIcons.drawUndo(g, cx, cy, sz, c);
            case "find" -> StudioIcons.drawSearch(g, cx, cy, sz, c);
            default -> StudioIcons.drawRedo(g, cx, cy, sz, c);
        }
    }

    private void renderHome(GuiGraphics g, int mx, int my) {
        homeLinks.clear();
        int y = contentY();
        int h = contentH();

        boolean sbOpen = ClientUiSettings.sidebarOpen();
        boolean sbRight = ClientUiSettings.sidebarRight();
        int sbWidth = sbOpen ? Math.min(ClientUiSettings.sidebarWidth(), Math.max(110, pw / 2)) : 20;
        sbY = y + 4;
        sbH = Math.max(24, h - 8);
        sbW = sbWidth;
        int homeX, homeW;
        if (sbRight) {
            homeX = px + 6;
            homeW = Math.max(120, pw - 12 - sbWidth - 4);
            sbX = homeX + homeW + 4;
        } else {
            sbX = px + 6;
            homeX = sbX + sbWidth + 4;
            homeW = Math.max(120, pw - 12 - sbWidth - 4);
        }
        int cx = homeX + homeW / 2;

        // Мягкий вертикальный фон на главной
        g.fillGradient(px + 1, y, px + pw - 1, y + h, 0xFF111722, 0xFF0D111A);
        renderSidebar(g, mx, my, sbOpen, sbRight);

        // Заголовок + большой логотип + эксклюзивный бейдж
        int titleY = y + Math.max(12, Math.min(26, h / 14));
        float titleScale = homeW > 420 ? 2.1f : 1.65f;
        int iconSz = homeW > 420 ? 38 : 28;
        String title = "✦ ScriptCraft ✦";
        int scaledTitleW = Math.round(this.font.width(title) * titleScale);
        int totalBrandW = iconSz + 10 + scaledTitleW;
        int brandLeft = cx - totalBrandW / 2;
        int iconY = titleY + Math.round(9 * titleScale) / 2 - iconSz / 2;
        RenderSystem.enableBlend();
        g.blit(STUDIO_ICON, brandLeft, iconY, iconSz, iconSz, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.disableBlend();
        g.pose().pushPose();
        g.pose().translate(brandLeft + iconSz + 10, titleY, 0);
        g.pose().scale(titleScale, titleScale, 1f);
        g.drawString(this.font, title, 0, 0, GOLD, true);
        g.pose().popPose();

        int accentY = titleY + Math.round(10 * titleScale) + 3;
        g.fillGradient(cx - 46, accentY, cx + 46, accentY + 1, withAlpha(GOLD, 0.85f), withAlpha(ACCENT, 0.75f));

        String ver = "v" + modVersion();
        int verW = this.font.width(ver) + 10;
        int verX = cx - verW / 2;
        int verY = accentY + 6;
        g.fill(verX, verY, verX + verW, verY + 13, 0xFF1C2536);
        border(g, verX, verY, verW, 13, EDGE);
        g.drawString(this.font, ver, verX + 5, verY + 3, GOLD, false);

        String[] tags = {"studio.tag.1", "studio.tag.2", "studio.tag.3", "studio.tag.4", "studio.tag.5"};
        long cycle = 4200L;
        long now = System.currentTimeMillis();
        int tagIdx = (int) ((now / cycle) % tags.length);
        float phase = (now % cycle) / (float) cycle;
        float tagAlpha = phase < 0.1f ? phase / 0.1f : (phase > 0.9f ? (1f - phase) / 0.1f : 1f);
        String tag = Messages.get(tags[tagIdx]);
        int tagY = verY + 18;
        g.drawString(this.font, tag, cx - this.font.width(tag) / 2, tagY, withAlpha(TEXT, Math.max(0.15f, tagAlpha)), false);

        // Центральный блок: слева карточка разработчика (уменьшенная моделька), справа кнопки-ссылки
        int heroTop = tagY + 18;
        int availH = Math.max(120, y + h - heroTop - 12);
        int gap = 14;
        int devW = Math.max(124, Math.min(168, (homeW - 36) / 2));
        int btnW = Math.max(150, Math.min(236, homeW - devW - gap - 28));
        int totalW = devW + gap + btnW;
        int heroX = cx - totalW / 2;
        int cardH = Math.max(124, Math.min(188, availH));
        int heroY = heroTop + Math.max(0, (availH - cardH) / 2);

        // --- Карточка разработчика ---
        g.fill(heroX, heroY, heroX + devW, heroY + cardH, SURFACE);
        border(g, heroX, heroY, devW, cardH, EDGE);
        g.fillGradient(heroX + 1, heroY + 1, heroX + devW - 1, heroY + 2, withAlpha(GOLD, 0.7f), withAlpha(GOLD, 0.15f));

        int devCenter = heroX + devW / 2;
        int nameBlock = 30;
        int modelAreaH = Math.max(64, cardH - nameBlock - 12);
        // Моделька аккуратная и компактная
        float scale = Math.max(24f, Math.min(38f, modelAreaH / 2.25f));
        int modelTop = heroY + 10 + Math.round((modelAreaH - scale * 1.95f) / 2f) + Math.round(scale * 0.48f);
        // Мягкая подставка-тень под ногами
        int pedY = modelTop + Math.round(scale * 1.48f);
        g.fill(devCenter - 26, pedY, devCenter + 26, pedY + 2, withAlpha(GOLD, 0.18f));
        SkinPortrait.render(g, devCenter, modelTop, scale);

        String dev = "ElgerElg";
        int foot = heroY + cardH - 25;
        g.drawString(this.font, dev, devCenter - this.font.width(dev) / 2, foot, GOLD, false);
        String role = Messages.get("studio.role");
        g.drawString(this.font, role, devCenter - this.font.width(role) / 2, foot + 11, MUTED, false);

        // --- Колонка кнопок-ссылок ---
        int rightX = heroX + devW + gap;
        g.fill(rightX, heroY, rightX + btnW, heroY + cardH, SURFACE);
        border(g, rightX, heroY, btnW, cardH, EDGE);
        g.fillGradient(rightX + 1, heroY + 1, rightX + btnW - 1, heroY + 2, withAlpha(ACCENT, 0.7f), withAlpha(ACCENT, 0.15f));

        int bx = rightX + 12;
        int bw = btnW - 24;
        g.drawString(this.font, Messages.get("studio.links"), bx, heroY + 10, GOLD, false);
        int btnAreaTop = heroY + 26;
        int btnAreaH = cardH - 36;
        int btnGap = 6;
        int btnH = Math.max(20, Math.min(28, (btnAreaH - btnGap * 3) / 4));
        int row = btnAreaTop + Math.max(0, (btnAreaH - (btnH * 4 + btnGap * 3)) / 2);

        row = linkButton(g, mx, my, bx, row, bw, btnH, "github", Messages.get("studio.link.github"),
                "https://github.com/ElgerElg/ScriptCraft", false) + btnGap;
        row = linkButton(g, mx, my, bx, row, bw, btnH, "docs", Messages.get("studio.link.docs"),
                "https://elgerelg.github.io/ScriptCraft/", false) + btnGap;
        row = linkButton(g, mx, my, bx, row, bw, btnH, "examples", Messages.get("studio.link.examples"),
                "https://github.com/ElgerElg/ScriptCraft/tree/main/examples", false) + btnGap;
        linkButton(g, mx, my, bx, row, bw, btnH, "folder", Messages.get("studio.link.folder"),
                ModPaths.scripts().toString(), true);
    }

    private int linkButton(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String icon, String label, String target, boolean file) {
        boolean hot = hover(mx, my, x, y, w, h);
        float t = animHover("home:" + icon, hot);
        int bg = lerpColor(ROW, ROW_HOT, t);
        int brd = lerpColor(EDGE, file ? GOLD : ACCENT, t * 0.85f);
        g.fill(x, y, x + w, y + h, bg);
        border(g, x, y, w, h, brd);
        // Левый акцентный индикатор
        int accentColor = file ? GOLD : ACCENT;
        int barH = Math.max(4, Math.round((h - 4) * (0.35f + 0.65f * t)));
        int barY = y + (h - barH) / 2;
        g.fill(x + 1, barY, x + 3, barY + barH, withAlpha(accentColor, 0.5f + 0.5f * t));

        // Иконка
        int ix = x + 10;
        int iy = y + (h - 10) / 2;
        drawHomeIcon(g, ix, iy, icon, lerpColor(MUTED, accentColor, t));

        // Текст кнопки
        int ty = y + (h - 8) / 2;
        g.drawString(this.font, trim(label, w - 38), ix + 16, ty, lerpColor(TEXT, 0xFFFFFFFF, t), false);

        // Стрелка справа с плавным сдвигом при наведении
        int arrowX = x + w - 14 + Math.round(t * 3f);
        g.drawString(this.font, "→", arrowX, ty, lerpColor(MUTED, accentColor, t), false);

        homeLinks.add(new HomeLink(x, y, w, h, target, file));
        return y + h;
    }

    private void drawHomeIcon(GuiGraphics g, int x, int y, String icon, int c) {
        switch (icon) {
            case "github" -> {
                g.fill(x + 2, y + 1, x + 8, y + 9, c);
                g.fill(x + 1, y + 2, x + 9, y + 8, c);
                g.fill(x + 3, y + 3, x + 7, y + 7, ROW);
                g.fill(x + 4, y + 6, x + 6, y + 9, c);
            }
            case "docs" -> {
                g.fill(x + 1, y + 1, x + 9, y + 9, c);
                g.fill(x + 2, y + 2, x + 8, y + 8, ROW);
                g.fill(x + 3, y + 3, x + 7, y + 4, c);
                g.fill(x + 3, y + 5, x + 7, y + 6, c);
                g.fill(x + 3, y + 7, x + 6, y + 8, c);
            }
            case "examples" -> {
                g.fill(x + 1, y + 4, x + 3, y + 6, c);
                g.fill(x + 2, y + 3, x + 4, y + 4, c);
                g.fill(x + 2, y + 6, x + 4, y + 7, c);
                g.fill(x + 7, y + 4, x + 9, y + 6, c);
                g.fill(x + 6, y + 3, x + 8, y + 4, c);
                g.fill(x + 6, y + 6, x + 8, y + 7, c);
                g.fill(x + 4, y + 2, x + 6, y + 8, c);
            }
            default -> {
                g.fill(x, y + 3, x + 10, y + 9, c);
                g.fill(x + 1, y + 4, x + 9, y + 8, ROW);
                g.fill(x, y + 1, x + 5, y + 3, c);
            }
        }
    }

    private int drawWrapped(GuiGraphics g, String text, int x, int y, int width, int color, int maxY) {
        for (var line : this.font.split(Component.literal(text), Math.max(40, width))) {
            if (y > maxY) {
                break;
            }
            g.drawString(this.font, line, x, y, color, false);
            y += LINE_H;
        }
        return y;
    }

    private static String modVersion() {
        return net.minecraftforge.fml.ModList.get().getModContainerById("scriptcraft")
                .map(c -> c.getModInfo().getVersion().toString())
                .orElse("ScriptCraft");
    }

    private void openHomeLink(HomeLink link) {
        try {
            if (link.file) {
                Util.getPlatform().openFile(java.nio.file.Path.of(link.target).toFile());
            } else {
                Util.getPlatform().openUri(URI.create(link.target));
            }
        } catch (Exception e) {
            ClientToasts.push(e.getMessage() == null ? "link" : e.getMessage());
        }
    }

    private record HomeLink(int x, int y, int w, int h, String target, boolean file) {
    }

    private void renderJournal(GuiGraphics g, int mx, int my) {
        copyBtnY = -1;
        openEdX = -1;
        journalTextX = -1;
        int y = contentY();
        int h = contentH();

        boolean sbOpen = ClientUiSettings.sidebarOpen();
        boolean sbRight = ClientUiSettings.sidebarRight();
        int sbWidth = sbOpen ? Math.min(ClientUiSettings.sidebarWidth(), Math.max(110, pw / 3)) : 20;
        sbY = y + 4;
        sbH = Math.max(24, h - 8);
        sbW = sbWidth;
        int areaX, areaW;
        if (sbRight) {
            areaX = px + 6;
            areaW = Math.max(160, pw - 12 - sbWidth - 4);
            sbX = areaX + areaW + 4;
        } else {
            sbX = px + 6;
            areaX = sbX + sbWidth + 4;
            areaW = Math.max(160, pw - 12 - sbWidth - 4);
        }
        renderSidebar(g, mx, my, sbOpen, sbRight);

        int listW = Math.max(140, Math.min(240, (areaW - 6) * 2 / 5));
        journalListX = areaX;
        g.fill(areaX, y, areaX + listW, y + h, 0xF0181E28);
        g.fill(areaX + 4 + listW, y, areaX + areaW, y + h, 0xF0181E28);
        int content = 4 + 16 + (StudioSession.issues.isEmpty() ? 16 : StudioSession.issues.size() * 24)
                + 6 + 14 + Math.max(1, StudioSession.history.size()) * 22 + 8;
        listMax = Math.max(0, content - h);
        listScroll = Math.max(0, Math.min(listScroll, listMax));
        if (!StudioSession.issues.isEmpty()) {
            journal = Math.max(0, Math.min(StudioSession.issues.size() - 1, journal));
        }
        journalHits.clear();
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        g.enableScissor(areaX, y, areaX + listW, y + h);
        int row = y + 4 - listScroll;
        g.drawString(this.font, Messages.get("studio.active"), areaX + 8, row, GOLD, false);
        row += 16;
        if (StudioSession.issues.isEmpty()) {
            g.drawString(this.font, Messages.get("log.empty"), areaX + 8, row, MUTED, false);
            row += 16;
        }
        for (int i = 0; i < StudioSession.issues.size(); i++) {
            ScriptLog.Issue issue = StudioSession.issues.get(i);
            if (row + 24 >= y && row <= y + h) {
                journalHits.add(new JournalHit(row, 22, 0, i));
                boolean on = historySel < 0 && i == journal;
                g.fill(areaX + 4, row, areaX + listW - 4, row + 22, on ? 0xFF2E3A4E : ROW);
                String where = issue.file().isEmpty() ? "—" : issue.file();
                if (issue.line() > 0) {
                    where = where + ":" + issue.line();
                }
                // Головы редакторов, сидящих в этом проблемном скрипте
                int headRight = areaX + listW - 6;
                if (!issue.file().isEmpty()) {
                    String fullPath = "scripts/" + issue.file();
                    for (StudioExplorerPacket.ActiveEditor ed : StudioSession.activeEditors) {
                        if (!ed.path().equals(fullPath)) continue;
                        if (headRight - 11 < areaX + 48) break;
                        headRight -= 10;
                        int pc = peerColor(ed.name());
                        g.fill(headRight - 1, row + 2, headRight + 9, row + 12, pc);
                        blitHead(g, ed.id(), headRight, row + 3, 8);
                        if (hover(mx, my, headRight - 1, row + 2, 10, 10)) {
                            tip = ed.name();
                            tipX = mx + 8;
                            tipY = my + 12;
                        }
                        headRight -= 2;
                    }
                }
                int titleMaxW = Math.max(24, headRight - (areaX + 8));
                g.drawString(this.font, trim(where, titleMaxW), areaX + 8, row + 2, on ? GOLD : TEXT, false);
                g.drawString(this.font, trim(com.scriptcraft.lang.Phrase.forClient(issue.reason()), listW - 18), areaX + 8, row + 12, MUTED, false);
            }
            row += 24;
        }
        row += 6;
        g.drawString(this.font, Messages.get("studio.history"), areaX + 8, row, GOLD, false);
        row += 14;
        if (StudioSession.history.isEmpty()) {
            g.drawString(this.font, "—", areaX + 8, row, MUTED, false);
        }
        for (int i = StudioSession.history.size() - 1; i >= 0; i--) {
            if (row + 22 >= y && row <= y + h) {
                journalHits.add(new JournalHit(row, 22, 1, i));
                boolean on = i == historySel;
                if (on) {
                    g.fill(areaX + 4, row, areaX + listW - 4, row + 20, 0xFF2E3A4E);
                }
                g.drawString(this.font, trim(com.scriptcraft.lang.Phrase.forClient(StudioSession.history.get(i).title), listW - 18), areaX + 8, row + 4, on ? GOLD : MUTED, false);
            }
            row += 22;
        }
        g.disableScissor();
        journalListSb.draw(g, areaX + listW - 5, y + 2, 4, h - 4, listScroll, listMax, h, mx, my);
        journalListW = listW;
        journalY = y;
        journalH = h;
        if (historySel >= 0 && historySel < StudioSession.history.size()) {
            StudioSession.Note note = StudioSession.history.get(historySel);
            boolean code = !note.lines.isEmpty();
            String locBody = com.scriptcraft.lang.Phrase.forClient(note.body);
            List<String> rows = code ? note.lines : noteBody(locBody);
            drawJournalDetail(g, mx, my, y, h, areaX, areaW, listW, note.file, rows, code ? note.firstLine : 0,
                    code ? note.line : -1, code ? locBody : "", code, historySel + 1);
            return;
        }
        if (StudioSession.issues.isEmpty()) {
            g.drawString(this.font, Messages.get("log.empty"), areaX + 8 + listW, y + 8, MUTED, false);
            codeMax = 0;
            return;
        }
        ScriptLog.Issue current = StudioSession.issues.get(journal);
        List<String> live = current.file().isEmpty() ? null : StudioSession.liveLines(current.file());
        ScriptLog.Slice slice = slice(current.file());
        List<String> rows = live != null && !live.isEmpty() ? live : (slice == null ? List.of() : slice.lines());
        int firstLine = live != null && !live.isEmpty() ? 1 : (slice == null ? 0 : slice.firstLine());
        drawJournalDetail(g, mx, my, y, h, areaX, areaW, listW, current.file(), rows, firstLine, current.line(),
                com.scriptcraft.lang.Phrase.forClient(current.reason()), !rows.isEmpty(), -journal - 1);
    }

    private void drawJournalDetail(GuiGraphics g, int mx, int my, int y, int h, int areaX, int areaW, int listW,
                                   String file, List<String> rows,
                                   int firstNumber, int highlight, String reason, boolean numbers, int stamp) {
        if (journalStamp != stamp) {
            journalStamp = stamp;
            clearJournalSelection();
            journalScrollX = 0;
        }
        journalLines.clear();
        journalNumbers = numbers;
        journalCurReason = reason == null ? "" : reason;
        int codeX = areaX + 8 + listW;
        int codeW = Math.max(40, areaW - listW - 12);
        journalTextX = codeX;
        journalTextW = codeW;
        drawCopyButtons(g, mx, my, codeX, y, codeW, file, highlight);
        journalViewTop = y + 18;

        // Перенос текста причины на 1..3 строки без обрезки, чтобы можно было выделить любое слово/строку ошибки
        List<String> reasonLines = new ArrayList<>();
        if (reason != null && !reason.isBlank()) {
            String fullReason = Messages.get("log.reason") + ": " + reason;
            int maxW = Math.max(48, codeW - 10);
            for (var seq : this.font.split(Component.literal(fullReason), maxW)) {
                StringBuilder sb = new StringBuilder();
                seq.accept((idx, style, cp) -> {
                    sb.appendCodePoint(cp);
                    return true;
                });
                reasonLines.add(sb.toString());
                if (reasonLines.size() >= 6) break;
            }
        }
        int footerH = reasonLines.isEmpty() ? 4 : (reasonLines.size() * LINE_H + 8);
        journalViewBottom = Math.max(journalViewTop + LINE_H, y + h - footerH);
        int viewH = journalViewBottom - journalViewTop;
        codeMax = Math.max(0, rows.size() * LINE_H - viewH);
        codeScroll = Math.max(0, Math.min(codeScroll, codeMax));

        int maxLinePx = 0;
        for (String lineStr : rows) {
            maxLinePx = Math.max(maxLinePx, journalWidth(lineStr, lineStr.length(), !numbers));
        }
        int contentAreaW = Math.max(20, codeW - (numbers ? 44 : 12));
        journalMaxScrollX = Math.max(0, maxLinePx - contentAreaW + 16);
        journalScrollX = Math.max(0, Math.min(journalScrollX, journalMaxScrollX));

        List<StudioLivePacket.Peer> filePeers = (file == null || file.isEmpty()) ? List.of() : StudioSession.peers(file);
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        g.enableScissor(codeX, journalViewTop, codeX + codeW, journalViewBottom);
        if (rows.isEmpty()) {
            journalLine(g, journalViewTop + 4, codeX + 6, Messages.get("log.no_file"), MUTED, true, true, false);
        } else {
            int ly = journalViewTop - codeScroll;
            for (int i = 0; i < rows.size(); i++) {
                int number = firstNumber + i;
                int zeroLine = number - 1;
                boolean visible = ly + LINE_H > journalViewTop && ly < journalViewBottom;
                String lineStr = rows.get(i);
                if (visible && numbers && number == highlight) {
                    g.fill(codeX, ly - 1, codeX + codeW, ly + LINE_H - 1, 0x66D25A5A);
                }
                int textX = codeX + (numbers ? 38 : 6) - journalScrollX;
                // Живое выделение других редакторов в этой строке
                if (visible && numbers && !filePeers.isEmpty()) {
                    for (StudioLivePacket.Peer peer : filePeers) {
                        if (selfId != null && selfId.equals(peer.id())) continue;
                        int[] span = peerSpan(peer, zeroLine, lineStr.length());
                        if (span != null && span[1] > span[0]) {
                            int x0 = textX + journalWidth(lineStr, span[0], false);
                            int x1 = textX + journalWidth(lineStr, span[1], false);
                            g.fill(x0, ly - 1, Math.max(x1, x0 + 2), ly + LINE_H - 1, (peerColor(peer) & 0xFFFFFF) | 0x55000000);
                        }
                    }
                }
                journalLine(g, ly, textX, lineStr, TEXT, !numbers, visible, false);
                // Живые курсоры редакторов в строке
                if (visible && numbers && !filePeers.isEmpty()) {
                    for (StudioLivePacket.Peer peer : filePeers) {
                        if (peer.line() != zeroLine) continue;
                        int pc = peerColor(peer);
                        int cx = textX + journalWidth(lineStr, Math.min(Math.max(0, peer.col()), lineStr.length()), false);
                        g.fill(cx, ly - 1, cx + 2, ly + LINE_H - 1, pc);
                        g.fill(cx - 1, ly - 2, cx + 3, ly, pc);
                    }
                }
                if (visible && numbers) {
                    // Перекрываем gutter поверх горизонтально прокрученного текста
                    g.fill(codeX, ly - 1, codeX + 35, ly + LINE_H - 1, number == highlight ? 0xFF43242B : 0xF0181E28);
                    String num = Integer.toString(number);
                    g.drawString(this.font, num, codeX + 32 - this.font.width(num), ly, number == highlight ? RED : MUTED, false);
                    for (StudioLivePacket.Peer peer : filePeers) {
                        if (peer.line() != zeroLine) continue;
                        int pc = peerColor(peer);
                        g.fill(codeX + 1, ly, codeX + 11, ly + 10, pc);
                        blitHead(g, peer.id(), codeX + 2, ly + 1, 8);
                        if (hover(mx, my, codeX + 1, ly, 10, 10)) {
                            tip = peer.name() + " (Ln " + number + ")";
                            tipX = mx + 8;
                            tipY = my + 12;
                        }
                        break;
                    }
                }
                ly += LINE_H;
            }
        }
        g.disableScissor();
        journalCodeSb.draw(g, codeX + codeW - 5, journalViewTop, 4, viewH, codeScroll, codeMax, viewH, mx, my);
        if (!reasonLines.isEmpty()) {
            int fy = journalViewBottom + 2;
            g.fill(codeX, fy - 2, codeX + codeW, y + h, 0xCC1E151B);
            g.fill(codeX, fy - 2, codeX + codeW, fy - 1, 0x88D25A5A);
            for (String rl : reasonLines) {
                journalLine(g, fy + 2, codeX + 4, rl, 0xFFF0C2C2, true, true, true);
                fy += LINE_H;
            }
        }
    }

    private void drawCopyButtons(GuiGraphics g, int mx, int my, int x, int y, int width, String file, int highlightLine) {
        boolean hasSel = hasJournalSelection();
        String copy = hasSel ? Messages.get("studio.copy_sel") : Messages.get("studio.copy");
        String all = Messages.get("studio.copy_all");
        copyBtnW = this.font.width(copy) + 10;
        copyAllW = this.font.width(all) + 10;
        copyBtnX = x;
        copyBtnY = y + 3;
        paintJournalButton(g, mx, my, copyBtnX, copyBtnY, copyBtnW, copy, Messages.get("studio.copy_hint"));
        if (hasSel) {
            border(g, copyBtnX, copyBtnY, copyBtnW, 12, GOLD);
        }
        int next = copyBtnX + copyBtnW + 4;
        if (next + copyAllW <= x + width) {
            copyAllX = next;
            paintJournalButton(g, mx, my, copyAllX, copyBtnY, copyAllW, all, Messages.get("studio.copy_all_hint"));
            next += copyAllW + 4;
        } else {
            copyAllX = -1;
        }
        openEdX = -1;
        openEdFile = file;
        openEdLine = highlightLine;
        if (file != null && !file.isEmpty()) {
            String editLbl = "✎ " + Messages.get("studio.open_in_editor");
            openEdW = this.font.width(editLbl) + 10;
            if (next + openEdW <= x + width) {
                openEdX = next;
                paintJournalButton(g, mx, my, openEdX, copyBtnY, openEdW, editLbl, Messages.get("studio.open_in_editor_hint"));
                next += openEdW + 6;
            }
            // Головы редакторов справа сверху над кодом в Журнале
            int rx = x + width - 2;
            String fullPath = "scripts/" + file;
            for (StudioExplorerPacket.ActiveEditor ed : StudioSession.activeEditors) {
                if (!ed.path().equals(fullPath)) continue;
                rx -= 13;
                if (rx < next + 4) break;
                int pc = peerColor(ed.name());
                g.fill(rx - 1, copyBtnY, rx + 11, copyBtnY + 12, pc);
                blitHead(g, ed.id(), rx, copyBtnY + 1, 10);
                if (hover(mx, my, rx - 1, copyBtnY, 12, 12)) {
                    tip = ed.name();
                    tipX = mx - this.font.width(tip) - 6;
                    tipY = my + 14;
                }
            }
        }
    }

    private void paintJournalButton(GuiGraphics g, int mx, int my, int x, int y, int w, String label, String hint) {
        boolean hot = hover(mx, my, x, y, w, 12);
        g.fill(x, y, x + w, y + 12, hot ? 0xFF2E3A4E : ROW);
        g.drawString(this.font, label, x + 5, y + 2, hot ? GOLD : TEXT, false);
        if (hot) {
            tip = hint;
            tipX = mx + 8;
            tipY = my;
        }
    }

    private void journalLine(GuiGraphics g, int y, int x, String text, int color, boolean plain, boolean visible, boolean footer) {
        int index = journalLines.size();
        String shown = text == null ? "" : text;
        journalLines.add(new JLine(y, x, shown, plain, footer));
        if (!visible) {
            return;
        }
        paintJournalSelection(g, index, y, x, shown, plain);
        if (plain) {
            g.drawString(this.font, shown, x, y, color, false);
        } else {
            ScriptColors.draw(g, this.font, shown, x, y, color, 8000);
        }
    }

    private void paintJournalSelection(GuiGraphics g, int index, int y, int x, String text, boolean plain) {
        if (selA < 0 || selB < 0) {
            return;
        }
        int a = selA;
        int b = selB;
        int ca = colA;
        int cb = colB;
        if (a > b || (a == b && ca > cb)) {
            int swap = a;
            a = b;
            b = swap;
            swap = ca;
            ca = cb;
            cb = swap;
        }
        if (index < a || index > b) {
            return;
        }
        int from = index == a ? ca : 0;
        int to = index == b ? cb : text.length();
        from = Math.max(0, Math.min(from, text.length()));
        to = Math.max(from, Math.min(to, text.length()));
        if (from == to) {
            return;
        }
        int x0 = x + journalWidth(text, from, plain);
        int x1 = x + journalWidth(text, to, plain);
        g.fill(x0, y, Math.max(x0 + 1, x1), y + LINE_H - 1, 0x883A6EA8);
    }

    private int journalWidth(String text, int count, boolean plain) {
        count = Math.max(0, Math.min(count, text.length()));
        if (plain) {
            return this.font.width(text.substring(0, count));
        }
        return ScriptColors.width(this.font, text, count);
    }

    private int historySel = -1;
    private final java.util.ArrayList<JournalHit> journalHits = new java.util.ArrayList<>();
    private final List<JLine> journalLines = new ArrayList<>();
    private int selA = -1;
    private int selB = -1;
    private int colA;
    private int colB;
    private int journalStamp = Integer.MIN_VALUE;
    private int copyBtnX;
    private int copyBtnY = -1;
    private int copyBtnW;
    private int copyAllX = -1;
    private int copyAllW;
    private int openEdX = -1;
    private int openEdW;
    private String openEdFile;
    private int openEdLine;
    private int journalListX;
    private long lastJournalClickAt;
    private int lastJournalClickIdx = -1;
    private int journalTextX = -1;
    private int journalTextW;
    private int journalViewTop;
    private int journalViewBottom;
    private int journalScrollX, journalMaxScrollX;
    private boolean journalNumbers;
    private String journalCurReason = "";
    private int journalClickCount;
    private int journalLastClickLine = -1;
    private long journalLastClickAt;

    // Контекстное меню копирования/выделения для Журнала и Истории
    private boolean selCtxOpen;
    private int selCtxX, selCtxY;
    private long selCtxOpenedAt;
    private int selCtxMode; // 0 = journal detail, 1 = journal list, 2 = history modal
    private int selCtxLineIdx = -1;

    private record JLine(int y, int x, String text, boolean plain, boolean footer) {
    }

    private static List<String> noteBody(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.asList(body.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1));
    }

    private record JournalHit(int y, int h, int kind, int index) {
    }

    private int journalListW, journalY, journalH, listMax, codeMax;

    private int gutterW() {
        return StudioSession.optLineNumbers ? GUTTER_W : 18;
    }

    private void renderEditor(GuiGraphics g, int mx, int my) {
        ScriptDocument doc = script();
        StudioLinter.schedule(doc);
        int y = contentY() + TOOL_H;
        int status = 18;
        int h = py + ph - y - status;
        int gw = gutterW();
        boolean sbOpen = ClientUiSettings.sidebarOpen();
        boolean sbRight = ClientUiSettings.sidebarRight();
        int sbWidth = sbOpen ? Math.min(ClientUiSettings.sidebarWidth(), Math.max(110, pw / 2)) : 20;
        sbY = y + 2;
        sbH = Math.max(24, h - 4);
        sbW = sbWidth;
        if (sbRight) {
            editorX = px + 6;
            editorW = Math.max(80, pw - 12 - sbWidth - 4);
            sbX = editorX + editorW + 4;
        } else {
            sbX = px + 6;
            editorX = sbX + sbWidth + 4;
            editorW = Math.max(80, pw - 12 - sbWidth - 4);
        }
        editorY = y + 2;
        editorH = Math.max(24, h - 4);
        renderSidebar(g, mx, my, sbOpen, sbRight);
        g.fill(editorX, editorY, editorX + editorW, editorY + editorH, 0xF50C1018);
        border(g, editorX, editorY, editorW, editorH, 0xFF212B3C);
        UUID edSelfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo viewLock = doc.loaded
                ? StudioSession.findDocForeignLock(doc, edSelfId, StudioExplorerPacket.PERM_VIEW)
                : null;
        if (!doc.loaded) {
            long waitMs = System.currentTimeMillis() - doc.openedAtMs;
            if (waitMs > 3000L && !doc.retriedRead && this.minecraft != null && this.minecraft.getConnection() != null) {
                doc.retriedRead = true;
                if (doc.genericFile) {
                    String rel = doc.name.startsWith("@") ? doc.name.substring(1) : doc.name;
                    ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.READ_FILE, rel, ""));
                } else {
                    ModNetwork.sendToServer(new ScriptDataPacket.Read(doc.name));
                }
            }
            g.drawString(this.font, Messages.get("studio.loading"), editorX + 10, editorY + 10, MUTED, false);
        } else if (viewLock != null) {
            String msg = String.format(Locale.ROOT, Messages.get("studio.lock.locked_overlay"), viewLock.ownerName());
            int cardW = Math.min(editorW - 24, Math.max(220, this.font.width(msg) + 32));
            int cardH = 54;
            int cx = editorX + (editorW - cardW) / 2;
            int cy = editorY + (editorH - cardH) / 2;
            g.fill(cx, cy, cx + cardW, cy + cardH, 0xFF141824);
            border(g, cx, cy, cardW, cardH, RED);
            g.drawString(this.font, trim(msg, cardW - 16), cx + 14, cy + 14, 0xFFFFB4B8, false);
            String hint = viewLock.canCopy()
                    ? ""
                    : Messages.get("studio.lock.perm_view_desc");
            if (!hint.isEmpty()) {
                g.drawString(this.font, trim(hint, cardW - 20), cx + 14, cy + 30, MUTED, false);
            }
        } else if (StudioVariablesEditor.isVisualActive(doc)) {
            try {
                StudioVariablesEditor.render(g, this.font, doc, editorX, editorY, editorW, editorH, mx, my);
            } catch (Throwable t) {
                drainScissorSafe(g);
                recoverFromViewCrash("Variables Editor", t);
                StudioSession.active = StudioSession.HOME;
            }
        } else if (StudioSession.guiEditorMode && !doc.genericFile && !doc.isImage && !doc.isAudio) {
            try {
                StudioUniversalEditor.render(g, this.font, doc, editorX, editorY, editorW, editorH, this.width, this.height, mx, my);
            } catch (Throwable t) {
                drainScissorSafe(g);
                StudioSession.guiEditorMode = false;
                recoverFromViewCrash("Visual Editor", t);
            }
        } else if (doc.isAudio) {
            try {
                StudioAudioPlayer.render(g, this.font, doc, editorX, editorY, editorW, editorH, mx, my);
            } catch (Throwable t) {
                drainScissorSafe(g);
                recoverFromViewCrash("Audio Player", t);
                doc.isAudio = false;
            }
        } else if (doc.geoPreviewMode && !doc.isImage) {
            try {
                StudioGeoViewer.render(g, this.font, doc, editorX, editorY, editorW, editorH, mx, my);
            } catch (Throwable t) {
                drainScissorSafe(g);
                doc.geoPreviewMode = false;
                recoverFromViewCrash("3D Model Viewer", t);
            }
        } else if (doc.isImage && doc.imageId != null) {
            boolean canPreview3D = doc.imageW >= 64
                    && (doc.imageW == doc.imageH || doc.imageW == doc.imageH * 2
                        || doc.name.toLowerCase(Locale.ROOT).contains("skin"));
            if (canPreview3D) {
                boolean ru = !"en".equalsIgnoreCase(ClientUiSettings.language());
                String[] modes = {ru ? "2D PNG" : "2D PNG", "3D Steve", "3D Alex"};
                int bx = editorX + 10;
                int by = editorY + 8;
                for (int m = 0; m < modes.length; m++) {
                    int bw = this.font.width(modes[m]) + 12;
                    boolean selMode = imgSkin3dMode == m;
                    boolean hotMode = hover(mx, my, bx, by, bw, 15);
                    g.fill(bx, by, bx + bw, by + 15, selMode ? 0xFF1E3A5F : (hotMode ? 0xFF27344A : 0xFF151C28));
                    border(g, bx, by, bw, 15, selMode ? ACCENT : (hotMode ? EDGE_HOT : EDGE));
                    g.drawString(this.font, modes[m], bx + 6, by + 4, selMode ? TEXT : MUTED, false);
                    bx += bw + 4;
                }
            } else {
                imgSkin3dMode = 0;
            }
            if (imgSkin3dMode > 0 && canPreview3D) {
                float cx = editorX + editorW * 0.5f + imgSkinPanX;
                float footY = editorY + editorH * 0.78f + imgSkinPanY;
                float sc = Math.max(24f, Math.min(editorW, editorH) * 0.30f);
                String rawRel = doc.name.startsWith("@") ? doc.name.substring(1) : doc.name;
                String spec = StudioExplorerHelper.deriveTextureSpec(rawRel);
                net.minecraft.resources.ResourceLocation skinTex = !spec.isEmpty()
                        ? ClientSkinManager.resolveSpec(spec, imgSkin3dMode == 2 ? "slim" : "wide", true, "", "", java.util.List.of(), 0).texture()
                        : doc.imageId;
                GuiEntityRenderer.renderSkinTexture3DPreview(g, skinTex, imgSkin3dMode == 2, true,
                        imgSkinYaw, imgSkinPitch, cx, footY, sc);
                String hint = (!"en".equalsIgnoreCase(ClientUiSettings.language())
                        ? "ЛКМ — вращение · ПКМ — сдвиг · " : "LMB — rotate · RMB — pan · ")
                        + doc.imageW + " × " + doc.imageH + " px";
                g.drawString(this.font, hint, editorX + (editorW - this.font.width(hint)) / 2, editorY + editorH - 18, MUTED, false);
            } else {
                int maxW = Math.max(32, editorW - 32);
                int maxH = Math.max(32, editorH - 48);
                float scale = Math.min(4f, Math.min(maxW / (float) Math.max(1, doc.imageW), maxH / (float) Math.max(1, doc.imageH)));
                int dw = Math.max(1, Math.round(doc.imageW * scale));
                int dh = Math.max(1, Math.round(doc.imageH * scale));
                int ix = editorX + (editorW - dw) / 2;
                int iy = editorY + (editorH - dh - 14) / 2 + (canPreview3D ? 6 : 0);
                g.fill(ix - 3, iy - 3, ix + dw + 3, iy + dh + 3, 0xFF1A2232);
                border(g, ix - 3, iy - 3, dw + 6, dh + 6, EDGE_HOT);
                g.blit(doc.imageId, ix, iy, dw, dh, 0, 0, doc.imageW, doc.imageH, doc.imageW, doc.imageH);
                String dim = doc.imageW + " × " + doc.imageH + " px";
                g.drawString(this.font, dim, editorX + (editorW - this.font.width(dim)) / 2, iy + dh + 8, MUTED, false);
            }
        } else {
            int textW = Math.max(40, editorW - gw - 8 - BAR_W);
            horizMax = Math.max(0, cachedMaxLinePx(doc) - textW + 8);
            boolean wide = horizMax > 0;
            int view = Math.max(1, (editorH - (wide ? BAR_W : 0)) / LINE_H);
            if (doc.followCaret) {
                doc.ensureVisible(view, LINE_H);
                revealCaret(doc, textW);
                doc.followCaret = false;
            }
            int maxScroll = Math.max(0, doc.lines.size() - view);
            scrollMax = maxScroll;
            if (doc.scroll > maxScroll) {
                doc.scroll = maxScroll;
            }
            if (doc.horiz > horizMax) {
                doc.horiz = horizMax;
            }
            int textRight = editorX + editorW - BAR_W;
            int textBottom = editorY + editorH - (wide ? BAR_W : 0);

            // Фон левой полосы номеров строк (gutter) и разделитель
            g.fill(editorX + 1, editorY + 1, editorX + gw - 4, textBottom, 0xFF111722);
            g.fill(editorX + gw - 4, editorY + 1, editorX + gw - 3, textBottom, 0xFF222C3E);

            // Собираем ошибки текущего скрипта (живой фоновый линтер + /sc reload при немодифицированном буфере)
            Map<Integer, String> lineErrors = new HashMap<>();
            Map<Integer, StudioLinter.Severity> lineSeverity = new HashMap<>();
            boolean showYellow = ClientUiSettings.yellowLinter();
            List<StudioLinter.Diagnostic> lintDiags = StudioLinter.getDiagnostics(doc);
            Map<Integer, List<StudioLinter.Diagnostic>> lintByLine = new HashMap<>();
            for (StudioLinter.Diagnostic d : lintDiags) {
                if (!showYellow && d.severity() != StudioLinter.Severity.ERROR) continue;
                int ln0 = d.line() - 1;
                if (ln0 < 0 || ln0 >= doc.lines.size()) continue;
                lintByLine.computeIfAbsent(ln0, k -> new ArrayList<>()).add(d);
                StudioLinter.Severity prev = lineSeverity.get(ln0);
                if (prev == null || d.severity().ordinal() < prev.ordinal()) {
                    lineSeverity.put(ln0, d.severity());
                    String tag = switch (d.severity()) {
                        case ERROR -> "[ERROR] ";
                        case WARNING -> "[WARN] ";
                        case INFO -> "[INFO] ";
                    };
                    lineErrors.put(ln0, tag + d.message());
                }
            }
            if (!doc.dirty()) {
                for (ScriptLog.Issue issue : StudioSession.issues) {
                    if (issue.file().equals(doc.name) && issue.line() > 0 && issue.line() <= doc.lines.size()) {
                        int ln0 = issue.line() - 1;
                        lineSeverity.put(ln0, StudioLinter.Severity.ERROR);
                        lineErrors.put(ln0, "[ERROR] " + com.scriptcraft.lang.Phrase.forClient(issue.reason()));
                    }
                }
            }
            int[] pairMatch = ClientUiSettings.autoClose() ? doc.matchingBracket() : null;
            String errorHover = null;
            UUID selfId = this.minecraft.player == null ? null : this.minecraft.player.getUUID();
            List<StudioExplorerPacket.RangeLockInfo> docRanges = StudioSession.docRangeLocks(doc);
            String rangeHoverTip = null;

            for (int i = doc.scroll; i < doc.lines.size(); i++) {
                int ly = editorY + (i - doc.scroll) * LINE_H + 2;
                if (ly > textBottom) {
                    break;
                }
                StudioExplorerPacket.RangeLockInfo lineRange = null;
                for (StudioExplorerPacket.RangeLockInfo rl : docRanges) {
                    if (i >= rl.startLine() && i <= rl.endLine()) {
                        lineRange = rl;
                        break;
                    }
                }
                if (lineRange != null) {
                    boolean ownRange = selfId != null && selfId.equals(lineRange.ownerId());
                    int tintCol = ownRange ? 0x14F0B85B : 0x18E56B6F;
                    int barCol = ownRange ? 0xAAF0B85B : 0xBBE56B6F;
                    g.fill(editorX + gw - 3, ly - 1, textRight, ly + LINE_H - 1, tintCol);
                    g.fill(editorX + gw - 3, ly - 1, editorX + gw - 1, ly + LINE_H - 1, barCol);
                    if (my >= ly - 1 && my < ly + LINE_H - 1 && mx >= editorX && mx < textRight) {
                        rangeHoverTip = String.format(Locale.ROOT, Messages.get("studio.lock.range_tip"),
                                lineRange.startLine() + 1, lineRange.endLine() + 1, lineRange.ownerName());
                    }
                }
                if (lineErrors.containsKey(i)) {
                    StudioLinter.Severity sev = lineSeverity.getOrDefault(i, StudioLinter.Severity.ERROR);
                    int bgCol = sev == StudioLinter.Severity.ERROR ? 0x2AE55050
                            : (sev == StudioLinter.Severity.WARNING ? 0x22F59E0B : 0x1E38BDF8);
                    g.fill(editorX + 1, ly - 1, textRight, ly + LINE_H - 1, bgCol);
                } else if (i == doc.line && StudioSession.optActiveLine) {
                    g.fill(editorX + 1, ly - 1, textRight, ly + LINE_H - 1, lineRange != null ? 0x88162031 : 0xFF162031);
                    g.fill(editorX + 1, ly - 1, editorX + 3, ly + LINE_H - 1, GOLD);
                }
                if (lineErrors.containsKey(i) && my >= ly - 1 && my < ly + LINE_H - 1 && mx >= editorX && mx < textRight) {
                    errorHover = lineErrors.get(i);
                }
            }
            List<int[]> searchMatches = (StudioSession.toolPanelOpen && !findField.value().isEmpty())
                    ? doc.findAllMatches(findField.value(), StudioSession.optMatchCase, StudioSession.optWholeWord)
                    : List.of();
            List<StudioLivePacket.Peer> roomPeers = StudioSession.peers(doc.name);
            StudioLivePacket.Peer hoveredPeer = null;
            String peerHover = null;
            g.enableScissor(editorX + gw - 2, editorY + 1, textRight, textBottom);
            for (int i = doc.scroll; i < doc.lines.size(); i++) {
                int ly = editorY + (i - doc.scroll) * LINE_H + 2;
                if (ly > textBottom) {
                    break;
                }
                String line = doc.lines.get(i);
                if (peerHover == null && my >= ly - 1 && my < ly + LINE_H - 1 && mx >= editorX && mx < textRight) {
                    peerHover = peerNames(roomPeers, selfId, i);
                    if (peerHover != null) {
                        for (StudioLivePacket.Peer p : roomPeers) {
                            if (p.line() == i && (selfId == null || !selfId.equals(p.id()))) {
                                hoveredPeer = p;
                                break;
                            }
                        }
                    }
                }
                for (StudioLivePacket.Peer peer : roomPeers) {
                    if (selfId != null && selfId.equals(peer.id())) {
                        continue;
                    }
                    int[] span = peerSpan(peer, i, line.length());
                    if (span != null && span[1] > span[0]) {
                        int x0 = textX(line, span[0]);
                        int x1 = textX(line, span[1]);
                        g.fill(x0, ly - 1, Math.max(x1, x0 + 2), ly + LINE_H - 1, (peerColor(peer) & 0xFFFFFF) | 0x55000000);
                    }
                }
                if (!searchMatches.isEmpty()) {
                    for (int[] m : searchMatches) {
                        if (m[0] == i) {
                            int x0 = textX(line, m[1]);
                            int x1 = textX(line, m[2]);
                            g.fill(x0, ly - 1, Math.max(x1, x0 + 2), ly + LINE_H - 1, 0x66F0B85B);
                        }
                    }
                }
                int[] sel = doc.selectionOn(i);
                if (sel != null) {
                    int x0 = textX(line, sel[0]);
                    int x1 = textX(line, sel[1]);
                    g.fill(x0, ly - 1, Math.max(x1, x0 + 2), ly + LINE_H - 1, 0x883A6EA5);
                }
                if (StudioSession.optSyntax) {
                    for (ScriptMarkup.Mark mark : ScriptMarkup.of(line)) {
                        int x0 = textX(line, mark.from());
                        int x1 = textX(line, mark.to());
                        int color = switch (mark.kind()) {
                            case EVENT -> YELLOW;
                            case QUOTE -> QUOTE;
                            default -> BLUE;
                        };
                        g.fill(x0, ly - 1, Math.max(x1, x0 + 1), ly + LINE_H - 1, color);
                        if (StudioSession.optTexturePreview && mark.kind() == ScriptMarkup.Kind.RESOURCE
                                && hover(mx, my, x0, ly - 1, Math.max(1, x1 - x0), LINE_H)) {
                            TexturePreview.Image image = TexturePreview.lookup(mark.token());
                            if (image != null) {
                                preview = image;
                                previewX = mx + 12;
                                previewY = my + 12;
                            }
                        }
                    }
                }
                ScriptColors.draw(g, this.font, line, editorX + gw - doc.horiz, ly, TEXT, doc.horiz + textW, StudioSession.optQuoteColors);
                // Компактный ненавязчивый бейдж на первой строке заблокированного поля
                for (StudioExplorerPacket.RangeLockInfo rl : docRanges) {
                    if (rl.startLine() == i) {
                        boolean ownRange = selfId != null && selfId.equals(rl.ownerId());
                        String rBadge = "🔒 " + rl.ownerName() + " (" + (rl.startLine() + 1) + "–" + (rl.endLine() + 1) + ")";
                        int rw = this.font.width(rBadge) + 8;
                        int rx = textRight - rw - 4;
                        int lineEndPx = textX(line, line.length()) + 10;
                        if (rx > lineEndPx && rx > editorX + gw + 20) {
                            g.fill(rx, ly - 1, rx + rw, ly + LINE_H - 2, ownRange ? 0x33F0B85B : 0x38E56B6F);
                            g.drawString(this.font, rBadge, rx + 4, ly, ownRange ? 0xCCF0B85B : 0xDDE56B6F, false);
                        }
                        break;
                    }
                }
                // Подсветка парных скобок и кавычек
                if (pairMatch != null) {
                    if (pairMatch[0] == i && pairMatch[1] < line.length()) {
                        int bx0 = textX(line, pairMatch[1]);
                        int bx1 = textX(line, pairMatch[1] + 1);
                        g.fill(bx0, ly - 1, Math.max(bx1, bx0 + 5), ly + LINE_H - 1, 0x44F0B85B);
                        border(g, bx0, ly - 1, Math.max(5, bx1 - bx0), LINE_H, 0xAAF0B85B);
                    }
                    if (pairMatch[2] == i && pairMatch[3] < line.length()) {
                        int bx0 = textX(line, pairMatch[3]);
                        int bx1 = textX(line, pairMatch[3] + 1);
                        g.fill(bx0, ly - 1, Math.max(bx1, bx0 + 5), ly + LINE_H - 1, 0x4458A6FF);
                        border(g, bx0, ly - 1, Math.max(5, bx1 - bx0), LINE_H, 0xAA58A6FF);
                    }
                }
                // Волнистое подчёркивание ошибок/предупреждений/подсказок (живой линтер + /sc reload)
                if (lineErrors.containsKey(i)) {
                    List<StudioLinter.Diagnostic> rowDiags = lintByLine.get(i);
                    boolean drewRed = false;
                    if (rowDiags != null && !rowDiags.isEmpty()) {
                        for (StudioLinter.Diagnostic d : rowDiags) {
                            int c0 = Math.max(0, Math.min(line.length(), d.colStart()));
                            int c1 = Math.max(c0 + 1, Math.min(line.length(), d.colEnd() > d.colStart() ? d.colEnd() : line.length()));
                            int ux0 = textX(line, c0);
                            int ux1 = Math.max(ux0 + 12, textX(line, c1));
                            int scol = d.severity() == StudioLinter.Severity.ERROR ? RED
                                    : (d.severity() == StudioLinter.Severity.WARNING ? 0xFFF59E0B : 0xFF38BDF8);
                            if (d.severity() == StudioLinter.Severity.ERROR) drewRed = true;
                            drawSquiggly(g, ux0, ly + LINE_H - 2, ux1, scol);
                        }
                    }
                    if (!drewRed && lineSeverity.get(i) == StudioLinter.Severity.ERROR) {
                        int lead = 0;
                        while (lead < line.length() && (line.charAt(lead) == ' ' || line.charAt(lead) == '\t')) lead++;
                        int endTrim = line.length();
                        while (endTrim > lead && Character.isWhitespace(line.charAt(endTrim - 1))) endTrim--;
                        int ux0 = textX(line, lead);
                        int ux1 = Math.max(ux0 + 14, textX(line, endTrim));
                        drawSquiggly(g, ux0, ly + LINE_H - 2, ux1, RED);
                    }
                }
                if (i == doc.line) {
                    float pulse = 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 180.0));
                    int cx = textX(line, Math.min(doc.col, line.length()));
                    g.fill(cx, ly - 1, cx + 1, ly + LINE_H - 2, withAlpha(TEXT, pulse));
                }
                // Курсор второго разработчика — только тонкая цветная полоска с шапочкой (голова рисуется в gutter и не перекрывает текст)
                for (StudioLivePacket.Peer peer : roomPeers) {
                    if ((selfId != null && selfId.equals(peer.id())) || peer.line() != i) {
                        continue;
                    }
                    int pc = peerColor(peer);
                    int cx = textX(line, Math.min(Math.max(0, peer.col()), line.length()));
                    g.fill(cx, ly - 1, cx + 2, ly + LINE_H - 1, pc);
                    g.fill(cx - 1, ly - 2, cx + 3, ly, pc);
                }
            }
            g.disableScissor();

            // Номера строк и головы участников в левом gutter (никогда не перекрывают код)
            g.enableScissor(editorX + 1, editorY + 1, editorX + gw - 4, textBottom);
            for (int i = doc.scroll; i < doc.lines.size(); i++) {
                int ly = editorY + (i - doc.scroll) * LINE_H + 2;
                if (ly > textBottom) {
                    break;
                }
                if (StudioSession.optLineNumbers) {
                    String num = Integer.toString(i + 1);
                    int numCol = lineErrors.containsKey(i) ? RED : (i == doc.line ? GOLD : MUTED);
                    g.drawString(this.font, num, editorX + gw - 8 - this.font.width(num), ly, numCol, false);
                }
                boolean drewPeer = false;
                for (StudioLivePacket.Peer peer : roomPeers) {
                    if ((selfId != null && selfId.equals(peer.id())) || peer.line() != i) {
                        continue;
                    }
                    int pc = peerColor(peer);
                    g.fill(editorX + 2, ly, editorX + 12, ly + 10, pc);
                    blitHead(g, peer.id(), editorX + 3, ly + 1, 8);
                    drewPeer = true;
                    break;
                }
                if (lineErrors.containsKey(i)) {
                    StudioLinter.Severity sev = lineSeverity.getOrDefault(i, StudioLinter.Severity.ERROR);
                    int mCol = sev == StudioLinter.Severity.ERROR ? RED
                            : (sev == StudioLinter.Severity.WARNING ? 0xFFF59E0B : 0xFF38BDF8);
                    String sym = sev == StudioLinter.Severity.ERROR ? "!" : (sev == StudioLinter.Severity.WARNING ? "·" : "i");
                    int gx = editorX + (drewPeer ? 13 : 4);
                    if (sev == StudioLinter.Severity.WARNING) {
                        g.fill(gx, ly + 3, gx + 4, ly + 7, mCol);
                    } else {
                        g.drawString(this.font, sym, gx, ly, mCol, false);
                    }
                }
            }
            g.disableScissor();
            if (StudioVariablesEditor.isVariablesDoc(doc) && StudioVariablesEditor.isRawJsonMode()) {
                StudioVariablesEditor.renderRawBanner(g, this.font, editorX, editorY, editorW, mx, my);
            }

            if (errorHover != null && !inToolPanel(mx, my)) {
                tip = errorHover;
                tipX = mx + 10;
                tipY = my - 4;
            } else if (rangeHoverTip != null && !inToolPanel(mx, my) && hover(mx, my, editorX, editorY, editorW, editorH)) {
                tip = rangeHoverTip;
                tipX = mx + 10;
                tipY = my - 4;
            }
            if ((acMatch != null && !acMatch.items().isEmpty()) || (peerHover != null && !inToolPanel(mx, my))) {
                beginTopLayer(g, 320f, false);
                if (acMatch != null && !acMatch.items().isEmpty()) {
                    renderAutocomplete(g, mx, my, doc);
                }
                if (peerHover != null && !inToolPanel(mx, my)) {
                    int tw = this.font.width(peerHover) + (hoveredPeer != null ? 14 : 0);
                    int nameX = Math.min(mx + 10, px + pw - tw - 10);
                    int nameY = Math.max(py + 2, errorHover != null ? my - 31 : my - 15);
                    int accent = hoveredPeer != null ? peerColor(hoveredPeer) : ACCENT;
                    g.fill(nameX - 4, nameY - 2, nameX + tw + 4, nameY + 11, 0xFF111722);
                    border(g, nameX - 4, nameY - 2, tw + 8, 13, accent);
                    int tx = nameX;
                    if (hoveredPeer != null) {
                        blitHead(g, hoveredPeer.id(), tx, nameY, 8);
                        tx += 11;
                    }
                    g.drawString(this.font, peerHover, tx, nameY + 1, TEXT, false);
                }
                endTopLayer(g);
            }

            vBarX = editorX + editorW - BAR_W;
            vBarY = editorY + 1;
            vBarH = textBottom - vBarY;
            thumbH = maxScroll == 0 ? vBarH : Math.max(14, vBarH * view / Math.max(view, doc.lines.size()));
            int track = Math.max(1, vBarH - thumbH);
            thumbY = vBarY + (maxScroll == 0 ? 0 : (int) (doc.scroll / (float) maxScroll * track));
            boolean vHot = drag == Drag.VSCROLL || hover(mx, my, vBarX, vBarY, BAR_W, vBarH);
            float vT = animHover("scroll:v", vHot);
            g.fill(vBarX, vBarY, vBarX + BAR_W, vBarY + vBarH, 0xFF10151F);
            g.fill(vBarX + 1, thumbY, vBarX + BAR_W - 1, Math.min(vBarY + vBarH, thumbY + thumbH), lerpColor(0xFF3A4860, 0xFF637A9E, vT));
            hBar = wide;
            if (wide) {
                hBarX = editorX + 1;
                hBarY = editorY + editorH - BAR_W;
                hBarW = editorW - BAR_W - 1;
                int content = textW + horizMax;
                hThumbW = Math.max(14, hBarW * textW / Math.max(textW, content));
                int hTrack = Math.max(1, hBarW - hThumbW);
                hThumbX = hBarX + (int) (doc.horiz / (float) Math.max(1, horizMax) * hTrack);
                boolean hHot = drag == Drag.HSCROLL || hover(mx, my, hBarX, hBarY, hBarW, BAR_W);
                float hT = animHover("scroll:h", hHot);
                g.fill(hBarX, hBarY, hBarX + hBarW, hBarY + BAR_W, 0xFF10151F);
                g.fill(hThumbX, hBarY + 1, Math.min(hBarX + hBarW, hThumbX + hThumbW), hBarY + BAR_W - 1, lerpColor(0xFF3A4860, 0xFF637A9E, hT));
            }
        }
        String statusText = statusText(doc);
        int stY = py + ph - status;
        g.fill(px + 1, stY, px + pw - 1, py + ph - 1, BAR);
        g.fill(px + 1, stY, px + pw - 1, stY + 1, EDGE);

        // Правая часть статусбара: LOCK READ-ONLY, LIVE, UTF-8, отступы, размер документа, курсор, выделение
        int rightEdge = px + pw - 10;
        int minRightX = px + (statusBad ? 140 : 12);
        UUID stSelfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo foreignLock = StudioSession.findDocForeignLock(doc, stSelfId);
        if (foreignLock != null) {
            String lockLbl = String.format(Locale.ROOT, Messages.get("studio.lock.readonly_bar"), foreignLock.ownerName());
            int lkw = this.font.width(lockLbl) + 10;
            int lkx = rightEdge - lkw;
            g.fill(lkx, stY + 3, lkx + lkw, stY + status - 3, 0xFF33161B);
            border(g, lkx, stY + 3, lkw, status - 6, RED);
            g.drawString(this.font, lockLbl, lkx + 5, stY + 5, 0xFFFFB4B8, false);
            rightEdge = lkx - 8;
        }
        if (doc.live) {
            String liveLabel = "LIVE";
            int lw = this.font.width(liveLabel) + 14;
            int lx = rightEdge - lw;
            float lp = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 320.0);
            g.fill(lx, stY + 3, lx + lw, stY + status - 3, 0xFF162C22);
            border(g, lx, stY + 3, lw, status - 6, withAlpha(GREEN, 0.55f + 0.45f * lp));
            g.fill(lx + 4, stY + 7, lx + 7, stY + 10, withAlpha(GREEN, 0.45f + 0.55f * lp));
            g.drawString(this.font, liveLabel, lx + 10, stY + 5, GREEN, false);
            rightEdge = lx - 8;
        }

        // UTF-8 и тип отступов (TAB / SPC)
        String metaLabel = (doc.usesSpacesIndent() ? "SPC" : "TAB") + "  UTF-8";
        int metaW = this.font.width(metaLabel);
        if (rightEdge - metaW > minRightX) {
            g.drawString(this.font, metaLabel, rightEdge - metaW, stY + 5, 0xFF6B778D, false);
            rightEdge -= metaW + 8;
            g.fill(rightEdge, stY + 4, rightEdge + 1, stY + status - 4, EDGE);
            rightEdge -= 8;
        }

        // Общее число строк и символов в документе
        int totalChars = doc.charCount();
        String charsStr = totalChars >= 10_000 ? String.format(Locale.ROOT, "%.1fk", totalChars / 1000.0) : String.valueOf(totalChars);
        String docStats = doc.lines.size() + " ln · " + charsStr + " ch";
        int docStatsW = this.font.width(docStats);
        if (rightEdge - docStatsW > minRightX) {
            g.drawString(this.font, docStats, rightEdge - docStatsW, stY + 5, MUTED, false);
            rightEdge -= docStatsW + 8;
            g.fill(rightEdge, stY + 4, rightEdge + 1, stY + status - 4, EDGE);
            rightEdge -= 8;
        }

        // Позиция курсора
        String posLabel = "Ln " + (doc.line + 1) + ", Col " + (doc.col + 1);
        int posW = this.font.width(posLabel);
        if (rightEdge - posW > minRightX) {
            g.drawString(this.font, posLabel, rightEdge - posW, stY + 5, TEXT, false);
            rightEdge -= posW + 8;
        }

        // Информация о выделении (символы и строки), если есть выделенный текст
        int[] sel = doc.selectionStats();
        if (sel != null) {
            String selLabel = (doc.box ? "Box " : "Sel ") + sel[0] + " ch" + (sel[1] > 1 ? " (" + sel[1] + " ln)" : "");
            int selW = this.font.width(selLabel);
            if (rightEdge - selW - 10 > minRightX) {
                g.fill(rightEdge, stY + 4, rightEdge + 1, stY + status - 4, EDGE);
                rightEdge -= 8;
                g.drawString(this.font, selLabel, rightEdge - selW, stY + 5, GOLD, false);
                rightEdge -= selW + 10;
            }
        }

        // Левая часть статусбара: кликабельный бейдж живого линтера (переход к следующей ошибке/предупреждению)
        lintBadgeW = 0;
        int lintLeftX = px + 6;
        int lintErrCnt = 0, lintWarnCnt = 0, lintInfoCnt = 0;
        boolean showYellowBadge = ClientUiSettings.yellowLinter();
        for (StudioLinter.Diagnostic d : StudioLinter.getDiagnostics(doc)) {
            if (d.severity() == StudioLinter.Severity.ERROR) lintErrCnt++;
            else if (showYellowBadge && d.severity() == StudioLinter.Severity.WARNING) lintWarnCnt++;
            else if (showYellowBadge) lintInfoCnt++;
        }
        if (lintErrCnt > 0 || lintWarnCnt > 0 || lintInfoCnt > 0) {
            StringBuilder sb = new StringBuilder();
            if (lintErrCnt > 0) sb.append("✖ ").append(lintErrCnt);
            if (lintWarnCnt > 0) {
                if (!sb.isEmpty()) sb.append("  ");
                sb.append("⚠ ").append(lintWarnCnt);
            }
            if (lintErrCnt == 0 && lintWarnCnt == 0 && lintInfoCnt > 0) {
                sb.append("ℹ ").append(lintInfoCnt);
            }
            String badge = sb.toString();
            int bw = this.font.width(badge) + 10;
            if (lintLeftX + bw < rightEdge - 10) {
                lintBadgeX = lintLeftX;
                lintBadgeY = stY + 2;
                lintBadgeW = bw;
                lintBadgeH = status - 4;
                boolean bhov = hover(mx, my, lintBadgeX, lintBadgeY, lintBadgeW, lintBadgeH);
                int bCol = lintErrCnt > 0 ? (bhov ? 0xFF531D24 : 0xFF3A161B)
                        : (lintWarnCnt > 0 ? (bhov ? 0xFF4A3410 : 0xFF33230C) : (bhov ? 0xFF1A324D : 0xFF122336));
                int bEdge = lintErrCnt > 0 ? RED : (lintWarnCnt > 0 ? 0xFFF59E0B : 0xFF38BDF8);
                int tCol = lintErrCnt > 0 ? 0xFFFFB4B8 : (lintWarnCnt > 0 ? 0xFFFDE68A : 0xFFBAE6FD);
                g.fill(lintBadgeX, lintBadgeY, lintBadgeX + lintBadgeW, lintBadgeY + lintBadgeH, bCol);
                border(g, lintBadgeX, lintBadgeY, lintBadgeW, lintBadgeH, bEdge);
                g.drawString(this.font, badge, lintBadgeX + 5, stY + 5, tCol, false);
                if (bhov) {
                    tip = "ru".equalsIgnoreCase(Messages.language())
                            ? "Клик — перейти к следующей проблеме"
                            : "Click — jump to next diagnostic";
                    tipX = mx + 8;
                    tipY = stY - 18;
                }
                lintLeftX += bw + 8;
            }
        }
        if (statusBad && !statusText.isEmpty() && lintLeftX + 40 < rightEdge) {
            g.fill(lintLeftX + 2, stY + 7, lintLeftX + 6, stY + 11, RED);
            int maxStatusW = Math.max(40, rightEdge - (lintLeftX + 12));
            g.drawString(this.font, trim(statusText, maxStatusW), lintLeftX + 10, stY + 5, 0xFFF4B8BA, false);
        }
        if (preview != null) {
            beginTopLayer(g, 340f, false);
            int w = Math.min(72, preview.width());
            int ph = Math.min(72, preview.height());
            int x = Math.min(previewX, px + pw - w - 8);
            int pyy = Math.min(previewY, this.py + this.ph - ph - 24);
            g.fill(x - 3, pyy - 3, x + w + 3, pyy + ph + 15, 0xFF10151E);
            border(g, x - 3, pyy - 3, w + 6, ph + 18, EDGE_HOT);
            g.blit(preview.id(), x, pyy, w, ph, 0, 0, preview.width(), preview.height(), preview.width(), preview.height());
            g.drawString(this.font, preview.width() + "×" + preview.height(), x, pyy + ph + 3, TEXT, false);
            endTopLayer(g);
        }
    }

    private int editorX, editorY, editorW, editorH;
    private int lintBadgeX, lintBadgeY, lintBadgeW, lintBadgeH;

    private static void drawSquiggly(GuiGraphics g, int x0, int y, int x1, int color) {
        if (x1 <= x0) return;
        for (int x = x0; x < x1; x += 2) {
            int dy = ((x - x0) / 2) % 2 == 0 ? 0 : -1;
            g.fill(x, y + dy, Math.min(x + 2, x1), y + dy + 1, color);
        }
    }

    private void jumpNextDiagnostic(ScriptDocument doc) {
        if (doc == null) return;
        List<Integer> lines = new ArrayList<>();
        if (!doc.dirty()) {
            for (ScriptLog.Issue issue : StudioSession.issues) {
                if (issue.file().equals(doc.name) && issue.line() > 0 && !lines.contains(issue.line() - 1)) {
                    lines.add(issue.line() - 1);
                }
            }
        }
        boolean showYellow = ClientUiSettings.yellowLinter();
        for (StudioLinter.Diagnostic d : StudioLinter.getDiagnostics(doc)) {
            if (!showYellow && d.severity() != StudioLinter.Severity.ERROR) continue;
            int ln = Math.max(0, d.line() - 1);
            if (!lines.contains(ln)) lines.add(ln);
        }
        if (lines.isEmpty()) return;
        lines.sort(Integer::compareTo);
        int target = lines.get(0);
        for (int ln : lines) {
            if (ln > doc.line) { target = ln; break; }
        }
        doc.line = Math.max(0, Math.min(doc.lines.size() - 1, target));
        doc.col = 0;
        int vis = Math.max(1, (editorH - 4) / LINE_H);
        doc.scroll = Math.max(0, Math.min(Math.max(0, doc.lines.size() - 1), doc.line - vis / 2));
    }
    private int vBarX, vBarY, vBarH, thumbY, thumbH;
    private int hBarX, hBarY, hBarW, hThumbX, hThumbW;
    private boolean hBar;
    private int scrollMax, horizMax;
    private int pressX, pressY, scrollGrab;
    private boolean textDrag;

    private boolean statusBad;

    private String statusText(ScriptDocument doc) {
        for (ScriptLog.Issue issue : StudioSession.issues) {
            if (issue.file().equals(doc.name) && issue.line() == doc.line + 1) {
                statusBad = true;
                return com.scriptcraft.lang.Phrase.forClient(issue.reason());
            }
        }
        statusBad = false;
        return "";
    }

    private void openOrNavigateBookmark(ClientUiSettings.Bookmark bm) {
        if (bm == null) return;
        String p = bm.path() == null ? "" : bm.path();
        if (bm.dir()) {
            ClientUiSettings.setExplorerTab(0);
            expandAncestorsAndSelf(p);
            navigateDir(p, true);
            StudioSession.selectSingleExplorer(p);
        } else {
            expandAncestorsAndSelf(parentOf(p));
            openExplorerFile(p);
        }
    }

    private void expandAncestorsAndSelf(String dirPath) {
        if (dirPath == null || dirPath.isEmpty()) return;
        String[] parts = dirPath.split("/");
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) cur.append('/');
            cur.append(parts[i]);
            StudioSession.expandedDirs.add(cur.toString());
        }
    }

    private void toggleTreeFolder(String toggleRoot, String leafDir) {
        if (toggleRoot == null || toggleRoot.isEmpty()) return;
        if (StudioSession.expandedDirs.contains(toggleRoot)) {
            StudioSession.expandedDirs.remove(toggleRoot);
            String prefix = toggleRoot + "/";
            StudioSession.expandedDirs.removeIf(d -> d.startsWith(prefix));
        } else {
            expandAncestorsAndSelf(leafDir != null && !leafDir.isEmpty() ? leafDir : toggleRoot);
        }
    }

    private void openQuickResult(StudioExplorerHelper.QuickResult qr) {
        if (qr == null) return;
        openExplorerFile(qr.path());
        if (qr.targetLine0() >= 0) {
            ScriptDocument d = script();
            if (d != null) {
                if (d.loaded) {
                    d.move(qr.targetLine0(), 0, false);
                    d.centerCaret = true;
                    d.followCaret = true;
                } else {
                    d.pendingJumpLine = qr.targetLine0() + 1;
                }
            }
        }
    }

    private void toggleLockSelectedOrCurrent() {
        String target = null;
        if (!StudioSession.selectedExplorerPaths.isEmpty()) {
            target = StudioSession.selectedExplorerPath != null
                    ? StudioSession.selectedExplorerPath
                    : StudioSession.selectedExplorerPaths.iterator().next();
        } else if (expHoverPath != null && !expHoverPath.isEmpty()) {
            target = expHoverPath;
        } else {
            target = (StudioSession.explorerDir == null || StudioSession.explorerDir.isEmpty())
                    ? "*"
                    : StudioSession.explorerDir;
        }
        if (target == null || target.isEmpty()) return;
        openLockModal(target);
    }

    private void openLockModal(String rawTarget) {
        String target = "*".equals(rawTarget) ? "*" : com.scriptcraft.studio.StudioExplorer.normalizeRel(rawTarget);
        if (target.isEmpty()) target = "*";
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo direct = StudioSession.explorerLocks.get(target);
        StudioExplorerPacket.LockInfo parent = StudioSession.findLock(target);
        if (direct != null) {
            boolean own = selfId != null && selfId.equals(direct.ownerId());
            if (!own && !StudioSession.canAdminUnlock) {
                ClientToasts.push(Messages.toast("studio.lock.unlock_denied", direct.ownerName()));
                return;
            }
            lockModalPath = direct.path();
            lockModalOwnerName = direct.ownerName();
            lockModalPerms = direct.perms() & StudioExplorerPacket.PERM_ALL;
            lockModalWasLocked = true;
            return;
        }
        if (parent != null && (selfId == null || !selfId.equals(parent.ownerId()))) {
            if (!StudioSession.canAdminUnlock) {
                ClientToasts.push(Messages.toast("studio.lock.unlock_denied", parent.ownerName()));
                return;
            }
            lockModalPath = parent.path();
            lockModalOwnerName = parent.ownerName();
            lockModalPerms = parent.perms() & StudioExplorerPacket.PERM_ALL;
            lockModalWasLocked = true;
            return;
        }
        StudioExplorerPacket.LockInfo childBlock = StudioSession.findForeignDescendantLock(
                target, selfId, StudioExplorerPacket.PERM_EDIT);
        if (childBlock == null) {
            childBlock = StudioSession.findForeignDescendantLock(target, selfId, StudioExplorerPacket.PERM_VIEW);
        }
        if (childBlock != null && !StudioSession.canAdminUnlock) {
            ClientToasts.push(Messages.toast("studio.lock.denied", childBlock.ownerName()));
            return;
        }
        lockModalPath = target;
        lockModalOwnerName = this.minecraft != null && this.minecraft.player != null
                ? this.minecraft.player.getGameProfile().getName()
                : "";
        lockModalPerms = 0;
        lockModalWasLocked = false;
    }

    private void toggleRangeLockInEditor(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage || doc.isAudio || doc.geoPreviewMode) return;
        String rel = StudioSession.docRelPath(doc);
        if (rel.isEmpty()) return;
        int[] span = StudioSession.computeSmartRangeToToggle(doc);
        ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                StudioExplorerPacket.Kind.RANGE_LOCK_TOGGLE, rel, span[0] + ":" + span[1]));
    }

    private void handleSmartDropIntoEditor(ScriptDocument doc, int mx, int my) {
        if (doc == null || !doc.loaded || StudioSession.selectedExplorerPaths.isEmpty()) return;
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo blk = StudioSession.findDocForeignLock(doc, selfId);
        if (blk != null) {
            ClientToasts.push(Messages.toast("studio.lock.denied", blk.ownerName()));
            return;
        }
        String firstPath = null;
        for (String p : StudioSession.selectedExplorerPaths) {
            if (!isExplorerPathDir(p)) {
                firstPath = p;
                break;
            }
        }
        if (firstPath == null) return;

        // 1) Если открыт визуальный GUI/HUD редактор и перетащили картинку .png -> сразу добавляем Image на холст!
        if (StudioSession.guiEditorMode && !doc.genericFile && !doc.isImage
                && com.scriptcraft.studio.StudioExplorer.isImageName(firstPath)) {
            String texSpec = StudioExplorerHelper.deriveTextureSpec(firstPath);
            TexturePreview.Image img = TexturePreview.lookupExplorer(firstPath);
            int iw = img != null ? img.width() : 32;
            int ih = img != null ? img.height() : 32;
            StudioUniversalEditor.dropImageFromExplorer(doc, texSpec, iw, ih, mx, my);
            return;
        }

        // 2) В текстовом редакторе кода ставим курсор в точку броска и вставляем умный фрагмент синтаксиса!
        if (!doc.isImage && !doc.isAudio && !doc.geoPreviewMode) {
            if (!hasShiftDown()) {
                placeCursor(doc, mx, my, false);
            }
            if (!canModifyDocSpanLocally(doc, doc.line, doc.line)) {
                return;
            }
            StringBuilder fullSnippet = new StringBuilder();
            for (String p : StudioSession.selectedExplorerPaths) {
                if (isExplorerPathDir(p)) continue;
                String snip = StudioExplorerHelper.buildSmartSnippet(doc, p, doc.line, doc.col);
                if (!snip.isEmpty()) {
                    if (fullSnippet.length() > 0) fullSnippet.append('\n');
                    fullSnippet.append(snip);
                }
            }
            if (fullSnippet.length() > 0) {
                int prevCnt = doc.lines.size();
                int atLine = doc.line;
                boolean atZero = doc.col == 0;
                doc.insert(fullSnippet.toString());
                shiftLocalRanges(doc, atLine, doc.lines.size() - prevCnt, atZero);
                acMatch = null;
            }
        }
    }

    private void pinSelectedOrCurrentFolderToBookmarks() {
        if (!StudioSession.selectedExplorerPaths.isEmpty()) {
            for (String p : StudioSession.selectedExplorerPaths) {
                ClientUiSettings.addBookmark(p, isExplorerPathDir(p));
            }
        } else {
            String cur = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
            ClientUiSettings.addBookmark(cur, true);
        }
    }

    private static boolean peerHasSelectedPath(StudioExplorerPacket.PeerPresence pr, String fullPath) {
        if (pr == null || pr.selectedCsv() == null || pr.selectedCsv().isEmpty() || fullPath == null) return false;
        int start = 0;
        String csv = pr.selectedCsv();
        while (start <= csv.length()) {
            int nl = csv.indexOf('\n', start);
            String sub = nl < 0 ? csv.substring(start) : csv.substring(start, nl);
            if (fullPath.equals(sub)) return true;
            if (nl < 0) break;
            start = nl + 1;
        }
        return false;
    }

    private static String formatPeerIntentBanner(StudioExplorerPacket.PeerPresence pr) {
        String kind = pr.intentKind() == null ? "" : pr.intentKind();
        String src = pr.intentSource() == null ? "" : pr.intentSource();
        String dst = pr.intentTarget() == null ? "" : pr.intentTarget();
        return switch (kind) {
            case "drag" -> !dst.isEmpty()
                    ? String.format(java.util.Locale.ROOT, Messages.get("studio.exp.peer_drag_to"),
                    pr.name(), src, "/".equals(dst) ? "scriptcraft/" : shortExpLabel(dst) + "/")
                    : String.format(java.util.Locale.ROOT, Messages.get("studio.exp.peer_drag"), pr.name(), src);
            case "cut" -> String.format(java.util.Locale.ROOT, Messages.get("studio.exp.peer_cut"), pr.name(), src);
            case "rename" -> String.format(java.util.Locale.ROOT, Messages.get("studio.exp.peer_rename"),
                    pr.name(), dst.isEmpty() ? src : (src + " → " + dst));
            case "new" -> String.format(java.util.Locale.ROOT, Messages.get("studio.exp.peer_new"),
                    pr.name(), dst.isEmpty() ? src : dst);
            default -> "";
        };
    }

    private void renderSidebar(GuiGraphics g, int mx, int my, boolean open, boolean right) {
        sidebarHits.clear();
        bookmarkHits.clear();
        outlineHits.clear();
        assetGroupHits.clear();
        trashHits.clear();
        StudioSession.visibleExplorerOrder.clear();
        bmDockY = bmHeadY = bmAddX = -1000;
        bmDockH = 0;
        sbBackX = sbFwdX = sbNewX = sbMkdirX = sbCutX = sbPasteX = sbRenX = sbDelX = sbLockBtnX = -1000;
        sbGridBtnX = sbQuickBtnX = sbHeadY = -1000;
        sbFilterX = sbFilterY = sbFilterClearX = -1000;
        sbFilterW = 0;
        sbTrashClearX = sbTrashClearY = -1000;
        sbTrashClearW = 0;
        sbActX = -1000;
        for (int i = 0; i < sbActY.length; i++) sbActY[i] = -1000;

        g.fill(sbX, sbY, sbX + sbW, sbY + sbH, SURFACE);
        border(g, sbX, sbY, sbW, sbH, explorerFocused ? ACCENT : EDGE);
        int resizeEdgeX = right ? sbX : sbX + sbW - 2;
        boolean edgeHot = open && (drag == Drag.SIDEBAR_RESIZE || (Math.abs(mx - resizeEdgeX) <= 3 && my >= sbY && my <= sbY + sbH));
        if (edgeHot) {
            g.fill(resizeEdgeX, sbY + 1, resizeEdgeX + 2, sbY + sbH - 1, GOLD);
        }

        sbToggleY = sbY + 2;
        if (!open) {
            sbToggleX = sbX + 3;
            boolean hot = hover(mx, my, sbToggleX, sbToggleY, 14, 14);
            if (hot) NanoVgEngine.nvgFillRoundedSolid(g, sbToggleX, sbToggleY, 14, 14, 3.0f, ROW_HOT);
            StudioIcons.drawChevrons(g, sbToggleX + 7.0f, sbToggleY + 7.0f, 9.5f, !right, hot ? GOLD : MUTED);
            expHoverPath = "";
            return;
        }

        // 1. Левый Activity Bar (17px): Файлы / Структура / Ассеты / Корзина
        int actW = 17;
        sbActX = sbX + 1;
        g.fill(sbActX, sbY + 1, sbActX + actW, sbY + sbH - 1, 0xFF101520);
        g.fill(sbActX + actW, sbY + 1, sbActX + actW + 1, sbY + sbH - 1, EDGE);
        int curTab = ClientUiSettings.explorerTab();
        String[] actTips = {
                Messages.get("studio.act.files"),
                Messages.get("studio.act.outline"),
                Messages.get("studio.act.assets"),
                Messages.get("studio.act.trash") + (StudioSession.explorerTrash.isEmpty() ? "" : " (" + StudioSession.explorerTrash.size() + ")")
        };
        for (int i = 0; i < 4; i++) {
            int ay = sbY + 4 + i * 20;
            sbActY[i] = ay;
            boolean aSel = (curTab == i);
            boolean aHot = hover(mx, my, sbActX + 1, ay, actW - 2, 17);
            if (aSel || aHot) {
                NanoVgEngine.nvgFillRoundedSolid(g, sbActX + 1, ay, actW - 2, 17, 3.0f, aSel ? 0xFF1E2B40 : ROW_HOT);
                if (aSel) g.fill(sbActX, ay + 2, sbActX + 2, ay + 15, GOLD);
            }
            int icCol = aSel ? GOLD : (aHot ? TEXT : MUTED);
            float icx = sbActX + actW * 0.5f;
            float icy = ay + 8.5f;
            switch (i) {
                case 0 -> StudioIcons.drawFolder(g, icx, icy, 10.5f, icCol);
                case 1 -> StudioIcons.drawOutline(g, icx, icy, 10.5f, icCol);
                case 2 -> StudioIcons.drawCube(g, icx, icy, 10.5f, icCol);
                default -> StudioIcons.drawTrash(g, icx, icy, 10.5f, icCol);
            }
            if (i == 3 && !StudioSession.explorerTrash.isEmpty()) {
                NanoVgEngine.nvgFillCircle(g, sbActX + actW - 3.5f, ay + 3.5f, 2.0f, GOLD, GOLD);
            }
            if (aHot) {
                tip = actTips[i];
                tipX = mx + 8;
                tipY = my + 12;
            }
        }

        int paneX = sbActX + actW + 1;
        int paneW = Math.max(40, sbX + sbW - 1 - paneX);

        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        List<StudioExplorerPacket.PeerPresence> otherPeers = new ArrayList<>();
        StudioExplorerPacket.PeerPresence liveIntentPeer = null;
        for (StudioExplorerPacket.PeerPresence pr : StudioSession.explorerPeers) {
            if (selfId != null && selfId.equals(pr.id())) continue;
            otherPeers.add(pr);
            if (liveIntentPeer == null && pr.intentKind() != null && !pr.intentKind().isEmpty()) {
                liveIntentPeer = pr;
            }
        }

        // 2. Компактная шапка сайдбара + векторные кнопки Quick Open (Ctrl+P), Вид (сетка/список), Свернуть
        sbHeadY = sbY + 1;
        g.fill(paneX, sbHeadY, paneX + paneW, sbHeadY + 16, BAR);
        sbToggleX = paneX + paneW - 15;
        boolean tHot = hover(mx, my, sbToggleX, sbToggleY, 14, 14);
        if (tHot) NanoVgEngine.nvgFillRoundedSolid(g, sbToggleX, sbToggleY, 14, 14, 3.0f, ROW_HOT);
        StudioIcons.drawChevrons(g, sbToggleX + 7.0f, sbToggleY + 7.0f, 9.5f, right, tHot ? GOLD : MUTED);

        int headRight = sbToggleX - 2;
        boolean gridMode = ClientUiSettings.explorerGrid();
        if (curTab == 0 || curTab == 2) {
            sbGridBtnX = headRight - 14;
            boolean gHot = hover(mx, my, sbGridBtnX, sbToggleY, 14, 14);
            if (gHot || gridMode) {
                NanoVgEngine.nvgFillRoundedSolid(g, sbGridBtnX, sbToggleY, 14, 14, 3.0f, gridMode ? 0xFF1F3047 : ROW_HOT);
            }
            int gCol = gridMode ? GOLD : (gHot ? TEXT : MUTED);
            if (gridMode) {
                StudioIcons.drawGrid(g, sbGridBtnX + 7.0f, sbToggleY + 7.0f, 9.5f, gCol);
            } else {
                StudioIcons.drawList(g, sbGridBtnX + 7.0f, sbToggleY + 7.0f, 9.5f, gCol);
            }
            if (gHot) {
                tip = Messages.get(gridMode ? "studio.exp.view_grid" : "studio.exp.view_tree");
                tipX = mx + 6;
                tipY = my + 14;
            }
            headRight = sbGridBtnX - 2;
        }
        sbQuickBtnX = headRight - 14;
        boolean qHot = hover(mx, my, sbQuickBtnX, sbToggleY, 14, 14);
        if (qHot) NanoVgEngine.nvgFillRoundedSolid(g, sbQuickBtnX, sbToggleY, 14, 14, 3.0f, ROW_HOT);
        StudioIcons.drawSearch(g, sbQuickBtnX + 7.0f, sbToggleY + 7.0f, 10.5f, qHot ? GOLD : ACCENT);
        if (qHot) {
            tip = "Quick Open (Ctrl+P)";
            tipX = mx + 6;
            tipY = my + 14;
        }
        headRight = sbQuickBtnX - 3;

        String tabTitle = switch (curTab) {
            case 1 -> Messages.get("studio.act.outline");
            case 2 -> Messages.get("studio.act.assets");
            case 3 -> Messages.get("studio.act.trash");
            default -> Messages.get("studio.sidebar.files");
        };
        g.drawString(this.font, trim(tabTitle, Math.max(16, headRight - paneX - 4)), paneX + 4, sbY + 5, GOLD, false);

        int cursorY = sbY + 17;

        // 3. Панель быстрых действий (для Файлов или Корзины)
        if (curTab == 0) {
            sbBarY = cursorY;
            g.fill(paneX, sbBarY, paneX + paneW, sbBarY + 15, 0xFF131924);
            g.fill(paneX, sbBarY + 15, paneX + paneW, sbBarY + 16, EDGE);
            boolean hasSel = !StudioSession.selectedExplorerPaths.isEmpty();
            boolean singleSel = StudioSession.selectedExplorerPaths.size() == 1;
            boolean hasClip = !StudioSession.explorerClipPaths.isEmpty();
            String lockTarget = singleSel ? StudioSession.selectedExplorerPath
                    : (StudioSession.explorerDir == null ? "" : StudioSession.explorerDir);
            StudioExplorerPacket.LockInfo curLk = lockTarget == null || lockTarget.isEmpty() ? null : StudioSession.findLock(lockTarget);

            int stepX = paneW >= 126 ? 15 : 13;
            int bx = paneX + 2;
            sbNewX = bx; bx += stepX;
            sbMkdirX = bx; bx += stepX;
            sbCutX = bx; bx += stepX;
            sbPasteX = bx; bx += stepX;
            sbRenX = bx; bx += stepX;
            sbDelX = bx; bx += stepX;
            if (bx + 13 <= paneX + paneW - 1) {
                sbLockBtnX = bx;
            }
            paintExpBtn(g, mx, my, sbNewX, sbBarY + 1, "+", true, Messages.get("studio.m.new"));
            paintExpBtn(g, mx, my, sbMkdirX, sbBarY + 1, "D", true, Messages.get("studio.exp.mkdir"));
            paintExpBtn(g, mx, my, sbCutX, sbBarY + 1, "✂", hasSel, Messages.get("studio.exp.cut"));
            paintExpBtn(g, mx, my, sbPasteX, sbBarY + 1, "⎘", hasClip, Messages.get("studio.exp.paste"));
            paintExpBtn(g, mx, my, sbRenX, sbBarY + 1, "✎", singleSel, Messages.get("studio.exp.rename"));
            paintExpBtn(g, mx, my, sbDelX, sbBarY + 1, "-", hasSel, Messages.get("studio.exp.delete"));
            if (sbLockBtnX >= 0) {
                boolean canLockBtn = lockTarget != null && !lockTarget.isEmpty();
                String lkTip = curLk != null
                        ? String.format(Locale.ROOT, Messages.get("studio.lock.badge_tip"), curLk.ownerName())
                        : Messages.get("studio.lock.lock");
                paintExpBtn(g, mx, my, sbLockBtnX, sbBarY + 1, curLk != null ? "🔒" : "🔓", canLockBtn, lkTip);
            }
            cursorY += 16;
        } else if (curTab == 3) {
            sbBarY = cursorY;
            g.fill(paneX, sbBarY, paneX + paneW, sbBarY + 15, 0xFF131924);
            g.fill(paneX, sbBarY + 15, paneX + paneW, sbBarY + 16, EDGE);
            String cntLbl = StudioSession.explorerTrash.size() + " items";
            g.drawString(this.font, cntLbl, paneX + 4, sbBarY + 4, MUTED, false);
            if (!StudioSession.explorerTrash.isEmpty()) {
                String clr = Messages.get("studio.trash.clear_all");
                sbTrashClearW = this.font.width(clr) + 8;
                sbTrashClearX = paneX + paneW - sbTrashClearW - 3;
                sbTrashClearY = sbBarY + 1;
                boolean cHot = hover(mx, my, sbTrashClearX, sbTrashClearY, sbTrashClearW, 13);
                g.fill(sbTrashClearX, sbTrashClearY, sbTrashClearX + sbTrashClearW, sbTrashClearY + 13, cHot ? 0xFF3A1A1E : ROW);
                border(g, sbTrashClearX, sbTrashClearY, sbTrashClearW, 13, cHot ? RED : EDGE);
                g.drawString(this.font, clr, sbTrashClearX + 4, sbTrashClearY + 3, cHot ? 0xFFFFB4B8 : RED, false);
            }
            cursorY += 16;
        }

        // 4. Строка живого фильтра (Файлы / Структура / Ассеты)
        if (curTab != 3) {
            sbFilterX = paneX + 2;
            sbFilterY = cursorY + 1;
            boolean hasFilter = !expFilterField.value().isEmpty();
            sbFilterW = Math.max(24, paneW - 4 - (hasFilter ? 13 : 0));
            expFilterField.render(g, this.font, sbFilterX, sbFilterY, sbFilterW, 13, expFilterFocused,
                    Messages.get("studio.exp.filter_ph"), 0xFF0B1018, expFilterFocused ? ACCENT : EDGE, TEXT, MUTED);
            if (hasFilter) {
                sbFilterClearX = sbFilterX + sbFilterW + 1;
                boolean clHot = hover(mx, my, sbFilterClearX, sbFilterY, 12, 13);
                if (clHot) g.fill(sbFilterClearX, sbFilterY, sbFilterClearX + 12, sbFilterY + 13, ROW_HOT);
                g.drawString(this.font, "×", sbFilterClearX + 3, sbFilterY + 2, clHot ? RED : MUTED, false);
            }
            cursorY += 15;
        }

        // 5. Полоска целевой папки + головы разработчиков + живой баннер намерений (только во вкладке Файлы)
        String curDir = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
        if (curTab == 0) {
            String shownPath = curDir.isEmpty() ? "scriptcraft/" : ("/" + curDir + "/");
            g.fill(paneX, cursorY, paneX + paneW, cursorY + 13, 0xFF0E131C);
            int rightPathX = paneX + paneW - 3;
            int selCount = StudioSession.selectedExplorerPaths.size();
            if (selCount > 1) {
                String selBadge = "[" + selCount + "]";
                int sw = this.font.width(selBadge);
                rightPathX -= sw + 2;
                g.drawString(this.font, selBadge, rightPathX, cursorY + 2, ACCENT, false);
                rightPathX -= 2;
            }
            StringBuilder hereNames = new StringBuilder();
            for (StudioExplorerPacket.PeerPresence pr : otherPeers) {
                if (!curDir.equals(pr.currentDir())) continue;
                if (rightPathX - 10 < paneX + 28) break;
                rightPathX -= 9;
                int pc = expPeerColor(pr);
                g.fill(rightPathX - 1, cursorY + 2, rightPathX + 8, cursorY + 11, pc);
                blitHead(g, pr.id(), rightPathX, cursorY + 3, 7);
                if (hereNames.length() > 0) hereNames.append(", ");
                hereNames.append(pr.name());
                if (hover(mx, my, rightPathX - 1, cursorY + 2, 9, 9)) {
                    tip = String.format(Locale.ROOT, Messages.get("studio.exp.here_peers"), hereNames);
                    tipX = mx + 8;
                    tipY = my + 12;
                }
                rightPathX -= 2;
            }
            g.drawString(this.font, trim(shownPath, Math.max(14, rightPathX - paneX - 4)), paneX + 3, cursorY + 3, MUTED, false);
            cursorY += 14;

            if (liveIntentPeer != null) {
                String bannerTxt = formatPeerIntentBanner(liveIntentPeer);
                if (!bannerTxt.isEmpty()) {
                    int pc = expPeerColor(liveIntentPeer);
                    g.fill(paneX, cursorY, paneX + paneW, cursorY + 14, 0xFF141E2E);
                    g.fill(paneX, cursorY, paneX + 2, cursorY + 14, pc);
                    g.fill(paneX + 4, cursorY + 2, paneX + 13, cursorY + 11, pc);
                    blitHead(g, liveIntentPeer.id(), paneX + 5, cursorY + 3, 7);
                    g.drawString(this.font, trim(bannerTxt, Math.max(14, paneW - 17)), paneX + 15, cursorY + 3, GOLD, false);
                    if (hover(mx, my, paneX, cursorY, paneW, 14)) {
                        tip = bannerTxt;
                        tipX = mx + 8;
                        tipY = my + 12;
                    }
                    cursorY += 15;
                }
            }
        }

        int listTop = cursorY;
        expDropChips.clear();
        sbScrollTrackX = -1000;
        expPaneX = paneX;
        expPaneW = paneW;

        // Полоса быстрых целей сброса (Корень + родительские папки цепочки) при перетаскивании файла/папки
        if (curTab == 0 && drag == Drag.EXPLORER_MOVE && !StudioSession.selectedExplorerPaths.isEmpty()) {
            boolean isRu = "ru".equals(ClientUiSettings.language());
            List<String[]> targets = new ArrayList<>();
            targets.add(new String[]{"", isRu ? "📁 Корень" : "📁 Root"});
            String sample = StudioSession.selectedExplorerPaths.iterator().next();
            String[] segs = sample.split("/");
            StringBuilder acc = new StringBuilder();
            for (int si = 0; si < segs.length - 1; si++) {
                if (!acc.isEmpty()) acc.append('/');
                acc.append(segs[si]);
                String dirPath = acc.toString();
                if (!StudioSession.isExplorerSelected(dirPath)) {
                    targets.add(new String[]{dirPath, segs[si]});
                }
            }
            int chipX = paneX + 3;
            int chipY = listTop + 2;
            int rowHChip = 14;
            int maxChipX = paneX + paneW - 3;
            int barStartY = listTop;
            for (String[] tg : targets) {
                String lbl = tg[1];
                int cw = Math.min(paneW - 8, this.font.width(lbl) + 8);
                if (chipX + cw > maxChipX && chipX > paneX + 3) {
                    chipX = paneX + 3;
                    chipY += rowHChip + 2;
                }
                expDropChips.add(new ExpDropChip(chipX, chipY, cw, rowHChip, tg[0], lbl));
                chipX += cw + 3;
            }
            int barH = (chipY - barStartY) + rowHChip + 4;
            NanoVgEngine.nvgFillRoundedGradient(g, paneX + 1, barStartY, paneW - 2, barH, 4f, 0xFF152538, 0xFF101B29, false);
            NanoVgEngine.nvgStrokeRoundedRect(g, paneX + 1, barStartY, paneW - 2, barH, 4f, 1.0f, 0x9938BDF8, 0x664CC38A);
            for (ExpDropChip ch : expDropChips) {
                boolean chHot = hover(mx, my, ch.x, ch.y, ch.w, ch.h);
                NanoVgEngine.nvgFillRoundedSolid(g, ch.x, ch.y, ch.w, ch.h, 3.5f, chHot ? 0xFF1E4B38 : 0xFF1B2B40);
                NanoVgEngine.nvgStrokeRoundedRect(g, ch.x, ch.y, ch.w, ch.h, 3.5f, 1.0f, chHot ? GREEN : 0x8858A6FF, EDGE);
                g.drawString(this.font, trim(ch.label, ch.w - 6), ch.x + 4, ch.y + 3, chHot ? GREEN : TEXT, false);
            }
            listTop += barH + 2;
        }

        // 6. Нижний док клиентских закладок (★ Закладки) — во вкладке Файлы
        List<ClientUiSettings.Bookmark> bookmarks = ClientUiSettings.bookmarks();
        boolean bmOpen = ClientUiSettings.bookmarksOpen();
        int bmHeaderH = 15;
        int bmBodyH = 0;
        if (curTab == 0) {
            if (bmOpen && sbH >= 110) {
                int maxAllowedBody = Math.max(18, Math.min(72, (sbY + sbH - listTop) * 34 / 100));
                int wantedBody = Math.max(1, bookmarks.size()) * 13 + 4;
                bmBodyH = Math.min(maxAllowedBody, wantedBody);
            }
            bmDockH = bmHeaderH + bmBodyH;
            bmDockY = sbY + sbH - 1 - bmDockH;
            bmHeadY = bmDockY;
        }

        int listBottom = curTab == 0 ? Math.max(listTop + 16, bmDockY) : (sbY + sbH - 1);
        int listH = Math.max(10, listBottom - listTop);
        expListTopY = listTop;
        expListBottomY = listBottom;
        String newHoverPath = "";
        boolean newHoverDir = false;
        int newHoverY = my;

        // 7. Отрисовка основного содержимого активной вкладки сайдбара (оставляем 6px под вертикальный слайдер)
        String filterText = expFilterField.value();
        int contentW = Math.max(30, paneW - 6);
        if (curTab == 1) {
            renderSidebarOutline(g, mx, my, paneX, contentW, listTop, listBottom, listH, filterText);
        } else if (curTab == 3) {
            renderSidebarTrash(g, mx, my, paneX, contentW, listTop, listBottom, listH);
        } else {
            List<StudioExplorerHelper.TreeRow> rows;
            if (curTab == 2) {
                rows = buildAssetSidebarRows(filterText);
            } else if (gridMode) {
                rows = buildGridRowsForCurrentDir(filterText);
            } else {
                rows = StudioExplorerHelper.buildTreeRows(StudioSession.projectTree, StudioSession.expandedDirs, filterText);
            }
            for (StudioExplorerHelper.TreeRow r : rows) {
                if (!r.fullPath().startsWith("$grp:") && !"$up$".equals(r.toggleDirPath())) {
                    StudioSession.visibleExplorerOrder.add(r.fullPath());
                }
            }
            if (gridMode) {
                String[] hov = renderSidebarGrid(g, mx, my, paneX, contentW, listTop, listBottom, listH, rows, otherPeers, selfId);
                if (hov != null) {
                    newHoverPath = hov[0];
                    newHoverDir = "1".equals(hov[1]);
                    newHoverY = Integer.parseInt(hov[2]);
                }
            } else {
                String[] hov = renderSidebarTreeList(g, mx, my, paneX, contentW, listTop, listBottom, listH, rows, otherPeers, selfId, curTab == 2);
                if (hov != null) {
                    newHoverPath = hov[0];
                    newHoverDir = "1".equals(hov[1]);
                    newHoverY = Integer.parseInt(hov[2]);
                }
            }
        }

        // Вертикальный слайдер прокрутки проводника (перетаскиваемый мышкой)
        if (sidebarMaxScroll > 0 && listH >= 20) {
            sbScrollTrackX = paneX + paneW - 6;
            sbScrollTrackY = listTop + 2;
            sbScrollTrackH = Math.max(14, listH - 4);
            NanoVgEngine.nvgFillRoundedSolid(g, sbScrollTrackX + 1, sbScrollTrackY, 4, sbScrollTrackH, 2.0f, 0x66162032);
            int contentTotal = listH + sidebarMaxScroll;
            sbScrollThumbH = Math.max(16, Math.round(sbScrollTrackH * (listH / (float) Math.max(1, contentTotal))));
            int travel = Math.max(1, sbScrollTrackH - sbScrollThumbH);
            sbScrollThumbY = sbScrollTrackY + Math.round((sidebarScroll / (float) Math.max(1, sidebarMaxScroll)) * travel);
            boolean sbHot = drag == Drag.SIDEBAR_VSCROLL
                    || hover(mx, my, sbScrollTrackX - 1, sbScrollTrackY, 7, sbScrollTrackH);
            NanoVgEngine.nvgFillRoundedSolid(g, sbScrollTrackX + 1, sbScrollThumbY, 4, sbScrollThumbH, 2.0f,
                    drag == Drag.SIDEBAR_VSCROLL ? GOLD : (sbHot ? ACCENT : 0xAA475569));
        }

        if (!newHoverPath.isEmpty()) {
            if (!newHoverPath.equals(expHoverPath)) {
                expHoverPath = newHoverPath;
                expHoverDir = newHoverDir;
                expHoverSinceMs = System.currentTimeMillis();
                expHoverAnchorY = newHoverY;
            }
        } else {
            expHoverPath = "";
        }

        // 8. Отрисовка нижней панели закладок (★ Закладки)
        if (curTab == 0) {
            boolean bmDropHover = drag == Drag.EXPLORER_MOVE && hover(mx, my, paneX, bmDockY, paneW, bmDockH);
            g.fill(paneX, bmHeadY, paneX + paneW, bmHeadY + bmHeaderH, bmDropHover ? 0xFF282214 : BAR);
            g.fill(paneX, bmHeadY, paneX + paneW, bmHeadY + 1, bmDropHover ? GOLD : EDGE);

            bmAddX = paneX + paneW - 19;
            boolean addHot = hover(mx, my, bmAddX, bmHeadY + 2, 17, 11);
            if (addHot) {
                g.fill(bmAddX, bmHeadY + 2, bmAddX + 17, bmHeadY + 13, ROW_HOT);
                tip = Messages.get("studio.bm.add_tip");
                tipX = mx + 8;
                tipY = my - 10;
            }
            g.drawString(this.font, "+★", bmAddX + 2, bmHeadY + 3, addHot ? GOLD : ACCENT, false);

            boolean headHot = hover(mx, my, paneX, bmHeadY, Math.max(10, bmAddX - paneX - 2), bmHeaderH);
            String bmHeaderLbl = (bmOpen ? "▾ " : "▸ ") + Messages.get("studio.bm.title") + " (" + bookmarks.size() + ")";
            g.drawString(this.font, trim(bmHeaderLbl, Math.max(18, bmAddX - paneX - 6)), paneX + 4, bmHeadY + 4,
                    bmDropHover || headHot ? GOLD : TEXT, false);

            if (bmBodyH > 0) {
                int bodyTop = bmHeadY + bmHeaderH;
                int bodyBot = bmDockY + bmDockH;
                g.fill(paneX, bodyTop, paneX + paneW, bodyBot, bmDropHover ? 0xFF1A1710 : 0xFF101520);
                if (bmDropHover) {
                    border(g, paneX, bmDockY, paneW, bmDockH, GOLD);
                }
                if (bookmarks.isEmpty()) {
                    String hint = bmDropHover ? Messages.get("studio.bm.drop_here") : Messages.get("studio.bm.empty");
                    g.drawCenteredString(this.font, trim(hint, paneW - 6), paneX + paneW / 2, bodyTop + (bmBodyH - 8) / 2,
                            bmDropHover ? GOLD : MUTED);
                    bmMaxScroll = 0;
                    bmScroll = 0;
                } else {
                    int bmTotH = bookmarks.size() * 13 + 4;
                    bmMaxScroll = Math.max(0, bmTotH - bmBodyH);
                    bmScroll = Math.max(0, Math.min(bmScroll, bmMaxScroll));
                    g.enableScissor(paneX, bodyTop, paneX + paneW, bodyBot);
                    int by = bodyTop + 2 - bmScroll;
                    String activeFileRel = currentActiveExplorerFile();
                    for (ClientUiSettings.Bookmark bm : bookmarks) {
                        if (by + 13 >= bodyTop && by <= bodyBot) {
                            boolean rowHot = hover(mx, my, paneX + 1, by, paneW - 2, 13) && my >= bodyTop && my < bodyBot;
                            boolean isCur = bm.dir() ? curDir.equals(bm.path()) : bm.path().equals(activeFileRel);
                            if (isCur || rowHot) {
                                g.fill(paneX + 1, by, paneX + paneW - 1, by + 13, isCur ? 0xFF203048 : ROW);
                                if (isCur) g.fill(paneX + 1, by, paneX + 3, by + 13, GOLD);
                            }
                            int delX = paneX + paneW - 13;
                            boolean delHot = rowHot && hover(mx, my, delX, by + 1, 11, 11);
                            if (rowHot) {
                                g.drawString(this.font, "×", delX + 3, by + 2, delHot ? RED : MUTED, false);
                            }
                            int bxIcon = paneX + 4;
                            g.drawString(this.font, bm.dir() ? "▸" : "★", bxIcon, by + 2, bm.dir() ? GOLD : ACCENT, false);
                            bxIcon += 8;
                            String lbl = bm.path().isEmpty() ? "scriptcraft/" : (shortExpLabel(bm.path()) + (bm.dir() ? "/" : ""));
                            int maxLblW = Math.max(10, (rowHot ? delX - 2 : paneX + paneW - 4) - bxIcon);
                            g.drawString(this.font, trim(lbl, maxLblW), bxIcon, by + 2,
                                    bm.dir() ? GOLD : (isCur || rowHot ? TEXT : MUTED), false);
                            if (rowHot && !delHot) {
                                tip = bm.path().isEmpty() ? "scriptcraft/" : ("scriptcraft/" + bm.path());
                                tipX = mx + 8;
                                tipY = my - 10;
                            }
                            bookmarkHits.add(new BookmarkHit(by, 13, bm.path(), bm.dir(), delX));
                        }
                        by += 13;
                    }
                    g.disableScissor();
                    bookmarksSb.draw(g, paneX + paneW - 5, bodyTop + 1, 3, bmBodyH - 2, bmScroll, bmMaxScroll, bmBodyH, mx, my);
                }
            }
        }
    }

    private List<StudioExplorerHelper.TreeRow> buildAssetSidebarRows(String rawFilter) {
        String filter = rawFilter == null ? "" : rawFilter.strip();
        Map<StudioExplorerHelper.AssetGroup, List<StudioExplorerPacket.TreeItem>> grouped = new java.util.EnumMap<>(StudioExplorerHelper.AssetGroup.class);
        for (StudioExplorerHelper.AssetGroup ag : StudioExplorerHelper.AssetGroup.values()) {
            grouped.put(ag, new ArrayList<>());
        }
        for (StudioExplorerPacket.TreeItem it : StudioSession.projectTree) {
            if (it.dir()) continue;
            StudioExplorerHelper.AssetGroup ag = StudioExplorerHelper.classifyAsset(it.path());
            if (ag == null) continue;
            if (!filter.isEmpty() && StudioExplorerHelper.fuzzyMatch(shortExpLabel(it.path()), filter) == null
                    && StudioExplorerHelper.fuzzyMatch(it.path(), filter) == null) {
                continue;
            }
            grouped.get(ag).add(it);
        }
        List<StudioExplorerHelper.TreeRow> out = new ArrayList<>();
        for (StudioExplorerHelper.AssetGroup ag : StudioExplorerHelper.AssetGroup.values()) {
            List<StudioExplorerPacket.TreeItem> list = grouped.get(ag);
            if (list.isEmpty()) continue;
            boolean collapsed = collapsedAssetGroups.contains(ag);
            out.add(new StudioExplorerHelper.TreeRow("$grp:" + ag.name(), ag.name(),
                    ag.icon + " " + ag.title() + " (" + list.size() + ")", "",
                    true, !collapsed, 0, 0L, 0L, null));
            if (!collapsed || ClientUiSettings.explorerGrid()) {
                for (StudioExplorerPacket.TreeItem f : list) {
                    String nm = shortExpLabel(f.path());
                    int[] m = filter.isEmpty() ? null : StudioExplorerHelper.fuzzyMatch(nm, filter);
                    out.add(new StudioExplorerHelper.TreeRow(f.path(), f.path(), nm, "", false, false,
                            1, f.size(), f.modifiedMs(), m));
                }
            }
        }
        return out;
    }

    private void renderSidebarOutline(GuiGraphics g, int mx, int my, int paneX, int paneW,
                                      int listTop, int listBottom, int listH, String filter) {
        ScriptDocument doc = script();
        if (doc == null && StudioSession.lastScriptTab != null) {
            doc = StudioSession.docs.get(StudioSession.lastScriptTab);
        }
        List<StudioExplorerHelper.OutlineItem> items = StudioExplorerHelper.buildOutline(doc, filter);
        if (items.isEmpty()) {
            sidebarMaxScroll = 0;
            sidebarScroll = 0;
            g.drawCenteredString(this.font, trim(Messages.get("studio.outline.empty"), paneW - 6),
                    paneX + paneW / 2, listTop + listH / 2 - 4, MUTED);
            return;
        }
        int rowH = 14;
        sidebarMaxScroll = Math.max(0, items.size() * rowH + 4 - listH);
        sidebarScroll = Math.max(0, Math.min(sidebarScroll, sidebarMaxScroll));
        g.enableScissor(paneX, listTop, paneX + paneW, listBottom);
        int ry = listTop + 2 - sidebarScroll;
        int curLine = doc != null ? doc.line : -1;
        for (StudioExplorerHelper.OutlineItem oi : items) {
            if (ry + rowH >= listTop && ry <= listBottom) {
                boolean active = curLine >= oi.line0() && curLine <= oi.endLine0();
                boolean hot = hover(mx, my, paneX + 1, ry, paneW - 2, rowH - 1) && my >= listTop && my < listBottom;
                if (active || hot) {
                    g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, active ? 0xFF1F3047 : ROW);
                    if (active) g.fill(paneX + 1, ry, paneX + 3, ry + rowH - 1, oi.color());
                }
                g.drawString(this.font, oi.icon(), paneX + 5, ry + 3, oi.color(), false);
                String lnStr = ":" + (oi.line0() + 1);
                int lnW = this.font.width(lnStr);
                g.drawString(this.font, lnStr, paneX + paneW - lnW - 4, ry + 3, MUTED, false);
                g.drawString(this.font, trim(oi.label(), Math.max(14, paneW - lnW - 22)),
                        paneX + 15, ry + 3, active || hot ? 0xFFFFFFFF : TEXT, false);
                outlineHits.add(new OutlineHit(ry, rowH - 1, oi.line0()));
            }
            ry += rowH;
        }
        g.disableScissor();
    }

    private void renderSidebarTrash(GuiGraphics g, int mx, int my, int paneX, int paneW,
                                    int listTop, int listBottom, int listH) {
        List<StudioExplorerPacket.TrashItem> trash = StudioSession.explorerTrash;
        if (trash.isEmpty()) {
            sidebarMaxScroll = 0;
            sidebarScroll = 0;
            g.drawCenteredString(this.font, trim(Messages.get("studio.trash.empty"), paneW - 6),
                    paneX + paneW / 2, listTop + listH / 2 - 4, MUTED);
            return;
        }
        int rowH = 15;
        sidebarMaxScroll = Math.max(0, trash.size() * rowH + 4 - listH);
        sidebarScroll = Math.max(0, Math.min(sidebarScroll, sidebarMaxScroll));
        g.enableScissor(paneX, listTop, paneX + paneW, listBottom);
        int ry = listTop + 2 - sidebarScroll;
        for (StudioExplorerPacket.TrashItem tr : trash) {
            if (ry + rowH >= listTop && ry <= listBottom) {
                boolean hot = hover(mx, my, paneX + 1, ry, paneW - 2, rowH - 1) && my >= listTop && my < listBottom;
                if (hot) g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, ROW);

                int purgeX = paneX + paneW - 13;
                int restX = purgeX - 13;
                boolean pHot = hover(mx, my, purgeX, ry + 1, 12, 12) && my < listBottom;
                boolean rHot = hover(mx, my, restX, ry + 1, 12, 12) && my < listBottom;
                if (rHot) {
                    g.fill(restX, ry + 1, restX + 12, ry + 13, ROW_HOT);
                    tip = Messages.get("studio.trash.restore") + " (" + tr.origPath() + ")";
                    tipX = mx + 8;
                    tipY = my + 12;
                }
                if (pHot) {
                    g.fill(purgeX, ry + 1, purgeX + 12, ry + 13, 0xFF3A1A1E);
                    tip = Messages.get("studio.trash.purge");
                    tipX = mx + 8;
                    tipY = my + 12;
                }
                StudioIcons.drawRestore(g, restX + 6.0f, ry + 7.0f, 9.5f, rHot ? GOLD : GREEN);
                StudioIcons.drawCloseX(g, purgeX + 6.0f, ry + 7.0f, 9.0f, pHot ? 0xFFFF9A9E : RED);

                String ic = tr.dir() ? "▸" : StudioExplorerHelper.fileBadgeIcon(tr.origPath());
                int icCol = tr.dir() ? GOLD : StudioExplorerHelper.fileBadgeColor(tr.origPath());
                g.drawString(this.font, ic, paneX + 4, ry + 3, icCol, false);
                String nm = shortExpLabel(tr.origPath());
                g.drawString(this.font, trim(nm, Math.max(14, restX - paneX - 16)), paneX + 13, ry + 3, hot ? TEXT : MUTED, false);
                if (hot && !rHot && !pHot) {
                    tip = tr.origPath() + (tr.deletedBy().isEmpty() ? "" : (" · " + tr.deletedBy()));
                    tipX = mx + 8;
                    tipY = my + 12;
                }
                trashHits.add(new TrashHit(ry, rowH - 1, tr.id(), restX, purgeX));
            }
            ry += rowH;
        }
        g.disableScissor();
    }

    private String[] renderSidebarTreeList(GuiGraphics g, int mx, int my, int paneX, int paneW,
                                           int listTop, int listBottom, int listH,
                                           List<StudioExplorerHelper.TreeRow> rows,
                                           List<StudioExplorerPacket.PeerPresence> otherPeers,
                                           UUID selfId, boolean assetsMode) {
        int rowH = 14;
        sidebarMaxScroll = Math.max(0, rows.size() * rowH + 4 - listH);
        sidebarScroll = Math.max(0, Math.min(sidebarScroll, sidebarMaxScroll));
        String[] hoveredOut = null;

        g.enableScissor(paneX, listTop, paneX + paneW, listBottom);
        int ry = listTop + 2 - sidebarScroll;

        for (StudioExplorerHelper.TreeRow row : rows) {
            if (row.fullPath().startsWith("$grp:")) {
                if (ry + rowH >= listTop && ry <= listBottom) {
                    StudioExplorerHelper.AssetGroup grp = StudioExplorerHelper.AssetGroup.valueOf(row.toggleDirPath());
                    boolean hot = hover(mx, my, paneX + 1, ry, paneW - 2, rowH - 1) && my >= listTop && my < listBottom;
                    g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, hot ? ROW_HOT : 0xFF131B28);
                    String tri = row.expanded() ? "▾ " : "▸ ";
                    g.drawString(this.font, trim(tri + row.displayName(), paneW - 8), paneX + 4, ry + 3, grp.color, false);
                    assetGroupHits.add(new AssetGroupHit(ry, rowH - 1, grp));
                }
                ry += rowH;
                continue;
            }

            if (ry + rowH >= listTop && ry <= listBottom) {
                String full = row.fullPath();
                String tabKey = full.startsWith("scripts/") && full.endsWith(".sc")
                        ? full.substring("scripts/".length()) : "@" + full;
                boolean active = tabKey.equals(StudioSession.active)
                        || (row.dir() && full.equals(StudioSession.explorerDir));
                boolean selected = StudioSession.isExplorerSelected(full);
                boolean isCut = StudioSession.explorerClipCut && StudioSession.explorerClipPaths.contains(full);
                boolean hot = hover(mx, my, paneX + 1, ry, paneW - 2, rowH - 1) && my >= listTop && my < listBottom;
                boolean dropTarget = row.dir() && hot && drag == Drag.EXPLORER_MOVE && !selected;

                StudioExplorerPacket.PeerPresence peerDropHere = null;
                StudioExplorerPacket.PeerPresence peerSourceAct = null;
                for (StudioExplorerPacket.PeerPresence pr : otherPeers) {
                    if (row.dir() && "drag".equals(pr.intentKind()) && full.equals(pr.intentTarget())) {
                        peerDropHere = pr;
                    }
                    if (("drag".equals(pr.intentKind()) || "cut".equals(pr.intentKind())) && peerHasSelectedPath(pr, full)) {
                        peerSourceAct = pr;
                    } else if ("rename".equals(pr.intentKind()) && shortExpLabel(full).equals(pr.intentSource())
                            && parentOf(full).equals(pr.currentDir())) {
                        peerSourceAct = pr;
                    }
                }

                if (dropTarget) {
                    g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, 0xFF1D352B);
                    border(g, paneX + 1, ry, paneW - 2, rowH - 1, GREEN);
                } else if (peerDropHere != null) {
                    int pc = expPeerColor(peerDropHere);
                    g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, (pc & 0x00FFFFFF) | 0x33000000);
                    border(g, paneX + 1, ry, paneW - 2, rowH - 1, pc);
                } else if (active || selected) {
                    g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, selected ? 0xFF22334D : ROW_HOT);
                    g.fill(paneX + 1, ry, paneX + 3, ry + rowH - 1, active ? GOLD : ACCENT);
                } else if (peerSourceAct != null) {
                    int pc = expPeerColor(peerSourceAct);
                    g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, (pc & 0x00FFFFFF) | 0x22000000);
                } else if (hot) {
                    g.fill(paneX + 1, ry, paneX + paneW - 1, ry + rowH - 1, ROW);
                }

                // Вертикальные линии вложенности дерева (indent guides)
                int indentPx = assetsMode ? 4 : Math.min(paneW / 2, row.depth() * 8);
                if (!assetsMode && row.depth() > 0) {
                    for (int d = 0; d < row.depth(); d++) {
                        int gx = paneX + 6 + d * 8;
                        g.fill(gx, ry, gx + 1, ry + rowH, 0x332B364A);
                    }
                }

                int rightLim = paneX + paneW - 3;
                int toggleX = -1;
                int animX = -1;
                String baseName = shortExpLabel(full);
                boolean isScript = !row.dir() && full.startsWith("scripts/") && baseName.endsWith(".sc");
                boolean isJson = !row.dir() && baseName.toLowerCase(Locale.ROOT).endsWith(".json");
                boolean isOgg = !row.dir() && com.scriptcraft.studio.StudioExplorer.isAudioName(baseName);
                var expJsonKind = isJson
                        ? com.scriptcraft.client.geo.JsonModel3d.classifyExplorerPath(full, StudioSession.docs.get("@" + full))
                        : com.scriptcraft.client.geo.JsonModel3d.JsonKind.NONE;
                boolean isModelJson = com.scriptcraft.client.geo.JsonModel3d.is3dModelKind(expJsonKind);
                boolean isPlayerAnimJson = com.scriptcraft.client.geo.JsonModel3d.isPlayerAnimKind(expJsonKind);

                if (isScript) {
                    boolean disabled = baseName.startsWith("-");
                    toggleX = rightLim - 10;
                    boolean togHot = hover(mx, my, toggleX, ry + 1, 10, 11) && my < listBottom;
                    g.fill(toggleX + 2, ry + 4, toggleX + 7, ry + 9, disabled ? 0xFF475264 : GREEN);
                    if (togHot) {
                        border(g, toggleX, ry + 1, 10, 11, GOLD);
                        tip = Messages.get("studio.exp.toggle");
                        tipX = mx + 8;
                        tipY = my + 12;
                    }
                    rightLim = toggleX - 2;
                } else if (isOgg) {
                    animX = rightLim - 12;
                    boolean playingNow = StudioAudioPlayer.isInlinePlaying(full);
                    boolean oHot = hover(mx, my, animX, ry + 1, 12, 12) && my < listBottom;
                    if (oHot || playingNow) {
                        g.fill(animX, ry + 1, animX + 12, ry + 13, playingNow ? 0xFF1A3328 : ROW_HOT);
                        border(g, animX, ry + 1, 12, 12, playingNow ? GREEN : GOLD);
                    }
                    g.drawString(this.font, playingNow ? "■" : "▶", animX + 3, ry + 3,
                            playingNow ? GOLD : (oHot ? GOLD : GREEN), false);
                    rightLim = animX - 2;
                } else if (isModelJson) {
                    animX = rightLim - 12;
                    boolean gHot = hover(mx, my, animX, ry + 1, 12, 12) && my < listBottom;
                    if (gHot) {
                        g.fill(animX, ry + 1, animX + 12, ry + 13, ROW_HOT);
                        border(g, animX, ry + 1, 12, 12, GOLD);
                        tip = Messages.get("studio.exp.open_model");
                        tipX = mx + 8;
                        tipY = my + 12;
                    }
                    g.drawString(this.font, "◈", animX + 2, ry + 3, gHot ? GOLD : 0xFF38BDF8, false);
                    rightLim = animX - 2;
                } else if (isPlayerAnimJson) {
                    animX = rightLim - 12;
                    boolean aHot = hover(mx, my, animX, ry + 1, 12, 12) && my < listBottom;
                    if (aHot) {
                        g.fill(animX, ry + 1, animX + 12, ry + 13, ROW_HOT);
                        border(g, animX, ry + 1, 12, 12, GOLD);
                        tip = Messages.get("studio.exp.open_anim");
                        tipX = mx + 8;
                        tipY = my + 12;
                    }
                    g.drawString(this.font, "✦", animX + 2, ry + 3, aHot ? GOLD : ACCENT, false);
                    rightLim = animX - 2;
                }

                // Индикатор приоритета загрузки ресурса (★100 / ▲50) для файлов и папок в resources/assets|fonts
                if (com.scriptcraft.resources.ResourcePriorities.isEligibleExplorerPath(full)) {
                    int directPrio = StudioSession.directResourcePriority(full);
                    int effPrio = directPrio > 0 ? directPrio : StudioSession.effectiveResourcePriority(full);
                    if (effPrio > 0) {
                        String prioBadge = (effPrio >= 80 ? "★" : "▲") + effPrio;
                        int bw = this.font.width(prioBadge) + 2;
                        if (rightLim - bw > paneX + indentPx + 20) {
                            rightLim -= bw;
                            int pCol = directPrio > 0
                                    ? (effPrio >= 80 ? GOLD : (effPrio >= 30 ? ACCENT : GREEN))
                                    : 0x888A96AA;
                            g.drawString(this.font, prioBadge, rightLim + 1, ry + 3, pCol, false);
                            if (hover(mx, my, rightLim, ry + 1, bw, 12) && my < listBottom) {
                                boolean ru = "ru".equals(Messages.language());
                                tip = directPrio > 0
                                        ? (ru ? "Приоритет загрузки: " + effPrio + " (скачивается первым)" : "Download priority: " + effPrio + " (downloads first)")
                                        : (ru ? "Унаследованный приоритет загрузки: " + effPrio : "Inherited download priority: " + effPrio);
                                tipX = mx + 8;
                                tipY = my + 12;
                            }
                        }
                    }
                }

                // Индикатор блокировки файла/папки или заблокированных полей внутри (🔒)
                StudioExplorerPacket.LockInfo directLock = StudioSession.explorerLocks.get(full);
                StudioExplorerPacket.LockInfo effLock = directLock != null ? directLock : StudioSession.findLock(full);
                int rangeCnt = effLock == null && !row.dir() ? StudioSession.countRangeLocksOnPath(full) : 0;
                if ((effLock != null || rangeCnt > 0) && rightLim - 10 > paneX + indentPx + 20) {
                    boolean ownLock = effLock != null && selfId != null && selfId.equals(effLock.ownerId());
                    rightLim -= 9;
                    int lkCol = effLock != null ? (ownLock ? GOLD : RED) : 0xCC58A6FF;
                    g.drawString(this.font, "🔒", rightLim, ry + 3, lkCol, false);
                    if (hover(mx, my, rightLim - 1, ry + 1, 10, 12) && my < listBottom) {
                        tip = effLock != null
                                ? String.format(Locale.ROOT, Messages.get("studio.lock.badge_tip"), effLock.ownerName())
                                : String.format(Locale.ROOT, Messages.get("studio.lock.has_ranges_tip"), rangeCnt);
                        tipX = mx + 8;
                        tipY = my + 12;
                    }
                    rightLim -= 2;
                }

                // Головы соавторов в папке/подпапке и редактирующих файл
                java.util.Set<UUID> drawnHeads = new java.util.HashSet<>();
                for (StudioExplorerPacket.PeerPresence pr : otherPeers) {
                    boolean inThisFolder = row.dir() && !row.expanded()
                            && (full.equals(pr.currentDir()) || pr.currentDir().startsWith(full + "/")
                            || pr.activeFile().startsWith(full + "/"));
                    boolean inThisDirDirect = row.dir() && full.equals(pr.currentDir());
                    boolean inThisFile = !row.dir() && full.equals(pr.activeFile());
                    if (!inThisFolder && !inThisDirDirect && !inThisFile) continue;
                    if (rightLim - 10 < paneX + indentPx + 22) break;
                    drawnHeads.add(pr.id());
                    rightLim -= 9;
                    int pc = expPeerColor(pr);
                    g.fill(rightLim - 1, ry + 2, rightLim + 8, ry + 11, pc);
                    blitHead(g, pr.id(), rightLim, ry + 3, 7);
                    if (hover(mx, my, rightLim - 1, ry + 2, 9, 9) && my < listBottom) {
                        tip = (row.dir())
                                ? String.format(Locale.ROOT, Messages.get("studio.exp.peer_in_dir"), pr.name(),
                                pr.currentDir().isEmpty() ? "scriptcraft/" : pr.currentDir())
                                : String.format(Locale.ROOT, Messages.get("studio.exp.peer_editing"), pr.name(), baseName);
                        tipX = mx + 8;
                        tipY = my + 12;
                    }
                    rightLim -= 2;
                }
                if (!row.dir()) {
                    for (StudioExplorerPacket.ActiveEditor ed : StudioSession.activeEditors) {
                        if ((selfId != null && selfId.equals(ed.id())) || drawnHeads.contains(ed.id())) continue;
                        if (!ed.path().equals(full)) continue;
                        if (rightLim - 10 < paneX + indentPx + 22) break;
                        rightLim -= 9;
                        int pc = peerColor(ed.name());
                        g.fill(rightLim - 1, ry + 2, rightLim + 8, ry + 11, pc);
                        blitHead(g, ed.id(), rightLim, ry + 3, 7);
                        rightLim -= 2;
                    }
                }

                int tx = paneX + 4 + indentPx;
                if (isCut) {
                    g.drawString(this.font, "✂", tx, ry + 3, GOLD, false);
                    tx += 8;
                } else if (peerSourceAct != null) {
                    String sym = "drag".equals(peerSourceAct.intentKind()) ? "⇄"
                            : ("cut".equals(peerSourceAct.intentKind()) ? "✂" : "✎");
                    g.drawString(this.font, sym, tx, ry + 3, expPeerColor(peerSourceAct), false);
                    tx += 8;
                } else if (row.dir()) {
                    int fCol = dropTarget ? GREEN : (peerDropHere != null ? expPeerColor(peerDropHere) : GOLD);
                    g.drawString(this.font, row.expanded() ? "▾" : "▸", tx, ry + 3, fCol, false);
                    tx += 7;
                    g.fill(tx, ry + 5, tx + 6, ry + 10, fCol);
                    g.fill(tx, ry + 4, tx + 3, ry + 5, fCol);
                    tx += 8;
                } else {
                    boolean hasErr = false;
                    if (isScript) {
                        for (ScriptLog.Issue issue : StudioSession.issues) {
                            if (issue.file().equals(tabKey)) {
                                hasErr = true;
                                break;
                            }
                        }
                    }
                    if (hasErr) {
                        g.fill(tx, ry + 5, tx + 4, ry + 9, RED);
                        tx += 6;
                    } else if (dirty(tabKey)) {
                        g.fill(tx, ry + 5, tx + 4, ry + 9, GOLD);
                        tx += 6;
                    } else {
                        String badgeIc = StudioExplorerHelper.fileBadgeIcon(full);
                        int badgeCol = StudioExplorerHelper.fileBadgeColor(full);
                        g.drawString(this.font, badgeIc, tx, ry + 3, badgeCol, false);
                        tx += this.font.width(badgeIc) + 3;
                    }
                }

                if (ClientUiSettings.isBookmarked(full) && rightLim - tx > 22) {
                    g.drawString(this.font, "★", tx, ry + 3, GOLD, false);
                    tx += 7;
                }

                boolean disabled = isScript && baseName.startsWith("-");
                int color = isCut ? 0x998A96AA
                        : (row.dir() ? (dropTarget ? GREEN : GOLD)
                        : (active || selected ? 0xFFFFFFFF : (disabled ? 0xFF636E80 : (hot ? TEXT : MUTED))));
                int maxW = Math.max(10, rightLim - tx);
                StudioExplorerHelper.drawHighlightedText(g, this.font, row.displayName(), row.matchIndices(),
                        tx, ry + 3, maxW, color, GOLD);

                if (hot && toggleX < 0 || (hot && mx < (toggleX > 0 ? toggleX : (animX > 0 ? animX : paneX + paneW)))) {
                    hoveredOut = new String[]{full, row.dir() ? "1" : "0", Integer.toString(ry)};
                }
                sidebarHits.add(new SidebarHit(paneX + 1, ry, paneW - 2, rowH - 1, full, row.toggleDirPath(),
                        row.dir(), false, toggleX, animX));
            }
            ry += rowH;
        }

        if (drag == Drag.EXPLORER_MARQUEE) {
            int rx1 = Math.max(paneX, Math.min(expMarqueeX1, expMarqueeX2));
            int ry1 = Math.max(listTop, Math.min(expMarqueeY1, expMarqueeY2));
            int rx2 = Math.min(paneX + paneW, Math.max(expMarqueeX1, expMarqueeX2));
            int ry2 = Math.min(listBottom, Math.max(expMarqueeY1, expMarqueeY2));
            if (rx2 > rx1 && ry2 > ry1) {
                g.fill(rx1, ry1, rx2, ry2, 0x3338BDF8);
                border(g, rx1, ry1, rx2 - rx1, ry2 - ry1, 0xFF38BDF8);
            }
        }
        g.disableScissor();
        return hoveredOut;
    }

    /** Прямые элементы текущей папки {@link StudioSession#explorerGridDir} для режима Сетки (с плиткой «← ..» наверх). */
    private List<StudioExplorerHelper.TreeRow> buildGridRowsForCurrentDir(String filterText) {
        if (filterText != null && !filterText.isBlank()) {
            return StudioExplorerHelper.buildTreeRows(StudioSession.projectTree, StudioSession.expandedDirs, filterText);
        }
        String cur = StudioSession.explorerGridDir == null ? "" : StudioSession.explorerGridDir;
        List<StudioExplorerHelper.TreeRow> out = new ArrayList<>();
        if (!cur.isEmpty()) {
            out.add(new StudioExplorerHelper.TreeRow(parentOf(cur), "$up$", "← ..", "", true, false, 0, 0L, 0L, new int[0]));
        }
        List<StudioExplorerPacket.TreeItem> dirs = new ArrayList<>();
        List<StudioExplorerPacket.TreeItem> files = new ArrayList<>();
        for (StudioExplorerPacket.TreeItem it : StudioSession.projectTree) {
            if (parentOf(it.path()).equals(cur)) {
                if (it.dir()) dirs.add(it);
                else files.add(it);
            }
        }
        dirs.sort((a, b) -> a.path().compareToIgnoreCase(b.path()));
        files.sort((a, b) -> a.path().compareToIgnoreCase(b.path()));
        for (StudioExplorerPacket.TreeItem it : dirs) {
            out.add(new StudioExplorerHelper.TreeRow(it.path(), it.path(), shortExpLabel(it.path()), cur, true, false, 0, 0L, it.modifiedMs(), new int[0]));
        }
        for (StudioExplorerPacket.TreeItem it : files) {
            out.add(new StudioExplorerHelper.TreeRow(it.path(), it.path(), shortExpLabel(it.path()), cur, false, false, 0, it.size(), it.modifiedMs(), new int[0]));
        }
        return out;
    }

    private String[] renderSidebarGrid(GuiGraphics g, int mx, int my, int paneX, int paneW,
                                       int listTop, int listBottom, int listH,
                                       List<StudioExplorerHelper.TreeRow> rawRows,
                                       List<StudioExplorerPacket.PeerPresence> otherPeers,
                                       UUID selfId) {
        List<StudioExplorerHelper.TreeRow> tiles = new ArrayList<>();
        for (StudioExplorerHelper.TreeRow r : rawRows) {
            if (!r.fullPath().startsWith("$grp:")) {
                tiles.add(r);
            }
        }
        int cols = Math.max(2, paneW / 58);
        int gap = 3;
        int tileW = Math.max(38, (paneW - gap * (cols + 1)) / cols);
        int tileH = 44;
        int numRows = (tiles.size() + cols - 1) / cols;
        sidebarMaxScroll = Math.max(0, numRows * (tileH + gap) + 4 - listH);
        sidebarScroll = Math.max(0, Math.min(sidebarScroll, sidebarMaxScroll));
        String[] hoveredOut = null;

        g.enableScissor(paneX, listTop, paneX + paneW, listBottom);
        for (int idx = 0; idx < tiles.size(); idx++) {
            StudioExplorerHelper.TreeRow row = tiles.get(idx);
            int r = idx / cols;
            int c = idx % cols;
            int tx = paneX + gap + c * (tileW + gap);
            int ty = listTop + gap + r * (tileH + gap) - sidebarScroll;
            if (ty + tileH < listTop || ty > listBottom) continue;

            boolean isUpTile = "$up$".equals(row.toggleDirPath());
            String full = row.fullPath();
            String baseName = isUpTile ? "← .." : shortExpLabel(full);
            String tabKey = full.startsWith("scripts/") && full.endsWith(".sc")
                    ? full.substring("scripts/".length()) : "@" + full;
            boolean active = !isUpTile && tabKey.equals(StudioSession.active);
            boolean selected = !isUpTile && StudioSession.isExplorerSelected(full);
            boolean hot = hover(mx, my, tx, ty, tileW, tileH) && my >= listTop && my < listBottom;
            boolean dropTarget = (isUpTile || row.dir()) && hot && drag == Drag.EXPLORER_MOVE && !selected;

            int bg = dropTarget ? 0xFF1D352B : (selected || active ? 0xFF21334E : (hot ? ROW_HOT : 0xFF141B27));
            int brd = dropTarget ? GREEN : (active ? GOLD : (selected ? ACCENT : (hot ? EDGE_HOT : EDGE)));
            NanoVgEngine.nvgFillRoundedSolid(g, tx, ty, tileW, tileH, 4.5f, bg);
            NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty, tileW, tileH, 4.5f, 1.0f, brd, EDGE);

            int animX = -1;
            int previewBoxH = tileH - 13;
            if (isUpTile) {
                g.drawCenteredString(this.font, "↰ ..", tx + tileW / 2, ty + 11, dropTarget ? GREEN : ACCENT);
            } else if (row.dir()) {
                int fx = tx + (tileW - 14) / 2;
                int fy = ty + 9;
                g.fill(fx, fy + 2, fx + 14, fy + 12, dropTarget ? GREEN : GOLD);
                g.fill(fx, fy, fx + 6, fy + 2, dropTarget ? GREEN : GOLD);
            } else if (com.scriptcraft.studio.StudioExplorer.isImageName(baseName)) {
                TexturePreview.Image img = TexturePreview.lookupExplorer(full);
                if (img != null && img.width() > 0 && img.height() > 0) {
                    int maxThumb = Math.min(tileW - 8, previewBoxH - 4);
                    float sc = Math.min(maxThumb / (float) img.width(), maxThumb / (float) img.height());
                    int dw = Math.max(8, Math.round(img.width() * sc));
                    int dh = Math.max(8, Math.round(img.height() * sc));
                    g.blit(img.id(), tx + (tileW - dw) / 2, ty + 2 + (previewBoxH - 2 - dh) / 2,
                            dw, dh, 0, 0, img.width(), img.height(), img.width(), img.height());
                    String dim = img.width() + "×" + img.height();
                    if (this.font.width(dim) <= tileW - 4) {
                        g.drawString(this.font, dim, tx + 2, ty + 2, 0xAA8A96AA, false);
                    }
                } else {
                    g.drawCenteredString(this.font, "PNG", tx + tileW / 2, ty + 11, GREEN);
                }
            } else if (com.scriptcraft.studio.StudioExplorer.isAudioName(baseName)) {
                boolean playingNow = StudioAudioPlayer.isInlinePlaying(full);
                animX = tx + (tileW - 16) / 2;
                int ay = ty + 7;
                boolean oHot = hover(mx, my, animX, ay, 16, 15) && my < listBottom;
                g.fill(animX, ay, animX + 16, ay + 15, playingNow ? 0xFF1A3628 : (oHot ? ROW_HOT : 0xFF0E1420));
                border(g, animX, ay, 16, 15, playingNow ? GREEN : (oHot ? GOLD : 0xFFF59E0B));
                g.drawString(this.font, playingNow ? "■" : "▶", animX + 5, ay + 4, playingNow ? GOLD : GREEN, false);
            } else if (StudioGeoViewer.is3dModelExplorerPath(full, StudioSession.docs.get("@" + full))) {
                animX = tx + (tileW - 22) / 2;
                g.drawCenteredString(this.font, "◈ 3D", tx + tileW / 2, ty + 11, 0xFF38BDF8);
            } else if (com.scriptcraft.client.geo.JsonModel3d.isPlayerAnimKind(
                    com.scriptcraft.client.geo.JsonModel3d.classifyExplorerPath(full, StudioSession.docs.get("@" + full)))) {
                animX = tx + (tileW - 22) / 2;
                g.drawCenteredString(this.font, "✦ Anim", tx + tileW / 2, ty + 11, ACCENT);
            } else {
                String ic = StudioExplorerHelper.fileBadgeIcon(full);
                g.drawCenteredString(this.font, ic, tx + tileW / 2, ty + 11, StudioExplorerHelper.fileBadgeColor(full));
            }

            if (!isUpTile) {
                StudioExplorerPacket.LockInfo lk = StudioSession.findLock(full);
                if (lk != null) {
                    boolean mine = selfId != null && selfId.equals(lk.ownerId());
                    g.drawString(this.font, "🔒", tx + tileW - 10, ty + 2, mine ? GOLD : RED, false);
                }
            }

            g.fill(tx + 1, ty + tileH - 12, tx + tileW - 1, ty + tileH - 1, 0xAA0C111A);
            g.drawString(this.font, trim(baseName, tileW - 4), tx + 2, ty + tileH - 10,
                    isUpTile ? ACCENT : (row.dir() ? GOLD : (selected || hot ? 0xFFFFFFFF : TEXT)), false);

            if (hot && !isUpTile) {
                hoveredOut = new String[]{full, row.dir() ? "1" : "0", Integer.toString(ty)};
            }
            sidebarHits.add(new SidebarHit(tx, ty, tileW, tileH, full, row.toggleDirPath(), row.dir(), isUpTile, -1, animX));
        }
        g.disableScissor();
        return hoveredOut;
    }

    private void paintExpBtn(GuiGraphics g, int mx, int my, int x, int y, String sym, boolean enabled, String hint) {
        boolean hot = enabled && hover(mx, my, x, y, 14, 13);
        if (hot) {
            NanoVgEngine.nvgFillRoundedSolid(g, x, y, 14, 13, 3.0f, ROW_HOT);
            if (hint != null) {
                tip = hint;
                tipX = mx + 6;
                tipY = my + 14;
            }
        }
        int col = !enabled ? 0xFF424D60 : (hot ? GOLD : TEXT);
        float cx = x + 7.0f;
        float cy = y + 6.5f;
        float sz = 9.5f;
        switch (sym) {
            case "+" -> StudioIcons.drawNewFile(g, cx, cy, sz, col);
            case "D" -> StudioIcons.drawNewFolder(g, cx, cy, sz, col);
            case "✂" -> StudioIcons.drawCut(g, cx, cy, sz, col);
            case "⎘" -> StudioIcons.drawPaste(g, cx, cy, sz, col);
            case "✎" -> StudioIcons.drawRename(g, cx, cy, sz, col);
            case "-" -> StudioIcons.drawTrash(g, cx, cy, sz, col);
            case "🔒" -> StudioIcons.drawLock(g, cx, cy, sz, true, col);
            case "🔓" -> StudioIcons.drawLock(g, cx, cy, sz, false, col);
            default -> g.drawString(this.font, sym, x + (14 - this.font.width(sym)) / 2, y + 3, col, false);
        }
    }

    private static String parentOf(String dir) {
        if (dir == null || dir.isEmpty()) return "";
        int slash = dir.lastIndexOf('/');
        return slash < 0 ? "" : dir.substring(0, slash);
    }

    private void navigateDir(String next, boolean recordHistory) {
        String cur = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
        String norm = com.scriptcraft.studio.StudioExplorer.normalizeRel(next);
        if (recordHistory && !norm.equals(cur)) {
            StudioSession.dirBack.push(cur);
            StudioSession.dirForward.clear();
        }
        StudioSession.explorerDir = norm;
        StudioSession.clearExplorerSelection();
        sidebarScroll = 0;
        ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.LIST, norm, ""));
    }

    private static final int AC_MAX_VIS = 8;

    private void renderAutocomplete(GuiGraphics g, int mx, int my, ScriptDocument doc) {
        List<StudioAutocomplete.Item> items = acMatch.items();
        int vis = Math.min(AC_MAX_VIS, items.size());
        int maxW = 220;
        for (StudioAutocomplete.Item item : items) {
            int badgeW = 28;
            int lblW = this.font.width(item.label());
            int hintW = (item.hint() != null && !item.hint().isEmpty()) ? Math.min(130, this.font.width(item.hint()) + 14) : 0;
            maxW = Math.max(maxW, badgeW + lblW + hintW + 22);
        }
        int maxAvailW = Math.max(200, Math.min(520, editorW - 14));
        acW = Math.min(maxAvailW, Math.max(240, maxW));

        acSel = Math.max(0, Math.min(acSel, items.size() - 1));
        if (acSel < acScroll) {
            acScroll = acSel;
        } else if (acSel >= acScroll + vis) {
            acScroll = acSel - vis + 1;
        }
        acScroll = Math.max(0, Math.min(acScroll, Math.max(0, items.size() - vis)));

        // Панель полной подсказки выбранного элемента (полный путь/синтаксис + полное описание без обрезки!)
        StudioAutocomplete.Item curSel = items.get(acSel);
        List<String> detailPathLines = wrapAutocompleteLine(curSel.label(), acW - 16, 2);
        String curHint = curSel.hint() == null ? "" : curSel.hint().strip();
        boolean showHintLine = !curHint.isEmpty() && !curHint.equalsIgnoreCase(curSel.label());
        int detailH = 6 + detailPathLines.size() * 9 + (showHintLine ? 10 : 0);
        int footerH = 12;
        acH = vis * 14 + 6 + detailH + footerH;

        String row = doc.lines.get(Math.max(0, Math.min(doc.lines.size() - 1, doc.line)));
        int cx = textX(row, Math.min(doc.col, row.length()));
        int cy = editorY + (doc.line - doc.scroll) * LINE_H + LINE_H + 3;
        if (cy + acH > editorY + editorH) {
            cy = Math.max(editorY + 2, cy - acH - LINE_H - 4);
        }
        acX = Math.max(editorX + 4, Math.min(cx, editorX + editorW - acW - 8));
        acY = cy;

        NanoVgEngine.nvgDropShadow(g, acX, acY, acW, acH, 6f, 8f, 2f, 0x99000000);
        NanoVgEngine.nvgFillRoundedGradient(g, acX, acY, acW, acH, 6f, 0xFA121A2A, 0xFA0B101B, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, acX, acY, acW, acH, 6f, 1.1f, acTouched ? GOLD : ACCENT, 0xFF263650);

        int innerRight = acX + acW - (items.size() > vis ? 8 : 4);
        long nowMs = System.currentTimeMillis();
        for (int v = 0; v < vis; v++) {
            int idx = acScroll + v;
            StudioAutocomplete.Item it = items.get(idx);
            int iy = acY + 3 + v * 14;
            boolean sel = idx == acSel;
            boolean hot = hover(mx, my, acX + 2, iy, acW - 4, 14);
            if (sel || hot) {
                NanoVgEngine.nvgFillRoundedSolid(g, acX + 3, iy, innerRight - (acX + 3), 13.5f, 3.0f, sel ? ROW_HOT : ROW);
                if (sel) {
                    NanoVgEngine.nvgFillRoundedSolid(g, acX + 3, iy + 1.5f, 2.2f, 10.5f, 1.1f, it.tagColor());
                }
            }
            // Цветной бейдж категории (EVT / EFF / EXP / CND / GUI / VAR / FUN / SND / TEX / GEO / ANM / ITM)
            int bx = acX + 7;
            int bw = 24;
            NanoVgEngine.nvgFillRoundedSolid(g, bx, iy + 2, bw, 10, 2.5f, (it.tagColor() & 0x00FFFFFF) | 0x2E000000);
            int tw = this.font.width(it.tag());
            g.pose().pushPose();
            float bScale = tw > 20 ? 20.0f / tw : 0.78f;
            g.pose().translate(bx + bw / 2.0f, iy + 4.0f, 0);
            g.pose().scale(bScale, bScale, 1.0f);
            g.drawString(this.font, it.tag(), (int) (-tw / 2.0f), 0, it.tagColor(), false);
            g.pose().popPose();

            int textStart = bx + bw + 5;
            String hint = it.hint();
            int availLblW = innerRight - textStart - 4;
            if (hint != null && !hint.isEmpty() && availLblW > 170) {
                int maxHintW = Math.min(130, availLblW / 3);
                String trimmedHint = trim(hint, maxHintW);
                int hw = this.font.width(trimmedHint);
                g.drawString(this.font, trimmedHint, innerRight - hw - 3, iy + 3, MUTED, false);
                availLblW -= (hw + 10);
            }
            int lblMaxW = Math.max(48, availLblW);
            String fullLbl = it.label();
            int fullW = this.font.width(fullLbl);
            if (sel && fullW > lblMaxW) {
                // Плавная бегущая строка для выбранного длинного пути ресурса / шаблона
                int overflow = fullW - lblMaxW + 14;
                long elapsed = Math.max(0L, nowMs - acSelChangedMs);
                long pauseStart = 650L;
                long scrollMs = Math.max(400L, (overflow * 1000L) / 46L);
                long pauseEnd = 850L;
                long cycle = pauseStart + scrollMs + pauseEnd;
                long phase = elapsed % cycle;
                float shift = 0f;
                if (phase > pauseStart) {
                    if (phase < pauseStart + scrollMs) {
                        shift = ((phase - pauseStart) / (float) scrollMs) * overflow;
                    } else {
                        shift = overflow;
                    }
                }
                g.enableScissor(textStart, iy, textStart + lblMaxW, iy + 14);
                g.drawString(this.font, fullLbl, textStart - Math.round(shift), iy + 3, GOLD, false);
                g.disableScissor();
            } else {
                g.drawString(this.font, trim(fullLbl, lblMaxW), textStart, iy + 3, sel ? GOLD : TEXT, false);
            }
        }

        // Тонкий интерактивный скроллбар при большом списке совпадений
        if (items.size() > vis) {
            int trackTop = acY + 3;
            int trackH = vis * 14;
            acSb.draw(g, acX + acW - 6, trackTop, 3, trackH, acScroll, items.size() - vis, vis, mx, my);
        } else {
            acSb.reset();
        }

        // Блок подробной полной подсказки для выбранного пункта (виден весь путь ресурса + полное описание!)
        int dy = acY + 4 + vis * 14;
        g.fill(acX + 2, dy, acX + acW - 2, dy + detailH, 0xF0090E18);
        g.fill(acX + 2, dy, acX + acW - 2, dy + 1, (curSel.tagColor() & 0x00FFFFFF) | 0x66000000);
        int textY = dy + 3;
        for (String dl : detailPathLines) {
            g.drawString(this.font, dl, acX + 8, textY, 0xFFF2F6FC, false);
            textY += 9;
        }
        if (showHintLine) {
            g.pose().pushPose();
            g.pose().translate(acX + 8, textY + 1, 0);
            g.pose().scale(0.84f, 0.84f, 1.0f);
            g.drawString(this.font, trim(curHint, (int) ((acW - 16) / 0.84f)), 0, 0, 0xFF94A3B8, false);
            g.pose().popPose();
        }

        // Нижняя строка-подсказка управления
        int fy = dy + detailH;
        g.fill(acX + 2, fy, acX + acW - 2, acY + acH - 2, 0xEE070B13);
        g.fill(acX + 2, fy, acX + acW - 2, fy + 1, 0x2638BDF8);
        boolean ruFoot = "ru".equals(Messages.language());
        String foot = acTouched
                ? (ruFoot
                        ? "Tab / Enter — вставить   ↑↓ — выбор   Esc — скрыть   (" + (acSel + 1) + "/" + items.size() + ")"
                        : "Tab / Enter — insert   ↑↓ — select   Esc — hide   (" + (acSel + 1) + "/" + items.size() + ")")
                : (ruFoot
                        ? "Tab — вставить   ↑↓ — выбрать   Enter — новая строка   (" + (acSel + 1) + "/" + items.size() + ")"
                        : "Tab — insert   ↑↓ — select   Enter — new line   (" + (acSel + 1) + "/" + items.size() + ")");
        g.pose().pushPose();
        g.pose().translate(acX + 7, fy + 3, 0);
        g.pose().scale(0.75f, 0.75f, 1.0f);
        g.drawString(this.font, trim(foot, (int) ((acW - 14) / 0.75f)), 0, 0, MUTED, false);
        g.pose().popPose();
    }

    private List<String> wrapAutocompleteLine(String text, int maxPx, int maxLines) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        if (this.font.width(text) <= maxPx || maxLines <= 1) {
            out.add(trim(text, maxPx));
            return out;
        }
        String rem = text;
        while (!rem.isEmpty() && out.size() < maxLines) {
            if (out.size() == maxLines - 1 || this.font.width(rem) <= maxPx) {
                out.add(trim(rem, maxPx));
                break;
            }
            int cut = rem.length();
            while (cut > 1 && this.font.width(rem.substring(0, cut)) > maxPx) {
                cut--;
            }
            // Пытаемся перенести красиво по разделителю ('/', ':', ' ', '.')
            int nice = -1;
            for (int i = cut; i >= Math.max(8, cut - 18); i--) {
                char ch = rem.charAt(i - 1);
                if (ch == '/' || ch == ':' || ch == ' ' || ch == '.') {
                    nice = i;
                    break;
                }
            }
            int split = nice > 0 ? nice : cut;
            out.add(rem.substring(0, split));
            rem = rem.substring(split);
        }
        return out;
    }

    private void refreshAutocomplete(ScriptDocument doc, boolean manual) {
        if (doc == null || !doc.loaded || doc.genericFile || (!manual && !ClientUiSettings.autocomplete())) {
            acMatch = null;
            acTouched = false;
            return;
        }
        int lineIdx = Math.max(0, Math.min(doc.lines.size() - 1, doc.line));
        acMatch = StudioAutocomplete.suggest(doc.lines, lineIdx, doc.col, manual);
        acSel = 0;
        acSelChangedMs = System.currentTimeMillis();
        acScroll = 0;
        acTouched = manual;
    }

    private void applyAutocomplete(ScriptDocument doc) {
        if (doc == null || acMatch == null || acMatch.items().isEmpty()) {
            acMatch = null;
            acTouched = false;
            return;
        }
        StudioAutocomplete.Item pick = acMatch.items().get(Math.max(0, Math.min(acSel, acMatch.items().size() - 1)));
        String row = doc.lines.get(doc.line);
        int curCol = Math.max(0, Math.min(row.length(), doc.col));
        int from = Math.max(0, Math.min(acMatch.replaceFrom(), curCol));
        doc.box = false;
        doc.anchorLine = doc.line;
        doc.anchorCol = from;
        doc.col = curCol;
        doc.insert(pick.insertText());
        int targetCol = Math.max(0, Math.min(doc.lines.get(doc.line).length(), from + pick.caretOffset()));
        doc.col = targetCol;
        doc.anchorCol = targetCol;
        acMatch = null;
        acTouched = false;
    }

    private void renderGotoBox(GuiGraphics g) {
        int w = 188;
        int h = 50;
        int x = px + (pw - w) / 2;
        int y = py + (ph - h) / 2;
        g.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x88000000);
        g.fill(x, y, x + w, y + h, 0xFF121824);
        g.fill(x + 1, y + 1, x + w - 1, y + 16, BAR);
        border(g, x, y, w, h, ACCENT);
        g.drawString(this.font, trim(Messages.get("studio.goto"), w - 16), x + 8, y + 5, ACCENT, false);
        gotoField.render(g, this.font, x + 8, y + 24, w - 16, 16, true, Messages.get("studio.goto") + "...", 0xFF0B1018, ACCENT, TEXT, MUTED);
    }

    private void renderSettings(GuiGraphics g, int mx, int my) {
        hotkeyHits.clear();
        themeChipHits.clear();
        themeSlotHits.clear();
        int y0 = contentY() + 8;
        int availH = Math.max(120, contentH() - 12);
        int midX = px + Math.max(262, Math.min(340, pw * 52 / 100));

        // --- Левая колонка (скроллируемая): Масштаб Studio, Звуки клавиш, Темы + Своя палитра, Уведомления, Редактор ---
        int colX = px + 10;
        int colW = Math.max(220, midX - colX - 8);
        setLeftAreaX = colX;
        setLeftAreaY = y0 - 2;
        setLeftAreaW = colW;
        setLeftAreaH = availH + 2;
        NanoVgEngine.nvgFillRoundedGradient(g, colX, y0 - 2, colW, availH + 2, 6f, StudioTheme.panelTop(), StudioTheme.panelBot(), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, colX, y0 - 2, colW, availH + 2, 6f, 1.0f, EDGE_HOT, EDGE);

        int x = colX + 10;
        int innerW = Math.max(180, colW - 24);
        int effMx = hover(mx, my, colX, y0, colW - 8, availH) ? mx : -10000;
        int effMy = hover(mx, my, colX, y0, colW - 8, availH) ? my : -10000;
        boolean ru = "ru".equals(ClientUiSettings.language());

        g.enableScissor(colX + 2, y0, colX + colW - 2, y0 + availH - 2);
        int y = y0 + 5 - settingsLeftScroll;

        // 1) Интерфейс Studio: Глобальный масштаб (20%–200%) + Звуки клавиш
        g.drawString(this.font, ru ? "Интерфейс Studio" : "Studio Interface", x, y, GOLD, false);
        y += 14;
        float shownStudioScale = pendingStudioScale > 0f ? pendingStudioScale : ClientUiSettings.studioScale();
        int pct = Math.round(shownStudioScale * 100f);
        String scaleLbl = (ru ? "Масштаб Studio: " : "Studio UI Scale: ") + pct + "%";
        g.drawString(this.font, scaleLbl, x, y, TEXT, false);
        setScale75X = x + Math.max(106, innerW - 76);
        setScale100X = setScale75X + 24;
        setScale125X = setScale100X + 28;
        paintMiniBtn(g, effMx, effMy, setScale75X, y - 2, 22, 12, "75%", "set:sc75");
        paintMiniBtn(g, effMx, effMy, setScale100X, y - 2, 26, 12, "100%", "set:sc100");
        paintMiniBtn(g, effMx, effMy, setScale125X, y - 2, 26, 12, "125%", "set:sc125");
        slider3Y = y + 13;
        sliderX = x;
        drawSlider(g, x, slider3Y, (shownStudioScale - 0.20f) / 1.80f);
        y += 23;

        setKeySndX = x;
        setKeySndY = y;
        drawSettingsCheck(g, effMx, effMy, x, y, innerW, "set:keysnd",
                ru ? "Звуки клавиш при вводе (keyboard_ux)" : "Keyboard typing sounds (keyboard_ux)",
                ClientUiSettings.keyboardSounds());
        y += 18;

        // 2) Клиентские темы Studio + конструктор своей палитры
        g.fill(x, y, x + innerW, y + 1, EDGE);
        y += 6;
        g.drawString(this.font, ru ? "Тема оформления (клиент)" : "Studio Theme (Client)", x, y, GOLD, false);
        y += 13;

        StudioTheme.Preset activePreset = StudioTheme.activePreset();
        StudioTheme.Preset[] presets = StudioTheme.Preset.values();
        int cols = 4;
        int gap = 4;
        int chipW = Math.max(44, (innerW - gap * (cols - 1)) / cols);
        int chipH = 22;
        for (int i = 0; i < presets.length; i++) {
            StudioTheme.Preset pr = presets[i];
            int cx = x + (i % cols) * (chipW + gap);
            int cy = y + (i / cols) * (chipH + gap);
            boolean sel = pr == activePreset;
            boolean hot = hover(effMx, effMy, cx, cy, chipW, chipH);
            int bgTop = 0xFF000000 | (pr == StudioTheme.Preset.CUSTOM ? ClientUiSettings.customThemeSurface() : pr.surfaceRgb);
            int bgBot = 0xFF000000 | (pr == StudioTheme.Preset.CUSTOM ? ClientUiSettings.customThemeBg() : pr.bgRgb);
            int ac = 0xFF000000 | (pr == StudioTheme.Preset.CUSTOM ? ClientUiSettings.customThemeAccent() : pr.accentRgb);
            int gd = 0xFF000000 | (pr == StudioTheme.Preset.CUSTOM ? ClientUiSettings.customThemeGold() : pr.goldRgb);
            NanoVgEngine.nvgFillRoundedGradient(g, cx, cy, chipW, chipH, 4f, bgTop, bgBot, false);
            NanoVgEngine.nvgStrokeRoundedRect(g, cx, cy, chipW, chipH, 4f, sel ? 1.4f : 1.0f,
                    sel ? gd : (hot ? ac : EDGE), sel ? ac : EDGE);
            // 2 цветных кружка превью палитры + название темы
            NanoVgEngine.nvgFillCircle(g, cx + 6.5f, cy + 7.5f, 2.7f, ac, ac);
            NanoVgEngine.nvgFillCircle(g, cx + 12.5f, cy + 7.5f, 2.7f, gd, gd);
            g.drawString(this.font, trim(pr.label(), chipW - 8), cx + 4, cy + 12,
                    sel ? gd : (0xFF000000 | pr.textRgb), false);
            themeChipHits.add(new ThemeChipHit(cx, cy, chipW, chipH, pr));
        }
        y += ((presets.length + cols - 1) / cols) * (chipH + gap) + 3;

        // Конструктор своей палитры (6 слотов + RGB-ползунки)
        if (activePreset == StudioTheme.Preset.CUSTOM) {
            String[] slotNames = ru
                    ? new String[]{"Фон", "Панель", "Шапка", "Акцент", "Золото", "Текст"}
                    : new String[]{"BG", "Panel", "Header", "Accent", "Gold", "Text"};
            int swW = Math.max(28, (innerW - 5 * 3) / 6);
            for (int s = 0; s < 6; s++) {
                int sx = x + s * (swW + 3);
                int sRgb = ClientUiSettings.customThemeSlot(s);
                boolean on = themeSelectedSlot == s;
                boolean hot = hover(effMx, effMy, sx, y, swW, 20);
                NanoVgEngine.nvgFillRoundedSolid(g, sx, y, swW, 10, 2.5f, 0xFF000000 | sRgb);
                NanoVgEngine.nvgStrokeRoundedRect(g, sx, y, swW, 20, 3f, on ? 1.3f : 0.9f, on ? GOLD : (hot ? ACCENT : EDGE), EDGE);
                g.drawString(this.font, trim(slotNames[s], swW - 2), sx + 2, y + 11, on ? GOLD : MUTED, false);
                themeSlotHits.add(new ThemeSlotHit(sx, y, swW, 20, s));
            }
            y += 24;
            int curRgb = ClientUiSettings.customThemeSlot(themeSelectedSlot);
            int cr = (curRgb >> 16) & 0xFF, cg = (curRgb >> 8) & 0xFF, cb = curRgb & 0xFF;
            g.drawString(this.font, String.format(Locale.ROOT, "%s  #%06X", slotNames[themeSelectedSlot], curRgb), x, y, TEXT, false);
            y += 11;
            themeRgbX = x + 14;
            themeRgbW = Math.max(120, innerW - 44);
            themeRgbR_Y = y + 3;
            drawColorChannelSlider(g, x, y, themeRgbX, themeRgbW, "R", cr, 0xFFEF4444);
            y += 12;
            themeRgbG_Y = y + 3;
            drawColorChannelSlider(g, x, y, themeRgbX, themeRgbW, "G", cg, 0xFF22C55E);
            y += 12;
            themeRgbB_Y = y + 3;
            drawColorChannelSlider(g, x, y, themeRgbX, themeRgbW, "B", cb, 0xFF3B82F6);
            y += 15;
        } else {
            themeRgbW = 0;
        }

        // 3) Уведомления
        g.fill(x, y, x + innerW, y + 1, EDGE);
        y += 6;
        g.drawString(this.font, Messages.get("log.settings"), x, y, GOLD, false);
        y += 15;
        g.drawString(this.font, Messages.get("log.key"), x, y + 2, MUTED, false);
        int kbW = Math.max(92, innerW - 96);
        g.fill(x + 96, y, x + 96 + kbW, y + 14, listening ? ROW_HOT : ROW);
        border(g, x + 96, y, kbW, 14, listening ? GOLD : EDGE);
        g.drawString(this.font, trim(listening ? Messages.get("log.key_wait") : ClientUiSettings.keyLabel(), kbW - 8), x + 101, y + 3, listening ? GOLD : TEXT, false);
        keyBoxX = x + 96;
        keyBoxY = y;
        y += 19;
        slider1Y = y + 12;
        g.drawString(this.font, Messages.get("log.time") + "  " + String.format(Locale.ROOT, "%.1f s", ClientUiSettings.seconds()), x, y, MUTED, false);
        drawSlider(g, x, slider1Y, (ClientUiSettings.seconds() - 1.5f) / 8.5f);
        y += 23;
        slider2Y = y + 12;
        g.drawString(this.font, Messages.get("log.size") + "  " + Math.round(ClientUiSettings.scale() * 100) + "%", x, y, MUTED, false);
        drawSlider(g, x, slider2Y, (ClientUiSettings.scale() - 0.7f) / 0.8f);
        y += 23;
        g.drawString(this.font, Messages.get("log.place"), x, y, MUTED, false);
        y += 11;
        place(g, effMx, effMy, x, y, ClientUiSettings.Place.CHAT, Messages.get("log.place.chat"));
        place(g, effMx, effMy, x + 116, y, ClientUiSettings.Place.TOP_LEFT, Messages.get("log.place.tl"));
        place(g, effMx, effMy, x, y + 18, ClientUiSettings.Place.TOP_RIGHT, Messages.get("log.place.tr"));
        place(g, effMx, effMy, x + 116, y + 18, ClientUiSettings.Place.BOTTOM_RIGHT, Messages.get("log.place.br"));

        // 4) Редактор кода
        y += 42;
        g.fill(x, y, x + innerW, y + 1, EDGE);
        y += 7;
        g.drawString(this.font, Messages.get("studio.set.editor"), x, y, GOLD, false);
        y += 15;

        setAcX = x;
        setAcY = y;
        drawSettingsCheck(g, effMx, effMy, x, y, innerW, "set:ac", Messages.get("studio.set.autocomplete"), ClientUiSettings.autocomplete());
        y += 16;
        setAutoX = x;
        setAutoY = y;
        drawSettingsCheck(g, effMx, effMy, x, y, innerW, "set:auto", Messages.get("studio.set.autoclose"), ClientUiSettings.autoClose());
        y += 16;
        setAutoReloadX = x;
        setAutoReloadY = y;
        drawSettingsCheck(g, effMx, effMy, x, y, innerW, "set:autoreload", Messages.get("studio.set.auto_reload"), ClientUiSettings.autoReloadOnSave());
        y += 16;
        setYellowLintX = x;
        setYellowLintY = y;
        drawSettingsCheck(g, effMx, effMy, x, y, innerW, "set:yellowlint", Messages.get("studio.set.yellow_linter"), ClientUiSettings.yellowLinter());
        y += 17;
        g.drawString(this.font, Messages.get("studio.sidebar.side"), x, y + 3, MUTED, false);
        setSbY = y;
        setSbLeftX = x + 104;
        setSbRightX = x + 166;
        drawSideBtn(g, effMx, effMy, setSbLeftX, setSbY, 58, Messages.get("studio.sidebar.left"), !ClientUiSettings.sidebarRight());
        drawSideBtn(g, effMx, effMy, setSbRightX, setSbY, 58, Messages.get("studio.sidebar.right"), ClientUiSettings.sidebarRight());
        y += 18;
        g.drawString(this.font, Messages.get("studio.set.language"), x, y + 3, MUTED, false);
        setLangY = y;
        setLangRuX = x + 104;
        setLangEnX = x + 166;
        boolean isRu = "ru".equals(ClientUiSettings.language());
        drawSideBtn(g, effMx, effMy, setLangRuX, setLangY, 58, "РУС", isRu);
        drawSideBtn(g, effMx, effMy, setLangEnX, setLangY, 58, "ENG", !isRu);
        y += 19;
        setProfX = x;
        setProfY = y;
        drawSettingsCheck(g, effMx, effMy, x, y, innerW, "set:prof", Messages.get("studio.set.profiler"), ClientUiSettings.showProfiler());
        y += 19;

        // Палитра цвета редактора для совместной работы
        g.drawString(this.font, Messages.get("studio.set.editor_color"), x, y, MUTED, false);
        y += 12;
        setColorX = x;
        setColorY = y;
        int curEdCol = ClientUiSettings.editorColor();
        int[] pal = ClientUiSettings.EDITOR_COLORS;
        for (int i = 0; i < pal.length; i++) {
            int sx = x + i * 18;
            int sc = pal[i];
            boolean on = curEdCol == sc;
            boolean hot = hover(effMx, effMy, sx, y, 15, 14);
            g.fill(sx, y, sx + 15, y + 14, sc == 0 ? 0xFF1F2937 : sc);
            if (sc == 0) {
                g.drawString(this.font, "A", sx + 5, y + 3, on ? GOLD : TEXT, false);
            }
            border(g, sx, y, 15, 14, on ? GOLD : (hot ? 0xFFFFFFFF : EDGE));
            if (on && sc != 0) {
                g.fill(sx + 5, y + 5, sx + 10, y + 9, 0xFF0A0E15);
            }
        }
        y += 22;

        g.disableScissor();
        int leftContentH = (y + settingsLeftScroll) - (y0 + 5) + 8;
        settingsLeftMaxScroll = Math.max(0, leftContentH - availH);
        settingsLeftScroll = Math.max(0, Math.min(settingsLeftScroll, settingsLeftMaxScroll));
        settingsLeftSb.draw(g, colX + colW - 6, y0 + 2, 4, availH - 6, settingsLeftScroll, settingsLeftMaxScroll, availH, mx, my);

        // --- Правая колонка: Горячие клавиши + Статус библиотек ---
        int rx = midX + 6;
        int rw = Math.max(160, px + pw - rx - 10);
        int libsH = 90;
        int rh = Math.max(96, availH - libsH - 8);
        NanoVgEngine.nvgFillRoundedGradient(g, rx, y0 - 2, rw, rh + 2, 6f, StudioTheme.panelTop(), StudioTheme.panelBot(), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, rx, y0 - 2, rw, rh + 2, 6f, 1.0f, EDGE_HOT, EDGE);
        g.drawString(this.font, Messages.get("studio.set.hotkeys"), rx + 10, y0 + 5, GOLD, false);

        String resetLbl = Messages.get("studio.set.reset_keys");
        hkResetW = this.font.width(resetLbl) + 12;
        hkResetX = rx + rw - hkResetW - 8;
        hkResetY = y0 + 2;
        paintMiniBtn(g, mx, my, hkResetX, hkResetY, hkResetW, 14, resetLbl, "set:reset");
        g.fill(rx + 1, y0 + 19, rx + rw - 1, y0 + 20, EDGE);

        int listTop = y0 + 23;
        int listH = Math.max(30, rh - 26);
        Map<String, ClientUiSettings.KeyBind> binds = ClientUiSettings.keyBinds();
        int totalH = binds.size() * 18 + 4;
        hotkeyMaxScroll = Math.max(0, totalH - listH);
        hotkeyScroll = Math.max(0, Math.min(hotkeyScroll, hotkeyMaxScroll));

        g.enableScissor(rx + 1, listTop, rx + rw - 1, y0 + rh - 1);
        int hy = listTop + 2 - hotkeyScroll;
        int keyW = Math.min(106, Math.max(76, rw / 3));
        for (var entry : binds.entrySet()) {
            String id = entry.getKey();
            ClientUiSettings.KeyBind bind = entry.getValue();
            if (hy + 17 >= listTop && hy <= y0 + rh) {
                boolean active = id.equals(listeningBind);
                int bx = rx + rw - keyW - 8;
                boolean hot = hover(mx, my, bx, hy, keyW, 15);
                g.drawString(this.font, trim(Messages.get("studio.hk." + id), bx - rx - 14), rx + 10, hy + 4, TEXT, false);
                g.fill(bx, hy, bx + keyW, hy + 15, active || hot ? ROW_HOT : ROW);
                border(g, bx, hy, keyW, 15, active ? GOLD : (hot ? ACCENT : EDGE));
                String lbl = active ? Messages.get("studio.set.press_key") : bind.label();
                g.drawString(this.font, trim(lbl, keyW - 8), bx + 5, hy + 4, active ? GOLD : (hot ? TEXT : MUTED), false);
                hotkeyHits.add(new HotkeyHit(bx, hy, keyW, 15, id));
            }
            hy += 18;
        }
        g.disableScissor();
        hotkeysSb.draw(g, rx + rw - 6, listTop, 4, listH, hotkeyScroll, hotkeyMaxScroll, listH, mx, my);

        // Панель статуса библиотек (PlayerAnimator, Bendy-lib, LuckPerms)
        int ly = y0 + rh + 6;
        NanoVgEngine.nvgFillRoundedGradient(g, rx, ly, rw, libsH, 6f, StudioTheme.panelTop(), StudioTheme.panelBot(), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, rx, ly, rw, libsH, 6f, 1.0f, EDGE_HOT, EDGE);
        g.drawString(this.font, Messages.get("studio.set.libs"), rx + 10, ly + 5, GOLD, false);
        g.fill(rx + 1, ly + 17, rx + rw - 1, ly + 18, EDGE);
        drawLibStatusRow(g, rx, ly + 22, rw, "PlayerAnimator", modStatusText("playeranimator"),
                net.minecraftforge.fml.ModList.get().isLoaded("playeranimator"));
        drawLibStatusRow(g, rx, ly + 38, rw, "Bendy-lib", modStatusText("bendylib"),
                net.minecraftforge.fml.ModList.get().isLoaded("bendylib"));
        boolean geckoMod = com.scriptcraft.client.geo.GeckoLibBridge.isLoaded();
        String geckoTxt = geckoMod ? modStatusText("geckolib") : "Built-in 3D Engine (Active)";
        drawLibStatusRow(g, rx, ly + 54, rw, "GeckoLib 3D", geckoTxt, true);
        String lpCode = StudioSession.serverLuckPerms;
        boolean lpOk = lpCode != null && !lpCode.equals("NONE");
        String lpKey = switch (lpCode == null ? "NONE" : lpCode) {
            case "MOD" -> "lp.mod";
            case "PLUGIN" -> "lp.plugin";
            case "BOTH" -> "lp.both";
            case "API" -> "lp.api";
            default -> "lp.none";
        };
        drawLibStatusRow(g, rx, ly + 70, rw, "LuckPerms", Messages.get(lpKey).replaceFirst("^LuckPerms:\\s*", ""), lpOk);
    }

    private static String modStatusText(String modId) {
        var mod = net.minecraftforge.fml.ModList.get().getModContainerById(modId);
        if (mod.isPresent()) {
            return Messages.get("studio.lib.loaded") + " (v" + mod.get().getModInfo().getVersion() + ")";
        }
        return Messages.get("studio.lib.missing");
    }

    private void drawLibStatusRow(GuiGraphics g, int rx, int y, int rw, String name, String status, boolean ok) {
        g.fill(rx + 10, y + 3, rx + 15, y + 8, ok ? GREEN : 0xFFEF4444);
        g.drawString(this.font, name, rx + 20, y + 1, TEXT, false);
        int sw = this.font.width(status);
        int sx = Math.max(rx + 120, rx + rw - sw - 10);
        g.drawString(this.font, trim(status, rx + rw - sx - 8), sx, y + 1, ok ? GREEN : MUTED, false);
    }

    private void drawSettingsCheck(GuiGraphics g, int mx, int my, int x, int y, int w, String key, String label, boolean on) {
        boolean hot = hover(mx, my, x, y, w, 14);
        float t = animHover(key, hot);
        // Современный NanoVG тумблер-переключатель (pill switch)
        int swW = 22, swH = 11;
        int swY = y + 2;
        int trackCol = on ? lerpColor(0xFF1D4E3B, 0xFF25684D, t) : lerpColor(0xFF131B2A, 0xFF1D283E, t);
        NanoVgEngine.nvgFillRoundedSolid(g, x, swY, swW, swH, swH * 0.5f, trackCol);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, swY, swW, swH, swH * 0.5f, 1.0f,
                on ? GREEN : lerpColor(EDGE, ACCENT, t), on ? GREEN : EDGE);
        float knobX = on ? (x + swW - swH + 1.5f) : (x + 1.5f);
        NanoVgEngine.nvgFillRoundedSolid(g, knobX, swY + 1.5f, swH - 3f, swH - 3f, (swH - 3f) * 0.5f,
                on ? 0xFFE8FFF4 : lerpColor(MUTED, TEXT, t));
        g.drawString(this.font, trim(label, Math.max(20, w - 28)), x + 27, y + 3, on ? TEXT : lerpColor(MUTED, TEXT, t), false);
    }

    private void drawSideBtn(GuiGraphics g, int mx, int my, int x, int y, int w, String label, boolean on) {
        boolean hot = hover(mx, my, x, y, w, 15);
        float h = animHover("side:" + label + ":" + x, hot);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, 15, 4f,
                on ? StudioTheme.rowSel() : lerpColor(StudioTheme.btnTop(), StudioTheme.btnHotTop(), h),
                on ? StudioTheme.panelBot() : lerpColor(StudioTheme.btnBot(), StudioTheme.btnHotBot(), h), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, 15, 4f, 1.0f, on ? GOLD : lerpColor(EDGE, ACCENT, h), EDGE);
        g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, y + 4, on ? GOLD : TEXT, false);
    }

    private int keyBoxX, keyBoxY, slider1Y, slider2Y, sliderX;

    private void drawColorChannelSlider(GuiGraphics g, int labelX, int y, int barX, int barW, String tag, int val, int col) {
        g.drawString(this.font, tag, labelX, y, col, false);
        float t = Math.max(0f, Math.min(1f, val / 255f));
        NanoVgEngine.nvgFillRoundedSolid(g, barX, y + 2, barW, 4, 2f, 0xFF1A2230);
        int fw = Math.max(3, Math.round(t * barW));
        NanoVgEngine.nvgFillRoundedSolid(g, barX, y + 2, fw, 4, 2f, col);
        int knob = barX + Math.round(t * Math.max(1, barW - 7));
        NanoVgEngine.nvgFillRoundedSolid(g, knob, y, 7, 8, 3.5f, 0xFFF1F5F9);
        g.drawString(this.font, Integer.toString(val), barX + barW + 4, y, MUTED, false);
    }

    private void drawSlider(GuiGraphics g, int x, int y, float t) {
        float c = Math.max(0f, Math.min(1f, t));
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, 180, 4, 2f, 0xFF1E293B);
        int fw = Math.max(4, Math.round(c * 180));
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, fw, 4, 2f, ACCENT, GOLD, true);
        int knob = x + Math.round(c * 170);
        NanoVgEngine.nvgDropShadow(g, knob, y - 3, 10, 10, 5f, 3f, 1f, 0x66000000);
        NanoVgEngine.nvgFillRoundedSolid(g, knob, y - 3, 10, 10, 5f, GOLD);
    }

    private void place(GuiGraphics g, int mx, int my, int x, int y, ClientUiSettings.Place place, String label) {
        boolean on = ClientUiSettings.place() == place;
        boolean hot = hover(mx, my, x, y, 110, 16);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, 110, 16, 4f,
                on ? StudioTheme.rowSel() : (hot ? StudioTheme.btnHotTop() : StudioTheme.btnTop()),
                on ? StudioTheme.panelBot() : (hot ? StudioTheme.btnHotBot() : StudioTheme.btnBot()), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, 110, 16, 4f, 1.0f, on ? GOLD : (hot ? ACCENT : EDGE), EDGE);
        g.drawString(this.font, label, x + 5, y + 4, on ? GOLD : TEXT, false);
    }

    private void renderMenu(GuiGraphics g, int mx, int my) {
        List<String> items = menuItems();
        int x = menuX();
        int y = py + TITLE + MENU_H;
        int w = 158;
        int fullH = items.size() * 15 + 6;
        float t = easeOutCubic((System.currentTimeMillis() - menuOpenedAt) / 120f);
        int h = Math.max(8, Math.round(fullH * t));
        NanoVgEngine.nvgDropShadow(g, x, y, w, h, 5.5f, 7f, 2.5f, 0x77000000);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 5.5f, StudioTheme.panelTop(), StudioTheme.panelBot(), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 5.5f, 1.0f, EDGE_HOT, EDGE);
        g.enableScissor(x, y, x + w, y + h);
        String resLbl = Messages.get("studio.m.reload_resources");
        for (int i = 0; i < items.size(); i++) {
            int iy = y + 3 + i * 15;
            boolean hot = hover(mx, my, x + 1, iy, w - 2, 15);
            float ht = animHover("drop:" + menu + ":" + i, hot);
            boolean resItemBlink = "reload".equals(menu) && resLbl.equals(items.get(i)) && StudioSession.resourcesDirty;
            if (resItemBlink) {
                float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 220.0);
                NanoVgEngine.nvgFillRoundedSolid(g, x + 3, iy, w - 6, 15, 3.5f, withAlpha(GREEN, 0.22f + 0.28f * pulse));
                NanoVgEngine.nvgFillRoundedSolid(g, x + 3, iy + 2, 2.2f, 11, 1.1f, withAlpha(0xFF7EE787, 0.55f + 0.45f * pulse));
                g.drawString(this.font, items.get(i), x + 9, iy + 4, lerpColor(0xFF56D364, 0xFFC2FFD0, Math.max(ht, pulse)), false);
                continue;
            }
            if (ht > 0.02f) {
                NanoVgEngine.nvgFillRoundedSolid(g, x + 3, iy, w - 6, 15, 3.5f, withAlpha(ROW_HOT, ht));
                NanoVgEngine.nvgFillRoundedSolid(g, x + 3, iy + 2, 2.2f, 11, 1.1f, withAlpha(GOLD, ht));
            }
            g.drawString(this.font, items.get(i), x + 9, iy + 4, lerpColor(TEXT, 0xFFFFFFFF, ht), false);
        }
        g.disableScissor();
    }

    private void renderCatalog(GuiGraphics g, int mx, int my) {
        int x = Math.min(plusX, px + pw - 190);
        int y = py + TITLE;
        int w = 186;
        int rows = Math.max(1, Math.min(12, StudioSession.catalog.size()));
        int fullH = rows * 15 + 6;
        float t = easeOutCubic((System.currentTimeMillis() - catalogOpenedAt) / 130f);
        int h = Math.max(8, Math.round(fullH * t));
        g.fill(x + 2, y + 2, x + w + 2, y + h + 2, 0x44000000);
        g.fill(x, y, x + w, y + h, 0xF7121824);
        border(g, x, y, w, h, EDGE_HOT);
        g.enableScissor(x, y, x + w, y + h);
        if (StudioSession.catalog.isEmpty()) {
            g.drawString(this.font, Messages.get("studio.empty"), x + 8, y + 5, MUTED, false);
            g.disableScissor();
            return;
        }
        for (int i = 0; i < rows; i++) {
            String name = StudioSession.catalog.get(i);
            int iy = y + 3 + i * 15;
            boolean hot = hover(mx, my, x + 1, iy, w - 2, 15);
            float ht = animHover("cat:" + i, hot);
            if (ht > 0.02f) {
                g.fill(x + 2, iy, x + w - 2, iy + 15, withAlpha(ROW_HOT, ht));
                g.fill(x + 2, iy + 2, x + 4, iy + 13, withAlpha(ACCENT, ht));
            }
            g.drawString(this.font, trim(name, w - 16), x + 8, iy + 4, lerpColor(TEXT, 0xFFFFFFFF, ht), false);
        }
        g.disableScissor();
    }

    private void renderNameBox(GuiGraphics g) {
        String hint = "mkdir".equals(namingMode) ? Messages.get("studio.exp.folder_name")
                : ("rename".equals(namingMode) ? Messages.get("studio.exp.rename")
                : ("res_prio".equals(namingMode)
                ? ("ru".equals(Messages.language()) ? "Приоритет загрузки (0–1000, 0 = сброс):" : "Download priority (0–1000, 0 = clear):")
                : Messages.get("studio.new_name")));
        int w = 224;
        int h = 52;
        int x = px + (pw - w) / 2;
        int y = py + (ph - h) / 2;
        g.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x88000000);
        g.fill(x, y, x + w, y + h, 0xFF121824);
        g.fill(x + 1, y + 1, x + w - 1, y + 17, BAR);
        border(g, x, y, w, h, GOLD);
        g.drawString(this.font, trim(hint, w - 16), x + 8, y + 5, GOLD, false);
        nameField.render(g, this.font, x + 8, y + 25, w - 16, 16, true, hint, 0xFF0B1018, GOLD, TEXT, MUTED);
    }

    private void layoutToolPanel() {
        int minW = 210, minH = 176;
        int maxW = Math.max(minW, pw - 20);
        int maxH = Math.max(minH, ph - 50);
        StudioSession.toolPanelW = Math.max(minW, Math.min(maxW, StudioSession.toolPanelW));
        StudioSession.toolPanelH = Math.max(minH, Math.min(maxH, StudioSession.toolPanelH));
        if (!StudioSession.toolPanelPlaced) {
            StudioSession.toolPanelX = px + pw - StudioSession.toolPanelW - 18;
            StudioSession.toolPanelY = editorY + 8;
            StudioSession.toolPanelPlaced = true;
        }
        StudioSession.toolPanelX = Math.max(px + 4, Math.min(StudioSession.toolPanelX, px + pw - StudioSession.toolPanelW - 4));
        StudioSession.toolPanelY = Math.max(py + TITLE, Math.min(StudioSession.toolPanelY, py + ph - StudioSession.toolPanelH - 4));
    }

    private boolean inToolPanel(int mx, int my) {
        return StudioSession.toolPanelOpen && script() != null && !settings
                && hover(mx, my, StudioSession.toolPanelX, StudioSession.toolPanelY, StudioSession.toolPanelW, StudioSession.toolPanelH);
    }

    private Drag panelEdgeAt(int mx, int my) {
        if (!StudioSession.toolPanelOpen || script() == null || settings) {
            return Drag.NONE;
        }
        int x = StudioSession.toolPanelX;
        int y = StudioSession.toolPanelY;
        int w = StudioSession.toolPanelW;
        int h = StudioSession.toolPanelH;
        // Уголок ресайза справа-снизу 10×10
        if (mx >= x + w - 10 && mx <= x + w + 3 && my >= y + h - 10 && my <= y + h + 3) {
            return Drag.PANEL_SE;
        }
        boolean left = Math.abs(mx - x) <= 4 && my >= y && my <= y + h;
        boolean right = Math.abs(mx - (x + w)) <= 4 && my >= y && my <= y + h;
        boolean top = Math.abs(my - y) <= 4 && mx >= x && mx <= x + w;
        boolean bottom = Math.abs(my - (y + h)) <= 4 && mx >= x && mx <= x + w;
        if (top && left) return Drag.PANEL_NW;
        if (top && right) return Drag.PANEL_NE;
        if (bottom && left) return Drag.PANEL_SW;
        if (bottom && right) return Drag.PANEL_SE;
        if (left) return Drag.PANEL_W;
        if (right) return Drag.PANEL_E;
        if (top) return Drag.PANEL_N;
        if (bottom) return Drag.PANEL_S;
        return Drag.NONE;
    }

    private void openToolPanel(int focus) {
        StudioSession.toolPanelOpen = true;
        panelFocus = focus;
        panelOpenedAt = System.currentTimeMillis();
        ctxOpen = false;
    }

    private void renderToolPanel(GuiGraphics g, int mx, int my) {
        layoutToolPanel();
        panelChecks.clear();
        int x = StudioSession.toolPanelX;
        int y = StudioSession.toolPanelY;
        int w = StudioSession.toolPanelW;
        int h = StudioSession.toolPanelH;
        float t = easeOutCubic((System.currentTimeMillis() - panelOpenedAt) / 140f);
        int dy = Math.round((1f - t) * 6f);
        y += dy;

        NanoVgEngine.nvgDropShadow(g, x, y, w, h, 6.5f, 8f, 3f, withAlpha(0x88000000, t));
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 6.5f, 0xFA141C2B, 0xFA0E1420, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 6.5f, 1.0f, EDGE_HOT, EDGE);
        NanoVgEngine.nvgFillRoundedGradient(g, x + 6, y + 1, Math.max(8, w - 12), 1.6f, 0.8f, withAlpha(GOLD, 0.85f), withAlpha(ACCENT, 0.75f), true);

        // Заголовок панели (перетаскиваемый) + переключатель области поиска [Файл / Все вкладки]
        int hdrH = 19;
        NanoVgEngine.nvgFillRoundedSolid(g, x + 1, y + 2, w - 2, hdrH - 2, 5f, BAR);
        g.fill(x + 1, y + hdrH, x + w - 1, y + hdrH + 1, EDGE);
        g.drawString(this.font, Messages.get("studio.panel.title"), x + 8, y + 6, GOLD, false);
        pCloseX = x + w - 16;
        pCloseY = y + 3;
        boolean closeHot = hover(mx, my, pCloseX, pCloseY, 13, 13);
        if (closeHot) {
            NanoVgEngine.nvgFillRoundedSolid(g, pCloseX, pCloseY, 13, 13, 3f, withAlpha(RED, 0.35f));
        }
        g.drawString(this.font, "×", pCloseX + 4, pCloseY + 2, closeHot ? RED : MUTED, false);

        // Кнопка переключения области поиска: только текущий файл vs все открытые вкладки
        boolean isRu = "ru".equals(ClientUiSettings.language());
        String scopeLbl = StudioSession.optFindAllTabs
                ? (isRu ? "Все вкладки" : "All tabs")
                : (isRu ? "Файл" : "File");
        pScopeW = this.font.width(scopeLbl) + 10;
        pScopeX = pCloseX - pScopeW - 4;
        pScopeY = y + 3;
        boolean scHot = hover(mx, my, pScopeX, pScopeY, pScopeW, 13);
        NanoVgEngine.nvgFillRoundedSolid(g, pScopeX, pScopeY, pScopeW, 13, 3.5f,
                StudioSession.optFindAllTabs ? (scHot ? 0xFF28436A : 0xFF1F3554) : (scHot ? ROW_HOT : 0xFF121926));
        NanoVgEngine.nvgStrokeRoundedRect(g, pScopeX, pScopeY, pScopeW, 13, 3.5f, 0.9f,
                StudioSession.optFindAllTabs ? GOLD : (scHot ? ACCENT : EDGE), EDGE);
        g.drawString(this.font, scopeLbl, pScopeX + 5, pScopeY + 2, StudioSession.optFindAllTabs ? GOLD : MUTED, false);

        g.enableScissor(x + 1, y + hdrH + 1, x + w - 1, y + h - 1);
        int innerX = x + 8;
        int innerW = w - 16;
        int cy = y + hdrH + 7;

        // Поле "Найти" + счётчик совпадений (в текущем файле или по всем вкладкам!) + кнопки ↑ ↓
        ScriptDocument doc = script();
        String findVal = findField.value();
        int totalMatches = 0;
        int matchingTabs = 0;
        if (!findVal.isEmpty()) {
            if (StudioSession.optFindAllTabs) {
                for (ScriptDocument d : StudioSession.docs.values()) {
                    if (d != null && d.loaded && !d.isImage && !d.isAudio) {
                        int c = d.findAllMatches(findVal, StudioSession.optMatchCase, StudioSession.optWholeWord).size();
                        if (c > 0) {
                            totalMatches += c;
                            matchingTabs++;
                        }
                    }
                }
            } else if (doc != null) {
                totalMatches = doc.findAllMatches(findVal, StudioSession.optMatchCase, StudioSession.optWholeWord).size();
            }
        }
        String countText = findVal.isEmpty() ? ""
                : (StudioSession.optFindAllTabs
                ? (totalMatches == 0 ? "0" : totalMatches + "/" + matchingTabs + (isRu ? "в" : "t"))
                : Integer.toString(totalMatches));
        int navW = 36;
        pFindX = innerX;
        pFindY = cy;
        pFindW = Math.max(60, innerW - navW - 4);
        int cntW = countText.isEmpty() ? 0 : this.font.width(countText) + 6;
        findField.render(g, this.font, pFindX, pFindY, Math.max(30, pFindW - cntW), 15,
                panelFocus == 1, Messages.get("studio.find"), 0xFF0D121B, panelFocus == 1 ? ACCENT : EDGE, TEXT, MUTED);
        if (!countText.isEmpty()) {
            g.fill(pFindX + pFindW - cntW, pFindY, pFindX + pFindW, pFindY + 15, 0xFF0D121B);
            border(g, pFindX + pFindW - cntW, pFindY, cntW, 15, panelFocus == 1 ? ACCENT : EDGE);
            g.drawString(this.font, countText, pFindX + pFindW - cntW + 3, pFindY + 4, totalMatches == 0 ? RED : GOLD, false);
        }
        pPrevX = pFindX + pFindW + 4;
        pNextX = pPrevX + 18;
        pNavY = pFindY;
        paintMiniBtn(g, mx, my, pPrevX, pNavY, 16, 15, "↑", "p:prev");
        paintMiniBtn(g, mx, my, pNextX, pNavY, 16, 15, "↓", "p:next");
        cy += 19;

        // Поле "Заменить"
        pRepX = innerX;
        pRepY = cy;
        pRepW = innerW;
        replaceField.render(g, this.font, pRepX, pRepY, pRepW, 15,
                panelFocus == 2, Messages.get("studio.replace"), 0xFF0D121B, panelFocus == 2 ? ACCENT : EDGE, TEXT, MUTED);
        cy += 19;

        // Кнопки "Заменить" и "Все"
        pActY = cy;
        String repLabel = Messages.get("studio.replace");
        String allLabel = Messages.get("studio.replace_all");
        pRepBtnX = innerX;
        pRepBtnW = Math.max(60, (innerW - 6) / 2);
        pAllBtnX = pRepBtnX + pRepBtnW + 6;
        pAllBtnW = innerW - pRepBtnW - 6;
        paintMiniBtn(g, mx, my, pRepBtnX, pActY, pRepBtnW, 15, repLabel, "p:rep");
        paintMiniBtn(g, mx, my, pAllBtnX, pActY, pAllBtnW, 15, allLabel, "p:all");
        cy += 21;

        // Разделитель и галочки поиска + синтаксиса/редактора
        g.fill(innerX, cy, innerX + innerW, cy + 1, EDGE);
        cy += 6;

        boolean twoCols = innerW >= 220;
        int colW = twoCols ? (innerW - 6) / 2 : innerW;
        Object[][] opts = {
                {"case", Messages.get("studio.opt.case"), StudioSession.optMatchCase},
                {"word", Messages.get("studio.opt.word"), StudioSession.optWholeWord},
                {"syntax", Messages.get("studio.opt.syntax"), StudioSession.optSyntax},
                {"colors", Messages.get("studio.opt.colors"), StudioSession.optQuoteColors},
                {"indent", Messages.get("studio.opt.indent"), StudioSession.optAutoIndent},
                {"lines", Messages.get("studio.opt.lines"), StudioSession.optLineNumbers},
                {"curline", Messages.get("studio.opt.curline"), StudioSession.optActiveLine},
                {"preview", Messages.get("studio.opt.preview"), StudioSession.optTexturePreview}
        };
        for (int i = 0; i < opts.length; i++) {
            int cx = twoCols && (i % 2 == 1) ? innerX + colW + 6 : innerX;
            int rowY = twoCols ? cy + (i / 2) * 16 : cy + i * 15;
            String id = (String) opts[i][0];
            String label = (String) opts[i][1];
            boolean on = (Boolean) opts[i][2];
            drawCheck(g, mx, my, cx, rowY, colW, id, label, on);
        }
        g.disableScissor();

        // Индикатор уголка изменения размера (правый нижний угол)
        g.fill(x + w - 7, y + h - 3, x + w - 3, y + h - 2, MUTED);
        g.fill(x + w - 3, y + h - 7, x + w - 2, y + h - 3, MUTED);
        g.fill(x + w - 5, y + h - 5, x + w - 3, y + h - 4, GOLD);
    }

    private void paintMiniBtn(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String label, String key) {
        boolean hot = hover(mx, my, x, y, w, h);
        float t = animHover(key, hot);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 3.8f,
                lerpColor(0xFF172033, 0xFF23324D, t), lerpColor(0xFF111826, 0xFF19253B, t), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 3.8f, 1.0f, lerpColor(EDGE, GOLD, t * 0.85f), EDGE);
        String shown = trim(label, w - 4);
        g.drawString(this.font, shown, x + (w - this.font.width(shown)) / 2, y + 4, lerpColor(TEXT, GOLD, t), false);
    }

    private void drawCheck(GuiGraphics g, int mx, int my, int x, int y, int w, String id, String label, boolean on) {
        boolean hot = hover(mx, my, x, y, w, 13);
        float t = animHover("chk:" + id, hot);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y + 1, 11, 11, 3.0f, on ? 0xFF1E3E30 : lerpColor(0xFF0E1420, ROW, t));
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y + 1, 11, 11, 3.0f, 1.0f, on ? GREEN : lerpColor(EDGE, ACCENT, t), EDGE);
        if (on) {
            g.fill(x + 2, y + 6, x + 4, y + 8, GREEN);
            g.fill(x + 4, y + 7, x + 6, y + 9, GREEN);
            g.fill(x + 5, y + 5, x + 7, y + 7, GREEN);
            g.fill(x + 7, y + 3, x + 9, y + 5, GREEN);
        }
        g.drawString(this.font, trim(label, Math.max(16, w - 16)), x + 15, y + 3, on ? TEXT : lerpColor(MUTED, TEXT, t), false);
        panelChecks.add(new PanelCheck(x, y, w, 13, id));
    }

    private void togglePanelCheck(String id) {
        switch (id) {
            case "case" -> StudioSession.optMatchCase = !StudioSession.optMatchCase;
            case "word" -> StudioSession.optWholeWord = !StudioSession.optWholeWord;
            case "syntax" -> StudioSession.optSyntax = !StudioSession.optSyntax;
            case "colors" -> StudioSession.optQuoteColors = !StudioSession.optQuoteColors;
            case "indent" -> StudioSession.optAutoIndent = !StudioSession.optAutoIndent;
            case "lines" -> StudioSession.optLineNumbers = !StudioSession.optLineNumbers;
            case "curline" -> StudioSession.optActiveLine = !StudioSession.optActiveLine;
            case "preview" -> StudioSession.optTexturePreview = !StudioSession.optTexturePreview;
            default -> {
            }
        }
    }

    private List<StudioContextMenu.Entry> ctxEntries() {
        ScriptDocument doc = script();
        boolean rangeLocked = false;
        String lockLabel = Messages.get("studio.lock.lock_range");
        if (doc != null) {
            int[] span = StudioSession.computeSmartRangeToToggle(doc);
            if (StudioSession.findOverlappingRangeLock(doc, span[0], span[1]) != null) {
                lockLabel = Messages.get("studio.lock.unlock_range");
                rangeLocked = true;
            }
        }
        return StudioContextMenu.normalize(List.of(
                StudioContextMenu.Entry.item("cut", Messages.get("studio.m.cut"), "Ctrl+X",
                        StudioContextMenu.Icon.CUT, StudioContextMenu.Tone.NORMAL),
                StudioContextMenu.Entry.item("copy", Messages.get("studio.m.copy"), "Ctrl+C",
                        StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.NORMAL),
                StudioContextMenu.Entry.item("paste", Messages.get("studio.m.paste"), "Ctrl+V",
                        StudioContextMenu.Icon.PASTE, StudioContextMenu.Tone.NORMAL),
                StudioContextMenu.Entry.sep(),
                StudioContextMenu.Entry.item("select_all", Messages.get("studio.m.all"), "Ctrl+A",
                        StudioContextMenu.Icon.SELECT_ALL, StudioContextMenu.Tone.NORMAL),
                StudioContextMenu.Entry.item("find", Messages.get("studio.find_replace"), "Ctrl+F",
                        StudioContextMenu.Icon.SEARCH, StudioContextMenu.Tone.ACCENT),
                StudioContextMenu.Entry.sep(),
                StudioContextMenu.Entry.item("lock_range", lockLabel, "",
                        rangeLocked ? StudioContextMenu.Icon.UNLOCK : StudioContextMenu.Icon.LOCK,
                        rangeLocked ? StudioContextMenu.Tone.GOLD : StudioContextMenu.Tone.ACCENT),
                StudioContextMenu.Entry.item("tools", Messages.get("studio.m.tools"), "",
                        StudioContextMenu.Icon.TOOLS, StudioContextMenu.Tone.NORMAL)
        ));
    }

    private void renderCtxMenu(GuiGraphics g, int mx, int my) {
        List<StudioContextMenu.Entry> items = ctxEntries();
        StudioContextMenu.Layout lay = StudioContextMenu.computeLayout(
                this.font, items, ctxX, ctxY, px, py + TITLE, px + pw, py + ph);
        StudioContextMenu.render(g, this.font, "code_ctx", items, lay, ctxOpenedAt, mx, my);
    }

    private void runCtxAction(String id) {
        ScriptDocument doc = script();
        switch (id) {
            case "cut" -> runTool("cut");
            case "copy" -> runTool("copy");
            case "paste" -> runTool("paste");
            case "select_all" -> {
                if (doc != null) doc.selectAll();
            }
            case "lock_range" -> toggleRangeLockInEditor(doc);
            case "find" -> openToolPanel(1);
            case "tools" -> {
                StudioSession.toolPanelOpen = !StudioSession.toolPanelOpen;
                if (StudioSession.toolPanelOpen) {
                    panelOpenedAt = System.currentTimeMillis();
                }
            }
            default -> {
            }
        }
    }

    private void drawTip(GuiGraphics g) {
        if (tip == null) {
            return;
        }
        int w = this.font.width(tip) + 10;
        int tx = Math.max(4, Math.min(tipX, this.width - w - 4));
        int ty = Math.max(16, Math.min(tipY, this.height - 6));
        NanoVgEngine.nvgDropShadow(g, tx, ty - 14, w, 14, 4f, 4f, 1.5f, 0x66000000);
        NanoVgEngine.nvgFillRoundedGradient(g, tx, ty - 14, w, 14, 4f, 0xFA172235, 0xFA101724, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty - 14, w, 14, 4f, 0.9f, EDGE_HOT, EDGE);
        g.drawString(this.font, tip, tx + 5, ty - 11, TEXT, false);
    }

    @Override
    public boolean mouseClicked(double rawMouseX, double rawMouseY, int button) {
        float sc = studioUiScale();
        double mouseX = rawMouseX / sc;
        double mouseY = rawMouseY / sc;
        layout();
        int mx = (int) mouseX;
        int my = (int) mouseY;
        if (ask != null) {
            if (hover(mx, my, askYesX, askY, 48, 16)) {
                confirmAsk();
            } else if (hover(mx, my, askNoX, askY, 48, 16)) {
                ask = null;
            }
            return true;
        }
        if (button == 0 && lintBadgeW > 0 && !StudioSession.guiEditorMode && hover(mx, my, lintBadgeX, lintBadgeY, lintBadgeW, lintBadgeH)) {
            jumpNextDiagnostic(script());
            return true;
        }
        if (lockModalPath != null) {
            if (!hover(mx, my, lockModalX, lockModalY, lockModalW, lockModalH)) {
                lockModalPath = null;
                return true;
            }
            int[] masks = {
                    StudioExplorerPacket.PERM_VIEW,
                    StudioExplorerPacket.PERM_COPY,
                    StudioExplorerPacket.PERM_EXPLORER,
                    StudioExplorerPacket.PERM_EDIT
            };
            int toggleW = 34;
            int toggleX = lockModalX + lockModalW - 14 - toggleW;
            for (int i = 0; i < masks.length; i++) {
                int ty = lockToggleY[i];
                if (hover(mx, my, lockModalX + 8, ty, lockModalW - 16, 26)) {
                    lockModalPerms ^= masks[i];
                    return true;
                }
                if (hover(mx, my, toggleX, ty + 6, toggleW, 14)) {
                    lockModalPerms ^= masks[i];
                    return true;
                }
            }
            if (hover(mx, my, lockSaveX, lockSaveY, lockSaveW, 18)) {
                ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                        StudioExplorerPacket.Kind.LOCK_PERMS, lockModalPath, String.valueOf(lockModalPerms)));
                lockModalPath = null;
                return true;
            }
            if (lockModalWasLocked && lockUnlockW > 0 && hover(mx, my, lockUnlockX, lockUnlockY, lockUnlockW, 18)) {
                ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                        StudioExplorerPacket.Kind.LOCK_TOGGLE, lockModalPath, "unlock"));
                lockModalPath = null;
                return true;
            }
            if (hover(mx, my, lockCancelX, lockCancelY, lockCancelW, 18)) {
                lockModalPath = null;
                return true;
            }
            return true;
        }
        if (selCtxOpen) {
            List<StudioContextMenu.Entry> items = selCtxEntries();
            StudioContextMenu.Layout lay = StudioContextMenu.computeLayout(
                    this.font, items, selCtxX, selCtxY, px, py, px + pw, py + ph);
            String hitId = StudioContextMenu.hitTest(lay, items, mx, my);
            selCtxOpen = false;
            if (hitId != null) {
                runSelCtx(hitId);
            }
            return true;
        }
        if (StudioSession.historyOpen) {
            if (histListSb.mouseClicked(mx, my, button, histListScroll, v -> histListScroll = v)) return true;
            if (histPreviewSb.mouseClicked(mx, my, button, histPreviewScroll, v -> histPreviewScroll = v)) return true;
            if (button == 0 && histHBarW > 0 && histMaxScrollX > 0
                    && hover(mx, my, histHBarX, histHBarY - 2, histHBarW, 10)) {
                drag = Drag.HIST_HSCROLL;
                if (mx >= histHThumbX && mx <= histHThumbX + histHThumbW) {
                    histHGrab = mx - histHThumbX;
                } else {
                    histHGrab = histHThumbW / 2;
                    applyHistHScrollFromMouse(mx);
                }
                return true;
            }
            historyClick(mx, my, button);
            return true;
        }
        if (naming) {
            int w = 224, h = 52;
            int bx = px + (pw - w) / 2, by = py + (ph - h) / 2;
            if (hover(mx, my, bx, by, w, h)) {
                nameField.mouseClicked(this.font, mx, my, button);
            } else {
                naming = false;
            }
            return true;
        }
        if (gotoOpen) {
            int w = 188, h = 50;
            int bx = px + (pw - w) / 2, by = py + (ph - h) / 2;
            if (hover(mx, my, bx, by, w, h)) {
                gotoField.mouseClicked(this.font, mx, my, button);
            } else {
                gotoOpen = false;
                gotoField.setValue("");
            }
            return true;
        }
        if (StudioExplorerHelper.isQuickOpen()) {
            StudioExplorerHelper.QuickResult qr = StudioExplorerHelper.mouseClickedQuickOpen(this.font, mx, my, button);
            if (qr != null) {
                openQuickResult(qr);
            }
            return true;
        }
        expFilterFocused = false;
        if (expCtxOpen) {
            List<StudioContextMenu.Entry> items = expCtxEntries();
            StudioContextMenu.Layout lay = StudioContextMenu.computeLayout(
                    this.font, items, expCtxX, expCtxY, px, py + TITLE, px + pw, py + ph);
            String hitId = StudioContextMenu.hitTest(lay, items, mx, my);
            expCtxOpen = false;
            if (hitId != null) {
                runExpCtx(hitId);
            }
            return true;
        }
        if (ctxOpen) {
            List<StudioContextMenu.Entry> items = ctxEntries();
            StudioContextMenu.Layout lay = StudioContextMenu.computeLayout(
                    this.font, items, ctxX, ctxY, px, py + TITLE, px + pw, py + ph);
            String hitId = StudioContextMenu.hitTest(lay, items, mx, my);
            ctxOpen = false;
            if (hitId != null) {
                runCtxAction(hitId);
            }
            return true;
        }
        if (menu != null) {
            if (my >= py + TITLE + MENU_H && my < py + TITLE + MENU_H + menuItems().size() * 15 + 6
                    && mx >= menuX() && mx < menuX() + 156) {
                int index = (my - (py + TITLE + MENU_H + 3)) / 15;
                runMenu(index);
                menu = null;
                return true;
            }
            if (my >= py + TITLE && my < py + TITLE + MENU_H) {
                String clicked = menuAt(mx);
                menu = (clicked != null && !clicked.equals(menu)) ? clicked : null;
                if (menu != null) {
                    menuOpenedAt = System.currentTimeMillis();
                }
                return true;
            }
            menu = null;
            return true;
        }
        if (catalog) {
            int catX = Math.min(plusX, px + pw - 190);
            int catRows = Math.max(1, Math.min(12, StudioSession.catalog.size()));
            int catH = catRows * 15 + 6;
            if (my >= py + TITLE && my < py + TITLE + catH && mx >= catX && mx < catX + 186) {
                int index = (my - (py + TITLE + 3)) / 15;
                if (index >= 0 && index < StudioSession.catalog.size() && index < 12) {
                    openScript(StudioSession.catalog.get(index));
                }
                catalog = false;
                return true;
            }
            catalog = false;
            return true;
        }
        if (StudioSession.HOME.equals(StudioSession.active) && !settings) {
            for (HomeLink link : homeLinks) {
                if (hover(mx, my, link.x, link.y, link.w, link.h)) {
                    openHomeLink(link);
                    return true;
                }
            }
        }
        Drag edge = edgeAt(mx, my);
        if (edge != Drag.NONE) {
            drag = edge;
            grabX = mx;
            grabY = my;
            originX = StudioSession.x;
            originY = StudioSession.y;
            originW = StudioSession.w;
            originH = StudioSession.h;
            return true;
        }
        if (acMatch != null && !acMatch.items().isEmpty() && hover(mx, my, acX, acY, acW, acH)) {
            if (acSb.mouseClicked(mx, my, button, acScroll, v -> acScroll = v)) return true;
            int vis = Math.min(AC_MAX_VIS, acMatch.items().size());
            int localRow = (my - (acY + 3)) / 14;
            if (localRow >= 0 && localRow < vis) {
                acSel = acScroll + localRow;
                applyAutocomplete(script());
            }
            return true;
        }
        acMatch = null;
        acTouched = false;
        if (StudioSession.toolPanelOpen && script() != null && !settings) {
            Drag pEdge = panelEdgeAt(mx, my);
            if (pEdge != Drag.NONE) {
                drag = pEdge;
                grabX = mx;
                grabY = my;
                originX = StudioSession.toolPanelX;
                originY = StudioSession.toolPanelY;
                originW = StudioSession.toolPanelW;
                originH = StudioSession.toolPanelH;
                return true;
            }
            if (inToolPanel(mx, my)) {
                if (hover(mx, my, pCloseX, pCloseY, 13, 13)) {
                    StudioSession.toolPanelOpen = false;
                    panelFocus = 0;
                    return true;
                }
                if (hover(mx, my, pScopeX, pScopeY, pScopeW, 13)) {
                    StudioSession.optFindAllTabs = !StudioSession.optFindAllTabs;
                    return true;
                }
                if (my < StudioSession.toolPanelY + 19) {
                    drag = Drag.PANEL_MOVE;
                    grabX = mx - StudioSession.toolPanelX;
                    grabY = my - StudioSession.toolPanelY;
                    return true;
                }
                if (hover(mx, my, pFindX, pFindY, pFindW, 15)) {
                    panelFocus = 1;
                    findField.mouseClicked(this.font, mx, my, button);
                    return true;
                }
                if (hover(mx, my, pRepX, pRepY, pRepW, 15)) {
                    panelFocus = 2;
                    replaceField.mouseClicked(this.font, mx, my, button);
                    return true;
                }
                if (hover(mx, my, pPrevX, pNavY, 16, 15)) {
                    findPrev(script());
                    return true;
                }
                if (hover(mx, my, pNextX, pNavY, 16, 15)) {
                    findNext(script());
                    return true;
                }
                if (hover(mx, my, pRepBtnX, pActY, pRepBtnW, 15)) {
                    replaceOne(script());
                    return true;
                }
                if (hover(mx, my, pAllBtnX, pActY, pAllBtnW, 15)) {
                    replaceAll(script());
                    return true;
                }
                for (PanelCheck chk : panelChecks) {
                    if (hover(mx, my, chk.x, chk.y, chk.w, chk.h)) {
                        togglePanelCheck(chk.id);
                        return true;
                    }
                }
                panelFocus = 0;
                return true;
            }
        }
        if (my >= py && my < py + TITLE) {
            if (hover(mx, my, px + pw - 18, py + 5, 14, 14)) {
                onClose();
                return true;
            }
            if (hover(mx, my, px + pw - 34, py + 5, 14, 14)) {
                toggleMax();
                return true;
            }
            if (hover(mx, my, px + pw - 52, py + 5, 14, 14)) {
                StudioSession.minimized = !StudioSession.minimized;
                return true;
            }
            if (hover(mx, my, px + pw - 70, py + 5, 14, 14)) {
                settings = !settings;
                return true;
            }
            if (hover(mx, my, plusX, py + 4, 16, 16)) {
                catalog = true;
                catalogOpenedAt = System.currentTimeMillis();
                ModNetwork.sendToServer(new ScriptListPacket.Request());
                return true;
            }
            // Горизонтальный слайдер прокрутки открытых вкладок
            if (tabHBarX >= 0 && tabScrollMax > 1f && hover(mx, my, tabHBarX, tabHBarY - 2, tabHBarW, 7)) {
                drag = Drag.TAB_HSCROLL;
                tabHGrab = (mx >= tabHThumbX && mx <= tabHThumbX + tabHThumbW) ? (mx - tabHThumbX) : (tabHThumbW / 2);
                applyTabHScrollFromMouse(mx);
                return true;
            }
            String tab = tabAt(mx);
            if (tab != null) {
                // СКМ по открытой вкладке файла — сразу закрываем вкладку как в браузере
                if (button == 2) {
                    String closeTarget = tab.startsWith("x:") ? tab.substring(2) : tab;
                    if (StudioSession.docs.containsKey(closeTarget)) {
                        requestClose(closeTarget);
                    }
                    return true;
                }
                if (tab.startsWith("x:")) {
                    requestClose(tab.substring(2));
                } else {
                    switchToTab(tab);
                    // Подготовка перетаскивания открытой вкладки документа для перестановки
                    if (button == 0 && StudioSession.docs.containsKey(tab)) {
                        for (DocTabHit dh : docTabHits) {
                            if (dh.id.equals(tab)) {
                                tabDragPending = true;
                                tabPressX = mx;
                                draggingTabId = tab;
                                draggingTabIdx = dh.index;
                                break;
                            }
                        }
                    }
                }
                return true;
            }
            if (!StudioSession.maximized) {
                drag = Drag.MOVE;
                grabX = mx - px;
                grabY = my - py;
            }
            return true;
        }
        if (StudioSession.minimized) {
            return true;
        }
        if (my >= py + TITLE && my < py + TITLE + MENU_H) {
            menu = menuAt(mx);
            if (menu != null) {
                menuOpenedAt = System.currentTimeMillis();
            }
            return true;
        }
        if (settings) {
            settingsClick(mx, my);
            return true;
        }
        if (StudioSession.ANIMATOR.equals(StudioSession.active) && my >= py + TITLE + MENU_H) {
            StudioAnimEditor.mouseClicked(this.font, mx, my, button);
            return true;
        }
        if (StudioSession.PROFILER.equals(StudioSession.active) && ClientUiSettings.showProfiler()
                && my >= py + TITLE + MENU_H) {
            profilerClick(mx, my);
            return true;
        }
        if (script() != null && my >= py + TITLE + MENU_H && my < py + TITLE + MENU_H + TOOL_H) {
            for (PeerHeadHit hit : peerHeadHits) {
                if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                    ScriptDocument d = script();
                    if (d != null && d.loaded && !d.isImage) {
                        d.move(hit.line, hit.col, false);
                        d.followCaret = true;
                    }
                    return true;
                }
            }
            if (reloadOneBtnX >= 0 && hover(mx, my, reloadOneBtnX, reloadOneBtnY, reloadOneBtnW, 18)) {
                ScriptDocument d = script();
                if (d != null && !d.genericFile && !d.isImage) {
                    reload(d);
                }
                return true;
            }
            if (histBtnX >= 0 && hover(mx, my, histBtnX, histBtnY, histBtnW, 16)) {
                ScriptDocument d = script();
                if (d != null && !d.genericFile && !d.isImage) {
                    StudioSession.historyOpen = true;
                    StudioSession.historyScript = d.name;
                    StudioSession.historySelectedId = "";
                    clearHistorySelection();
                    histScrollX = 0;
                    StudioSession.historyPreviewText = "";
                    histListScroll = 0;
                    histPreviewScroll = 0;
                    ModNetwork.sendToServer(new com.scriptcraft.network.ScriptHistoryPacket.Request(
                            com.scriptcraft.network.ScriptHistoryPacket.LIST, d.name, ""));
                }
                return true;
            }
            if (guiBtnX >= 0 && hover(mx, my, guiBtnX, guiBtnY, guiBtnW, 16)) {
                ScriptDocument d = script();
                if (d != null && !d.genericFile && !d.isImage) {
                    if (StudioSession.guiEditorMode) {
                        StudioUniversalEditor.flushIfDirty(d);
                    }
                    StudioSession.guiEditorMode = !StudioSession.guiEditorMode;
                    if (StudioSession.guiEditorMode) {
                        explorerFocused = false;
                        panelFocus = 0;
                        try {
                            StudioUniversalEditor.reloadFromDocument(d);
                        } catch (Throwable t) {
                            StudioSession.guiEditorMode = false;
                            recoverFromViewCrash("Visual Editor", t);
                        }
                    }
                }
                return true;
            }
            if (geoBtnX >= 0 && hover(mx, my, geoBtnX, geoBtnY, geoBtnW, 16)) {
                ScriptDocument d = script();
                if (d != null && d.genericFile && !d.isImage && !d.isAudio) {
                    d.geoPreviewMode = !d.geoPreviewMode;
                }
                return true;
            }
            if (animBtnX >= 0 && hover(mx, my, animBtnX, animBtnY, animBtnW, 16)) {
                ScriptDocument d = script();
                if (d != null && d.genericFile && !d.isImage) {
                    String rel = d.name.startsWith("@") ? d.name.substring(1) : d.name;
                    openInAnimEditor(rel);
                }
                return true;
            }
            toolClick(mx);
            return true;
        }
        ScriptDocument doc = script();
        boolean hasSidebar = !settings && (doc != null
                || StudioSession.HOME.equals(StudioSession.active)
                || StudioSession.JOURNAL.equals(StudioSession.active));
        if (hasSidebar) {
            // Сайдбар файлов: перетаскивание границы и клики по файлам
            int resizeEdgeX = ClientUiSettings.sidebarRight() ? sbX : sbX + sbW - 2;
            if (ClientUiSettings.sidebarOpen() && Math.abs(mx - resizeEdgeX) <= 3 && my >= sbY && my <= sbY + sbH) {
                drag = Drag.SIDEBAR_RESIZE;
                grabX = mx;
                originW = ClientUiSettings.sidebarWidth();
                return true;
            }
            if (hover(mx, my, sbX, sbY, sbW, sbH)) {
                explorerFocused = true;
                if (hover(mx, my, sbToggleX, sbToggleY, 14, 14)) {
                    ClientUiSettings.setSidebarOpen(!ClientUiSettings.sidebarOpen());
                    return true;
                }
                if (sbActX >= 0) {
                    for (int i = 0; i < 4; i++) {
                        if (sbActY[i] >= 0 && hover(mx, my, sbActX, sbActY[i], 17, 17)) {
                            ClientUiSettings.setExplorerTab(i);
                            sidebarScroll = 0;
                            return true;
                        }
                    }
                }
                if (sbQuickBtnX >= 0 && hover(mx, my, sbQuickBtnX, sbToggleY, 14, 14)) {
                    StudioExplorerHelper.openQuickModal(false);
                    return true;
                }
                if (sbGridBtnX >= 0 && hover(mx, my, sbGridBtnX, sbToggleY, 14, 14)) {
                    boolean nextGrid = !ClientUiSettings.explorerGrid();
                    ClientUiSettings.setExplorerGrid(nextGrid);
                    if (nextGrid) {
                        StudioSession.explorerGridDir = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
                    }
                    sidebarScroll = 0;
                    return true;
                }
                if (bookmarksSb.mouseClicked(mx, my, button, bmScroll, v -> bmScroll = v)) {
                    return true;
                }
                if (sbScrollTrackX >= 0 && sidebarMaxScroll > 0
                        && hover(mx, my, sbScrollTrackX - 4, sbScrollTrackY, 12, sbScrollTrackH)) {
                    drag = Drag.SIDEBAR_VSCROLL;
                    sbScrollGrab = (my >= sbScrollThumbY && my <= sbScrollThumbY + sbScrollThumbH)
                            ? (my - sbScrollThumbY) : (sbScrollThumbH / 2);
                    applySidebarScrollFromMouse(my);
                    return true;
                }
                if (sbFilterClearX >= 0 && hover(mx, my, sbFilterClearX, sbFilterY, 12, 13)) {
                    expFilterField.setValue("");
                    sidebarScroll = 0;
                    return true;
                }
                if (sbFilterX >= 0 && hover(mx, my, sbFilterX, sbFilterY, sbFilterW, 13)) {
                    expFilterFocused = true;
                    expFilterField.mouseClicked(this.font, mx, my, button);
                    return true;
                }
                if (sbTrashClearX >= 0 && hover(mx, my, sbTrashClearX, sbTrashClearY, sbTrashClearW, 13)) {
                    ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.TRASH_DELETE, "$all", ""));
                    return true;
                }
                if (sbNewX >= 0 && hover(mx, my, sbNewX, sbBarY + 1, 14, 13)) {
                    if (!checkExplorerPerm(StudioSession.explorerDir == null ? "" : StudioSession.explorerDir, false, StudioExplorerPacket.PERM_EXPLORER)) {
                        return true;
                    }
                    naming = true;
                    namingMode = "file";
                    nameField.setValue("");
                    return true;
                }
                if (sbMkdirX >= 0 && hover(mx, my, sbMkdirX, sbBarY + 1, 14, 13)) {
                    if (!checkExplorerPerm(StudioSession.explorerDir == null ? "" : StudioSession.explorerDir, false, StudioExplorerPacket.PERM_EXPLORER)) {
                        return true;
                    }
                    naming = true;
                    namingMode = "mkdir";
                    nameField.setValue("");
                    return true;
                }
                if (sbCutX >= 0 && hover(mx, my, sbCutX, sbBarY + 1, 14, 13) && !StudioSession.selectedExplorerPaths.isEmpty()) {
                    cutOrCopyExplorer(true);
                    return true;
                }
                if (sbPasteX >= 0 && hover(mx, my, sbPasteX, sbBarY + 1, 14, 13) && !StudioSession.explorerClipPaths.isEmpty()) {
                    pasteExplorerInto(StudioSession.explorerDir);
                    return true;
                }
                if (sbRenX >= 0 && hover(mx, my, sbRenX, sbBarY + 1, 14, 13) && StudioSession.selectedExplorerPaths.size() == 1) {
                    startRenameSelected();
                    return true;
                }
                if (sbDelX >= 0 && hover(mx, my, sbDelX, sbBarY + 1, 14, 13) && !StudioSession.selectedExplorerPaths.isEmpty()) {
                    promptDeleteSelectedExplorer();
                    return true;
                }
                if (sbLockBtnX >= 0 && hover(mx, my, sbLockBtnX, sbBarY + 1, 14, 13)) {
                    toggleLockSelectedOrCurrent();
                    return true;
                }
                if (bmDockY > 0 && my >= bmDockY) {
                    if (bmAddX >= 0 && hover(mx, my, bmAddX, bmHeadY + 2, 17, 11)) {
                        pinSelectedOrCurrentFolderToBookmarks();
                        return true;
                    }
                    if (hover(mx, my, sbX + 18, bmHeadY, Math.max(10, bmAddX - sbX - 20), 15)) {
                        ClientUiSettings.setBookmarksOpen(!ClientUiSettings.bookmarksOpen());
                        return true;
                    }
                    if (ClientUiSettings.bookmarksOpen() && my >= bmHeadY + 15) {
                        for (BookmarkHit bHit : bookmarkHits) {
                            if (my >= bHit.y() && my < bHit.y() + bHit.h()) {
                                if (button == 1 || mx >= bHit.delX()) {
                                    ClientUiSettings.removeBookmark(bHit.path());
                                } else {
                                    openOrNavigateBookmark(new ClientUiSettings.Bookmark(bHit.path(), bHit.dir()));
                                }
                                return true;
                            }
                        }
                    }
                    return true;
                }
                for (OutlineHit oHit : outlineHits) {
                    if (my >= oHit.y() && my < oHit.y() + oHit.h()) {
                        ScriptDocument targetDoc = script();
                        if (targetDoc == null && StudioSession.lastScriptTab != null) {
                            openScript(StudioSession.lastScriptTab);
                            targetDoc = script();
                        }
                        if (targetDoc != null && targetDoc.loaded && !targetDoc.isImage) {
                            targetDoc.move(oHit.line0(), 0, false);
                            targetDoc.centerCaret = true;
                            targetDoc.followCaret = true;
                        }
                        return true;
                    }
                }
                for (TrashHit tHit : trashHits) {
                    if (my >= tHit.y() && my < tHit.y() + tHit.h()) {
                        if (mx >= tHit.purgeX()) {
                            ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                                    StudioExplorerPacket.Kind.TRASH_DELETE, tHit.id(), ""));
                        } else if (mx >= tHit.restoreX() || button == 0) {
                            ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                                    StudioExplorerPacket.Kind.TRASH_RESTORE, tHit.id(), ""));
                        }
                        return true;
                    }
                }
                for (AssetGroupHit gHit : assetGroupHits) {
                    if (my >= gHit.y() && my < gHit.y() + gHit.h()) {
                        if (!collapsedAssetGroups.remove(gHit.group())) {
                            collapsedAssetGroups.add(gHit.group());
                        }
                        return true;
                    }
                }
                for (SidebarHit hit : sidebarHits) {
                    if (mx >= hit.x && mx < hit.x + hit.w && my >= hit.y && my < hit.y + hit.h) {
                        if (button == 1) {
                            if (!hit.parent && !StudioSession.isExplorerSelected(hit.fullPath)) {
                                StudioSession.selectSingleExplorer(hit.fullPath);
                            }
                            if (hit.dir && !hit.parent) {
                                StudioSession.explorerDir = hit.fullPath;
                            }
                            expCtxTarget = hit.parent ? null : hit.fullPath;
                            expCtxTargetDir = !hit.parent && hit.dir;
                            expCtxX = mx;
                            expCtxY = my;
                            expCtxOpenedAt = System.currentTimeMillis();
                            expCtxOpen = true;
                            return true;
                        }
                        if (hit.toggleX >= 0 && mx >= hit.toggleX && mx < hit.toggleX + 11) {
                            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.TOGGLE_SCRIPT, hit.fullPath, ""));
                            return true;
                        }
                        if (hit.animX >= 0 && mx >= hit.animX && mx < hit.animX + 16) {
                            StudioSession.selectSingleExplorer(hit.fullPath);
                            if (com.scriptcraft.studio.StudioExplorer.isAudioName(hit.fullPath)) {
                                StudioAudioPlayer.toggleInlinePlay(hit.fullPath);
                            } else if (StudioGeoViewer.is3dModelExplorerPath(hit.fullPath, StudioSession.docs.get("@" + hit.fullPath))) {
                                openExplorerFile(hit.fullPath);
                                ScriptDocument gd = StudioSession.docs.get("@" + hit.fullPath);
                                if (gd != null) gd.geoPreviewMode = true;
                            } else {
                                openInAnimEditor(hit.fullPath);
                            }
                            return true;
                        }
                        boolean ctrl = hasControlDown();
                        boolean shift = hasShiftDown();
                        if (shift) {
                            StudioSession.selectExplorerRange(hit.fullPath, ctrl);
                            return true;
                        }
                        if (ctrl) {
                            StudioSession.toggleExplorerSelection(hit.fullPath);
                            return true;
                        }
                        long now = System.currentTimeMillis();
                        boolean dblClick = (now - lastExpClickMs) < 380L && hit.fullPath.equals(lastExpClickPath);
                        lastExpClickMs = now;
                        lastExpClickPath = hit.fullPath;
                        if (hit.parent) {
                            StudioSession.explorerGridDir = hit.fullPath;
                            StudioSession.explorerDir = hit.fullPath;
                            sidebarScroll = 0;
                            StudioSession.clearExplorerSelection();
                            return true;
                        }
                        if (hit.dir) {
                            StudioSession.explorerDir = hit.fullPath;
                            if (!StudioSession.isExplorerSelected(hit.fullPath)) {
                                StudioSession.selectSingleExplorer(hit.fullPath);
                            }
                            if (ClientUiSettings.explorerGrid()) {
                                if (dblClick) {
                                    // Остаёмся в режиме Сетки и заходим внутрь папки!
                                    StudioSession.explorerGridDir = hit.fullPath;
                                    StudioSession.explorerDir = hit.fullPath;
                                    sidebarScroll = 0;
                                    StudioSession.clearExplorerSelection();
                                    return true;
                                }
                            } else {
                                toggleTreeFolder(hit.toggleDirPath, hit.fullPath);
                                navigateDir(hit.fullPath, false);
                            }
                            expDragPending = true;
                            expPressX = mx;
                            expPressY = my;
                            expPressPath = hit.fullPath;
                            expPressDir = true;
                            return true;
                        }
                        StudioSession.explorerDir = parentOf(hit.fullPath);
                        if (!StudioSession.isExplorerSelected(hit.fullPath)) {
                            StudioSession.selectSingleExplorer(hit.fullPath);
                        }
                        if (dblClick) {
                            openExplorerFile(hit.fullPath);
                            return true;
                        }
                        expDragPending = true;
                        expPressX = mx;
                        expPressY = my;
                        expPressPath = hit.fullPath;
                        expPressDir = false;
                        return true;
                    }
                }
                if (button == 1 && ClientUiSettings.explorerTab() == 0) {
                    expCtxTarget = null;
                    expCtxTargetDir = false;
                    expCtxX = mx;
                    expCtxY = my;
                    expCtxOpenedAt = System.currentTimeMillis();
                    expCtxOpen = true;
                    return true;
                }
                if (ClientUiSettings.explorerTab() == 0 || ClientUiSettings.explorerTab() == 2) {
                    expMarqueeBase.clear();
                    if (hasControlDown() || hasShiftDown()) {
                        expMarqueeBase.addAll(StudioSession.selectedExplorerPaths);
                    } else {
                        StudioSession.clearExplorerSelection();
                    }
                    expMarqueeX1 = expMarqueeX2 = mx;
                    expMarqueeY1 = expMarqueeY2 = my;
                    drag = Drag.EXPLORER_MARQUEE;
                }
                return true;
            }
            explorerFocused = false;
        }
        if (StudioSession.JOURNAL.equals(StudioSession.active)) {
            if (journalListSb.mouseClicked(mx, my, button, listScroll, v -> listScroll = v)) return true;
            if (journalCodeSb.mouseClicked(mx, my, button, codeScroll, v -> codeScroll = v)) return true;
            journalClick(mx, my, button);
            return true;
        }
        if (doc != null && doc.loaded && hover(mx, my, editorX, editorY, editorW, editorH)) {
            if (StudioVariablesEditor.isVisualActive(doc)) {
                explorerFocused = false;
                panelFocus = 0;
                StudioVariablesEditor.mouseClicked(this.font, doc, mx, my, button);
                return true;
            }
            if (StudioVariablesEditor.isVariablesDoc(doc) && StudioVariablesEditor.isRawJsonMode()
                    && my < editorY + 26 && StudioVariablesEditor.handleRawBannerClick(doc, mx, my)) {
                return true;
            }
            if (doc.isAudio) {
                StudioAudioPlayer.mouseClicked(mx, my, button);
                return true;
            }
            if (doc.isImage && doc.imageId != null) {
                boolean canPreview3D = doc.imageW >= 64
                        && (doc.imageW == doc.imageH || doc.imageW == doc.imageH * 2
                            || doc.name.toLowerCase(Locale.ROOT).contains("skin"));
                if (canPreview3D && my >= editorY + 8 && my < editorY + 23) {
                    String[] modes = {"2D PNG", "3D Steve", "3D Alex"};
                    int bx = editorX + 10;
                    for (int m = 0; m < modes.length; m++) {
                        int bw = this.font.width(modes[m]) + 12;
                        if (mx >= bx && mx < bx + bw) {
                            imgSkin3dMode = m;
                            imgSkinPanX = 0f;
                            imgSkinPanY = 0f;
                            return true;
                        }
                        bx += bw + 4;
                    }
                }
                if (imgSkin3dMode > 0) {
                    if (button == 1 || button == 2) {
                        imgSkinPanning = true;
                    } else if (button == 0) {
                        imgSkinDragging = true;
                    }
                }
                return true;
            }
            if (doc.geoPreviewMode && !doc.isImage) {
                StudioGeoViewer.mouseClicked(mx, my, button);
                return true;
            }
            if (StudioSession.guiEditorMode && !doc.genericFile && !doc.isImage) {
                explorerFocused = false;
                panelFocus = 0;
                try {
                    StudioUniversalEditor.mouseClicked(this.font, doc, mx, my, button);
                } catch (Throwable t) {
                    StudioSession.guiEditorMode = false;
                    recoverFromViewCrash("Visual Editor", t);
                }
                return true;
            }
            panelFocus = 0;
            if (button == 1) {
                ctxOpen = true;
                ctxX = mx;
                ctxY = my;
                ctxOpenedAt = System.currentTimeMillis();
                return true;
            }
            if (mx >= vBarX - 3 && mx < vBarX + BAR_W + 3 && my >= vBarY && my < vBarY + vBarH) {
                drag = Drag.VSCROLL;
                scrollGrab = my >= thumbY && my < thumbY + thumbH ? my - thumbY : thumbH / 2;
                moveVScroll(doc, my);
                return true;
            }
            if (hBar && my >= hBarY - 3 && my < hBarY + BAR_W + 3 && mx >= hBarX && mx < hBarX + hBarW) {
                drag = Drag.HSCROLL;
                scrollGrab = mx >= hThumbX && mx < hThumbX + hThumbW ? mx - hThumbX : hThumbW / 2;
                moveHScroll(doc, mx);
                return true;
            }
            pressX = mx;
            pressY = my;
            textDrag = false;
            if (mx < editorX + gutterW()) {
                int row = rowAtY(doc, my);
                if (hasShiftDown()) {
                    int base = doc.anchorLine >= 0 ? doc.anchorLine : doc.line;
                    gutterAnchorRow = base;
                    selectLineRange(doc, base, row);
                } else {
                    gutterAnchorRow = row;
                    selectLineRange(doc, row, row);
                }
                textClickStreak = 0;
                drag = Drag.GUTTER;
                return true;
            }
            long now = System.currentTimeMillis();
            boolean fast = (now - lastTextClickMs) <= 420
                    && Math.abs(mx - lastTextClickX) + Math.abs(my - lastTextClickY) <= 6;
            textClickStreak = fast ? (textClickStreak + 1) : 1;
            lastTextClickMs = now;
            lastTextClickX = mx;
            lastTextClickY = my;

            if (textClickStreak == 1) {
                if (doc.anchorLine >= 0 && !doc.box && doc.anchorLine == doc.line && doc.anchorCol != doc.col) {
                    prevSelLine = doc.line;
                    prevSelStart = Math.min(doc.anchorCol, doc.col);
                    prevSelEnd = Math.max(doc.anchorCol, doc.col);
                } else {
                    prevSelLine = -1;
                    prevSelStart = -1;
                    prevSelEnd = -1;
                }
                placeCursor(doc, mx, my, hasShiftDown());
                drag = Drag.TEXT;
            } else if (textClickStreak == 2) {
                int[] pos = cursorPosAt(doc, mx, my);
                int row = pos[0];
                int col = pos[1];
                String lineStr = doc.lines.get(row);
                int[] word = wordBoundsAt(lineStr, col);
                boolean wasWordSelected = prevSelLine == row && prevSelStart == word[0] && prevSelEnd == word[1]
                        && (word[0] > 0 || word[1] < lineStr.length());
                if (wasWordSelected) {
                    selectLineRange(doc, row, row);
                    textClickStreak = 3;
                } else {
                    doc.box = false;
                    doc.anchorLine = row;
                    doc.anchorCol = word[0];
                    doc.line = row;
                    doc.col = word[1];
                    doc.followCaret = true;
                }
                drag = Drag.TEXT;
            } else {
                int row = rowAtY(doc, my);
                selectLineRange(doc, row, row);
                textClickStreak = 0;
                drag = Drag.TEXT;
            }
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double rawMouseX, double rawMouseY, int button, double rawDx, double rawDy) {
        float sc = studioUiScale();
        double mouseX = rawMouseX / sc;
        double mouseY = rawMouseY / sc;
        double dx = rawDx / sc;
        double dy = rawDy / sc;
        int mx = (int) mouseX;
        int my = (int) mouseY;
        if (histListSb.mouseDragged(my, v -> histListScroll = v)) return true;
        if (histPreviewSb.mouseDragged(my, v -> histPreviewScroll = v)) return true;
        if (hotkeysSb.mouseDragged(my, v -> hotkeyScroll = v)) return true;
        if (settingsLeftSb.mouseDragged(my, v -> settingsLeftScroll = v)) return true;
        if (journalListSb.mouseDragged(my, v -> listScroll = v)) return true;
        if (journalCodeSb.mouseDragged(my, v -> codeScroll = v)) return true;
        if (bookmarksSb.mouseDragged(my, v -> bmScroll = v)) return true;
        if (acSb.mouseDragged(my, v -> acScroll = v)) return true;
        if (drag == Drag.HIST_HSCROLL) {
            applyHistHScrollFromMouse(mx);
            return true;
        }
        if (naming) {
            nameField.mouseDragged(this.font, mx);
            return true;
        }
        if (gotoOpen) {
            gotoField.mouseDragged(this.font, mx);
            return true;
        }
        if (expFilterFocused && expFilterField.mouseDragged(this.font, mx)) {
            return true;
        }
        if (StudioExplorerHelper.isQuickOpen()) {
            return true;
        }
        if (StudioSession.historyOpen) {
            if (drag == Drag.HISTORY_SEL) {
                placeHistoryCaret(mx, my, true);
            }
            return true;
        }
        if (ask != null || lockModalPath != null) {
            return true;
        }
        if (StudioSession.toolPanelOpen && panelFocus == 1 && findField.mouseDragged(this.font, mx)) return true;
        if (StudioSession.toolPanelOpen && panelFocus == 2 && replaceField.mouseDragged(this.font, mx)) return true;
        if (StudioSession.ANIMATOR.equals(StudioSession.active) && !settings && drag == Drag.NONE) {
            if (StudioAnimEditor.mouseDragged(this.font, mx, my, button)) {
                return true;
            }
        }
        if (script() != null && script().isAudio && !settings) {
            if (StudioAudioPlayer.mouseDragged(mx, my)) return true;
        }
        if (script() != null && script().geoPreviewMode && !script().isImage && !settings) {
            if (StudioGeoViewer.mouseDragged(mx, my, button)) return true;
        }
        if (imgSkinPanning && script() != null && script().isImage) {
            imgSkinPanX = net.minecraft.util.Mth.clamp(imgSkinPanX + (float) dx, -editorW * 0.6f, editorW * 0.6f);
            imgSkinPanY = net.minecraft.util.Mth.clamp(imgSkinPanY + (float) dy, -editorH * 0.6f, editorH * 0.6f);
            return true;
        }
        if (imgSkinDragging && script() != null && script().isImage) {
            imgSkinYaw += (float) (dx * 1.4);
            imgSkinPitch = net.minecraft.util.Mth.clamp(imgSkinPitch + (float) (dy * 0.9), -65f, 65f);
            return true;
        }
        if (StudioVariablesEditor.isVisualActive(script()) && !settings) {
            if (StudioVariablesEditor.mouseDragged(this.font, mx, my, button)) {
                return true;
            }
        }
        if (StudioSession.guiEditorMode && script() != null && !script().genericFile && !script().isImage && !settings) {
            try {
                if (StudioUniversalEditor.mouseDragged(this.font, mx, my, button)) {
                    return true;
                }
            } catch (Throwable t) {
                StudioSession.guiEditorMode = false;
                recoverFromViewCrash("Visual Editor", t);
                return true;
            }
        }
        if (tabDragPending && drag == Drag.NONE) {
            if (Math.abs(mx - tabPressX) >= 6) {
                tabDragPending = false;
                drag = Drag.TAB_MOVE;
            }
            return true;
        }
        if (drag == Drag.TAB_MOVE) {
            if (tabScrollMax > 1f) {
                if (mx < tabStripX + 18) tabScrollTarget = Math.max(0f, tabScrollTarget - 14f);
                else if (mx > tabStripX + tabStripW - 18) tabScrollTarget = Math.min(tabScrollMax, tabScrollTarget + 14f);
            }
            return true;
        }
        if (drag == Drag.TAB_HSCROLL) {
            applyTabHScrollFromMouse(mx);
            return true;
        }
        if (drag == Drag.SIDEBAR_VSCROLL) {
            applySidebarScrollFromMouse(my);
            return true;
        }
        if (drag == Drag.VSCROLL) {
            ScriptDocument doc = script();
            if (doc != null) {
                moveVScroll(doc, my);
            }
            return true;
        }
        if (drag == Drag.HSCROLL) {
            ScriptDocument doc = script();
            if (doc != null) {
                moveHScroll(doc, mx);
            }
            return true;
        }
        if (drag == Drag.JOURNAL) {
            placeJournalCaret((int) mouseX, (int) mouseY, true);
            return true;
        }
        if (drag == Drag.GUTTER) {
            ScriptDocument doc = script();
            if (doc != null) {
                selectLineRange(doc, gutterAnchorRow, rowAtY(doc, my));
            }
            return true;
        }
        if (drag == Drag.TEXT) {
            ScriptDocument doc = script();
            if (doc != null) {
                if (!textDrag && Math.abs(mx - pressX) + Math.abs(my - pressY) < 4) {
                    return true;
                }
                textDrag = true;
                placeCursor(doc, mx, my, true);
            }
            return true;
        }
        if (expDragPending && drag == Drag.NONE) {
            if (Math.abs(mx - expPressX) + Math.abs(my - expPressY) >= 5) {
                expDragPending = false;
                drag = Drag.EXPLORER_MOVE;
            }
            return true;
        }
        if (drag == Drag.EXPLORER_MOVE) {
            return true;
        }
        if (drag == Drag.EXPLORER_MARQUEE) {
            expMarqueeX2 = mx;
            expMarqueeY2 = my;
            int rx1 = Math.min(expMarqueeX1, expMarqueeX2);
            int rx2 = Math.max(expMarqueeX1, expMarqueeX2);
            int ry1 = Math.min(expMarqueeY1, expMarqueeY2);
            int ry2 = Math.max(expMarqueeY1, expMarqueeY2);
            StudioSession.selectedExplorerPaths.clear();
            StudioSession.selectedExplorerPaths.addAll(expMarqueeBase);
            if (Math.abs(expMarqueeX2 - expMarqueeX1) >= 3 || Math.abs(expMarqueeY2 - expMarqueeY1) >= 3) {
                for (SidebarHit hit : sidebarHits) {
                    if (hit.parent) continue;
                    if (hit.x + hit.w >= rx1 && hit.x <= rx2 && hit.y + hit.h >= ry1 && hit.y <= ry2) {
                        StudioSession.selectedExplorerPaths.add(hit.fullPath);
                        StudioSession.selectedExplorerPath = hit.fullPath;
                    }
                }
            }
            return true;
        }
        if (drag == Drag.SIDEBAR_RESIZE) {
            int delta = mx - grabX;
            int nextW = ClientUiSettings.sidebarRight() ? originW - delta : originW + delta;
            ClientUiSettings.setSidebarWidth(nextW);
            return true;
        }
        if (drag == Drag.PANEL_MOVE) {
            StudioSession.toolPanelX = mx - grabX;
            StudioSession.toolPanelY = my - grabY;
            StudioSession.toolPanelPlaced = true;
            layoutToolPanel();
            return true;
        }
        if (drag == Drag.PANEL_N || drag == Drag.PANEL_S || drag == Drag.PANEL_E || drag == Drag.PANEL_W
                || drag == Drag.PANEL_NE || drag == Drag.PANEL_NW || drag == Drag.PANEL_SE || drag == Drag.PANEL_SW) {
            int ddx = mx - grabX;
            int ddy = my - grabY;
            int x = originX;
            int y = originY;
            int w = originW;
            int h = originH;
            if (drag == Drag.PANEL_E || drag == Drag.PANEL_NE || drag == Drag.PANEL_SE) w = originW + ddx;
            if (drag == Drag.PANEL_S || drag == Drag.PANEL_SE || drag == Drag.PANEL_SW) h = originH + ddy;
            if (drag == Drag.PANEL_W || drag == Drag.PANEL_NW || drag == Drag.PANEL_SW) {
                x = originX + ddx;
                w = originW - ddx;
            }
            if (drag == Drag.PANEL_N || drag == Drag.PANEL_NE || drag == Drag.PANEL_NW) {
                y = originY + ddy;
                h = originH - ddy;
            }
            StudioSession.toolPanelX = x;
            StudioSession.toolPanelY = y;
            StudioSession.toolPanelW = w;
            StudioSession.toolPanelH = h;
            StudioSession.toolPanelPlaced = true;
            layoutToolPanel();
            return true;
        }
        if (drag == Drag.MOVE) {
            StudioSession.maximized = false;
            StudioSession.x = mx - grabX;
            StudioSession.y = my - grabY;
            StudioSession.placed = true;
            return true;
        }
        if (drag != Drag.NONE && !StudioSession.maximized) {
            int ddx = mx - grabX;
            int ddy = my - grabY;
            int x = originX;
            int y = originY;
            int w = originW;
            int h = originH;
            if (drag == Drag.E || drag == Drag.NE || drag == Drag.SE) {
                w = originW + ddx;
            }
            if (drag == Drag.S || drag == Drag.SE || drag == Drag.SW) {
                h = originH + ddy;
            }
            if (drag == Drag.W || drag == Drag.NW || drag == Drag.SW) {
                x = originX + ddx;
                w = originW - ddx;
            }
            if (drag == Drag.N || drag == Drag.NE || drag == Drag.NW) {
                y = originY + ddy;
                h = originH - ddy;
            }
            StudioSession.x = x;
            StudioSession.y = y;
            StudioSession.w = Math.max(360, w);
            StudioSession.h = Math.max(220, h);
            StudioSession.placed = true;
            return true;
        }
        if (slider != 0) {
            applySlider(mx);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double rawMouseX, double rawMouseY, int button) {
        float sc = studioUiScale();
        int mx = (int) (rawMouseX / sc);
        int my = (int) (rawMouseY / sc);
        if (slider == 3 && pendingStudioScale > 0f) {
            ClientUiSettings.setStudioScale(pendingStudioScale);
            pendingStudioScale = -1f;
            slider = 0;
            return true;
        }
        if (histListSb.mouseReleased() | histPreviewSb.mouseReleased() | hotkeysSb.mouseReleased()
                | settingsLeftSb.mouseReleased()
                | journalListSb.mouseReleased() | journalCodeSb.mouseReleased()
                | bookmarksSb.mouseReleased() | acSb.mouseReleased()) {
            return true;
        }
        if (imgSkinDragging || imgSkinPanning) {
            imgSkinDragging = false;
            imgSkinPanning = false;
            return true;
        }
        if (drag == Drag.EXPLORER_MARQUEE) {
            drag = Drag.NONE;
            return true;
        }
        if (drag == Drag.TAB_MOVE) {
            if (draggingTabId != null && tabDropInsertIdx >= 0) {
                StudioSession.reorderDocTab(draggingTabId, tabDropInsertIdx);
            }
            draggingTabId = null;
            draggingTabIdx = -1;
            tabDropInsertIdx = -1;
            tabDragPending = false;
            drag = Drag.NONE;
            return true;
        }
        tabDragPending = false;
        draggingTabId = null;
        if (drag == Drag.TAB_HSCROLL || drag == Drag.SIDEBAR_VSCROLL) {
            drag = Drag.NONE;
            return true;
        }
        if (drag == Drag.EXPLORER_MOVE) {
            if (!StudioSession.selectedExplorerPaths.isEmpty()) {
                if (hover(mx, my, sbX, sbY, sbW, sbH)) {
                    boolean handledDrop = false;
                    // 1. Сначала проверяем полосу «Корень / родительские папки»
                    for (ExpDropChip ch : expDropChips) {
                        if (hover(mx, my, ch.x, ch.y, ch.w, ch.h)) {
                            moveSelectedExplorerTo(ch.targetDir);
                            handledDrop = true;
                            break;
                        }
                    }
                    // 2. Закладки
                    if (!handledDrop && bmDockY > 0 && hover(mx, my, sbX + 1, bmDockY, sbW - 2, bmDockH)) {
                        for (String p : StudioSession.selectedExplorerPaths) {
                            ClientUiSettings.addBookmark(p, isExplorerPathDir(p));
                        }
                        ClientUiSettings.setBookmarksOpen(true);
                        handledDrop = true;
                    }
                    // 3. Папка или плитка «← ..» под курсором
                    if (!handledDrop) {
                        for (SidebarHit hit : sidebarHits) {
                            if (mx >= hit.x && mx < hit.x + hit.w && my >= hit.y && my < hit.y + hit.h
                                    && (hit.parent || (hit.dir && !StudioSession.isExplorerSelected(hit.fullPath)))) {
                                moveSelectedExplorerTo(hit.fullPath);
                                handledDrop = true;
                                break;
                            }
                        }
                    }
                    // 4. Сброс на пустое место списка файлов -> перенос в корень раздела (scripts/ или resources/)
                    if (!handledDrop && expListBottomY > expListTopY
                            && hover(mx, my, expPaneX, expListTopY, expPaneW, expListBottomY - expListTopY)) {
                        moveSelectedExplorerTo(defaultDropRootForSelection());
                    }
                } else if (script() != null && !settings && hover(mx, my, editorX, editorY, editorW, editorH)) {
                    handleSmartDropIntoEditor(script(), mx, my);
                }
            }
            expDragPending = false;
            drag = Drag.NONE;
            syncExplorerPresence(mx, my, false);
            return true;
        }
        if (expDragPending) {
            expDragPending = false;
            if (expPressPath != null) {
                StudioSession.selectSingleExplorer(expPressPath);
                if (!expPressDir) {
                    openExplorerFile(expPressPath);
                }
            }
        }
        nameField.mouseReleased();
        gotoField.mouseReleased();
        expFilterField.mouseReleased();
        findField.mouseReleased();
        replaceField.mouseReleased();
        StudioAnimEditor.mouseReleased();
        StudioAudioPlayer.mouseReleased();
        StudioGeoViewer.mouseReleased();
        StudioVariablesEditor.mouseReleased();
        try {
            StudioUniversalEditor.mouseReleased(script());
        } catch (Throwable t) {
            StudioSession.guiEditorMode = false;
            recoverFromViewCrash("Visual Editor", t);
        }
        drag = Drag.NONE;
        slider = 0;
        return true;
    }

    @Override
    public boolean mouseScrolled(double rawMouseX, double rawMouseY, double delta) {
        float sc = studioUiScale();
        double mouseX = rawMouseX / sc;
        double mouseY = rawMouseY / sc;
        int step = (int) Math.signum(delta) * -3;
        if (StudioSession.historyOpen) {
            if (mouseX < histSplitX) {
                histListScroll = Math.max(0, Math.min(histListMax, histListScroll + step * 12));
            } else if (hasShiftDown()) {
                histScrollX = Math.max(0, Math.min(histMaxScrollX, histScrollX + step * 14));
            } else {
                histPreviewScroll = Math.max(0, Math.min(histPreviewMax, histPreviewScroll + step * 3));
            }
            return true;
        }
        if (ask != null || naming || gotoOpen) {
            return true;
        }
        if (StudioExplorerHelper.mouseScrolledQuickOpen(delta)) {
            return true;
        }
        if (expCtxOpen || ctxOpen || menu != null || catalog) {
            return true;
        }
        // Плавная горизонтальная прокрутка открытых вкладок колёсиком мыши
        if (mouseY >= py && mouseY < py + TITLE && tabScrollMax > 1f) {
            tabScrollTarget = Math.max(0f, Math.min(tabScrollMax, tabScrollTarget + (float) (-delta * 56.0)));
            return true;
        }
        if (StudioSession.ANIMATOR.equals(StudioSession.active) && !settings) {
            if (StudioAnimEditor.mouseScrolled((int) mouseX, (int) mouseY, delta)) {
                return true;
            }
        }
        if (script() != null && script().geoPreviewMode && !script().isImage && !settings
                && hover((int) mouseX, (int) mouseY, editorX, editorY, editorW, editorH)) {
            if (StudioGeoViewer.mouseScrolled((int) mouseX, (int) mouseY, delta)) {
                return true;
            }
        }
        if (StudioVariablesEditor.isVisualActive(script()) && !settings) {
            if (StudioVariablesEditor.mouseScrolled((int) mouseX, (int) mouseY, delta)) {
                return true;
            }
        }
        if (StudioSession.guiEditorMode && script() != null && !script().genericFile && !script().isImage && !settings) {
            try {
                if (StudioUniversalEditor.mouseScrolled((int) mouseX, (int) mouseY, delta)) {
                    return true;
                }
            } catch (Throwable t) {
                StudioSession.guiEditorMode = false;
                recoverFromViewCrash("Visual Editor", t);
                return true;
            }
        }
        if (settings) {
            if (hover((int) mouseX, (int) mouseY, setLeftAreaX, setLeftAreaY, setLeftAreaW, setLeftAreaH)) {
                settingsLeftScroll = Math.max(0, Math.min(settingsLeftMaxScroll, settingsLeftScroll + step * 12));
            } else {
                hotkeyScroll = Math.max(0, Math.min(hotkeyMaxScroll, hotkeyScroll + step * 12));
            }
            return true;
        }
        if (StudioSession.PROFILER.equals(StudioSession.active) && ClientUiSettings.showProfiler()) {
            profScroll = Math.max(0, Math.min(profMaxScroll, profScroll + step * 14));
            return true;
        }
        if (acMatch != null && !acMatch.items().isEmpty() && hover((int) mouseX, (int) mouseY, acX, acY, acW, acH)) {
            int vis = Math.min(AC_MAX_VIS, acMatch.items().size());
            acScroll = Math.max(0, Math.min(Math.max(0, acMatch.items().size() - vis), acScroll + (delta < 0 ? 1 : -1)));
            return true;
        }
        ScriptDocument doc = script();
        if (!settings && sbW > 0
                && (doc != null || StudioSession.HOME.equals(StudioSession.active)
                || StudioSession.JOURNAL.equals(StudioSession.active) || StudioSession.ANIMATOR.equals(StudioSession.active))
                && hover((int) mouseX, (int) mouseY, sbX, sbY, sbW, sbH)) {
            if (bmDockY > 0 && ClientUiSettings.bookmarksOpen() && mouseY >= bmDockY) {
                bmScroll = Math.max(0, Math.min(bmMaxScroll, bmScroll + step * 10));
            } else {
                sidebarScroll = Math.max(0, Math.min(sidebarMaxScroll, sidebarScroll + step * 10));
            }
            return true;
        }
        if (doc != null && !settings) {
            if (hasShiftDown()) {
                doc.horiz = Math.max(0, Math.min(horizMax, doc.horiz + step * 12));
            } else {
                doc.scroll = Math.max(0, Math.min(scrollMax, doc.scroll + step));
            }
            doc.followCaret = false;
        } else if (StudioSession.JOURNAL.equals(StudioSession.active)) {
            if (mouseX < journalListX + journalListW) {
                listScroll = Math.max(0, Math.min(listMax, listScroll + step * 8));
            } else if (hasShiftDown()) {
                journalScrollX = Math.max(0, Math.min(journalMaxScrollX, journalScrollX + step * 14));
            } else {
                codeScroll = Math.max(0, Math.min(codeMax, codeScroll + step * LINE_H));
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (listeningBind == null && !listening) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                StudioSoundFx.playEnter();
            } else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
                StudioSoundFx.playBackspace();
            } else if (key == GLFW.GLFW_KEY_TAB && !hasControlDown() && !hasAltDown()) {
                StudioSoundFx.playType();
            }
        }
        if (listeningBind != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                listeningBind = null;
                return true;
            }
            if (key != GLFW.GLFW_KEY_LEFT_CONTROL && key != GLFW.GLFW_KEY_RIGHT_CONTROL
                    && key != GLFW.GLFW_KEY_LEFT_SHIFT && key != GLFW.GLFW_KEY_RIGHT_SHIFT
                    && key != GLFW.GLFW_KEY_LEFT_ALT && key != GLFW.GLFW_KEY_RIGHT_ALT) {
                ClientUiSettings.setKeyBind(listeningBind,
                        new ClientUiSettings.KeyBind(key, hasControlDown(), hasShiftDown(), hasAltDown()));
                listeningBind = null;
            }
            return true;
        }
        if (listening) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                listening = false;
                return true;
            }
            if (key != GLFW.GLFW_KEY_F3) {
                long window = this.minecraft != null ? this.minecraft.getWindow().getWindow() : 0L;
                boolean f3 = window != 0L && GLFW.glfwGetKey(window, GLFW.GLFW_KEY_F3) == GLFW.GLFW_PRESS;
                ClientUiSettings.setOpenKey(key, f3);
                listening = false;
            }
            return true;
        }
        if (gotoOpen) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                gotoOpen = false;
                gotoField.setValue("");
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                ScriptDocument d = script();
                if (d != null && !gotoField.value().isEmpty()) {
                    try {
                        int target = Math.max(1, Integer.parseInt(gotoField.value())) - 1;
                        d.move(target, 0, false);
                    } catch (NumberFormatException ignored) {
                    }
                }
                gotoOpen = false;
                gotoField.setValue("");
            } else {
                gotoField.keyPressed(key);
            }
            return true;
        }
        if (naming) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                naming = false;
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                createScript();
            } else {
                nameField.keyPressed(key);
            }
            return true;
        }
        if (ask != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                ask = null;
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                confirmAsk();
            }
            return true;
        }
        if (lockModalPath != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                lockModalPath = null;
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                        StudioExplorerPacket.Kind.LOCK_PERMS, lockModalPath, String.valueOf(lockModalPerms)));
                lockModalPath = null;
            }
            return true;
        }
        if (selCtxOpen && key == GLFW.GLFW_KEY_ESCAPE) {
            selCtxOpen = false;
            return true;
        }
        if (StudioSession.historyOpen) {
            boolean hCtrl = hasControlDown();
            if (hCtrl && key == GLFW.GLFW_KEY_A) {
                selectAllHistory();
                return true;
            }
            if (hCtrl && key == GLFW.GLFW_KEY_C) {
                copyHistoryKey();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (hasHistorySelection()) {
                    clearHistorySelection();
                } else {
                    StudioSession.historyOpen = false;
                }
            }
            return true;
        }
        if (StudioExplorerHelper.isQuickOpen()) {
            StudioExplorerHelper.QuickResult qr = StudioExplorerHelper.keyPressedQuickOpen(key);
            if (qr != null) {
                openQuickResult(qr);
            }
            return true;
        }
        if (hasControlDown() && !hasAltDown() && key == GLFW.GLFW_KEY_P) {
            StudioExplorerHelper.openQuickModal(hasShiftDown());
            return true;
        }
        if (expFilterFocused) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                expFilterFocused = false;
            } else if (expFilterField.keyPressed(key)) {
                sidebarScroll = 0;
            }
            return true;
        }
        if (StudioSession.ANIMATOR.equals(StudioSession.active) && !settings && menu == null && !catalog) {
            if (StudioAnimEditor.keyPressed(key)) {
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (acMatch != null) {
                acMatch = null;
                return true;
            }
            if (menu != null || catalog || ctxOpen || expCtxOpen || StudioSession.toolPanelOpen) {
                menu = null;
                catalog = false;
                ctxOpen = false;
                expCtxOpen = false;
                StudioSession.toolPanelOpen = false;
                panelFocus = 0;
                return true;
            }
            if (explorerFocused && (!StudioSession.explorerClipPaths.isEmpty() || StudioSession.selectedExplorerPaths.size() > 1)) {
                StudioSession.explorerClipPaths.clear();
                StudioSession.explorerClipCut = false;
                if (StudioSession.selectedExplorerPath != null) {
                    StudioSession.selectSingleExplorer(StudioSession.selectedExplorerPath);
                }
                return true;
            }
            onClose();
            return true;
        }
        boolean ctrl = hasControlDown();
        boolean shift = hasShiftDown();
        boolean alt = hasAltDown();
        ScriptDocument doc = script();
        if (ClientUiSettings.matches("saveAll", key, ctrl, shift, alt)) {
            saveAll();
            return true;
        }
        if (ClientUiSettings.matches("save", key, ctrl, shift, alt)) {
            save(doc);
            return true;
        }
        if (ClientUiSettings.matches("reload", key, ctrl, shift, alt)) {
            reload(doc);
            return true;
        }
        if (ClientUiSettings.matches("find", key, ctrl, shift, alt) && doc != null && !settings) {
            openToolPanel(1);
            return true;
        }
        if (ClientUiSettings.matches("replace", key, ctrl, shift, alt) && doc != null && !settings) {
            openToolPanel(2);
            return true;
        }
        if (ClientUiSettings.matches("toggleSidebar", key, ctrl, shift, alt) && !settings
                && (doc != null || StudioSession.HOME.equals(StudioSession.active))) {
            ClientUiSettings.setSidebarOpen(!ClientUiSettings.sidebarOpen());
            return true;
        }
        if (ClientUiSettings.matches("lockToggle", key, ctrl, shift, alt) && !settings) {
            boolean mouseInSidebar = sbW > 0 && ClientUiSettings.sidebarOpen()
                    && hover((int) (this.minecraft.mouseHandler.xpos() * this.width / Math.max(1, this.minecraft.getWindow().getScreenWidth())),
                    (int) (this.minecraft.mouseHandler.ypos() * this.height / Math.max(1, this.minecraft.getWindow().getScreenHeight())),
                    sbX, sbY, sbW, sbH);
            if (explorerFocused || (mouseInSidebar && !expHoverPath.isEmpty()) || doc == null) {
                toggleLockSelectedOrCurrent();
            } else {
                toggleRangeLockInEditor(doc);
            }
            return true;
        }
        if (StudioSession.toolPanelOpen && panelFocus != 0 && doc != null && !settings) {
            if (key == GLFW.GLFW_KEY_TAB) {
                panelFocus = panelFocus == 1 ? 2 : 1;
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (panelFocus == 2) {
                    replaceOne(doc);
                } else if (hasShiftDown()) {
                    findPrev(doc);
                } else {
                    findNext(doc);
                }
                return true;
            }
            if (panelFocus == 1) {
                findField.keyPressed(key);
            } else {
                replaceField.keyPressed(key);
            }
            return true;
        }
        if (StudioSession.JOURNAL.equals(StudioSession.active) && !settings) {
            if (ctrl && key == GLFW.GLFW_KEY_A) {
                selectAllJournal();
                return true;
            }
            if (ctrl && key == GLFW.GLFW_KEY_C) {
                copyJournalKey();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE && hasJournalSelection()) {
                clearJournalSelection();
                return true;
            }
        }
        if (explorerFocused && !settings) {
            if (handleExplorerHotkeys(key, ctrl, shift, alt)) {
                return true;
            }
        }
        if (doc == null || !doc.loaded || doc.isImage || doc.isAudio || doc.geoPreviewMode || settings) {
            return true;
        }
        UUID selfKeyId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo viewKeyLock = StudioSession.findDocForeignLock(doc, selfKeyId, StudioExplorerPacket.PERM_VIEW);
        if (viewKeyLock != null) {
            ClientToasts.push(Messages.toast("studio.lock.view_denied", StudioSession.docRelPath(doc), viewKeyLock.ownerName()));
            return true;
        }
        StudioExplorerPacket.LockInfo docKeyLock = StudioSession.findDocForeignLock(doc, selfKeyId);
        if (docKeyLock != null) {
            if (ctrl && key == GLFW.GLFW_KEY_C) {
                copy(doc);
                return true;
            }
            boolean navOrSel = key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT
                    || key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN
                    || key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_END
                    || (ctrl && key == GLFW.GLFW_KEY_A)
                    || ClientUiSettings.matches("gotoLine", key, ctrl, shift, alt);
            if (!navOrSel) {
                ClientToasts.push(Messages.toast("studio.lock.denied", docKeyLock.ownerName()));
                return true;
            }
        }
        if (StudioVariablesEditor.isVisualActive(doc)) {
            StudioVariablesEditor.keyPressed(key);
            return true;
        }
        if (StudioSession.guiEditorMode && !doc.genericFile) {
            try {
                StudioUniversalEditor.keyPressed(doc, key);
            } catch (Throwable t) {
                StudioSession.guiEditorMode = false;
                recoverFromViewCrash("Visual Editor", t);
            }
            return true;
        }
        if (acMatch != null && !acMatch.items().isEmpty()) {
            if (key == GLFW.GLFW_KEY_DOWN) {
                acSel = (acSel + 1) % acMatch.items().size();
                acSelChangedMs = System.currentTimeMillis();
                acTouched = true;
                return true;
            }
            if (key == GLFW.GLFW_KEY_UP) {
                acSel = (acSel - 1 + acMatch.items().size()) % acMatch.items().size();
                acSelChangedMs = System.currentTimeMillis();
                acTouched = true;
                return true;
            }
            if (key == GLFW.GLFW_KEY_TAB && !shift) {
                applyAutocomplete(doc);
                return true;
            }
            if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && acTouched) {
                applyAutocomplete(doc);
                return true;
            }
        }
        if (ClientUiSettings.matches("autocomplete", key, ctrl, shift, alt)) {
            refreshAutocomplete(doc, true);
            return true;
        }
        if (ClientUiSettings.matches("redo", key, ctrl, shift, alt)
                || (ctrl && !alt && key == GLFW.GLFW_KEY_Y)
                || (ctrl && shift && !alt && key == GLFW.GLFW_KEY_Z)) {
            doc.redo();
            acMatch = null;
            return true;
        }
        if (ClientUiSettings.matches("undo", key, ctrl, shift, alt)
                || (ctrl && !shift && !alt && key == GLFW.GLFW_KEY_Z)) {
            doc.undo();
            acMatch = null;
            return true;
        }
        if (ClientUiSettings.matches("comment", key, ctrl, shift, alt)) {
            if (!canModifyDocSpanLocally(doc, affectedFromLine(doc, 0), affectedToLine(doc, 0))) return true;
            doc.toggleComment();
            acMatch = null;
            return true;
        }
        if (ClientUiSettings.matches("duplicate", key, ctrl, shift, alt)) {
            int from = affectedFromLine(doc, 0);
            int to = affectedToLine(doc, 0);
            if (!canModifyDocSpanLocally(doc, from, to)) return true;
            int prevCnt = doc.lines.size();
            doc.duplicateLine();
            shiftLocalRanges(doc, to, doc.lines.size() - prevCnt, false);
            acMatch = null;
            return true;
        }
        if (ClientUiSettings.matches("gotoLine", key, ctrl, shift, alt)) {
            gotoOpen = true;
            gotoField.setValue("");
            acMatch = null;
            return true;
        }
        if (ClientUiSettings.matches("moveUp", key, ctrl, shift, alt)) {
            int from = affectedFromLine(doc, 0);
            int to = affectedToLine(doc, 0);
            if (from > 0 && !canModifyDocSpanLocally(doc, from - 1, to)) return true;
            doc.moveLines(-1);
            acMatch = null;
            return true;
        }
        if (ClientUiSettings.matches("moveDown", key, ctrl, shift, alt)) {
            int from = affectedFromLine(doc, 0);
            int to = affectedToLine(doc, 0);
            if (to + 1 < doc.lines.size() && !canModifyDocSpanLocally(doc, from, to + 1)) return true;
            doc.moveLines(1);
            acMatch = null;
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_A) {
            doc.selectAll();
            acMatch = null;
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_C) {
            copy(doc);
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_X) {
            int from = affectedFromLine(doc, -1);
            int to = affectedToLine(doc, 0);
            if (!canModifyDocSpanLocally(doc, from, to)) return true;
            copy(doc);
            int prevCnt = doc.lines.size();
            doc.backspace();
            shiftLocalRanges(doc, Math.min(from, doc.line), doc.lines.size() - prevCnt, false);
            acMatch = null;
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_V) {
            int from = affectedFromLine(doc, 0);
            int to = affectedToLine(doc, 0);
            if (!canModifyDocSpanLocally(doc, from, to)) return true;
            int prevCnt = doc.lines.size();
            doc.insert(clipboard());
            shiftLocalRanges(doc, from, doc.lines.size() - prevCnt, doc.col == 0);
            acMatch = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            int from = affectedFromLine(doc, -1);
            int to = affectedToLine(doc, 0);
            if (!canModifyDocSpanLocally(doc, from, to)) return true;
            int prevCnt = doc.lines.size();
            if (ctrl) {
                doc.deleteWord();
            } else if (!ClientUiSettings.autoClose() || !doc.backspaceEmptyPair()) {
                doc.backspace();
            }
            shiftLocalRanges(doc, doc.line, doc.lines.size() - prevCnt, false);
            refreshAutocomplete(doc, false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_DELETE) {
            int from = affectedFromLine(doc, 0);
            int to = affectedToLine(doc, 1);
            if (!canModifyDocSpanLocally(doc, from, to)) return true;
            int prevCnt = doc.lines.size();
            if (ctrl) {
                doc.deleteWordForward();
            } else {
                doc.deleteForward();
            }
            shiftLocalRanges(doc, doc.line, doc.lines.size() - prevCnt, false);
            acMatch = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            int from = affectedFromLine(doc, 0);
            int to = affectedToLine(doc, 0);
            if (!canModifyDocSpanLocally(doc, from, to)) return true;
            boolean atZero = doc.anchorLine < 0 && doc.col == 0;
            int prevCnt = doc.lines.size();
            doc.insertNewLine(StudioSession.optAutoIndent);
            shiftLocalRanges(doc, from, doc.lines.size() - prevCnt, atZero);
            acMatch = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) {
            int from = affectedFromLine(doc, 0);
            int to = affectedToLine(doc, 0);
            if (!canModifyDocSpanLocally(doc, from, to)) return true;
            if (!doc.indentSelection(shift)) {
                doc.insert("\t");
            }
            acMatch = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_LEFT) {
            acMatch = null;
            acTouched = false;
            if (ctrl) {
                doc.moveWord(false, shift);
                return true;
            }
            int col = doc.col - 1;
            int line = doc.line;
            if (col < 0 && line > 0) {
                line--;
                col = doc.lines.get(line).length();
            }
            doc.move(line, Math.max(0, col), shift);
            return true;
        }
        if (key == GLFW.GLFW_KEY_RIGHT) {
            acMatch = null;
            acTouched = false;
            if (ctrl) {
                doc.moveWord(true, shift);
                return true;
            }
            int col = doc.col + 1;
            int line = doc.line;
            if (col > doc.lines.get(line).length() && line + 1 < doc.lines.size()) {
                line++;
                col = 0;
            }
            doc.move(line, col, shift);
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP) {
            if (ctrl) {
                doc.moveWord(false, shift);
            } else {
                doc.move(doc.line - 1, doc.col, shift);
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_DOWN) {
            if (ctrl) {
                doc.moveWord(true, shift);
            } else {
                doc.move(doc.line + 1, doc.col, shift);
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_HOME) {
            acMatch = null;
            acTouched = false;
            doc.move(doc.line, 0, shift);
            return true;
        }
        if (key == GLFW.GLFW_KEY_END) {
            acMatch = null;
            acTouched = false;
            doc.move(doc.line, doc.lines.get(doc.line).length(), shift);
            return true;
        }
        return true;
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        if (listening || listeningBind != null) {
            return true;
        }
        if (ch == ' ') {
            StudioSoundFx.playSpace();
        } else if (ch > 32) {
            StudioSoundFx.playType();
        }
        if (gotoOpen) {
            gotoField.charTyped(ch);
            return true;
        }
        if (naming) {
            nameField.charTyped(ch);
            return true;
        }
        if (lockModalPath != null || ask != null) {
            return true;
        }
        if (StudioExplorerHelper.charTypedQuickOpen(ch)) {
            return true;
        }
        if (expFilterFocused) {
            if (expFilterField.charTyped(ch)) {
                sidebarScroll = 0;
            }
            return true;
        }
        if (StudioSession.toolPanelOpen && panelFocus != 0) {
            if (panelFocus == 1) {
                findField.charTyped(ch);
            } else {
                replaceField.charTyped(ch);
            }
            return true;
        }
        if (StudioSession.ANIMATOR.equals(StudioSession.active) && !settings) {
            StudioAnimEditor.charTyped(ch);
            return true;
        }
        ScriptDocument doc = script();
        UUID selfChId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo chViewLock = StudioSession.findDocForeignLock(doc, selfChId, StudioExplorerPacket.PERM_VIEW);
        if (chViewLock != null) {
            ClientToasts.push(Messages.toast("studio.lock.view_denied", StudioSession.docRelPath(doc), chViewLock.ownerName()));
            return true;
        }
        StudioExplorerPacket.LockInfo chLock = StudioSession.findDocForeignLock(doc, selfChId);
        if (chLock != null) {
            ClientToasts.push(Messages.toast("studio.lock.denied", chLock.ownerName()));
            return true;
        }
        if (StudioVariablesEditor.isVisualActive(doc) && !settings) {
            if (StudioVariablesEditor.charTyped(ch)) {
                return true;
            }
        }
        if (StudioSession.guiEditorMode && doc != null && !doc.genericFile && !doc.isImage && !settings) {
            try {
                if (StudioUniversalEditor.charTyped(ch)) {
                    return true;
                }
            } catch (Throwable t) {
                StudioSession.guiEditorMode = false;
                recoverFromViewCrash("Visual Editor", t);
                return true;
            }
        }
        if (doc != null && doc.loaded && !doc.isImage && !doc.isAudio && !doc.geoPreviewMode && !settings && !hasControlDown() && ch >= 32) {
            if (!canModifyDocSpanLocally(doc, affectedFromLine(doc, 0), affectedToLine(doc, 0))) {
                return true;
            }
            if (!ClientUiSettings.autoClose() || !doc.typeWithAutoClose(ch)) {
                doc.insert(String.valueOf(ch));
            }
            refreshAutocomplete(doc, false);
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void layout() {
        int vw = uiW();
        int vh = uiH();
        if (!StudioSession.maximized && StudioSession.placed && vw > 0) {
            int shownH = StudioSession.minimized ? TITLE : Math.max(220, StudioSession.h);
            StudioSession.w = Math.max(360, Math.min(StudioSession.w, vw));
            StudioSession.h = Math.max(220, Math.min(StudioSession.h, vh));
            StudioSession.x = Math.max(0, Math.min(StudioSession.x, Math.max(0, vw - Math.min(StudioSession.w, 120))));
            StudioSession.y = Math.max(0, Math.min(StudioSession.y, Math.max(0, vh - Math.min(shownH, TITLE))));
        }
        if (StudioSession.minimized) {
            if (StudioSession.maximized || !StudioSession.placed) {
                px = 0;
                py = 0;
                pw = vw;
            } else {
                px = StudioSession.x;
                py = StudioSession.y;
                pw = StudioSession.w;
            }
            ph = TITLE;
            return;
        }
        if (StudioSession.maximized || !StudioSession.placed) {
            px = 0;
            py = 0;
            pw = vw;
            ph = vh;
            return;
        }
        px = StudioSession.x;
        py = StudioSession.y;
        pw = Math.max(360, StudioSession.w);
        ph = Math.max(220, StudioSession.h);
    }

    private int contentY() {
        return py + TITLE + MENU_H;
    }

    private int contentH() {
        return ph - TITLE - MENU_H - 8;
    }

    private ScriptDocument script() {
        if (StudioSession.HOME.equals(StudioSession.active)
                || StudioSession.JOURNAL.equals(StudioSession.active)
                || StudioSession.ANIMATOR.equals(StudioSession.active)
                || StudioSession.PROFILER.equals(StudioSession.active)) {
            return null;
        }
        return StudioSession.docs.get(StudioSession.active);
    }

    private String cachedWidthDocName = "";
    private int cachedWidthStamp = -1;
    private boolean cachedWidthQuotes;
    private int cachedMaxLinePxVal;

    private String cachedScrDocName = "";
    private int cachedScrStamp = -1;
    private int cachedScrCountVal;

    private int cachedScreenCount(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage || doc.genericFile) {
            return 0;
        }
        if (doc.name.equals(cachedScrDocName) && doc.editStamp == cachedScrStamp) {
            return cachedScrCountVal;
        }
        cachedScrDocName = doc.name;
        cachedScrStamp = doc.editStamp;
        try {
            cachedScrCountVal = StudioUniversalEditor.countFeaturesIn(doc);
        } catch (Throwable t) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Failed to count features in {}: {}", doc.name, t.toString());
            cachedScrCountVal = 0;
        }
        return cachedScrCountVal;
    }

    private int cachedMaxLinePx(ScriptDocument doc) {
        boolean q = StudioSession.optQuoteColors;
        if (doc.name.equals(cachedWidthDocName) && doc.editStamp == cachedWidthStamp && cachedWidthQuotes == q) {
            return cachedMaxLinePxVal;
        }
        int maxPx = 0;
        if (doc.lines.size() <= 400) {
            for (String row : doc.lines) {
                maxPx = Math.max(maxPx, spanWidth(row, row.length()));
            }
        } else {
            // На больших скриптах (тысячи строк) измеряем шрифтом только самые длинные по числу символов строки
            int maxChars = 0;
            for (String row : doc.lines) {
                int eff = row.length() + countTabs(row) * 3;
                if (eff > maxChars) {
                    maxChars = eff;
                }
            }
            int threshold = Math.max(1, maxChars - 24);
            for (String row : doc.lines) {
                int eff = row.length() + countTabs(row) * 3;
                if (eff >= threshold) {
                    maxPx = Math.max(maxPx, spanWidth(row, row.length()));
                }
            }
        }
        cachedWidthDocName = doc.name;
        cachedWidthStamp = doc.editStamp;
        cachedWidthQuotes = q;
        cachedMaxLinePxVal = maxPx;
        return maxPx;
    }

    private static int countTabs(String s) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\t') c++;
        }
        return c;
    }

    private void openScript(String name) {
        if (!checkExplorerPerm("scripts/" + com.scriptcraft.studio.StudioExplorer.normalizeRel(name), false, StudioExplorerPacket.PERM_VIEW)) {
            return;
        }
        if (StudioSession.ANIMATOR.equals(StudioSession.active)) {
            StudioAnimEditor.onLeaveTab();
        }
        explorerFocused = false;
        ScriptDocument doc = StudioSession.openScript(name);
        catalog = false;
        settings = false;
        if (!doc.loaded) {
            doc.openedAtMs = System.currentTimeMillis();
            doc.retriedRead = false;
            ModNetwork.sendToServer(new ScriptDataPacket.Read(name));
        }
    }

    private void openExplorerFile(String relPath) {
        if (relPath.startsWith("scripts/") && relPath.endsWith(".sc")) {
            openScript(relPath.substring("scripts/".length()));
            return;
        }
        if (!checkExplorerPerm(relPath, false, StudioExplorerPacket.PERM_VIEW)) {
            return;
        }
        if (StudioSession.ANIMATOR.equals(StudioSession.active)) {
            StudioAnimEditor.onLeaveTab();
        }
        explorerFocused = false;
        ScriptDocument doc = StudioSession.openGenericFile(relPath);
        if (StudioVariablesEditor.isVariablesDoc(doc)) {
            StudioVariablesEditor.onOpenDoc();
        }
        catalog = false;
        settings = false;
        if (!doc.loaded) {
            doc.openedAtMs = System.currentTimeMillis();
            doc.retriedRead = false;
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.READ_FILE, relPath, ""));
        }
    }

    private void openInAnimEditor(String relPath) {
        if (relPath == null || relPath.isEmpty()) return;
        if (!checkExplorerPerm(relPath, false, StudioExplorerPacket.PERM_VIEW)) {
            return;
        }
        catalog = false;
        settings = false;
        StudioSession.active = StudioSession.ANIMATOR;
        ScriptDocument existing = StudioSession.docs.get("@" + relPath);
        if (existing != null && existing.loaded && !existing.isImage) {
            StudioAnimEditor.acceptLoadedJson(relPath, existing.text());
            return;
        }
        ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.READ_FILE, relPath, "$anim_open"));
    }

    private List<StudioContextMenu.Entry> expCtxEntries() {
        List<StudioContextMenu.Entry> list = new ArrayList<>();
        boolean hasSel = !StudioSession.selectedExplorerPaths.isEmpty();
        boolean singleSel = StudioSession.selectedExplorerPaths.size() == 1;
        String only = singleSel ? StudioSession.selectedExplorerPath : null;
        if (only != null) {
            list.add(StudioContextMenu.Entry.item("open", Messages.get("studio.m.open"), "Enter",
                    StudioContextMenu.Icon.OPEN, StudioContextMenu.Tone.NORMAL));
            if (!expCtxTargetDir && only.toLowerCase(Locale.ROOT).endsWith(".json")) {
                var ctxKind = com.scriptcraft.client.geo.JsonModel3d.classifyExplorerPath(only, StudioSession.docs.get("@" + only));
                if (com.scriptcraft.client.geo.JsonModel3d.is3dModelKind(ctxKind)) {
                    list.add(StudioContextMenu.Entry.item("open_model", Messages.get("studio.exp.open_model"), "",
                            StudioContextMenu.Icon.MODEL_3D, StudioContextMenu.Tone.GREEN));
                }
                if (com.scriptcraft.client.geo.JsonModel3d.isPlayerAnimKind(ctxKind)) {
                    list.add(StudioContextMenu.Entry.item("open_anim", Messages.get("studio.exp.open_anim"), "",
                            StudioContextMenu.Icon.ANIM, StudioContextMenu.Tone.ACCENT));
                }
            }
            list.add(StudioContextMenu.Entry.sep());
        }
        if (hasSel) {
            list.add(StudioContextMenu.Entry.item("cut", Messages.get("studio.exp.cut"), "Ctrl+X",
                    StudioContextMenu.Icon.CUT, StudioContextMenu.Tone.NORMAL));
            list.add(StudioContextMenu.Entry.item("copy", Messages.get("studio.exp.copy"), "Ctrl+C",
                    StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.NORMAL));
        }
        if (!StudioSession.explorerClipPaths.isEmpty()) {
            list.add(StudioContextMenu.Entry.item("paste", Messages.get("studio.exp.paste"), "Ctrl+V",
                    StudioContextMenu.Icon.PASTE, StudioContextMenu.Tone.NORMAL));
        }
        if (hasSel || !StudioSession.explorerClipPaths.isEmpty()) {
            list.add(StudioContextMenu.Entry.sep());
        }
        String curDir = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
        String lockTarget = singleSel && only != null ? only : (!hasSel ? (curDir.isEmpty() ? "*" : curDir) : null);
        if (lockTarget != null && !lockTarget.isEmpty()) {
            boolean targetIsDir = "*".equals(lockTarget) || isExplorerPathDir(lockTarget);
            UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
            StudioExplorerPacket.LockInfo directLk = StudioSession.explorerLocks.get(lockTarget);
            StudioExplorerPacket.LockInfo inheritedLk = StudioSession.findLock(lockTarget);
            if (directLk != null) {
                boolean own = selfId != null && selfId.equals(directLk.ownerId());
                if (own || StudioSession.canAdminUnlock) {
                    list.add(StudioContextMenu.Entry.item("lock_toggle", Messages.get("studio.lock.config"), "",
                            StudioContextMenu.Icon.LOCK, StudioContextMenu.Tone.ACCENT));
                } else {
                    list.add(StudioContextMenu.Entry.item("lock_toggle", directLk.ownerName(), "",
                            StudioContextMenu.Icon.LOCK, StudioContextMenu.Tone.GOLD));
                }
            } else if (inheritedLk != null && (selfId == null || !selfId.equals(inheritedLk.ownerId()))) {
                if (StudioSession.canAdminUnlock) {
                    list.add(StudioContextMenu.Entry.item("lock_toggle",
                            Messages.get("studio.lock.config") + " [" + inheritedLk.ownerName() + "]", "",
                            StudioContextMenu.Icon.LOCK, StudioContextMenu.Tone.ACCENT));
                } else {
                    list.add(StudioContextMenu.Entry.item("lock_toggle", inheritedLk.ownerName(), "",
                            StudioContextMenu.Icon.LOCK, StudioContextMenu.Tone.GOLD));
                }
            } else {
                list.add(StudioContextMenu.Entry.item("lock_toggle",
                        Messages.get(targetIsDir ? "studio.lock.lock_folder" : "studio.lock.lock_file"), "",
                        StudioContextMenu.Icon.UNLOCK, StudioContextMenu.Tone.ACCENT));
            }
        }
        if (singleSel && only != null && com.scriptcraft.resources.ResourcePriorities.isEligibleExplorerPath(only)) {
            boolean ru = "ru".equals(Messages.language());
            int curPrio = StudioSession.directResourcePriority(only);
            list.add(StudioContextMenu.Entry.sep());
            list.add(StudioContextMenu.Entry.item("prio:100",
                    (ru ? "Приоритет: Критический (100)" : "Priority: Critical (100)") + (curPrio == 100 ? " ✓" : ""),
                    ru ? "Загрузка" : "Loading",
                    StudioContextMenu.Icon.PIN, StudioContextMenu.Tone.GOLD));
            list.add(StudioContextMenu.Entry.item("prio:50",
                    (ru ? "Приоритет: Высокий (50)" : "Priority: High (50)") + (curPrio == 50 ? " ✓" : ""), "",
                    StudioContextMenu.Icon.MOVE_UP, StudioContextMenu.Tone.ACCENT));
            list.add(StudioContextMenu.Entry.item("prio:10",
                    (ru ? "Приоритет: Средний (10)" : "Priority: Medium (10)") + (curPrio == 10 ? " ✓" : ""), "",
                    StudioContextMenu.Icon.MOVE_UP, StudioContextMenu.Tone.GREEN));
            list.add(StudioContextMenu.Entry.item("prio:custom",
                    ru ? "Приоритет: Своё число..." : "Priority: Custom number...",
                    curPrio > 0 ? ("#" + curPrio) : "",
                    StudioContextMenu.Icon.RENAME, StudioContextMenu.Tone.NORMAL));
            if (curPrio > 0) {
                list.add(StudioContextMenu.Entry.item("prio:0",
                        ru ? "Сбросить приоритет (0)" : "Clear priority (0)", "",
                        StudioContextMenu.Icon.DELETE, StudioContextMenu.Tone.NORMAL));
            }
        }
        if (singleSel && only != null) {
            list.add(StudioContextMenu.Entry.item("bookmark_toggle",
                    ClientUiSettings.isBookmarked(only) ? Messages.get("studio.bm.unpin") : Messages.get("studio.bm.pin"), "",
                    StudioContextMenu.Icon.PIN, StudioContextMenu.Tone.GOLD));
        } else if (hasSel) {
            list.add(StudioContextMenu.Entry.item("bookmark_toggle", Messages.get("studio.bm.pin"), "",
                    StudioContextMenu.Icon.PIN, StudioContextMenu.Tone.GOLD));
        } else {
            list.add(StudioContextMenu.Entry.item("bookmark_toggle",
                    ClientUiSettings.isBookmarked(curDir) ? Messages.get("studio.bm.unpin") : Messages.get("studio.bm.pin"), "",
                    StudioContextMenu.Icon.PIN, StudioContextMenu.Tone.GOLD));
        }
        if (hasSel && !curDir.isEmpty()) {
            list.add(StudioContextMenu.Entry.item("move_up", Messages.get("studio.exp.move_up"), "",
                    StudioContextMenu.Icon.MOVE_UP, StudioContextMenu.Tone.NORMAL));
        }
        if (singleSel) {
            list.add(StudioContextMenu.Entry.item("rename", Messages.get("studio.exp.rename"), "F2",
                    StudioContextMenu.Icon.RENAME, StudioContextMenu.Tone.NORMAL));
        }
        list.add(StudioContextMenu.Entry.item("mkdir", Messages.get("studio.exp.mkdir"), "",
                StudioContextMenu.Icon.NEW_FOLDER, StudioContextMenu.Tone.NORMAL));
        list.add(StudioContextMenu.Entry.item("select_all", Messages.get("studio.m.all"), "Ctrl+A",
                StudioContextMenu.Icon.SELECT_ALL, StudioContextMenu.Tone.NORMAL));
        if (hasSel) {
            list.add(StudioContextMenu.Entry.sep());
            list.add(StudioContextMenu.Entry.item("delete", Messages.get("studio.exp.delete"), "Del",
                    StudioContextMenu.Icon.DELETE, StudioContextMenu.Tone.DANGER));
        }
        return StudioContextMenu.normalize(list);
    }

    private void runExpCtx(String id) {
        switch (id) {
            case "open" -> {
                if (StudioSession.selectedExplorerPath != null) {
                    if (isExplorerPathDir(StudioSession.selectedExplorerPath)) {
                        toggleTreeFolder(StudioSession.selectedExplorerPath, StudioSession.selectedExplorerPath);
                        navigateDir(StudioSession.selectedExplorerPath, true);
                    } else {
                        openExplorerFile(StudioSession.selectedExplorerPath);
                    }
                }
            }
            case "open_model" -> {
                if (StudioSession.selectedExplorerPath != null) {
                    openExplorerFile(StudioSession.selectedExplorerPath);
                    ScriptDocument gd = StudioSession.docs.get("@" + StudioSession.selectedExplorerPath);
                    if (gd != null) gd.geoPreviewMode = true;
                }
            }
            case "open_anim" -> {
                if (StudioSession.selectedExplorerPath != null) {
                    openInAnimEditor(StudioSession.selectedExplorerPath);
                }
            }
            case "prio:100", "prio:50", "prio:10", "prio:0" -> {
                if (StudioSession.selectedExplorerPath != null) {
                    String val = id.substring("prio:".length());
                    ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                            StudioExplorerPacket.Kind.SET_RESOURCE_PRIORITY,
                            StudioSession.selectedExplorerPath, val));
                }
            }
            case "prio:custom" -> {
                if (StudioSession.selectedExplorerPath != null) {
                    naming = true;
                    namingMode = "res_prio";
                    renameTarget = StudioSession.selectedExplorerPath;
                    int cur = StudioSession.directResourcePriority(renameTarget);
                    nameField.setValue(cur > 0 ? Integer.toString(cur) : "100");
                }
            }
            case "lock_toggle" -> toggleLockSelectedOrCurrent();
            case "bookmark_toggle" -> {
                if (StudioSession.selectedExplorerPaths.size() == 1 && StudioSession.selectedExplorerPath != null) {
                    ClientUiSettings.toggleBookmark(StudioSession.selectedExplorerPath,
                            isExplorerPathDir(StudioSession.selectedExplorerPath));
                    if (ClientUiSettings.isBookmarked(StudioSession.selectedExplorerPath)) {
                        ClientUiSettings.setBookmarksOpen(true);
                    }
                } else if (!StudioSession.selectedExplorerPaths.isEmpty()) {
                    for (String p : StudioSession.selectedExplorerPaths) {
                        ClientUiSettings.addBookmark(p, isExplorerPathDir(p));
                    }
                    ClientUiSettings.setBookmarksOpen(true);
                } else {
                    String cur = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
                    ClientUiSettings.toggleBookmark(cur, true);
                    if (ClientUiSettings.isBookmarked(cur)) {
                        ClientUiSettings.setBookmarksOpen(true);
                    }
                }
            }
            case "cut" -> cutOrCopyExplorer(true);
            case "copy" -> cutOrCopyExplorer(false);
            case "paste" -> {
                String dst = (expCtxTarget != null && expCtxTargetDir)
                        ? expCtxTarget
                        : (StudioSession.explorerDir == null ? "" : StudioSession.explorerDir);
                pasteExplorerInto(dst);
            }
            case "move_up" -> {
                String cur = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
                if (!cur.isEmpty()) {
                    moveSelectedExplorerTo(parentOf(cur));
                }
            }
            case "rename" -> startRenameSelected();
            case "delete" -> promptDeleteSelectedExplorer();
            case "select_all" -> StudioSession.selectAllExplorer();
            case "mkdir" -> {
                if (!checkExplorerPerm(StudioSession.explorerDir == null ? "" : StudioSession.explorerDir, false, StudioExplorerPacket.PERM_EXPLORER)) {
                    return;
                }
                naming = true;
                namingMode = "mkdir";
                nameField.setValue("");
            }
            default -> {
            }
        }
    }

    private void renderExpCtxMenu(GuiGraphics g, int mx, int my) {
        List<StudioContextMenu.Entry> items = expCtxEntries();
        StudioContextMenu.Layout lay = StudioContextMenu.computeLayout(
                this.font, items, expCtxX, expCtxY, px, py + TITLE, px + pw, py + ph);
        StudioContextMenu.render(g, this.font, "exp_ctx", items, lay, expCtxOpenedAt, mx, my);
    }

    private void renderExplorerDragBadge(GuiGraphics g, int mx, int my) {
        int count = StudioSession.selectedExplorerPaths.size();
        ScriptDocument doc = script();
        boolean overEditor = doc != null && doc.loaded && !settings && hover(mx, my, editorX, editorY, editorW, editorH);
        String firstFile = null;
        for (String p : StudioSession.selectedExplorerPaths) {
            if (!isExplorerPathDir(p)) {
                firstFile = p;
                break;
            }
        }
        boolean smartDrop = overEditor && firstFile != null;
        String label;
        int accentCol = GOLD;
        int bgCol = 0xF0152033;
        if (smartDrop) {
            boolean guiImg = StudioSession.guiEditorMode && !doc.genericFile && !doc.isImage
                    && com.scriptcraft.studio.StudioExplorer.isImageName(firstFile);
            label = Messages.get(guiImg ? "studio.exp.smart_drop_gui" : "studio.exp.smart_drop_code");
            accentCol = GREEN;
            bgCol = 0xF0132A21;
        } else if (count == 1) {
            String p = StudioSession.selectedExplorerPaths.iterator().next();
            int sl = p.lastIndexOf('/');
            label = "↪ " + (sl < 0 ? p : p.substring(sl + 1));
        } else {
            label = "↪ " + count + " items";
        }
        int bw = this.font.width(label) + 12;
        int bx = Math.min(mx + 10, px + pw - bw - 4);
        int by = Math.max(py + TITLE, my - 8);
        g.fill(bx, by, bx + bw, by + 15, bgCol);
        border(g, bx, by, bw, 15, accentCol);
        g.drawString(this.font, label, bx + 6, by + 4, accentCol, false);
    }

    private boolean checkExplorerPerm(String rawPath, boolean checkDescendants, int requiredPerm) {
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo lk = checkDescendants
                ? StudioSession.findForeignDescendantLock(rawPath, selfId, requiredPerm)
                : StudioSession.findForeignLock(rawPath, selfId, requiredPerm);
        if (lk == null) {
            return true;
        }
        String label = (rawPath == null || rawPath.isEmpty()) ? "scriptcraft/" : rawPath;
        String key = switch (requiredPerm) {
            case StudioExplorerPacket.PERM_VIEW -> "studio.lock.view_denied";
            case StudioExplorerPacket.PERM_COPY -> "studio.lock.copy_denied";
            case StudioExplorerPacket.PERM_EXPLORER -> "studio.lock.explorer_denied";
            default -> "studio.lock.denied";
        };
        ClientToasts.push(requiredPerm == StudioExplorerPacket.PERM_EDIT
                ? Messages.toast(key, lk.ownerName())
                : Messages.toast(key, label, lk.ownerName()));
        return false;
    }

    private void cutOrCopyExplorer(boolean cut) {
        if (StudioSession.selectedExplorerPaths.isEmpty()) return;
        for (String p : StudioSession.selectedExplorerPaths) {
            if (!checkExplorerPerm(p, true, StudioExplorerPacket.PERM_EXPLORER)) {
                return;
            }
            if (!cut && (!checkExplorerPerm(p, true, StudioExplorerPacket.PERM_VIEW)
                    || !checkExplorerPerm(p, true, StudioExplorerPacket.PERM_COPY))) {
                return;
            }
        }
        StudioSession.explorerClipPaths.clear();
        StudioSession.explorerClipPaths.addAll(StudioSession.selectedExplorerPaths);
        StudioSession.explorerClipCut = cut;
        ClientToasts.push(Messages.toast(cut ? "studio.exp.cut_toast" : "studio.exp.copy_toast",
                StudioSession.explorerClipPaths.size()));
    }

    private void pasteExplorerInto(String dstDir) {
        if (StudioSession.explorerClipPaths.isEmpty()) return;
        String targetDir = dstDir == null ? "" : dstDir;
        if (!checkExplorerPerm(targetDir, false, StudioExplorerPacket.PERM_EXPLORER)) {
            return;
        }
        for (String p : StudioSession.explorerClipPaths) {
            if (!checkExplorerPerm(p, true, StudioExplorerPacket.PERM_EXPLORER)) {
                return;
            }
            if (!StudioSession.explorerClipCut && (!checkExplorerPerm(p, true, StudioExplorerPacket.PERM_VIEW)
                    || !checkExplorerPerm(p, true, StudioExplorerPacket.PERM_COPY))) {
                return;
            }
        }
        String payload = String.join("\n", StudioSession.explorerClipPaths);
        int count = StudioSession.explorerClipPaths.size();
        if (StudioSession.explorerClipCut) {
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.MOVE_BATCH, payload, targetDir));
            StudioSession.explorerClipPaths.clear();
            StudioSession.explorerClipCut = false;
            StudioSession.clearExplorerSelection();
            ClientToasts.push(Messages.toast("studio.exp.moved_toast", count));
        } else {
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.COPY_BATCH, payload, targetDir));
            ClientToasts.push(Messages.toast("studio.exp.copied_toast", count));
        }
    }

    private void moveSelectedExplorerTo(String dstDir) {
        if (StudioSession.selectedExplorerPaths.isEmpty()) return;
        String targetDir = dstDir == null ? "" : dstDir;
        if (!checkExplorerPerm(targetDir, false, StudioExplorerPacket.PERM_EXPLORER)) {
            return;
        }
        for (String p : StudioSession.selectedExplorerPaths) {
            if (!checkExplorerPerm(p, true, StudioExplorerPacket.PERM_EXPLORER)) {
                return;
            }
        }
        String payload = String.join("\n", StudioSession.selectedExplorerPaths);
        int count = StudioSession.selectedExplorerPaths.size();
        ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.MOVE_BATCH, payload, targetDir));
        StudioSession.clearExplorerSelection();
        ClientToasts.push(Messages.toast("studio.exp.moved_toast", count));
    }

    private void promptDeleteSelectedExplorer() {
        if (StudioSession.selectedExplorerPaths.isEmpty()) return;
        for (String p : StudioSession.selectedExplorerPaths) {
            if (!checkExplorerPerm(p, true, StudioExplorerPacket.PERM_EXPLORER)) {
                return;
            }
        }
        if (StudioSession.selectedExplorerPaths.size() == 1) {
            ask = "delete_exp";
            askName = StudioSession.selectedExplorerPaths.iterator().next();
        } else {
            ask = "delete_exp_many";
            askName = String.join("\n", StudioSession.selectedExplorerPaths);
        }
    }

    private boolean isExplorerPathDir(String fullPath) {
        if (fullPath == null || fullPath.isEmpty()) return true;
        if (!StudioSession.projectTree.isEmpty()) {
            return StudioSession.isTreeDir(fullPath);
        }
        String curDir = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
        for (StudioExplorerPacket.Entry e : StudioSession.explorerEntries) {
            String full = curDir.isEmpty() ? e.name() : curDir + "/" + e.name();
            if (full.equals(fullPath)) {
                return e.dir();
            }
        }
        return false;
    }

    private boolean handleExplorerHotkeys(int key, boolean ctrl, boolean shift, boolean alt) {
        if (alt && key == GLFW.GLFW_KEY_LEFT) {
            if (!StudioSession.dirBack.isEmpty()) {
                StudioSession.dirForward.push(StudioSession.explorerDir == null ? "" : StudioSession.explorerDir);
                navigateDir(StudioSession.dirBack.pop(), false);
            }
            return true;
        }
        if (alt && key == GLFW.GLFW_KEY_RIGHT) {
            if (!StudioSession.dirForward.isEmpty()) {
                StudioSession.dirBack.push(StudioSession.explorerDir == null ? "" : StudioSession.explorerDir);
                navigateDir(StudioSession.dirForward.pop(), false);
            }
            return true;
        }
        if ((alt && key == GLFW.GLFW_KEY_UP) || (!ctrl && !shift && key == GLFW.GLFW_KEY_BACKSPACE)) {
            String cur = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
            if (!cur.isEmpty()) {
                navigateDir(parentOf(cur), true);
            }
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_A) {
            StudioSession.selectAllExplorer();
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_X) {
            cutOrCopyExplorer(true);
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_C) {
            cutOrCopyExplorer(false);
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_V) {
            pasteExplorerInto(StudioSession.explorerDir);
            return true;
        }
        if (key == GLFW.GLFW_KEY_DELETE && !StudioSession.selectedExplorerPaths.isEmpty()) {
            promptDeleteSelectedExplorer();
            return true;
        }
        if (key == GLFW.GLFW_KEY_F2 && StudioSession.selectedExplorerPaths.size() == 1) {
            startRenameSelected();
            return true;
        }
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && StudioSession.selectedExplorerPath != null) {
            if (isExplorerPathDir(StudioSession.selectedExplorerPath)) {
                navigateDir(StudioSession.selectedExplorerPath, true);
            } else {
                openExplorerFile(StudioSession.selectedExplorerPath);
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            List<String> all = StudioSession.currentExplorerFullPaths();
            if (!all.isEmpty()) {
                int curIdx = StudioSession.selectedExplorerPath == null ? -1 : all.indexOf(StudioSession.selectedExplorerPath);
                int nextIdx = key == GLFW.GLFW_KEY_DOWN
                        ? Math.min(all.size() - 1, curIdx + 1)
                        : Math.max(0, curIdx <= 0 ? 0 : curIdx - 1);
                String target = all.get(nextIdx);
                if (shift) {
                    StudioSession.selectExplorerRange(target, false);
                } else {
                    StudioSession.selectSingleExplorer(target);
                }
            }
            return true;
        }
        return false;
    }

    private void startRenameSelected() {
        String sel = StudioSession.selectedExplorerPath;
        if (sel == null || sel.isEmpty()) return;
        if (!checkExplorerPerm(sel, true, StudioExplorerPacket.PERM_EXPLORER)) {
            return;
        }
        int slash = sel.lastIndexOf('/');
        renameTarget = sel;
        nameField.setValue(slash < 0 ? sel : sel.substring(slash + 1));
        nameField.selectAll();
        namingMode = "rename";
        naming = true;
    }

    private void save(ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage || doc.isAudio) {
            return;
        }
        try {
            if (StudioSession.guiEditorMode && !doc.genericFile && StudioUniversalEditor.isDirty()) {
                StudioUniversalEditor.applyToDocument(doc);
            }
            String fullText = doc.text();
            byte[] bytes = fullText.getBytes(StandardCharsets.UTF_8);
            if (doc.genericFile) {
                String rel = doc.name.startsWith("@") ? doc.name.substring(1) : doc.name;
                if (bytes.length > com.scriptcraft.studio.StudioExplorer.MAX_FILE_BYTES) {
                    ClientToasts.push(Messages.toast("studio.too_large", rel,
                            com.scriptcraft.studio.StudioExplorer.MAX_FILE_BYTES / (1024 * 1024)));
                    return;
                }
                StudioExplorerPacket.sendWriteFileToServer(rel, "", bytes);
                doc.saved = fullText;
                return;
            }
            if (bytes.length > com.scriptcraft.network.ScriptPayload.MAX_BYTES) {
                ClientToasts.push(Messages.toast("studio.too_large", doc.name,
                        com.scriptcraft.network.ScriptPayload.MAX_BYTES / (1024 * 1024)));
                return;
            }
            StudioSync.flushText(doc);
            ScriptDataPacket.Save.sendToServerChunked(doc.name, fullText, doc.revision, ClientUiSettings.autoReloadOnSave());
        } catch (Exception e) {
            ClientToasts.push(Messages.toast("studio.save_failed",
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private void saveAll() {
        for (ScriptDocument doc : StudioSession.docs.values()) {
            if (doc.dirty()) {
                save(doc);
            }
        }
    }

    private void reload(ScriptDocument doc) {
        if (doc == null) {
            ModNetwork.sendToServer(new LogRequestPacket());
            return;
        }
        if (doc.dirty()) {
            ClientToasts.push(Messages.toast("studio.unsaved"));
        } else {
            ModNetwork.sendToServer(new ScriptDataPacket.Read(doc.name));
        }
        ModNetwork.sendToServer(new ScriptReloadPacket(doc.name));
    }

    private void createScript() {
        String raw = nameField.value().strip();
        naming = false;
        nameField.setValue("");
        if (raw.isEmpty()) {
            return;
        }
        String dir = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
        if ("mkdir".equals(namingMode)) {
            String rel = dir.isEmpty() ? raw : dir + "/" + raw;
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.MKDIR, rel, ""));
            return;
        }
        if ("res_prio".equals(namingMode)) {
            int val = 0;
            try {
                val = Integer.parseInt(raw.strip());
            } catch (NumberFormatException ignored) {
                val = 0;
            }
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(
                    StudioExplorerPacket.Kind.SET_RESOURCE_PRIORITY,
                    renameTarget, Integer.toString(Math.max(0, Math.min(1000, val)))));
            return;
        }
        if ("rename".equals(namingMode)) {
            String parent = parentOf(renameTarget);
            String dst = parent.isEmpty() ? raw : parent + "/" + raw;
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.RENAME, renameTarget, dst));
            StudioSession.selectSingleExplorer(dst);
            return;
        }
        if (dir.equals("scripts") || dir.startsWith("scripts/")) {
            String file = raw.endsWith(".sc") ? raw : raw + ".sc";
            String sub = dir.equals("scripts") ? "" : dir.substring("scripts/".length()) + "/";
            String name = sub + file;
            String body = "# \n\non load:\n\t\n";
            ScriptDocument doc = StudioSession.openScript(name);
            doc.load(body);
            ScriptDataPacket.Save.sendToServerChunked(name, body, doc.revision);
            return;
        }
        String rel = dir.isEmpty() ? raw : dir + "/" + raw;
        StudioExplorerPacket.sendWriteFileToServer(rel, "", new byte[0]);
        openExplorerFile(rel);
    }

    private void placeJournalCaret(int mx, int my, boolean extend) {
        int line = journalHitLine(my);
        if (line < 0) {
            return;
        }
        JLine row = journalLines.get(line);
        int col = journalColumn(row, mx);
        if (!extend || selA < 0) {
            selA = line;
            selB = line;
            colA = col;
            colB = col;
        } else {
            selB = line;
            colB = col;
        }
    }

    private int journalHitLine(int my) {
        int best = -1;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < journalLines.size(); i++) {
            JLine line = journalLines.get(i);
            boolean inView = line.y + LINE_H > journalViewTop && line.y < journalViewBottom;
            if (!line.footer && !inView) {
                continue;
            }
            int dist = Math.abs(line.y + LINE_H / 2 - my);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    private int journalColumn(JLine line, int mx) {
        int best = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i <= line.text.length(); i++) {
            int dist = Math.abs(line.x + journalWidth(line.text, i, line.plain) - mx);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    private String journalSelection() {
        if (selA < 0 || selB < 0 || journalLines.isEmpty()) {
            return "";
        }
        int a = selA;
        int b = selB;
        int ca = colA;
        int cb = colB;
        if (a > b || (a == b && ca > cb)) {
            int swap = a;
            a = b;
            b = swap;
            swap = ca;
            ca = cb;
            cb = swap;
        }
        a = Math.max(0, Math.min(a, journalLines.size() - 1));
        b = Math.max(0, Math.min(b, journalLines.size() - 1));
        StringBuilder sb = new StringBuilder();
        for (int i = a; i <= b; i++) {
            String text = journalLines.get(i).text;
            int from = i == a ? Math.min(Math.max(ca, 0), text.length()) : 0;
            int to = i == b ? Math.min(Math.max(cb, from), text.length()) : text.length();
            if (i > a) {
                sb.append('\n');
            }
            sb.append(text, from, to);
        }
        return sb.toString();
    }

    private boolean hasJournalSelection() {
        return selA >= 0 && selB >= 0 && (selA != selB || colA != colB) && !journalLines.isEmpty();
    }

    private static boolean isSelectWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == ':' || c == '.';
    }

    private static int[] selectWordBounds(String text, int col) {
        if (text == null || text.isEmpty()) {
            return new int[]{0, 0};
        }
        int n = text.length();
        int pos = Math.max(0, Math.min(col, n - 1));
        if (col > 0 && col < n && !isSelectWordChar(text.charAt(col)) && isSelectWordChar(text.charAt(col - 1))) {
            pos = col - 1;
        }
        char ch = text.charAt(pos);
        if (isSelectWordChar(ch)) {
            int s = pos;
            int e = pos + 1;
            while (s > 0 && isSelectWordChar(text.charAt(s - 1))) s--;
            while (e < n && isSelectWordChar(text.charAt(e))) e++;
            return new int[]{s, e};
        }
        if (Character.isWhitespace(ch)) {
            int s = pos;
            int e = pos + 1;
            while (s > 0 && Character.isWhitespace(text.charAt(s - 1))) s--;
            while (e < n && Character.isWhitespace(text.charAt(e))) e++;
            return new int[]{s, e};
        }
        return new int[]{pos, Math.min(n, pos + 1)};
    }

    private void clearJournalSelection() {
        selA = -1;
        selB = -1;
        colA = 0;
        colB = 0;
    }

    private void selectAllJournal() {
        if (journalLines.isEmpty()) {
            return;
        }
        selA = 0;
        colA = 0;
        selB = journalLines.size() - 1;
        colB = journalLines.get(selB).text.length();
    }

    private void copyJournalKey() {
        String selected = journalSelection();
        if (!selected.isEmpty()) {
            copyJournalText(selected);
        } else {
            copyJournalText(currentDetailText());
        }
    }

    private void copyJournalText(String text) {
        if (text == null || text.isBlank() || this.minecraft == null) {
            return;
        }
        this.minecraft.keyboardHandler.setClipboard(text);
        ClientToasts.push(Messages.toast("studio.copied"));
    }

    private String currentDetailText() {
        if (historySel >= 0 && historySel < StudioSession.history.size()) {
            StudioSession.Note note = StudioSession.history.get(historySel);
            StringBuilder sb = new StringBuilder();
            if (note.title != null && !note.title.isBlank()) {
                sb.append(note.title);
            }
            if (note.body != null && !note.body.isBlank()) {
                if (!sb.isEmpty()) {
                    sb.append('\n');
                }
                sb.append(note.body);
            }
            return sb.toString();
        }
        if (StudioSession.issues.isEmpty()) {
            return "";
        }
        int index = Math.max(0, Math.min(journal, StudioSession.issues.size() - 1));
        return issueText(StudioSession.issues.get(index), true);
    }

    private String allIssuesText() {
        StringBuilder sb = new StringBuilder();
        for (ScriptLog.Issue issue : StudioSession.issues) {
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(issueText(issue, false));
        }
        return sb.toString();
    }

    private String issueText(ScriptLog.Issue issue, boolean withLine) {
        String where = issue.file() == null || issue.file().isEmpty() ? "—" : issue.file();
        if (issue.line() > 0) {
            where = where + ":" + issue.line();
        }
        StringBuilder sb = new StringBuilder(where).append(": ").append(issue.reason() == null ? "" : issue.reason());
        if (withLine) {
            ScriptLog.Slice slice = slice(issue.file());
            if (slice != null && issue.line() > 0) {
                int idx = issue.line() - slice.firstLine();
                if (idx >= 0 && idx < slice.lines().size()) {
                    sb.append('\n').append(slice.lines().get(idx));
                }
            }
        }
        return sb.toString();
    }

    private void copy(ScriptDocument doc) {
        if (doc == null) return;
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo viewLk = StudioSession.findDocForeignLock(doc, selfId, StudioExplorerPacket.PERM_VIEW);
        if (viewLk != null) {
            ClientToasts.push(Messages.toast("studio.lock.view_denied", StudioSession.docRelPath(doc), viewLk.ownerName()));
            return;
        }
        StudioExplorerPacket.LockInfo copyLk = StudioSession.findDocForeignLock(doc, selfId, StudioExplorerPacket.PERM_COPY);
        if (copyLk != null) {
            ClientToasts.push(Messages.toast("studio.lock.copy_denied", StudioSession.docRelPath(doc), copyLk.ownerName()));
            return;
        }
        String text = doc.selectedText();
        if (!text.isEmpty() && this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(text);
        }
    }

    private String clipboard() {
        if (this.minecraft == null) {
            return "";
        }
        String text = this.minecraft.keyboardHandler.getClipboard();
        return text == null ? "" : text;
    }

    private List<ScriptDocument> openEditableDocs() {
        List<ScriptDocument> list = new ArrayList<>();
        for (ScriptDocument d : StudioSession.docs.values()) {
            if (d != null && d.loaded && !d.isImage && !d.isAudio) {
                list.add(d);
            }
        }
        return list;
    }

    private void switchToTab(String tab) {
        if (tab == null) return;
        ScriptDocument prevDoc = script();
        if (prevDoc != null && !tab.equals(StudioSession.active)) {
            StudioUniversalEditor.flushIfDirty(prevDoc);
        }
        if (StudioSession.ANIMATOR.equals(StudioSession.active) && !StudioSession.ANIMATOR.equals(tab)) {
            StudioAnimEditor.onLeaveTab();
        }
        StudioSession.active = tab;
        if (StudioSession.PROFILER.equals(tab)) {
            lastProfFetchMs = 0L;
        } else if (StudioSession.ANIMATOR.equals(tab)) {
            StudioAnimEditor.requestServerFiles();
        } else if (!StudioSession.HOME.equals(tab) && !StudioSession.JOURNAL.equals(tab)) {
            StudioSession.lastScriptTab = tab;
        }
        settings = false;
    }

    private void applyTabHScrollFromMouse(int mx) {
        if (tabScrollMax <= 0f || tabHBarW <= 0) return;
        int travel = Math.max(1, tabHBarW - tabHThumbW);
        float frac = Math.max(0f, Math.min(1f, (mx - tabHGrab - tabHBarX) / (float) travel));
        tabScrollTarget = frac * tabScrollMax;
        tabScrollSmooth = tabScrollTarget;
    }

    private void applySidebarScrollFromMouse(int my) {
        if (sidebarMaxScroll <= 0 || sbScrollTrackH <= 0) return;
        int travel = Math.max(1, sbScrollTrackH - sbScrollThumbH);
        float frac = Math.max(0f, Math.min(1f, (my - sbScrollGrab - sbScrollTrackY) / (float) travel));
        sidebarScroll = Math.round(frac * sidebarMaxScroll);
    }

    private void findNext(ScriptDocument doc) {
        String find = findField.value();
        if (find.isEmpty()) {
            return;
        }
        if (StudioSession.optFindAllTabs) {
            List<ScriptDocument> all = openEditableDocs();
            if (all.isEmpty()) {
                ClientToasts.push(Messages.toast("studio.none"));
                return;
            }
            int curIdx = doc == null ? 0 : Math.max(0, all.indexOf(doc));
            // 1. Сначала ищем дальше в текущем файле
            if (doc != null) {
                List<int[]> curMatches = doc.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
                for (int[] m : curMatches) {
                    if (m[0] > doc.line || (m[0] == doc.line && m[1] >= doc.col)) {
                        doc.move(m[0], m[1], false);
                        doc.move(m[0], m[2], true);
                        return;
                    }
                }
            }
            // 2. Переходим по остальным открытым вкладкам по кругу (включая начало текущего файла в конце)
            for (int step = 1; step <= all.size(); step++) {
                ScriptDocument cand = all.get((curIdx + step) % all.size());
                List<int[]> cm = cand.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
                if (!cm.isEmpty()) {
                    if (cand != doc) switchToTab(cand.name);
                    int[] m = cm.get(0);
                    cand.move(m[0], m[1], false);
                    cand.move(m[0], m[2], true);
                    return;
                }
            }
            ClientToasts.push(Messages.toast("studio.none"));
            return;
        }
        if (doc == null) {
            return;
        }
        List<int[]> matches = doc.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
        if (matches.isEmpty()) {
            ClientToasts.push(Messages.toast("studio.none"));
            return;
        }
        int[] target = matches.get(0);
        for (int[] m : matches) {
            if (m[0] > doc.line || (m[0] == doc.line && m[1] >= doc.col)) {
                target = m;
                break;
            }
        }
        doc.move(target[0], target[1], false);
        doc.move(target[0], target[2], true);
    }

    private void findPrev(ScriptDocument doc) {
        String find = findField.value();
        if (find.isEmpty()) {
            return;
        }
        if (StudioSession.optFindAllTabs) {
            List<ScriptDocument> all = openEditableDocs();
            if (all.isEmpty()) {
                ClientToasts.push(Messages.toast("studio.none"));
                return;
            }
            int curIdx = doc == null ? 0 : Math.max(0, all.indexOf(doc));
            if (doc != null) {
                List<int[]> curMatches = doc.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
                int curLine = doc.anchorLine >= 0 ? Math.min(doc.anchorLine, doc.line) : doc.line;
                int curCol = doc.anchorLine >= 0 && doc.anchorLine == doc.line ? Math.min(doc.anchorCol, doc.col) : doc.col;
                for (int i = curMatches.size() - 1; i >= 0; i--) {
                    int[] m = curMatches.get(i);
                    if (m[0] < curLine || (m[0] == curLine && m[1] < curCol)) {
                        doc.move(m[0], m[1], false);
                        doc.move(m[0], m[2], true);
                        return;
                    }
                }
            }
            for (int step = 1; step <= all.size(); step++) {
                ScriptDocument cand = all.get((curIdx - step + all.size()) % all.size());
                List<int[]> cm = cand.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
                if (!cm.isEmpty()) {
                    if (cand != doc) switchToTab(cand.name);
                    int[] m = cm.get(cm.size() - 1);
                    cand.move(m[0], m[1], false);
                    cand.move(m[0], m[2], true);
                    return;
                }
            }
            ClientToasts.push(Messages.toast("studio.none"));
            return;
        }
        if (doc == null) {
            return;
        }
        List<int[]> matches = doc.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
        if (matches.isEmpty()) {
            ClientToasts.push(Messages.toast("studio.none"));
            return;
        }
        int curLine = doc.anchorLine >= 0 ? Math.min(doc.anchorLine, doc.line) : doc.line;
        int curCol = doc.anchorLine >= 0 && doc.anchorLine == doc.line ? Math.min(doc.anchorCol, doc.col) : doc.col;
        int[] target = matches.get(matches.size() - 1);
        for (int i = matches.size() - 1; i >= 0; i--) {
            int[] m = matches.get(i);
            if (m[0] < curLine || (m[0] == curLine && m[1] < curCol)) {
                target = m;
                break;
            }
        }
        doc.move(target[0], target[1], false);
        doc.move(target[0], target[2], true);
    }

    private void replaceOne(ScriptDocument doc) {
        String find = findField.value();
        String replace = replaceField.value();
        if (find.isEmpty()) {
            return;
        }
        if (doc == null && StudioSession.optFindAllTabs) {
            findNext(null);
            doc = script();
        }
        if (doc == null) return;
        if (doc.anchorLine >= 0 && !canModifyDocSpanLocally(doc, affectedFromLine(doc, 0), affectedToLine(doc, 0))) {
            return;
        }
        if (doc.replaceCurrent(find, replace, StudioSession.optMatchCase, StudioSession.optWholeWord)) {
            findNext(doc);
            return;
        }
        findNext(doc);
        doc = script();
        if (doc == null || !canModifyDocSpanLocally(doc, affectedFromLine(doc, 0), affectedToLine(doc, 0))) {
            return;
        }
        doc.replaceCurrent(find, replace, StudioSession.optMatchCase, StudioSession.optWholeWord);
    }

    private void replaceAll(ScriptDocument doc) {
        String find = findField.value();
        String replace = replaceField.value();
        if (find.isEmpty()) {
            return;
        }
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        if (StudioSession.optFindAllTabs) {
            int totalReplaced = 0;
            int touchedTabs = 0;
            int skippedLocked = 0;
            for (ScriptDocument d : openEditableDocs()) {
                if (StudioSession.findDocForeignLock(d, selfId, StudioExplorerPacket.PERM_EDIT) != null) {
                    skippedLocked++;
                    continue;
                }
                List<int[]> matches = d.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
                if (matches.isEmpty()) continue;
                boolean rangeBlocked = false;
                for (int[] m : matches) {
                    if (StudioSession.findForeignRangeLockInSpan(d, selfId, m[0], m[0]) != null) {
                        rangeBlocked = true;
                        break;
                    }
                }
                if (rangeBlocked) {
                    skippedLocked++;
                    continue;
                }
                int c = d.replaceAll(find, replace, StudioSession.optMatchCase, StudioSession.optWholeWord);
                if (c > 0) {
                    totalReplaced += c;
                    touchedTabs++;
                }
            }
            if (totalReplaced == 0) {
                ClientToasts.push(Messages.toast("studio.none"));
            } else {
                boolean isRu = "ru".equals(ClientUiSettings.language());
                String extra = skippedLocked > 0 ? (isRu ? " (пропущено заблок.: " + skippedLocked + ")" : " (skipped locked: " + skippedLocked + ")") : "";
                ClientToasts.push(isRu
                        ? "&aЗаменено " + totalReplaced + " совп. в " + touchedTabs + " вкл." + extra
                        : "&aReplaced " + totalReplaced + " matches across " + touchedTabs + " tabs" + extra);
            }
            return;
        }
        if (doc == null) {
            return;
        }
        List<int[]> matches = doc.findAllMatches(find, StudioSession.optMatchCase, StudioSession.optWholeWord);
        for (int[] m : matches) {
            StudioExplorerPacket.RangeLockInfo fk = StudioSession.findForeignRangeLockInSpan(doc, selfId, m[0], m[0]);
            if (fk != null) {
                ClientToasts.push(Messages.toast("studio.lock.range_denied", fk.startLine() + 1, fk.endLine() + 1, fk.ownerName()));
                return;
            }
        }
        int count = doc.replaceAll(find, replace, StudioSession.optMatchCase, StudioSession.optWholeWord);
        if (count == 0) {
            ClientToasts.push(Messages.toast("studio.none"));
        } else {
            ClientToasts.push(Messages.toast("studio.replaced", count));
        }
    }

    private int rowAtY(ScriptDocument doc, int my) {
        int rel = my - editorY - 2;
        int row = doc.scroll + (rel <= 0 ? 0 : rel / LINE_H);
        return Math.max(0, Math.min(doc.lines.size() - 1, row));
    }

    private int[] cursorPosAt(ScriptDocument doc, int mx, int my) {
        int row = rowAtY(doc, my);
        String line = doc.lines.get(row);
        int local = mx - editorX - gutterW() + doc.horiz;
        int col = 0;
        int best = Integer.MAX_VALUE;
        for (int i = 0; i <= line.length(); i++) {
            int dist = Math.abs(spanWidth(line, i) - local);
            if (dist > best) {
                break;
            }
            best = dist;
            col = i;
        }
        return new int[]{row, col};
    }

    private static int charClass(char c) {
        if (Character.isLetterOrDigit(c) || c == '_') return 1;
        if (Character.isWhitespace(c)) return 2;
        return 3;
    }

    private static int[] wordBoundsAt(String line, int col) {
        int len = line.length();
        if (len == 0) return new int[]{0, 0};
        int idx = Math.min(col, len - 1);
        if (col == len && col > 0) idx = col - 1;
        else if (col > 0 && charClass(line.charAt(idx)) != 1 && charClass(line.charAt(col - 1)) == 1) {
            idx = col - 1;
        }
        int cls = charClass(line.charAt(idx));
        int start = idx;
        while (start > 0 && charClass(line.charAt(start - 1)) == cls) start--;
        int end = idx + 1;
        while (end < len && charClass(line.charAt(end)) == cls) end++;
        return new int[]{start, end};
    }

    private static void selectLineRange(ScriptDocument doc, int r1, int r2) {
        int max = Math.max(0, doc.lines.size() - 1);
        r1 = Math.max(0, Math.min(max, r1));
        r2 = Math.max(0, Math.min(max, r2));
        doc.box = false;
        doc.followCaret = true;
        if (r1 <= r2) {
            doc.anchorLine = r1;
            doc.anchorCol = 0;
            doc.line = r2;
            doc.col = doc.lines.get(r2).length();
        } else {
            doc.anchorLine = r1;
            doc.anchorCol = doc.lines.get(r1).length();
            doc.line = r2;
            doc.col = 0;
        }
    }

    private void placeCursor(ScriptDocument doc, int mx, int my, boolean keep) {
        int[] pos = cursorPosAt(doc, mx, my);
        int row = pos[0];
        int col = pos[1];
        if (keep && (hasAltDown() || doc.box)) {
            doc.moveBox(row, col);
        } else {
            doc.move(row, col, keep);
        }
    }

    private void moveVScroll(ScriptDocument doc, int my) {
        int track = Math.max(1, vBarH - thumbH);
        int pos = Math.max(0, Math.min(track, my - vBarY - scrollGrab));
        doc.scroll = scrollMax == 0 ? 0 : Math.round(pos / (float) track * scrollMax);
        doc.followCaret = false;
    }

    private void moveHScroll(ScriptDocument doc, int mx) {
        int track = Math.max(1, hBarW - hThumbW);
        int pos = Math.max(0, Math.min(track, mx - hBarX - scrollGrab));
        doc.horiz = horizMax == 0 ? 0 : Math.round(pos / (float) track * horizMax);
        doc.followCaret = false;
    }

    private static final int[] PEER_COLORS = {
            0xFFE06C75, 0xFF61AFEF, 0xFF98C379, 0xFFE5C07B, 0xFFC678DD, 0xFF56B6C2
    };

    public static int peerColor(StudioLivePacket.Peer peer) {
        if (peer != null && peer.color() != 0) {
            return 0xFF000000 | peer.color();
        }
        return peerColor(peer == null ? "" : peer.name());
    }

    private static int peerColor(String name) {
        int index = (name == null ? 0 : name.hashCode() & 0x7fffffff) % PEER_COLORS.length;
        return PEER_COLORS[index];
    }

    private static String peerNames(List<StudioLivePacket.Peer> peers, UUID self, int line) {
        StringBuilder names = new StringBuilder();
        for (StudioLivePacket.Peer peer : peers) {
            if (peer.line() != line || (self != null && self.equals(peer.id()))) {
                continue;
            }
            if (!names.isEmpty()) {
                names.append(", ");
            }
            names.append(peer.name());
        }
        return names.isEmpty() ? null : names.toString();
    }

    /** Чужое выделение на одной строке: пара колонок или null. */
    private static int[] peerSpan(StudioLivePacket.Peer peer, int line, int length) {
        if (peer.anchorLine() < 0) {
            return null;
        }
        int fromLine = Math.min(peer.anchorLine(), peer.line());
        int toLine = Math.max(peer.anchorLine(), peer.line());
        if (line < fromLine || line > toLine) {
            return null;
        }
        int anchor = Math.max(0, peer.anchorCol());
        int caret = Math.max(0, peer.col());
        if (peer.box()) {
            int start = Math.min(anchor, caret);
            int end = Math.max(anchor, caret);
            if (start == end) {
                return null;
            }
            return new int[]{Math.min(start, length), Math.min(end, length)};
        }
        if (fromLine == toLine) {
            if (anchor == caret) {
                return null;
            }
            return new int[]{Math.min(Math.min(anchor, caret), length), Math.min(Math.max(anchor, caret), length)};
        }
        if (line == fromLine) {
            int start = peer.anchorLine() < peer.line() ? anchor : caret;
            return new int[]{Math.min(start, length), length};
        }
        if (line == toLine) {
            int end = peer.anchorLine() < peer.line() ? caret : anchor;
            return new int[]{0, Math.min(end, length)};
        }
        return new int[]{0, length};
    }

    private void blitHead(GuiGraphics g, UUID id, int x, int y, int size) {
        ResourceLocation skin = skinOf(id);
        g.blit(skin, x, y, size, size, 8, 8, 8, 8, 64, 64);
        g.blit(skin, x, y, size, size, 40, 8, 8, 8, 64, 64);
    }

    private ResourceLocation skinOf(UUID id) {
        if (this.minecraft.getConnection() != null) {
            PlayerInfo info = this.minecraft.getConnection().getPlayerInfo(id);
            if (info != null) {
                return info.getSkinLocation();
            }
        }
        return DefaultPlayerSkin.getDefaultSkin(id);
    }

    private int textX(String line, int col) {
        ScriptDocument doc = script();
        int horiz = doc == null ? 0 : doc.horiz;
        return editorX + gutterW() + spanWidth(line, col) - horiz;
    }

    /** Подкручивает строку вбок, чтобы каретка была в видимой части. */
    private void revealCaret(ScriptDocument doc, int textW) {
        String line = doc.lines.get(Math.max(0, Math.min(doc.lines.size() - 1, doc.line)));
        int caret = spanWidth(line, Math.min(doc.col, line.length()));
        if (caret < doc.horiz + 4) {
            doc.horiz = Math.max(0, caret - 8);
        } else if (caret > doc.horiz + textW - 8) {
            doc.horiz = Math.min(horizMax, Math.max(0, caret - textW + 16));
        }
    }

    private boolean canModifyDocLocally(ScriptDocument doc) {
        return canModifyDocSpanLocally(doc, affectedFromLine(doc, 0), affectedToLine(doc, 0));
    }

    private boolean canModifyDocSpanLocally(ScriptDocument doc, int fromLine, int toLine) {
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioExplorerPacket.LockInfo lk = StudioSession.findDocForeignLock(doc, selfId);
        if (lk != null) {
            ClientToasts.push(Messages.toast("studio.lock.denied", lk.ownerName()));
            return false;
        }
        StudioExplorerPacket.RangeLockInfo rlk = StudioSession.findForeignRangeLockInSpan(doc, selfId, fromLine, toLine);
        if (rlk != null) {
            ClientToasts.push(Messages.toast("studio.lock.range_denied", rlk.startLine() + 1, rlk.endLine() + 1, rlk.ownerName()));
            return false;
        }
        return true;
    }

    private int affectedFromLine(ScriptDocument doc, int dirHint) {
        if (doc == null) return 0;
        ScriptDocument.Range r = doc.range();
        if (r != null) return r.fromLine();
        if (dirHint < 0 && doc.col == 0 && doc.line > 0) return doc.line - 1;
        return doc.line;
    }

    private int affectedToLine(ScriptDocument doc, int dirHint) {
        if (doc == null) return 0;
        ScriptDocument.Range r = doc.range();
        if (r != null) return r.toLine();
        if (dirHint > 0 && doc.line + 1 < doc.lines.size() && doc.col >= doc.lines.get(doc.line).length()) {
            return doc.line + 1;
        }
        return doc.line;
    }

    private void shiftLocalRanges(ScriptDocument doc, int editLine, int delta, boolean atZero) {
        if (delta == 0) return;
        UUID selfId = this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        StudioSession.shiftLocalRangeLocks(doc, selfId, editLine, delta, atZero);
    }

    private void toolClick(int mx) {
        int x = px + 8;
        String[] ids = {"new", "open", "save", "saveall", "closetab", "delete", "", "cut", "copy", "paste", "", "undo", "redo", "", "find"};
        for (String id : ids) {
            if (id.isEmpty()) {
                x += 8;
                continue;
            }
            if (mx >= x && mx < x + 18) {
                runTool(id);
                return;
            }
            x += 20;
        }
    }

    private void runTool(String id) {
        ScriptDocument doc = script();
        switch (id) {
            case "new" -> {
                naming = true;
                namingMode = "file";
                nameField.setValue("");
            }
            case "open" -> {
                catalog = true;
                catalogOpenedAt = System.currentTimeMillis();
                ModNetwork.sendToServer(new ScriptListPacket.Request());
            }
            case "save" -> save(doc);
            case "saveall" -> saveAll();
            case "closetab" -> {
                if (doc != null) {
                    requestClose(doc.name);
                }
            }
            case "delete" -> {
                if (doc != null) {
                    ask = "delete";
                    askName = doc.name;
                }
            }
            case "cut" -> {
                if (doc != null && canModifyDocLocally(doc)) {
                    copy(doc);
                    doc.backspace();
                }
            }
            case "copy" -> {
                if (doc != null) {
                    copy(doc);
                }
            }
            case "paste" -> {
                if (doc != null && this.minecraft != null && canModifyDocLocally(doc)) {
                    doc.insert(clipboard());
                }
            }
            case "undo" -> {
                if (StudioSession.ANIMATOR.equals(StudioSession.active)) {
                    StudioAnimEditor.undo();
                } else if (doc != null && canModifyDocLocally(doc)) {
                    if (StudioVariablesEditor.isVisualActive(doc)) {
                        StudioVariablesEditor.undo();
                    } else if (StudioSession.guiEditorMode && !doc.genericFile && !doc.isImage) {
                        StudioUniversalEditor.undo(doc);
                    } else {
                        doc.undo();
                    }
                }
            }
            case "redo" -> {
                if (StudioSession.ANIMATOR.equals(StudioSession.active)) {
                    StudioAnimEditor.redo();
                } else if (doc != null && canModifyDocLocally(doc)) {
                    if (StudioVariablesEditor.isVisualActive(doc)) {
                        StudioVariablesEditor.redo();
                    } else if (StudioSession.guiEditorMode && !doc.genericFile && !doc.isImage) {
                        StudioUniversalEditor.redo(doc);
                    } else {
                        doc.redo();
                    }
                }
            }
            case "find" -> {
                if (StudioSession.toolPanelOpen) {
                    StudioSession.toolPanelOpen = false;
                    panelFocus = 0;
                } else {
                    openToolPanel(1);
                }
            }
            default -> {
            }
        }
    }

    private List<String> menuItems() {
        return switch (menu == null ? "" : menu) {
            case "file" -> List.of(Messages.get("studio.m.new"), Messages.get("studio.m.open"), Messages.get("studio.m.save"),
                    Messages.get("studio.m.save_all"), Messages.get("studio.m.delete"), Messages.get("studio.m.close"),
                    Messages.get("studio.m.exit"));
            case "edit" -> List.of(Messages.get("studio.m.undo"), Messages.get("studio.m.redo"), Messages.get("studio.m.cut"),
                    Messages.get("studio.m.copy"), Messages.get("studio.m.paste"), Messages.get("studio.m.all"),
                    Messages.get("studio.m.spaces_to_tabs"), Messages.get("studio.m.tabs_to_spaces"));
            case "search" -> List.of(Messages.get("studio.find_replace"));
            case "view" -> List.of(StudioSession.maximized ? Messages.get("studio.m.window") : Messages.get("studio.m.full"),
                    Messages.get("studio.journal"), Messages.get("studio.animator"),
                    Messages.get("studio.m.tools"), Messages.get("studio.m.gui_editor"));
            case "reload" -> {
                ScriptDocument cur = script();
                if (cur != null && !cur.genericFile && !cur.isImage) {
                    yield List.of(
                            Messages.get("studio.m.reload_current"),
                            Messages.get("studio.m.reload_scripts"),
                            Messages.get("studio.m.reload_resources"),
                            Messages.get("studio.m.reload_config"));
                }
                yield List.of(
                        Messages.get("studio.m.reload_scripts"),
                        Messages.get("studio.m.reload_resources"),
                        Messages.get("studio.m.reload_config"));
            }
            default -> List.of();
        };
    }

    private void runMenu(int index) {
        if (index < 0) {
            return;
        }
        switch (menu) {
            case "file" -> {
                if (index == 0) {
                    naming = true;
                    namingMode = "file";
                    nameField.setValue("");
                } else if (index == 1) {
                    catalog = true;
                    catalogOpenedAt = System.currentTimeMillis();
                    ModNetwork.sendToServer(new ScriptListPacket.Request());
                } else if (index == 2) {
                    save(script());
                } else if (index == 3) {
                    saveAll();
                } else if (index == 4 && script() != null) {
                    ask = "delete";
                    askName = script().name;
                } else if (index == 5 && script() != null) {
                    requestClose(script().name);
                } else if (index == 6) {
                    onClose();
                }
            }
            case "edit" -> {
                ScriptDocument doc = script();
                if (index == 5) {
                    if (doc != null) doc.selectAll();
                } else if (index == 6) {
                    if (doc != null) ClientToasts.push(Messages.toast("studio.converted_indent", doc.spacesToTabs()));
                } else if (index == 7) {
                    if (doc != null) ClientToasts.push(Messages.toast("studio.converted_indent", doc.tabsToSpaces()));
                } else {
                    runTool(switch (index) {
                        case 0 -> "undo";
                        case 1 -> "redo";
                        case 2 -> "cut";
                        case 3 -> "copy";
                        default -> "paste";
                    });
                }
            }
            case "search" -> {
                if (script() != null) {
                    openToolPanel(1);
                }
            }
            case "view" -> {
                if (index == 0) {
                    toggleMax();
                } else if (index == 1) {
                    if (StudioSession.ANIMATOR.equals(StudioSession.active)) StudioAnimEditor.onLeaveTab();
                    StudioSession.active = StudioSession.JOURNAL;
                } else if (index == 2) {
                    StudioSession.active = StudioSession.ANIMATOR;
                    StudioAnimEditor.requestServerFiles();
                } else if (index == 3 && script() != null) {
                    if (StudioSession.toolPanelOpen) {
                        StudioSession.toolPanelOpen = false;
                        panelFocus = 0;
                    } else {
                        openToolPanel(0);
                    }
                } else if (index == 4 && script() != null && !script().genericFile && !script().isImage) {
                    if (StudioSession.guiEditorMode) {
                        try {
            StudioUniversalEditor.flushIfDirty(script());
        } catch (Throwable t) {
            ScriptCraft.LOGGER.error("[ScriptCraft] Error flushing visual editor on close", t);
        }
                    }
                    StudioSession.guiEditorMode = !StudioSession.guiEditorMode;
                    if (StudioSession.guiEditorMode) {
                        StudioUniversalEditor.reloadFromDocument(script());
                    }
                }
            }
            case "reload" -> {
                ScriptDocument cur = script();
                boolean hasCur = cur != null && !cur.genericFile && !cur.isImage;
                int eff = hasCur ? index : index + 1;
                if (eff == 0 && cur != null) {
                    reload(cur);
                } else if (eff == 1) {
                    ModNetwork.sendToServer(new ScriptReloadPacket("$scripts"));
                } else if (eff == 2) {
                    StudioSession.resourcesDirty = false;
                    ModNetwork.sendToServer(new ScriptReloadPacket("$resources"));
                } else if (eff == 3) {
                    ModNetwork.sendToServer(new ScriptReloadPacket("$config"));
                }
            }
            default -> {
            }
        }
    }

    private int menuX() {
        int x = px + 6;
        String[] ids = {"file", "edit", "search", "view", "reload"};
        String[] labels = {Messages.get("studio.m.file"), Messages.get("studio.m.edit"), Messages.get("studio.m.search"),
                Messages.get("studio.m.view"), Messages.get("studio.m.reload")};
        for (int i = 0; i < ids.length; i++) {
            int w = this.font.width(labels[i]) + 12;
            if (ids[i].equals(menu)) {
                return x;
            }
            x += w;
        }
        return px + 6;
    }

    private String menuAt(int mx) {
        int x = px + 6;
        String[] ids = {"file", "edit", "search", "view", "reload"};
        String[] labels = {Messages.get("studio.m.file"), Messages.get("studio.m.edit"), Messages.get("studio.m.search"),
                Messages.get("studio.m.view"), Messages.get("studio.m.reload")};
        for (int i = 0; i < ids.length; i++) {
            int w = this.font.width(labels[i]) + 12;
            if (mx >= x && mx < x + w) {
                return ids[i];
            }
            x += w;
        }
        return null;
    }

    private String tabAt(int mx) {
        int x = titleTabsStartX();
        int limit = px + pw - 82;
        String home = hitTab(mx, x, Messages.get("studio.home"), false);
        x += tabWidth(Messages.get("studio.home"), false, false);
        if (home != null) {
            return StudioSession.HOME;
        }
        String journalLabel = Messages.get("studio.journal");
        if (!StudioSession.issues.isEmpty()) {
            journalLabel = journalLabel + " " + StudioSession.issues.size();
        }
        if (hitTab(mx, x, journalLabel, false) != null) {
            return StudioSession.JOURNAL;
        }
        x += tabWidth(journalLabel, false, false);
        String animLabel = Messages.get("studio.animator");
        if (hitTab(mx, x, animLabel, false) != null) {
            return StudioSession.ANIMATOR;
        }
        x += tabWidth(animLabel, false, false);
        if (ClientUiSettings.showProfiler()) {
            String profLabel = Messages.get("studio.profiler");
            if (hitTab(mx, x, profLabel, false) != null) {
                return StudioSession.PROFILER;
            }
            x += tabWidth(profLabel, false, false);
        }
        if (mx >= tabStripX && mx < tabStripX + tabStripW) {
            for (DocTabHit dh : docTabHits) {
                if (mx >= dh.x && mx < dh.x + dh.w) {
                    if (mx >= dh.x + dh.w - 12 && mx < dh.x + dh.w) {
                        return "x:" + dh.id;
                    }
                    return dh.id;
                }
            }
        }
        return null;
    }

    private String hitTab(int mx, int x, String label, boolean closable) {
        int w = tabWidth(label, closable, false);
        return mx >= x && mx < x + w ? label : null;
    }

    private int tabWidth(String label, boolean closable, boolean dirty) {
        return tabInner(label, closable, dirty) + 3;
    }

    private long lastJournalCodeClickAt;
    private int lastJournalCodeClickRow = -1;

    private void journalClick(int mx, int my, int button) {
        if (button == 0 && copyBtnY >= 0 && hover(mx, my, copyBtnX, copyBtnY, copyBtnW, 12)) {
            copyJournalKey();
            return;
        }
        if (button == 0 && copyAllX >= 0 && hover(mx, my, copyAllX, copyAllW > 0 ? copyBtnY : -1, copyAllW, 12)) {
            copyJournalText(allIssuesText());
            return;
        }
        if (button == 0 && openEdX >= 0 && openEdFile != null && !openEdFile.isEmpty()
                && hover(mx, my, openEdX, copyBtnY, openEdW, 12)) {
            openScriptAtLine(openEdFile, openEdLine);
            return;
        }
        long now = System.currentTimeMillis();
        if (journalTextX >= 0 && mx >= journalTextX && mx < journalTextX + journalTextW
                && my >= journalViewTop - 2 && my < journalY + journalH) {
            int hitIdx = journalHitLine(my);
            if (button == 1) {
                selCtxMode = 0;
                selCtxLineIdx = hitIdx;
                selCtxX = mx;
                selCtxY = my;
                selCtxOpenedAt = System.currentTimeMillis();
                selCtxOpen = true;
                return;
            }
            if (hitIdx >= 0 && hitIdx < journalLines.size()) {
                JLine jRow = journalLines.get(hitIdx);
                // Клик по номеру строки (gutter) выделяет всю строку целиком
                if (journalNumbers && !jRow.footer && mx < journalTextX + 35) {
                    selA = hitIdx;
                    selB = hitIdx;
                    colA = 0;
                    colB = jRow.text.length();
                    drag = Drag.JOURNAL;
                    return;
                }
                if (hasShiftDown() && selA >= 0) {
                    placeJournalCaret(mx, my, true);
                    drag = Drag.JOURNAL;
                    return;
                }
                if (hitIdx == journalLastClickLine && (now - journalLastClickAt) < 420L) {
                    journalClickCount = (journalClickCount % 3) + 1;
                } else {
                    journalClickCount = 1;
                }
                journalLastClickLine = hitIdx;
                journalLastClickAt = now;
                if (journalClickCount == 2) {
                    int c = journalColumn(jRow, mx);
                    int[] wb = selectWordBounds(jRow.text, c);
                    selA = hitIdx;
                    selB = hitIdx;
                    colA = wb[0];
                    colB = wb[1];
                    return;
                }
                if (journalClickCount == 3) {
                    selA = hitIdx;
                    selB = hitIdx;
                    colA = 0;
                    colB = jRow.text.length();
                    return;
                }
            }
            placeJournalCaret(mx, my, false);
            drag = Drag.JOURNAL;
            return;
        }
        if (mx < journalListX || mx >= journalListX + journalListW || my < journalY || my >= journalY + journalH) {
            return;
        }
        clearJournalSelection();
        for (JournalHit hit : journalHits) {
            if (my < hit.y || my >= hit.y + hit.h) {
                continue;
            }
            if (hit.kind == 0) {
                boolean dbl = button == 0 && lastJournalClickIdx == hit.index && (now - lastJournalClickAt) < 500L;
                lastJournalClickIdx = hit.index;
                lastJournalClickAt = now;
                historySel = -1;
                journal = hit.index;
                ScriptLog.Issue issue = StudioSession.issues.get(hit.index);
                if (button == 1) {
                    selCtxMode = 1;
                    selCtxLineIdx = -1;
                    selCtxX = mx;
                    selCtxY = my;
                    selCtxOpenedAt = System.currentTimeMillis();
                    selCtxOpen = true;
                    return;
                }
                if (dbl && !issue.file().isEmpty()) {
                    openScriptAtLine(issue.file(), issue.line());
                    return;
                }
                List<String> live = issue.file().isEmpty() ? null : StudioSession.liveLines(issue.file());
                int first = live != null && !live.isEmpty() ? 1 : (slice(issue.file()) == null ? 1 : slice(issue.file()).firstLine());
                if (issue.line() > 0) {
                    codeScroll = Math.max(0, (issue.line() - first) * LINE_H - 20);
                }
            } else {
                int histKey = -1000 - hit.index;
                boolean dbl = button == 0 && lastJournalClickIdx == histKey && (now - lastJournalClickAt) < 500L;
                lastJournalClickIdx = histKey;
                lastJournalClickAt = now;
                historySel = hit.index;
                StudioSession.Note note = StudioSession.history.get(hit.index);
                if (button == 1) {
                    selCtxMode = 1;
                    selCtxLineIdx = -1;
                    selCtxX = mx;
                    selCtxY = my;
                    selCtxOpenedAt = System.currentTimeMillis();
                    selCtxOpen = true;
                    return;
                }
                if (dbl && note.file != null && !note.file.isEmpty()) {
                    openScriptAtLine(note.file, note.line);
                    return;
                }
                if (note.line > 0) {
                    codeScroll = Math.max(0, (note.line - note.firstLine) * LINE_H - 20);
                } else {
                    codeScroll = 0;
                }
            }
            return;
        }
    }

    private void openScriptAtLine(String file, int line1Based) {
        if (file == null || file.isEmpty()) {
            return;
        }
        StudioSession.guiEditorMode = false;
        ScriptDocument doc;
        if (file.startsWith("@")) {
            openExplorerFile(file.substring(1));
            doc = StudioSession.docs.get(file);
        } else {
            openScript(file);
            doc = StudioSession.docs.get(file);
        }
        if (doc != null) {
            doc.geoPreviewMode = false;
            if (line1Based > 0) {
                doc.jumpToLine(line1Based);
            }
        }
    }

    private void settingsClick(int mx, int my) {
        if (hotkeysSb.mouseClicked(mx, my, 0, hotkeyScroll, v -> hotkeyScroll = v)) {
            return;
        }
        if (settingsLeftSb.mouseClicked(mx, my, 0, settingsLeftScroll, v -> settingsLeftScroll = v)) {
            return;
        }
        listeningBind = null;

        boolean inLeft = hover(mx, my, setLeftAreaX, setLeftAreaY, setLeftAreaW, setLeftAreaH);
        if (inLeft) {
            if (hover(mx, my, setScale75X, slider3Y - 15, 22, 13)) {
                ClientUiSettings.setStudioScale(0.75f);
                return;
            }
            if (hover(mx, my, setScale100X, slider3Y - 15, 26, 13)) {
                ClientUiSettings.setStudioScale(1.00f);
                return;
            }
            if (hover(mx, my, setScale125X, slider3Y - 15, 26, 13)) {
                ClientUiSettings.setStudioScale(1.25f);
                return;
            }
            if (hover(mx, my, sliderX, slider3Y - 5, 184, 14)) {
                slider = 3;
                applySlider(mx);
                return;
            }
            if (hover(mx, my, setKeySndX, setKeySndY, 240, 14)) {
                ClientUiSettings.setKeyboardSounds(!ClientUiSettings.keyboardSounds());
                if (ClientUiSettings.keyboardSounds()) StudioSoundFx.playType();
                return;
            }
            for (ThemeChipHit th : themeChipHits) {
                if (hover(mx, my, th.x, th.y, th.w, th.h)) {
                    if (th.preset == StudioTheme.Preset.CUSTOM && StudioTheme.activePreset() != StudioTheme.Preset.CUSTOM) {
                        ClientUiSettings.seedCustomFromPreset(StudioTheme.activePreset());
                    }
                    ClientUiSettings.setStudioTheme(th.preset.id);
                    syncThemeColors();
                    return;
                }
            }
            for (ThemeSlotHit sh : themeSlotHits) {
                if (hover(mx, my, sh.x, sh.y, sh.w, sh.h)) {
                    themeSelectedSlot = sh.slot;
                    return;
                }
            }
            if (themeRgbW > 0) {
                if (hover(mx, my, themeRgbX - 4, themeRgbR_Y - 4, themeRgbW + 8, 10)) {
                    slider = 10;
                    applySlider(mx);
                    return;
                }
                if (hover(mx, my, themeRgbX - 4, themeRgbG_Y - 4, themeRgbW + 8, 10)) {
                    slider = 11;
                    applySlider(mx);
                    return;
                }
                if (hover(mx, my, themeRgbX - 4, themeRgbB_Y - 4, themeRgbW + 8, 10)) {
                    slider = 12;
                    applySlider(mx);
                    return;
                }
            }
            if (hover(mx, my, keyBoxX, keyBoxY, 170, 14)) {
                listening = true;
                return;
            }
            listening = false;
            if (hover(mx, my, sliderX, slider1Y - 4, 180, 12)) {
                slider = 1;
                applySlider(mx);
                return;
            }
            if (hover(mx, my, sliderX, slider2Y - 4, 180, 12)) {
                slider = 2;
                applySlider(mx);
                return;
            }
            int y = slider2Y + 12 + 11;
            clickPlace(mx, my, sliderX, y, ClientUiSettings.Place.CHAT);
            clickPlace(mx, my, sliderX + 116, y, ClientUiSettings.Place.TOP_LEFT);
            clickPlace(mx, my, sliderX, y + 18, ClientUiSettings.Place.TOP_RIGHT);
            clickPlace(mx, my, sliderX + 116, y + 18, ClientUiSettings.Place.BOTTOM_RIGHT);

            if (hover(mx, my, setAcX, setAcY, 220, 14)) {
                ClientUiSettings.setAutocomplete(!ClientUiSettings.autocomplete());
                return;
            }
            if (hover(mx, my, setAutoX, setAutoY, 220, 14)) {
                ClientUiSettings.setAutoClose(!ClientUiSettings.autoClose());
                return;
            }
            if (hover(mx, my, setAutoReloadX, setAutoReloadY, 220, 14)) {
                ClientUiSettings.setAutoReloadOnSave(!ClientUiSettings.autoReloadOnSave());
                return;
            }
            if (hover(mx, my, setYellowLintX, setYellowLintY, 220, 14)) {
                ClientUiSettings.setYellowLinter(!ClientUiSettings.yellowLinter());
                return;
            }
            if (hover(mx, my, setSbLeftX, setSbY, 58, 15)) {
                ClientUiSettings.setSidebarRight(false);
                return;
            }
            if (hover(mx, my, setSbRightX, setSbY, 58, 15)) {
                ClientUiSettings.setSidebarRight(true);
                return;
            }
            if (hover(mx, my, setLangRuX, setLangY, 58, 15)) {
                ClientUiSettings.setLanguage("ru");
                return;
            }
            if (hover(mx, my, setLangEnX, setLangY, 58, 15)) {
                ClientUiSettings.setLanguage("en");
                return;
            }
            if (hover(mx, my, setProfX, setProfY, 220, 14)) {
                boolean next = !ClientUiSettings.showProfiler();
                ClientUiSettings.setShowProfiler(next);
                if (!next && StudioSession.PROFILER.equals(StudioSession.active)) {
                    StudioSession.active = StudioSession.HOME;
                }
                return;
            }
            int[] pal = ClientUiSettings.EDITOR_COLORS;
            for (int i = 0; i < pal.length; i++) {
                int sx = setColorX + i * 18;
                if (hover(mx, my, sx, setColorY, 15, 14)) {
                    ClientUiSettings.setEditorColor(pal[i]);
                    return;
                }
            }
        }
        listening = false;
        if (hover(mx, my, hkResetX, hkResetY, hkResetW, 14)) {
            ClientUiSettings.resetKeyBinds();
            return;
        }
        for (HotkeyHit hit : hotkeyHits) {
            if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                listeningBind = hit.id;
                return;
            }
        }
    }

    private void clickPlace(int mx, int my, int x, int y, ClientUiSettings.Place place) {
        if (hover(mx, my, x, y, 110, 16)) {
            ClientUiSettings.setPlace(place);
        }
    }

    private void applySlider(int mx) {
        if (slider >= 10 && slider <= 12) {
            float tc = Math.max(0f, Math.min(1f, (mx - themeRgbX) / (float) Math.max(1, themeRgbW)));
            int v = Math.round(tc * 255f);
            int cur = ClientUiSettings.customThemeSlot(themeSelectedSlot);
            int r = (cur >> 16) & 0xFF, gr = (cur >> 8) & 0xFF, b = cur & 0xFF;
            if (slider == 10) r = v;
            else if (slider == 11) gr = v;
            else b = v;
            ClientUiSettings.setCustomThemeSlot(themeSelectedSlot, (r << 16) | (gr << 8) | b);
            syncThemeColors();
            return;
        }
        float t = Math.max(0f, Math.min(1f, (mx - sliderX) / 172f));
        if (slider == 1) {
            ClientUiSettings.setSeconds(1.5f + t * 8.5f);
        } else if (slider == 2) {
            ClientUiSettings.setScale(0.7f + t * 0.8f);
        } else if (slider == 3) {
            // Шаг 5% от 20% до 200%, применяем при отпускании мыши чтобы ползунок не прыгал во время драга!
            float raw = 0.20f + t * 1.80f;
            pendingStudioScale = Math.max(0.20f, Math.min(2.00f, Math.round(raw * 20f) / 20f));
        }
    }

    private void toggleMax() {
        if (StudioSession.maximized) {
            StudioSession.maximized = false;
            StudioSession.minimized = false;
            if (!StudioSession.placed) {
                int vw = uiW();
                int vh = uiH();
                StudioSession.w = Math.min(800, Math.max(360, vw - 80));
                StudioSession.h = Math.min(480, Math.max(220, vh - 80));
                StudioSession.x = (vw - StudioSession.w) / 2;
                StudioSession.y = (vh - StudioSession.h) / 2;
                StudioSession.placed = true;
            }
        } else {
            StudioSession.maximized = true;
            StudioSession.minimized = false;
        }
    }

    private Drag edgeAt(int mx, int my) {
        if (StudioSession.maximized || StudioSession.minimized || !StudioSession.placed) {
            return Drag.NONE;
        }
        boolean left = Math.abs(mx - px) <= 4 && my >= py && my <= py + ph;
        boolean right = Math.abs(mx - (px + pw)) <= 4 && my >= py && my <= py + ph;
        boolean top = Math.abs(my - py) <= 4 && mx >= px && mx <= px + pw;
        boolean bottom = Math.abs(my - (py + ph)) <= 4 && mx >= px && mx <= px + pw;
        if (top && left) {
            return Drag.NW;
        }
        if (top && right) {
            return Drag.NE;
        }
        if (bottom && left) {
            return Drag.SW;
        }
        if (bottom && right) {
            return Drag.SE;
        }
        if (left) {
            return Drag.W;
        }
        if (right) {
            return Drag.E;
        }
        if (top) {
            return Drag.N;
        }
        if (bottom) {
            return Drag.S;
        }
        return Drag.NONE;
    }

    private ScriptLog.Slice slice(String file) {
        for (ScriptLog.Slice slice : StudioSession.slices) {
            if (slice.name().equals(file)) {
                return slice;
            }
        }
        return null;
    }

    private String shortName(String name) {
        String clean = name.startsWith("@") ? name.substring(1) : name;
        int slash = clean.lastIndexOf('/');
        String file = slash < 0 ? clean : clean.substring(slash + 1);
        return file.endsWith(".sc") ? file.substring(0, file.length() - 3) : file;
    }

    private String trim(String text, int width) {
        if (this.font.width(text) <= width) {
            return text;
        }
        return this.font.plainSubstrByWidth(text, Math.max(8, width - 8)) + "…";
    }

    private void requestClose(String name) {
        ScriptDocument doc = StudioSession.docs.get(name);
        if (doc != null && doc.dirty()) {
            ask = "close";
            askName = name;
            return;
        }
        dropTab(name);
    }

    private void confirmAsk() {
        if (askName == null) {
            ask = null;
            return;
        }
        if ("delete".equals(ask)) {
            ModNetwork.sendToServer(new ScriptDeletePacket(askName));
            dropTab(askName);
        } else if ("delete_exp".equals(ask)) {
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.DELETE, askName, ""));
            StudioSession.clearExplorerSelection();
        } else if ("delete_exp_many".equals(ask)) {
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.DELETE_BATCH, askName, ""));
            StudioSession.clearExplorerSelection();
        } else if ("close".equals(ask)) {
            dropTab(askName);
        }
        ask = null;
    }

    private void dropTab(String name) {
        StudioSync.leaveFile(name);
        StudioSession.docs.remove(name);
        if (name.equals(StudioSession.lastScriptTab)) {
            StudioSession.lastScriptTab = StudioSession.docs.keySet().stream().findFirst().orElse(null);
        }
        if (name.equals(StudioSession.active)) {
            StudioSession.active = StudioSession.HOME;
        }
    }

    private void renderLockModal(GuiGraphics g, int mx, int my) {
        if (lockModalPath == null) return;
        String displayTarget = "*".equals(lockModalPath) ? "scriptcraft/" : lockModalPath;
        int w = Math.min(pw - 24, 340);
        int h = 196;
        int x = px + (pw - w) / 2;
        int y = py + (ph - h) / 2;
        lockModalX = x;
        lockModalY = y;
        lockModalW = w;
        lockModalH = h;
        g.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x88000000);
        g.fill(x, y, x + w, y + h, 0xFF0E131D);
        border(g, x, y, w, h, GOLD);

        g.drawString(this.font, Messages.get("studio.lock.modal_title"), x + 12, y + 10, GOLD, false);
        String ownerSuffix = lockModalWasLocked && !lockModalOwnerName.isEmpty() ? "  •  " + lockModalOwnerName : "";
        g.drawString(this.font, trim("🔒 " + displayTarget + ownerSuffix, w - 24), x + 12, y + 23, MUTED, false);
        g.fill(x + 10, y + 35, x + w - 10, y + 36, EDGE);

        String[] titleKeys = {
                "studio.lock.perm_view",
                "studio.lock.perm_copy",
                "studio.lock.perm_explorer",
                "studio.lock.perm_edit"
        };
        String[] descKeys = {
                "studio.lock.perm_view_desc",
                "studio.lock.perm_copy_desc",
                "studio.lock.perm_explorer_desc",
                "studio.lock.perm_edit_desc"
        };
        int[] masks = {
                StudioExplorerPacket.PERM_VIEW,
                StudioExplorerPacket.PERM_COPY,
                StudioExplorerPacket.PERM_EXPLORER,
                StudioExplorerPacket.PERM_EDIT
        };
        int toggleW = 34;
        int toggleX = x + w - 14 - toggleW;
        int rowY = y + 42;
        for (int i = 0; i < 4; i++) {
            lockToggleY[i] = rowY;
            boolean on = (lockModalPerms & masks[i]) != 0;
            boolean hot = hover(mx, my, x + 8, rowY, w - 16, 26);
            g.fill(x + 10, rowY, x + w - 10, rowY + 25, hot ? 0xFF172030 : 0xFF121824);
            border(g, x + 10, rowY, w - 20, 25, on ? withAlpha(GREEN, 0.45f) : (hot ? EDGE_HOT : EDGE));

            String lbl = Messages.get(titleKeys[i]);
            String desc = Messages.get(descKeys[i]);
            g.drawString(this.font, trim(lbl, toggleX - x - 20), x + 16, rowY + 4, on ? TEXT : 0xFFCBD5E1, false);
            g.drawString(this.font, trim(desc, toggleX - x - 20), x + 16, rowY + 14, MUTED, false);

            // Тумблер ON/OFF справа
            int swY = rowY + 6;
            g.fill(toggleX, swY, toggleX + toggleW, swY + 13, on ? 0xFF184A32 : 0xFF2B1A20);
            border(g, toggleX, swY, toggleW, 13, on ? GREEN : 0xFFE55050);
            int knobX = on ? (toggleX + toggleW - 11) : (toggleX + 2);
            g.fill(knobX, swY + 2, knobX + 9, swY + 11, on ? GREEN : 0xFFFF8E96);
            String stTxt = on ? "ON" : "OFF";
            int stTxX = on ? (toggleX + 3) : (toggleX + 13);
            g.drawString(this.font, stTxt, stTxX, swY + 3, on ? 0xFFB8F5D4 : 0xFFFFC4C8, false);
            rowY += 29;
        }

        int btnY = y + h - 26;
        lockSaveY = btnY;
        lockUnlockY = btnY;
        lockCancelY = btnY;
        String saveLbl = lockModalWasLocked ? Messages.get("studio.ok") : Messages.get("studio.lock.lock");
        lockSaveW = Math.max(76, this.font.width(saveLbl) + 18);
        lockSaveX = x + 12;
        boolean saveHot = hover(mx, my, lockSaveX, lockSaveY, lockSaveW, 18);
        g.fill(lockSaveX, lockSaveY, lockSaveX + lockSaveW, lockSaveY + 18, saveHot ? 0xFF284838 : 0xFF1C3227);
        border(g, lockSaveX, lockSaveY, lockSaveW, 18, GREEN);
        g.drawString(this.font, saveLbl, lockSaveX + (lockSaveW - this.font.width(saveLbl)) / 2, lockSaveY + 5, 0xFFEAFBF1, false);

        if (lockModalWasLocked) {
            String unlLbl = Messages.get("studio.lock.unlock");
            lockUnlockW = Math.max(84, this.font.width(unlLbl) + 16);
            lockUnlockX = lockSaveX + lockSaveW + 8;
            boolean unlHot = hover(mx, my, lockUnlockX, lockUnlockY, lockUnlockW, 18);
            g.fill(lockUnlockX, lockUnlockY, lockUnlockX + lockUnlockW, lockUnlockY + 18, unlHot ? 0xFF4A2528 : 0xFF331B1E);
            border(g, lockUnlockX, lockUnlockY, lockUnlockW, 18, RED);
            g.drawString(this.font, unlLbl, lockUnlockX + (lockUnlockW - this.font.width(unlLbl)) / 2, lockUnlockY + 5, 0xFFFFD0D4, false);
        } else {
            lockUnlockW = 0;
        }

        String cancelLbl = Messages.get("studio.ask.no");
        lockCancelW = Math.max(58, this.font.width(cancelLbl) + 16);
        lockCancelX = x + w - 12 - lockCancelW;
        boolean canHot = hover(mx, my, lockCancelX, lockCancelY, lockCancelW, 18);
        g.fill(lockCancelX, lockCancelY, lockCancelX + lockCancelW, lockCancelY + 18, canHot ? 0xFF252D3D : 0xFF191F2C);
        border(g, lockCancelX, lockCancelY, lockCancelW, 18, EDGE_HOT);
        g.drawString(this.font, cancelLbl, lockCancelX + (lockCancelW - this.font.width(cancelLbl)) / 2, lockCancelY + 5, TEXT, false);
    }

    private void renderAsk(GuiGraphics g, int mx, int my) {
        String text;
        if ("delete_exp_many".equals(ask)) {
            int cnt = askName == null || askName.isEmpty() ? 0 : askName.split("\n").length;
            text = Messages.get("studio.exp.ask_delete_many", cnt);
        } else {
            String key = "delete".equals(ask) ? "studio.ask.delete"
                    : ("delete_exp".equals(ask) ? "studio.exp.ask_delete" : "studio.ask.close");
            text = Messages.get(key, askName);
        }
        int w = Math.max(216, this.font.width(text) + 28);
        int x = px + (pw - w) / 2;
        int y = py + ph / 2 - 28;
        g.fill(x + 3, y + 3, x + w + 3, y + 55, 0x88000000);
        g.fill(x, y, x + w, y + 52, 0xFF10151E);
        border(g, x, y, w, 52, GOLD);
        g.drawString(this.font, text, x + 12, y + 8, TEXT, false);
        askYesX = x + 12;
        askNoX = x + 70;
        askY = y + 28;
        g.fill(askYesX, askY, askYesX + 48, askY + 16, hover(mx, my, askYesX, askY, 48, 16) ? 0xFF3A4A30 : 0xFF243028);
        g.fill(askNoX, askY, askNoX + 48, askY + 16, hover(mx, my, askNoX, askY, 48, 16) ? 0xFF4A3030 : 0xFF2A2224);
        String yes = Messages.get("studio.ask.yes");
        String no = Messages.get("studio.ask.no");
        g.drawString(this.font, yes, askYesX + (48 - this.font.width(yes)) / 2, askY + 4, TEXT, false);
        g.drawString(this.font, no, askNoX + (48 - this.font.width(no)) / 2, askY + 4, TEXT, false);
    }

    private void drawPencil(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 1, y + 6, x + 6, y + 8, color);
        g.fill(x + 4, y + 1, x + 6, y + 6, color);
        g.fill(x + 5, y, x + 7, y + 2, color);
    }

    private int spanWidth(String line, int count) {
        return ScriptColors.width(this.font, line, count, StudioSession.optQuoteColors);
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

    /** Пиксельная шестерёнка 10×10 без искажений от поворота на 45°. */
    private static void drawGear(GuiGraphics g, int x, int y, int color, int holeBg) {
        // Кольцо
        g.fill(x + 2, y + 2, x + 8, y + 8, color);
        // Кардинальные зубцы
        g.fill(x + 4, y, x + 6, y + 2, color);
        g.fill(x + 4, y + 8, x + 6, y + 10, color);
        g.fill(x, y + 4, x + 2, y + 6, color);
        g.fill(x + 8, y + 4, x + 10, y + 6, color);
        // Диагональные зубцы
        g.fill(x + 1, y + 1, x + 3, y + 3, color);
        g.fill(x + 7, y + 1, x + 9, y + 3, color);
        g.fill(x + 1, y + 7, x + 3, y + 9, color);
        g.fill(x + 7, y + 7, x + 9, y + 9, color);
        // Внутреннее отверстие
        g.fill(x + 4, y + 4, x + 6, y + 6, holeBg);
    }

    // ------------------------------------------------------------------ Профайлер и история версий

    private int setProfX, setProfY;
    private int histBtnX = -1000, histBtnY, histBtnW;
    private int guiBtnX = -1000, guiBtnY, guiBtnW;
    private long lastProfFetchMs;
    private int profScroll, profMaxScroll;
    private int profToggleX, profToggleY, profToggleW;
    private int profResetX, profResetY, profResetW;
    private final List<ProfRowHit> profHits = new ArrayList<>();
    private final int[] profSortX = new int[4];
    private int profSortY;

    private record ProfRowHit(int x, int y, int w, int h, String script) {
    }

    private int histModalX, histModalY, histModalW, histModalH, histSplitX;
    private int histCloseX, histCloseY;
    private int histRestoreX, histRestoreY, histRestoreW;
    private int histDeleteX, histDeleteY, histDeleteW;
    private int histCopyX = -1000, histCopyY, histCopyW;
    private int histCopyAllX = -1000, histCopyAllW;
    private int histCodeX, histCodeY, histCodeW, histCodeH, histTextStartX;
    private int histListScroll, histListMax, histPreviewScroll, histPreviewMax;
    private int histScrollX, histMaxScrollX;
    private int histSelA = -1, histSelB = -1, histColA, histColB;
    private String[] histPreviewLines = new String[0];
    private String histLastPreviewRef = "";
    private int histClickCount;
    private int histLastClickLine = -1;
    private long histLastClickAt;
    private final List<HistEntryHit> histHits = new ArrayList<>();

    private record HistEntryHit(int x, int y, int w, int h, String id) {
    }

    private static void drawProfCard(GuiGraphics g, int x, int y, int w, int h, int r, int bg, int brd) {
        if (w <= 0 || h <= 0) return;
        ElementRenderer.fillRoundedSolid(g, x, y, w, h, r, bg);
        if (brd != 0) {
            ElementRenderer.drawRoundedBorder(g, x, y, w, h, r, 1, brd);
        }
    }

    private void drawScaledText(GuiGraphics g, String text, int x, int y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0f);
        g.pose().scale(scale, scale, 1f);
        g.drawString(this.font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    private static String formatUptime(long totalSec) {
        long s = Math.max(0L, totalSec);
        long h = s / 3600L;
        long m = (s % 3600L) / 60L;
        long sec = s % 60L;
        if (h > 0) {
            return String.format(java.util.Locale.ROOT, "%dh %02dm %02ds", h, m, sec);
        }
        return String.format(java.util.Locale.ROOT, "%02dm %02ds", m, sec);
    }

    private void renderProfiler(GuiGraphics g, int mx, int my) {
        long now = System.currentTimeMillis();
        if (now - lastProfFetchMs >= 1000L && this.minecraft != null && this.minecraft.getConnection() != null) {
            lastProfFetchMs = now;
            ModNetwork.sendToServer(new com.scriptcraft.network.ProfilerPacket.Request(com.scriptcraft.network.ProfilerPacket.FETCH));
        }
        int pad = 10;
        int x0 = px + pad;
        int y0 = py + TITLE + MENU_H + 8;
        int w = pw - pad * 2;
        int h = ph - TITLE - MENU_H - 16;
        if (w < 120 || h < 80) {
            return;
        }

        com.scriptcraft.network.ProfilerPacket.Data data = StudioSession.profilerData;
        com.scriptcraft.script.ScriptProfiler.ServerMetrics m = (data != null && data.metrics() != null)
                ? data.metrics()
                : com.scriptcraft.script.ScriptProfiler.ServerMetrics.empty();
        boolean srvOn = data == null || data.enabled();
        float mspt = data != null ? data.serverMspt() : 0f;
        float scMs = data != null ? data.scriptTickMs() : 0f;
        float tps = data != null ? m.tps() : 20.0f;
        int handlersCount = data != null ? data.rows().size() : 0;

        // =====================================================================
        // 1. ВЕРХНИЙ РЯД: 4 СВОДНЫЕ BENTO-КАРТОЧКИ (TPS, СКРИПТЫ, RAM, АКТИВНЫЕ)
        // =====================================================================
        int cardGap = 8;
        int topH = h >= 250 ? 50 : 42;
        int cw = (w - cardGap * 3) / 4;

        // Карточка 1: TPS и общая нагрузка тика (MSPT)
        int c1x = x0;
        int tpsCol = mspt > 45f ? RED : (mspt > 30f ? GOLD : GREEN);
        drawProfCard(g, c1x, y0, cw, topH, 4, SURFACE, EDGE);
        g.drawString(this.font, trim(Messages.get("studio.prof.card.tps"), cw - 12), c1x + 7, y0 + 5, MUTED, false);
        String tpsVal = String.format(java.util.Locale.ROOT, "%.1f TPS · %.1f ms", tps, mspt);
        drawScaledText(g, trim(tpsVal, Math.max(20, (int) ((cw - 14) / 1.15f))), c1x + 7, y0 + 17, 1.15f, tpsCol);
        float msptPct = Math.min(100f, (mspt / 50.0f) * 100.0f);
        if (topH >= 48) {
            g.drawString(this.font, trim(String.format(java.util.Locale.ROOT, Messages.get("studio.prof.card.tps_sub"), msptPct), cw - 14),
                    c1x + 7, y0 + 31, TEXT, false);
            int bw1 = Math.max(8, cw - 14);
            ElementRenderer.fillRoundedSolid(g, c1x + 7, y0 + topH - 6, bw1, 3, 1, ROW);
            int fill1 = Math.round(bw1 * Math.min(1f, mspt / 50f));
            if (fill1 > 0) ElementRenderer.fillRoundedSolid(g, c1x + 7, y0 + topH - 6, fill1, 3, 1, tpsCol);
        }

        // Карточка 2: Нагрузка скриптов ScriptCraft
        int c2x = c1x + cw + cardGap;
        int scCol = scMs > 10f ? RED : (scMs > 2f ? GOLD : 0xFF38BDF8);
        drawProfCard(g, c2x, y0, cw, topH, 4, SURFACE, EDGE);
        g.drawString(this.font, trim(Messages.get("studio.prof.card.scripts"), cw - 12), c2x + 7, y0 + 5, MUTED, false);
        String scVal = String.format(java.util.Locale.ROOT, "%.3f ms/t", scMs);
        drawScaledText(g, trim(scVal, Math.max(20, (int) ((cw - 14) / 1.15f))), c2x + 7, y0 + 17, 1.15f, scCol);
        if (topH >= 48) {
            float scPct = Math.min(100f, (scMs / 50.0f) * 100.0f);
            g.drawString(this.font, trim(String.format(java.util.Locale.ROOT, Messages.get("studio.prof.card.scripts_sub"), scPct, handlersCount), cw - 14),
                    c2x + 7, y0 + 31, TEXT, false);
            int bw2 = Math.max(8, cw - 14);
            ElementRenderer.fillRoundedSolid(g, c2x + 7, y0 + topH - 6, bw2, 3, 1, ROW);
            int fill2 = Math.round(bw2 * Math.min(1f, scMs / 10f));
            if (fill2 > 0) ElementRenderer.fillRoundedSolid(g, c2x + 7, y0 + topH - 6, fill2, 3, 1, scCol);
        }

        // Карточка 3: Память JVM (RAM)
        int c3x = c2x + cw + cardGap;
        float ramRatio = m.ramMaxMb() > 0 ? (float) m.ramUsedMb() / (float) m.ramMaxMb() : 0f;
        int ramCol = ramRatio > 0.85f ? RED : (ramRatio > 0.68f ? GOLD : ACCENT);
        drawProfCard(g, c3x, y0, cw, topH, 4, SURFACE, EDGE);
        g.drawString(this.font, trim(Messages.get("studio.prof.card.ram"), cw - 12), c3x + 7, y0 + 5, MUTED, false);
        String ramVal = m.ramMaxMb() > 0 ? (m.ramUsedMb() + " / " + m.ramMaxMb() + " MB") : "—";
        drawScaledText(g, trim(ramVal, Math.max(20, (int) ((cw - 14) / 1.15f))), c3x + 7, y0 + 17, 1.15f, ramCol);
        if (topH >= 48) {
            int freePct = Math.max(0, Math.round((1f - ramRatio) * 100f));
            g.drawString(this.font, trim(String.format(java.util.Locale.ROOT, Messages.get("studio.prof.card.ram_sub"), m.ramAllocMb(), freePct), cw - 14),
                    c3x + 7, y0 + 31, TEXT, false);
            int bw3 = Math.max(8, cw - 14);
            ElementRenderer.fillRoundedSolid(g, c3x + 7, y0 + topH - 6, bw3, 3, 1, ROW);
            int fill3 = Math.round(bw3 * Math.min(1f, ramRatio));
            if (fill3 > 0) ElementRenderer.fillRoundedSolid(g, c3x + 7, y0 + topH - 6, fill3, 3, 1, ramCol);
        }

        // Карточка 4: Активные скрипты, команды и переменные
        int c4x = c3x + cw + cardGap;
        int c4w = x0 + w - c4x;
        drawProfCard(g, c4x, y0, c4w, topH, 4, SURFACE, EDGE);
        g.drawString(this.font, trim(Messages.get("studio.prof.card.active"), c4w - 12), c4x + 7, y0 + 5, MUTED, false);
        String actVal = String.format(java.util.Locale.ROOT, Messages.get("studio.prof.card.active_val"), m.activeScripts());
        drawScaledText(g, trim(actVal, Math.max(20, (int) ((c4w - 14) / 1.15f))), c4x + 7, y0 + 17, 1.15f, GOLD);
        if (topH >= 48) {
            String sub4 = String.format(java.util.Locale.ROOT, Messages.get("studio.prof.card.active_sub"),
                    m.disabledScripts(), m.commandsCount(), m.variablesCount());
            g.drawString(this.font, trim(sub4, c4w - 14), c4x + 7, y0 + 31, TEXT, false);
            int bw4 = Math.max(8, c4w - 14);
            int totSc = Math.max(1, m.activeScripts() + m.disabledScripts());
            ElementRenderer.fillRoundedSolid(g, c4x + 7, y0 + topH - 6, bw4, 3, 1, ROW);
            int fill4 = Math.round(bw4 * ((float) m.activeScripts() / totSc));
            if (fill4 > 0) ElementRenderer.fillRoundedSolid(g, c4x + 7, y0 + topH - 6, fill4, 3, 1, GOLD);
        }

        // =====================================================================
        // 2. ОСНОВНАЯ ПАНЕЛЬ: СЛЕВА СКРИПТЫ, СПРАВА ТЕХ. ХАРАКТЕРИСТИКИ СЕРВЕРА
        // =====================================================================
        int mainY = y0 + topH + 8;
        int mainH = Math.max(60, h - topH - 8);
        boolean twoCols = w >= 500;
        int leftW = twoCols ? Math.round((w - cardGap) * 0.59f) : w;
        int rightX = x0 + leftW + cardGap;
        int rightW = x0 + w - rightX;

        // --- Левый блок: Профайлер скриптов в реальном времени ---
        drawProfCard(g, x0, mainY, leftW, mainH, 4, SURFACE, EDGE);
        g.drawString(this.font, trim(Messages.get("studio.prof.panel.scripts"), Math.max(60, leftW - 190)),
                x0 + 9, mainY + 7, GOLD, false);

        String togLbl = Messages.get(srvOn ? "studio.profiler.on" : "studio.profiler.off");
        profToggleW = this.font.width(togLbl) + 12;
        profToggleX = x0 + leftW - profToggleW - 8;
        profToggleY = mainY + 5;
        boolean togHot = hover(mx, my, profToggleX, profToggleY, profToggleW, 15);
        drawProfCard(g, profToggleX, profToggleY, profToggleW, 15, 3,
                srvOn ? (togHot ? 0xFF234738 : 0xFF183429) : (togHot ? 0xFF4A232B : 0xFF381B22),
                srvOn ? GREEN : RED);
        g.drawString(this.font, togLbl, profToggleX + 6, profToggleY + 4, srvOn ? GREEN : 0xFFFCA5A5, false);

        String rstLbl = Messages.get("studio.profiler.reset");
        profResetW = this.font.width(rstLbl) + 12;
        profResetX = profToggleX - profResetW - 5;
        profResetY = mainY + 5;
        boolean rstHot = hover(mx, my, profResetX, profResetY, profResetW, 15);
        drawProfCard(g, profResetX, profResetY, profResetW, 15, 3, rstHot ? ROW_HOT : ROW, rstHot ? ACCENT : EDGE);
        g.drawString(this.font, rstLbl, profResetX + 6, profResetY + 4, rstHot ? GOLD : TEXT, false);

        // Полоса сортировки
        int sortBarY = mainY + 23;
        g.fill(x0 + 6, sortBarY + 14, x0 + leftW - 6, sortBarY + 15, EDGE);
        profSortY = sortBarY;
        String[] sortLabels = {"ms/s", "avg ms", "max ms", "calls"};
        int sx = x0 + 8;
        for (int i = 0; i < 4; i++) {
            boolean active = StudioSession.profilerSort == i;
            String sl = active ? "▾ " + sortLabels[i] : sortLabels[i];
            int sw = this.font.width(sl) + 10;
            profSortX[i] = sx;
            boolean sHot = hover(mx, my, sx, sortBarY, sw, 13);
            if (active || sHot) {
                drawProfCard(g, sx, sortBarY, sw, 13, 3, active ? 0xFF233248 : ROW, active ? GOLD : EDGE_HOT);
            }
            g.drawString(this.font, sl, sx + 5, sortBarY + 3, active ? GOLD : (sHot ? TEXT : MUTED), false);
            sx += sw + 4;
        }

        profHits.clear();
        int bodyY = sortBarY + 18;
        int bodyH = Math.max(16, mainY + mainH - bodyY - 6);
        if (data == null || data.rows().isEmpty()) {
            String msg = Messages.get(srvOn ? "studio.profiler.empty" : "studio.profiler.disabled");
            g.drawCenteredString(this.font, msg, x0 + leftW / 2, bodyY + bodyH / 2 - 4, MUTED);
            profMaxScroll = 0;
            profScroll = 0;
        } else {
            List<com.scriptcraft.network.ProfilerPacket.Row> rows = new ArrayList<>(data.rows());
            rows.sort((a, b) -> switch (StudioSession.profilerSort) {
                case 1 -> Float.compare(b.avgMs(), a.avgMs());
                case 2 -> Float.compare(b.maxMs(), a.maxMs());
                case 3 -> Long.compare(b.calls(), a.calls());
                default -> Float.compare(b.recentMsPerSec(), a.recentMsPerSec());
            });

            float topMetric = 0.05f;
            for (var r : rows) {
                float v = switch (StudioSession.profilerSort) {
                    case 1 -> r.avgMs();
                    case 2 -> r.maxMs();
                    case 3 -> (float) r.calls();
                    default -> Math.max(r.recentMsPerSec(), r.avgMs());
                };
                if (v > topMetric) topMetric = v;
            }

            int cardH = 30;
            int gapY = 4;
            int stepH = cardH + gapY;
            int totalH = rows.size() * stepH;
            profMaxScroll = Math.max(0, totalH - bodyH);
            profScroll = Math.max(0, Math.min(profScroll, profMaxScroll));

            g.enableScissor(x0 + 4, bodyY, x0 + leftW - 4, bodyY + bodyH);
            int ry = bodyY - profScroll;
            int innerW = leftW - 16;
            for (var r : rows) {
                if (ry + cardH >= bodyY && ry <= bodyY + bodyH) {
                    int rxCard = x0 + 8;
                    boolean hot = hover(mx, my, rxCard, ry, innerW, cardH);
                    int barCol = r.recentMsPerSec() > 10f ? RED
                            : (r.recentMsPerSec() > 2f ? GOLD : (r.recentMsPerSec() > 0.25f ? 0xFF38BDF8 : GREEN));
                    drawProfCard(g, rxCard, ry, innerW, cardH, 3,
                            hot ? 0xFF151E2E : 0xFF0C1018, hot ? ACCENT : EDGE);

                    String rightMs = String.format(java.util.Locale.ROOT, "%.2f ms/s", r.recentMsPerSec());
                    int rightMsW = this.font.width(rightMs);
                    g.drawString(this.font, rightMs, rxCard + innerW - rightMsW - 8, ry + 5, barCol, false);

                    String meta = r.recentCalls() > 0
                            ? String.format(java.util.Locale.ROOT, Messages.get("studio.prof.calls_s"), r.recentCalls(), r.avgMs(), r.maxMs())
                            : String.format(java.util.Locale.ROOT, Messages.get("studio.prof.calls_tot"), r.calls(), r.avgMs(), r.maxMs());
                    int metaW = this.font.width(meta);
                    int metaX = rxCard + innerW - rightMsW - metaW - 18;
                    if (metaX > rxCard + 120) {
                        g.drawString(this.font, meta, metaX, ry + 5, MUTED, false);
                    } else {
                        metaX = rxCard + innerW - rightMsW - 12;
                    }

                    String title = r.script() + "  ·  " + r.section();
                    g.drawString(this.font, trim(title, Math.max(40, metaX - rxCard - 14)), rxCard + 8, ry + 5,
                            hot ? GOLD : TEXT, false);

                    // Скруглённая полоса нагрузки в нижней части карточки
                    int barTrackW = Math.max(12, innerW - 16);
                    ElementRenderer.fillRoundedSolid(g, rxCard + 8, ry + 20, barTrackW, 4, 2, ROW);
                    float curVal = switch (StudioSession.profilerSort) {
                        case 1 -> r.avgMs();
                        case 2 -> r.maxMs();
                        case 3 -> (float) r.calls();
                        default -> Math.max(r.recentMsPerSec(), r.avgMs() * 0.5f);
                    };
                    float frac = Math.min(1f, Math.max(0.03f, curVal / topMetric));
                    int fillW = Math.round(barTrackW * frac);
                    ElementRenderer.fillRoundedSolid(g, rxCard + 8, ry + 20, fillW, 4, 2, barCol);

                    profHits.add(new ProfRowHit(rxCard, ry, innerW, cardH, r.script()));
                }
                ry += stepH;
            }
            g.disableScissor();
        }

        // --- Правый блок: Технические характеристики сервера и живой график MSPT ---
        if (!twoCols) {
            return;
        }
        drawProfCard(g, rightX, mainY, rightW, mainH, 4, SURFACE, EDGE);
        g.drawString(this.font, trim(Messages.get("studio.prof.panel.specs"), rightW - 16), rightX + 9, mainY + 7, ACCENT, false);
        g.fill(rightX + 6, mainY + 20, rightX + rightW - 6, mainY + 21, EDGE);

        String procStr = m.processCpuPct() >= 0f ? String.format(java.util.Locale.ROOT, "%.1f%%", m.processCpuPct()) : "—";
        String sysStr = m.systemCpuPct() >= 0f ? String.format(java.util.Locale.ROOT, "%.1f%%", m.systemCpuPct()) : "—";
        String[][] specs = {
                {Messages.get("studio.prof.spec.cpu"),
                        String.format(java.util.Locale.ROOT, Messages.get("studio.prof.spec.cpu_val"), m.cpuCores(), procStr, sysStr)},
                {Messages.get("studio.prof.spec.world"),
                        String.format(java.util.Locale.ROOT, Messages.get("studio.prof.spec.world_val"), m.onlinePlayers(), m.maxPlayers(), m.worldsCount())},
                {Messages.get("studio.prof.spec.chunks"),
                        String.format(java.util.Locale.ROOT, Messages.get("studio.prof.spec.chunks_val"), m.loadedChunks(), m.worldEntities())},
                {Messages.get("studio.prof.spec.defs"),
                        String.format(java.util.Locale.ROOT, Messages.get("studio.prof.spec.defs_val"), m.customBlocks(), m.customItems(), m.geoEntities(), m.errorsCount())},
                {Messages.get("studio.prof.spec.jvm"),
                        String.format(java.util.Locale.ROOT, Messages.get("studio.prof.spec.jvm_val"), m.javaVer(), formatUptime(m.uptimeSec()))}
        };

        int sy = mainY + 25;
        int specCardH = 26;
        int specW = rightW - 16;
        for (int i = 0; i < specs.length; i++) {
            if (sy + specCardH > mainY + mainH - 6) break;
            boolean hasErr = (i == 3 && m.errorsCount() > 0);
            drawProfCard(g, rightX + 8, sy, specW, specCardH, 3, 0xFF0C1018, hasErr ? GOLD : EDGE);
            g.drawString(this.font, specs[i][0], rightX + 14, sy + 4, MUTED, false);
            g.drawString(this.font, trim(specs[i][1], specW - 12), rightX + 14, sy + 14,
                    hasErr ? GOLD : (i == 0 ? 0xFF38BDF8 : TEXT), false);
            sy += specCardH + 4;
        }

        // Нижний живой график MSPT за последние 40 секунд (если остаётся место по высоте)
        int graphH = mainY + mainH - sy - 8;
        if (graphH >= 42) {
            drawProfCard(g, rightX + 8, sy, specW, graphH, 3, 0xFF0C1018, EDGE);
            g.drawString(this.font, trim(Messages.get("studio.prof.spec.graph"), specW - 46), rightX + 14, sy + 5, GOLD, false);
            g.drawString(this.font, "50ms", rightX + specW - 30, sy + 5, MUTED, false);

            int gx0 = rightX + 14;
            int gy0 = sy + 18;
            int gw = Math.max(20, specW - 20);
            int gh = Math.max(14, graphH - 24);
            // Линия порога 50 мс (20 TPS)
            int line50Y = gy0 + 2;
            g.fill(gx0, line50Y, gx0 + gw, line50Y + 1, 0x44EF4444);

            float[] hist = m.msptHistory();
            if (hist != null && hist.length > 0) {
                int n = hist.length;
                float slotW = (float) gw / (float) n;
                int barW = Math.max(1, (int) Math.floor(slotW) - 1);
                for (int i = 0; i < n; i++) {
                    float v = hist[i];
                    if (v <= 0.001f) continue;
                    float ratio = Math.min(1f, v / 55f);
                    int bh = Math.max(2, Math.round(gh * ratio));
                    int bx = gx0 + Math.round(i * slotW);
                    int by = gy0 + gh - bh;
                    int bCol = v > 45f ? RED : (v > 30f ? GOLD : GREEN);
                    g.fill(bx, by, bx + barW, gy0 + gh, bCol);
                }
            }
        }
    }

    private void profilerClick(int mx, int my) {
        if (hover(mx, my, profToggleX, profToggleY, profToggleW, 15)) {
            ModNetwork.sendToServer(new com.scriptcraft.network.ProfilerPacket.Request(com.scriptcraft.network.ProfilerPacket.TOGGLE));
            return;
        }
        if (hover(mx, my, profResetX, profResetY, profResetW, 15)) {
            ModNetwork.sendToServer(new com.scriptcraft.network.ProfilerPacket.Request(com.scriptcraft.network.ProfilerPacket.RESET));
            return;
        }
        for (int i = 0; i < 4; i++) {
            if (hover(mx, my, profSortX[i], profSortY, 54, 14)) {
                StudioSession.profilerSort = i;
                return;
            }
        }
        for (ProfRowHit hit : profHits) {
            if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                if (hit.script != null && !hit.script.isEmpty() && !hit.script.startsWith("<")) {
                    openScript(hit.script);
                }
                return;
            }
        }
    }

    private void renderHistoryModal(GuiGraphics g, int mx, int my) {
        g.fill(px, py, px + pw, py + ph, 0x99000000);
        histModalW = Math.min(pw - 32, Math.max(360, pw - 90));
        histModalH = Math.min(ph - 32, Math.max(220, ph - 70));
        histModalX = px + (pw - histModalW) / 2;
        histModalY = py + (ph - histModalH) / 2;
        NanoVgEngine.nvgDropShadow(g, histModalX, histModalY, histModalW, histModalH, 7f, 9f, 3f, 0x88000000);
        NanoVgEngine.nvgFillRoundedGradient(g, histModalX, histModalY, histModalW, histModalH, 7f, StudioTheme.panelTop(), StudioTheme.panelBot(), false);
        NanoVgEngine.nvgStrokeRoundedRect(g, histModalX, histModalY, histModalW, histModalH, 7f, 1.1f, ACCENT, EDGE_HOT);

        // Шапка модалки + кнопки Diff/Код, база сравнения и статистика (+N / -M)
        boolean ru = "ru".equals(ClientUiSettings.language());
        NanoVgEngine.nvgFillRoundedSolid(g, histModalX + 1, histModalY + 1, histModalW - 2, 21, 6f, BAR);
        String title = StudioSession.historyRetentionDays > 0
                ? Messages.get("studio.history.title", StudioSession.historyScript, StudioSession.historyRetentionDays)
                : Messages.get("studio.history.title_forever", StudioSession.historyScript);
        histCloseX = histModalX + histModalW - 18;
        histCloseY = histModalY + 4;
        boolean closeHot = hover(mx, my, histCloseX, histCloseY, 14, 14);
        NanoVgEngine.nvgFillRoundedSolid(g, histCloseX, histCloseY, 14, 14, 3.5f, closeHot ? 0xFF7F1D1D : ROW);
        g.drawCenteredString(this.font, "×", histCloseX + 7, histCloseY + 3, TEXT);

        String diffLbl = histDiffMode ? (ru ? "Diff ±" : "Diff ±") : (ru ? "Код" : "Code");
        histDiffBtnW = this.font.width(diffLbl) + 12;
        histDiffBtnX = histCloseX - histDiffBtnW - 5;
        histDiffBtnY = histModalY + 4;
        boolean diffHot = hover(mx, my, histDiffBtnX, histDiffBtnY, histDiffBtnW, 14);
        NanoVgEngine.nvgFillRoundedSolid(g, histDiffBtnX, histDiffBtnY, histDiffBtnW, 14, 3.5f,
                histDiffMode ? (diffHot ? 0xFF1F4E3C : 0xFF173B2D) : (diffHot ? ROW_HOT : ROW));
        NanoVgEngine.nvgStrokeRoundedRect(g, histDiffBtnX, histDiffBtnY, histDiffBtnW, 14, 3.5f, 1.0f,
                histDiffMode ? GREEN : EDGE, EDGE);
        g.drawString(this.font, diffLbl, histDiffBtnX + 6, histDiffBtnY + 3, histDiffMode ? GREEN : TEXT, false);

        int hdrRightLimit = histDiffBtnX - 6;
        if (histDiffMode) {
            String cmpLbl = histCompareLive ? (ru ? "vs Текущ." : "vs Current") : (ru ? "vs Пред." : "vs Prev");
            histCmpBtnW = this.font.width(cmpLbl) + 10;
            histCmpBtnX = histDiffBtnX - histCmpBtnW - 4;
            histCmpBtnY = histModalY + 4;
            boolean cmpHot = hover(mx, my, histCmpBtnX, histCmpBtnY, histCmpBtnW, 14);
            NanoVgEngine.nvgFillRoundedSolid(g, histCmpBtnX, histCmpBtnY, histCmpBtnW, 14, 3.5f, cmpHot ? ROW_HOT : ROW);
            NanoVgEngine.nvgStrokeRoundedRect(g, histCmpBtnX, histCmpBtnY, histCmpBtnW, 14, 3.5f, 1.0f, cmpHot ? ACCENT : EDGE, EDGE);
            g.drawString(this.font, cmpLbl, histCmpBtnX + 5, histCmpBtnY + 3, cmpHot ? GOLD : MUTED, false);
            hdrRightLimit = histCmpBtnX - 6;
        } else {
            histCmpBtnX = -1000;
        }

        // Вычисляем Diff заранее, чтобы показать бейдж +N / -M прямо в шапке
        String pvText = StudioSession.historyPreviewText == null ? "" : StudioSession.historyPreviewText;
        String baseText;
        if (histCompareLive) {
            ScriptDocument liveDoc = StudioSession.docs.get(StudioSession.historyScript);
            baseText = liveDoc != null && liveDoc.loaded ? String.join("\n", liveDoc.lines) : "";
        } else {
            baseText = StudioSession.historyBaseText == null ? "" : StudioSession.historyBaseText;
        }
        if (!pvText.equals(histLastPreviewRef) || !baseText.equals(histLastBaseRef)
                || histDiffMode != histLastDiffFlag || histCompareLive != histLastCmpLiveFlag) {
            histLastPreviewRef = pvText;
            histLastBaseRef = baseText;
            histLastDiffFlag = histDiffMode;
            histLastCmpLiveFlag = histCompareLive;
            if (histDiffMode) {
                histDiffResult = histCompareLive
                        ? StudioLineDiff.compute(pvText, baseText)
                        : StudioLineDiff.compute(baseText, pvText);
                List<StudioLineDiff.Row> rows = histDiffResult.rows();
                histPreviewLines = new String[rows.size()];
                for (int i = 0; i < rows.size(); i++) {
                    histPreviewLines[i] = rows.get(i).text();
                }
            } else {
                histDiffResult = null;
                histPreviewLines = pvText.isEmpty() ? new String[0] : pvText.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
            }
            clearHistorySelection();
            histScrollX = 0;
        }

        if (histDiffMode && histDiffResult != null) {
            String plusStr = "+" + histDiffResult.addedCount();
            String minusStr = "-" + histDiffResult.removedCount();
            int statW = this.font.width(plusStr) + this.font.width(minusStr) + 12;
            if (hdrRightLimit - statW > histModalX + 100) {
                int sx = hdrRightLimit - statW;
                g.drawString(this.font, plusStr, sx, histModalY + 7, 0xFF4ADE80, false);
                g.drawString(this.font, minusStr, sx + this.font.width(plusStr) + 6, histModalY + 7, 0xFFF87171, false);
                hdrRightLimit = sx - 8;
            }
        }
        g.drawString(this.font, trim(title, Math.max(60, hdrRightLimit - histModalX - 8)), histModalX + 8, histModalY + 7, GOLD, false);

        int contentY = histModalY + 25;
        int contentH = histModalH - 54;
        int leftW = Math.min(200, Math.max(130, histModalW / 3));
        histSplitX = histModalX + leftW;

        // Левая колонка: список снимков
        g.fill(histModalX + 6, contentY, histSplitX - 4, contentY + contentH, StudioTheme.codeBg());
        border(g, histModalX + 6, contentY, leftW - 10, contentH, EDGE);
        histHits.clear();
        if (StudioSession.historyEntries.isEmpty()) {
            g.drawCenteredString(this.font, Messages.get("studio.history.empty"), histModalX + leftW / 2, contentY + contentH / 2 - 4, MUTED);
            histListMax = 0;
        } else {
            int rowH = 26;
            histListMax = Math.max(0, StudioSession.historyEntries.size() * rowH - contentH + 6);
            histListScroll = Math.max(0, Math.min(histListScroll, histListMax));
            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm:ss");
            g.enableScissor(histModalX + 7, contentY + 1, histSplitX - 5, contentY + contentH - 1);
            int ry = contentY + 3 - histListScroll;
            for (var e : StudioSession.historyEntries) {
                if (ry + rowH >= contentY && ry <= contentY + contentH) {
                    boolean sel = e.id().equals(StudioSession.historySelectedId);
                    boolean hot = hover(mx, my, histModalX + 8, ry, leftW - 14, rowH - 2);
                    g.fill(histModalX + 8, ry, histSplitX - 6, ry + rowH - 2, sel ? StudioTheme.rowSel() : (hot ? ROW_HOT : ROW));
                    if (sel) {
                        g.fill(histModalX + 8, ry, histModalX + 10, ry + rowH - 2, ACCENT);
                    }
                    String ts = java.time.Instant.ofEpochMilli(e.timestampMs())
                            .atZone(java.time.ZoneId.systemDefault()).format(fmt);
                    g.drawString(this.font, ts, histModalX + 13, ry + 3, sel ? TEXT : MUTED, false);
                    String sub = e.author() + " • " + Messages.get("studio.history.lines", e.lines());
                    g.drawString(this.font, trim(sub, leftW - 22), histModalX + 13, ry + 13, MUTED, false);
                    histHits.add(new HistEntryHit(histModalX + 8, ry, leftW - 14, rowH - 2, e.id()));
                }
                ry += rowH;
            }
            g.disableScissor();
            histListSb.draw(g, histSplitX - 9, contentY + 2, 4, contentH - 4, histListScroll, histListMax, contentH, mx, my);
        }

        // Правая колонка: превью кода / зелёно-красный Diff, вертикальный + горизонтальный слайдеры прокрутки
        int rightX = histSplitX + 2;
        int rightW = histModalX + histModalW - rightX - 6;
        int gutterW = histDiffMode ? 40 : 30;
        histCodeX = rightX;
        histCodeY = contentY;
        histCodeW = rightW;
        histCodeH = contentH;
        histTextStartX = rightX + gutterW + 3;
        g.fill(rightX, contentY, rightX + rightW, contentY + contentH, StudioTheme.codeBg());
        border(g, rightX, contentY, rightW, contentH, EDGE);

        int maxPx = 0;
        for (String ln : histPreviewLines) {
            maxPx = Math.max(maxPx, ScriptColors.width(this.font, ln, ln.length()));
        }
        int viewTextW = Math.max(20, rightW - gutterW - 12);
        histMaxScrollX = Math.max(0, maxPx - viewTextW + 16);
        histScrollX = Math.max(0, Math.min(histScrollX, histMaxScrollX));

        int hBarReserve = histMaxScrollX > 0 ? 8 : 0;
        int codeViewH = Math.max(16, contentH - hBarReserve);
        int visibleLines = Math.max(1, (codeViewH - 8) / LINE_H);
        histPreviewMax = Math.max(0, histPreviewLines.length - visibleLines);
        histPreviewScroll = Math.max(0, Math.min(histPreviewScroll, histPreviewMax));

        g.enableScissor(rightX + 2, contentY + 2, rightX + rightW - 2, contentY + codeViewH - 2);
        int textDrawX = histTextStartX - histScrollX;
        List<StudioLineDiff.Row> diffRows = (histDiffMode && histDiffResult != null) ? histDiffResult.rows() : null;
        for (int i = histPreviewScroll; i < Math.min(histPreviewLines.length, histPreviewScroll + visibleLines + 1); i++) {
            int ly = contentY + 4 + (i - histPreviewScroll) * LINE_H;
            String rawLine = histPreviewLines[i];
            StudioLineDiff.Row dr = (diffRows != null && i < diffRows.size()) ? diffRows.get(i) : null;
            if (dr != null && dr.kind() == StudioLineDiff.Kind.ADDED) {
                g.fill(rightX + 1, ly - 1, rightX + rightW - 7, ly + LINE_H - 1, 0x3622C55E);
            } else if (dr != null && dr.kind() == StudioLineDiff.Kind.REMOVED) {
                g.fill(rightX + 1, ly - 1, rightX + rightW - 7, ly + LINE_H - 1, 0x36EF4444);
            }
            paintHistorySelection(g, i, ly, textDrawX, rawLine);
            ScriptColors.draw(g, this.font, rawLine, textDrawX, ly,
                    (dr != null && dr.kind() == StudioLineDiff.Kind.REMOVED) ? 0xFFFCA5A5 : TEXT, 8000);
            // Перекрываем gutter с номерами строк и знаком + / - поверх горизонтально прокрученного текста
            int gutBg = StudioTheme.gutterBg();
            if (dr != null && dr.kind() == StudioLineDiff.Kind.ADDED) gutBg = 0xFF102A1E;
            else if (dr != null && dr.kind() == StudioLineDiff.Kind.REMOVED) gutBg = 0xFF2E1418;
            g.fill(rightX + 1, ly - 1, rightX + gutterW, ly + LINE_H - 1, gutBg);
            if (dr != null) {
                int lnNum = dr.newLine() > 0 ? dr.newLine() : dr.oldLine();
                String num = lnNum > 0 ? String.valueOf(lnNum) : "";
                int numCol = dr.kind() == StudioLineDiff.Kind.ADDED ? 0xFF4ADE80
                        : (dr.kind() == StudioLineDiff.Kind.REMOVED ? 0xFFF87171 : MUTED);
                g.drawString(this.font, num, rightX + gutterW - 11 - this.font.width(num), ly, numCol, false);
                if (dr.kind() == StudioLineDiff.Kind.ADDED) {
                    g.drawString(this.font, "+", rightX + gutterW - 8, ly, 0xFF4ADE80, false);
                } else if (dr.kind() == StudioLineDiff.Kind.REMOVED) {
                    g.drawString(this.font, "-", rightX + gutterW - 8, ly, 0xFFF87171, false);
                }
            } else {
                String num = String.valueOf(i + 1);
                g.drawString(this.font, num, rightX + gutterW - 3 - this.font.width(num), ly, MUTED, false);
            }
        }
        g.disableScissor();
        histPreviewSb.draw(g, rightX + rightW - 6, contentY + 2, 4, codeViewH - 4, histPreviewScroll, histPreviewMax, visibleLines, mx, my);

        if (histMaxScrollX > 0) {
            histHBarX = rightX + gutterW + 2;
            histHBarY = contentY + contentH - 6;
            histHBarW = Math.max(24, rightW - gutterW - 10);
            int totalPx = viewTextW + histMaxScrollX;
            histHThumbW = Math.max(18, Math.min(histHBarW, (histHBarW * viewTextW) / Math.max(1, totalPx)));
            int travel = Math.max(1, histHBarW - histHThumbW);
            histHThumbX = histHBarX + Math.round((histScrollX / (float) histMaxScrollX) * travel);
            boolean hHot = drag == Drag.HIST_HSCROLL || hover(mx, my, histHBarX, histHBarY - 2, histHBarW, 10);
            NanoVgEngine.nvgFillRoundedSolid(g, histHBarX, histHBarY, histHBarW, 4, 2f, 0x55090D16);
            NanoVgEngine.nvgFillRoundedSolid(g, histHThumbX, histHBarY, histHThumbW, 4, 2f,
                    StudioTheme.scrollThumb(drag == Drag.HIST_HSCROLL, hHot));
        } else {
            histHBarW = 0;
        }

        // Нижние кнопки: слева — Копировать / Копировать всё; справа — Удалить / Восстановить
        int footY = histModalY + histModalH - 23;
        boolean hasCode = histPreviewLines.length > 0;
        if (hasCode) {
            boolean hHasSel = hasHistorySelection();
            String cLbl = hHasSel ? Messages.get("studio.copy_sel") : Messages.get("studio.history.copy");
            histCopyW = this.font.width(cLbl) + 14;
            histCopyX = histModalX + 8;
            histCopyY = footY;
            boolean cHot = hover(mx, my, histCopyX, histCopyY, histCopyW, 17);
            g.fill(histCopyX, histCopyY, histCopyX + histCopyW, histCopyY + 17, hHasSel ? (cHot ? 0xFF2B4666 : 0xFF1F3550) : (cHot ? ROW_HOT : ROW));
            border(g, histCopyX, histCopyY, histCopyW, 17, hHasSel ? GOLD : (cHot ? ACCENT : EDGE));
            g.drawString(this.font, cLbl, histCopyX + 7, histCopyY + 5, hHasSel ? GOLD : TEXT, false);
            if (cHot) {
                tip = Messages.get("studio.history.copy_hint");
                tipX = mx + 8;
                tipY = my - 14;
            }

            String caLbl = Messages.get("studio.history.copy_all");
            histCopyAllW = this.font.width(caLbl) + 14;
            histCopyAllX = histCopyX + histCopyW + 6;
            boolean caHot = hover(mx, my, histCopyAllX, histCopyY, histCopyAllW, 17);
            g.fill(histCopyAllX, histCopyY, histCopyAllX + histCopyAllW, histCopyY + 17, caHot ? ROW_HOT : ROW);
            border(g, histCopyAllX, histCopyY, histCopyAllW, 17, caHot ? ACCENT : EDGE);
            g.drawString(this.font, caLbl, histCopyAllX + 7, histCopyY + 5, caHot ? GOLD : TEXT, false);
            if (caHot) {
                tip = Messages.get("studio.history.copy_all_hint");
                tipX = mx + 8;
                tipY = my - 14;
            }
        } else {
            histCopyX = -1000;
            histCopyAllX = -1000;
        }

        String resLbl = Messages.get("studio.history.restore");
        histRestoreW = this.font.width(resLbl) + 16;
        histRestoreX = histModalX + histModalW - histRestoreW - 8;
        histRestoreY = footY;
        boolean hasSel = !StudioSession.historySelectedId.isEmpty();
        if (hasSel) {
            boolean rHot = hover(mx, my, histRestoreX, histRestoreY, histRestoreW, 17);
            g.fill(histRestoreX, histRestoreY, histRestoreX + histRestoreW, histRestoreY + 17, rHot ? 0xFF1E4D38 : 0xFF183B2C);
            border(g, histRestoreX, histRestoreY, histRestoreW, 17, GREEN);
            g.drawString(this.font, resLbl, histRestoreX + 8, histRestoreY + 5, GREEN, false);

            String delLbl = Messages.get("studio.history.delete");
            histDeleteW = this.font.width(delLbl) + 14;
            histDeleteX = histRestoreX - histDeleteW - 6;
            histDeleteY = footY;
            boolean dHot = hover(mx, my, histDeleteX, histDeleteY, histDeleteW, 17);
            g.fill(histDeleteX, histDeleteY, histDeleteX + histDeleteW, histDeleteY + 17, dHot ? 0xFF5C1E26 : 0xFF3A1A20);
            border(g, histDeleteX, histDeleteY, histDeleteW, 17, 0xFFEF4444);
            g.drawString(this.font, delLbl, histDeleteX + 7, histDeleteY + 5, 0xFFFCA5A5, false);
        } else {
            histRestoreX = -1000;
            histDeleteX = -1000;
        }
    }

    private void paintHistorySelection(GuiGraphics g, int index, int y, int x, String text) {
        if (histSelA < 0 || histSelB < 0) {
            return;
        }
        int a = histSelA, b = histSelB, ca = histColA, cb = histColB;
        if (a > b || (a == b && ca > cb)) {
            int t = a; a = b; b = t;
            t = ca; ca = cb; cb = t;
        }
        if (index < a || index > b) {
            return;
        }
        int from = index == a ? ca : 0;
        int to = index == b ? cb : text.length();
        from = Math.max(0, Math.min(from, text.length()));
        to = Math.max(from, Math.min(to, text.length()));
        if (from == to) {
            return;
        }
        int x0 = x + ScriptColors.width(this.font, text, from);
        int x1 = x + ScriptColors.width(this.font, text, to);
        g.fill(x0, y, Math.max(x0 + 1, x1), y + LINE_H - 1, 0x883A6EA8);
    }

    private boolean hasHistorySelection() {
        return histSelA >= 0 && histSelB >= 0 && (histSelA != histSelB || histColA != histColB) && histPreviewLines.length > 0;
    }

    private void clearHistorySelection() {
        histSelA = -1;
        histSelB = -1;
        histColA = 0;
        histColB = 0;
    }

    private void selectAllHistory() {
        if (histPreviewLines.length == 0) {
            return;
        }
        histSelA = 0;
        histColA = 0;
        histSelB = histPreviewLines.length - 1;
        histColB = histPreviewLines[histSelB].length();
    }

    private String historySelection() {
        if (!hasHistorySelection()) {
            return "";
        }
        int a = histSelA, b = histSelB, ca = histColA, cb = histColB;
        if (a > b || (a == b && ca > cb)) {
            int t = a; a = b; b = t;
            t = ca; ca = cb; cb = t;
        }
        a = Math.max(0, Math.min(a, histPreviewLines.length - 1));
        b = Math.max(0, Math.min(b, histPreviewLines.length - 1));
        StringBuilder sb = new StringBuilder();
        for (int i = a; i <= b; i++) {
            String ln = histPreviewLines[i];
            int from = i == a ? Math.min(Math.max(ca, 0), ln.length()) : 0;
            int to = i == b ? Math.min(Math.max(cb, from), ln.length()) : ln.length();
            if (i > a) sb.append('\n');
            sb.append(ln, from, to);
        }
        return sb.toString();
    }

    private void copyHistoryKey() {
        String sel = historySelection();
        if (!sel.isEmpty()) {
            copyJournalText(sel);
        } else if (StudioSession.historyPreviewText != null && !StudioSession.historyPreviewText.isEmpty()) {
            copyJournalText(StudioSession.historyPreviewText);
        }
    }

    private int historyHitLine(int my) {
        if (histPreviewLines.length == 0) return -1;
        int rel = (my - (histCodeY + 4)) / LINE_H;
        int idx = histPreviewScroll + rel;
        return Math.max(0, Math.min(histPreviewLines.length - 1, idx));
    }

    private int historyColumn(String line, int mx) {
        int baseX = histTextStartX - histScrollX;
        int best = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i <= line.length(); i++) {
            int dist = Math.abs(baseX + ScriptColors.width(this.font, line, i) - mx);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    private void placeHistoryCaret(int mx, int my, boolean extend) {
        int line = historyHitLine(my);
        if (line < 0) return;
        int col = historyColumn(histPreviewLines[line], mx);
        if (!extend || histSelA < 0) {
            histSelA = line;
            histSelB = line;
            histColA = col;
            histColB = col;
        } else {
            histSelB = line;
            histColB = col;
        }
    }

    private void applyHistHScrollFromMouse(int mx) {
        if (histMaxScrollX <= 0 || histHBarW <= histHThumbW) return;
        int travel = Math.max(1, histHBarW - histHThumbW);
        float norm = Math.max(0f, Math.min(1f, (mx - histHGrab - histHBarX) / (float) travel));
        histScrollX = Math.round(norm * histMaxScrollX);
    }

    private void historyClick(int mx, int my, int button) {
        if (!hover(mx, my, histModalX, histModalY, histModalW, histModalH)
                || (button == 0 && hover(mx, my, histCloseX, histCloseY, 14, 14))) {
            StudioSession.historyOpen = false;
            return;
        }
        if (button == 0 && histDiffBtnX >= 0 && hover(mx, my, histDiffBtnX, histDiffBtnY, histDiffBtnW, 14)) {
            histDiffMode = !histDiffMode;
            histPreviewScroll = 0;
            return;
        }
        if (button == 0 && histDiffMode && histCmpBtnX >= 0 && hover(mx, my, histCmpBtnX, histCmpBtnY, histCmpBtnW, 14)) {
            histCompareLive = !histCompareLive;
            histPreviewScroll = 0;
            return;
        }
        if (button == 0 && histCopyX >= 0 && hover(mx, my, histCopyX, histCopyY, histCopyW, 17)) {
            copyHistoryKey();
            return;
        }
        if (button == 0 && histCopyAllX >= 0 && hover(mx, my, histCopyAllX, histCopyY, histCopyAllW, 17)) {
            copyJournalText(StudioSession.historyPreviewText);
            return;
        }
        if (button == 0 && histRestoreX >= 0 && hover(mx, my, histRestoreX, histRestoreY, histRestoreW, 17)
                && !StudioSession.historySelectedId.isEmpty()) {
            ModNetwork.sendToServer(new com.scriptcraft.network.ScriptHistoryPacket.Request(
                    com.scriptcraft.network.ScriptHistoryPacket.RESTORE,
                    StudioSession.historyScript, StudioSession.historySelectedId));
            StudioSession.historyOpen = false;
            return;
        }
        if (button == 0 && histDeleteX >= 0 && hover(mx, my, histDeleteX, histDeleteY, histDeleteW, 17)
                && !StudioSession.historySelectedId.isEmpty()) {
            ModNetwork.sendToServer(new com.scriptcraft.network.ScriptHistoryPacket.Request(
                    com.scriptcraft.network.ScriptHistoryPacket.DELETE,
                    StudioSession.historyScript, StudioSession.historySelectedId));
            return;
        }
        // Клик в правой области превью кода: выделение символов, слов (2x), строк (3x или gutter) и ПКМ-меню
        if (histPreviewLines.length > 0 && hover(mx, my, histCodeX, histCodeY, histCodeW, histCodeH)) {
            int hitIdx = historyHitLine(my);
            if (button == 1) {
                selCtxMode = 2;
                selCtxLineIdx = hitIdx;
                selCtxX = mx;
                selCtxY = my;
                selCtxOpenedAt = System.currentTimeMillis();
                selCtxOpen = true;
                return;
            }
            if (hitIdx >= 0 && hitIdx < histPreviewLines.length) {
                String ln = histPreviewLines[hitIdx];
                if (mx < histCodeX + 29) {
                    histSelA = hitIdx;
                    histSelB = hitIdx;
                    histColA = 0;
                    histColB = ln.length();
                    drag = Drag.HISTORY_SEL;
                    return;
                }
                if (hasShiftDown() && histSelA >= 0) {
                    placeHistoryCaret(mx, my, true);
                    drag = Drag.HISTORY_SEL;
                    return;
                }
                long now = System.currentTimeMillis();
                if (hitIdx == histLastClickLine && (now - histLastClickAt) < 420L) {
                    histClickCount = (histClickCount % 3) + 1;
                } else {
                    histClickCount = 1;
                }
                histLastClickLine = hitIdx;
                histLastClickAt = now;
                if (histClickCount == 2) {
                    int c = historyColumn(ln, mx);
                    int[] wb = selectWordBounds(ln, c);
                    histSelA = hitIdx;
                    histSelB = hitIdx;
                    histColA = wb[0];
                    histColB = wb[1];
                    return;
                }
                if (histClickCount == 3) {
                    histSelA = hitIdx;
                    histSelB = hitIdx;
                    histColA = 0;
                    histColB = ln.length();
                    return;
                }
            }
            placeHistoryCaret(mx, my, false);
            drag = Drag.HISTORY_SEL;
            return;
        }
        for (HistEntryHit hit : histHits) {
            if (hover(mx, my, hit.x, hit.y, hit.w, hit.h)) {
                StudioSession.historySelectedId = hit.id;
                StudioSession.historyPreviewText = "";
                histPreviewScroll = 0;
                histScrollX = 0;
                clearHistorySelection();
                ModNetwork.sendToServer(new com.scriptcraft.network.ScriptHistoryPacket.Request(
                        com.scriptcraft.network.ScriptHistoryPacket.PREVIEW,
                        StudioSession.historyScript, hit.id));
                return;
            }
        }
    }

    private List<StudioContextMenu.Entry> selCtxEntries() {
        List<StudioContextMenu.Entry> list = new ArrayList<>();
        if (selCtxMode == 2) {
            if (hasHistorySelection()) {
                list.add(StudioContextMenu.Entry.item("h_copy_sel", Messages.get("studio.copy_sel"), "Ctrl+C",
                        StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.ACCENT));
            }
            if (selCtxLineIdx >= 0 && selCtxLineIdx < histPreviewLines.length) {
                list.add(StudioContextMenu.Entry.item("h_copy_line", Messages.get("studio.copy_line"), "",
                        StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.NORMAL));
            }
            list.add(StudioContextMenu.Entry.item("h_copy_all", Messages.get("studio.history.copy_all"), "",
                    StudioContextMenu.Icon.PASTE, StudioContextMenu.Tone.NORMAL));
            list.add(StudioContextMenu.Entry.sep());
            list.add(StudioContextMenu.Entry.item("h_select_all", Messages.get("studio.select_all"), "Ctrl+A",
                    StudioContextMenu.Icon.SELECT_ALL, StudioContextMenu.Tone.NORMAL));
            return StudioContextMenu.normalize(list);
        }
        if (selCtxMode == 0) {
            if (hasJournalSelection()) {
                list.add(StudioContextMenu.Entry.item("j_copy_sel", Messages.get("studio.copy_sel"), "Ctrl+C",
                        StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.ACCENT));
            }
            if (selCtxLineIdx >= 0 && selCtxLineIdx < journalLines.size()) {
                list.add(StudioContextMenu.Entry.item("j_copy_line", Messages.get("studio.copy_line"), "",
                        StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.NORMAL));
            }
        }
        list.add(StudioContextMenu.Entry.item("j_copy_entry", Messages.get("studio.copy_entry"), "",
                StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.NORMAL));
        if (journalCurReason != null && !journalCurReason.isBlank()) {
            list.add(StudioContextMenu.Entry.item("j_copy_reason", Messages.get("studio.copy_reason"), "",
                    StudioContextMenu.Icon.COPY, StudioContextMenu.Tone.NORMAL));
        }
        if (selCtxMode == 0) {
            list.add(StudioContextMenu.Entry.sep());
            list.add(StudioContextMenu.Entry.item("j_select_all", Messages.get("studio.select_all"), "Ctrl+A",
                    StudioContextMenu.Icon.SELECT_ALL, StudioContextMenu.Tone.NORMAL));
        }
        if (openEdFile != null && !openEdFile.isEmpty()) {
            list.add(StudioContextMenu.Entry.sep());
            list.add(StudioContextMenu.Entry.item("j_open_ed", Messages.get("studio.open_in_editor"), "",
                    StudioContextMenu.Icon.EDIT, StudioContextMenu.Tone.GOLD));
        }
        return StudioContextMenu.normalize(list);
    }

    private void renderSelCtxMenu(GuiGraphics g, int mx, int my) {
        List<StudioContextMenu.Entry> items = selCtxEntries();
        if (items.isEmpty()) {
            selCtxOpen = false;
            return;
        }
        StudioContextMenu.Layout lay = StudioContextMenu.computeLayout(
                this.font, items, selCtxX, selCtxY, px, py, px + pw, py + ph);
        StudioContextMenu.render(g, this.font, "sel_ctx", items, lay, selCtxOpenedAt, mx, my);
    }

    private void runSelCtx(String id) {
        switch (id) {
            case "h_copy_sel" -> copyHistoryKey();
            case "h_copy_line" -> {
                if (selCtxLineIdx >= 0 && selCtxLineIdx < histPreviewLines.length) {
                    copyJournalText(histPreviewLines[selCtxLineIdx]);
                }
            }
            case "h_select_all" -> selectAllHistory();
            case "h_copy_all" -> copyJournalText(StudioSession.historyPreviewText);
            case "j_copy_sel" -> copyJournalKey();
            case "j_copy_line" -> {
                if (selCtxLineIdx >= 0 && selCtxLineIdx < journalLines.size()) {
                    copyJournalText(journalLines.get(selCtxLineIdx).text);
                }
            }
            case "j_select_all" -> selectAllJournal();
            case "j_copy_entry" -> copyJournalText(currentDetailText());
            case "j_copy_reason" -> copyJournalText(journalCurReason);
            case "j_open_ed" -> openScriptAtLine(openEdFile, openEdLine);
        }
    }
}
