package com.scriptcraft.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.scriptcraft.client.geo.GeoModelData;
import com.scriptcraft.client.geo.GeoRenderer;
import com.scriptcraft.client.geo.JsonModel3d;
import com.scriptcraft.lang.Messages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Интерактивный 3D-превьюер моделей Blockbench / GeckoLib (.geo.json + .animation.json) прямо в Студии:
 * - свободное вращение 360°, панорамирование, зум колесом мыши;
 * - проигрывание и скраббинг любых анимаций из соседнего .animation.json (+ Molang);
 * - переключение светящегося слоя *_glowmask.png и сетки блока 1x1x1;
 * - выбор кости или куба кликом по 3D-модели или в списке справа с показом XYZ-границ от угла до угла и копированием hitbox!
 */
@OnlyIn(Dist.CLIENT)
public final class StudioGeoViewer {
    private static String parsedKey = "";
    private static GeoModelData.GeoModel currentModel = null;
    private static GeoModelData.AnimationFile currentAnims = null;
    private static JsonModel3d.ParsedMcModel currentMcModel = null;
    private static List<String> clipNames = List.of();
    private static String selectedClip = "";
    private static String resolvedModelId = "";
    private static String parseError = null;

    private static float camYaw = 35f;
    private static float camPitch = 18f;
    private static float camZoom = 1.0f;
    private static float camPanX = 0f;
    private static float camPanY = 0f;
    private static boolean autoSpin = false;
    private static boolean showGlow = true;
    private static boolean showBlockBox = true;
    private static boolean lightTest = false;
    private static boolean playing = true;
    private static float animSpeed = 1.0f;
    private static float scrubSec = 0f;
    private static long lastFrameNs = System.nanoTime();

    private static int dragMode = 0; // 1 = orbit, 2 = pan, 3 = timeline
    private static int pressMx, pressMy;
    private static int lastMx, lastMy;
    private static int boneScroll = 0;

    @Nullable
    private static String selectedBone = null;
    private static int selectedCubeIdx = -1; // -1 = вся кость (или вся модель, если selectedBone == null)
    private static final Set<String> expandedBones = new HashSet<>();
    private static long copiedUntilMs = 0L;

    // Границы выделения в локальной системе модели (центр (0,0,0), 1 блок = 1.0)
    private static float[] activeBounds = null; // [minX, minY, minZ, maxX, maxY, maxZ]
    private static String lastHitboxSpec = "";

    private static String tr(String ru, String en) {
        return "ru".equals(Messages.language()) ? ru : en;
    }

    // Геометрия зон последнего кадра
    private static int vpX, vpY, vpW, vpH;
    private static int tlX, tlY, tlW;
    private static int playBtnX, playBtnY, spinBtnX, glowBtnX, boxBtnX, lightBtnX, resetBtnX, speedBtnX;
    private static int insEntX, insItemX, insArmorX, insBlockX, insY, insBtnW;
    private static int copyHbX, copyHbY, copyHbW, resetSelX, resetSelY, resetSelW;
    private static int listTopY, listBottomY, listLeftX, listW;
    private static final List<ClipHit> clipHits = new ArrayList<>();
    private static final List<ListHit> listHits = new ArrayList<>();
    private static final List<CubeScreenHit> cubeScreenHits = new ArrayList<>();

    private record ClipHit(int x, int y, int w, int h, String name) {
    }

    private record ListHit(int x, int y, int w, int h, String boneName, int cubeIdx, boolean isToggleArrow) {
    }

    private record CubeScreenHit(String boneName, int cubeIdx, float sx1, float sy1, float sx2, float sy2, float depthZ,
                                 float bx1, float by1, float bz1, float bx2, float by2, float bz2) {
    }

    private StudioGeoViewer() {
    }

    public static boolean isGeoOrAnimFile(String docName) {
        if (docName == null) return false;
        String low = docName.toLowerCase(Locale.ROOT);
        return low.endsWith(".geo.json") || low.endsWith(".animation.json")
                || low.contains("/geo/") || low.contains("/animations/");
    }

    /** Возвращает true, если открытый JSON-документ содержит 3D-модель (GeckoLib .geo/.animation ИЛИ обычную Minecraft JSON-модель). */
    public static boolean is3dModelDoc(@Nullable ScriptDocument doc) {
        if (doc == null || doc.isImage || doc.isAudio || !doc.loaded) return false;
        return JsonModel3d.is3dModelKind(JsonModel3d.classifyDocument(doc.name, doc.editStamp, doc.text()));
    }

    /** Возвращает true, если файл в проводнике является 3D-моделью (проверяет содержимое из памяти/диска или папку). */
    public static boolean is3dModelExplorerPath(@Nullable String relPath, @Nullable ScriptDocument openDoc) {
        return JsonModel3d.is3dModelKind(JsonModel3d.classifyExplorerPath(relPath, openDoc));
    }

    private static void ensureParsed(ScriptDocument doc) {
        String key = doc.name + "#" + doc.editStamp;
        if (key.equals(parsedKey)) {
            return;
        }
        String prevDoc = parsedKey.contains("#") ? parsedKey.substring(0, parsedKey.indexOf('#')) : "";
        parsedKey = key;
        if (!doc.name.equals(prevDoc)) {
            selectedBone = null;
            selectedCubeIdx = -1;
            expandedBones.clear();
            boneScroll = 0;
            camPanX = 0f;
            camPanY = 0f;
        }
        parseError = null;
        currentModel = null;
        currentAnims = null;
        currentMcModel = null;
        clipNames = List.of();

        String rel = doc.name.startsWith("@") ? doc.name.substring(1) : doc.name;
        resolvedModelId = deriveSpec(rel);
        String text = doc.text();
        JsonModel3d.JsonKind kind = JsonModel3d.classifyDocument(doc.name, doc.editStamp, text);

        try {
            if (kind == JsonModel3d.JsonKind.MC_MODEL) {
                currentMcModel = JsonModel3d.parseMcModel(rel, text);
                if (currentMcModel != null) {
                    resolvedModelId = currentMcModel.modelSpec();
                }
                selectedClip = "";
            } else if (kind == JsonModel3d.JsonKind.GEO_ANIM
                    || rel.toLowerCase(Locale.ROOT).endsWith(".animation.json") || rel.contains("/animations/")) {
                currentAnims = GeoModelData.parseAnimationJson(text);
                currentModel = GeoRenderer.resolveModel(resolvedModelId);
            } else {
                currentModel = GeoModelData.parseGeoJson(text);
                currentAnims = GeoRenderer.resolveAnimations(resolvedModelId);
            }
            if (currentAnims != null && !currentAnims.clips().isEmpty()) {
                clipNames = new ArrayList<>(currentAnims.clips().keySet());
                if (selectedClip.isEmpty() || !currentAnims.clips().containsKey(selectedClip)) {
                    selectedClip = clipNames.get(0);
                }
            } else {
                selectedClip = "";
            }
        } catch (Exception e) {
            parseError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
    }

    public static String deriveSpec(String relPath) {
        String p = relPath.replace('\\', '/');
        if (p.startsWith("resources/assets/")) {
            String rest = p.substring("resources/assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                String ns = rest.substring(0, sl);
                String sub = rest.substring(sl + 1);
                if (sub.startsWith("geo/")) sub = sub.substring(4);
                else if (sub.startsWith("animations/")) sub = sub.substring("animations/".length());
                if (sub.endsWith(".geo.json")) sub = sub.substring(0, sub.length() - ".geo.json".length());
                else if (sub.endsWith(".animation.json")) sub = sub.substring(0, sub.length() - ".animation.json".length());
                else if (sub.endsWith(".json")) sub = sub.substring(0, sub.length() - 5);
                return ns + ":" + sub;
            }
        }
        return "scriptcraft:model";
    }

    public static void render(GuiGraphics g, Font font, ScriptDocument doc,
                              int x, int y, int w, int h, int mx, int my) {
        ensureParsed(doc);
        long nowNs = System.nanoTime();
        float dt = Math.max(0.001f, Math.min(0.1f, (nowNs - lastFrameNs) * 1e-9f));
        lastFrameNs = nowNs;

        if (autoSpin && dragMode != 1) {
            camYaw = (camYaw + dt * 35f) % 360f;
        }

        GeoModelData.AnimationClip clip = (currentAnims != null && !selectedClip.isEmpty())
                ? currentAnims.clips().get(selectedClip) : null;
        float clipLen = clip != null && clip.lengthSec() > 0.01f ? clip.lengthSec() : 2.0f;
        if (playing) {
            scrubSec += dt * animSpeed;
            if (scrubSec > clipLen) {
                scrubSec = scrubSec % clipLen;
            }
        }

        int sideW = Math.min(230, Math.max(165, w / 3));
        vpX = x + 4;
        vpY = y + 4;
        vpW = Math.max(80, w - sideW - 12);
        vpH = Math.max(60, h - 54);

        // Фон 3D-вьюпорта (в режиме проверки освещения — глубокая ночь)
        if (lightTest) {
            g.fillGradient(vpX, vpY, vpX + vpW, vpY + vpH, 0xFF03050B, 0xFF070B16);
        } else {
            g.fillGradient(vpX, vpY, vpX + vpW, vpY + vpH, 0xFF0A1019, 0xFF131D2E);
        }
        border(g, vpX, vpY, vpW, vpH, lightTest ? 0xFF33415C : 0xFF2B3B54);

        cubeScreenHits.clear();
        activeBounds = null;
        lastHitboxSpec = "";

        boolean isMcMode = currentMcModel != null && currentModel == null;
        if (parseError != null) {
            g.drawString(font, tr("Ошибка 3D JSON: ", "3D JSON Error: ") + parseError, vpX + 10, vpY + 12, 0xFFE56B6F, false);
        } else if (currentModel == null && currentMcModel == null) {
            g.drawString(font, Messages.get("studio.geo.no_model"), vpX + 10, vpY + 12, 0xFF8A96AA, false);
        } else {
            g.enableScissor(vpX + 1, vpY + 1, vpX + vpW - 1, vpY + vpH - 1);
            if (isMcMode) {
                renderMcModelInViewport(g, currentMcModel);
            } else {
                ResourceLocation tex = GeoRenderer.resolveTexture(resolvedModelId, resolvedModelId, "entity");
                ResourceLocation glow = showGlow ? GeoRenderer.resolveGlowTexture(resolvedModelId, resolvedModelId, "entity") : null;
                renderModelInViewport(g, currentModel, clip, scrubSec, tex, glow);
            }
            g.disableScissor();

            // Верхние мини-кнопки вьюпорта
            int bx = vpX + 6;
            int by = vpY + 6;
            spinBtnX = bx;
            drawPill(g, font, spinBtnX, by, 44, "↻ Spin", autoSpin, mx, my, 0xFFF0B85B);
            if (!isMcMode) {
                glowBtnX = spinBtnX + 48;
                boolean hasGlowFile = GeoRenderer.resolveGlowTexture(resolvedModelId, resolvedModelId, "entity") != null;
                drawPill(g, font, glowBtnX, by, 64, "✦ Glow", showGlow && hasGlowFile, mx, my, 0xFF4CC38A);
                boxBtnX = glowBtnX + 68;
            } else {
                glowBtnX = -1000;
                boxBtnX = spinBtnX + 48;
            }
            drawPill(g, font, boxBtnX, by, 54, "▢ Box1x1", showBlockBox, mx, my, 0xFF7FD4FF);
            lightBtnX = boxBtnX + 58;
            String ltLbl = tr("Свет", "Light");
            int ltW = font.width(ltLbl) + 20;
            drawPill(g, font, lightBtnX, by, ltW, "", lightTest, mx, my, 0xFFF0B85B);
            StudioIcons.drawLight(g, lightBtnX + 9.0f, by + 7.0f, 10.0f, lightTest, lightTest ? 0xFFF0B85B : 0xFFE8EDF5);
            g.drawString(font, ltLbl, lightBtnX + 16, by + 3, lightTest ? 0xFFF0B85B : 0xFFE8EDF5, false);
            resetBtnX = lightBtnX + ltW + 4;
            drawPill(g, font, resetBtnX, by, 46, "⟲ Cam", false, mx, my, 0xFF58A6FF);

            String hint = tr("ЛКМ: Орбита · Клик: Выбор куба · ПКМ: Сдвиг · Колесо: Зум",
                    "LMB: Orbit · Click: Select Cube · RMB: Pan · Scroll: Zoom");
            g.drawString(font, hint, vpX + 8, vpY + vpH - 12, 0x888A96AA, false);
        }

        // Нижняя панель таймлайна (для Geo) или текстур/родителя (для Minecraft JSON-модели)
        int botY = vpY + vpH + 4;
        g.fill(vpX, botY, vpX + vpW, y + h - 4, 0xF5121926);
        border(g, vpX, botY, vpW, y + h - 4 - botY, 0xFF28354B);

        clipHits.clear();
        if (isMcMode) {
            playBtnX = -1000;
            speedBtnX = -1000;
            tlX = -1000;
            tlW = 0;
            String parTxt = currentMcModel.parentSpec().isEmpty()
                    ? tr("Формат: Minecraft JSON Model (Blockbench)", "Format: Minecraft JSON Model (Blockbench)")
                    : ("parent: " + currentMcModel.parentSpec());
            g.drawString(font, trim(font, parTxt, vpW - 14), vpX + 8, botY + 7, 0xFF7FD4FF, false);
            int txX = vpX + 8;
            int txY = botY + 23;
            if (currentMcModel.textures().isEmpty()) {
                g.drawString(font, tr("Текстуры не заданы (серый предпросмотр)", "No textures defined (fallback preview)"),
                        txX, txY + 2, 0xFF637085, false);
            } else {
                StringBuilder tsb = new StringBuilder(tr("Текстуры: ", "Textures: "));
                int shown = 0;
                for (var te : currentMcModel.textures().entrySet()) {
                    if (shown > 0) tsb.append(" · ");
                    tsb.append('#').append(te.getKey()).append('=').append(te.getValue());
                    if (++shown >= 4) break;
                }
                if (currentMcModel.textures().size() > 4) {
                    tsb.append(" (+").append(currentMcModel.textures().size() - 4).append(')');
                }
                g.drawString(font, trim(font, tsb.toString(), vpW - 16), txX, txY + 2, 0xFF8A96AA, false);
            }
        } else {
            playBtnX = vpX + 6;
            playBtnY = botY + 5;
            drawPill(g, font, playBtnX, playBtnY, 22, playing ? "⏸" : "▶", playing, mx, my, 0xFF4CC38A);

            speedBtnX = playBtnX + 26;
            String spdTxt = String.format(Locale.ROOT, "%.1fx", animSpeed);
            drawPill(g, font, speedBtnX, playBtnY, 32, spdTxt, animSpeed != 1.0f, mx, my, 0xFFF0B85B);

            tlX = speedBtnX + 38;
            tlY = botY + 8;
            int timeTxtW = 68;
            tlW = Math.max(40, vpW - (tlX - vpX) - timeTxtW - 8);
            g.fill(tlX, tlY, tlX + tlW, tlY + 6, 0xFF233044);
            float prog = clipLen > 0.001f ? Mth.clamp(scrubSec / clipLen, 0f, 1f) : 0f;
            g.fill(tlX, tlY, tlX + Math.round(prog * tlW), tlY + 6, 0xFF58A6FF);
            int kx = tlX + Math.min(tlW - 4, Math.max(0, Math.round(prog * tlW) - 2));
            g.fill(kx, tlY - 2, kx + 5, tlY + 8, 0xFFF0B85B);
            g.drawString(font, String.format(Locale.ROOT, "%.2f/%.2fs", scrubSec, clipLen),
                    tlX + tlW + 6, botY + 7, 0xFF8A96AA, false);

            // Чипы выбора анимаций
            int chipX = vpX + 6;
            int chipY = botY + 23;
            if (clipNames.isEmpty()) {
                g.drawString(font, tr("Нет клипов .animation.json", "No .animation.json clips"), chipX, chipY + 2, 0xFF637085, false);
            } else {
                for (String cn : clipNames) {
                    String shortLbl = cn.contains(".") ? cn.substring(cn.lastIndexOf('.') + 1) : cn;
                    int cw = font.width(shortLbl) + 10;
                    if (chipX + cw > vpX + vpW - 4) break;
                    boolean sel = cn.equals(selectedClip);
                    drawPill(g, font, chipX, chipY, cw, shortLbl, sel, mx, my, 0xFFF0B85B);
                    clipHits.add(new ClipHit(chipX, chipY, cw, 14, cn));
                    chipX += cw + 4;
                }
            }
        }

        // Правая панель инспектора костей/элементов, XYZ-границ и генератора кода
        int rx = vpX + vpW + 4;
        int ry = y + 4;
        int rh = h - 8;
        g.fill(rx, ry, rx + sideW, ry + rh, 0xF5131B28);
        border(g, rx, ry, sideW, rh, 0xFF28354B);
        String inspTitle = isMcMode
                ? tr("◈ 3D JSON Инспектор", "◈ 3D JSON Inspector")
                : tr("◈ 3D Geo Инспектор", "◈ 3D Geo Inspector");
        g.drawString(font, inspTitle, rx + 8, ry + 6, 0xFFF0B85B, false);
        g.fill(rx + 1, ry + 18, rx + sideW - 1, ry + 19, 0xFF28354B);

        int iy = ry + 23;
        g.drawString(font, trim(font, resolvedModelId, sideW - 14), rx + 8, iy, 0xFF58A6FF, false);
        iy += 11;
        if (currentModel != null || currentMcModel != null) {
            if (isMcMode) {
                String st = currentMcModel.elements().size() + tr(" куб. · ", " cubes · ")
                        + currentMcModel.textures().size() + tr(" текст. · ", " tex · ")
                        + currentMcModel.texWidth() + "×" + currentMcModel.texHeight();
                g.drawString(font, trim(font, st, sideW - 14), rx + 8, iy, 0xFF8A96AA, false);
            } else {
                int cubeCnt = currentModel.bonesByName.values().stream().mapToInt(b -> b.cubes.size()).sum();
                String st = currentModel.bonesByName.size() + tr(" кост. · ", " bones · ") + cubeCnt + tr(" куб. · ", " cubes · ")
                        + currentModel.texWidth + "×" + currentModel.texHeight;
                g.drawString(font, trim(font, st, sideW - 14), rx + 8, iy, 0xFF8A96AA, false);
            }
            iy += 13;

            // Блок границ XYZ (в пикселях Blockbench для define block hitbox)
            g.fill(rx + 4, iy, rx + sideW - 4, iy + 56, 0xFF0E1522);
            border(g, rx + 4, iy, sideW - 8, 56, 0xFF293952);
            String selTitle = selectedBone == null ? tr("Границы: Вся модель", "Bounds: All Model")
                    : (isMcMode ? (tr("Куб: #", "Cube: #") + selectedCubeIdx + " " + selectedBone)
                    : (selectedCubeIdx >= 0 ? (tr("Куб: ", "Cube: ") + selectedBone + " #" + selectedCubeIdx)
                    : (tr("Кость: ", "Bone: ") + selectedBone)));
            g.drawString(font, trim(font, selTitle, sideW - 56), rx + 8, iy + 4, 0xFFF0B85B, false);

            resetSelW = 36;
            resetSelX = rx + sideW - resetSelW - 8;
            resetSelY = iy + 2;
            drawPill(g, font, resetSelX, resetSelY, resetSelW, tr("Все", "All"), selectedBone == null, mx, my, 0xFF58A6FF);

            if (activeBounds != null) {
                float px1 = activeBounds[0] * 16f + 8f;
                float py1 = activeBounds[1] * 16f;
                float pz1 = activeBounds[2] * 16f + 8f;
                float px2 = activeBounds[3] * 16f + 8f;
                float py2 = activeBounds[4] * 16f;
                float pz2 = activeBounds[5] * 16f + 8f;
                String sFrom = String.format(Locale.ROOT, tr("От:  %s %s %s", "From: %s %s %s"), fmtNum(px1), fmtNum(py1), fmtNum(pz1));
                String sTo   = String.format(Locale.ROOT, tr("До:  %s %s %s", "To:   %s %s %s"), fmtNum(px2), fmtNum(py2), fmtNum(pz2));
                g.drawString(font, trim(font, sFrom, sideW - 16), rx + 8, iy + 17, 0xFF6EE7B7, false);
                g.drawString(font, trim(font, sTo, sideW - 16), rx + 8, iy + 27, 0xFFFDBA74, false);
                lastHitboxSpec = fmtNum(px1) + " " + fmtNum(py1) + " " + fmtNum(pz1) + " "
                        + fmtNum(px2) + " " + fmtNum(py2) + " " + fmtNum(pz2);
            } else {
                g.drawString(font, tr("От:  —", "From: —"), rx + 8, iy + 17, 0xFF637085, false);
                g.drawString(font, tr("До:  —", "To:   —"), rx + 8, iy + 27, 0xFF637085, false);
            }

            copyHbX = rx + 8;
            copyHbY = iy + 39;
            copyHbW = sideW - 16;
            boolean justCopied = System.currentTimeMillis() < copiedUntilMs;
            String copyLbl = justCopied
                    ? tr("✓ Hitbox скопирован!", "✓ Copied hitbox!")
                    : tr("Копир. hitbox: \"", "Copy hitbox: \"") + lastHitboxSpec + "\"";
            drawPill(g, font, copyHbX, copyHbY, copyHbW, copyLbl, justCopied, mx, my, 0xFF4CC38A);
            iy += 60;

            // Кнопки генерации сниппета в скрипт
            g.drawString(font, "→ " + Messages.get("studio.audio.insert") + ":", rx + 8, iy, 0xFFE8EDF5, false);
            iy += 11;
            insY = iy;
            insBtnW = (sideW - 20) / 2;
            if (isMcMode) {
                insEntX = -1000;
                insArmorX = -1000;
                insBlockX = rx + 6;
                insItemX = insBlockX + insBtnW + 6;
                drawPill(g, font, insBlockX, insY, insBtnW, "+ Block", false, mx, my, 0xFFC678DD);
                drawPill(g, font, insItemX, insY, insBtnW, "+ Item", false, mx, my, 0xFF58A6FF);
                iy += 19;
            } else {
                insEntX = rx + 6;
                insItemX = insEntX + insBtnW + 6;
                drawPill(g, font, insEntX, insY, insBtnW, "+ Entity", false, mx, my, 0xFF4CC38A);
                drawPill(g, font, insItemX, insY, insBtnW, "+ Item", false, mx, my, 0xFF58A6FF);
                drawPill(g, font, insEntX, insY + 16, insBtnW, "+ Armor", false, mx, my, 0xFFF0B85B);
                drawPill(g, font, insItemX, insY + 16, insBtnW, "+ Block", false, mx, my, 0xFFC678DD);
                insArmorX = insEntX;
                insBlockX = insItemX;
                iy += 35;
            }

            g.fill(rx + 4, iy, rx + sideW - 4, iy + 1, 0xFF28354B);
            iy += 5;
            g.drawString(font, isMcMode
                    ? tr("Элементы модели (клик — выбрать):", "Model cubes (click to select):")
                    : tr("Кости и кубы (клик — выбрать):", "Bones & Cubes (click to select):"), rx + 8, iy, 0xFFF0B85B, false);
            iy += 12;

            listHits.clear();
            listLeftX = rx + 2;
            listW = sideW - 4;
            listTopY = iy;
            listBottomY = ry + rh - 4;
            g.enableScissor(listLeftX, listTopY, rx + sideW - 2, listBottomY);
            int rowY = iy - boneScroll;
            if (isMcMode) {
                for (int ci = 0; ci < currentMcModel.elements().size(); ci++) {
                    JsonModel3d.ElementCube c = currentMcModel.elements().get(ci);
                    boolean isSel = selectedBone != null && selectedCubeIdx == ci;
                    if (rowY + 12 >= listTopY && rowY <= listBottomY) {
                        if (isSel) {
                            g.fill(rx + 4, rowY - 1, rx + sideW - 4, rowY + 10, 0xFF243B55);
                        }
                        String lbl = String.format(Locale.ROOT, "▫ #%d %s (%s,%s,%s)",
                                ci, c.name(), fmtNum(c.from()[0]), fmtNum(c.from()[1]), fmtNum(c.from()[2]));
                        g.drawString(font, trim(font, lbl, sideW - 14), rx + 8, rowY,
                                isSel ? 0xFF7FD4FF : 0xFFE8EDF5, false);
                        listHits.add(new ListHit(rx + 4, rowY - 1, sideW - 8, 12, c.name(), ci, false));
                    }
                    rowY += 12;
                }
            } else {
                for (GeoModelData.Bone bone : currentModel.bonesByName.values()) {
                    boolean isBoneSel = bone.name.equals(selectedBone) && selectedCubeIdx < 0;
                    boolean isExpanded = expandedBones.contains(bone.name);
                    if (rowY + 12 >= listTopY && rowY <= listBottomY) {
                        if (isBoneSel) {
                            g.fill(rx + 4, rowY - 1, rx + sideW - 4, rowY + 10, 0xFF1F3248);
                        }
                        String arrow = bone.cubes.isEmpty() ? "· " : (isExpanded ? "▾ " : "▸ ");
                        String bTxt = arrow + bone.name + " (" + bone.cubes.size() + ")";
                        int col = isBoneSel ? 0xFFF0B85B : 0xFFE8EDF5;
                        g.drawString(font, trim(font, bTxt, sideW - 14), rx + 8, rowY, col, false);
                        listHits.add(new ListHit(rx + 4, rowY - 1, sideW - 8, 12, bone.name, -1, !bone.cubes.isEmpty()));
                    }
                    rowY += 12;

                    if (isExpanded) {
                        for (int ci = 0; ci < bone.cubes.size(); ci++) {
                            boolean isCubeSel = bone.name.equals(selectedBone) && selectedCubeIdx == ci;
                            if (rowY + 11 >= listTopY && rowY <= listBottomY) {
                                if (isCubeSel) {
                                    g.fill(rx + 10, rowY - 1, rx + sideW - 4, rowY + 10, 0xFF243B55);
                                }
                                GeoModelData.Cube c = bone.cubes.get(ci);
                                float cx1 = 8f - c.origin()[0] - c.size()[0];
                                float cy1 = c.origin()[1];
                                float cz1 = 8f + c.origin()[2];
                                String cTxt = String.format(Locale.ROOT, "  ▫ #%d (%s,%s,%s)",
                                        ci, fmtNum(cx1), fmtNum(cy1), fmtNum(cz1));
                                g.drawString(font, trim(font, cTxt, sideW - 18), rx + 10, rowY,
                                        isCubeSel ? 0xFF7FD4FF : 0xFFAAB8CC, false);
                                listHits.add(new ListHit(rx + 10, rowY - 1, sideW - 14, 11, bone.name, ci, false));
                            }
                            rowY += 11;
                        }
                    }
                    for (String loc : bone.locators.keySet()) {
                        if (rowY + 12 >= listTopY && rowY <= listBottomY) {
                            g.drawString(font, trim(font, "  ✦ " + loc, sideW - 14), rx + 8, rowY, 0xFF4CC38A, false);
                        }
                        rowY += 12;
                    }
                }
            }
            g.disableScissor();
        }
    }

    private static void renderMcModelInViewport(GuiGraphics g, JsonModel3d.ParsedMcModel model) {
        float h = Math.max(1.0f, model.visibleBoundsHeight());
        float baseScale = Math.min(vpW * 0.44f, (vpH * 0.62f) / Math.max(1.0f, h * 0.72f)) * camZoom;
        float cx = vpX + vpW * 0.5f + camPanX;
        float footY = vpY + vpH * 0.78f + camPanY;

        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, footY, 220.0f);
        pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
        pose.mulPose(Axis.XP.rotationDegrees(camPitch));
        pose.mulPose(Axis.YP.rotationDegrees(camYaw));

        Lighting.setupForEntityInInventory();
        RenderSystem.enableDepthTest();

        List<JsonModel3d.CubeBoundsHit> mcHits = new ArrayList<>();
        int pLight = lightTest ? LightTexture.pack(0, 2) : LightTexture.FULL_BRIGHT;
        float rT = lightTest ? 0.22f : 1f, gT = lightTest ? 0.25f : 1f, bT = lightTest ? 0.34f : 1f;
        JsonModel3d.renderMcModel(model, pose, g.bufferSource(),
                pLight, OverlayTexture.NO_OVERLAY, mcHits, rT, gT, bT);

        for (JsonModel3d.CubeBoundsHit mh : mcHits) {
            cubeScreenHits.add(new CubeScreenHit(mh.name(), mh.index(),
                    mh.sx1(), mh.sy1(), mh.sx2(), mh.sy2(), mh.depthZ(),
                    mh.bx1(), mh.by1(), mh.bz1(), mh.bx2(), mh.by2(), mh.bz2()));
        }

        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (CubeScreenHit hit : cubeScreenHits) {
            boolean matches = selectedBone == null || selectedCubeIdx == hit.cubeIdx;
            if (!matches) continue;
            if (hit.bx1 < minX) minX = hit.bx1;
            if (hit.by1 < minY) minY = hit.by1;
            if (hit.bz1 < minZ) minZ = hit.bz1;
            if (hit.bx2 > maxX) maxX = hit.bx2;
            if (hit.by2 > maxY) maxY = hit.by2;
            if (hit.bz2 > maxZ) maxZ = hit.bz2;
        }
        if (minX <= maxX && minY <= maxY && minZ <= maxZ) {
            activeBounds = new float[]{minX, minY, minZ, maxX, maxY, maxZ};
        }

        VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
        if (showBlockBox) {
            LevelRenderer.renderLineBox(pose, lines, -0.5, 0.0, -0.5, 0.5, 1.0, 0.5, 0.55f, 0.65f, 0.80f, 0.45f);
        }
        if (activeBounds != null) {
            float x1 = activeBounds[0], y1 = activeBounds[1], z1 = activeBounds[2];
            float x2 = activeBounds[3], y2 = activeBounds[4], z2 = activeBounds[5];
            LevelRenderer.renderLineBox(pose, lines, x1, y1, z1, x2, y2, z2, 1.0f, 0.78f, 0.22f, 1.0f);
            float d = 0.035f;
            LevelRenderer.renderLineBox(pose, lines, x1 - d, y1 - d, z1 - d, x1 + d, y1 + d, z1 + d, 0.35f, 0.95f, 0.65f, 1.0f);
            LevelRenderer.renderLineBox(pose, lines, x2 - d, y2 - d, z2 - d, x2 + d, y2 + d, z2 + d, 1.0f, 0.50f, 0.25f, 1.0f);
        }

        g.flush();
        pose.popPose();

        Lighting.setupForFlatItems();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static void renderModelInViewport(GuiGraphics g, GeoModelData.GeoModel model,
                                              GeoModelData.AnimationClip clip, float timeSec,
                                              ResourceLocation tex, ResourceLocation glow) {
        float h = Math.max(1.0f, model.visibleBoundsHeight);
        float baseScale = Math.min(vpW * 0.42f, (vpH * 0.62f) / Math.max(1.0f, h * 0.7f)) * camZoom;
        float cx = vpX + vpW * 0.5f + camPanX;
        float footY = vpY + vpH * 0.80f + camPanY;

        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, footY, 220.0f);
        pose.mulPoseMatrix(new Matrix4f().scaling(baseScale, -baseScale, baseScale));
        pose.mulPose(Axis.XP.rotationDegrees(camPitch));
        pose.mulPose(Axis.YP.rotationDegrees(camYaw));

        Lighting.setupForEntityInInventory();
        RenderSystem.enableDepthTest();
        GeoModelData.MolangVars vars = new GeoModelData.MolangVars(timeSec, timeSec, 0f, 0f, 0f);
        int pLight = lightTest ? LightTexture.pack(0, 2) : LightTexture.FULL_BRIGHT;
        float rT = lightTest ? 0.22f : 1f, gT = lightTest ? 0.25f : 1f, bT = lightTest ? 0.34f : 1f;
        GeoRenderer.renderModel(model, clip, timeSec, vars, pose, g.bufferSource(),
                tex, glow, pLight, OverlayTexture.NO_OVERLAY, rT, gT, bT, 1f, null);

        // Собираем AABB и экранные координаты всех кубов для 3D-пикинга и отрисовки границ
        float effectiveT = clip != null ? clip.effectiveTime(timeSec) : timeSec;
        vars.animTime = effectiveT;
        PoseStack calcModel = new PoseStack();
        Matrix4f screenMat = new Matrix4f(pose.last().pose());
        for (GeoModelData.Bone root : model.rootBones) {
            collectCubeHits(root, clip, effectiveT, vars, calcModel, screenMat);
        }

        // Вычисляем объединённый AABB для выделения (куб, кость или вся модель)
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (CubeScreenHit hit : cubeScreenHits) {
            boolean matches = selectedBone == null
                    || (hit.boneName.equals(selectedBone) && (selectedCubeIdx < 0 || selectedCubeIdx == hit.cubeIdx));
            if (!matches) continue;
            if (hit.bx1 < minX) minX = hit.bx1;
            if (hit.by1 < minY) minY = hit.by1;
            if (hit.bz1 < minZ) minZ = hit.bz1;
            if (hit.bx2 > maxX) maxX = hit.bx2;
            if (hit.by2 > maxY) maxY = hit.by2;
            if (hit.bz2 > maxZ) maxZ = hit.bz2;
        }
        if (minX <= maxX && minY <= maxY && minZ <= maxZ) {
            activeBounds = new float[]{minX, minY, minZ, maxX, maxY, maxZ};
        }

        VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
        if (showBlockBox) {
            LevelRenderer.renderLineBox(pose, lines, -0.5, 0.0, -0.5, 0.5, 1.0, 0.5, 0.55f, 0.65f, 0.80f, 0.45f);
        }
        if (activeBounds != null) {
            float x1 = activeBounds[0], y1 = activeBounds[1], z1 = activeBounds[2];
            float x2 = activeBounds[3], y2 = activeBounds[4], z2 = activeBounds[5];
            LevelRenderer.renderLineBox(pose, lines, x1, y1, z1, x2, y2, z2, 1.0f, 0.78f, 0.22f, 1.0f);
            float d = 0.035f;
            // Угол 1 (From) — зелёный кубик
            LevelRenderer.renderLineBox(pose, lines, x1 - d, y1 - d, z1 - d, x1 + d, y1 + d, z1 + d, 0.35f, 0.95f, 0.65f, 1.0f);
            // Угол 2 (To) — оранжевый кубик
            LevelRenderer.renderLineBox(pose, lines, x2 - d, y2 - d, z2 - d, x2 + d, y2 + d, z2 + d, 1.0f, 0.50f, 0.25f, 1.0f);
        }

        g.flush();
        pose.popPose();

        Lighting.setupForFlatItems();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static void collectCubeHits(GeoModelData.Bone bone, @Nullable GeoModelData.AnimationClip clip,
                                        float tSec, GeoModelData.MolangVars vars,
                                        PoseStack pose, Matrix4f screenMat) {
        pose.pushPose();
        float animRx = 0f, animRy = 0f, animRz = 0f;
        float animPx = 0f, animPy = 0f, animPz = 0f;
        float animSx = 1f, animSy = 1f, animSz = 1f;
        if (clip != null) {
            GeoModelData.BoneAnim ba = clip.boneAnims().get(bone.name);
            if (ba != null) {
                if (ba.rotation() != null) {
                    float[] rv = ba.rotation().sample(tSec, vars, 0f);
                    animRx = rv[0]; animRy = rv[1]; animRz = rv[2];
                }
                if (ba.position() != null) {
                    float[] pv = ba.position().sample(tSec, vars, 0f);
                    animPx = pv[0]; animPy = pv[1]; animPz = pv[2];
                }
                if (ba.scale() != null) {
                    float[] sv = ba.scale().sample(tSec, vars, 1f);
                    animSx = sv[0]; animSy = sv[1]; animSz = sv[2];
                }
            }
        }
        pose.translate(-animPx / 16f, animPy / 16f, animPz / 16f);
        float px = -bone.pivot[0] / 16f;
        float py = bone.pivot[1] / 16f;
        float pz = bone.pivot[2] / 16f;
        pose.translate(px, py, pz);
        float totRx = -(bone.bindRotDeg[0] + animRx);
        float totRy = -(bone.bindRotDeg[1] + animRy);
        float totRz = (bone.bindRotDeg[2] + animRz);
        if (totRz != 0f) pose.mulPose(Axis.ZP.rotationDegrees(totRz));
        if (totRy != 0f) pose.mulPose(Axis.YP.rotationDegrees(totRy));
        if (totRx != 0f) pose.mulPose(Axis.XP.rotationDegrees(totRx));
        if (animSx != 1f || animSy != 1f || animSz != 1f) {
            pose.scale(animSx, animSy, animSz);
        }
        pose.translate(-px, -py, -pz);

        Matrix4f boneMat = pose.last().pose();
        Vector4f vModel = new Vector4f();
        Vector4f vScreen = new Vector4f();

        for (int ci = 0; ci < bone.cubes.size(); ci++) {
            GeoModelData.Cube c = bone.cubes.get(ci);
            Matrix4f cm = new Matrix4f(boneMat);
            float[] rot = c.rotationDeg();
            if (rot[0] != 0f || rot[1] != 0f || rot[2] != 0f) {
                float cpx = -c.pivot()[0] / 16f;
                float cpy = c.pivot()[1] / 16f;
                float cpz = c.pivot()[2] / 16f;
                cm.translate(cpx, cpy, cpz);
                if (rot[2] != 0f) cm.rotateZ((float) Math.toRadians(rot[2]));
                if (rot[1] != 0f) cm.rotateY((float) Math.toRadians(-rot[1]));
                if (rot[0] != 0f) cm.rotateX((float) Math.toRadians(-rot[0]));
                cm.translate(-cpx, -cpy, -cpz);
            }
            float inf = c.inflate();
            float x1 = -(c.origin()[0] + c.size()[0] + inf) / 16f;
            float x2 = -(c.origin()[0] - inf) / 16f;
            float y1 = (c.origin()[1] - inf) / 16f;
            float y2 = (c.origin()[1] + c.size()[1] + inf) / 16f;
            float z1 = (c.origin()[2] - inf) / 16f;
            float z2 = (c.origin()[2] + c.size()[2] + inf) / 16f;

            float bx1 = Float.POSITIVE_INFINITY, by1 = Float.POSITIVE_INFINITY, bz1 = Float.POSITIVE_INFINITY;
            float bx2 = Float.NEGATIVE_INFINITY, by2 = Float.NEGATIVE_INFINITY, bz2 = Float.NEGATIVE_INFINITY;
            float sx1 = Float.POSITIVE_INFINITY, sy1 = Float.POSITIVE_INFINITY;
            float sx2 = Float.NEGATIVE_INFINITY, sy2 = Float.NEGATIVE_INFINITY;
            float depthSum = 0f;

            float[] xs = {x1, x2}, ys = {y1, y2}, zs = {z1, z2};
            for (float x : xs) {
                for (float y : ys) {
                    for (float z : zs) {
                        vModel.set(x, y, z, 1f).mul(cm);
                        if (vModel.x < bx1) bx1 = vModel.x;
                        if (vModel.y < by1) by1 = vModel.y;
                        if (vModel.z < bz1) bz1 = vModel.z;
                        if (vModel.x > bx2) bx2 = vModel.x;
                        if (vModel.y > by2) by2 = vModel.y;
                        if (vModel.z > bz2) bz2 = vModel.z;

                        vScreen.set(vModel).mul(screenMat);
                        if (vScreen.x < sx1) sx1 = vScreen.x;
                        if (vScreen.y < sy1) sy1 = vScreen.y;
                        if (vScreen.x > sx2) sx2 = vScreen.x;
                        if (vScreen.y > sy2) sy2 = vScreen.y;
                        depthSum += vScreen.z;
                    }
                }
            }
            cubeScreenHits.add(new CubeScreenHit(bone.name, ci, sx1, sy1, sx2, sy2, depthSum / 8f,
                    bx1, by1, bz1, bx2, by2, bz2));
        }

        for (GeoModelData.Bone child : bone.children) {
            collectCubeHits(child, clip, tSec, vars, pose, screenMat);
        }
        pose.popPose();
    }

    public static boolean mouseClicked(int mx, int my, int button) {
        pressMx = mx;
        pressMy = my;
        lastMx = mx;
        lastMy = my;
        if (hover(mx, my, spinBtnX, vpY + 6, 44, 14)) { autoSpin = !autoSpin; return true; }
        if (hover(mx, my, glowBtnX, vpY + 6, 64, 14)) { showGlow = !showGlow; return true; }
        if (hover(mx, my, boxBtnX, vpY + 6, 54, 14)) { showBlockBox = !showBlockBox; return true; }
        if (hover(mx, my, lightBtnX, vpY + 6, Math.max(44, resetBtnX - lightBtnX - 4), 14)) { lightTest = !lightTest; return true; }
        if (hover(mx, my, resetBtnX, vpY + 6, 46, 14)) {
            camYaw = 35f; camPitch = 18f; camZoom = 1.0f; camPanX = 0f; camPanY = 0f;
            return true;
        }
        if (hover(mx, my, playBtnX, playBtnY, 22, 14)) { playing = !playing; return true; }
        if (hover(mx, my, speedBtnX, playBtnY, 32, 14)) {
            animSpeed = animSpeed < 0.9f ? 1.0f : (animSpeed < 1.5f ? 2.0f : 0.5f);
            return true;
        }
        if (hover(mx, my, tlX, tlY - 4, tlW, 14)) {
            dragMode = 3;
            scrubToMouse(mx);
            return true;
        }
        if (resetSelW > 0 && hover(mx, my, resetSelX, resetSelY, resetSelW, 14)) {
            selectedBone = null;
            selectedCubeIdx = -1;
            return true;
        }
        if (copyHbW > 0 && hover(mx, my, copyHbX, copyHbY, copyHbW, 14) && !lastHitboxSpec.isEmpty()) {
            String line = "hitbox: \"" + lastHitboxSpec + "\"";
            Minecraft.getInstance().keyboardHandler.setClipboard(line);
            copiedUntilMs = System.currentTimeMillis() + 2000L;
            return true;
        }
        for (ClipHit ch : clipHits) {
            if (hover(mx, my, ch.x, ch.y, ch.w, ch.h)) {
                selectedClip = ch.name;
                scrubSec = 0f;
                playing = true;
                return true;
            }
        }
        for (ListHit lh : listHits) {
            if (hover(mx, my, lh.x, lh.y, lh.w, lh.h)) {
                if (lh.cubeIdx >= 0) {
                    selectedBone = lh.boneName;
                    selectedCubeIdx = lh.cubeIdx;
                } else {
                    if (lh.isToggleArrow) {
                        if (lh.boneName.equals(selectedBone) && selectedCubeIdx < 0) {
                            if (!expandedBones.remove(lh.boneName)) expandedBones.add(lh.boneName);
                        } else {
                            expandedBones.add(lh.boneName);
                        }
                    }
                    selectedBone = lh.boneName;
                    selectedCubeIdx = -1;
                }
                return true;
            }
        }
        if (insBtnW > 0) {
            boolean isMcMode = currentMcModel != null && currentModel == null;
            if (isMcMode) {
                if (hover(mx, my, insBlockX, insY, insBtnW, 14)) { insertDefineSnippet("mc_block"); return true; }
                if (hover(mx, my, insItemX, insY, insBtnW, 14)) { insertDefineSnippet("mc_item"); return true; }
            } else {
                if (hover(mx, my, insEntX, insY, insBtnW, 14)) { insertDefineSnippet("entity"); return true; }
                if (hover(mx, my, insItemX, insY, insBtnW, 14)) { insertDefineSnippet("item"); return true; }
                if (hover(mx, my, insArmorX, insY + 16, insBtnW, 14)) { insertDefineSnippet("armor"); return true; }
                if (hover(mx, my, insBlockX, insY + 16, insBtnW, 14)) { insertDefineSnippet("block"); return true; }
            }
        }
        if (hover(mx, my, vpX, vpY, vpW, vpH)) {
            dragMode = (button == 1 || button == 2) ? 2 : 1;
            return true;
        }
        return false;
    }

    public static boolean mouseDragged(int mx, int my, int button) {
        int dx = mx - lastMx;
        int dy = my - lastMy;
        lastMx = mx;
        lastMy = my;
        if (dragMode == 1) {
            camYaw = (camYaw + dx * 0.85f) % 360f;
            camPitch = Mth.clamp(camPitch + dy * 0.65f, -85f, 85f);
            return true;
        }
        if (dragMode == 2) {
            camPanX = Mth.clamp(camPanX + dx, -220f, 220f);
            camPanY = Mth.clamp(camPanY + dy, -220f, 220f);
            return true;
        }
        if (dragMode == 3) {
            scrubToMouse(mx);
            return true;
        }
        return false;
    }

    public static void mouseReleased() {
        // Короткий клик ЛКМ во вьюпорте без перетаскивания — выбираем куб прямо под курсором!
        if (dragMode == 1 && Math.abs(lastMx - pressMx) <= 3 && Math.abs(lastMy - pressMy) <= 3
                && hover(lastMx, lastMy, vpX, vpY, vpW, vpH)) {
            pickCubeAt(lastMx, lastMy);
        }
        dragMode = 0;
    }

    private static void pickCubeAt(int mx, int my) {
        CubeScreenHit best = null;
        for (CubeScreenHit h : cubeScreenHits) {
            if (mx >= h.sx1 - 2 && mx <= h.sx2 + 2 && my >= h.sy1 - 2 && my <= h.sy2 + 2) {
                if (best == null || h.depthZ > best.depthZ) {
                    best = h;
                }
            }
        }
        if (best != null) {
            selectedBone = best.boneName;
            selectedCubeIdx = best.cubeIdx;
            expandedBones.add(best.boneName);
        } else {
            selectedBone = null;
            selectedCubeIdx = -1;
        }
    }

    public static boolean mouseScrolled(int mx, int my, double delta) {
        if (hover(mx, my, vpX, vpY, vpW, vpH)) {
            camZoom = Mth.clamp(camZoom + (float) delta * 0.12f, 0.25f, 4.0f);
            return true;
        }
        boneScroll = Math.max(0, boneScroll + (delta < 0 ? 18 : -18));
        return true;
    }

    private static void scrubToMouse(int mx) {
        GeoModelData.AnimationClip clip = (currentAnims != null && !selectedClip.isEmpty())
                ? currentAnims.clips().get(selectedClip) : null;
        float len = clip != null && clip.lengthSec() > 0.01f ? clip.lengthSec() : 2.0f;
        float t = Mth.clamp((mx - tlX) / (float) Math.max(1, tlW), 0f, 1f);
        scrubSec = t * len;
        playing = false;
    }

    private static void insertDefineSnippet(String kind) {
        String spec = resolvedModelId;
        String hbLine = !lastHitboxSpec.isEmpty() ? "\thitbox: \"" + lastHitboxSpec + "\"\n" : "";
        String snippet = switch (kind) {
            case "mc_block" -> "define block " + spec.replace(":block/", ":") + ":\n"
                    + "\tname: \"&eCustom Block\"\n"
                    + "\tfacing: horizontal\n"
                    + "\tmodel: \"" + spec + "\"\n"
                    + hbLine;
            case "mc_item" -> "define item " + spec.replace(":item/", ":") + ":\n"
                    + "\tname: \"&bCustom Item\"\n"
                    + "\tmodel: \"" + spec + "\"\n";
            case "item" -> "define item " + spec + ":\n"
                    + "\tname: \"&b3D Item\"\n"
                    + "\tmodel: \"" + spec + "\"\n"
                    + "\ttexture: \"" + spec + "\"\n"
                    + "\tidle_animation: \"idle\"\n";
            case "armor" -> "define armor " + spec + ":\n"
                    + "\tname: \"&d3D Helmet\"\n"
                    + "\tslot: helmet\n"
                    + "\tdefense: 4\n"
                    + "\tmodel: \"" + spec + "\"\n"
                    + "\ttexture: \"" + spec + "\"\n";
            case "block" -> "define block " + spec + ":\n"
                    + "\tname: \"&e3D Block\"\n"
                    + "\tfacing: horizontal\n"
                    + "\tmodel: \"" + spec + "\"\n"
                    + "\ttexture: \"" + spec + "\"\n"
                    + hbLine
                    + "\tidle_animation: \"idle\"\n";
            default -> "define entity " + spec + ":\n"
                    + "\tname: \"&63D Guardian\"\n"
                    + "\tai: hostile\n"
                    + "\thealth: 80\n"
                    + "\tdamage: 8\n"
                    + "\tmodel: \"" + spec + "\"\n"
                    + "\ttexture: \"" + spec + "\"\n"
                    + "\tidle_animation: \"idle\"\n"
                    + "\twalk_animation: \"walk\"\n"
                    + "\tattack_animation: \"attack\"\n";
        };
        StudioAudioPlayer.insertIntoLastScriptOrClipboard(snippet);
    }

    private static String fmtNum(float v) {
        float rounded = Math.round(v * 100f) / 100f;
        if (Math.abs(rounded) < 0.005f) rounded = 0f;
        if (Math.abs(rounded - Math.round(rounded)) < 0.005f) {
            return Integer.toString(Math.round(rounded));
        }
        return String.format(Locale.ROOT, "%.2f", rounded).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static void drawPill(GuiGraphics g, Font font, int x, int y, int w, String label,
                                 boolean active, int mx, int my, int accent) {
        boolean hot = hover(mx, my, x, y, w, 14);
        int bg1 = active ? 0xFF243A56 : (hot ? 0xFF22314A : 0xFF161F30);
        int bg2 = active ? 0xFF1A2B42 : (hot ? 0xFF182438 : 0xFF101724);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, 14, 4.0f, bg1, bg2, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, 14, 4.0f, 1.0f, active || hot ? accent : 0xFF2B364A, 0xFF2B364A);
        String shown = trim(font, label, w - 4);
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + 3, active || hot ? accent : 0xFFE8EDF5, false);
    }

    private static String trim(Font font, String s, int maxW) {
        if (font.width(s) <= maxW) return s;
        return font.plainSubstrByWidth(s, Math.max(8, maxW - 6)) + "..";
    }

    private static void border(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x, y, x + w, y + 1, c);
        g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c);
        g.fill(x + w - 1, y, x + w, y + h, c);
    }

    private static boolean hover(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
