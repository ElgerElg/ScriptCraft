package com.scriptcraft.script.engine;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.BlockDefinition;
import com.scriptcraft.script.parser.CommandDefinition;
import com.scriptcraft.script.parser.EventHandler;
import com.scriptcraft.script.parser.ItemDefinition;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.script.parser.FunctionDefinition;
import com.scriptcraft.script.parser.ParseResult;
import com.scriptcraft.script.parser.PeriodHandler;
import com.scriptcraft.script.runtime.Action;
import com.scriptcraft.script.runtime.Actions;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.Functions;
import com.scriptcraft.script.runtime.HudActions;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.script.runtime.ScriptRuntimeException;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Программа встроенного движка. Неизменяема: при /sc reload создаётся новая и
 * атомарно подменяет старую, поэтому выполняющийся код никогда не видит "полузагруженные" скрипты.
 */
public final class SimpleProgram implements ScriptProgram {
    private final ParseResult parsed;

    SimpleProgram(ParseResult parsed) {
        this.parsed = parsed;
    }

    @Override
    public List<BlockDefinition> blocks() {
        return parsed.blocks();
    }

    @Override
    public List<ItemDefinition> items() {
        return parsed.items();
    }

    @Override
    public Map<String, com.scriptcraft.script.parser.EntityDefinition> entities() {
        return parsed.entities();
    }

    @Override
    public Map<String, com.scriptcraft.script.parser.TabDefinition> tabs() {
        return parsed.tabs();
    }

    @Override
    public Map<String, com.scriptcraft.script.parser.SkinDefinition> skins() {
        return parsed.skins();
    }

    @Override
    public List<com.scriptcraft.script.parser.RecipeDefinition> recipes() {
        return parsed.recipes();
    }

    @Override
    public List<com.scriptcraft.script.parser.RegionDefinition> regions() {
        return parsed.regions();
    }

    @Override
    public List<com.scriptcraft.script.parser.LootTableDefinition> loots() {
        return parsed.loots();
    }

    @Override
    public java.util.Map<String, com.scriptcraft.script.parser.AttributeDefinition> attributes() {
        return parsed.attributes();
    }

    @Override
    public Map<String, com.scriptcraft.script.parser.ParticleDefinition> particles() {
        Map<String, com.scriptcraft.script.parser.ParticleDefinition> map = new LinkedHashMap<>();
        for (com.scriptcraft.script.parser.ParticleDefinition p : parsed.particles()) {
            map.put(p.id(), p);
        }
        return map;
    }

    @Override
    public List<com.scriptcraft.script.parser.PatrolDefinition> patrols() {
        return parsed.patrols();
    }

    @Override
    public List<com.scriptcraft.script.parser.AiProfileDefinition> aiProfiles() {
        return parsed.aiProfiles();
    }

    @Override
    public Map<String, com.scriptcraft.script.parser.KeybindDefinition> keybinds() {
        return parsed.keybinds();
    }

    @Override
    public Set<String> commandNames() {
        return parsed.commands().keySet();
    }

    @Override
    public int commandPermission(String name) {
        CommandDefinition def = parsed.commands().get(name);
        return def == null ? -1 : def.permissionLevel();
    }

    @Override
    public CommandDefinition command(String name) {
        return parsed.commands().get(name);
    }

    @Override
    public java.util.List<EventHandler> eventHandlers(ScriptEvent event) {
        return parsed.events().getOrDefault(event, List.of());
    }

    @Override
    public void fireEvent(ScriptEvent event, ExecutionContext ctx) {
        if (ctx.player() != null && ctx.placeholderOrNull("screen") == null) {
            String active = com.scriptcraft.screen.ScreenManager.activeScreen(ctx.player());
            if (active != null) {
                ctx.setPlaceholder("screen", active);
            }
        }
        for (EventHandler handler : parsed.events().getOrDefault(event, List.of())) {
            if (!matchesFilter(event, handler.filter(), ctx)) {
                continue;
            }
            ctx.setScript(handler.file());
            long prof = com.scriptcraft.script.ScriptProfiler.start();
            try {
                runActions(handler.actions(), ctx);
            } catch (RuntimeException e) {
                String errFile = ctx.script() != null && !ctx.script().isEmpty() ? ctx.script() : handler.file();
                ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка в 'on {}' ({}): {}", event.scriptName(), errFile, e.getMessage());
                ScriptLoader.noteRuntime(errFile, ctx.line(), e.getMessage(), ctx.player(), ctx.server());
            } finally {
                com.scriptcraft.script.ScriptProfiler.end(prof, handler.file(), "on " + event.scriptName());
            }
        }
    }

    public static boolean matchesFilter(ScriptEvent event, String handlerFilter, ExecutionContext ctx) {
        if (handlerFilter == null || handlerFilter.isEmpty()) {
            return true;
        }
        return switch (event) {
            case KEY, KEY_RELEASE, KEY_HOLD -> {
                String key = ctx.placeholder("key");
                String screen = ctx.placeholderOrNull("screen");
                int at = handlerFilter.indexOf('@');
                String wantKey = at >= 0 ? handlerFilter.substring(0, at) : handlerFilter;
                String wantScreen = at >= 0 ? handlerFilter.substring(at + 1) : null;
                boolean keyOk = wantKey.equals("any") || wantKey.equalsIgnoreCase(key);
                if (!keyOk) {
                    yield false;
                }
                if (wantScreen == null) {
                    yield true;
                }
                boolean hasScreen = screen != null && !screen.isEmpty() && !screen.equals("none");
                if (wantScreen.equals("*")) {
                    yield hasScreen;
                }
                yield hasScreen && wantScreen.equalsIgnoreCase(screen);
            }
            case KEYBIND_PRESS, KEYBIND_RELEASE, KEYBIND_HOLD -> {
                String kb = ctx.placeholder("keybind");
                String screen = ctx.placeholderOrNull("screen");
                int at = handlerFilter.indexOf('@');
                String wantKb = (at >= 0 ? handlerFilter.substring(0, at) : handlerFilter).strip();
                String wantScreen = at >= 0 ? handlerFilter.substring(at + 1).strip() : null;
                boolean kbOk = wantKb.equals("any") || wantKb.equals("*") || wantKb.equalsIgnoreCase(kb);
                if (!kbOk) {
                    yield false;
                }
                if (wantScreen == null || wantScreen.isEmpty()) {
                    yield true;
                }
                boolean hasScreen = screen != null && !screen.isEmpty() && !screen.equals("none");
                if (wantScreen.equals("*")) {
                    yield hasScreen;
                }
                yield hasScreen && wantScreen.equalsIgnoreCase(screen);
            }
            case OPEN, CLOSE -> {
                String menu = ctx.placeholder("menu");
                yield handlerFilter.equals("any") || handlerFilter.equalsIgnoreCase(menu);
            }
            case SCREEN_OPEN, SCREEN_CLOSE -> {
                String screen = ctx.placeholder("screen");
                yield handlerFilter.equals("*") || handlerFilter.equals("any") || handlerFilter.equalsIgnoreCase(screen);
            }
            case GUI_CHANGE -> {
                String elem = ctx.placeholder("element");
                yield handlerFilter.equals("*") || handlerFilter.equals("any") || handlerFilter.equalsIgnoreCase(elem);
            }
            case GUI_DRAG_START, GUI_DRAG, GUI_DRAG_END -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String grp = ctx.placeholder("group");
                String el = ctx.placeholder("element");
                String scr = ctx.placeholder("screen");
                int at = handlerFilter.indexOf('@');
                if (at >= 0) {
                    String wantScr = handlerFilter.substring(0, at).strip();
                    String wantTarget = handlerFilter.substring(at + 1).strip();
                    boolean scrOk = wantScr.isEmpty() || wantScr.equals("*") || wantScr.equalsIgnoreCase(scr);
                    boolean tOk = wantTarget.isEmpty() || wantTarget.equals("*")
                            || (!grp.isEmpty() && wantTarget.equalsIgnoreCase(grp))
                            || (!el.isEmpty() && wantTarget.equalsIgnoreCase(el));
                    yield scrOk && tOk;
                }
                yield (!grp.isEmpty() && handlerFilter.equalsIgnoreCase(grp))
                        || (!el.isEmpty() && handlerFilter.equalsIgnoreCase(el))
                        || handlerFilter.equalsIgnoreCase(scr);
            }
            case NPC_CLICK, NPC_ATTACK -> {
                String npc = ctx.placeholder("npc");
                yield handlerFilter.equals("*") || handlerFilter.equals("any") || handlerFilter.equalsIgnoreCase(npc);
            }
            case AI_SPOT_TARGET, AI_LOSE_TARGET, AI_REACH_WAYPOINT, AI_STATE_CHANGE, AI_HEAR_SOUND -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String npc = ctx.placeholder("npc");
                String ent = ctx.placeholder("entity");
                String pat = ctx.placeholder("patrol");
                String st = ctx.placeholder("ai_state");
                String newSt = ctx.placeholder("new_state");
                yield handlerFilter.equalsIgnoreCase(npc)
                        || handlerFilter.equalsIgnoreCase(ent)
                        || handlerFilter.equalsIgnoreCase(pat)
                        || handlerFilter.equalsIgnoreCase(st)
                        || handlerFilter.equalsIgnoreCase(newSt);
            }
            case REGION_ENTER, REGION_LEAVE -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String reg = ctx.placeholder("region").toLowerCase(Locale.ROOT);
                boolean matched = false;
                for (String raw : handlerFilter.split(",")) {
                    String want = raw.strip().toLowerCase(Locale.ROOT);
                    if (want.isEmpty()) continue;
                    if (want.equals(reg) || (!want.contains(":") && reg.endsWith(":" + want))) {
                        matched = true;
                        break;
                    }
                }
                yield matched;
            }
            case WORLD_SCREEN_CLICK -> {
                String scr = ctx.placeholder("screen");
                String el = ctx.placeholder("element");
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                int colon = handlerFilter.indexOf('@');
                if (colon >= 0) {
                    String wantScr = handlerFilter.substring(0, colon).strip();
                    String wantEl = handlerFilter.substring(colon + 1).strip();
                    boolean scrOk = wantScr.isEmpty() || wantScr.equals("*") || wantScr.equalsIgnoreCase(scr);
                    boolean elOk = wantEl.isEmpty() || wantEl.equals("*") || wantEl.equalsIgnoreCase(el);
                    yield scrOk && elOk;
                }
                yield handlerFilter.equalsIgnoreCase(scr) || handlerFilter.equalsIgnoreCase(el);
            }
            case STEER, MOUNT, DISMOUNT -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String veh = ctx.placeholder("vehicle").toLowerCase(Locale.ROOT);
                boolean matched = false;
                for (String raw : handlerFilter.split(",")) {
                    String want = raw.strip().toLowerCase(Locale.ROOT);
                    if (want.isEmpty()) continue;
                    if (want.equals(veh) || (!want.contains(":") && veh.endsWith(":" + want))) {
                        matched = true;
                        break;
                    }
                }
                yield matched;
            }
            case RIGHT_CLICK -> {
                String blk = ctx.placeholder("block");
                String ent = ctx.placeholderOrNull("clicked_entity");
                String itm = ctx.placeholder("item");
                boolean isEntity = ent != null && !ent.isEmpty();
                boolean isAir = !isEntity && (blk == null || blk.isEmpty() || "minecraft:air".equalsIgnoreCase(blk));
                if ("block".equalsIgnoreCase(handlerFilter)) {
                    yield !isEntity && !isAir;
                }
                if ("air".equalsIgnoreCase(handlerFilter)) {
                    yield isAir;
                }
                if ("entity".equalsIgnoreCase(handlerFilter)) {
                    yield isEntity;
                }
                if (handlerFilter.startsWith("item:")) {
                    String want = handlerFilter.substring(5).strip();
                    String got = itm == null ? "" : itm.toLowerCase(Locale.ROOT);
                    yield !want.isEmpty() && (want.equals(got) || (!want.contains(":") && got.endsWith(":" + want)));
                }
                if (handlerFilter.startsWith("on:")) {
                    String want = handlerFilter.substring(3).strip();
                    String gotBlk = blk == null ? "" : blk.toLowerCase(Locale.ROOT);
                    String gotEnt = ent == null ? "" : ent.toLowerCase(Locale.ROOT);
                    yield !want.isEmpty() && (want.equals(gotBlk) || (!want.contains(":") && gotBlk.endsWith(":" + want))
                            || want.equals(gotEnt) || (!want.contains(":") && gotEnt.endsWith(":" + want)));
                }
                yield true;
            }
            case LEFT_CLICK -> {
                String blk = ctx.placeholder("block");
                boolean isAir = blk == null || blk.isEmpty() || "minecraft:air".equalsIgnoreCase(blk);
                if ("block".equalsIgnoreCase(handlerFilter)) {
                    yield !isAir;
                }
                if ("air".equalsIgnoreCase(handlerFilter)) {
                    yield isAir;
                }
                yield true;
            }
            case ITEM_USE_START, ITEM_USE_TICK, ITEM_USE_STOP -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String item = ctx.placeholder("item").toLowerCase(Locale.ROOT);
                boolean matched = false;
                for (String raw : handlerFilter.split(",")) {
                    String want = raw.strip().toLowerCase(Locale.ROOT);
                    if (want.isEmpty()) continue;
                    if (want.equals(item) || (!want.contains(":") && item.endsWith(":" + want))) {
                        matched = true;
                        break;
                    }
                }
                yield matched;
            }
            case TAB_COMPLETE -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String cmd = ctx.placeholder("command");
                String rootCmd = ctx.placeholder("root_command");
                boolean matched = false;
                for (String item : handlerFilter.split(",")) {
                    String want = item.strip();
                    if (want.startsWith("/")) {
                        want = want.substring(1).strip();
                    }
                    if (!want.isEmpty() && (want.equalsIgnoreCase(cmd) || (!rootCmd.isEmpty() && want.equalsIgnoreCase(rootCmd)))) {
                        matched = true;
                        break;
                    }
                }
                yield matched;
            }
            case DAMAGE -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String vType = ctx.placeholder("victim_type").toLowerCase(Locale.ROOT);
                String vId = ctx.placeholder("victim").toLowerCase(Locale.ROOT);
                String aType = ctx.placeholder("attacker_type").toLowerCase(Locale.ROOT);
                if ("player".equals(handlerFilter) || "players".equals(handlerFilter)) {
                    yield "minecraft:player".equals(vType);
                }
                if ("mob".equals(handlerFilter) || "mobs".equals(handlerFilter) || "non_player".equals(handlerFilter)) {
                    yield !"minecraft:player".equals(vType);
                }
                if ("by_player".equals(handlerFilter)) {
                    yield "minecraft:player".equals(aType);
                }
                boolean matched = false;
                for (String raw : handlerFilter.split(",")) {
                    String want = raw.strip().toLowerCase(Locale.ROOT);
                    if (want.isEmpty()) continue;
                    if (("player".equals(want) || "players".equals(want)) && "minecraft:player".equals(vType)) {
                        matched = true;
                        break;
                    }
                    if (want.equals(vType) || want.equals(vId)
                            || (!want.contains(":") && (vType.endsWith(":" + want) || vId.endsWith(":" + want)))) {
                        matched = true;
                        break;
                    }
                }
                yield matched;
            }
            case PLAYER_ANIM_START, PLAYER_ANIM_TICK, PLAYER_ANIM_FINISH,
                    GEO_ENTITY_ANIM_START, GEO_ENTITY_ANIM_TICK, GEO_ENTITY_ANIM_FINISH,
                    GEO_BLOCK_ANIM_START, GEO_BLOCK_ANIM_TICK, GEO_BLOCK_ANIM_FINISH,
                    GEO_ITEM_ANIM_START, GEO_ITEM_ANIM_TICK, GEO_ITEM_ANIM_FINISH,
                    GEO_PROP_ANIM_START, GEO_PROP_ANIM_TICK, GEO_PROP_ANIM_FINISH -> {
                if (handlerFilter.equals("*") || handlerFilter.equals("any")) {
                    yield true;
                }
                String actual = ctx.placeholder("animation").toLowerCase(Locale.ROOT);
                String actualShort = actual.contains(":") ? actual.substring(actual.indexOf(':') + 1) : actual;
                String propSlot = ctx.placeholder("prop").toLowerCase(Locale.ROOT);
                boolean matched = false;
                for (String raw : handlerFilter.split(",")) {
                    String want = raw.strip().toLowerCase(Locale.ROOT);
                    if (want.isEmpty()) continue;
                    if (want.equals(actual) || (!want.contains(":") && want.equals(actualShort))
                            || (!propSlot.isEmpty() && (want.equals(propSlot + ":" + actual)
                            || want.equals(propSlot + ":" + actualShort)
                            || want.equals(propSlot)))) {
                        matched = true;
                        break;
                    }
                }
                yield matched;
            }
            default -> true;
        };
    }

    @Override
    public void fireScriptEvent(ScriptEvent event, Predicate<String> files, MinecraftServer server) {
        for (EventHandler handler : parsed.events().getOrDefault(event, List.of())) {
            if (!files.test(handler.file())) {
                continue;
            }
            if (handler.eachPlayer()) {
                // Копия списка: обработчик может кого-то кикнуть/телепортировать между мирами.
                for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
                    runSafely(event, handler, new ExecutionContext(server, player, null));
                }
            } else {
                runSafely(event, handler, new ExecutionContext(server, null, null));
            }
        }
    }

    @Override
    public void replayHud(Predicate<String> files, MinecraftServer server) {
        List<ServerPlayer> players = List.copyOf(server.getPlayerList().getPlayers());
        if (players.isEmpty()) {
            return;
        }
        for (ScriptEvent event : List.of(ScriptEvent.LOAD, ScriptEvent.JOIN)) {
            for (EventHandler handler : parsed.events().getOrDefault(event, List.of())) {
                if (!files.test(handler.file())) {
                    continue;
                }
                List<Action> hud = hudActions(handler.actions());
                if (hud.isEmpty()) {
                    continue;
                }
                for (ServerPlayer player : players) {
                    ExecutionContext ctx = new ExecutionContext(server, player, null);
                    ctx.setScript(handler.file());
                    try {
                        Actions.runAll(hud, ctx);
                    } catch (RuntimeException e) {
                        String message = e.getMessage() == null ? e.toString() : e.getMessage();
                        String errFile = ctx.script() != null && !ctx.script().isEmpty() ? ctx.script() : handler.file();
                        ScriptCraft.LOGGER.warn("[ScriptCraft] HUD {} не обновился: {}", errFile, message);
                        ScriptLoader.noteRuntime(errFile, ctx.line(), message, player, server);
                    }
                }
            }
        }
    }

    /** create hud, полосы, текст и hide/show vanilla. Вложенные if не повторяются. */
    private static List<Action> hudActions(List<Action> actions) {
        List<Action> hud = new ArrayList<>();
        for (Action action : actions) {
            Action raw = Action.unwrap(action);
            if (raw instanceof HudActions.CreateHud || raw instanceof HudActions.Vanilla
                    || raw instanceof HudActions.SetBar || raw instanceof HudActions.SetText
                    || raw instanceof HudActions.Visibility || raw instanceof HudActions.Remove
                    || raw instanceof HudActions.Clear
                    || raw instanceof com.scriptcraft.script.runtime.V154Actions.CreateLookHud) {
                hud.add(action);
            }
        }
        return hud;
    }

    /** Каждый запуск — свой контекст и лимит; ошибка не прерывает остальные обработчики и игроков. */
    private static void runSafely(ScriptEvent event, EventHandler handler, ExecutionContext ctx) {
        ctx.setScript(handler.file());
        long prof = com.scriptcraft.script.ScriptProfiler.start();
        try {
            runActions(handler.actions(), ctx);
        } catch (RuntimeException e) {
            String errFile = ctx.script() != null && !ctx.script().isEmpty() ? ctx.script() : handler.file();
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка в 'on {}' ({}): {}", event.scriptName(), errFile, e.getMessage());
            ScriptLoader.noteRuntime(errFile, ctx.line(), e.getMessage(), ctx.player(), ctx.server());
        } finally {
            com.scriptcraft.script.ScriptProfiler.end(prof, handler.file(), "on " + event.scriptName());
        }
    }

    @Override
    public boolean runCommand(String name, ExecutionContext ctx) {
        Map<String, CommandDefinition> commands = parsed.commands();
        CommandDefinition def = commands.get(name);
        if (def == null) {
            return false;
        }
        ctx.setScript(def.file());
        long prof = com.scriptcraft.script.ScriptProfiler.start();
        try {
            runActions(def.actions(), ctx);
        } finally {
            com.scriptcraft.script.ScriptProfiler.end(prof, def.file(), "/" + name);
        }
        return true;
    }

    @Override
    public void callFunction(String name, List<Object> args, ExecutionContext ctx) {
        FunctionDefinition def = parsed.functions().get(name.toLowerCase(Locale.ROOT));
        if (def == null) {
            throw new ScriptRuntimeException(Messages.get("fn.unknown", name));
        }
        if (args.size() != def.params().size()) {
            throw new ScriptRuntimeException(Messages.get("fn.arity", def.name(), def.params().size(), args.size()));
        }
        if (!ctx.enterFunction()) {
            throw new ScriptRuntimeException(Messages.get("fn.depth"));
        }
        Map<String, Object> frame = new LinkedHashMap<>();
        String previous = ctx.script();
        int prevLine = ctx.line();
        boolean pushed = false;
        boolean completed = false;
        try {
            for (int i = 0; i < args.size(); i++) {
                FunctionDefinition.Param param = def.params().get(i);
                frame.put(param.key(), Functions.coerce(param.type(), args.get(i), ctx, param.name()));
            }
            ctx.pushFrame(frame);
            pushed = true;
            ctx.setScript(def.file());
            long prof = com.scriptcraft.script.ScriptProfiler.start();
            try {
                Actions.runAll(def.actions(), ctx);
                completed = true;
            } finally {
                com.scriptcraft.script.ScriptProfiler.end(prof, def.file(), "fn " + def.name());
            }
        } finally {
            if (ctx.isWaiting()) {
                if (pushed) {
                    ctx.appendContinuation(new Actions.ExitFunctionFrame(previous));
                }
            } else {
                if (pushed) {
                    ctx.popFrame();
                }
                if (completed) {
                    ctx.setScript(previous);
                    ctx.setLine(prevLine);
                }
                ctx.exitFunction();
            }
        }
    }

    @Override
    public void tickEvery(MinecraftServer server) {
        int tick = server.getTickCount();
        for (PeriodHandler handler : parsed.periods()) {
            if (tick < 1 || handler.periodTicks() < 1 || tick % handler.periodTicks() != 0) {
                continue;
            }
            ExecutionContext ctx = new ExecutionContext(server, null, null);
            ctx.setScript(handler.file());
            long prof = com.scriptcraft.script.ScriptProfiler.start();
            try {
                runActions(handler.actions(), ctx);
            } catch (RuntimeException e) {
                String errFile = ctx.script() != null && !ctx.script().isEmpty() ? ctx.script() : handler.file();
                ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка в 'every' ({}): {}", errFile, e.getMessage());
                ScriptLoader.noteRuntime(errFile, ctx.line(), e.getMessage(), null, server);
            } finally {
                com.scriptcraft.script.ScriptProfiler.end(prof, handler.file(), "every " + handler.periodTicks() + "t");
            }
        }
    }

    private static void runActions(List<Action> actions, ExecutionContext ctx) {
        Actions.runAll(actions, ctx);
    }
}
