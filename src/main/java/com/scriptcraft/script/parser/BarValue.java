package com.scriptcraft.script.parser;

import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.screen.BarElement;

import java.util.List;
import java.util.Locale;

/** Shared by the script parser and Studio. The client samples the local player every frame. */
public record BarValue(String value, int end) {
    public static BarValue read(List<Token> tokens, int start) {
        Token first = tokens.get(start);
        if (first.quoted()) return new BarValue(first.value(), start + 1);

        String source = first.value().toLowerCase(Locale.ROOT);
        int end = start + 1;
        if (source.equals("max") && matches(tokens, end, "health")) {
            source = "max_health";
            end++;
        }
        if (!BarElement.isSource(source)) return new BarValue(first.value(), end);
        if ((source.equals("health") || source.equals("max_health"))
                && matches(tokens, end, "of") && matches(tokens, end + 1, "player")) {
            end += 2;
        }
        return new BarValue(source, end);
    }

    /** Normalize a complete value typed into a Studio inspector field. */
    public static String fromField(String raw) {
        String value = raw.strip();
        if (value.isEmpty()) return value;
        try {
            List<Token> tokens = Tokenizer.tokenize(value);
            if (!tokens.isEmpty() && !tokens.get(0).quoted()) {
                BarValue parsed = read(tokens, 0);
                if (parsed.end() == tokens.size()) return parsed.value();
            }
        } catch (ParseException ignored) {
            // Preserve incomplete input until the user finishes editing it.
        }
        return value;
    }

    private static boolean matches(List<Token> tokens, int index, String word) {
        return index < tokens.size() && !tokens.get(index).quoted() && word.equalsIgnoreCase(tokens.get(index).value());
    }
}
