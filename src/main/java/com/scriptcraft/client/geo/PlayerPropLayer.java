package com.scriptcraft.client.geo;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.scriptcraft.network.PropAttachPacket;
import com.scriptcraft.script.runtime.ItemStacks;
import com.scriptcraft.script.runtime.PropManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Слой рендера 3D-аттачей (Props) на костях игроков и фейковых NPC (обновлён в v1.4.6):
 * - привязывает любые .geo.json модели (с анимациями и _glowmask.png) или предметы к голове, торсу, рукам и ногам;
 * - поддерживает кадрирование отдельных костей модели ({@code bones "b1,b2"});
 * - поддерживает автоматический и ручной риггинг одной модели на все 6 частей тела ({@code rigged} / {@code to all} + {@code map}),
 *   чтобы плечи брони двигались с руками, шлем — с головой, а поножи — с ногами;
 * - захватывает точные матрицы 3D-костей для визуального Gizmo-редактора в ScriptCraft Studio.
 */
@OnlyIn(Dist.CLIENT)
public class PlayerPropLayer<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {

    private static final String[] VISIBLE_LIMBS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"};

    public record ClientProp(
            String slotId,
            String bone,
            boolean itemMode,
            String modelOrItem,
            String texture,
            String animation,
            float ox, float oy, float oz,
            float rx, float ry, float rz,
            float scale,
            String boneFilter,
            String rigMap,
            String animFile,
            float animSpeed,
            String animMode,
            boolean fullBright,
            String glowTexture,
            int tintColor
    ) {
        public ClientProp(String slotId, String bone, boolean itemMode, String modelOrItem, String texture, String animation,
                          float ox, float oy, float oz, float rx, float ry, float rz, float scale) {
            this(slotId, bone, itemMode, modelOrItem, texture, animation, ox, oy, oz, rx, ry, rz, scale,
                    "", "", "", 1.0f, "auto", false, "", 0xFFFFFFFF);
        }

        public ClientProp(String slotId, String bone, boolean itemMode, String modelOrItem, String texture, String animation,
                          float ox, float oy, float oz, float rx, float ry, float rz, float scale,
                          String boneFilter, String rigMap) {
            this(slotId, bone, itemMode, modelOrItem, texture, animation, ox, oy, oz, rx, ry, rz, scale,
                    boneFilter, rigMap, "", 1.0f, "auto", false, "", 0xFFFFFFFF);
        }

        public ClientProp {
            boneFilter = boneFilter == null ? "" : boneFilter.strip();
            rigMap = rigMap == null ? "" : rigMap.strip();
            animFile = animFile == null ? "" : animFile.strip();
            animSpeed = Float.isFinite(animSpeed) ? Math.max(0f, Math.min(10f, animSpeed)) : 1.0f;
            animMode = PropManager.normalizeAnimMode(animMode);
            glowTexture = glowTexture == null ? "" : glowTexture.strip();
        }
    }

    /** Точные 2D-проекции осей X/Y/Z выбранного пропа, снятые прямо с матрицы ModelPart в рендерере игрока. */
    public static final class StudioGizmoCapture {
        public boolean valid;
        public float originX, originY;
        public final float[] tipX = new float[3];
        public final float[] tipY = new float[3];
        public final float[] dirX = new float[3];
        public final float[] dirY = new float[3];
        public final float[] pxPerBlock = new float[3];
        public final Matrix4f preRotMatrix = new Matrix4f();
        public final Matrix4f postRotMatrix = new Matrix4f();

        public void reset() {
            valid = false;
        }

        void capture(Matrix4f preRot, Matrix4f postRot) {
            this.preRotMatrix.set(preRot);
            this.postRotMatrix.set(postRot);
            Vector4f o = preRot.transform(new Vector4f(0f, 0f, 0f, 1f));
            this.originX = o.x;
            this.originY = o.y;
            float[][] unitOffsets = {
                    {-1f, 0f, 0f}, // +ox (вправо от центра модели)
                    {0f, 1f, 0f},  // +oy (вверх)
                    {0f, 0f, 1f}   // +oz (назад / к спине)
            };
            float[][] fallbackDir = {{1f, 0f}, {0f, -1f}, {0f, 1f}};
            for (int i = 0; i < 3; i++) {
                Vector4f p = preRot.transform(new Vector4f(unitOffsets[i][0], unitOffsets[i][1], unitOffsets[i][2], 1f));
                float vx = p.x - o.x;
                float vy = p.y - o.y;
                float len = (float) Math.hypot(vx, vy);
                pxPerBlock[i] = len;
                if (len > 0.01f) {
                    dirX[i] = vx / len;
                    dirY[i] = vy / len;
                } else {
                    dirX[i] = fallbackDir[i][0];
                    dirY[i] = fallbackDir[i][1];
                }
                float arrowLen = Math.max(18f, Math.min(44f, len * 0.62f));
                tipX[i] = originX + dirX[i] * arrowLen;
                tipY[i] = originY + dirY[i] * arrowLen;
            }
            this.valid = true;
        }

        public void projectPreRot(float lx, float ly, float lz, float[] outXY) {
            Vector4f p = preRotMatrix.transform(new Vector4f(lx, ly, lz, 1f));
            outXY[0] = p.x;
            outXY[1] = p.y;
        }

        public void projectPostRot(float lx, float ly, float lz, float[] outXY) {
            Vector4f p = postRotMatrix.transform(new Vector4f(lx, ly, lz, 1f));
            outXY[0] = p.x;
            outXY[1] = p.y;
        }
    }

    private static final Map<UUID, Map<String, ClientProp>> CLIENT_PROPS = new ConcurrentHashMap<>();
    private static final Map<String, Long> ATTACH_START_MS = new ConcurrentHashMap<>();

    private static volatile List<ClientProp> studioPreviewProps = null;
    private static volatile String studioActiveSlotId = null;
    private static volatile StudioGizmoCapture studioCapture = null;
    private static volatile long studioAnimStartMs = System.currentTimeMillis();
    private static volatile boolean studioAnimPaused = false;
    private static volatile float studioPausedElapsedSec = 0f;
    private static volatile boolean studioHideProps = false;

    public PlayerPropLayer(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    public static void setStudioHideProps(boolean hide) {
        studioHideProps = hide;
    }

    public static boolean hasClientProps(@Nullable UUID uuid) {
        if (uuid == null) return false;
        Map<String, ClientProp> m = CLIENT_PROPS.get(uuid);
        return m != null && !m.isEmpty();
    }

    public static void restartStudioAnim() {
        studioAnimStartMs = System.currentTimeMillis();
        studioPausedElapsedSec = 0f;
    }

    public static void setStudioAnimPaused(boolean paused) {
        if (paused && !studioAnimPaused) {
            studioPausedElapsedSec = Math.max(0f, (System.currentTimeMillis() - studioAnimStartMs) / 1000.0f);
        } else if (!paused && studioAnimPaused) {
            studioAnimStartMs = System.currentTimeMillis() - (long) (studioPausedElapsedSec * 1000.0f);
        }
        studioAnimPaused = paused;
    }

    public static boolean isStudioAnimPaused() {
        return studioAnimPaused;
    }

    public static void beginStudioPreview(List<ClientProp> props, @Nullable String activeSlotId,
                                          @Nullable StudioGizmoCapture capture) {
        if (capture != null) capture.reset();
        studioPreviewProps = props;
        studioActiveSlotId = activeSlotId;
        studioCapture = capture;
    }

    public static void endStudioPreview() {
        studioPreviewProps = null;
        studioActiveSlotId = null;
        studioCapture = null;
    }

    public static void handlePacket(PropAttachPacket p) {
        switch (p.action()) {
            case PropAttachPacket.CLEAR_ALL -> {
                CLIENT_PROPS.clear();
                ATTACH_START_MS.clear();
            }
            case PropAttachPacket.CLEAR_ENTITY -> {
                CLIENT_PROPS.remove(p.targetUuid());
                String pfx = p.targetUuid().toString() + "|";
                ATTACH_START_MS.keySet().removeIf(k -> k.startsWith(pfx));
            }
            case PropAttachPacket.DETACH -> {
                Map<String, ClientProp> m = CLIENT_PROPS.get(p.targetUuid());
                if (m != null) {
                    m.remove(p.slotId());
                    if (m.isEmpty()) CLIENT_PROPS.remove(p.targetUuid());
                }
                ATTACH_START_MS.remove(p.targetUuid().toString() + "|" + p.slotId());
            }
            case PropAttachPacket.ATTACH -> {
                CLIENT_PROPS
                        .computeIfAbsent(p.targetUuid(), u -> new ConcurrentHashMap<>())
                        .put(p.slotId(), new ClientProp(
                                p.slotId(), p.bone(), p.itemMode(), p.modelOrItem(), p.texture(), p.animation(),
                                p.ox(), p.oy(), p.oz(), p.rx(), p.ry(), p.rz(), p.scale(),
                                p.boneFilter(), p.rigMap(), p.animFile(), p.animSpeed(),
                                p.animMode(), p.fullBright(), p.glowTexture(), p.tintColor()));
                ATTACH_START_MS.put(p.targetUuid().toString() + "|" + p.slotId(), System.currentTimeMillis());
            }
            default -> {
            }
        }
    }

    public static void clearAll() {
        CLIENT_PROPS.clear();
        ATTACH_START_MS.clear();
    }

    /** Возвращает итоговое распределение каждой кости .geo.json по частям тела (используется и рендером, и Studio UI). */
    public static Map<String, String> resolveBoneLimbMap(GeoModelData.GeoModel model, @Nullable String rigMapRaw) {
        Map<String, String> overrides = PropManager.parseRigMap(rigMapRaw);
        Map<String, String> resolved = new LinkedHashMap<>();
        if (model == null) return resolved;
        for (GeoModelData.Bone root : model.rootBones) {
            assignBoneLimbsDfs(root, null, overrides, resolved);
        }
        return resolved;
    }

    private static void assignBoneLimbsDfs(GeoModelData.Bone bone, @Nullable String parentLimb,
                                           Map<String, String> overrides, Map<String, String> out) {
        String key = bone.name.toLowerCase(Locale.ROOT);
        String explicit = overrides.get(key);
        String limb;
        if (explicit != null) {
            limb = explicit;
        } else if (parentLimb == null) {
            limb = PropManager.autoMapGeoBoneToLimb(bone.name);
        } else if ("off".equals(parentLimb)) {
            limb = "off";
        } else {
            String specific = detectSpecificLimb(bone.name);
            limb = specific != null ? specific : parentLimb;
        }
        out.put(key, limb);
        for (GeoModelData.Bone child : bone.children) {
            assignBoneLimbsDfs(child, limb, overrides, out);
        }
    }

    @Nullable
    private static String detectSpecificLimb(String geoBoneName) {
        String mapped = PropManager.autoMapGeoBoneToLimb(geoBoneName);
        if (!"body".equals(mapped)) return mapped;
        if (geoBoneName == null) return null;
        String n = geoBoneName.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (n.equals("body") || n.equals("torso") || n.equals("chest") || n.equals("chestplate")
                || n.equals("armorbody") || n.equals("pelvis") || n.equals("waist")) {
            return "body";
        }
        return null;
    }

    private static boolean isPlayerRigCoordinates(GeoModelData.GeoModel model) {
        for (GeoModelData.Bone b : model.bonesByName.values()) {
            if (b.pivot != null && b.pivot.length >= 2 && b.pivot[1] >= 8f) return true;
            for (GeoModelData.Cube c : b.cubes) {
                if (c.origin() != null && c.size() != null && c.origin().length >= 2 && c.size().length >= 2) {
                    if (c.origin()[1] + c.size()[1] >= 10f) return true;
                }
            }
        }
        return false;
    }

    private static ModelPart partForLimb(HumanoidModel<?> humanoid, String limb) {
        return switch (limb) {
            case "head" -> humanoid.head;
            case "right_arm" -> humanoid.rightArm;
            case "left_arm" -> humanoid.leftArm;
            case "right_leg" -> humanoid.rightLeg;
            case "left_leg" -> humanoid.leftLeg;
            default -> humanoid.body;
        };
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, T entity,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        if (studioHideProps) {
            return;
        }
        List<ClientProp> preview = studioPreviewProps;
        Collection<ClientProp> props;
        boolean inStudio = (preview != null);
        if (inStudio) {
            props = preview;
        } else {
            Map<String, ClientProp> map = CLIENT_PROPS.get(entity.getUUID());
            if (map == null || map.isEmpty()) return;
            props = map.values();
        }

        M humanoid = this.getParentModel();
        long nowMs = System.currentTimeMillis();
        float defaultLifeSec = inStudio
                ? (studioAnimPaused ? studioPausedElapsedSec : Math.max(0f, (nowMs - studioAnimStartMs) / 1000.0f))
                : ((entity.tickCount + partialTick) / 20.0f);
        String activeSlot = inStudio ? studioActiveSlotId : null;
        StudioGizmoCapture capture = inStudio ? studioCapture : null;

        for (ClientProp prop : props) {
            float rawElapsedSec = defaultLifeSec;
            if (!inStudio) {
                Long startMs = ATTACH_START_MS.get(entity.getUUID().toString() + "|" + prop.slotId());
                if (startMs != null) {
                    rawElapsedSec = Math.max(0f, (nowMs - startMs) / 1000.0f);
                }
            }
            boolean captureThis = capture != null && activeSlot != null && activeSlot.equalsIgnoreCase(prop.slotId());
            if (!prop.itemMode() && PropManager.BONE_ALL.equals(prop.bone())) {
                renderRiggedProp(poseStack, buffer, packedLight, humanoid, prop, rawElapsedSec, netHeadYaw, headPitch,
                        captureThis ? capture : null);
            } else {
                renderSingleBoneProp(poseStack, buffer, packedLight, entity, humanoid, prop, rawElapsedSec, netHeadYaw, headPitch,
                        captureThis ? capture : null);
            }
        }
    }

    private record ResolvedAnim(@Nullable GeoModelData.AnimationClip clip, float animTimeSec) {
    }

    private static ResolvedAnim resolvePropAnimation(ClientProp prop, float rawElapsedSec) {
        if (prop.animation().isBlank()) {
            return new ResolvedAnim(null, rawElapsedSec);
        }
        String fileSpec = !prop.animFile().isBlank() ? prop.animFile() : prop.modelOrItem();
        GeoModelData.AnimationFile af = GeoRenderer.resolveAnimations(fileSpec);
        if (af == null && !prop.animFile().isBlank()) {
            af = GeoRenderer.resolveAnimations(prop.modelOrItem());
        }
        if (af == null) {
            return new ResolvedAnim(null, rawElapsedSec);
        }
        GeoModelData.AnimationClip clip = af.find(prop.animation());
        if (clip == null) {
            return new ResolvedAnim(null, rawElapsedSec);
        }
        float speed = Math.max(0f, Math.min(10f, prop.animSpeed()));
        float animSec = rawElapsedSec * speed;
        GeoModelData.LoopMode mode = switch (prop.animMode()) {
            case "loop" -> GeoModelData.LoopMode.LOOP;
            case "once" -> GeoModelData.LoopMode.ONCE;
            case "hold" -> GeoModelData.LoopMode.HOLD_LAST;
            default -> clip.loopMode();
        };
        if (mode != clip.loopMode()) {
            clip = new GeoModelData.AnimationClip(clip.name(), mode, clip.lengthSec(),
                    clip.boneAnims(), clip.particleEffects(), clip.soundEffects());
        }
        if (clip.isFinished(animSec)) {
            return new ResolvedAnim(null, animSec);
        }
        return new ResolvedAnim(clip, animSec);
    }

    private static @Nullable ResourceLocation resolvePropGlow(ClientProp prop, String texSpec) {
        if (!prop.glowTexture().isBlank()) {
            return GeoRenderer.resolveTexture(prop.glowTexture(), prop.modelOrItem(), "entity");
        }
        return GeoRenderer.resolveGlowTexture(texSpec, prop.modelOrItem(), "entity");
    }

    private static float[] argbToRgba(int argb) {
        float a = ((argb >>> 24) & 0xFF) / 255f;
        if (a <= 0.001f) a = 1f;
        float r = ((argb >>> 16) & 0xFF) / 255f;
        float g = ((argb >>> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        return new float[]{r, g, b, a};
    }

    private void renderSingleBoneProp(PoseStack poseStack, MultiBufferSource buffer, int packedLight, T entity,
                                      M humanoid, ClientProp prop, float lifeSec, float netHeadYaw, float headPitch,
                                      @Nullable StudioGizmoCapture capture) {
        ModelPart part = partForLimb(humanoid, prop.bone());
        if (!part.visible) return;

        poseStack.pushPose();
        part.translateAndRotate(poseStack);
        // Переходим в правую систему координат GeoRenderer (+X влево модели / вправо на экране, +Y вверх, -Z вперёд)
        poseStack.scale(-1f, -1f, 1f);
        // Смещение задаётся в пикселях (16 px = 1 блок): +X вправо от центра, +Y вверх, +Z назад (к спине), -Z вперёд
        poseStack.translate(-prop.ox() / 16f, prop.oy() / 16f, prop.oz() / 16f);
        Matrix4f preRot = capture != null ? new Matrix4f(poseStack.last().pose()) : null;
        if (prop.rz() != 0f) poseStack.mulPose(Axis.ZP.rotationDegrees(prop.rz()));
        if (prop.ry() != 0f) poseStack.mulPose(Axis.YP.rotationDegrees(prop.ry()));
        if (prop.rx() != 0f) poseStack.mulPose(Axis.XP.rotationDegrees(prop.rx()));
        if (capture != null && preRot != null) {
            capture.capture(preRot, poseStack.last().pose());
        }
        if (prop.scale() != 1.0f) {
            poseStack.scale(prop.scale(), prop.scale(), prop.scale());
        }

        if (prop.itemMode()) {
            ItemStack stack = ItemStacks.tryCreate(prop.modelOrItem(), 1);
            if (!stack.isEmpty()) {
                int effLight = prop.fullBright() ? net.minecraft.client.renderer.LightTexture.FULL_BRIGHT : packedLight;
                Minecraft.getInstance().getItemRenderer().renderStatic(
                        entity, stack, ItemDisplayContext.FIXED, false,
                        poseStack, buffer, entity.level(), effLight, OverlayTexture.NO_OVERLAY, entity.getId());
            }
        } else {
            GeoModelData.GeoModel model = GeoRenderer.resolveModel(prop.modelOrItem());
            if (model != null) {
                String texSpec = prop.texture().isBlank() ? prop.modelOrItem() : prop.texture();
                ResourceLocation tex = GeoRenderer.resolveTexture(texSpec, prop.modelOrItem(), "entity");
                ResourceLocation glowTex = resolvePropGlow(prop, texSpec);
                ResolvedAnim ra = resolvePropAnimation(prop, lifeSec);
                int effLight = prop.fullBright() ? net.minecraft.client.renderer.LightTexture.FULL_BRIGHT : packedLight;
                float[] rgba = argbToRgba(prop.tintColor());
                GeoModelData.MolangVars vars = new GeoModelData.MolangVars(ra.animTimeSec(), lifeSec, 0f, headPitch, netHeadYaw);
                Set<String> filter = PropManager.parseBoneFilter(prop.boneFilter());
                if (filter.isEmpty()) {
                    GeoRenderer.renderModel(model, ra.clip(), ra.animTimeSec(), vars, poseStack, buffer,
                            tex, glowTex, effLight, OverlayTexture.NO_OVERLAY, rgba[0], rgba[1], rgba[2], rgba[3], null);
                } else {
                    List<GeoModelData.Bone> targets = new ArrayList<>();
                    for (GeoModelData.Bone root : model.rootBones) {
                        collectFilteredBonesDfs(root, filter, targets);
                    }
                    if (!targets.isEmpty()) {
                        GeoRenderer.renderBoneSubset(model, targets, null, ra.clip(), ra.animTimeSec(), vars, poseStack, buffer,
                                tex, glowTex, effLight, OverlayTexture.NO_OVERLAY, rgba[0], rgba[1], rgba[2], rgba[3]);
                    }
                }
            }
        }
        poseStack.popPose();
    }

    private static void collectFilteredBonesDfs(GeoModelData.Bone bone, Set<String> filter, List<GeoModelData.Bone> out) {
        if (filter.contains(bone.name.toLowerCase(Locale.ROOT))) {
            out.add(bone);
            return; // дочерние кости отрисуются вместе с родителем
        }
        for (GeoModelData.Bone child : bone.children) {
            collectFilteredBonesDfs(child, filter, out);
        }
    }

    private void renderRiggedProp(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                                  M humanoid, ClientProp prop, float lifeSec, float netHeadYaw, float headPitch,
                                  @Nullable StudioGizmoCapture capture) {
        // Захватываем гизмо по центру торса, чтобы стрелки двигали/крутили весь костюм
        if (capture != null && humanoid.body.visible) {
            poseStack.pushPose();
            humanoid.body.translateAndRotate(poseStack);
            poseStack.scale(-1f, -1f, 1f);
            poseStack.translate(-prop.ox() / 16f, prop.oy() / 16f - 0.35f, prop.oz() / 16f);
            Matrix4f preRot = new Matrix4f(poseStack.last().pose());
            if (prop.rz() != 0f) poseStack.mulPose(Axis.ZP.rotationDegrees(prop.rz()));
            if (prop.ry() != 0f) poseStack.mulPose(Axis.YP.rotationDegrees(prop.ry()));
            if (prop.rx() != 0f) poseStack.mulPose(Axis.XP.rotationDegrees(prop.rx()));
            capture.capture(preRot, poseStack.last().pose());
            poseStack.popPose();
        }

        GeoModelData.GeoModel model = GeoRenderer.resolveModel(prop.modelOrItem());
        if (model == null) return;

        Map<String, String> boneLimb = resolveBoneLimbMap(model, prop.rigMap());
        Set<String> filter = PropManager.parseBoneFilter(prop.boneFilter());
        Map<String, List<GeoModelData.Bone>> limbTargets = new LinkedHashMap<>();
        Map<String, Set<String>> limbStopChildren = new LinkedHashMap<>();
        for (String limb : VISIBLE_LIMBS) {
            limbTargets.put(limb, new ArrayList<>());
            limbStopChildren.put(limb, new HashSet<>());
        }
        for (GeoModelData.Bone root : model.rootBones) {
            collectRiggedTargetsDfs(root, null, false, boneLimb, filter, limbTargets, limbStopChildren);
        }

        String texSpec = prop.texture().isBlank() ? prop.modelOrItem() : prop.texture();
        ResourceLocation tex = GeoRenderer.resolveTexture(texSpec, prop.modelOrItem(), "entity");
        ResourceLocation glowTex = resolvePropGlow(prop, texSpec);
        ResolvedAnim ra = resolvePropAnimation(prop, lifeSec);
        int effLight = prop.fullBright() ? net.minecraft.client.renderer.LightTexture.FULL_BRIGHT : packedLight;
        float[] rgba = argbToRgba(prop.tintColor());
        GeoModelData.MolangVars vars = new GeoModelData.MolangVars(ra.animTimeSec(), lifeSec, 0f, headPitch, netHeadYaw);
        boolean rigCoords = isPlayerRigCoordinates(model);

        for (String limb : VISIBLE_LIMBS) {
            List<GeoModelData.Bone> targets = limbTargets.get(limb);
            if (targets == null || targets.isEmpty()) continue;
            ModelPart part = partForLimb(humanoid, limb);
            if (!part.visible) continue;

            poseStack.pushPose();
            part.translateAndRotate(poseStack);
            poseStack.scale(-1f, -1f, 1f);
            poseStack.translate(-prop.ox() / 16f, prop.oy() / 16f, prop.oz() / 16f);
            if (prop.rz() != 0f) poseStack.mulPose(Axis.ZP.rotationDegrees(prop.rz()));
            if (prop.ry() != 0f) poseStack.mulPose(Axis.YP.rotationDegrees(prop.ry()));
            if (prop.rx() != 0f) poseStack.mulPose(Axis.XP.rotationDegrees(prop.rx()));
            if (prop.scale() != 1.0f) {
                poseStack.scale(prop.scale(), prop.scale(), prop.scale());
            }
            if (rigCoords) {
                float[] anc = PropManager.limbAnchorPivot(limb);
                poseStack.translate(anc[0] / 16f, -anc[1] / 16f, -anc[2] / 16f);
            }
            Set<String> stops = limbStopChildren.get(limb);
            GeoRenderer.renderBoneSubset(model, targets, (stops == null || stops.isEmpty()) ? null : stops,
                    ra.clip(), ra.animTimeSec(), vars, poseStack, buffer, tex, glowTex,
                    effLight, OverlayTexture.NO_OVERLAY, rgba[0], rgba[1], rgba[2], rgba[3]);
            poseStack.popPose();
        }
    }

    private static void collectRiggedTargetsDfs(
            GeoModelData.Bone bone,
            @Nullable String parentLimb,
            boolean parentRendered,
            Map<String, String> boneLimb,
            Set<String> filter,
            Map<String, List<GeoModelData.Bone>> limbTargets,
            Map<String, Set<String>> limbStopChildren
    ) {
        String key = bone.name.toLowerCase(Locale.ROOT);
        String myLimb = boneLimb.getOrDefault(key, "body");
        boolean matchesFilter = filter.isEmpty() || parentRendered || filter.contains(key);
        boolean myVisible = matchesFilter && !"off".equals(myLimb) && limbTargets.containsKey(myLimb);

        if (!myVisible) {
            if (parentRendered && parentLimb != null && limbStopChildren.containsKey(parentLimb)) {
                limbStopChildren.get(parentLimb).add(key);
            }
            for (GeoModelData.Bone child : bone.children) {
                collectRiggedTargetsDfs(child, myLimb, false, boneLimb, filter, limbTargets, limbStopChildren);
            }
            return;
        }

        boolean sameLimbAsParent = parentRendered && myLimb.equals(parentLimb);
        if (!sameLimbAsParent) {
            limbTargets.get(myLimb).add(bone);
            if (parentRendered && parentLimb != null && limbStopChildren.containsKey(parentLimb)) {
                limbStopChildren.get(parentLimb).add(key);
            }
        }
        for (GeoModelData.Bone child : bone.children) {
            collectRiggedTargetsDfs(child, myLimb, true, boneLimb, filter, limbTargets, limbStopChildren);
        }
    }
}
