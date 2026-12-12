package com.scriptcraft.client;

import com.scriptcraft.network.InputPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.InputElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.ScreenDescription;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.SliderElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.screen.ToggleElement;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Экран, построенный по описанию из скрипта.
 * Поддерживает:
 * - динамическое обновление элементов на лету без пересоздания экрана (applyUpdate);
 * - интерактивные контролы: input (текстовое поле), slider (ползунок), toggle (тумблер/чекбокс);
 * - тултипы (tooltip "...") для любых элементов;
 * - keep open, горячие клавиши элементов (key w / hotkey space) и клавиатурные события (press / release / hold).
 */
@OnlyIn(Dist.CLIENT)
public class ScriptScreen extends Screen {
    private ScreenDescription description;
    private List<ScreenElement> ordered;
    private final Map<ScreenElement, Button> buttons = new IdentityHashMap<>();
    private final Map<ScreenElement, EditBox> inputs = new IdentityHashMap<>();
    private final Map<String, String> inputDrafts = new LinkedHashMap<>();
    private final Map<String, Double> sliderValues = new LinkedHashMap<>();
    private final Map<String, Boolean> toggleValues = new LinkedHashMap<>();
    private SliderElement draggingSlider;
    private ListElement draggingListScroll;
    private long lastSliderSendMs;
    private final Map<ListElement, Integer> scroll = new IdentityHashMap<>();
    private final Map<Integer, String> heldKeys = new LinkedHashMap<>();
    private final Map<String, ActiveTween> tweens = new LinkedHashMap<>();
    private String lastHoverKey = "";
    private boolean serverClosed;
    private long closingStartedMs = 0L;
    private int closingMaxOutMs = 0;
    private boolean closingAnimDone = false;
    private float uiScale = 1.0f;
    private int virtualW = 480;
    private int virtualH = 270;

    private void updateResponsiveMetrics() {
        int sw = Math.max(1, this.width);
        int sh = Math.max(1, this.height);
        this.uiScale = ElementRenderer.computeResponsiveScale(this.font, description.elements(), sw, sh, false);
        if (this.uiScale == 1.0f) {
            this.virtualW = sw;
            this.virtualH = sh;
        } else {
            this.virtualW = Math.max(1, Math.round(sw / this.uiScale));
            this.virtualH = Math.max(1, Math.round(sh / this.uiScale));
        }
    }

    private double toVirtualXd(double mx) {
        return this.width > 0 ? mx * ((double) this.virtualW / (double) this.width) : mx;
    }

    private double toVirtualYd(double my) {
        return this.height > 0 ? my * ((double) this.virtualH / (double) this.height) : my;
    }

    private record ActiveTween(float fromX, float fromY, float toX, float toY, long startMs, int durationMs) {
        float progress(long nowMs) {
            if (durationMs <= 0) return 1f;
            float t = Math.max(0f, Math.min(1f, (nowMs - startMs) / (float) durationMs));
            return durationMs <= 200 ? t : 1f - (1f - t) * (1f - t);
        }

        float curX(long nowMs) {
            return fromX + (toX - fromX) * progress(nowMs);
        }

        float curY(long nowMs) {
            return fromY + (toY - fromY) * progress(nowMs);
        }

        boolean done(long nowMs) {
            return nowMs - startMs >= durationMs;
        }
    }

    public ScriptScreen(ScreenDescription description) {
        super(Component.literal(description.title()));
        this.description = description;
        this.ordered = ElementRenderer.sortedByLayer(description.elements(), e -> e.layout().layer());
        seedLocalControls(description.elements(), true);
    }

    private void seedLocalControls(List<ScreenElement> elements, boolean overwrite) {
        for (ScreenElement e : elements) {
            String id = ScreenMeta.elementId(e);
            if (id.isEmpty()) continue;
            if (e instanceof InputElement in && (overwrite || !inputDrafts.containsKey(id))) {
                inputDrafts.put(id, in.value());
            } else if (e instanceof SliderElement sl && (overwrite || !sliderValues.containsKey(id))) {
                sliderValues.put(id, sl.value());
            } else if (e instanceof ToggleElement tg && (overwrite || !toggleValues.containsKey(id))) {
                toggleValues.put(id, tg.value());
            }
        }
    }

    public String titleText() {
        return description.title();
    }

    public void markServerClosed() {
        this.serverClosed = true;
    }

    /**
     * Быстрое дельта-обновление: заменяет только пришедшие по id элементы без пересылки всего экрана
     * и без пересоздания кнопок/полей ввода, если они не менялись.
     */
    public void applyDelta(List<ScreenElement> delta) {
        applyDelta(delta, this.description.dimBackground());
    }

    public void applyDelta(List<ScreenElement> delta, boolean nextDim) {
        if (delta == null || delta.isEmpty()) {
            if (this.description.dimBackground() != nextDim) {
                this.description = new ScreenDescription(this.description.title(), this.description.elements(), nextDim);
            }
            return;
        }
        List<ScreenElement> merged = new ArrayList<>(this.description.elements());
        Map<String, Integer> idxById = new LinkedHashMap<>(merged.size() * 2);
        for (int i = 0; i < merged.size(); i++) {
            String eid = ScreenMeta.elementId(merged.get(i));
            if (!eid.isEmpty()) {
                idxById.putIfAbsent(eid.toLowerCase(Locale.ROOT), i);
            }
        }
        long nowMs = System.currentTimeMillis();
        boolean widgetsAffected = false;
        boolean layerChanged = false;
        for (ScreenElement nextEl : delta) {
            String eid = ScreenMeta.elementId(nextEl);
            if (eid.isEmpty()) {
                continue;
            }
            String key = eid.toLowerCase(Locale.ROOT);
            Integer idx = idxById.get(key);
            if (idx != null) {
                ScreenElement oldEl = merged.get(idx);
                if (oldEl.layout().layer() != nextEl.layout().layer()) {
                    layerChanged = true;
                }
                int durMs = ScreenMeta.tweenMs(nextEl);
                if (durMs > 0) {
                    ActiveTween active = tweens.get(eid);
                    float fromX = (active != null && !active.done(nowMs)) ? active.curX(nowMs) : oldEl.layout().x();
                    float fromY = (active != null && !active.done(nowMs)) ? active.curY(nowMs) : oldEl.layout().y();
                    tweens.put(eid, new ActiveTween(fromX, fromY, nextEl.layout().x(), nextEl.layout().y(), nowMs, durMs));
                } else if (oldEl.layout().x() != nextEl.layout().x() || oldEl.layout().y() != nextEl.layout().y()) {
                    tweens.remove(eid);
                }
                merged.set(idx, nextEl);
                if (oldEl instanceof ButtonElement || nextEl instanceof ButtonElement
                        || oldEl instanceof InputElement || nextEl instanceof InputElement) {
                    widgetsAffected = true;
                }
            } else {
                idxById.put(key, merged.size());
                merged.add(nextEl);
                layerChanged = true;
                if (nextEl instanceof ButtonElement || nextEl instanceof InputElement) {
                    widgetsAffected = true;
                }
            }
            if (nextEl instanceof InputElement in) {
                inputDrafts.put(eid, in.value());
            } else if (nextEl instanceof SliderElement sl) {
                if (draggingSlider == null || !eid.equals(ScreenMeta.elementId(draggingSlider))) {
                    sliderValues.put(eid, sl.value());
                }
            } else if (nextEl instanceof ToggleElement tg) {
                toggleValues.put(eid, tg.value());
            }
        }
        this.description = new ScreenDescription(this.description.title(), merged, nextDim);
        if (layerChanged) {
            this.ordered = ElementRenderer.sortedByLayer(merged, e -> e.layout().layer());
        } else {
            // Быстрая замена на месте в ordered без пересортировки
            Map<String, ScreenElement> deltaByKey = new LinkedHashMap<>(delta.size() * 2);
            for (ScreenElement e : delta) {
                String eid = ScreenMeta.elementId(e);
                if (!eid.isEmpty()) {
                    deltaByKey.put(eid.toLowerCase(Locale.ROOT), e);
                }
            }
            List<ScreenElement> nextOrdered = new ArrayList<>(this.ordered.size());
            for (ScreenElement cur : this.ordered) {
                String eid = ScreenMeta.elementId(cur);
                ScreenElement rep = eid.isEmpty() ? null : deltaByKey.get(eid.toLowerCase(Locale.ROOT));
                nextOrdered.add(rep != null ? rep : cur);
            }
            this.ordered = nextOrdered;
        }
        int prevVw = this.virtualW;
        int prevVh = this.virtualH;
        updateResponsiveMetrics();
        if (widgetsAffected || prevVw != this.virtualW || prevVh != this.virtualH) {
            String focusedInputId = null;
            int focusedCursor = 0;
            for (Map.Entry<ScreenElement, EditBox> entry : inputs.entrySet()) {
                if (entry.getValue().isFocused()) {
                    focusedInputId = ScreenMeta.elementId(entry.getKey());
                    focusedCursor = entry.getValue().getCursorPosition();
                    break;
                }
            }
            rebuildWidgets(focusedInputId, focusedCursor);
        }
    }

    public void applyUpdate(ScreenDescription next) {
        String focusedInputId = null;
        int focusedCursor = 0;
        for (Map.Entry<ScreenElement, EditBox> entry : inputs.entrySet()) {
            if (entry.getValue().isFocused()) {
                focusedInputId = ScreenMeta.elementId(entry.getKey());
                focusedCursor = entry.getValue().getCursorPosition();
                break;
            }
        }
        Map<String, Integer> prevScrollByKey = new LinkedHashMap<>();
        Map<String, Integer> prevRowsByKey = new LinkedHashMap<>();
        for (ScreenElement element : ordered) {
            if (element instanceof ListElement list) {
                String k = listKey(list);
                prevRowsByKey.put(k, list.rows().size());
                if (scroll.containsKey(list)) {
                    prevScrollByKey.put(k, scroll.get(list));
                }
            }
        }
        long nowMs = System.currentTimeMillis();
        Map<String, float[]> prevPosById = new LinkedHashMap<>();
        for (ScreenElement element : ordered) {
            String eid = ScreenMeta.elementId(element);
            if (!eid.isEmpty()) {
                ActiveTween active = tweens.get(eid);
                if (active != null && !active.done(nowMs)) {
                    prevPosById.put(eid, new float[]{active.curX(nowMs), active.curY(nowMs)});
                } else {
                    prevPosById.put(eid, new float[]{element.layout().x(), element.layout().y()});
                }
            }
        }
        this.description = next;
        this.ordered = ElementRenderer.sortedByLayer(next.elements(), e -> e.layout().layer());
        for (ScreenElement e : next.elements()) {
            String eid = ScreenMeta.elementId(e);
            if (eid.isEmpty()) continue;
            int durMs = ScreenMeta.tweenMs(e);
            if (durMs > 0) {
                float[] prev = prevPosById.get(eid);
                if (prev != null) {
                    tweens.put(eid, new ActiveTween(prev[0], prev[1], e.layout().x(), e.layout().y(), nowMs, durMs));
                }
            }
        }
        // Обновляем локальные значения для изменённых с сервера контролов, кроме активного поля ввода
        for (ScreenElement e : next.elements()) {
            String id = ScreenMeta.elementId(e);
            if (id.isEmpty()) continue;
            if (e instanceof InputElement in) {
                if (!id.equals(focusedInputId)) {
                    inputDrafts.put(id, in.value());
                }
            } else if (e instanceof SliderElement sl) {
                if (draggingSlider == null || !id.equals(ScreenMeta.elementId(draggingSlider))) {
                    sliderValues.put(id, sl.value());
                }
            } else if (e instanceof ToggleElement tg) {
                toggleValues.put(id, tg.value());
            }
        }
        updateResponsiveMetrics();
        scroll.clear();
        for (ScreenElement element : ordered) {
            if (element instanceof ListElement list) {
                String k = listKey(list);
                Integer prevRows = prevRowsByKey.get(k);
                int max = ElementRenderer.listMaxScroll(this.font, list, this.virtualW, this.virtualH);
                if (prevRows != null && list.rows().size() > prevRows) {
                    // При добавлении новых строк (например, в чате) прокручиваем список к концу
                    scroll.put(list, max);
                } else {
                    Integer s = prevScrollByKey.get(k);
                    if (s != null) {
                        scroll.put(list, Math.max(0, Math.min(max, s)));
                    }
                }
            }
        }
        rebuildWidgets(focusedInputId, focusedCursor);
    }

    private static String listKey(ListElement list) {
        Layout l = list.layout();
        return ScreenMeta.elementId(list) + ":" + l.x() + ":" + l.y() + ":" + l.anchor().name();
    }

    /** Рисует универсальный полупрозрачный круг радиуса R с пунктирным контуром поверх экрана (hover_circle). */
    private static void drawHoverCircle(GuiGraphics g, int cx, int cy, int r, int rgb) {
        if (r <= 0) return;
        int fillCol = 0x22000000 | (rgb & 0x00FFFFFF);
        int rimCol = 0xC8000000 | (rgb & 0x00FFFFFF);
        // Мягкая заливка круга горизонтальными сканлайнами (шаг 2px для скорости)
        for (int dy = -r; dy <= r; dy += 2) {
            int dx = (int) Math.sqrt(Math.max(0, r * r - dy * dy));
            g.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 2, fillCol);
        }
        // Чёткий пунктирный контур (72 сегмента)
        int segs = Math.max(36, Math.min(96, r));
        for (int i = 0; i < segs; i++) {
            if ((i & 1) == 1) continue;
            double a = (2.0 * Math.PI * i) / segs;
            int px = cx + (int) Math.round(Math.cos(a) * r);
            int py = cy + (int) Math.round(Math.sin(a) * r);
            g.fill(px - 1, py - 1, px + 1, py + 1, rimCol);
        }
        // Засечки по сторонам света
        int tickCol = 0xDDFFFFFF;
        g.fill(cx, cy - r - 2, cx + 1, cy - r + 4, tickCol);
        g.fill(cx, cy + r - 3, cx + 1, cy + r + 3, tickCol);
        g.fill(cx - r - 2, cy, cx - r + 4, cy + 1, tickCol);
        g.fill(cx + r - 3, cy, cx + r + 3, cy + 1, tickCol);
    }

    @Override
    protected void init() {
        rebuildWidgets(null, 0);
    }

    private void rebuildWidgets(String restoreFocusId, int restoreCursor) {
        updateResponsiveMetrics();
        clearWidgets();
        buttons.clear();
        inputs.clear();
        for (ScreenElement element : description.elements()) {
            if (ScreenMeta.isHidden(element)) {
                continue;
            }
            if (element instanceof ButtonElement button) {
                Layout l = button.layout();
                boolean full = ScreenMeta.isFullscreen(button);
                int w = full ? this.virtualW : (l.width() > 0 ? l.width() : 100);
                int h = full ? this.virtualH : (l.height() > 0 ? l.height() : 20);
                int x = full ? 0 : l.anchor().resolveX(this.virtualW, w, l.x());
                int y = full ? 0 : l.anchor().resolveY(this.virtualH, h, l.y());
                ScreenMeta.BoxStyle btnStyle = ScreenMeta.boxStyle(button);
                boolean btnNano = ScreenMeta.isNanoVg(button);
                String btnFont = ScreenMeta.fontName(button);
                byte btnHa = ScreenMeta.hAlign(button);
                byte btnVa = ScreenMeta.vAlign(button);
                int btnWrap = ScreenMeta.wrapWidth(button);
                String btnTextAnim = ScreenMeta.textAnim(button);
                boolean customBtnText = !btnFont.isEmpty() || btnHa != ScreenMeta.ALIGN_AUTO
                        || btnVa != ScreenMeta.VALIGN_AUTO || btnWrap > 0 || !btnTextAnim.isEmpty();
                Button widget;
                if (btnStyle != null || btnNano || customBtnText) {
                    int txtCol = (l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFFFFFFFF : (0xFF000000 | (l.color() & 0x00FFFFFF));
                    Component vanillaComp = !btnTextAnim.isEmpty() ? Component.empty() : Component.literal(button.label());
                    widget = new Button(x, y, w, h, vanillaComp, b -> onButton(button), s -> s.get()) {
                        @Override
                        protected void renderWidget(GuiGraphics g, int mx, int my, float pt) {
                            if (btnNano) {
                                NanoVgEngine.drawNanoButton(g, getX(), getY(), getWidth(), getHeight(), l.color(), btnStyle, isHoveredOrFocused(), !active);
                            } else if (btnStyle != null) {
                                ElementRenderer.renderBoxStyle(g, btnStyle, getX(), getY(), getWidth(), getHeight(), 0xFF3B4252, isHoveredOrFocused());
                            } else {
                                super.renderWidget(g, mx, my, pt);
                                if (btnTextAnim.isEmpty()) {
                                    return;
                                }
                            }
                            int col = active ? ((btnNano && l.color() != 0 && l.color() != 0xFFFFFFFF && btnStyle == null) ? 0xFFFFFFFF : txtCol) : 0xFFA0A0A0;
                            byte ha = btnHa == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : btnHa;
                            byte va = btnVa == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : btnVa;
                            if (!btnTextAnim.isEmpty()) {
                                String tKey = "sbtn:" + ScreenMeta.elementId(button) + ":" + l.x() + ":" + l.y();
                                UiAnimEngine.drawAnimatedAlignedText(g, ScriptScreen.this.font, btnFont, ScreenMeta.fontSize(button), button.label(),
                                        getX() + 4, getY(), Math.max(4, getWidth() - 8), getHeight(),
                                        ha, va, btnWrap, col, true,
                                        tKey, btnTextAnim, ScreenMeta.textAnimSpeed(button), ScreenMeta.textAnimLoop(button), ScreenMeta.animAmp(button));
                            } else {
                                NanoVgEngine.drawAlignedText(g, ScriptScreen.this.font, btnFont, ScreenMeta.fontSize(button), button.label(),
                                        getX() + 4, getY(), Math.max(4, getWidth() - 8), getHeight(),
                                        ha, va, btnWrap, col, true);
                            }
                        }
                    };
                } else {
                    widget = Button.builder(Component.literal(button.label()), b -> onButton(button))
                            .bounds(x, y, w, h)
                            .build();
                }
                widget.active = !ScreenMeta.isDisabled(button);
                buttons.put(element, addWidget(widget));
            } else if (element instanceof InputElement in) {
                Layout l = in.layout();
                boolean full = ScreenMeta.isFullscreen(in);
                int w = full ? this.virtualW : (l.width() > 0 ? l.width() : InputElement.DEFAULT_WIDTH);
                int h = full ? this.virtualH : (l.height() > 0 ? l.height() : InputElement.DEFAULT_HEIGHT);
                int x = full ? 0 : l.anchor().resolveX(this.virtualW, w, l.x());
                int y = full ? 0 : l.anchor().resolveY(this.virtualH, h, l.y());
                String id = ScreenMeta.elementId(in);
                EditBox box = new EditBox(this.font, x, y, w, h, Component.literal(in.placeholder()));
                if (ScreenMeta.boxStyle(in) != null || ScreenMeta.isNanoVg(in)) {
                    box.setBordered(false);
                }
                box.setMaxLength(Math.max(1, Math.min(1024, in.maxLength())));
                box.setEditable(!ScreenMeta.isDisabled(in));
                String val = !id.isEmpty() && inputDrafts.containsKey(id) ? inputDrafts.get(id) : in.value();
                box.setValue(val);
                if (!in.placeholder().isEmpty()) {
                    box.setHint(Component.literal(in.placeholder()));
                }
                if (l.color() != 0xFFFFFFFF && l.color() != 0) {
                    box.setTextColor(l.color() & 0x00FFFFFF);
                }
                box.setResponder(nextText -> {
                    if (!id.isEmpty()) {
                        inputDrafts.put(id, nextText);
                        ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_INPUT, id + "\0" + nextText));
                    }
                });
                if (!id.isEmpty() && id.equals(restoreFocusId)) {
                    box.setFocused(true);
                    box.setCursorPosition(Math.min(restoreCursor, val.length()));
                    setFocused(box);
                }
                inputs.put(element, addWidget(box));
            }
        }
    }

    private boolean hasFocusedInput() {
        for (EditBox box : inputs.values()) {
            if (box.isFocused()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        for (EditBox box : inputs.values()) {
            box.tick();
        }
        if (heldKeys.isEmpty() || this.minecraft == null) {
            return;
        }
        long window = this.minecraft.getWindow().getWindow();
        Iterator<Map.Entry<Integer, String>> it = heldKeys.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, String> entry = it.next();
            int code = entry.getKey();
            String name = entry.getValue();
            if (GLFW.glfwGetKey(window, code) != GLFW.GLFW_PRESS) {
                it.remove();
                if (ClientInput.watchesRelease(name)) {
                    ModNetwork.sendToServer(new InputPacket(InputPacket.KEY_RELEASE, name));
                }
            } else if (ClientInput.watchesHold(name)) {
                ModNetwork.sendToServer(new InputPacket(InputPacket.KEY_HOLD, name));
            }
        }
    }

    @Override
    public void render(GuiGraphics graphics, int rawMouseX, int rawMouseY, float partialTick) {
        if (description.dimBackground()) {
            renderBackground(graphics);
        }
        int prevVw = this.virtualW;
        int prevVh = this.virtualH;
        updateResponsiveMetrics();
        if (prevVw != this.virtualW || prevVh != this.virtualH) {
            rebuildWidgets(null, 0);
        }

        int mouseX = (int) Math.round(toVirtualXd(rawMouseX));
        int mouseY = (int) Math.round(toVirtualYd(rawMouseY));
        boolean scaledCanvas = this.virtualW != this.width || this.virtualH != this.height;
        if (scaledCanvas) {
            graphics.pose().pushPose();
            graphics.pose().scale((float) this.width / (float) this.virtualW, (float) this.height / (float) this.virtualH, 1.0f);
        }

        ItemStack hoveredItem = ItemStack.EMPTY;
        String hoveredTooltip = "";
        ScreenElement hoveredCircleEl = null;
        ElementRenderer.HoverTarget topHoverTarget = null;
        long nowMs = System.currentTimeMillis();
        long nowNs = System.nanoTime();
        if (closingStartedMs > 0L && (nowMs - closingStartedMs) >= closingMaxOutMs) {
            if (scaledCanvas) {
                graphics.pose().popPose();
            }
            closingAnimDone = true;
            super.onClose();
            return;
        }
        boolean exiting = closingStartedMs > 0L;
        long exitElapsed = exiting ? Math.max(0L, nowMs - closingStartedMs) : 0L;

        // Общая анимация всего экрана целиком (enter_anim / idle_anim / exit_anim)
        com.scriptcraft.screen.ScreenAnim scrAnim = description.anim();
        UiAnimEngine.Transform rootTr = UiAnimEngine.Transform.IDENTITY;
        boolean pushedRootAnim = false;
        if (scrAnim != null && !scrAnim.isEmpty()) {
            UiAnimEngine.AnimConfig rootCfg = new UiAnimEngine.AnimConfig(
                    "", scrAnim.enterAnim(), scrAnim.exitAnim(), scrAnim.idleAnim(),
                    scrAnim.inMs(), scrAnim.outMs(), 130, 0, scrAnim.amp(), scrAnim.ease());
            rootTr = UiAnimEngine.compute("scr_root:" + description.title(),
                    rootCfg, false, exiting, exitElapsed, nowMs, nowNs);
            if (rootTr.alpha() <= 0.005f) {
                if (scaledCanvas) {
                    graphics.pose().popPose();
                }
                return;
            }
            if (rootTr.hasMatrix() || rootTr.alpha() < 0.995f) {
                graphics.pose().pushPose();
                pushedRootAnim = true;
                UiAnimEngine.applyMatrix(graphics, rootTr, this.virtualW * 0.5f, this.virtualH * 0.5f);
            }
        }
        float rootAlpha = rootTr.alpha();

        float z = 0f;
        int elIndex = 0;
        for (ScreenElement rawElement : ordered) {
            int curIdx = elIndex++;
            if (ScreenMeta.isHidden(rawElement)) {
                continue;
            }
            ScreenElement element = rawElement;
            String tweenId = ScreenMeta.elementId(rawElement);
            if (ScreenMeta.followsCursor(rawElement)) {
                int cx = mouseX - this.virtualW / 2 + 11;
                int cy = mouseY - this.virtualH / 2 + 11;
                element = ScreenMeta.withPosition(rawElement, cx, cy);
            } else if (!tweenId.isEmpty()) {
                ActiveTween tw = tweens.get(tweenId);
                if (tw != null) {
                    if (tw.done(nowMs)) {
                        tweens.remove(tweenId);
                    } else {
                        element = ScreenMeta.withPosition(rawElement, Math.round(tw.curX(nowMs)), Math.round(tw.curY(nowMs)));
                    }
                }
            }
            boolean hovered = !exiting && ElementRenderer.isHovered(this.font, element, this.virtualW, this.virtualH, mouseX, mouseY);
            UiAnimEngine.AnimConfig animCfg = UiAnimEngine.AnimConfig.from(element);
            String hoverAnim = animCfg.hoverAnim();
            String enterAnim = animCfg.enterAnim();
            String idleAnim = animCfg.idleAnim();
            String animKey = "scr:" + description.title() + ":" + (tweenId.isEmpty() ? ("#" + curIdx) : tweenId);
            UiAnimEngine.Transform uiTr = UiAnimEngine.compute(animKey, animCfg, hovered, exiting, exitElapsed, nowMs, nowNs);
            if (uiTr.alpha() <= 0.005f) {
                continue;
            }

            Layout elLayout = element.layout();
            int[] eb = ElementRenderer.elementBounds(this.font, element, this.virtualW, this.virtualH);
            int elBx = eb[0];
            int elBy = eb[1];
            int elBw = eb[2];
            int elBh = eb[3];

            graphics.pose().pushPose();
            graphics.pose().translate(0f, 0f, z);
            UiAnimEngine.applyMatrix(graphics, uiTr, elBx + elBw * 0.5f, elBy + elBh * 0.5f);
            boolean animAlpha = (uiTr.alpha() * rootAlpha) < 0.995f;
            float combinedAlpha = uiTr.alpha() * rootAlpha;
            if (animAlpha) {
                ElementRenderer.setAlphaMultiplier(combinedAlpha);
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, combinedAlpha);
            }
            try {
                Button btn = buttons.get(rawElement);
                EditBox box = inputs.get(rawElement);
                if (btn != null) {
                    if (element != rawElement) {
                        Layout l = element.layout();
                        int bw = l.width() > 0 ? l.width() : 100;
                        int bh = l.height() > 0 ? l.height() : 20;
                        btn.setX(l.anchor().resolveX(this.virtualW, bw, l.x()));
                        btn.setY(l.anchor().resolveY(this.virtualH, bh, l.y()));
                    }
                    btn.render(graphics, mouseX, mouseY, partialTick);
                } else if (box != null) {
                    if (element != rawElement) {
                        Layout l = element.layout();
                        int bw = l.width() > 0 ? l.width() : 120;
                        int bh = l.height() > 0 ? l.height() : 18;
                        box.setX(l.anchor().resolveX(this.virtualW, bw, l.x()));
                        box.setY(l.anchor().resolveY(this.virtualH, bh, l.y()));
                    }
                    ScreenMeta.BoxStyle inStyle = ScreenMeta.boxStyle(element);
                    boolean inNano = ScreenMeta.isNanoVg(element);
                    String inFont = ScreenMeta.fontName(element);
                    int effFontSize = ScreenMeta.fontSize(element);
                    byte inHa = ScreenMeta.hAlign(element);
                    byte inVa = ScreenMeta.vAlign(element);
                    boolean customInputRender = !inFont.isEmpty() || (effFontSize > 0 && effFontSize != 10)
                            || inHa != ScreenMeta.ALIGN_AUTO || inVa != ScreenMeta.VALIGN_AUTO;

                    if (inNano) {
                        NanoVgEngine.drawNanoInput(graphics, box.getX() - 2, box.getY() - 3, box.getWidth() + 4, box.getHeight() + 4,
                                element.layout().color(), inStyle, box.isFocused());
                    } else if (inStyle != null) {
                        ElementRenderer.renderBoxStyle(graphics, inStyle, box.getX() - 2, box.getY() - 4, box.getWidth() + 4, box.getHeight() + 4, 0xCC111827, box.isFocused());
                    } else if (customInputRender) {
                        graphics.fill(box.getX() - 1, box.getY() - 1, box.getX() + box.getWidth() + 1, box.getY() + box.getHeight() + 1,
                                box.isFocused() ? 0xFFFFFFFF : 0xFFA0A0A0);
                        graphics.fill(box.getX(), box.getY(), box.getX() + box.getWidth(), box.getY() + box.getHeight(), 0xFF000000);
                    }

                    if (customInputRender) {
                        String val = box.getValue();
                        String placeholder = element instanceof InputElement inEl ? inEl.placeholder() : "";
                        boolean isPlaceholder = val.isEmpty();
                        String shown = isPlaceholder ? placeholder : val;
                        int baseCol = element.layout().color();
                        int txtCol = isPlaceholder
                                ? 0xFF707070
                                : ((baseCol == 0xFFFFFFFF || baseCol == 0) ? 0xFFE0E0E0 : (0xFF000000 | (baseCol & 0x00FFFFFF)));
                        byte ha = inHa == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : inHa;
                        byte va = inVa == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : inVa;
                        int padX = box.getX() + 4;
                        int padW = Math.max(4, box.getWidth() - 8);
                        int lh = NanoVgEngine.lineHeight(this.font, inFont, effFontSize);
                        int textY = switch (va) {
                            case ScreenMeta.VALIGN_TOP -> box.getY() + 2;
                            case ScreenMeta.VALIGN_BOTTOM -> box.getY() + Math.max(0, box.getHeight() - lh - 2);
                            default -> box.getY() + (box.getHeight() - lh) / 2;
                        };
                        int cursorPos = Math.max(0, Math.min(val.length(), box.getCursorPosition()));
                        int beforeCursorW = NanoVgEngine.measureWidth(this.font, inFont, effFontSize, val.substring(0, cursorPos));
                        int scrollPx = beforeCursorW > padW - 4 ? (beforeCursorW - (padW - 4)) : 0;

                        graphics.enableScissor(box.getX() + 1, box.getY() + 1, box.getX() + box.getWidth() - 1, box.getY() + box.getHeight() - 1);
                        if (!shown.isEmpty()) {
                            if (scrollPx > 0 && !isPlaceholder) {
                                NanoVgEngine.drawTextLine(graphics, this.font, inFont, effFontSize, shown, padX - scrollPx, textY, txtCol, false);
                            } else {
                                NanoVgEngine.drawAlignedText(graphics, this.font, inFont, effFontSize, shown, padX, box.getY(), padW, box.getHeight(),
                                        ha, va, ScreenMeta.wrapWidth(element), txtCol, false);
                            }
                        }
                        if (box.isFocused() && ((nowMs / 450L) % 2L == 0L)) {
                            int fullW = isPlaceholder ? 0 : NanoVgEngine.measureWidth(this.font, inFont, effFontSize, val);
                            int baseX = scrollPx > 0 ? (padX - scrollPx) : switch (ha) {
                                case ScreenMeta.ALIGN_RIGHT -> padX + Math.max(0, padW - fullW);
                                case ScreenMeta.ALIGN_CENTER -> padX + (padW - fullW) / 2;
                                default -> padX;
                            };
                            int cx = baseX + beforeCursorW;
                            graphics.fill(cx, textY - 1, cx + 1, textY + lh + 1, 0xFFE0E0E0);
                        }
                        graphics.disableScissor();
                    } else {
                        box.render(graphics, mouseX, mouseY, partialTick);
                    }
                } else if (element instanceof SliderElement sl) {
                    renderSlider(graphics, sl, mouseX, mouseY);
                } else if (element instanceof ToggleElement tg) {
                    renderToggle(graphics, tg, mouseX, mouseY);
                } else {
                    int listScroll = rawElement instanceof ListElement list ? scroll.getOrDefault(list, 0) : 0;
                    ItemStack stack = ElementRenderer.render(graphics, this.font, element, this.virtualW, this.virtualH, mouseX, mouseY, listScroll);
                    if (!stack.isEmpty()) {
                        hoveredItem = stack;
                    }
                }
                if (!hoverAnim.isEmpty() || !idleAnim.isEmpty()) {
                    UiAnimEngine.drawPostOverlay(graphics, hoverAnim, idleAnim, ScreenMeta.isNanoVg(element),
                            elBx, elBy, elBw, elBh, elLayout.color(), uiTr, nowNs, ElementRenderer.drawsItem(element));
                }
            } finally {
                graphics.flush();
                if (animAlpha) {
                    ElementRenderer.setAlphaMultiplier(1f);
                    com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                }
                graphics.pose().popPose();
            }
            float zStep = ElementRenderer.drawsItem(element) ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP;
            z = Math.min(z + zStep, ElementRenderer.MAX_Z);
            int elScroll = rawElement instanceof ListElement list ? scroll.getOrDefault(list, 0) : 0;
            if (hovered) {
                String tip = ElementRenderer.hoveredTooltip(this.font, element, this.virtualW, this.virtualH, mouseX, mouseY, elScroll);
                if (!tip.isEmpty()) {
                    hoveredTooltip = tip;
                }
                if (ScreenMeta.hoverCircleRadius(element) > 0) {
                    hoveredCircleEl = element;
                }
                ElementRenderer.HoverTarget ht = ElementRenderer.resolveHoverTarget(
                        this.font, element, this.virtualW, this.virtualH, mouseX, mouseY, elScroll, curIdx);
                if (ht != null) {
                    topHoverTarget = ht;
                }
            }
        }

        String curHoverKey = topHoverTarget == null ? "" : topHoverTarget.key();
        if (!curHoverKey.equals(lastHoverKey)) {
            lastHoverKey = curHoverKey;
            if (topHoverTarget != null) {
                if (!topHoverTarget.sound().isEmpty()) {
                    playHoverUiSound(topHoverTarget.sound(), topHoverTarget.volume(), topHoverTarget.pitch());
                }
                if (!topHoverTarget.hoverAction().isEmpty()) {
                    triggerHoverAction(topHoverTarget.hoverAction());
                }
            }
        }

        // Универсальный круг при наведении на элемент (hover_circle <R> [hover_color #RRGGBB])
        if (hoveredCircleEl != null) {
            int hr = ScreenMeta.hoverCircleRadius(hoveredCircleEl);
            int hcol = ScreenMeta.hoverCircleColor(hoveredCircleEl);
            Layout hl = hoveredCircleEl.layout();
            int ew = hl.width() > 0 ? hl.width() : 16;
            int eh = hl.height() > 0 ? hl.height() : 16;
            int cx = hl.anchor().resolveX(this.virtualW, ew, hl.x()) + ew / 2;
            int cy = hl.anchor().resolveY(this.virtualH, eh, hl.y()) + eh / 2;
            graphics.pose().pushPose();
            graphics.pose().translate(0f, 0f, z + 5f);
            drawHoverCircle(graphics, cx, cy, hr, hcol);
            graphics.pose().popPose();
        }

        // Клиентские GUI-частицы и всплывающие цифры урона поверх экрана
        graphics.pose().pushPose();
        graphics.pose().translate(0f, 0f, z + 30f);
        ClientGuiFx.render(graphics, this.font, this.virtualW, this.virtualH);
        graphics.pose().popPose();

        if (pushedRootAnim) {
            graphics.pose().popPose();
        }
        if (scaledCanvas) {
            graphics.pose().popPose();
        }

        if (!hoveredTooltip.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(0f, 0f, z + 50f);
            List<Component> lines = new ArrayList<>();
            for (String raw : hoveredTooltip.replace("%nl%", "\n").replace("%newline%", "\n").replace("\\n", "\n").split("\n")) {
                lines.add(Component.literal(raw.replace('&', '\u00a7')));
            }
            graphics.renderComponentTooltip(this.font, lines, rawMouseX, rawMouseY);
            graphics.pose().popPose();
        } else if (!hoveredItem.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(0f, 0f, z + 50f);
            graphics.renderTooltip(this.font, hoveredItem, rawMouseX, rawMouseY);
            graphics.pose().popPose();
        }
    }

    private void renderSlider(GuiGraphics g, SliderElement sl, int mouseX, int mouseY) {
        Layout l = sl.layout();
        boolean full = ScreenMeta.isFullscreen(sl);
        int w = full ? this.virtualW : (l.width() > 0 ? l.width() : SliderElement.DEFAULT_WIDTH);
        int h = full ? this.virtualH : (l.height() > 0 ? l.height() : SliderElement.DEFAULT_HEIGHT);
        int x = full ? 0 : l.anchor().resolveX(this.virtualW, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(this.virtualH, h, l.y());
        String id = ScreenMeta.elementId(sl);
        double val = !id.isEmpty() && sliderValues.containsKey(id) ? sliderValues.get(id) : sl.value();
        double range = sl.max() - sl.min();
        double norm = range > 0 ? Math.max(0.0, Math.min(1.0, (val - sl.min()) / range)) : 0.0;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int accent = (l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFF3B82F6 : l.color();

        ScreenMeta.BoxStyle slStyle = ScreenMeta.boxStyle(sl);
        boolean nanoSl = ScreenMeta.isNanoVg(sl);
        if (nanoSl) {
            NanoVgEngine.drawNanoSlider(g, x, y, w, h, norm, accent, slStyle, hover || draggingSlider == sl);
        } else if (slStyle != null) {
            ElementRenderer.renderBoxStyle(g, slStyle, x, y, w, h, 0xCC1E1E24, hover);
            int fillW = (int) Math.round((w - 2) * norm);
            if (fillW > 0) {
                g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, (accent & 0x00FFFFFF) | 0x99000000);
            }
            int knobX = x + 1 + (int) Math.round((w - 8) * norm);
            g.fill(knobX, y + 1, knobX + 6, y + h - 1, hover || draggingSlider == sl ? 0xFFFFFFFF : 0xFFE2E8F0);
        } else {
            g.fill(x, y, x + w, y + h, 0xCC1E1E24);
            g.fill(x, y, x + w, y + 1, hover ? 0xFF60A5FA : 0xFF45475A);
            g.fill(x, y + h - 1, x + w, y + h, hover ? 0xFF60A5FA : 0xFF45475A);
            g.fill(x, y, x + 1, y + h, hover ? 0xFF60A5FA : 0xFF45475A);
            g.fill(x + w - 1, y, x + w, y + h, hover ? 0xFF60A5FA : 0xFF45475A);
            int fillW = (int) Math.round((w - 2) * norm);
            if (fillW > 0) {
                g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, (accent & 0x00FFFFFF) | 0x99000000);
            }
            int knobX = x + 1 + (int) Math.round((w - 8) * norm);
            g.fill(knobX, y + 1, knobX + 6, y + h - 1, hover || draggingSlider == sl ? 0xFFFFFFFF : 0xFFE2E8F0);
        }

        String numText = formatSliderNum(val);
        String txt = sl.label().isEmpty() ? numText : (sl.label() + ": " + numText);
        byte ha = ScreenMeta.hAlign(sl) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_CENTER : ScreenMeta.hAlign(sl);
        byte va = ScreenMeta.vAlign(sl) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(sl);
        int textH = nanoSl && h > 14 ? Math.max(8, h - 6) : h;
        String slTAnim = ScreenMeta.textAnim(sl);
        if (!slTAnim.isEmpty()) {
            UiAnimEngine.drawAnimatedAlignedText(g, this.font, ScreenMeta.fontName(sl), ScreenMeta.fontSize(sl), txt,
                    x + 4, y, Math.max(4, w - 8), textH, ha, va, ScreenMeta.wrapWidth(sl), 0xFFFFFFFF, true,
                    "sl:" + ScreenMeta.elementId(sl) + ":" + l.x() + ":" + l.y(), slTAnim,
                    ScreenMeta.textAnimSpeed(sl), ScreenMeta.textAnimLoop(sl), ScreenMeta.animAmp(sl));
        } else {
            NanoVgEngine.drawAlignedText(g, this.font, ScreenMeta.fontName(sl), ScreenMeta.fontSize(sl), txt, x + 4, y, Math.max(4, w - 8), textH,
                    ha, va, ScreenMeta.wrapWidth(sl), 0xFFFFFFFF, true);
        }
    }

    private void renderToggle(GuiGraphics g, ToggleElement tg, int mouseX, int mouseY) {
        Layout l = tg.layout();
        boolean full = ScreenMeta.isFullscreen(tg);
        int w = full ? this.virtualW : (l.width() > 0 ? l.width() : ToggleElement.DEFAULT_WIDTH);
        int h = full ? this.virtualH : (l.height() > 0 ? l.height() : ToggleElement.DEFAULT_HEIGHT);
        int x = full ? 0 : l.anchor().resolveX(this.virtualW, w, l.x());
        int y = full ? 0 : l.anchor().resolveY(this.virtualH, h, l.y());
        String id = ScreenMeta.elementId(tg);
        boolean on = !id.isEmpty() && toggleValues.containsKey(id) ? toggleValues.get(id) : tg.value();
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int onColor = (l.color() == 0xFFFFFFFF || l.color() == 0) ? 0xFF22C55E : l.color();

        ScreenMeta.BoxStyle tgStyle = ScreenMeta.boxStyle(tg);
        boolean nanoTg = ScreenMeta.isNanoVg(tg);
        if (nanoTg) {
            NanoVgEngine.drawNanoToggleCard(g, x, y, w, h, on, onColor, tgStyle, hover);
        } else if (tgStyle != null) {
            ElementRenderer.renderBoxStyle(g, tgStyle, x, y, w, h, 0xB0181920, hover);
        } else {
            g.fill(x, y, x + w, y + h, hover ? 0xCC2A2B36 : 0xB0181920);
            g.fill(x, y, x + w, y + 1, 0xFF45475A);
            g.fill(x, y + h - 1, x + w, y + h, 0xFF45475A);
            g.fill(x, y, x + 1, y + h, 0xFF45475A);
            g.fill(x + w - 1, y, x + w, y + h, 0xFF45475A);
        }

        int swW = 24;
        int swX = x + 5;
        if (nanoTg) {
            NanoVgEngine.drawNanoToggle(g, swX, y, h, on, onColor, hover);
        } else {
            int swH = Math.min(12, h - 4);
            int swY = y + (h - swH) / 2;
            g.fill(swX, swY, swX + swW, swY + swH, on ? onColor : 0xFF52525B);
            int knob = swH - 2;
            int kx = on ? (swX + swW - knob - 1) : (swX + 1);
            g.fill(kx, swY + 1, kx + knob, swY + 1 + knob, 0xFFFFFFFF);
        }

        String label = tg.label().isEmpty() ? (on ? "ON" : "OFF") : tg.label();
        byte ha = ScreenMeta.hAlign(tg) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : ScreenMeta.hAlign(tg);
        byte va = ScreenMeta.vAlign(tg) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(tg);
        int tx = swX + swW + 6;
        String tgTAnim = ScreenMeta.textAnim(tg);
        if (!tgTAnim.isEmpty()) {
            UiAnimEngine.drawAnimatedAlignedText(g, this.font, ScreenMeta.fontName(tg), ScreenMeta.fontSize(tg), label,
                    tx, y, Math.max(8, x + w - tx - 4), h, ha, va, ScreenMeta.wrapWidth(tg), on ? 0xFFFFFFFF : 0xFFB4B4C2, true,
                    "tg:" + ScreenMeta.elementId(tg) + ":" + l.x() + ":" + l.y(), tgTAnim,
                    ScreenMeta.textAnimSpeed(tg), ScreenMeta.textAnimLoop(tg), ScreenMeta.animAmp(tg));
        } else {
            NanoVgEngine.drawAlignedText(g, this.font, ScreenMeta.fontName(tg), ScreenMeta.fontSize(tg), label, tx, y, Math.max(8, x + w - tx - 4), h,
                    ha, va, ScreenMeta.wrapWidth(tg), on ? 0xFFFFFFFF : 0xFFB4B4C2, true);
        }
    }

    private static String formatSliderNum(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-6) {
            return Long.toString(Math.round(v));
        }
        return String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private void updateSliderFromMouse(SliderElement sl, double mouseX, boolean forceSend) {
        Layout l = sl.layout();
        boolean full = ScreenMeta.isFullscreen(sl);
        int w = full ? this.virtualW : (l.width() > 0 ? l.width() : SliderElement.DEFAULT_WIDTH);
        int x = full ? 0 : l.anchor().resolveX(this.virtualW, w, l.x());
        double norm = Math.max(0.0, Math.min(1.0, (mouseX - x) / Math.max(1.0, w)));
        double raw = sl.min() + norm * (sl.max() - sl.min());
        SliderElement snapped = sl.withValue(raw);
        String id = ScreenMeta.elementId(sl);
        if (!id.isEmpty()) {
            Double prev = sliderValues.put(id, snapped.value());
            long now = System.currentTimeMillis();
            if (forceSend || ((prev == null || Math.abs(prev - snapped.value()) > 1e-9) && now - lastSliderSendMs >= 60)) {
                lastSliderSendMs = now;
                ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_SLIDER, id + "\0" + formatSliderNum(snapped.value())));
            }
        }
    }

    private void onButton(ButtonElement button) {
        activate(button.action());
    }

    @Override
    public boolean mouseClicked(double rawMouseX, double rawMouseY, int button) {
        double mouseX = toVirtualXd(rawMouseX);
        double mouseY = toVirtualYd(rawMouseY);
        // Сначала проверяем EditBox-ы, чтобы снимать фокус при клике мимо
        boolean hitInput = false;
        for (EditBox box : inputs.values()) {
            if (box.mouseClicked(mouseX, mouseY, button)) {
                setFocused(box);
                hitInput = true;
            } else {
                box.setFocused(false);
            }
        }
        if (hitInput) {
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        for (int i = ordered.size() - 1; i >= 0; i--) {
            ScreenElement element = ordered.get(i);
            if (element instanceof ButtonElement || element instanceof InputElement || ScreenMeta.isHidden(element)) {
                continue;
            }
            if (element instanceof SliderElement sl && !ScreenMeta.isDisabled(sl)
                    && ElementRenderer.isHovered(this.font, sl, this.virtualW, this.virtualH, mouseX, mouseY)) {
                draggingSlider = sl;
                updateSliderFromMouse(sl, mouseX, true);
                return true;
            }
            if (element instanceof ToggleElement tg && !ScreenMeta.isDisabled(tg)
                    && ElementRenderer.isHovered(this.font, tg, this.virtualW, this.virtualH, mouseX, mouseY)) {
                String id = ScreenMeta.elementId(tg);
                boolean cur = !id.isEmpty() && toggleValues.containsKey(id) ? toggleValues.get(id) : tg.value();
                boolean next = !cur;
                if (!id.isEmpty()) {
                    toggleValues.put(id, next);
                    ModNetwork.sendToServer(new InputPacket(InputPacket.GUI_TOGGLE, id + "\0" + next));
                }
                return true;
            }
            if (element instanceof ListElement list) {
                int barScroll = ElementRenderer.listScrollbarDrag(this.font, list, this.virtualW, this.virtualH, mouseX, mouseY, false);
                if (barScroll >= 0) {
                    draggingListScroll = list;
                    scroll.put(list, barScroll);
                    return true;
                }
            }
            int listScroll = element instanceof ListElement list ? scroll.getOrDefault(list, 0) : 0;
            String action = ElementRenderer.clickAction(this.font, element, this.virtualW, this.virtualH, mouseX, mouseY, listScroll);
            if (action != null) {
                if (!ScreenMeta.rawAction(action).isEmpty()) {
                    activate(action);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double rawMouseX, double rawMouseY, int button, double dragX, double dragY) {
        double mouseX = toVirtualXd(rawMouseX);
        double mouseY = toVirtualYd(rawMouseY);
        if (draggingSlider != null && button == 0) {
            updateSliderFromMouse(draggingSlider, mouseX, false);
            return true;
        }
        if (draggingListScroll != null && button == 0) {
            int barScroll = ElementRenderer.listScrollbarDrag(this.font, draggingListScroll, this.virtualW, this.virtualH, mouseX, mouseY, true);
            if (barScroll >= 0) {
                scroll.put(draggingListScroll, barScroll);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double rawMouseX, double rawMouseY, int button) {
        double mouseX = toVirtualXd(rawMouseX);
        double mouseY = toVirtualYd(rawMouseY);
        if (draggingSlider != null && button == 0) {
            updateSliderFromMouse(draggingSlider, mouseX, true);
            draggingSlider = null;
            return true;
        }
        if (draggingListScroll != null && button == 0) {
            draggingListScroll = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double rawMouseX, double rawMouseY, double delta) {
        double mouseX = toVirtualXd(rawMouseX);
        double mouseY = toVirtualYd(rawMouseY);
        for (int i = ordered.size() - 1; i >= 0; i--) {
            if (!(ordered.get(i) instanceof ListElement list) || ScreenMeta.isHidden(list)) {
                continue;
            }
            if (!ElementRenderer.isHovered(this.font, list, this.virtualW, this.virtualH, mouseX, mouseY)) {
                continue;
            }
            int max = ElementRenderer.listMaxScroll(this.font, list, this.virtualW, this.virtualH);
            int stepPx = Math.max(ListElement.ROW, list.rowHeight());
            int next = scroll.getOrDefault(list, 0) - (int) Math.signum(delta) * stepPx;
            scroll.put(list, Math.max(0, Math.min(max, next)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (hasFocusedInput()) {
            return super.charTyped(codePoint, modifiers);
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (hasFocusedInput()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                for (EditBox box : inputs.values()) {
                    box.setFocused(false);
                }
                setFocused(null);
                return true;
            }
            return super.keyPressed(key, scan, modifiers);
        }
        String name = ClientKeys.name(key);
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (ClientInput.cancels(com.scriptcraft.script.InputSync.ESC_TOKEN)) {
                if (name != null && !heldKeys.containsKey(key)) {
                    heldKeys.put(key, name);
                    if (ClientInput.watchesKey(name)) {
                        ModNetwork.sendToServer(new InputPacket(InputPacket.KEY, name));
                    }
                }
                return true;
            }
            this.onClose();
            return true;
        }
        if (name != null) {
            boolean firstPress = !heldKeys.containsKey(key);
            if (firstPress) {
                heldKeys.put(key, name);
                if (ClientInput.watchesKey(name)) {
                    ModNetwork.sendToServer(new InputPacket(InputPacket.KEY, name));
                }
                for (int i = ordered.size() - 1; i >= 0; i--) {
                    ScreenElement element = ordered.get(i);
                    if (ScreenMeta.isHidden(element)) {
                        continue;
                    }
                    String packed = elementAction(element);
                    if (packed != null) {
                        ScreenMeta meta = ScreenMeta.unpack(packed);
                        if (name.equals(meta.hotkey()) && !meta.rawAction().isEmpty()) {
                            activate(packed);
                            break;
                        }
                    }
                }
            }
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean keyReleased(int key, int scan, int modifiers) {
        if (hasFocusedInput()) {
            return super.keyReleased(key, scan, modifiers);
        }
        String name = heldKeys.remove(key);
        if (name == null) {
            name = ClientKeys.name(key);
        }
        if (name != null) {
            if (ClientInput.watchesRelease(name)) {
                ModNetwork.sendToServer(new InputPacket(InputPacket.KEY_RELEASE, name));
            }
            return true;
        }
        return super.keyReleased(key, scan, modifiers);
    }

    @Override
    public void removed() {
        for (String name : heldKeys.values()) {
            if (ClientInput.watchesRelease(name)) {
                ModNetwork.sendToServer(new InputPacket(InputPacket.KEY_RELEASE, name));
            }
        }
        heldKeys.clear();
        UiAnimEngine.clearScreenStates("scr:" + description.title() + ":");
        if (!serverClosed) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.SCREEN_CLOSE, description.title()));
        }
        super.removed();
    }

    private static String elementAction(ScreenElement element) {
        if (element instanceof ButtonElement b) return b.action();
        if (element instanceof TextElement t) return t.action();
        if (element instanceof ImageElement i) return i.action();
        if (element instanceof SlotElement s) return s.action();
        if (element instanceof com.scriptcraft.screen.EntityElement e) return e.action();
        return null;
    }

    private void playHoverUiSound(String soundId, float volume, float pitch) {
        if (this.minecraft == null || soundId == null || soundId.isBlank()) {
            return;
        }
        String norm = soundId.contains(":") ? soundId.strip() : "minecraft:" + soundId.strip();
        net.minecraft.resources.ResourceLocation loc =
                net.minecraft.resources.ResourceLocation.tryParse(norm.toLowerCase(Locale.ROOT));
        if (loc == null) {
            return;
        }
        net.minecraft.sounds.SoundEvent ev = net.minecraftforge.registries.ForgeRegistries.SOUND_EVENTS.getValue(loc);
        if (ev == null) {
            ev = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(loc);
        }
        this.minecraft.getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(ev, pitch, volume));
    }

    private void triggerHoverAction(String raw) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        if (raw.startsWith("vanilla:")) {
            ClientMenus.openVanilla(raw.substring(8));
        } else if (raw.startsWith("/") && this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.connection.sendCommand(raw.substring(1));
        } else if (raw.startsWith("fn:")) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.FUNC, raw.substring(3)));
        }
    }

    private void activate(String packedAction) {
        ScreenMeta meta = ScreenMeta.unpack(packedAction);
        String raw = meta.rawAction();
        if (raw.startsWith("vanilla:")) {
            ClientMenus.openVanilla(raw.substring(8));
            return;
        }
        if (raw.startsWith("/") && this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.connection.sendCommand(raw.substring(1));
        } else if (raw.startsWith("fn:")) {
            ModNetwork.sendToServer(new InputPacket(InputPacket.FUNC, raw.substring(3)));
        }
        if ("close".equals(raw) || !meta.keepOpen()) {
            onClose();
        }
    }

    private int maxExitAnimMs() {
        int max = 0;
        if (description.anim() != null && !description.anim().exitAnim().isEmpty()) {
            max = Math.max(max, description.anim().outMs());
        }
        for (ScreenElement el : ordered) {
            if (ScreenMeta.isHidden(el)) continue;
            if (!ScreenMeta.exitAnim(el).isEmpty()) {
                max = Math.max(max, ScreenMeta.animOutMs(el));
            }
        }
        return max;
    }

    @Override
    public void onClose() {
        if (closingAnimDone || closingStartedMs > 0L) {
            closingAnimDone = true;
            super.onClose();
            return;
        }
        int maxOut = maxExitAnimMs();
        if (maxOut > 0 && !serverClosed) {
            closingStartedMs = System.currentTimeMillis();
            closingMaxOutMs = maxOut;
            return;
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
