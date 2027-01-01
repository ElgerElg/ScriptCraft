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

    private record Entry(int editStamp, int lineCount, List<Diagnostic> diagnostics) {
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
        final Set<String> externalFuncs = new HashSet<>();
        final Set<String> externalVfxIds = new HashSet<>();
        for (ScriptDocument other : StudioSession.docs.values()) {
            if (other == null || other == doc || !other.loaded || other.genericFile) continue;
            for (String ol : other.lines) {
                String ost = ol.strip();
                if (ost.isEmpty() || ost.startsWith("#")) continue;
                Matcher fm = FUNC_DECL_PATTERN.matcher(ost);
                if (fm.find()) externalFuncs.add(fm.group(1).toLowerCase(Locale.ROOT));
                String oLow = ost.toLowerCase(Locale.ROOT);
                if ((oLow.startsWith("define particle ") || oLow.startsWith("define vfx ") || oLow.startsWith("define fx ")) && oLow.endsWith(":")) {
                    String rawId = oLow.substring(oLow.indexOf(' ', 7) + 1, oLow.length() - 1).replace("\"", "").strip();
                    if (!rawId.isEmpty()) {
                        externalVfxIds.add(rawId);
                        int colon = rawId.indexOf(':');
                        if (colon > 0) externalVfxIds.add(rawId.substring(colon + 1));
                    }
                }
            }
        }
        PENDING.put(docName, EXEC.schedule(() -> {
            try {
                List<Diagnostic> diags = analyze(docName, linesSnap, fullText, externalFuncs, externalVfxIds);
                RESULTS.put(docName, new Entry(stamp, linesSnap.size(), diags));
            } catch (Throwable ignored) {
            } finally {
                PENDING.remove(docName);
            }
        }, 200L, TimeUnit.MILLISECONDS));
    }

    public static List<Diagnostic> getDiagnostics(@Nullable String docName) {
        if (docName == null) return List.of();
        Entry e = RESULTS.get(docName);
        return e == null ? List.of() : e.diagnostics;
    }

    /** Возвращает диагностики только если число строк документа совпадает со снимком (исключает съезд красной волны при Enter/Delete). */
    public static List<Diagnostic> getDiagnostics(@Nullable ScriptDocument doc) {
        if (doc == null || doc.name == null) return List.of();
        Entry e = RESULTS.get(doc.name);
        if (e == null) return List.of();
        if (e.lineCount != doc.lines.size()) return List.of();
        return e.diagnostics;
    }

    public static void clear(@Nullable String docName) {
        if (docName == null) return;
        RESULTS.remove(docName);
        SCHEDULED_STAMP.remove(docName);
        ScheduledFuture<?> f = PENDING.remove(docName);
        if (f != null) f.cancel(false);
    }

    private static final String[] BLOCK_DEFINE_KEYS = {
            "name", "hardness", "resistance", "sound", "light", "requires_tool", "facing", "render", "full",
            "friction", "speed", "jump", "gravity", "collision", "flammable", "burn", "spread",
            "model", "geo_model", "texture", "base_texture", "animation", "animations", "idle_animation", "idle",
            "scale", "lore", "glow", "shape", "form", "type", "forms", "variants", "shapes",
            "redstone_power", "signal", "redstone", "dynamic", "mimic", "chameleon", "dynamic_click", "mimic_click",
            "dynamic_faces", "per_face", "multi_face", "all_faces", "mimic_faces",
            "dynamic_split", "split_faces", "half_faces", "face_split", "mimic_split",
            "dynamic_replace", "mimic_replace", "allow_retexture", "retexture", "overwrite_texture",
            "hitbox", "bounds", "shape_box", "auto_hitbox", "hitbox_on_animate", "animated_hitbox", "dynamic_hitbox",
            "animate_hitbox", "tab", "creative_tab", "roll", "creative_rotate", "axis_rotate", "turnable",
            "inventory", "rows", "chest_rows", "inventory_title", "chest_title",
            "light_color", "rgb_light", "glow_color", "light_radius", "light_range", "light_intensity", "light_strength",
            "block_light", "light_block", "blocks_light", "block_skylight", "skylight_block", "opaque_light", "shade_light"
    };
    private static final String[] ENTITY_DEFINE_KEYS = {
            "name", "ai", "model", "texture", "animation", "animations", "idle_animation", "idle",
            "walk_animation", "walk", "attack_animation", "attack", "death_animation", "death",
            "spawn_animation", "spawn", "health", "hp", "speed", "damage", "attack_range", "range", "follow_range",
            "width", "height", "hitbox", "scale", "mount_y", "seat_y", "rider_y", "glow", "nametag",
            "pushable", "invulnerable", "gravity", "particle_bone", "particles", "spawn_egg", "egg",
            "spawn_egg_id", "spawn_egg_name", "tab", "creative_tab",
            "seats", "vehicle_type", "vehicle", "max_speed", "reverse_speed", "acceleration", "accel",
            "braking", "brake", "turn_speed", "step_height", "water_float"
    };
    private static final String[] PARTICLE_DEFINE_KEYS = {
            "shape", "play_mode", "mode", "play", "duration", "dur", "sprite", "texture",
            "count", "rate", "lifetime", "life", "radius", "spread",
            "color", "color_start", "color_end", "alpha", "alpha_start", "alpha_end", "size", "size_start",
            "size_end", "velocity", "vel", "gravity", "drag", "glow", "spin",
            "bone", "attach_bone", "offset", "pos_offset", "local_space", "local"
    };
    private static final String[] PROP_DEFINE_KEYS = {
            "bone", "mode", "item", "model", "texture", "animation", "anim", "offset", "rotation", "rot", "scale"
    };
    private static final String[] REGION_DEFINE_KEYS = {
            "name", "title", "world", "dimension", "shape", "type", "pos1", "from", "pos2", "to", "center", "radius",
            "min_y", "max_y", "priority", "color", "build", "invincible", "bypass_permission", "bypass",
            "greeting", "farewell", "music", "pvp", "break", "place", "interact", "damage", "fall_damage",
            "hunger", "mob_spawn", "explosions", "item_drop", "item_pickup", "entry",
            "fog_color", "fog_start", "fog_end", "sky_color", "ambient_light", "light_tint",
            "weather", "time", "visual_time", "vignette", "vignette_color", "blur", "grain", "glitch", "shake", "sway", "pulse", "wave",
            "color_tint", "tint_alpha", "transition_time", "transition"
    };
    private static final String[] PATROL_DEFINE_KEYS = {
            "world", "dimension", "mode", "loop", "speed", "point", "waypoint", "wp", "pos"
    };
    private static final String[] AI_DEFINE_KEYS = {
            "patrol", "vision_range", "vision", "vision_fov", "fov", "hearing_range", "hearing",
            "target", "targets", "ignore_creative", "ignore_permission", "ally_permission",
            "behavior", "mode", "patrol_speed", "speed", "chase_speed",
            "attack_range", "attack_damage", "damage", "attack_cooldown",
            "lose_time", "memory", "investigate_time", "search_time",
            "open_doors", "return_home",
            "idle_anim", "idle_animation", "walk_anim", "walk_animation",
            "chase_anim", "chase_animation", "attack_anim", "attack_animation",
            "investigate_anim", "investigate_animation", "flee_anim", "flee_animation"
    };

    /** Чистый headless-анализ (можно вызывать напрямую из автотестов!). */
    public static List<Diagnostic> analyze(String docName, List<String> lines, String fullText) {
        return analyze(docName, lines, fullText, Set.of(), Set.of());
    }

    public static List<Diagnostic> analyze(String docName, List<String> lines, String fullText,
                                           Set<String> externalFuncs, Set<String> externalVfxIds) {
        List<Diagnostic> out = new ArrayList<>();
        boolean ru = !"en".equalsIgnoreCase(Messages.language());
        String scriptNs = "scriptcraft";

        // 1. Собираем объявленные функции, кастомные частицы, переменные и namespace
        Set<String> declaredFuncs = new HashSet<>(externalFuncs);
        Set<String> declaredVfx = new HashSet<>(externalVfxIds);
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
                if ((low.startsWith("define particle ") || low.startsWith("define vfx ") || low.startsWith("define fx ")) && low.endsWith(":")) {
                    String pid = low.substring(low.indexOf(' ', 7) + 1, low.length() - 1).replace("\"", "").strip();
                    if (!pid.isEmpty()) {
                        declaredVfx.add(pid);
                        int c = pid.indexOf(':');
                        if (c > 0) declaredVfx.add(pid.substring(c + 1));
                    }
                }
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
            Pattern exactDocErr = Pattern.compile("^" + Pattern.quote(docName) + ":(\\d+):\\s*(.+)", Pattern.DOTALL);
            Pattern fallbackErr = Pattern.compile(":(\\d+):\\s*(.+)", Pattern.DOTALL);
            ParseResult pr = new ScriptParser().parse(List.of(new ScriptSource(docName, lines)));
            for (String err : pr.errors()) {
                Matcher m = exactDocErr.matcher(err);
                if (!m.find()) m = fallbackErr.matcher(err);
                if (m.find()) {
                    int parsedLine1 = Integer.parseInt(m.group(1));
                    int ln = Math.max(0, Math.min(lines.size() - 1, parsedLine1 - 1));
                    String lineText = lines.get(ln);
                    int lead = leadingWs(lineText);
                    int endCol = lineText.length();
                    while (endCol > lead && Character.isWhitespace(lineText.charAt(endCol - 1))) endCol--;
                    String msg = m.group(2).strip();
                    // Игнорируем ложные жалобы на include других файлов во время изолированного анализа
                    if (msg.toLowerCase(Locale.ROOT).contains("include") && msg.toLowerCase(Locale.ROOT).contains("не найден")) {
                        continue;
                    }
                    out.add(new Diagnostic(ln + 1, lead, Math.max(lead + 2, endCol), Severity.ERROR, msg));
                }
            }
        } catch (Throwable ignored) {
        }

        // 3. Построчный статический анализ (опечатки, незакрытые кавычки, дубли, ключи define, функции, VFX, ресурсы, perf, переменные)
        String activeCtx = "";
        boolean inMoveOrFastTick = false;
        String activeDefineKind = "";
        Set<String> seenDefines = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String st = raw.strip();
            if (st.isEmpty() || st.startsWith("#")) continue;
            int lead = leadingWs(raw);
            int ind = indentWidth(raw);
            String low = st.toLowerCase(Locale.ROOT);
            int line1 = i + 1;

            int qPos = findUnclosedQuote(raw);
            if (qPos >= 0) {
                out.add(new Diagnostic(line1, qPos, raw.length(), Severity.ERROR,
                        ru ? "Незакрытая кавычка \" в строке" : "Unclosed string quote \" on line"));
            }

            if (ind == 0) {
                activeCtx = low;
                activeDefineKind = detectDefineKind(low);
                inMoveOrFastTick = low.startsWith("on player move") || low.startsWith("on move")
                        || low.startsWith("every 1 tick") || low.startsWith("every tick");
                if (!activeDefineKind.isEmpty() && low.endsWith(":")) {
                    int sp1 = low.indexOf(' '), sp2 = low.indexOf(' ', sp1 + 1);
                    if (sp2 > sp1) {
                        String defId = low.substring(sp2 + 1, low.length() - 1).replace("\"", "").strip();
                        String defKey = activeDefineKind + ":" + (defId.contains(":") ? defId : (scriptNs + ":" + defId));
                        if (!defId.isEmpty() && !seenDefines.add(defKey)) {
                            out.add(new Diagnostic(line1, lead, raw.length(), Severity.WARNING,
                                    ru ? ("Дублирующее объявление " + defKey) : ("Duplicate definition " + defKey)));
                        }
                    }
                }
                // Проверка опечаток в первом слове верхнеуровневой директивы
                int sp = st.indexOf(' ');
                String first = (sp > 0 ? st.substring(0, sp) : st).replace(":", "").toLowerCase(Locale.ROOT);
                if (!first.isEmpty() && first.matches("[a-z_]+") && !isKnownTopKeyword(first)) {
                    String best = closestKeyword(first, TOP_KEYWORDS);
                    if (best != null) {
                        out.add(new Diagnostic(line1, lead, lead + first.length(), Severity.WARNING,
                                ru ? ("Возможная опечатка '" + first + "' — вы имели в виду '" + best + "'?")
                                        : ("Possible typo '" + first + "' — did you mean '" + best + "'?")));
                    }
                }
                continue;
            }

            // Предупреждения производительности
            if (inMoveOrFastTick && (low.contains("loop blocks in radius") || low.contains("loop all blocks"))) {
                int pos = raw.toLowerCase(Locale.ROOT).indexOf("loop");
                out.add(new Diagnostic(line1, Math.max(0, pos), Math.min(raw.length(), Math.max(0, pos) + 22), Severity.WARNING,
                        ru ? "Производительность: тяжёлый перебор блоков внутри '" + activeCtx + "' может снижать TPS!"
                                : "Performance: heavy block loop inside '" + activeCtx + "' can hurt server TPS!"));
            }

            // Проверка ключей и отсутствующих файлов ресурсов внутри define-блоков
            if (!activeDefineKind.isEmpty()) {
                int colIdx = st.indexOf(':');
                if (colIdx > 0) {
                    String propKey = st.substring(0, colIdx).strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    String[] dict = defineKeysFor(activeDefineKind);
                    if (dict != null && propKey.matches("[a-z_]+") && !inArray(propKey, dict)) {
                        String bestKey = closestKeyword(propKey, dict);
                        String hint = bestKey != null ? (" — '" + bestKey + "'?") : "";
                        out.add(new Diagnostic(line1, lead, lead + propKey.length(), Severity.WARNING,
                                ru ? ("Неизвестное свойство '" + propKey + "' в define " + activeDefineKind + hint)
                                        : ("Unknown property '" + propKey + "' in define " + activeDefineKind + hint)));
                    }
                }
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
                            out.add(new Diagnostic(line1, cs, Math.max(cs + 2, ce), Severity.WARNING,
                                    ru ? ("Ресурс не найден в cache/resources: " + val)
                                            : ("Asset not found in cache/resources: " + val)));
                        }
                    }
                }
                continue;
            }

            // Проверка spawn/attach vfx по неизвестному ID define particle
            if ((low.startsWith("spawn vfx ") || low.startsWith("play vfx ") || low.startsWith("attach vfx "))) {
                Matcher qm = Pattern.compile("\"([^\"]+)\"").matcher(st);
                if (qm.find()) {
                    String vfxId = qm.group(1).strip().toLowerCase(Locale.ROOT);
                    if (!vfxId.isEmpty() && !vfxId.contains("%") && !declaredVfx.contains(vfxId)) {
                        int vStart = raw.indexOf('"' + qm.group(1) + '"');
                        if (vStart >= 0) {
                            out.add(new Diagnostic(line1, vStart, vStart + vfxId.length() + 2, Severity.INFO,
                                    ru ? ("VFX '" + vfxId + "' не найден среди define particle открытых вкладок")
                                            : ("VFX '" + vfxId + "' not found in open define particle blocks")));
                        }
                    }
                }
            }

            // Проверка вызовов неизвестных функций (внутри событий/команд, не в комментариях и не в кавычках)
            String codeOnly = stripQuotesAndComment(raw);
            Matcher cm = FUNC_CALL_PATTERN.matcher(codeOnly);
            while (cm.find()) {
                String fn = cm.group(1);
                String fnLow = fn.toLowerCase(Locale.ROOT);
                if (BUILTIN_FUNCS.contains(fnLow) || declaredFuncs.contains(fnLow)) continue;
                if (fnLow.equals("if") || fnLow.equals("else") || fnLow.equals("wait") || fnLow.equals("loop")
                        || fnLow.equals("set") || fnLow.equals("send") || fnLow.equals("sound") || fnLow.equals("item")
                        || fnLow.equals("block") || fnLow.equals("text") || fnLow.equals("color")
                        || fnLow.equals("value") || fnLow.equals("max") || fnLow.equals("min")
                        || fnLow.equals("attribute") || fnLow.equals("attribute_max") || fnLow.equals("attribute_min")) continue;
                int fStart = cm.start(1);
                out.add(new Diagnostic(line1, fStart, fStart + fn.length(), Severity.INFO,
                        ru ? ("Функция '" + fn + "' не найдена среди открытых файлов")
                                : ("Function '" + fn + "' not declared in open files")));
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
                        out.add(new Diagnostic(line1, vm.start(), vm.end(), Severity.INFO,
                                ru ? ("Переменная {" + vn + "} не задавалась в этом файле")
                                        : ("Variable {" + vn + "} is not assigned in this file")));
                    }
                }
            }
        }

        out.sort(Comparator.comparingInt(Diagnostic::line).thenComparingInt(Diagnostic::colStart));
        return List.copyOf(out);
    }

    private static int findUnclosedQuote(String raw) {
        boolean inQ = false;
        int openAt = -1;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '"' && (i == 0 || raw.charAt(i - 1) != '\\')) {
                inQ = !inQ;
                if (inQ) openAt = i;
            } else if (c == '#' && !inQ) {
                break;
            }
        }
        return inQ ? openAt : -1;
    }

    private static String detectDefineKind(String low) {
        if (low.startsWith("define block ")) return "block";
        if (low.startsWith("define entity ") || low.startsWith("define mob ") || low.startsWith("define boss ")) return "entity";
        if (low.startsWith("define attribute ")) return "attribute";
        if (low.startsWith("define keybind ") || low.startsWith("define key ")) return "keybind";
        if (low.startsWith("define region ") || low.startsWith("define zone ")) return "region";
        if (low.startsWith("define patrol ")) return "patrol";
        if (low.startsWith("define ai ")) return "ai";
        if (low.startsWith("define particle ") || low.startsWith("define vfx ") || low.startsWith("define fx ")) return "particle";
        return "";
    }

    @Nullable
    private static String[] defineKeysFor(String kind) {
        return switch (kind) {
            case "block" -> BLOCK_DEFINE_KEYS;
            case "entity" -> ENTITY_DEFINE_KEYS;
            case "attribute" -> com.scriptcraft.script.parser.AttributeDefinition.KEYS.toArray(String[]::new);
            case "keybind" -> com.scriptcraft.script.parser.KeybindDefinition.KEYS.toArray(String[]::new);
            case "region" -> REGION_DEFINE_KEYS;
            case "patrol" -> PATROL_DEFINE_KEYS;
            case "ai" -> AI_DEFINE_KEYS;
            case "particle" -> PARTICLE_DEFINE_KEYS;
            default -> null;
        };
    }

    private static boolean inArray(String s, String[] arr) {
        for (String a : arr) if (a.equals(s)) return true;
        return false;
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
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String rel : rels) {
                if (com.scriptcraft.resources.ClientResourceVault.exists(rel)) return false;
            }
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
