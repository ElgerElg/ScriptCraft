package com.scriptcraft.script.parser;

import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.script.runtime.EntityTarget;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.Target;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Разбор цели (кому применять действие). Цель может занимать несколько слов, поэтому парсер
 * получает токены и позицию и возвращает цель + позицию после неё.
 *
 * <pre>
 * player | %player%                           — игрок из контекста
 * loop-player                                 — текущий игрок цикла "loop ...:"
 * all players | @a                            — все онлайн
 * @p | @r | @s | @a[distance=..10]            — ванильные селекторы (только игроки, @e нельзя)
 * targeted player [of &lt;цель&gt;]              — на кого смотрит игрок (луч до targetedPlayerRange блоков)
 * target of &lt;цель&gt;                           — то же самое
 * [other] players in radius N of &lt;цель&gt;      — игроки в радиусе N (тот же мир); other — без самих центров
 * [other] players within N [blocks] of &lt;цель&gt; — то же самое
 * "Steve" | {var} | Steve                     — игрок по имени
 * </pre>
 * Разбор детерминированный (без перебора): каждая форма однозначно определяется первыми словами.
 */
final class TargetParser {
    /** Результат: цель и индекс первого токена после неё. */
    record Parsed(Target target, int end) {
    }

    /** Результат разбора цели-сущности (игроки, targeted entity, entities in radius, @e). */
    record ParsedEntity(EntityTarget target, int end) {
    }

    private static final Pattern SELECTOR = Pattern.compile("@[aprs](\\[.*])?", Pattern.DOTALL);
    private static final Pattern ENTITY_SELECTOR = Pattern.compile("@e(\\[.*])?", Pattern.DOTALL);

    /** Универсальный центр радиуса: игрок, сущность, блок события, targeted block, loop-block или любая локация. */
    record RadiusCenter(@Nullable Target playerTarget, @Nullable EntityTarget entityTarget,
                        @Nullable Expression locExpr, int end) {
    }

    static RadiusCenter parseRadiusCenter(List<Token> t, int idx, String example) throws ParseException {
        if (idx >= t.size()) {
            throw new ParseException("не указан центр радиуса (пример: " + example + ")");
        }
        String w = word(t, idx);
        String w1 = word(t, idx + 1);
        String normLoop = normalizeLoopToken(w);
        if (w.equals("block") || w.equals("event-block") || w.equals("event_block") || w.equals("clicked-block")) {
            return new RadiusCenter(null, null, new Expression.Look("loc-event-block"), idx + 1);
        }
        if ((w.equals("event") || w.equals("clicked")) && w1.equals("block")) {
            return new RadiusCenter(null, null, new Expression.Look("loc-event-block"), idx + 2);
        }
        if (normLoop.equals("loop-block") || normLoop.equals("loop-location")) {
            return new RadiusCenter(null, null, new Expression.Look("loc-loop-block"), idx + 1);
        }
        if (normLoop.matches("loop-(?:block|location)-[1-9]\\d*")) {
            String depth = normLoop.substring(normLoop.lastIndexOf('-') + 1);
            return new RadiusCenter(null, null, new Expression.EventValue("loop-location-" + depth), idx + 1);
        }
        if (w.equals("targeted") && w1.equals("block")) {
            return new RadiusCenter(null, null, new Expression.Look("loc-block"), idx + 2);
        }
        if (w.equals("location") || (w.equals("raycast") && (w1.equals("hit") || w1.equals("location")))) {
            ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
            return new RadiusCenter(null, null, ep.expression(), ep.end());
        }
        if (normLoop.equals("loop-entity") || normLoop.matches("loop-entity-[1-9]\\d*")
                || (w.equals("targeted") && w1.equals("entity"))
                || (w.equals("clicked") && w1.equals("entity"))
                || (w.equals("last") && w1.equals("spawned"))
                || (w.equals("spawned") && w1.equals("entity"))
                || (w.equals("raycast") && w1.equals("entity"))
                || ((w.equals("vehicle") || w.equals("mount")) && w1.equals("of"))
                || w.equals("npc")) {
            ParsedEntity pe = parseEntity(t, idx);
            if (pe != null) {
                return new RadiusCenter(null, pe.target(), null, pe.end());
            }
        }
        Parsed pt = required(t, idx, example);
        return new RadiusCenter(pt.target(), null, null, pt.end());
    }

    /**
     * @return цель или null, если с позиции i цель не начинается
     * @throws ParseException начало формы узнано ("players ...", "target of ..."), но дальше ошибка
     */
    @Nullable
    static Parsed parse(List<Token> t, int i) throws ParseException {
        if (i >= t.size()) {
            return null;
        }
        Token tok = t.get(i);
        if (!tok.quoted() && word(t, i).equals("(")) {
            int depth = 0;
            int close = -1;
            for (int k = i; k < t.size(); k++) {
                String kw = word(t, k);
                if (kw.equals("(")) depth++;
                else if (kw.equals(")")) {
                    depth--;
                    if (depth == 0) {
                        close = k;
                        break;
                    }
                }
            }
            if (close > i + 1) {
                ExprParser.Parsed inner = ExprParser.parse(t.subList(i + 1, close), 0);
                if (inner.end() == close - i - 1) {
                    if (word(t, close + 1).equals("parsed") && word(t, close + 2).equals("as")) {
                        return matchParsedPlayerTail(inner.expression(), t, close + 1);
                    }
                    if (inner.expression() instanceof Expression.ParsedAs pa
                            && (pa.kind().equals("player") || pa.kind().equals("offline_player"))) {
                        return new Parsed(new Target.Named(pa), close + 1);
                    }
                }
            }
            return null;
        }
        if (tok.quoted()) {
            if (word(t, i + 1).equals("parsed") && word(t, i + 2).equals("as")) {
                return matchParsedPlayerTail(new Expression.Text(tok.value()), t, i + 1);
            }
            return new Parsed(new Target.Named(new Expression.Text(tok.value())), i + 1);
        }
        String v = tok.value();
        String w = v.toLowerCase(Locale.ROOT);
        if ((w.equals("arg") || w.equals("argument")) && word(t, i + 1).matches("[1-9]\\d*")) {
            Expression argExpr = new Expression.Arg(Integer.parseInt(word(t, i + 1)), null);
            if (word(t, i + 2).equals("parsed") && word(t, i + 3).equals("as")) {
                return matchParsedPlayerTail(argExpr, t, i + 2);
            }
            return new Parsed(new Target.Named(argExpr), i + 2);
        }
        if (w.equals("offline") && word(t, i + 1).equals("player-argument")) {
            return new Parsed(new Target.Named(new Expression.Arg(0, com.scriptcraft.script.runtime.ArgType.OFFLINE)), i + 2);
        }
        if (v.length() > 2 && v.startsWith("{") && v.endsWith("}")) {
            String inner = v.substring(1, v.length() - 1).strip();
            if (inner.endsWith("::*") && inner.length() > 3) {
                return new Parsed(new Target.VarList(inner.substring(0, inner.length() - 3)), i + 1);
            }
            if (word(t, i + 1).equals("parsed") && word(t, i + 2).equals("as")) {
                return matchParsedPlayerTail(ScriptParser.expression(tok), t, i + 1);
            }
            return new Parsed(new Target.Named(ScriptParser.expression(tok)), i + 1);
        }
        FuncType local = ScriptParser.localType(w);
        if (local == FuncType.PLAYER || local == FuncType.OFFLINE) {
            String key = w;
            if (key.length() > 2 && key.startsWith("%") && key.endsWith("%")) {
                key = key.substring(1, key.length() - 1);
            }
            return new Parsed(new Target.Local(key), i + 1);
        }
        if (local != null) {
            return null;
        }
        switch (w) {
            case "player", "%player%", "sender", "%sender%", "command-sender", "executor" -> {
                return new Parsed(new Target.Self(), i + 1);
            }
            case "loop-player", "%loop-player%", "loop_player", "%loop_player%" -> {
                return new Parsed(new Target.LoopPlayer(), i + 1);
            }
            case "victim", "attacker", "shooter" -> {
                return new Parsed(new Target.Named(new Expression.EventValue(w)), i + 1);
            }
            case "target", "%target%", "target-player", "target_player", "looked-player", "looked_player",
                    "event-entity", "event_entity" -> {
                if (w.equals("target") && word(t, i + 1).equals("of")) {
                    break;
                }
                return new Parsed(new Target.LookTarget(), i + 1);
            }
            case "looked" -> {
                String nw = word(t, i + 1);
                if (nw.equals("player") || nw.equals("entity")) {
                    return new Parsed(new Target.LookTarget(), i + 2);
                }
            }
            case "event" -> {
                if (word(t, i + 1).equals("entity")) {
                    return new Parsed(new Target.LookTarget(), i + 2);
                }
            }
            case "clicked" -> {
                if (word(t, i + 1).equals("player")) {
                    return new Parsed(new Target.Named(new Expression.EventValue("clicked_player")), i + 2);
                }
                if (word(t, i + 1).equals("block") || word(t, i + 1).equals("entity")) {
                    return null;
                }
            }
            default -> {
            }
        }
        String cleanLoop = normalizeLoopToken(w);
        if (cleanLoop.equals("loop-player")) {
            return new Parsed(new Target.LoopPlayer(), i + 1);
        }
        if (cleanLoop.matches("loop-(?:value|index|player|number)(?:-[1-9]\\d*)?")) {
            return new Parsed(new Target.Named(new Expression.EventValue(cleanLoop)), i + 1);
        }
        // Не-игроковые loop/event/локационные выражения не должны перехватываться как Target.Named (имя игрока)!
        if (cleanLoop.matches("loop-(?:block|location|x|y|z|item|slot|world|entity|entity-uuid)(?:-[1-9]\\d*)?")) {
            return null;
        }
        if (w.equals("event-block") || w.equals("event_block") || w.equals("clicked-block")
                || w.equals("event-item") || w.equals("event_item")
                || w.equals("event-world") || w.equals("event_world")
                || w.equals("event-location") || w.equals("event_location")
                || w.equals("raycast") || w.equals("behind")
                || w.startsWith("~~") || w.startsWith("~vector")
                || w.startsWith("^^^") || w.startsWith("^^vector") || w.startsWith("^vector")) {
            return null;
        }
        if (w.equals("event") && word(t, i + 1).equals("block")) {
            return null;
        }
        if (w.equals("targeted") && word(t, i + 1).equals("location")) {
            return null;
        }
        if (w.equals("location") && (word(t, i + 1).equals("of") || word(t, i + 1).equals("at") || word(t, i + 1).equals("("))) {
            return null;
        }
        if (w.equals("block") && (word(t, i + 1).equals("at") || word(t, i + 1).equals("data"))) {
            return null;
        }
        if (w.equals("in") && word(t, i + 1).equals("front") && word(t, i + 2).equals("of")) {
            return null;
        }
        if (v.startsWith("@")) {
            if (!SELECTOR.matcher(v).matches()) {
                throw new ParseException("неподдерживаемый селектор '" + v + "': можно @a, @p, @r, @s (и с [аргументами]), @e нельзя — только игроки");
            }
            if (v.equals("@a")) {
                return new Parsed(new Target.All(), i + 1);
            }
            return new Parsed(new Target.Selector(v), i + 1);
        }
        if (w.equals("all") && word(t, i + 1).equals("players")) {
            if (word(t, i + 2).equals("in") && i + 3 < t.size()) {
                int wIdx = word(t, i + 3).equals("world") ? i + 4 : i + 3;
                if (wIdx < t.size()) {
                    ExprParser.Parsed wp = ExprParser.parseAtom(t, wIdx);
                    return new Parsed(new Target.InWorld(wp.expression()), wp.end());
                }
            }
            return new Parsed(new Target.All(), i + 2);
        }
        if (w.equals("targeted") && (word(t, i + 1).equals("entity") || word(t, i + 1).equals("block"))) {
            throw new ParseException(
                    "targeted entity and targeted block are for %targeted entity%, %targeted block% and nbt",
                    "targeted entity и targeted block — для %targeted entity%, %targeted block% и nbt");
        }
        if (w.equals("targeted") && word(t, i + 1).equals("player")) {
            if (word(t, i + 2).equals("of")) {
                Parsed base = required(t, i + 3, "targeted player of <цель>");
                return new Parsed(new Target.Targeted(base.target()), base.end());
            }
            return new Parsed(new Target.Targeted(new Target.Self()), i + 2);
        }
        if (w.equals("target") && word(t, i + 1).equals("of")) {
            Parsed base = required(t, i + 2, "target of <цель>");
            return new Parsed(new Target.Targeted(base.target()), base.end());
        }
        boolean other = w.equals("other") && word(t, i + 1).equals("players");
        int j = other ? i + 1 : i;
        if (word(t, j).equals("players")) {
            int n;
            if (word(t, j + 1).equals("in") && word(t, j + 2).equals("radius")) {
                n = j + 3;
            } else if (word(t, j + 1).equals("within")) {
                n = j + 2;
            } else {
                throw new ParseException("ожидается: players in radius N of <цель>");
            }
            if (n >= t.size()) {
                throw new ParseException("не указан радиус: players in radius 10 of player");
            }
            Expression radius = ScriptParser.expression(t.get(n));
            if (radius instanceof Expression.Text) {
                throw new ParseException("радиус должен быть числом или {переменной}, а не '" + t.get(n).value() + "'");
            }
            int k = n + 1;
            if (word(t, k).equals("blocks") || word(t, k).equals("block")) {
                k++;
            }
            if (!word(t, k).equals("of") && !word(t, k).equals("around")) {
                throw new ParseException("ожидается 'of <центр>': players in radius 10 of player|block|location");
            }
            RadiusCenter rc = parseRadiusCenter(t, k + 1, "players in radius 10 of player");
            return new Parsed(new Target.InRadius(radius, rc.playerTarget(), rc.entityTarget(), rc.locExpr(), other), rc.end());
        }
        // Любое другое слово — имя игрока (как раньше: heal Steve, heal %args%), либо <слово> parsed as [offline] player.
        if (word(t, i + 1).equals("parsed") && word(t, i + 2).equals("as")) {
            return matchParsedPlayerTail(ScriptParser.expression(tok), t, i + 1);
        }
        return new Parsed(new Target.Named(ScriptParser.expression(tok)), i + 1);
    }

    /**
     * Если после базового выражения стоит {@code parsed as [online|offline] player}, возвращает цель-игрока;
     * если там другой тип ({@code parsed as integer}, {@code parsed as number} и т.д.), возвращает {@code null},
     * чтобы разбор ушёл в {@link ExprParser}.
     */
    @Nullable
    private static Parsed matchParsedPlayerTail(Expression base, List<Token> t, int at) throws ParseException {
        ExprParser.Parsed pa = ExprParser.parseParsedAsTail(base, t, at);
        if (pa.expression() instanceof Expression.ParsedAs parsed
                && (parsed.kind().equals("player") || parsed.kind().equals("offline_player"))) {
            return new Parsed(new Target.Named(parsed), pa.end());
        }
        return null;
    }

    /**
     * Разбор цели-сущности: targeted entity [of &lt;цель&gt;], [other] entities in radius N of &lt;цель&gt;,
     * селектор @e[...], либо любая цель-игрок (player, targeted player, all players, ...).
     */
    @Nullable
    static ParsedEntity parseEntity(List<Token> t, int i) throws ParseException {
        if (i >= t.size()) {
            return null;
        }
        Token tok = t.get(i);
        if (!tok.quoted()) {
            String v = tok.value();
            String w = v.toLowerCase(Locale.ROOT);
            String normLoop = normalizeLoopToken(w);
            if (normLoop.equals("loop-entity")) {
                return new ParsedEntity(new EntityTarget.LoopEntity(), i + 1);
            }
            if (normLoop.matches("loop-entity-[1-9]\\d*")) {
                String depth = normLoop.substring("loop-entity-".length());
                return new ParsedEntity(new EntityTarget.Players(new Target.Named(new Expression.EventValue("loop-entity-uuid-" + depth))), i + 1);
            }
            if (w.equals("all") && i + 1 < t.size()) {
                String k1 = word(t, i + 1);
                String allFilter = null;
                int afterAll = i + 2;
                if (k1.equals("entities")) {
                    allFilter = "";
                } else if (k1.equals("mobs")) {
                    allFilter = "mobs";
                } else if (k1.equals("items") || (k1.equals("dropped") && word(t, i + 2).equals("items"))) {
                    allFilter = "items";
                    if (k1.equals("dropped")) afterAll = i + 3;
                } else if (k1.equals("living") && word(t, i + 2).equals("entities")) {
                    allFilter = "living";
                    afterAll = i + 3;
                }
                if (allFilter != null) {
                    Expression wExpr = null;
                    if (word(t, afterAll).equals("in") && afterAll + 1 < t.size()) {
                        int wIdx = word(t, afterAll + 1).equals("world") ? afterAll + 2 : afterAll + 1;
                        if (wIdx < t.size()) {
                            ExprParser.Parsed wp = ExprParser.parseAtom(t, wIdx);
                            wExpr = wp.expression();
                            afterAll = wp.end();
                        }
                    }
                    return new ParsedEntity(new EntityTarget.AllInWorld(wExpr, allFilter), afterAll);
                }
            }
            if (w.equals("last") && word(t, i + 1).equals("spawned") && word(t, i + 2).equals("entity")) {
                return new ParsedEntity(new EntityTarget.LastSpawned(), i + 3);
            }
            if (w.equals("spawned") && word(t, i + 1).equals("entity")) {
                return new ParsedEntity(new EntityTarget.LastSpawned(), i + 2);
            }
            if (w.equals("raycast") && word(t, i + 1).equals("hit") && word(t, i + 2).equals("entity")) {
                return new ParsedEntity(new EntityTarget.RaycastHit(), i + 3);
            }
            if (w.equals("raycast") && word(t, i + 1).equals("entity")) {
                return new ParsedEntity(new EntityTarget.RaycastHit(), i + 2);
            }
            if ((w.equals("vehicle") || w.equals("mount")) && word(t, i + 1).equals("of")) {
                Parsed base = required(t, i + 2, w + " of <цель>");
                return new ParsedEntity(new EntityTarget.VehicleOf(base.target()), base.end());
            }
            if (w.equals("victim") || w.equals("attacker") || w.equals("shooter")) {
                return new ParsedEntity(new EntityTarget.ContextEntity(w), i + 1);
            }
            if ((w.equals("target") && !word(t, i + 1).equals("of")) || w.equals("%target%")
                    || w.equals("target-entity") || w.equals("target_entity")
                    || w.equals("target-player") || w.equals("target_player")
                    || w.equals("looked-entity") || w.equals("looked_entity")
                    || w.equals("looked-player") || w.equals("looked_player")) {
                return new ParsedEntity(new EntityTarget.ContextEntity("target"), i + 1);
            }
            if (w.equals("looked") && (word(t, i + 1).equals("entity") || word(t, i + 1).equals("player"))) {
                return new ParsedEntity(new EntityTarget.ContextEntity("target"), i + 2);
            }
            if (w.equals("event-entity") || w.equals("event_entity")) {
                return new ParsedEntity(new EntityTarget.ContextEntity("event_entity"), i + 1);
            }
            if (w.equals("event") && word(t, i + 1).equals("entity")) {
                return new ParsedEntity(new EntityTarget.ContextEntity("event_entity"), i + 2);
            }
            if (w.equals("clicked") && word(t, i + 1).equals("entity")) {
                return new ParsedEntity(new EntityTarget.ContextEntity("clicked_entity"), i + 2);
            }
            if (w.equals("npc") && i + 1 < t.size()) {
                ExprParser.Parsed idExpr = ExprParser.parseAtom(t, i + 1);
                return new ParsedEntity(new EntityTarget.NpcById(idExpr.expression()), idExpr.end());
            }
            if (w.equals("targeted") && word(t, i + 1).equals("entity")) {
                if (word(t, i + 2).equals("of")) {
                    Parsed base = required(t, i + 3, "targeted entity of <цель>");
                    return new ParsedEntity(new EntityTarget.TargetedEntity(base.target()), base.end());
                }
                return new ParsedEntity(new EntityTarget.TargetedEntity(new Target.Self()), i + 2);
            }
            if (v.startsWith("@e") && ENTITY_SELECTOR.matcher(v).matches()) {
                return new ParsedEntity(new EntityTarget.Selector(v), i + 1);
            }
            boolean other = w.equals("other") && (word(t, i + 1).equals("entities")
                    || word(t, i + 1).equals("mobs") || word(t, i + 1).equals("living"));
            int j = other ? i + 1 : i;
            String kindWord = word(t, j);
            String entFilter = null;
            int afterKind = j + 1;
            if (kindWord.equals("entities")) {
                entFilter = "";
            } else if (kindWord.equals("mobs")) {
                entFilter = "mobs";
            } else if (kindWord.equals("items") || (kindWord.equals("dropped") && word(t, j + 1).equals("items"))) {
                entFilter = "items";
                if (kindWord.equals("dropped")) afterKind = j + 2;
            } else if (kindWord.equals("living") && word(t, j + 1).equals("entities")) {
                entFilter = "living";
                afterKind = j + 2;
            }
            if (entFilter != null && ((word(t, afterKind).equals("in") && word(t, afterKind + 1).equals("radius"))
                    || word(t, afterKind).equals("within"))) {
                int n = word(t, afterKind).equals("within") ? afterKind + 1 : afterKind + 2;
                if (n >= t.size()) {
                    throw new ParseException("не указан радиус: entities in radius 10 of player");
                }
                Expression radius = ScriptParser.expression(t.get(n));
                if (radius instanceof Expression.Text) {
                    throw new ParseException("радиус должен быть числом или {переменной}, а не '" + t.get(n).value() + "'");
                }
                int k = n + 1;
                if (word(t, k).equals("blocks") || word(t, k).equals("block")) {
                    k++;
                }
                if (!word(t, k).equals("of") && !word(t, k).equals("around")) {
                    throw new ParseException("ожидается 'of <центр>': entities in radius 10 of player|block|location");
                }
                RadiusCenter rc = parseRadiusCenter(t, k + 1, "entities in radius 10 of player");
                return new ParsedEntity(new EntityTarget.InRadius(
                        radius, rc.playerTarget(), rc.entityTarget(), rc.locExpr(), other, entFilter), rc.end());
            }
        }
        Parsed playerTarget = parse(t, i);
        return playerTarget == null ? null : new ParsedEntity(new EntityTarget.Players(playerTarget.target()), playerTarget.end());
    }

    /** Цель, которая должна занять ровно токены [from, size). */
    static Target parseWhole(List<Token> t, int from, String example) throws ParseException {
        Parsed p = required(t, from, example);
        if (p.end() != t.size()) {
            throw new ParseException("лишние слова после цели: '" + t.get(p.end()).value() + "' (пример: " + example + ")");
        }
        return p.target();
    }

    /**
     * Разбирает притяжательную цель в стиле Skript:
     * {@code player's}, {@code sender's}, {@code loop-player's}, {@code arg-1's}, {@code {_p}'s},
     * {@code targeted player's}, {@code clicked player's}, {@code Steve's}.
     * Возвращает цель и индекс первого токена ПОСЛЕ {@code 's}, либо {@code null}.
     */
    @Nullable
    static Parsed parsePossessive(List<Token> t, int i) throws ParseException {
        if (i >= t.size()) {
            return null;
        }
        Token tok = t.get(i);
        if (!tok.quoted()) {
            String raw = tok.value();
            String low = raw.toLowerCase(Locale.ROOT);
            // Двухсловные притяжательные: targeted player's, clicked player's, arg 1's, offline player-argument's
            if (low.equals("targeted") && word(t, i + 1).equals("player's")) {
                return new Parsed(new Target.Targeted(new Target.Self()), i + 2);
            }
            if (low.equals("clicked") && word(t, i + 1).equals("player's")) {
                return new Parsed(new Target.Named(new Expression.EventValue("clicked_player")), i + 2);
            }
            if ((low.equals("arg") || low.equals("argument")) && word(t, i + 1).matches("[1-9]\\d*'s")) {
                String numPart = word(t, i + 1);
                int idx = Integer.parseInt(numPart.substring(0, numPart.length() - 2));
                return new Parsed(new Target.Named(new Expression.Arg(idx, null)), i + 2);
            }
            if (low.equals("offline") && word(t, i + 1).equals("player-argument's")) {
                return new Parsed(new Target.Named(new Expression.Arg(0, com.scriptcraft.script.runtime.ArgType.OFFLINE)), i + 2);
            }
            // Однословное <цель>'s (player's, loop-player's, arg-1's, p's, Steve's...)
            if (low.endsWith("'s") && raw.length() > 2) {
                Token stripped = new Token(raw.substring(0, raw.length() - 2), false);
                Parsed inner = parse(List.of(stripped), 0);
                if (inner != null && inner.end() == 1) {
                    return new Parsed(inner.target(), i + 1);
                }
            }
        }
        // Двухтокеновое <цель> 's (например {_p} 's, (arg-1 parsed as player) 's, "Steve" 's)
        Parsed base = parse(t, i);
        if (base != null && word(t, base.end()).equals("'s")) {
            return new Parsed(base.target(), base.end() + 1);
        }
        return null;
    }

    private static String normalizeLoopToken(String w) {
        String s = (w.length() > 2 && w.startsWith("%") && w.endsWith("%")) ? w.substring(1, w.length() - 1) : w;
        if (s.startsWith("loop_") || (s.startsWith("loop-") && s.indexOf('_') >= 0)) {
            return s.replace('_', '-');
        }
        return s;
    }

    private static Parsed required(List<Token> t, int i, String example) throws ParseException {
        Parsed p = parse(t, i);
        if (p == null) {
            throw new ParseException("не указана цель (пример: " + example + ")");
        }
        return p;
    }

    private static String word(List<Token> t, int i) {
        return i < t.size() && !t.get(i).quoted() ? t.get(i).value().toLowerCase(Locale.ROOT) : "";
    }
}
