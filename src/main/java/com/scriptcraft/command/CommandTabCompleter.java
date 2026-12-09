package com.scriptcraft.command;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.engine.ScriptProgram;
import com.scriptcraft.script.parser.ArgSpec;
import com.scriptcraft.script.parser.CommandDefinition;
import com.scriptcraft.script.runtime.Action;
import com.scriptcraft.script.runtime.Actions;
import com.scriptcraft.script.runtime.ArgType;
import com.scriptcraft.script.runtime.Condition;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.OfflinePlayers;
import com.scriptcraft.script.runtime.ScriptEvent;
import com.scriptcraft.script.runtime.Target;
import com.scriptcraft.script.variables.VariableStore;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Единый движок Tab-автодополнения команд ScriptCraft:
 * 1) Автоматические подсказки по типам аргументов ({@code <player>}, {@code <offline player>}, {@code <item>}, {@code <world>}, {@code <boolean>}).
 * 2) Интеллектуальный анализ тела команды при {@code auto tab complete: true} (условия {@code if arg-N is ...}, списки {@code {list::*} contains arg-N}, учёт прав игрока и уже введённых предыдущих аргументов).
 * 3) Пользовательское событие {@code on tab complete [of /cmd]:} с эффектами {@code set/add/remove/clear tab completions [for position N]}.
 */
public final class CommandTabCompleter {
    private CommandTabCompleter() {
    }

    public record InputSlice(String typedCommand, List<String> args, int position, int wordStartOffset, String currentPrefix) {
    }

    /** Разбирает введённую строку чата (например "/td arena join тес") на позицию текущего аргумента и его смещение. */
    @Nullable
    public static InputSlice sliceInput(String input, String fallbackCmd) {
        if (input == null) {
            return null;
        }
        int len = input.length();
        int cur = 0;
        if (cur < len && input.charAt(cur) == '/') {
            cur++;
        }
        int cmdStart = cur;
        while (cur < len && !Character.isWhitespace(input.charAt(cur))) {
            cur++;
        }
        String typedCmd = cur > cmdStart ? input.substring(cmdStart, cur) : fallbackCmd;
        if (cur >= len) {
            // Курсор ещё на самом имени команды без пробела
            return null;
        }
        // Пропускаем пробел(ы) после имени команды
        while (cur < len && input.charAt(cur) == ' ') {
            cur++;
        }
        List<String> args = new ArrayList<>();
        int wordStart = cur;
        int i = cur;
        boolean inQuotes = false;
        StringBuilder tok = new StringBuilder();
        while (i < len) {
            char c = input.charAt(i);
            if (c == '"' && (i == 0 || input.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
                i++;
                continue;
            }
            if (!inQuotes && c == ' ') {
                args.add(tok.toString());
                tok.setLength(0);
                while (i < len && input.charAt(i) == ' ') {
                    i++;
                }
                wordStart = i;
                continue;
            }
            tok.append(c);
            i++;
        }
        args.add(tok.toString());
        int pos = Math.max(1, args.size());
        String prefix = args.get(args.size() - 1);
        return new InputSlice(typedCmd, args, pos, wordStart, prefix);
    }

    /** Разбивает сырую строку аргументов команды без `<типов>` на токены для arg-1, arg-2, ... */
    public static List<Object> splitRawArgs(@Nullable String rawArgs) {
        if (rawArgs == null || rawArgs.isBlank()) {
            return List.of();
        }
        List<Object> out = new ArrayList<>();
        boolean inQuotes = false;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < rawArgs.length(); i++) {
            char c = rawArgs.charAt(i);
            if (c == '"' && (i == 0 || rawArgs.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
                continue;
            }
            if (!inQuotes && Character.isWhitespace(c)) {
                if (!cur.isEmpty()) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                continue;
            }
            cur.append(c);
        }
        if (!cur.isEmpty()) {
            out.add(cur.toString());
        }
        return out;
    }

    public static CompletableFuture<Suggestions> suggest(String registeredName,
                                                         CommandContext<CommandSourceStack> cmdCtx,
                                                         SuggestionsBuilder builder) {
        CommandSourceStack source = cmdCtx.getSource();
        MinecraftServer server = source.getServer();
        if (server == null) {
            return Suggestions.empty();
        }
        ScriptProgram program = ScriptLoader.getProgram();
        CommandDefinition def = program.command(registeredName);
        if (def != null && !ScriptLoader.commandAllowed(registeredName, source)) {
            return Suggestions.empty();
        }

        InputSlice slice = sliceInput(builder.getInput(), registeredName);
        if (slice == null) {
            return Suggestions.empty();
        }

        int pos = slice.position();
        List<String> typedArgs = slice.args();
        ServerPlayer player = source.getEntity() instanceof ServerPlayer sp ? sp : null;

        // 1. Формируем ExecutionContext с arg-1..N, %command%, %position%, %args%
        ExecutionContext ctx = new ExecutionContext(server, player, source);
        List<ArgType> argTypes = new ArrayList<>();
        List<Object> argVals = new ArrayList<>();
        populateContextArgs(def, typedArgs, argTypes, argVals);
        ctx.setCommandArguments(argTypes, argVals);
        String actualCmd = slice.typedCommand().isEmpty() ? registeredName : slice.typedCommand();
        ctx.setPlaceholder("command", actualCmd);
        ctx.setPlaceholder("root_command", def != null ? def.name() : registeredName);

        // 2. Автоматические варианты (типы + умный AST-анализ при auto tab complete: true)
        Set<String> candidates = new LinkedHashSet<>();
        if (def != null && !Boolean.FALSE.equals(def.autoTabComplete())) {
            collectDeclaredSpecSuggestions(def, server, pos, typedArgs, slice.currentPrefix(), candidates);
            if (Boolean.TRUE.equals(def.autoTabComplete())) {
                int logicalArgIdx = logicalArgIndexForPosition(def, pos);
                if (logicalArgIdx >= 1) {
                    inferFromActions(def.actions(), ctx, server, logicalArgIdx, slice.currentPrefix(), candidates);
                }
            }
        }

        // 3. Пользовательские обработчики "on tab complete:" и "on tab complete of /cmd:"
        if (!program.eventHandlers(ScriptEvent.TAB_COMPLETE).isEmpty()) {
            ctx.initTabComplete(pos, new ArrayList<>(candidates));
            try {
                program.fireEvent(ScriptEvent.TAB_COMPLETE, ctx);
                candidates.clear();
                candidates.addAll(ctx.tabCompletionsForCurrentPosition());
            } catch (RuntimeException e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка в 'on tab complete' (/{}): {}", actualCmd, e.getMessage());
            }
        }

        if (candidates.isEmpty()) {
            return Suggestions.empty();
        }

        SuggestionsBuilder sub = builder.createOffset(slice.wordStartOffset());
        String lowPrefix = slice.currentPrefix().toLowerCase(Locale.ROOT);
        for (String cand : candidates) {
            if (cand == null || cand.isEmpty()) {
                continue;
            }
            if (lowPrefix.isEmpty() || cand.toLowerCase(Locale.ROOT).startsWith(lowPrefix)
                    || (cand.startsWith("minecraft:") && cand.substring(10).toLowerCase(Locale.ROOT).startsWith(lowPrefix))) {
                sub.suggest(cand);
            }
        }
        return sub.buildFuture();
    }

    private static void populateContextArgs(@Nullable CommandDefinition def, List<String> typedWords,
                                            List<ArgType> outTypes, List<Object> outValues) {
        if (def == null || def.arguments().isEmpty()) {
            for (String w : typedWords) {
                outTypes.add(ArgType.TEXT);
                outValues.add(w);
            }
            return;
        }
        List<ArgSpec> specs = def.arguments();
        for (int i = 0; i < typedWords.size(); i++) {
            if (i < specs.size()) {
                ArgSpec spec = specs.get(i);
                if (spec.isLiteral()) {
                    continue;
                }
                outTypes.add(spec.type());
                outValues.add(typedWords.get(i));
            } else {
                outTypes.add(ArgType.TEXT);
                outValues.add(typedWords.get(i));
            }
        }
    }

    private static int logicalArgIndexForPosition(CommandDefinition def, int wordPos) {
        List<ArgSpec> specs = def.arguments();
        if (specs.isEmpty()) {
            return wordPos;
        }
        int nonLiteralCount = 0;
        for (int i = 0; i < wordPos; i++) {
            if (i < specs.size()) {
                ArgSpec spec = specs.get(i);
                if (spec.isLiteral()) {
                    if (i == wordPos - 1) {
                        return -1; // На этой позиции стоит фиксированное слово-подкоманда
                    }
                    continue;
                }
                nonLiteralCount++;
            } else {
                nonLiteralCount++;
            }
        }
        return nonLiteralCount;
    }

    private static void collectDeclaredSpecSuggestions(CommandDefinition def, MinecraftServer server,
                                                       int wordPos, List<String> typedWords,
                                                       String prefix, Set<String> out) {
        List<ArgSpec> specs = def.arguments();
        if (specs.isEmpty() || wordPos < 1 || wordPos > specs.size()) {
            return;
        }
        // Если раньше стояли литералы, убеждаемся, что игрок ввёл подходящую ветку
        for (int i = 0; i < wordPos - 1 && i < specs.size(); i++) {
            ArgSpec prev = specs.get(i);
            if (prev.isLiteral() && i < typedWords.size()
                    && !prev.literal().equalsIgnoreCase(typedWords.get(i))) {
                return;
            }
        }
        ArgSpec spec = specs.get(wordPos - 1);
        if (spec.isLiteral()) {
            out.add(spec.literal());
            return;
        }
        if (spec.type() != null) {
            collectTypeSuggestions(spec.type(), server, prefix, out);
        }
    }

    private static void collectTypeSuggestions(ArgType type, MinecraftServer server, String prefix, Set<String> out) {
        switch (type) {
            case PLAYER -> {
                for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                    out.add(sp.getGameProfile().getName());
                }
            }
            case OFFLINE -> out.addAll(OfflinePlayers.allKnownNames(server));
            case BOOLEAN -> {
                out.add("true");
                out.add("false");
            }
            case DATE -> {
                out.add("today");
                out.add("tomorrow");
                out.add("yesterday");
                out.add(LocalDate.now().toString());
            }
            case TIMESPAN -> {
                out.add("30s");
                out.add("5m");
                out.add("1h");
                out.add("1d");
            }
            case WORLD -> {
                out.add("overworld");
                out.add("the_nether");
                out.add("the_end");
                for (ServerLevel lvl : server.getAllLevels()) {
                    out.add(lvl.dimension().location().toString());
                }
            }
            case ITEM -> collectItemSuggestions(prefix, out);
            default -> {
            }
        }
    }

    private static void collectItemSuggestions(String prefix, Set<String> out) {
        out.addAll(Bindings.current().allIds());
        String low = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        int limit = 80;
        int added = 0;
        for (ResourceLocation key : ForgeRegistries.ITEMS.getKeys()) {
            String full = key.toString();
            String shortPath = "minecraft".equals(key.getNamespace()) ? key.getPath() : full;
            if (low.isEmpty() || shortPath.startsWith(low) || full.startsWith(low)) {
                out.add(low.contains(":") ? full : shortPath);
                if (++added >= limit) {
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ AST Auto-Inference

    private static void inferFromActions(List<Action> actions, ExecutionContext ctx, MinecraftServer server,
                                         int targetArg, String prefix, Set<String> out) {
        for (Action act : actions) {
            Action raw = Action.unwrap(act);
            if (raw instanceof Actions.If ifAct) {
                extractFromCondition(ifAct.condition(), ctx, server, targetArg, prefix, out);
                if (dependsOnlyOnKnownContext(ifAct.condition(), targetArg)) {
                    boolean passed = safeTest(ifAct.condition(), ctx);
                    if (passed) {
                        inferFromActions(ifAct.then(), ctx, server, targetArg, prefix, out);
                        if (endsWithStop(ifAct.then())) {
                            return;
                        }
                    } else {
                        inferFromActions(ifAct.otherwise(), ctx, server, targetArg, prefix, out);
                        if (endsWithStop(ifAct.otherwise())) {
                            return;
                        }
                    }
                } else {
                    inferFromActions(ifAct.then(), ctx, server, targetArg, prefix, out);
                    inferFromActions(ifAct.otherwise(), ctx, server, targetArg, prefix, out);
                }
            } else if (raw instanceof Actions.SetVariable sv) {
                extractFromExpression(sv.value(), server, targetArg, prefix, out);
            } else if (raw instanceof Actions.Chance ch) {
                inferFromActions(ch.body(), ctx, server, targetArg, prefix, out);
            }
        }
    }

    private static boolean safeTest(Condition cond, ExecutionContext ctx) {
        try {
            return cond.test(ctx);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean endsWithStop(List<Action> branch) {
        if (branch.isEmpty()) {
            return false;
        }
        return Action.unwrap(branch.get(branch.size() - 1)) instanceof Actions.Stop;
    }

    /** Проверяет, опирается ли условие только на уже введённые аргументы (< targetArg) или права/состояние игрока. */
    private static boolean dependsOnlyOnKnownContext(Condition cond, int targetArg) {
        if (cond instanceof Condition.And a) {
            return dependsOnlyOnKnownContext(a.left(), targetArg) && dependsOnlyOnKnownContext(a.right(), targetArg);
        }
        if (cond instanceof Condition.Or o) {
            return dependsOnlyOnKnownContext(o.left(), targetArg) && dependsOnlyOnKnownContext(o.right(), targetArg);
        }
        if (cond instanceof Condition.Permission || cond instanceof Condition.State
                || cond instanceof Condition.GameModeIs || cond instanceof Condition.InWorld
                || cond instanceof Condition.InGroup) {
            return true;
        }
        if (cond instanceof Condition.IsSet is) {
            int idx = argIndexOf(is.value());
            return idx > 0 && idx < targetArg;
        }
        if (cond instanceof Condition.Compare cmp) {
            int l = argIndexOf(cmp.left());
            int r = argIndexOf(cmp.right());
            if (l == targetArg || r == targetArg || l > targetArg || r > targetArg) {
                return false;
            }
            return l > 0 || r > 0;
        }
        return false;
    }

    private static void extractFromCondition(Condition cond, ExecutionContext ctx, MinecraftServer server,
                                             int targetArg, String prefix, Set<String> out) {
        if (cond instanceof Condition.And a) {
            extractFromCondition(a.left(), ctx, server, targetArg, prefix, out);
            extractFromCondition(a.right(), ctx, server, targetArg, prefix, out);
            return;
        }
        if (cond instanceof Condition.Or o) {
            extractFromCondition(o.left(), ctx, server, targetArg, prefix, out);
            extractFromCondition(o.right(), ctx, server, targetArg, prefix, out);
            return;
        }
        if (cond instanceof Condition.Compare cmp) {
            extractFromExpression(cmp.left(), server, targetArg, prefix, out);
            extractFromExpression(cmp.right(), server, targetArg, prefix, out);
            if (cmp.op().equals("is") || cmp.op().equals("is not")) {
                if (argIndexOf(cmp.left()) == targetArg && argIndexOf(cmp.right()) <= 0) {
                    addEvaluatedCandidate(cmp.right(), ctx, out);
                } else if (argIndexOf(cmp.right()) == targetArg && argIndexOf(cmp.left()) <= 0) {
                    addEvaluatedCandidate(cmp.left(), ctx, out);
                }
            }
            return;
        }
        if (cond instanceof Condition.IsSet is) {
            extractFromExpression(is.value(), server, targetArg, prefix, out);
            return;
        }
        if (cond instanceof Condition.ListContains lc) {
            if (argIndexOf(lc.needle()) == targetArg) {
                String resolved = ctx.variableName(lc.rawPattern());
                String listPrefix = resolved.endsWith("::*") ? resolved.substring(0, resolved.length() - 3) : resolved;
                for (var entry : VariableStore.children(listPrefix)) {
                    if (entry.getValue() != null) {
                        String s = Expression.toText(entry.getValue());
                        if (!s.isEmpty() && !s.equals("<none>")) {
                            out.add(s);
                        }
                    }
                }
            }
            return;
        }
        if (cond instanceof Condition.ListHasKey lk) {
            if (argIndexOf(lk.key()) == targetArg) {
                String resolved = ctx.variableName(lk.rawPattern());
                String listPrefix = resolved.endsWith("::*") ? resolved.substring(0, resolved.length() - 3) : resolved;
                for (var entry : VariableStore.children(listPrefix)) {
                    if (!entry.getKey().isEmpty()) {
                        out.add(entry.getKey());
                    }
                }
            }
            return;
        }
        if (cond instanceof Condition.Online onl && onl.target() instanceof Target.Named named) {
            extractFromExpression(named.name(), server, targetArg, prefix, out);
            if (argIndexOf(named.name()) == targetArg) {
                if (onl.wantOnline()) {
                    collectTypeSuggestions(ArgType.PLAYER, server, prefix, out);
                } else {
                    collectTypeSuggestions(ArgType.OFFLINE, server, prefix, out);
                }
            }
        }
    }

    private static void extractFromExpression(Expression expr, MinecraftServer server,
                                              int targetArg, String prefix, Set<String> out) {
        if (expr instanceof Expression.ParsedAs pa && argIndexOf(pa.source()) == targetArg) {
            switch (pa.kind()) {
                case "player" -> collectTypeSuggestions(ArgType.PLAYER, server, prefix, out);
                case "offline_player" -> collectTypeSuggestions(ArgType.OFFLINE, server, prefix, out);
                case "boolean" -> collectTypeSuggestions(ArgType.BOOLEAN, server, prefix, out);
                case "world" -> collectTypeSuggestions(ArgType.WORLD, server, prefix, out);
                case "item" -> collectTypeSuggestions(ArgType.ITEM, server, prefix, out);
            }
        }
    }

    private static void addEvaluatedCandidate(Expression expr, ExecutionContext ctx, Set<String> out) {
        try {
            Object val = expr.evaluate(ctx);
            if (val != null) {
                String s = Expression.toText(val);
                if (!s.isEmpty() && !s.equals("<none>")) {
                    out.add(s);
                }
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static int argIndexOf(Expression expr) {
        if (expr instanceof Expression.Arg arg && arg.index() > 0) {
            return arg.index();
        }
        if (expr instanceof Expression.ParsedAs pa) {
            return argIndexOf(pa.source());
        }
        return -1;
    }
}
