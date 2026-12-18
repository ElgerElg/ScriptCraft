package com.scriptcraft.client;

import com.scriptcraft.ModPaths;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.resources.ResourceIndex;
import com.scriptcraft.script.ScriptSource;
import com.scriptcraft.script.parser.ParseResult;
import com.scriptcraft.script.parser.ScriptParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Фоновый живой линтер и анализатор скриптов ScriptCraft Studio (v1.4.4):
 * - запускается в отдельном daemon-потоке с debounce (~350 мс) — нулевая нагрузка на FPS и тик сервера;
 * - ловит синтаксические ошибки парсера ещё ДО {@code /sc reload};
 * - ищет опечатки в верхнеуровневых директивах, вызовы несуществующих функций, неинициализированные переменные,
 *   отсутствующие модели/текстуры/анимации и опасные циклы (например {@code loop blocks in radius} в {@code on player move}).
 */
@OnlyIn(Dist.CLIENT)
public final class StudioLinter {
    public enum Severity { ERROR, WARNING, INFO }

    public record Diagnostic(int line, int colStart, int colEnd, Severity severity, String message) {
    }

    private record Entry(int editStamp, List<Diagnostic> diagnostics) {
    }

    private static final ScheduledExecutorService EXEC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ScriptCraft-Linter");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static final Map<String, Entry> RESULTS = new ConcurrentHashMap<>();
    private static final Map<String, ScheduledFuture<?>> PENDING = new ConcurrentHashMap<>();
    private static final Map<String, Integer> SCHEDULED_STAMP = new ConcurrentHashMap<>();

    private static final String[] TOP_KEYWORDS = {
            "command", "function", "define", "namespace", "options", "every", "on", "include", "tab"
    };
    private static final Set<String> BUILTIN_FUNCS = Set.of(
            "vector", "rgb", "rgba", "hex", "location", "loc", "floor", "ceil", "round", "abs", "sqrt",
            "min", "max", "clamp", "sin", "cos", "tan", "random", "pow", "len", "length", "size",
            "lower", "upper", "trim", "replace", "substring", "sub"
    );
    private static final Set<String> BUILTIN_WAYPOINT_ICONS = Set.of(
            "compass", "pin", "star", "flag", "skull", "heart", "warn", "warning", "quest", "info", "target", "chest", "sword", "shield", "none"
    );
    private static final Pattern LINE_ERR_PATTERN = Pattern.compile(":(\\d+):\\s*(.+)$");
    private static final Pattern FUNC_DECL_PATTERN = Pattern.compile("^function\\s+([a-zA-Z0-9_]+)\\s*\\(", Pattern.CASE_INSENSITIVE);
    private static final Pattern FUNC_CALL_PATTERN = Pattern.compile("(?:^|[\\s:=])(?:run\\s+)?([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\(");
    private static final Pattern VAR_REF_PATTERN = Pattern.compile("\\{([^{}]+)\\}");
    private static final Pattern VAR_ASSIGN_PATTERN = Pattern.compile(
            "^(?:set|add|remove|clear|delete|reset)\\s+(?:.*?\\s+(?:to|from|in)\\s+)?\\{([^{}]+)\\}", Pattern.CASE_INSENSITIVE);
    private static final Pattern ASSET_PROP_PATTERN = Pattern.compile(
            "^\\s*(model|geo_model|texture|base_texture|animation|animations|sprite|skin|cape|glow)\\s*:\\s*\"?([^\"]+?)?\"?\\s*$",
            Pattern.CASE_INSENSITIVE);

    private StudioLinter() {
    }

    public static void schedule(@Nullable ScriptDocument doc) {
        if (doc == null || !doc.loaded || doc.isImage || doc.isAudio || doc.genericFile) return;
        String lower = doc.name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".sc") && !lower.endsWith(".sk")) return;
        int stamp = doc.editStamp;
        Entry cur = RESULTS.get(doc.name);
        if (cur != null && cur.editStamp == stamp) return;
        Integer prevSched = SCHEDULED_STAMP.get(doc.name);
        if (prevSched != null && prevSched == stamp) return;

        SCHEDULED_STAMP.put(doc.name, stamp);
        ScheduledFuture<?> old = PENDING.remove(doc.name);
        if (old != null) old.cancel(false);

        final String docName = doc.name;
        final List<String> linesSnap = new ArrayList<>(doc.lines);
        final String fullText = String.join("\n", linesSnap);
        PENDING.put(docName, EXEC.schedule(() -> {
            try {
                List<Diagnostic> diags = analyze(docName, linesSnap, fullText);
                RESULTS.put(docName, new Entry(stamp, diags));
            } catch (Throwable ignored) {
            } finally {
                PENDING.remove(docName);
            }
        }, 350L, TimeUnit.MILLISECONDS));
    }

    public static List<Diagnostic> getDiagnostics(@Nullable String docName) {
        if (docName == null) return List.of();
        Entry e = RESULTS.get(docName);
        return e == null ? List.of() : e.diagnostics;
    }

    public static void clear(@Nullable String docName) {
        if (docName == null) return;
        RESULTS.remove(docName);
        SCHEDULED_STAMP.remove(docName);
        ScheduledFuture<?> f = PENDING.remove(docName);
        if (f != null) f.cancel(false);
    }

    /** Чистый headless-анализ (можно вызывать напрямую из автотестов!). */
    public static List<Diagnostic> analyze(String docName, List<String> lines, String fullText) {
        List<Diagnostic> out = new ArrayList<>();
        boolean ru = !"en".equalsIgnoreCase(Messages.language());
        String scriptNs = "scriptcraft";

        // 1. Собираем объявленные функции, переменные и namespace
        Set<String> declaredFuncs = new HashSet<>();
        Set<String> assignedVars = new HashSet<>();
        for (String raw : lines) {
            String st = raw.strip();
            if (st.isEmpty() || st.startsWith("#")) continue;
            int ind = indentWidth(raw);
            String low = st.toLowerCase(Locale.ROOT);
            if (ind == 0 && low.startsWith("namespace ")) {
                String ns = st.substring("namespace".length()).strip().replace("\"", "").toLowerCase(Locale.ROOT);
                if (!ns.isEmpty()) scriptNs = ns;
            }
            if (ind == 0) {
                Matcher fm = FUNC_DECL_PATTERN.matcher(st);
                if (fm.find()) declaredFuncs.add(fm.group(1).toLowerCase(Locale.ROOT));
            }
            Matcher am = VAR_ASSIGN_PATTERN.matcher(st);
            if (am.find()) {
                String vn = am.group(1).strip().toLowerCase(Locale.ROOT);
                assignedVars.add(vn);
                int sep = vn.indexOf("::");
                if (sep > 0) assignedVars.add(vn.substring(0, sep) + "::*");
            }
            // Also catch `set {x} to ...`, `add ... to {list::*}`, `loop {list::*}`
            if (low.startsWith("set {") || low.startsWith("add ") || low.startsWith("delete {") || low.startsWith("clear {")) {
                Matcher vm = VAR_REF_PATTERN.matcher(st);
                while (vm.find()) {
                    String vn = vm.group(1).strip().toLowerCase(Locale.ROOT);
                    if (low.startsWith("set {" + vn) || low.contains("to {" + vn) || low.startsWith("delete {" + vn) || low.startsWith("clear {" + vn)) {
                        assignedVars.add(vn);
                        int sep = vn.indexOf("::");
                        if (sep > 0) assignedVars.add(vn.substring(0, sep) + "::*");
                    }
                }
            }
        }

        // 2. Реальный парсинг через ScriptParser (только синтаксические ошибки этого файла)
        try {
            ParseResult pr = new ScriptParser().parse(List.of(new ScriptSource(docName, lines)));
            for (String err : pr.errors()) {
                Matcher m = LINE_ERR_PATTERN.matcher(err);
                if (m.find()) {
                    int ln = Math.max(0, Math.min(lines.size() - 1, Integer.parseInt(m.group(1)) - 1));
                    String lineText = lines.get(ln);
                    int lead = leadingWs(lineText);
                    String msg = m.group(2).strip();
                    // Игнорируем ложные жалобы на include других файлов во время изолированного анализа
                    if (msg.toLowerCase(Locale.ROOT).contains("include") && msg.toLowerCase(Locale.ROOT).contains("не найден")) {
                        continue;
                    }
                    out.add(new Diagnostic(ln, lead, Math.max(lead + 2, lineText.length()), Severity.ERROR, msg));
                }
            }
        } catch (Throwable ignored) {
        }

        // 3. Построчный статический анализ (опечатки, неопределённые функции, ресурсы, perf, переменные)
        String activeCtx = "";
        boolean inMoveOrFastTick = false;
        boolean inDefine = false;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String st = raw.strip();
            if (st.isEmpty() || st.startsWith("#")) continue;
            int lead = leadingWs(raw);
            int ind = indentWidth(raw);
            String low = st.toLowerCase(Locale.ROOT);

            if (ind == 0) {
                activeCtx = low;
                inDefine = low.startsWith("define ");
                inMoveOrFastTick = low.startsWith("on player move") || low.startsWith("on move")
                        || low.startsWith("every 1 tick") || low.startsWith("every tick");
                // Проверка опечаток в первом слове верхнеуровневой директивы
                int sp = st.indexOf(' ');
                String first = (sp > 0 ? st.substring(0, sp) : st).replace(":", "").toLowerCase(Locale.ROOT);
                if (!first.isEmpty() && first.matches("[a-z_]+") && !isKnownTopKeyword(first)) {
                    String best = closestKeyword(first, TOP_KEYWORDS);
                    if (best != null) {
                        out.add(new Diagnostic(i, lead, lead + first.length(), Severity.WARNING,
                                ru ? ("Возможная опечатка '" + first + "' — вы имели в виду '" + best + "'?")
                                        : ("Possible typo '" + first + "' — did you mean '" + best + "'?")));
                    }
                }
                continue;
            }

            // Предупреждения производительности
            if (inMoveOrFastTick && (low.contains("loop blocks in radius") || low.contains("loop all blocks"))) {
                int pos = raw.toLowerCase(Locale.ROOT).indexOf("loop");
                out.add(new Diagnostic(i, Math.max(0, pos), Math.min(raw.length(), Math.max(0, pos) + 22), Severity.WARNING,
                        ru ? "Производительность: тяжёлый перебор блоков внутри '" + activeCtx + "' может снижать TPS!"
                                : "Performance: heavy block loop inside '" + activeCtx + "' can hurt server TPS!"));
            }

            // Проверка отсутствующих файлов ресурсов внутри define-блоков
            if (inDefine) {
                Matcher am = ASSET_PROP_PATTERN.matcher(raw);
                if (am.find()) {
                    String prop = am.group(1).toLowerCase(Locale.ROOT);
                    String val = am.group(2) == null ? "" : am.group(2).strip();
                    if (!val.isEmpty() && !val.contains("%") && !val.equalsIgnoreCase("true")
                            && !val.equalsIgnoreCase("false") && !val.equalsIgnoreCase("none")
                            && !val.startsWith("http://") && !val.startsWith("https://")) {
                        if (isMissingAsset(prop, val, scriptNs)) {
                            int vIdx = raw.indexOf(val);
                            int cs = vIdx >= 0 ? vIdx : lead;
                            int ce = vIdx >= 0 ? vIdx + val.length() : raw.length();
                            out.add(new Diagnostic(i, cs, Math.max(cs + 2, ce), Severity.WARNING,
                                    ru ? ("Ресурс не найден в cache/resources: " + val)
                                            : ("Asset not found in cache/resources: " + val)));
                        }
                    }
                }
                continue;
            }

            // Проверка вызовов неизвестных функций (внутри событий/команд, не в комментариях и не в кавычках)
            String codeOnly = stripQuotesAndComment(raw);
            Matcher cm = FUNC_CALL_PATTERN.matcher(codeOnly);
            while (cm.find()) {
                String fn = cm.group(1);
                String fnLow = fn.toLowerCase(Locale.ROOT);
                if (BUILTIN_FUNCS.contains(fnLow) || declaredFuncs.contains(fnLow)) continue;
                // Не ругаемся на ключевые конструкции вида `if (...)`
                if (fnLow.equals("if") || fnLow.equals("else") || fnLow.equals("wait") || fnLow.equals("loop")
                        || fnLow.equals("set") || fnLow.equals("send") || fnLow.equals("sound") || fnLow.equals("item")
                        || fnLow.equals("block") || fnLow.equals("text") || fnLow.equals("color")) continue;
                int fStart = cm.start(1);
                out.add(new Diagnostic(i, fStart, fStart + fn.length(), Severity.INFO,
                        ru ? ("Функция '" + fn + "' не найдена в этом файле (может быть в другом .sc)")
                                : ("Function '" + fn + "' not declared in this file (may live in another .sc)")));
            }

            // Проверка потенциально не заданных статических переменных {name}
            if (low.startsWith("send ") || low.startsWith("if ") || low.startsWith("else if ")
                    || low.startsWith("return ") || low.startsWith("broadcast ")) {
                Matcher vm = VAR_REF_PATTERN.matcher(raw);
                while (vm.find()) {
                    String vn = vm.group(1).strip();
                    String vnLow = vn.toLowerCase(Locale.ROOT);
                    if (vnLow.isEmpty() || vnLow.contains("%") || vnLow.startsWith("_") || vnLow.startsWith("-")) continue;
                    int sep = vnLow.indexOf("::");
                    String prefixKey = sep > 0 ? (vnLow.substring(0, sep) + "::*") : "";
                    if (!assignedVars.contains(vnLow) && (prefixKey.isEmpty() || !assignedVars.contains(prefixKey))) {
                        out.add(new Diagnostic(i, vm.start(), vm.end(), Severity.INFO,
                                ru ? ("Переменная {" + vn + "} не задавалась в этом файле")
                                        : ("Variable {" + vn + "} is not assigned in this file")));
                    }
                }
            }
        }

        out.sort(Comparator.comparingInt(Diagnostic::line).thenComparingInt(Diagnostic::colStart));
        return List.copyOf(out);
    }

    private static boolean isMissingAsset(String prop, String rawVal, String scriptNs) {
        String s = rawVal.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (prop.equals("icon") && BUILTIN_WAYPOINT_ICONS.contains(s)) return false;
        if (s.startsWith("minecraft:")) {
            ResourceLocation rl = ResourceLocation.tryParse(s);
            if (rl != null && (ForgeRegistries.BLOCKS.containsKey(rl) || ForgeRegistries.ITEMS.containsKey(rl))) return false;
            return false; // ванильные пути проверяем только на клиенте с ResourceManager
        }
        String ns = scriptNs;
        String path = s;
        int colon = s.indexOf(':');
        if (colon > 0) {
            ns = s.substring(0, colon);
            path = s.substring(colon + 1);
        }
        List<String> rels = new ArrayList<>();
        if (prop.contains("model")) {
            String base = path.endsWith(".geo.json") || path.endsWith(".json") ? path : path;
            rels.add("assets/" + ns + "/" + base);
            rels.add("assets/" + ns + "/geo/" + base + ".geo.json");
            rels.add("assets/" + ns + "/models/" + base + ".json");
            rels.add("assets/" + ns + "/models/block/" + base + ".json");
            rels.add("assets/" + ns + "/models/item/" + base + ".json");
        } else if (prop.contains("anim")) {
            rels.add("assets/" + ns + "/" + path);
            rels.add("assets/" + ns + "/animations/" + path + ".animation.json");
            rels.add("assets/" + ns + "/animations/" + path + ".json");
        } else {
            // texture / sprite / skin / cape / glow
            if (!path.contains(".") && !path.contains("/") && prop.equals("skin")) {
                return false; // ник игрока или id скина из define skin
            }
            rels.add("assets/" + ns + "/" + (path.endsWith(".png") ? path : path + ".png"));
            rels.add("assets/" + ns + "/textures/" + (path.endsWith(".png") ? path : path + ".png"));
            rels.add("assets/" + ns + "/textures/block/" + (path.endsWith(".png") ? path : path + ".png"));
            rels.add("assets/" + ns + "/textures/item/" + (path.endsWith(".png") ? path : path + ".png"));
            rels.add("assets/" + ns + "/textures/entity/" + (path.endsWith(".png") ? path : path + ".png"));
            rels.add("assets/" + ns + "/textures/particle/" + (path.endsWith(".png") ? path : path + ".png"));
        }
        for (Path root : new Path[]{ModPaths.cache(), ModPaths.resources()}) {
            if (root == null) continue;
            for (String rel : rels) {
                if (ResourceIndex.resolveCaseInsensitive(root, rel) != null) return false;
            }
        }
        return true;
    }

    private static boolean isKnownTopKeyword(String w) {
        for (String kw : TOP_KEYWORDS) if (kw.equals(w)) return true;
        return false;
    }

    @Nullable
    private static String closestKeyword(String word, String[] dict) {
        if (word.length() < 3) return null;
        String best = null;
        int bestD = 3;
        for (String kw : dict) {
            int d = levenshtein(word, kw);
            if (d > 0 && d < bestD) {
                bestD = d;
                best = kw;
            }
        }
        return best;
    }

    private static int levenshtein(String a, String b) {
        int[] dp = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) dp[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int prev = dp[0];
            dp[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int tmp = dp[j];
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                dp[j] = Math.min(Math.min(dp[j] + 1, dp[j - 1] + 1), prev + cost);
                prev = tmp;
            }
        }
        return dp[b.length()];
    }

    private static String stripQuotesAndComment(String line) {
        StringBuilder sb = new StringBuilder(line.length());
        boolean inQ = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && (i == 0 || line.charAt(i - 1) != '\\')) {
                inQ = !inQ;
                sb.append(' ');
            } else if (c == '#' && !inQ) {
                break;
            } else {
                sb.append(inQ ? ' ' : c);
            }
        }
        return sb.toString();
    }

    private static int indentWidth(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') n++;
            else if (c == '\t') n += 4;
            else break;
        }
        return n;
    }

    private static int leadingWs(String s) {
        int i = 0;
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) i++;
        return i;
    }
}
