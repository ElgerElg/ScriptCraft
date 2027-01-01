package com.scriptcraft.script;

import com.scriptcraft.network.InputSyncPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.script.engine.SimpleProgram;
import com.scriptcraft.script.engine.ScriptProgram;
import com.scriptcraft.script.parser.EventHandler;
import com.scriptcraft.script.runtime.*;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * Project only predictable cancellation decisions. Never run an action, a script function,
 * random expression or a loop while polling. The real event still runs on attempted input.
 */
public final class InputPolicy {
    private InputPolicy() {}
    private record Rule(String token, ScriptEvent event, List<EventHandler> handlers, Map<String,String> fields) {}
    private static final List<Rule> rules = new ArrayList<>();
    private static final Map<UUID, Set<String>> sent = new HashMap<>();
    private static final Map<UUID, Map<String,Integer>> attempts = new HashMap<>();
    private static InputSyncPacket base;
    private static final Set<String> fixed = new LinkedHashSet<>();

    public static void clear() {
        rules.clear();
        fixed.clear();
        sent.clear();
        attempts.clear();
        base = null;
    }

    public static void forget(UUID id) {
        sent.remove(id);
        attempts.remove(id);
    }

    static void configure(ScriptProgram program, InputSyncPacket packet) {
        clear();
        base = packet;
        add(program, ScriptEvent.JUMP, "$jump", Map.of());
        add(program, ScriptEvent.SPRINT, "$sprint", Map.of("sprinting","true"));
        add(program, ScriptEvent.SNEAK, "$sneak", Map.of("sneaking","true"));
        add(program, ScriptEvent.MOVE, "$move", Map.of("moved","true","turned","false"));
        add(program, ScriptEvent.TURN_AROUND, "$turn", Map.of("moved","false","turned","true"));
        add(program, ScriptEvent.MOVE_OR_TURN, "$bothMove", Map.of("moved","true","turned","false"));
        add(program, ScriptEvent.MOVE_OR_TURN, "$bothTurn", Map.of("moved","false","turned","true"));
        for (String menu : packet.menus()) {
            if (!menu.startsWith("$")) add(program, ScriptEvent.OPEN, menu, Map.of("menu",menu));
        }
        add(program, ScriptEvent.KEY, InputSync.ESC_TOKEN, Map.of("key","escape"));
        for (ScriptEvent event : List.of(ScriptEvent.KEY, ScriptEvent.KEY_HOLD)) {
            Set<String> keys = new LinkedHashSet<>();
            for (var h : program.eventHandlers(event)) {
                if (h.filter() == null) continue;
                String filter = h.filter().split("@", 2)[0];
                if ("any".equals(filter)) {
                    for (char c : "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray()) keys.add(String.valueOf(c));
                    for (int i=1; i<=12; i++) keys.add("f"+i);
                    keys.addAll(List.of("left","right","up","down","space","tab","enter","backspace","delete",
                            "lctrl","rctrl","lshift","rshift","lalt","ralt","grave"));
                } else keys.add(filter);
            }
            for (String key : keys) {
                if (key.equals("escape") || key.length() > 27) continue;
                add(program, event, "$key:"+key, Map.of("key",key,"screen","none"));
                add(program, event, "$gui:"+key, Map.of("key",key));
            }
        }
    }

    private static void add(ScriptProgram p, ScriptEvent event, String token, Map<String,String> fields) {
        List<EventHandler> handlers = p.eventHandlers(event);
        if (fields.containsKey("key")) {
            String key = fields.get("key");
            handlers = handlers.stream().filter(h -> {
                if (h.filter() == null) return true;
                if (token.startsWith("$key:") && h.filter().contains("@")) return false;
                String name = h.filter().split("@", 2)[0];
                return name.equals("any") || name.equalsIgnoreCase(key);
            }).toList();
        }
        if (handlers.stream().noneMatch(h -> InputSync.containsCancel(h.actions()))) return;
        if (!token.equals(InputSync.ESC_TOKEN) && !token.startsWith("$gui:") && handlers.stream().allMatch(h -> h.actions().stream()
                .map(Action::unwrap).allMatch(a -> a instanceof Actions.CancelEvent || a instanceof Actions.UncancelEvent))) {
            ExecutionContext ctx = new ExecutionContext(null, null, null);
            fields.forEach(ctx::setPlaceholder);
            for (var h : handlers)
                if (SimpleProgram.matchesFilter(event, h.filter(), ctx)) predict(h.actions(), ctx);
            if (ctx.isCancelled()) fixed.add(token);
            return;
        }
        rules.add(new Rule(token, event, handlers, fields));
    }

    public static boolean blocked(ServerPlayer p, String token) {
        return sent.getOrDefault(p.getUUID(), Set.of()).contains(token);
    }

    public static void refresh(ServerPlayer p) {
        if (base == null || (rules.isEmpty() && sent.containsKey(p.getUUID()))) return;
        Set<String> deny = new LinkedHashSet<>(fixed);
        String title = com.scriptcraft.screen.ScreenManager.activeScreen(p);
        for (Rule rule : rules) {
            boolean gui = rule.token.equals(InputSync.ESC_TOKEN) || rule.token.startsWith("$gui:");
            if (gui && title == null) continue;
            try {
                ExecutionContext ctx = new ExecutionContext(p.getServer(), p, null);
                rule.fields.forEach(ctx::setPlaceholder);
                if (gui) ctx.setPlaceholder("screen", title);
                for (var h : rule.handlers) {
                    if (SimpleProgram.matchesFilter(rule.event, h.filter(), ctx)) {
                        ctx.setScript(h.file());
                        if (!predict(h.actions(), ctx)) break;
                    }
                }
                if (ctx.isCancelled()) deny.add(rule.token);
            } catch (RuntimeException ignored) {
                // An unresolved value cannot justify suppressing client input.
            }
        }
        if (deny.equals(sent.get(p.getUUID()))) return;
        sent.put(p.getUUID(), Set.copyOf(deny));
        ModNetwork.sendTo(p, new InputSyncPacket(base.keys(),base.menus(),List.copyOf(deny)));
    }

    // A decision that could not be predicted still ends the current sprint on the client.
    public static void stopSprint(ServerPlayer p) {
        if (base == null || blocked(p, "$sprint")) return;
        var tokens = new ArrayList<>(sent.getOrDefault(p.getUUID(), Set.of()));
        tokens.add("$stopSprint");
        ModNetwork.sendTo(p, new InputSyncPacket(base.keys(), base.menus(), tokens));
    }

    // A suppressed attempt has no vanilla packet. Only accept currently denied actions.
    public static void attempted(ServerPlayer p, String token) {
        if (!blocked(p, token) || !Set.of("$jump","$sprint","$sneak","$move","$turn","$bothMove","$bothTurn").contains(token)) return;
        int tick = p.getServer().getTickCount();
        var last = attempts.computeIfAbsent(p.getUUID(), k -> new HashMap<>());
        if (tick - last.getOrDefault(token, tick-4) < 4) return;
        last.put(token, tick);
        switch (token) {
            case "$jump" -> { if (p.onGround()) ScriptLoader.fireEvent(ScriptEvent.JUMP, p); }
            case "$sprint" -> ScriptLoader.fireEvent(ScriptEvent.SPRINT, p, Map.of("sprinting","true"));
            case "$sneak" -> ScriptLoader.fireEvent(ScriptEvent.SNEAK, p, Map.of("sneaking","true"));
            case "$move", "$turn", "$bothMove", "$bothTurn" -> {
                var event = token.startsWith("$both") ? ScriptEvent.MOVE_OR_TURN :
                        token.equals("$move") ? ScriptEvent.MOVE : ScriptEvent.TURN_AROUND;
                var ph = new HashMap<String,String>();
                ph.put("x", Expression.toText(p.getX()));
                ph.put("y", Expression.toText(p.getY()));
                ph.put("z", Expression.toText(p.getZ()));
                ph.put("yaw", Expression.toText((double)p.getYRot()));
                ph.put("pitch", Expression.toText((double)p.getXRot()));
                for (var key : List.of("x","y","z","yaw","pitch")) ph.put("from_" + key, ph.get(key));
                ph.put("distance", "0");
                ph.put("moved", Boolean.toString(event == ScriptEvent.MOVE || token.equals("$bothMove")));
                ph.put("turned", Boolean.toString(event == ScriptEvent.TURN_AROUND || token.equals("$bothTurn")));
                ScriptLoader.fireEvent(event, p, ph);
            }
        }
    }

    static boolean predict(List<Action> actions, ExecutionContext ctx) {
        for (Action wrapped : actions) {
            Action a = Action.unwrap(wrapped);
            if (a instanceof Actions.CancelEvent) ctx.cancelEvent();
            else if (a instanceof Actions.UncancelEvent) ctx.uncancelEvent();
            else if (a instanceof Actions.Stop || a instanceof Actions.Wait) return false;
            else if (a instanceof Actions.If branch) {
                if (!safe(branch.condition())) {
                    // Unknown branches can contain an exception to a ban or stop execution.
                    ctx.uncancelEvent();
                    return false;
                }
                if (!predict(branch.condition().test(ctx) ? branch.then() : branch.otherwise(), ctx)) return false;
            } else if (InputSync.containsCancel(List.of(a))) {
                ctx.uncancelEvent();
                return false;
            }
        }
        return true;
    }

    private static boolean safe(Condition c) {
        if (c instanceof Condition.And x) return safe(x.left()) && safe(x.right());
        if (c instanceof Condition.Or x) return safe(x.left()) && safe(x.right());
        if (c instanceof Condition.Not x) return safe(x.inner());
        if (c instanceof Condition.Compare x) return safe(x.left()) && safe(x.right());
        if (c instanceof Condition.IsSet x) return safe(x.value());
        if (c instanceof Condition.Truthy x) return safe(x.value());
        if (c instanceof Condition.Holding x) return x.target() instanceof Target.Self && safe(x.itemExpr());
        if (c instanceof Condition.Permission x) return x.target() instanceof Target.Self && safe(x.nodeExpr());
        if (c instanceof Condition.InWorld x) return x.target() instanceof Target.Self && safe(x.worldExpr());
        if (c instanceof Condition.GameModeIs x) return x.target() instanceof Target.Self;
        return c instanceof Condition.State x && x.target() instanceof Target.Self;
    }

    private static boolean safe(Expression e) {
        if (e == null || e instanceof Expression.Literal) return true;
        if (e instanceof Expression.Variable x) {
            String key = x.rawName().replace("%player%", "").replace("%uuid%", "");
            return !key.startsWith("_") && !key.contains("%") && !key.endsWith("::*");
        }
        if (e instanceof Expression.Text x) return !x.raw().contains("%") ||
                Set.of("%moved%","%turned%","%sprinting%","%walking%","%moving%","%sneaking%","%player%","%uuid%","%key%","%menu%","%screen%").contains(x.raw());
        if (e instanceof Expression.MathBinary x) return safe(x.left()) && safe(x.right());
        if (e instanceof Expression.Property x) return x.target() instanceof Target.Self;
        if (e instanceof ScriptAttributes.Read x) return x.target() instanceof EntityTarget.Players players
                && players.target() instanceof Target.Self;
        return false;
    }
}
