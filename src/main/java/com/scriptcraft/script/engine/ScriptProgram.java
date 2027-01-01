package com.scriptcraft.script.engine;

import com.scriptcraft.script.parser.BlockDefinition;
import com.scriptcraft.script.parser.CommandDefinition;
import com.scriptcraft.script.parser.ItemDefinition;
import org.jetbrains.annotations.Nullable;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.ScriptEvent;

import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Результат компиляции всех скриптов: обработчики событий, команды и объявления блоков/предметов. */
public interface ScriptProgram {
    /** Блоки, объявленные через "define block". Используются ТОЛЬКО при запуске (реестры потом заморожены). */
    List<BlockDefinition> blocks();

    /** Предметы, объявленные через "define item" / "define armor". */
    List<ItemDefinition> items();

    /** Кастомные 3D-сущности из "define entity" (доступны сразу при /sc reload без лимита слотов!). */
    java.util.Map<String, com.scriptcraft.script.parser.EntityDefinition> entities();

    /** Кастомные вкладки творческого режима ("define tab" / "tab <id>"). */
    default java.util.Map<String, com.scriptcraft.script.parser.TabDefinition> tabs() {
        return java.util.Map.of();
    }

    /** Пресеты скинов из "define skin <id>:". */
    default java.util.Map<String, com.scriptcraft.script.parser.SkinDefinition> skins() {
        return java.util.Map.of();
    }

    /** Кастомные рецепты крафта/переплавки/камнереза из "define recipe <id>:" (горячая перезагрузка по /sc reload). */
    default java.util.List<com.scriptcraft.script.parser.RecipeDefinition> recipes() {
        return java.util.List.of();
    }

    /** 3D-зоны / регионы из "define region <id>:" (v1.4.3). */
    default java.util.List<com.scriptcraft.script.parser.RegionDefinition> regions() {
        return java.util.List.of();
    }

    /** Таблицы лута из "define loot <id>:" (v1.4.3). */
    default java.util.List<com.scriptcraft.script.parser.LootTableDefinition> loots() {
        return java.util.List.of();
    }

    /** Server-side numeric attributes by ID. */
    default java.util.Map<String, com.scriptcraft.script.parser.AttributeDefinition> attributes() {
        return java.util.Map.of();
    }

    /** Кастомные частицы / VFX-эмиттеры из "define particle <id>:" (v1.4.4). */
    default java.util.Map<String, com.scriptcraft.script.parser.ParticleDefinition> particles() {
        return java.util.Map.of();
    }

    /** Маршруты патрулирования из "define patrol <id>:". */
    default java.util.List<com.scriptcraft.script.parser.PatrolDefinition> patrols() {
        return java.util.List.of();
    }

    /** Профили поведения ИИ из "define ai <id>:". */
    default java.util.List<com.scriptcraft.script.parser.AiProfileDefinition> aiProfiles() {
        return java.util.List.of();
    }

    /** Пользовательские привязки клавиш / мыши из "define keybind <id>:" (v1.5.8). */
    default java.util.Map<String, com.scriptcraft.script.parser.KeybindDefinition> keybinds() {
        return java.util.Map.of();
    }

    @Nullable
    default com.scriptcraft.script.parser.ParticleDefinition particle(String id) {
        if (id == null || id.isBlank()) return null;
        String clean = id.strip();
        if (clean.length() >= 2 && ((clean.startsWith("\"") && clean.endsWith("\""))
                || (clean.startsWith("'") && clean.endsWith("'")))) {
            clean = clean.substring(1, clean.length() - 1).strip();
        }
        clean = clean.toLowerCase(java.util.Locale.ROOT);
        if (clean.isEmpty()) return null;
        var direct = particles().get(clean);
        if (direct != null) return direct;
        if (!clean.contains(":")) {
            var sc = particles().get("scriptcraft:" + clean);
            if (sc != null) return sc;
            String suffix = ":" + clean;
            for (var entry : particles().entrySet()) {
                if (entry.getKey().endsWith(suffix)) return entry.getValue();
            }
        }
        return null;
    }

    @Nullable
    default com.scriptcraft.script.parser.SkinDefinition skin(String id) {
        if (id == null || id.isBlank()) return null;
        String clean = id.strip().toLowerCase(java.util.Locale.ROOT);
        var direct = skins().get(clean);
        if (direct != null) return direct;
        if (!clean.contains(":")) {
            var sc = skins().get("scriptcraft:" + clean);
            if (sc != null) return sc;
            String suffix = ":" + clean;
            for (var entry : skins().entrySet()) {
                if (entry.getKey().endsWith(suffix)) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    @Nullable
    default com.scriptcraft.script.parser.EntityDefinition entity(String id) {
        if (id == null || id.isBlank()) return null;
        String clean = id.strip().toLowerCase(java.util.Locale.ROOT);
        var direct = entities().get(clean);
        if (direct != null) return direct;
        if (!clean.contains(":")) {
            var sc = entities().get("scriptcraft:" + clean);
            if (sc != null) return sc;
            String suffix = ":" + clean;
            for (var entry : entities().entrySet()) {
                if (entry.getKey().endsWith(suffix)) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    /** Имена команд из скриптов (без косой черты). */
    Set<String> commandNames();

    /** Уровень прав для команды (0 — все игроки, 2 — операторы) или -1, если такой команды нет. */
    int commandPermission(String name);

    /** Команда или её псевдоним. null — в текущих скриптах такой команды нет. */
    @Nullable
    CommandDefinition command(String name);

    /** Выполняет все обработчики события игрока (join/quit) с этим контекстом. */
    void fireEvent(ScriptEvent event, ExecutionContext ctx);

    /** Обработчики события, как их разобрал парсер (для синхронизации клавиш и меню на клиент). */
    java.util.List<com.scriptcraft.script.parser.EventHandler> eventHandlers(ScriptEvent event);

    /**
     * События самого скрипта (load/unload) — только у файлов, прошедших {@code files}.
     * Обычный обработчик выполняется один раз без игрока, обработчик из "on join or load:" — для каждого
     * игрока онлайн. Ошибка одного обработчика пишется в лог и не мешает остальным.
     */
    void fireScriptEvent(ScriptEvent event, Predicate<String> files, MinecraftServer server);

    /**
     * После перезагрузки скрипта заново выполняет его HUD из {@code on load} и {@code on join}
     * для каждого игрока онлайн: группы, полосы и спрятанные ванильные части.
     */
    void replayHud(Predicate<String> files, MinecraftServer server);

    /** Выполняет команду. Возвращает false, если команды больше нет в скриптах. */
    boolean runCommand(String name, ExecutionContext ctx);

    /** Вызов function. Бросает ScriptRuntimeException, если функции нет или аргументы не сходятся. */
    void callFunction(String name, java.util.List<Object> args, ExecutionContext ctx);

    /** Периодические блоки "every N seconds:" — раз в период, без игрока в контексте. */
    void tickEvery(MinecraftServer server);
}
