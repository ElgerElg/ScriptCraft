package com.scriptcraft.client;

import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.firstPerson.FirstPersonConfiguration;
import dev.kosmx.playerAnim.api.firstPerson.FirstPersonMode;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.api.layered.modifier.SpeedModifier;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.data.gson.AnimationSerializing;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Изолированный мост к PlayerAnimator (+ Bendy-lib).
 * Класс загружается ТОЛЬКО если установлен мод {@code playeranimator}.
 * Поддерживает как стандартные {@link KeyframeAnimation}, так и расширенные {@link StudioAnimModel.AnimDoc}
 * с Catmull-Rom сглаживанием ({@code SMOOTH}), масштабом костей ({@code Scale X/Y/Z}) и плавными
 * кроссфейд-переходами между анимациями ({@code nextAnimation} + {@code transitionTicks}).
 */
@OnlyIn(Dist.CLIENT)
public final class PlayerAnimBridge {
    @SuppressWarnings("removal")
    private static final ResourceLocation LAYER_ID = new ResourceLocation(ScriptCraft.MODID, "script_anim");
    @SuppressWarnings("removal")
    private static final ResourceLocation STUDIO_LAYER_ID = new ResourceLocation(ScriptCraft.MODID, "studio_preview");
    private static final Map<ResourceLocation, KeyframeAnimation> CACHE = new HashMap<>();
    private static final Map<ResourceLocation, StudioAnimModel.AnimDoc> DOC_CACHE = new HashMap<>();
    private static final Map<ModifierLayer<?>, SpeedModifier> SPEED_MODIFIERS = new WeakHashMap<>();
    /** Активные ScriptDocAnimation по UUID игрока — для мгновенного отключения динамического хитбокса при stop/fade. */
    private static final Map<UUID, ScriptDocAnimation> ACTIVE_DOC_ANIMS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final StudioLivePreview STUDIO_PREVIEW = new StudioLivePreview();
    private static boolean registered = false;

    private PlayerAnimBridge() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(
                LAYER_ID,
                42,
                player -> {
                    SpeedModifier speed = new SpeedModifier(1.0f);
                    ModifierLayer<IAnimation> layer = new ModifierLayer<>(null, speed);
                    SPEED_MODIFIERS.put(layer, speed);
                    return layer;
                });
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(
                STUDIO_LAYER_ID,
                1000,
                player -> new ModifierLayer<>(null));
    }

    public static void invalidateCache() {
        CACHE.clear();
        DOC_CACHE.clear();
    }

    /** Кэширует документ анимации из редактора Студии для мгновенного воспроизведения и переходов. */
    public static void cacheDoc(@Nullable StudioAnimModel.AnimDoc doc) {
        if (doc == null) return;
        ResourceLocation id = ResourceLocation.tryBuild(doc.namespace, doc.fileName);
        if (id != null) {
            DOC_CACHE.put(id, doc);
            CACHE.remove(id);
        }
    }

    // --- Быстрый живой предпросмотр 3D-редактора в Студии (без пересоздания слоёв на каждом кадре) ---

    public static void beginViewportPreview(StudioAnimModel.AnimDoc doc, float tick, boolean firstPerson) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || doc == null) return;
        ModifierLayer<IAnimation> layer = getLayerById(mc.player, STUDIO_LAYER_ID);
        if (layer == null) return;
        STUDIO_PREVIEW.doc = doc;
        STUDIO_PREVIEW.tick = tick;
        STUDIO_PREVIEW.blendDoc = null;
        STUDIO_PREVIEW.blendTick = 0f;
        STUDIO_PREVIEW.blendWeight = 0f;
        STUDIO_PREVIEW.firstPerson = firstPerson;
        STUDIO_PREVIEW.active = true;
        PlayerBoneScaleTracker.setPreviewSample(doc, tick);
        if (layer.getAnimation() != STUDIO_PREVIEW) {
            layer.setAnimation(STUDIO_PREVIEW);
        }
    }

    /** Живой предпросмотр плавного перехода (кроссфейда) между двумя анимациями в 3D-окне Студии. */
    public static void beginBlendedViewportPreview(StudioAnimModel.AnimDoc fromDoc, float fromTick,
                                                   StudioAnimModel.AnimDoc toDoc, float toTick,
                                                   float blend01, boolean firstPerson) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || fromDoc == null) return;
        if (toDoc == null || blend01 <= 0.001f) {
            beginViewportPreview(fromDoc, fromTick, firstPerson);
            return;
        }
        if (blend01 >= 0.999f) {
            beginViewportPreview(toDoc, toTick, firstPerson);
            return;
        }
        ModifierLayer<IAnimation> layer = getLayerById(mc.player, STUDIO_LAYER_ID);
        if (layer == null) return;
        STUDIO_PREVIEW.doc = fromDoc;
        STUDIO_PREVIEW.tick = fromTick;
        STUDIO_PREVIEW.blendDoc = toDoc;
        STUDIO_PREVIEW.blendTick = toTick;
        STUDIO_PREVIEW.blendWeight = smootherstep(Math.max(0f, Math.min(1f, blend01)));
        STUDIO_PREVIEW.firstPerson = firstPerson;
        STUDIO_PREVIEW.active = true;
        PlayerBoneScaleTracker.setPreviewSampleBlended(fromDoc, fromTick, toDoc, toTick, STUDIO_PREVIEW.blendWeight);
        if (layer.getAnimation() != STUDIO_PREVIEW) {
            layer.setAnimation(STUDIO_PREVIEW);
        }
    }

    public static void endViewportPreview() {
        STUDIO_PREVIEW.active = false;
        STUDIO_PREVIEW.blendDoc = null;
        STUDIO_PREVIEW.blendWeight = 0f;
        PlayerBoneScaleTracker.clearPreviewSample();
        FirstPersonMode.setFirstPersonPass(false);
    }

    public static void setFirstPersonPass(boolean pass) {
        FirstPersonMode.setFirstPersonPass(pass);
    }

    public static boolean isStudioPreviewActive() {
        return STUDIO_PREVIEW.active;
    }

    public static void clearStudioPreview() {
        STUDIO_PREVIEW.active = false;
        STUDIO_PREVIEW.doc = null;
        STUDIO_PREVIEW.blendDoc = null;
        STUDIO_PREVIEW.blendWeight = 0f;
        PlayerBoneScaleTracker.clearPreviewSample();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ModifierLayer<IAnimation> layer = getLayerById(mc.player, STUDIO_LAYER_ID);
            if (layer != null && layer.getAnimation() != null) {
                layer.setAnimation(null);
            }
        }
    }

    /** Проиграть текущую редактируемую в Студии анимацию прямо на локальном игроке в мире (включая Scale, SMOOTH и автопереход). */
    public static void playInMemoryOnLocalPlayer(StudioAnimModel.AnimDoc doc, boolean firstPerson, float speed) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || doc == null) return;
        clearStudioPreview();
        cacheDoc(doc);
        ModifierLayer<IAnimation> layer = getLayerById(mc.player, LAYER_ID);
        if (layer == null) return;
        SpeedModifier speedMod = SPEED_MODIFIERS.get(layer);
        if (speedMod != null) {
            speedMod.speed = Math.max(0.05f, Math.min(10.0f, speed));
        }
        ScriptDocAnimation docAnim = new ScriptDocAnimation(mc.player.getUUID(), doc, firstPerson, false, true);
        layer.setAnimation(docAnim);
    }

    /** Остановить тестовую (и любую активную) анимацию на локальном игроке вне меню. */
    public static void stopOnLocalPlayer() {
        clearStudioPreview();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            stop(mc.player.getUUID(), 3);
        }
    }

    // --- Конвертация StudioAnimModel.AnimDoc <-> KeyframeAnimation / JSON ---

    public static KeyframeAnimation buildKeyframeAnimation(StudioAnimModel.AnimDoc doc) {
        KeyframeAnimation.AnimationBuilder builder = new KeyframeAnimation.AnimationBuilder(AnimationFormat.JSON_EMOTECRAFT);
        String safeName = StudioAnimModel.safeResourceSlug(doc.fileName, StudioAnimModel.safeResourceSlug(doc.displayName, "anim"));
        builder.name = safeName;
        builder.extraData.put("name", safeName);
        if (doc.displayName != null && !doc.displayName.isBlank()) {
            builder.extraData.put("title", doc.displayName);
        }
        builder.author = doc.author == null || doc.author.isBlank() ? "ScriptCraft" : doc.author;
        builder.description = doc.description == null ? "" : doc.description;
        builder.uuid = doc.uuid != null ? doc.uuid : UUID.randomUUID();
        builder.beginTick = Math.max(0, doc.beginTick);
        builder.endTick = Math.max(1, doc.endTick);
        builder.stopTick = Math.max(builder.endTick + 1, doc.stopTick);
        builder.extraData.put("loopMode", doc.loopMode.name());
        if (doc.hasNextAnimation()) {
            builder.extraData.put("nextAnimation", doc.nextAnimation.trim());
            builder.extraData.put("transitionTicks", Math.max(0, doc.transitionTicks));
        }
        switch (doc.loopMode) {
            case ONCE -> {
                builder.isLooped = false;
                builder.returnTick = 0;
            }
            case HOLD_LAST -> {
                builder.isLooped = true;
                builder.returnTick = builder.endTick;
            }
            case LOOP -> {
                builder.isLooped = true;
                builder.returnTick = Math.max(0, Math.min(builder.endTick - 1, doc.returnTick));
            }
        }
        builder.isEasingBefore = doc.easingBefore;

        for (StudioAnimModel.BoneId bone : StudioAnimModel.BoneId.values()) {
            KeyframeAnimation.StateCollection sc = builder.getPart(bone.partKey);
            if (sc == null) continue;
            populateState(sc.pitch, doc, bone, StudioAnimModel.Channel.ROT_X, true);
            populateState(sc.yaw, doc, bone, StudioAnimModel.Channel.ROT_Y, true);
            populateState(sc.roll, doc, bone, StudioAnimModel.Channel.ROT_Z, true);
            populateState(sc.x, doc, bone, StudioAnimModel.Channel.POS_X, false);
            populateState(sc.y, doc, bone, StudioAnimModel.Channel.POS_Y, false);
            populateState(sc.z, doc, bone, StudioAnimModel.Channel.POS_Z, false);
            if (sc.isBendable() && bone.bendable) {
                populateState(sc.bendDirection, doc, bone, StudioAnimModel.Channel.BEND_DIR, true);
                populateState(sc.bend, doc, bone, StudioAnimModel.Channel.BEND_ANG, true);
            }
        }
        return builder.build();
    }

    private static void populateState(KeyframeAnimation.StateCollection.State state,
                                      StudioAnimModel.AnimDoc doc,
                                      StudioAnimModel.BoneId bone,
                                      StudioAnimModel.Channel ch,
                                      boolean angle) {
        if (state == null) return;
        var map = doc.track(bone, ch);
        if (map.isEmpty()) {
            state.setEnabled(false);
            return;
        }
        state.setEnabled(true);
        for (StudioAnimModel.KeyPoint kp : map.values()) {
            float raw = angle
                    ? (float) Math.toRadians(kp.value())
                    : StudioAnimModel.uiPosToEngine(bone, ch, kp.value(), state.defaultValue);
            Ease ease = toKosmxEase(kp.ease());
            state.addKeyFrame(kp.tick(), raw, ease);
        }
    }

    public static String serializeDoc(StudioAnimModel.AnimDoc doc) {
        cacheDoc(doc);
        KeyframeAnimation anim = buildKeyframeAnimation(doc);
        ResourceLocation id = ResourceLocation.tryBuild(doc.namespace, doc.fileName);
        if (id != null) {
            CACHE.put(id, anim);
        }
        return AnimationSerializing.serializeAnimation(anim);
    }

    public static boolean deserializeInto(String json, StudioAnimModel.AnimDoc out) {
        List<KeyframeAnimation> list = AnimationSerializing.deserializeAnimation(new StringReader(json));
        if (list == null || list.isEmpty()) {
            return false;
        }
        KeyframeAnimation anim = list.get(0);
        out.clearTracks();
        out.beginTick = Math.max(0, anim.beginTick);
        out.endTick = Math.max(1, anim.endTick);
        out.stopTick = Math.max(out.endTick + 1, anim.stopTick);
        out.looped = anim.isInfinite;
        out.returnTick = Math.max(0, anim.returnToTick);
        String rawLm = anim.extraData != null && anim.extraData.get("loopMode") instanceof String s ? s : null;
        out.loopMode = StudioAnimModel.LoopMode.parse(rawLm, out.looped, out.returnTick, out.endTick);
        out.looped = out.loopMode != StudioAnimModel.LoopMode.ONCE;
        out.easingBefore = anim.isEasingBefore;
        out.uuid = anim.getUuid();
        out.nextAnimation = "";
        out.transitionTicks = 6;
        if (anim.extraData != null) {
            Object t = anim.extraData.get("title");
            Object n = anim.extraData.get("name");
            if (t instanceof String s && !s.isBlank()) out.displayName = s;
            else if (n instanceof String s && !s.isBlank()) out.displayName = s;
            Object a = anim.extraData.get("author");
            if (a instanceof String s && !s.isBlank()) out.author = s;
            Object d = anim.extraData.get("description");
            if (d instanceof String s) out.description = s;
            Object next = anim.extraData.get("nextAnimation");
            if (next instanceof String s) out.nextAnimation = s.trim();
            Object tt = anim.extraData.get("transitionTicks");
            if (tt instanceof Number num) out.transitionTicks = Math.max(0, Math.min(200, num.intValue()));
        }
        for (StudioAnimModel.BoneId bone : StudioAnimModel.BoneId.values()) {
            KeyframeAnimation.StateCollection sc = anim.getPart(bone.partKey);
            if (sc == null) continue;
            extractState(sc.pitch, out, bone, StudioAnimModel.Channel.ROT_X, true);
            extractState(sc.yaw, out, bone, StudioAnimModel.Channel.ROT_Y, true);
            extractState(sc.roll, out, bone, StudioAnimModel.Channel.ROT_Z, true);
            extractState(sc.x, out, bone, StudioAnimModel.Channel.POS_X, false);
            extractState(sc.y, out, bone, StudioAnimModel.Channel.POS_Y, false);
            extractState(sc.z, out, bone, StudioAnimModel.Channel.POS_Z, false);
            if (bone.bendable) {
                extractState(sc.bendDirection, out, bone, StudioAnimModel.Channel.BEND_DIR, true);
                extractState(sc.bend, out, bone, StudioAnimModel.Channel.BEND_ANG, true);
            }
        }
        out.normalizeToEasingBefore();
        return true;
    }

    private static void extractState(KeyframeAnimation.StateCollection.State state,
                                     StudioAnimModel.AnimDoc out,
                                     StudioAnimModel.BoneId bone,
                                     StudioAnimModel.Channel ch,
                                     boolean angle) {
        if (state == null || !state.isEnabled()) return;
        List<KeyframeAnimation.KeyFrame> kfs = state.getKeyFrames();
        if (kfs == null || kfs.isEmpty()) return;
        for (KeyframeAnimation.KeyFrame kf : kfs) {
            float uiVal = angle
                    ? (float) Math.toDegrees(kf.value)
                    : StudioAnimModel.enginePosToUi(bone, ch, kf.value, state.defaultValue);
            StudioAnimModel.EaseCurve ease = kf.ease == null
                    ? StudioAnimModel.EaseCurve.LINEAR
                    : StudioAnimModel.EaseCurve.parse(kf.ease.name());
            out.putKey(bone, ch, kf.tick, uiVal, ease);
        }
    }

    private static Ease toKosmxEase(StudioAnimModel.EaseCurve curve) {
        if (curve == null) return Ease.LINEAR;
        if (curve == StudioAnimModel.EaseCurve.SMOOTH) return Ease.INOUTSINE;
        try {
            return Ease.valueOf(curve.name());
        } catch (IllegalArgumentException e) {
            return Ease.LINEAR;
        }
    }

    private static float smootherstep(float x) {
        float t = Math.max(0f, Math.min(1f, x));
        return t * t * t * (t * (t * 6f - 15f) + 10f);
    }

    private static Vec3f evalDocTransform(StudioAnimModel.AnimDoc d, StudioAnimModel.BoneId bone,
                                          TransformType type, float t, Vec3f value0) {
        if (d == null || bone == null || !d.isBoneVisible(bone)) return value0;
        boolean boneAnimated = d.boneHasAnyKeys(bone);
        return switch (type) {
            case POSITION -> {
                float[] tr = d.evalComposedTransform(bone, t);
                if (tr[6] < 0.5f) yield value0;
                yield new Vec3f(tr[0], tr[1], tr[2]);
            }
            case ROTATION -> {
                float[] tr = d.evalComposedTransform(bone, t);
                if (tr[7] < 0.5f) {
                    // Совместимость с Emotecraft fullyEnableParts(): если кость анимирована по позиции/изгибу,
                    // но не по повороту (кроме головы — она остаётся следить за камерой), фиксируем 0 вместо ванильной походки.
                    if (boneAnimated && bone != StudioAnimModel.BoneId.HEAD && bone != StudioAnimModel.BoneId.BODY) {
                        yield Vec3f.ZERO;
                    }
                    yield value0;
                }
                yield new Vec3f(tr[3], tr[4], tr[5]);
            }
            case BEND -> {
                if (!bone.bendable) yield value0;
                boolean bodyHasBend = d.hasKeys(StudioAnimModel.BoneId.BODY, StudioAnimModel.Channel.BEND_DIR)
                        || d.hasKeys(StudioAnimModel.BoneId.BODY, StudioAnimModel.Channel.BEND_ANG);
                boolean torsoHasBend = d.hasKeys(StudioAnimModel.BoneId.TORSO, StudioAnimModel.Channel.BEND_DIR)
                        || d.hasKeys(StudioAnimModel.BoneId.TORSO, StudioAnimModel.Channel.BEND_ANG);
                // BipedEntityModelMixin поворачивает голову и руки только по getBend("body"), а AnimationApplier
                // складывает torso+body для груди. Если изгиб задан на torso (без body), направляем его в body,
                // чтобы верхняя часть тела и грудь гнулись синхронно 1x без разрыва шеи/плеч!
                if (bone == StudioAnimModel.BoneId.BODY && !bodyHasBend && torsoHasBend) {
                    float[] b = d.evalBend(StudioAnimModel.BoneId.TORSO, t);
                    yield new Vec3f((float) Math.toRadians(b[0]), (float) Math.toRadians(b[1]), 0f);
                }
                if (bone == StudioAnimModel.BoneId.TORSO && !bodyHasBend && torsoHasBend) {
                    yield Vec3f.ZERO;
                }
                boolean hd = d.hasKeys(bone, StudioAnimModel.Channel.BEND_DIR);
                boolean ha = d.hasKeys(bone, StudioAnimModel.Channel.BEND_ANG);
                if (!hd && !ha) yield value0;
                float[] b = d.evalBend(bone, t);
                yield new Vec3f((float) Math.toRadians(b[0]), (float) Math.toRadians(b[1]), 0f);
            }
        };
    }

    private static Vec3f lerpTransform(TransformType type, Vec3f a, Vec3f b, float w) {
        if (w <= 0.0001f) return a;
        if (w >= 0.9999f) return b;
        if (type == TransformType.BEND) {
            float[] bl = StudioAnimModel.AnimDoc.blendBendDeg(
                    (float) Math.toDegrees(a.getX()), (float) Math.toDegrees(a.getY()),
                    (float) Math.toDegrees(b.getX()), (float) Math.toDegrees(b.getY()), w);
            return new Vec3f((float) Math.toRadians(bl[0]), (float) Math.toRadians(bl[1]), 0f);
        }
        return lerpVec3f(a, b, w);
    }

    private static Vec3f lerpVec3f(Vec3f a, Vec3f b, float w) {
        if (w <= 0.0001f) return a;
        if (w >= 0.9999f) return b;
        return new Vec3f(
                a.getX() + (b.getX() - a.getX()) * w,
                a.getY() + (b.getY() - a.getY()) * w,
                a.getZ() + (b.getZ() - a.getZ()) * w);
    }

    /**
     * Игровой проигрыватель {@link StudioAnimModel.AnimDoc} с полной поддержкой:
     * 1) Catmull-Rom сглаживания {@code SMOOTH};
     * 2) Масштабирования костей {@code Scale X/Y/Z} через {@link PlayerBoneScaleTracker};
     * 3) Автоматического плавного кроссфейд-перехода к {@code nextAnimation} по завершении {@code ONCE}-анимации;
     * 4) Мягкого возврата в ванильную позу между {@code endTick} и {@code stopTick}.
     */
    private static final class ScriptDocAnimation implements IAnimation {
        private static final FirstPersonConfiguration FP_CFG = new FirstPersonConfiguration(true, true, true, true);
        private static final int MAX_CHAIN_DEPTH = 16;

        @Nullable
        private final UUID playerUuid;
        private final boolean showFirstPerson;
        private final boolean firstPersonOnly;

        private StudioAnimModel.AnimDoc currentDoc;
        private float tick = 0f;
        private boolean active = true;
        /** Активное сглаживание при циклическом повторе (после первого прохода endTick -> returnTick). */
        private boolean loopStarted = false;
        private float loopBlendElapsed = -1f;
        private int loopBlendDur = 0;

        // Состояние плавного перехода (кроссфейда) к nextAnimation
        @Nullable
        private StudioAnimModel.AnimDoc nextDoc = null;
        private float fromHoldTick = 0f;
        private float nextTick = 0f;
        private float transitionElapsed = 0f;
        private int transitionDuration = 0;
        private int chainDepth = 0;

        private final boolean applyHitbox;
        private volatile boolean hitboxDetached = false;

        ScriptDocAnimation(@Nullable UUID playerUuid, StudioAnimModel.AnimDoc doc,
                           boolean showFirstPerson, boolean firstPersonOnly) {
            this(playerUuid, doc, showFirstPerson, firstPersonOnly, true);
        }

        ScriptDocAnimation(@Nullable UUID playerUuid, StudioAnimModel.AnimDoc doc,
                           boolean showFirstPerson, boolean firstPersonOnly, boolean applyHitbox) {
            this.playerUuid = playerUuid;
            this.currentDoc = doc;
            this.showFirstPerson = showFirstPerson;
            this.firstPersonOnly = firstPersonOnly;
            this.applyHitbox = applyHitbox;
            this.tick = Math.max(0, doc.beginTick);
            if (playerUuid != null) {
                PlayerBoneScaleTracker.updateEntity(playerUuid, doc, this.tick);
                syncClientHitbox(this.tick);
            }
        }

        void detachHitbox() {
            this.hitboxDetached = true;
        }

        private void syncClientHitbox(float evalTick) {
            if (!applyHitbox || hitboxDetached || playerUuid == null) return;
            AbstractClientPlayer p = findPlayer(playerUuid);
            if (p == null) return;
            if (!active || currentDoc == null) {
                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(playerUuid, p);
                return;
            }
            if (nextDoc != null) {
                if (!currentDoc.dynamicHitbox && !nextDoc.dynamicHitbox) {
                    com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(playerUuid, p);
                    return;
                }
                float w = smootherstep(Math.min(1f, transitionElapsed / Math.max(1f, transitionDuration)));
                var a = currentDoc.dynamicHitbox
                        ? com.scriptcraft.script.runtime.PlayerAnimHitboxManager.computeBox(currentDoc.asHitboxSource(), fromHoldTick, p.yBodyRot)
                        : new com.scriptcraft.script.runtime.PlayerAnimHitboxManager.HitboxBox(-0.3, 0.0, -0.3, 0.3, 1.8, 0.3, 1.62f);
                var b = nextDoc.dynamicHitbox
                        ? com.scriptcraft.script.runtime.PlayerAnimHitboxManager.computeBox(nextDoc.asHitboxSource(), wrapOrClampTick(nextDoc, nextTick), p.yBodyRot)
                        : new com.scriptcraft.script.runtime.PlayerAnimHitboxManager.HitboxBox(-0.3, 0.0, -0.3, 0.3, 1.8, 0.3, 1.62f);
                var blended = new com.scriptcraft.script.runtime.PlayerAnimHitboxManager.HitboxBox(
                        a.minX() + (b.minX() - a.minX()) * w,
                        a.minY() + (b.minY() - a.minY()) * w,
                        a.minZ() + (b.minZ() - a.minZ()) * w,
                        a.maxX() + (b.maxX() - a.maxX()) * w,
                        a.maxY() + (b.maxY() - a.maxY()) * w,
                        a.maxZ() + (b.maxZ() - a.maxZ()) * w,
                        a.eyeHeight() + (b.eyeHeight() - a.eyeHeight()) * w);
                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.updateClientBox(p, blended);
                return;
            }
            if (!currentDoc.dynamicHitbox) {
                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(playerUuid, p);
                return;
            }
            var box = com.scriptcraft.script.runtime.PlayerAnimHitboxManager.computeBox(
                    currentDoc.asHitboxSource(), wrapOrClampTick(currentDoc, evalTick), p.yBodyRot);
            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.updateClientBox(p, box);
        }

        private static float wrapOrClampTick(StudioAnimModel.AnimDoc d, float rawTick) {
            int end = Math.max(1, d.endTick);
            return switch (d.loopMode) {
                case LOOP -> {
                    int ret = Math.max(0, Math.min(end - 1, d.returnTick));
                    if (rawTick <= end) yield rawTick;
                    int span = Math.max(1, end - ret);
                    yield ret + ((rawTick - ret) % span);
                }
                case HOLD_LAST -> Math.min(rawTick, end);
                case ONCE -> Math.min(rawTick, end);
            };
        }

        @Override
        public void tick() {
            if (!active) return;

            if (nextDoc != null) {
                transitionElapsed += 1f;
                nextTick = advanceTickForDoc(nextDoc, nextTick + 1f);
                if (transitionElapsed >= Math.max(1, transitionDuration)) {
                    currentDoc = nextDoc;
                    tick = nextTick;
                    nextDoc = null;
                    transitionElapsed = 0f;
                    transitionDuration = 0;
                    loopStarted = false;
                    loopBlendElapsed = -1f;
                    loopBlendDur = 0;
                }
                syncClientHitbox(tick);
                return;
            }

            tick += 1f;
            int end = Math.max(1, currentDoc.endTick);
            int stop = Math.max(end + 1, currentDoc.stopTick);

            switch (currentDoc.loopMode) {
                case LOOP -> {
                    int ret = Math.max(0, Math.min(end - 1, currentDoc.returnTick));
                    if (loopBlendElapsed >= 0f) {
                        loopBlendElapsed += 1f;
                        if (loopBlendElapsed >= Math.max(1, loopBlendDur)) {
                            loopBlendElapsed = -1f;
                            loopBlendDur = 0;
                        }
                    }
                    if (tick > end) {
                        int span = Math.max(1, end - ret);
                        tick = ret + ((tick - ret) % span);
                        loopStarted = true;
                        if (currentDoc.hasLoopBlend()) {
                            loopBlendElapsed = 0f;
                            loopBlendDur = currentDoc.effectiveLoopBlendTicks();
                        }
                    }
                }
                case HOLD_LAST -> {
                    if (tick > end) {
                        tick = end;
                    }
                }
                case ONCE -> {
                    if (tick >= end && currentDoc.hasNextAnimation() && chainDepth < MAX_CHAIN_DEPTH) {
                        StudioAnimModel.AnimDoc target = resolveDoc(currentDoc.nextAnimation);
                        if (target != null) {
                            chainDepth++;
                            int dur = Math.max(0, currentDoc.transitionTicks);
                            if (dur <= 0) {
                                currentDoc = target;
                                tick = Math.max(0, target.beginTick);
                                loopStarted = false;
                                loopBlendElapsed = -1f;
                                loopBlendDur = 0;
                            } else {
                                nextDoc = target;
                                fromHoldTick = end;
                                nextTick = Math.max(0, target.beginTick);
                                transitionElapsed = 0f;
                                transitionDuration = dur;
                            }
                            syncClientHitbox(tick);
                            return;
                        }
                    }
                    if (tick >= end && !currentDoc.hasNextAnimation()) {
                        // Одноразовая анимация дошла до endTick (без перехода next) — мгновенно возвращаем нормальный хитбокс!
                        if (playerUuid != null && applyHitbox && !hitboxDetached) {
                            hitboxDetached = true;
                            ACTIVE_DOC_ANIMS.remove(playerUuid, this);
                            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(playerUuid, findPlayer(playerUuid));
                        }
                    }
                    if (tick >= stop) {
                        active = false;
                        if (playerUuid != null) {
                            PlayerBoneScaleTracker.clearEntity(playerUuid);
                            ACTIVE_DOC_ANIMS.remove(playerUuid, this);
                            if (applyHitbox) {
                                hitboxDetached = true;
                                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(playerUuid, findPlayer(playerUuid));
                            }
                        }
                        return;
                    }
                }
            }
            syncClientHitbox(tick);
        }

        private static float advanceTickForDoc(StudioAnimModel.AnimDoc d, float candidate) {
            int end = Math.max(1, d.endTick);
            return switch (d.loopMode) {
                case LOOP -> {
                    int ret = Math.max(0, Math.min(end - 1, d.returnTick));
                    if (candidate <= end) yield candidate;
                    int span = Math.max(1, end - ret);
                    yield ret + ((candidate - ret) % span);
                }
                case HOLD_LAST -> Math.min(candidate, end);
                case ONCE -> candidate;
            };
        }

        @Override
        public boolean isActive() {
            return active && currentDoc != null;
        }

        @Override
        public void setupAnim(float tickDelta) {
            if (!active || playerUuid == null) return;
            if (nextDoc != null) {
                float rawW = Math.min(1f, (transitionElapsed + tickDelta) / Math.max(1f, transitionDuration));
                float w = smootherstep(rawW);
                float nextEval = wrapOrClampTick(nextDoc, nextTick + tickDelta);
                PlayerBoneScaleTracker.updateEntityBlended(playerUuid, currentDoc, fromHoldTick, nextDoc, nextEval, w);
                return;
            }
            float t = tick + tickDelta;
            int end = Math.max(1, currentDoc.endTick);
            int stop = Math.max(end + 1, currentDoc.stopTick);
            if (loopStarted && loopBlendElapsed >= 0f && loopBlendDur > 0) {
                float w = smootherstep((loopBlendElapsed + tickDelta) / Math.max(1f, loopBlendDur));
                PlayerBoneScaleTracker.updateEntityBlended(playerUuid, currentDoc, end, currentDoc, wrapOrClampTick(currentDoc, t), w);
                return;
            }
            if (currentDoc.loopMode == StudioAnimModel.LoopMode.ONCE && !currentDoc.hasNextAnimation() && t > end) {
                float fade = smootherstep((t - end) / Math.max(1f, stop - end));
                PlayerBoneScaleTracker.updateEntityFadeOut(playerUuid, currentDoc, end, fade);
            } else {
                PlayerBoneScaleTracker.updateEntity(playerUuid, currentDoc, wrapOrClampTick(currentDoc, t));
            }
        }

        @Override
        public FirstPersonMode getFirstPersonMode(float tickDelta) {
            return showFirstPerson ? FirstPersonMode.THIRD_PERSON_MODEL : FirstPersonMode.DISABLED;
        }

        @Override
        public FirstPersonConfiguration getFirstPersonConfiguration(float tickDelta) {
            return FP_CFG;
        }

        @Override
        public Vec3f get3DTransform(String modelName, TransformType type, float tickDelta, Vec3f value0) {
            if (!active || currentDoc == null) return value0;
            if (firstPersonOnly && !FirstPersonMode.isFirstPersonPass()) {
                return value0;
            }
            StudioAnimModel.BoneId bone = StudioAnimModel.BoneId.byPartKey(modelName);
            if (bone == null) return value0;

            if (nextDoc != null) {
                float rawW = Math.min(1f, (transitionElapsed + tickDelta) / Math.max(1f, transitionDuration));
                float w = smootherstep(rawW);
                Vec3f vFrom = evalDocTransform(currentDoc, bone, type, fromHoldTick, value0);
                float nextEval = wrapOrClampTick(nextDoc, nextTick + tickDelta);
                Vec3f vTo = evalDocTransform(nextDoc, bone, type, nextEval, value0);
                return lerpTransform(type, vFrom, vTo, w);
            }

            float t = tick + tickDelta;
            int end = Math.max(1, currentDoc.endTick);
            int stop = Math.max(end + 1, currentDoc.stopTick);
            if (loopStarted && loopBlendElapsed >= 0f && loopBlendDur > 0) {
                float w = smootherstep((loopBlendElapsed + tickDelta) / Math.max(1f, loopBlendDur));
                Vec3f vFrom = evalDocTransform(currentDoc, bone, type, end, value0);
                Vec3f vTo = evalDocTransform(currentDoc, bone, type, wrapOrClampTick(currentDoc, t), value0);
                return lerpTransform(type, vFrom, vTo, w);
            }
            if (currentDoc.loopMode == StudioAnimModel.LoopMode.ONCE && !currentDoc.hasNextAnimation() && t > end) {
                float fade = smootherstep((t - end) / Math.max(1f, stop - end));
                Vec3f vHold = evalDocTransform(currentDoc, bone, type, end, value0);
                return lerpTransform(type, vHold, value0, fade);
            }
            return evalDocTransform(currentDoc, bone, type, wrapOrClampTick(currentDoc, t), value0);
        }
    }

    private static final class StudioLivePreview implements IAnimation {
        private static final FirstPersonConfiguration FP_CFG = new FirstPersonConfiguration(true, true, true, true);
        StudioAnimModel.AnimDoc doc;
        float tick;
        @Nullable StudioAnimModel.AnimDoc blendDoc;
        float blendTick;
        float blendWeight;
        boolean active;
        boolean firstPerson = true;

        @Override
        public boolean isActive() {
            return active && doc != null;
        }

        @Override
        public void setupAnim(float tickDelta) {
        }

        @Override
        public FirstPersonMode getFirstPersonMode(float tickDelta) {
            return firstPerson ? FirstPersonMode.THIRD_PERSON_MODEL : FirstPersonMode.DISABLED;
        }

        @Override
        public FirstPersonConfiguration getFirstPersonConfiguration(float tickDelta) {
            return FP_CFG;
        }

        @Override
        public Vec3f get3DTransform(String modelName, TransformType type, float tickDelta, Vec3f value0) {
            StudioAnimModel.AnimDoc d = this.doc;
            if (!active || d == null) return value0;
            StudioAnimModel.BoneId bone = StudioAnimModel.BoneId.byPartKey(modelName);
            if (bone == null) return value0;
            Vec3f vFrom = evalDocTransform(d, bone, type, this.tick, value0);
            StudioAnimModel.AnimDoc b = this.blendDoc;
            if (b != null && this.blendWeight > 0.001f) {
                Vec3f vTo = evalDocTransform(b, bone, type, this.blendTick, value0);
                return lerpTransform(type, vFrom, vTo, this.blendWeight);
            }
            return vFrom;
        }
    }

    // --- Воспроизведение PlayerAnimator-анимаций на GUI-превью игрока ---

    private static final class PreviewAnimState {
        String animId = "";
        long lastTickMs = 0L;
    }

    private static final java.util.Map<AbstractClientPlayer, PreviewAnimState> PREVIEW_STATES = new java.util.WeakHashMap<>();

    public static void applyPreviewAnimation(AbstractClientPlayer player, String rawId) {
        if (player == null) return;
        ModifierLayer<IAnimation> layer = getLayerById(player, LAYER_ID);
        if (layer == null) return;
        String spec = rawId == null ? "" : rawId.strip();
        PreviewAnimState st = PREVIEW_STATES.computeIfAbsent(player, p -> new PreviewAnimState());
        if (spec.isEmpty()) {
            if (!st.animId.isEmpty() || layer.getAnimation() != null) {
                st.animId = "";
                layer.setAnimation(null);
                PlayerBoneScaleTracker.clearEntity(player.getUUID());
            }
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (!spec.equals(st.animId) || layer.getAnimation() == null) {
            ResourceLocation id = normalizeId(spec);
            st.animId = spec;
            st.lastTickMs = nowMs;
            IAnimation anim = createPreviewAnimForId(player.getUUID(), id);
            layer.setAnimation(anim);
            return;
        }
        if (st.lastTickMs <= 0L) {
            st.lastTickMs = nowMs;
            return;
        }
        long elapsed = nowMs - st.lastTickMs;
        int ticks = (int) Math.min(10L, elapsed / 50L);
        if (ticks > 0) {
            st.lastTickMs += ticks * 50L;
            for (int i = 0; i < ticks; i++) {
                layer.tick();
            }
            if (layer.getAnimation() == null || !layer.isActive()) {
                ResourceLocation id = normalizeId(spec);
                IAnimation anim = createPreviewAnimForId(player.getUUID(), id);
                layer.setAnimation(anim);
            }
        }
    }

    @Nullable
    private static IAnimation createPreviewAnimForId(UUID uuid, @Nullable ResourceLocation id) {
        if (id == null) return null;
        StudioAnimModel.AnimDoc doc = resolveDoc(id);
        if (doc != null) {
            return new ScriptDocAnimation(uuid, doc, false, false, false);
        }
        KeyframeAnimation anim = resolveAnimation(id);
        if (anim != null) {
            KeyframeAnimationPlayer playerAnim = new KeyframeAnimationPlayer(anim);
            playerAnim.setFirstPersonMode(FirstPersonMode.DISABLED);
            return playerAnim;
        }
        return null;
    }

    // --- Штатное воспроизведение анимаций из скриптов ---

    public static void play(UUID targetUuid, String rawId, boolean firstPerson, float speed, int fadeTicks) {
        play(targetUuid, rawId, firstPerson ? 1 : 0, speed, fadeTicks);
    }

    public static void play(UUID targetUuid, String rawId, int viewMode, float speed, int fadeTicks) {
        Minecraft mc = Minecraft.getInstance();
        // Режим 2 (first_person) виден строго самому владельцу и только в камере от 1-го лица
        if (viewMode == 2 && (mc.player == null || !mc.player.getUUID().equals(targetUuid))) {
            return;
        }
        ResourceLocation id = normalizeId(rawId);
        if (id == null) {
            return;
        }
        AbstractClientPlayer target = findPlayer(targetUuid);
        if (target == null) {
            return;
        }
        ModifierLayer<IAnimation> layer = getLayerById(target, LAYER_ID);
        if (layer == null) {
            return;
        }
        // Выравниваем тело игрока по взгляду при старте анимации, чтобы тело не было перекручено после ванильного ТП
        float alignYaw = target.getYRot();
        target.yBodyRot = alignYaw;
        target.yBodyRotO = alignYaw;
        target.yHeadRot = alignYaw;
        target.yHeadRotO = alignYaw;

        boolean showFp = viewMode != 0;
        boolean fpOnly = viewMode == 2;

        // Отключаем динамический хитбокс у предыдущей анимации ДО fade-перехода,
        // чтобы затухающая анимация в AbstractFadeModifier не записывала старый хитбокс обратно!
        ScriptDocAnimation prevAnim = ACTIVE_DOC_ANIMS.remove(targetUuid);
        if (prevAnim != null) {
            prevAnim.detachHitbox();
        }

        IAnimation finalAnim = null;
        StudioAnimModel.AnimDoc doc = resolveDoc(id);
        if (doc != null) {
            ScriptDocAnimation nextDocAnim = new ScriptDocAnimation(targetUuid, doc, showFp, fpOnly, true);
            ACTIVE_DOC_ANIMS.put(targetUuid, nextDocAnim);
            finalAnim = nextDocAnim;
        } else {
            KeyframeAnimation anim = resolveAnimation(id);
            if (anim == null) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Анимация '{}' не найдена в ресурсах или реестре PlayerAnimator", id);
                return;
            }
            PlayerBoneScaleTracker.clearEntity(targetUuid);
            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(targetUuid, target);
            KeyframeAnimationPlayer playerAnim = new KeyframeAnimationPlayer(anim);
            playerAnim.setFirstPersonMode(showFp ? FirstPersonMode.THIRD_PERSON_MODEL : FirstPersonMode.DISABLED);
            playerAnim.setFirstPersonConfiguration(new FirstPersonConfiguration(true, true, true, true));
            finalAnim = fpOnly ? new FirstPersonOnlyAnimation(playerAnim) : playerAnim;
        }

        SpeedModifier speedMod = SPEED_MODIFIERS.get(layer);
        if (speedMod != null) {
            speedMod.speed = Math.max(0.05f, Math.min(10.0f, speed));
        }

        if (fadeTicks > 0) {
            layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(fadeTicks, Ease.INOUTSINE), finalAnim);
        } else {
            layer.setAnimation(finalAnim);
        }
    }

    /** Обёртка IAnimation, активная только во время прохода рендера рук от первого лица (viewMode == 2). */
    private static final class FirstPersonOnlyAnimation implements IAnimation {
        private final KeyframeAnimationPlayer inner;

        private FirstPersonOnlyAnimation(KeyframeAnimationPlayer inner) {
            this.inner = inner;
        }

        @Override
        public void tick() {
            inner.tick();
        }

        @Override
        public boolean isActive() {
            return inner.isActive();
        }

        @Override
        public Vec3f get3DTransform(String modelName, TransformType type, float tickDelta, Vec3f value0) {
            if (!FirstPersonMode.isFirstPersonPass()) {
                return value0;
            }
            return inner.get3DTransform(modelName, type, tickDelta, value0);
        }

        @Override
        public void setupAnim(float tickDelta) {
            inner.setupAnim(tickDelta);
        }

        @Override
        public FirstPersonMode getFirstPersonMode(float tickDelta) {
            return inner.getFirstPersonMode(tickDelta);
        }

        @Override
        public FirstPersonConfiguration getFirstPersonConfiguration(float tickDelta) {
            return inner.getFirstPersonConfiguration(tickDelta);
        }
    }

    public static void stop(UUID targetUuid, int fadeTicks) {
        ScriptDocAnimation prev = ACTIVE_DOC_ANIMS.remove(targetUuid);
        if (prev != null) {
            prev.detachHitbox();
        }
        PlayerBoneScaleTracker.clearEntity(targetUuid);
        AbstractClientPlayer target = findPlayer(targetUuid);
        com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(targetUuid, target);
        if (target == null) {
            return;
        }
        ModifierLayer<IAnimation> layer = getLayerById(target, LAYER_ID);
        if (layer == null) {
            return;
        }
        if (fadeTicks > 0) {
            layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(fadeTicks, Ease.INOUTSINE), null);
        } else {
            layer.setAnimation(null);
        }
    }

    /** Страховочная проверка на каждом клиентском тике: если анимация завершилась/остановлена, мгновенно сбрасываем хитбокс. */
    public static void tickClientHitboxWatchdog(Minecraft mc) {
        var activeUuids = com.scriptcraft.script.runtime.PlayerAnimHitboxManager.activeClientUuids();
        if (activeUuids.isEmpty()) {
            return;
        }
        for (UUID uuid : activeUuids) {
            ScriptDocAnimation anim = ACTIVE_DOC_ANIMS.get(uuid);
            boolean alive = anim != null && anim.isActive() && !anim.hitboxDetached
                    && anim.currentDoc != null && (anim.currentDoc.dynamicHitbox || (anim.nextDoc != null && anim.nextDoc.dynamicHitbox));
            if (!alive) {
                ACTIVE_DOC_ANIMS.remove(uuid);
                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearClientByUuid(uuid, findPlayer(uuid));
            }
        }
    }

    public static void onLoggingOut() {
        ACTIVE_DOC_ANIMS.clear();
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static ModifierLayer<IAnimation> getLayerById(AbstractClientPlayer player, ResourceLocation layerId) {
        IAnimation anim = PlayerAnimationAccess.getPlayerAssociatedData(player).get(layerId);
        if (anim instanceof ModifierLayer<?> ml) {
            return (ModifierLayer<IAnimation>) ml;
        }
        return null;
    }

    @Nullable
    private static AbstractClientPlayer findPlayer(UUID uuid) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            for (AbstractClientPlayer p : mc.level.players()) {
                if (p.getUUID().equals(uuid)) {
                    return p;
                }
            }
        }
        if (mc.player != null && mc.player.getUUID().equals(uuid)) {
            return mc.player;
        }
        return null;
    }

    @Nullable
    public static ResourceLocation normalizeId(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.strip().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return null;
        }
        int colon = s.indexOf(':');
        String ns = colon >= 0 ? s.substring(0, colon) : ScriptCraft.MODID;
        String path = colon >= 0 ? s.substring(colon + 1) : s;
        if (path.startsWith("player_animation/")) {
            path = path.substring("player_animation/".length());
        } else if (path.startsWith("player_animations/")) {
            path = path.substring("player_animations/".length());
        }
        if (path.endsWith(".json")) {
            path = path.substring(0, path.length() - 5);
        }
        return ResourceLocation.tryBuild(ns, path);
    }

    /** Загружает {@link StudioAnimModel.AnimDoc} по строковому id (из кэша или JSON-файла в кэше ресурсов). */
    @Nullable
    public static StudioAnimModel.AnimDoc resolveDoc(@Nullable String rawId) {
        ResourceLocation id = normalizeId(rawId);
        return id == null ? null : resolveDoc(id);
    }

    @Nullable
    private static Path findAnimJsonFile(ResourceLocation id) {
        Path[] bases = ClientResources.isRemoteMultiplayer()
                ? new Path[]{ModPaths.cacheAssets()}
                : new Path[]{ModPaths.cacheAssets(), ModPaths.resources().resolve("assets")};
        for (Path base : bases) {
            for (String folder : List.of("player_animation", "player_animations")) {
                Path file = com.scriptcraft.resources.ResourceIndex.resolveCaseInsensitive(
                        base, id.getNamespace() + "/" + folder + "/" + id.getPath() + ".json");
                if (file != null && Files.isRegularFile(file)) {
                    return file;
                }
            }
        }
        return null;
    }

    /** Загружает {@link StudioAnimModel.AnimDoc} по {@link ResourceLocation} (из кэша или JSON-файла в кэше ресурсов). */
    @Nullable
    public static StudioAnimModel.AnimDoc resolveDoc(@Nullable ResourceLocation id) {
        if (id == null) return null;
        StudioAnimModel.AnimDoc cached = DOC_CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        String vaultJson = null;
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String folder : List.of("player_animation", "player_animations")) {
                vaultJson = com.scriptcraft.resources.ClientResourceVault.readStringUnderAssets(
                        id.getNamespace() + "/" + folder + "/" + id.getPath() + ".json");
                if (vaultJson != null) break;
            }
        }
        if (vaultJson != null) {
            try {
                StudioAnimModel.AnimDoc doc = new StudioAnimModel.AnimDoc();
                doc.namespace = id.getNamespace();
                doc.fileName = id.getPath();
                if (StudioAnimModel.deserialize(vaultJson, doc)) {
                    DOC_CACHE.put(id, doc);
                    return doc;
                }
            } catch (Exception ignored) {
            }
        }
        Path file = findAnimJsonFile(id);
        if (file != null) {
            try {
                String rawJson = Files.readString(file, StandardCharsets.UTF_8);
                StudioAnimModel.AnimDoc doc = new StudioAnimModel.AnimDoc();
                doc.namespace = id.getNamespace();
                doc.fileName = id.getPath();
                if (StudioAnimModel.deserialize(rawJson, doc)) {
                    DOC_CACHE.put(id, doc);
                    return doc;
                }
            } catch (Exception e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка чтения анимации {}: {}", file, e.toString());
            }
        }
        return null;
    }

    @Nullable
    private static KeyframeAnimation resolveAnimation(ResourceLocation id) {
        KeyframeAnimation cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        KeyframeAnimation reg = PlayerAnimationRegistry.getAnimation(id);
        if (reg != null) {
            CACHE.put(id, reg);
            return reg;
        }
        StudioAnimModel.AnimDoc doc = resolveDoc(id);
        if (doc != null) {
            KeyframeAnimation built = buildKeyframeAnimation(doc);
            CACHE.put(id, built);
            return built;
        }
        Path file = findAnimJsonFile(id);
        if (file != null) {
            try {
                String rawJson = Files.readString(file, StandardCharsets.UTF_8);
                try (Reader reader = new StringReader(rawJson)) {
                    List<KeyframeAnimation> list = AnimationSerializing.deserializeAnimation(reader);
                    if (list != null && !list.isEmpty()) {
                        KeyframeAnimation loaded = list.get(0);
                        CACHE.put(id, loaded);
                        return loaded;
                    }
                }
            } catch (Exception e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка чтения анимации {}: {}", file, e.toString());
            }
        }
        return null;
    }
}
