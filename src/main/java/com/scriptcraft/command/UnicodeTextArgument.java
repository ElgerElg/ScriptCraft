package com.scriptcraft.command;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import java.util.Collection;
import java.util.List;

/**
 * Аргумент команды Brigadier, принимающий любые Unicode-символы (кириллицу, спецсимволы, знаки препинания и т.д.)
 * без необходимости оборачивать слово в кавычки. Если аргумент всё же начинается с {@code "} или {@code '},
 * читает строку в кавычках (включая пробелы).
 */
public final class UnicodeTextArgument implements ArgumentType<String> {
    private static final List<String> EXAMPLES = List.of("Привет", "hello", "\"текст с пробелами\"");

    public static UnicodeTextArgument unicodeText() {
        return new UnicodeTextArgument();
    }

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        if (!reader.canRead()) {
            return "";
        }
        char first = reader.peek();
        if (first == '"' || first == '\'') {
            return reader.readQuotedString();
        }
        int start = reader.getCursor();
        while (reader.canRead() && !Character.isWhitespace(reader.peek())) {
            reader.skip();
        }
        return reader.getString().substring(start, reader.getCursor());
    }

    @Override
    public Collection<String> getExamples() {
        return EXAMPLES;
    }
}
