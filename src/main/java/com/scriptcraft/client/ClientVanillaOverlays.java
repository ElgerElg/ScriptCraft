package com.scriptcraft.client;

import com.scriptcraft.network.InputPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.VanillaOverlayPacket;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.EntityElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.InputElement;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.SliderElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.screen.ToggleElement;
import com.scriptcraft.screen.VanillaOverlayManager.OverlayEntry;
import com.scriptcraft.script.runtime.MenuNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Клиентский рендерер и обработчик интерактивных GUI-оверлеев поверх ванильных меню Minecraft
 * (инвентарь, ESC, настройки, сундук, верстак, печка, торговец, чат и т.д.).
 * Клики по элементам оверлея перехватываются и выполняют действия скрипта, а клики по самому ванильному меню
 * проходят насквозь без помех!
 */
@OnlyIn(Dist.CLIENT)
public final class ClientVanillaOverlays {
    private static final class ActiveOverlay {
        OverlayEntry entry;
        List<ScreenElement> ordered;
        final Map<ListElement, Integer> scrolls = new IdentityHashMap<>();
        final Map<String, String> inputDrafts = new LinkedHashMap<>();
        final Map<String, Double> sliderValues = new LinkedHashMap<>();
        final Map<String, Boolean> toggleValues = new LinkedHashMap<>();

        ActiveOverlay(OverlayEntry e) {
            update(e);
        }

        void update(OverlayEntry e) {
            this.entry = e;
            this.ordered = ElementRenderer.sortedByLayer(e.elements(), el -> el.layout().layer());
            for (ScreenElement el : e.elements()) {
                String id = ScreenMeta.elementId(el);
                if (id.isEmpty()) continue;
                if (el instanceof InputElement in && !inputDrafts.containsKey(id)) inputDrafts.put(id, in.value());
                else if (el instanceof SliderElement sl && !sliderValues.containsKey(id)) sliderValues.put(id, sl.value());
                else if (el instanceof ToggleElement tg && !toggleValues.containsKey(id)) toggleValues.put(id, tg.value());
            }
        }
    }

    private static final Map<String, ActiveOverlay> OVERLAYS = new LinkedHashMap<>();
    @Nullable private static ActiveOverlay focusedInputOverlay = null;
    @Nullable private static InputElement focusedInputEl = null;
    @Nullable private static ActiveOverlay draggingSliderOverlay = null;
    @Nullable private static SliderElement draggingSliderEl = null;
    @Nullable private static ActiveOverlay draggingListOverlay = null;
    @Nullable private static ListElement draggingListEl = null;
    private static long lastSliderSendMs = 0L;

    private ClientVanillaOverlays() {
    }

    private static String key(String menu, String id) {
        return MenuNames.normalize(menu) + ":" + id.strip().toLowerCase(Locale.ROOT);
    }

    public static void handlePacket(VanillaOverlayPacket pkt) {
        switch (pkt.op()) {
            case UPSERT -> {
                for (OverlayEntry e : pkt.entries()) {
                    String k = key(e.menu(), e.id());
                    ActiveOverlay cur = OVERLAYS.get(k);
                    if (cur != null) cur.update(e);
                    else OVERLAYS.put(k, new ActiveOverlay(e));
                }
            }
            case REMOVE -> OVERLAYS.remove(key(pkt.menu(), pkt.id()));
            case CLEAR_MENU -> {
                String norm = MenuNames.normalize(pkt.menu());
                OVERLAYS.entrySet().removeIf(en -> en.getValue().entry.menu().equals(norm));
            }
            case CLEAR_ALL -> {
                OVERLAYS.clear();
                clearFocus();
            }
            case SYNC_ALL -> {
                OVERLAYS.clear();
                clearFocus();
                for (OverlayEntry e : pkt.entries()) {
                    OVERLAYS.put(key(e.menu(), e.id()), new ActiveOverlay(e));
                }
            }
        }
    }

    public static void onVanillaMenuClosed(@Nullable String menu) {
        clearFocus();
        if (menu == null || menu.isEmpty()) return;
        String norm = MenuNames.normalize(menu);
        UiAnimEngine.clearScreenStates("vovr:" + norm);
        OVERLAYS.entrySet().removeIf(en -> !en.getValue().entry.persistent() && en.getValue().entry.menu().equals(norm));
    }

    public static void reset() {
        OVERLAYS.clear();
        UiAnimEngine.clearScreenStates("vovr:");
        clearFocus();
    }

    private static void clearFocus() {
        focusedInputOverlay = null;
        focusedInputEl = null;
        draggingSliderOverlay = null;
        draggingSliderEl = null;
        draggingListOverlay = null;
        draggingListEl = null;
    }

    private static List<ActiveOverlay> matchingOverlays(@Nullable Screen screen) {
        if (screen == null || screen instanceof ScriptScreen || screen instanceof StudioScreen || OVERLAYS.isEmpty()) {
            return List.of();
        }
        String menu = ClientMenus.name(screen);
        if (menu == null) return List.of();
        String parent = MenuNames.parentCategory(menu);
        boolean isContainer = MenuNames.CONTAINER_NAMES.contains(menu);
        List<ActiveOverlay> out = null;
        for (ActiveOverlay ov : OVERLAYS.values()) {
            String target = ov.entry.menu();
            if (target.equals(menu) || (parent != null && target.equals(parent)) || ("any".equals(target) && isContainer)) {
                if (out == null) out = new ArrayList<>(2);
                out.add(ov);
            }
        }
        return out == null ? List.of() : out;
    }

    // =========================================================================
    // РЕНДЕР ПОВЕРХ ВАНИЛЬНОГО ЭКРАНА
    // =========================================================================

    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        List<ActiveOverlay> list = matchingOverlays(screen);
        if (list.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        GuiGraphics g = event.getGuiGraphics();
        int sw = screen.width;
        int sh = screen.height;
        int mx = event.getMouseX();
        int my = event.getMouseY();

        g.flush();
        com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        g.pose().pushPose();
        g.pose().translate(0f, 0f, 380f);

        ItemStack hoveredItem = ItemStack.EMPTY;
        String hoveredTip = null;
        float z = 0f;

        long nowMs = System.currentTimeMillis();
        long nowNs = System.nanoTime();
        for (ActiveOverlay ov : list) {
            String ovScope = "vovr:" + ov.entry.menu() + ":" + ov.entry.id();
            UiAnimEngine.setActiveScope(ovScope);
            ElementRenderer.setAnimKeyPrefix(ovScope + ":");
            try {
                int elIdx = 0;
                for (ScreenElement el : ov.ordered) {
                    elIdx++;
                    if (ScreenMeta.isHidden(el)) continue;
                    ScreenElement renderEl = applyLocalDraft(ov, el);
                    int scroll = renderEl instanceof ListElement le ? ov.scrolls.getOrDefault(el, 0) : 0;

                    UiAnimEngine.AnimConfig animCfg = UiAnimEngine.AnimConfig.from(renderEl);
                    String elId = ScreenMeta.elementId(renderEl);
                    String animKey = ovScope + ":" + (elId.isEmpty() ? ("#" + elIdx) : elId);
                    boolean hovered = hitElement(font, renderEl, sw, sh, mx, my);
                    UiAnimEngine.Transform uiTr = UiAnimEngine.compute(animKey, animCfg, hovered, false, 0L, nowMs, nowNs);
                    if (uiTr.alpha() <= 0.005f) continue;

                    int[] eb = elementBounds(font, renderEl, sw, sh);
                    g.pose().pushPose();
                    g.pose().translate(0f, 0f, z);
                    if (uiTr.hasMatrix()) {
                        UiAnimEngine.applyMatrix(g, uiTr, eb[0] + eb[2] * 0.5f, eb[1] + eb[3] * 0.5f);
                    }
                    boolean changedAlpha = uiTr.alpha() < 0.995f;
                    if (changedAlpha) {
                        ElementRenderer.setAlphaMultiplier(uiTr.alpha());
                        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, uiTr.alpha());
                    }
                    try {
                        if (renderEl instanceof ButtonElement btn) {
                            renderOverlayButton(g, font, btn, sw, sh, mx, my);
                        } else if (renderEl instanceof InputElement in) {
                            renderOverlayInput(g, font, in, ov, el == focusedInputEl, sw, sh, mx, my);
                        } else {
                            ItemStack st = ElementRenderer.render(g, font, renderEl, sw, sh, mx, my, scroll);
                            if (!st.isEmpty()) hoveredItem = st;
                        }
                        UiAnimEngine.drawPostOverlay(g, animCfg.hoverAnim(), animCfg.idleAnim(),
                                ScreenMeta.isNanoVg(renderEl), eb[0], eb[1], eb[2], eb[3],
                                0xFFFFFFFF, uiTr, nowNs, ElementRenderer.drawsItem(renderEl));
                    } finally {
                        if (changedAlpha) {
                            ElementRenderer.setAlphaMultiplier(1f);
                            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                        }
                        g.pose().popPose();
                    }

                    String tip = ScreenMeta.elementTooltip(el);
                    if (!tip.isEmpty() && hovered) {
                        hoveredTip = tip;
                    }
                    float zStep = ElementRenderer.drawsItem(renderEl) ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP;
                    z = Math.min(z + zStep, 300f);
                }
            } finally {
                ElementRenderer.setAnimKeyPrefix("");
                UiAnimEngine.clearActiveScope();
            }
        }

        if (!hoveredItem.isEmpty()) {
            g.renderTooltip(font, hoveredItem, mx, my);
        } else if (hoveredTip != null && !hoveredTip.isEmpty()) {
            List<net.minecraft.network.chat.Component> lines = new ArrayList<>();
            for (String part : hoveredTip.split("\\\\n|\\n")) {
                lines.add(com.scriptcraft.util.TextFormat.format(part));
            }
            g.renderComponentTooltip(font, lines, mx, my);
        }

        g.pose().popPose();
    }

    private static void renderOverlayButton(GuiGraphics g, Font font, ButtonElement btn,
                                            int sw, int sh, int mx, int my) {
        int bw = btn.layout().width() > 0 ? btn.layout().width() : 100;
        int bh = btn.layout().height() > 0 ? btn.layout().height() : 20;
        int bx = btn.layout().anchor().resolveX(sw, bw, btn.layout().x());
        int by = btn.layout().anchor().resolveY(sh, bh, btn.layout().y());
        boolean disabled = ScreenMeta.isDisabled(btn);
        boolean hovered = !disabled && mx >= bx && mx < bx + bw && my >= by && my < by + bh;
        boolean nano = ScreenMeta.isNanoVg(btn);
        ScreenMeta.BoxStyle style = ScreenMeta.boxStyle(btn);

        if (nano) {
            int bg = disabled ? 0xAA161D2B
                    : (style != null && (style.bg() >>> 24) != 0 ? style.bg()
                    : (hovered ? 0xEE1E3252 : 0xDD111A2B));
            int grad = disabled ? 0xAA101622
                    : (style != null && style.grad() != 0 ? style.grad()
                    : (hovered ? 0xEE172640 : 0xDD0C1220));
            int brd = disabled ? 0x66334155
                    : (style != null && style.border() != 0 ? style.border()
                    : (hovered ? 0xFF38BDF8 : 0xAA3B547A));
            int rad = style != null && style.radius() > 0 ? style.radius() : 5;
            NanoVgEngine.drawNanoBox(g, bx, by, bw, bh, bg, grad, brd,
                    style != null && style.horiz(), style != null ? style.borderW() : 1,
                    rad, style == null || style.shadow(), style != null && style.blur());
        } else {
            int bg = disabled ? 0xFF282828 : (hovered ? 0xFF4B6596 : 0xFF3A3E4A);
            int brd = disabled ? 0xFF1A1A1A : (hovered ? 0xFFFFFFFF : 0xFF111111);
            g.fill(bx, by, bx + bw, by + bh, bg);
            g.fill(bx, by, bx + bw, by + 1, brd);
            g.fill(bx, by + bh - 1, bx + bw, by + bh, brd);
            g.fill(bx, by, bx + 1, by + bh, brd);
            g.fill(bx + bw - 1, by, bx + bw, by + bh, brd);
        }

        String label = ElementRenderer.codes(ElementRenderer.placeholders(btn.label(), null, 0, 0));
        String fnt = ScreenMeta.fontName(btn);
        int fsz = ScreenMeta.fontSize(btn);
        int textCol = disabled ? 0xFF7A8191 : (btn.layout().color() != 0 ? btn.layout().color() : 0xFFFFFFFF);
        NanoVgEngine.drawAlignedText(g, font, fnt, fsz, label, bx + 3, by, Math.max(4, bw - 6), bh,
                ScreenMeta.ALIGN_CENTER, ScreenMeta.VALIGN_MIDDLE, 0, textCol, true);
    }

    private static void renderOverlayInput(GuiGraphics g, Font font, InputElement in, ActiveOverlay ov,
                                           boolean focused, int sw, int sh, int mx, int my) {
        int bw = in.layout().width() > 0 ? in.layout().width() : InputElement.DEFAULT_WIDTH;
        int bh = in.layout().height() > 0 ? in.layout().height() : InputElement.DEFAULT_HEIGHT;
        int bx = in.layout().anchor().resolveX(sw, bw, in.layout().x());
        int by = in.layout().anchor().resolveY(sh, bh, in.layout().y());
        boolean nano = ScreenMeta.isNanoVg(in);
        int bg = 0xE60B111E;
        int brd = focused ? 0xFF38BDF8 : 0x99475569;
        if (nano) {
            NanoVgEngine.drawNanoBox(g, bx, by, bw, bh, bg, 0, brd, false, 1, 4, false, false);
        } else {
            g.fill(bx, by, bx + bw, by + bh, bg);
            g.fill(bx, by, bx + bw, by + 1, brd);
            g.fill(bx, by + bh - 1, bx + bw, by + bh, brd);
            g.fill(bx, by, bx + 1, by + bh, brd);
            g.fill(bx + bw - 1, by, bx + bw, by + bh, brd);
        }
        String id = ScreenMeta.elementId(in);
        String val = id.isEmpty() ? in.value() : ov.inputDrafts.getOrDefault(id, in.value());
        boolean empty = val.isEmpty();
        String shown = empty ? ElementRenderer.codes(in.placeholder()) : val;
        if (focused && (System.currentTimeMillis() / 500L) % 2 == 0) {
            shown = empty ? "|" : (val + "|");
        }
        int col = empty && !focused ? 0xFF7A8599 : (in.layout().color() != 0 ? in.layout().color() : 0xFFFFFFFF);
        String clipped = font.plainSubstrByWidth(shown, Math.max(8, bw - 8));
        g.drawString(font, clipped, bx + 4, by + (bh - 8) / 2, col, false);
    }

    private static ScreenElement applyLocalDraft(ActiveOverlay ov, ScreenElement el) {
        String id = ScreenMeta.elementId(el);
        if (id.isEmpty()) return el;
        if (el instanceof SliderElement sl && ov.sliderValues.containsKey(id)) {
            return sl.withValue(ov.sliderValues.get(id));
        }
        if (el instanceof ToggleElement tg && ov.toggleValues.containsKey(id)) {
            return tg.withValue(ov.toggleValues.get(id));
        }
        return el;
    }

    // =========================================================================
    // МЫШЬ, СКРОЛЛ И КЛАВИАТУРА (ПЕРЕХВАТЫВАЕМ ТОЛЬКО КЛИКИ ПО ОВЕРЛЕЮ!)
    // =========================================================================

    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        List<ActiveOverlay> list = matchingOverlays(screen);
        if (list.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int sw = screen.width, sh = screen.height;
        double mx = event.getMouseX(), my = event.getMouseY();
        int button = event.getButton();

        // Проверяем элементы в обратном порядке (верхний слой первым)
        for (int oi = list.size() - 1; oi >= 0; oi--) {
            ActiveOverlay ov = list.get(oi);
            for (int ei = ov.ordered.size() - 1; ei >= 0; ei--) {
                ScreenElement el = ov.ordered.get(ei);
                if (ScreenMeta.isHidden(el) || ScreenMeta.isDisabled(el)) continue;

                if (el instanceof ButtonElement btn && hitElement(font, btn, sw, sh, mx, my)) {
                    if (button == 0) {
                        focusedInputEl = null;
                        focusedInputOverlay = null;
                        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
                        triggerAction(mc, ov, btn.action());
                        event.setCanceled(true);
                        return;
                    }
                } else if (el instanceof InputElement in && hitElement(font, in, sw, sh, mx, my)) {
                    focusedInputOverlay = ov;
                    focusedInputEl = in;
                    event.setCanceled(true);
                    return;
                } else if (el instanceof SliderElement sl && hitElement(font, sl, sw, sh, mx, my)) {
                    if (button == 0) {
                        draggingSliderOverlay = ov;
                        draggingSliderEl = sl;
                        updateSliderAt(ov, sl, sw, sh, mx, true);
                        event.setCanceled(true);
                        return;
                    }
                } else if (el instanceof ToggleElement tg && hitElement(font, tg, sw, sh, mx, my)) {
                    if (button == 0) {
                        String id = ScreenMeta.elementId(tg);
                        boolean next = !ov.toggleValues.getOrDefault(id, tg.value());
                        if (!id.isEmpty()) {
                            ov.toggleValues.put(id, next);
                            ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_TOGGLE,
                                    id + "\0" + next + "\0" + ov.entry.id()));
                        }
                        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
                        if (!ScreenMeta.rawAction(tg.action()).isEmpty()) {
                            triggerAction(mc, ov, tg.action());
                        }
                        event.setCanceled(true);
                        return;
                    }
                } else if (el instanceof ListElement le && hitElement(font, le, sw, sh, mx, my)) {
                    if (button == 0) {
                        int dragScroll = ElementRenderer.listScrollbarDrag(font, le, sw, sh, mx, my, false);
                        if (dragScroll >= 0) {
                            ov.scrolls.put(le, dragScroll);
                            draggingListOverlay = ov;
                            draggingListEl = le;
                            event.setCanceled(true);
                            return;
                        }
                        int curScroll = ov.scrolls.getOrDefault(le, 0);
                        String hitAct = ElementRenderer.clickAction(font, le, sw, sh, mx, my, curScroll);
                        if (hitAct != null) {
                            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
                            triggerAction(mc, ov, hitAct);
                        }
                        event.setCanceled(true);
                        return;
                    }
                } else if (hitElement(font, el, sw, sh, mx, my)) {
                    String act = elementAction(el);
                    if (act != null && !ScreenMeta.rawAction(act).isEmpty() && button == 0) {
                        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
                        triggerAction(mc, ov, act);
                        event.setCanceled(true);
                        return;
                    }
                }
            }
        }
        // Клик вне поля ввода оверлея — снимаем фокус, но позволяем ванильному экрану обработать клик!
        focusedInputEl = null;
        focusedInputOverlay = null;
    }

    public static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (draggingSliderEl != null) {
            if (draggingSliderOverlay != null) {
                updateSliderAt(draggingSliderOverlay, draggingSliderEl, event.getScreen().width, event.getScreen().height, event.getMouseX(), true);
            }
            draggingSliderEl = null;
            draggingSliderOverlay = null;
            event.setCanceled(true);
        }
        if (draggingListEl != null) {
            draggingListEl = null;
            draggingListOverlay = null;
            event.setCanceled(true);
        }
    }

    public static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (draggingSliderEl != null && draggingSliderOverlay != null) {
            updateSliderAt(draggingSliderOverlay, draggingSliderEl, event.getScreen().width, event.getScreen().height, event.getMouseX(), false);
            event.setCanceled(true);
            return;
        }
        if (draggingListEl != null && draggingListOverlay != null) {
            int sc = ElementRenderer.listScrollbarDrag(Minecraft.getInstance().font, draggingListEl,
                    event.getScreen().width, event.getScreen().height, event.getMouseX(), event.getMouseY(), true);
            if (sc >= 0) {
                draggingListOverlay.scrolls.put(draggingListEl, sc);
            }
            event.setCanceled(true);
        }
    }

    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        Screen screen = event.getScreen();
        List<ActiveOverlay> list = matchingOverlays(screen);
        if (list.isEmpty()) return;
        Font font = Minecraft.getInstance().font;
        int sw = screen.width, sh = screen.height;
        double mx = event.getMouseX(), my = event.getMouseY();
        for (int oi = list.size() - 1; oi >= 0; oi--) {
            ActiveOverlay ov = list.get(oi);
            for (int ei = ov.ordered.size() - 1; ei >= 0; ei--) {
                ScreenElement el = ov.ordered.get(ei);
                if (el instanceof ListElement le && !ScreenMeta.isHidden(le) && hitElement(font, le, sw, sh, mx, my)) {
                    int max = ElementRenderer.listMaxScroll(font, le, sw, sh);
                    if (max > 0) {
                        int cur = ov.scrolls.getOrDefault(le, 0);
                        int step = Math.max(12, le.rowHeight());
                        int next = Math.max(0, Math.min(max, cur - (int) Math.round(event.getScrollDelta() * step)));
                        ov.scrolls.put(le, next);
                    }
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }

    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (focusedInputEl == null || focusedInputOverlay == null) return;
        int key = event.getKeyCode();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            focusedInputEl = null;
            focusedInputOverlay = null;
            event.setCanceled(true);
            return;
        }
        String id = ScreenMeta.elementId(focusedInputEl);
        String cur = id.isEmpty() ? "" : focusedInputOverlay.inputDrafts.getOrDefault(id, focusedInputEl.value());
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (!cur.isEmpty() && !id.isEmpty()) {
                String next = cur.substring(0, cur.length() - 1);
                focusedInputOverlay.inputDrafts.put(id, next);
                ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_INPUT,
                        id + "\0" + next + "\0" + focusedInputOverlay.entry.id()));
            }
            event.setCanceled(true);
        } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            if (!id.isEmpty()) {
                ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_INPUT,
                        id + "\0" + cur + "\0" + focusedInputOverlay.entry.id()));
            }
            if (!ScreenMeta.rawAction(focusedInputEl.action()).isEmpty()) {
                triggerAction(Minecraft.getInstance(), focusedInputOverlay, focusedInputEl.action());
            }
            event.setCanceled(true);
        } else {
            // Блокируем закрытие ванильного инвентаря по клавише E, пока печатаем в поле оверлея!
            event.setCanceled(true);
        }
    }

    public static void onCharTyped(ScreenEvent.CharacterTyped.Pre event) {
        if (focusedInputEl == null || focusedInputOverlay == null) return;
        char c = event.getCodePoint();
        if (c < 32) return;
        String id = ScreenMeta.elementId(focusedInputEl);
        if (!id.isEmpty()) {
            String cur = focusedInputOverlay.inputDrafts.getOrDefault(id, focusedInputEl.value());
            if (cur.length() < Math.max(1, focusedInputEl.maxLength())) {
                String next = cur + c;
                focusedInputOverlay.inputDrafts.put(id, next);
                ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_INPUT,
                        id + "\0" + next + "\0" + focusedInputOverlay.entry.id()));
            }
        }
        event.setCanceled(true);
    }

    private static void updateSliderAt(ActiveOverlay ov, SliderElement sl, int sw, int sh, double mx, boolean forceSend) {
        int bw = sl.layout().width() > 0 ? sl.layout().width() : SliderElement.DEFAULT_WIDTH;
        int bx = sl.layout().anchor().resolveX(sw, bw, sl.layout().x());
        double norm = Math.max(0.0, Math.min(1.0, (mx - bx) / Math.max(1.0, bw)));
        double val = sl.min() + norm * (sl.max() - sl.min());
        if (sl.step() > 0) {
            val = Math.round(val / sl.step()) * sl.step();
        }
        val = Math.max(sl.min(), Math.min(sl.max(), val));
        String id = ScreenMeta.elementId(sl);
        if (!id.isEmpty()) {
            ov.sliderValues.put(id, val);
            long now = System.currentTimeMillis();
            if (forceSend || now - lastSliderSendMs >= 65L) {
                lastSliderSendMs = now;
                ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_SLIDER,
                        id + "\0" + String.format(Locale.ROOT, "%.3f", val) + "\0" + ov.entry.id()));
            }
        }
    }

    private static void triggerAction(Minecraft mc, ActiveOverlay ov, String packedAction) {
        if (packedAction == null || packedAction.isEmpty()) return;
        String raw = ScreenMeta.rawAction(packedAction);
        boolean keepOpen = ScreenMeta.unpack(packedAction).keepOpen();
        if (raw.startsWith("vanilla:")) {
            ClientMenus.openVanilla(raw.substring(8));
            return;
        }
        if ("close".equalsIgnoreCase(raw)) {
            mc.setScreen(null);
            return;
        }
        if (!keepOpen && !raw.isEmpty()) {
            // Для оверлеев по умолчанию не закрываем ванильное меню, если действие — функция/команда; закрываем только если явно попросили close
        }
        if (raw.startsWith("fn:")) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.FUNC, raw.substring(3)));
        } else if (!raw.isEmpty() && mc.player != null && mc.player.connection != null) {
            String cmd = raw.startsWith("/") ? raw.substring(1) : raw;
            mc.player.connection.sendCommand(cmd);
        }
    }

    private static int[] elementBounds(Font font, ScreenElement el, int sw, int sh) {
        int bw, bh;
        if (el instanceof ButtonElement b) {
            bw = b.layout().width() > 0 ? b.layout().width() : 100;
            bh = b.layout().height() > 0 ? b.layout().height() : 20;
        } else if (el instanceof InputElement in) {
            bw = in.layout().width() > 0 ? in.layout().width() : InputElement.DEFAULT_WIDTH;
            bh = in.layout().height() > 0 ? in.layout().height() : InputElement.DEFAULT_HEIGHT;
        } else if (el instanceof SliderElement sl) {
            bw = sl.layout().width() > 0 ? sl.layout().width() : SliderElement.DEFAULT_WIDTH;
            bh = sl.layout().height() > 0 ? sl.layout().height() : SliderElement.DEFAULT_HEIGHT;
        } else if (el instanceof ToggleElement tg) {
            bw = tg.layout().width() > 0 ? tg.layout().width() : ToggleElement.DEFAULT_WIDTH;
            bh = tg.layout().height() > 0 ? tg.layout().height() : ToggleElement.DEFAULT_HEIGHT;
        } else if (el instanceof ListElement le) {
            bw = le.layout().width() > 0 ? le.layout().width() : 160;
            bh = le.layout().height() > 0 ? le.layout().height() : 120;
        } else if (el instanceof TextElement te) {
            bw = te.layout().width() > 0 ? te.layout().width() : Math.max(12, font.width(ElementRenderer.codes(te.text())));
            bh = te.layout().height() > 0 ? te.layout().height() : 10;
        } else {
            bw = el.layout().width() > 0 ? el.layout().width() : 20;
            bh = el.layout().height() > 0 ? el.layout().height() : 20;
        }
        int bx = el.layout().anchor().resolveX(sw, bw, el.layout().x());
        int by = el.layout().anchor().resolveY(sh, bh, el.layout().y());
        return new int[]{bx, by, bw, bh};
    }

    private static boolean hitElement(Font font, ScreenElement el, int sw, int sh, double mx, double my) {
        int[] b = elementBounds(font, el, sw, sh);
        return mx >= b[0] && mx < b[0] + b[2] && my >= b[1] && my < b[1] + b[3];
    }

    @Nullable
    private static String elementAction(ScreenElement el) {
        if (el instanceof TextElement t) return t.action();
        if (el instanceof ImageElement i) return i.action();
        if (el instanceof SlotElement s) return s.action();
        if (el instanceof EntityElement e) return e.action();
        return null;
    }
}
