package com.scriptcraft.script.parser;

import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.script.runtime.ArgType;
import com.scriptcraft.script.runtime.EntityTarget;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.Target;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Значение из нескольких слов: health of player, player's world, random integer between 1 and 10,
 * distance between player and targeted block, tps, либо один токен (число, "текст", {переменная}).
 * Останавливается перед оператором условия (is, and, or, &gt;, ...), не съедая его.
 */
public final class ExprParser {
    public record Parsed(Expression expression, int end) {
    }

    private static final Set<String> STOP = Set.of(
            "is", "and", "or", ">", "<", ">=", "<=", "=>", "=<", "=", "==", "!=", "<>",
            "contains", "starts", "ends", "does");

    /** Имена свойств от длинных к коротким, чтобы "food level" не разобралось как "food". */
    private static final Object[][] PROPS = {
            {words("max", "health"), Expression.Prop.MAX_HEALTH},
            {words("max", "air"), Expression.Prop.MAX_AIR},
            {words("skin", "model"), Expression.Prop.SKIN_MODEL},
            {words("skin", "style"), Expression.Prop.SKIN_MODEL},
            {words("skin", "glow"), Expression.Prop.SKIN_GLOW},
            {words("visual", "scale"), Expression.Prop.VISUAL_SCALE},
            {words("vehicle", "speed"), Expression.Prop.VEHICLE_SPEED},
            {words("seat", "count"), Expression.Prop.VEHICLE_SEAT_COUNT},
            {words("free", "seats"), Expression.Prop.VEHICLE_FREE_SEATS},
            {words("driver"), Expression.Prop.VEHICLE_DRIVER},
            {words("passengers"), Expression.Prop.VEHICLE_PASSENGERS},
            {words("seat"), Expression.Prop.VEHICLE_SEAT},
            {words("step", "height"), Expression.Prop.STEP_HEIGHT},
            {words("active", "screen"), Expression.Prop.SCREEN},
            {words("current", "screen"), Expression.Prop.SCREEN},
            {words("open", "screen"), Expression.Prop.SCREEN},
            {words("screen"), Expression.Prop.SCREEN},
            {words("food", "level"), Expression.Prop.FOOD},
            {words("xp", "level"), Expression.Prop.LEVEL},
            {words("walk", "speed"), Expression.Prop.WALK_SPEED},
            {words("fly", "speed"), Expression.Prop.FLY_SPEED},
            {words("flying", "speed"), Expression.Prop.FLY_SPEED},
            {words("held", "item"), Expression.Prop.HELD},
            {words("main", "hand"), Expression.Prop.HELD},
            {words("offhand", "item"), Expression.Prop.OFFHAND},
            {words("offhand", "tool"), Expression.Prop.OFFHAND},
            {words("off", "hand"), Expression.Prop.OFFHAND},
            {words("head", "slot"), Expression.Prop.HELMET},
            {words("chest", "slot"), Expression.Prop.CHESTPLATE},
            {words("leg", "slot"), Expression.Prop.LEGGINGS},
            {words("feet", "slot"), Expression.Prop.BOOTS},
            {words("selected", "slot"), Expression.Prop.SELECTED_SLOT},
            {words("held", "slot"), Expression.Prop.SELECTED_SLOT},
            {words("hotbar", "slot"), Expression.Prop.HOTBAR_SLOT},
            {words("empty", "slots"), Expression.Prop.EMPTY_SLOTS},
            {words("free", "slots"), Expression.Prop.EMPTY_SLOTS},
            {words("display", "name"), Expression.Prop.DISPLAY_NAME},
            {words("tablist", "name"), Expression.Prop.DISPLAY_NAME},
            {words("world", "name"), Expression.Prop.WORLD_NAME},
            {words("game", "mode"), Expression.Prop.GAMEMODE},
            {words("attack", "cooldown"), Expression.Prop.ATTACK_COOLDOWN},
            {words("fall", "distance"), Expression.Prop.FALL_DISTANCE},
            {words("fire", "ticks"), Expression.Prop.FIRE_TICKS},
            {words("burn", "time"), Expression.Prop.FIRE_TICKS},
            {words("look", "vector"), Expression.Prop.LOOK_VECTOR},
            {words("view", "vector"), Expression.Prop.LOOK_VECTOR},
            {words("direction", "vector"), Expression.Prop.LOOK_VECTOR},
            {words("eye", "location"), Expression.Prop.EYE_LOCATION},
            {words("head", "location"), Expression.Prop.EYE_LOCATION},
            {words("horizontal", "facing"), Expression.Prop.FACING},
            {words("light", "level"), Expression.Prop.LIGHT_LEVEL},
            {words("block", "light"), Expression.Prop.BLOCK_LIGHT},
            {words("sky", "light"), Expression.Prop.SKY_LIGHT},
            {words("entity", "type"), Expression.Prop.ENTITY_TYPE},
            {words("on", "ground"), Expression.Prop.ON_GROUND},
            {words("on", "fire"), Expression.Prop.BURNING},
            {words("is", "alive"), Expression.Prop.ALIVE},
            {words("x-coordinate"), Expression.Prop.X},
            {words("y-coordinate"), Expression.Prop.Y},
            {words("z-coordinate"), Expression.Prop.Z},
            {words("x-coord"), Expression.Prop.X},
            {words("y-coord"), Expression.Prop.Y},
            {words("z-coord"), Expression.Prop.Z},
            {words("displayname"), Expression.Prop.DISPLAY_NAME},
            {words("gamemode"), Expression.Prop.GAMEMODE},
            {words("absorption"), Expression.Prop.ABSORPTION},
            {words("saturation"), Expression.Prop.SATURATION},
            {words("chestplate"), Expression.Prop.CHESTPLATE},
            {words("leggings"), Expression.Prop.LEGGINGS},
            {words("mainhand"), Expression.Prop.HELD},
            {words("off-hand"), Expression.Prop.OFFHAND},
            {words("offhand"), Expression.Prop.OFFHAND},
            {words("helmet"), Expression.Prop.HELMET},
            {words("boots"), Expression.Prop.BOOTS},
            {words("cooldown"), Expression.Prop.ATTACK_COOLDOWN},
            {words("direction"), Expression.Prop.FACING},
            {words("facing"), Expression.Prop.FACING},
            {words("velocity"), Expression.Prop.VELOCITY},
            {words("motion"), Expression.Prop.VELOCITY},
            {words("dimension"), Expression.Prop.WORLD},
            {words("language"), Expression.Prop.LANGUAGE},
            {words("locale"), Expression.Prop.LANGUAGE},
            {words("address"), Expression.Prop.IP},
            {words("sneaking"), Expression.Prop.SNEAKING},
            {words("sprinting"), Expression.Prop.SPRINTING},
            {words("walking"), Expression.Prop.WALKING},
            {words("walk"), Expression.Prop.WALKING},
            {words("moving"), Expression.Prop.MOVING},
            {words("swimming"), Expression.Prop.SWIMMING},
            {words("sleeping"), Expression.Prop.SLEEPING},
            {words("blocking"), Expression.Prop.BLOCKING},
            {words("invisible"), Expression.Prop.INVISIBLE},
            {words("gliding"), Expression.Prop.GLIDING},
            {words("elytra"), Expression.Prop.GLIDING},
            {words("flying"), Expression.Prop.FLYING},
            {words("burning"), Expression.Prop.BURNING},
            {words("glowing"), Expression.Prop.GLOWING},
            {words("alive"), Expression.Prop.ALIVE},
            {words("health"), Expression.Prop.HEALTH},
            {words("hunger"), Expression.Prop.FOOD},
            {words("food"), Expression.Prop.FOOD},
            {words("oxygen"), Expression.Prop.AIR},
            {words("level"), Expression.Prop.LEVEL},
            {words("tool"), Expression.Prop.HELD},
            {words("location"), Expression.Prop.LOCATION},
            {words("world"), Expression.Prop.WORLD},
            {words("biome"), Expression.Prop.BIOME},
            {words("armor"), Expression.Prop.ARMOR},
            {words("armour"), Expression.Prop.ARMOR},
            {words("speed"), Expression.Prop.SPEED},
            {words("chunk"), Expression.Prop.CHUNK},
            {words("light"), Expression.Prop.LIGHT_LEVEL},
            {words("type"), Expression.Prop.ENTITY_TYPE},
            {words("name"), Expression.Prop.NAME},
            {words("uuid"), Expression.Prop.UUID},
            {words("ping"), Expression.Prop.PING},
            {words("body", "yaw"), Expression.Prop.BODY_YAW},
            {words("body_yaw"), Expression.Prop.BODY_YAW},
            {words("body", "rotation"), Expression.Prop.BODY_YAW},
            {words("head", "yaw"), Expression.Prop.HEAD_YAW},
            {words("head_yaw"), Expression.Prop.HEAD_YAW},
            {words("head", "rotation"), Expression.Prop.HEAD_YAW},
            {words("yaw"), Expression.Prop.YAW},
            {words("pitch"), Expression.Prop.PITCH},
            {words("air"), Expression.Prop.AIR},
            {words("experience"), Expression.Prop.XP},
            {words("xp"), Expression.Prop.XP},
            {words("skin"), Expression.Prop.SKIN},
            {words("cape"), Expression.Prop.CAPE},
            {words("cloak"), Expression.Prop.CAPE},
            {words("scale"), Expression.Prop.SCALE},
            {words("vehicle"), Expression.Prop.VEHICLE},
            {words("reach"), Expression.Prop.REACH},
            {words("current", "download", "file", "name"), Expression.Prop.CURRENT_DOWNLOAD_FILE_NAME},
            {words("downloading", "file", "name"), Expression.Prop.CURRENT_DOWNLOAD_FILE_NAME},
            {words("download", "file", "name"), Expression.Prop.CURRENT_DOWNLOAD_FILE_NAME},
            {words("current", "resource", "file", "name"), Expression.Prop.CURRENT_DOWNLOAD_FILE_NAME},
            {words("current", "download", "file"), Expression.Prop.CURRENT_DOWNLOAD_FILE},
            {words("current", "resource", "file"), Expression.Prop.CURRENT_DOWNLOAD_FILE},
            {words("downloading", "file"), Expression.Prop.CURRENT_DOWNLOAD_FILE},
            {words("download", "file"), Expression.Prop.CURRENT_DOWNLOAD_FILE},
            {words("resource", "download", "percent"), Expression.Prop.DOWNLOAD_PERCENT},
            {words("resource", "download", "progress"), Expression.Prop.DOWNLOAD_PERCENT},
            {words("download", "percent"), Expression.Prop.DOWNLOAD_PERCENT},
            {words("download", "progress"), Expression.Prop.DOWNLOAD_PERCENT},
            {words("resource", "downloaded", "files"), Expression.Prop.DOWNLOADED_FILES},
            {words("downloaded", "file", "count"), Expression.Prop.DOWNLOADED_FILES},
            {words("downloaded", "files"), Expression.Prop.DOWNLOADED_FILES},
            {words("downloaded", "resources"), Expression.Prop.DOWNLOADED_FILES},
            {words("remaining", "download", "files"), Expression.Prop.REMAINING_DOWNLOAD_FILES},
            {words("remaining", "resource", "files"), Expression.Prop.REMAINING_DOWNLOAD_FILES},
            {words("left", "download", "files"), Expression.Prop.REMAINING_DOWNLOAD_FILES},
            {words("remaining", "files"), Expression.Prop.REMAINING_DOWNLOAD_FILES},
            {words("total", "download", "files"), Expression.Prop.TOTAL_DOWNLOAD_FILES},
            {words("total", "resource", "files"), Expression.Prop.TOTAL_DOWNLOAD_FILES},
            {words("total", "files"), Expression.Prop.TOTAL_DOWNLOAD_FILES},
            {words("remaining", "download", "bytes"), Expression.Prop.REMAINING_DOWNLOAD_BYTES},
            {words("total", "download", "bytes"), Expression.Prop.TOTAL_DOWNLOAD_BYTES},
            {words("downloaded", "bytes"), Expression.Prop.DOWNLOADED_BYTES},
            {words("remaining", "download", "mb"), Expression.Prop.REMAINING_DOWNLOAD_MB},
            {words("total", "download", "mb"), Expression.Prop.TOTAL_DOWNLOAD_MB},
            {words("downloaded", "mb"), Expression.Prop.DOWNLOADED_MB},
            {words("resource", "reload", "percent"), Expression.Prop.RELOAD_PERCENT},
            {words("resource", "reload", "progress"), Expression.Prop.RELOAD_PERCENT},
            {words("reload", "percent"), Expression.Prop.RELOAD_PERCENT},
            {words("reload", "progress"), Expression.Prop.RELOAD_PERCENT},
            {words("resource", "reload", "source"), Expression.Prop.RELOAD_SOURCE},
            {words("reload", "source"), Expression.Prop.RELOAD_SOURCE},
            {words("downloading", "resources"), Expression.Prop.DOWNLOADING_RESOURCES},
            {words("reloading", "resources"), Expression.Prop.RELOADING_RESOURCES},
            {words("resources", "ready"), Expression.Prop.RESOURCES_READY},
            {words("current", "player", "animation"), Expression.Prop.PLAYER_ANIMATION},
            {words("player", "animation"), Expression.Prop.PLAYER_ANIMATION},
            {words("current", "geo", "animation"), Expression.Prop.GEO_ANIMATION},
            {words("geo", "animation"), Expression.Prop.GEO_ANIMATION},
            {words("current", "animation"), Expression.Prop.PLAYER_ANIMATION},
            {words("animation"), Expression.Prop.PLAYER_ANIMATION},
            {words("gravity"), Expression.Prop.GRAVITY},
            {words("ip"), Expression.Prop.IP},
            {words("op"), Expression.Prop.OP},
            {words("x"), Expression.Prop.X},
            {words("y"), Expression.Prop.Y},
            {words("z"), Expression.Prop.Z},
    };

    private static final Object[][] ITEM_PROPS = {
            {words("custom", "model", "data"), "custom_model_data"},
            {words("max", "durability"), "max_durability"},
            {words("display", "name"), "name"},
            {words("item", "name"), "name"},
            {words("item", "amount"), "amount"},
            {words("durability"), "durability"},
            {words("damage"), "damage"},
            {words("amount"), "amount"},
            {words("count"), "amount"},
            {words("lore"), "lore"},
            {words("name"), "name"},
            {words("type"), "id"},
            {words("id"), "id"},
    };

    private ExprParser() {
    }

    public static Parsed parse(List<Token> t, int i) throws ParseException {
        return parseAdd(t, i, false, true);
    }

    /** Разбор выражения без склейки последующей единицы времени (для шаблонов вида {@code in %piece% seconds}). */
    static Parsed parseNoTimespan(List<Token> t, int i) throws ParseException {
        return parseAdd(t, i, false, false);
    }

    /**
     * Для конструкций вида {@code slot <слот> of <цель>}, {@code nbt <путь> of ...}, {@code meta <ключ> of ...}:
     * если токен одиночный и сразу за ним идёт {@code of}, не даём ему склеиться со свойством {@code <prop> of <target>}
     * (иначе {@code set slot helmet of p to ...} разбирает {@code helmet of p} как выражение шлема игрока).
     */
    static Parsed parseKeyBeforeOf(List<Token> t, int i) throws ParseException {
        if (i < t.size() && !t.get(i).quoted() && !t.get(i).value().startsWith("{")
                && !word(t, i).equals("(") && word(t, i + 1).equals("of")) {
            return new Parsed(ScriptParser.expression(t.get(i)), i + 1);
        }
        return parseAdd(t, i, false, false);
    }

    /** Строгий разбор выражения: неизвестные слова без кавычек вызывают ParseException (для %...% и ?send <expr>). */
    public static Parsed parseStrict(List<Token> t, int i) throws ParseException {
        return parseAdd(t, i, true, true);
    }

    /** Разбирает всю строку целиком как строгое выражение. */
    public static Expression parseWholeStrict(String raw) throws ParseException {
        String s = raw == null ? "" : raw.strip();
        if (s.isEmpty()) {
            throw new ParseException("empty expression", "пустое выражение");
        }
        List<Token> tokens = Tokenizer.tokenize(s);
        if (tokens.isEmpty()) {
            throw new ParseException("empty expression", "пустое выражение");
        }
        Parsed parsed = parseStrict(tokens, 0);
        if (parsed.end() != tokens.size()) {
            throw new ParseException("unknown expression: '" + s + "'",
                    "неизвестное выражение (expression): '" + s + "'");
        }
        return parsed.expression();
    }

    private static boolean isLocalVectorPrefix(String w) {
        return w.equals("^^^vector") || w.equals("^^vector") || w.equals("^vector");
    }

    private static boolean isLocalVectorCarat(String w) {
        return w.equals("^^^") || w.equals("^^") || w.equals("^") || w.equals("local");
    }

    private static Parsed parseAdd(List<Token> t, int i, boolean strict) throws ParseException {
        return parseAdd(t, i, strict, false);
    }

    private static Parsed parseAdd(List<Token> t, int i, boolean strict, boolean allowTimespan) throws ParseException {
        Parsed left = parseMul(t, i, strict, allowTimespan);
        while (left.end() < t.size()) {
            String op = word(t, left.end());
            if (isLocalVectorPrefix(op)) {
                Parsed vec = parseVectorCall(t, left.end() + 1, strict);
                left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression(), false, true), vec.end());
                continue;
            }
            if (isLocalVectorCarat(op) && word(t, left.end() + 1).equals("vector")) {
                Parsed vec = parseVectorCall(t, left.end() + 2, strict);
                left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression(), false, true), vec.end());
                continue;
            }
            if (op.equals("~~vector") || op.equals("~vector")) {
                Parsed vec = parseVectorCall(t, left.end() + 1, strict);
                left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression()), vec.end());
                continue;
            }
            if (op.equals("~~") || op.equals("~")) {
                int next = left.end() + 1;
                if (word(t, next).equals("vector")) {
                    Parsed vec = parseVectorCall(t, next + 1, strict);
                    left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression()), vec.end());
                    continue;
                }
                Parsed right = parseMul(t, next, strict, allowTimespan);
                left = new Parsed(new Expression.LocationOffset(left.expression(), right.expression()), right.end());
                continue;
            }
            if (op.equals("parsed") && word(t, left.end() + 1).equals("as")) {
                left = parseParsedAsTail(left.expression(), t, left.end());
                continue;
            }
            if (!op.equals("+") && !op.equals("-")) {
                break;
            }
            Parsed right = parseMul(t, left.end() + 1, strict, allowTimespan);
            left = new Parsed(new Expression.MathBinary(left.expression(), op, right.expression()), right.end());
        }
        return left;
    }

    /** Разбирает (x, y, z) после слова vector / ~vector / ~~vector. */
    private static Parsed parseVectorCall(List<Token> t, int openIdx, boolean strict) throws ParseException {
        if (!word(t, openIdx).equals("(")) {
            throw new ParseException("нужно: vector(x, y, z) или ~~vector(x, y, z)");
        }
        Parsed x = parseAdd(t, openIdx + 1, strict);
        Parsed y = parseAdd(t, x.end(), strict);
        Parsed z = parseAdd(t, y.end(), strict);
        if (!word(t, z.end()).equals(")")) {
            throw new ParseException("ожидается ')' после vector(x, y, z)");
        }
        return new Parsed(new Expression.Vec3Expr(x.expression(), y.expression(), z.expression()), z.end() + 1);
    }

    /**
     * Разбирает location(x, y, z [, [world] "мир"] [, yaw, pitch]).
     */
    private static Parsed parseLocationCall(List<Token> t, int openIdx, boolean strict) throws ParseException {
        Parsed x = parseAdd(t, openIdx + 1, strict);
        Parsed y = parseAdd(t, x.end(), strict);
        Parsed z = parseAdd(t, y.end(), strict);
        int cur = z.end();
        if (word(t, cur).equals(")")) {
            return new Parsed(new Expression.LocationAt(x.expression(), y.expression(), z.expression()), cur + 1);
        }
        Expression worldExpr = null;
        Expression yawExpr = null;
        Expression pitchExpr = null;
        if (word(t, cur).equals("in")) {
            cur++;
        }
        if (word(t, cur).equals("world")) {
            Parsed w = parseAdd(t, cur + 1, false);
            worldExpr = w.expression();
            cur = w.end();
            if (!word(t, cur).equals(")")) {
                Parsed yw = parseAdd(t, cur, strict);
                Parsed pt = parseAdd(t, yw.end(), strict);
                yawExpr = yw.expression();
                pitchExpr = pt.expression();
                cur = pt.end();
            }
        } else {
            Parsed arg4 = parseAdd(t, cur, false);
            cur = arg4.end();
            if (word(t, cur).equals(")")) {
                worldExpr = arg4.expression();
            } else {
                Parsed arg5 = parseAdd(t, cur, strict);
                cur = arg5.end();
                if (word(t, cur).equals(")")) {
                    yawExpr = arg4.expression();
                    pitchExpr = arg5.expression();
                } else {
                    Parsed arg6 = parseAdd(t, cur, strict);
                    worldExpr = arg4.expression();
                    yawExpr = arg5.expression();
                    pitchExpr = arg6.expression();
                    cur = arg6.end();
                }
            }
        }
        if (!word(t, cur).equals(")")) {
            throw new ParseException("ожидается ')' в location(x, y, z, [world \"мир\"], [yaw, pitch])");
        }
        return new Parsed(new Expression.LocationAt(
                x.expression(), y.expression(), z.expression(), worldExpr, yawExpr, pitchExpr), cur + 1);
    }

    private static Parsed parseMul(List<Token> t, int i, boolean strict) throws ParseException {
        return parseMul(t, i, strict, false);
    }

    private static Parsed parseMul(List<Token> t, int i, boolean strict, boolean allowTimespan) throws ParseException {
        Parsed left = parsePow(t, i, strict, allowTimespan);
        while (left.end() < t.size()) {
            String op = word(t, left.end());
            if (!op.equals("*") && !op.equals("/") && !op.equals("%")) {
                break;
            }
            Parsed right = parsePow(t, left.end() + 1, strict, allowTimespan);
            left = new Parsed(new Expression.MathBinary(left.expression(), op, right.expression()), right.end());
        }
        return left;
    }

    private static Parsed parsePow(List<Token> t, int i, boolean strict, boolean allowTimespan) throws ParseException {
        Parsed left = parseAtom(t, i, strict, allowTimespan);
        if (left.end() < t.size() && word(t, left.end()).equals("^") && !word(t, left.end() + 1).equals("vector")) {
            Parsed right = parsePow(t, left.end() + 1, strict, allowTimespan);
            return new Parsed(new Expression.MathBinary(left.expression(), "^", right.expression()), right.end());
        }
        return left;
    }

    static Parsed parseAtom(List<Token> t, int i) throws ParseException {
        return parseAtom(t, i, false, false);
    }

    static Parsed parseAtom(List<Token> t, int i, boolean strict) throws ParseException {
        return parseAtom(t, i, strict, false);
    }

    static Parsed parseAtom(List<Token> t, int i, boolean strict, boolean allowTimespan) throws ParseException {
        Parsed left = parsePrimaryAtom(t, i, strict, allowTimespan);
        while (left.end() < t.size()) {
            String op = word(t, left.end());
            if (allowTimespan) {
                double unitMs = com.scriptcraft.script.runtime.ScriptTimespan.literalUnitMillis(op);
                if (unitMs > 0 && !(left.expression() instanceof Expression.Text)) {
                    Expression ts = new Expression.TimespanExpr(left.expression(), unitMs);
                    int cur = left.end() + 1;
                    while (cur + 1 < t.size() && !t.get(cur).quoted()
                            && com.scriptcraft.script.runtime.ScriptTimespan.literalUnitMillis(word(t, cur + 1)) > 0) {
                        Expression amt = ScriptParser.expression(t.get(cur));
                        if (amt instanceof Expression.Text) {
                            break;
                        }
                        double nextMs = com.scriptcraft.script.runtime.ScriptTimespan.literalUnitMillis(word(t, cur + 1));
                        ts = new Expression.MathBinary(ts, "+", new Expression.TimespanExpr(amt, nextMs));
                        cur += 2;
                    }
                    if (word(t, cur).equals("from") && word(t, cur + 1).equals("now")) {
                        ts = new Expression.TimespanFromNow(ts, false);
                        cur += 2;
                    } else if (word(t, cur).equals("ago")) {
                        ts = new Expression.TimespanFromNow(ts, true);
                        cur += 1;
                    }
                    left = new Parsed(ts, cur);
                    continue;
                }
                if (left.expression() instanceof Expression.TimespanExpr) {
                    if (op.equals("from") && word(t, left.end() + 1).equals("now")) {
                        left = new Parsed(new Expression.TimespanFromNow(left.expression(), false), left.end() + 2);
                        continue;
                    }
                    if (op.equals("ago")) {
                        left = new Parsed(new Expression.TimespanFromNow(left.expression(), true), left.end() + 1);
                        continue;
                    }
                }
            }
            if (isLocalVectorPrefix(op)) {
                Parsed vec = parseVectorCall(t, left.end() + 1, strict);
                left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression(), false, true), vec.end());
                continue;
            }
            if (isLocalVectorCarat(op) && word(t, left.end() + 1).equals("vector")) {
                Parsed vec = parseVectorCall(t, left.end() + 2, strict);
                left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression(), false, true), vec.end());
                continue;
            }
            if (op.equals("~~vector") || op.equals("~vector")) {
                Parsed vec = parseVectorCall(t, left.end() + 1, strict);
                left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression()), vec.end());
                continue;
            }
            if (op.equals("~~") || op.equals("~")) {
                int next = left.end() + 1;
                if (word(t, next).equals("vector")) {
                    Parsed vec = parseVectorCall(t, next + 1, strict);
                    left = new Parsed(new Expression.LocationOffset(left.expression(), vec.expression()), vec.end());
                    continue;
                }
                Parsed right = parsePrimaryAtom(t, next, strict);
                left = new Parsed(new Expression.LocationOffset(left.expression(), right.expression()), right.end());
                continue;
            }
            if (op.equals("parsed") && word(t, left.end() + 1).equals("as")) {
                left = parseParsedAsTail(left.expression(), t, left.end());
                continue;
            }
            break;
        }
        return left;
    }

    static Parsed parseParsedAsTail(Expression inner, List<Token> t, int at) throws ParseException {
        int typeIdx = at + 2;
        if (typeIdx >= t.size()) {
            throw new ParseException("need a type after 'parsed as' (player, offline player, integer, number, boolean, text, item, block, world, timespan)",
                    "укажите тип после 'parsed as' (player, offline player, integer, number, boolean, text, item, block, world, timespan)");
        }
        String w1 = word(t, typeIdx);
        String w2 = word(t, typeIdx + 1);
        if ((w1.equals("a") || w1.equals("an")) && !w2.isEmpty()) {
            typeIdx++;
            w1 = w2;
            w2 = word(t, typeIdx + 1);
        }
        if (w1.equals("online") && w2.equals("player")) {
            return new Parsed(new Expression.ParsedAs(inner, "player"), typeIdx + 2);
        }
        if (w1.equals("offline") && w2.equals("player")) {
            return new Parsed(new Expression.ParsedAs(inner, "offline_player"), typeIdx + 2);
        }
        if (w1.equals("time") && w2.equals("span")) {
            return new Parsed(new Expression.ParsedAs(inner, "timespan"), typeIdx + 2);
        }
        return switch (w1) {
            case "player" -> new Parsed(new Expression.ParsedAs(inner, "player"), typeIdx + 1);
            case "offlineplayer", "offline_player" -> new Parsed(new Expression.ParsedAs(inner, "offline_player"), typeIdx + 1);
            case "integer", "int" -> new Parsed(new Expression.ParsedAs(inner, "integer"), typeIdx + 1);
            case "number", "double", "float", "num" -> new Parsed(new Expression.ParsedAs(inner, "number"), typeIdx + 1);
            case "boolean", "bool" -> new Parsed(new Expression.ParsedAs(inner, "boolean"), typeIdx + 1);
            case "text", "string" -> new Parsed(new Expression.ParsedAs(inner, "text"), typeIdx + 1);
            case "item" -> new Parsed(new Expression.ParsedAs(inner, "item"), typeIdx + 1);
            case "block" -> new Parsed(new Expression.ParsedAs(inner, "block"), typeIdx + 1);
            case "world", "dimension" -> new Parsed(new Expression.ParsedAs(inner, "world"), typeIdx + 1);
            case "timespan", "timespans", "duration" -> new Parsed(new Expression.ParsedAs(inner, "timespan"), typeIdx + 1);
            default -> throw new ParseException(
                    "unknown type '" + t.get(typeIdx).value() + "' after 'parsed as' (player, offline player, integer, number, boolean, text, item, block, world, timespan)",
                    "неизвестный тип '" + t.get(typeIdx).value() + "' после 'parsed as' (доступные: player, offline player, integer, number, boolean, text, item, block, world, timespan)");
        };
    }

    private static Parsed parsePrimaryAtom(List<Token> t, int i, boolean strict) throws ParseException {
        return parsePrimaryAtom(t, i, strict, false);
    }

    private static Parsed parsePrimaryAtom(List<Token> t, int i, boolean strict, boolean allowTimespan) throws ParseException {
        if (i >= t.size()) {
            throw new ParseException("ожидается значение");
        }
        if (t.get(i).quoted()) {
            return new Parsed(ScriptParser.expression(t.get(i)), i + 1);
        }
        String w = word(t, i);
        // Custom per-entity attributes:
        //   attribute "id" of <entity> | attribute id of <entity>
        //   attribute_max "id" of <entity> | max [of] attribute "id" of <entity> | attribute "id" max of <entity>
        //   attribute_min "id" of <entity> | min [of] attribute "id" of <entity>
        if (w.equals("attribute") || w.equals("attribute_max") || w.equals("attribute-max")
                || w.equals("attribute_min") || w.equals("attribute-min")
                || ((w.equals("max") || w.equals("maximum") || w.equals("min") || w.equals("minimum"))
                    && (word(t, i + 1).equals("attribute") || (word(t, i + 1).equals("of") && word(t, i + 2).equals("attribute"))))) {
            boolean isMax = w.equals("attribute_max") || w.equals("attribute-max") || w.equals("max") || w.equals("maximum");
            boolean isMin = w.equals("attribute_min") || w.equals("attribute-min") || w.equals("min") || w.equals("minimum");
            int attrPos = i;
            if (w.equals("max") || w.equals("maximum") || w.equals("min") || w.equals("minimum")) {
                attrPos = word(t, i + 1).equals("of") ? i + 2 : i + 1;
            }
            if (attrPos + 1 >= t.size()) {
                throw new ParseException(
                        "expected attribute \"id\" of <entity> (e.g. attribute \"armor\" of player)",
                        "нужно: attribute \"id\" of <сущность> (например: attribute \"armor\" of player)");
            }
            String attrId = t.get(attrPos + 1).value().strip().toLowerCase(java.util.Locale.ROOT);
            int cur = attrPos + 2;
            if (!isMax && !isMin && (word(t, cur).equals("max") || word(t, cur).equals("maximum"))) {
                isMax = true;
                cur++;
            } else if (!isMax && !isMin && (word(t, cur).equals("min") || word(t, cur).equals("minimum"))) {
                isMin = true;
                cur++;
            }
            if (!word(t, cur).equals("of")) {
                throw new ParseException(
                        "expected 'of <entity>' after attribute \"" + attrId + "\" (e.g. attribute \"" + attrId + "\" of player)",
                        "ожидается 'of <сущность>' после attribute \"" + attrId + "\" (например: attribute \"" + attrId + "\" of player)");
            }
            var target = TargetParser.parseEntity(t, cur + 1);
            if (target == null) {
                throw new ParseException(
                        "expected an entity target for attribute \"" + attrId + "\" (e.g. player, loop-player, target)",
                        "ожидается сущность для атрибута \"" + attrId + "\" (например: player, loop-player, target)");
            }
            Expression attrExpr = isMin
                    ? new com.scriptcraft.script.runtime.ScriptAttributes.ReadMin(attrId, target.target())
                    : new com.scriptcraft.script.runtime.ScriptAttributes.Read(attrId, target.target(), isMax);
            return new Parsed(attrExpr, target.end());
        }
        if (allowTimespan && (w.equals("a") || w.equals("an")) && i + 1 < t.size()) {
            double unitMs = com.scriptcraft.script.runtime.ScriptTimespan.literalUnitMillis(word(t, i + 1));
            if (unitMs > 0) {
                return new Parsed(new Expression.TimespanExpr(new Expression.Literal(1.0), unitMs), i + 2);
            }
        }
        if (w.equals("the") && i + 1 < t.size() && !STOP.contains(word(t, i + 1))) {
            try {
                return parsePrimaryAtom(t, i + 1, true, allowTimespan);
            } catch (ParseException ignored) {
                // "the" как обычное слово-текст
            }
        }
        if (w.equals("-")) {
            Parsed neg = parseAtom(t, i + 1, strict, allowTimespan);
            return new Parsed(new Expression.MathUnary("neg", neg.expression()), neg.end());
        }
        if (w.equals("(")) {
            Parsed inner = parseAdd(t, i + 1, strict, allowTimespan);
            if (!word(t, inner.end()).equals(")")) {
                throw new ParseException("ожидается закрывающая скобка ')'");
            }
            return new Parsed(inner.expression(), inner.end() + 1);
        }
        if (w.equals("round") && i + 1 < t.size()) {
            String dir = word(t, i + 1);
            if (dir.equals("up") || dir.equals("down")) {
                Parsed arg = parseAtom(t, i + 2, strict);
                return new Parsed(new Expression.MathUnary(dir.equals("up") ? "ceil" : "floor", arg.expression()), arg.end());
            }
        }
        if (w.equals("round") || w.equals("floor") || w.equals("ceil") || w.equals("abs")
                || w.equals("sqrt") || w.equals("sin") || w.equals("cos") || w.equals("tan")) {
            Parsed arg = parseAtom(t, i + 1, strict);
            return new Parsed(new Expression.MathUnary(w, arg.expression()), arg.end());
        }
        if ((w.equals("min") || w.equals("max") || w.equals("pow"))
                && !(w.equals("max") && (word(t, i + 1).equals("health") || word(t, i + 1).equals("air")
                || word(t, i + 1).equals("players") || word(t, i + 1).equals("durability")))) {
            if (word(t, i + 1).equals("(")) {
                Parsed a = parseAdd(t, i + 2, strict);
                int next = word(t, a.end()).equals("and") ? a.end() + 1 : a.end();
                Parsed b = parseAdd(t, next, strict);
                if (!word(t, b.end()).equals(")")) {
                    throw new ParseException("expected closing ')' after " + w + "(...)",
                            "ожидается закрывающая скобка ')' после " + w + "(...)");
                }
                return new Parsed(new Expression.MathBinary(a.expression(), w, b.expression()), b.end() + 1);
            }
            Parsed a = parseAtom(t, i + 1, strict);
            int next = word(t, a.end()).equals("and") ? a.end() + 1 : a.end();
            Parsed b = parseAtom(t, next, strict);
            return new Parsed(new Expression.MathBinary(a.expression(), w, b.expression()), b.end());
        }
        if (w.equals("clamp")) {
            if (word(t, i + 1).equals("(")) {
                Parsed v = parseAdd(t, i + 2, strict);
                Parsed lo = parseAdd(t, v.end(), strict);
                Parsed hi = parseAdd(t, lo.end(), strict);
                if (!word(t, hi.end()).equals(")")) {
                    throw new ParseException("expected closing ')' after clamp(...)",
                            "ожидается закрывающая скобка ')' после clamp(...)");
                }
                return new Parsed(new Expression.MathClamp(v.expression(), lo.expression(), hi.expression()), hi.end() + 1);
            }
            Parsed v = parseAtom(t, i + 1, strict);
            Parsed lo = parseAtom(t, v.end(), strict);
            Parsed hi = parseAtom(t, lo.end(), strict);
            return new Parsed(new Expression.MathClamp(v.expression(), lo.expression(), hi.expression()), hi.end());
        }
        if (w.equals("lowercase") || w.equals("uppercase") || w.equals("trim")) {
            int next = word(t, i + 1).equals("of") ? i + 2 : i + 1;
            Parsed arg = parseAtom(t, next, strict);
            return new Parsed(new Expression.StringOp(w, arg.expression(), null, null), arg.end());
        }
        if (w.equals("substring")) {
            int next = word(t, i + 1).equals("of") ? i + 2 : i + 1;
            Parsed src = parseAtom(t, next, strict);
            int p = src.end();
            if (!word(t, p).equals("from")) {
                throw new ParseException("expected 'from' in substring", "ожидается 'from' в substring");
            }
            Parsed from = parseAtom(t, p + 1, strict);
            int q = from.end();
            Expression toExpr = null;
            if (word(t, q).equals("to")) {
                Parsed to = parseAtom(t, q + 1, strict);
                toExpr = to.expression();
                q = to.end();
            }
            return new Parsed(new Expression.StringOp("substring", src.expression(), from.expression(), toExpr), q);
        }
        if (w.equals("replace")) {
            Parsed find = parseAtom(t, i + 1, strict);
            int p = find.end();
            if (!word(t, p).equals("with")) {
                throw new ParseException("expected 'with' in replace", "ожидается 'with' в replace");
            }
            Parsed repl = parseAtom(t, p + 1, strict);
            int q = repl.end();
            if (!word(t, q).equals("in")) {
                throw new ParseException("expected 'in' in replace", "ожидается 'in' в replace");
            }
            Parsed src = parseAtom(t, q + 1, strict);
            return new Parsed(new Expression.StringOp("replace", src.expression(), find.expression(), repl.expression()), src.end());
        }
        if (w.equals("random")) {
            return parseRandom(t, i, strict);
        }
        if (w.equals("number") && word(t, i + 1).equals("of")
                && (word(t, i + 2).equals("all") || word(t, i + 2).equals("online"))
                && word(t, i + 3).equals("players")) {
            return new Parsed(new Expression.Property(Expression.Prop.ONLINE, (Target) null), i + 4);
        }
        Parsed element = tryElement(t, i, strict);
        if (element != null) {
            return element;
        }
        Parsed itemProp = tryItemProperty(t, i);
        if (itemProp != null) {
            return itemProp;
        }
        Parsed prop = tryProperty(t, i);
        if (prop != null) {
            return prop;
        }
        Parsed own = tryPossessive(t, i);
        if (own != null) {
            return own;
        }
        Parsed arg = tryArgument(t, i);
        if (arg != null) {
            return arg;
        }
        if (w.isEmpty() || STOP.contains(w)) {
            throw new ParseException("ожидается значение, а не '" + (i < t.size() ? t.get(i).value() : "") + "'");
        }
        Token tok = t.get(i);
        Expression expr = ScriptParser.expression(tok);
        if (strict && expr instanceof Expression.Text && !tok.quoted()) {
            throw new ParseException("unknown expression: '" + sliceText(t, i) + "'",
                    "неизвестное выражение (expression): '" + sliceText(t, i) + "'");
        }
        return new Parsed(expr, i + 1);
    }

    private static String sliceText(List<Token> t, int from) {
        StringBuilder sb = new StringBuilder();
        int lim = Math.min(t.size(), from + 5);
        for (int k = from; k < lim; k++) {
            if (k > from) sb.append(' ');
            sb.append(t.get(k).quoted() ? "\"" + t.get(k).value() + "\"" : t.get(k).value());
        }
        return sb.toString();
    }

    private static Parsed parseRandom(List<Token> t, int i, boolean strict) throws ParseException {
        String kind = word(t, i + 1);
        if (kind.equals("element")) {
            int at = i + 2;
            if (word(t, at).equals("out")) at++;
            if (word(t, at).equals("of") || word(t, at).equals("from")) at++;
            if (at >= t.size() || !t.get(at).value().startsWith("{") || !t.get(at).value().endsWith("::*}")) {
                throw new ParseException("нужно: random element out of {список::*}");
            }
            String raw = t.get(at).value();
            return new Parsed(new Expression.RandomElement(raw.substring(1, raw.length() - 1)), at + 1);
        }
        boolean integer = kind.equals("integer") || kind.equals("int");
        boolean number = kind.equals("number");
        if (!integer && !number) {
            throw new ParseException("нужно: random integer between 1 and 10  или  random number between 0 and 1  или  random element out of {list::*}");
        }
        if (!word(t, i + 2).equals("between")) {
            throw new ParseException("нужно: random " + kind + " between <число> and <число>");
        }
        Parsed a = parseAtom(t, i + 3, strict);
        if (!word(t, a.end()).equals("and")) {
            throw new ParseException("нужно: random " + kind + " between <число> and <число>");
        }
        Parsed b = parseAtom(t, a.end() + 1, strict);
        Expression value = integer
                ? new Expression.RandomInt(a.expression(), b.expression())
                : new Expression.RandomNum(a.expression(), b.expression());
        return new Parsed(value, b.end());
    }

    private static Parsed tryElement(List<Token> t, int i, boolean strict) throws ParseException {
        String w = word(t, i);
        FuncType local = ScriptParser.localType(w);
        if (local != null) {
            String next = word(t, i + 1);
            if (!next.equals("of") && !next.equals("at") && !next.equals("between")) {
                String key = w;
                if (key.length() > 2 && key.startsWith("%") && key.endsWith("%")) {
                    key = key.substring(1, key.length() - 1);
                }
                return new Parsed(new Expression.Local(key), i + 1);
            }
        }
        Parsed luck = tryLuckPerms(t, i);
        if (luck != null) {
            return luck;
        }
        Parsed items = tryItemNbt(t, i);
        if (items != null) {
            return items;
        }
        // Серверные и глобальные метрики: tps, mspt, max players, online players, motd, now, unix time, time, weather, difficulty, seed...
        if (w.equals("tps") || (w.equals("server") && word(t, i + 1).equals("tps"))) {
            return new Parsed(new Expression.ServerStat("tps", null), w.equals("server") ? i + 2 : i + 1);
        }
        if (w.equals("mspt") || (w.equals("server") && word(t, i + 1).equals("mspt"))) {
            return new Parsed(new Expression.ServerStat("mspt", null), w.equals("server") ? i + 2 : i + 1);
        }
        if (w.equals("max") && word(t, i + 1).equals("players")) {
            return new Parsed(new Expression.ServerStat("max_players", null), i + 2);
        }
        if ((w.equals("online") || w.equals("all")) && word(t, i + 1).equals("players")) {
            return new Parsed(new Expression.ServerStat("online_players", null), i + 2);
        }
        if (w.equals("online") && word(t, i + 1).equals("count")) {
            return new Parsed(new Expression.Property(Expression.Prop.ONLINE, (Target) null), i + 2);
        }
        if (w.equals("motd") || (w.equals("server") && word(t, i + 1).equals("motd"))) {
            return new Parsed(new Expression.ServerStat("motd", null), w.equals("server") ? i + 2 : i + 1);
        }
        if (w.equals("server") && (word(t, i + 1).equals("resource") || word(t, i + 1).equals("resources"))) {
            String sub = word(t, i + 2);
            if (sub.equals("count") || sub.equals("files")) {
                return new Parsed(new Expression.ServerStat("server_resource_count", null), i + 3);
            }
            if (sub.equals("size") || sub.equals("mb")) {
                return new Parsed(new Expression.ServerStat("server_resource_size", null), i + 3);
            }
        }
        // Автономные выражения прогресса скачивания/перезагрузки ресурсов без "of player" (подразумевают player события)
        Parsed resStat = tryStandaloneResourceProp(t, i);
        if (resStat != null) {
            return resStat;
        }
        if (w.equals("now") && word(t, i + 1).equals("formatted") && word(t, i + 2).equals("as") && i + 3 < t.size()) {
            Parsed pat = parseAtom(t, i + 3, strict);
            return new Parsed(new Expression.ServerStat("real_fmt", pat.expression()), pat.end());
        }
        if (w.equals("now") || w.equals("timestamp")) {
            return new Parsed(new Expression.ServerStat("now", null), i + 1);
        }
        if ((w.equals("formatted") || w.equals("real") || w.equals("server"))
                && (word(t, i + 1).equals("date") || word(t, i + 1).equals("time") || word(t, i + 1).equals("datetime"))) {
            String sub = word(t, i + 1);
            int next = i + 2;
            Expression pat = null;
            if (next < t.size() && t.get(next).quoted()) {
                pat = ScriptParser.expression(t.get(next));
                next++;
            } else if (word(t, next).equals("as") && next + 1 < t.size()) {
                Parsed p = parseAtom(t, next + 1, strict);
                pat = p.expression();
                next = p.end();
            }
            return new Parsed(new Expression.ServerStat("real_" + sub, pat), next);
        }
        if (w.equals("real") && (word(t, i + 1).equals("year") || word(t, i + 1).equals("month") || word(t, i + 1).equals("day")
                || word(t, i + 1).equals("hour") || word(t, i + 1).equals("minute") || word(t, i + 1).equals("second"))) {
            return new Parsed(new Expression.ServerStat("real_" + word(t, i + 1), null), i + 2);
        }
        if (w.equals("remaining") && word(t, i + 1).equals("time")) {
            return new Parsed(new Expression.EventValue("remaining_time"), i + 2);
        }
        if (w.equals("unix") && word(t, i + 1).equals("time")) {
            return new Parsed(new Expression.ServerStat("now", null), i + 2);
        }
        if (w.equals("system") && (word(t, i + 1).equals("millis") || word(t, i + 1).equals("time"))) {
            return new Parsed(new Expression.ServerStat("millis", null), i + 2);
        }
        if ((w.equals("formatted") && word(t, i + 1).equals("time")) || (w.equals("time") && word(t, i + 1).equals("hhmm"))) {
            int at = i + 2;
            Expression wExpr = null;
            if (word(t, at).equals("of") || word(t, at).equals("in")) {
                at++;
                if (word(t, at).equals("world") && at + 1 < t.size() && !STOP.contains(word(t, at + 1))) {
                    at++;
                }
                Parsed wp = parseAtom(t, at, false);
                wExpr = wp.expression();
                at = wp.end();
            }
            return new Parsed(new Expression.ServerStat("time_hhmm", wExpr), at);
        }
        if (w.equals("world") && (word(t, i + 1).equals("time") || word(t, i + 1).equals("day")
                || word(t, i + 1).equals("weather") || word(t, i + 1).equals("difficulty") || word(t, i + 1).equals("seed"))) {
            return new Parsed(new Expression.ServerStat(word(t, i + 1), null), i + 2);
        }
        if (w.equals("time") || w.equals("day") || w.equals("weather") || w.equals("difficulty") || w.equals("seed")) {
            int at = i + 1;
            Expression wExpr = null;
            if (word(t, at).equals("of") || word(t, at).equals("in")) {
                at++;
                if (word(t, at).equals("world")) {
                    if (at + 1 < t.size() && !STOP.contains(word(t, at + 1)) && !word(t, at + 1).equals("to")) {
                        Parsed wp = parseAtom(t, at + 1, false);
                        wExpr = wp.expression();
                        at = wp.end();
                    } else {
                        at++;
                    }
                } else {
                    Parsed wp = parseAtom(t, at, strict);
                    wExpr = wp.expression();
                    at = wp.end();
                }
            }
            return new Parsed(new Expression.ServerStat(w, wExpr), at);
        }
        // distance between <A> and <B> / difference between <A> and <B>
        if (w.equals("distance") && word(t, i + 1).equals("between")) {
            Parsed a = parseAtom(t, i + 2, strict);
            if (!word(t, a.end()).equals("and")) {
                throw new ParseException("нужно: distance between <точка/игрок> and <точка/игрок>");
            }
            Parsed b = parseAtom(t, a.end() + 1, strict);
            return new Parsed(new Expression.DistanceBetween(a.expression(), b.expression()), b.end());
        }
        if (w.equals("difference") && word(t, i + 1).equals("between")) {
            Parsed a = parseAtom(t, i + 2, strict, true);
            if (!word(t, a.end()).equals("and")) {
                throw new ParseException("нужно: difference between <время/число> and <время/число>");
            }
            Parsed b = parseAtom(t, a.end() + 1, strict, true);
            return new Parsed(new Expression.DifferenceBetween(a.expression(), b.expression()), b.end());
        }
        // block data <key> at|of (targeted block | loop-block | event-block | clicked block | block at <loc> | <loc>)
        if (w.equals("block") && word(t, i + 1).equals("data") && i + 4 < t.size()) {
            Parsed keyP = parsePrimaryAtom(t, i + 2, false);
            if (word(t, keyP.end()).equals("at") || word(t, keyP.end()).equals("of")) {
                int at = keyP.end() + 1;
                Parsed blk = tryParseBlockLocSubject(t, at, strict);
                if (blk != null) {
                    return new Parsed(new Expression.BlockDataAt(blk.expression(), keyP.expression()), blk.end());
                }
                Parsed loc = parseAtom(t, at, strict);
                return new Parsed(new Expression.BlockDataAt(loc.expression(), keyP.expression()), loc.end());
            }
        }
        // slot <N> of (targeted block | loop-block | event-block | clicked block | block at <loc>)
        if (w.equals("slot") && i + 3 < t.size()) {
            Parsed slotP = parseKeyBeforeOf(t, i + 1);
            if (word(t, slotP.end()).equals("of")) {
                int at = slotP.end() + 1;
                Parsed blk = tryParseBlockLocSubject(t, at, strict);
                if (blk != null) {
                    return new Parsed(new Expression.BlockSlotAt(blk.expression(), slotP.expression()), blk.end());
                }
            }
        }
        // raycast hit location | entity | block | bone | distance
        if (w.equals("raycast")) {
            int nx = i + 1;
            if (word(t, nx).equals("hit")) nx++;
            String sub = word(t, nx);
            if (sub.equals("location") || sub.equals("pos") || sub.equals("point")) {
                return new Parsed(new Expression.RaycastHitLocation(), nx + 1);
            }
            if (sub.equals("entity")) {
                return new Parsed(new Expression.EventValue("ray_entity"), nx + 1);
            }
            if (sub.equals("block")) {
                return new Parsed(new Expression.EventValue("ray_block"), nx + 1);
            }
            if (sub.equals("bone") || sub.equals("zone") || sub.equals("part")) {
                return new Parsed(new Expression.EventValue("ray_bone"), nx + 1);
            }
            if (sub.equals("face") || sub.equals("normal")) {
                return new Parsed(new Expression.EventValue("ray_face"), nx + 1);
            }
            if (sub.equals("distance")) {
                return new Parsed(new Expression.EventValue("ray_distance"), nx + 1);
            }
        }
        // value of world screen <id> element <el>
        if (w.equals("value") && word(t, i + 1).equals("of") && word(t, i + 2).equals("world") && word(t, i + 3).equals("screen")) {
            Parsed scrP = parseAtom(t, i + 4, strict);
            int cur = scrP.end();
            if (word(t, cur).equals("element")) cur++;
            Parsed elP = parseAtom(t, cur, strict);
            return new Parsed(new Expression.WorldScreenValue(scrP.expression(), elP.expression()), elP.end());
        }
        // Вейпоинты (v1.4.1):
        // - distance to waypoint "<id>" [of|for <player>]
        // - nearest waypoint [of|for <player>] [in radius <R> [of <center>] | within <R> [blocks] [of <center>]]
        // - waypoints [of|for <player>] [in radius <R> of <center> | within <R> [blocks] of <center>]
        // - loop-waypoint / loop-distance / loop-text
        if (w.equals("loop-waypoint") || w.equals("loop_waypoint")
                || w.equals("loop-distance") || w.equals("loop_distance")
                || w.equals("loop-text") || w.equals("loop_text")) {
            return new Parsed(new Expression.EventValue(w.replace('_', '-')), i + 1);
        }
        // Живой запрос привязок клавиш/мыши (ванильных, модовых и define keybind):
        //   all keybinds [of|for <player>]
        //   keybind "<id>" [of|for <player>] | keybind of "<id>" [of|for <player>]
        //   short keybind "<id>" [of|for <player>] | keybind_short "<id>" [of|for <player>] | keybind short "<id>" [of|for <player>]
        //   keybind code "<id>" [of|for <player>] | keybind_code "<id>" [of|for <player>]
        if ((w.equals("all") && (word(t, i + 1).equals("keybinds") || word(t, i + 1).equals("keybind")))
                || w.equals("keybinds")) {
            int cur = w.equals("all") ? i + 2 : i + 1;
            Target owner = playerTarget();
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    owner = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.KeybindQuery("all", null, owner), cur);
        }
        if (w.equals("keybind") || w.equals("keybind_short") || w.equals("keybind-short")
                || w.equals("keybind_code") || w.equals("keybind-code")
                || (w.equals("short") && word(t, i + 1).equals("keybind"))) {
            String kMode = "display";
            int cur = i + 1;
            if (w.equals("keybind_short") || w.equals("keybind-short")) {
                kMode = "short";
            } else if (w.equals("keybind_code") || w.equals("keybind-code")) {
                kMode = "code";
            } else if (w.equals("short")) {
                kMode = "short";
                cur = i + 2;
            } else {
                String sub = word(t, cur);
                if (sub.equals("short")) {
                    kMode = "short";
                    cur++;
                } else if (sub.equals("code")) {
                    kMode = "code";
                    cur++;
                }
            }
            if (word(t, cur).equals("of")) {
                cur++;
            }
            if (cur >= t.size()) {
                throw new ParseException(
                        "expected keybind \"<id>\" [of <player>] (e.g. keybind \"key.inventory\" of player)",
                        "нужно: keybind \"<id>\" [of <игрок>] (например: keybind \"key.inventory\" of player)");
            }
            Parsed idP = parseAtom(t, cur, false);
            cur = idP.end();
            Target owner = playerTarget();
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    owner = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.KeybindQuery(kMode, idP.expression(), owner), cur);
        }
        // Регионы (v1.4.3): event-region, all regions, players in region "<id>", region/regions of <player> | at <loc>
        if (w.equals("event-region") || w.equals("event_region")) {
            return new Parsed(new Expression.EventValue("region"), i + 1);
        }
        // Spotlights, Decals, AI / Patrol и активное ванильное меню
        if (w.equals("spotlights") || (w.equals("all") && word(t, i + 1).equals("spotlights"))) {
            return new Parsed(new com.scriptcraft.script.runtime.V154Actions.SpotlightsExpr(false), w.equals("all") ? i + 2 : i + 1);
        }
        if (w.equals("spotlight") && word(t, i + 1).equals("count")) {
            return new Parsed(new com.scriptcraft.script.runtime.V154Actions.SpotlightsExpr(true), i + 2);
        }
        if (w.equals("decals") || (w.equals("all") && word(t, i + 1).equals("decals"))) {
            return new Parsed(new com.scriptcraft.script.runtime.V154Actions.DecalsExpr(false), w.equals("all") ? i + 2 : i + 1);
        }
        if (w.equals("decal") && word(t, i + 1).equals("count")) {
            return new Parsed(new com.scriptcraft.script.runtime.V154Actions.DecalsExpr(true), i + 2);
        }
        if (w.equals("ai") && (word(t, i + 1).equals("state") || word(t, i + 1).equals("patrol")
                || word(t, i + 1).equals("target") || word(t, i + 1).equals("waypoint"))
                && word(t, i + 2).equals("of") && i + 3 < t.size()) {
            TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, i + 3);
            if (ep != null) {
                return new Parsed(new com.scriptcraft.script.runtime.V154Actions.AiQueryExpr(word(t, i + 1), ep.target()), ep.end());
            }
        }
        if (w.equals("vanilla") && word(t, i + 1).equals("menu")) {
            int cur = i + 2;
            Target owner = playerTarget();
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) { owner = tp.target(); cur = tp.end(); }
            }
            return new Parsed(new com.scriptcraft.script.runtime.V154Actions.ActiveVanillaMenuExpr(owner), cur);
        }
        if (w.equals("looked") && i + 1 < t.size()) {
            String sub = word(t, i + 1);
            String prop = switch (sub) {
                case "block" -> "block";
                case "parent_block", "parent" -> "parent_block";
                case "entity" -> "entity";
                case "player" -> "player";
                case "npc" -> "npc";
                case "location", "loc", "pos" -> "location";
                case "distance", "dist" -> "distance";
                case "type" -> "type";
                case "name" -> "name";
                case "kind" -> "kind";
                case "id" -> "id";
                case "facing" -> "facing";
                case "hp", "health" -> "hp";
                case "max_hp", "max_health" -> "max_hp";
                default -> null;
            };
            if (prop != null) {
                int cur = i + 2;
                if (sub.equals("parent") && word(t, cur).equals("block")) cur++;
                Target owner = playerTarget();
                if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                    TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                    if (tp != null) { owner = tp.target(); cur = tp.end(); }
                }
                return new Parsed(new com.scriptcraft.script.runtime.V154Actions.LookQueryExpr(prop, owner), cur);
            }
        }
        if (w.equals("all") && (word(t, i + 1).equals("regions") || word(t, i + 1).equals("zones"))) {
            return new Parsed(new com.scriptcraft.script.runtime.WorldContentActions.AllRegionsExpr(), i + 2);
        }
        if (w.equals("players") && word(t, i + 1).equals("in")
                && (word(t, i + 2).equals("region") || word(t, i + 2).equals("zone")) && i + 3 < t.size()) {
            Parsed idP = parsePrimaryAtom(t, i + 3, false);
            return new Parsed(new com.scriptcraft.script.runtime.WorldContentActions.PlayersInRegionExpr(idP.expression()), idP.end());
        }
        if ((w.equals("region") || w.equals("regions") || w.equals("zone") || w.equals("zones"))
                && (word(t, i + 1).equals("of") || word(t, i + 1).equals("at")) && i + 2 < t.size()) {
            boolean allList = w.equals("regions") || w.equals("zones");
            if (word(t, i + 1).equals("of")) {
                TargetParser.Parsed tp = TargetParser.parse(t, i + 2);
                if (tp != null) {
                    return new Parsed(new com.scriptcraft.script.runtime.WorldContentActions.RegionAtExpr(tp.target(), null, allList), tp.end());
                }
            }
            Parsed locP = parsePrimaryAtom(t, i + 2, false);
            return new Parsed(new com.scriptcraft.script.runtime.WorldContentActions.RegionAtExpr(null, locP.expression(), allList), locP.end());
        }
        if (w.equals("distance") && (word(t, i + 1).equals("to") || word(t, i + 1).equals("of"))
                && word(t, i + 2).equals("waypoint") && i + 3 < t.size()) {
            Parsed idP = parsePrimaryAtom(t, i + 3, false);
            int cur = idP.end();
            Target owner = playerTarget();
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    owner = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.WaypointQuery("distance", owner, idP.expression(), null, null, null, null), cur);
        }
        if (w.equals("nearest") && word(t, i + 1).equals("waypoint")) {
            int cur = i + 2;
            Target owner = playerTarget();
            Expression radExpr = null;
            Target cPl = null;
            EntityTarget cEnt = null;
            Expression cLoc = null;
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    owner = tp.target();
                    cur = tp.end();
                }
            }
            if ((word(t, cur).equals("in") && word(t, cur + 1).equals("radius")) || word(t, cur).equals("within")) {
                int rIdx = word(t, cur).equals("within") ? cur + 1 : cur + 2;
                Parsed rP = parsePrimaryAtom(t, rIdx, false);
                radExpr = rP.expression();
                cur = rP.end();
                if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                if ((word(t, cur).equals("of") || word(t, cur).equals("around")) && cur + 1 < t.size()) {
                    TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, cur + 1, "nearest waypoint in radius 10 of player");
                    cPl = rc.playerTarget(); cEnt = rc.entityTarget(); cLoc = rc.locExpr();
                    cur = rc.end();
                }
            }
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    owner = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.WaypointQuery("nearest", owner, null, radExpr, cPl, cEnt, cLoc), cur);
        }
        if (w.equals("waypoints") || (w.equals("all") && word(t, i + 1).equals("waypoints"))) {
            int cur = w.equals("all") ? i + 2 : i + 1;
            Target owner = playerTarget();
            Expression radExpr = null;
            Target cPl = null;
            EntityTarget cEnt = null;
            Expression cLoc = null;
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    owner = tp.target();
                    cur = tp.end();
                }
            }
            if ((word(t, cur).equals("in") && word(t, cur + 1).equals("radius")) || word(t, cur).equals("within")) {
                int rIdx = word(t, cur).equals("within") ? cur + 1 : cur + 2;
                Parsed rP = parsePrimaryAtom(t, rIdx, false);
                radExpr = rP.expression();
                cur = rP.end();
                if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                if ((word(t, cur).equals("of") || word(t, cur).equals("around")) && cur + 1 < t.size()) {
                    TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, cur + 1, "waypoints in radius 5 of player");
                    cPl = rc.playerTarget(); cEnt = rc.entityTarget(); cLoc = rc.locExpr();
                    cur = rc.end();
                }
            }
            if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    owner = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.WaypointQuery("list", owner, null, radExpr, cPl, cEnt, cLoc), cur);
        }
        // 1) Отдельный синтаксис GeckoLib: [current] geo [entity|mob|block|item] animation of <субъект>
        {
            int cur = i;
            if (word(t, cur).equals("current")) cur++;
            boolean startsProp = word(t, cur).equals("prop");
            if (word(t, cur).equals("geo") || startsProp) {
                if (!startsProp) cur++;
                String subHint = "";
                Expression propSlotExpr = null;
                String cw = word(t, cur);
                if (cw.equals("entity") || cw.equals("mob")) {
                    subHint = "entity";
                    cur++;
                } else if (cw.equals("block") || cw.equals("item")) {
                    subHint = cw;
                    cur++;
                } else if (cw.equals("prop")) {
                    subHint = "prop";
                    cur++;
                    if (cur < t.size() && !word(t, cur).equals("animation") && !word(t, cur).equals("anim")) {
                        Parsed sp = parseAtom(t, cur, strict);
                        propSlotExpr = sp.expression();
                        cur = sp.end();
                    }
                    if (propSlotExpr == null) {
                        propSlotExpr = new Expression.Text("default");
                    }
                }
                if ((word(t, cur).equals("animation") || word(t, cur).equals("anim")) && word(t, cur + 1).equals("of")) {
                    int subj = cur + 2;
                    if ("prop".equals(subHint)) {
                        TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, subj);
                        if (ent != null) {
                            return new Parsed(new Expression.CurrentAnimation("geo_prop", null, ent.target(), null, false, propSlotExpr), ent.end());
                        }
                    }
                    if (subHint.isEmpty() || "block".equals(subHint)) {
                        Parsed blkSubj = tryParseBlockLocSubject(t, subj, strict);
                        if (blkSubj != null) {
                            return new Parsed(new Expression.CurrentAnimation("geo_block", null, null, blkSubj.expression(), false), blkSubj.end());
                        }
                    }
                    if (subHint.isEmpty() || "item".equals(subHint)) {
                        OwnerMatch om = matchPossessiveOwner(t, subj);
                        if (om != null && om.playerTarget != null
                                && (word(t, om.nextIdx).equals("tool") || word(t, om.nextIdx).equals("mainhand")
                                || word(t, om.nextIdx).equals("offhand") || word(t, om.nextIdx).equals("off-hand"))) {
                            boolean off = word(t, om.nextIdx).startsWith("off");
                            return new Parsed(new Expression.CurrentAnimation("geo_item", om.playerTarget, null, null, off), om.nextIdx + 1);
                        }
                        if ("item".equals(subHint)) {
                            TargetParser.Parsed tp = TargetParser.parse(t, subj);
                            if (tp != null) {
                                int end = tp.end();
                                boolean off = false;
                                if (word(t, end).equals("offhand") || word(t, end).equals("off-hand")) {
                                    off = true;
                                    end++;
                                } else if (word(t, end).equals("mainhand") || word(t, end).equals("tool")) {
                                    end++;
                                }
                                return new Parsed(new Expression.CurrentAnimation("geo_item", tp.target(), null, null, off), end);
                            }
                        }
                    }
                    if (subHint.isEmpty() || "entity".equals(subHint)) {
                        int entStart = (word(t, subj).equals("entity") || word(t, subj).equals("mob")) ? subj + 1 : subj;
                        TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, entStart);
                        if (ent != null) {
                            return new Parsed(new Expression.CurrentAnimation("geo_entity", null, ent.target(), null, false), ent.end());
                        }
                    }
                }
            }
        }
        // 2) Отдельный синтаксис PlayerAnimatorAPI: [current] [player] animation of <player>
        {
            int cur = i;
            if (word(t, cur).equals("current")) cur++;
            if (word(t, cur).equals("player")) cur++;
            if ((word(t, cur).equals("animation") || word(t, cur).equals("anim")) && word(t, cur + 1).equals("of")) {
                int subj = cur + 2;
                TargetParser.Parsed tp = TargetParser.parse(t, subj);
                if (tp != null) {
                    return new Parsed(new Expression.CurrentAnimation("player", tp.target(), null, null, false), tp.end());
                }
            }
        }
        // block at <loc> / targeted block / highest y at <loc> / highest block at <loc>
        if (w.equals("block") && word(t, i + 1).equals("at")) {
            Parsed loc = parseAtom(t, i + 2, strict);
            return new Parsed(new Expression.BlockAt(loc.expression(), false), loc.end());
        }
        if (w.equals("targeted") && word(t, i + 1).equals("block")) {
            return new Parsed(new Expression.BlockAt(new Expression.Look("loc-block"), false), i + 2);
        }
        // facing|direction|roll|properties|state of (targeted block | loop-block | event-block | clicked block | loop-location | location of ... | block at <loc>)
        if ((w.equals("facing") || w.equals("direction") || w.equals("roll") || w.equals("properties") || w.equals("state"))
                && word(t, i + 1).equals("of")) {
            String fixed = "direction".equals(w) ? "facing" : ("state".equals(w) ? "properties" : w);
            Parsed blk = tryParseBlockLocSubject(t, i + 2, strict);
            if (blk != null) {
                return new Parsed(new Expression.BlockProperty(blk.expression(), null, fixed), blk.end());
            }
        }
        // property|state <name> of (targeted block | loop-block | event-block | clicked block | loop-location | block at <loc>)
        if ((w.equals("property") || w.equals("state")) && !word(t, i + 1).equals("of") && i + 3 < t.size()) {
            Parsed propExpr = null;
            try {
                propExpr = parsePrimaryAtom(t, i + 1, false);
            } catch (ParseException ignored) {
            }
            if (propExpr != null && word(t, propExpr.end()).equals("of")) {
                int at = propExpr.end() + 1;
                Parsed blk = tryParseBlockLocSubject(t, at, strict);
                if (blk != null) {
                    return new Parsed(new Expression.BlockProperty(blk.expression(), propExpr.expression(), null), blk.end());
                }
            }
        }
        // camouflage|mimic|disguise of (targeted block | loop-block | event-block | clicked block | block at <loc>)
        if ((w.equals("camouflage") || w.equals("mimic") || w.equals("disguise")) && word(t, i + 1).equals("of")) {
            Parsed blk = tryParseBlockLocSubject(t, i + 2, strict);
            if (blk != null) {
                return new Parsed(new Expression.BlockStateInfo(blk.expression(), "mimic"), blk.end());
            }
        }
        // parent block|location|pos of (targeted block | loop-block | event-block | clicked block | block at <loc>)
        if (w.equals("parent")
                && (word(t, i + 1).equals("block") || word(t, i + 1).equals("location") || word(t, i + 1).equals("pos") || word(t, i + 1).equals("position"))
                && word(t, i + 2).equals("of")) {
            Parsed blk = tryParseBlockLocSubject(t, i + 3, strict);
            if (blk != null) {
                String infoKind = word(t, i + 1).equals("block") ? "parent_block" : "parent_location";
                return new Parsed(new Expression.BlockStateInfo(blk.expression(), infoKind), blk.end());
            }
        }
        // redstone [power|signal] of (targeted block | loop-block | event-block | clicked block | block at <loc>)
        if (w.equals("redstone")) {
            int nx = i + 1;
            if (word(t, nx).equals("power") || word(t, nx).equals("signal")) {
                nx++;
            }
            if (word(t, nx).equals("of")) {
                Parsed blk = tryParseBlockLocSubject(t, nx + 1, strict);
                if (blk != null) {
                    return new Parsed(new Expression.BlockStateInfo(blk.expression(), "redstone"), blk.end());
                }
            }
        }
        if (w.equals("use-ticks") || w.equals("use_ticks")) {
            return new Parsed(new Expression.EventValue("use_ticks"), i + 1);
        }
        if (w.equals("remaining-ticks") || w.equals("remaining_ticks")) {
            return new Parsed(new Expression.EventValue("remaining_ticks"), i + 1);
        }
        if (w.equals("highest") && (word(t, i + 1).equals("y") || word(t, i + 1).equals("block")) && word(t, i + 2).equals("at")) {
            Parsed loc = parseAtom(t, i + 3, strict);
            return new Parsed(new Expression.BlockAt(loc.expression(), true), loc.end());
        }
        // amount/count/number of <item> in <target>'s inventory
        if ((w.equals("amount") || w.equals("count") || w.equals("number")) && word(t, i + 1).equals("of") && !isListVar(t, i + 2)) {
            if (i + 4 < t.size()) {
                Parsed itemCandidate = null;
                try {
                    itemCandidate = parsePrimaryAtom(t, i + 2, false);
                } catch (ParseException ignored) {
                }
                if (itemCandidate != null && word(t, itemCandidate.end()).equals("in")) {
                    int at = itemCandidate.end() + 1;
                    if (word(t, at).equals("inventory") && word(t, at + 1).equals("of")) {
                        TargetParser.Parsed tp = TargetParser.parse(t, at + 2);
                        if (tp != null) {
                            return new Parsed(new Expression.InventoryCount(itemCandidate.expression(), tp.target()), tp.end());
                        }
                    }
                    OwnerMatch om = matchPossessiveOwner(t, at);
                    if (om != null && om.playerTarget != null && word(t, om.nextIdx).equals("inventory")) {
                        return new Parsed(new Expression.InventoryCount(itemCandidate.expression(), om.playerTarget), om.nextIdx + 1);
                    }
                }
            }
        }
        if (w.equals("player") || w.equals("%player%") || w.equals("sender") || w.equals("%sender%")
                || w.equals("command-sender") || w.equals("executor")) {
            return new Parsed(new Expression.Property(Expression.Prop.NAME, new Target.Self()), i + 1);
        }
        String cleanLoop = normalizeLoopWord(w);
        if (cleanLoop.equals("loop-player")) {
            return new Parsed(new Expression.Property(Expression.Prop.NAME, new Target.LoopPlayer()), i + 1);
        }
        if (cleanLoop.equals("loop-block")) {
            return new Parsed(new Expression.Look("loop-block"), i + 1);
        }
        if (cleanLoop.equals("loop-location")) {
            return new Parsed(new Expression.Look("loc-loop-block"), i + 1);
        }
        if (cleanLoop.equals("loop-entity")) {
            return new Parsed(new Expression.Look("loop-entity"), i + 1);
        }
        if (w.equals("victim") || w.equals("attacker") || w.equals("shooter")) {
            if (word(t, i + 1).equals("of")) {
                return null;
            }
            TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, i);
            if (ent != null) {
                return new Parsed(new Expression.EntityUuid(ent.target()), ent.end());
            }
        }
        if (w.equals("npc") && i + 1 < t.size()) {
            Parsed npcId = parsePrimaryAtom(t, i + 1, strict);
            return new Parsed(new Expression.NpcLocation(npcId.expression()), npcId.end());
        }
        if (cleanLoop.matches("loop-(?:index|value|number|world|block|location|x|y|z|player|entity|entity-uuid|item|slot)(?:-[1-9]\\d*)?")) {
            return new Parsed(new Expression.EventValue(cleanLoop), i + 1);
        }
        if (w.equals("message") || w.equals("%message%")) {
            return new Parsed(new Expression.EventValue("message"), i + 1);
        }
        if (w.equals("args") || w.equals("arguments")) {
            return new Parsed(new Expression.EventValue("args"), i + 1);
        }
        if ((w.equals("cause") || (w.equals("damage") && word(t, i + 1).equals("cause")))) {
            return new Parsed(new Expression.EventValue("cause"), w.equals("damage") ? i + 2 : i + 1);
        }
        if (w.equals("damage") && !word(t, i + 1).equals("of")) {
            return new Parsed(new Expression.EventValue("damage"), i + 1);
        }
        if (w.equals("event-block") || w.equals("event_block") || w.equals("clicked-block")) {
            return new Parsed(new Expression.Look("event-block"), i + 1);
        }
        if (w.equals("event") && word(t, i + 1).equals("block")) {
            return new Parsed(new Expression.Look("event-block"), i + 2);
        }
        if (w.equals("event-item") || w.equals("event_item")) {
            return new Parsed(new Expression.EventValue("item"), i + 1);
        }
        if (w.equals("event-world") || w.equals("event_world")) {
            return new Parsed(new Expression.EventValue("world"), i + 1);
        }
        if (w.equals("event-location") || w.equals("event_location")) {
            return new Parsed(new Expression.Look("loc-event-block"), i + 1);
        }
        if (w.equals("command")) {
            return new Parsed(new Expression.EventValue("command"), i + 1);
        }
        // Списки и массивы
        if ((w.equals("size") || w.equals("count") || w.equals("amount") || w.equals("length"))
                && word(t, i + 1).equals("of") && isListVar(t, i + 2)) {
            return new Parsed(new Expression.ListSize(stripBraces(t.get(i + 2).value())), i + 3);
        }
        if (w.equals("length") && word(t, i + 1).equals("of") && !isListVar(t, i + 2)) {
            Parsed strExpr = parseAtom(t, i + 2, strict);
            return new Parsed(new Expression.TextLength(strExpr.expression()), strExpr.end());
        }
        if ((w.equals("first") || w.equals("last")) && word(t, i + 1).equals("element")
                && word(t, i + 2).equals("of") && isListVar(t, i + 3)) {
            return new Parsed(new Expression.ListEdge(stripBraces(t.get(i + 3).value()), w.equals("last")), i + 4);
        }
        if ((w.equals("element") || w.equals("item")) && i + 3 < t.size()) {
            Parsed idxExpr = parsePrimaryAtom(t, i + 1, strict);
            if (word(t, idxExpr.end()).equals("of") && isListVar(t, idxExpr.end() + 1)) {
                return new Parsed(new Expression.ListElementAt(stripBraces(t.get(idxExpr.end() + 1).value()), idxExpr.expression()), idxExpr.end() + 2);
            }
        }
        if ((w.equals("keys") || w.equals("indexes") || w.equals("indices"))
                && word(t, i + 1).equals("of") && isListVar(t, i + 2)) {
            return new Parsed(new Expression.ListKeys(stripBraces(t.get(i + 2).value())), i + 3);
        }
        if (w.equals("index") && word(t, i + 1).equals("of")) {
            Parsed needle = parseAtom(t, i + 2, strict);
            if (word(t, needle.end()).equals("in") && isListVar(t, needle.end() + 1)) {
                return new Parsed(new Expression.ListIndexOf(needle.expression(), stripBraces(t.get(needle.end() + 1).value())), needle.end() + 2);
            }
        }
        if (w.equals("join") && isListVar(t, i + 1) && word(t, i + 2).equals("with")) {
            Parsed sep = parseAtom(t, i + 3, strict);
            return new Parsed(new Expression.ListJoin(stripBraces(t.get(i + 1).value()), sep.expression()), sep.end());
        }
        // Интерактивные контролы GUI
        if (w.equals("value") && word(t, i + 1).equals("of") && word(t, i + 2).equals("screen")) {
            int at = word(t, i + 3).equals("element") ? i + 4 : i + 3;
            Parsed idExpr = parseAtom(t, at, strict);
            int cur = idExpr.end();
            Target target = null;
            if (word(t, cur).equals("of") || word(t, cur).equals("for")) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    target = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.ScreenControlValue(idExpr.expression(), target), cur);
        }
        if ((w.equals("screen") && word(t, i + 1).equals("value")) || (w.equals("input") && i + 1 < t.size() && t.get(i + 1).quoted())) {
            int at = w.equals("screen") ? i + 2 : i + 1;
            Parsed idExpr = parseAtom(t, at, strict);
            int cur = idExpr.end();
            Target target = null;
            if (word(t, cur).equals("of") || word(t, cur).equals("for")) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    target = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.ScreenControlValue(idExpr.expression(), target), cur);
        }
        // Смещение перетаскиваемой GUI/HUD-группы: drag x of "chat_panel" [of player]
        if ((w.equals("drag") || w.equals("offset"))
                && (word(t, i + 1).equals("x") || word(t, i + 1).equals("y"))
                && word(t, i + 2).equals("of")) {
            boolean yAxis = word(t, i + 1).equals("y");
            int at = (word(t, i + 3).equals("group") || word(t, i + 3).equals("screen") || word(t, i + 3).equals("hud"))
                    ? (word(t, i + 4).equals("group") ? i + 5 : i + 4) : i + 3;
            Parsed idExpr = parseAtom(t, at, strict);
            int cur = idExpr.end();
            Target target = null;
            if (word(t, cur).equals("of") || word(t, cur).equals("for")) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null) {
                    target = tp.target();
                    cur = tp.end();
                }
            }
            return new Parsed(new Expression.DragOffset(idExpr.expression(), target, yAxis), cur);
        }
        if (w.equals("clicked")) {
            String kind = word(t, i + 1);
            if (kind.equals("entity")) {
                return new Parsed(new Expression.EventValue("clicked_entity"), i + 2);
            }
            if (kind.equals("player")) {
                return new Parsed(new Expression.EventValue("clicked_player"), i + 2);
            }
            if (kind.equals("block")) {
                return new Parsed(new Expression.Look("event-block"), i + 2);
            }
        }
        if (w.equals("leash") && i + 2 < t.size()) {
            String sub = word(t, i + 1);
            String kind = switch (sub) {
                case "length", "max_length" -> "length";
                case "distance", "stretch" -> "distance";
                case "holder", "owner" -> "holder";
                case "anchor", "location", "target" -> "anchor";
                default -> null;
            };
            if (kind != null && word(t, i + 2).equals("of")) {
                TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, i + 3);
                if (ent == null) {
                    throw new ParseException("нужно: leash " + sub + " of <сущность/игрок>");
                }
                return new Parsed(new Expression.LeashInfo(kind, ent.target()), ent.end());
            }
        }
        if (w.equals("uuid") && word(t, i + 1).equals("of")) {
            if (word(t, i + 2).equals("targeted") && word(t, i + 3).equals("entity")) {
                TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, i + 2);
                if (ent != null) {
                    return new Parsed(new Expression.EntityUuid(ent.target()), ent.end());
                }
            }
            if ((word(t, i + 2).equals("last") && word(t, i + 3).equals("spawned") && word(t, i + 4).equals("entity"))
                    || (word(t, i + 2).equals("spawned") && word(t, i + 3).equals("entity"))) {
                TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, i + 2);
                if (ent != null) {
                    return new Parsed(new Expression.EntityUuid(ent.target()), ent.end());
                }
            }
        }
        if (w.equals("targeted")) {
            String kind = word(t, i + 1);
            if (kind.endsWith("'s")) {
                return null;
            }
            if (kind.equals("block") || kind.equals("entity") || kind.equals("player") || kind.equals("location")) {
                if (word(t, i + 2).equals("of")) {
                    TargetParser.Parsed src = TargetParser.parse(t, i + 3);
                    if (src != null) {
                        return new Parsed(new Expression.Look(kind, src.target()), src.end());
                    }
                }
                return new Parsed(new Expression.Look(kind), i + 2);
            }
            throw new ParseException("unknown targeted expression: 'targeted " + kind + "'",
                    "неизвестное выражение: 'targeted " + (i + 1 < t.size() ? t.get(i + 1).value() : "")
                            + "' (доступно: targeted player, targeted entity, targeted block, targeted location)");
        }
        if (w.equals("location") && word(t, i + 1).equals("of") && word(t, i + 2).equals("targeted")) {
            String kind = word(t, i + 3);
            if (kind.equals("block") || kind.equals("entity") || kind.equals("player")) {
                if (word(t, i + 4).equals("of")) {
                    TargetParser.Parsed src = TargetParser.parse(t, i + 5);
                    if (src != null) {
                        return new Parsed(new Expression.Look("loc-" + kind, src.target()), src.end());
                    }
                }
                return new Parsed(new Expression.Look("loc-" + kind), i + 4);
            }
        }
        // location of [the] [event-]block / location of [the] loop-block / location of [the] clicked block / location of [the] loop-block-N
        if (w.equals("location") && word(t, i + 1).equals("of")) {
            int subIdx = word(t, i + 2).equals("the") ? i + 3 : i + 2;
            String w2 = word(t, subIdx);
            String norm2 = normalizeLoopWord(w2);
            if (w2.equals("block") || w2.equals("event-block") || w2.equals("event_block") || w2.equals("clicked-block")) {
                return new Parsed(new Expression.Look("loc-event-block"), subIdx + 1);
            }
            if ((w2.equals("event") || w2.equals("clicked")) && word(t, subIdx + 1).equals("block")) {
                return new Parsed(new Expression.Look("loc-event-block"), subIdx + 2);
            }
            if (norm2.equals("loop-block") || norm2.equals("loop-location")) {
                return new Parsed(new Expression.Look("loc-loop-block"), subIdx + 1);
            }
            if (norm2.matches("loop-(?:block|location)-[1-9]\\d*")) {
                String depth = norm2.substring(norm2.lastIndexOf('-') + 1);
                return new Parsed(new Expression.EventValue("loop-location-" + depth), subIdx + 1);
            }
            if (w2.equals("waypoint") && subIdx + 1 < t.size()) {
                Parsed idP = parsePrimaryAtom(t, subIdx + 1, false);
                int cur = idP.end();
                Target owner = playerTarget();
                if ((word(t, cur).equals("of") || word(t, cur).equals("for")) && cur + 1 < t.size()) {
                    TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                    if (tp != null) {
                        owner = tp.target();
                        cur = tp.end();
                    }
                }
                return new Parsed(new Expression.WaypointQuery("location", owner, idP.expression(), null, null, null, null), cur);
            }
        }
        if (w.equals("location") && word(t, i + 1).equals("(")) {
            return parseLocationCall(t, i + 1, strict);
        }
        if (w.equals("vector") && word(t, i + 1).equals("(")) {
            return parseVectorCall(t, i + 1, strict);
        }
        if (isLocalVectorPrefix(w)) {
            Parsed vec = parseVectorCall(t, i + 1, strict);
            return new Parsed(new Expression.LocationOffset(null, vec.expression(), false, true), vec.end());
        }
        if (isLocalVectorCarat(w) && word(t, i + 1).equals("vector")) {
            Parsed vec = parseVectorCall(t, i + 2, strict);
            return new Parsed(new Expression.LocationOffset(null, vec.expression(), false, true), vec.end());
        }
        if (w.equals("~~vector") || w.equals("~vector")) {
            Parsed vec = parseVectorCall(t, i + 1, strict);
            return new Parsed(new Expression.LocationOffset(null, vec.expression()), vec.end());
        }
        if ((w.equals("~~") || w.equals("~")) && word(t, i + 1).equals("vector")) {
            Parsed vec = parseVectorCall(t, i + 2, strict);
            return new Parsed(new Expression.LocationOffset(null, vec.expression()), vec.end());
        }
        // [location|eye location] in front of <цель|сущность|локация> [distance|by N]
        // [location|eye location] behind <цель|сущность|локация> [distance|by N]
        {
            Parsed relFront = tryParseRelativeFront(t, i, strict);
            if (relFront != null) {
                return relFront;
            }
        }
        if (w.equals("location") && word(t, i + 1).equals("at")) {
            Parsed x = parseMul(t, i + 2, strict);
            Parsed y = parseMul(t, x.end(), strict);
            Parsed z = parseMul(t, y.end(), strict);
            int cur = z.end();
            Expression worldExpr = null;
            if (word(t, cur).equals("in")) {
                cur++;
                if (word(t, cur).equals("world")) {
                    cur++;
                }
                Parsed wExp = parseMul(t, cur, false);
                worldExpr = wExp.expression();
                cur = wExp.end();
            } else if (word(t, cur).equals("world")) {
                Parsed wExp = parseMul(t, cur + 1, false);
                worldExpr = wExp.expression();
                cur = wExp.end();
            }
            return new Parsed(new Expression.LocationAt(x.expression(), y.expression(), z.expression(), worldExpr, null, null), cur);
        }
        if (w.equals("world") && word(t, i + 1).equals("spawn")) {
            return new Parsed(new Expression.Spawn(null, true), i + 2);
        }
        if (w.equals("world") && i + 1 < t.size() && !word(t, i + 1).equals("of") && !STOP.contains(word(t, i + 1))) {
            Parsed wName = parseAtom(t, i + 1, false);
            return new Parsed(new Expression.WorldRef(wName.expression()), wName.end());
        }
        if (w.equals("spawn") && word(t, i + 1).equals("of")) {
            TargetParser.Parsed target = TargetParser.parse(t, i + 2);
            if (target == null) {
                throw new ParseException("нужно: spawn of <цель>");
            }
            return new Parsed(new Expression.Spawn(target.target(), false), target.end());
        }
        return null;
    }

    private static Parsed tryLuckPerms(List<Token> t, int i) throws ParseException {
        String w = word(t, i);
        if (w.equals("prefix") || w.equals("suffix") || w.equals("group") || w.equals("groups")) {
            if (!word(t, i + 1).equals("of")) {
                return null;
            }
            if ((w.equals("prefix") || w.equals("suffix")) && word(t, i + 2).equals("group") && i + 3 < t.size()) {
                Parsed g = parseAtom(t, i + 3, false);
                return new Parsed(new Expression.LpGroupValue(w, g.expression(), null), g.end());
            }
            TargetParser.Parsed target = TargetParser.parse(t, i + 2);
            if (target == null) {
                throw new ParseException("need: " + w + " of <target>", "нужно: " + w + " of <цель>");
            }
            return new Parsed(new Expression.LpValue(w, target.target(), null), target.end());
        }
        if (!w.equals("meta") || i + 1 >= t.size() || word(t, i + 1).equals("of")) {
            if (w.equals("meta") && word(t, i + 1).equals("of")) {
                throw new ParseException("need: meta <key> of <target>", "нужно: meta <ключ> of <цель>");
            }
            return null;
        }
        Parsed key = parseKeyBeforeOf(t, i + 1);
        if (!word(t, key.end()).equals("of")) {
            return null;
        }
        if (word(t, key.end() + 1).equals("group") && key.end() + 2 < t.size()) {
            Parsed g = parseAtom(t, key.end() + 2, false);
            return new Parsed(new Expression.LpGroupValue("meta", g.expression(), key.expression()), g.end());
        }
        TargetParser.Parsed target = TargetParser.parse(t, key.end() + 1);
        if (target == null) {
            throw new ParseException("need: meta <key> of <target>", "нужно: meta <ключ> of <цель>");
        }
        return new Parsed(new Expression.LpValue("meta", target.target(), key.expression()), target.end());
    }

    private static Parsed tryItemNbt(List<Token> t, int i) throws ParseException {
        if (!word(t, i).equals("nbt")) {
            return null;
        }
        if (word(t, i + 1).equals("of") || word(t, i + 1).equals("from")) {
            return itemNbt(t, i + 1, null);
        }
        if (i + 1 >= t.size()) {
            return null;
        }
        Parsed path = parseKeyBeforeOf(t, i + 1);
        if (word(t, path.end()).equals("of")) {
            return itemNbt(t, path.end(), path.expression());
        }
        return null;
    }

    private static Parsed itemNbt(List<Token> t, int i, Expression path) throws ParseException {
        if (word(t, i).equals("from") || (word(t, i).equals("of") && word(t, i + 1).equals("items") && word(t, i + 2).equals("in"))) {
            int at = i + 1;
            if (word(t, i).equals("from") && !(word(t, i + 1).equals("items") && word(t, i + 2).equals("in"))) {
                throw new ParseException("need: nbt from items in player's inventory",
                        "нужно: nbt from items in player's inventory");
            }
            return inventoryTarget(t, at + 2);
        }
        if (word(t, i).equals("of") && word(t, i + 1).equals("targeted")) {
            String kind = word(t, i + 2);
            if (kind.equals("entity") || kind.equals("block") || kind.equals("player")) {
                return new Parsed(new Expression.TargetNbt(kind, path, null, false), i + 3);
            }
        }
        if (word(t, i).equals("of")) {
            String w1 = word(t, i + 1);
            String n1 = normalizeLoopWord(w1);
            if (n1.equals("loop-item")) {
                return new Parsed(new Expression.TargetNbt("loop-item", path, null, false), i + 2);
            }
            Parsed blkLoc = tryParseBlockLocSubject(t, i + 1, false);
            if (blkLoc != null) {
                return new Parsed(new Expression.TargetNbt("block-loc", path, null, false, blkLoc.expression(), null), blkLoc.end());
            }
        }
        if (word(t, i).equals("of") && word(t, i + 1).equals("slot")) {
            return slotNbt(t, i + 2, path);
        }
        OwnerMatch om = matchPossessiveOwner(t, i + 1);
        if (word(t, i).equals("of") && om != null && om.playerTarget != null) {
            String sub = word(t, om.nextIdx);
            if (sub.equals("inventory")) {
                return new Parsed(new Expression.InventoryNbt(om.playerTarget), om.nextIdx + 1);
            }
            if (sub.equals("tool") || sub.equals("mainhand")) {
                return new Parsed(new Expression.TargetNbt("tool", path, om.playerTarget, false), om.nextIdx + 1);
            }
            if (sub.equals("held") && word(t, om.nextIdx + 1).equals("item")) {
                return new Parsed(new Expression.TargetNbt("tool", path, om.playerTarget, false), om.nextIdx + 2);
            }
            if (sub.equals("offhand") || sub.equals("off-hand")) {
                return new Parsed(new Expression.TargetNbt("tool", path, om.playerTarget, true), om.nextIdx + 1);
            }
        }
        if (word(t, i).equals("of")) {
            TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, i + 1);
            if (ent != null) {
                return new Parsed(new Expression.TargetNbt("entity-target", path, null, false, null, ent.target()), ent.end());
            }
        }
        throw new ParseException("need: nbt [path] of targeted entity|block|player, loop-block, loop-entity, loop-item, player's tool, player's inventory or slot <slot> of <target>",
                "нужно: nbt [путь] of targeted entity|block|player, loop-block, loop-entity, loop-item, player's tool, player's inventory или slot <слот> of <цель>");
    }

    private static Parsed inventoryTarget(List<Token> t, int i) throws ParseException {
        OwnerMatch om = matchPossessiveOwner(t, i);
        if (om != null && om.playerTarget != null && word(t, om.nextIdx).equals("inventory")) {
            return new Parsed(new Expression.InventoryNbt(om.playerTarget), om.nextIdx + 1);
        }
        throw new ParseException("need: nbt from items in player's inventory",
                "нужно: nbt from items in player's inventory");
    }

    private static Parsed slotNbt(List<Token> t, int i, Expression path) throws ParseException {
        boolean hotbar = word(t, i).equals("hotbar");
        if (hotbar) {
            i++;
        }
        Parsed slot = parseKeyBeforeOf(t, i);
        if (!word(t, slot.end()).equals("of")) {
            throw new ParseException("need: nbt of slot <slot> of <target>", "нужно: nbt of slot <слот> of <цель>");
        }
        int at = slot.end() + 1;
        OwnerMatch om = matchPossessiveOwner(t, at);
        if (om != null && om.playerTarget != null && word(t, om.nextIdx).equals("inventory")) {
            return new Parsed(new Expression.SlotNbt(om.playerTarget, slot.expression(), hotbar, path), om.nextIdx + 1);
        }
        TargetParser.Parsed target = TargetParser.parse(t, at);
        if (target == null) {
            throw new ParseException("need: nbt of slot <slot> of <target>", "нужно: nbt of slot <слот> of <цель>");
        }
        int end = target.end();
        if (word(t, end).equals("inventory")) {
            end++;
        }
        return new Parsed(new Expression.SlotNbt(target.target(), slot.expression(), hotbar, path), end);
    }

    /** name/lore/durability/amount/max durability/custom model data of player's tool | offhand | slot N of <target>. */
    private static Parsed tryItemProperty(List<Token> t, int i) throws ParseException {
        for (Object[] row : ITEM_PROPS) {
            String[] name = (String[]) row[0];
            if (!matches(t, i, name) || !word(t, i + name.length).equals("of")) {
                continue;
            }
            String kind = (String) row[1];
            int at = i + name.length + 1;
            String atW = normalizeLoopWord(word(t, at));
            if (atW.equals("loop-item")) {
                return new Parsed(new Expression.ItemProperty(kind, null, null, false, false, true), at + 1);
            }
            if (word(t, at).equals("slot")) {
                int sIdx = at + 1;
                boolean hotbar = word(t, sIdx).equals("hotbar");
                if (hotbar) sIdx++;
                Parsed slot = parseKeyBeforeOf(t, sIdx);
                if (!word(t, slot.end()).equals("of")) {
                    throw new ParseException("нужно: " + String.join(" ", name) + " of slot <слот> of <цель>");
                }
                TargetParser.Parsed tp = TargetParser.parse(t, slot.end() + 1);
                if (tp == null) {
                    throw new ParseException("нужно: " + String.join(" ", name) + " of slot <слот> of <цель>");
                }
                int end = tp.end();
                if (word(t, end).equals("inventory")) end++;
                return new Parsed(new Expression.ItemProperty(kind, tp.target(), slot.expression(), hotbar, false), end);
            }
            OwnerMatch om = matchPossessiveOwner(t, at);
            if (om != null && om.playerTarget != null) {
                String sub = word(t, om.nextIdx);
                if (sub.equals("tool") || sub.equals("mainhand")) {
                    return new Parsed(new Expression.ItemProperty(kind, om.playerTarget, null, false, false), om.nextIdx + 1);
                }
                if (sub.equals("held") && word(t, om.nextIdx + 1).equals("item")) {
                    return new Parsed(new Expression.ItemProperty(kind, om.playerTarget, null, false, false), om.nextIdx + 2);
                }
                if (sub.equals("offhand") || sub.equals("off-hand")) {
                    return new Parsed(new Expression.ItemProperty(kind, om.playerTarget, null, false, true), om.nextIdx + 1);
                }
                if (sub.equals("off") && word(t, om.nextIdx + 1).equals("hand")) {
                    return new Parsed(new Expression.ItemProperty(kind, om.playerTarget, null, false, true), om.nextIdx + 2);
                }
            }
        }
        return null;
    }

    private record OwnerMatch(Target playerTarget, EntityTarget entityTarget, int nextIdx, String label) {
    }

    private static OwnerMatch matchPossessiveOwner(List<Token> t, int i) {
        String w = word(t, i);
        if (w.equals("player's") || w.equals("sender's") || w.equals("executor's") || w.equals("command-sender's")) {
            Target pt = playerTarget();
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 1, w);
        }
        if (w.equals("loop-player's") || w.equals("loop_player's")) {
            Target pt = new Target.LoopPlayer();
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 1, "loop-player's");
        }
        String normPoss = w.endsWith("'s") ? normalizeLoopWord(w.substring(0, w.length() - 2)) + "'s" : w;
        if (normPoss.matches("loop-(?:value|index|player)(?:-[1-9]\\d*)?'s")) {
            String base = normPoss.substring(0, normPoss.length() - 2);
            Target pt = new Target.Named(new Expression.EventValue(base));
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 1, w);
        }
        if (normPoss.equals("loop-entity's")) {
            return new OwnerMatch(null, new EntityTarget.LoopEntity(), i + 1, "loop-entity's");
        }
        if (normPoss.matches("loop-entity-[1-9]\\d*'s")) {
            String depth = normPoss.substring("loop-entity-".length(), normPoss.length() - 2);
            Target pt = new Target.Named(new Expression.EventValue("loop-entity-uuid-" + depth));
            return new OwnerMatch(null, new EntityTarget.Players(pt), i + 1, w);
        }
        if (w.equals("victim's")) {
            return new OwnerMatch(new Target.Named(new Expression.EventValue("victim")),
                    new EntityTarget.ContextEntity("victim"), i + 1, "victim's");
        }
        if (w.equals("attacker's")) {
            return new OwnerMatch(new Target.Named(new Expression.EventValue("attacker")),
                    new EntityTarget.ContextEntity("attacker"), i + 1, "attacker's");
        }
        if (w.equals("shooter's")) {
            return new OwnerMatch(new Target.Named(new Expression.EventValue("shooter")),
                    new EntityTarget.ContextEntity("shooter"), i + 1, "shooter's");
        }
        if (w.equals("target's") || w.equals("target-player's") || w.equals("target_player's")
                || w.equals("target-entity's") || w.equals("target_entity's")
                || w.equals("looked-player's") || w.equals("looked_player's")
                || w.equals("looked-entity's") || w.equals("looked_entity's")) {
            return new OwnerMatch(new Target.LookTarget(), new EntityTarget.ContextEntity("target"), i + 1, w);
        }
        if (w.equals("looked") && (word(t, i + 1).equals("player's") || word(t, i + 1).equals("entity's"))) {
            return new OwnerMatch(new Target.LookTarget(), new EntityTarget.ContextEntity("target"), i + 2, "looked " + word(t, i + 1));
        }
        if (w.equals("event-entity's") || w.equals("event_entity's")) {
            return new OwnerMatch(new Target.LookTarget(), new EntityTarget.ContextEntity("event_entity"), i + 1, w);
        }
        if (w.equals("event") && word(t, i + 1).equals("entity's")) {
            return new OwnerMatch(new Target.LookTarget(), new EntityTarget.ContextEntity("event_entity"), i + 2, "event entity's");
        }
        if (w.equals("player-argument's")) {
            Target pt = new Target.Named(new Expression.Arg(0, ArgType.PLAYER));
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 1, "player-argument's");
        }
        if (w.matches("arg(?:ument)?-[1-9]\\d*'s")) {
            int dash = w.indexOf('-');
            int apo = w.indexOf('\'');
            int idx = Integer.parseInt(w.substring(dash + 1, apo));
            Target pt = new Target.Named(new Expression.Arg(idx, null));
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 1, w);
        }
        if (t.get(i).value().startsWith("{") && t.get(i).value().endsWith("}") && word(t, i + 1).equals("'s")) {
            Target pt = new Target.Named(ScriptParser.expression(t.get(i)));
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 2, t.get(i).value() + "'s");
        }
        if (w.endsWith("'s") && w.length() > 2) {
            String base = w.substring(0, w.length() - 2);
            FuncType local = ScriptParser.localType(base);
            if (local == FuncType.PLAYER || local == FuncType.OFFLINE || base.matches("[a-z0-9_]{1,16}")) {
                Target pt = new Target.Local(base);
                return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 1, t.get(i).value());
            }
        }
        if (w.equals("targeted") && word(t, i + 1).equals("player's")) {
            Target pt = new Target.Targeted(new Target.Self());
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 2, "targeted player's");
        }
        if (w.equals("targeted") && word(t, i + 1).equals("entity's")) {
            return new OwnerMatch(null, new EntityTarget.TargetedEntity(new Target.Self()), i + 2, "targeted entity's");
        }
        if (w.equals("clicked") && word(t, i + 1).equals("entity's")) {
            return new OwnerMatch(null, new EntityTarget.ContextEntity("clicked_entity"), i + 2, "clicked entity's");
        }
        if (w.equals("loop-entity's") || w.equals("loop_entity's")) {
            return new OwnerMatch(null, new EntityTarget.LoopEntity(), i + 1, "loop-entity's");
        }
        if (w.equals("clicked") && word(t, i + 1).equals("player's")) {
            Target pt = new Target.Named(new Expression.EventValue("clicked_player"));
            return new OwnerMatch(pt, new EntityTarget.Players(pt), i + 2, "clicked player's");
        }
        if (w.equals("spawned") && word(t, i + 1).equals("entity's")) {
            return new OwnerMatch(null, new EntityTarget.LastSpawned(), i + 2, "spawned entity's");
        }
        if (w.equals("last") && word(t, i + 1).equals("spawned") && word(t, i + 2).equals("entity's")) {
            return new OwnerMatch(null, new EntityTarget.LastSpawned(), i + 3, "last spawned entity's");
        }
        if (w.equals("raycast") && word(t, i + 1).equals("hit") && word(t, i + 2).equals("entity's")) {
            return new OwnerMatch(null, new EntityTarget.RaycastHit(), i + 3, "raycast hit entity's");
        }
        return null;
    }

    private static Target playerTarget() {
        FuncType local = ScriptParser.localType("player");
        if (local == FuncType.PLAYER || local == FuncType.OFFLINE) {
            return new Target.Local("player");
        }
        return new Target.Self();
    }

    /** player's world, victim's health, targeted entity's type, loop-block's facing, loop-location's x, loop-item's name... */
    private static Parsed tryPossessive(List<Token> t, int i) throws ParseException {
        String w0 = word(t, i);
        String n0 = w0.endsWith("'s") ? normalizeLoopWord(w0.substring(0, w0.length() - 2)) : "";
        if (n0.equals("loop-item")) {
            int ipAt = i + 1;
            if (word(t, ipAt).equals("nbt")) {
                return new Parsed(new Expression.TargetNbt("loop-item", null, null, false), ipAt + 1);
            }
            for (Object[] row : ITEM_PROPS) {
                String[] name = (String[]) row[0];
                if (matches(t, ipAt, name)) {
                    return new Parsed(new Expression.ItemProperty((String) row[1], null, null, false, false, true), ipAt + name.length);
                }
            }
        }
        // Притяжательные формы для блоков и локаций: loop-block's facing/location/x/y/z/world/type, event-block's ..., targeted block's ..., loop-location's ...
        Expression blockPossLoc = null;
        Expression blockPossId = null;
        int blockPossNext = -1;
        if (n0.equals("loop-block")) {
            blockPossLoc = new Expression.Look("loc-loop-block");
            blockPossId = new Expression.Look("loop-block");
            blockPossNext = i + 1;
        } else if (n0.matches("loop-block-[1-9]\\d*")) {
            String d = n0.substring("loop-block-".length());
            blockPossLoc = new Expression.EventValue("loop-location-" + d);
            blockPossId = new Expression.EventValue("loop-block-" + d);
            blockPossNext = i + 1;
        } else if (n0.equals("loop-location")) {
            blockPossLoc = new Expression.Look("loc-loop-block");
            blockPossId = new Expression.BlockAt(blockPossLoc, false);
            blockPossNext = i + 1;
        } else if (n0.matches("loop-location-[1-9]\\d*")) {
            String d = n0.substring("loop-location-".length());
            blockPossLoc = new Expression.EventValue("loop-location-" + d);
            blockPossId = new Expression.BlockAt(blockPossLoc, false);
            blockPossNext = i + 1;
        } else if (w0.equals("event-block's") || w0.equals("event_block's") || w0.equals("clicked-block's")) {
            blockPossLoc = new Expression.Look("loc-event-block");
            blockPossId = new Expression.Look("event-block");
            blockPossNext = i + 1;
        } else if ((w0.equals("event") || w0.equals("clicked")) && word(t, i + 1).equals("block's")) {
            blockPossLoc = new Expression.Look("loc-event-block");
            blockPossId = new Expression.Look("event-block");
            blockPossNext = i + 2;
        } else if (w0.equals("targeted") && word(t, i + 1).equals("block's")) {
            blockPossLoc = new Expression.Look("loc-block");
            blockPossId = new Expression.Look("block");
            blockPossNext = i + 2;
        } else if (w0.equals("looked-block's") || w0.equals("looked_block's")) {
            blockPossLoc = new Expression.Look("loc-event-block");
            blockPossId = new Expression.Look("event-block");
            blockPossNext = i + 1;
        } else if (w0.equals("looked") && word(t, i + 1).equals("block's")) {
            blockPossLoc = new Expression.Look("loc-event-block");
            blockPossId = new Expression.Look("event-block");
            blockPossNext = i + 2;
        }
        if (blockPossLoc != null) {
            String p = word(t, blockPossNext);
            if (p.equals("location") || p.equals("pos") || p.equals("position")) {
                return new Parsed(blockPossLoc, blockPossNext + 1);
            }
            if (p.equals("facing") || p.equals("direction")) {
                return new Parsed(new Expression.BlockProperty(blockPossLoc, null, "facing"), blockPossNext + 1);
            }
            if (p.equals("roll") || p.equals("properties") || p.equals("state")) {
                String fixed = p.equals("state") ? "properties" : p;
                return new Parsed(new Expression.BlockProperty(blockPossLoc, null, fixed), blockPossNext + 1);
            }
            if (p.equals("type") || p.equals("id") || p.equals("block")) {
                return new Parsed(blockPossId, blockPossNext + 1);
            }
            if (p.equals("camouflage") || p.equals("mimic") || p.equals("disguise")) {
                return new Parsed(new Expression.BlockStateInfo(blockPossLoc, "mimic"), blockPossNext + 1);
            }
            if (p.equals("parent")
                    && (word(t, blockPossNext + 1).equals("block")
                    || word(t, blockPossNext + 1).equals("location")
                    || word(t, blockPossNext + 1).equals("pos")
                    || word(t, blockPossNext + 1).equals("position"))) {
                String infoKind = word(t, blockPossNext + 1).equals("block") ? "parent_block" : "parent_location";
                return new Parsed(new Expression.BlockStateInfo(blockPossLoc, infoKind), blockPossNext + 2);
            }
            if (p.equals("redstone")) {
                int end = (word(t, blockPossNext + 1).equals("power") || word(t, blockPossNext + 1).equals("signal"))
                        ? blockPossNext + 2 : blockPossNext + 1;
                return new Parsed(new Expression.BlockStateInfo(blockPossLoc, "redstone"), end);
            }
            if (p.equals("nbt")) {
                return new Parsed(new Expression.TargetNbt("block-loc", null, null, false, blockPossLoc, null), blockPossNext + 1);
            }
            if (p.equals("geo") && (word(t, blockPossNext + 1).equals("animation") || word(t, blockPossNext + 1).equals("anim"))) {
                return new Parsed(new Expression.CurrentAnimation("geo_block", null, null, blockPossLoc, false), blockPossNext + 2);
            }
            for (Object[] row : PROPS) {
                String[] name = (String[]) row[0];
                if (!matches(t, blockPossNext, name)) continue;
                Expression.Prop prop = (Expression.Prop) row[1];
                if (isLocProp(prop)) {
                    return new Parsed(new Expression.LocationProp(prop, blockPossLoc), blockPossNext + name.length);
                }
            }
        }
        OwnerMatch om = matchPossessiveOwner(t, i);
        if (om == null) {
            return null;
        }
        int from = om.nextIdx;
        if (word(t, from).equals("inventory")) {
            return null;
        }
        String lpWord = word(t, from);
        if (om.playerTarget != null && (lpWord.equals("prefix") || lpWord.equals("suffix") || lpWord.equals("group") || lpWord.equals("groups"))) {
            return new Parsed(new Expression.LpValue(lpWord, om.playerTarget, null), from + 1);
        }
        if (om.playerTarget != null && (word(t, from).equals("tool's") || word(t, from).equals("offhand's"))) {
            boolean off = word(t, from).startsWith("off");
            int ipAt = from + 1;
            for (Object[] row : ITEM_PROPS) {
                String[] name = (String[]) row[0];
                if (matches(t, ipAt, name)) {
                    return new Parsed(new Expression.ItemProperty((String) row[1], om.playerTarget, null, false, off), ipAt + name.length);
                }
            }
            throw new ParseException("unknown item property: '" + om.label + " " + sliceText(t, from) + "'",
                    "неизвестное свойство предмета (expression): '" + om.label + " " + sliceText(t, from) + "'");
        }
        for (Object[] row : PROPS) {
            String[] name = (String[]) row[0];
            if (!matches(t, from, name)) {
                continue;
            }
            Expression.Prop prop = (Expression.Prop) row[1];
            Expression res = om.playerTarget != null && !(om.entityTarget instanceof EntityTarget.ContextEntity)
                    ? new Expression.Property(prop, om.playerTarget)
                    : new Expression.Property(prop, om.entityTarget);
            return new Parsed(res, from + name.length);
        }
        throw new ParseException("unknown expression property: '" + om.label + " " + sliceText(t, from) + "'",
                "неизвестное свойство (expression): '" + om.label + " " + sliceText(t, from) + "'");
    }

    /** arg 1, argument 2, offline player-argument. Одно слово (arg-1, script) разбирает ScriptParser.expression. */
    private static Parsed tryArgument(List<Token> t, int i) {
        String w = word(t, i);
        if ((w.equals("arg") || w.equals("argument")) && word(t, i + 1).matches("[1-9]\\d*")) {
            return new Parsed(new Expression.Arg(Integer.parseInt(word(t, i + 1)), null), i + 2);
        }
        if (w.equals("offline") && word(t, i + 1).equals("player-argument")) {
            return new Parsed(new Expression.Arg(0, ArgType.OFFLINE), i + 2);
        }
        return null;
    }

    private static Parsed tryProperty(List<Token> t, int i) throws ParseException {
        for (Object[] row : PROPS) {
            String[] name = (String[]) row[0];
            if (!matches(t, i, name) || !word(t, i + name.length).equals("of")) {
                continue;
            }
            int targetIdx = i + name.length + 1;
            Expression.Prop prop = (Expression.Prop) row[1];
            // Свойства блоков и локаций: x/y/z/world/biome/chunk/light/yaw/pitch/type of loop-block | loop-location | event-block | targeted block | location of ...
            if (prop == Expression.Prop.ENTITY_TYPE) {
                String tw = normalizeLoopWord(word(t, targetIdx));
                if (tw.equals("loop-block")) {
                    return new Parsed(new Expression.Look("loop-block"), targetIdx + 1);
                }
                if (tw.matches("loop-block-[1-9]\\d*")) {
                    return new Parsed(new Expression.EventValue(tw), targetIdx + 1);
                }
                if (tw.equals("event-block") || tw.equals("event_block") || tw.equals("clicked-block")) {
                    return new Parsed(new Expression.Look("event-block"), targetIdx + 1);
                }
                if ((tw.equals("event") || tw.equals("clicked")) && word(t, targetIdx + 1).equals("block")) {
                    return new Parsed(new Expression.Look("event-block"), targetIdx + 2);
                }
                if (tw.equals("targeted") && word(t, targetIdx + 1).equals("block")) {
                    return new Parsed(new Expression.Look("block"), targetIdx + 2);
                }
            }
            if (isLocProp(prop)) {
                Parsed blkLoc = tryParseBlockLocSubject(t, targetIdx, false);
                if (blkLoc != null) {
                    return new Parsed(new Expression.LocationProp(prop, blkLoc.expression()), blkLoc.end());
                }
            }
            TargetParser.ParsedEntity entityTarget = TargetParser.parseEntity(t, targetIdx);
            if (entityTarget == null) {
                if (isLocProp(prop)) {
                    Parsed locP = parseAtom(t, targetIdx, false);
                    return new Parsed(new Expression.LocationProp(prop, locP.expression()), locP.end());
                }
                throw new ParseException("после 'of' нужна цель, например health of player");
            }
            if (entityTarget.target() instanceof EntityTarget.Players ep) {
                return new Parsed(new Expression.Property(prop, ep.target()), entityTarget.end());
            }
            return new Parsed(new Expression.Property(prop, entityTarget.target()), entityTarget.end());
        }
        return null;
    }

    private static boolean isLocProp(Expression.Prop prop) {
        return switch (prop) {
            case X, Y, Z, YAW, PITCH, WORLD, WORLD_NAME, BIOME, CHUNK, LIGHT_LEVEL, BLOCK_LIGHT, SKY_LIGHT, LOCATION -> true;
            default -> false;
        };
    }

    private static boolean isResourceProp(Expression.Prop prop) {
        return switch (prop) {
            case DOWNLOAD_PERCENT, DOWNLOADED_FILES, REMAINING_DOWNLOAD_FILES, TOTAL_DOWNLOAD_FILES,
                    CURRENT_DOWNLOAD_FILE, CURRENT_DOWNLOAD_FILE_NAME,
                    DOWNLOADED_BYTES, TOTAL_DOWNLOAD_BYTES, REMAINING_DOWNLOAD_BYTES,
                    DOWNLOADED_MB, TOTAL_DOWNLOAD_MB, REMAINING_DOWNLOAD_MB,
                    RELOAD_PERCENT, RELOAD_SOURCE,
                    DOWNLOADING_RESOURCES, RELOADING_RESOURCES, RESOURCES_READY -> true;
            default -> false;
        };
    }

    /** Автономные выражения прогресса скачивания/перезагрузки ресурсов (без 'of <игрок>' -> для игрока события). */
    private static Parsed tryStandaloneResourceProp(List<Token> t, int i) {
        for (Object[] row : PROPS) {
            Expression.Prop prop = (Expression.Prop) row[1];
            if (!isResourceProp(prop)) {
                continue;
            }
            String[] name = (String[]) row[0];
            if (!matches(t, i, name)) {
                continue;
            }
            if (word(t, i + name.length).equals("of")) {
                return null; // пусть разберёт tryProperty с явной целью
            }
            return new Parsed(new Expression.Property(prop, new Target.Self()), i + name.length);
        }
        return null;
    }

    /**
     * Разбирает блок/локацию-субъект после {@code of}/{@code at}:
     * {@code targeted block}, {@code loop-block}, {@code loop-block-N}, {@code loop-location},
     * {@code event-block}, {@code clicked block}, {@code block at <loc>}, {@code location of ...}.
     */
    private static Parsed tryParseBlockLocSubject(List<Token> t, int at, boolean strict) throws ParseException {
        if (word(t, at).equals("the")) {
            at++;
        }
        String w0 = word(t, at);
        String n0 = normalizeLoopWord(w0);
        if (w0.equals("targeted") && word(t, at + 1).equals("block")) {
            return new Parsed(new Expression.Look("loc-block"), at + 2);
        }
        if (n0.equals("loop-block") || n0.equals("loop-location")) {
            return new Parsed(new Expression.Look("loc-loop-block"), at + 1);
        }
        if (n0.matches("loop-(?:block|location)-[1-9]\\d*")) {
            String depth = n0.substring(n0.lastIndexOf('-') + 1);
            return new Parsed(new Expression.EventValue("loop-location-" + depth), at + 1);
        }
        if (w0.equals("event-block") || w0.equals("event_block") || w0.equals("clicked-block") || w0.equals("event-location")) {
            return new Parsed(new Expression.Look("loc-event-block"), at + 1);
        }
        if ((w0.equals("event") || w0.equals("clicked")) && word(t, at + 1).equals("block")) {
            return new Parsed(new Expression.Look("loc-event-block"), at + 2);
        }
        if (w0.equals("block") && word(t, at + 1).equals("at")) {
            return parseAtom(t, at + 2, strict);
        }
        if (w0.equals("location") && (word(t, at + 1).equals("of") || word(t, at + 1).equals("at") || word(t, at + 1).equals("("))) {
            return parseAtom(t, at, strict);
        }
        return null;
    }

    private static String normalizeLoopWord(String w) {
        String s = (w.length() > 2 && w.startsWith("%") && w.endsWith("%")) ? w.substring(1, w.length() - 1) : w;
        if (s.startsWith("loop_") || (s.startsWith("loop-") && s.indexOf('_') >= 0)) {
            return s.replace('_', '-');
        }
        return s;
    }

    /**
     * Разбирает пресеты относительной локации по взгляду:
     * {@code [location | eye location] in front of <цель|сущность|локация> [distance|by <N> [blocks]]}
     * {@code [location | eye location] behind <цель|сущность|локация> [distance|by <N> [blocks]]}.
     */
    private static Parsed tryParseRelativeFront(List<Token> t, int i, boolean strict) throws ParseException {
        int cur = i;
        boolean eyeLevel = false;
        String w0 = word(t, cur);
        if ((w0.equals("eye") || w0.equals("head")) && word(t, cur + 1).equals("location")) {
            eyeLevel = true;
            cur += 2;
        } else if (w0.equals("location")) {
            cur += 1;
        }
        boolean behind;
        if (word(t, cur).equals("in") && word(t, cur + 1).equals("front") && word(t, cur + 2).equals("of")) {
            behind = false;
            cur += 3;
        } else if (word(t, cur).equals("behind")) {
            behind = true;
            cur += 1;
        } else {
            return null;
        }
        if (cur >= t.size()) {
            throw new ParseException("expected a target or location after '" + (behind ? "behind" : "in front of") + "'",
                    "ожидается цель или локация после '" + (behind ? "behind" : "in front of") + "'");
        }
        EntityTarget entTarget = null;
        Expression baseLoc = null;
        String cw = word(t, cur);
        boolean explicitLoc = cw.equals("location") || cw.equals("eye") || cw.equals("head")
                || cw.equals("event-location") || cw.equals("event-block") || cw.equals("loop-block")
                || cw.equals("loop-location") || (cw.equals("targeted") && (word(t, cur + 1).equals("block") || word(t, cur + 1).equals("location")));
        if (!explicitLoc) {
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, cur);
            if (pe != null) {
                entTarget = pe.target();
                cur = pe.end();
                if (!eyeLevel && (word(t, cur).equals("eyes") || word(t, cur).equals("eye") || word(t, cur).equals("head"))) {
                    eyeLevel = true;
                    cur++;
                }
            }
        }
        if (entTarget == null) {
            Parsed baseP = parsePrimaryAtom(t, cur, strict);
            baseLoc = baseP.expression();
            cur = baseP.end();
        }
        Expression distExpr = null;
        String dw = word(t, cur);
        if (dw.equals("distance") || dw.equals("dist") || dw.equals("by")) {
            if (cur + 1 >= t.size()) {
                throw new ParseException("expected distance number after '" + dw + "'",
                        "ожидается дистанция (число) после '" + dw + "'");
            }
            Parsed dp = parsePrimaryAtom(t, cur + 1, strict);
            distExpr = dp.expression();
            cur = dp.end();
            if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) {
                cur++;
            }
        }
        return new Parsed(new Expression.RelativeFrontLocation(entTarget, baseLoc, distExpr, behind, eyeLevel), cur);
    }

    private static boolean matches(List<Token> t, int i, String[] name) {
        for (int k = 0; k < name.length; k++) {
            if (!word(t, i + k).equals(name[k])) {
                return false;
            }
        }
        return true;
    }

    private static String[] words(String... parts) {
        return parts;
    }

    private static String word(List<Token> t, int i) {
        return i < t.size() && !t.get(i).quoted() ? t.get(i).value().toLowerCase(Locale.ROOT) : "";
    }

    private static boolean isListVar(List<Token> t, int i) {
        if (i >= t.size() || t.get(i).quoted()) return false;
        String v = t.get(i).value();
        return v.length() > 4 && v.startsWith("{") && v.endsWith("::*}");
    }

    private static String stripBraces(String v) {
        return v.substring(1, v.length() - 1);
    }
}
