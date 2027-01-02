package com.scriptcraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Чёткие масштабируемые векторные иконки Studio на базе NanoVG (без мелких пиксельных Unicode-символов).
 * Все методы рисуют иконку с центром в {@code (cx, cy)} и габаритом {@code size}.
 */
@OnlyIn(Dist.CLIENT)
public final class StudioIcons {
    private StudioIcons() {
    }

    /** Лупа поиска (Explorer Quick Open, тулбар Find). */
    public static void drawSearch(GuiGraphics g, float cx, float cy, float size, int col) {
        float r = size * 0.28f;
        float lx = cx - size * 0.11f;
        float ly = cy - size * 0.11f;
        float sw = Math.max(1.25f, size * 0.13f);
        NanoVgEngine.nvgStrokeArc(g, lx, ly, r, 0f, 360f, sw, col);
        float d = r * 0.72f;
        NanoVgEngine.nvgLine(g, lx + d, ly + d, cx + size * 0.39f, cy + size * 0.39f, sw * 1.15f, col);
    }

    /** Круговая стрелка перезагрузки по часовой (кнопка «Этот скрипт», обновить). */
    public static void drawReload(GuiGraphics g, float cx, float cy, float size, int col) {
        float r = size * 0.34f;
        float sw = Math.max(1.3f, size * 0.14f);
        // Дуга от 35° до 315° (проход через низ, лево, верх к правому верхнему углу)
        NanoVgEngine.nvgStrokeArc(g, cx, cy, r, 35f, 322f, sw, col);
        // Острый наконечник стрелки у ~322° (правый верх)
        double a = Math.toRadians(322.0);
        float tipX = cx + (float) Math.cos(a) * r;
        float tipY = cy + (float) Math.sin(a) * r;
        float head = size * 0.25f;
        NanoVgEngine.nvgFillTriangle(g,
                tipX + head * 0.55f, tipY + head * 0.50f,
                tipX - head * 0.85f, tipY + head * 0.10f,
                tipX + head * 0.25f, tipY - head * 0.85f,
                col);
    }

    /** Круговая стрелка отката / восстановления против часовой (Trash Restore, Reset Camera). */
    public static void drawRestore(GuiGraphics g, float cx, float cy, float size, int col) {
        float r = size * 0.34f;
        float sw = Math.max(1.25f, size * 0.13f);
        NanoVgEngine.nvgStrokeArc(g, cx, cy, r, -142f, 145f, sw, col);
        double a = Math.toRadians(-142.0);
        float tipX = cx + (float) Math.cos(a) * r;
        float tipY = cy + (float) Math.sin(a) * r;
        float head = size * 0.25f;
        NanoVgEngine.nvgFillTriangle(g,
                tipX - head * 0.55f, tipY + head * 0.50f,
                tipX + head * 0.85f, tipY + head * 0.10f,
                tipX - head * 0.25f, tipY - head * 0.85f,
                col);
    }

    /** Изогнутая стрелка Отмена (Undo, Ctrl+Z). */
    public static void drawUndo(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.3f, size * 0.135f);
        float left = cx - size * 0.36f;
        float topY = cy - size * 0.12f;
        float rightX = cx + size * 0.10f;
        NanoVgEngine.nvgLine(g, left + size * 0.14f, topY, rightX, topY, sw, col);
        NanoVgEngine.nvgStrokeArc(g, rightX, cy + size * 0.12f, size * 0.24f, -90f, 90f, sw, col);
        NanoVgEngine.nvgLine(g, rightX, cy + size * 0.36f, cx - size * 0.12f, cy + size * 0.36f, sw, col);
        float h = size * 0.24f;
        NanoVgEngine.nvgFillTriangle(g,
                left - h * 0.2f, topY,
                left + h * 0.95f, topY - h * 0.85f,
                left + h * 0.95f, topY + h * 0.85f,
                col);
    }

    /** Изогнутая стрелка Повтор (Redo, Ctrl+Y). */
    public static void drawRedo(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.3f, size * 0.135f);
        float right = cx + size * 0.36f;
        float topY = cy - size * 0.12f;
        float leftX = cx - size * 0.10f;
        NanoVgEngine.nvgLine(g, leftX, topY, right - size * 0.14f, topY, sw, col);
        NanoVgEngine.nvgStrokeArc(g, leftX, cy + size * 0.12f, size * 0.24f, 90f, 270f, sw, col);
        NanoVgEngine.nvgLine(g, leftX, cy + size * 0.36f, cx + size * 0.12f, cy + size * 0.36f, sw, col);
        float h = size * 0.24f;
        NanoVgEngine.nvgFillTriangle(g,
                right + h * 0.2f, topY,
                right - h * 0.95f, topY - h * 0.85f,
                right - h * 0.95f, topY + h * 0.85f,
                col);
    }

    /** Сетка 2×2 (режим плиток Проводника). */
    public static void drawGrid(GuiGraphics g, float cx, float cy, float size, int col) {
        float cell = size * 0.34f;
        float gap = size * 0.14f;
        float x0 = cx - cell - gap * 0.5f;
        float y0 = cy - cell - gap * 0.5f;
        NanoVgEngine.nvgFillRoundedSolid(g, x0, y0, cell, cell, 1.0f, col);
        NanoVgEngine.nvgFillRoundedSolid(g, x0 + cell + gap, y0, cell, cell, 1.0f, col);
        NanoVgEngine.nvgFillRoundedSolid(g, x0, y0 + cell + gap, cell, cell, 1.0f, col);
        NanoVgEngine.nvgFillRoundedSolid(g, x0 + cell + gap, y0 + cell + gap, cell, cell, 1.0f, col);
    }

    /** Список из 3 строк (режим дерева Проводника). */
    public static void drawList(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.25f, size * 0.13f);
        float x0 = cx - size * 0.36f;
        float x1 = cx + size * 0.38f;
        float step = size * 0.28f;
        for (int i = -1; i <= 1; i++) {
            float y = cy + i * step;
            NanoVgEngine.nvgLine(g, x0, y, x1, y, sw, col);
        }
    }

    /** Двойная стрелка сворачивания/разворачивания сайдбара (« / »). */
    public static void drawChevrons(GuiGraphics g, float cx, float cy, float size, boolean right, int col) {
        float sw = Math.max(1.15f, size * 0.13f);
        float h = size * 0.28f;
        float w = size * 0.20f;
        float dir = right ? 1f : -1f;
        for (int i = 0; i < 2; i++) {
            float ox = (i == 0 ? -size * 0.15f : size * 0.15f);
            float tipX = cx + ox + dir * w * 0.5f;
            float baseX = cx + ox - dir * w * 0.5f;
            NanoVgEngine.nvgLine(g, baseX, cy - h, tipX, cy, sw, col);
            NanoVgEngine.nvgLine(g, tipX, cy, baseX, cy + h, sw, col);
        }
    }

    /** Папка (Activity Bar: Файлы, кнопка Открыть). */
    public static void drawFolder(GuiGraphics g, float cx, float cy, float size, int col) {
        float w = size * 0.80f;
        float h = size * 0.58f;
        float x = cx - w * 0.5f;
        float y = cy - h * 0.42f;
        float sw = Math.max(1.15f, size * 0.11f);
        NanoVgEngine.nvgFillRoundedSolid(g, x, y - size * 0.14f, w * 0.45f, size * 0.18f, 1.0f, col);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 1.5f, sw, col, col);
    }

    /** Новая папка (папка + плюс). */
    public static void drawNewFolder(GuiGraphics g, float cx, float cy, float size, int col) {
        drawFolder(g, cx, cy, size, col);
        float sw = Math.max(1.1f, size * 0.11f);
        float p = size * 0.16f;
        float py = cy + size * 0.08f;
        NanoVgEngine.nvgLine(g, cx - p, py, cx + p, py, sw, col);
        NanoVgEngine.nvgLine(g, cx, py - p, cx, py + p, sw, col);
    }

    /** Структура скрипта (дерево с отступами для Activity Bar). */
    public static void drawOutline(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.25f, size * 0.13f);
        float l = cx - size * 0.36f;
        float r = cx + size * 0.36f;
        NanoVgEngine.nvgLine(g, l, cy - size * 0.28f, r, cy - size * 0.28f, sw, col);
        NanoVgEngine.nvgLine(g, l + size * 0.18f, cy, r, cy, sw, col);
        NanoVgEngine.nvgLine(g, l + size * 0.18f, cy + size * 0.28f, r - size * 0.10f, cy + size * 0.28f, sw, col);
    }

    /** 3D-куб (Activity Bar: Ассеты). */
    public static void drawCube(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.11f);
        float r = size * 0.40f;
        float hx = r * 0.866f;
        float hy = r * 0.5f;
        // Верхний ромб + боковые рёбра + центральное ребро
        NanoVgEngine.nvgLine(g, cx, cy - r, cx + hx, cy - hy, sw, col);
        NanoVgEngine.nvgLine(g, cx + hx, cy - hy, cx, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx, cy, cx - hx, cy - hy, sw, col);
        NanoVgEngine.nvgLine(g, cx - hx, cy - hy, cx, cy - r, sw, col);
        NanoVgEngine.nvgLine(g, cx - hx, cy - hy, cx - hx, cy + hy, sw, col);
        NanoVgEngine.nvgLine(g, cx + hx, cy - hy, cx + hx, cy + hy, sw, col);
        NanoVgEngine.nvgLine(g, cx, cy, cx, cy + r, sw, col);
        NanoVgEngine.nvgLine(g, cx - hx, cy + hy, cx, cy + r, sw, col);
        NanoVgEngine.nvgLine(g, cx + hx, cy + hy, cx, cy + r, sw, col);
    }

    /** Корзина (Activity Bar: Корзина, кнопки удаления). */
    public static void drawTrash(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.11f);
        float w = size * 0.58f;
        float h = size * 0.58f;
        float x = cx - w * 0.5f;
        float y = cy - size * 0.16f;
        // Крышка и ручка
        NanoVgEngine.nvgLine(g, cx - size * 0.38f, y - size * 0.08f, cx + size * 0.38f, y - size * 0.08f, sw, col);
        NanoVgEngine.nvgLine(g, cx - size * 0.14f, y - size * 0.22f, cx + size * 0.14f, y - size * 0.22f, sw, col);
        // Ведро
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 1.2f, sw, col, col);
        // Вертикальные рёбра
        NanoVgEngine.nvgLine(g, cx - w * 0.16f, y + h * 0.22f, cx - w * 0.16f, y + h * 0.78f, sw * 0.85f, col);
        NanoVgEngine.nvgLine(g, cx + w * 0.16f, y + h * 0.22f, cx + w * 0.16f, y + h * 0.78f, sw * 0.85f, col);
    }

    /** Новый файл (лист + плюс). */
    public static void drawNewFile(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.11f);
        float w = size * 0.62f;
        float h = size * 0.78f;
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - w * 0.5f, cy - h * 0.5f, w, h, 1.2f, sw, col, col);
        float p = size * 0.17f;
        NanoVgEngine.nvgLine(g, cx - p, cy, cx + p, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx, cy - p, cx, cy + p, sw, col);
    }

    /** Ножницы (Вырезать). */
    public static void drawCut(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.115f);
        float r = size * 0.14f;
        NanoVgEngine.nvgStrokeArc(g, cx - size * 0.22f, cy + size * 0.24f, r, 0f, 360f, sw, col);
        NanoVgEngine.nvgStrokeArc(g, cx + size * 0.22f, cy + size * 0.24f, r, 0f, 360f, sw, col);
        NanoVgEngine.nvgLine(g, cx - size * 0.16f, cy + size * 0.14f, cx + size * 0.24f, cy - size * 0.34f, sw, col);
        NanoVgEngine.nvgLine(g, cx + size * 0.16f, cy + size * 0.14f, cx - size * 0.24f, cy - size * 0.34f, sw, col);
    }

    /** Копировать (два листа). */
    public static void drawCopy(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.1f, size * 0.11f);
        float w = size * 0.50f;
        float h = size * 0.60f;
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - size * 0.34f, cy - size * 0.16f, w, h, 1.1f, sw, col, col);
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - size * 0.14f, cy - size * 0.38f, w, h, 1.1f, sw, col, col);
    }

    /** Вставить (планшет-буфер). */
    public static void drawPaste(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.11f);
        float w = size * 0.62f;
        float h = size * 0.72f;
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - w * 0.5f, cy - h * 0.42f, w, h, 1.3f, sw, col, col);
        NanoVgEngine.nvgFillRoundedSolid(g, cx - w * 0.24f, cy - h * 0.54f, w * 0.48f, size * 0.18f, 1.0f, col);
        NanoVgEngine.nvgLine(g, cx - w * 0.24f, cy + size * 0.04f, cx + w * 0.24f, cy + size * 0.04f, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx - w * 0.24f, cy + size * 0.22f, cx + w * 0.12f, cy + size * 0.22f, sw * 0.9f, col);
    }

    /** Карандаш (Переименовать). */
    public static void drawRename(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.35f, size * 0.15f);
        float x0 = cx - size * 0.28f;
        float y0 = cy + size * 0.28f;
        float x1 = cx + size * 0.26f;
        float y1 = cy - size * 0.26f;
        NanoVgEngine.nvgLine(g, x0 + size * 0.10f, y0 - size * 0.10f, x1, y1, sw, col);
        NanoVgEngine.nvgFillTriangle(g,
                x0 - size * 0.04f, y0 + size * 0.04f,
                x0 + size * 0.16f, y0 - size * 0.04f,
                x0 + size * 0.04f, y0 - size * 0.16f,
                col);
    }

    /** Замок (закрыт / открыт). */
    public static void drawLock(GuiGraphics g, float cx, float cy, float size, boolean locked, int col) {
        float sw = Math.max(1.15f, size * 0.12f);
        float bw = size * 0.58f;
        float bh = size * 0.44f;
        float bx = cx - bw * 0.5f;
        float by = cy - size * 0.04f;
        NanoVgEngine.nvgStrokeRoundedRect(g, bx, by, bw, bh, 1.3f, sw, col, col);
        float sr = size * 0.19f;
        if (locked) {
            NanoVgEngine.nvgStrokeArc(g, cx, by - size * 0.02f, sr, 180f, 360f, sw, col);
        } else {
            NanoVgEngine.nvgStrokeArc(g, cx + size * 0.08f, by - size * 0.08f, sr, 190f, 355f, sw, col);
        }
    }

    /** Дискета (Сохранить / Сохранить всё). */
    public static void drawSave(GuiGraphics g, float cx, float cy, float size, boolean multi, int col) {
        float sw = Math.max(1.15f, size * 0.11f);
        float s = size * (multi ? 0.66f : 0.74f);
        float x = cx - s * 0.5f - (multi ? size * 0.08f : 0f);
        float y = cy - s * 0.5f - (multi ? size * 0.08f : 0f);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, s, s, 1.2f, sw, col, col);
        NanoVgEngine.nvgFillRoundedSolid(g, x + s * 0.22f, y + sw * 0.5f, s * 0.52f, s * 0.28f, 0.8f, col);
        NanoVgEngine.nvgStrokeRoundedRect(g, x + s * 0.20f, y + s * 0.54f, s * 0.60f, s * 0.36f, 0.8f, sw * 0.85f, col, col);
        if (multi) {
            NanoVgEngine.nvgLine(g, x + s + size * 0.13f, y + size * 0.16f, x + s + size * 0.13f, y + s + size * 0.13f, sw, col);
            NanoVgEngine.nvgLine(g, x + size * 0.16f, y + s + size * 0.13f, x + s + size * 0.13f, y + s + size * 0.13f, sw, col);
        }
    }

    /** Документ с крестиком (Закрыть вкладку). */
    public static void drawCloseTab(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.11f);
        float w = size * 0.64f;
        float h = size * 0.76f;
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - w * 0.5f, cy - h * 0.5f, w, h, 1.2f, sw, col, col);
        float p = size * 0.15f;
        NanoVgEngine.nvgLine(g, cx - p, cy - p, cx + p, cy + p, sw, col);
        NanoVgEngine.nvgLine(g, cx + p, cy - p, cx - p, cy + p, sw, col);
    }

    /** Чёткий векторный крестик ×. */
    public static void drawCloseX(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.25f, size * 0.14f);
        float p = size * 0.28f;
        NanoVgEngine.nvgLine(g, cx - p, cy - p, cx + p, cy + p, sw, col);
        NanoVgEngine.nvgLine(g, cx + p, cy - p, cx - p, cy + p, sw, col);
    }

    /** Иконка освещения (солнце с лучами в дневном режиме / полумесяц с искоркой в ночном тесте света). */
    public static void drawLight(GuiGraphics g, float cx, float cy, float size, boolean nightActive, int col) {
        float sw = Math.max(1.15f, size * 0.12f);
        if (nightActive) {
            // Полумесяц + яркая звёздочка для режима проверки освещения в темноте
            float r = size * 0.34f;
            NanoVgEngine.nvgStrokeArc(g, cx - size * 0.04f, cy, r, 45f, 305f, sw * 1.15f, col);
            NanoVgEngine.nvgStrokeArc(g, cx + size * 0.14f, cy - size * 0.04f, r * 0.72f, 105f, 255f, sw * 0.95f, col);
            float sx = cx + size * 0.28f;
            float sy = cy - size * 0.26f;
            float sp = size * 0.14f;
            NanoVgEngine.nvgLine(g, sx - sp, sy, sx + sp, sy, sw * 0.85f, col);
            NanoVgEngine.nvgLine(g, sx, sy - sp, sx, sy + sp, sw * 0.85f, col);
        } else {
            // Солнце: центральный диск + 8 лучей
            float r = size * 0.21f;
            NanoVgEngine.nvgStrokeArc(g, cx, cy, r, 0f, 360f, sw, col);
            float r0 = size * 0.31f;
            float r1 = size * 0.44f;
            for (int i = 0; i < 8; i++) {
                double a = i * (Math.PI / 4.0);
                float cos = (float) Math.cos(a);
                float sin = (float) Math.sin(a);
                NanoVgEngine.nvgLine(g, cx + cos * r0, cy + sin * r0, cx + cos * r1, cy + sin * r1, sw * 0.9f, col);
            }
        }
    }

    /** Глаз видимости (открыт / перечёркнут) в стиле Проводника для панели Слоёв. */
    public static void drawEye(GuiGraphics g, float cx, float cy, float size, boolean visible, int col) {
        float sw = Math.max(1.1f, size * 0.115f);
        float rx = size * 0.44f;
        float ry = size * 0.26f;
        // Верхняя и нижняя дуги миндалевидного контура глаза (через 4 сегмента)
        NanoVgEngine.nvgLine(g, cx - rx, cy, cx - rx * 0.42f, cy - ry, sw, col);
        NanoVgEngine.nvgLine(g, cx - rx * 0.42f, cy - ry, cx + rx * 0.42f, cy - ry, sw, col);
        NanoVgEngine.nvgLine(g, cx + rx * 0.42f, cy - ry, cx + rx, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx - rx, cy, cx - rx * 0.42f, cy + ry, sw, col);
        NanoVgEngine.nvgLine(g, cx - rx * 0.42f, cy + ry, cx + rx * 0.42f, cy + ry, sw, col);
        NanoVgEngine.nvgLine(g, cx + rx * 0.42f, cy + ry, cx + rx, cy, sw, col);
        if (visible) {
            NanoVgEngine.nvgFillCircle(g, cx, cy, size * 0.16f, col, col);
        } else {
            NanoVgEngine.nvgLine(g, cx - rx * 0.88f, cy + size * 0.34f, cx + rx * 0.88f, cy - size * 0.34f, sw * 1.15f, col);
        }
    }

    /** 6-точечная векторная ручка перетаскивания (⋮⋮). */
    public static void drawGrip(GuiGraphics g, float cx, float cy, float size, int col) {
        float r = Math.max(0.85f, size * 0.085f);
        float dx = size * 0.16f;
        float dy = size * 0.28f;
        for (int row = -1; row <= 1; row++) {
            float py = cy + row * dy;
            NanoVgEngine.nvgFillCircle(g, cx - dx, py, r, col, col);
            NanoVgEngine.nvgFillCircle(g, cx + dx, py, r, col, col);
        }
    }

    /** Одинарная стрелка-шеврон раскрытия группы (▾ / ▸). */
    public static void drawChevron(GuiGraphics g, float cx, float cy, float size, boolean expanded, int col) {
        float sw = Math.max(1.15f, size * 0.14f);
        float d = size * 0.24f;
        if (expanded) {
            NanoVgEngine.nvgLine(g, cx - d, cy - d * 0.45f, cx, cy + d * 0.65f, sw, col);
            NanoVgEngine.nvgLine(g, cx, cy + d * 0.65f, cx + d, cy - d * 0.45f, sw, col);
        } else {
            NanoVgEngine.nvgLine(g, cx - d * 0.45f, cy - d, cx + d * 0.65f, cy, sw, col);
            NanoVgEngine.nvgLine(g, cx + d * 0.65f, cy, cx - d * 0.45f, cy + d, sw, col);
        }
    }

    /** Крест перетаскивания со стрелками (4 направления — для draggable групп и элементов). */
    public static void drawMoveCross(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.05f, size * 0.11f);
        float arm = size * 0.36f;
        float tip = size * 0.16f;
        NanoVgEngine.nvgLine(g, cx - arm, cy, cx + arm, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx, cy - arm, cx, cy + arm, sw, col);
        // Наконечники стрелок
        NanoVgEngine.nvgLine(g, cx - arm, cy, cx - arm + tip, cy - tip, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx - arm, cy, cx - arm + tip, cy + tip, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx + arm, cy, cx + arm - tip, cy - tip, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx + arm, cy, cx + arm - tip, cy + tip, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx, cy - arm, cx - tip, cy - arm + tip, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx, cy - arm, cx + tip, cy - arm + tip, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx, cy + arm, cx - tip, cy + arm - tip, sw * 0.9f, col);
        NanoVgEngine.nvgLine(g, cx, cy + arm, cx + tip, cy + arm - tip, sw * 0.9f, col);
    }

    /** Извлечь из группы / разгруппировать (стрелка выхода из рамки). */
    public static void drawUngroup(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.05f, size * 0.115f);
        float r = size * 0.34f;
        // Левая скобка рамки
        NanoVgEngine.nvgLine(g, cx - r, cy - r, cx, cy - r, sw, col);
        NanoVgEngine.nvgLine(g, cx - r, cy - r, cx - r, cy + r, sw, col);
        NanoVgEngine.nvgLine(g, cx - r, cy + r, cx, cy + r, sw, col);
        // Стрелка вправо наружу
        NanoVgEngine.nvgLine(g, cx - r * 0.35f, cy, cx + r, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx + r, cy, cx + r * 0.40f, cy - r * 0.55f, sw, col);
        NanoVgEngine.nvgLine(g, cx + r, cy, cx + r * 0.40f, cy + r * 0.55f, sw, col);
    }

    /** Иконка «Создать группу» (папка с плюсом, адаптивная для панели слоёв). */
    public static void drawGroupAdd(GuiGraphics g, float cx, float cy, float size, int col) {
        drawNewFolder(g, cx, cy, size, col);
    }

    /** Стрелка вверх / вниз (поднять или опустить слой). */
    public static void drawArrowUD(GuiGraphics g, float cx, float cy, float size, boolean up, int col) {
        float sw = Math.max(1.2f, size * 0.13f);
        float h = size * 0.34f;
        float w = size * 0.26f;
        NanoVgEngine.nvgLine(g, cx, cy - h, cx, cy + h, sw, col);
        if (up) {
            NanoVgEngine.nvgLine(g, cx, cy - h, cx - w, cy - h + w, sw, col);
            NanoVgEngine.nvgLine(g, cx, cy - h, cx + w, cy - h + w, sw, col);
        } else {
            NanoVgEngine.nvgLine(g, cx, cy + h, cx - w, cy + h - w, sw, col);
            NanoVgEngine.nvgLine(g, cx, cy + h, cx + w, cy + h - w, sw, col);
        }
    }

    /** Чёткая векторная иконка типа UI-элемента в стиле Проводника (NanoVG, масштабируется чисто под любой size). */
    public static void drawElementKind(GuiGraphics g, String kind, float cx, float cy, float size, int col) {
        float sw = Math.max(1.1f, size * 0.11f);
        switch (kind) {
            case "box" -> {
                float w = size * 0.78f, h = size * 0.62f;
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - w * 0.5f, cy - h * 0.5f, w, h, 2.0f, sw, col, col);
                // Внутренняя угловая метка
                NanoVgEngine.nvgLine(g, cx - w * 0.25f, cy - h * 0.18f, cx + w * 0.25f, cy - h * 0.18f, sw * 0.75f, col);
            }
            case "text" -> {
                // Чёткая векторная буква T с засечками
                float tw = size * 0.34f, th = size * 0.36f;
                NanoVgEngine.nvgLine(g, cx - tw, cy - th, cx + tw, cy - th, sw * 1.15f, col);
                NanoVgEngine.nvgLine(g, cx, cy - th, cx, cy + th, sw * 1.15f, col);
                NanoVgEngine.nvgLine(g, cx - tw * 0.45f, cy + th, cx + tw * 0.45f, cy + th, sw, col);
            }
            case "button" -> {
                float w = size * 0.84f, h = size * 0.56f;
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - w * 0.5f, cy - h * 0.5f, w, h, h * 0.45f, sw, col, col);
                NanoVgEngine.nvgLine(g, cx - w * 0.24f, cy, cx + w * 0.24f, cy, sw * 1.1f, col);
            }
            case "image" -> {
                float s = size * 0.78f;
                float x = cx - s * 0.5f, y = cy - s * 0.5f;
                NanoVgEngine.nvgStrokeRoundedRect(g, x, y, s, s, 1.6f, sw, col, col);
                NanoVgEngine.nvgFillCircle(g, x + s * 0.28f, y + s * 0.30f, size * 0.085f, col, col);
                NanoVgEngine.nvgFillTriangle(g,
                        x + s * 0.12f, y + s * 0.84f,
                        x + s * 0.46f, y + s * 0.44f,
                        x + s * 0.86f, y + s * 0.84f, col);
            }
            case "input" -> {
                float w = size * 0.84f, h = size * 0.56f;
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - w * 0.5f, cy - h * 0.5f, w, h, 1.5f, sw, col, col);
                NanoVgEngine.nvgLine(g, cx - w * 0.16f, cy - h * 0.28f, cx - w * 0.16f, cy + h * 0.28f, sw * 1.1f, col);
                NanoVgEngine.nvgLine(g, cx - w * 0.26f, cy - h * 0.28f, cx - w * 0.06f, cy - h * 0.28f, sw * 0.8f, col);
                NanoVgEngine.nvgLine(g, cx - w * 0.26f, cy + h * 0.28f, cx - w * 0.06f, cy + h * 0.28f, sw * 0.8f, col);
            }
            case "slider" -> {
                float hw = size * 0.40f;
                NanoVgEngine.nvgLine(g, cx - hw, cy - size * 0.18f, cx + hw, cy - size * 0.18f, sw, col);
                NanoVgEngine.nvgFillCircle(g, cx - size * 0.12f, cy - size * 0.18f, size * 0.13f, col, col);
                NanoVgEngine.nvgLine(g, cx - hw, cy + size * 0.20f, cx + hw, cy + size * 0.20f, sw, col);
                NanoVgEngine.nvgFillCircle(g, cx + size * 0.16f, cy + size * 0.20f, size * 0.13f, col, col);
            }
            case "toggle" -> {
                float w = size * 0.84f, h = size * 0.50f;
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - w * 0.5f, cy - h * 0.5f, w, h, h * 0.5f, sw, col, col);
                NanoVgEngine.nvgFillCircle(g, cx + w * 0.18f, cy, h * 0.30f, col, col);
            }
            case "bar" -> {
                float w = size * 0.84f, h = size * 0.48f;
                float x = cx - w * 0.5f, y = cy - h * 0.5f;
                NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 2.0f, sw, col, col);
                NanoVgEngine.nvgFillRoundedSolid(g, x + sw, y + sw, w * 0.54f, Math.max(1.2f, h - sw * 2f), 1.0f, col);
            }
            case "slot", "hotbar" -> {
                float s = size * 0.74f;
                float x = cx - s * 0.5f, y = cy - s * 0.5f;
                NanoVgEngine.nvgStrokeRoundedRect(g, x, y, s, s, 1.5f, sw, col, col);
                NanoVgEngine.nvgFillRoundedSolid(g, cx - s * 0.20f, cy - s * 0.20f, s * 0.40f, s * 0.40f, 1.0f, col);
            }
            case "list" -> drawList(g, cx, cy, size * 0.92f, col);
            case "player" -> {
                float hr = size * 0.17f;
                NanoVgEngine.nvgStrokeArc(g, cx, cy - size * 0.18f, hr, 0f, 360f, sw, col);
                NanoVgEngine.nvgStrokeArc(g, cx, cy + size * 0.34f, size * 0.30f, 200f, 340f, sw, col);
            }
            case "entity" -> drawCube(g, cx, cy, size * 0.92f, col);
            case "perspective", "camera", "mirror" -> {
                float bw = size * 0.80f, bh = size * 0.56f;
                NanoVgEngine.nvgStrokeRoundedRect(g, cx - bw * 0.5f, cy - bh * 0.5f, bw, bh, 2.0f, sw, col, col);
                NanoVgEngine.nvgStrokeArc(g, cx, cy, size * 0.17f, 0f, 360f, sw, col);
                NanoVgEngine.nvgFillCircle(g, cx, cy, size * 0.06f, col, col);
            }
            default -> NanoVgEngine.nvgFillCircle(g, cx, cy, size * 0.18f, col, col);
        }
    }

    // -------------------------------------------------------------------------
    //  Векторные иконки Редактора анимаций (v1.5.8)
    // -------------------------------------------------------------------------

    /** Треугольник воспроизведения ▶. */
    public static void drawPlay(GuiGraphics g, float cx, float cy, float size, int col) {
        float h = size * 0.36f;
        float w = size * 0.34f;
        NanoVgEngine.nvgFillTriangle(g,
                cx - w * 0.70f, cy - h,
                cx - w * 0.70f, cy + h,
                cx + w * 0.95f, cy, col);
    }

    /** Пауза ||. */
    public static void drawPause(GuiGraphics g, float cx, float cy, float size, int col) {
        float bw = Math.max(1.5f, size * 0.20f);
        float bh = size * 0.68f;
        float gap = size * 0.14f;
        NanoVgEngine.nvgFillRoundedSolid(g, cx - bw - gap * 0.5f, cy - bh * 0.5f, bw, bh, 0.8f, col);
        NanoVgEngine.nvgFillRoundedSolid(g, cx + gap * 0.5f, cy - bh * 0.5f, bw, bh, 0.8f, col);
    }

    /** Стоп ■. */
    public static void drawStop(GuiGraphics g, float cx, float cy, float size, int col) {
        float s = size * 0.58f;
        NanoVgEngine.nvgFillRoundedSolid(g, cx - s * 0.5f, cy - s * 0.5f, s, s, 1.0f, col);
    }

    /** Перемотка в начало / конец (|< или >|). */
    public static void drawSkip(GuiGraphics g, float cx, float cy, float size, boolean toEnd, int col) {
        float h = size * 0.32f;
        float barW = Math.max(1.2f, size * 0.13f);
        if (toEnd) {
            NanoVgEngine.nvgFillTriangle(g, cx - size * 0.34f, cy - h, cx - size * 0.34f, cy + h, cx + size * 0.18f, cy, col);
            NanoVgEngine.nvgFillRoundedSolid(g, cx + size * 0.20f, cy - h, barW, h * 2f, 0.6f, col);
        } else {
            NanoVgEngine.nvgFillRoundedSolid(g, cx - size * 0.34f, cy - h, barW, h * 2f, 0.6f, col);
            NanoVgEngine.nvgFillTriangle(g, cx + size * 0.34f, cy - h, cx + size * 0.34f, cy + h, cx - size * 0.18f, cy, col);
        }
    }

    /** Шаг на 1 тик влево / вправо. */
    public static void drawStep(GuiGraphics g, float cx, float cy, float size, boolean forward, int col) {
        float h = size * 0.30f;
        float w = size * 0.26f;
        if (forward) {
            NanoVgEngine.nvgFillTriangle(g, cx - w, cy - h, cx - w, cy + h, cx + w, cy, col);
        } else {
            NanoVgEngine.nvgFillTriangle(g, cx + w, cy - h, cx + w, cy + h, cx - w, cy, col);
        }
    }

    /** Плюс + / Минус −. */
    public static void drawPlusMinus(GuiGraphics g, float cx, float cy, float size, boolean plus, int col) {
        float sw = Math.max(1.3f, size * 0.14f);
        float arm = size * 0.32f;
        NanoVgEngine.nvgLine(g, cx - arm, cy, cx + arm, cy, sw, col);
        if (plus) {
            NanoVgEngine.nvgLine(g, cx, cy - arm, cx, cy + arm, sw, col);
        }
    }

    /** Инструмент «Поворот» (круговая дуга со стрелкой). */
    public static void drawRotateTool(GuiGraphics g, float cx, float cy, float size, int col) {
        drawReload(g, cx, cy, size, col);
    }

    /** Инструмент «Масштаб» (квадрат + диагональные стрелки). */
    public static void drawScaleTool(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.1f, size * 0.115f);
        float s = size * 0.36f;
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - s, cy, s, s, 0.9f, sw, col, col);
        NanoVgEngine.nvgLine(g, cx - size * 0.04f, cy + size * 0.04f, cx + size * 0.36f, cy - size * 0.36f, sw, col);
        NanoVgEngine.nvgLine(g, cx + size * 0.36f, cy - size * 0.36f, cx + size * 0.12f, cy - size * 0.36f, sw, col);
        NanoVgEngine.nvgLine(g, cx + size * 0.36f, cy - size * 0.36f, cx + size * 0.36f, cy - size * 0.12f, sw, col);
    }

    /** Инструмент «Центр вращения / Пивот» (прицел с точкой в центре). */
    public static void drawPivotTool(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.12f);
        float r = size * 0.25f;
        float arm = size * 0.42f;
        NanoVgEngine.nvgStrokeArc(g, cx, cy, r, 0f, 360f, sw, col);
        NanoVgEngine.nvgFillCircle(g, cx, cy, size * 0.10f, col, col);
        NanoVgEngine.nvgLine(g, cx - arm, cy, cx - r * 0.7f, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx + r * 0.7f, cy, cx + arm, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx, cy - arm, cx, cy - r * 0.7f, sw, col);
        NanoVgEngine.nvgLine(g, cx, cy + r * 0.7f, cx, cy + arm, sw, col);
    }

    /** Зеркальная поза (две встречные стрелки через вертикальную ось). */
    public static void drawMirror(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.15f, size * 0.12f);
        NanoVgEngine.nvgLine(g, cx, cy - size * 0.38f, cx, cy + size * 0.38f, sw * 0.9f, col);
        float h = size * 0.24f;
        NanoVgEngine.nvgFillTriangle(g, cx - size * 0.42f, cy, cx - size * 0.12f, cy - h, cx - size * 0.12f, cy + h, col);
        NanoVgEngine.nvgFillTriangle(g, cx + size * 0.42f, cy, cx + size * 0.12f, cy - h, cx + size * 0.12f, cy + h, col);
    }

    /** Плащ (силуэт трапеции плаща с воротником). */
    public static void drawCape(GuiGraphics g, float cx, float cy, float size, boolean active, int col) {
        float sw = Math.max(1.15f, size * 0.12f);
        float topW = size * 0.24f;
        float botW = size * 0.38f;
        float topY = cy - size * 0.34f;
        float botY = cy + size * 0.36f;
        NanoVgEngine.nvgLine(g, cx - topW, topY, cx + topW, topY, sw * 1.15f, col);
        NanoVgEngine.nvgLine(g, cx - topW, topY, cx - botW, botY, sw, col);
        NanoVgEngine.nvgLine(g, cx + topW, topY, cx + botW, botY, sw, col);
        NanoVgEngine.nvgLine(g, cx - botW, botY, cx + botW, botY, sw, col);
        if (!active) {
            NanoVgEngine.nvgLine(g, cx - size * 0.40f, cy + size * 0.34f, cx + size * 0.40f, cy - size * 0.34f, sw * 1.2f, 0xFFE56B6F);
        }
    }

    /** Цепочка-связка (иерархия торса / родительская связь). */
    public static void drawLink(GuiGraphics g, float cx, float cy, float size, boolean linked, int col) {
        float sw = Math.max(1.15f, size * 0.12f);
        float rw = size * 0.42f;
        float rh = size * 0.26f;
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - size * 0.42f, cy - rh * 0.5f, rw, rh, rh * 0.5f, sw, col, col);
        NanoVgEngine.nvgStrokeRoundedRect(g, cx, cy - rh * 0.5f, rw, rh, rh * 0.5f, sw, col, col);
        if (linked) {
            NanoVgEngine.nvgLine(g, cx - size * 0.14f, cy, cx + size * 0.14f, cy, sw * 1.2f, col);
        }
    }

    /** Авто-удержание кадров (якорь/кнопка-пин). */
    public static void drawAutoHold(GuiGraphics g, float cx, float cy, float size, boolean on, int col) {
        float sw = Math.max(1.15f, size * 0.12f);
        float r = size * 0.17f;
        NanoVgEngine.nvgFillCircle(g, cx - size * 0.24f, cy, r, col, col);
        NanoVgEngine.nvgFillCircle(g, cx + size * 0.24f, cy, r, col, col);
        if (on) {
            NanoVgEngine.nvgLine(g, cx - size * 0.12f, cy, cx + size * 0.12f, cy, sw * 1.35f, col);
        } else {
            NanoVgEngine.nvgLine(g, cx - size * 0.08f, cy - size * 0.16f, cx + size * 0.08f, cy + size * 0.16f, sw, col);
        }
    }

    /** Живой фон мира (глобус / окно в мир). */
    public static void drawWorldBg(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.1f, size * 0.115f);
        float r = size * 0.36f;
        NanoVgEngine.nvgStrokeArc(g, cx, cy, r, 0f, 360f, sw, col);
        NanoVgEngine.nvgLine(g, cx - r, cy, cx + r, cy, sw * 0.85f, col);
        NanoVgEngine.nvgLine(g, cx, cy - r, cx, cy + r, sw * 0.85f, col);
    }

    /** Ромб ключевого кадра ◆. */
    public static void drawKeyDiamond(GuiGraphics g, float cx, float cy, float size, boolean filled, int col) {
        float r = size * 0.34f;
        if (filled) {
            NanoVgEngine.nvgFillTriangle(g, cx, cy - r, cx + r, cy, cx - r, cy, col);
            NanoVgEngine.nvgFillTriangle(g, cx, cy + r, cx + r, cy, cx - r, cy, col);
        } else {
            float sw = Math.max(1.1f, size * 0.12f);
            NanoVgEngine.nvgLine(g, cx, cy - r, cx + r, cy, sw, col);
            NanoVgEngine.nvgLine(g, cx + r, cy, cx, cy + r, sw, col);
            NanoVgEngine.nvgLine(g, cx, cy + r, cx - r, cy, sw, col);
            NanoVgEngine.nvgLine(g, cx - r, cy, cx, cy - r, sw, col);
        }
    }

    /** Отсоединить / прикрепить плавающую панель (два перекрывающихся окна или док). */
    public static void drawPanelDock(GuiGraphics g, float cx, float cy, float size, boolean docked, int col) {
        float sw = Math.max(1.05f, size * 0.11f);
        if (docked) {
            float s = size * 0.50f;
            NanoVgEngine.nvgStrokeRoundedRect(g, cx - size * 0.34f, cy - size * 0.14f, s, s, 1.0f, sw, col, col);
            NanoVgEngine.nvgStrokeRoundedRect(g, cx - size * 0.14f, cy - size * 0.36f, s, s, 1.0f, sw, col, col);
        } else {
            float s = size * 0.68f;
            NanoVgEngine.nvgStrokeRoundedRect(g, cx - s * 0.5f, cy - s * 0.5f, s, s, 1.1f, sw, col, col);
            NanoVgEngine.nvgFillRoundedSolid(g, cx - s * 0.5f, cy + s * 0.12f, s, s * 0.38f, 0.8f, col);
        }
    }

    /** Знак вопроса ? (Справка). */
    public static void drawHelp(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.2f, size * 0.13f);
        float r = size * 0.19f;
        NanoVgEngine.nvgStrokeArc(g, cx, cy - size * 0.14f, r, -165f, 45f, sw, col);
        NanoVgEngine.nvgLine(g, cx + r * 0.7f, cy - size * 0.02f, cx, cy + size * 0.10f, sw, col);
        NanoVgEngine.nvgFillCircle(g, cx, cy + size * 0.28f, size * 0.085f, col, col);
    }

    /** Стрелка копирования в другую кость (два листа со стрелкой). */
    public static void drawCopyToBone(GuiGraphics g, float cx, float cy, float size, int col) {
        float sw = Math.max(1.1f, size * 0.115f);
        float w = size * 0.40f, h = size * 0.54f;
        NanoVgEngine.nvgStrokeRoundedRect(g, cx - size * 0.38f, cy - h * 0.5f, w, h, 1.0f, sw, col, col);
        NanoVgEngine.nvgLine(g, cx - size * 0.02f, cy, cx + size * 0.38f, cy, sw, col);
        NanoVgEngine.nvgLine(g, cx + size * 0.38f, cy, cx + size * 0.16f, cy - size * 0.20f, sw, col);
        NanoVgEngine.nvgLine(g, cx + size * 0.38f, cy, cx + size * 0.16f, cy + size * 0.20f, sw, col);
    }
}
