package com.scriptcraft.script.parser;

import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.script.runtime.Effects;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.Target;

import java.util.List;
import java.util.Locale;

/**
 * set slot 0 of player to 1 diamond [named/with name "тест"] [with lore "..."] [with nbt {Unbreakable:1b}]
 * clear slot hotbar 1 of player's inventory
 */
final class SlotSyntax {
    private SlotSyntax() {
    }

    record ItemModifiers(@org.jetbrains.annotations.Nullable Expression name,
                         java.util.List<Expression> lore,
                         @org.jetbrains.annotations.Nullable Expression nbt,
                         int end) {
    }

    static ItemModifiers parseModifiers(List<Token> t, int i) throws ParseException {
        Expression name = null;
        java.util.List<Expression> lore = new java.util.ArrayList<>();
        Expression nbt = null;
        while (i < t.size()) {
            if (word(t, i).equals("named") || (word(t, i).equals("with") && word(t, i + 1).equals("name"))) {
                int start = word(t, i).equals("named") ? i + 1 : i + 2;
                ExprParser.Parsed parsed = parseModValue(t, start);
                name = parsed.expression();
                i = parsed.end();
                continue;
            }
            if (word(t, i).equals("with") && word(t, i + 1).equals("lore")) {
                int cur = i + 2;
                if (cur >= t.size()) {
                    throw new ParseException("need: with lore \"...\"", "нужно: with lore \"...\"");
                }
                while (cur < t.size()) {
                    ExprParser.Parsed parsed = parseModValue(t, cur);
                    lore.add(parsed.expression());
                    cur = parsed.end();
                    if (cur < t.size() && word(t, cur).equals(",")) {
                        cur++;
                        continue;
                    }
                    if (cur < t.size() && !isModifierStart(t, cur)) {
                        // Несколько строк через пробел или запятую до следующего модификатора
                        if (t.get(cur).quoted() || (t.get(cur).value().startsWith("{") && t.get(cur).value().endsWith("}"))) {
                            continue;
                        }
                    }
                    break;
                }
                i = cur;
                continue;
            }
            if (word(t, i).equals("with") && word(t, i + 1).equals("nbt")) {
                if (i + 2 >= t.size()) {
                    throw new ParseException("need: with nbt <tag>", "нужно: with nbt <тег>");
                }
                Token tag = t.get(i + 2);
                if (rawNbt(tag)) {
                    nbt = new Expression.Literal(tag.value());
                    i += 3;
                    continue;
                }
                ExprParser.Parsed parsed = parseModValue(t, i + 2);
                nbt = parsed.expression();
                i = parsed.end();
                continue;
            }
            break;
        }
        return new ItemModifiers(name, java.util.List.copyOf(lore), nbt, i);
    }

    private static ExprParser.Parsed parseModValue(List<Token> t, int start) throws ParseException {
        if (start >= t.size()) {
            throw new ParseException("missing modifier value", "отсутствует значение модификатора");
        }
        // Если дальше идёт ещё один модификатор (named ... with lore ...), берём только 1 атом
        int end = start + 1;
        while (end < t.size() && !isModifierStart(t, end) && !word(t, end).equals(",")) {
            end++;
        }
        ExprParser.Parsed parsed = ExprParser.parse(t.subList(start, end), 0);
        return new ExprParser.Parsed(parsed.expression(), start + parsed.end());
    }

    static boolean isModifierStart(List<Token> t, int i) {
        String w = word(t, i);
        if (w.equals("named")) return true;
        if (w.equals("with")) {
            String next = word(t, i + 1);
            return next.equals("name") || next.equals("lore") || next.equals("nbt");
        }
        return false;
    }

    static Effects.SetSlot parseSet(List<Token> t) throws ParseException {
        Cursor slot = readSlot(t, 2);
        int i = expect(t, slot.end, "of");
        Held target = readTarget(t, i);
        i = expect(t, target.end, "to");
        ExprParser.Parsed first = ExprParser.parse(t, i);
        Expression count = null;
        Expression item;
        if (stops(word(t, first.end()))) {
            item = first.expression();
            i = first.end();
        } else {
            count = first.expression();
            ExprParser.Parsed next = ExprParser.parse(t, first.end());
            item = next.expression();
            i = next.end();
        }
        ItemModifiers mods = parseModifiers(t, i);
        if (mods.end() < t.size()) {
            throw new ParseException("extra text: " + t.get(mods.end()).value(), "лишний текст: " + t.get(mods.end()).value());
        }
        return new Effects.SetSlot(slot.expression, slot.hotbar, target.target, count, item, mods.name(), mods.lore(), mods.nbt());
    }

    static Effects.SetSlot parseClear(List<Token> t) throws ParseException {
        Cursor slot = readSlot(t, 2);
        int i = expect(t, slot.end, "of");
        Held target = readTarget(t, i);
        if (target.end != t.size()) {
            throw new ParseException("extra text: " + t.get(target.end).value(), "лишний текст: " + t.get(target.end).value());
        }
        return new Effects.SetSlot(slot.expression, slot.hotbar, target.target, null, null, null, null);
    }

    private static Cursor readSlot(List<Token> t, int i) throws ParseException {
        if (word(t, i).equals("hotbar")) {
            ExprParser.Parsed n = ExprParser.parseKeyBeforeOf(t, i + 1);
            return new Cursor(n.expression(), true, n.end());
        }
        ExprParser.Parsed n = ExprParser.parseKeyBeforeOf(t, i);
        return new Cursor(n.expression(), false, n.end());
    }

    private static Held readTarget(List<Token> t, int i) throws ParseException {
        if (word(t, i).equals("player's") && word(t, i + 1).equals("inventory")) {
            return new Held(new Target.Self(), i + 2);
        }
        if (word(t, i).equals("loop-player's") && word(t, i + 1).equals("inventory")) {
            return new Held(new Target.LoopPlayer(), i + 2);
        }
        if (word(t, i).equals("targeted") && word(t, i + 1).equals("player's") && word(t, i + 2).equals("inventory")) {
            return new Held(new Target.Targeted(new Target.Self()), i + 3);
        }
        TargetParser.Parsed parsed = TargetParser.parse(t, i);
        if (parsed == null) {
            throw new ParseException("need: set slot <слот> of <цель> to <предмет>",
                    "нужно: set slot <слот> of <цель> to <предмет>");
        }
        int end = parsed.end();
        if (word(t, end).equals("'s")) {
            end++;
        }
        if (word(t, end).equals("inventory")) {
            end++;
        }
        return new Held(parsed.target(), end);
    }

    private static boolean rawNbt(Token tag) {
        String value = tag.value();
        return !tag.quoted() && value.startsWith("{") && value.endsWith("}") && value.contains(":") && !value.contains("::");
    }

    private static boolean stops(String word) {
        return word.isEmpty() || word.equals("named") || word.equals("with");
    }

    private static int expect(List<Token> t, int i, String word) throws ParseException {
        if (!word(t, i).equals(word)) {
            throw new ParseException("need '" + word + "'", "нужно '" + word + "'");
        }
        return i + 1;
    }

    private static String word(List<Token> t, int i) {
        return i < t.size() && !t.get(i).quoted() ? t.get(i).value().toLowerCase(Locale.ROOT) : "";
    }

    private record Cursor(Expression expression, boolean hotbar, int end) {
    }

    private record Held(Target target, int end) {
    }
}
