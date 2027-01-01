package com.scriptcraft.script.parser;

import com.scriptcraft.script.parser.Tokenizer.Token;
import com.scriptcraft.script.runtime.Action;
import com.scriptcraft.script.runtime.Actions;
import com.scriptcraft.script.runtime.Effects;
import com.scriptcraft.script.runtime.EntityTarget;
import com.scriptcraft.script.runtime.Expression;
import com.scriptcraft.script.runtime.HudActions;
import com.scriptcraft.script.runtime.Target;
import com.scriptcraft.hud.VanillaHudPart;
import com.scriptcraft.screen.BarElement;
import net.minecraft.world.level.GameType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Таблица шаблонов эффектов в стиле Skript. Один шаблон = одна строка {@code rule("...", builder)}.
 *
 * Части шаблона через пробел:
 * - слово (можно варианты через '|': "seconds|second|sec") — должно совпасть без учёта регистра и без кавычек;
 * - %target% — цель из нескольких слов (all players, players in radius 5 of player, @a[...]) — см. TargetParser;
 * - %text% — только текст в кавычках;
 * - любое другое %что-то% — ровно один токен, его забирает builder: num, id, mode, bool...
 * Строка должна совпасть с шаблоном целиком, необязательные части оформляются отдельными шаблонами.
 * Шаблоны проверяются по порядку, первый подошедший побеждает — более длинные/конкретные ставим раньше.
 */
final class EffectPatterns {
    @FunctionalInterface
    private interface Builder {
        Action build(Captures c) throws ParseException;
    }

    @FunctionalInterface
    private interface ValueBuilder {
        Action build(Target target, Token value) throws ParseException;
    }

    private record Rule(String[][] parts, Builder builder) {
    }

    private static final List<Rule> RULES = new ArrayList<>();
    private static final Pattern ID = Pattern.compile("(?:%[a-z0-9_-]+%|[a-z0-9_.-])+(?::(?:%[a-z0-9_-]+%|[a-z0-9_./-])+)?");
    private static final Pattern HUD_NAME = Pattern.compile("[A-Za-z0-9_.:%{}-]{1,64}");
    private static final String SECONDS = "seconds|second|secs|sec";

    static {
        // --- режим игры и характеристики: "set X of <цель> to <значение>" и "set player's X to <значение>"
        setter("gamemode", (t, v) -> new Effects.SetGameMode(t, gameMode(v)));
        setter("game mode", (t, v) -> new Effects.SetGameMode(t, gameMode(v)));
        setterExpr("health", Effects.SetHealth::new);
        setterExpr("max health", Effects.SetMaxHealth::new);
        setterExpr("food level", Effects.SetFood::new);
        setterExpr("food", Effects.SetFood::new);
        setterExpr("hunger", Effects.SetFood::new);
        setterExpr("saturation", Effects.SetSaturation::new);
        setterExpr("xp level", Effects.SetXpLevel::new);
        setterExpr("level", Effects.SetXpLevel::new);
        setterExpr("xp", Effects.SetXp::new);
        setterExpr("experience", Effects.SetXp::new);
        setterExpr("flying", Effects.SetFlying::new);
        setterExpr("flight", Effects.SetFlying::new);
        setterExpr("flight mode", Effects.SetFlying::new);
        setterExpr("fly mode", Effects.SetFlying::new);
        setterExpr("allow flight", Effects.SetFlying::new);
        setterExpr("walk speed", (t, v) -> new Effects.SetSpeed(t, false, v));
        setterExpr("fly speed", (t, v) -> new Effects.SetSpeed(t, true, v));
        setterExpr("flying speed", (t, v) -> new Effects.SetSpeed(t, true, v));
        setterExpr("air", Effects.SetAir::new);
        setterExpr("oxygen", Effects.SetAir::new);
        setterExpr("absorption", Effects.SetAbsorption::new);
        setterExpr("display name", (t, v) -> new Effects.SetDisplayName(t, v, false));
        setterExpr("displayname", (t, v) -> new Effects.SetDisplayName(t, v, false));
        setterExpr("custom name", (t, v) -> new Effects.SetDisplayName(t, v, false));
        setterExpr("tablist name", (t, v) -> new Effects.SetDisplayName(t, v, true));
        setterExpr("tab list name", (t, v) -> new Effects.SetDisplayName(t, v, true));
        setterExpr("player list name", (t, v) -> new Effects.SetDisplayName(t, v, true));
        rule("reset|clear display name of %target%", c -> new Effects.SetDisplayName(c.target(0), null, false));
        rule("reset|clear displayname of %target%", c -> new Effects.SetDisplayName(c.target(0), null, false));
        rule("reset|clear %target% 's display name", c -> new Effects.SetDisplayName(c.target(0), null, false));
        rule("reset|clear %target% 's displayname", c -> new Effects.SetDisplayName(c.target(0), null, false));
        rule("reset|clear tablist name of %target%", c -> new Effects.SetDisplayName(c.target(0), null, true));
        rule("reset|clear tab list name of %target%", c -> new Effects.SetDisplayName(c.target(0), null, true));
        rule("reset|clear player list name of %target%", c -> new Effects.SetDisplayName(c.target(0), null, true));
        rule("reset|clear %target% 's tablist name", c -> new Effects.SetDisplayName(c.target(0), null, true));
        rule("reset|clear %target% 's tab list name", c -> new Effects.SetDisplayName(c.target(0), null, true));
        rule("reset|clear %target% 's player list name", c -> new Effects.SetDisplayName(c.target(0), null, true));

        // --- здоровье и голод (без цели — по умолчанию сам игрок, удобно в ?heal, ?feed и скриптах)
        rule("heal", c -> new Effects.Heal(new Target.Self(), null));
        rule("heal by %expr%", c -> new Effects.Heal(new Target.Self(), c.expr(0)));
        rule("heal %entity%", c -> new Effects.Heal(c.entity(0), null));
        rule("heal %entity% by %expr%", c -> new Effects.Heal(c.entity(0), c.expr(1)));
        rule("damage %entity% by %expr%", c -> new Effects.Damage(c.entity(0), c.expr(1)));
        rule("feed", c -> new Effects.Feed(new Target.Self(), null));
        rule("feed by %expr%", c -> new Effects.Feed(new Target.Self(), c.expr(0)));
        rule("feed %target%", c -> new Effects.Feed(c.target(0), null));
        rule("feed %target% by %expr%", c -> new Effects.Feed(c.target(0), c.expr(1)));
        rule("kill %entity%", c -> new Effects.Kill(c.entity(0)));
        rule("extinguish", c -> new Effects.Extinguish(new Target.Self()));
        rule("extinguish %entity%", c -> new Effects.Extinguish(c.entity(0)));
        rule("ignite %entity% for %num% " + SECONDS, c -> new Effects.Ignite(c.entity(0), c.num(1)));
        rule("clear inventory", c -> new Effects.ClearInventory(new Target.Self()));
        rule("clear inventory of %target%", c -> new Effects.ClearInventory(c.target(0)));
        rule("clear player's inventory", c -> new Effects.ClearInventory(new Target.Self()));
        rule("clear %target% 's inventory", c -> new Effects.ClearInventory(c.target(0)));

        // --- эффекты зелий
        rule("give %entity% effect %id% for %num% " + SECONDS,
                c -> new Effects.GiveEffect(c.entity(0), c.id(1), c.num(2), null));
        rule("give %entity% effect %id% for %num% " + SECONDS + " level|lvl %num%",
                c -> new Effects.GiveEffect(c.entity(0), c.id(1), c.num(2), c.num(3)));
        rule("remove effect %id% from %entity%", c -> new Effects.RemoveEffect(c.entity(1), c.id(0)));
        rule("clear effects", c -> new Effects.ClearEffects(new Target.Self()));
        rule("clear all effects", c -> new Effects.ClearEffects(new Target.Self()));
        rule("clear effects of %entity%", c -> new Effects.ClearEffects(c.entity(0)));
        rule("clear all effects of %entity%", c -> new Effects.ClearEffects(c.entity(0)));

        // --- HUD (create hud "..." — блок с элементами, разбирается в ScriptParser)
        // Обновление полосы: значение — число, {переменная} или источник клиента (health, food...).
        rule("set value|progress of bar %text% for|of %target% to %expr%",
                c -> new HudActions.SetBar(c.target(1), hudName(c.text(0)), barValue(c.expr(2)), null));
        rule("set value|progress of bar %text% to %expr%",
                c -> new HudActions.SetBar(new Target.Self(), hudName(c.text(0)), barValue(c.expr(1)), null));
        rule("set max of bar %text% for|of %target% to %expr%",
                c -> new HudActions.SetBar(c.target(1), hudName(c.text(0)), null, barValue(c.expr(2))));
        rule("set max of bar %text% to %expr%",
                c -> new HudActions.SetBar(new Target.Self(), hudName(c.text(0)), null, barValue(c.expr(1))));
        rule("set text of hud %text% for|of %target% to %text%",
                c -> new HudActions.SetText(c.target(1), hudName(c.text(0)), c.text(2)));
        rule("set text of hud %text% to %text%",
                c -> new HudActions.SetText(new Target.Self(), hudName(c.text(0)), c.text(1)));
        rule("set value|progress of hud bar %text% for|of %target% to %expr%",
                c -> new HudActions.SetBar(c.target(1), hudName(c.text(0)), barValue(c.expr(2)), null));
        rule("set value|progress of hud bar %text% to %expr%",
                c -> new HudActions.SetBar(new Target.Self(), hudName(c.text(0)), barValue(c.expr(1)), null));
        rule("set max of hud bar %text% for|of %target% to %expr%",
                c -> new HudActions.SetBar(c.target(1), hudName(c.text(0)), null, barValue(c.expr(2))));
        rule("set max of hud bar %text% to %expr%",
                c -> new HudActions.SetBar(new Target.Self(), hudName(c.text(0)), null, barValue(c.expr(1))));
        rule("set text of hud element %text% for|of %target% to %text%",
                c -> new HudActions.SetText(c.target(1), hudName(c.text(0)), c.text(2)));
        rule("set text of hud element %text% to %text%",
                c -> new HudActions.SetText(new Target.Self(), hudName(c.text(0)), c.text(1)));
        // show/hide/remove hud "имя": имя элемента или целой группы (create hud "группа")
        rule("show hud element %text% to|for %target%", c -> new HudActions.Visibility(c.target(1), hudName(c.text(0)), true, true));
        rule("show hud element %text%", c -> new HudActions.Visibility(new Target.Self(), hudName(c.text(0)), true, true));
        rule("hide hud element %text% from|for|to %target%", c -> new HudActions.Visibility(c.target(1), hudName(c.text(0)), false, true));
        rule("hide hud element %text%", c -> new HudActions.Visibility(new Target.Self(), hudName(c.text(0)), false, true));
        rule("show hud %text% to|for %target%", c -> new HudActions.Visibility(c.target(1), hudName(c.text(0)), true));
        rule("show hud %text%", c -> new HudActions.Visibility(new Target.Self(), hudName(c.text(0)), true));
        rule("hide hud %text% from|for %target%", c -> new HudActions.Visibility(c.target(1), hudName(c.text(0)), false));
        rule("hide hud %text%", c -> new HudActions.Visibility(new Target.Self(), hudName(c.text(0)), false));
        rule("remove hud %text% from|for %target%", c -> new HudActions.Remove(c.target(1), hudName(c.text(0))));
        rule("remove hud %text%", c -> new HudActions.Remove(new Target.Self(), hudName(c.text(0))));
        rule("clear all hud|huds of|for|from %target%", c -> new HudActions.Clear(c.target(0)));
        rule("clear all hud|huds", c -> new HudActions.Clear(new Target.Self()));
        rule("clear hud|huds of|for|from %target%", c -> new HudActions.Clear(c.target(0)));
        rule("clear hud|huds", c -> new HudActions.Clear(new Target.Self()));
        // Части ванильного HUD: hide vanilla hotbar for player / show vanilla health for all players
        rule("hide vanilla %part% for|from %target%", c -> new HudActions.Vanilla(c.target(1), vanillaPart(c.raw(0)), true));
        rule("hide vanilla %part%", c -> new HudActions.Vanilla(new Target.Self(), vanillaPart(c.raw(0)), true));
        rule("show vanilla %part% for|to %target%", c -> new HudActions.Vanilla(c.target(1), vanillaPart(c.raw(0)), false));
        rule("show vanilla %part%", c -> new HudActions.Vanilla(new Target.Self(), vanillaPart(c.raw(0)), false));
        // Открыть ванильный экран напрямую (с обходом перехвата on open): open vanilla options for player
        rule("open vanilla %piece% menu|screen for|to %target%", c -> new Effects.OpenVanillaMenu(c.target(1), c.exprValue(0)));
        rule("open vanilla %piece% for|to %target%", c -> new Effects.OpenVanillaMenu(c.target(1), c.exprValue(0)));
        rule("open vanilla %piece% menu|screen", c -> new Effects.OpenVanillaMenu(new Target.Self(), c.exprValue(0)));
        rule("open vanilla %piece%", c -> new Effects.OpenVanillaMenu(new Target.Self(), c.exprValue(0)));

        // --- Динамическое обновление открытого экрана (open screen) без его пересоздания
        rule("set text of screen element %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetText(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set text of screen %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetText(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set text of screen element %text% to %expr%",
                c -> new Actions.ScreenSetText(new Target.Self(), hudName(c.text(0)), c.expr(1)));
        rule("set text of screen %text% to %expr%",
                c -> new Actions.ScreenSetText(new Target.Self(), hudName(c.text(0)), c.expr(1)));

        for (boolean hud : new boolean[]{false, true}) {
            String surface = hud ? "hud" : "screen";
            for (String scope : List.of(surface, surface + " element")) {
                rule("set image|texture of " + scope + " %text% for|of %target% to %expr%",
                        c -> new Actions.ScreenSetTexture(c.target(1), hudName(c.text(0)), c.expr(2), hud));
                rule("set image|texture of " + scope + " %text% to %expr%",
                        c -> new Actions.ScreenSetTexture(new Target.Self(), hudName(c.text(0)), c.expr(1), hud));
                rule("set position of " + scope + " %text% for|of %target% to %num% %num%",
                        c -> new Actions.ScreenSetPosition(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), hud));
                rule("set position of " + scope + " %text% to %num% %num%",
                        c -> new Actions.ScreenSetPosition(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), hud));
                rule("move " + scope + " %text% for|of %target% to %num% %num%",
                        c -> new Actions.ScreenSetPosition(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), hud));
                rule("move " + scope + " %text% to %num% %num%",
                        c -> new Actions.ScreenSetPosition(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), hud));
                rule("set scale of " + scope + " %text% for|of %target% to %num%",
                        c -> new Actions.ScreenSetScale(c.target(1), hudName(c.text(0)), c.num(2), hud));
                rule("set scale of " + scope + " %text% to %num%",
                        c -> new Actions.ScreenSetScale(new Target.Self(), hudName(c.text(0)), c.num(1), hud));
                rule("set rotation of " + scope + " %text% for|of %target% to %num%",
                        c -> new Actions.ScreenSetRotation(c.target(1), hudName(c.text(0)), c.num(2), hud));
                rule("set rotation of " + scope + " %text% to %num%",
                        c -> new Actions.ScreenSetRotation(new Target.Self(), hudName(c.text(0)), c.num(1), hud));
                rule("set item|slot of " + scope + " %text% for|of %target% to %id% %num%",
                        c -> new Actions.ScreenSetSlot(c.target(1), hudName(c.text(0)), c.id(2), c.num(3), hud));
                rule("set item|slot of " + scope + " %text% for|of %target% to %id%",
                        c -> new Actions.ScreenSetSlot(c.target(1), hudName(c.text(0)), c.id(2), null, hud));
                rule("set item|slot of " + scope + " %text% to %id% %num%",
                        c -> new Actions.ScreenSetSlot(new Target.Self(), hudName(c.text(0)), c.id(1), c.num(2), hud));
                rule("set item|slot of " + scope + " %text% to %id%",
                        c -> new Actions.ScreenSetSlot(new Target.Self(), hudName(c.text(0)), c.id(1), null, hud));
                rule("set size of " + scope + " %text% for|of %target% to %num% %num%",
                        c -> new Actions.ScreenSetSize(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), hud));
                rule("set size of " + scope + " %text% to %num% %num%",
                        c -> new Actions.ScreenSetSize(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), hud));
            }
        }

        // Смещение целых групп экрана или HUD (удобно для перетаскиваемых окон и синхронизации GUI <-> HUD)
        rule("set offset of screen group %text% for|of %target% to %num% %num%",
                c -> new Actions.GroupOffset(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), false, false));
        rule("set offset of screen group %text% to %num% %num%",
                c -> new Actions.GroupOffset(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), false, false));
        rule("move screen group %text% for|of %target% by %num% %num%",
                c -> new Actions.GroupOffset(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), false, true));
        rule("move screen group %text% by %num% %num%",
                c -> new Actions.GroupOffset(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), false, true));
        rule("set offset of hud group %text% for|of %target% to %num% %num%",
                c -> new Actions.GroupOffset(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), true, false));
        rule("set offset of hud group %text% to %num% %num%",
                c -> new Actions.GroupOffset(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), true, false));
        rule("set offset of hud %text% for|of %target% to %num% %num%",
                c -> new Actions.GroupOffset(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), true, false));
        rule("set offset of hud %text% to %num% %num%",
                c -> new Actions.GroupOffset(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), true, false));
        rule("move hud group %text% for|of %target% by %num% %num%",
                c -> new Actions.GroupOffset(c.target(1), hudName(c.text(0)), c.num(2), c.num(3), true, true));
        rule("move hud group %text% by %num% %num%",
                c -> new Actions.GroupOffset(new Target.Self(), hudName(c.text(0)), c.num(1), c.num(2), true, true));


        // Масштаб и поворот элементов экрана

        // Универсальный круг при наведении на любой элемент экрана
        rule("set hover_circle|hover-circle of screen element %text% for|of %target% to %num% color %id%",
                c -> new Actions.ScreenSetHoverCircle(c.target(1), hudName(c.text(0)), c.num(2), c.raw(3).value()));
        rule("set hover_circle|hover-circle of screen %text% for|of %target% to %num% color %id%",
                c -> new Actions.ScreenSetHoverCircle(c.target(1), hudName(c.text(0)), c.num(2), c.raw(3).value()));
        rule("set hover_circle|hover-circle of screen element %text% for|of %target% to %num%",
                c -> new Actions.ScreenSetHoverCircle(c.target(1), hudName(c.text(0)), c.num(2), null));
        rule("set hover_circle|hover-circle of screen %text% for|of %target% to %num%",
                c -> new Actions.ScreenSetHoverCircle(c.target(1), hudName(c.text(0)), c.num(2), null));
        rule("set hover_circle|hover-circle of screen element %text% to %num% color %id%",
                c -> new Actions.ScreenSetHoverCircle(new Target.Self(), hudName(c.text(0)), c.num(1), c.raw(2).value()));
        rule("set hover_circle|hover-circle of screen %text% to %num% color %id%",
                c -> new Actions.ScreenSetHoverCircle(new Target.Self(), hudName(c.text(0)), c.num(1), c.raw(2).value()));
        rule("set hover_circle|hover-circle of screen element %text% to %num%",
                c -> new Actions.ScreenSetHoverCircle(new Target.Self(), hudName(c.text(0)), c.num(1), null));
        rule("set hover_circle|hover-circle of screen %text% to %num%",
                c -> new Actions.ScreenSetHoverCircle(new Target.Self(), hudName(c.text(0)), c.num(1), null));

        // Клиентские всплывающие цифры / текст поверх GUI
        rule("gui float %piece% at %num% %num% color %id% for %num% ticks to|for %target%",
                c -> new Actions.GuiFloatText(c.target(5), c.exprValue(0), c.num(1), c.num(2), c.raw(3).value(), c.num(4)));
        rule("gui float %piece% at %num% %num% color %id% to|for %target%",
                c -> new Actions.GuiFloatText(c.target(4), c.exprValue(0), c.num(1), c.num(2), c.raw(3).value(), null));
        rule("gui float %piece% at %num% %num% for %num% ticks to|for %target%",
                c -> new Actions.GuiFloatText(c.target(4), c.exprValue(0), c.num(1), c.num(2), null, c.num(3)));
        rule("gui float %piece% at %num% %num% to|for %target%",
                c -> new Actions.GuiFloatText(c.target(3), c.exprValue(0), c.num(1), c.num(2), null, null));
        rule("gui float %piece% at %num% %num% color %id% for %num% ticks",
                c -> new Actions.GuiFloatText(new Target.Self(), c.exprValue(0), c.num(1), c.num(2), c.raw(3).value(), c.num(4)));
        rule("gui float %piece% at %num% %num% color %id%",
                c -> new Actions.GuiFloatText(new Target.Self(), c.exprValue(0), c.num(1), c.num(2), c.raw(3).value(), null));
        rule("gui float %piece% at %num% %num%",
                c -> new Actions.GuiFloatText(new Target.Self(), c.exprValue(0), c.num(1), c.num(2), null, null));

        // Клиентские GUI-частицы поверх экрана (spark, fire, ice, poison, gold, magic, heart, explosion, smoke)
        rule("gui particle|particles %id% count %num% at %num% %num% color %id% spread %num% to|for %target%",
                c -> new Actions.GuiParticles(c.target(6), c.raw(0).value(), c.num(1), c.num(2), c.num(3), c.raw(4).value(), c.num(5)));
        rule("gui particle|particles %id% count %num% at %num% %num% color %id% to|for %target%",
                c -> new Actions.GuiParticles(c.target(5), c.raw(0).value(), c.num(1), c.num(2), c.num(3), c.raw(4).value(), null));
        rule("gui particle|particles %id% count %num% at %num% %num% spread %num% to|for %target%",
                c -> new Actions.GuiParticles(c.target(5), c.raw(0).value(), c.num(1), c.num(2), c.num(3), null, c.num(4)));
        rule("gui particle|particles %id% count %num% at %num% %num% to|for %target%",
                c -> new Actions.GuiParticles(c.target(4), c.raw(0).value(), c.num(1), c.num(2), c.num(3), null, null));
        rule("gui particle|particles %id% at %num% %num% color %id% to|for %target%",
                c -> new Actions.GuiParticles(c.target(4), c.raw(0).value(), null, c.num(1), c.num(2), c.raw(3).value(), null));
        rule("gui particle|particles %id% at %num% %num% to|for %target%",
                c -> new Actions.GuiParticles(c.target(3), c.raw(0).value(), null, c.num(1), c.num(2), null, null));
        rule("gui particle|particles %id% count %num% at %num% %num% color %id% spread %num%",
                c -> new Actions.GuiParticles(new Target.Self(), c.raw(0).value(), c.num(1), c.num(2), c.num(3), c.raw(4).value(), c.num(5)));
        rule("gui particle|particles %id% count %num% at %num% %num% color %id%",
                c -> new Actions.GuiParticles(new Target.Self(), c.raw(0).value(), c.num(1), c.num(2), c.num(3), c.raw(4).value(), null));
        rule("gui particle|particles %id% count %num% at %num% %num%",
                c -> new Actions.GuiParticles(new Target.Self(), c.raw(0).value(), c.num(1), c.num(2), c.num(3), null, null));
        rule("gui particle|particles %id% at %num% %num%",
                c -> new Actions.GuiParticles(new Target.Self(), c.raw(0).value(), null, c.num(1), c.num(2), null, null));

        rule("set value|progress of screen bar %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetBar(c.target(1), hudName(c.text(0)), barValue(c.expr(2)), null));
        rule("set value|progress of screen bar %text% to %expr%",
                c -> new Actions.ScreenSetBar(new Target.Self(), hudName(c.text(0)), barValue(c.expr(1)), null));
        rule("set max of screen bar %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetBar(c.target(1), hudName(c.text(0)), null, barValue(c.expr(2))));
        rule("set max of screen bar %text% to %expr%",
                c -> new Actions.ScreenSetBar(new Target.Self(), hudName(c.text(0)), null, barValue(c.expr(1))));
        rule("set value of screen element %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetControlValue(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set value of screen %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetControlValue(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set value of screen element %text% to %expr%",
                c -> new Actions.ScreenSetControlValue(new Target.Self(), hudName(c.text(0)), c.expr(1)));
        rule("set value of screen %text% to %expr%",
                c -> new Actions.ScreenSetControlValue(new Target.Self(), hudName(c.text(0)), c.expr(1)));

        rule("show screen element %text% to|for %target%", c -> new Actions.ScreenSetVisible(c.target(1), hudName(c.text(0)), true));
        rule("show screen %text% to|for %target%", c -> new Actions.ScreenSetVisible(c.target(1), hudName(c.text(0)), true));
        rule("show screen element %text%", c -> new Actions.ScreenSetVisible(new Target.Self(), hudName(c.text(0)), true));
        rule("show screen %text%", c -> new Actions.ScreenSetVisible(new Target.Self(), hudName(c.text(0)), true));
        rule("hide screen element %text% from|for %target%", c -> new Actions.ScreenSetVisible(c.target(1), hudName(c.text(0)), false));
        rule("hide screen %text% from|for %target%", c -> new Actions.ScreenSetVisible(c.target(1), hudName(c.text(0)), false));
        rule("hide screen element %text%", c -> new Actions.ScreenSetVisible(new Target.Self(), hudName(c.text(0)), false));
        rule("hide screen %text%", c -> new Actions.ScreenSetVisible(new Target.Self(), hudName(c.text(0)), false));

        rule("enable screen element %text% to|for %target%", c -> new Actions.ScreenSetDisabled(c.target(1), hudName(c.text(0)), false));
        rule("enable screen %text% to|for %target%", c -> new Actions.ScreenSetDisabled(c.target(1), hudName(c.text(0)), false));
        rule("enable screen element %text%", c -> new Actions.ScreenSetDisabled(new Target.Self(), hudName(c.text(0)), false));
        rule("enable screen %text%", c -> new Actions.ScreenSetDisabled(new Target.Self(), hudName(c.text(0)), false));
        rule("disable screen element %text% from|for %target%", c -> new Actions.ScreenSetDisabled(c.target(1), hudName(c.text(0)), true));
        rule("disable screen %text% from|for %target%", c -> new Actions.ScreenSetDisabled(c.target(1), hudName(c.text(0)), true));
        rule("disable screen element %text%", c -> new Actions.ScreenSetDisabled(new Target.Self(), hudName(c.text(0)), true));
        rule("disable screen %text%", c -> new Actions.ScreenSetDisabled(new Target.Self(), hudName(c.text(0)), true));

        rule("set skin of screen element %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetSkin(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set skin of screen %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetSkin(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set skin of screen element %text% to %expr%",
                c -> new Actions.ScreenSetSkin(new Target.Self(), hudName(c.text(0)), c.expr(1)));
        rule("set skin of screen %text% to %expr%",
                c -> new Actions.ScreenSetSkin(new Target.Self(), hudName(c.text(0)), c.expr(1)));

        rule("set entity of screen element %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetEntity(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set entity of screen %text% for|of %target% to %expr%",
                c -> new Actions.ScreenSetEntity(c.target(1), hudName(c.text(0)), c.expr(2)));
        rule("set entity of screen element %text% to %expr%",
                c -> new Actions.ScreenSetEntity(new Target.Self(), hudName(c.text(0)), c.expr(1)));
        rule("set entity of screen %text% to %expr%",
                c -> new Actions.ScreenSetEntity(new Target.Self(), hudName(c.text(0)), c.expr(1)));

        rule("set spin of screen element %text% for|of %target% to left %num%",
                c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), -1f));
        rule("set spin of screen %text% for|of %target% to left %num%",
                c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), -1f));
        rule("set spin of screen element %text% for|of %target% to right %num%",
                c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), 1f));
        rule("set spin of screen %text% for|of %target% to right %num%",
                c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), 1f));
        rule("set spin of screen element %text% for|of %target% to %num%",
                c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), 1f));
        rule("set spin of screen %text% for|of %target% to %num%",
                c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), 1f));
        rule("set spin of screen element %text% to left %num%",
                c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), -1f));
        rule("set spin of screen %text% to left %num%",
                c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), -1f));
        rule("set spin of screen element %text% to right %num%",
                c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), 1f));
        rule("set spin of screen %text% to right %num%",
                c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), 1f));
        rule("set spin of screen element %text% to %num%",
                c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), 1f));
        rule("set spin of screen %text% to %num%",
                c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), 1f));

        rule("set look of screen element %text% for|of %target% to cursor|mouse",
                c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.CURSOR, null, null));
        rule("set look of screen %text% for|of %target% to cursor|mouse",
                c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.CURSOR, null, null));
        rule("set look of screen element %text% to cursor|mouse",
                c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.CURSOR, null, null));
        rule("set look of screen %text% to cursor|mouse",
                c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.CURSOR, null, null));
        rule("set look of screen element %text% for|of %target% to none|fixed|off",
                c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.NONE, null, null));
        rule("set look of screen %text% for|of %target% to none|fixed|off",
                c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.NONE, null, null));
        rule("set look of screen element %text% to none|fixed|off",
                c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.NONE, null, null));
        rule("set look of screen %text% to none|fixed|off",
                c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.NONE, null, null));
        rule("set look of screen element %text% for|of %target% to %num% %num%",
                c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.POINT, c.num(2), c.num(3)));
        rule("set look of screen %text% for|of %target% to %num% %num%",
                c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.POINT, c.num(2), c.num(3)));
        rule("set look of screen element %text% to %num% %num%",
                c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.POINT, c.num(1), c.num(2)));
        rule("set look of screen %text% to %num% %num%",
                c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.POINT, c.num(1), c.num(2)));

        // --- Динамическая экипировка (оружие / руки / броня, включая TaCZ SNBT) и анимации 3D-персонажей в GUI (screen) и HUD
        registerUiEntityRules();

        rule("remove screen element %text% from|for %target%", c -> new Actions.ScreenRemove(c.target(1), hudName(c.text(0))));
        rule("remove screen %text% from|for %target%", c -> new Actions.ScreenRemove(c.target(1), hudName(c.text(0))));
        rule("remove screen element %text%", c -> new Actions.ScreenRemove(new Target.Self(), hudName(c.text(0))));
        rule("remove screen %text%", c -> new Actions.ScreenRemove(new Target.Self(), hudName(c.text(0))));

        rule("clear screen elements of|for %target%", c -> new Actions.ScreenClear(c.target(0)));
        rule("clear screen of|for %target%", c -> new Actions.ScreenClear(c.target(0)));
        rule("clear screen elements", c -> new Actions.ScreenClear(new Target.Self()));
        rule("clear screen", c -> new Actions.ScreenClear(new Target.Self()));

        rule("close screen of|for %target%", c -> new Actions.ScreenClose(c.target(0)));
        rule("close screen", c -> new Actions.ScreenClose(new Target.Self()));

        rule("set dim|dimming|background of screen for|of %target% to %spec%",
                c -> new Actions.ScreenSetDim(c.target(0), specTokenExpr(c.raw(1))));
        rule("set dim|dimming|background of screen to %spec%",
                c -> new Actions.ScreenSetDim(new Target.Self(), specTokenExpr(c.raw(0))));
        rule("enable dim|dimming|background of screen for|of %target%",
                c -> new Actions.ScreenSetDim(c.target(0), new Expression.Literal(true)));
        rule("enable dim|dimming|background of screen",
                c -> new Actions.ScreenSetDim(new Target.Self(), new Expression.Literal(true)));
        rule("disable dim|dimming|background of screen for|of %target%",
                c -> new Actions.ScreenSetDim(c.target(0), new Expression.Literal(false)));
        rule("disable dim|dimming|background of screen",
                c -> new Actions.ScreenSetDim(new Target.Self(), new Expression.Literal(false)));

        // --- звук, титры, опыт (play sound разбирается гибким парсером parsePlaySound в tryParse)
        rule("stop sound %id% for|to %target%", c -> new Effects.StopSound(c.target(1), c.id(0)));
        rule("stop sound for|to %target%", c -> new Effects.StopSound(c.target(0), null));
        rule("stop all sounds for|to %target%", c -> new Effects.StopSound(c.target(0), null));
        rule("send title %text% to %target%", c -> new Effects.Title(c.target(1), c.text(0), null));
        rule("send title %text% with subtitle %text% to %target%", c -> new Effects.Title(c.target(2), c.text(0), c.text(1)));
        rule("send title %text% with subtitle %text%", c -> new Effects.Title(new Target.Self(), c.text(0), c.text(1)));
        rule("send title %text%", c -> new Effects.Title(new Target.Self(), c.text(0), null));
        rule("send action bar %text% to %target%", c -> new Effects.ActionBar(c.target(1), c.text(0)));
        rule("send actionbar %text% to %target%", c -> new Effects.ActionBar(c.target(1), c.text(0)));
        rule("send action bar %text%", c -> new Effects.ActionBar(new Target.Self(), c.text(0)));
        rule("send actionbar %text%", c -> new Effects.ActionBar(new Target.Self(), c.text(0)));
        rule("give %num% level|levels to %target%", c -> new Effects.GiveLevels(c.target(1), c.num(0)));
        rule("give %num% xp|experience to %target%", c -> new Effects.GiveXp(c.target(1), c.num(0)));

        // --- сообщения, предметы, телепорт
        rule("send %text%", c -> new Effects.SendMessage(new Target.Self(), c.text(0)));
        rule("send %text% to %target%", c -> new Effects.SendMessage(c.target(1), c.text(0)));
        rule("message %text%", c -> new Effects.SendMessage(new Target.Self(), c.text(0)));
        rule("message %text% to %target%", c -> new Effects.SendMessage(c.target(1), c.text(0)));
        // give <цель> <предмет> [кол-во] И Skript-порядок give [кол-во] <предмет> to <цель> / add <предмет> to <цель>'s inventory
        rule("add %num% %piece% to %target% 's inventory", c -> new Effects.GiveExpr(c.target(2), c.exprValue(1), c.num(0)));
        rule("add %piece% to %target% 's inventory", c -> new Effects.GiveExpr(c.target(1), c.exprValue(0), null));
        rule("add %num% %piece% to inventory of %target%", c -> new Effects.GiveExpr(c.target(2), c.exprValue(1), c.num(0)));
        rule("add %piece% to inventory of %target%", c -> new Effects.GiveExpr(c.target(1), c.exprValue(0), null));
        rule("give %num% %id% to %target%", c -> new Effects.GiveItem(c.target(2), c.id(1), c.num(0)));
        rule("give %id% to %target%", c -> new Effects.GiveItem(c.target(1), c.id(0), null));
        rule("give %num% %piece% to %target%", c -> new Effects.GiveExpr(c.target(2), c.exprValue(1), c.num(0)));
        rule("give %piece% to %target%", c -> new Effects.GiveExpr(c.target(1), c.exprValue(0), null));
        rule("give %target% %id% %num%", c -> new Effects.GiveItem(c.target(0), c.id(1), c.num(2)));
        rule("give %target% %id%", c -> new Effects.GiveItem(c.target(0), c.id(1), null));
        rule("give %target% %piece% %num%", c -> new Effects.GiveExpr(c.target(0), c.exprValue(1), c.num(2)));
        rule("give %target% %piece%", c -> new Effects.GiveExpr(c.target(0), c.exprValue(1), null));
        // remove / take <предмет> from <цель>'s inventory
        rule("remove|take all %piece% from %target% 's inventory", c -> new Effects.RemoveItem(c.target(1), c.exprValue(0), null, true));
        rule("remove|take all %piece% from inventory of %target%", c -> new Effects.RemoveItem(c.target(1), c.exprValue(0), null, true));
        rule("remove|take %num% %piece% from %target% 's inventory", c -> new Effects.RemoveItem(c.target(2), c.exprValue(1), c.num(0), false));
        rule("remove|take %num% %piece% from inventory of %target%", c -> new Effects.RemoveItem(c.target(2), c.exprValue(1), c.num(0), false));
        rule("remove|take %piece% from %target% 's inventory", c -> new Effects.RemoveItem(c.target(1), c.exprValue(0), null, false));
        rule("remove|take %piece% from inventory of %target%", c -> new Effects.RemoveItem(c.target(1), c.exprValue(0), null, false));
        rule("take all %piece% from %target%", c -> new Effects.RemoveItem(c.target(1), c.exprValue(0), null, true));
        rule("take %num% %piece% from %target%", c -> new Effects.RemoveItem(c.target(2), c.exprValue(1), c.num(0), false));
        rule("take %piece% from %target%", c -> new Effects.RemoveItem(c.target(1), c.exprValue(0), null, false));
        rule("teleport|tp %target% to world spawn", c -> new Effects.TeleportSpawn(c.target(0), true));
        rule("teleport|tp %target% to spawn", c -> new Effects.TeleportSpawn(c.target(0), false));
        rule("teleport|tp %entity% in front of %entity% distance|by %expr%",
                c -> new Effects.TeleportToLocation(c.entity(0),
                        new Expression.RelativeFrontLocation(c.entity(1), null, c.expr(2), false, false)));
        rule("teleport|tp %entity% in front of %entity%",
                c -> new Effects.TeleportToLocation(c.entity(0),
                        new Expression.RelativeFrontLocation(c.entity(1), null, null, false, false)));
        rule("teleport|tp %entity% behind %entity% distance|by %expr%",
                c -> new Effects.TeleportToLocation(c.entity(0),
                        new Expression.RelativeFrontLocation(c.entity(1), null, c.expr(2), true, false)));
        rule("teleport|tp %entity% behind %entity%",
                c -> new Effects.TeleportToLocation(c.entity(0),
                        new Expression.RelativeFrontLocation(c.entity(1), null, null, true, false)));
        rule("teleport|tp %entity% to %num% %num% %num%",
                c -> new Effects.TeleportToPos(c.entity(0), c.num(1), c.num(2), c.num(3)));
        rule("teleport|tp %entity% to %expr% keep_body",
                c -> new Effects.TeleportToLocation(c.entity(0), c.expr(1), true));
        rule("teleport|tp %entity% to %expr% keep body",
                c -> new Effects.TeleportToLocation(c.entity(0), c.expr(1), true));
        rule("teleport|tp %entity% to %entity%", c -> new Effects.TeleportToPlayer(c.entity(0), c.entity(1)));
        rule("teleport|tp %entity% to %expr%", c -> new Effects.TeleportToLocation(c.entity(0), c.expr(1)));

        // --- Поворот головы, взгляда и тела (v1.5.8): set yaw / pitch / body yaw / head yaw / rotation, align/lock/unlock body ---
        rule("set body yaw|body_yaw|body rotation of %entity% to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), null, null, c.num(1), null, false));
        rule("set %entity% 's body yaw|body_yaw|body rotation to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), null, null, c.num(1), null, false));
        rule("set head yaw|head_yaw|head rotation of %entity% to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), null, null, null, c.num(1), false));
        rule("set %entity% 's head yaw|head_yaw|head rotation to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), null, null, null, c.num(1), false));
        rule("set yaw and pitch of %entity% to %num% %num% keep_body",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), c.num(2), null, null, false));
        rule("set yaw and pitch of %entity% to %num% %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), c.num(2), null, null, true));
        rule("set rotation of %entity% to yaw %num% pitch %num% keep_body",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), c.num(2), null, null, false));
        rule("set rotation of %entity% to yaw %num% pitch %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), c.num(2), null, null, true));
        rule("set rotation of %entity% to %num% %num% keep_body",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), c.num(2), null, null, false));
        rule("set rotation of %entity% to %num% %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), c.num(2), null, null, true));
        rule("set yaw of %entity% to %num% keep_body",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), null, null, null, false));
        rule("set %entity% 's yaw to %num% keep_body",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), null, null, null, false));
        rule("set yaw of %entity% to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), null, null, null, true));
        rule("set %entity% 's yaw to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), c.num(1), null, null, null, true));
        rule("set pitch of %entity% to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), null, c.num(1), null, null, false));
        rule("set %entity% 's pitch to %num%",
                c -> new Effects.SetEntityRotation(c.entity(0), null, c.num(1), null, null, false));
        rule("align body of %entity% to %num%",
                c -> new Effects.BodyLockAction(c.entity(0), com.scriptcraft.network.BodyRotationPacket.MODE_SNAP_BODY, c.num(1)));
        rule("align body of %entity%",
                c -> new Effects.BodyLockAction(c.entity(0), com.scriptcraft.network.BodyRotationPacket.MODE_SNAP_BODY, null));
        rule("lock body of %entity% to %num%",
                c -> new Effects.BodyLockAction(c.entity(0), com.scriptcraft.network.BodyRotationPacket.MODE_LOCK_BODY, c.num(1)));
        rule("lock body of %entity%",
                c -> new Effects.BodyLockAction(c.entity(0), com.scriptcraft.network.BodyRotationPacket.MODE_LOCK_BODY, null));
        rule("unlock body of %entity%",
                c -> new Effects.BodyLockAction(c.entity(0), com.scriptcraft.network.BodyRotationPacket.MODE_UNLOCK_BODY, null));

        // --- как в Skript: кик, права, мир, предметы, движение
        rule("kick %target% due to %text%", c -> new Effects.Kick(c.target(0), c.text(1)));
        rule("kick %target% because %text%", c -> new Effects.Kick(c.target(0), c.text(1)));
        rule("kick %target%", c -> new Effects.Kick(c.target(0), null));
        rule("ban %target% due to %text%", c -> new Effects.Ban(c.target(0), c.text(1)));
        rule("ban %target% because %text%", c -> new Effects.Ban(c.target(0), c.text(1)));
        rule("ban %target% for %text%", c -> new Effects.Ban(c.target(0), c.text(1)));
        rule("ban %target%", c -> new Effects.Ban(c.target(0), null));
        rule("set block at targeted block to %piece% with properties|state %piece% and nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.exprValue(0), c.exprValue(1), c.exprValue(2)));
        rule("set block at targeted block to %piece% with properties|state %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.exprValue(0), c.exprValue(1), null));
        rule("set block at targeted block to %piece% with nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.exprValue(0), null, c.exprValue(1)));
        rule("set block at targeted block to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0)));

        // Прямой Skript-синтаксис: set loop-block to stone / set event-block to air / set targeted block to glass
        rule("set targeted block to %piece% with properties|state %piece% and nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.exprValue(0), c.exprValue(1), c.exprValue(2)));
        rule("set targeted block to %piece% with properties|state %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.exprValue(0), c.exprValue(1), null));
        rule("set targeted block to %piece% with nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.exprValue(0), null, c.exprValue(1)));
        rule("set targeted block to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0)));

        for (String[] directBlk : new String[][]{
                {"loop-block|loop_block|%loop-block%", "loc-loop-block"},
                {"event-block|event_block|clicked-block", "loc-event-block"},
                {"clicked block", "loc-event-block"},
                {"event block", "loc-event-block"}
        }) {
            String pat = directBlk[0];
            String kind = directBlk[1];
            rule("set " + pat + " to %piece% with properties|state %piece% and nbt %piece%",
                    c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look(kind), c.exprValue(0), c.exprValue(1), c.exprValue(2)));
            rule("set " + pat + " to %piece% with properties|state %piece%",
                    c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look(kind), c.exprValue(0), c.exprValue(1), null));
            rule("set " + pat + " to %piece% with nbt %piece%",
                    c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look(kind), c.exprValue(0), null, c.exprValue(1)));
            rule("set " + pat + " to %expr%",
                    c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look(kind), c.expr(0)));
        }

        rule("set block at %num% %num% %num% to %piece% with properties|state %piece% and nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.exprValue(3), c.exprValue(4), c.exprValue(5)));
        rule("set block at %num% %num% %num% to %piece% with properties|state %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.exprValue(3), c.exprValue(4), null));
        rule("set block at %num% %num% %num% to %piece% with nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.exprValue(3), null, c.exprValue(4)));
        rule("set block at %num% %num% %num% to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3)));

        rule("set block in front of %target% distance|by %piece% to %piece% with properties|state %piece% and nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null,
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(0)), null, c.exprValue(1), false, true),
                        c.exprValue(2), c.exprValue(3), c.exprValue(4)));
        rule("set block in front of %target% distance|by %piece% to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null,
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(0)), null, c.exprValue(1), false, true),
                        c.expr(2)));
        rule("set block in front of %target% to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null,
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(0)), null, null, false, true),
                        c.expr(1)));
        rule("set block behind %target% distance|by %piece% to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null,
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(0)), null, c.exprValue(1), true, true),
                        c.expr(2)));
        rule("set block behind %target% to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null,
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(0)), null, null, true, true),
                        c.expr(1)));
        rule("set block at %piece% to %piece% with properties|state %piece% and nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.exprValue(1), c.exprValue(2), c.exprValue(3)));
        rule("set block at %piece% to %piece% with properties|state %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.exprValue(1), c.exprValue(2), null));
        rule("set block at %piece% to %piece% with nbt %piece%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.exprValue(1), null, c.exprValue(2)));
        rule("set block at %piece% to %expr%",
                c -> new Effects.SetBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1)));

        // Динамические блоки-хамелеоны (камуфляж, погранные текстуры и разделение граней на 2 половины v1.5.6)
        // Поддержка targeted block, loop-block, event-block, clicked block, block at X Y Z, block at <loc> и <loc>
        rule("set camouflage|mimic|disguise|texture of targeted block side|face %piece% half %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(2), null, c.exprValue(0), c.exprValue(1)));
        rule("set camouflage|mimic|disguise|texture of targeted block side|face %piece% %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(2), null, c.exprValue(0), c.exprValue(1)));
        rule("set camouflage|mimic|disguise|texture of block at %num% %num% %num% side|face %piece% half %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(5), null, c.exprValue(3), c.exprValue(4)));
        rule("set camouflage|mimic|disguise|texture of block at %num% %num% %num% side|face %piece% %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(5), null, c.exprValue(3), c.exprValue(4)));
        rule("set camouflage|mimic|disguise|texture of block at %piece% side|face %piece% half %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(3), null, c.exprValue(1), c.exprValue(2)));
        rule("set camouflage|mimic|disguise|texture of block at %piece% side|face %piece% %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(3), null, c.exprValue(1), c.exprValue(2)));
        rule("set camouflage|mimic|disguise|texture of %piece% side|face %piece% half %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(3), null, c.exprValue(1), c.exprValue(2)));
        rule("set camouflage|mimic|disguise|texture of %piece% side|face %piece% %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(3), null, c.exprValue(1), c.exprValue(2)));
        rule("set camouflage|mimic|disguise|texture of targeted block side|face %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(1), null, c.exprValue(0)));
        rule("set camouflage|mimic|disguise|texture of block at %num% %num% %num% side|face %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(4), null, c.exprValue(3)));
        rule("set camouflage|mimic|disguise|texture of block at %piece% side|face %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(2), null, c.exprValue(1)));
        rule("set camouflage|mimic|disguise|texture of %piece% side|face %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(2), null, c.exprValue(1)));
        rule("set camouflage|mimic|disguise|texture of targeted block to %expr% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0), c.exprValue(1), null));
        rule("set camouflage|mimic|disguise|texture of targeted block to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0), null, null));
        rule("set camouflage|mimic|disguise|texture of block at %num% %num% %num% to %expr% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3), c.exprValue(4), null));
        rule("set camouflage|mimic|disguise|texture of block at %num% %num% %num% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3), null, null));
        rule("set camouflage|mimic|disguise|texture of block at %piece% to %expr% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), c.exprValue(2), null));
        rule("set camouflage|mimic|disguise|texture of block at %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), null, null));
        rule("set camouflage|mimic|disguise|texture of %piece% to %piece% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.exprValue(1), c.exprValue(2), null));
        rule("set camouflage|mimic|disguise|texture of %piece% to %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), null, null));
        rule("disguise targeted block as %expr% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0), c.exprValue(1), null));
        rule("disguise targeted block as %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0), null, null));
        rule("disguise block at %num% %num% %num% as %expr% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3), c.exprValue(4), null));
        rule("disguise block at %num% %num% %num% as %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3), null, null));
        rule("disguise block at %piece% as %expr% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), c.exprValue(2), null));
        rule("disguise block at %piece% as %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), null, null));
        rule("disguise %piece% as %piece% face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.exprValue(1), c.exprValue(2), null));
        rule("disguise %piece% as %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), null, null));
        rule("reset|clear camouflage|mimic|disguise|texture of targeted block side|face %piece% half %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, null, null, c.exprValue(0), c.exprValue(1)));
        rule("reset|clear camouflage|mimic|disguise|texture of targeted block side|face %piece% %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, null, null, c.exprValue(0), c.exprValue(1)));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %num% %num% %num% side|face %piece% half %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null, null, c.exprValue(3), c.exprValue(4)));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %num% %num% %num% side|face %piece% %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null, null, c.exprValue(3), c.exprValue(4)));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %piece% side|face %piece% half %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null, null, c.exprValue(1), c.exprValue(2)));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %piece% side|face %piece% %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null, null, c.exprValue(1), c.exprValue(2)));
        rule("reset|clear camouflage|mimic|disguise|texture of %piece% side|face %piece% half %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null, null, c.exprValue(1), c.exprValue(2)));
        rule("reset|clear camouflage|mimic|disguise|texture of %piece% side|face %piece% %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null, null, c.exprValue(1), c.exprValue(2)));
        rule("reset|clear camouflage|mimic|disguise|texture of targeted block side|face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, null, null, c.exprValue(0)));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %num% %num% %num% side|face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null, null, c.exprValue(3)));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %piece% side|face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null, null, c.exprValue(1)));
        rule("reset|clear camouflage|mimic|disguise|texture of %piece% side|face %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null, null, c.exprValue(1)));
        rule("reset|clear camouflage|mimic|disguise|texture of targeted block",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.LOOK, null, null, null, null, null, null, null));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %num% %num% %num%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null, null, null));
        rule("reset|clear camouflage|mimic|disguise|texture of block at %piece%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null, null, null));
        rule("reset|clear camouflage|mimic|disguise|texture of %expr%",
                c -> new Effects.BlockCamouflage(Effects.SetBlock.Mode.PLACE, null, null, null, c.expr(0), null, null, null));

        rule("set redstone power|signal of targeted block to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.num(0)));
        rule("set redstone of targeted block to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.num(0)));
        rule("set redstone power|signal of block at %num% %num% %num% to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.num(3)));
        rule("set redstone of block at %num% %num% %num% to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.num(3)));
        rule("set redstone power|signal of block at %piece% to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.num(1)));
        rule("set redstone of block at %piece% to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.num(1)));
        rule("set redstone power|signal of %piece% to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.num(1)));
        rule("set redstone of %piece% to %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.num(1)));
        rule("reset|clear redstone power|signal of targeted block",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.LOOK, null, null, null, null, null));
        rule("reset|clear redstone of targeted block",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.LOOK, null, null, null, null, null));
        rule("reset|clear redstone power|signal of block at %num% %num% %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null));
        rule("reset|clear redstone of block at %num% %num% %num%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null));
        rule("reset|clear redstone power|signal of block at %piece%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null));
        rule("reset|clear redstone of block at %piece%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null));
        rule("reset|clear redstone power|signal of %expr%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.expr(0), null));
        rule("reset|clear redstone of %expr%",
                c -> new Effects.BlockRedstone(Effects.SetBlock.Mode.PLACE, null, null, null, c.expr(0), null));
        rule("set collision of targeted block to %expr%",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0)));
        rule("set collision of block at %num% %num% %num% to %expr%",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3)));
        rule("set collision of block at %piece% to %expr%",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1)));
        rule("set collision of %piece% to %expr%",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1)));
        rule("reset|clear collision of targeted block",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.LOOK, null, null, null, null, null));
        rule("reset|clear collision of block at %num% %num% %num%",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null));
        rule("reset|clear collision of block at %piece%",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null));
        rule("reset|clear collision of %expr%",
                c -> new Effects.BlockCollision(Effects.SetBlock.Mode.PLACE, null, null, null, c.expr(0), null));

        // Свойства и NBT любых блоков (facing, powered, lit, open, waterlogged, half, face, axis, part, roll, nbt)
        // Поддерживаются targeted block, block at X Y Z, block at <loc>, loop-block, event-block, clicked block, location of loop-block, {loc}, и притяжательная форма loop-block's facing!
        for (String prop : new String[]{"facing", "powered", "lit", "open", "waterlogged", "half", "face", "axis", "part", "roll"}) {
            String key = prop;
            rule("set " + prop + " of targeted block to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.LOOK, null, null, null, null, key, null, c.expr(0)));
            rule("set " + prop + " of block at %num% %num% %num% to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, key, null, c.expr(3)));
            rule("set " + prop + " of block at %piece% to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), key, null, c.expr(1)));
            rule("set " + prop + " of %piece% to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), key, null, c.expr(1)));
            rule("set loop-block's|loop_block's " + prop + " to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-loop-block"), key, null, c.expr(0)));
            rule("set event-block's|event_block's|clicked-block's " + prop + " to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block"), key, null, c.expr(0)));
            rule("set clicked|event block's " + prop + " to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block"), key, null, c.expr(0)));
            rule("set targeted block's " + prop + " to %expr%",
                    c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.LOOK, null, null, null, null, key, null, c.expr(0)));
        }
        rule("set direction of targeted block to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.LOOK, null, null, null, null, "facing", null, c.expr(0)));
        rule("set direction of block at %num% %num% %num% to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, "facing", null, c.expr(3)));
        rule("set direction of block at %piece% to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), "facing", null, c.expr(1)));
        rule("set direction of %piece% to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), "facing", null, c.expr(1)));
        rule("set loop-block's|loop_block's direction to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-loop-block"), "facing", null, c.expr(0)));
        rule("set event-block's|event_block's|clicked-block's direction to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block"), "facing", null, c.expr(0)));
        rule("set targeted block's direction to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.LOOK, null, null, null, null, "facing", null, c.expr(0)));

        rule("set property|state %piece% of targeted block to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.LOOK, null, null, null, null, null, c.exprValue(0), c.expr(1)));
        rule("set property|state %piece% of block at %num% %num% %num% to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.XYZ, c.num(1), c.num(2), c.num(3), null, null, c.exprValue(0), c.expr(4)));
        rule("set property|state %piece% of block at %piece% to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(1), null, c.exprValue(0), c.expr(2)));
        rule("set property|state %piece% of %piece% to %expr%",
                c -> new Effects.SetBlockProperty(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(1), null, c.exprValue(0), c.expr(2)));

        rule("set properties|state of targeted block to %expr%",
                c -> new Effects.SetBlockProperties(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0)));
        rule("set properties|state of block at %num% %num% %num% to %expr%",
                c -> new Effects.SetBlockProperties(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3)));
        rule("set properties|state of block at %piece% to %expr%",
                c -> new Effects.SetBlockProperties(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1)));
        rule("set properties|state of %piece% to %expr%",
                c -> new Effects.SetBlockProperties(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1)));

        rule("toggle property|state %piece% of targeted block",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.exprValue(0)));
        rule("toggle property|state %piece% of block at %num% %num% %num%",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.XYZ, c.num(1), c.num(2), c.num(3), null, c.exprValue(0)));
        rule("toggle property|state %piece% of block at %piece%",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(1), c.exprValue(0)));
        rule("toggle property|state %piece% of %expr%",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.expr(1), c.exprValue(0)));
        rule("toggle targeted block",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null, null));
        rule("toggle block at %num% %num% %num%",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, null));
        rule("toggle block at %piece%",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), null));
        rule("toggle loop-block|loop_block|%loop-block%",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-loop-block"), null));
        rule("toggle event-block|event_block|clicked-block",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block"), null));
        rule("toggle clicked|event block",
                c -> new Effects.ToggleBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block"), null));

        rule("rotate targeted block",
                c -> new Effects.RotateBlock(Effects.SetBlock.Mode.LOOK, null, null, null, null));
        rule("rotate block at %num% %num% %num%",
                c -> new Effects.RotateBlock(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null));
        rule("rotate block at %piece%",
                c -> new Effects.RotateBlock(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0)));
        rule("rotate loop-block|loop_block|%loop-block%",
                c -> new Effects.RotateBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-loop-block")));
        rule("rotate event-block|event_block|clicked-block",
                c -> new Effects.RotateBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block")));
        rule("rotate clicked|event block",
                c -> new Effects.RotateBlock(Effects.SetBlock.Mode.PLACE, null, null, null, new Expression.Look("loc-event-block")));

        rule("set block nbt of targeted block to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0), false));
        rule("set block nbt of block at %num% %num% %num% to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3), false));
        rule("set block nbt of block at %piece% to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), false));
        rule("set block nbt of %piece% to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), false));
        rule("merge block nbt of targeted block to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.LOOK, null, null, null, null, c.expr(0), true));
        rule("merge block nbt of block at %num% %num% %num% to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.XYZ, c.num(0), c.num(1), c.num(2), null, c.expr(3), true));
        rule("merge block nbt of block at %piece% to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), true));
        rule("merge block nbt of %piece% to %expr%",
                c -> new Effects.SetBlockNbt(Effects.SetBlock.Mode.PLACE, null, null, null, c.exprValue(0), c.expr(1), true));
        rule("op %target%", c -> new Effects.ChangeOp(c.target(0), true));
        rule("deop %target%", c -> new Effects.ChangeOp(c.target(0), false));
        rule("make %target% say|chat %text%", c -> new Effects.Say(c.target(0), c.text(1)));
        rule("make %target% say|chat %expr%", c -> new Effects.Say(c.target(0), c.expr(1)));
        rule("log %text%", c -> new Effects.Log(c.text(0)));
        rule("close inventory of %target%", c -> new Effects.CloseInventory(c.target(0)));
        rule("close %target% 's inventory", c -> new Effects.CloseInventory(c.target(0)));
        rule("close player's inventory", c -> new Effects.CloseInventory(new Target.Self()));
        rule("wake up %target%", c -> new Effects.Wake(c.target(0)));
        rule("wake %target% up", c -> new Effects.Wake(c.target(0)));
        rule("strike fake|effect|visual lightning at %num% %num% %num%", c -> new Effects.Lightning((EntityTarget) null, c.num(0), c.num(1), c.num(2), true));
        rule("strike fake|effect|visual lightning at %entity%", c -> new Effects.Lightning(c.entity(0), null, null, null, true));
        rule("strike fake|effect|visual lightning at %expr%", c -> new Effects.LightningAt(c.expr(0), true));
        rule("strike lightning effect at %num% %num% %num%", c -> new Effects.Lightning((EntityTarget) null, c.num(0), c.num(1), c.num(2), true));
        rule("strike lightning effect at %entity%", c -> new Effects.Lightning(c.entity(0), null, null, null, true));
        rule("strike lightning effect at %expr%", c -> new Effects.LightningAt(c.expr(0), true));
        rule("strike lightning at %num% %num% %num%", c -> new Effects.Lightning((EntityTarget) null, c.num(0), c.num(1), c.num(2), false));
        rule("strike lightning at %entity%", c -> new Effects.Lightning(c.entity(0), null, null, null, false));
        rule("strike lightning at %expr%", c -> new Effects.LightningAt(c.expr(0), false));
        rule("set time to %expr%", c -> new Effects.SetTime(c.expr(0)));
        rule("set weather to clear|sun", c -> new Effects.SetWeather("clear", null));
        rule("set weather to thunder|storm for %piece% " + SECONDS, c -> new Effects.SetWeather("thunder", c.exprValue(0)));
        rule("set weather to rain for %piece% " + SECONDS, c -> new Effects.SetWeather("rain", c.exprValue(0)));
        rule("set weather to thunder|storm", c -> new Effects.SetWeather("thunder", null));
        rule("set weather to rain", c -> new Effects.SetWeather("rain", null));
        rule("drop %num% %id% at %target%", c -> new Effects.DropItem(c.target(2), c.id(1), c.num(0)));
        rule("drop %id% at %target%", c -> new Effects.DropItem(c.target(1), c.id(0), null));
        rule("drop %num% %id% at %expr%", c -> new Effects.DropExpr(new Expression.Text(c.id(1)), c.num(0), null, c.expr(2)));
        rule("drop %id% at %expr%", c -> new Effects.DropExpr(new Expression.Text(c.id(0)), null, null, c.expr(1)));
        rule("drop %num% %piece% at %target%", c -> new Effects.DropExpr(c.exprValue(1), c.num(0), c.target(2), null));
        rule("drop %piece% at %target%", c -> new Effects.DropExpr(c.exprValue(0), null, c.target(1), null));
        rule("drop %num% %piece% at %expr%", c -> new Effects.DropExpr(c.exprValue(1), c.num(0), null, c.expr(2)));
        rule("drop %piece% at %expr%", c -> new Effects.DropExpr(c.exprValue(0), null, null, c.expr(1)));
        rule("set spawn of %target% to %num% %num% %num%",
                c -> new Effects.SetSpawn(c.target(0), c.num(1), c.num(2), c.num(3)));
        rule("set spawn of %target% to %expr%", c -> new Effects.SetSpawnAt(c.target(0), c.expr(1)));
        rule("set spawn of %target%", c -> new Effects.SetSpawn(c.target(0), null, null, null));
        rule("set velocity of %entity% to %num% %num% %num%",
                c -> new Effects.SetVelocity(c.entity(0), c.num(1), c.num(2), c.num(3)));
        rule("set velocity of %entity% to %expr%",
                c -> new Effects.SetVelocityVec(c.entity(0), c.expr(1)));
        rule("set player's velocity to %num% %num% %num%",
                c -> new Effects.SetVelocity(new Target.Self(), c.num(0), c.num(1), c.num(2)));
        rule("set player's velocity to %expr%",
                c -> new Effects.SetVelocityVec(new Target.Self(), c.expr(0)));
        rule("set %target% 's velocity to %num% %num% %num%",
                c -> new Effects.SetVelocity(c.target(0), c.num(1), c.num(2), c.num(3)));
        rule("set %target% 's velocity to %expr%",
                c -> new Effects.SetVelocityVec(c.target(0), c.expr(1)));
        rule("launch %entity% forwards|forward by|with speed|force %expr%", c -> new Effects.Launch(c.entity(0), true, c.expr(1)));
        rule("launch %entity% forwards|forward by|with %expr%", c -> new Effects.Launch(c.entity(0), true, c.expr(1)));
        rule("launch %entity% upwards|up by|with speed|force %expr%", c -> new Effects.Launch(c.entity(0), false, c.expr(1)));
        rule("launch %entity% upwards|up by|with %expr%", c -> new Effects.Launch(c.entity(0), false, c.expr(1)));
        rule("launch %entity% forwards|forward", c -> new Effects.Launch(c.entity(0), true, null));
        rule("launch %entity% upwards|up", c -> new Effects.Launch(c.entity(0), false, null));
        rule("push %entity% away from %entity% with force|speed %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% away from %entity% by|with %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% away from %entity%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.AWAY, null));
        rule("push %entity% from %entity% with force|speed %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% from %entity% by|with %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% from %entity%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.AWAY, null));
        rule("push %entity% towards|toward %entity% with force|speed %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.TOWARDS, c.expr(2)));
        rule("push %entity% towards|toward %entity% by|with %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.TOWARDS, c.expr(2)));
        rule("push %entity% towards|toward %entity%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.TOWARDS, null));
        rule("push %entity% in direction of %entity% with force|speed %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.LOOK, c.expr(2)));
        rule("push %entity% in direction of %entity% by|with %expr%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.LOOK, c.expr(2)));
        rule("push %entity% in direction of %entity%", c -> new Effects.PushFrom(c.entity(0), c.entity(1), null, Effects.PushMode.LOOK, null));
        rule("push %entity% away from %piece% with force|speed %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.exprValue(1), Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% away from %piece% by|with %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.exprValue(1), Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% away from %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.expr(1), Effects.PushMode.AWAY, null));
        rule("push %entity% from %piece% with force|speed %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.exprValue(1), Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% from %piece% by|with %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.exprValue(1), Effects.PushMode.AWAY, c.expr(2)));
        rule("push %entity% from %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.expr(1), Effects.PushMode.AWAY, null));
        rule("push %entity% towards|toward %piece% with force|speed %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.exprValue(1), Effects.PushMode.TOWARDS, c.expr(2)));
        rule("push %entity% towards|toward %piece% by|with %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.exprValue(1), Effects.PushMode.TOWARDS, c.expr(2)));
        rule("push %entity% towards|toward %expr%", c -> new Effects.PushFrom(c.entity(0), null, c.expr(1), Effects.PushMode.TOWARDS, null));
        rule("push %entity% %dir% with force|speed %expr%", c -> new Effects.Push(c.entity(0), c.raw(1).value(), c.expr(2)));
        rule("push %entity% %dir% by|with %expr%", c -> new Effects.Push(c.entity(0), c.raw(1).value(), c.expr(2)));
        rule("push %entity% %dir%", c -> new Effects.Push(c.entity(0), c.raw(1).value(), null));
        rule("create safe explosion at %num% %num% %num% with force|power %expr%",
                c -> new Effects.Explode((EntityTarget) null, c.num(0), c.num(1), c.num(2), c.expr(3), true));
        rule("create safe explosion at %num% %num% %num%", c -> new Effects.Explode((EntityTarget) null, c.num(0), c.num(1), c.num(2), null, true));
        rule("create safe explosion at %entity% with force|power %expr%", c -> new Effects.Explode(c.entity(0), null, null, null, c.expr(1), true));
        rule("create safe explosion at %entity%", c -> new Effects.Explode(c.entity(0), null, null, null, null, true));
        rule("create safe explosion at %piece% with force|power %expr%", c -> new Effects.ExplodeAt(c.exprValue(0), c.expr(1), true));
        rule("create safe explosion at %expr%", c -> new Effects.ExplodeAt(c.expr(0), null, true));
        rule("create explosion at %num% %num% %num% with force|power %expr%",
                c -> new Effects.Explode((EntityTarget) null, c.num(0), c.num(1), c.num(2), c.expr(3), false));
        rule("create explosion at %num% %num% %num%", c -> new Effects.Explode((EntityTarget) null, c.num(0), c.num(1), c.num(2), null, false));
        rule("create explosion at %entity% with force|power %expr%", c -> new Effects.Explode(c.entity(0), null, null, null, c.expr(1), false));
        rule("create explosion at %entity%", c -> new Effects.Explode(c.entity(0), null, null, null, null, false));
        rule("create explosion at %piece% with force|power %expr%", c -> new Effects.ExplodeAt(c.exprValue(0), c.expr(1), false));
        rule("create explosion at %expr%", c -> new Effects.ExplodeAt(c.expr(0), null, false));
        rule("explode at %num% %num% %num% with force|power %expr%",
                c -> new Effects.Explode((EntityTarget) null, c.num(0), c.num(1), c.num(2), c.expr(3), false));
        rule("explode at %num% %num% %num%", c -> new Effects.Explode((EntityTarget) null, c.num(0), c.num(1), c.num(2), null, false));
        rule("explode at %entity% with force|power %expr%", c -> new Effects.Explode(c.entity(0), null, null, null, c.expr(1), false));
        rule("explode at %entity%", c -> new Effects.Explode(c.entity(0), null, null, null, null, false));
        rule("explode at %piece% with force|power %expr%", c -> new Effects.ExplodeAt(c.exprValue(0), c.expr(1), false));
        rule("explode at %expr%", c -> new Effects.ExplodeAt(c.expr(0), null, false));

        // --- частицы (разбираются универсальным parseSpawnParticle в ScriptParser с поддержкой любых опций и сущностей)

        // --- камера: shake, fade, fov, roll, reset
        rule("shake camera of %target% with intensity %num% for %num% ticks|tick",
                c -> new Effects.CameraShake(c.target(0), c.num(1), c.num(2), 1));
        rule("shake camera of %target% with intensity %num% for %num% " + SECONDS,
                c -> new Effects.CameraShake(c.target(0), c.num(1), c.num(2), 20));
        rule("shake camera of %target% with intensity %expr%",
                c -> new Effects.CameraShake(c.target(0), c.expr(1), null, 20));
        rule("shake camera of %target% for %num% ticks|tick",
                c -> new Effects.CameraShake(c.target(0), null, c.num(1), 1));
        rule("shake camera of %target% for %num% " + SECONDS,
                c -> new Effects.CameraShake(c.target(0), null, c.num(1), 20));
        rule("shake camera of %target%",
                c -> new Effects.CameraShake(c.target(0), null, null, 20));

        rule("fade screen of %target% to %color% in %num% stay %num% out %num% ticks|tick",
                c -> new Effects.CameraFade(c.target(0), c.raw(1).value(), c.num(2), c.num(3), c.num(4), 1));
        rule("fade screen of %target% to %color% in %num% stay %num% out %num%",
                c -> new Effects.CameraFade(c.target(0), c.raw(1).value(), c.num(2), c.num(3), c.num(4), 1));
        rule("fade screen of %target% to %color% for %num% " + SECONDS,
                c -> new Effects.CameraFade(c.target(0), c.raw(1).value(), new Expression.Literal(0.3), c.num(2), new Expression.Literal(0.5), 20));
        rule("fade screen of %target% for %num% " + SECONDS,
                c -> new Effects.CameraFade(c.target(0), "#000000", new Expression.Literal(0.3), c.num(1), new Expression.Literal(0.5), 20));
        rule("fade screen of %target% in %num% stay %num% out %num%",
                c -> new Effects.CameraFade(c.target(0), "#000000", c.num(1), c.num(2), c.num(3), 1));

        rule("set camera fov of %target% to %num% for %num% ticks|tick",
                c -> new Effects.CameraFov(c.target(0), c.num(1), c.num(2), 1));
        rule("set camera fov of %target% to %num% for %num% " + SECONDS,
                c -> new Effects.CameraFov(c.target(0), c.num(1), c.num(2), 20));
        rule("set camera fov of %target% to %expr%",
                c -> new Effects.CameraFov(c.target(0), c.expr(1), null, 20));

        rule("roll|tilt camera of %target% by %num% for %num% ticks|tick",
                c -> new Effects.CameraRoll(c.target(0), c.num(1), c.num(2), 1));
        rule("roll|tilt camera of %target% by %num% for %num% " + SECONDS,
                c -> new Effects.CameraRoll(c.target(0), c.num(1), c.num(2), 20));
        rule("roll|tilt camera of %target% by %expr%",
                c -> new Effects.CameraRoll(c.target(0), c.expr(1), null, 20));

        rule("reset camera of %target%", c -> new Effects.CameraReset(c.target(0)));
        rule("reset camera", c -> new Effects.CameraReset(new Target.Self()));

        // --- скорборд
        rule("set scoreboard title %text% for|to|of %target%", c -> new Effects.ScoreboardTitle(c.target(1), c.text(0)));
        rule("set scoreboard title %text%", c -> new Effects.ScoreboardTitle(new Target.Self(), c.text(0)));
        rule("set scoreboard line %num% to %text% for|to|of %target%", c -> new Effects.ScoreboardLine(c.target(2), c.num(0), c.text(1)));
        rule("set scoreboard line %num% to %text%", c -> new Effects.ScoreboardLine(new Target.Self(), c.num(0), c.text(1)));
        rule("clear|remove|hide scoreboard of|for|from %target%", c -> new Effects.ScoreboardClear(c.target(0)));
        rule("clear|remove|hide scoreboard", c -> new Effects.ScoreboardClear(new Target.Self()));
        rule("stop", c -> new Actions.Stop());
        rule("uncancel event", c -> new Actions.UncancelEvent());
        rule("uncancel the event", c -> new Actions.UncancelEvent());
        rule("cancel event", c -> new Actions.CancelEvent());
        rule("cancel the event", c -> new Actions.CancelEvent());
        rule("set join message to none|empty", c -> new Effects.SetJoinQuitMessage(true, null));
        rule("set the join message to none|empty", c -> new Effects.SetJoinQuitMessage(true, null));
        rule("set join message to %text%", c -> new Effects.SetJoinQuitMessage(true, new Expression.Text(c.text(0))));
        rule("set the join message to %text%", c -> new Effects.SetJoinQuitMessage(true, new Expression.Text(c.text(0))));
        rule("set join message %text%", c -> new Effects.SetJoinQuitMessage(true, new Expression.Text(c.text(0))));
        rule("set quit|leave message to none|empty", c -> new Effects.SetJoinQuitMessage(false, null));
        rule("set the quit|leave message to none|empty", c -> new Effects.SetJoinQuitMessage(false, null));
        rule("set quit|leave message to %text%", c -> new Effects.SetJoinQuitMessage(false, new Expression.Text(c.text(0))));
        rule("set the quit|leave message to %text%", c -> new Effects.SetJoinQuitMessage(false, new Expression.Text(c.text(0))));
        rule("set quit|leave message %text%", c -> new Effects.SetJoinQuitMessage(false, new Expression.Text(c.text(0))));

        // --- строковые операции
        rule("replace %piece% with %piece% in %var%", c -> {
            String raw = c.raw(2).value();
            if (!raw.startsWith("{") || !raw.endsWith("}")) {
                throw new ParseException("ожидается переменная {имя}, а не '" + raw + "'");
            }
            return new Effects.ReplaceInVar(c.exprValue(0), c.exprValue(1), raw.substring(1, raw.length() - 1));
        });
        rule("split %piece% by %piece% into %var%", c -> {
            String raw = c.raw(2).value();
            if (!raw.startsWith("{") || !raw.endsWith("::*}")) {
                throw new ParseException("ожидается список {имя::*}, а не '" + raw + "'");
            }
            return new Effects.SplitIntoList(c.exprValue(0), c.exprValue(1), raw.substring(1, raw.length() - 2));
        });

        // --- плавные клиентские анимации (tween) элементов экрана
        rule("animate|tween screen element %piece% for|to|of %target% to %piece% %piece% in %piece% " + SECONDS,
                c -> new Effects.AnimateScreenElement(c.exprValue(0), c.target(1), c.exprValue(2), c.exprValue(3),
                        new Expression.MathBinary(c.exprValue(4), "*", new Expression.Literal(20.0))));
        rule("animate|tween screen element %piece% for|to|of %target% to %piece% %piece% in %piece% ticks|tick",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), c.target(1), c.exprValue(2), c.exprValue(3), c.exprValue(4)));
        rule("animate|tween screen element %piece% for|to|of %target% to %piece% %piece%",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), c.target(1), c.exprValue(2), c.exprValue(3), null));
        rule("animate|tween screen element %piece% to %piece% %piece% in %piece% " + SECONDS,
                c -> new Effects.AnimateScreenElement(c.exprValue(0), null, c.exprValue(1), c.exprValue(2),
                        new Expression.MathBinary(c.exprValue(3), "*", new Expression.Literal(20.0))));
        rule("animate|tween screen element %piece% to %piece% %piece% in %piece% ticks|tick",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), null, c.exprValue(1), c.exprValue(2), c.exprValue(3)));
        rule("animate|tween screen element %piece% to %piece% %piece%",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), null, c.exprValue(1), c.exprValue(2), null));
        rule("animate|tween screen %piece% for|to|of %target% to %piece% %piece% in %piece% " + SECONDS,
                c -> new Effects.AnimateScreenElement(c.exprValue(0), c.target(1), c.exprValue(2), c.exprValue(3),
                        new Expression.MathBinary(c.exprValue(4), "*", new Expression.Literal(20.0))));
        rule("animate|tween screen %piece% for|to|of %target% to %piece% %piece% in %piece% ticks|tick",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), c.target(1), c.exprValue(2), c.exprValue(3), c.exprValue(4)));
        rule("animate|tween screen %piece% for|to|of %target% to %piece% %piece%",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), c.target(1), c.exprValue(2), c.exprValue(3), null));
        rule("animate|tween screen %piece% to %piece% %piece% in %piece% " + SECONDS,
                c -> new Effects.AnimateScreenElement(c.exprValue(0), null, c.exprValue(1), c.exprValue(2),
                        new Expression.MathBinary(c.exprValue(3), "*", new Expression.Literal(20.0))));
        rule("animate|tween screen %piece% to %piece% %piece% in %piece% ticks|tick",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), null, c.exprValue(1), c.exprValue(2), c.exprValue(3)));
        rule("animate|tween screen %piece% to %piece% %piece%",
                c -> new Effects.AnimateScreenElement(c.exprValue(0), null, c.exprValue(1), c.exprValue(2), null));

        // --- экипировка игрока (броня и руки), имя, лор и зачарования предметов
        setterExpr("helmet", (t, v) -> new Effects.SetSlot(new Expression.Literal("helmet"), false, t, null, v, null, null, null));
        setterExpr("head slot", (t, v) -> new Effects.SetSlot(new Expression.Literal("helmet"), false, t, null, v, null, null, null));
        setterExpr("chestplate", (t, v) -> new Effects.SetSlot(new Expression.Literal("chestplate"), false, t, null, v, null, null, null));
        setterExpr("chest slot", (t, v) -> new Effects.SetSlot(new Expression.Literal("chestplate"), false, t, null, v, null, null, null));
        setterExpr("leggings", (t, v) -> new Effects.SetSlot(new Expression.Literal("leggings"), false, t, null, v, null, null, null));
        setterExpr("leg slot", (t, v) -> new Effects.SetSlot(new Expression.Literal("leggings"), false, t, null, v, null, null, null));
        setterExpr("boots", (t, v) -> new Effects.SetSlot(new Expression.Literal("boots"), false, t, null, v, null, null, null));
        setterExpr("feet slot", (t, v) -> new Effects.SetSlot(new Expression.Literal("boots"), false, t, null, v, null, null, null));
        setterExpr("tool", (t, v) -> new Effects.SetSlot(new Expression.Literal("hand"), false, t, null, v, null, null, null));
        setterExpr("held item", (t, v) -> new Effects.SetSlot(new Expression.Literal("hand"), false, t, null, v, null, null, null));
        setterExpr("main hand", (t, v) -> new Effects.SetSlot(new Expression.Literal("hand"), false, t, null, v, null, null, null));
        setterExpr("mainhand", (t, v) -> new Effects.SetSlot(new Expression.Literal("hand"), false, t, null, v, null, null, null));
        setterExpr("offhand", (t, v) -> new Effects.SetSlot(new Expression.Literal("offhand"), false, t, null, v, null, null, null));
        setterExpr("off-hand", (t, v) -> new Effects.SetSlot(new Expression.Literal("offhand"), false, t, null, v, null, null, null));
        setterExpr("off hand", (t, v) -> new Effects.SetSlot(new Expression.Literal("offhand"), false, t, null, v, null, null, null));
        setterExpr("offhand item", (t, v) -> new Effects.SetSlot(new Expression.Literal("offhand"), false, t, null, v, null, null, null));

        rule("set name of player's tool|mainhand to %expr%",
                c -> new Effects.ItemRename(new Target.Self(), null, false, true, c.expr(0)));
        rule("set name of %target% 's tool|mainhand to %expr%",
                c -> new Effects.ItemRename(c.target(0), null, false, true, c.expr(1)));
        rule("set name of slot hotbar %piece% of %target% to %expr%",
                c -> new Effects.ItemRename(c.target(1), c.exprValue(0), true, false, c.expr(2)));
        rule("set name of slot %piece% of %target% to %expr%",
                c -> new Effects.ItemRename(c.target(1), c.exprValue(0), false, false, c.expr(2)));

        rule("set lore of player's tool to %expr%",
                c -> new Effects.ItemLore(new Target.Self(), null, false, true, "set", List.of(c.expr(0))));
        rule("set lore of %target% 's tool to %expr%",
                c -> new Effects.ItemLore(c.target(0), null, false, true, "set", List.of(c.expr(1))));
        rule("set lore of slot hotbar %piece% of %target% to %expr%",
                c -> new Effects.ItemLore(c.target(1), c.exprValue(0), true, false, "set", List.of(c.expr(2))));
        rule("set lore of slot %piece% of %target% to %expr%",
                c -> new Effects.ItemLore(c.target(1), c.exprValue(0), false, false, "set", List.of(c.expr(2))));
        rule("add lore %piece% to player's tool",
                c -> new Effects.ItemLore(new Target.Self(), null, false, true, "add", List.of(c.exprValue(0))));
        rule("add lore %piece% to %target% 's tool",
                c -> new Effects.ItemLore(c.target(1), null, false, true, "add", List.of(c.exprValue(0))));
        rule("add lore %piece% to slot hotbar %piece% of %target%",
                c -> new Effects.ItemLore(c.target(2), c.exprValue(1), true, false, "add", List.of(c.exprValue(0))));
        rule("add lore %piece% to slot %piece% of %target%",
                c -> new Effects.ItemLore(c.target(2), c.exprValue(1), false, false, "add", List.of(c.exprValue(0))));
        rule("clear lore of player's tool",
                c -> new Effects.ItemLore(new Target.Self(), null, false, true, "clear", List.of()));
        rule("clear lore of %target% 's tool",
                c -> new Effects.ItemLore(c.target(0), null, false, true, "clear", List.of()));
        rule("clear lore of slot hotbar %piece% of %target%",
                c -> new Effects.ItemLore(c.target(1), c.exprValue(0), true, false, "clear", List.of()));
        rule("clear lore of slot %piece% of %target%",
                c -> new Effects.ItemLore(c.target(1), c.exprValue(0), false, false, "clear", List.of()));

        rule("enchant player's tool with %piece% level|lvl %expr%",
                c -> new Effects.EnchantItem(new Target.Self(), null, false, true, c.exprValue(0), c.expr(1)));
        rule("enchant player's tool with %expr%",
                c -> new Effects.EnchantItem(new Target.Self(), null, false, true, c.expr(0), null));
        rule("enchant slot hotbar %piece% of %target% with %piece% level|lvl %expr%",
                c -> new Effects.EnchantItem(c.target(1), c.exprValue(0), true, false, c.exprValue(2), c.expr(3)));
        rule("enchant slot hotbar %piece% of %target% with %expr%",
                c -> new Effects.EnchantItem(c.target(1), c.exprValue(0), true, false, c.expr(2), null));
        rule("enchant slot %piece% of %target% with %piece% level|lvl %expr%",
                c -> new Effects.EnchantItem(c.target(1), c.exprValue(0), false, false, c.exprValue(2), c.expr(3)));
        rule("enchant slot %piece% of %target% with %expr%",
                c -> new Effects.EnchantItem(c.target(1), c.exprValue(0), false, false, c.expr(2), null));

        // --- 3D-голограммы (TextDisplay 1.20.1) — с поддержкой at | in front of | behind
        rule("create hologram %piece% text %piece% at %num% %num% %num% scale %piece% billboard %word%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), null, null,
                        c.num(2), c.num(3), c.num(4), c.exprValue(5), c.raw(6).value()));
        rule("create hologram %piece% text %piece% at %num% %num% %num% scale %expr%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), null, null,
                        c.num(2), c.num(3), c.num(4), c.expr(5), "center"));
        rule("create hologram %piece% text %piece% at %num% %num% %num%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), null, null,
                        c.num(2), c.num(3), c.num(4), null, "center"));
        rule("create hologram %piece% text %piece% in front of %target% distance|by %piece% scale %piece% billboard %word%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1),
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(2)), null, c.exprValue(3), false, true), null,
                        null, null, null, c.exprValue(4), c.raw(5).value()));
        rule("create hologram %piece% text %piece% in front of %target% distance|by %piece% scale %expr%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1),
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(2)), null, c.exprValue(3), false, true), null,
                        null, null, null, c.expr(4), "center"));
        rule("create hologram %piece% text %piece% in front of %target% distance|by %expr%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1),
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(2)), null, c.expr(3), false, true), null,
                        null, null, null, null, "center"));
        rule("create hologram %piece% text %piece% in front of %target% scale %piece% billboard %word%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1),
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(2)), null, null, false, true), null,
                        null, null, null, c.exprValue(3), c.raw(4).value()));
        rule("create hologram %piece% text %piece% in front of %target% scale %expr%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1),
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(2)), null, null, false, true), null,
                        null, null, null, c.expr(3), "center"));
        rule("create hologram %piece% text %piece% in front of %target%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1),
                        new Expression.RelativeFrontLocation(new EntityTarget.Players(c.target(2)), null, null, false, true), null,
                        null, null, null, null, "center"));
        rule("create hologram %piece% text %piece% at %target% scale %piece% billboard %word%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), null, c.target(2),
                        null, null, null, c.exprValue(3), c.raw(4).value()));
        rule("create hologram %piece% text %piece% at %target% scale %expr%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), null, c.target(2),
                        null, null, null, c.expr(3), "center"));
        rule("create hologram %piece% text %piece% at %target%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), null, c.target(2),
                        null, null, null, null, "center"));
        rule("create hologram %piece% text %piece% at %piece% scale %piece% billboard %word%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), c.exprValue(2), null,
                        null, null, null, c.exprValue(3), c.raw(4).value()));
        rule("create hologram %piece% text %piece% at %piece% scale %expr%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), c.exprValue(2), null,
                        null, null, null, c.expr(3), "center"));
        rule("create hologram %piece% text %piece% at %expr%",
                c -> new Effects.HologramAction("create", c.exprValue(0), c.exprValue(1), c.expr(2), null,
                        null, null, null, null, "center"));
        rule("set text of hologram %piece% to %expr%",
                c -> new Effects.HologramAction("text", c.exprValue(0), c.expr(1), null, null, null, null, null, null, null));
        rule("move hologram %piece% to %num% %num% %num%",
                c -> new Effects.HologramAction("move", c.exprValue(0), null, null, null, c.num(1), c.num(2), c.num(3), null, null));
        rule("move hologram %piece% to %target%",
                c -> new Effects.HologramAction("move", c.exprValue(0), null, null, c.target(1), null, null, null, null, null));
        rule("move hologram %piece% to %expr%",
                c -> new Effects.HologramAction("move", c.exprValue(0), null, c.expr(1), null, null, null, null, null, null));
        rule("move hologram %piece% to %expr%",
                c -> new Effects.HologramAction("move", c.exprValue(0), null, c.expr(1), null, null, null, null, null, null));
        rule("remove|delete hologram %expr%",
                c -> new Effects.HologramAction("remove", c.expr(0), null, null, null, null, null, null, null, null));
        rule("clear all holograms",
                c -> new Effects.HologramAction("clear", null, null, null, null, null, null, null, null, null));
        rule("clear holograms",
                c -> new Effects.HologramAction("clear", null, null, null, null, null, null, null, null, null));

        // --- ванильные боссбары
        rule("create bossbar %piece% title %piece% color %word% style %word% progress %piece% for|to %target%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.exprValue(1), c.raw(2).value(), c.raw(3).value(), c.exprValue(4), c.target(5)));
        rule("create bossbar %piece% title %piece% color %word% progress %piece% for|to %target%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.exprValue(1), c.raw(2).value(), "progress", c.exprValue(3), c.target(4)));
        rule("create bossbar %piece% title %piece% color %word% for|to %target%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.exprValue(1), c.raw(2).value(), "progress", null, c.target(3)));
        rule("create bossbar %piece% title %piece% progress %piece% for|to %target%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.exprValue(1), "red", "progress", c.exprValue(2), c.target(3)));
        rule("create bossbar %piece% title %piece% for|to %target%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.exprValue(1), "red", "progress", null, c.target(2)));
        rule("create bossbar %piece% title %piece% color %word% progress %expr%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.exprValue(1), c.raw(2).value(), "progress", c.expr(3), null));
        rule("create bossbar %piece% title %piece% color %word%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.exprValue(1), c.raw(2).value(), "progress", null, null));
        rule("create bossbar %piece% title %expr%",
                c -> new Effects.BossBarAction("create", c.exprValue(0), c.expr(1), "red", "progress", null, null));
        rule("set title of bossbar %piece% to %expr%",
                c -> new Effects.BossBarAction("title", c.exprValue(0), c.expr(1), null, null, null, null));
        rule("set progress|value of bossbar %piece% to %expr%",
                c -> new Effects.BossBarAction("progress", c.exprValue(0), null, null, null, c.expr(1), null));
        rule("set color of bossbar %piece% to %word%",
                c -> new Effects.BossBarAction("color", c.exprValue(0), null, c.raw(1).value(), null, null, null));
        rule("set style of bossbar %piece% to %word%",
                c -> new Effects.BossBarAction("style", c.exprValue(0), null, null, c.raw(1).value(), null, null));
        rule("show bossbar %piece% to|for %target%",
                c -> new Effects.BossBarAction("show", c.exprValue(0), null, null, null, null, c.target(1)));
        rule("hide bossbar %piece% from|for %target%",
                c -> new Effects.BossBarAction("hide", c.exprValue(0), null, null, null, null, c.target(1)));
        rule("remove|delete bossbar %expr%",
                c -> new Effects.BossBarAction("remove", c.expr(0), null, null, null, null, null));
        rule("clear all bossbars",
                c -> new Effects.BossBarAction("clear", null, null, null, null, null, null));
        rule("clear bossbars",
                c -> new Effects.BossBarAction("clear", null, null, null, null, null, null));

        // --- команды (выключаются allowCommandEffects = false)
        rule("execute console command %expr%", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("run console command %expr%", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("console command %expr%", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("make console execute command %expr%", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("make console run command %expr%", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("make console command %expr%", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("execute command %piece% as console", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("run command %piece% as console", c -> new Effects.ConsoleCommand(c.expr(0)));
        rule("execute command %piece% as %target%", c -> new Effects.PlayerCommand(c.target(1), c.expr(0)));
        rule("run command %piece% as %target%", c -> new Effects.PlayerCommand(c.target(1), c.expr(0)));
        rule("execute player command %expr%", c -> new Effects.PlayerCommand(new Target.Self(), c.expr(0)));
        rule("run player command %expr%", c -> new Effects.PlayerCommand(new Target.Self(), c.expr(0)));
        rule("make %target% execute command %expr%", c -> new Effects.PlayerCommand(c.target(0), c.expr(1)));
        rule("make %target% run command %expr%", c -> new Effects.PlayerCommand(c.target(0), c.expr(1)));
        rule("make %target% command %expr%", c -> new Effects.PlayerCommand(c.target(0), c.expr(1)));
        rule("sudo %target% %expr%", c -> new Effects.PlayerCommand(c.target(0), c.expr(1)));
    }

    private EffectPatterns() {
    }

    private static void rule(String pattern, Builder builder) {
        String[] words = pattern.split(" ");
        String[][] parts = new String[words.length][];
        for (int i = 0; i < words.length; i++) {
            parts[i] = words[i].split("\\|");
        }
        RULES.add(new Rule(parts, builder));
    }

    /** Регистрирует формы: "set X of <цель> to <v>", "set player's X to <v>" и "set <цель>'s X to <v>". */
    private static void setter(String property, ValueBuilder builder) {
        rule("set " + property + " of %target% to %value%", c -> builder.build(c.target(0), c.raw(1)));
        rule("set player's " + property + " to %value%", c -> builder.build(new Target.Self(), c.raw(0)));
        rule("set %target% 's " + property + " to %value%", c -> builder.build(c.target(0), c.raw(1)));
    }

    /** То же, но значение — выражение до конца строки (число, {переменная} или health of player). */
    private static void setterExpr(String property, ExprBuilder builder) {
        rule("set " + property + " of %target% to %expr%", c -> builder.build(c.target(0), c.expr(1)));
        rule("set player's " + property + " to %expr%", c -> builder.build(new Target.Self(), c.expr(0)));
        rule("set %target% 's " + property + " to %expr%", c -> builder.build(c.target(0), c.expr(1)));
    }

    @FunctionalInterface
    private interface ExprBuilder {
        Action build(Target target, Expression value) throws ParseException;
    }

    /**
     * Пробует разобрать строку как эффект из таблицы.
     * @return действие или null, если ни один шаблон не подошёл (тогда парсер пробует остальные действия)
     * @throws ParseException шаблон подошёл по словам, но значение неверное (например, не число),
     *                        или ни один не подошёл, а цель была записана с ошибкой ("players 5 of player")
     */
    static Action tryParse(List<Token> tokens) throws ParseException {
        if (tokens.size() >= 3 && !tokens.get(0).quoted() && !tokens.get(1).quoted()
                && "play".equalsIgnoreCase(tokens.get(0).value())
                && "sound".equalsIgnoreCase(tokens.get(1).value())) {
            return parsePlaySound(tokens);
        }
        Action lightAction = tryParseColoredLight(tokens);
        if (lightAction != null) {
            return lightAction;
        }
        Action direct = tryParseRules(tokens);
        if (direct != null) {
            return direct;
        }
        // Необязательный артикль "the" в Skript: "set the gamemode of ...", "clear the player's inventory", "close the inventory of ..."
        if (tokens.size() >= 3 && !tokens.get(0).quoted() && !tokens.get(1).quoted()
                && "the".equalsIgnoreCase(tokens.get(1).value())) {
            String h = tokens.get(0).value().toLowerCase(Locale.ROOT);
            if (h.equals("set") || h.equals("clear") || h.equals("delete") || h.equals("reset") || h.equals("close")) {
                List<Token> stripped = new ArrayList<>(tokens.size() - 1);
                stripped.add(tokens.get(0));
                stripped.addAll(tokens.subList(2, tokens.size()));
                return tryParseRules(stripped);
            }
        }
        return null;
    }

    private static Action tryParseRules(List<Token> tokens) throws ParseException {
        ParseException targetError = null;
        for (Rule rule : RULES) {
            List<Object> captures = new ArrayList<>();
            try {
                if (!match(rule.parts(), 0, tokens, 0, captures)) {
                    continue;
                }
            } catch (ParseException e) {
                // Ошибка в записи цели: запомним, вдруг подойдёт другой шаблон.
                if (targetError == null) {
                    targetError = e;
                }
                continue;
            }
            try {
                return rule.builder().build(new Captures(captures));
            } catch (ParseException e) {
                throw e;
            } catch (RuntimeException e) {
                throw new ParseException(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }
        if (targetError != null) {
            throw targetError;
        }
        return null;
    }

    /**
     * Сопоставление шаблона с токенами начиная с позиций pi/ti. %target% занимает столько токенов,
     * сколько разобрал TargetParser (разбор цели однозначный, поэтому перебор длины не нужен).
     */
    private static boolean match(String[][] parts, int pi, List<Token> tokens, int ti, List<Object> captures)
            throws ParseException {
        if (pi == parts.length) {
            return ti == tokens.size();
        }
        String[] alts = parts[pi];
        if (alts[0].equals("%target%")) {
            if (pi + 1 < parts.length && parts[pi + 1].length == 1 && parts[pi + 1][0].equals("'s")) {
                TargetParser.Parsed poss = TargetParser.parsePossessive(tokens, ti);
                if (poss != null) {
                    captures.add(poss.target());
                    if (match(parts, pi + 2, tokens, poss.end(), captures)) {
                        return true;
                    }
                    captures.remove(captures.size() - 1);
                }
                return false;
            }
            TargetParser.Parsed parsed = TargetParser.parse(tokens, ti);
            if (parsed == null) {
                return false;
            }
            captures.add(parsed.target());
            if (match(parts, pi + 1, tokens, parsed.end(), captures)) {
                return true;
            }
            captures.remove(captures.size() - 1);
            return false;
        }
        if (alts[0].equals("%entity%")) {
            TargetParser.ParsedEntity parsed = TargetParser.parseEntity(tokens, ti);
            if (parsed == null) {
                return false;
            }
            captures.add(parsed.target());
            if (match(parts, pi + 1, tokens, parsed.end(), captures)) {
                return true;
            }
            captures.remove(captures.size() - 1);
            return false;
        }
        if (ti >= tokens.size()) {
            return false;
        }
        Token tok = tokens.get(ti);
        if (alts[0].equals("%expr%")) {
            // Выражение только в конце шаблона: съедает все оставшиеся токены.
            if (pi != parts.length - 1) {
                return false;
            }
            ExprParser.Parsed parsed = ExprParser.parse(tokens, ti);
            if (parsed.end() != tokens.size()) {
                return false;
            }
            captures.add(parsed.expression());
            return true;
        }
        if (alts[0].equals("%piece%")) {
            // Одно выражение не в конце строки (drop player's tool at player).
            // Если следующий токен шаблона — "of" (например slot %piece% of %target%), используем parseKeyBeforeOf,
            // чтобы именованный слот helmet/chestplate/tool не поглотил "of <target>" как свойство.
            // Если следующий токен шаблона — единица времени (seconds/ticks), не склеиваем её в TimespanExpr.
            boolean nextIsOf = pi + 1 < parts.length && matchesAny("of", parts[pi + 1]);
            boolean nextIsTimeUnit = pi + 1 < parts.length
                    && (matchesAny("seconds", parts[pi + 1]) || matchesAny("ticks", parts[pi + 1]));
            ExprParser.Parsed parsed = nextIsOf
                    ? ExprParser.parseKeyBeforeOf(tokens, ti)
                    : (nextIsTimeUnit ? ExprParser.parseNoTimespan(tokens, ti) : ExprParser.parse(tokens, ti));
            captures.add(parsed.expression());
            if (match(parts, pi + 1, tokens, parsed.end(), captures)) {
                return true;
            }
            captures.remove(captures.size() - 1);
            return false;
        }
        if (alts[0].startsWith("%")) {
            if (alts[0].equals("%text%") && !tok.quoted()) {
                return false;
            }
            // %num% не должен захватывать обычные слова вроде "location of loop-block" в шаблонах "%num% %num% %num%"!
            if (alts[0].equals("%num%") && !tok.quoted()) {
                Expression candidate = ScriptParser.expression(tok);
                if (candidate instanceof Expression.Text || candidate instanceof Expression.Look) {
                    return false;
                }
            }
            captures.add(tok);
            if (match(parts, pi + 1, tokens, ti + 1, captures)) {
                return true;
            }
            captures.remove(captures.size() - 1);
            return false;
        }
        return !tok.quoted() && matchesAny(tok.value().toLowerCase(Locale.ROOT), alts)
                && match(parts, pi + 1, tokens, ti + 1, captures);
    }

    private static boolean matchesAny(String word, String[] alts) {
        for (String a : alts) {
            if (a.equals(word)) {
                return true;
            }
            if (a.equals("player's") && (word.equals("sender's") || word.equals("executor's") || word.equals("command-sender's"))) {
                return true;
            }
            if (a.equals("player") && (word.equals("sender") || word.equals("executor") || word.equals("command-sender"))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ преобразование значений

    private static Expression num(Token t) throws ParseException {
        Expression e = ScriptParser.expression(t);
        if (e instanceof Expression.Text && !t.quoted()) {
            throw new ParseException("ожидается число или {переменная}, а не '" + t.value() + "'");
        }
        return e;
    }

    /**
     * Имя элемента/группы HUD/GUI/3D-экрана: допускает латиницу, цифры, _ . : - и динамические плейсхолдеры
     * (%player%, %loop-player%, %player's name%, {var} и т.д.).
     */
    static String hudName(String raw) throws ParseException {
        String v = raw == null ? "" : raw.strip();
        if (v.isEmpty() || v.length() > 128) {
            throw new ParseException("имя HUD/элемента должно быть от 1 до 128 символов, а не '" + raw + "'");
        }
        int braceDepth = 0;
        boolean inPercent = false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\0' || c == '\u0001' || c == '\u0002' || c == '\n' || c == '\r') {
                throw new ParseException("недопустимый символ в имени HUD/элемента '" + raw + "'");
            }
            if (c == '{') {
                braceDepth++;
                continue;
            }
            if (c == '}' && braceDepth > 0) {
                braceDepth--;
                continue;
            }
            if (c == '%' && braceDepth == 0) {
                inPercent = !inPercent;
                continue;
            }
            if (inPercent || braceDepth > 0) {
                continue;
            }
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == ':' || c == '-';
            if (!ok) {
                throw new ParseException("имя HUD должно быть латиницей (буквы, цифры, _ . - или %плейсхолдер%), а не '" + raw + "'");
            }
        }
        return v;
    }

    /** Значение полосы: число, {переменная}, выражение или источник клиента (health, food...). */
    private static Expression barValue(Expression e) throws ParseException {
        if (e instanceof Expression.Text text && !BarElement.isSource(text.raw())) {
            throw new ParseException("ожидается число, {переменная}, выражение или источник (" + String.join(", ", BarElement.SOURCES)
                    + "), а не '" + text.raw() + "'");
        }
        return e;
    }

    private static int vanillaPart(Token t) throws ParseException {
        int mask = t.quoted() ? -1 : VanillaHudPart.maskByName(t.value());
        if (mask < 0) {
            throw new ParseException("неизвестная часть ванильного HUD: '" + t.value() + "' (" + VanillaHudPart.names() + ")");
        }
        return mask;
    }

    private static void registerUiEntityRules() {
        String[][] slotGroups = {
                {"weapon|mainhand|hand", "mainhand"},
                {"offhand|shield", "offhand"},
                {"helmet|head", "head"},
                {"chestplate|chest", "chest"},
                {"leggings|legs", "legs"},
                {"boots|feet", "feet"}
        };
        for (String surf : new String[]{"screen", "hud"}) {
            final boolean isHud = "hud".equals(surf);
            for (String elemOpt : new String[]{" " + surf + " element", " " + surf}) {
                for (String[] sg : slotGroups) {
                    final String words = sg[0];
                    final String slotKey = sg[1];
                    rule("set " + words + " of" + elemOpt + " %text% for|of %target% to %spec%",
                            c -> new Actions.ScreenSetEquipment(c.target(1), hudName(c.text(0)), isHud, slotKey, specTokenExpr(c.raw(2))));
                    rule("set " + words + " of" + elemOpt + " %text% for|of %target% to %expr%",
                            c -> new Actions.ScreenSetEquipment(c.target(1), hudName(c.text(0)), isHud, slotKey, c.expr(2)));
                    rule("set " + words + " of" + elemOpt + " %text% to %spec%",
                            c -> new Actions.ScreenSetEquipment(new Target.Self(), hudName(c.text(0)), isHud, slotKey, specTokenExpr(c.raw(1))));
                    rule("set " + words + " of" + elemOpt + " %text% to %expr%",
                            c -> new Actions.ScreenSetEquipment(new Target.Self(), hudName(c.text(0)), isHud, slotKey, c.expr(1)));

                    rule("equip" + elemOpt.substring(0) + " %text% for|of %target% with " + words + " %spec%",
                            c -> new Actions.ScreenSetEquipment(c.target(1), hudName(c.text(0)), isHud, slotKey, specTokenExpr(c.raw(2))));
                    rule("equip" + elemOpt.substring(0) + " %text% with " + words + " %spec%",
                            c -> new Actions.ScreenSetEquipment(new Target.Self(), hudName(c.text(0)), isHud, slotKey, specTokenExpr(c.raw(1))));
                }
                // equip screen element "id" [for p] with <item> (по умолчанию mainhand)
                rule("equip" + elemOpt + " %text% for|of %target% with %spec%",
                        c -> new Actions.ScreenSetEquipment(c.target(1), hudName(c.text(0)), isHud, "mainhand", specTokenExpr(c.raw(2))));
                rule("equip" + elemOpt + " %text% with %spec%",
                        c -> new Actions.ScreenSetEquipment(new Target.Self(), hudName(c.text(0)), isHud, "mainhand", specTokenExpr(c.raw(1))));

                // clear equipment / weapon
                rule("clear equipment|weapon|items of" + elemOpt + " %text% for|of %target%",
                        c -> new Actions.ScreenSetEquipment(c.target(1), hudName(c.text(0)), isHud, "all", new Expression.Text("")));
                rule("clear equipment|weapon|items of" + elemOpt + " %text%",
                        c -> new Actions.ScreenSetEquipment(new Target.Self(), hudName(c.text(0)), isHud, "all", new Expression.Text("")));

                // set anim / play animation / stop animation
                rule("set anim|animation|player_anim|player-anim of" + elemOpt + " %text% for|of %target% to %spec%",
                        c -> new Actions.ScreenSetAnim(c.target(1), hudName(c.text(0)), isHud, specTokenExpr(c.raw(2))));
                rule("set anim|animation|player_anim|player-anim of" + elemOpt + " %text% for|of %target% to %expr%",
                        c -> new Actions.ScreenSetAnim(c.target(1), hudName(c.text(0)), isHud, c.expr(2)));
                rule("set anim|animation|player_anim|player-anim of" + elemOpt + " %text% to %spec%",
                        c -> new Actions.ScreenSetAnim(new Target.Self(), hudName(c.text(0)), isHud, specTokenExpr(c.raw(1))));
                rule("set anim|animation|player_anim|player-anim of" + elemOpt + " %text% to %expr%",
                        c -> new Actions.ScreenSetAnim(new Target.Self(), hudName(c.text(0)), isHud, c.expr(1)));

                rule("play anim|animation %spec% on|in" + elemOpt + " %text% for|of|to %target%",
                        c -> new Actions.ScreenSetAnim(c.target(2), hudName(c.text(1)), isHud, specTokenExpr(c.raw(0))));
                rule("play anim|animation %spec% on|in" + elemOpt + " %text%",
                        c -> new Actions.ScreenSetAnim(new Target.Self(), hudName(c.text(1)), isHud, specTokenExpr(c.raw(0))));
                rule("play player|geo anim|animation %spec% on|in" + elemOpt + " %text% for|of|to %target%",
                        c -> new Actions.ScreenSetAnim(c.target(2), hudName(c.text(1)), isHud, specTokenExpr(c.raw(0))));
                rule("play player|geo anim|animation %spec% on|in" + elemOpt + " %text%",
                        c -> new Actions.ScreenSetAnim(new Target.Self(), hudName(c.text(1)), isHud, specTokenExpr(c.raw(0))));

                rule("stop anim|animation on|in|of" + elemOpt + " %text% for|of %target%",
                        c -> new Actions.ScreenSetAnim(c.target(1), hudName(c.text(0)), isHud, null));
                rule("stop anim|animation on|in|of" + elemOpt + " %text%",
                        c -> new Actions.ScreenSetAnim(new Target.Self(), hudName(c.text(0)), isHud, null));
                rule("stop player|geo anim|animation on|in|of" + elemOpt + " %text% for|of %target%",
                        c -> new Actions.ScreenSetAnim(c.target(1), hudName(c.text(0)), isHud, null));
                rule("stop player|geo anim|animation on|in|of" + elemOpt + " %text%",
                        c -> new Actions.ScreenSetAnim(new Target.Self(), hudName(c.text(0)), isHud, null));

                // walk / sneaking
                rule("set walk of" + elemOpt + " %text% for|of %target% to %spec%",
                        c -> new Actions.ScreenSetPose(c.target(1), hudName(c.text(0)), isHud, "walk", specTokenExpr(c.raw(2))));
                rule("set walk of" + elemOpt + " %text% to %spec%",
                        c -> new Actions.ScreenSetPose(new Target.Self(), hudName(c.text(0)), isHud, "walk", specTokenExpr(c.raw(1))));
                rule("set sneaking|crouch of" + elemOpt + " %text% for|of %target% to %spec%",
                        c -> new Actions.ScreenSetPose(c.target(1), hudName(c.text(0)), isHud, "sneaking", specTokenExpr(c.raw(2))));
                rule("set sneaking|crouch of" + elemOpt + " %text% to %spec%",
                        c -> new Actions.ScreenSetPose(new Target.Self(), hudName(c.text(0)), isHud, "sneaking", specTokenExpr(c.raw(1))));

                // color / border
                rule("set color of" + elemOpt + " %text% for|of %target% to %spec%",
                        c -> new Actions.ScreenSetColor(c.target(1), hudName(c.text(0)), isHud, false, specTokenExpr(c.raw(2))));
                rule("set color of" + elemOpt + " %text% to %spec%",
                        c -> new Actions.ScreenSetColor(new Target.Self(), hudName(c.text(0)), isHud, false, specTokenExpr(c.raw(1))));
                rule("set border|border_color|border-color of" + elemOpt + " %text% for|of %target% to %spec%",
                        c -> new Actions.ScreenSetColor(c.target(1), hudName(c.text(0)), isHud, true, specTokenExpr(c.raw(2))));
                rule("set border|border_color|border-color of" + elemOpt + " %text% to %spec%",
                        c -> new Actions.ScreenSetColor(new Target.Self(), hudName(c.text(0)), isHud, true, specTokenExpr(c.raw(1))));

                if (isHud) {
                    rule("set skin of" + elemOpt + " %text% for|of %target% to %expr%",
                            c -> new Actions.ScreenSetSkin(c.target(1), hudName(c.text(0)), c.expr(2), true));
                    rule("set skin of" + elemOpt + " %text% to %expr%",
                            c -> new Actions.ScreenSetSkin(new Target.Self(), hudName(c.text(0)), c.expr(1), true));
                    rule("set entity of" + elemOpt + " %text% for|of %target% to %expr%",
                            c -> new Actions.ScreenSetEntity(c.target(1), hudName(c.text(0)), c.expr(2), true));
                    rule("set entity of" + elemOpt + " %text% to %expr%",
                            c -> new Actions.ScreenSetEntity(new Target.Self(), hudName(c.text(0)), c.expr(1), true));
                    rule("set spin of" + elemOpt + " %text% for|of %target% to left %num%",
                            c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), -1f, true));
                    rule("set spin of" + elemOpt + " %text% for|of %target% to right %num%",
                            c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), 1f, true));
                    rule("set spin of" + elemOpt + " %text% for|of %target% to %num%",
                            c -> new Actions.ScreenSetSpin(c.target(1), hudName(c.text(0)), c.num(2), 1f, true));
                    rule("set spin of" + elemOpt + " %text% to left %num%",
                            c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), -1f, true));
                    rule("set spin of" + elemOpt + " %text% to right %num%",
                            c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), 1f, true));
                    rule("set spin of" + elemOpt + " %text% to %num%",
                            c -> new Actions.ScreenSetSpin(new Target.Self(), hudName(c.text(0)), c.num(1), 1f, true));
                    rule("set look of" + elemOpt + " %text% for|of %target% to cursor|mouse",
                            c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.CURSOR, null, null, true));
                    rule("set look of" + elemOpt + " %text% to cursor|mouse",
                            c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.CURSOR, null, null, true));
                    rule("set look of" + elemOpt + " %text% for|of %target% to none|fixed|off",
                            c -> new Actions.ScreenSetLook(c.target(1), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.NONE, null, null, true));
                    rule("set look of" + elemOpt + " %text% to none|fixed|off",
                            c -> new Actions.ScreenSetLook(new Target.Self(), hudName(c.text(0)), com.scriptcraft.screen.EntityElement.LookMode.NONE, null, null, true));
                }
            }
        }
    }

    /**
     * Гибкий разбор цветного освещения:
     * - spawn|create [colored] light <id> at <x y z|loc|target> [with] color <#HEX> [radius R] [intensity I]
     * - spawn|create [colored] light <id> following|from|attached to <player|entity> [with] color <#HEX> [radius R] [intensity I]
     * - set [colored] light <id> color|radius|intensity [to] <val>
     * - move [colored] light <id> to <x y z|loc|target>
     * - remove|delete|clear [colored] light <id>
     * - clear|remove all [colored] lights
     */
    private static Action tryParseColoredLight(List<Token> tokens) throws ParseException {
        if (tokens.size() < 3 || tokens.get(0).quoted()) return null;
        String head = tokens.get(0).value().toLowerCase(Locale.ROOT);

        // clear|remove|delete all [colored] lights
        if ((head.equals("clear") || head.equals("remove") || head.equals("delete"))
                && tokens.size() >= 3 && !tokens.get(1).quoted()
                && tokens.get(1).value().equalsIgnoreCase("all")) {
            int idx = 2;
            if (idx < tokens.size() && !tokens.get(idx).quoted()
                    && (tokens.get(idx).value().equalsIgnoreCase("colored") || tokens.get(idx).value().equalsIgnoreCase("rgb"))) {
                idx++;
            }
            if (idx == tokens.size() - 1 && !tokens.get(idx).quoted()
                    && (tokens.get(idx).value().equalsIgnoreCase("lights") || tokens.get(idx).value().equalsIgnoreCase("light"))) {
                return new Effects.ClearColoredLights();
            }
        }

        // Проверка префикса: <head> [colored|rgb] light ...
        int li = 1;
        boolean hasColoredWord = false;
        if (li < tokens.size() && !tokens.get(li).quoted()
                && (tokens.get(li).value().equalsIgnoreCase("colored") || tokens.get(li).value().equalsIgnoreCase("rgb"))) {
            hasColoredWord = true;
            li++;
        }
        if (li >= tokens.size() || tokens.get(li).quoted() || !tokens.get(li).value().equalsIgnoreCase("light")) {
            return null;
        }
        int idIdx = li + 1;
        if (idIdx >= tokens.size()) {
            return null;
        }

        // remove|delete|clear [colored] light <id>
        if (head.equals("remove") || head.equals("delete") || head.equals("clear")) {
            if (idIdx == tokens.size() - 1) {
                return new Effects.RemoveColoredLight(tokens.get(idIdx).value());
            }
            return null;
        }

        // set [colored] light <id> color|radius|intensity [to] <val>
        if (head.equals("set")) {
            if (idIdx + 2 >= tokens.size()) return null;
            String lightId = tokens.get(idIdx).value();
            String prop = tokens.get(idIdx + 1).quoted() ? "" : tokens.get(idIdx + 1).value().toLowerCase(Locale.ROOT);
            if (!prop.equals("color") && !prop.equals("radius") && !prop.equals("range")
                    && !prop.equals("intensity") && !prop.equals("strength")) {
                return null;
            }
            String normProp = prop.equals("range") ? "radius" : (prop.equals("strength") ? "intensity" : prop);
            int valIdx = idIdx + 2;
            if (valIdx < tokens.size() && !tokens.get(valIdx).quoted() && tokens.get(valIdx).value().equalsIgnoreCase("to")) {
                valIdx++;
            }
            if (valIdx != tokens.size() - 1) {
                throw new ParseException("ожидается значение после set colored light " + lightId + " " + normProp);
            }
            Expression val = normProp.equals("color") ? specTokenExpr(tokens.get(valIdx)) : num(tokens.get(valIdx));
            return new Effects.UpdateColoredLight(lightId, normProp, val);
        }

        // move [colored] light <id> to <x y z|loc|target>
        if (head.equals("move")) {
            if (idIdx + 2 >= tokens.size() || tokens.get(idIdx + 1).quoted()
                    || !tokens.get(idIdx + 1).value().equalsIgnoreCase("to")) {
                return null;
            }
            String lightId = tokens.get(idIdx).value();
            int srcStart = idIdx + 2;
            int srcEnd = tokens.size();
            if (srcEnd - srcStart == 3) {
                try {
                    return new Effects.MoveColoredLight(lightId, null, null,
                            num(tokens.get(srcStart)), num(tokens.get(srcStart + 1)), num(tokens.get(srcStart + 2)));
                } catch (ParseException ignored) {
                }
            }
            try {
                TargetParser.Parsed pt = TargetParser.parse(tokens, srcStart);
                if (pt != null && pt.end() == srcEnd) {
                    return new Effects.MoveColoredLight(lightId, pt.target(), null, null, null, null);
                }
            } catch (ParseException ignored) {
            }
            List<Token> locSlice = tokens.subList(srcStart, srcEnd);
            ExprParser.Parsed parsedLoc = ExprParser.parse(locSlice, 0);
            if (parsedLoc.end() != locSlice.size()) {
                throw new ParseException("не удалось разобрать локацию в move colored light");
            }
            return new Effects.MoveColoredLight(lightId, null, parsedLoc.expression(), null, null, null);
        }

        // spawn|create [colored] light <id> at|following|from|attached to ... color <#HEX> [radius R] [intensity I]
        if (!head.equals("spawn") && !head.equals("create")) {
            return null;
        }
        if (idIdx + 2 >= tokens.size()) {
            if (hasColoredWord) {
                throw new ParseException("синтаксис: spawn colored light <id> at <локация> color #FF3366 [radius 10] [intensity 1.0]");
            }
            return null;
        }
        String lightId = tokens.get(idIdx).value();
        int modeIdx = idIdx + 1;
        String mode = tokens.get(modeIdx).quoted() ? "" : tokens.get(modeIdx).value().toLowerCase(Locale.ROOT);
        boolean follow = false;
        int srcStart;
        if (mode.equals("at")) {
            srcStart = modeIdx + 1;
        } else if (mode.equals("in") && modeIdx + 2 < tokens.size()
                && !tokens.get(modeIdx + 1).quoted() && tokens.get(modeIdx + 1).value().equalsIgnoreCase("front")
                && !tokens.get(modeIdx + 2).quoted() && tokens.get(modeIdx + 2).value().equalsIgnoreCase("of")) {
            // spawn colored light "lamp" in front of player [distance 1.5] color #FF3366
            srcStart = modeIdx;
        } else if (mode.equals("behind")) {
            srcStart = modeIdx;
        } else if (mode.equals("following") || mode.equals("from")) {
            follow = true;
            srcStart = modeIdx + 1;
        } else if (mode.equals("attached") && modeIdx + 1 < tokens.size() && !tokens.get(modeIdx + 1).quoted()
                && tokens.get(modeIdx + 1).value().equalsIgnoreCase("to")) {
            follow = true;
            srcStart = modeIdx + 2;
        } else {
            return null;
        }

        int modStart = tokens.size();
        for (int i = srcStart; i < tokens.size(); i++) {
            if (tokens.get(i).quoted()) continue;
            String w = tokens.get(i).value().toLowerCase(Locale.ROOT);
            if (w.equals("with") || w.equals("color") || w.equals("radius") || w.equals("range")
                    || w.equals("intensity") || w.equals("strength")) {
                modStart = i;
                break;
            }
        }
        Expression colorExpr = new Expression.Text("#FFFFFF");
        Expression radiusExpr = null;
        Expression intensityExpr = null;
        int mi = modStart;
        while (mi < tokens.size()) {
            String w = tokens.get(mi).quoted() ? "" : tokens.get(mi).value().toLowerCase(Locale.ROOT);
            if (w.equals("with") || w.equals("and")) {
                mi++;
                continue;
            }
            if (w.equals("color") && mi + 1 < tokens.size()) {
                colorExpr = specTokenExpr(tokens.get(mi + 1));
                mi += 2;
                continue;
            }
            if ((w.equals("radius") || w.equals("range")) && mi + 1 < tokens.size()) {
                radiusExpr = num(tokens.get(mi + 1));
                mi += 2;
                continue;
            }
            if ((w.equals("intensity") || w.equals("strength")) && mi + 1 < tokens.size()) {
                intensityExpr = num(tokens.get(mi + 1));
                mi += 2;
                continue;
            }
            throw new ParseException("неизвестный параметр colored light: '" + tokens.get(mi).value()
                    + "' (ожидается color, radius или intensity)");
        }

        int srcEnd = modStart;
        if (!follow && srcEnd > srcStart + 1 && !tokens.get(srcEnd - 1).quoted()) {
            String tail = tokens.get(srcEnd - 1).value().toLowerCase(Locale.ROOT);
            if (tail.equals("following") || tail.equals("attached")) {
                follow = true;
                srcEnd--;
            }
        }
        if (srcStart >= srcEnd) {
            throw new ParseException("укажите позицию или цель для spawn colored light");
        }

        if (follow) {
            try {
                TargetParser.ParsedEntity pe = TargetParser.parseEntity(tokens, srcStart);
                if (pe != null && pe.end() == srcEnd) {
                    return new Effects.SpawnColoredLight(lightId, null, pe.target(), null, null, null, null,
                            true, colorExpr, radiusExpr, intensityExpr);
                }
            } catch (ParseException ignored) {
            }
            TargetParser.Parsed pt = TargetParser.parse(tokens, srcStart);
            if (pt == null || pt.end() != srcEnd) {
                throw new ParseException("не удалось разобрать цель/энтити для spawn colored light");
            }
            return new Effects.SpawnColoredLight(lightId, pt.target(), null, null, null, null, null,
                    true, colorExpr, radiusExpr, intensityExpr);
        }

        if (srcEnd - srcStart == 3) {
            try {
                return new Effects.SpawnColoredLight(lightId, null, null, null,
                        num(tokens.get(srcStart)), num(tokens.get(srcStart + 1)), num(tokens.get(srcStart + 2)),
                        false, colorExpr, radiusExpr, intensityExpr);
            } catch (ParseException ignored) {
            }
        }

        try {
            TargetParser.Parsed pt = TargetParser.parse(tokens, srcStart);
            if (pt != null && pt.end() == srcEnd) {
                return new Effects.SpawnColoredLight(lightId, pt.target(), null, null, null, null, null,
                        false, colorExpr, radiusExpr, intensityExpr);
            }
        } catch (ParseException ignored) {
        }

        try {
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(tokens, srcStart);
            if (pe != null && pe.end() == srcEnd) {
                return new Effects.SpawnColoredLight(lightId, null, pe.target(), null, null, null, null,
                        false, colorExpr, radiusExpr, intensityExpr);
            }
        } catch (ParseException ignored) {
        }

        List<Token> locSlice = tokens.subList(srcStart, srcEnd);
        ExprParser.Parsed parsedLoc = ExprParser.parse(locSlice, 0);
        if (parsedLoc.end() != locSlice.size()) {
            throw new ParseException("не удалось разобрать локацию в spawn colored light");
        }
        return new Effects.SpawnColoredLight(lightId, null, null, parsedLoc.expression(), null, null, null,
                false, colorExpr, radiusExpr, intensityExpr);
    }

    private static Action parsePlaySound(List<Token> tokens) throws ParseException {
        String soundId = parseSoundIdToken(tokens.get(2));
        if (tokens.size() == 3) {
            return new Effects.PlaySound(new Target.Self(), soundId, null, null, null);
        }
        int modStart = tokens.size();
        for (int i = 3; i < tokens.size(); i++) {
            if (tokens.get(i).quoted()) continue;
            String w = tokens.get(i).value().toLowerCase(Locale.ROOT);
            if (w.equals("with") || w.equals("volume") || w.equals("vol") || w.equals("pitch")
                    || w.equals("min") || w.equals("minimal") || w.equals("min_volume") || w.equals("minimal_volume")) {
                modStart = i;
                break;
            }
        }
        Expression volExpr = null;
        Expression pitchExpr = null;
        Expression minVolExpr = null;
        int mi = modStart;
        while (mi < tokens.size()) {
            String w = tokens.get(mi).quoted() ? "" : tokens.get(mi).value().toLowerCase(Locale.ROOT);
            if (w.equals("with") || w.equals("and")) {
                mi++;
                continue;
            }
            if ((w.equals("volume") || w.equals("vol")) && mi + 1 < tokens.size()) {
                volExpr = num(tokens.get(mi + 1));
                mi += 2;
                continue;
            }
            if (w.equals("pitch") && mi + 1 < tokens.size()) {
                pitchExpr = num(tokens.get(mi + 1));
                mi += 2;
                continue;
            }
            if ((w.equals("min") || w.equals("minimal")) && mi + 2 < tokens.size()
                    && !tokens.get(mi + 1).quoted()
                    && (tokens.get(mi + 1).value().equalsIgnoreCase("volume")
                        || tokens.get(mi + 1).value().equalsIgnoreCase("vol"))) {
                minVolExpr = num(tokens.get(mi + 2));
                mi += 3;
                continue;
            }
            if ((w.equals("min_volume") || w.equals("minimal_volume") || w.equals("minvol")) && mi + 1 < tokens.size()) {
                minVolExpr = num(tokens.get(mi + 1));
                mi += 2;
                continue;
            }
            throw new ParseException("неизвестный параметр play sound: '" + tokens.get(mi).value()
                    + "' (ожидается volume, pitch или min volume)");
        }

        if (modStart == 3) {
            return new Effects.PlaySound(new Target.Self(), soundId, volExpr, pitchExpr, minVolExpr);
        }

        String mode = tokens.get(3).quoted() ? "" : tokens.get(3).value().toLowerCase(Locale.ROOT);
        if (mode.equals("to")) {
            TargetParser.Parsed p = TargetParser.parse(tokens, 4);
            if (p == null || p.end() != modStart) {
                throw new ParseException("лишние слова после цели в play sound ... to <цель>");
            }
            return new Effects.PlaySound(p.target(), soundId, volExpr, pitchExpr, minVolExpr);
        }

        boolean follow = false;
        int srcStart;
        if (mode.equals("from") || mode.equals("following")) {
            follow = true;
            srcStart = 4;
        } else if (mode.equals("attached") && modStart > 4 && !tokens.get(4).quoted()
                && tokens.get(4).value().equalsIgnoreCase("to")) {
            follow = true;
            srcStart = 5;
        } else if (mode.equals("at")) {
            srcStart = 4;
        } else if ((mode.equals("in") && modStart > 5
                && !tokens.get(4).quoted() && tokens.get(4).value().equalsIgnoreCase("front")
                && !tokens.get(5).quoted() && tokens.get(5).value().equalsIgnoreCase("of"))
                || mode.equals("behind")) {
            srcStart = 3;
        } else {
            throw new ParseException("после play sound <id> ожидается to / at / in front of / behind / from / following / attached to");
        }
        if (srcStart >= modStart) {
            throw new ParseException("укажите источник звука после '" + mode + "'");
        }

        // Разделяем необязательную часть "for|to <слушатели>"
        int srcEnd = modStart;
        Target listeners = null;
        for (int k = srcStart + 1; k < modStart; k++) {
            if (tokens.get(k).quoted()) continue;
            String kw = tokens.get(k).value().toLowerCase(Locale.ROOT);
            if (kw.equals("for") || kw.equals("to")) {
                TargetParser.Parsed lp = TargetParser.parse(tokens, k + 1);
                if (lp != null && lp.end() == modStart) {
                    listeners = lp.target();
                    srcEnd = k;
                    break;
                }
            }
        }

        // Опциональный суффикс "following" / "attached" после "at <цель>"
        if (!follow && srcEnd > srcStart + 1 && !tokens.get(srcEnd - 1).quoted()) {
            String tail = tokens.get(srcEnd - 1).value().toLowerCase(Locale.ROOT);
            if (tail.equals("following") || tail.equals("attached")) {
                follow = true;
                srcEnd--;
            }
        }

        // 1) Привязка к движущемуся игроку или энтити
        if (follow) {
            try {
                TargetParser.ParsedEntity pe = TargetParser.parseEntity(tokens, srcStart);
                if (pe != null && pe.end() == srcEnd) {
                    return new Effects.PlaySoundAt(soundId, null, pe.target(), null, null, null, null,
                            true, listeners, volExpr, pitchExpr, minVolExpr);
                }
            } catch (ParseException ignored) {
            }
            TargetParser.Parsed pt = TargetParser.parse(tokens, srcStart);
            if (pt == null || pt.end() != srcEnd) {
                throw new ParseException("не удалось разобрать цель/энтити для привязки звука");
            }
            return new Effects.PlaySoundAt(soundId, pt.target(), null, null, null, null, null,
                    true, listeners, volExpr, pitchExpr, minVolExpr);
        }

        // 2) Координаты x y z (ровно 3 токена)
        if (srcEnd - srcStart == 3) {
            try {
                Expression ex = num(tokens.get(srcStart));
                Expression ey = num(tokens.get(srcStart + 1));
                Expression ez = num(tokens.get(srcStart + 2));
                return new Effects.PlaySoundAt(soundId, null, null, null, ex, ey, ez,
                        false, listeners, volExpr, pitchExpr, minVolExpr);
            } catch (ParseException ignored) {
            }
        }

        // 3) Цель-игрок (at player / at all players / at arg-1)
        try {
            TargetParser.Parsed pt = TargetParser.parse(tokens, srcStart);
            if (pt != null && pt.end() == srcEnd) {
                return new Effects.PlaySoundAt(soundId, pt.target(), null, null, null, null, null,
                        false, listeners, volExpr, pitchExpr, minVolExpr);
            }
        } catch (ParseException ignored) {
        }

        // 4) Цель-энтити (at event-entity / at victim / at targeted entity / at loop-entity)
        try {
            TargetParser.ParsedEntity pe = TargetParser.parseEntity(tokens, srcStart);
            if (pe != null && pe.end() == srcEnd) {
                return new Effects.PlaySoundAt(soundId, null, pe.target(), null, null, null, null,
                        false, listeners, volExpr, pitchExpr, minVolExpr);
            }
        } catch (ParseException ignored) {
        }

        // 5) Произвольное выражение локации (at location of targeted block / at {-loc} / at location(x, y, z))
        List<Token> locSlice = tokens.subList(srcStart, srcEnd);
        ExprParser.Parsed parsedLoc = ExprParser.parse(locSlice, 0);
        if (parsedLoc.end() != locSlice.size()) {
            throw new ParseException("не удалось разобрать локацию в play sound");
        }
        return new Effects.PlaySoundAt(soundId, null, null, parsedLoc.expression(), null, null, null,
                false, listeners, volExpr, pitchExpr, minVolExpr);
    }

    private static String parseSoundIdToken(Token t) throws ParseException {
        String raw = t.value().strip();
        if (raw.length() > 2 && raw.startsWith("{") && raw.endsWith("}")) {
            return raw;
        }
        if (raw.contains("%{") || raw.contains("%")) {
            return raw;
        }
        int brace = raw.indexOf('{');
        String id = brace <= 0 ? raw : raw.substring(0, brace);
        String v = id.toLowerCase(Locale.ROOT);
        if (!ID.matcher(v).matches()) {
            throw new ParseException("некорректный id звука: '" + v + "'");
        }
        return brace <= 0 ? v : v + raw.substring(brace);
    }

    private static Expression specTokenExpr(Token t) throws ParseException {
        if (!t.quoted() && t.value().length() > 2 && t.value().startsWith("{") && t.value().endsWith("}") && !t.value().contains(":\"")) {
            return ScriptParser.expression(t);
        }
        return new Expression.Text(t.value());
    }

    private static GameType gameMode(Token t) throws ParseException {
        return switch (t.value().toLowerCase(Locale.ROOT)) {
            case "survival", "s", "0" -> GameType.SURVIVAL;
            case "creative", "c", "1" -> GameType.CREATIVE;
            case "adventure", "a", "2" -> GameType.ADVENTURE;
            case "spectator", "sp", "3" -> GameType.SPECTATOR;
            default -> throw new ParseException("неизвестный режим игры: " + t.value() + " (survival, creative, adventure, spectator)");
        };
    }

    /** Захваченные значения шаблона по порядку: Token для одиночных значений, Target для %target%. */
    private record Captures(List<Object> values) {
        Token raw(int i) {
            return (Token) values.get(i);
        }

        Target target(int i) {
            return (Target) values.get(i);
        }

        EntityTarget entity(int i) {
            return (EntityTarget) values.get(i);
        }

        Expression num(int i) throws ParseException {
            return EffectPatterns.num(raw(i));
        }

        Expression expr(int i) {
            return (Expression) values.get(i);
        }

        String text(int i) throws ParseException {
            Token t = raw(i);
            if (!t.quoted()) {
                throw new ParseException("ожидается текст в кавычках, а не '" + t.value() + "'");
            }
            return t.value();
        }

        String id(int i) throws ParseException {
            String raw = raw(i).value().strip();
            if (raw.length() > 2 && raw.startsWith("{") && raw.endsWith("}")) {
                return raw;
            }
            if (raw.contains("%{")) {
                return raw;
            }
            int brace = raw.indexOf('{');
            String id = brace <= 0 ? raw : raw.substring(0, brace);
            String v = id.toLowerCase(Locale.ROOT);
            if (!ID.matcher(v).matches()) {
                throw new ParseException("некорректный id: '" + v + "' (пример: speed, minecraft:speed, entity.player.levelup)");
            }
            return brace <= 0 ? v : v + raw.substring(brace);
        }

        /** Выражение, пойманное %piece% (не в конце строки). */
        Expression exprValue(int i) {
            return (Expression) values.get(i);
        }
    }
}
