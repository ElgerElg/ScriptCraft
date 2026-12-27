package com.scriptcraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Картинка по id или пути из скрипта: из resources сервера или из кэша клиента. */
@OnlyIn(Dist.CLIENT)
public final class TexturePreview {
    public record Image(ResourceLocation id, int width, int height) {
    }

    private static final Map<String, Image> FOUND = new HashMap<>();
    private static final Map<String, Boolean> MISSING = new HashMap<>();
    private static int seq;

    private TexturePreview() {
    }

    public static void clearCache() {
        FOUND.clear();
        MISSING.clear();
    }

    public static Image lookup(String token) {
        if (token == null || FOUND.containsKey(token)) {
            return FOUND.get(token);
        }
        if (MISSING.containsKey(token)) {
            return null;
        }
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            String rel = resolveRelativeAssetPath(token);
            if (rel != null) {
                byte[] raw = com.scriptcraft.resources.ClientResourceVault.readBytesUnderAssets(rel);
                if (raw != null && raw.length > 0) {
                    try (var in = new java.io.ByteArrayInputStream(raw)) {
                        NativeImage image = NativeImage.read(in);
                        @SuppressWarnings("removal")
                        ResourceLocation id = new ResourceLocation(ScriptCraft.MODID, "preview/" + (seq++));
                        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
                        Image info = new Image(id, image.getWidth(), image.getHeight());
                        FOUND.put(token, info);
                        return info;
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        Path file = resolve(token);
        if (file == null || !Files.isRegularFile(file)) {
            MISSING.put(token, Boolean.TRUE);
            return null;
        }
        try {
            NativeImage image;
            try (var in = Files.newInputStream(file)) {
                image = NativeImage.read(in);
            }
            ResourceLocation id = new ResourceLocation(ScriptCraft.MODID, "preview/" + (seq++));
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
            Image info = new Image(id, image.getWidth(), image.getHeight());
            FOUND.put(token, info);
            return info;
        } catch (Exception e) {
            MISSING.put(token, Boolean.TRUE);
            return null;
        }
    }

    /** Загружает превью текстуры по пути из проводника Studio (из локального кэша клиента или папки scriptcraft/). */
    public static Image lookupExplorer(String relPath) {
        if (relPath == null || relPath.isEmpty()) return null;
        String norm = relPath.replace('\\', '/');
        if (norm.startsWith("resources/assets/")) {
            String rest = norm.substring("resources/assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                return lookup(rest.substring(0, sl) + ":" + rest.substring(sl + 1));
            }
        }
        String key = "@exp:" + norm;
        if (FOUND.containsKey(key)) return FOUND.get(key);
        if (MISSING.containsKey(key)) return null;
        try {
            Path direct = ModPaths.root().resolve(norm).normalize();
            if (!direct.startsWith(ModPaths.root().normalize()) || !Files.isRegularFile(direct)) {
                MISSING.put(key, Boolean.TRUE);
                return null;
            }
            try (var in = Files.newInputStream(direct)) {
                NativeImage image = NativeImage.read(in);
                @SuppressWarnings("removal")
                ResourceLocation id = new ResourceLocation(ScriptCraft.MODID, "preview/" + (seq++));
                Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
                Image info = new Image(id, image.getWidth(), image.getHeight());
                FOUND.put(key, info);
                return info;
            }
        } catch (Exception e) {
            MISSING.put(key, Boolean.TRUE);
            return null;
        }
    }

    @org.jetbrains.annotations.Nullable
    private static String resolveRelativeAssetPath(String token) {
        String raw = token.replace('\\', '/').replace("\"", "");
        if (raw.startsWith("assets/")) {
            raw = raw.substring("assets/".length());
        }
        String ns;
        String path;
        int colon = raw.indexOf(':');
        if (colon > 0 && colon < 32) {
            ns = raw.substring(0, colon);
            path = raw.substring(colon + 1);
        } else if (raw.contains("/")) {
            int slash = raw.indexOf('/');
            ns = raw.substring(0, slash);
            path = raw.substring(slash + 1);
        } else {
            return null;
        }
        if (!path.toLowerCase(java.util.Locale.ROOT).endsWith(".png") || ns.isEmpty() || !ns.matches("[A-Za-z0-9_.-]+")
                || path.contains(":") || path.contains("%") || path.contains("{") || path.contains("}")
                || path.contains("*") || path.contains("?") || path.contains("<") || path.contains(">") || path.contains("|")) {
            return null;
        }
        return ns.toLowerCase(java.util.Locale.ROOT) + "/" + path.toLowerCase(java.util.Locale.ROOT);
    }

    private static Path resolve(String token) {
        String relAssets = resolveRelativeAssetPath(token);
        if (relAssets == null) return null;
        try {
            if (ClientResources.isRemoteMultiplayer()) {
                return com.scriptcraft.resources.ResourceIndex.resolveCaseInsensitive(ModPaths.cacheAssets(), relAssets);
            }
            Path local = com.scriptcraft.resources.ResourceIndex.resolveCaseInsensitive(ModPaths.resources().resolve("assets"), relAssets);
            if (local != null) {
                return local;
            }
            return com.scriptcraft.resources.ResourceIndex.resolveCaseInsensitive(ModPaths.cacheAssets(), relAssets);
        } catch (Exception ignored) {
            return null;
        }
    }
}
