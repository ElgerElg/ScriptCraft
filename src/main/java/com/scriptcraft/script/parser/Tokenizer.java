package com.scriptcraft.script.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * Простейший токенизатор: слова через пробел, строки в двойных кавычках ("..." с \" и "" внутри),
 * запятые вне кавычек считаются пробелами (поэтому "at 0, -20" == "at 0 -20"),
 * переменная в фигурных скобках — один токен целиком, даже с пробелами и запятыми: {my var::%player%},
 * ванильный селектор с аргументами — тоже один токен как есть: @a[distance=..10,name="Steve"].
 */
public final class Tokenizer {
    public record Token(String value, boolean quoted) {
    }

    private Tokenizer() {
    }

    public static List<Token> tokenize(String line) throws ParseException {
        List<Token> tokens = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int i = 0;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '"') {
                flush(tokens, cur);
                StringBuilder str = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < line.length()) {
                    char d = line.charAt(i);
                    if (d == '\\' && i + 1 < line.length()) {
                        char next = line.charAt(i + 1);
                        str.append(next == 'n' ? '\n' : next);
                        i += 2;
                        continue;
                    }
                    if (d == '"') {
                        // "" внутри текста — одна кавычка, строка не кончается.
                        if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                            str.append('"');
                            i += 2;
                            continue;
                        }
                        closed = true;
                        i++;
                        break;
                    }
                    str.append(d);
                    i++;
                }
                if (!closed) {
                    int from = Math.max(0, line.lastIndexOf('"', Math.max(0, i - 1)));
                    String frag = line.substring(from, Math.min(line.length(), from + 36));
                    throw new ParseException(
                            "unclosed quote '\"' — add a closing quote (near: " + frag + ")",
                            "незакрытая кавычка '\"' — добавьте закрывающую кавычку в конце текста (около: " + frag + ")");
                }
                tokens.add(new Token(str.toString(), true));
                continue;
            }
            if (c == '{' && !cur.isEmpty()) {
                // id{nbt} — один токен, кавычки и запятые внутри не режут строку.
                int end = scanCompound(line, i);
                if (end < 0) {
                    String frag = line.substring(i, Math.min(line.length(), i + 36));
                    throw new ParseException(
                            "unclosed brace '{' in NBT — add a matching '}' (near: " + frag + ")",
                            "незакрытая фигурная скобка '{' в NBT — добавьте закрывающую '}' (около: " + frag + ")");
                }
                cur.append(line, i, end);
                i = end;
                continue;
            }
            if (c == '{' && cur.isEmpty()) {
                int end = scanCompound(line, i);
                if (end < 0) {
                    String frag = line.substring(i, Math.min(line.length(), i + 36));
                    throw new ParseException(
                            "unclosed brace '{' in variable — add a matching '}' (near: " + frag + ")",
                            "незакрытая фигурная скобка '{' у переменной — добавьте закрывающую '}' (около: " + frag + ")");
                }
                tokens.add(new Token(line.substring(i, end), false));
                i = end;
                continue;
            }
            if (c == '[' && cur.length() == 2 && cur.charAt(0) == '@') {
                // Аргументы селектора: копируем до парной ']' (с учётом кавычек), запятые внутри не режем.
                int depth = 0;
                boolean inQuote = false;
                int j = i;
                for (; j < line.length(); j++) {
                    char d = line.charAt(j);
                    if (inQuote) {
                        if (d == '\\') {
                            j++;
                        } else if (d == '"' && j + 1 < line.length() && line.charAt(j + 1) == '"') {
                            j++;
                        } else if (d == '"') {
                            inQuote = false;
                        }
                    } else if (d == '"') {
                        inQuote = true;
                    } else if (d == '[') {
                        depth++;
                    } else if (d == ']' && --depth == 0) {
                        break;
                    }
                }
                if (j >= line.length()) {
                    throw new ParseException(
                            "unclosed bracket '[' in selector " + cur + " — close arguments with ']'",
                            "незакрытая скобка '[' в селекторе " + cur + " — закройте аргументы скобкой ']'");
                }
                cur.append(line, i, j + 1);
                i = j + 1;
                continue;
            }
            if (Character.isWhitespace(c) || c == ',') {
                flush(tokens, cur);
            } else if ((c == '(' || c == ')') && (cur.isEmpty() || cur.charAt(0) != '@')) {
                flush(tokens, cur);
                tokens.add(new Token(String.valueOf(c), false));
            } else {
                cur.append(c);
            }
            i++;
        }
        flush(tokens, cur);
        return tokens;
    }

    /** Индекс сразу за парной '}' или -1. Кавычки внутри nbt не закрывают скобку. */
    private static int scanCompound(String line, int open) {
        int depth = 0;
        boolean inQuote = false;
        for (int j = open; j < line.length(); j++) {
            char d = line.charAt(j);
            if (inQuote) {
                if (d == '\\') {
                    j++;
                } else if (d == '"' && j + 1 < line.length() && line.charAt(j + 1) == '"') {
                    j++;
                } else if (d == '"') {
                    inQuote = false;
                }
                continue;
            }
            if (d == '"') {
                inQuote = true;
            } else if (d == '{') {
                depth++;
            } else if (d == '}') {
                if (--depth == 0) {
                    return j + 1;
                }
            }
        }
        return -1;
    }

    private static void flush(List<Token> tokens, StringBuilder cur) {
        if (!cur.isEmpty()) {
            tokens.add(new Token(cur.toString(), false));
            cur.setLength(0);
        }
    }
}
