package com.scriptcraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.scriptcraft.screen.BarDirection;
import com.scriptcraft.screen.BarElement;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.CameraElement;
import com.scriptcraft.screen.EntityElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.SliderElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.screen.ToggleElement;
import com.scriptcraft.script.runtime.ItemResolver;
import com.scriptcraft.script.runtime.ItemStacks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Общая отрисовка элементов (текст, картинка, прямоугольник, слот, полоса, список, 3D-сущность/игрок)
 * для экранов из скриптов ({@link ScriptScreen}) и для HUD ({@link ClientHud}).
 */
@OnlyIn(Dist.CLIENT)
public final class ElementRenderer {
    public static final int SLOT_SIZE = SlotElement.SIZE;
    private static float alphaMultiplier = 1.0f;
    private static boolean inWorld3D = false;
    private static float world3dScaleX = 1.0f;
    private static float world3dScaleY = 1.0f;
    private static float world3dScaleZ = 0.0025f;

    public static void setAlphaMultiplier(float alpha) {
        alphaMultiplier = Math.max(0f, Math.min(1f, alpha));
    }

    public static void beginWorld3D(float scaleX, float scaleY, float scaleZ) {
        inWorld3D = true;
        world3dScaleX = Math.max(1.0e-5f, Math.abs(scaleX));
        world3dScaleY = Math.max(1.0e-5f, Math.abs(scaleY));
        world3dScaleZ = Math.max(1.0e-5f, Math.abs(scaleZ));
    }

    public static void endWorld3D() {
        inWorld3D = false;
    }

    public static boolean isInWorld3D() {
        return inWorld3D;
    }

    public static float world3dScaleX() {
        return world3dScaleX;
    }

    public static float world3dScaleY() {
        return world3dScaleY;
    }

    public static float world3dScaleZ() {
        return world3dScaleZ;
    }

    private static int mulAlpha(int argb) {
        if (alphaMultiplier >= 0.999f) {
            return argb;
        }
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) {
            return 0;
        }
        int na = Math.max(0, Math.min(255, Math.round(a * alphaMultiplier)));
        return (na << 24) | (argb & 0x00FFFFFF);
    }

    private static int mulTextAlpha(int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) {
            a = 255;
        }
        if (alphaMultiplier >= 0.999f) {
            return (a << 24) | (argb & 0x00FFFFFF);
        }
        int na = Math.max(0, Math.min(255, Math.round(a * alphaMultiplier)));
        return na < 4 ? 0 : ((na << 24) | (argb & 0x00FFFFFF));
    }
    /** Обычный шаг по Z между соседними 2D-элементами (перекрывает +0.03f от ванильного Font.drawInBatch). */
    public static final float LAYER_Z_STEP = 2.0f;
    public static final float ITEM_Z_STEP = 250f;
    /** Предел подъёма по z (видимая глубина GUI намного больше, но оставляем запас для подсказок и чата). */
    public static final float MAX_Z = 8000f;

    private static final Pattern PLACEHOLDER = Pattern.compile("%([a-z_]+)%");
    /** Кэши, чтобы не разбирать строки каждый кадр. */
    private static final Map<String, Optional<ResourceLocation>> TEXTURES = new HashMap<>();
    private static final Map<String, Optional<Item>> ITEMS = new HashMap<>();
    private static final Map<String, ItemStack> SLOT_STACK_CACHE = new java.util.LinkedHashMap<>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ItemStack> eldest) {
            return size() > 256;
        }
    };

    private static ItemStack cachedItemStack(String spec, int count) {
        if (spec == null || spec.isEmpty()) return ItemStack.EMPTY;
        int cnt = Math.max(1, count);
        String key = spec + "#" + cnt;
        ItemStack cached = SLOT_STACK_CACHE.get(key);
        if (cached != null) return cached;
        ItemStack created = ItemStacks.tryCreate(spec, cnt);
        SLOT_STACK_CACHE.put(key, created);
        return created;
    }

    private ElementRenderer() {
    }

    /** Стабильная сортировка по слою: при равном слое сохраняется порядок объявления. */
    public static <T> List<T> sortedByLayer(Collection<T> items, ToIntFunction<T> layer) {
        List<T> copy = new ArrayList<>(items);
        copy.sort(Comparator.comparingInt(layer));
        return copy;
    }

    /** Нужно ли поднять следующие элементы по z (слот с предметом, 3D-сущность или список с предметами). */
    public static boolean drawsItem(ScreenElement e) {
        if (e instanceof EntityElement) {
            return true;
        }
        if (e instanceof SlotElement s && (s.content() == SlotElement.Content.ITEM || s.content() == SlotElement.Content.HOTBAR)) {
            return true;
        }
        if (e instanceof ListElement list) {
            for (ListElement.Row r : list.rows()) {
                if (!r.icon().isEmpty() && !isTextureIcon(r.icon())) {
                    return true;
                }
            }
        }
        return false;
    }

    public static ItemStack render(GuiGraphics g, Font font, ScreenElement e, int screenW, int screenH, int mouseX, int mouseY) {
        return render(g, font, e, screenW, screenH, mouseX, mouseY, 0);
    }

    public static ItemStack render(GuiGraphics g, Font font, ScreenElement e, int screenW, int screenH,
                                   int mouseX, int mouseY, int listScroll) {
        if (ScreenMeta.isHidden(e)) {
            return ItemStack.EMPTY;
        }
        if (e instanceof TextElement text) {
            renderText(g, font, text, screenW, screenH, mouseX, mouseY);
        } else if (e instanceof ImageElement image) {
            renderImage(g, image, screenW, screenH, mouseX, mouseY);
        } else if (e instanceof BarElement bar) {
            renderBar(g, font, bar, screenW, screenH);
        } else if (e instanceof SlotElement slot) {
            return renderSlot(g, font, slot, screenW, screenH, mouseX, mouseY);
        } else if (e instanceof ListElement list) {
            return renderList(g, font, list, screenW, screenH, mouseX, mouseY, listScroll);
        } else if (e instanceof EntityElement entity) {
            if (inWorld3D) {
                GuiEntityRenderer.render(g, entity, screenW, screenH, mouseX, mouseY);
            } else {
                g.pose().pushPose();
                g.pose().translate(0f, 0f, 90f);
                GuiEntityRenderer.render(g, entity, screenW, screenH, mouseX, mouseY);
                g.pose().popPose();
            }
        } else if (e instanceof com.scriptcraft.screen.ButtonElement btn) {
            renderStaticButton(g, font, btn, screenW, screenH, mouseX, mouseY);
        } else if (e instanceof com.scriptcraft.screen.InputElement in) {
            renderStaticInput(g, font, in, screenW, screenH);
        } else if (e instanceof com.scriptcraft.screen.SliderElement sl) {
            renderStaticSlider(g, font, sl, screenW, screenH, mouseX, mouseY);
        } else if (e instanceof com.scriptcraft.screen.ToggleElement tg) {
            renderStaticToggle(g, font, tg, screenW, screenH, mouseX, mouseY);
        } else if (e instanceof CameraElement cam) {
            ClientPiPCameraEngine.renderCameraElement(g, font, cam, screenW, screenH, alphaMultiplier);
        }
        return ItemStack.EMPTY;
    }

    @Nullable
    public static String clickAction(Font font, ScreenElement e, int screenW, int screenH, double mouseX, double mouseY, int listScroll) {
        if (ScreenMeta.isHidden(e)) {
            return null;
        }
        if (ScreenMeta.isDisabled(e) && !(e instanceof ListElement)) {
            return null;
        }
        if (e instanceof TextElement text) {
            return hit(text.action(), textBounds(font, text, screenW, screenH), mouseX, mouseY);
        }
        if (e instanceof ImageElement image) {
            Layout l = image.layout();
            int w = l.width() > 0 ? l.width() : 16;
            int h = l.height() > 0 ? l.height() : 16;
            return hit(image.action(), box(l, screenW, screenH, w, h), mouseX, mouseY);
        }
        if (e instanceof SlotElement slot) {
            Layout l = slot.layout();
            int w = l.width() > 0 ? l.width() : SLOT_SIZE;
            int h = l.height() > 0 ? l.height() : SLOT_SIZE;
            return hit(slot.action(), box(l, screenW, screenH, w, h), mouseX, mouseY);
        }
        if (e instanceof EntityElement entity) {
            Layout l = entity.layout();
            int w = l.width() > 0 ? l.width() : EntityElement.DEFAULT_WIDTH;
            int h = l.height() > 0 ? l.height() : EntityElement.DEFAULT_HEIGHT;
            return hit(entity.action(), box(l, screenW, screenH, w, h), mouseX, mouseY);
        }
        if (e instanceof CameraElement cam) {
            Layout l = cam.layout();
            int w = l.width() > 0 ? l.width() : CameraElement.DEFAULT_WIDTH;
            int h = l.height() > 0 ? l.height() : CameraElement.DEFAULT_HEIGHT;
            return hit(cam.action(), box(l, screenW, screenH, w, h), mouseX, mouseY);
        }
        if (e instanceof ListElement list) {
            return listAction(font, list, screenW, screenH, mouseX, mouseY, listScroll);
        }
        return null;
    }

    /** Тултип под курсором с учётом индивидуальных тултипов строк внутри {@link ListElement}. */
    public static String hoveredTooltip(Font font, ScreenElement e, int screenW, int screenH,
                                        double mouseX, double mouseY, int listScroll) {
        if (!isHovered(font, e, screenW, screenH, mouseX, mouseY)) {
            return "";
        }
        if (e instanceof ListElement list) {
            ListElement.Row row = hoveredListRow(font, list, screenW, screenH, mouseX, mouseY, listScroll);
            if (row != null && !row.tooltip().isEmpty()) {
                return row.tooltip();
            }
        }
        return ScreenMeta.elementTooltip(e);
    }

    /** Точные визуальные границы элемента {@code [x, y, w, h]} для анимаций (shimmer/glow/матрица) и наведения. */
    public static int[] elementBounds(Font font, ScreenElement e, int screenW, int screenH) {
        if (ScreenMeta.isFullscreen(e)) {
            return new int[]{0, 0, Math.max(1, screenW), Math.max(1, screenH)};
        }
        Layout l = e.layout();
        Box b;
        if (e instanceof TextElement text) {
            b = textBounds(font, text, screenW, screenH);
        } else if (e instanceof ImageElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : 16, l.height() > 0 ? l.height() : 16);
        } else if (e instanceof SlotElement) {
            int w = l.width() > 0 ? l.width() : SLOT_SIZE;
            b = box(l, screenW, screenH, w, l.height() > 0 ? l.height() : w);
        } else if (e instanceof BarElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : BarElement.DEFAULT_WIDTH,
                    l.height() > 0 ? l.height() : BarElement.DEFAULT_HEIGHT);
        } else if (e instanceof ListElement list) {
            b = listBox(list, screenW, screenH);
        } else if (e instanceof EntityElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : EntityElement.DEFAULT_WIDTH,
                    l.height() > 0 ? l.height() : EntityElement.DEFAULT_HEIGHT);
        } else if (e instanceof CameraElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : CameraElement.DEFAULT_WIDTH,
                    l.height() > 0 ? l.height() : CameraElement.DEFAULT_HEIGHT);
        } else if (e instanceof com.scriptcraft.screen.ButtonElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : 100, l.height() > 0 ? l.height() : 20);
        } else if (e instanceof com.scriptcraft.screen.InputElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : com.scriptcraft.screen.InputElement.DEFAULT_WIDTH,
                    l.height() > 0 ? l.height() : com.scriptcraft.screen.InputElement.DEFAULT_HEIGHT);
        } else if (e instanceof com.scriptcraft.screen.SliderElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : com.scriptcraft.screen.SliderElement.DEFAULT_WIDTH,
                    l.height() > 0 ? l.height() : com.scriptcraft.screen.SliderElement.DEFAULT_HEIGHT);
        } else if (e instanceof com.scriptcraft.screen.ToggleElement) {
            b = box(l, screenW, screenH, l.width() > 0 ? l.width() : com.scriptcraft.screen.ToggleElement.DEFAULT_WIDTH,
                    l.height() > 0 ? l.height() : com.scriptcraft.screen.ToggleElement.DEFAULT_HEIGHT);
        } else {
            b = box(l, screenW, screenH, Math.max(1, l.width()), Math.max(1, l.height()));
        }
        return new int[]{b.x, b.y, Math.max(1, b.w), Math.max(1, b.h)};
    }

    /** Хитбокс элемента для тултипа (без требования action). */
    public static boolean isHovered(Font font, ScreenElement e, int screenW, int screenH, double mouseX, double mouseY) {
        if (ScreenMeta.isHidden(e)) {
            return false;
        }
        int[] b = elementBounds(font, e, screenW, screenH);
        return mouseX >= b[0] && mouseY >= b[1] && mouseX < b[0] + b[2] && mouseY < b[1] + b[3];
    }

    /** На сколько пикселей список вообще можно сдвинуть. */
    public static int listMaxScroll(Font font, ListElement list, int screenW, int screenH) {
        Box box = listBox(list, screenW, screenH);
        int header = listHeaderHeight(list);
        int view = list.horizontal() ? box.w : Math.max(0, box.h - header);
        int content = listTotalSpan(font, list, box.w, Math.max(0, box.h - header));
        return Math.max(0, content - view);
    }

    // ------------------------------------------------------------------ текст и картинки

    private static void renderText(GuiGraphics g, Font font, TextElement text, int sw, int sh, int mouseX, int mouseY) {
        Layout l = text.layout();
        String s = placeholders(text.text(), null, 0, 0).replace("%nl%", "\n").replace("%newline%", "\n");
        String fontId = ScreenMeta.fontName(text);
        int fontSize = ScreenMeta.fontSize(text);
        int wrapW = ScreenMeta.wrapWidth(text);
        byte ha = ScreenMeta.hAlign(text);
        byte va = ScreenMeta.vAlign(text);
        if (ha == ScreenMeta.ALIGN_AUTO) ha = ScreenMeta.ALIGN_LEFT;
        if (va == ScreenMeta.VALIGN_AUTO) va = ScreenMeta.VALIGN_TOP;

        List<String> lines = NanoVgEngine.wrapLines(font, fontId, fontSize, s, wrapW);
        int lh = NanoVgEngine.lineHeight(font, fontId, fontSize);
        int lineStep = lh + 2;
        int contentW = 0;
        for (String ln : lines) {
            contentW = Math.max(contentW, NanoVgEngine.measureWidth(font, fontId, fontSize, ln));
        }
        int contentH = Math.max(lh, lines.size() * lineStep - 2);
        boolean full = ScreenMeta.isFullscreen(text);
        int w = full ? sw : (l.width() > 0 ? l.width() : (wrapW > 0 ? Math.max(wrapW, contentW) : contentW));
        int h = full ? sh : (l.height() > 0 ? l.height() : contentH);
        int x = full ? 0 : l.anchor().resolveX(sw, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(sh, h, l.y());
        float scale = ScreenMeta.elementScale(text);
        float hScale = ScreenMeta.elementHoverScale(text);
        float rot = ScreenMeta.elementRotation(text);
        if (hScale != 1f && mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h) {
            scale *= hScale;
        }
        boolean xform = Math.abs(scale - 1f) > 0.001f || Math.abs(rot) > 0.01f;
        if (xform) {
            float cx = x + w / 2f;
            float cy = y + h / 2f;
            g.pose().pushPose();
            g.pose().translate(cx, cy, 0f);
            if (Math.abs(rot) > 0.01f) {
                g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(rot));
            }
            if (Math.abs(scale - 1f) > 0.001f) {
                g.pose().scale(scale, scale, 1f);
            }
            g.pose().translate(-cx, -cy, 0f);
        }
        int textColor = mulTextAlpha(l.color());
        if (textColor == 0) {
            if (xform) {
                g.pose().popPose();
            }
            return;
        }
        int mqSpeed = ScreenMeta.textMarqueeSpeed(text);
        int mqWidth = l.width() > 0 ? l.width() : (mqSpeed > 0 ? Math.max(80, contentW) : 0);
        if (lines.size() <= 1 && mqSpeed > 0 && mqWidth > 0) {
            org.joml.Matrix4f mat = g.pose().last().pose();
            boolean can2dScissor = mat.m11() > 0f && Math.abs(mat.m20()) < 1e-4f && Math.abs(mat.m21()) < 1e-4f;
            if (can2dScissor) {
                int sx1 = Math.round(mat.m00() * x + mat.m30());
                int sy1 = Math.round(mat.m11() * (y - 1) + mat.m31());
                int sx2 = Math.round(mat.m00() * (x + mqWidth) + mat.m30());
                int sy2 = Math.round(mat.m11() * (y + h + 2) + mat.m31());
                g.enableScissor(Math.min(sx1, sx2), Math.min(sy1, sy2), Math.max(sx1, sx2), Math.max(sy1, sy2));
            }
            int txtW = NanoVgEngine.measureWidth(font, fontId, fontSize, s);
            int cycle = Math.max(1, txtW + mqWidth + 24);
            int offset = (int) (((System.currentTimeMillis() * (long) mqSpeed) / 1000L) % cycle);
            int ty = va == ScreenMeta.VALIGN_BOTTOM ? y + Math.max(0, h - lh)
                    : (va == ScreenMeta.VALIGN_MIDDLE ? y + (h - lh) / 2 : y);
            NanoVgEngine.drawTextLine(g, font, fontId, fontSize, s, x + mqWidth - offset, ty, textColor, text.shadow());
            if (can2dScissor) {
                g.disableScissor();
            }
        } else {
            String tAnim = ScreenMeta.textAnim(text);
            if (!tAnim.isEmpty()) {
                String tKey = "txt:" + ScreenMeta.elementId(text) + ":" + l.x() + ":" + l.y();
                UiAnimEngine.drawAnimatedAlignedText(g, font, fontId, fontSize, s, x, y, w, h, ha, va, wrapW,
                        textColor, text.shadow(), tKey, tAnim,
                        effTextSpeed(text), ScreenMeta.textAnimLoop(text), effTextAmp(text),
                        effTextDelay(text), ScreenMeta.animColor(text));
            } else {
                NanoVgEngine.drawAlignedText(g, font, fontId, fontSize, s, x, y, w, h, ha, va, wrapW, textColor, text.shadow());
            }
        }
        if (xform) {
            g.pose().popPose();
        }
    }

    private static void renderImage(GuiGraphics g, ImageElement image, int sw, int sh, int mouseX, int mouseY) {
        Layout l = image.layout();
        boolean full = ScreenMeta.isFullscreen(image);
        int w = full ? sw : (l.width() > 0 ? l.width() : 16);
        int h = full ? sh : (l.height() > 0 ? l.height() : 16);
        int x = full ? 0 : l.anchor().resolveX(sw, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(sh, h, l.y());
        float scale = ScreenMeta.elementScale(image);
        float hScale = ScreenMeta.elementHoverScale(image);
        float rot = ScreenMeta.elementRotation(image);
        if (hScale != 1f && mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h) {
            scale *= hScale;
        }
        boolean xform = Math.abs(scale - 1f) > 0.001f || Math.abs(rot) > 0.01f;
        if (xform) {
            float cx = x + w / 2f;
            float cy = y + h / 2f;
            g.pose().pushPose();
            g.pose().translate(cx, cy, 0f);
            if (Math.abs(rot) > 0.01f) {
                g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(rot));
            }
            if (Math.abs(scale - 1f) > 0.001f) {
                g.pose().scale(scale, scale, 1f);
            }
            g.pose().translate(-cx, -cy, 0f);
        }
        if (image.texture() != null && image.texture().startsWith("box:")) {
            if (ScreenMeta.isNanoVg(image)) {
                renderNanoBox(g, image.texture(), l.color(), x, y, w, h);
            } else {
                renderBox(g, image.texture(), l.color(), x, y, w, h);
            }
            if (xform) g.pose().popPose();
            return;
        }
        ResourceLocation texture = texture(image.texture());
        if (texture == null || ClientResources.isTexturePendingDownload(texture)) {
            if (xform) g.pose().popPose();
            return;
        }
        int texW = image.textureWidth() > 0 ? image.textureWidth() : w;
        int texH = image.textureHeight() > 0 ? image.textureHeight() : h;
        int frames = ScreenMeta.spriteFrames(image);
        setTint(l.color());
        if (frames > 1) {
            int fps = ScreenMeta.spriteFps(image);
            int frame = (int) ((System.currentTimeMillis() / Math.max(1L, 1000L / fps)) % frames);
            if (texW >= texH) {
                int fw = Math.max(1, texW / frames);
                g.blit(texture, x, y, w, h, frame * (float) fw, 0f, fw, texH, texW, texH);
            } else {
                int fh = Math.max(1, texH / frames);
                g.blit(texture, x, y, w, h, 0f, frame * (float) fh, texW, fh, texW, texH);
            }
        } else {
            g.blit(texture, x, y, w, h, 0f, 0f, texW, texH, texW, texH);
        }
        resetTint();
        if (xform) {
            g.pose().popPose();
        }
    }

    public static void renderBoxStyle(GuiGraphics g, ScreenMeta.BoxStyle st, int x, int y, int w, int h, int defaultBg, boolean hovered) {
        int bg = st.bg() != 0 ? st.bg() : defaultBg;
        if (hovered && bg != 0) {
            int a = (bg >>> 24) & 0xFF;
            int r = Math.min(255, ((bg >> 16) & 0xFF) + 18);
            int gr = Math.min(255, ((bg >> 8) & 0xFF) + 18);
            int b = Math.min(255, (bg & 0xFF) + 18);
            bg = (a << 24) | (r << 16) | (gr << 8) | b;
        }
        renderBox(g, st.toSpec(), bg, x, y, w, h);
    }

    public static void renderNanoBox(GuiGraphics g, String spec, int color1, int x, int y, int w, int h) {
        String[] parts = spec.substring(4).split(":", -1);
        int c1 = mulAlpha(color1);
        int c2 = mulAlpha(parts.length > 0 ? parseHexArgb(parts[0]) : 0);
        int border = mulAlpha(parts.length > 1 ? parseHexArgb(parts[1]) : 0);
        boolean horiz = parts.length > 2 && "h".equals(parts[2]);
        int bw = 1;
        if (parts.length > 3 && !parts[3].isEmpty()) {
            try { bw = Math.max(0, Math.min(16, Integer.parseInt(parts[3]))); } catch (NumberFormatException ignored) {}
        }
        int radius = 0;
        if (parts.length > 4 && !parts[4].isEmpty()) {
            try { radius = Math.max(0, Math.min(Math.min(w, h) / 2, Integer.parseInt(parts[4]))); } catch (NumberFormatException ignored) {}
        }
        boolean shadow = parts.length > 5 && "1".equals(parts[5]);
        boolean blur = parts.length > 6 && "1".equals(parts[6]);
        NanoVgEngine.drawNanoBox(g, x, y, w, h, c1, c2, border, horiz, bw, radius, shadow, blur);
    }

    private static void renderStaticButton(GuiGraphics g, Font font, com.scriptcraft.screen.ButtonElement btn,
                                           int sw, int sh, int mouseX, int mouseY) {
        Layout l = btn.layout();
        boolean full = ScreenMeta.isFullscreen(btn);
        int w = full ? sw : (l.width() > 0 ? l.width() : 100);
        int h = full ? sh : (l.height() > 0 ? l.height() : 20);
        int x = full ? 0 : l.anchor().resolveX(sw, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(sh, h, l.y());
        boolean hot = mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h;
        boolean dis = ScreenMeta.isDisabled(btn);
        ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(btn);
        boolean nano = ScreenMeta.isNanoVg(btn);
        if (nano) {
            NanoVgEngine.drawNanoButton(g, x, y, w, h, mulAlpha(l.color()), bs, hot, dis);
        } else if (bs != null) {
            renderBoxStyle(g, bs, x, y, w, h, 0xFF3B4252, hot);
        } else {
            g.fill(x, y, x + w, y + h, mulAlpha(0xFF000000));
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, mulAlpha(hot ? 0xFF5A6578 : 0xFF49505C));
            g.fill(x + 1, y + 1, x + w - 2, y + 2, mulAlpha(hot ? 0xFF8B9BB4 : 0xFF6E7785));
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, mulAlpha(0xFF2B3038));
        }
        int txtCol = dis ? 0xFFA0A0A0 : ((l.color() == 0xFFFFFFFF || l.color() == 0 || (nano && bs == null)) ? 0xFFFFFFFF : (0xFF000000 | (l.color() & 0x00FFFFFF)));
        byte ha = ScreenMeta.hAlign(btn) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : ScreenMeta.hAlign(btn);
        byte va = ScreenMeta.vAlign(btn) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(btn);
        String btnText = placeholders(btn.label(), null, 0, 0);
        String btnTAnim = ScreenMeta.textAnim(btn);
        if (!btnTAnim.isEmpty()) {
            String tKey = "btn:" + ScreenMeta.elementId(btn) + ":" + l.x() + ":" + l.y();
            UiAnimEngine.drawAnimatedAlignedText(g, font, ScreenMeta.fontName(btn), ScreenMeta.fontSize(btn), btnText,
                    x + 4, y, Math.max(4, w - 8), h, ha, va, ScreenMeta.wrapWidth(btn), mulTextAlpha(txtCol), true,
                    tKey, btnTAnim, effTextSpeed(btn), ScreenMeta.textAnimLoop(btn), effTextAmp(btn),
                    effTextDelay(btn), ScreenMeta.animColor(btn));
        } else {
            NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(btn), ScreenMeta.fontSize(btn), btnText,
                    x + 4, y, Math.max(4, w - 8), h, ha, va, ScreenMeta.wrapWidth(btn), mulTextAlpha(txtCol), true);
        }
    }

    private static void renderStaticInput(GuiGraphics g, Font font, com.scriptcraft.screen.InputElement in, int sw, int sh) {
        Layout l = in.layout();
        boolean full = ScreenMeta.isFullscreen(in);
        int w = full ? sw : (l.width() > 0 ? l.width() : com.scriptcraft.screen.InputElement.DEFAULT_WIDTH);
        int h = full ? sh : (l.height() > 0 ? l.height() : com.scriptcraft.screen.InputElement.DEFAULT_HEIGHT);
        int x = full ? 0 : l.anchor().resolveX(sw, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(sh, h, l.y());
        ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(in);
        if (ScreenMeta.isNanoVg(in)) {
            NanoVgEngine.drawNanoInput(g, x, y, w, h, mulAlpha(l.color()), bs, false);
        } else if (bs != null) {
            renderBoxStyle(g, bs, x, y, w, h, 0xCC111827, false);
        } else {
            g.fill(x, y, x + w, y + h, mulAlpha(0xFF000000));
            g.fill(x, y, x + w, y + 1, mulAlpha(0xFFA0A0A0));
            g.fill(x, y + h - 1, x + w, y + h, mulAlpha(0xFFA0A0A0));
            g.fill(x, y, x + 1, y + h, mulAlpha(0xFFA0A0A0));
            g.fill(x + w - 1, y, x + w, y + h, mulAlpha(0xFFA0A0A0));
        }
        String shown = !in.value().isEmpty() ? in.value() : in.placeholder();
        int col = !in.value().isEmpty() ? ((l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFFE0E0E0 : l.color()) : 0xFF707070;
        byte ha = ScreenMeta.hAlign(in) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : ScreenMeta.hAlign(in);
        byte va = ScreenMeta.vAlign(in) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(in);
        NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(in), ScreenMeta.fontSize(in), placeholders(shown, null, 0, 0),
                x + 4, y, Math.max(4, w - 8), h, ha, va, ScreenMeta.wrapWidth(in), mulTextAlpha(col), false);
    }

    private static void renderStaticSlider(GuiGraphics g, Font font, com.scriptcraft.screen.SliderElement sl,
                                           int sw, int sh, int mouseX, int mouseY) {
        Layout l = sl.layout();
        boolean full = ScreenMeta.isFullscreen(sl);
        int w = full ? sw : (l.width() > 0 ? l.width() : com.scriptcraft.screen.SliderElement.DEFAULT_WIDTH);
        int h = full ? sh : (l.height() > 0 ? l.height() : com.scriptcraft.screen.SliderElement.DEFAULT_HEIGHT);
        int x = full ? 0 : l.anchor().resolveX(sw, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(sh, h, l.y());
        boolean hot = mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h;
        double range = sl.max() - sl.min();
        double norm = range > 0 ? Math.max(0.0, Math.min(1.0, (sl.value() - sl.min()) / range)) : 0.0;
        int accent = (l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFF3B82F6 : l.color();
        ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(sl);
        if (ScreenMeta.isNanoVg(sl)) {
            NanoVgEngine.drawNanoSlider(g, x, y, w, h, norm, mulAlpha(accent), bs, hot);
        } else if (bs != null) {
            renderBoxStyle(g, bs, x, y, w, h, 0xCC1E1E24, hot);
            int fillW = (int) Math.round((w - 2) * norm);
            if (fillW > 0) g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, mulAlpha((accent & 0x00FFFFFF) | 0x99000000));
            int knobX = x + 1 + (int) Math.round((w - 8) * norm);
            g.fill(knobX, y + 1, knobX + 6, y + h - 1, mulAlpha(0xFFE2E8F0));
        } else {
            g.fill(x, y, x + w, y + h, mulAlpha(0xCC1E1E24));
            int fillW = (int) Math.round((w - 2) * norm);
            if (fillW > 0) g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, mulAlpha((accent & 0x00FFFFFF) | 0x99000000));
            int knobX = x + 1 + (int) Math.round((w - 8) * norm);
            g.fill(knobX, y + 1, knobX + 6, y + h - 1, mulAlpha(0xFFE2E8F0));
        }
        String numTxt = formatNumber(sl.value());
        String txt = sl.label().isEmpty() ? numTxt : (sl.label() + ": " + numTxt);
        byte ha = ScreenMeta.hAlign(sl) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : ScreenMeta.hAlign(sl);
        byte va = ScreenMeta.vAlign(sl) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(sl);
        int textAreaH = ScreenMeta.isNanoVg(sl) && h > 14 ? Math.max(8, h - 6) : h;
        String slTextAnim = ScreenMeta.textAnim(sl);
        String slText = placeholders(txt, null, 0, 0);
        if (!slTextAnim.isEmpty()) {
            UiAnimEngine.drawAnimatedAlignedText(g, font, ScreenMeta.fontName(sl), ScreenMeta.fontSize(sl), slText,
                    x + 4, y, Math.max(4, w - 8), textAreaH, ha, va, ScreenMeta.wrapWidth(sl), mulTextAlpha(0xFFFFFFFF), true,
                    "sl:" + ScreenMeta.elementId(sl) + ":" + l.x() + ":" + l.y(), slTextAnim,
                    effTextSpeed(sl), ScreenMeta.textAnimLoop(sl), effTextAmp(sl), effTextDelay(sl), ScreenMeta.animColor(sl));
        } else {
            NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(sl), ScreenMeta.fontSize(sl), slText,
                    x + 4, y, Math.max(4, w - 8), textAreaH, ha, va, ScreenMeta.wrapWidth(sl), mulTextAlpha(0xFFFFFFFF), true);
        }
    }

    private static void renderStaticToggle(GuiGraphics g, Font font, com.scriptcraft.screen.ToggleElement tg,
                                           int sw, int sh, int mouseX, int mouseY) {
        Layout l = tg.layout();
        boolean full = ScreenMeta.isFullscreen(tg);
        int w = full ? sw : (l.width() > 0 ? l.width() : com.scriptcraft.screen.ToggleElement.DEFAULT_WIDTH);
        int h = full ? sh : (l.height() > 0 ? l.height() : com.scriptcraft.screen.ToggleElement.DEFAULT_HEIGHT);
        int x = full ? 0 : l.anchor().resolveX(sw, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(sh, h, l.y());
        boolean hot = mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h;
        boolean on = tg.value();
        int onCol = (l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFF22C55E : l.color();
        ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(tg);
        boolean nano = ScreenMeta.isNanoVg(tg);
        if (nano) {
            NanoVgEngine.drawNanoToggleCard(g, x, y, w, h, on, mulAlpha(onCol), bs, hot);
            NanoVgEngine.drawNanoToggle(g, x + 5, y, h, on, mulAlpha(onCol), hot);
        } else {
            if (bs != null) {
                renderBoxStyle(g, bs, x, y, w, h, 0xB0181920, hot);
            } else {
                g.fill(x, y, x + w, y + h, mulAlpha(0xB0181920));
            }
            int swH = Math.min(12, h - 4);
            int swY = y + (h - swH) / 2;
            g.fill(x + 5, swY, x + 29, swY + swH, mulAlpha(on ? onCol : 0xFF52525B));
            int knob = swH - 2;
            int kx = on ? (x + 29 - knob - 1) : (x + 6);
            g.fill(kx, swY + 1, kx + knob, swY + 1 + knob, mulAlpha(0xFFFFFFFF));
        }
        String lbl = tg.label().isEmpty() ? (on ? "ON" : "OFF") : tg.label();
        byte ha = ScreenMeta.hAlign(tg) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : ScreenMeta.hAlign(tg);
        byte va = ScreenMeta.vAlign(tg) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(tg);
        int tx = x + 35;
        String tgTextAnim = ScreenMeta.textAnim(tg);
        String tgText = placeholders(lbl, null, 0, 0);
        if (!tgTextAnim.isEmpty()) {
            UiAnimEngine.drawAnimatedAlignedText(g, font, ScreenMeta.fontName(tg), ScreenMeta.fontSize(tg), tgText,
                    tx, y, Math.max(8, x + w - tx - 4), h, ha, va, ScreenMeta.wrapWidth(tg),
                    mulTextAlpha(on ? 0xFFFFFFFF : 0xFFB4B4C2), true,
                    "tg:" + ScreenMeta.elementId(tg) + ":" + l.x() + ":" + l.y(), tgTextAnim,
                    effTextSpeed(tg), ScreenMeta.textAnimLoop(tg), effTextAmp(tg), effTextDelay(tg), ScreenMeta.animColor(tg));
        } else {
            NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(tg), ScreenMeta.fontSize(tg), tgText,
                    tx, y, Math.max(8, x + w - tx - 4), h, ha, va, ScreenMeta.wrapWidth(tg),
                    mulTextAlpha(on ? 0xFFFFFFFF : 0xFFB4B4C2), true);
        }
    }

    public static void renderBox(GuiGraphics g, String spec, int color1, int x, int y, int w, int h) {
        String[] parts = spec.substring(4).split(":", -1);
        color1 = mulAlpha(color1);
        int color2 = mulAlpha(parts.length > 0 ? parseHexArgb(parts[0]) : 0);
        int border = mulAlpha(parts.length > 1 ? parseHexArgb(parts[1]) : 0);
        boolean horiz = parts.length > 2 && "h".equals(parts[2]);
        int bw = 1;
        if (parts.length > 3 && !parts[3].isEmpty()) {
            try { bw = Math.max(0, Math.min(16, Integer.parseInt(parts[3]))); } catch (NumberFormatException ignored) {}
        }
        int radius = 0;
        if (parts.length > 4 && !parts[4].isEmpty()) {
            try { radius = Math.max(0, Math.min(Math.min(w, h) / 2, Integer.parseInt(parts[4]))); } catch (NumberFormatException ignored) {}
        }
        boolean shadow = parts.length > 5 && "1".equals(parts[5]);
        boolean blur = parts.length > 6 && "1".equals(parts[6]);

        if (shadow) {
            fillRoundedSolid(g, x + 3, y + 4, w, h, radius, mulAlpha(0x26000000));
            fillRoundedSolid(g, x + 2, y + 3, w, h, radius, mulAlpha(0x30000000));
            fillRoundedSolid(g, x + 1, y + 2, w, h, radius, mulAlpha(0x28000000));
        }
        if (blur) {
            fillRoundedSolid(g, x - 1, y - 1, w + 2, h + 2, radius + 1, mulAlpha(0x280B1220));
            fillRoundedSolid(g, x, y, w, h, radius, mulAlpha(0x440F172A));
        }
        if ((color1 >>> 24) > 0 || (color2 >>> 24) > 0) {
            if (radius <= 0) {
                if (color2 == 0) {
                    g.fill(x, y, x + w, y + h, color1);
                } else if (!horiz) {
                    g.fillGradient(x, y, x + w, y + h, color1, color2);
                } else {
                    fillHorizontalGradient(g, x, y, w, h, color1, color2);
                }
            } else {
                fillRounded(g, x, y, w, h, radius, color1, color2, horiz);
            }
        }
        if (blur && w > 6 && h > 4) {
            int inset = Math.max(1, radius / 2);
            g.fill(x + inset, y + 1, x + w - inset, y + 2, mulAlpha(0x26FFFFFF));
        }
        if ((border >>> 24) > 0 && bw > 0) {
            if (radius <= 0) {
                g.fill(x, y, x + w, y + bw, border);
                g.fill(x, y + h - bw, x + w, y + h, border);
                g.fill(x, y + bw, x + bw, y + h - bw, border);
                g.fill(x + w - bw, y + bw, x + w, y + h - bw, border);
            } else {
                drawRoundedBorder(g, x, y, w, h, radius, bw, border);
            }
        }
    }

    private static int lerpArgb(int c1, int c2, float t) {
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int a2 = (c2 >>> 24) & 0xFF, r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
        return (Math.round(a1 + (a2 - a1) * t) << 24)
                | (Math.round(r1 + (r2 - r1) * t) << 16)
                | (Math.round(g1 + (g2 - g1) * t) << 8)
                | Math.round(b1 + (b2 - b1) * t);
    }

    private static int cornerInset(int dyFromEdge, int r) {
        double d = r - dyFromEdge - 0.5;
        if (d <= 0) return 0;
        return Math.max(0, (int) Math.floor(r - Math.sqrt(Math.max(0.0, r * r - d * d))));
    }

    private static void fillHorizontalGradient(GuiGraphics g, int x, int y, int w, int h, int c1, int c2) {
        int step = w > 180 ? 2 : 1;
        int denom = Math.max(1, w - 1);
        for (int dx = 0; dx < w; dx += step) {
            g.fill(x + dx, y, Math.min(x + w, x + dx + step), y + h, lerpArgb(c1, c2, (float) dx / denom));
        }
    }

    static void fillRoundedSolid(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        int cr = Math.min(r, Math.min(w, h) / 2);
        if (h > cr * 2) {
            g.fill(x, y + cr, x + w, y + h - cr, color);
        }
        for (int row = 0; row < cr; row++) {
            int inset = cornerInset(row, cr);
            g.fill(x + inset, y + row, x + w - inset, y + row + 1, color);
            g.fill(x + inset, y + h - 1 - row, x + w - inset, y + h - row, color);
        }
    }

    static void fillRounded(GuiGraphics g, int x, int y, int w, int h, int r, int c1, int c2, boolean horiz) {
        if (c2 == 0) {
            fillRoundedSolid(g, x, y, w, h, r, c1);
            return;
        }
        int cr = Math.min(r, Math.min(w, h) / 2);
        if (!horiz) {
            int denom = Math.max(1, h - 1);
            for (int row = 0; row < h; row++) {
                int inset = 0;
                if (row < cr) inset = cornerInset(row, cr);
                else if (row >= h - cr) inset = cornerInset(h - 1 - row, cr);
                g.fill(x + inset, y + row, x + w - inset, y + row + 1, lerpArgb(c1, c2, (float) row / denom));
            }
        } else {
            int step = w > 160 ? 2 : 1;
            int denom = Math.max(1, w - 1);
            for (int dx = 0; dx < w; dx += step) {
                int col = lerpArgb(c1, c2, (float) dx / denom);
                int yInset = 0;
                if (dx < cr) yInset = cornerInset(dx, cr);
                else if (dx >= w - cr) yInset = cornerInset(w - 1 - dx, cr);
                g.fill(x + dx, y + yInset, Math.min(x + w, x + dx + step), y + h - yInset, col);
            }
        }
    }

    static void drawRoundedBorder(GuiGraphics g, int x, int y, int w, int h, int r, int bw, int border) {
        int cr = Math.min(r, Math.min(w, h) / 2);
        for (int row = 0; row < h; row++) {
            int inset = 0;
            if (row < cr) inset = cornerInset(row, cr);
            else if (row >= h - cr) inset = cornerInset(h - 1 - row, cr);
            if (row < bw || row >= h - bw) {
                g.fill(x + inset, y + row, x + w - inset, y + row + 1, border);
            } else {
                int leftW = Math.max(bw, (row < cr ? cornerInset(Math.max(0, row - 1), cr) - inset + bw : bw));
                g.fill(x + inset, y + row, Math.min(x + w - inset, x + inset + leftW), y + row + 1, border);
                g.fill(Math.max(x + inset, x + w - inset - leftW), y + row, x + w - inset, y + row + 1, border);
            }
        }
    }

    private static int parseHexArgb(String raw) {
        if (raw == null || raw.isEmpty() || "0".equals(raw)) {
            return 0;
        }
        try {
            return (int) Long.parseLong(raw, 16);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void setTint(int c) {
        float a = ((c >>> 24) & 0xFF) / 255f;
        if (a == 0f) {
            a = 1f;
        }
        a *= alphaMultiplier;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, a);
    }

    private static void resetTint() {
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
    }

    // ------------------------------------------------------------------ полоса прогресса (линейная, плавная со шлейфом, радиальная/кольцевая)

    private static final class BarAnimState {
        double shown = -1.0;
        double trail = -1.0;
        long lastNs = 0L;
        long trailHoldUntilMs = 0L;
    }

    private static final java.util.Map<String, BarAnimState> BAR_ANIMS = new java.util.HashMap<>();

    private static final Map<String, Float> TOGGLE_ANIMS = new HashMap<>();

    /** Префикс ключей анимаций (отделяет превью в Студии от живого HUD, чтобы их состояния не конфликтовали). */
    private static String animKeyPrefix = "";

    public static void setAnimKeyPrefix(@Nullable String prefix) {
        animKeyPrefix = prefix == null ? "" : prefix;
    }

    public static void clearBarAnims() {
        BAR_ANIMS.clear();
        TOGGLE_ANIMS.clear();
    }

    public static void clearStudioBarAnims() {
        BAR_ANIMS.keySet().removeIf(k -> k.startsWith("stu:"));
        TOGGLE_ANIMS.keySet().removeIf(k -> k.startsWith("stu:"));
    }

    private static void renderBar(GuiGraphics g, Font font, BarElement bar, int sw, int sh) {
        Layout l = bar.layout();
        boolean full = ScreenMeta.isFullscreen(bar);
        int w = Math.max(1, full ? sw : (l.width() > 0 ? l.width() : BarElement.DEFAULT_WIDTH));
        int h = Math.max(1, full ? sh : (l.height() > 0 ? l.height() : BarElement.DEFAULT_HEIGHT));
        int x = full ? 0 : l.anchor().resolveX(sw, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(sh, h, l.y());
        double value = number(bar.value() == null ? "0" : bar.value());
        double max = number(bar.max() == null ? "100" : bar.max());
        double rawProgress = max > 0 ? Math.max(0, Math.min(1, value / max)) : 0;

        boolean smooth = ScreenMeta.barSmooth(bar);
        boolean trailOn = ScreenMeta.barTrail(bar);
        double progress = rawProgress;
        double trailProgress = rawProgress;
        if (smooth || trailOn) {
            String key = animKeyPrefix + ScreenMeta.elementId(bar) + "@" + l.x() + ":" + l.y() + ":" + w + "x" + h;
            BarAnimState st = BAR_ANIMS.computeIfAbsent(key, k -> new BarAnimState());
            long nowNs = System.nanoTime();
            long nowMs = System.currentTimeMillis();
            float dt = st.lastNs == 0L ? 0.016f : Math.min(0.1f, (nowNs - st.lastNs) * 1e-9f);
            st.lastNs = nowNs;
            if (st.shown < 0.0) {
                st.shown = rawProgress;
                st.trail = rawProgress;
            } else {
                if (rawProgress < st.trail - 0.005) {
                    if (st.trail <= st.shown + 0.01) {
                        st.trailHoldUntilMs = nowMs + 280L;
                    }
                } else if (rawProgress > st.trail) {
                    st.trail = rawProgress;
                }
                if (smooth) {
                    double diff = rawProgress - st.shown;
                    st.shown += diff * Math.min(1.0, dt * 11.0);
                    if (Math.abs(rawProgress - st.shown) < 0.002) st.shown = rawProgress;
                } else {
                    st.shown = rawProgress;
                }
                if (trailOn && st.trail > st.shown) {
                    if (nowMs >= st.trailHoldUntilMs) {
                        st.trail = Math.max(st.shown, st.trail - dt * 0.65);
                    }
                } else {
                    st.trail = st.shown;
                }
            }
            progress = st.shown;
            trailProgress = st.trail;
        }

        BarDirection dir = bar.direction() != null ? bar.direction() : BarDirection.LEFT_TO_RIGHT;
        String barStyle = ScreenMeta.barStyle(bar);
        int barSegments = ScreenMeta.barSegments(bar);
        int barThickness = ScreenMeta.barThickness(bar);
        int rawColor2 = ScreenMeta.barColor2(bar);
        int rawBorder = ScreenMeta.barBorder(bar);
        int barBorderW = ScreenMeta.barBorderWidth(bar);
        int barRadius = ScreenMeta.barRadius(bar);
        int rawTrailCol = ScreenMeta.barTrailColor(bar);
        boolean shimmer = ScreenMeta.barShimmer(bar);
        boolean stripes = ScreenMeta.barStripes(bar);
        boolean pulseLow = ScreenMeta.barPulseLow(bar);
        boolean glow = ScreenMeta.barGlow(bar);

        int baseFillColor = l.color();
        int baseColor2 = rawColor2;
        if (pulseLow && progress > 0.001 && progress <= 0.25) {
            float pWave = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 130.0);
            baseFillColor = lerpArgb(baseFillColor, 0xFFFF3B3B, 0.35f + 0.35f * pWave);
            if ((baseColor2 >>> 24) > 0) {
                baseColor2 = lerpArgb(baseColor2, 0xFFFF6B6B, 0.35f + 0.35f * pWave);
            }
            if (pWave > 0.55f) glow = true;
        }

        boolean isArc = "arc".equals(barStyle);
        boolean isRing = dir == BarDirection.RING || "ring".equals(barStyle);
        boolean isRadial = dir == BarDirection.RADIAL || "radial".equals(barStyle);
        if (isArc || isRing || isRadial) {
            int circSegs = "segmented".equals(barStyle) ? barSegments : 0;
            renderCircularBar(g, font, bar, x, y, w, h, value, max, progress, trailOn ? trailProgress : progress,
                    isRing, isArc, baseFillColor, baseColor2, rawTrailCol, barThickness, circSegs, shimmer, glow);
            return;
        }

        int texW = bar.textureWidth() > 0 ? bar.textureWidth() : w;
        int texH = bar.textureHeight() > 0 ? bar.textureHeight() : h;
        int bgCol = mulAlpha(bar.backgroundColor());
        int fillCol = mulAlpha(baseFillColor);
        int fillCol2 = baseColor2 != 0 ? mulAlpha(baseColor2) : 0;
        int borderCol = rawBorder != 0 ? mulAlpha(rawBorder) : 0;
        int trailCol = rawTrailCol != 0 ? mulAlpha(rawTrailCol) : mulAlpha(0xCCFF6B6B);
        boolean horiz = !dir.vertical();
        boolean rev = dir == BarDirection.RIGHT_TO_LEFT || dir == BarDirection.BOTTOM_TO_TOP;

        boolean nano = ScreenMeta.isNanoVg(bar) && texture(bar.backgroundTexture()) == null && texture(bar.fillTexture()) == null;
        if (nano) {
            NanoVgEngine.drawNanoBarEx(g, x, y, w, h, bgCol, fillCol, fillCol2,
                    progress, trailOn ? trailProgress : progress, trailCol, horiz, rev,
                    barStyle, barSegments, borderCol, barBorderW, barRadius, shimmer, stripes, glow);
        } else {
            renderVanillaBar(g, bar, x, y, w, h, texW, texH, bgCol, fillCol, fillCol2,
                    progress, trailOn ? trailProgress : progress, trailCol, dir, horiz, rev,
                    barStyle, barSegments, borderCol, barBorderW, barRadius, shimmer, stripes, glow);
        }

        drawBarLabel(g, font, bar, x, y, w, h, value, max);
    }

    private static void renderVanillaBar(GuiGraphics g, BarElement bar, int x, int y, int w, int h,
                                         int texW, int texH, int bgCol, int fillCol, int fillCol2,
                                         double progress, double trailProgress, int trailCol,
                                         BarDirection dir, boolean horiz, boolean rev,
                                         String barStyle, int segments, int borderCol, int borderW, int customRadius,
                                         boolean shimmer, boolean stripes, boolean glow) {
        if ("chevron".equals(barStyle)) {
            int f2 = (fillCol2 >>> 24) > 0 ? fillCol2 : fillCol;
            NanoVgEngine.drawChevronBar(g, x, y, w, h, bgCol, fillCol, f2, progress, trailProgress, trailCol, rev, borderCol, shimmer, glow);
            return;
        }

        if ("segmented".equals(barStyle)) {
            int segs = Math.max(2, Math.min(32, segments));
            int gap = Math.max(1, Math.min(3, (horiz ? w : h) / (segs * 6)));
            if (glow && progress > 0.01) {
                int gc = (fillCol & 0x00FFFFFF) | 0x38000000;
                g.fill(x - 1, y - 1, x + w + 1, y + h + 1, gc);
            }
            for (int i = 0; i < segs; i++) {
                int idx = rev ? (segs - 1 - i) : i;
                int cx, cy, cw, ch;
                if (horiz) {
                    cw = Math.max(2, (w - gap * (segs - 1)) / segs);
                    ch = h;
                    cx = x + idx * (cw + gap);
                    cy = y;
                } else {
                    cw = w;
                    ch = Math.max(2, (h - gap * (segs - 1)) / segs);
                    cx = x;
                    cy = y + (segs - 1 - idx) * (ch + gap);
                }
                if ((bgCol >>> 24) != 0) {
                    g.fill(cx, cy, cx + cw, cy + ch, bgCol);
                }
                double segStart = (double) i / segs;
                if (trailProgress > segStart && trailProgress > progress + 0.003) {
                    double tf = Math.max(0.0, Math.min(1.0, (trailProgress - segStart) * segs));
                    int tw = horiz ? (int) Math.round(cw * tf) : cw;
                    int th = horiz ? ch : (int) Math.round(ch * tf);
                    int ty = (!horiz) ? (cy + ch - th) : cy;
                    if (tw > 0 && th > 0) g.fill(cx, ty, cx + tw, ty + th, trailCol);
                }
                if (progress > segStart) {
                    double ff = Math.max(0.0, Math.min(1.0, (progress - segStart) * segs));
                    int fw = horiz ? (int) Math.round(cw * ff) : cw;
                    int fh = horiz ? ch : (int) Math.round(ch * ff);
                    int fy = (!horiz) ? (cy + ch - fh) : cy;
                    int sc = (fillCol2 >>> 24) > 0 ? lerpArgb(fillCol, fillCol2, segs <= 1 ? 0f : (float) i / (segs - 1)) : fillCol;
                    if (fw > 0 && fh > 0) {
                        g.fill(cx, fy, cx + fw, fy + fh, sc);
                        if (fh >= 4) g.fill(cx, fy, cx + fw, fy + 1, 0x33FFFFFF);
                    }
                }
                int bc = (borderCol >>> 24) > 0 ? borderCol : 0x66000000;
                if (borderW > 0) {
                    g.fill(cx, cy, cx + cw, cy + 1, bc);
                    g.fill(cx, cy + ch - 1, cx + cw, cy + ch, bc);
                    g.fill(cx, cy, cx + 1, cy + ch, bc);
                    g.fill(cx + cw - 1, cy, cx + cw, cy + ch, bc);
                }
            }
            if (shimmer && progress > 0.02) {
                NanoVgEngine.drawBarShimmerOverlay(g, x, y, horiz ? (int) Math.round(w * progress) : w, h, 0f);
            }
            return;
        }

        int rad = "pill".equals(barStyle) ? Math.min(w, h) / 2 : (customRadius > 0 ? Math.min(customRadius, Math.min(w, h) / 2) : 0);
        int pad = "framed".equals(barStyle) ? 2 : 0;

        if (glow && progress > 0.01) {
            int gc = (fillCol & 0x00FFFFFF) | 0x3A000000;
            g.fill(x - 1, y - 1, x + w + 1, y + h + 1, gc);
        }

        ResourceLocation bg = texture(bar.backgroundTexture());
        if (bg != null) {
            setTint(0xFFFFFFFF);
            g.blit(bg, x, y, w, h, 0f, 0f, texW, texH, texW, texH);
            resetTint();
        } else if ((bgCol >>> 24) != 0) {
            if (rad > 0) fillRoundedRectSimple(g, x, y, w, h, rad, bgCol, bgCol, true);
            else g.fill(x, y, x + w, y + h, bgCol);
        }

        int ix = x + pad, iy = y + pad;
        int iw = Math.max(1, w - pad * 2), ih = Math.max(1, h - pad * 2);
        int irad = Math.max(0, rad - pad);

        if (trailProgress > progress + 0.003) {
            int tx = ix, ty = iy, tw = iw, th = ih;
            if (dir.vertical()) {
                th = (int) Math.round(ih * trailProgress);
                if (dir == BarDirection.BOTTOM_TO_TOP) ty = iy + ih - th;
            } else {
                tw = (int) Math.round(iw * trailProgress);
                if (dir == BarDirection.RIGHT_TO_LEFT) tx = ix + iw - tw;
            }
            if (tw > 0 && th > 0) {
                if (irad > 0) fillRoundedRectSimple(g, tx, ty, tw, th, Math.min(irad, Math.min(tw, th) / 2), trailCol, trailCol, true);
                else g.fill(tx, ty, tx + tw, ty + th, trailCol);
            }
        }

        int fx = ix, fy = iy, fw = iw, fh = ih;
        if (dir.vertical()) {
            fh = (int) Math.round(ih * progress);
            if (dir == BarDirection.BOTTOM_TO_TOP) fy = iy + ih - fh;
        } else {
            fw = (int) Math.round(iw * progress);
            if (dir == BarDirection.RIGHT_TO_LEFT) fx = ix + iw - fw;
        }
        if (fw > 0 && fh > 0) {
            ResourceLocation fill = texture(bar.fillTexture());
            if (fill != null) {
                float u = (float) (fx - x) * texW / w;
                float v = (float) (fy - y) * texH / h;
                int uw = Math.max(1, Math.round((float) fw * texW / w));
                int vh = Math.max(1, Math.round((float) fh * texH / h));
                setTint(0xFFFFFFFF);
                g.blit(fill, fx, fy, fw, fh, u, v, uw, vh, texW, texH);
                resetTint();
            } else {
                int c2 = (fillCol2 >>> 24) > 0 ? fillCol2 : fillCol;
                if (irad > 0) {
                    fillRoundedRectSimple(g, fx, fy, fw, fh, Math.min(irad, Math.min(fw, fh) / 2), fillCol, c2, horiz);
                } else if (c2 != fillCol) {
                    fillGradientRectSimple(g, fx, fy, fw, fh, fillCol, c2, horiz);
                } else {
                    g.fill(fx, fy, fx + fw, fy + fh, fillCol);
                }
                if ("framed".equals(barStyle) && fh >= 4) {
                    g.fill(fx, fy, fx + fw, fy + 1, 0x44FFFFFF);
                }
            }
            if (stripes) {
                NanoVgEngine.drawBarStripesOverlay(g, fx, fy, fw, fh);
            }
            if (shimmer) {
                NanoVgEngine.drawBarShimmerOverlay(g, fx, fy, fw, fh, irad);
            }
        }

        if ("framed".equals(barStyle)) {
            int outer = (borderCol >>> 24) > 0 ? borderCol : 0xFFCBD5E1;
            int innerDark = 0xCC0B0F17;
            drawRectBorder(g, x, y, w, h, Math.max(1, borderW), outer);
            if (w > 4 && h > 4) drawRectBorder(g, x + 1, y + 1, w - 2, h - 2, 1, innerDark);
        } else if ((borderCol >>> 24) > 0 && borderW > 0) {
            if (rad > 0) {
                NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, rad, Math.max(1f, borderW), borderCol, borderCol);
            } else {
                drawRectBorder(g, x, y, w, h, borderW, borderCol);
            }
        }
    }

    private static void drawBarLabel(GuiGraphics g, Font font, BarElement bar, int x, int y, int w, int h, double value, double max) {
        if (bar.text() == null || bar.text().isEmpty()) return;
        int tc = mulTextAlpha(0xFFFFFFFF);
        if (tc == 0) return;
        String s = placeholders(bar.text(), bar, value, max);
        byte ha = ScreenMeta.hAlign(bar) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : ScreenMeta.hAlign(bar);
        byte va = ScreenMeta.vAlign(bar) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(bar);
        String barTAnim = ScreenMeta.textAnim(bar);
        if (!barTAnim.isEmpty()) {
            String tKey = "bar:" + ScreenMeta.elementId(bar) + ":" + bar.layout().x() + ":" + bar.layout().y();
            UiAnimEngine.drawAnimatedAlignedText(g, font, ScreenMeta.fontName(bar), ScreenMeta.fontSize(bar), s, x, y, w, h,
                    ha, va, ScreenMeta.wrapWidth(bar), tc, bar.shadow(),
                    tKey, barTAnim, effTextSpeed(bar), ScreenMeta.textAnimLoop(bar), effTextAmp(bar),
                    effTextDelay(bar), ScreenMeta.animColor(bar));
        } else {
            NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(bar), ScreenMeta.fontSize(bar), s, x, y, w, h,
                    ha, va, ScreenMeta.wrapWidth(bar), tc, bar.shadow());
        }
    }

    private static void fillGradientRectSimple(GuiGraphics g, int x, int y, int w, int h, int c1, int c2, boolean horiz) {
        if (!horiz) {
            g.fillGradient(x, y, x + w, y + h, c1, c2);
            return;
        }
        int step = Math.max(1, w / 32);
        float denom = Math.max(1f, w - 1f);
        for (int dx = 0; dx < w; dx += step) {
            int nx = Math.min(w, dx + step);
            g.fill(x + dx, y, x + nx, y + h, lerpArgb(c1, c2, dx / denom));
        }
    }

    private static void fillRoundedRectSimple(GuiGraphics g, int x, int y, int w, int h, int rad, int c1, int c2, boolean horiz) {
        int r = Math.max(0, Math.min(rad, Math.min(w, h) / 2));
        if (r <= 0) {
            fillGradientRectSimple(g, x, y, w, h, c1, c2, horiz);
            return;
        }
        for (int row = 0; row < h; row++) {
            int inset = 0;
            if (row < r) {
                double dy = r - row - 0.5;
                inset = (int) Math.ceil(r - Math.sqrt(Math.max(0.0, r * r - dy * dy)));
            } else if (row >= h - r) {
                double dy = row - (h - r) + 0.5;
                inset = (int) Math.ceil(r - Math.sqrt(Math.max(0.0, r * r - dy * dy)));
            }
            int x0 = x + inset;
            int x1 = x + w - inset;
            if (x1 <= x0) continue;
            if (c1 == c2 || !horiz) {
                int col = c1 == c2 ? c1 : lerpArgb(c1, c2, (float) row / Math.max(1, h - 1));
                g.fill(x0, y + row, x1, y + row + 1, col);
            } else {
                int step = Math.max(1, (x1 - x0) / 24);
                float denom = Math.max(1f, w - 1f);
                for (int px = x0; px < x1; px += step) {
                    int nx = Math.min(x1, px + step);
                    g.fill(px, y + row, nx, y + row + 1, lerpArgb(c1, c2, (px - x) / denom));
                }
            }
        }
    }

    private static void drawRectBorder(GuiGraphics g, int x, int y, int w, int h, int bw, int col) {
        int t = Math.max(1, Math.min(bw, Math.min(w, h) / 2));
        g.fill(x, y, x + w, y + t, col);
        g.fill(x, y + h - t, x + w, y + h, col);
        g.fill(x, y + t, x + t, y + h - t, col);
        g.fill(x + w - t, y + t, x + w, y + h - t, col);
    }

    private static void renderCircularBar(GuiGraphics g, Font font, BarElement bar,
                                          int x, int y, int w, int h,
                                          double value, double max, double progress, double trailProgress,
                                          boolean ringMode, boolean arcMode, int rawFillCol, int rawColor2,
                                          int rawTrailCol, int customThickness, int segments,
                                          boolean shimmer, boolean glow) {
        int bgCol = mulAlpha(bar.backgroundColor());
        int fillCol = mulAlpha(rawFillCol);
        int fillCol2 = rawColor2 != 0 ? mulAlpha(rawColor2) : 0;
        int trailCol = rawTrailCol != 0 ? mulAlpha(rawTrailCol) : mulAlpha(0xCCFF6B6B);
        if (ScreenMeta.isNanoVg(bar)) {
            NanoVgEngine.drawNanoCircularBarEx(g, x, y, w, h, bgCol, fillCol, fillCol2, progress, trailProgress,
                    trailCol, ringMode, arcMode, customThickness, segments, shimmer, glow);
        } else {
            g.flush();
            float cx = x + w * 0.5f;
            float cy = y + h * 0.5f;
            float outerR = Math.max(3f, Math.min(w, h) * 0.5f);
            float thick = customThickness > 0 ? Math.min(outerR - 1f, customThickness) : Math.max(2.5f, outerR * 0.28f);
            float innerR = (ringMode || arcMode) ? Math.max(1.2f, outerR - thick) : 0f;
            double baseAng = arcMode ? Math.toRadians(150.0) : (-Math.PI * 0.5);
            double sweepAng = arcMode ? Math.toRadians(240.0) : (Math.PI * 2.0);
            int cEnd = (fillCol2 >>> 24) > 0 ? fillCol2 : fillCol;

            org.joml.Matrix4f mat = g.pose().last().pose();
            com.mojang.blaze3d.vertex.Tesselator tess = com.mojang.blaze3d.vertex.Tesselator.getInstance();
            com.mojang.blaze3d.vertex.BufferBuilder buf = tess.getBuilder();
            if (buf.building()) {
                var stale = buf.endOrDiscardIfEmpty();
                if (stale != null) stale.release();
            }
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);

            int segs = 48;
            try {
                if (glow && progress > 0.01) {
                    drawArcStripEx(buf, tess, mat, cx, cy, Math.max(0f, innerR - 1f), outerR + 1.8f, baseAng, sweepAng,
                            0.0, progress, segs, (fillCol & 0x00FFFFFF) | 0x44000000, (cEnd & 0x00FFFFFF) | 0x44000000);
                }
                if ((bgCol >>> 24) != 0) {
                    drawArcStripEx(buf, tess, mat, cx, cy, innerR, outerR, baseAng, sweepAng, 0.0, 1.0, segs, bgCol, bgCol);
                }
                if (trailProgress > progress + 0.004) {
                    drawArcStripEx(buf, tess, mat, cx, cy, innerR, outerR, baseAng, sweepAng, progress, trailProgress, segs, trailCol, trailCol);
                }
                if (progress > 0.001) {
                    drawArcStripEx(buf, tess, mat, cx, cy, innerR, outerR, baseAng, sweepAng, 0.0, progress, segs, fillCol, cEnd);
                    if (shimmer && progress > 0.05) {
                        double t = (System.currentTimeMillis() % 1800L) / 1800.0;
                        double sh0 = Math.max(0.0, t * progress - 0.08);
                        double sh1 = Math.min(progress, t * progress + 0.08);
                        if (sh1 > sh0 + 0.01) {
                            drawArcStripEx(buf, tess, mat, cx, cy, innerR, outerR, baseAng, sweepAng, sh0, sh1, 16, 0x00FFFFFF, 0x55FFFFFF);
                        }
                    }
                }
            } finally {
                if (buf.building()) {
                    var stale = buf.endOrDiscardIfEmpty();
                    if (stale != null) stale.release();
                }
                RenderSystem.enableCull();
                RenderSystem.disableBlend();
            }
        }

        drawBarLabel(g, font, bar, x, y, w, h, value, max);
    }

    private static void drawArcStripEx(com.mojang.blaze3d.vertex.BufferBuilder buf,
                                       com.mojang.blaze3d.vertex.Tesselator tess,
                                       org.joml.Matrix4f mat,
                                       float cx, float cy, float rIn, float rOut,
                                       double baseAngleRad, double sweepRad,
                                       double start01, double end01, int totalSegs, int cStart, int cEnd) {
        if (end01 <= start01 + 1e-4) return;
        int steps = Math.max(2, (int) Math.ceil(totalSegs * (end01 - start01)));
        buf.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLE_STRIP, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / (float) steps;
            double frac = start01 + (end01 - start01) * t;
            double ang = baseAngleRad + frac * sweepRad;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            int argb = cStart == cEnd ? cStart : lerpArgb(cStart, cEnd, t);
            int a = (argb >>> 24) & 0xFF;
            int r = (argb >> 16) & 0xFF;
            int gr = (argb >> 8) & 0xFF;
            int b = argb & 0xFF;
            buf.vertex(mat, cx + cos * rOut, cy + sin * rOut, 0f).color(r, gr, b, a).endVertex();
            buf.vertex(mat, cx + cos * rIn, cy + sin * rIn, 0f).color(r, gr, b, a).endVertex();
        }
        tess.end();
    }

    // ------------------------------------------------------------------ единый рендер Button / Input / Slider / Toggle (Vanilla + NanoVG)

    public static void renderButtonFrame(GuiGraphics g, ButtonElement btn, int x, int y, int w, int h,
                                         boolean hover, boolean disabled) {
        Layout l = btn.layout();
        ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(btn);
        String btnSt = ScreenMeta.buttonStyle(btn);
        if (ScreenMeta.isNanoVg(btn)) {
            NanoVgEngine.drawNanoButtonEx(g, x, y, w, h, l.color(), bs, btnSt, hover, disabled);
            return;
        }
        int accent = ((l.color() & 0x00FFFFFF) == 0xFFFFFF || l.color() == 0) ? 0xFF38BDF8 : (0xFF000000 | (l.color() & 0x00FFFFFF));
        if ("ghost".equals(btnSt)) {
            if (!disabled && hover) {
                g.fill(x, y, x + w, y + h, (accent & 0x00FFFFFF) | 0x33000000);
                drawRectBorder(g, x, y, w, h, 1, (accent & 0x00FFFFFF) | 0x88000000);
            }
            return;
        }
        if ("outline".equals(btnSt)) {
            int brd = disabled ? 0xFF475569 : (hover ? NanoVgEngine.brighten(accent, 20) : accent);
            if (!disabled && hover) {
                g.fill(x, y, x + w, y + h, (accent & 0x00FFFFFF) | 0xBB000000);
            } else {
                int bg = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : 0x440B1120;
                g.fill(x, y, x + w, y + h, bg);
            }
            drawRectBorder(g, x, y, w, h, 1, brd);
            return;
        }
        if ("neon".equals(btnSt)) {
            int neon = disabled ? 0xFF475569 : (hover ? NanoVgEngine.brighten(accent, 28) : accent);
            if (!disabled) {
                g.fill(x - 1, y - 1, x + w + 1, y + h + 1, (neon & 0x00FFFFFF) | (hover ? 0x55000000 : 0x33000000));
            }
            g.fill(x, y, x + w, y + h, disabled ? 0xDD111827 : (hover ? lerpArgb(0xEE080D1A, neon, 0.22f) : 0xEE080D1A));
            drawRectBorder(g, x, y, w, h, 1, neon);
            return;
        }
        if ("pill".equals(btnSt)) {
            int rad = Math.min(w, h) / 2;
            int bg = disabled ? 0xFF1E293B : ((bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : (hover ? NanoVgEngine.brighten(accent, 18) : accent));
            fillRoundedRectSimple(g, x, y, w, h, rad, bg, NanoVgEngine.darken(bg, 22), false);
            return;
        }
        if (bs != null) {
            renderBoxStyle(g, bs, x, y, w, h, 0xFF3B4252, hover);
        } else {
            g.fill(x, y, x + w, y + h, 0xFF000000);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, disabled ? 0xFF2B3038 : (hover ? 0xFF5A6578 : 0xFF49505C));
            g.fill(x + 1, y + 1, x + w - 2, y + 2, hover ? 0xFF8B9BB4 : 0xFF6E7785);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, 0xFF2B3038);
        }
    }

    public static void renderInputFrame(GuiGraphics g, ScreenElement in, int x, int y, int w, int h, boolean focused) {
        Layout l = in.layout();
        ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(in);
        String inSt = ScreenMeta.inputStyle(in);
        int focusCol = ScreenMeta.focusColor(in);
        if (ScreenMeta.isNanoVg(in)) {
            NanoVgEngine.drawNanoInputEx(g, x, y, w, h, l.color(), bs, inSt, focusCol, focused);
            return;
        }
        int accent = (focusCol >>> 24) > 0 ? focusCol
                : (((l.color() & 0x00FFFFFF) == 0xFFFFFF || l.color() == 0) ? 0xFF38BDF8 : (0xFF000000 | (l.color() & 0x00FFFFFF)));
        if ("underline".equals(inSt)) {
            boolean noBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
            if (!noBg) {
                int bg = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : (focused ? 0x4416243D : 0x260F172A);
                g.fill(x, y, x + w, y + h, bg);
            }
            int lc = focused ? accent : ((bs != null && (bs.border() >>> 24) > 0) ? bs.border() : 0xFF64748B);
            g.fill(x, y + h - (focused ? 2 : 1), x + w, y + h, lc);
            return;
        }
        if ("pill".equals(inSt)) {
            int rad = Math.min(w, h) / 2;
            int bg = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : 0xDD0B1120;
            fillRoundedRectSimple(g, x, y, w, h, rad, bg, bg, false);
            int brd = focused ? accent : ((bs != null && (bs.border() >>> 24) > 0) ? bs.border() : 0xFF475569);
            NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, rad, focused ? 1.3f : 1.0f, brd, brd);
            return;
        }
        if ("flat".equals(inSt)) {
            boolean noBg = bs != null && bs.bg() != 0 && (bs.bg() >>> 24) == 0;
            if (!noBg) {
                int bg = (bs != null && (bs.bg() >>> 24) > 0) ? bs.bg() : (focused ? 0xCC162238 : 0x990E1525);
                g.fill(x, y, x + w, y + h, bg);
            }
            if (focused) drawRectBorder(g, x, y, w, h, 1, accent);
            return;
        }
        if (bs != null) {
            renderBoxStyle(g, bs, x, y, w, h, 0xCC111827, focused);
            if (focused && (focusCol >>> 24) > 0) {
                drawRectBorder(g, x, y, w, h, 1, focusCol);
            }
        } else {
            g.fill(x, y, x + w, y + h, 0xFF000000);
            drawRectBorder(g, x, y, w, h, 1, focused ? ((focusCol >>> 24) > 0 ? focusCol : 0xFFFFFFFF) : 0xFFA0A0A0);
        }
    }

    public static void renderSliderWidget(GuiGraphics g, Font font, SliderElement sl,
                                          int x, int y, int w, int h, double val,
                                          boolean hover, boolean dragging) {
        Layout l = sl.layout();
        double range = sl.max() - sl.min();
        double norm = range > 0 ? Math.max(0.0, Math.min(1.0, (val - sl.min()) / range)) : 0.0;
        int accent = (l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFF3B82F6 : l.color();
        ScreenMeta.BoxStyle slStyle = ScreenMeta.boxStyle(sl);
        String sStyle = ScreenMeta.sliderStyle(sl);
        int knobCol = ScreenMeta.knobColor(sl);
        int trackCol = ScreenMeta.trackColor(sl);
        boolean showVal = ScreenMeta.sliderShowValue(sl);
        boolean nanoSl = ScreenMeta.isNanoVg(sl);

        if (nanoSl) {
            NanoVgEngine.drawNanoSliderEx(g, x, y, w, h, norm, accent, slStyle, sStyle, knobCol, trackCol, hover || dragging);
        } else {
            int effKnob = (knobCol >>> 24) > 0 ? knobCol : (hover || dragging ? 0xFFFFFFFF : 0xFFE2E8F0);
            int effTrack = (trackCol >>> 24) > 0 ? trackCol : 0xCC111622;
            if ("pill".equals(sStyle)) {
                int th = Math.max(6, Math.min(h - 2, 12));
                int ty = y + (h - th) / 2;
                int rad = th / 2;
                fillRoundedRectSimple(g, x, ty, w, th, rad, effTrack, effTrack, true);
                int fw = (int) Math.round(w * norm);
                if (fw > 2) fillRoundedRectSimple(g, x, ty, fw, th, Math.min(rad, fw / 2), accent, NanoVgEngine.brighten(accent, 22), true);
                int ks = th + 2;
                int kx = x + Math.max(0, Math.min(w - ks, (int) Math.round(w * norm) - ks / 2));
                int ky = y + (h - ks) / 2;
                fillRoundedRectSimple(g, kx, ky, ks, ks, ks / 2, effKnob, effKnob, true);
            } else if ("thin".equals(sStyle) || "neon".equals(sStyle)) {
                boolean neon = "neon".equals(sStyle);
                int pad = 5;
                int tw = Math.max(8, w - pad * 2);
                int th = neon ? 4 : 2;
                int tx = x + pad;
                int ty = h > 14 ? (y + h - th - 4) : (y + (h - th) / 2);
                g.fill(tx, ty, tx + tw, ty + th, effTrack);
                int fw = (int) Math.round(tw * norm);
                if (fw > 0) {
                    if (neon) g.fill(tx - 1, ty - 1, tx + fw + 1, ty + th + 1, (accent & 0x00FFFFFF) | 0x55000000);
                    g.fill(tx, ty, tx + fw, ty + th, accent);
                }
                int ks = hover || dragging ? 8 : 6;
                int kx = tx + (int) Math.round(tw * norm) - ks / 2;
                int ky = ty + th / 2 - ks / 2;
                if (neon) g.fill(kx - 1, ky - 1, kx + ks + 1, ky + ks + 1, (accent & 0x00FFFFFF) | 0x66000000);
                g.fill(kx, ky, kx + ks, ky + ks, effKnob);
                drawRectBorder(g, kx, ky, ks, ks, 1, accent);
            } else {
                if (slStyle != null) {
                    renderBoxStyle(g, slStyle, x, y, w, h, (trackCol >>> 24) > 0 ? trackCol : 0xCC1E1E24, hover);
                } else {
                    g.fill(x, y, x + w, y + h, (trackCol >>> 24) > 0 ? trackCol : 0xCC1E1E24);
                    drawRectBorder(g, x, y, w, h, 1, hover ? 0xFF60A5FA : 0xFF45475A);
                }
                if ("ticked".equals(sStyle)) {
                    for (int ti = 1; ti < 8; ti++) {
                        int tx = x + 2 + ((w - 4) * ti / 8);
                        g.fill(tx, y + 2, tx + 1, y + h - 2, 0x55CBD5E1);
                    }
                }
                int fillW = (int) Math.round((w - 2) * norm);
                if (fillW > 0) {
                    g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, (accent & 0x00FFFFFF) | 0x99000000);
                }
                int knobX = x + 1 + (int) Math.round((w - 8) * norm);
                g.fill(knobX, y + 1, knobX + 6, y + h - 1, effKnob);
            }
        }

        String numText = formatSliderVal(val);
        String rawLbl = placeholders(sl.label(), null, 0, 0);
        String txt = showVal
                ? (rawLbl.isEmpty() ? numText : (rawLbl + ": " + numText))
                : rawLbl;
        if (!txt.isEmpty()) {
            byte ha = ScreenMeta.hAlign(sl) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : ScreenMeta.hAlign(sl);
            byte va = ScreenMeta.vAlign(sl) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(sl);
            boolean labelAbove = (nanoSl && !"pill".equals(sStyle) && h > 14) || (("thin".equals(sStyle) || "neon".equals(sStyle)) && h > 14);
            int textH = labelAbove ? Math.max(8, h - 7) : h;
            String slTAnim = ScreenMeta.textAnim(sl);
            if (!slTAnim.isEmpty()) {
                UiAnimEngine.drawAnimatedAlignedText(g, font, ScreenMeta.fontName(sl), ScreenMeta.fontSize(sl), txt,
                        x + 4, y, Math.max(4, w - 8), textH, ha, va, ScreenMeta.wrapWidth(sl), 0xFFFFFFFF, true,
                        "sl:" + ScreenMeta.elementId(sl) + ":" + l.x() + ":" + l.y(), slTAnim,
                        effTextSpeed(sl), ScreenMeta.textAnimLoop(sl), effTextAmp(sl), effTextDelay(sl), ScreenMeta.animColor(sl));
            } else {
                NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(sl), ScreenMeta.fontSize(sl), txt, x + 4, y, Math.max(4, w - 8), textH,
                        ha, va, ScreenMeta.wrapWidth(sl), 0xFFFFFFFF, true);
            }
        }
    }

    public static void renderToggleWidget(GuiGraphics g, Font font, ToggleElement tg,
                                          int x, int y, int w, int h, boolean on, boolean hover) {
        Layout l = tg.layout();
        int onColor = (l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFF22C55E : l.color();
        ScreenMeta.BoxStyle tgStyle = ScreenMeta.boxStyle(tg);
        String tStyle = ScreenMeta.toggleStyle(tg);
        int knobCol = ScreenMeta.knobColor(tg);
        int offCol = ScreenMeta.trackColor(tg);
        boolean nanoTg = ScreenMeta.isNanoVg(tg);

        String animKey = animKeyPrefix + ScreenMeta.elementId(tg) + "@" + l.x() + ":" + l.y();
        float curT = TOGGLE_ANIMS.getOrDefault(animKey, on ? 1f : 0f);
        float targetT = on ? 1f : 0f;
        float nextT = curT + (targetT - curT) * 0.25f;
        if (Math.abs(nextT - targetT) < 0.01f) nextT = targetT;
        TOGGLE_ANIMS.put(animKey, nextT);

        if ("pill".equals(tStyle)) {
            int bgOff = (offCol >>> 24) > 0 ? offCol : 0xCC1E293B;
            int bgCol = lerpArgb(bgOff, onColor, nextT);
            if (nanoTg) {
                float r = Math.min(w, h) * 0.5f;
                NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, r, bgCol, NanoVgEngine.darken(bgCol, 18), false);
                NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, r, 1.0f,
                        on ? 0x88FFFFFF : (hover ? 0xFF64748B : 0xFF334155), 0x44FFFFFF);
                NanoVgEngine.nvgFillCircle(g, x + 9f, y + h * 0.5f, 3.2f,
                        (knobCol >>> 24) > 0 ? knobCol : (on ? 0xFFFFFFFF : 0xFF94A3B8), 0xFFE2E8F0);
            } else {
                int r = Math.min(w, h) / 2;
                fillRoundedRectSimple(g, x, y, w, h, r, bgCol, NanoVgEngine.darken(bgCol, 18), false);
                g.fill(x + 6, y + h / 2 - 2, x + 10, y + h / 2 + 2, (knobCol >>> 24) > 0 ? knobCol : (on ? 0xFFFFFFFF : 0xFF94A3B8));
            }
            String label = tg.label().isEmpty() ? (on ? "ON" : "OFF") : tg.label();
            byte ha = ScreenMeta.hAlign(tg) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : ScreenMeta.hAlign(tg);
            byte va = ScreenMeta.vAlign(tg) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(tg);
            drawToggleLabel(g, font, tg, label, x + 14, y, Math.max(8, w - 18), h, ha, va, on);
            return;
        }

        if (nanoTg) {
            NanoVgEngine.drawNanoToggleCard(g, x, y, w, h, on, onColor, tgStyle, hover);
        } else if (tgStyle != null) {
            renderBoxStyle(g, tgStyle, x, y, w, h, 0xB0181920, hover);
        } else {
            g.fill(x, y, x + w, y + h, hover ? 0xCC2A2B36 : 0xB0181920);
            drawRectBorder(g, x, y, w, h, 1, 0xFF45475A);
        }

        int indX = x + 5;
        int indW;
        if ("checkbox".equals(tStyle)) {
            indW = Math.min(13, Math.max(10, h - 6));
            if (nanoTg) {
                NanoVgEngine.drawNanoCheckbox(g, indX, y, h, nextT, onColor, knobCol, offCol, hover);
            } else {
                int py = y + (h - indW) / 2;
                int bg = lerpArgb((offCol >>> 24) > 0 ? offCol : 0xFF18181B, onColor, nextT);
                g.fill(indX, py, indX + indW, py + indW, bg);
                drawRectBorder(g, indX, py, indW, indW, 1, on ? NanoVgEngine.brighten(onColor, 25) : 0xFF64748B);
                if (on) {
                    int ck = (knobCol >>> 24) > 0 ? knobCol : 0xFFFFFFFF;
                    g.drawString(font, "✓", indX + Math.max(1, (indW - 6) / 2), py + Math.max(1, (indW - 8) / 2), ck, false);
                }
            }
        } else if ("led".equals(tStyle)) {
            indW = 14;
            if (nanoTg) {
                NanoVgEngine.drawNanoLed(g, indX, y, h, nextT, onColor, offCol);
            } else {
                int cy = y + h / 2;
                int c = lerpArgb((offCol >>> 24) > 0 ? offCol : 0xFF475569, onColor, nextT);
                if (on) g.fill(indX + 2, cy - 4, indX + 10, cy + 4, (onColor & 0x00FFFFFF) | 0x55000000);
                g.fill(indX + 3, cy - 3, indX + 9, cy + 3, c);
            }
        } else {
            indW = 24;
            if (nanoTg) {
                NanoVgEngine.drawNanoToggleAnimated(g, indX, y, h, nextT, onColor, knobCol, offCol, hover);
            } else {
                int swH = Math.min(12, Math.max(8, h - 4));
                int swY = y + (h - swH) / 2;
                int offTrack = (offCol >>> 24) > 0 ? offCol : 0xFF52525B;
                g.fill(indX, swY, indX + indW, swY + swH, lerpArgb(offTrack, onColor, nextT));
                int knob = Math.max(4, swH - 2);
                int kx = indX + 1 + Math.round((indW - knob - 2) * nextT);
                g.fill(kx, swY + 1, kx + knob, swY + 1 + knob, (knobCol >>> 24) > 0 ? knobCol : 0xFFFFFFFF);
            }
        }

        String label = tg.label().isEmpty() ? (on ? "ON" : "OFF") : tg.label();
        byte ha = ScreenMeta.hAlign(tg) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : ScreenMeta.hAlign(tg);
        byte va = ScreenMeta.vAlign(tg) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(tg);
        int tx = indX + indW + 6;
        drawToggleLabel(g, font, tg, label, tx, y, Math.max(8, x + w - tx - 4), h, ha, va, on);
    }

    private static void drawToggleLabel(GuiGraphics g, Font font, ToggleElement tg, String label,
                                        int tx, int y, int tw, int h, byte ha, byte va, boolean on) {
        String tgTAnim = ScreenMeta.textAnim(tg);
        String resolved = placeholders(label, null, 0, 0);
        int col = on ? 0xFFFFFFFF : 0xFFB4B4C2;
        if (!tgTAnim.isEmpty()) {
            UiAnimEngine.drawAnimatedAlignedText(g, font, ScreenMeta.fontName(tg), ScreenMeta.fontSize(tg), resolved,
                    tx, y, tw, h, ha, va, ScreenMeta.wrapWidth(tg), col, true,
                    "tg:" + ScreenMeta.elementId(tg) + ":" + tg.layout().x() + ":" + tg.layout().y(), tgTAnim,
                    effTextSpeed(tg), ScreenMeta.textAnimLoop(tg), effTextAmp(tg), effTextDelay(tg), ScreenMeta.animColor(tg));
        } else {
            NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(tg), ScreenMeta.fontSize(tg), resolved, tx, y, tw, h,
                    ha, va, ScreenMeta.wrapWidth(tg), col, true);
        }
    }

    private static String formatSliderVal(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-6) {
            return Long.toString(Math.round(v));
        }
        return String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    // ------------------------------------------------------------------ слоты

    private static ItemStack renderSlot(GuiGraphics g, Font font, SlotElement slot, int sw, int sh, int mouseX, int mouseY) {
        Layout l = slot.layout();
        int w = l.width() > 0 ? l.width() : SLOT_SIZE;
        int h = l.height() > 0 ? l.height() : w;
        int x = l.anchor().resolveX(sw, w, l.x());
        int y = l.anchor().resolveY(sh, h, l.y());

        boolean slotHover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        if (slot.frame()) {
            ScreenMeta.BoxStyle slotBs = ScreenMeta.boxStyle(slot);
            if (ScreenMeta.isNanoVg(slot)) {
                NanoVgEngine.drawNanoSlotEx(g, x, y, w, h, l.color(), slotBs, slotHover);
            } else if (slotBs != null) {
                renderBoxStyle(g, slotBs, x, y, w, h, 0xFF8B8B8B, slotHover);
            } else {
                g.fill(x, y, x + w, y + h, 0xFF373737);
                g.fill(x + 1, y + 1, x + w, y + h, 0xFFFFFFFF);
                g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF8B8B8B);
            }
        }

        ItemStack stack = ItemStack.EMPTY;
        boolean selected = false;
        switch (slot.content()) {
            case ITEM -> stack = cachedItemStack(slot.value(), Math.max(1, slot.count()));
            case HOTBAR -> {
                LocalPlayer p = Minecraft.getInstance().player;
                int index = slot.count() - 1;
                if (p != null && index >= 0 && index < 9) {
                    stack = p.getInventory().getItem(index);
                    selected = p.getInventory().selected == index;
                }
            }
            case IMAGE -> {
                ResourceLocation tex = texture(slot.value());
                if (tex != null) {
                    setTint(0xFFFFFFFF);
                    g.blit(tex, x + 1, y + 1, w - 2, h - 2, 0f, 0f, 16, 16, 16, 16);
                    resetTint();
                }
            }
            case TEXT -> {
                String s = placeholders(slot.value(), null, 0, 0);
                byte ha = ScreenMeta.hAlign(slot) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : ScreenMeta.hAlign(slot);
                byte va = ScreenMeta.vAlign(slot) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(slot);
                NanoVgEngine.drawAlignedText(g, font, ScreenMeta.fontName(slot), ScreenMeta.fontSize(slot), s, x, y, w, h,
                        ha, va, ScreenMeta.wrapWidth(slot), l.color(), true);
            }
        }

        if (!stack.isEmpty()) {
            if (inWorld3D) {
                renderItemInWorld3D(g, font, stack, x + 1f, y + 1f, Math.max(4f, w - 2f), Math.max(4f, h - 2f), true);
            } else {
                float scale = w / (float) SLOT_SIZE;
                g.pose().pushPose();
                g.pose().translate((float) x, (float) y, 0f);
                g.pose().scale(scale, scale, 1f);
                g.renderItem(stack, 1, 1);
                g.renderItemDecorations(font, stack, 1, 1);
                g.pose().popPose();
            }
        }
        if (selected) {
            int c = (l.color() >>> 24) == 0 ? (l.color() | 0xFF000000) : l.color();
            g.fill(x - 1, y - 1, x + w + 1, y + 1, c);
            g.fill(x - 1, y + h - 1, x + w + 1, y + h + 1, c);
            g.fill(x - 1, y + 1, x + 1, y + h - 1, c);
            g.fill(x + w - 1, y + 1, x + w + 1, y + h - 1, c);
        }

        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        return hover ? stack : ItemStack.EMPTY;
    }

    /**
     * Корректный 3D-рендер предмета (ItemStack) внутри мирового 3D-экрана:
     * без вылета на +150 по Z, с положительным детерминантом матрицы (правильные нормали и culling),
     * с включённым depthMask(true) для 3D-блоков/орудий и аккуратным счётчиком прямо поверх слота.
     */
    private static void renderItemInWorld3D(GuiGraphics g, Font font, ItemStack stack,
                                            float x, float y, float w, float h, boolean showDecorations) {
        Minecraft mc = Minecraft.getInstance();
        g.flush();
        var model = mc.getItemRenderer().getModel(stack, mc.level, mc.player, 0);
        boolean flat = !model.usesBlockLight();

        float itemPx = Math.min(w, h) * 0.94f;
        float worldItemSize = itemPx * Math.min(world3dScaleX, world3dScaleY);
        // Аккуратная 3D-глубина предмета (барельеф 0.015..0.06 блока): 3D-блоки объёмны, но не вылетают далеко от плоскости!
        float depthMeters = Math.max(0.014f, Math.min(0.075f, worldItemSize * 0.48f));
        float zFrontLocal = (depthMeters * 0.56f) / world3dScaleZ;

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        if (flat) {
            com.mojang.blaze3d.platform.Lighting.setupForFlatItems();
        } else {
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
        }

        var pose = g.pose();
        pose.pushPose();
        pose.translate(x + w * 0.5f, y + h * 0.5f, zFrontLocal);
        // Компенсируем родительский scale(world3dScaleX, -world3dScaleY, world3dScaleZ) -> правая система (+X, +Y вверх, +Z к зрителю)
        pose.scale(worldItemSize / world3dScaleX, -worldItemSize / world3dScaleY, depthMeters / world3dScaleZ);
        mc.getItemRenderer().render(
                stack,
                net.minecraft.world.item.ItemDisplayContext.GUI,
                false,
                pose,
                g.bufferSource(),
                net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,
                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                model);
        pose.popPose();
        g.flush();

        // Возвращаем состояние 2D-слоёв 3D-экрана
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, alphaMultiplier);

        if (showDecorations && (stack.getCount() > 1 || stack.isBarVisible())) {
            float decoZ = (depthMeters + 0.008f) / world3dScaleZ;
            pose.pushPose();
            pose.translate(0f, 0f, decoZ);
            if (stack.isBarVisible()) {
                int barW = stack.getBarWidth();
                int barCol = stack.getBarColor();
                float sx = x + w * (2f / 16f);
                float sy = y + h * (13f / 16f);
                float bw = w * (13f / 16f);
                float bh = Math.max(1f, h * (2f / 16f));
                g.fill(Math.round(sx), Math.round(sy), Math.round(sx + bw), Math.round(sy + bh), 0xFF000000);
                g.fill(Math.round(sx), Math.round(sy), Math.round(sx + w * (barW / 16f)), Math.round(sy + bh * 0.5f), barCol | 0xFF000000);
            }
            if (stack.getCount() > 1) {
                String cntStr = Integer.toString(stack.getCount());
                float txtScale = Math.max(0.55f, Math.min(1.5f, Math.min(w, h) / 16f));
                pose.pushPose();
                float tx = x + w - font.width(cntStr) * txtScale;
                float ty = y + h - 8f * txtScale;
                pose.translate(tx, ty, 0.2f);
                pose.scale(txtScale, txtScale, 1f);
                g.drawString(font, cntStr, 0, 0, mulTextAlpha(0xFFFFFFFF), true);
                pose.popPose();
            }
            pose.popPose();
        }
    }

    // ------------------------------------------------------------------ значения и плейсхолдеры

    static double number(String raw) {
        String s = raw.strip();
        if (s.isEmpty()) {
            return 0;
        }
        try {
            double d = Double.parseDouble(s);
            return Double.isFinite(d) ? d : 0;
        } catch (NumberFormatException e) {
            Double src = source(s.toLowerCase(Locale.ROOT));
            return src == null ? 0 : src;
        }
    }

    @Nullable
    static Double source(String name) {
        switch (name) {
            case "client_download_percent" -> { return ClientResources.liveDownloadPercent(); }
            case "client_reload_percent" -> { return ClientResources.liveReloadPercent(); }
            case "client_loading_percent" -> { return ClientResources.liveLoadingPercent(); }
            case "client_downloaded_files" -> { return (double) ClientResources.liveDownloadedFiles(); }
            case "client_remaining_files" -> { return (double) ClientResources.liveRemainingFiles(); }
            case "client_total_files" -> { return (double) ClientResources.liveTotalFiles(); }
            default -> {}
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return BarElement.isSource(name) ? 0.0 : null;
        }
        LocalPlayer p = mc.player;
        if (p == null) {
            if ("fps".equals(name) || "client_fps".equals(name)) {
                return (double) mc.getFps();
            }
            return BarElement.isSource(name) ? 0.0 : null;
        }
        return switch (name) {
            case "health" -> (double) p.getHealth();
            case "max_health" -> (double) p.getMaxHealth();
            case "absorption" -> (double) p.getAbsorptionAmount();
            case "food" -> (double) p.getFoodData().getFoodLevel();
            case "saturation" -> (double) p.getFoodData().getSaturationLevel();
            case "armor" -> (double) p.getArmorValue();
            case "air" -> (double) Math.max(0, p.getAirSupply());
            case "max_air" -> (double) p.getMaxAirSupply();
            case "xp" -> (double) p.experienceProgress;
            case "level" -> (double) p.experienceLevel;
            case "fps", "client_fps" -> (double) mc.getFps();
            case "ping", "client_ping" -> {
                var conn = mc.getConnection();
                var info = conn == null ? null : conn.getPlayerInfo(p.getUUID());
                yield info == null ? 0.0 : (double) info.getLatency();
            }
            case "speed", "bps" -> p.getDeltaMovement().horizontalDistance() * 20.0;
            case "compass_yaw", "yaw" -> (double) net.minecraft.util.Mth.wrapDegrees(p.getYRot());
            case "pitch" -> (double) p.getXRot();
            case "cooldown" -> {
                ItemStack held = p.getMainHandItem();
                yield held.isEmpty() ? 0.0 : (double) (p.getCooldowns().getCooldownPercent(held.getItem(), mc.getFrameTime()) * 100.0f);
            }
            case "durability" -> {
                ItemStack held = p.getMainHandItem();
                yield held.isDamageableItem() ? (double) (held.getMaxDamage() - held.getDamageValue()) : 0.0;
            }
            case "max_durability" -> {
                ItemStack held = p.getMainHandItem();
                yield held.isDamageableItem() ? (double) held.getMaxDamage() : 0.0;
            }
            case "client_x" -> p.getX();
            case "client_y" -> p.getY();
            case "client_z" -> p.getZ();
            default -> null;
        };
    }

    @Nullable
    private static String textSource(String key) {
        switch (key) {
            case "client_time" -> {
                return java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
            }
            case "client_time_sec", "client_time_seconds" -> {
                return java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
            }
            case "client_date" -> {
                return java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
            }
            case "client_datetime", "client_date_time" -> {
                return java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));
            }
            case "client_download_file" -> { return ClientResources.liveCurrentFile(); }
            case "client_download_file_name" -> { return ClientResources.liveCurrentFileName(); }
            default -> {}
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return null;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return null;
        return switch (key) {
            case "biome" -> mc.level.getBiome(p.blockPosition()).unwrapKey()
                    .map(k -> k.location().getPath()).orElse("unknown");
            case "time_hhmm" -> {
                long dayTicks = (mc.level.getDayTime() + 6000L) % 24000L;
                if (dayTicks < 0) dayTicks += 24000L;
                int hours = (int) (dayTicks / 1000L);
                int mins = (int) ((dayTicks % 1000L) * 60L / 1000L);
                yield String.format(Locale.ROOT, "%02d:%02d", hours, mins);
            }
            case "compass_dir" -> {
                float yaw = net.minecraft.util.Mth.wrapDegrees(p.getYRot());
                String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
                int idx = Math.floorMod(Math.round((yaw + 22.5f) / 45.0f), 8);
                yield dirs[idx];
            }
            case "held_item" -> {
                ItemStack st = p.getMainHandItem();
                yield st.isEmpty() ? "" : st.getHoverName().getString();
            }
            default -> null;
        };
    }

    static float effTextSpeed(ScreenElement e) {
        return Math.max(0.1f, Math.min(5.0f, ScreenMeta.textAnimSpeed(e) * ScreenMeta.animSpeed(e)));
    }

    static float effTextAmp(ScreenElement e) {
        float ta = ScreenMeta.textAnimAmp(e);
        return ta > 0.01f ? ta : ScreenMeta.animAmp(e);
    }

    static int effTextDelay(ScreenElement e) {
        int td = ScreenMeta.textAnimDelayMs(e);
        return td >= 0 ? td : ScreenMeta.animDelayMs(e);
    }

    static float effListSpeed(ScreenElement e) {
        float ls = ScreenMeta.listAnimSpeed(e);
        return ls > 0.01f ? ls : ScreenMeta.animSpeed(e);
    }

    static float effListAmp(ScreenElement e) {
        float la = ScreenMeta.listAnimAmp(e);
        return la > 0.01f ? la : ScreenMeta.animAmp(e);
    }

    static int effListDelay(ScreenElement e) {
        int ld = ScreenMeta.listAnimDelayMs(e);
        return ld >= 0 ? ld : ScreenMeta.animDelayMs(e);
    }

    public static String placeholders(String text, @Nullable BarElement bar, double value, double max) {
        if (text == null || text.indexOf('%') < 0) {
            return text == null ? "" : text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        int n = text.length();
        int i = 0;
        while (i < n) {
            int p = text.indexOf('%', i);
            if (p < 0) {
                sb.append(text, i, n);
                break;
            }
            sb.append(text, i, p);
            if (p + 1 < n && text.charAt(p + 1) == '%') {
                sb.append('%');
                i = p + 2;
                continue;
            }
            int end = text.indexOf('%', p + 1);
            if (end <= p + 1) {
                sb.append('%');
                i = p + 1;
                continue;
            }
            String rawKey = text.substring(p + 1, end).strip();
            // Мгновенные клиентские привязки клавиш/мыши (%keybind:id%, %keybind_short:id%, %keybind_code:id%, %key:id%)
            String keybindVal = ClientKeybinds.tryResolvePlaceholder(rawKey);
            if (keybindVal != null) {
                sb.append(keybindVal);
                i = end + 1;
                continue;
            }
            boolean validKey = !rawKey.isEmpty();
            StringBuilder normKey = new StringBuilder(rawKey.length());
            for (int k = 0; k < rawKey.length(); k++) {
                char c = Character.toLowerCase(rawKey.charAt(k));
                if ((c >= 'a' && c <= 'z') || c == '_') {
                    normKey.append(c);
                } else if (c == ' ' || c == '-') {
                    normKey.append('_');
                } else {
                    validKey = false;
                    break;
                }
            }
            String key = normKey.toString();
            if (!validKey) {
                sb.append('%');
                i = p + 1;
                continue;
            }
            String replacement = null;
            if (bar != null && key.equals("value")) {
                replacement = formatNumber(value);
            } else if (bar != null && key.equals("max")) {
                replacement = formatNumber(max);
            } else if (bar != null && key.equals("percent")) {
                replacement = formatNumber(max > 0 ? Math.round(Math.max(0, Math.min(1, value / max)) * 100) : 0);
            } else {
                String ts = textSource(key);
                if (ts != null) {
                    replacement = ts;
                } else {
                    Double src = source(key);
                    if (src != null) {
                        replacement = formatNumber(src);
                    }
                }
            }
            if (replacement != null) {
                sb.append(replacement);
                i = end + 1;
            } else {
                sb.append('%');
                i = p + 1;
            }
        }
        return sb.toString();
    }

    static String formatNumber(double d) {
        double r = Math.round(d * 10) / 10.0;
        if (r == Math.rint(r)) {
            return Long.toString((long) r);
        }
        return String.format(Locale.ROOT, "%.1f", r);
    }

    // ------------------------------------------------------------------ продвинутый список (ListElement)

    private static int listHeaderHeight(ListElement list) {
        String headerText = ScreenMeta.rawAction(list.header());
        if (headerText.isEmpty()) return 0;
        return Math.max(ListElement.ROW, list.rowHeight());
    }

    private static boolean isTextureIcon(String icon) {
        return icon.endsWith(".png") || icon.contains("/textures/") || icon.startsWith("textures/");
    }

    private static int itemHeightOf(ListElement list, ListElement.Row row, int availViewH) {
        if (list.horizontal()) {
            return row.customHeight() > 0 ? row.customHeight() : availViewH;
        }
        if (row.customHeight() > 0) {
            return Math.max(4, row.customHeight());
        }
        if (row.kind() == ListElement.RowKind.SEPARATOR) {
            return row.text().isEmpty() ? 7 : Math.max(12, list.rowHeight());
        }
        if (row.kind() == ListElement.RowKind.EMPTY) {
            return Math.max(4, list.rowHeight() / 2);
        }
        return Math.max(10, list.rowHeight());
    }

    private static int itemWidthOf(Font font, ListElement list, ListElement.Row row, int listW) {
        if (!list.horizontal()) {
            return row.customWidth() > 0 ? Math.min(listW, Math.max(16, row.customWidth())) : listW;
        }
        if (row.customWidth() > 0) {
            return Math.max(8, row.customWidth());
        }
        if (row.kind() == ListElement.RowKind.SEPARATOR) {
            return row.text().isEmpty() ? 9 : Math.max(24, font.width(codes(row.text())) + 12);
        }
        if (row.kind() == ListElement.RowKind.EMPTY) {
            return 16;
        }
        float sc = Math.max(0.5f, list.rowScale());
        int w = Math.round(font.width(codes(row.text())) * sc) + 12;
        if (!row.head().isEmpty() || !row.icon().isEmpty()) w += 16;
        if (!row.badge().isEmpty()) w += font.width(codes(row.badge())) + 10;
        if (!row.rightText().isEmpty()) w += Math.round(font.width(codes(row.rightText())) * sc) + 8;
        if (!row.buttonLabel().isEmpty()) w += font.width(codes(row.buttonLabel())) + 12;
        if (row.barProgress() >= 0f) w += 36;
        return Math.max(36, w);
    }

    private static int listTotalSpan(Font font, ListElement list, int listW, int availViewH) {
        int n = list.rows().size();
        if (n == 0) return 0;
        int gap = Math.max(0, list.spacing());
        int sum = 0;
        for (int i = 0; i < n; i++) {
            ListElement.Row r = list.rows().get(i);
            sum += list.horizontal() ? itemWidthOf(font, list, r, listW) : itemHeightOf(list, r, availViewH);
            if (i + 1 < n) sum += gap;
        }
        return sum;
    }

    private static int alignedRowX(int boxX, int boxW, int rw, byte align) {
        if (rw >= boxW) return boxX;
        return switch (align) {
            case ListElement.ALIGN_CENTER -> boxX + (boxW - rw) / 2;
            case ListElement.ALIGN_RIGHT -> boxX + boxW - rw;
            default -> boxX;
        };
    }

    private static ItemStack renderList(GuiGraphics g, Font font, ListElement list,
                                        int sw, int sh, int mouseX, int mouseY, int scroll) {
        Box box = listBox(list, sw, sh);
        boolean listDisabled = ScreenMeta.isDisabled(list);
        String headerText = ScreenMeta.rawAction(list.header());
        int headerH = listHeaderHeight(list);
        int viewY = box.y + headerH;
        int viewH = Math.max(0, box.h - headerH);

        // 1. Фон и рамка списка
        boolean nanoList = ScreenMeta.isNanoVg(list);
        ScreenMeta.BoxStyle customStyle = ScreenMeta.boxStyle(list);
        if (nanoList) {
            boolean transparentBg = customStyle != null
                    ? (customStyle.bg() != 0 && (customStyle.bg() >>> 24) == 0)
                    : ((list.bgColor() >>> 24) == 0);
            int bg = transparentBg ? 0
                    : ((customStyle != null && (customStyle.bg() >>> 24) != 0) ? customStyle.bg()
                    : (list.bgColor() != ListElement.DEFAULT_BG ? list.bgColor() : 0xD80D1526));
            int grad = transparentBg ? 0
                    : (customStyle != null ? customStyle.grad()
                    : (list.bgColor() != ListElement.DEFAULT_BG ? 0 : 0xD8090E1A));
            boolean transparentBorder;
            int brd;
            if (customStyle != null && (customStyle.borderW() == 0 || customStyle.border() != 0)) {
                transparentBorder = customStyle.borderW() == 0 || (customStyle.border() >>> 24) == 0;
                brd = transparentBorder ? 0 : (listDisabled ? 0xFF2B2D35 : customStyle.border());
            } else if ((list.borderColor() >>> 24) == 0) {
                transparentBorder = true;
                brd = 0;
            } else if (list.borderColor() == ListElement.DEFAULT_BORDER) {
                transparentBorder = false;
                brd = listDisabled ? 0xFF2B2D35 : 0x8838BDF8;
            } else {
                transparentBorder = false;
                brd = listDisabled ? 0xFF2B2D35 : list.borderColor();
            }
            int bw = transparentBorder ? 0 : (customStyle != null ? customStyle.borderW() : 1);
            int rad = (customStyle != null && customStyle.radius() > 0) ? customStyle.radius() : 7;
            boolean drawShadow = !transparentBg && (customStyle == null || customStyle.shadow());
            NanoVgEngine.drawNanoBox(g, box.x, box.y, box.w, box.h,
                    mulAlpha(bg), mulAlpha(grad), mulAlpha(brd),
                    customStyle != null && customStyle.horiz(),
                    bw, rad, drawShadow, !transparentBg && customStyle != null && customStyle.blur());
        } else if (customStyle != null) {
            renderBoxStyle(g, customStyle, box.x, box.y, box.w, box.h, list.bgColor(), false);
        } else {
            if ((list.bgColor() >>> 24) != 0) {
                g.fill(box.x, box.y, box.x + box.w, box.y + box.h, list.bgColor());
            }
            if ((list.borderColor() >>> 24) != 0) {
                int bc = listDisabled ? 0xFF2B2D35 : list.borderColor();
                g.fill(box.x, box.y, box.x + box.w, box.y + 1, bc);
                g.fill(box.x, box.y + box.h - 1, box.x + box.w, box.y + box.h, bc);
                g.fill(box.x, box.y, box.x + 1, box.y + box.h, bc);
                g.fill(box.x + box.w - 1, box.y, box.x + box.w, box.y + box.h, bc);
            }
        }

        String listFont = ScreenMeta.fontName(list);

        // 2. Заголовок с выравниванием
        if (headerH > 0) {
            if (nanoList) {
                NanoVgEngine.nvgFillRoundedSolid(g, box.x + 2f, box.y + 2f, Math.max(4f, box.w - 4f), Math.max(4f, headerH - 2f), 5f, 0x441E293B);
                g.fill(box.x + 4, box.y + headerH - 1, box.x + box.w - 4, box.y + headerH, 0x55475569);
            } else {
                g.fill(box.x + 1, box.y + 1, box.x + box.w - 1, box.y + headerH, 0x44000000);
                g.fill(box.x + 1, box.y + headerH - 1, box.x + box.w - 1, box.y + headerH, 0x6645475A);
            }
            String hdr = codes(placeholders(headerText, null, 0, 0));
            byte ha = ScreenMeta.hAlign(list);
            if (ha == ScreenMeta.ALIGN_AUTO) {
                ha = switch (list.align()) {
                    case ListElement.ALIGN_CENTER -> ScreenMeta.ALIGN_CENTER;
                    case ListElement.ALIGN_RIGHT -> ScreenMeta.ALIGN_RIGHT;
                    default -> ScreenMeta.ALIGN_LEFT;
                };
            }
            byte va = ScreenMeta.vAlign(list) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(list);
            NanoVgEngine.drawAlignedText(g, font, listFont, ScreenMeta.fontSize(list), hdr, box.x + 5, box.y, Math.max(10, box.w - 10), headerH,
                    ha, va, ScreenMeta.wrapWidth(list), listDisabled ? 0xFF8A8F9E : 0xFFFFD700, false);
        }

        ItemStack hoveredInlineStack = ItemStack.EMPTY;
        int maxScroll = listMaxScroll(font, list, sw, sh);
        boolean hasScrollbar = maxScroll > 0 && !list.horizontal() && ScreenMeta.hasListScrollbar(list);
        int innerW = hasScrollbar ? Math.max(12, box.w - 6) : box.w;

        org.joml.Matrix4f mat = g.pose().last().pose();
        boolean can2dListScissor = mat.m11() > 0f && Math.abs(mat.m20()) < 1e-4f && Math.abs(mat.m21()) < 1e-4f;
        if (can2dListScissor) {
            int sx1 = Math.round(mat.m00() * (box.x + 1) + mat.m30());
            int sy1 = Math.round(mat.m11() * viewY + mat.m31());
            int sx2 = Math.round(mat.m00() * (box.x + box.w - 1) + mat.m30());
            int sy2 = Math.round(mat.m11() * (box.y + box.h - 1) + mat.m31());
            g.enableScissor(Math.min(sx1, sx2), Math.min(sy1, sy2), Math.max(sx1, sx2), Math.max(sy1, sy2));
        }

        // 3. Пустой список — надпись emptyText
        if (list.rows().isEmpty()) {
            if (!list.emptyText().isEmpty()) {
                String emp = codes(placeholders(list.emptyText(), null, 0, 0));
                int listFs = ScreenMeta.fontSize(list);
                int ex = box.x + (box.w - NanoVgEngine.measureWidth(font, listFont, listFs, emp)) / 2;
                int ey = viewY + (viewH - NanoVgEngine.lineHeight(font, listFont, listFs)) / 2;
                NanoVgEngine.drawTextLine(g, font, listFont, listFs, emp, ex, ey, 0xFF8A96AA, false);
            }
        } else {
            int[] colWidths = parseColWidths(list.columnWidths());
            int gap = Math.max(0, list.spacing());
            int cursor = -scroll;
            int customAnimCol = ScreenMeta.animColor(list);
            int accentCol = customAnimCol != 0
                    ? (((customAnimCol >>> 24) == 0) ? (0xFF000000 | customAnimCol) : customAnimCol)
                    : ((list.layout().color() == 0 || list.layout().color() == 0xFFFFFFFF)
                        ? 0xFF38BDF8 : list.layout().color());
            float customAnimAlphaMul = (customAnimCol != 0 && ((customAnimCol >>> 24) & 0xFF) > 0)
                    ? (((customAnimCol >>> 24) & 0xFF) / 255f) : 1.0f;
            String listAnim = ScreenMeta.listAnim(list);
            float listSpd = effListSpeed(list);
            float listAmp = effListAmp(list);
            int listDly = effListDelay(list);
            boolean hasListAnim = !listAnim.isEmpty();
            long nowMs = System.currentTimeMillis();
            long nowNs = System.nanoTime();
            UiAnimEngine.ListGlideState glideSt = null;
            int hoveredRowIdx = -1;
            float rowDt = 0.016f;

            if (hasListAnim) {
                int scanCursor = -scroll;
                float tX = 0f, tY = 0f, tW = 0f, tH = 0f;
                for (int i = 0; i < list.rows().size(); i++) {
                    ListElement.Row row = list.rows().get(i);
                    int rw = itemWidthOf(font, list, row, innerW);
                    int rh = itemHeightOf(list, row, viewH);
                    byte effAlign = row.align() == ListElement.ALIGN_INHERIT ? list.align() : row.align();
                    int rx = list.horizontal() ? (box.x + scanCursor) : alignedRowX(box.x, innerW, rw, effAlign);
                    int ry = list.horizontal() ? (viewY + (viewH - rh) / 2) : (viewY + scanCursor);
                    scanCursor += (list.horizontal() ? rw : rh) + gap;
                    if (row.kind() == ListElement.RowKind.EMPTY || row.kind() == ListElement.RowKind.SEPARATOR) continue;
                    boolean rowDis = listDisabled || row.state() == ListElement.STATE_DISABLED;
                    if (!rowDis && mouseX >= rx && mouseX < rx + rw && mouseY >= ry && mouseY < ry + rh
                            && mouseX >= box.x && mouseX < box.x + innerW && mouseY >= viewY && mouseY < box.y + box.h) {
                        hoveredRowIdx = i;
                        int padX = nanoList ? (list.horizontal() ? 1 : 3) : 0;
                        tX = rx + padX;
                        tY = ry + (nanoList ? 0.5f : 0f);
                        tW = Math.max(4, rw - padX * 2);
                        tH = Math.max(2f, rh - (nanoList ? 1f : 0f));
                        break;
                    }
                }
                String listKey = "lst:" + ScreenMeta.elementId(list) + ":" + box.x + ":" + box.y;
                glideSt = UiAnimEngine.updateListGlide(listKey, hoveredRowIdx, tX, tY, tW, tH, listSpd, nowMs, nowNs);
                rowDt = 0.016f;
                if (glideSt.alpha > 0.01f) {
                    int fillA = Math.min(255, Math.round(glideSt.alpha * customAnimAlphaMul * Math.min(1.6f, listAmp) * (nanoList ? 68f : 56f)));
                    int strokeA = Math.min(255, Math.round(glideSt.alpha * customAnimAlphaMul * Math.min(1.4f, listAmp) * 190f));
                    int rgb = accentCol & 0x00FFFFFF;
                    float rr = Math.min(4.5f, glideSt.curH * 0.35f);
                    if (nanoList) {
                        NanoVgEngine.nvgFillRoundedGradient(g, glideSt.curX, glideSt.curY, glideSt.curW, glideSt.curH, rr,
                                (fillA << 24) | rgb, ((fillA / 2) << 24) | rgb, true);
                        NanoVgEngine.nvgStrokeRoundedRect(g, glideSt.curX, glideSt.curY, glideSt.curW, glideSt.curH, rr, 1.0f,
                                (strokeA << 24) | rgb, ((strokeA / 2) << 24) | 0xFFFFFF);
                    } else {
                        int gx = Math.round(glideSt.curX), gy = Math.round(glideSt.curY);
                        int gw = Math.round(glideSt.curW), gh = Math.round(glideSt.curH);
                        g.fill(gx, gy, gx + gw, gy + gh, (fillA << 24) | rgb);
                        int bCol = (strokeA << 24) | rgb;
                        g.fill(gx, gy, gx + gw, gy + 1, bCol);
                        g.fill(gx, gy + gh - 1, gx + gw, gy + gh, bCol);
                    }
                    if ("accent_bar".equals(listAnim) || "wave".equals(listAnim) || "neon_rail".equals(listAnim)) {
                        int barA = Math.min(255, Math.round(glideSt.alpha * customAnimAlphaMul * 255f));
                        int barRgb = "neon_rail".equals(listAnim) && customAnimCol == 0
                                ? (java.awt.Color.HSBtoRGB(((nowMs % 2400L) / 2400f), 0.9f, 1.0f) & 0x00FFFFFF)
                                : rgb;
                        int barCol = (barA << 24) | barRgb;
                        float barThick = Math.max(1.5f, Math.min(6f, ("neon_rail".equals(listAnim) ? 3.4f : 2.8f) * listAmp));
                        if (list.horizontal()) {
                            if (nanoList) {
                                NanoVgEngine.nvgFillRoundedSolid(g, glideSt.curX + 2f, glideSt.curY + glideSt.curH - barThick,
                                        Math.max(4f, glideSt.curW - 4f), barThick, barThick * 0.5f, barCol);
                            } else {
                                int gx = Math.round(glideSt.curX), gy = Math.round(glideSt.curY);
                                int gw = Math.round(glideSt.curW), gh = Math.round(glideSt.curH);
                                g.fill(gx, gy + gh - Math.max(1, Math.round(barThick)), gx + gw, gy + gh, barCol);
                            }
                        } else {
                            if (nanoList) {
                                NanoVgEngine.nvgFillRoundedSolid(g, glideSt.curX + 1f, glideSt.curY + 2f,
                                        barThick, Math.max(4f, glideSt.curH - 4f), barThick * 0.5f, barCol);
                            } else {
                                int gx = Math.round(glideSt.curX), gy = Math.round(glideSt.curY);
                                int gh = Math.round(glideSt.curH);
                                g.fill(gx, gy + 1, gx + Math.max(2, Math.round(barThick)), gy + gh - 1, barCol);
                            }
                        }
                    }
                    if ("aurora_hover".equals(listAnim)) {
                        float ph = ((nowMs % 2600L) / 2600f);
                        int a1 = Math.min(255, Math.round(glideSt.alpha * 110f * customAnimAlphaMul));
                        int c1 = (a1 << 24) | (java.awt.Color.HSBtoRGB(ph, 0.85f, 1.0f) & 0x00FFFFFF);
                        int c2 = (a1 << 24) | (java.awt.Color.HSBtoRGB((ph + 0.25f) % 1f, 0.85f, 1.0f) & 0x00FFFFFF);
                        if (nanoList) {
                            NanoVgEngine.nvgFillRoundedGradient(g, glideSt.curX, glideSt.curY, glideSt.curW, glideSt.curH, rr, c1, c2, true);
                        } else {
                            g.fill(Math.round(glideSt.curX), Math.round(glideSt.curY),
                                    Math.round(glideSt.curX + glideSt.curW), Math.round(glideSt.curY + glideSt.curH), c1);
                        }
                    } else if ("bracket_focus".equals(listAnim)) {
                        int ba = Math.min(255, Math.round(glideSt.alpha * 240f * customAnimAlphaMul));
                        int bc = (ba << 24) | rgb;
                        int gx = Math.round(glideSt.curX), gy = Math.round(glideSt.curY);
                        int gw = Math.round(glideSt.curW), gh = Math.round(glideSt.curH);
                        int bl = Math.max(4, Math.min(10, gh / 2));
                        g.fill(gx, gy, gx + bl, gy + 1, bc);
                        g.fill(gx, gy, gx + 1, gy + bl, bc);
                        g.fill(gx + gw - bl, gy, gx + gw, gy + 1, bc);
                        g.fill(gx + gw - 1, gy, gx + gw, gy + bl, bc);
                        g.fill(gx, gy + gh - 1, gx + bl, gy + gh, bc);
                        g.fill(gx, gy + gh - bl, gx + 1, gy + gh, bc);
                        g.fill(gx + gw - bl, gy + gh - 1, gx + gw, gy + gh, bc);
                        g.fill(gx + gw - 1, gy + gh - bl, gx + gw, gy + gh, bc);
                    } else if ("ripple_row".equals(listAnim)) {
                        float dur = Math.max(180f, 520f / listSpd);
                        float rp = Math.min(1f, Math.max(0f, (nowMs - glideSt.rowEnterMs) / dur));
                        if (rp < 1f) {
                            int ra = Math.min(220, Math.round((1f - rp) * 140f * glideSt.alpha * customAnimAlphaMul));
                            float rwNow = glideSt.curW * (0.15f + 0.85f * rp);
                            float rxNow = glideSt.curX + (glideSt.curW - rwNow) * 0.5f;
                            if (nanoList) {
                                NanoVgEngine.nvgFillRoundedSolid(g, rxNow, glideSt.curY, rwNow, glideSt.curH, rr, (ra << 24) | rgb);
                            } else {
                                g.fill(Math.round(rxNow), Math.round(glideSt.curY),
                                        Math.round(rxNow + rwNow), Math.round(glideSt.curY + glideSt.curH), (ra << 24) | rgb);
                            }
                        }
                    }
                    if ("shimmer".equals(listAnim)) {
                        float dur = Math.max(120f, 480f / listSpd);
                        float sp = (nowMs - glideSt.rowEnterMs) / dur;
                        if (sp >= 0f && sp <= 1f) {
                            int shRgb = customAnimCol != 0 ? (customAnimCol & 0x00FFFFFF) : 0xFFFFFF;
                            UiAnimEngine.drawShimmerSweep(g, Math.round(glideSt.curX), Math.round(glideSt.curY),
                                    Math.round(glideSt.curW), Math.round(glideSt.curH), sp,
                                    glideSt.alpha * customAnimAlphaMul * Math.min(1.5f, listAmp), shRgb);
                        }
                    } else if ("scanline".equals(listAnim)) {
                        long per = Math.max(200L, Math.round(1100.0 / listSpd));
                        float sp = ((nowMs - glideSt.rowEnterMs) % per) / (float) per;
                        UiAnimEngine.drawScanline(g, Math.round(glideSt.curX), Math.round(glideSt.curY),
                                Math.round(glideSt.curW), Math.round(glideSt.curH), sp, accentCol,
                                glideSt.alpha * customAnimAlphaMul * Math.min(1.5f, listAmp));
                    }
                }
            }

            String listKeyBase = "lst:" + ScreenMeta.elementId(list) + ":" + box.x + ":" + box.y;
            long listElapsedMs = glideSt != null ? Math.max(0L, nowMs - glideSt.listOpenMs) : 99999L;

            for (int i = 0; i < list.rows().size(); i++) {
                ListElement.Row row = list.rows().get(i);
                int rw = itemWidthOf(font, list, row, innerW);
                int rh = itemHeightOf(list, row, viewH);
                byte effAlign = row.align() == ListElement.ALIGN_INHERIT ? list.align() : row.align();

                int rx = list.horizontal() ? (box.x + cursor) : alignedRowX(box.x, innerW, rw, effAlign);
                int ry = list.horizontal() ? (viewY + (viewH - rh) / 2) : (viewY + cursor);
                cursor += (list.horizontal() ? rw : rh) + gap;

                if (list.horizontal() ? (rx + rw < box.x || rx > box.x + box.w) : (ry + rh < viewY || ry > box.y + box.h)) {
                    continue;
                }

                if (row.kind() == ListElement.RowKind.EMPTY) {
                    continue;
                }

                if (row.kind() == ListElement.RowKind.SEPARATOR) {
                    renderSeparatorRow(g, font, list, row, rx, ry, rw, rh, effAlign);
                    continue;
                }

                // Каскадное появление строк списка (cascade / stagger_pop / slide_left_reveal / flip_in / type_reveal)
                boolean rowCascadePushed = false;
                if ("cascade".equals(listAnim) || "stagger_pop".equals(listAnim)
                        || "slide_left_reveal".equals(listAnim) || "flip_in".equals(listAnim) || "type_reveal".equals(listAnim)) {
                    long rowDelay = listDly + Math.round((i * 48.0) / listSpd);
                    float rowDur = Math.max(50f, 260f / listSpd);
                    float p = Math.max(0f, Math.min(1f, (listElapsedMs - rowDelay) / rowDur));
                    if (p <= 0.01f) {
                        continue;
                    }
                    if (p < 0.995f) {
                        float e = UiAnimEngine.applyEase(p, "stagger_pop".equals(listAnim) ? "spring"
                                : ("elastic_glide".equals(listAnim) ? "elastic" : "ease_out"));
                        rowCascadePushed = true;
                        g.pose().pushPose();
                        if ("stagger_pop".equals(listAnim)) {
                            float rcx = rx + rw * 0.5f, rcy = ry + rh * 0.5f;
                            float drop = Math.min(0.65f, 0.22f * listAmp);
                            float scR = (1f - drop) + drop * e;
                            g.pose().translate(rcx, rcy, 0f);
                            g.pose().scale(scR, scR, 1f);
                            g.pose().translate(-rcx, -rcy, 0f);
                        } else if ("flip_in".equals(listAnim)) {
                            float rcx = rx + rw * 0.5f, rcy = ry + rh * 0.5f;
                            g.pose().translate(rcx, rcy, 0f);
                            g.pose().scale(1f, Math.max(0.05f, e), 1f);
                            g.pose().translate(-rcx, -rcy, 0f);
                        } else if ("slide_left_reveal".equals(listAnim)) {
                            g.pose().translate((1f - e) * 26f * listAmp, 0f, 0f);
                        } else if ("type_reveal".equals(listAnim)) {
                            g.pose().translate(0f, (1f - e) * 6f * listAmp, 0f);
                            g.pose().scale(Math.max(0.05f, e), 1f, 1f);
                        } else {
                            g.pose().translate((1f - e) * -14f * listAmp, (1f - e) * 4f * listAmp, 0f);
                        }
                    }
                }

                boolean rowDisabled = listDisabled || row.state() == ListElement.STATE_DISABLED;
                boolean rowActive = row.state() == ListElement.STATE_ACTIVE;
                boolean rowHovered = !rowDisabled
                        && mouseX >= rx && mouseX < rx + rw && mouseY >= ry && mouseY < ry + rh
                        && mouseX >= box.x && mouseX < box.x + innerW && mouseY >= viewY && mouseY < box.y + box.h;

                com.scriptcraft.screen.ListRowStyle rowStyle = com.scriptcraft.screen.ListRowStyle.fromPacked(row.action());
                float customRad = rowStyle.rowRadius() >= 0 ? rowStyle.rowRadius() : Math.min(4.5f, rh * 0.35f);

                // Фон строки (кастомный bg/grad/border/radius/accent/hover, активный или статичный hover)
                if (nanoList) {
                    int padX = list.horizontal() ? 1 : 3;
                    int crx = rx + padX;
                    int crw = Math.max(4, rw - padX * 2);
                    float crh = Math.max(2f, rh - 1f);
                    if (row.rowColor() != 0 && rowStyle.rowGrad() != 0) {
                        NanoVgEngine.nvgFillRoundedGradient(g, crx, ry + 0.5f, crw, crh, customRad,
                                row.rowColor(), rowStyle.rowGrad(), true);
                    } else if (row.rowColor() != 0) {
                        NanoVgEngine.nvgFillRoundedSolid(g, crx, ry + 0.5f, crw, crh, customRad, row.rowColor());
                    } else if (rowStyle.rowGrad() != 0) {
                        NanoVgEngine.nvgFillRoundedGradient(g, crx, ry + 0.5f, crw, crh, customRad,
                                0x331E293B, rowStyle.rowGrad(), true);
                    } else if (!rowDisabled && !hasListAnim) {
                        NanoVgEngine.nvgFillRoundedSolid(g, crx, ry + 0.5f, crw, crh, customRad, 0x241E293B);
                    }
                    if (rowStyle.rowBorder() != 0) {
                        NanoVgEngine.nvgStrokeRoundedRect(g, crx, ry + 0.5f, crw, crh, customRad, 1.0f,
                                rowStyle.rowBorder(), rowStyle.rowBorder());
                    }
                    if (rowStyle.rowAccent() != 0) {
                        NanoVgEngine.nvgFillRoundedSolid(g, crx + 1f, ry + 2f, 2.5f, Math.max(3f, crh - 3f), 1.2f,
                                (rowStyle.rowAccent() >>> 24) == 0 ? (0xFF000000 | rowStyle.rowAccent()) : rowStyle.rowAccent());
                    }
                    if (rowActive) {
                        NanoVgEngine.nvgFillRoundedGradient(g, crx, ry + 0.5f, crw, crh, customRad,
                                (accentCol & 0x00FFFFFF) | 0x48000000, (accentCol & 0x00FFFFFF) | 0x20000000, true);
                        NanoVgEngine.nvgStrokeRoundedRect(g, crx, ry + 0.5f, crw, crh, customRad, 1.0f,
                                (accentCol & 0x00FFFFFF) | 0xBB000000, (accentCol & 0x00FFFFFF) | 0x55000000);
                    } else if (rowHovered && rowStyle.rowHoverColor() != 0) {
                        NanoVgEngine.nvgFillRoundedSolid(g, crx, ry + 0.5f, crw, crh, customRad, rowStyle.rowHoverColor());
                    } else if (!hasListAnim && list.select() && rowHovered) {
                        NanoVgEngine.nvgFillRoundedSolid(g, crx, ry + 0.5f, crw, crh, customRad, 0x2EFFFFFF);
                        NanoVgEngine.nvgStrokeRoundedRect(g, crx, ry + 0.5f, crw, crh, customRad, 1.0f, 0x66FFFFFF, 0x22FFFFFF);
                    }
                } else {
                    if (row.rowColor() != 0 && rowStyle.rowGrad() != 0) {
                        g.fillGradient(rx, ry, rx + rw, ry + rh, row.rowColor(), rowStyle.rowGrad());
                    } else if (row.rowColor() != 0) {
                        g.fill(rx, ry, rx + rw, ry + rh, row.rowColor());
                    } else if (rowStyle.rowGrad() != 0) {
                        g.fillGradient(rx, ry, rx + rw, ry + rh, 0x331E293B, rowStyle.rowGrad());
                    }
                    if (rowStyle.rowBorder() != 0) {
                        int rb = rowStyle.rowBorder();
                        g.fill(rx, ry, rx + rw, ry + 1, rb);
                        g.fill(rx, ry + rh - 1, rx + rw, ry + rh, rb);
                        g.fill(rx, ry, rx + 1, ry + rh, rb);
                        g.fill(rx + rw - 1, ry, rx + rw, ry + rh, rb);
                    }
                    if (rowStyle.rowAccent() != 0) {
                        int ra = (rowStyle.rowAccent() >>> 24) == 0 ? (0xFF000000 | rowStyle.rowAccent()) : rowStyle.rowAccent();
                        g.fill(rx + 1, ry + 1, rx + 3, ry + rh - 1, ra);
                    }
                    if (rowActive) {
                        g.fill(rx, ry, rx + rw, ry + rh, (accentCol & 0x00FFFFFF) | 0x38000000);
                        if (list.horizontal()) {
                            g.fill(rx, ry + rh - 2, rx + rw, ry + rh, accentCol | 0xFF000000);
                        } else {
                            g.fill(rx, ry + 1, rx + 2, ry + rh - 1, accentCol | 0xFF000000);
                        }
                    } else if (rowHovered && rowStyle.rowHoverColor() != 0) {
                        g.fill(rx, ry, rx + rw, ry + rh, rowStyle.rowHoverColor());
                    } else if (!hasListAnim && list.select() && rowHovered) {
                        g.fill(rx, ry, rx + rw, ry + rh, 0x33FFFFFF);
                    }
                }

                int rowShiftX = 0;
                boolean rowPop = false;
                if (hasListAnim && glideSt != null && !list.horizontal()) {
                    float targetShift = 0f;
                    if ("accent_bar".equals(listAnim) || "neon_rail".equals(listAnim)) {
                        targetShift = (i == hoveredRowIdx) ? (4.5f * listAmp) : 0f;
                    } else if ("wave".equals(listAnim) || "magnetic_row".equals(listAnim)) {
                        float mainOff = "magnetic_row".equals(listAnim) ? 7.0f : 5.5f;
                        targetShift = (i == hoveredRowIdx) ? (mainOff * listAmp) : (hoveredRowIdx >= 0 && Math.abs(i - hoveredRowIdx) == 1 ? (2.4f * listAmp) : 0f);
                    } else if ("slide_indent".equals(listAnim) || "elastic_glide".equals(listAnim)) {
                        targetShift = (i == hoveredRowIdx) ? (9.0f * listAmp) : 0f;
                    }
                    if ("glow_row".equals(listAnim) && i == hoveredRowIdx) {
                        int gRgb = accentCol & 0x00FFFFFF;
                        int gAlpha = Math.min(255, Math.round(0xAA * customAnimAlphaMul * Math.min(1.4f, listAmp)));
                        int gCol = (Math.min(255, Math.round(0x55 * customAnimAlphaMul * Math.min(1.4f, listAmp))) << 24) | gRgb;
                        if (nanoList) {
                            NanoVgEngine.nvgStrokeRoundedRect(g, rx - 1f, ry, rw + 2f, Math.max(2f, rh),
                                    customRad, 1.4f * Math.max(0.7f, Math.min(2f, listAmp)), gCol, (gAlpha << 24) | gRgb);
                        } else {
                            g.fill(rx - 1, ry, rx + rw + 1, ry + 1, (gAlpha << 24) | gRgb);
                            g.fill(rx - 1, ry + rh - 1, rx + rw + 1, ry + rh, (gAlpha << 24) | gRgb);
                        }
                    }
                    if (targetShift != 0f || glideSt.rowOffsets.containsKey(i)) {
                        rowShiftX = Math.round(UiAnimEngine.stepRowOffset(glideSt, i, targetShift, rowDt, listSpd));
                    }
                    if (("pop".equals(listAnim) || "depth_lift".equals(listAnim)) && i == hoveredRowIdx) {
                        rowPop = true;
                        g.pose().pushPose();
                        float rcx = rx + rw * 0.5f;
                        float rcy = ry + rh * 0.5f;
                        float popSc = 1.0f + ("depth_lift".equals(listAnim) ? 0.038f : 0.025f) * listAmp;
                        float liftY = "depth_lift".equals(listAnim) ? (-1.5f * listAmp) : 0f;
                        g.pose().translate(rcx, rcy + liftY, 0f);
                        g.pose().scale(popSc, popSc, 1f);
                        g.pose().translate(-rcx, -rcy, 0f);
                    }
                }

                ItemStack rowStack = renderRichRowContent(g, font, list, row, rowStyle, listKeyBase + ":r" + i,
                        rx + rowShiftX, ry, Math.max(8, rw - rowShiftX), rh,
                        effAlign, rowDisabled, colWidths, mouseX, mouseY);
                if (rowPop) {
                    g.pose().popPose();
                }
                if (rowCascadePushed) {
                    g.pose().popPose();
                }
                if (!rowStack.isEmpty()) {
                    hoveredInlineStack = rowStack;
                }
            }
        }
        if (can2dListScissor) {
            g.disableScissor();
        }

        // Полупрозрачная вуаль неактивного списка
        if (listDisabled) {
            g.fill(box.x + 1, box.y + 1, box.x + box.w - 1, box.y + box.h - 1, 0x48090B10);
        }

        // 4. Скроллбар (вертикальный или горизонтальный)
        if (maxScroll > 0 && ScreenMeta.hasListScrollbar(list)) {
            if (!list.horizontal()) {
                int trackX = box.x + box.w - 5;
                int trackY = viewY + 2;
                int trackH = Math.max(8, viewH - 4);
                int contentH = viewH + maxScroll;
                int thumbH = Math.max(12, Math.min(trackH, Math.round((float) trackH * trackH / Math.max(1, contentH))));
                int thumbY = trackY + Math.round(((float) Math.max(0, Math.min(maxScroll, scroll)) / maxScroll) * (trackH - thumbH));
                boolean hoverBar = mouseX >= trackX - 2 && mouseX <= box.x + box.w && mouseY >= trackY && mouseY <= trackY + trackH;
                if (nanoList) {
                    NanoVgEngine.nvgFillRoundedSolid(g, trackX, trackY, 3f, trackH, 1.5f, 0x66070B14);
                    NanoVgEngine.nvgFillRoundedSolid(g, trackX, thumbY, 3f, thumbH, 1.5f, hoverBar ? 0xFF38BDF8 : 0xCC94A3B8);
                } else {
                    g.fill(trackX + 1, trackY, trackX + 4, trackY + trackH, 0x66000000);
                    g.fill(trackX + 1, thumbY, trackX + 4, thumbY + thumbH, hoverBar ? 0xFF60A5FA : 0xFFB0BAC9);
                }
            } else {
                int trackX = box.x + 2;
                int trackY = box.y + box.h - 5;
                int trackW = Math.max(8, box.w - 4);
                int contentW = box.w + maxScroll;
                int thumbW = Math.max(12, Math.min(trackW, Math.round((float) trackW * trackW / Math.max(1, contentW))));
                int thumbX = trackX + Math.round(((float) Math.max(0, Math.min(maxScroll, scroll)) / maxScroll) * (trackW - thumbW));
                if (nanoList) {
                    NanoVgEngine.nvgFillRoundedSolid(g, trackX, trackY, trackW, 3f, 1.5f, 0x66070B14);
                    NanoVgEngine.nvgFillRoundedSolid(g, thumbX, trackY, thumbW, 3f, 1.5f, 0xCC94A3B8);
                } else {
                    g.fill(trackX, trackY + 1, trackX + trackW, trackY + 4, 0x66000000);
                    g.fill(thumbX, trackY + 1, thumbX + thumbW, trackY + 4, 0xFFB0BAC9);
                }
            }
        }
        return hoveredInlineStack;
    }

    private static void renderSeparatorRow(GuiGraphics g, Font font, ListElement list, ListElement.Row row,
                                           int rx, int ry, int rw, int rh, byte align) {
        int lineCol = row.rowColor() != 0 ? row.rowColor() : 0x884B5563;
        if (list.horizontal()) {
            int cx = rx + rw / 2;
            g.fill(cx, ry + 2, cx + 1, ry + rh - 2, lineCol);
            return;
        }
        int midY = ry + rh / 2;
        if (row.text().isEmpty()) {
            g.fill(rx + 4, midY, rx + rw - 4, midY + 1, lineCol);
            return;
        }
        String lbl = codes(placeholders(row.text(), null, 0, 0));
        String sepFont = ScreenMeta.fontNameOfPacked(row.action());
        if (sepFont.isEmpty()) sepFont = ScreenMeta.fontName(list);
        int sepFontSize = ScreenMeta.fontSizeOfPacked(row.action());
        if (sepFontSize <= 0) sepFontSize = ScreenMeta.fontSize(list);
        int lw = NanoVgEngine.measureWidth(font, sepFont, sepFontSize, lbl);
        int lh = NanoVgEngine.lineHeight(font, sepFont, sepFontSize);
        int ty = ry + (rh - lh) / 2;
        if (align == ListElement.ALIGN_LEFT) {
            NanoVgEngine.drawTextLine(g, font, sepFont, sepFontSize, lbl, rx + 5, ty, 0xFF94A3B8, false);
            int lx = rx + 9 + lw;
            if (lx < rx + rw - 4) g.fill(lx, midY, rx + rw - 4, midY + 1, lineCol);
        } else if (align == ListElement.ALIGN_RIGHT) {
            int tx = rx + rw - lw - 5;
            if (rx + 4 < tx - 4) g.fill(rx + 4, midY, tx - 4, midY + 1, lineCol);
            NanoVgEngine.drawTextLine(g, font, sepFont, sepFontSize, lbl, tx, ty, 0xFF94A3B8, false);
        } else {
            int tx = rx + (rw - lw) / 2;
            if (rx + 4 < tx - 4) g.fill(rx + 4, midY, tx - 4, midY + 1, lineCol);
            if (tx + lw + 4 < rx + rw - 4) g.fill(tx + lw + 4, midY, rx + rw - 4, midY + 1, lineCol);
            NanoVgEngine.drawTextLine(g, font, sepFont, sepFontSize, lbl, tx, ty, 0xFF94A3B8, false);
        }
    }

    private static ItemStack renderRichRowContent(GuiGraphics g, Font font, ListElement list, ListElement.Row row,
                                                  com.scriptcraft.screen.ListRowStyle rowStyle, String rowAnimKey,
                                                  int rx, int ry, int rw, int rh, byte align, boolean disabled,
                                                  int[] colWidths, int mouseX, int mouseY) {
        ItemStack hoveredStack = ItemStack.EMPTY;
        boolean nano = ScreenMeta.isNanoVg(list);
        String rowFont = ScreenMeta.fontNameOfPacked(row.action());
        String listFont = rowFont.isEmpty() ? ScreenMeta.fontName(list) : rowFont;
        int rowFontSize = ScreenMeta.fontSizeOfPacked(row.action());
        int listFontSize = rowFontSize > 0 ? rowFontSize : ScreenMeta.fontSize(list);
        int leftX = rx + (nano ? 6 : 4) + (rowStyle.rowAccent() != 0 ? 3 : 0);
        int rightX = rx + rw - (nano ? 6 : 4);
        float sc = Math.max(0.5f, Math.min(3.0f, list.rowScale()));
        int textColor = disabled ? 0xFF7A8191
                : ((list.layout().color() == 0) ? 0xFFFFFFFF : list.layout().color());

        String baseRowTAnim = !rowStyle.textAnim().isEmpty() ? rowStyle.textAnim() : ScreenMeta.textAnim(list);
        float baseRowTSpd = (rowStyle.textSpeed() > 0f ? rowStyle.textSpeed() : ScreenMeta.textAnimSpeed(list)) * ScreenMeta.animSpeed(list);
        boolean baseRowTLoop = rowStyle.textLoop() || ScreenMeta.textAnimLoop(list);
        float listAmp = effTextAmp(list);
        int listTDly = effTextDelay(list);
        int listACol = ScreenMeta.animColor(list);

        // 1. Справа: вложенная мини-кнопка (buttonLabel)
        if (!row.buttonLabel().isEmpty()) {
            String bl = codes(placeholders(row.buttonLabel(), null, 0, 0));
            int btnW = NanoVgEngine.measureWidth(font, listFont, listFontSize, bl) + 8;
            int btnH = Math.min(rh - 2, Math.max(11, NanoVgEngine.lineHeight(font, listFont, listFontSize) + 3));
            int btnX = rightX - btnW;
            int btnY = ry + (rh - btnH) / 2;
            boolean btnHot = !disabled && mouseX >= btnX && mouseX < btnX + btnW && mouseY >= btnY && mouseY < btnY + btnH;
            if (nano) {
                NanoVgEngine.drawNanoButton(g, btnX, btnY, btnW, btnH, 0xFF2563EB, null, btnHot, disabled);
            } else {
                g.fill(btnX, btnY, btnX + btnW, btnY + btnH, disabled ? 0x8820242E : (btnHot ? 0xFF2563EB : 0xCC1E293B));
                int bBorder = disabled ? 0xFF3F4452 : (btnHot ? 0xFF60A5FA : 0xFF475569);
                g.fill(btnX, btnY, btnX + btnW, btnY + 1, bBorder);
                g.fill(btnX, btnY + btnH - 1, btnX + btnW, btnY + btnH, bBorder);
                g.fill(btnX, btnY, btnX + 1, btnY + btnH, bBorder);
                g.fill(btnX + btnW - 1, btnY, btnX + btnW, btnY + btnH, bBorder);
            }
            NanoVgEngine.drawTextLine(g, font, listFont, listFontSize, bl, btnX + 4, btnY + (btnH - NanoVgEngine.lineHeight(font, listFont, listFontSize)) / 2 + 1,
                    disabled ? 0xFF888E9E : 0xFFFFFFFF, false);
            rightX = btnX - 4;
        }

        // 2. Справа: дополнительный текст / цена (rightText) + опциональный визуальный бокс rightBox
        if (!row.rightText().isEmpty() && rightX > leftX + 16) {
            String rt = codes(placeholders(row.rightText(), null, 0, 0));
            var rBox = rowStyle.rightBox();
            int rPad = rBox.enabled() ? rBox.effectivePadX() : 0;
            int rtw = Math.round(NanoVgEngine.measureWidth(font, listFont, listFontSize, rt) * sc);
            int totalW = rtw + rPad * 2;
            int rBoxX = rightX - totalW;
            if (rBox.enabled()) {
                drawRowCellBox(g, nano, rBox, rBoxX, ry, totalW, rh, disabled);
            }
            int rCol = disabled ? 0xFF7A8191 : (rBox.textColor() != 0 ? (0xFF000000 | (rBox.textColor() & 0x00FFFFFF)) : 0xFFE2E8F0);
            String rAnim = !rBox.textAnim().isEmpty() ? rBox.textAnim() : baseRowTAnim;
            drawScaledRowString(g, font, listFont, listFontSize, rt, rBoxX + rPad, ry, rh, sc, rCol,
                    rowAnimKey + ":R", rAnim, baseRowTSpd, baseRowTLoop, listAmp, listTDly, listACol);
            rightX = rBoxX - 5;
        }

        // 3. Справа: встроенная мини-полоса прогресса (barProgress 0..1)
        if (row.barProgress() >= 0f && rightX > leftX + 34) {
            int barW = Math.min(44, Math.max(22, rw / 4));
            int barH = Math.min(6, Math.max(4, rh - 6));
            int barX = rightX - barW;
            int barY = ry + (rh - barH) / 2;
            int bc = disabled ? 0xFF525B6E : (row.barColor() | 0xFF000000);
            if (nano) {
                NanoVgEngine.drawNanoBar(g, barX, barY, barW, barH, 0xCC070B14, bc,
                        Math.max(0f, Math.min(1f, row.barProgress())), 0.0, true, false);
            } else {
                g.fill(barX, barY, barX + barW, barY + barH, 0xAA0B0F17);
                int fillW = Math.round(barW * Math.max(0f, Math.min(1f, row.barProgress())));
                if (fillW > 0) {
                    g.fill(barX, barY, barX + fillW, barY + barH, bc);
                }
            }
            rightX = barX - 5;
        }

        // 4. Слева: 2D-голова скина игрока (head)
        if (!row.head().isEmpty()) {
            int hs = Math.min(rh - 2, Math.max(10, Math.min(20, rh - 3)));
            int hy = ry + (rh - hs) / 2;
            GuiEntityRenderer.renderHead2D(g, row.head(), leftX, hy, hs, true);
            leftX += hs + 4;
        }

        // 5. Слева: иконка предмета или текстуры (icon)
        if (!row.icon().isEmpty()) {
            int isz = Math.min(rh - 2, Math.max(10, Math.min(20, rh - 2)));
            int iy = ry + (rh - isz) / 2;
            if (isTextureIcon(row.icon())) {
                ResourceLocation tex = texture(row.icon());
                if (tex != null) {
                    setTint(disabled ? 0x88FFFFFF : 0xFFFFFFFF);
                    g.blit(tex, leftX, iy, isz, isz, 0f, 0f, isz, isz, isz, isz);
                    resetTint();
                }
            } else {
                ItemStack stack = cachedItemStack(row.icon(), Math.max(1, row.iconCount()));
                if (!stack.isEmpty()) {
                    if (inWorld3D) {
                        renderItemInWorld3D(g, font, stack, leftX, iy, isz, isz, row.iconCount() > 1);
                    } else {
                        float itemSc = isz / 16f;
                        g.pose().pushPose();
                        g.pose().translate(leftX, iy, 0f);
                        g.pose().scale(itemSc, itemSc, 1f);
                        g.renderItem(stack, 0, 0);
                        if (row.iconCount() > 1) {
                            g.renderItemDecorations(font, stack, 0, 0);
                        }
                        g.pose().popPose();
                    }
                    if (mouseX >= leftX && mouseX < leftX + isz && mouseY >= iy && mouseY < iy + isz) {
                        hoveredStack = stack;
                    }
                }
            }
            leftX += isz + 4;
        }

        // 5.5. Подготовка центральной колонки (midText + midBox), если она задана
        String midText = rowStyle.midText().isEmpty() ? "" : codes(placeholders(rowStyle.midText(), null, 0, 0));
        int midBoxX = -1, midBoxW = 0, midPad = 0;
        String midClipped = "";
        int leftLimitX = rightX;
        if (!midText.isEmpty() && rightX > leftX + 24) {
            var mBox = rowStyle.midBox();
            midPad = mBox.enabled() ? mBox.effectivePadX() : 0;
            int maxMidW = Math.max(16, (rightX - leftX) / 2);
            int rawMidW = Math.round(NanoVgEngine.measureWidth(font, listFont, listFontSize, midText) * sc);
            int maxTextW = Math.max(8, maxMidW - midPad * 2);
            midClipped = rawMidW > maxTextW
                    ? font.plainSubstrByWidth(midText, Math.max(6, (int) (maxTextW / sc)))
                    : midText;
            int drawnMidW = Math.round(NanoVgEngine.measureWidth(font, listFont, listFontSize, midClipped) * sc);
            midBoxW = drawnMidW + midPad * 2;
            int idealMidX = rx + (rw - midBoxW) / 2;
            midBoxX = Math.max(leftX + 4, Math.min(rightX - midBoxW - 4, idealMidX));
            leftLimitX = Math.max(leftX + 8, midBoxX - 4);
        }

        // 6. Основной текст слева (либо таблица колонок через || / |) + опциональный leftBox + бейдж
        String main = codes(placeholders(row.text(), null, 0, 0));
        if (colWidths.length > 0 && (main.contains("||") || main.contains("|"))) {
            String[] cells = main.contains("||") ? main.split("\\|\\|", -1) : main.split("\\|", -1);
            int cx = leftX;
            for (int c = 0; c < cells.length && cx < leftLimitX; c++) {
                int cw = c < colWidths.length ? colWidths[c] : Math.max(24, (leftLimitX - cx) / Math.max(1, cells.length - c));
                String cell = font.plainSubstrByWidth(cells[c].strip(), Math.max(8, (int) ((cw - 3) / sc)));
                drawScaledRowString(g, font, listFont, listFontSize, cell, cx, ry, rh, sc, textColor,
                        rowAnimKey + ":C" + c, baseRowTAnim, baseRowTSpd, baseRowTLoop, listAmp, listTDly, listACol);
                cx += cw;
            }
            leftX = cx;
        } else {
            var lBox = rowStyle.leftBox();
            int lPad = lBox.enabled() ? lBox.effectivePadX() : 0;
            int badgeTotalW = 0;
            String bTxt = "";
            if (!row.badge().isEmpty()) {
                bTxt = codes(placeholders(row.badge(), null, 0, 0));
                badgeTotalW = NanoVgEngine.measureWidth(font, listFont, listFontSize, bTxt) + 8;
            }
            int availW = Math.max(8, leftLimitX - leftX - badgeTotalW - lPad * 2);
            int textPxW = Math.round(NanoVgEngine.measureWidth(font, listFont, listFontSize, main) * sc);
            String clipped = textPxW > availW
                    ? font.plainSubstrByWidth(main, Math.max(6, (int) (availW / sc)))
                    : main;
            int drawnW = Math.round(NanoVgEngine.measureWidth(font, listFont, listFontSize, clipped) * sc);
            int boxTotalW = drawnW + lPad * 2;
            int groupW = boxTotalW + badgeTotalW;
            int tx = switch (align) {
                case ListElement.ALIGN_CENTER -> leftX + Math.max(0, (leftLimitX - leftX - groupW) / 2);
                case ListElement.ALIGN_RIGHT -> Math.max(leftX, leftLimitX - groupW);
                default -> leftX;
            };
            if (lBox.enabled() && !clipped.isEmpty()) {
                drawRowCellBox(g, nano, lBox, tx, ry, boxTotalW, rh, disabled);
            }
            int lCol = disabled ? 0xFF7A8191 : (lBox.textColor() != 0 ? (0xFF000000 | (lBox.textColor() & 0x00FFFFFF)) : textColor);
            String lAnim = !lBox.textAnim().isEmpty() ? lBox.textAnim() : baseRowTAnim;
            drawScaledRowString(g, font, listFont, listFontSize, clipped, tx + lPad, ry, rh, sc, lCol,
                    rowAnimKey + ":L", lAnim, baseRowTSpd, baseRowTLoop, listAmp, listTDly, listACol);
            if (badgeTotalW > 0 && tx + boxTotalW + 3 + badgeTotalW - 3 <= leftLimitX + 2) {
                int bx = tx + boxTotalW + 4;
                int bh = Math.min(rh - 2, NanoVgEngine.lineHeight(font, listFont, listFontSize) + 2);
                int by = ry + (rh - bh) / 2;
                int bCol = disabled ? 0xFF475569 : (row.badgeColor() == 0 ? 0xFFF59E0B : row.badgeColor());
                if (nano) {
                    NanoVgEngine.nvgFillRoundedSolid(g, bx, by, badgeTotalW - 4, bh, bh * 0.5f, (bCol & 0x00FFFFFF) | 0x48000000);
                    NanoVgEngine.nvgStrokeRoundedRect(g, bx, by, badgeTotalW - 4, bh, bh * 0.5f, 1.0f,
                            (bCol & 0x00FFFFFF) | 0xCC000000, (bCol & 0x00FFFFFF) | 0x88000000);
                } else {
                    g.fill(bx, by, bx + badgeTotalW - 4, by + bh, (bCol & 0x00FFFFFF) | 0x44000000);
                    g.fill(bx, by, bx + badgeTotalW - 4, by + 1, (bCol & 0x00FFFFFF) | 0xCC000000);
                    g.fill(bx, by + bh - 1, bx + badgeTotalW - 4, by + bh, (bCol & 0x00FFFFFF) | 0xCC000000);
                }
                NanoVgEngine.drawTextLine(g, font, listFont, listFontSize, bTxt, bx + 2, by + (bh - NanoVgEngine.lineHeight(font, listFont, listFontSize)) / 2 + 1,
                        disabled ? 0xFF94A3B8 : ((bCol & 0x00FFFFFF) | 0xFF000000), false);
            }
        }

        // 7. Центральная колонка (midText + опциональный midBox)
        if (!midClipped.isEmpty() && midBoxX >= 0) {
            var mBox = rowStyle.midBox();
            if (mBox.enabled()) {
                drawRowCellBox(g, nano, mBox, midBoxX, ry, midBoxW, rh, disabled);
            }
            int mCol = disabled ? 0xFF7A8191 : (mBox.textColor() != 0 ? (0xFF000000 | (mBox.textColor() & 0x00FFFFFF)) : 0xFFE2E8F0);
            String mAnim = !mBox.textAnim().isEmpty() ? mBox.textAnim() : baseRowTAnim;
            drawScaledRowString(g, font, listFont, listFontSize, midClipped, midBoxX + midPad, ry, rh, sc, mCol,
                    rowAnimKey + ":M", mAnim, baseRowTSpd, baseRowTLoop, listAmp, listTDly, listACol);
        }

        // 8. Произвольные вложенные суб-виджеты строки (box, text, image, item, player, entity, bar)
        if (!rowStyle.widgets().isEmpty()) {
            ItemStack wStack = renderRowWidgets(g, font, rowStyle.widgets(), listFont, listFontSize,
                    rowAnimKey, baseRowTSpd, baseRowTLoop, listAmp, nano, disabled, rx, ry, rw, rh, mouseX, mouseY);
            if (!wStack.isEmpty()) hoveredStack = wStack;
        }
        return hoveredStack;
    }

    public static ItemStack renderRowWidgets(GuiGraphics g, Font font,
                                             List<com.scriptcraft.screen.ListRowStyle.RowWidget> widgets,
                                             String fontId, int fontSize, String rowAnimKey,
                                             float textSpeed, boolean textLoop, float listAmp,
                                             boolean nano, boolean disabled,
                                             int rx, int ry, int rw, int rh, int mouseX, int mouseY) {
        ItemStack hoveredStack = ItemStack.EMPTY;
        int wIdx = 0;
        for (var w : widgets) {
            int wx = rx + w.x();
            int wy = ry + w.y();
            int ww = Math.max(2, w.w());
            int wh = Math.max(2, w.h());
            int col = w.color();
            if (col != 0 && (col >>> 24) == 0) col |= 0xFF000000;
            int brd = w.border();
            if (brd != 0 && (brd >>> 24) == 0) brd |= 0xFF000000;
            switch (w.kind()) {
                case "box" -> {
                    int bg = disabled ? 0x441F2430 : col;
                    int b = disabled ? 0x66475569 : brd;
                    float rad = Math.min(w.radius(), Math.min(ww, wh) * 0.5f);
                    if (nano || rad > 0f) {
                        if ((bg >>> 24) > 0) NanoVgEngine.nvgFillRoundedSolid(g, wx, wy, ww, wh, rad, bg);
                        if ((b >>> 24) > 0) NanoVgEngine.nvgStrokeRoundedRect(g, wx, wy, ww, wh, rad, 1.0f, b, b);
                    } else {
                        if ((bg >>> 24) > 0) g.fill(wx, wy, wx + ww, wy + wh, bg);
                        if ((b >>> 24) > 0) {
                            g.fill(wx, wy, wx + ww, wy + 1, b);
                            g.fill(wx, wy + wh - 1, wx + ww, wy + wh, b);
                            g.fill(wx, wy, wx + 1, wy + wh, b);
                            g.fill(wx + ww - 1, wy, wx + ww, wy + wh, b);
                        }
                    }
                }
                case "text" -> {
                    String txt = codes(w.value());
                    if (!txt.isEmpty()) {
                        int tc = disabled ? 0xFF7A8191 : (col != 0 ? col : 0xFFFFFFFF);
                        float sc = Math.max(0.25f, Math.min(4.0f, w.scale() <= 0f ? 1f : w.scale()));
                        drawScaledRowString(g, font, fontId, fontSize, txt, wx, wy, wh, sc, tc,
                                rowAnimKey + ":W" + wIdx, w.textAnim(), textSpeed, textLoop, listAmp);
                    }
                }
                case "image" -> {
                    if (!w.value().isEmpty()) {
                        ResourceLocation tex = texture(w.value());
                        if (tex != null) {
                            setTint(disabled ? 0x88FFFFFF : (col != 0 ? col : 0xFFFFFFFF));
                            g.blit(tex, wx, wy, ww, wh, 0f, 0f, ww, wh, ww, wh);
                            resetTint();
                        }
                    }
                }
                case "item" -> {
                    if (!w.value().isEmpty()) {
                        ItemStack stack = cachedItemStack(w.value(), 1);
                        if (!stack.isEmpty()) {
                            int isz = Math.max(6, Math.min(ww, wh));
                            float sc = Math.max(0.4f, Math.min(3f, w.scale() <= 0f ? 1f : w.scale()));
                            if (inWorld3D) {
                                int dsz = Math.max(4, Math.round(isz * sc));
                                int ix = wx + (ww - dsz) / 2;
                                int iy = wy + (wh - dsz) / 2;
                                renderItemInWorld3D(g, font, stack, ix, iy, dsz, dsz, false);
                            } else {
                                float itemSc = (isz / 16f) * sc;
                                float drawn = 16f * itemSc;
                                float ix = wx + (ww - drawn) * 0.5f;
                                float iy = wy + (wh - drawn) * 0.5f;
                                g.pose().pushPose();
                                g.pose().translate(ix, iy, 0f);
                                g.pose().scale(itemSc, itemSc, 1f);
                                g.renderItem(stack, 0, 0);
                                g.pose().popPose();
                            }
                            if (mouseX >= wx && mouseX < wx + ww && mouseY >= wy && mouseY < wy + wh) {
                                hoveredStack = stack;
                            }
                        }
                    }
                }
                case "player", "entity" -> {
                    boolean playerMode = "player".equals(w.kind());
                    String target = w.value().isEmpty() ? (playerMode ? "%player%" : "minecraft:zombie") : w.value();
                    boolean looksLikeSkin = playerMode && (target.contains("/") || target.contains(":") || target.startsWith("http"));
                    float userScale = w.scale() <= 0.01f ? 1.0f : w.scale();
                    // В EntityElement scale() — это пиксели на блок (0 = авто-подгонка по ww/wh).
                    // У RowWidget scale() — это множитель (1.0 = по размеру виджета), поэтому переводим в пиксельный масштаб!
                    float entScale = Math.abs(userScale - 1.0f) < 0.01f
                            ? 0f
                            : Math.max(4f, Math.min(ww * 0.62f, wh * 0.42f) * userScale);
                    var entLayout = new Layout(wx, wy, ww, wh, com.scriptcraft.screen.Anchor.TOP_LEFT, 0xFFFFFFFF, 0);
                    var ent = new com.scriptcraft.screen.EntityElement(
                            entLayout, playerMode, looksLikeSkin ? "" : target, looksLikeSkin ? target : "",
                            com.scriptcraft.screen.EntityElement.ModelStyle.AUTO, true,
                            entScale, 0f, 0f, 0f, w.spinSpeed(),
                            w.lookCursor() ? com.scriptcraft.screen.EntityElement.LookMode.CURSOR : com.scriptcraft.screen.EntityElement.LookMode.NONE,
                            0, 0, false, false, false, false, false, "", "", "");
                    if (inWorld3D) {
                        GuiEntityRenderer.render(g, ent, Math.max(480, wx + ww + 64), Math.max(270, wy + wh + 64), mouseX, mouseY);
                    } else {
                        g.pose().pushPose();
                        g.pose().translate(0f, 0f, 65f);
                        GuiEntityRenderer.render(g, ent, Math.max(480, wx + ww + 64), Math.max(270, wy + wh + 64), mouseX, mouseY);
                        g.pose().popPose();
                    }
                }
                case "bar" -> {
                    float frac = parseWidgetBar(w.value());
                    int bg = disabled ? 0x88141822 : (brd != 0 ? brd : 0xCC0B1120);
                    int fc = disabled ? 0xFF525B6E : (col != 0 ? col : 0xFF38BDF8);
                    float rad = Math.min(w.radius(), Math.min(ww, wh) * 0.5f);
                    if (nano || rad > 0f) {
                        NanoVgEngine.nvgFillRoundedSolid(g, wx, wy, ww, wh, rad, bg);
                        int fw = Math.round(ww * frac);
                        if (fw > 0) NanoVgEngine.nvgFillRoundedSolid(g, wx, wy, fw, wh, rad, fc);
                    } else {
                        g.fill(wx, wy, wx + ww, wy + wh, bg);
                        int fw = Math.round(ww * frac);
                        if (fw > 0) g.fill(wx, wy, wx + fw, wy + wh, fc);
                    }
                }
            }
            wIdx++;
        }
        return hoveredStack;
    }

    private static float parseWidgetBar(String raw) {
        if (raw == null || raw.isBlank()) return 0.5f;
        String s = raw.strip().replace("%", "");
        try {
            int slash = s.indexOf('/');
            if (slash > 0) {
                double v = Double.parseDouble(s.substring(0, slash).strip());
                double m = Double.parseDouble(s.substring(slash + 1).strip());
                return m > 0 ? (float) Math.max(0.0, Math.min(1.0, v / m)) : 0f;
            }
            double v = Double.parseDouble(s);
            if (v > 1.0001) v /= 100.0;
            return (float) Math.max(0.0, Math.min(1.0, v));
        } catch (NumberFormatException ignored) {
            return 0.5f;
        }
    }

    private static void drawRowCellBox(GuiGraphics g, boolean nano, com.scriptcraft.screen.ListRowStyle.CellBox box,
                                       int x, int ry, int w, int rh, boolean disabled) {
        int bh = Math.max(8, rh - 4);
        int by = ry + (rh - bh) / 2;
        int bg = disabled ? 0x441F2430 : box.effectiveBg();
        if ((bg >>> 24) == 0 && bg != 0) bg |= 0x88000000;
        int brd = disabled ? 0x66475569 : box.effectiveBorder();
        if ((brd >>> 24) == 0 && brd != 0) brd |= 0xCC000000;
        float rad = Math.min(box.effectiveRadius(), bh * 0.5f);
        if (nano || rad > 0f) {
            if (bg != 0) {
                NanoVgEngine.nvgFillRoundedSolid(g, x, by, w, bh, rad, bg);
            }
            if (brd != 0) {
                NanoVgEngine.nvgStrokeRoundedRect(g, x, by, w, bh, rad, 1.0f, brd, brd);
            }
        } else {
            if (bg != 0) g.fill(x, by, x + w, by + bh, bg);
            if (brd != 0) {
                g.fill(x, by, x + w, by + 1, brd);
                g.fill(x, by + bh - 1, x + w, by + bh, brd);
                g.fill(x, by, x + 1, by + bh, brd);
                g.fill(x + w - 1, by, x + w, by + bh, brd);
            }
        }
    }

    private static void drawScaledRowString(GuiGraphics g, Font font, String fontId, int fontSize, String text,
                                            int x, int ry, int rh, float scale, int color,
                                            String animKey, String textAnim, float textSpeed, boolean textLoop, float amp) {
        drawScaledRowString(g, font, fontId, fontSize, text, x, ry, rh, scale, color, animKey, textAnim, textSpeed, textLoop, amp, 0, 0);
    }

    private static void drawScaledRowString(GuiGraphics g, Font font, String fontId, int fontSize, String text,
                                            int x, int ry, int rh, float scale, int color,
                                            String animKey, String textAnim, float textSpeed, boolean textLoop, float amp,
                                            int delayMs, int animColor) {
        int lh = NanoVgEngine.lineHeight(font, fontId, fontSize);
        if (Math.abs(scale - 1f) < 0.01f) {
            int ty = ry + (rh - lh) / 2 + 1;
            if (textAnim != null && !textAnim.isEmpty()) {
                UiAnimEngine.drawAnimatedTextLine(g, font, fontId, fontSize, text, x, ty, color, false,
                        animKey, textAnim, textSpeed, textLoop, amp, delayMs, animColor);
            } else {
                NanoVgEngine.drawTextLine(g, font, fontId, fontSize, text, x, ty, color, false);
            }
        } else {
            float ty = ry + (rh - lh * scale) * 0.5f;
            g.pose().pushPose();
            g.pose().translate(x, ty, 0f);
            g.pose().scale(scale, scale, 1f);
            if (textAnim != null && !textAnim.isEmpty()) {
                UiAnimEngine.drawAnimatedTextLine(g, font, fontId, fontSize, text, 0, 0, color, false,
                        animKey, textAnim, textSpeed, textLoop, amp, delayMs, animColor);
            } else {
                NanoVgEngine.drawTextLine(g, font, fontId, fontSize, text, 0, 0, color, false);
            }
            g.pose().popPose();
        }
    }

    private static int[] parseColWidths(String spec) {
        if (spec == null || spec.isBlank()) return new int[0];
        String[] parts = spec.split("[,;\\s]+");
        List<Integer> list = new ArrayList<>(parts.length);
        for (String p : parts) {
            if (p.isEmpty()) continue;
            try {
                int v = Integer.parseInt(p.strip());
                if (v > 0) list.add(v);
            } catch (NumberFormatException ignored) {
            }
        }
        int[] arr = new int[list.size()];
        for (int i = 0; i < list.size(); i++) arr[i] = list.get(i);
        return arr;
    }

    /** Возвращает новый scroll (0..maxScroll), если клик/перетаскивание попало в полосу прокрутки списка, иначе -1. */
    public static int listScrollbarDrag(Font font, ListElement list, int sw, int sh, double mouseX, double mouseY, boolean ignoreX) {
        if (!ScreenMeta.hasListScrollbar(list)) {
            return -1;
        }
        int maxScroll = listMaxScroll(font, list, sw, sh);
        if (maxScroll <= 0) {
            return -1;
        }
        Box box = listBox(list, sw, sh);
        int header = listHeaderHeight(list);
        if (list.horizontal()) {
            int trackX = box.x + 1;
            int trackY = box.y + box.h - 7;
            int trackW = Math.max(8, box.w - 2);
            if (!ignoreX && (mouseY < trackY || mouseY > box.y + box.h || mouseX < trackX || mouseX > trackX + trackW)) {
                return -1;
            }
            double norm = Math.max(0.0, Math.min(1.0, (mouseX - trackX) / Math.max(1.0, trackW)));
            return (int) Math.round(norm * maxScroll);
        }
        int trackX = box.x + box.w - 7;
        int trackY = box.y + header + 1;
        int trackH = Math.max(8, box.h - header - 2);
        if (!ignoreX && (mouseX < trackX || mouseX > box.x + box.w || mouseY < trackY || mouseY > trackY + trackH)) {
            return -1;
        }
        double norm = Math.max(0.0, Math.min(1.0, (mouseY - trackY) / Math.max(1.0, trackH)));
        return (int) Math.round(norm * maxScroll);
    }

    public record HoverTarget(String key, String sound, float volume, float pitch, String hoverAction) {
    }

    @Nullable
    public static HoverTarget resolveHoverTarget(Font font, ScreenElement e, int sw, int sh,
                                                 double mouseX, double mouseY, int listScroll, int elementIndex) {
        if (!isHovered(font, e, sw, sh, mouseX, mouseY) || ScreenMeta.isDisabled(e)) {
            return null;
        }
        String elId = ScreenMeta.elementId(e);
        String baseKey = elId.isEmpty() ? Integer.toString(elementIndex) : elId;
        if (e instanceof ListElement list) {
            RowHit hit = findListRowHit(font, list, sw, sh, mouseX, mouseY, listScroll);
            if (hit != null && hit.row.isInteractive()) {
                String rSnd = ScreenMeta.hoverSoundOfPacked(hit.row.action());
                float rVol = ScreenMeta.hoverVolumeOfPacked(hit.row.action());
                float rPit = ScreenMeta.hoverPitchOfPacked(hit.row.action());
                if (rSnd.isEmpty()) {
                    rSnd = ScreenMeta.hoverSound(list);
                    rVol = ScreenMeta.hoverVolume(list);
                    rPit = ScreenMeta.hoverPitch(list);
                }
                String rAct = ScreenMeta.hoverActionOfPacked(hit.row.action());
                if (!rSnd.isEmpty() || !rAct.isEmpty()) {
                    return new HoverTarget("list:" + baseKey + ":row:" + hit.index, rSnd, rVol, rPit, rAct);
                }
            }
            return null;
        }
        String snd = ScreenMeta.hoverSound(e);
        String hAct = ScreenMeta.hoverAction(e);
        if (snd.isEmpty() && hAct.isEmpty()) {
            return null;
        }
        return new HoverTarget("el:" + baseKey, snd, ScreenMeta.hoverVolume(e), ScreenMeta.hoverPitch(e), hAct);
    }

    /** Возвращает индекс строки ListElement под координатами (mouseX, mouseY) с учётом scroll и шапки, либо -1. */
    public static int findListRowIndex(Font font, ListElement list, int sw, int sh,
                                       double mouseX, double mouseY, int scroll) {
        RowHit hit = findListRowHit(font, list, sw, sh, mouseX, mouseY, scroll);
        return hit == null ? -1 : hit.index;
    }

    @Nullable
    private static ListElement.Row hoveredListRow(Font font, ListElement list, int sw, int sh,
                                                  double mouseX, double mouseY, int scroll) {
        RowHit hit = findListRowHit(font, list, sw, sh, mouseX, mouseY, scroll);
        return hit == null ? null : hit.row;
    }

    private record RowHit(int index, ListElement.Row row, int rx, int ry, int rw, int rh) {
    }

    @Nullable
    private static RowHit findListRowHit(Font font, ListElement list, int sw, int sh,
                                         double mouseX, double mouseY, int scroll) {
        Box box = listBox(list, sw, sh);
        if (mouseX < box.x || mouseY < box.y || mouseX >= box.x + box.w || mouseY >= box.y + box.h) {
            return null;
        }
        int header = listHeaderHeight(list);
        int viewY = box.y + header;
        int viewH = Math.max(0, box.h - header);
        if (mouseY < viewY) {
            return null;
        }
        int maxScroll = listMaxScroll(font, list, sw, sh);
        boolean hasScrollbar = maxScroll > 0 && !list.horizontal() && ScreenMeta.hasListScrollbar(list);
        int innerW = hasScrollbar ? Math.max(12, box.w - 6) : box.w;
        int gap = Math.max(0, list.spacing());
        int cursor = -scroll;
        for (int i = 0; i < list.rows().size(); i++) {
            ListElement.Row row = list.rows().get(i);
            int rw = itemWidthOf(font, list, row, innerW);
            int rh = itemHeightOf(list, row, viewH);
            byte effAlign = row.align() == ListElement.ALIGN_INHERIT ? list.align() : row.align();
            int rx = list.horizontal() ? (box.x + cursor) : alignedRowX(box.x, innerW, rw, effAlign);
            int ry = list.horizontal() ? (viewY + (viewH - rh) / 2) : (viewY + cursor);
            cursor += (list.horizontal() ? rw : rh) + gap;
            if (mouseX >= rx && mouseX < rx + rw && mouseY >= ry && mouseY < ry + rh) {
                return new RowHit(i, row, rx, ry, rw, rh);
            }
        }
        return null;
    }

    @Nullable
    private static String listAction(Font font, ListElement list, int sw, int sh, double mouseX, double mouseY, int scroll) {
        Box box = listBox(list, sw, sh);
        if (mouseX < box.x || mouseY < box.y || mouseX >= box.x + box.w || mouseY >= box.y + box.h) {
            return null;
        }
        if (ScreenMeta.isDisabled(list)) {
            return "";
        }
        RowHit hit = findListRowHit(font, list, sw, sh, mouseX, mouseY, scroll);
        if (hit == null || !hit.row.isInteractive()) {
            return "";
        }
        if (!hit.row.buttonLabel().isEmpty()) {
            String bl = codes(hit.row.buttonLabel());
            int btnW = font.width(bl) + 8;
            int btnH = Math.min(hit.rh - 2, Math.max(11, font.lineHeight + 3));
            int btnX = hit.rx + hit.rw - 4 - btnW;
            int btnY = hit.ry + (hit.rh - btnH) / 2;
            if (mouseX >= btnX && mouseX < btnX + btnW && mouseY >= btnY && mouseY < btnY + btnH) {
                return !ScreenMeta.rawAction(hit.row.buttonAction()).isEmpty()
                        ? hit.row.buttonAction()
                        : hit.row.action();
            }
        }
        return hit.row.action();
    }

    private static Box listBox(ListElement list, int sw, int sh) {
        Layout l = list.layout();
        if (ScreenMeta.isFullscreen(list)) {
            return new Box(0, 0, Math.max(1, sw), Math.max(1, sh));
        }
        int w = l.width() > 0 ? l.width() : 120;
        int h = l.height() > 0 ? l.height() : 140;
        return box(l, sw, sh, w, h);
    }

    private static Box textBounds(Font font, TextElement text, int sw, int sh) {
        if (ScreenMeta.isFullscreen(text)) {
            return new Box(0, 0, Math.max(1, sw), Math.max(1, sh));
        }
        Layout l = text.layout();
        String s = placeholders(text.text(), null, 0, 0);
        String fontId = ScreenMeta.fontName(text);
        int fontSize = ScreenMeta.fontSize(text);
        int wrapW = ScreenMeta.wrapWidth(text);
        List<String> lines = NanoVgEngine.wrapLines(font, fontId, fontSize, s, wrapW);
        int cw = 0;
        for (String ln : lines) {
            cw = Math.max(cw, NanoVgEngine.measureWidth(font, fontId, fontSize, ln));
        }
        int lh = NanoVgEngine.lineHeight(font, fontId, fontSize);
        int ch = Math.max(lh, lines.size() * (lh + 2) - 2);
        int w = l.width() > 0 ? l.width() : (wrapW > 0 ? Math.max(wrapW, cw) : cw);
        int h = l.height() > 0 ? l.height() : ch;
        return box(l, sw, sh, w, h);
    }

    private static Box box(Layout l, int sw, int sh, int w, int h) {
        return new Box(l.anchor().resolveX(sw, w, l.x()), l.anchor().resolveY(sh, h, l.y()), Math.max(1, w), Math.max(1, h));
    }

    @Nullable
    private static String hit(String action, Box box, double mouseX, double mouseY) {
        if (ScreenMeta.rawAction(action).isEmpty()) {
            return null;
        }
        if (mouseX < box.x || mouseY < box.y || mouseX >= box.x + box.w || mouseY >= box.y + box.h) {
            return null;
        }
        return action;
    }

    public static String codes(String text) {
        return text == null ? "" : text.replace('&', '\u00a7');
    }

    private record Box(int x, int y, int w, int h) {
    }

    @Nullable
    private static ResourceLocation texture(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        ResourceLocation id = TEXTURES.computeIfAbsent(raw, r -> {
            String clean = r.replace('\\', '/').strip();
            if (clean.startsWith("resources/")) {
                clean = clean.substring("resources/".length());
            }
            if (clean.startsWith("assets/")) {
                clean = clean.substring("assets/".length());
                int sl = clean.indexOf('/');
                if (sl > 0) {
                    clean = clean.substring(0, sl) + ":" + clean.substring(sl + 1);
                }
            }
            clean = clean.toLowerCase(java.util.Locale.ROOT);
            return Optional.ofNullable(ResourceLocation.tryParse(clean));
        }).orElse(null);
        if (id != null) {
            ClientResources.ensureGuiTexture(id);
        }
        return id;
    }

    public static void clearTextureCache() {
        TEXTURES.clear();
    }

    public static void clearItemCache() {
        ITEMS.clear();
    }

    /**
     * Глобальный адаптивный масштаб GUI / HUD по точкам привязки {@link Anchor}:
     * - если у игрока маленькое окно/разрешение или крупный GUI Scale и элементы (по своим anchor-отступам и размерам)
     *   не помещаются в (sw, sh) — пропорционально уменьшает масштаб от соответствующих краёв/центра Anchor;
     * - если у игрока огромный логический холст (например, GUI Scale = 1 / 4K, sw > 960 и sh > 540) — пропорционально
     *   увеличивает элементы относительно их Anchor, чтобы интерфейс не становился микроскопическим.
     */
    public static float computeResponsiveScale(@Nullable Font font, Iterable<ScreenElement> elements, int sw, int sh, boolean isHud) {
        if (sw <= 0 || sh <= 0) {
            return 1.0f;
        }
        int minBaseW = isHud ? 427 : 480;
        int minBaseH = isHud ? 240 : 270;
        int reqCenterW = 0;
        int reqCenterH = 0;
        int maxLeftSpan = 0;
        int maxRightSpan = 0;
        int maxTopSpan = 0;
        int maxBottomSpan = 0;

        if (elements != null) {
            for (ScreenElement e : elements) {
                if (e == null || ScreenMeta.isFullscreen(e)) continue;
                Layout l = e.layout();
                if (Math.abs(l.x()) > 2400 || Math.abs(l.y()) > 2400) {
                    continue;
                }
                int ew = intrinsicWidth(font, e);
                int eh = intrinsicHeight(font, e);
                int ax = l.anchor().horizontal();
                int ay = l.anchor().vertical();

                if (ax == 1) {
                    reqCenterW = Math.max(reqCenterW, ew + 2 * Math.abs(l.x()));
                } else if (ax == 0) {
                    if (l.x() + ew > 0) maxLeftSpan = Math.max(maxLeftSpan, l.x() + ew);
                } else {
                    if (ew - l.x() > 0) maxRightSpan = Math.max(maxRightSpan, ew - l.x());
                }

                if (ay == 1) {
                    reqCenterH = Math.max(reqCenterH, eh + 2 * Math.abs(l.y()));
                } else if (ay == 0) {
                    if (l.y() + eh > 0) maxTopSpan = Math.max(maxTopSpan, l.y() + eh);
                } else {
                    if (eh - l.y() > 0) maxBottomSpan = Math.max(maxBottomSpan, eh - l.y());
                }
            }
        }

        int needW = Math.max(minBaseW, Math.max(reqCenterW, maxLeftSpan + maxRightSpan));
        int needH = Math.max(minBaseH, Math.max(reqCenterH, maxTopSpan + maxBottomSpan));

        float scale = 1.0f;
        if (sw < needW || sh < needH) {
            scale = Math.min((float) sw / (float) needW, (float) sh / (float) needH);
        } else if (sw > 960 && sh > 540) {
            float refW = Math.max(960f, (float) needW);
            float refH = Math.max(540f, (float) needH);
            scale = Math.min((float) sw / refW, (float) sh / refH);
        }

        scale = Math.max(0.25f, Math.min(3.0f, scale));
        if (Math.abs(scale - 1.0f) < 0.015f) {
            return 1.0f;
        }
        return scale;
    }

    private static int intrinsicWidth(@Nullable Font font, ScreenElement e) {
        Layout l = e.layout();
        if (l.width() > 0) return l.width();
        if (e instanceof TextElement t) {
            int ww = ScreenMeta.wrapWidth(t);
            if (ww > 0) return ww;
            if (font != null) {
                return Math.min(260, NanoVgEngine.measureWidth(font, ScreenMeta.fontName(t), ScreenMeta.fontSize(t), placeholders(t.text(), null, 0, 0)));
            }
            return 60;
        }
        if (e instanceof com.scriptcraft.screen.ButtonElement) return 100;
        if (e instanceof com.scriptcraft.screen.InputElement) return com.scriptcraft.screen.InputElement.DEFAULT_WIDTH;
        if (e instanceof com.scriptcraft.screen.SliderElement) return com.scriptcraft.screen.SliderElement.DEFAULT_WIDTH;
        if (e instanceof com.scriptcraft.screen.ToggleElement) return com.scriptcraft.screen.ToggleElement.DEFAULT_WIDTH;
        if (e instanceof BarElement) return 80;
        if (e instanceof SlotElement) return SLOT_SIZE;
        if (e instanceof EntityElement) return EntityElement.DEFAULT_WIDTH;
        if (e instanceof CameraElement) return CameraElement.DEFAULT_WIDTH;
        if (e instanceof ListElement) return 120;
        return 16;
    }

    private static int intrinsicHeight(@Nullable Font font, ScreenElement e) {
        Layout l = e.layout();
        if (l.height() > 0) return l.height();
        if (e instanceof TextElement t) {
            return font != null ? NanoVgEngine.lineHeight(font, ScreenMeta.fontName(t), ScreenMeta.fontSize(t)) : 9;
        }
        if (e instanceof com.scriptcraft.screen.ButtonElement) return 20;
        if (e instanceof com.scriptcraft.screen.InputElement) return com.scriptcraft.screen.InputElement.DEFAULT_HEIGHT;
        if (e instanceof com.scriptcraft.screen.SliderElement) return com.scriptcraft.screen.SliderElement.DEFAULT_HEIGHT;
        if (e instanceof com.scriptcraft.screen.ToggleElement) return com.scriptcraft.screen.ToggleElement.DEFAULT_HEIGHT;
        if (e instanceof BarElement) return 8;
        if (e instanceof SlotElement) return SLOT_SIZE;
        if (e instanceof EntityElement) return EntityElement.DEFAULT_HEIGHT;
        if (e instanceof CameraElement) return CameraElement.DEFAULT_HEIGHT;
        if (e instanceof ListElement) return 140;
        return 16;
    }

    @Nullable
    private static Item item(String id) {
        return ITEMS.computeIfAbsent(id, ItemResolver::resolve).orElse(null);
    }
}
