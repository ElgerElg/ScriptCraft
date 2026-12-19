package com.scriptcraft.client;

import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.StudioExplorerPacket;
import com.scriptcraft.network.VariablesStudioPacket;
import com.scriptcraft.script.variables.VariableStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Живой визуальный менеджер переменных в ScriptCraft Studio (v1.4.3):
 * <ul>
 *   <li>автоматически открывается при открытии {@code variables/variables.json} (с переключателем «Визуально ↔ Сырой JSON»);</li>
 *   <li>дерево по {@code ::} с раскрывающимися ветками, подсчётом ключей и сквозным поиском по ключам и значениям;</li>
 *   <li>живая синхронизация с RAM сервера (постоянные {@code {var}} + временные {@code {-var}}, режим Live Watch);</li>
 *   <li>редактирование, смена типа ({@code string/number/boolean}), переименование, создание и удаление веток {@code prefix::*};</li>
 *   <li>просмотр, создание и откат резервных копий {@code variables-ГГГГММДД-ЧЧММСС.json} в 1 клик.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class StudioVariablesEditor {
    private static int BG_DARK = 0xFF0A0E15;
    private static int PANEL_HDR = 0xFA172131;
    private static int ROW_BG = 0xFF161F30;
    private static int ROW_HOT = 0xFF223047;
    private static int ROW_SEL = 0xFF1F3554;
    private static int EDGE = 0xFF2A364B;
    private static int EDGE_HOT = 0xFF4C658C;
    private static int GOLD = 0xFFF0B85B;
    private static int ACCENT = 0xFF58A6FF;
    private static int GREEN = 0xFF4CC38A;
    private static final int PURPLE = 0xFFA78BFA;
    private static int RED = 0xFFE56B6F;
    private static int TEXT = 0xFFE8EDF5;
    private static int MUTED = 0xFF8A96AA;

    public static void syncTheme() {
        BG_DARK = StudioTheme.codeBg();
        PANEL_HDR = StudioTheme.bar();
        ROW_BG = StudioTheme.row();
        ROW_HOT = StudioTheme.rowHot();
        ROW_SEL = StudioTheme.rowSel();
        EDGE = StudioTheme.edge();
        EDGE_HOT = StudioTheme.edgeHot();
        GOLD = StudioTheme.gold();
        ACCENT = StudioTheme.accent();
        GREEN = StudioTheme.green();
        RED = StudioTheme.red();
        TEXT = StudioTheme.text();
        MUTED = StudioTheme.muted();
    }

    public record TreeRow(boolean folder, String fullPath, String label, int depth, int childCount,
                          boolean expanded, @Nullable VariableStore.VarEntry entry) {
    }

    private record HitRect(int x, int y, int w, int h, String id, String tip) {
        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    // ── Состояние живых данных сервера ────────────────────────────────────────
    private static List<VariableStore.VarEntry> serverEntries = List.of();
    private static List<VariableStore.BackupEntry> serverBackups = List.of();
    private static int persistentCount = 0;
    private static int temporaryCount = 0;
    private static boolean hasSnapshot = false;
    private static long lastFetchMs = 0L;

    // ── Состояние UI ──────────────────────────────────────────────────────────
    private static boolean rawJsonMode = false;
    private static boolean liveWatch = false;
    private static String filterTab = "all"; // all | persistent | temp | lists
    private static final Set<String> expandedFolders = new HashSet<>();
    private static final StudioTextField searchField = new StudioTextField().maxLength(120);
    private static final StudioTextField keyField = new StudioTextField().maxLength(300);
    private static final StudioTextField valField = new StudioTextField().maxLength(2000);
    private static String focusedField = null; // "search" | "key" | "val"

    private static String selectedKey = null;
    private static boolean selectedIsFolder = false;
    private static boolean creatingNew = false;
    private static String editType = "string"; // string | number | boolean
    private static boolean typeDropOpen = false;
    private static int typeDropX, typeDropY, typeDropW;
    private static String confirmDeleteKey = null;

    // Окно бэкапов
    private static boolean backupsOpen = false;
    private static String confirmRestoreFile = null;
    private static int backupScroll = 0;
    private static int backupMaxScroll = 0;
    private static int bkX, bkY, bkW, bkH;

    // Прокрутка и плавные анимации
    private static int treeScroll = 0;
    private static float treeScrollVis = 0f;
    private static int treeMaxScroll = 0;
    private static final StudioScrollBar treeSb = new StudioScrollBar();
    private static final StudioScrollBar backupSb = new StudioScrollBar();
    private static int treeX, treeY, treeW, treeH;
    private static int areaX, areaY, areaW, areaH;
    private static float lastDt = 0.016f;
    private static long lastNs = System.nanoTime();
    private static final Map<String, Float> hoverMap = new HashMap<>();
    private static final List<HitRect> hits = new ArrayList<>();
    private static final List<HitRect> popupHits = new ArrayList<>();
    private static String hoverTip = null;
    private static int hoverTipX, hoverTipY;

    private StudioVariablesEditor() {
    }

    // =========================================================================
    // 1. ПУБЛИЧНЫЙ API ДЛЯ StudioScreen И СЕТИ
    // =========================================================================

    public static boolean isVariablesDoc(@Nullable ScriptDocument doc) {
        if (doc == null || !doc.genericFile || doc.isImage || doc.isAudio || doc.name == null) return false;
        String clean = doc.name.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (clean.startsWith("@")) clean = clean.substring(1);
        return clean.equals("variables/variables.json") || clean.equals("variables.json");
    }

    public static boolean isVisualActive(@Nullable ScriptDocument doc) {
        return isVariablesDoc(doc) && !rawJsonMode;
    }

    public static boolean isRawJsonMode() {
        return rawJsonMode;
    }

    public static void setRawJsonMode(boolean raw, @Nullable ScriptDocument doc) {
        rawJsonMode = raw;
        typeDropOpen = false;
        backupsOpen = false;
        focusedField = null;
        if (!raw) {
            requestRefresh(true);
        } else if (doc != null && doc.genericFile) {
            // При переключении в «Сырой JSON» сначала сохраняем RAM на диск и перечитываем актуальный файл
            ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_SAVE_DISK, "", "", ""));
            String rel = doc.name.startsWith("@") ? doc.name.substring(1) : doc.name;
            ModNetwork.sendToServer(new StudioExplorerPacket.Action(StudioExplorerPacket.Kind.READ_FILE, rel, ""));
        }
    }

    public static void onOpenDoc() {
        rawJsonMode = false;
        typeDropOpen = false;
        backupsOpen = false;
        confirmDeleteKey = null;
        confirmRestoreFile = null;
        requestRefresh(true);
    }

    public static void requestRefresh(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && (now - lastFetchMs) < 400L) return;
        lastFetchMs = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getConnection() != null) {
            ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_LIST, "", "", ""));
        }
    }

    public static void onServerSnapshot(VariablesStudioPacket.Response resp) {
        serverEntries = resp.entries();
        serverBackups = resp.backups();
        persistentCount = resp.persistentCount();
        temporaryCount = resp.temporaryCount();
        hasSnapshot = true;

        // Авто-синхронизация выбранного поля (если не редактируем его прямо сейчас)
        if (!creatingNew && !selectedIsFolder && selectedKey != null && focusedField == null) {
            VariableStore.VarEntry cur = findEntry(selectedKey);
            if (cur != null) {
                keyField.setValue(cur.name());
                valField.setValue(cur.value());
                editType = cur.type();
            }
        }

        String st = resp.status();
        if (st != null && !st.isEmpty()) {
            if (st.startsWith("ok:set:")) {
                ClientToasts.push(tr("&aПеременная обновлена в RAM: &e{" + st.substring(7) + "}",
                        "&aVariable updated in RAM: &e{" + st.substring(7) + "}"));
            } else if (st.startsWith("ok:del:")) {
                ClientToasts.push(tr("&eУдалена переменная: &f{" + st.substring(7) + "}",
                        "&eDeleted variable: &f{" + st.substring(7) + "}"));
            } else if (st.startsWith("ok:tree:")) {
                ClientToasts.push(tr("&eУдалена ветка (&f" + st.substring(8) + " шт.&e)",
                        "&eDeleted subtree (&f" + st.substring(8) + " keys&e)"));
            } else if (st.startsWith("ok:ren:")) {
                selectedKey = st.substring(7);
                ClientToasts.push(tr("&aПереименовано в &e{" + selectedKey + "}",
                        "&aRenamed to &e{" + selectedKey + "}"));
            } else if (st.equals("ok:saved")) {
                ClientToasts.push(tr("&aПеременные сохранены в variables.json",
                        "&aVariables saved to variables.json"));
            } else if (st.startsWith("ok:backup:")) {
                ClientToasts.push(tr("&aБэкап создан: &e" + st.substring(10),
                        "&aBackup created: &e" + st.substring(10)));
            } else if (st.startsWith("ok:restore:")) {
                ClientToasts.push(tr("&aОткат выполнен! Загружено переменных: &e" + st.substring(11),
                        "&aBackup restored! Loaded variables: &e" + st.substring(11)));
                backupsOpen = false;
                confirmRestoreFile = null;
            } else if (st.startsWith("err:")) {
                ClientToasts.push(tr("&cОшибка операции: " + st.substring(4),
                        "&cOperation failed: " + st.substring(4)));
            }
        }
    }

    // =========================================================================
    // 2. ПОСТРОЕНИЕ ДЕРЕВА ПЕРЕМЕННЫХ ПО "::" (HEADLESS-SAFE ДЛЯ АВТОТЕСТОВ!)
    // =========================================================================

    private static final class FolderNode {
        final String fullPath;
        final String label;
        final LinkedHashMap<String, FolderNode> subFolders = new LinkedHashMap<>();
        final List<VariableStore.VarEntry> leaves = new ArrayList<>();
        int totalCount = 0;

        FolderNode(String fullPath, String label) {
            this.fullPath = fullPath;
            this.label = label;
        }
    }

    public static List<TreeRow> buildTreeRows(List<VariableStore.VarEntry> entries,
                                              String filter,
                                              String searchQuery,
                                              Set<String> expanded) {
        String q = searchQuery == null ? "" : searchQuery.strip().toLowerCase(Locale.ROOT);
        boolean searching = !q.isEmpty();

        List<VariableStore.VarEntry> filtered = new ArrayList<>();
        for (VariableStore.VarEntry e : entries) {
            if ("persistent".equals(filter) && e.temporary()) continue;
            if ("temp".equals(filter) && !e.temporary()) continue;
            if ("lists".equals(filter) && !e.name().contains("::")) continue;
            if (searching) {
                boolean match = e.name().toLowerCase(Locale.ROOT).contains(q)
                        || e.value().toLowerCase(Locale.ROOT).contains(q)
                        || e.type().toLowerCase(Locale.ROOT).contains(q);
                if (!match) continue;
            }
            filtered.add(e);
        }

        FolderNode root = new FolderNode("", "");
        for (VariableStore.VarEntry e : filtered) {
            String[] parts = e.name().split("::", -1);
            if (parts.length <= 1) {
                root.leaves.add(e);
                root.totalCount++;
            } else {
                FolderNode cur = root;
                cur.totalCount++;
                StringBuilder path = new StringBuilder();
                for (int i = 0; i < parts.length - 1; i++) {
                    if (i > 0) path.append("::");
                    path.append(parts[i]);
                    String seg = parts[i].isEmpty() ? "(empty)" : parts[i];
                    String fp = path.toString();
                    cur = cur.subFolders.computeIfAbsent(seg, k -> new FolderNode(fp, seg));
                    cur.totalCount++;
                }
                cur.leaves.add(e);
            }
        }

        List<TreeRow> rows = new ArrayList<>();
        flattenFolder(root, 0, searching, expanded, rows);
        return rows;
    }

    private static void flattenFolder(FolderNode node, int depth, boolean searching,
                                      Set<String> expanded, List<TreeRow> out) {
        List<FolderNode> subList = new ArrayList<>(node.subFolders.values());
        subList.sort(Comparator.comparing(f -> f.label, String.CASE_INSENSITIVE_ORDER));
        for (FolderNode sub : subList) {
            boolean exp = searching || expanded.contains(sub.fullPath);
            out.add(new TreeRow(true, sub.fullPath, sub.label, depth, sub.totalCount, exp, null));
            if (exp) {
                flattenFolder(sub, depth + 1, searching, expanded, out);
            }
        }
        List<VariableStore.VarEntry> leaves = new ArrayList<>(node.leaves);
        leaves.sort(Comparator.comparing(VariableStore.VarEntry::name, String.CASE_INSENSITIVE_ORDER));
        for (VariableStore.VarEntry e : leaves) {
            String lbl = e.name();
            int idx = lbl.lastIndexOf("::");
            if (idx >= 0) lbl = lbl.substring(idx + 2);
            out.add(new TreeRow(false, e.name(), lbl, depth, 0, false, e));
        }
    }

    // =========================================================================
    // 3. РЕНДЕР NanoVG (ВЕРХНЯЯ ПАНЕЛЬ, ДЕРЕВО "::", ИНСПЕКТОР, БЭКАПЫ)
    // =========================================================================

    public static void render(GuiGraphics g, Font font, ScriptDocument doc,
                              int x, int y, int w, int h, int mx, int my) {
        areaX = x; areaY = y; areaW = w; areaH = h;
        hoverTip = null;
        hits.clear();
        popupHits.clear();

        long nowNs = System.nanoTime();
        lastDt = Math.min(0.08f, Math.max(0.001f, (nowNs - lastNs) * 1e-9f));
        lastNs = nowNs;
        treeScrollVis += (treeScroll - treeScrollVis) * Math.min(1f, lastDt * 16f);
        if (Math.abs(treeScroll - treeScrollVis) < 0.35f) treeScrollVis = treeScroll;

        long nowMs = System.currentTimeMillis();
        if (!hasSnapshot && (nowMs - lastFetchMs) > 600L) {
            requestRefresh(true);
        } else if (liveWatch && (nowMs - lastFetchMs) > 2000L) {
            requestRefresh(true);
        }

        boolean blocked = backupsOpen || typeDropOpen;
        int effMx = blocked ? -9999 : mx;
        int effMy = blocked ? -9999 : my;

        g.fill(x, y, x + w, y + h, BG_DARK);

        // 1. Верхняя панель управления
        int topH = 24;
        g.fill(x, y, x + w, y + topH, PANEL_HDR);
        g.fill(x, y + topH - 1, x + w, y + topH, EDGE);

        int by = y + 4;
        int cx = x + 6;
        // Переключатель «◈ Визуально» / «{ } JSON»
        String visLbl = tr("◈ Дерево", "◈ Tree");
        cx = addBtn(g, font, hits, effMx, effMy, cx, by, font.width(visLbl) + 10, 16, visLbl, "mode:visual",
                tr("Визуальный менеджер RAM", "Visual RAM Manager"), true, ACCENT) + 2;
        String rawLbl = "{ } JSON";
        cx = addBtn(g, font, hits, effMx, effMy, cx, by, font.width(rawLbl) + 10, 16, rawLbl, "mode:raw",
                tr("Открыть как сырой JSON (при сохранении синхронизируется с RAM)", "Switch to raw JSON (syncs back to RAM on save)"), false, 0) + 6;

        // Правый блок кнопок действий
        int rx = x + w - 6;
        String bkLbl = tr("🕒 Бэкапы", "🕒 Backups") + (serverBackups.isEmpty() ? "" : " (" + serverBackups.size() + ")");
        int bkW = font.width(bkLbl) + 10;
        rx -= bkW;
        addBtn(g, font, hits, effMx, effMy, rx, by, bkW, 16, bkLbl, "act:backups",
                tr("Просмотр и откат резервных копий variables-*.json", "View & restore variables-*.json backups"), backupsOpen, GOLD);
        rx -= 3;

        String saveLbl = w < 560 ? "💾" : tr("💾 На диск", "💾 Save Disk");
        int saveW = font.width(saveLbl) + 10;
        rx -= saveW;
        addBtn(g, font, hits, effMx, effMy, rx, by, saveW, 16, saveLbl, "act:save_disk",
                tr("Принудительно сохранить RAM на диск в variables.json", "Flush RAM variables to variables.json now"), false, GREEN);
        rx -= 3;

        String liveLbl = liveWatch ? "⚡ Live ●" : "⚡ Live";
        int liveW = font.width(liveLbl) + 10;
        rx -= liveW;
        addBtn(g, font, hits, effMx, effMy, rx, by, liveW, 16, liveLbl, "act:live",
                tr("Авто-обновление из RAM каждые 2 секунды", "Auto-refresh from server RAM every 2s"), liveWatch, GREEN);
        rx -= 3;

        rx -= 18;
        addBtn(g, font, hits, effMx, effMy, rx, by, 18, 16, "", "act:refresh",
                tr("Обновить список из RAM сервера", "Refresh live snapshot from server RAM"), false, 0);
        boolean refHot = effMx >= rx && effMx < rx + 18 && effMy >= by && effMy < by + 16;
        StudioIcons.drawReload(g, rx + 9.0f, by + 8.0f, 10.5f, refHot ? GOLD : TEXT);
        rx -= 3;

        String newLbl = w < 520 ? "+" : tr("+ Переменная", "+ New Var");
        int newW = font.width(newLbl) + 10;
        if (rx - newW > cx + 4) {
            rx -= newW;
            addBtn(g, font, hits, effMx, effMy, rx, by, newW, 16, newLbl, "act:new",
                    tr("Создать новую переменную в RAM", "Create a new live variable in RAM"), creatingNew, GREEN);
        }

        // 2. Вторая строка: поиск + вкладки-фильтры + статистика
        int bar2Y = y + topH + 3;
        int bar2H = 20;
        int searchW = Math.min(220, Math.max(96, w / 3));
        searchField.render(g, font, x + 6, bar2Y + 1, searchW, 17, "search".equals(focusedField),
                tr("Поиск по ключу или значению...", "Search key or value..."),
                0xFF0E1522, "search".equals(focusedField) ? ACCENT : EDGE, TEXT, MUTED);
        hits.add(new HitRect(x + 6, bar2Y + 1, searchW, 17, "focus:search", null));
        if (!searchField.value().isEmpty()) {
            addBtn(g, font, hits, effMx, effMy, x + 6 + searchW - 16, bar2Y + 2, 15, 15, "×", "act:clear_search",
                    tr("Очистить поиск", "Clear search"), false, 0);
        }

        int fx = x + 6 + searchW + 6;
        String[][] tabs = {
                {"all", tr("Все", "All")},
                {"persistent", tr("Пост. (" + persistentCount + ")", "Perm (" + persistentCount + ")")},
                {"temp", tr("Врем. (" + temporaryCount + ")", "Temp (" + temporaryCount + ")")},
                {"lists", tr("Списки (::)", "Lists (::)")}
        };
        for (String[] tb : tabs) {
            int tw = font.width(tb[1]) + 10;
            if (fx + tw > x + w - 6) break;
            fx = addBtn(g, font, hits, effMx, effMy, fx, bar2Y + 1, tw, 17, tb[1], "tab:" + tb[0],
                    null, tb[0].equals(filterTab), tb[0].equals("temp") ? PURPLE : ACCENT) + 3;
        }

        // 3. Основная область: слева дерево :: (58%), справа инспектор (42%)
        int bodyY = bar2Y + bar2H + 4;
        int bodyH = Math.max(60, y + h - bodyY - 6);
        int inspW = Math.max(210, Math.min(310, (int) (w * 0.42f)));
        treeX = x + 6;
        treeY = bodyY;
        treeW = Math.max(180, w - inspW - 16);
        treeH = bodyH;

        int inspX = treeX + treeW + 4;
        int inspActualW = Math.max(160, x + w - inspX - 6);

        renderTreePane(g, font, treeX, treeY, treeW, treeH, effMx, effMy);
        renderInspectorPane(g, font, inspX, bodyY, inspActualW, bodyH, effMx, effMy);

        // Выпадающий Select типа
        if (typeDropOpen && !backupsOpen) {
            g.flush();
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 520f);
            renderTypeDropdown(g, font, mx, my);
            g.pose().popPose();
        }

        // Модальное окно бэкапов
        if (backupsOpen) {
            g.flush();
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 580f);
            renderBackupsModal(g, font, x, y, w, h, mx, my);
            g.pose().popPose();
        }

        if (hoverTip != null && !hoverTip.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 680f);
            int tw = font.width(hoverTip) + 10;
            int tx = Math.max(x + 4, Math.min(hoverTipX, x + w - tw - 4));
            int ty = Math.max(y + 18, Math.min(hoverTipY, y + h - 4));
            NanoVgEngine.nvgFillRoundedSolid(g, tx, ty - 15, tw, 15, 3.0f, 0xFA0E1420);
            NanoVgEngine.nvgStrokeRoundedRect(g, tx, ty - 15, tw, 15, 3.0f, 1.0f, EDGE_HOT, EDGE_HOT);
            g.drawString(font, hoverTip, tx + 5, ty - 11, TEXT, false);
            g.pose().popPose();
        }
    }

    /** Компактная плашка «◈ Визуальный менеджер» сверху в режиме сырого JSON variables.json. */
    public static void renderRawBanner(GuiGraphics g, Font font, int x, int y, int w, int mx, int my) {
        hits.clear();
        NanoVgEngine.nvgFillRoundedSolid(g, x + 6, y + 4, w - 12, 20, 4.0f, 0xEE141F32);
        NanoVgEngine.nvgStrokeRoundedRect(g, x + 6, y + 4, w - 12, 20, 4.0f, 1.0f, ACCENT, EDGE_HOT);
        String msg = tr("Режим сырого JSON · Сохранение (Ctrl+S) обновит RAM сервера",
                "Raw JSON mode · Saving (Ctrl+S) syncs changes into live server RAM");
        String btn = tr("◈ Визуальный менеджер", "◈ Visual Manager");
        int bw = font.width(btn) + 12;
        g.drawString(font, trimWidth(font, msg, Math.max(40, w - bw - 30)), x + 12, y + 10, MUTED, false);
        addBtn(g, font, hits, mx, my, x + w - bw - 10, y + 6, bw, 16, btn, "mode:visual",
                tr("Вернуться в дерево переменных", "Switch back to Visual Variables Tree"), true, ACCENT);
    }

    public static boolean handleRawBannerClick(ScriptDocument doc, int mx, int my) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            HitRect h = hits.get(i);
            if (h.contains(mx, my) && "mode:visual".equals(h.id)) {
                setRawJsonMode(false, doc);
                return true;
            }
        }
        return false;
    }

    private static void renderTreePane(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 7.0f, 0xEE121A28, 0xEE0D131F, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 7.0f, 1.0f, EDGE, EDGE);

        String hdr = tr("Дерево переменных (RAM: ", "Variables Tree (RAM: ") + serverEntries.size() + ")";
        g.drawString(font, trimWidth(font, hdr, w - 16), x + 10, y + 7, GOLD, false);
        g.fill(x + 6, y + 19, x + w - 6, y + 20, EDGE);

        int vx = x + 6, vy = y + 23, vw = w - 16, vh = Math.max(20, h - 28);
        List<TreeRow> rows = buildTreeRows(serverEntries, filterTab, searchField.value(), expandedFolders);

        int scrollPx = Math.round(treeScrollVis);
        g.enableScissor(vx, vy, vx + vw, vy + vh);
        int cy = vy - scrollPx;

        if (!hasSnapshot) {
            g.drawString(font, tr("Загрузка переменных из RAM сервера...", "Loading live variables from server RAM..."),
                    vx + 8, cy + 10, MUTED, false);
            cy += 24;
        } else if (rows.isEmpty()) {
            g.drawString(font, tr("Переменные не найдены. Нажмите «+ Переменная».", "No variables found. Click '+ New Var'."),
                    vx + 8, cy + 10, MUTED, false);
            cy += 24;
        } else {
            for (TreeRow row : rows) {
                int rh = 19;
                if (cy + rh >= vy && cy <= vy + vh) {
                    boolean inVy = my >= vy && my < vy + vh;
                    int hy1 = Math.max(vy, cy);
                    int hy2 = Math.min(vy + vh, cy + rh);
                    int hh = Math.max(0, hy2 - hy1);
                    int indent = Math.min(row.depth() * 12, vw / 3);
                    int rx = vx + indent;
                    int rw = Math.max(60, vw - indent);
                    boolean sel = !creatingNew && row.fullPath().equals(selectedKey) && (row.folder() == selectedIsFolder);
                    boolean hot = inVy && mx >= rx && mx < rx + rw && my >= cy && my < cy + rh;
                    float ht = animHover("tr:" + row.folder() + ":" + row.fullPath(), hot);

                    int bg = sel ? ROW_SEL : lerpColor(row.folder() ? 0xFF152033 : ROW_BG, ROW_HOT, ht);
                    NanoVgEngine.nvgFillRoundedSolid(g, rx, cy, rw, rh, 3.5f, bg);
                    if (sel) {
                        NanoVgEngine.nvgStrokeRoundedRect(g, rx, cy, rw, rh, 3.5f, 1.0f, GOLD, GOLD);
                    } else if (ht > 0.05f) {
                        int bc = scaleAlpha(row.folder() ? ACCENT : EDGE_HOT, ht);
                        NanoVgEngine.nvgStrokeRoundedRect(g, rx, cy, rw, rh, 3.5f, 0.9f, bc, bc);
                    }

                    if (row.folder()) {
                        g.drawString(font, row.expanded() ? "▾" : "▸", rx + 5, cy + 6, row.expanded() ? GOLD : MUTED, false);
                        String fLbl = row.label() + "::*  (" + row.childCount() + ")";
                        g.drawString(font, trimWidth(font, fLbl, rw - 24), rx + 16, cy + 6,
                                sel ? GOLD : (row.fullPath().startsWith("-") ? PURPLE : ACCENT), false);
                        if (hh > 0) hits.add(new HitRect(rx, hy1, rw, hh, "folder:" + row.fullPath(),
                                tr("Раскрыть/выбрать ветку", "Expand / select subtree")));
                    } else if (row.entry() != null) {
                        VariableStore.VarEntry e = row.entry();
                        String badge = e.temporary() ? "TMP" : switch (e.type()) {
                            case "number" -> "NUM";
                            case "boolean" -> "BOOL";
                            default -> "STR";
                        };
                        int bCol = e.temporary() ? PURPLE : switch (e.type()) {
                            case "number" -> ACCENT;
                            case "boolean" -> GOLD;
                            default -> GREEN;
                        };
                        int bw = 26;
                        NanoVgEngine.nvgFillRoundedSolid(g, rx + 4, cy + 3, bw, 13, 2.5f, (bCol & 0x00FFFFFF) | 0x30000000);
                        g.drawString(font, badge, rx + 4 + (bw - font.width(badge)) / 2, cy + 6, bCol, false);

                        int keyX = rx + 34;
                        int keyMaxW = Math.min(Math.max(52, (rw - 40) / 2), font.width(row.label()) + 6);
                        g.drawString(font, trimWidth(font, row.label(), keyMaxW), keyX, cy + 6, sel ? GOLD : TEXT, false);
                        int valX = keyX + keyMaxW + 4;
                        int valMaxW = rx + rw - valX - 6;
                        if (valMaxW > 18) {
                            g.drawString(font, "= " + trimWidth(font, e.value(), valMaxW - 10), valX, cy + 6, MUTED, false);
                        }
                        if (hh > 0) hits.add(new HitRect(rx, hy1, rw, hh, "var:" + e.name(),
                                "{" + e.name() + "} = " + trimWidth(font, e.value(), 160)));
                    }
                }
                cy += rh + 2;
            }
        }
        g.disableScissor();

        int totalH = (cy + scrollPx) - vy + 6;
        treeMaxScroll = Math.max(0, totalH - vh);
        treeScroll = Math.max(0, Math.min(treeScroll, treeMaxScroll));
        treeSb.draw(g, x + w - 7, vy, 4, vh, Math.round(treeScrollVis), treeMaxScroll, vh, mx, my);
    }

    private static void renderInspectorPane(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 7.0f, 0xEE131B2A, 0xEE0F1623, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 7.0f, 1.0f, EDGE, EDGE);

        String title = creatingNew ? tr("Новая переменная", "New Variable")
                : (selectedIsFolder ? tr("Ветка списка", "List Subtree") : tr("Инспектор переменной", "Variable Inspector"));
        g.drawString(font, trimWidth(font, title, w - 16), x + 10, y + 7, GOLD, false);
        g.fill(x + 6, y + 19, x + w - 6, y + 20, EDGE);

        int ix = x + 10;
        int iw = Math.max(80, w - 20);
        int cy = y + 26;

        if (!creatingNew && selectedKey == null) {
            g.drawString(font, trimWidth(font, tr("Выберите переменную в дереве", "Select a variable in the tree"), iw), ix, cy + 6, MUTED, false);
            g.drawString(font, trimWidth(font, tr("или нажмите «+ Переменная»", "or click '+ New Var'"), iw), ix, cy + 20, MUTED, false);
            g.drawString(font, trimWidth(font, tr("Постоянных: ", "Persistent: ") + persistentCount, iw), ix, cy + 44, GREEN, false);
            g.drawString(font, trimWidth(font, tr("Временных (-): ", "Temporary (-): ") + temporaryCount, iw), ix, cy + 58, PURPLE, false);
            return;
        }

        // Режим выбранной папки (ветки ::*)
        if (!creatingNew && selectedIsFolder) {
            g.drawString(font, tr("Префикс ветки:", "Branch Prefix:"), ix, cy, MUTED, false);
            cy += 12;
            NanoVgEngine.nvgFillRoundedSolid(g, ix, cy, iw, 18, 4.0f, 0xFF0E1522);
            NanoVgEngine.nvgStrokeRoundedRect(g, ix, cy, iw, 18, 4.0f, 1.0f, ACCENT, ACCENT);
            g.drawString(font, trimWidth(font, "{" + selectedKey + "::*}", iw - 10), ix + 5, cy + 5, ACCENT, false);
            cy += 26;

            int subCount = 0;
            String head = selectedKey + "::";
            for (VariableStore.VarEntry e : serverEntries) {
                if (e.name().equals(selectedKey) || e.name().startsWith(head)) subCount++;
            }
            g.drawString(font, tr("Ключей в ветке: ", "Keys in subtree: ") + subCount, ix, cy, TEXT, false);
            cy += 22;

            addBtn(g, font, hits, mx, my, ix, cy, iw, 18, tr("+ Добавить ключ в эту ветку", "+ Add Key to Subtree"),
                    "act:new_in_folder", null, true, GREEN);
            cy += 24;

            boolean armed = selectedKey.equals(confirmDeleteKey);
            String delLbl = armed ? tr("⚠ Подтвердить удаление (" + subCount + ")", "⚠ Confirm Delete (" + subCount + ")")
                    : tr("✕ Удалить всю ветку", "✕ Delete Entire Subtree");
            addBtn(g, font, hits, mx, my, ix, cy, iw, 18, delLbl, "act:delete_tree",
                    tr("Удалит все ключи внутри " + selectedKey + "::*", "Deletes all keys under " + selectedKey + "::*"),
                    armed, RED);
            return;
        }

        // Режим редактирования / создания конкретной переменной
        boolean isTemp = keyField.value().strip().startsWith("-");
        String storBadge = isTemp
                ? tr("Временная (только RAM, сбрасывается при рестарте)", "Temporary (RAM only, clears on restart)")
                : tr("Постоянная (сохраняется в variables.json)", "Persistent (saved to variables.json)");
        g.drawString(font, trimWidth(font, storBadge, iw), ix, cy, isTemp ? PURPLE : GREEN, false);
        cy += 15;

        // Ключ
        g.drawString(font, tr("Ключ (без фигурных скобок):", "Key (without braces):"), ix, cy, MUTED, false);
        cy += 11;
        keyField.render(g, font, ix, cy, iw, 18, "key".equals(focusedField),
                "coins::Steve / -temp_flag", 0xFF0E1522, "key".equals(focusedField) ? ACCENT : EDGE, TEXT, MUTED);
        hits.add(new HitRect(ix, cy, iw, 18, "focus:key", null));
        cy += 24;

        // Тип (выпадающий Select!)
        g.drawString(font, tr("Тип значения:", "Value Type:"), ix, cy, MUTED, false);
        cy += 11;
        boolean tHot = mx >= ix && mx < ix + iw && my >= cy && my < cy + 18;
        NanoVgEngine.nvgFillRoundedSolid(g, ix, cy, iw, 18, 4.0f, typeDropOpen ? ROW_SEL : (tHot ? ROW_HOT : ROW_BG));
        NanoVgEngine.nvgStrokeRoundedRect(g, ix, cy, iw, 18, 4.0f, 1.0f, typeDropOpen ? GOLD : (tHot ? ACCENT : EDGE),
                typeDropOpen ? GOLD : (tHot ? ACCENT : EDGE));
        g.drawString(font, editType, ix + 6, cy + 5, typeDropOpen ? GOLD : TEXT, false);
        g.drawString(font, typeDropOpen ? "▴" : "▾", ix + iw - 12, cy + 5, typeDropOpen ? GOLD : MUTED, false);
        typeDropX = ix; typeDropY = cy + 19; typeDropW = iw;
        hits.add(new HitRect(ix, cy, iw, 18, "act:type_drop", tr("Выбрать тип данных", "Choose value type")));
        cy += 24;

        // Значение
        g.drawString(font, tr("Значение:", "Value:"), ix, cy, MUTED, false);
        cy += 11;
        if ("boolean".equals(editType)) {
            boolean bv = "true".equalsIgnoreCase(valField.value().strip());
            int half = (iw - 4) / 2;
            addBtn(g, font, hits, mx, my, ix, cy, half, 18, "true", "val:bool:true", null, bv, GREEN);
            addBtn(g, font, hits, mx, my, ix + half + 4, cy, iw - half - 4, 18, "false", "val:bool:false", null, !bv, RED);
            cy += 24;
        } else {
            valField.render(g, font, ix, cy, iw, 18, "val".equals(focusedField),
                    "number".equals(editType) ? "0" : tr("Текст значения...", "Value text..."),
                    0xFF0E1522, "val".equals(focusedField) ? ACCENT : EDGE, TEXT, MUTED);
            hits.add(new HitRect(ix, cy, iw, 18, "focus:val", null));
            cy += 22;
            if ("number".equals(editType) && iw >= 120) {
                int bw = (iw - 9) / 4;
                addBtn(g, font, hits, mx, my, ix, cy, bw, 15, "-10", "val:num:-10", null, false, 0);
                addBtn(g, font, hits, mx, my, ix + bw + 3, cy, bw, 15, "-1", "val:num:-1", null, false, 0);
                addBtn(g, font, hits, mx, my, ix + (bw + 3) * 2, cy, bw, 15, "+1", "val:num:1", null, false, 0);
                addBtn(g, font, hits, mx, my, ix + (bw + 3) * 3, cy, iw - (bw + 3) * 3, 15, "+10", "val:num:10", null, false, 0);
                cy += 21;
            } else {
                cy += 4;
            }
        }

        // Быстрый переключатель постоянная / временная (-)
        addBtn(g, font, hits, mx, my, ix, cy, iw, 16,
                isTemp ? tr("Сделать постоянной (убрать '-')", "Make Persistent (remove '-')")
                        : tr("Сделать временной (добавить '-')", "Make Temporary (prefix '-')"),
                "act:toggle_temp", null, false, PURPLE);
        cy += 22;

        // Применить в RAM
        addBtn(g, font, hits, mx, my, ix, cy, iw, 20,
                creatingNew ? tr("✔ Создать в RAM", "✔ Create in RAM") : tr("✔ Применить в RAM", "✔ Apply to RAM"),
                "act:apply_var", tr("Мгновенно обновит VariableStore, HUD и 3D-экраны", "Immediately updates VariableStore, HUD & 3D screens"),
                true, GREEN);
        cy += 26;

        if (!creatingNew && selectedKey != null) {
            boolean armed = selectedKey.equals(confirmDeleteKey);
            addBtn(g, font, hits, mx, my, ix, cy, iw, 18,
                    armed ? tr("⚠ Подтвердить удаление", "⚠ Confirm Delete") : tr("✕ Удалить переменную", "✕ Delete Variable"),
                    "act:delete_var", null, armed, RED);
        }
    }

    private static void renderTypeDropdown(GuiGraphics g, Font font, int mx, int my) {
        String[] opts = {"string", "number", "boolean"};
        int dh = opts.length * 16 + 6;
        int dx = Math.max(areaX + 4, Math.min(typeDropX, areaX + areaW - typeDropW - 4));
        int dy = Math.max(areaY + 28, Math.min(typeDropY, areaY + areaH - dh - 4));
        NanoVgEngine.nvgDropShadow(g, dx, dy, typeDropW, dh, 5.0f, 5.0f, 2.0f, 0x88000000);
        NanoVgEngine.nvgFillRoundedSolid(g, dx, dy, typeDropW, dh, 5.0f, 0xFA121A2B);
        NanoVgEngine.nvgStrokeRoundedRect(g, dx, dy, typeDropW, dh, 5.0f, 1.0f, GOLD, GOLD);
        for (int i = 0; i < opts.length; i++) {
            int iy = dy + 3 + i * 16;
            boolean sel = opts[i].equals(editType);
            boolean hot = mx >= dx + 2 && mx < dx + typeDropW - 2 && my >= iy && my < iy + 16;
            if (sel || hot) {
                NanoVgEngine.nvgFillRoundedSolid(g, dx + 2, iy, typeDropW - 4, 16, 3.0f, sel ? ROW_SEL : ROW_HOT);
            }
            if (sel) g.drawString(font, "✓", dx + 6, iy + 4, GREEN, false);
            g.drawString(font, opts[i], dx + 18, iy + 4, sel ? GOLD : TEXT, false);
            popupHits.add(new HitRect(dx + 2, iy, typeDropW - 4, 16, "pick_type:" + opts[i], null));
        }
    }

    private static void renderBackupsModal(GuiGraphics g, Font font, int x, int y, int w, int h, int mx, int my) {
        g.fill(x, y, x + w, y + h, 0x99060910);
        bkW = Math.max(290, Math.min(w - 30, 420));
        bkH = Math.max(200, Math.min(h - 30, 340));
        bkX = x + (w - bkW) / 2;
        bkY = y + (h - bkH) / 2;

        NanoVgEngine.nvgDropShadow(g, bkX, bkY, bkW, bkH, 8.0f, 8.0f, 3.0f, 0x88000000);
        NanoVgEngine.nvgFillRoundedGradient(g, bkX, bkY, bkW, bkH, 8.0f, 0xFC141C2B, 0xFC0F1522, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, bkX, bkY, bkW, bkH, 8.0f, 1.2f, GOLD, EDGE_HOT);

        NanoVgEngine.nvgFillRoundedSolid(g, bkX + 1, bkY + 1, bkW - 2, 26, 7.0f, PANEL_HDR);
        g.drawString(font, tr("🕒 Резервные копии переменных", "🕒 Variable Backups"), bkX + 10, bkY + 9, GOLD, false);
        addBtn(g, font, popupHits, mx, my, bkX + bkW - 24, bkY + 5, 18, 16, "✕", "bk:close", null, false, RED);

        addBtn(g, font, popupHits, mx, my, bkX + 10, bkY + 32, bkW - 20, 18,
                tr("+ Создать резервную копию сейчас", "+ Create Backup Now"), "bk:create", null, true, GREEN);

        int lx = bkX + 10, ly = bkY + 56, lw = bkW - 20, lh = Math.max(60, bkH - 66);
        NanoVgEngine.nvgFillRoundedSolid(g, lx, ly, lw, lh, 5.0f, 0xEE0D1420);
        NanoVgEngine.nvgStrokeRoundedRect(g, lx, ly, lw, lh, 5.0f, 1.0f, EDGE, EDGE);

        int vx = lx + 5, vy = ly + 5, vw = lw - 14, vh = lh - 10;
        g.enableScissor(vx, vy, vx + vw, vy + vh);
        int cy = vy - backupScroll;
        if (serverBackups.isEmpty()) {
            g.drawString(font, tr("Бэкапов пока нет.", "No backups yet."), vx + 8, cy + 10, MUTED, false);
            cy += 24;
        } else {
            for (VariableStore.BackupEntry b : serverBackups) {
                int rh = 24;
                if (cy + rh >= vy && cy <= vy + vh) {
                    boolean armed = b.filename().equals(confirmRestoreFile);
                    NanoVgEngine.nvgFillRoundedSolid(g, vx, cy, vw, rh, 4.0f, ROW_BG);
                    String rbLbl = armed ? tr("⚠ Откатить?", "⚠ Confirm?") : tr("⟲ Откатить", "⟲ Restore");
                    int rbW = font.width(rbLbl) + 10;
                    g.drawString(font, trimWidth(font, b.filename(), vw - rbW - 14), vx + 6, cy + 4, TEXT, false);
                    String sub = b.entryCount() + tr(" перем. · ", " vars · ") + Math.max(1, b.sizeBytes() / 1024) + " KB";
                    g.drawString(font, sub, vx + 6, cy + 13, MUTED, false);
                    if (cy + 3 < vy + vh && cy + rh - 3 > vy) {
                        addBtn(g, font, popupHits, mx, my, vx + vw - rbW - 3, cy + 4, rbW, 16, rbLbl,
                                "bk:restore:" + b.filename(), null, armed, armed ? RED : GOLD);
                    }
                }
                cy += rh + 3;
            }
        }
        g.disableScissor();
        backupMaxScroll = Math.max(0, (cy + backupScroll) - vy - vh + 6);
        backupScroll = Math.max(0, Math.min(backupScroll, backupMaxScroll));
        backupSb.draw(g, lx + lw - 6, vy, 4, vh, backupScroll, backupMaxScroll, vh, mx, my);
    }

    // =========================================================================
    // 4. ОБРАБОТКА ВВОДА (МЫШЬ, ПРОКРУТКА, КЛАВИАТУРА)
    // =========================================================================

    public static boolean mouseClicked(Font font, ScriptDocument doc, int mx, int my, int button) {
        if (backupsOpen) {
            if (backupSb.mouseClicked(mx, my, button, backupScroll, v -> backupScroll = v)) return true;
            if (mx < bkX || mx >= bkX + bkW || my < bkY || my >= bkY + bkH) {
                backupsOpen = false;
                confirmRestoreFile = null;
                return true;
            }
            for (int i = popupHits.size() - 1; i >= 0; i--) {
                HitRect h = popupHits.get(i);
                if (!h.contains(mx, my)) continue;
                if ("bk:close".equals(h.id)) {
                    backupsOpen = false;
                    confirmRestoreFile = null;
                    return true;
                }
                if ("bk:create".equals(h.id)) {
                    ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_CREATE_BACKUP, "", "", ""));
                    return true;
                }
                if (h.id.startsWith("bk:restore:")) {
                    String fn = h.id.substring("bk:restore:".length());
                    if (fn.equals(confirmRestoreFile)) {
                        ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_RESTORE_BACKUP, fn, "", ""));
                        confirmRestoreFile = null;
                    } else {
                        confirmRestoreFile = fn;
                    }
                    return true;
                }
            }
            return true;
        }

        if (typeDropOpen) {
            for (int i = popupHits.size() - 1; i >= 0; i--) {
                HitRect h = popupHits.get(i);
                if (h.contains(mx, my) && h.id.startsWith("pick_type:")) {
                    editType = h.id.substring("pick_type:".length());
                    if ("boolean".equals(editType) && !"true".equalsIgnoreCase(valField.value()) && !"false".equalsIgnoreCase(valField.value())) {
                        valField.setValue("false");
                    } else if ("number".equals(editType) && valField.value().isBlank()) {
                        valField.setValue("0");
                    }
                    typeDropOpen = false;
                    return true;
                }
            }
            typeDropOpen = false;
            return true;
        }
        if (treeSb.mouseClicked(mx, my, button, treeScroll, v -> { treeScroll = v; treeScrollVis = v; })) return true;

        for (int i = hits.size() - 1; i >= 0; i--) {
            HitRect h = hits.get(i);
            if (!h.contains(mx, my)) continue;
            String id = h.id;
            if (id.startsWith("focus:")) {
                focusedField = id.substring(6);
                StudioTextField tf = activeField();
                if (tf != null) tf.mouseClicked(font, mx, my, button);
                return true;
            }
            focusedField = null;
            switch (id) {
                case "mode:visual" -> { setRawJsonMode(false, doc); return true; }
                case "mode:raw" -> { setRawJsonMode(true, doc); return true; }
                case "act:refresh" -> { requestRefresh(true); return true; }
                case "act:live" -> { liveWatch = !liveWatch; if (liveWatch) requestRefresh(true); return true; }
                case "act:save_disk" -> {
                    ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_SAVE_DISK, "", "", ""));
                    return true;
                }
                case "act:backups" -> {
                    backupsOpen = true;
                    confirmRestoreFile = null;
                    requestRefresh(true);
                    return true;
                }
                case "act:clear_search" -> { searchField.setValue(""); treeScroll = 0; return true; }
                case "act:new" -> {
                    creatingNew = true;
                    selectedIsFolder = false;
                    confirmDeleteKey = null;
                    keyField.setValue("");
                    valField.setValue("");
                    editType = "string";
                    focusedField = "key";
                    return true;
                }
                case "act:new_in_folder" -> {
                    String pref = selectedKey != null ? (selectedKey + "::") : "";
                    creatingNew = true;
                    selectedIsFolder = false;
                    confirmDeleteKey = null;
                    keyField.setValue(pref);
                    valField.setValue("");
                    editType = "string";
                    focusedField = "key";
                    return true;
                }
                case "act:type_drop" -> { typeDropOpen = !typeDropOpen; return true; }
                case "act:toggle_temp" -> {
                    String k = keyField.value().strip();
                    keyField.setValue(k.startsWith("-") ? k.substring(1) : ("-" + k));
                    return true;
                }
                case "act:apply_var" -> { submitCurrentVar(); return true; }
                case "act:delete_var" -> {
                    if (selectedKey != null && !selectedIsFolder) {
                        if (selectedKey.equals(confirmDeleteKey)) {
                            VariableStore.VarEntry prev = findEntry(selectedKey);
                            pushVarUndo(selectedKey, prev, selectedKey, null);
                            ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_DELETE, selectedKey, "", ""));
                            selectedKey = null;
                            confirmDeleteKey = null;
                        } else {
                            confirmDeleteKey = selectedKey;
                        }
                    }
                    return true;
                }
                case "act:delete_tree" -> {
                    if (selectedKey != null && selectedIsFolder) {
                        if (selectedKey.equals(confirmDeleteKey)) {
                            ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_DELETE_TREE, selectedKey, "", ""));
                            selectedKey = null;
                            selectedIsFolder = false;
                            confirmDeleteKey = null;
                        } else {
                            confirmDeleteKey = selectedKey;
                        }
                    }
                    return true;
                }
                default -> {
                    if (id.startsWith("tab:")) {
                        filterTab = id.substring(4);
                        treeScroll = 0;
                        return true;
                    }
                    if (id.startsWith("val:bool:")) {
                        valField.setValue(id.substring("val:bool:".length()));
                        return true;
                    }
                    if (id.startsWith("val:num:")) {
                        double delta = Double.parseDouble(id.substring("val:num:".length()));
                        double cur = 0.0;
                        try { cur = Double.parseDouble(valField.value().strip().replace(',', '.')); } catch (Exception ignored) {}
                        double next = cur + delta;
                        valField.setValue(Math.floor(next) == next ? Long.toString((long) next) : Double.toString(next));
                        return true;
                    }
                    if (id.startsWith("folder:")) {
                        String fp = id.substring("folder:".length());
                        if (expandedFolders.contains(fp)) expandedFolders.remove(fp);
                        else expandedFolders.add(fp);
                        creatingNew = false;
                        selectedKey = fp;
                        selectedIsFolder = true;
                        confirmDeleteKey = null;
                        return true;
                    }
                    if (id.startsWith("var:")) {
                        String vn = id.substring("var:".length());
                        creatingNew = false;
                        selectedKey = vn;
                        selectedIsFolder = false;
                        confirmDeleteKey = null;
                        VariableStore.VarEntry e = findEntry(vn);
                        if (e != null) {
                            keyField.setValue(e.name());
                            valField.setValue(e.value());
                            editType = e.type();
                        }
                        return true;
                    }
                }
            }
        }
        focusedField = null;
        return mx >= areaX && mx < areaX + areaW && my >= areaY && my < areaY + areaH;
    }

    public static boolean mouseDragged(Font font, int mx, int my, int button) {
        if (backupSb.mouseDragged(my, v -> backupScroll = v)) return true;
        if (treeSb.mouseDragged(my, v -> { treeScroll = v; treeScrollVis = v; })) return true;
        StudioTextField tf = activeField();
        return tf != null && tf.mouseDragged(font, mx);
    }

    public static void mouseReleased() {
        backupSb.mouseReleased();
        treeSb.mouseReleased();
        searchField.mouseReleased();
        keyField.mouseReleased();
        valField.mouseReleased();
    }

    public static boolean mouseScrolled(int mx, int my, double delta) {
        if (backupsOpen) {
            backupScroll = Math.max(0, Math.min(backupMaxScroll, backupScroll + (int) (-delta * 24)));
            return true;
        }
        if (mx >= treeX && mx < treeX + treeW && my >= treeY && my < treeY + treeH) {
            treeScroll = Math.max(0, Math.min(treeMaxScroll, treeScroll + (int) (-delta * 28)));
            return true;
        }
        return false;
    }

    private record VarUndoStep(String oldKey, @Nullable VariableStore.VarEntry oldEntry,
                               String newKey, @Nullable VariableStore.VarEntry newEntry) {
    }

    private static final Deque<VarUndoStep> undoStack = new ArrayDeque<>();
    private static final Deque<VarUndoStep> redoStack = new ArrayDeque<>();

    public static void undo() {
        if (undoStack.isEmpty()) return;
        VarUndoStep step = undoStack.removeLast();
        redoStack.addLast(step);
        applyVarStep(step.newKey(), step.oldKey(), step.oldEntry());
    }

    public static void redo() {
        if (redoStack.isEmpty()) return;
        VarUndoStep step = redoStack.removeLast();
        undoStack.addLast(step);
        applyVarStep(step.oldKey(), step.newKey(), step.newEntry());
    }

    private static void applyVarStep(String removeKey, String restoreKey, @Nullable VariableStore.VarEntry target) {
        focusedField = null;
        if (removeKey != null && !removeKey.isEmpty() && !removeKey.equals(restoreKey)) {
            ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_DELETE, removeKey, "", ""));
        }
        if (target == null) {
            if (restoreKey != null && !restoreKey.isEmpty()) {
                ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_DELETE, restoreKey, "", ""));
            }
            selectedKey = null;
        } else {
            ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_SET, target.name(), target.type(), target.value()));
            selectedKey = target.name();
            selectedIsFolder = false;
            keyField.setValue(target.name());
            valField.setValue(target.value());
            editType = target.type();
        }
    }

    private static void pushVarUndo(String oldKey, @Nullable VariableStore.VarEntry oldEntry,
                                    String newKey, @Nullable VariableStore.VarEntry newEntry) {
        undoStack.addLast(new VarUndoStep(oldKey, oldEntry, newKey, newEntry));
        while (undoStack.size() > 40) undoStack.removeFirst();
        redoStack.clear();
    }

    public static boolean keyPressed(int key) {
        boolean ctrl = Screen.hasControlDown();
        boolean shift = Screen.hasShiftDown();
        boolean alt = Screen.hasAltDown();
        if (!backupsOpen && !typeDropOpen) {
            if (ClientUiSettings.matches("redo", key, ctrl, shift, alt)
                    || (ctrl && !alt && key == GLFW.GLFW_KEY_Y)
                    || (ctrl && shift && !alt && key == GLFW.GLFW_KEY_Z)) {
                redo();
                return true;
            }
            if (ClientUiSettings.matches("undo", key, ctrl, shift, alt)
                    || (ctrl && !shift && !alt && key == GLFW.GLFW_KEY_Z)) {
                undo();
                return true;
            }
        }
        if (backupsOpen) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                backupsOpen = false;
                confirmRestoreFile = null;
            }
            return true;
        }
        if (typeDropOpen) {
            if (key == GLFW.GLFW_KEY_ESCAPE) typeDropOpen = false;
            return true;
        }
        StudioTextField tf = activeField();
        if (tf != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                focusedField = null;
                return true;
            }
            if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && !"search".equals(focusedField)) {
                submitCurrentVar();
                return true;
            }
            boolean handled = tf.keyPressed(key);
            if (handled && "search".equals(focusedField)) treeScroll = 0;
            return true;
        }
        return false;
    }

    public static boolean charTyped(char ch) {
        if (backupsOpen || typeDropOpen) return true;
        StudioTextField tf = activeField();
        if (tf != null) {
            boolean handled = tf.charTyped(ch);
            if (handled && "search".equals(focusedField)) treeScroll = 0;
            return handled;
        }
        return false;
    }

    private static void submitCurrentVar() {
        String newKey = keyField.value().strip();
        if (newKey.isEmpty()) {
            ClientToasts.push(tr("&cУкажите имя ключа переменной", "&cEnter a variable key name"));
            return;
        }
        String oldKey = (!creatingNew && selectedKey != null && !selectedIsFolder) ? selectedKey : newKey;
        VariableStore.VarEntry prevEntry = findEntry(oldKey);
        VariableStore.VarEntry nextEntry = new VariableStore.VarEntry(newKey, editType, valField.value(), newKey.startsWith("-"));
        pushVarUndo(oldKey, prevEntry, newKey, nextEntry);
        if (!creatingNew && selectedKey != null && !selectedIsFolder && !selectedKey.equals(newKey)) {
            ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_RENAME, selectedKey, newKey, ""));
        }
        ModNetwork.sendToServer(new VariablesStudioPacket.Request(VariablesStudioPacket.OP_SET, newKey, editType, valField.value()));
        creatingNew = false;
        selectedKey = newKey;
        selectedIsFolder = false;
        confirmDeleteKey = null;
        // Раскрываем родительские ветки, чтобы созданная переменная сразу была видна
        String[] parts = newKey.split("::", -1);
        StringBuilder p = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            if (i > 0) p.append("::");
            p.append(parts[i]);
            expandedFolders.add(p.toString());
        }
    }

    @Nullable
    private static StudioTextField activeField() {
        if ("search".equals(focusedField)) return searchField;
        if ("key".equals(focusedField)) return keyField;
        if ("val".equals(focusedField)) return valField;
        return null;
    }

    @Nullable
    private static VariableStore.VarEntry findEntry(String key) {
        for (VariableStore.VarEntry e : serverEntries) {
            if (e.name().equals(key)) return e;
        }
        return null;
    }

    // ── Хелперы рендера ───────────────────────────────────────────────────────

    private static int addBtn(GuiGraphics g, Font font, List<HitRect> out, int mx, int my,
                              int x, int y, int w, int h, String label, String id, @Nullable String tip,
                              boolean active, int accent) {
        boolean hot = mx >= x && mx < x + w && my >= y && my < y + h;
        float ht = animHover("vb:" + id, hot);
        int eff = accent != 0 ? accent : ACCENT;
        int bg = lerpColor(active ? ((eff & 0x00FFFFFF) | 0x44000000) : ROW_BG,
                active ? ((eff & 0x00FFFFFF) | 0x62000000) : ROW_HOT, ht);
        int brd = active ? eff : lerpColor(EDGE, accent != 0 ? eff : EDGE_HOT, ht);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, w, h, 4.0f, bg);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 4.0f, 1.0f, brd, brd);
        int txtCol = active ? (accent == GREEN ? GREEN : (accent == GOLD ? GOLD : TEXT))
                : (accent == RED ? RED : lerpColor(0xFFD4DDF0, 0xFFFFFFFF, ht));
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, txtCol, false);
        out.add(new HitRect(x, y, w, h, id, tip));
        if (hot && tip != null && !tip.isEmpty()) {
            hoverTip = tip; hoverTipX = mx + 8; hoverTipY = my - 4;
        }
        return x + w;
    }

    private static float animHover(String key, boolean hot) {
        float cur = hoverMap.getOrDefault(key, 0f);
        float target = hot ? 1f : 0f;
        float next = cur + (target - cur) * Math.min(1f, lastDt * 14f);
        if (Math.abs(next - target) < 0.005f) next = target;
        if (next == 0f) hoverMap.remove(key); else hoverMap.put(key, next);
        return next;
    }

    private static int lerpColor(int a, int b, float t) {
        float c = Mth.clamp(t, 0f, 1f);
        int aA = (a >>> 24) & 0xFF, aR = (a >> 16) & 0xFF, aG = (a >> 8) & 0xFF, aB = a & 0xFF;
        int bA = (b >>> 24) & 0xFF, bR = (b >> 16) & 0xFF, bG = (b >> 8) & 0xFF, bB = b & 0xFF;
        return (Math.round(aA + (bA - aA) * c) << 24)
                | (Math.round(aR + (bR - aR) * c) << 16)
                | (Math.round(aG + (bG - aG) * c) << 8)
                | Math.round(aB + (bB - aB) * c);
    }

    private static int scaleAlpha(int argb, float mul) {
        int a = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(mul, 0f, 1f))));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static void drawScrollbar(GuiGraphics g, int x, int y, int h, int scroll, int maxScroll, int viewH) {
        if (maxScroll <= 0 || h <= 10) return;
        int total = Math.max(1, viewH + maxScroll);
        int thumbH = Math.max(14, (h * viewH) / total);
        int thumbY = y + ((h - thumbH) * scroll) / maxScroll;
        NanoVgEngine.nvgFillRoundedSolid(g, x, y, 3, h, 1.5f, 0x44090D16);
        NanoVgEngine.nvgFillRoundedSolid(g, x, thumbY, 3, thumbH, 1.5f, 0xAA38BDF8);
    }

    private static String tr(String ru, String en) {
        return "en".equalsIgnoreCase(Messages.language()) ? en : ru;
    }

    private static String trimWidth(Font font, String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        int ew = font.width("…");
        int end = s.length();
        while (end > 0 && font.width(s.substring(0, end)) + ew > maxW) end--;
        return end <= 0 ? "…" : s.substring(0, end) + "…";
    }
}
