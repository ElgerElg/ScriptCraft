package com.scriptcraft.resources;

import com.scriptcraft.ScriptCraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.resources.IoSupplier;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * Клиентский скрытый пак: файлы scriptcraft/cache/ (ресурсы, скачанные с сервера) плюс сгенерированные
 * blockstates/модели для слотов пула (scriptcraft:dyn_block_N / dyn_item_N), указывающие на модели и
 * текстуры из ресурсов скрипта. Сгенерированные файлы важнее одноимённых файлов кэша.
 * Для настоящих id (example:ruby_block) генерируются только недостающие blockstate/модели — файлы автора важнее.
 */
public class GeneratedAssetsPack extends PathPackResources {
    /**
     * Активен ли клиентский кэш серверных ресурсов.
     * Пока клиент в главном меню или вышел с сервера — {@code false}, чтобы все заменённые
     * ресурсы (включая переопределения {@code minecraft:*}) полностью выгружались обратно в ванильные.
     * Файлы в {@code scriptcraft/cache/} на диске при этом сохраняются для быстрого повторного входа.
     */
    public static volatile boolean ACTIVE = false;

    public GeneratedAssetsPack(String name, Path root) {
        super(name, root, true);
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        if (type == PackType.CLIENT_RESOURCES && !ACTIVE) {
            return Set.of();
        }
        Set<String> namespaces = ClientResourceVault.isProtectedMode() && type == PackType.CLIENT_RESOURCES
                ? new HashSet<>(ClientResourceVault.listNamespaces())
                : new HashSet<>(super.getNamespaces(type));
        if (type == PackType.CLIENT_RESOURCES) {
            namespaces.add(ScriptCraft.MODID);
            namespaces.addAll(AssetBindings.realNamespaces());
            namespaces.addAll(AssetBindings.soundNamespaces());
        }
        return namespaces;
    }

    @Nullable
    private IoSupplier<InputStream> readPackResource(PackType type, ResourceLocation location) {
        if (type == PackType.CLIENT_RESOURCES && ClientResourceVault.isProtectedMode()) {
            String rel = "assets/" + location.getNamespace() + "/" + location.getPath();
            if (!ClientResourceVault.exists(rel)) {
                return null;
            }
            return () -> {
                byte[] data = ClientResourceVault.readBytes(rel);
                if (data == null) {
                    throw new java.io.FileNotFoundException(rel);
                }
                return new ByteArrayInputStream(data);
            };
        }
        return super.getResource(type, location);
    }

    @Nullable
    @Override
    public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
        if (type == PackType.CLIENT_RESOURCES && !ACTIVE) {
            return null;
        }
        if (type == PackType.CLIENT_RESOURCES && "sounds.json".equals(location.getPath())) {
            IoSupplier<InputStream> authorSounds = readPackResource(type, location);
            byte[] existing = null;
            if (authorSounds != null) {
                try (InputStream in = authorSounds.get()) {
                    existing = in.readAllBytes();
                } catch (Exception ignored) {
                }
            }
            byte[] merged = AssetBindings.generateOrMergeSoundsJson(location.getNamespace(), existing);
            return merged == null ? null : () -> new ByteArrayInputStream(merged);
        }
        if (type == PackType.CLIENT_RESOURCES && ScriptCraft.MODID.equals(location.getNamespace())) {
            byte[] generated = AssetBindings.generate(location.getPath());
            if (generated != null) {
                return bytes(location, generated);
            }
        }
        if (type == PackType.CLIENT_RESOURCES) {
            byte[] patched = AssetBindings.patchAuthor(location.getNamespace(), location.getPath());
            if (patched != null) {
                return bytes(location, patched);
            }
            IoSupplier<InputStream> own = readPackResource(type, location);
            if (own != null) {
                return dressed(location, own);
            }
            byte[] real = AssetBindings.generateReal(location.getNamespace(), location.getPath());
            return real == null ? null : bytes(location, real);
        }
        return super.getResource(type, location);
    }

    @Override
    public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        if (type == PackType.CLIENT_RESOURCES && !ACTIVE) {
            return;
        }
        boolean ours = type == PackType.CLIENT_RESOURCES && ScriptCraft.MODID.equals(namespace);
        Set<String> generated = ours ? new HashSet<>(AssetBindings.generatedPaths()) : Set.of();
        if (type == PackType.CLIENT_RESOURCES && ClientResourceVault.isProtectedMode()) {
            for (String relUnderNs : ClientResourceVault.listAssetPaths(namespace, path)) {
                if (generated.contains(relUnderNs)) continue;
                ResourceLocation location = ResourceLocation.tryBuild(namespace, relUnderNs);
                if (location == null) continue;
                byte[] patched = AssetBindings.patchAuthor(namespace, relUnderNs);
                if (patched != null) {
                    output.accept(location, bytes(location, patched));
                } else {
                    String fullRel = "assets/" + namespace + "/" + relUnderNs;
                    IoSupplier<InputStream> sup = () -> {
                        byte[] data = ClientResourceVault.readBytes(fullRel);
                        if (data == null) {
                            throw new java.io.FileNotFoundException(fullRel);
                        }
                        return new ByteArrayInputStream(data);
                    };
                    output.accept(location, dressed(location, sup));
                }
            }
        } else {
            super.listResources(type, namespace, path, (location, supplier) -> {
                if (generated.contains(location.getPath())) {
                    return;
                }
                byte[] patched = AssetBindings.patchAuthor(location.getNamespace(), location.getPath());
                if (patched != null) {
                    output.accept(location, bytes(location, patched));
                } else {
                    output.accept(location, dressed(location, supplier));
                }
            });
        }
        String prefix = path.endsWith("/") ? path : path + "/";
        if (type == PackType.CLIENT_RESOURCES && !ScriptCraft.MODID.equals(namespace)) {
            // Настоящие id: недостающие blockstate/модели (существующие в кэше уже выданы выше).
            for (String p : AssetBindings.generatedRealPaths(namespace)) {
                if (p.startsWith(prefix)) {
                    ResourceLocation location = ResourceLocation.tryBuild(namespace, p);
                    byte[] data = AssetBindings.generateReal(namespace, p);
                    if (location != null && data != null) {
                        output.accept(location, bytes(location, data));
                    }
                }
            }
        }
        if (ours) {
            for (String p : AssetBindings.generatedPaths()) {
                if (p.startsWith(prefix)) {
                    ResourceLocation location = ResourceLocation.tryBuild(ScriptCraft.MODID, p);
                    if (location != null) {
                        output.accept(location, bytes(location, AssetBindings.generate(p)));
                    }
                }
            }
        }
    }

    private static IoSupplier<InputStream> bytes(ResourceLocation location, byte[] data) {
        String p = location.getPath();
        byte[] processed = p.startsWith("blockstates/") && p.endsWith(".json")
                ? AssetBindings.completeBlockstateVariants(location.getNamespace(), p, data)
                : AssetBindings.dressTextures(location.getNamespace(), p, data);
        return () -> new ByteArrayInputStream(processed);
    }

    /** Файл автора: текстуры без namespace получают namespace модели, blockstates дополняются недостающими вариантами, а анимации защищаются от сбоев ResourceLocation. */
    private static IoSupplier<InputStream> dressed(ResourceLocation location, IoSupplier<InputStream> supplier) {
        String p = location.getPath();
        boolean isModel = p.startsWith("models/") && p.endsWith(".json");
        boolean isBlockstate = p.startsWith("blockstates/") && p.endsWith(".json");
        boolean isAnim = (p.startsWith("player_animation/") || p.startsWith("player_animations/")) && p.endsWith(".json");
        if (!isModel && !isBlockstate && !isAnim) {
            return supplier;
        }
        return () -> {
            byte[] raw = supplier.get().readAllBytes();
            byte[] processed = isModel
                    ? AssetBindings.dressTextures(location.getNamespace(), p, raw)
                    : isBlockstate
                            ? AssetBindings.completeBlockstateVariants(location.getNamespace(), p, raw)
                            : AssetBindings.sanitizePlayerAnimation(location.getNamespace(), p, raw);
            return new ByteArrayInputStream(processed);
        };
    }
}
