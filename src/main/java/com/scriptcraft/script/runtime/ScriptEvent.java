package com.scriptcraft.script.runtime;

import java.util.Locale;

/**
 * События, на которые могут подписываться скрипты ("on join:", "on death:", "on chat:").
 * Несколько событий у одного обработчика: "on join or death:" (см. ScriptParser).
 * Периодика "every 5 seconds:" — это не событие, а отдельный блок (PeriodHandler).
 */
public enum ScriptEvent {
    /** Игрок зашёл на сервер (в контексте — этот игрок). */
    JOIN("join", true),
    /** Игрок вышел (в контексте — этот игрок). */
    QUIT("quit", true),
    /** Первый заход этого игрока (ещё ни разу не выходил). Вместе с ним всё равно срабатывает join. */
    FIRST_JOIN("first join", true, "firstjoin"),
    /** Игрок умер. Можно отменить (cancel event). %attacker%, %cause%. */
    DEATH("death", true, "player death"),
    /** Игрок возродился. */
    RESPAWN("respawn", true, "player respawn"),
    /** Сообщение в чат. Можно отменить. %message%. */
    CHAT("chat", true, "player chat"),
    /** Сломал блок. Можно отменить. %block%, %x%, %y%, %z%. */
    BREAK("break", true, "block break", "mine", "break block"),
    /** Поставил блок. Можно отменить. %block%, %x%, %y%, %z%. */
    PLACE("place", true, "block place", "place block"),
    /** ПКМ по блоку, воздуху, предмету или сущности (основная рука). Можно отменить. %block%, %item%, %x%, %y%, %z%, %clicked_entity%. */
    RIGHT_CLICK("right click", true, "rightclick", "right click block", "right click air", "right click entity"),
    /** ЛКМ по блоку или воздуху (основная рука, включая режим Приключения). Можно отменить. %block%, %x%, %y%, %z%. */
    LEFT_CLICK("left click", true, "leftclick", "left click block", "left click air"),
    /** Выбросил предмет. Можно отменить. %item%. */
    DROP("drop", true, "drop item", "item drop"),
    /** Подобрал предмет с земли. Можно отменить до того, как он попадёт в инвентарь. %item%. */
    PICKUP("pickup", true, "pick up", "item pickup"),
    /**
     * В инвентаре стало больше этого предмета: подбор, give, сундук, крафт, торговля, креатив.
     * %item% — id, %amount% — на сколько выросло число. cancel event забирает эту добавку обратно.
     */
    RECEIVE("receive", true, "item receive", "receive item"),
    /** Нажата клавиша (on key e:). %key% — имя, %screen% — открытый экран или none. */
    KEY("key", true, "key press", "press key"),
    /** Отпущена клавиша (on key release e:). %key% — имя, %screen% — открытый экран или none. */
    KEY_RELEASE("key release", true, "release key"),
    /** Удерживается клавиша (on key hold e:). %key% — имя, %screen% — открытый экран или none. */
    KEY_HOLD("key hold", true, "hold key"),
    /** Нажата пользовательская привязка из define keybind (on keybind "<id>":). %keybind%, %key%, %key_short%, %key_code%, %screen%. */
    KEYBIND_PRESS("keybind", true, "keybind press", "press keybind"),
    /** Отпущена пользовательская привязка из define keybind (on keybind release "<id>":). %keybind%, %key%, %key_short%, %key_code%, %screen%. */
    KEYBIND_RELEASE("keybind release", true, "release keybind"),
    /** Удерживается пользовательская привязка из define keybind (on keybind hold "<id>":). %keybind%, %key%, %key_short%, %key_code%, %screen%. */
    KEYBIND_HOLD("keybind hold", true, "hold keybind"),
    /** Открыт кастомный экран скрипта (on screen open:). %screen% — заголовок экрана. */
    SCREEN_OPEN("screen open", true, "open screen", "gui open", "open gui"),
    /** Закрыт кастомный экран скрипта (on screen close:). %screen% — заголовок экрана. */
    SCREEN_CLOSE("screen close", true, "close screen", "gui close", "close gui"),
    /** Изменилось значение input / slider / toggle на кастомном экране. %element%, %value%, %screen%. */
    GUI_CHANGE("gui change", true, "screen change", "gui input", "screen input", "input", "slider", "toggle"),
    /** Начало перетаскивания элемента или группы на кастомном экране (on gui drag start ["id"]:). %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%. */
    GUI_DRAG_START("gui drag start", true, "screen drag start", "drag start", "start drag", "gui start drag"),
    /** Процесс перетаскивания элемента или группы на кастомном экране (on gui drag ["id"]:). %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%. */
    GUI_DRAG("gui drag", true, "screen drag", "drag", "gui dragging", "screen dragging"),
    /** Завершение перетаскивания элемента или группы на кастомном экране (on gui drag end ["id"]:). %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%. */
    GUI_DRAG_END("gui drag end", true, "screen drag end", "drag end", "gui drop", "screen drop", "drop gui"),
    /** Открывается ванильный экран или TAB-лист (on open inventory: / on open pause: / on open chat: / on open tab:). %menu%. */
    OPEN("open", true, "open menu", "menu open"),
    /** Закрылся перехваченный ванильный оверлей (on close tab: / on tab close:). %menu%. */
    CLOSE("close", true, "close menu", "menu close"),
    /** Любая сущность или игрок получили урон. Можно отменить или изменить через set damage to N. %damage%, %victim%, %attacker%, %cause%. */
    DAMAGE("damage", false, "entity damage", "hurt"),
    /** Сменил мир. %world% — новый, %from% — старый. */
    WORLD_CHANGE("world change", true, "change world", "dimension change", "worldchange"),
    /** Сменил режим игры. Можно отменить. %gamemode% — новый, %from% — старый. */
    GAMEMODE_CHANGE("gamemode change", true, "game mode change", "gamemode"),
    /** Убил сущность или игрока. %victim%, %attacker%, %cause%. */
    KILL("kill", true, "entity death", "player kill"),
    /** Ударил сущность или игрока. Можно отменить. %victim%, %attacker%. */
    ATTACK("attack", true, "player attack", "hit"),
    /** Выстрелил из лука. Можно отменить. %projectile%. */
    SHOOT("shoot", true, "bow shoot"),
    /** Снаряд попал в блок или сущность. %projectile%, %victim%, %block%, %x%, %y%, %z%. */
    PROJECTILE_HIT("projectile hit", true, "projectile impact"),
    /** Съел еду или выпил зелье. %item%. */
    CONSUME("consume", true, "eat", "drink"),
    /** Начал зажимать ПКМ предметом (лук, еда, напиток, предмет с hold: true). Можно отменить. %item%, %max_duration%, %use_ticks%. */
    ITEM_USE_START("start using", true, "hold start", "item use start", "begin using"),
    /** Удерживает ПКМ предметом (каждый тик). Можно отменить. %item%, %use_ticks%, %remaining_ticks%. */
    ITEM_USE_TICK("using", true, "hold tick", "item use tick", "holding item"),
    /** Отпустил ПКМ до завершения использования предмета. Можно отменить. %item%, %use_ticks%, %remaining_ticks%. */
    ITEM_USE_STOP("stop using", true, "release using", "hold stop", "item use stop", "hold release"),
    /** Скрафтил предмет. %item%, %amount%. */
    CRAFT("craft", true, "item craft"),
    /** Поймал рыбу/предмет удочкой. Можно отменить. %item%. */
    FISH("fish", true, "fishing"),
    /** Присел / встал (Shift). %sneaking%. */
    SNEAK("sneak", true, "toggle sneak"),
    /** Начал / перестал бежать. %sprinting%. */
    SPRINT("sprint", true, "toggle sprint"),
    /** Начал / перестал идти (обычная ходьба, не бег). Можно отменить. %walking%, %moving%. */
    WALK("walk", true, "toggle walk", "walking", "player walk"),
    /** Прыгнул. */
    JUMP("jump", true, "player jump"),
    /** Игрок сдвинулся с места. Можно отменить. %x%, %y%, %z%, %from_x%, %from_y%, %from_z%, %distance%. */
    MOVE("move", true, "player move"),
    /** Игрок повернул камеру (yaw/pitch). Можно отменить. %yaw%, %pitch%, %from_yaw%, %from_pitch%. */
    TURN_AROUND("turning around", true, "turn around", "turn", "look", "player turn"),
    /** Игрок сдвинулся или повернул камеру (один вызов за тик). Можно отменить. %moved%, %turned%. */
    MOVE_OR_TURN("move or turning around", true, "turning around or move", "move or turn around", "turn around or move", "move or turn", "turn or move"),
    /** Выполнил команду. Можно отменить. %command%, %args%. */
    COMMAND("command", true, "player command"),
    /** Сломался инструмент/броня. %item%. */
    ITEM_BREAK("item break", true, "tool break"),
    /** Порвался поводок (по дистанции break_at или при поломке опорного блока). %victim%, %holder%. */
    LEASH_BREAK("leash break", true, "leash snap", "unleash"),
    /** ПКМ по фейковому NPC (on npc click ["id"]:). %npc%, %npc_name%, %x%, %y%, %z%. */
    NPC_CLICK("npc click", true, "click npc", "right click npc", "npc interact"),
    /** ЛКМ / удар по фейковому NPC (on npc attack ["id"]:). %npc%, %npc_name%, %x%, %y%, %z%. */
    NPC_ATTACK("npc attack", true, "attack npc", "hit npc", "left click npc"),
    /** Автодополнение команды по Tab (on tab complete [of /cmd]:). %command%, %args%, %position%, arg-1..N. */
    TAB_COMPLETE("tab complete", true, "tab completion", "command tab complete"),
    /** Клик по интерактивному элементу мирового 3D-экрана (on world screen click ["id"]:). %screen%, %element%, %value%, %button%. */
    WORLD_SCREEN_CLICK("world screen click", true, "click world screen", "world screen interact", "3d screen click"),
    /** Управление транспортом WASD + Space сидя верхом (on steer ["vehicle_id"]:). %forward%, %sideways%, %jump%, %vehicle%, %vehicle_uuid%. */
    STEER("steer", true, "vehicle steer", "player steer", "drive"),
    /** Посадка верхом на сущность или блок (on mount ["vehicle_id"]:). Можно отменить. %vehicle%, %vehicle_uuid%. */
    MOUNT("mount", true, "player mount", "enter vehicle", "ride"),
    /** Высадка с транспорта или сиденья (on dismount ["vehicle_id"]:). Можно отменить. %vehicle%, %vehicle_uuid%. */
    DISMOUNT("dismount", true, "player dismount", "exit vehicle", "leave vehicle"),
    /**
     * Скрипт загружен: старт сервера, /sc reload, /sc reload &lt;скрипт&gt;, /sc enable &lt;скрипт&gt;.
     * Срабатывает только у ЭТОГО скрипта (перезагрузка другого файла его не вызывает). Игрока в контексте нет.
     */
    LOAD("load", false),
    /** Скрипт выгружается: /sc disable, перед /sc reload, остановка сервера. Игрока в контексте нет. */
    UNLOAD("unload", false),
    /** Сервер полностью загружен и готов к работе (один раз при запуске сервера, не срабатывает на /sc reload). */
    SERVER_START("server start", false, "server load", "server started", "server ready"),
    /** Сервер останавливается (один раз при выключении сервера, до сохранения переменных и on unload). */
    SERVER_STOP("server stop", false, "server stopping", "server shutdown"),
    /** Началась PlayerAnimator-анимация игрока (on player animation start [of "<id>"]:). %animation%, %duration%, %speed%, %loop%. */
    PLAYER_ANIM_START("player animation start", true, "player anim start"),
    /** Идёт PlayerAnimator-анимация игрока (каждый тик: on player animation tick [of "<id>"]:). %animation%, %tick%, %elapsed%, %remaining%, %progress%, %percent%, %duration%. */
    PLAYER_ANIM_TICK("player animation tick", true, "player anim tick", "player animation playing", "player anim playing", "player animation progress", "player anim progress"),
    /** Завершилась PlayerAnimator-анимация игрока (on player animation finish [of "<id>"]:). %animation%, %duration%, %speed%, %next_animation%. */
    PLAYER_ANIM_FINISH("player animation finish", true, "player animation end", "player anim finish", "player anim end"),
    /** Началась GeckoLib-анимация 3D-сущности/моба (on geo entity animation start [of "<name>"]:). event-entity, %animation%, %entity%, %entity_uuid%. */
    GEO_ENTITY_ANIM_START("geo entity animation start", false, "geo mob animation start", "geo entity anim start", "geo mob anim start"),
    /** Идёт GeckoLib-анимация 3D-сущности/моба (каждый тик: on geo entity animation tick [of "<name>"]:). event-entity, %animation%, %tick%, %elapsed%, %remaining%, %progress%, %percent%. */
    GEO_ENTITY_ANIM_TICK("geo entity animation tick", false, "geo mob animation tick", "geo entity anim tick", "geo mob anim tick", "geo entity animation playing", "geo mob animation playing"),
    /** Завершилась GeckoLib-анимация 3D-сущности/моба (on geo entity animation finish [of "<name>"]:). event-entity, %animation%, %entity%, %entity_uuid%. */
    GEO_ENTITY_ANIM_FINISH("geo entity animation finish", false, "geo entity animation end", "geo mob animation finish", "geo mob animation end", "geo entity anim finish", "geo entity anim end", "geo mob anim finish", "geo mob anim end"),
    /** Началась GeckoLib-анимация 3D-блока (on geo block animation start [of "<name>"]:). event-block, %animation%, %block%, %world%, %x%, %y%, %z%. */
    GEO_BLOCK_ANIM_START("geo block animation start", false, "geo block anim start"),
    /** Идёт GeckoLib-анимация 3D-блока (каждый тик: on geo block animation tick [of "<name>"]:). event-block, %animation%, %tick%, %elapsed%, %remaining%, %progress%, %percent%, %block%. */
    GEO_BLOCK_ANIM_TICK("geo block animation tick", false, "geo block anim tick", "geo block animation playing", "geo block anim playing"),
    /** Завершилась GeckoLib-анимация 3D-блока (on geo block animation finish [of "<name>"]:). event-block, %animation%, %block%, %world%, %x%, %y%, %z%. */
    GEO_BLOCK_ANIM_FINISH("geo block animation finish", false, "geo block animation end", "geo block anim finish", "geo block anim end"),
    /** Началась GeckoLib-анимация 3D-предмета в руке игрока (on geo item animation start [of "<name>"]:). player, %animation%, %item%, %hand%. */
    GEO_ITEM_ANIM_START("geo item animation start", true, "geo item anim start"),
    /** Идёт GeckoLib-анимация 3D-предмета в руке игрока (каждый тик: on geo item animation tick [of "<name>"]:). player, %animation%, %tick%, %elapsed%, %remaining%, %progress%, %percent%, %item%, %hand%. */
    GEO_ITEM_ANIM_TICK("geo item animation tick", true, "geo item anim tick", "geo item animation playing", "geo item anim playing"),
    /** Завершилась GeckoLib-анимация 3D-предмета в руке игрока (on geo item animation finish [of "<name>"]:). player, %animation%, %item%, %hand%. */
    GEO_ITEM_ANIM_FINISH("geo item animation finish", true, "geo item animation end", "geo item anim finish", "geo item anim end"),
    /** Началась GeckoLib-анимация 3D-пропа (attach prop ... animation "...": on geo prop animation start [of "<name>"]:). player/event-entity, %prop%, %slot%, %model%, %animation%. */
    GEO_PROP_ANIM_START("geo prop animation start", false, "prop animation start", "geo prop anim start", "prop anim start"),
    /** Идёт GeckoLib-анимация 3D-пропа (каждый тик: on geo prop animation tick [of "<name>"]:). player/event-entity, %prop%, %slot%, %model%, %animation%, %tick%, %progress%, %percent%. */
    GEO_PROP_ANIM_TICK("geo prop animation tick", false, "prop animation tick", "geo prop anim tick", "prop anim tick", "geo prop animation playing", "prop animation playing"),
    /** Завершилась GeckoLib-анимация 3D-пропа (on geo prop animation finish [of "<name>"]:). player/event-entity, %prop%, %slot%, %model%, %animation%. */
    GEO_PROP_ANIM_FINISH("geo prop animation finish", false, "geo prop animation end", "prop animation finish", "prop animation end", "geo prop anim finish", "geo prop anim end", "prop anim finish", "prop anim end"),
    /** У игрока началось скачивание серверных ресурсов ScriptCraft. %percent%, %downloaded%, %remaining%, %total%, %file%. */
    RESOURCE_DOWNLOAD_START("resource download start", true, "resources download start", "download start", "resource download begin", "assets download start", "start downloading resources"),
    /** Прогресс скачивания серверных ресурсов ScriptCraft (~8–10 раз/сек). %percent%, %downloaded%, %remaining%, %total%, %file%, %downloaded_mb%, %total_mb%. */
    RESOURCE_DOWNLOAD_PROGRESS("resource download", true, "resource download progress", "resources download", "resources download progress", "resource downloading", "resources downloading", "downloading resources", "download progress"),
    /** У игрока завершилось скачивание серверных ресурсов ScriptCraft. %percent%, %downloaded%, %total%, %file%. */
    RESOURCE_DOWNLOAD_FINISH("resource download finish", true, "resource download complete", "resource download end", "resource download done", "resources download finish", "resources download complete", "resources download end", "download finish", "download complete", "finish downloading resources"),
    /** У игрока началась перезагрузка ресурспаков Minecraft (ScriptCraft или F3+T / меню пакетов). %percent%, %reload_source%. */
    RESOURCE_RELOAD_START("resource reload start", true, "resources reload start", "resource pack reload start", "resourcepack reload start", "minecraft reload start", "resource reload begin"),
    /** Прогресс перезагрузки ресурспаков Minecraft у игрока. %percent%, %reload_percent%, %reload_source%. */
    RESOURCE_RELOAD_PROGRESS("resource reload", true, "resource reload progress", "resources reload", "resources reload progress", "resource reloading", "resources reloading", "reloading resources", "resource pack reload", "resource pack reload progress", "minecraft reload"),
    /** У игрока завершилась перезагрузка ресурспаков Minecraft. %percent%, %reload_source%. */
    RESOURCE_RELOAD_FINISH("resource reload finish", true, "resource reload complete", "resource reload end", "resource reload done", "resources reload finish", "resources reload complete", "resources reload end", "resource pack reload finish", "resource pack reload complete", "resourcepack reload finish", "minecraft reload finish"),
    /** Игрок вошёл в 3D-регион (on enter region ["<id>"]:). %event-region%, %region%, %region_name%. */
    REGION_ENTER("enter region", true, "region enter", "player enter region", "enter zone", "zone enter"),
    /** Игрок покинул 3D-регион (on leave region ["<id>"]:). %event-region%, %region%, %region_name%. */
    REGION_LEAVE("leave region", true, "region leave", "player leave region", "exit region", "region exit", "leave zone", "zone leave"),
    /** ИИ моба или NPC заметил цель в конусе зрения (on ai spot target / on npc spot player / on mob spot target). Можно отменить. */
    AI_SPOT_TARGET("ai spot target", false, "npc spot player", "npc spot target", "mob spot player", "mob spot target", "entity spot player", "entity spot target", "ai spot player"),
    /** ИИ моба или NPC потерял цель из виду (on ai lose target / on npc lose target / on mob lose target). */
    AI_LOSE_TARGET("ai lose target", false, "npc lose target", "npc lose player", "mob lose target", "mob lose player", "entity lose target", "ai lose player"),
    /** ИИ моба или NPC достиг точки маршрута патруля (on ai reach waypoint / on npc reach waypoint / on mob reach waypoint). */
    AI_REACH_WAYPOINT("ai reach waypoint", false, "npc reach waypoint", "mob reach waypoint", "entity reach waypoint", "patrol reach waypoint", "reach patrol point"),
    /** Сменилось состояние ИИ моба или NPC (on ai state change / on npc state change / on mob state change). %old_state%, %new_state%. */
    AI_STATE_CHANGE("ai state change", false, "npc state change", "mob state change", "entity state change"),
    /** ИИ моба или NPC услышал звук/шум (on ai hear sound / on npc hear sound / on mob hear sound). Можно отменить. */
    AI_HEAR_SOUND("ai hear sound", false, "npc hear sound", "mob hear sound", "entity hear sound"),
    /** Игрок навёл прицел на блок, локацию, игрока, сущность или NPC (on look at ...:). */
    LOOK_AT("look at", true, "look target", "player look at", "aim at"),
    /** Игрок отвёл взгляд от предыдущей цели (on look away [from ...]:). */
    LOOK_AWAY("look away", true, "stop looking", "look off", "player look away");

    private final String scriptName;
    private final boolean playerEvent;
    private final String[] aliases;

    ScriptEvent(String scriptName, boolean playerEvent, String... aliases) {
        this.scriptName = scriptName;
        this.playerEvent = playerEvent;
        this.aliases = aliases;
    }

    public String scriptName() {
        return scriptName;
    }

    /** true — событие про конкретного игрока, false — про сам скрипт (load/unload). */
    public boolean playerEvent() {
        return playerEvent;
    }

    /** Ищет событие по имени из скрипта, например "join", "right click" или "script load". */
    public static ScriptEvent byName(String name) {
        String n = name.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        // Как в Skript: "on script load" / "on script unload" — то же, что "on load" / "on unload".
        if (n.startsWith("script ")) {
            n = n.substring(7);
        }
        for (ScriptEvent e : values()) {
            if (e.scriptName.equals(n)) {
                return e;
            }
            for (String alias : e.aliases) {
                if (alias.equals(n)) {
                    return e;
                }
            }
        }
        return null;
    }
}
