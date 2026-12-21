package com.scriptcraft.script.parser;

import com.scriptcraft.screen.BarElement;
import com.scriptcraft.script.parser.Tokenizer.Token;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Shared by the script parser and Studio. Reads live client sources or arbitrary ScriptCraft expressions in bar value/max. */
public record BarValue(String value, int end, boolean expression) {
    public BarValue(String value, int end) {
        this(value, end, false);
    }

    /** Default bar option keywords where an unquoted value/max expression terminates. */
    public static final Set<String> DEFAULT_STOP = Set.of(
            "at", "size", "texture", "anchor", "color", "color2", "gradient", "grad",
            "layer", "id", "value", "max", "direction", "radial", "ring", "arc", "gauge",
            "pill", "segmented", "chevron", "skew", "framed", "bar_style", "bar-style", "shape",
            "segments", "thickness", "border", "outline", "border_width", "border-width",
            "radius", "round", "smooth", "trail", "damage_trail", "damage-trail",
            "trail_color", "trail-color", "shimmer", "stripes", "pulse_low", "pulse-low", "glow",
            "bar_anim", "bar-anim", "background", "bg", "fill", "text", "label", "shadow",
            "hidden", "tooltip", "hover", "design", "style", "nanovg", "vanilla", "font",
            "align", "h_align", "h-align", "valign", "v_align", "v-align",
            "wrap", "wrap_width", "wrap-width", "font_size", "font-size",
            "hover_anim", "hover-anim", "hanim", "enter_anim", "enter-anim", "open_anim", "open-anim",
            "exit_anim", "exit-anim", "close_anim", "close-anim", "out_anim", "out-anim",
            "idle_anim", "idle-anim", "loop_anim", "loop-anim",
            "in_ms", "enter_ms", "enter-ms", "anim_in", "anim-in",
            "out_ms", "exit_ms", "exit-ms", "anim_out", "anim-out",
            "hover_ms", "hover-ms", "anim_hover", "anim-hover",
            "anim_delay", "anim-delay", "delay_ms", "delay-ms",
            "anim_amp", "anim-amp", "anim_power", "amp",
            "hover_amp", "hover-amp", "hamp", "enter_amp", "enter-amp", "enamp",
            "exit_amp", "exit-amp", "examp", "idle_amp", "idle-amp", "iamp",
            "text_amp", "text-amp", "tamp", "list_amp", "list-amp", "lamp",
            "anim_speed", "anim-speed", "aspeed",
            "hover_speed", "hover-speed", "hspeed",
            "idle_speed", "idle-speed", "ispeed",
            "list_speed", "list-speed", "lspeed",
            "hover_delay", "hover-delay", "hdelay",
            "exit_delay", "exit-delay", "xdelay",
            "idle_delay", "idle-delay", "idelay",
            "text_delay", "text-delay", "tdelay",
            "list_delay", "list-delay", "ldelay",
            "anim_color", "anim-color", "acolor",
            "anim_ease", "anim-ease", "easing",
            "text_anim", "text-anim", "tanim", "text_speed", "text-speed", "tspeed",
            "text_loop", "text-loop", "tloop", "fullscreen", "fill_screen", "fill-screen",
            "clickable", "interactive", "no_click", "no-click", "non_clickable", "non-clickable", "unclickable",
            "click_sound", "click-sound", "csound",
            "group", "grp", "draggable", "drag", "drag_handle", "drag-handle", "handle",
            "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol",
            "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"
    );

    private static final Set<String> CONTINUATION_PREV = Set.of(
            "+", "-", "*", "/", "^", "(", "of", "between", "and", "the", "parsed", "as"
    );

    private static final Set<String> INFIX_OPS = Set.of(
            "+", "-", "*", "/", "^"
    );

    private static final Set<String> PLAYER_LIVE_SOURCES = Set.of(
            "health", "max_health", "absorption", "food", "saturation",
            "armor", "air", "max_air", "xp", "level", "durability", "max_durability"
    );

    public static BarValue read(List<Token> tokens, int start) {
        return read(tokens, start, DEFAULT_STOP);
    }

    public static BarValue read(List<Token> tokens, int start, Set<String> stopKeywords) {
        if (tokens == null || start < 0 || start >= tokens.size()) {
            return new BarValue("", start, false);
        }
        Set<String> stops = stopKeywords == null ? DEFAULT_STOP : stopKeywords;
        Token first = tokens.get(start);

        // 1) Quoted literal/placeholder (unless followed by an infix math operator)
        if (first.quoted() && !isInfixOp(tokens, start + 1)) {
            return new BarValue(first.value(), start + 1, false);
        }

        // 2) Live client-side sources (health [of player], max health [of player], food, xp, fps, ping...)
        if (!first.quoted()) {
            BarValue live = tryLiveSource(tokens, start);
            if (live != null && !isInfixOp(tokens, live.end())) {
                return live;
            }
        }

        // 3) Scan full expression until the next top-level bar option keyword
        int depth = 0;
        int end = start;
        for (int k = start; k < tokens.size(); k++) {
            Token tok = tokens.get(k);
            if (!tok.quoted()) {
                String w = tok.value().toLowerCase(Locale.ROOT);
                if (w.equals("(")) {
                    depth++;
                    end = k + 1;
                    continue;
                }
                if (w.equals(")")) {
                    if (depth > 0) depth--;
                    end = k + 1;
                    continue;
                }
                if (k > start && depth == 0 && stops.contains(w)) {
                    String prevW = prevUnquotedWord(tokens, k - 1);
                    boolean keepAsExprPart = CONTINUATION_PREV.contains(prevW);
                    // Allow "attribute <id> max|min of <entity>"
                    if (!keepAsExprPart && (w.equals("max") || w.equals("min")) && k >= start + 2
                            && matches(tokens, k - 2, "attribute") && matches(tokens, k + 1, "of")) {
                        keepAsExprPart = true;
                    }
                    if (!keepAsExprPart) {
                        break;
                    }
                }
            }
            end = k + 1;
        }
        if (end <= start) {
            end = start + 1;
        }

        if (end == start + 1) {
            Token only = tokens.get(start);
            String v = only.value();
            if (only.quoted()) {
                return new BarValue(v, end, false);
            }
            if (BarElement.isSource(v)) {
                return new BarValue(v.toLowerCase(Locale.ROOT), end, false);
            }
            boolean isExpr = !isPlainLiteralOrVar(v);
            return new BarValue(v, end, isExpr);
        }

        return new BarValue(reconstruct(tokens, start, end), end, true);
    }

    private static BarValue tryLiveSource(List<Token> tokens, int start) {
        String source = tokens.get(start).value().toLowerCase(Locale.ROOT);
        int end = start + 1;
        if (source.equals("max")) {
            if (matches(tokens, end, "health")) {
                source = "max_health";
                end++;
            } else if (matches(tokens, end, "air")) {
                source = "max_air";
                end++;
            } else if (matches(tokens, end, "durability")) {
                source = "max_durability";
                end++;
            } else {
                return null;
            }
        }
        if (!BarElement.isSource(source)) {
            return null;
        }
        if (matches(tokens, end, "of")) {
            if (PLAYER_LIVE_SOURCES.contains(source) && matches(tokens, end + 1, "player")) {
                return new BarValue(source, end + 2, false);
            }
            // e.g. "health of target" or "health of loop-player" -> evaluate on server as Expression!
            return null;
        }
        return new BarValue(source, end, false);
    }

    /** Normalize a complete value typed into a Studio inspector field. */
    public static String fromField(String raw) {
        if (raw == null) return "";
        String value = raw.strip();
        if (value.isEmpty()) return value;
        try {
            List<Token> tokens = Tokenizer.tokenize(value);
            if (!tokens.isEmpty() && !tokens.get(0).quoted()) {
                BarValue live = tryLiveSource(tokens, 0);
                if (live != null && live.end() == tokens.size()) {
                    return live.value();
                }
            }
        } catch (ParseException ignored) {
            // Preserve incomplete input until the user finishes editing it.
        }
        return value;
    }

    public static boolean isPlainLiteralOrVar(String raw) {
        if (raw == null) return false;
        String v = raw.strip();
        if (v.isEmpty()) return false;
        if (v.startsWith("{") && v.endsWith("}")) return true;
        if (v.contains("%")) return true;
        if (BarElement.isSource(v)) return true;
        return v.matches("-?\\d+(\\.\\d+)?");
    }

    public static String reconstruct(List<Token> tokens, int start, int end) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end; i++) {
            Token tok = tokens.get(i);
            String piece = tok.quoted() ? ("\"" + tok.value().replace("\"", "\\\"") + "\"") : tok.value();
            if (!sb.isEmpty()) {
                String prev = tokens.get(i - 1).quoted() ? "" : tokens.get(i - 1).value();
                if (!"(".equals(prev) && !")".equals(piece)) {
                    sb.append(' ');
                }
            }
            sb.append(piece);
        }
        return sb.toString();
    }

    private static boolean isInfixOp(List<Token> tokens, int index) {
        return index < tokens.size() && !tokens.get(index).quoted() && INFIX_OPS.contains(tokens.get(index).value());
    }

    private static String prevUnquotedWord(List<Token> tokens, int index) {
        if (index < 0 || index >= tokens.size() || tokens.get(index).quoted()) return "";
        return tokens.get(index).value().toLowerCase(Locale.ROOT);
    }

    private static boolean matches(List<Token> tokens, int index, String word) {
        return index < tokens.size() && !tokens.get(index).quoted() && word.equalsIgnoreCase(tokens.get(index).value());
    }
}
