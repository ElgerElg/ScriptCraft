package com.scriptcraft.client;

import com.scriptcraft.lang.Messages;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Locale;

/**
 * Централизованная система клиентских тем оформления Studio и всех встроенных редакторов (v1.5.0).
 * Поддерживает 7 встроенных палитр (включая зелёную Изумрудную) и полностью настраиваемую тему «Своя».
 */
@OnlyIn(Dist.CLIENT)
public final class StudioTheme {
    public enum Preset {
        MIDNIGHT("midnight", "Полночь", "Midnight",
                0x10151E, 0x161D29, 0x18202D, 0x58A6FF, 0xF0B85B, 0xE8EDF5),
        EMERALD("emerald", "Изумруд", "Emerald",
                0x0C1713, 0x11221C, 0x142A22, 0x34D399, 0xA3E635, 0xE7F7F0),
        CYBER("cyber", "Киберпанк", "Cyber Violet",
                0x120E1D, 0x1B142C, 0x221938, 0xC084FC, 0x38BDF8, 0xF2ECFF),
        CRIMSON("crimson", "Рубин", "Crimson",
                0x1A0F14, 0x24151C, 0x2C1922, 0xFB7185, 0xFBBF24, 0xFBF0F2),
        AMBER("amber", "Янтарь", "Warm Amber",
                0x171410, 0x221C16, 0x29221A, 0xF59E0B, 0xFDE047, 0xF7F1E5),
        ARCTIC("arctic", "Арктика", "Arctic Ice",
                0x0D1720, 0x13222F, 0x182B3B, 0x22D3EE, 0x7DD3FC, 0xECF9FF),
        FOREST("forest", "Матрица", "Neon Moss",
                0x0A130D, 0x0F1D14, 0x14271B, 0x4ADE80, 0x2DD4BF, 0xE5FDE9),
        CUSTOM("custom", "Своя", "Custom",
                0x10151E, 0x161D29, 0x18202D, 0x58A6FF, 0xF0B85B, 0xE8EDF5);

        public final String id;
        public final String ruName;
        public final String enName;
        public final int bgRgb;
        public final int surfaceRgb;
        public final int barRgb;
        public final int accentRgb;
        public final int goldRgb;
        public final int textRgb;

        Preset(String id, String ruName, String enName,
               int bgRgb, int surfaceRgb, int barRgb, int accentRgb, int goldRgb, int textRgb) {
            this.id = id;
            this.ruName = ruName;
            this.enName = enName;
            this.bgRgb = bgRgb;
            this.surfaceRgb = surfaceRgb;
            this.barRgb = barRgb;
            this.accentRgb = accentRgb;
            this.goldRgb = goldRgb;
            this.textRgb = textRgb;
        }

        public String label() {
            return "ru".equals(Messages.language()) ? ruName : enName;
        }

        public static Preset parse(String raw) {
            if (raw == null || raw.isBlank()) return MIDNIGHT;
            String k = raw.trim().toLowerCase(Locale.ROOT);
            for (Preset p : values()) {
                if (p.id.equals(k) || p.name().equalsIgnoreCase(k)) return p;
            }
            return MIDNIGHT;
        }
    }

    private StudioTheme() {
    }

    public static Preset activePreset() {
        return Preset.parse(ClientUiSettings.studioTheme());
    }

    private static int baseBgRgb() {
        Preset p = activePreset();
        return p == Preset.CUSTOM ? (ClientUiSettings.customThemeBg() & 0xFFFFFF) : p.bgRgb;
    }

    private static int baseSurfaceRgb() {
        Preset p = activePreset();
        return p == Preset.CUSTOM ? (ClientUiSettings.customThemeSurface() & 0xFFFFFF) : p.surfaceRgb;
    }

    private static int baseBarRgb() {
        Preset p = activePreset();
        return p == Preset.CUSTOM ? (ClientUiSettings.customThemeBar() & 0xFFFFFF) : p.barRgb;
    }

    private static int baseAccentRgb() {
        Preset p = activePreset();
        return p == Preset.CUSTOM ? (ClientUiSettings.customThemeAccent() & 0xFFFFFF) : p.accentRgb;
    }

    private static int baseGoldRgb() {
        Preset p = activePreset();
        return p == Preset.CUSTOM ? (ClientUiSettings.customThemeGold() & 0xFFFFFF) : p.goldRgb;
    }

    private static int baseTextRgb() {
        Preset p = activePreset();
        return p == Preset.CUSTOM ? (ClientUiSettings.customThemeText() & 0xFFFFFF) : p.textRgb;
    }

    // --- Основные токены ARGB ---

    public static int bg() { return 0xF2000000 | baseBgRgb(); }
    public static int surface() { return 0xF2000000 | baseSurfaceRgb(); }
    public static int surfaceFloat() { return 0xF7000000 | adjustRgb(baseSurfaceRgb(), -4); }
    public static int bar() { return 0xF5000000 | baseBarRgb(); }
    public static int codeBg() { return 0xFF000000 | adjustRgb(baseBgRgb(), -5); }
    public static int gutterBg() { return 0xFF000000 | adjustRgb(baseBgRgb(), -2); }

    public static int winTop() { return 0xFA000000 | adjustRgb(baseSurfaceRgb(), -3); }
    public static int winBot() { return 0xFA000000 | adjustRgb(baseBgRgb(), -6); }
    public static int panelTop() { return 0xFA000000 | adjustRgb(baseSurfaceRgb(), 2); }
    public static int panelBot() { return 0xFA000000 | adjustRgb(baseBgRgb(), -2); }

    public static int row() { return 0xFF000000 | adjustRgb(baseBarRgb(), 6); }
    public static int rowHot() { return 0xFF000000 | mixRgb(adjustRgb(baseBarRgb(), 18), baseAccentRgb(), 0.14f); }
    public static int rowSel() { return 0xFF000000 | mixRgb(adjustRgb(baseBarRgb(), 12), baseAccentRgb(), 0.28f); }

    public static int btnTop() { return 0xFF000000 | adjustRgb(baseBarRgb(), 10); }
    public static int btnBot() { return 0xFF000000 | adjustRgb(baseSurfaceRgb(), 2); }
    public static int btnHotTop() { return 0xFF000000 | mixRgb(adjustRgb(baseBarRgb(), 20), baseAccentRgb(), 0.22f); }
    public static int btnHotBot() { return 0xFF000000 | mixRgb(adjustRgb(baseSurfaceRgb(), 10), baseAccentRgb(), 0.14f); }

    public static int edge() { return 0xFF000000 | mixRgb(adjustRgb(baseBarRgb(), 24), baseAccentRgb(), 0.15f); }
    public static int edgeHot() { return 0xFF000000 | mixRgb(adjustRgb(baseBarRgb(), 42), baseAccentRgb(), 0.34f); }

    public static int accent() { return 0xFF000000 | baseAccentRgb(); }
    public static int gold() { return 0xFF000000 | baseGoldRgb(); }
    public static int text() { return 0xFF000000 | baseTextRgb(); }
    public static int muted() { return 0xFF000000 | mixRgb(baseTextRgb(), baseSurfaceRgb(), 0.44f); }
    public static int green() { return 0xFF4CC38A; }
    public static int red() { return 0xFFE56B6F; }

    public static int scrollThumb(boolean dragging, boolean hot) {
        if (dragging) return gold();
        if (hot) return 0xFF000000 | adjustRgb(baseAccentRgb(), 24);
        return 0xAA000000 | baseAccentRgb();
    }

    public static int adjustRgb(int rgb, int delta) {
        int r = clamp255(((rgb >> 16) & 0xFF) + delta);
        int g = clamp255(((rgb >> 8) & 0xFF) + delta);
        int b = clamp255((rgb & 0xFF) + delta);
        return (r << 16) | (g << 8) | b;
    }

    public static int mixRgb(int rgbA, int rgbB, float t) {
        float c = Math.max(0f, Math.min(1f, t));
        int ar = (rgbA >> 16) & 0xFF, ag = (rgbA >> 8) & 0xFF, ab = rgbA & 0xFF;
        int br = (rgbB >> 16) & 0xFF, bg = (rgbB >> 8) & 0xFF, bb = rgbB & 0xFF;
        int r = Math.round(ar + (br - ar) * c);
        int g = Math.round(ag + (bg - ag) * c);
        int b = Math.round(ab + (bb - ab) * c);
        return (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
