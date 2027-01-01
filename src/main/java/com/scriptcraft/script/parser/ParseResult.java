package com.scriptcraft.script.parser;

import com.scriptcraft.script.runtime.ScriptEvent;

import java.util.List;
import java.util.Map;

/** Итог разбора всех файлов. */
public record ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                          Map<String, CommandDefinition> commands,
                          List<BlockDefinition> blocks,
                          List<ItemDefinition> items,
                          Map<String, EntityDefinition> entities,
                          Map<String, TabDefinition> tabs,
                          Map<String, SkinDefinition> skins,
                          List<RecipeDefinition> recipes,
                          List<RegionDefinition> regions,
                          List<LootTableDefinition> loots,
                          List<ParticleDefinition> particles,
                          Map<String, AttributeDefinition> attributes,
                          List<PatrolDefinition> patrols,
                          List<AiProfileDefinition> aiProfiles,
                          Map<String, KeybindDefinition> keybinds,
                          List<PeriodHandler> periods,
                          Map<String, FunctionDefinition> functions,
                          List<String> errors) {
    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       Map<String, EntityDefinition> entities,
                       Map<String, TabDefinition> tabs,
                       Map<String, SkinDefinition> skins,
                       List<RecipeDefinition> recipes,
                       List<RegionDefinition> regions,
                       List<LootTableDefinition> loots,
                       List<ParticleDefinition> particles,
                       Map<String, AttributeDefinition> attributes,
                       List<PatrolDefinition> patrols,
                       List<AiProfileDefinition> aiProfiles,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, entities, tabs, skins, recipes,
                regions, loots, particles, attributes, patrols, aiProfiles, Map.of(), periods, functions, errors);
    }
    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       Map<String, EntityDefinition> entities,
                       Map<String, TabDefinition> tabs,
                       Map<String, SkinDefinition> skins,
                       List<RecipeDefinition> recipes,
                       List<RegionDefinition> regions,
                       List<LootTableDefinition> loots,
                       List<ParticleDefinition> particles,
                       Map<String, AttributeDefinition> attributes,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, entities, tabs, skins, recipes,
                regions, loots, particles, attributes, List.of(), List.of(), periods, functions, errors);
    }
    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       Map<String, EntityDefinition> entities,
                       Map<String, TabDefinition> tabs,
                       Map<String, SkinDefinition> skins,
                       List<RecipeDefinition> recipes,
                       List<RegionDefinition> regions,
                       List<LootTableDefinition> loots,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, entities, tabs, skins, recipes,
                regions, loots, List.of(), Map.of(), periods, functions, errors);
    }
    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       Map<String, EntityDefinition> entities,
                       Map<String, TabDefinition> tabs,
                       Map<String, SkinDefinition> skins,
                       List<RecipeDefinition> recipes,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, entities, tabs, skins, recipes,
                List.of(), List.of(), periods, functions, errors);
    }
    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       Map<String, EntityDefinition> entities,
                       Map<String, TabDefinition> tabs,
                       Map<String, SkinDefinition> skins,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, entities, tabs, skins, List.of(), periods, functions, errors);
    }

    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       Map<String, EntityDefinition> entities,
                       Map<String, TabDefinition> tabs,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, entities, tabs, Map.of(), List.of(), periods, functions, errors);
    }

    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       Map<String, EntityDefinition> entities,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, entities, Map.of(), Map.of(), List.of(), periods, functions, errors);
    }

    public ParseResult(Map<ScriptEvent, List<EventHandler>> events,
                       Map<String, CommandDefinition> commands,
                       List<BlockDefinition> blocks,
                       List<ItemDefinition> items,
                       List<PeriodHandler> periods,
                       Map<String, FunctionDefinition> functions,
                       List<String> errors) {
        this(events, commands, blocks, items, Map.of(), Map.of(), Map.of(), List.of(), periods, functions, errors);
    }
}
