package com.scriptcraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.screen.ScreenMeta;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.stb.STBTTAlignedQuad;
import org.lwjgl.stb.STBTTBakedChar;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.stb.STBTruetype;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Векторный движок дизайна (NanoVG-стиль) и менеджер шрифтов (ванильные + кастомные .ttf / .otf из scriptcraft/resources/).
 * Использует STBTruetype (lwjgl-stb) для растеризации шрифтов в GL-атласы и векторную геометрию для скруглений, теней,
 * градиентов, кнопок, полей ввода, слайдеров, тумблеров и полос прогресса.
 */
@OnlyIn(Dist.CLIENT)
public final class NanoVgEngine {
    public static final List<String> VANILLA_FONTS = List.of("default", "alt", "illageralt", "uniform");

    private static final Map<String, BakedFont> FONT_CACHE = new LinkedHashMap<>();
    private static List<String> cachedFontList = List.of();
    private static long lastFontScanMs = 0L;
    private static int fontTexSeq = 0;

    private NanoVgEngine() {
    }

    public static void clearFontCache() {
        cachedFontList = List.of();
        lastFontScanMs = 0L;
        for (BakedFont bf : FONT_CACHE.values()) {
            if (bf != null && bf.texId != null) {
                Minecraft.getInstance().getTextureManager().release(bf.texId);
            }
        }
        FONT_CACHE.clear();
    }

    /** Возвращает список доступных шрифтов: ванильные + все .ttf/.otf из ресурсов и кэша. */
    public static List<String> availableFonts() {
        long now = System.currentTimeMillis();
        if (!cachedFontList.isEmpty() && (now - lastFontScanMs) < 3000L) {
            return cachedFontList;
        }
        lastFontScanMs = now;
        List<String> out = new ArrayList<>(VANILLA_FONTS);
        scanFontsIn(ModPaths.resources(), out);
        scanFontsIn(ModPaths.cache(), out);
        cachedFontList = List.copyOf(out);
        return cachedFontList;
    }

    private static void scanFontsIn(Path root, List<String> out) {
        if (root == null || !Files.isDirectory(root)) return;
        try (Stream<Path> walk = Files.walk(root, 6)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                String name = p.getFileName().toString();
                String low = name.toLowerCase(Locale.ROOT);
                if (low.endsWith(".ttf") || low.endsWith(".otf")) {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    if (rel.startsWith("assets/")) {
                        rel = rel.substring("assets/".length());
                    }
                    if (!out.contains(rel)) {
                        out.add(rel);
                    }
                }
            });
        } catch (IOException ignored) {
        }
    }

    public static String shortFontLabel(@Nullable String fontId) {
        if (fontId == null || fontId.isBlank() || "default".equalsIgnoreCase(fontId)) {
            return "default";
        }
        int sl = fontId.lastIndexOf('/');
        String s = sl >= 0 ? fontId.substring(sl + 1) : fontId;
        return s.length() > 18 ? s.substring(0, 16) + ".." : s;
    }

    public static boolean isVanillaFont(@Nullable String fontId) {
        if (fontId == null || fontId.isBlank()) return true;
        String low = fontId.strip().toLowerCase(Locale.ROOT);
        if (low.startsWith("minecraft:")) low = low.substring("minecraft:".length());
        return VANILLA_FONTS.contains(low);
    }

    private static Component styledVanilla(@Nullable String fontId, String text) {
        if (fontId == null || fontId.isBlank() || "default".equalsIgnoreCase(fontId)) {
            return Component.literal(text);
        }
        String clean = fontId.strip().toLowerCase(Locale.ROOT);
        if (clean.startsWith("minecraft:")) clean = clean.substring("minecraft:".length());
        ResourceLocation rl = ResourceLocation.tryBuild("minecraft", clean);
        if (rl == null) return Component.literal(text);
        return Component.literal(text).withStyle(Style.EMPTY.withFont(rl));
    }

    // ------------------------------------------------------------------ загрузка .ttf / .otf через STBTruetype

    private static final class BakedFont {
        final ResourceLocation texId;
        final int texW;
        final int texH;
        final float pixelHeight;
        final float ascent;
        final float lineHeight;
        final STBTTBakedChar.Buffer asciiChars; // 32..126 (95 chars)
        final STBTTBakedChar.Buffer cyrChars;   // 0x0400..0x04FF (256 chars)
        final boolean valid;

        BakedFont(ResourceLocation texId, int texW, int texH, float pixelHeight, float ascent, float lineHeight,
                  STBTTBakedChar.Buffer asciiChars, STBTTBakedChar.Buffer cyrChars, boolean valid) {
            this.texId = texId;
            this.texW = texW;
            this.texH = texH;
            this.pixelHeight = pixelHeight;
            this.ascent = ascent;
            this.lineHeight = lineHeight;
            this.asciiChars = asciiChars;
            this.cyrChars = cyrChars;
            this.valid = valid;
        }
    }

    @Nullable
    private static Path resolveFontFile(String fontId) {
        String clean = fontId.replace('\\', '/').trim();
        while (clean.startsWith("/")) clean = clean.substring(1);
        for (Path base : new Path[]{ModPaths.resources(), ModPaths.cache(),
                ModPaths.resources().resolve("assets"), ModPaths.cacheAssets(),
                ModPaths.resources().resolve("fonts"), ModPaths.cache().resolve("fonts")}) {
            if (base == null || !Files.isDirectory(base)) continue;
            Path direct = base.resolve(clean).normalize();
            if (direct.startsWith(base) && Files.isRegularFile(direct)) {
                return direct;
            }
        }
        // Поиск по имени файла
        String fileName = clean.contains("/") ? clean.substring(clean.lastIndexOf('/') + 1) : clean;
        for (Path base : new Path[]{ModPaths.resources(), ModPaths.cache()}) {
            if (base == null || !Files.isDirectory(base)) continue;
            try (Stream<Path> walk = Files.walk(base, 6)) {
                Path found = walk.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().equalsIgnoreCase(fileName))
                        .findFirst().orElse(null);
                if (found != null) return found;
            } catch (IOException ignored) {
            }
        }
        return null;
    }

    @Nullable
    private static BakedFont getOrBakeFont(@Nullable String fontId, float pixelHeight) {
        if (fontId == null || fontId.isBlank() || isVanillaFont(fontId)) {
            return null;
        }
        String key = fontId.toLowerCase(Locale.ROOT) + "@" + Math.round(pixelHeight);
        if (FONT_CACHE.containsKey(key)) {
            BakedFont cached = FONT_CACHE.get(key);
            return cached != null && cached.valid ? cached : null;
        }
        Path file = resolveFontFile(fontId);
        if (file == null) {
            FONT_CACHE.put(key, new BakedFont(null, 1, 1, pixelHeight, 0, pixelHeight, null, null, false));
            return null;
        }
        ByteBuffer ttfBuf = null;
        try {
            byte[] bytes = Files.readAllBytes(file);
            ttfBuf = MemoryUtil.memAlloc(bytes.length);
            ttfBuf.put(bytes);
            ttfBuf.flip();

            STBTTFontinfo info = STBTTFontinfo.create();
            if (!STBTruetype.stbtt_InitFont(info, ttfBuf)) {
                FONT_CACHE.put(key, new BakedFont(null, 1, 1, pixelHeight, 0, pixelHeight, null, null, false));
                return null;
            }
            float scale = STBTruetype.stbtt_ScaleForPixelHeight(info, pixelHeight);
            float ascentPx;
            float lineH;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer asc = stack.mallocInt(1);
                IntBuffer desc = stack.mallocInt(1);
                IntBuffer gap = stack.mallocInt(1);
                STBTruetype.stbtt_GetFontVMetrics(info, asc, desc, gap);
                ascentPx = asc.get(0) * scale;
                lineH = Math.max(9f, (asc.get(0) - desc.get(0) + gap.get(0)) * scale);
            }

            int atlasW = 512;
            int atlasH = 512;
            ByteBuffer bitmap = MemoryUtil.memAlloc(atlasW * atlasH);
            STBTTBakedChar.Buffer ascii = STBTTBakedChar.malloc(96);
            STBTTBakedChar.Buffer cyr = STBTTBakedChar.malloc(256);

            // Запекаем ASCII (верхняя половина 512x256) и Кириллицу (нижняя половина 512x256)
            STBTruetype.stbtt_BakeFontBitmap(ttfBuf, pixelHeight, bitmap, atlasW, atlasH / 2, 32, ascii);
            ByteBuffer lowerHalf = MemoryUtil.memSlice(bitmap, atlasW * (atlasH / 2), atlasW * (atlasH / 2));
            STBTruetype.stbtt_BakeFontBitmap(ttfBuf, pixelHeight, lowerHalf, atlasW, atlasH / 2, 0x0400, cyr);

            NativeImage img = new NativeImage(NativeImage.Format.RGBA, atlasW, atlasH, false);
            for (int py = 0; py < atlasH; py++) {
                for (int px = 0; px < atlasW; px++) {
                    int alpha = bitmap.get(py * atlasW + px) & 0xFF;
                    int abgr = (alpha << 24) | 0x00FFFFFF;
                    img.setPixelRGBA(px, py, abgr);
                }
            }
            MemoryUtil.memFree(bitmap);

            DynamicTexture dyn = new DynamicTexture(img);
            ResourceLocation texId = new ResourceLocation(ScriptCraft.MODID, "nvg_font/" + (++fontTexSeq));
            Minecraft.getInstance().getTextureManager().register(texId, dyn);

            BakedFont bf = new BakedFont(texId, atlasW, atlasH, pixelHeight, ascentPx, lineH, ascii, cyr, true);
            FONT_CACHE.put(key, bf);
            return bf;
        } catch (Throwable t) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Failed to load font '{}': {}", fontId, t.getMessage());
            FONT_CACHE.put(key, new BakedFont(null, 1, 1, pixelHeight, 0, pixelHeight, null, null, false));
            return null;
        } finally {
            if (ttfBuf != null) {
                MemoryUtil.memFree(ttfBuf);
            }
        }
    }

    // ------------------------------------------------------------------ измерение, перенос и отрисовка текста

    public static int measureWidth(Font mcFont, @Nullable String fontId, String text) {
        if (text == null || text.isEmpty()) return 0;
        String clean = stripFormatting(text);
        BakedFont bf = getOrBakeFont(fontId, 11f);
        if (bf == null) {
            return mcFont.width(styledVanilla(fontId, text));
        }
        float w = 0f;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer xb = stack.floats(0f);
            FloatBuffer yb = stack.floats(0f);
            STBTTAlignedQuad q = STBTTAlignedQuad.malloc(stack);
            for (int i = 0; i < clean.length(); i++) {
                char c = clean.charAt(i);
                if (c >= 32 && c < 128) {
                    STBTruetype.stbtt_GetBakedQuad(bf.asciiChars, bf.texW, bf.texH, c - 32, xb, yb, q, true);
                } else if (c >= 0x0400 && c <= 0x04FF) {
                    STBTruetype.stbtt_GetBakedQuad(bf.cyrChars, bf.texW, bf.texH, c - 0x0400, xb, yb, q, true);
                } else {
                    xb.put(0, xb.get(0) + mcFont.width(String.valueOf(c)));
                }
            }
            w = xb.get(0);
        }
        return Math.max(0, Math.round(w));
    }

    public static int lineHeight(Font mcFont, @Nullable String fontId) {
        BakedFont bf = getOrBakeFont(fontId, 11f);
        return bf == null ? mcFont.lineHeight : Math.max(9, Math.round(bf.lineHeight));
    }

    public static List<String> wrapLines(Font mcFont, @Nullable String fontId, String text, int wrapWidth) {
        String norm = text == null ? "" : text.replace("%nl%", "\n").replace("%newline%", "\n");
        String[] paragraphs = norm.split("\n", -1);
        if (wrapWidth <= 0) {
            return List.of(paragraphs);
        }
        List<String> out = new ArrayList<>();
        for (String para : paragraphs) {
            if (para.isEmpty() || measureWidth(mcFont, fontId, para) <= wrapWidth) {
                out.add(para);
                continue;
            }
            String[] words = para.split(" ", -1);
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                String candidate = line.isEmpty() ? word : (line + " " + word);
                if (!line.isEmpty() && measureWidth(mcFont, fontId, candidate) > wrapWidth) {
                    out.add(line.toString());
                    line.setLength(0);
                    line.append(word);
                } else {
                    if (!line.isEmpty()) line.append(' ');
                    line.append(word);
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    public static void drawTextLine(GuiGraphics g, Font mcFont, @Nullable String fontId,
                                    String text, int x, int y, int argb, boolean shadow) {
        if (text == null || text.isEmpty()) return;
        BakedFont bf = getOrBakeFont(fontId, 11f);
        if (bf == null) {
            g.drawString(mcFont, styledVanilla(fontId, text), x, y, argb, shadow);
            return;
        }
        String clean = stripFormatting(text);
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) a = 255;
        float fa = a / 255f;
        float fr = ((argb >> 16) & 0xFF) / 255f;
        float fg = ((argb >> 8) & 0xFF) / 255f;
        float fb = (argb & 0xFF) / 255f;

        if (shadow) {
            drawBakedRun(g, mcFont, bf, clean, x + 0.8f, y + 0.8f, 0.1f, 0.1f, 0.1f, fa * 0.55f);
        }
        drawBakedRun(g, mcFont, bf, clean, x, y, fr, fg, fb, fa);
    }

    private static void drawBakedRun(GuiGraphics g, Font mcFont, BakedFont bf, String clean,
                                     float startX, float startY, float r, float gr, float b, float a) {
        float baselineY = startY + bf.ascent - 1.0f;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderTexture(0, bf.texId);
        RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        org.joml.Matrix4f mat = g.pose().last().pose();
        com.mojang.blaze3d.vertex.Tesselator tess = com.mojang.blaze3d.vertex.Tesselator.getInstance();
        com.mojang.blaze3d.vertex.BufferBuilder buf = tess.getBuilder();
        buf.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR);

        int ir = Math.round(r * 255f);
        int ig = Math.round(gr * 255f);
        int ib = Math.round(b * 255f);
        int ia = Math.round(a * 255f);

        List<float[]> fallbackChars = null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer xb = stack.floats(startX);
            FloatBuffer yb = stack.floats(baselineY);
            STBTTAlignedQuad q = STBTTAlignedQuad.malloc(stack);
            for (int i = 0; i < clean.length(); i++) {
                char c = clean.charAt(i);
                float vOff = 0f;
                if (c >= 32 && c < 128) {
                    STBTruetype.stbtt_GetBakedQuad(bf.asciiChars, bf.texW, bf.texH, c - 32, xb, yb, q, true);
                } else if (c >= 0x0400 && c <= 0x04FF) {
                    STBTruetype.stbtt_GetBakedQuad(bf.cyrChars, bf.texW, bf.texH, c - 0x0400, xb, yb, q, true);
                    vOff = 0.5f;
                } else {
                    float curX = xb.get(0);
                    if (fallbackChars == null) fallbackChars = new ArrayList<>();
                    fallbackChars.add(new float[]{c, curX, startY});
                    xb.put(0, curX + mcFont.width(String.valueOf(c)));
                    continue;
                }
                buf.vertex(mat, q.x0(), q.y0(), 0f).uv(q.s0(), q.t0() + vOff).color(ir, ig, ib, ia).endVertex();
                buf.vertex(mat, q.x0(), q.y1(), 0f).uv(q.s0(), q.t1() + vOff).color(ir, ig, ib, ia).endVertex();
                buf.vertex(mat, q.x1(), q.y1(), 0f).uv(q.s1(), q.t1() + vOff).color(ir, ig, ib, ia).endVertex();
                buf.vertex(mat, q.x1(), q.y0(), 0f).uv(q.s1(), q.t0() + vOff).color(ir, ig, ib, ia).endVertex();
            }
        }
        tess.end();
        RenderSystem.disableBlend();

        if (fallbackChars != null) {
            int col = (ia << 24) | (ir << 16) | (ig << 8) | ib;
            for (float[] fc : fallbackChars) {
                g.drawString(mcFont, String.valueOf((char) fc[0]), Math.round(fc[1]), Math.round(fc[2]), col, false);
            }
        }
    }

    /**
     * Единый рендер текста с поддержкой шрифта, переноса слов по границе wrapW и горизонтального/вертикального выравнивания.
     */
    public static void drawAlignedText(GuiGraphics g, Font mcFont, @Nullable String fontId, String text,
                                       int x, int y, int boxW, int boxH,
                                       byte hAlign, byte vAlign, int wrapW,
                                       int argb, boolean shadow) {
        if (text == null || text.isEmpty()) return;
        int effWrap = wrapW > 0 ? wrapW : 0;
        List<String> lines = wrapLines(mcFont, fontId, text, effWrap);
        int lh = lineHeight(mcFont, fontId);
        int step = lh + 2;
        int totalH = Math.max(lh, lines.size() * step - 2);

        int startY = switch (vAlign) {
            case ScreenMeta.VALIGN_BOTTOM -> y + Math.max(0, boxH - totalH);
            case ScreenMeta.VALIGN_MIDDLE -> y + (boxH - totalH) / 2;
            default -> y;
        };

        for (int i = 0; i < lines.size(); i++) {
            String ln = lines.get(i);
            int lw = measureWidth(mcFont, fontId, ln);
            int lx = switch (hAlign) {
                case ScreenMeta.ALIGN_RIGHT -> x + Math.max(0, boxW - lw);
                case ScreenMeta.ALIGN_CENTER -> x + (boxW - lw) / 2;
                default -> x;
            };
            drawTextLine(g, mcFont, fontId, ln, lx, startY + i * step, argb, shadow);
        }
    }

    private static String stripFormatting(String s) {
        if (s.indexOf('§') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§' && i + 1 < s.length()) {
                i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ NanoVG векторные стили элементов

    public static void drawNanoButton(GuiGraphics g, int x, int y, int w, int h,
                                      int accentColor, boolean hovered, boolean disabled) {
        int radius = Math.min(6, Math.max(3, h / 4));
        int base = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF2563EB : accentColor;
        int topCol = disabled ? 0xFF1F2937 : (hovered ? brighten(base, 26) : base);
        int botCol = disabled ? 0xFF111827 : darken(topCol, 34);
        if (!disabled) {
            ElementRenderer.fillRoundedSolid(g, x + 1, y + 2, w, h, radius, 0x3A000000);
        }
        ElementRenderer.fillRounded(g, x, y, w, h, radius, topCol, botCol, false);
        int brd = disabled ? 0xFF334155 : (hovered ? 0xAAFFFFFF : 0x55FFFFFF);
        ElementRenderer.drawRoundedBorder(g, x, y, w, h, radius, 1, brd);
        if (!disabled && w > 8 && h > 4) {
            g.fill(x + radius, y + 1, x + w - radius, y + 2, 0x35FFFFFF);
        }
    }

    public static void drawNanoInput(GuiGraphics g, int x, int y, int w, int h,
                                     int accentColor, boolean focused) {
        int radius = Math.min(5, Math.max(3, h / 4));
        ElementRenderer.fillRoundedSolid(g, x, y + 1, w, h, radius, 0x30000000);
        ElementRenderer.fillRounded(g, x, y, w, h, radius, 0xEE0F172A, 0xEE0B1120, false);
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF38BDF8 : accentColor;
        ElementRenderer.drawRoundedBorder(g, x, y, w, h, radius, 1, focused ? accent : 0xFF334155);
    }

    public static void drawNanoSlider(GuiGraphics g, int x, int y, int w, int h,
                                      double frac, int accentColor, boolean hovered) {
        int trackH = 5;
        int ty = y + (h - trackH) / 2;
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF38BDF8 : accentColor;
        ElementRenderer.fillRoundedSolid(g, x, ty, w, trackH, 2, 0xDD1E293B);
        int fillW = Math.max(4, (int) Math.round(w * Math.max(0.0, Math.min(1.0, frac))));
        ElementRenderer.fillRounded(g, x, ty, fillW, trackH, 2, accent, brighten(accent, 25), true);
        int knobR = hovered ? 6 : 5;
        int kx = x + Math.max(knobR, Math.min(w - knobR, (int) Math.round(w * frac))) - knobR;
        int ky = y + h / 2 - knobR;
        ElementRenderer.fillRoundedSolid(g, kx - 1, ky, knobR * 2 + 2, knobR * 2 + 2, knobR, 0x44000000);
        ElementRenderer.fillRoundedSolid(g, kx, ky, knobR * 2, knobR * 2, knobR, 0xFFFFFFFF);
        ElementRenderer.drawRoundedBorder(g, kx, ky, knobR * 2, knobR * 2, knobR, 1, accent);
    }

    public static void drawNanoToggle(GuiGraphics g, int x, int y, int h,
                                      boolean checked, int accentColor, boolean hovered) {
        int pillW = 24;
        int pillH = 12;
        int py = y + (h - pillH) / 2;
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF10B981 : accentColor;
        int bg = checked ? (hovered ? brighten(accent, 18) : accent) : (hovered ? 0xFF334155 : 0xFF1E293B);
        ElementRenderer.fillRoundedSolid(g, x, py, pillW, pillH, 6, bg);
        ElementRenderer.drawRoundedBorder(g, x, py, pillW, pillH, 6, 1, checked ? 0x66FFFFFF : 0xFF475569);
        int knobSz = 8;
        int kx = checked ? x + pillW - knobSz - 2 : x + 2;
        int ky = py + 2;
        ElementRenderer.fillRoundedSolid(g, kx, ky, knobSz, knobSz, 4, 0xFFFFFFFF);
    }

    public static void drawNanoSlot(GuiGraphics g, int x, int y, int w, int h, int accentColor, boolean hovered) {
        int radius = Math.min(5, Math.max(2, Math.min(w, h) / 5));
        ElementRenderer.fillRounded(g, x, y, w, h, radius, 0xDD141C2B, 0xDD0D131F, false);
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF334155 : accentColor;
        ElementRenderer.drawRoundedBorder(g, x, y, w, h, radius, 1, hovered ? 0xFF60A5FA : accent);
    }

    public static void drawNanoBar(GuiGraphics g, int x, int y, int w, int h,
                                   int bgCol, int fillCol, double progress, double trailProgress,
                                   boolean horizontal, boolean reverse) {
        int r = Math.min(5, Math.max(2, Math.min(w, h) / 2));
        int effBg = (bgCol >>> 24) == 0 ? 0xBB0F172A : bgCol;
        ElementRenderer.fillRoundedSolid(g, x, y + 1, w, h, r, 0x2A000000);
        ElementRenderer.fillRoundedSolid(g, x, y, w, h, r, effBg);
        if (trailProgress > progress + 0.003) {
            int tx = x, ty = y, tw = w, th = h;
            if (!horizontal) {
                th = (int) Math.round(h * trailProgress);
                if (reverse) ty = y + h - th;
            } else {
                tw = (int) Math.round(w * trailProgress);
                if (reverse) tx = x + w - tw;
            }
            if (tw > 1 && th > 1) {
                ElementRenderer.fillRoundedSolid(g, tx, ty, tw, th, Math.min(r, Math.min(tw, th) / 2), 0xCCFF6B6B);
            }
        }
        int fx = x, fy = y, fw = w, fh = h;
        if (!horizontal) {
            fh = (int) Math.round(h * progress);
            if (reverse) fy = y + h - fh;
        } else {
            fw = (int) Math.round(w * progress);
            if (reverse) fx = x + w - fw;
        }
        if (fw > 1 && fh > 1) {
            ElementRenderer.fillRounded(g, fx, fy, fw, fh, Math.min(r, Math.min(fw, fh) / 2),
                    brighten(fillCol, 20), darken(fillCol, 18), horizontal);
        }
        ElementRenderer.drawRoundedBorder(g, x, y, w, h, r, 1, 0x44FFFFFF);
    }

    public static int brighten(int argb, int delta) {
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) a = 255;
        int r = Math.min(255, ((argb >> 16) & 0xFF) + delta);
        int g = Math.min(255, ((argb >> 8) & 0xFF) + delta);
        int b = Math.min(255, (argb & 0xFF) + delta);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int darken(int argb, int delta) {
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) a = 255;
        int r = Math.max(0, ((argb >> 16) & 0xFF) - delta);
        int g = Math.max(0, ((argb >> 8) & 0xFF) - delta);
        int b = Math.max(0, (argb & 0xFF) - delta);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
