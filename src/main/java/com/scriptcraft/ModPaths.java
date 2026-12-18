package com.scriptcraft;

import com.scriptcraft.script.ScriptPaths;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Единая папка мода в папке игры/сервера:
 * <pre>
 * scriptcraft/
 *   config.toml          настройки (Forge config)
 *   scripts/             *.sc (выключенные: -имя.sc; старые *.sk переименовываются при запуске)
 *   variables/           variables.json + резервные копии variables-ГГГГММДД-ЧЧММСС.json
 *   resources/           assets/&lt;ns&gt;/... (текстуры, модели, lang) и data/&lt;ns&gt;/... (лут, теги, рецепты)
 *   cache/assets/        (клиент) ресурсы, полученные с сервера; подключены скрытым встроенным ресурспаком мода
 *   client-ui.properties (клиент) клавиша журнала и всплывающие уведомления
 * </pre>
 */
public final class ModPaths {
    /** Имя файла конфига относительно папки config/ (Forge разрешает путь от неё). */
    public static final String CONFIG_FILE = "../scriptcraft/config.toml";

    /** Запасной список, если index.txt ещё не сгенерирован в IDE. */
    private static final List<String> FALLBACK_DEFAULTS = List.of(
            "scripts/-menu.sc",
            "scripts/-hud.sc",
            "scripts/-armor.sc",
            "scripts/-features.sc",
            "scripts/-bag.sc",
            "scripts/-snake.sc",
            "scripts/-dino.sc",
            "scripts/-td.sc",
            "scripts/-seabattle.sc",
            "scripts/-gecko.sc",
            "scripts/-skins.sc",
            "scripts/-vehicles_weapons.sc",
            "scripts/-loading_screens.sc",
            "resources/assets/gecko/geo/cyber_guardian.geo.json",
            "resources/assets/gecko/geo/plasma_turret.geo.json",
            "resources/assets/gecko/geo/plasma_rifle.geo.json",
            "resources/assets/gecko/geo/pulse_carbine.geo.json",
            "resources/assets/gecko/geo/cyber_rover.geo.json",
            "resources/assets/gecko/geo/exo_armor.geo.json",
            "resources/assets/gecko/geo/holo_terminal.geo.json",
            "resources/assets/gecko/geo/shoulder_drone.geo.json",
            "resources/assets/gecko/animations/cyber_guardian.animation.json",
            "resources/assets/gecko/animations/plasma_turret.animation.json",
            "resources/assets/gecko/animations/plasma_rifle.animation.json",
            "resources/assets/gecko/animations/pulse_carbine.animation.json",
            "resources/assets/gecko/animations/cyber_rover.animation.json",
            "resources/assets/gecko/animations/exo_armor.animation.json",
            "resources/assets/gecko/animations/holo_terminal.animation.json",
            "resources/assets/gecko/animations/shoulder_drone.animation.json",
            "resources/assets/gecko/textures/entity/cyber_guardian.png",
            "resources/assets/gecko/textures/entity/cyber_guardian_glowmask.png",
            "resources/assets/gecko/textures/entity/cyber_rover.png",
            "resources/assets/gecko/textures/entity/cyber_rover_glowmask.png",
            "resources/assets/gecko/textures/entity/plasma_turret.png",
            "resources/assets/gecko/textures/entity/plasma_turret_glowmask.png",
            "resources/assets/gecko/textures/entity/shoulder_drone.png",
            "resources/assets/gecko/textures/entity/shoulder_drone_glowmask.png",
            "resources/assets/gecko/textures/item/plasma_rifle.png",
            "resources/assets/gecko/textures/item/plasma_rifle_glowmask.png",
            "resources/assets/gecko/textures/item/pulse_carbine.png",
            "resources/assets/gecko/textures/item/pulse_carbine_glowmask.png",
            "resources/assets/gecko/textures/armor/exo_armor.png",
            "resources/assets/gecko/textures/armor/exo_armor_glowmask.png",
            "resources/assets/gecko/textures/block/holo_terminal.png",
            "resources/assets/gecko/textures/block/holo_terminal_glowmask.png",
            "resources/assets/gecko/textures/skins/commander.png",
            "resources/assets/gecko/textures/skins/commander_glow.png",
            "resources/assets/gecko/textures/skins/phantom_agent.png",
            "resources/assets/gecko/textures/skins/tac_vest_layer.png",
            "resources/assets/gecko/textures/capes/scriptcraft_cape.png",
            "resources/assets/gecko/player_animation/npc_salute.json",
            "resources/assets/gecko/player_animation/npc_wave.json",
            "resources/assets/gecko/player_animation/carbine_aim.json",
            "resources/assets/gecko/player_animation/carbine_fire.json",
            "resources/assets/gecko/player_animation/carbine_reload.json",
            "resources/assets/gecko/sounds/plasma_shot.ogg",
            "resources/assets/gecko/sounds/terminal_boot.ogg",
            "resources/assets/example/textures/gui/menu_banner.png",
            "resources/assets/example/textures/gui/bar_frame.png",
            "resources/assets/example/textures/gui/bar_fill_hp.png",
            "resources/assets/example/textures/gui/bar_fill_food.png",
            "resources/assets/example/textures/gui/coin.png");

    private ModPaths() {
    }

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("scriptcraft");
    }

    public static Path scripts() {
        return root().resolve("scripts");
    }

    public static Path variables() {
        return root().resolve("variables");
    }

    public static Path resources() {
        return root().resolve("resources");
    }

    public static Path history() {
        return root().resolve("history");
    }

    /** Активный ключ кэша текущего сервера на клиенте (null на сервере / в главном меню). */
    private static volatile String activeClientCacheKey = null;

    public static Path cacheRoot() {
        return root().resolve("cache");
    }

    @org.jetbrains.annotations.Nullable
    public static String activeClientCacheKey() {
        return activeClientCacheKey;
    }

    /**
     * Переключает активную подпапку клиентского кэша (scriptcraft/cache/servers/&lt;key&gt;/),
     * чтобы ресурсы разных серверов и одиночной игры никогда не затирали друг друга.
     */
    public static void setActiveClientCacheKey(@org.jetbrains.annotations.Nullable String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            activeClientCacheKey = null;
            return;
        }
        String clean = sanitizeServerKey(rawKey);
        activeClientCacheKey = clean.isEmpty() ? null : clean;
    }

    public static String sanitizeServerKey(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(java.util.Locale.ROOT);
        if (s.endsWith(":25565")) {
            s = s.substring(0, s.length() - 6);
        }
        StringBuilder sb = new StringBuilder(Math.min(80, s.length()));
        boolean prevUnderscore = false;
        for (int i = 0; i < s.length() && sb.length() < 80; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '_';
            if (ok) {
                sb.append(c);
                prevUnderscore = (c == '_');
            } else if (!prevUnderscore && sb.length() > 0) {
                sb.append('_');
                prevUnderscore = true;
            }
        }
        String out = sb.toString();
        while (out.startsWith(".") || out.startsWith("_")) out = out.substring(1);
        while (out.endsWith(".") || out.endsWith("_")) out = out.substring(0, out.length() - 1);
        if (out.isEmpty() || out.contains("..")) {
            return "default";
        }
        return out;
    }

    public static Path cache() {
        String key = activeClientCacheKey;
        return key == null ? cacheRoot() : cacheRoot().resolve("servers").resolve(key);
    }

    /** Клиентский кэш ресурсов сервера: cache/[servers/<id>/]assets/<ns>/... */
    public static Path cacheAssets() {
        return cache().resolve("assets");
    }

    /**
     * Создаёт структуру папок. Вызывается первым делом в конструкторе мода (до регистрации конфига).
     * 1) Если есть старая папка <игра>/scripts (прежние версии мода), а новой ещё нет — переносим её.
     * 2) Если папки scripts нет совсем — копируем все примеры скриптов из jar в выключенном виде (-имя.sc).
     * 3) Если папки resources нет — копируем все примеры ресурсов из jar.
     */
    public static void ensureLayout() {
        try {
            Files.createDirectories(root());
            Files.createDirectories(variables());
            Files.createDirectories(cacheAssets());

            Path oldScripts = FMLPaths.GAMEDIR.get().resolve("scripts");
            if (!Files.exists(scripts()) && Files.isDirectory(oldScripts)) {
                migrateOldScripts(oldScripts);
            }
            Path stamp = root().resolve(".bundled_version");
            String curVer = "1.4.7";
            String prevVer = Files.isRegularFile(stamp) ? Files.readString(stamp, StandardCharsets.UTF_8).strip() : "";
            boolean upgraded = !curVer.equals(prevVer);

            // Only the disabled armor example was added since the previous bundle.
            boolean armorOnly = "1.4.0".equals(prevVer);
            if (armorOnly && Files.exists(scripts())) {
                copyDefaults("scripts/-armor.sc");
            } else if (!Files.exists(scripts()) || upgraded) {
                Files.createDirectories(scripts());
                copyDefaults("scripts/");
            }
            if (!Files.exists(resources()) || (upgraded && !armorOnly)) {
                Files.createDirectories(resources());
                copyDefaults("resources/");
            }
            if (upgraded) {
                Files.writeString(stamp, curVer, StandardCharsets.UTF_8);
            }
            ScriptPaths.migrateLegacyExtension();
        } catch (IOException e) {
            ScriptCraft.LOGGER.error("[ScriptCraft] Не удалось создать папку {}", root(), e);
        }
    }

    /** Переносит старую папку scripts/ в scriptcraft/scripts/ (перемещение, а если не вышло — копирование). */
    private static void migrateOldScripts(Path oldScripts) throws IOException {
        try {
            Files.move(oldScripts, scripts());
            ScriptCraft.LOGGER.info("[ScriptCraft] Старая папка {} перенесена в {}", oldScripts, scripts());
        } catch (IOException moveFailed) {
            try (Stream<Path> walk = Files.walk(oldScripts)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    Path target = scripts().resolve(oldScripts.relativize(p).toString());
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(target);
                    } else {
                        Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            ScriptCraft.LOGGER.warn("[ScriptCraft] Папка {} скопирована в {}. Старую папку можно удалить вручную.", oldScripts, scripts());
        }
    }

    private static List<String> defaultFiles() {
        try (InputStream in = ModPaths.class.getResourceAsStream("/scriptcraft_defaults/index.txt")) {
            if (in != null) {
                List<String> list = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String trimmed = line.strip();
                        if (!trimmed.isEmpty()) {
                            list.add(trimmed);
                        }
                    }
                }
                if (!list.isEmpty()) {
                    return list;
                }
            }
        } catch (IOException ignored) {
        }
        return FALLBACK_DEFAULTS;
    }

    private static void copyDefaults(String prefix) throws IOException {
        for (String rel : defaultFiles()) {
            if (!rel.startsWith(prefix)) {
                continue;
            }
            Path target = root().resolve(rel);
            if (prefix.startsWith("scripts/")) {
                String fname = target.getFileName().toString();
                String disabledName = fname.startsWith("-") ? fname : "-" + fname;
                String enabledName = fname.startsWith("-") ? fname.substring(1) : fname;
                Path disabledPath = target.resolveSibling(disabledName);
                Path enabledPath = target.resolveSibling(enabledName);
                if (Files.exists(disabledPath) || Files.exists(enabledPath)) {
                    continue;
                }
                target = disabledPath;
            } else if (Files.exists(target)) {
                continue;
            }
            try (InputStream in = ModPaths.class.getResourceAsStream("/scriptcraft_defaults/" + rel)) {
                if (in != null) {
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target);
                }
            }
        }
        ScriptCraft.LOGGER.info("[ScriptCraft] Созданы примеры в {}", root().resolve(prefix));
    }
}
