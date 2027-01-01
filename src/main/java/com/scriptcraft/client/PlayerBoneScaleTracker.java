package com.scriptcraft.client;

import com.scriptcraft.client.StudioAnimModel.AnimDoc;
import com.scriptcraft.client.StudioAnimModel.BoneId;
import com.scriptcraft.client.StudioAnimModel.Channel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Централизованное хранилище активных масштабов костей ({@code Scale X/Y/Z}) игрока
 * для 3D-анимаций ScriptCraft.
 * Не зависит от классов PlayerAnimator, поэтому безопасно используется из {@code PlayerModelMixin}
 * и {@code PlayerRendererMixin} даже если PlayerAnimator не установлен.
 */
@OnlyIn(Dist.CLIENT)
public final class PlayerBoneScaleTracker {

    public static final class BoneScaleSample {
        public final float[] scales = new float[BoneId.values().length * 3];

        public BoneScaleSample() {
            reset();
        }

        public void reset() {
            for (int i = 0; i < scales.length; i++) {
                scales[i] = 1.0f;
            }
        }

        public void set(BoneId bone, float sx, float sy, float sz) {
            int o = bone.ordinal() * 3;
            scales[o] = sx;
            scales[o + 1] = sy;
            scales[o + 2] = sz;
        }

        public float sx(BoneId b) { return scales[b.ordinal() * 3]; }
        public float sy(BoneId b) { return scales[b.ordinal() * 3 + 1]; }
        public float sz(BoneId b) { return scales[b.ordinal() * 3 + 2]; }

        public boolean isIdentity() {
            for (float v : scales) {
                if (Math.abs(v - 1.0f) > 0.001f) return false;
            }
            return true;
        }
    }

    private static final Map<UUID, BoneScaleSample> ACTIVE = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> ANIMATED_ENTITIES = ConcurrentHashMap.newKeySet();
    private static volatile @Nullable BoneScaleSample previewOverride = null;

    private PlayerBoneScaleTracker() {
    }

    public static void setPreviewSample(@Nullable AnimDoc doc, float tick) {
        if (doc == null || !doc.hasAnyScaleKeys()) {
            previewOverride = null;
            return;
        }
        BoneScaleSample sample = new BoneScaleSample();
        fillFromDoc(sample, doc, tick);
        previewOverride = sample;
    }

    public static void setPreviewSampleBlended(AnimDoc fromDoc, float fromTick,
                                               AnimDoc toDoc, float toTick, float blend01) {
        if ((fromDoc == null || !fromDoc.hasAnyScaleKeys()) && (toDoc == null || !toDoc.hasAnyScaleKeys())) {
            previewOverride = null;
            return;
        }
        BoneScaleSample sample = new BoneScaleSample();
        float t = Math.max(0f, Math.min(1f, blend01));
        for (BoneId b : BoneId.values()) {
            float sx0 = fromDoc != null ? fromDoc.eval(b, Channel.SCALE_X, fromTick) : 1f;
            float sy0 = fromDoc != null ? fromDoc.eval(b, Channel.SCALE_Y, fromTick) : 1f;
            float sz0 = fromDoc != null ? fromDoc.eval(b, Channel.SCALE_Z, fromTick) : 1f;
            float sx1 = toDoc != null ? toDoc.eval(b, Channel.SCALE_X, toTick) : 1f;
            float sy1 = toDoc != null ? toDoc.eval(b, Channel.SCALE_Y, toTick) : 1f;
            float sz1 = toDoc != null ? toDoc.eval(b, Channel.SCALE_Z, toTick) : 1f;
            sample.set(b, clampScale(lerp(sx0, sx1, t)), clampScale(lerp(sy0, sy1, t)), clampScale(lerp(sz0, sz1, t)));
        }
        previewOverride = sample;
    }

    public static void clearPreviewSample() {
        previewOverride = null;
    }

    public static void updateEntity(UUID uuid, @Nullable AnimDoc doc, float tick) {
        if (uuid == null) return;
        if (doc == null) {
            ANIMATED_ENTITIES.remove(uuid);
            ACTIVE.remove(uuid);
            return;
        }
        ANIMATED_ENTITIES.add(uuid);
        if (!doc.hasAnyScaleKeys()) {
            ACTIVE.remove(uuid);
            return;
        }
        BoneScaleSample sample = ACTIVE.computeIfAbsent(uuid, k -> new BoneScaleSample());
        fillFromDoc(sample, doc, tick);
    }

    public static void updateEntityFadeOut(UUID uuid, @Nullable AnimDoc doc, float holdTick, float fadeToIdentity01) {
        if (uuid == null) return;
        if (doc == null || !doc.hasAnyScaleKeys()) {
            ACTIVE.remove(uuid);
            return;
        }
        float t = Math.max(0f, Math.min(1f, fadeToIdentity01));
        if (t >= 0.999f) {
            ACTIVE.remove(uuid);
            return;
        }
        BoneScaleSample sample = ACTIVE.computeIfAbsent(uuid, k -> new BoneScaleSample());
        for (BoneId b : BoneId.values()) {
            float sx = lerp(doc.eval(b, Channel.SCALE_X, holdTick), 1.0f, t);
            float sy = lerp(doc.eval(b, Channel.SCALE_Y, holdTick), 1.0f, t);
            float sz = lerp(doc.eval(b, Channel.SCALE_Z, holdTick), 1.0f, t);
            sample.set(b, clampScale(sx), clampScale(sy), clampScale(sz));
        }
    }

    public static void updateEntityBlended(UUID uuid, AnimDoc fromDoc, float fromTick,
                                           AnimDoc toDoc, float toTick, float blend01) {
        if (uuid == null) return;
        if (!fromDoc.hasAnyScaleKeys() && !toDoc.hasAnyScaleKeys()) {
            ACTIVE.remove(uuid);
            return;
        }
        BoneScaleSample sample = ACTIVE.computeIfAbsent(uuid, k -> new BoneScaleSample());
        float t = Math.max(0f, Math.min(1f, blend01));
        for (BoneId b : BoneId.values()) {
            float sx = lerp(fromDoc.eval(b, Channel.SCALE_X, fromTick), toDoc.eval(b, Channel.SCALE_X, toTick), t);
            float sy = lerp(fromDoc.eval(b, Channel.SCALE_Y, fromTick), toDoc.eval(b, Channel.SCALE_Y, toTick), t);
            float sz = lerp(fromDoc.eval(b, Channel.SCALE_Z, fromTick), toDoc.eval(b, Channel.SCALE_Z, toTick), t);
            sample.set(b, clampScale(sx), clampScale(sy), clampScale(sz));
        }
    }

    public static void clearEntity(UUID uuid) {
        if (uuid != null) {
            ACTIVE.remove(uuid);
            ANIMATED_ENTITIES.remove(uuid);
        }
    }

    public static void clearAll() {
        ACTIVE.clear();
        ANIMATED_ENTITIES.clear();
        previewOverride = null;
    }

    public static boolean isEntityAnimated(@Nullable LivingEntity entity) {
        if (entity == null) return false;
        return ANIMATED_ENTITIES.contains(entity.getUUID());
    }

    @Nullable
    public static BoneScaleSample sampleFor(@Nullable LivingEntity entity) {
        BoneScaleSample pv = previewOverride;
        if (pv != null) {
            return pv;
        }
        if (entity == null) {
            return null;
        }
        return ACTIVE.get(entity.getUUID());
    }

    public static void applyToPlayerModel(PlayerModel<?> model, @Nullable LivingEntity entity) {
        BoneScaleSample s = sampleFor(entity);
        if (s == null || s.isIdentity()) {
            resetModelScales(model);
            return;
        }
        float bsx = s.sx(BoneId.BODY);
        float bsy = s.sy(BoneId.BODY);
        float bsz = s.sz(BoneId.BODY);

        applyPartPair(model.head, model.hat, bsx * s.sx(BoneId.HEAD), bsy * s.sy(BoneId.HEAD), bsz * s.sz(BoneId.HEAD));
        applyPartPair(model.body, model.jacket, bsx * s.sx(BoneId.TORSO), bsy * s.sy(BoneId.TORSO), bsz * s.sz(BoneId.TORSO));
        applyPartPair(model.rightArm, model.rightSleeve, bsx * s.sx(BoneId.RIGHT_ARM), bsy * s.sy(BoneId.RIGHT_ARM), bsz * s.sz(BoneId.RIGHT_ARM));
        applyPartPair(model.leftArm, model.leftSleeve, bsx * s.sx(BoneId.LEFT_ARM), bsy * s.sy(BoneId.LEFT_ARM), bsz * s.sz(BoneId.LEFT_ARM));
        applyPartPair(model.rightLeg, model.rightPants, bsx * s.sx(BoneId.RIGHT_LEG), bsy * s.sy(BoneId.RIGHT_LEG), bsz * s.sz(BoneId.RIGHT_LEG));
        applyPartPair(model.leftLeg, model.leftPants, bsx * s.sx(BoneId.LEFT_LEG), bsy * s.sy(BoneId.LEFT_LEG), bsz * s.sz(BoneId.LEFT_LEG));
    }

    public static void resetModelScales(PlayerModel<?> model) {
        applyPartPair(model.head, model.hat, 1f, 1f, 1f);
        applyPartPair(model.body, model.jacket, 1f, 1f, 1f);
        applyPartPair(model.rightArm, model.rightSleeve, 1f, 1f, 1f);
        applyPartPair(model.leftArm, model.leftSleeve, 1f, 1f, 1f);
        applyPartPair(model.rightLeg, model.rightPants, 1f, 1f, 1f);
        applyPartPair(model.leftLeg, model.leftPants, 1f, 1f, 1f);
    }

    public static void applyToFirstPersonArm(ModelPart arm, ModelPart sleeve, @Nullable LivingEntity player, boolean rightHand) {
        BoneScaleSample s = sampleFor(player);
        if (s == null || s.isIdentity()) {
            applyPartPair(arm, sleeve, 1f, 1f, 1f);
            return;
        }
        BoneId b = rightHand ? BoneId.RIGHT_ARM : BoneId.LEFT_ARM;
        applyPartPair(arm, sleeve,
                s.sx(BoneId.BODY) * s.sx(b),
                s.sy(BoneId.BODY) * s.sy(b),
                s.sz(BoneId.BODY) * s.sz(b));
    }

    private static void applyPartPair(ModelPart inner, ModelPart outer, float sx, float sy, float sz) {
        inner.xScale = sx;
        inner.yScale = sy;
        inner.zScale = sz;
        outer.xScale = sx;
        outer.yScale = sy;
        outer.zScale = sz;
    }

    private static void fillFromDoc(BoneScaleSample out, AnimDoc doc, float tick) {
        for (BoneId b : BoneId.values()) {
            out.set(b,
                    clampScale(doc.eval(b, Channel.SCALE_X, tick)),
                    clampScale(doc.eval(b, Channel.SCALE_Y, tick)),
                    clampScale(doc.eval(b, Channel.SCALE_Z, tick)));
        }
    }

    private static float clampScale(float v) {
        return Math.max(0.05f, Math.min(8.0f, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
