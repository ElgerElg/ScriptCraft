package com.scriptcraft.client;

import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.StudioExplorerPacket;
import com.scriptcraft.studio.StudioExplorer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Клиентское ядро Проводника 2.0 для ScriptCraft Studio:
 * — Иерархическое дерево проекта с Compact Folders (схлопывание пустых одиночных цепочек папок);
 * — Живой нечёткий фильтр с подсветкой совпавших символов;
 * — Модальное окно Quick Open (Ctrl+P) по всем файлам проекта и @символам скриптов;
 * — Парсер Структуры (Outline) открытого .sc скрипта и группировка Ассетов;
 * — Умная генерация кода при перетаскивании файлов из проводника прямо в редактор (Smart Asset Drop);
 * — Всплывающая карточка предпросмотра при наведении (0.4 сек).
 */
@OnlyIn(Dist.CLIENT)
public final class StudioExplorerHelper {
    private static final int GOLD = 0xFFF0B85B;
    private static final int ACCENT = 0xFF58A6FF;
    private static final int GREEN = 0xFF4CC38A;
    private static final int RED = 0xFFE56B6F;
    private static final int PURPLE = 0xFFC084FC;
    private static final int TEXT = 0xFFE8EDF5;
    private static final int MUTED = 0xFF8A96AA;
    private static final int EDGE = 0xFF2B364A;
    private static final int EDGE_HOT = 0xFF425474;
    private static final int ROW_HOT = 0xFF27344A;

    private StudioExplorerHelper() {
    }

    // =========================================================================
    //  1. ДЕРЕВО ФАЙЛОВ + COMPACT FOLDERS + НЕЧЁТКИЙ ПОИСК
    // =========================================================================

    public record TreeRow(
            String fullPath,
            String toggleDirPath,
            String displayName,
            String parentHint,
            boolean dir,
            boolean expanded,
            int depth,
            long size,
            long modifiedMs,
            int[] matchIndices
    ) {
    }

    private static final class DirNode {
        final String path;
        final String name;
        long modifiedMs;
        final Map<String, DirNode> subDirs = new LinkedHashMap<>();
        final List<StudioExplorerPacket.TreeItem> files = new ArrayList<>();

        DirNode(String path, String name) {
            this.path = path;
            this.name = name;
        }
    }

    public static List<TreeRow> buildTreeRows(List<StudioExplorerPacket.TreeItem> tree,
                                              Set<String> expandedDirs,
                                              String rawFilter) {
        String filter = rawFilter == null ? "" : rawFilter.strip();
        if (tree == null || tree.isEmpty()) {
            // Запасной вывод на первом кадре, пока TreeSnapshot ещё летит с сервера
            List<TreeRow> fb = new ArrayList<>();
            String cur = StudioSession.explorerDir == null ? "" : StudioSession.explorerDir;
            for (StudioExplorerPacket.Entry e : StudioSession.explorerEntries) {
                String fp = cur.isEmpty() ? e.name() : cur + "/" + e.name();
                if (!filter.isEmpty() && fuzzyMatch(e.name(), filter) == null) continue;
                fb.add(new TreeRow(fp, fp, e.name(), "", e.dir(), expandedDirs.contains(fp), 0,
                        e.size(), 0L, filter.isEmpty() ? null : fuzzyMatch(e.name(), filter)));
            }
            return fb;
        }

        if (!filter.isEmpty()) {
            return buildFilteredRows(tree, filter);
        }

        DirNode root = new DirNode("", "");
        for (StudioExplorerPacket.TreeItem it : tree) {
            String p = it.path();
            if (p == null || p.isEmpty()) continue;
            String[] parts = p.split("/");
            DirNode cur = root;
            StringBuilder built = new StringBuilder();
            int dirLimit = it.dir() ? parts.length : parts.length - 1;
            for (int i = 0; i < dirLimit; i++) {
                if (i > 0) built.append('/');
                built.append(parts[i]);
                String dp = built.toString();
                String dn = parts[i];
                cur = cur.subDirs.computeIfAbsent(dn, k -> new DirNode(dp, dn));
                if (it.dir() && i == parts.length - 1) {
                    cur.modifiedMs = it.modifiedMs();
                }
            }
            if (!it.dir()) {
                cur.files.add(it);
            }
        }

        List<TreeRow> out = new ArrayList<>(Math.min(512, tree.size()));
        emitDirChildren(root, 0, expandedDirs, out);
        return out;
    }

    private static void emitDirChildren(DirNode parent, int depth, Set<String> expandedDirs, List<TreeRow> out) {
        List<DirNode> dirs = new ArrayList<>(parent.subDirs.values());
        dirs.sort(Comparator.comparing(d -> d.name.toLowerCase(Locale.ROOT)));

        for (DirNode d : dirs) {
            boolean exp = expandedDirs.contains(d.path);
            DirNode tail = d;
            StringBuilder compactName = new StringBuilder(d.name);
            if (exp) {
                // Compact Folders: если папка содержит ровно 1 подпапку и 0 файлов — схлопываем в a/b/c
                while (tail.files.isEmpty() && tail.subDirs.size() == 1) {
                    DirNode onlyChild = tail.subDirs.values().iterator().next();
                    expandedDirs.add(onlyChild.path);
                    compactName.append('/').append(onlyChild.name);
                    tail = onlyChild;
                }
            }
            out.add(new TreeRow(tail.path, d.path, compactName.toString(), "", true, exp,
                    depth, 0L, tail.modifiedMs, null));
            if (exp) {
                emitDirChildren(tail, depth + 1, expandedDirs, out);
            }
        }

        parent.files.sort(Comparator.comparing(f -> shortName(f.path()).toLowerCase(Locale.ROOT)));
        for (StudioExplorerPacket.TreeItem f : parent.files) {
            out.add(new TreeRow(f.path(), f.path(), shortName(f.path()), "", false, false,
                    depth, f.size(), f.modifiedMs(), null));
        }
    }

    private record ScoredRow(int score, TreeRow row) {
    }

    private static List<TreeRow> buildFilteredRows(List<StudioExplorerPacket.TreeItem> tree, String query) {
        List<ScoredRow> scored = new ArrayList<>();
        for (StudioExplorerPacket.TreeItem it : tree) {
            String name = shortName(it.path());
            int[] mName = fuzzyMatch(name, query);
            int score = -1;
            if (mName != null) {
                score = 200 - name.length() + consecutiveBonus(mName);
                if (name.toLowerCase(Locale.ROOT).startsWith(query.toLowerCase(Locale.ROOT))) {
                    score += 80;
                }
            } else {
                int[] mFull = fuzzyMatch(it.path(), query);
                if (mFull != null) {
                    score = 60 - Math.min(50, it.path().length() / 2);
                }
            }
            if (score >= 0) {
                if (!it.dir()) score += 15;
                int sl = it.path().lastIndexOf('/');
                String parentHint = sl > 0 ? it.path().substring(0, sl) : "";
                scored.add(new ScoredRow(score, new TreeRow(
                        it.path(), it.path(), name, parentHint, it.dir(), false,
                        0, it.size(), it.modifiedMs(), mName)));
            }
        }
        scored.sort((a, b) -> Integer.compare(b.score, a.score));
        List<TreeRow> out = new ArrayList<>(Math.min(250, scored.size()));
        for (int i = 0; i < scored.size() && i < 250; i++) {
            out.add(scored.get(i).row);
        }
        return out;
    }

    private static int consecutiveBonus(int[] idx) {
        int bonus = 0;
        for (int i = 1; i < idx.length; i++) {
            if (idx[i] == idx[i - 1] + 1) bonus += 12;
        }
        return bonus;
    }

    /** Возвращает индексы совпавших символов в {@code text} для {@code query}, либо null. */
    public static int[] fuzzyMatch(String text, String query) {
        if (text == null || query == null || query.isEmpty()) return null;
        String tl = text.toLowerCase(Locale.ROOT);
        String ql = query.toLowerCase(Locale.ROOT);
        int subIdx = tl.indexOf(ql);
        if (subIdx >= 0) {
            int[] res = new int[ql.length()];
            for (int i = 0; i < ql.length(); i++) res[i] = subIdx + i;
            return res;
        }
        int[] res = new int[ql.length()];
        int ti = 0;
        for (int qi = 0; qi < ql.length(); qi++) {
            char qc = ql.charAt(qi);
            if (qc == ' ') {
                res[qi] = -1;
                continue;
            }
            int found = tl.indexOf(qc, ti);
            if (found < 0) return null;
            res[qi] = found;
            ti = found + 1;
        }
        return res;
    }

    public static void drawHighlightedText(GuiGraphics g, Font font, String text, int[] matchIdx,
                                           int x, int y, int maxW, int baseCol, int hiCol) {
        if (maxW <= 6 || text == null || text.isEmpty()) return;
        String shown = trim(font, text, maxW);
        if (matchIdx == null || matchIdx.length == 0) {
            g.drawString(font, shown, x, y, baseCol, false);
            return;
        }
        int cx = x;
        int limit = shown.endsWith("..") ? Math.max(0, shown.length() - 2) : shown.length();
        for (int i = 0; i < shown.length(); i++) {
            String ch = String.valueOf(shown.charAt(i));
            boolean matched = i < limit && containsIndex(matchIdx, i);
            g.drawString(font, ch, cx, y, matched ? hiCol : baseCol, false);
            cx += font.width(ch);
        }
    }

    private static boolean containsIndex(int[] arr, int val) {
        for (int v : arr) {
            if (v == val) return true;
        }
        return false;
    }

    // =========================================================================
    //  2. СТРУКТУРА СКРИПТА (OUTLINE) И ВИРТУАЛЬНЫЕ АССЕТЫ
    // =========================================================================

    public record OutlineItem(String icon, String label, String kindTag, int line0, int endLine0, int color) {
    }

    public static List<OutlineItem> buildOutline(ScriptDocument doc, String rawFilter) {
        if (doc == null || !doc.loaded || doc.isImage || doc.isAudio || doc.lines.isEmpty()) {
            return List.of();
        }
        String filter = rawFilter == null ? "" : rawFilter.strip().toLowerCase(Locale.ROOT);
        List<OutlineItem> raw = new ArrayList<>();
        for (int i = 0; i < doc.lines.size(); i++) {
            String line = doc.lines.get(i);
            if (line.isBlank()) continue;
            String trimmed = line.strip();
            if (trimmed.startsWith("#")) continue;
            String low = trimmed.toLowerCase(Locale.ROOT);
            boolean topLevel = !line.startsWith(" ") && !line.startsWith("\t");

            String icon = null;
            String label = null;
            String tag = "";
            int col = TEXT;

            if (topLevel && low.startsWith("command ") && trimmed.endsWith(":")) {
                icon = "⌘";
                label = stripColon(trimmed.substring("command ".length()).strip());
                tag = "cmd";
                col = ACCENT;
            } else if (topLevel && low.startsWith("function ") && trimmed.endsWith(":")) {
                icon = "ƒ";
                label = stripColon(trimmed.substring("function ".length()).strip());
                tag = "fn";
                col = PURPLE;
            } else if (topLevel && low.startsWith("on ") && trimmed.endsWith(":")) {
                icon = "⚡";
                label = stripColon(trimmed);
                tag = "event";
                col = GOLD;
            } else if (topLevel && low.startsWith("define ") && trimmed.endsWith(":")) {
                icon = "◈";
                label = stripColon(trimmed.substring("define ".length()).strip());
                tag = "def";
                col = 0xFF38BDF8;
            } else if ((low.startsWith("open screen ") || low.startsWith("create hud ")) && trimmed.endsWith(":")) {
                icon = "⊞";
                label = stripColon(trimmed);
                tag = low.startsWith("open screen ") ? "gui" : "hud";
                col = GREEN;
            } else if (topLevel && (low.equals("options:") || low.equals("variables:"))) {
                icon = "⚙";
                label = stripColon(trimmed);
                tag = "cfg";
                col = MUTED;
            }

            if (icon != null && label != null) {
                if (filter.isEmpty() || label.toLowerCase(Locale.ROOT).contains(filter) || tag.contains(filter)) {
                    raw.add(new OutlineItem(icon, label, tag, i, doc.lines.size() - 1, col));
                }
            }
        }
        for (int i = 0; i < raw.size() - 1; i++) {
            OutlineItem cur = raw.get(i);
            int nextStart = raw.get(i + 1).line0();
            raw.set(i, new OutlineItem(cur.icon, cur.label, cur.kindTag, cur.line0, Math.max(cur.line0, nextStart - 1), cur.color));
        }
        return raw;
    }

    private static String stripColon(String s) {
        return s.endsWith(":") ? s.substring(0, s.length() - 1).strip() : s;
    }

    public enum AssetGroup {
        TEXTURES("🖼", "Текстуры", "Textures", 0xFF4CC38A),
        SOUNDS("♪", "Звуки (.ogg)", "Sounds (.ogg)", 0xFFF59E0B),
        MODELS("◈", "3D Модели", "3D Models", 0xFF38BDF8),
        ANIMS("✦", "Анимации", "Animations", 0xFFC084FC);

        public final String icon;
        public final String ru;
        public final String en;
        public final int color;

        AssetGroup(String icon, String ru, String en, int color) {
            this.icon = icon;
            this.ru = ru;
            this.en = en;
            this.color = color;
        }

        public String title() {
            return "ru".equals(Messages.language()) ? ru : en;
        }
    }

    public static AssetGroup classifyAsset(String path) {
        if (path == null) return null;
        String low = path.toLowerCase(Locale.ROOT);
        if (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg")) {
            return AssetGroup.TEXTURES;
        }
        if (low.endsWith(".ogg")) {
            return AssetGroup.SOUNDS;
        }
        if (low.endsWith(".geo.json") || low.endsWith(".animation.json")) {
            return AssetGroup.MODELS;
        }
        if (low.endsWith(".json") && (low.contains("player_animation") || low.contains("/animations/"))) {
            return AssetGroup.ANIMS;
        }
        return null;
    }

    // =========================================================================
    //  3. SMART ASSET DRAG & DROP (ГЕНЕРАЦИЯ КОДА В СКРИПТ)
    // =========================================================================

    public static String deriveTextureSpec(String relPath) {
        if (relPath == null) return "";
        String norm = relPath.replace('\\', '/');
        if (norm.startsWith("resources/assets/")) {
            String rest = norm.substring("resources/assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                return rest.substring(0, sl) + ":" + rest.substring(sl + 1);
            }
        }
        return norm;
    }

    public static String derivePlayerAnimId(String relPath) {
        String norm = relPath == null ? "" : relPath.replace('\\', '/');
        if (norm.startsWith("resources/assets/")) {
            String rest = norm.substring("resources/assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                String ns = rest.substring(0, sl);
                String after = rest.substring(sl + 1);
                if (after.startsWith("player_animations/")) after = after.substring("player_animations/".length());
                else if (after.startsWith("player_animation/")) after = after.substring("player_animation/".length());
                if (after.toLowerCase(Locale.ROOT).endsWith(".json")) {
                    after = after.substring(0, after.length() - 5);
                }
                return ns + ":" + after;
            }
        }
        String base = shortName(norm);
        if (base.toLowerCase(Locale.ROOT).endsWith(".json")) base = base.substring(0, base.length() - 5);
        return "scriptcraft:" + base;
    }

    public static boolean isInsideQuotes(ScriptDocument doc, int lineIdx, int colIdx) {
        if (doc == null || lineIdx < 0 || lineIdx >= doc.lines.size()) return false;
        String ln = doc.lines.get(lineIdx);
        int lim = Math.min(Math.max(0, colIdx), ln.length());
        int q = 0;
        for (int i = 0; i < lim; i++) {
            if (ln.charAt(i) == '"' && (i == 0 || ln.charAt(i - 1) != '\\')) {
                q++;
            }
        }
        return (q % 2) == 1;
    }

    private static boolean isInsideScreenOrHudBlock(ScriptDocument doc, int lineIdx) {
        if (doc == null || lineIdx < 0 || lineIdx >= doc.lines.size()) return false;
        for (int i = lineIdx; i >= 0; i--) {
            String ln = doc.lines.get(i);
            if (ln.isBlank() || ln.strip().startsWith("#")) continue;
            if (!ln.startsWith(" ") && !ln.startsWith("\t")) {
                String low = ln.strip().toLowerCase(Locale.ROOT);
                return low.startsWith("open screen ") || low.startsWith("create hud ");
            }
            String low = ln.strip().toLowerCase(Locale.ROOT);
            if ((low.startsWith("open screen ") || low.startsWith("create hud ")) && low.endsWith(":")) {
                return true;
            }
        }
        return false;
    }

    /** Строит умный фрагмент кода для вставки при перетаскивании файла из проводника в редактор. */
    public static String buildSmartSnippet(ScriptDocument targetDoc, String relPath, int dropLine, int dropCol) {
        if (relPath == null || relPath.isEmpty()) return "";
        String norm = StudioExplorer.normalizeRel(relPath);
        String low = norm.toLowerCase(Locale.ROOT);
        boolean inQuotes = isInsideQuotes(targetDoc, dropLine, dropCol);

        if (StudioExplorer.isAudioName(norm)) {
            String sndId = StudioAudioPlayer.deriveSoundId(norm);
            return inQuotes ? sndId : ("play sound \"" + sndId + "\" to player");
        }
        if (StudioExplorer.isImageName(norm)) {
            String texSpec = deriveTextureSpec(norm);
            if (inQuotes) return texSpec;
            TexturePreview.Image img = TexturePreview.lookupExplorer(norm);
            int w = img != null ? Math.min(128, img.width()) : 32;
            int h = img != null ? Math.min(128, img.height()) : 32;
            if (isInsideScreenOrHudBlock(targetDoc, dropLine)) {
                return "image \"" + texSpec + "\" at 0 0 size " + w + "x" + h;
            }
            String curLine = (targetDoc != null && dropLine >= 0 && dropLine < targetDoc.lines.size())
                    ? targetDoc.lines.get(dropLine).strip() : "";
            if (!curLine.isEmpty()) {
                return "\"" + texSpec + "\"";
            }
            return "image \"" + texSpec + "\" at 0 0 size " + w + "x" + h;
        }
        if (low.endsWith(".geo.json")) {
            String modelSpec = StudioGeoViewer.deriveSpec(norm);
            if (inQuotes) return modelSpec;
            String curLine = (targetDoc != null && dropLine >= 0 && dropLine < targetDoc.lines.size())
                    ? targetDoc.lines.get(dropLine).strip().toLowerCase(Locale.ROOT) : "";
            if (curLine.startsWith("model:") || curLine.startsWith("texture:")) {
                return " \"" + modelSpec + "\"";
            }
            return "define entity " + modelSpec + ":\n"
                    + "\tname: \"&63D Entity\"\n"
                    + "\tmodel: \"" + modelSpec + "\"\n"
                    + "\ttexture: \"" + modelSpec + "\"\n"
                    + "\tidle_animation: \"idle\"";
        }
        if (low.endsWith(".animation.json")) {
            String spec = StudioGeoViewer.deriveSpec(norm);
            return inQuotes ? spec : ("\"" + spec + "\"");
        }
        if (low.endsWith(".json") && (low.contains("player_animation") || low.contains("animations"))) {
            String animId = derivePlayerAnimId(norm);
            return inQuotes ? animId : ("play animation \"" + animId + "\" on player for all players first person");
        }
        if (low.endsWith(".sc")) {
            String scRel = norm.startsWith("scripts/") ? norm.substring("scripts/".length()) : norm;
            ScriptDocument other = StudioSession.docs.get(scRel);
            if (other != null && other.loaded) {
                for (String ln : other.lines) {
                    String t = ln.strip();
                    if (t.toLowerCase(Locale.ROOT).startsWith("function ") && t.contains("(")) {
                        String sig = stripColon(t.substring("function ".length()).strip());
                        int paren = sig.indexOf('(');
                        String fnName = sig.substring(0, paren).strip();
                        return fnName + "(player)";
                    }
                }
            }
            return inQuotes ? scRel : ("# -> " + scRel);
        }
        return inQuotes ? norm : ("\"" + norm + "\"");
    }

    // =========================================================================
    //  4. КАРТОЧКА HOVER-ПРЕДПРОСМОТРА (0.4 СЕК)
    // =========================================================================

    public static void renderHoverCard(GuiGraphics g, Font font, String fullPath, boolean isDir,
                                       int anchorX, int anchorY, boolean sbRight,
                                       int winX, int winY, int winW, int winH) {
        if (fullPath == null || fullPath.isEmpty()) return;
        StudioExplorerPacket.TreeItem meta = null;
        for (StudioExplorerPacket.TreeItem it : StudioSession.projectTree) {
            if (it.path().equals(fullPath)) {
                meta = it;
                break;
            }
        }
        TexturePreview.Image tex = (!isDir && StudioExplorer.isImageName(fullPath))
                ? TexturePreview.lookupExplorer(fullPath) : null;
        StudioExplorerPacket.LockInfo lock = StudioSession.findLock(fullPath);

        List<String> infoLines = new ArrayList<>(5);
        infoLines.add("§7" + fullPath);
        if (!isDir && meta != null && meta.size() > 0) {
            String szStr = formatBytes(meta.size());
            if (meta.modifiedMs() > 0) {
                String dt = new SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(new Date(meta.modifiedMs()));
                szStr += " · " + dt;
            }
            infoLines.add("§8" + szStr);
        }
        if (tex != null) {
            infoLines.add("§a" + tex.width() + "×" + tex.height() + " px  §7(" + deriveTextureSpec(fullPath) + ")");
        } else if (!isDir && StudioExplorer.isAudioName(fullPath)) {
            infoLines.add("§6♪ " + StudioAudioPlayer.deriveSoundId(fullPath));
        } else if (!isDir && fullPath.toLowerCase(Locale.ROOT).endsWith(".geo.json")) {
            infoLines.add("§b◈ " + StudioGeoViewer.deriveSpec(fullPath));
        }
        if (lock != null) {
            infoLines.add("§c" + String.format(Locale.ROOT, Messages.get("studio.lock.badge_tip"), lock.ownerName()));
        }

        String title = (isDir ? "▸ " : "") + shortName(fullPath);
        int textW = font.width(title) + 14;
        for (String s : infoLines) {
            textW = Math.max(textW, font.width(s) + 14);
        }
        int cardW = Math.min(230, Math.max(132, textW));
        int thumbDrawW = 0, thumbDrawH = 0;
        if (tex != null && tex.width() > 0 && tex.height() > 0) {
            float scale = Math.min(1f, Math.min(64f / tex.width(), 64f / tex.height()));
            thumbDrawW = Math.max(16, Math.round(tex.width() * scale));
            thumbDrawH = Math.max(16, Math.round(tex.height() * scale));
            cardW = Math.max(cardW, thumbDrawW + 16);
        }
        int cardH = 18 + infoLines.size() * 11 + (thumbDrawH > 0 ? thumbDrawH + 8 : 2);

        int cx = sbRight ? (anchorX - cardW - 6) : anchorX + 6;
        cx = Math.max(winX + 4, Math.min(cx, winX + winW - cardW - 4));
        int cy = Math.max(winY + 26, Math.min(anchorY, winY + winH - cardH - 6));

        NanoVgEngine.nvgDropShadow(g, cx, cy, cardW, cardH, 6f, 7f, 2.5f, 0x80000000);
        NanoVgEngine.nvgFillRoundedGradient(g, cx, cy, cardW, cardH, 6f, 0xFA141C2C, 0xFA0E1420, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, cx, cy, cardW, cardH, 6f, 1.0f, lock != null ? RED : EDGE_HOT, EDGE);
        NanoVgEngine.nvgFillRoundedSolid(g, cx + 1, cy + 1, cardW - 2, 14, 5f, 0xFF182234);
        g.drawString(font, trim(font, title, cardW - 10), cx + 5, cy + 4, isDir ? GOLD : 0xFFFFFFFF, false);

        int ry = cy + 18;
        if (tex != null && thumbDrawH > 0) {
            int tx = cx + (cardW - thumbDrawW) / 2;
            g.fill(tx - 2, ry - 1, tx + thumbDrawW + 2, ry + thumbDrawH + 1, 0xFF0A0E15);
            border(g, tx - 2, ry - 1, thumbDrawW + 4, thumbDrawH + 2, EDGE);
            g.blit(tex.id(), tx, ry, thumbDrawW, thumbDrawH, 0, 0, tex.width(), tex.height(), tex.width(), tex.height());
            ry += thumbDrawH + 6;
        }
        for (String ln : infoLines) {
            g.drawString(font, trim(font, ln, cardW - 10), cx + 5, ry, MUTED, false);
            ry += 11;
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    // =========================================================================
    //  5. МОДАЛЬНОЕ ОКНО CTRL+P (QUICK OPEN ПО ПРОЕКТУ И @СИМВОЛАМ)
    // =========================================================================

    public record QuickResult(
            boolean isSymbol,
            String path,
            String title,
            String subtitle,
            String icon,
            int iconColor,
            int targetLine0,
            int[] matchIdx
    ) {
    }

    private static boolean quickOpen = false;
    private static final StudioTextField quickField = new StudioTextField().maxLength(120);
    private static int quickSel = 0;
    private static int quickScroll = 0;
    private static List<QuickResult> lastQuickResults = List.of();
    private static int qoBoxX, qoBoxY, qoBoxW, qoBoxH, qoListY, qoListH, qoSymBtnX, qoSymBtnW;

    public static boolean isQuickOpen() {
        return quickOpen;
    }

    public static void openQuickModal(boolean symbolMode) {
        quickOpen = true;
        quickField.setValue(symbolMode ? "@" : "");
        quickSel = 0;
        quickScroll = 0;
        rebuildQuickResults();
    }

    public static void closeQuickModal() {
        quickOpen = false;
    }

    public static void rebuildQuickResults() {
        String raw = quickField.value() == null ? "" : quickField.value().strip();
        boolean symMode = raw.startsWith("@");
        String q = symMode ? raw.substring(1).strip() : raw;
        List<QuickResult> results = new ArrayList<>();

        if (symMode) {
            // Собираем символы из всех загруженных вкладок скриптов (активная вкладка — с приоритетом)
            List<ScriptDocument> docs = new ArrayList<>();
            ScriptDocument curDoc = StudioSession.docs.get(StudioSession.active);
            if (curDoc != null) docs.add(curDoc);
            for (ScriptDocument d : StudioSession.docs.values()) {
                if (d != curDoc && !d.genericFile && !d.isImage && !d.isAudio && d.loaded) {
                    docs.add(d);
                }
            }
            for (ScriptDocument d : docs) {
                for (OutlineItem oi : buildOutline(d, "")) {
                    int[] m = q.isEmpty() ? null : fuzzyMatch(oi.label(), q);
                    if (!q.isEmpty() && m == null) continue;
                    results.add(new QuickResult(true, "scripts/" + d.name, oi.label(),
                            d.name + ":" + (oi.line0() + 1), oi.icon(), oi.color(), oi.line0(), m));
                    if (results.size() >= 120) break;
                }
            }
        } else {
            List<TreeRow> rows = q.isEmpty()
                    ? buildRecentAndAllFiles()
                    : buildFilteredRows(StudioSession.projectTree, q);
            for (TreeRow r : rows) {
                if (r.dir()) continue;
                String icon = fileBadgeIcon(r.fullPath());
                int col = fileBadgeColor(r.fullPath());
                int sl = r.fullPath().lastIndexOf('/');
                String sub = sl > 0 ? r.fullPath().substring(0, sl) : "scriptcraft/";
                results.add(new QuickResult(false, r.fullPath(), r.displayName(), sub,
                        icon, col, -1, r.matchIndices()));
                if (results.size() >= 120) break;
            }
        }
        lastQuickResults = results;
        if (quickSel >= lastQuickResults.size()) {
            quickSel = Math.max(0, lastQuickResults.size() - 1);
        }
    }

    private static List<TreeRow> buildRecentAndAllFiles() {
        List<TreeRow> out = new ArrayList<>();
        Set<String> seen = new java.util.LinkedHashSet<>();
        // Сначала открытые вкладки и закладки
        for (String key : StudioSession.docs.keySet()) {
            String rel = key.startsWith("@") ? key.substring(1) : "scripts/" + key;
            if (seen.add(rel)) {
                out.add(new TreeRow(rel, rel, shortName(rel), "", false, false, 0, 0L, 0L, null));
            }
        }
        for (ClientUiSettings.Bookmark bm : ClientUiSettings.bookmarks()) {
            if (!bm.dir() && seen.add(bm.path())) {
                out.add(new TreeRow(bm.path(), bm.path(), shortName(bm.path()), "", false, false, 0, 0L, 0L, null));
            }
        }
        for (StudioExplorerPacket.TreeItem it : StudioSession.projectTree) {
            if (!it.dir() && seen.add(it.path())) {
                out.add(new TreeRow(it.path(), it.path(), shortName(it.path()), "", false, false, 0, it.size(), it.modifiedMs(), null));
                if (out.size() >= 120) break;
            }
        }
        return out;
    }

    public static void renderQuickOpen(GuiGraphics g, Font font, int px, int py, int pw, int ph, int mx, int my) {
        if (!quickOpen) return;
        qoBoxW = Math.min(360, Math.max(220, pw - 40));
        int visRows = Math.min(10, Math.max(3, (ph - 90) / 17));
        qoListH = visRows * 17;
        qoBoxH = 30 + qoListH + 6;
        qoBoxX = px + (pw - qoBoxW) / 2;
        qoBoxY = py + Math.max(28, ph / 8);
        qoListY = qoBoxY + 28;

        g.fill(px + 1, py + 24, px + pw - 1, py + ph - 1, 0x66060A12);
        NanoVgEngine.nvgDropShadow(g, qoBoxX, qoBoxY, qoBoxW, qoBoxH, 7f, 9f, 3f, 0x88000000);
        NanoVgEngine.nvgFillRoundedGradient(g, qoBoxX, qoBoxY, qoBoxW, qoBoxH, 7f, 0xFA141C2B, 0xFA0E1420, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, qoBoxX, qoBoxY, qoBoxW, qoBoxH, 7f, 1.1f, ACCENT, EDGE_HOT);

        boolean symMode = quickField.value().startsWith("@");
        String symLbl = "@";
        qoSymBtnW = 18;
        qoSymBtnX = qoBoxX + qoBoxW - qoSymBtnW - 6;
        int fldW = qoSymBtnX - (qoBoxX + 6) - 4;
        quickField.render(g, font, qoBoxX + 6, qoBoxY + 6, fldW, 16, true,
                Messages.get("studio.exp.quick_open_ph"), 0xFF0A0F17, GOLD, TEXT, MUTED);

        boolean symHot = hover(mx, my, qoSymBtnX, qoBoxY + 6, qoSymBtnW, 16);
        g.fill(qoSymBtnX, qoBoxY + 6, qoSymBtnX + qoSymBtnW, qoBoxY + 22,
                symMode ? 0xFF233856 : (symHot ? ROW_HOT : 0xFF172030));
        border(g, qoSymBtnX, qoBoxY + 6, qoSymBtnW, 16, symMode ? PURPLE : EDGE);
        g.drawString(font, symLbl, qoSymBtnX + 5, qoBoxY + 10, symMode ? PURPLE : TEXT, false);

        g.fill(qoBoxX + 1, qoListY - 2, qoBoxX + qoBoxW - 1, qoListY - 1, EDGE);

        if (lastQuickResults.isEmpty()) {
            g.drawCenteredString(font, Messages.get("studio.exp.quick_empty"),
                    qoBoxX + qoBoxW / 2, qoListY + qoListH / 2 - 4, MUTED);
            return;
        }

        int maxScroll = Math.max(0, lastQuickResults.size() * 17 - qoListH);
        quickScroll = Math.max(0, Math.min(quickScroll, maxScroll));

        g.enableScissor(qoBoxX + 2, qoListY, qoBoxX + qoBoxW - 2, qoListY + qoListH);
        UUID selfId = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
        for (int i = 0; i < lastQuickResults.size(); i++) {
            int ry = qoListY + i * 17 - quickScroll;
            if (ry + 17 < qoListY || ry > qoListY + qoListH) continue;
            QuickResult qr = lastQuickResults.get(i);
            boolean sel = (i == quickSel);
            boolean hot = hover(mx, my, qoBoxX + 3, ry, qoBoxW - 6, 16);
            if (sel || hot) {
                g.fill(qoBoxX + 3, ry, qoBoxX + qoBoxW - 3, ry + 16, sel ? 0xFF213450 : ROW_HOT);
                if (sel) g.fill(qoBoxX + 3, ry + 2, qoBoxX + 5, ry + 14, GOLD);
            }
            g.drawString(font, qr.icon(), qoBoxX + 8, ry + 4, qr.iconColor(), false);

            int rightLim = qoBoxX + qoBoxW - 8;
            StudioExplorerPacket.LockInfo lk = StudioSession.findLock(qr.path());
            if (lk != null) {
                boolean mine = selfId != null && selfId.equals(lk.ownerId());
                rightLim -= 10;
                g.drawString(font, "🔒", rightLim, ry + 4, mine ? GOLD : RED, false);
            }
            if (!qr.subtitle().isEmpty()) {
                String sub = trim(font, qr.subtitle(), Math.max(28, qoBoxW / 3));
                int sw = font.width(sub);
                rightLim -= (sw + 6);
                g.drawString(font, sub, rightLim + 2, ry + 4, MUTED, false);
            }
            drawHighlightedText(g, font, qr.title(), qr.matchIdx(),
                    qoBoxX + 20, ry + 4, Math.max(24, rightLim - (qoBoxX + 22)),
                    sel ? 0xFFFFFFFF : TEXT, GOLD);
        }
        g.disableScissor();
    }

    public static QuickResult mouseClickedQuickOpen(Font font, int mx, int my, int button) {
        if (!quickOpen) return null;
        if (!hover(mx, my, qoBoxX, qoBoxY, qoBoxW, qoBoxH)) {
            closeQuickModal();
            return null;
        }
        if (hover(mx, my, qoSymBtnX, qoBoxY + 6, qoSymBtnW, 16)) {
            String v = quickField.value();
            quickField.setValue(v.startsWith("@") ? v.substring(1) : ("@" + v));
            quickSel = 0;
            quickScroll = 0;
            rebuildQuickResults();
            return null;
        }
        if (hover(mx, my, qoBoxX + 6, qoBoxY + 6, qoSymBtnX - qoBoxX - 10, 16)) {
            quickField.mouseClicked(font, mx, my, button);
            return null;
        }
        if (hover(mx, my, qoBoxX + 2, qoListY, qoBoxW - 4, qoListH)) {
            int idx = (my - qoListY + quickScroll) / 17;
            if (idx >= 0 && idx < lastQuickResults.size()) {
                QuickResult picked = lastQuickResults.get(idx);
                closeQuickModal();
                return picked;
            }
        }
        return null;
    }

    public static boolean mouseScrolledQuickOpen(double delta) {
        if (!quickOpen) return false;
        int step = (int) Math.signum(delta) * -17 * 2;
        int maxScroll = Math.max(0, lastQuickResults.size() * 17 - qoListH);
        quickScroll = Math.max(0, Math.min(maxScroll, quickScroll + step));
        return true;
    }

    public static QuickResult keyPressedQuickOpen(int key) {
        if (!quickOpen) return null;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            closeQuickModal();
            return null;
        }
        if (key == GLFW.GLFW_KEY_DOWN) {
            if (!lastQuickResults.isEmpty()) {
                quickSel = (quickSel + 1) % lastQuickResults.size();
                ensureQuickVisible();
            }
            return null;
        }
        if (key == GLFW.GLFW_KEY_UP) {
            if (!lastQuickResults.isEmpty()) {
                quickSel = (quickSel - 1 + lastQuickResults.size()) % lastQuickResults.size();
                ensureQuickVisible();
            }
            return null;
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            if (quickSel >= 0 && quickSel < lastQuickResults.size()) {
                QuickResult picked = lastQuickResults.get(quickSel);
                closeQuickModal();
                return picked;
            }
            closeQuickModal();
            return null;
        }
        if (quickField.keyPressed(key)) {
            quickSel = 0;
            quickScroll = 0;
            rebuildQuickResults();
        }
        return null;
    }

    public static boolean charTypedQuickOpen(char ch) {
        if (!quickOpen) return false;
        if (quickField.charTyped(ch)) {
            quickSel = 0;
            quickScroll = 0;
            rebuildQuickResults();
        }
        return true;
    }

    private static void ensureQuickVisible() {
        int top = quickSel * 17;
        int bot = top + 17;
        if (top < quickScroll) quickScroll = top;
        else if (bot > quickScroll + qoListH) quickScroll = bot - qoListH;
    }

    public static String fileBadgeIcon(String path) {
        if (path == null) return "·";
        String low = path.toLowerCase(Locale.ROOT);
        if (low.endsWith(".sc")) return "✦";
        if (StudioExplorer.isImageName(low)) return "▣";
        if (StudioExplorer.isAudioName(low)) return "♪";
        if (low.endsWith(".geo.json")) return "◈";
        if (low.endsWith(".json")) return "{}";
        if (low.endsWith(".toml")) return "⚙";
        return "·";
    }

    public static int fileBadgeColor(String path) {
        if (path == null) return TEXT;
        String low = path.toLowerCase(Locale.ROOT);
        if (low.endsWith(".sc")) {
            String n = shortName(path);
            return n.startsWith("-") ? MUTED : ACCENT;
        }
        if (StudioExplorer.isImageName(low)) return GREEN;
        if (StudioExplorer.isAudioName(low)) return 0xFFF59E0B;
        if (low.endsWith(".geo.json")) return 0xFF38BDF8;
        if (low.endsWith(".json")) return PURPLE;
        if (low.endsWith(".toml")) return GOLD;
        return TEXT;
    }

    public static String shortName(String path) {
        if (path == null || path.isEmpty()) return "";
        int sl = path.lastIndexOf('/');
        return sl < 0 ? path : path.substring(sl + 1);
    }

    private static String trim(Font font, String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(6, maxW - 6)) + "..";
    }

    private static void border(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x, y, x + w, y + 1, c);
        g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c);
        g.fill(x + w - 1, y, x + w, y + h, c);
    }

    private static boolean hover(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
