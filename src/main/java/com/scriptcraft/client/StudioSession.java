package com.scriptcraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.ScriptDataPacket;
import com.scriptcraft.network.StudioExplorerPacket;
import com.scriptcraft.network.StudioLivePacket;
import com.scriptcraft.script.ScriptLog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Окно студии живёт, пока игрок на сервере: вкладки, размер и какая страница открыта.
 * Выход из мира всё сбрасывает, следующий заход снова начинается с главной.
 */
@OnlyIn(Dist.CLIENT)
public final class StudioSession {
    public static final String HOME = "home";
    public static final String JOURNAL = "journal";
    public static final String ANIMATOR = "animator";
    public static final String PROFILER = "profiler";

    public static boolean maximized = true;
    public static boolean minimized;
    public static boolean placed;
    public static int x;
    public static int y;
    public static int w = 880;
    public static int h = 510;
    /** Настройки редактора (переключатели в плавающей панели). */
    public static boolean optSyntax = true;
    public static boolean optQuoteColors = true;
    public static boolean optAutoIndent = true;
    public static boolean optLineNumbers = true;
    public static boolean optActiveLine = true;
    public static boolean optTexturePreview = true;
    public static boolean optMatchCase = false;
    public static boolean optWholeWord = false;
    /** Поиск и замена сразу по всем открытым вкладкам студии. */
    public static boolean optFindAllTabs = false;
    /** Плавающая панель «Найти и заменить / Синтаксис»: позиция и размер. */
    public static boolean toolPanelOpen = false;
    public static boolean toolPanelPlaced = false;
    public static int toolPanelX = 40;
    public static int toolPanelY = 72;
    public static int toolPanelW = 248;
    public static int toolPanelH = 224;
    public static String active = HOME;
    public static boolean opened;
    public static List<String> catalog = List.of();
    public static List<ScriptLog.Issue> issues = List.of();
    public static List<ScriptLog.Slice> slices = List.of();
    /** Строки под активными ошибками: перезагрузки, старые ошибки, уведомления. */
    public static final List<Note> history = new ArrayList<>();

    /** Одна строка истории. Код хранится, чтобы старую ошибку можно было открыть справа. */
    public static final class Note {
        public final String title;
        public final String body;
        public final String file;
        public final int line;
        public final int firstLine;
        public final List<String> lines;

        public Note(String title, String body, String file, int line, int firstLine, List<String> lines) {
            this.title = title;
            this.body = body;
            this.file = file == null ? "" : file;
            this.line = line;
            this.firstLine = firstLine;
            this.lines = lines == null ? List.of() : lines;
        }
    }
    public static final Map<String, ScriptDocument> docs = new LinkedHashMap<>();
    private static final Map<String, List<StudioLivePacket.Peer>> peers = new LinkedHashMap<>();
    /** Живые тексты комнат с сервера (чтобы в Журнале видеть правки других редакторов в реальном времени). */
    private static final Map<String, List<String>> liveLines = new LinkedHashMap<>();
    /** Напоминание: ресурсы в scriptcraft/resources/ были изменены и ждут перезагрузки. */
    public static boolean resourcesDirty = false;
    /** Последний открытый скрипт (чтобы при переходе в Журнал редактор не выпадал из комнаты). */
    public static String lastScriptTab;
    /** Состояние проводника scriptcraft/. */
    public static String explorerDir = "scripts";
    /** Текущая папка в режиме сетки проводника (пусто = корень scripts + resources). */
    public static String explorerGridDir = "";
    public static List<StudioExplorerPacket.Entry> explorerEntries = List.of();
    public static List<StudioExplorerPacket.ActiveEditor> activeEditors = List.of();
    public static List<StudioExplorerPacket.PeerPresence> explorerPeers = List.of();
    /** Полное дерево проекта, персистентные блокировки и корзина .trash/ (Explorer 2.0). */
    public static List<StudioExplorerPacket.TreeItem> projectTree = List.of();
    public static final Map<String, StudioExplorerPacket.LockInfo> explorerLocks = new LinkedHashMap<>();
    public static final Map<String, Integer> resourcePriorities = new LinkedHashMap<>();
    public static final List<StudioExplorerPacket.RangeLockInfo> rangeLocks = new ArrayList<>();
    public static List<StudioExplorerPacket.TrashItem> explorerTrash = List.of();
    public static boolean canAdminUnlock = false;
    public static final java.util.Set<String> expandedDirs = new java.util.LinkedHashSet<>(List.of("scripts", "resources"));
    public static final List<String> visibleExplorerOrder = new ArrayList<>();
    public static final Deque<String> dirBack = new ArrayDeque<>();
    public static final Deque<String> dirForward = new ArrayDeque<>();
    public static String selectedExplorerPath;
    public static final java.util.Set<String> selectedExplorerPaths = new java.util.LinkedHashSet<>();
    public static String explorerAnchorPath;
    public static final List<String> explorerClipPaths = new ArrayList<>();
    public static boolean explorerClipCut = false;
    private static int imageSeq;
    /** Данные профайлера с сервера. */
    public static com.scriptcraft.network.ProfilerPacket.Data profilerData;
    public static int profilerSort = 0; // 0 = ms/s, 1 = avg, 2 = max, 3 = calls
    /** История версий открытого скрипта. */
    public static boolean historyOpen = false;
    /** Режим визуального конструктора экранов (GUI Builder) для активного .sc скрипта. */
    public static boolean guiEditorMode = false;
    public static String historyScript = "";
    public static int historyRetentionDays = 3;
    public static List<com.scriptcraft.network.ScriptHistoryPacket.Entry> historyEntries = List.of();
    public static String historySelectedId = "";
    public static String historyPreviewText = "";
    /** Предыдущая ревизия относительно выбранного снимка — база для Diff (+ зелёный / - красный). */
    public static String historyBaseText = "";
    public static boolean historyHasBase = false;

    private StudioSession() {
    }

    public static void reset() {
        maximized = true;
        minimized = false;
        placed = false;
        active = HOME;
        opened = false;
        catalog = List.of();
        issues = List.of();
        slices = List.of();
        history.clear();
        docs.clear();
        peers.clear();
        liveLines.clear();
        resourcesDirty = false;
        lastScriptTab = null;
        explorerDir = "scripts";
        explorerGridDir = "";
        explorerEntries = List.of();
        activeEditors = List.of();
        explorerPeers = List.of();
        projectTree = List.of();
        explorerLocks.clear();
        rangeLocks.clear();
        explorerTrash = List.of();
        canAdminUnlock = false;
        expandedDirs.clear();
        expandedDirs.add("scripts");
        expandedDirs.add("resources");
        visibleExplorerOrder.clear();
        dirBack.clear();
        dirForward.clear();
        selectedExplorerPath = null;
        selectedExplorerPaths.clear();
        explorerAnchorPath = null;
        explorerClipPaths.clear();
        explorerClipCut = false;
        profilerData = null;
        historyOpen = false;
        guiEditorMode = false;
        historyScript = "";
        historyEntries = List.of();
        historySelectedId = "";
        historyPreviewText = "";
        historyBaseText = "";
        historyHasBase = false;
        StudioAnimEditor.reset();
        StudioAudioPlayer.stopAndRelease();
        StudioSync.reset();
        ScriptDataPacket.clearClientBuffers();
        StudioLivePacket.clearClientBuffers();
        StudioExplorerPacket.clearClientBuffers();
    }

    public static void journal(List<ScriptLog.Issue> nextIssues, List<ScriptLog.Slice> nextSlices) {
        for (ScriptLog.Issue old : issues) {
            boolean still = false;
            for (ScriptLog.Issue next : nextIssues) {
                if (next.file().equals(old.file()) && next.line() == old.line() && next.reason().equals(old.reason())) {
                    still = true;
                    break;
                }
            }
            if (!still) {
                ScriptLog.Slice slice = null;
                for (ScriptLog.Slice candidate : slices) {
                    if (candidate.name().equals(old.file())) {
                        slice = candidate;
                        break;
                    }
                }
                String title = old.file().isEmpty() ? old.reason() : old.file() + ":" + old.line();
                history.add(new Note(title, old.reason(), old.file(), old.line(),
                        slice == null ? 1 : slice.firstLine(),
                        slice == null ? List.of() : List.copyOf(slice.lines())));
                while (history.size() > 40) {
                    history.remove(0);
                }
            }
        }
        issues = List.copyOf(nextIssues);
        slices = List.copyOf(nextSlices);
        if (!opened) {
            opened = true;
            active = issues.isEmpty() ? HOME : JOURNAL;
        }
    }

    /** Перемещает открытую вкладку документа на новую позицию {@code targetIndex} в {@link #docs}. */
    public static void reorderDocTab(String tabId, int targetIndex) {
        if (tabId == null || !docs.containsKey(tabId) || docs.size() <= 1) return;
        List<Map.Entry<String, ScriptDocument>> entries = new ArrayList<>(docs.entrySet());
        int curIdx = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).getKey().equals(tabId)) {
                curIdx = i;
                break;
            }
        }
        if (curIdx < 0) return;
        int dst = Math.max(0, Math.min(entries.size() - 1, targetIndex));
        if (curIdx == dst) return;
        Map.Entry<String, ScriptDocument> moved = entries.remove(curIdx);
        entries.add(dst, moved);
        docs.clear();
        for (Map.Entry<String, ScriptDocument> e : entries) {
            docs.put(e.getKey(), e.getValue());
        }
    }

    public static ScriptDocument openScript(String name) {
        lastScriptTab = name;
        ScriptDocument existing = docs.get(name);
        if (existing != null) {
            active = name;
            return existing;
        }
        ScriptDocument created = new ScriptDocument(name);
        docs.put(name, created);
        active = name;
        return created;
    }

    public static void acceptText(String name, String text, long revision, int flags) {
        ScriptDocument doc = docs.get(name);
        if (doc == null) {
            return;
        }
        if ((flags & ScriptDataPacket.READ_ERROR) != 0) {
            if (!doc.loaded && !doc.dirty()) {
                docs.remove(name);
                if (name.equals(lastScriptTab)) {
                    lastScriptTab = docs.keySet().stream().findFirst().orElse(null);
                }
                if (name.equals(active)) {
                    active = HOME;
                }
            }
            return;
        }
        boolean live = (flags & ScriptDataPacket.LIVE) != 0;
        boolean force = (flags & ScriptDataPacket.FORCE) != 0;
        boolean disk = (flags & ScriptDataPacket.DISK) != 0;
        boolean stale = (flags & ScriptDataPacket.STALE) != 0;
        doc.live = live;
        if (!force && doc.loaded && doc.dirty()) {
            return;
        }
        boolean changed = !doc.loaded || !text.equals(doc.text());
        if (changed) {
            doc.replaceFromServer(text, disk);
            if (stale) {
                ClientToasts.push(Messages.toast("studio.stale"));
            }
        } else if (disk) {
            doc.saved = doc.text();
        }
        if (doc.pendingJumpLine > 0 && doc.loaded) {
            doc.jumpToLine(doc.pendingJumpLine);
        }
        doc.revision = revision;
        doc.live = live;
        StudioSync.arm(doc);
    }

    public static void setPeers(String file, List<StudioLivePacket.Peer> list) {
        if (list == null || list.isEmpty()) {
            peers.remove(file);
            return;
        }
        peers.put(file, List.copyOf(list));
    }

    public static List<StudioLivePacket.Peer> peers(String file) {
        return peers.getOrDefault(file, List.of());
    }

    public static void clearPeers() {
        peers.clear();
        liveLines.clear();
    }

    public static void setLiveText(String file, String text) {
        if (file == null || file.isEmpty() || text == null) {
            return;
        }
        String norm = text.replace("\r\n", "\n").replace('\r', '\n');
        liveLines.put(file, List.of(norm.split("\n", -1)));
    }

    public static List<String> liveLines(String file) {
        ScriptDocument doc = docs.get(file);
        if (doc != null && doc.loaded && !doc.lines.isEmpty()) {
            return doc.lines;
        }
        return liveLines.get(file);
    }

    public static String serverLuckPerms = "NONE";

    public static void catalog(List<String> names, String lpPresence) {
        catalog = new ArrayList<>(names);
        serverLuckPerms = lpPresence == null || lpPresence.isBlank() ? "NONE" : lpPresence;
    }

    public static void acceptExplorerDir(StudioExplorerPacket.DirView view) {
        if ("$animations".equals(view.dir())) {
            StudioAnimEditor.acceptServerFiles(view.entries());
            return;
        }
        explorerDir = view.dir() == null ? "" : view.dir();
        explorerEntries = List.copyOf(view.entries());
        activeEditors = List.copyOf(view.editors());
        if (projectTree.isEmpty()) {
            java.util.Set<String> valid = new java.util.HashSet<>();
            for (StudioExplorerPacket.Entry e : explorerEntries) {
                valid.add(explorerDir.isEmpty() ? e.name() : explorerDir + "/" + e.name());
            }
            selectedExplorerPaths.retainAll(valid);
            if (selectedExplorerPath != null && !valid.contains(selectedExplorerPath)) {
                selectedExplorerPath = selectedExplorerPaths.stream().reduce((a, b) -> b).orElse(null);
            }
            if (explorerAnchorPath != null && !valid.contains(explorerAnchorPath)) {
                explorerAnchorPath = selectedExplorerPath;
            }
        }
    }

    /** Прямой приоритет загрузки, заданный на конкретный файл/папку в resources/ (0 = не задан). */
    public static int directResourcePriority(String explorerPath) {
        if (explorerPath == null || explorerPath.isEmpty()) return 0;
        String norm = explorerPath.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        Integer v = resourcePriorities.get(norm);
        return v != null ? v : 0;
    }

    /** Эффективный приоритет загрузки (прямой или унаследованный от родительской папки в resources/). */
    public static int effectiveResourcePriority(String explorerPath) {
        if (explorerPath == null || explorerPath.isEmpty() || resourcePriorities.isEmpty()) return 0;
        String cur = explorerPath.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        while (!cur.isEmpty()) {
            Integer v = resourcePriorities.get(cur);
            if (v != null && v > 0) return v;
            int sl = cur.lastIndexOf('/');
            if (sl <= 0) break;
            cur = cur.substring(0, sl);
        }
        return 0;
    }

    public static void acceptExplorerTree(StudioExplorerPacket.TreeSnapshot snap) {
        if (snap == null) return;
        projectTree = List.copyOf(snap.items());
        explorerLocks.clear();
        for (StudioExplorerPacket.LockInfo lk : snap.locks()) {
            explorerLocks.put(lk.path(), lk);
        }
        rangeLocks.clear();
        if (snap.rangeLocks() != null) {
            rangeLocks.addAll(snap.rangeLocks());
        }
        explorerTrash = List.copyOf(snap.trash());
        canAdminUnlock = snap.canAdminUnlock();
        resourcePriorities.clear();
        if (snap.resourcePriorities() != null) {
            resourcePriorities.putAll(snap.resourcePriorities());
        }
        java.util.Set<String> valid = new java.util.HashSet<>(projectTree.size());
        for (StudioExplorerPacket.TreeItem it : projectTree) {
            valid.add(it.path());
        }
        selectedExplorerPaths.retainAll(valid);
        if (selectedExplorerPath != null && !valid.contains(selectedExplorerPath)) {
            selectedExplorerPath = selectedExplorerPaths.stream().reduce((a, b) -> b).orElse(null);
        }
        if (explorerAnchorPath != null && !valid.contains(explorerAnchorPath)) {
            explorerAnchorPath = selectedExplorerPath;
        }
    }

    /** Возвращает прямую или унаследованную от родительской папки блокировку для пути (либо null). */
    public static StudioExplorerPacket.LockInfo findLock(String rawPath) {
        if (explorerLocks.isEmpty()) return null;
        if (rawPath == null || rawPath.isEmpty() || "*".equals(rawPath)) {
            return explorerLocks.get("*");
        }
        String cur = com.scriptcraft.studio.StudioExplorer.normalizeRel(rawPath);
        while (!cur.isEmpty()) {
            StudioExplorerPacket.LockInfo lk = explorerLocks.get(cur);
            if (lk != null) return lk;
            int sl = cur.lastIndexOf('/');
            cur = sl < 0 ? "" : cur.substring(0, sl);
        }
        return explorerLocks.get("*");
    }

    public static String docRelPath(ScriptDocument doc) {
        if (doc == null || doc.name == null) return "";
        return com.scriptcraft.studio.StudioExplorer.normalizeRel(
                doc.name.startsWith("@") ? doc.name.substring(1) : ("scripts/" + doc.name));
    }

    public static StudioExplorerPacket.LockInfo findForeignLock(String rawPath, java.util.UUID selfId, int requiredPerm) {
        StudioExplorerPacket.LockInfo lk = findLock(rawPath);
        if (lk != null && (selfId == null || !lk.ownerId().equals(selfId)) && !lk.hasPerm(requiredPerm)) {
            return lk;
        }
        return null;
    }

    public static StudioExplorerPacket.LockInfo findForeignDescendantLock(String folderPath, java.util.UUID selfId, int requiredPerm) {
        StudioExplorerPacket.LockInfo direct = findForeignLock(folderPath, selfId, requiredPerm);
        if (direct != null) {
            return direct;
        }
        String norm = com.scriptcraft.studio.StudioExplorer.normalizeRel(folderPath);
        String prefix = (norm.isEmpty() || "*".equals(norm)) ? "" : norm + "/";
        for (StudioExplorerPacket.LockInfo lk : explorerLocks.values()) {
            if ((prefix.isEmpty() || lk.path().equals(norm) || lk.path().startsWith(prefix))
                    && (selfId == null || !lk.ownerId().equals(selfId))
                    && !lk.hasPerm(requiredPerm)) {
                return lk;
            }
        }
        return null;
    }

    public static StudioExplorerPacket.LockInfo findDocForeignLock(ScriptDocument doc, java.util.UUID selfId) {
        return findDocForeignLock(doc, selfId, com.scriptcraft.network.StudioExplorerPacket.PERM_EDIT);
    }

    public static StudioExplorerPacket.LockInfo findDocForeignLock(ScriptDocument doc, java.util.UUID selfId, int requiredPerm) {
        if (doc == null || doc.name == null) return null;
        String rel = docRelPath(doc);
        StudioExplorerPacket.LockInfo lk = findLock(rel);
        if (lk != null && (selfId == null || !lk.ownerId().equals(selfId)) && !lk.hasPerm(requiredPerm)) {
            return lk;
        }
        return null;
    }

    public static List<StudioExplorerPacket.RangeLockInfo> docRangeLocks(ScriptDocument doc) {
        if (doc == null || rangeLocks.isEmpty()) return List.of();
        String rel = docRelPath(doc);
        if (rel.isEmpty()) return List.of();
        List<StudioExplorerPacket.RangeLockInfo> out = null;
        for (StudioExplorerPacket.RangeLockInfo rl : rangeLocks) {
            if (rel.equals(rl.path())) {
                if (out == null) out = new ArrayList<>(4);
                out.add(rl);
            }
        }
        return out == null ? List.of() : out;
    }

    public static int countRangeLocksOnPath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty() || rangeLocks.isEmpty()) return 0;
        String rel = com.scriptcraft.studio.StudioExplorer.normalizeRel(rawPath);
        int c = 0;
        for (StudioExplorerPacket.RangeLockInfo rl : rangeLocks) {
            if (rel.equals(rl.path())) c++;
        }
        return c;
    }

    public static StudioExplorerPacket.RangeLockInfo findOverlappingRangeLock(ScriptDocument doc, int fromLine, int toLine) {
        if (doc == null || rangeLocks.isEmpty()) return null;
        String rel = docRelPath(doc);
        int lo = Math.min(fromLine, toLine);
        int hi = Math.max(fromLine, toLine);
        for (StudioExplorerPacket.RangeLockInfo rl : rangeLocks) {
            if (rel.equals(rl.path()) && lo <= rl.endLine() && hi >= rl.startLine()) {
                return rl;
            }
        }
        return null;
    }

    public static StudioExplorerPacket.RangeLockInfo findForeignRangeLockInSpan(ScriptDocument doc, java.util.UUID selfId,
                                                                                int fromLine, int toLine) {
        if (doc == null || rangeLocks.isEmpty()) return null;
        String rel = docRelPath(doc);
        int lo = Math.min(fromLine, toLine);
        int hi = Math.max(fromLine, toLine);
        for (StudioExplorerPacket.RangeLockInfo rl : rangeLocks) {
            if (rel.equals(rl.path())
                    && (selfId == null || !selfId.equals(rl.ownerId()))
                    && lo <= rl.endLine() && hi >= rl.startLine()) {
                return rl;
            }
        }
        return null;
    }

    /**
     * Вычисляет диапазон строк [startLine, endLine] (0-based) для блокировки/разблокировки по Ctrl+L в редакторе:
     * 1) если выделен текст — выделенные строки;
     * 2) если курсор внутри уже заблокированного поля — это поле (для мгновенной разблокировки);
     * 3) если курсор на заголовке блока с двоеточием (command / function / on / screen / hud / if ...) — весь блок по отступу;
     * 4) иначе текущая строка.
     */
    public static int[] computeSmartRangeToToggle(ScriptDocument doc) {
        if (doc == null || doc.lines.isEmpty()) return new int[]{0, 0};
        ScriptDocument.Range r = doc.range();
        if (r != null) {
            int s = Math.max(0, Math.min(r.fromLine(), doc.lines.size() - 1));
            int e = Math.max(s, Math.min(r.toLine(), doc.lines.size() - 1));
            if (e > s && r.toCol() == 0) {
                e--;
            }
            return new int[]{s, e};
        }
        int cur = Math.max(0, Math.min(doc.line, doc.lines.size() - 1));
        StudioExplorerPacket.RangeLockInfo existing = findOverlappingRangeLock(doc, cur, cur);
        if (existing != null) {
            return new int[]{existing.startLine(), existing.endLine()};
        }
        String head = stripInlineComment(doc.lines.get(cur)).stripTrailing();
        if (head.endsWith(":")) {
            int baseIndent = indentColumns(doc.lines.get(cur));
            int lastBlockLine = cur;
            for (int i = cur + 1; i < doc.lines.size(); i++) {
                String raw = doc.lines.get(i);
                String trimmed = raw.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int ind = indentColumns(raw);
                if (ind > baseIndent) {
                    lastBlockLine = i;
                } else {
                    break;
                }
            }
            if (lastBlockLine > cur) {
                return new int[]{cur, lastBlockLine};
            }
        }
        return new int[]{cur, cur};
    }

    private static String stripInlineComment(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && (i == 0 || line.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
            } else if (c == '#' && !inQuotes) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static int indentColumns(String line) {
        int cols = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\t') cols += 4;
            else if (c == ' ') cols++;
            else break;
        }
        return cols;
    }

    /** Мгновенно сдвигает локальные координаты полей на клиенте при вставке/удалении строк до прихода ответа сервера. */
    public static void shiftLocalRangeLocks(ScriptDocument doc, java.util.UUID selfId, int editAtLine, int lineDelta, boolean enterAtColZero) {
        if (doc == null || lineDelta == 0 || rangeLocks.isEmpty()) return;
        String rel = docRelPath(doc);
        int maxIdx = Math.max(0, doc.lines.size() - 1);
        for (int i = 0; i < rangeLocks.size(); i++) {
            StudioExplorerPacket.RangeLockInfo rl = rangeLocks.get(i);
            if (!rel.equals(rl.path())) continue;
            if (rl.startLine() > editAtLine || (enterAtColZero && rl.startLine() == editAtLine)) {
                int ns = Math.max(0, Math.min(maxIdx, rl.startLine() + lineDelta));
                int ne = Math.max(ns, Math.min(maxIdx, rl.endLine() + lineDelta));
                rangeLocks.set(i, new StudioExplorerPacket.RangeLockInfo(
                        rl.id(), rl.path(), ns, ne, rl.ownerId(), rl.ownerName(), rl.lockedAt()));
            } else if (selfId != null && selfId.equals(rl.ownerId())
                    && editAtLine >= rl.startLine() && editAtLine <= rl.endLine()) {
                int ns = Math.max(0, Math.min(maxIdx, rl.startLine()));
                int ne = Math.max(ns, Math.min(maxIdx, rl.endLine() + lineDelta));
                rangeLocks.set(i, new StudioExplorerPacket.RangeLockInfo(
                        rl.id(), rl.path(), ns, ne, rl.ownerId(), rl.ownerName(), rl.lockedAt()));
            }
        }
    }

    public static boolean isTreeDir(String fullPath) {
        if (fullPath == null || fullPath.isEmpty()) return true;
        for (StudioExplorerPacket.TreeItem it : projectTree) {
            if (it.path().equals(fullPath)) return it.dir();
        }
        return false;
    }

    public static void clearExplorerSelection() {
        selectedExplorerPaths.clear();
        selectedExplorerPath = null;
        explorerAnchorPath = null;
    }

    public static void selectSingleExplorer(String fullPath) {
        selectedExplorerPaths.clear();
        if (fullPath != null && !fullPath.isEmpty()) {
            selectedExplorerPaths.add(fullPath);
            selectedExplorerPath = fullPath;
            explorerAnchorPath = fullPath;
        } else {
            selectedExplorerPath = null;
            explorerAnchorPath = null;
        }
    }

    public static void toggleExplorerSelection(String fullPath) {
        if (fullPath == null || fullPath.isEmpty()) return;
        if (selectedExplorerPaths.contains(fullPath)) {
            selectedExplorerPaths.remove(fullPath);
            selectedExplorerPath = selectedExplorerPaths.stream().reduce((a, b) -> b).orElse(null);
        } else {
            selectedExplorerPaths.add(fullPath);
            selectedExplorerPath = fullPath;
        }
        explorerAnchorPath = fullPath;
    }

    public static void selectExplorerRange(String targetPath, boolean keepExisting) {
        if (targetPath == null || targetPath.isEmpty()) return;
        List<String> all = currentExplorerFullPaths();
        int idxB = all.indexOf(targetPath);
        int idxA = explorerAnchorPath != null ? all.indexOf(explorerAnchorPath) : -1;
        if (idxB < 0) {
            selectSingleExplorer(targetPath);
            return;
        }
        if (idxA < 0) {
            idxA = idxB;
            explorerAnchorPath = targetPath;
        }
        if (!keepExisting) {
            selectedExplorerPaths.clear();
        }
        int lo = Math.min(idxA, idxB);
        int hi = Math.max(idxA, idxB);
        for (int i = lo; i <= hi; i++) {
            selectedExplorerPaths.add(all.get(i));
        }
        selectedExplorerPath = targetPath;
    }

    public static void selectAllExplorer() {
        List<String> all = currentExplorerFullPaths();
        selectedExplorerPaths.clear();
        selectedExplorerPaths.addAll(all);
        if (!all.isEmpty()) {
            selectedExplorerPath = all.get(all.size() - 1);
            if (explorerAnchorPath == null) explorerAnchorPath = all.get(0);
        }
    }

    public static List<String> currentExplorerFullPaths() {
        if (!visibleExplorerOrder.isEmpty()) {
            return List.copyOf(visibleExplorerOrder);
        }
        String cur = explorerDir == null ? "" : explorerDir;
        List<String> out = new ArrayList<>(explorerEntries.size());
        for (StudioExplorerPacket.Entry e : explorerEntries) {
            out.add(cur.isEmpty() ? e.name() : cur + "/" + e.name());
        }
        return out;
    }

    public static boolean isExplorerSelected(String fullPath) {
        return fullPath != null && selectedExplorerPaths.contains(fullPath);
    }

    public static ScriptDocument openGenericFile(String relPath) {
        String key = "@" + relPath;
        ScriptDocument existing = docs.get(key);
        if (existing != null) {
            active = key;
            return existing;
        }
        ScriptDocument created = new ScriptDocument(key);
        created.genericFile = true;
        docs.put(key, created);
        active = key;
        return created;
    }

    public static void acceptExplorerFile(StudioExplorerPacket.FileView view) {
        if ("$res_dirty".equals(view.renamedFrom())) {
            boolean nextDirty = "1".equals(view.path());
            boolean becameDirty = nextDirty && !resourcesDirty;
            resourcesDirty = nextDirty;
            if (becameDirty) {
                ClientToasts.push(Messages.toast("studio.res_changed_hint"));
            }
            return;
        }
        if ("$anim_open".equals(view.renamedFrom())) {
            StudioAnimEditor.acceptLoadedJson(view.path(), new String(view.data(), StandardCharsets.UTF_8));
            return;
        }
        if ("$inline_audio".equals(view.renamedFrom())) {
            StudioAudioPlayer.acceptInlineBytes(view.path(), view.data());
            return;
        }
        if ("$read_error".equals(view.renamedFrom())) {
            String errKey = "@" + view.path();
            ScriptDocument failed = docs.get(errKey);
            if (failed != null && !failed.loaded && !failed.dirty()) {
                docs.remove(errKey);
                if (errKey.equals(active)) {
                    active = HOME;
                }
            }
            return;
        }
        // Уведомление о переименовании / включении-выключении / удалении файла
        if (view.renamedFrom() != null && !view.renamedFrom().isEmpty()) {
            handleRemoteRename(view.renamedFrom(), view.path());
            return;
        }
        String key = "@" + view.path();
        ScriptDocument doc = docs.get(key);
        if (doc == null) {
            return;
        }
        if (view.binary()) {
            if (com.scriptcraft.studio.StudioExplorer.isAudioName(view.path())) {
                doc.isAudio = true;
                doc.audioBytes = view.data();
                doc.loaded = true;
                doc.saved = "";
                return;
            }
            try {
                NativeImage img = NativeImage.read(new ByteArrayInputStream(view.data()));
                DynamicTexture tex = new DynamicTexture(img);
                ResourceLocation id = new ResourceLocation(ScriptCraft.MODID, "explorer_img/" + (++imageSeq));
                Minecraft.getInstance().getTextureManager().register(id, tex);
                doc.isImage = true;
                doc.imageId = id;
                doc.imageW = img.getWidth();
                doc.imageH = img.getHeight();
                doc.loaded = true;
                doc.saved = "";
            } catch (Exception e) {
                ClientToasts.push(("ru".equals(com.scriptcraft.lang.Messages.language()) ? "Ошибка картинки: " : "Image error: ") + e.getMessage());
            }
            return;
        }
        String text = new String(view.data(), StandardCharsets.UTF_8);
        doc.load(text);
    }

    private static void handleRemoteRename(String oldRel, String newRel) {
        String oldKey = oldRel.startsWith("scripts/") && oldRel.endsWith(".sc")
                ? oldRel.substring("scripts/".length()) : "@" + oldRel;
        String newKey = newRel == null || newRel.isEmpty() ? null
                : (newRel.startsWith("scripts/") && newRel.endsWith(".sc")
                ? newRel.substring("scripts/".length()) : "@" + newRel);

        ScriptDocument doc = docs.get(oldKey);
        if (doc == null) {
            return;
        }
        if (newKey == null) {
            // Файл удалён: оставляем как черновик, если есть несохранённые правки, иначе закрываем
            if (!doc.dirty()) {
                docs.remove(oldKey);
                if (oldKey.equals(active)) active = HOME;
            }
            return;
        }
        // Переименовываем вкладку в реальном времени с сохранением порядка вкладок и текста
        Map<String, ScriptDocument> rebuilt = new LinkedHashMap<>();
        for (Map.Entry<String, ScriptDocument> entry : docs.entrySet()) {
            if (entry.getKey().equals(oldKey)) {
                doc.name = newKey;
                rebuilt.put(newKey, doc);
            } else {
                rebuilt.put(entry.getKey(), entry.getValue());
            }
        }
        docs.clear();
        docs.putAll(rebuilt);
        if (oldKey.equals(active)) {
            active = newKey;
        }
        List<StudioLivePacket.Peer> oldPeers = peers.remove(oldKey);
        if (oldPeers != null) {
            peers.put(newKey, oldPeers);
        }
    }

    /** Одна строка истории. Повтор подряд не копится. */
    public static void remember(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        String plain = com.scriptcraft.util.TextFormat.stripAllFormatting(text).strip();
        if (plain.isEmpty()) {
            return;
        }
        if (!history.isEmpty() && history.get(history.size() - 1).body.equals(plain)) {
            return;
        }
        history.add(new Note(plain, plain, "", 0, 1, List.of()));
        while (history.size() > 40) {
            history.remove(0);
        }
    }

    public static void acceptProfiler(com.scriptcraft.network.ProfilerPacket.Data data) {
        profilerData = data;
    }

    public static void acceptExplorerPresence(StudioExplorerPacket.PresenceList list) {
        explorerPeers = list == null ? List.of() : List.copyOf(list.peers());
    }

    public static void acceptHistoryList(com.scriptcraft.network.ScriptHistoryPacket.ListView view) {
        historyScript = view.scriptName();
        historyRetentionDays = view.retentionDays();
        historyEntries = List.copyOf(view.entries());
        if (historyEntries.isEmpty()) {
            historySelectedId = "";
            historyPreviewText = "";
            historyBaseText = "";
            historyHasBase = false;
        } else {
            boolean still = false;
            for (var e : historyEntries) {
                if (e.id().equals(historySelectedId)) {
                    still = true;
                    break;
                }
            }
            if (!still) {
                historySelectedId = historyEntries.get(0).id();
                historyPreviewText = "";
                historyBaseText = "";
                historyHasBase = false;
                com.scriptcraft.network.ModNetwork.sendToServer(
                        new com.scriptcraft.network.ScriptHistoryPacket.Request(
                                com.scriptcraft.network.ScriptHistoryPacket.PREVIEW, historyScript, historySelectedId));
            }
        }
    }

    public static void acceptHistoryPreview(com.scriptcraft.network.ScriptHistoryPacket.PreviewView view) {
        if (!view.scriptName().equals(historyScript)) return;
        String baseTag = "$base:" + historySelectedId;
        if (view.snapshotId().equals(baseTag)) {
            historyBaseText = view.text() == null ? "" : view.text();
            historyHasBase = !historyBaseText.isEmpty();
            return;
        }
        if (view.snapshotId().equals(historySelectedId)) {
            historyPreviewText = view.text() == null ? "" : view.text();
        }
    }
}
