package com.scriptcraft.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;

/**
 * Обёртка {@link MultiBufferSource} + {@link VertexConsumer}, освещающая любые 3D-модели в мире
 * (игроков, кастомные скины, мобов, 3D Geo-сущности, броню, 3D Geo-предметы/оружие в руках и на земле,
 * а также 3D Geo-блоки и ванильные BlockEntity) цветным RGB-светом из {@link ClientColoredLights}!
 *
 * <ul>
 *     <li>Автоматически поднимает уровень blockLight в упакованном {@code uv2} ({@code packedLight}),
 *         чтобы модель ярко светилась даже в абсолютно тёмной пещере или ночью;</li>
 *     <li>Окрашивает вершинный RGB-цвет модели пропорционально интенсивности и насыщенности цветного света,
 *         сохраняя детали текстуры, шейдинг граней и альфа-канал.</li>
 * </ul>
 */
public final class ColoredLightBufferSource implements MultiBufferSource {
    private final MultiBufferSource delegate;
    private final float mulR;
    private final float mulG;
    private final float mulB;
    private final int minBlockLight;

    private ColoredLightBufferSource(MultiBufferSource delegate, float mulR, float mulG, float mulB, int minBlockLight) {
        this.delegate = delegate;
        this.mulR = mulR;
        this.mulG = mulG;
        this.mulB = mulB;
        this.minBlockLight = minBlockLight;
    }

    /**
     * Возвращает обёрнутый {@link MultiBufferSource}, если в мировой точке (wx, wy, wz) есть активный цветной свет,
     * иначе возвращает исходный {@code base} без каких-либо аллокаций.
     */
    public static MultiBufferSource wrapIfLit(MultiBufferSource base, double wx, double wy, double wz, int packedLight) {
        if (base instanceof ColoredLightBufferSource || !ClientColoredLights.hasAnyActiveLight()) {
            return base;
        }
        float[] rgb = ClientColoredLights.sampleLightAt(wx, wy, wz);
        if (rgb == null) {
            return base;
        }
        float lr = rgb[0];
        float lg = rgb[1];
        float lb = rgb[2];
        float peak = Math.max(lr, Math.max(lg, lb));
        if (peak < 0.02f) {
            return base;
        }

        // Уровень окружающего ванильного освещения (0..1): в темноте цветной свет окрашивает модель максимально насыщенно,
        // а под ярким полуденным солнцем даёт мягкий естественный цветной рефлекс без пересвета.
        int curBlock = LightTexture.block(packedLight);
        int curSky = LightTexture.sky(packedLight);
        float ambient = Math.max(curBlock, curSky * 0.85f) / 15.0f;

        float strength = Mth.clamp(peak * 1.45f, 0.0f, 1.0f);
        // Нормализованный оттенок источника (доминирующий канал = 1.0)
        float invPeak = 1.0f / Math.max(0.001f, peak);
        float nr = lr * invPeak;
        float ng = lg * invPeak;
        float nb = lb * invPeak;

        // Чем темнее вокруг и чем сильнее цветной источник — тем глубже оттенок модели уходит в чистый RGB цвет света
        float tintBlend = Mth.clamp(strength * (0.92f - ambient * 0.42f), 0.0f, 0.90f);
        float mr = Mth.lerp(tintBlend, 1.0f, Mth.clamp(0.14f + nr * 0.96f, 0.0f, 1.0f));
        float mg = Mth.lerp(tintBlend, 1.0f, Mth.clamp(0.14f + ng * 0.96f, 0.0f, 1.0f));
        float mb = Mth.lerp(tintBlend, 1.0f, Mth.clamp(0.14f + nb * 0.96f, 0.0f, 1.0f));

        int boostBlock = Mth.clamp(Math.round(peak * 19.0f), 0, 15);
        return new ColoredLightBufferSource(base, mr, mg, mb, boostBlock);
    }

    public static int boostPackedLight(int packedLight, double wx, double wy, double wz) {
        if (!ClientColoredLights.hasAnyActiveLight()) {
            return packedLight;
        }
        float[] rgb = ClientColoredLights.sampleLightAt(wx, wy, wz);
        if (rgb == null) {
            return packedLight;
        }
        float peak = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        int boost = Mth.clamp(Math.round(peak * 19.0f), 0, 15);
        int curBlock = LightTexture.block(packedLight);
        if (boost <= curBlock) {
            return packedLight;
        }
        return LightTexture.pack(boost, LightTexture.sky(packedLight));
    }

    @Override
    public VertexConsumer getBuffer(RenderType renderType) {
        VertexConsumer inner = delegate.getBuffer(renderType);
        // Не окрашиваем контуры выделения (outline/lines) и тень под ногами
        String name = renderType.toString();
        if (name.contains("outline") || name.contains("lines") || name.contains("entity_shadow")) {
            return inner;
        }
        return new TintedVertexConsumer(inner, mulR, mulG, mulB, minBlockLight);
    }

    private static final class TintedVertexConsumer implements VertexConsumer {
        private final VertexConsumer inner;
        private final float mr;
        private final float mg;
        private final float mb;
        private final int minBlock;

        TintedVertexConsumer(VertexConsumer inner, float mr, float mg, float mb, int minBlock) {
            this.inner = inner;
            this.mr = mr;
            this.mg = mg;
            this.mb = mb;
            this.minBlock = minBlock;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            inner.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            int tr = Mth.clamp(Math.round(r * mr), 0, 255);
            int tg = Mth.clamp(Math.round(g * mg), 0, 255);
            int tb = Mth.clamp(Math.round(b * mb), 0, 255);
            inner.color(tr, tg, tb, a);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            inner.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            inner.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            int minU = minBlock << 4;
            inner.uv2(Math.max(u, minU), v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            inner.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            inner.endVertex();
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            inner.defaultColor(
                    Mth.clamp(Math.round(r * mr), 0, 255),
                    Mth.clamp(Math.round(g * mg), 0, 255),
                    Mth.clamp(Math.round(b * mb), 0, 255),
                    a);
        }

        @Override
        public void unsetDefaultColor() {
            inner.unsetDefaultColor();
        }
    }
}
