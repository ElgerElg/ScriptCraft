package com.scriptcraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.function.IntConsumer;

/**
 * Единый интерактивный вертикальный скроллбар для всех панелей, списков и модальных окон Studio (v1.4.6).
 * Поддерживает клик по треку (мгновенный переход), захват и плавное перетаскивание ползунка ЛКМ,
 * подсветку при наведении/перетаскивании и увеличенную зону захвата для удобства.
 */
@OnlyIn(Dist.CLIENT)
public final class StudioScrollBar {
    public int trackX = -10000;
    public int trackY = 0;
    public int trackH = 0;
    public int barW = 4;
    public int thumbY = 0;
    public int thumbH = 0;
    public int maxScroll = 0;
    public boolean dragging = false;
    private int grabOffset = 0;

    public void reset() {
        trackX = -10000;
        maxScroll = 0;
        dragging = false;
    }

    public void draw(GuiGraphics g, int x, int y, int h, int scroll, int maxScroll, int viewH, int mx, int my) {
        draw(g, x, y, 4, h, scroll, maxScroll, viewH, mx, my);
    }

    public void draw(GuiGraphics g, int x, int y, int width, int h, int scroll, int maxScroll, int viewH, int mx, int my) {
        this.maxScroll = Math.max(0, maxScroll);
        if (this.maxScroll <= 0 || h <= 10) {
            this.trackX = -10000;
            this.dragging = false;
            return;
        }
        this.trackX = x;
        this.trackY = y;
        this.trackH = h;
        this.barW = Math.max(3, width);
        int clamped = Math.max(0, Math.min(this.maxScroll, scroll));
        int total = Math.max(1, Math.max(1, viewH) + this.maxScroll);
        this.thumbH = Math.max(14, Math.min(h - 2, (h * Math.max(1, viewH)) / total));
        int travel = Math.max(1, h - this.thumbH);
        this.thumbY = y + Math.round((clamped / (float) this.maxScroll) * travel);

        boolean hot = dragging || hitTrack(mx, my);
        int drawW = hot ? this.barW + 1 : this.barW;
        int drawX = hot ? x - 1 : x;
        NanoVgEngine.nvgFillRoundedSolid(g, drawX, y, drawW, h, drawW * 0.5f, hot ? 0x66090D16 : 0x44090D16);
        int thumbCol = dragging ? 0xFFF0B85B : (hot ? 0xFF60C5FF : 0xAA38BDF8);
        NanoVgEngine.nvgFillRoundedSolid(g, drawX, this.thumbY, drawW, this.thumbH, drawW * 0.5f, thumbCol);
    }

    public boolean hitTrack(int mx, int my) {
        if (maxScroll <= 0 || trackX < -5000) return false;
        return mx >= trackX - 4 && mx <= trackX + barW + 4 && my >= trackY - 2 && my <= trackY + trackH + 2;
    }

    public boolean mouseClicked(int mx, int my, int button, int curScroll, IntConsumer applyScroll) {
        if (button != 0 || !hitTrack(mx, my)) return false;
        dragging = true;
        if (my >= thumbY && my <= thumbY + thumbH) {
            grabOffset = my - thumbY;
        } else {
            grabOffset = thumbH / 2;
            applyFromMouse(my, applyScroll);
        }
        return true;
    }

    public boolean mouseDragged(int my, IntConsumer applyScroll) {
        if (!dragging) return false;
        applyFromMouse(my, applyScroll);
        return true;
    }

    public boolean mouseReleased() {
        if (!dragging) return false;
        dragging = false;
        return true;
    }

    private void applyFromMouse(int my, IntConsumer applyScroll) {
        if (maxScroll <= 0) return;
        int travel = Math.max(1, trackH - thumbH);
        float norm = (my - grabOffset - trackY) / (float) travel;
        norm = Math.max(0f, Math.min(1f, norm));
        int next = Math.round(norm * maxScroll);
        applyScroll.accept(Math.max(0, Math.min(maxScroll, next)));
    }
}
