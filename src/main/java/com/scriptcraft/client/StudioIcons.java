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
            default -> NanoVgEngine.nvgFillCircle(g, cx, cy, size * 0.18f, col, col);
        }
    }
}
