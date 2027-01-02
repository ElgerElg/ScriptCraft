package com.scriptcraft.script.parser;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.hud.HudEntry;
import com.scriptcraft.script.ScriptSource;
import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.script.runtime.Action;
import com.scriptcraft.script.runtime.Actions;
import com.scriptcraft.script.runtime.Condition;
import com.scriptcraft.script.runtime.Effects;
import com.scriptcraft.script.runtime.EntityTarget;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.KeyNames;
import com.scriptcraft.script.runtime.MenuNames;
import com.scriptcraft.script.runtime.HudActions;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.script.runtime.Target;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import com.scriptcraft.screen.Anchor;
import com.scriptcraft.screen.BarDirection;
import com.scriptcraft.screen.BarElement;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.VariableListElement;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Построчный парсер Skript-подобного языка.
 *
 * Структура: блоки верхнего уровня заканчиваются двоеточием, их содержимое — с отступом (пробелы или табы).
 * <pre>
 * on join:
 *     send "Привет, %player%!" to player
 *
 * command /hello:
 *     send "Hello!" to player
 *
 * define block ruby_block:          (id: scriptcraft:ruby_block)
 *     hardness: 3
 *
 * namespace example                  (все следующие define в файле — в example:)
 * define block ruby_block:          (id: example:ruby_block)
 * define item othermod:gem:         (полный id указан явно)
 *
 * command /coins:
 *     add 1 to {coins::%player%}
 *     if {coins::%player%} >= 10:
 *         send "Богач!" to player
 *     else:
 *         send "Монет: {coins::%player%}" to player
 * </pre>
 * Ошибка в одной строке не ломает остальные: строка пропускается, ошибка попадает в список.
 * Парсер не создаёт никаких объектов Minecraft (кроме описаний), поэтому безопасно работает при запуске мода.
 */
public final class ScriptParser {
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]{1,64}");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]{1,64}");
    /** Пространства имён, которые скрипты занимать не могут. */
    private static final java.util.Set<String> RESERVED_NAMESPACES = java.util.Set.of("minecraft", "forge", "neoforge", "c");
    private static final Pattern COMMAND_HEADER = Pattern.compile("command\\s+/([a-z0-9_]{1,32})(.*)");
    private static final Pattern COMMAND_ARG = Pattern.compile("<([^>]+)>|\\[([^\\]]+)]");
    private static final Pattern LEGACY_PERMISSION = Pattern.compile("\\s*permission\\s+([0-4])\\s*");
    /** Корневые команды мода — скрипты не могут их перекрыть. */
    private static final java.util.Set<String> RESERVED_COMMANDS = java.util.Set.of("scriptcraft", "sc", "script");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static final Pattern SIZE = Pattern.compile("(\\d{1,4})x(\\d{1,4})");

    /** Строка после препроцессинга. */
    private record Line(int number, int indent, String text) {
    }

    private final Map<ScriptEvent, List<EventHandler>> events = new EnumMap<>(ScriptEvent.class);
    private final Map<String, CommandDefinition> commands = new LinkedHashMap<>();
    private final Map<String, BlockDefinition> blocks = new LinkedHashMap<>();
    private final Map<String, ItemDefinition> items = new LinkedHashMap<>();
    private final Map<String, EntityDefinition> entities = new LinkedHashMap<>();
    private final Map<String, TabDefinition> tabs = new LinkedHashMap<>();
    private final Map<String, SkinDefinition> skins = new LinkedHashMap<>();
    private final Map<String, RecipeDefinition> recipes = new LinkedHashMap<>();
    private final Map<String, AttributeDefinition> attributes = new LinkedHashMap<>();
    private final Map<String, RegionDefinition> regions = new LinkedHashMap<>();
    private final Map<String, LootTableDefinition> loots = new LinkedHashMap<>();
    private final Map<String, ParticleDefinition> particles = new LinkedHashMap<>();
    private final Map<String, PatrolDefinition> patrols = new LinkedHashMap<>();
    private final Map<String, AiProfileDefinition> aiProfiles = new LinkedHashMap<>();
    private final Map<String, KeybindDefinition> keybinds = new LinkedHashMap<>();
    private final List<PeriodHandler> periods = new ArrayList<>();
    private final Map<String, FunctionDefinition> functions = new LinkedHashMap<>();
    private final List<String> errors = new ArrayList<>();
    /** Параметры функции, пока разбирается её тело. Пусто вне функции. */
    private static final ThreadLocal<Map<String, FuncType>> LOCALS = new ThreadLocal<>();
    private String currentFile = "?";
    /** Текущее пространство имён для define (сбрасывается на scriptcraft в начале каждого файла). */
    private String currentNamespace = ScriptCraft.MODID;
    /** Текущая вкладка креатива по умолчанию для define в этом файле (null = вкладка ScriptCraft). */
    @Nullable
    private String currentTab = null;
    /** Заготовки файла: {@name} подставляется в текст до разбора строк. */
    private final Map<String, String> options = new LinkedHashMap<>();
    private static final Pattern OPTION_REF = Pattern.compile("\\{@([A-Za-z0-9_-]+)}");

    public ParseResult parse(List<ScriptSource> sources) {
        for (ScriptSource source : sources) {
            currentFile = source.fileName();
            currentNamespace = ScriptCraft.MODID;
            currentTab = null;
            try {
                parseFile(preprocess(source.lines()));
            } catch (RuntimeException e) {
                errors.add(currentFile + ":1: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        }
        return new ParseResult(events, commands, List.copyOf(blocks.values()), List.copyOf(items.values()),
                Map.copyOf(entities), Map.copyOf(tabs), Map.copyOf(skins), List.copyOf(recipes.values()),
                List.copyOf(regions.values()), List.copyOf(loots.values()),
                List.copyOf(particles.values()),
                java.util.Collections.unmodifiableMap(new LinkedHashMap<>(attributes)),
                List.copyOf(patrols.values()),
                List.copyOf(aiProfiles.values()),
                java.util.Collections.unmodifiableMap(new LinkedHashMap<>(keybinds)),
                List.copyOf(periods), Map.copyOf(functions), List.copyOf(errors));
    }

    /**
     * Разбор ОДНОЙ строки-эффекта для эффект-команд в чате (?heal player).
     * Блоки (if, open screen с элементами) здесь не поддерживаются.
     */
    public static Action parseEffectLine(String text) throws ParseException {
        String stripped = text.strip();
        if (stripped.isEmpty()) {
            throw new ParseException("пустая эффект-команда");
        }
        if (stripped.endsWith(":")) {
            throw new ParseException("блоки (if/open screen) в эффект-командах не поддерживаются");
        }
        return new ScriptParser().parseAction(new Line(1, 0, stripped), List.of());
    }

    // ------------------------------------------------------------------ структура файла

    private List<Line> preprocess(List<String> raw) {
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            String s = raw.get(i);
            if (i == 0 && s.startsWith("\uFEFF")) {
                s = s.substring(1); // BOM от Блокнота Windows
            }
            String stripped = s.strip();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                continue; // пустые строки и комментарии
            }
            int indent = 0;
            for (int j = 0; j < s.length(); j++) {
                char c = s.charAt(j);
                if (c == ' ') {
                    indent++;
                } else if (c == '\t') {
                    indent += 4;
                } else {
                    break;
                }
            }
            lines.add(new Line(i + 1, indent, stripped));
        }
        return lines;
    }

    /** Индекс первой строки после блока, начинающегося в {@code start} (у которой отступ <= отступа заголовка). */
    private static int blockEnd(List<Line> lines, int start) {
        int indent = lines.get(start).indent();
        int i = start + 1;
        while (i < lines.size() && lines.get(i).indent() > indent) {
            i++;
        }
        return i;
    }

    private void parseFile(List<Line> lines) {
        options.clear();
        collectOptions(lines);
        settleOptions();
        List<Line> expanded = new ArrayList<>(lines.size());
        for (Line line : lines) {
            expanded.add(new Line(line.number(), line.indent(), applyOptions(line.text(), line, true)));
        }
        lines = expanded;
        int i = 0;
        while (i < lines.size()) {
            Line line = lines.get(i);
            int end = blockEnd(lines, i);
            String lowerText = line.text().toLowerCase(Locale.ROOT);
            if (line.indent() == 0 && (lowerText.startsWith("namespace ") || lowerText.startsWith("modid "))) {
                // "namespace example", "namespace example:" или "modid example:" — двоеточие не обязательно.
                String ns = lowerText.substring(lowerText.indexOf(' ') + 1).strip();
                if (ns.endsWith(":")) {
                    ns = ns.substring(0, ns.length() - 1).strip();
                }
                String problem = namespaceProblem(ns);
                if (problem != null) {
                    error(line, problem);
                } else {
                    currentNamespace = ns;
                }
                if (end > i + 1) {
                    error(lines.get(i + 1), "у 'namespace' не бывает вложенных строк: пишите define без отступа ниже");
                }
                i = end;
                continue;
            }
            if (line.indent() == 0 && (lowerText.startsWith("tab ") || lowerText.startsWith("creative_tab "))) {
                String rawTab = line.text().substring(line.text().indexOf(' ') + 1).strip();
                if (rawTab.endsWith(":")) {
                    rawTab = rawTab.substring(0, rawTab.length() - 1).strip();
                }
                if ((rawTab.startsWith("\"") && rawTab.endsWith("\"")) || (rawTab.startsWith("'") && rawTab.endsWith("'"))) {
                    rawTab = rawTab.substring(1, rawTab.length() - 1).strip();
                }
                currentTab = resolveAndEnsureTab(currentNamespace, rawTab);
                if (end > i + 1) {
                    error(lines.get(i + 1), "у директивы 'tab' не бывает вложенных строк: свойства вкладки задаются через 'define tab <id>:'");
                }
                i = end;
                continue;
            }
            boolean functionHeader = lowerText.startsWith("function ") && lowerText.contains("(");
            if (line.indent() != 0) {
                error(line,
                        "unexpected indent on '" + shortSnippet(line.text()) + "' — top-level blocks (on/command/define/every/function) must start at column 0 without leading spaces/tabs",
                        "неожиданный отступ у строки '" + shortSnippet(line.text()) + "' — блоки верхнего уровня (on/command/define/every/function) должны начинаться без отступа, либо строка оторвана от блока выше");
            } else if (!line.text().endsWith(":") && !functionHeader) {
                error(line,
                        "expected a block header ending with ':' (found '" + shortSnippet(line.text()) + "'; examples: on join:, command /hi:, every 5 seconds:, define block my_block:)",
                        "ожидается заголовок блока с двоеточием ':' в конце (найдено '" + shortSnippet(line.text()) + "'; примеры: on join:, command /hi:, every 5 seconds:, define block my_block:)");
            } else {
                String header = line.text().strip();
                if (header.endsWith(":")) {
                    header = header.substring(0, header.length() - 1).strip();
                }
                parseTopLevel(line, header, lines.subList(i + 1, end));
            }
            i = end;
        }
    }

    private void parseTopLevel(Line headerLine, String header, List<Line> body) {
        String lower = header.toLowerCase(Locale.ROOT);

        if (lower.equals("options")) {
            return;
        }

        if (lower.startsWith("every ")) {
            try {
                int ticks = parsePeriod(header.substring(6).strip());
                if (body.isEmpty()) {
                    error(headerLine, "у 'every' нет вложенных действий");
                } else {
                    periods.add(new PeriodHandler(currentFile, ticks, parseActions(body)));
                }
            } catch (ParseException e) {
                error(headerLine, e.getMessage());
            }
            return;
        }

        if (lower.startsWith("on ")) {
            String rawRest = header.substring(3).strip();
            String rest = rawRest.toLowerCase(Locale.ROOT);
            if (rest.startsWith("keybind release ") || rest.startsWith("release keybind ")) {
                String tail = rawRest.substring(16).strip();
                parseKeyed(headerLine, ScriptEvent.KEYBIND_RELEASE, keybindEventFilter(headerLine, tail), body);
                return;
            }
            if (rest.startsWith("keybind hold ") || rest.startsWith("hold keybind ")) {
                String tail = rawRest.substring(13).strip();
                parseKeyed(headerLine, ScriptEvent.KEYBIND_HOLD, keybindEventFilter(headerLine, tail), body);
                return;
            }
            if (rest.startsWith("keybind press ") || rest.startsWith("press keybind ")) {
                String tail = rawRest.substring(14).strip();
                parseKeyed(headerLine, ScriptEvent.KEYBIND_PRESS, keybindEventFilter(headerLine, tail), body);
                return;
            }
            if (rest.equals("any keybind") || rest.startsWith("any keybind ")) {
                String tail = "any" + rawRest.substring(11);
                parseKeyed(headerLine, ScriptEvent.KEYBIND_PRESS, keybindEventFilter(headerLine, tail), body);
                return;
            }
            if (rest.equals("keybind") || rest.startsWith("keybind ")) {
                String tail = rest.equals("keybind") ? "any" : rawRest.substring(8).strip();
                parseKeyed(headerLine, ScriptEvent.KEYBIND_PRESS, keybindEventFilter(headerLine, tail), body);
                return;
            }
            if (rest.startsWith("key release ") || rest.startsWith("release key ")) {
                String tail = rawRest.substring(12).strip();
                parseKeyed(headerLine, ScriptEvent.KEY_RELEASE, keyFilter(headerLine, tail), body);
                return;
            }
            if (rest.startsWith("key hold ") || rest.startsWith("hold key ")) {
                String tail = rawRest.substring(9).strip();
                parseKeyed(headerLine, ScriptEvent.KEY_HOLD, keyFilter(headerLine, tail), body);
                return;
            }
            if (rest.startsWith("any key")) {
                String tail = "any" + rawRest.substring(7);
                parseKeyed(headerLine, ScriptEvent.KEY, keyFilter(headerLine, tail), body);
                return;
            }
            if (rest.startsWith("key ")) {
                parseKeyed(headerLine, ScriptEvent.KEY, keyFilter(headerLine, rawRest.substring(4).strip()), body);
                return;
            }
            if (rest.startsWith("screen open") || rest.startsWith("open screen")
                    || rest.startsWith("gui open") || rest.startsWith("open gui")) {
                parseKeyed(headerLine, ScriptEvent.SCREEN_OPEN, screenEventFilter(headerLine, rawRest), body);
                return;
            }
            if (rest.startsWith("screen close") || rest.startsWith("close screen")
                    || rest.startsWith("gui close") || rest.startsWith("close gui")) {
                parseKeyed(headerLine, ScriptEvent.SCREEN_CLOSE, screenEventFilter(headerLine, rawRest), body);
                return;
            }
            if (rest.equals("gui change") || rest.startsWith("gui change ")
                    || rest.equals("screen change") || rest.startsWith("screen change ")
                    || rest.equals("gui input") || rest.startsWith("gui input ")
                    || rest.equals("input") || rest.startsWith("input ")
                    || rest.equals("slider") || rest.startsWith("slider ")
                    || rest.equals("toggle") || rest.startsWith("toggle ")) {
                parseKeyed(headerLine, ScriptEvent.GUI_CHANGE, guiChangeFilter(headerLine, rawRest), body);
                return;
            }
            if (rest.equals("gui drag start") || rest.startsWith("gui drag start ")
                    || rest.equals("screen drag start") || rest.startsWith("screen drag start ")
                    || rest.equals("drag start") || rest.startsWith("drag start ")
                    || rest.equals("start drag") || rest.startsWith("start drag ")
                    || rest.equals("gui start drag") || rest.startsWith("gui start drag ")) {
                parseKeyed(headerLine, ScriptEvent.GUI_DRAG_START, guiDragFilter(rawRest), body);
                return;
            }
            if (rest.equals("gui drag end") || rest.startsWith("gui drag end ")
                    || rest.equals("screen drag end") || rest.startsWith("screen drag end ")
                    || rest.equals("drag end") || rest.startsWith("drag end ")
                    || rest.equals("gui drop") || rest.startsWith("gui drop ")
                    || rest.equals("screen drop") || rest.startsWith("screen drop ")
                    || rest.equals("drop gui") || rest.startsWith("drop gui ")) {
                parseKeyed(headerLine, ScriptEvent.GUI_DRAG_END, guiDragFilter(rawRest), body);
                return;
            }
            if (rest.equals("gui drag") || rest.startsWith("gui drag ")
                    || rest.equals("screen drag") || rest.startsWith("screen drag ")
                    || rest.equals("gui dragging") || rest.startsWith("gui dragging ")
                    || rest.equals("screen dragging") || rest.startsWith("screen dragging ")
                    || rest.equals("drag") || rest.startsWith("drag ")) {
                parseKeyed(headerLine, ScriptEvent.GUI_DRAG, guiDragFilter(rawRest), body);
                return;
            }
            if (rest.startsWith("open ")) {
                parseKeyed(headerLine, ScriptEvent.OPEN, menuFilter(headerLine, rest.substring(5).strip()), body);
                return;
            }
            if (rest.equals("tab open") || rest.equals("tab list open") || rest.equals("player list open")) {
                parseKeyed(headerLine, ScriptEvent.OPEN, "tab", body);
                return;
            }
            if (rest.equals("close tab") || rest.equals("tab close") || rest.equals("tab list close")
                    || rest.equals("close tab list") || rest.equals("close player list") || rest.equals("player list close")) {
                parseKeyed(headerLine, ScriptEvent.CLOSE, "tab", body);
                return;
            }
            if (rest.startsWith("close ")) {
                parseKeyed(headerLine, ScriptEvent.CLOSE, menuFilter(headerLine, rest.substring(6).strip()), body);
                return;
            }
            if (rest.equals("npc click") || rest.startsWith("npc click ")
                    || rest.equals("click npc") || rest.startsWith("click npc ")
                    || rest.equals("right click npc") || rest.startsWith("right click npc ")) {
                parseKeyed(headerLine, ScriptEvent.NPC_CLICK, npcEventFilter(headerLine, rawRest), body);
                return;
            }
            if (rest.equals("npc attack") || rest.startsWith("npc attack ")
                    || rest.equals("attack npc") || rest.startsWith("attack npc ")
                    || rest.equals("hit npc") || rest.startsWith("hit npc ")) {
                parseKeyed(headerLine, ScriptEvent.NPC_ATTACK, npcEventFilter(headerLine, rawRest), body);
                return;
            }
            if (rest.equals("enter region") || rest.startsWith("enter region ")
                    || rest.equals("region enter") || rest.startsWith("region enter ")
                    || rest.equals("player enter region") || rest.startsWith("player enter region ")
                    || rest.equals("enter zone") || rest.startsWith("enter zone ")) {
                parseKeyed(headerLine, ScriptEvent.REGION_ENTER, regionEventFilter(rawRest), body);
                return;
            }
            if (rest.equals("leave region") || rest.startsWith("leave region ")
                    || rest.equals("region leave") || rest.startsWith("region leave ")
                    || rest.equals("player leave region") || rest.startsWith("player leave region ")
                    || rest.equals("exit region") || rest.startsWith("exit region ")
                    || rest.equals("leave zone") || rest.startsWith("leave zone ")) {
                parseKeyed(headerLine, ScriptEvent.REGION_LEAVE, regionEventFilter(rawRest), body);
                return;
            }
            if (rest.equals("tab complete") || rest.startsWith("tab complete ")
                    || rest.equals("tab completion") || rest.startsWith("tab completion ")
                    || rest.equals("command tab complete") || rest.startsWith("command tab complete ")) {
                parseKeyed(headerLine, ScriptEvent.TAB_COMPLETE, tabCompleteFilter(headerLine, rawRest), body);
                return;
            }
            if (rest.equals("start using") || rest.startsWith("start using ")
                    || rest.equals("begin using") || rest.startsWith("begin using ")
                    || rest.equals("hold start") || rest.startsWith("hold start ")
                    || rest.equals("item use start") || rest.startsWith("item use start ")) {
                parseKeyed(headerLine, ScriptEvent.ITEM_USE_START, itemUseFilter(rawRest), body);
                return;
            }
            if (rest.equals("using") || rest.startsWith("using ")
                    || rest.equals("hold tick") || rest.startsWith("hold tick ")
                    || rest.equals("holding item") || rest.startsWith("holding item ")
                    || rest.equals("item use tick") || rest.startsWith("item use tick ")) {
                parseKeyed(headerLine, ScriptEvent.ITEM_USE_TICK, itemUseFilter(rawRest), body);
                return;
            }
            if (rest.equals("right click block") || rest.equals("rightclick block")) {
                parseKeyed(headerLine, ScriptEvent.RIGHT_CLICK, "block", body);
                return;
            }
            if (rest.equals("right click air") || rest.equals("rightclick air")) {
                parseKeyed(headerLine, ScriptEvent.RIGHT_CLICK, "air", body);
                return;
            }
            if (rest.equals("right click entity") || rest.equals("rightclick entity")) {
                parseKeyed(headerLine, ScriptEvent.RIGHT_CLICK, "entity", body);
                return;
            }
            if (rest.startsWith("right click with ") || rest.startsWith("rightclick with ")
                    || rest.startsWith("right click holding ") || rest.startsWith("rightclick holding ")) {
                String tail = rawRest.replaceFirst("(?i)^right\\s*click\\s+(?:with|holding)\\s+", "").strip();
                if (tail.startsWith("\"") && tail.endsWith("\"") && tail.length() >= 2) {
                    tail = tail.substring(1, tail.length() - 1).strip();
                }
                parseKeyed(headerLine, ScriptEvent.RIGHT_CLICK, "item:" + tail.toLowerCase(Locale.ROOT), body);
                return;
            }
            if (rest.startsWith("right click on ") || rest.startsWith("rightclick on ")) {
                String tail = rawRest.replaceFirst("(?i)^right\\s*click\\s+on\\s+", "").strip();
                if (tail.startsWith("\"") && tail.endsWith("\"") && tail.length() >= 2) {
                    tail = tail.substring(1, tail.length() - 1).strip();
                }
                parseKeyed(headerLine, ScriptEvent.RIGHT_CLICK, "on:" + tail.toLowerCase(Locale.ROOT), body);
                return;
            }
            if (rest.equals("left click block") || rest.equals("leftclick block")) {
                parseKeyed(headerLine, ScriptEvent.LEFT_CLICK, "block", body);
                return;
            }
            if (rest.equals("left click air") || rest.equals("leftclick air")) {
                parseKeyed(headerLine, ScriptEvent.LEFT_CLICK, "air", body);
                return;
            }
            if (rest.equals("player damage") || rest.equals("player hurt")) {
                parseKeyed(headerLine, ScriptEvent.DAMAGE, "player", body);
                return;
            }
            if (rest.startsWith("damage of ") || rest.startsWith("hurt of ") || rest.startsWith("entity damage of ")
                    || rest.equals("damage by player") || rest.equals("hurt by player")) {
                parseKeyed(headerLine, ScriptEvent.DAMAGE, damageEventFilter(rawRest), body);
                return;
            }
            if (rest.equals("world screen click") || rest.startsWith("world screen click ")
                    || rest.equals("click world screen") || rest.startsWith("click world screen ")
                    || rest.equals("world screen interact") || rest.startsWith("world screen interact ")
                    || rest.equals("3d screen click") || rest.startsWith("3d screen click ")) {
                parseKeyed(headerLine, ScriptEvent.WORLD_SCREEN_CLICK, worldScreenEventFilter(rawRest), body);
                return;
            }
            if (rest.equals("steer") || rest.startsWith("steer ")
                    || rest.equals("vehicle steer") || rest.startsWith("vehicle steer ")
                    || rest.equals("player steer") || rest.startsWith("player steer ")
                    || rest.equals("drive") || rest.startsWith("drive ")) {
                parseKeyed(headerLine, ScriptEvent.STEER, vehicleEventFilter(rawRest), body);
                return;
            }
            if (rest.equals("mount") || rest.startsWith("mount ")
                    || rest.equals("player mount") || rest.startsWith("player mount ")
                    || rest.equals("enter vehicle") || rest.startsWith("enter vehicle ")
                    || rest.equals("ride") || rest.startsWith("ride ")) {
                parseKeyed(headerLine, ScriptEvent.MOUNT, vehicleEventFilter(rawRest), body);
                return;
            }
            if (rest.equals("dismount") || rest.startsWith("dismount ")
                    || rest.equals("player dismount") || rest.startsWith("player dismount ")
                    || rest.equals("exit vehicle") || rest.startsWith("exit vehicle ")
                    || rest.equals("leave vehicle") || rest.startsWith("leave vehicle ")) {
                parseKeyed(headerLine, ScriptEvent.DISMOUNT, vehicleEventFilter(rawRest), body);
                return;
            }
            if (rest.equals("stop using") || rest.startsWith("stop using ")
                    || rest.equals("release using") || rest.startsWith("release using ")
                    || rest.equals("hold stop") || rest.startsWith("hold stop ")
                    || rest.equals("hold release") || rest.startsWith("hold release ")
                    || rest.equals("item use stop") || rest.startsWith("item use stop ")) {
                parseKeyed(headerLine, ScriptEvent.ITEM_USE_STOP, itemUseFilter(rawRest), body);
                return;
            }
            if (tryParseAnimationEventHeader(headerLine, rawRest, rest, body)) {
                return;
            }
            if (tryParseAiEventHeader(headerLine, rawRest, rest, body)) {
                return;
            }
            if (tryParseLookEventHeader(headerLine, rawRest, rest, body)) {
                return;
            }
            // "on join:", "on load:", несколько событий — "on join or load:" (одно тело на все).
            // Сначала проверяем целое имя события (например, "move or turning around"), чтобы не разбить его по "or".
            List<ScriptEvent> list = new ArrayList<>();
            ScriptEvent wholeEvent = ScriptEvent.byName(lower.substring(3));
            if (wholeEvent != null) {
                list.add(wholeEvent);
            } else {
                for (String part : lower.substring(3).split("\\s+or\\s+")) {
                    ScriptEvent event = ScriptEvent.byName(part);
                    if (event == null) {
                        error(headerLine, "неизвестное событие: " + part.strip()
                                + " (join, quit, death, respawn, chat, break, place, right click, left click, drop, pickup, receive, damage, move, turning around, move or turning around, first join, world change, gamemode change, load, unload, key <клавиша>, open <меню>)");
                        return;
                    }
                    if (list.contains(event)) {
                        error(headerLine, "событие '" + event.scriptName() + "' указано дважды");
                        return;
                    }
                    list.add(event);
                }
            }
            // load/unload вместе с событием игрока (join/quit) выполняются для КАЖДОГО игрока онлайн:
            // "on join or load:" = при входе игрока + сразу всем, кто уже на сервере, когда скрипт загрузился.
            boolean withPlayerEvent = list.stream().anyMatch(ScriptEvent::playerEvent);
            List<Action> actions = parseActions(body);
            for (ScriptEvent event : list) {
                events.computeIfAbsent(event, e -> new ArrayList<>())
                        .add(new EventHandler(currentFile, actions, !event.playerEvent() && withPlayerEvent, null));
            }
            return;
        }

        Matcher cmd = COMMAND_HEADER.matcher(lower);
        if (cmd.matches()) {
            parseCommand(headerLine, cmd.group(1), cmd.group(2), body);
            return;
        }

        if (lower.startsWith("define tab ") || lower.startsWith("define creative_tab ")) {
            int pfx = lower.startsWith("define creative_tab ") ? 20 : 11;
            String raw = lower.substring(pfx).strip();
            String ns = currentNamespace;
            String path = raw;
            int colon = raw.indexOf(':');
            if (colon >= 0) {
                ns = raw.substring(0, colon).strip();
                path = raw.substring(colon + 1).strip();
                String problem = namespaceProblem(ns);
                if (problem != null) {
                    error(headerLine, problem);
                    return;
                }
            }
            if (!ID.matcher(path).matches()) {
                error(headerLine, "некорректный id вкладки '" + path + "' (только строчные a-z, 0-9, _ . -)");
                return;
            }
            String id = ns + ":" + path;
            Map<String, String> props = parseProperties(body);
            String title = props.getOrDefault("name", props.get("title"));
            String icon = props.get("icon");
            if (icon != null && !icon.isBlank()) {
                String ic = icon.strip().toLowerCase(Locale.ROOT);
                icon = ic.contains(":") ? ic : (ns + ":" + ic);
            }
            boolean searchBar = boolProp(props, "search") || boolProp(props, "searchable");
            tabs.put(id, new TabDefinition(id, title, icon, searchBar));
            return;
        }

        if (lower.startsWith("define skin ")) {
            String raw = lower.substring(12).strip();
            String ns = currentNamespace;
            String path = raw;
            int colon = raw.indexOf(':');
            if (colon >= 0) {
                ns = raw.substring(0, colon).strip();
                path = raw.substring(colon + 1).strip();
                String problem = namespaceProblem(ns);
                if (problem != null) {
                    error(headerLine, problem);
                    return;
                }
            }
            if (!ID.matcher(path).matches()) {
                error(headerLine, "некорректный id скина '" + path + "' (только строчные a-z, 0-9, _ . -)");
                return;
            }
            String id = ns + ":" + path;
            if (skins.containsKey(id)) {
                error(headerLine, "скин '" + id + "' уже объявлен");
                return;
            }
            Map<String, String> props = parseProperties(body);
            try {
                String src = props.getOrDefault("texture",
                        props.getOrDefault("source",
                                props.getOrDefault("url",
                                        props.getOrDefault("nick",
                                                props.getOrDefault("file", props.getOrDefault("skin", ""))))));
                String model = SkinDefinition.normalizeModel(props.getOrDefault("model", props.get("style")));
                boolean translucent = !props.containsKey("translucent") || boolProp(props, "translucent");
                if (props.containsKey("alpha") && !props.containsKey("translucent")) {
                    translucent = boolProp(props, "alpha");
                }
                String glow = props.getOrDefault("glow", props.getOrDefault("glow_texture", props.getOrDefault("emissive", "")));
                String cape = props.getOrDefault("cape", props.getOrDefault("cloak", props.getOrDefault("elytra", "")));
                String layersRaw = props.getOrDefault("layers", props.getOrDefault("layer", props.getOrDefault("outfits", "")));
                List<String> layerList = com.scriptcraft.skin.PlayerSkinData.parseLayersSpec(layersRaw);
                int fps = Math.max(0, Math.min(60, (int) floatProp(props, "fps", 0f)));
                skins.put(id, new SkinDefinition(id, props.getOrDefault("name", ""), src, model, translucent, glow, cape, layerList, fps));
            } catch (NumberFormatException e) {
                error(headerLine, "неверное число в свойствах define skin: " + e.getMessage());
            }
            return;
        }

        if (lower.startsWith("define recipe ")) {
            parseDefineRecipe(headerLine, lower.substring(14).strip(), body);
            return;
        }
        if (lower.startsWith("define keybind ") || lower.startsWith("define key ")) {
            int pfx = lower.startsWith("define keybind ") ? 15 : 11;
            String rawId = header.substring(pfx).strip();
            Map<String, String> props = new LinkedHashMap<>();
            for (Line line : body) {
                String[] pair = line.text().split(":", 2);
                String key = pair[0].strip().toLowerCase(Locale.ROOT);
                if (pair.length != 2 || !KeybindDefinition.KEYS.contains(key)) {
                    error(line, "неизвестное свойство define keybind: " + key + " (доступны: name, category, default, in_gui)");
                    continue;
                }
                String value = pair[1].strip();
                if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
                        || (value.startsWith("'") && value.endsWith("'")))) {
                    value = value.substring(1, value.length() - 1);
                }
                if (props.putIfAbsent(key, value) != null) {
                    error(line, "повтор свойства: " + key);
                }
            }
            try {
                KeybindDefinition def = KeybindDefinition.parse(rawId, props);
                if (keybinds.putIfAbsent(def.id(), def) != null) {
                    error(headerLine, "повтор define keybind: " + def.id());
                }
            } catch (IllegalArgumentException e) {
                error(headerLine, e.getMessage());
            }
            return;
        }
        if (lower.startsWith("define attribute ")) {
            String id = lower.substring(17).strip();
            Map<String, String> props = new LinkedHashMap<>();
            for (Line line : body) {
                String[] pair = line.text().split(":", 2);
                String key = pair[0].strip().toLowerCase(Locale.ROOT);
                if (pair.length != 2 || !AttributeDefinition.KEYS.contains(key)) {
                    error(line, "неизвестное свойство define attribute: " + key);
                    continue;
                }
                String value = pair[1].strip().toLowerCase(Locale.ROOT);
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\""))
                    value = value.substring(1, value.length() - 1);
                if (props.putIfAbsent(key, value) != null) error(line, "повтор свойства: " + key);
            }
            try {
                if (attributes.putIfAbsent(id, AttributeDefinition.parse(id, props)) != null)
                    error(headerLine, "повтор define attribute: " + id);
            } catch (IllegalArgumentException e) {
                error(headerLine, e.getMessage());
            }
            return;
        }
        if (lower.startsWith("define region ") || lower.startsWith("define zone ")) {
            int pfx = lower.startsWith("define region ") ? 14 : 12;
            parseDefineRegion(headerLine, lower.substring(pfx).strip(), body);
            return;
        }
        if (lower.startsWith("define loot ")) {
            parseDefineLoot(headerLine, lower.substring(12).strip(), body);
            return;
        }
        if (lower.startsWith("define particle ") || lower.startsWith("define vfx ") || lower.startsWith("define fx ")) {
            int pfx = lower.startsWith("define particle ") ? 16 : (lower.startsWith("define vfx ") ? 11 : 10);
            parseDefineParticle(headerLine, lower.substring(pfx).strip(), body);
            return;
        }
        if (lower.startsWith("define patrol ")) {
            parseDefinePatrol(headerLine, header.substring(14).strip(), body);
            return;
        }
        if (lower.startsWith("define ai ")) {
            parseDefineAi(headerLine, header.substring(10).strip(), body);
            return;
        }

        if (lower.startsWith("define entity ") || lower.startsWith("define mob ") || lower.startsWith("define boss ")) {
            int pfx = lower.startsWith("define entity ") ? 14 : 12;
            String raw = lower.substring(pfx).strip();
            String ns = currentNamespace;
            String path = raw;
            int colon = raw.indexOf(':');
            if (colon >= 0) {
                ns = raw.substring(0, colon).strip();
                path = raw.substring(colon + 1).strip();
                String problem = namespaceProblem(ns);
                if (problem != null) {
                    error(headerLine, problem);
                    return;
                }
            }
            if (!ID.matcher(path).matches()) {
                error(headerLine, "некорректный id сущности '" + path + "' (только строчные a-z, 0-9, _ . -)");
                return;
            }
            String id = ns + ":" + path;
            if (entities.containsKey(id)) {
                error(headerLine, "сущность '" + id + "' уже объявлена");
                return;
            }
            Map<String, String> props = parseProperties(body);
            try {
                String ai = EntityDefinition.parseAi(props.get("ai"));
                if (ai == null) {
                    error(headerLine, "ai: ожидается hostile, passive, turret, vehicle или none");
                    return;
                }
                float w = floatProp(props, "width", 0.8f);
                float h = floatProp(props, "height", 1.9f);
                String hb = props.get("hitbox");
                if (hb != null && hb.contains("x")) {
                    String[] wh = hb.toLowerCase(Locale.ROOT).split("x", 2);
                    w = Float.parseFloat(wh[0].strip());
                    h = Float.parseFloat(wh[1].strip());
                }
                float defRange = EntityDefinition.AI_TURRET.equals(ai) ? 12.0f : 2.5f;
                Map<String, String> pBones = new LinkedHashMap<>();
                String pbRaw = props.getOrDefault("particle_bone", props.get("particles"));
                if (pbRaw != null && !pbRaw.isBlank()) {
                    for (String pair : pbRaw.split("[;,]")) {
                        int eq = pair.indexOf('=');
                        if (eq > 0) {
                            pBones.put(pair.substring(0, eq).strip(), pair.substring(eq + 1).strip());
                        }
                    }
                }
                boolean glow = !props.containsKey("glow") || boolProp(props, "glow");
                boolean nametag = props.containsKey("nametag") ? boolProp(props, "nametag") : props.containsKey("name");
                boolean pushable = props.containsKey("pushable") ? boolProp(props, "pushable")
                        : (!EntityDefinition.AI_TURRET.equals(ai) && !EntityDefinition.AI_NONE.equals(ai) && !EntityDefinition.AI_VEHICLE.equals(ai));
                boolean gravity = !props.containsKey("gravity") || boolProp(props, "gravity");
                float mountY = floatProp(props, "mount_y", floatProp(props, "seat_y", floatProp(props, "rider_y", Float.NaN)));
                List<EntityDefinition.SeatDef> seatList = EntityDefinition.decodeSeats(props.get("seats"));
                String vehType = EntityDefinition.normalizeVehicleType(props.getOrDefault("vehicle_type", props.get("vehicle")));
                float maxSpd = floatProp(props, "max_speed", 0.45f);
                float revSpd = floatProp(props, "reverse_speed", 0.25f);
                float accel = floatProp(props, "acceleration", floatProp(props, "accel", 0.16f));
                float brake = floatProp(props, "braking", floatProp(props, "brake", 0.28f));
                float turnSpd = floatProp(props, "turn_speed", 4.5f);
                float stepH = floatProp(props, "step_height", 1.0f);
                boolean waterFloat = props.containsKey("water_float") ? boolProp(props, "water_float")
                        : (EntityDefinition.VEHICLE_BOAT.equals(vehType) || EntityDefinition.VEHICLE_HOVER.equals(vehType));
                entities.put(id, new EntityDefinition(
                        id, props.get("name"), ai,
                        props.get("model"), props.get("texture"),
                        props.getOrDefault("animation", props.get("animations")),
                        props.getOrDefault("idle_animation", props.getOrDefault("idle", "idle")),
                        props.getOrDefault("walk_animation", props.getOrDefault("walk", "walk")),
                        props.getOrDefault("attack_animation", props.getOrDefault("attack", "attack")),
                        props.getOrDefault("death_animation", props.getOrDefault("death", "death")),
                        props.getOrDefault("spawn_animation", props.get("spawn")),
                        floatProp(props, "health", floatProp(props, "hp", 20f)),
                        floatProp(props, "speed", 0.25f),
                        floatProp(props, "damage", 4.0f),
                        floatProp(props, "attack_range", floatProp(props, "range", defRange)),
                        floatProp(props, "follow_range", 24.0f),
                        w, h, floatProp(props, "scale", 1.0f),
                        glow, nametag, pushable, boolProp(props, "invulnerable"), gravity, pBones, mountY,
                        seatList, vehType, maxSpd, revSpd, accel, brake, turnSpd, stepH, waterFloat));

                // Авто-создание яйца призыва для define entity (spawn_egg: true | "#RRGGBB #RRGGBB")
                String eggSpec = props.getOrDefault("spawn_egg", props.get("egg"));
                if (eggSpec != null && !eggSpec.isBlank() && !"false".equalsIgnoreCase(eggSpec.strip()) && !"none".equalsIgnoreCase(eggSpec.strip())) {
                    int[] eggCols = parseTwoHexColors(eggSpec, 0x1E293B, 0x38BDF8);
                    String customEggId = props.get("spawn_egg_id");
                    String eggId;
                    if (customEggId != null && !customEggId.isBlank()) {
                        String ce = customEggId.strip().toLowerCase(Locale.ROOT);
                        eggId = ce.contains(":") ? ce : (ns + ":" + ce);
                    } else {
                        eggId = ns + ":" + path + "_spawn_egg";
                    }
                    if (!blocks.containsKey(eggId) && !items.containsKey(eggId)) {
                        String eggName = props.get("spawn_egg_name");
                        if (eggName == null || eggName.isBlank()) {
                            String baseEntName = props.get("name");
                            eggName = (baseEntName != null && !baseEntName.isBlank())
                                    ? (baseEntName + " &7(Яйцо призыва)")
                                    : null;
                        }
                        String eggTabRaw = props.getOrDefault("spawn_egg_tab", props.getOrDefault("tab", props.get("creative_tab")));
                        String eggTab = eggTabRaw != null ? resolveAndEnsureTab(ns, eggTabRaw) : currentTab;
                        items.put(eggId, new ItemDefinition(
                                eggId, eggName, 64, false, "common", "spawn_egg",
                                0, 0f, false, "iron", 0, 0, 0f,
                                "", "", "", "idle", 1.0f,
                                props.get("spawn_egg_lore"), false, -1f,
                                0, null, 0, 0f, null, "", false,
                                null, ItemDefinition.VIEW_ALL, null, ItemDefinition.VIEW_THIRD_PERSON,
                                null, null, id, eggCols[0], eggCols[1], eggTab));
                    }
                }
            } catch (NumberFormatException e) {
                error(headerLine, "неверное число в свойствах define entity: " + e.getMessage());
            }
            return;
        }

        if (lower.startsWith("define block ") || lower.startsWith("define item ") || lower.startsWith("define armor ")) {
            boolean isBlock = lower.startsWith("define block ");
            boolean isArmorKw = lower.startsWith("define armor ");
            // id приводится к нижнему регистру, как и раньше (Ruby_Block -> ruby_block).
            String raw = lower.substring(isBlock ? 13 : (isArmorKw ? 13 : 12)).strip();
            String ns = currentNamespace;
            String path = raw;
            int colon = raw.indexOf(':');
            if (colon >= 0) {
                ns = raw.substring(0, colon).strip();
                path = raw.substring(colon + 1).strip();
                String problem = namespaceProblem(ns);
                if (problem != null) {
                    error(headerLine, problem);
                    return;
                }
            }
            if (!ID.matcher(path).matches()) {
                error(headerLine, hasCyrillic(path)
                        ? "id '" + path + "' на кириллице невозможен: Minecraft разрешает в id только a-z, 0-9, _ . - "
                        + "(пишите транслитом, например rubinovyj_blok, а русское название задайте через name:)"
                        : "некорректный id '" + path + "' (только строчные a-z, 0-9, _ . -)");
                return;
            }
            String id = ns + ":" + path;
            if (blocks.containsKey(id) || items.containsKey(id)) {
                error(headerLine, "id '" + id + "' уже объявлен");
                return;
            }
            Map<String, String> props = parseProperties(body);
            try {
                if (isBlock) {
                    String rawShape = props.getOrDefault("shape", props.getOrDefault("form", props.get("type")));
                    String shape = BlockDefinition.parseShape(rawShape);
                    if (shape == null) {
                        error(headerLine, "shape: ожидается cube, slab, stairs, vertical_slab, pane или slope, а не '" + rawShape + "'");
                        return;
                    }
                    String facing = BlockDefinition.parseFacing(props.get("facing"));
                    if (facing == null) {
                        error(headerLine, "facing: ожидается none, horizontal или all, а не '" + props.get("facing") + "'");
                        return;
                    }
                    String render = BlockDefinition.parseRender(props.get("render"));
                    if (render == null) {
                        error(headerLine, "render: ожидается solid, cutout или translucent, а не '" + props.get("render") + "'");
                        return;
                    }
                    Boolean full = fullProp(props.get("full"));
                    if (props.containsKey("full") && full == null) {
                        error(headerLine, "full: ожидается true или false, а не '" + props.get("full") + "'");
                        return;
                    }
                    float friction = floatProp(props, "friction", 0.6f);
                    float speed = floatProp(props, "speed", 1f);
                    float jump = floatProp(props, "jump", 1f);
                    if (friction < 0 || friction > 1 || speed < 0 || speed > 8 || jump < 0 || jump > 2) {
                        error(headerLine, "friction is 0..1, speed is 0..8, jump is 0..2",
                                "friction 0..1, speed 0..8, jump 0..2");
                        return;
                    }
                    int burn = (int) floatProp(props, "burn", boolProp(props, "flammable") ? 5 : 0);
                    int spread = (int) floatProp(props, "spread", boolProp(props, "flammable") ? 20 : 0);
                    boolean collision = !props.containsKey("collision") || boolProp(props, "collision");

                    int redstonePower = 0;
                    String rsRaw = props.getOrDefault("redstone_power", props.getOrDefault("signal", props.get("redstone")));
                    if (rsRaw != null && !rsRaw.isBlank()) {
                        if ("true".equalsIgnoreCase(rsRaw.strip())) redstonePower = 15;
                        else if (!"false".equalsIgnoreCase(rsRaw.strip())) redstonePower = Math.max(0, Math.min(15, (int) Float.parseFloat(rsRaw.strip())));
                    }
                    boolean dynamic = boolProp(props, "dynamic") || boolProp(props, "mimic") || boolProp(props, "chameleon");
                    String dynamicClick = BlockDefinition.parseDynamicClick(props.getOrDefault("dynamic_click", props.get("mimic_click")));
                    boolean dynamicFaces = !props.containsKey("dynamic_faces") && !props.containsKey("per_face")
                            && !props.containsKey("multi_face") && !props.containsKey("all_faces") && !props.containsKey("mimic_faces")
                            || boolProp(props, "dynamic_faces") || boolProp(props, "per_face")
                            || boolProp(props, "multi_face") || boolProp(props, "all_faces") || boolProp(props, "mimic_faces");
                    boolean dynamicReplace = boolProp(props, "dynamic_replace") || boolProp(props, "mimic_replace")
                            || boolProp(props, "allow_retexture") || boolProp(props, "retexture") || boolProp(props, "overwrite_texture");
                    boolean dynamicSplit = !props.containsKey("dynamic_split") && !props.containsKey("split_faces")
                            && !props.containsKey("half_faces") && !props.containsKey("face_split") && !props.containsKey("mimic_split")
                            || boolProp(props, "dynamic_split") || boolProp(props, "split_faces")
                            || boolProp(props, "half_faces") || boolProp(props, "face_split") || boolProp(props, "mimic_split");
                    String geoModel = props.getOrDefault("model", props.get("geo_model"));
                    String geoAnim = props.getOrDefault("animation", props.get("animations"));
                    String hitbox = props.getOrDefault("hitbox", props.getOrDefault("bounds", props.get("shape_box")));
                    boolean isGeoSpec = geoModel != null && !geoModel.isBlank()
                            && (geoModel.toLowerCase(Locale.ROOT).contains(".geo.json")
                                || geoModel.toLowerCase(Locale.ROOT).contains("geo/")
                                || geoModel.toLowerCase(Locale.ROOT).startsWith("geo:")
                                || (geoAnim != null && !geoAnim.isBlank()));
                    boolean explicitFalseAutoHitbox =
                            (props.containsKey("auto_hitbox") && !boolProp(props, "auto_hitbox"))
                            || (props.containsKey("geo_hitbox") && !boolProp(props, "geo_hitbox"))
                            || (props.containsKey("model_hitbox") && !boolProp(props, "model_hitbox"));
                    if ((hitbox == null || hitbox.isBlank()) && !explicitFalseAutoHitbox
                            && (BlockDefinition.SHAPE_CUBE.equals(shape)
                                || boolProp(props, "auto_hitbox") || boolProp(props, "auto_bounds")
                                || boolProp(props, "geo_hitbox") || boolProp(props, "model_hitbox"))) {
                        hitbox = "auto";
                    }
                    String baseTex = props.getOrDefault("base_texture", props.get("texture"));

                    float hardness = floatProp(props, "hardness", 1.5f);
                    float resistance = floatProp(props, "resistance", 6f);
                    String sound = props.getOrDefault("sound", "stone").toLowerCase(Locale.ROOT);
                    int light = (int) floatProp(props, "light", 0);
                    boolean reqTool = boolProp(props, "requires_tool");
                    String idleAnim = props.getOrDefault("idle_animation", props.get("idle"));
                    float geoScale = floatProp(props, "scale", 1.0f);
                    String lore = props.get("lore");
                    boolean glow = boolProp(props, "glow");
                    String tabRaw = props.getOrDefault("tab", props.get("creative_tab"));
                    String blockTab = tabRaw != null ? resolveAndEnsureTab(ns, tabRaw) : currentTab;
                    boolean roll = boolProp(props, "roll") || boolProp(props, "creative_rotate")
                            || boolProp(props, "axis_rotate") || boolProp(props, "turnable") || boolProp(props, "allow_roll");
                    int invRows = Math.max(0, Math.min(6, (int) floatProp(props, "inventory",
                            floatProp(props, "rows", floatProp(props, "chest_rows", 0f)))));
                    String invTitle = props.getOrDefault("inventory_title", props.get("chest_title"));
                    String lightColorRaw = props.getOrDefault("light_color",
                            props.getOrDefault("rgb_light", props.get("glow_color")));
                    int lightColor = (lightColorRaw != null && !lightColorRaw.isBlank())
                            ? (parseSingleHexColor(lightColorRaw, 0) & 0x00FFFFFF) : 0;
                    float lightRadius = floatProp(props, "light_radius", floatProp(props, "light_range", 0f));
                    float lightIntensity = floatProp(props, "light_intensity", floatProp(props, "light_strength", 1.0f));
                    boolean hitboxOnAnimate = boolProp(props, "hitbox_on_animate")
                            || boolProp(props, "animated_hitbox")
                            || boolProp(props, "dynamic_hitbox")
                            || boolProp(props, "animate_hitbox");
                    String lightBlockRaw = props.getOrDefault("block_light",
                            props.getOrDefault("light_block",
                                    props.getOrDefault("blocks_light",
                                            props.getOrDefault("block_skylight",
                                                    props.getOrDefault("skylight_block",
                                                            props.getOrDefault("opaque_light", props.get("shade_light")))))));
                    int lightBlock = BlockDefinition.parseLightBlock(lightBlockRaw);

                    BlockDefinition mainBlock = new BlockDefinition(id, props.get("name"),
                            hardness, resistance, sound, light, reqTool, facing, render, full,
                            friction, speed, jump, boolProp(props, "gravity"), collision, Math.max(0, burn), Math.max(0, spread),
                            geoModel, props.get("texture"), geoAnim, idleAnim, geoScale, lore, glow,
                            shape, redstonePower, dynamic, dynamicClick, hitbox, baseTex, blockTab, roll,
                            invRows, invTitle, lightColor, lightRadius, lightIntensity, hitboxOnAnimate, lightBlock,
                            dynamicFaces, dynamicReplace, dynamicSplit);
                    blocks.put(id, mainBlock);

                    // Единое объявление нескольких форм одного блока: forms: slab, stairs, vertical_slab, pane, slope
                    // (поддерживает и кастомные имена: forms: slab=white_slab, stairs=white_stairs)
                    String formsRaw = props.getOrDefault("forms", props.getOrDefault("variants", props.get("shapes")));
                    if (formsRaw != null && !formsRaw.isBlank()) {
                        String inheritedBaseTex = (baseTex != null && !baseTex.isBlank()) ? baseTex : (ns + ":block/" + path);
                        for (String token : formsRaw.split("[,;]")) {
                            String entry = token.strip();
                            if (entry.isEmpty()) continue;
                            String formKey = entry;
                            String customVarPath = null;
                            int eq = entry.indexOf('=');
                            if (eq > 0) {
                                formKey = entry.substring(0, eq).strip();
                                customVarPath = entry.substring(eq + 1).strip().toLowerCase(Locale.ROOT);
                            }
                            String parsedForm = BlockDefinition.parseShape(formKey);
                            if (parsedForm == null || BlockDefinition.SHAPE_CUBE.equals(parsedForm)) {
                                error(headerLine, "forms: неизвестная форма '" + formKey + "' (доступны: slab, stairs, vertical_slab, pane, slope)");
                                return;
                            }
                            String varId;
                            if (customVarPath != null && !customVarPath.isEmpty()) {
                                varId = customVarPath.contains(":") ? customVarPath : (ns + ":" + customVarPath);
                            } else {
                                varId = ns + ":" + path + "_" + parsedForm;
                            }
                            if (blocks.containsKey(varId) || items.containsKey(varId)) {
                                continue;
                            }
                            String baseName = props.get("name");
                            String varName = baseName != null ? (baseName + formDisplaySuffix(parsedForm)) : null;
                            String varFacing = (BlockDefinition.SHAPE_STAIRS.equals(parsedForm)
                                    || BlockDefinition.SHAPE_VERTICAL_SLAB.equals(parsedForm)
                                    || BlockDefinition.SHAPE_SLOPE.equals(parsedForm))
                                    ? (BlockDefinition.FACING_ALL.equals(facing) ? BlockDefinition.FACING_ALL : BlockDefinition.FACING_HORIZONTAL)
                                    : facing;
                            String varRender = BlockDefinition.SHAPE_PANE.equals(parsedForm) && BlockDefinition.RENDER_SOLID.equals(render)
                                    ? BlockDefinition.RENDER_CUTOUT : render;
                            blocks.put(varId, new BlockDefinition(varId, varName,
                                    hardness, resistance, sound, light, reqTool, varFacing, varRender, Boolean.FALSE,
                                    friction, speed, jump, false, collision, Math.max(0, burn), Math.max(0, spread),
                                    mainBlock.isGeo() ? geoModel : "", props.get("texture"), geoAnim, idleAnim, geoScale, lore, glow,
                                    parsedForm, redstonePower, dynamic, dynamicClick, null, inheritedBaseTex, blockTab, roll,
                                    0, null, lightColor, lightRadius, lightIntensity, false, lightBlock,
                                    dynamicFaces, dynamicReplace, dynamicSplit));
                        }
                    }
                } else {
                    String rawType = isArmorKw
                            ? props.getOrDefault("slot", props.getOrDefault("type", "helmet"))
                            : props.getOrDefault("type", props.getOrDefault("slot", "item"));
                    String type = ItemDefinition.normalizeType(rawType);
                    if (type == null) {
                        error(headerLine, "type: item, food, drink, spawn_egg, sword, pickaxe, axe, shovel, hoe, fishing_rod, shears, helmet, chestplate, leggings or boots",
                                "type: item, food, drink, spawn_egg, sword, pickaxe, axe, shovel, hoe, fishing_rod, shears, helmet, chestplate, leggings или boots");
                        return;
                    }
                    String tier = ItemDefinition.normalizeTier(props.getOrDefault("tier", "iron"));
                    if (tier == null) {
                        error(headerLine, "tier: wood, stone, iron, gold, diamond or netherite",
                                "tier: wood, stone, iron, gold, diamond или netherite");
                        return;
                    }
                    String rawModel = props.getOrDefault("model", props.get("geo_model"));
                    String rawAnim = props.getOrDefault("animation", props.get("animations"));
                    boolean isGeoItemModel = rawModel != null && !rawModel.isBlank()
                            && (rawModel.trim().toLowerCase(Locale.ROOT).endsWith(".geo.json")
                            || rawModel.trim().toLowerCase(Locale.ROOT).contains("geo/")
                            || (rawAnim != null && !rawAnim.isBlank()));
                    boolean singleStack = switch (type) {
                        case "sword", "pickaxe", "axe", "shovel", "hoe", "fishing_rod", "shears",
                             "helmet", "chestplate", "leggings", "boots" -> true;
                        default -> isGeoItemModel;
                    };
                    int stack = (int) floatProp(props, "stack_size", floatProp(props, "stack", singleStack ? 1 : 64));
                    int durability = props.containsKey("durability")
                            ? Math.max(0, (int) floatProp(props, "durability", 0))
                            : ItemDefinition.defaultDurability(type, tier);
                    int defArmor = switch (type) {
                        case "helmet" -> 3;
                        case "chestplate" -> 8;
                        case "leggings" -> 6;
                        case "boots" -> 3;
                        default -> 0;
                    };
                    int defense = (int) floatProp(props, "defense", floatProp(props, "armor", defArmor));
                    float toughness = floatProp(props, "toughness", 0f);
                    float customDamage = props.containsKey("damage") ? floatProp(props, "damage", -1f) : -1f;

                    boolean alwaysEat = props.containsKey("always_eat")
                            ? boolProp(props, "always_eat")
                            : "drink".equals(type);
                    int useDuration = (int) floatProp(props, "use_duration",
                            floatProp(props, "eat_ticks",
                                    floatProp(props, "drink_ticks",
                                            floatProp(props, "hold_duration", 0f))));
                    String returnItem = props.getOrDefault("return_item",
                            props.getOrDefault("container", props.get("remainder")));
                    if (returnItem != null && !returnItem.isBlank() && !returnItem.contains(":")) {
                        returnItem = ns + ":" + returnItem.strip().toLowerCase(Locale.ROOT);
                    }
                    int cooldownTicks = Math.max(0, (int) floatProp(props, "cooldown", floatProp(props, "cooldown_ticks", 0f)));
                    float healAmount = floatProp(props, "heal", 0f);
                    String consumeEffects = props.getOrDefault("effects", props.getOrDefault("potion_effects", props.get("effect")));

                    String useAnim = props.getOrDefault("use_animation", props.getOrDefault("use_anim", "")).strip().toLowerCase(Locale.ROOT);
                    boolean hold = boolProp(props, "hold");
                    String holdGeoAnim = props.getOrDefault("hold_geo_animation", props.get("use_geo_animation"));
                    String holdGeoView = ItemDefinition.parseViewMode(
                            props.getOrDefault("hold_geo_view", props.getOrDefault("use_geo_view", props.get("geo_view"))),
                            ItemDefinition.VIEW_ALL);
                    String holdPlayerAnim = props.getOrDefault("hold_player_animation",
                            props.getOrDefault("use_player_animation", props.get("pa_animation")));
                    String holdPlayerView = ItemDefinition.parseViewMode(
                            props.getOrDefault("hold_player_view", props.getOrDefault("use_player_view", props.get("pa_view"))),
                            ItemDefinition.VIEW_THIRD_PERSON);
                    String releaseGeoAnim = props.get("release_geo_animation");
                    String releasePlayerAnim = props.get("release_player_animation");

                    String spawnEntity = props.getOrDefault("spawn_entity", props.get("entity"));
                    if (spawnEntity != null && !spawnEntity.isBlank() && !spawnEntity.contains(":")) {
                        spawnEntity = ns + ":" + spawnEntity.strip().toLowerCase(Locale.ROOT);
                    }
                    int[] eggCols = parseTwoHexColors(
                            props.getOrDefault("egg_colors",
                                    props.getOrDefault("egg_color", "") + " " + props.getOrDefault("spot_color", "")),
                            0x1E293B, 0x38BDF8);
                    if (props.containsKey("primary_color")) {
                        eggCols[0] = parseSingleHexColor(props.get("primary_color"), eggCols[0]);
                    }
                    if (props.containsKey("secondary_color")) {
                        eggCols[1] = parseSingleHexColor(props.get("secondary_color"), eggCols[1]);
                    }

                    String itemTabRaw = props.getOrDefault("tab", props.get("creative_tab"));
                    String itemTab = itemTabRaw != null ? resolveAndEnsureTab(ns, itemTabRaw) : currentTab;
                    String itemLightColorRaw = props.getOrDefault("light_color",
                            props.getOrDefault("rgb_light", props.get("glow_color")));
                    int itemLightColor = (itemLightColorRaw != null && !itemLightColorRaw.isBlank())
                            ? (parseSingleHexColor(itemLightColorRaw, 0) & 0x00FFFFFF) : 0;
                    float itemLightRadius = floatProp(props, "light_radius", floatProp(props, "light_range", 0f));
                    float itemLightIntensity = floatProp(props, "light_intensity", floatProp(props, "light_strength", 1.0f));

                    items.put(id, new ItemDefinition(id, props.get("name"), stack, boolProp(props, "fire_resistant"),
                            props.getOrDefault("rarity", "common").toLowerCase(Locale.ROOT),
                            type, Math.max(0, Math.min(20, (int) floatProp(props, "nutrition", 4))),
                            Math.max(0f, Math.min(2f, floatProp(props, "saturation", 0.6f))),
                            alwaysEat, tier, durability,
                            defense, toughness,
                            rawModel, props.get("texture"),
                            rawAnim,
                            props.getOrDefault("idle_animation", props.get("idle")),
                            floatProp(props, "scale", 1.0f),
                            props.get("lore"), boolProp(props, "glow"), customDamage,
                            useDuration, returnItem, cooldownTicks, healAmount, consumeEffects,
                            useAnim, hold, holdGeoAnim, holdGeoView, holdPlayerAnim, holdPlayerView,
                            releaseGeoAnim, releasePlayerAnim, spawnEntity, eggCols[0], eggCols[1], itemTab,
                            itemLightColor, itemLightRadius, itemLightIntensity));
                }
            } catch (NumberFormatException e) {
                error(headerLine, "неверное число в свойствах: " + e.getMessage());
            }
            return;
        }

        if (lower.startsWith("function ") || lower.startsWith("function(")) {
            parseFunction(headerLine, header, body);
            return;
        }

        String firstWord = lower.contains(" ") ? lower.substring(0, lower.indexOf(' ')) : lower;
        String hint = suggestClosest(firstWord, TOP_LEVEL_KEYWORDS);
        error(headerLine,
                "unknown top-level block '" + shortSnippet(header) + "'" + (hint != null ? " — did you mean '" + hint + "'?" : "")
                        + " (valid headers: on <event>:, command /<name>:, define block|item|entity|attribute|region|particle|recipe|loot|skin|tab <id>:, every <N> seconds:, function Name(...):, options:, namespace <id>)",
                "неизвестный блок верхнего уровня '" + shortSnippet(header) + "'" + (hint != null ? " — возможно, вы имели в виду '" + hint + "'?" : "")
                        + " (доступны: on <событие>:, command /<имя>:, define block|item|entity|attribute|region|particle|recipe|loot|skin|tab <id>:, every <N> seconds:, function Имя(...):, options:, namespace <id>)");
    }

    /**
     * function Test(who: player):
     *     send "hi" to who
     * Двоеточие у заголовка можно не писать. Вызов — отдельная строка: Test(targeted player).
     */
    private void parseFunction(Line headerLine, String header, List<Line> body) {
        String rest = header.substring("function".length()).strip();
        int open = rest.indexOf('(');
        int close = rest.lastIndexOf(')');
        if (open <= 0 || close < open || !rest.substring(close + 1).isBlank()) {
            error(headerLine, "need: function Name(who: player):", "нужно: function Name(who: player):");
            return;
        }
        String name = rest.substring(0, open).strip();
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            error(headerLine, "function name must be letters, digits or _",
                    "имя функции — буквы, цифры или _");
            return;
        }
        String key = name.toLowerCase(Locale.ROOT);
        if (functions.containsKey(key)) {
            error(headerLine, "function '" + name + "' is already defined",
                    "функция '" + name + "' уже объявлена");
            return;
        }
        List<FunctionDefinition.Param> params = new ArrayList<>();
        Map<String, FuncType> scope = new LinkedHashMap<>();
        String inside = rest.substring(open + 1, close).strip();
        if (!inside.isEmpty()) {
            for (String part : splitArgs(inside)) {
                String piece = part.strip();
                int colon = piece.indexOf(':');
                if (colon <= 0) {
                    error(headerLine, "parameter needs a type: name: player",
                            "параметру нужен тип: имя: player");
                    continue;
                }
                String param = piece.substring(0, colon).strip();
                String typeRaw = piece.substring(colon + 1).strip();
                if (!param.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                    error(headerLine, "parameter name must be letters, digits or _",
                            "имя параметра — буквы, цифры или _");
                    continue;
                }
                FuncType type = FuncType.parse(typeRaw);
                if (type == null) {
                    error(headerLine, "unknown type '" + typeRaw + "' (player, offline player, entity, block, location, text, integer, number, boolean, world, item)",
                            "неизвестный тип '" + typeRaw + "' (player, offline player, entity, block, location, text, integer, number, boolean, world, item)");
                    continue;
                }
                if (scope.put(param.toLowerCase(Locale.ROOT), type) != null) {
                    error(headerLine, "parameter '" + param + "' is listed twice",
                            "параметр '" + param + "' указан дважды");
                    continue;
                }
                params.add(new FunctionDefinition.Param(param, type));
            }
        }
        Map<String, FuncType> previous = LOCALS.get();
        LOCALS.set(scope);
        List<Action> actions;
        try {
            actions = parseActions(body);
        } finally {
            if (previous == null) {
                LOCALS.remove();
            } else {
                LOCALS.set(previous);
            }
        }
        functions.put(key, new FunctionDefinition(name, List.copyOf(params), actions, currentFile));
    }

    /** Тип параметра функции с таким именем, пока разбирается её тело. */
    @Nullable
    static FuncType localType(String word) {
        if (word == null || word.isEmpty()) {
            return null;
        }
        Map<String, FuncType> map = LOCALS.get();
        if (map == null) {
            return null;
        }
        String key = word.toLowerCase(Locale.ROOT);
        if (key.length() > 2 && key.startsWith("%") && key.endsWith("%")) {
            key = key.substring(1, key.length() - 1);
        }
        return map.get(key);
    }

    /** Аргументы вызова и параметры заголовка: запятая вне кавычек и скобок. */
    private static List<String> splitArgs(String inside) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quote = false;
        int depth = 0;
        for (int i = 0; i < inside.length(); i++) {
            char c = inside.charAt(i);
            if (c == '"' && (i == 0 || inside.charAt(i - 1) != '\\')) {
                quote = !quote;
                current.append(c);
                continue;
            }
            if (!quote && (c == '(' || c == '{' || c == '[')) {
                depth++;
            } else if (!quote && (c == ')' || c == '}' || c == ']') && depth > 0) {
                depth--;
            }
            if (!quote && depth == 0 && c == ',') {
                parts.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        if (!current.isEmpty() || !parts.isEmpty()) {
            parts.add(current.toString());
        }
        return parts;
    }

    /**
     * Test(player) / Mark(location of targeted block, stone) / call Test(player) / run function Test(player).
     * Запятые токенайзер съедает, поэтому строка разбирается целиком, до таблицы эффектов.
     */
    @Nullable
    private static Action tryFunctionCall(String text) throws ParseException {
        String s = text.strip();
        String low = s.toLowerCase(Locale.ROOT);
        if (low.startsWith("call function ")) s = s.substring(14).strip();
        else if (low.startsWith("run function ")) s = s.substring(13).strip();
        else if (low.startsWith("execute function ")) s = s.substring(17).strip();
        else if (low.startsWith("call ")) s = s.substring(5).strip();
        int open = s.indexOf('(');
        if (open <= 0 || !s.endsWith(")") || s.substring(0, open).indexOf('"') >= 0) {
            return null;
        }
        String name = s.substring(0, open).strip();
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            return null;
        }
        String inside = s.substring(open + 1, s.length() - 1).strip();
        List<Expression> args = new ArrayList<>();
        if (!inside.isEmpty()) {
            for (String part : splitArgs(inside)) {
                String piece = part.strip();
                if (piece.isEmpty()) {
                    throw new ParseException("empty function argument", "пустой аргумент функции");
                }
                List<Token> tokens = Tokenizer.tokenize(piece);
                ExprParser.Parsed parsed = ExprParser.parse(tokens, 0);
                if (parsed.end() != tokens.size()) {
                    throw new ParseException("extra text in function argument: " + piece,
                            "лишний текст в аргументе функции: " + piece);
                }
                args.add(parsed.expression());
            }
        }
        return new Actions.CallFunction(name, args);
    }

    /** Разбор строки вызова функции из кнопки/элемента экрана: "Buy(player, 10)" или "Heal()". */
    public static Action parseScreenFunctionCall(String text) throws ParseException {
        if (text == null) {
            return null;
        }
        String trimmed = text.strip();
        if (!trimmed.contains("(")) {
            trimmed = trimmed + "()";
        }
        return tryFunctionCall(trimmed);
    }

    /** null, если пространство имён допустимо, иначе текст ошибки. */
    private static String namespaceProblem(String ns) {
        if (hasCyrillic(ns)) {
            return "namespace '" + ns + "' на кириллице невозможен: только a-z, 0-9, _ . - "
                    + "(например svoymod вместо своймод)";
        }
        if (!NAMESPACE.matcher(ns).matches()) {
            return "некорректный namespace '" + ns + "' (только строчные a-z, 0-9, _ . -)";
        }
        if (RESERVED_NAMESPACES.contains(ns)) {
            return "namespace '" + ns + "' зарезервирован (minecraft, forge, neoforge, c)";
        }
        return null;
    }

    @Nullable
    private String resolveAndEnsureTab(String defaultNs, @Nullable String raw) {
        String norm = TabDefinition.normalizeRef(defaultNs, raw);
        if (norm != null && !"none".equals(norm) && !norm.startsWith("minecraft:")) {
            tabs.putIfAbsent(norm, new TabDefinition(norm, null, null, false));
        }
        return norm;
    }

    private static boolean hasCyrillic(String s) {
        return s.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.CYRILLIC);
    }

    // ------------------------------------------------------------------ свойства define

    /** Разбирает строки вида "ключ: значение" (значение может быть в кавычках). */
    private Map<String, String> parseProperties(List<Line> body) {
        Map<String, String> props = new LinkedHashMap<>();
        for (Line line : body) {
            int colon = line.text().indexOf(':');
            if (colon <= 0) {
                error(line, "ожидается 'ключ: значение'");
                continue;
            }
            String key = line.text().substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String value = line.text().substring(colon + 1).strip();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            props.put(key, value);
        }
        return props;
    }

    private static float floatProp(Map<String, String> props, String key, float def) {
        String v = props.get(key);
        return v == null ? def : Float.parseFloat(v);
    }

    private static boolean boolProp(Map<String, String> props, String key) {
        return "true".equalsIgnoreCase(props.get(key));
    }

    /** null — свойства нет или оно непонятное (вызывающий различает это сам). */
    @Nullable
    private static Boolean fullProp(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT);
        if (v.equals("true") || v.equals("yes")) {
            return Boolean.TRUE;
        }
        if (v.equals("false") || v.equals("no")) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static String formDisplaySuffix(String shape) {
        return switch (shape) {
            case BlockDefinition.SHAPE_SLAB -> " (Плита)";
            case BlockDefinition.SHAPE_STAIRS -> " (Ступени)";
            case BlockDefinition.SHAPE_VERTICAL_SLAB -> " (Верт. плита)";
            case BlockDefinition.SHAPE_PANE -> " (Панель)";
            case BlockDefinition.SHAPE_SLOPE -> " (Скос)";
            default -> "";
        };
    }

    private static int parseSingleHexColor(@Nullable String raw, int def) {
        if (raw == null || raw.isBlank()) return def;
        String s = raw.replace("\"", "").strip();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        if (s.length() == 8) s = s.substring(2);
        if (s.length() == 6) {
            try {
                return Integer.parseInt(s, 16) & 0xFFFFFF;
            } catch (NumberFormatException ignored) {
            }
        }
        try {
            return Integer.parseInt(raw.strip()) & 0xFFFFFF;
        } catch (NumberFormatException ignored) {
            return def;
        }
    }

    private static int[] parseTwoHexColors(@Nullable String raw, int defPrimary, int defSecondary) {
        if (raw == null || raw.isBlank() || "true".equalsIgnoreCase(raw.strip()) || "yes".equalsIgnoreCase(raw.strip())) {
            return new int[]{defPrimary, defSecondary};
        }
        String[] parts = raw.replace("\"", "").strip().split("[\\s,;]+");
        int c1 = parts.length >= 1 ? parseSingleHexColor(parts[0], defPrimary) : defPrimary;
        int c2 = parts.length >= 2 ? parseSingleHexColor(parts[1], defSecondary) : c1;
        return new int[]{c1, c2};
    }

    // ------------------------------------------------------------------ действия

    private void parseCommand(Line headerLine, String name, String rest, List<Line> body) {
        if (RESERVED_COMMANDS.contains(name)) {
            error(headerLine, "имя /" + name + " зарезервировано модом (scriptcraft, sc, script)");
            return;
        }
        if (commands.containsKey(name)) {
            error(headerLine, "команда /" + name + " уже объявлена в другом месте");
            return;
        }
        int permission = 0;
        String permissionNode = null;
        Matcher legacy = LEGACY_PERMISSION.matcher(rest);
        if (legacy.find()) {
            permission = Integer.parseInt(legacy.group(1));
            rest = (rest.substring(0, legacy.start()) + " " + rest.substring(legacy.end())).strip();
        }
        List<ArgSpec> arguments = new ArrayList<>();
        Matcher args = COMMAND_ARG.matcher(rest);
        int cursor = 0;
        while (args.find()) {
            addCommandWords(headerLine, rest.substring(cursor, args.start()), arguments);
            addTypedArgument(headerLine, arguments, args.group(2) != null, args.group(2) != null ? args.group(2) : args.group(1));
            cursor = args.end();
        }
        addCommandWords(headerLine, rest.substring(cursor), arguments);
        List<String> aliases = new ArrayList<>();
        boolean players = true;
        boolean console = true;
        Boolean autoTabComplete = null;
        long cooldownMs = 0L;
        String cooldownMessage = null;
        String permissionMessage = null;
        List<Line> actions = new ArrayList<>();
        int base = body.isEmpty() ? 0 : body.stream().mapToInt(Line::indent).min().orElse(0);
        boolean inTrigger = false;
        for (Line line : body) {
            if (!inTrigger && line.indent() == base && line.text().equalsIgnoreCase("trigger:")) {
                inTrigger = true;
                continue;
            }
            if (!inTrigger && line.indent() == base && commandProperty(line.text())) {
                applyCommandProperty(line, name, aliases, arguments);
                String lowProp = line.text().toLowerCase(Locale.ROOT);
                if (isPermissionMessageKey(lowProp)) {
                    permissionMessage = unquotePropValue(line.text());
                } else if (isCooldownMessageKey(lowProp)) {
                    cooldownMessage = unquotePropValue(line.text());
                } else if (lowProp.startsWith("cooldown:") || lowProp.startsWith("cooldown ")) {
                    Long parsedCd = parseCooldownMs(line.text());
                    if (parsedCd != null) {
                        cooldownMs = parsedCd;
                    }
                } else if (lowProp.startsWith("permission")) {
                    Integer level = permissionValue(line);
                    if (level != null) {
                        permission = level;
                        permissionNode = null;
                    } else {
                        String node = permissionNode(line);
                        if (node != null) {
                            permissionNode = node;
                        }
                    }
                }
                if (lowProp.startsWith("executable")) {
                    boolean[] who = executableBy(line);
                    if (who != null) {
                        players = who[0];
                        console = who[1];
                    }
                }
                if (isAutoTabCompleteKey(lowProp)) {
                    Boolean v = autoTabCompleteValue(line);
                    if (v != null) {
                        autoTabComplete = v;
                    }
                }
            } else {
                actions.add(line);
            }
        }
        CommandDefinition def = new CommandDefinition(name, permission, List.copyOf(aliases), List.copyOf(arguments),
                players, console, parseActions(actions), currentFile, permissionNode, autoTabComplete,
                cooldownMs, cooldownMessage, permissionMessage);
        commands.put(name, def);
        for (String alias : aliases) {
            commands.put(alias, def);
        }
    }

    private static boolean isAutoTabCompleteKey(String lower) {
        return lower.startsWith("auto tab complete:") || lower.startsWith("auto-tab-complete:")
                || lower.startsWith("auto_tab_complete:") || lower.startsWith("autotabcomplete:");
    }

    @Nullable
    private static Boolean autoTabCompleteValue(Line line) {
        int colon = line.text().indexOf(':');
        if (colon < 0) {
            return null;
        }
        String val = line.text().substring(colon + 1).replace("\"", "").strip().toLowerCase(Locale.ROOT);
        return switch (val) {
            case "true", "yes", "on" -> Boolean.TRUE;
            case "false", "no", "off" -> Boolean.FALSE;
            default -> null;
        };
    }

    private static boolean isPermissionMessageKey(String lower) {
        return lower.startsWith("permission message:") || lower.startsWith("permission-message:")
                || lower.startsWith("permission_message:");
    }

    private static boolean isCooldownMessageKey(String lower) {
        return lower.startsWith("cooldown message:") || lower.startsWith("cooldown-message:")
                || lower.startsWith("cooldown_message:");
    }

    private static String unquotePropValue(String lineText) {
        int colon = lineText.indexOf(':');
        String v = colon >= 0 ? lineText.substring(colon + 1).strip() : "";
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            v = v.substring(1, v.length() - 1);
        }
        return v;
    }

    @Nullable
    private static Long parseCooldownMs(String lineText) {
        int colon = lineText.indexOf(':');
        String raw = (colon >= 0 ? lineText.substring(colon + 1) : lineText.substring("cooldown".length())).strip().toLowerCase(Locale.ROOT);
        if (raw.isEmpty()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)\\s*([a-z]*)$").matcher(raw);
        if (!m.matches()) return null;
        double n;
        try {
            n = Double.parseDouble(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
        if (n < 0) return null;
        String unit = m.group(2);
        double mult = switch (unit) {
            case "", "s", "sec", "secs", "second", "seconds" -> 1000.0;
            case "ms", "millis", "millisecond", "milliseconds" -> 1.0;
            case "t", "tick", "ticks" -> 50.0;
            case "m", "min", "mins", "minute", "minutes" -> 60_000.0;
            case "h", "hr", "hrs", "hour", "hours" -> 3_600_000.0;
            case "d", "day", "days" -> 86_400_000.0;
            default -> -1.0;
        };
        if (mult < 0) return null;
        return Math.round(n * mult);
    }

    private static boolean commandProperty(String text) {
        String l = text.toLowerCase(Locale.ROOT);
        return l.startsWith("permission:") || l.startsWith("permission ")
                || isPermissionMessageKey(l)
                || l.startsWith("cooldown:") || l.startsWith("cooldown ")
                || isCooldownMessageKey(l)
                || l.startsWith("cooldown bypass:") || l.startsWith("cooldown-bypass:")
                || l.startsWith("cooldown storage:") || l.startsWith("cooldown-storage:")
                || l.startsWith("aliases:") || l.startsWith("alias:")
                || l.startsWith("arguments:") || l.startsWith("argument:")
                || l.startsWith("executable by:") || l.startsWith("executable:")
                || l.startsWith("usage:") || l.startsWith("description:") || l.startsWith("prefix:")
                || isAutoTabCompleteKey(l);
    }

    private void applyCommandProperty(Line line, String command, List<String> aliases, List<ArgSpec> arguments) {
        String text = line.text();
        String lower = text.toLowerCase(Locale.ROOT);
        int colon = text.indexOf(':');
        String value = colon >= 0 ? text.substring(colon + 1).strip() : "";
        if (isPermissionMessageKey(lower) || isCooldownMessageKey(lower)
                || lower.startsWith("usage:") || lower.startsWith("description:") || lower.startsWith("prefix:")
                || lower.startsWith("cooldown bypass:") || lower.startsWith("cooldown-bypass:")
                || lower.startsWith("cooldown storage:") || lower.startsWith("cooldown-storage:")) {
            return;
        }
        if (lower.startsWith("cooldown")) {
            if (parseCooldownMs(text) == null) {
                error(line, "cooldown: e.g. 20 seconds, 5 minutes, 40 ticks",
                        "cooldown: укажите длительность, например 20 seconds, 5 minutes, 40 ticks");
            }
            return;
        }
        if (isAutoTabCompleteKey(lower)) {
            if (autoTabCompleteValue(line) == null) {
                error(line, "auto tab complete: true or false",
                        "auto tab complete: ожидается true или false");
            }
            return;
        }
        if (lower.startsWith("permission")) {
            if (permissionValue(line) == null && permissionNode(line) == null) {
                error(line, "permission: a level 0-4 or a LuckPerms node",
                        "permission: уровень 0–4 или узел LuckPerms");
            }
            return;
        }
        if (lower.startsWith("executable")) {
            if (executableBy(line) == null) {
                error(line, "executable by: players, console или players and console");
            }
            return;
        }
        if (lower.startsWith("alias")) {
            if (value.isEmpty()) {
                error(line, "aliases: короткое имя, несколько через запятую");
                return;
            }
            for (String part : value.split(",")) {
                String alias = part.strip().toLowerCase(Locale.ROOT);
                if (alias.startsWith("/")) {
                    alias = alias.substring(1);
                }
                if (!alias.matches("[a-z0-9_]{1,32}")) {
                    error(line, "псевдоним '" + part.strip() + "' — только a-z, 0-9 и _");
                } else if (alias.equals(command) || RESERVED_COMMANDS.contains(alias) || commands.containsKey(alias)
                        || aliases.contains(alias)) {
                    error(line, "псевдоним /" + alias + " уже занят");
                } else {
                    aliases.add(alias);
                }
            }
            return;
        }
        if (value.isEmpty()) {
            error(line, "arguments: типы через запятую, необязательные в [скобках]");
            return;
        }
        for (String part : value.split(",")) {
            String piece = part.strip();
            if (piece.isEmpty()) {
                continue;
            }
            boolean optional = piece.startsWith("[") && piece.endsWith("]");
            if (piece.startsWith("<") && piece.endsWith(">")) {
                piece = piece.substring(1, piece.length() - 1).strip();
            } else if (optional) {
                piece = piece.substring(1, piece.length() - 1).strip();
            }
            if (!optional && !piece.startsWith("<") && piece.matches("[a-zA-Z0-9_]+")
                    && com.scriptcraft.script.runtime.ArgType.parse(piece) == null) {
                addCommandWords(line, piece, arguments);
                continue;
            }
            addTypedArgument(line, arguments, optional, piece);
        }
    }

    @Nullable
    private Integer permissionValue(Line line) {
        String text = line.text();
        int colon = text.indexOf(':');
        String value = (colon >= 0 ? text.substring(colon + 1) : text.replaceFirst("(?i)permission", "")).strip();
        if (value.matches("[0-4]")) {
            return Integer.parseInt(value);
        }
        return null;
    }

    /** Узел LuckPerms или null, если это уровень 0–4 либо строка не похожа на узел. */
    @Nullable
    private String permissionNode(Line line) {
        String text = line.text();
        int colon = text.indexOf(':');
        String value = (colon >= 0 ? text.substring(colon + 1) : text.replaceFirst("(?i)permission", "")).strip();
        if (value.matches("[0-4]") || !value.matches("[A-Za-z0-9_.*-]+")) {
            return null;
        }
        return value;
    }

    private void collectOptions(List<Line> lines) {
        int i = 0;
        while (i < lines.size()) {
            Line line = lines.get(i);
            int end = blockEnd(lines, i);
            if (line.indent() == 0 && line.text().equalsIgnoreCase("options:")) {
                for (Line row : lines.subList(i + 1, end)) {
                    String text = row.text();
                    int colon = text.indexOf(':');
                    if (colon <= 0) {
                        error(row, "option: name: value", "заготовка: имя: значение");
                        continue;
                    }
                    String name = text.substring(0, colon).strip();
                    if (!name.matches("[A-Za-z0-9_-]+")) {
                        error(row, "an option name is letters, digits, _ and -", "имя заготовки: буквы, цифры, _ и -");
                        continue;
                    }
                    options.put(name.toLowerCase(Locale.ROOT), text.substring(colon + 1).strip());
                }
            }
            i = end;
        }
    }

    /** Заготовки могут ссылаться друг на друга. Несколько проходов, без бесконечной подстановки. */
    private void settleOptions() {
        for (int pass = 0; pass < 8; pass++) {
            boolean changed = false;
            for (Map.Entry<String, String> entry : options.entrySet()) {
                String next = applyOptions(entry.getValue(), null, false);
                if (!next.equals(entry.getValue())) {
                    entry.setValue(next);
                    changed = true;
                }
            }
            if (!changed) {
                return;
            }
        }
    }

    private String applyOptions(String text, @Nullable Line line, boolean report) {
        Matcher matcher = OPTION_REF.matcher(text);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            out.append(text, last, matcher.start());
            String value = options.get(matcher.group(1).toLowerCase(Locale.ROOT));
            if (value == null) {
                if (report && line != null) {
                    error(line, "unknown option {@" + matcher.group(1) + "}",
                            "неизвестная заготовка {@" + matcher.group(1) + "}");
                }
                out.append(matcher.group());
            } else {
                out.append(value);
            }
            last = matcher.end();
        }
        out.append(text.substring(last));
        return out.toString();
    }

    /** [игроки, консоль] или null, если строка не разобралась. */
    @Nullable
    private boolean[] executableBy(Line line) {
        String text = line.text();
        int colon = text.indexOf(':');
        String value = (colon >= 0 ? text.substring(colon + 1) : "").strip().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return null;
        }
        String norm = value.replaceAll("\\s*(,|\\band\\b|\\bor\\b|&|/)\\s*", ",").strip();
        boolean allowPlayers = false;
        boolean allowConsole = false;
        int matched = 0;
        for (String part : norm.split(",")) {
            String p = part.strip();
            if (p.isEmpty()) {
                continue;
            }
            switch (p) {
                case "players", "player" -> {
                    allowPlayers = true;
                    matched++;
                }
                case "console", "server" -> {
                    allowConsole = true;
                    matched++;
                }
                case "everyone", "all", "both" -> {
                    allowPlayers = true;
                    allowConsole = true;
                    matched++;
                }
                default -> {
                    return null;
                }
            }
        }
        return matched > 0 ? new boolean[]{allowPlayers, allowConsole} : null;
    }

    private List<Action> parseActions(List<Line> body) {
        List<Action> actions = new ArrayList<>();
        List<Integer> actionLines = new ArrayList<>();
        if (body.isEmpty()) {
            return actions;
        }
        int baseIndent = body.get(0).indent();
        // Индекс последнего "if" без "else" в списке actions (-1, если предыдущая строка — не if).
        int openIf = -1;
        int i = 0;
        while (i < body.size()) {
            Line line = body.get(i);
            int prevSize = actions.size();
            int end = blockEnd(body, i);
            List<Line> children = body.subList(i + 1, end);
            String lower = line.text().toLowerCase(Locale.ROOT);
            if (line.indent() != baseIndent) {
                error(line, "неверный отступ");
                openIf = -1;
            } else if (lower.equals("trigger:")) {
                openIf = -1;
                actions.addAll(parseActions(children));
            } else if (lower.startsWith("if ") && lower.endsWith(":")) {
                // if <условие>:  + вложенные действия
                try {
                    Condition condition = parseCondition(line.text().substring(3, line.text().length() - 1));
                    actions.add(new Actions.If(condition, parseActions(children), List.of()));
                    openIf = actions.size() - 1;
                } catch (ParseException e) {
                    error(line, e.getMessage());
                    openIf = -1;
                }
            } else if (lower.startsWith("chance of ") && lower.endsWith(":")) {
                openIf = -1;
                try {
                    String inner = line.text().substring("chance of ".length(), line.text().length() - 1).strip();
                    if (inner.endsWith("%")) {
                        inner = inner.substring(0, inner.length() - 1).strip();
                    }
                    List<Token> ct = Tokenizer.tokenize(inner);
                    if (ct.isEmpty()) {
                        throw new ParseException("нужно: chance of 50%:");
                    }
                    ExprParser.Parsed ex = ExprParser.parse(ct, 0);
                    if (ex.end() != ct.size()) {
                        throw new ParseException("лишний текст в 'chance of'");
                    }
                    actions.add(new Actions.Chance(ex.expression(), parseActions(children)));
                } catch (ParseException e) {
                    error(line, e.getMessage());
                }
            } else if (lower.startsWith("while ") && lower.endsWith(":")) {
                openIf = -1;
                try {
                    if (children.isEmpty()) {
                        throw new ParseException("у 'while' нет вложенных действий");
                    }
                    Condition cond = parseCondition(line.text().substring(6, line.text().length() - 1).strip());
                    actions.add(new Actions.While(cond, parseActions(children)));
                } catch (ParseException e) {
                    error(line, e.getMessage());
                }
            } else if (lower.startsWith("loop ") && lower.endsWith(":")) {
                // loop <N> times: | loop <цель>: | loop {имя::*}:
                openIf = -1;
                try {
                    String inner = line.text().substring(5, line.text().length() - 1).strip();
                    List<Token> lt = Tokenizer.tokenize(inner);
                    if (!lt.isEmpty() && !lt.get(0).quoted() && lt.get(0).value().startsWith("{") && lt.get(0).value().endsWith("::*}")) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop' нет вложенных действий");
                        }
                        int sortMode = 0;
                        if (lt.size() > 1) {
                            if (word(lt, 1).equals("sorted")) {
                                String dir = word(lt, 2);
                                if (dir.equals("descending") || dir.equals("desc")) {
                                    sortMode = -1;
                                } else if (dir.isEmpty() || dir.equals("ascending") || dir.equals("asc")) {
                                    sortMode = 1;
                                } else {
                                    throw new ParseException("нужно: loop {имя::*} sorted [ascending|descending]:");
                                }
                            } else {
                                throw new ParseException("нужно: loop {имя::*} [sorted [ascending|descending]]:");
                            }
                        }
                        String raw = lt.get(0).value();
                        actions.add(new Actions.LoopIndices(raw.substring(1, raw.length() - 1), parseActions(children), sortMode));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    List<Token> t = Tokenizer.tokenize(inner);
                    if (t.size() >= 2 && (word(t, t.size() - 1).equals("times") || word(t, t.size() - 1).equals("time"))) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop' нет вложенных действий");
                        }
                        List<Token> countTokens = t.subList(0, t.size() - 1);
                        ExprParser.Parsed count = ExprParser.parse(countTokens, 0);
                        if (count.end() != countTokens.size()) {
                            throw new ParseException("нужно: loop <число> times:");
                        }
                        actions.add(new Actions.LoopTimes(count.expression(), parseActions(children)));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    if ((t.size() == 2 && word(t, 0).equals("all") && word(t, 1).equals("worlds"))
                            || (t.size() == 1 && word(t, 0).equals("worlds"))) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop all worlds' нет вложенных действий");
                        }
                        actions.add(new Actions.LoopWorlds(parseActions(children)));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    int kbStart = (word(t, 0).equals("all") && (word(t, 1).equals("keybinds") || word(t, 1).equals("keybind"))) ? 1 : 0;
                    if (t.size() >= kbStart + 1 && (word(t, kbStart).equals("keybinds") || (kbStart == 1 && word(t, kbStart).equals("keybind")))) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop all keybinds' нет вложенных действий");
                        }
                        int cur = kbStart + 1;
                        Target owner = new Target.Self();
                        if (cur < t.size() && (word(t, cur).equals("of") || word(t, cur).equals("for"))) {
                            TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                            if (tp != null) {
                                owner = tp.target();
                                cur = tp.end();
                            }
                        }
                        if (cur != t.size()) {
                            throw new ParseException("лишние слова в loop all keybinds: '" + t.get(cur).value() + "'");
                        }
                        actions.add(new Actions.LoopKeybinds(owner, parseActions(children)));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    int wpStart = (word(t, 0).equals("all") && word(t, 1).equals("waypoints")) ? 1 : 0;
                    if (t.size() >= wpStart + 1 && word(t, wpStart).equals("waypoints")) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop waypoints' нет вложенных действий");
                        }
                        int cur = wpStart + 1;
                        Target owner = new Target.Self();
                        Expression rExpr = null;
                        Target cPl = null;
                        EntityTarget cEnt = null;
                        Expression cLoc = null;
                        if (cur < t.size() && (word(t, cur).equals("of") || word(t, cur).equals("for"))) {
                            TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                            if (tp != null) {
                                owner = tp.target();
                                cur = tp.end();
                            }
                        }
                        if (cur < t.size() && ((word(t, cur).equals("in") && word(t, cur + 1).equals("radius")) || word(t, cur).equals("within"))) {
                            int rIdx = word(t, cur).equals("within") ? cur + 1 : cur + 2;
                            ExprParser.Parsed radP = ExprParser.parseAtom(t, rIdx);
                            rExpr = radP.expression();
                            cur = radP.end();
                            if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                            if (word(t, cur).equals("of") || word(t, cur).equals("around")) {
                                TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, cur + 1, "loop waypoints in radius 5 of player:");
                                cPl = rc.playerTarget(); cEnt = rc.entityTarget(); cLoc = rc.locExpr();
                                cur = rc.end();
                            }
                        }
                        if (cur < t.size() && (word(t, cur).equals("of") || word(t, cur).equals("for"))) {
                            TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                            if (tp != null) {
                                owner = tp.target();
                                cur = tp.end();
                            }
                        }
                        if (cur != t.size()) {
                            throw new ParseException("лишние слова в loop waypoints: '" + t.get(cur).value() + "'");
                        }
                        actions.add(new Actions.LoopWaypoints(owner, rExpr, cPl, cEnt, cLoc, parseActions(children)));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    int blkStart = (word(t, 0).equals("all") && word(t, 1).equals("blocks")) ? 1 : 0;
                    if (t.size() >= blkStart + 4 && word(t, blkStart).equals("blocks") && word(t, blkStart + 1).equals("from")) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop blocks' нет вложенных действий");
                        }
                        ExprParser.Parsed p1 = ExprParser.parseAtom(t, blkStart + 2);
                        expectWord(t, p1.end(), "to");
                        ExprParser.Parsed p2 = ExprParser.parseAtom(t, p1.end() + 1);
                        int cur = p2.end();
                        Expression wExpr = null;
                        if (word(t, cur).equals("in") && cur + 1 < t.size()) {
                            int wIdx = word(t, cur + 1).equals("world") ? cur + 2 : cur + 1;
                            ExprParser.Parsed wp = ExprParser.parseAtom(t, wIdx);
                            wExpr = wp.expression();
                            cur = wp.end();
                        }
                        if (cur != t.size()) {
                            throw new ParseException("лишние слова в loop blocks from ... to ...: '" + t.get(cur).value() + "'");
                        }
                        actions.add(new Actions.LoopBlocksRegion(p1.expression(), p2.expression(), wExpr, parseActions(children)));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    if (t.size() >= blkStart + 4 && word(t, blkStart).equals("blocks")
                            && ((word(t, blkStart + 1).equals("in") && word(t, blkStart + 2).equals("radius")) || word(t, blkStart + 1).equals("within"))) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop blocks' нет вложенных действий");
                        }
                        int rIdx = word(t, blkStart + 1).equals("within") ? blkStart + 2 : blkStart + 3;
                        ExprParser.Parsed radP = ExprParser.parseAtom(t, rIdx);
                        Expression rExpr = radP.expression();
                        int k = radP.end();
                        if (word(t, k).equals("blocks") || word(t, k).equals("block")) k++;
                        if (!word(t, k).equals("of") && !word(t, k).equals("around")) {
                            throw new ParseException("нужно: loop blocks in radius <R> of <центр>:");
                        }
                        TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, k + 1, "loop blocks in radius 3 of event-block:");
                        String shape = "sphere";
                        int after = rc.end();
                        if (after < t.size() && (word(t, after).equals("cube") || word(t, after).equals("sphere") || word(t, after).equals("hollow"))) {
                            shape = word(t, after);
                            after++;
                        }
                        if (after != t.size()) {
                            throw new ParseException("лишние слова в loop blocks: '" + t.get(after).value() + "'");
                        }
                        actions.add(new Actions.LoopBlocksInRadius(rExpr, rc.playerTarget(), rc.entityTarget(), rc.locExpr(), shape, parseActions(children)));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    Actions.LoopInventory invLoop = tryParseInventoryLoop(t, children);
                    if (invLoop != null) {
                        actions.add(invLoop);
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    String firstLoopW = word(t, 0);
                    boolean isAllEntitiesLoop = firstLoopW.equals("all") && t.size() >= 2
                            && (word(t, 1).equals("entities") || word(t, 1).equals("mobs")
                            || word(t, 1).equals("living") || word(t, 1).equals("items") || word(t, 1).equals("dropped"));
                    if (isAllEntitiesLoop || firstLoopW.equals("entities") || firstLoopW.equals("mobs") || firstLoopW.equals("living")
                            || firstLoopW.equals("items") || firstLoopW.equals("dropped")
                            || (firstLoopW.equals("other") && !word(t, 1).equals("players"))
                            || firstLoopW.startsWith("@e")) {
                        if (children.isEmpty()) {
                            throw new ParseException("у 'loop' нет вложенных действий");
                        }
                        TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, 0);
                        if (pe == null || pe.end() != t.size()) {
                            throw new ParseException("нужно: loop entities|mobs|items in radius <R> of <центр>:");
                        }
                        actions.add(new Actions.LoopEntities(pe.target(), parseActions(children)));
                        while (actionLines.size() < actions.size()) actionLines.add(line.number());
                        i = end;
                        continue;
                    }
                    Target target = TargetParser.parseWhole(t, 0, "loop all players:");
                    if (children.isEmpty()) {
                        throw new ParseException("у 'loop' нет вложенных действий");
                    }
                    actions.add(new Actions.Loop(target, parseActions(children)));
                } catch (ParseException e) {
                    error(line, e.getMessage());
                }
            } else if ((lower.startsWith("else if ") || lower.startsWith("elseif ") || lower.startsWith("elif ")) && lower.endsWith(":")) {
                if (openIf < 0) {
                    error(line, "'else if' без 'if' прямо над ним");
                } else {
                    try {
                        int prefix = lower.startsWith("elif ") ? "elif ".length()
                                : (lower.startsWith("elseif ") ? "elseif ".length() : "else if ".length());
                        String condText = line.text().substring(prefix, line.text().length() - 1).strip();
                        Actions.If root = (Actions.If) actions.get(openIf);
                        if (!canAttachElse(root)) {
                            error(line, "'else if' после 'else'");
                            openIf = -1;
                        } else {
                            Actions.If next = new Actions.If(parseCondition(condText), parseActions(children), List.of());
                            actions.set(openIf, attachElseIf(root, next));
                        }
                    } catch (ParseException e) {
                        error(line, e.getMessage());
                        openIf = -1;
                    }
                }
            } else if (lower.equals("else:")) {
                // else:  — относится к if (или к последнему else if) прямо над ним
                if (openIf < 0) {
                    error(line, "'else' без 'if' прямо над ним");
                } else {
                    Actions.If prev = (Actions.If) actions.get(openIf);
                    if (!canAttachElse(prev)) {
                        error(line, "у этого if уже есть else");
                    } else {
                        actions.set(openIf, attachElse(prev, parseActions(children)));
                    }
                }
                openIf = -1;
            } else if (lower.startsWith("wait ") && !lower.endsWith(":")) {
                openIf = -1;
                if (!children.isEmpty()) {
                    error(children.get(0), "у 'wait' не бывает вложенных строк — следующие действия пишите на том же отступе");
                }
                try {
                    actions.add(parseWait(line));
                } catch (ParseException e) {
                    error(line, e.getMessage());
                }
            } else if (lower.startsWith("wait ") && lower.endsWith(":")) {
                openIf = -1;
                error(line, "'wait' пишется без двоеточия: строки ниже на том же отступе выполнятся после паузы");
            } else {
                openIf = -1;
                try {
                    actions.add(parseAction(line, children));
                } catch (ParseException e) {
                    error(line, e.getMessage());
                } catch (RuntimeException e) {
                    error(line, e.getMessage() == null ? e.toString() : e.getMessage());
                }
            }
            while (actionLines.size() < actions.size()) {
                actionLines.add(line.number());
            }
            i = end;
        }
        for (int k = 0; k < actions.size(); k++) {
            actions.set(k, Action.atLine(actionLines.get(k), actions.get(k)));
        }
        return actions;
    }

    /**
     * Разбирает циклы по инвентарю игрока:
     * {@code loop player's inventory:}, {@code loop all items in player's inventory:},
     * {@code loop items in inventory of player:}, {@code loop all slots of player's inventory:}.
     */
    @Nullable
    private Actions.LoopInventory tryParseInventoryLoop(List<Token> t, List<Line> children) throws ParseException {
        if (t.isEmpty()) {
            return null;
        }
        int cur = 0;
        boolean includeEmpty = false;
        boolean sawItemsOrSlots = false;
        if (word(t, cur).equals("all")) {
            if (word(t, cur + 1).equals("items") || word(t, cur + 1).equals("slots")) {
                includeEmpty = word(t, cur + 1).equals("slots");
                sawItemsOrSlots = true;
                cur += 2;
            }
        } else if (word(t, cur).equals("items") || word(t, cur).equals("slots")) {
            includeEmpty = word(t, cur).equals("slots");
            sawItemsOrSlots = true;
            cur += 1;
        }
        if (sawItemsOrSlots) {
            String prep = word(t, cur);
            if (!prep.equals("in") && !prep.equals("of") && !prep.equals("from")) {
                return null;
            }
            cur++;
            // Не перехватываем "loop all items in radius 5 of player" или "loop all items in world overworld"
            if (word(t, cur).equals("radius") || word(t, cur).equals("world")) {
                return null;
            }
        }
        if (word(t, cur).equals("the")) {
            cur++;
        }
        Target owner = null;
        if (word(t, cur).equals("inventory") && word(t, cur + 1).equals("of")) {
            owner = TargetParser.parseWhole(t, cur + 2, "loop inventory of player:");
        } else {
            TargetParser.Parsed poss = TargetParser.parsePossessive(t, cur);
            if (poss != null && word(t, poss.end()).equals("inventory") && poss.end() + 1 == t.size()) {
                owner = poss.target();
            } else if (t.size() >= cur + 2 && word(t, t.size() - 1).equals("inventory")) {
                TargetParser.Parsed direct = TargetParser.parse(t.subList(0, t.size() - 1), cur);
                if (direct != null && direct.end() == t.size() - 1) {
                    owner = direct.target();
                }
            }
        }
        if (owner == null) {
            return null;
        }
        if (children.isEmpty()) {
            throw new ParseException("у 'loop' нет вложенных действий");
        }
        return new Actions.LoopInventory(owner, includeEmpty, parseActions(children));
    }

    /**
     * Условие между "if" и двоеточием.
     * Сравнения, is set, проверки игрока (is sneaking, is holding, has, gamemode, world)
     * и связки and / or (and связывается теснее).
     */
    private Condition parseCondition(String text) throws ParseException {
        List<Token> t = expandConditionContractions(Tokenizer.tokenize(text));
        if (t.isEmpty()) {
            throw new ParseException("неполное условие, пример: if {coins::%player%} >= 10:");
        }
        ParsedCond parsed = parseOr(t, 0);
        if (parsed.end() != t.size()) {
            throw new ParseException("лишний текст в условии: '" + t.get(parsed.end()).value() + "'");
        }
        return parsed.condition();
    }

    /**
     * Раскрывает разговорные английские сокращения в условиях (не трогая строки в кавычках):
     * doesn't/don't/do not -> does not, isn't/aren't/wasn't/weren't -> is not,
     * hasn't/haven't -> has not, didn't -> did not, can't/cannot -> can not,
     * are/was/were -> is, have -> has (если не после not).
     * Полные и сокращённые формы работают одинаково.
     */
    private static List<Token> expandConditionContractions(List<Token> raw) {
        List<Token> out = new ArrayList<>(raw.size() + 4);
        for (int i = 0; i < raw.size(); i++) {
            Token tok = raw.get(i);
            if (tok.quoted()) {
                out.add(tok);
                continue;
            }
            String w = tok.value().toLowerCase(Locale.ROOT);
            switch (w) {
                case "doesn't", "doesnt", "don't", "dont" -> {
                    out.add(new Token("does", false));
                    out.add(new Token("not", false));
                }
                case "do" -> {
                    if (i + 1 < raw.size() && !raw.get(i + 1).quoted()
                            && raw.get(i + 1).value().equalsIgnoreCase("not")) {
                        out.add(new Token("does", false));
                        out.add(new Token("not", false));
                        i++;
                    } else {
                        out.add(tok);
                    }
                }
                case "isn't", "isnt", "aren't", "arent", "wasn't", "wasnt", "weren't", "werent" -> {
                    out.add(new Token("is", false));
                    out.add(new Token("not", false));
                }
                case "hasn't", "hasnt", "haven't", "havent" -> {
                    out.add(new Token("has", false));
                    out.add(new Token("not", false));
                }
                case "didn't", "didnt" -> {
                    out.add(new Token("did", false));
                    out.add(new Token("not", false));
                }
                case "can't", "cant", "cannot" -> {
                    out.add(new Token("can", false));
                    out.add(new Token("not", false));
                }
                case "are", "was", "were" -> out.add(new Token("is", false));
                case "have" -> {
                    boolean afterNot = !out.isEmpty() && !out.get(out.size() - 1).quoted()
                            && out.get(out.size() - 1).value().equalsIgnoreCase("not");
                    out.add(afterNot ? tok : new Token("has", false));
                }
                default -> out.add(tok);
            }
        }
        return out;
    }

    private record ParsedCond(Condition condition, int end) {
    }

    private ParsedCond parseOr(List<Token> t, int i) throws ParseException {
        ParsedCond left = parseAnd(t, i);
        while (word(t, left.end()).equals("or")) {
            ParsedCond right = parseAnd(t, left.end() + 1);
            left = new ParsedCond(new Condition.Or(left.condition(), right.condition()), right.end());
        }
        return left;
    }

    private ParsedCond parseAnd(List<Token> t, int i) throws ParseException {
        ParsedCond left = parsePrimary(t, i);
        while (word(t, left.end()).equals("and")) {
            ParsedCond right = parsePrimary(t, left.end() + 1);
            left = new ParsedCond(new Condition.And(left.condition(), right.condition()), right.end());
        }
        return left;
    }

    private ParsedCond parsePrimary(List<Token> t, int i) throws ParseException {
        if (i < t.size() && !t.get(i).quoted() && word(t, i).equals("not") && i + 1 < t.size()) {
            ParsedCond inner = parsePrimary(t, i + 1);
            return new ParsedCond(new Condition.Not(inner.condition()), inner.end());
        }
        if (i < t.size() && !t.get(i).quoted() && word(t, i).equals("(")) {
            int close = findMatchingParen(t, i);
            if (close > i + 1) {
                String after = word(t, close + 1);
                boolean afterLooksExpr = isCondOpStart(t, close + 1)
                        || after.equals("+") || after.equals("-") || after.equals("*")
                        || after.equals("/") || after.equals("%") || after.equals("^")
                        || after.equals("parsed") || after.equals("'s")
                        || after.equals("has") || after.equals("does") || after.equals("is");
                if (!afterLooksExpr) {
                    try {
                        List<Token> inside = t.subList(i + 1, close);
                        ParsedCond sub = parseOr(inside, 0);
                        if (sub.end() == inside.size()) {
                            return new ParsedCond(sub.condition(), close + 1);
                        }
                    } catch (ParseException ignored) {
                        // Выражение в скобках, например (arg-1 parsed as player) is online
                    }
                }
            }
        }
        if (i < t.size() && !t.get(i).quoted() && t.get(i).value().startsWith("{") && t.get(i).value().endsWith("::*}")) {
            String rawList = t.get(i).value().substring(1, t.get(i).value().length() - 1);
            String w1 = word(t, i + 1);
            if (w1.equals("contains")) {
                return parseMultiExprCond(t, i + 2, false, r -> new Condition.ListContains(rawList, r, false));
            }
            if (w1.equals("does") && word(t, i + 2).equals("not") && word(t, i + 3).equals("contain")) {
                return parseMultiExprCond(t, i + 4, true, r -> new Condition.ListContains(rawList, r, true));
            }
            if (w1.equals("has") && (word(t, i + 2).equals("key") || word(t, i + 2).equals("index"))) {
                return parseMultiExprCond(t, i + 3, false, r -> new Condition.ListHasKey(rawList, r, false));
            }
            if (w1.equals("has") && word(t, i + 2).equals("not")
                    && (word(t, i + 3).equals("key") || word(t, i + 3).equals("index"))) {
                return parseMultiExprCond(t, i + 4, true, r -> new Condition.ListHasKey(rawList, r, true));
            }
            if (w1.equals("does") && word(t, i + 2).equals("not") && word(t, i + 3).equals("have")
                    && (word(t, i + 4).equals("key") || word(t, i + 4).equals("index"))) {
                return parseMultiExprCond(t, i + 5, true, r -> new Condition.ListHasKey(rawList, r, true));
            }
            if (w1.equals("is")) {
                boolean neg = word(t, i + 2).equals("not");
                int next = neg ? i + 3 : i + 2;
                if (word(t, next).equals("empty")) {
                    return new ParsedCond(new Condition.ListEmpty(rawList, neg), next + 1);
                }
            }
        }
        if (i < t.size() && !t.get(i).quoted() && word(t, i).equals("group") && !word(t, i + 1).equals("of") && i + 1 < t.size()) {
            ExprParser.Parsed g = ExprParser.parse(List.of(t.get(i + 1)), 0);
            int k = i + 2;
            String h = word(t, k);
            if ((h.equals("has") && (word(t, k + 1).equals("permission") || word(t, k + 1).equals("permissions")))
                    || (h.equals("does") && word(t, k + 1).equals("not") && word(t, k + 2).equals("have")
                    && (word(t, k + 3).equals("permission") || word(t, k + 3).equals("permissions")))) {
                boolean neg = h.equals("does");
                int pAt = neg ? k + 4 : k + 2;
                if (pAt >= t.size()) {
                    throw new ParseException("нужно: group \"имя\" has permission \"узел\"");
                }
                ParsedCond multi = parseMultiExprCond(t, pAt, neg,
                        nodeExpr -> new Condition.GroupPermission(g.expression(), nodeExpr, neg));
                return new ParsedCond(multi.condition(), finish(t, multi.end()));
            }
        }
        if (i < t.size() && !t.get(i).quoted()) {
            String w0 = word(t, i);
            if (w0.equals("raycast")) {
                if (word(t, i + 1).equals("missed") && (i + 2 == t.size() || isJoin(word(t, i + 2)))) {
                    return new ParsedCond(new Condition.RaycastHit("any", true), i + 2);
                }
                if (word(t, i + 1).equals("did") && word(t, i + 2).equals("not") && word(t, i + 3).equals("hit")) {
                    int nx = i + 4;
                    String knd = "any";
                    if (word(t, nx).equals("entity") || word(t, nx).equals("block")) {
                        knd = word(t, nx);
                        nx++;
                    }
                    if (nx == t.size() || isJoin(word(t, nx))) {
                        return new ParsedCond(new Condition.RaycastHit(knd, true), nx);
                    }
                }
                if (word(t, i + 1).equals("hit")) {
                    if (i + 2 == t.size() || isJoin(word(t, i + 2))) {
                        return new ParsedCond(new Condition.RaycastHit("any", false), i + 2);
                    }
                    String sub = word(t, i + 2);
                    if ((sub.equals("entity") || sub.equals("block"))
                            && (i + 3 == t.size() || isJoin(word(t, i + 3)))) {
                        return new ParsedCond(new Condition.RaycastHit(sub, false), i + 3);
                    }
                }
            }
            if (w0.equals("spotlight") && i + 1 < t.size()) {
                ExprParser.Parsed spP = null;
                try { spP = ExprParser.parseAtom(t, i + 1); } catch (ParseException ignored) {}
                if (spP != null) {
                    int nx = spP.end();
                    String opW = word(t, nx);
                    if (opW.equals("exists") && (nx + 1 == t.size() || isJoin(word(t, nx + 1)))) {
                        return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.SpotlightExistsCond(spP.expression(), false), nx + 1);
                    }
                    if (opW.equals("does") && word(t, nx + 1).equals("not") && word(t, nx + 2).equals("exist")
                            && (nx + 3 == t.size() || isJoin(word(t, nx + 3)))) {
                        return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.SpotlightExistsCond(spP.expression(), true), nx + 3);
                    }
                    if (opW.equals("is")) {
                        boolean neg = word(t, nx + 1).equals("not");
                        int at = neg ? nx + 2 : nx + 1;
                        String what = word(t, at);
                        if ((what.equals("active") || what.equals("set")) && (at + 1 == t.size() || isJoin(word(t, at + 1)))) {
                            return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.SpotlightExistsCond(spP.expression(), neg), at + 1);
                        }
                    }
                }
            }
            if (w0.equals("decal") && i + 1 < t.size()) {
                ExprParser.Parsed dcP = null;
                try { dcP = ExprParser.parseAtom(t, i + 1); } catch (ParseException ignored) {}
                if (dcP != null) {
                    int nx = dcP.end();
                    String opW = word(t, nx);
                    if (opW.equals("exists") && (nx + 1 == t.size() || isJoin(word(t, nx + 1)))) {
                        return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.DecalExistsCond(dcP.expression(), false), nx + 1);
                    }
                    if (opW.equals("does") && word(t, nx + 1).equals("not") && word(t, nx + 2).equals("exist")
                            && (nx + 3 == t.size() || isJoin(word(t, nx + 3)))) {
                        return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.DecalExistsCond(dcP.expression(), true), nx + 3);
                    }
                    if (opW.equals("is")) {
                        boolean neg = word(t, nx + 1).equals("not");
                        int at = neg ? nx + 2 : nx + 1;
                        if (word(t, at).equals("set") && (at + 1 == t.size() || isJoin(word(t, at + 1)))) {
                            return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.DecalExistsCond(dcP.expression(), neg), at + 1);
                        }
                    }
                }
            }
            if (w0.equals("structure") && i + 1 < t.size()) {
                // structure "<id>" is [not] moving|set  |  structure "<id>" exists|does not exist
                ExprParser.Parsed stP = null;
                try { stP = ExprParser.parseAtom(t, i + 1); } catch (ParseException ignored) {}
                if (stP != null) {
                    int nx = stP.end();
                    String opW = word(t, nx);
                    if (opW.equals("exists") && (nx + 1 == t.size() || isJoin(word(t, nx + 1)))) {
                        return new ParsedCond(new com.scriptcraft.script.runtime.V144Actions.StructureCheck(stP.expression(), "exists", false), nx + 1);
                    }
                    if (opW.equals("does") && word(t, nx + 1).equals("not") && word(t, nx + 2).equals("exist")
                            && (nx + 3 == t.size() || isJoin(word(t, nx + 3)))) {
                        return new ParsedCond(new com.scriptcraft.script.runtime.V144Actions.StructureCheck(stP.expression(), "exists", true), nx + 3);
                    }
                    if (opW.equals("is")) {
                        boolean neg = word(t, nx + 1).equals("not");
                        int at = neg ? nx + 2 : nx + 1;
                        String what = word(t, at);
                        if ((what.equals("moving") || what.equals("set")) && (at + 1 == t.size() || isJoin(word(t, at + 1)))) {
                            return new ParsedCond(new com.scriptcraft.script.runtime.V144Actions.StructureCheck(
                                    stP.expression(), what.equals("moving") ? "moving" : "exists", neg), at + 1);
                        }
                    }
                }
            }
            if ((w0.equals("region") || w0.equals("zone")) && i + 2 < t.size()) {
                // region "<id>" allows|denies "<flag>"
                ExprParser.Parsed regP = null;
                try { regP = ExprParser.parseAtom(t, i + 1); } catch (ParseException ignored) {}
                if (regP != null) {
                    String verb = word(t, regP.end());
                    if (verb.equals("allows") || verb.equals("allow") || verb.equals("denies") || verb.equals("deny")) {
                        boolean expectAllow = verb.startsWith("allow");
                        ExprParser.Parsed flgP = ExprParser.parseAtom(t, regP.end() + 1);
                        return new ParsedCond(new com.scriptcraft.script.runtime.WorldContentActions.RegionFlagCheck(
                                regP.expression(), flgP.expression(), expectAllow), flgP.end());
                    }
                }
            }
            if (w0.equals("waypoint") && i + 1 < t.size()) {
                // waypoint "<id>" [for|of <player>] (exists | does not exist | is [not] set | is [not] in radius <R> of <center> | is [not] within <R> [blocks] of <center>)
                ExprParser.Parsed wpIdP = null;
                try {
                    wpIdP = ExprParser.parseAtom(t, i + 1);
                } catch (ParseException ignored) {
                }
                if (wpIdP != null) {
                    int nx = wpIdP.end();
                    Target owner = new Target.Self();
                    if ((word(t, nx).equals("for") || word(t, nx).equals("of")) && nx + 1 < t.size()) {
                        TargetParser.Parsed tp = TargetParser.parse(t, nx + 1);
                        if (tp != null) {
                            owner = tp.target();
                            nx = tp.end();
                        }
                    }
                    String opW = word(t, nx);
                    if (opW.equals("exists")) {
                        int end = nx + 1;
                        if ((word(t, end).equals("for") || word(t, end).equals("of")) && end + 1 < t.size()) {
                            TargetParser.Parsed tp = TargetParser.parse(t, end + 1);
                            if (tp != null) { owner = tp.target(); end = tp.end(); }
                        }
                        if (end == t.size() || isJoin(word(t, end))) {
                            return new ParsedCond(new Condition.WaypointCheck(owner, wpIdP.expression(), null, null, null, null, false), end);
                        }
                    }
                    if (opW.equals("does") && word(t, nx + 1).equals("not") && word(t, nx + 2).equals("exist")) {
                        int end = nx + 3;
                        if ((word(t, end).equals("for") || word(t, end).equals("of")) && end + 1 < t.size()) {
                            TargetParser.Parsed tp = TargetParser.parse(t, end + 1);
                            if (tp != null) { owner = tp.target(); end = tp.end(); }
                        }
                        if (end == t.size() || isJoin(word(t, end))) {
                            return new ParsedCond(new Condition.WaypointCheck(owner, wpIdP.expression(), null, null, null, null, true), end);
                        }
                    }
                    if (opW.equals("is")) {
                        boolean neg = word(t, nx + 1).equals("not");
                        int at = neg ? nx + 2 : nx + 1;
                        if (word(t, at).equals("set")) {
                            int end = at + 1;
                            if ((word(t, end).equals("for") || word(t, end).equals("of")) && end + 1 < t.size()) {
                                TargetParser.Parsed tp = TargetParser.parse(t, end + 1);
                                if (tp != null) { owner = tp.target(); end = tp.end(); }
                            }
                            if (end == t.size() || isJoin(word(t, end))) {
                                return new ParsedCond(new Condition.WaypointCheck(owner, wpIdP.expression(), null, null, null, null, neg), end);
                            }
                        }
                        if ((word(t, at).equals("in") && word(t, at + 1).equals("radius")) || word(t, at).equals("within")) {
                            int rIdx = word(t, at).equals("within") ? at + 1 : at + 2;
                            ExprParser.Parsed rP = ExprParser.parseAtom(t, rIdx);
                            int cur = rP.end();
                            if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                            Target cPl = null; EntityTarget cEnt = null; Expression cLoc = null;
                            if ((word(t, cur).equals("of") || word(t, cur).equals("around")) && cur + 1 < t.size()) {
                                TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, cur + 1, "waypoint \"id\" is in radius 5 of player");
                                cPl = rc.playerTarget(); cEnt = rc.entityTarget(); cLoc = rc.locExpr();
                                cur = rc.end();
                            }
                            if ((word(t, cur).equals("for") || word(t, cur).equals("of")) && cur + 1 < t.size()) {
                                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                                if (tp != null) { owner = tp.target(); cur = tp.end(); }
                            }
                            if (cur == t.size() || isJoin(word(t, cur))) {
                                return new ParsedCond(new Condition.WaypointCheck(owner, wpIdP.expression(), rP.expression(), cPl, cEnt, cLoc, neg), cur);
                            }
                        }
                    }
                }
            }
            if (w0.equals("there") && (word(t, i + 1).equals("is") || word(t, i + 1).equals("are"))) {
                // there is [a|any|no|not a|not any] waypoint ["<id>"] [in radius <R> of <center>] [for|of <player>]
                int cur = i + 2;
                boolean neg = false;
                if (word(t, cur).equals("not")) { neg = true; cur++; }
                if (word(t, cur).equals("no")) { neg = true; cur++; }
                if (word(t, cur).equals("a") || word(t, cur).equals("an") || word(t, cur).equals("any")) { cur++; }
                if (word(t, cur).equals("waypoint") || word(t, cur).equals("waypoints")) {
                    cur++;
                    Expression wpId = null;
                    if (cur < t.size() && !word(t, cur).equals("in") && !word(t, cur).equals("within")
                            && !word(t, cur).equals("for") && !word(t, cur).equals("of") && !isJoin(word(t, cur))) {
                        ExprParser.Parsed idP = ExprParser.parseAtom(t, cur);
                        wpId = idP.expression();
                        cur = idP.end();
                    }
                    Expression radExpr = null;
                    Target cPl = null; EntityTarget cEnt = null; Expression cLoc = null;
                    if ((word(t, cur).equals("in") && word(t, cur + 1).equals("radius")) || word(t, cur).equals("within")) {
                        int rIdx = word(t, cur).equals("within") ? cur + 1 : cur + 2;
                        ExprParser.Parsed rP = ExprParser.parseAtom(t, rIdx);
                        radExpr = rP.expression();
                        cur = rP.end();
                        if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                        if ((word(t, cur).equals("of") || word(t, cur).equals("around")) && cur + 1 < t.size()) {
                            TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, cur + 1, "there is waypoint in radius 5 of player");
                            cPl = rc.playerTarget(); cEnt = rc.entityTarget(); cLoc = rc.locExpr();
                            cur = rc.end();
                        }
                    }
                    Target owner = new Target.Self();
                    if ((word(t, cur).equals("for") || word(t, cur).equals("of")) && cur + 1 < t.size()) {
                        TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                        if (tp != null) { owner = tp.target(); cur = tp.end(); }
                    }
                    if (cur == t.size() || isJoin(word(t, cur))) {
                        return new ParsedCond(new Condition.WaypointCheck(owner, wpId, radExpr, cPl, cEnt, cLoc, neg), cur);
                    }
                }
            }
            if (w0.equals("keybind") && i + 1 < t.size()) {
                ExprParser.Parsed kbId = null;
                try {
                    kbId = ExprParser.parseAtom(t, i + 1);
                } catch (ParseException ignored) {
                }
                if (kbId != null) {
                    int nx = kbId.end();
                    if (word(t, nx).equals("is")) {
                        boolean neg = word(t, nx + 1).equals("not");
                        int stIdx = neg ? nx + 2 : nx + 1;
                        String stW = word(t, stIdx);
                        if (stW.equals("pressed") || stW.equals("down") || stW.equals("held")) {
                            int endIdx = stIdx + 1;
                            Target owner = new Target.Self();
                            if ((word(t, endIdx).equals("by") || word(t, endIdx).equals("for") || word(t, endIdx).equals("of"))
                                    && endIdx + 1 < t.size()) {
                                TargetParser.Parsed tp = TargetParser.parse(t, endIdx + 1);
                                if (tp != null) {
                                    owner = tp.target();
                                    endIdx = tp.end();
                                }
                            }
                            return new ParsedCond(new Condition.KeybindPressed(kbId.expression(), owner, neg), finish(t, endIdx));
                        }
                    }
                }
            }
            if (w0.equals("nametag") || w0.equals("nametags") || w0.equals("nameplate")
                    || w0.equals("shadow") || w0.equals("shadows")) {
                boolean isShadowCond = w0.startsWith("shadow");
                int cur = i + 1;
                if (word(t, cur).equals("of") || word(t, cur).equals("for")) cur++;
                TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, cur);
                if (entP != null) {
                    int nx = entP.end();
                    if (word(t, nx).equals("is")) {
                        boolean neg = word(t, nx + 1).equals("not");
                        int stIdx = neg ? nx + 2 : nx + 1;
                        String stW = word(t, stIdx);
                        if (stW.equals("hidden") || stW.equals("invisible") || stW.equals("off")
                                || stW.equals("visible") || stW.equals("shown") || stW.equals("on")) {
                            boolean checkVisible = stW.equals("visible") || stW.equals("shown") || stW.equals("on");
                            boolean finalNeg = checkVisible ? !neg : neg;
                            int endIdx = stIdx + 1;
                            Target viewer = null;
                            if ((word(t, endIdx).equals("for") || word(t, endIdx).equals("from") || word(t, endIdx).equals("to"))
                                    && endIdx + 1 < t.size()) {
                                TargetParser.Parsed vp = TargetParser.parse(t, endIdx + 1);
                                if (vp != null) {
                                    viewer = vp.target();
                                    endIdx = vp.end();
                                }
                            }
                            return new ParsedCond(new Condition.EntityVisibilityHidden(entP.target(), isShadowCond, viewer, finalNeg), finish(t, endIdx));
                        }
                    }
                }
            }
            if (w0.equals("world") || w0.equals("schematic")) {
                boolean isWScr = w0.equals("world") && word(t, i + 1).equals("screen");
                int argIdx = isWScr ? i + 2 : i + 1;
                if (argIdx < t.size()) {
                    ExprParser.Parsed nm = null;
                    try {
                        nm = ExprParser.parseAtom(t, argIdx);
                    } catch (ParseException ignored) {
                    }
                    if (nm != null) {
                        int nx = nm.end();
                        String rKind = isWScr ? "world_screen" : w0;
                        if (word(t, nx).equals("exists") && (nx + 1 == t.size() || isJoin(word(t, nx + 1)))) {
                            return new ParsedCond(new Condition.ResourceExists(rKind, nm.expression(), false), nx + 1);
                        }
                        if (word(t, nx).equals("does") && word(t, nx + 1).equals("not") && word(t, nx + 2).equals("exist")
                                && (nx + 3 == t.size() || isJoin(word(t, nx + 3)))) {
                            return new ParsedCond(new Condition.ResourceExists(rKind, nm.expression(), true), nx + 3);
                        }
                    }
                }
            }
            ParsedCond playerAnimCond = tryParsePlayerAnimationCondition(t, i);
            if (playerAnimCond != null) {
                return playerAnimCond;
            }
            ParsedCond geoAnimCond = tryParseGeoAnimationCondition(t, i);
            if (geoAnimCond != null) {
                return geoAnimCond;
            }
            boolean isTargetedBlock = w0.equals("targeted") && word(t, i + 1).equals("block");
            boolean isTargetedEntity = w0.equals("targeted") && word(t, i + 1).equals("entity");
            TargetParser.ParsedEntity entCond = isTargetedBlock ? null : TargetParser.parseEntity(t, i);
            if (entCond != null) {
                int k = entCond.end();
                String ek = word(t, k);
                if (ek.equals("is")) {
                    boolean neg = word(t, k + 1).equals("not");
                    int n = neg ? k + 2 : k + 1;
                    String st = word(t, n);
                    if (st.equals("pressing") || st.equals("holding")) {
                        int kbCur = n + 1;
                        if (word(t, kbCur).equals("keybind")) {
                            ExprParser.Parsed kbId = ExprParser.parseAtom(t, kbCur + 1);
                            TargetParser.Parsed tp = TargetParser.parse(t, i);
                            Target kbOwner = tp != null ? tp.target() : new Target.Self();
                            return new ParsedCond(new Condition.KeybindPressed(kbId.expression(), kbOwner, neg), finish(t, kbId.end()));
                        }
                    }
                    if (st.equals("leashed") || st.equals("tethered")) {
                        return new ParsedCond(new Condition.Leashed(entCond.target(), neg), finish(t, n + 1));
                    }
                    if (st.equals("riding") || st.equals("mounted")) {
                        return new ParsedCond(new Condition.Riding(entCond.target(), neg), finish(t, n + 1));
                    }
                    // v1.4.4: проверки многоместного транспорта
                    if (st.equals("driver") || st.equals("driving") || st.equals("passenger")) {
                        String vMode = st.startsWith("pass") ? "passenger" : "driver";
                        int endIdx = n + 1;
                        EntityTarget vTar = null;
                        if (word(t, endIdx).equals("of") && endIdx + 1 < t.size()) {
                            TargetParser.ParsedEntity vp = TargetParser.parseEntity(t, endIdx + 1);
                            if (vp != null) { vTar = vp.target(); endIdx = vp.end(); }
                        }
                        return new ParsedCond(new Condition.VehicleCheck(entCond.target(), vTar, vMode, neg), finish(t, endIdx));
                    }
                    if (st.equals("driven")) {
                        return new ParsedCond(new Condition.VehicleCheck(entCond.target(), null, "driven", neg), finish(t, n + 1));
                    }
                    if (st.equals("playing")) {
                    // Строго GeckoLib-анимации сущностей: требует ключевое слово 'geo'
                        ParsedAnimArg aa = parseGeoAnimTag(t, n + 1, false, "entity");
                        if (aa != null) {
                            return new ParsedCond(new Condition.GeoEntityAnimCheck(entCond.target(), aa.nameExpr(), Condition.AnimState.PLAYING, neg),
                                    finish(t, aa.end()));
                        }
                    }
                    // Состояния не-игроковых сущностей (loop-entity, victim, attacker, targeted entity, last spawned entity...)
                    if (!(entCond.target() instanceof EntityTarget.Players)) {
                        if (st.equals("set") && (n + 1 == t.size() || isJoin(word(t, n + 1)))) {
                            return new ParsedCond(new Condition.EntityState(entCond.target(), "set", null, neg), n + 1);
                        }
                        if (st.equals("on") && (word(t, n + 1).equals("fire") || word(t, n + 1).equals("ground"))) {
                            String kind = word(t, n + 1).equals("fire") ? "on_fire" : "on_ground";
                            return new ParsedCond(new Condition.EntityState(entCond.target(), kind, null, neg), finish(t, n + 2));
                        }
                        if (st.equals("in") && word(t, n + 1).equals("world") && n + 2 < t.size()) {
                            final boolean fNeg = neg;
                            ParsedCond multi = parseMultiExprCond(t, n + 2, fNeg,
                                    r -> new Condition.EntityState(entCond.target(), "in_world", r, fNeg));
                            return new ParsedCond(multi.condition(), finish(t, multi.end()));
                        }
                        if ((st.equals("a") || st.equals("an")) && n + 1 < t.size()) {
                            final boolean fNeg = neg;
                            ParsedCond multi = parseMultiExprCond(t, n + 1, fNeg,
                                    r -> new Condition.EntityState(entCond.target(), "type_is", r, fNeg));
                            return new ParsedCond(multi.condition(), finish(t, multi.end()));
                        }
                        if (st.equals("alive") || st.equals("burning") || st.equals("sneaking") || st.equals("crouching")
                                || st.equals("sprinting") || st.equals("walking") || st.equals("walk") || st.equals("moving")
                                || st.equals("swimming") || st.equals("sleeping")
                                || st.equals("glowing") || st.equals("invisible")) {
                            String kind = st.equals("crouching") ? "sneaking" : (st.equals("walk") ? "walking" : st);
                            return new ParsedCond(new Condition.EntityState(entCond.target(), kind, null, neg), finish(t, n + 1));
                        }
                    }
                }
                if (ek.equals("can") || ek.equals("cannot") || ek.equals("can't")) {
                    boolean neg = ek.equals("cannot") || ek.equals("can't");
                    int at = k + 1;
                    if (!neg && word(t, at).equals("not")) {
                        neg = true;
                        at++;
                    }
                    if (word(t, at).equals("see") && at + 1 < t.size()) {
                        TargetParser.ParsedEntity tgtP = TargetParser.parseEntity(t, at + 1);
                        if (tgtP != null) {
                            int cur = tgtP.end();
                            Expression rng = null, fov = null;
                            while (cur < t.size() && !isJoin(word(t, cur))) {
                                String opt = word(t, cur);
                                if ((opt.equals("within") || opt.equals("range") || opt.equals("distance")) && cur + 1 < t.size()) {
                                    ExprParser.Parsed rp = ExprParser.parseAtom(t, cur + 1);
                                    rng = rp.expression();
                                    cur = rp.end();
                                    if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                                } else if (opt.equals("fov") && cur + 1 < t.size()) {
                                    ExprParser.Parsed fp = ExprParser.parseAtom(t, cur + 1);
                                    fov = fp.expression();
                                    cur = fp.end();
                                } else {
                                    break;
                                }
                            }
                            if (cur == t.size() || isJoin(word(t, cur))) {
                                return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.AiCanSeeCond(
                                        entCond.target(), tgtP.target(), rng, fov, neg), cur);
                            }
                        }
                    }
                }
                if (ek.equals("has") || (ek.equals("does") && word(t, k + 1).equals("not") && word(t, k + 2).equals("have"))) {
                    boolean neg = ek.equals("does");
                    int at = neg ? k + 3 : k + 1;
                    if (!neg && (word(t, at).equals("not") || word(t, at).equals("no"))) {
                        neg = true;
                        at++;
                    }
                    if (word(t, at).equals("ai") && (at + 1 == t.size() || isJoin(word(t, at + 1)))) {
                        return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.AiHasAiCond(entCond.target(), neg), at + 1);
                    }
                    if (word(t, at).equals("free") && (word(t, at + 1).equals("seat") || word(t, at + 1).equals("seats"))) {
                        return new ParsedCond(new Condition.VehicleCheck(entCond.target(), null, "free_seat", neg), finish(t, at + 2));
                    }
                    // Строго GeckoLib-анимации сущностей: требует ключевое слово 'geo'
                    ParsedAnimArg aa = parseGeoAnimTag(t, at, true, "entity");
                    if (aa != null) {
                        return new ParsedCond(new Condition.GeoEntityAnimCheck(entCond.target(), aa.nameExpr(), Condition.AnimState.EXISTS, neg),
                                finish(t, aa.end()));
                    }
                }
            }
            TargetParser.Parsed target = (isTargetedBlock || isTargetedEntity) ? null : TargetParser.parse(t, i);
            if (target != null) {
                ParsedCond state = tryTargetCondition(t, target);
                if (state != null) {
                    return state;
                }
            }
        } else if (i < t.size() && t.get(i).quoted()) {
            TargetParser.Parsed target = TargetParser.parse(t, i);
            if (target != null) {
                ParsedCond state = tryTargetCondition(t, target);
                if (state != null) {
                    return state;
                }
            }
        }
        ExprParser.Parsed firstLeft = ExprParser.parse(t, i);
        int opAt = firstLeft.end();
        if (!isCondOpStart(t, opAt) && opAt < t.size()) {
            // Группировка левой части: "if {a} and {b} is not set:", "if {a}, {b} and {c} are > 0:", "if {a} or {b} is \"x\":"
            List<Expression> lefts = new ArrayList<>();
            List<String> conjs = new ArrayList<>();
            lefts.add(firstLeft.expression());
            int cur = opAt;
            while (cur < t.size() && !isCondOpStart(t, cur)) {
                String cw = word(t, cur);
                if (cw.equals("and") || cw.equals("or")) {
                    conjs.add(cw);
                    cur++;
                } else {
                    conjs.add("");
                }
                if (cur >= t.size() || isCondOpStart(t, cur)) {
                    break;
                }
                ExprParser.Parsed nextExpr = ExprParser.parse(t, cur);
                lefts.add(nextExpr.expression());
                cur = nextExpr.end();
            }
            if (lefts.size() > 1 && cur < t.size() && isCondOpStart(t, cur)) {
                ParsedPredicate pred = parseExprPredicate(t, cur, null);
                String fallbackConj = "and";
                for (String c : conjs) {
                    if (c.equals("or") || c.equals("and")) {
                        fallbackConj = c;
                    }
                }
                Condition acc = pred.factory().apply(lefts.get(0));
                for (int li = 1; li < lefts.size(); li++) {
                    String cj = li - 1 < conjs.size() && !conjs.get(li - 1).isEmpty() ? conjs.get(li - 1) : fallbackConj;
                    Condition nextC = pred.factory().apply(lefts.get(li));
                    acc = cj.equals("or") ? new Condition.Or(acc, nextC) : new Condition.And(acc, nextC);
                }
                return new ParsedCond(acc, pred.end());
            }
        }
        if ((opAt == t.size() || isJoin(word(t, opAt))) && isTruthyCandidate(firstLeft.expression())) {
            return new ParsedCond(new Condition.Truthy(firstLeft.expression()), opAt);
        }
        ParsedPredicate pred = parseExprPredicate(t, opAt, firstLeft.expression());
        return new ParsedCond(pred.factory().apply(firstLeft.expression()), pred.end());
    }

    private static boolean isTruthyCandidate(Expression expr) {
        return expr instanceof Expression.Variable
                || expr instanceof Expression.Local
                || expr instanceof Expression.Arg
                || expr instanceof Expression.Property
                || (expr instanceof Expression.Literal lit && lit.value() instanceof Boolean);
    }

    private static int findMatchingParen(List<Token> t, int openIdx) {
        int depth = 0;
        for (int k = openIdx; k < t.size(); k++) {
            String w = word(t, k);
            if (w.equals("(")) depth++;
            else if (w.equals(")")) {
                depth--;
                if (depth == 0) return k;
            }
        }
        return -1;
    }

    private record ParsedPredicate(java.util.function.Function<Expression, Condition> factory, int end) {
    }

    private record MatchedCompare(String op, int next) {
    }

    /**
     * Глобальные Skript-алиасы и словесные операторы сравнения:
     * {@code <=}, {@code =<}, {@code >=}, {@code =>}, {@code !=}, {@code <>}, {@code ==}, {@code =},
     * {@code [is] [not] smaller|less than or equal [to]}, {@code [is] [not] greater|larger|more than or equal [to]},
     * {@code [is] [not] smaller|less than}, {@code [is] [not] greater|larger|more than},
     * {@code [is] [not] at least}, {@code [is] [not] at most}, {@code [is] [not] above|over|below|under},
     * {@code [is] [not] equal to}, {@code equals}, {@code does not equal}, {@code is [not] >=|<=|>|<|=>|=<}.
     */
    @Nullable
    private static MatchedCompare matchCompareOp(List<Token> t, int pos) {
        String w0 = word(t, pos);
        if (w0.isEmpty()) {
            return null;
        }
        // Символьные операторы без 'is'
        switch (w0) {
            case ">" -> { return new MatchedCompare(">", pos + 1); }
            case "<" -> { return new MatchedCompare("<", pos + 1); }
            case ">=", "=>" -> { return new MatchedCompare(">=", pos + 1); }
            case "<=", "=<" -> { return new MatchedCompare("<=", pos + 1); }
            case "=", "==" -> { return new MatchedCompare("is", pos + 1); }
            case "!=", "<>" -> { return new MatchedCompare("is not", pos + 1); }
            case "equals" -> { return new MatchedCompare("is", pos + 1); }
            default -> { }
        }
        if (w0.equals("does") && word(t, pos + 1).equals("not")
                && (word(t, pos + 2).equals("equal") || word(t, pos + 2).equals("equals"))) {
            int next = word(t, pos + 3).equals("to") ? pos + 4 : pos + 3;
            return new MatchedCompare("is not", next);
        }
        boolean hasIs = w0.equals("is");
        boolean neg = false;
        int cur = pos;
        if (hasIs) {
            cur = pos + 1;
            if (word(t, cur).equals("not")) {
                neg = true;
                cur++;
            }
        } else if (w0.equals("not") && word(t, pos + 1).equals("equal")) {
            neg = true;
            cur = pos + 1;
        }
        String c0 = word(t, cur);
        String c1 = word(t, cur + 1);
        String c2 = word(t, cur + 2);
        String c3 = word(t, cur + 3);
        // is [not] >= / => / <= / =< / > / <
        if (hasIs) {
            switch (c0) {
                case ">" -> { return new MatchedCompare(neg ? "<=" : ">", cur + 1); }
                case "<" -> { return new MatchedCompare(neg ? ">=" : "<", cur + 1); }
                case ">=", "=>" -> { return new MatchedCompare(neg ? "<" : ">=", cur + 1); }
                case "<=", "=<" -> { return new MatchedCompare(neg ? ">" : "<=", cur + 1); }
                case "=", "==" -> { return new MatchedCompare(neg ? "is not" : "is", cur + 1); }
                case "!=", "<>" -> { return new MatchedCompare(neg ? "is" : "is not", cur + 1); }
                default -> { }
            }
        }
        // [is] [not] smaller|less than [or equal [to]]
        if ((c0.equals("smaller") || c0.equals("less")) && c1.equals("than")) {
            if (c2.equals("or") && (c3.equals("equal") || c3.equals("equals"))) {
                int end = word(t, cur + 4).equals("to") ? cur + 5 : cur + 4;
                return new MatchedCompare(neg ? ">" : "<=", end);
            }
            return new MatchedCompare(neg ? ">=" : "<", cur + 2);
        }
        // [is] [not] greater|larger|more|bigger|higher than [or equal [to]]
        if ((c0.equals("greater") || c0.equals("larger") || c0.equals("more") || c0.equals("bigger") || c0.equals("higher"))
                && c1.equals("than")) {
            if (c2.equals("or") && (c3.equals("equal") || c3.equals("equals"))) {
                int end = word(t, cur + 4).equals("to") ? cur + 5 : cur + 4;
                return new MatchedCompare(neg ? "<" : ">=", end);
            }
            return new MatchedCompare(neg ? "<=" : ">", cur + 2);
        }
        // [is] [not] lower than [or equal [to]]
        if (c0.equals("lower") && c1.equals("than")) {
            if (c2.equals("or") && (c3.equals("equal") || c3.equals("equals"))) {
                int end = word(t, cur + 4).equals("to") ? cur + 5 : cur + 4;
                return new MatchedCompare(neg ? ">" : "<=", end);
            }
            return new MatchedCompare(neg ? ">=" : "<", cur + 2);
        }
        // [is] [not] at least / at most
        if (c0.equals("at") && c1.equals("least")) {
            return new MatchedCompare(neg ? "<" : ">=", cur + 2);
        }
        if (c0.equals("at") && c1.equals("most")) {
            return new MatchedCompare(neg ? ">" : "<=", cur + 2);
        }
        // [is] [not] equal to
        if ((c0.equals("equal") || c0.equals("equals")) && c1.equals("to")) {
            return new MatchedCompare(neg ? "is not" : "is", cur + 2);
        }
        // is [not] below|under|above|over
        if (hasIs) {
            if (c0.equals("below") || c0.equals("under")) {
                return new MatchedCompare(neg ? ">=" : "<", cur + 1);
            }
            if (c0.equals("above") || c0.equals("over")) {
                return new MatchedCompare(neg ? "<=" : ">", cur + 1);
            }
        }
        return null;
    }

    private static boolean isCondOpStart(List<Token> t, int pos) {
        if (matchCompareOp(t, pos) != null) {
            return true;
        }
        String op = word(t, pos);
        if (op.equals("is") || op.equals("contains") || op.equals("contain") || op.equals("exists")) {
            return true;
        }
        if ((op.equals("starts") || op.equals("start") || op.equals("ends") || op.equals("end"))
                && word(t, pos + 1).equals("with")) {
            return true;
        }
        if (op.equals("does") && word(t, pos + 1).equals("not")) {
            return true;
        }
        return op.equals("has");
    }

    private static boolean isListToken(List<Token> t, int pos) {
        return pos >= 0 && pos < t.size() && !t.get(pos).quoted()
                && t.get(pos).value().startsWith("{") && t.get(pos).value().endsWith("::*}");
    }

    private ParsedPredicate parseExprPredicate(List<Token> t, int opAt, @Nullable Expression singleLeft) throws ParseException {
        String op = word(t, opAt);
        // Сначала проверяем словесные и символьные операторы сравнения (is smaller than or equal to, >=, =>, <=, =<, is equal to, ...)
        MatchedCompare matchedCmp = matchCompareOp(t, opAt);
        if (matchedCmp != null) {
            String cmp = matchedCmp.op();
            boolean neg = cmp.equals("is not");
            List<Expression> rights = new ArrayList<>();
            List<Boolean> useAnds = new ArrayList<>();
            int end = collectMultiRight(t, matchedCmp.next(), neg, rights, useAnds);
            return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> new Condition.Compare(e, cmp, r)), end);
        }
        if (op.equals("exists") && (opAt + 1 == t.size() || isJoin(word(t, opAt + 1)))) {
            return new ParsedPredicate(e -> new Condition.IsSet(e, false), opAt + 1);
        }
        if (op.equals("is")) {
            boolean negate = word(t, opAt + 1).equals("not");
            int next = negate ? opAt + 2 : opAt + 1;
            Expression blockLocLeft = extractBlockLocExpr(singleLeft);
            if (blockLocLeft != null
                    && next < t.size() && !t.get(next).quoted()) {
                String flag = word(t, next);
                if (flag.equals("playing")) {
                    ParsedAnimArg aa = parseGeoAnimTag(t, next + 1, false, "block");
                    if (aa != null) {
                        return new ParsedPredicate(e -> new Condition.GeoBlockAnimCheck(blockLocLeft, aa.nameExpr(), Condition.AnimState.PLAYING, negate), aa.end());
                    }
                }
                if (("powered".equals(flag) || "lit".equals(flag) || "open".equals(flag)
                        || "waterlogged".equals(flag) || "solid".equals(flag))
                        && (next + 1 == t.size() || isJoin(word(t, next + 1)))) {
                    return new ParsedPredicate(e -> new Condition.BlockPropertyFlag(blockLocLeft, flag, negate), next + 1);
                }
            }
            if (singleLeft instanceof Expression.Property prop && prop.target() != null
                    && (prop.prop() == Expression.Prop.HELD || prop.prop() == Expression.Prop.OFFHAND)
                    && word(t, next).equals("playing")) {
                ParsedAnimArg aa = parseGeoAnimTag(t, next + 1, false, "item");
                if (aa != null) {
                    boolean off = prop.prop() == Expression.Prop.OFFHAND;
                    return new ParsedPredicate(e -> new Condition.GeoItemAnimCheck(prop.target(), off, aa.nameExpr(), Condition.AnimState.PLAYING, negate), aa.end());
                }
            }
            if (word(t, next).equals("between")) {
                ExprParser.Parsed lo = ExprParser.parse(t, next + 1);
                expectWord(t, lo.end(), "and");
                ExprParser.Parsed hi = ExprParser.parse(t, lo.end() + 1);
                Expression loE = lo.expression();
                Expression hiE = hi.expression();
                return new ParsedPredicate(e -> negate
                        ? new Condition.Or(new Condition.Compare(e, "<", loE), new Condition.Compare(e, ">", hiE))
                        : new Condition.And(new Condition.Compare(e, ">=", loE), new Condition.Compare(e, "<=", hiE)), hi.end());
            }
            if (word(t, next).equals("set") && (next + 1 == t.size() || isJoin(word(t, next + 1)))) {
                return new ParsedPredicate(e -> new Condition.IsSet(e, negate), next + 1);
            }
            if (word(t, next).equals("empty") && (next + 1 == t.size() || isJoin(word(t, next + 1)))) {
                return new ParsedPredicate(e -> new Condition.TextEmpty(e, negate), next + 1);
            }
            if (word(t, next).equals("in") && isListToken(t, next + 1)) {
                String rawList = t.get(next + 1).value().substring(1, t.get(next + 1).value().length() - 1);
                return new ParsedPredicate(e -> new Condition.ListContains(rawList, e, negate), next + 2);
            }
            List<Expression> rights = new ArrayList<>();
            List<Boolean> useAnds = new ArrayList<>();
            int end = collectMultiRight(t, next, negate, rights, useAnds);
            String cmpOp = negate ? "is not" : "is";
            return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> new Condition.Compare(e, cmpOp, r)), end);
        }
        Expression blockLocLeftHas = extractBlockLocExpr(singleLeft);
        if (blockLocLeftHas != null) {
            boolean hasOp = op.equals("has");
            boolean doesNotHaveOp = op.equals("does") && word(t, opAt + 1).equals("not") && word(t, opAt + 2).equals("have");
            if (hasOp || doesNotHaveOp) {
                boolean negate = doesNotHaveOp;
                int at = hasOp ? opAt + 1 : opAt + 3;
                if (hasOp && word(t, at).equals("not")) {
                    negate = true;
                    at++;
                }
                if (!negate && word(t, at).equals("no")) {
                    negate = true;
                    at++;
                }
                final boolean fNeg = negate;
                if (word(t, at).equals("property") || word(t, at).equals("state")) {
                    ExprParser.Parsed prop = ExprParser.parse(t, at + 1);
                    return new ParsedPredicate(e -> new Condition.BlockHasProperty(blockLocLeftHas, prop.expression(), fNeg), prop.end());
                }
                if (word(t, at).equals("data")) {
                    if (at + 1 >= t.size() || isJoin(word(t, at + 1))) {
                        return new ParsedPredicate(e -> new Condition.BlockHasData(blockLocLeftHas, null, fNeg), at + 1);
                    }
                    ExprParser.Parsed keyP = ExprParser.parse(t, at + 1);
                    return new ParsedPredicate(e -> new Condition.BlockHasData(blockLocLeftHas, keyP.expression(), fNeg), keyP.end());
                }
                ParsedAnimArg aa = parseGeoAnimTag(t, at, true, "block");
                if (aa != null) {
                    return new ParsedPredicate(e -> new Condition.GeoBlockAnimCheck(blockLocLeftHas, aa.nameExpr(), Condition.AnimState.EXISTS, fNeg), aa.end());
                }
            }
        }
        if (singleLeft instanceof Expression.Property prop && prop.target() != null
                && (prop.prop() == Expression.Prop.HELD || prop.prop() == Expression.Prop.OFFHAND)) {
            boolean hasOp = op.equals("has");
            boolean doesNotHaveOp = op.equals("does") && word(t, opAt + 1).equals("not") && word(t, opAt + 2).equals("have");
            if (hasOp || doesNotHaveOp) {
                boolean negate = doesNotHaveOp;
                int at = hasOp ? opAt + 1 : opAt + 3;
                if (hasOp && (word(t, at).equals("not") || word(t, at).equals("no"))) {
                    negate = true;
                    at++;
                }
                ParsedAnimArg aa = parseGeoAnimTag(t, at, true, "item");
                if (aa != null) {
                    boolean off = prop.prop() == Expression.Prop.OFFHAND;
                    final boolean fNeg = negate;
                    return new ParsedPredicate(e -> new Condition.GeoItemAnimCheck(prop.target(), off, aa.nameExpr(), Condition.AnimState.EXISTS, fNeg), aa.end());
                }
            }
        }
        if (op.equals("contains") || op.equals("contain")) {
            List<Expression> rights = new ArrayList<>();
            List<Boolean> useAnds = new ArrayList<>();
            int end = collectMultiRight(t, opAt + 1, false, rights, useAnds);
            return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> makeContainsCond(e, r, false)), end);
        }
        if ((op.equals("starts") || op.equals("start")) && word(t, opAt + 1).equals("with")) {
            List<Expression> rights = new ArrayList<>();
            List<Boolean> useAnds = new ArrayList<>();
            int end = collectMultiRight(t, opAt + 2, false, rights, useAnds);
            return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> new Condition.TextMatch(e, r, "starts", false)), end);
        }
        if ((op.equals("ends") || op.equals("end")) && word(t, opAt + 1).equals("with")) {
            List<Expression> rights = new ArrayList<>();
            List<Boolean> useAnds = new ArrayList<>();
            int end = collectMultiRight(t, opAt + 2, false, rights, useAnds);
            return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> new Condition.TextMatch(e, r, "ends", false)), end);
        }
        if (op.equals("does") && word(t, opAt + 1).equals("not")) {
            String verb = word(t, opAt + 2);
            if (verb.equals("exist") && (opAt + 3 == t.size() || isJoin(word(t, opAt + 3)))) {
                return new ParsedPredicate(e -> new Condition.IsSet(e, true), opAt + 3);
            }
            if (verb.equals("contain")) {
                List<Expression> rights = new ArrayList<>();
                List<Boolean> useAnds = new ArrayList<>();
                int end = collectMultiRight(t, opAt + 3, true, rights, useAnds);
                return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> makeContainsCond(e, r, true)), end);
            }
            if (verb.equals("start") && word(t, opAt + 3).equals("with")) {
                List<Expression> rights = new ArrayList<>();
                List<Boolean> useAnds = new ArrayList<>();
                int end = collectMultiRight(t, opAt + 4, true, rights, useAnds);
                return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> new Condition.TextMatch(e, r, "starts", true)), end);
            }
            if (verb.equals("end") && word(t, opAt + 3).equals("with")) {
                List<Expression> rights = new ArrayList<>();
                List<Boolean> useAnds = new ArrayList<>();
                int end = collectMultiRight(t, opAt + 4, true, rights, useAnds);
                return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> new Condition.TextMatch(e, r, "ends", true)), end);
            }
        }
        if (op.equals(">") || op.equals("<") || op.equals(">=") || op.equals("<=") || op.equals("=") || op.equals("==") || op.equals("!=")) {
            String cmp = op.equals("!=") ? "is not" : (op.equals("=") || op.equals("==") ? "is" : op);
            boolean neg = cmp.equals("is not");
            List<Expression> rights = new ArrayList<>();
            List<Boolean> useAnds = new ArrayList<>();
            int end = collectMultiRight(t, opAt + 1, neg, rights, useAnds);
            return new ParsedPredicate(e -> combineRight(rights, useAnds, r -> new Condition.Compare(e, cmp, r)), end);
        }
        String badOp = op.isEmpty() ? t.get(Math.min(opAt, t.size() - 1)).value() : op;
        String opHint = suggestClosest(badOp, List.of("is", "contains", "starts", "ends", "has", "does", "doesn't", "and", "or", "greater", "smaller", "bigger", "less"));
        throw new ParseException(
                "unknown condition operator '" + badOp + "'" + (opHint != null ? " — did you mean '" + opHint + "'?" : "")
                        + " (valid: is, is not, >, <, >=, <=, is set, is in, contains, starts with, ends with, has, and, or)",
                "неизвестный оператор условия '" + badOp + "'" + (opHint != null ? " — возможно, вы имели в виду '" + opHint + "'?" : "")
                        + " (доступные: is, is not, >, <, >=, <=, is set, is in, contains, starts with, ends with, has, and, or)");
    }

    @Nullable
    private static Expression extractBlockLocExpr(@Nullable Expression expr) {
        if (expr instanceof Expression.BlockAt ba && !ba.highestY()) {
            return ba.locExpr();
        }
        if (expr instanceof Expression.Look look) {
            String k = look.kind();
            if ("block".equals(k) || "loc-block".equals(k)
                    || "loop-block".equals(k) || "loc-loop-block".equals(k)
                    || "event-block".equals(k) || "loc-event-block".equals(k)) {
                return look;
            }
        }
        if (expr instanceof Expression.EventValue ev) {
            String k = com.scriptcraft.script.runtime.ExecutionContext.normalizeLoopKey(ev.key());
            if (k.startsWith("loop-block-")) {
                return new Expression.EventValue("loop-location-" + k.substring("loop-block-".length()));
            }
            if (k.equals("loop-block") || k.equals("loop-location")) {
                return new Expression.Look("loc-loop-block");
            }
        }
        return null;
    }

    private static Condition makeContainsCond(Expression left, Expression right, boolean negate) {
        if (left instanceof Expression.Variable v && v.rawName().endsWith("::*")) {
            return new Condition.ListContains(v.rawName(), right, negate);
        }
        return new Condition.TextMatch(left, right, "contains", negate);
    }

    private int collectMultiRight(List<Token> t, int start, boolean negate,
                                  List<Expression> rights, List<Boolean> useAnds) throws ParseException {
        ExprParser.Parsed first = ExprParser.parse(t, start);
        rights.add(first.expression());
        int cur = first.end();
        while (cur < t.size()) {
            String conj = word(t, cur);
            if (!conj.equals("or") && !conj.equals("and")) {
                break;
            }
            if (cur + 1 >= t.size() || isStandaloneCondition(t, cur + 1)) {
                break;
            }
            ExprParser.Parsed next = ExprParser.parse(t, cur + 1);
            rights.add(next.expression());
            useAnds.add(negate || conj.equals("and"));
            cur = next.end();
        }
        return cur;
    }

    private static Condition combineRight(List<Expression> rights, List<Boolean> useAnds,
                                          java.util.function.Function<Expression, Condition> factory) {
        Condition acc = factory.apply(rights.get(0));
        for (int idx = 1; idx < rights.size(); idx++) {
            Condition c = factory.apply(rights.get(idx));
            acc = useAnds.get(idx - 1) ? new Condition.And(acc, c) : new Condition.Or(acc, c);
        }
        return acc;
    }

    /**
     * Разбирает правую часть условия с поддержкой перечисления значений через or / and:
     * - if arg-1 is "on" or "off":
     * - if arg-1 is not "or" or "on":   (при отрицании "is not A or B" означает "не A и не B")
     * - if message contains "a" or "b" or "c":
     * Останавливается, если после or / and идёт полноценное новое условие со своим оператором.
     */
    private ParsedCond parseMultiExprCond(List<Token> t, int start, boolean negate,
                                          java.util.function.Function<Expression, Condition> factory) throws ParseException {
        ExprParser.Parsed first = ExprParser.parse(t, start);
        Condition acc = factory.apply(first.expression());
        int cur = first.end();
        while (cur < t.size()) {
            String conj = word(t, cur);
            if (!conj.equals("or") && !conj.equals("and")) {
                break;
            }
            if (cur + 1 >= t.size() || isStandaloneCondition(t, cur + 1)) {
                break;
            }
            ExprParser.Parsed next = ExprParser.parse(t, cur + 1);
            Condition nextCond = factory.apply(next.expression());
            // Для отрицаний ("is not A or B") оба союза or/and означают конъюнкцию ("ни A, ни B").
            boolean useAnd = negate || conj.equals("and");
            acc = useAnd ? new Condition.And(acc, nextCond) : new Condition.Or(acc, nextCond);
            cur = next.end();
        }
        return new ParsedCond(acc, cur);
    }

    /** Проверяет, начинается ли с индекса pos самостоятельное условие (со своим оператором is, has, >, contains...). */
    private boolean isStandaloneCondition(List<Token> t, int pos) {
        if (pos >= t.size()) {
            return false;
        }
        String w0 = word(t, pos);
        if (w0.equals("not") && pos + 1 < t.size()) {
            return true;
        }
        if (w0.equals("(")) {
            int close = findMatchingParen(t, pos);
            if (close > pos + 1) {
                try {
                    List<Token> inside = t.subList(pos + 1, close);
                    ParsedCond sub = parseOr(inside, 0);
                    if (sub.end() == inside.size()) {
                        return true;
                    }
                } catch (ParseException ignored) {
                }
            }
        }
        if (!t.get(pos).quoted() && t.get(pos).value().startsWith("{") && t.get(pos).value().endsWith("::*}")) {
            String w1 = word(t, pos + 1);
            if (w1.equals("contains") || w1.equals("does") || w1.equals("has") || w1.equals("is")) {
                return true;
            }
        }
        if (!t.get(pos).quoted() && w0.equals("group") && !word(t, pos + 1).equals("of") && pos + 2 < t.size()) {
            String h = word(t, pos + 2);
            if (h.equals("has") || h.equals("does")) {
                return true;
            }
        }
        if (!t.get(pos).quoted()) {
            try {
                TargetParser.Parsed tp = TargetParser.parse(t, pos);
                if (tp != null) {
                    String h = word(t, tp.end());
                    if (h.equals("is") || h.equals("has") || h.equals("does")) {
                        return true;
                    }
                }
            } catch (ParseException ignored) {
            }
        }
        try {
            ExprParser.Parsed exp = ExprParser.parse(t, pos);
            if (isCondOpStart(t, exp.end())) {
                return true;
            }
            return false;
        } catch (ParseException e) {
            return false;
        }
    }

    private static Condition singlePermissionCond(Target target, Token perm, boolean negate) throws ParseException {
        if (!perm.quoted() && perm.value().matches("[0-4]")) {
            return new Condition.Permission(target, Integer.parseInt(perm.value()), (Expression) null, negate);
        }
        if (perm.quoted() || perm.value().startsWith("{") || perm.value().contains("%")) {
            return new Condition.Permission(target, 0, expression(perm), negate);
        }
        String node = perm.value();
        if (!node.matches("[A-Za-z0-9_.*-]+")) {
            throw new ParseException("the permission level is 0-4, or a LuckPerms node",
                    "уровень прав — число от 0 до 4, либо узел LuckPerms");
        }
        return new Condition.Permission(target, 0, expression(perm), negate);
    }

    private ParsedCond parseMultiPermission(List<Token> t, int start, Target target, boolean negate) throws ParseException {
        if (start >= t.size()) {
            throw new ParseException("need: player has permission <0-4 or \"node\">",
                    "нужно: player has permission <0-4 или \"узел\">");
        }
        Condition acc = singlePermissionCond(target, t.get(start), negate);
        int cur = start + 1;
        while (cur < t.size()) {
            String conj = word(t, cur);
            if (!conj.equals("or") && !conj.equals("and")) {
                break;
            }
            if (cur + 1 >= t.size() || isStandaloneCondition(t, cur + 1)) {
                break;
            }
            Condition next = singlePermissionCond(target, t.get(cur + 1), negate);
            boolean useAnd = negate || conj.equals("and");
            acc = useAnd ? new Condition.And(acc, next) : new Condition.Or(acc, next);
            cur += 2;
        }
        return new ParsedCond(acc, cur);
    }

    /** player is sneaking / is holding / has item / is in creative / is in world ... или null, если это обычное сравнение. */
    private ParsedCond tryTargetCondition(List<Token> t, TargetParser.Parsed target) throws ParseException {
        int k = target.end();
        String head = word(t, k);
        if (head.equals("has") || (head.equals("does") && word(t, k + 1).equals("not") && word(t, k + 2).equals("have"))) {
            boolean negate = head.equals("does");
            int at = negate ? k + 3 : k + 1;
            if (!negate && word(t, at).equals("not")) {
                negate = true;
                at++;
            }
            if (!negate && word(t, at).equals("no")) {
                negate = true;
                at++;
            }
            if (word(t, at).equals("a") || word(t, at).equals("an") || word(t, at).equals("any") || word(t, at).equals("the")) {
                at++;
            }
            if (word(t, at).equals("screen") || word(t, at).equals("gui")) {
                int next = at + 1;
                Expression title = null;
                if (next < t.size() && (t.get(next).quoted() || t.get(next).value().startsWith("{"))) {
                    title = expression(t.get(next));
                    next++;
                }
                if (word(t, next).equals("open") || word(t, next).equals("opened")) {
                    next++;
                }
                return new ParsedCond(new Condition.ScreenOpen(target.target(), title, negate), finish(t, next));
            }
            if (word(t, at).equals("open") && (word(t, at + 1).equals("screen") || word(t, at + 1).equals("gui"))) {
                int next = at + 2;
                Expression title = null;
                if (next < t.size() && (t.get(next).quoted() || t.get(next).value().startsWith("{"))) {
                    title = expression(t.get(next));
                    next++;
                }
                return new ParsedCond(new Condition.ScreenOpen(target.target(), title, negate), finish(t, next));
            }
            // player has [no|not] [a|any] waypoint ["<id>"] [in radius <R> [of <center>] | within <R> [blocks] [of <center>]]
            if (word(t, at).equals("waypoint") || word(t, at).equals("waypoints")) {
                int cur = at + 1;
                Expression wpId = null;
                if (cur < t.size() && !word(t, cur).equals("in") && !word(t, cur).equals("within") && !isJoin(word(t, cur))) {
                    ExprParser.Parsed idP = ExprParser.parseAtom(t, cur);
                    wpId = idP.expression();
                    cur = idP.end();
                }
                Expression radExpr = null;
                Target cPl = null; EntityTarget cEnt = null; Expression cLoc = null;
                if ((word(t, cur).equals("in") && word(t, cur + 1).equals("radius")) || word(t, cur).equals("within")) {
                    int rIdx = word(t, cur).equals("within") ? cur + 1 : cur + 2;
                    ExprParser.Parsed rP = ExprParser.parseAtom(t, rIdx);
                    radExpr = rP.expression();
                    cur = rP.end();
                    if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                    if ((word(t, cur).equals("of") || word(t, cur).equals("around")) && cur + 1 < t.size()) {
                        TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, cur + 1, "player has waypoint \"id\" in radius 5 of player");
                        cPl = rc.playerTarget(); cEnt = rc.entityTarget(); cLoc = rc.locExpr();
                        cur = rc.end();
                    }
                }
                return new ParsedCond(new Condition.WaypointCheck(target.target(), wpId, radExpr, cPl, cEnt, cLoc, negate), finish(t, cur));
            }
            if (word(t, at).equals("permission") || word(t, at).equals("permissions")) {
                ParsedCond multi = parseMultiPermission(t, at + 1, target.target(), negate);
                return new ParsedCond(multi.condition(), finish(t, multi.end()));
            }
            // player has [not] loaded/downloaded resources | player has [not] resources loaded
            if ((word(t, at).equals("loaded") || word(t, at).equals("downloaded"))
                    && (word(t, at + 1).equals("resources") || word(t, at + 1).equals("assets"))) {
                return new ParsedCond(new Condition.State(target.target(), Condition.Check.RESOURCES_READY, negate),
                        finish(t, at + 2));
            }
            if ((word(t, at).equals("resources") || word(t, at).equals("assets"))
                    && (word(t, at + 1).equals("loaded") || word(t, at + 1).equals("ready"))) {
                return new ParsedCond(new Condition.State(target.target(), Condition.Check.RESOURCES_READY, negate),
                        finish(t, at + 2));
            }
            // Строго PlayerAnimatorAPI (для geo-предметов используется отдельный синтаксис 'geo item animation' / "player's tool has geo animation")
            ParsedAnimArg hasPlayerAnim = parsePlayerAnimTag(t, at, true);
            if (hasPlayerAnim != null) {
                return new ParsedCond(new Condition.PlayerAnimCheck(target.target(), hasPlayerAnim.nameExpr(), Condition.AnimState.EXISTS, negate),
                        finish(t, hasPlayerAnim.end()));
            }
            ParsedAnimArg hasGeoItemAnim = parseGeoAnimTag(t, at, true, "item");
            if (hasGeoItemAnim != null && "item".equals(hasGeoItemAnim.kindHint())) {
                return new ParsedCond(new Condition.GeoItemAnimCheck(target.target(), hasGeoItemAnim.offhand(), hasGeoItemAnim.nameExpr(), Condition.AnimState.EXISTS, negate),
                        finish(t, hasGeoItemAnim.end()));
            }
            if (at >= t.size()) {
                throw new ParseException("нужно: player has <предмет>");
            }
            final boolean fNeg = negate;
            ParsedCond multi = parseMultiExprCond(t, at, fNeg, r -> new Condition.HasItem(target.target(), r, fNeg));
            return new ParsedCond(multi.condition(), finish(t, multi.end()));
        }
        // player contains <item> / player does not contain <item> / player doesn't contain <item>
        if (!(target.target() instanceof Target.Named)
                && (head.equals("contains") || head.equals("contain")
                || (head.equals("does") && word(t, k + 1).equals("not") && word(t, k + 2).equals("contain")))) {
            boolean negate = head.equals("does");
            int at = negate ? k + 3 : k + 1;
            if (word(t, at).equals("a") || word(t, at).equals("an") || word(t, at).equals("any") || word(t, at).equals("the")) {
                at++;
            }
            if (at >= t.size()) {
                throw new ParseException("нужно: player contains <предмет> / player does not contain <предмет>");
            }
            final boolean fNeg = negate;
            ParsedCond multi = parseMultiExprCond(t, at, fNeg, r -> new Condition.HasItem(target.target(), r, fNeg));
            return new ParsedCond(multi.condition(), finish(t, multi.end()));
        }
        if (!head.equals("is")) {
            return null;
        }
        boolean negate = word(t, k + 1).equals("not");
        int n = negate ? k + 2 : k + 1;
        String s = word(t, n);
        if (s.equals("set") && (n + 1 >= t.size() || isJoin(word(t, n + 1)))) {
            // "Steve is set" остаётся сравнением текста, как раньше: только настоящие цели.
            if (target.target() instanceof Target.Named) {
                return null;
            }
            return new ParsedCond(new Condition.TargetSet(target.target(), negate), n + 1);
        }
        if (s.equals("online") || s.equals("offline")) {
            boolean want = s.equals("online");
            if (negate) {
                want = !want;
            }
            return new ParsedCond(new Condition.Online(target.target(), want), finish(t, n + 1));
        }
        if (s.equals("banned")) {
            return new ParsedCond(new Condition.Banned(target.target(), negate), finish(t, n + 1));
        }
        if (s.equals("holding")) {
            if (n + 1 >= t.size()) {
                throw new ParseException("нужно: player is holding <предмет>");
            }
            final boolean fNeg = negate;
            ParsedCond multi = parseMultiExprCond(t, n + 1, fNeg, r -> new Condition.Holding(target.target(), r, fNeg));
            return new ParsedCond(multi.condition(), finish(t, multi.end()));
        }
        if (s.equals("playing")) {
            // Строго PlayerAnimatorAPI
            ParsedAnimArg playAnim = parsePlayerAnimTag(t, n + 1, false);
            if (playAnim != null) {
                return new ParsedCond(new Condition.PlayerAnimCheck(target.target(), playAnim.nameExpr(), Condition.AnimState.PLAYING, negate),
                        finish(t, playAnim.end()));
            }
            // Явный GeckoLib item-синтаксис: player is playing geo item animation ["<name>"] [in offhand|mainhand]
            ParsedAnimArg playGeoItem = parseGeoAnimTag(t, n + 1, false, "item");
            if (playGeoItem != null && "item".equals(playGeoItem.kindHint())) {
                return new ParsedCond(new Condition.GeoItemAnimCheck(target.target(), playGeoItem.offhand(), playGeoItem.nameExpr(), Condition.AnimState.PLAYING, negate),
                        finish(t, playGeoItem.end()));
            }
        }
        if (s.equals("in")) {
            if (isListToken(t, n + 1)) {
                return null; // player is [not] in {list::*} — разбирается как ListContains
            }
            String next = word(t, n + 1);
            if (next.equals("screen") || next.equals("gui")) {
                int after = n + 2;
                Expression title = null;
                if (after < t.size() && (t.get(after).quoted() || t.get(after).value().startsWith("{"))) {
                    title = expression(t.get(after));
                    after++;
                }
                return new ParsedCond(new Condition.ScreenOpen(target.target(), title, negate), finish(t, after));
            }
            if (next.equals("group")) {
                ParsedCond multi = parseMultiExprCond(t, n + 2, negate,
                        r -> new Condition.InGroup(target.target(), r, negate));
                return new ParsedCond(multi.condition(), finish(t, multi.end()));
            }
            if (next.equals("world")) {
                if (n + 2 >= t.size()) {
                    throw new ParseException("нужно: player is in world overworld");
                }
                final boolean fNeg = negate;
                ParsedCond multi = parseMultiExprCond(t, n + 2, fNeg, r -> new Condition.InWorld(target.target(), r, fNeg));
                return new ParsedCond(multi.condition(), finish(t, multi.end()));
            }
            if (next.equals("region") || next.equals("zone")) {
                if (n + 2 >= t.size()) {
                    throw new ParseException("нужно: player is in region \"<id>\"");
                }
                ExprParser.Parsed regP = ExprParser.parseAtom(t, n + 2);
                return new ParsedCond(new com.scriptcraft.script.runtime.WorldContentActions.InRegion(
                        target.target(), null, regP.expression(), negate), finish(t, regP.end()));
            }
            if (next.equals("any") && (word(t, n + 2).equals("region") || word(t, n + 2).equals("zone"))) {
                return new ParsedCond(new com.scriptcraft.script.runtime.WorldContentActions.InRegion(
                        target.target(), null, null, negate), finish(t, n + 3));
            }
            int modeAt = n + 1;
            if (next.equals("gamemode") || (next.equals("game") && word(t, n + 2).equals("mode"))) {
                modeAt = next.equals("gamemode") ? n + 2 : n + 3;
            }
            GameType mode = modeOf(word(t, modeAt));
            if (mode == null) {
                throw new ParseException("ожидается creative, survival, adventure, spectator или world <мир>");
            }
            int end = modeAt + 1;
            if (word(t, end).equals("mode")) {
                end++;
            }
            Condition acc = new Condition.GameModeIs(target.target(), mode, negate);
            while (end < t.size() && (word(t, end).equals("or") || word(t, end).equals("and"))) {
                String conj = word(t, end);
                GameType nextMode = modeOf(word(t, end + 1));
                if (nextMode == null) {
                    break;
                }
                end += 2;
                if (word(t, end).equals("mode")) {
                    end++;
                }
                Condition nextC = new Condition.GameModeIs(target.target(), nextMode, negate);
                acc = (negate || conj.equals("and")) ? new Condition.And(acc, nextC) : new Condition.Or(acc, nextC);
            }
            return new ParsedCond(acc, finish(t, end));
        }
        if (s.equals("looking") && word(t, n + 1).equals("at")) {
            int cur = n + 2;
            String lKind = com.scriptcraft.hud.LookFilter.KIND_ANY;
            if (cur < t.size()) {
                String kw = word(t, cur);
                if (kw.equals("a") || kw.equals("an") || kw.equals("the")) cur++;
                kw = word(t, cur);
                if (kw.equals("block") || kw.equals("player") || kw.equals("entity") || kw.equals("mob")
                        || kw.equals("npc") || kw.equals("location") || kw.equals("loc") || kw.equals("any")) {
                    lKind = com.scriptcraft.hud.LookFilter.normalizeKind(kw);
                    cur++;
                }
            }
            Expression filterE = null, locE = null, radE = null;
            if (com.scriptcraft.hud.LookFilter.KIND_LOCATION.equals(lKind) && cur < t.size() && !isJoin(word(t, cur))) {
                ExprParser.Parsed lp = ExprParser.parseAtom(t, cur);
                locE = lp.expression();
                cur = lp.end();
                if ((word(t, cur).equals("radius") || word(t, cur).equals("within")) && cur + 1 < t.size()) {
                    ExprParser.Parsed rp = ExprParser.parseAtom(t, cur + 1);
                    radE = rp.expression();
                    cur = rp.end();
                }
            } else if (cur < t.size() && !isJoin(word(t, cur))) {
                ExprParser.Parsed fp = ExprParser.parseAtom(t, cur);
                filterE = fp.expression();
                cur = fp.end();
            }
            return new ParsedCond(new com.scriptcraft.script.runtime.V154Actions.LookAtCond(
                    target.target(), lKind, filterE, locE, radE, negate), finish(t, cur));
        }
        if (s.equals("on") && word(t, n + 1).equals("fire")) {
            return new ParsedCond(new Condition.State(target.target(), Condition.Check.ON_FIRE, negate), finish(t, n + 2));
        }
        // player is [not] downloading [resources|assets] / reloading [resources|resource pack(s)|packs|assets] / resource(s) ready
        if (s.equals("downloading")) {
            int end = n + 1;
            if (word(t, end).equals("resources") || word(t, end).equals("resource") || word(t, end).equals("assets")) {
                end++;
            }
            return new ParsedCond(new Condition.State(target.target(), Condition.Check.DOWNLOADING_RESOURCES, negate), finish(t, end));
        }
        if (s.equals("reloading")) {
            int end = n + 1;
            if (word(t, end).equals("resource") && (word(t, end + 1).equals("pack") || word(t, end + 1).equals("packs"))) {
                end += 2;
            } else if (word(t, end).equals("resources") || word(t, end).equals("resource")
                    || word(t, end).equals("packs") || word(t, end).equals("assets")) {
                end++;
            }
            return new ParsedCond(new Condition.State(target.target(), Condition.Check.RELOADING_RESOURCES, negate), finish(t, end));
        }
        if ((s.equals("resource") || s.equals("resources")) && word(t, n + 1).equals("ready")) {
            return new ParsedCond(new Condition.State(target.target(), Condition.Check.RESOURCES_READY, negate), finish(t, n + 2));
        }
        Condition.Check check = checkOf(s);
        if (check == null) {
            return null;
        }
        Condition acc = new Condition.State(target.target(), check, negate);
        int cur = n + 1;
        while (cur < t.size() && (word(t, cur).equals("or") || word(t, cur).equals("and"))) {
            String conj = word(t, cur);
            Condition.Check nextChk = checkOf(word(t, cur + 1));
            if (nextChk == null || isStandaloneCondition(t, cur + 1)) {
                break;
            }
            Condition nextC = new Condition.State(target.target(), nextChk, negate);
            acc = (negate || conj.equals("and")) ? new Condition.And(acc, nextC) : new Condition.Or(acc, nextC);
            cur += 2;
        }
        return new ParsedCond(acc, finish(t, cur));
    }

    @Nullable
    private static Condition.Check checkOf(String s) {
        return switch (s) {
            case "sneaking", "crouching" -> Condition.Check.SNEAKING;
            case "sprinting" -> Condition.Check.SPRINTING;
            case "walking", "walk" -> Condition.Check.WALKING;
            case "moving" -> Condition.Check.MOVING;
            case "flying" -> Condition.Check.FLYING;
            case "sleeping" -> Condition.Check.SLEEPING;
            case "burning" -> Condition.Check.ON_FIRE;
            case "op" -> Condition.Check.OP;
            case "alive" -> Condition.Check.ALIVE;
            case "blocking" -> Condition.Check.BLOCKING;
            case "gliding", "elytra" -> Condition.Check.GLIDING;
            case "swimming" -> Condition.Check.SWIMMING;
            default -> null;
        };
    }

    private record ParsedAnimArg(@Nullable Expression nameExpr, String kindHint, boolean offhand, int end) {
    }

    /**
     * Разбирает тег анимации строго для PlayerAnimatorAPI:
     * {@code [a|an|any] [player] animation|anim [<id>]}.
     * Никогда не принимает {@code geo}, {@code entity}, {@code mob}, {@code block}, {@code item}.
     */
    @Nullable
    private ParsedAnimArg parsePlayerAnimTag(List<Token> t, int at, boolean requireName) throws ParseException {
        int cur = at;
        if (word(t, cur).equals("a") || word(t, cur).equals("an") || word(t, cur).equals("any")) {
            cur++;
        }
        String cw = word(t, cur);
        if (cw.equals("player")) {
            cur++;
        } else if (cw.equals("geo") || cw.equals("entity") || cw.equals("mob") || cw.equals("block") || cw.equals("item")) {
            return null;
        }
        if (!word(t, cur).equals("animation") && !word(t, cur).equals("anim")) {
            return null;
        }
        cur++;
        Expression nameExpr = null;
        if (cur < t.size() && !isJoin(word(t, cur))) {
            ExprParser.Parsed np = ExprParser.parseAtom(t, cur);
            nameExpr = np.expression();
            cur = np.end();
        }
        if (requireName && nameExpr == null) {
            return null;
        }
        return new ParsedAnimArg(nameExpr, "player", false, cur);
    }

    /**
     * Разбирает тег анимации строго для GeckoLib (всегда требует ключевое слово {@code geo}!):
     * {@code [a|an|any] geo [entity|mob|block|item] animation|anim [<name>] [in offhand|mainhand]}.
     */
    @Nullable
    private ParsedAnimArg parseGeoAnimTag(List<Token> t, int at, boolean requireName, String expectedSubKind) throws ParseException {
        int cur = at;
        if (word(t, cur).equals("a") || word(t, cur).equals("an") || word(t, cur).equals("any")) {
            cur++;
        }
        if (!word(t, cur).equals("geo")) {
            return null;
        }
        cur++;
        String subHint = "";
        String cw = word(t, cur);
        if (cw.equals("entity") || cw.equals("mob")) {
            if (!"entity".equals(expectedSubKind) && !expectedSubKind.isEmpty()) return null;
            subHint = "entity";
            cur++;
        } else if (cw.equals("block")) {
            if (!"block".equals(expectedSubKind) && !expectedSubKind.isEmpty()) return null;
            subHint = "block";
            cur++;
        } else if (cw.equals("item")) {
            if (!"item".equals(expectedSubKind) && !expectedSubKind.isEmpty()) return null;
            subHint = "item";
            cur++;
        } else if (cw.equals("player")) {
            return null;
        }
        if (!word(t, cur).equals("animation") && !word(t, cur).equals("anim")) {
            return null;
        }
        cur++;
        Expression nameExpr = null;
        if (cur < t.size() && !isJoin(word(t, cur)) && !word(t, cur).equals("in")
                && !word(t, cur).equals("offhand") && !word(t, cur).equals("off-hand")
                && !word(t, cur).equals("mainhand")) {
            ExprParser.Parsed np = ExprParser.parseAtom(t, cur);
            nameExpr = np.expression();
            cur = np.end();
        }
        if (requireName && nameExpr == null) {
            return null;
        }
        boolean off = false;
        if ("item".equals(expectedSubKind) || "item".equals(subHint)) {
            if (word(t, cur).equals("in") && (word(t, cur + 1).equals("offhand") || word(t, cur + 1).equals("off-hand"))) {
                off = true;
                cur += 2;
            } else if (word(t, cur).equals("offhand") || word(t, cur).equals("off-hand")) {
                off = true;
                cur++;
            } else if (word(t, cur).equals("in") && (word(t, cur + 1).equals("mainhand") || word(t, cur + 1).equals("hand"))) {
                cur += 2;
            } else if (word(t, cur).equals("mainhand")) {
                cur++;
            }
        }
        return new ParsedAnimArg(nameExpr, subHint.isEmpty() ? "geo" : subHint, off, cur);
    }

    /** Разбирает хвост состояния анимации: is/has [not] playing|started|finished|ended | exists | does not exist. */
    @Nullable
    private static int[] parseAnimStateTail(List<Token> t, int stateIdx, boolean allowExists) {
        if (stateIdx < 0 || stateIdx >= t.size()) return null;
        String stHead = word(t, stateIdx);
        if (allowExists) {
            if (stHead.equals("exists") && (stateIdx + 1 == t.size() || isJoin(word(t, stateIdx + 1)))) {
                return new int[]{Condition.AnimState.EXISTS.ordinal(), 0, stateIdx + 1};
            }
            if (stHead.equals("does") && word(t, stateIdx + 1).equals("not") && word(t, stateIdx + 2).equals("exist")
                    && (stateIdx + 3 == t.size() || isJoin(word(t, stateIdx + 3)))) {
                return new int[]{Condition.AnimState.EXISTS.ordinal(), 1, stateIdx + 3};
            }
        }
        boolean neg = false;
        int kwIdx = -1;
        if (stHead.equals("is") || stHead.equals("has")) {
            neg = word(t, stateIdx + 1).equals("not");
            kwIdx = neg ? stateIdx + 2 : stateIdx + 1;
        } else if (stHead.equals("did") && word(t, stateIdx + 1).equals("not")) {
            neg = true;
            kwIdx = stateIdx + 2;
        } else {
            return null;
        }
        String kw = word(t, kwIdx);
        Condition.AnimState animState = switch (kw) {
            case "playing", "running", "active" -> Condition.AnimState.PLAYING;
            case "started", "start", "began", "begun" -> Condition.AnimState.STARTED;
            case "finished", "finish", "ended", "end", "stopped", "done", "completed" -> Condition.AnimState.FINISHED;
            default -> null;
        };
        if (animState == null) return null;
        return new int[]{animState.ordinal(), neg ? 1 : 0, kwIdx + 1};
    }

    /**
     * Отдельный синтаксис условий СТРОГО для PlayerAnimatorAPI (без смешивания с GeckoLib):
     * - [player] animation "<id>" exists / does not exist
     * - [player] animation ["<id>"] of <player> is [not] playing | has [not] started | has [not] finished|ended
     */
    @Nullable
    private ParsedCond tryParsePlayerAnimationCondition(List<Token> t, int i) throws ParseException {
        int cur = i;
        String w0 = word(t, cur);
        if (w0.equals("player")) {
            if (word(t, cur + 1).equals("animation") || word(t, cur + 1).equals("anim")) {
                cur++;
            } else {
                return null;
            }
        }
        if (!word(t, cur).equals("animation") && !word(t, cur).equals("anim")) {
            return null;
        }
        cur++;
        Expression nameExpr = null;
        if (cur < t.size() && !word(t, cur).equals("of")) {
            ExprParser.Parsed np = ExprParser.parseAtom(t, cur);
            nameExpr = np.expression();
            cur = np.end();
        }
        // 1) [player] animation "<id>" exists / does not exist
        if (nameExpr != null) {
            if (word(t, cur).equals("exists") && (cur + 1 == t.size() || isJoin(word(t, cur + 1)))) {
                return new ParsedCond(new Condition.PlayerAnimExists(nameExpr, false), cur + 1);
            }
            if (word(t, cur).equals("does") && word(t, cur + 1).equals("not") && word(t, cur + 2).equals("exist")
                    && (cur + 3 == t.size() || isJoin(word(t, cur + 3)))) {
                return new ParsedCond(new Condition.PlayerAnimExists(nameExpr, true), cur + 3);
            }
        }
        // 2) [player] animation ["<id>"] of <player> <state>
        if (!word(t, cur).equals("of")) {
            return null;
        }
        int subjIdx = cur + 1;
        // Отсекаем блоки/сущности — это не PlayerAnimator!
        if ((word(t, subjIdx).equals("targeted") && (word(t, subjIdx + 1).equals("block") || word(t, subjIdx + 1).equals("entity")))
                || word(t, subjIdx).equals("block") || word(t, subjIdx).equals("loop-block")
                || word(t, subjIdx).equals("event-block") || word(t, subjIdx).equals("loop-entity")
                || word(t, subjIdx).equals("event-entity")) {
            return null;
        }
        TargetParser.Parsed tp = TargetParser.parse(t, subjIdx);
        if (tp == null) {
            return null;
        }
        int[] tail = parseAnimStateTail(t, tp.end(), false);
        if (tail == null) {
            return null;
        }
        Condition.AnimState animState = Condition.AnimState.values()[tail[0]];
        boolean neg = tail[1] != 0;
        return new ParsedCond(new Condition.PlayerAnimCheck(tp.target(), nameExpr, animState, neg), finish(t, tail[2]));
    }

    /**
     * Отдельный синтаксис условий СТРОГО для GeckoLib (мобы/сущности, блоки, предметы, пропы):
     * - geo [entity|mob] animation ["<name>"] of <entity> is [not] playing | has [not] started | has [not] finished|ended | exists
     * - geo [block] animation ["<name>"] of <targeted block | loop-block | event-block | block at <loc>> is [not] playing | has [not] started | has [not] finished|ended | exists
     * - geo [item] animation ["<name>"] of <player>'s tool|offhand | of <player> [mainhand|offhand] is [not] playing | has [not] started | has [not] finished|ended | exists
     * - [geo] prop "<slot>" animation ["<name>"] of <entity> is [not] playing | has [not] started | has [not] finished|ended | exists
     */
    @Nullable
    private ParsedCond tryParseGeoAnimationCondition(List<Token> t, int i) throws ParseException {
        boolean startsWithProp = word(t, i).equals("prop");
        if (!word(t, i).equals("geo") && !startsWithProp) {
            return null;
        }
        int cur = startsWithProp ? i : i + 1;
        String subHint = "";
        Expression propSlotExpr = null;
        String w1 = word(t, cur);
        if (w1.equals("entity") || w1.equals("mob")) {
            subHint = "entity";
            cur++;
        } else if (w1.equals("block") || w1.equals("item")) {
            subHint = w1;
            cur++;
        } else if (w1.equals("prop")) {
            subHint = "prop";
            cur++;
            if (cur < t.size() && !word(t, cur).equals("animation") && !word(t, cur).equals("anim") && !word(t, cur).equals("of")) {
                ExprParser.Parsed sp = ExprParser.parseAtom(t, cur);
                propSlotExpr = sp.expression();
                cur = sp.end();
            }
            if (propSlotExpr == null) {
                propSlotExpr = new Expression.Text("default");
            }
            // Поддержка формы: [geo] prop "<slot>" of <entity> is [not] playing [geo] animation ["<name>"]
            if (word(t, cur).equals("of")) {
                TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, cur + 1);
                if (pe != null) {
                    int stIdx = pe.end();
                    boolean neg = false;
                    boolean ok = false;
                    Condition.AnimState st = Condition.AnimState.PLAYING;
                    if (word(t, stIdx).equals("is") || word(t, stIdx).equals("isn't") || word(t, stIdx).equals("isnt")) {
                        if (word(t, stIdx).equals("isn't") || word(t, stIdx).equals("isnt")) {
                            neg = true;
                            stIdx++;
                        } else {
                            stIdx++;
                            if (word(t, stIdx).equals("not")) {
                                neg = true;
                                stIdx++;
                            }
                        }
                        if (word(t, stIdx).equals("playing")) {
                            stIdx++;
                            if (word(t, stIdx).equals("geo")) stIdx++;
                            if (word(t, stIdx).equals("animation") || word(t, stIdx).equals("anim")) {
                                stIdx++;
                                ok = true;
                            }
                        }
                    } else if (word(t, stIdx).equals("has") || word(t, stIdx).equals("doesn't") || word(t, stIdx).equals("doesnt")) {
                        st = Condition.AnimState.EXISTS;
                        if (word(t, stIdx).equals("has")) {
                            stIdx++;
                            if (word(t, stIdx).equals("not") || word(t, stIdx).equals("no")) {
                                neg = true;
                                stIdx++;
                            }
                        } else {
                            neg = true;
                            stIdx++;
                            if (word(t, stIdx).equals("have")) stIdx++;
                        }
                        if (word(t, stIdx).equals("geo")) stIdx++;
                        if (word(t, stIdx).equals("animation") || word(t, stIdx).equals("anim")) {
                            stIdx++;
                            ok = true;
                        }
                    }
                    if (ok) {
                        Expression pAnimName = null;
                        if (stIdx < t.size() && !isJoin(word(t, stIdx))) {
                            ExprParser.Parsed np = ExprParser.parseAtom(t, stIdx);
                            pAnimName = np.expression();
                            stIdx = np.end();
                        }
                        return new ParsedCond(new Condition.GeoPropAnimCheck(pe.target(), propSlotExpr, pAnimName, st, neg), finish(t, stIdx));
                    }
                }
            }
        }
        if (!word(t, cur).equals("animation") && !word(t, cur).equals("anim")) {
            return null;
        }
        cur++;
        Expression nameExpr = null;
        if (cur < t.size() && !word(t, cur).equals("of")) {
            ExprParser.Parsed np = ExprParser.parseAtom(t, cur);
            nameExpr = np.expression();
            cur = np.end();
        }
        if (!word(t, cur).equals("of")) {
            return null;
        }
        int subjIdx = cur + 1;
        String subjKind = "";
        Expression blockLoc = null;
        Target playerTgt = null;
        EntityTarget entityTgt = null;
        boolean offhand = false;
        int stateIdx = -1;

        // 0) Проп (если subHint == "prop")
        if ("prop".equals(subHint)) {
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, subjIdx);
            if (pe != null) {
                subjKind = "prop";
                entityTgt = pe.target();
                stateIdx = pe.end();
            }
        }

        // 1) Блок (если subHint пуст или "block")
        if (subHint.isEmpty() || "block".equals(subHint)) {
            if (word(t, subjIdx).equals("targeted") && word(t, subjIdx + 1).equals("block")) {
                subjKind = "block";
                blockLoc = new Expression.Look("loc-block");
                stateIdx = subjIdx + 2;
            } else if (word(t, subjIdx).equals("loop-block") || word(t, subjIdx).equals("loop_block") || word(t, subjIdx).equals("%loop-block%")) {
                subjKind = "block";
                blockLoc = new Expression.Look("loc-loop-block");
                stateIdx = subjIdx + 1;
            } else if (word(t, subjIdx).equals("event-block") || word(t, subjIdx).equals("event_block") || word(t, subjIdx).equals("clicked-block")) {
                subjKind = "block";
                blockLoc = new Expression.Look("loc-event-block");
                stateIdx = subjIdx + 1;
            } else if ((word(t, subjIdx).equals("clicked") || word(t, subjIdx).equals("event")) && word(t, subjIdx + 1).equals("block")) {
                subjKind = "block";
                blockLoc = new Expression.Look("loc-event-block");
                stateIdx = subjIdx + 2;
            } else if (word(t, subjIdx).equals("block") && word(t, subjIdx + 1).equals("at")) {
                ExprParser.Parsed lp = ExprParser.parseAtom(t, subjIdx + 2);
                subjKind = "block";
                blockLoc = lp.expression();
                stateIdx = lp.end();
            } else if ("block".equals(subHint)) {
                ExprParser.Parsed lp = ExprParser.parseAtom(t, subjIdx);
                subjKind = "block";
                blockLoc = lp.expression();
                stateIdx = lp.end();
            }
        }
        // 2) Предмет в руке (если subHint пуст или "item")
        if (subjKind.isEmpty() && (subHint.isEmpty() || "item".equals(subHint))) {
            if ((word(t, subjIdx).equals("held") && word(t, subjIdx + 1).equals("item") && word(t, subjIdx + 2).equals("of"))
                    || ((word(t, subjIdx).equals("tool") || word(t, subjIdx).equals("offhand") || word(t, subjIdx).equals("mainhand"))
                    && word(t, subjIdx + 1).equals("of"))) {
                offhand = word(t, subjIdx).equals("offhand");
                int pStart = word(t, subjIdx).equals("held") ? subjIdx + 3 : subjIdx + 2;
                TargetParser.Parsed tp = TargetParser.parse(t, pStart);
                if (tp != null) {
                    subjKind = "item";
                    playerTgt = tp.target();
                    stateIdx = tp.end();
                }
            }
            if (subjKind.isEmpty() && subjIdx + 1 < t.size() && word(t, subjIdx).endsWith("'s")) {
                String subProp = word(t, subjIdx + 1);
                if (subProp.equals("tool") || subProp.equals("mainhand") || subProp.equals("offhand") || subProp.equals("off-hand")) {
                    String base = word(t, subjIdx);
                    base = base.substring(0, base.length() - 2);
                    TargetParser.Parsed tp = TargetParser.parse(List.of(new Token(base, false)), 0);
                    if (tp != null) {
                        subjKind = "item";
                        playerTgt = tp.target();
                        offhand = subProp.startsWith("off");
                        stateIdx = subjIdx + 2;
                    }
                }
            }
            if (subjKind.isEmpty() && "item".equals(subHint)) {
                TargetParser.Parsed tp = TargetParser.parse(t, subjIdx);
                if (tp != null) {
                    subjKind = "item";
                    playerTgt = tp.target();
                    stateIdx = tp.end();
                    if (word(t, stateIdx).equals("in") && (word(t, stateIdx + 1).equals("offhand") || word(t, stateIdx + 1).equals("off-hand"))) {
                        offhand = true;
                        stateIdx += 2;
                    } else if (word(t, stateIdx).equals("offhand") || word(t, stateIdx).equals("off-hand")) {
                        offhand = true;
                        stateIdx++;
                    } else if (word(t, stateIdx).equals("in") && (word(t, stateIdx + 1).equals("mainhand") || word(t, stateIdx + 1).equals("hand"))) {
                        stateIdx += 2;
                    } else if (word(t, stateIdx).equals("mainhand") || word(t, stateIdx).equals("tool")) {
                        stateIdx++;
                    }
                }
            }
        }
        // 3) Geo-сущность / моб (если subHint пуст или "entity")
        if (subjKind.isEmpty() && (subHint.isEmpty() || "entity".equals(subHint))) {
            int entStart = subjIdx;
            if (word(t, entStart).equals("entity") || word(t, entStart).equals("mob")) {
                entStart++;
            }
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, entStart);
            if (pe != null) {
                subjKind = "entity";
                entityTgt = pe.target();
                stateIdx = pe.end();
            }
        }
        if (subjKind.isEmpty() || stateIdx < 0 || stateIdx >= t.size()) {
            return null;
        }
        int[] tail = parseAnimStateTail(t, stateIdx, nameExpr != null);
        if (tail == null) {
            return null;
        }
        Condition.AnimState animState = Condition.AnimState.values()[tail[0]];
        boolean neg = tail[1] != 0;
        Condition cond = switch (subjKind) {
            case "block" -> new Condition.GeoBlockAnimCheck(blockLoc, nameExpr, animState, neg);
            case "item" -> new Condition.GeoItemAnimCheck(playerTgt, offhand, nameExpr, animState, neg);
            case "prop" -> new Condition.GeoPropAnimCheck(entityTgt, propSlotExpr, nameExpr, animState, neg);
            default -> new Condition.GeoEntityAnimCheck(entityTgt, nameExpr, animState, neg);
        };
        return new ParsedCond(cond, finish(t, tail[2]));
    }

    /** Конец условия игрока: дальше только and/or или конец строки. */
    private static int finish(List<Token> t, int end) throws ParseException {
        if (end < t.size() && !isJoin(word(t, end))) {
            throw new ParseException("лишний текст в условии: '" + t.get(end).value() + "'");
        }
        return end;
    }

    private static boolean isJoin(String w) {
        return w.equals("and") || w.equals("or");
    }

    private static GameType modeOf(String w) {
        return switch (w) {
            case "survival" -> GameType.SURVIVAL;
            case "creative" -> GameType.CREATIVE;
            case "adventure" -> GameType.ADVENTURE;
            case "spectator" -> GameType.SPECTATOR;
            default -> null;
        };
    }

    /** every 5 seconds / every minute / every tick / every 10 ticks / every 1 hour → тики. */
    private static int parsePeriod(String rest) throws ParseException {
        List<Token> t = Tokenizer.tokenize(rest);
        if (t.size() == 1) {
            return switch (word(t, 0)) {
                case "tick", "ticks" -> 1;
                case "second", "seconds", "sec", "secs" -> 20;
                case "minute", "minutes", "min", "mins" -> 1200;
                case "hour", "hours", "hr", "hrs" -> 72000;
                default -> throw new ParseException("нужно: every <число> seconds|minutes|ticks|hours  или  every second|minute|tick|hour");
            };
        }
        Long tsMs = com.scriptcraft.script.runtime.ScriptTimespan.parseText(rest);
        if (tsMs != null) {
            int ticks = (int) Math.round(tsMs / 50.0);
            if (ticks < 1) {
                throw new ParseException("период должен быть хотя бы 1 тик");
            }
            if (ticks > 20 * 3600) {
                throw new ParseException("период 'every' не длиннее часа");
            }
            return ticks;
        }
        if (t.size() != 2) {
            throw new ParseException("нужно: every 5 seconds");
        }
        ExprParser.Parsed amount = ExprParser.parseNoTimespan(t, 0);
        if (amount.end() != 1) {
            throw new ParseException("нужно: every <число> seconds|minutes|ticks");
        }
        if (!(amount.expression() instanceof Expression.Literal lit) || !(lit.value() instanceof Double)) {
            throw new ParseException("период 'every' задаётся числом, например every 5 seconds");
        }
        int per = switch (word(t, 1)) {
            case "tick", "ticks" -> 1;
            case "second", "seconds", "sec", "secs" -> 20;
            case "minute", "minutes", "min", "mins" -> 1200;
            case "hour", "hours", "hr", "hrs" -> 72000;
            default -> throw new ParseException("единица времени: ticks, seconds, minutes или hours");
        };
        int ticks = (int) Math.round(((Double) lit.value()) * per);
        if (ticks < 1) {
            throw new ParseException("период должен быть хотя бы 1 тик");
        }
        if (ticks > 20 * 3600) {
            throw new ParseException("период 'every' не длиннее часа");
        }
        return ticks;
    }

    /** wait 2 seconds / wait 10 ticks / wait 1 minute / wait {timespan} — приостанавливает выполнение блока. */
    private Action parseWait(Line line) throws ParseException {
        List<Token> t = Tokenizer.tokenize(line.text());
        if (t.size() < 2) {
            throw new ParseException("нужно: wait <число> seconds|ticks|minutes  или  wait <timespan>");
        }
        // Сначала пробуем полное выражение-timespan (wait 10 seconds, wait 1 minute 30 seconds, wait {_delay})
        ExprParser.Parsed full = ExprParser.parse(t, 1);
        if (full.end() == t.size()) {
            if (full.expression() instanceof Expression.TimespanExpr
                    || full.expression() instanceof Expression.MathBinary
                    || full.expression() instanceof Expression.Variable
                    || full.expression() instanceof Expression.Local
                    || full.expression() instanceof Expression.Arg
                    || full.expression() instanceof Expression.ParsedAs) {
                return new Actions.Wait(full.expression(), 0);
            }
        }
        String unit = word(t, t.size() - 1);
        int per = switch (unit) {
            case "t", "tick", "ticks" -> 1;
            case "s", "second", "seconds", "sec", "secs" -> 20;
            case "m", "minute", "minutes", "min", "mins" -> 1200;
            default -> throw new ParseException("единица времени: ticks, seconds или minutes");
        };
        ExprParser.Parsed amount = ExprParser.parseNoTimespan(t, 1);
        if (amount.end() != t.size() - 1) {
            throw new ParseException("нужно: wait <число> seconds|ticks|minutes");
        }
        return new Actions.Wait(amount.expression(), per);
    }

    private static boolean canAttachElse(Actions.If root) {
        if (root.otherwise().isEmpty()) {
            return true;
        }
        if (root.otherwise().size() == 1 && root.otherwise().get(0) instanceof Actions.If child) {
            return canAttachElse(child);
        }
        return false;
    }

    private static Actions.If attachElseIf(Actions.If root, Actions.If next) {
        if (root.otherwise().size() == 1 && root.otherwise().get(0) instanceof Actions.If child) {
            return new Actions.If(root.condition(), root.then(), List.of(attachElseIf(child, next)));
        }
        return new Actions.If(root.condition(), root.then(), List.of(next));
    }

    private static Actions.If attachElse(Actions.If root, List<Action> elseBody) {
        if (root.otherwise().size() == 1 && root.otherwise().get(0) instanceof Actions.If child) {
            return new Actions.If(root.condition(), root.then(), List.of(attachElse(child, elseBody)));
        }
        return new Actions.If(root.condition(), root.then(), elseBody);
    }

    /** Токен -> значение: "текст", {переменная}, число, true/false, иначе слово как текст. */
    static Expression expression(Token token) {
        String v = token.value();
        if (token.quoted()) {
            return new Expression.Text(v);
        }
        if (v.length() > 2 && v.startsWith("{") && v.endsWith("}")) {
            return new Expression.Variable(v.substring(1, v.length() - 1));
        }
        if (NUMBER.matcher(v).matches()) {
            return new Expression.Literal(Double.parseDouble(v));
        }
        if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")) {
            return new Expression.Literal(Boolean.parseBoolean(v.toLowerCase(Locale.ROOT)));
        }
        Expression named = namedWord(v);
        return named != null ? named : new Expression.Text(v);
    }

    /** script, arg-1, player-argument, параметр текущей функции — одно слово, которое не является текстом. */
    @Nullable
    static Expression namedWord(String raw) {
        String w = raw.toLowerCase(Locale.ROOT);
        if (localType(w) != null) {
            String key = w;
            if (key.length() > 2 && key.startsWith("%") && key.endsWith("%")) {
                key = key.substring(1, key.length() - 1);
            }
            return new Expression.Local(key);
        }
        String strippedWord = (w.length() > 2 && w.startsWith("%") && w.endsWith("%")) ? w.substring(1, w.length() - 1).strip() : w;
        if (strippedWord.equals("script")) {
            return new Expression.Script();
        }
        String cleanLoop = strippedWord;
        if (cleanLoop.startsWith("loop_") || (cleanLoop.startsWith("loop-") && cleanLoop.indexOf('_') >= 0)) {
            cleanLoop = cleanLoop.replace('_', '-');
        }
        if (cleanLoop.equals("loop-block")) {
            return new Expression.Look("loop-block");
        }
        if (cleanLoop.equals("loop-location")) {
            return new Expression.Look("loc-loop-block");
        }
        if (cleanLoop.equals("loop-entity")) {
            return new Expression.Look("loop-entity");
        }
        if (cleanLoop.matches("loop-(?:value|index|number|player|world|block|location|x|y|z|entity|entity-uuid|item|slot)(?:-[1-9]\\d*)?")) {
            return new Expression.EventValue(cleanLoop);
        }
        java.util.regex.Matcher index = java.util.regex.Pattern.compile("arg(?:ument)?-?(\\d+)").matcher(strippedWord);
        if (index.matches()) {
            int n = Integer.parseInt(index.group(1));
            return n > 0 ? new Expression.Arg(n, null) : null;
        }
        if (strippedWord.equals("args") || strippedWord.equals("arguments")) {
            return new Expression.EventValue("args");
        }
        if (strippedWord.endsWith("-argument")) {
            com.scriptcraft.script.runtime.ArgType type = com.scriptcraft.script.runtime.ArgType.parse(
                    strippedWord.substring(0, strippedWord.length() - "-argument".length()));
            if (type != null) {
                return new Expression.Arg(0, type);
            }
        }
        return null;
    }

    /** Токен {имя} -> "имя" (без скобок, регистр сохраняется). */
    private static String variableName(List<Token> t, int i) throws ParseException {
        if (i < t.size() && !t.get(i).quoted()) {
            String v = t.get(i).value();
            if (v.length() > 2 && v.startsWith("{") && v.endsWith("}")) {
                return v.substring(1, v.length() - 1);
            }
        }
        throw new ParseException("ожидается переменная в фигурных скобках, например {coins::%player%}");
    }

    private static boolean isVariableToken(Token token) {
        if (token.quoted()) {
            return false;
        }
        String value = token.value();
        return value.length() > 2 && value.startsWith("{") && value.endsWith("}");
    }

    private static ParseException addSyntax(boolean remove) {
        return remove
                ? new ParseException("need: remove <value> from {name}", "нужно: remove <значение> from {имя}")
                : new ParseException("need: add <value> to {name}", "нужно: add <значение> to {имя}");
    }

    private static boolean looksLikeAttributeSpec(List<Token> t, int idx) {
        if (idx >= t.size()) return false;
        String w = word(t, idx);
        if (w.equals("attribute") || w.equals("attribute_max") || w.equals("attribute-max")
                || w.equals("attribute_min") || w.equals("attribute-min")) {
            return true;
        }
        if (w.equals("max") || w.equals("maximum") || w.equals("min") || w.equals("minimum") || w.equals("all")) {
            String next = word(t, idx + 1);
            return next.equals("attribute") || (next.equals("of") && word(t, idx + 2).equals("attribute"));
        }
        return false;
    }

    private record ParsedAttrSpec(String id, TargetParser.ParsedEntity target,
                                  com.scriptcraft.script.runtime.ScriptAttributes.Field field) {
    }

    private static ParsedAttrSpec parseAttributeSpec(List<Token> t, int idx) throws ParseException {
        String w = word(t, idx);
        var field = com.scriptcraft.script.runtime.ScriptAttributes.Field.VALUE;
        int attrPos = idx;
        if (w.equals("attribute_max") || w.equals("attribute-max")) {
            field = com.scriptcraft.script.runtime.ScriptAttributes.Field.MAX;
        } else if (w.equals("attribute_min") || w.equals("attribute-min")) {
            field = com.scriptcraft.script.runtime.ScriptAttributes.Field.MIN;
        } else if (w.equals("max") || w.equals("maximum")) {
            field = com.scriptcraft.script.runtime.ScriptAttributes.Field.MAX;
            attrPos = word(t, idx + 1).equals("of") ? idx + 2 : idx + 1;
        } else if (w.equals("min") || w.equals("minimum")) {
            field = com.scriptcraft.script.runtime.ScriptAttributes.Field.MIN;
            attrPos = word(t, idx + 1).equals("of") ? idx + 2 : idx + 1;
        } else if (w.equals("all")) {
            field = com.scriptcraft.script.runtime.ScriptAttributes.Field.ALL;
            attrPos = word(t, idx + 1).equals("of") ? idx + 2 : idx + 1;
        }
        if (attrPos + 1 >= t.size()) {
            throw new ParseException(
                    "expected attribute \"id\" of <entity> (e.g. set attribute \"armor\" of player to 10)",
                    "нужно: attribute \"id\" of <сущность> (например: set attribute \"armor\" of player to 10)");
        }
        String id = t.get(attrPos + 1).value().strip().toLowerCase(Locale.ROOT);
        int cur = attrPos + 2;
        if (field == com.scriptcraft.script.runtime.ScriptAttributes.Field.VALUE) {
            String post = word(t, cur);
            if (post.equals("max") || post.equals("maximum")) {
                field = com.scriptcraft.script.runtime.ScriptAttributes.Field.MAX;
                cur++;
            } else if (post.equals("min") || post.equals("minimum")) {
                field = com.scriptcraft.script.runtime.ScriptAttributes.Field.MIN;
                cur++;
            } else if (post.equals("all")) {
                field = com.scriptcraft.script.runtime.ScriptAttributes.Field.ALL;
                cur++;
            }
        }
        if (!word(t, cur).equals("of")) {
            throw new ParseException(
                    "expected 'of <entity>' after attribute \"" + id + "\"",
                    "ожидается 'of <сущность>' после attribute \"" + id + "\"");
        }
        var target = TargetParser.parseEntity(t, cur + 1);
        if (target == null) {
            throw new ParseException(
                    "expected an entity target after 'of' for attribute \"" + id + "\"",
                    "ожидается сущность после 'of' для атрибута \"" + id + "\"");
        }
        return new ParsedAttrSpec(id, target, field);
    }

    @Nullable
    private static Action tryParseAttributeAction(String head, List<Token> t) throws ParseException {
        boolean isSet = head.equals("set");
        boolean isAdd = head.equals("add");
        boolean isSub = head.equals("remove") || head.equals("subtract");
        boolean isReset = head.equals("reset");
        if (!isSet && !isAdd && !isSub && !isReset) {
            return null;
        }
        // Форма 1: set|add|remove|subtract|reset [max|min|all] attribute "<id>" [max|min|all] of <entity> [to|by <n>]
        if (looksLikeAttributeSpec(t, 1)) {
            ParsedAttrSpec spec = parseAttributeSpec(t, 1);
            int end = spec.target().end();
            if (isReset) {
                if (end != t.size()) {
                    throw new ParseException("reset attribute does not take a value", "reset attribute не принимает значение");
                }
                return new com.scriptcraft.script.runtime.ScriptAttributes.Change(
                        spec.id(), spec.target().target(), spec.field(), "reset", null);
            }
            if (spec.field() == com.scriptcraft.script.runtime.ScriptAttributes.Field.ALL) {
                throw new ParseException("'all' is only valid with reset attribute", "'all' допустимо только с reset attribute");
            }
            String expectedPrep = isSet ? "to" : "by";
            if (!word(t, end).equals(expectedPrep)) {
                throw new ParseException(
                        "expected set ... to <number>, add/remove ... by <number>, or reset without a value",
                        "ожидается set ... to <число>, add/remove ... by <число> или reset без значения");
            }
            var amount = ExprParser.parse(t, end + 1);
            if (amount.end() != t.size()) {
                throw new ParseException("unexpected trailing text after attribute value", "лишний текст после значения атрибута");
            }
            String op = isSet ? "set" : (isAdd ? "add" : "sub");
            return new com.scriptcraft.script.runtime.ScriptAttributes.Change(
                    spec.id(), spec.target().target(), spec.field(), op, amount.expression());
        }
        // Форма 2: add <n> to [max|min] attribute "<id>" of <entity> | remove|subtract <n> from [max|min] attribute "<id>" of <entity>
        if (isAdd || isSub) {
            String prep = isAdd ? "to" : "from";
            int depth = 0;
            for (int k = 2; k < t.size() - 2; k++) {
                Token tok = t.get(k);
                if (!tok.quoted()) {
                    String w = tok.value().toLowerCase(Locale.ROOT);
                    if (w.equals("(")) depth++;
                    else if (w.equals(")") && depth > 0) depth--;
                    else if (depth == 0 && w.equals(prep) && looksLikeAttributeSpec(t, k + 1)) {
                        List<Token> amtTokens = t.subList(1, k);
                        var amount = ExprParser.parse(amtTokens, 0);
                        if (amount.end() != amtTokens.size()) {
                            throw new ParseException("invalid number before '" + prep + "'", "некорректное число перед '" + prep + "'");
                        }
                        ParsedAttrSpec spec = parseAttributeSpec(t, k + 1);
                        if (spec.field() == com.scriptcraft.script.runtime.ScriptAttributes.Field.ALL) {
                            throw new ParseException("'all' is only valid with reset attribute", "'all' допустимо только с reset attribute");
                        }
                        if (spec.target().end() != t.size()) {
                            throw new ParseException("unexpected trailing text after attribute target", "лишний текст после цели атрибута");
                        }
                        return new com.scriptcraft.script.runtime.ScriptAttributes.Change(
                                spec.id(), spec.target().target(), spec.field(), isAdd ? "add" : "sub", amount.expression());
                    }
                }
            }
        }
        return null;
    }

    private record NumericPropMatch(String prop, EntityTarget target) {}

    /** Числовые изменяемые свойства (от длинных фраз к коротким) для add/remove/subtract/increase/decrease/multiply/divide/set/reset. */
    private static final Object[][] NUMERIC_MUTABLE_PROPS = {
            {new String[]{"max", "health"}, "max_health"},
            {new String[]{"max_health"}, "max_health"},
            {new String[]{"max-health"}, "max_health"},
            {new String[]{"max", "hp"}, "max_health"},
            {new String[]{"food", "level"}, "food"},
            {new String[]{"food_level"}, "food"},
            {new String[]{"food-level"}, "food"},
            {new String[]{"xp", "level"}, "level"},
            {new String[]{"xp_level"}, "level"},
            {new String[]{"xp-level"}, "level"},
            {new String[]{"exp", "level"}, "level"},
            {new String[]{"experience", "level"}, "level"},
            {new String[]{"walk", "speed"}, "walk_speed"},
            {new String[]{"walk_speed"}, "walk_speed"},
            {new String[]{"walk-speed"}, "walk_speed"},
            {new String[]{"walking", "speed"}, "walk_speed"},
            {new String[]{"fly", "speed"}, "fly_speed"},
            {new String[]{"fly_speed"}, "fly_speed"},
            {new String[]{"fly-speed"}, "fly_speed"},
            {new String[]{"flying", "speed"}, "fly_speed"},
            {new String[]{"air", "supply"}, "air"},
            {new String[]{"air_supply"}, "air"},
            {new String[]{"absorption", "hearts"}, "absorption"},
            {new String[]{"fire", "ticks"}, "fire_ticks"},
            {new String[]{"fire_ticks"}, "fire_ticks"},
            {new String[]{"fire-ticks"}, "fire_ticks"},
            {new String[]{"burn", "time"}, "fire_ticks"},
            {new String[]{"burn_time"}, "fire_ticks"},
            {new String[]{"fall", "distance"}, "fall_distance"},
            {new String[]{"fall_distance"}, "fall_distance"},
            {new String[]{"fall-distance"}, "fall_distance"},
            {new String[]{"body", "yaw"}, "body_yaw"},
            {new String[]{"body_yaw"}, "body_yaw"},
            {new String[]{"body", "rotation"}, "body_yaw"},
            {new String[]{"head", "yaw"}, "head_yaw"},
            {new String[]{"head_yaw"}, "head_yaw"},
            {new String[]{"head", "rotation"}, "head_yaw"},
            {new String[]{"visual", "scale"}, "visual_scale"},
            {new String[]{"visual_scale"}, "visual_scale"},
            {new String[]{"visual-scale"}, "visual_scale"},
            {new String[]{"step", "height"}, "step_height"},
            {new String[]{"step_height"}, "step_height"},
            {new String[]{"step-height"}, "step_height"},
            {new String[]{"reach", "distance"}, "reach"},
            {new String[]{"block", "reach"}, "reach"},
            {new String[]{"attack", "damage"}, "attack_damage"},
            {new String[]{"attack_damage"}, "attack_damage"},
            {new String[]{"attack-damage"}, "attack_damage"},
            {new String[]{"selected", "slot"}, "selected_slot"},
            {new String[]{"selected_slot"}, "selected_slot"},
            {new String[]{"held", "slot"}, "selected_slot"},
            {new String[]{"hotbar", "slot"}, "hotbar_slot"},
            {new String[]{"hotbar_slot"}, "hotbar_slot"},
            {new String[]{"x-coordinate"}, "x"},
            {new String[]{"y-coordinate"}, "y"},
            {new String[]{"z-coordinate"}, "z"},
            {new String[]{"x-coord"}, "x"},
            {new String[]{"y-coord"}, "y"},
            {new String[]{"z-coord"}, "z"},
            {new String[]{"health"}, "health"},
            {new String[]{"hp"}, "health"},
            {new String[]{"hunger"}, "food"},
            {new String[]{"food"}, "food"},
            {new String[]{"saturation"}, "saturation"},
            {new String[]{"level"}, "level"},
            {new String[]{"experience"}, "xp"},
            {new String[]{"xp"}, "xp"},
            {new String[]{"exp"}, "xp"},
            {new String[]{"oxygen"}, "air"},
            {new String[]{"air"}, "air"},
            {new String[]{"absorption"}, "absorption"},
            {new String[]{"yaw"}, "yaw"},
            {new String[]{"pitch"}, "pitch"},
            {new String[]{"scale"}, "scale"},
            {new String[]{"reach"}, "reach"},
            {new String[]{"gravity"}, "gravity"},
            {new String[]{"armor"}, "armor"},
            {new String[]{"armour"}, "armor"},
            {new String[]{"x"}, "x"},
            {new String[]{"y"}, "y"},
            {new String[]{"z"}, "z"}
    };

    /** Свойства, у которых для set/reset уже есть расширенные специализированные парсеры (с доп. флагами hitbox/keep_body). */
    private static final Set<String> DEDICATED_SET_RESET_PROPS = Set.of(
            "scale", "visual_scale", "reach", "step_height", "gravity", "yaw", "pitch", "body_yaw", "head_yaw"
    );

    @Nullable
    private static String matchNumericPropExact(List<Token> t, int from, int to) {
        int len = to - from;
        if (len <= 0) return null;
        for (Object[] row : NUMERIC_MUTABLE_PROPS) {
            String[] words = (String[]) row[0];
            if (words.length != len) continue;
            boolean ok = true;
            for (int j = 0; j < len; j++) {
                Token tok = t.get(from + j);
                if (tok.quoted() || !tok.value().equalsIgnoreCase(words[j])) {
                    ok = false;
                    break;
                }
            }
            if (ok) return (String) row[1];
        }
        return null;
    }

    /** Разбирает "<свойство> of <цель>" или "<цель>'s <свойство>" на диапазоне [from..to). */
    @Nullable
    private static NumericPropMatch parseNumericPropSpec(List<Token> t, int from, int to) {
        if (from >= to) return null;
        if (!t.get(from).quoted() && t.get(from).value().equalsIgnoreCase("the")) {
            from++;
            if (from >= to) return null;
        }
        // Вариант 1: <prop> of <target>
        for (Object[] row : NUMERIC_MUTABLE_PROPS) {
            String[] words = (String[]) row[0];
            int ofIdx = from + words.length;
            if (ofIdx + 1 >= to) continue;
            Token ofTok = t.get(ofIdx);
            if (ofTok.quoted() || !ofTok.value().equalsIgnoreCase("of")) continue;
            boolean ok = true;
            for (int j = 0; j < words.length; j++) {
                Token tok = t.get(from + j);
                if (tok.quoted() || !tok.value().equalsIgnoreCase(words[j])) {
                    ok = false;
                    break;
                }
            }
            if (!ok) continue;
            List<Token> targetSlice = t.subList(ofIdx + 1, to);
            try {
                TargetParser.ParsedEntity pe = TargetParser.parseEntity(targetSlice, 0);
                if (pe != null && pe.end() == targetSlice.size()) {
                    return new NumericPropMatch((String) row[1], pe.target());
                }
            } catch (ParseException ignored) {
            }
        }
        // Вариант 2: <target>'s <prop>  или  <target> 's <prop>
        for (int k = from; k < to - 1; k++) {
            Token tok = t.get(k);
            if (tok.quoted()) continue;
            String v = tok.value();
            if (v.equalsIgnoreCase("'s") && k > from) {
                String prop = matchNumericPropExact(t, k + 1, to);
                if (prop != null) {
                    List<Token> targetSlice = t.subList(from, k);
                    try {
                        TargetParser.ParsedEntity pe = TargetParser.parseEntity(targetSlice, 0);
                        if (pe != null && pe.end() == targetSlice.size()) {
                            return new NumericPropMatch(prop, pe.target());
                        }
                    } catch (ParseException ignored) {
                    }
                }
            } else if (v.length() > 2 && v.toLowerCase(Locale.ROOT).endsWith("'s")) {
                String prop = matchNumericPropExact(t, k + 1, to);
                if (prop != null) {
                    List<Token> targetSlice = new ArrayList<>(k - from + 1);
                    for (int j = from; j < k; j++) targetSlice.add(t.get(j));
                    targetSlice.add(new Token(v.substring(0, v.length() - 2), false));
                    try {
                        TargetParser.ParsedEntity pe = TargetParser.parseEntity(targetSlice, 0);
                        if (pe != null && pe.end() == targetSlice.size()) {
                            return new NumericPropMatch(prop, pe.target());
                        }
                    } catch (ParseException ignored) {
                    }
                }
            }
        }
        return null;
    }

    /**
     * Универсальная арифметика над ВСЕМИ числовыми свойствами игроков и сущностей (v1.5.8):
     * - add <expr> to <prop> of <target>  |  add <expr> to <target>'s <prop>
     * - remove|subtract <expr> from <prop> of <target>  |  remove|subtract <expr> from <target>'s <prop>
     * - increase|add|decrease|remove|subtract|multiply|divide <prop> of <target> by <expr>
     * - reset <prop> of <target>  |  set <prop> of <target> to <expr>
     */
    @Nullable
    private static Action tryParseNumericPropertyAction(String head, List<Token> t) throws ParseException {
        boolean isAdd = head.equals("add");
        boolean isSub = head.equals("remove") || head.equals("subtract");
        boolean isInc = head.equals("increase");
        boolean isDec = head.equals("decrease");
        boolean isMul = head.equals("multiply");
        boolean isDiv = head.equals("divide");
        boolean isReset = head.equals("reset");
        boolean isSet = head.equals("set");
        if (!isAdd && !isSub && !isInc && !isDec && !isMul && !isDiv && !isReset && !isSet) {
            return null;
        }
        if (t.size() < 3) return null;

        // 1. reset <prop> of <target> | reset <target>'s <prop>
        if (isReset) {
            NumericPropMatch m = parseNumericPropSpec(t, 1, t.size());
            if (m != null && !DEDICATED_SET_RESET_PROPS.contains(m.prop())) {
                return new Effects.ModifyNumericProperty(m.prop(), "reset", m.target(), null);
            }
            return null;
        }

        // 2. add <expr> to <propSpec>  |  remove|subtract <expr> from <propSpec>
        if (isAdd || isSub) {
            String prep = isAdd ? "to" : "from";
            int depth = 0;
            for (int k = 2; k < t.size() - 1; k++) {
                Token tok = t.get(k);
                if (!tok.quoted()) {
                    String w = tok.value().toLowerCase(Locale.ROOT);
                    if (w.equals("(")) depth++;
                    else if (w.equals(")") && depth > 0) depth--;
                    else if (depth == 0 && w.equals(prep)) {
                        NumericPropMatch m = parseNumericPropSpec(t, k + 1, t.size());
                        if (m != null) {
                            List<Token> amtTokens = t.subList(1, k);
                            ExprParser.Parsed amt = ExprParser.parse(amtTokens, 0);
                            if (amt.end() != amtTokens.size()) {
                                throw new ParseException(
                                        "invalid number before '" + prep + "' in property update",
                                        "некорректное число перед '" + prep + "' при изменении свойства");
                            }
                            return new Effects.ModifyNumericProperty(m.prop(), isAdd ? "add" : "sub", m.target(), amt.expression());
                        }
                    }
                }
            }
        }

        // 3. increase|add|decrease|remove|subtract|multiply|divide <propSpec> by <expr>
        if (isInc || isAdd || isDec || isSub || isMul || isDiv) {
            int depth = 0;
            for (int k = 2; k < t.size() - 1; k++) {
                Token tok = t.get(k);
                if (!tok.quoted()) {
                    String w = tok.value().toLowerCase(Locale.ROOT);
                    if (w.equals("(")) depth++;
                    else if (w.equals(")") && depth > 0) depth--;
                    else if (depth == 0 && w.equals("by")) {
                        NumericPropMatch m = parseNumericPropSpec(t, 1, k);
                        if (m != null) {
                            List<Token> amtTokens = t.subList(k + 1, t.size());
                            ExprParser.Parsed amt = ExprParser.parse(amtTokens, 0);
                            if (amt.end() != amtTokens.size()) {
                                throw new ParseException(
                                        "invalid number after 'by' in property update",
                                        "некорректное число после 'by' при изменении свойства");
                            }
                            String op = (isInc || isAdd) ? "add" : ((isDec || isSub) ? "sub" : (isMul ? "mul" : "div"));
                            return new Effects.ModifyNumericProperty(m.prop(), op, m.target(), amt.expression());
                        }
                    }
                }
            }
        }

        // 4. set <propSpec> to <expr> (для числовых свойств без спец. флагов — включая x/y/z, fire ticks, armor, мобов и т.д.)
        if (isSet) {
            int depth = 0;
            for (int k = 2; k < t.size() - 1; k++) {
                Token tok = t.get(k);
                if (!tok.quoted()) {
                    String w = tok.value().toLowerCase(Locale.ROOT);
                    if (w.equals("(")) depth++;
                    else if (w.equals(")") && depth > 0) depth--;
                    else if (depth == 0 && w.equals("to")) {
                        NumericPropMatch m = parseNumericPropSpec(t, 1, k);
                        if (m != null && !DEDICATED_SET_RESET_PROPS.contains(m.prop())) {
                            List<Token> amtTokens = t.subList(k + 1, t.size());
                            ExprParser.Parsed amt = ExprParser.parse(amtTokens, 0);
                            if (amt.end() != amtTokens.size()) {
                                throw new ParseException(
                                        "invalid value after 'to' in property update",
                                        "некорректное значение после 'to' при установке свойства");
                            }
                            return new Effects.ModifyNumericProperty(m.prop(), "set", m.target(), amt.expression());
                        }
                    }
                }
            }
        }

        return null;
    }

    private Action parseAction(Line line, List<Line> children) throws ParseException {
        String text = line.text();
        boolean hasBlock = text.endsWith(":");
        if (hasBlock) {
            text = text.substring(0, text.length() - 1);
        }
        List<Token> t = Tokenizer.tokenize(text);
        if (t.isEmpty()) {
            throw new ParseException("пустое действие");
        }
        String head = word(t, 0);

        if (hasBlock && !head.equals("open") && !head.equals("create") && !head.equals("update")
                && !head.equals("overlay") && !head.equals("attach")) {
            throw new ParseException("двоеточие допустимо только у 'open screen', 'update screen', 'overlay screen', 'attach screen', 'create hud', 'update hud', 'loop', 'if' и 'else'");
        }
        if (!hasBlock && !children.isEmpty()) {
            throw new ParseException("у этого действия не может быть вложенных строк");
        }

        Action v154Action = tryParseV154Action(head, t, hasBlock, children);
        if (v154Action != null) {
            return v154Action;
        }
        Action attrAction = tryParseAttributeAction(head, t);
        if (attrAction != null) {
            return attrAction;
        }
        Action numPropAction = tryParseNumericPropertyAction(head, t);
        if (numPropAction != null) {
            return numPropAction;
        }
        if (head.equals("leash") || head.equals("tether") || head.equals("tie")) {
            return parseLeashAction(t);
        }
        if (head.equals("unleash") || head.equals("untie")) {
            TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, 1);
            if (ent == null || ent.end() != t.size()) {
                throw new ParseException("нужно: unleash <сущность/игрок>");
            }
            return new Effects.UnleashEntity(ent.target());
        }
        if ((head.equals("release") || head.equals("remove") || head.equals("break")) && word(t, 1).equals("leash")) {
            int at = 2;
            if (word(t, at).equals("of") || word(t, at).equals("from")) {
                at++;
            }
            TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, at);
            if (ent == null || ent.end() != t.size()) {
                throw new ParseException("нужно: release leash of <сущность/игрок>");
            }
            return new Effects.UnleashEntity(ent.target());
        }
        if (head.equals("clear") && (word(t, 1).equals("leashes") || (word(t, 1).equals("all") && word(t, 2).equals("leashes")))) {
            return new Effects.ClearLeashes();
        }
        if (head.equals("set") && word(t, 1).equals("leash") && t.size() >= 6) {
            return parseSetLeashProp(t);
        }
        if ((head.equals("spawn") || head.equals("play"))
                && (word(t, 1).equals("vfx") || word(t, 1).equals("fx"))) {
            return parseCustomParticleAction(t, "play", 2);
        }
        if (head.equals("play") && (word(t, 1).equals("particle") || word(t, 1).equals("particles"))) {
            return parseCustomParticleAction(t, "play", 2);
        }
        if ((head.equals("spawn") || head.equals("play")) && (word(t, 1).equals("custom") || word(t, 1).equals("defined"))
                && (word(t, 2).equals("particle") || word(t, 2).equals("particles") || word(t, 2).equals("vfx") || word(t, 2).equals("fx"))) {
            return parseCustomParticleAction(t, "play", 3);
        }
        if (head.equals("spawn") && (word(t, 1).equals("particle") || word(t, 1).equals("particles")
                || (word(t, 1).equals("colored") && (word(t, 2).equals("particle") || word(t, 2).equals("particles"))))) {
            return parseSpawnParticle(t);
        }
        if (head.equals("spawn") && word(t, 1).equals("entity")) {
            return parseSpawnEntity(t);
        }
        if (head.equals("spawn") && word(t, 1).equals("geo")) {
            return parseSpawnGeoEntity(t);
        }
        if (head.equals("spawn") && word(t, 1).equals("npc")) {
            return parseSpawnNpc(t);
        }
        if ((head.equals("remove") || head.equals("delete")) && word(t, 1).equals("npc") && t.size() >= 3) {
            ExprParser.Parsed id = ExprParser.parse(t, 2);
            return new Effects.NpcAction("remove", id.expression(), null, null, null, null, null, null, null, null, null, null, null, null);
        }
        if ((head.equals("clear") || head.equals("remove"))
                && ((word(t, 1).equals("all") && word(t, 2).equals("npcs")) || word(t, 1).equals("npcs"))) {
            return new Effects.NpcAction("clear", null, null, null, null, null, null, null, null, null, null, null, null, null);
        }
        if ((head.equals("clear") || head.equals("remove"))
                && ((word(t, 1).equals("all") && word(t, 2).equals("geo") && word(t, 3).equals("entities"))
                || (word(t, 1).equals("geo") && word(t, 2).equals("entities")))) {
            return new Effects.GeoEntityControl("clear_all", null, null, 0, null);
        }
        if (head.equals("equip") && word(t, 1).equals("npc")) {
            return parseEquipNpc(t);
        }
        if (head.equals("set") && (word(t, 1).equals("skin") || word(t, 1).equals("name")
                || word(t, 1).equals("cape") || word(t, 1).equals("cloak") || word(t, 1).equals("glow"))
                && word(t, 2).equals("of") && word(t, 3).equals("npc")) {
            return parseSetNpcProp(t);
        }
        if ((head.equals("reset") || head.equals("clear"))
                && (word(t, 1).equals("cape") || word(t, 1).equals("cloak") || word(t, 1).equals("glow")
                || (word(t, 1).equals("skin") && word(t, 2).equals("layers")))
                && (word(t, 2).equals("of") || word(t, 3).equals("of"))) {
            int ofAt = word(t, 2).equals("of") ? 2 : 3;
            if (word(t, ofAt + 1).equals("npc") && t.size() >= ofAt + 3) {
                ExprParser.Parsed idExpr = ExprParser.parseAtom(t, ofAt + 2);
                String op = word(t, 1).equals("skin") ? "clear_layers" : (word(t, 1).equals("glow") ? "glow" : "cape");
                return new Effects.NpcAction(op, idExpr.expression(), null, null, null, null, null,
                        new Expression.Literal(""), null, null, null, null, null, null);
            }
        }
        if (head.equals("add") && word(t, 1).equals("skin") && word(t, 2).equals("layer")) {
            int toAt = -1;
            for (int k = 3; k < t.size(); k++) {
                if (word(t, k).equals("to")) { toAt = k; break; }
            }
            if (toAt > 3 && word(t, toAt + 1).equals("npc") && t.size() >= toAt + 3) {
                ExprParser.Parsed layerExpr = ExprParser.parse(t, 3);
                ExprParser.Parsed idExpr = ExprParser.parseAtom(t, toAt + 2);
                return new Effects.NpcAction("add_layer", idExpr.expression(), null, null, null, null, null,
                        layerExpr.expression(), null, null, null, null, null, null);
            }
        }
        if (head.equals("make") && word(t, 1).equals("npc")) {
            return parseMakeNpc(t);
        }
        if ((head.equals("play") || head.equals("stop")) && word(t, 1).equals("npc") && word(t, 2).equals("animation")) {
            return parseNpcAnimation(t, head.equals("stop"));
        }
        if (head.equals("play") || head.equals("stop")) {
            String w1 = word(t, 1);
            String w2 = word(t, 2);
            String w3 = word(t, 3);
            boolean isStop = head.equals("stop");
            if (w1.equals("geo") && (w2.equals("animation") || w2.equals("anim"))) {
                return parseGeoEntityAnimation(t, isStop, 3);
            }
            if (w1.equals("geo") && (w2.equals("entity") || w2.equals("mob")) && (w3.equals("animation") || w3.equals("anim"))) {
                return parseGeoEntityAnimation(t, isStop, 4);
            }
            if (w1.equals("geo") && w2.equals("item") && (w3.equals("animation") || w3.equals("anim"))) {
                return parseGeoItemAnimation(t, isStop, 4);
            }
            if (w1.equals("geo") && w2.equals("block") && (w3.equals("animation") || w3.equals("anim"))) {
                return parseGeoBlockAnimation(t, isStop, 4);
            }
            if (w1.equals("item") && (w2.equals("animation") || w2.equals("anim"))) {
                return parseGeoItemAnimation(t, isStop, 3);
            }
            if (w1.equals("block") && (w2.equals("animation") || w2.equals("anim"))) {
                return parseGeoBlockAnimation(t, isStop, 3);
            }
        }
        if (head.equals("set") && word(t, 1).equals("geo") && (word(t, 2).equals("texture") || word(t, 2).equals("scale"))) {
            return parseSetGeoProp(t);
        }
        if (head.equals("attach") && word(t, 1).equals("prop")) {
            return parseAttachProp(t);
        }
        if ((head.equals("detach") || head.equals("remove")) && word(t, 1).equals("prop")) {
            return parseDetachProp(t);
        }
        if (head.equals("clear") && (word(t, 1).equals("props") || (word(t, 1).equals("all") && word(t, 2).equals("props")))) {
            return parseClearProps(t);
        }
        if ((head.equals("play") || head.equals("start")) && (word(t, 1).equals("cutscene") || word(t, 1).equals("camera"))) {
            return parsePlayCutscene(t);
        }
        if (head.equals("move") && word(t, 1).equals("camera")) {
            return parseMoveCamera(t);
        }
        if (head.equals("stop") && word(t, 1).equals("cutscene")) {
            return parseStopCutscene(t);
        }
        if ((head.equals("rotate") || head.equals("turn")) && word(t, 1).equals("camera")) {
            return parseRotateCamera(t, false);
        }
        if (head.equals("set") && word(t, 1).equals("camera")
                && (word(t, 2).equals("orbit") || word(t, 2).equals("angle") || word(t, 2).equals("rotation")
                || word(t, 2).equals("yaw") || word(t, 2).equals("pitch") || word(t, 2).equals("distance"))) {
            return parseRotateCamera(t, true);
        }
        if (head.equals("set") && (word(t, 1).equals("perspective")
                || (word(t, 1).equals("camera") && word(t, 2).equals("perspective")))) {
            return parseCameraPerspective(t, "set");
        }
        if ((head.equals("lock") || head.equals("unlock") || head.equals("reset"))
                && (word(t, 1).equals("perspective") || word(t, 1).equals("f5")
                || (word(t, 1).equals("camera") && (word(t, 2).equals("perspective") || word(t, 2).equals("f5"))))) {
            return parseCameraPerspective(t, head);
        }
        if ((head.equals("play") || head.equals("stop"))
                && (word(t, 1).equals("animation") || (word(t, 1).equals("player") && word(t, 2).equals("animation")))) {
            return head.equals("play") ? parsePlayAnimation(t) : parseStopAnimation(t);
        }
        if ((head.equals("animate") || head.equals("tween")) && word(t, 1).equals("hud")) {
            return parseAnimateHud(t);
        }
        if ((head.equals("set") || head.equals("create") || head.equals("add")) && word(t, 1).equals("waypoint")) {
            return parseSetWaypoint(t);
        }
        if ((head.equals("remove") || head.equals("delete")) && word(t, 1).equals("waypoint")) {
            return parseRemoveWaypoint(t, false);
        }
        if (head.equals("clear") && (word(t, 1).equals("waypoints") || (word(t, 1).equals("all") && word(t, 2).equals("waypoints")))) {
            return parseRemoveWaypoint(t, true);
        }
        if (head.equals("set") && word(t, 1).equals("flag")) {
            return parseSetRegionFlag(t);
        }
        // v1.4.4: экранные фильтры, движущиеся конструкции, кастомные эмиттеры частиц, set driver
        if (head.equals("set") && word(t, 1).equals("screen") && word(t, 2).equals("filter")) {
            return parseScreenFilter(t, false);
        }
        if ((head.equals("clear") || head.equals("reset") || head.equals("remove"))
                && word(t, 1).equals("screen") && word(t, 2).equals("filter")) {
            return parseScreenFilter(t, true);
        }
        if (head.equals("set") && word(t, 1).equals("driver") && word(t, 2).equals("of")) {
            return parseSetDriverAction(t);
        }
        if ((head.equals("create") || head.equals("move") || head.equals("rotate") || head.equals("place")
                || head.equals("remove") || head.equals("delete") || head.equals("stop"))
                && word(t, 1).equals("structure")) {
            return parseStructureAction(t, head.equals("delete") ? "remove" : head);
        }
        if (head.equals("attach") && (word(t, 1).equals("vfx") || word(t, 1).equals("fx")
                || word(t, 1).equals("particle") || word(t, 1).equals("particles"))) {
            return parseCustomParticleAction(t, "attach", 2);
        }
        if (head.equals("attach") && word(t, 1).equals("custom")
                && (word(t, 2).equals("particle") || word(t, 2).equals("particles") || word(t, 2).equals("vfx") || word(t, 2).equals("fx"))) {
            return parseCustomParticleAction(t, "attach", 3);
        }
        if ((head.equals("stop") || head.equals("detach") || head.equals("remove"))
                && ((word(t, 1).equals("vfx") || word(t, 1).equals("fx")
                || word(t, 1).equals("particle") || word(t, 1).equals("particles"))
                || (word(t, 1).equals("all") && (word(t, 2).equals("vfx") || word(t, 2).equals("fx")
                || word(t, 2).equals("particle") || word(t, 2).equals("particles"))))) {
            int idPos = word(t, 1).equals("all") ? 3 : 2;
            return parseCustomParticleAction(t, "stop", idPos);
        }
        if ((head.equals("clear") && (word(t, 1).equals("vfx") || word(t, 1).equals("fx")))
                || (head.equals("clear") && word(t, 1).equals("custom") && (word(t, 2).equals("particles") || word(t, 2).equals("particle") || word(t, 2).equals("vfx")))) {
            int nextIdx = word(t, 1).equals("custom") ? 3 : 2;
            if (nextIdx < t.size() && (word(t, nextIdx).equals("of") || word(t, nextIdx).equals("on") || word(t, nextIdx).equals("from") || word(t, nextIdx).equals("at"))) {
                return parseCustomParticleAction(t, "stop", nextIdx);
            }
            return new com.scriptcraft.script.runtime.V144Actions.CustomParticleAction("clear", null, null, null, null, null, null, null);
        }
        if ((head.equals("show") || head.equals("hide") || head.equals("reset"))
                && isEntityVisibilityCommand(t)) {
            return parseEntityVisibilityAction(t, head);
        }
        if ((head.equals("show") || head.equals("hide"))
                && (word(t, 1).equals("region") || word(t, 1).equals("regions"))
                && (word(t, 2).equals("boundaries") || word(t, 2).equals("borders") || word(t, 2).equals("bounds") || word(t, 2).isEmpty() || word(t, 2).equals("for") || word(t, 2).equals("to"))) {
            return parseToggleRegionBoundaries(t, head.equals("show"));
        }
        if (head.equals("give") && word(t, 1).equals("loot")) {
            return parseGiveLoot(t);
        }
        if (head.equals("drop") && word(t, 1).equals("loot")) {
            return parseDropLoot(t);
        }
        if (head.equals("fill") && (word(t, 1).equals("chest") || word(t, 1).equals("container") || word(t, 1).equals("block"))) {
            return parseFillChestLoot(t);
        }
        if (head.equals("vignette") || ((head.equals("set") || head.equals("show")) && word(t, 1).equals("vignette"))) {
            return parseVignette(t, false);
        }
        if ((head.equals("clear") || head.equals("hide") || head.equals("remove")) && word(t, 1).equals("vignette")) {
            return parseVignette(t, true);
        }
        if (head.equals("flash") && word(t, 1).equals("screen")) {
            return parseFlashScreen(t);
        }
        if (head.equals("shake") && word(t, 1).equals("hud")) {
            return parseShakeHud(t);
        }
        if (head.equals("hitmarker") || (head.equals("show") && word(t, 1).equals("hitmarker"))) {
            return parseHitmarker(t);
        }
        if (head.equals("show") && word(t, 1).equals("damage") && (word(t, 2).equals("indicator") || word(t, 2).equals("arc"))) {
            return parseDamageIndicator(t);
        }
        if (head.equals("set") && word(t, 1).equals("crosshair")) {
            return parseCrosshair(t, false);
        }
        if ((head.equals("reset") || head.equals("clear")) && word(t, 1).equals("crosshair")) {
            return parseCrosshair(t, true);
        }
        if (head.equals("send") || head.equals("message") || head.equals("print")) {
            return parseSendLike(t);
        }
        if ((head.equals("give") || head.equals("drop")) && hasItemModifiers(t)) {
            Action itemAct = head.equals("give") ? parseGiveWithModifiers(t) : parseDropWithModifiers(t);
            if (itemAct != null) {
                return itemAct;
            }
        }
        // Сначала таблица эффектов (set gamemode of player..., set skin of screen..., heal player by 2, send title ...).
        Action effect = EffectPatterns.tryParse(t);
        if (effect != null) {
            return effect;
        }
        Action skinEffect = tryParsePlayerSkinEffect(t);
        if (skinEffect != null) {
            return skinEffect;
        }
        if (!hasBlock) {
            Action v126 = tryParseV126Action(t);
            if (v126 != null) {
                return v126;
            }
            Action call = tryFunctionCall(text.strip());
            if (call != null) {
                return call;
            }
        }
        if (word(t, 1).equals("nbt") && (head.equals("set") || head.equals("remove") || head.equals("delete") || head.equals("clear"))) {
            return parseNbt(t, head.equals("set"));
        }
        if ((head.equals("set") || head.equals("clear") || head.equals("delete")) && word(t, 1).equals("slot")) {
            return head.equals("set") ? SlotSyntax.parseSet(t) : SlotSyntax.parseClear(t);
        }
        if ((head.equals("set") || head.equals("clear") || head.equals("delete"))
                && word(t, 1).equals("the") && word(t, 2).equals("slot")) {
            List<Token> stripped = new ArrayList<>(t.size() - 1);
            stripped.add(t.get(0));
            stripped.addAll(t.subList(2, t.size()));
            return head.equals("set") ? SlotSyntax.parseSet(stripped) : SlotSyntax.parseClear(stripped);
        }
        Action luck = LuckPermsSyntax.parse(t);
        if (luck != null) {
            return luck;
        }
        Action tabComp = tryParseTabCompletions(t);
        if (tabComp != null) {
            return tabComp;
        }

        switch (head) {
            case "set" -> {
                // set [event] damage to <число> — внутри on damage
                if ((word(t, 1).equals("damage") && word(t, 2).equals("to"))
                        || (word(t, 1).equals("event") && word(t, 2).equals("damage") && word(t, 3).equals("to"))) {
                    int valIdx = word(t, 1).equals("event") ? 4 : 3;
                    ExprParser.Parsed dmgVal = ExprParser.parse(t, valIdx);
                    if (dmgVal.end() != t.size()) {
                        throw new ParseException("нужно: set damage to <число>");
                    }
                    return new Actions.SetEventDamage(dmgVal.expression());
                }
                // set <target>'s helmet|chestplate|leggings|boots|tool|offhand to [N] <item> [named ...] [with lore ...] [with nbt ...]
                Action equipMod = tryParseSetEquipWithModifiers(t);
                if (equipMod != null) {
                    return equipMod;
                }
                // set name|lore of {itemVar} to <expr>  /  set {itemVar}'s name|lore to <expr>
                Action itemVarMut = tryParseMutateItemVar(t);
                if (itemVarMut != null) {
                    return itemVarMut;
                }
                // set {a} and {b} [and {c}...] to <значение>  (или set {a}, {b} to <значение>)
                if (t.size() >= 5 && isVariableToken(t.get(1))
                        && (word(t, 2).equals("and") || isVariableToken(t.get(2)))) {
                    List<String> varNames = new ArrayList<>();
                    varNames.add(variableName(t, 1));
                    int cur = 2;
                    while (cur < t.size()) {
                        if (word(t, cur).equals("to") || word(t, cur).equals("=")) {
                            break;
                        }
                        if (word(t, cur).equals("and")) {
                            cur++;
                            continue;
                        }
                        if (isVariableToken(t.get(cur))) {
                            varNames.add(variableName(t, cur));
                            cur++;
                            continue;
                        }
                        break;
                    }
                    if (varNames.size() > 1 && (word(t, cur).equals("to") || word(t, cur).equals("="))) {
                        Expression rhs = parseSetRhsExpression(t, cur + 1);
                        return new Actions.SetMultiVariables(List.copyOf(varNames), rhs);
                    }
                }
                // set {name} to|= <значение>
                String name = variableName(t, 1);
                if (!word(t, 2).equals("to") && !word(t, 2).equals("=")) {
                    expectWord(t, 2, "to");
                }
                if (t.size() <= 3) {
                    throw new ParseException("нужно: set {имя} to <значение> (текст с пробелами — в кавычках)");
                }
                // set {list::*} to val1, val2, val3  /  set {list::*} to val1 and val2
                if (name.endsWith("::*")) {
                    List<Expression> items = parseListRhsValues(t, 3);
                    if (items.size() == 1) {
                        return new Actions.SetVariable(name, items.get(0));
                    }
                    return new Actions.SetListVariable(name, items);
                }
                Expression rhs = parseSetRhsExpression(t, 3);
                return new Actions.SetVariable(name, rhs);
            }
            case "add", "remove" -> {
                // remove index <key> from {list::*}
                if (head.equals("remove") && (word(t, 1).equals("index") || word(t, 1).equals("key"))) {
                    int fromIdx = -1;
                    for (int k = 2; k < t.size(); k++) {
                        if (word(t, k).equals("from")) {
                            fromIdx = k;
                            break;
                        }
                    }
                    if (fromIdx < 3 || fromIdx + 2 != t.size()) {
                        throw new ParseException("нужно: remove index <ключ> from {список::*}");
                    }
                    ExprParser.Parsed keyExpr = ExprParser.parse(t, 2);
                    if (keyExpr.end() != fromIdx) {
                        throw new ParseException("нужно: remove index <ключ> from {список::*}");
                    }
                    return new Actions.RemoveIndex(keyExpr.expression(), variableName(t, fromIdx + 1));
                }
                // remove all <значение> from {list::*}  или  remove all <предмет> from <цель>
                if (head.equals("remove") && word(t, 1).equals("all")) {
                    int fromIdx = -1;
                    for (int k = 2; k < t.size(); k++) {
                        if (word(t, k).equals("from")) {
                            fromIdx = k;
                            break;
                        }
                    }
                    if (fromIdx < 3 || fromIdx + 1 >= t.size()) {
                        throw new ParseException("нужно: remove all <значение> from {список::*}");
                    }
                    if (!isVariableToken(t.get(fromIdx + 1))) {
                        Target tgt = TargetParser.parseWhole(t, fromIdx + 1, "remove all diamond from player");
                        ExprParser.Parsed itemExpr = ExprParser.parse(t.subList(0, fromIdx), 2);
                        if (itemExpr.end() == fromIdx) {
                            return new Effects.RemoveItem(tgt, itemExpr.expression(), null, true);
                        }
                    }
                    if (fromIdx + 2 != t.size()) {
                        throw new ParseException("нужно: remove all <значение> from {список::*}");
                    }
                    ExprParser.Parsed valExpr = ExprParser.parse(t, 2);
                    if (valExpr.end() != fromIdx) {
                        throw new ParseException("нужно: remove all <значение> from {список::*}");
                    }
                    return new Actions.RemoveAllFromList(variableName(t, fromIdx + 1), valExpr.expression());
                }
                // add <значение> to {имя} / remove <значение> from {имя}
                // Также remove [N] <предмет> from <цель> (если после from — игрок, а не {переменная})
                boolean remove = head.equals("remove");
                String sep = remove ? "from" : "to";
                int at = -1;
                for (int i = 1; i < t.size(); i++) {
                    if (word(t, i).equals(sep)) {
                        at = i;
                        break;
                    }
                }
                if (remove && at >= 2 && at + 1 < t.size() && !isVariableToken(t.get(at + 1))) {
                    Target tgt = tryParseNonVarPlayerTarget(t, at + 1);
                    if (tgt != null) {
                        Expression cnt = null;
                        int itemIdx = 1;
                        if (at >= 3 && looksNumericOrVar(t.get(1))) {
                            cnt = expression(t.get(1));
                            itemIdx = 2;
                        }
                        ExprParser.Parsed itemP = ExprParser.parse(t.subList(0, at), itemIdx);
                        if (itemP.end() == at) {
                            return new Effects.RemoveItem(tgt, itemP.expression(), cnt, false);
                        }
                    }
                }
                boolean bare = false;
                if (at < 0 && t.size() >= 3 && isVariableToken(t.get(t.size() - 1))) {
                    at = t.size() - 1;
                    bare = true;
                }
                if (at < 0) {
                    throw addSyntax(remove);
                }
                ExprParser.Parsed amount = ExprParser.parse(t, 1);
                int valueEnd = bare ? at : at;
                if (amount.end() != valueEnd || (!bare && at + 2 != t.size()) || (bare && at + 1 != t.size())) {
                    throw addSyntax(remove);
                }
                return new Actions.AddToVariable(variableName(t, bare ? at : at + 1), amount.expression(), remove);
            }
            case "delete", "clear" -> {
                if (word(t, 0).equals("clear") && t.size() >= 2 && (word(t, 1).equals("hud") || word(t, 1).equals("huds"))) {
                    throw new ParseException("нужно: clear hud [of|for|from <цель>]");
                }
                // delete/clear {a} and {b}
                if (t.size() >= 3 && isVariableToken(t.get(1))
                        && (word(t, 2).equals("and") || isVariableToken(t.get(2)))) {
                    List<String> vars = new ArrayList<>();
                    vars.add(variableName(t, 1));
                    for (int vi = 2; vi < t.size(); vi++) {
                        if (word(t, vi).equals("and")) continue;
                        vars.add(variableName(t, vi));
                    }
                    return new Actions.DeleteMultiVariables(List.copyOf(vars));
                }
                // delete {name} / clear {list::*}
                return new Actions.DeleteVariable(variableName(t, 1));
            }
            case "sort" -> {
                String listName = variableName(t, 1);
                boolean desc = false;
                if (t.size() > 2) {
                    String dir = word(t, 2);
                    if (dir.equals("descending") || dir.equals("desc")) {
                        desc = true;
                    } else if (!dir.equals("ascending") && !dir.equals("asc")) {
                        throw new ParseException("нужно: sort {список::*} [ascending|descending]");
                    }
                }
                return new Actions.SortList(listName, desc);
            }
            case "reverse" -> {
                return new Actions.ReverseList(variableName(t, 1));
            }
            case "shuffle" -> {
                return new Actions.ShuffleList(variableName(t, 1));
            }
            case "send", "message", "print" -> {
                return parseSendLike(t);
            }
            case "broadcast" -> {
                if (t.size() < 2) {
                    throw new ParseException("нужно: broadcast \"текст\" или broadcast <выражение>");
                }
                ExprParser.Parsed msg = ExprParser.parseStrict(t, 1);
                if (msg.end() != t.size()) {
                    throw new ParseException("unknown expression: '" + joinTokens(t, 1) + "'",
                            "неизвестное выражение (expression): '" + joinTokens(t, 1) + "'");
                }
                return new Actions.Broadcast(msg.expression());
            }
            case "reply" -> {
                if (t.size() < 2) {
                    throw new ParseException("нужно: reply \"текст\" или reply <выражение>");
                }
                ExprParser.Parsed msg = ExprParser.parseStrict(t, 1);
                if (msg.end() != t.size()) {
                    throw new ParseException("unknown expression: '" + joinTokens(t, 1) + "'",
                            "неизвестное выражение (expression): '" + joinTokens(t, 1) + "'");
                }
                return new Actions.Reply(msg.expression());
            }
            case "log" -> {
                if (t.size() < 2) {
                    throw new ParseException("нужно: log \"текст\" или log <выражение>");
                }
                ExprParser.Parsed msg = ExprParser.parseStrict(t, 1);
                if (msg.end() != t.size()) {
                    throw new ParseException("unknown expression: '" + joinTokens(t, 1) + "'",
                            "неизвестное выражение (expression): '" + joinTokens(t, 1) + "'");
                }
                return new Effects.Log(msg.expression());
            }
            case "give" -> throw new ParseException("нужно: give <цель> <предмет> [количество], например give player diamond 3");
            case "heal" -> throw new ParseException("нужно: heal <цель> [by N], например heal all players");
            case "teleport", "tp" -> throw new ParseException("нужно: teleport <цель> to x, y, z  или  teleport <цель> to <цель>");
            case "open" -> {
                if (word(t, 1).equals("vanilla")) {
                    // open vanilla <меню> [for|to <цель>]
                    if (t.size() < 3) {
                        throw new ParseException("нужно: open vanilla <options|controls|video|sound|language|resource_packs|pause|chat|inventory|advancements|stats|social|respawn|disconnect> [for <цель>]");
                    }
                    String menuName = t.get(2).value().strip().toLowerCase(Locale.ROOT);
                    Target vTarget = new Target.Self();
                    if (t.size() > 3) {
                        int ti = (word(t, 3).equals("for") || word(t, 3).equals("to")) ? 4 : 3;
                        vTarget = TargetParser.parseWhole(t, ti, "open vanilla " + menuName + " for player");
                    }
                    final Target fTarget = vTarget;
                    final String fMenu = menuName;
                    return ctx -> {
                        for (net.minecraft.server.level.ServerPlayer sp : fTarget.select(ctx)) {
                            com.scriptcraft.network.ModNetwork.sendTo(sp, new com.scriptcraft.network.OpenVanillaMenuPacket(fMenu));
                        }
                    };
                }
                // open screen "Заголовок" [to <цель>] [dim [true|false] | no dim | no background]:
                expectWord(t, 1, "screen");
                String title = quoted(t, 2);
                boolean dimBackground = true;
                String sEnter = "", sIdle = "", sExit = "", sEase = "";
                int sInMs = com.scriptcraft.screen.ScreenAnim.DEFAULT_IN_MS;
                int sOutMs = com.scriptcraft.screen.ScreenAnim.DEFAULT_OUT_MS;
                float sAmp = 1.0f;
                List<Token> rest = new ArrayList<>();
                int ti = 3;
                while (ti < t.size()) {
                    String w = word(t, ti);
                    String wNext = word(t, ti + 1);
                    if (w.equals("no") && (wNext.equals("dim") || wNext.equals("dimming") || wNext.equals("background") || wNext.equals("bg"))) {
                        dimBackground = false;
                        ti += 2;
                        continue;
                    }
                    if (w.equals("nodim") || w.equals("no_dim") || w.equals("no-dim")
                            || w.equals("no_background") || w.equals("no-background")) {
                        dimBackground = false;
                        ti++;
                        continue;
                    }
                    if (w.equals("dim") || w.equals("dimming") || w.equals("background")) {
                        if (wNext.equals("false") || wNext.equals("off") || wNext.equals("no") || wNext.equals("none") || wNext.equals("0")) {
                            dimBackground = false;
                            ti += 2;
                        } else if (wNext.equals("true") || wNext.equals("on") || wNext.equals("yes") || wNext.equals("1")) {
                            dimBackground = true;
                            ti += 2;
                        } else {
                            dimBackground = true;
                            ti++;
                        }
                        continue;
                    }
                    if ((w.equals("enter_anim") || w.equals("open_anim") || w.equals("in_anim")) && ti + 1 < t.size()) {
                        sEnter = t.get(ti + 1).value();
                        ti += 2;
                        continue;
                    }
                    if ((w.equals("idle_anim") || w.equals("loop_anim")) && ti + 1 < t.size()) {
                        sIdle = t.get(ti + 1).value();
                        ti += 2;
                        continue;
                    }
                    if ((w.equals("exit_anim") || w.equals("close_anim") || w.equals("out_anim")) && ti + 1 < t.size()) {
                        sExit = t.get(ti + 1).value();
                        ti += 2;
                        continue;
                    }
                    if ((w.equals("anim_in") || w.equals("in_ms")) && ti + 1 < t.size()) {
                        sInMs = (int) Math.round(parseDouble(t.get(ti + 1).value()));
                        ti += 2;
                        continue;
                    }
                    if ((w.equals("anim_out") || w.equals("out_ms")) && ti + 1 < t.size()) {
                        sOutMs = (int) Math.round(parseDouble(t.get(ti + 1).value()));
                        ti += 2;
                        continue;
                    }
                    if ((w.equals("anim_amp") || w.equals("amp")) && ti + 1 < t.size()) {
                        sAmp = (float) parseDouble(t.get(ti + 1).value());
                        ti += 2;
                        continue;
                    }
                    if ((w.equals("anim_ease") || w.equals("ease")) && ti + 1 < t.size()) {
                        sEase = t.get(ti + 1).value();
                        ti += 2;
                        continue;
                    }
                    rest.add(t.get(ti));
                    ti++;
                }
                Target target = new Target.Self();
                if (!rest.isEmpty()) {
                    String firstRest = rest.get(0).quoted() ? "" : rest.get(0).value().toLowerCase(Locale.ROOT);
                    if (!firstRest.equals("to") && !firstRest.equals("for")) {
                        throw new ParseException("нужно: open screen \"Меню\" [to <цель>] [no dim] [enter_anim ...] [idle_anim ...] [exit_anim ...]:");
                    }
                    target = TargetParser.parseWhole(rest, 1, "open screen \"Меню\" to players in radius 5 of player:");
                }
                List<ScreenElement> elements = new ArrayList<>();
                for (ParsedElement pe : parseScreenBody(children)) {
                    elements.add(pe.element());
                }
                var scrAnim = new com.scriptcraft.screen.ScreenAnim(sEnter, sIdle, sExit, sInMs, sOutMs, sAmp, sEase);
                return new Actions.OpenScreen(target, title, elements, dimBackground, scrAnim);
            }
            case "update" -> {
                if (word(t, 1).equals("hud")) {
                    int idx = 2;
                    String group = idx < t.size() && t.get(idx).quoted() ? EffectPatterns.hudName(quoted(t, idx++)) : "";
                    Target target = new Target.Self();
                    if (idx < t.size()) {
                        if (!word(t, idx).equals("for") && !word(t, idx).equals("to")) {
                            throw new ParseException("ожидается update hud [\"группа\"] [for <цель>]:");
                        }
                        target = TargetParser.parseWhole(t, idx + 1, "update hud for player:");
                    }
                    if (!hasBlock || children.isEmpty()) throw new ParseException("у 'update hud' нет элементов");
                    return new HudActions.CreateHud(target, group, parseHudEntries(children, group, true),
                            com.scriptcraft.screen.ScreenAnim.NONE, true);
                }
                if ((word(t, 1).equals("world") || word(t, 1).equals("3d")) && word(t, 2).equals("screen")) {
                    if (t.size() < 4) {
                        throw new ParseException("нужно: update world screen \"<id>\":");
                    }
                    ExprParser.Parsed idP = ExprParser.parseAtom(t, 3);
                    if (!hasBlock || children.isEmpty()) {
                        throw new ParseException("у 'update world screen' нет элементов: допишите двоеточие и элементы с отступом");
                    }
                    List<ScreenElement> elements = new ArrayList<>();
                    for (ParsedElement pe : parseScreenBody(children)) {
                        elements.add(pe.element());
                    }
                    return new Actions.UpdateWorldScreen(idP.expression(), elements);
                }
                // update screen ["Заголовок"] [for|to <цель>]:
                expectWord(t, 1, "screen");
                int idx = 2;
                String title = null;
                if (idx < t.size() && t.get(idx).quoted()) {
                    title = t.get(idx).value();
                    idx++;
                }
                Target target = new Target.Self();
                if (idx < t.size()) {
                    String w = word(t, idx);
                    if (!w.equals("for") && !w.equals("to")) {
                        throw new ParseException("ожидается 'for <цель>', например update screen for player:");
                    }
                    target = TargetParser.parseWhole(t, idx + 1, "update screen for player:");
                }
                if (!hasBlock || children.isEmpty()) {
                    throw new ParseException("у 'update screen' нет элементов: допишите двоеточие и элементы с отступом");
                }
                List<ScreenElement> elements = new ArrayList<>();
                for (ParsedElement pe : parseScreenBody(children)) {
                    elements.add(pe.element());
                }
                return new Actions.UpdateScreen(target, title, elements);
            }
            case "create" -> {
                if ((word(t, 1).equals("world") || word(t, 1).equals("3d")) && word(t, 2).equals("screen")) {
                    return parseCreateWorldScreen(t, hasBlock, children);
                }
                // create hud "имя" [for|to <цель>] [on_look <block|player|entity|npc|location|any> ["<filter>"|X Y Z] [range R] [radius r] [above_target [offset Y]]]:
                expectWord(t, 1, "hud");
                String group = EffectPatterns.hudName(quoted(t, 2));
                String hEnter = "", hIdle = "", hExit = "", hEase = "";
                int hInMs = com.scriptcraft.screen.ScreenAnim.DEFAULT_IN_MS;
                int hOutMs = com.scriptcraft.screen.ScreenAnim.DEFAULT_OUT_MS;
                float hAmp = 1.0f;
                com.scriptcraft.hud.LookFilter lookFilter = null;
                List<Token> hudRest = new ArrayList<>();
                for (int ti = 3; ti < t.size(); ti++) {
                    String w = word(t, ti);
                    if ((w.equals("enter_anim") || w.equals("open_anim") || w.equals("in_anim")) && ti + 1 < t.size()) {
                        hEnter = t.get(++ti).value();
                    } else if ((w.equals("idle_anim") || w.equals("loop_anim")) && ti + 1 < t.size()) {
                        hIdle = t.get(++ti).value();
                    } else if ((w.equals("exit_anim") || w.equals("close_anim") || w.equals("out_anim")) && ti + 1 < t.size()) {
                        hExit = t.get(++ti).value();
                    } else if ((w.equals("anim_in") || w.equals("in_ms")) && ti + 1 < t.size()) {
                        hInMs = (int) Math.round(parseDouble(t.get(++ti).value()));
                    } else if ((w.equals("anim_out") || w.equals("out_ms")) && ti + 1 < t.size()) {
                        hOutMs = (int) Math.round(parseDouble(t.get(++ti).value()));
                    } else if ((w.equals("anim_amp") || w.equals("amp")) && ti + 1 < t.size()) {
                        hAmp = (float) parseDouble(t.get(++ti).value());
                    } else if ((w.equals("anim_ease") || w.equals("ease")) && ti + 1 < t.size()) {
                        hEase = t.get(++ti).value();
                    } else if (w.equals("on_look") || w.equals("on-look") || w.equals("when_looking") || w.equals("when-looking")
                            || w.equals("look_at") || w.equals("look-at")) {
                        int[] nextIdx = {ti + 1};
                        lookFilter = parseLookFilterTokens(t, nextIdx);
                        ti = nextIdx[0] - 1;
                    } else {
                        hudRest.add(t.get(ti));
                    }
                }
                Target target = new Target.Self();
                if (!hudRest.isEmpty()) {
                    String w = hudRest.get(0).quoted() ? "" : hudRest.get(0).value().toLowerCase(Locale.ROOT);
                    if (!w.equals("for") && !w.equals("to")) {
                        throw new ParseException("ожидается 'for <цель>', например create hud \"stats\" for player:");
                    }
                    target = TargetParser.parseWhole(hudRest, 1, "create hud \"stats\" for all players:");
                }
                if (!hasBlock || children.isEmpty()) {
                    throw new ParseException("у 'create hud' нет элементов: допишите двоеточие и элементы с отступом");
                }
                List<HudEntry> entries = parseHudEntries(children, group, false);
                var hudAnim = new com.scriptcraft.screen.ScreenAnim(hEnter, hIdle, hExit, hInMs, hOutMs, hAmp, hEase);
                if (lookFilter != null) {
                    return new com.scriptcraft.script.runtime.V154Actions.CreateLookHud(target, group, lookFilter, entries, hudAnim);
                }
                return new HudActions.CreateHud(target, group, entries, hudAnim);
            }
            default -> {
                String hint = suggestClosest(head, COMMON_ACTION_VERBS);
                String snip = shortSnippet(line.text());
                throw new ParseException(
                        "unknown action '" + head + "' in '" + snip + "'"
                                + (hint != null ? " — did you mean '" + hint + "'?" : "")
                                + " (check spelling, quotes and syntax; e.g. send \"...\" to player, set {var} to ..., give diamond to player, open screen \"...\":)",
                        "неизвестное действие '" + head + "' в строке '" + snip + "'"
                                + (hint != null ? " — возможно, вы имели в виду '" + hint + "'?" : "")
                                + " (проверьте опечатки, кавычки и синтаксис; например: send \"...\" to player, set {var} to ..., give diamond to player, open screen \"...\":)");
            }
        }
    }

    private static Action parseSendLike(List<Token> t) throws ParseException {
        String head = word(t, 0);
        if (t.size() < 2) {
            throw new ParseException("need: " + head + " \"text\" or " + head + " <expression> [to <target>]",
                    "нужно: " + head + " \"текст\" или " + head + " <выражение> [to <цель>], например " + head + " \"\" или " + head + " targeted player");
        }
        if (head.equals("send")) {
            if (word(t, 1).equals("actionbar") || (word(t, 1).equals("action") && word(t, 2).equals("bar"))) {
                int start = word(t, 1).equals("action") ? 3 : 2;
                if (start >= t.size()) {
                    throw new ParseException("нужно: send actionbar \"текст\" или send actionbar <выражение> [to <цель>]");
                }
                ExprParser.Parsed msg = ExprParser.parseStrict(t, start);
                if (msg.end() == t.size()) {
                    return new Effects.ActionBar(new Target.Self(), msg.expression());
                }
                if (word(t, msg.end()).equals("to")) {
                    Target tgt = TargetParser.parseWhole(t, msg.end() + 1, "send actionbar \"текст\" to player");
                    return new Effects.ActionBar(tgt, msg.expression());
                }
                throw new ParseException("unknown expression in send actionbar: '" + joinTokens(t, start) + "'",
                        "неизвестное выражение в send actionbar: '" + joinTokens(t, start) + "'");
            }
            if (word(t, 1).equals("title")) {
                if (t.size() < 3) {
                    throw new ParseException("нужно: send title \"текст\" [with subtitle \"текст\"] [to <цель>]");
                }
                ExprParser.Parsed ttl = ExprParser.parseStrict(t, 2);
                int cur = ttl.end();
                Expression sub = null;
                if (word(t, cur).equals("with") && word(t, cur + 1).equals("subtitle")) {
                    ExprParser.Parsed sp = ExprParser.parseStrict(t, cur + 2);
                    sub = sp.expression();
                    cur = sp.end();
                }
                if (cur == t.size()) {
                    return new Effects.Title(new Target.Self(), ttl.expression(), sub);
                }
                if (word(t, cur).equals("to")) {
                    Target tgt = TargetParser.parseWhole(t, cur + 1, "send title \"текст\" to player");
                    return new Effects.Title(tgt, ttl.expression(), sub);
                }
                throw new ParseException("unknown expression in send title: '" + joinTokens(t, 2) + "'",
                        "неизвестное выражение в send title: '" + joinTokens(t, 2) + "'");
            }
        }
        ExprParser.Parsed msg = ExprParser.parseStrict(t, 1);
        if (msg.end() == t.size()) {
            return new Effects.SendMessage(new Target.Self(), msg.expression());
        }
        if (word(t, msg.end()).equals("to")) {
            Target tgt = TargetParser.parseWhole(t, msg.end() + 1, "send \"Привет\" to all players");
            return new Effects.SendMessage(tgt, msg.expression());
        }
        throw new ParseException("unknown expression: '" + joinTokens(t, 1) + "'",
                "неизвестное выражение (expression): '" + joinTokens(t, 1) + "' (обычный текст пишите в кавычках)");
    }

    private static String joinTokens(List<Token> t, int from) {
        StringBuilder sb = new StringBuilder();
        for (int k = from; k < t.size(); k++) {
            if (k > from) sb.append(' ');
            sb.append(t.get(k).quoted() ? "\"" + t.get(k).value() + "\"" : t.get(k).value());
        }
        return sb.toString();
    }

    /** on key e: / on open inventory: — одно имя, фильтр хранится в обработчике. */
    private void parseKeyed(Line headerLine, ScriptEvent event, @Nullable String filter, List<Line> body) {
        if (filter == null) {
            return;
        }
        events.computeIfAbsent(event, e -> new ArrayList<>())
                .add(new EventHandler(currentFile, parseActions(body), false, filter));
    }

    @Nullable
    private String keybindEventFilter(Line header, String rest) {
        try {
            List<Token> t = Tokenizer.tokenize(rest);
            int idx = 0;
            String w0 = word(t, idx);
            if (w0.equals("press") || w0.equals("release") || w0.equals("hold")) {
                idx++;
            }
            if (idx >= t.size()) {
                return "any";
            }
            String kbId = KeybindDefinition.normalizeId(t.get(idx).value());
            idx++;
            if (kbId.equals("any") && idx < t.size() && word(t, idx).equals("keybind")) {
                idx++;
            }
            if (kbId.isEmpty() || kbId.equals("*")) {
                kbId = "any";
            }
            String screenFilter = null;
            if (idx < t.size()) {
                if ((word(t, idx).equals("in") || word(t, idx).equals("on"))
                        && (word(t, idx + 1).equals("screen") || word(t, idx + 1).equals("gui"))) {
                    idx += 2;
                    if (idx < t.size() && t.get(idx).quoted()) {
                        screenFilter = t.get(idx).value();
                        idx++;
                    } else {
                        screenFilter = "*";
                    }
                }
                if (idx < t.size()) {
                    error(header, "лишний текст в заголовке события keybind: " + t.get(idx).value());
                    return null;
                }
            }
            return screenFilter == null ? kbId : kbId + "@" + screenFilter;
        } catch (ParseException e) {
            error(header, e.getMessage());
            return null;
        }
    }

    @Nullable
    private String keyFilter(Line header, String rest) {
        try {
            List<Token> t = Tokenizer.tokenize(rest);
            int idx = 0;
            String w0 = word(t, idx);
            if (w0.equals("press") || w0.equals("release") || w0.equals("hold")) {
                idx++;
            }
            if (idx >= t.size()) {
                error(header, "не указана клавиша (" + KeyNames.names() + ")");
                return null;
            }
            String key = word(t, idx);
            idx++;
            if (key.equals("any") && idx < t.size() && word(t, idx).equals("key")) {
                idx++;
            }
            if (!KeyNames.known(key)) {
                error(header, "неизвестная клавиша '" + key + "' (" + KeyNames.names() + ")");
                return null;
            }
            String screenFilter = null;
            if (idx < t.size()) {
                if (word(t, idx).equals("in") && (word(t, idx + 1).equals("screen") || word(t, idx + 1).equals("gui"))) {
                    idx += 2;
                    if (idx < t.size() && t.get(idx).quoted()) {
                        screenFilter = t.get(idx).value();
                        idx++;
                    } else {
                        screenFilter = "*";
                    }
                }
                if (idx < t.size()) {
                    error(header, "лишний текст в заголовке события клавиши: " + t.get(idx).value());
                    return null;
                }
            }
            return screenFilter == null ? key : key + "@" + screenFilter;
        } catch (ParseException e) {
            error(header, e.getMessage());
            return null;
        }
    }

    @Nullable
    private String screenEventFilter(Line header, String rawRest) {
        try {
            List<Token> t = Tokenizer.tokenize(rawRest);
            // screen open ["Title"] | open screen ["Title"] | gui open ["Title"]
            if (t.size() == 2) {
                return "*";
            }
            if (t.size() == 3 && t.get(2).quoted()) {
                return t.get(2).value();
            }
            error(header, "нужно: on screen open [\"Заголовок\"]:  или  on screen close [\"Заголовок\"]:");
            return null;
        } catch (ParseException e) {
            error(header, e.getMessage());
            return null;
        }
    }

    @Nullable
    private String guiChangeFilter(Line header, String rawRest) {
        try {
            List<Token> t = Tokenizer.tokenize(rawRest);
            // gui change ["id"] | input ["id"] | slider ["id"] | toggle ["id"]
            int start = (word(t, 0).equals("gui") || word(t, 0).equals("screen")) ? 2 : 1;
            if (t.size() == start) {
                return "*";
            }
            if (t.size() == start + 1) {
                return t.get(start).value().strip();
            }
            error(header, "нужно: on gui change [\"id\"]:  или  on input [\"id\"]:  или  on slider [\"id\"]:  или  on toggle [\"id\"]:");
            return null;
        } catch (ParseException e) {
            error(header, e.getMessage());
            return null;
        }
    }

    @Nullable
    private String menuFilter(Line header, String rest) {
        String name = rest.toLowerCase(Locale.ROOT).strip();
        if (name.startsWith("menu ")) {
            name = name.substring(5).strip();
        }
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
            name = name.substring(1, name.length() - 1).strip();
        }
        String norm = MenuNames.normalize(name);
        if (!MenuNames.known(norm)) {
            error(header, "неизвестное меню '" + name + "' (inventory, chest, barrel, crafting, furnace, anvil, enchanting, villager, chat, pause/esc, tab/player_list, advancements, options, book, sign, any)");
            return null;
        }
        return norm;
    }

    @Nullable
    private String npcEventFilter(Line header, String rawRest) {
        try {
            List<Token> t = Tokenizer.tokenize(rawRest);
            int start = word(t, 0).equals("right") || word(t, 0).equals("left") ? 3 : 2;
            if (t.size() <= start) {
                return "*";
            }
            if (t.size() == start + 1) {
                return t.get(start).value().strip();
            }
            error(header, "нужно: on npc click [\"id\"]:  или  on npc attack [\"id\"]:");
            return null;
        } catch (ParseException e) {
            error(header, e.getMessage());
            return null;
        }
    }

    private String itemUseFilter(String rawRest) {
        String s = rawRest.strip();
        String low = s.toLowerCase(Locale.ROOT);
        String[] prefixes = {
                "item use start", "item use tick", "item use stop",
                "release using", "start using", "begin using", "holding item",
                "stop using", "hold start", "hold release", "hold tick", "hold stop", "using"
        };
        int pLen = 0;
        for (String p : prefixes) {
            if (low.equals(p) || low.startsWith(p + " ")) {
                pLen = p.length();
                break;
            }
        }
        String tail = s.substring(pLen).strip();
        if (tail.isEmpty()) {
            return "*";
        }
        String lowTail = tail.toLowerCase(Locale.ROOT);
        if (lowTail.startsWith("of ")) {
            tail = tail.substring(3).strip();
        }
        if ((tail.startsWith("\"") && tail.endsWith("\"") && tail.length() >= 2)
                || (tail.startsWith("'") && tail.endsWith("'") && tail.length() >= 2)) {
            tail = tail.substring(1, tail.length() - 1).strip();
        }
        return tail.isEmpty() ? "*" : tail;
    }

    private String damageEventFilter(String rawRest) {
        String low = rawRest.strip().toLowerCase(Locale.ROOT);
        if (low.equals("damage by player") || low.equals("hurt by player")) {
            return "by_player";
        }
        int ofIdx = low.indexOf(" of ");
        if (ofIdx < 0) {
            return "*";
        }
        String tail = rawRest.strip().substring(ofIdx + 4).strip();
        if ((tail.startsWith("\"") && tail.endsWith("\"") && tail.length() >= 2)
                || (tail.startsWith("'") && tail.endsWith("'") && tail.length() >= 2)) {
            tail = tail.substring(1, tail.length() - 1).strip();
        }
        if (tail.startsWith("a ")) tail = tail.substring(2).strip();
        else if (tail.startsWith("an ")) tail = tail.substring(3).strip();
        return tail.isEmpty() ? "*" : tail.toLowerCase(Locale.ROOT);
    }

    @Nullable
    private String tabCompleteFilter(Line header, String rawRest) {
        String s = rawRest.strip();
        String low = s.toLowerCase(Locale.ROOT);
        int prefixLen = 0;
        if (low.startsWith("command tab complete")) {
            prefixLen = "command tab complete".length();
        } else if (low.startsWith("tab completion")) {
            prefixLen = "tab completion".length();
        } else if (low.startsWith("tab complete")) {
            prefixLen = "tab complete".length();
        }
        String tail = s.substring(prefixLen).strip();
        if (tail.isEmpty()) {
            return "*";
        }
        String lowTail = tail.toLowerCase(Locale.ROOT);
        if (lowTail.startsWith("of ")) {
            tail = tail.substring(3).strip();
        } else if (lowTail.startsWith("for ")) {
            tail = tail.substring(4).strip();
        } else {
            error(header, "need: on tab complete of /command:  or  on tab complete:",
                    "нужно: on tab complete of /команда:  или  on tab complete:");
            return null;
        }
        String lowCmd = tail.toLowerCase(Locale.ROOT);
        if (lowCmd.startsWith("command ")) {
            tail = tail.substring(8).strip();
        } else if (lowCmd.startsWith("commands ")) {
            tail = tail.substring(9).strip();
        }
        if (tail.isEmpty()) {
            error(header, "need command name after 'on tab complete of', e.g. on tab complete of /td:",
                    "укажите имя команды после 'on tab complete of', например: on tab complete of /td:");
            return null;
        }
        List<String> names = new ArrayList<>();
        for (String piece : tail.split("(?i)\\s+or\\s+|,")) {
            String c = piece.strip();
            if (c.length() >= 2 && c.startsWith("\"") && c.endsWith("\"")) {
                c = c.substring(1, c.length() - 1).strip();
            }
            if (c.startsWith("/")) {
                c = c.substring(1).strip();
            }
            if (c.isEmpty() || !c.matches("[A-Za-z0-9_:-]+")) {
                error(header, "invalid command name '" + piece.strip() + "' in 'on tab complete'",
                        "некорректное имя команды '" + piece.strip() + "' в 'on tab complete'");
                return null;
            }
            names.add(c.toLowerCase(Locale.ROOT));
        }
        return names.isEmpty() ? null : String.join(",", names);
    }

    /**
     * Эффекты управления Tab-дополнением:
     * - set [the] tab completions [for position <N>] to <v1> [and|, <v2> ...]
     * - add <v1> [...] to [the] tab completions [for position <N>]
     * - remove <v1> [...] from [the] tab completions [for position <N>]
     * - clear|delete [the] tab completions [for position <N>]
     */
    @Nullable
    private static Action tryParseTabCompletions(List<Token> t) throws ParseException {
        if (t.size() < 3) {
            return null;
        }
        String head = word(t, 0);
        if (head.equals("set") || head.equals("clear") || head.equals("delete") || head.equals("reset")) {
            int cur = 1;
            if (word(t, cur).equals("the")) {
                cur++;
            }
            int kwEnd = matchTabCompletionsKw(t, cur);
            if (kwEnd < 0) {
                return null;
            }
            cur = kwEnd;
            Expression posExpr = null;
            if (cur < t.size() && (word(t, cur).equals("for") || word(t, cur).equals("at")
                    || word(t, cur).equals("of") || word(t, cur).equals("position") || word(t, cur).equals("arg"))) {
                if (word(t, cur).equals("for") || word(t, cur).equals("at") || word(t, cur).equals("of")) {
                    cur++;
                }
                if (word(t, cur).equals("position") || word(t, cur).equals("arg") || word(t, cur).equals("argument")) {
                    cur++;
                }
                ExprParser.Parsed p = ExprParser.parse(t, cur);
                posExpr = p.expression();
                cur = p.end();
            }
            if (!head.equals("set")) {
                if (cur != t.size()) {
                    throw new ParseException("need: clear tab completions [for position <N>]",
                            "нужно: clear tab completions [for position <N>]");
                }
                return new Actions.ModifyTabCompletions("clear", posExpr, List.of());
            }
            if (!word(t, cur).equals("to")) {
                throw new ParseException("need: set tab completions [for position <N>] to \"val1\" and \"val2\"",
                        "нужно: set tab completions [for position <N>] to \"знач1\" and \"знач2\"");
            }
            List<Actions.TabSource> items = parseTabSourceItems(t, cur + 1, t.size());
            return new Actions.ModifyTabCompletions("set", posExpr, items);
        }
        if (head.equals("add") || head.equals("remove")) {
            String prep = head.equals("add") ? "to" : "from";
            int prepIdx = -1;
            int kwEnd = -1;
            for (int k = 2; k < t.size(); k++) {
                if (word(t, k).equals(prep)) {
                    int afterPrep = k + 1;
                    if (word(t, afterPrep).equals("the")) {
                        afterPrep++;
                    }
                    int m = matchTabCompletionsKw(t, afterPrep);
                    if (m > 0) {
                        prepIdx = k;
                        kwEnd = m;
                        break;
                    }
                }
            }
            if (prepIdx < 0) {
                return null;
            }
            List<Actions.TabSource> items = parseTabSourceItems(t, 1, prepIdx);
            Expression posExpr = null;
            int cur = kwEnd;
            if (cur < t.size()) {
                if (word(t, cur).equals("for") || word(t, cur).equals("at") || word(t, cur).equals("of")) {
                    cur++;
                }
                if (word(t, cur).equals("position") || word(t, cur).equals("arg") || word(t, cur).equals("argument")) {
                    cur++;
                }
                ExprParser.Parsed p = ExprParser.parse(t, cur);
                if (p.end() != t.size()) {
                    throw new ParseException("extra text after position in tab completions",
                            "лишний текст после номера позиции в tab completions");
                }
                posExpr = p.expression();
            }
            return new Actions.ModifyTabCompletions(head, posExpr, items);
        }
        return null;
    }

    private static int matchTabCompletionsKw(List<Token> t, int at) {
        String w1 = word(t, at);
        String w2 = word(t, at + 1);
        if (w1.equals("tab") && (w2.equals("completions") || w2.equals("completion")
                || w2.equals("completer") || w2.equals("completers"))) {
            return at + 2;
        }
        if (w1.equals("tab-completions") || w1.equals("tab_completions")
                || w1.equals("tab-completion") || w1.equals("tab_completion")) {
            return at + 1;
        }
        return -1;
    }

    private static List<Actions.TabSource> parseTabSourceItems(List<Token> t, int from, int to) throws ParseException {
        if (from >= to) {
            throw new ParseException("specify at least one tab completion value",
                    "укажите хотя бы одно значение для tab completions");
        }
        List<Actions.TabSource> out = new ArrayList<>();
        int segStart = from;
        int depth = 0;
        for (int i = from; i <= to; i++) {
            boolean split = false;
            if (i == to) {
                split = true;
            } else if (!t.get(i).quoted()) {
                String w = word(t, i);
                if (w.equals("(")) {
                    depth++;
                } else if (w.equals(")") && depth > 0) {
                    depth--;
                } else if (depth == 0 && (w.equals("and") || w.equals(","))) {
                    // Не делим "random integer between 1 and 5"!
                    boolean insideBetween = false;
                    for (int b = segStart; b < i; b++) {
                        if (word(t, b).equals("between")) {
                            insideBetween = true;
                            break;
                        }
                    }
                    if (!insideBetween || w.equals(",")) {
                        split = true;
                    }
                }
            }
            if (split) {
                if (segStart < i) {
                    out.add(parseSingleTabSource(t.subList(segStart, i)));
                }
                segStart = i + 1;
            }
        }
        if (out.isEmpty()) {
            throw new ParseException("specify at least one tab completion value",
                    "укажите хотя бы одно значение для tab completions");
        }
        return out;
    }

    private static Actions.TabSource parseSingleTabSource(List<Token> sub) throws ParseException {
        if (sub.size() == 1 && !sub.get(0).quoted()) {
            String raw = sub.get(0).value();
            if (raw.length() > 4 && raw.startsWith("{") && raw.endsWith("::*}")) {
                return new Actions.TabSource.ListVarItem(raw.substring(1, raw.length() - 1));
            }
        }
        ExprParser.Parsed parsed = ExprParser.parse(sub, 0);
        if (parsed.end() != sub.size()) {
            throw new ParseException("invalid value in tab completions: '" + joinTokens(sub, 0) + "'",
                    "некорректное выражение в tab completions: '" + joinTokens(sub, 0) + "'");
        }
        return new Actions.TabSource.ExprItem(parsed.expression());
    }

    private List<HudEntry> parseHudEntries(List<Line> children, String group, boolean update) throws ParseException {
        List<HudEntry> entries = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        int auto = 0;
        for (ParsedElement pe : parseScreenBody(children)) {
            if (pe.element() instanceof ButtonElement
                    || pe.element() instanceof com.scriptcraft.screen.InputElement
                    || pe.element() instanceof com.scriptcraft.screen.SliderElement
                    || pe.element() instanceof com.scriptcraft.screen.ToggleElement) {
                throw new ParseException("интерактивные элементы (button, input, slider, toggle) в HUD не поддерживаются — используйте open screen");
            }
            String id = pe.id();
            if (id.isEmpty()) {
                if (update) throw new ParseException("у каждого элемента update hud должен быть явный id");
                do {
                    id = group + "#" + (++auto);
                } while (ids.contains(id));
            }
            if (!ids.add(id)) {
                throw new ParseException("элемент с именем '" + id + "' уже есть в этом HUD");
            }
            // HUD visibility is mutable. Consume the initial GUI flag once so it
            // cannot veto a later HudOp.Visible or reappear in an update patch.
            boolean hidden = com.scriptcraft.screen.ScreenMeta.isHidden(pe.element());
            entries.add(new HudEntry(id, group, !hidden,
                    hidden ? com.scriptcraft.screen.ScreenMeta.withHidden(pe.element(), false) : pe.element()));
        }
        if (entries.size() > com.scriptcraft.hud.HudManager.MAX_ELEMENTS) {
            throw new ParseException("слишком много элементов в одном HUD (максимум "
                    + com.scriptcraft.hud.HudManager.MAX_ELEMENTS + ")");
        }
        return entries;
    }

    /** Строки элементов open screen / create hud. Вложенные строки есть только у list. */
    private List<ParsedElement> parseScreenBody(List<Line> body) {
        List<ParsedElement> out = new ArrayList<>();
        if (body.isEmpty()) {
            return out;
        }
        int base = body.get(0).indent();
        int i = 0;
        while (i < body.size()) {
            Line line = body.get(i);
            int end = blockEnd(body, i);
            List<Line> nested = body.subList(i + 1, end);
            if (line.indent() != base) {
                error(line,
                        "bad indent on '" + shortSnippet(line.text()) + "' (expected " + base + " spaces, got " + line.indent() + " — align all elements inside this block equally)",
                        "неверный отступ у строки '" + shortSnippet(line.text()) + "' (ожидалось " + base + " пробел(ов), получено " + line.indent() + " — выровняйте элементы блока на один отступ)");
            } else {
                try {
                    String text = line.text();
                    if (text.endsWith(":")) {
                        text = text.substring(0, text.length() - 1).strip();
                    }
                    String kind = text.toLowerCase(Locale.ROOT);
                    int space = kind.indexOf(' ');
                    if (space >= 0) {
                        kind = kind.substring(0, space);
                    }
                    if (kind.equals("list")) {
                        out.add(parseList(line, text, nested));
                    } else if (!nested.isEmpty()) {
                        error(nested.get(0), "вложенные строки бывают только у list");
                    } else {
                        out.addAll(parseElements(line));
                    }
                } catch (ParseException e) {
                    error(line, e.getMessage());
                }
            }
            i = end;
        }
        return out;
    }

    private ParsedElement parseList(Line line, String text, List<Line> nested) throws ParseException {
        List<Token> t = Tokenizer.tokenize(text);
        int idx = 1;
        boolean horizontal = false;
        boolean select = false;
        boolean hidden = false;
        boolean disabled = false;
        boolean listFullscreen = false;
        boolean noScrollbar = false;
        String header = "";
        String from = "";
        String id = "";
        String tooltip = "";
        String emptyText = "";
        String columnWidths = "";
        String hoverSound = "";
        float hoverVolume = 0.45f;
        float hoverPitch = 1.0f;
        String hoverAction = "";
        int rowHeight = ListElement.ROW;
        int spacing = 0;
        float rowScale = 1.0f;
        byte align = ListElement.ALIGN_LEFT;
        int bgColor = ListElement.DEFAULT_BG;
        int borderColor = ListElement.DEFAULT_BORDER;
        int x = 0, y = 0, w = 120, h = 140, layer = 0;
        int color = 0xFFFFFFFF;
        String listDesign = "";
        String listFont = "";
        byte listVAlign = com.scriptcraft.screen.ScreenMeta.VALIGN_AUTO;
        int listWrap = 0;
        int listFontSize = 0;
        String listAnim = "";
        String listEnterAnim = "";
        String listExitAnim = "";
        String listIdleAnim = "";
        String listTextAnim = "";
        float listTextSpeed = 1.0f;
        boolean listTextLoop = false;
        int listInMs = 320;
        int listOutMs = 260;
        int listHoverMs = 130;
        int listDelayMs = 0;
        String listAnimAfter = "";
        int listAnimStayMs = 0;
        int listAnimStaggerMs = 0;
        int listHoverDelayMs = -1, listExitDelayMs = -1, listIdleDelayMs = -1, listTextDelayMs = -1, listListDelayMs = -1;
        float listAmp = 1.0f;
        float listHoverAmp = 0f, listEnterAmp = 0f, listExitAmp = 0f, listIdleAmp = 0f, listTextAmp = 0f, listListAmp = 0f;
        float listAnimSpeed = 1.0f, listHoverSpeed = 0f, listIdleSpeed = 0f, listListSpeed = 0f;
        int listAnimColor = 0;
        String listEase = "";
        Boolean listClickable = null;
        String listClickSound = "";
        String listGroup = "";
        boolean listDraggable = false;
        boolean listDragHandle = false;
        Anchor anchor = Anchor.CENTER;
        while (idx < t.size()) {
            String opt = word(t, idx);
            switch (opt) {
                case "vertical" -> {
                    horizontal = false;
                    idx++;
                }
                case "horizontal" -> {
                    horizontal = true;
                    idx++;
                }
                case "select" -> {
                    select = true;
                    idx++;
                }
                case "disabled", "inactive" -> {
                    if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        disabled = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        disabled = true;
                        idx++;
                    }
                }
                case "active", "enabled" -> {
                    if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        disabled = word(t, idx + 1).equals("false");
                        idx += 2;
                    } else {
                        disabled = false;
                        idx++;
                    }
                }
                case "from" -> {
                    if (idx + 1 >= t.size() || !t.get(idx + 1).value().endsWith("::*}")) {
                        throw new ParseException("нужно: from {имя::*}");
                    }
                    String token = t.get(idx + 1).value();
                    from = token.substring(1, token.length() - 1);
                    idx += 2;
                }
                case "header" -> {
                    header = quoted(t, idx + 1);
                    idx += 2;
                }
                case "empty_text", "empty-text", "empty", "placeholder" -> {
                    emptyText = quoted(t, idx + 1);
                    idx += 2;
                }
                case "columns", "widths" -> {
                    columnWidths = quoted(t, idx + 1);
                    idx += 2;
                }
                case "row_height", "row-height", "item_height", "item-height", "row_size", "row-size" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: row_height <число>");
                    rowHeight = Math.max(8, Math.min(120, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "spacing", "gap" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: spacing <число>");
                    spacing = Math.max(0, Math.min(32, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "scale", "row_scale", "row-scale", "text_scale", "text-scale" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: scale <число>");
                    rowScale = (float) Math.max(0.5, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "align" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: align left|center|right");
                    align = ListElement.parseAlign(t.get(idx + 1).value(), ListElement.ALIGN_LEFT);
                    idx += 2;
                }
                case "centered" -> {
                    align = ListElement.ALIGN_CENTER;
                    idx++;
                }
                case "background", "bg" -> {
                    if (idx + 1 < t.size() && word(t, idx + 1).equals("none")) {
                        bgColor = 0;
                    } else {
                        bgColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    }
                    idx += 2;
                }
                case "border" -> {
                    if (idx + 1 < t.size() && word(t, idx + 1).equals("none")) {
                        borderColor = 0;
                    } else {
                        borderColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    }
                    idx += 2;
                }
                case "at" -> {
                    if (idx + 2 >= t.size()) {
                        throw new ParseException("нужно: at X Y");
                    }
                    x = parseInt(t.get(idx + 1).value());
                    y = parseInt(t.get(idx + 2).value());
                    idx += 3;
                }
                case "size" -> {
                    Matcher m = SIZE.matcher(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (!m.matches()) {
                        throw new ParseException("нужно: size ШИРИНАxВЫСОТА, например 130x160");
                    }
                    w = Integer.parseInt(m.group(1));
                    h = Integer.parseInt(m.group(2));
                    idx += 2;
                }
                case "anchor" -> {
                    Anchor a = Anchor.byName(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (a == null) {
                        throw new ParseException("неизвестный anchor");
                    }
                    anchor = a;
                    idx += 2;
                }
                case "layer" -> {
                    if (idx + 1 >= t.size()) {
                        throw new ParseException("нужно: layer N");
                    }
                    layer = parseInt(t.get(idx + 1).value());
                    idx += 2;
                }
                case "color" -> {
                    color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "id" -> {
                    if (idx + 1 >= t.size()) {
                        throw new ParseException("нужно: id имя");
                    }
                    id = EffectPatterns.hudName(t.get(idx + 1).value());
                    idx += 2;
                }
                case "hidden" -> {
                    hidden = true;
                    idx++;
                }
                case "scrollbar", "slider" -> {
                    noScrollbar = false;
                    idx++;
                }
                case "no" -> {
                    String nextOpt = word(t, idx + 1);
                    if (!nextOpt.equals("scrollbar") && !nextOpt.equals("slider")) {
                        throw new ParseException("ожидается 'no scrollbar' или 'no slider'");
                    }
                    noScrollbar = true;
                    idx += 2;
                }
                case "tooltip", "hover" -> {
                    tooltip = quoted(t, idx + 1);
                    idx += 2;
                }
                case "hover_sound", "hover-sound", "hsound" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_sound <звук>");
                    hoverSound = t.get(idx + 1).value().strip();
                    int cur = idx + 2;
                    if (cur < t.size() && word(t, cur).equals("with")) cur++;
                    if (cur + 1 < t.size() && (word(t, cur).equals("volume") || word(t, cur).equals("vol"))) {
                        hoverVolume = (float) parseDouble(t.get(cur + 1).value());
                        cur += 2;
                        if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                            hoverPitch = (float) parseDouble(t.get(cur + 1).value());
                            cur += 2;
                        }
                    } else if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                        hoverPitch = (float) parseDouble(t.get(cur + 1).value());
                        cur += 2;
                    }
                    idx = cur;
                }
                case "hover_volume", "hover-volume", "hvol" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_volume <число>");
                    hoverVolume = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "hover_pitch", "hover-pitch", "hpitch" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_pitch <число>");
                    hoverPitch = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "on_hover", "on-hover", "hover_run", "hover-run" -> {
                    ParsedScreenRun parsedHover = parseScreenRun(line, t, idx, false);
                    hoverAction = parsedHover.action();
                    idx = parsedHover.nextIdx();
                }
                case "design", "style" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: design vanilla|nanovg");
                    listDesign = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT);
                    idx += 2;
                }
                case "nanovg" -> {
                    listDesign = "nanovg";
                    idx++;
                }
                case "vanilla" -> {
                    listDesign = "vanilla";
                    idx++;
                }
                case "font" -> {
                    listFont = quoted(t, idx + 1);
                    idx += 2;
                }
                case "valign", "v_align", "v-align" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: valign top|middle|bottom");
                    listVAlign = com.scriptcraft.screen.ScreenMeta.parseVAlign(t.get(idx + 1).value(), com.scriptcraft.screen.ScreenMeta.VALIGN_AUTO);
                    idx += 2;
                }
                case "wrap", "wrap_width", "wrap-width" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: wrap <число>");
                    listWrap = Math.max(0, Math.min(2000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "font_size", "font-size" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: font_size <число>");
                    listFontSize = Math.max(0, Math.min(72, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "list_anim", "list-anim", "row_anim", "row-anim", "hover_anim", "hover-anim", "hanim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: list_anim glide|accent_bar|wave|shimmer|pop|none");
                    listAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "enter_anim", "enter-anim", "open_anim", "open-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: enter_anim fade|pop|slide_up|slide_down|slide_left|slide_right|none");
                    listEnterAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "idle_anim", "idle-anim", "loop_anim", "loop-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_anim float|pulse|glow|shimmer|sway|none");
                    listIdleAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "exit_anim", "exit-anim", "close_anim", "close-anim", "out_anim", "out-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: exit_anim fade_out|shrink|fly_up|fly_down|fly_left|fly_right|none");
                    listExitAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "in_ms", "enter_ms", "enter-ms", "anim_in", "anim-in" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: in_ms <мс>");
                    listInMs = Math.max(40, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "out_ms", "exit_ms", "exit-ms", "anim_out", "anim-out" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: out_ms <мс>");
                    listOutMs = Math.max(40, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_ms", "hover-ms", "anim_hover", "anim-hover" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_ms <мс>");
                    listHoverMs = Math.max(20, Math.min(3000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_delay", "anim-delay", "delay_ms", "delay-ms" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_delay <мс>");
                    listDelayMs = Math.max(-5000, Math.min(15000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_after", "anim-after", "after_anim", "after-anim", "after" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_after \"<element_id>[:enter|text|exit]\"");
                    listAnimAfter = t.get(idx + 1).value().replace("\"", "").strip();
                    idx += 2;
                }
                case "stay", "anim_stay", "anim-stay", "auto_hide", "auto-hide" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: stay <мс | 2.5s>");
                    listAnimStayMs = parseMsToken(t.get(idx + 1).value());
                    idx += 2;
                }
                case "stagger", "group_stagger", "group-stagger", "anim_stagger", "anim-stagger" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: stagger <мс>");
                    listAnimStaggerMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_amp", "anim-amp", "anim_power", "amp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_amp <число>");
                    listAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_amp", "hover-amp", "hamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_amp <число>");
                    listHoverAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "enter_amp", "enter-amp", "enamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: enter_amp <число>");
                    listEnterAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "exit_amp", "exit-amp", "examp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: exit_amp <число>");
                    listExitAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "idle_amp", "idle-amp", "iamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_amp <число>");
                    listIdleAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_amp", "text-amp", "tamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_amp <число>");
                    listTextAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "list_amp", "list-amp", "lamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: list_amp <число>");
                    listListAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_speed", "anim-speed", "aspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_speed <число>");
                    listAnimSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_speed", "hover-speed", "hspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_speed <число>");
                    listHoverSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "idle_speed", "idle-speed", "ispeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_speed <число>");
                    listIdleSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "list_speed", "list-speed", "lspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: list_speed <число>");
                    listListSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_delay", "hover-delay", "hdelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_delay <мс>");
                    listHoverDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "exit_delay", "exit-delay", "xdelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: exit_delay <мс>");
                    listExitDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "idle_delay", "idle-delay", "idelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_delay <мс>");
                    listIdleDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_delay", "text-delay", "tdelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_delay <мс>");
                    listTextDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "list_delay", "list-delay", "ldelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: list_delay <мс>");
                    listListDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_color", "anim-color", "acolor" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_color <#цвет>");
                    listAnimColor = word(t, idx + 1).equals("none") ? 0 : parseColor(t.get(idx + 1).value());
                    idx += 2;
                }
                case "anim_ease", "anim-ease", "easing" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_ease ease_out|spring|smooth|bounce|linear");
                    listEase = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "fullscreen", "fill_screen", "fill-screen" -> {
                    listFullscreen = true;
                    idx++;
                }
                case "text_anim", "text-anim", "tanim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars|none");
                    listTextAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "text_speed", "text-speed", "tspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_speed <число>");
                    listTextSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_loop", "text-loop", "tloop" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        listTextLoop = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        listTextLoop = true;
                        idx++;
                    }
                }
                case "clickable", "interactive" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false")
                            || word(t, idx + 1).equals("yes") || word(t, idx + 1).equals("no"))) {
                        String v = word(t, idx + 1);
                        listClickable = v.equals("true") || v.equals("yes");
                        idx += 2;
                    } else {
                        listClickable = true;
                        idx++;
                    }
                }
                case "no_click", "no-click", "non_clickable", "non-clickable", "unclickable" -> {
                    listClickable = false;
                    idx++;
                }
                case "click_sound", "click-sound", "csound" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: click_sound \"<звук>|none\"");
                    listClickSound = t.get(idx + 1).value().strip();
                    idx += 2;
                }
                case "group", "grp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: group \"<имя>\"");
                    listGroup = t.get(idx + 1).value().strip();
                    idx += 2;
                }
                case "draggable", "drag" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false")
                            || word(t, idx + 1).equals("yes") || word(t, idx + 1).equals("no"))) {
                        String v = word(t, idx + 1);
                        listDraggable = v.equals("true") || v.equals("yes");
                        idx += 2;
                    } else {
                        listDraggable = true;
                        idx++;
                    }
                }
                case "drag_handle", "drag-handle", "handle" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        listDragHandle = word(t, idx + 1).equals("true");
                        if (listDragHandle) listDraggable = true;
                        idx += 2;
                    } else {
                        listDragHandle = true;
                        listDraggable = true;
                        idx++;
                    }
                }
                default -> throw new ParseException("у list нет параметра '" + opt + "' (from, vertical, horizontal, select, header, row_height, spacing, scale, align, valign, wrap, font, design, disabled, active, empty_text, columns, background, border, at, size, anchor, layer, color, id, hidden, tooltip, hover_sound, on_hover, list_anim, text_anim, no scrollbar, clickable, no_click, click_sound, group, draggable, drag_handle)");
            }
        }
        Layout layout = new Layout(x, y, w, h, anchor, color, layer);
        StringBuilder listTagSb = new StringBuilder();
        if (disabled) listTagSb.append("dis1");
        if (listFullscreen) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("fs=1");
        }
        if (listClickable != null) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("cl=").append(listClickable ? '1' : '0');
        }
        if (!listClickSound.isEmpty()) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("cs=").append(listClickSound.replace(';', '_'));
        }
        if (!listGroup.isEmpty()) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("grp=").append(listGroup.replace(';', '_'));
        }
        if (listDraggable) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("drg=1");
        }
        if (listDragHandle) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("dh=1");
        }
        if ("nanovg".equals(listDesign)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("dsn=nanovg");
        }
        if (!listFont.isEmpty() && !"default".equalsIgnoreCase(listFont)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("fnt=").append(listFont.strip().replace(';', '_'));
        }
        if (listVAlign != com.scriptcraft.screen.ScreenMeta.VALIGN_AUTO) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("va=").append(listVAlign == com.scriptcraft.screen.ScreenMeta.VALIGN_TOP ? "t" : (listVAlign == com.scriptcraft.screen.ScreenMeta.VALIGN_MIDDLE ? "m" : "b"));
        }
        if (listWrap > 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ww=").append(listWrap);
        }
        if (listFontSize > 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("fsz=").append(listFontSize);
        }
        if (!listAnim.isEmpty() && !"none".equals(listAnim) && !"off".equals(listAnim)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ls_a=").append(listAnim);
        }
        if (!listEnterAnim.isEmpty() && !"none".equals(listEnterAnim) && !"off".equals(listEnterAnim)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("en_a=").append(listEnterAnim);
        }
        if (!listIdleAnim.isEmpty() && !"none".equals(listIdleAnim) && !"off".equals(listIdleAnim)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("id_a=").append(listIdleAnim);
        }
        if (!listExitAnim.isEmpty() && !"none".equals(listExitAnim) && !"off".equals(listExitAnim)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ex_a=").append(listExitAnim);
        }
        if (listInMs != 320) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ai=").append(listInMs);
        }
        if (listOutMs != 260) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ao=").append(listOutMs);
        }
        if (listHoverMs != 130) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ah=").append(listHoverMs);
        }
        if (listDelayMs != 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ad=").append(listDelayMs);
        }
        if (!listAnimAfter.isEmpty()) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("af=").append(listAnimAfter.replace(';', '_'));
        }
        if (listAnimStayMs > 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("sty=").append(listAnimStayMs);
        }
        if (listAnimStaggerMs > 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("stg=").append(listAnimStaggerMs);
        }
        if (Math.abs(listAmp - 1.0f) >= 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("aa=").append(String.format(Locale.ROOT, "%.2f", listAmp));
        }
        if (listHoverAmp > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("haa=").append(String.format(Locale.ROOT, "%.2f", listHoverAmp));
        }
        if (listEnterAmp > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ena=").append(String.format(Locale.ROOT, "%.2f", listEnterAmp));
        }
        if (listExitAmp > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("exa=").append(String.format(Locale.ROOT, "%.2f", listExitAmp));
        }
        if (listIdleAmp > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ida=").append(String.format(Locale.ROOT, "%.2f", listIdleAmp));
        }
        if (listTextAmp > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("txa=").append(String.format(Locale.ROOT, "%.2f", listTextAmp));
        }
        if (listListAmp > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("lsa=").append(String.format(Locale.ROOT, "%.2f", listListAmp));
        }
        if (Math.abs(listAnimSpeed - 1.0f) >= 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("asp=").append(String.format(Locale.ROOT, "%.2f", listAnimSpeed));
        }
        if (listHoverSpeed > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("hsp=").append(String.format(Locale.ROOT, "%.2f", listHoverSpeed));
        }
        if (listIdleSpeed > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("isp=").append(String.format(Locale.ROOT, "%.2f", listIdleSpeed));
        }
        if (listListSpeed > 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("lsp=").append(String.format(Locale.ROOT, "%.2f", listListSpeed));
        }
        if (listHoverDelayMs >= 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("hdly=").append(listHoverDelayMs);
        }
        if (listExitDelayMs >= 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("xdly=").append(listExitDelayMs);
        }
        if (listIdleDelayMs >= 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("idly=").append(listIdleDelayMs);
        }
        if (listTextDelayMs >= 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("tdly=").append(listTextDelayMs);
        }
        if (listListDelayMs >= 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ldly=").append(listListDelayMs);
        }
        if (listAnimColor != 0) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ac=").append(String.format(Locale.ROOT, "%08X", listAnimColor));
        }
        if (!listEase.isEmpty() && !"ease_out".equals(listEase) && !"default".equals(listEase)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("ae=").append(listEase);
        }
        if (!listTextAnim.isEmpty() && !"none".equals(listTextAnim) && !"off".equals(listTextAnim)) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("tx_a=").append(listTextAnim);
        }
        if (Math.abs(listTextSpeed - 1.0f) >= 0.01f) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("tx_sp=").append(String.format(Locale.ROOT, "%.2f", listTextSpeed));
        }
        if (listTextLoop) {
            if (!listTagSb.isEmpty()) listTagSb.append(';');
            listTagSb.append("tx_lp=1");
        }
        String listExtra = com.scriptcraft.screen.ScreenMeta.appendHoverTags(
                listTagSb.toString(), hoverSound, hoverVolume, hoverPitch, hoverAction);
        String packedHeader = com.scriptcraft.screen.ScreenMeta.pack(id, false, noScrollbar ? "noslider" : "", hidden, tooltip,
                listExtra, header);
        if (!from.isEmpty()) {
            ParsedRowResult template;
            if (nested.isEmpty()) {
                template = new ParsedRowResult(new ListElement.Row("%loop-index% x%loop-value%", ""), "");
            } else {
                int firstEnd = blockEnd(nested, 0);
                List<Line> tmplChildren = firstEnd > 1 ? nested.subList(1, firstEnd) : List.of();
                template = parseRow(nested.get(0), tmplChildren);
            }
            return new ParsedElement(id, new VariableListElement(
                    layout, packedHeader, horizontal, select, disabled, rowHeight, spacing, rowScale,
                    align, bgColor, borderColor, emptyText, columnWidths,
                    from, template.row(), template.rawBarExpr()));
        }
        List<ListElement.Row> rows = new ArrayList<>();
        if (!nested.isEmpty()) {
            int base = nested.get(0).indent();
            int i = 0;
            while (i < nested.size()) {
                Line rowLine = nested.get(i);
                int rowEnd = blockEnd(nested, i);
                if (rowLine.indent() != base) {
                    error(rowLine, "неверный отступ");
                } else {
                    List<Line> rowChildren = rowEnd > i + 1 ? nested.subList(i + 1, rowEnd) : List.of();
                    rows.add(parseRow(rowLine, rowChildren).row());
                }
                i = rowEnd;
            }
        }
        return new ParsedElement(id, new ListElement(layout, packedHeader, horizontal, select, disabled,
                rowHeight, spacing, rowScale, align, bgColor, borderColor, emptyText, columnWidths, List.copyOf(rows)));
    }

    private record ParsedRowResult(ListElement.Row row, String rawBarExpr) {
    }

    private ParsedRowResult parseRow(Line line, List<Line> children) throws ParseException {
        String rawRowText = line.text().strip();
        if (rawRowText.endsWith(":")) {
            rawRowText = rawRowText.substring(0, rawRowText.length() - 1).strip();
        }
        List<Token> t = Tokenizer.tokenize(rawRowText);
        String head = word(t, 0);
        if (head.equals("separator") || head.equals("divider")) {
            int idx = 1;
            String label = "";
            if (idx < t.size() && t.get(idx).quoted()) {
                label = t.get(idx).value();
                idx++;
            }
            int sepColor = 0;
            int customH = 0;
            int customW = 0;
            byte align = ListElement.ALIGN_INHERIT;
            String sepFont = "";
            int sepFontSize = 0;
            while (idx < t.size()) {
                String opt = word(t, idx);
                switch (opt) {
                    case "color" -> {
                        sepColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                        idx += 2;
                    }
                    case "height", "h" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: height <число>");
                        customH = Math.max(2, Math.min(80, parseInt(t.get(idx + 1).value())));
                        idx += 2;
                    }
                    case "width", "w" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: width <число>");
                        customW = Math.max(2, Math.min(1000, parseInt(t.get(idx + 1).value())));
                        idx += 2;
                    }
                    case "align" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: align left|center|right");
                        align = ListElement.parseAlign(t.get(idx + 1).value(), ListElement.ALIGN_CENTER);
                        idx += 2;
                    }
                    case "left", "center", "centered", "right" -> {
                        align = ListElement.parseAlign(opt.equals("centered") ? "center" : opt, ListElement.ALIGN_CENTER);
                        idx++;
                    }
                    case "font" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: font <имя>");
                        sepFont = t.get(idx + 1).value().strip();
                        idx += 2;
                    }
                    case "font_size", "fontsize" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: font_size <число>");
                        sepFontSize = Math.max(6, Math.min(72, parseInt(t.get(idx + 1).value())));
                        idx += 2;
                    }
                    default -> throw new ParseException("у separator нет параметра '" + opt + "' (color, height, width, align, font, font_size)");
                }
            }
            String sepExtra = "";
            if (!sepFont.isEmpty() && !"default".equalsIgnoreCase(sepFont)) {
                sepExtra = "fnt=" + sepFont.replace(';', '_');
            }
            if (sepFontSize > 0) {
                sepExtra = sepExtra.isEmpty() ? ("fsz=" + sepFontSize) : (sepExtra + ";fsz=" + sepFontSize);
            }
            String packedSep = sepExtra.isEmpty() ? "" : com.scriptcraft.screen.ScreenMeta.pack("", false, "", false, "", sepExtra, "");
            ListElement.Row sep = new ListElement.Row(
                    ListElement.RowKind.SEPARATOR, label, "", "", 1, "", "", 0,
                    -1f, 0, "", "", customW, customH, align, ListElement.STATE_NORMAL, sepColor, "", packedSep);
            return new ParsedRowResult(sep, "");
        }
        if (head.equals("empty") || head.equals("spacer") || head.equals("blank")) {
            int idx = 1;
            int customH = 0;
            int customW = 0;
            if (idx < t.size() && !t.get(idx).quoted() && t.get(idx).value().matches("\\d+")) {
                customH = Math.max(2, Math.min(160, parseInt(t.get(idx).value())));
                idx++;
            }
            while (idx < t.size()) {
                String opt = word(t, idx);
                switch (opt) {
                    case "height", "h" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: height <число>");
                        customH = Math.max(2, Math.min(160, parseInt(t.get(idx + 1).value())));
                        idx += 2;
                    }
                    case "width", "w" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: width <число>");
                        customW = Math.max(2, Math.min(1000, parseInt(t.get(idx + 1).value())));
                        idx += 2;
                    }
                    default -> throw new ParseException("у empty/spacer нет параметра '" + opt + "' (height, width)");
                }
            }
            return new ParsedRowResult(ListElement.Row.empty(customW, customH), "");
        }
        if (!head.equals("row")) {
            throw new ParseException("внутри list пишется row \"текст\" [...], separator [\"текст\"] или empty [высота]");
        }
        int idx = 1;
        String label = "";
        if (idx < t.size() && t.get(idx).quoted()) {
            label = t.get(idx).value();
            idx++;
        }
        String rightText = "";
        String icon = "";
        int iconCount = 1;
        String headSkin = "";
        String badge = "";
        int badgeColor = 0xFFF59E0B;
        float barProgress = -1f;
        String rawBarExpr = "";
        int barColor = 0xFF3B82F6;
        String buttonLabel = "";
        String buttonRawAction = "";
        int customW = 0;
        int customH = 0;
        byte align = ListElement.ALIGN_INHERIT;
        byte state = ListElement.STATE_NORMAL;
        int rowColor = 0;
        String tooltip = "";
        String action = "";
        String rowHoverSound = "";
        float rowHoverVol = 0.45f;
        float rowHoverPitch = 1.0f;
        String rowHoverAct = "";
        String rowFont = "";
        int rowFontSize = 0;
        boolean keepOpen = false;

        // Индивидуальный визуал строки, средняя колонка (mid) и боксы 3 колонок (left / mid / right)
        String midText = "";
        int rowGrad = 0, rowBorder = 0, rowRadius = -1, rowAccent = 0, rowHoverCol = 0;
        String rowTextAnim = "";
        float rowTextSpeed = 0f;
        boolean rowTextLoop = false;
        boolean lBox = false, mBox = false, rBox = false;
        int lBg = 0, lBrd = 0, lRad = 3, lPad = 4, lCol = 0;
        int mBg = 0, mBrd = 0, mRad = 3, mPad = 4, mCol = 0;
        int rBg = 0, rBrd = 0, rRad = 3, rPad = 4, rCol = 0;
        String lAnim = "", mAnim = "", rAnim = "";

        while (idx < t.size()) {
            String opt = word(t, idx);
            switch (opt) {
                case "run", "function" -> {
                    ParsedScreenRun parsedRun = parseScreenRun(line, t, idx, opt.equals("function"));
                    action = parsedRun.action();
                    idx = parsedRun.nextIdx();
                }
                case "close" -> {
                    if (action.isEmpty()) {
                        action = "close";
                    }
                    keepOpen = false;
                    idx++;
                }
                case "keep", "stay" -> {
                    expectWord(t, idx + 1, "open");
                    keepOpen = true;
                    idx += 2;
                }
                case "width", "w" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: width <число>");
                    customW = Math.max(8, Math.min(1000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "height", "h" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: height <число>");
                    customH = Math.max(8, Math.min(160, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "align" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: align left|center|right");
                    align = ListElement.parseAlign(t.get(idx + 1).value(), ListElement.ALIGN_LEFT);
                    idx += 2;
                }
                case "left", "center", "centered" -> {
                    align = ListElement.parseAlign(opt.equals("centered") ? "center" : opt, ListElement.ALIGN_LEFT);
                    idx++;
                }
                case "right" -> {
                    if (idx + 1 < t.size() && t.get(idx + 1).quoted()) {
                        rightText = t.get(idx + 1).value();
                        idx += 2;
                    } else {
                        align = ListElement.ALIGN_RIGHT;
                        idx++;
                    }
                }
                case "active", "selected", "current" -> {
                    state = ListElement.STATE_ACTIVE;
                    idx++;
                }
                case "disabled", "inactive" -> {
                    state = ListElement.STATE_DISABLED;
                    idx++;
                }
                case "color", "background", "bg", "row_bg", "row-bg" -> {
                    rowColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "mid", "middle", "center_text", "center-text", "mid_text", "mid-text" -> {
                    midText = quoted(t, idx + 1);
                    idx += 2;
                }
                case "row_grad", "row-grad", "grad", "gradient" -> {
                    rowGrad = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "row_border", "row-border", "border" -> {
                    rowBorder = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "row_radius", "row-radius", "radius" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: row_radius <0..16>");
                    rowRadius = Math.max(0, Math.min(16, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "row_accent", "row-accent", "accent" -> {
                    rowAccent = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "row_hover", "row-hover", "hover_bg", "hover-bg" -> {
                    rowHoverCol = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "text_anim", "text-anim", "tanim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars|none");
                    rowTextAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "text_speed", "text-speed", "tspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_speed <число>");
                    rowTextSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_loop", "text-loop", "tloop" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        rowTextLoop = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        rowTextLoop = true;
                        idx++;
                    }
                }
                case "left_box", "left-box" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        lBox = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else if (idx + 1 < t.size() && t.get(idx + 1).value().startsWith("#")) {
                        lBox = true;
                        lBg = parseColor(t.get(idx + 1).value());
                        idx += 2;
                    } else {
                        lBox = true;
                        idx++;
                    }
                }
                case "left_bg", "left-bg" -> { lBox = true; lBg = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "left_border", "left-border" -> { lBox = true; lBrd = word(t, idx + 1).equals("none") ? -1 : parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "left_radius", "left-radius" -> { lRad = Math.max(0, Math.min(16, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "3"))); idx += 2; }
                case "left_pad", "left-pad" -> { lPad = Math.max(1, Math.min(16, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "4"))); idx += 2; }
                case "left_color", "left-color" -> { lCol = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "left_anim", "left-anim" -> { if (idx + 1 >= t.size()) throw new ParseException("нужно: left_anim <анимация>"); lAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_'); idx += 2; }
                case "mid_box", "mid-box", "center_box", "center-box" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        mBox = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else if (idx + 1 < t.size() && t.get(idx + 1).value().startsWith("#")) {
                        mBox = true;
                        mBg = parseColor(t.get(idx + 1).value());
                        idx += 2;
                    } else {
                        mBox = true;
                        idx++;
                    }
                }
                case "mid_bg", "mid-bg", "center_bg", "center-bg" -> { mBox = true; mBg = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "mid_border", "mid-border", "center_border", "center-border" -> { mBox = true; mBrd = word(t, idx + 1).equals("none") ? -1 : parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "mid_radius", "mid-radius", "center_radius", "center-radius" -> { mRad = Math.max(0, Math.min(16, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "3"))); idx += 2; }
                case "mid_pad", "mid-pad", "center_pad", "center-pad" -> { mPad = Math.max(1, Math.min(16, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "4"))); idx += 2; }
                case "mid_color", "mid-color", "center_color", "center-color" -> { mCol = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "mid_anim", "mid-anim", "center_anim", "center-anim" -> { if (idx + 1 >= t.size()) throw new ParseException("нужно: mid_anim <анимация>"); mAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_'); idx += 2; }
                case "right_box", "right-box" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        rBox = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else if (idx + 1 < t.size() && t.get(idx + 1).value().startsWith("#")) {
                        rBox = true;
                        rBg = parseColor(t.get(idx + 1).value());
                        idx += 2;
                    } else {
                        rBox = true;
                        idx++;
                    }
                }
                case "right_bg", "right-bg" -> { rBox = true; rBg = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "right_border", "right-border" -> { rBox = true; rBrd = word(t, idx + 1).equals("none") ? -1 : parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "right_radius", "right-radius" -> { rRad = Math.max(0, Math.min(16, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "3"))); idx += 2; }
                case "right_pad", "right-pad" -> { rPad = Math.max(1, Math.min(16, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "4"))); idx += 2; }
                case "right_color", "right-color" -> { rCol = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : ""); idx += 2; }
                case "right_anim", "right-anim" -> { if (idx + 1 >= t.size()) throw new ParseException("нужно: right_anim <анимация>"); rAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_'); idx += 2; }
                case "tooltip", "hover" -> {
                    tooltip = quoted(t, idx + 1);
                    idx += 2;
                }
                case "subtext", "right_text", "right-text" -> {
                    rightText = quoted(t, idx + 1);
                    idx += 2;
                }
                case "icon", "image" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: icon \"<текстура или предмет>\"");
                    icon = t.get(idx + 1).value();
                    idx += 2;
                }
                case "item" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: item <предмет> [количество]");
                    icon = t.get(idx + 1).value();
                    idx += 2;
                    if (idx < t.size() && !t.get(idx).quoted() && t.get(idx).value().matches("\\d+")) {
                        iconCount = Math.max(1, Math.min(64, parseInt(t.get(idx).value())));
                        idx++;
                    }
                }
                case "head", "skin" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: head \"<ник|ссылка|ресурс>\"");
                    headSkin = t.get(idx + 1).value();
                    idx += 2;
                }
                case "badge" -> {
                    badge = quoted(t, idx + 1);
                    idx += 2;
                }
                case "badge_color", "badge-color" -> {
                    badgeColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "bar", "progress" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: bar <0..100 или V/M>");
                    rawBarExpr = t.get(idx + 1).value();
                    barProgress = com.scriptcraft.script.runtime.VariableLists.parseBarSpec(rawBarExpr);
                    if (barProgress < 0f && !rawBarExpr.contains("%") && !rawBarExpr.contains("{")) {
                        throw new ParseException("ожидается число 0..100 или дробь V/M для bar в row");
                    }
                    if (barProgress < 0f) barProgress = 0f;
                    idx += 2;
                }
                case "bar_color", "bar-color" -> {
                    barColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "button", "btn" -> {
                    buttonLabel = quoted(t, idx + 1);
                    idx += 2;
                }
                case "button_run", "button-run" -> {
                    ParsedScreenRun parsedRun = parseScreenRun(line, t, idx, false);
                    buttonRawAction = parsedRun.action();
                    idx = parsedRun.nextIdx();
                }
                case "hover_sound", "hover-sound", "hsound" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_sound <звук>");
                    rowHoverSound = t.get(idx + 1).value().strip();
                    int cur = idx + 2;
                    if (cur < t.size() && word(t, cur).equals("with")) cur++;
                    if (cur + 1 < t.size() && (word(t, cur).equals("volume") || word(t, cur).equals("vol"))) {
                        rowHoverVol = (float) parseDouble(t.get(cur + 1).value());
                        cur += 2;
                        if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                            rowHoverPitch = (float) parseDouble(t.get(cur + 1).value());
                            cur += 2;
                        }
                    } else if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                        rowHoverPitch = (float) parseDouble(t.get(cur + 1).value());
                        cur += 2;
                    }
                    idx = cur;
                }
                case "hover_volume", "hover-volume", "hvol" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_volume <число>");
                    rowHoverVol = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "hover_pitch", "hover-pitch", "hpitch" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_pitch <число>");
                    rowHoverPitch = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "on_hover", "on-hover", "hover_run", "hover-run" -> {
                    ParsedScreenRun parsedHover = parseScreenRun(line, t, idx, false);
                    rowHoverAct = parsedHover.action();
                    idx = parsedHover.nextIdx();
                }
                case "font" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: font <имя>");
                    rowFont = t.get(idx + 1).value().strip();
                    idx += 2;
                }
                case "font_size", "fontsize" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: font_size <число>");
                    rowFontSize = Math.max(6, Math.min(72, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                default -> throw new ParseException("у row нет параметра '" + opt + "' (run, on_hover, hover_sound, keep open, close, width, height, align, active, disabled, tooltip, icon, item, head, right, badge, bar, button, color, font, font_size)");
            }
        }
        StringBuilder rowExtraSb = new StringBuilder(com.scriptcraft.screen.ScreenMeta.appendHoverTags("", rowHoverSound, rowHoverVol, rowHoverPitch, rowHoverAct));
        String withDyn = com.scriptcraft.screen.ScreenMeta.appendDynamicBarTag(rowExtraSb.toString(), rawBarExpr);
        rowExtraSb.setLength(0);
        rowExtraSb.append(withDyn);
        if (!rowFont.isEmpty() && !"default".equalsIgnoreCase(rowFont)) {
            if (!rowExtraSb.isEmpty()) rowExtraSb.append(';');
            rowExtraSb.append("fnt=").append(rowFont.replace(';', '_'));
        }
        if (rowFontSize > 0) {
            if (!rowExtraSb.isEmpty()) rowExtraSb.append(';');
            rowExtraSb.append("fsz=").append(rowFontSize);
        }
        List<com.scriptcraft.screen.ListRowStyle.RowWidget> rowWidgets = new ArrayList<>();
        if (children != null && !children.isEmpty()) {
            for (Line child : children) {
                rowWidgets.add(parseRowWidget(child));
            }
        }
        var rowStyle = new com.scriptcraft.screen.ListRowStyle(
                midText, rowGrad, rowBorder, rowRadius, rowAccent, rowHoverCol,
                rowTextAnim, rowTextSpeed, rowTextLoop,
                new com.scriptcraft.screen.ListRowStyle.CellBox(lBox, lBg, lBrd, lRad, lPad, lCol, lAnim),
                new com.scriptcraft.screen.ListRowStyle.CellBox(mBox, mBg, mBrd, mRad, mPad, mCol, mAnim),
                new com.scriptcraft.screen.ListRowStyle.CellBox(rBox, rBg, rBrd, rRad, rPad, rCol, rAnim),
                rowWidgets);
        rowStyle.appendTags(rowExtraSb);
        String packedAct = com.scriptcraft.screen.ScreenMeta.pack("", keepOpen, "", false, "", rowExtraSb.toString(), action);
        String packedBtn = buttonRawAction.isEmpty() ? "" : com.scriptcraft.screen.ScreenMeta.pack("", keepOpen, "", false, buttonRawAction);
        ListElement.Row row = new ListElement.Row(
                ListElement.RowKind.NORMAL, label, rightText, icon, iconCount, headSkin,
                badge, badgeColor, barProgress, barColor, buttonLabel, packedBtn,
                customW, customH, align, state, rowColor, tooltip, packedAct);
        return new ParsedRowResult(row, rawBarExpr);
    }

    private com.scriptcraft.screen.ListRowStyle.RowWidget parseRowWidget(Line line) throws ParseException {
        List<Token> t = Tokenizer.tokenize(line.text());
        if (t.isEmpty()) {
            throw new ParseException("пустой суб-элемент внутри row");
        }
        String rawKind = word(t, 0);
        String kind = switch (rawKind) {
            case "box", "rect", "panel" -> "box";
            case "text", "label" -> "text";
            case "image", "img", "icon", "texture" -> "image";
            case "item", "slot" -> "item";
            case "player", "skin" -> "player";
            case "entity", "mob", "model" -> "entity";
            case "bar", "progress" -> "bar";
            default -> throw new ParseException("внутри row допустимы: box, text, image, item, player, entity, bar (получено '" + rawKind + "')");
        };
        int idx = 1;
        String value = "";
        int x = 4, y = 2;
        int w = switch (kind) {
            case "box" -> 48;
            case "text" -> 80;
            case "image", "item" -> 16;
            case "player", "entity" -> 28;
            case "bar" -> 50;
            default -> 24;
        };
        int h = switch (kind) {
            case "box" -> 14;
            case "text" -> 12;
            case "image", "item" -> 16;
            case "player", "entity" -> 32;
            case "bar" -> 6;
            default -> 14;
        };
        int color = switch (kind) {
            case "box" -> 0x661E293B;
            case "bar" -> 0xFF38BDF8;
            default -> 0xFFFFFFFF;
        };
        int border = switch (kind) {
            case "box" -> 0x9938BDF8;
            case "bar" -> 0xCC0B1120;
            default -> 0;
        };
        int radius = kind.equals("box") ? 3 : (kind.equals("bar") ? 3 : 0);
        float scale = 1.0f;
        float spinSpeed = 0f;
        boolean lookCursor = false;
        String textAnim = "";

        if (!kind.equals("box") && idx < t.size()) {
            String nextW = word(t, idx);
            if (t.get(idx).quoted() || (!nextW.equals("at") && !nextW.equals("size") && !nextW.equals("color")
                    && !nextW.equals("bg") && !nextW.equals("background") && !nextW.equals("border")
                    && !nextW.equals("radius") && !nextW.equals("scale") && !nextW.equals("spin")
                    && !nextW.equals("look") && !nextW.equals("text_anim") && !nextW.equals("text-anim"))) {
                value = t.get(idx).value();
                idx++;
            }
        }
        if (kind.equals("player") && value.isEmpty()) value = "%player%";
        if (kind.equals("entity") && value.isEmpty()) value = "minecraft:zombie";
        if (kind.equals("bar") && value.isEmpty()) value = "50/100";

        while (idx < t.size()) {
            String opt = word(t, idx);
            switch (opt) {
                case "at" -> {
                    if (idx + 2 >= t.size()) throw new ParseException("нужно: at X Y");
                    x = parseInt(t.get(idx + 1).value());
                    y = parseInt(t.get(idx + 2).value());
                    idx += 3;
                }
                case "size" -> {
                    Matcher m = SIZE.matcher(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (!m.matches()) throw new ParseException("нужно: size WxH, например 32x32");
                    w = Math.max(2, Math.min(1000, Integer.parseInt(m.group(1))));
                    h = Math.max(2, Math.min(400, Integer.parseInt(m.group(2))));
                    idx += 2;
                }
                case "color", "fill" -> {
                    color = word(t, idx + 1).equals("none") ? 0 : parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "bg", "background" -> {
                    int parsed = word(t, idx + 1).equals("none") ? 0 : parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (kind.equals("bar")) border = parsed;
                    else color = parsed;
                    idx += 2;
                }
                case "border", "outline" -> {
                    border = word(t, idx + 1).equals("none") ? 0 : parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "radius", "round" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: radius <0..24>");
                    radius = Math.max(0, Math.min(24, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "scale" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: scale <число>");
                    scale = (float) Math.max(0.2, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "spin", "rotate_speed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: spin <град/сек>");
                    spinSpeed = (float) Math.max(-720.0, Math.min(720.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "look" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: look cursor|none");
                    String lm = word(t, idx + 1);
                    lookCursor = lm.equals("cursor") || lm.equals("mouse") || lm.equals("true");
                    idx += 2;
                }
                case "text_anim", "text-anim", "tanim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_anim <анимация>");
                    textAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "value", "text", "skin" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно значение после " + opt);
                    value = t.get(idx + 1).value();
                    idx += 2;
                }
                default -> throw new ParseException("у суб-элемента '" + kind + "' нет параметра '" + opt + "' (at, size, color, bg, border, radius, scale, spin, look, text_anim)");
            }
        }
        return new com.scriptcraft.screen.ListRowStyle.RowWidget(
                kind, x, y, w, h, value, color, border, radius, scale, spinSpeed, lookCursor, textAnim);
    }

    private record ParsedScreenRun(String action, int nextIdx) {
    }

    /**
     * Разбирает действие клика элемента экрана (button, text, image, slot, row):
     * - run "/cmd" или run "cmd" -> "/cmd"
     * - run "Func(a, b)" -> "fn:Func(a, b)"
     * - run Func(a, b) или function Func(a, b) или function "Func(a, b)" -> "fn:Func(a, b)"
     */
    private ParsedScreenRun parseScreenRun(Line line, List<Token> t, int optIdx, boolean forceFunction) throws ParseException {
        int i = optIdx + 1;
        if (!forceFunction && i < t.size() && !t.get(i).quoted() && word(t, i).equals("function")) {
            forceFunction = true;
            i++;
        }
        if (i >= t.size()) {
            throw new ParseException("после '" + word(t, optIdx) + "' ожидается команда в кавычках или вызов функции Name(...)");
        }
        if (t.get(i).quoted()) {
            String raw = t.get(i).value().strip();
            String rawLow = raw.toLowerCase(Locale.ROOT);
            if (!forceFunction && (rawLow.startsWith("vanilla:") || rawLow.startsWith("open vanilla "))) {
                String menu = rawLow.startsWith("vanilla:") ? raw.substring(8).strip() : raw.substring(13).strip();
                return new ParsedScreenRun("vanilla:" + menu, i + 1);
            }
            if (forceFunction || (!raw.startsWith("/") && raw.matches("[A-Za-z_][A-Za-z0-9_]*\\s*\\(.*\\)"))) {
                String call = raw.contains("(") ? raw : raw + "()";
                validateScreenFunctionCall(call);
                return new ParsedScreenRun("fn:" + call, i + 1);
            }
            return new ParsedScreenRun(raw.startsWith("/") ? raw : "/" + raw, i + 1);
        }
        // Некавычечный вызов функции: run Name(arg1, arg2) или function Name(arg1, arg2)
        String fnName = t.get(i).value().strip();
        if (!fnName.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new ParseException("ожидается текст в кавычках или вызов функции Name(...)");
        }
        int cur = i + 1;
        if (cur >= t.size() || !word(t, cur).equals("(")) {
            if (forceFunction) {
                return new ParsedScreenRun("fn:" + fnName + "()", cur);
            }
            throw new ParseException("ожидается '(' после имени функции '" + fnName + "' (или возьмите команду в кавычки)");
        }
        int depth = 0;
        int closeTokenIdx = -1;
        for (int k = cur; k < t.size(); k++) {
            if (!t.get(k).quoted()) {
                String w = t.get(k).value();
                if (w.equals("(")) depth++;
                else if (w.equals(")")) {
                    depth--;
                    if (depth == 0) {
                        closeTokenIdx = k;
                        break;
                    }
                }
            }
        }
        if (closeTokenIdx < 0) {
            throw new ParseException("незакрытая скобка ')' в вызове функции " + fnName);
        }
        String rawCall = extractRawCallFromLine(line.text(), fnName, cur + 1, closeTokenIdx, t);
        validateScreenFunctionCall(rawCall);
        return new ParsedScreenRun("fn:" + rawCall, closeTokenIdx + 1);
    }

    private static String extractRawCallFromLine(String lineText, String fnName, int argStartIdx, int closeIdx, List<Token> t) {
        if (argStartIdx >= closeIdx) {
            return fnName + "()";
        }
        // Находим вызов fnName(...) ВНЕ кавычек в исходной строке, чтобы не перепутать с текстом кнопки вроде button "Test(1)" run Test(player)
        Pattern p = Pattern.compile("\\b" + Pattern.quote(fnName) + "\\s*\\(");
        Matcher m = p.matcher(lineText);
        while (m.find()) {
            boolean insideStr = false;
            for (int j = 0; j < m.start(); j++) {
                if (lineText.charAt(j) == '"' && (j == 0 || lineText.charAt(j - 1) != '\\')) {
                    insideStr = !insideStr;
                }
            }
            if (insideStr) {
                continue;
            }
            int openPos = m.end() - 1;
            int depth = 0;
            boolean inQ = false;
            for (int k = openPos; k < lineText.length(); k++) {
                char c = lineText.charAt(k);
                if (c == '"' && (k == 0 || lineText.charAt(k - 1) != '\\')) {
                    inQ = !inQ;
                } else if (!inQ) {
                    if (c == '(') depth++;
                    else if (c == ')') {
                        depth--;
                        if (depth == 0) {
                            return fnName + lineText.substring(openPos, k + 1);
                        }
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder(fnName).append('(');
        for (int k = argStartIdx; k < closeIdx; k++) {
            if (k > argStartIdx) sb.append(", ");
            if (t.get(k).quoted()) {
                sb.append('"').append(t.get(k).value()).append('"');
            } else {
                sb.append(t.get(k).value());
            }
        }
        sb.append(')');
        return sb.toString();
    }

    private static void validateScreenFunctionCall(String call) throws ParseException {
        int open = call.indexOf('(');
        if (open <= 0 || !call.endsWith(")")) {
            throw new ParseException("некорректный вызов функции: " + call);
        }
        String name = call.substring(0, open).strip();
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new ParseException("некорректное имя функции: " + name);
        }
    }

    // ------------------------------------------------------------------ элементы экрана и HUD

    /** Разобранный элемент + имя для HUD ("" = без имени). */
    private record ParsedElement(String id, ScreenElement element) {
    }

    /** Какие параметры допустимы у каждого вида элемента (лишний параметр — понятная ошибка, а не тихое игнорирование). */
    private static final Set<String> ENTITY_OPT_SET = Set.of(
            "at", "size", "anchor", "color", "layer", "id", "run", "function", "close", "keep", "stay", "key", "hotkey",
            "hidden", "disabled", "inactive", "tooltip", "hover", "scale", "entity_size", "entity-size",
            "hscale", "hover_scale", "hover-scale", "follow", "hover_circle", "hover-circle", "hover_color", "hover-color",
            "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch",
            "on_hover", "on-hover", "hover_run", "hover-run",
            "skin", "model", "auto", "slim", "alex", "wide", "steve", "classic", "overlay", "no", "without",
            "translucent", "glow", "cape", "cloak", "layers", "skin_layer", "skin-layer", "skin_fps", "skin-fps",
            "anim", "animation", "player_anim", "player-anim",
            "yaw", "rotate", "rotation", "pitch", "roll", "spin", "look", "clip",
            "baby", "child", "sneak", "sneaking", "crouch", "crouching", "walk", "walking", "nametag", "nbt",
            "with", "weapon", "hand", "mainhand", "offhand", "shield", "helmet", "head", "chestplate", "chest", "leggings", "legs", "boots", "feet"
    );

    private static final Set<String> CAMERA_OPT_SET = Set.of(
            "at", "pos", "from", "cam", "cam_pos", "cam-pos", "camera",
            "offset", "cam_offset", "cam-offset", "mirror_offset", "mirror-offset",
            "size", "anchor", "layer", "id",
            "yaw", "pitch", "looking", "look", "fov", "fps", "res", "resolution", "cam_res", "cam-res",
            "filter", "mode", "effect", "distance", "range", "max_distance", "max-distance",
            "label", "title", "color", "border", "outline", "radius", "shadow",
            "run", "function", "close", "keep", "stay", "key", "hotkey",
            "hidden", "disabled", "inactive", "tooltip", "hover",
            "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch",
            "on_hover", "on-hover", "hover_run", "hover-run"
    );

    private static final Set<String> STYLE_FONT_OPTS = Set.of(
            "design", "style", "nanovg", "vanilla", "font",
            "align", "h_align", "h-align", "valign", "v_align", "v-align",
            "wrap", "wrap_width", "wrap-width",
            "font_size", "font-size",
            "hover_anim", "hover-anim", "hanim",
            "enter_anim", "enter-anim", "open_anim", "open-anim",
            "exit_anim", "exit-anim", "close_anim", "close-anim", "out_anim", "out-anim",
            "idle_anim", "idle-anim", "loop_anim", "loop-anim",
            "in_ms", "enter_ms", "enter-ms", "anim_in", "anim-in",
            "out_ms", "exit_ms", "exit-ms", "anim_out", "anim-out",
            "hover_ms", "hover-ms", "anim_hover", "anim-hover",
            "anim_delay", "anim-delay", "delay_ms", "delay-ms",
            "anim_after", "anim-after", "after_anim", "after-anim", "after",
            "stay", "anim_stay", "anim-stay", "auto_hide", "auto-hide",
            "stagger", "group_stagger", "group-stagger", "anim_stagger", "anim-stagger",
            "anim_amp", "anim-amp", "anim_power", "amp",
            "hover_amp", "hover-amp", "hamp",
            "enter_amp", "enter-amp", "enamp",
            "exit_amp", "exit-amp", "examp",
            "idle_amp", "idle-amp", "iamp",
            "text_amp", "text-amp", "tamp",
            "list_amp", "list-amp", "lamp",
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
            "text_anim", "text-anim", "tanim",
            "text_speed", "text-speed", "tspeed",
            "text_loop", "text-loop", "tloop",
            "fullscreen", "fill_screen", "fill-screen",
            "clickable", "interactive", "no_click", "no-click", "non_clickable", "non-clickable", "unclickable",
            "click_sound", "click-sound", "csound",
            "group", "grp", "draggable", "drag", "drag_handle", "drag-handle", "handle"
    );

    private static final Map<String, Set<String>> ELEMENT_OPTIONS = Map.ofEntries(
            Map.entry("text", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "anchor", "color", "shadow", "marquee", "scroll_speed", "scroll-speed", "layer", "id", "run", "function", "close", "keep", "stay", "key", "hotkey", "hidden", "disabled", "inactive", "tooltip", "hover",
                    "scale", "rotate", "rotation", "hscale", "hover_scale", "hover-scale", "follow", "hover_circle", "hover-circle", "hover_color", "hover-color",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("button", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "anchor", "color", "bg", "background", "gradient", "grad", "horizontal", "vertical", "border", "outline", "border_width", "border-width", "radius", "round", "shadow", "blur", "run", "function", "close", "keep", "stay", "key", "hotkey", "hidden", "disabled", "inactive", "layer", "id", "tooltip", "hover", "hover_color", "hover-color",
                    "button_style", "button-style", "shape",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("image", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "texture", "anchor", "color", "layer", "id", "run", "function", "close", "keep", "stay", "key", "hotkey", "hidden", "disabled", "inactive", "tooltip", "hover",
                    "fullscreen", "fill_screen", "fill-screen",
                    "scale", "rotate", "rotation", "hscale", "hover_scale", "hover-scale", "frames", "fps", "follow", "hover_circle", "hover-circle", "hover_color", "hover-color",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("box", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "anchor", "color", "gradient", "to", "horizontal", "vertical", "border", "outline", "border_width", "border-width",
                    "radius", "shadow", "blur", "fullscreen", "fill_screen", "fill-screen", "scale", "rotate", "rotation", "hscale", "hover_scale", "hover-scale", "follow", "hover_circle", "hover-circle", "hover_color", "hover-color",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run",
                    "layer", "id", "run", "function", "close", "keep", "stay", "key", "hotkey", "hidden", "disabled", "inactive", "tooltip", "hover"))),
            Map.entry("slot", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "anchor", "color", "bg", "background", "gradient", "grad", "border", "outline", "border_width", "border-width", "radius", "round", "shadow", "no", "layer", "id", "run", "function", "close", "keep", "stay", "key", "hotkey", "hidden", "disabled", "inactive", "tooltip", "hover",
                    "follow", "hover_circle", "hover-circle", "hover_color", "hover-color",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("bar", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "texture", "anchor", "color", "color2", "gradient", "grad", "layer", "id", "value", "max", "direction",
                    "bar_style", "bar-style", "shape", "radial", "ring", "arc", "gauge", "pill", "segmented", "chevron", "skew", "framed",
                    "segments", "thickness", "border", "outline", "border_width", "border-width", "radius", "round",
                    "smooth", "trail", "damage_trail", "damage-trail", "trail_color", "trail-color",
                    "shimmer", "stripes", "pulse_low", "pulse-low", "glow", "bar_anim", "bar-anim",
                    "background", "bg", "fill", "text", "label", "shadow", "hidden", "tooltip", "hover",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("hotbar", Set.of("at", "size", "anchor", "color", "no", "layer", "id", "spacing")),
            Map.entry("input", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "anchor", "color", "bg", "background", "gradient", "grad", "horizontal", "vertical", "border", "outline", "border_width", "border-width", "radius", "round", "shadow", "blur", "layer", "id", "value", "placeholder", "hint", "max", "length", "run", "function", "hidden", "disabled", "inactive", "tooltip", "hover",
                    "input_style", "input-style", "shape", "focus_color", "focus-color", "autofocus", "auto_focus", "auto-focus", "focus",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("slider", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "anchor", "color", "bg", "background", "gradient", "grad", "horizontal", "vertical", "border", "outline", "border_width", "border-width", "radius", "round", "shadow", "blur", "layer", "id", "from", "to", "min", "max", "value", "step", "run", "function", "hidden", "disabled", "inactive", "tooltip", "hover",
                    "slider_style", "slider-style", "shape", "knob_color", "knob-color", "track_color", "track-color", "no_value", "no-value", "show_value", "show-value",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("toggle", unionOpts(STYLE_FONT_OPTS, Set.of("at", "size", "anchor", "color", "bg", "background", "gradient", "grad", "horizontal", "vertical", "border", "outline", "border_width", "border-width", "radius", "round", "shadow", "blur", "layer", "id", "value", "checked", "run", "function", "hidden", "disabled", "inactive", "tooltip", "hover",
                    "toggle_style", "toggle-style", "shape", "knob_color", "knob-color", "off_color", "off-color", "track_color", "track-color",
                    "hover_sound", "hover-sound", "hsound", "hover_volume", "hover-volume", "hvol", "hover_pitch", "hover-pitch", "hpitch", "on_hover", "on-hover", "hover_run", "hover-run"))),
            Map.entry("entity", unionOpts(STYLE_FONT_OPTS, ENTITY_OPT_SET)),
            Map.entry("camera", unionOpts(STYLE_FONT_OPTS, CAMERA_OPT_SET)));

    private static Set<String> unionOpts(Set<String> a, Set<String> b) {
        java.util.HashSet<String> s = new java.util.HashSet<>(a);
        s.addAll(b);
        return Set.copyOf(s);
    }

    /**
     * Элемент экрана или HUD (одна строка; "hotbar" раскладывается в 9 слотов):
     * text "Текст" [at X Y] [anchor A] [color #RRGGBB] [shadow]
     * button "Надпись" [at X Y] [size WxH] [anchor A] (run "/команда" | close)
     * slot <предмет> [количество] | slot hotbar N | slot image "картинка" | slot text "Текст"  [at X Y] [size WxH] [no frame]
     * image "ns:textures/....png" [at X Y] [size WxH] [texture WxH] [anchor A] [color #RRGGBB]
     * bar ["имя"] [value V] [max V] [direction D] [size WxH] [color #заполнение] [background #цвет|"картинка"|none]
     *     [fill "картинка"] [texture WxH] [text "надпись"] [shadow]
     * hotbar [at X Y] [anchor A] [size WxH] [spacing N] [color #выделение] [no frame]
     * У всех: [layer N] — слой (больше = выше), [id имя] — имя в HUD.
     */
    private List<ParsedElement> parseElements(Line line) throws ParseException {
        List<Token> t = Tokenizer.tokenize(line.text());
        String kind = word(t, 0);
        int idx;
        String main = "";
        String id = "";
        int count = 1;
        SlotElement.Content slotContent = SlotElement.Content.ITEM;
        boolean entPlayerMode = false;
        switch (kind) {
            case "text", "button", "image" -> {
                main = quoted(t, 1);
                idx = 2;
                if (kind.equals("text") && t.size() > 2 && t.get(2).quoted()) {
                    id = EffectPatterns.hudName(main);
                    main = t.get(2).value();
                    idx = 3;
                }
            }
            case "entity", "player", "skin" -> {
                entPlayerMode = !kind.equals("entity");
                kind = "entity";
                idx = 1;
                if (t.size() > 1) {
                    Token first = t.get(1);
                    if (first.quoted() || !ENTITY_OPT_SET.contains(first.value().toLowerCase(Locale.ROOT))) {
                        main = first.value();
                        idx = 2;
                    }
                }
                if (!entPlayerMode && ("player".equalsIgnoreCase(main) || "minecraft:player".equalsIgnoreCase(main) || "self".equalsIgnoreCase(main))) {
                    entPlayerMode = true;
                }
            }
            case "box", "rect" -> {
                kind = "box";
                idx = 1;
            }
            case "slot" -> {
                String what = word(t, 1);
                idx = 2;
                if (what.equals("hotbar") && t.size() > 2 && !t.get(2).quoted() && t.get(2).value().matches("\\d+")) {
                    // slot hotbar 3 — настоящий предмет из 3-го слота хотбара игрока
                    slotContent = SlotElement.Content.HOTBAR;
                    count = parseInt(t.get(2).value());
                    if (count < 1 || count > 9) {
                        throw new ParseException("номер слота хотбара — от 1 до 9");
                    }
                    idx = 3;
                } else if ((what.equals("image") || what.equals("text")) && t.size() > 2 && t.get(2).quoted()) {
                    slotContent = what.equals("image") ? SlotElement.Content.IMAGE : SlotElement.Content.TEXT;
                    main = t.get(2).value();
                    idx = 3;
                } else {
                    main = what;
                    if (main.isEmpty()) {
                        throw new ParseException("не указан предмет слота");
                    }
                    if (t.size() > 2 && !t.get(2).quoted() && t.get(2).value().matches("\\d+")) {
                        count = parseInt(t.get(2).value());
                        idx = 3;
                    }
                }
            }
            case "bar", "progress" -> {
                kind = "bar";
                idx = 1;
                if (t.size() > 1 && t.get(1).quoted()) {
                    id = EffectPatterns.hudName(t.get(1).value());
                    idx = 2;
                }
            }
            case "hotbar" -> idx = 1;
            case "input" -> {
                idx = 1;
                if (t.size() > 1 && t.get(1).quoted()) {
                    id = EffectPatterns.hudName(t.get(1).value());
                    idx = 2;
                }
            }
            case "slider" -> {
                idx = 1;
                if (t.size() > 1 && t.get(1).quoted()) {
                    main = t.get(1).value();
                    idx = 2;
                }
            }
            case "toggle", "checkbox" -> {
                kind = "toggle";
                idx = 1;
                if (t.size() > 1 && t.get(1).quoted()) {
                    main = t.get(1).value();
                    idx = 2;
                }
            }
            case "camera", "cam", "monitor", "cctv", "mirror", "perspective", "persp" -> {
                boolean isMirrorKind = kind.equals("mirror");
                kind = "camera";
                main = isMirrorKind ? "mirror" : "camera";
                idx = 1;
                if (t.size() > 1 && t.get(1).quoted()) {
                    id = EffectPatterns.hudName(t.get(1).value());
                    idx = 2;
                }
            }
            default -> {
                String elHint = suggestClosest(kind, ELEMENT_OPTIONS.keySet());
                throw new ParseException(
                        "unknown UI element '" + kind + "'" + (elHint != null ? " — did you mean '" + elHint + "'?" : "")
                                + " (valid: text, button, image, box, slot, bar, hotbar, list, entity, player, skin, input, slider, toggle, camera, mirror)",
                        "неизвестный элемент интерфейса '" + kind + "'" + (elHint != null ? " — возможно, вы имели в виду '" + elHint + "'?" : "")
                                + " (доступные: text, button, image, box, slot, bar, hotbar, list, entity, player, skin, input, slider, toggle, camera, mirror)");
            }
        }

        int x = 0, y = 0, w = 0, h = 0, texW = 0, texH = 0, layer = 0, spacing = -1;
        int color = 0xFFFFFFFF;
        boolean colorSet = false, atSet = false, anchorSet = false;
        String listDesign = "";
        String listFont = "";
        byte listVAlign = com.scriptcraft.screen.ScreenMeta.VALIGN_AUTO;
        int listWrap = 0;
        int listFontSize = 0;
        String listAnim = "";
        String listEnterAnim = "";
        String listIdleAnim = "";
        Anchor anchor = Anchor.CENTER;
        boolean shadow = false, frame = true, keepOpen = false, hidden = false, disabled = false;
        Boolean elClickable = null;
        String elClickSound = "";
        String elGroup = "";
        boolean elDraggable = false;
        boolean elDragHandle = false;
        String hotkey = "";
        String tooltip = "";
        // У кнопки клик без run всё равно закрывает экран. У текста, картинки и слота клика нет, пока не написать run или close.
        String action = kind.equals("button") ? "close" : "";
        // Полоса и контролы
        String value = kind.equals("input") ? "" : "0", max = null, fillTexture = "", backgroundTexture = "", barText = "";
        String placeholder = "";
        int inputMaxLen = 64;
        double sliderMin = 0.0, sliderMax = 100.0, sliderStep = 1.0;
        boolean toggleVal = false;
        BarDirection direction = BarDirection.LEFT_TO_RIGHT;
        int backgroundColor = 0x80000000;

        Set<String> allowed = ELEMENT_OPTIONS.get(kind);
        int boxGrad = 0;
        int boxBorder = 0;
        int boxBorderW = 1;
        int boxRadius = 0;
        boolean boxHoriz = false;
        boolean boxBlur = false;
        boolean elFullscreen = false;
        int styleBg = 0;
        boolean styleChanged = false;
        boolean barSmooth = false;
        boolean barTrail = false;
        String barStyle = "";
        int barSegments = 10;
        int barThickness = 0;
        int barColor2 = 0;
        int barBorder = 0;
        int barBorderW = 1;
        int barRadius = -1;
        int barTrailColor = 0;
        boolean barShimmer = false;
        boolean barStripes = false;
        boolean barPulseLow = false;
        boolean barGlow = false;
        String widgetStyle = "";
        int knobColor = 0;
        int trackColor = 0;
        int focusColor = 0;
        boolean inputAutofocus = false;
        boolean sliderShowValue = true;
        int marqueeSpeed = 0;
        double elScale = kind.equals("entity") ? 0.0 : 1.0;
        double elHoverScale = 1.0;
        double elRotation = 0.0;
        int spriteFrames = 1;
        int spriteFps = 8;
        boolean followCursor = false;
        int hoverCircle = 0;
        int hoverCircleColor = 0x38BDF8;
        String elHoverSound = "";
        float elHoverVol = 0.45f;
        float elHoverPitch = 1.0f;
        String elHoverAct = "";
        String elDesign = "";
        String elFont = "";
        byte elHAlign = com.scriptcraft.screen.ScreenMeta.ALIGN_AUTO;
        byte elVAlign = com.scriptcraft.screen.ScreenMeta.VALIGN_AUTO;
        int elWrap = 0;
        int elFontSize = 0;
        String elHoverAnim = "";
        String elEnterAnim = "";
        String elExitAnim = "";
        String elIdleAnim = "";
        String elTextAnim = "";
        float elTextSpeed = 1.0f;
        boolean elTextLoop = false;
        int elInMs = 320;
        int elOutMs = 260;
        int elHoverMs = 130;
        int elDelayMs = 0;
        String elAnimAfter = "";
        int elAnimStayMs = 0;
        int elAnimStaggerMs = 0;
        int elHoverDelayMs = -1, elExitDelayMs = -1, elIdleDelayMs = -1, elTextDelayMs = -1, elListDelayMs = -1;
        float elAmp = 1.0f;
        float elHoverAmp = 0f, elEnterAmp = 0f, elExitAmp = 0f, elIdleAmp = 0f, elTextAmp = 0f, elListAmp = 0f;
        float elAnimSpeed = 1.0f, elHoverSpeed = 0f, elIdleSpeed = 0f, elListSpeed = 0f;
        int elAnimColor = 0;
        String elEase = "";

        // Параметры 3D-рендера сущности / игрока / скина
        String entSkin = "";
        com.scriptcraft.screen.EntityElement.ModelStyle entModelStyle = com.scriptcraft.screen.EntityElement.ModelStyle.AUTO;
        boolean entOverlay = true;
        Boolean entSkinTranslucent = null;
        String entSkinGlow = "";
        String entSkinCape = "";
        String entSkinLayers = "";
        int entSkinFps = 0;
        float entPitch = 0f, entRoll = 0f, entSpinSpeed = 0f;
        com.scriptcraft.screen.EntityElement.LookMode entLookMode = com.scriptcraft.screen.EntityElement.LookMode.NONE;
        int entLookX = 0, entLookY = 0;
        boolean entClip = false, entBaby = false, entSneaking = false, entWalk = false, entNametag = false;
        String entNbt = "";
        String entAnim = "";
        Map<String, String> entEquip = new LinkedHashMap<>();

        // Параметры живой камеры / зеркала (Render-to-Texture PiP)
        boolean camMirrorMode = kind.equals("camera") && "mirror".equals(main);
        String camSource = "";
        double camX = 0, camY = 64, camZ = 0;
        boolean camHasAngles = false;
        boolean camHasLook = false;
        double camLookX = 0, camLookY = 0, camLookZ = 0;
        String camLookTarget = "";
        float camFov = com.scriptcraft.screen.CameraElement.DEFAULT_FOV;
        int camFps = com.scriptcraft.screen.CameraElement.DEFAULT_FPS;
        int camResW = com.scriptcraft.screen.CameraElement.DEFAULT_RES_W;
        int camResH = com.scriptcraft.screen.CameraElement.DEFAULT_RES_H;
        String camFilter = "";
        float camMaxDist = com.scriptcraft.screen.CameraElement.DEFAULT_MAX_DIST;
        String camLabel = "";

        while (idx < t.size()) {
            String opt = word(t, idx);
            if (allowed == null || !allowed.contains(opt)) {
                if (opt.isEmpty()) {
                    throw new ParseException(
                            "unexpected quoted text \"" + shortSnippet(t.get(idx).value()) + "\" in '" + kind + "' (forgot a keyword like text, tooltip, id or font before quotes?)",
                            "лишний текст в кавычках \"" + shortSnippet(t.get(idx).value()) + "\" у элемента '" + kind + "' (возможно, пропущено ключевое слово вроде text, tooltip, id или font перед кавычками)");
                }
                String optHint = allowed != null ? suggestClosest(opt, allowed) : null;
                throw new ParseException(
                        "element '" + kind + "' has no option '" + opt + "'"
                                + (optHint != null ? " — did you mean '" + optHint + "'?" : "")
                                + " (line: '" + shortSnippet(line.text()) + "')",
                        "у элемента '" + kind + "' нет параметра '" + opt + "'"
                                + (optHint != null ? " — возможно, вы имели в виду '" + optHint + "'?" : "")
                                + " (строка: '" + shortSnippet(line.text()) + "')");
            }
            switch (opt) {
                case "at" -> {
                    if (kind.equals("camera")) {
                        // Различаем: at X Y Z / at npc "..." / at {loc} (мировая точка камеры) vs at [anchor] X Y (позиция в UI)!
                        Anchor inlineAnchor = idx + 1 < t.size() && !t.get(idx + 1).quoted() ? Anchor.byName(t.get(idx + 1).value()) : null;
                        if (inlineAnchor != null) {
                            if (idx + 3 >= t.size()) throw new ParseException("нужно: at <anchor> X Y");
                            anchor = inlineAnchor;
                            anchorSet = true;
                            x = parseInt(t.get(idx + 2).value());
                            y = parseInt(t.get(idx + 3).value());
                            atSet = true;
                            idx += 4;
                            break;
                        }
                        String w1c = word(t, idx + 1);
                        if (w1c.equals("npc") || w1c.equals("player") || w1c.equals("entity")) {
                            if (idx + 2 >= t.size()) throw new ParseException("нужно: at " + w1c + " \"<имя>\"");
                            camSource = w1c + ":" + t.get(idx + 2).value();
                            idx += 3;
                            break;
                        }
                        if (w1c.equals("self")) {
                            camSource = "self";
                            idx += 2;
                            break;
                        }
                        if (idx + 1 < t.size() && (t.get(idx + 1).value().contains("{") || t.get(idx + 1).value().contains("%") || t.get(idx + 1).quoted())) {
                            camSource = t.get(idx + 1).value();
                            idx += 2;
                            break;
                        }
                        // 3 числа подряд -> мировая координата X Y Z камеры!
                        if (idx + 3 < t.size()
                                && !t.get(idx + 1).quoted() && NUMBER.matcher(t.get(idx + 1).value()).matches()
                                && !t.get(idx + 2).quoted() && NUMBER.matcher(t.get(idx + 2).value()).matches()
                                && !t.get(idx + 3).quoted() && NUMBER.matcher(t.get(idx + 3).value()).matches()) {
                            camX = parseDouble(t.get(idx + 1).value());
                            camY = parseDouble(t.get(idx + 2).value());
                            camZ = parseDouble(t.get(idx + 3).value());
                            camSource = "";
                            idx += 4;
                            break;
                        }
                    }
                    if (idx + 2 >= t.size()) throw new ParseException("нужно: at X Y");
                    Anchor inlineAnchor = !t.get(idx + 1).quoted() ? Anchor.byName(t.get(idx + 1).value()) : null;
                    if (inlineAnchor != null) {
                        if (idx + 3 >= t.size()) throw new ParseException("нужно: at <anchor> X Y");
                        anchor = inlineAnchor;
                        anchorSet = true;
                        x = parseInt(t.get(idx + 2).value());
                        y = parseInt(t.get(idx + 3).value());
                        atSet = true;
                        idx += 4;
                    } else {
                        x = parseInt(t.get(idx + 1).value());
                        y = parseInt(t.get(idx + 2).value());
                        atSet = true;
                        idx += 3;
                    }
                }
                case "pos" -> {
                    if (idx + 2 >= t.size()) throw new ParseException("нужно: pos X Y");
                    Anchor inlineAnchor = !t.get(idx + 1).quoted() ? Anchor.byName(t.get(idx + 1).value()) : null;
                    if (inlineAnchor != null) {
                        if (idx + 3 >= t.size()) throw new ParseException("нужно: pos <anchor> X Y");
                        anchor = inlineAnchor;
                        anchorSet = true;
                        x = parseInt(t.get(idx + 2).value());
                        y = parseInt(t.get(idx + 3).value());
                        atSet = true;
                        idx += 4;
                    } else {
                        x = parseInt(t.get(idx + 1).value());
                        y = parseInt(t.get(idx + 2).value());
                        atSet = true;
                        idx += 3;
                    }
                }
                case "size", "texture" -> {
                    Matcher m = SIZE.matcher(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (!m.matches()) throw new ParseException("нужно: " + opt + " ШИРИНАxВЫСОТА, например 100x20");
                    if (opt.equals("size")) {
                        w = Integer.parseInt(m.group(1));
                        h = Integer.parseInt(m.group(2));
                    } else {
                        texW = Integer.parseInt(m.group(1));
                        texH = Integer.parseInt(m.group(2));
                    }
                    idx += 2;
                }
                case "anchor" -> {
                    String rawAnc = idx + 1 < t.size() ? t.get(idx + 1).value() : "";
                    Anchor a = Anchor.byName(rawAnc);
                    if (a == null) {
                        String ancHint = suggestClosest(rawAnc.toLowerCase(Locale.ROOT), ANCHOR_NAMES);
                        throw new ParseException(
                                "unknown anchor '" + rawAnc + "'" + (ancHint != null ? " — did you mean '" + ancHint + "'?" : "")
                                        + " (valid: top_left, top, top_right, left, center, right, bottom_left, bottom, bottom_right)",
                                "неизвестный anchor '" + rawAnc + "'" + (ancHint != null ? " — возможно, вы имели в виду '" + ancHint + "'?" : "")
                                        + " (доступные: top_left, top, top_right, left, center, right, bottom_left, bottom, bottom_right)");
                    }
                    anchor = a;
                    anchorSet = true;
                    idx += 2;
                }
                case "color" -> {
                    color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    colorSet = true;
                    idx += 2;
                }
                case "shadow" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        shadow = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        shadow = true;
                        idx++;
                    }
                }
                case "run", "function" -> {
                    ParsedScreenRun parsedRun = parseScreenRun(line, t, idx, opt.equals("function"));
                    action = parsedRun.action();
                    idx = parsedRun.nextIdx();
                }
                case "close" -> {
                    if (action.isEmpty()) {
                        action = "close";
                    }
                    keepOpen = false;
                    idx++;
                }
                case "keep" -> {
                    expectWord(t, idx + 1, "open");
                    keepOpen = true;
                    idx += 2;
                }
                case "key", "hotkey" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: key <клавиша>");
                    String k = t.get(idx + 1).value().strip().toLowerCase(Locale.ROOT);
                    if (!KeyNames.known(k) || "any".equals(k)) {
                        throw new ParseException("неизвестная клавиша '" + k + "' (" + KeyNames.names() + ")");
                    }
                    hotkey = k;
                    idx += 2;
                }
                case "hidden" -> {
                    hidden = true;
                    idx++;
                }
                case "disabled", "inactive" -> {
                    disabled = true;
                    idx++;
                }
                case "clickable", "interactive" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false")
                            || word(t, idx + 1).equals("yes") || word(t, idx + 1).equals("no"))) {
                        String v = word(t, idx + 1);
                        elClickable = v.equals("true") || v.equals("yes");
                        idx += 2;
                    } else {
                        elClickable = true;
                        idx++;
                    }
                }
                case "no_click", "no-click", "non_clickable", "non-clickable", "unclickable" -> {
                    elClickable = false;
                    idx++;
                }
                case "click_sound", "click-sound", "csound" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: click_sound \"<звук>|none\"");
                    elClickSound = t.get(idx + 1).value().strip();
                    idx += 2;
                }
                case "group", "grp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: group \"<имя>\"");
                    elGroup = t.get(idx + 1).value().strip();
                    idx += 2;
                }
                case "draggable", "drag" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false")
                            || word(t, idx + 1).equals("yes") || word(t, idx + 1).equals("no"))) {
                        String v = word(t, idx + 1);
                        elDraggable = v.equals("true") || v.equals("yes");
                        idx += 2;
                    } else {
                        elDraggable = true;
                        idx++;
                    }
                }
                case "drag_handle", "drag-handle", "handle" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        elDragHandle = word(t, idx + 1).equals("true");
                        if (elDragHandle) elDraggable = true;
                        idx += 2;
                    } else {
                        elDragHandle = true;
                        elDraggable = true;
                        idx++;
                    }
                }
                case "tooltip", "hover" -> {
                    tooltip = quoted(t, idx + 1);
                    idx += 2;
                }
                case "placeholder", "hint" -> {
                    placeholder = quoted(t, idx + 1);
                    idx += 2;
                }
                case "length" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: length N");
                    inputMaxLen = Math.max(1, Math.min(1024, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "from", "min" -> {
                    if (kind.equals("camera") && opt.equals("from")) {
                        String w1c = word(t, idx + 1);
                        if (w1c.equals("npc") || w1c.equals("player") || w1c.equals("entity")) {
                            if (idx + 2 >= t.size()) throw new ParseException("нужно: from " + w1c + " \"<имя>\"");
                            String specVal = w1c + ":" + t.get(idx + 2).value();
                            camSource = camMirrorMode ? (com.scriptcraft.screen.CameraElement.MIRROR_ENT_PREFIX + specVal) : specVal;
                            idx += 3;
                        } else if (w1c.equals("self")) {
                            camSource = camMirrorMode ? (com.scriptcraft.screen.CameraElement.MIRROR_ENT_PREFIX + "self") : "self";
                            idx += 2;
                        } else if (idx + 3 < t.size()
                                && !t.get(idx + 1).quoted() && NUMBER.matcher(t.get(idx + 1).value()).matches()
                                && !t.get(idx + 2).quoted() && NUMBER.matcher(t.get(idx + 2).value()).matches()
                                && !t.get(idx + 3).quoted() && NUMBER.matcher(t.get(idx + 3).value()).matches()) {
                            camX = parseDouble(t.get(idx + 1).value());
                            camY = parseDouble(t.get(idx + 2).value());
                            camZ = parseDouble(t.get(idx + 3).value());
                            camSource = camMirrorMode ? com.scriptcraft.screen.CameraElement.MIRROR_POS_SRC : "";
                            idx += 4;
                        } else if (idx + 1 < t.size()) {
                            camSource = t.get(idx + 1).value();
                            idx += 2;
                        } else {
                            throw new ParseException("нужно: from X Y Z | {локация} | npc \"<имя>\" | player \"<ник>\"");
                        }
                        break;
                    }
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: from <число>");
                    sliderMin = parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "offset", "cam_offset", "cam-offset", "mirror_offset", "mirror-offset" -> {
                    if (idx + 3 >= t.size()
                            || !NUMBER.matcher(t.get(idx + 1).value()).matches()
                            || !NUMBER.matcher(t.get(idx + 2).value()).matches()
                            || !NUMBER.matcher(t.get(idx + 3).value()).matches()) {
                        throw new ParseException("нужно: offset <dx> <dy> <dz> (смещение камеры от зеркала: вправо вверх вперёд)");
                    }
                    camX = parseDouble(t.get(idx + 1).value());
                    camY = parseDouble(t.get(idx + 2).value());
                    camZ = parseDouble(t.get(idx + 3).value());
                    camSource = com.scriptcraft.screen.CameraElement.MIRROR_OFFSET_SRC;
                    idx += 4;
                }
                case "cam", "cam_pos", "cam-pos", "camera" -> {
                    int posIdx = idx + 1;
                    if (posIdx < t.size() && (word(t, posIdx).equals("at") || word(t, posIdx).equals("from"))) {
                        posIdx++;
                    }
                    String w1c = word(t, posIdx);
                    if (w1c.equals("npc") || w1c.equals("player") || w1c.equals("entity")) {
                        if (posIdx + 1 >= t.size()) throw new ParseException("нужно: cam " + w1c + " \"<имя>\"");
                        String specVal = w1c + ":" + t.get(posIdx + 1).value();
                        camSource = camMirrorMode ? (com.scriptcraft.screen.CameraElement.MIRROR_ENT_PREFIX + specVal) : specVal;
                        idx = posIdx + 2;
                    } else if (w1c.equals("self")) {
                        camSource = camMirrorMode ? (com.scriptcraft.screen.CameraElement.MIRROR_ENT_PREFIX + "self") : "self";
                        idx = posIdx + 1;
                    } else if (posIdx + 2 < t.size()
                            && !t.get(posIdx).quoted() && NUMBER.matcher(t.get(posIdx).value()).matches()
                            && !t.get(posIdx + 1).quoted() && NUMBER.matcher(t.get(posIdx + 1).value()).matches()
                            && !t.get(posIdx + 2).quoted() && NUMBER.matcher(t.get(posIdx + 2).value()).matches()) {
                        camX = parseDouble(t.get(posIdx).value());
                        camY = parseDouble(t.get(posIdx + 1).value());
                        camZ = parseDouble(t.get(posIdx + 2).value());
                        camSource = camMirrorMode ? com.scriptcraft.screen.CameraElement.MIRROR_POS_SRC : "";
                        idx = posIdx + 3;
                    } else if (posIdx < t.size()) {
                        camSource = t.get(posIdx).value();
                        idx = posIdx + 1;
                    } else {
                        throw new ParseException("нужно: cam X Y Z | {локация} | npc \"<имя>\"");
                    }
                }
                case "fov" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: fov <25..130>");
                    camFov = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "res", "resolution", "cam_res", "cam-res" -> {
                    Matcher m = SIZE.matcher(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (!m.matches()) throw new ParseException("нужно: res ШИРИНАxВЫСОТА, например res 512x512");
                    camResW = Math.max(64, Math.min(1024, Integer.parseInt(m.group(1))));
                    camResH = Math.max(64, Math.min(1024, Integer.parseInt(m.group(2))));
                    idx += 2;
                }
                case "filter", "mode", "effect" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: filter crt|nightvision|thermal|gray|none");
                    String fv = t.get(idx + 1).value().strip();
                    if (fv.equalsIgnoreCase("mirror")) {
                        camMirrorMode = true;
                    } else {
                        camFilter = com.scriptcraft.screen.CameraElement.normalizeFilter(fv);
                    }
                    idx += 2;
                }
                case "distance", "range", "max_distance", "max-distance" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: distance <блоки>");
                    camMaxDist = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "title" -> {
                    camLabel = quoted(t, idx + 1);
                    idx += 2;
                }
                case "looking" -> {
                    int cur = idx + 1;
                    if (cur < t.size() && word(t, cur).equals("at")) cur++;
                    String lw = word(t, cur);
                    if (lw.equals("npc") || lw.equals("player") || lw.equals("entity")) {
                        if (cur + 1 >= t.size()) throw new ParseException("нужно: looking at " + lw + " \"<имя>\"");
                        camLookTarget = lw + ":" + t.get(cur + 1).value();
                        idx = cur + 2;
                    } else if (lw.equals("self")) {
                        camLookTarget = "self";
                        idx = cur + 1;
                    } else if (cur + 2 < t.size()
                            && !t.get(cur).quoted() && NUMBER.matcher(t.get(cur).value()).matches()
                            && !t.get(cur + 1).quoted() && NUMBER.matcher(t.get(cur + 1).value()).matches()
                            && !t.get(cur + 2).quoted() && NUMBER.matcher(t.get(cur + 2).value()).matches()) {
                        camLookX = parseDouble(t.get(cur).value());
                        camLookY = parseDouble(t.get(cur + 1).value());
                        camLookZ = parseDouble(t.get(cur + 2).value());
                        camHasLook = true;
                        camLookTarget = "";
                        idx = cur + 3;
                    } else if (cur < t.size()) {
                        camLookTarget = t.get(cur).value();
                        idx = cur + 1;
                    } else {
                        throw new ParseException("нужно: looking at X Y Z | npc \"<имя>\" | player \"<ник>\" | {локация}");
                    }
                }
                case "to" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: to <значение>");
                    if (kind.equals("box")) {
                        boxGrad = parseColor(t.get(idx + 1).value());
                    } else {
                        sliderMax = parseDouble(t.get(idx + 1).value());
                    }
                    idx += 2;
                }
                case "step" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: step <число>");
                    sliderStep = Math.max(0.0, parseDouble(t.get(idx + 1).value()));
                    idx += 2;
                }
                case "checked" -> {
                    if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        toggleVal = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        toggleVal = true;
                        idx++;
                    }
                }
                case "layer" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: layer N (целое число, больше = выше)");
                    layer = parseInt(t.get(idx + 1).value());
                    idx += 2;
                }
                case "id" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: id имя");
                    id = EffectPatterns.hudName(t.get(idx + 1).value());
                    idx += 2;
                }
                case "no", "without" -> {
                    String nw = word(t, idx + 1);
                    if (nw.equals("frame") && !kind.equals("entity")) {
                        frame = false;
                        idx += 2;
                    } else if (nw.equals("overlay") && kind.equals("entity")) {
                        entOverlay = false;
                        idx += 2;
                    } else if (nw.equals("translucent") && kind.equals("entity")) {
                        entSkinTranslucent = false;
                        idx += 2;
                    } else {
                        throw new ParseException(kind.equals("entity") ? "ожидается 'no overlay'" : "ожидается 'no frame'");
                    }
                }
                case "spacing" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: spacing N");
                    spacing = parseInt(t.get(idx + 1).value());
                    idx += 2;
                }
                case "value", "max" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: " + opt + " <значение>");
                    if (kind.equals("input")) {
                        if (opt.equals("value")) {
                            value = t.get(idx + 1).value();
                        } else {
                            inputMaxLen = Math.max(1, Math.min(1024, parseInt(t.get(idx + 1).value())));
                        }
                    } else if (kind.equals("slider")) {
                        if (opt.equals("value")) {
                            value = t.get(idx + 1).value();
                        } else {
                            sliderMax = parseDouble(t.get(idx + 1).value());
                        }
                    } else if (kind.equals("toggle")) {
                        toggleVal = "true".equalsIgnoreCase(t.get(idx + 1).value()) || "on".equalsIgnoreCase(t.get(idx + 1).value()) || "1".equals(t.get(idx + 1).value());
                    } else {
                        BarValue parsed = BarValue.read(t, idx + 1, allowed);
                        String v = barValueExpr(parsed, t.subList(idx + 1, parsed.end()));
                        idx = parsed.end();
                        if (opt.equals("value")) value = v;
                        else max = v;
                        continue;
                    }
                    idx += 2;
                }
                case "direction" -> {
                    BarDirection d = BarDirection.byName(word(t, idx + 1));
                    if (d == null) {
                        throw new ParseException("направление: left_to_right, right_to_left, bottom_to_top, top_to_bottom, radial, ring");
                    }
                    direction = d;
                    idx += 2;
                }
                case "background", "bg" -> {
                    // background #80000000 | background "ns:textures/gui/bar_bg.png" | background none
                    if (idx + 1 < t.size() && t.get(idx + 1).quoted()) {
                        backgroundTexture = t.get(idx + 1).value();
                    } else if (word(t, idx + 1).equals("none")) {
                        backgroundColor = 0;
                        backgroundTexture = "";
                        styleBg = kind.equals("box") || kind.equals("bar") ? 0 : 0x00000001;
                        styleChanged = true;
                    } else {
                        int c = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                        backgroundColor = c;
                        styleBg = (!kind.equals("box") && !kind.equals("bar") && (c >>> 24) == 0) ? 0x00000001 : c;
                        styleChanged = true;
                    }
                    idx += 2;
                }
                case "fill" -> {
                    // fill "ns:textures/gui/bar_fill.png" | fill #RRGGBB (то же, что color)
                    if (idx + 1 < t.size() && t.get(idx + 1).quoted()) {
                        fillTexture = t.get(idx + 1).value();
                    } else {
                        color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                        colorSet = true;
                    }
                    idx += 2;
                }
                case "text", "label" -> {
                    if (kind.equals("camera")) {
                        camLabel = quoted(t, idx + 1);
                    } else {
                        barText = quoted(t, idx + 1);
                    }
                    idx += 2;
                }
                case "color2", "gradient", "grad" -> {
                    int parsedCol = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (kind.equals("bar")) {
                        barColor2 = parsedCol;
                    } else {
                        boxGrad = parsedCol;
                        styleChanged = true;
                    }
                    idx += 2;
                }
                case "horizontal" -> {
                    boxHoriz = true;
                    styleChanged = true;
                    idx++;
                }
                case "vertical" -> {
                    boxHoriz = false;
                    idx++;
                }
                case "border", "outline" -> {
                    if (kind.equals("bar")) {
                        barBorder = word(t, idx + 1).equals("none") ? 0 : parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    } else {
                        if (word(t, idx + 1).equals("none")) {
                            boxBorder = kind.equals("box") ? 0 : 0x00000001;
                        } else {
                            int parsed = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                            boxBorder = (!kind.equals("box") && (parsed >>> 24) == 0) ? 0x00000001 : parsed;
                        }
                        styleChanged = true;
                    }
                    idx += 2;
                }
                case "border_width", "border-width" -> {
                    int bwVal = Math.max(0, Math.min(8, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "1")));
                    if (kind.equals("bar")) {
                        barBorderW = bwVal;
                    } else {
                        boxBorderW = bwVal;
                        styleChanged = true;
                    }
                    idx += 2;
                }
                case "radius", "round" -> {
                    int radVal = Math.max(0, Math.min(32, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "0")));
                    if (kind.equals("bar")) {
                        barRadius = radVal;
                    } else {
                        boxRadius = radVal;
                        styleChanged = true;
                    }
                    idx += 2;
                }
                case "blur" -> {
                    boxBlur = true;
                    styleChanged = true;
                    idx++;
                }
                case "fullscreen", "fill_screen", "fill-screen" -> {
                    elFullscreen = true;
                    idx++;
                }
                case "smooth" -> {
                    barSmooth = true;
                    idx++;
                }
                case "trail", "damage_trail", "damage-trail" -> {
                    barTrail = true;
                    idx++;
                }
                case "trail_color", "trail-color" -> {
                    barTrailColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    barTrail = true;
                    idx += 2;
                }
                case "shimmer" -> {
                    barShimmer = true;
                    idx++;
                }
                case "stripes" -> {
                    barStripes = true;
                    idx++;
                }
                case "pulse_low", "pulse-low" -> {
                    barPulseLow = true;
                    idx++;
                }
                case "bar_anim", "bar-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("need: bar_anim shimmer|stripes|pulse_low|glow", "нужно: bar_anim shimmer|stripes|pulse_low|glow");
                    String ba = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    switch (ba) {
                        case "shimmer" -> barShimmer = true;
                        case "stripes" -> barStripes = true;
                        case "pulse_low", "pulse", "low_pulse" -> barPulseLow = true;
                        case "glow" -> barGlow = true;
                        case "smooth" -> barSmooth = true;
                        case "trail" -> barTrail = true;
                        default -> throw new ParseException(
                                "unknown bar_anim '" + ba + "' (valid: shimmer, stripes, pulse_low, glow, smooth, trail)",
                                "неизвестная анимация полосы '" + ba + "' (доступные: shimmer, stripes, pulse_low, glow, smooth, trail)");
                    }
                    idx += 2;
                }
                case "bar_style", "bar-style", "slider_style", "slider-style", "toggle_style", "toggle-style",
                        "input_style", "input-style", "button_style", "button-style", "shape" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("need: " + opt + " <style>", "нужно: " + opt + " <стиль>");
                    String rawSt = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    if (kind.equals("bar")) {
                        barStyle = com.scriptcraft.screen.ScreenMeta.normalizeBarStyle(rawSt);
                        if (barStyle.equals("ring")) direction = BarDirection.RING;
                        else if (barStyle.equals("radial")) direction = BarDirection.RADIAL;
                    } else if (kind.equals("slider")) {
                        widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeSliderStyle(rawSt);
                    } else if (kind.equals("toggle")) {
                        widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeToggleStyle(rawSt);
                    } else if (kind.equals("input")) {
                        widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeInputStyle(rawSt);
                    } else if (kind.equals("button")) {
                        widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeButtonStyle(rawSt);
                    }
                    idx += 2;
                }
                case "segments" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("need: segments <2..32>", "нужно: segments <2..32>");
                    barSegments = Math.max(2, Math.min(32, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "thickness" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("need: thickness <1..64>", "нужно: thickness <1..64>");
                    barThickness = Math.max(1, Math.min(64, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "radial", "ring" -> {
                    direction = opt.equals("ring") ? BarDirection.RING : BarDirection.RADIAL;
                    barStyle = opt;
                    idx++;
                }
                case "arc", "gauge" -> {
                    barStyle = "arc";
                    idx++;
                }
                case "pill" -> {
                    if (kind.equals("bar")) barStyle = "pill";
                    else widgetStyle = "pill";
                    idx++;
                }
                case "segmented" -> {
                    barStyle = "segmented";
                    idx++;
                }
                case "chevron", "skew" -> {
                    barStyle = "chevron";
                    idx++;
                }
                case "framed" -> {
                    barStyle = "framed";
                    idx++;
                }
                case "knob_color", "knob-color" -> {
                    knobColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "track_color", "track-color", "off_color", "off-color" -> {
                    trackColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "focus_color", "focus-color" -> {
                    focusColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "autofocus", "auto_focus", "auto-focus", "focus" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        inputAutofocus = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        inputAutofocus = true;
                        idx++;
                    }
                }
                case "no_value", "no-value" -> {
                    sliderShowValue = false;
                    idx++;
                }
                case "show_value", "show-value" -> {
                    if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        sliderShowValue = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        sliderShowValue = true;
                        idx++;
                    }
                }
                case "marquee", "scroll_speed", "scroll-speed" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted() && NUMBER.matcher(t.get(idx + 1).value()).matches()) {
                        marqueeSpeed = Math.max(5, Math.min(400, parseInt(t.get(idx + 1).value())));
                        idx += 2;
                    } else {
                        marqueeSpeed = 45;
                        idx++;
                    }
                }
                case "scale", "entity_size", "entity-size" -> {
                    elScale = parseDouble(idx + 1 < t.size() ? t.get(idx + 1).value() : "1");
                    idx += 2;
                }
                case "hscale", "hover_scale", "hover-scale" -> {
                    elHoverScale = parseDouble(idx + 1 < t.size() ? t.get(idx + 1).value() : "1");
                    idx += 2;
                }
                case "yaw", "rotate", "rotation" -> {
                    elRotation = parseDouble(idx + 1 < t.size() ? t.get(idx + 1).value() : "0");
                    if (kind.equals("camera")) camHasAngles = true;
                    idx += 2;
                }
                case "pitch" -> {
                    entPitch = (float) parseDouble(idx + 1 < t.size() ? t.get(idx + 1).value() : "0");
                    if (kind.equals("camera")) camHasAngles = true;
                    idx += 2;
                }
                case "roll" -> {
                    entRoll = (float) parseDouble(idx + 1 < t.size() ? t.get(idx + 1).value() : "0");
                    idx += 2;
                }
                case "skin" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: skin \"<ник|ссылка|ресурс>\"");
                    entSkin = t.get(idx + 1).value();
                    entPlayerMode = true;
                    idx += 2;
                }
                case "model" -> {
                    com.scriptcraft.screen.EntityElement.ModelStyle ms =
                            com.scriptcraft.screen.EntityElement.ModelStyle.byName(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    if (ms == null) throw new ParseException("ожидается model auto, slim (alex) или wide (steve)");
                    entModelStyle = ms;
                    idx += 2;
                }
                case "auto" -> {
                    entModelStyle = com.scriptcraft.screen.EntityElement.ModelStyle.AUTO;
                    idx++;
                }
                case "slim", "alex" -> {
                    entModelStyle = com.scriptcraft.screen.EntityElement.ModelStyle.SLIM;
                    entPlayerMode = true;
                    idx++;
                }
                case "wide", "steve", "classic" -> {
                    entModelStyle = com.scriptcraft.screen.EntityElement.ModelStyle.WIDE;
                    entPlayerMode = true;
                    idx++;
                }
                case "overlay" -> {
                    if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        entOverlay = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        entOverlay = true;
                        idx++;
                    }
                }
                case "translucent" -> {
                    if (idx + 1 < t.size() && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        entSkinTranslucent = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        entSkinTranslucent = true;
                        idx++;
                    }
                }
                case "glow" -> {
                    if (kind.equals("bar")) {
                        barGlow = true;
                        idx++;
                    } else {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: glow \"<ресурс|url>\"");
                        entSkinGlow = t.get(idx + 1).value();
                        entPlayerMode = true;
                        idx += 2;
                    }
                }
                case "cape", "cloak" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: cape \"<ресурс|url|ник>\"");
                    entSkinCape = t.get(idx + 1).value();
                    entPlayerMode = true;
                    idx += 2;
                }
                case "layers", "skin_layer", "skin-layer" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: layers \"<ресурс|url,...>\"");
                    String addL = t.get(idx + 1).value();
                    entSkinLayers = entSkinLayers.isEmpty() ? addL : (entSkinLayers + "," + addL);
                    entPlayerMode = true;
                    idx += 2;
                }
                case "skin_fps", "skin-fps" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: skin_fps <1..60>");
                    entSkinFps = Math.max(0, Math.min(60, parseInt(t.get(idx + 1).value())));
                    entPlayerMode = true;
                    idx += 2;
                }
                case "spin" -> {
                    int cur = idx + 1;
                    float sign = 1f;
                    if (cur < t.size()) {
                        String dir = word(t, cur);
                        if (dir.equals("left") || dir.equals("ccw")) {
                            sign = -1f;
                            cur++;
                        } else if (dir.equals("right") || dir.equals("cw")) {
                            sign = 1f;
                            cur++;
                        } else if (dir.equals("off") || dir.equals("none")) {
                            entSpinSpeed = 0f;
                            idx = cur + 1;
                            break;
                        }
                    }
                    if (cur < t.size() && word(t, cur).equals("speed")) {
                        cur++;
                    }
                    if (cur < t.size() && !t.get(cur).quoted() && NUMBER.matcher(t.get(cur).value()).matches()) {
                        entSpinSpeed = (float) parseDouble(t.get(cur).value()) * sign;
                        idx = cur + 1;
                    } else {
                        entSpinSpeed = 35f * sign;
                        idx = cur;
                    }
                }
                case "look" -> {
                    int cur = idx + 1;
                    if (cur < t.size() && word(t, cur).equals("at")) {
                        cur++;
                    }
                    if (kind.equals("camera")) {
                        String lw = word(t, cur);
                        if (lw.equals("npc") || lw.equals("player") || lw.equals("entity")) {
                            if (cur + 1 >= t.size()) throw new ParseException("нужно: look at " + lw + " \"<имя>\"");
                            camLookTarget = lw + ":" + t.get(cur + 1).value();
                            idx = cur + 2;
                        } else if (lw.equals("self")) {
                            camLookTarget = "self";
                            idx = cur + 1;
                        } else if (cur + 2 < t.size()
                                && !t.get(cur).quoted() && NUMBER.matcher(t.get(cur).value()).matches()
                                && !t.get(cur + 1).quoted() && NUMBER.matcher(t.get(cur + 1).value()).matches()
                                && !t.get(cur + 2).quoted() && NUMBER.matcher(t.get(cur + 2).value()).matches()) {
                            camLookX = parseDouble(t.get(cur).value());
                            camLookY = parseDouble(t.get(cur + 1).value());
                            camLookZ = parseDouble(t.get(cur + 2).value());
                            camHasLook = true;
                            camLookTarget = "";
                            idx = cur + 3;
                        } else if (cur < t.size()) {
                            camLookTarget = t.get(cur).value();
                            idx = cur + 1;
                        } else {
                            throw new ParseException("нужно: look at X Y Z | npc \"<имя>\" | player \"<ник>\"");
                        }
                        break;
                    }
                    String lw = word(t, cur);
                    if (lw.equals("cursor") || lw.equals("mouse")) {
                        entLookMode = com.scriptcraft.screen.EntityElement.LookMode.CURSOR;
                        idx = cur + 1;
                    } else if (lw.equals("none") || lw.equals("fixed") || lw.equals("off")) {
                        entLookMode = com.scriptcraft.screen.EntityElement.LookMode.NONE;
                        idx = cur + 1;
                    } else {
                        if (lw.equals("point") || lw.equals("target")) {
                            cur++;
                        }
                        if (cur + 1 >= t.size()) {
                            throw new ParseException("нужно: look cursor  или  look at <X> <Y>");
                        }
                        entLookMode = com.scriptcraft.screen.EntityElement.LookMode.POINT;
                        entLookX = parseInt(t.get(cur).value());
                        entLookY = parseInt(t.get(cur + 1).value());
                        idx = cur + 2;
                    }
                }
                case "clip" -> {
                    entClip = true;
                    idx++;
                }
                case "baby", "child" -> {
                    entBaby = true;
                    idx++;
                }
                case "sneak", "sneaking", "crouch", "crouching" -> {
                    entSneaking = true;
                    idx++;
                }
                case "walk", "walking" -> {
                    entWalk = true;
                    idx++;
                }
                case "nametag" -> {
                    entNametag = true;
                    idx++;
                }
                case "nbt" -> {
                    entNbt = quoted(t, idx + 1);
                    idx += 2;
                }
                case "anim", "animation", "player_anim", "player-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim \"<ns:anim>\"");
                    entAnim = t.get(idx + 1).value();
                    idx += 2;
                }
                case "with" -> {
                    idx++;
                }
                case "weapon", "hand", "mainhand" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: weapon <предмет>");
                    entEquip.put("mainhand", t.get(idx + 1).value());
                    idx += 2;
                }
                case "offhand", "shield" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: offhand <предмет>");
                    entEquip.put("offhand", t.get(idx + 1).value());
                    idx += 2;
                }
                case "helmet", "head" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: helmet <предмет>");
                    entEquip.put("head", t.get(idx + 1).value());
                    idx += 2;
                }
                case "chestplate", "chest" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: chestplate <предмет>");
                    entEquip.put("chest", t.get(idx + 1).value());
                    idx += 2;
                }
                case "leggings", "legs" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: leggings <предмет>");
                    entEquip.put("legs", t.get(idx + 1).value());
                    idx += 2;
                }
                case "boots", "feet" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: boots <предмет>");
                    entEquip.put("feet", t.get(idx + 1).value());
                    idx += 2;
                }
                case "frames" -> {
                    spriteFrames = Math.max(1, Math.min(64, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "1")));
                    idx += 2;
                }
                case "fps" -> {
                    int fVal = Math.max(1, Math.min(60, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "8")));
                    if (kind.equals("camera")) {
                        camFps = Math.max(1, Math.min(60, fVal));
                    } else {
                        spriteFps = fVal;
                    }
                    idx += 2;
                }
                case "follow" -> {
                    expectWord(t, idx + 1, "cursor");
                    followCursor = true;
                    idx += 2;
                }
                case "hover_circle", "hover-circle" -> {
                    hoverCircle = Math.max(0, Math.min(500, parseInt(idx + 1 < t.size() ? t.get(idx + 1).value() : "0")));
                    idx += 2;
                }
                case "hover_color", "hover-color" -> {
                    hoverCircleColor = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "") & 0x00FFFFFF;
                    idx += 2;
                }
                case "hover_sound", "hover-sound", "hsound" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_sound <звук>");
                    elHoverSound = t.get(idx + 1).value().strip();
                    int cur = idx + 2;
                    if (cur < t.size() && word(t, cur).equals("with")) cur++;
                    if (cur + 1 < t.size() && (word(t, cur).equals("volume") || word(t, cur).equals("vol"))) {
                        elHoverVol = (float) parseDouble(t.get(cur + 1).value());
                        cur += 2;
                        if (cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                            elHoverPitch = (float) parseDouble(t.get(cur + 1).value());
                            cur += 2;
                        }
                    } else if (!kind.equals("entity") && cur + 1 < t.size() && word(t, cur).equals("pitch")) {
                        elHoverPitch = (float) parseDouble(t.get(cur + 1).value());
                        cur += 2;
                    }
                    idx = cur;
                }
                case "hover_volume", "hover-volume", "hvol" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_volume <число>");
                    elHoverVol = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "hover_pitch", "hover-pitch", "hpitch" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_pitch <число>");
                    elHoverPitch = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "on_hover", "on-hover", "hover_run", "hover-run" -> {
                    ParsedScreenRun parsedHover = parseScreenRun(line, t, idx, false);
                    elHoverAct = parsedHover.action();
                    idx = parsedHover.nextIdx();
                }
                case "design", "style" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: design vanilla|nanovg");
                    String sv = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    if (sv.equals("nanovg") || sv.equals("vanilla")) {
                        elDesign = sv;
                    } else if (opt.equals("style")) {
                        if (kind.equals("bar")) {
                            barStyle = com.scriptcraft.screen.ScreenMeta.normalizeBarStyle(sv);
                            if (barStyle.equals("ring")) direction = BarDirection.RING;
                            else if (barStyle.equals("radial")) direction = BarDirection.RADIAL;
                        } else if (kind.equals("slider")) {
                            widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeSliderStyle(sv);
                        } else if (kind.equals("toggle")) {
                            widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeToggleStyle(sv);
                        } else if (kind.equals("input")) {
                            widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeInputStyle(sv);
                        } else if (kind.equals("button")) {
                            widgetStyle = com.scriptcraft.screen.ScreenMeta.normalizeButtonStyle(sv);
                        } else {
                            elDesign = sv;
                        }
                    } else {
                        elDesign = sv;
                    }
                    idx += 2;
                }
                case "nanovg" -> {
                    elDesign = "nanovg";
                    idx++;
                }
                case "vanilla" -> {
                    elDesign = "vanilla";
                    idx++;
                }
                case "font" -> {
                    elFont = quoted(t, idx + 1);
                    idx += 2;
                }
                case "align", "h_align", "h-align" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: align left|center|right");
                    elHAlign = com.scriptcraft.screen.ScreenMeta.parseHAlign(t.get(idx + 1).value(), com.scriptcraft.screen.ScreenMeta.ALIGN_AUTO);
                    idx += 2;
                }
                case "valign", "v_align", "v-align" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: valign top|middle|bottom");
                    elVAlign = com.scriptcraft.screen.ScreenMeta.parseVAlign(t.get(idx + 1).value(), com.scriptcraft.screen.ScreenMeta.VALIGN_AUTO);
                    idx += 2;
                }
                case "wrap", "wrap_width", "wrap-width" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: wrap <число>");
                    elWrap = Math.max(0, Math.min(2000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "font_size", "font-size" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: font_size <число>");
                    elFontSize = Math.max(0, Math.min(72, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_anim", "hover-anim", "hanim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_anim scale|lift|slide_right|slide_left|glow|shimmer|bounce|shake|tilt|pulse|underline|none");
                    elHoverAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "enter_anim", "enter-anim", "open_anim", "open-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: enter_anim fade|pop|slide_up|slide_down|slide_left|slide_right|none");
                    elEnterAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "idle_anim", "idle-anim", "loop_anim", "loop-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_anim float|pulse|glow|shimmer|sway|none");
                    elIdleAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "exit_anim", "exit-anim", "close_anim", "close-anim", "out_anim", "out-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: exit_anim fade_out|shrink|fly_up|fly_down|fly_left|fly_right|none");
                    elExitAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "in_ms", "enter_ms", "enter-ms", "anim_in", "anim-in" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: in_ms <мс>");
                    elInMs = Math.max(40, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "out_ms", "exit_ms", "exit-ms", "anim_out", "anim-out" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: out_ms <мс>");
                    elOutMs = Math.max(40, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_ms", "hover-ms", "anim_hover", "anim-hover" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_ms <мс>");
                    elHoverMs = Math.max(20, Math.min(3000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_delay", "anim-delay", "delay_ms", "delay-ms" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_delay <мс>");
                    elDelayMs = Math.max(-5000, Math.min(15000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_after", "anim-after", "after_anim", "after-anim", "after" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_after \"<element_id>[:enter|text|exit]\"");
                    elAnimAfter = t.get(idx + 1).value().replace("\"", "").strip();
                    idx += 2;
                }
                case "stay", "anim_stay", "anim-stay", "auto_hide", "auto-hide" -> {
                    if (opt.equals("stay") && idx + 1 < t.size() && word(t, idx + 1).equals("open")) {
                        keepOpen = true;
                        idx += 2;
                    } else {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: stay <мс | 2.5s>");
                        elAnimStayMs = parseMsToken(t.get(idx + 1).value());
                        idx += 2;
                    }
                }
                case "stagger", "group_stagger", "group-stagger", "anim_stagger", "anim-stagger" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: stagger <мс>");
                    elAnimStaggerMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_amp", "anim-amp", "anim_power", "amp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_amp <число>");
                    elAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_amp", "hover-amp", "hamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_amp <число>");
                    elHoverAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "enter_amp", "enter-amp", "enamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: enter_amp <число>");
                    elEnterAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "exit_amp", "exit-amp", "examp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: exit_amp <число>");
                    elExitAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "idle_amp", "idle-amp", "iamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_amp <число>");
                    elIdleAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_amp", "text-amp", "tamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_amp <число>");
                    elTextAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "list_amp", "list-amp", "lamp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: list_amp <число>");
                    elListAmp = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_speed", "anim-speed", "aspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_speed <число>");
                    elAnimSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_speed", "hover-speed", "hspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_speed <число>");
                    elHoverSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "idle_speed", "idle-speed", "ispeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_speed <число>");
                    elIdleSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "list_speed", "list-speed", "lspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: list_speed <число>");
                    elListSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "hover_delay", "hover-delay", "hdelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: hover_delay <мс>");
                    elHoverDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "exit_delay", "exit-delay", "xdelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: exit_delay <мс>");
                    elExitDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "idle_delay", "idle-delay", "idelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_delay <мс>");
                    elIdleDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_delay", "text-delay", "tdelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_delay <мс>");
                    elTextDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "list_delay", "list-delay", "ldelay" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: list_delay <мс>");
                    elListDelayMs = Math.max(0, Math.min(5000, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_color", "anim-color", "acolor" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_color <#цвет>");
                    elAnimColor = word(t, idx + 1).equals("none") ? 0 : parseColor(t.get(idx + 1).value());
                    idx += 2;
                }
                case "anim_ease", "anim-ease", "easing" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_ease ease_out|spring|smooth|bounce|linear");
                    elEase = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "text_anim", "text-anim", "tanim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars|none");
                    elTextAnim = t.get(idx + 1).value().replace("\"", "").strip().toLowerCase(Locale.ROOT).replace('-', '_');
                    idx += 2;
                }
                case "text_speed", "text-speed", "tspeed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_speed <число>");
                    elTextSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_loop", "text-loop", "tloop" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && (word(t, idx + 1).equals("true") || word(t, idx + 1).equals("false"))) {
                        elTextLoop = word(t, idx + 1).equals("true");
                        idx += 2;
                    } else {
                        elTextLoop = true;
                        idx++;
                    }
                }
                default -> throw new ParseException("неизвестный параметр элемента: " + opt);
            }
        }

        if (kind.equals("hotbar")) {
            return expandHotbar(id, x, y, atSet, anchor, anchorSet, w, h, spacing, color, frame, layer);
        }
        if (kind.equals("bar") && !colorSet) {
            color = 0xFF4CAF50;
        }
        if (kind.equals("box")) {
            if (!colorSet) {
                color = 0xCC111827;
            }
            if (w <= 0) w = 100;
            if (h <= 0) h = 60;
        }
        if (kind.equals("entity")) {
            if (w <= 0) w = com.scriptcraft.screen.EntityElement.DEFAULT_WIDTH;
            if (h <= 0) h = com.scriptcraft.screen.EntityElement.DEFAULT_HEIGHT;
        }
        if (kind.equals("camera")) {
            if (w <= 0) w = com.scriptcraft.screen.CameraElement.DEFAULT_WIDTH;
            if (h <= 0) h = com.scriptcraft.screen.CameraElement.DEFAULT_HEIGHT;
        }
        StringBuilder extraTags = new StringBuilder();
        if (disabled) {
            extraTags.append("dis1");
        }
        if (elFullscreen) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("fs=1");
        }
        if (!kind.equals("entity") && !kind.equals("camera") && Math.abs(elScale - 1.0) > 0.001) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("sc").append(String.format(Locale.ROOT, "%.3f", Math.max(0.1, Math.min(10.0, elScale))));
        }
        if (Math.abs(elHoverScale - 1.0) > 0.001) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("hs").append(String.format(Locale.ROOT, "%.3f", Math.max(0.1, Math.min(10.0, elHoverScale))));
        }
        if (!kind.equals("entity") && !kind.equals("camera") && Math.abs(elRotation) > 0.01) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("rt").append(String.format(Locale.ROOT, "%.2f", elRotation));
        }
        if (spriteFrames > 1) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("fr").append(spriteFrames).append('x').append(spriteFps);
        }
        if (followCursor) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("fc1");
        }
        if (hoverCircle > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("hc").append(hoverCircle).append('x').append(Integer.toHexString(hoverCircleColor & 0x00FFFFFF));
        }
        if (!kind.equals("box") && !kind.equals("bar") && (styleChanged || (shadow && !kind.equals("text")))) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bx").append(new com.scriptcraft.screen.ScreenMeta.BoxStyle(
                    styleBg, boxGrad, boxBorder, boxHoriz, boxBorderW, boxRadius, shadow, boxBlur).toExtraTag());
        }
        if (!entAnim.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("pa").append(entAnim.replace(';', ' ').strip());
        }
        if (entSkinTranslucent != null) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("sktr=").append(entSkinTranslucent ? '1' : '0');
        }
        if (!entSkinGlow.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("skgl=").append(entSkinGlow.strip().replace(';', '\u0003'));
        }
        if (!entSkinCape.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("skcp=").append(entSkinCape.strip().replace(';', '\u0003'));
        }
        if (!entSkinLayers.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("skly=").append(entSkinLayers.strip().replace(';', '\u0003'));
        }
        if (entSkinFps > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("skfp=").append(entSkinFps);
        }
        if (barSmooth) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bsm1");
        }
        if (barTrail) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("btr1");
        }
        if (!barStyle.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bst=").append(barStyle);
        }
        if (barSegments != 10) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bseg=").append(barSegments);
        }
        if (barThickness > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bth=").append(barThickness);
        }
        if (barColor2 != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bc2=").append(Integer.toHexString(barColor2));
        }
        if (barBorder != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bbrd=").append(Integer.toHexString(barBorder));
        }
        if (barBorderW != 1) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bbw=").append(barBorderW);
        }
        if (barRadius >= 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("brad=").append(barRadius);
        }
        if (barTrailColor != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("btrc=").append(Integer.toHexString(barTrailColor));
        }
        if (barShimmer) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bsh=1");
        }
        if (barStripes) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bstr=1");
        }
        if (barPulseLow) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bpl=1");
        }
        if (barGlow) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("bgl=1");
        }
        if (!widgetStyle.isEmpty()) {
            String tagPfx = switch (kind) {
                case "slider" -> "sst=";
                case "toggle" -> "tst=";
                case "input" -> "ist=";
                case "button" -> "btnst=";
                default -> "";
            };
            if (!tagPfx.isEmpty()) {
                if (!extraTags.isEmpty()) extraTags.append(';');
                extraTags.append(tagPfx).append(widgetStyle);
            }
        }
        if (knobColor != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("skc=").append(Integer.toHexString(knobColor));
        }
        if (trackColor != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("stc=").append(Integer.toHexString(trackColor));
        }
        if (focusColor != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ifc=").append(Integer.toHexString(focusColor));
        }
        if (kind.equals("input") && inputAutofocus) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("af=1");
        }
        if (kind.equals("slider") && !sliderShowValue) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("shv=0");
        }
        if (marqueeSpeed > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("mq").append(marqueeSpeed);
        }
        if ("nanovg".equals(elDesign)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("dsn=nanovg");
        }
        if (elClickable != null) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("cl=").append(elClickable ? '1' : '0');
        }
        if (!elClickSound.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("cs=").append(elClickSound.replace(';', '_'));
        }
        if (!elGroup.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("grp=").append(elGroup.replace(';', '_'));
        }
        if (elDraggable) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("drg=1");
        }
        if (elDragHandle) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("dh=1");
        }
        if (!elFont.isEmpty() && !"default".equalsIgnoreCase(elFont)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("fnt=").append(elFont.strip().replace(';', '_'));
        }
        if (elHAlign != com.scriptcraft.screen.ScreenMeta.ALIGN_AUTO) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ha=").append(elHAlign == com.scriptcraft.screen.ScreenMeta.ALIGN_LEFT ? "l"
                    : (elHAlign == com.scriptcraft.screen.ScreenMeta.ALIGN_CENTER ? "c" : "r"));
        }
        if (elVAlign != com.scriptcraft.screen.ScreenMeta.VALIGN_AUTO) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("va=").append(elVAlign == com.scriptcraft.screen.ScreenMeta.VALIGN_TOP ? "t"
                    : (elVAlign == com.scriptcraft.screen.ScreenMeta.VALIGN_MIDDLE ? "m" : "b"));
        }
        if (elWrap > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ww=").append(elWrap);
        }
        if ("input".equals(kind) && elFontSize <= 0 && Math.abs(elScale - 1.0) > 0.01) {
            elFontSize = Math.max(6, Math.min(72, (int) Math.round(10.0 * elScale)));
        }
        if (elFontSize > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("fsz=").append(elFontSize);
        }
        if (!elHoverAnim.isEmpty() && !"none".equals(elHoverAnim) && !"off".equals(elHoverAnim)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ha_a=").append(elHoverAnim);
        }
        if (!elEnterAnim.isEmpty() && !"none".equals(elEnterAnim) && !"off".equals(elEnterAnim)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("en_a=").append(elEnterAnim);
        }
        if (!elIdleAnim.isEmpty() && !"none".equals(elIdleAnim) && !"off".equals(elIdleAnim)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("id_a=").append(elIdleAnim);
        }
        if (!elExitAnim.isEmpty() && !"none".equals(elExitAnim) && !"off".equals(elExitAnim)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ex_a=").append(elExitAnim);
        }
        if (elInMs != 320) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ai=").append(elInMs);
        }
        if (elOutMs != 260) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ao=").append(elOutMs);
        }
        if (elHoverMs != 130) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ah=").append(elHoverMs);
        }
        if (elDelayMs != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ad=").append(elDelayMs);
        }
        if (!elAnimAfter.isEmpty()) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("af=").append(elAnimAfter.replace(';', '_'));
        }
        if (elAnimStayMs > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("sty=").append(elAnimStayMs);
        }
        if (elAnimStaggerMs > 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("stg=").append(elAnimStaggerMs);
        }
        if (Math.abs(elAmp - 1.0f) >= 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("aa=").append(String.format(Locale.ROOT, "%.2f", elAmp));
        }
        if (elHoverAmp > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("haa=").append(String.format(Locale.ROOT, "%.2f", elHoverAmp));
        }
        if (elEnterAmp > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ena=").append(String.format(Locale.ROOT, "%.2f", elEnterAmp));
        }
        if (elExitAmp > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("exa=").append(String.format(Locale.ROOT, "%.2f", elExitAmp));
        }
        if (elIdleAmp > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ida=").append(String.format(Locale.ROOT, "%.2f", elIdleAmp));
        }
        if (elTextAmp > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("txa=").append(String.format(Locale.ROOT, "%.2f", elTextAmp));
        }
        if (elListAmp > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("lsa=").append(String.format(Locale.ROOT, "%.2f", elListAmp));
        }
        if (Math.abs(elAnimSpeed - 1.0f) >= 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("asp=").append(String.format(Locale.ROOT, "%.2f", elAnimSpeed));
        }
        if (elHoverSpeed > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("hsp=").append(String.format(Locale.ROOT, "%.2f", elHoverSpeed));
        }
        if (elIdleSpeed > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("isp=").append(String.format(Locale.ROOT, "%.2f", elIdleSpeed));
        }
        if (elListSpeed > 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("lsp=").append(String.format(Locale.ROOT, "%.2f", elListSpeed));
        }
        if (elHoverDelayMs >= 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("hdly=").append(elHoverDelayMs);
        }
        if (elExitDelayMs >= 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("xdly=").append(elExitDelayMs);
        }
        if (elIdleDelayMs >= 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("idly=").append(elIdleDelayMs);
        }
        if (elTextDelayMs >= 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("tdly=").append(elTextDelayMs);
        }
        if (elListDelayMs >= 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ldly=").append(elListDelayMs);
        }
        if (elAnimColor != 0) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ac=").append(String.format(Locale.ROOT, "%08X", elAnimColor));
        }
        if (!elEase.isEmpty() && !"ease_out".equals(elEase) && !"default".equals(elEase)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("ae=").append(elEase);
        }
        if (!elTextAnim.isEmpty() && !"none".equals(elTextAnim) && !"off".equals(elTextAnim)) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("tx_a=").append(elTextAnim);
        }
        if (Math.abs(elTextSpeed - 1.0f) >= 0.01f) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("tx_sp=").append(String.format(Locale.ROOT, "%.2f", elTextSpeed));
        }
        if (elTextLoop) {
            if (!extraTags.isEmpty()) extraTags.append(';');
            extraTags.append("tx_lp=1");
        }
        Layout layout = new Layout(x, y, w, h, anchor, color, layer);
        boolean effectiveKeep = keepOpen || kind.equals("input") || kind.equals("slider") || kind.equals("toggle");
        String finalExtra = com.scriptcraft.screen.ScreenMeta.appendHoverTags(
                extraTags.toString(), elHoverSound, elHoverVol, elHoverPitch, elHoverAct);
        String packedAction = com.scriptcraft.screen.ScreenMeta.pack(id, effectiveKeep, hotkey, hidden, tooltip, finalExtra, action);
        ScreenElement element = switch (kind) {
            case "text" -> new TextElement(layout, main, shadow, packedAction);
            case "button" -> new ButtonElement(layout, main, packedAction);
            case "slot" -> new SlotElement(layout, slotContent, main, count, frame, packedAction);
            case "box" -> {
                String spec = "box:" + (boxGrad == 0 ? "0" : Integer.toHexString(boxGrad))
                        + ":" + (boxBorder == 0 ? "0" : Integer.toHexString(boxBorder))
                        + ":" + (boxHoriz ? "h" : "v") + ":" + boxBorderW
                        + ":" + boxRadius + ":" + (shadow ? "1" : "0") + ":" + (boxBlur ? "1" : "0");
                yield new ImageElement(layout, spec, 0, 0, packedAction);
            }
            case "bar" -> new BarElement(layout, com.scriptcraft.screen.ScreenMeta.packBarId(id, hidden, tooltip, finalExtra),
                    value, max != null ? max : defaultBarMax(value), direction,
                    backgroundColor, fillTexture, backgroundTexture, texW, texH, barText, shadow);
            case "input" -> new com.scriptcraft.screen.InputElement(layout, value, placeholder, inputMaxLen, packedAction);
            case "slider" -> {
                double initVal;
                try {
                    initVal = Double.parseDouble(value);
                } catch (NumberFormatException e) {
                    initVal = sliderMin;
                }
                yield new com.scriptcraft.screen.SliderElement(layout, main, sliderMin, sliderMax, initVal, sliderStep, packedAction).withValue(initVal);
            }
            case "toggle" -> new com.scriptcraft.screen.ToggleElement(layout, main, toggleVal, packedAction);
            case "entity" -> {
                StringBuilder eqStr = new StringBuilder();
                for (Map.Entry<String, String> ee : entEquip.entrySet()) {
                    if (!eqStr.isEmpty()) eqStr.append(';');
                    eqStr.append(ee.getKey()).append('=').append(ee.getValue());
                }
                yield new com.scriptcraft.screen.EntityElement(
                        layout, entPlayerMode, main, entSkin, entModelStyle, entOverlay,
                        (float) Math.max(0.0, Math.min(400.0, elScale)),
                        (float) elRotation, entPitch, entRoll, entSpinSpeed,
                        entLookMode, entLookX, entLookY,
                        entClip, entBaby, entSneaking, entWalk, entNametag,
                        entNbt, eqStr.toString(), packedAction);
            }
            case "camera" -> new com.scriptcraft.screen.CameraElement(
                    layout,
                    camMirrorMode ? com.scriptcraft.screen.CameraElement.MODE_MIRROR : com.scriptcraft.screen.CameraElement.MODE_CAMERA,
                    camSource, camX, camY, camZ,
                    (float) elRotation, entPitch, camHasAngles,
                    camHasLook, camLookX, camLookY, camLookZ, camLookTarget,
                    camFov, camFps, camResW, camResH, camFilter, camMaxDist, camLabel, packedAction);
            default -> new ImageElement(layout, main, texW, texH, packedAction);
        };
        return List.of(new ParsedElement(id, element));
    }

    /** Значение или максимум полосы: число, {переменная}, плейсхолдер, источник клиента ИЛИ любое выражение ScriptCraft (включая attribute "..." of player). */
    private static String barValueExpr(BarValue parsed, List<Token> sub) throws ParseException {
        if (sub.isEmpty()) {
            throw new ParseException(
                    "missing bar value/max — specify a number, {variable}, client source (health, food, xp...) or expression (e.g. attribute \"armor\" of player)",
                    "не указано значение/максимум полосы — укажите число, {переменную}, источник (health, food, xp...) или выражение (например: attribute \"armor\" of player)");
        }
        String v = parsed.value().strip();
        boolean firstQuoted = sub.get(0).quoted();
        if (!parsed.expression() && (firstQuoted || NUMBER.matcher(v).matches() || v.startsWith("{")
                || v.contains("%") || BarElement.isSource(v))) {
            return BarElement.isSource(v) ? v.toLowerCase(Locale.ROOT) : v;
        }
        ExprParser.Parsed ep = ExprParser.parse(sub, 0);
        if (ep.end() != sub.size()) {
            String extra = sub.get(ep.end()).value();
            String optHint = suggestClosest(extra, ELEMENT_OPTIONS.getOrDefault("bar", Set.of()));
            throw new ParseException(
                    "invalid bar expression '" + v + "' (unexpected token '" + extra + "'"
                            + (optHint != null ? " — did you mean bar option '" + optHint + "'?" : "")
                            + "; examples: attribute \"armor\" of player, attribute_max \"armor\" of player, {mana::%player%} + 10)",
                    "некорректное выражение в полосе '" + v + "' (неожиданный токен '" + extra + "'"
                            + (optHint != null ? " — возможно, вы имели в виду опцию полосы '" + optHint + "'?" : "")
                            + "; примеры: attribute \"armor\" of player, attribute_max \"armor\" of player, {mana::%player%} + 10)");
        }
        if (ep.expression() instanceof Expression.Text && sub.size() == 1 && !firstQuoted
                && !BarElement.isSource(v) && !v.contains("%")) {
            String srcHint = suggestClosest(v, BarElement.SOURCES);
            throw new ParseException(
                    "unknown bar value '" + v + "'" + (srcHint != null ? " — did you mean '" + srcHint + "'?" : "")
                            + " (use a number, {variable}, expression like attribute \"armor\" of player, or client source: " + String.join(", ", BarElement.SOURCES) + ")",
                    "неизвестное значение полосы '" + v + "'" + (srcHint != null ? " — возможно, вы имели в виду '" + srcHint + "'?" : "")
                            + " (укажите число, {переменную}, выражение вроде attribute \"armor\" of player или источник: " + String.join(", ", BarElement.SOURCES) + ")");
        }
        return BarElement.EXPR_PREFIX + v;
    }

    /** Если max не указан, а value — атрибут (attribute "id" of target), автоматически подставляем attribute_max "id" of target. */
    private static String defaultBarMax(String value) {
        if (value != null && value.startsWith(BarElement.EXPR_PREFIX)) {
            String body = value.substring(1).strip();
            if (body.toLowerCase(Locale.ROOT).startsWith("attribute ")) {
                return BarElement.EXPR_PREFIX + "attribute_max " + body.substring("attribute ".length());
            }
        }
        return BarElement.defaultMax(value);
    }

    /**
     * hotbar -> 9 слотов "slot hotbar 1..9" в ряд. По умолчанию — внизу по центру, как ванильный хотбар.
     * spacing — расстояние между началами слотов (по умолчанию размер слота + 2).
     */
    private static List<ParsedElement> expandHotbar(String id, int x, int y, boolean atSet, Anchor anchor, boolean anchorSet,
                                                    int w, int h, int spacing, int color, boolean frame, int layer) {
        if (!anchorSet) {
            anchor = Anchor.BOTTOM;
        }
        if (!atSet && anchor == Anchor.BOTTOM) {
            y = -3;
        }
        int size = w > 0 ? w : SlotElement.SIZE;
        int step = spacing > 0 ? spacing : size + 2;
        int total = step * 8 + size;
        List<ParsedElement> slots = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) {
            // Сдвиг i-го слота относительно точки привязки ряда целиком.
            int offset = switch (anchor.horizontal()) {
                case 0 -> i * step;
                case 1 -> i * step - (total - size) / 2;
                default -> -(8 - i) * step;
            };
            Layout layout = new Layout(x + offset, y, w, h, anchor, color, layer);
            slots.add(new ParsedElement(id.isEmpty() ? "" : id + (i + 1),
                    new SlotElement(layout, SlotElement.Content.HOTBAR, "", i + 1, frame, "")));
        }
        return slots;
    }

    // ------------------------------------------------------------------ helpers

    private static String word(List<Token> t, int i) {
        return i < t.size() && !t.get(i).quoted() ? t.get(i).value().toLowerCase(Locale.ROOT) : "";
    }

    private static String quoted(List<Token> t, int i) throws ParseException {
        if (i >= t.size() || !t.get(i).quoted()) {
            throw new ParseException("ожидается текст в кавычках");
        }
        return t.get(i).value();
    }

    private static void expectWord(List<Token> t, int i, String expected) throws ParseException {
        if (!word(t, i).equals(expected)) {
            String got = i < t.size() ? ("'" + t.get(i).value() + "'") : "end of line";
            String gotRu = i < t.size() ? ("'" + t.get(i).value() + "'") : "конец строки";
            throw new ParseException(
                    "expected '" + expected + "', but found " + got,
                    "ожидается '" + expected + "', но найдено " + gotRu);
        }
    }

    private static int parseInt(String s) throws ParseException {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new ParseException(
                    "expected an integer number (e.g. 10 or -5), got '" + s + "'",
                    "ожидается целое число (например 10 или -5), а не '" + s + "'");
        }
    }

    private static double parseDouble(String s) throws ParseException {
        try {
            double v = Double.parseDouble(s);
            if (!Double.isFinite(v)) {
                throw new ParseException("expected a finite number, got '" + s + "'",
                        "ожидается конечное число, а не '" + s + "'");
            }
            return v;
        } catch (NumberFormatException e) {
            throw new ParseException(
                    "expected a number (e.g. 1.5 or 20), got '" + s + "'",
                    "ожидается число (например 1.5 или 20), а не '" + s + "'");
        }
    }

    /** #RRGGBB или #AARRGGBB -> ARGB. */
    private static int parseColor(String s) throws ParseException {
        if (!s.matches("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})")) {
            throw new ParseException(
                    "invalid color '" + s + "' — expected #RRGGBB or #AARRGGBB (e.g. #FF5555 or #CC111827)",
                    "некорректный цвет '" + s + "' — нужен формат #RRGGBB или #AARRGGBB (например #FF5555 или #CC111827)");
        }
        long v = Long.parseLong(s.substring(1), 16);
        if (s.length() == 7) {
            v |= 0xFF000000L;
        }
        return (int) v;
    }

    /** Слова между &lt;типами&gt; — часть пути команды: command /bag take &lt;text&gt;. В %arg-N% они не входят. */
    private void addCommandWords(Line line, String chunk, List<ArgSpec> arguments) {
        String stripped = chunk.strip();
        if (stripped.isEmpty()) {
            return;
        }
        for (String word : stripped.split("\\s+")) {
            if (!word.matches("[a-zA-Z0-9_]+")) {
                error(line, "after the command name write <type>, [type] or a word like take, not '" + word + "'",
                        "после имени команды пишите <тип>, [тип] или слово вроде take, а не '" + word + "'");
                continue;
            }
            if (!arguments.isEmpty() && !arguments.get(arguments.size() - 1).isLiteral()
                    && arguments.get(arguments.size() - 1).optional()) {
                error(line, "a word cannot follow an optional argument",
                        "слово не может стоять после необязательного аргумента");
                continue;
            }
            arguments.add(ArgSpec.literal(word.toLowerCase(Locale.ROOT)));
        }
    }

    private void addTypedArgument(Line line, List<ArgSpec> arguments, boolean optional, String typeName) {
        String clean = typeName.strip();
        if (clean.startsWith("<") && clean.endsWith(">") && clean.length() > 2) {
            clean = clean.substring(1, clean.length() - 1).strip();
        }
        // Skript-формат с именем или значением по умолчанию: [mode: text], <text="default">
        String defaultVal = null;
        int eqIdx = clean.indexOf('=');
        if (eqIdx > 0) {
            String rawDef = clean.substring(eqIdx + 1).strip();
            if (rawDef.length() >= 2 && ((rawDef.startsWith("\"") && rawDef.endsWith("\""))
                    || (rawDef.startsWith("'") && rawDef.endsWith("'")))) {
                rawDef = rawDef.substring(1, rawDef.length() - 1);
            }
            defaultVal = rawDef;
            clean = clean.substring(0, eqIdx).strip();
            optional = true;
        }
        int colonIdx = clean.indexOf(':');
        if (colonIdx > 0 && colonIdx + 1 < clean.length()) {
            String afterColon = clean.substring(colonIdx + 1).strip();
            if (com.scriptcraft.script.runtime.ArgType.parse(afterColon) != null) {
                clean = afterColon;
            }
        }
        com.scriptcraft.script.runtime.ArgType type = com.scriptcraft.script.runtime.ArgType.parse(clean);
        if (type == null) {
            error(line, "unknown argument type '" + typeName.strip()
                            + "' (text, player, offline player, integer, number, boolean, date, timespan, world, item)",
                    "неизвестный тип аргумента '" + typeName.strip()
                            + "' (text, player, offline player, integer, number, boolean, date, timespan, world, item)");
        } else if (!arguments.isEmpty() && !arguments.get(arguments.size() - 1).isLiteral()
                && arguments.get(arguments.size() - 1).optional() && !optional) {
            error(line, "a required argument cannot follow an optional one",
                    "обязательный аргумент не может стоять после необязательного");
        } else {
            arguments.add(new ArgSpec(type, optional, null, defaultVal));
        }
    }

    /**
     * play [player] animation "&lt;id&gt;" [on|of &lt;цель&gt;] [for|to &lt;зрители&gt;]
     * [first person | no first person | first person &lt;bool&gt;] [speed N] [fade N]
     */
    private Action parsePlayAnimation(List<Token> t) throws ParseException {
        int idx = word(t, 1).equals("player") ? 3 : 2;
        if (idx >= t.size()) {
            throw new ParseException("need: play animation \"id\" [on player] [for all players] [first person] [speed N] [fade N]",
                    "нужно: play animation \"id\" [on player] [for all players] [first person] [speed N] [fade N]");
        }
        ExprParser.Parsed animParsed = ExprParser.parseAtom(t, idx);
        idx = animParsed.end();
        Target target = null;
        Target viewers = null;
        Expression firstPersonExpr = null;
        boolean firstPersonDefault = true;
        int viewModeOverride = -1;
        Expression speed = null;
        Expression fade = null;

        while (idx < t.size()) {
            String opt = word(t, idx);
            switch (opt) {
                case "on", "of" -> {
                    TargetParser.Parsed p = TargetParser.parse(t, idx + 1);
                    if (p == null) {
                        throw new ParseException("expected target after '" + opt + "'", "ожидается цель после '" + opt + "'");
                    }
                    target = p.target();
                    idx = p.end();
                }
                case "for", "to" -> {
                    TargetParser.Parsed p = TargetParser.parse(t, idx + 1);
                    if (p == null) {
                        throw new ParseException("expected viewer target after '" + opt + "'", "ожидается цель-зритель после '" + opt + "'");
                    }
                    viewers = p.target();
                    idx = p.end();
                }
                case "speed" -> {
                    if (idx + 1 >= t.size()) {
                        throw new ParseException("need: speed <number>", "нужно: speed <число>");
                    }
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    speed = p.expression();
                    idx = p.end();
                }
                case "fade" -> {
                    if (idx + 1 >= t.size()) {
                        throw new ParseException("need: fade <ticks>", "нужно: fade <тики>");
                    }
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    fade = p.expression();
                    idx = p.end();
                }
                case "in", "with" -> {
                    if (word(t, idx + 1).equals("first") && word(t, idx + 2).equals("person")) {
                        idx += 3;
                        if (word(t, idx).equals("only")) {
                            viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_FIRST_PERSON;
                            idx++;
                        } else {
                            firstPersonDefault = true;
                            firstPersonExpr = null;
                            viewModeOverride = -1;
                        }
                    } else if (word(t, idx + 1).equals("third") && word(t, idx + 2).equals("person")) {
                        viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_THIRD_PERSON;
                        idx += 3;
                        if (word(t, idx).equals("only")) idx++;
                    } else {
                        throw new ParseException("unknown option in play animation: '" + t.get(idx).value() + "'",
                                "неизвестный параметр play animation: '" + t.get(idx).value() + "'");
                    }
                }
                case "no", "without" -> {
                    if (word(t, idx + 1).equals("first") && word(t, idx + 2).equals("person")) {
                        firstPersonDefault = false;
                        firstPersonExpr = null;
                        viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_THIRD_PERSON;
                        idx += 3;
                    } else {
                        throw new ParseException("unknown option in play animation: '" + t.get(idx).value() + "'",
                                "неизвестный параметр play animation: '" + t.get(idx).value() + "'");
                    }
                }
                case "only" -> {
                    if (word(t, idx + 1).equals("first") && word(t, idx + 2).equals("person")) {
                        viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_FIRST_PERSON;
                        idx += 3;
                    } else if (word(t, idx + 1).equals("third") && word(t, idx + 2).equals("person")) {
                        viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_THIRD_PERSON;
                        idx += 3;
                    } else {
                        throw new ParseException("expected 'only first person' or 'only third person'",
                                "ожидается 'only first person' или 'only third person'");
                    }
                }
                case "third" -> {
                    if (!word(t, idx + 1).equals("person")) {
                        throw new ParseException("expected 'third person'", "ожидается 'third person'");
                    }
                    viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_THIRD_PERSON;
                    idx += 2;
                    if (word(t, idx).equals("only")) idx++;
                }
                case "first_person", "fp_only" -> {
                    viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_FIRST_PERSON;
                    idx++;
                }
                case "third_person", "tp_only" -> {
                    viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_THIRD_PERSON;
                    idx++;
                }
                case "all_views", "both_views" -> {
                    viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_ALL;
                    idx++;
                }
                case "first" -> {
                    if (!word(t, idx + 1).equals("person")) {
                        throw new ParseException("expected 'first person'", "ожидается 'first person'");
                    }
                    idx += 2;
                    if (word(t, idx).equals("only")) {
                        viewModeOverride = com.scriptcraft.network.PlayerAnimPacket.VIEW_FIRST_PERSON;
                        idx++;
                        continue;
                    }
                    if (idx < t.size()) {
                        String nxt = word(t, idx);
                        if (!nxt.equals("on") && !nxt.equals("of") && !nxt.equals("for") && !nxt.equals("to")
                                && !nxt.equals("speed") && !nxt.equals("fade")
                                && !nxt.equals("third") && !nxt.equals("only")) {
                            ExprParser.Parsed p = ExprParser.parseAtom(t, idx);
                            firstPersonExpr = p.expression();
                            viewModeOverride = -1;
                            idx = p.end();
                            continue;
                        }
                    }
                    firstPersonDefault = true;
                    firstPersonExpr = null;
                    viewModeOverride = -1;
                }
                default -> throw new ParseException("unknown option in play animation: '" + t.get(idx).value() + "'",
                        "неизвестный параметр play animation: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.Effects.PlayAnimation(
                animParsed.expression(), target, viewers, firstPersonExpr, firstPersonDefault, viewModeOverride, speed, fade);
    }

    /**
     * stop [player] animation [on|of &lt;цель&gt;] [for|to &lt;зрители&gt;] [fade N]
     */
    private Action parseStopAnimation(List<Token> t) throws ParseException {
        int idx = word(t, 1).equals("player") ? 3 : 2;
        Target target = null;
        Target viewers = null;
        Expression fade = null;
        while (idx < t.size()) {
            String opt = word(t, idx);
            switch (opt) {
                case "on", "of" -> {
                    TargetParser.Parsed p = TargetParser.parse(t, idx + 1);
                    if (p == null) {
                        throw new ParseException("expected target after '" + opt + "'", "ожидается цель после '" + opt + "'");
                    }
                    target = p.target();
                    idx = p.end();
                }
                case "for", "to" -> {
                    TargetParser.Parsed p = TargetParser.parse(t, idx + 1);
                    if (p == null) {
                        throw new ParseException("expected viewer target after '" + opt + "'", "ожидается цель-зритель после '" + opt + "'");
                    }
                    viewers = p.target();
                    idx = p.end();
                }
                case "fade" -> {
                    if (idx + 1 >= t.size()) {
                        throw new ParseException("need: fade <ticks>", "нужно: fade <тики>");
                    }
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    fade = p.expression();
                    idx = p.end();
                }
                default -> throw new ParseException("unknown option in stop animation: '" + t.get(idx).value() + "'",
                        "неизвестный параметр stop animation: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.Effects.StopAnimation(target, viewers, fade);
    }

    /**
     * spawn entity "<id>" at <x y z | target | expr> [named "..."] [with health N] [with nbt "..."]
     * [with weapon/helmet/chestplate/leggings/boots <item>]
     */
    /**
     * leash <entity> to <entity | targeted block | block [at] x y z | location <expr>> [length N] [min_length N]
     * [strength|pull|stiffness N] [break|break_at N | breakable | unbreakable] [color #HEX] [width|thickness N]
     * [sag N] [two_way|bidirectional [true|false]] [knot [true|false]] [drop_lead [true|false]]
     */
    private Action parseLeashAction(List<Token> t) throws ParseException {
        if (t.size() < 4) {
            throw new ParseException("нужно: leash <сущность/игрок> to <сущность/игрок | targeted block | block at x y z> [length N] [color #HEX] ...");
        }
        TargetParser.ParsedEntity subject = TargetParser.parseEntity(t, 1);
        if (subject == null) {
            throw new ParseException("не указана сущность/игрок для привязки: leash <сущность> to ...");
        }
        int idx = subject.end();
        if (!word(t, idx).equals("to")) {
            throw new ParseException("ожидается 'to' после цели: leash <сущность> to <держатель или блок>");
        }
        idx++;
        if (idx >= t.size()) {
            throw new ParseException("укажите к кому или к какому блоку привязать поводок");
        }

        EntityTarget holderEntity = null;
        boolean toTargetedBlock = false;
        Expression bx = null, by = null, bz = null;
        Expression locExpr = null;

        String w = word(t, idx);
        if (w.equals("targeted") && word(t, idx + 1).equals("block")) {
            toTargetedBlock = true;
            idx += 2;
        } else if (w.equals("block")) {
            int c = idx + 1;
            if (word(t, c).equals("at")) {
                c++;
            }
            if (c + 2 < t.size() && !isLeashOption(word(t, c)) && looksNumericOrVar(t.get(c))
                    && looksNumericOrVar(t.get(c + 1)) && looksNumericOrVar(t.get(c + 2))) {
                bx = expression(t.get(c));
                by = expression(t.get(c + 1));
                bz = expression(t.get(c + 2));
                idx = c + 3;
            } else {
                ExprParser.Parsed ep = ExprParser.parse(t, c);
                locExpr = ep.expression();
                idx = ep.end();
            }
        } else if (w.equals("location") || w.equals("pos") || w.equals("position")) {
            if (word(t, idx + 1).equals("(") || word(t, idx + 1).equals("at") || word(t, idx + 1).equals("of")) {
                ExprParser.Parsed ep = ExprParser.parse(t, idx);
                locExpr = ep.expression();
                idx = ep.end();
            } else {
                ExprParser.Parsed ep = ExprParser.parse(t, idx + 1);
                locExpr = ep.expression();
                idx = ep.end();
            }
        } else if (idx + 2 < t.size() && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
            bx = expression(t.get(idx));
            by = expression(t.get(idx + 1));
            bz = expression(t.get(idx + 2));
            idx += 3;
        } else {
            TargetParser.ParsedEntity he = TargetParser.parseEntity(t, idx);
            if (he != null && !word(t, he.end()).startsWith("~")) {
                holderEntity = he.target();
                idx = he.end();
            } else {
                ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
                locExpr = ep.expression();
                idx = ep.end();
            }
        }

        Expression maxLen = null;
        Expression minLen = null;
        Expression stiffness = null;
        Expression breakDist = null;
        Boolean breakableFlag = null;
        Expression colorExpr = null;
        Expression widthExpr = null;
        Expression sagExpr = null;
        Expression twoWayExpr = null;
        Expression knotExpr = null;
        Expression dropLeadExpr = null;

        while (idx < t.size()) {
            String opt = word(t, idx);
            if (opt.equals("with") || opt.equals("and")) {
                idx++;
                continue;
            }
            switch (opt) {
                case "length", "max_length", "max-length", "distance" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: length <число>");
                    maxLen = expression(t.get(idx + 1));
                    idx += 2;
                }
                case "min_length", "min-length" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: min_length <число>");
                    minLen = expression(t.get(idx + 1));
                    idx += 2;
                }
                case "strength", "pull", "stiffness", "force", "tension" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: strength <число>");
                    stiffness = expression(t.get(idx + 1));
                    idx += 2;
                }
                case "break", "break_at", "break-at", "break_distance", "break-distance" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: break <дистанция>");
                    breakDist = expression(t.get(idx + 1));
                    idx += 2;
                }
                case "breakable" -> {
                    breakableFlag = true;
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        breakableFlag = word(t, idx).equals("true");
                        idx++;
                    }
                }
                case "unbreakable" -> {
                    breakableFlag = false;
                    breakDist = new Expression.Literal(0.0);
                    idx++;
                }
                case "color", "colour" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: color <#RRGGBB>");
                    Token ct = t.get(idx + 1);
                    colorExpr = ct.quoted() || ct.value().startsWith("{") ? expression(ct) : new Expression.Text(ct.value());
                    idx += 2;
                }
                case "width", "thickness" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: width <число>");
                    widthExpr = expression(t.get(idx + 1));
                    idx += 2;
                }
                case "sag", "droop", "slack" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: sag <число>");
                    sagExpr = expression(t.get(idx + 1));
                    idx += 2;
                }
                case "two_way", "two-way", "bidirectional", "both" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        twoWayExpr = new Expression.Literal(Boolean.parseBoolean(word(t, idx)));
                        idx++;
                    } else {
                        twoWayExpr = new Expression.Literal(true);
                    }
                }
                case "knot" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        knotExpr = new Expression.Literal(Boolean.parseBoolean(word(t, idx)));
                        idx++;
                    } else {
                        knotExpr = new Expression.Literal(true);
                    }
                }
                case "no_knot", "no-knot" -> {
                    knotExpr = new Expression.Literal(false);
                    idx++;
                }
                case "drop_lead", "drop-lead", "drop" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        dropLeadExpr = new Expression.Literal(Boolean.parseBoolean(word(t, idx)));
                        idx++;
                    } else {
                        dropLeadExpr = new Expression.Literal(true);
                    }
                }
                default -> throw new ParseException("неизвестный параметр поводка '" + t.get(idx).value()
                        + "' (доступны: length, min_length, strength, break, unbreakable, color, width, sag, two_way, knot, drop_lead)");
            }
        }

        return new Effects.AttachLeash(
                subject.target(), holderEntity, toTargetedBlock, bx, by, bz, locExpr,
                maxLen, minLen, stiffness, breakDist, breakableFlag,
                colorExpr, widthExpr, sagExpr, twoWayExpr, knotExpr, dropLeadExpr);
    }

    private static boolean isLeashOption(String w) {
        return switch (w) {
            case "with", "length", "max_length", "max-length", "min_length", "min-length",
                 "strength", "pull", "stiffness", "force", "tension",
                 "break", "break_at", "break-at", "break_distance", "break-distance",
                 "breakable", "unbreakable", "color", "colour", "width", "thickness",
                 "sag", "droop", "slack", "two_way", "two-way", "bidirectional",
                 "knot", "no_knot", "no-knot", "drop_lead", "drop-lead", "drop" -> true;
            default -> false;
        };
    }

    private Action parseSetLeashProp(List<Token> t) throws ParseException {
        String prop = word(t, 2);
        if (!word(t, 3).equals("of")) {
            throw new ParseException("нужно: set leash <length|strength|break|color|width|sag|two_way> of <сущность> to <значение>");
        }
        TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, 4);
        if (ent == null || !word(t, ent.end()).equals("to") || ent.end() + 1 >= t.size()) {
            throw new ParseException("нужно: set leash " + prop + " of <сущность> to <значение>");
        }
        int valIdx = ent.end() + 1;
        Expression valExpr;
        if ((prop.equals("color") || prop.equals("colour")) && valIdx + 1 == t.size() && !t.get(valIdx).quoted()
                && !t.get(valIdx).value().startsWith("{")) {
            valExpr = new Expression.Text(t.get(valIdx).value());
        } else {
            ExprParser.Parsed parsed = ExprParser.parse(t, valIdx);
            if (parsed.end() != t.size()) {
                throw new ParseException("лишние слова после значения в set leash " + prop);
            }
            valExpr = parsed.expression();
        }
        return new Effects.SetLeashProperty(prop, ent.target(), valExpr);
    }

    private static final java.util.Set<String> PARTICLE_OPT_KEYWORDS = java.util.Set.of(
            "count", "amount", "speed", "extra", "offset", "delta", "spread",
            "color", "colour", "to_color", "color_end", "end_color", "color2",
            "scale", "size", "radius", "points", "bone", "for", "to", "force"
    );

    private static boolean isExplicitLocationStart(List<Token> t, int idx) {
        String w0 = word(t, idx);
        String w1 = word(t, idx + 1);
        String norm0 = com.scriptcraft.script.runtime.ExecutionContext.normalizeLoopKey(
                (w0.length() > 2 && w0.startsWith("%") && w0.endsWith("%")) ? w0.substring(1, w0.length() - 1) : w0);
        if (w0.equals("location") || w0.equals("spawn") || w0.equals("bed")
                || w0.equals("event-location") || w0.equals("event_location")
                || w0.equals("event-block") || w0.equals("event_block") || w0.equals("clicked-block")
                || norm0.matches("loop-(?:block|location)(?:-[1-9]\\d*)?")
                || w0.equals("~~vector") || w0.equals("~vector")
                || w0.equals("^^^vector") || w0.equals("^^vector") || w0.equals("^vector")
                || w0.equals("behind")) {
            return true;
        }
        if ((w0.equals("event") || w0.equals("clicked")) && w1.equals("block")) {
            return true;
        }
        if ((w0.equals("eye") || w0.equals("head")) && w1.equals("location")) {
            return true;
        }
        if (w0.equals("in") && w1.equals("front") && word(t, idx + 2).equals("of")) {
            return true;
        }
        if ((w0.equals("~~") || w0.equals("~") || w0.equals("^^^") || w0.equals("^^") || w0.equals("^") || w0.equals("local"))
                && w1.equals("vector")) {
            return true;
        }
        if (w0.equals("world") && w1.equals("spawn")) {
            return true;
        }
        if (w0.equals("targeted") && (w1.equals("block") || w1.equals("location"))) {
            return true;
        }
        return false;
    }

    private static boolean looksParticleCoordToken(Token tok) {
        if (tok.quoted()) return false;
        String v = tok.value().strip();
        if (v.endsWith(",")) v = v.substring(0, v.length() - 1).strip();
        if (v.isEmpty()) return false;
        if (v.startsWith("{") && v.endsWith("}")) return true;
        if (v.startsWith("%") && v.endsWith("%") && v.length() > 2) return true;
        if (v.startsWith("~") && !v.toLowerCase(Locale.ROOT).startsWith("~vector") && !v.startsWith("~~")) {
            String rest = v.substring(1).strip();
            if (rest.isEmpty()) return true;
            try {
                Double.parseDouble(rest);
                return true;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        try {
            Double.parseDouble(v);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static Expression particleCoordExpr(Token tok) {
        String v = tok.value().strip();
        if (v.endsWith(",")) v = v.substring(0, v.length() - 1).strip();
        if (v.startsWith("~") || (v.startsWith("%") && v.endsWith("%") && localType(v) == null)) {
            return new Expression.Text(v);
        }
        return expression(new Token(v, false));
    }

    private static int readOptionalCoord(List<Token> t, int idx, Expression[] outSlot) {
        if (idx < t.size() && word(t, idx).equals(",")) idx++;
        if (idx >= t.size() || !looksParticleCoordToken(t.get(idx))) return -1;
        outSlot[0] = particleCoordExpr(t.get(idx));
        int next = idx + 1;
        if (next < t.size() && word(t, next).equals(",")) next++;
        return next;
    }

    private Action parseSpawnParticle(List<Token> t) throws ParseException {
        boolean coloredPrefix = word(t, 1).equals("colored");
        int idx = coloredPrefix ? 3 : 2;
        boolean ring = false;
        if (word(t, idx).equals("ring") || word(t, idx).equals("circle")) {
            ring = true;
            idx++;
        }
        if (idx >= t.size()) {
            throw new ParseException("нужно: spawn particle <id|#HEX> [at <цель|локация|x y z>] [count <N>] [speed <S>] [color #RRGGBB] [to_color #RRGGBB] [radius <R>]");
        }
        Token idTok = t.get(idx);
        Expression partIdExpr;
        Expression colorExpr = null;
        Expression colorEndExpr = null;
        if (coloredPrefix && (word(t, idx).equals("at") || word(t, idx).equals("color") || word(t, idx).equals("colour"))) {
            partIdExpr = new Expression.Text("dust");
        } else if (word(t, idx).equals("color") || word(t, idx).equals("colour")) {
            partIdExpr = new Expression.Text("dust");
            ExprParser.Parsed cp = ExprParser.parseAtom(t, idx + 1);
            colorExpr = cp.expression();
            idx = cp.end();
        } else if (idTok.quoted() || idTok.value().startsWith("{") || (idTok.value().startsWith("%") && idTok.value().endsWith("%"))
                || namedWord(idTok.value()) != null) {
            ExprParser.Parsed ip = ExprParser.parseAtom(t, idx);
            partIdExpr = ip.expression();
            idx = ip.end();
        } else {
            partIdExpr = new Expression.Text(idTok.value());
            idx++;
        }

        // Дополнительный аргумент для block / falling_dust / block_marker / item (например: spawn particle block stone at player)
        String extraParam = null;
        String lowRawId = idTok.value().toLowerCase(Locale.ROOT);
        if (lowRawId.startsWith("minecraft:")) lowRawId = lowRawId.substring("minecraft:".length());
        if ((lowRawId.equals("block") || lowRawId.equals("block_crack") || lowRawId.equals("block_dust")
                || lowRawId.equals("block_marker") || lowRawId.equals("falling_dust")
                || lowRawId.equals("item") || lowRawId.equals("item_crack"))
                && idx < t.size() && !word(t, idx).equals("at") && !PARTICLE_OPT_KEYWORDS.contains(word(t, idx))) {
            extraParam = t.get(idx).value();
            idx++;
        }

        EntityTarget entTarget = null;
        Expression place = null;
        Expression px = null, py = null, pz = null;
        Expression offsetVec = null;

        boolean hasAt = idx < t.size() && word(t, idx).equals("at");
        boolean hasDirectFront = !hasAt && idx < t.size()
                && ((word(t, idx).equals("in") && word(t, idx + 1).equals("front") && word(t, idx + 2).equals("of"))
                || word(t, idx).equals("behind"));
        if (hasAt || hasDirectFront) {
            if (hasAt) {
                idx++;
            }
            if (idx >= t.size()) {
                throw new ParseException("ожидается цель, локация или координаты после 'at'");
            }
            Expression[] c1 = new Expression[1], c2 = new Expression[1], c3 = new Expression[1];
            int n1 = readOptionalCoord(t, idx, c1);
            int n2 = n1 >= 0 ? readOptionalCoord(t, n1, c2) : -1;
            int n3 = n2 >= 0 ? readOptionalCoord(t, n2, c3) : -1;
            if (n3 >= 0) {
                px = c1[0];
                py = c2[0];
                pz = c3[0];
                idx = n3;
            } else if (isExplicitLocationStart(t, idx)) {
                ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                place = lp.expression();
                idx = lp.end();
            } else {
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                String afterEnt = ep == null ? "" : word(t, ep.end());
                boolean vecAfterEnt = afterEnt.equals("~~vector") || afterEnt.equals("~vector")
                        || afterEnt.equals("^^^vector") || afterEnt.equals("^^vector") || afterEnt.equals("^vector")
                        || ((afterEnt.equals("~~") || afterEnt.equals("~") || afterEnt.equals("^^^") || afterEnt.equals("^^") || afterEnt.equals("^") || afterEnt.equals("local"))
                        && word(t, ep.end() + 1).equals("vector"));
                if (ep != null && (ep.end() == t.size() || PARTICLE_OPT_KEYWORDS.contains(afterEnt) || vecAfterEnt)) {
                    entTarget = ep.target();
                    idx = ep.end();
                } else {
                    ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                    place = lp.expression();
                    idx = lp.end();
                }
            }

            // Постфикс ~~vector(dx, dy, dz) или ^^^vector(side, up, fwd)
            String vw = word(t, idx);
            boolean isLocalPost = vw.equals("^^^vector") || vw.equals("^^vector") || vw.equals("^vector")
                    || ((vw.equals("^^^") || vw.equals("^^") || vw.equals("^") || vw.equals("local")) && word(t, idx + 1).equals("vector"));
            if (isLocalPost && entTarget != null && place == null) {
                ExprParser.Parsed vp = ExprParser.parseAtom(t, idx);
                Expression vecOnly = vp.expression() instanceof Expression.LocationOffset lo ? lo.vector() : vp.expression();
                place = new Expression.LocationOffset(new Expression.Property(Expression.Prop.LOCATION, entTarget), vecOnly, false, true);
                entTarget = null;
                idx = vp.end();
            } else if (vw.equals("~~vector") || vw.equals("~vector")
                    || ((vw.equals("~~") || vw.equals("~")) && word(t, idx + 1).equals("vector"))) {
                ExprParser.Parsed vp = ExprParser.parseAtom(t, idx);
                if (vp.expression() instanceof Expression.LocationOffset lo) {
                    offsetVec = lo.vector();
                } else {
                    offsetVec = vp.expression();
                }
                idx = vp.end();
            }
        } else {
            entTarget = new EntityTarget.Players(new Target.Self());
        }

        Expression count = null, speed = null, dx = null, dy = null, dz = null;
        Expression scale = null, radius = null, points = null;
        Target listeners = null;

        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("with")) {
                idx++;
                w = word(t, idx);
            }
            switch (w) {
                case "count", "amount" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    count = p.expression();
                    idx = p.end();
                }
                case "speed", "extra" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    speed = p.expression();
                    idx = p.end();
                }
                case "offset", "delta", "spread" -> {
                    ExprParser.Parsed oxP = ExprParser.parseAtom(t, idx + 1);
                    if (oxP.end() < t.size() && !PARTICLE_OPT_KEYWORDS.contains(word(t, oxP.end()))) {
                        ExprParser.Parsed oyP = ExprParser.parseAtom(t, oxP.end());
                        ExprParser.Parsed ozP = ExprParser.parseAtom(t, oyP.end());
                        dx = oxP.expression();
                        dy = oyP.expression();
                        dz = ozP.expression();
                        idx = ozP.end();
                    } else {
                        dx = oxP.expression();
                        dy = oxP.expression();
                        dz = oxP.expression();
                        idx = oxP.end();
                    }
                }
                case "color", "colour" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: color #RRGGBB (или переменная / red / rgb(255,0,128))");
                    ExprParser.Parsed cp = ExprParser.parseAtom(t, idx + 1);
                    colorExpr = cp.expression();
                    idx = cp.end();
                }
                case "to_color", "color_end", "end_color", "color2" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: to_color #RRGGBB");
                    ExprParser.Parsed cp = ExprParser.parseAtom(t, idx + 1);
                    colorEndExpr = cp.expression();
                    idx = cp.end();
                }
                case "scale", "size" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    scale = p.expression();
                    idx = p.end();
                }
                case "radius" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    radius = p.expression();
                    idx = p.end();
                }
                case "points" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    points = p.expression();
                    idx = p.end();
                }
                case "for", "to" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    listeners = tp.target();
                    idx = tp.end();
                }
                case "force" -> idx++;
                default -> throw new ParseException("неизвестный параметр spawn particle: '" + t.get(idx).value()
                        + "' (доступны: at, count, speed, offset, color, scale, radius, points, for)");
            }
        }

        if (ring || radius != null) {
            return new Effects.SpawnParticleRing(partIdExpr, extraParam, entTarget, place, px, py, pz, offsetVec,
                    radius, points, speed, colorExpr, colorEndExpr, scale, listeners);
        }
        return new Effects.SpawnParticle(partIdExpr, extraParam, entTarget, place, px, py, pz, offsetVec,
                count, speed, dx, dy, dz, colorExpr, colorEndExpr, scale, listeners);
    }

    private int parseFacingClause(List<Token> t, int idx, Set<String> stopWords,
                                  String[] outCardinal, EntityTarget[] outEnt, Expression[] outPlace) throws ParseException {
        if (idx >= t.size()) {
            throw new ParseException("ожидается цель, локация или сторона света после 'facing'");
        }
        String fw = word(t, idx);
        if (fw.equals("north") || fw.equals("south") || fw.equals("east") || fw.equals("west")
                || fw.equals("up") || fw.equals("down") || fw.equals("outward") || fw.equals("forward") || fw.equals("away")) {
            outCardinal[0] = fw;
            return idx + 1;
        }
        TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, idx);
        if (pe != null && (pe.end() == t.size() || stopWords.contains(word(t, pe.end())))) {
            outEnt[0] = pe.target();
            return pe.end();
        }
        ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
        outPlace[0] = lp.expression();
        return lp.end();
    }

    private Action parseSpawnEntity(List<Token> t) throws ParseException {
        if (t.size() < 5) {
            throw new ParseException("нужно: spawn entity \"minecraft:zombie\" at|in front of <локация|цель> [facing <цель>] [named \"...\"]");
        }
        String entityId = t.get(2).value();
        int idx;
        if (word(t, 3).equals("at")) {
            idx = 4;
        } else if ((word(t, 3).equals("in") && word(t, 4).equals("front") && word(t, 5).equals("of"))
                || word(t, 3).equals("behind")) {
            idx = 3;
        } else {
            expectWord(t, 3, "at");
            idx = 4;
        }
        Target target = null;
        Expression place = null;
        Expression x = null, y = null, z = null;
        Set<String> spEntOpts = Set.of("named", "name", "with", "facing", "health", "hp", "nbt",
                "weapon", "mainhand", "hand", "offhand", "helmet", "head", "chestplate", "chest", "leggings", "legs", "boots", "feet");

        if (idx + 2 < t.size() && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
            x = expression(t.get(idx));
            y = expression(t.get(idx + 1));
            z = expression(t.get(idx + 2));
            idx += 3;
        } else if (isExplicitLocationStart(t, idx)) {
            ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
            place = ep.expression();
            idx = ep.end();
        } else {
            TargetParser.Parsed tp = TargetParser.parse(t, idx);
            String afterTarget = tp == null ? "" : word(t, tp.end());
            if (tp != null && (tp.end() == t.size() || spEntOpts.contains(afterTarget))) {
                target = tp.target();
                idx = tp.end();
            } else {
                ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
                place = ep.expression();
                idx = ep.end();
            }
        }

        String customName = null;
        Expression health = null;
        String snbt = null;
        java.util.Map<net.minecraft.world.entity.EquipmentSlot, String> equip = new java.util.EnumMap<>(net.minecraft.world.entity.EquipmentSlot.class);
        String[] facingCard = new String[1];
        EntityTarget[] facingEnt = new EntityTarget[1];
        Expression[] facingPlc = new Expression[1];

        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("facing")) {
                idx = parseFacingClause(t, idx + 1, spEntOpts, facingCard, facingEnt, facingPlc);
                continue;
            }
            if (w.equals("named") || w.equals("name")) {
                customName = quoted(t, idx + 1);
                idx += 2;
                continue;
            }
            if (w.equals("with")) {
                idx++;
                w = word(t, idx);
            }
            switch (w) {
                case "name", "named" -> {
                    customName = quoted(t, idx + 1);
                    idx += 2;
                }
                case "health", "hp" -> {
                    ExprParser.Parsed hp = ExprParser.parse(t, idx + 1);
                    health = hp.expression();
                    idx = hp.end();
                }
                case "nbt" -> {
                    if (idx + 1 >= t.size()) {
                        throw new ParseException("нужно: with nbt \"{...}\"");
                    }
                    snbt = t.get(idx + 1).value();
                    idx += 2;
                }
                case "weapon", "hand", "mainhand" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("укажите предмет для weapon");
                    equip.put(net.minecraft.world.entity.EquipmentSlot.MAINHAND, t.get(idx + 1).value());
                    idx += 2;
                }
                case "offhand" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("укажите предмет для offhand");
                    equip.put(net.minecraft.world.entity.EquipmentSlot.OFFHAND, t.get(idx + 1).value());
                    idx += 2;
                }
                case "helmet", "head" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("укажите предмет для helmet");
                    equip.put(net.minecraft.world.entity.EquipmentSlot.HEAD, t.get(idx + 1).value());
                    idx += 2;
                }
                case "chestplate", "chest" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("укажите предмет для chestplate");
                    equip.put(net.minecraft.world.entity.EquipmentSlot.CHEST, t.get(idx + 1).value());
                    idx += 2;
                }
                case "leggings", "legs" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("укажите предмет для leggings");
                    equip.put(net.minecraft.world.entity.EquipmentSlot.LEGS, t.get(idx + 1).value());
                    idx += 2;
                }
                case "boots", "feet" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("укажите предмет для boots");
                    equip.put(net.minecraft.world.entity.EquipmentSlot.FEET, t.get(idx + 1).value());
                    idx += 2;
                }
                default -> throw new ParseException("неизвестный параметр spawn entity: '" + t.get(idx).value()
                        + "' (named, with health, with nbt, with weapon/helmet/chestplate/leggings/boots)");
            }
        }
        return new com.scriptcraft.script.runtime.Effects.SpawnEntity(
                entityId, target, place, x, y, z, customName, health, snbt, equip.isEmpty() ? null : equip,
                facingCard[0], facingEnt[0], facingPlc[0]);
    }

    private static boolean looksNumericOrVar(Token tok) {
        if (tok.quoted()) return false;
        String v = tok.value();
        if (v.startsWith("{") && v.endsWith("}")) return true;
        String low = com.scriptcraft.script.runtime.ExecutionContext.normalizeLoopKey(
                (v.length() > 2 && v.startsWith("%") && v.endsWith("%")) ? v.substring(1, v.length() - 1) : v);
        if (low.matches("loop-(?:x|y|z|number|slot)(?:-[1-9]\\d*)?")) return true;
        try {
            Double.parseDouble(v);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** set/remove nbt "путь" of <сущность|игрок|targeted block [of цель]|loop-block|event-block|block at ...> */
    private Action parseNbt(List<Token> t, boolean set) throws ParseException {
        int idx = 2;
        if (idx >= t.size()) {
            throw new ParseException("nbt path is missing", "не указан путь nbt");
        }
        String path = t.get(idx).value();
        idx++;
        if (!word(t, idx).equals("of")) {
            throw new ParseException("need: nbt \"path\" of <target>", "нужно: nbt \"путь\" of <цель>");
        }
        idx++;

        String kind = "entity";
        EntityTarget entityTarget = null;
        Target blockViewer = null;
        Expression blockLoc = null;
        String tw = word(t, idx);
        String tNorm = com.scriptcraft.script.runtime.ExecutionContext.normalizeLoopKey(
                (tw.length() > 2 && tw.startsWith("%") && tw.endsWith("%")) ? tw.substring(1, tw.length() - 1) : tw);
        if (tw.equals("targeted") && word(t, idx + 1).equals("block")) {
            kind = "block";
            idx += 2;
            if (word(t, idx).equals("of")) {
                TargetParser.Parsed bv = TargetParser.parse(t, idx + 1);
                if (bv == null) {
                    throw new ParseException("need: targeted block of <player>", "нужно: targeted block of <игрок>");
                }
                blockViewer = bv.target();
                idx = bv.end();
            }
        } else if (tNorm.equals("loop-block") || tNorm.equals("loop-location")) {
            kind = "block";
            blockLoc = new Expression.Look("loc-loop-block");
            idx++;
        } else if (tNorm.matches("loop-(?:block|location)-[1-9]\\d*")) {
            kind = "block";
            blockLoc = new Expression.EventValue("loop-location-" + tNorm.substring(tNorm.lastIndexOf('-') + 1));
            idx++;
        } else if (tw.equals("event-block") || tw.equals("event_block") || tw.equals("clicked-block")) {
            kind = "block";
            blockLoc = new Expression.Look("loc-event-block");
            idx++;
        } else if ((tw.equals("event") || tw.equals("clicked")) && word(t, idx + 1).equals("block")) {
            kind = "block";
            blockLoc = new Expression.Look("loc-event-block");
            idx += 2;
        } else if (tw.equals("block") && word(t, idx + 1).equals("at")) {
            kind = "block";
            ExprParser.Parsed lp = ExprParser.parseAtom(t, idx + 2);
            blockLoc = lp.expression();
            idx = lp.end();
        } else {
            TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, idx);
            if (ent == null) {
                throw new ParseException("nbt target: targeted entity, targeted block, loop-block, loop-entity, targeted player, player or {var}",
                        "цель nbt: targeted entity, targeted block, loop-block, loop-entity, targeted player, player или {переменная}");
            }
            entityTarget = ent.target();
            idx = ent.end();
        }

        if (!set) {
            if (idx != t.size()) {
                throw new ParseException("extra text after remove nbt", "лишний текст после remove nbt");
            }
            return new Actions.RemoveNbt(path, kind, entityTarget, blockViewer, blockLoc);
        }
        if (!word(t, idx).equals("to")) {
            throw new ParseException("need: set nbt \"path\" of <target> to <value>",
                    "нужно: set nbt \"путь\" of <цель> to <значение>");
        }
        ExprParser.Parsed value = ExprParser.parse(t, idx + 1);
        if (value.end() != t.size()) {
            throw new ParseException("extra text after the nbt value", "лишний текст после значения nbt");
        }
        return new Actions.SetNbt(path, kind, value.expression(), entityTarget, blockViewer, blockLoc);
    }

    private static boolean hasItemModifiers(List<Token> t) {
        for (int i = 1; i < t.size(); i++) {
            if (SlotSyntax.isModifierStart(t, i)) {
                return true;
            }
        }
        return false;
    }

    /**
     * give <цель> [кол-во] <предмет> [кол-во] [named/with name ...] [with lore ...] [with nbt ...]
     * ИЛИ Skript-порядок: give [кол-во] <предмет> [named/with name ...] [with lore ...] [with nbt ...] to <цель>.
     */
    @Nullable
    private Action parseGiveWithModifiers(List<Token> t) throws ParseException {
        // Сначала пробуем Skript-порядок "... to <цель>" (берём последнее "to" вне кавычек)
        int toIdx = -1;
        for (int k = t.size() - 2; k >= 2; k--) {
            if (word(t, k).equals("to")) {
                toIdx = k;
                break;
            }
        }
        if (toIdx >= 2 && hasItemModifiers(t.subList(0, toIdx))) {
            TargetParser.Parsed tgt = TargetParser.parse(t, toIdx + 1);
            if (tgt != null && tgt.end() == t.size()) {
                int idx = 1;
                Expression count = null;
                if (looksNumericOrVar(t.get(idx)) && idx + 1 < toIdx && !SlotSyntax.isModifierStart(t, idx + 1)) {
                    count = expression(t.get(idx));
                    idx++;
                }
                ExprParser.Parsed itemP = parseItemAtom(t.subList(0, toIdx), idx);
                Expression itemExpr = itemP.expression();
                SlotSyntax.ItemModifiers mods = SlotSyntax.parseModifiers(t.subList(0, toIdx), itemP.end());
                if (mods.end() == toIdx) {
                    if (itemExpr instanceof Expression.Text txt) {
                        return new Effects.GiveItem(tgt.target(), txt.raw(), count, mods.name(), mods.lore(), mods.nbt());
                    }
                    return new Effects.GiveExpr(tgt.target(), itemExpr, count, mods.name(), mods.lore(), mods.nbt());
                }
            }
        }
        TargetParser.Parsed tp = TargetParser.parse(t, 1);
        if (tp == null) {
            return null;
        }
        int idx = tp.end();
        if (idx >= t.size() || word(t, idx).equals("effect")) {
            return null;
        }
        Expression count = null;
        Expression itemExpr;
        if (looksNumericOrVar(t.get(idx)) && idx + 1 < t.size() && !SlotSyntax.isModifierStart(t, idx + 1)) {
            count = expression(t.get(idx));
            idx++;
            ExprParser.Parsed itemP = parseItemAtom(t, idx);
            itemExpr = itemP.expression();
            idx = itemP.end();
        } else {
            ExprParser.Parsed itemP = parseItemAtom(t, idx);
            itemExpr = itemP.expression();
            idx = itemP.end();
            if (idx < t.size() && !SlotSyntax.isModifierStart(t, idx)) {
                count = expression(t.get(idx));
                idx++;
            }
        }
        SlotSyntax.ItemModifiers mods = SlotSyntax.parseModifiers(t, idx);
        if (mods.end() != t.size()) {
            throw new ParseException("лишний текст в give: " + t.get(mods.end()).value());
        }
        if (itemExpr instanceof Expression.Text txt) {
            return new Effects.GiveItem(tp.target(), txt.raw(), count, mods.name(), mods.lore(), mods.nbt());
        }
        return new Effects.GiveExpr(tp.target(), itemExpr, count, mods.name(), mods.lore(), mods.nbt());
    }

    /** set [the] (<target>'s <слот> | <слот> of <target>) to [N] <предмет> named ... [with lore ...] [with nbt ...] */
    @Nullable
    private Action tryParseSetEquipWithModifiers(List<Token> t) throws ParseException {
        if (!hasItemModifiers(t)) {
            return null;
        }
        int start = word(t, 1).equals("the") ? 2 : 1;
        String slotKey = null;
        Target owner = null;
        int toIdx = -1;
        // Вариант 1: set <target>'s helmet|chestplate|leggings|boots|tool|offhand to ...
        TargetParser.Parsed poss = TargetParser.parsePossessive(t, start);
        if (poss != null) {
            int p = poss.end();
            String s1 = word(t, p);
            String s2 = word(t, p + 1);
            int afterSlot = -1;
            if (s1.equals("held") && s2.equals("item")) { slotKey = "hand"; afterSlot = p + 2; }
            else if (s1.equals("main") && s2.equals("hand")) { slotKey = "hand"; afterSlot = p + 2; }
            else if (s1.equals("off") && s2.equals("hand")) { slotKey = "offhand"; afterSlot = p + 2; }
            else if (s1.equals("offhand") && s2.equals("item")) { slotKey = "offhand"; afterSlot = p + 2; }
            else if (s1.equals("head") && s2.equals("slot")) { slotKey = "helmet"; afterSlot = p + 2; }
            else if (s1.equals("chest") && s2.equals("slot")) { slotKey = "chestplate"; afterSlot = p + 2; }
            else if (s1.equals("leg") && s2.equals("slot")) { slotKey = "leggings"; afterSlot = p + 2; }
            else if (s1.equals("feet") && s2.equals("slot")) { slotKey = "boots"; afterSlot = p + 2; }
            else if (s1.equals("helmet") || s1.equals("chestplate") || s1.equals("leggings")
                    || s1.equals("boots") || s1.equals("tool") || s1.equals("mainhand")
                    || s1.equals("offhand") || s1.equals("off-hand")) {
                slotKey = s1.equals("tool") || s1.equals("mainhand") ? "hand"
                        : (s1.equals("off-hand") ? "offhand" : s1);
                afterSlot = p + 1;
            }
            if (slotKey != null && word(t, afterSlot).equals("to")) {
                owner = poss.target();
                toIdx = afterSlot;
            }
        }
        // Вариант 2: set helmet|chestplate|leggings|boots|tool|offhand of <target> to ...
        if (owner == null) {
            String s1 = word(t, start);
            String s2 = word(t, start + 1);
            int ofIdx = -1;
            if (s1.equals("held") && s2.equals("item")) { slotKey = "hand"; ofIdx = start + 2; }
            else if (s1.equals("main") && s2.equals("hand")) { slotKey = "hand"; ofIdx = start + 2; }
            else if (s1.equals("off") && s2.equals("hand")) { slotKey = "offhand"; ofIdx = start + 2; }
            else if (s1.equals("helmet") || s1.equals("chestplate") || s1.equals("leggings")
                    || s1.equals("boots") || s1.equals("tool") || s1.equals("mainhand")
                    || s1.equals("offhand") || s1.equals("off-hand")) {
                slotKey = s1.equals("tool") || s1.equals("mainhand") ? "hand"
                        : (s1.equals("off-hand") ? "offhand" : s1);
                ofIdx = start + 1;
            }
            if (slotKey != null && word(t, ofIdx).equals("of")) {
                TargetParser.Parsed tp = TargetParser.parse(t, ofIdx + 1);
                if (tp != null && word(t, tp.end()).equals("to")) {
                    owner = tp.target();
                    toIdx = tp.end();
                }
            }
        }
        if (owner == null || toIdx < 0 || toIdx + 1 >= t.size()) {
            return null;
        }
        int idx = toIdx + 1;
        Expression count = null;
        if (looksNumericOrVar(t.get(idx)) && idx + 1 < t.size() && !SlotSyntax.isModifierStart(t, idx + 1)) {
            count = expression(t.get(idx));
            idx++;
        }
        ExprParser.Parsed itemP = parseItemAtom(t, idx);
        SlotSyntax.ItemModifiers mods = SlotSyntax.parseModifiers(t, itemP.end());
        if (mods.end() != t.size()) {
            return null;
        }
        return new Effects.SetSlot(new Expression.Literal(slotKey), false, owner, count,
                itemP.expression(), mods.name(), mods.lore(), mods.nbt());
    }

    /** set {itemVar}'s name|lore to <expr>  /  set [the] name|lore of {itemVar} to <expr> */
    @Nullable
    private Action tryParseMutateItemVar(List<Token> t) throws ParseException {
        int start = word(t, 1).equals("the") ? 2 : 1;
        // set {var}'s name|lore to <expr>
        if (start + 3 < t.size() && isVariableToken(t.get(start)) && word(t, start + 1).equals("'s")) {
            String field = word(t, start + 2);
            if ((field.equals("name") || field.equals("lore")) && word(t, start + 3).equals("to")) {
                ExprParser.Parsed val = ExprParser.parse(t, start + 4);
                if (val.end() == t.size()) {
                    return new Effects.MutateItemVar(variableName(t, start), field, val.expression());
                }
            }
        }
        // set name|lore of {var} to <expr>
        if (start + 4 < t.size() && (word(t, start).equals("name") || word(t, start).equals("lore"))
                && word(t, start + 1).equals("of") && isVariableToken(t.get(start + 2))
                && word(t, start + 3).equals("to")) {
            ExprParser.Parsed val = ExprParser.parse(t, start + 4);
            if (val.end() == t.size()) {
                return new Effects.MutateItemVar(variableName(t, start + 2), word(t, start), val.expression());
            }
        }
        return null;
    }

    /** Разбирает правую часть {@code set {var} to <значение>}, включая предмет с модификаторами named / with lore / with nbt. */
    private Expression parseSetRhsExpression(List<Token> t, int start) throws ParseException {
        if (start >= t.size()) {
            throw new ParseException("нужно: set {имя} to <значение> (текст с пробелами — в кавычках)");
        }
        List<Token> rhs = t.subList(start, t.size());
        if (hasItemModifiers(rhs)) {
            int idx = 0;
            if (looksNumericOrVar(rhs.get(idx)) && idx + 1 < rhs.size() && !SlotSyntax.isModifierStart(rhs, idx + 1)) {
                idx++;
            }
            ExprParser.Parsed itemP = parseItemAtom(rhs, idx);
            SlotSyntax.ItemModifiers mods = SlotSyntax.parseModifiers(rhs, itemP.end());
            if (mods.end() == rhs.size()) {
                return new Expression.DecoratedItem(itemP.expression(), mods.name(), mods.lore(), mods.nbt());
            }
        }
        ExprParser.Parsed value = ExprParser.parse(t, start);
        if (value.end() != t.size()) {
            throw new ParseException("нужно: set {имя} to <значение> (текст с пробелами — в кавычках)");
        }
        return value.expression();
    }

    /** Разбирает правую часть {@code set {list::*} to val1, val2 and val3}. */
    private List<Expression> parseListRhsValues(List<Token> t, int start) throws ParseException {
        List<Expression> items = new ArrayList<>();
        int cur = start;
        while (cur < t.size()) {
            if (word(t, cur).equals("and") && !items.isEmpty()) {
                cur++;
                continue;
            }
            ExprParser.Parsed p = ExprParser.parse(t, cur);
            items.add(p.expression());
            cur = p.end();
        }
        if (items.isEmpty()) {
            throw new ParseException("нужно: set {список::*} to <значения>");
        }
        return List.copyOf(items);
    }

    /** Цель-игрок после 'from' в {@code remove <item> from <target>}, если это явно игрок (не переменная). */
    @Nullable
    private Target tryParseNonVarPlayerTarget(List<Token> t, int start) {
        if (start >= t.size() || isVariableToken(t.get(start))) {
            return null;
        }
        try {
            TargetParser.Parsed poss = TargetParser.parsePossessive(t, start);
            if (poss != null && word(t, poss.end()).equals("inventory") && poss.end() + 1 == t.size()) {
                return poss.target();
            }
            if (word(t, start).equals("inventory") && word(t, start + 1).equals("of")) {
                return TargetParser.parseWhole(t, start + 2, "remove diamond from inventory of player");
            }
            TargetParser.Parsed tp = TargetParser.parse(t, start);
            if (tp != null && tp.end() == t.size() && !(tp.target() instanceof Target.Named && !looksKnownPlayerRef(t, start))) {
                return tp.target();
            }
        } catch (ParseException ignored) {
        }
        return null;
    }

    private static boolean looksKnownPlayerRef(List<Token> t, int i) {
        String w = word(t, i);
        return w.equals("arg-1") || w.equals("arg-2") || w.equals("arg-3") || w.startsWith("arg-") || w.startsWith("argument-")
                || w.startsWith("loop-") || w.equals("victim") || w.equals("attacker") || w.equals("shooter")
                || w.equals("clicked") || w.equals("arg") || w.equals("argument") || ScriptParser.localType(w) != null;
    }

    /** drop [кол-во] <предмет> [named/with name ...] [with lore ...] [with nbt ...] at <цель|локация> */
    @Nullable
    private Action parseDropWithModifiers(List<Token> t) throws ParseException {
        int atIdx = -1;
        for (int i = 1; i < t.size(); i++) {
            if (word(t, i).equals("at")) {
                atIdx = i;
                break;
            }
        }
        if (atIdx < 2 || atIdx + 1 >= t.size()) {
            return null;
        }
        int idx = 1;
        Expression count = null;
        if (looksNumericOrVar(t.get(idx)) && idx + 1 < atIdx && !SlotSyntax.isModifierStart(t, idx + 1)) {
            count = expression(t.get(idx));
            idx++;
        }
        ExprParser.Parsed itemP = parseItemAtom(t.subList(0, atIdx), idx);
        Expression itemExpr = itemP.expression();
        idx = itemP.end();
        SlotSyntax.ItemModifiers mods = SlotSyntax.parseModifiers(t.subList(0, atIdx), idx);
        if (mods.end() != atIdx) {
            throw new ParseException("лишний текст в drop перед 'at': " + t.get(mods.end()).value());
        }
        TargetParser.Parsed tp = TargetParser.parse(t, atIdx + 1);
        Target atPlayer = null;
        Expression atPlace = null;
        if (tp != null && tp.end() == t.size()) {
            atPlayer = tp.target();
        } else {
            ExprParser.Parsed locP = ExprParser.parse(t, atIdx + 1);
            if (locP.end() != t.size()) {
                throw new ParseException("некорректная цель после 'at' в drop");
            }
            atPlace = locP.expression();
        }
        if (itemExpr instanceof Expression.Text txt && atPlayer != null) {
            return new Effects.DropItem(atPlayer, txt.raw(), count, mods.name(), mods.lore(), mods.nbt());
        }
        return new Effects.DropExpr(itemExpr, count, atPlayer, atPlace, mods.name(), mods.lore(), mods.nbt());
    }

    private ExprParser.Parsed parseItemAtom(List<Token> t, int idx) throws ParseException {
        if (idx >= t.size()) {
            throw new ParseException("ожидается предмет");
        }
        Token tok = t.get(idx);
        if (!tok.quoted() && !tok.value().startsWith("{")) {
            String v = tok.value();
            if (v.matches("(?:%[a-z0-9_-]+%|[a-z0-9_.-])+(?::(?:%[a-z0-9_-]+%|[a-z0-9_./-]+))?(?:\\{.*\\})?")) {
                return new ExprParser.Parsed(new Expression.Text(v), idx + 1);
            }
        }
        int end = idx + 1;
        while (end < t.size() && !SlotSyntax.isModifierStart(t, end)) {
            end++;
        }
        ExprParser.Parsed p = ExprParser.parse(t.subList(idx, end), 0);
        return new ExprParser.Parsed(p.expression(), idx + p.end());
    }

    // ------------------------------------------------------------------ разбор 3D Geo, NPC, Props и Cutscenes

    private int parsePositionClause(List<Token> t, int idx, Target[] outTarget, Expression[] outPlace,
                                    Expression[] outXyz, java.util.Set<String> optionKeywords) throws ParseException {
        if (idx + 2 < t.size() && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
            outXyz[0] = expression(t.get(idx));
            outXyz[1] = expression(t.get(idx + 1));
            outXyz[2] = expression(t.get(idx + 2));
            return idx + 3;
        }
        if (isExplicitLocationStart(t, idx)) {
            ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
            outPlace[0] = ep.expression();
            return ep.end();
        }
        TargetParser.Parsed tp = TargetParser.parse(t, idx);
        String nextW = tp == null ? "" : word(t, tp.end());
        if (tp != null && (tp.end() == t.size() || optionKeywords.contains(nextW))) {
            outTarget[0] = tp.target();
            return tp.end();
        }
        ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
        outPlace[0] = ep.expression();
        return ep.end();
    }

    private Action parseSpawnGeoEntity(List<Token> t) throws ParseException {
        int idx = 2;
        String sub = word(t, idx);
        if (sub.equals("entity") || sub.equals("mob") || sub.equals("boss") || sub.equals("turret") || sub.equals("prop")) {
            idx++;
        } else {
            sub = "entity";
        }
        if (idx >= t.size()) {
            throw new ParseException("нужно: spawn geo entity \"gecko:cyber_guardian\" at player");
        }
        ExprParser.Parsed idExpr = ExprParser.parseAtom(t, idx);
        idx = idExpr.end();
        if (word(t, idx).equals("at")) {
            idx++;
        } else if (!((word(t, idx).equals("in") && word(t, idx + 1).equals("front") && word(t, idx + 2).equals("of"))
                || word(t, idx).equals("behind"))) {
            expectWord(t, idx, "at");
            idx++;
        }

        Set<String> opts = Set.of("model", "texture", "animation", "named", "name", "with", "health", "hp",
                "damage", "scale", "hitbox", "ai", "facing");
        Target[] atTarget = new Target[1];
        Expression[] atPlace = new Expression[1];
        Expression[] xyz = new Expression[3];
        idx = parsePositionClause(t, idx, atTarget, atPlace, xyz, opts);

        Expression modelOv = null, texOv = null, animOv = null, hp = null, dmg = null, scl = null;
        String name = null;
        String ai = sub.equals("turret") ? "turret" : (sub.equals("prop") ? "none" : null);
        float hbw = 0f, hbh = 0f;
        String[] facingCard = new String[1];
        EntityTarget[] facingEnt = new EntityTarget[1];
        Expression[] facingPlc = new Expression[1];

        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("with")) { idx++; w = word(t, idx); }
            switch (w) {
                case "facing" -> idx = parseFacingClause(t, idx + 1, opts, facingCard, facingEnt, facingPlc);
                case "model" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); modelOv = p.expression(); idx = p.end(); }
                case "texture" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); texOv = p.expression(); idx = p.end(); }
                case "animation" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); animOv = p.expression(); idx = p.end(); }
                case "named", "name" -> { name = quoted(t, idx + 1); idx += 2; }
                case "health", "hp" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); hp = p.expression(); idx = p.end(); }
                case "damage" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); dmg = p.expression(); idx = p.end(); }
                case "scale" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); scl = p.expression(); idx = p.end(); }
                case "ai" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: ai hostile|passive|turret|none");
                    ai = word(t, idx + 1);
                    idx += 2;
                }
                case "hitbox" -> {
                    if (idx + 1 >= t.size() || !t.get(idx + 1).value().contains("x")) {
                        throw new ParseException("нужно: hitbox ШИРИНАxВЫСОТА, например hitbox 1.4x2.8");
                    }
                    String[] parts = t.get(idx + 1).value().toLowerCase(Locale.ROOT).split("x", 2);
                    hbw = (float) parseDouble(parts[0]);
                    hbh = (float) parseDouble(parts[1]);
                    idx += 2;
                }
                default -> throw new ParseException("неизвестный параметр spawn geo: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.SpawnGeoEntity(idExpr.expression(), atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2],
                modelOv, texOv, animOv, name, hp, dmg, scl, hbw, hbh, ai,
                facingCard[0], facingEnt[0], facingPlc[0]);
    }

    private Action parseGeoEntityAnimation(List<Token> t, boolean stop, int startIdx) throws ParseException {
        int idx = startIdx;
        Expression anim = null;
        if (!stop) {
            ExprParser.Parsed ap = ExprParser.parseAtom(t, idx);
            anim = ap.expression();
            idx = ap.end();
        }
        if (!word(t, idx).equals("on") && !word(t, idx).equals("of")) {
            throw new ParseException("нужно: " + (stop ? "stop geo animation on <сущность>" : "play geo animation \"attack\" on <сущность>"));
        }
        TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, idx + 1);
        if (ent == null) throw new ParseException("ожидается сущность (например last spawned entity или targeted entity)");
        idx = ent.end();
        int loop = 0;
        Expression speed = null;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "loop", "looped" -> { loop = 1; idx++; }
                case "once" -> { loop = 0; idx++; }
                case "hold" -> { loop = 2; idx++; }
                case "speed" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); speed = p.expression(); idx = p.end(); }
                default -> throw new ParseException("неизвестный параметр geo animation: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.GeoEntityControl(stop ? "stop" : "play", ent.target(), anim, loop, speed);
    }

    private Action parseSetGeoProp(List<Token> t) throws ParseException {
        String prop = word(t, 2); // texture | scale
        expectWord(t, 3, "of");
        TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, 4);
        if (ent == null || !word(t, ent.end()).equals("to") || ent.end() + 1 >= t.size()) {
            throw new ParseException("нужно: set geo " + prop + " of <сущность> to <значение>");
        }
        ExprParser.Parsed val = ExprParser.parse(t, ent.end() + 1);
        return new Effects.GeoEntityControl(prop, ent.target(), val.expression(), 0, null);
    }

    private Action parseGeoItemAnimation(List<Token> t, boolean stop, int startIdx) throws ParseException {
        int idx = startIdx;
        Expression anim = null;
        if (!stop) {
            ExprParser.Parsed ap = ExprParser.parseAtom(t, idx);
            anim = ap.expression();
            idx = ap.end();
        }
        Target target = null;
        boolean offhand = false;
        int loop = 0;
        int viewMode = com.scriptcraft.network.GeoSyncPacket.VIEW_ALL;
        Expression speed = null;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "on", "for", "of", "to" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается игрок после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "offhand" -> { offhand = true; idx++; }
                case "mainhand", "hand" -> { offhand = false; idx++; }
                case "loop", "looped" -> { loop = 1; idx++; }
                case "once" -> { loop = 0; idx++; }
                case "first_person", "fp_only" -> { viewMode = com.scriptcraft.network.GeoSyncPacket.VIEW_FIRST_PERSON; idx++; }
                case "third_person", "tp_only" -> { viewMode = com.scriptcraft.network.GeoSyncPacket.VIEW_THIRD_PERSON; idx++; }
                case "all_views", "both_views" -> { viewMode = com.scriptcraft.network.GeoSyncPacket.VIEW_ALL; idx++; }
                case "first" -> {
                    if (!word(t, idx + 1).equals("person")) throw new ParseException("ожидается 'first person'");
                    viewMode = com.scriptcraft.network.GeoSyncPacket.VIEW_FIRST_PERSON;
                    idx += 2;
                    if (word(t, idx).equals("only")) idx++;
                }
                case "third" -> {
                    if (!word(t, idx + 1).equals("person")) throw new ParseException("ожидается 'third person'");
                    viewMode = com.scriptcraft.network.GeoSyncPacket.VIEW_THIRD_PERSON;
                    idx += 2;
                    if (word(t, idx).equals("only")) idx++;
                }
                case "no", "without" -> {
                    if (!word(t, idx + 1).equals("first") || !word(t, idx + 2).equals("person")) {
                        throw new ParseException("ожидается 'no first person'");
                    }
                    viewMode = com.scriptcraft.network.GeoSyncPacket.VIEW_THIRD_PERSON;
                    idx += 3;
                }
                case "speed" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); speed = p.expression(); idx = p.end(); }
                default -> throw new ParseException("неизвестный параметр item animation: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.GeoItemAnim(anim, target, offhand, loop, viewMode, speed);
    }

    private Action parseGeoBlockAnimation(List<Token> t, boolean stop, int startIdx) throws ParseException {
        int idx = startIdx;
        Expression anim = null;
        if (!stop) {
            ExprParser.Parsed ap = ExprParser.parseAtom(t, idx);
            anim = ap.expression();
            idx = ap.end();
        }
        if (!word(t, idx).equals("at") && !word(t, idx).equals("of") && !word(t, idx).equals("on")) {
            expectWord(t, idx, "at");
        }
        idx++;
        if (word(t, idx).equals("block") && word(t, idx + 1).equals("at")) {
            idx += 2;
        }
        boolean targetedBlock = false;
        Expression place = null, x = null, y = null, z = null;
        if (word(t, idx).equals("targeted") && word(t, idx + 1).equals("block")) {
            targetedBlock = true;
            idx += 2;
        } else if (word(t, idx).equals("event-block") || word(t, idx).equals("event_block") || word(t, idx).equals("clicked-block")) {
            place = new Expression.Look("loc-event-block");
            idx++;
        } else if ((word(t, idx).equals("event") || word(t, idx).equals("clicked")) && word(t, idx + 1).equals("block")) {
            place = new Expression.Look("loc-event-block");
            idx += 2;
        } else if (word(t, idx).equals("loop-block") || word(t, idx).equals("loop_block")) {
            place = new Expression.Look("loc-loop-block");
            idx++;
        } else if (idx + 2 < t.size() && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
            x = expression(t.get(idx));
            y = expression(t.get(idx + 1));
            z = expression(t.get(idx + 2));
            idx += 3;
        } else {
            ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
            place = ep.expression();
            idx = ep.end();
        }
        int loop = -1; // -1 = брать режим из .animation.json (loop: true / hold_on_last_frame / false)
        Expression speed = null;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "loop", "looped" -> { loop = 1; idx++; }
                case "once" -> { loop = 0; idx++; }
                case "hold", "hold_last", "hold_on_last_frame" -> { loop = 2; idx++; }
                case "speed" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); speed = p.expression(); idx = p.end(); }
                default -> throw new ParseException("неизвестный параметр block animation: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.GeoBlockAnim(anim, targetedBlock, place, x, y, z, loop, speed);
    }

    private Action parseSpawnNpc(List<Token> t) throws ParseException {
        if (t.size() < 5) {
            throw new ParseException("нужно: spawn npc \"commander\" at player [named \"...\"] [skin \"...\"] [slim|wide]");
        }
        ExprParser.Parsed idExpr = ExprParser.parseAtom(t, 2);
        int idx = idExpr.end();
        if (word(t, idx).equals("at")) {
            idx++;
        } else if (!((word(t, idx).equals("in") && word(t, idx + 1).equals("front") && word(t, idx + 2).equals("of"))
                || word(t, idx).equals("behind"))) {
            expectWord(t, idx, "at");
            idx++;
        }

        Set<String> opts = Set.of("named", "name", "skin", "slim", "alex", "wide", "steve", "auto", "model",
                "look", "vulnerable", "sneak", "sneaking", "translucent", "glow", "cape", "cloak", "layer", "layers", "fps", "with", "facing");
        Target[] atTarget = new Target[1];
        Expression[] atPlace = new Expression[1];
        Expression[] xyz = new Expression[3];
        idx = parsePositionClause(t, idx, atTarget, atPlace, xyz, opts);

        Expression skinExpr = null;
        Expression nameExpr = null;
        String style = "auto";
        Boolean look = true;
        Boolean vuln = false;
        Boolean sneak = false;
        Boolean skinTrans = null;
        Expression glowExpr = null;
        Expression capeExpr = null;
        Expression layerExpr = null;
        Expression fpsExpr = null;
        String[] facingCard = new String[1];
        EntityTarget[] facingEnt = new EntityTarget[1];
        Expression[] facingPlc = new Expression[1];

        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("with")) { idx++; w = word(t, idx); }
            switch (w) {
                case "facing" -> {
                    idx = parseFacingClause(t, idx + 1, opts, facingCard, facingEnt, facingPlc);
                    look = false;
                }
                case "named", "name" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); nameExpr = p.expression(); idx = p.end(); }
                case "skin" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); skinExpr = p.expression(); idx = p.end(); }
                case "model" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("ожидается model auto|steve|alex");
                    style = SkinDefinition.normalizeModel(t.get(idx + 1).value());
                    idx += 2;
                }
                case "slim", "alex" -> { style = "slim"; idx++; }
                case "wide", "steve" -> { style = "wide"; idx++; }
                case "auto" -> { style = "auto"; idx++; }
                case "translucent" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        skinTrans = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        skinTrans = true;
                    }
                }
                case "glow" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); glowExpr = p.expression(); idx = p.end(); }
                case "cape", "cloak" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); capeExpr = p.expression(); idx = p.end(); }
                case "layer", "layers" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); layerExpr = p.expression(); idx = p.end(); }
                case "fps" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); fpsExpr = p.expression(); idx = p.end(); }
                case "look" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        look = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        look = true;
                    }
                }
                case "vulnerable" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        vuln = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        vuln = true;
                    }
                }
                case "sneak", "sneaking" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        sneak = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        sneak = true;
                    }
                }
                default -> throw new ParseException("неизвестный параметр spawn npc: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.NpcAction("spawn", idExpr.expression(), atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2],
                skinExpr, style, look, vuln, sneak, null, nameExpr, skinTrans, glowExpr, capeExpr, layerExpr, fpsExpr,
                facingCard[0], facingEnt[0], facingPlc[0]);
    }

    private Action parseEquipNpc(List<Token> t) throws ParseException {
        ExprParser.Parsed idExpr = ExprParser.parseAtom(t, 2);
        int idx = idExpr.end();
        if (word(t, idx).equals("with")) idx++;
        if (idx + 1 >= t.size()) {
            throw new ParseException("нужно: equip npc \"commander\" with <mainhand|offhand|helmet|chestplate|leggings|boots> <предмет>");
        }
        net.minecraft.world.entity.EquipmentSlot slot = switch (word(t, idx)) {
            case "mainhand", "weapon", "hand", "tool" -> net.minecraft.world.entity.EquipmentSlot.MAINHAND;
            case "offhand", "shield" -> net.minecraft.world.entity.EquipmentSlot.OFFHAND;
            case "helmet", "head" -> net.minecraft.world.entity.EquipmentSlot.HEAD;
            case "chestplate", "chest" -> net.minecraft.world.entity.EquipmentSlot.CHEST;
            case "leggings", "legs" -> net.minecraft.world.entity.EquipmentSlot.LEGS;
            case "boots", "feet" -> net.minecraft.world.entity.EquipmentSlot.FEET;
            default -> throw new ParseException("неизвестный слот экипировки NPC: '" + t.get(idx).value() + "'");
        };
        ExprParser.Parsed itemExpr = ExprParser.parse(t, idx + 1);
        return new Effects.NpcAction("equip", idExpr.expression(), null, null, null, null, null,
                itemExpr.expression(), null, null, null, null, slot, null);
    }

    private Action parseSetNpcProp(List<Token> t) throws ParseException {
        String rawProp = word(t, 1); // skin | name | cape | cloak | glow
        String prop = rawProp.equals("cloak") ? "cape" : rawProp;
        ExprParser.Parsed idExpr = ExprParser.parseAtom(t, 4);
        int idx = idExpr.end();
        expectWord(t, idx, "to");
        ExprParser.Parsed val = ExprParser.parseAtom(t, idx + 1);
        int cur = val.end();
        if (!prop.equals("skin") || cur >= t.size()) {
            ExprParser.Parsed fullVal = ExprParser.parse(t, idx + 1);
            return new Effects.NpcAction(prop, idExpr.expression(), null, null, null, null, null,
                    fullVal.expression(), null, null, null, null, null, null);
        }
        String model = null;
        Boolean trans = null;
        Expression glow = null;
        Expression cape = null;
        Expression layers = null;
        Expression fps = null;
        while (cur < t.size()) {
            String kw = word(t, cur);
            if (kw.equals("with")) { cur++; kw = word(t, cur); }
            switch (kw) {
                case "model" -> {
                    if (cur + 1 >= t.size()) throw new ParseException("ожидается model auto|steve|alex");
                    model = SkinDefinition.normalizeModel(t.get(cur + 1).value());
                    cur += 2;
                }
                case "slim", "alex" -> { model = "slim"; cur++; }
                case "wide", "steve", "classic" -> { model = "wide"; cur++; }
                case "auto" -> { model = "auto"; cur++; }
                case "translucent" -> {
                    cur++;
                    if (cur < t.size() && (word(t, cur).equals("true") || word(t, cur).equals("false"))) {
                        trans = Boolean.parseBoolean(word(t, cur));
                        cur++;
                    } else {
                        trans = true;
                    }
                }
                case "glow" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, cur + 1); glow = p.expression(); cur = p.end(); }
                case "cape", "cloak" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, cur + 1); cape = p.expression(); cur = p.end(); }
                case "layer", "layers" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, cur + 1); layers = p.expression(); cur = p.end(); }
                case "fps" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, cur + 1); fps = p.expression(); cur = p.end(); }
                default -> {
                    ExprParser.Parsed fullVal = ExprParser.parse(t, idx + 1);
                    return new Effects.NpcAction(prop, idExpr.expression(), null, null, null, null, null,
                            fullVal.expression(), null, null, null, null, null, null);
                }
            }
        }
        return new Effects.NpcAction("skin", idExpr.expression(), null, null, null, null, null,
                val.expression(), model, null, null, null, null, null, trans, glow, cape, layers, fps);
    }

    @Nullable
    private Action tryParsePlayerSkinEffect(List<Token> t) throws ParseException {
        String head = word(t, 0);

        // apply skin <expr> to <target> [model steve|alex|auto] [translucent [true|false]] [glow ...] [cape ...] [layers ...] [fps ...]
        if (head.equals("apply") && word(t, 1).equals("skin") && t.size() >= 5) {
            int toAt = findKeywordOutsideExpr(t, 2, "to");
            if (toAt > 2) {
                ExprParser.Parsed val = ExprParser.parse(t.subList(0, toAt), 2);
                return parsePlayerSkinTail("set", t, toAt + 1, val.expression());
            }
        }

        // add skin layer <expr> to <target> / remove skin layer <expr> from <target>
        if ((head.equals("add") || head.equals("remove")) && word(t, 1).equals("skin")
                && (word(t, 2).equals("layer") || word(t, 2).equals("layers"))) {
            String prep = head.equals("add") ? "to" : "from";
            int prepAt = findKeywordOutsideExpr(t, 3, prep);
            if (prepAt < 4 || prepAt + 1 >= t.size()) {
                throw new ParseException("нужно: " + head + " skin layer \"путь_или_url\" " + prep + " <игрок>");
            }
            ExprParser.Parsed layerVal = ExprParser.parse(t.subList(0, prepAt), 3);
            Target target = TargetParser.parseWhole(t, prepAt + 1, head + " skin layer \"...\" " + prep + " player");
            return new Actions.PlayerSkinAction(head.equals("add") ? "add_layer" : "remove_layer",
                    target, layerVal.expression(), null, null, null, null, null, null);
        }

        // clear/reset skin [layers|glow] [of <target>]  |  clear/reset cape [of <target>]
        if (head.equals("reset") || head.equals("clear")) {
            if (word(t, 1).equals("skin")) {
                String sub = word(t, 2);
                if (sub.equals("layers") || sub.equals("layer")) {
                    Target target = t.size() <= 3 ? new Target.Self()
                            : TargetParser.parseWhole(t, word(t, 3).equals("of") || word(t, 3).equals("for") || word(t, 3).equals("from") ? 4 : 3,
                            "clear skin layers of player");
                    return new Actions.PlayerSkinAction("clear_layers", target, null, null, null, null, null, null, null);
                }
                if (sub.equals("glow")) {
                    Target target = t.size() <= 3 ? new Target.Self()
                            : TargetParser.parseWhole(t, word(t, 3).equals("of") || word(t, 3).equals("for") || word(t, 3).equals("from") ? 4 : 3,
                            "reset skin glow of player");
                    return new Actions.PlayerSkinAction("reset_glow", target, null, null, null, null, null, null, null);
                }
                if (t.size() == 2) {
                    return new Actions.PlayerSkinAction("reset", new Target.Self(), null, null, null, null, null, null, null);
                }
                if (sub.equals("of") || sub.equals("for") || sub.equals("from")) {
                    String afterOf = word(t, 3);
                    if (!afterOf.equals("screen") && !afterOf.equals("hud") && !afterOf.equals("npc")) {
                        Target target = TargetParser.parseWhole(t, 3, "reset skin of player");
                        return new Actions.PlayerSkinAction("reset", target, null, null, null, null, null, null, null);
                    }
                }
            }
            if (word(t, 1).equals("cape") || word(t, 1).equals("cloak")) {
                Target target = t.size() <= 2 ? new Target.Self()
                        : TargetParser.parseWhole(t, word(t, 2).equals("of") || word(t, 2).equals("for") || word(t, 2).equals("from") ? 3 : 2,
                        "reset cape of player");
                return new Actions.PlayerSkinAction("reset_cape", target, null, null, null, null, null, null, null);
            }
        }

        // set skin [model|translucent|glow|fps] [of <target>] to <expr> ...
        if (head.equals("set") && word(t, 1).equals("skin")) {
            String w2 = word(t, 2);
            if (w2.equals("model") || w2.equals("style")) {
                return parseSkinSimpleSetter("model", t, 3);
            }
            if (w2.equals("translucent") || w2.equals("alpha")) {
                return parseSkinSimpleSetter("translucent", t, 3);
            }
            if (w2.equals("glow")) {
                return parseSkinSimpleSetter("glow", t, 3);
            }
            if (w2.equals("fps")) {
                return parseSkinSimpleSetter("fps", t, 3);
            }
            if (w2.equals("to") && t.size() >= 4) {
                return parsePlayerSkinValueAndModifiers(new Target.Self(), t, 3);
            }
            if ((w2.equals("of") || w2.equals("for")) && t.size() >= 5) {
                String w3 = word(t, 3);
                if (w3.equals("screen") || w3.equals("hud") || w3.equals("npc")) {
                    return null;
                }
                int toAt = findKeywordOutsideExpr(t, 3, "to");
                if (toAt > 3 && toAt + 1 < t.size()) {
                    Target target = TargetParser.parseWhole(t.subList(0, toAt), 3, "set skin of player to \"Notch\"");
                    return parsePlayerSkinValueAndModifiers(target, t, toAt + 1);
                }
            }
        }

        // set cape|cloak [of <target>] to <expr>
        if (head.equals("set") && (word(t, 1).equals("cape") || word(t, 1).equals("cloak"))) {
            return parseSkinSimpleSetter("cape", t, 2);
        }

        // Притяжательные формы: set <target>'s skin|cape|cloak to <expr>
        if (head.equals("set")) {
            TargetParser.Parsed poss = TargetParser.parsePossessive(t, 1);
            if (poss != null) {
                int p = poss.end();
                String prop = word(t, p);
                if (prop.equals("skin") && word(t, p + 1).equals("to") && p + 2 < t.size()) {
                    return parsePlayerSkinValueAndModifiers(poss.target(), t, p + 2);
                }
                if ((prop.equals("cape") || prop.equals("cloak")) && word(t, p + 1).equals("to") && p + 2 < t.size()) {
                    ExprParser.Parsed val = ExprParser.parse(t, p + 2);
                    return new Actions.PlayerSkinAction("cape", poss.target(), val.expression(), null, null, null, null, null, null);
                }
            }
        }

        return null;
    }

    private Action parseSkinSimpleSetter(String op, List<Token> t, int startIdx) throws ParseException {
        Target target = new Target.Self();
        int valStart;
        if (word(t, startIdx).equals("to")) {
            valStart = startIdx + 1;
        } else if (word(t, startIdx).equals("of") || word(t, startIdx).equals("for")) {
            int toAt = findKeywordOutsideExpr(t, startIdx + 1, "to");
            if (toAt <= startIdx + 1 || toAt + 1 >= t.size()) {
                throw new ParseException("нужно: set skin " + op + " of <игрок> to <значение>");
            }
            target = TargetParser.parseWhole(t.subList(0, toAt), startIdx + 1, "set skin " + op + " of player to ...");
            valStart = toAt + 1;
        } else {
            throw new ParseException("ожидается 'of <игрок> to <значение>' или 'to <значение>'");
        }
        if ("model".equals(op) && valStart + 1 == t.size() && !t.get(valStart).quoted()) {
            String m = SkinDefinition.normalizeModel(t.get(valStart).value());
            return new Actions.PlayerSkinAction("model", target, new Expression.Literal(m), m, null, null, null, null, null);
        }
        ExprParser.Parsed expr = ExprParser.parse(t, valStart);
        if ("fps".equals(op)) {
            return new Actions.PlayerSkinAction("fps", target, expr.expression(), null, null, null, null, null, expr.expression());
        }
        return new Actions.PlayerSkinAction(op, target, expr.expression(), null, null, null, null, null, null);
    }

    private Action parsePlayerSkinTail(String op, List<Token> t, int targetStart, Expression skinVal) throws ParseException {
        Set<String> modWords = Set.of("model", "slim", "alex", "wide", "steve", "classic", "auto",
                "translucent", "glow", "cape", "cloak", "layer", "layers", "fps", "with");
        int modStart = t.size();
        for (int i = targetStart + 1; i < t.size(); i++) {
            if (!t.get(i).quoted() && modWords.contains(word(t, i))) {
                modStart = i;
                break;
            }
        }
        Target target = TargetParser.parseWhole(t.subList(0, modStart), targetStart, "apply skin \"...\" to player");
        return parseSkinModifiersOnly(op, target, skinVal, t, modStart);
    }

    private Action parsePlayerSkinValueAndModifiers(Target target, List<Token> t, int valStart) throws ParseException {
        Set<String> modWords = Set.of("model", "slim", "alex", "wide", "steve", "classic", "auto",
                "translucent", "glow", "cape", "cloak", "layer", "layers", "fps", "with");
        int modStart = t.size();
        for (int i = valStart + 1; i < t.size(); i++) {
            if (!t.get(i).quoted() && modWords.contains(word(t, i))) {
                // Проверяем, не "skin of <player>" ли это ("of" идёт перед целью, поэтому model/slim/glow идут после цели)
                modStart = i;
                break;
            }
        }
        ExprParser.Parsed val = ExprParser.parse(t.subList(0, modStart), valStart);
        return parseSkinModifiersOnly("set", target, val.expression(), t, modStart);
    }

    private Action parseSkinModifiersOnly(String op, Target target, Expression val, List<Token> t, int idx) throws ParseException {
        String model = null;
        Boolean trans = null;
        Expression glow = null;
        Expression cape = null;
        Expression layers = null;
        Expression fps = null;
        while (idx < t.size()) {
            String kw = word(t, idx);
            if (kw.equals("with")) { idx++; kw = word(t, idx); }
            switch (kw) {
                case "model" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("ожидается model auto|steve|alex");
                    model = SkinDefinition.normalizeModel(t.get(idx + 1).value());
                    idx += 2;
                }
                case "slim", "alex" -> { model = "slim"; idx++; }
                case "wide", "steve", "classic" -> { model = "wide"; idx++; }
                case "auto" -> { model = "auto"; idx++; }
                case "translucent" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        trans = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        trans = true;
                    }
                }
                case "glow" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); glow = p.expression(); idx = p.end(); }
                case "cape", "cloak" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); cape = p.expression(); idx = p.end(); }
                case "layer", "layers" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); layers = p.expression(); idx = p.end(); }
                case "fps" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); fps = p.expression(); idx = p.end(); }
                default -> throw new ParseException("неизвестный модификатор скина: '" + t.get(idx).value() + "'");
            }
        }
        return new Actions.PlayerSkinAction(op, target, val, model, trans, glow, cape, layers, fps);
    }

    private static int findKeywordOutsideExpr(List<Token> t, int from, String kw) {
        for (int i = from; i < t.size(); i++) {
            if (!t.get(i).quoted() && t.get(i).value().equalsIgnoreCase(kw)) {
                return i;
            }
        }
        return -1;
    }

    private Action parseNpcAnimation(List<Token> t, boolean stop) throws ParseException {
        int idx = 3;
        Expression anim = null;
        if (!stop) {
            ExprParser.Parsed ap = ExprParser.parseAtom(t, idx);
            anim = ap.expression();
            idx = ap.end();
        }
        if (word(t, idx).equals("on") || word(t, idx).equals("of")) idx++;
        if (word(t, idx).equals("npc")) idx++;
        ExprParser.Parsed idExpr = ExprParser.parseAtom(t, idx);
        idx = idExpr.end();
        Expression speed = null;
        while (idx < t.size()) {
            if (word(t, idx).equals("speed")) {
                ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                speed = sp.expression();
                idx = sp.end();
            } else {
                throw new ParseException("неизвестный параметр npc animation: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.NpcAction(stop ? "stop_anim" : "anim", idExpr.expression(), null, null, null, null, null,
                anim, null, null, null, null, null, speed);
    }

    private Action parseMakeNpc(List<Token> t) throws ParseException {
        ExprParser.Parsed idExpr = ExprParser.parseAtom(t, 2);
        int idx = idExpr.end();
        String verb = word(t, idx);
        if (verb.equals("look") && word(t, idx + 1).equals("at")) {
            idx += 2;
            Target[] atTarget = new Target[1];
            Expression[] atPlace = new Expression[1];
            Expression[] xyz = new Expression[3];
            parsePositionClause(t, idx, atTarget, atPlace, xyz, Set.of());
            return new Effects.NpcAction("look", idExpr.expression(), atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2],
                    null, null, null, null, null, null, null);
        }
        if ((verb.equals("walk") || verb.equals("move")) && word(t, idx + 1).equals("to")) {
            idx += 2;
            Target[] atTarget = new Target[1];
            Expression[] atPlace = new Expression[1];
            Expression[] xyz = new Expression[3];
            idx = parsePositionClause(t, idx, atTarget, atPlace, xyz, Set.of("speed", "with"));
            Expression spd = null;
            if (idx < t.size()) {
                if (word(t, idx).equals("with")) idx++;
                if (word(t, idx).equals("speed")) {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    spd = sp.expression();
                }
            }
            return new Effects.NpcAction("walk", idExpr.expression(), atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2],
                    null, null, null, null, null, null, spd);
        }
        throw new ParseException("нужно: make npc \"id\" look at <цель>  или  make npc \"id\" walk to <x y z> [speed N]");
    }

    private static boolean isPropBoneWord(String w) {
        if (w == null || w.isEmpty()) return false;
        return switch (w.toLowerCase(Locale.ROOT).replace("-", "_")) {
            case "all", "rig", "rigged", "armor", "full", "body_rig", "limbs",
                    "head", "helmet", "hat",
                    "body", "torso", "chest", "back", "spine",
                    "right_arm", "rightarm", "rarm", "r_arm", "arm_r", "right_hand", "mainhand",
                    "left_arm", "leftarm", "larm", "l_arm", "arm_l", "left_hand", "offhand",
                    "right_leg", "rightleg", "rleg", "r_leg", "leg_r", "right_foot", "right_boot",
                    "left_leg", "leftleg", "lleg", "l_leg", "leg_l", "left_foot", "left_boot" -> true;
            default -> false;
        };
    }

    private Action parseAttachProp(List<Token> t) throws ParseException {
        if (t.size() < 5) {
            throw new ParseException("нужно: attach prop \"drone\" model \"gecko:shoulder_drone\" to body of player");
        }
        ExprParser.Parsed slotExpr = ExprParser.parseAtom(t, 2);
        int idx = slotExpr.end();
        boolean itemMode = false;
        if (word(t, idx).equals("item")) {
            itemMode = true;
            idx++;
        } else if (word(t, idx).equals("model")) {
            idx++;
        }
        ExprParser.Parsed mainExpr = ExprParser.parseAtom(t, idx);
        idx = mainExpr.end();

        Expression texExpr = null;
        Expression animExpr = null;
        Expression animFileExpr = null;
        Expression animSpeedExpr = null;
        Expression animModeExpr = null;
        boolean fullBright = false;
        Expression glowTexExpr = null;
        Expression tintExpr = null;
        Expression boneFilterExpr = null;
        Expression rigMapExpr = null;
        String bone = "body";
        boolean boneExplicit = false;
        EntityTarget entTarget = null;
        Expression npcTarget = null;
        Expression ox = null, oy = null, oz = null;
        Expression rx = null, ry = null, rz = null;
        Expression scale = null;

        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "texture", "tex" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); texExpr = p.expression(); idx = p.end(); }
                case "anim_file", "animation_file", "anim_path", "animations" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); animFileExpr = p.expression(); idx = p.end(); }
                case "animation", "anim", "clip" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); animExpr = p.expression(); idx = p.end(); }
                case "anim_speed", "speed" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); animSpeedExpr = p.expression(); idx = p.end(); }
                case "anim_mode", "play_mode" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); animModeExpr = p.expression(); idx = p.end(); }
                case "loop", "once", "hold", "auto" -> { animModeExpr = new Expression.Text(w); idx++; }
                case "glow", "emissive", "fullbright" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        fullBright = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        fullBright = true;
                    }
                }
                case "glow_texture", "glowmask", "glow_tex" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); glowTexExpr = p.expression(); idx = p.end(); }
                case "color", "tint" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); tintExpr = p.expression(); idx = p.end(); }
                case "bones", "bone_filter", "parts", "slice" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); boneFilterExpr = p.expression(); idx = p.end(); }
                case "rigged", "auto_rig", "autorig" -> {
                    bone = com.scriptcraft.script.runtime.PropManager.BONE_ALL;
                    boneExplicit = true;
                    idx++;
                }
                case "map", "rig_map", "rig" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    rigMapExpr = p.expression();
                    if (!boneExplicit) {
                        bone = com.scriptcraft.script.runtime.PropManager.BONE_ALL;
                        boneExplicit = true;
                    }
                    idx = p.end();
                }
                case "to" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("укажите кость (head, body, right_arm, left_arm, right_leg, left_leg, all) или цель после 'to'");
                    String nextW = word(t, idx + 1);
                    if (isPropBoneWord(nextW)) {
                        bone = com.scriptcraft.script.runtime.PropManager.normalizeBone(nextW);
                        boneExplicit = true;
                        idx += 2;
                        if (idx < t.size() && word(t, idx).equals("of")) {
                            idx++;
                            if (word(t, idx).equals("npc")) {
                                ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                                npcTarget = np.expression();
                                idx = np.end();
                            } else {
                                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                                if (ep == null) throw new ParseException("ожидается player или сущность после 'of'");
                                entTarget = ep.target();
                                idx = ep.end();
                            }
                        }
                    } else if (nextW.equals("npc")) {
                        ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 2);
                        npcTarget = np.expression();
                        idx = np.end();
                    } else {
                        TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx + 1);
                        if (ep == null) throw new ParseException("укажите кость (head, body, right_arm, left_arm, right_leg, left_leg, all) или цель после 'to'");
                        entTarget = ep.target();
                        idx = ep.end();
                    }
                }
                case "offset" -> {
                    if (idx + 3 >= t.size()) throw new ParseException("нужно: offset X Y Z");
                    ox = expression(t.get(idx + 1));
                    oy = expression(t.get(idx + 2));
                    oz = expression(t.get(idx + 3));
                    idx += 4;
                }
                case "rotation", "rot" -> {
                    if (idx + 3 >= t.size()) throw new ParseException("нужно: rotation RX RY RZ");
                    rx = expression(t.get(idx + 1));
                    ry = expression(t.get(idx + 2));
                    rz = expression(t.get(idx + 3));
                    idx += 4;
                }
                case "scale" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); scale = p.expression(); idx = p.end(); }
                default -> throw new ParseException("неизвестный параметр attach prop: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.PropAction("attach", slotExpr.expression(), bone, itemMode, mainExpr.expression(),
                texExpr, animExpr, entTarget, npcTarget, ox, oy, oz, rx, ry, rz, scale,
                boneFilterExpr, rigMapExpr, animFileExpr, animSpeedExpr, animModeExpr, fullBright, glowTexExpr, tintExpr);
    }

    private Action parseDetachProp(List<Token> t) throws ParseException {
        ExprParser.Parsed slotExpr = ExprParser.parseAtom(t, 2);
        int idx = slotExpr.end();
        EntityTarget entTarget = null;
        Expression npcTarget = null;
        if (idx < t.size() && (word(t, idx).equals("from") || word(t, idx).equals("of"))) {
            idx++;
            if (word(t, idx).equals("npc")) {
                ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                npcTarget = np.expression();
            } else {
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                if (ep != null) entTarget = ep.target();
            }
        }
        return new Effects.PropAction("detach", slotExpr.expression(), null, false, null, null, null,
                entTarget, npcTarget, null, null, null, null, null, null, null);
    }

    private Action parseClearProps(List<Token> t) throws ParseException {
        int idx = word(t, 1).equals("all") ? 3 : 2;
        EntityTarget entTarget = null;
        Expression npcTarget = null;
        if (idx < t.size() && (word(t, idx).equals("of") || word(t, idx).equals("from"))) {
            idx++;
            if (word(t, idx).equals("npc")) {
                ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                npcTarget = np.expression();
            } else {
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                if (ep != null) entTarget = ep.target();
            }
        }
        return new Effects.PropAction("clear", null, null, false, null, null, null,
                entTarget, npcTarget, null, null, null, null, null, null, null);
    }

    private Action parsePlayCutscene(List<Token> t) throws ParseException {
        int idx = 2;
        if (word(t, 1).equals("camera") && word(t, 2).equals("path")) idx = 3;
        Target target = null;
        Expression points = null;
        Expression atLoc = null;
        Expression atX = null, atY = null, atZ = null;
        Expression atYaw = null, atPitch = null;
        Expression duration = null;
        int ticksPerUnit = 1;
        boolean explicitDuration = false;
        EntityTarget lookEnt = null;
        Expression lookNpc = null;
        Expression lookPlace = null;
        Expression lx = null, ly = null, lz = null;
        boolean lock = true;
        boolean lockLook = true;
        boolean hideHand = true;
        boolean infinite = false;
        boolean loadChunks = true;
        boolean forceCctv = false;
        int viewDistance = 5;
        byte keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE;
        boolean allowInteract = false;
        boolean lockPerspective = true;
        boolean freezeHitbox = false;
        boolean followMode = false;
        EntityTarget followEnt = null;
        Expression followNpc = null;
        Expression orbitDist = null;
        Expression orbitHeight = null;
        Expression orbitShoulder = null;
        boolean orbitRelativeYaw = true;
        boolean orbitClipWalls = true;

        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "of", "to" -> {
                    // Проверяем, не длительность ли это ("for 5 seconds" или "for 5s")
                    if (idx + 2 < t.size() && looksNumericOrVar(t.get(idx + 1)) && isTimeUnitWord(word(t, idx + 2))) {
                        duration = expression(t.get(idx + 1));
                        ticksPerUnit = timeUnitMultiplier(word(t, idx + 2));
                        explicitDuration = true;
                        idx += 3;
                    } else if (idx + 1 < t.size() && looksGluedDurationToken(t.get(idx + 1))) {
                        duration = parseGluedDurationTicks(t.get(idx + 1));
                        ticksPerUnit = 1;
                        explicitDuration = true;
                        idx += 2;
                    } else {
                        TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                        if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                        target = tp.target();
                        idx = tp.end();
                    }
                }
                case "points", "waypoints", "path" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    points = p.expression();
                    idx = p.end();
                }
                case "at" -> {
                    if (idx + 3 < t.size() && looksCoordOrRel(t.get(idx + 1))
                            && looksCoordOrRel(t.get(idx + 2)) && looksCoordOrRel(t.get(idx + 3))) {
                        atX = t.get(idx + 1).value().startsWith("~") ? new Expression.Text(t.get(idx + 1).value()) : expression(t.get(idx + 1));
                        atY = t.get(idx + 2).value().startsWith("~") ? new Expression.Text(t.get(idx + 2).value()) : expression(t.get(idx + 2));
                        atZ = t.get(idx + 3).value().startsWith("~") ? new Expression.Text(t.get(idx + 3).value()) : expression(t.get(idx + 3));
                        idx += 4;
                    } else {
                        ExprParser.Parsed ap = ExprParser.parseAtom(t, idx + 1);
                        atLoc = ap.expression();
                        idx = ap.end();
                    }
                }
                case "yaw" -> {
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, idx + 1);
                    atYaw = yp.expression();
                    idx = yp.end();
                }
                case "pitch" -> {
                    ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                    atPitch = pp.expression();
                    idx = pp.end();
                }
                case "in", "duration" -> {
                    if (idx + 1 < t.size() && looksGluedDurationToken(t.get(idx + 1))) {
                        duration = parseGluedDurationTicks(t.get(idx + 1));
                        ticksPerUnit = 1;
                        explicitDuration = true;
                        idx += 2;
                    } else {
                        ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                        duration = p.expression();
                        ticksPerUnit = 1;
                        explicitDuration = true;
                        idx = p.end();
                        if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                            ticksPerUnit = timeUnitMultiplier(word(t, idx));
                            idx++;
                        }
                    }
                }
                case "infinite", "forever", "until_stop", "until-stop", "static" -> {
                    infinite = true;
                    idx++;
                }
                case "cctv", "remote", "load_chunks", "load-chunks" -> {
                    loadChunks = true;
                    forceCctv = true;
                    idx++;
                }
                case "no_load_chunks", "no-load-chunks" -> {
                    loadChunks = false;
                    forceCctv = false;
                    idx++;
                }
                case "view_distance", "view-distance", "chunk_radius", "chunk-radius", "radius" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("ожидается число чанков (2..8) после " + w);
                    try {
                        viewDistance = Math.max(2, Math.min(8, Integer.parseInt(t.get(idx + 1).value())));
                    } catch (NumberFormatException e) {
                        throw new ParseException("ожидается целое число чанков (2..8) после " + w);
                    }
                    loadChunks = true;
                    forceCctv = true;
                    idx += 2;
                }
                case "lock_keys", "lock-keys", "lock_keyboard", "lock-keyboard" -> {
                    idx++;
                    if (idx < t.size()) {
                        String next = word(t, idx);
                        if (next.equals("strict") || next.equals("all")) {
                            keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_ALL;
                            idx++;
                        } else if (next.equals("false") || next.equals("off") || next.equals("free")) {
                            keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE;
                            idx++;
                        } else if (next.equals("true") || next.equals("on") || next.equals("vanilla")) {
                            keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_VANILLA;
                            idx++;
                        } else {
                            keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_VANILLA;
                        }
                    } else {
                        keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_VANILLA;
                    }
                }
                case "lock_all_keys", "lock-all-keys", "block_keys", "block-keys" -> {
                    keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_ALL;
                    idx++;
                }
                case "free_keys", "free-keys", "unlock_keys", "unlock-keys", "allow_keys", "allow-keys", "allow_keyboard", "allow-keyboard" -> {
                    keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE;
                    idx++;
                }
                case "allow_interact", "allow-interact" -> {
                    allowInteract = true;
                    idx++;
                }
                case "lock_interact", "lock-interact", "no_interact", "no-interact" -> {
                    allowInteract = false;
                    idx++;
                }
                case "lock_f5", "lock-f5", "lock_perspective", "lock-perspective", "no_f5", "no-f5" -> {
                    lockPerspective = true;
                    idx++;
                }
                case "allow_f5", "allow-f5", "free_f5", "free-f5", "unlock_f5", "unlock-f5", "free_perspective", "free-perspective" -> {
                    lockPerspective = false;
                    idx++;
                }
                case "third_person", "third-person", "3rd_person", "thirdperson" -> {
                    followMode = true;
                    orbitRelativeYaw = true;
                    idx++;
                }
                case "follow", "attach", "attached" -> {
                    followMode = true;
                    orbitRelativeYaw = true;
                    idx++;
                    if (idx < t.size() && word(t, idx).equals("npc")) {
                        ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                        followNpc = np.expression();
                        idx = np.end();
                    } else if (idx < t.size() && !isCutsceneOptionWord(word(t, idx))) {
                        TargetParser.ParsedEntity fe = TargetParser.parseEntity(t, idx);
                        if (fe != null) {
                            followEnt = fe.target();
                            idx = fe.end();
                        }
                    }
                }
                case "orbit" -> {
                    followMode = true;
                    orbitRelativeYaw = false;
                    idx++;
                    if (idx < t.size() && word(t, idx).equals("npc")) {
                        ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                        followNpc = np.expression();
                        idx = np.end();
                    } else if (idx < t.size() && !isCutsceneOptionWord(word(t, idx))) {
                        TargetParser.ParsedEntity fe = TargetParser.parseEntity(t, idx);
                        if (fe != null) {
                            followEnt = fe.target();
                            idx = fe.end();
                        }
                    }
                }
                case "distance", "dist", "range" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    orbitDist = dp.expression();
                    idx = dp.end();
                }
                case "height", "y_offset", "y-offset", "offset_y", "offset-y" -> {
                    ExprParser.Parsed hp = ExprParser.parseAtom(t, idx + 1);
                    orbitHeight = hp.expression();
                    idx = hp.end();
                }
                case "shoulder", "side", "offset_x", "offset-x" -> {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    orbitShoulder = sp.expression();
                    idx = sp.end();
                }
                case "world_yaw", "world-yaw", "fixed_yaw", "fixed-yaw", "fixed_angle", "fixed-angle" -> {
                    orbitRelativeYaw = false;
                    idx++;
                }
                case "relative_yaw", "relative-yaw", "follow_yaw", "follow-yaw" -> {
                    orbitRelativeYaw = true;
                    idx++;
                }
                case "no_clip", "no-clip", "noclip", "through_walls", "through-walls" -> {
                    orbitClipWalls = false;
                    idx++;
                }
                case "collide", "clip_walls", "clip-walls" -> {
                    orbitClipWalls = true;
                    idx++;
                }
                case "looking" -> {
                    expectWord(t, idx + 1, "at");
                    idx += 2;
                    if (word(t, idx).equals("npc")) {
                        ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                        lookNpc = np.expression();
                        idx = np.end();
                    } else if (idx + 2 < t.size() && looksCoordOrRel(t.get(idx))
                            && looksCoordOrRel(t.get(idx + 1)) && looksCoordOrRel(t.get(idx + 2))) {
                        lx = t.get(idx).value().startsWith("~") ? new Expression.Text(t.get(idx).value()) : expression(t.get(idx));
                        ly = t.get(idx + 1).value().startsWith("~") ? new Expression.Text(t.get(idx + 1).value()) : expression(t.get(idx + 1));
                        lz = t.get(idx + 2).value().startsWith("~") ? new Expression.Text(t.get(idx + 2).value()) : expression(t.get(idx + 2));
                        idx += 3;
                    } else {
                        TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                        if (ep != null) {
                            lookEnt = ep.target();
                            idx = ep.end();
                        } else {
                            ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                            lookPlace = lp.expression();
                            idx = lp.end();
                        }
                    }
                }
                case "lock", "lock_move" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        lock = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        lock = true;
                    }
                }
                case "unlock", "free_move" -> { lock = false; idx++; }
                case "free" -> { lock = false; lockLook = false; keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE; idx++; }
                case "lock_look", "lock_head" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        lockLook = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        lockLook = true;
                    }
                }
                case "free_look", "free_head", "unlock_look", "unlock_head" -> { lockLook = false; idx++; }
                case "hide_hand" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        hideHand = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        hideHand = true;
                    }
                }
                case "show_hand" -> { hideHand = false; idx++; }
                case "freeze_hitbox", "freeze-hitbox", "fixed_hitbox", "fixed-hitbox",
                        "static_hitbox", "static-hitbox", "lock_hitbox", "lock-hitbox",
                        "immovable", "freeze_body", "freeze-body" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                        freezeHitbox = Boolean.parseBoolean(word(t, idx));
                        idx++;
                    } else {
                        freezeHitbox = true;
                    }
                }
                case "free_hitbox", "free-hitbox", "unlock_hitbox", "unlock-hitbox", "unfreeze_hitbox", "unfreeze-hitbox" -> {
                    freezeHitbox = false;
                    idx++;
                }
                case "hand" -> {
                    idx++;
                    if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false") || word(t, idx).equals("show") || word(t, idx).equals("hide"))) {
                        String hw = word(t, idx);
                        hideHand = hw.equals("false") || hw.equals("hide");
                        idx++;
                    } else {
                        hideHand = false;
                    }
                }
                default -> {
                    if (points == null && atLoc == null && atX == null && t.get(idx).quoted()) {
                        points = new Expression.Text(t.get(idx).value());
                        idx++;
                    } else {
                        throw new ParseException("неизвестный параметр cutscene: '" + t.get(idx).value() + "'");
                    }
                }
            }
        }
        if (points == null && atLoc == null && atX == null && !followMode) {
            throw new ParseException("укажите точки, позицию или режим 3-го лица: play cutscene for player third_person distance 4 yaw 0 pitch 12  или  at {cam1} cctv  или  points \"~0 ~3 ~6; ~5 ~4 ~0\" for 6 seconds");
        }
        if ((atLoc != null || atX != null || followMode) && !explicitDuration) {
            infinite = true;
        }
        return new Effects.CameraCutscene(false, target, points, null, null, atLoc, atX, atY, atZ, atYaw, atPitch,
                duration, ticksPerUnit, lookEnt, lookNpc, lookPlace, lx, ly, lz,
                lock, lockLook, hideHand, infinite, loadChunks, forceCctv, viewDistance, keyLockMode, allowInteract,
                lockPerspective, followMode, followEnt, followNpc, orbitDist, orbitHeight, orbitShoulder,
                orbitRelativeYaw, orbitClipWalls, freezeHitbox);
    }

    private static boolean isCutsceneOptionWord(String w) {
        return switch (w) {
            case "for", "of", "to", "points", "waypoints", "path", "at", "yaw", "pitch", "in", "duration",
                    "infinite", "forever", "until_stop", "until-stop", "static", "cctv", "remote",
                    "load_chunks", "load-chunks", "no_load_chunks", "no-load-chunks", "view_distance", "view-distance",
                    "chunk_radius", "chunk-radius", "radius", "lock_keys", "lock-keys", "lock_keyboard", "lock-keyboard",
                    "lock_all_keys", "lock-all-keys", "block_keys", "block-keys", "free_keys", "free-keys",
                    "unlock_keys", "unlock-keys", "allow_keys", "allow-keys", "allow_keyboard", "allow-keyboard",
                    "allow_interact", "allow-interact", "lock_interact", "lock-interact", "no_interact", "no-interact",
                    "lock_f5", "lock-f5", "lock_perspective", "lock-perspective", "no_f5", "no-f5",
                    "allow_f5", "allow-f5", "free_f5", "free-f5", "unlock_f5", "unlock-f5",
                    "free_perspective", "free-perspective", "third_person", "third-person", "3rd_person", "thirdperson",
                    "follow", "attach", "attached", "orbit", "distance", "dist", "range",
                    "height", "y_offset", "y-offset", "offset_y", "offset-y", "shoulder", "side", "offset_x", "offset-x",
                    "world_yaw", "world-yaw", "fixed_yaw", "fixed-yaw", "fixed_angle", "fixed-angle",
                    "relative_yaw", "relative-yaw", "follow_yaw", "follow-yaw", "no_clip", "no-clip", "noclip",
                    "through_walls", "through-walls", "collide", "clip_walls", "clip-walls", "looking",
                    "lock", "lock_move", "unlock", "free_move", "free", "lock_look", "lock_head",
                    "free_look", "free_head", "unlock_look", "unlock_head", "hide_hand", "show_hand", "hand",
                    "freeze_hitbox", "freeze-hitbox", "fixed_hitbox", "fixed-hitbox", "static_hitbox", "static-hitbox",
                    "lock_hitbox", "lock-hitbox", "immovable", "freeze_body", "freeze-body",
                    "free_hitbox", "free-hitbox", "unlock_hitbox", "unlock-hitbox", "unfreeze_hitbox", "unfreeze-hitbox" -> true;
            default -> false;
        };
    }

    /**
     * Разбирает:
     * - rotate|turn camera [of|for <target>] to|by yaw <Y> [pitch <P>] [distance <D>] [height <H>] [shoulder <S>] [in <N>s]
     * - rotate|turn camera [of|for <target>] [to] look|looking at <entity|npc|loc|x y z> [in <N>s]
     * - set camera orbit|angle|rotation|yaw|pitch|distance [of|for <target>] ... [in <N>s]
     */
    private Action parseRotateCamera(List<Token> t, boolean isSetOrbit) throws ParseException {
        int idx = 2;
        String implicitField = null;
        if (isSetOrbit) {
            String sub = word(t, 2);
            if (sub.equals("yaw") || sub.equals("pitch") || sub.equals("distance")) {
                implicitField = sub;
            }
            idx = 3;
        }
        Target target = null;
        if (idx < t.size() && (word(t, idx).equals("of") || word(t, idx).equals("for"))) {
            TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
            if (tp == null) throw new ParseException("ожидается цель после '" + word(t, idx) + "'");
            target = tp.target();
            idx = tp.end();
        }

        Expression yawExpr = null;
        Expression pitchExpr = null;
        Expression distExpr = null;
        Expression heightExpr = null;
        Expression shoulderExpr = null;
        Expression duration = null;
        int ticksPerUnit = 1;
        boolean relativeDelta = false;
        Boolean relYawFlag = null;
        Boolean clipWallsFlag = null;
        Boolean lockPerspFlag = null;
        EntityTarget lookEnt = null;
        Expression lookNpc = null;
        Expression lookPlace = null;
        Expression lx = null, ly = null, lz = null;

        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("to")) {
                idx++;
                if (implicitField != null && idx < t.size() && !word(t, idx).equals("yaw")
                        && !word(t, idx).equals("pitch") && !word(t, idx).equals("distance")) {
                    ExprParser.Parsed ep = ExprParser.parseAtom(t, idx);
                    switch (implicitField) {
                        case "yaw" -> yawExpr = ep.expression();
                        case "pitch" -> pitchExpr = ep.expression();
                        case "distance" -> distExpr = ep.expression();
                    }
                    implicitField = null;
                    idx = ep.end();
                } else if (idx < t.size() && (word(t, idx).equals("look") || word(t, idx).equals("looking"))) {
                    // handled on next loop iteration
                } else if (idx < t.size() && looksNumericOrVar(t.get(idx)) && !isCutsceneOptionWord(word(t, idx))) {
                    // Сокращение: rotate camera of player to 180 [15] [in 1s]
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, idx);
                    yawExpr = yp.expression();
                    idx = yp.end();
                    if (idx < t.size() && looksNumericOrVar(t.get(idx)) && !isCutsceneOptionWord(word(t, idx))
                            && !looksGluedDurationToken(t.get(idx))) {
                        ExprParser.Parsed pp = ExprParser.parseAtom(t, idx);
                        pitchExpr = pp.expression();
                        idx = pp.end();
                    }
                }
            } else if (w.equals("by")) {
                relativeDelta = true;
                idx++;
                if (idx < t.size() && looksNumericOrVar(t.get(idx)) && !isCutsceneOptionWord(word(t, idx))) {
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, idx);
                    yawExpr = yp.expression();
                    idx = yp.end();
                    if (idx < t.size() && looksNumericOrVar(t.get(idx)) && !isCutsceneOptionWord(word(t, idx))
                            && !looksGluedDurationToken(t.get(idx))) {
                        ExprParser.Parsed pp = ExprParser.parseAtom(t, idx);
                        pitchExpr = pp.expression();
                        idx = pp.end();
                    }
                }
            } else if (w.equals("yaw")) {
                ExprParser.Parsed yp = ExprParser.parseAtom(t, idx + 1);
                yawExpr = yp.expression();
                idx = yp.end();
            } else if (w.equals("pitch")) {
                ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                pitchExpr = pp.expression();
                idx = pp.end();
            } else if (w.equals("distance") || w.equals("dist") || w.equals("range")) {
                ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                distExpr = dp.expression();
                idx = dp.end();
            } else if (w.equals("height") || w.equals("y_offset") || w.equals("y-offset") || w.equals("offset_y")) {
                ExprParser.Parsed hp = ExprParser.parseAtom(t, idx + 1);
                heightExpr = hp.expression();
                idx = hp.end();
            } else if (w.equals("shoulder") || w.equals("side") || w.equals("offset_x")) {
                ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                shoulderExpr = sp.expression();
                idx = sp.end();
            } else if (w.equals("in") || w.equals("for") || w.equals("over") || w.equals("duration")) {
                if (idx + 1 < t.size() && looksGluedDurationToken(t.get(idx + 1))) {
                    duration = parseGluedDurationTicks(t.get(idx + 1));
                    ticksPerUnit = 1;
                    idx += 2;
                } else if (w.equals("for") && target == null && idx + 1 < t.size()
                        && !(looksNumericOrVar(t.get(idx + 1)) && isTimeUnitWord(word(t, idx + 2)))) {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель или время после 'for'");
                    target = tp.target();
                    idx = tp.end();
                } else {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    duration = dp.expression();
                    ticksPerUnit = 1;
                    idx = dp.end();
                    if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                        ticksPerUnit = timeUnitMultiplier(word(t, idx));
                        idx++;
                    }
                }
            } else if ((w.equals("look") || w.equals("looking")) && word(t, idx + 1).equals("at")) {
                idx += 2;
                if (word(t, idx).equals("npc")) {
                    ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                    lookNpc = np.expression();
                    idx = np.end();
                } else if (idx + 2 < t.size() && looksCoordOrRel(t.get(idx))
                        && looksCoordOrRel(t.get(idx + 1)) && looksCoordOrRel(t.get(idx + 2))) {
                    lx = t.get(idx).value().startsWith("~") ? new Expression.Text(t.get(idx).value()) : expression(t.get(idx));
                    ly = t.get(idx + 1).value().startsWith("~") ? new Expression.Text(t.get(idx + 1).value()) : expression(t.get(idx + 1));
                    lz = t.get(idx + 2).value().startsWith("~") ? new Expression.Text(t.get(idx + 2).value()) : expression(t.get(idx + 2));
                    idx += 3;
                } else {
                    TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                    if (ep != null) {
                        lookEnt = ep.target();
                        idx = ep.end();
                    } else {
                        ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                        lookPlace = lp.expression();
                        idx = lp.end();
                    }
                }
            } else if (w.equals("world_yaw") || w.equals("world-yaw") || w.equals("fixed_yaw") || w.equals("fixed-yaw")) {
                relYawFlag = false;
                idx++;
            } else if (w.equals("relative_yaw") || w.equals("relative-yaw") || w.equals("follow_yaw") || w.equals("follow-yaw")) {
                relYawFlag = true;
                idx++;
            } else if (w.equals("no_clip") || w.equals("no-clip") || w.equals("noclip") || w.equals("through_walls")) {
                clipWallsFlag = false;
                idx++;
            } else if (w.equals("collide") || w.equals("clip_walls") || w.equals("clip-walls")) {
                clipWallsFlag = true;
                idx++;
            } else if (w.equals("lock_f5") || w.equals("lock-f5") || w.equals("lock_perspective") || w.equals("lock-perspective")) {
                lockPerspFlag = true;
                idx++;
            } else if (w.equals("allow_f5") || w.equals("allow-f5") || w.equals("free_f5") || w.equals("free-f5")) {
                lockPerspFlag = false;
                idx++;
            } else {
                throw new ParseException("неизвестный параметр rotate/set camera: '" + t.get(idx).value() + "'");
            }
        }
        boolean anyChange = yawExpr != null || pitchExpr != null || distExpr != null || heightExpr != null
                || shoulderExpr != null || relYawFlag != null || clipWallsFlag != null || lockPerspFlag != null
                || lookEnt != null || lookNpc != null || lookPlace != null || lx != null;
        if (!anyChange) {
            throw new ParseException("укажите параметры поворота/орбиты: rotate camera of player to yaw 180 pitch 15 in 1 second");
        }
        return new Effects.CameraRotate(target, yawExpr, pitchExpr, distExpr, heightExpr, shoulderExpr,
                duration, ticksPerUnit, relativeDelta, !isSetOrbit, relYawFlag, clipWallsFlag, lockPerspFlag,
                lookEnt, lookNpc, lookPlace, lx, ly, lz);
    }

    /**
     * Разбирает:
     * - set [camera] perspective [of|for <target>] to first_person|third_person|third_person_back|third_person_front [locked|lock_f5|unlocked]
     * - lock [camera] perspective|f5 [of|for <target>] [to first_person|third_person|third_person_front]
     * - unlock|reset [camera] perspective|f5 [of|for <target>]
     */
    private Action parseCameraPerspective(List<Token> t, String op) throws ParseException {
        int idx = word(t, 1).equals("camera") ? 3 : 2;
        Target target = null;
        if (idx < t.size() && (word(t, idx).equals("of") || word(t, idx).equals("for"))) {
            TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
            if (tp == null) throw new ParseException("ожидается цель после '" + word(t, idx) + "'");
            target = tp.target();
            idx = tp.end();
        }
        if (op.equals("unlock")) {
            return new Effects.CameraPerspective(target, -1, false);
        }
        if (op.equals("reset")) {
            return new Effects.CameraPerspective(target, -2, false);
        }
        int mode = -1; // -1 = keep current (valid for "lock perspective of player")
        boolean lockF5 = op.equals("lock");
        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("to")) {
                idx++;
                continue;
            }
            int parsed = parsePerspectiveModeWord(w);
            if (parsed >= 0) {
                mode = parsed;
                idx++;
            } else if (w.equals("locked") || w.equals("lock") || w.equals("lock_f5") || w.equals("lock-f5") || w.equals("no_f5")) {
                lockF5 = true;
                idx++;
            } else if (w.equals("unlocked") || w.equals("free") || w.equals("allow_f5") || w.equals("free_f5")) {
                lockF5 = false;
                idx++;
            } else {
                throw new ParseException("неизвестный параметр perspective: '" + t.get(idx).value()
                        + "' (ожидается first_person | third_person | third_person_back | third_person_front [locked])");
            }
        }
        if (op.equals("set") && mode < 0) {
            throw new ParseException("укажите перспективу: set perspective of player to first_person | third_person | third_person_front [locked]");
        }
        return new Effects.CameraPerspective(target, mode, lockF5);
    }

    private static int parsePerspectiveModeWord(String w) {
        return switch (w.toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "first_person", "first", "1st", "fp", "fpv", "firstperson" -> 0;
            case "third_person", "third_person_back", "third", "3rd", "tp", "tpv", "back", "thirdperson", "thirdperson_back" -> 1;
            case "third_person_front", "front", "selfie", "tp_front", "3rd_front", "thirdperson_front" -> 2;
            default -> -1;
        };
    }

    private Action parseMoveCamera(List<Token> t) throws ParseException {
        int idx = 2;
        Target target = null;
        if (word(t, idx).equals("of") || word(t, idx).equals("for")) {
            TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
            if (tp == null) throw new ParseException("ожидается цель после '" + word(t, idx) + "'");
            target = tp.target();
            idx = tp.end();
        }
        expectWord(t, idx, "from");
        ExprParser.Parsed fromP = ExprParser.parseAtom(t, idx + 1);
        idx = fromP.end();
        expectWord(t, idx, "to");
        ExprParser.Parsed toP = ExprParser.parseAtom(t, idx + 1);
        idx = toP.end();

        Expression duration = null;
        int ticksPerUnit = 1;
        EntityTarget lookEnt = null;
        Expression lookNpc = null;
        Expression lookPlace = null;
        Expression lx = null, ly = null, lz = null;
        boolean lock = true;
        boolean lockLook = true;
        boolean hideHand = true;
        boolean infinite = false;
        boolean loadChunks = true;
        boolean forceCctv = false;
        int viewDistance = 5;
        byte keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE;
        boolean allowInteract = false;
        boolean lockPerspective = true;
        boolean freezeHitbox = false;

        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("in") || w.equals("for") || w.equals("duration")) {
                if (idx + 1 < t.size() && looksGluedDurationToken(t.get(idx + 1))) {
                    duration = parseGluedDurationTicks(t.get(idx + 1));
                    ticksPerUnit = 1;
                    idx += 2;
                } else {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    duration = dp.expression();
                    ticksPerUnit = 1;
                    idx = dp.end();
                    if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                        ticksPerUnit = timeUnitMultiplier(word(t, idx));
                        idx++;
                    }
                }
            } else if (w.equals("looking") && word(t, idx + 1).equals("at")) {
                idx += 2;
                if (word(t, idx).equals("npc")) {
                    ExprParser.Parsed np = ExprParser.parseAtom(t, idx + 1);
                    lookNpc = np.expression();
                    idx = np.end();
                } else if (idx + 2 < t.size() && looksCoordOrRel(t.get(idx))
                        && looksCoordOrRel(t.get(idx + 1)) && looksCoordOrRel(t.get(idx + 2))) {
                    lx = t.get(idx).value().startsWith("~") ? new Expression.Text(t.get(idx).value()) : expression(t.get(idx));
                    ly = t.get(idx + 1).value().startsWith("~") ? new Expression.Text(t.get(idx + 1).value()) : expression(t.get(idx + 1));
                    lz = t.get(idx + 2).value().startsWith("~") ? new Expression.Text(t.get(idx + 2).value()) : expression(t.get(idx + 2));
                    idx += 3;
                } else {
                    TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                    if (ep != null) { lookEnt = ep.target(); idx = ep.end(); }
                    else { ExprParser.Parsed lp = ExprParser.parseAtom(t, idx); lookPlace = lp.expression(); idx = lp.end(); }
                }
            } else if (w.equals("cctv") || w.equals("remote") || w.equals("load_chunks") || w.equals("load-chunks")) {
                loadChunks = true; forceCctv = true; idx++;
            } else if (w.equals("no_load_chunks") || w.equals("no-load-chunks")) {
                loadChunks = false; forceCctv = false; idx++;
            } else if (w.equals("view_distance") || w.equals("view-distance") || w.equals("chunk_radius") || w.equals("chunk-radius")) {
                if (idx + 1 >= t.size()) throw new ParseException("ожидается число чанков (2..8) после " + w);
                try {
                    viewDistance = Math.max(2, Math.min(8, Integer.parseInt(t.get(idx + 1).value())));
                } catch (NumberFormatException e) {
                    throw new ParseException("ожидается целое число чанков (2..8) после " + w);
                }
                loadChunks = true; forceCctv = true; idx += 2;
            } else if (w.equals("lock_keys") || w.equals("lock-keys") || w.equals("lock_keyboard") || w.equals("lock-keyboard")) {
                idx++;
                if (idx < t.size()) {
                    String next = word(t, idx);
                    if (next.equals("strict") || next.equals("all")) {
                        keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_ALL; idx++;
                    } else if (next.equals("false") || next.equals("off") || next.equals("free")) {
                        keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE; idx++;
                    } else if (next.equals("true") || next.equals("on") || next.equals("vanilla")) {
                        keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_VANILLA; idx++;
                    } else {
                        keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_VANILLA;
                    }
                } else {
                    keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_VANILLA;
                }
            } else if (w.equals("lock_all_keys") || w.equals("lock-all-keys") || w.equals("block_keys") || w.equals("block-keys")) {
                keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_LOCK_ALL; idx++;
            } else if (w.equals("free_keys") || w.equals("free-keys") || w.equals("unlock_keys") || w.equals("unlock-keys") || w.equals("allow_keys") || w.equals("allow-keys") || w.equals("allow_keyboard") || w.equals("allow-keyboard")) {
                keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE; idx++;
            } else if (w.equals("allow_interact") || w.equals("allow-interact")) {
                allowInteract = true; idx++;
            } else if (w.equals("lock_interact") || w.equals("lock-interact") || w.equals("no_interact") || w.equals("no-interact")) {
                allowInteract = false; idx++;
            } else if (w.equals("lock_f5") || w.equals("lock-f5") || w.equals("lock_perspective") || w.equals("lock-perspective") || w.equals("no_f5")) {
                lockPerspective = true; idx++;
            } else if (w.equals("allow_f5") || w.equals("allow-f5") || w.equals("free_f5") || w.equals("free-f5") || w.equals("unlock_f5") || w.equals("free_perspective")) {
                lockPerspective = false; idx++;
            } else if (w.equals("infinite") || w.equals("forever")) {
                infinite = true; idx++;
            } else if (w.equals("lock") || w.equals("lock_move")) {
                idx++;
                if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                    lock = Boolean.parseBoolean(word(t, idx));
                    idx++;
                } else lock = true;
            } else if (w.equals("unlock") || w.equals("free_move")) {
                lock = false; idx++;
            } else if (w.equals("free")) {
                lock = false; lockLook = false; keyLockMode = com.scriptcraft.network.CameraPathPacket.KEYS_FREE; idx++;
            } else if (w.equals("lock_look") || w.equals("lock_head")) {
                idx++;
                if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                    lockLook = Boolean.parseBoolean(word(t, idx));
                    idx++;
                } else lockLook = true;
            } else if (w.equals("free_look") || w.equals("free_head") || w.equals("unlock_look") || w.equals("unlock_head")) {
                lockLook = false; idx++;
            } else if (w.equals("hide_hand")) {
                idx++;
                if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                    hideHand = Boolean.parseBoolean(word(t, idx));
                    idx++;
                } else hideHand = true;
            } else if (w.equals("show_hand")) {
                hideHand = false; idx++;
            } else if (w.equals("freeze_hitbox") || w.equals("freeze-hitbox") || w.equals("fixed_hitbox") || w.equals("fixed-hitbox")
                    || w.equals("static_hitbox") || w.equals("static-hitbox") || w.equals("lock_hitbox") || w.equals("lock-hitbox")
                    || w.equals("immovable") || w.equals("freeze_body") || w.equals("freeze-body")) {
                idx++;
                if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false"))) {
                    freezeHitbox = Boolean.parseBoolean(word(t, idx));
                    idx++;
                } else freezeHitbox = true;
            } else if (w.equals("free_hitbox") || w.equals("free-hitbox") || w.equals("unlock_hitbox") || w.equals("unlock-hitbox")
                    || w.equals("unfreeze_hitbox") || w.equals("unfreeze-hitbox")) {
                freezeHitbox = false; idx++;
            } else if (w.equals("hand")) {
                idx++;
                if (idx < t.size() && (word(t, idx).equals("true") || word(t, idx).equals("false") || word(t, idx).equals("show") || word(t, idx).equals("hide"))) {
                    String hw = word(t, idx);
                    hideHand = hw.equals("false") || hw.equals("hide");
                    idx++;
                } else hideHand = false;
            } else {
                throw new ParseException("неизвестный параметр move camera: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.CameraCutscene(false, target, null, fromP.expression(), toP.expression(),
                null, null, null, null, null, null, duration, ticksPerUnit,
                lookEnt, lookNpc, lookPlace, lx, ly, lz,
                lock, lockLook, hideHand, infinite, loadChunks, forceCctv, viewDistance, keyLockMode, allowInteract,
                lockPerspective, false, null, null, null, null, null, true, true, freezeHitbox);
    }

    private static boolean looksGluedDurationToken(Token tok) {
        if (tok == null || tok.quoted()) return false;
        String s = tok.value().toLowerCase(Locale.ROOT);
        if (s.length() < 2 || !Character.isDigit(s.charAt(0))) return false;
        return s.endsWith("ms") || s.endsWith("ticks") || s.endsWith("tick") || s.endsWith("seconds")
                || s.endsWith("second") || s.endsWith("secs") || s.endsWith("sec") || s.endsWith("s") || s.endsWith("t");
    }

    private static Expression parseGluedDurationTicks(Token tok) throws ParseException {
        String s = tok.value().toLowerCase(Locale.ROOT);
        double mult = 1.0;
        String numPart = s;
        if (s.endsWith("ms")) { numPart = s.substring(0, s.length() - 2); mult = 0.02; }
        else if (s.endsWith("ticks")) { numPart = s.substring(0, s.length() - 5); mult = 1.0; }
        else if (s.endsWith("tick")) { numPart = s.substring(0, s.length() - 4); mult = 1.0; }
        else if (s.endsWith("t")) { numPart = s.substring(0, s.length() - 1); mult = 1.0; }
        else if (s.endsWith("seconds")) { numPart = s.substring(0, s.length() - 7); mult = 20.0; }
        else if (s.endsWith("second")) { numPart = s.substring(0, s.length() - 6); mult = 20.0; }
        else if (s.endsWith("secs")) { numPart = s.substring(0, s.length() - 4); mult = 20.0; }
        else if (s.endsWith("sec")) { numPart = s.substring(0, s.length() - 3); mult = 20.0; }
        else if (s.endsWith("s")) { numPart = s.substring(0, s.length() - 1); mult = 20.0; }
        try {
            double v = Double.parseDouble(numPart) * mult;
            return new Expression.Literal(Math.max(1.0, (double) Math.round(v)));
        } catch (NumberFormatException e) {
            throw new ParseException("некорректная длительность: '" + tok.value() + "'");
        }
    }

    // ------------------------------------------------------------------ HUD & Overlays 1.1.0

    private Action parseAnimateHud(List<Token> t) throws ParseException {
        int idx = 2;
        boolean groupMode = false;
        if (word(t, idx).equals("group")) {
            groupMode = true;
            idx++;
        } else if (word(t, idx).equals("element")) {
            idx++;
        }
        if (idx >= t.size()) {
            throw new ParseException("нужно: animate hud \"<id>\" [for <цель>] [to <X> <Y>] [alpha <0..1>] [scale <S>] [in <N> ticks]");
        }
        ExprParser.Parsed idP = ExprParser.parseAtom(t, idx);
        idx = idP.end();

        Target target = new Target.Self();
        Expression xExpr = null, yExpr = null, alphaExpr = null, scaleExpr = null, rotExpr = null, ticksExpr = null;
        String easing = "ease_out";

        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "of" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "to" -> {
                    ExprParser.Parsed px = ExprParser.parseAtom(t, idx + 1);
                    ExprParser.Parsed py = ExprParser.parseAtom(t, px.end());
                    xExpr = px.expression();
                    yExpr = py.expression();
                    idx = py.end();
                }
                case "alpha", "opacity" -> {
                    ExprParser.Parsed pa = ExprParser.parseAtom(t, idx + 1);
                    alphaExpr = pa.expression();
                    idx = pa.end();
                }
                case "scale" -> {
                    ExprParser.Parsed ps = ExprParser.parseAtom(t, idx + 1);
                    scaleExpr = ps.expression();
                    idx = ps.end();
                }
                case "rotate", "rotation" -> {
                    ExprParser.Parsed pr = ExprParser.parseAtom(t, idx + 1);
                    rotExpr = pr.expression();
                    idx = pr.end();
                }
                case "in", "over", "duration" -> {
                    ExprParser.Parsed pt = ExprParser.parseAtom(t, idx + 1);
                    ticksExpr = pt.expression();
                    idx = pt.end();
                    if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                        int mul = timeUnitMultiplier(word(t, idx));
                        if (mul != 1) {
                            ticksExpr = new Expression.MathBinary(ticksExpr, "*", new Expression.Literal((double) mul));
                        }
                        idx++;
                    }
                }
                case "linear", "ease_out", "ease-out", "ease_in", "ease-in", "ease_in_out", "ease-in-out", "bounce" -> {
                    easing = w.replace('-', '_');
                    idx++;
                }
                default -> throw new ParseException("неизвестный параметр animate hud: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.AnimateHud(
                target, groupMode, idP.expression(), xExpr, yExpr, alphaExpr, scaleExpr, rotExpr, ticksExpr, easing);
    }

    private Action parseSetWaypoint(List<Token> t) throws ParseException {
        if (t.size() < 5) {
            throw new ParseException("нужно: set waypoint \"<id>\" [for <цель>] at <X Y Z | цель | локация> [text \"...\"] [line \"...\"] [icon \"...\"] [icon_size WxH] [font \"...\"] [font_size N] [scale S] [color #HEX] [bg #HEX|none] [persistent]");
        }
        ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
        int idx = idP.end();
        Target target = new Target.Self();
        Target[] atTarget = new Target[1];
        Expression[] atPlace = new Expression[1];
        Expression[] xyz = new Expression[3];
        Expression labelExpr = null;
        List<Expression> extraLines = new ArrayList<>();
        Expression iconExpr = null;
        Expression maxDistExpr = null;
        Expression minDistExpr = null;
        Expression fadeDistExpr = null;
        Expression nearFadeExpr = null;
        Expression distFormatExpr = null;
        Expression fontExpr = null;
        int color = 0xFFFFD166;
        int beamColor = 0;
        int iconW = 14, iconH = 14, iconColor = 0;
        int fontSize = 0;
        float textScale = 1.0f;
        int lineSpacing = 2;
        byte align = 1; // center
        boolean shadow = true;
        boolean showDistance = false;
        int bgColor = com.scriptcraft.hud.HudOp.Waypoint.DEFAULT_BG;
        int borderColor = 0;
        int radius = 3;
        int pad = 3;
        int textOffsetX = 0, textOffsetY = 0;
        boolean clampEdge = true;
        boolean distScale = false;
        String anim = "";
        String textAnim = "";
        float animSpeed = 1.0f;
        float animStrength = 1.0f;
        boolean textAnimLoop = true;
        boolean beam = false;
        boolean persistent = false;

        Set<String> wpOpts = Set.of(
                "for", "to", "text", "label", "named", "name", "line", "subtext", "lines",
                "icon", "icon_size", "icon-size", "size", "icon_color", "icon-color",
                "font", "font_size", "font-size", "text_size", "text-size",
                "scale", "text_scale", "text-scale", "line_spacing", "line-spacing", "spacing",
                "align", "shadow", "no_shadow", "no-shadow", "show_distance", "show-distance", "no_distance", "no-distance",
                "color", "bg", "background", "border", "radius", "pad", "padding",
                "offset", "text_offset", "text-offset",
                "max_distance", "max-distance", "distance", "min_distance", "min-distance",
                "fade_distance", "fade-distance", "fade", "near_fade", "near-fade", "approach_fade", "approach-fade",
                "distance_text", "distance-text", "distance_format", "distance-format",
                "distance_scale", "distance-scale",
                "anim", "animation", "text_anim", "text-anim",
                "anim_speed", "anim-speed", "text_anim_speed", "text-anim-speed",
                "anim_strength", "anim-strength", "anim_amp", "anim-amp", "anim_power",
                "text_anim_loop", "text-anim-loop", "no_text_anim_loop", "no-text-anim-loop",
                "beam", "beacon", "no_beam", "no-beam", "beam_color", "beam-color",
                "clamp_edge", "clamp-edge", "no_clamp", "no-clamp",
                "persistent", "save", "keep", "permanent", "keep_on_rejoin", "keep-on-rejoin", "with"
        );

        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "with" -> idx++;
                case "for", "to" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "at" -> {
                    idx = parsePositionClause(t, idx + 1, atTarget, atPlace, xyz, wpOpts);
                }
                case "text", "label", "named", "name" -> {
                    ExprParser.Parsed lp = ExprParser.parseAtom(t, idx + 1);
                    labelExpr = lp.expression();
                    idx = lp.end();
                }
                case "line", "subtext" -> {
                    ExprParser.Parsed lp = ExprParser.parseAtom(t, idx + 1);
                    extraLines.add(lp.expression());
                    idx = lp.end();
                }
                case "lines" -> {
                    idx++;
                    while (idx < t.size() && (t.get(idx).quoted() || !wpOpts.contains(word(t, idx)))) {
                        ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                        extraLines.add(lp.expression());
                        idx = lp.end();
                    }
                }
                case "icon" -> {
                    ExprParser.Parsed ip = ExprParser.parseAtom(t, idx + 1);
                    iconExpr = ip.expression();
                    idx = ip.end();
                }
                case "icon_size", "icon-size", "size" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: icon_size <W>x<H> или icon_size <N>");
                    String sv = t.get(idx + 1).value();
                    Matcher sm = SIZE.matcher(sv);
                    if (sm.matches()) {
                        iconW = Math.max(4, Math.min(256, Integer.parseInt(sm.group(1))));
                        iconH = Math.max(4, Math.min(256, Integer.parseInt(sm.group(2))));
                        idx += 2;
                    } else {
                        int n = Math.max(4, Math.min(256, (int) Math.round(parseDouble(sv))));
                        iconW = n;
                        iconH = n;
                        idx += 2;
                    }
                }
                case "icon_color", "icon-color" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: icon_color #RRGGBB");
                    iconColor = parseColor(t.get(idx + 1).value());
                    idx += 2;
                }
                case "font" -> {
                    ExprParser.Parsed fp = ExprParser.parseAtom(t, idx + 1);
                    fontExpr = fp.expression();
                    idx = fp.end();
                }
                case "font_size", "font-size", "text_size", "text-size" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: font_size <6..48>");
                    fontSize = Math.max(6, Math.min(48, (int) Math.round(parseDouble(t.get(idx + 1).value()))));
                    idx += 2;
                }
                case "scale", "text_scale", "text-scale" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: scale <0.25..4.0>");
                    textScale = (float) Math.max(0.25, Math.min(4.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "line_spacing", "line-spacing", "spacing" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: line_spacing <0..24>");
                    lineSpacing = Math.max(0, Math.min(24, (int) Math.round(parseDouble(t.get(idx + 1).value()))));
                    idx += 2;
                }
                case "align" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: align left|center|right");
                    String al = word(t, idx + 1);
                    align = switch (al) {
                        case "left", "l" -> (byte) 0;
                        case "right", "r" -> (byte) 2;
                        default -> (byte) 1;
                    };
                    idx += 2;
                }
                case "shadow" -> { shadow = true; idx++; }
                case "no_shadow", "no-shadow" -> { shadow = false; idx++; }
                case "show_distance", "show-distance" -> { showDistance = true; idx++; }
                case "no_distance", "no-distance" -> { showDistance = false; idx++; }
                case "color" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: color #RRGGBB");
                    color = parseColor(t.get(idx + 1).value());
                    idx += 2;
                }
                case "bg", "background" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: bg <#AARRGGBB | none>");
                    String bv = word(t, idx + 1);
                    if (bv.equals("none") || bv.equals("transparent") || bv.equals("off")) {
                        bgColor = 0;
                    } else {
                        bgColor = parseColor(t.get(idx + 1).value());
                    }
                    idx += 2;
                }
                case "border" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: border <#AARRGGBB | none>");
                    String bv = word(t, idx + 1);
                    borderColor = (bv.equals("none") || bv.equals("off")) ? 0 : parseColor(t.get(idx + 1).value());
                    idx += 2;
                }
                case "radius" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: radius <0..16>");
                    radius = Math.max(0, Math.min(16, (int) Math.round(parseDouble(t.get(idx + 1).value()))));
                    idx += 2;
                }
                case "pad", "padding" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: pad <0..16>");
                    pad = Math.max(0, Math.min(16, (int) Math.round(parseDouble(t.get(idx + 1).value()))));
                    idx += 2;
                }
                case "offset", "text_offset", "text-offset" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: offset <X> <Y> или text_offset <Y>");
                    if (idx + 2 < t.size() && !t.get(idx + 2).quoted() && !wpOpts.contains(word(t, idx + 2))
                            && t.get(idx + 2).value().matches("-?\\d+(?:\\.\\d+)?")) {
                        textOffsetX = (int) Math.round(parseDouble(t.get(idx + 1).value()));
                        textOffsetY = (int) Math.round(parseDouble(t.get(idx + 2).value()));
                        idx += 3;
                    } else {
                        textOffsetY = (int) Math.round(parseDouble(t.get(idx + 1).value()));
                        idx += 2;
                    }
                }
                case "max_distance", "max-distance", "distance" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    maxDistExpr = dp.expression();
                    idx = dp.end();
                }
                case "min_distance", "min-distance" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    minDistExpr = dp.expression();
                    idx = dp.end();
                }
                case "fade_distance", "fade-distance", "fade" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    fadeDistExpr = dp.expression();
                    idx = dp.end();
                }
                case "near_fade", "near-fade", "approach_fade", "approach-fade" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    nearFadeExpr = dp.expression();
                    idx = dp.end();
                }
                case "distance_text", "distance-text", "distance_format", "distance-format" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    distFormatExpr = dp.expression();
                    showDistance = true;
                    idx = dp.end();
                }
                case "distance_scale", "distance-scale" -> {
                    distScale = true;
                    idx++;
                }
                case "anim", "animation" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim bob|float|pulse|bounce|spin|shake|heartbeat|glow|neon_border|shimmer|scanline|none");
                    String av = word(t, idx + 1);
                    anim = switch (av) {
                        case "none", "off" -> "";
                        case "neon", "rainbow_border" -> "neon_border";
                        case "alert", "jitter" -> "shake";
                        case "shine", "glint" -> "shimmer";
                        case "holo", "scan" -> "scanline";
                        default -> av;
                    };
                    idx += 2;
                }
                case "text_anim", "text-anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars|none");
                    String tav = word(t, idx + 1);
                    textAnim = (tav.equals("none") || tav.equals("off")) ? "" : tav;
                    idx += 2;
                }
                case "anim_speed", "anim-speed", "text_anim_speed", "text-anim-speed" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_speed <0.1..5.0>");
                    animSpeed = (float) Math.max(0.1, Math.min(5.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "anim_strength", "anim-strength", "anim_amp", "anim-amp", "anim_power" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_strength <0.1..3.0>");
                    animStrength = (float) Math.max(0.1, Math.min(3.0, parseDouble(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "text_anim_loop", "text-anim-loop" -> {
                    textAnimLoop = true;
                    idx++;
                }
                case "no_text_anim_loop", "no-text-anim-loop" -> {
                    textAnimLoop = false;
                    idx++;
                }
                case "beam", "beacon" -> {
                    if (idx + 1 < t.size() && !t.get(idx + 1).quoted()
                            && ("true".equals(word(t, idx + 1)) || "false".equals(word(t, idx + 1)))) {
                        beam = "true".equals(word(t, idx + 1));
                        idx += 2;
                    } else {
                        beam = true;
                        idx++;
                    }
                }
                case "no_beam", "no-beam" -> {
                    beam = false;
                    idx++;
                }
                case "beam_color", "beam-color" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: beam_color #RRGGBB");
                    String bv = word(t, idx + 1);
                    if (bv.equals("none") || bv.equals("off")) {
                        beamColor = 0;
                    } else {
                        beamColor = parseColor(t.get(idx + 1).value());
                        beam = true;
                    }
                    idx += 2;
                }
                case "clamp_edge", "clamp-edge" -> {
                    clampEdge = true;
                    idx++;
                }
                case "no_clamp", "no-clamp" -> {
                    clampEdge = false;
                    idx++;
                }
                case "persistent", "save", "keep", "permanent", "keep_on_rejoin", "keep-on-rejoin" -> {
                    persistent = true;
                    idx++;
                }
                default -> throw new ParseException("неизвестный параметр set waypoint: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.SetWaypoint(
                target, idP.expression(), atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2],
                labelExpr, List.copyOf(extraLines), iconExpr, color, clampEdge, maxDistExpr,
                iconW, iconH, iconColor,
                fontExpr, fontSize, textScale, lineSpacing, align,
                shadow, showDistance,
                bgColor, borderColor, radius, pad,
                textOffsetX, textOffsetY,
                minDistExpr, fadeDistExpr, distScale,
                anim, beam, persistent,
                beamColor, nearFadeExpr, distFormatExpr,
                textAnim, animSpeed, animStrength, textAnimLoop);
    }

    private Action parseRemoveWaypoint(List<Token> t, boolean clearAll) throws ParseException {
        Target target = new Target.Self();
        Expression idExpr = null;
        int idx;
        if (clearAll) {
            idx = word(t, 1).equals("all") ? 3 : 2;
        } else {
            ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
            idExpr = idP.expression();
            idx = idP.end();
        }
        if (idx < t.size() && (word(t, idx).equals("for") || word(t, idx).equals("from") || word(t, idx).equals("of"))) {
            TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
            if (tp != null) target = tp.target();
        }
        return new com.scriptcraft.script.runtime.HudActions.RemoveWaypoint(target, clearAll ? null : idExpr);
    }

    private Action parseVignette(List<Token> t, boolean clear) throws ParseException {
        Target target = new Target.Self();
        int idx = word(t, 0).equals("vignette") ? 1 : 2;
        if (clear) {
            if (idx < t.size() && (word(t, idx).equals("for") || word(t, idx).equals("from") || word(t, idx).equals("of"))) {
                TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                if (tp != null) target = tp.target();
            }
            return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                    target, "clear_vignette", 0, null, 0f, null, 0, null, 0f, null, null, "");
        }
        int color = 0x99DC2626;
        Expression intensityExpr = null;
        Expression pulseExpr = null;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "to", "of" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "color" -> {
                    color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "intensity", "alpha", "opacity" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    intensityExpr = p.expression();
                    idx = p.end();
                }
                case "pulse", "speed" -> {
                    ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                    pulseExpr = p.expression();
                    idx = p.end();
                }
                default -> {
                    if (t.get(idx).value().startsWith("#")) {
                        color = parseColor(t.get(idx).value());
                        idx++;
                    } else {
                        throw new ParseException("неизвестный параметр vignette: '" + t.get(idx).value() + "'");
                    }
                }
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                target, "vignette", color, intensityExpr, 1.0f, null, 0, pulseExpr, 0f, null, null, "");
    }

    private Action parseFlashScreen(List<Token> t) throws ParseException {
        Target target = new Target.Self();
        int color = 0xCCFFFFFF;
        Expression ticksExpr = null;
        int idx = 2;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "to", "of" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "color" -> {
                    color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "in", "duration" -> {
                    ExprParser.Parsed pt = ExprParser.parseAtom(t, idx + 1);
                    ticksExpr = pt.expression();
                    idx = pt.end();
                    if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                        int mul = timeUnitMultiplier(word(t, idx));
                        if (mul != 1) ticksExpr = new Expression.MathBinary(ticksExpr, "*", new Expression.Literal((double) mul));
                        idx++;
                    }
                }
                default -> {
                    if (t.get(idx).value().startsWith("#")) {
                        color = parseColor(t.get(idx).value());
                        idx++;
                    } else {
                        throw new ParseException("неизвестный параметр flash screen: '" + t.get(idx).value() + "'");
                    }
                }
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                target, "flash", color, null, 1f, ticksExpr, 10, null, 0f, null, null, "");
    }

    private Action parseShakeHud(List<Token> t) throws ParseException {
        Target target = new Target.Self();
        Expression intensityExpr = null;
        Expression ticksExpr = null;
        int idx = 2;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "to", "of" -> {
                    if (idx + 1 < t.size() && looksNumericOrVar(t.get(idx + 1))) {
                        ExprParser.Parsed pt = ExprParser.parseAtom(t, idx + 1);
                        ticksExpr = pt.expression();
                        idx = pt.end();
                        if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                            int mul = timeUnitMultiplier(word(t, idx));
                            if (mul != 1) ticksExpr = new Expression.MathBinary(ticksExpr, "*", new Expression.Literal((double) mul));
                            idx++;
                        }
                    } else {
                        TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                        if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                        target = tp.target();
                        idx = tp.end();
                    }
                }
                case "intensity", "strength", "power", "amount" -> {
                    ExprParser.Parsed pi = ExprParser.parseAtom(t, idx + 1);
                    intensityExpr = pi.expression();
                    idx = pi.end();
                }
                case "in", "duration" -> {
                    ExprParser.Parsed pt = ExprParser.parseAtom(t, idx + 1);
                    ticksExpr = pt.expression();
                    idx = pt.end();
                    if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                        int mul = timeUnitMultiplier(word(t, idx));
                        if (mul != 1) ticksExpr = new Expression.MathBinary(ticksExpr, "*", new Expression.Literal((double) mul));
                        idx++;
                    }
                }
                default -> throw new ParseException("неизвестный параметр shake hud: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                target, "shake", 0, intensityExpr, 4.0f, ticksExpr, 8, null, 0f, null, null, "");
    }

    private Action parseHitmarker(List<Token> t) throws ParseException {
        Target target = new Target.Self();
        int color = 0xFFFFFFFF;
        String style = "normal";
        Expression ticksExpr = null;
        int idx = word(t, 0).equals("hitmarker") ? 1 : 2;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "to", "of" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "color" -> {
                    color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "crit", "critical", "head", "headshot" -> {
                    style = "crit";
                    idx++;
                }
                case "in", "duration" -> {
                    ExprParser.Parsed pt = ExprParser.parseAtom(t, idx + 1);
                    ticksExpr = pt.expression();
                    idx = pt.end();
                    if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                        int mul = timeUnitMultiplier(word(t, idx));
                        if (mul != 1) ticksExpr = new Expression.MathBinary(ticksExpr, "*", new Expression.Literal((double) mul));
                        idx++;
                    }
                }
                default -> {
                    if (t.get(idx).value().startsWith("#")) {
                        color = parseColor(t.get(idx).value());
                        idx++;
                    } else {
                        throw new ParseException("неизвестный параметр hitmarker: '" + t.get(idx).value() + "'");
                    }
                }
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                target, "hitmarker", color, null, 1f, ticksExpr, 7, null, 0f, null, null, style);
    }

    private Action parseDamageIndicator(List<Token> t) throws ParseException {
        Target target = new Target.Self();
        Target srcTarget = null;
        Expression srcPlace = null;
        Expression angleExpr = null;
        Expression ticksExpr = null;
        int color = 0xDDFF3333;
        int idx = 3;
        Set<String> dmOpts = Set.of("for", "to", "color", "in", "duration", "angle");
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "to" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "from" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    String after = tp == null ? "" : word(t, tp.end());
                    if (tp != null && (tp.end() == t.size() || dmOpts.contains(after))) {
                        srcTarget = tp.target();
                        idx = tp.end();
                    } else {
                        ExprParser.Parsed ep = ExprParser.parseAtom(t, idx + 1);
                        srcPlace = ep.expression();
                        idx = ep.end();
                    }
                }
                case "angle" -> {
                    ExprParser.Parsed ap = ExprParser.parseAtom(t, idx + 1);
                    angleExpr = ap.expression();
                    idx = ap.end();
                }
                case "color" -> {
                    color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "in", "duration" -> {
                    ExprParser.Parsed pt = ExprParser.parseAtom(t, idx + 1);
                    ticksExpr = pt.expression();
                    idx = pt.end();
                    if (idx < t.size() && isTimeUnitWord(word(t, idx))) {
                        int mul = timeUnitMultiplier(word(t, idx));
                        if (mul != 1) ticksExpr = new Expression.MathBinary(ticksExpr, "*", new Expression.Literal((double) mul));
                        idx++;
                    }
                }
                default -> throw new ParseException("неизвестный параметр show damage indicator: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                target, "damage_arc", color, null, 1f, ticksExpr, 18, angleExpr, 0f, srcTarget, srcPlace, "");
    }

    private Action parseCrosshair(List<Token> t, boolean reset) throws ParseException {
        Target target = new Target.Self();
        int idx = 2;
        if (reset) {
            if (idx < t.size() && (word(t, idx).equals("for") || word(t, idx).equals("of"))) {
                TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                if (tp != null) target = tp.target();
            }
            return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                    target, "reset_crosshair", 0, null, 0f, null, 0, null, 0f, null, null, "");
        }
        String style = "cross";
        int color = 0xEEFFFFFF;
        Expression sizeExpr = null;
        Expression gapExpr = null;
        boolean dynamic = true;
        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "for", "to", "of" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                    target = tp.target();
                    idx = tp.end();
                }
                case "style" -> {
                    style = idx + 1 < t.size() ? t.get(idx + 1).value().toLowerCase(Locale.ROOT) : "cross";
                    idx += 2;
                }
                case "cross", "dot", "circle", "tactical", "off", "none" -> {
                    style = w;
                    idx++;
                }
                case "color" -> {
                    color = parseColor(idx + 1 < t.size() ? t.get(idx + 1).value() : "");
                    idx += 2;
                }
                case "size" -> {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    sizeExpr = sp.expression();
                    idx = sp.end();
                }
                case "gap" -> {
                    ExprParser.Parsed gp = ExprParser.parseAtom(t, idx + 1);
                    gapExpr = gp.expression();
                    idx = gp.end();
                }
                case "dynamic" -> {
                    dynamic = true;
                    idx++;
                }
                case "static", "fixed" -> {
                    dynamic = false;
                    idx++;
                }
                default -> throw new ParseException("неизвестный параметр set crosshair: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.HudActions.TriggerOverlayFx(
                target, "crosshair", color, sizeExpr, 5f, null, dynamic ? 1 : 0, gapExpr, 3f, null, null, style);
    }

    private Action parseStopCutscene(List<Token> t) throws ParseException {
        Target target = null;
        if (t.size() > 2 && (word(t, 2).equals("of") || word(t, 2).equals("for"))) {
            TargetParser.Parsed tp = TargetParser.parse(t, 3);
            if (tp != null) target = tp.target();
        }
        return new Effects.CameraCutscene(true, target, null, null, null, null, null, null, null, null, null,
                null, 1, null, null, null, null, null, null,
                false, false, false, false, false, false, 0,
                com.scriptcraft.network.CameraPathPacket.KEYS_FREE, false);
    }

    private static boolean looksCoordOrRel(Token tok) {
        if (tok.quoted()) return false;
        if (tok.value().startsWith("~")) return true;
        return looksNumericOrVar(tok);
    }

    private static boolean isTimeUnitWord(String w) {
        return switch (w) {
            case "t", "tick", "ticks", "s", "sec", "secs", "second", "seconds" -> true;
            default -> false;
        };
    }

    private static int timeUnitMultiplier(String w) {
        return switch (w) {
            case "s", "sec", "secs", "second", "seconds" -> 20;
            default -> 1;
        };
    }

    private static final List<String> TOP_LEVEL_KEYWORDS = List.of(
            "on", "command", "define", "every", "function", "options", "namespace", "tab", "modid"
    );
    private static final List<String> ANCHOR_NAMES = List.of(
            "top_left", "top", "top_right", "left", "center", "right", "bottom_left", "bottom", "bottom_right"
    );
    private static final List<String> COMMON_ACTION_VERBS = List.of(
            "send", "broadcast", "message", "set", "add", "remove", "delete", "clear", "reset",
            "give", "take", "drop", "equip", "heal", "feed", "kill", "damage", "hurt",
            "teleport", "tp", "push", "launch", "ignite", "extinguish", "strike", "explode",
            "play", "stop", "pause", "spawn", "summon", "despawn",
            "open", "close", "create", "update", "show", "hide", "animate", "move",
            "apply", "attach", "detach", "bind", "unbind", "sit", "unsit", "mount", "dismount",
            "leash", "unleash", "cancel", "uncancel", "wait", "execute", "run", "make", "call",
            "return", "break", "continue", "kick", "ban", "unban", "op", "deop", "log",
            "allow", "deny", "enable", "disable", "toggle", "replace", "fill", "clone", "copy", "paste"
    );

    static String shortSnippet(@Nullable String raw) {
        if (raw == null) return "";
        String s = raw.strip().replace('\t', ' ');
        return s.length() <= 64 ? s : s.substring(0, 61) + "...";
    }

    @Nullable
    static String suggestClosest(@Nullable String input, java.util.Collection<String> candidates) {
        if (input == null || input.isBlank() || candidates == null || candidates.isEmpty()) return null;
        String needle = input.strip().toLowerCase(Locale.ROOT);
        if (needle.length() < 2) return null;
        int maxDist = needle.length() <= 4 ? 1 : (needle.length() <= 8 ? 2 : 3);
        String best = null;
        int bestDist = maxDist + 1;
        for (String c : candidates) {
            if (c == null || c.isEmpty()) continue;
            String cand = c.toLowerCase(Locale.ROOT);
            if (Math.abs(cand.length() - needle.length()) > maxDist) continue;
            int d = levenshtein(needle, cand);
            if (d > 0 && d < bestDist) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    private static int levenshtein(String a, String b) {
        int m = a.length(), n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }

    private void error(Line line, String en, String ru) {
        errors.add(currentFile + ":" + line.number() + ": " + com.scriptcraft.lang.Phrase.pick(en, ru));
    }

    private void error(Line line, String message) {
        errors.add(currentFile + ":" + line.number() + ": " + com.scriptcraft.lang.Phrase.localize(message));
    }

    // ------------------------------------------------------------------ v1.2.6: Рецепты, 3D-экраны, Raycast, Транспорт, Scale/Hitbox, Миры/Схематики, Блочные данные

    private void parseDefineRecipe(Line headerLine, String raw, List<Line> body) {
        String ns = currentNamespace;
        String path = raw;
        int colon = raw.indexOf(':');
        if (colon >= 0) {
            ns = raw.substring(0, colon).strip();
            path = raw.substring(colon + 1).strip();
            String problem = namespaceProblem(ns);
            if (problem != null) {
                error(headerLine, problem);
                return;
            }
        }
        if (!ID.matcher(path).matches()) {
            error(headerLine, "некорректный id рецепта '" + path + "' (только строчные a-z, 0-9, _ . -)");
            return;
        }
        String id = ns + ":" + path;
        if (recipes.containsKey(id)) {
            error(headerLine, "рецепт '" + id + "' уже объявлен");
            return;
        }
        Map<String, String> rawProps = new LinkedHashMap<>();
        for (Line line : body) {
            int cIdx = line.text().indexOf(':');
            if (cIdx <= 0) {
                error(line, "ожидается 'ключ: значение'");
                continue;
            }
            String k = line.text().substring(0, cIdx).strip();
            String v = line.text().substring(cIdx + 1).strip();
            if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"") && !v.substring(1, v.length() - 1).contains("\"")) {
                v = v.substring(1, v.length() - 1);
            }
            rawProps.put(k, v);
        }
        Map<String, String> props = new LinkedHashMap<>();
        rawProps.forEach((k, v) -> props.put(k.toLowerCase(Locale.ROOT), v));

        try {
            String resultRaw = props.getOrDefault("result", props.getOrDefault("output", props.getOrDefault("item", "")));
            int resultCount = Math.max(1, (int) floatProp(props, "count", floatProp(props, "amount", 1f)));
            String resultItem = resultRaw.strip();
            if (resultItem.matches("\\d+\\s+.+")) {
                String[] sp = resultItem.split("\\s+", 2);
                resultCount = Integer.parseInt(sp[0]);
                resultItem = sp[1].strip();
            } else if (resultItem.toLowerCase(Locale.ROOT).contains(" count ")) {
                int ci = resultItem.toLowerCase(Locale.ROOT).lastIndexOf(" count ");
                resultCount = Integer.parseInt(resultItem.substring(ci + 7).strip());
                resultItem = resultItem.substring(0, ci).strip();
            }
            resultItem = resultItem.replace("\"", "").strip();
            if (resultItem.isEmpty()) {
                error(headerLine, "укажите результат рецепта: result: \"item_id\"");
                return;
            }
            if (!resultItem.contains(":") && !currentNamespace.equals(ScriptCraft.MODID)) {
                String cand = ns + ":" + resultItem.toLowerCase(Locale.ROOT);
                if (items.containsKey(cand) || blocks.containsKey(cand)) {
                    resultItem = cand;
                }
            }

            List<String> shape = new ArrayList<>();
            String shapeRaw = props.getOrDefault("shape", props.get("pattern"));
            if (shapeRaw != null && !shapeRaw.isBlank()) {
                for (String part : splitArgs(shapeRaw)) {
                    String row = part.strip();
                    if (row.length() >= 2 && row.startsWith("\"") && row.endsWith("\"")) {
                        row = row.substring(1, row.length() - 1);
                    }
                    if (!row.isEmpty()) shape.add(row.toUpperCase(Locale.ROOT));
                }
            } else {
                for (String rk : List.of("row1", "row2", "row3")) {
                    if (props.containsKey(rk)) {
                        shape.add(props.get(rk).toUpperCase(Locale.ROOT));
                    }
                }
            }

            Map<Character, String> keyMap = new LinkedHashMap<>();
            String keysRaw = props.get("keys");
            if (keysRaw != null && !keysRaw.isBlank()) {
                for (String pair : splitArgs(keysRaw)) {
                    int eq = pair.indexOf('=');
                    if (eq < 0) eq = pair.indexOf(':');
                    if (eq > 0) {
                        String ks = pair.substring(0, eq).replace("\"", "").strip().toUpperCase(Locale.ROOT);
                        String vs = pair.substring(eq + 1).replace("\"", "").strip();
                        if (!ks.isEmpty() && !vs.isEmpty()) {
                            keyMap.put(ks.charAt(0), qualifyRecipeIngredient(ns, vs));
                        }
                    }
                }
            }
            for (var entry : rawProps.entrySet()) {
                String rk = entry.getKey().strip();
                if (rk.length() == 1 && Character.isLetterOrDigit(rk.charAt(0))) {
                    keyMap.put(Character.toUpperCase(rk.charAt(0)), qualifyRecipeIngredient(ns, entry.getValue().replace("\"", "").strip()));
                } else if (rk.toLowerCase(Locale.ROOT).startsWith("key_") && rk.length() == 5) {
                    keyMap.put(Character.toUpperCase(rk.charAt(4)), qualifyRecipeIngredient(ns, entry.getValue().replace("\"", "").strip()));
                }
            }

            List<String> ingredients = new ArrayList<>();
            String ingRaw = props.getOrDefault("ingredients", props.getOrDefault("input", props.get("ingredient")));
            if (ingRaw != null && !ingRaw.isBlank()) {
                for (String part : splitArgs(ingRaw)) {
                    String item = part.replace("\"", "").strip();
                    if (!item.isEmpty()) {
                        ingredients.add(qualifyRecipeIngredient(ns, item));
                    }
                }
            }

            String defaultType = !shape.isEmpty() ? RecipeDefinition.SHAPED
                    : ((props.containsKey("xp") || props.containsKey("experience") || props.containsKey("time") || props.containsKey("cooking_time"))
                    ? RecipeDefinition.SMELTING : RecipeDefinition.SHAPELESS);
            String type = props.getOrDefault("type", defaultType).strip().toLowerCase(Locale.ROOT);
            float xp = floatProp(props, "xp", floatProp(props, "experience", 0.35f));
            int cookTime = (int) floatProp(props, "time", floatProp(props, "cooking_time",
                    (RecipeDefinition.BLASTING.equals(type) || RecipeDefinition.SMOKING.equals(type)) ? 100f : 200f));

            recipes.put(id, new RecipeDefinition(id, type, resultItem, resultCount,
                    List.copyOf(shape), Map.copyOf(keyMap), List.copyOf(ingredients), xp, cookTime));
        } catch (NumberFormatException e) {
            error(headerLine, "неверное число в define recipe: " + e.getMessage());
        }
    }

    private String regionEventFilter(String rawRest) {
        String s = rawRest.strip();
        String low = s.toLowerCase(Locale.ROOT);
        for (String pref : new String[]{"player enter region", "player leave region", "enter region", "leave region",
                "exit region", "region enter", "region leave", "enter zone", "leave zone"}) {
            if (low.startsWith(pref)) {
                s = s.substring(pref.length()).strip();
                break;
            }
        }
        if (s.isEmpty()) return "*";
        if (s.toLowerCase(Locale.ROOT).startsWith("of ")) s = s.substring(3).strip();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1).strip();
        return s.isEmpty() ? "*" : s;
    }

    private void parseDefineRegion(Line headerLine, String raw, List<Line> body) {
        String id = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT);
        if (id.isEmpty() || !id.matches("[a-z0-9_.:-]{1,80}")) {
            error(headerLine, "некорректный id региона '" + raw + "' (только a-z, 0-9, _ . - :)");
            return;
        }
        if (regions.containsKey(id)) {
            error(headerLine, "регион '" + id + "' уже объявлен");
            return;
        }
        Map<String, String> props = new LinkedHashMap<>();
        for (Line line : body) {
            int cIdx = line.text().indexOf(':');
            if (cIdx <= 0) {
                error(line, "ожидается 'ключ: значение' в define region");
                continue;
            }
            String k = line.text().substring(0, cIdx).strip().toLowerCase(Locale.ROOT).replace('-', '_');
            String v = line.text().substring(cIdx + 1).strip();
            if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"") && !v.substring(1, v.length() - 1).contains("\"")) {
                v = v.substring(1, v.length() - 1);
            }
            props.put(k, v);
        }
        try {
            boolean isGlobalId = RegionDefinition.GLOBAL_ID.equals(id);
            String shape = isGlobalId ? RegionDefinition.GLOBAL
                    : RegionDefinition.normalizeShape(props.getOrDefault("shape", props.getOrDefault("type", "cuboid")));
            boolean isGlobal = isGlobalId || RegionDefinition.GLOBAL.equals(shape);
            String displayName = props.getOrDefault("name", props.getOrDefault("title", isGlobal ? "Global" : id));
            String world = props.getOrDefault("world", props.getOrDefault("dimension", isGlobal ? "any" : "minecraft:overworld"));
            double[] p1 = parseVec3Prop(props.getOrDefault("pos1", props.get("from")), 0, 60, 0);
            double[] p2 = parseVec3Prop(props.getOrDefault("pos2", props.get("to")), p1[0] + 10, p1[1] + 10, p1[2] + 10);
            double[] ctr = parseVec3Prop(props.get("center"), (p1[0] + p2[0]) * 0.5, (p1[1] + p2[1]) * 0.5, (p1[2] + p2[2]) * 0.5);
            double radius = floatProp(props, "radius", 10f);
            double minY = props.containsKey("min_y") ? Double.parseDouble(props.get("min_y").strip()) : Math.min(p1[1], p2[1]);
            double maxY = props.containsKey("max_y") ? Double.parseDouble(props.get("max_y").strip()) : Math.max(p1[1], p2[1]);
            int priority = (int) floatProp(props, "priority", isGlobal ? -1000f : 0f);
            int color = props.containsKey("color") ? parseColor(props.get("color")) : (isGlobal ? 0xFF94A3B8 : 0xFF38BDF8);

            // v1.4.4: Атмосфера и пост-обработка экрана
            int fogColor = props.containsKey("fog_color") ? (parseSingleHexColor(props.get("fog_color"), 0) & 0x00FFFFFF) : 0;
            float fogStart = floatProp(props, "fog_start", -1f);
            float fogEnd = floatProp(props, "fog_end", -1f);
            int skyColor = props.containsKey("sky_color") ? (parseSingleHexColor(props.get("sky_color"), 0) & 0x00FFFFFF) : 0;
            float ambientLight = floatProp(props, "ambient_light", -1f);
            int lightRgb = parseSingleHexColor(props.get("light_tint"), -1);
            int lightTint = lightRgb < 0 ? 0 : (lightRgb | 0xFF000000);
            String weather = props.getOrDefault("weather", "inherit").strip().toLowerCase(Locale.ROOT);
            long visTime = props.containsKey("time") ? Long.parseLong(props.get("time").strip())
                    : (props.containsKey("visual_time") ? Long.parseLong(props.get("visual_time").strip()) : -1L);
            float vignette = floatProp(props, "vignette", 0f);
            int vignetteColor = props.containsKey("vignette_color") ? (parseSingleHexColor(props.get("vignette_color"), 0) & 0x00FFFFFF) : 0;
            float blur = floatProp(props, "blur", 0f);
            float grain = floatProp(props, "grain", 0f);
            float glitch = floatProp(props, "glitch", 0f);
            int colorTint = props.containsKey("color_tint") ? (parseSingleHexColor(props.get("color_tint"), 0) & 0x00FFFFFF) : 0;
            float tintAlpha = floatProp(props, "tint_alpha", colorTint != 0 ? 0.25f : 0f);
            float transSec = floatProp(props, "transition_time", floatProp(props, "transition", 1.5f));
            RegionDefinition.Atmosphere atmosphere = new RegionDefinition.Atmosphere(
                    fogColor, fogStart, fogEnd, skyColor, ambientLight, lightTint, weather, visTime,
                    vignette, vignetteColor, blur, grain, glitch,
                    floatProp(props, "shake", 0f), floatProp(props, "sway", 0f), floatProp(props, "pulse", 0f), floatProp(props, "wave", 0f),
                    colorTint, tintAlpha, transSec);

            Map<String, Boolean> flags = new LinkedHashMap<>();
            if (props.containsKey("build")) {
                boolean b = parseBoolFlag(props.get("build"));
                flags.put("break", b);
                flags.put("place", b);
            }
            if (props.containsKey("invincible")) {
                flags.put("damage", !parseBoolFlag(props.get("invincible")));
            }
            Set<String> metaKeys = Set.of(
                    "name", "title", "world", "dimension", "shape", "type", "pos1", "pos2", "from", "to",
                    "center", "radius", "min_y", "max_y", "priority", "color", "build", "invincible",
                    "bypass_permission", "bypass", "greeting", "farewell", "music",
                    "fog_color", "fog_start", "fog_end", "sky_color", "ambient_light", "light_tint",
                    "weather", "time", "visual_time", "vignette", "vignette_color", "blur", "grain",
                    "glitch", "shake", "sway", "pulse", "wave", "color_tint", "tint_alpha", "transition_time", "transition");
            for (var e : props.entrySet()) {
                String k = e.getKey();
                if (metaKeys.contains(k)) {
                    continue;
                }
                String norm = RegionDefinition.normalizeFlag(k);
                flags.put(norm, parseBoolFlag(e.getValue()));
            }

            String bypass = props.getOrDefault("bypass_permission", props.getOrDefault("bypass", ""));
            String greeting = props.getOrDefault("greeting", "");
            String farewell = props.getOrDefault("farewell", "");
            String music = props.getOrDefault("music", "");

            regions.put(id, new RegionDefinition(id, displayName, world, shape,
                    p1[0], RegionDefinition.CYLINDER.equals(shape) ? minY : p1[1], p1[2],
                    p2[0], RegionDefinition.CYLINDER.equals(shape) ? maxY : p2[1], p2[2],
                    ctr[0], ctr[1], ctr[2], radius,
                    priority, color, flags, bypass, greeting, farewell, music, atmosphere));
        } catch (Exception e) {
            error(headerLine, "ошибка в define region '" + id + "': " + e.getMessage());
        }
    }

    private static double[] parseVec3Prop(@Nullable String raw, double dx, double dy, double dz) {
        if (raw == null || raw.isBlank()) return new double[]{dx, dy, dz};
        String[] parts = raw.replace(',', ' ').strip().split("\\s+");
        if (parts.length >= 3) {
            return new double[]{Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2])};
        }
        return new double[]{dx, dy, dz};
    }

    private static boolean parseBoolFlag(String raw) {
        String s = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
        return s.equals("true") || s.equals("allow") || s.equals("yes") || s.equals("on") || s.equals("1");
    }

    private void parseDefineLoot(Line headerLine, String raw, List<Line> body) {
        String id = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT);
        if (id.isEmpty() || !id.matches("[a-z0-9_.:-]{1,80}")) {
            error(headerLine, "некорректный id таблицы лута '" + raw + "'");
            return;
        }
        if (loots.containsKey(id)) {
            error(headerLine, "таблица лута '" + id + "' уже объявлена");
            return;
        }
        int rollsMin = 1, rollsMax = 1, bonusRolls = 0;
        List<LootTableDefinition.Entry> entries = new ArrayList<>();
        for (Line line : body) {
            int cIdx = line.text().indexOf(':');
            if (cIdx <= 0) {
                error(line, "ожидается 'ключ: значение' в define loot");
                continue;
            }
            String k = line.text().substring(0, cIdx).strip().toLowerCase(Locale.ROOT).replace('-', '_');
            String v = line.text().substring(cIdx + 1).strip();
            try {
                if (k.equals("rolls")) {
                    int[] rng = parseIntRange(v, 1, 1);
                    rollsMin = rng[0]; rollsMax = rng[1];
                } else if (k.equals("bonus_rolls") || k.equals("bonus")) {
                    bonusRolls = Math.max(0, (int) Math.round(Double.parseDouble(v.replace("\"", "").strip())));
                } else if (k.equals("entry") || k.equals("drop") || k.equals("item")) {
                    List<Token> ts = Tokenizer.tokenize(v);
                    if (ts.isEmpty()) continue;
                    String item = qualifyRecipeIngredient(currentNamespace, ts.get(0).value());
                    int minC = 1, maxC = 1, weight = 10;
                    float chance = 1.0f;
                    String name = "", lore = "";
                    int idx = 1;
                    while (idx < ts.size()) {
                        String opt = word(ts, idx);
                        if ((opt.equals("count") || opt.equals("amount")) && idx + 1 < ts.size()) {
                            int[] r = parseIntRange(ts.get(idx + 1).value(), 1, 1);
                            minC = r[0]; maxC = r[1]; idx += 2;
                        } else if (opt.equals("weight") && idx + 1 < ts.size()) {
                            weight = Math.max(1, (int) Math.round(Double.parseDouble(ts.get(idx + 1).value()))); idx += 2;
                        } else if (opt.equals("chance") && idx + 1 < ts.size()) {
                            float ch = Float.parseFloat(ts.get(idx + 1).value().replace("%", ""));
                            chance = ch > 1.0f ? ch / 100f : ch; idx += 2;
                        } else if ((opt.equals("name") || opt.equals("named")) && idx + 1 < ts.size()) {
                            name = ts.get(idx + 1).value(); idx += 2;
                        } else if (opt.equals("lore") && idx + 1 < ts.size()) {
                            lore = ts.get(idx + 1).value(); idx += 2;
                        } else {
                            idx++;
                        }
                    }
                    entries.add(new LootTableDefinition.Entry(item, minC, maxC, weight, chance, name, lore));
                }
            } catch (Exception e) {
                error(line, "ошибка в define loot: " + e.getMessage());
            }
        }
        loots.put(id, new LootTableDefinition(id, rollsMin, rollsMax, bonusRolls, entries));
    }

    // ── v1.4.4: define particle, define prop, screen filter, moving structures, multi-seat ──

    private void parseDefineParticle(Line headerLine, String raw, List<Line> body) {
        String id = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT);
        if (!id.contains(":")) id = currentNamespace + ":" + id;
        if (!id.matches("[a-z0-9_.:-]{1,96}")) {
            error(headerLine, "некорректный id частицы '" + raw + "'");
            return;
        }
        Map<String, String> p = parseProperties(body);
        try {
            double[] vel = parseVec3Prop(p.getOrDefault("velocity", p.get("vel")), 0, 0.25, 0);
            double[] off = parseVec3Prop(p.getOrDefault("offset", p.get("pos_offset")), 0, 0, 0);
            int c1 = p.containsKey("color_start") ? (parseSingleHexColor(p.get("color_start"), 0x38BDF8) & 0x00FFFFFF)
                    : (p.containsKey("color") ? (parseSingleHexColor(p.get("color"), 0x38BDF8) & 0x00FFFFFF) : 0x38BDF8);
            int c2 = p.containsKey("color_end") ? (parseSingleHexColor(p.get("color_end"), c1) & 0x00FFFFFF) : c1;
            float a1 = floatProp(p, "alpha_start", floatProp(p, "alpha", 1.0f));
            float a2 = floatProp(p, "alpha_end", 0.0f);
            float s1 = floatProp(p, "size_start", floatProp(p, "size", 0.25f));
            float s2 = floatProp(p, "size_end", 0.05f);
            boolean hasExplicitMode = p.containsKey("play_mode") || p.containsKey("mode") || p.containsKey("play");
            boolean hasExplicitDur = p.containsKey("duration") || p.containsKey("dur");
            String rawPlayMode = p.getOrDefault("play_mode", p.getOrDefault("mode", p.getOrDefault("play",
                    hasExplicitDur ? "once" : "burst")));
            float dur = floatProp(p, "duration", floatProp(p, "dur", 1.5f));
            boolean localSp = p.containsKey("local_space") ? boolProp(p, "local_space")
                    : (p.containsKey("local") && boolProp(p, "local"));
            particles.put(id, new ParticleDefinition(
                    id,
                    p.getOrDefault("shape", "sphere"),
                    p.getOrDefault("sprite", p.getOrDefault("texture", "")),
                    (int) floatProp(p, "count", 16f),
                    floatProp(p, "rate", 12f),
                    floatProp(p, "lifetime", floatProp(p, "life", 1.2f)),
                    floatProp(p, "radius", 0.5f),
                    floatProp(p, "spread", 0.2f),
                    c1, c2, a1, a2, s1, s2,
                    (float) vel[0], (float) vel[1], (float) vel[2],
                    floatProp(p, "gravity", 0.0f),
                    floatProp(p, "drag", 0.96f),
                    !p.containsKey("glow") || boolProp(p, "glow"),
                    floatProp(p, "spin", 0f),
                    p.getOrDefault("bone", p.getOrDefault("attach_bone", "")),
                    rawPlayMode,
                    dur,
                    (float) off[0], (float) off[1], (float) off[2],
                    localSp));
        } catch (Exception e) {
            error(headerLine, "ошибка в define particle '" + id + "': " + e.getMessage());
        }
    }

    private Action parseScreenFilter(List<Token> t, boolean clear) throws ParseException {
        int idx = 3;
        Target target = new Target.Self();
        if (word(t, idx).equals("for") || word(t, idx).equals("of") || word(t, idx).equals("to")) {
            TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
            if (tp == null) throw new ParseException("ожидается игрок после '" + word(t, idx) + "'");
            target = tp.target();
            idx = tp.end();
        }
        Expression fogCol = null, fogStart = null, fogEnd = null;
        Expression vig = null, vigCol = null, blur = null, grain = null, glitch = null;
        Expression shake = null, sway = null, pulse = null, wave = null, lightTint = null;
        Expression tintCol = null, tintAlpha = null, trans = null;
        while (idx < t.size()) {
            String kw = word(t, idx);
            if (kw.equals("over") || kw.equals("transition") || kw.equals("transition_time")) {
                ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1);
                trans = parseDurationSecondsExpr(t, idx + 1, p);
                idx = afterDuration(t, idx + 1, p.end());
            } else if (!clear) {
                switch (kw) {
                    case "fog_color", "fog" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); fogCol = p.expression(); idx = p.end(); }
                    case "fog_start" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); fogStart = p.expression(); idx = p.end(); }
                    case "fog_end" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); fogEnd = p.expression(); idx = p.end(); }
                    case "vignette" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); vig = p.expression(); idx = p.end(); }
                    case "vignette_color" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); vigCol = p.expression(); idx = p.end(); }
                    case "blur" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); blur = p.expression(); idx = p.end(); }
                    case "grain" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); grain = p.expression(); idx = p.end(); }
                    case "shake" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); shake = p.expression(); idx = p.end(); }
                    case "sway" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); sway = p.expression(); idx = p.end(); }
                    case "pulse" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); pulse = p.expression(); idx = p.end(); }
                    case "wave" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); wave = p.expression(); idx = p.end(); }
                    case "light_tint" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); lightTint = p.expression(); idx = p.end(); }
                    case "glitch" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); glitch = p.expression(); idx = p.end(); }
                    case "color_tint", "tint" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); tintCol = p.expression(); idx = p.end(); }
                    case "tint_alpha" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); tintAlpha = p.expression(); idx = p.end(); }
                    default -> throw new ParseException("неизвестный параметр screen filter: '" + t.get(idx).value() + "'");
                }
            } else {
                throw new ParseException("неизвестный параметр clear screen filter: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.V144Actions.ScreenFilterAction(
                target, clear, fogCol, fogStart, fogEnd, vig, vigCol, blur, grain, glitch,
                shake, sway, pulse, wave, lightTint, tintCol, tintAlpha, trans);
    }

    private static Expression parseDurationSecondsExpr(List<Token> t, int valIdx, ExprParser.Parsed p) {
        String u = word(t, p.end());
        if (u.startsWith("tick")) {
            return new Expression.MathBinary(p.expression(), "/", new Expression.Literal(20.0));
        }
        if (u.equals("ms") || u.startsWith("millis")) {
            return new Expression.MathBinary(p.expression(), "/", new Expression.Literal(1000.0));
        }
        return p.expression();
    }

    private static Expression parseDurationTicksExpr(List<Token> t, ExprParser.Parsed p) {
        if (p.expression() instanceof Expression.Text txt) {
            String raw = txt.raw().strip().toLowerCase(Locale.ROOT);
            try {
                if (raw.endsWith("ms") && raw.length() > 2) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 2).strip()) / 50.0);
                }
                if (raw.endsWith("ticks") && raw.length() > 5) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 5).strip()));
                }
                if (raw.endsWith("tick") && raw.length() > 4) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 4).strip()));
                }
                if (raw.endsWith("seconds") && raw.length() > 7) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 7).strip()) * 20.0);
                }
                if (raw.endsWith("second") && raw.length() > 6) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 6).strip()) * 20.0);
                }
                if (raw.endsWith("secs") && raw.length() > 4) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 4).strip()) * 20.0);
                }
                if (raw.endsWith("sec") && raw.length() > 3) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 3).strip()) * 20.0);
                }
                if (raw.endsWith("s") && raw.length() > 1) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 1).strip()) * 20.0);
                }
                if (raw.endsWith("t") && raw.length() > 1) {
                    return new Expression.Literal(Double.parseDouble(raw.substring(0, raw.length() - 1).strip()));
                }
            } catch (NumberFormatException ignored) {
            }
        }
        String u = word(t, p.end());
        if (u.startsWith("sec") || u.equals("s")) {
            return new Expression.MathBinary(p.expression(), "*", new Expression.Literal(20.0));
        }
        if (u.equals("ms") || u.startsWith("millis")) {
            return new Expression.MathBinary(p.expression(), "/", new Expression.Literal(50.0));
        }
        return p.expression();
    }

    private static int afterDuration(List<Token> t, int valIdx, int end) {
        String u = word(t, end);
        if (u.startsWith("tick") || u.startsWith("sec") || u.equals("s") || u.equals("t") || u.equals("ms") || u.startsWith("millis")) {
            return end + 1;
        }
        return end;
    }

    private Action parseStructureAction(List<Token> t, String mode) throws ParseException {
        if (t.size() < 3) throw new ParseException("укажите id структуры: " + mode + " structure \"door\" ...");
        ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
        int idx = idP.end();
        Expression p1 = null, p1x = null, p1y = null, p1z = null;
        Expression p2 = null, p2x = null, p2y = null, p2z = null;
        Expression anc = null, ax = null, ay = null, az = null;
        Expression dur = null, speed = null, angle = null;
        String axis = "y", easing = "smooth";
        boolean placeBack = mode.equals("place");
        boolean relativeMove = false;
        while (idx < t.size()) {
            String kw = word(t, idx);
            switch (kw) {
                case "from", "to" -> {
                    idx++;
                    Expression[] c = new Expression[3];
                    int next = readOptionalVec3OrAtom(t, idx, c);
                    if (kw.equals("from") || mode.equals("move")) {
                        if (c[1] != null) { p1x = c[0]; p1y = c[1]; p1z = c[2]; } else { p1 = c[0]; }
                    } else {
                        if (c[1] != null) { p2x = c[0]; p2y = c[1]; p2z = c[2]; } else { p2 = c[0]; }
                    }
                    idx = next;
                }
                case "anchor", "pivot" -> {
                    idx++;
                    Expression[] c = new Expression[3];
                    idx = readOptionalVec3OrAtom(t, idx, c);
                    if (c[1] != null) { ax = c[0]; ay = c[1]; az = c[2]; } else { anc = c[0]; }
                }
                case "by" -> {
                    if (mode.equals("move")) {
                        idx++;
                        Expression[] c = new Expression[3];
                        idx = readOptionalVec3OrAtom(t, idx, c);
                        if (c[1] != null) { p1x = c[0]; p1y = c[1]; p1z = c[2]; } else { p1 = c[0]; }
                        relativeMove = true;
                    } else {
                        ExprParser.Parsed ap = ExprParser.parseAtom(t, idx + 1);
                        angle = ap.expression();
                        idx = ap.end();
                    }
                }
                case "around", "axis" -> {
                    axis = word(t, idx + 1);
                    idx += 2;
                }
                case "over", "in", "duration" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    dur = parseDurationTicksExpr(t, dp);
                    idx = afterDuration(t, idx + 1, dp.end());
                }
                case "speed", "at_speed" -> {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    speed = sp.expression();
                    idx = sp.end();
                    if (idx < t.size() && (word(t, idx).equals("bps") || word(t, idx).equals("blocks") || word(t, idx).equals("deg"))) {
                        idx++;
                    }
                }
                case "easing", "ease" -> {
                    easing = word(t, idx + 1);
                    idx += 2;
                }
                case "and", "then", "with" -> idx++;
                case "place", "restore", "auto_place", "auto-place", "solidify" -> {
                    placeBack = true;
                    idx++;
                }
                default -> throw new ParseException("неизвестный параметр structure: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.V144Actions.StructureAction(
                mode, idP.expression(), p1, p1x, p1y, p1z, p2, p2x, p2y, p2z,
                anc, ax, ay, az, dur, speed, angle, axis, easing, placeBack, relativeMove);
    }

    private static int readOptionalVec3OrAtom(List<Token> t, int idx, Expression[] out) throws ParseException {
        if (idx + 2 < t.size() && looksLikeCoord(t.get(idx)) && looksLikeCoord(t.get(idx + 1)) && looksLikeCoord(t.get(idx + 2))) {
            out[0] = new Expression.Text(t.get(idx).value());
            out[1] = new Expression.Text(t.get(idx + 1).value());
            out[2] = new Expression.Text(t.get(idx + 2).value());
            return idx + 3;
        }
        ExprParser.Parsed p = ExprParser.parseAtom(t, idx);
        out[0] = p.expression();
        return p.end();
    }

    private static boolean looksLikeCoord(Token tok) {
        if (tok.quoted()) return false;
        String v = tok.value().strip();
        if (v.endsWith(",")) v = v.substring(0, v.length() - 1).strip();
        return v.startsWith("~") || NUMBER.matcher(v).matches();
    }

    private static final java.util.Set<String> VFX_OPT_KEYWORDS = java.util.Set.of(
            "at", "from", "to", "toward", "towards", "on", "of",
            "once", "loop", "repeat", "burst", "instant",
            "for", "duration", "dur", "id", "name",
            "bone", "offset", "count", "amount", "rate", "radius",
            "color", "colour", "to_color", "color_end", "end_color", "color2",
            "scale", "size", "speed", "viewers", "players", "with"
    );

    private Action parseCustomParticleAction(List<Token> t, String verb, int idStartIdx) throws ParseException {
        if (idStartIdx >= t.size()) {
            if ("stop".equals(verb)) {
                return new com.scriptcraft.script.runtime.V144Actions.CustomParticleAction(
                        "detach_entity", new Expression.Literal("*"), null, null, null, null, null, null);
            }
            throw new ParseException("нужно: play|spawn vfx \"<id>\" [at <цель|лок|x y z>] [to <цель|лок|x y z>] [once|loop|burst] [for <время>] [id \"<имя>\"]  |  attach vfx \"<id>\" to <цель> [bone \"head\"]");
        }
        Expression idExpr;
        int idx;
        String firstW = word(t, idStartIdx);
        if ("stop".equals(verb) && (firstW.equals("on") || firstW.equals("from") || firstW.equals("of") || firstW.equals("at") || firstW.equals("to"))) {
            idExpr = new Expression.Literal("*");
            idx = idStartIdx;
        } else {
            ExprParser.Parsed idP = ExprParser.parseAtom(t, idStartIdx);
            idExpr = idP.expression();
            idx = idP.end();
        }
        Expression instIdExpr = null;
        EntityTarget entTar = null;
        Expression locExpr = null, bx = null, by = null, bz = null, boneExpr = null;
        String playModeOv = null;
        Expression durExpr = null;
        Expression offX = null, offY = null, offZ = null, offsetVecExpr = null;
        EntityTarget destEnt = null;
        Expression destLoc = null, dx = null, dy = null, dz = null;
        Expression cntExpr = null, rateExpr = null, radExpr = null, colExpr = null, colEndExpr = null, scExpr = null, spdExpr = null;
        Target listeners = null;
        boolean hasOrigin = false;

        while (idx < t.size()) {
            String kw = word(t, idx);
            if (kw.equals("with")) { idx++; continue; }

            // Режимы воспроизведения (как у анимаций): once / loop / burst
            if (kw.equals("once")) { playModeOv = "once"; idx++; continue; }
            if (kw.equals("loop") || kw.equals("repeat") || kw.equals("looped")) { playModeOv = "loop"; idx++; continue; }
            if (kw.equals("burst") || kw.equals("instant")) { playModeOv = "burst"; idx++; continue; }

            // Векторный постфикс ~~vector(...) / ^^^vector(...) сразу после цели
            if (kw.equals("~~vector") || kw.equals("~vector") || kw.equals("^^^vector") || kw.equals("^^vector") || kw.equals("^vector")
                    || ((kw.equals("~~") || kw.equals("~") || kw.equals("^^^") || kw.equals("^^") || kw.equals("^")) && word(t, idx + 1).equals("vector"))) {
                ExprParser.Parsed vp = ExprParser.parseAtom(t, idx);
                offsetVecExpr = vp.expression() instanceof Expression.LocationOffset lo ? lo.vector() : vp.expression();
                idx = vp.end();
                continue;
            }

            // Начальная позиция (at / from / on / of, а для attach/stop — также первый 'to')
            boolean isOriginKw = kw.equals("at") || kw.equals("on") || kw.equals("of")
                    || (kw.equals("from") && (!hasOrigin || "stop".equals(verb)))
                    || (kw.equals("to") && !hasOrigin && ("attach".equals(verb) || "stop".equals(verb)));
            if (isOriginKw && !hasOrigin) {
                idx++;
                if (idx >= t.size()) throw new ParseException("ожидается цель, локация или координаты после '" + kw + "'");
                if (looksLikeCoord(t.get(idx)) && idx + 2 < t.size() && looksLikeCoord(t.get(idx + 1)) && looksLikeCoord(t.get(idx + 2))) {
                    bx = new Expression.Text(t.get(idx).value());
                    by = new Expression.Text(t.get(idx + 1).value());
                    bz = new Expression.Text(t.get(idx + 2).value());
                    idx += 3;
                } else if (isExplicitLocationStart(t, idx)) {
                    ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                    locExpr = lp.expression();
                    idx = lp.end();
                } else {
                    TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                    if (ep != null && (ep.end() == t.size() || VFX_OPT_KEYWORDS.contains(word(t, ep.end()))
                            || word(t, ep.end()).startsWith("~") || word(t, ep.end()).startsWith("^"))) {
                        entTar = ep.target();
                        idx = ep.end();
                    } else {
                        ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                        locExpr = lp.expression();
                        idx = lp.end();
                    }
                }
                hasOrigin = true;
                continue;
            }

            // Назначение полёта частиц: to | toward | towards <x y z | location | entity>
            if (kw.equals("to") || kw.equals("toward") || kw.equals("towards")) {
                idx++;
                if (idx >= t.size()) throw new ParseException("ожидается конечная точка или цель после '" + kw + "'");
                if (looksLikeCoord(t.get(idx)) && idx + 2 < t.size() && looksLikeCoord(t.get(idx + 1)) && looksLikeCoord(t.get(idx + 2))) {
                    dx = new Expression.Text(t.get(idx).value());
                    dy = new Expression.Text(t.get(idx + 1).value());
                    dz = new Expression.Text(t.get(idx + 2).value());
                    idx += 3;
                } else if (isExplicitLocationStart(t, idx)) {
                    ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                    destLoc = lp.expression();
                    idx = lp.end();
                } else {
                    TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                    if (ep != null && (ep.end() == t.size() || VFX_OPT_KEYWORDS.contains(word(t, ep.end())))) {
                        destEnt = ep.target();
                        idx = ep.end();
                    } else {
                        ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                        destLoc = lp.expression();
                        idx = lp.end();
                    }
                }
                continue;
            }

            // for <duration> (если число/длительность) ИЛИ for <игроки-зрители> (если цель)
            if (kw.equals("for") || kw.equals("duration") || kw.equals("dur")) {
                if (kw.equals("for") && idx + 1 < t.size()) {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    String nextWord = word(t, idx + 1);
                    boolean looksNumeric = looksLikeCoord(t.get(idx + 1)) || nextWord.matches("[0-9]+(?:\\.[0-9]+)?(?:s|sec|secs|second|seconds|t|tick|ticks|ms)?");
                    if (!looksNumeric && tp != null && (tp.end() == t.size() || VFX_OPT_KEYWORDS.contains(word(t, tp.end())))) {
                        listeners = tp.target();
                        idx = tp.end();
                        continue;
                    }
                }
                ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                durExpr = parseDurationSecondsExpr(t, idx + 1, dp);
                idx = afterDuration(t, idx + 1, dp.end());
                continue;
            }

            switch (kw) {
                case "id", "name" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); instIdExpr = p.expression(); idx = p.end(); }
                case "bone" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); boneExpr = p.expression(); idx = p.end(); }
                case "offset" -> {
                    if (idx + 3 < t.size() && looksLikeCoord(t.get(idx + 1)) && looksLikeCoord(t.get(idx + 2)) && looksLikeCoord(t.get(idx + 3))) {
                        offX = new Expression.Text(t.get(idx + 1).value());
                        offY = new Expression.Text(t.get(idx + 2).value());
                        offZ = new Expression.Text(t.get(idx + 3).value());
                        idx += 4;
                    } else {
                        ExprParser.Parsed vp = ExprParser.parseAtom(t, idx + 1);
                        offsetVecExpr = vp.expression() instanceof Expression.LocationOffset lo ? lo.vector() : vp.expression();
                        idx = vp.end();
                    }
                }
                case "count", "amount" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); cntExpr = p.expression(); idx = p.end(); }
                case "rate" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); rateExpr = p.expression(); idx = p.end(); }
                case "radius" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); radExpr = p.expression(); idx = p.end(); }
                case "color", "colour" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); colExpr = p.expression(); idx = p.end(); }
                case "to_color", "color_end", "end_color", "color2" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); colEndExpr = p.expression(); idx = p.end(); }
                case "scale", "size" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); scExpr = p.expression(); idx = p.end(); }
                case "speed" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); spdExpr = p.expression(); idx = p.end(); }
                case "viewers", "players" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается игрок после '" + kw + "'");
                    listeners = tp.target();
                    idx = tp.end();
                }
                default -> throw new ParseException("неизвестный параметр vfx: '" + t.get(idx).value()
                        + "' (доступны: at, from, to, once, loop, burst, for, id, offset, bone, count, rate, radius, color, color_end, scale, speed)");
            }
        }
        String mode;
        if ("stop".equals(verb)) {
            if (locExpr != null || bx != null) mode = "detach_block";
            else if (entTar != null) mode = "detach_entity";
            else if (instIdExpr != null || !(idExpr instanceof Expression.Literal lit && "*".equals(lit.value()))) mode = "stop_instance";
            else mode = "detach_entity";
        } else if ("attach".equals(verb)) {
            mode = (locExpr != null || bx != null) ? "attach_block" : "attach_entity";
        } else {
            mode = "play";
        }
        return new com.scriptcraft.script.runtime.V144Actions.CustomParticleAction(
                mode, idExpr, instIdExpr, entTar, locExpr, bx, by, bz, boneExpr,
                playModeOv, durExpr, offX, offY, offZ, offsetVecExpr,
                destEnt, destLoc, dx, dy, dz,
                cntExpr, rateExpr, radExpr, colExpr, colEndExpr, scExpr, spdExpr, listeners);
    }

    private Action parseSetDriverAction(List<Token> t) throws ParseException {
        TargetParser.ParsedEntity veh = TargetParser.parseEntity(t, 3);
        if (veh == null) throw new ParseException("нужно: set driver of <транспорт> to <игрок>");
        int idx = veh.end();
        if (!word(t, idx).equals("to")) throw new ParseException("ожидается 'to' в set driver of <транспорт> to <игрок>");
        TargetParser.ParsedEntity rider = TargetParser.parseEntity(t, idx + 1);
        if (rider == null) throw new ParseException("ожидается игрок/сущность после 'to'");
        return new Effects.MountAction("set_driver", rider.target(), veh.target(), false, null, null, null, null, null,
                null, null, null, null, null, false, null);
    }

    private static int[] parseIntRange(String raw, int defMin, int defMax) {
        String s = raw == null ? "" : raw.replace("\"", "").strip();
        if (s.contains("..")) {
            String[] p = s.split("\\.\\.", 2);
            int a = Math.max(1, (int) Math.round(Double.parseDouble(p[0].strip())));
            int b = Math.max(a, (int) Math.round(Double.parseDouble(p[1].strip())));
            return new int[]{a, b};
        }
        if (s.contains("-") && !s.startsWith("-")) {
            String[] p = s.split("-", 2);
            int a = Math.max(1, (int) Math.round(Double.parseDouble(p[0].strip())));
            int b = Math.max(a, (int) Math.round(Double.parseDouble(p[1].strip())));
            return new int[]{a, b};
        }
        int n = Math.max(1, (int) Math.round(Double.parseDouble(s)));
        return new int[]{n, n};
    }

    private Action parseSetRegionFlag(List<Token> t) throws ParseException {
        // set flag "<flag>" of region "<id>" to true|false
        ExprParser.Parsed flagP = ExprParser.parseAtom(t, 2);
        int idx = flagP.end();
        if (word(t, idx).equals("of") || word(t, idx).equals("in")) idx++;
        if (word(t, idx).equals("region") || word(t, idx).equals("zone")) idx++;
        ExprParser.Parsed regP = ExprParser.parseAtom(t, idx);
        idx = regP.end();
        if (!word(t, idx).equals("to")) throw new ParseException("нужно: set flag \"pvp\" of region \"spawn\" to false");
        ExprParser.Parsed valP = ExprParser.parseAtom(t, idx + 1);
        return new com.scriptcraft.script.runtime.WorldContentActions.SetRegionFlag(regP.expression(), flagP.expression(), valP.expression());
    }

    private Action parseToggleRegionBoundaries(List<Token> t, boolean show) throws ParseException {
        Target target = new Target.Self();
        Expression focus = null;
        int idx = 2;
        if (word(t, idx).equals("boundaries") || word(t, idx).equals("borders") || word(t, idx).equals("bounds")) idx++;
        while (idx < t.size()) {
            String w = word(t, idx);
            if (w.equals("for") || w.equals("to")) {
                TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                if (tp == null) throw new ParseException("ожидается цель после '" + w + "'");
                target = tp.target();
                idx = tp.end();
            } else if (w.equals("region") || w.equals("zone")) {
                ExprParser.Parsed rp = ExprParser.parseAtom(t, idx + 1);
                focus = rp.expression();
                idx = rp.end();
            } else {
                idx++;
            }
        }
        return new com.scriptcraft.script.runtime.WorldContentActions.ToggleRegionBoundaries(target, show, focus);
    }

    private Action parseGiveLoot(List<Token> t) throws ParseException {
        // give loot "<id>" [to|for <target>]
        ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
        int idx = idP.end();
        Target target = new Target.Self();
        if (word(t, idx).equals("to") || word(t, idx).equals("for")) {
            TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
            if (tp == null) throw new ParseException("нужно: give loot \"<id>\" to <игрок>");
            target = tp.target();
        }
        return new com.scriptcraft.script.runtime.WorldContentActions.GiveLoot(target, idP.expression());
    }

    private Action parseDropLoot(List<Token> t) throws ParseException {
        // drop loot "<id>" at <location>
        ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
        int idx = idP.end();
        if (!word(t, idx).equals("at")) throw new ParseException("нужно: drop loot \"<id>\" at <локация>");
        Target[] atTarget = new Target[1];
        Expression[] atPlace = new Expression[1];
        Expression[] xyz = new Expression[3];
        parsePositionClause(t, idx + 1, atTarget, atPlace, xyz, java.util.Set.of());
        return new com.scriptcraft.script.runtime.WorldContentActions.DropLoot(
                atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2], idP.expression());
    }

    private Action parseFillChestLoot(List<Token> t) throws ParseException {
        // fill chest at <location> with loot "<id>" [clear]
        int idx = 2;
        if (!word(t, idx).equals("at")) throw new ParseException("нужно: fill chest at <локация> with loot \"<id>\"");
        Target[] atTarget = new Target[1];
        Expression[] atPlace = new Expression[1];
        Expression[] xyz = new Expression[3];
        idx = parsePositionClause(t, idx + 1, atTarget, atPlace, xyz, java.util.Set.of("with", "loot", "clear"));
        if (word(t, idx).equals("with")) idx++;
        if (word(t, idx).equals("loot")) idx++;
        ExprParser.Parsed idP = ExprParser.parseAtom(t, idx);
        boolean clearFirst = word(t, idP.end()).equals("clear") || word(t, idP.end()).equals("replace");
        return new com.scriptcraft.script.runtime.WorldContentActions.FillChestLoot(
                atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2], idP.expression(), clearFirst);
    }

    private String qualifyRecipeIngredient(String ns, String raw) {
        if (raw.startsWith("#") || raw.contains(":")) return raw;
        String cand = ns + ":" + raw.toLowerCase(Locale.ROOT);
        if (items.containsKey(cand) || blocks.containsKey(cand)) {
            return cand;
        }
        return raw;
    }

    private String worldScreenEventFilter(String rawRest) {
        String s = rawRest.strip();
        String low = s.toLowerCase(Locale.ROOT);
        String[] prefixes = {"world screen interact", "world screen click", "click world screen", "3d screen click"};
        int pLen = 0;
        for (String p : prefixes) {
            if (low.equals(p) || low.startsWith(p + " ")) {
                pLen = p.length();
                break;
            }
        }
        String tail = s.substring(pLen).strip();
        if (tail.toLowerCase(Locale.ROOT).startsWith("of ") || tail.toLowerCase(Locale.ROOT).startsWith("on ")) {
            tail = tail.substring(3).strip();
        }
        if ((tail.startsWith("\"") && tail.endsWith("\"") && tail.length() >= 2)
                || (tail.startsWith("'") && tail.endsWith("'") && tail.length() >= 2)) {
            tail = tail.substring(1, tail.length() - 1).strip();
        }
        return tail.isEmpty() ? "*" : tail;
    }

    /**
     * Разбирает заголовки событий анимаций (строго раздельно для PlayerAnimatorAPI и GeckoLib):
     * - on player animation|anim start|tick|playing|progress|finish|end [of "<id>"]:
     * - on geo entity|mob animation|anim start|tick|playing|finish|end [of "<name>"]:
     * - on geo block animation|anim start|tick|playing|finish|end [of "<name>"]:
     * - on geo item animation|anim start|tick|playing|finish|end [of "<name>"]:
     * - on [geo] prop animation|anim start|tick|playing|finish|end [of "<name|slot:name>"]:
     */
    private boolean tryParseAnimationEventHeader(Line headerLine, String rawRest, String rest, List<Line> body) {
        record AnimEventPrefix(String prefix, ScriptEvent event) {}
        AnimEventPrefix[] table = {
                new AnimEventPrefix("player animation start", ScriptEvent.PLAYER_ANIM_START),
                new AnimEventPrefix("player anim start", ScriptEvent.PLAYER_ANIM_START),
                new AnimEventPrefix("player animation tick", ScriptEvent.PLAYER_ANIM_TICK),
                new AnimEventPrefix("player anim tick", ScriptEvent.PLAYER_ANIM_TICK),
                new AnimEventPrefix("player animation playing", ScriptEvent.PLAYER_ANIM_TICK),
                new AnimEventPrefix("player anim playing", ScriptEvent.PLAYER_ANIM_TICK),
                new AnimEventPrefix("player animation progress", ScriptEvent.PLAYER_ANIM_TICK),
                new AnimEventPrefix("player anim progress", ScriptEvent.PLAYER_ANIM_TICK),
                new AnimEventPrefix("player animation finish", ScriptEvent.PLAYER_ANIM_FINISH),
                new AnimEventPrefix("player animation end", ScriptEvent.PLAYER_ANIM_FINISH),
                new AnimEventPrefix("player anim finish", ScriptEvent.PLAYER_ANIM_FINISH),
                new AnimEventPrefix("player anim end", ScriptEvent.PLAYER_ANIM_FINISH),

                new AnimEventPrefix("geo entity animation start", ScriptEvent.GEO_ENTITY_ANIM_START),
                new AnimEventPrefix("geo entity anim start", ScriptEvent.GEO_ENTITY_ANIM_START),
                new AnimEventPrefix("geo mob animation start", ScriptEvent.GEO_ENTITY_ANIM_START),
                new AnimEventPrefix("geo mob anim start", ScriptEvent.GEO_ENTITY_ANIM_START),
                new AnimEventPrefix("geo entity animation tick", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo entity anim tick", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo entity animation playing", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo entity anim playing", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo mob animation tick", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo mob anim tick", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo mob animation playing", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo mob anim playing", ScriptEvent.GEO_ENTITY_ANIM_TICK),
                new AnimEventPrefix("geo entity animation finish", ScriptEvent.GEO_ENTITY_ANIM_FINISH),
                new AnimEventPrefix("geo entity animation end", ScriptEvent.GEO_ENTITY_ANIM_FINISH),
                new AnimEventPrefix("geo entity anim finish", ScriptEvent.GEO_ENTITY_ANIM_FINISH),
                new AnimEventPrefix("geo entity anim end", ScriptEvent.GEO_ENTITY_ANIM_FINISH),
                new AnimEventPrefix("geo mob animation finish", ScriptEvent.GEO_ENTITY_ANIM_FINISH),
                new AnimEventPrefix("geo mob animation end", ScriptEvent.GEO_ENTITY_ANIM_FINISH),
                new AnimEventPrefix("geo mob anim finish", ScriptEvent.GEO_ENTITY_ANIM_FINISH),
                new AnimEventPrefix("geo mob anim end", ScriptEvent.GEO_ENTITY_ANIM_FINISH),

                new AnimEventPrefix("geo block animation start", ScriptEvent.GEO_BLOCK_ANIM_START),
                new AnimEventPrefix("geo block anim start", ScriptEvent.GEO_BLOCK_ANIM_START),
                new AnimEventPrefix("geo block animation tick", ScriptEvent.GEO_BLOCK_ANIM_TICK),
                new AnimEventPrefix("geo block anim tick", ScriptEvent.GEO_BLOCK_ANIM_TICK),
                new AnimEventPrefix("geo block animation playing", ScriptEvent.GEO_BLOCK_ANIM_TICK),
                new AnimEventPrefix("geo block anim playing", ScriptEvent.GEO_BLOCK_ANIM_TICK),
                new AnimEventPrefix("geo block animation finish", ScriptEvent.GEO_BLOCK_ANIM_FINISH),
                new AnimEventPrefix("geo block animation end", ScriptEvent.GEO_BLOCK_ANIM_FINISH),
                new AnimEventPrefix("geo block anim finish", ScriptEvent.GEO_BLOCK_ANIM_FINISH),
                new AnimEventPrefix("geo block anim end", ScriptEvent.GEO_BLOCK_ANIM_FINISH),

                new AnimEventPrefix("geo item animation start", ScriptEvent.GEO_ITEM_ANIM_START),
                new AnimEventPrefix("geo item anim start", ScriptEvent.GEO_ITEM_ANIM_START),
                new AnimEventPrefix("geo item animation tick", ScriptEvent.GEO_ITEM_ANIM_TICK),
                new AnimEventPrefix("geo item anim tick", ScriptEvent.GEO_ITEM_ANIM_TICK),
                new AnimEventPrefix("geo item animation playing", ScriptEvent.GEO_ITEM_ANIM_TICK),
                new AnimEventPrefix("geo item anim playing", ScriptEvent.GEO_ITEM_ANIM_TICK),
                new AnimEventPrefix("geo item animation finish", ScriptEvent.GEO_ITEM_ANIM_FINISH),
                new AnimEventPrefix("geo item animation end", ScriptEvent.GEO_ITEM_ANIM_FINISH),
                new AnimEventPrefix("geo item anim finish", ScriptEvent.GEO_ITEM_ANIM_FINISH),
                new AnimEventPrefix("geo item anim end", ScriptEvent.GEO_ITEM_ANIM_FINISH),

                new AnimEventPrefix("geo prop animation start", ScriptEvent.GEO_PROP_ANIM_START),
                new AnimEventPrefix("geo prop anim start", ScriptEvent.GEO_PROP_ANIM_START),
                new AnimEventPrefix("prop animation start", ScriptEvent.GEO_PROP_ANIM_START),
                new AnimEventPrefix("prop anim start", ScriptEvent.GEO_PROP_ANIM_START),
                new AnimEventPrefix("geo prop animation tick", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("geo prop anim tick", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("geo prop animation playing", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("geo prop anim playing", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("prop animation tick", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("prop anim tick", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("prop animation playing", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("prop anim playing", ScriptEvent.GEO_PROP_ANIM_TICK),
                new AnimEventPrefix("geo prop animation finish", ScriptEvent.GEO_PROP_ANIM_FINISH),
                new AnimEventPrefix("geo prop animation end", ScriptEvent.GEO_PROP_ANIM_FINISH),
                new AnimEventPrefix("geo prop anim finish", ScriptEvent.GEO_PROP_ANIM_FINISH),
                new AnimEventPrefix("geo prop anim end", ScriptEvent.GEO_PROP_ANIM_FINISH),
                new AnimEventPrefix("prop animation finish", ScriptEvent.GEO_PROP_ANIM_FINISH),
                new AnimEventPrefix("prop animation end", ScriptEvent.GEO_PROP_ANIM_FINISH),
                new AnimEventPrefix("prop anim finish", ScriptEvent.GEO_PROP_ANIM_FINISH),
                new AnimEventPrefix("prop anim end", ScriptEvent.GEO_PROP_ANIM_FINISH)
        };
        for (AnimEventPrefix row : table) {
            if (rest.equals(row.prefix) || rest.startsWith(row.prefix + " ")) {
                String tail = rawRest.substring(row.prefix.length()).strip();
                parseKeyed(headerLine, row.event, animEventFilter(tail), body);
                return true;
            }
        }
        return false;
    }

    private static String animEventFilter(String rawTail) {
        String tail = rawTail.strip();
        String low = tail.toLowerCase(Locale.ROOT);
        if (low.startsWith("of ")) {
            tail = tail.substring(3).strip();
        }
        if (tail.isEmpty() || tail.equals("*") || tail.equalsIgnoreCase("any")) {
            return "*";
        }
        // Поддержка одного или нескольких имён через запятую / or: "wave", "salute"
        String[] parts = tail.split("\\s*(?:,|\\bor\\b)\\s*");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            String clean = p.strip();
            if ((clean.startsWith("\"") && clean.endsWith("\"") && clean.length() >= 2)
                    || (clean.startsWith("'") && clean.endsWith("'") && clean.length() >= 2)) {
                clean = clean.substring(1, clean.length() - 1).strip();
            }
            if (!clean.isEmpty()) {
                if (!sb.isEmpty()) sb.append(',');
                sb.append(clean);
            }
        }
        return sb.isEmpty() ? "*" : sb.toString();
    }

    private String vehicleEventFilter(String rawRest) {
        String s = rawRest.strip();
        String low = s.toLowerCase(Locale.ROOT);
        String[] prefixes = {
                "player dismount", "leave vehicle", "enter vehicle", "exit vehicle",
                "vehicle steer", "player steer", "player mount", "dismount", "steer", "mount", "drive", "ride"
        };
        int pLen = 0;
        for (String p : prefixes) {
            if (low.equals(p) || low.startsWith(p + " ")) {
                pLen = p.length();
                break;
            }
        }
        String tail = s.substring(pLen).strip();
        if (tail.toLowerCase(Locale.ROOT).startsWith("of ") || tail.toLowerCase(Locale.ROOT).startsWith("on ")) {
            tail = tail.substring(3).strip();
        }
        if ((tail.startsWith("\"") && tail.endsWith("\"") && tail.length() >= 2)
                || (tail.startsWith("'") && tail.endsWith("'") && tail.length() >= 2)) {
            tail = tail.substring(1, tail.length() - 1).strip();
        }
        return tail.isEmpty() ? "*" : tail;
    }

    private String guiDragFilter(String rawRest) {
        String s = rawRest.strip();
        String low = s.toLowerCase(Locale.ROOT);
        String[] prefixes = {
                "screen drag start", "gui drag start", "gui start drag", "screen drag end", "gui drag end",
                "screen dragging", "gui dragging", "screen drag", "gui drag", "screen drop", "gui drop",
                "drag start", "start drag", "drag end", "drop gui", "drag"
        };
        int pLen = 0;
        for (String p : prefixes) {
            if (low.equals(p) || low.startsWith(p + " ")) {
                pLen = p.length();
                break;
            }
        }
        String tail = s.substring(pLen).strip();
        String tl = tail.toLowerCase(Locale.ROOT);
        if (tl.startsWith("of ") || tl.startsWith("on ")) {
            tail = tail.substring(3).strip();
            tl = tail.toLowerCase(Locale.ROOT);
        }
        if (tl.startsWith("group ")) {
            tail = tail.substring(6).strip();
        } else if (tl.startsWith("element ")) {
            tail = tail.substring(8).strip();
        }
        if ((tail.startsWith("\"") && tail.endsWith("\"") && tail.length() >= 2)
                || (tail.startsWith("'") && tail.endsWith("'") && tail.length() >= 2)) {
            tail = tail.substring(1, tail.length() - 1).strip();
        }
        return tail.isEmpty() ? "*" : tail;
    }

    private Action parseCreateWorldScreen(List<Token> t, boolean hasBlock, List<Line> children) throws ParseException {
        if (t.size() < 5) {
            throw new ParseException("нужно: create world screen \"<id>\" at|in front of <локация|цель> [facing <цель|north|south|east|west>] [hologram [spin [скорость]]] [size WxH]:");
        }
        ExprParser.Parsed idP = ExprParser.parseAtom(t, 3);
        int idx = idP.end();

        Set<String> wsOpts = Set.of("in", "world", "facing", "yaw", "pitch", "size", "resolution", "res",
                "distance", "range", "double_sided", "double-sided", "both_sides",
                "hologram", "billboard", "spin", "auto_rotate", "auto-rotate", "rotating",
                "clickable", "click_mode", "click-mode", "click_filter", "click-filter", "interactive",
                "no_click", "no-click", "non_clickable", "non-clickable",
                "click_sound", "click-sound", "csound", "sound",
                "enter_anim", "open_anim", "in_anim", "idle_anim", "loop_anim", "exit_anim", "close_anim", "out_anim",
                "anim_in", "in_ms", "anim_out", "out_ms", "anim_amp", "amp", "anim_ease", "ease",
                "camera", "cam", "mirror", "cam_yaw", "cam_pitch", "fov", "fps", "cam_res", "cam-res",
                "offset", "cam_offset", "cam-offset", "mirror_offset", "mirror-offset",
                "filter", "looking", "label", "cam_distance", "cam_range");
        boolean targetedBlock = false;
        Target[] atTarget = new Target[1];
        Expression[] atPlace = new Expression[1];
        Expression[] xyz = new Expression[3];

        boolean directInFront = (word(t, idx).equals("in") && word(t, idx + 1).equals("front") && word(t, idx + 2).equals("of"))
                || word(t, idx).equals("behind");
        if (directInFront) {
            boolean behind = word(t, idx).equals("behind");
            int cur = behind ? idx + 1 : idx + 3;
            if (cur >= t.size()) {
                throw new ParseException("ожидается цель или локация после '" + (behind ? "behind" : "in front of") + "'");
            }
            EntityTarget entTgt = null;
            Expression baseLoc = null;
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, cur);
            if (pe != null) {
                entTgt = pe.target();
                cur = pe.end();
                if (word(t, cur).equals("eyes") || word(t, cur).equals("eye") || word(t, cur).equals("head")) {
                    cur++;
                }
            } else {
                ExprParser.Parsed bp = ExprParser.parseAtom(t, cur);
                baseLoc = bp.expression();
                cur = bp.end();
            }
            Expression relDist = new Expression.Literal(2.2D);
            String dw = word(t, cur);
            if (dw.equals("distance") || dw.equals("dist") || dw.equals("by")) {
                ExprParser.Parsed dp = ExprParser.parseAtom(t, cur + 1);
                relDist = dp.expression();
                cur = dp.end();
                if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) {
                    cur++;
                }
            }
            // В create world screen прямой пресет "in front of player [distance N]" ставит экран прямо на уровне глаз!
            atPlace[0] = new Expression.RelativeFrontLocation(entTgt, baseLoc, relDist, behind, true);
            idx = cur;
        } else {
            expectWord(t, idx, "at");
            idx++;
            if (word(t, idx).equals("targeted") && word(t, idx + 1).equals("block")) {
                targetedBlock = true;
                idx += 2;
            } else if ((word(t, idx).equals("in") && word(t, idx + 1).equals("front") && word(t, idx + 2).equals("of"))
                    || word(t, idx).equals("behind")) {
                // at in front of player [distance N] — если после distance идут опции экрана, обрабатываем дистанцию позиционирования аккуратно
                boolean behind = word(t, idx).equals("behind");
                int cur = behind ? idx + 1 : idx + 3;
                EntityTarget entTgt = null;
                Expression baseLoc = null;
                TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, cur);
                if (pe != null) {
                    entTgt = pe.target();
                    cur = pe.end();
                    if (word(t, cur).equals("eyes") || word(t, cur).equals("eye") || word(t, cur).equals("head")) cur++;
                } else {
                    ExprParser.Parsed bp = ExprParser.parseAtom(t, cur);
                    baseLoc = bp.expression();
                    cur = bp.end();
                }
                Expression relDist = new Expression.Literal(2.2D);
                String dw = word(t, cur);
                if (dw.equals("distance") || dw.equals("dist") || dw.equals("by")) {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, cur + 1);
                    relDist = dp.expression();
                    cur = dp.end();
                    if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
                }
                atPlace[0] = new Expression.RelativeFrontLocation(entTgt, baseLoc, relDist, behind, true);
                idx = cur;
            } else {
                idx = parsePositionClause(t, idx, atTarget, atPlace, xyz, wsOpts);
            }
        }

        Expression worldExpr = null, yawExpr = null, pitchExpr = null, distExpr = null;
        String[] facingCard = new String[1];
        EntityTarget[] facingEnt = new EntityTarget[1];
        Expression[] facingPlc = new Expression[1];
        float worldW = 3.0f, worldH = 2.0f;
        int resW = 360, resH = 240;
        boolean doubleSided = false;
        byte hologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE;
        Expression spinSpeedExpr = null;
        String wClickMode = "";
        Expression wClickSoundExpr = null;
        String wEnter = "", wIdle = "", wExit = "", wEase = "";
        int wInMs = com.scriptcraft.screen.ScreenAnim.DEFAULT_IN_MS;
        int wOutMs = com.scriptcraft.screen.ScreenAnim.DEFAULT_OUT_MS;
        float wAmp = 1.0f;

        boolean hasCamSpec = false;
        boolean camIsMirror = false;
        boolean camMirrorOffset = false;
        boolean inCamClause = false;
        boolean camResExplicit = false;
        boolean resExplicit = false;
        Expression camSrcPlace = null, camX = null, camY = null, camZ = null;
        Expression camYawE = null, camPitchE = null;
        Expression camLookPlace = null, camLookX = null, camLookY = null, camLookZ = null;
        float camFov = com.scriptcraft.screen.CameraElement.DEFAULT_FOV;
        int camFps = com.scriptcraft.screen.CameraElement.DEFAULT_FPS;
        int camResW = com.scriptcraft.screen.CameraElement.DEFAULT_RES_W;
        int camResH = com.scriptcraft.screen.CameraElement.DEFAULT_RES_H;
        Expression camFilterE = null, camLabelE = null;
        float camMaxDist = com.scriptcraft.screen.CameraElement.DEFAULT_MAX_DIST;

        while (idx < t.size()) {
            String w = word(t, idx);
            switch (w) {
                case "in" -> {
                    idx++;
                    if (word(t, idx).equals("world")) idx++;
                    ExprParser.Parsed wp = ExprParser.parseAtom(t, idx);
                    worldExpr = wp.expression();
                    idx = wp.end();
                }
                case "world" -> {
                    ExprParser.Parsed wp = ExprParser.parseAtom(t, idx + 1);
                    worldExpr = wp.expression();
                    idx = wp.end();
                }
                case "facing" -> {
                    inCamClause = false;
                    idx = parseFacingClause(t, idx + 1, wsOpts, facingCard, facingEnt, facingPlc);
                }
                case "yaw" -> {
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, idx + 1);
                    if (inCamClause) camYawE = yp.expression();
                    else yawExpr = yp.expression();
                    idx = yp.end();
                }
                case "pitch" -> {
                    ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                    if (inCamClause) camPitchE = pp.expression();
                    else pitchExpr = pp.expression();
                    idx = pp.end();
                }
                case "cam_yaw" -> {
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, idx + 1);
                    camYawE = yp.expression();
                    idx = yp.end();
                }
                case "cam_pitch" -> {
                    ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                    camPitchE = pp.expression();
                    idx = pp.end();
                }
                case "camera", "cam" -> {
                    boolean keepMirror = camIsMirror;
                    hasCamSpec = true;
                    camIsMirror = keepMirror;
                    inCamClause = true;
                    idx++;
                    String nxt = word(t, idx);
                    if (keepMirror && (nxt.equals("offset") || nxt.equals("cam_offset") || nxt.equals("cam-offset"))) {
                        ExprParser.Parsed ox = ExprParser.parseAtom(t, idx + 1);
                        ExprParser.Parsed oy = ExprParser.parseAtom(t, ox.end());
                        ExprParser.Parsed oz = ExprParser.parseAtom(t, oy.end());
                        camX = ox.expression();
                        camY = oy.expression();
                        camZ = oz.expression();
                        camSrcPlace = null;
                        camMirrorOffset = true;
                        idx = oz.end();
                        break;
                    }
                    if (nxt.equals("at") || nxt.equals("from") || nxt.equals("to")) {
                        idx++;
                    }
                    String cw = word(t, idx);
                    if (cw.equals("npc") || cw.equals("player") || cw.equals("entity")) {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: camera at " + cw + " \"<имя>\"");
                        camSrcPlace = new Expression.Literal(cw + ":" + t.get(idx + 1).value());
                        camMirrorOffset = false;
                        idx += 2;
                    } else if (cw.equals("self")) {
                        camSrcPlace = new Expression.Literal("self");
                        camMirrorOffset = false;
                        idx++;
                    } else if (idx + 2 < t.size() && !wsOpts.contains(cw)
                            && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))
                            && !wsOpts.contains(word(t, idx + 1)) && !wsOpts.contains(word(t, idx + 2))) {
                        ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                        ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                        ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                        camX = xp.expression();
                        camY = yp.expression();
                        camZ = zp.expression();
                        camMirrorOffset = false;
                        idx = zp.end();
                    } else if (idx < t.size() && !wsOpts.contains(cw)) {
                        ExprParser.Parsed sp = ExprParser.parseAtom(t, idx);
                        camSrcPlace = sp.expression();
                        camMirrorOffset = false;
                        idx = sp.end();
                    }
                }
                case "mirror" -> {
                    hasCamSpec = true;
                    camIsMirror = true;
                    inCamClause = true;
                    idx++;
                    String mw = word(t, idx);
                    if (mw.equals("at") || mw.equals("from")) {
                        idx++;
                        String cw = word(t, idx);
                        if (cw.equals("npc") || cw.equals("player") || cw.equals("entity")) {
                            if (idx + 1 >= t.size()) throw new ParseException("нужно: mirror at " + cw + " \"<имя>\"");
                            camSrcPlace = new Expression.Literal(cw + ":" + t.get(idx + 1).value());
                            camMirrorOffset = false;
                            idx += 2;
                        } else if (cw.equals("self")) {
                            camSrcPlace = new Expression.Literal("self");
                            camMirrorOffset = false;
                            idx++;
                        } else if (idx + 2 < t.size() && !wsOpts.contains(cw)
                                && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))
                                && !wsOpts.contains(word(t, idx + 1)) && !wsOpts.contains(word(t, idx + 2))) {
                            ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                            ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                            ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                            camX = xp.expression();
                            camY = yp.expression();
                            camZ = zp.expression();
                            camMirrorOffset = false;
                            idx = zp.end();
                        } else if (idx < t.size() && !wsOpts.contains(cw)) {
                            ExprParser.Parsed sp = ExprParser.parseAtom(t, idx);
                            camSrcPlace = sp.expression();
                            camMirrorOffset = false;
                            idx = sp.end();
                        }
                    }
                }
                case "offset", "cam_offset", "cam-offset", "mirror_offset", "mirror-offset" -> {
                    ExprParser.Parsed ox = ExprParser.parseAtom(t, idx + 1);
                    ExprParser.Parsed oy = ExprParser.parseAtom(t, ox.end());
                    ExprParser.Parsed oz = ExprParser.parseAtom(t, oy.end());
                    camX = ox.expression();
                    camY = oy.expression();
                    camZ = oz.expression();
                    camSrcPlace = null;
                    camMirrorOffset = true;
                    hasCamSpec = true;
                    camIsMirror = true;
                    inCamClause = true;
                    idx = oz.end();
                }
                case "looking" -> {
                    idx++;
                    if (word(t, idx).equals("at")) idx++;
                    String lw = word(t, idx);
                    if (lw.equals("npc") || lw.equals("player") || lw.equals("entity")) {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: looking at " + lw + " \"<имя>\"");
                        camLookPlace = new Expression.Literal(lw + ":" + t.get(idx + 1).value());
                        idx += 2;
                    } else if (lw.equals("self")) {
                        camLookPlace = new Expression.Literal("self");
                        idx++;
                    } else if (idx + 2 < t.size() && !wsOpts.contains(lw)
                            && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))
                            && !wsOpts.contains(word(t, idx + 1)) && !wsOpts.contains(word(t, idx + 2))) {
                        ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                        ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                        ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                        camLookX = xp.expression();
                        camLookY = yp.expression();
                        camLookZ = zp.expression();
                        idx = zp.end();
                    } else if (idx < t.size()) {
                        ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                        camLookPlace = lp.expression();
                        idx = lp.end();
                    }
                }
                case "fov" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: fov <25..130>");
                    camFov = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "fps" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: fps <1..60>");
                    camFps = Math.max(1, Math.min(60, parseInt(t.get(idx + 1).value())));
                    idx += 2;
                }
                case "cam_res", "cam-res" -> {
                    if (idx + 1 >= t.size() || !t.get(idx + 1).value().toLowerCase(Locale.ROOT).contains("x")) {
                        throw new ParseException("нужно: cam_res ШИРИНАxВЫСОТА, например cam_res 512x512");
                    }
                    String[] sp = t.get(idx + 1).value().toLowerCase(Locale.ROOT).split("x", 2);
                    camResW = Math.max(64, Math.min(1024, (int) Math.round(parseDouble(sp[0]))));
                    camResH = Math.max(64, Math.min(1024, (int) Math.round(parseDouble(sp[1]))));
                    camResExplicit = true;
                    idx += 2;
                }
                case "filter" -> {
                    ExprParser.Parsed fp = ExprParser.parseAtom(t, idx + 1);
                    camFilterE = fp.expression();
                    idx = fp.end();
                }
                case "label" -> {
                    ExprParser.Parsed lp = ExprParser.parseAtom(t, idx + 1);
                    camLabelE = lp.expression();
                    idx = lp.end();
                }
                case "cam_distance", "cam_range" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: cam_distance <блоки>");
                    camMaxDist = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "size" -> {
                    if (idx + 1 >= t.size() || !t.get(idx + 1).value().toLowerCase(Locale.ROOT).contains("x")) {
                        throw new ParseException("нужно: size ШИРИНАxВЫСОТА в блоках, например size 3x2");
                    }
                    String[] sp = t.get(idx + 1).value().toLowerCase(Locale.ROOT).split("x", 2);
                    worldW = (float) parseDouble(sp[0]);
                    worldH = (float) parseDouble(sp[1]);
                    resW = Math.max(120, Math.round(worldW * 120f));
                    resH = Math.max(80, Math.round(worldH * 120f));
                    idx += 2;
                }
                case "resolution", "res" -> {
                    if (idx + 1 >= t.size() || !t.get(idx + 1).value().toLowerCase(Locale.ROOT).contains("x")) {
                        throw new ParseException("нужно: resolution ШИРИНАxВЫСОТА в пикселях, например resolution 512x512");
                    }
                    String[] sp = t.get(idx + 1).value().toLowerCase(Locale.ROOT).split("x", 2);
                    int pw = (int) Math.round(parseDouble(sp[0]));
                    int ph = (int) Math.round(parseDouble(sp[1]));
                    if (inCamClause) {
                        camResW = Math.max(64, Math.min(1024, pw));
                        camResH = Math.max(64, Math.min(1024, ph));
                        camResExplicit = true;
                        if (!resExplicit) {
                            resW = Math.max(64, Math.min(2048, pw));
                            resH = Math.max(64, Math.min(2048, ph));
                        }
                    } else {
                        resW = Math.max(64, Math.min(2048, pw));
                        resH = Math.max(64, Math.min(2048, ph));
                        resExplicit = true;
                    }
                    idx += 2;
                }
                case "distance", "range" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    distExpr = dp.expression();
                    idx = dp.end();
                }
                case "double_sided", "double-sided", "both_sides" -> {
                    doubleSided = true;
                    idx++;
                }
                case "hologram", "billboard" -> {
                    idx++;
                    String sub = word(t, idx);
                    if (sub.equals("off") || sub.equals("false") || sub.equals("none")) {
                        hologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE;
                        idx++;
                    } else if (sub.equals("vertical") || sub.equals("yaw")) {
                        hologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_VERTICAL;
                        doubleSided = true;
                        idx++;
                    } else if (sub.equals("billboard") || sub.equals("camera") || sub.equals("look") || sub.equals("true") || sub.equals("on")) {
                        hologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD;
                        doubleSided = true;
                        idx++;
                    } else if (sub.equals("spin") || sub.equals("rotate") || sub.equals("rotating")) {
                        hologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                        doubleSided = true;
                        idx++;
                        if (idx < t.size() && !wsOpts.contains(word(t, idx)) && looksNumericOrVar(t.get(idx))) {
                            spinSpeedExpr = expression(t.get(idx));
                            idx++;
                        }
                    } else if (idx < t.size() && !wsOpts.contains(sub) && looksNumericOrVar(t.get(idx))) {
                        hologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                        doubleSided = true;
                        spinSpeedExpr = expression(t.get(idx));
                        idx++;
                    } else {
                        // По умолчанию "hologram" у 3D-экрана включает авто-поворот на месте вокруг оси Y (голограмма),
                        // а "billboard" — слежение лицом за камерой игрока!
                        hologramMode = w.equals("billboard")
                                ? com.scriptcraft.screen.WorldScreenEntry.HOLO_BILLBOARD
                                : com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                        doubleSided = true;
                    }
                }
                case "spin", "auto_rotate", "auto-rotate", "rotating" -> {
                    hologramMode = com.scriptcraft.screen.WorldScreenEntry.HOLO_SPIN;
                    doubleSided = true;
                    idx++;
                    if (idx < t.size() && !wsOpts.contains(word(t, idx)) && looksNumericOrVar(t.get(idx))) {
                        spinSpeedExpr = expression(t.get(idx));
                        idx++;
                    }
                }
                case "enter_anim", "open_anim", "in_anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: enter_anim <имя>");
                    wEnter = t.get(idx + 1).value();
                    idx += 2;
                }
                case "idle_anim", "loop_anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: idle_anim <имя>");
                    wIdle = t.get(idx + 1).value();
                    idx += 2;
                }
                case "exit_anim", "close_anim", "out_anim" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: exit_anim <имя>");
                    wExit = t.get(idx + 1).value();
                    idx += 2;
                }
                case "anim_in", "in_ms" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_in <мс>");
                    wInMs = (int) Math.round(parseDouble(t.get(idx + 1).value()));
                    idx += 2;
                }
                case "anim_out", "out_ms" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_out <мс>");
                    wOutMs = (int) Math.round(parseDouble(t.get(idx + 1).value()));
                    idx += 2;
                }
                case "anim_amp", "amp" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_amp <число>");
                    wAmp = (float) parseDouble(t.get(idx + 1).value());
                    idx += 2;
                }
                case "clickable", "click_mode", "click-mode", "click_filter", "click-filter", "interactive" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: clickable auto|all|none|\"button,list,...\"");
                    wClickMode = t.get(idx + 1).value().strip();
                    idx += 2;
                }
                case "no_click", "no-click", "non_clickable", "non-clickable" -> {
                    wClickMode = "none";
                    idx++;
                }
                case "click_sound", "click-sound", "csound", "sound" -> {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    wClickSoundExpr = sp.expression();
                    idx = sp.end();
                }
                case "anim_ease", "ease" -> {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: anim_ease <ease_out|spring|smooth|bounce|linear>");
                    wEase = t.get(idx + 1).value();
                    idx += 2;
                }
                default -> throw new ParseException("неизвестный параметр create world screen: '" + t.get(idx).value() + "'");
            }
        }
        if (!hasCamSpec && (!hasBlock || children.isEmpty())) {
            throw new ParseException("у 'create world screen' нет элементов: допишите двоеточие и элементы с отступом (или укажите camera / mirror)");
        }
        List<ScreenElement> elements = new ArrayList<>();
        if (hasBlock && !children.isEmpty()) {
            for (ParsedElement pe : parseScreenBody(children)) {
                elements.add(pe.element());
            }
        }
        if (hasCamSpec && !camResExplicit && resExplicit) {
            camResW = Math.max(64, Math.min(1024, resW));
            camResH = Math.max(64, Math.min(1024, resH));
        }
        Actions.WorldCameraSpec camSpec = hasCamSpec
                ? new Actions.WorldCameraSpec(camIsMirror, camMirrorOffset, camSrcPlace, camX, camY, camZ,
                        camYawE, camPitchE, camLookPlace, camLookX, camLookY, camLookZ,
                        camFov, camFps, camResW, camResH, camFilterE, camMaxDist, camLabelE)
                : null;
        var wsAnim = new com.scriptcraft.screen.ScreenAnim(wEnter, wIdle, wExit, wInMs, wOutMs, wAmp, wEase);
        return new Actions.CreateWorldScreen(
                idP.expression(), atTarget[0], atPlace[0], xyz[0], xyz[1], xyz[2],
                targetedBlock, worldExpr, yawExpr, pitchExpr, facingCard[0], facingEnt[0], facingPlc[0],
                worldW, worldH, resW, resH, distExpr, doubleSided, elements, wsAnim,
                hologramMode, spinSpeedExpr, wClickMode, wClickSoundExpr, camSpec);
    }

    private static boolean isVisPartWord(String w) {
        return w.equals("nametag") || w.equals("nametags") || w.equals("nameplate") || w.equals("nameplates")
                || w.equals("shadow") || w.equals("shadows");
    }

    private boolean isEntityVisibilityCommand(List<Token> t) {
        String w1 = word(t, 1);
        if (isVisPartWord(w1)) return true;
        if (w1.equals("all")) {
            String w2 = word(t, 2);
            if (isVisPartWord(w2)) return true;
            if ((w2.equals("player") || w2.equals("players") || w2.equals("entity") || w2.equals("entities"))
                    && isVisPartWord(word(t, 3))) {
                return true;
            }
        }
        return false;
    }

    private Action parseEntityVisibilityAction(List<Token> t, String mode) throws ParseException {
        int cur = 1;
        boolean bulkAll = false;
        boolean bulkPlayersOnly = false;
        if (word(t, cur).equals("all")) {
            bulkAll = true;
            cur++;
            String next = word(t, cur);
            if (next.equals("player") || next.equals("players")) {
                bulkPlayersOnly = true;
                cur++;
            } else if (next.equals("entity") || next.equals("entities")) {
                cur++;
            }
        }

        boolean wantNametag = false;
        boolean wantShadow = false;
        String p1 = word(t, cur);
        if (p1.startsWith("nametag") || p1.startsWith("nameplate")) {
            wantNametag = true;
            cur++;
        } else if (p1.startsWith("shadow")) {
            wantShadow = true;
            cur++;
        } else {
            throw new ParseException("нужно: " + mode + " nametag|shadow [of <сущность>] [from <игрок>]");
        }

        if (word(t, cur).equals("and") && isVisPartWord(word(t, cur + 1))) {
            String p2 = word(t, cur + 1);
            if (p2.startsWith("nametag") || p2.startsWith("nameplate")) wantNametag = true;
            else if (p2.startsWith("shadow")) wantShadow = true;
            cur += 2;
        }

        EntityTarget entityTarget = null;
        Target viewerTarget = null;

        if (!bulkAll && cur < t.size()) {
            String prep = word(t, cur);
            if (prep.equals("of")) {
                cur++;
                if (word(t, cur).equals("all") && (word(t, cur + 1).equals("players") || word(t, cur + 1).equals("player"))) {
                    bulkAll = true;
                    bulkPlayersOnly = true;
                    cur += 2;
                } else if (word(t, cur).equals("all") && (word(t, cur + 1).equals("entities") || word(t, cur + 1).equals("mobs"))) {
                    bulkAll = true;
                    cur += 2;
                } else {
                    TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, cur);
                    if (ep == null) {
                        throw new ParseException("нужно указать цель после 'of' (например: player, npc \"guard\", targeted entity)");
                    }
                    entityTarget = ep.target();
                    cur = ep.end();
                }
            } else if (!prep.equals("from") && !prep.equals("for") && !prep.equals("to")) {
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, cur);
                if (ep != null) {
                    entityTarget = ep.target();
                    cur = ep.end();
                }
            }
        }

        if (cur < t.size()) {
            String vPrep = word(t, cur);
            if (vPrep.equals("from") || vPrep.equals("for") || vPrep.equals("to")) {
                cur++;
                if (word(t, cur).equals("everyone") || (word(t, cur).equals("all") && word(t, cur + 1).equals("players"))) {
                    viewerTarget = new Target.All();
                    cur += word(t, cur).equals("everyone") ? 1 : 2;
                } else {
                    TargetParser.Parsed vp = TargetParser.parse(t, cur);
                    if (vp == null) {
                        throw new ParseException("нужно указать зрителя после '" + vPrep + "' (например: player, all players, \"Steve\")");
                    }
                    viewerTarget = vp.target();
                    cur = vp.end();
                }
            }
        }

        if (!bulkAll && entityTarget == null) {
            if ("reset".equals(mode) && viewerTarget == null) {
                bulkAll = true;
            } else {
                entityTarget = new EntityTarget.Players(new Target.Self());
            }
        }

        return new Actions.EntityVisibilityAction(mode, wantNametag, wantShadow, bulkAll, bulkPlayersOnly, entityTarget, viewerTarget);
    }

    @Nullable
    private Action tryParseV126Action(List<Token> t) throws ParseException {
        String head = word(t, 0);
        String w1 = word(t, 1);
        String w2 = word(t, 2);

        // 0. Универсальные радиусные операции над блоками:
        //    set block[s] in radius <R> of <center> to <block> [replacing <filter>] [sphere|cube|hollow]
        //    break block[s] in radius <R> of <center> [replacing|matching <filter>] [naturally|with drops] [sphere|cube]
        if ((head.equals("set") || head.equals("break"))
                && (w1.equals("block") || w1.equals("blocks"))
                && ((w2.equals("in") && word(t, 3).equals("radius")) || w2.equals("within"))) {
            return parseRadiusBlocksAction(t, head.equals("break"));
        }

        // 1. Мировые 3D-экраны (удаление, очистка, мутации элементов)
        if ((head.equals("remove") || head.equals("delete"))
                && (w1.equals("world") || w1.equals("3d")) && w2.equals("screen") && t.size() >= 4) {
            ExprParser.Parsed idP = ExprParser.parse(t, 3);
            return new Actions.MutateWorldScreen("remove", idP.expression(), null, null);
        }
        if (head.equals("clear")
                && (((w1.equals("world") || w1.equals("3d")) && (w2.equals("screens") || w2.equals("screen")))
                || (w1.equals("all") && (w2.equals("world") || w2.equals("3d")) && (word(t, 3).equals("screens") || word(t, 3).equals("screen"))))) {
            return new Actions.MutateWorldScreen("clear_all", new Expression.Literal(""), null, null);
        }
        if (head.equals("set") && (w1.equals("camera") || w1.equals("cam") || w1.equals("mirror"))
                && w2.equals("of") && (word(t, 3).equals("world") || word(t, 3).equals("3d")) && word(t, 4).equals("screen")) {
            boolean isMirror = w1.equals("mirror");
            ExprParser.Parsed scrP = ExprParser.parseAtom(t, 5);
            int cur = scrP.end();
            Expression elExpr = null;
            if (word(t, cur).equals("element")) {
                ExprParser.Parsed elP = ExprParser.parseAtom(t, cur + 1);
                elExpr = elP.expression();
                cur = elP.end();
            }
            Set<String> camStop = Set.of("yaw", "pitch", "looking", "look", "fov", "fps", "res", "resolution", "cam_res", "cam-res",
                    "filter", "label", "title",
                    "offset", "cam_offset", "cam-offset", "mirror_offset", "mirror-offset", "camera", "cam");
            boolean mirrorOffset = false;
            Expression srcPlace = null, cx = null, cy = null, cz = null;
            Expression yawE = null, pitchE = null;
            Expression lookPlace = null, lx = null, ly = null, lz = null;
            float fov = 0f;
            int fps = 0;
            int camResW2 = 0, camResH2 = 0;
            Expression filterE = null, labelE = null;
            boolean hasExplicitPosPrefix = word(t, cur).equals("to") || word(t, cur).equals("at") || word(t, cur).equals("from")
                    || (isMirror && (word(t, cur).equals("camera") || word(t, cur).equals("cam")));
            if (!isMirror || hasExplicitPosPrefix) {
                if (isMirror && (word(t, cur).equals("camera") || word(t, cur).equals("cam"))) {
                    cur++;
                }
                if (word(t, cur).equals("to") || word(t, cur).equals("at") || word(t, cur).equals("from")) {
                    cur++;
                }
                String sw = word(t, cur);
                if (sw.equals("npc") || sw.equals("player") || sw.equals("entity")) {
                    if (cur + 1 >= t.size()) throw new ParseException("нужно: set camera/mirror of world screen \"<id>\" to " + sw + " \"<имя>\"");
                    srcPlace = new Expression.Literal(sw + ":" + t.get(cur + 1).value());
                    cur += 2;
                } else if (sw.equals("self")) {
                    srcPlace = new Expression.Literal("self");
                    cur++;
                } else if (cur + 2 < t.size() && !camStop.contains(sw)
                        && looksNumericOrVar(t.get(cur)) && looksNumericOrVar(t.get(cur + 1)) && looksNumericOrVar(t.get(cur + 2))
                        && !camStop.contains(word(t, cur + 1)) && !camStop.contains(word(t, cur + 2))) {
                    ExprParser.Parsed xp = ExprParser.parseAtom(t, cur);
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                    ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                    cx = xp.expression();
                    cy = yp.expression();
                    cz = zp.expression();
                    cur = zp.end();
                } else if (cur < t.size() && !camStop.contains(sw)) {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, cur);
                    srcPlace = sp.expression();
                    cur = sp.end();
                }
            }
            while (cur < t.size()) {
                String kw = word(t, cur);
                switch (kw) {
                    case "offset", "cam_offset", "cam-offset", "mirror_offset", "mirror-offset" -> {
                        ExprParser.Parsed ox = ExprParser.parseAtom(t, cur + 1);
                        ExprParser.Parsed oy = ExprParser.parseAtom(t, ox.end());
                        ExprParser.Parsed oz = ExprParser.parseAtom(t, oy.end());
                        cx = ox.expression();
                        cy = oy.expression();
                        cz = oz.expression();
                        srcPlace = null;
                        mirrorOffset = true;
                        cur = oz.end();
                    }
                    case "camera", "cam" -> {
                        cur++;
                        if (word(t, cur).equals("at") || word(t, cur).equals("from") || word(t, cur).equals("to")) cur++;
                        String sw = word(t, cur);
                        if (sw.equals("npc") || sw.equals("player") || sw.equals("entity")) {
                            if (cur + 1 >= t.size()) throw new ParseException("нужно: camera at " + sw + " \"<имя>\"");
                            srcPlace = new Expression.Literal(sw + ":" + t.get(cur + 1).value());
                            mirrorOffset = false;
                            cur += 2;
                        } else if (sw.equals("self")) {
                            srcPlace = new Expression.Literal("self");
                            mirrorOffset = false;
                            cur++;
                        } else if (cur + 2 < t.size() && !camStop.contains(sw)
                                && looksNumericOrVar(t.get(cur)) && looksNumericOrVar(t.get(cur + 1)) && looksNumericOrVar(t.get(cur + 2))
                                && !camStop.contains(word(t, cur + 1)) && !camStop.contains(word(t, cur + 2))) {
                            ExprParser.Parsed xp = ExprParser.parseAtom(t, cur);
                            ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                            ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                            cx = xp.expression();
                            cy = yp.expression();
                            cz = zp.expression();
                            mirrorOffset = false;
                            cur = zp.end();
                        } else if (cur < t.size() && !camStop.contains(sw)) {
                            ExprParser.Parsed sp = ExprParser.parseAtom(t, cur);
                            srcPlace = sp.expression();
                            mirrorOffset = false;
                            cur = sp.end();
                        }
                    }
                    case "yaw" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, cur + 1); yawE = p.expression(); cur = p.end(); }
                    case "pitch" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, cur + 1); pitchE = p.expression(); cur = p.end(); }
                    case "looking", "look" -> {
                        cur++;
                        if (word(t, cur).equals("at")) cur++;
                        String lw = word(t, cur);
                        if (lw.equals("npc") || lw.equals("player") || lw.equals("entity")) {
                            if (cur + 1 >= t.size()) throw new ParseException("нужно: looking at " + lw + " \"<имя>\"");
                            lookPlace = new Expression.Literal(lw + ":" + t.get(cur + 1).value());
                            cur += 2;
                        } else if (lw.equals("self")) {
                            lookPlace = new Expression.Literal("self");
                            cur++;
                        } else if (cur + 2 < t.size() && !camStop.contains(lw)
                                && looksNumericOrVar(t.get(cur)) && looksNumericOrVar(t.get(cur + 1)) && looksNumericOrVar(t.get(cur + 2))
                                && !camStop.contains(word(t, cur + 1)) && !camStop.contains(word(t, cur + 2))) {
                            ExprParser.Parsed xp = ExprParser.parseAtom(t, cur);
                            ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                            ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                            lx = xp.expression();
                            ly = yp.expression();
                            lz = zp.expression();
                            cur = zp.end();
                        } else if (cur < t.size()) {
                            ExprParser.Parsed lp = ExprParser.parseAtom(t, cur);
                            lookPlace = lp.expression();
                            cur = lp.end();
                        }
                    }
                    case "fov" -> { fov = (float) parseDouble(t.get(cur + 1).value()); cur += 2; }
                    case "fps" -> { fps = Math.max(1, Math.min(60, parseInt(t.get(cur + 1).value()))); cur += 2; }
                    case "res", "resolution", "cam_res", "cam-res" -> {
                        if (cur + 1 >= t.size() || !t.get(cur + 1).value().toLowerCase(Locale.ROOT).contains("x")) {
                            throw new ParseException("нужно: res ШИРИНАxВЫСОТА, например res 512x512");
                        }
                        String[] sp = t.get(cur + 1).value().toLowerCase(Locale.ROOT).split("x", 2);
                        camResW2 = Math.max(64, Math.min(1024, (int) Math.round(parseDouble(sp[0]))));
                        camResH2 = Math.max(64, Math.min(1024, (int) Math.round(parseDouble(sp[1]))));
                        cur += 2;
                    }
                    case "filter" -> { ExprParser.Parsed fp = ExprParser.parseAtom(t, cur + 1); filterE = fp.expression(); cur = fp.end(); }
                    case "label", "title" -> { ExprParser.Parsed lp = ExprParser.parseAtom(t, cur + 1); labelE = lp.expression(); cur = lp.end(); }
                    default -> throw new ParseException("неизвестный параметр set camera/mirror of world screen: '" + t.get(cur).value() + "'");
                }
            }
            var spec = new Actions.WorldCameraSpec(isMirror, mirrorOffset, srcPlace, cx, cy, cz, yawE, pitchE,
                    lookPlace, lx, ly, lz, fov, fps, camResW2, camResH2, filterE, 0f, labelE);
            return new Actions.SetWorldScreenCamera(scrP.expression(), elExpr, spec);
        }
        if (head.equals("set") && (w1.equals("text") || w1.equals("value"))
                && w2.equals("of") && (word(t, 3).equals("world") || word(t, 3).equals("3d")) && word(t, 4).equals("screen")) {
            ExprParser.Parsed scrP = ExprParser.parseAtom(t, 5);
            int cur = scrP.end();
            if (word(t, cur).equals("element")) cur++;
            ExprParser.Parsed elP = ExprParser.parseAtom(t, cur);
            cur = elP.end();
            expectWord(t, cur, "to");
            ExprParser.Parsed valP = ExprParser.parse(t, cur + 1);
            return new Actions.MutateWorldScreen(w1, scrP.expression(), elP.expression(), valP.expression());
        }
        if ((head.equals("show") || head.equals("hide"))
                && (w1.equals("world") || w1.equals("3d")) && w2.equals("screen") && t.size() >= 5) {
            ExprParser.Parsed scrP = ExprParser.parseAtom(t, 3);
            int cur = scrP.end();
            if (word(t, cur).equals("element")) cur++;
            ExprParser.Parsed elP = ExprParser.parseAtom(t, cur);
            return new Actions.MutateWorldScreen("visible", scrP.expression(), elP.expression(),
                    new Expression.Literal(Boolean.toString(head.equals("show"))));
        }

        // 2. Универсальный 3D Raycast
        if (head.equals("raycast")) {
            return parseRaycastAction(t);
        }

        // 3. Посадка (ride/mount/sit/seat), высадка (dismount/eject) и вождение (drive vehicle)
        if (head.equals("dismount") && w1.equals("seat") && t.size() >= 4) {
            ExprParser.Parsed sp = ExprParser.parseAtom(t, 2);
            int idx = sp.end();
            if (word(t, idx).equals("from") || word(t, idx).equals("of")) idx++;
            TargetParser.ParsedEntity veh = TargetParser.parseEntity(t, idx);
            if (veh == null) throw new ParseException("нужно: dismount seat <номер|имя> from <транспорт>");
            return new Effects.MountAction("dismount_seat", veh.target(), veh.target(), false, null, null, null, null, null,
                    null, null, null, null, null, false, sp.expression());
        }
        if (head.equals("dismount") && t.size() >= 2) {
            TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, 1);
            if (ent == null || ent.end() != t.size()) {
                throw new ParseException("нужно: dismount <игрок/сущность>");
            }
            return new Effects.MountAction("dismount", ent.target(), null, false, null, null, null, null, null, null);
        }
        if (head.equals("eject") && (w1.equals("passengers") || w1.equals("passenger"))) {
            int at = 2;
            if (word(t, at).equals("of") || word(t, at).equals("from")) at++;
            TargetParser.ParsedEntity ent = TargetParser.parseEntity(t, at);
            if (ent == null || ent.end() != t.size()) {
                throw new ParseException("нужно: eject passengers of <сущность>");
            }
            return new Effects.MountAction("eject", ent.target(), null, false, null, null, null, null, null, null);
        }
        if (head.equals("make") && !w1.equals("npc")) {
            TargetParser.ParsedEntity rider = TargetParser.parseEntity(t, 1);
            if (rider != null && (word(t, rider.end()).equals("ride") || word(t, rider.end()).equals("sit") || word(t, rider.end()).equals("mount"))) {
                int at = rider.end() + 1;
                if (word(t, at).equals("on") || word(t, at).equals("in")) at++;
                return parseMountTarget(rider.target(), t, at, false);
            }
        }
        if ((head.equals("mount") || head.equals("sit") || head.equals("seat")) && t.size() >= 2) {
            TargetParser.ParsedEntity rider = TargetParser.parseEntity(t, 1);
            if (rider != null) {
                String nextW = word(t, rider.end());
                if (nextW.equals("on") || nextW.equals("in") || nextW.equals("at")) {
                    return parseMountTarget(rider.target(), t, rider.end() + 1, head.equals("sit") && nextW.equals("at"));
                }
                if (head.equals("sit") && (rider.end() == t.size()
                        || nextW.equals("offset") || nextW.equals("y_offset") || nextW.equals("seat_y")
                        || nextW.equals("facing") || nextW.equals("face") || nextW.equals("yaw")
                        || nextW.equals("pitch") || nextW.equals("lock_rotation") || nextW.equals("lock-rotation")
                        || nextW.equals("fixed_yaw") || nextW.equals("fixed-yaw") || nextW.equals("with"))) {
                    return parseMountOptionsOnly(rider.target(), t, rider.end());
                }
            }
        }
        if (head.equals("drive") && w1.equals("vehicle")) {
            int idx = 2;
            Target driver = new Target.Self();
            if (word(t, idx).equals("of") || word(t, idx).equals("for")) {
                Set<String> dOpts = Set.of("with", "speed", "turn_speed", "turn-speed", "turn", "step_height", "step-height", "step");
                int stopAt = t.size();
                for (int k = idx + 1; k < t.size(); k++) {
                    if (!t.get(k).quoted() && dOpts.contains(word(t, k))) {
                        stopAt = k;
                        break;
                    }
                }
                driver = TargetParser.parseWhole(t.subList(0, stopAt), idx + 1, "drive vehicle of player speed 0.8");
                idx = stopAt;
            }
            Expression spd = new Expression.Literal(0.75D);
            Expression turn = null;
            Expression step = null;
            while (idx < t.size()) {
                String kw = word(t, idx);
                if (kw.equals("with")) { idx++; continue; }
                switch (kw) {
                    case "speed" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); spd = p.expression(); idx = p.end(); }
                    case "turn_speed", "turn-speed", "turn" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); turn = p.expression(); idx = p.end(); }
                    case "step_height", "step-height", "step" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); step = p.expression(); idx = p.end(); }
                    default -> throw new ParseException("неизвестный параметр drive vehicle: '" + t.get(idx).value() + "'");
                }
            }
            return new Effects.DriveVehicleAction(driver, spd, turn, step);
        }

        // 4. Масштаб (scale + visual + hitbox), reach, gravity, step height
        if (head.equals("set")) {
            TargetParser.Parsed poss = TargetParser.parsePossessive(t, 1);
            if (poss != null) {
                int p = poss.end();
                String prop = word(t, p);
                if (prop.equals("scale") && word(t, p + 1).equals("to") && p + 2 < t.size()) {
                    ExprParser.Parsed val = ExprParser.parse(t, p + 2);
                    return new Effects.ScaleHitboxAction("scale", new EntityTarget.Players(poss.target()),
                            val.expression(), null, -1f, -1f, null, null, null);
                }
                if (prop.equals("visual") && word(t, p + 1).equals("scale") && word(t, p + 2).equals("to") && p + 3 < t.size()) {
                    ExprParser.Parsed val = ExprParser.parse(t, p + 3);
                    return new Effects.ScaleHitboxAction("visual", new EntityTarget.Players(poss.target()),
                            null, val.expression(), -1f, -1f, null, null, null);
                }
                if ((prop.equals("reach") || prop.equals("gravity")) && word(t, p + 1).equals("to") && p + 2 < t.size()) {
                    ExprParser.Parsed val = ExprParser.parse(t, p + 2);
                    return new Effects.PhysicsAttrAction(prop, false, new EntityTarget.Players(poss.target()), val.expression());
                }
                if (((prop.equals("step") && word(t, p + 1).equals("height") && word(t, p + 2).equals("to"))
                        || (prop.equals("step_height") && word(t, p + 1).equals("to")))) {
                    int valStart = prop.equals("step") ? p + 3 : p + 2;
                    if (valStart < t.size()) {
                        ExprParser.Parsed val = ExprParser.parse(t, valStart);
                        return new Effects.PhysicsAttrAction("step_height", false, new EntityTarget.Players(poss.target()), val.expression());
                    }
                }
            }
        }
        if (head.equals("set") && w1.equals("scale") && w2.equals("of")
                && !word(t, 3).equals("screen") && !word(t, 3).equals("hud")) {
            return parseSetScaleOrHitbox("scale", t, 3);
        }
        if (head.equals("set") && w1.equals("visual") && w2.equals("scale") && word(t, 3).equals("of")) {
            return parseSetScaleOrHitbox("visual", t, 4);
        }
        if (head.equals("set") && w1.equals("hitbox") && w2.equals("of")) {
            return parseSetScaleOrHitbox("hitbox", t, 3);
        }
        if (head.equals("reset") && (w1.equals("scale") || w1.equals("hitbox"))) {
            EntityTarget tgt = new EntityTarget.Players(new Target.Self());
            if (t.size() > 2) {
                int at = (w2.equals("of") || w2.equals("for")) ? 3 : 2;
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, at);
                if (ep == null || ep.end() != t.size()) {
                    throw new ParseException("нужно: reset " + w1 + " of <игрок/сущность>");
                }
                tgt = ep.target();
            }
            return new Effects.ScaleHitboxAction(w1.equals("scale") ? "reset_all" : "reset_hitbox",
                    tgt, null, null, -1f, -1f, null, null, null);
        }
        if ((head.equals("set") || head.equals("reset"))
                && (w1.equals("reach") || w1.equals("gravity") || (w1.equals("step") && w2.equals("height")) || w1.equals("step_height"))) {
            String attr = w1.equals("step") ? "step_height" : w1;
            int idx = w1.equals("step") ? 3 : 2;
            boolean reset = head.equals("reset");
            if (reset) {
                EntityTarget tgt = new EntityTarget.Players(new Target.Self());
                if (idx < t.size()) {
                    if (word(t, idx).equals("of") || word(t, idx).equals("for")) idx++;
                    TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                    if (ep == null || ep.end() != t.size()) throw new ParseException("нужно: reset " + attr + " of <цель>");
                    tgt = ep.target();
                }
                return new Effects.PhysicsAttrAction(attr, true, tgt, null);
            }
            EntityTarget tgt = new EntityTarget.Players(new Target.Self());
            if (word(t, idx).equals("of") || word(t, idx).equals("for")) {
                int toAt = findKeywordOutsideExpr(t, idx + 1, "to");
                if (toAt < 0) throw new ParseException("нужно: set " + attr + " of <цель> to <число>");
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t.subList(0, toAt), idx + 1);
                if (ep == null || ep.end() != toAt - (idx + 1) + (idx + 1)) {
                    // fallback
                }
                if (ep == null) throw new ParseException("ожидается цель после 'of'");
                tgt = ep.target();
                idx = toAt;
            }
            expectWord(t, idx, "to");
            ExprParser.Parsed val = ExprParser.parse(t, idx + 1);
            return new Effects.PhysicsAttrAction(attr, false, tgt, val.expression());
        }

        // 5. Миры, fill и схематики
        if (head.equals("fill") && w1.equals("from")) {
            return parseFillBlocks(t);
        }
        if (head.equals("save") && w1.equals("schematic")) {
            return parseSchematicAction(t, false);
        }
        if ((head.equals("paste") || head.equals("load")) && w1.equals("schematic")) {
            return parseSchematicAction(t, true);
        }
        if (head.equals("create") && (w1.equals("world") || w1.equals("3d")) && w2.equals("screen")) {
            return parseCreateWorldScreen(t, false, List.of());
        }
        if (head.equals("create") && (w1.equals("world") || w1.equals("dimension"))) {
            if (t.size() < 3) throw new ParseException("нужно: create world \"arena\" [type void|flat|normal|nether|end] [seed N]");
            ExprParser.Parsed nm = ExprParser.parseAtom(t, 2);
            int idx = nm.end();
            String wType = "void";
            Expression seedExpr = null;
            while (idx < t.size()) {
                String kw = word(t, idx);
                if (kw.equals("type") || kw.equals("generator")) {
                    if (idx + 1 >= t.size()) throw new ParseException("нужно: type void|flat|normal|nether|end");
                    wType = word(t, idx + 1);
                    idx += 2;
                } else if (kw.equals("void") || kw.equals("flat") || kw.equals("normal") || kw.equals("nether") || kw.equals("end")) {
                    wType = kw;
                    idx++;
                } else if (kw.equals("seed") || kw.equals("with") && word(t, idx + 1).equals("seed")) {
                    if (kw.equals("with")) idx++;
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    seedExpr = sp.expression();
                    idx = sp.end();
                } else {
                    throw new ParseException("неизвестный параметр create world: '" + t.get(idx).value() + "'");
                }
            }
            return new Effects.DynamicWorldAction("create", nm.expression(), wType, seedExpr);
        }
        if ((head.equals("unload") || head.equals("delete")) && (w1.equals("world") || w1.equals("dimension")) && t.size() >= 3) {
            ExprParser.Parsed nm = ExprParser.parse(t, 2);
            return new Effects.DynamicWorldAction(head, nm.expression(), "void", null);
        }

        // 6. Постоянные данные блоков (block data) и инвентари блоков (block inventory)
        if (head.equals("set") && w1.equals("block") && w2.equals("data") && t.size() >= 7) {
            ExprParser.Parsed keyP = ExprParser.parseAtom(t, 3);
            int idx = keyP.end();
            if (!word(t, idx).equals("at") && !word(t, idx).equals("of")) {
                throw new ParseException("нужно: set block data \"ключ\" at <targeted block | X Y Z | локация> to <значение>");
            }
            idx++;
            if (word(t, idx).equals("block") && word(t, idx + 1).equals("at")) idx += 2;
            BlockLocSpec bSpec = parseBlockLocUntil(t, idx, Set.of("to"));
            expectWord(t, bSpec.end, "to");
            ExprParser.Parsed valP = ExprParser.parse(t, bSpec.end + 1);
            return new Effects.BlockStorageAction("set_data", bSpec.mode, bSpec.x, bSpec.y, bSpec.z, bSpec.place,
                    keyP.expression(), valP.expression(), null, null, null);
        }
        if ((head.equals("delete") || head.equals("clear") || head.equals("remove")) && w1.equals("block") && w2.equals("data")) {
            int idx = 3;
            Expression keyExpr = null;
            if (!word(t, idx).equals("at") && !word(t, idx).equals("of")) {
                ExprParser.Parsed keyP = ExprParser.parseAtom(t, idx);
                keyExpr = keyP.expression();
                idx = keyP.end();
            }
            if (!word(t, idx).equals("at") && !word(t, idx).equals("of")) {
                throw new ParseException("нужно: delete block data [\"ключ\"] at <targeted block | X Y Z | локация>");
            }
            idx++;
            if (word(t, idx).equals("block") && word(t, idx + 1).equals("at")) idx += 2;
            BlockLocSpec bSpec = parseBlockLocUntil(t, idx, Set.of());
            return new Effects.BlockStorageAction("delete_data", bSpec.mode, bSpec.x, bSpec.y, bSpec.z, bSpec.place,
                    keyExpr, null, null, null, null);
        }
        if (head.equals("open") && w1.equals("block") && (w2.equals("inventory") || w2.equals("chest"))) {
            int idx = 3;
            if (!word(t, idx).equals("at") && !word(t, idx).equals("of")) {
                expectWord(t, idx, "at");
            }
            idx++;
            if (word(t, idx).equals("block") && word(t, idx + 1).equals("at")) idx += 2;
            Set<String> obOpts = Set.of("to", "for", "rows", "named", "name", "title");
            BlockLocSpec bSpec = parseBlockLocUntil(t, idx, obOpts);
            idx = bSpec.end;
            Target viewer = new Target.Self();
            Expression rowsExpr = null;
            Expression titleExpr = null;
            while (idx < t.size()) {
                String kw = word(t, idx);
                switch (kw) {
                    case "to", "for" -> {
                        int nextOpt = t.size();
                        for (int k = idx + 1; k < t.size(); k++) {
                            String ck = word(t, k);
                            if (!t.get(k).quoted() && (ck.equals("rows") || ck.equals("named") || ck.equals("name") || ck.equals("title"))) {
                                nextOpt = k;
                                break;
                            }
                        }
                        viewer = TargetParser.parseWhole(t.subList(0, nextOpt), idx + 1, "open block inventory at targeted block to player");
                        idx = nextOpt;
                    }
                    case "rows" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); rowsExpr = p.expression(); idx = p.end(); }
                    case "named", "name", "title" -> { ExprParser.Parsed p = ExprParser.parseAtom(t, idx + 1); titleExpr = p.expression(); idx = p.end(); }
                    default -> throw new ParseException("неизвестный параметр open block inventory: '" + t.get(idx).value() + "'");
                }
            }
            return new Effects.BlockStorageAction("open_inv", bSpec.mode, bSpec.x, bSpec.y, bSpec.z, bSpec.place,
                    null, null, rowsExpr, titleExpr, viewer);
        }
        if (head.equals("clear") && w1.equals("block") && (w2.equals("inventory") || w2.equals("chest"))) {
            int idx = 3;
            if (!word(t, idx).equals("at") && !word(t, idx).equals("of")) {
                expectWord(t, idx, "at");
            }
            idx++;
            if (word(t, idx).equals("block") && word(t, idx + 1).equals("at")) idx += 2;
            BlockLocSpec bSpec = parseBlockLocUntil(t, idx, Set.of());
            return new Effects.BlockStorageAction("clear_inv", bSpec.mode, bSpec.x, bSpec.y, bSpec.z, bSpec.place,
                    null, null, null, null, null);
        }
        if ((head.equals("set") || head.equals("clear") || head.equals("delete")) && w1.equals("slot")) {
            ExprParser.Parsed slotP = ExprParser.parseKeyBeforeOf(t, 2);
            if (word(t, slotP.end()).equals("of")) {
                int at = slotP.end() + 1;
                String aw = word(t, at);
                String aNorm = com.scriptcraft.script.runtime.ExecutionContext.normalizeLoopKey(
                        (aw.length() > 2 && aw.startsWith("%") && aw.endsWith("%")) ? aw.substring(1, aw.length() - 1) : aw);
                boolean isBlk = (aw.equals("targeted") && word(t, at + 1).equals("block"))
                        || (aw.equals("block") && word(t, at + 1).equals("at"))
                        || aNorm.matches("loop-(?:block|location)(?:-[1-9]\\d*)?")
                        || aw.equals("event-block") || aw.equals("event_block") || aw.equals("clicked-block")
                        || ((aw.equals("event") || aw.equals("clicked")) && word(t, at + 1).equals("block"));
                if (isBlk) {
                    if (aw.equals("block")) at += 2;
                    BlockLocSpec bSpec = parseBlockLocUntil(t, at, Set.of("to"));
                    if (!head.equals("set")) {
                        return new Effects.BlockStorageAction("set_slot", bSpec.mode, bSpec.x, bSpec.y, bSpec.z, bSpec.place,
                                slotP.expression(), null, null, null, null);
                    }
                    expectWord(t, bSpec.end, "to");
                    int valIdx = bSpec.end + 1;
                    ExprParser.Parsed first = ExprParser.parseAtom(t, valIdx);
                    Expression countExpr = null;
                    Expression itemExpr;
                    if (first.end() == t.size()) {
                        itemExpr = first.expression();
                    } else {
                        countExpr = first.expression();
                        ExprParser.Parsed second = ExprParser.parse(t, first.end());
                        itemExpr = second.expression();
                    }
                    return new Effects.BlockStorageAction("set_slot", bSpec.mode, bSpec.x, bSpec.y, bSpec.z, bSpec.place,
                            slotP.expression(), itemExpr, countExpr, null, null);
                }
            }
        }

        // 7. Поворот игрока или сущности лицом к цели/локации и расширенный teleport ... facing ...
        if (head.equals("make") && !w1.equals("npc")) {
            TargetParser.ParsedEntity subj = TargetParser.parseEntity(t, 1);
            if (subj != null) {
                int vIdx = subj.end();
                String vw = word(t, vIdx);
                boolean isFace = vw.equals("face");
                boolean isLookAt = vw.equals("look") && word(t, vIdx + 1).equals("at");
                if (isFace || isLookAt) {
                    int tgtIdx = isLookAt ? vIdx + 2 : vIdx + 1;
                    if (tgtIdx >= t.size()) {
                        throw new ParseException("нужно: make <игрок/сущность> face|look at <цель/локация/x y z>");
                    }
                    return parseMakeFaceTail(subj.target(), t, tgtIdx);
                }
            }
        }
        if ((head.equals("rotate") || head.equals("turn")) && !w1.equals("targeted") && !w1.equals("block")) {
            TargetParser.ParsedEntity subj = TargetParser.parseEntity(t, 1);
            if (subj != null) {
                int vIdx = subj.end();
                String vw = word(t, vIdx);
                if (vw.equals("towards") || vw.equals("toward") || vw.equals("facing") || vw.equals("to")) {
                    int tgtIdx = vIdx + 1;
                    if (vw.equals("to") && word(t, tgtIdx).equals("face")) tgtIdx++;
                    if (tgtIdx >= t.size()) {
                        throw new ParseException("нужно: rotate <игрок/сущность> towards|facing <цель/локация/x y z>");
                    }
                    return parseMakeFaceTail(subj.target(), t, tgtIdx);
                }
            }
        }
        if ((head.equals("teleport") || head.equals("tp")) && t.size() >= 5) {
            int facingAt = findKeywordOutsideExpr(t, 2, "facing");
            if (facingAt > 2 && facingAt + 1 < t.size()) {
                return parseTeleportWithFacing(t, facingAt);
            }
        }

        return null;
    }

    private Action parseMakeFaceTail(EntityTarget subject, List<Token> t, int idx) throws ParseException {
        if (idx + 2 == t.size() - 1 && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
            return new Effects.MakeFaceAction(subject, null, null,
                    expression(t.get(idx)), expression(t.get(idx + 1)), expression(t.get(idx + 2)));
        }
        TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, idx);
        if (pe != null && pe.end() == t.size()) {
            return new Effects.MakeFaceAction(subject, pe.target(), null, null, null, null);
        }
        ExprParser.Parsed lp = ExprParser.parse(t, idx);
        if (lp.end() != t.size()) {
            throw new ParseException("не удалось разобрать цель взгляда после face / look at");
        }
        return new Effects.MakeFaceAction(subject, null, lp.expression(), null, null, null);
    }

    private Action parseTeleportWithFacing(List<Token> t, int facingAt) throws ParseException {
        TargetParser.ParsedEntity subj = TargetParser.parseEntity(t, 1);
        if (subj == null) {
            throw new ParseException("нужно: teleport <игрок/сущность> to <локация/цель> facing <цель/локация/north|south|east|west>");
        }
        int idx = subj.end();
        boolean directFront = (word(t, idx).equals("in") && word(t, idx + 1).equals("front") && word(t, idx + 2).equals("of"))
                || word(t, idx).equals("behind");
        if (!directFront) {
            expectWord(t, idx, "to");
            idx++;
        }
        List<Token> destTokens = t.subList(0, facingAt);
        EntityTarget destEnt = null;
        Expression destPlace = null;
        Expression dx = null, dy = null, dz = null;
        if (facingAt - idx == 3 && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
            dx = expression(t.get(idx));
            dy = expression(t.get(idx + 1));
            dz = expression(t.get(idx + 2));
        } else if (!directFront) {
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(destTokens, idx);
            if (pe != null && pe.end() == facingAt) {
                destEnt = pe.target();
            }
        }
        if (destEnt == null && dx == null) {
            ExprParser.Parsed lp = ExprParser.parse(destTokens, idx);
            if (lp.end() != facingAt) {
                throw new ParseException("не удалось разобрать точку назначения в teleport ... facing ...");
            }
            destPlace = lp.expression();
        }

        int fIdx = facingAt + 1;
        String fCard = null;
        EntityTarget fEnt = null;
        Expression fPlace = null;
        Expression fx = null, fy = null, fz = null;
        String fw = word(t, fIdx);
        if (fIdx + 1 == t.size() && (fw.equals("north") || fw.equals("south") || fw.equals("east") || fw.equals("west")
                || fw.equals("up") || fw.equals("down"))) {
            fCard = fw;
        } else if (t.size() - fIdx == 3 && looksNumericOrVar(t.get(fIdx)) && looksNumericOrVar(t.get(fIdx + 1)) && looksNumericOrVar(t.get(fIdx + 2))) {
            fx = expression(t.get(fIdx));
            fy = expression(t.get(fIdx + 1));
            fz = expression(t.get(fIdx + 2));
        } else {
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(t, fIdx);
            if (pe != null && pe.end() == t.size()) {
                fEnt = pe.target();
            } else {
                ExprParser.Parsed lp = ExprParser.parse(t, fIdx);
                if (lp.end() != t.size()) {
                    throw new ParseException("не удалось разобрать цель после 'facing' в teleport");
                }
                fPlace = lp.expression();
            }
        }
        return new Effects.TeleportWithFacingAction(subj.target(), destEnt, destPlace, dx, dy, dz,
                fCard, fEnt, fPlace, fx, fy, fz);
    }

    private record BlockLocSpec(Effects.SetBlock.Mode mode,
                                @Nullable Expression x, @Nullable Expression y, @Nullable Expression z,
                                @Nullable Expression place, int end) {
    }

    private BlockLocSpec parseBlockLocUntil(List<Token> t, int idx, Set<String> stopWords) throws ParseException {
        String w0 = word(t, idx);
        if (w0.equals("targeted") && word(t, idx + 1).equals("block")) {
            return new BlockLocSpec(Effects.SetBlock.Mode.LOOK, null, null, null, null, idx + 2);
        }
        String norm0 = com.scriptcraft.script.runtime.ExecutionContext.normalizeLoopKey(
                (w0.length() > 2 && w0.startsWith("%") && w0.endsWith("%")) ? w0.substring(1, w0.length() - 1) : w0);
        if (norm0.equals("loop-block") || norm0.equals("loop-location")) {
            return new BlockLocSpec(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-loop-block"), idx + 1);
        }
        if (norm0.matches("loop-(?:block|location)-[1-9]\\d*")) {
            return new BlockLocSpec(Effects.SetBlock.Mode.PLACE, null, null, null,
                    new Expression.EventValue("loop-location-" + norm0.substring(norm0.lastIndexOf('-') + 1)), idx + 1);
        }
        if (w0.equals("event-block") || w0.equals("event_block") || w0.equals("clicked-block")) {
            return new BlockLocSpec(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block"), idx + 1);
        }
        if ((w0.equals("event") || w0.equals("clicked")) && word(t, idx + 1).equals("block")) {
            return new BlockLocSpec(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block"), idx + 2);
        }
        if (idx + 2 < t.size() && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
            int after3 = idx + 3;
            if (after3 == t.size() || stopWords.contains(word(t, after3))) {
                return new BlockLocSpec(Effects.SetBlock.Mode.XYZ,
                        expression(t.get(idx)), expression(t.get(idx + 1)), expression(t.get(idx + 2)), null, after3);
            }
        }
        ExprParser.Parsed p = ExprParser.parseAtom(t, idx);
        return new BlockLocSpec(Effects.SetBlock.Mode.PLACE, null, null, null, p.expression(), p.end());
    }

    private Action parseRaycastAction(List<Token> t) throws ParseException {
        int idx = 1;
        EntityTarget fromEnt = null;
        boolean eyeOrigin = true;
        Expression fromPlace = null, ox = null, oy = null, oz = null;
        Expression dirVec = null, yawExpr = null, pitchExpr = null;
        Expression distExpr = new Expression.Literal(32.0D);
        boolean ignoreBlocks = false, ignoreEntities = false, includeFluids = false;
        Expression passExpr = null;

        Set<String> rcOpts = Set.of("direction", "dir", "vector", "yaw", "pitch", "distance", "range",
                "ignore", "include", "fluids", "pass_through", "pass-through", "through");

        if (idx < t.size() && word(t, idx).equals("from")) {
            idx++;
            if (word(t, idx).equals("eye") || word(t, idx).equals("eyes") || word(t, idx).equals("head")) {
                eyeOrigin = true;
                idx++;
                if (word(t, idx).equals("of")) idx++;
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                if (ep == null) throw new ParseException("ожидается сущность/игрок после 'eye of'");
                fromEnt = ep.target();
                idx = ep.end();
            } else if (idx + 2 < t.size() && looksNumericOrVar(t.get(idx)) && looksNumericOrVar(t.get(idx + 1)) && looksNumericOrVar(t.get(idx + 2))) {
                ox = expression(t.get(idx));
                oy = expression(t.get(idx + 1));
                oz = expression(t.get(idx + 2));
                idx += 3;
            } else {
                TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
                if (ep != null && (ep.end() == t.size() || rcOpts.contains(word(t, ep.end())))) {
                    fromEnt = ep.target();
                    idx = ep.end();
                } else {
                    ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                    fromPlace = lp.expression();
                    idx = lp.end();
                }
            }
        }

        while (idx < t.size()) {
            String kw = word(t, idx);
            switch (kw) {
                case "direction", "dir", "vector" -> {
                    if (word(t, idx + 1).equals("yaw")) {
                        idx++;
                        continue;
                    }
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    dirVec = dp.expression();
                    idx = dp.end();
                }
                case "yaw" -> {
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, idx + 1);
                    yawExpr = yp.expression();
                    idx = yp.end();
                }
                case "pitch" -> {
                    ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                    pitchExpr = pp.expression();
                    idx = pp.end();
                }
                case "distance", "range" -> {
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    distExpr = dp.expression();
                    idx = dp.end();
                }
                case "ignore" -> {
                    String what = word(t, idx + 1);
                    if (what.equals("blocks") || what.equals("block")) {
                        ignoreBlocks = true;
                        idx += 2;
                    } else if (what.equals("entities") || what.equals("entity")) {
                        ignoreEntities = true;
                        idx += 2;
                    } else {
                        throw new ParseException("нужно: ignore blocks или ignore entities");
                    }
                }
                case "include" -> {
                    expectWord(t, idx + 1, "fluids");
                    includeFluids = true;
                    idx += 2;
                }
                case "fluids" -> {
                    includeFluids = true;
                    idx++;
                }
                case "pass_through", "pass-through", "through" -> {
                    ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                    passExpr = pp.expression();
                    idx = pp.end();
                }
                default -> throw new ParseException("неизвестный параметр raycast: '" + t.get(idx).value() + "'");
            }
        }

        return new Effects.RaycastAction(fromEnt, eyeOrigin, fromPlace, ox, oy, oz,
                dirVec, yawExpr, pitchExpr, distExpr, ignoreBlocks, ignoreEntities, includeFluids, passExpr);
    }

    private Action parseMountOptionsOnly(EntityTarget rider, List<Token> t, int idx) throws ParseException {
        return parseMountOptions(rider, null, true, null, t, idx);
    }

    private Action parseMountTarget(EntityTarget rider, List<Token> t, int idx, boolean forceBlockAt) throws ParseException {
        Set<String> mOpts = Set.of("offset", "y_offset", "seat_y", "with", "facing", "face", "yaw", "pitch",
                "lock_rotation", "lock-rotation", "fixed_yaw", "fixed-yaw", "at", "seat", "as");
        boolean onBlock = false;
        BlockLocSpec bSpec = null;
        EntityTarget veh = null;
        String w0 = word(t, idx);
        String w1 = word(t, idx + 1);
        if (forceBlockAt) {
            onBlock = true;
            bSpec = parseBlockLocUntil(t, idx, mOpts);
            idx = bSpec.end;
        } else if (w0.equals("targeted") && w1.equals("block")) {
            onBlock = true;
            bSpec = new BlockLocSpec(Effects.SetBlock.Mode.LOOK, null, null, null, null, idx + 2);
            idx += 2;
        } else if (w0.equals("block") && w1.equals("at")) {
            onBlock = true;
            bSpec = parseBlockLocUntil(t, idx + 2, mOpts);
            idx = bSpec.end;
        } else if (w0.equals("clicked-block") || w0.equals("event-block") || w0.equals("event_block")
                || w0.equals("loop-block") || w0.equals("loop-location") || w0.matches("loop-(?:block|location)-[1-9]\\d*")
                || ((w0.equals("clicked") || w0.equals("event")) && w1.equals("block"))) {
            onBlock = true;
            bSpec = parseBlockLocUntil(t, idx, mOpts);
            idx = bSpec.end;
        } else {
            TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx);
            if (ep == null) {
                throw new ParseException("ожидается сущность или 'block at X Y Z' / 'clicked block' / 'targeted block' для посадки");
            }
            veh = ep.target();
            idx = ep.end();
        }
        return parseMountOptions(rider, veh, onBlock, bSpec, t, idx);
    }

    private Action parseMountOptions(EntityTarget rider, @Nullable EntityTarget veh, boolean onBlock,
                                     @Nullable BlockLocSpec bSpec, List<Token> t, int idx) throws ParseException {
        Expression offY = null;
        String facingMode = null;
        EntityTarget facingEntity = null;
        Expression facingExpr = null;
        Expression pitchExpr = null;
        Expression seatExpr = null;
        boolean lockRotation = false;
        while (idx < t.size()) {
            String kw = word(t, idx);
            if (kw.equals("with")) { idx++; continue; }
            if (kw.equals("at") && word(t, idx + 1).equals("seat")) {
                ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 2);
                seatExpr = sp.expression();
                idx = sp.end();
                continue;
            }
            if (kw.equals("seat") || kw.equals("as")) {
                ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                seatExpr = sp.expression();
                idx = sp.end();
                continue;
            }
            if (kw.equals("offset") || kw.equals("y_offset") || kw.equals("seat_y")) {
                ExprParser.Parsed op = ExprParser.parseAtom(t, idx + 1);
                offY = op.expression();
                idx = op.end();
            } else if (kw.equals("yaw")) {
                ExprParser.Parsed yp = ExprParser.parseAtom(t, idx + 1);
                facingMode = "yaw";
                facingExpr = yp.expression();
                facingEntity = null;
                idx = yp.end();
            } else if (kw.equals("pitch")) {
                ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                pitchExpr = pp.expression();
                idx = pp.end();
            } else if (kw.equals("lock_rotation") || kw.equals("lock-rotation")
                    || kw.equals("fixed_yaw") || kw.equals("fixed-yaw")) {
                lockRotation = true;
                idx++;
            } else if (kw.equals("facing") || kw.equals("face")) {
                idx++;
                if (idx >= t.size()) {
                    throw new ParseException("ожидается направление, блок или цель после 'facing'");
                }
                String fw = word(t, idx);
                String fw1 = word(t, idx + 1);
                String fw2 = word(t, idx + 2);
                // facing opposite [of] [clicked|event|loop] block
                if (fw.equals("opposite") || fw.equals("back")) {
                    idx++;
                    if (word(t, idx).equals("of")) idx++;
                    String bw = word(t, idx);
                    if (bw.equals("clicked") || bw.equals("event") || bw.equals("targeted")) idx++;
                    if (word(t, idx).equals("block") || word(t, idx).equals("clicked-block")
                            || word(t, idx).equals("event-block") || word(t, idx).equals("loop-block")
                            || word(t, idx).equals("seat")) {
                        idx++;
                    }
                    facingMode = "block_opposite";
                    facingEntity = null;
                    facingExpr = null;
                } else if (fw.equals("block") || fw.equals("seat")
                        || fw.equals("clicked-block") || fw.equals("event-block") || fw.equals("loop-block")
                        || ((fw.equals("clicked") || fw.equals("event") || fw.equals("targeted")) && fw1.equals("block"))) {
                    idx += ((fw.equals("clicked") || fw.equals("event") || fw.equals("targeted")) && fw1.equals("block")) ? 2 : 1;
                    if (word(t, idx).equals("opposite") || word(t, idx).equals("back")) {
                        facingMode = "block_opposite";
                        idx++;
                    } else {
                        facingMode = "block";
                    }
                    facingEntity = null;
                    facingExpr = null;
                } else if (fw.equals("north") || fw.equals("south") || fw.equals("east") || fw.equals("west")
                        || fw.equals("n") || fw.equals("s") || fw.equals("e") || fw.equals("w")
                        || fw.equals("northeast") || fw.equals("northwest") || fw.equals("southeast") || fw.equals("southwest")
                        || fw.equals("ne") || fw.equals("nw") || fw.equals("se") || fw.equals("sw")) {
                    facingMode = "expr";
                    facingExpr = new Expression.Literal(fw);
                    facingEntity = null;
                    idx++;
                } else {
                    TargetParser.ParsedEntity fEnt = TargetParser.parseEntity(t, idx);
                    if (fEnt != null) {
                        facingMode = "entity";
                        facingEntity = fEnt.target();
                        facingExpr = null;
                        idx = fEnt.end();
                    } else {
                        ExprParser.Parsed fp = ExprParser.parseAtom(t, idx);
                        facingMode = "expr";
                        facingExpr = fp.expression();
                        facingEntity = null;
                        idx = fp.end();
                    }
                }
            } else {
                throw new ParseException("неизвестный параметр посадки: '" + t.get(idx).value() + "'");
            }
        }
        if (onBlock) {
            return new Effects.MountAction("mount", rider, null, true,
                    bSpec == null ? null : bSpec.mode,
                    bSpec == null ? null : bSpec.x,
                    bSpec == null ? null : bSpec.y,
                    bSpec == null ? null : bSpec.z,
                    bSpec == null ? null : bSpec.place,
                    offY, facingMode, facingEntity, facingExpr, pitchExpr, lockRotation, seatExpr);
        }
        return new Effects.MountAction("mount", rider, veh, false, null, null, null, null, null,
                offY, facingMode, facingEntity, facingExpr, pitchExpr, lockRotation, seatExpr);
    }

    private Action parseSetScaleOrHitbox(String mode, List<Token> t, int targetStart) throws ParseException {
        int toAt = findKeywordOutsideExpr(t, targetStart, "to");
        if (toAt <= targetStart || toAt + 1 >= t.size()) {
            throw new ParseException("нужно: set " + mode + " of <цель> to <значение>");
        }
        TargetParser.ParsedEntity ep = TargetParser.parseEntity(t.subList(0, toAt), targetStart);
        if (ep == null) {
            throw new ParseException("ожидается игрок или сущность после 'of'");
        }
        int idx = toAt + 1;
        if ("visual".equals(mode)) {
            ExprParser.Parsed vp = ExprParser.parse(t, idx);
            return new Effects.ScaleHitboxAction("visual", ep.target(), null, vp.expression(), -1f, -1f, null, null, null);
        }
        if ("hitbox".equals(mode)) {
            float hw = -1f, hh = -1f;
            Expression hwE = null, hhE = null;
            if (!t.get(idx).quoted() && t.get(idx).value().toLowerCase(Locale.ROOT).contains("x") && !t.get(idx).value().startsWith("{")) {
                String[] sp = t.get(idx).value().toLowerCase(Locale.ROOT).split("x", 2);
                hw = (float) parseDouble(sp[0]);
                hh = (float) parseDouble(sp[1]);
                idx++;
            } else {
                ExprParser.Parsed p1 = ExprParser.parseAtom(t, idx);
                ExprParser.Parsed p2 = ExprParser.parseAtom(t, p1.end());
                hwE = p1.expression();
                hhE = p2.expression();
                idx = p2.end();
            }
            Expression eyeExpr = null;
            while (idx < t.size()) {
                String kw = word(t, idx);
                if (kw.equals("with")) { idx++; continue; }
                if (kw.equals("eye_height") || kw.equals("eye-height") || kw.equals("eye")) {
                    ExprParser.Parsed ey = ExprParser.parseAtom(t, idx + 1);
                    eyeExpr = ey.expression();
                    idx = ey.end();
                } else {
                    throw new ParseException("неизвестный параметр set hitbox: '" + t.get(idx).value() + "'");
                }
            }
            return new Effects.ScaleHitboxAction("hitbox", ep.target(), null, null, hw, hh, hwE, hhE, eyeExpr);
        }

        // mode == "scale": set scale of <ent> to <N> [visual <V>] [hitbox <W>x<H>] [eye_height <E>]
        ExprParser.Parsed baseP = ExprParser.parseAtom(t, idx);
        idx = baseP.end();
        Expression visExpr = null, hwE = null, hhE = null, eyeExpr = null;
        float hw = -1f, hh = -1f;
        while (idx < t.size()) {
            String kw = word(t, idx);
            if (kw.equals("with")) { idx++; continue; }
            switch (kw) {
                case "visual", "visual_scale", "model_scale" -> {
                    ExprParser.Parsed vp = ExprParser.parseAtom(t, idx + 1);
                    visExpr = vp.expression();
                    idx = vp.end();
                }
                case "hitbox", "bounds" -> {
                    idx++;
                    if (idx < t.size() && !t.get(idx).quoted() && t.get(idx).value().toLowerCase(Locale.ROOT).contains("x") && !t.get(idx).value().startsWith("{")) {
                        String[] sp = t.get(idx).value().toLowerCase(Locale.ROOT).split("x", 2);
                        hw = (float) parseDouble(sp[0]);
                        hh = (float) parseDouble(sp[1]);
                        idx++;
                    } else {
                        ExprParser.Parsed p1 = ExprParser.parseAtom(t, idx);
                        ExprParser.Parsed p2 = ExprParser.parseAtom(t, p1.end());
                        hwE = p1.expression();
                        hhE = p2.expression();
                        idx = p2.end();
                    }
                }
                case "eye_height", "eye-height", "eye" -> {
                    ExprParser.Parsed ey = ExprParser.parseAtom(t, idx + 1);
                    eyeExpr = ey.expression();
                    idx = ey.end();
                }
                default -> throw new ParseException("неизвестный параметр set scale: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.ScaleHitboxAction("scale", ep.target(), baseP.expression(), visExpr, hw, hh, hwE, hhE, eyeExpr);
    }

    private Action parseFillBlocks(List<Token> t) throws ParseException {
        BlockLocSpec p1 = parseBlockLocUntil(t, 2, Set.of("to"));
        expectWord(t, p1.end, "to");
        BlockLocSpec p2 = parseBlockLocUntil(t, p1.end + 1, Set.of("in", "world", "with", "to"));
        int idx = p2.end;
        Expression worldExpr = null;
        if (word(t, idx).equals("in")) {
            idx++;
            if (word(t, idx).equals("world")) idx++;
            ExprParser.Parsed wp = ExprParser.parseAtom(t, idx);
            worldExpr = wp.expression();
            idx = wp.end();
        } else if (word(t, idx).equals("world")) {
            ExprParser.Parsed wp = ExprParser.parseAtom(t, idx + 1);
            worldExpr = wp.expression();
            idx = wp.end();
        }
        if (!word(t, idx).equals("with") && !word(t, idx).equals("to")) {
            throw new ParseException("нужно: fill from <X1 Y1 Z1> to <X2 Y2 Z2> with <блок> [replacing <фильтр>] [hollow|outline]");
        }
        ExprParser.Parsed blkP = ExprParser.parseAtom(t, idx + 1);
        idx = blkP.end();
        Expression replExpr = null;
        String mode = "solid";
        while (idx < t.size()) {
            String kw = word(t, idx);
            switch (kw) {
                case "replacing", "replace", "where" -> {
                    ExprParser.Parsed rp = ExprParser.parseAtom(t, idx + 1);
                    replExpr = rp.expression();
                    idx = rp.end();
                }
                case "hollow" -> { mode = "hollow"; idx++; }
                case "outline", "frame" -> { mode = "outline"; idx++; }
                case "solid" -> { mode = "solid"; idx++; }
                default -> throw new ParseException("неизвестный параметр fill: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.FillBlocksAction(p1.place, p1.x, p1.y, p1.z, p2.place, p2.x, p2.y, p2.z,
                worldExpr, blkP.expression(), replExpr, mode);
    }

    private Action parseRadiusBlocksAction(List<Token> t, boolean breakMode) throws ParseException {
        int rIdx = word(t, 2).equals("within") ? 3 : 4;
        if (rIdx >= t.size()) {
            throw new ParseException(breakMode
                    ? "нужно: break blocks in radius <R> of <центр> [naturally] [cube|sphere]"
                    : "нужно: set blocks in radius <R> of <центр> to <блок> [replacing <фильтр>] [cube|sphere|hollow]");
        }
        ExprParser.Parsed radP = ExprParser.parseAtom(t, rIdx);
        int idx = radP.end();
        if (word(t, idx).equals("blocks") || word(t, idx).equals("block")) idx++;
        if (!word(t, idx).equals("of") && !word(t, idx).equals("around")) {
            throw new ParseException("ожидается 'of <центр>' (player, block, event-block, targeted block, location of ...)");
        }
        TargetParser.RadiusCenter rc = TargetParser.parseRadiusCenter(t, idx + 1,
                breakMode ? "break blocks in radius 2 of block" : "set block in radius 2 of block to air");
        idx = rc.end();

        Expression blockExpr = null;
        if (!breakMode) {
            expectWord(t, idx, "to");
            ExprParser.Parsed blkP = ExprParser.parseAtom(t, idx + 1);
            blockExpr = blkP.expression();
            idx = blkP.end();
        }
        Expression filterExpr = null;
        String shape = "sphere";
        boolean dropItems = false;
        while (idx < t.size()) {
            String kw = word(t, idx);
            switch (kw) {
                case "replacing", "replace", "matching", "where", "only" -> {
                    ExprParser.Parsed fp = ExprParser.parseAtom(t, idx + 1);
                    filterExpr = fp.expression();
                    idx = fp.end();
                }
                case "cube", "box" -> { shape = "cube"; idx++; }
                case "sphere", "ball" -> { shape = "sphere"; idx++; }
                case "hollow" -> { shape = "hollow"; idx++; }
                case "naturally", "natural", "drop", "drops" -> { dropItems = true; idx++; }
                case "with" -> {
                    if (word(t, idx + 1).equals("drops") || word(t, idx + 1).equals("drop")) {
                        dropItems = true;
                        idx += 2;
                    } else {
                        throw new ParseException("неизвестный параметр: 'with " + word(t, idx + 1) + "'");
                    }
                }
                default -> throw new ParseException("неизвестный параметр radius blocks: '" + t.get(idx).value() + "'");
            }
        }
        return new Effects.SetBlocksInRadius(breakMode, dropItems, radP.expression(),
                rc.playerTarget(), rc.entityTarget(), rc.locExpr(), blockExpr, filterExpr, shape);
    }

    private Action parseSchematicAction(List<Token> t, boolean paste) throws ParseException {
        if (t.size() < 5) {
            throw new ParseException(paste
                    ? "нужно: paste schematic \"<имя>\" at <X Y Z | player | локация> [rotate 0|90|180|270] [mirror x|z] [ignore_air]"
                    : "нужно: save schematic \"<имя>\" from <X1 Y1 Z1> to <X2 Y2 Z2> [origin <X Y Z | player>]");
        }
        ExprParser.Parsed nameP = ExprParser.parseAtom(t, 2);
        int idx = nameP.end();
        if (!paste) {
            expectWord(t, idx, "from");
            BlockLocSpec p1 = parseBlockLocUntil(t, idx + 1, Set.of("to"));
            expectWord(t, p1.end, "to");
            Set<String> svOpts = Set.of("in", "world", "origin", "anchor");
            BlockLocSpec p2 = parseBlockLocUntil(t, p1.end + 1, svOpts);
            idx = p2.end;
            Expression worldExpr = null;
            Target[] origTarget = new Target[1];
            Expression[] origPlace = new Expression[1];
            Expression[] oxyz = new Expression[3];
            while (idx < t.size()) {
                String kw = word(t, idx);
                if (kw.equals("in")) {
                    idx++;
                    if (word(t, idx).equals("world")) idx++;
                    ExprParser.Parsed wp = ExprParser.parseAtom(t, idx);
                    worldExpr = wp.expression();
                    idx = wp.end();
                } else if (kw.equals("world")) {
                    ExprParser.Parsed wp = ExprParser.parseAtom(t, idx + 1);
                    worldExpr = wp.expression();
                    idx = wp.end();
                } else if (kw.equals("origin") || kw.equals("anchor")) {
                    idx = parsePositionClause(t, idx + 1, origTarget, origPlace, oxyz, svOpts);
                } else {
                    throw new ParseException("неизвестный параметр save schematic: '" + t.get(idx).value() + "'");
                }
            }
            return new Effects.SchematicAction(false, nameP.expression(),
                    p1.place, p1.x, p1.y, p1.z, p2.place, p2.x, p2.y, p2.z,
                    origTarget[0], origPlace[0], oxyz[0], oxyz[1], oxyz[2], worldExpr, null, "none", false);
        } else {
            expectWord(t, idx, "at");
            idx++;
            Set<String> psOpts = Set.of("in", "world", "rotate", "rotation", "mirror", "ignore_air", "ignore-air", "no_air", "no-air");
            Target[] atTarget = new Target[1];
            Expression[] atPlace = new Expression[1];
            Expression[] xyz = new Expression[3];
            idx = parsePositionClause(t, idx, atTarget, atPlace, xyz, psOpts);
            Expression worldExpr = null;
            Expression rotExpr = null;
            String mirror = "none";
            boolean ignoreAir = false;
            while (idx < t.size()) {
                String kw = word(t, idx);
                switch (kw) {
                    case "in" -> {
                        idx++;
                        if (word(t, idx).equals("world")) idx++;
                        ExprParser.Parsed wp = ExprParser.parseAtom(t, idx);
                        worldExpr = wp.expression();
                        idx = wp.end();
                    }
                    case "world" -> {
                        ExprParser.Parsed wp = ExprParser.parseAtom(t, idx + 1);
                        worldExpr = wp.expression();
                        idx = wp.end();
                    }
                    case "rotate", "rotation" -> {
                        ExprParser.Parsed rp = ExprParser.parseAtom(t, idx + 1);
                        rotExpr = rp.expression();
                        idx = rp.end();
                    }
                    case "mirror" -> {
                        if (idx + 1 >= t.size()) throw new ParseException("нужно: mirror none|x|z");
                        mirror = word(t, idx + 1);
                        idx += 2;
                    }
                    case "ignore_air", "ignore-air", "no_air", "no-air" -> {
                        ignoreAir = true;
                        idx++;
                    }
                    default -> throw new ParseException("неизвестный параметр paste schematic: '" + t.get(idx).value() + "'");
                }
            }
            return new Effects.SchematicAction(true, nameP.expression(),
                    atPlace[0], xyz[0], xyz[1], xyz[2], null, null, null, null,
                    atTarget[0], null, null, null, null, worldExpr, rotExpr, mirror, ignoreAir);
        }
    }

    // =========================================================================
    // SPOTLIGHTS, WORLD DECALS, AI / PATROL (NPC + MOBS), VANILLA MENU OVERLAYS
    // =========================================================================

    private static int parseMsToken(String raw) {
        if (raw == null || raw.isBlank()) return 0;
        String s = raw.replace("\"", "").strip().toLowerCase(Locale.ROOT);
        try {
            if (s.endsWith("ms")) return Math.max(0, Math.min(600000, (int) Math.round(Double.parseDouble(s.substring(0, s.length() - 2)))));
            if (s.endsWith("s")) return Math.max(0, Math.min(600000, (int) Math.round(Double.parseDouble(s.substring(0, s.length() - 1)) * 1000.0)));
            if (s.endsWith("t")) return Math.max(0, Math.min(600000, (int) Math.round(Double.parseDouble(s.substring(0, s.length() - 1)) * 50.0)));
            return Math.max(0, Math.min(600000, (int) Math.round(Double.parseDouble(s))));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private boolean tryParseLookEventHeader(Line headerLine, String rawRest, String rest, List<Line> body) {
        boolean isAway = rest.equals("look away") || rest.startsWith("look away ")
                || rest.equals("stop looking") || rest.startsWith("stop looking ")
                || rest.equals("player look away") || rest.startsWith("player look away ");
        boolean isAt = !isAway && (rest.equals("look at") || rest.startsWith("look at ")
                || rest.equals("player look at") || rest.startsWith("player look at ")
                || rest.equals("aim at") || rest.startsWith("aim at "));
        if (!isAt && !isAway) return false;

        String tail = rawRest;
        String low = rest;
        if (low.startsWith("player ")) {
            tail = tail.substring(7).strip();
            low = tail.toLowerCase(Locale.ROOT);
        }
        if (low.startsWith("look away")) tail = tail.substring(9).strip();
        else if (low.startsWith("stop looking")) tail = tail.substring(12).strip();
        else if (low.startsWith("look at")) tail = tail.substring(7).strip();
        else if (low.startsWith("aim at")) tail = tail.substring(6).strip();
        if (tail.toLowerCase(Locale.ROOT).startsWith("from ")) tail = tail.substring(5).strip();
        if (tail.toLowerCase(Locale.ROOT).startsWith("at ")) tail = tail.substring(3).strip();

        com.scriptcraft.hud.LookFilter lf;
        if (tail.isEmpty()) {
            lf = com.scriptcraft.hud.LookFilter.simple(com.scriptcraft.hud.LookFilter.KIND_ANY, "", 8.0);
        } else {
            try {
                List<Token> toks = Tokenizer.tokenize(tail);
                int[] pos = {0};
                lf = parseLookFilterTokens(toks, pos);
            } catch (ParseException ex) {
                error(headerLine, ex.getMessage());
                return true;
            }
        }
        parseKeyed(headerLine, isAway ? ScriptEvent.LOOK_AWAY : ScriptEvent.LOOK_AT, lf.encode(), body);
        return true;
    }

    private com.scriptcraft.hud.LookFilter parseLookFilterTokens(List<Token> t, int[] idxRef) throws ParseException {
        int i = idxRef[0];
        String kind = com.scriptcraft.hud.LookFilter.KIND_ANY;
        String filter = "";
        double range = 6.0;
        String world = "";
        double lx = 0, ly = 0, lz = 0, locRad = 1.5;
        boolean above = false;
        float offsetY = Float.NaN;

        if (i < t.size() && !t.get(i).quoted()) {
            String w = word(t, i);
            if (w.equals("a") || w.equals("an") || w.equals("the")) {
                i++;
                w = word(t, i);
            }
            if (w.equals("block") || w.equals("blocks") || w.equals("player") || w.equals("players")
                    || w.equals("entity") || w.equals("entities") || w.equals("mob") || w.equals("mobs")
                    || w.equals("npc") || w.equals("npcs") || w.equals("location") || w.equals("loc")
                    || w.equals("pos") || w.equals("point") || w.equals("any")) {
                kind = com.scriptcraft.hud.LookFilter.normalizeKind(w);
                i++;
            }
        }

        if (com.scriptcraft.hud.LookFilter.KIND_LOCATION.equals(kind)) {
            if (i + 2 < t.size() && looksNumericOrCoord(t, i)) {
                lx = parseDouble(t.get(i++).value().replace(",", ""));
                ly = parseDouble(t.get(i++).value().replace(",", ""));
                lz = parseDouble(t.get(i++).value().replace(",", ""));
            } else if (i < t.size() && t.get(i).quoted()) {
                String[] sp = t.get(i++).value().replace(",", " ").trim().split("\\s+");
                if (sp.length >= 3) {
                    lx = parseDouble(sp[0]);
                    ly = parseDouble(sp[1]);
                    lz = parseDouble(sp[2]);
                }
            }
        } else if (i < t.size() && (t.get(i).quoted() || (!isLookOptKeyword(word(t, i)) && !word(t, i).equals("for") && !word(t, i).equals("to")))) {
            filter = t.get(i++).value().replace("\"", "").strip();
        }

        while (i < t.size()) {
            String kw = word(t, i);
            if ((kw.equals("range") || kw.equals("distance") || kw.equals("max_distance")) && i + 1 < t.size()) {
                range = parseDouble(t.get(i + 1).value());
                i += 2;
            } else if ((kw.equals("radius") || kw.equals("within")) && i + 1 < t.size()) {
                locRad = parseDouble(t.get(i + 1).value());
                i += 2;
            } else if ((kw.equals("world") || kw.equals("in")) && i + 1 < t.size()) {
                if (kw.equals("in") && word(t, i + 1).equals("world") && i + 2 < t.size()) {
                    world = t.get(i + 2).value().replace("\"", "").strip();
                    i += 3;
                } else {
                    world = t.get(i + 1).value().replace("\"", "").strip();
                    i += 2;
                }
            } else if (kw.equals("above_target") || kw.equals("above-target") || kw.equals("world_anchor") || kw.equals("world-anchor") || kw.equals("floating")) {
                above = true;
                i++;
                if (word(t, i).equals("offset") && i + 1 < t.size()) {
                    offsetY = (float) parseDouble(t.get(i + 1).value());
                    i += 2;
                }
            } else if (kw.equals("offset") && i + 1 < t.size() && above) {
                offsetY = (float) parseDouble(t.get(i + 1).value());
                i += 2;
            } else {
                break;
            }
        }
        idxRef[0] = i;
        return new com.scriptcraft.hud.LookFilter(kind, filter, range, world, lx, ly, lz, locRad, above, offsetY);
    }

    private static boolean isLookOptKeyword(String w) {
        return w.equals("range") || w.equals("distance") || w.equals("max_distance")
                || w.equals("radius") || w.equals("within") || w.equals("world") || w.equals("in")
                || w.equals("above_target") || w.equals("above-target") || w.equals("world_anchor")
                || w.equals("world-anchor") || w.equals("floating") || w.equals("offset")
                || w.equals("enter_anim") || w.equals("exit_anim") || w.equals("idle_anim")
                || w.equals("anim_in") || w.equals("anim_out") || w.equals("anim_amp") || w.equals("anim_ease");
    }

    private boolean tryParseAiEventHeader(Line headerLine, String rawRest, String rest, List<Line> body) {
        String[][] specs = {
                {"ai spot target", "SPOT"}, {"ai spot player", "SPOT"},
                {"npc spot player", "SPOT"}, {"npc spot target", "SPOT"},
                {"mob spot player", "SPOT"}, {"mob spot target", "SPOT"},
                {"entity spot player", "SPOT"}, {"entity spot target", "SPOT"},
                {"ai lose target", "LOSE"}, {"ai lose player", "LOSE"},
                {"npc lose target", "LOSE"}, {"npc lose player", "LOSE"},
                {"mob lose target", "LOSE"}, {"mob lose player", "LOSE"},
                {"entity lose target", "LOSE"},
                {"ai reach waypoint", "WP"}, {"npc reach waypoint", "WP"},
                {"mob reach waypoint", "WP"}, {"entity reach waypoint", "WP"},
                {"patrol reach waypoint", "WP"}, {"reach patrol point", "WP"},
                {"ai state change", "STATE"}, {"npc state change", "STATE"},
                {"mob state change", "STATE"}, {"entity state change", "STATE"},
                {"ai hear sound", "HEAR"}, {"npc hear sound", "HEAR"},
                {"mob hear sound", "HEAR"}, {"entity hear sound", "HEAR"}
        };
        for (String[] sp : specs) {
            String prefix = sp[0];
            if (rest.equals(prefix) || rest.startsWith(prefix + " ")) {
                ScriptEvent ev = switch (sp[1]) {
                    case "SPOT" -> ScriptEvent.AI_SPOT_TARGET;
                    case "LOSE" -> ScriptEvent.AI_LOSE_TARGET;
                    case "WP" -> ScriptEvent.AI_REACH_WAYPOINT;
                    case "STATE" -> ScriptEvent.AI_STATE_CHANGE;
                    default -> ScriptEvent.AI_HEAR_SOUND;
                };
                String tail = rawRest.length() > prefix.length() ? rawRest.substring(prefix.length()).strip() : "";
                if (tail.toLowerCase(Locale.ROOT).startsWith("of ")) tail = tail.substring(3).strip();
                else if (tail.toLowerCase(Locale.ROOT).startsWith("for ")) tail = tail.substring(4).strip();
                else if (tail.toLowerCase(Locale.ROOT).startsWith("in ")) tail = tail.substring(3).strip();
                String filter = tail.replace("\"", "").replace("'", "").strip();
                parseKeyed(headerLine, ev, filter.isEmpty() ? "*" : filter, body);
                return true;
            }
        }
        return false;
    }

    private void parseDefinePatrol(Line headerLine, String raw, List<Line> body) {
        String id = raw.replace("\"", "").replace("'", "").strip().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9_.:-]{1,64}")) {
            error(headerLine, "некорректный id маршрута патруля '" + raw + "'");
            return;
        }
        String world = "";
        String mode = PatrolDefinition.MODE_LOOP;
        double speed = 0.9;
        List<PatrolDefinition.Waypoint> pts = new ArrayList<>();
        for (Line line : body) {
            String txt = line.text().strip();
            int colon = txt.indexOf(':');
            if (colon <= 0) {
                error(line, "ожидается 'ключ: значение' в define patrol");
                continue;
            }
            String k = txt.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String v = txt.substring(colon + 1).strip();
            switch (k) {
                case "world", "dimension" -> world = v.replace("\"", "").replace("'", "").strip();
                case "mode", "loop" -> mode = PatrolDefinition.normalizeMode(v.replace("\"", "").strip());
                case "speed" -> {
                    try { speed = Double.parseDouble(v.strip()); } catch (NumberFormatException e) { error(line, "некорректная speed: " + v); }
                }
                case "point", "waypoint", "wp", "pos" -> {
                    try {
                        List<Token> ptToks = Tokenizer.tokenize(v);
                        if (ptToks.size() < 3) {
                            error(line, "нужно: point: X Y Z [wait 3s] [look YAW PITCH]");
                            continue;
                        }
                        double px = Double.parseDouble(ptToks.get(0).value().replace(",", ""));
                        double py = Double.parseDouble(ptToks.get(1).value().replace(",", ""));
                        double pz = Double.parseDouble(ptToks.get(2).value().replace(",", ""));
                        int waitTicks = 0;
                        float yaw = 0f, pitch = 0f;
                        boolean hasLook = false;
                        int pi = 3;
                        while (pi < ptToks.size()) {
                            String kw = ptToks.get(pi).value().toLowerCase(Locale.ROOT);
                            if (kw.equals("wait") && pi + 1 < ptToks.size()) {
                                String ws = ptToks.get(pi + 1).value().toLowerCase(Locale.ROOT);
                                if (ws.endsWith("t") || ws.endsWith("ticks")) {
                                    waitTicks = (int) Math.round(Double.parseDouble(ws.replaceAll("[^0-9.-]", "")));
                                    pi += 2;
                                } else if (ws.endsWith("s") || ws.endsWith("sec")) {
                                    waitTicks = (int) Math.round(Double.parseDouble(ws.replaceAll("[^0-9.-]", "")) * 20.0);
                                    pi += 2;
                                } else {
                                    double num = Double.parseDouble(ws);
                                    String unit = pi + 2 < ptToks.size() ? ptToks.get(pi + 2).value().toLowerCase(Locale.ROOT) : "";
                                    if (unit.startsWith("tick")) { waitTicks = (int) Math.round(num); pi += 3; }
                                    else if (unit.startsWith("sec")) { waitTicks = (int) Math.round(num * 20.0); pi += 3; }
                                    else { waitTicks = (int) Math.round(num * 20.0); pi += 2; }
                                }
                            } else if ((kw.equals("look") || kw.equals("facing")) && pi + 1 < ptToks.size()) {
                                yaw = Float.parseFloat(ptToks.get(pi + 1).value());
                                hasLook = true;
                                if (pi + 2 < ptToks.size() && NUMBER.matcher(ptToks.get(pi + 2).value()).matches()) {
                                    pitch = Float.parseFloat(ptToks.get(pi + 2).value());
                                    pi += 3;
                                } else {
                                    pi += 2;
                                }
                            } else {
                                pi++;
                            }
                        }
                        pts.add(new PatrolDefinition.Waypoint(px, py, pz, Math.max(0, waitTicks), yaw, pitch, hasLook));
                    } catch (Exception ex) {
                        error(line, "ошибка в точке маршрута: " + ex.getMessage());
                    }
                }
                default -> error(line, "неизвестное свойство define patrol: '" + k + "' (world, mode, speed, point)");
            }
        }
        patrols.put(id, new PatrolDefinition(id, world, mode, speed, pts));
    }

    private void parseDefineAi(Line headerLine, String raw, List<Line> body) {
        String id = raw.replace("\"", "").replace("'", "").strip().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9_.:-]{1,64}")) {
            error(headerLine, "некорректный id профиля ИИ '" + raw + "'");
            return;
        }
        Map<String, String> p = parseProperties(body);
        try {
            int loseTicks = parseDurationTicksProp(p.getOrDefault("lose_time", p.get("memory")), 100);
            int invTicks = parseDurationTicksProp(p.getOrDefault("investigate_time", p.get("search_time")), 80);
            int atkCd = parseDurationTicksProp(p.getOrDefault("attack_cooldown", "20t"), 20);
            aiProfiles.put(id, new AiProfileDefinition(
                    id,
                    p.getOrDefault("patrol", ""),
                    doubleProp(p, "vision_range", doubleProp(p, "vision", 16.0)),
                    floatProp(p, "vision_fov", floatProp(p, "fov", 110f)),
                    doubleProp(p, "hearing_range", doubleProp(p, "hearing", 12.0)),
                    p.getOrDefault("target", p.getOrDefault("targets", AiProfileDefinition.TARGET_PLAYERS)),
                    !p.containsKey("ignore_creative") || boolProp(p, "ignore_creative"),
                    p.getOrDefault("ignore_permission", p.getOrDefault("ally_permission", "")),
                    p.getOrDefault("behavior", p.getOrDefault("mode", AiProfileDefinition.BEHAVIOR_ATTACK)),
                    doubleProp(p, "patrol_speed", doubleProp(p, "speed", 0.85)),
                    doubleProp(p, "chase_speed", 1.20),
                    doubleProp(p, "attack_range", 2.2),
                    floatProp(p, "attack_damage", floatProp(p, "damage", 4.0f)),
                    atkCd,
                    loseTicks,
                    invTicks,
                    !p.containsKey("open_doors") || boolProp(p, "open_doors"),
                    !p.containsKey("return_home") || boolProp(p, "return_home"),
                    p.getOrDefault("idle_anim", p.getOrDefault("idle_animation", "")),
                    p.getOrDefault("walk_anim", p.getOrDefault("walk_animation", "")),
                    p.getOrDefault("chase_anim", p.getOrDefault("chase_animation", "")),
                    p.getOrDefault("attack_anim", p.getOrDefault("attack_animation", "")),
                    p.getOrDefault("investigate_anim", p.getOrDefault("investigate_animation", "")),
                    p.getOrDefault("flee_anim", p.getOrDefault("flee_animation", ""))
            ));
        } catch (Exception e) {
            error(headerLine, "ошибка в define ai '" + id + "': " + e.getMessage());
        }
    }

    private static double doubleProp(Map<String, String> p, String key, double def) {
        String v = p.get(key);
        if (v == null || v.isBlank()) return def;
        try {
            return Double.parseDouble(v.strip());
        } catch (NumberFormatException ignored) {
            return def;
        }
    }

    private static int parseDurationTicksProp(@Nullable String raw, int defTicks) {
        if (raw == null || raw.isBlank()) return defTicks;
        String s = raw.strip().toLowerCase(Locale.ROOT);
        try {
            if (s.endsWith("ticks") || s.endsWith("tick") || s.endsWith("t")) {
                return Math.max(1, (int) Math.round(Double.parseDouble(s.replaceAll("[^0-9.-]", ""))));
            }
            if (s.endsWith("seconds") || s.endsWith("second") || s.endsWith("sec") || s.endsWith("s")) {
                return Math.max(1, (int) Math.round(Double.parseDouble(s.replaceAll("[^0-9.-]", "")) * 20.0));
            }
            double val = Double.parseDouble(s);
            return Math.max(1, (int) Math.round(val));
        } catch (NumberFormatException ignored) {
            return defTicks;
        }
    }

    @Nullable
    private Action tryParseV154Action(String head, List<Token> t, boolean hasBlock, List<Line> children) throws ParseException {
        // 1. Vanilla Menu Overlays: overlay screen "<id>" on [vanilla] <menu> [for|to <target>]:
        //                           attach screen "<id>" to [vanilla] <menu> [for|to <target>]:
        if ((head.equals("overlay") || head.equals("attach")) && word(t, 1).equals("screen")) {
            return parseVanillaOverlayBlock(t, head.equals("attach"), hasBlock, children);
        }
        if ((head.equals("remove") || head.equals("detach") || head.equals("delete"))
                && (word(t, 1).equals("overlay") || (word(t, 1).equals("vanilla") && word(t, 2).equals("overlay")))) {
            int idx = word(t, 1).equals("vanilla") ? 3 : 2;
            ExprParser.Parsed idP = ExprParser.parseAtom(t, idx);
            idx = idP.end();
            String menu = null;
            Target target = new Target.Self();
            while (idx < t.size()) {
                String kw = word(t, idx);
                if ((kw.equals("from") || kw.equals("on")) && idx + 1 < t.size()) {
                    idx++;
                    if (word(t, idx).equals("vanilla")) idx++;
                    if (idx < t.size()) {
                        menu = com.scriptcraft.script.runtime.MenuNames.normalize(t.get(idx).value());
                        idx++;
                    }
                } else if ((kw.equals("for") || kw.equals("to")) && idx + 1 < t.size()) {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается игрок после '" + kw + "'");
                    target = tp.target();
                    idx = tp.end();
                } else {
                    break;
                }
            }
            return new com.scriptcraft.script.runtime.V154Actions.RemoveVanillaOverlay(target, idP.expression(), menu);
        }
        if ((head.equals("clear") || head.equals("remove"))
                && ((word(t, 1).equals("vanilla") && (word(t, 2).equals("overlays") || word(t, 2).equals("overlay")))
                || (word(t, 1).equals("all") && word(t, 2).equals("vanilla") && word(t, 3).equals("overlays")))) {
            int idx = word(t, 1).equals("all") ? 4 : 3;
            String menu = null;
            Target target = new Target.Self();
            while (idx < t.size()) {
                String kw = word(t, idx);
                if ((kw.equals("of") || kw.equals("on") || kw.equals("from")) && idx + 1 < t.size()) {
                    idx++;
                    if (word(t, idx).equals("vanilla")) idx++;
                    if (idx < t.size()) {
                        menu = com.scriptcraft.script.runtime.MenuNames.normalize(t.get(idx).value());
                        idx++;
                    }
                } else if ((kw.equals("for") || kw.equals("to")) && idx + 1 < t.size()) {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается игрок после '" + kw + "'");
                    target = tp.target();
                    idx = tp.end();
                } else {
                    break;
                }
            }
            return new com.scriptcraft.script.runtime.V154Actions.ClearVanillaOverlays(target, menu);
        }

        // 2. Spotlights (фонарики, прожекторы, фары)
        if ((head.equals("spawn") || head.equals("create") || head.equals("set"))
                && word(t, 1).equals("spotlight") && t.size() >= 4) {
            if (head.equals("set") && !word(t, 3).equals("at")) {
                return parseUpdateSpotlight(t);
            }
            return parseSpawnSpotlight(t, false);
        }
        if (head.equals("attach") && word(t, 1).equals("spotlight")) {
            return parseSpawnSpotlight(t, true);
        }
        if (head.equals("move") && word(t, 1).equals("spotlight")) {
            ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
            int idx = idP.end();
            if (word(t, idx).equals("to") || word(t, idx).equals("at")) idx++;
            Expression locE = null, xE = null, yE = null, zE = null;
            if (idx + 2 < t.size() && looksNumericOrCoord(t, idx)) {
                ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                xE = xp.expression(); yE = yp.expression(); zE = zp.expression();
            } else {
                ExprParser.Parsed lp = ExprParser.parse(t, idx);
                locE = lp.expression();
            }
            return new com.scriptcraft.script.runtime.V154Actions.MoveSpotlight(idP.expression(), locE, xE, yE, zE);
        }
        if ((head.equals("remove") || head.equals("delete")) && word(t, 1).equals("spotlight") && t.size() >= 3) {
            ExprParser.Parsed idP = ExprParser.parse(t, 2);
            return new com.scriptcraft.script.runtime.V154Actions.RemoveSpotlight(idP.expression());
        }
        if ((head.equals("clear") || head.equals("remove"))
                && (word(t, 1).equals("spotlights") || (word(t, 1).equals("all") && word(t, 2).equals("spotlights")))) {
            return new com.scriptcraft.script.runtime.V154Actions.ClearSpotlights();
        }

        // 3. World Decals (декали / наклейки на поверхности)
        if ((head.equals("place") || head.equals("spawn") || head.equals("set"))
                && word(t, 1).equals("decal")) {
            return parsePlaceDecal(t);
        }
        if ((head.equals("remove") || head.equals("delete")) && word(t, 1).equals("decal") && t.size() >= 3) {
            ExprParser.Parsed idP = ExprParser.parse(t, 2);
            return new com.scriptcraft.script.runtime.V154Actions.RemoveDecal(idP.expression());
        }
        if ((head.equals("remove") || head.equals("clear")) && word(t, 1).equals("decals")
                && (word(t, 2).equals("in") && word(t, 3).equals("radius") || word(t, 2).equals("within"))) {
            int rIdx = word(t, 2).equals("within") ? 3 : 4;
            ExprParser.Parsed rP = ExprParser.parseAtom(t, rIdx);
            int cur = rP.end();
            if (word(t, cur).equals("blocks") || word(t, cur).equals("block")) cur++;
            Expression locE = null;
            Target centerT = null;
            if ((word(t, cur).equals("of") || word(t, cur).equals("around") || word(t, cur).equals("at")) && cur + 1 < t.size()) {
                TargetParser.Parsed tp = TargetParser.parse(t, cur + 1);
                if (tp != null && tp.end() == t.size()) {
                    centerT = tp.target();
                } else {
                    locE = ExprParser.parse(t, cur + 1).expression();
                }
            }
            return new com.scriptcraft.script.runtime.V154Actions.RemoveDecalsInRadius(rP.expression(), locE, centerT);
        }
        if ((head.equals("clear") || head.equals("remove"))
                && (word(t, 1).equals("decals") || (word(t, 1).equals("all") && word(t, 2).equals("decals")))) {
            return new com.scriptcraft.script.runtime.V154Actions.ClearDecals();
        }

        // 4. AI & Patrols (NPC + Mobs)
        if (head.equals("set") && word(t, 1).equals("ai") && word(t, 2).equals("of")) {
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, 3);
            if (entP == null) throw new ParseException("нужно: set ai of <npc/сущность> to \"<профиль>\"");
            expectWord(t, entP.end(), "to");
            ExprParser.Parsed profP = ExprParser.parse(t, entP.end() + 1);
            return new com.scriptcraft.script.runtime.V154Actions.SetAiProfile(entP.target(), profP.expression());
        }
        if (head.equals("apply") && word(t, 1).equals("ai")) {
            ExprParser.Parsed profP = ExprParser.parseAtom(t, 2);
            expectWord(t, profP.end(), "to");
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, profP.end() + 1);
            if (entP == null) throw new ParseException("нужно: apply ai \"<профиль>\" to <npc/сущность>");
            return new com.scriptcraft.script.runtime.V154Actions.SetAiProfile(entP.target(), profP.expression());
        }
        if (head.equals("set") && word(t, 1).equals("patrol") && word(t, 2).equals("of")) {
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, 3);
            if (entP == null) throw new ParseException("нужно: set patrol of <npc/сущность> to \"<маршрут>\"");
            expectWord(t, entP.end(), "to");
            ExprParser.Parsed patP = ExprParser.parse(t, entP.end() + 1);
            return new com.scriptcraft.script.runtime.V154Actions.SetPatrol(entP.target(), patP.expression());
        }
        if ((head.equals("clear") || head.equals("remove")) && word(t, 1).equals("ai") && word(t, 2).equals("of")) {
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, 3);
            if (entP == null) throw new ParseException("нужно: clear ai of <npc/сущность>");
            return new com.scriptcraft.script.runtime.V154Actions.ClearAi(entP.target());
        }
        if (head.equals("set") && word(t, 1).equals("ai") && word(t, 2).equals("state") && word(t, 3).equals("of")) {
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, 4);
            if (entP == null) throw new ParseException("нужно: set ai state of <npc/сущность> to idle|patrol|investigate|chase|attack|flee|return");
            expectWord(t, entP.end(), "to");
            ExprParser.Parsed stP = ExprParser.parse(t, entP.end() + 1);
            return new com.scriptcraft.script.runtime.V154Actions.SetAiState(entP.target(), stP.expression());
        }
        if (head.equals("set") && word(t, 1).equals("ai") && word(t, 2).equals("target") && word(t, 3).equals("of")) {
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, 4);
            if (entP == null) throw new ParseException("нужно: set ai target of <npc/сущность> to <цель>");
            expectWord(t, entP.end(), "to");
            if (word(t, entP.end() + 1).equals("none") || word(t, entP.end() + 1).equals("null")) {
                return new com.scriptcraft.script.runtime.V154Actions.SetAiTarget(entP.target(), null);
            }
            TargetParser.ParsedEntity tgtP = TargetParser.parseEntity(t, entP.end() + 1);
            if (tgtP == null) throw new ParseException("ожидается цель после 'to'");
            return new com.scriptcraft.script.runtime.V154Actions.SetAiTarget(entP.target(), tgtP.target());
        }
        if ((head.equals("clear") || head.equals("remove")) && word(t, 1).equals("ai") && word(t, 2).equals("target") && word(t, 3).equals("of")) {
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, 4);
            if (entP == null) throw new ParseException("нужно: clear ai target of <npc/сущность>");
            return new com.scriptcraft.script.runtime.V154Actions.SetAiTarget(entP.target(), null);
        }
        if (head.equals("make") && t.size() >= 4) {
            TargetParser.ParsedEntity entP = TargetParser.parseEntity(t, 1);
            if (entP != null && word(t, entP.end()).equals("investigate")) {
                int idx = entP.end() + 1;
                if (word(t, idx).equals("at")) idx++;
                Expression locE = null, xE = null, yE = null, zE = null;
                if (idx + 2 < t.size() && looksNumericOrCoord(t, idx)) {
                    ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                    ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                    xE = xp.expression(); yE = yp.expression(); zE = zp.expression();
                } else {
                    locE = ExprParser.parse(t, idx).expression();
                }
                return new com.scriptcraft.script.runtime.V154Actions.InvestigateLocation(entP.target(), locE, xE, yE, zE);
            }
        }
        if ((head.equals("notify") && word(t, 1).equals("ai") && (word(t, 2).equals("sound") || word(t, 2).equals("noise")))
                || (head.equals("alert") && word(t, 1).equals("ai"))) {
            int idx = head.equals("notify") ? 3 : 2;
            if (word(t, idx).equals("at")) idx++;
            Expression locE = null, xE = null, yE = null, zE = null, radE = null;
            if (idx + 2 < t.size() && looksNumericOrCoord(t, idx)) {
                ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                xE = xp.expression(); yE = yp.expression(); zE = zp.expression();
                idx = zp.end();
            } else {
                ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                locE = lp.expression();
                idx = lp.end();
            }
            if ((word(t, idx).equals("radius") || word(t, idx).equals("range") || word(t, idx).equals("within")) && idx + 1 < t.size()) {
                radE = ExprParser.parseAtom(t, idx + 1).expression();
            }
            return new com.scriptcraft.script.runtime.V154Actions.NotifyAiSound(locE, xE, yE, zE, radE);
        }
        if (head.equals("add") && word(t, 1).equals("patrol") && (word(t, 2).equals("point") || word(t, 2).equals("waypoint"))) {
            int idx = 3;
            if (word(t, idx).equals("at")) idx++;
            Expression locE = null, xE = null, yE = null, zE = null, waitE = null, yawE = null, pitchE = null, idE = null;
            if (idx + 2 < t.size() && looksNumericOrCoord(t, idx)) {
                ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                xE = xp.expression(); yE = yp.expression(); zE = zp.expression();
                idx = zp.end();
            } else {
                ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                locE = lp.expression();
                idx = lp.end();
            }
            while (idx < t.size()) {
                String kw = word(t, idx);
                if (kw.equals("wait") && idx + 1 < t.size()) {
                    ExprParser.Parsed wp = ExprParser.parseAtom(t, idx + 1);
                    waitE = parseDurationSecondsExpr(t, idx + 1, wp);
                    idx = afterDuration(t, idx + 1, wp.end());
                } else if ((kw.equals("look") || kw.equals("facing")) && idx + 1 < t.size()) {
                    ExprParser.Parsed ywp = ExprParser.parseAtom(t, idx + 1);
                    yawE = ywp.expression();
                    idx = ywp.end();
                    if (idx < t.size() && !word(t, idx).equals("to")) {
                        ExprParser.Parsed pp = ExprParser.parseAtom(t, idx);
                        pitchE = pp.expression();
                        idx = pp.end();
                    }
                } else if (kw.equals("to") && idx + 1 < t.size()) {
                    idx++;
                    if (word(t, idx).equals("patrol")) idx++;
                    ExprParser.Parsed ip = ExprParser.parseAtom(t, idx);
                    idE = ip.expression();
                    idx = ip.end();
                } else {
                    idx++;
                }
            }
            if (idE == null) throw new ParseException("нужно: add patrol point <X Y Z | loc> [wait 3s] [look yaw pitch] to \"<маршрут>\"");
            return new com.scriptcraft.script.runtime.V154Actions.AddPatrolPoint(idE, locE, xE, yE, zE, waitE, yawE, pitchE);
        }
        if ((head.equals("clear") || head.equals("remove")) && word(t, 1).equals("patrol") && t.size() >= 3) {
            ExprParser.Parsed idP = ExprParser.parse(t, 2);
            return new com.scriptcraft.script.runtime.V154Actions.ClearPatrol(idP.expression());
        }
        return null;
    }

    private Action parseVanillaOverlayBlock(List<Token> t, boolean persistent, boolean hasBlock, List<Line> children) throws ParseException {
        if (!hasBlock || children.isEmpty()) {
            throw new ParseException("нужно: overlay screen \"<id>\" on vanilla <menu> [for <цель>]: и элементы ниже с отступом");
        }
        String id = quoted(t, 2);
        int idx = 3;
        String prep = word(t, idx);
        if (!prep.equals("on") && !prep.equals("to") && !prep.equals("over")) {
            throw new ParseException("ожидается 'on vanilla <меню>' или 'to vanilla <меню>'");
        }
        idx++;
        if (word(t, idx).equals("vanilla")) idx++;
        if (idx >= t.size()) {
            throw new ParseException("укажите имя ванильного меню (inventory, pause, options, chest, crafting, chat и т.д.)");
        }
        String menu = com.scriptcraft.script.runtime.MenuNames.normalize(t.get(idx).value());
        if (!com.scriptcraft.script.runtime.MenuNames.known(menu)) {
            throw new ParseException("неизвестное ванильное меню: '" + t.get(idx).value() + "'");
        }
        idx++;
        Target target = new Target.Self();
        while (idx < t.size()) {
            String kw = word(t, idx);
            if (kw.equals("for") || kw.equals("to")) {
                TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                if (tp == null) throw new ParseException("ожидается цель после '" + kw + "' (например: for player)");
                target = tp.target();
                idx = tp.end();
            } else if ((kw.equals("enter_anim") || kw.equals("open_anim") || kw.equals("in_anim")
                    || kw.equals("idle_anim") || kw.equals("loop_anim")
                    || kw.equals("exit_anim") || kw.equals("close_anim") || kw.equals("out_anim")
                    || kw.equals("anim_in") || kw.equals("in_ms")
                    || kw.equals("anim_out") || kw.equals("out_ms")
                    || kw.equals("anim_amp") || kw.equals("amp")
                    || kw.equals("anim_ease") || kw.equals("ease")) && idx + 1 < t.size()) {
                idx += 2;
            } else {
                throw new ParseException("лишнее слово в заголовке overlay screen: '" + t.get(idx).value() + "'");
            }
        }
        List<ScreenElement> elements = new ArrayList<>();
        for (ParsedElement pe : parseScreenBody(children)) {
            elements.add(pe.element());
        }
        return new com.scriptcraft.script.runtime.V154Actions.SetVanillaOverlay(target, id, menu, persistent, elements);
    }

    private Action parseSpawnSpotlight(List<Token> t, boolean isAttach) throws ParseException {
        ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
        int idx = idP.end();
        EntityTarget attachEnt = null;
        byte mode = com.scriptcraft.script.runtime.SpotlightManager.MODE_WORLD;
        Expression locE = null, xE = null, yE = null, zE = null;
        Expression yawE = null, pitchE = null, towardsE = null;
        Expression colE = null, rangeE = null, angleE = null, intE = null;
        Expression spinE = null, flickE = null, beamAlphaE = null;
        boolean beam = true;
        Target viewer = null;

        if (isAttach) {
            expectWord(t, idx, "to");
            TargetParser.ParsedEntity ep = TargetParser.parseEntity(t, idx + 1);
            if (ep == null) throw new ParseException("нужно: attach spotlight \"<id>\" to <игрок/сущность> ...");
            attachEnt = ep.target();
            mode = com.scriptcraft.script.runtime.SpotlightManager.MODE_LOOK;
            idx = ep.end();
        } else if (word(t, idx).equals("at")) {
            idx++;
            if (idx + 2 < t.size() && looksNumericOrCoord(t, idx)) {
                ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                xE = xp.expression(); yE = yp.expression(); zE = zp.expression();
                idx = zp.end();
            } else {
                ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                locE = lp.expression();
                idx = lp.end();
            }
        }

        while (idx < t.size()) {
            String kw = word(t, idx);
            switch (kw) {
                case "body" -> {
                    mode = com.scriptcraft.script.runtime.SpotlightManager.MODE_BODY;
                    idx++;
                }
                case "mode" -> {
                    String m = word(t, idx + 1);
                    if (m.equals("body") || m.equals("vehicle") || m.equals("car") || m.equals("headlight")) {
                        mode = com.scriptcraft.script.runtime.SpotlightManager.MODE_BODY;
                    } else if (m.equals("left_hand") || m.equals("offhand")) {
                        mode = com.scriptcraft.script.runtime.SpotlightManager.MODE_LOOK;
                        xE = new Expression.Literal(-0.24);
                        yE = new Expression.Literal(-0.16);
                        zE = new Expression.Literal(0.28);
                    } else {
                        mode = com.scriptcraft.script.runtime.SpotlightManager.MODE_LOOK;
                    }
                    idx += 2;
                }
                case "yaw" -> {
                    ExprParser.Parsed ywp = ExprParser.parseAtom(t, idx + 1);
                    yawE = ywp.expression();
                    idx = ywp.end();
                }
                case "pitch" -> {
                    ExprParser.Parsed pp = ExprParser.parseAtom(t, idx + 1);
                    pitchE = pp.expression();
                    idx = pp.end();
                }
                case "offset" -> {
                    ExprParser.Parsed xp = ExprParser.parseAtom(t, idx + 1);
                    ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                    ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                    xE = xp.expression(); yE = yp.expression(); zE = zp.expression();
                    idx = zp.end();
                }
                case "facing", "direction", "dir" -> {
                    ExprParser.Parsed ywp = ExprParser.parseAtom(t, idx + 1);
                    yawE = ywp.expression();
                    idx = ywp.end();
                    if (idx < t.size() && looksNumericOrCoord(t, idx)) {
                        ExprParser.Parsed pp = ExprParser.parseAtom(t, idx);
                        pitchE = pp.expression();
                        idx = pp.end();
                    }
                }
                case "towards", "target" -> {
                    ExprParser.Parsed tp = ExprParser.parseAtom(t, idx + 1);
                    towardsE = tp.expression();
                    idx = tp.end();
                }
                case "color" -> {
                    ExprParser.Parsed cp = ExprParser.parseAtom(t, idx + 1);
                    colE = cp.expression();
                    idx = cp.end();
                }
                case "range", "distance", "length" -> {
                    ExprParser.Parsed rp = ExprParser.parseAtom(t, idx + 1);
                    rangeE = rp.expression();
                    idx = rp.end();
                }
                case "angle", "fov", "cone" -> {
                    ExprParser.Parsed ap = ExprParser.parseAtom(t, idx + 1);
                    angleE = ap.expression();
                    idx = ap.end();
                }
                case "intensity", "brightness", "power" -> {
                    ExprParser.Parsed ip = ExprParser.parseAtom(t, idx + 1);
                    intE = ip.expression();
                    idx = ip.end();
                }
                case "spin", "rotate" -> {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    spinE = sp.expression();
                    idx = sp.end();
                }
                case "flicker" -> {
                    ExprParser.Parsed fp = ExprParser.parseAtom(t, idx + 1);
                    flickE = fp.expression();
                    idx = fp.end();
                }
                case "beam", "volumetric" -> {
                    beam = true;
                    idx++;
                    if (word(t, idx).equals("alpha") && idx + 1 < t.size()) {
                        ExprParser.Parsed ba = ExprParser.parseAtom(t, idx + 1);
                        beamAlphaE = ba.expression();
                        idx = ba.end();
                    } else if (idx < t.size() && looksNumericOrCoord(t, idx)) {
                        ExprParser.Parsed ba = ExprParser.parseAtom(t, idx);
                        beamAlphaE = ba.expression();
                        idx = ba.end();
                    }
                }
                case "no" -> {
                    if (word(t, idx + 1).equals("beam") || word(t, idx + 1).equals("volumetric")) {
                        beam = false;
                        idx += 2;
                    } else {
                        idx++;
                    }
                }
                case "for", "to" -> {
                    TargetParser.Parsed vp = TargetParser.parse(t, idx + 1);
                    if (vp == null) throw new ParseException("ожидается игрок после '" + kw + "'");
                    viewer = vp.target();
                    idx = vp.end();
                }
                default -> throw new ParseException("неизвестный параметр spotlight: '" + t.get(idx).value() + "'");
            }
        }
        return new com.scriptcraft.script.runtime.V154Actions.SpawnSpotlight(
                idP.expression(), attachEnt, mode, locE, xE, yE, zE, yawE, pitchE, towardsE,
                colE, rangeE, angleE, intE, spinE, flickE, beam, beamAlphaE, viewer);
    }

    private Action parseUpdateSpotlight(List<Token> t) throws ParseException {
        ExprParser.Parsed idP = ExprParser.parseAtom(t, 2);
        int idx = idP.end();
        String prop = word(t, idx);
        idx++;
        if (word(t, idx).equals("to")) idx++;
        ExprParser.Parsed v1 = ExprParser.parseAtom(t, idx);
        Expression v2 = null;
        if (v1.end() < t.size()) {
            v2 = ExprParser.parseAtom(t, v1.end()).expression();
        }
        return new com.scriptcraft.script.runtime.V154Actions.UpdateSpotlight(idP.expression(), prop, v1.expression(), v2);
    }

    private Action parsePlaceDecal(List<Token> t) throws ParseException {
        int idx = 2;
        Expression idE = null;
        if (idx < t.size() && !word(t, idx).equals("at") && !word(t, idx).equals("texture")) {
            ExprParser.Parsed ip = ExprParser.parseAtom(t, idx);
            idE = ip.expression();
            idx = ip.end();
        }
        Expression locE = null, xE = null, yE = null, zE = null;
        Expression faceE = null, texE = null, wE = null, hE = null;
        Expression rotE = null, colE = null, alphaE = null, ttlE = null;
        boolean emissive = false, persistent = false;
        Target viewer = null;

        while (idx < t.size()) {
            String kw = word(t, idx);
            switch (kw) {
                case "at" -> {
                    idx++;
                    if (idx + 2 < t.size() && looksNumericOrCoord(t, idx)) {
                        ExprParser.Parsed xp = ExprParser.parseAtom(t, idx);
                        ExprParser.Parsed yp = ExprParser.parseAtom(t, xp.end());
                        ExprParser.Parsed zp = ExprParser.parseAtom(t, yp.end());
                        xE = xp.expression(); yE = yp.expression(); zE = zp.expression();
                        idx = zp.end();
                    } else {
                        ExprParser.Parsed lp = ExprParser.parseAtom(t, idx);
                        locE = lp.expression();
                        idx = lp.end();
                    }
                }
                case "face", "side", "on" -> {
                    ExprParser.Parsed fp = ExprParser.parseAtom(t, idx + 1);
                    faceE = fp.expression();
                    idx = fp.end();
                }
                case "texture", "tex", "image", "sprite" -> {
                    ExprParser.Parsed tp = ExprParser.parseAtom(t, idx + 1);
                    texE = tp.expression();
                    idx = tp.end();
                }
                case "size" -> {
                    String rawSz = idx + 1 < t.size() ? t.get(idx + 1).value() : "";
                    int xPos = rawSz.toLowerCase(Locale.ROOT).indexOf('x');
                    if (xPos > 0 && xPos + 1 < rawSz.length()) {
                        try {
                            wE = new Expression.Literal(Double.parseDouble(rawSz.substring(0, xPos)));
                            hE = new Expression.Literal(Double.parseDouble(rawSz.substring(xPos + 1)));
                            idx += 2;
                        } catch (NumberFormatException e) {
                            ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                            wE = sp.expression(); hE = sp.expression();
                            idx = sp.end();
                        }
                    } else {
                        ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                        wE = sp.expression(); hE = sp.expression();
                        idx = sp.end();
                    }
                }
                case "scale" -> {
                    ExprParser.Parsed sp = ExprParser.parseAtom(t, idx + 1);
                    wE = sp.expression(); hE = sp.expression();
                    idx = sp.end();
                }
                case "rotation", "rot", "rotate" -> {
                    ExprParser.Parsed rp = ExprParser.parseAtom(t, idx + 1);
                    rotE = rp.expression();
                    idx = rp.end();
                }
                case "color", "tint" -> {
                    ExprParser.Parsed cp = ExprParser.parseAtom(t, idx + 1);
                    colE = cp.expression();
                    idx = cp.end();
                }
                case "alpha", "opacity" -> {
                    ExprParser.Parsed ap = ExprParser.parseAtom(t, idx + 1);
                    alphaE = ap.expression();
                    idx = ap.end();
                }
                case "emissive", "glow", "fullbright" -> {
                    emissive = true;
                    idx++;
                }
                case "persistent", "persist", "save" -> {
                    persistent = true;
                    idx++;
                }
                case "ttl", "duration", "for" -> {
                    if (kw.equals("for") && idx + 1 < t.size()) {
                        TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                        if (tp != null && !looksNumericOrCoord(t, idx + 1)) {
                            viewer = tp.target();
                            idx = tp.end();
                            break;
                        }
                    }
                    ExprParser.Parsed dp = ExprParser.parseAtom(t, idx + 1);
                    ttlE = parseDurationSecondsExpr(t, idx + 1, dp);
                    idx = afterDuration(t, idx + 1, dp.end());
                }
                case "to" -> {
                    TargetParser.Parsed tp = TargetParser.parse(t, idx + 1);
                    if (tp == null) throw new ParseException("ожидается игрок после 'to'");
                    viewer = tp.target();
                    idx = tp.end();
                }
                default -> throw new ParseException("неизвестный параметр decal: '" + t.get(idx).value() + "'");
            }
        }
        if (texE == null) {
            throw new ParseException("нужно указать texture \"<путь>\" в place decal");
        }
        return new com.scriptcraft.script.runtime.V154Actions.PlaceDecal(
                idE, locE, xE, yE, zE, faceE, texE, wE, hE, rotE, colE, alphaE, emissive, ttlE, persistent, viewer);
    }

    private boolean looksNumericOrCoord(List<Token> t, int idx) {
        if (idx >= t.size()) return false;
        Token tok = t.get(idx);
        if (tok.quoted()) return false;
        String v = tok.value();
        return NUMBER.matcher(v).matches() || (v.startsWith("{") && v.endsWith("}")) || v.startsWith("~");
    }
}
