package com.scriptcraft.script.runtime;

import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.OpenScreenPacket;
import com.scriptcraft.screen.ScreenDescription;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.script.variables.VariableStore;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * БЕЛЫЙ СПИСОК действий, доступных скриптам. Новое действие = новый record здесь + правило в ScriptParser.
 * Всё, чего здесь нет, скрипт сделать не может.
 */
public final class Actions {
    private Actions() {
    }

    /** Выполняет действия по очереди; каждое действие расходует один шаг бюджета (защита от зависаний). */
    public static void runAll(List<Action> actions, ExecutionContext ctx) {
        ctx.enterRun();
        try {
            for (int i = 0; i < actions.size(); i++) {
                if (ctx.isStopped() || ctx.isWaiting()) {
                    return;
                }
                ctx.step();
                actions.get(i).execute(ctx);
                if (ctx.isWaiting()) {
                    if (i + 1 < actions.size()) {
                        ctx.appendContinuation(actions.subList(i + 1, actions.size()));
                    }
                    return;
                }
            }
        } finally {
            if (ctx.exitRun() && ctx.isWaiting()) {
                int ticks = ctx.consumeWaitTicks();
                List<Action> next = ctx.consumeContinuation();
                if (!next.isEmpty()) {
                    ScriptScheduler.schedule(ctx, ticks, next);
                }
            }
        }
    }

    // ------------------------------------------------------------------ переменные

    /** set {name} to <значение> */
    public record SetVariable(String rawName, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Object v = value.evaluate(ctx);
            String name = ctx.variableName(rawName);
            if (name.endsWith("::*")) {
                String prefix = name.substring(0, name.length() - 3);
                ctx.deleteVariableChildren(prefix);
                if (v instanceof Expression.VarListValue vlv) {
                    int idx = 1;
                    for (java.util.Map.Entry<String, Object> e : vlv.entries()) {
                        ctx.setVariable(prefix + "::" + (idx++), e.getValue());
                    }
                } else if (v != null) {
                    ctx.setVariable(prefix + "::1", v);
                }
                return;
            }
            if (v == null) {
                ctx.deleteVariable(name); // set {a} to {не_заданная} == delete {a}
            } else {
                ctx.setVariable(name, v);
            }
        }
    }

    /** set {list::*} to val1, val2, ... / set {list::*} to val1 and val2 */
    public record SetListVariable(String rawName, List<Expression> values) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawName);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            ctx.deleteVariableChildren(prefix);
            int idx = 1;
            for (Expression expr : values) {
                Object v = expr.evaluate(ctx);
                if (v == null) {
                    continue;
                }
                if (v instanceof Expression.VarListValue vlv) {
                    for (java.util.Map.Entry<String, Object> e : vlv.entries()) {
                        ctx.setVariable(prefix + "::" + (idx++), e.getValue());
                    }
                } else {
                    ctx.setVariable(prefix + "::" + (idx++), v);
                }
            }
        }
    }

    /** set {a} and {b} to <значение> */
    public record SetMultiVariables(List<String> rawNames, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Object v = value.evaluate(ctx);
            for (String rawName : rawNames) {
                String name = ctx.variableName(rawName);
                if (name.endsWith("::*")) {
                    String prefix = name.substring(0, name.length() - 3);
                    ctx.deleteVariableChildren(prefix);
                    if (v instanceof Expression.VarListValue vlv) {
                        int idx = 1;
                        for (java.util.Map.Entry<String, Object> e : vlv.entries()) {
                            ctx.setVariable(prefix + "::" + (idx++), e.getValue());
                        }
                    } else if (v != null) {
                        ctx.setVariable(prefix + "::1", v);
                    }
                } else if (v == null) {
                    ctx.deleteVariable(name);
                } else {
                    ctx.setVariable(name, v);
                }
            }
        }
    }

    /** delete/clear {a} and {b} */
    public record DeleteMultiVariables(List<String> rawNames) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (String rawName : rawNames) {
                String name = ctx.variableName(rawName);
                if (name.endsWith("::*")) {
                    ctx.deleteVariableChildren(name.substring(0, name.length() - 3));
                } else {
                    ctx.deleteVariable(name);
                }
            }
        }
    }

    /**
     * add &lt;значение&gt; to {имя} / remove &lt;значение&gt; from {имя}.
     * Число к числу — арифметика. Текст дописывается или вырезается.
     * {список::*} — добавить элемент следующим номером или убрать одно равное значение.
     */
    public record AddToVariable(String rawName, Expression amount, boolean subtract) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawName);
            Object value = amount.evaluate(ctx);
            if (value == null) {
                throw new ScriptRuntimeException(Messages.get("var.need_value"));
            }
            if (name.endsWith("::*")) {
                String prefix = name.substring(0, name.length() - 3);
                if (subtract) {
                    removeOne(ctx, prefix, value);
                } else {
                    append(ctx, prefix, value);
                }
                return;
            }
            Object current = ctx.getVariable(name);
            Long curTs = ScriptTimespan.decodeMillis(current);
            Long valTs = ScriptTimespan.decodeMillis(value);
            if (curTs != null || (valTs != null && current == null)) {
                Double deltaSec = Expression.toNumber(value);
                if (deltaSec != null) {
                    long baseMs = curTs != null ? curTs : 0L;
                    long deltaMs = valTs != null ? valTs : Math.round(deltaSec * 1000.0);
                    ctx.setVariable(name, ScriptTimespan.encode(subtract ? baseMs - deltaMs : baseMs + deltaMs));
                    return;
                }
            }
            Double delta = Expression.toNumber(value);
            boolean currentIsNumber = current == null || current instanceof Number
                    || (current instanceof String text && Expression.toNumber(text) != null);
            if (delta != null && currentIsNumber) {
                double base = current == null ? 0d : Expression.toNumber(current);
                ctx.setVariable(name, subtract ? Expression.cleanSub(base, delta) : Expression.cleanAdd(base, delta));
                return;
            }
            if (current == null) {
                if (!subtract) {
                    ctx.setVariable(name, value);
                }
                return;
            }
            if (current instanceof Number) {
                throw new ScriptRuntimeException(Messages.get("var.text_to_number", name));
            }
            String text = current == null ? "" : Expression.toText(current);
            String piece = Expression.toText(value);
            if (subtract) {
                int at = text.indexOf(piece);
                if (at >= 0) {
                    text = text.substring(0, at) + text.substring(at + piece.length());
                }
            } else {
                text = text + piece;
            }
            ctx.setVariable(name, text);
        }

        private static void append(ExecutionContext ctx, String prefix, Object value) {
            int next = 1;
            for (java.util.Map.Entry<String, Object> entry : ctx.variableChildren(prefix)) {
                try {
                    next = Math.max(next, Integer.parseInt(entry.getKey()) + 1);
                } catch (NumberFormatException ignored) {
                    // Ключ вроде minecraft:diamond — это не номер элемента.
                }
            }
            ctx.setVariable(prefix + "::" + next, value);
        }

        private static void removeOne(ExecutionContext ctx, String prefix, Object value) {
            Double wantNum = Expression.toNumber(value);
            String want = Expression.toText(value);
            for (java.util.Map.Entry<String, Object> entry : ctx.variableChildren(prefix)) {
                Object v = entry.getValue();
                Double vNum = Expression.toNumber(v);
                boolean match = (wantNum != null && vNum != null)
                        ? Double.compare(wantNum, vNum) == 0
                        : want.equalsIgnoreCase(Expression.toText(v));
                if (match) {
                    ctx.deleteVariable(prefix + "::" + entry.getKey());
                    return;
                }
            }
        }
    }

    /** Управление кастомными скинами игроков (set, reset, model, translucent, glow, cape, add_layer, remove_layer, clear_layers, fps). */
    public record PlayerSkinAction(
            String op,
            Target target,
            @org.jetbrains.annotations.Nullable Expression value,
            @org.jetbrains.annotations.Nullable String model,
            @org.jetbrains.annotations.Nullable Boolean translucent,
            @org.jetbrains.annotations.Nullable Expression glow,
            @org.jetbrains.annotations.Nullable Expression cape,
            @org.jetbrains.annotations.Nullable Expression layers,
            @org.jetbrains.annotations.Nullable Expression fps
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            java.util.List<java.util.UUID> uuids = new java.util.ArrayList<>();
            for (ServerPlayer sp : target.resolve(ctx)) {
                if (!uuids.contains(sp.getUUID())) {
                    uuids.add(sp.getUUID());
                }
            }
            if (uuids.isEmpty() && target instanceof Target.Named named) {
                Object raw = named.name().evaluate(ctx);
                if (raw != null) {
                    OfflinePlayers.Ref ref = OfflinePlayers.parseOfflinePlayer(ctx.server(), Expression.toText(raw));
                    if (ref != null) {
                        uuids.add(ref.uuid());
                    }
                }
            }
            if (uuids.isEmpty()) return;

            String valStr = value == null ? "" : Expression.toText(value.evaluate(ctx)).strip();
            String glowStr = glow == null ? null : Expression.toText(glow.evaluate(ctx)).strip();
            String capeStr = cape == null ? null : Expression.toText(cape.evaluate(ctx)).strip();
            String layerStr = layers == null ? null : Expression.toText(layers.evaluate(ctx)).strip();
            Integer fpsInt = null;
            if (fps != null) {
                Double d = Expression.toNumber(fps.evaluate(ctx));
                if (d != null) fpsInt = Math.max(0, Math.min(60, (int) Math.round(d)));
            }

            final String fVal = valStr;
            final String fGlow = glowStr;
            final String fCape = capeStr;
            final String fLayer = layerStr;
            final Integer fFps = fpsInt;

            for (java.util.UUID uid : uuids) {
                switch (op) {
                    case "reset" -> com.scriptcraft.skin.SkinManager.reset(ctx.server(), uid);
                    case "set" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> {
                        var preset = com.scriptcraft.script.ScriptLoader.getProgram().skin(fVal);
                        com.scriptcraft.skin.PlayerSkinData next;
                        if (preset != null) {
                            next = new com.scriptcraft.skin.PlayerSkinData(
                                    preset.id(),
                                    model != null ? model : "auto",
                                    translucent != null ? translucent : true,
                                    fGlow != null ? fGlow : "",
                                    fCape != null ? fCape : "",
                                    fLayer != null ? com.scriptcraft.skin.PlayerSkinData.parseLayersSpec(fLayer) : cur.layers(),
                                    fFps != null ? fFps : 0
                            );
                        } else {
                            next = new com.scriptcraft.skin.PlayerSkinData(
                                    fVal,
                                    model != null ? model : cur.model(),
                                    translucent != null ? translucent : true,
                                    fGlow != null ? fGlow : cur.glow(),
                                    fCape != null ? fCape : cur.cape(),
                                    fLayer != null ? com.scriptcraft.skin.PlayerSkinData.parseLayersSpec(fLayer) : cur.layers(),
                                    fFps != null ? fFps : cur.fps()
                            );
                        }
                        return next;
                    });
                    case "model" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid,
                            cur -> cur.withModel(model != null ? model : fVal));
                    case "translucent" -> {
                        boolean tr = translucent != null ? translucent
                                : ("true".equalsIgnoreCase(fVal) || "on".equalsIgnoreCase(fVal) || "1".equals(fVal));
                        com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> cur.withTranslucent(tr));
                    }
                    case "glow" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> cur.withGlow(fVal));
                    case "reset_glow" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> cur.withGlow(""));
                    case "cape" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> cur.withCape(fVal));
                    case "reset_cape" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> cur.withCape(""));
                    case "add_layer" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> {
                        com.scriptcraft.skin.PlayerSkinData next = cur;
                        for (String part : com.scriptcraft.skin.PlayerSkinData.parseLayersSpec(fVal)) {
                            next = next.withAddedLayer(part);
                        }
                        return next;
                    });
                    case "remove_layer" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> {
                        com.scriptcraft.skin.PlayerSkinData next = cur;
                        for (String part : com.scriptcraft.skin.PlayerSkinData.parseLayersSpec(fVal)) {
                            next = next.withRemovedLayer(part);
                        }
                        return next;
                    });
                    case "clear_layers" -> com.scriptcraft.skin.SkinManager.update(ctx.server(), uid,
                            com.scriptcraft.skin.PlayerSkinData::withClearedLayers);
                    case "fps" -> {
                        int v = fFps != null ? fFps : 0;
                        com.scriptcraft.skin.SkinManager.update(ctx.server(), uid, cur -> cur.withFps(v));
                    }
                    default -> {
                    }
                }
            }
        }
    }

    /** set nbt "путь" of <сущность|игрок|targeted block|loop-block|event-block|block at ...> to <значение> */
    public record SetNbt(String path, String kind, Expression value,
                         @org.jetbrains.annotations.Nullable EntityTarget entityTarget,
                         @org.jetbrains.annotations.Nullable Target blockViewer,
                         @org.jetbrains.annotations.Nullable Expression blockLoc) implements Action {
        public SetNbt(String path, String kind, Expression value) {
            this(path, kind, value, null, null, null);
        }

        public SetNbt(String path, String kind, Expression value,
                      @org.jetbrains.annotations.Nullable EntityTarget entityTarget,
                      @org.jetbrains.annotations.Nullable Target blockViewer) {
            this(path, kind, value, entityTarget, blockViewer, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String p = ctx.format(path);
            Object v = value.evaluate(ctx);
            if (blockLoc != null) {
                BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(blockLoc, ctx);
                if (lp != null) {
                    NbtAccess.writeBlock(lp.level(), lp.pos(), p, v);
                }
                return;
            }
            if (entityTarget != null) {
                for (net.minecraft.world.entity.Entity e : entityTarget.resolve(ctx)) {
                    NbtAccess.writeEntity(e, p, v);
                }
                return;
            }
            ServerPlayer viewer = blockViewer != null ? blockViewer.first(ctx) : ctx.requirePlayer();
            if (viewer != null) {
                NbtAccess.write(viewer, kind, p, v);
            }
        }
    }

    /** remove nbt "путь" of <сущность|игрок|targeted block|loop-block|event-block|block at ...> */
    public record RemoveNbt(String path, String kind,
                            @org.jetbrains.annotations.Nullable EntityTarget entityTarget,
                            @org.jetbrains.annotations.Nullable Target blockViewer,
                            @org.jetbrains.annotations.Nullable Expression blockLoc) implements Action {
        public RemoveNbt(String path, String kind) {
            this(path, kind, null, null, null);
        }

        public RemoveNbt(String path, String kind,
                         @org.jetbrains.annotations.Nullable EntityTarget entityTarget,
                         @org.jetbrains.annotations.Nullable Target blockViewer) {
            this(path, kind, entityTarget, blockViewer, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String p = ctx.format(path);
            if (blockLoc != null) {
                BlockStateHelper.LevelPos lp = BlockStateHelper.resolveBlockLocation(blockLoc, ctx);
                if (lp != null) {
                    NbtAccess.removeBlock(lp.level(), lp.pos(), p);
                }
                return;
            }
            if (entityTarget != null) {
                for (net.minecraft.world.entity.Entity e : entityTarget.resolve(ctx)) {
                    NbtAccess.removeEntity(e, p);
                }
                return;
            }
            ServerPlayer viewer = blockViewer != null ? blockViewer.first(ctx) : ctx.requirePlayer();
            if (viewer != null) {
                NbtAccess.remove(viewer, kind, p);
            }
        }
    }

    /** delete {name} */
    public record DeleteVariable(String rawName) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawName);
            if (name.endsWith("::*")) {
                ctx.deleteVariableChildren(name.substring(0, name.length() - 3));
                return;
            }
            ctx.deleteVariable(name);
        }
    }

    /** if <условие>: ... [else if <условие>: ...] [else: ...] */
    public record If(Condition condition, List<Action> then, List<Action> otherwise) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            runAll(condition.test(ctx) ? then : otherwise, ctx);
        }
    }

    /**
     * wait &lt;n&gt; seconds|ticks|minutes — приостанавливает выполнение текущего запуска (включая if, loop, while, function)
     * и продолжает его через N тиков на главном потоке сервера. Пауза не длиннее 5 минут.
     */
    public record Wait(Expression amount, int ticksPerUnit) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Object raw = amount.evaluate(ctx);
            int ticks;
            if (ticksPerUnit == 0) {
                Long ms = ScriptTimespan.decodeMillis(raw);
                if (ms != null) {
                    ticks = (int) Math.round(ms / 50.0);
                } else {
                    Double sec = Expression.toNumber(raw);
                    ticks = sec == null ? 1 : (int) Math.round(sec * 20.0);
                }
            } else {
                ticks = (int) Math.round(Effects.number(amount, ctx) * ticksPerUnit);
            }
            ctx.requestWait(ticks);
        }
    }

    /** Внутреннее действие продолжения: снимает кадр функции после завершения её тела с wait. */
    public record ExitFunctionFrame(@Nullable String previousScript) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.popFrame();
            ctx.setScript(previousScript);
            ctx.exitFunction();
        }
    }

    /** chance of 50%: — вложенные действия с указанным шансом (0–100). */
    public record Chance(Expression percent, List<Action> body) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            double p = Effects.number(percent, ctx);
            if (p > 0 && ctx.server().overworld().getRandom().nextDouble() * 100 < p) {
                runAll(body, ctx);
            }
        }
    }

    /** Name(arg, ...) — вызов function. Тело берётся из текущей программы, чтобы reload подхватил новое. */
    public record CallFunction(String name, List<Expression> args) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<Object> values = new ArrayList<>(args.size());
            for (Expression arg : args) {
                values.add(arg.evaluate(ctx));
            }
            com.scriptcraft.script.ScriptLoader.callFunction(name, values, ctx);
        }
    }

    /** stop — не выполнять оставшиеся действия этого запуска. */
    public record Stop() implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.stop();
        }
    }

    /** cancel event — отменить чат, ломание, установку, клик, выбрасывание, урон, смерть, смену режима. */
    public record UncancelEvent() implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.uncancelEvent();
        }
    }

    public record CancelEvent() implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.cancelEvent();
        }
    }

    // ------------------------------------------------------------------ игрок и чат

    /** loop <N> times: — повторяет блок N раз, задавая %loop-number% / %loop-value% от 1 до N. Поддерживает wait внутри цикла. */
    public record LoopTimes(Expression count, List<Action> body) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int n = (int) Math.max(0, Math.min(10000, Math.round(Effects.number(count, ctx))));
            int depth = ctx.enterLoop();
            String prevNum = ctx.placeholderOrNull("loop-number");
            String prevVal = ctx.placeholderOrNull("loop-value");
            String prevNumD = ctx.placeholderOrNull("loop-number-" + depth);
            String prevValD = ctx.placeholderOrNull("loop-value-" + depth);
            runLoopTimes(1, n, depth, body, prevNum, prevVal, prevNumD, prevValD, ctx);
        }

        static void runLoopTimes(int start, int n, int depth, List<Action> body,
                                 @Nullable String prevNum, @Nullable String prevVal,
                                 @Nullable String prevNumD, @Nullable String prevValD,
                                 ExecutionContext ctx) {
            boolean suspended = false;
            try {
                for (int i = start; i <= n; i++) {
                    if (ctx.isStopped()) {
                        return;
                    }
                    ctx.step();
                    String s = Integer.toString(i);
                    ctx.setPlaceholder("loop-number", s);
                    ctx.setPlaceholder("loop-value", s);
                    ctx.setPlaceholder("loop-number-" + depth, s);
                    ctx.setPlaceholder("loop-value-" + depth, s);
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        ctx.appendContinuation(new ResumeLoopTimes(i + 1, n, depth, body, prevNum, prevVal, prevNumD, prevValD));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    restoreLoopKey(ctx, "loop-number", prevNum);
                    restoreLoopKey(ctx, "loop-value", prevVal);
                    restoreLoopKey(ctx, "loop-number-" + depth, prevNumD);
                    restoreLoopKey(ctx, "loop-value-" + depth, prevValD);
                    ctx.exitLoop();
                }
            }
        }
    }

    private static void restoreLoopKey(ExecutionContext ctx, String key, @Nullable String previous) {
        if (previous == null) {
            ctx.clearPlaceholder(key);
        } else {
            ctx.setPlaceholder(key, previous);
        }
    }

    private record ResumeLoopTimes(int nextIndex, int total, int depth, List<Action> body,
                                   @Nullable String prevNum, @Nullable String prevVal,
                                   @Nullable String prevNumD, @Nullable String prevValD) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            LoopTimes.runLoopTimes(nextIndex, total, depth, body, prevNum, prevVal, prevNumD, prevValD, ctx);
        }
    }

    /** while <условие>: — повторяет блок, пока условие истинно (поддерживает wait внутри цикла). */
    public record While(Condition condition, List<Action> body) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            while (!ctx.isStopped() && condition.test(ctx)) {
                ctx.step();
                runAll(body, ctx);
                if (ctx.isWaiting()) {
                    ctx.appendContinuation(this);
                    return;
                }
            }
        }
    }

    /** broadcast "текст"/<выражение> — сообщение всем игрокам. */
    public record Broadcast(Expression textExpr) implements Action {
        public Broadcast(String text) {
            this(new Expression.Text(text));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.server().getPlayerList().broadcastSystemMessage(
                    com.scriptcraft.util.TextFormat.format(Expression.toText(textExpr.evaluate(ctx))), false);
        }
    }

    /** reply "текст"/<выражение> — ответ тому, кто вызвал (работает и из консоли). */
    public record Reply(Expression textExpr) implements Action {
        public Reply(String text) {
            this(new Expression.Text(text));
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.reply(Expression.toText(textExpr.evaluate(ctx)));
        }
    }

    /**
     * open screen "Заголовок" [to <цель>]: + вложенные элементы.
     * Сервер подставляет плейсхолдеры и отправляет описание экрана каждому игроку цели пакетом.
     * Плейсхолдеры считаются один раз (от игрока из контекста), а не для каждого получателя.
     */
    public record OpenScreen(Target target, String title, List<ScreenElement> elements, boolean dimBackground, com.scriptcraft.screen.ScreenAnim anim) implements Action {
        public OpenScreen(Target target, String title, List<ScreenElement> elements) {
            this(target, title, elements, true, com.scriptcraft.screen.ScreenAnim.NONE);
        }

        public OpenScreen(Target target, String title, List<ScreenElement> elements, boolean dimBackground) {
            this(target, title, elements, dimBackground, com.scriptcraft.screen.ScreenAnim.NONE);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = target.resolve(ctx);
            if (players.isEmpty()) {
                return;
            }
            for (ServerPlayer player : players) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(player.getUUID()))
                        ? ctx : ctx.forTargetPlayer(player);
                List<ScreenElement> formatted = new ArrayList<>(elements.size());
                List<com.scriptcraft.hud.HudBinding> bindings = new ArrayList<>(elements.size());
                String formattedTitle;
                boolean prevUi = pCtx.enterUiFormat();
                try {
                    var uiFmt = pCtx.uiFormatter(false);
                    for (int i = 0; i < elements.size(); i++) {
                        ScreenElement element = elements.get(i);
                        ScreenElement out = VariableLists.expand(element, pCtx).format(uiFmt);
                        formatted.add(out);
                        String eid = com.scriptcraft.screen.ScreenMeta.elementId(out);
                        String slotKey = eid.isEmpty() ? ("idx:" + i) : ("id:" + eid.toLowerCase(java.util.Locale.ROOT));
                        com.scriptcraft.hud.HudBinding b = com.scriptcraft.hud.HudBinding.captureScreenElement(slotKey, element, pCtx);
                        if (!b.isEmpty()) {
                            bindings.add(b);
                        }
                    }
                    formattedTitle = pCtx.format(title);
                } finally {
                    pCtx.exitUiFormat(prevUi);
                }
                com.scriptcraft.screen.ScreenManager.open(player, formattedTitle, formatted, dimBackground, anim, bindings);
            }
        }
    }

    public record ScreenSetDim(Target target, Expression boolExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Object raw = boolExpr.evaluate(ctx);
            String s = String.valueOf(raw).strip();
            boolean flag = raw instanceof Boolean b ? b
                    : ("true".equalsIgnoreCase(s) || "1".equals(s) || "on".equalsIgnoreCase(s) || "yes".equalsIgnoreCase(s));
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.screen.ScreenManager.setDimBackground(p, flag);
            }
        }
    }

    /** update screen ["Заголовок"] [for|to <цель>]: + элементы (добавляет или заменяет по id без пересоздания экрана). */
    public record UpdateScreen(Target target, @org.jetbrains.annotations.Nullable String title, List<ScreenElement> elements) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = target.resolve(ctx);
            if (players.isEmpty()) {
                return;
            }
            for (ServerPlayer player : players) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(player.getUUID()))
                        ? ctx : ctx.forTargetPlayer(player);
                List<ScreenElement> formatted = new ArrayList<>(elements.size());
                List<com.scriptcraft.hud.HudBinding> bindings = new ArrayList<>(elements.size());
                String formattedTitle;
                boolean prevUi = pCtx.enterUiFormat();
                try {
                    var uiFmt = pCtx.uiFormatter(false);
                    for (int i = 0; i < elements.size(); i++) {
                        ScreenElement element = elements.get(i);
                        ScreenElement out = VariableLists.expand(element, pCtx).format(uiFmt);
                        formatted.add(out);
                        String eid = com.scriptcraft.screen.ScreenMeta.elementId(out);
                        String slotKey = eid.isEmpty() ? ("idx:" + i) : ("id:" + eid.toLowerCase(java.util.Locale.ROOT));
                        bindings.add(com.scriptcraft.hud.HudBinding.captureScreenElement(slotKey, element, pCtx));
                    }
                    formattedTitle = title == null || title.isEmpty() ? null : pCtx.format(title);
                } finally {
                    pCtx.exitUiFormat(prevUi);
                }
                com.scriptcraft.screen.ScreenManager.updateElements(player, formattedTitle, formatted, bindings);
            }
        }
    }

    private static String resolveUiId(ExecutionContext ctx, ServerPlayer p, String rawId) {
        ExecutionContext c = (ctx.player() != null && ctx.player().getUUID().equals(p.getUUID()))
                ? ctx : ctx.forTargetPlayer(p);
        return c.format(rawId).strip();
    }

    public record ScreenSetText(Target target, String id, Expression text) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(p.getUUID()))
                        ? ctx : ctx.forTargetPlayer(p);
                String resolvedId = pCtx.format(id).strip();
                boolean prevUi = pCtx.enterUiFormat();
                String val;
                try {
                    val = Expression.toText(text.evaluate(pCtx));
                } finally {
                    pCtx.exitUiFormat(prevUi);
                }
                com.scriptcraft.screen.ScreenManager.mutateElement(p, resolvedId, e -> com.scriptcraft.screen.ScreenMeta.withText(e, val));
            }
        }
    }

    private static void mutateSurface(ServerPlayer player, String id, boolean hud,
                                      java.util.function.UnaryOperator<com.scriptcraft.screen.ScreenElement> change) {
        if (hud) com.scriptcraft.hud.HudManager.mutateElement(player, id, change);
        else com.scriptcraft.screen.ScreenManager.mutateElement(player, id, change);
    }

    public record ScreenSetTexture(Target target, String id, Expression texture, boolean hud) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String val = Expression.toText(texture.evaluate(ctx)).strip();
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateSurface(p, resolveUiId(ctx, p, id), hud, e -> com.scriptcraft.screen.ScreenMeta.withTexture(e, val));
            }
        }
    }

    public record ScreenSetPosition(Target target, String id, Expression x, Expression y, boolean hud) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int px = (int) Math.round(Effects.number(x, ctx));
            int py = (int) Math.round(Effects.number(y, ctx));
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateSurface(p, resolveUiId(ctx, p, id), hud, e -> com.scriptcraft.screen.ScreenMeta.withPosition(e, px, py));
            }
        }
    }

    /** Смещает группу элементов экрана или HUD (абсолютный offset от базовых координат или относительный сдвиг by dx dy). */
    public record GroupOffset(Target target, String group, Expression dx, Expression dy, boolean hud, boolean relative) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int ox = (int) Math.round(Effects.number(dx, ctx));
            int oy = (int) Math.round(Effects.number(dy, ctx));
            for (ServerPlayer p : target.resolve(ctx)) {
                String resolvedGroup = resolveUiId(ctx, p, group);
                if (hud) {
                    com.scriptcraft.hud.HudManager.setGroupOffset(p, resolvedGroup, ox, oy, relative);
                } else {
                    com.scriptcraft.screen.ScreenManager.setGroupOffset(p, resolvedGroup, ox, oy, relative);
                }
            }
        }
    }

    public record ScreenSetScale(Target target, String id, Expression scale, boolean hud) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float sc = (float) Effects.number(scale, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateSurface(p, resolveUiId(ctx, p, id), hud, e -> com.scriptcraft.screen.ScreenMeta.withScale(e, sc));
            }
        }
    }

    public record ScreenSetRotation(Target target, String id, Expression degrees, boolean hud) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            float deg = (float) Effects.number(degrees, ctx);
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateSurface(p, resolveUiId(ctx, p, id), hud, e -> com.scriptcraft.screen.ScreenMeta.withRotation(e, deg));
            }
        }
    }

    public record ScreenSetHoverCircle(Target target, String id, Expression radius,
                                       @org.jetbrains.annotations.Nullable String colorHex) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int rad = Math.max(0, Math.min(500, (int) Math.round(Effects.number(radius, ctx))));
            int rgb = parseColorRgb(colorHex, 0x38BDF8);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.screen.ScreenManager.mutateElement(p, resolveUiId(ctx, p, id), e -> com.scriptcraft.screen.ScreenMeta.withHoverCircle(e, rad, rgb));
            }
        }
    }

    public record GuiFloatText(Target target, Expression text, Expression x, Expression y,
                               @org.jetbrains.annotations.Nullable String colorHex,
                               @org.jetbrains.annotations.Nullable Expression durationTicks) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String txt = ctx.format(Expression.toText(text.evaluate(ctx)));
            int px = (int) Math.round(Effects.number(x, ctx));
            int py = (int) Math.round(Effects.number(y, ctx));
            int col = parseColorRgb(colorHex, 0xFFFFFF);
            int durMs = durationTicks == null ? 750 : Math.max(200, Math.min(5000, (int) Math.round(Effects.number(durationTicks, ctx) * 50.0)));
            var pkt = new com.scriptcraft.network.GuiFxPacket(
                    com.scriptcraft.network.GuiFxPacket.FLOAT_TEXT, px, py, "center", txt, col, 1, durMs, 0f);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    public record GuiParticles(Target target, String preset, @org.jetbrains.annotations.Nullable Expression count,
                               Expression x, Expression y, @org.jetbrains.annotations.Nullable String colorHex,
                               @org.jetbrains.annotations.Nullable Expression spread) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String pr = ctx.format(preset);
            int cnt = count == null ? 10 : Math.max(1, Math.min(48, (int) Math.round(Effects.number(count, ctx))));
            int px = (int) Math.round(Effects.number(x, ctx));
            int py = (int) Math.round(Effects.number(y, ctx));
            int col = parseColorRgb(colorHex, 0);
            float sp = spread == null ? 28f : (float) Math.max(4.0, Math.min(160.0, Effects.number(spread, ctx)));
            var pkt = new com.scriptcraft.network.GuiFxPacket(
                    com.scriptcraft.network.GuiFxPacket.PARTICLES, px, py, "center", pr, col, cnt, 650, sp);
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.network.ModNetwork.sendTo(p, pkt);
            }
        }
    }

    private static int parseColorRgb(@org.jetbrains.annotations.Nullable String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String s = raw.strip();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            int parsed = (int) Long.parseLong(s, 16);
            return parsed & 0x00FFFFFF;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public record ScreenSetVisible(Target target, String id, boolean visible) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.screen.ScreenManager.mutateElement(p, resolveUiId(ctx, p, id), e -> com.scriptcraft.screen.ScreenMeta.withHidden(e, !visible));
            }
        }
    }

    public record ScreenSetDisabled(Target target, String id, boolean disabled) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.screen.ScreenManager.mutateElement(p, resolveUiId(ctx, p, id), e -> com.scriptcraft.screen.ScreenMeta.withDisabled(e, disabled));
            }
        }
    }

    public record ScreenSetSize(Target target, String id, Expression w, Expression h, boolean hud) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int pw = Math.max(1, (int) Math.round(Effects.number(w, ctx)));
            int ph = Math.max(1, (int) Math.round(Effects.number(h, ctx)));
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateSurface(p, resolveUiId(ctx, p, id), hud, e -> com.scriptcraft.screen.ScreenMeta.withSize(e, pw, ph));
            }
        }
    }

    public record ScreenSetSkin(Target target, String id, Expression skin, boolean hud) implements Action {
        public ScreenSetSkin(Target target, String id, Expression skin) {
            this(target, id, skin, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            String val = ctx.format(Expression.toText(skin.evaluate(ctx))).strip();
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud,
                        e -> e instanceof com.scriptcraft.screen.EntityElement ent ? ent.withSkin(val) : com.scriptcraft.screen.ScreenMeta.withTexture(e, val));
            }
        }
    }

    public record ScreenSetEntity(Target target, String id, Expression entityId, boolean hud) implements Action {
        public ScreenSetEntity(Target target, String id, Expression entityId) {
            this(target, id, entityId, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            String val = ctx.format(Expression.toText(entityId.evaluate(ctx))).strip();
            boolean isPl = "player".equalsIgnoreCase(val) || "minecraft:player".equalsIgnoreCase(val) || "self".equalsIgnoreCase(val);
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud,
                        e -> e instanceof com.scriptcraft.screen.EntityElement ent ? ent.withTarget(val, isPl) : e);
            }
        }
    }

    public record ScreenSetSpin(Target target, String id, Expression speed, float sign, boolean hud) implements Action {
        public ScreenSetSpin(Target target, String id, Expression speed, float sign) {
            this(target, id, speed, sign, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            float sp = speed == null ? 0f : (float) Effects.number(speed, ctx) * sign;
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud,
                        e -> e instanceof com.scriptcraft.screen.EntityElement ent ? ent.withSpin(sp) : e);
            }
        }
    }

    public record ScreenSetLook(Target target, String id, com.scriptcraft.screen.EntityElement.LookMode mode,
                                @org.jetbrains.annotations.Nullable Expression lookX,
                                @org.jetbrains.annotations.Nullable Expression lookY,
                                boolean hud) implements Action {
        public ScreenSetLook(Target target, String id, com.scriptcraft.screen.EntityElement.LookMode mode,
                             @org.jetbrains.annotations.Nullable Expression lookX,
                             @org.jetbrains.annotations.Nullable Expression lookY) {
            this(target, id, mode, lookX, lookY, false);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            int lx = lookX == null ? 0 : (int) Math.round(Effects.number(lookX, ctx));
            int ly = lookY == null ? 0 : (int) Math.round(Effects.number(lookY, ctx));
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud,
                        e -> e instanceof com.scriptcraft.screen.EntityElement ent ? ent.withLook(mode, lx, ly) : e);
            }
        }
    }

    public record ScreenSetBar(Target target, String id, @org.jetbrains.annotations.Nullable Expression value,
                               @org.jetbrains.annotations.Nullable Expression max) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(p.getUUID()))
                        ? ctx : ctx.forTargetPlayer(p);
                String resolvedId = pCtx.format(id).strip();
                String v = value == null ? null : HudActions.barValue(value, pCtx);
                String m = max == null ? null : HudActions.barValue(max, pCtx);
                com.scriptcraft.screen.ScreenManager.setBar(p, resolvedId, v, m);
            }
        }
    }

    public record ScreenSetSlot(Target target, String id, String item, @org.jetbrains.annotations.Nullable Expression count, boolean hud) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            int c = count == null ? 1 : Math.max(1, (int) Math.round(Effects.number(count, ctx)));
            String resolvedItem;
            if (item.length() > 2 && item.startsWith("{") && item.endsWith("}") && !item.contains(":\"")) {
                Object val = ctx.getVariable(ctx.variableName(item.substring(1, item.length() - 1)));
                resolvedItem = val == null ? "" : ctx.format(Expression.toText(val));
            } else {
                resolvedItem = ctx.format(item);
            }
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateSurface(p, resolvedId, hud, e -> com.scriptcraft.screen.ScreenMeta.withSlotItem(e, resolvedItem, c));
            }
        }
    }

    private static void mutateUiElement(ServerPlayer p, String id, boolean hudOnly,
                                        java.util.function.UnaryOperator<com.scriptcraft.screen.ScreenElement> op) {
        if (hudOnly) {
            com.scriptcraft.hud.HudManager.mutateElement(p, id, op);
        } else {
            com.scriptcraft.screen.ScreenManager.mutateElement(p, id, op);
            if (!com.scriptcraft.screen.ScreenManager.hasScreenOpen(p, null)) {
                com.scriptcraft.hud.HudManager.mutateElement(p, id, op);
            }
        }
    }

    private static int parseFullArgb(@org.jetbrains.annotations.Nullable String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String s = raw.strip();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            long v = Long.parseLong(s, 16);
            return s.length() <= 6 ? (0xFF000000 | (int) v) : (int) v;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public record ScreenSetEquipment(Target target, String id, boolean hud, String slot, Expression itemExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            Object rawVal = itemExpr == null ? "" : itemExpr.evaluate(ctx);
            String val = rawVal == null ? "" : ctx.format(Expression.toText(rawVal)).strip();
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud, e -> {
                    if (e instanceof com.scriptcraft.screen.EntityElement ent) {
                        return ent.withEquipmentSlot(slot, val);
                    }
                    if ("mainhand".equals(com.scriptcraft.screen.EntityElement.normalizeSlotKey(slot))) {
                        return com.scriptcraft.screen.ScreenMeta.withSlotItem(e, val, 1);
                    }
                    return e;
                });
            }
        }
    }

    public record ScreenSetAnim(Target target, String id, boolean hud, @org.jetbrains.annotations.Nullable Expression animExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            String val = "";
            if (animExpr != null) {
                Object raw = animExpr.evaluate(ctx);
                val = raw == null ? "" : ctx.format(Expression.toText(raw)).strip();
            }
            final String finalAnim = val;
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud, e -> com.scriptcraft.screen.ScreenMeta.withEntityAnim(e, finalAnim));
            }
        }
    }

    public record ScreenSetPose(Target target, String id, boolean hud, String poseKind, Expression boolExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            Object raw = boolExpr.evaluate(ctx);
            boolean flag = raw instanceof Boolean b ? b
                    : ("true".equalsIgnoreCase(String.valueOf(raw).strip()) || "1".equals(String.valueOf(raw).strip()) || "on".equalsIgnoreCase(String.valueOf(raw).strip()));
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud, e -> {
                    if (e instanceof com.scriptcraft.screen.EntityElement ent) {
                        return "walk".equals(poseKind) ? ent.withWalk(flag) : ent.withSneaking(flag);
                    }
                    return e;
                });
            }
        }
    }

    public record ScreenSetColor(Target target, String id, boolean hud, boolean borderOnly, Expression colorExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String resolvedId = ctx.format(id);
            Object raw = colorExpr.evaluate(ctx);
            int argb = parseFullArgb(raw == null ? "" : ctx.format(Expression.toText(raw)), 0xFFFFFFFF);
            for (ServerPlayer p : target.resolve(ctx)) {
                mutateUiElement(p, resolvedId, hud, e -> borderOnly
                        ? com.scriptcraft.screen.ScreenMeta.withBorderColor(e, argb)
                        : com.scriptcraft.screen.ScreenMeta.withColor(e, argb));
            }
        }
    }

    public record ScreenRemove(Target target, String id) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.screen.ScreenManager.removeElement(p, resolveUiId(ctx, p, id));
            }
        }
    }

    public record ScreenClear(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.screen.ScreenManager.clearElements(p);
            }
        }
    }

    public record ScreenClose(Target target) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                com.scriptcraft.screen.ScreenManager.close(p);
            }
        }
    }

    /** set value of screen element "<id>" [for <target>] to <expr> (input, slider, toggle, bar). */
    public record ScreenSetControlValue(Target target, String id, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            for (ServerPlayer p : target.resolve(ctx)) {
                ExecutionContext pCtx = (ctx.player() != null && ctx.player().getUUID().equals(p.getUUID()))
                        ? ctx : ctx.forTargetPlayer(p);
                Object val = value.evaluate(pCtx);
                com.scriptcraft.screen.ScreenManager.setControlValue(p, pCtx.format(id).strip(), val);
            }
        }
    }

    /** sort {list::*} [ascending|descending] — сортирует значения (числа численно, строки лексикографически) и переиндексирует 1..N. */
    public record SortList(String rawPattern, boolean descending) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            List<java.util.Map.Entry<String, Object>> entries = new ArrayList<>(ctx.variableChildren(prefix));
            if (entries.isEmpty()) {
                return;
            }
            entries.sort((a, b) -> {
                int cmp = compareValues(a.getValue(), b.getValue());
                return descending ? -cmp : cmp;
            });
            ctx.deleteVariableChildren(prefix);
            int idx = 1;
            for (java.util.Map.Entry<String, Object> e : entries) {
                ctx.setVariable(prefix + "::" + (idx++), e.getValue());
            }
        }

        static int compareValues(Object a, Object b) {
            Double na = Expression.toNumber(a);
            Double nb = Expression.toNumber(b);
            if (na != null && nb != null) {
                return Double.compare(na, nb);
            }
            return Expression.toText(a).compareToIgnoreCase(Expression.toText(b));
        }
    }

    /** reverse {list::*} — переворачивает порядок элементов и переиндексирует 1..N. */
    public record ReverseList(String rawPattern) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            List<java.util.Map.Entry<String, Object>> entries = new ArrayList<>(ctx.variableChildren(prefix));
            if (entries.size() <= 1) {
                return;
            }
            java.util.Collections.reverse(entries);
            ctx.deleteVariableChildren(prefix);
            int idx = 1;
            for (java.util.Map.Entry<String, Object> e : entries) {
                ctx.setVariable(prefix + "::" + (idx++), e.getValue());
            }
        }
    }

    /** remove all <val> from {list::*} — удаляет все вхождения значения из списка. */
    public record RemoveAllFromList(String rawPattern, Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            Object want = value.evaluate(ctx);
            if (want == null) return;
            Double wantNum = Expression.toNumber(want);
            String wantStr = Expression.toText(want);
            for (java.util.Map.Entry<String, Object> entry : new ArrayList<>(ctx.variableChildren(prefix))) {
                Object v = entry.getValue();
                Double vNum = Expression.toNumber(v);
                boolean match = (wantNum != null && vNum != null)
                        ? Double.compare(wantNum, vNum) == 0
                        : wantStr.equalsIgnoreCase(Expression.toText(v));
                if (match) {
                    ctx.deleteVariable(prefix + "::" + entry.getKey());
                }
            }
        }
    }

    /** shuffle {list::*} — перемешивает элементы списка и переиндексирует 1..N. */
    public record ShuffleList(String rawPattern) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            List<java.util.Map.Entry<String, Object>> entries = new ArrayList<>(ctx.variableChildren(prefix));
            if (entries.size() <= 1) {
                return;
            }
            java.util.Collections.shuffle(entries);
            ctx.deleteVariableChildren(prefix);
            int idx = 1;
            for (java.util.Map.Entry<String, Object> e : entries) {
                ctx.setVariable(prefix + "::" + (idx++), e.getValue());
            }
        }
    }

    /** remove index <key> from {list::*} */
    public record RemoveIndex(Expression key, String rawPattern) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
            String k = Expression.toText(key.evaluate(ctx));
            ctx.deleteVariable(prefix + "::" + k);
        }
    }

    /**
     * loop <цель>: + вложенные действия — выполнить блок для каждого игрока цели;
     * внутри блока цель {@code loop-player} и плейсхолдер %loop-player% — текущий игрок.
     * {@code player} внутри цикла по-прежнему игрок из контекста (как в Skript).
     * Каждое действие каждого прохода тратит шаг бюджета (maxScriptSteps).
     */
    /**
     * loop {имя::*} [sorted [ascending|descending]]: — по каждому прямому индексу.
     * %loop-index% — хвост ключа, %loop-value% — значение.
     * sortMode: 0 = по ключам, 1 = по возрастанию значений, -1 = по убыванию значений.
     */
    public record LoopIndices(String rawPattern, List<Action> body, int sortMode) implements Action {
        public LoopIndices(String rawPattern, List<Action> body) {
            this(rawPattern, body, 0);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            String name = ctx.variableName(rawPattern);
            if (!name.endsWith("::*")) {
                throw new ScriptRuntimeException("нужно loop {имя::*}");
            }
            int depth = ctx.enterLoop();
            String previousIndex = ctx.placeholderOrNull("loop-index");
            String previousValue = ctx.placeholderOrNull("loop-value");
            String prevIndexD = ctx.placeholderOrNull("loop-index-" + depth);
            String prevValueD = ctx.placeholderOrNull("loop-value-" + depth);
            List<java.util.Map.Entry<String, Object>> entries = new ArrayList<>(
                    ctx.variableChildren(name.substring(0, name.length() - 3)));
            if (sortMode != 0) {
                entries.sort((a, b) -> {
                    int cmp = SortList.compareValues(a.getValue(), b.getValue());
                    return sortMode < 0 ? -cmp : cmp;
                });
            }
            runLoopIndices(entries, 0, depth, body, previousIndex, previousValue, prevIndexD, prevValueD, ctx);
        }

        static void runLoopIndices(List<java.util.Map.Entry<String, Object>> entries, int start, int depth,
                                   List<Action> body, @Nullable String previousIndex, @Nullable String previousValue,
                                   @Nullable String prevIndexD, @Nullable String prevValueD,
                                   ExecutionContext ctx) {
            boolean suspended = false;
            try {
                for (int idx = start; idx < entries.size(); idx++) {
                    if (ctx.isStopped()) {
                        break;
                    }
                    java.util.Map.Entry<String, Object> entry = entries.get(idx);
                    String k = entry.getKey();
                    String v = Expression.toText(entry.getValue());
                    ctx.setPlaceholder("loop-index", k);
                    ctx.setPlaceholder("loop-value", v);
                    ctx.setPlaceholder("loop-index-" + depth, k);
                    ctx.setPlaceholder("loop-value-" + depth, v);
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        ctx.appendContinuation(new ResumeLoopIndices(entries, idx + 1, depth, body,
                                previousIndex, previousValue, prevIndexD, prevValueD));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    restoreLoopKey(ctx, "loop-index", previousIndex);
                    restoreLoopKey(ctx, "loop-value", previousValue);
                    restoreLoopKey(ctx, "loop-index-" + depth, prevIndexD);
                    restoreLoopKey(ctx, "loop-value-" + depth, prevValueD);
                    ctx.exitLoop();
                }
            }
        }
    }

    private record ResumeLoopIndices(List<java.util.Map.Entry<String, Object>> entries, int nextIdx, int depth,
                                     List<Action> body, @Nullable String prevIndex, @Nullable String prevValue,
                                     @Nullable String prevIndexD, @Nullable String prevValueD) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            LoopIndices.runLoopIndices(entries, nextIdx, depth, body, prevIndex, prevValue, prevIndexD, prevValueD, ctx);
        }
    }

    /**
     * Цикл по предметам или слотам инвентаря игрока:
     * {@code loop player's inventory:} / {@code loop all items in player's inventory:} / {@code loop all slots of player's inventory:}.
     * Задаёт {@code loop-item}, {@code loop-slot}, {@code loop-value}, {@code loop-index}, {@code loop-number} (и с суффиксом глубины).
     */
    public record LoopInventory(Target target, boolean includeEmpty, List<Action> body) implements Action {
        private record SlotEntry(int slot, net.minecraft.world.item.ItemStack stack) {
        }

        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = target.resolve(ctx);
            if (players.isEmpty()) {
                return;
            }
            List<SlotEntry> entries = new ArrayList<>();
            for (ServerPlayer p : players) {
                var inv = p.getInventory();
                int size = inv.getContainerSize();
                for (int slot = 0; slot < size; slot++) {
                    net.minecraft.world.item.ItemStack stack = inv.getItem(slot);
                    if (!includeEmpty && stack.isEmpty()) {
                        continue;
                    }
                    entries.add(new SlotEntry(slot, stack.copy()));
                }
            }
            if (entries.isEmpty()) {
                return;
            }
            int depth = ctx.enterLoop();
            net.minecraft.world.item.ItemStack prevItemObj = ctx.loopItem();
            int prevSlotInt = ctx.loopSlot();
            String prevItem = ctx.placeholderOrNull("loop-item");
            String prevSlot = ctx.placeholderOrNull("loop-slot");
            String prevVal = ctx.placeholderOrNull("loop-value");
            String prevIdx = ctx.placeholderOrNull("loop-index");
            String prevNum = ctx.placeholderOrNull("loop-number");
            String prevItemD = ctx.placeholderOrNull("loop-item-" + depth);
            String prevSlotD = ctx.placeholderOrNull("loop-slot-" + depth);
            String prevValD = ctx.placeholderOrNull("loop-value-" + depth);
            String prevIdxD = ctx.placeholderOrNull("loop-index-" + depth);
            String prevNumD = ctx.placeholderOrNull("loop-number-" + depth);
            runLoopInventory(entries, 0, depth, body, prevItemObj, prevSlotInt,
                    prevItem, prevSlot, prevVal, prevIdx, prevNum, prevItemD, prevSlotD, prevValD, prevIdxD, prevNumD, ctx);
        }

        static void runLoopInventory(List<SlotEntry> entries, int start, int depth, List<Action> body,
                                     @Nullable net.minecraft.world.item.ItemStack prevItemObj, int prevSlotInt,
                                     @Nullable String prevItem, @Nullable String prevSlot, @Nullable String prevVal,
                                     @Nullable String prevIdx, @Nullable String prevNum,
                                     @Nullable String prevItemD, @Nullable String prevSlotD,
                                     @Nullable String prevValD, @Nullable String prevIdxD, @Nullable String prevNumD,
                                     ExecutionContext ctx) {
            boolean suspended = false;
            try {
                for (int i = start; i < entries.size(); i++) {
                    if (ctx.isStopped()) {
                        break;
                    }
                    ctx.step();
                    SlotEntry se = entries.get(i);
                    String itemId = Expression.Property.itemId(se.stack());
                    String slotStr = Integer.toString(se.slot());
                    String numStr = Integer.toString(i + 1);
                    ctx.setLoopItem(se.stack());
                    ctx.setLoopSlot(se.slot());
                    ctx.setPlaceholder("loop-item", itemId);
                    ctx.setPlaceholder("loop-slot", slotStr);
                    ctx.setPlaceholder("loop-value", itemId);
                    ctx.setPlaceholder("loop-index", slotStr);
                    ctx.setPlaceholder("loop-number", numStr);
                    ctx.setPlaceholder("loop-item-" + depth, itemId);
                    ctx.setPlaceholder("loop-slot-" + depth, slotStr);
                    ctx.setPlaceholder("loop-value-" + depth, itemId);
                    ctx.setPlaceholder("loop-index-" + depth, slotStr);
                    ctx.setPlaceholder("loop-number-" + depth, numStr);
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        ctx.appendContinuation(new ResumeLoopInventory(entries, i + 1, depth, body,
                                prevItemObj, prevSlotInt, prevItem, prevSlot, prevVal, prevIdx, prevNum,
                                prevItemD, prevSlotD, prevValD, prevIdxD, prevNumD));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    ctx.setLoopItem(prevItemObj);
                    ctx.setLoopSlot(prevSlotInt);
                    restoreLoopKey(ctx, "loop-item", prevItem);
                    restoreLoopKey(ctx, "loop-slot", prevSlot);
                    restoreLoopKey(ctx, "loop-value", prevVal);
                    restoreLoopKey(ctx, "loop-index", prevIdx);
                    restoreLoopKey(ctx, "loop-number", prevNum);
                    restoreLoopKey(ctx, "loop-item-" + depth, prevItemD);
                    restoreLoopKey(ctx, "loop-slot-" + depth, prevSlotD);
                    restoreLoopKey(ctx, "loop-value-" + depth, prevValD);
                    restoreLoopKey(ctx, "loop-index-" + depth, prevIdxD);
                    restoreLoopKey(ctx, "loop-number-" + depth, prevNumD);
                    ctx.exitLoop();
                }
            }
        }

        private record ResumeLoopInventory(List<SlotEntry> entries, int nextIdx, int depth, List<Action> body,
                                           @Nullable net.minecraft.world.item.ItemStack prevItemObj, int prevSlotInt,
                                           @Nullable String prevItem, @Nullable String prevSlot, @Nullable String prevVal,
                                           @Nullable String prevIdx, @Nullable String prevNum,
                                           @Nullable String prevItemD, @Nullable String prevSlotD,
                                           @Nullable String prevValD, @Nullable String prevIdxD,
                                           @Nullable String prevNumD) implements Action {
            @Override
            public void execute(ExecutionContext ctx) {
                LoopInventory.runLoopInventory(entries, nextIdx, depth, body, prevItemObj, prevSlotInt,
                        prevItem, prevSlot, prevVal, prevIdx, prevNum, prevItemD, prevSlotD, prevValD, prevIdxD, prevNumD, ctx);
            }
        }
    }

    /** Цикл по всем загруженным мирам: loop [all] worlds: (с поддержкой вложенности и wait). */
    public record LoopWorlds(List<Action> body) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            if (ctx.server() == null) return;
            List<String> worldIds = new ArrayList<>();
            for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                worldIds.add(lvl.dimension().location().toString());
            }
            if (worldIds.isEmpty()) return;
            int depth = ctx.enterLoop();
            String prevW = ctx.placeholderOrNull("loop-world");
            String prevV = ctx.placeholderOrNull("loop-value");
            String prevN = ctx.placeholderOrNull("loop-number");
            String prevWD = ctx.placeholderOrNull("loop-world-" + depth);
            String prevVD = ctx.placeholderOrNull("loop-value-" + depth);
            String prevND = ctx.placeholderOrNull("loop-number-" + depth);
            runLoopWorlds(worldIds, 0, depth, body, prevW, prevV, prevN, prevWD, prevVD, prevND, ctx);
        }

        static void runLoopWorlds(List<String> worldIds, int start, int depth, List<Action> body,
                                  @Nullable String prevW, @Nullable String prevV, @Nullable String prevN,
                                  @Nullable String prevWD, @Nullable String prevVD, @Nullable String prevND,
                                  ExecutionContext ctx) {
            boolean suspended = false;
            try {
                for (int idx = start; idx < worldIds.size(); idx++) {
                    if (ctx.isStopped()) break;
                    ctx.step();
                    String id = worldIds.get(idx);
                    String num = Integer.toString(idx + 1);
                    ctx.setPlaceholder("loop-world", id);
                    ctx.setPlaceholder("loop-value", id);
                    ctx.setPlaceholder("loop-number", num);
                    ctx.setPlaceholder("loop-world-" + depth, id);
                    ctx.setPlaceholder("loop-value-" + depth, id);
                    ctx.setPlaceholder("loop-number-" + depth, num);
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        ctx.appendContinuation(new ResumeLoopWorlds(worldIds, idx + 1, depth, body,
                                prevW, prevV, prevN, prevWD, prevVD, prevND));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    restoreLoopKey(ctx, "loop-world", prevW);
                    restoreLoopKey(ctx, "loop-value", prevV);
                    restoreLoopKey(ctx, "loop-number", prevN);
                    restoreLoopKey(ctx, "loop-world-" + depth, prevWD);
                    restoreLoopKey(ctx, "loop-value-" + depth, prevVD);
                    restoreLoopKey(ctx, "loop-number-" + depth, prevND);
                    ctx.exitLoop();
                }
            }
        }

        private record ResumeLoopWorlds(List<String> worldIds, int nextIdx, int depth, List<Action> body,
                                        @Nullable String prevW, @Nullable String prevV, @Nullable String prevN,
                                        @Nullable String prevWD, @Nullable String prevVD, @Nullable String prevND) implements Action {
            @Override
            public void execute(ExecutionContext ctx) {
                LoopWorlds.runLoopWorlds(worldIds, nextIdx, depth, body, prevW, prevV, prevN, prevWD, prevVD, prevND, ctx);
            }
        }
    }

    /** Сохранённые плейсхолдеры блока для корректного восстановления при выходе из loop blocks (в том числе после wait). */
    private record SavedBlockLoopState(
            @Nullable ScriptLocation prevLoc, @Nullable String prevId,
            @Nullable String pBlock, @Nullable String pLoc, @Nullable String pX, @Nullable String pY, @Nullable String pZ,
            @Nullable String pVal, @Nullable String pNum,
            @Nullable String pBlockD, @Nullable String pLocD, @Nullable String pXD, @Nullable String pYD, @Nullable String pZD,
            @Nullable String pValD, @Nullable String pNumD
    ) {
        static SavedBlockLoopState capture(ExecutionContext ctx, int depth) {
            return new SavedBlockLoopState(
                    ctx.loopBlockLocation(), ctx.loopBlockId(),
                    ctx.placeholderOrNull("loop-block"), ctx.placeholderOrNull("loop-location"),
                    ctx.placeholderOrNull("loop-x"), ctx.placeholderOrNull("loop-y"), ctx.placeholderOrNull("loop-z"),
                    ctx.placeholderOrNull("loop-value"), ctx.placeholderOrNull("loop-number"),
                    ctx.placeholderOrNull("loop-block-" + depth), ctx.placeholderOrNull("loop-location-" + depth),
                    ctx.placeholderOrNull("loop-x-" + depth), ctx.placeholderOrNull("loop-y-" + depth), ctx.placeholderOrNull("loop-z-" + depth),
                    ctx.placeholderOrNull("loop-value-" + depth), ctx.placeholderOrNull("loop-number-" + depth)
            );
        }

        void applyStep(ExecutionContext ctx, int depth, ScriptLocation curLoc, String blockId, int bx, int by, int bz, int count) {
            String encLoc = curLoc.encode();
            String sx = Integer.toString(bx);
            String sy = Integer.toString(by);
            String sz = Integer.toString(bz);
            String sNum = Integer.toString(count);
            ctx.setLoopBlock(curLoc, blockId);
            ctx.setPlaceholder("loop-block", blockId);
            ctx.setPlaceholder("loop-location", encLoc);
            ctx.setPlaceholder("loop-x", sx);
            ctx.setPlaceholder("loop-y", sy);
            ctx.setPlaceholder("loop-z", sz);
            ctx.setPlaceholder("loop-value", blockId);
            ctx.setPlaceholder("loop-number", sNum);
            ctx.setPlaceholder("loop-block-" + depth, blockId);
            ctx.setPlaceholder("loop-location-" + depth, encLoc);
            ctx.setPlaceholder("loop-x-" + depth, sx);
            ctx.setPlaceholder("loop-y-" + depth, sy);
            ctx.setPlaceholder("loop-z-" + depth, sz);
            ctx.setPlaceholder("loop-value-" + depth, blockId);
            ctx.setPlaceholder("loop-number-" + depth, sNum);
        }

        void restore(ExecutionContext ctx, int depth) {
            ctx.setLoopBlock(prevLoc, prevId);
            restoreLoopKey(ctx, "loop-block", pBlock);
            restoreLoopKey(ctx, "loop-location", pLoc);
            restoreLoopKey(ctx, "loop-x", pX);
            restoreLoopKey(ctx, "loop-y", pY);
            restoreLoopKey(ctx, "loop-z", pZ);
            restoreLoopKey(ctx, "loop-value", pVal);
            restoreLoopKey(ctx, "loop-number", pNum);
            restoreLoopKey(ctx, "loop-block-" + depth, pBlockD);
            restoreLoopKey(ctx, "loop-location-" + depth, pLocD);
            restoreLoopKey(ctx, "loop-x-" + depth, pXD);
            restoreLoopKey(ctx, "loop-y-" + depth, pYD);
            restoreLoopKey(ctx, "loop-z-" + depth, pZD);
            restoreLoopKey(ctx, "loop-value-" + depth, pValD);
            restoreLoopKey(ctx, "loop-number-" + depth, pNumD);
        }
    }

    /** Цикл по прямоугольной области блоков: loop [all] blocks from <p1> to <p2> [in [world] <мир>]: */
    public record LoopBlocksRegion(
            Expression p1Expr,
            Expression p2Expr,
            @Nullable Expression worldExpr,
            List<Action> body
    ) implements Action {
        private static final int MAX_BLOCKS = 32768;

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            ScriptLocation l1 = Places.tryResolveLocation(p1Expr, ctx);
            ScriptLocation l2 = Places.tryResolveLocation(p2Expr, ctx);
            if (l1 == null || l2 == null) return;
            net.minecraft.server.level.ServerLevel level = Places.level(ctx.server(), l1);
            if (worldExpr != null) {
                String wRaw = Expression.toText(worldExpr.evaluate(ctx)).strip();
                for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                    var rl = lvl.dimension().location();
                    if (rl.toString().equalsIgnoreCase(wRaw) || rl.getPath().equalsIgnoreCase(wRaw)) {
                        level = lvl;
                        break;
                    }
                }
            }
            if (level == null) return;
            String dim = level.dimension().location().toString();
            int minX = Math.min((int) Math.floor(l1.x()), (int) Math.floor(l2.x()));
            int maxX = Math.max((int) Math.floor(l1.x()), (int) Math.floor(l2.x()));
            int minY = Math.min((int) Math.floor(l1.y()), (int) Math.floor(l2.y()));
            int maxY = Math.max((int) Math.floor(l1.y()), (int) Math.floor(l2.y()));
            int minZ = Math.min((int) Math.floor(l1.z()), (int) Math.floor(l2.z()));
            int maxZ = Math.max((int) Math.floor(l1.z()), (int) Math.floor(l2.z()));

            int depth = ctx.enterLoop();
            SavedBlockLoopState saved = SavedBlockLoopState.capture(ctx, depth);
            runRegion(dim, minX, maxX, minY, maxY, minZ, maxZ, minX, minY, minZ, 0, depth, saved, body, ctx);
        }

        static void runRegion(String dim, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                              int startX, int startY, int startZ, int startCount, int depth,
                              SavedBlockLoopState saved, List<Action> body, ExecutionContext ctx) {
            net.minecraft.server.level.ServerLevel level = null;
            if (ctx.server() != null) {
                for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                    if (lvl.dimension().location().toString().equals(dim)) {
                        level = lvl;
                        break;
                    }
                }
            }
            boolean suspended = false;
            int count = startCount;
            net.minecraft.core.BlockPos.MutableBlockPos mpos = new net.minecraft.core.BlockPos.MutableBlockPos();
            try {
                if (level == null) return;
                for (int x = startX; x <= maxX; x++) {
                    int yFrom = (x == startX) ? startY : minY;
                    for (int y = yFrom; y <= maxY; y++) {
                        int zFrom = (x == startX && y == startY) ? startZ : minZ;
                        for (int z = zFrom; z <= maxZ; z++) {
                            if (ctx.isStopped() || count >= MAX_BLOCKS) return;
                            mpos.set(x, y, z);
                            if (!level.isInWorldBounds(mpos)) continue;
                            String blockId = com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(level.getBlockState(mpos).getBlock());
                            ScriptLocation curLoc = new ScriptLocation(dim, x + 0.5D, y, z + 0.5D, 0f, 0f);
                            saved.applyStep(ctx, depth, curLoc, blockId, x, y, z, ++count);
                            runAll(body, ctx);
                            if (ctx.isWaiting()) {
                                suspended = true;
                                int nx = x, ny = y, nz = z + 1;
                                if (nz > maxZ) { nz = minZ; ny++; }
                                if (ny > maxY) { ny = minY; nx++; }
                                ctx.appendContinuation(new ResumeLoopBlocksRegion(dim, minX, maxX, minY, maxY, minZ, maxZ,
                                        nx, ny, nz, count, depth, saved, body));
                                return;
                            }
                        }
                    }
                }
            } finally {
                if (!suspended) {
                    saved.restore(ctx, depth);
                    ctx.exitLoop();
                }
            }
        }

        private record ResumeLoopBlocksRegion(String dim, int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                                              int nextX, int nextY, int nextZ, int count, int depth,
                                              SavedBlockLoopState saved, List<Action> body) implements Action {
            @Override
            public void execute(ExecutionContext ctx) {
                LoopBlocksRegion.runRegion(dim, minX, maxX, minY, maxY, minZ, maxZ,
                        nextX, nextY, nextZ, count, depth, saved, body, ctx);
            }
        }
    }

    /** Цикл по сущностям: loop [all] entities|mobs|living entities|items in radius N of <центр>: (с поддержкой вложенности и wait). */
    public record LoopEntities(EntityTarget target, List<Action> body) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<net.minecraft.world.entity.Entity> entities = target.resolve(ctx);
            if (entities.isEmpty()) return;
            List<java.util.UUID> ids = new ArrayList<>(entities.size());
            for (net.minecraft.world.entity.Entity e : entities) {
                if (e != null && e.isAlive()) {
                    ids.add(e.getUUID());
                }
            }
            if (ids.isEmpty()) return;
            int depth = ctx.enterLoop();
            net.minecraft.world.entity.Entity prevEnt = ctx.loopEntity();
            ServerPlayer prevPlayer = ctx.loopPlayer();
            java.util.UUID prevEntId = (prevEnt != null && prevEnt != prevPlayer) ? prevEnt.getUUID() : null;
            java.util.UUID prevPlId = prevPlayer == null ? null : prevPlayer.getUUID();
            String prevE = ctx.placeholderOrNull("loop-entity");
            String prevEUuid = ctx.placeholderOrNull("loop-entity-uuid");
            String prevPl = ctx.placeholderOrNull("loop-player");
            String prevVal = ctx.placeholderOrNull("loop-value");
            String prevNum = ctx.placeholderOrNull("loop-number");
            String prevED = ctx.placeholderOrNull("loop-entity-" + depth);
            String prevEUuidD = ctx.placeholderOrNull("loop-entity-uuid-" + depth);
            String prevPlD = ctx.placeholderOrNull("loop-player-" + depth);
            String prevValD = ctx.placeholderOrNull("loop-value-" + depth);
            String prevNumD = ctx.placeholderOrNull("loop-number-" + depth);
            runLoopEntities(ids, 0, depth, body, prevEntId, prevPlId,
                    prevE, prevEUuid, prevPl, prevVal, prevNum, prevED, prevEUuidD, prevPlD, prevValD, prevNumD, ctx);
        }

        static void runLoopEntities(List<java.util.UUID> ids, int start, int depth, List<Action> body,
                                    @Nullable java.util.UUID prevEntId, @Nullable java.util.UUID prevPlId,
                                    @Nullable String prevE, @Nullable String prevEUuid, @Nullable String prevPl,
                                    @Nullable String prevVal, @Nullable String prevNum,
                                    @Nullable String prevED, @Nullable String prevEUuidD, @Nullable String prevPlD,
                                    @Nullable String prevValD, @Nullable String prevNumD,
                                    ExecutionContext ctx) {
            boolean suspended = false;
            ServerPlayer prevPlayerObj = prevPlId == null || ctx.server() == null
                    ? null : ctx.server().getPlayerList().getPlayer(prevPlId);
            try {
                for (int i = start; i < ids.size(); i++) {
                    if (ctx.isStopped()) break;
                    net.minecraft.world.entity.Entity ent = ctx.server() == null
                            ? null : LeashManager.findEntity(ctx.server(), ids.get(i), null);
                    if (ent == null || !ent.isAlive()) continue;
                    ctx.step();
                    String eName = ent instanceof ServerPlayer sp ? sp.getGameProfile().getName() : ent.getName().getString();
                    String eUuid = ent.getStringUUID();
                    String numStr = Integer.toString(i + 1);
                    ctx.setLoopEntity(ent);
                    ctx.setLoopPlayer(ent instanceof ServerPlayer sp ? sp : prevPlayerObj);
                    ctx.setPlaceholder("loop-entity", eName);
                    ctx.setPlaceholder("loop-entity-uuid", eUuid);
                    ctx.setPlaceholder("loop-value", eName);
                    ctx.setPlaceholder("loop-number", numStr);
                    ctx.setPlaceholder("loop-entity-" + depth, eName);
                    ctx.setPlaceholder("loop-entity-uuid-" + depth, eUuid);
                    ctx.setPlaceholder("loop-value-" + depth, eName);
                    ctx.setPlaceholder("loop-number-" + depth, numStr);
                    if (ent instanceof ServerPlayer sp) {
                        ctx.setPlaceholder("loop-player", sp.getGameProfile().getName());
                        ctx.setPlaceholder("loop-player-" + depth, sp.getGameProfile().getName());
                    }
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        ctx.appendContinuation(new ResumeLoopEntities(ids, i + 1, depth, body, prevEntId, prevPlId,
                                prevE, prevEUuid, prevPl, prevVal, prevNum, prevED, prevEUuidD, prevPlD, prevValD, prevNumD));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    net.minecraft.world.entity.Entity pe = prevEntId == null || ctx.server() == null
                            ? null : LeashManager.findEntity(ctx.server(), prevEntId, null);
                    ServerPlayer pp = prevPlId == null || ctx.server() == null
                            ? null : ctx.server().getPlayerList().getPlayer(prevPlId);
                    ctx.setLoopEntity(pe);
                    ctx.setLoopPlayer(pp);
                    restoreLoopKey(ctx, "loop-entity", prevE);
                    restoreLoopKey(ctx, "loop-entity-uuid", prevEUuid);
                    restoreLoopKey(ctx, "loop-player", prevPl);
                    restoreLoopKey(ctx, "loop-value", prevVal);
                    restoreLoopKey(ctx, "loop-number", prevNum);
                    restoreLoopKey(ctx, "loop-entity-" + depth, prevED);
                    restoreLoopKey(ctx, "loop-entity-uuid-" + depth, prevEUuidD);
                    restoreLoopKey(ctx, "loop-player-" + depth, prevPlD);
                    restoreLoopKey(ctx, "loop-value-" + depth, prevValD);
                    restoreLoopKey(ctx, "loop-number-" + depth, prevNumD);
                    ctx.exitLoop();
                }
            }
        }

        private record ResumeLoopEntities(List<java.util.UUID> ids, int nextIdx, int depth, List<Action> body,
                                          @Nullable java.util.UUID prevEntId, @Nullable java.util.UUID prevPlId,
                                          @Nullable String prevE, @Nullable String prevEUuid, @Nullable String prevPl,
                                          @Nullable String prevVal, @Nullable String prevNum,
                                          @Nullable String prevED, @Nullable String prevEUuidD, @Nullable String prevPlD,
                                          @Nullable String prevValD, @Nullable String prevNumD) implements Action {
            @Override
            public void execute(ExecutionContext ctx) {
                LoopEntities.runLoopEntities(ids, nextIdx, depth, body, prevEntId, prevPlId,
                        prevE, prevEUuid, prevPl, prevVal, prevNum, prevED, prevEUuidD, prevPlD, prevValD, prevNumD, ctx);
            }
        }
    }

    /** Цикл по блокам в радиусе: loop [all] blocks in radius N of <центр> [sphere|cube|hollow]: */
    public record LoopBlocksInRadius(
            Expression radiusExpr,
            @Nullable Target centerPlayer,
            @Nullable EntityTarget centerEntity,
            @Nullable Expression centerLoc,
            String shape,
            List<Action> body
    ) implements Action {
        private static final int MAX_RADIUS = 16;

        /** Точное минимальное квадратное расстояние от точки (px,py,pz) до AABB блока [bx..bx+1, by..by+1, bz..bz+1]. */
        public static double distSqToBlockBox(double px, double py, double pz, int bx, int by, int bz) {
            double nx = Math.max(bx, Math.min(px, bx + 1.0D));
            double ny = Math.max(by, Math.min(py, by + 1.0D));
            double nz = Math.max(bz, Math.min(pz, bz + 1.0D));
            double dx = px - nx, dy = py - ny, dz = pz - nz;
            return dx * dx + dy * dy + dz * dz;
        }

        /** Максимальное квадратное расстояние от точки (px,py,pz) до самого дальнего угла блока (для проверки hollow). */
        public static double maxDistSqToBlockBox(double px, double py, double pz, int bx, int by, int bz) {
            double dx = Math.max(Math.abs(px - bx), Math.abs(px - (bx + 1.0D)));
            double dy = Math.max(Math.abs(py - by), Math.abs(py - (by + 1.0D)));
            double dz = Math.max(Math.abs(pz - bz), Math.abs(pz - (bz + 1.0D)));
            return dx * dx + dy * dy + dz * dz;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            double rVal = Math.max(0.0D, Math.min(MAX_RADIUS, Effects.number(radiusExpr, ctx)));

            net.minecraft.server.level.ServerLevel level = null;
            double cx = 0, cy = 0, cz = 0;
            if (centerLoc != null) {
                ScriptLocation loc = Places.tryResolveLocation(centerLoc, ctx);
                if (loc == null) return;
                level = Places.level(ctx.server(), loc);
                cx = loc.x(); cy = loc.y(); cz = loc.z();
            } else if (centerEntity != null) {
                net.minecraft.world.entity.Entity e = centerEntity.first(ctx);
                if (e == null || !(e.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
                level = sl;
                cx = e.getX(); cy = e.getY(); cz = e.getZ();
            } else if (centerPlayer != null) {
                ScriptLocation namedLoc = Places.fromNamed(centerPlayer, ctx);
                if (namedLoc != null) {
                    level = Places.level(ctx.server(), namedLoc);
                    cx = namedLoc.x(); cy = namedLoc.y(); cz = namedLoc.z();
                } else {
                    ServerPlayer sp = centerPlayer.first(ctx);
                    if (sp == null) return;
                    level = sp.serverLevel();
                    cx = sp.getX(); cy = sp.getY(); cz = sp.getZ();
                }
            }
            if (level == null) return;

            String dim = level.dimension().location().toString();
            int minX = (int) Math.floor(cx - rVal);
            int maxX = (int) Math.floor(cx + rVal);
            int minY = (int) Math.floor(cy - rVal);
            int maxY = (int) Math.floor(cy + rVal);
            int minZ = (int) Math.floor(cz - rVal);
            int maxZ = (int) Math.floor(cz + rVal);

            int depth = ctx.enterLoop();
            SavedBlockLoopState saved = SavedBlockLoopState.capture(ctx, depth);
            runRadius(dim, cx, cy, cz, minX, maxX, minY, maxY, minZ, maxZ, rVal, shape,
                    minX, minY, minZ, 0, depth, saved, body, ctx);
        }

        static void runRadius(String dim, double cx, double cy, double cz,
                              int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                              double rVal, String shape,
                              int startBx, int startBy, int startBz, int startCount, int depth,
                              SavedBlockLoopState saved, List<Action> body, ExecutionContext ctx) {
            net.minecraft.server.level.ServerLevel level = null;
            if (ctx.server() != null) {
                for (net.minecraft.server.level.ServerLevel lvl : ctx.server().getAllLevels()) {
                    if (lvl.dimension().location().toString().equals(dim)) {
                        level = lvl;
                        break;
                    }
                }
            }
            double r2 = rVal * rVal;
            boolean isCube = "cube".equals(shape);
            boolean isHollow = "hollow".equals(shape);
            double innerR2 = Math.max(0.0D, (rVal - 1.0D) * (rVal - 1.0D));
            boolean suspended = false;
            int count = startCount;
            net.minecraft.core.BlockPos.MutableBlockPos mpos = new net.minecraft.core.BlockPos.MutableBlockPos();
            try {
                if (level == null) return;
                for (int bx = startBx; bx <= maxX; bx++) {
                    int byFrom = (bx == startBx) ? startBy : minY;
                    for (int by = byFrom; by <= maxY; by++) {
                        int bzFrom = (bx == startBx && by == startBy) ? startBz : minZ;
                        for (int bz = bzFrom; bz <= maxZ; bz++) {
                            if (ctx.isStopped()) return;
                            double d2 = distSqToBlockBox(cx, cy, cz, bx, by, bz);
                            if (!isCube && d2 > r2 + 1e-9D) continue;
                            if (isHollow) {
                                if (isCube) {
                                    if (bx > minX && bx < maxX && by > minY && by < maxY && bz > minZ && bz < maxZ) continue;
                                } else if (rVal > 1.0D && maxDistSqToBlockBox(cx, cy, cz, bx, by, bz) < innerR2) {
                                    continue;
                                }
                            }
                            mpos.set(bx, by, bz);
                            if (!level.isInWorldBounds(mpos)) continue;
                            String blockId = com.scriptcraft.registry.Bindings.Snapshot.logicalBlockId(level.getBlockState(mpos).getBlock());
                            ScriptLocation curLoc = new ScriptLocation(dim, bx + 0.5D, by, bz + 0.5D, 0f, 0f);
                            saved.applyStep(ctx, depth, curLoc, blockId, bx, by, bz, ++count);
                            runAll(body, ctx);
                            if (ctx.isWaiting()) {
                                suspended = true;
                                int nbx = bx, nby = by, nbz = bz + 1;
                                if (nbz > maxZ) { nbz = minZ; nby++; }
                                if (nby > maxY) { nby = minY; nbx++; }
                                ctx.appendContinuation(new ResumeLoopBlocksInRadius(dim, cx, cy, cz,
                                        minX, maxX, minY, maxY, minZ, maxZ, rVal, shape,
                                        nbx, nby, nbz, count, depth, saved, body));
                                return;
                            }
                        }
                    }
                }
            } finally {
                if (!suspended) {
                    saved.restore(ctx, depth);
                    ctx.exitLoop();
                }
            }
        }

        private record ResumeLoopBlocksInRadius(String dim, double cx, double cy, double cz,
                                                int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                                                double rVal, String shape,
                                                int nextBx, int nextBy, int nextBz, int count, int depth,
                                                SavedBlockLoopState saved, List<Action> body) implements Action {
            @Override
            public void execute(ExecutionContext ctx) {
                LoopBlocksInRadius.runRadius(dim, cx, cy, cz, minX, maxX, minY, maxY, minZ, maxZ, rVal, shape,
                        nextBx, nextBy, nextBz, count, depth, saved, body, ctx);
            }
        }
    }

    public record Loop(Target target, List<Action> body) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            List<ServerPlayer> players = target.resolve(ctx);
            List<java.util.UUID> ids = new ArrayList<>(players.size());
            for (ServerPlayer p : players) {
                ids.add(p.getUUID());
            }
            int depth = ctx.enterLoop();
            ServerPlayer previous = ctx.loopPlayer();
            String prevPl = ctx.placeholderOrNull("loop-player");
            String prevVal = ctx.placeholderOrNull("loop-value");
            String prevValD = ctx.placeholderOrNull("loop-value-" + depth);
            String prevPlD = ctx.placeholderOrNull("loop-player-" + depth);
            String prevNum = ctx.placeholderOrNull("loop-number");
            String prevNumD = ctx.placeholderOrNull("loop-number-" + depth);
            runLoopPlayers(ids, 0, depth, body, previous == null ? null : previous.getUUID(),
                    prevPl, prevVal, prevValD, prevPlD, prevNum, prevNumD, ctx);
        }

        static void runLoopPlayers(List<java.util.UUID> ids, int start, int depth, List<Action> body,
                                   @Nullable java.util.UUID previousId,
                                   @Nullable String prevPl, @Nullable String prevVal, @Nullable String prevValD,
                                   @Nullable String prevPlD, @Nullable String prevNum, @Nullable String prevNumD,
                                   ExecutionContext ctx) {
            boolean suspended = false;
            try {
                for (int idx = start; idx < ids.size(); idx++) {
                    if (ctx.isStopped()) {
                        break;
                    }
                    ServerPlayer p = ctx.server().getPlayerList().getPlayer(ids.get(idx));
                    if (p == null) {
                        continue;
                    }
                    String pName = p.getGameProfile().getName();
                    String num = Integer.toString(idx + 1);
                    ctx.setLoopPlayer(p);
                    ctx.setPlaceholder("loop-player", pName);
                    ctx.setPlaceholder("loop-value", pName);
                    ctx.setPlaceholder("loop-value-" + depth, pName);
                    ctx.setPlaceholder("loop-player-" + depth, pName);
                    ctx.setPlaceholder("loop-number", num);
                    ctx.setPlaceholder("loop-number-" + depth, num);
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        ctx.appendContinuation(new ResumeLoopPlayers(ids, idx + 1, depth, body, previousId,
                                prevPl, prevVal, prevValD, prevPlD, prevNum, prevNumD));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    ServerPlayer prev = previousId == null ? null : ctx.server().getPlayerList().getPlayer(previousId);
                    ctx.setLoopPlayer(prev);
                    restoreLoopKey(ctx, "loop-player", prevPl);
                    restoreLoopKey(ctx, "loop-value", prevVal);
                    restoreLoopKey(ctx, "loop-value-" + depth, prevValD);
                    restoreLoopKey(ctx, "loop-player-" + depth, prevPlD);
                    restoreLoopKey(ctx, "loop-number", prevNum);
                    restoreLoopKey(ctx, "loop-number-" + depth, prevNumD);
                    ctx.exitLoop();
                }
            }
        }
    }

    private record ResumeLoopPlayers(List<java.util.UUID> ids, int nextIdx, int depth, List<Action> body,
                                     @Nullable java.util.UUID previousId,
                                     @Nullable String prevPl, @Nullable String prevVal, @Nullable String prevValD,
                                     @Nullable String prevPlD, @Nullable String prevNum, @Nullable String prevNumD) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            Loop.runLoopPlayers(ids, nextIdx, depth, body, previousId, prevPl, prevVal, prevValD, prevPlD, prevNum, prevNumD, ctx);
        }
    }

    // ------------------------------------------------------------------ tab completions

    /** Элемент списка в set/add/remove tab completions: выражение либо переменная-список {list::*}. */
    public sealed interface TabSource permits TabSource.ExprItem, TabSource.ListVarItem {
        void collect(ExecutionContext ctx, List<String> out);

        record ExprItem(Expression expr) implements TabSource {
            @Override
            public void collect(ExecutionContext ctx, List<String> out) {
                Object val = expr.evaluate(ctx);
                if (val == null) {
                    return;
                }
                if (val instanceof Iterable<?> it) {
                    for (Object elem : it) {
                        if (elem != null) {
                            String s = Expression.toText(elem);
                            if (!s.isEmpty() && !s.equals("<none>")) {
                                out.add(s);
                            }
                        }
                    }
                    return;
                }
                String s = Expression.toText(val);
                if (!s.isEmpty() && !s.equals("<none>")) {
                    out.add(s);
                }
            }
        }

        record ListVarItem(String rawPrefix) implements TabSource {
            @Override
            public void collect(ExecutionContext ctx, List<String> out) {
                String name = ctx.variableName(rawPrefix);
                String prefix = name.endsWith("::*") ? name.substring(0, name.length() - 3) : name;
                for (var entry : ctx.variableChildren(prefix)) {
                    Object val = entry.getValue();
                    if (val != null) {
                        String s = Expression.toText(val);
                        if (!s.isEmpty() && !s.equals("<none>")) {
                            out.add(s);
                        }
                    }
                }
            }
        }
    }

    /**
     * Управление вариантами Tab-дополнения внутри {@code on tab complete [of /cmd]:}:
     * mode: "set", "add", "remove", "clear".
     * position == null -> текущая позиция курсора (или все для clear без позиции).
     */
    public record ModifyTabCompletions(String mode, @Nullable Expression position, List<TabSource> items) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            int pos = 0;
            if (position != null) {
                Double n = Expression.toNumber(position.evaluate(ctx));
                if (n == null) {
                    return;
                }
                pos = (int) Math.round(n);
                if (pos < 1) {
                    return;
                }
            }
            if ("clear".equals(mode)) {
                ctx.clearTabCompletions(pos);
                return;
            }
            int effectivePos = pos <= 0 ? ctx.tabPosition() : pos;
            if (effectivePos <= 0) {
                return;
            }
            // Не тратим время на вычисление вариантов для других позиций, которые сейчас не запрашиваются
            if (ctx.tabPosition() > 0 && effectivePos != ctx.tabPosition()) {
                return;
            }
            List<String> resolved = new ArrayList<>();
            for (TabSource src : items) {
                src.collect(ctx, resolved);
            }
            switch (mode) {
                case "set" -> ctx.setTabCompletions(effectivePos, resolved);
                case "add" -> ctx.addTabCompletions(effectivePos, resolved);
                case "remove" -> ctx.removeTabCompletions(effectivePos, resolved);
            }
        }
    }

    /** set [event] damage to <число> — изменить итоговый урон в событии on damage. */
    public record SetEventDamage(Expression value) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            Double num = Expression.toNumber(value.evaluate(ctx));
            if (num != null && !num.isNaN() && !num.isInfinite()) {
                ctx.setModifiedDamage(num.floatValue());
            }
        }
    }

    // ------------------------------------------------------------------ Мировые 3D-экраны (v1.2.6)

    /** Описание живого видеопотока камеры или зеркала (PiP Render-to-Texture) для 3D-экранов. */
    public record WorldCameraSpec(
            boolean mirror,
            boolean mirrorOffset,
            @Nullable Expression sourcePlace,
            @Nullable Expression cx,
            @Nullable Expression cy,
            @Nullable Expression cz,
            @Nullable Expression camYaw,
            @Nullable Expression camPitch,
            @Nullable Expression lookPlace,
            @Nullable Expression lx,
            @Nullable Expression ly,
            @Nullable Expression lz,
            float fov,
            int fps,
            int resW,
            int resH,
            @Nullable Expression filterExpr,
            float maxDist,
            @Nullable Expression labelExpr
    ) {
        public WorldCameraSpec(
                boolean mirror,
                @Nullable Expression sourcePlace,
                @Nullable Expression cx, @Nullable Expression cy, @Nullable Expression cz,
                @Nullable Expression camYaw, @Nullable Expression camPitch,
                @Nullable Expression lookPlace,
                @Nullable Expression lx, @Nullable Expression ly, @Nullable Expression lz,
                float fov, int fps, int resW, int resH,
                @Nullable Expression filterExpr, float maxDist, @Nullable Expression labelExpr) {
            this(mirror, false, sourcePlace, cx, cy, cz, camYaw, camPitch,
                    lookPlace, lx, ly, lz, fov, fps, resW, resH, filterExpr, maxDist, labelExpr);
        }

        public com.scriptcraft.screen.CameraElement resolveToElement(ExecutionContext ctx, com.scriptcraft.screen.Layout layout, String packedAction) {
            String filter = filterExpr == null ? "" : Expression.toText(filterExpr.evaluate(ctx)).strip();
            String label = labelExpr == null ? "" : Expression.toText(labelExpr.evaluate(ctx));
            String src = "";
            double px = 0, py = mirror ? 0 : 64, pz = 0;
            float yw = 0f, pt = 0f;
            boolean hasAng = false;

            if (mirror && mirrorOffset && cx != null && cy != null && cz != null) {
                src = com.scriptcraft.screen.CameraElement.MIRROR_OFFSET_SRC;
                px = Effects.number(cx, ctx);
                py = Effects.number(cy, ctx);
                pz = Effects.number(cz, ctx);
            } else if (cx != null && cy != null && cz != null) {
                px = Effects.number(cx, ctx);
                py = Effects.number(cy, ctx);
                pz = Effects.number(cz, ctx);
                if (mirror) {
                    src = com.scriptcraft.screen.CameraElement.MIRROR_POS_SRC;
                }
            } else if (sourcePlace != null) {
                String raw = Expression.toText(sourcePlace.evaluate(ctx)).strip();
                if (raw.startsWith("npc:") || raw.startsWith("player:") || raw.startsWith("entity:") || raw.equalsIgnoreCase("self")) {
                    src = mirror ? (com.scriptcraft.screen.CameraElement.MIRROR_ENT_PREFIX + raw) : raw;
                } else {
                    ScriptLocation sl = Places.tryResolveLocation(sourcePlace, ctx);
                    if (sl != null) {
                        px = sl.x();
                        py = sl.y();
                        pz = sl.z();
                        yw = sl.yaw();
                        pt = sl.pitch();
                        hasAng = true;
                        if (mirror) src = com.scriptcraft.screen.CameraElement.MIRROR_POS_SRC;
                    } else {
                        double[] parsed = com.scriptcraft.screen.CameraElement.tryParseCoords(raw);
                        if (parsed != null) {
                            px = parsed[0];
                            py = parsed[1];
                            pz = parsed[2];
                            if (parsed.length >= 5) {
                                yw = (float) parsed[3];
                                pt = (float) parsed[4];
                                hasAng = true;
                            }
                            if (mirror) src = com.scriptcraft.screen.CameraElement.MIRROR_POS_SRC;
                        } else if (!raw.isEmpty() && !"<none>".equals(raw)) {
                            src = mirror ? (com.scriptcraft.screen.CameraElement.MIRROR_ENT_PREFIX + raw) : raw;
                        }
                    }
                }
            }
            if (camYaw != null) {
                yw = (float) Effects.number(camYaw, ctx);
                hasAng = true;
            }
            if (camPitch != null) {
                pt = (float) Effects.number(camPitch, ctx);
                hasAng = true;
            }

            boolean hasLook = false;
            double tlx = 0, tly = 0, tlz = 0;
            String lookTgt = "";
            if (lx != null && ly != null && lz != null) {
                tlx = Effects.number(lx, ctx);
                tly = Effects.number(ly, ctx);
                tlz = Effects.number(lz, ctx);
                hasLook = true;
            } else if (lookPlace != null) {
                String rawL = Expression.toText(lookPlace.evaluate(ctx)).strip();
                if (rawL.startsWith("npc:") || rawL.startsWith("player:") || rawL.startsWith("entity:") || rawL.equalsIgnoreCase("self")) {
                    lookTgt = rawL;
                } else {
                    ScriptLocation sl = Places.tryResolveLocation(lookPlace, ctx);
                    if (sl != null) {
                        tlx = sl.x();
                        tly = sl.y();
                        tlz = sl.z();
                        hasLook = true;
                    } else {
                        double[] parsed = com.scriptcraft.screen.CameraElement.tryParseCoords(rawL);
                        if (parsed != null) {
                            tlx = parsed[0];
                            tly = parsed[1];
                            tlz = parsed[2];
                            hasLook = true;
                        } else {
                            lookTgt = rawL;
                        }
                    }
                }
            }
            return new com.scriptcraft.screen.CameraElement(
                    layout,
                    mirror ? com.scriptcraft.screen.CameraElement.MODE_MIRROR : com.scriptcraft.screen.CameraElement.MODE_CAMERA,
                    src, px, py, pz, yw, pt, hasAng,
                    hasLook, tlx, tly, tlz, lookTgt,
                    fov, fps, resW, resH, filter, maxDist, label, packedAction);
        }
    }

    public record CreateWorldScreen(
            Expression idExpr,
            @Nullable Target atTarget,
            @Nullable Expression atPlace,
            @Nullable Expression xExpr,
            @Nullable Expression yExpr,
            @Nullable Expression zExpr,
            boolean targetedBlock,
            @Nullable Expression worldExpr,
            @Nullable Expression yawExpr,
            @Nullable Expression pitchExpr,
            @Nullable String facingPreset,
            @Nullable com.scriptcraft.script.runtime.EntityTarget facingEntity,
            @Nullable Expression facingPlace,
            float worldWidth,
            float worldHeight,
            int resWidth,
            int resHeight,
            @Nullable Expression distExpr,
            boolean doubleSided,
            List<ScreenElement> elements,
            com.scriptcraft.screen.ScreenAnim anim,
            byte hologramMode,
            @Nullable Expression spinSpeedExpr,
            String clickMode,
            @Nullable Expression clickSoundExpr,
            @Nullable WorldCameraSpec cameraSpec
    ) implements Action {
        public CreateWorldScreen(
                Expression idExpr, @Nullable Target atTarget, @Nullable Expression atPlace,
                @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                boolean targetedBlock, @Nullable Expression worldExpr,
                @Nullable Expression yawExpr, @Nullable Expression pitchExpr, @Nullable String facingPreset,
                @Nullable com.scriptcraft.script.runtime.EntityTarget facingEntity,
                @Nullable Expression facingPlace,
                float worldWidth, float worldHeight, int resWidth, int resHeight,
                @Nullable Expression distExpr, boolean doubleSided, List<ScreenElement> elements,
                com.scriptcraft.screen.ScreenAnim anim, byte hologramMode, @Nullable Expression spinSpeedExpr,
                String clickMode, @Nullable Expression clickSoundExpr) {
            this(idExpr, atTarget, atPlace, xExpr, yExpr, zExpr, targetedBlock, worldExpr,
                    yawExpr, pitchExpr, facingPreset, facingEntity, facingPlace, worldWidth, worldHeight, resWidth, resHeight,
                    distExpr, doubleSided, elements, anim, hologramMode, spinSpeedExpr, clickMode, clickSoundExpr, null);
        }
        public CreateWorldScreen(
                Expression idExpr, @Nullable Target atTarget, @Nullable Expression atPlace,
                @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                boolean targetedBlock, @Nullable Expression worldExpr,
                @Nullable Expression yawExpr, @Nullable Expression pitchExpr, @Nullable String facingPreset,
                @Nullable com.scriptcraft.script.runtime.EntityTarget facingEntity,
                @Nullable Expression facingPlace,
                float worldWidth, float worldHeight, int resWidth, int resHeight,
                @Nullable Expression distExpr, boolean doubleSided, List<ScreenElement> elements,
                com.scriptcraft.screen.ScreenAnim anim, byte hologramMode, @Nullable Expression spinSpeedExpr) {
            this(idExpr, atTarget, atPlace, xExpr, yExpr, zExpr, targetedBlock, worldExpr,
                    yawExpr, pitchExpr, facingPreset, facingEntity, facingPlace, worldWidth, worldHeight, resWidth, resHeight,
                    distExpr, doubleSided, elements, anim, hologramMode, spinSpeedExpr, "", null);
        }
        public CreateWorldScreen(
                Expression idExpr, @Nullable Target atTarget, @Nullable Expression atPlace,
                @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                boolean targetedBlock, @Nullable Expression worldExpr,
                @Nullable Expression yawExpr, @Nullable Expression pitchExpr, @Nullable String facingPreset,
                float worldWidth, float worldHeight, int resWidth, int resHeight,
                @Nullable Expression distExpr, boolean doubleSided, List<ScreenElement> elements) {
            this(idExpr, atTarget, atPlace, xExpr, yExpr, zExpr, targetedBlock, worldExpr,
                    yawExpr, pitchExpr, facingPreset, null, null, worldWidth, worldHeight, resWidth, resHeight,
                    distExpr, doubleSided, elements, com.scriptcraft.screen.ScreenAnim.NONE,
                    com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE, null);
        }

        public CreateWorldScreen(
                Expression idExpr, @Nullable Target atTarget, @Nullable Expression atPlace,
                @Nullable Expression xExpr, @Nullable Expression yExpr, @Nullable Expression zExpr,
                boolean targetedBlock, @Nullable Expression worldExpr,
                @Nullable Expression yawExpr, @Nullable Expression pitchExpr, @Nullable String facingPreset,
                float worldWidth, float worldHeight, int resWidth, int resHeight,
                @Nullable Expression distExpr, boolean doubleSided, List<ScreenElement> elements,
                com.scriptcraft.screen.ScreenAnim anim) {
            this(idExpr, atTarget, atPlace, xExpr, yExpr, zExpr, targetedBlock, worldExpr,
                    yawExpr, pitchExpr, facingPreset, null, null, worldWidth, worldHeight, resWidth, resHeight,
                    distExpr, doubleSided, elements, anim,
                    com.scriptcraft.screen.WorldScreenEntry.HOLO_NONE, null);
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            if (id.isEmpty() || "<none>".equals(id)) {
                return;
            }
            String dim = ctx.player() != null
                    ? ctx.player().level().dimension().location().toString()
                    : ctx.server().overworld().dimension().location().toString();
            double wx = 0, wy = 64, wz = 0;
            float baseYaw = ctx.player() != null ? ctx.player().getYRot() + 180.0f : 0f;
            float basePitch = 0f;

            if (targetedBlock && ctx.player() != null) {
                String enc = Places.blockLocation(ctx.player());
                if (enc != null) {
                    ScriptLocation sl = Places.require(enc);
                    dim = sl.world();
                    wx = Math.floor(sl.x()) + 0.5D;
                    wy = Math.floor(sl.y()) + 0.5D;
                    wz = Math.floor(sl.z()) + 0.5D;
                }
            } else if (xExpr != null && yExpr != null && zExpr != null) {
                wx = Effects.number(xExpr, ctx);
                wy = Effects.number(yExpr, ctx);
                wz = Effects.number(zExpr, ctx);
            } else if (atTarget != null) {
                ScriptLocation namedLoc = Places.fromNamed(atTarget, ctx);
                if (namedLoc != null) {
                    dim = namedLoc.world();
                    wx = namedLoc.x();
                    wy = namedLoc.y();
                    wz = namedLoc.z();
                    baseYaw = namedLoc.yaw() + 180.0f;
                    basePitch = -namedLoc.pitch();
                } else {
                    ServerPlayer sp = atTarget.first(ctx);
                    if (sp != null) {
                        dim = sp.level().dimension().location().toString();
                        wx = sp.getX();
                        wy = sp.getY() + 1.5D;
                        wz = sp.getZ();
                        baseYaw = sp.getYRot() + 180.0f;
                    } else if (ctx.player() != null) {
                        wx = ctx.player().getX();
                        wy = ctx.player().getY() + 1.5D;
                        wz = ctx.player().getZ();
                    }
                }
            } else if (atPlace != null) {
                ScriptLocation sl = Places.require(atPlace, ctx);
                dim = sl.world();
                wx = sl.x();
                wy = sl.y();
                wz = sl.z();
                baseYaw = sl.yaw() + 180.0f;
                basePitch = -sl.pitch();
            }

            if (worldExpr != null) {
                String wRaw = Expression.toText(worldExpr.evaluate(ctx)).strip();
                if (!wRaw.isEmpty() && !"<none>".equals(wRaw)) {
                    dim = wRaw.contains(":") ? wRaw.toLowerCase(java.util.Locale.ROOT)
                            : com.scriptcraft.world.DynamicWorldManager.normalizeWorldId(wRaw).toString();
                    for (var lvl : ctx.server().getAllLevels()) {
                        if (lvl.dimension().location().toString().equalsIgnoreCase(wRaw)
                                || lvl.dimension().location().getPath().equalsIgnoreCase(wRaw)) {
                            dim = lvl.dimension().location().toString();
                            break;
                        }
                    }
                }
            }

            float yaw = baseYaw;
            float pitch = basePitch;
            if (facingEntity != null) {
                net.minecraft.world.entity.Entity fe = facingEntity.first(ctx);
                if (fe != null) {
                    double dx = fe.getX() - wx;
                    double dy = fe.getEyeY() - wy;
                    double dz = fe.getZ() - wz;
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    if (horiz > 1.0E-5D || Math.abs(dy) > 1.0E-5D) {
                        yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                        pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(1.0E-5D, horiz)));
                    }
                }
            } else if (facingPlace != null) {
                ScriptLocation fl = Places.tryResolveLocation(facingPlace, ctx);
                if (fl != null) {
                    double dx = fl.x() - wx;
                    double dy = fl.y() - wy;
                    double dz = fl.z() - wz;
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    if (horiz > 1.0E-5D || Math.abs(dy) > 1.0E-5D) {
                        yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                        pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(1.0E-5D, horiz)));
                    }
                }
            } else if (facingPreset != null) {
                switch (facingPreset) {
                    case "south" -> { yaw = 0f; pitch = 0f; }
                    case "west" -> { yaw = 90f; pitch = 0f; }
                    case "north" -> { yaw = 180f; pitch = 0f; }
                    case "east" -> { yaw = -90f; pitch = 0f; }
                    case "up" -> { pitch = -90f; }
                    case "down" -> { pitch = 90f; }
                    case "outward", "forward", "away" -> {
                        yaw = baseYaw - 180.0f;
                        pitch = -basePitch;
                    }
                }
            }
            if (yawExpr != null) yaw = (float) Effects.number(yawExpr, ctx);
            if (pitchExpr != null) pitch = (float) Effects.number(pitchExpr, ctx);
            float dist = distExpr == null ? 8.0f : (float) Math.max(1.5, Math.min(64.0, Effects.number(distExpr, ctx)));
            float spinSpd = spinSpeedExpr == null ? 45.0f : (float) Effects.number(spinSpeedExpr, ctx);

            List<ScreenElement> formatted = new ArrayList<>(elements.size() + (cameraSpec != null ? 1 : 0));
            List<ScreenElement> templates = new ArrayList<>(elements.size() + (cameraSpec != null ? 1 : 0));
            boolean keepMissingPlayer = ctx.player() == null;
            boolean prevUi = ctx.enterUiFormat();
            try {
                if (cameraSpec != null) {
                    var camLayout = new com.scriptcraft.screen.Layout(
                            0, 0, resWidth, resHeight, com.scriptcraft.screen.Anchor.TOP_LEFT, 0xFFFFFFFF, -10);
                    String camPacked = com.scriptcraft.screen.ScreenMeta.pack("feed", true, "", false, "", "fs=1", "");
                    var camEl = cameraSpec.resolveToElement(ctx, camLayout, camPacked);
                    templates.add(camEl);
                    formatted.add(camEl);
                }
                var uiFmt = ctx.uiFormatter(keepMissingPlayer);
                java.util.function.UnaryOperator<String> tplFmt = s -> {
                    if (s == null || s.isEmpty()) return s == null ? "" : s;
                    if (s.charAt(0) == '\u0001' || s.startsWith("fn:")) {
                        return ctx.formatScreenAction(s, keepMissingPlayer);
                    }
                    return ctx.expandPlaceholders(s);
                };
                for (ScreenElement element : elements) {
                    templates.add(element.format(tplFmt));
                    formatted.add(VariableLists.expand(element, ctx).format(uiFmt));
                }
            } finally {
                ctx.exitUiFormat(prevUi);
            }

            String clickSnd = clickSoundExpr == null ? "" : Expression.toText(clickSoundExpr.evaluate(ctx)).strip();
            var entry = new com.scriptcraft.screen.WorldScreenEntry(
                    id, dim, wx, wy, wz, yaw, pitch,
                    worldWidth, worldHeight, resWidth, resHeight,
                    dist, doubleSided, formatted, ctx.script(), anim,
                    hologramMode, spinSpd, clickMode == null ? "" : clickMode, clickSnd
            );
            com.scriptcraft.screen.WorldScreenManager.put(ctx.server(), entry, templates);
        }
    }

    public record UpdateWorldScreen(Expression idExpr, List<ScreenElement> elements) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            String id = Expression.toText(idExpr.evaluate(ctx)).strip();
            if (id.isEmpty() || "<none>".equals(id)) return;
            List<ScreenElement> formatted = new ArrayList<>(elements.size());
            List<ScreenElement> templates = new ArrayList<>(elements.size());
            boolean keepMissingPlayer = ctx.player() == null;
            boolean prevUi = ctx.enterUiFormat();
            try {
                var uiFmt = ctx.uiFormatter(keepMissingPlayer);
                java.util.function.UnaryOperator<String> tplFmt = s -> {
                    if (s == null || s.isEmpty()) return s == null ? "" : s;
                    if (s.charAt(0) == '\u0001' || s.startsWith("fn:")) {
                        return ctx.formatScreenAction(s, keepMissingPlayer);
                    }
                    return ctx.expandPlaceholders(s);
                };
                for (ScreenElement element : elements) {
                    templates.add(element.format(tplFmt));
                    formatted.add(VariableLists.expand(element, ctx).format(uiFmt));
                }
            } finally {
                ctx.exitUiFormat(prevUi);
            }
            com.scriptcraft.screen.WorldScreenManager.updateElements(ctx.server(), id, formatted, templates);
        }
    }

    public record MutateWorldScreen(String op, Expression screenIdExpr, @Nullable Expression elemIdExpr,
                                    @Nullable Expression valExpr) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            if ("clear_all".equals(op)) {
                com.scriptcraft.screen.WorldScreenManager.clearAll(ctx.server());
                return;
            }
            String sid = Expression.toText(screenIdExpr.evaluate(ctx)).strip();
            if ("remove".equals(op)) {
                com.scriptcraft.screen.WorldScreenManager.remove(ctx.server(), sid);
                return;
            }
            if (elemIdExpr == null || valExpr == null) return;
            String eid = Expression.toText(elemIdExpr.evaluate(ctx)).strip();
            if ("text".equals(op)) {
                boolean prevUi = ctx.enterUiFormat();
                String txt;
                try {
                    txt = Expression.toText(valExpr.evaluate(ctx));
                } finally {
                    ctx.exitUiFormat(prevUi);
                }
                com.scriptcraft.screen.WorldScreenManager.mutateElement(ctx.server(), sid, eid,
                        el -> com.scriptcraft.screen.ScreenMeta.withText(el, txt));
            } else if ("value".equals(op)) {
                Object raw = valExpr.evaluate(ctx);
                com.scriptcraft.screen.WorldScreenManager.mutateElement(ctx.server(), sid, eid,
                        el -> com.scriptcraft.screen.ScreenMeta.withControlValue(el, raw));
            } else if ("visible".equals(op)) {
                String v = Expression.toText(valExpr.evaluate(ctx)).strip();
                boolean vis = "true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v);
                com.scriptcraft.screen.WorldScreenManager.mutateElement(ctx.server(), sid, eid,
                        el -> com.scriptcraft.screen.ScreenMeta.withHidden(el, !vis));
            }
        }
    }

    /** Переключение живой камеры или зеркала на 3D-экране в реальном времени (set camera|mirror of world screen ...). */
    public record SetWorldScreenCamera(
            Expression screenIdExpr,
            @Nullable Expression elemIdExpr,
            WorldCameraSpec spec
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            String sid = Expression.toText(screenIdExpr.evaluate(ctx)).strip();
            if (sid.isEmpty() || "<none>".equals(sid)) return;
            String eid = elemIdExpr == null ? null : Expression.toText(elemIdExpr.evaluate(ctx)).strip();
            if ("<none>".equals(eid)) eid = null;
            boolean prevUi = ctx.enterUiFormat();
            try {
                com.scriptcraft.screen.CameraElement resolved = spec.resolveToElement(
                        ctx, new com.scriptcraft.screen.Layout(0, 0, 1, 1, com.scriptcraft.screen.Anchor.TOP_LEFT, 0xFFFFFFFF, 0), "");
                String filterVal = spec.filterExpr() != null ? resolved.filter() : null;
                String labelVal = spec.labelExpr() != null ? resolved.label() : null;
                com.scriptcraft.screen.WorldScreenManager.mutateCameraElement(ctx.server(), sid, eid, prev -> {
                    if (spec.mirror()) {
                        return prev.withMirrorMode(
                                resolved.camSource(), resolved.camX(), resolved.camY(), resolved.camZ(),
                                resolved.yaw(), resolved.pitch(), resolved.hasAngles(),
                                resolved.hasLook(), resolved.lookX(), resolved.lookY(), resolved.lookZ(), resolved.lookTarget(),
                                spec.fov(), spec.fps(), spec.resW(), spec.resH(), filterVal, labelVal);
                    }
                    return prev.withCameraFeed(
                            resolved.camSource(), resolved.camX(), resolved.camY(), resolved.camZ(),
                            resolved.yaw(), resolved.pitch(), resolved.hasAngles(),
                            resolved.hasLook(), resolved.lookX(), resolved.lookY(), resolved.lookZ(), resolved.lookTarget(),
                            spec.fov(), spec.fps(), spec.resW(), spec.resH(), filterVal, labelVal);
                });
            } finally {
                ctx.exitUiFormat(prevUi);
            }
        }
    }

    /** Скрытие/показ/сброс неймтегов и теней сущностей/игроков (v1.5.9). */
    public record EntityVisibilityAction(
            String mode, // "hide", "show", "reset"
            boolean nametag,
            boolean shadow,
            boolean bulkAll,
            boolean bulkPlayersOnly,
            @Nullable EntityTarget entityTarget,
            @Nullable Target viewerTarget
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            List<ServerPlayer> viewers = null;
            if (viewerTarget != null && !(viewerTarget instanceof Target.All)) {
                viewers = viewerTarget.select(ctx);
                if (viewers.isEmpty()) return;
            }
            if ("reset".equals(mode)) {
                List<net.minecraft.world.entity.Entity> targets = (bulkAll || entityTarget == null) ? null : entityTarget.select(ctx);
                EntityVisibilityManager.resetVisibility(ctx.server(), targets, nametag, shadow, viewers);
                return;
            }
            boolean hide = "hide".equals(mode);
            if (bulkAll) {
                EntityVisibilityManager.setBulkVisibility(ctx.server(), bulkPlayersOnly, nametag, shadow, hide, viewers);
                return;
            }
            List<net.minecraft.world.entity.Entity> targets = entityTarget != null ? entityTarget.select(ctx) : (ctx.player() != null ? List.of(ctx.player()) : List.of());
            if (!targets.isEmpty()) {
                EntityVisibilityManager.setTargetVisibility(ctx.server(), targets, nametag, shadow, hide, viewers);
            }
        }
    }

    /** Цикл по всем привязкам клавиш/мыши клиента (ванильным, модовым и define keybind): loop [all] keybinds [of|for <player>]: */
    public record LoopKeybinds(Target ownerTarget, List<Action> body) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            ServerPlayer p = ownerTarget == null ? ctx.player() : ownerTarget.first(ctx);
            if (p == null) return;
            List<String> ids = KeybindManager.allIds(p);
            if (ids.isEmpty()) return;
            int depth = ctx.enterLoop();
            String oldVal = ctx.placeholderOrNull("loop-value");
            String oldIdx = ctx.placeholderOrNull("loop-index");
            String oldNum = ctx.placeholderOrNull("loop-number");
            String oldKb = ctx.placeholderOrNull("loop-keybind");
            runSteps(ids, 0, depth, oldVal, oldIdx, oldNum, oldKb, body, ctx);
        }

        private static void restorePh(ExecutionContext ctx, String key, @Nullable String prev) {
            if (prev == null) ctx.clearPlaceholder(key);
            else ctx.setPlaceholder(key, prev);
        }

        private static void runSteps(List<String> ids, int startIdx, int depth,
                                     @Nullable String oldVal, @Nullable String oldIdx, @Nullable String oldNum, @Nullable String oldKb,
                                     List<Action> body, ExecutionContext ctx) {
            boolean suspended = false;
            try {
                for (int idx = startIdx; idx < ids.size(); idx++) {
                    if (ctx.isStopped()) return;
                    String id = ids.get(idx);
                    String nStr = Integer.toString(idx + 1);
                    ctx.setPlaceholder("loop-value", id);
                    ctx.setPlaceholder("loop-value-" + depth, id);
                    ctx.setPlaceholder("loop-keybind", id);
                    ctx.setPlaceholder("loop-index", nStr);
                    ctx.setPlaceholder("loop-number", nStr);
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        int next = idx + 1;
                        ctx.appendContinuation(c -> runSteps(ids, next, depth, oldVal, oldIdx, oldNum, oldKb, body, c));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    restorePh(ctx, "loop-value", oldVal);
                    restorePh(ctx, "loop-index", oldIdx);
                    restorePh(ctx, "loop-number", oldNum);
                    restorePh(ctx, "loop-keybind", oldKb);
                    ctx.exitLoop();
                }
            }
        }
    }

    /** Цикл по вейпоинтам игрока (всем или в радиусе): loop waypoints [of|for <player>] [in radius <R> of <center>]: */
    public record LoopWaypoints(
            Target ownerTarget,
            @Nullable Expression radiusExpr,
            @Nullable Target centerPlayer,
            @Nullable EntityTarget centerEntity,
            @Nullable Expression centerLoc,
            List<Action> body
    ) implements Action {
        @Override
        public void execute(ExecutionContext ctx) {
            ctx.step();
            ServerPlayer p = ownerTarget == null ? ctx.player() : ownerTarget.first(ctx);
            if (p == null) {
                return;
            }
            String dim = p.serverLevel().dimension().location().toString();
            double cx = p.getX(), cy = p.getY(), cz = p.getZ();
            if (centerLoc != null) {
                ScriptLocation loc = Places.tryResolveLocation(centerLoc, ctx);
                if (loc == null) return;
                dim = loc.world();
                cx = loc.x(); cy = loc.y(); cz = loc.z();
            } else if (centerEntity != null) {
                net.minecraft.world.entity.Entity e = centerEntity.first(ctx);
                if (e == null) return;
                dim = e.level().dimension().location().toString();
                cx = e.getX(); cy = e.getY(); cz = e.getZ();
            } else if (centerPlayer != null) {
                ScriptLocation namedLoc = Places.fromNamed(centerPlayer, ctx);
                if (namedLoc != null) {
                    dim = namedLoc.world();
                    cx = namedLoc.x(); cy = namedLoc.y(); cz = namedLoc.z();
                } else {
                    ServerPlayer sp = centerPlayer.first(ctx);
                    if (sp == null) return;
                    dim = sp.serverLevel().dimension().location().toString();
                    cx = sp.getX(); cy = sp.getY(); cz = sp.getZ();
                }
            }
            List<com.scriptcraft.hud.HudOp.Waypoint> list;
            if (radiusExpr != null) {
                Double d = Expression.toNumber(radiusExpr.evaluate(ctx));
                double r = (d != null && Double.isFinite(d) && d >= 0.0) ? d : 0.0;
                list = com.scriptcraft.hud.HudManager.waypointsInRadius(p, dim, cx, cy, cz, r);
            } else {
                list = com.scriptcraft.hud.HudManager.waypointsOf(p);
            }
            if (list.isEmpty()) {
                return;
            }
            int depth = ctx.enterLoop();
            String oldWp = ctx.placeholderOrNull("loop-waypoint");
            String oldVal = ctx.placeholderOrNull("loop-value");
            String oldIdx = ctx.placeholderOrNull("loop-index");
            String oldNum = ctx.placeholderOrNull("loop-number");
            String oldDist = ctx.placeholderOrNull("loop-distance");
            String oldTxt = ctx.placeholderOrNull("loop-text");
            String oldX = ctx.placeholderOrNull("loop-x");
            String oldY = ctx.placeholderOrNull("loop-y");
            String oldZ = ctx.placeholderOrNull("loop-z");
            String oldLoc = ctx.placeholderOrNull("loop-location");
            ScriptLocation oldLoopLoc = ctx.loopBlockLocation();
            String oldLoopBlockId = ctx.loopBlockId();
            runSteps(list, 0, dim, cx, cy, cz, depth, oldWp, oldVal, oldIdx, oldNum, oldDist, oldTxt, oldX, oldY, oldZ, oldLoc, oldLoopLoc, oldLoopBlockId, body, ctx);
        }

        private static void restorePh(ExecutionContext ctx, String key, @Nullable String prev) {
            if (prev == null) ctx.clearPlaceholder(key);
            else ctx.setPlaceholder(key, prev);
        }

        private static void runSteps(List<com.scriptcraft.hud.HudOp.Waypoint> list, int startIdx,
                                     String dim, double cx, double cy, double cz, int depth,
                                     String oldWp, String oldVal, String oldIdx, String oldNum,
                                     String oldDist, String oldTxt, String oldX, String oldY, String oldZ, String oldLoc,
                                     ScriptLocation oldLoopLoc, String oldLoopBlockId, List<Action> body, ExecutionContext ctx) {
            boolean suspended = false;
            try {
                for (int idx = startIdx; idx < list.size(); idx++) {
                    if (ctx.isStopped()) return;
                    var wp = list.get(idx);
                    double dist = Math.round(com.scriptcraft.hud.HudManager.distanceToWaypoint(wp, cx, cy, cz) * 100.0) / 100.0;
                    String wDim = (wp.dimension() == null || wp.dimension().isEmpty()) ? dim : wp.dimension();
                    ScriptLocation wpLoc = new ScriptLocation(wDim, wp.x(), wp.y(), wp.z(), 0f, 0f);
                    ctx.setPlaceholder("loop-waypoint", wp.id());
                    ctx.setPlaceholder("loop-waypoint-" + depth, wp.id());
                    ctx.setPlaceholder("loop-value", wp.id());
                    ctx.setPlaceholder("loop-value-" + depth, wp.id());
                    ctx.setPlaceholder("loop-index", Integer.toString(idx + 1));
                    ctx.setPlaceholder("loop-number", Integer.toString(idx + 1));
                    ctx.setPlaceholder("loop-distance", Expression.toText(dist));
                    ctx.setPlaceholder("loop-text", wp.label());
                    ctx.setPlaceholder("loop-x", Expression.toText(wp.x()));
                    ctx.setPlaceholder("loop-y", Expression.toText(wp.y()));
                    ctx.setPlaceholder("loop-z", Expression.toText(wp.z()));
                    ctx.setPlaceholder("loop-location", wpLoc.toString());
                    ctx.setLoopBlock(wpLoc, oldLoopBlockId);
                    runAll(body, ctx);
                    if (ctx.isWaiting()) {
                        suspended = true;
                        int next = idx + 1;
                        ctx.appendContinuation(c -> runSteps(list, next, dim, cx, cy, cz, depth,
                                oldWp, oldVal, oldIdx, oldNum, oldDist, oldTxt, oldX, oldY, oldZ, oldLoc, oldLoopLoc, oldLoopBlockId, body, c));
                        return;
                    }
                }
            } finally {
                if (!suspended) {
                    restorePh(ctx, "loop-waypoint", oldWp);
                    restorePh(ctx, "loop-value", oldVal);
                    restorePh(ctx, "loop-index", oldIdx);
                    restorePh(ctx, "loop-number", oldNum);
                    restorePh(ctx, "loop-distance", oldDist);
                    restorePh(ctx, "loop-text", oldTxt);
                    restorePh(ctx, "loop-x", oldX);
                    restorePh(ctx, "loop-y", oldY);
                    restorePh(ctx, "loop-z", oldZ);
                    restorePh(ctx, "loop-location", oldLoc);
                    ctx.setLoopBlock(oldLoopLoc, oldLoopBlockId);
                    ctx.exitLoop();
                }
            }
        }
    }
}
