package com.scriptcraft.screen;

import net.minecraft.network.FriendlyByteBuf;

import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * Живой видеопоток камеры наблюдения или плоское зеркало (Render-to-Texture / Picture-in-Picture)
 * прямо внутри мирового 3D-экрана ({@code create world screen}).
 *
 * Режимы:
 * - {@link #MODE_CAMERA}: рендер мира из указанной точки, локации, NPC или сущности с опциональным
 *   наведением ({@code looking at ...}), углом обзора ({@code fov}), частотой кадров ({@code fps}),
 *   разрешением текстуры ({@code res}) и видеофильтром ({@code crt}, {@code nightvision}, {@code thermal}, {@code gray}).
 * - {@link #MODE_MIRROR}: плоское зеркальное отражение комнаты и игрока от поверхности 3D-экрана.
 */
public record CameraElement(
        Layout layout,
        byte mode,
        String camSource,
        double camX,
        double camY,
        double camZ,
        float yaw,
        float pitch,
        boolean hasAngles,
        boolean hasLook,
        double lookX,
        double lookY,
        double lookZ,
        String lookTarget,
        float fov,
        int fps,
        int resW,
        int resH,
        String filter,
        float maxDist,
        String label,
        String action
) implements ScreenElement {
    public static final byte MODE_CAMERA = 0;
    public static final byte MODE_MIRROR = 1;

    /** Режим зеркала со смещением камеры (dx=вправо, dy=вверх, dz=вперёд из зеркала). */
    public static final String MIRROR_OFFSET_SRC = "mirror_offset";
    /** Режим зеркала с явными мировыми координатами камеры (camX, camY, camZ). */
    public static final String MIRROR_POS_SRC = "mirror_pos";
    /** Режим зеркала с привязкой камеры к сущности/NPC/игроку ("mirror_ent:npc:name"). */
    public static final String MIRROR_ENT_PREFIX = "mirror_ent:";

    public static final int DEFAULT_WIDTH = 220;
    public static final int DEFAULT_HEIGHT = 140;
    public static final int DEFAULT_RES_W = 256;
    public static final int DEFAULT_RES_H = 160;
    public static final int DEFAULT_FPS = 15;
    public static final float DEFAULT_FOV = 70.0f;
    public static final float DEFAULT_MAX_DIST = 32.0f;

    public CameraElement {
        camSource = camSource == null ? "" : camSource.strip();
        lookTarget = lookTarget == null ? "" : lookTarget.strip();
        filter = normalizeFilter(filter);
        label = label == null ? "" : label;
        action = action == null ? "" : action;
        fov = Math.max(25.0f, Math.min(130.0f, fov <= 1.0f ? DEFAULT_FOV : fov));
        fps = Math.max(1, Math.min(60, fps <= 0 ? DEFAULT_FPS : fps));
        resW = Math.max(64, Math.min(1024, resW <= 0 ? DEFAULT_RES_W : resW));
        resH = Math.max(64, Math.min(1024, resH <= 0 ? DEFAULT_RES_H : resH));
        maxDist = Math.max(4.0f, Math.min(64.0f, maxDist <= 0.1f ? DEFAULT_MAX_DIST : maxDist));
    }

    public static String normalizeFilter(String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "none", "off", "normal", "default", "clear" -> "";
            case "crt", "scanlines", "tv", "monitor" -> "crt";
            case "nightvision", "night_vision", "nvg", "green", "night" -> "nightvision";
            case "thermal", "flir", "heat", "infrared", "ir" -> "thermal";
            case "gray", "grey", "bw", "mono", "monochrome", "cctv", "security" -> "gray";
            default -> "";
        };
    }

    public boolean isMirror() {
        return mode == MODE_MIRROR;
    }

    @Override
    public ElementType type() {
        return ElementType.CAMERA;
    }

    @Override
    public void writeData(FriendlyByteBuf buf) {
        buf.writeByte(mode);
        buf.writeUtf(camSource, 256);
        buf.writeDouble(camX);
        buf.writeDouble(camY);
        buf.writeDouble(camZ);
        buf.writeFloat(yaw);
        buf.writeFloat(pitch);
        buf.writeBoolean(hasAngles);
        buf.writeBoolean(hasLook);
        buf.writeDouble(lookX);
        buf.writeDouble(lookY);
        buf.writeDouble(lookZ);
        buf.writeUtf(lookTarget, 128);
        buf.writeFloat(fov);
        buf.writeVarInt(fps);
        buf.writeVarInt(resW);
        buf.writeVarInt(resH);
        buf.writeUtf(filter, 32);
        buf.writeFloat(maxDist);
        buf.writeUtf(label, 256);
        buf.writeUtf(action, 2048);
    }

    public static CameraElement readData(Layout layout, FriendlyByteBuf buf) {
        byte mode = buf.readByte();
        String camSource = buf.readUtf(256);
        double camX = buf.readDouble();
        double camY = buf.readDouble();
        double camZ = buf.readDouble();
        float yaw = buf.readFloat();
        float pitch = buf.readFloat();
        boolean hasAngles = buf.readBoolean();
        boolean hasLook = buf.readBoolean();
        double lookX = buf.readDouble();
        double lookY = buf.readDouble();
        double lookZ = buf.readDouble();
        String lookTarget = buf.readUtf(128);
        float fov = buf.readFloat();
        int fps = buf.readVarInt();
        int resW = buf.readVarInt();
        int resH = buf.readVarInt();
        String filter = buf.readUtf(32);
        float maxDist = buf.readFloat();
        String label = buf.readUtf(256);
        String action = buf.readUtf(2048);
        return new CameraElement(layout, mode, camSource, camX, camY, camZ, yaw, pitch, hasAngles,
                hasLook, lookX, lookY, lookZ, lookTarget, fov, fps, resW, resH, filter, maxDist, label, action);
    }

    @Override
    public CameraElement format(UnaryOperator<String> formatter) {
        String nextSrc = camSource.isEmpty() ? "" : formatter.apply(camSource);
        String nextLookTgt = lookTarget.isEmpty() ? "" : formatter.apply(lookTarget);
        String nextLabel = label.isEmpty() ? "" : formatter.apply(label);
        String nextAct = action.isEmpty() ? "" : formatter.apply(action);

        double nx = camX, ny = camY, nz = camZ;
        float nYaw = yaw, nPitch = pitch;
        boolean nHasAng = hasAngles;
        String finalSrc = nextSrc;

        // Если camSource отформатировался в закодированную ScriptLocation или "x y z", извлекаем координаты!
        if (mode == MODE_MIRROR) {
            if (MIRROR_OFFSET_SRC.equals(nextSrc) || MIRROR_POS_SRC.equals(nextSrc)) {
                finalSrc = nextSrc;
            } else if (nextSrc.startsWith(MIRROR_ENT_PREFIX)) {
                String tail = nextSrc.substring(MIRROR_ENT_PREFIX.length()).strip();
                if (!tail.isEmpty() && !tail.startsWith("npc:") && !tail.startsWith("player:")
                        && !tail.startsWith("entity:") && !tail.equalsIgnoreCase("self")
                        && !tail.contains("{") && !tail.contains("%")) {
                    double[] parsed = tryParseCoords(tail);
                    if (parsed != null) {
                        nx = parsed[0];
                        ny = parsed[1];
                        nz = parsed[2];
                        if (!nHasAng && parsed.length >= 5) {
                            nYaw = (float) parsed[3];
                            nPitch = (float) parsed[4];
                            nHasAng = true;
                        }
                        finalSrc = MIRROR_POS_SRC;
                    }
                }
            } else if (!nextSrc.isEmpty() && !nextSrc.contains("{") && !nextSrc.contains("%")) {
                if (nextSrc.startsWith("npc:") || nextSrc.startsWith("player:")
                        || nextSrc.startsWith("entity:") || nextSrc.equalsIgnoreCase("self")) {
                    finalSrc = MIRROR_ENT_PREFIX + nextSrc;
                } else {
                    double[] parsed = tryParseCoords(nextSrc);
                    if (parsed != null) {
                        nx = parsed[0];
                        ny = parsed[1];
                        nz = parsed[2];
                        if (!nHasAng && parsed.length >= 5) {
                            nYaw = (float) parsed[3];
                            nPitch = (float) parsed[4];
                            nHasAng = true;
                        }
                        finalSrc = MIRROR_POS_SRC;
                    }
                }
            }
        } else if (!nextSrc.isEmpty() && !nextSrc.startsWith("npc:") && !nextSrc.startsWith("player:")
                && !nextSrc.startsWith("entity:") && !nextSrc.contains("{") && !nextSrc.contains("%")) {
            double[] parsed = tryParseCoords(nextSrc);
            if (parsed != null) {
                nx = parsed[0];
                ny = parsed[1];
                nz = parsed[2];
                if (!nHasAng && parsed.length >= 5) {
                    nYaw = (float) parsed[3];
                    nPitch = (float) parsed[4];
                    nHasAng = true;
                }
                finalSrc = "";
            }
        }

        double nlx = lookX, nly = lookY, nlz = lookZ;
        boolean nHasLook = hasLook;
        String finalLookTgt = nextLookTgt;
        if (!nextLookTgt.isEmpty() && !nextLookTgt.startsWith("npc:") && !nextLookTgt.startsWith("player:")
                && !nextLookTgt.startsWith("entity:") && !nextLookTgt.equalsIgnoreCase("self")
                && !nextLookTgt.contains("{") && !nextLookTgt.contains("%")) {
            double[] parsed = tryParseCoords(nextLookTgt);
            if (parsed != null) {
                nlx = parsed[0];
                nly = parsed[1];
                nlz = parsed[2];
                nHasLook = true;
                finalLookTgt = "";
            }
        }

        return new CameraElement(layout, mode, finalSrc, nx, ny, nz, nYaw, nPitch, nHasAng,
                nHasLook, nlx, nly, nlz, finalLookTgt, fov, fps, resW, resH, filter, maxDist, nextLabel, nextAct);
    }

    public CameraElement withLayout(Layout newLayout) {
        return new CameraElement(newLayout, mode, camSource, camX, camY, camZ, yaw, pitch, hasAngles,
                hasLook, lookX, lookY, lookZ, lookTarget, fov, fps, resW, resH, filter, maxDist, label, action);
    }

    public CameraElement withAction(String newAction) {
        return new CameraElement(layout, mode, camSource, camX, camY, camZ, yaw, pitch, hasAngles,
                hasLook, lookX, lookY, lookZ, lookTarget, fov, fps, resW, resH, filter, maxDist, label, newAction);
    }

    public CameraElement withLabel(String newLabel) {
        return new CameraElement(layout, mode, camSource, camX, camY, camZ, yaw, pitch, hasAngles,
                hasLook, lookX, lookY, lookZ, lookTarget, fov, fps, resW, resH, filter, maxDist, newLabel, action);
    }

    public CameraElement withCameraFeed(String newSource, double nx, double ny, double nz,
                                        float nYaw, float nPitch, boolean nHasAngles,
                                        boolean nHasLook, double nlx, double nly, double nlz, String nLookTarget,
                                        float nFov, int nFps, @org.jetbrains.annotations.Nullable String nFilter,
                                        @org.jetbrains.annotations.Nullable String nLabel) {
        return withCameraFeed(newSource, nx, ny, nz, nYaw, nPitch, nHasAngles,
                nHasLook, nlx, nly, nlz, nLookTarget, nFov, nFps, 0, 0, nFilter, nLabel);
    }

    public CameraElement withCameraFeed(String newSource, double nx, double ny, double nz,
                                        float nYaw, float nPitch, boolean nHasAngles,
                                        boolean nHasLook, double nlx, double nly, double nlz, String nLookTarget,
                                        float nFov, int nFps, int nResW, int nResH,
                                        @org.jetbrains.annotations.Nullable String nFilter,
                                        @org.jetbrains.annotations.Nullable String nLabel) {
        return new CameraElement(layout, MODE_CAMERA, newSource, nx, ny, nz, nYaw, nPitch, nHasAngles,
                nHasLook, nlx, nly, nlz, nLookTarget,
                nFov > 1f ? nFov : fov,
                nFps > 0 ? nFps : fps,
                nResW > 0 ? nResW : resW,
                nResH > 0 ? nResH : resH,
                nFilter != null ? nFilter : filter,
                maxDist,
                nLabel != null ? nLabel : label,
                action);
    }

    public CameraElement withMirrorMode(float nFov, int nFps,
                                        @org.jetbrains.annotations.Nullable String nFilter,
                                        @org.jetbrains.annotations.Nullable String nLabel) {
        return withMirrorMode("", 0, 0, 0, 0f, 0f, false, false, 0, 0, 0, "", nFov, nFps, 0, 0, nFilter, nLabel);
    }

    public CameraElement withMirrorMode(String newSource, double nx, double ny, double nz,
                                        float nYaw, float nPitch, boolean nHasAngles,
                                        boolean nHasLook, double nlx, double nly, double nlz, String nLookTarget,
                                        float nFov, int nFps,
                                        @org.jetbrains.annotations.Nullable String nFilter,
                                        @org.jetbrains.annotations.Nullable String nLabel) {
        return withMirrorMode(newSource, nx, ny, nz, nYaw, nPitch, nHasAngles,
                nHasLook, nlx, nly, nlz, nLookTarget, nFov, nFps, 0, 0, nFilter, nLabel);
    }

    public CameraElement withMirrorMode(String newSource, double nx, double ny, double nz,
                                        float nYaw, float nPitch, boolean nHasAngles,
                                        boolean nHasLook, double nlx, double nly, double nlz, String nLookTarget,
                                        float nFov, int nFps, int nResW, int nResH,
                                        @org.jetbrains.annotations.Nullable String nFilter,
                                        @org.jetbrains.annotations.Nullable String nLabel) {
        return new CameraElement(layout, MODE_MIRROR, newSource, nx, ny, nz, nYaw, nPitch, nHasAngles,
                nHasLook, nlx, nly, nlz, nLookTarget,
                nFov > 1f ? nFov : fov,
                nFps > 0 ? nFps : fps,
                nResW > 0 ? nResW : resW,
                nResH > 0 ? nResH : resH,
                nFilter != null ? nFilter : filter,
                maxDist,
                nLabel != null ? nLabel : label,
                action);
    }

    /**
     * Разбирает форматы локаций ScriptCraft:
     * - "loc|world|x|y|z|yaw|pitch" (Places.encode)
     * - "world:x,y,z[,yaw,pitch]" / "x,y,z" / "x y z [yaw pitch]"
     */
    public static double[] tryParseCoords(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.strip();
        if (s.startsWith("loc|") || s.contains("|")) {
            String[] parts = s.split("\\|");
            // loc|dim|x|y|z|yaw|pitch  OR  dim|x|y|z
            int off = parts.length > 0 && parts[0].equalsIgnoreCase("loc") ? 2 : 1;
            if (parts.length >= off + 3) {
                try {
                    double x = Double.parseDouble(parts[off].replace(',', '.'));
                    double y = Double.parseDouble(parts[off + 1].replace(',', '.'));
                    double z = Double.parseDouble(parts[off + 2].replace(',', '.'));
                    if (parts.length >= off + 5) {
                        double yw = Double.parseDouble(parts[off + 3].replace(',', '.'));
                        double pt = Double.parseDouble(parts[off + 4].replace(',', '.'));
                        return new double[]{x, y, z, yw, pt};
                    }
                    return new double[]{x, y, z};
                } catch (NumberFormatException ignored) {
                }
            }
        }
        // "minecraft:overworld:10,64,20" -> берём часть после последнего двоеточия, если там числа
        int lastColon = s.lastIndexOf(':');
        String body = (lastColon >= 0 && lastColon + 1 < s.length()) ? s.substring(lastColon + 1).strip() : s;
        String[] toks = body.split("[,\\s;]+");
        if (toks.length >= 3) {
            try {
                double x = Double.parseDouble(toks[0]);
                double y = Double.parseDouble(toks[1]);
                double z = Double.parseDouble(toks[2]);
                if (toks.length >= 5) {
                    return new double[]{x, y, z, Double.parseDouble(toks[3]), Double.parseDouble(toks[4])};
                }
                return new double[]{x, y, z};
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }
}
