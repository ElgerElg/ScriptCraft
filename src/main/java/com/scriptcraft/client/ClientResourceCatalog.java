package com.scriptcraft.client;

import com.scriptcraft.ModPaths;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Клиентский каталог доступных ресурсов (текстуры, модели, анимации, звуки, предметы, сущности)
 * для мгновенного автодополнения в редакторе скриптов и в GUI-редакторе.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientResourceCatalog {
    public enum Kind {
        ALL,
        TEXTURE,
        SKIN_SOURCE,
        GEO_OR_ENTITY,
        MODEL_FILE,
        GEO_ANIM_FILE,
        ANIMATION,
        SOUND,
        ITEM,
        FONT,
        WAYPOINT_ICON
    }

    public record Entry(String id, String tag, Kind kind) {
    }

    private static volatile List<Entry> cached = List.of();
    private static volatile long lastBuildMs = 0L;

    private ClientResourceCatalog() {
    }

    public static void invalidate() {
        lastBuildMs = 0L;
    }

    private static List<Entry> entries() {
        long now = System.currentTimeMillis();
        if (!cached.isEmpty() && now - lastBuildMs < 5000L) {
            return cached;
        }
        Map<String, Entry> map = new LinkedHashMap<>();

        // 1. Кэш ресурсов сервера/мода (scriptcraft/cache/assets/<ns>/...) и локальная папка scriptcraft/resources/assets
        map.putIfAbsent("%player%", new Entry("%player%", "self", Kind.SKIN_SOURCE));
        for (String skinPresetId : com.scriptcraft.registry.Bindings.current().skins().keySet()) {
            map.putIfAbsent("preset:" + skinPresetId, new Entry(skinPresetId, "preset", Kind.SKIN_SOURCE));
        }
        for (String skinPresetId : com.scriptcraft.script.ScriptLoader.getProgram().skins().keySet()) {
            map.putIfAbsent("preset:" + skinPresetId, new Entry(skinPresetId, "preset", Kind.SKIN_SOURCE));
        }
        Minecraft mcForNet = Minecraft.getInstance();
        if (mcForNet != null && mcForNet.getConnection() != null) {
            for (var pInfo : mcForNet.getConnection().getOnlinePlayers()) {
                if (pInfo.getProfile() != null && pInfo.getProfile().getName() != null) {
                    String pn = pInfo.getProfile().getName();
                    map.putIfAbsent("nick:" + pn.toLowerCase(Locale.ROOT), new Entry(pn, "nick", Kind.SKIN_SOURCE));
                }
            }
        }
        map.putIfAbsent("url:https", new Entry("https://", "url", Kind.SKIN_SOURCE));

        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String relFull : com.scriptcraft.resources.ClientResourceVault.listAllPaths()) {
                String norm = relFull.replace('\\', '/').toLowerCase(Locale.ROOT);
                if (!norm.startsWith("assets/")) continue;
                String rest = norm.substring("assets/".length());
                int sl = rest.indexOf('/');
                if (sl <= 0 || sl >= rest.length() - 1) continue;
                String ns = rest.substring(0, sl);
                String path = rest.substring(sl + 1);
                String full = ns + ":" + path;
                if (path.endsWith(".png")) {
                    map.putIfAbsent(full, new Entry(full, "texture", Kind.TEXTURE));
                    if (path.contains("skin") || path.contains("cape") || path.contains("outfit") || path.contains("entity/")) {
                        map.putIfAbsent("skinfile:" + full, new Entry(full, "file", Kind.SKIN_SOURCE));
                    }
                } else if (path.endsWith(".geo.json")) {
                    map.putIfAbsent(full, new Entry(full, "geo", Kind.GEO_OR_ENTITY));
                    map.putIfAbsent("mdl:" + full, new Entry(full, "geo", Kind.MODEL_FILE));
                    String stem = fileStem(path, ".geo.json");
                    if (!stem.isEmpty()) map.putIfAbsent(ns + ":" + stem, new Entry(ns + ":" + stem, "geo", Kind.GEO_OR_ENTITY));
                } else if (path.endsWith(".animation.json")) {
                    map.putIfAbsent(full, new Entry(full, "geo-anim", Kind.GEO_OR_ENTITY));
                    map.putIfAbsent("ganim:" + full, new Entry(full, "geo-anim", Kind.GEO_ANIM_FILE));
                    String stem = fileStem(path, ".animation.json");
                    if (!stem.isEmpty()) map.putIfAbsent(ns + ":" + stem, new Entry(ns + ":" + stem, "geo-anim", Kind.GEO_OR_ENTITY));
                } else if (path.startsWith("models/") && path.endsWith(".json")) {
                    map.putIfAbsent("mdl:" + full, new Entry(full, "json", Kind.MODEL_FILE));
                } else if ((path.startsWith("player_animation/") || path.startsWith("player_animations/")) && path.endsWith(".json")) {
                    String stem = fileStem(path, ".json");
                    if (!stem.isEmpty()) map.putIfAbsent(ns + ":" + stem, new Entry(ns + ":" + stem, "anim", Kind.ANIMATION));
                } else if (path.endsWith(".ogg")) {
                    String stem = path.startsWith("sounds/") ? path.substring("sounds/".length()) : path;
                    if (stem.endsWith(".ogg")) stem = stem.substring(0, stem.length() - 4);
                    if (!stem.isEmpty()) {
                        String snd = ns + ":" + stem.replace('/', '.');
                        map.putIfAbsent(snd, new Entry(snd, "sound", Kind.SOUND));
                    }
                }
            }
        }

        Path[] assetRoots = ClientResources.isRemoteMultiplayer()
                ? new Path[]{ModPaths.cache().resolve("assets")}
                : new Path[]{ModPaths.cache().resolve("assets"), ModPaths.resources().resolve("assets")};
        for (Path assetsRoot : assetRoots) {
            if (!Files.isDirectory(assetsRoot)) continue;
            try (Stream<Path> walk = Files.walk(assetsRoot, 8)) {
                walk.filter(Files::isRegularFile).forEach(p -> {
                    Path rel = assetsRoot.relativize(p);
                    if (rel.getNameCount() < 2) return;
                    String ns = rel.getName(0).toString().toLowerCase(Locale.ROOT);
                    StringBuilder sub = new StringBuilder();
                    for (int i = 1; i < rel.getNameCount(); i++) {
                        if (i > 1) sub.append('/');
                        sub.append(rel.getName(i).toString().replace('\\', '/'));
                    }
                    String path = sub.toString().toLowerCase(Locale.ROOT);
                    String full = ns + ":" + path;
                    if (path.endsWith(".png")) {
                        map.putIfAbsent(full, new Entry(full, "texture", Kind.TEXTURE));
                        if (path.contains("skin") || path.contains("cape") || path.contains("outfit") || path.contains("entity/")) {
                            map.putIfAbsent("skinfile:" + full, new Entry(full, "file", Kind.SKIN_SOURCE));
                        }
                    } else if (path.endsWith(".geo.json")) {
                        map.putIfAbsent(full, new Entry(full, "geo", Kind.GEO_OR_ENTITY));
                        map.putIfAbsent("mdl:" + full, new Entry(full, "geo", Kind.MODEL_FILE));
                        String stem = fileStem(path, ".geo.json");
                        if (!stem.isEmpty()) {
                            map.putIfAbsent(ns + ":" + stem, new Entry(ns + ":" + stem, "geo", Kind.GEO_OR_ENTITY));
                        }
                    } else if (path.endsWith(".animation.json")) {
                        map.putIfAbsent(full, new Entry(full, "geo-anim", Kind.GEO_OR_ENTITY));
                        map.putIfAbsent("ganim:" + full, new Entry(full, "geo-anim", Kind.GEO_ANIM_FILE));
                        String stem = fileStem(path, ".animation.json");
                        if (!stem.isEmpty()) {
                            map.putIfAbsent(ns + ":" + stem, new Entry(ns + ":" + stem, "geo-anim", Kind.GEO_OR_ENTITY));
                        }
                    } else if (path.startsWith("models/") && path.endsWith(".json")) {
                        map.putIfAbsent("mdl:" + full, new Entry(full, "json", Kind.MODEL_FILE));
                    } else if ((path.startsWith("player_animation/") || path.startsWith("player_animations/")) && path.endsWith(".json")) {
                        String stem = fileStem(path, ".json");
                        if (!stem.isEmpty()) {
                            map.putIfAbsent(ns + ":" + stem, new Entry(ns + ":" + stem, "anim", Kind.ANIMATION));
                        }
                    } else if (path.endsWith(".ogg")) {
                        String stem = path.startsWith("sounds/") ? path.substring("sounds/".length()) : path;
                        if (stem.endsWith(".ogg")) stem = stem.substring(0, stem.length() - 4);
                        if (!stem.isEmpty()) {
                            String snd = ns + ":" + stem.replace('/', '.');
                            map.putIfAbsent(snd, new Entry(snd, "sound", Kind.SOUND));
                        }
                    }
                });
            } catch (Exception ignored) {
            }
        }

        // 2. Зарегистрированные предметы, блоки, сущности и звуки
        for (ResourceLocation rl : ForgeRegistries.ITEMS.getKeys()) {
            String id = rl.toString();
            map.putIfAbsent(id, new Entry(id, "item", Kind.ITEM));
        }
        for (ResourceLocation rl : ForgeRegistries.BLOCKS.getKeys()) {
            String id = rl.toString();
            map.putIfAbsent(id, new Entry(id, "block", Kind.ITEM));
        }
        for (ResourceLocation rl : ForgeRegistries.ENTITY_TYPES.getKeys()) {
            String id = rl.toString();
            map.putIfAbsent(id, new Entry(id, "entity", Kind.GEO_OR_ENTITY));
        }
        for (ResourceLocation rl : ForgeRegistries.SOUND_EVENTS.getKeys()) {
            String id = rl.toString();
            map.putIfAbsent(id, new Entry(id, "sound", Kind.SOUND));
        }

        // 3. Встроенные GUI-текстуры из ResourceManager (только textures/gui и textures/item)
        Minecraft mc = Minecraft.getInstance();
        if (mc.getResourceManager() != null) {
            try {
                for (ResourceLocation rl : mc.getResourceManager().listResources("textures/gui", p -> p.getPath().endsWith(".png")).keySet()) {
                    String id = rl.toString();
                    map.putIfAbsent(id, new Entry(id, "texture", Kind.TEXTURE));
                }
            } catch (Exception ignored) {
            }
        }

        cached = List.copyOf(map.values());
        lastBuildMs = now;
        return cached;
    }

    private static String fileStem(String path, String suffix) {
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        if (!name.endsWith(suffix)) return "";
        return name.substring(0, name.length() - suffix.length());
    }

    public static List<Entry> suggest(String query, Kind filter, int limit) {
        if (query == null) return List.of();
        String q = query.strip().toLowerCase(Locale.ROOT);
        if (filter == Kind.FONT) {
            List<Entry> fonts = new ArrayList<>();
            for (String f : NanoVgEngine.availableFonts()) {
                if (q.isEmpty() || f.toLowerCase(Locale.ROOT).contains(q)) {
                    fonts.add(new Entry(f, "font", Kind.FONT));
                    if (fonts.size() >= limit) break;
                }
            }
            return fonts;
        }
        if (filter == Kind.WAYPOINT_ICON) {
            List<Entry> out = new ArrayList<>();
            String[] builtins = {"compass", "pin", "diamond", "star", "flag", "exclamation", "skull", "none"};
            for (String b : builtins) {
                if (q.isEmpty() || b.contains(q)) {
                    out.add(new Entry(b, "marker", Kind.WAYPOINT_ICON));
                    if (out.size() >= limit) return out;
                }
            }
            for (Entry e : entries()) {
                if (e.kind() != Kind.TEXTURE && e.kind() != Kind.ITEM) continue;
                if (q.isEmpty() || e.id().toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(e);
                    if (out.size() >= limit) break;
                }
            }
            return out;
        }
        if (q.isEmpty()) {
            if (filter == Kind.SKIN_SOURCE || filter == Kind.MODEL_FILE || filter == Kind.GEO_ANIM_FILE
                    || filter == Kind.TEXTURE || filter == Kind.ANIMATION || filter == Kind.ITEM
                    || filter == Kind.GEO_OR_ENTITY || filter == Kind.SOUND) {
                List<Entry> quick = new ArrayList<>();
                for (Entry e : entries()) {
                    if (e.kind() == filter) {
                        quick.add(e);
                        if (quick.size() >= limit) break;
                    }
                }
                return quick;
            }
            return List.of();
        }
        int colon = q.indexOf(':');
        String qNs = colon >= 0 ? q.substring(0, colon) : "";
        String qPath = colon >= 0 ? q.substring(colon + 1) : q;

        List<Entry> prefixMatches = new ArrayList<>();
        List<Entry> subMatches = new ArrayList<>();
        java.util.Set<String> seenIds = new java.util.HashSet<>();
        for (Entry e : entries()) {
            if (filter != null && filter != Kind.ALL && e.kind() != filter) {
                continue;
            }
            String id = e.id();
            if (!seenIds.add(id.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (colon >= 0) {
                int ec = id.indexOf(':');
                if (ec < 0) continue;
                String eNs = id.substring(0, ec);
                String ePath = id.substring(ec + 1);
                if (!eNs.equals(qNs) && !eNs.startsWith(qNs)) continue;
                if (qPath.isEmpty() || ePath.startsWith(qPath)) {
                    prefixMatches.add(e);
                } else if (ePath.contains(qPath)) {
                    subMatches.add(e);
                }
            } else {
                if (id.startsWith(q)) {
                    prefixMatches.add(e);
                } else if (id.contains(q)) {
                    subMatches.add(e);
                }
            }
        }
        if (filter == Kind.MODEL_FILE) {
            java.util.Comparator<Entry> geoFirst = (a, b) -> Boolean.compare(
                    !a.id().endsWith(".geo.json"), !b.id().endsWith(".geo.json"));
            prefixMatches.sort(geoFirst);
            subMatches.sort(geoFirst);
        }
        List<Entry> out = new ArrayList<>(Math.min(limit, prefixMatches.size() + subMatches.size()));
        for (Entry e : prefixMatches) {
            if (out.size() >= limit) break;
            out.add(e);
        }
        for (Entry e : subMatches) {
            if (out.size() >= limit) break;
            out.add(e);
        }
        return out;
    }
}
