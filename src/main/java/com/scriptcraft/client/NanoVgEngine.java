package com.scriptcraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.screen.ScreenMeta;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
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
 * Рисует сглаженную (sub-pixel AA) векторную геометрию через OpenGL-меши с перьевым сглаживанием краёв,
 * мягкими тенями (box-shadow), градиентами и кастомными шрифтами STBTruetype.
 */
@OnlyIn(Dist.CLIENT)
public final class NanoVgEngine {
    public static final List<String> VANILLA_FONTS = List.of("default", "alt", "illageralt", "uniform");
    private static final int CORNER_SEGS = 6;
    private static final int CONTOUR_LEN = 4 * (CORNER_SEGS + 1);
    private static final float AA_FRINGE = 0.85f;
    private static final float[] CORNER_COS = new float[CONTOUR_LEN];
    private static final float[] CORNER_SIN = new float[CONTOUR_LEN];
    private static final float[] TMP_PX = new float[CONTOUR_LEN];
    private static final float[] TMP_PY = new float[CONTOUR_LEN];
    private static final float[] TMP_NX = new float[CONTOUR_LEN];
    private static final float[] TMP_NY = new float[CONTOUR_LEN];
    private static final int CIRCLE_SEGS = 24;
    private static final float[] CIRCLE_COS = new float[CIRCLE_SEGS + 1];
    private static final float[] CIRCLE_SIN = new float[CIRCLE_SEGS + 1];

    static {
        double[] baseAng = {-Math.PI * 0.5, 0.0, Math.PI * 0.5, Math.PI};
        int idx = 0;
        for (int c = 0; c < 4; c++) {
            for (int s = 0; s <= CORNER_SEGS; s++) {
                double ang = baseAng[c] + (Math.PI * 0.5 * s) / CORNER_SEGS;
                CORNER_COS[idx] = (float) Math.cos(ang);
                CORNER_SIN[idx] = (float) Math.sin(ang);
                idx++;
            }
        }
        for (int i = 0; i <= CIRCLE_SEGS; i++) {
            double a = (Math.PI * 2.0 * i) / CIRCLE_SEGS;
            CIRCLE_COS[i] = (float) Math.cos(a);
            CIRCLE_SIN[i] = (float) Math.sin(a);
        }
    }

    private static final Map<String, BakedFont> FONT_CACHE = new LinkedHashMap<>();
    private static List<String> cachedFontList = List.of();
    private static long lastFontScanMs = 0L;
    private static int fontTexSeq = 0;

    private NanoVgEngine() {
    }

    public static void invalidateFontList() {
        cachedFontList = List.of();
        lastFontScanMs = 0L;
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

    /**
     * Возвращает список доступных шрифтов:
     * - на удалённом сервере — ТОЛЬКО ванильные + шрифты из актуального манифеста текущего сервера (без локального resources/ и без чужого кэша!);
     * - в одиночной игре — ванильные + локальный resources/ (и синхронизированный кэш, без дубликатов).
     */
    public static List<String> availableFonts() {
        long now = System.currentTimeMillis();
        if (!cachedFontList.isEmpty() && (now - lastFontScanMs) < 3000L) {
            return cachedFontList;
        }
        lastFontScanMs = now;
        List<String> out = new ArrayList<>(VANILLA_FONTS);
        java.util.Set<String> seenLower = new java.util.HashSet<>();
        for (String v : VANILLA_FONTS) {
            seenLower.add(v.toLowerCase(Locale.ROOT));
        }
        if (ClientResources.isRemoteMultiplayer()) {
            if (ClientResources.hasServerManifest()) {
                List<String> serverFonts = new ArrayList<>();
                for (String mPath : ClientResources.activeManifestPaths()) {
                    String low = mPath.toLowerCase(Locale.ROOT);
                    if (!low.endsWith(".ttf") && !low.endsWith(".otf")) continue;
                    String display = mPath.startsWith("assets/") ? mPath.substring("assets/".length()) : mPath;
                    if (seenLower.add(display.toLowerCase(Locale.ROOT))) {
                        serverFonts.add(display);
                    }
                }
                serverFonts.sort(String.CASE_INSENSITIVE_ORDER);
                out.addAll(serverFonts);
            } else {
                scanFontsIn(ModPaths.cache(), out, seenLower);
            }
        } else {
            scanFontsIn(ModPaths.resources(), out, seenLower);
            scanFontsIn(ModPaths.cache(), out, seenLower);
        }
        cachedFontList = List.copyOf(out);
        return cachedFontList;
    }

    private static void scanFontsIn(Path root, List<String> out, java.util.Set<String> seenLower) {
        if (root == null || !Files.isDirectory(root)) return;
        List<String> found = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root, 6)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                String name = p.getFileName().toString();
                String low = name.toLowerCase(Locale.ROOT);
                if (low.endsWith(".ttf") || low.endsWith(".otf")) {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    if (rel.startsWith("assets/")) {
                        rel = rel.substring("assets/".length());
                    }
                    if (seenLower.add(rel.toLowerCase(Locale.ROOT))) {
                        found.add(rel);
                    }
                }
            });
        } catch (IOException ignored) {
        }
        found.sort(String.CASE_INSENSITIVE_ORDER);
        out.addAll(found);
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

    private static Style vanillaFontStyle(@Nullable String fontId) {
        if (fontId == null || fontId.isBlank() || "default".equalsIgnoreCase(fontId)) {
            return Style.EMPTY;
        }
        String clean = fontId.strip().toLowerCase(Locale.ROOT);
        if (clean.startsWith("minecraft:")) clean = clean.substring("minecraft:".length());
        ResourceLocation rl = ResourceLocation.tryBuild("minecraft", clean);
        return rl == null ? Style.EMPTY : Style.EMPTY.withFont(rl);
    }

    private static Component styledVanilla(@Nullable String fontId, String text) {
        Style base = vanillaFontStyle(fontId);
        if (com.scriptcraft.util.TextFormat.hasRichColors(text)) {
            return com.scriptcraft.util.TextFormat.format(text, base);
        }
        if (base == Style.EMPTY) {
            return Component.literal(text);
        }
        return Component.literal(text).withStyle(base);
    }

    // ------------------------------------------------------------------ загрузка .ttf / .otf через STBTruetype

    private static final class BakedFont {
        final ResourceLocation texId;
        final int texW;
        final int texH;
        final float displayHeight;
        final float supersample;
        final float ascent;
        final float lineHeight;
        final STBTTBakedChar.Buffer asciiChars;
        final STBTTBakedChar.Buffer cyrChars;
        final boolean valid;

        BakedFont(ResourceLocation texId, int texW, int texH, float displayHeight, float supersample,
                  float ascent, float lineHeight,
                  STBTTBakedChar.Buffer asciiChars, STBTTBakedChar.Buffer cyrChars, boolean valid) {
            this.texId = texId;
            this.texW = texW;
            this.texH = texH;
            this.displayHeight = displayHeight;
            this.supersample = supersample;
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
        boolean remote = ClientResources.isRemoteMultiplayer();
        Path[] directBases = remote
                ? new Path[]{ModPaths.cache(), ModPaths.cacheAssets(), ModPaths.cache().resolve("fonts")}
                : new Path[]{ModPaths.resources(), ModPaths.cache(),
                        ModPaths.resources().resolve("assets"), ModPaths.cacheAssets(),
                        ModPaths.resources().resolve("fonts"), ModPaths.cache().resolve("fonts")};
        for (Path base : directBases) {
            if (base == null || !Files.isDirectory(base)) continue;
            Path direct = com.scriptcraft.resources.ResourceIndex.resolveCaseInsensitive(base, clean);
            if (direct != null && Files.isRegularFile(direct)) {
                return direct;
            }
        }
        String fileName = clean.contains("/") ? clean.substring(clean.lastIndexOf('/') + 1) : clean;
        Path[] walkBases = remote
                ? new Path[]{ModPaths.cache()}
                : new Path[]{ModPaths.resources(), ModPaths.cache()};
        for (Path base : walkBases) {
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
    private static byte[] resolveFontBytes(String fontId) {
        String clean = fontId.replace('\\', '/').trim();
        while (clean.startsWith("/")) clean = clean.substring(1);
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String cand : new String[]{clean, "assets/" + clean, "fonts/" + clean}) {
                byte[] b = com.scriptcraft.resources.ClientResourceVault.readBytes(cand);
                if (b != null && b.length > 0) return b;
            }
            String fileName = clean.contains("/") ? clean.substring(clean.lastIndexOf('/') + 1) : clean;
            String foundPath = com.scriptcraft.resources.ClientResourceVault.findPathByFileName(fileName);
            if (foundPath != null) {
                byte[] b = com.scriptcraft.resources.ClientResourceVault.readBytes(foundPath);
                if (b != null && b.length > 0) return b;
            }
        }
        Path file = resolveFontFile(fontId);
        if (file == null) return null;
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            return null;
        }
    }

    @Nullable
    private static BakedFont getOrBakeFont(@Nullable String fontId, float displayHeight) {
        if (fontId == null || fontId.isBlank() || isVanillaFont(fontId)) {
            return null;
        }
        float effDisplay = displayHeight <= 0f ? 11f : Math.max(6f, Math.min(72f, displayHeight));
        String key = fontId.toLowerCase(Locale.ROOT) + "@" + Math.round(effDisplay);
        if (FONT_CACHE.containsKey(key)) {
            BakedFont cached = FONT_CACHE.get(key);
            return cached != null && cached.valid ? cached : null;
        }
        byte[] bytes = resolveFontBytes(fontId);
        if (bytes == null || bytes.length == 0) {
            FONT_CACHE.put(key, new BakedFont(null, 1, 1, effDisplay, 1f, 0, effDisplay, null, null, false));
            return null;
        }
        ByteBuffer ttfBuf = null;
        try {
            ttfBuf = MemoryUtil.memAlloc(bytes.length);
            ttfBuf.put(bytes);
            ttfBuf.flip();

            STBTTFontinfo info = STBTTFontinfo.create();
            if (!STBTruetype.stbtt_InitFont(info, ttfBuf)) {
                FONT_CACHE.put(key, new BakedFont(null, 1, 1, effDisplay, 1f, 0, effDisplay, null, null, false));
                return null;
            }
            // Суперсэмплинг 2.5x в HD-атласе 1024x1024 + билинейная фильтрация = чёткий и гладкий шрифт без пикселизации
            float supersample = effDisplay <= 20f ? 2.5f : (effDisplay <= 36f ? 2.0f : 1.5f);
            float bakePx = effDisplay * supersample;
            float scale = STBTruetype.stbtt_ScaleForPixelHeight(info, effDisplay);
            float ascentPx;
            float lineH;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer asc = stack.mallocInt(1);
                IntBuffer desc = stack.mallocInt(1);
                IntBuffer gap = stack.mallocInt(1);
                STBTruetype.stbtt_GetFontVMetrics(info, asc, desc, gap);
                ascentPx = asc.get(0) * scale;
                lineH = Math.max(8f, (asc.get(0) - desc.get(0) + gap.get(0)) * scale);
            }

            int atlasW = 1024;
            int atlasH = 1024;
            ByteBuffer bitmap = MemoryUtil.memAlloc(atlasW * atlasH);
            STBTTBakedChar.Buffer ascii = STBTTBakedChar.malloc(96);
            STBTTBakedChar.Buffer cyr = STBTTBakedChar.malloc(256);

            STBTruetype.stbtt_BakeFontBitmap(ttfBuf, bakePx, bitmap, atlasW, atlasH / 2, 32, ascii);
            ByteBuffer lowerHalf = MemoryUtil.memSlice(bitmap, atlasW * (atlasH / 2), atlasW * (atlasH / 2));
            STBTruetype.stbtt_BakeFontBitmap(ttfBuf, bakePx, lowerHalf, atlasW, atlasH / 2, 0x0400, cyr);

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
            dyn.setFilter(true, false);
            ResourceLocation texId = new ResourceLocation(ScriptCraft.MODID, "nvg_font/" + (++fontTexSeq));
            Minecraft.getInstance().getTextureManager().register(texId, dyn);

            BakedFont bf = new BakedFont(texId, atlasW, atlasH, effDisplay, supersample, ascentPx, lineH, ascii, cyr, true);
            FONT_CACHE.put(key, bf);
            return bf;
        } catch (Throwable t) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Failed to load font '{}': {}", fontId, t.getMessage());
            FONT_CACHE.put(key, new BakedFont(null, 1, 1, effDisplay, 1f, 0, effDisplay, null, null, false));
            return null;
        } finally {
            if (ttfBuf != null) {
                MemoryUtil.memFree(ttfBuf);
            }
        }
    }

    // ------------------------------------------------------------------ измерение, перенос и отрисовка текста

    public static int measureWidth(Font mcFont, @Nullable String fontId, String text) {
        return measureWidth(mcFont, fontId, 0, text);
    }

    public static int measureWidth(Font mcFont, @Nullable String fontId, int fontSize, String text) {
        if (text == null || text.isEmpty()) return 0;
        BakedFont bf = getOrBakeFont(fontId, fontSize > 0 ? fontSize : 11f);
        if (bf == null) {
            boolean rich = com.scriptcraft.util.TextFormat.hasRichColors(text);
            int baseW = (!rich && (fontId == null || fontId.isBlank() || "default".equalsIgnoreCase(fontId)))
                    ? mcFont.width(text)
                    : mcFont.width(styledVanilla(fontId, text));
            if (fontSize > 0 && fontSize != 10) {
                return Math.max(0, Math.round(baseW * (fontSize / 10.0f)));
            }
            return baseW;
        }
        String clean = stripFormatting(text);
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
                    xb.put(0, xb.get(0) + mcFont.width(String.valueOf(c)) * bf.supersample);
                }
            }
            w = xb.get(0) / bf.supersample;
        }
        return Math.max(0, Math.round(w));
    }

    public static int lineHeight(Font mcFont, @Nullable String fontId) {
        return lineHeight(mcFont, fontId, 0);
    }

    public static int lineHeight(Font mcFont, @Nullable String fontId, int fontSize) {
        BakedFont bf = getOrBakeFont(fontId, fontSize > 0 ? fontSize : 11f);
        if (bf == null) {
            if (fontSize > 0 && fontSize != 10) {
                return Math.max(6, Math.round(mcFont.lineHeight * (fontSize / 10.0f)));
            }
            return mcFont.lineHeight;
        }
        return Math.max(7, Math.round(bf.lineHeight));
    }

    /**
     * Переносит строки строго по пиксельной границе {@code wrapWidth}.
     * Если {@code wrapWidth <= 0} — перенос выключен (учитываются только явные \n / %nl% / %newline%).
     * Пробелы внутри строки сохраняются на одной линии до достижения {@code wrapWidth};
     * если отдельное слово длиннее {@code wrapWidth}, оно аккуратно переносится по символам,
     * а цветовые/стилевые §-коды переносятся на следующую строку.
     */
    public static List<String> wrapLines(Font mcFont, @Nullable String fontId, String text, int wrapWidth) {
        return wrapLines(mcFont, fontId, 0, text, wrapWidth);
    }

    public static List<String> wrapLines(Font mcFont, @Nullable String fontId, int fontSize, String text, int wrapWidth) {
        String norm = text == null ? "" : text
                .replace("%nl%", "\n")
                .replace("%newline%", "\n")
                .replace("\\n", "\n");
        String[] paragraphs = norm.split("\n", -1);
        if (wrapWidth <= 0) {
            return List.of(paragraphs);
        }
        int limit = Math.max(8, wrapWidth);
        List<String> out = new ArrayList<>();
        String activeFormat = "";
        for (String para : paragraphs) {
            String fullPara = activeFormat.isEmpty() || para.isEmpty() ? para : (activeFormat + para);
            if (para.isEmpty()) {
                out.add("");
                continue;
            }
            if (measureWidth(mcFont, fontId, fontSize, fullPara) <= limit) {
                out.add(fullPara);
                activeFormat = extractTrailingFormat(fullPara, activeFormat);
                continue;
            }
            wrapSingleParagraph(mcFont, fontId, fontSize, para, limit, activeFormat, out);
            if (!out.isEmpty()) {
                activeFormat = extractTrailingFormat(out.get(out.size() - 1), activeFormat);
            }
        }
        return out.isEmpty() ? List.of("") : out;
    }

    private static void wrapSingleParagraph(Font mcFont, @Nullable String fontId, int fontSize, String para,
                                            int limit, String initialFmt, List<String> out) {
        String curFmt = initialFmt;
        StringBuilder line = new StringBuilder(curFmt);
        int lineVisChars = 0;

        int i = 0;
        int n = para.length();
        while (i < n) {
            if (para.charAt(i) == ' ') {
                int spStart = i;
                while (i < n && para.charAt(i) == ' ') i++;
                if (lineVisChars == 0) {
                    if (spStart == 0) {
                        String spaces = para.substring(spStart, i);
                        if (measureWidth(mcFont, fontId, fontSize, line + spaces) <= limit) {
                            line.append(spaces);
                        }
                    }
                    continue;
                }
                String spaces = para.substring(spStart, i);
                int wordEnd = i;
                while (wordEnd < n && para.charAt(wordEnd) != ' ') wordEnd++;
                String nextWord = para.substring(i, wordEnd);
                if (nextWord.isEmpty()) {
                    if (measureWidth(mcFont, fontId, fontSize, line + spaces) <= limit) {
                        line.append(spaces);
                    }
                    break;
                }
                String candidate = line + spaces + nextWord;
                if (measureWidth(mcFont, fontId, fontSize, candidate) <= limit) {
                    line.append(spaces).append(nextWord);
                    curFmt = extractTrailingFormat(nextWord, curFmt);
                    lineVisChars += countVisibleChars(spaces) + countVisibleChars(nextWord);
                    i = wordEnd;
                } else {
                    out.add(line.toString());
                    line.setLength(0);
                    line.append(curFmt);
                    lineVisChars = 0;
                }
            } else {
                int wordEnd = i;
                while (wordEnd < n && para.charAt(wordEnd) != ' ') wordEnd++;
                String word = para.substring(i, wordEnd);
                i = wordEnd;

                String candidate = line.toString() + word;
                if (measureWidth(mcFont, fontId, fontSize, candidate) <= limit) {
                    line.append(word);
                    curFmt = extractTrailingFormat(word, curFmt);
                    lineVisChars += countVisibleChars(word);
                } else {
                    if (lineVisChars > 0) {
                        out.add(line.toString());
                        line.setLength(0);
                        line.append(curFmt);
                        lineVisChars = 0;
                    }
                    if (measureWidth(mcFont, fontId, fontSize, curFmt + word) <= limit) {
                        line.append(word);
                        curFmt = extractTrailingFormat(word, curFmt);
                        lineVisChars += countVisibleChars(word);
                    } else {
                        int wi = 0;
                        while (wi < word.length()) {
                            com.scriptcraft.util.TextFormat.TagMatch tm = com.scriptcraft.util.TextFormat.matchTag(word, wi);
                            if (tm != null) {
                                String code = word.substring(wi, wi + tm.length());
                                line.append(code);
                                curFmt = updateFormatState(curFmt, code, tm);
                                wi += tm.length();
                                continue;
                            }
                            char ch = word.charAt(wi);
                            String nextTry = line.toString() + ch;
                            if (lineVisChars > 0 && measureWidth(mcFont, fontId, fontSize, nextTry) > limit) {
                                out.add(line.toString());
                                line.setLength(0);
                                line.append(curFmt);
                                lineVisChars = 0;
                            }
                            line.append(ch);
                            lineVisChars++;
                            wi++;
                        }
                    }
                }
            }
        }
        if (lineVisChars > 0 || out.isEmpty()) {
            out.add(line.toString());
        }
    }

    private static int countVisibleChars(String s) {
        int count = 0;
        for (int i = 0; i < s.length(); ) {
            com.scriptcraft.util.TextFormat.TagMatch tm = com.scriptcraft.util.TextFormat.matchTag(s, i);
            if (tm != null) {
                i += tm.length();
            } else {
                count++;
                i++;
            }
        }
        return count;
    }

    private static String extractTrailingFormat(String text, String prevFmt) {
        String fmt = prevFmt == null ? "" : prevFmt;
        for (int i = 0; i < text.length(); ) {
            com.scriptcraft.util.TextFormat.TagMatch tm = com.scriptcraft.util.TextFormat.matchTag(text, i);
            if (tm != null) {
                String tok = text.substring(i, i + tm.length());
                fmt = updateFormatState(fmt, tok, tm);
                i += tm.length();
            } else {
                i++;
            }
        }
        return fmt;
    }

    private static String updateFormatState(String curFmt, String rawToken, com.scriptcraft.util.TextFormat.TagMatch tm) {
        if (tm.reset()) {
            return "";
        }
        if (tm.hasRgb()) {
            return rawToken;
        }
        if (tm.format() != null) {
            if (tm.format().isColor()) {
                return rawToken;
            }
            return curFmt.contains(rawToken) ? curFmt : (curFmt + rawToken);
        }
        return curFmt;
    }

    public static void drawTextLine(GuiGraphics g, Font mcFont, @Nullable String fontId,
                                    String text, int x, int y, int argb, boolean shadow) {
        drawTextLine(g, mcFont, fontId, 0, text, x, y, argb, shadow);
    }

    public static void drawTextLine(GuiGraphics g, Font mcFont, @Nullable String fontId, int fontSize,
                                    String text, int x, int y, int argb, boolean shadow) {
        if (text == null || text.isEmpty()) return;
        BakedFont bf = getOrBakeFont(fontId, fontSize > 0 ? fontSize : 11f);
        if (bf == null) {
            boolean rich = com.scriptcraft.util.TextFormat.hasRichColors(text);
            boolean useDefaultPlain = !rich && (fontId == null || fontId.isBlank() || "default".equalsIgnoreCase(fontId));
            boolean scaleVanilla = fontSize > 0 && fontSize != 10;
            if (scaleVanilla) {
                float sc = fontSize / 10.0f;
                g.pose().pushPose();
                g.pose().translate(x, y, 0f);
                g.pose().scale(sc, sc, 1f);
                if (useDefaultPlain) {
                    g.drawString(mcFont, text, 0, 0, argb, shadow);
                } else {
                    g.drawString(mcFont, styledVanilla(fontId, text), 0, 0, argb, shadow);
                }
                g.pose().popPose();
            } else if (useDefaultPlain) {
                g.drawString(mcFont, text, x, y, argb, shadow);
            } else {
                g.drawString(mcFont, styledVanilla(fontId, text), x, y, argb, shadow);
            }
            return;
        }
        g.flush();
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) a = 255;
        float fa = a / 255f;
        List<com.scriptcraft.util.TextFormat.ColorSegment> segments =
                com.scriptcraft.util.TextFormat.parseSegments(text, argb & 0x00FFFFFF);
        if (segments.isEmpty()) return;

        long obfTick = System.currentTimeMillis() / 45L;
        if (shadow) {
            drawBakedSegments(g, mcFont, bf, segments, x + 0.8f, y + 0.8f, fa * 0.6f, true, obfTick);
        }
        drawBakedSegments(g, mcFont, bf, segments, x, y, fa, false, obfTick);
    }

    private static final char[] OBF_NARROW = "!|:;.,'`iIl1".toCharArray();
    private static final char[] OBF_WIDE = "WMmw@#%&80$X".toCharArray();
    private static final char[] OBF_NORMAL = "ABCDEFGHJKLPQRSTUVXYZabcdefghknopqrstuvxyz02345679#$%&?+=~*".toCharArray();

    private static char pickObfuscatedGlyph(char orig, long obfTick, int charIdx) {
        char[] pool;
        if (orig == 'i' || orig == 'l' || orig == 'I' || orig == '!' || orig == '|' || orig == ':'
                || orig == ';' || orig == '.' || orig == ',' || orig == '\'' || orig == '`') {
            pool = OBF_NARROW;
        } else if (orig == 'W' || orig == 'M' || orig == 'w' || orig == 'm' || orig == '@'
                || orig == '%' || orig == '&' || orig == '#' || orig == 'Ш' || orig == 'Щ'
                || orig == 'Ж' || orig == 'Ф' || orig == 'Ю' || orig == 'ш' || orig == 'щ'
                || orig == 'ж' || orig == 'ф' || orig == 'ю') {
            pool = OBF_WIDE;
        } else {
            pool = OBF_NORMAL;
        }
        int h = (int) ((obfTick * 0x9E3779B9L) ^ (charIdx * 0x85EBCA6BL) ^ (orig * 31L));
        return pool[Math.floorMod(h, pool.length)];
    }

    private static void drawBakedSegments(GuiGraphics g, Font mcFont, BakedFont bf,
                                          List<com.scriptcraft.util.TextFormat.ColorSegment> segments,
                                          float startX, float startY, float alpha, boolean shadowPass, long obfTick) {
        float invSup = 1.0f / bf.supersample;
        float baselineY = (startY + bf.ascent - 1.0f) * bf.supersample;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderTexture(0, bf.texId);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

        int ia = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        List<int[]> fallbackChars = null;
        List<float[]> decoLines = null;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer xb = stack.floats(startX * bf.supersample);
            FloatBuffer yb = stack.floats(baselineY);
            FloatBuffer tmpX = stack.floats(0f);
            FloatBuffer tmpY = stack.floats(baselineY);
            STBTTAlignedQuad q = STBTTAlignedQuad.malloc(stack);
            int globalCharIdx = 0;

            for (com.scriptcraft.util.TextFormat.ColorSegment seg : segments) {
                int ir = shadowPass ? 20 : ((seg.rgb() >> 16) & 0xFF);
                int ig = shadowPass ? 20 : ((seg.rgb() >> 8) & 0xFF);
                int ib = shadowPass ? 26 : (seg.rgb() & 0xFF);
                int segCol = (ia << 24) | (ir << 16) | (ig << 8) | ib;
                float segStartX = xb.get(0) * invSup;
                String s = seg.text();

                for (int i = 0; i < s.length(); i++) {
                    char origChar = s.charAt(i);
                    int gIdx = globalCharIdx++;
                    char c = (seg.obfuscated() && !Character.isWhitespace(origChar))
                            ? pickObfuscatedGlyph(origChar, obfTick, gIdx)
                            : origChar;
                    float vOff = 0f;
                    if (seg.obfuscated() && !Character.isWhitespace(origChar)) {
                        // Сохраняем точную ширину исходного символа, чтобы текст с &k не дёргался при выравнивании
                        float cellStartX = xb.get(0);
                        float cellAdv;
                        if (origChar >= 32 && origChar < 128) {
                            cellAdv = bf.asciiChars.get(origChar - 32).xadvance();
                        } else if (origChar >= 0x0400 && origChar <= 0x04FF) {
                            cellAdv = bf.cyrChars.get(origChar - 0x0400).xadvance();
                        } else {
                            cellAdv = mcFont.width(String.valueOf(origChar)) * bf.supersample;
                        }
                        float glyphAdv = bf.asciiChars.get(c - 32).xadvance();
                        tmpX.put(0, cellStartX + (cellAdv - glyphAdv) * 0.5f);
                        tmpY.put(0, baselineY);
                        STBTruetype.stbtt_GetBakedQuad(bf.asciiChars, bf.texW, bf.texH, c - 32, tmpX, tmpY, q, true);
                        xb.put(0, cellStartX + cellAdv);
                    } else if (c >= 32 && c < 128) {
                        STBTruetype.stbtt_GetBakedQuad(bf.asciiChars, bf.texW, bf.texH, c - 32, xb, yb, q, true);
                    } else if (c >= 0x0400 && c <= 0x04FF) {
                        STBTruetype.stbtt_GetBakedQuad(bf.cyrChars, bf.texW, bf.texH, c - 0x0400, xb, yb, q, true);
                        vOff = 0.5f;
                    } else {
                        float curX = xb.get(0);
                        if (fallbackChars == null) fallbackChars = new ArrayList<>();
                        fallbackChars.add(new int[]{c, Math.round(curX * invSup), Math.round(startY), segCol});
                        xb.put(0, curX + mcFont.width(String.valueOf(c)) * bf.supersample);
                        continue;
                    }
                    float x0 = q.x0() * invSup, y0 = q.y0() * invSup;
                    float x1 = q.x1() * invSup, y1 = q.y1() * invSup;
                    float skew = seg.italic() ? 1.4f : 0f;
                    buf.vertex(mat, x0 + skew, y0, 0.03f).uv(q.s0(), q.t0() + vOff).color(ir, ig, ib, ia).endVertex();
                    buf.vertex(mat, x0,        y1, 0.03f).uv(q.s0(), q.t1() + vOff).color(ir, ig, ib, ia).endVertex();
                    buf.vertex(mat, x1,        y1, 0.03f).uv(q.s1(), q.t1() + vOff).color(ir, ig, ib, ia).endVertex();
                    buf.vertex(mat, x1 + skew, y0, 0.03f).uv(q.s1(), q.t0() + vOff).color(ir, ig, ib, ia).endVertex();
                    if (seg.bold()) {
                        float bx = 0.55f;
                        buf.vertex(mat, x0 + bx + skew, y0, 0.03f).uv(q.s0(), q.t0() + vOff).color(ir, ig, ib, ia).endVertex();
                        buf.vertex(mat, x0 + bx,        y1, 0.03f).uv(q.s0(), q.t1() + vOff).color(ir, ig, ib, ia).endVertex();
                        buf.vertex(mat, x1 + bx,        y1, 0.03f).uv(q.s1(), q.t1() + vOff).color(ir, ig, ib, ia).endVertex();
                        buf.vertex(mat, x1 + bx + skew, y0, 0.03f).uv(q.s1(), q.t0() + vOff).color(ir, ig, ib, ia).endVertex();
                    }
                }
                float segEndX = xb.get(0) * invSup;
                if (!shadowPass && segEndX > segStartX) {
                    if (seg.underline()) {
                        if (decoLines == null) decoLines = new ArrayList<>();
                        decoLines.add(new float[]{segStartX, startY + bf.ascent + 0.5f, segEndX, Float.intBitsToFloat(segCol)});
                    }
                    if (seg.strikethrough()) {
                        if (decoLines == null) decoLines = new ArrayList<>();
                        decoLines.add(new float[]{segStartX, startY + bf.ascent * 0.58f, segEndX, Float.intBitsToFloat(segCol)});
                    }
                }
            }
        }
        tess.end();
        RenderSystem.disableBlend();

        if (decoLines != null) {
            for (float[] dl : decoLines) {
                int lx0 = Math.round(dl[0]);
                int ly = Math.round(dl[1]);
                int lx1 = Math.round(dl[2]);
                int col = Float.floatToRawIntBits(dl[3]);
                g.fill(lx0, ly, Math.max(lx0 + 1, lx1), ly + 1, col);
            }
        }

        if (fallbackChars != null) {
            for (int[] fc : fallbackChars) {
                g.drawString(mcFont, String.valueOf((char) fc[0]), fc[1], fc[2], fc[3], false);
            }
        }
    }

    /**
     * Единый рендер текста с поддержкой шрифта, размера шрифта, переноса слов по границе wrapW и H/V выравнивания.
     */
    public static void drawAlignedText(GuiGraphics g, Font mcFont, @Nullable String fontId, String text,
                                       int x, int y, int boxW, int boxH,
                                       byte hAlign, byte vAlign, int wrapW,
                                       int argb, boolean shadow) {
        drawAlignedText(g, mcFont, fontId, 0, text, x, y, boxW, boxH, hAlign, vAlign, wrapW, argb, shadow);
    }

    public static void drawAlignedText(GuiGraphics g, Font mcFont, @Nullable String fontId, int fontSize, String text,
                                       int x, int y, int boxW, int boxH,
                                       byte hAlign, byte vAlign, int wrapW,
                                       int argb, boolean shadow) {
        if (text == null || text.isEmpty()) return;
        int effWrap = wrapW > 0 ? wrapW : 0;
        List<String> lines = wrapLines(mcFont, fontId, fontSize, text, effWrap);
        int lh = lineHeight(mcFont, fontId, fontSize);
        int step = lh + 2;
        int totalH = Math.max(lh, lines.size() * step - 2);

        int startY = switch (vAlign) {
            case ScreenMeta.VALIGN_BOTTOM -> y + Math.max(0, boxH - totalH);
            case ScreenMeta.VALIGN_MIDDLE -> y + (boxH - totalH) / 2;
            default -> y;
        };

        for (int i = 0; i < lines.size(); i++) {
            String ln = lines.get(i);
            int lw = measureWidth(mcFont, fontId, fontSize, ln);
            int lx = switch (hAlign) {
                case ScreenMeta.ALIGN_RIGHT -> x + Math.max(0, boxW - lw);
                case ScreenMeta.ALIGN_CENTER -> x + (boxW - lw) / 2;
                default -> x;
            };
            drawTextLine(g, mcFont, fontId, fontSize, ln, lx, startY + i * step, argb, shadow);
        }
    }

    private static String stripFormatting(String s) {
        return com.scriptcraft.util.TextFormat.stripAllFormatting(s);
    }

    // ------------------------------------------------------------------ Сглаженная векторная геометрия (Sub-pixel AA)

    private static void buildRoundedContour(float x, float y, float w, float h, float radius,
                                            float[] outX, float[] outY, float[] normX, float[] normY) {
        float r = Math.max(0f, Math.min(radius, Math.min(w, h) * 0.5f));
        float cx0 = x + w - r, cy0 = y + r;
        float cx1 = x + w - r, cy1 = y + h - r;
        float cx2 = x + r,     cy2 = y + h - r;
        float cx3 = x + r,     cy3 = y + r;
        int stride = CORNER_SEGS + 1;
        for (int idx = 0; idx < CONTOUR_LEN; idx++) {
            int c = idx / stride;
            float cx = (c == 0 || c == 1) ? cx0 : cx2;
            float cy = (c == 0 || c == 3) ? cy0 : cy1;
            float nx = CORNER_COS[idx];
            float ny = CORNER_SIN[idx];
            outX[idx] = cx + nx * r;
            outY[idx] = cy + ny * r;
            normX[idx] = nx;
            normY[idx] = ny;
        }
    }

    private static int sampleGrad(float vx, float vy, float x, float y, float w, float h,
                                  int cTL, int cTR, int cBR, int cBL) {
        if (cTL == cTR && cTL == cBR && cTL == cBL) return cTL;
        float tx = w > 0.001f ? Math.max(0f, Math.min(1f, (vx - x) / w)) : 0f;
        float ty = h > 0.001f ? Math.max(0f, Math.min(1f, (vy - y) / h)) : 0f;
        int top = lerpColor(cTL, cTR, tx);
        int bot = lerpColor(cBL, cBR, tx);
        return lerpColor(top, bot, ty);
    }

    private static int lerpColor(int c1, int c2, float t) {
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int a2 = (c2 >>> 24) & 0xFF, r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
        return (Math.round(a1 + (a2 - a1) * t) << 24)
                | (Math.round(r1 + (r2 - r1) * t) << 16)
                | (Math.round(g1 + (g2 - g1) * t) << 8)
                | Math.round(b1 + (b2 - b1) * t);
    }

    private static void putVertex(BufferBuilder buf, Matrix4f mat, float vx, float vy, int argb, float alphaMul) {
        int a = Math.round(((argb >>> 24) & 0xFF) * alphaMul);
        int r = (argb >> 16) & 0xFF;
        int gr = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        buf.vertex(mat, vx, vy, 0f).color(r, gr, b, Math.max(0, Math.min(255, a))).endVertex();
    }

    private static void restoreNvgGlState() {
        if (!ElementRenderer.isInWorld3D()) {
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    /** Сглаженный прямоугольник со скруглением и 4-угловым градиентом (NanoVG nvgRoundedRect + nvgLinearGradient). */
    public static void nvgFillRoundedRect(GuiGraphics g, float x, float y, float w, float h, float radius,
                                          int cTL, int cTR, int cBR, int cBL) {
        if (w <= 0.5f || h <= 0.5f) return;
        if (((cTL >>> 24) | (cTR >>> 24) | (cBR >>> 24) | (cBL >>> 24)) == 0) return;
        g.flush();

        int n = CONTOUR_LEN;
        float[] px = TMP_PX;
        float[] py = TMP_PY;
        float[] nx = TMP_NX;
        float[] ny = TMP_NY;
        buildRoundedContour(x, y, w, h, radius, px, py, nx, ny);

        float aa = Math.min(AA_FRINGE, Math.min(w, h) * 0.25f);
        float inOff = -aa * 0.45f;
        float outOff = aa * 0.55f;

        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // Внутренний плотный веер
        float cx = x + w * 0.5f;
        float cy = y + h * 0.5f;
        int centerCol = sampleGrad(cx, cy, x, y, w, h, cTL, cTR, cBR, cBL);
        buf.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        putVertex(buf, mat, cx, cy, centerCol, 1f);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            float vx = px[k] + nx[k] * inOff;
            float vy = py[k] + ny[k] * inOff;
            int vc = sampleGrad(px[k], py[k], x, y, w, h, cTL, cTR, cBR, cBL);
            putVertex(buf, mat, vx, vy, vc, 1f);
        }
        tess.end();

        // Сглаженная AA-кромка (альфа плавно уходит в 0)
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            int vc = sampleGrad(px[k], py[k], x, y, w, h, cTL, cTR, cBR, cBL);
            putVertex(buf, mat, px[k] + nx[k] * inOff, py[k] + ny[k] * inOff, vc, 1f);
            putVertex(buf, mat, px[k] + nx[k] * outOff, py[k] + ny[k] * outOff, vc, 0f);
        }
        tess.end();

        restoreNvgGlState();
    }

    public static void nvgFillRoundedSolid(GuiGraphics g, float x, float y, float w, float h, float radius, int argb) {
        nvgFillRoundedRect(g, x, y, w, h, radius, argb, argb, argb, argb);
    }

    public static void nvgFillRoundedGradient(GuiGraphics g, float x, float y, float w, float h, float radius,
                                              int c1, int c2, boolean horizontal) {
        if (c2 == 0 || c1 == c2) {
            nvgFillRoundedSolid(g, x, y, w, h, radius, c1);
        } else if (horizontal) {
            nvgFillRoundedRect(g, x, y, w, h, radius, c1, c2, c2, c1);
        } else {
            nvgFillRoundedRect(g, x, y, w, h, radius, c1, c1, c2, c2);
        }
    }

    /** Мягкая векторная тень (аналог nvgBoxGradient). */
    public static void nvgDropShadow(GuiGraphics g, float x, float y, float w, float h,
                                     float radius, float spread, float offsetY, int shadowColor) {
        int baseA = (shadowColor >>> 24) & 0xFF;
        if (baseA <= 0 || spread <= 0.2f || w <= 0f || h <= 0f) return;
        g.flush();

        int n = CONTOUR_LEN;
        float[] px = TMP_PX;
        float[] py = TMP_PY;
        float[] nx = TMP_NX;
        float[] ny = TMP_NY;
        buildRoundedContour(x, y + offsetY, w, h, radius, px, py, nx, ny);

        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // Внутренняя подложка тени
        float cx = x + w * 0.5f;
        float cy = y + offsetY + h * 0.5f;
        buf.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        putVertex(buf, mat, cx, cy, shadowColor, 0.85f);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            putVertex(buf, mat, px[k] - nx[k] * 0.5f, py[k] - ny[k] * 0.5f, shadowColor, 0.75f);
        }
        tess.end();

        // Плавный перьевой градиент тени наружу на ширину spread
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            putVertex(buf, mat, px[k] - nx[k] * 0.5f, py[k] - ny[k] * 0.5f, shadowColor, 0.75f);
            putVertex(buf, mat, px[k] + nx[k] * spread, py[k] + ny[k] * spread, shadowColor, 0f);
        }
        tess.end();

        restoreNvgGlState();
    }

    /** Сглаженная векторная обводка со скруглением (NanoVG nvgStroke). */
    public static void nvgStrokeRoundedRect(GuiGraphics g, float x, float y, float w, float h,
                                            float radius, float strokeW, int topCol, int botCol) {
        if (strokeW <= 0.05f || w <= 1f || h <= 1f) return;
        if (((topCol >>> 24) | (botCol >>> 24)) == 0) return;
        g.flush();

        float half = strokeW * 0.5f;
        float inset = Math.max(0.5f, half);
        int n = CONTOUR_LEN;
        float[] px = TMP_PX;
        float[] py = TMP_PY;
        float[] nx = TMP_NX;
        float[] ny = TMP_NY;
        buildRoundedContour(x + inset, y + inset, Math.max(1f, w - inset * 2f), Math.max(1f, h - inset * 2f),
                Math.max(0f, radius - inset), px, py, nx, ny);

        float coreHalf = Math.max(0.15f, half - 0.35f);
        float aa = 0.65f;

        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // Внутренняя AA-кромка
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            int vc = sampleGrad(px[k], py[k], x, y, w, h, topCol, topCol, botCol, botCol);
            putVertex(buf, mat, px[k] - nx[k] * (coreHalf + aa), py[k] - ny[k] * (coreHalf + aa), vc, 0f);
            putVertex(buf, mat, px[k] - nx[k] * coreHalf, py[k] - ny[k] * coreHalf, vc, 1f);
        }
        tess.end();

        // Основная полоса рамки
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            int vc = sampleGrad(px[k], py[k], x, y, w, h, topCol, topCol, botCol, botCol);
            putVertex(buf, mat, px[k] - nx[k] * coreHalf, py[k] - ny[k] * coreHalf, vc, 1f);
            putVertex(buf, mat, px[k] + nx[k] * coreHalf, py[k] + ny[k] * coreHalf, vc, 1f);
        }
        tess.end();

        // Внешняя AA-кромка
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= n; i++) {
            int k = i % n;
            int vc = sampleGrad(px[k], py[k], x, y, w, h, topCol, topCol, botCol, botCol);
            putVertex(buf, mat, px[k] + nx[k] * coreHalf, py[k] + ny[k] * coreHalf, vc, 1f);
            putVertex(buf, mat, px[k] + nx[k] * (coreHalf + aa), py[k] + ny[k] * (coreHalf + aa), vc, 0f);
        }
        tess.end();

        restoreNvgGlState();
    }

    /** Идеально гладкий векторный круг с AA-сглаживанием. */
    public static void nvgFillCircle(GuiGraphics g, float cx, float cy, float radius, int innerCol, int outerCol) {
        if (radius <= 0.3f) return;
        g.flush();
        int segs = CIRCLE_SEGS;
        float aa = Math.min(0.8f, radius * 0.35f);
        float rIn = Math.max(0.1f, radius - aa * 0.5f);
        float rOut = radius + aa * 0.5f;

        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        buf.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        putVertex(buf, mat, cx, cy, innerCol, 1f);
        for (int i = 0; i <= segs; i++) {
            putVertex(buf, mat, cx + CIRCLE_COS[i] * rIn, cy + CIRCLE_SIN[i] * rIn, outerCol, 1f);
        }
        tess.end();

        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= segs; i++) {
            float cos = CIRCLE_COS[i];
            float sin = CIRCLE_SIN[i];
            putVertex(buf, mat, cx + cos * rIn, cy + sin * rIn, outerCol, 1f);
            putVertex(buf, mat, cx + cos * rOut, cy + sin * rOut, outerCol, 0f);
        }
        tess.end();

        restoreNvgGlState();
    }

    /** Антиалиасинговая векторная линия NanoVG (для чётких иконок Studio и графики). */
    public static void nvgLine(GuiGraphics g, float x1, float y1, float x2, float y2, float thickness, int argb) {
        if (((argb >>> 24) & 0xFF) == 0 || thickness <= 0.1f) return;
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.05f) return;
        float nx = -dy / len;
        float ny = dx / len;
        float core = Math.max(0.35f, thickness * 0.5f - 0.35f);
        float outer = core + 0.65f;

        g.flush();
        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // Ядро линии
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        putVertex(buf, mat, x1 - nx * core, y1 - ny * core, argb, 1f);
        putVertex(buf, mat, x1 + nx * core, y1 + ny * core, argb, 1f);
        putVertex(buf, mat, x2 - nx * core, y2 - ny * core, argb, 1f);
        putVertex(buf, mat, x2 + nx * core, y2 + ny * core, argb, 1f);
        tess.end();

        // Мягкие AA-кромки по бокам
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        putVertex(buf, mat, x1 - nx * outer, y1 - ny * outer, argb, 0f);
        putVertex(buf, mat, x1 - nx * core, y1 - ny * core, argb, 1f);
        putVertex(buf, mat, x2 - nx * outer, y2 - ny * outer, argb, 0f);
        putVertex(buf, mat, x2 - nx * core, y2 - ny * core, argb, 1f);
        tess.end();

        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        putVertex(buf, mat, x1 + nx * core, y1 + ny * core, argb, 1f);
        putVertex(buf, mat, x1 + nx * outer, y1 + ny * outer, argb, 0f);
        putVertex(buf, mat, x2 + nx * core, y2 + ny * core, argb, 1f);
        putVertex(buf, mat, x2 + nx * outer, y2 + ny * outer, argb, 0f);
        tess.end();

        restoreNvgGlState();
    }

    /** Антиалиасинговая векторная дуга или окружность NanoVG (углы в градусах, 0° = вправо, по часовой вниз). */
    public static void nvgStrokeArc(GuiGraphics g, float cx, float cy, float radius,
                                    float startDeg, float endDeg, float thickness, int argb) {
        if (((argb >>> 24) & 0xFF) == 0 || radius <= 0.3f || thickness <= 0.1f) return;
        float span = endDeg - startDeg;
        if (Math.abs(span) < 1f) return;
        int segs = Math.max(8, Math.min(48, Math.round(Math.abs(span) / 10f)));
        float coreHalf = Math.max(0.35f, thickness * 0.5f - 0.32f);
        float aa = 0.62f;
        float rInCore = Math.max(0.1f, radius - coreHalf);
        float rOutCore = radius + coreHalf;
        float rInAA = Math.max(0f, rInCore - aa);
        float rOutAA = rOutCore + aa;

        g.flush();
        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // Внутренняя AA-кромка
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= segs; i++) {
            double rad = Math.toRadians(startDeg + span * (i / (double) segs));
            float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
            putVertex(buf, mat, cx + cos * rInAA, cy + sin * rInAA, argb, 0f);
            putVertex(buf, mat, cx + cos * rInCore, cy + sin * rInCore, argb, 1f);
        }
        tess.end();

        // Плотное тело дуги
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= segs; i++) {
            double rad = Math.toRadians(startDeg + span * (i / (double) segs));
            float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
            putVertex(buf, mat, cx + cos * rInCore, cy + sin * rInCore, argb, 1f);
            putVertex(buf, mat, cx + cos * rOutCore, cy + sin * rOutCore, argb, 1f);
        }
        tess.end();

        // Внешняя AA-кромка
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= segs; i++) {
            double rad = Math.toRadians(startDeg + span * (i / (double) segs));
            float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
            putVertex(buf, mat, cx + cos * rOutCore, cy + sin * rOutCore, argb, 1f);
            putVertex(buf, mat, cx + cos * rOutAA, cy + sin * rOutAA, argb, 0f);
        }
        tess.end();

        restoreNvgGlState();
    }

    /** Заполненный треугольник NanoVG (стрелки, указатели, наконечники иконок). */
    public static void nvgFillTriangle(GuiGraphics g, float x1, float y1, float x2, float y2, float x3, float y3, int argb) {
        if (((argb >>> 24) & 0xFF) == 0) return;
        g.flush();
        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        putVertex(buf, mat, x1, y1, argb, 1f);
        putVertex(buf, mat, x2, y2, argb, 1f);
        putVertex(buf, mat, x3, y3, argb, 1f);
        tess.end();

        restoreNvgGlState();
    }

    // ------------------------------------------------------------------ NanoVG векторные стили всех элементов GUI/HUD

    /** Векторная карточка / панель (box ... design nanovg). */
    public static void drawNanoBox(GuiGraphics g, int x, int y, int w, int h,
                                   int color1, int color2, int borderCol, boolean horiz,
                                   int borderW, int radius, boolean shadow, boolean blur) {
        float r = radius > 0 ? Math.min(radius, Math.min(w, h) * 0.5f)
                : Math.min(9f, Math.max(4f, Math.min(w, h) * 0.16f));
        boolean hasFill = (color1 >>> 24) > 0 || (color2 >>> 24) > 0;
        if (hasFill) {
            if (shadow) {
                nvgDropShadow(g, x, y, w, h, r, 6.5f, 2.5f, 0x68000000);
            } else if ((color1 >>> 24) >= 48) {
                nvgDropShadow(g, x, y, w, h, r, 3.5f, 1.5f, 0x34000000);
            }
            if (blur) {
                nvgFillRoundedSolid(g, x - 1f, y - 1f, w + 2f, h + 2f, r + 1f, 0x360F172A);
            }
            int c1 = (color1 >>> 24) > 0 ? color1 : color2;
            int c2 = (color2 >>> 24) > 0 ? color2 : darken(c1, 18);
            nvgFillRoundedGradient(g, x, y, w, h, r, c1, c2, horiz);

            // Верхний стеклянный блик NanoVG (только если фон не прозрачный)
            if ((c1 >>> 24) >= 48 && w > 12 && h > 8) {
                float inset = Math.max(2f, r * 0.55f);
                nvgFillRoundedGradient(g, x + inset, y + 1.0f, Math.max(2f, w - inset * 2f), 1.4f, 0.7f,
                        blur ? 0x48FFFFFF : 0x2CFFFFFF, blur ? 0x48FFFFFF : 0x2CFFFFFF, true);
            }
        }
        if ((borderCol >>> 24) > 0 && borderW > 0) {
            float bw = Math.max(1f, borderW);
            nvgStrokeRoundedRect(g, x, y, w, h, r, bw, brighten(borderCol, 20), darken(borderCol, 16));
        }
    }

    /** Векторная кнопка NanoVG с учётом BoxStyle и buttonStyle (default|outline|ghost|neon|pill). */
    public static void drawNanoButton(GuiGraphics g, int x, int y, int w, int h,
                                      int accentColor, @Nullable ScreenMeta.BoxStyle bs,
                                      boolean hovered, boolean disabled) {
        drawNanoButtonEx(g, x, y, w, h, accentColor, bs, "", hovered, disabled);
    }

    public static void drawNanoButtonEx(GuiGraphics g, int x, int y, int w, int h,
                                        int accentColor, @Nullable ScreenMeta.BoxStyle bs, String btnStyle,
                                        boolean hovered, boolean disabled) {
        String st = btnStyle == null ? "" : btnStyle;
        float r = "pill".equals(st)
                ? Math.min(w, h) * 0.5f
                : ((bs != null && bs.radius() > 0)
                    ? Math.min(bs.radius(), Math.min(w, h) * 0.5f)
                    : Math.min(7.5f, Math.max(4f, h * 0.34f)));

        int rawBase = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg()
                : (((accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0) ? 0xFF2563EB : ensureAlpha(accentColor, 0xFF2563EB));
        int accent = ((accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0) ? 0xFF38BDF8 : ensureAlpha(accentColor, 0xFF38BDF8);

        if ("ghost".equals(st)) {
            if (!disabled && hovered) {
                int hg = (accent & 0x00FFFFFF) | 0x2E000000;
                nvgFillRoundedSolid(g, x, y, w, h, r, hg);
                nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, (accent & 0x00FFFFFF) | 0x66000000, (accent & 0x00FFFFFF) | 0x33000000);
            }
            return;
        }
        if ("outline".equals(st)) {
            int brd = disabled ? 0xFF475569 : (hovered ? brighten(accent, 22) : accent);
            if (!disabled && hovered) {
                nvgDropShadow(g, x, y, w, h, r, 4.5f, 0.8f, (accent & 0x00FFFFFF) | 0x44000000);
                nvgFillRoundedGradient(g, x, y, w, h, r, (accent & 0x00FFFFFF) | 0xCC000000, (darken(accent, 22) & 0x00FFFFFF) | 0xCC000000, false);
            } else {
                int fillBg = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : 0x440B1120;
                nvgFillRoundedSolid(g, x, y, w, h, r, fillBg);
            }
            nvgStrokeRoundedRect(g, x, y, w, h, r, hovered ? 1.5f : 1.2f, brd, darken(brd, 14));
            return;
        }
        if ("neon".equals(st)) {
            int neon = disabled ? 0xFF475569 : (hovered ? brighten(accent, 30) : accent);
            if (!disabled) {
                nvgDropShadow(g, x, y, w, h, r, hovered ? 8.5f : 5.5f, 0.0f, (neon & 0x00FFFFFF) | (hovered ? 0x88000000 : 0x55000000));
            }
            int bg1 = disabled ? 0xDD111827 : (hovered ? lerpColor(0xEE0A1020, neon, 0.24f) : 0xEE080D1A);
            int bg2 = disabled ? 0xDD0B0F1A : (hovered ? lerpColor(0xEE060A14, neon, 0.14f) : 0xEE050912);
            nvgFillRoundedGradient(g, x, y, w, h, r, bg1, bg2, false);
            nvgStrokeRoundedRect(g, x, y, w, h, r, hovered ? 1.7f : 1.3f, brighten(neon, 26), neon);
            return;
        }

        int topCol = disabled ? 0xFF1E293B : (hovered ? brighten(rawBase, 24) : brighten(rawBase, 8));
        int botCol;
        if (disabled) {
            botCol = 0xFF0F172A;
        } else if (bs != null && bs.grad() != 0) {
            botCol = hovered ? brighten(bs.grad(), 18) : bs.grad();
        } else {
            botCol = darken(topCol, 32);
        }

        if (!disabled) {
            float spread = (bs != null && bs.shadow()) ? 5.5f : (hovered ? 4.8f : 3.2f);
            int shCol = hovered ? ((topCol & 0x00FFFFFF) | 0x48000000) : 0x52000000;
            nvgDropShadow(g, x, y, w, h, r, spread, hovered ? 1.8f : 1.5f, shCol);
        }

        boolean horiz = bs != null && bs.horiz();
        nvgFillRoundedGradient(g, x, y, w, h, r, topCol, botCol, horiz);

        // Верхний внутренний блик
        if (!disabled && w > 10 && h > 6) {
            float in = Math.max(2f, r * 0.6f);
            nvgFillRoundedSolid(g, x + in, y + 1.1f, w - in * 2f, 1.2f, 0.6f, hovered ? 0x58FFFFFF : 0x36FFFFFF);
        }

        boolean hideBorder = bs != null && (bs.borderW() == 0 || (bs.border() != 0 && (bs.border() >>> 24) == 0));
        if (!hideBorder) {
            int brdTop;
            int brdBot;
            float brdW = (bs != null && (bs.border() >>> 24) > 0) ? Math.max(1f, bs.borderW()) : 1.1f;
            if (disabled) {
                brdTop = brdBot = 0xFF334155;
            } else if (bs != null && (bs.border() >>> 24) > 0) {
                int bc = bs.border();
                brdTop = hovered ? brighten(bc, 30) : bc;
                brdBot = darken(brdTop, 20);
            } else {
                brdTop = hovered ? 0xCCFFFFFF : 0x66FFFFFF;
                brdBot = hovered ? 0x66FFFFFF : 0x26FFFFFF;
            }
            nvgStrokeRoundedRect(g, x, y, w, h, r, brdW, brdTop, brdBot);
        }
    }

    /** Векторное поле ввода NanoVG с мягким свечением фокуса и стилями (default|underline|pill|flat). */
    public static void drawNanoInput(GuiGraphics g, int x, int y, int w, int h,
                                     int accentColor, @Nullable ScreenMeta.BoxStyle bs, boolean focused) {
        drawNanoInputEx(g, x, y, w, h, accentColor, bs, "", 0, focused);
    }

    public static void drawNanoInputEx(GuiGraphics g, int x, int y, int w, int h,
                                       int accentColor, @Nullable ScreenMeta.BoxStyle bs,
                                       String inputStyle, int focusColor, boolean focused) {
        String st = inputStyle == null ? "" : inputStyle;
        float r = "pill".equals(st)
                ? Math.min(w, h) * 0.5f
                : ("underline".equals(st) ? 2.5f
                    : ((bs != null && bs.radius() > 0)
                        ? Math.min(bs.radius(), Math.min(w, h) * 0.5f)
                        : Math.min(6.5f, Math.max(3.5f, h * 0.32f))));
        int accent = (focusColor >>> 24) > 0 ? focusColor
                : ((accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF38BDF8 : ensureAlpha(accentColor, 0xFF38BDF8));

        if ("underline".equals(st)) {
            boolean transparentBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
            if (!transparentBg) {
                int bg = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : (focused ? 0x4416243D : 0x260F172A);
                nvgFillRoundedSolid(g, x, y, w, h, 3f, bg);
            }
            int lineCol = focused ? accent : ((bs != null && (bs.border() >>> 24) > 0) ? bs.border() : 0xFF475569);
            float lineH = focused ? 2.0f : 1.1f;
            if (focused) {
                nvgFillRoundedSolid(g, x + 1, y + h - 3, Math.max(2, w - 2), 3f, 1.5f, (accent & 0x00FFFFFF) | 0x44000000);
            }
            nvgFillRoundedSolid(g, x, y + h - lineH, w, lineH, lineH * 0.5f, lineCol);
            return;
        }

        if ("flat".equals(st)) {
            boolean transparentBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
            if (!transparentBg) {
                int bg = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : (focused ? 0xCC162238 : 0x990E1525);
                nvgFillRoundedSolid(g, x, y, w, h, r, bg);
            }
            if (focused) {
                nvgStrokeRoundedRect(g, x, y, w, h, r, 1.1f, (accent & 0x00FFFFFF) | 0xAA000000, (accent & 0x00FFFFFF) | 0x66000000);
            }
            return;
        }

        boolean transparentBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
        if (!transparentBg) {
            if (focused) {
                nvgDropShadow(g, x, y, w, h, r, 4.8f, 0.5f, (accent & 0x00FFFFFF) | 0x55000000);
            } else {
                nvgDropShadow(g, x, y, w, h, r, 3.0f, 1.2f, 0x40000000);
            }
            int bg1 = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : 0xEE0B1120;
            int bg2 = (bs != null && (bs.grad() >>> 24) > 0) ? bs.grad() : ((bs != null && (bs.bg() >>> 24) > 0) ? bg1 : 0xEE111A2E);
            nvgFillRoundedGradient(g, x, y, w, h, r, bg1, bg2, bs != null && bs.horiz());
        }

        boolean hideBorder = bs != null && (bs.borderW() == 0 || (bs.border() != 0 && (bs.border() >>> 24) == 0));
        if (!hideBorder) {
            int brd = focused ? accent : ((bs != null && (bs.border() >>> 24) > 0) ? bs.border() : 0xFF3B4B66);
            float bw = focused ? 1.4f : ((bs != null && (bs.border() >>> 24) > 0) ? Math.max(1f, bs.borderW()) : 1.0f);
            nvgStrokeRoundedRect(g, x, y, w, h, r, bw, brd, focused ? darken(brd, 12) : brd);
        }
    }

    /** Векторный слайдер NanoVG с поддержкой стилей (default|pill|thin|neon|ticked) и цветов трека/ручки. */
    public static void drawNanoSlider(GuiGraphics g, int x, int y, int w, int h,
                                      double frac, int accentColor, @Nullable ScreenMeta.BoxStyle bs, boolean hovered) {
        drawNanoSliderEx(g, x, y, w, h, frac, accentColor, bs, "", 0, 0, hovered);
    }

    public static void drawNanoSliderEx(GuiGraphics g, int x, int y, int w, int h,
                                        double frac, int accentColor, @Nullable ScreenMeta.BoxStyle bs,
                                        String sliderStyle, int knobColOverride, int trackColOverride, boolean hovered) {
        double clamped = Math.max(0.0, Math.min(1.0, frac));
        String st = sliderStyle == null ? "" : sliderStyle;
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF38BDF8 : ensureAlpha(accentColor, 0xFF38BDF8);
        int knobCol = (knobColOverride >>> 24) > 0 ? knobColOverride : 0xFFFFFFFF;
        int trackBg = (trackColOverride >>> 24) > 0 ? trackColOverride : 0xCC070B14;

        if ("pill".equals(st)) {
            float trackH = Math.max(6f, Math.min(h - 2f, 12f));
            float tr = trackH * 0.5f;
            float ty = y + (h - trackH) * 0.5f;
            nvgDropShadow(g, x, ty, w, trackH, tr, 3.0f, 1.0f, 0x44000000);
            nvgFillRoundedSolid(g, x, ty, w, trackH, tr, trackBg);
            float fillW = (float) (w * clamped);
            if (fillW > 1.5f) {
                nvgFillRoundedGradient(g, x, ty, Math.max(trackH, fillW), trackH, tr, darken(accent, 12), brighten(accent, 28), true);
            }
            nvgStrokeRoundedRect(g, x, ty, w, trackH, tr, 1.0f, hovered ? accent : 0x66475569, 0x44334155);
            float knobR = Math.max(4.0f, trackH * 0.55f + (hovered ? 0.8f : 0f));
            float kx = x + Math.max(knobR, Math.min(w - knobR, (float) (w * clamped)));
            float ky = y + h * 0.5f;
            nvgFillCircle(g, kx, ky + 0.8f, knobR + 1.4f, 0x55000000, 0x00000000);
            nvgFillCircle(g, kx, ky, knobR, accent, brighten(accent, 25));
            nvgFillCircle(g, kx, ky, Math.max(1.8f, knobR - 1.5f), knobCol, darken(knobCol, 14));
            return;
        }

        if ("thin".equals(st) || "neon".equals(st)) {
            boolean isNeon = "neon".equals(st);
            float padX = 6f;
            float trackW = Math.max(8f, w - padX * 2f);
            float trackH = isNeon ? 4.5f : 3.0f;
            float tx = x + padX;
            float ty = h > 14 ? (y + h - trackH - 4.0f) : (y + (h - trackH) * 0.5f);
            nvgFillRoundedSolid(g, tx, ty, trackW, trackH, trackH * 0.5f, isNeon ? 0xDD060A14 : trackBg);
            float fillW = (float) (trackW * clamped);
            if (fillW > 1.0f) {
                if (isNeon) {
                    nvgDropShadow(g, tx, ty, Math.max(trackH, fillW), trackH, trackH * 0.5f, hovered ? 6.5f : 4.5f, 0f,
                            (accent & 0x00FFFFFF) | 0x88000000);
                }
                nvgFillRoundedGradient(g, tx, ty, Math.max(trackH, fillW), trackH, trackH * 0.5f,
                        isNeon ? accent : darken(accent, 8), brighten(accent, isNeon ? 45 : 28), true);
            }
            float knobR = hovered ? (isNeon ? 5.2f : 4.6f) : (isNeon ? 4.4f : 3.8f);
            float kx = tx + (float) (trackW * clamped);
            float ky = ty + trackH * 0.5f;
            if (isNeon) {
                nvgFillCircle(g, kx, ky, knobR + 3.2f, (accent & 0x00FFFFFF) | 0x66000000, (accent & 0x00FFFFFF) | 0x00000000);
            } else {
                nvgFillCircle(g, kx, ky + 0.8f, knobR + 1.2f, 0x55000000, 0x00000000);
            }
            nvgFillCircle(g, kx, ky, knobR, accent, brighten(accent, 30));
            nvgFillCircle(g, kx, ky, Math.max(1.5f, knobR - 1.4f), knobCol, darken(knobCol, 12));
            return;
        }

        float cardR = (bs != null && bs.radius() > 0) ? bs.radius() : Math.min(7f, h * 0.35f);

        // Полупрозрачная векторная капсула подложки слайдера
        boolean transparentBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
        if (!transparentBg) {
            int cardBg1 = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : 0xCC0F172A;
            int cardBg2 = (bs != null && (bs.grad() >>> 24) > 0) ? bs.grad() : ((bs != null && (bs.bg() >>> 24) > 0) ? cardBg1 : 0xCC172238);
            nvgDropShadow(g, x, y, w, h, cardR, 3.2f, 1.2f, 0x3C000000);
            nvgFillRoundedGradient(g, x, y, w, h, cardR, cardBg1, cardBg2, bs != null && bs.horiz());
        }
        boolean hideBorder = bs != null && (bs.borderW() == 0 || (bs.border() != 0 && (bs.border() >>> 24) == 0));
        if (!hideBorder) {
            int cardBrd = (bs != null && (bs.border() >>> 24) > 0) ? bs.border() : (hovered ? (accent & 0x00FFFFFF) | 0xAA000000 : 0x663B4B66);
            nvgStrokeRoundedRect(g, x, y, w, h, cardR, 1.0f, cardBrd, darken(cardBrd, 15));
        }

        // Внутренняя полоса прогресса (pill track)
        float padX = 6f;
        float trackW = Math.max(8f, w - padX * 2f);
        float trackH = Math.min(5.5f, Math.max(3.5f, h * 0.26f));
        float tx = x + padX;
        float ty = y + h - trackH - 3.0f;
        if (h <= 14) {
            ty = y + (h - trackH) * 0.5f;
        }
        nvgFillRoundedSolid(g, tx, ty, trackW, trackH, trackH * 0.5f, trackBg);
        if ("ticked".equals(st)) {
            int ticks = 8;
            for (int ti = 1; ti < ticks; ti++) {
                float tickX = tx + (trackW * ti / ticks);
                nvgFillRoundedSolid(g, tickX - 0.5f, ty - 1.5f, 1.0f, trackH + 3.0f, 0.4f, 0x66CBD5E1);
            }
        }
        float fillW = (float) (trackW * clamped);
        if (fillW > 1.2f) {
            nvgFillRoundedGradient(g, tx, ty, Math.max(trackH, fillW), trackH, trackH * 0.5f,
                    darken(accent, 10), brighten(accent, 34), true);
        }

        // Круглый сглаженный ползунок
        float knobR = hovered ? 4.4f : 3.8f;
        float kx = tx + (float) (trackW * clamped);
        float ky = ty + trackH * 0.5f;
        nvgFillCircle(g, kx, ky + 0.8f, knobR + 1.2f, 0x55000000, 0x00000000);
        nvgFillCircle(g, kx, ky, knobR + 0.9f, accent, brighten(accent, 25));
        nvgFillCircle(g, kx, ky, Math.max(1.5f, knobR - 0.9f), knobCol, darken(knobCol, 14));
    }

    /** Векторная карточка-подложка и капсульный переключатель (iOS/NanoVG switch) для toggle. */
    public static void drawNanoToggleCard(GuiGraphics g, int x, int y, int w, int h,
                                          boolean checked, int accentColor, @Nullable ScreenMeta.BoxStyle bs, boolean hovered) {
        float r = (bs != null && bs.radius() > 0) ? bs.radius() : Math.min(7f, h * 0.35f);
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF10B981 : ensureAlpha(accentColor, 0xFF10B981);
        boolean transparentBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
        if (!transparentBg) {
            int bg1 = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : (hovered ? 0xD8162238 : 0xCC0F172A);
            int bg2 = (bs != null && (bs.grad() >>> 24) > 0) ? bs.grad() : ((bs != null && (bs.bg() >>> 24) > 0) ? bg1 : (hovered ? 0xD80F172A : 0xCC0B1120));
            nvgDropShadow(g, x, y, w, h, r, 3.2f, 1.2f, 0x3C000000);
            nvgFillRoundedGradient(g, x, y, w, h, r, bg1, bg2, bs != null && bs.horiz());
        }
        boolean hideBorder = bs != null && (bs.borderW() == 0 || (bs.border() != 0 && (bs.border() >>> 24) == 0));
        if (!hideBorder) {
            int brd = (bs != null && (bs.border() >>> 24) > 0) ? bs.border()
                    : (checked ? ((accent & 0x00FFFFFF) | 0x88000000) : (hovered ? 0xFF475569 : 0xFF334155));
            nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, brd, darken(brd, 16));
        }
    }

    public static void drawNanoToggle(GuiGraphics g, int x, int y, int h,
                                      boolean checked, int accentColor, boolean hovered) {
        drawNanoToggleAnimated(g, x, y, h, checked ? 1f : 0f, accentColor, 0, 0, hovered);
    }

    public static void drawNanoToggleAnimated(GuiGraphics g, int x, int y, int h, float animT,
                                              int accentColor, int knobColOverride, int offColOverride, boolean hovered) {
        float t = Math.max(0f, Math.min(1f, animT));
        float pillW = 24f;
        float pillH = Math.min(13f, Math.max(10f, h - 6f));
        float py = y + (h - pillH) * 0.5f;
        float pr = pillH * 0.5f;
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF10B981 : ensureAlpha(accentColor, 0xFF10B981);
        int offBase = (offColOverride >>> 24) > 0 ? offColOverride : (hovered ? 0xFF334155 : 0xFF1E293B);
        int knobCol = (knobColOverride >>> 24) > 0 ? knobColOverride : 0xFFFFFFFF;

        int onC1 = hovered ? brighten(accent, 20) : accent;
        int c1 = lerpColor(offBase, onC1, t);
        int c2 = lerpColor(darken(offBase, 18), darken(onC1, 20), t);
        nvgFillRoundedGradient(g, x, py, pillW, pillH, pr, c1, c2, true);
        nvgStrokeRoundedRect(g, x, py, pillW, pillH, pr, 1.0f,
                lerpColor(0xFF475569, 0x77FFFFFF, t), lerpColor(0xFF334155, 0x33FFFFFF, t));

        float knobR = Math.max(3.0f, (pillH - 3.6f) * 0.5f);
        float minKx = x + knobR + 2.0f;
        float maxKx = x + pillW - knobR - 2.0f;
        float kx = minKx + (maxKx - minKx) * t;
        float ky = py + pillH * 0.5f;
        nvgFillCircle(g, kx, ky + 0.6f, knobR + 0.9f, 0x44000000, 0x00000000);
        nvgFillCircle(g, kx, ky, knobR, knobCol, darken(knobCol, 14));
    }

    public static void drawNanoCheckbox(GuiGraphics g, int x, int y, int h, float animT,
                                        int accentColor, int knobColOverride, int offColOverride, boolean hovered) {
        float t = Math.max(0f, Math.min(1f, animT));
        float sz = Math.min(13f, Math.max(10f, h - 6f));
        float py = y + (h - sz) * 0.5f;
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF10B981 : ensureAlpha(accentColor, 0xFF10B981);
        int offBg = (offColOverride >>> 24) > 0 ? offColOverride : 0xFF111827;
        int checkCol = (knobColOverride >>> 24) > 0 ? knobColOverride : 0xFFFFFFFF;

        int bg1 = lerpColor(offBg, brighten(accent, 12), t);
        int bg2 = lerpColor(darken(offBg, 10), darken(accent, 16), t);
        nvgFillRoundedGradient(g, x, py, sz, sz, 3.0f, bg1, bg2, false);
        nvgStrokeRoundedRect(g, x, py, sz, sz, 3.0f, 1.1f,
                t > 0.5f ? brighten(accent, 30) : (hovered ? accent : 0xFF475569),
                t > 0.5f ? accent : 0xFF334155);
        if (t > 0.25f) {
            int a = Math.round(Math.min(1f, (t - 0.25f) / 0.75f) * 255f);
            int cc = (a << 24) | (checkCol & 0x00FFFFFF);
            int ix = Math.round(x + sz * 0.24f);
            int iy = Math.round(py + sz * 0.52f);
            g.fill(ix, iy, ix + 2, iy + 2, cc);
            g.fill(ix + 1, iy + 1, ix + 3, iy + 3, cc);
            g.fill(ix + 2, iy + 2, ix + 4, iy + 4, cc);
            g.fill(ix + 3, iy + 1, ix + 5, iy + 3, cc);
            g.fill(ix + 4, iy, ix + 6, iy + 2, cc);
            g.fill(ix + 5, iy - 1, ix + 7, iy + 1, cc);
            g.fill(ix + 6, iy - 2, ix + 8, iy, cc);
        }
    }

    public static void drawNanoLed(GuiGraphics g, int x, int y, int h, float animT,
                                   int accentColor, int offColOverride) {
        float t = Math.max(0f, Math.min(1f, animT));
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF22C55E : ensureAlpha(accentColor, 0xFF22C55E);
        int offCol = (offColOverride >>> 24) > 0 ? offColOverride : 0xFF475569;
        float cx = x + 7f;
        float cy = y + h * 0.5f;
        if (t > 0.05f) {
            int glowA = Math.round(t * 0x77);
            nvgFillCircle(g, cx, cy, 7.5f, (glowA << 24) | (accent & 0x00FFFFFF), accent & 0x00FFFFFF);
        }
        int core = lerpColor(offCol, brighten(accent, 30), t);
        nvgFillCircle(g, cx, cy, 4.0f, core, darken(core, 22));
        nvgFillCircle(g, cx - 1.1f, cy - 1.1f, 1.3f, 0xBBFFFFFF, 0x00FFFFFF);
    }

    public static void drawNanoSlot(GuiGraphics g, int x, int y, int w, int h, int accentColor, boolean hovered) {
        drawNanoSlotEx(g, x, y, w, h, accentColor, null, hovered);
    }

    public static void drawNanoSlotEx(GuiGraphics g, int x, int y, int w, int h, int accentColor,
                                      @Nullable ScreenMeta.BoxStyle bs, boolean hovered) {
        float r = (bs != null && bs.radius() > 0)
                ? Math.min(bs.radius(), Math.min(w, h) * 0.5f)
                : Math.min(5.5f, Math.max(3f, Math.min(w, h) * 0.24f));
        int accent = (accentColor & 0x00FFFFFF) == 0xFFFFFF || accentColor == 0 ? 0xFF38BDF8 : ensureAlpha(accentColor, 0xFF38BDF8);
        boolean transparentBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
        if (!transparentBg) {
            int bg1 = (bs != null && (bs.bg() >>> 24) > 0) ? (hovered ? brighten(bs.bg(), 18) : bs.bg()) : (hovered ? 0xEE1A2740 : 0xDD111A2C);
            int bg2 = (bs != null && (bs.grad() >>> 24) > 0) ? bs.grad() : ((bs != null && (bs.bg() >>> 24) > 0) ? darken(bg1, 14) : 0xEE0A101D);
            nvgDropShadow(g, x, y, w, h, r, hovered ? 4.0f : 2.5f, 1.2f, hovered ? ((accent & 0x00FFFFFF) | 0x44000000) : 0x38000000);
            nvgFillRoundedGradient(g, x, y, w, h, r, bg1, bg2, bs != null && bs.horiz());
        }
        boolean hideBorder = bs != null && (bs.borderW() == 0 || (bs.border() != 0 && (bs.border() >>> 24) == 0));
        if (!hideBorder) {
            int brd1 = (bs != null && (bs.border() >>> 24) > 0) ? (hovered ? brighten(bs.border(), 22) : bs.border()) : (hovered ? brighten(accent, 24) : 0x88475569);
            int brd2 = (bs != null && (bs.border() >>> 24) > 0) ? darken(brd1, 16) : (hovered ? accent : 0x55334155);
            float bw = (bs != null && (bs.border() >>> 24) > 0) ? Math.max(1f, bs.borderW()) : (hovered ? 1.3f : 1.0f);
            nvgStrokeRoundedRect(g, x, y, w, h, r, bw, brd1, brd2);
        }
    }

    public static void drawNanoBar(GuiGraphics g, int x, int y, int w, int h,
                                   int bgCol, int fillCol, double progress, double trailProgress,
                                   boolean horizontal, boolean reverse) {
        drawNanoBarEx(g, x, y, w, h, bgCol, fillCol, 0, progress, trailProgress, 0,
                horizontal, reverse, "", 10, 0, 1, -1, false, false, false);
    }

    public static void drawNanoBarEx(GuiGraphics g, int x, int y, int w, int h,
                                     int bgCol, int fillCol, int fillCol2, double progress, double trailProgress,
                                     int trailColOverride, boolean horizontal, boolean reverse,
                                     String barStyle, int segments, int borderCol, int borderW, int customRadius,
                                     boolean shimmer, boolean stripes, boolean glow) {
        String st = barStyle == null ? "" : barStyle;
        int solidFill = ensureAlpha(fillCol, 0xFF22C55E);
        int fillStart = (fillCol2 >>> 24) > 0 ? solidFill : darken(solidFill, 10);
        int fillEnd = (fillCol2 >>> 24) > 0 ? fillCol2 : brighten(solidFill, 30);
        int effTrail = (trailColOverride >>> 24) > 0 ? trailColOverride : 0xCCFB7185;

        if ("chevron".equals(st)) {
            drawChevronBar(g, x, y, w, h, bgCol, fillStart, fillEnd, progress, trailProgress, effTrail, reverse, borderCol, shimmer, glow);
            return;
        }

        if ("segmented".equals(st)) {
            int segs = Math.max(2, Math.min(32, segments));
            float gap = Math.max(1.5f, Math.min(3.5f, (horizontal ? w : h) / (segs * 6f)));
            float cellR = customRadius >= 0 ? Math.min(customRadius, 6f) : Math.min(3.0f, Math.min(w, h) * 0.28f);
            if (glow && progress > 0.01) {
                nvgDropShadow(g, x, y, w, h, cellR + 1f, 5.5f, 0f, (solidFill & 0x00FFFFFF) | 0x44000000);
            }
            for (int i = 0; i < segs; i++) {
                int idx = reverse ? (segs - 1 - i) : i;
                float cx, cy, cw, ch;
                if (horizontal) {
                    cw = Math.max(2f, (w - gap * (segs - 1)) / segs);
                    ch = h;
                    cx = x + idx * (cw + gap);
                    cy = y;
                } else {
                    cw = w;
                    ch = Math.max(2f, (h - gap * (segs - 1)) / segs);
                    cx = x;
                    cy = y + (segs - 1 - idx) * (ch + gap);
                }
                if ((bgCol >>> 24) > 0) {
                    nvgFillRoundedSolid(g, cx, cy, cw, ch, cellR, bgCol);
                }
                double segStart = (double) i / segs;
                double segEnd = (double) (i + 1) / segs;
                if (trailProgress > segStart && trailProgress > progress + 0.003) {
                    double tFrac = Math.max(0.0, Math.min(1.0, (trailProgress - segStart) * segs));
                    float tw = horizontal ? (float) (cw * tFrac) : cw;
                    float th = horizontal ? ch : (float) (ch * tFrac);
                    float ty = (!horizontal && !reverse) ? (cy + ch - th) : cy;
                    if (tw > 0.8f && th > 0.8f) {
                        nvgFillRoundedSolid(g, cx, ty, tw, th, Math.min(cellR, Math.min(tw, th) * 0.5f), effTrail);
                    }
                }
                if (progress > segStart) {
                    double fFrac = Math.max(0.0, Math.min(1.0, (progress - segStart) * segs));
                    float tCol = segs <= 1 ? 0f : (float) i / (segs - 1);
                    int segCol = lerpColor(fillStart, fillEnd, tCol);
                    float fw = horizontal ? (float) (cw * fFrac) : cw;
                    float fh = horizontal ? ch : (float) (ch * fFrac);
                    float fy = (!horizontal) ? (cy + ch - fh) : cy;
                    if (fw > 0.8f && fh > 0.8f) {
                        nvgFillRoundedGradient(g, cx, fy, fw, fh, Math.min(cellR, Math.min(fw, fh) * 0.5f),
                                segCol, brighten(segCol, 22), horizontal);
                    }
                }
                int bCol = (borderCol >>> 24) > 0 ? borderCol : 0x44FFFFFF;
                if (borderW > 0) {
                    nvgStrokeRoundedRect(g, cx, cy, cw, ch, cellR, Math.max(0.8f, borderW * 0.85f), bCol, darken(bCol, 20));
                }
            }
            if (shimmer && progress > 0.02) {
                drawBarShimmerOverlay(g, x, y, horizontal ? (int) Math.round(w * progress) : w, h, cellR);
            }
            return;
        }

        float r;
        if ("pill".equals(st)) {
            r = Math.min(w, h) * 0.5f;
        } else if ("framed".equals(st)) {
            r = customRadius >= 0 ? Math.min(customRadius, Math.min(w, h) * 0.5f) : 2.5f;
        } else {
            r = customRadius >= 0 ? Math.min(customRadius, Math.min(w, h) * 0.5f) : Math.min(6f, Math.min(w, h) * 0.5f);
        }

        if (glow && progress > 0.01) {
            nvgDropShadow(g, x, y, w, h, r, 6.5f, 0f, (solidFill & 0x00FFFFFF) | 0x58000000);
        }
        if ((bgCol >>> 24) > 0) {
            if (!glow) {
                nvgDropShadow(g, x, y, w, h, r, 3.0f, 1.2f, 0x38000000);
            }
            nvgFillRoundedGradient(g, x, y, w, h, r, bgCol, darken(bgCol, 16), false);
        }

        float pad = "framed".equals(st) ? 2.0f : 0f;
        float ix = x + pad, iy = y + pad;
        float iw = Math.max(1f, w - pad * 2f), ih = Math.max(1f, h - pad * 2f);
        float ir = Math.max(0f, r - pad * 0.5f);

        if (trailProgress > progress + 0.003) {
            float tx = ix, ty = iy, tw = iw, th = ih;
            if (!horizontal) {
                th = (float) (ih * trailProgress);
                if (reverse) ty = iy + ih - th;
            } else {
                tw = (float) (iw * trailProgress);
                if (reverse) tx = ix + iw - tw;
            }
            if (tw > 1.2f && th > 1.2f) {
                nvgFillRoundedSolid(g, tx, ty, tw, th, Math.min(ir, Math.min(tw, th) * 0.5f), effTrail);
            }
        }
        float fx = ix, fy = iy, fw = iw, fh = ih;
        if (!horizontal) {
            fh = (float) (ih * progress);
            if (reverse) fy = iy + ih - fh;
        } else {
            fw = (float) (iw * progress);
            if (reverse) fx = ix + iw - fw;
        }
        if (fw > 1.2f && fh > 1.2f) {
            float fr = Math.min(ir, Math.min(fw, fh) * 0.5f);
            nvgFillRoundedGradient(g, fx, fy, fw, fh, fr, fillStart, fillEnd, horizontal);
            if (horizontal && fw > 6f && fh >= 5f) {
                float in = Math.min(2f, fr * 0.5f);
                nvgFillRoundedSolid(g, fx + in, fy + 0.9f, Math.max(1f, fw - in * 2f), Math.max(1f, fh * 0.28f), 0.8f, 0x38FFFFFF);
            }
            if (stripes) {
                drawBarStripesOverlay(g, Math.round(fx), Math.round(fy), Math.round(fw), Math.round(fh));
            }
            if (shimmer) {
                drawBarShimmerOverlay(g, Math.round(fx), Math.round(fy), Math.round(fw), Math.round(fh), fr);
            }
        }
        if ("framed".equals(st)) {
            int b1 = (borderCol >>> 24) > 0 ? borderCol : 0xFFCBD5E1;
            nvgStrokeRoundedRect(g, x, y, w, h, r, Math.max(1.2f, borderW), b1, darken(b1, 45));
            nvgStrokeRoundedRect(g, x + 1.4f, y + 1.4f, Math.max(1f, w - 2.8f), Math.max(1f, h - 2.8f), Math.max(0f, r - 1f), 0.9f, 0x66000000, 0x44FFFFFF);
        } else if ((borderCol >>> 24) > 0 && borderW > 0) {
            nvgStrokeRoundedRect(g, x, y, w, h, r, Math.max(1.0f, borderW), borderCol, darken(borderCol, 22));
        } else if ((bgCol >>> 24) > 0 && borderW > 0) {
            nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f, 0x55FFFFFF, 0x22FFFFFF);
        }
    }

    /** Скошенная sci-fi полоса (chevron/skew) на Tesselator — работает и в NanoVG, и в Vanilla. */
    public static void drawChevronBar(GuiGraphics g, int x, int y, int w, int h,
                                      int bgCol, int fillStart, int fillEnd,
                                      double progress, double trailProgress, int trailCol,
                                      boolean reverse, int borderCol, boolean shimmer, boolean glow) {
        g.flush();
        float skew = Math.min(Math.max(4f, h * 0.55f), Math.max(2f, w * 0.25f));
        float bodyW = Math.max(2f, w - skew);
        if ((bgCol >>> 24) > 0) {
            drawSkewQuad(g, x, y, bodyW, h, skew, bgCol, darken(bgCol, 14));
        }
        if (trailProgress > progress + 0.003) {
            float tw = (float) (bodyW * trailProgress);
            float tx = reverse ? (x + bodyW - tw) : x;
            if (tw > 1f) {
                drawSkewQuad(g, tx, y, tw, h, skew, trailCol, trailCol);
            }
        }
        if (progress > 0.001) {
            float fw = (float) (bodyW * progress);
            float fx = reverse ? (x + bodyW - fw) : x;
            if (fw > 1f) {
                if (glow) {
                    drawSkewQuad(g, fx - 1f, y - 1f, fw + 2f, h + 2f, skew, (fillStart & 0x00FFFFFF) | 0x44000000, (fillEnd & 0x00FFFFFF) | 0x44000000);
                }
                drawSkewQuad(g, fx, y, fw, h, skew, fillStart, fillEnd);
                if (shimmer) {
                    float t = (System.currentTimeMillis() % 1800L) / 1800f;
                    float sx = fx + (fw + 16f) * t - 8f;
                    float sw = Math.min(14f, fw * 0.35f);
                    float clL = Math.max(fx, sx);
                    float clR = Math.min(fx + fw, sx + sw);
                    if (clR > clL + 0.5f) {
                        drawSkewQuad(g, clL, y, clR - clL, h, skew, 0x44FFFFFF, 0x00FFFFFF);
                    }
                }
            }
        }
        if ((borderCol >>> 24) > 0) {
            drawSkewQuad(g, x, y, bodyW, 1.2f, skew * (1.2f / Math.max(1f, h)), borderCol, borderCol);
            drawSkewQuad(g, x, y + h - 1.2f, bodyW, 1.2f, skew * (1.2f / Math.max(1f, h)), borderCol, borderCol);
        }
    }

    private static void safeResetBuffer(BufferBuilder buf) {
        if (buf.building()) {
            BufferBuilder.RenderedBuffer stale = buf.endOrDiscardIfEmpty();
            if (stale != null) {
                stale.release();
            }
        }
    }

    private static void drawSkewQuad(GuiGraphics g, float x, float y, float w, float h, float skew, int cLeft, int cRight) {
        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        safeResetBuffer(buf);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            putVertex(buf, mat, x + skew, y, cLeft, 1f);
            putVertex(buf, mat, x, y + h, cLeft, 1f);
            putVertex(buf, mat, x + w, y + h, cRight, 1f);
            putVertex(buf, mat, x + w + skew, y, cRight, 1f);
            tess.end();
        } finally {
            safeResetBuffer(buf);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    public static void drawBarShimmerOverlay(GuiGraphics g, int x, int y, int w, int h, float r) {
        if (w < 6 || h < 2) return;
        float t = (System.currentTimeMillis() % 1800L) / 1800f;
        float bandW = Math.max(8f, Math.min(28f, w * 0.32f));
        float cx = x - bandW + (w + bandW * 2f) * t;
        float l = Math.max(x, cx);
        float right = Math.min(x + w, cx + bandW);
        if (right <= l + 0.5f) return;
        float mid = (l + right) * 0.5f;
        nvgFillRoundedGradient(g, l, y, mid - l, h, Math.min(r, 2f), 0x00FFFFFF, 0x55FFFFFF, true);
        nvgFillRoundedGradient(g, mid, y, right - mid, h, Math.min(r, 2f), 0x55FFFFFF, 0x00FFFFFF, true);
    }

    public static void drawBarStripesOverlay(GuiGraphics g, int x, int y, int w, int h) {
        if (w < 4 || h < 2) return;
        g.flush();
        float offset = ((System.currentTimeMillis() % 900L) / 900f) * 10f;
        g.enableScissor(x, y, x + w, y + h);
        try {
            Matrix4f mat = g.pose().last().pose();
            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            safeResetBuffer(buf);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            float stripeW = 4f;
            float period = 10f;
            float skew = Math.min(h, 8f);
            for (float sx = x - period - skew + offset; sx < x + w + period; sx += period) {
                putVertex(buf, mat, sx + skew, y, 0x2AFFFFFF, 1f);
                putVertex(buf, mat, sx, y + h, 0x2AFFFFFF, 1f);
                putVertex(buf, mat, sx + stripeW, y + h, 0x2AFFFFFF, 1f);
                putVertex(buf, mat, sx + stripeW + skew, y, 0x2AFFFFFF, 1f);
            }
            tess.end();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        } finally {
            g.disableScissor();
        }
    }

    /** Сглаженное векторное кольцо / круговой индикатор / 240° дуга-спидометр NanoVG. */
    public static void drawNanoCircularBar(GuiGraphics g, int x, int y, int w, int h,
                                           int bgCol, int fillCol, double progress, double trailProgress, boolean ringMode) {
        drawNanoCircularBarEx(g, x, y, w, h, bgCol, fillCol, 0, progress, trailProgress, 0, ringMode, false, 0, 0, false, false);
    }

    public static void drawNanoCircularBarEx(GuiGraphics g, int x, int y, int w, int h,
                                             int bgCol, int fillCol, int fillCol2, double progress, double trailProgress,
                                             int trailColOverride, boolean ringMode, boolean arcMode,
                                             int customThickness, int segments, boolean shimmer, boolean glow) {
        g.flush();
        float cx = x + w * 0.5f;
        float cy = y + h * 0.5f;
        float outerR = Math.max(3f, Math.min(w, h) * 0.5f - 0.8f);
        float thick = customThickness > 0 ? Math.min(outerR - 1f, customThickness) : Math.max(3.0f, outerR * 0.26f);
        float innerR = (ringMode || arcMode) ? Math.max(1.2f, outerR - thick) : 0f;
        int effBg = (bgCol >>> 24) == 0 ? 0x990F172A : bgCol;
        int solidFill = ensureAlpha(fillCol, 0xFF38BDF8);
        int cStart = (fillCol2 >>> 24) > 0 ? solidFill : darken(solidFill, 8);
        int cEnd = (fillCol2 >>> 24) > 0 ? fillCol2 : brighten(solidFill, 32);
        int effTrail = (trailColOverride >>> 24) > 0 ? trailColOverride : 0xCCFB7185;

        double startAngle = arcMode ? Math.toRadians(150.0) : (-Math.PI * 0.5);
        double sweepAngle = arcMode ? Math.toRadians(240.0) : (Math.PI * 2.0);

        if (glow && progress > 0.01) {
            drawSmoothArcAngle(g, cx, cy, Math.max(0f, innerR - 1.5f), outerR + 2.2f, startAngle, sweepAngle,
                    0.0, progress, (solidFill & 0x00FFFFFF) | 0x44000000, (cEnd & 0x00FFFFFF) | 0x44000000);
        }

        if (segments >= 2) {
            double gap = Math.min(0.025, 0.28 / segments);
            double span = (1.0 - gap * (arcMode ? (segments - 1) : segments)) / segments;
            for (int i = 0; i < segments; i++) {
                double s0 = i * (span + gap);
                double s1 = Math.min(1.0, s0 + span);
                drawSmoothArcAngle(g, cx, cy, innerR, outerR, startAngle, sweepAngle, s0, s1, effBg, effBg);
                double segStart = (double) i / segments;
                if (trailProgress > segStart && trailProgress > progress + 0.004) {
                    double tf = Math.max(0.0, Math.min(1.0, (trailProgress - segStart) * segments));
                    drawSmoothArcAngle(g, cx, cy, innerR, outerR, startAngle, sweepAngle, s0, s0 + span * tf, effTrail, effTrail);
                }
                if (progress > segStart) {
                    double ff = Math.max(0.0, Math.min(1.0, (progress - segStart) * segments));
                    float tCol = segments <= 1 ? 0f : (float) i / (segments - 1);
                    int sc = lerpColor(cStart, cEnd, tCol);
                    drawSmoothArcAngle(g, cx, cy, innerR, outerR, startAngle, sweepAngle, s0, s0 + span * ff, sc, brighten(sc, 16));
                }
            }
        } else {
            drawSmoothArcAngle(g, cx, cy, innerR, outerR, startAngle, sweepAngle, 0.0, 1.0, effBg, effBg);
            if (trailProgress > progress + 0.004) {
                drawSmoothArcAngle(g, cx, cy, innerR, outerR, startAngle, sweepAngle, progress, trailProgress, effTrail, effTrail);
            }
            if (progress > 0.001) {
                drawSmoothArcAngle(g, cx, cy, innerR, outerR, startAngle, sweepAngle, 0.0, progress, cStart, cEnd);
                if (shimmer && progress > 0.05) {
                    double t = (System.currentTimeMillis() % 1800L) / 1800.0;
                    double sh0 = Math.max(0.0, t * progress - 0.08);
                    double sh1 = Math.min(progress, t * progress + 0.08);
                    if (sh1 > sh0 + 0.01) {
                        drawSmoothArcAngle(g, cx, cy, innerR, outerR, startAngle, sweepAngle, sh0, sh1, 0x00FFFFFF, 0x66FFFFFF);
                    }
                }
            }
        }
    }

    private static void drawSmoothArc(GuiGraphics g, float cx, float cy, float rIn, float rOut,
                                      double start01, double end01, int cStart, int cEnd) {
        drawSmoothArcAngle(g, cx, cy, rIn, rOut, -Math.PI * 0.5, Math.PI * 2.0, start01, end01, cStart, cEnd);
    }

    private static void drawSmoothArcAngle(GuiGraphics g, float cx, float cy, float rIn, float rOut,
                                           double baseAngleRad, double sweepRad,
                                           double start01, double end01, int cStart, int cEnd) {
        if (end01 <= start01 + 1e-4) return;
        int steps = Math.max(4, (int) Math.ceil(64 * (end01 - start01)));
        float aa = 0.7f;
        float coreOut = Math.max(rIn + 0.2f, rOut - aa * 0.5f);
        float coreIn = rIn > 0.1f ? Math.min(coreOut - 0.2f, rIn + aa * 0.5f) : 0f;

        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        safeResetBuffer(buf);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        try {
            // Основная дуга
            buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i <= steps; i++) {
                float t = (float) i / (float) steps;
                double frac = start01 + (end01 - start01) * t;
                double ang = baseAngleRad + frac * sweepRad;
                float cos = (float) Math.cos(ang);
                float sin = (float) Math.sin(ang);
                int col = lerpColor(cStart, cEnd, t);
                putVertex(buf, mat, cx + cos * coreOut, cy + sin * coreOut, col, 1f);
                putVertex(buf, mat, cx + cos * coreIn, cy + sin * coreIn, col, 1f);
            }
            tess.end();

            // Внешняя AA-кромка дуги
            buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i <= steps; i++) {
                float t = (float) i / (float) steps;
                double frac = start01 + (end01 - start01) * t;
                double ang = baseAngleRad + frac * sweepRad;
                float cos = (float) Math.cos(ang);
                float sin = (float) Math.sin(ang);
                int col = lerpColor(cStart, cEnd, t);
                putVertex(buf, mat, cx + cos * coreOut, cy + sin * coreOut, col, 1f);
                putVertex(buf, mat, cx + cos * (coreOut + aa), cy + sin * (coreOut + aa), col, 0f);
            }
            tess.end();

            // Внутренняя AA-кромка (для кольца)
            if (rIn > 0.5f) {
                buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
                for (int i = 0; i <= steps; i++) {
                    float t = (float) i / (float) steps;
                    double frac = start01 + (end01 - start01) * t;
                    double ang = baseAngleRad + frac * sweepRad;
                    float cos = (float) Math.cos(ang);
                    float sin = (float) Math.sin(ang);
                    int col = lerpColor(cStart, cEnd, t);
                    putVertex(buf, mat, cx + cos * Math.max(0f, coreIn - aa), cy + sin * Math.max(0f, coreIn - aa), col, 0f);
                    putVertex(buf, mat, cx + cos * coreIn, cy + sin * coreIn, col, 1f);
                }
                tess.end();
            }
        } finally {
            safeResetBuffer(buf);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static int ensureAlpha(int argb, int fallback) {
        if (argb == 0) return fallback;
        return (argb >>> 24) == 0 ? (argb | 0xFF000000) : argb;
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
